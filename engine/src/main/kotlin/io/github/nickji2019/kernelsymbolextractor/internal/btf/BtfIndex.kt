package io.github.nickji2019.kernelsymbolextractor.internal.btf

import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.FactQuery
import io.github.nickji2019.kernelsymbolextractor.api.LayoutMember
import io.github.nickji2019.kernelsymbolextractor.api.LayoutType
import io.github.nickji2019.kernelsymbolextractor.api.LayoutShape
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.internal.ExtractionLimits
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import java.nio.ByteBuffer

internal class BtfProblem(val code: String) : RuntimeException()

/** One parsed BTF blob. All offsets exposed to the provider are relative to this blob. */
internal class BtfIndex private constructor(
    private val reader: BtfByteReader,
    private val stringStart: Long,
    private val stringLength: Long,
    private val typeStart: Long,
    private val typeEnd: Long,
    private val typeCount: Int,
    private val checkpoints: Array<LongArray?>,
    private val maxDepth: Int,
    private val metrics: BtfScanMetrics?,
) {
    internal data class Found(val value: Long, val recordOffset: Long, val recordLength: Int,
        val typeId: Int, val memberIndex: Int)
    internal data class LayoutFound(val layout: LayoutType.StructType,
        val recordOffset: Long, val recordLength: Int)
    internal sealed interface LayoutStep {
        data class Begin(val shape: LayoutShape) : LayoutStep
        data class Member(val name: String, val bitOffset: Long, val bitWidth: Int) : LayoutStep
        data object End : LayoutStep
    }

    /** Index only requested names in one table walk, then visit hits in request order. */
    fun scanQueries(queries: List<FactQuery<*>>, checkpoint: OperationCheckpoint,
        emit: (Int, Found) -> Unit,
        emitLayout: (Int, Found, (((LayoutStep) -> Unit) -> Unit)) -> Unit,
        finish: (Int, Boolean, BtfProblem?) -> Unit) {
        val names = LinkedHashMap<String, ByteArray>()
        for (query in queries) {
            val name = when (query) {
                is FactQuery.MemberOffset -> query.typeName()
                is FactQuery.TypeSize -> query.typeName()
                is FactQuery.EnumValue -> query.typeName()
                is FactQuery.StructLayout -> query.typeName()
                else -> throw BtfProblem("btf.stream_scalar_only")
            }
            names.putIfAbsent(name, name.toByteArray(Charsets.UTF_8))
        }
        val hits = names.keys.associateWith { ArrayList<Int>() }
        val namesByHash = names.entries.groupBy { hashName(it.value) }
        val hashCache = object : LinkedHashMap<Long, Long>(4096, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Long>?) = size > 4096
        }
        for (record in allRecords()) {
            if ((record.id and 1023) == 1) checkpoint.check()
            val hash = hashCache.getOrPut(record.nameOffset) {
                hashNameAt(record.nameOffset, checkpoint)
            }
            for ((name, bytes) in namesByHash[hash].orEmpty()) {
                if (nameEquals(record.nameOffset, bytes)) hits.getValue(name).add(record.id)
            }
        }
        metrics?.typePass()
        for ((ordinal, query) in queries.withIndex()) {
            checkpoint.check()
            var found = false
            try {
                val name = when (query) {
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
                        is FactQuery.MemberOffset -> if (record.kind == 4 || record.kind == 5) {
                            val path = query.memberPath().map { it.toByteArray(Charsets.UTF_8) }
                            walkMemberIterative(record, path, checkpoint) { found = true; emit(ordinal, it) }
                        }
                        is FactQuery.TypeSize -> {
                            val size = sizeOfIterative(record.id, checkpoint)
                            if (size != null) {
                                found = true
                                emit(ordinal, Found(size, record.offset, 12, record.id, -1))
                            }
                        }
                        is FactQuery.EnumValue -> if (record.kind == 6 || record.kind == 19) {
                            val target = query.memberName().toByteArray(Charsets.UTF_8)
                            val stride = if (record.kind == 6) 8 else 12
                            for (index in 0 until record.vlen) {
                                val offset = record.extraOffset + index.toLong() * stride
                                if (!nameEquals(reader.u32(offset), target)) continue
                                val value = if (record.kind == 6) {
                                    val raw = reader.u32(offset + 4)
                                    if (record.flag) raw.toInt().toLong() else raw
                                } else {
                                    val raw = reader.u32(offset + 4) or
                                        (reader.u32(offset + 8) shl 32)
                                    if (!record.flag && raw < 0) throw BtfProblem("btf.enum_out_of_range")
                                    raw
                                }
                                found = true
                                emit(ordinal, Found(value, offset, stride, record.id, index))
                            }
                        }
                        is FactQuery.StructLayout -> if (record.kind == 4) {
                            emitLayout(ordinal, Found(0, record.offset, 12 + record.vlen * 12,
                                record.id, -1)) { steps -> streamLayout(record.id, checkpoint, steps) }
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

    private data class LayoutFrame(val record: Record, var next: Int = 0,
        val names: HashSet<String>? = null)

    private fun streamLayout(rootId: Int, checkpoint: OperationCheckpoint,
        emit: (LayoutStep) -> Unit) {
        val stack = ArrayDeque<LayoutFrame>()
        val active = HashSet<Int>()
        fun leaf(shape: LayoutShape) {
            emit(LayoutStep.Begin(shape))
            emit(LayoutStep.End)
        }
        fun enter(startId: Long) {
            checkpoint.check()
            val aliases = HashSet<Int>()
            var id = startId
            while (true) {
                if (id == 0L) { leaf(LayoutShape.Unsupported(io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("btf.void_type"))); return }
                if (id < 1 || id > typeCount) throw BtfProblem("btf.malformed")
                if (!aliases.add(id.toInt()) || id.toInt() in active) {
                    leaf(LayoutShape.Unsupported(io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("btf.type_cycle")))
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
                        if (offset != 0L || bits != record.sizeOrType.toInt() * 8 ||
                            bits !in setOf(8, 16, 32, 64))
                            leaf(LayoutShape.Unsupported(io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("btf.int_unsupported")))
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
                        emit(LayoutStep.Begin(LayoutShape.Struct(name(record.nameOffset),
                            UInt64.fromBits(record.sizeOrType), record.vlen)))
                        active.add(record.id)
                        stack.addLast(LayoutFrame(record, names = HashSet()))
                    }
                    else -> leaf(LayoutShape.Unsupported(io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("btf.kind_unsupported")))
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
                else { emit(LayoutStep.End); active.remove(record.id); stack.removeLast() }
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
            val unsupported = when {
                memberName.isEmpty() -> "btf.anonymous_member"
                !frame.names!!.add(memberName) -> "btf.duplicate_member"
                bitWidth != 0 || bitOffset % 8 != 0L -> "btf.bitfield_unsupported"
                else -> null
            }
            if (unsupported != null)
                leaf(LayoutShape.Unsupported(io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(unsupported)))
            else enter(reader.u32(at + 4))
        }
    }

    private data class MemberFrame(val record: Record, val pathIndex: Int,
        val baseBits: Long, var next: Int = 0)

    private fun walkMemberIterative(root: Record, path: List<ByteArray>,
        checkpoint: OperationCheckpoint, emit: (Found) -> Unit) {
        val stack = ArrayDeque<MemberFrame>()
        val active = HashSet<Int>()
        stack.addLast(MemberFrame(root, 0, 0))
        active.add(root.id)
        metrics?.path(stack.size)
        while (stack.isNotEmpty()) {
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
            val total = try { Math.addExact(frame.baseBits, bitOffset) }
                catch (_: ArithmeticException) { throw BtfProblem("btf.offset_overflow") }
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

    private fun resolveIterative(startId: Long, checkpoint: OperationCheckpoint): Record? {
        if (startId == 0L) return null
        val seen = HashSet<Int>()
        var id = startId
        while (true) {
            checkpoint.check()
            if (seen.size > maxDepth) throw BtfProblem("btf.depth_limit")
            if (id < 1 || id > typeCount || !seen.add(id.toInt())) throw BtfProblem("btf.type_cycle")
            val record = record(id.toInt())
            if (record.kind !in setOf(8, 9, 10, 11, 18)) return record
            id = record.sizeOrType
            if (id == 0L) return null
        }
    }

    private fun sizeOfIterative(startId: Int, checkpoint: OperationCheckpoint): Long? {
        val seen = HashSet<Int>()
        var id = startId.toLong()
        var multiplier = 1L
        var multiplierOverflow = false
        while (id != 0L) {
            checkpoint.check()
            if (seen.size > maxDepth) throw BtfProblem("btf.depth_limit")
            if (id < 1 || id > typeCount || !seen.add(id.toInt())) throw BtfProblem("btf.type_cycle")
            val record = record(id.toInt())
            when (record.kind) {
                1, 4, 5, 6, 16, 19 -> return try {
                    if (multiplierOverflow) throw ArithmeticException()
                    Math.multiplyExact(record.sizeOrType, multiplier)
                } catch (_: ArithmeticException) { throw BtfProblem("btf.size_overflow") }
                2 -> return try {
                    if (multiplierOverflow) throw ArithmeticException()
                    Math.multiplyExact(8L, multiplier)
                }
                    catch (_: ArithmeticException) { throw BtfProblem("btf.size_overflow") }
                3 -> {
                    val count = reader.u32(record.extraOffset + 8)
                    if (count == 0L) { multiplier = 0L; multiplierOverflow = false }
                    else if (!multiplierOverflow) try {
                        multiplier = Math.multiplyExact(multiplier, count)
                    } catch (_: ArithmeticException) { multiplierOverflow = true }
                    id = reader.u32(record.extraOffset)
                }
                8, 9, 10, 11, 18 -> id = record.sizeOrType
                else -> return null
            }
        }
        return null
    }

    fun structLayout(typeName: String, checkpoint: OperationCheckpoint): LayoutFound? {
        checkpoint.check()
        val matches = allRecords().filter { it.kind == 4 && name(it.nameOffset) == typeName }
        if (matches.size > 1) throw BtfProblem("btf.ambiguous")
        val record = matches.singleOrNull() ?: return null
        val layout = layoutOf(record.id, checkpoint) as? LayoutType.StructType
            ?: throw BtfProblem("btf.malformed")
        return LayoutFound(layout, record.offset, 12 + 12 * record.vlen)
    }

    private data class LayoutMemberShape(val name: String, val byteOffset: Long,
        val bitWidth: Int, val typeId: Int?, val fixed: LayoutType?)
    private data class LayoutBuildFrame(val record: Record, val childIds: List<Int?>,
        val values: MutableList<LayoutType?>, val members: List<LayoutMemberShape>?) {
        var nextChild = 0
    }

    private fun layoutOf(typeId: Int, checkpoint: OperationCheckpoint): LayoutType {
        val stack = java.util.ArrayDeque<LayoutBuildFrame>()
        val active = HashSet<Int>()
        var requested: Int? = typeId
        var result: LayoutType? = null
        while (true) {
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
                            result = if (offset != 0L || bits != current.sizeOrType.toInt() * 8 ||
                                bits !in setOf(8, 16, 32, 64)) LayoutType.UnsupportedType("btf.int_unsupported")
                                else LayoutType.IntegerType(bits, encoding and 0x01000000L != 0L)
                        }
                        2 -> { active.remove(id); result = LayoutType.PointerType() }
                        8, 9, 10, 11, 18 -> {
                            val frame = LayoutBuildFrame(current, listOf(current.sizeOrType.toInt()),
                                mutableListOf(null), null)
                            stack.addLast(frame)
                            requested = current.sizeOrType.toInt()
                        }
                        3 -> {
                            val count = reader.u32(current.extraOffset + 8)
                            if (count > Int.MAX_VALUE.toLong()) {
                                active.remove(id)
                                result = LayoutType.UnsupportedType("btf.array_unrepresentable")
                            } else {
                                val frame = LayoutBuildFrame(current,
                                    listOf(reader.u32(current.extraOffset).toInt()), mutableListOf(null), null)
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
                                checkpoint.check()
                                val at = current.extraOffset + index.toLong() * 12L
                                val memberName = name(reader.u32(at))
                                val encoded = reader.u32(at + 8)
                                val bitOffset = if (current.flag) encoded and 0x00ff_ffffL else encoded
                                val bitSize = if (current.flag) encoded ushr 24 else 0L
                                val memberType = reader.u32(at + 4).toInt()
                                val fixed = when {
                                    memberName.isEmpty() -> LayoutType.UnsupportedType("btf.anonymous_member")
                                    !names.add(memberName) -> LayoutType.UnsupportedType("btf.duplicate_member")
                                    bitSize != 0L || bitOffset % 8L != 0L ->
                                        LayoutType.UnsupportedType("btf.bitfield_unsupported")
                                    else -> null
                                }
                                shapes += LayoutMemberShape(memberName, bitOffset / 8L,
                                    bitSize.toInt(), if (fixed == null) memberType else null, fixed)
                                childIds += if (fixed == null) memberType else null
                                values += fixed
                            }
                            val frame = LayoutBuildFrame(current, childIds, values, shapes)
                            stack.addLast(frame)
                            val next = nextLayoutChild(frame)
                            if (next == null) {
                                stack.removeLast(); active.remove(id)
                                result = buildLayout(frame)
                            } else {
                                frame.nextChild = next
                                requested = childIds[next]
                            }
                        }
                        else -> { active.remove(id); result = LayoutType.UnsupportedType("btf.kind_unsupported") }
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

    private fun nextLayoutChild(frame: LayoutBuildFrame): Int? =
        frame.values.indices.firstOrNull { frame.childIds[it] != null && frame.values[it] == null }

    private fun buildLayout(frame: LayoutBuildFrame): LayoutType = when (frame.record.kind) {
        8, 9, 10, 11, 18 -> frame.values.single()!!
        3 -> {
            val count = reader.u32(frame.record.extraOffset + 8).toInt()
            val element = frame.values.single()!!
            if (element is LayoutType.IntegerType || element is LayoutType.PointerType)
                LayoutType.ArrayType(element, count)
            else LayoutType.UnsupportedType("btf.array_element_unsupported")
        }
        4 -> LayoutType.StructType(name(frame.record.nameOffset),
            UInt64.fromBits(frame.record.sizeOrType), frame.members!!.mapIndexed { index, member ->
                LayoutMember(member.name, UInt64.fromBits(member.byteOffset), member.bitWidth,
                    member.fixed ?: frame.values[index]!!)
            })
        else -> throw IllegalStateException("not a compound BTF layout node")
    }

    private data class Record(val id: Int, val offset: Long, val nameOffset: Long,
        val kind: Int, val flag: Boolean, val vlen: Int, val sizeOrType: Long,
        val extraOffset: Long)

    fun memberOffsets(typeName: String, path: List<String>, maxResults: Int,
        checkpoint: OperationCheckpoint): List<Found> {
        val found = ArrayList<Found>()
        memberOffsetsTo(typeName, path, maxResults.toLong(), checkpoint) { found += it }
        return found
    }

    fun memberOffsetsTo(typeName: String, path: List<String>, maxResults: Long,
        checkpoint: OperationCheckpoint, emit: (Found) -> Unit) {
        checkpoint.check()
        val target = typeName.toByteArray(Charsets.UTF_8)
        val members = path.map { it.toByteArray(Charsets.UTF_8) }
        var count = 0L
        val accept: (Found) -> Unit = {
            if (count >= maxResults) throw BtfProblem("btf.limit_exceeded")
            count++
            emit(it)
        }
        for (record in allRecords()) {
            if ((record.id and 1023) == 1) checkpoint.check()
            if ((record.kind == 4 || record.kind == 5) && nameEquals(record.nameOffset, target)) {
                walkMemberIterative(record, members, checkpoint, accept)
            }
        }
    }

    fun typeSizes(typeName: String, maxResults: Int, checkpoint: OperationCheckpoint): List<Found> {
        val found = ArrayList<Found>()
        typeSizesTo(typeName, maxResults.toLong(), checkpoint) { found += it }
        return found
    }

    fun typeSizesTo(typeName: String, maxResults: Long, checkpoint: OperationCheckpoint,
        emit: (Found) -> Unit) {
        checkpoint.check()
        val target = typeName.toByteArray(Charsets.UTF_8)
        var count = 0L
        for (record in allRecords()) {
            if ((record.id and 1023) == 1) checkpoint.check()
            if (!nameEquals(record.nameOffset, target)) continue
            val size = sizeOfIterative(record.id, checkpoint) ?: continue
            if (count >= maxResults) throw BtfProblem("btf.limit_exceeded")
            count++
            emit(Found(size, record.offset, 12, record.id, -1))
        }
    }

    fun enumValues(typeName: String, memberName: String, maxResults: Int,
        checkpoint: OperationCheckpoint): List<Found> {
        val found = ArrayList<Found>()
        enumValuesTo(typeName, memberName, maxResults.toLong(), checkpoint) { found += it }
        return found
    }

    fun enumValuesTo(typeName: String, memberName: String, maxResults: Long,
        checkpoint: OperationCheckpoint, emit: (Found) -> Unit) {
        checkpoint.check()
        val target = typeName.toByteArray(Charsets.UTF_8)
        val memberTarget = memberName.toByteArray(Charsets.UTF_8)
        var count = 0L
        for (record in allRecords()) {
            if ((record.id and 1023) == 1) checkpoint.check()
            if ((record.kind != 6 && record.kind != 19) || !nameEquals(record.nameOffset, target)) continue
            val stride = if (record.kind == 6) 8 else 12
            for (index in 0 until record.vlen) {
                val offset = record.extraOffset + index.toLong() * stride
                if (!nameEquals(reader.u32(offset), memberTarget)) continue
                val value = if (record.kind == 6) {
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
        }
    }

    private fun record(typeId: Int): Record {
        if (typeId < 1 || typeId > typeCount) throw BtfProblem("btf.malformed")
        val base = (typeId - 1) / 128
        val page = checkpoints[base / 1024] ?: throw BtfProblem("btf.malformed")
        var cursor = page[base % 1024]
        var id = base * 128 + 1
        while (id < typeId) {
            cursor += decode(cursor, id, typeEnd, reader).second
            id++
        }
        return decode(cursor, id, typeEnd, reader).first
    }

    private fun allRecords(): Iterable<Record> = Iterable {
        object : Iterator<Record> {
            var cursor = typeStart
            var id = 1
            override fun hasNext(): Boolean = id <= typeCount
            override fun next(): Record {
                if (!hasNext()) throw NoSuchElementException()
                val (record, length) = decode(cursor, id++, typeEnd, reader)
                cursor += length
                return record
            }
        }
    }

    private fun name(offset: Long): String {
        if (offset < 0 || offset >= stringLength) throw BtfProblem("btf.malformed")
        val bytes = java.io.ByteArrayOutputStream()
        var cursor = stringStart + offset
        val end = stringStart + stringLength
        while (cursor < end) {
            val byte = reader.byte(cursor++)
            if (byte == 0.toByte()) {
                val decoded = String(bytes.toByteArray(), Charsets.UTF_8)
                if ('\uFFFD' in decoded) throw BtfProblem("btf.malformed")
                return decoded
            }
            bytes.write(byte.toInt())
        }
        throw BtfProblem("btf.malformed")
    }

    private fun nameEquals(offset: Long, target: ByteArray): Boolean {
        if (offset < 0 || offset >= stringLength || target.size.toLong() >= stringLength - offset)
            return false
        val at = stringStart + offset
        for (i in target.indices) if (reader.byte(at + i) != target[i]) return false
        return reader.byte(at + target.size) == 0.toByte()
    }

    private fun hashName(bytes: ByteArray): Long {
        var hash = 1_125_899_906_842_597L
        for (byte in bytes) hash = hash * 31 + (byte.toInt() and 255)
        return hash
    }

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

    private fun validateName(offset: Long) {
        if (offset < 0 || offset >= stringLength) throw BtfProblem("btf.malformed")
        val value = reader.byte(stringStart + offset).toInt() and 255
        if (value in 0x80..0xbf) throw BtfProblem("btf.malformed")
    }

    private fun validateStringTable(checkpoint: OperationCheckpoint) {
        var at = stringStart
        val end = stringStart + stringLength
        var pending = 0
        var codePoint = 0
        var minimum = 0
        while (at < end) {
            if (((at - stringStart) and 4095L) == 0L) checkpoint.check()
            val value = reader.byte(at++).toInt() and 255
            if (value == 0) {
                if (pending != 0) throw BtfProblem("btf.malformed")
                continue
            }
            if (pending == 0) {
                when {
                    value < 128 -> Unit
                    value in 0xc2..0xdf -> { pending = 1; codePoint = value and 31; minimum = 128 }
                    value in 0xe0..0xef -> { pending = 2; codePoint = value and 15; minimum = 2048 }
                    value in 0xf0..0xf4 -> { pending = 3; codePoint = value and 7; minimum = 65536 }
                    else -> throw BtfProblem("btf.malformed")
                }
            } else {
                if (value !in 0x80..0xbf) throw BtfProblem("btf.malformed")
                codePoint = (codePoint shl 6) or (value and 63)
                pending--
                if (pending == 0 && (codePoint < minimum || codePoint > 0x10ffff ||
                    codePoint in 0xd800..0xdfff || codePoint == 0xfffd))
                    throw BtfProblem("btf.malformed")
            }
        }
        if (pending != 0) throw BtfProblem("btf.malformed")
    }

    companion object {
        internal fun checkpointPageCount(typeLength: Long): Int {
            if (typeLength < 0 || typeLength > 0xffff_ffffL)
                throw BtfProblem("btf.limit_exceeded")
            val possibleTypes = typeLength / 12
            val checkpointCount = (possibleTypes + 127) / 128
            val pages = (checkpointCount + 1023) / 1024
            if (pages > Int.MAX_VALUE) throw BtfProblem("btf.limit_exceeded")
            return pages.toInt()
        }

        fun parse(bytes: ByteArray, endianness: Endianness,
            limits: ExtractionLimits, checkpoint: OperationCheckpoint): BtfIndex =
            parse(BtfByteReader.Memory(ByteBuffer.wrap(bytes), endianness), endianness,
                limits, checkpoint, false)

        fun parse(reader: BtfByteReader, endianness: Endianness,
            limits: ExtractionLimits, checkpoint: OperationCheckpoint, streaming: Boolean,
            metrics: BtfScanMetrics? = null): BtfIndex {
            checkpoint.check()
            if (reader.size < 24 ||
                (reader.byte(0).toInt() and 255) !=
                    (if (endianness == Endianness.LITTLE) 0x9f else 0xeb) ||
                (reader.byte(1).toInt() and 255) !=
                    (if (endianness == Endianness.LITTLE) 0xeb else 0x9f) ||
                reader.byte(2).toInt() != 1 || reader.byte(3).toInt() != 0)
                throw BtfProblem("btf.malformed")
            val headerLength = reader.u32(4)
            val typeOffset = reader.u32(8)
            val typeStart = headerLength + typeOffset
            val typeLength = reader.u32(12)
            val typeEnd = typeStart + typeLength
            val stringStart = headerLength + reader.u32(16)
            val stringLength = reader.u32(20)
            if (headerLength < 24 || typeOffset % 4 != 0L || stringLength < 1 ||
                typeEnd > stringStart || stringStart + stringLength > reader.size)
                throw BtfProblem("btf.malformed")
            if (!streaming && (stringLength > limits.maxBtfStringBytes().toBits() ||
                stringLength > limits.maxTemporaryBytes().toBits() || stringLength > Int.MAX_VALUE))
                throw BtfProblem("btf.limit_exceeded")
            if (reader.byte(stringStart) != 0.toByte() ||
                reader.byte(stringStart + stringLength - 1) != 0.toByte())
                throw BtfProblem("btf.malformed")
            val pageCount = checkpointPageCount(typeLength)
            val checkpoints = arrayOfNulls<LongArray>(pageCount)
            var allocatedPages = 0
            var cursor = typeStart
            var id = 1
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
                val (record, length) = decode(cursor, id, typeEnd, reader)
                if (record.nameOffset >= stringLength) throw BtfProblem("btf.malformed")
                if (!streaming && (id > limits.maxBtfTypes() ||
                    stringLength + id.toLong() * 64L > limits.maxTemporaryBytes().toBits()))
                    throw BtfProblem("btf.limit_exceeded")
                cursor += length
                id++
            }
            val count = id - 1
            metrics?.typePass()
            val index = BtfIndex(reader, stringStart, stringLength, typeStart, typeEnd,
                count, checkpoints, if (streaming) Int.MAX_VALUE else limits.maxBtfNestingDepth(), metrics)
            index.validateStringTable(checkpoint)
            metrics?.sample()
            fun typeRef(value: Long, allowVoid: Boolean = false) {
                if (value == 0L && allowVoid) return
                if (value < 1L || value > count.toLong()) throw BtfProblem("btf.malformed")
            }
            for (record in index.allRecords()) {
                if ((record.id and 1023) == 1) checkpoint.check()
                index.validateName(record.nameOffset)
                when (record.kind) {
                    2, 13, 8, 9, 10, 11, 18 -> typeRef(record.sizeOrType, true)
                    12, 14, 17 -> typeRef(record.sizeOrType)
                    3 -> {
                        typeRef(reader.u32(record.extraOffset))
                        typeRef(reader.u32(record.extraOffset + 4))
                    }
                    4, 5, 15 -> for (member in 0 until record.vlen) {
                        typeRef(reader.u32(record.extraOffset + member.toLong() * 12 +
                            if (record.kind == 15) 0 else 4))
                    }
                }
                val stride = when (record.kind) {
                    4, 5, 15, 19 -> 12
                    6, 13 -> 8
                    else -> 0
                }
                if (stride != 0) for (member in 0 until record.vlen)
                    index.validateName(reader.u32(record.extraOffset + member.toLong() * stride))
            }
            metrics?.typePass()
            checkpoint.check()
            return index
        }

        private fun decode(cursor: Long, id: Int, end: Long,
            reader: BtfByteReader): Pair<Record, Long> {
            if (end - cursor < 12) throw BtfProblem("btf.malformed")
            val nameOffset = reader.u32(cursor)
            val info = reader.u32(cursor + 4)
            val sizeOrType = reader.u32(cursor + 8)
            val kind = ((info ushr 24) and 31).toInt()
            val flag = (info and 0x8000_0000L) != 0L
            val vlen = (info and 0xffffL).toInt()
            val extra = when (kind) {
                1, 14, 17 -> 4L
                3 -> 12L
                4, 5, 15, 19 -> 12L * vlen
                6, 13 -> 8L * vlen
                2, 7, 8, 9, 10, 11, 12, 16, 18 -> 0L
                else -> throw BtfProblem("btf.kind_unsupported")
            }
            val length = 12L + extra
            if (length > end - cursor) throw BtfProblem("btf.malformed")
            return Record(id, cursor, nameOffset, kind, flag, vlen, sizeOrType,
                cursor + 12) to length
        }
    }
}
