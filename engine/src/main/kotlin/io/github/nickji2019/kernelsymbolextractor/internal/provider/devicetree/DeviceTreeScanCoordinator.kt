/*
 * Scans selected device-tree blobs and emits records, optionally composing overlays.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree

import java.nio.ByteBuffer

import io.github.nickji2019.kernelsymbolextractor.api.*
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.*
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary
import io.github.nickji2019.kernelsymbolextractor.api.resource.*
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchResourceFailed
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.*
import io.github.nickji2019.kernelsymbolextractor.internal.session.*
import java.util.*

/** One caller-thread FDT scan. All records remain tentative until Completed is returned. */
internal object DeviceTreeScanCoordinator {
    /** Wraps a device-tree sink exception so it can be mapped to a coordination failure. */
    private class SinkFailure(cause: Exception) : RuntimeException(cause)

    /** Pairs one selected device-tree child with the input that supplies it. */
    private data class Selected(val child: DeviceTreeChild, val input: KernelInput)

    /** Groups selected children that share an artifact source so it can be opened once. */
    private data class Root(val source: KernelSource, val children: MutableList<Selected>)

    /**
     * Scans already selected, bounded FDT resources without reopening or rediscovering their roots.
     */
    fun scanPrepared(
        base: FdtBlob?,
        overlays: List<FdtBlob>?,
        withOverlays: Boolean,
        sink: DeviceTreeRecordSink?
    ): ExtractionOutcome<AnalysisSummary> {
        if (base == null || sink == null) return rejected("request.invalid")
        if (withOverlays && overlays == null) return rejected("request.invalid")
        if (!withOverlays && overlays != null) return rejected("request.invalid")
        val selectedBlobs: List<FdtBlob>
        try {
            val raw: List<*> =
                if (overlays == null) emptyList<Any?>() else ArrayList<Any?>(overlays)
            if (raw.any { it !is FdtBlob }) return rejected("request.invalid")
            if (withOverlays && raw.isEmpty()) return rejected("device_tree.overlay.empty")
            val snapshot = ArrayList<FdtBlob>(raw.size + 1)
            snapshot.add(base)
            for (item in raw) snapshot.add(item as FdtBlob)
            val seen = IdentityHashMap<FdtBlob, Boolean>()
            for (blob in snapshot) if (seen.put(blob, true) != null)
                return rejected("device_tree.overlay.duplicate_selection")
            selectedBlobs = snapshot
        } catch (_: Exception) {
            return rejected("request.invalid")
        }
        if (Thread.currentThread().isInterrupted)
            return ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)

        val selected =
            try {
                selectedBlobs.map(::preparedSelection)
            } catch (_: Exception) {
                return rejected("request.invalid")
            }
        val checkpoint = OperationCheckpoint()
        var borrow: PreparedResourcesAccess.CallBorrow? = null
        try {
            borrow =
                try {
                    PreparedResourcesAccess.borrow(selectedBlobs)
                } catch (_: IllegalStateException) {
                    return ExtractionOutcome.Rejected(
                        RejectionStage.INPUT_ACQUISITION,
                        ExtractionFailure(
                            StableCode("input.invalid"), StableCode("resource.closed")))
                } catch (_: Exception) {
                    return rejected("request.invalid")
                }
            checkpoint.check()
            val readers = IdentityHashMap<FdtBlob, SourceReader>()
            for (item in selected) readers[item.blob] =
                SourceReader.fromPrepared(borrow, item.blob, checkpoint)
            var emitted = 0L
            /**
             * Checks cancellation, forwards a device-tree record, and increments the output count.
             */
            fun emit(record: DeviceTreeRecord) {
                checkpoint.check()
                try {
                    sink.accept(record)
                } catch (stopped: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw SinkFailure(stopped)
                } catch (failure: Exception) {
                    throw SinkFailure(failure)
                }
                emitted =
                    try {
                        Math.addExact(emitted, 1L)
                    } catch (_: ArithmeticException) {
                        throw FdtParser.OutputCapacity("resource.output_capacity")
                    }
            }
            if (!withOverlays) {
                val item = selected.single()
                FdtParser(readers[item.blob]!!, checkpoint)
                    .scan(visitor(item.child, item.span, ::emit))
            } else {
                val materials =
                    selected.map { item ->
                        checkpoint.check()
                        OverlayComposer.Input(
                            item.child,
                            item.span,
                            FdtParser(readers[item.blob]!!, checkpoint).parse())
                    }
                OverlayComposer(checkpoint)
                    .applyAndScan(materials.first(), materials.drop(1), ::emit)
            }
            checkpoint.check()
            val identities = IdentityHashMap<Any, Boolean>()
            for (item in selected) {
                identities[item.child] = true
                if (item.blob.origin().sourceKind() != SourceKind.RAW_FDT)
                    identities[item.blob.origin().root()] = true
            }
            return ExtractionOutcome.Completed(
                AnalysisSummary(
                    BuildIdentityProvider.current(),
                    listOf(
                        ProviderSummary(
                            ProviderKind.DEVICE_TREE,
                            ProviderTerminalState.COMPLETED,
                            StableCode("provider.completed"))),
                    mapOf(SourceState.READY to identities.size.toLong()),
                    emitted,
                    false))
        } catch (stop: OperationStop) {
            return ExtractionOutcome.Cancelled(stop.reason)
        } catch (fault: PreparedResourcesAccess.ReadFault) {
            return when (fault.kind()) {
                PreparedResourcesAccess.ReadFaultKind.DENIED ->
                    failed(FailureStage.COORDINATION, "input.denied")
                PreparedResourcesAccess.ReadFaultKind.READ ->
                    failed(FailureStage.COORDINATION, "input.read_failed")
                PreparedResourcesAccess.ReadFaultKind.SOURCE_CONTRACT ->
                    failed(FailureStage.COORDINATION, "input.source_contract")

                PreparedResourcesAccess.ReadFaultKind.RESOURCE ->
                    failed(FailureStage.RESOURCE, "resource.scratch_failed")

                PreparedResourcesAccess.ReadFaultKind.CANCELLED ->
                    ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            }
        } catch (failed: InputFailed) {
            return failed(FailureStage.COORDINATION, failed.detail.value())
        } catch (failed: OptionalAccessDenied) {
            return failed(FailureStage.COORDINATION, "input.denied")
        } catch (failed: OptionalReadFailed) {
            return failed(FailureStage.COORDINATION, "input.read_failed")
        } catch (_: ScratchResourceFailed) {
            return failed(FailureStage.RESOURCE, "resource.scratch_failed")
        } catch (sinkFailure: SinkFailure) {
            return if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.COORDINATION, "device_tree.sink_failed")
        } catch (malformed: FdtParser.Malformed) {
            return failed(FailureStage.COORDINATION, malformed.reason)
        } catch (capacity: FdtParser.OutputCapacity) {
            return failed(FailureStage.RESOURCE, capacity.reason)
        } catch (overlay: OverlayComposer.Failure) {
            return failed(FailureStage.COORDINATION, overlay.code)
        } catch (_: OutOfMemoryError) {
            return failed(FailureStage.RESOURCE, "resource.memory_exhausted")
        } catch (_: Exception) {
            return if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.COORDINATION, "device_tree.scan_failed")
        } finally {
            borrow?.close()
        }
    }

    /** Binds a prepared FDT blob to its child selector and root byte span. */
    private data class PreparedSelected(
        val blob: FdtBlob,
        val child: DeviceTreeChild,
        val span: FdtSpan
    )

    /** Derives the device-tree child selector and root span from prepared blob provenance. */
    private fun preparedSelection(blob: FdtBlob): PreparedSelected {
        val origin = blob.origin()
        val input =
            when (origin.sourceKind()) {
                SourceKind.RAW_FDT -> KernelInput.rawFdt(origin.root())
                SourceKind.VENDOR_BOOT -> KernelInput.vendorBoot(origin.root())
                SourceKind.DTBO -> KernelInput.dtbo(origin.root())
                SourceKind.ELF_DEVICE_TREES -> KernelInput.elfWithDeviceTrees(origin.root())
                else -> throw IllegalArgumentException("not an FDT resource")
            }
        val index =
            when (origin.sourceKind()) {
                SourceKind.RAW_FDT -> 0
                SourceKind.VENDOR_BOOT,
                SourceKind.DTBO -> blob.childIndex().orElseThrow()
                SourceKind.ELF_DEVICE_TREES -> null
                else -> throw IllegalArgumentException("not an FDT resource")
            }
        val child =
            if (origin.sourceKind() == SourceKind.ELF_DEVICE_TREES)
                DeviceTreeChild.elfOffset(
                    input,
                    UInt64.fromBits(PreparedResourcesAccess.fdtBlobRootOffset(blob)),
                    UInt64.fromBits(blob.size()))
            else DeviceTreeChild.index(input, index!!)
        return PreparedSelected(
            blob,
            child,
            FdtSpan(PreparedResourcesAccess.fdtBlobRootOffset(blob), blob.size(), index ?: 0))
    }

    /** Validates and scans the device-tree view against the declared inputs. */
    fun scan(
        view: DeviceTreeView?,
        inputs: List<KernelInput>?,
        sink: DeviceTreeRecordSink?
    ): ExtractionOutcome<AnalysisSummary> {
        if (view == null || inputs == null || sink == null) return rejected("request.invalid")
        if (Thread.currentThread().isInterrupted)
            return ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
        return try {
            val rawInputs: List<*> = inputs
            if (rawInputs.any { it !is KernelInput }) return rejected("request.invalid")
            val declared = rawInputs.map { it as KernelInput }
            val selected = selectedChildren(view)
            for (item in selected) {
                if (!supported(item.input)) return rejected("device_tree.input_kind_unsupported")
                if (declared.none { it === item.input })
                    return rejected("device_tree.input_not_declared")
                if (item.input is KernelInput.RawFdt && item.child.childIndex() != 0)
                    return rejected("device_tree.child_out_of_range")
                if (item.input is KernelInput.ElfWithDeviceTrees && !item.child.usesElfSpan())
                    return rejected("device_tree.elf_selector_required")
                if (item.input !is KernelInput.ElfWithDeviceTrees && item.child.usesElfSpan())
                    return rejected("device_tree.selector_kind_mismatch")
            }
            val rootsByIdentity = IdentityHashMap<KernelSource, Root>()
            val roots = ArrayList<Root>()
            for (item in selected) {
                val source = item.input.source()
                var root = rootsByIdentity[source]
                if (root == null) {
                    root = Root(source, ArrayList())
                    rootsByIdentity[source] = root
                    roots.add(root)
                }
                root.children.add(item)
            }
            val checkpoint = OperationCheckpoint()
            val readers = IdentityHashMap<KernelSource, BoundedReader>()
            var emitted = 0L
            /**
             * Forwards a record to the sink with cancellation checks and checked output counting.
             */
            fun emit(record: DeviceTreeRecord) {
                checkpoint.check()
                try {
                    sink.accept(record)
                } catch (stopped: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw SinkFailure(stopped)
                } catch (failure: Exception) {
                    throw SinkFailure(failure)
                }
                emitted =
                    try {
                        Math.addExact(emitted, 1L)
                    } catch (_: ArithmeticException) {
                        throw FdtParser.OutputCapacity("resource.output_capacity")
                    }
            }

            SourceReader.useAll(roots.map { it.source }, checkpoint) { opened ->
                for (index in roots.indices) readers[roots[index].source] = opened[index]
                try {
                    scanSelected(view, selected, readers, checkpoint, ::emit)
                } finally {
                    readers.clear()
                }
            }
            checkpoint.check()
            val sourceCounts = sourceCounts(selected)
            ExtractionOutcome.Completed(
                AnalysisSummary(
                    BuildIdentityProvider.current(),
                    listOf(
                        ProviderSummary(
                            ProviderKind.DEVICE_TREE,
                            ProviderTerminalState.COMPLETED,
                            StableCode("provider.completed"))),
                    sourceCounts,
                    emitted,
                    false))
        } catch (stop: OperationStop) {
            ExtractionOutcome.Cancelled(stop.reason)
        } catch (cleanup: InputCleanupFailed) {
            failed(FailureStage.CLEANUP, "resource.cleanup_failed")
        } catch (failed: InputFailed) {
            if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.COORDINATION, failed.detail.value())
        } catch (_: OptionalOpenFailed) {
            if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.COORDINATION, "input.open_failed")
        } catch (_: OptionalReadFailed) {
            if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.COORDINATION, "input.read_failed")
        } catch (sinkFailure: SinkFailure) {
            if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.COORDINATION, "device_tree.sink_failed")
        } catch (malformed: ContainerMalformed) {
            failed(FailureStage.COORDINATION, malformed.reason)
        } catch (malformed: FdtParser.Malformed) {
            failed(FailureStage.COORDINATION, malformed.reason)
        } catch (capacity: FdtParser.OutputCapacity) {
            failed(FailureStage.RESOURCE, capacity.reason)
        } catch (overlay: OverlayComposer.Failure) {
            failed(FailureStage.COORDINATION, overlay.code)
        } catch (_: OutOfMemoryError) {
            failed(FailureStage.RESOURCE, "resource.memory_exhausted")
        } catch (_: Exception) {
            if (Thread.currentThread().isInterrupted)
                ExtractionOutcome.Cancelled(CancellationReason.CALLER_REQUEST)
            else failed(FailureStage.COORDINATION, "device_tree.scan_failed")
        }
    }

    /** Resolves selected child spans and scans either the base tree or composed overlay tree. */
    private fun scanSelected(
        view: DeviceTreeView,
        selected: List<Selected>,
        readers: IdentityHashMap<KernelSource, BoundedReader>,
        checkpoint: OperationCheckpoint,
        emit: (DeviceTreeRecord) -> Unit
    ) {
        val spans = IdentityHashMap<KernelInput, List<FdtSpan>>()
        val selectedSpans = IdentityHashMap<DeviceTreeChild, FdtSpan>()
        for (item in selected) {
            checkpoint.check()
            val root =
                readers[item.input.source()]
                    ?: throw InputFailed(StableCode("input.source_contract"))
            val candidates =
                spans[item.input]
                    ?: discover(item.input, root, checkpoint).also { spans[item.input] = it }
            val span =
                candidates.firstOrNull { matches(item.child, it) }
                    ?: throw ContainerMalformed("device_tree.child_out_of_range")
            selectedSpans[item.child] = span
        }
        if (view is DeviceTreeView.Base) {
            val child = view.baseChild()
            val item = selected.first { it.child === child || sameChildSelection(it.child, child) }
            val root = readers[item.input.source()]!!
            val span = selectedSpans[item.child]!!
            val leaf = span.reader(root)
            FdtParser(leaf, checkpoint).scan(visitor(child, span, emit))
            return
        }
        val overlayView = view as DeviceTreeView.Overlay
        val overlayChildren = ArrayList<DeviceTreeChild>(overlayView.overlays().size + 1)
        overlayChildren.add(overlayView.baseChild())
        overlayChildren.addAll(overlayView.overlays())
        val materials = ArrayList<OverlayComposer.Input>(overlayChildren.size)
        for (child in overlayChildren) {
            checkpoint.check()
            val item = selected.first { sameChildSelection(it.child, child) }
            val span = selectedSpans[item.child]!!
            val root = readers[item.input.source()]!!
            val tree = FdtParser(span.reader(root), checkpoint).parse()
            materials.add(OverlayComposer.Input(child, span, tree))
        }
        val composer = OverlayComposer(checkpoint)
        composer.applyAndScan(materials.first(), materials.drop(1), emit)
    }

    /** Creates a parser visitor that emits records with locations tied to a selected child. */
    private fun visitor(
        child: DeviceTreeChild,
        span: FdtSpan,
        emit: (DeviceTreeRecord) -> Unit
    ): FdtParser.ScanVisitor =
        object : FdtParser.ScanVisitor {
            /** Builds a device-tree source location from a child-relative offset and length. */
            private fun location(offset: Long, length: Long) =
                DeviceTreeLocation(
                    child,
                    UInt64.fromBits(offset),
                    UInt64.fromBits(Math.addExact(span.offset, offset)),
                    UInt64.fromBits(length),
                    StableCode("device_tree.direct"))

            /** Emits a node record located at the node token in the source blob. */
            override fun node(path: String, tokenOffset: Long) =
                emit(DeviceTreeRecord.Node(path, location(tokenOffset, 4)))

            /** Emits the start of a property value with its source location and byte length. */
            override fun propertyBegin(
                path: String,
                name: String,
                byteLength: Long,
                valueOffset: Long
            ) =
                emit(
                    DeviceTreeRecord.PropertyBegin(
                        path, name, UInt64.fromBits(byteLength), location(valueOffset, byteLength)))

            /** Emits a chunk of property bytes at the given property-relative offset. */
            override fun propertyChunk(
                path: String,
                name: String,
                propertyOffset: Long,
                bytes: ByteBuffer
            ) =
                emit(
                    io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordAccess.property(
                        path, name, UInt64.fromBits(propertyOffset), bytes))

            /** Emits the start of one `reg` tuple with its cell counts and source location. */
            override fun regTupleBegin(
                path: String,
                tupleIndex: Long,
                addressCells: Long,
                sizeCells: Long,
                byteLength: Long,
                tupleOffset: Long
            ) =
                emit(
                    DeviceTreeRecord.RegTupleBegin(
                        path,
                        UInt64.fromBits(tupleIndex),
                        addressCells,
                        sizeCells,
                        UInt64.fromBits(byteLength),
                        location(tupleOffset, byteLength)))

            /** Emits a chunk of bytes from one `reg` tuple. */
            override fun regTupleChunk(
                path: String,
                tupleIndex: Long,
                tupleOffset: Long,
                bytes: ByteBuffer
            ) =
                emit(
                    io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecordAccess.reg(
                        path, UInt64.fromBits(tupleIndex), UInt64.fromBits(tupleOffset), bytes))

            /** Emits an unavailable `reg` tuple record with its reason and source location. */
            override fun regTupleUnavailable(
                path: String,
                reason: String,
                valueOffset: Long,
                byteLength: Long
            ) =
                emit(
                    DeviceTreeRecord.RegTupleUnavailable(
                        path, StableCode(reason), location(valueOffset, byteLength)))
        }

    /** Discovers the FDT spans contained in a raw blob, vendor boot image, DTBO table, or ELF. */
    private fun discover(
        input: KernelInput,
        reader: BoundedReader,
        checkpoint: OperationCheckpoint
    ): List<FdtSpan> =
        when (input) {
            is KernelInput.RawFdt -> listOf(FdtSpan(0, reader.size, 0))
            is KernelInput.VendorBoot -> VendorBootParser(reader, checkpoint).parse().children
            is KernelInput.Dtbo ->
                DtboTableParser(reader, checkpoint).parse().entries.map {
                    FdtSpan(it.offset, it.size, it.ordinal)
                }

            is KernelInput.ElfWithDeviceTrees -> ElfFdtLocator(reader, checkpoint).locate().children
            else -> throw ContainerMalformed("device_tree.input_kind_unsupported")
        }

    /** Checks a child selector against the discovered span's index or ELF byte range. */
    private fun matches(child: DeviceTreeChild, span: FdtSpan): Boolean =
        if (child.usesElfSpan())
            span.offset == child.elfOffset().toBits() && span.size == child.elfTotalSize().toBits()
        else span.ordinal == child.childIndex()

    /** Reports whether an input kind can contain a device-tree blob. */
    private fun supported(input: KernelInput): Boolean =
        input is KernelInput.RawFdt ||
            input is KernelInput.VendorBoot ||
            input is KernelInput.Dtbo ||
            input is KernelInput.ElfWithDeviceTrees

    /** Returns the base and overlay children selected by a device-tree view. */
    private fun selectedChildren(view: DeviceTreeView): List<Selected> {
        val children =
            when (view) {
                is DeviceTreeView.Base -> listOf(view.baseChild())
                is DeviceTreeView.Overlay -> listOf(view.baseChild()) + view.overlays()
            }
        return children.map { Selected(it, it.input()) }
    }

    /** Checks whether two child selectors identify the same input object and span. */
    private fun sameChildSelection(left: DeviceTreeChild, right: DeviceTreeChild): Boolean =
        left.input() === right.input() &&
            left.childIndex() == right.childIndex() &&
            left.elfOffset() == right.elfOffset() &&
            left.elfTotalSize() == right.elfTotalSize()

    /** Counts distinct selected child and non-raw source identities as ready sources. */
    private fun sourceCounts(selected: List<Selected>): Map<SourceState, Long> {
        val identities = IdentityHashMap<Any, Boolean>()
        for (item in selected) {
            val input = item.input
            if (input !is KernelInput.RawFdt) identities.put(input.source(), true)
            identities.put(item.child, true)
        }
        return mapOf(SourceState.READY to identities.size.toLong())
    }

    /** Builds a request-validation rejection with a stable detail code. */
    private fun rejected(detail: String) =
        ExtractionOutcome.Rejected<AnalysisSummary>(
            RejectionStage.REQUEST_VALIDATION,
            ExtractionFailure(StableCode("request.invalid"), StableCode(detail)))

    /** Builds a failed analysis outcome with the supplied failure stage and reason. */
    private fun failed(stage: FailureStage, detail: String) =
        ExtractionOutcome.Failed<AnalysisSummary>(
            stage, ExtractionFailure(StableCode("scan.failed"), StableCode(detail)))
}
