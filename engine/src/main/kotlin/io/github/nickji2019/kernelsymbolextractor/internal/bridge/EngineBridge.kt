package io.github.nickji2019.kernelsymbolextractor.internal.bridge

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.Endianness
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfInput
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary
import io.github.nickji2019.kernelsymbolextractor.api.code.OffsetPattern
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk
import io.github.nickji2019.kernelsymbolextractor.api.resource.CoordinateMapping
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceAttempt
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState
import io.github.nickji2019.kernelsymbolextractor.api.resource.StaticDataInput
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolInput
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection
import io.github.nickji2019.kernelsymbolextractor.internal.StandardLimits
import io.github.nickji2019.kernelsymbolextractor.internal.input.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.elf.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtResourceClassifier
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.*
import io.github.nickji2019.kernelsymbolextractor.internal.input.image.ScratchImageFaults
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedImage
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.EmbeddedKallsymsParser
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolAllocationFailure
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.BtfScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeCallArgumentCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeMemberDecoder
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeMemberRelationCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree.DeviceTreeScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.staticdata.StaticDataExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol.SymbolExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol.SymbolScanCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.session.BoundedReader
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionCoordinator
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputCleanupFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.MaterialView
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import io.github.nickji2019.kernelsymbolextractor.internal.session.OptionalAccessDenied
import io.github.nickji2019.kernelsymbolextractor.internal.session.OptionalReadFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.function.BiFunction

@InternalEngineApi
object EngineBridge {
    @JvmStatic
    fun prepareResources(source: KernelSource?): PreparationOutcome =
        prepareResources(source, ScratchImageFaults.NONE, DirectResourceFaults.NONE)

    @JvmStatic
    fun prepareResources(source: KernelSource?, scratchFaults: ScratchImageFaults): PreparationOutcome =
        prepareResources(source, scratchFaults, DirectResourceFaults.NONE)

    @JvmStatic
    internal fun prepareResources(source: KernelSource?, scratchFaults: ScratchImageFaults,
            directFaults: DirectResourceFaults): PreparationOutcome {
        if (source == null) return PreparationOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode("request.invalid")))
        val checkpoint = OperationCheckpoint()
        var lease: ArtifactSource.ReadLease? = null
        var scratch: ScratchImage? = null
        try {
            checkpoint.check()
            if (source.kind() !in setOf(SourceKind.ANDROID_BOOT, SourceKind.ARM64_IMAGE,
                    SourceKind.RAW_BTF, SourceKind.SYSFS_BTF_VMLINUX, SourceKind.ELF_VMLINUX, SourceKind.SYSTEM_MAP,
                    SourceKind.KALLSYMS_TEXT, SourceKind.PROC_KALLSYMS, SourceKind.RAW_FDT,
                    SourceKind.VENDOR_BOOT, SourceKind.DTBO, SourceKind.ELF_DEVICE_TREES, SourceKind.IOMEM))
                return PreparationOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
                    ExtractionFailure(StableCode("request.invalid"), StableCode("request.invalid")))
            lease = try { source.source().openRead() } catch (_: IOException) {
                return finishInterruptedOr(lease, scratch, failed("resource.open_failed", FailureStage.RESOURCE))
            } ?: return finishInterruptedOr(lease, scratch,
                failed("input.source_contract", FailureStage.COORDINATION))
            checkpoint.check()
            val root = SourceReader.fromLease(lease, checkpoint)
            if (source.kind() in setOf(SourceKind.RAW_FDT, SourceKind.VENDOR_BOOT,
                    SourceKind.DTBO, SourceKind.ELF_DEVICE_TREES)) {
                val classified = try { FdtResourceClassifier.classify(root, source.kind(), checkpoint) }
                    catch (_: OutOfMemoryError) { throw InputFailed(StableCode("resource.allocation_failed")) }
                val attempts = try { classified.attempts.map { item ->
                    ResourceAttempt(source.source(), source.kind(), item.state, StableCode(item.code),
                        UInt64.fromBits(item.offset), UInt64.fromBits(item.length), item.childIndex)
                } } catch (_: OutOfMemoryError) {
                    throw InputFailed(StableCode("resource.allocation_failed"))
                }
                val leaseOwner = lease!!
                val prepared = try {
                    PreparedResourcesAccess.create(attempts, root.size,
                        BiFunction<Long, Int, ByteChunk> { at, count -> preparedRead { root.readPreparedResource(at, count) } },
                        listOf(AutoCloseable { leaseOwner.close() }))
                } catch (_: OutOfMemoryError) {
                    throw InputFailed(StableCode("resource.allocation_failed"))
                }
                lease = null
                try {
                    for ((index, view) in classified.resources.withIndex()) {
                        checkpoint.check()
                        val mappings = listOf(CoordinateMapping.Exact(UInt64.fromBits(view.rootOffset),
                            UInt64.fromBits(0), UInt64.fromBits(view.size)))
                        val steps = view.operation?.let { operation -> listOf(ArtifactConversionStep(operation,
                            UInt64.fromBits(view.rootOffset), UInt64.fromBits(view.sourceLength),
                            DetectedFormat.FDT, UInt64.fromBits(view.size))) } ?: emptyList()
                        val origin = ResourceOrigin(source.source(), source.kind(), view.format,
                            UInt64.fromBits(view.rootOffset), UInt64.fromBits(view.sourceLength), steps, mappings)
                        val metadata = view.dtboEntry?.let { item -> FdtBlob.DtboEntry(item.declaredSize,
                            item.id, item.revision, item.custom) }
                        directFaults.beforeFdtResourceConstruction(index)
                        PreparedResourcesAccess.addFdtBlob(prepared, origin, view.size, view.rootOffset,
                            view.childIndex, metadata)
                    }
                    checkpoint.check()
                    directFaults.beforeReadyOutcomeConstruction()
                    return PreparationOutcome.Ready(prepared)
                } catch (failure: OutOfMemoryError) {
                    try { prepared.close() } catch (cleanup: Throwable) {
                        throw InputCleanupFailed(cleanup)
                    }
                    throw InputFailed(StableCode("resource.allocation_failed"))
                } catch (failure: Throwable) {
                    try { prepared.close() } catch (cleanup: Throwable) {
                        val cleanupFailure = InputCleanupFailed(cleanup)
                        cleanupFailure.addSuppressed(failure)
                        throw cleanupFailure
                    }
                    throw failure
                }
            }
            if (source.kind() == SourceKind.ELF_VMLINUX) {
                try {
                val classified = try {
                    ElfVmlinuxResourceClassifier.classify(root, checkpoint)
                } catch (invalid: ElfSectionDirectory.Invalid) {
                    ElfVmlinuxClassification(Endianness.LITTLE, 183, listOf(
                        ElfResourceAttemptSpec(invalid.state, invalid.reason, 0, root.size, null)), emptyList())
                }
                val attempts = classified.attempts.map { item ->
                    ResourceAttempt(source.source(), source.kind(), item.state, StableCode(item.code),
                        UInt64.fromBits(item.offset), UInt64.fromBits(item.length), item.child)
                }
                directFaults.beforeImmutableListConstruction()
                val leaseOwner = lease!!
                val prepared = PreparedResourcesAccess.create(attempts, root.size,
                    BiFunction<Long, Int, ByteChunk> { at, count -> preparedRead { root.readPreparedResource(at, count) } },
                    listOf(AutoCloseable { leaseOwner.close() }))
                val btfTarget = if (classified.endianness == Endianness.LITTLE)
                    BtfTarget.AARCH64_LE else BtfTarget.AARCH64_BE
                for (view in classified.resources) {
                    checkpoint.check()
                    directFaults.beforeResourceConstruction()
                    val s = view.section
                    val format: DetectedFormat
                    val operation: ArtifactConversionOperation
                    val outputSize: Long
                    when (view.type) {
                        ElfResourceSpec.Type.BTF -> {
                            format = DetectedFormat.RAW_BTF
                            operation = ArtifactConversionOperation.ELF_BTF_SECTION
                            outputSize = view.btfSize
                        }
                        ElfResourceSpec.Type.SYMBOLS -> {
                            format = DetectedFormat.ELF_SYMBOL_TABLE
                            operation = ArtifactConversionOperation.ELF_SECTION_SLICE
                            outputSize = view.size
                        }
                        ElfResourceSpec.Type.CODE -> {
                            format = DetectedFormat.ELF_CODE_REGION
                            operation = ArtifactConversionOperation.ELF_SECTION_SLICE
                            outputSize = view.size
                        }
                        ElfResourceSpec.Type.DATA -> {
                            format = DetectedFormat.ELF_DATA_REGION
                            operation = ArtifactConversionOperation.ELF_SECTION_SLICE
                            outputSize = view.size
                        }
                    }
                    val step = ArtifactConversionStep(operation, UInt64.fromBits(s.offset),
                        UInt64.fromBits(s.size), format, UInt64.fromBits(outputSize))
                    val mapping = CoordinateMapping.Exact(UInt64.fromBits(s.offset), UInt64.fromBits(0),
                        UInt64.fromBits(outputSize))
                    val origin = ResourceOrigin(source.source(), source.kind(), DetectedFormat.ELF,
                        UInt64.fromBits(s.offset), UInt64.fromBits(s.size), listOf(step), listOf(mapping))
                    when (view.type) {
                        ElfResourceSpec.Type.BTF -> PreparedResourcesAccess.addElfBtfTable(prepared, origin,
                            outputSize, btfTarget, classified.endianness, s.offset, s.index)
                        ElfResourceSpec.Type.SYMBOLS -> PreparedResourcesAccess.addElfSymbolTable(prepared,
                            origin, view.size, s.index, view.name, classified.machine, classified.endianness,
                            s.offset, view.support!!.toPreparedSupport(root.size))
                        ElfResourceSpec.Type.CODE -> PreparedResourcesAccess.addElfCodeRegion(prepared, origin,
                            view.size, s.index, view.name, classified.machine, classified.endianness,
                            UInt64.fromBits(s.address), s.offset)
                        ElfResourceSpec.Type.DATA -> PreparedResourcesAccess.addElfDataRegion(prepared, origin,
                            view.size, s.index, view.name, classified.machine, classified.endianness,
                            UInt64.fromBits(s.address), s.offset)
                    }
                }
                checkpoint.check()
                return PreparationOutcome.Ready(prepared)
                } catch (_: OutOfMemoryError) {
                    throw InputFailed(StableCode("resource.allocation_failed"))
                }
            }
            if (source.kind() in setOf(SourceKind.RAW_BTF, SourceKind.SYSFS_BTF_VMLINUX,
                    SourceKind.SYSTEM_MAP, SourceKind.KALLSYMS_TEXT, SourceKind.PROC_KALLSYMS, SourceKind.IOMEM)) {
                val directOutcome = try {
                    val classified = DirectResourceClassifier.classify(root, source.kind(),
                        source.btfTarget().orElse(null), source.addressSpace().orElse(null), checkpoint,
                        faults = directFaults)
                    checkpoint.check()
                    val viewSize = classified.resourceSize
                    val attemptSize = viewSize ?: root.size
                    val attempt = ResourceAttempt(source.source(), source.kind(), classified.state,
                        StableCode(classified.code), UInt64.fromBits(0), UInt64.fromBits(attemptSize), null)
                    directFaults.beforeImmutableListConstruction()
                    val leaseOwner = lease!!
                    val prepared = PreparedResourcesAccess.create(listOf(attempt), root.size,
                        BiFunction<Long, Int, ByteChunk> { offset, count ->
                            preparedRead { root.readPreparedResource(offset, count) }
                        },
                        listOf(AutoCloseable { leaseOwner.close() }))
                    if (classified.state == SourceState.READY && viewSize != null) {
                        directFaults.beforeResourceConstruction()
                        val origin = ResourceOrigin(source.source(), source.kind(), classified.format,
                            UInt64.fromBits(0), UInt64.fromBits(viewSize), emptyList(), listOf(
                                CoordinateMapping.Exact(UInt64.fromBits(0), UInt64.fromBits(0),
                                    UInt64.fromBits(viewSize))))
                        when (source.kind()) {
                            SourceKind.IOMEM -> PreparedResourcesAccess.addIomemText(prepared, origin, viewSize)
                            SourceKind.RAW_BTF, SourceKind.SYSFS_BTF_VMLINUX ->
                                PreparedResourcesAccess.addBtfTable(prepared, origin, viewSize,
                                    source.btfTarget().orElseThrow(), classified.endianness!!, 0)
                            else -> PreparedResourcesAccess.addSymbolText(prepared, origin, viewSize,
                                source.addressSpace().orElseThrow(), 0)
                        }
                    }
                    checkpoint.check()
                    PreparationOutcome.Ready(prepared)
                } catch (failure: OutOfMemoryError) {
                    throw InputFailed(StableCode("resource.allocation_failed"))
                }
                return directOutcome
            }
            val totalSize = root.size
            var offset = 0L
            var length = totalSize
            var detected = DetectedFormat.UNKNOWN
            val steps = ArrayList<ArtifactConversionStep>()
            var imageReader: (Long, Int) -> ByteChunk = { at, count -> root.readPreparedResource(at, count) }
            var imageOffset = 0L
            var imageLength = 0L
            var imageSize: UInt64? = null
            var endian: Endianness? = null
            var attemptState = SourceState.FORMAT_UNSUPPORTED
            var attemptCode = "input.format_unsupported"
            var selectedPayload = source.kind() == SourceKind.ARM64_IMAGE
            if (totalSize > 0) {
                val prefix = root.readFully(0, minOf(totalSize, 64L).toInt()).asReadOnlyBuffer()
                if (source.kind() == SourceKind.ANDROID_BOOT) {
                    if (prefix.remaining() >= 44 && bytes(prefix, 0, 8) == "ANDROID!") {
                        detected = DetectedFormat.ANDROID_BOOT
                        val version = intLe(prefix, 40)
                        val headerSize = intLe(prefix, 20)
                        val kernelSize = intLe(prefix, 8).toLong() and 0xffff_ffffL
                        if (version in 3..4 && headerSize in 1580..4096 && totalSize >= 4096 &&
                            kernelSize > 0 && kernelSize <= totalSize - 4096) {
                            offset = 4096; length = kernelSize
                            selectedPayload = true
                            steps += ArtifactConversionStep(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                                UInt64.fromBits(offset), UInt64.fromBits(length), DetectedFormat.ARM64_IMAGE,
                                UInt64.fromBits(length))
                        } else {
                            attemptState = if (version !in 3..4) SourceState.FORMAT_UNSUPPORTED else SourceState.SOURCE_CORRUPT
                            attemptCode = if (version !in 3..4) "input.format_unsupported" else "input.boot_corrupt"
                        }
                    } else { attemptState = SourceState.SOURCE_CORRUPT; attemptCode = "input.boot_corrupt" }
                }
                if (selectedPayload) {
                    val payload = root.readFully(offset, minOf(length, 64L).toInt()).asReadOnlyBuffer()
                    val fmt = when {
                        payload.remaining() >= 2 && (payload.get(0).toInt() and 255) == 0x1f &&
                            (payload.get(1).toInt() and 255) == 0x8b -> DetectedFormat.GZIP
                        payload.remaining() >= 4 && (payload.get(0).toInt() and 255) == 2 &&
                            (payload.get(1).toInt() and 255) == 0x21 && (payload.get(2).toInt() and 255) == 0x4c &&
                            (payload.get(3).toInt() and 255) == 0x18 -> DetectedFormat.LZ4_LEGACY
                        payload.remaining() >= 60 && bytes(payload, 56, 4) == "ARMd" -> DetectedFormat.ARM64_IMAGE
                        else -> DetectedFormat.UNKNOWN
                    }
                    if (fmt == DetectedFormat.ARM64_IMAGE) {
                        detected = if (source.kind() == SourceKind.ANDROID_BOOT) DetectedFormat.ANDROID_BOOT else fmt
                        val flags = longLe(payload, 24)
                        val declaredSize = longLe(payload, 16)
                        if (declaredSize in 1..63) {
                            attemptState = SourceState.SOURCE_CORRUPT; attemptCode = "input.kernel_corrupt"
                    } else if (payload.remaining() < 64) {
                        attemptState = SourceState.SOURCE_CORRUPT; attemptCode = "input.kernel_corrupt"
                    } else if (flags ushr 4 == 0L && (32..48 step 8).all { longLe(payload, it) == 0L }) {
                            attemptState = SourceState.READY; attemptCode = "resource.ready"
                            imageOffset = offset; imageLength = length
                            imageSize = UInt64.fromBits(declaredSize)
                            endian = if (flags and 1L == 0L) Endianness.LITTLE else Endianness.BIG
                        } else { attemptState = SourceState.FORMAT_UNSUPPORTED; attemptCode = "input.format_unsupported" }
                    } else if (fmt == DetectedFormat.GZIP || fmt == DetectedFormat.LZ4_LEGACY) {
                        if (source.kind() == SourceKind.ANDROID_BOOT && steps.isNotEmpty()) {
                            steps[0] = ArtifactConversionStep(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                                UInt64.fromBits(offset), UInt64.fromBits(length), fmt, UInt64.fromBits(length))
                        }
                        detected = if (source.kind() == SourceKind.ANDROID_BOOT) DetectedFormat.ANDROID_BOOT else fmt
                        scratch = try { ScratchImage.create(checkpoint, scratchFaults) }
                        catch (failure: InputFailed) { throw failure }
                        catch (stopped: OperationStop) { throw stopped }
                        catch (failure: OptionalReadFailed) { throw failure }
                        catch (failure: InputCleanupFailed) { throw failure }
                        catch (_: RuntimeException) { throw InputFailed(StableCode("scratch.create_failed")) }
                        val decodedScratch = scratch!!
                        val info = try {
                            CompressedKernelDecoder.decodeTo(root, offset, length, fmt,
                                checkpoint, Long.MAX_VALUE, decodedScratch, streaming = true)
                        } catch (problem: CompressedKernelProblem) {
                            decodedScratch.close()
                            scratch = null
                            attemptState = problem.state
                            attemptCode = problem.reason
                            null
                        } catch (failure: InputFailed) {
                            throw failure
                        } catch (stopped: OperationStop) {
                            throw stopped
                        } catch (failure: OptionalReadFailed) {
                            throw failure
                        } catch (failure: InputCleanupFailed) {
                            throw failure
                        } catch (_: RuntimeException) {
                            throw InputFailed(StableCode("scratch.write_failed"))
                        }
                        if (info != null) {
                        decodedScratch.finish()
                        val op = if (fmt == DetectedFormat.GZIP) ArtifactConversionOperation.GZIP_DECOMPRESS
                            else ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS
                        steps += ArtifactConversionStep(op, UInt64.fromBits(0), UInt64.fromBits(info.consumed),
                            DetectedFormat.ARM64_IMAGE, UInt64.fromBits(info.size))
                        val decoded = if (decodedScratch.size < 64L) null else try {
                            decodedScratch.readFully(0, 64).asReadOnlyBuffer()
                        }
                        catch (failure: InputFailed) { throw failure }
                        catch (stopped: OperationStop) { throw stopped }
                        catch (failure: OptionalReadFailed) { throw failure }
                        catch (failure: InputCleanupFailed) { throw failure }
                        catch (_: RuntimeException) { throw InputFailed(StableCode("scratch.read_failed")) }
                        if (decoded != null && bytes(decoded, 56, 4) == "ARMd") {
                            val flags = longLe(decoded, 24)
                            val declaredSize = longLe(decoded, 16)
                            if (declaredSize in 1..63) {
                                attemptState = SourceState.SOURCE_CORRUPT; attemptCode = "input.kernel_corrupt"
                            } else if (flags ushr 4 == 0L && (32..48 step 8).all { longLe(decoded, it) == 0L }) {
                                attemptState = SourceState.READY; attemptCode = "resource.ready"
                                imageOffset = 0; imageLength = decodedScratch.size
                                imageSize = UInt64.fromBits(declaredSize)
                                endian = if (flags and 1L == 0L) Endianness.LITTLE else Endianness.BIG
                                imageReader = { at, count -> decodedScratch.readFully(at, count) }
                            } else { attemptState = SourceState.FORMAT_UNSUPPORTED; attemptCode = "input.format_unsupported" }
                        } else { attemptState = SourceState.SOURCE_CORRUPT; attemptCode = "input.kernel_corrupt" }
                        }
                    } else {
                        if (source.kind() == SourceKind.ANDROID_BOOT && steps.isNotEmpty()) {
                            steps[0] = ArtifactConversionStep(ArtifactConversionOperation.BOOT_KERNEL_SLICE,
                                UInt64.fromBits(offset), UInt64.fromBits(length), fmt, UInt64.fromBits(length))
                        }
                        attemptState = if (fmt == DetectedFormat.UNKNOWN) SourceState.FORMAT_UNSUPPORTED else SourceState.SOURCE_CORRUPT
                        attemptCode = if (fmt == DetectedFormat.UNKNOWN) "input.format_unsupported" else "input.kernel_corrupt"
                    }
                }
            }
            checkpoint.check()
            if (attemptState == SourceState.READY) {
                val mappings = steps.map { step ->
                    when (step.operation()) {
                        ArtifactConversionOperation.BOOT_KERNEL_SLICE -> CoordinateMapping.Exact(
                            step.inputOffset(), UInt64.fromBits(0), step.inputLength())
                        ArtifactConversionOperation.GZIP_DECOMPRESS,
                        ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS -> CoordinateMapping.ContainerRangeOnly(
                            step.inputOffset(), step.inputLength())
                        else -> throw IllegalStateException("unexpected A1 conversion")
                    }
                } + if (steps.isEmpty() && imageLength > 0) listOf(CoordinateMapping.Exact(
                    UInt64.fromBits(imageOffset), UInt64.fromBits(0), UInt64.fromBits(imageLength))) else emptyList()
                val origin = ResourceOrigin(source.source(), source.kind(), detected, UInt64.fromBits(offset),
                    UInt64.fromBits(length), steps, mappings)
                val attempt = ResourceAttempt(source.source(), source.kind(), attemptState,
                    StableCode(attemptCode), UInt64.fromBits(offset), UInt64.fromBits(length), null)
                val leaseOwner = lease!!
                val scratchOwner = scratch
                val releases = ArrayList<AutoCloseable>()
                releases += AutoCloseable { leaseOwner.close() }
                if (scratchOwner != null) releases += AutoCloseable { scratchOwner.close() }
                val prepared = PreparedResourcesAccess.create(listOf(attempt), totalSize,
                    { at, count -> preparedRead { imageReader(at, count) } }, releases)
                lease = null; scratch = null
                try {
                    val image = PreparedResourcesAccess.addArm64Image(prepared, origin, imageLength, imageSize,
                        endian ?: throw IllegalStateException("Image byte order missing"), imageOffset)
                    PreparedResourcesAccess.borrow(listOf(image)).use { borrow ->
                        val reader = SourceReader.fromPrepared(borrow, image, checkpoint)
                        val embedded = EmbeddedImage(reader, image.size(), image.declaredImageSize().toBits(),
                            image.endianness(), origin.format(), origin.steps())
                        val index = try { EmbeddedKallsymsParser.locate(embedded, origin.sourceKind(), checkpoint) }
                            catch (_: SymbolAllocationFailure) { throw InputFailed(StableCode("resource.allocation_failed")) }
                        PreparedResourcesAccess.setEmbeddedKallsymsIndex(image, index)
                        index.locations.forEach { located ->
                            PreparedResourcesAccess.addEmbeddedKallsymsTable(prepared, image,
                                located.symbolCount, located.encoding, located.regions, located)
                        }
                    }
                    return PreparationOutcome.Ready(prepared)
                } catch (failure: Throwable) {
                    try { prepared.close() } catch (cleanup: Throwable) {
                        if (failure is VirtualMachineError) {
                            if (failure !== cleanup) failure.addSuppressed(cleanup)
                        } else if (cleanup is VirtualMachineError) {
                            if (cleanup !== failure) cleanup.addSuppressed(failure)
                            throw cleanup
                        } else {
                            val stopped = InputCleanupFailed(cleanup)
                            stopped.addSuppressed(failure)
                            throw stopped
                        }
                    }
                    throw failure
                }
            }
            val attempt = ResourceAttempt(source.source(), source.kind(), attemptState, StableCode(attemptCode),
                UInt64.fromBits(offset), UInt64.fromBits(length), null)
            val releases = ArrayList<AutoCloseable>()
            releases += AutoCloseable { lease!!.close() }
            if (scratch != null) releases += AutoCloseable { scratch!!.close() }
            val prepared = PreparedResourcesAccess.create(listOf(attempt), totalSize,
                { _, _ -> throw IOException("no resource") }, releases)
            return PreparationOutcome.Ready(prepared)
        } catch (_: OperationStop) {
            return finishPreparationFailure(lease, scratch, PreparationOutcome.Cancelled(CancellationReason.CALLER_REQUEST))
        } catch (_: OptionalReadFailed) {
            return finishInterruptedOr(lease, scratch, failed("resource.read_failed", FailureStage.RESOURCE))
        } catch (_: InputCleanupFailed) {
            return finishPreparationFailure(lease, scratch, failed("resource.cleanup_failed", FailureStage.CLEANUP))
        } catch (failure: InputFailed) {
            val sourceContract = failure.detail.value() == "input.source_contract"
            val allocationFailure = failure.detail.value() == "resource.allocation_failed"
            val code = when {
                sourceContract -> "input.source_contract"
                allocationFailure -> "resource.allocation_failed"
                failure.detail.value().startsWith("scratch.") -> "resource.scratch_failed"
                else -> "resource.read_failed"
            }
            return finishInterruptedOr(lease, scratch, failed(code,
                if (sourceContract) FailureStage.COORDINATION else FailureStage.RESOURCE))
        } catch (_: IOException) {
            return finishInterruptedOr(lease, scratch, failed("resource.read_failed", FailureStage.RESOURCE))
        } catch (fatal: VirtualMachineError) {
            try { scratch?.close() } catch (cleanup: Throwable) { if (cleanup !== fatal) fatal.addSuppressed(cleanup) }
            try { lease?.close() } catch (cleanup: Throwable) { if (cleanup !== fatal) fatal.addSuppressed(cleanup) }
            throw fatal
        } catch (_: Throwable) {
            return finishInterruptedOr(lease, scratch, failed("input.source_contract", FailureStage.COORDINATION))
        }
    }

    private inline fun preparedRead(read: () -> ByteChunk): ByteChunk = try {
        read()
    } catch (failure: OptionalAccessDenied) {
        throw UncheckedIOException(PreparedResourcesAccess.ReadFault(
            PreparedResourcesAccess.ReadFaultKind.DENIED, failure))
    } catch (failure: OptionalReadFailed) {
        throw UncheckedIOException(PreparedResourcesAccess.ReadFault(
            PreparedResourcesAccess.ReadFaultKind.READ, failure))
    } catch (failure: InputFailed) {
        val kind = when {
            failure.detail.value() == "input.source_contract" ->
                PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT
            failure.detail.value().startsWith("scratch.") -> PreparedResourcesAccess.ReadFaultKind.RESOURCE
            else -> PreparedResourcesAccess.ReadFaultKind.READ
        }
        throw UncheckedIOException(PreparedResourcesAccess.ReadFault(kind, failure))
    } catch (failure: OperationStop) {
        Thread.currentThread().interrupt()
        throw UncheckedIOException(PreparedResourcesAccess.ReadFault(
            PreparedResourcesAccess.ReadFaultKind.CANCELLED, failure))
    } catch (failure: IOException) {
        throw UncheckedIOException(PreparedResourcesAccess.ReadFault(
            PreparedResourcesAccess.ReadFaultKind.READ, failure))
    }

    private fun failed(code: String, stage: FailureStage) = PreparationOutcome.Failed(stage,
        ExtractionFailure(StableCode(code), StableCode(code)))

    private fun finishInterruptedOr(lease: ArtifactSource.ReadLease?, scratch: ScratchImage?,
            original: PreparationOutcome): PreparationOutcome {
        val interruptedBeforeCleanup = Thread.currentThread().isInterrupted
        val selected = if (interruptedBeforeCleanup)
            PreparationOutcome.Cancelled(CancellationReason.CALLER_REQUEST) else original
        val result = finishPreparationFailure(lease, scratch, selected)
        if (result is PreparationOutcome.Failed && result.stage() == FailureStage.CLEANUP) return result
        if (interruptedBeforeCleanup || Thread.currentThread().isInterrupted) {
            if (original !is PreparationOutcome.Failed || original.stage() != FailureStage.CLEANUP)
                return PreparationOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
        }
        return result
    }

    private fun finishPreparationFailure(lease: ArtifactSource.ReadLease?, scratch: ScratchImage?,
            original: PreparationOutcome): PreparationOutcome {
        var cleanup: Throwable? = null
        var fatal: VirtualMachineError? = null
        fun record(error: Throwable) {
            if (error is VirtualMachineError) {
                if (fatal == null) fatal = error else if (fatal !== error) fatal!!.addSuppressed(error)
            } else if (cleanup == null) cleanup = error
            else if (cleanup !== error) cleanup!!.addSuppressed(error)
        }
        try { scratch?.close() } catch (error: Throwable) { record(error) }
        try { lease?.close() } catch (error: Throwable) { record(error) }
        fatal?.let { error -> cleanup?.let(error::addSuppressed); throw error }
        if (cleanup != null) return failed("resource.cleanup_failed", FailureStage.CLEANUP)
        return original
    }

    private fun bytes(buffer: ByteBuffer, offset: Int, length: Int): String {
        val copy = buffer.duplicate(); val out = ByteArray(length); copy.position(offset); copy.get(out)
        return String(out, Charsets.US_ASCII)
    }
    private fun ElfSymbolCompanion.toPreparedSupport(rootSourceSize: Long): Array<Any?> {
        val snapshot = copy(
            directory = immutableCopy(directory.map { it.withRootBounds(rootSourceSize) }),
            stringTable = stringTable.withRootBounds(rootSourceSize),
            sectionNameTable = sectionNameTable?.withRootBounds(rootSourceSize),
            sectionIndexTables = immutableCopy(sectionIndexTables.map { it.withRootBounds(rootSourceSize) }))
        return arrayOf(snapshot, snapshot.stringTable.toReadRange(),
            snapshot.sectionNameTable?.toReadRange())
    }
    private fun ElfSymbolSpan.withRootBounds(rootSourceSize: Long): ElfSymbolSpan {
        val inRoot = offset >= 0 && size >= 0 && offset <= rootSourceSize &&
            size <= rootSourceSize - offset
        return copy(validRange = validRange && inRoot)
    }
    private fun <T> immutableCopy(values: List<T>): List<T> =
        java.util.Collections.unmodifiableList(ArrayList(values))
    private fun ElfSymbolSpan.toReadRange(): LongArray =
        longArrayOf(index.toLong(), offset, size, if (validRange) 1L else 0L)
    private fun intLe(buffer: ByteBuffer, offset: Int) = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).getInt(offset)
    private fun longLe(buffer: ByteBuffer, offset: Int) = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).getLong(offset)
    @JvmStatic
    fun isCleanupFailure(failure: Throwable): Boolean = failure is InputCleanupFailed

    @JvmStatic
    fun isSourceContractFailure(failure: Throwable): Boolean =
        failure is InputFailed && failure.detail.value() == "input.source_contract"

    @JvmStatic
    fun isScratchResourceFailure(failure: Throwable): Boolean = failure is ScratchResourceFailed

    @JvmStatic
    fun planPreparedAnalysis(request: AnalysisRequest): io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph =
        io.github.nickji2019.kernelsymbolextractor.internal.session.QueryPlanner.plan(request)

    @JvmStatic
    fun extractPreparedStaticData(request: ExtractionRequestSet, typedRequest: AnalysisRequest,
        input: StaticDataInput.AndroidBootWithFacts, image: Arm64Image,
        borrow: PreparedResourcesAccess.CallBorrow?): ExtractionOutcome<ProviderReport> {
        val reader = borrow?.let { admitted -> object : BoundedReader {
            override val size: Long = image.size()
            override fun readFully(offset: Long, length: Int): ByteChunk =
                admitted.readFully(image, offset, length)
        } }
        val view = MaterialView(reader, image.origin().sourceKind(), image.origin().format(),
            borrow?.rootSourceSize(image) ?: 0L, image.origin().steps(),
            image.declaredImageSize().toBits(), image.endianness(),
            if (borrow == null) SourceState.NOT_OPENED else SourceState.READY,
            if (borrow == null) "static.not_opened" else "provider.completed")
        return StaticDataExtractionCoordinator.extractPreparedBorrowed(request, input, typedRequest, view,
            StandardLimits.btfCompact)
    }

    @JvmStatic
    fun convertBtf(source: ArtifactSource?, kind: SourceKind, target: BtfTarget?): BtfConversionOutcome =
        ExtractionCoordinator.convert(source, kind, target, StandardLimits.btfCompact)

    @JvmStatic
    fun extractBtf(request: ExtractionRequestSet?, materials: List<BtfMaterial>?): ExtractionOutcome<ProviderReport> =
        ExtractionCoordinator.extractBtf(request, materials, StandardLimits.btfCompact)

    @JvmStatic
    fun extractPreparedBtf(request: ExtractionRequestSet?, resources: List<KernelResource>?):
        ExtractionOutcome<ProviderReport> {
        if (request == null || resources == null) return ExtractionOutcome.Rejected(
            RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode("object.null")))
        if (Thread.currentThread().isInterrupted)
            return ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
        val snapshot = try { java.util.List.copyOf(resources) } catch (_: Exception) {
            return ExtractionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
                ExtractionFailure(StableCode("request.invalid"), StableCode("object.invalid")))
        }
        if (snapshot.isEmpty()) return ExtractionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode("input.empty")))
        if (snapshot.any { it !is BtfTable && it !is Arm64Image })
            return ExtractionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
                ExtractionFailure(StableCode("request.invalid"), StableCode("btf.input_invalid")))
        val borrow = try { PreparedResourcesAccess.borrow(snapshot) } catch (_: IllegalStateException) {
            return ExtractionOutcome.Rejected(RejectionStage.INPUT_ACQUISITION,
                ExtractionFailure(StableCode("input.invalid"), StableCode("resource.closed")))
        } catch (_: IllegalArgumentException) {
            return ExtractionOutcome.Rejected(RejectionStage.REQUEST_VALIDATION,
                ExtractionFailure(StableCode("request.invalid"), StableCode("btf.input_invalid")))
        }
        return try {
            ExtractionCoordinator.extractPreparedBtf(request, snapshot, borrow, StandardLimits.btfCompact)
        } finally {
            borrow.close()
        }
    }

    @JvmStatic
    fun extractPreparedBtfBorrowed(request: ExtractionRequestSet?, resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow): ExtractionOutcome<ProviderReport> =
        ExtractionCoordinator.extractPreparedBtf(request, listOf(resource), borrow,
            StandardLimits.btfCompact)

    @JvmStatic
    fun extractRawBtf(request: ExtractionRequestSet?, raw: BtfInput.Raw): ExtractionOutcome<ProviderReport> =
        when (val converted = ExtractionCoordinator.convert(raw.source(), SourceKind.RAW_BTF,
            raw.target(), StandardLimits.btfCompact)) {
            is BtfConversionOutcome.Completed ->
                ExtractionCoordinator.extractBtf(request, listOf(converted.material()), StandardLimits.btfCompact)
            is BtfConversionOutcome.Rejected -> ExtractionOutcome.Rejected(converted.stage(), converted.failure())
            is BtfConversionOutcome.Failed -> ExtractionOutcome.Failed(converted.stage(), converted.failure())
            is BtfConversionOutcome.Cancelled -> ExtractionOutcome.Cancelled(converted.reason())
        }

    @JvmStatic
    fun scanRawBtf(request: AnalysisRequest?, raw: BtfInput.Raw,
        sink: KernelRecordSink): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scan(request, raw, sink)

    @JvmStatic
    fun scanBtfSource(request: AnalysisRequest, source: ArtifactSource, kind: SourceKind,
        target: BtfTarget, sink: KernelRecordSink): ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanSource(request, source, kind, target, sink)

    @JvmStatic
    fun scanPreparedBtf(request: AnalysisRequest, resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow, sink: KernelRecordSink):
        ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanPrepared(request, resource, borrow, sink)

    @JvmStatic
    fun scanPreparedBtfWithLayoutFaults(request: AnalysisRequest, resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow, sink: KernelRecordSink,
        faults: io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.LayoutTokenStore.Faults):
        ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanPrepared(request, resource, borrow, sink, faults)

    @JvmStatic
    fun scanBtfSourceWithLayoutFaults(request: AnalysisRequest, source: ArtifactSource,
        kind: SourceKind, target: BtfTarget, sink: KernelRecordSink,
        faults: io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.LayoutTokenStore.Faults):
        ExtractionOutcome<AnalysisSummary> =
        BtfScanCoordinator.scanSource(request, source, kind, target, sink,
            layoutFaults = faults)

    @JvmStatic
    fun extractSymbols(request: ExtractionRequestSet?, input: SymbolInput?): ExtractionOutcome<ProviderReport> =
        SymbolExtractionCoordinator.extract(request, input, StandardLimits.btf)

    @JvmStatic
    fun extractPreparedSymbols(request: ExtractionRequestSet?, resource: KernelResource):
        ExtractionOutcome<ProviderReport> = SymbolExtractionCoordinator.extractPrepared(request, resource)

    @JvmStatic
    fun extractPreparedSymbols(request: ExtractionRequestSet?, resource: KernelResource,
        borrow: PreparedResourcesAccess.CallBorrow): ExtractionOutcome<ProviderReport> =
        SymbolExtractionCoordinator.extractPrepared(request, resource, borrow)

    @JvmStatic
    fun scanSymbols(input: SymbolInput, selection: SymbolSelection,
        sink: KernelRecordSink): ExtractionOutcome<AnalysisSummary> =
        SymbolScanCoordinator.scan(input, selection, sink)

    @JvmStatic
    fun scanPreparedSymbols(resource: KernelResource, selection: SymbolSelection,
        sink: KernelRecordSink, borrow: PreparedResourcesAccess.CallBorrow):
        ExtractionOutcome<AnalysisSummary> = SymbolScanCoordinator.scanPrepared(
            resource, selection, sink, borrow)

    @JvmStatic
    fun scanDeviceTreeLegacy(view: DeviceTreeView, inputs: List<KernelInput>,
        sink: DeviceTreeRecordSink): ExtractionOutcome<AnalysisSummary> =
        DeviceTreeScanCoordinator.scan(view, inputs, sink)

    @JvmStatic
    fun scanPreparedDeviceTree(base: FdtBlob?, sink: DeviceTreeRecordSink?):
        ExtractionOutcome<AnalysisSummary> =
        DeviceTreeScanCoordinator.scanPrepared(base, null, false, sink)

    @JvmStatic
    fun preparedFdtReader(blob: FdtBlob, borrow: PreparedResourcesAccess.CallBorrow): Any =
        SourceReader.fromPrepared(borrow, blob, OperationCheckpoint())

    @JvmStatic
    fun scanPreparedDeviceTree(base: FdtBlob?, overlays: List<FdtBlob>?,
        sink: DeviceTreeRecordSink?): ExtractionOutcome<AnalysisSummary> =
        DeviceTreeScanCoordinator.scanPrepared(base, overlays, true, sink)

    @JvmStatic
    fun extractStaticData(request: ExtractionRequestSet?, input: StaticDataInput?): ExtractionOutcome<ProviderReport> =
        StaticDataExtractionCoordinator.extract(request, input, StandardLimits.btfCompact)

    @JvmStatic
    fun scanCode(input: CodeInput, range: CodeRange, factory: Aarch64Decoder.Factory,
        sink: KernelRecordSink): ExtractionOutcome<CodeScanSummary> =
        CodeScanCoordinator.scan(input, range, factory, sink)

    @JvmStatic
    fun scanPreparedCode(image: Arm64Image, textImageOffset: UInt64, range: CodeRange,
        factory: Aarch64Decoder.Factory, sink: KernelRecordSink,
        borrow: PreparedResourcesAccess.CallBorrow): ExtractionOutcome<CodeScanSummary> =
        CodeScanCoordinator.scanPrepared(image, textImageOffset, range, factory, sink, borrow)

    @JvmStatic
    fun discoverCodeFunctionBounds(resource: KernelResource, borrow: PreparedResourcesAccess.CallBorrow,
        startPc: Long, startByte: Long, endPc: Long, decoder: Aarch64Decoder): CodeFunctionBounds =
        io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodePatternRuntime.discoverBounds(
            resource, borrow, startPc, startByte, endPc, decoder)

    @JvmStatic
    fun evaluateCodePattern(resource: KernelResource, borrow: PreparedResourcesAccess.CallBorrow,
        startPc: Long, startByte: Long, endPc: Long, pattern: OffsetPattern,
        calleePc: Long?, decoder: Aarch64Decoder): CodePatternEvaluation =
        io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodePatternRuntime.evaluate(
            resource, borrow, startPc, startByte, endPc, pattern, calleePc, decoder)

    @JvmStatic
    fun analyzeCodeMemberRelations(image: Arm64Image, query: CodeMemberRelationQuery,
        factory: Aarch64Decoder.Factory, borrow: PreparedResourcesAccess.CallBorrow):
        ExtractionOutcome<CodeMemberRelationReport> =
        CodeMemberRelationCoordinator.analyze(image, query, adaptCodeMemberFactory(factory), borrow)

    @JvmStatic
    fun analyzeCodeCallArgument(image: Arm64Image, query: CodeCallArgumentQuery,
        factory: Aarch64Decoder.Factory, borrow: PreparedResourcesAccess.CallBorrow):
        ExtractionOutcome<CodeCallArgumentReport> =
        CodeCallArgumentCoordinator.analyze(image, query, factory, borrow)

    private fun adaptCodeMemberFactory(factory: Aarch64Decoder.Factory): CodeMemberDecoder.Factory =
        CodeMemberDecoder.Factory {
            when (val opened = factory.open()) {
                is Aarch64Decoder.OpenResult.Failed -> CodeMemberDecoder.OpenResult.Failed(
                    CodeMemberDecoder.Failure.valueOf(opened.failure().name))
                is Aarch64Decoder.OpenResult.Ready -> handoffCodeMemberDecoder(opened.decoder())
            }
        }

    internal fun handoffCodeMemberDecoder(decoder: Aarch64Decoder,
        wrap: (Aarch64Decoder) -> CodeMemberDecoder = ::codeMemberDecoderAdapter):
        CodeMemberDecoder.OpenResult = try {
        CodeMemberDecoder.OpenResult.Ready(wrap(decoder))
    } catch (_: RuntimeException) {
        failedCodeMemberHandoff(decoder)
    } catch (_: OutOfMemoryError) {
        failedCodeMemberHandoff(decoder)
    }

    private fun failedCodeMemberHandoff(decoder: Aarch64Decoder): CodeMemberDecoder.OpenResult {
        val closed = try { decoder.close() }
        catch (_: RuntimeException) { null }
        catch (_: OutOfMemoryError) { null }
        return CodeMemberDecoder.OpenResult.HandoffFailed(
            closed !is Aarch64Decoder.CloseResult.Closed)
    }

    private fun codeMemberDecoderAdapter(decoder: Aarch64Decoder): CodeMemberDecoder =
        object : CodeMemberDecoder {
            override fun decodeOne(encodedWordLe: Int, pcBits: Long,
                imageOffsetBits: Long): CodeMemberDecoder.Step {
                val step = decoder.decodeOne(encodedWordLe, pcBits)
                if (step is Aarch64Decoder.Step.Failed) return CodeMemberDecoder.Step.Failed(
                    CodeMemberDecoder.Failure.valueOf(step.failure().name))
                return try {
                    CodeMemberDecoder.Step.Record(CodeDecoderProjection.project(encodedWordLe,
                        pcBits, imageOffsetBits, step))
                } catch (_: IllegalArgumentException) {
                    CodeMemberDecoder.Step.Failed(CodeMemberDecoder.Failure.DECODE_FAILED)
                }
            }

            override fun close(): CodeMemberDecoder.CloseResult = when (val closed = decoder.close()) {
                is Aarch64Decoder.CloseResult.Closed -> CodeMemberDecoder.CloseResult.Closed
                is Aarch64Decoder.CloseResult.Failed -> CodeMemberDecoder.CloseResult.Failed(
                    CodeMemberDecoder.Failure.valueOf(closed.failure().name))
            }
        }
}
