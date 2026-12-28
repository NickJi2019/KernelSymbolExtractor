/*
 * Checks typed device-tree facts, byte ownership, memory values, and child-source identity.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ObjectReferenceFixtures;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeLocation;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises device-tree fact values and typed query-source binding. */
final class DeviceTreeFactApiTest {
    /**
     * Checks immutability of device-tree scan events and the named reason for an unavailable reg
     * value.
     */
    @Test
    void deviceTreeScanEventsAreImmutableAndCarryNamedUnavailableRegReason() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        DeviceTreeChild leaf = DeviceTreeChild.index(input, 0);
        DeviceTreeLocation location =
                new DeviceTreeLocation(
                        leaf,
                        UInt64.fromBits(12),
                        UInt64.fromBits(12),
                        UInt64.fromBits(4),
                        new StableCode("device_tree.direct"));
        DeviceTreeRecord.Node node = new DeviceTreeRecord.Node("/soc", location);
        assertEquals("/soc", node.path());
        assertEquals(location, node.location());
        assertEquals(
                "fdt.reg.tuple",
                new DeviceTreeRecord.RegTupleUnavailable(
                                "/soc", new StableCode("fdt.reg.tuple"), location)
                        .reason()
                        .value());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new DeviceTreeRecord.RegTupleUnavailable(
                                "/soc", new StableCode("invented.reason"), location));

        ByteBuffer supplied =
                ModelSupport.copyBytes(ByteBuffer.wrap(new byte[] {1, 2}).asReadOnlyBuffer());
        DeviceTreeRecord.PropertyChunk chunk =
                new DeviceTreeRecord.PropertyChunk("/soc", "reg", UInt64.fromBits(0), supplied);
        var returned = chunk.bytes().asReadOnlyBuffer();
        assertTrue(returned.isReadOnly());
        assertEquals(2, returned.remaining());
    }

    /** Checks that raw property values own copied bytes and compare by content. */
    @Test
    void rawPropertyValueOwnsItsBytesAndUsesContentEquality() {
        byte[] supplied = {1, 2, 3};
        FactValue.DeviceTreePropertyValue value =
                new FactValue.DeviceTreePropertyValue("/soc", "reg", supplied);
        supplied[0] = 9;
        assertArrayEquals(new byte[] {1, 2, 3}, value.bytes());
        byte[] returned = value.bytes();
        returned[1] = 9;
        assertArrayEquals(new byte[] {1, 2, 3}, value.bytes());
        assertEquals(
                value, new FactValue.DeviceTreePropertyValue("/soc", "reg", new byte[] {1, 2, 3}));
        assertEquals(
                value.hashCode(),
                new FactValue.DeviceTreePropertyValue("/soc", "reg", new byte[] {1, 2, 3})
                        .hashCode());
    }

    /** Checks typed device-tree queries bind to the selected view. */
    @Test
    void deviceTreeQueriesAreTypedAndBindTheSelectedView() {
        KernelInput.RawFdt input = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        DeviceTreeView view = DeviceTreeView.base(DeviceTreeChild.index(input, 0));
        FactQuery.DeviceTreeNode node = FactQuery.deviceTreeNode(view, "/soc");
        FactQuery.DeviceTreeProperty property = FactQuery.deviceTreeProperty(view, "/soc", "reg");
        FactQuery.DeviceTreeCompatible compatible = FactQuery.deviceTreeCompatible(view, "/");
        FactQuery.DeviceTreeMemory memory = FactQuery.deviceTreeMemory(view);
        FactQuery.DeviceTreeReservedMemory reserved = FactQuery.deviceTreeReservedMemory(view);

        assertEquals(FactKind.DEVICE_TREE_NODE, node.factKind());
        assertEquals(FactValue.DeviceTreeNodeValue.class, node.valueClass());
        assertEquals(FactKind.DEVICE_TREE_PROPERTY, property.factKind());
        assertEquals(FactValue.DeviceTreePropertyValue.class, property.valueClass());
        assertEquals(FactKind.DEVICE_TREE_COMPATIBLE, compatible.factKind());
        assertEquals(FactValue.DeviceTreeCompatibleValue.class, compatible.valueClass());
        assertEquals(FactKind.DEVICE_TREE_MEMORY, memory.factKind());
        assertEquals(FactValue.DeviceTreeMemoryValue.class, memory.valueClass());
        assertEquals(FactKind.DEVICE_TREE_RESERVED_MEMORY, reserved.factKind());
        assertEquals(FactValue.DeviceTreeReservedMemoryValue.class, reserved.valueClass());
        assertEquals(
                List.of(node, property, compatible, memory, reserved),
                AnalysisRequest.of(node, property, compatible, memory, reserved).queries());
        assertThrows(ModelConstructionException.class, () -> FactQuery.deviceTreeNode(view, "soc"));
        assertThrows(
                ModelConstructionException.class,
                () -> FactQuery.deviceTreeProperty(view, "/soc/../x", "reg"));
    }

    /** Checks immutable structured memory values retain zero-sized tuples. */
    @Test
    void structuredMemoryValuesAreImmutableAndKeepZeroSizeTuples() {
        var range =
                new FactValue.DeviceTreeRange(
                        "/memory@0", UInt64.fromBits(0x1000), UInt64.fromBits(0));
        var value = new FactValue.DeviceTreeMemoryValue(new java.util.ArrayList<>(List.of(range)));
        assertEquals(List.of(range), value.ranges());
        assertThrows(UnsupportedOperationException.class, () -> value.ranges().add(range));
        assertEquals(value, new FactValue.DeviceTreeMemoryValue(List.of(range)));
    }

    /**
     * Checks ELF child identity requires exact offset and size and overlay duplication follows
     * input identity.
     */
    @Test
    void elfChildRequiresExactOffsetAndTotalSizeAndOverlayDuplicationUsesInputIdentity() {
        KernelInput.ElfWithDeviceTrees elf =
                (KernelInput.ElfWithDeviceTrees) TestSources.inputElfWithDeviceTrees(new EmptySource());
        DeviceTreeChild selected =
                DeviceTreeChild.elfOffset(elf, UInt64.fromBits(0x1000), UInt64.fromBits(40));
        assertTrue(selected.usesElfSpan());
        assertEquals(0x1000, selected.elfOffset().toBits());
        assertEquals(40, selected.elfTotalSize().toBits());
        assertThrows(ModelConstructionException.class, () -> DeviceTreeChild.index(elf, 0));
        assertThrows(ModelConstructionException.class, () -> new DeviceTreeChild(elf, -1));
        assertThrows(
                ModelConstructionException.class,
                () ->
                        DeviceTreeChild.elfOffset(
                                TestSources.inputVendorBoot(new EmptySource()),
                                UInt64.fromBits(0),
                                UInt64.fromBits(40)));

        KernelInput.Dtbo first = (KernelInput.Dtbo) TestSources.inputDtbo(new EmptySource());
        KernelInput.Dtbo second = (KernelInput.Dtbo) TestSources.inputDtbo(first.source());
        KernelInput.RawFdt rawBase = (KernelInput.RawFdt) TestSources.inputRawFdt(new EmptySource());
        DeviceTreeChild firstChild = DeviceTreeChild.index(first, 0);
        DeviceTreeChild distinctInputChild = DeviceTreeChild.index(second, 0);
        DeviceTreeChild baseChild = DeviceTreeChild.index(rawBase, 0);
        assertDoesNotThrow(
                () -> DeviceTreeView.overlay(baseChild, List.of(firstChild, distinctInputChild)));
        assertThrows(
                ModelConstructionException.class,
                () -> DeviceTreeView.overlay(baseChild, List.of(firstChild, firstChild)));
        assertThrows(
                ModelConstructionException.class,
                () -> DeviceTreeView.overlay(firstChild, List.of(firstChild)));
        DeviceTreeChild highIndex = DeviceTreeChild.index(first, 128);
        assertThrows(
                ModelConstructionException.class,
                () ->
                        DeviceTreeView.overlay(
                                baseChild, List.of(highIndex, DeviceTreeChild.index(first, 128))));
    }

    /**
     * Checks a source attempt can report a failed child path without changing sibling provider
     * outcomes.
     */
    @Test
    void sourceFactAttemptCanCarryFailedChildPathWithoutChangingOtherProviders() {
        KernelInput.VendorBoot input =
                (KernelInput.VendorBoot) TestSources.inputVendorBoot(new EmptySource());
        FactQuery.DeviceTreeNode query =
                FactQuery.deviceTreeNode(DeviceTreeView.base(DeviceTreeChild.index(input, 4)), "/");
        ProviderAttempt provider =
                ObjectReferenceFixtures.provider(
                        ProviderKind.DEVICE_TREE, ProviderTerminalState.FAILED);
        SourceAttempt root =
                ObjectReferenceFixtures.source(
                        provider,
                        query.scope(),
                        SourceState.READY,
                        SourceKind.VENDOR_BOOT,
                        DetectedFormat.VENDOR_BOOT);
        SourceAttempt child =
                ObjectReferenceFixtures.source(
                        provider,
                        query.scope(),
                        SourceState.NOT_OPENED,
                        SourceKind.RAW_FDT,
                        DetectedFormat.UNKNOWN);
        ViewProvenance.SingleSourcePath failed =
                new ViewProvenance.SingleSourcePath(
                        root,
                        child,
                        List.of(),
                        ViewTerminal.failed(new StableCode("device_tree.child_out_of_range")));
        FactAttempt.FromSource attempt =
                new FactAttempt.FromSource(
                        query,
                        child,
                        FactAttempt.State.FAILED,
                        new StableCode("device_tree.child_out_of_range"),
                        Optional.of(failed));

        assertSame(failed, attempt.viewProvenance().orElseThrow());
        assertSame(root, failed.root());
        assertSame(child, failed.source());
        assertInstanceOf(ViewTerminal.Failed.class, failed.terminal());
        assertThrows(
                ModelConstructionException.class,
                () ->
                        new FactAttempt.FromSource(
                                query,
                                root,
                                FactAttempt.State.FAILED,
                                new StableCode("device_tree.child_out_of_range"),
                                Optional.of(failed)));
        assertTrue(
                new FactAttempt.FromSource(
                                query,
                                child,
                                FactAttempt.State.FAILED,
                                new StableCode("device_tree.child_out_of_range"))
                        .viewProvenance()
                        .isEmpty());

        ProviderFactReport report =
                new ProviderFactReport(
                        AnalysisRequest.of(query),
                        ObjectReferenceFixtures.PRODUCER,
                        ProviderKind.DEVICE_TREE,
                        List.of(
                                new FactEntry<>(
                                        query,
                                        new FactResult<>(
                                                FactState.FAILED,
                                                false,
                                                List.of(),
                                                List.of(attempt),
                                                List.of()))),
                        List.of(child),
                        provider);
        assertTrue(report.sources().stream().anyMatch(item -> item == root));
        assertTrue(report.sources().stream().anyMatch(item -> item == child));
    }

    /** Provides an unopened source used to check no-input and source binding rules. */
    private static final class EmptySource implements ArtifactSource {
        /**
         * Returns an unopened lease so tests can verify that preparation does not borrow this
         * source.
         */
        @Override
        public ReadLease openRead() {
            throw new UnsupportedOperationException();
        }
    }
}
