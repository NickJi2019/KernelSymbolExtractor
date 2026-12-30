/*
 * Indexes BTF records and tracks damaged regions for later fact and layout queries.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.btf

import io.github.nickji2019.kernelsymbolextractor.api.CheckedInterval
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.fact.*
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer

/** Identifies a byte interval in a BTF blob. */
internal data class BtfByteSpan(val offset: Long, val length: Long)

/** Represents a BTF parse or query failure, including ranges checked and ranges left unknown. */
internal class BtfProblem(
    val code: String,
    val checkedRanges: List<BtfByteSpan> = emptyList(),
    val unknownRanges: List<BtfByteSpan> = emptyList()
) : RuntimeException()

/** One parsed BTF blob. All offsets exposed to the provider are relative to this blob. */
internal class BtfIndex
private constructor(
    private val reader: BtfByteReader,
    private val stringStart: Long,
    private val stringLength: Long,
    private val typeStart: Long,
    private val typeEnd: Long,
    private val typeCount: Int,
    private val checkpoints: Array<LongArray?>,
    private val maxDepth: Int,
    private val metrics: BtfScanMetrics?,
    internal val unknownSuffix: UnknownSuffix?,
    internal val recordFaults: Map<Int, RecordFault> = emptyMap(),
    internal var stringFaults: List<StringFault> = emptyList(),
    private var validatedAsciiStrings: Boolean = false,
) {
    /** Describes a suffix of the BTF type area whose contents could not be established. */
    internal data class UnknownSuffix(val start: Long, val endExclusive: Long, val reason: String)

    /** Records the location and reason for a malformed BTF type record. */
    internal data class RecordFault(
        val recordId: Int,
        val kind: Int,
        val name: String?,
        val offset: Long,
        val length: Int,
        val reason: String
    )

    /** Tracks checked and unresolved portions of a malformed BTF string. */
    internal data class StringFault(
        val checkedOffset: Long?,
        val checkedLength: Long,
        val terminatorOffset: Long?,
        val unknownOffset: Long?,
        val unknownLength: Long
    )

    private val traversalFaultNames = HashSet<String>()
    // Built once for this table's repeated lookups; never contains query or recovery conclusions.
    private var repeatedNameHits: Map<String, List<Int>> = emptyMap()
    // Null entries remember malformed names without retaining exceptions. Clean-table record
    // validation never calls name(), so it does not allocate this cache.
    private var nameCache: LinkedHashMap<Long, String?>? = null
    private var nameCacheBytes = 0L
    internal val hasDamage: Boolean
        get() = unknownSuffix != null || recordFaults.isNotEmpty() || stringFaults.isNotEmpty()

    /** Builds a damage observation from the index's known faults and unknown suffix. */
    internal fun damageObservation(): DamageObservation {
        val reason =
            unknownSuffix?.reason
                ?: recordFaults.values.firstOrNull()?.reason
                ?: if (stringFaults.isNotEmpty()) "btf.malformed_string" else "btf.malformed"
        val checked =
            buildList {
                stringFaults.forEach { fault ->
                    fault.checkedOffset?.let { start ->
                        val end = Math.addExact(start, fault.checkedLength)
                        add(
                            DamageRange(
                                CheckedInterval(UInt64.fromBits(start), UInt64.fromBits(end)),
                                EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(start), UInt64.fromBits(fault.checkedLength))))
                    }
                    fault.terminatorOffset?.let { at ->
                        add(
                            DamageRange(
                                CheckedInterval(
                                    UInt64.fromBits(at), UInt64.fromBits(Math.addExact(at, 1))),
                                EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(at), UInt64.fromBits(1))))
                    }
                }
            } +
                recordFaults.values.map { fault ->
                    DamageRange(
                        CheckedInterval(
                            UInt64.fromBits(fault.offset),
                            UInt64.fromBits(fault.offset + fault.length)),
                        EvidenceLocation.ArtifactByteRange(
                            UInt64.fromBits(fault.offset), UInt64.fromBits(fault.length.toLong())))
                }
        val unknown = buildList {
            unknownSuffix?.let { suffix ->
                add(
                    DamageRange(
                        CheckedInterval(
                            UInt64.fromBits(suffix.start), UInt64.fromBits(suffix.endExclusive)),
                        EvidenceLocation.ArtifactByteRange(
                            UInt64.fromBits(suffix.start),
                            UInt64.fromBits(suffix.endExclusive - suffix.start))))
            }
            recordFaults.values.forEach { fault ->
                val record = record(fault.recordId)
                val recordEnd = record.offset + record.length
                val fieldEnd = fault.offset + fault.length
                if (record.offset < fault.offset)
                    add(
                        DamageRange(
                            CheckedInterval(
                                UInt64.fromBits(record.offset), UInt64.fromBits(fault.offset)),
                            EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(record.offset),
                                UInt64.fromBits(fault.offset - record.offset))))
                if (fieldEnd < recordEnd)
                    add(
                        DamageRange(
                            CheckedInterval(UInt64.fromBits(fieldEnd), UInt64.fromBits(recordEnd)),
                            EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(fieldEnd), UInt64.fromBits(recordEnd - fieldEnd))))
            }
            stringFaults
                .mapNotNull { fault ->
                    val start = fault.unknownOffset ?: return@mapNotNull null
                    DamageRange(
                        CheckedInterval(
                            UInt64.fromBits(start),
                            UInt64.fromBits(Math.addExact(start, fault.unknownLength))),
                        EvidenceLocation.ArtifactByteRange(
                            UInt64.fromBits(start), UInt64.fromBits(fault.unknownLength)))
                }
                .forEach(::add)
        }
        return DamageObservation(StableCode(reason), checked, unknown)
    }

    /** Stores a value found in a BTF record and its record and type coordinates. */
    internal data class Found(
        val value: Long,
        val recordOffset: Long,
        val recordLength: Int,
        val typeId: Int,
        val memberIndex: Int
    )

    /** Records a complete BTF structure layout together with the byte range of its type record. */
    internal data class LayoutFound(
        val layout: LayoutType.StructType,
        val recordOffset: Long,
        val recordLength: Int
    )

    /** Emits a structure layout as a begin marker, member records, and an end marker. */
    internal sealed interface LayoutStep {
        /**
         * Marks entry into a layout shape, including unsupported shapes that still have a known
         * boundary.
         */
        data class Begin(val shape: LayoutShape) : LayoutStep

        /**
         * Describes a structure member's name, bit offset, and bitfield width in a streamed layout.
         */
        data class Member(val name: String, val bitOffset: Long, val bitWidth: Int) : LayoutStep

        /** Marks the end of the current streamed type layout. */
        data object End : LayoutStep
    }

    /** Prepares only names used more than once, including a layout's recovery-name check. */
    internal fun prepareRepeatedNames(names: Sequence<String>, checkpoint: OperationCheckpoint) {
        val seen = HashSet<String>()
        val repeated = LinkedHashMap<String, ByteArray>()
        for (name in names) {
            checkpoint.check()
            if (!seen.add(name) && !repeated.containsKey(name))
                repeated[name] = name.toByteArray(Charsets.UTF_8)
        }
        // Publish only a completed lookup. An exception must not leave partial hits usable.
        repeatedNameHits = if (repeated.isEmpty()) emptyMap() else findNamedIds(repeated, checkpoint)
    }

    /** Keeps all matching IDs, including faulty records needed by recovery uniqueness checks. */
    private fun findNamedIds(
        names: Map<String, ByteArray>,
        checkpoint: OperationCheckpoint
    ): Map<String, List<Int>> {
        val hits = names.keys.associateWith { ArrayList<Int>() }
        if (names.isEmpty()) return hits
        val damaged = hasDamage
        val namesByHash = if (damaged) emptyMap() else names.entries.groupBy { hashName(it.value) }
        val hashCache = if (damaged) null else object : LinkedHashMap<Long, Long>(4096, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Long>?) = size > 4096
        }
        metrics?.nameLookupStarted()
        var cursor = typeStart
        var id = 1
        while (id <= typeCount) {
            withRecordHeader(cursor, typeEnd, reader) {
                nameOffset, _, _, _, _, recordLength ->
                if ((id and 1023) == 1) checkpoint.check()
                // Damaged strings retain bounded nameEquals semantics: no whole-string hash failure.
                val candidates = if (damaged) names.entries else {
                    val hash = hashCache!!.getOrPut(nameOffset) { hashNameAt(nameOffset, checkpoint) }
                    namesByHash[hash].orEmpty()
                }
                for ((ordinal, entry) in candidates.withIndex()) {
                    if ((ordinal and 1023) == 0) checkpoint.check()
                    if (nameEquals(nameOffset, entry.value)) hits.getValue(entry.key).add(id)
                }
                cursor += recordLength
            }
            id++
        }
        metrics?.nameLookupRetained(hits.values.sumOf { it.size.toLong() })
        return hits
    }

    /** Index only requested names in one table walk, then visit hits in request order. */
    fun scanQueries(
        queries: List<FactQuery<*>>,
        checkpoint: OperationCheckpoint,
        emit: (Int, Found) -> Unit,
        emitLayout: (Int, Found, (((LayoutStep) -> Unit) -> Unit)) -> Unit,
        finish: (Int, Boolean, BtfProblem?) -> Unit
    ) {
        val names = LinkedHashMap<String, ByteArray>()
        for (query in queries) {
            val name =
                when (query) {
                    is FactQuery.MemberOffset -> query.typeName()
                    is FactQuery.TypeSize -> query.typeName()
                    is FactQuery.EnumValue -> query.typeName()
                    is FactQuery.StructLayout -> query.typeName()
                    else -> throw BtfProblem("btf.stream_scalar_only")
                }
            if (!names.containsKey(name)) names[name] = name.toByteArray(Charsets.UTF_8)
        }
        val hits = findNamedIds(names, checkpoint)
        metrics?.typePass()
        for ((ordinal, query) in queries.withIndex()) {
            checkpoint.check()
            var found = false
            try {
                val name =
                    when (query) {
                        is FactQuery.MemberOffset -> query.typeName()
                        is FactQuery.TypeSize -> query.typeName()
                        is FactQuery.EnumValue -> query.typeName()
                        is FactQuery.StructLayout -> query.typeName()
                        else -> throw BtfProblem("btf.stream_scalar_only")
                    }
                for (id in hits.getValue(name)) {
                    metrics?.hit(hits.getValue(name).size)
                    checkpoint.check()
                    val record = record(id)
                    when (query) {
                        is FactQuery.MemberOffset ->
                            if (record.kind == 4 || record.kind == 5) {
                                val path = query.memberPath().map { it.toByteArray(Charsets.UTF_8) }
                                walkMemberIterative(record, path, checkpoint) {
                                    found = true
                                    emit(ordinal, it)
                                }
                            }

                        is FactQuery.TypeSize -> {
                            val size = sizeOfIterative(record.id, checkpoint)
                            if (size != null) {
                                found = true
                                emit(ordinal, Found(size, record.offset, 12, record.id, -1))
                            }
                        }

                        is FactQuery.EnumValue ->
                            if (record.kind == 6 || record.kind == 19) {
                                val target = query.memberName().toByteArray(Charsets.UTF_8)
                                val stride = if (record.kind == 6) 8 else 12
                                for (index in 0 until record.vlen) {
                                    val offset = record.extraOffset + index.toLong() * stride
                                    if (!nameEquals(reader.u32(offset), target)) continue
                                    val value =
                                        if (record.kind == 6) {
                                            val raw = reader.u32(offset + 4)
                                            if (record.flag) raw.toInt().toLong() else raw
                                        } else {
                                            val raw =
                                                reader.u32(offset + 4) or
                                                    (reader.u32(offset + 8) shl 32)
                                            if (!record.flag && raw < 0)
                                                throw BtfProblem("btf.enum_out_of_range")
                                            raw
                                        }
                                    found = true
                                    emit(ordinal, Found(value, offset, stride, record.id, index))
                                }
                            }

                        is FactQuery.StructLayout ->
                            if (record.kind == 4) {
                                emitLayout(
                                    ordinal,
                                    Found(
                                        0, record.offset, 12 + record.vlen * 12, record.id, -1)) {
                                        steps ->
                                        streamLayout(record.id, checkpoint, steps)
                                    }
                                found = true
                            }
                    }
                }
                finish(ordinal, found, null)
            } catch (problem: BtfProblem) {
                finish(ordinal, found, problem)
            }
        }
    }

    /** Tracks the next member while streaming one BTF structure layout. */
    private data class LayoutFrame(
        val record: Record,
        var next: Int = 0,
        val names: HashSet<String>? = null
    )

    /** Walks the BTF type graph iteratively and emits a balanced layout step stream. */
    private fun streamLayout(
        rootId: Int,
        checkpoint: OperationCheckpoint,
        emit: (LayoutStep) -> Unit
    ) {
        val stack = ArrayDeque<LayoutFrame>()
        val active = HashSet<Int>()
        /** Emits a leaf layout as a begin step followed by its matching end step. */
        fun leaf(shape: LayoutShape) {
            emit(LayoutStep.Begin(shape))
            emit(LayoutStep.End)
        }

        /** Resolves aliases and enters a type while tracking active types to detect cycles. */
        fun enter(startId: Long) {
            checkpoint.check()
            val aliases = HashSet<Int>()
            var id = startId
            while (true) {
                if (id == 0L) {
                    leaf(LayoutShape.Unsupported(StableCode("btf.void_type")))
                    return
                }
                if (id < 1 || id > typeCount) throw BtfProblem("btf.malformed")
                if (!aliases.add(id.toInt()) || id.toInt() in active) {
                    leaf(LayoutShape.Unsupported(StableCode("btf.type_cycle")))
                    return
                }
                val record = record(id.toInt())
                if (record.kind in setOf(8, 9, 10, 11, 18)) {
                    id = record.sizeOrType
                    continue
                }
                when (record.kind) {
                    1 -> {
                        val encoding = reader.u32(record.extraOffset)
                        val bits = (encoding and 255L).toInt()
                        val offset = (encoding ushr 16) and 255L
                        if (offset != 0L ||
                            bits != record.sizeOrType.toInt() * 8 ||
                            bits !in setOf(8, 16, 32, 64))
                            leaf(LayoutShape.Unsupported(StableCode("btf.int_unsupported")))
                        else leaf(LayoutShape.Integer(bits, encoding and 0x01000000L != 0L))
                    }

                    2 -> leaf(LayoutShape.Pointer())
                    3 -> {
                        val count = reader.u32(record.extraOffset + 8)
                        emit(LayoutStep.Begin(LayoutShape.Array(UInt64.fromBits(count))))
                        active.add(record.id)
                        stack.addLast(LayoutFrame(record))
                    }

                    4 -> {
                        emit(
                            LayoutStep.Begin(
                                LayoutShape.Struct(
                                    name(record.nameOffset),
                                    UInt64.fromBits(record.sizeOrType),
                                    record.vlen)))
                        active.add(record.id)
                        stack.addLast(LayoutFrame(record, names = HashSet()))
                    }

                    else -> leaf(LayoutShape.Unsupported(StableCode("btf.kind_unsupported")))
                }
                return
            }
        }
        enter(rootId.toLong())
        while (stack.isNotEmpty()) {
            checkpoint.check()
            val frame = stack.last()
            val record = frame.record
            if (record.kind == 3) {
                if (frame.next++ == 0) enter(reader.u32(record.extraOffset))
                else {
                    emit(LayoutStep.End)
                    active.remove(record.id)
                    stack.removeLast()
                }
                continue
            }
            if (frame.next == record.vlen) {
                emit(LayoutStep.End)
                active.remove(record.id)
                stack.removeLast()
                continue
            }
            val at = record.extraOffset + frame.next++.toLong() * 12L
            val memberName = name(reader.u32(at))
            val raw = reader.u32(at + 8)
            val bitOffset = if (record.flag) raw and 0x00ff_ffffL else raw
            val bitWidth = if (record.flag) (raw ushr 24).toInt() else 0
            emit(LayoutStep.Member(memberName, bitOffset, bitWidth))
            val unsupported =
                when {
                    memberName.isEmpty() -> "btf.anonymous_member"
                    !frame.names!!.add(memberName) -> "btf.duplicate_member"
                    bitWidth != 0 || bitOffset % 8 != 0L -> "btf.bitfield_unsupported"
                    else -> null
                }
            if (unsupported != null) leaf(LayoutShape.Unsupported(StableCode(unsupported)))
            else enter(reader.u32(at + 4))
        }
    }

    /**
     * Tracks the current aggregate and member path position while searching for a nested member.
     */
    private data class MemberFrame(
        val record: Record,
        val pathIndex: Int,
        val baseBits: Long,
        var next: Int = 0
    )

    /** Finds matching member paths without recursive traversal of nested BTF types. */
    private fun walkMemberIterative(
        root: Record,
        path: List<ByteArray>,
        checkpoint: OperationCheckpoint,
        emit: (Found) -> Unit
    ) {
        val stack = ArrayDeque<MemberFrame>()
        val active = HashSet<Int>()
        stack.addLast(MemberFrame(root, 0, 0))
        active.add(root.id)
        metrics?.path(stack.size)
        while (stack.isNotEmpty()) {
            metrics?.visit()
            checkpoint.check()
            val frame = stack.last()
            if (frame.next == frame.record.vlen) {
                active.remove(frame.record.id)
                stack.removeLast()
                continue
            }
            val index = frame.next++
            val offset = frame.record.extraOffset + index.toLong() * 12
            val memberName = reader.u32(offset)
            val memberType = reader.u32(offset + 4)
            val encoded = reader.u32(offset + 8)
            val bitOffset = if (frame.record.flag) encoded and 0x00ff_ffffL else encoded
            val bitSize = if (frame.record.flag) encoded ushr 24 else 0L
            val total =
                try {
                    Math.addExact(frame.baseBits, bitOffset)
                } catch (_: ArithmeticException) {
                    throw BtfProblem("btf.offset_overflow")
                }
            val matched = nameEquals(memberName, path[frame.pathIndex])
            if (matched && frame.pathIndex == path.lastIndex) {
                if (bitSize != 0L) throw BtfProblem("btf.bitfield_unrepresentable")
                if (total % 8L != 0L) throw BtfProblem("btf.offset_unaligned")
                emit(Found(total / 8L, offset, 12, frame.record.id, index))
                continue
            }
            if (!matched && reader.byte(stringStart + memberName) != 0.toByte()) continue
            val child = resolveIterative(memberType, checkpoint) ?: continue
            if (child.kind != 4 && child.kind != 5) continue
            if (stack.size > maxDepth) throw BtfProblem("btf.depth_limit")
            if (!active.add(child.id)) throw BtfProblem("btf.type_cycle")
            stack.addLast(MemberFrame(child, frame.pathIndex + if (matched) 1 else 0, total))
            metrics?.path(stack.size)
        }
    }

    /** Resolves typedef and modifier chains to their underlying BTF record. */
    private fun resolveIterative(startId: Long, checkpoint: OperationCheckpoint): Record? {
        if (startId == 0L) return null
        val seen = HashSet<Int>()
        var id = startId
        while (true) {
            metrics?.visit()
            checkpoint.check()
            if (seen.size > maxDepth) throw BtfProblem("btf.depth_limit")
            if (id < 1 || id > typeCount || !seen.add(id.toInt()))
                throw BtfProblem("btf.type_cycle")
            val record = record(id.toInt())
            if (record.kind !in setOf(8, 9, 10, 11, 18)) return record
            id = record.sizeOrType
            if (id == 0L) return null
        }
    }

    /**
     * Computes a type's byte size, including array multipliers, while detecting cycles and
     * overflow.
     */
    private fun sizeOfIterative(startId: Int, checkpoint: OperationCheckpoint): Long? {
        val seen = HashSet<Int>()
        var id = startId.toLong()
        var multiplier = 1L
        var multiplierOverflow = false
        while (id != 0L) {
            metrics?.visit()
            checkpoint.check()
            if (seen.size > maxDepth) throw BtfProblem("btf.depth_limit")
            if (id < 1 || id > typeCount || !seen.add(id.toInt()))
                throw BtfProblem("btf.type_cycle")
            val record = record(id.toInt())
            when (record.kind) {
                1,
                4,
                5,
                6,
                16,
                19 ->
                    return try {
                        if (multiplierOverflow) throw ArithmeticException()
                        Math.multiplyExact(record.sizeOrType, multiplier)
                    } catch (_: ArithmeticException) {
                        throw BtfProblem("btf.size_overflow")
                    }

                2 ->
                    return try {
                        if (multiplierOverflow) throw ArithmeticException()
                        Math.multiplyExact(8L, multiplier)
                    } catch (_: ArithmeticException) {
                        throw BtfProblem("btf.size_overflow")
                    }

                3 -> {
                    val count = reader.u32(record.extraOffset + 8)
                    if (count == 0L) {
                        multiplier = 0L
                        multiplierOverflow = false
                    } else if (!multiplierOverflow)
                        try {
                            multiplier = Math.multiplyExact(multiplier, count)
                        } catch (_: ArithmeticException) {
                            multiplierOverflow = true
                        }
                    id = reader.u32(record.extraOffset)
                }

                8,
                9,
                10,
                11,
                18 -> id = record.sizeOrType
                else -> return null
            }
        }
        return null
    }

    /** Finds a unique named structure and converts its type graph to the public layout model. */
    fun structLayout(typeName: String, checkpoint: OperationCheckpoint): LayoutFound? {
        checkpoint.check()
        val matches = namedRecords(typeName, 1 shl 4, checkpoint).toList()
        if (matches.size > 1) throw BtfProblem("btf.ambiguous")
        val record = matches.singleOrNull() ?: return null
        val layout =
            layoutOf(record.id, checkpoint) as? LayoutType.StructType
                ?: throw BtfProblem("btf.malformed")
        return LayoutFound(layout, record.offset, 12 + 12 * record.vlen)
    }

    /** Stores the decoded properties needed to construct one structure member layout. */
    private data class LayoutMemberShape(
        val name: String,
        val byteOffset: Long,
        val bitWidth: Int,
        val typeId: Int?,
        val fixed: LayoutType?
    )

    /** Tracks child type results while iteratively building a complete structure layout. */
    private data class LayoutBuildFrame(
        val record: Record,
        val childIds: List<Int?>,
        val values: MutableList<LayoutType?>,
        val members: List<LayoutMemberShape>?
    ) {
        var nextChild = 0
    }

    /** Builds a supported public layout type from the referenced BTF type graph. */
    private fun layoutOf(typeId: Int, checkpoint: OperationCheckpoint): LayoutType {
        val stack = java.util.ArrayDeque<LayoutBuildFrame>()
        val active = HashSet<Int>()
        var requested: Int? = typeId
        var result: LayoutType? = null
        while (true) {
            metrics?.visit()
            checkpoint.check()
            if (requested != null) {
                val id = requested
                requested = null
                if (!active.add(id)) result = LayoutType.UnsupportedType("btf.type_cycle")
                else {
                    val current = record(id)
                    when (current.kind) {
                        1 -> {
                            val encoding = reader.u32(current.extraOffset)
                            val bits = (encoding and 255L).toInt()
                            val offset = (encoding ushr 16) and 255L
                            active.remove(id)
                            result =
                                if (offset != 0L ||
                                    bits != current.sizeOrType.toInt() * 8 ||
                                    bits !in setOf(8, 16, 32, 64))
                                    LayoutType.UnsupportedType("btf.int_unsupported")
                                else LayoutType.IntegerType(bits, encoding and 0x01000000L != 0L)
                        }

                        2 -> {
                            active.remove(id)
                            result = LayoutType.PointerType()
                        }

                        8,
                        9,
                        10,
                        11,
                        18 -> {
                            val frame =
                                LayoutBuildFrame(
                                    current,
                                    listOf(current.sizeOrType.toInt()),
                                    mutableListOf(null),
                                    null)
                            stack.addLast(frame)
                            requested = current.sizeOrType.toInt()
                        }

                        3 -> {
                            val count = reader.u32(current.extraOffset + 8)
                            if (count > Int.MAX_VALUE.toLong()) {
                                active.remove(id)
                                result = LayoutType.UnsupportedType("btf.array_unrepresentable")
                            } else {
                                val frame =
                                    LayoutBuildFrame(
                                        current,
                                        listOf(reader.u32(current.extraOffset).toInt()),
                                        mutableListOf(null),
                                        null)
                                stack.addLast(frame)
                                requested = reader.u32(current.extraOffset).toInt()
                            }
                        }

                        4 -> {
                            val shapes = ArrayList<LayoutMemberShape>(current.vlen)
                            val names = HashSet<String>()
                            val childIds = ArrayList<Int?>(current.vlen)
                            val values = ArrayList<LayoutType?>(current.vlen)
                            for (index in 0 until current.vlen) {
                                metrics?.visit()
                                checkpoint.check()
                                val at = current.extraOffset + index.toLong() * 12L
                                val memberName = name(reader.u32(at))
                                val encoded = reader.u32(at + 8)
                                val bitOffset =
                                    if (current.flag) encoded and 0x00ff_ffffL else encoded
                                val bitSize = if (current.flag) encoded ushr 24 else 0L
                                val memberType = reader.u32(at + 4).toInt()
                                val fixed =
                                    when {
                                        memberName.isEmpty() ->
                                            LayoutType.UnsupportedType("btf.anonymous_member")
                                        !names.add(memberName) ->
                                            LayoutType.UnsupportedType("btf.duplicate_member")
                                        bitSize != 0L || bitOffset % 8L != 0L ->
                                            LayoutType.UnsupportedType("btf.bitfield_unsupported")

                                        else -> null
                                    }
                                shapes +=
                                    LayoutMemberShape(
                                        memberName,
                                        bitOffset / 8L,
                                        bitSize.toInt(),
                                        if (fixed == null) memberType else null,
                                        fixed)
                                childIds += if (fixed == null) memberType else null
                                values += fixed
                            }
                            val frame = LayoutBuildFrame(current, childIds, values, shapes)
                            stack.addLast(frame)
                            val next = nextLayoutChild(frame)
                            if (next == null) {
                                stack.removeLast()
                                active.remove(id)
                                result = buildLayout(frame)
                            } else {
                                frame.nextChild = next
                                requested = childIds[next]
                            }
                        }

                        else -> {
                            active.remove(id)
                            result = LayoutType.UnsupportedType("btf.kind_unsupported")
                        }
                    }
                }
            }
            val value = result ?: continue
            if (stack.isEmpty()) return value
            val parent = stack.last()
            parent.values[parent.nextChild] = value
            val next = nextLayoutChild(parent)
            if (next == null) {
                stack.removeLast()
                active.remove(parent.record.id)
                result = buildLayout(parent)
            } else {
                parent.nextChild = next
                requested = parent.childIds[next]
                result = null
            }
        }
    }

    /** Returns the next unresolved child type index in a layout build frame. */
    private fun nextLayoutChild(frame: LayoutBuildFrame): Int? =
        frame.values.indices.firstOrNull { frame.childIds[it] != null && frame.values[it] == null }

    /** Constructs a layout type once all of its child types have been resolved. */
    private fun buildLayout(frame: LayoutBuildFrame): LayoutType =
        when (frame.record.kind) {
            8,
            9,
            10,
            11,
            18 -> frame.values.single()!!
            3 -> {
                val count = reader.u32(frame.record.extraOffset + 8).toInt()
                val element = frame.values.single()!!
                if (element is LayoutType.IntegerType || element is LayoutType.PointerType)
                    LayoutType.ArrayType(element, count)
                else LayoutType.UnsupportedType("btf.array_element_unsupported")
            }

            4 ->
                LayoutType.StructType(
                    name(frame.record.nameOffset),
                    UInt64.fromBits(frame.record.sizeOrType),
                    frame.members!!.mapIndexed { index, member ->
                        LayoutMember(
                            member.name,
                            UInt64.fromBits(member.byteOffset),
                            member.bitWidth,
                            member.fixed ?: frame.values[index]!!)
                    })

            else -> throw IllegalStateException("not a compound BTF layout node")
        }

    /** Stores the decoded fields and source byte span of one BTF type record. */
    private data class Record(
        val id: Int,
        val offset: Long,
        val nameOffset: Long,
        val kind: Int,
        val flag: Boolean,
        val vlen: Int,
        val sizeOrType: Long,
        val extraOffset: Long,
        val length: Int
    )

    /** Verifies the typed closure needed before a prefix candidate can be reported as recovery. */
    fun validateRecoveryClosure(rootId: Int, checkpoint: OperationCheckpoint) {
        /** Stores a type ID and whether its traversal frame is entering or exiting. */
        data class Pending(val id: Int, val exit: Boolean)

        val active = HashSet<Int>()
        val visited = HashSet<Int>()
        val pending = ArrayDeque<Pending>()
        pending.addLast(Pending(rootId, false))
        while (pending.isNotEmpty()) {
            metrics?.visit()
            checkpoint.check()
            val item = pending.removeLast()
            if (item.exit) {
                active.remove(item.id)
                visited.add(item.id)
                continue
            }
            if (item.id in visited) continue
            if (!active.add(item.id)) throw BtfProblem("btf.type_cycle")
            if (active.size > maxDepth) throw BtfProblem("btf.depth_limit")
            recordFaults[item.id]?.let { throw BtfProblem(it.reason) }
            val node = record(item.id)
            // Recovery validates only strings actually referenced by this closure.
            name(node.nameOffset)
            val namedFields =
                when (node.kind) {
                    4,
                    5,
                    15,
                    19 ->
                        (0 until node.vlen).map { reader.u32(node.extraOffset + it.toLong() * 12) }

                    6,
                    13 -> (0 until node.vlen).map { reader.u32(node.extraOffset + it.toLong() * 8) }

                    else -> emptyList()
                }
            namedFields.forEach(::name)
            pending.addLast(Pending(item.id, true))
            val references =
                when (node.kind) {
                    3 -> listOf(reader.u32(node.extraOffset), reader.u32(node.extraOffset + 4))
                    4,
                    5 ->
                        (0 until node.vlen).map {
                            reader.u32(node.extraOffset + it.toLong() * 12 + 4)
                        }

                    12,
                    14,
                    17 -> listOf(node.sizeOrType)
                    13 ->
                        (0 until node.vlen).map {
                            reader.u32(node.extraOffset + it.toLong() * 8 + 4)
                        }

                    15 ->
                        (0 until node.vlen).map { reader.u32(node.extraOffset + it.toLong() * 12) }

                    8,
                    9,
                    10,
                    11,
                    18 -> listOf(node.sizeOrType)
                    // Pointers terminate recursive type closure; their target ID was range checked.
                    else -> emptyList()
                }
            for (reference in references.asReversed()) {
                metrics?.visit()
                if (reference == 0L) continue
                if (reference > typeCount.toLong()) throw BtfProblem("btf.malformed")
                val child = reference.toInt()
                if (child in active) throw BtfProblem("btf.type_cycle")
                if (child !in visited) pending.addLast(Pending(child, false))
            }
        }
    }

    /** Checks that a requested recovery type name is valid in the indexed BTF string table. */
    internal fun validateRecoveryTypeName(typeName: String, checkpoint: OperationCheckpoint) {
        val matches = namedRecords(typeName, 1 shl 4, checkpoint, includeFaults = true).toList()
        if (matches.size != 1)
            throw BtfProblem(if (matches.isEmpty()) "btf.malformed" else "btf.ambiguous")
        validateRecoveryClosure(matches.single().id, checkpoint)
    }

    /** Checks whether a probe may intersect any recorded malformed or unknown BTF region. */
    internal fun hasRelevantFault(probe: ProbeSpec): Boolean {
        if (unknownSuffix != null) return true
        val (typeName, allowedKinds) =
            when (probe) {
                is ProbeSpec.MemberOffset -> probe.typeName() to setOf(4, 5)
                is ProbeSpec.BtfMemberOffset -> probe.typeName() to setOf(4, 5)
                is ProbeSpec.BtfStructLayout -> probe.typeName() to setOf(4)
                is ProbeSpec.BtfEnumValue -> probe.typeName() to setOf(6, 19)
                is ProbeSpec.BtfTypeSize ->
                    probe.typeName() to
                        setOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19)

                else -> return false
            }
        val target = typeName.toByteArray(Charsets.UTF_8)
        return recordFaults.values.any { fault ->
            fault.kind in allowedKinds &&
                (fault.name == typeName ||
                    (fault.name == null &&
                        runCatching {
                                val record = record(fault.recordId)
                                nameEquals(record.nameOffset, target)
                            }
                            .getOrDefault(true)))
        } || typeName in traversalFaultNames
    }

    /**
     * Collects member-offset candidates for the named type and member path, subject to a candidate
     * limit.
     */
    fun memberOffsets(
        typeName: String,
        path: List<String>,
        maxResults: Int,
        checkpoint: OperationCheckpoint,
        tolerateRecordFaults: Boolean = false
    ): List<Found> {
        val found = ArrayList<Found>()
        memberOffsetsTo(typeName, path, maxResults.toLong(), checkpoint, tolerateRecordFaults) {
            found += it
        }
        return found
    }

    /** Streams member-offset candidates to a callback with a long-valued result limit. */
    fun memberOffsetsTo(
        typeName: String,
        path: List<String>,
        maxResults: Long,
        checkpoint: OperationCheckpoint,
        tolerateRecordFaults: Boolean = false,
        emit: (Found) -> Unit
    ) {
        checkpoint.check()
        val members = path.map { it.toByteArray(Charsets.UTF_8) }
        var count = 0L
        val accept: (Found) -> Unit = {
            if (count >= maxResults) throw BtfProblem("btf.limit_exceeded")
            count++
            emit(it)
        }
        for (record in namedRecords(typeName, STRUCT_OR_UNION_KIND_MASK, checkpoint)) {
            try {
                walkMemberIterative(record, members, checkpoint, accept)
            } catch (problem: BtfProblem) {
                if (!tolerateRecordFaults || problem.code == "btf.limit_exceeded") throw problem
                recordName(record)?.let(traversalFaultNames::add)
            }
        }
    }

    /** Collects candidate sizes for all matching BTF definitions of a type. */
    fun typeSizes(
        typeName: String,
        maxResults: Int,
        checkpoint: OperationCheckpoint,
        tolerateRecordFaults: Boolean = false
    ): List<Found> {
        val found = ArrayList<Found>()
        typeSizesTo(typeName, maxResults.toLong(), checkpoint, tolerateRecordFaults) { found += it }
        return found
    }

    /** Streams matching type sizes to a callback with a long-valued result limit. */
    fun typeSizesTo(
        typeName: String,
        maxResults: Long,
        checkpoint: OperationCheckpoint,
        tolerateRecordFaults: Boolean = false,
        emit: (Found) -> Unit
    ) {
        checkpoint.check()
        var count = 0L
        for (record in namedRecords(typeName, ALL_KIND_MASK, checkpoint)) {
            val size =
                try {
                    sizeOfIterative(record.id, checkpoint)
                } catch (problem: BtfProblem) {
                    if (!tolerateRecordFaults || problem.code == "btf.limit_exceeded") throw problem
                    recordName(record)?.let(traversalFaultNames::add)
                    continue
                } ?: continue
            if (count >= maxResults) throw BtfProblem("btf.limit_exceeded")
            count++
            emit(Found(size, record.offset, 12, record.id, -1))
        }
    }

    /** Collects candidate values for a named enum member across matching type definitions. */
    fun enumValues(
        typeName: String,
        memberName: String,
        maxResults: Int,
        checkpoint: OperationCheckpoint,
        tolerateRecordFaults: Boolean = false
    ): List<Found> {
        val found = ArrayList<Found>()
        enumValuesTo(typeName, memberName, maxResults.toLong(), checkpoint, tolerateRecordFaults) {
            found += it
        }
        return found
    }

    /** Streams matching enum values to a callback with a long-valued result limit. */
    fun enumValuesTo(
        typeName: String,
        memberName: String,
        maxResults: Long,
        checkpoint: OperationCheckpoint,
        tolerateRecordFaults: Boolean = false,
        emit: (Found) -> Unit
    ) {
        checkpoint.check()
        val memberTarget = memberName.toByteArray(Charsets.UTF_8)
        var count = 0L
        for (record in namedRecords(typeName, ENUM_KIND_MASK, checkpoint)) {
            try {
                val stride = if (record.kind == 6) 8 else 12
                for (index in 0 until record.vlen) {
                    metrics?.visit()
                    val offset = record.extraOffset + index.toLong() * stride
                    if (!nameEquals(reader.u32(offset), memberTarget)) continue
                    val value =
                        if (record.kind == 6) {
                            val raw = reader.u32(offset + 4)
                            if (record.flag) raw.toInt().toLong() else raw
                        } else {
                            val low = reader.u32(offset + 4)
                            val high = reader.u32(offset + 8)
                            val raw = low or (high shl 32)
                            if (!record.flag && raw < 0) throw BtfProblem("btf.enum_out_of_range")
                            raw
                        }
                    if (count >= maxResults) throw BtfProblem("btf.limit_exceeded")
                    count++
                    emit(Found(value, offset, stride, record.id, index))
                }
            } catch (problem: BtfProblem) {
                if (!tolerateRecordFaults || problem.code == "btf.limit_exceeded") throw problem
                recordName(record)?.let(traversalFaultNames::add)
            }
        }
    }

    /** Decodes one type record by its BTF type ID. */
    private fun record(typeId: Int): Record {
        if (typeId < 1 || typeId > typeCount) throw BtfProblem("btf.malformed")
        val base = (typeId - 1) / 128
        val page = checkpoints[base / 1024] ?: throw BtfProblem("btf.malformed")
        var cursor = page[base % 1024]
        var id = base * 128 + 1
        while (id < typeId) {
            cursor += recordLengthAt(cursor, typeEnd, reader)
            id++
        }
        return decode(cursor, id, typeEnd, reader).first
    }

    /** Reads every header, but materializes only the records needed by a named lookup. */
    private fun namedRecords(
        typeName: String,
        kindMask: Int,
        checkpoint: OperationCheckpoint,
        includeFaults: Boolean = false
    ): Sequence<Record> = sequence {
        val hits = repeatedNameHits[typeName]
        if (hits != null) {
            metrics?.nameLookupReused()
            checkpoint.check()
            for (id in hits) {
                checkpoint.check()
                if (!includeFaults && id in recordFaults) continue
                val record = record(id)
                if ((kindMask and (1 shl record.kind)) != 0) yield(record)
            }
            return@sequence
        }
        metrics?.nameLookupStarted()
        val targetName = typeName.toByteArray(Charsets.UTF_8)
        var cursor = typeStart
        var id = 1
        while (id <= typeCount) {
            val match = withRecordHeader(cursor, typeEnd, reader) {
                nameOffset, kind, flag, vlen, sizeOrType, recordLength ->
                if ((id and 1023) == 1) checkpoint.check()
                val matches =
                    (includeFaults || id !in recordFaults) &&
                        (kindMask and (1 shl kind)) != 0 &&
                        nameEquals(nameOffset, targetName)
                val record = if (matches) {
                    Record(
                        id = id,
                        offset = cursor,
                        nameOffset = nameOffset,
                        kind = kind,
                        flag = flag,
                        vlen = vlen,
                        sizeOrType = sizeOrType,
                        extraOffset = cursor + 12,
                        length = recordLength.toInt()
                    )
                } else null
                cursor += recordLength
                record
            }
            id++
            if (match != null) yield(match)
        }
    }

    /** Returns an iterator over decoded BTF type records. */
    private fun allRecords(): Iterable<Record> = Iterable {
        object : Iterator<Record> {
            var cursor = typeStart
            var id = 1

            /** Reports whether another type record is available in the indexed table. */
            override fun hasNext(): Boolean = id <= typeCount

            /** Decodes and returns the next type record, advancing the iterator. */
            override fun next(): Record {
                if (!hasNext()) throw NoSuchElementException()
                val (record, length) = decode(cursor, id++, typeEnd, reader)
                cursor += length
                return record
            }
        }
    }

    /** Reuses decoded names within this index, including deterministic malformed-name results. */
    private fun name(offset: Long): String {
        if (offset < 0 || offset >= stringLength) throw BtfProblem("btf.malformed")
        val cache = nameCache
        if (cache != null) {
            val cached = cache[offset]
            if (cached != null || cache.containsKey(offset)) {
                metrics?.nameHit()
                return cached ?: throw BtfProblem("btf.malformed")
            }
        }
        metrics?.nameDecoded()
        val decoded =
            try {
                decodeName(offset)
            } catch (problem: BtfProblem) {
                cacheName(offset, null)
                throw problem
            }
        cacheName(offset, decoded)
        return decoded
    }

    /** Bounds retained character payload separately from map-entry overhead. */
    private fun cacheName(offset: Long, value: String?) {
        val bytes = 2L * (value?.length ?: 0)
        if (bytes > NAME_CACHE_BYTES) return
        val cache = nameCache ?: LinkedHashMap<Long, String?>(16, 0.75f, true).also { nameCache = it }
        val entries = cache.entries.iterator()
        while (cache.size >= NAME_CACHE_ENTRIES || nameCacheBytes + bytes > NAME_CACHE_BYTES) {
            metrics?.visit()
            nameCacheBytes -= 2L * (entries.next().value?.length ?: 0)
            entries.remove()
        }
        cache[offset] = value
        nameCacheBytes += bytes
        metrics?.nameCacheState(cache.size, nameCacheBytes)
    }

    /** Reads a null-terminated UTF-8 name after its offset has been checked. */
    private fun decodeName(offset: Long): String {
        val bytes = java.io.ByteArrayOutputStream()
        var cursor = stringStart + offset
        val end = stringStart + stringLength
        while (cursor < end) {
            val byte = reader.byte(cursor++)
            if (byte == 0.toByte()) {
                val decoded = String(bytes.toByteArray(), Charsets.UTF_8)
                metrics?.bytes(2L * bytes.size() + 2L * decoded.length)
                if ('\uFFFD' in decoded) throw BtfProblem("btf.malformed")
                return decoded
            }
            bytes.write(byte.toInt())
        }
        throw BtfProblem("btf.malformed")
    }

    /** Returns a type's decoded name, or null when its name is absent or malformed. */
    private fun recordName(record: Record): String? =
        try {
            name(record.nameOffset)
        } catch (_: BtfProblem) {
            null
        }

    /** Compares a string-table name with target bytes without allocating a decoded string. */
    private fun nameEquals(offset: Long, target: ByteArray): Boolean {
        if (offset < 0 || offset >= stringLength || target.size.toLong() >= stringLength - offset)
            return false
        val at = stringStart + offset
        // A query must match one complete BTF string, never bytes after its terminator.
        for (i in target.indices)
            if (target[i] == 0.toByte() || reader.byte(at + i) != target[i]) return false
        return reader.byte(at + target.size) == 0.toByte()
    }

    /** Computes the stable hash used to group requested type names for lookup. */
    private fun hashName(bytes: ByteArray): Long {
        metrics?.bytes(bytes.size.toLong())
        var hash = 1_125_899_906_842_597L
        for (byte in bytes) hash = hash * 31 + (byte.toInt() and 255)
        return hash
    }

    /** Hashes a name in the string table while checking the operation checkpoint. */
    private fun hashNameAt(offset: Long, checkpoint: OperationCheckpoint): Long {
        if (offset < 0 || offset >= stringLength) throw BtfProblem("btf.malformed")
        var hash = 1_125_899_906_842_597L
        var cursor = stringStart + offset
        val end = stringStart + stringLength
        var visited = 0
        while (cursor < end) {
            if ((visited++ and 4095) == 0) checkpoint.check()
            val byte = reader.byte(cursor++)
            if (byte == 0.toByte()) return hash
            hash = hash * 31 + (byte.toInt() and 255)
        }
        throw BtfProblem("btf.malformed")
    }

    /** Validates that an offset addresses a usable BTF string-table name. */
    private fun validateName(offset: Long) {
        if (offset < 0 || offset >= stringLength) throw BtfProblem("btf.malformed")
        // A completed ASCII scan proves every in-range offset is a code-point boundary.
        if (validatedAsciiStrings) return
        val value = reader.byte(stringStart + offset).toInt() and 255
        if (value in 0x80..0xbf) throw BtfProblem("btf.malformed")
    }

    /** Checks string-table termination and encoding and records damaged spans. */
    private fun validateStringTable(checkpoint: OperationCheckpoint): List<StringFault> {
        val faults = ArrayList<StringFault>()
        var at = stringStart
        val end = stringStart + stringLength
        var segment = at
        var allAscii = true
        while (at < end) {
            if (((at - stringStart) and 4095L) == 0L) checkpoint.check()
            val value = reader.byte(at)
            if (value < 0) allAscii = false
            if (value == 0.toByte()) {
                val malformed = malformedUtf8(segment, at, checkpoint)
                if (malformed != null) {
                    val unknownStart = Math.addExact(malformed.first, malformed.second)
                    faults +=
                        StringFault(
                            malformed.first,
                            malformed.second,
                            at,
                            unknownStart.takeIf { at > it },
                            at - unknownStart)
                }
                at++
                segment = at
            } else at++
        }
        if (segment < end) faults += StringFault(null, 0, null, segment, end - segment)
        validatedAsciiStrings = allAscii && faults.isEmpty()
        return faults
    }

    /** Finds the first malformed UTF-8 sequence in a string-table span. */
    private fun malformedUtf8(
        start: Long,
        end: Long,
        checkpoint: OperationCheckpoint
    ): Pair<Long, Long>? {
        var at = start
        var sequenceStart = start
        var pending = 0
        var codePoint = 0
        var minimum = 0
        while (at < end) {
            if (((at - start) and 4095L) == 0L) checkpoint.check()
            val value = reader.byte(at++).toInt() and 255
            if (pending == 0) {
                when {
                    value < 128 -> Unit
                    value in 0xc2..0xdf -> {
                        sequenceStart = at - 1
                        pending = 1
                        codePoint = value and 31
                        minimum = 128
                    }

                    value in 0xe0..0xef -> {
                        sequenceStart = at - 1
                        pending = 2
                        codePoint = value and 15
                        minimum = 2048
                    }

                    value in 0xf0..0xf4 -> {
                        sequenceStart = at - 1
                        pending = 3
                        codePoint = value and 7
                        minimum = 65536
                    }

                    else -> return (at - 1) to 1L
                }
            } else {
                if (value !in 0x80..0xbf) return sequenceStart to (at - sequenceStart)
                codePoint = (codePoint shl 6) or (value and 63)
                pending--
                if (pending == 0 &&
                    (codePoint < minimum ||
                        codePoint > 0x10ffff ||
                        codePoint in 0xd800..0xdfff ||
                        codePoint == 0xfffd))
                    return sequenceStart to (at - sequenceStart)
            }
        }
        return if (pending == 0) null else sequenceStart to (end - sequenceStart)
    }

    companion object {
        private const val STRUCT_OR_UNION_KIND_MASK = (1 shl 4) or (1 shl 5)
        private const val ENUM_KIND_MASK = (1 shl 6) or (1 shl 19) // BTF_KIND_ENUM and BTF_KIND_ENUM64.
        private const val ALL_KIND_MASK = -1
        private const val NAME_CACHE_ENTRIES = 4096
        private const val NAME_CACHE_BYTES = 1_048_576L

        /** Returns the number of checkpoint pages needed to scan a type of the supplied length. */
        internal fun checkpointPageCount(typeLength: Long): Int {
            if (typeLength < 0 || typeLength > 0xffff_ffffL) throw BtfProblem("btf.limit_exceeded")
            val possibleTypes = Math.addExact(typeLength, 11L) / 12L
            val checkpointCount = (possibleTypes + 127) / 128
            val pages = (checkpointCount + 1023) / 1024
            if (pages > Int.MAX_VALUE) throw BtfProblem("btf.limit_exceeded")
            return pages.toInt()
        }

        /** Parses an in-memory BTF byte array and applies the configured extraction limits. */
        fun parse(
            bytes: ByteArray,
            endianness: Endianness,
            limits: ExtractionLimits,
            checkpoint: OperationCheckpoint
        ): BtfIndex =
            parse(
                BtfByteReader.Memory(ByteBuffer.wrap(bytes), endianness),
                endianness,
                limits,
                checkpoint,
                false)

        /**
         * Parses BTF from a byte reader with optional streaming, metrics, and partial-prefix
         * handling.
         */
        fun parse(
            reader: BtfByteReader,
            endianness: Endianness,
            limits: ExtractionLimits,
            checkpoint: OperationCheckpoint,
            streaming: Boolean,
            metrics: BtfScanMetrics? = reader.metrics,
            allowPartialPrefix: Boolean = false
        ): BtfIndex {
            checkpoint.check()
            /** Builds a BTF parsing problem annotated with the byte ranges already checked. */
            fun headerProblem(
                checked: List<BtfByteSpan>,
                code: String = "btf.malformed"
            ): BtfProblem {
                val sorted = checked.sortedBy { it.offset }
                val unknown = ArrayList<BtfByteSpan>()
                var cursor = 0L
                for (span in sorted) {
                    if (span.offset > cursor) unknown += BtfByteSpan(cursor, span.offset - cursor)
                    cursor = Math.addExact(span.offset, span.length)
                }
                if (cursor < reader.size) unknown += BtfByteSpan(cursor, reader.size - cursor)
                return BtfProblem(code, sorted, unknown)
            }
            if (reader.size < 24) throw headerProblem(emptyList())
            val magic0 = reader.byte(0).toInt() and 255
            if (magic0 != if (endianness == Endianness.LITTLE) 0x9f else 0xeb)
                throw headerProblem(listOf(BtfByteSpan(0, 1)))
            val magic1 = reader.byte(1).toInt() and 255
            if (magic1 != if (endianness == Endianness.LITTLE) 0xeb else 0x9f)
                throw headerProblem(listOf(BtfByteSpan(0, 2)))
            val version = reader.byte(2).toInt() and 255
            val flags = reader.byte(3).toInt() and 255
            if (version != 1 || flags != 0) throw headerProblem(listOf(BtfByteSpan(0, 4)))
            val headerLength = reader.u32(4)
            val checkedHeader = arrayListOf(BtfByteSpan(0, 4), BtfByteSpan(4, 4))
            val typeOffset = reader.u32(8)
            checkedHeader += BtfByteSpan(8, 4)
            val typeStart = headerLength + typeOffset
            val typeLength = reader.u32(12)
            checkedHeader += BtfByteSpan(12, 4)
            val typeEnd = typeStart + typeLength
            val stringStart = headerLength + reader.u32(16)
            checkedHeader += BtfByteSpan(16, 4)
            val stringLength = reader.u32(20)
            checkedHeader += BtfByteSpan(20, 4)
            if (headerLength < 24 ||
                typeOffset % 4 != 0L ||
                stringLength < 1 ||
                typeEnd > stringStart ||
                stringStart + stringLength > reader.size)
                throw headerProblem(checkedHeader)
            if (!streaming &&
                (stringLength > limits.maxBtfStringBytes().toBits() ||
                    stringLength > limits.maxTemporaryBytes().toBits() ||
                    stringLength > Int.MAX_VALUE))
                throw BtfProblem("btf.limit_exceeded")
            if (reader.byte(stringStart) != 0.toByte())
                throw headerProblem(checkedHeader + BtfByteSpan(stringStart, 1))
            if (!allowPartialPrefix && reader.byte(stringStart + stringLength - 1) != 0.toByte())
                throw headerProblem(checkedHeader + BtfByteSpan(stringStart + stringLength - 1, 1))
            val pageCount = checkpointPageCount(typeLength)
            val checkpoints = arrayOfNulls<LongArray>(pageCount)
            var allocatedPages = 0
            var cursor = typeStart
            var id = 1
            var unknownSuffix: UnknownSuffix? = null
            while (cursor < typeEnd) {
                if ((id and 1023) == 1) checkpoint.check()
                if ((id - 1) % 128 == 0) {
                    val index = (id - 1) / 128
                    val page = index / 1024
                    if (checkpoints[page] == null) {
                        checkpoints[page] = LongArray(1024)
                        allocatedPages++
                        metrics?.checkpoint(allocatedPages)
                    }
                    checkpoints[page]!![index % 1024] = cursor
                }
                val length =
                    try {
                        recordLengthAt(cursor, typeEnd, reader)
                    } catch (problem: BtfProblem) {
                        if (!allowPartialPrefix ||
                            id == 1 ||
                            problem.code !in setOf("btf.malformed", "btf.kind_unsupported")) {
                            if (allowPartialPrefix &&
                                id == 1 &&
                                problem.code in setOf("btf.malformed", "btf.kind_unsupported"))
                                throw headerProblem(checkedHeader, problem.code)
                            throw problem
                        }
                        unknownSuffix = UnknownSuffix(cursor, typeEnd, problem.code)
                        break
                    }
                if (!streaming &&
                    (id > limits.maxBtfTypes() ||
                        stringLength + id.toLong() * 64L > limits.maxTemporaryBytes().toBits()))
                    throw BtfProblem("btf.limit_exceeded")
                cursor += length
                id++
            }
            val count = id - 1
            val validatedTypeEnd = unknownSuffix?.start ?: typeEnd
            metrics?.typePass()
            val index =
                BtfIndex(
                    reader,
                    stringStart,
                    stringLength,
                    typeStart,
                    validatedTypeEnd,
                    count,
                    checkpoints,
                    if (streaming && !allowPartialPrefix) Int.MAX_VALUE
                    else limits.maxBtfNestingDepth(),
                    metrics,
                    unknownSuffix)
            val stringFaults = index.validateStringTable(checkpoint)
            if (stringFaults.isNotEmpty() && !allowPartialPrefix) throw BtfProblem("btf.malformed")
            index.stringFaults = stringFaults
            metrics?.sample()
            /** Validates a BTF type reference and optionally permits the void type ID. */
            fun typeRef(value: Long, allowVoid: Boolean = false) {
                metrics?.visit()
                if (value == 0L && allowVoid) return
                if (value < 1L || value > count.toLong()) throw BtfProblem("btf.malformed")
            }

            val faults = LinkedHashMap<Int, RecordFault>()
            val cleanStrings = stringFaults.isEmpty()
            for (record in index.allRecords()) {
                if ((record.id and 1023) == 1) checkpoint.check()
                var fault: BtfProblem? = null
                var faultOffset = record.offset
                var faultLength = 4
                val name =
                    try {
                        faultOffset = record.offset
                        if (record.nameOffset >= stringLength) throw BtfProblem("btf.malformed")
                        index.validateName(record.nameOffset)
                        // A clean table already proves termination and encoding. The boundary
                        // check above also permits valid suffixes without decoding them again.
                        if (cleanStrings) null else index.name(record.nameOffset)
                    } catch (problem: BtfProblem) {
                        fault = problem
                        null
                    }
                val validName = fault == null
                if (fault == null)
                    try {
                        when (record.kind) {
                            2,
                            13,
                            8,
                            9,
                            10,
                            11,
                            18 -> {
                                faultOffset = record.offset + 8
                                typeRef(record.sizeOrType, true)
                            }

                            12,
                            14,
                            17 -> {
                                faultOffset = record.offset + 8
                                typeRef(record.sizeOrType)
                            }

                            3 -> {
                                faultOffset = record.extraOffset
                                typeRef(reader.u32(record.extraOffset))
                                faultOffset = record.extraOffset + 4
                                typeRef(reader.u32(record.extraOffset + 4))
                            }

                            4,
                            5,
                            15 ->
                                for (member in 0 until record.vlen) {
                                    metrics?.visit()
                                    val at =
                                        record.extraOffset +
                                            member.toLong() * 12 +
                                            if (record.kind == 15) 0 else 4
                                    faultOffset = at
                                    typeRef(reader.u32(at))
                                }
                        }
                        val stride =
                            when (record.kind) {
                                4,
                                5,
                                15,
                                19 -> 12
                                6,
                                13 -> 8
                                else -> 0
                            }
                        if (stride != 0)
                            for (member in 0 until record.vlen) {
                                metrics?.visit()
                                val at = record.extraOffset + member.toLong() * stride
                                faultOffset = at
                                index.validateName(reader.u32(at))
                            }
                    } catch (problem: BtfProblem) {
                        fault = problem
                    }
                fault?.let { problem ->
                    val diagnosticName =
                        if (cleanStrings && validName) index.name(record.nameOffset) else name
                    faults[record.id] =
                        RecordFault(
                            record.id,
                            record.kind,
                            diagnosticName,
                            faultOffset,
                            faultLength,
                            problem.code)
                }
            }
            metrics?.typePass()
            checkpoint.check()
            return if (faults.isEmpty()) index
            else
                BtfIndex(
                    reader,
                    stringStart,
                    stringLength,
                    typeStart,
                    validatedTypeEnd,
                    count,
                    checkpoints,
                    if (streaming && !allowPartialPrefix) Int.MAX_VALUE
                    else limits.maxBtfNestingDepth(),
                    metrics,
                    unknownSuffix,
                    faults,
                    stringFaults,
                    index.validatedAsciiStrings)
        }

        /** Decodes a BTF type record at the cursor and returns the next record offset. */
        private fun decode(
            cursor: Long,
            id: Int,
            end: Long,
            reader: BtfByteReader
        ): Pair<Record, Long> =
            withRecordHeader(cursor, end, reader) { nameOffset, kind, flag, vlen, sizeOrType, length ->
                Record(id, cursor, nameOffset, kind, flag, vlen, sizeOrType,
                    cursor + 12, length.toInt()) to length
            }

        private fun recordLengthAt(cursor: Long, end: Long, reader: BtfByteReader): Long =
            withRecordHeader(cursor, end, reader) { _, _, _, _, _, length -> length }

        // Even length-only callers read all three fields, preserving read failures and metrics.
        private inline fun <T> withRecordHeader(
            cursor: Long,
            end: Long,
            reader: BtfByteReader,
            consume: (Long, Int, Boolean, Int, Long, Long) -> T
        ): T {
            reader.metrics?.visit()
            if (end - cursor < 12) throw BtfProblem("btf.malformed")
            val nameOffset = reader.u32(cursor)
            val info = reader.u32(cursor + 4)
            val sizeOrType = reader.u32(cursor + 8)
            val kind = ((info ushr 24) and 31).toInt()
            val flag = (info and 0x8000_0000L) != 0L
            val vlen = (info and 0xffffL).toInt()
            val extra =
                when (kind) {
                    1,
                    14,
                    17 -> 4L
                    3 -> 12L
                    4,
                    5,
                    15,
                    19 -> 12L * vlen
                    6,
                    13 -> 8L * vlen
                    2,
                    7,
                    8,
                    9,
                    10,
                    11,
                    12,
                    16,
                    18 -> 0L
                    else -> throw BtfProblem("btf.kind_unsupported")
                }
            val length = 12L + extra
            if (length > end - cursor) throw BtfProblem("btf.malformed")
            return consume(nameOffset, kind, flag, vlen, sizeOrType, length)
        }
    }
}
