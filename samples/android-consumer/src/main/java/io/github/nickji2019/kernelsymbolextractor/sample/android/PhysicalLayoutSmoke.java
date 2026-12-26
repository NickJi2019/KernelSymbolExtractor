/*
 * Provides physical-layout smoke checks for the Android consumer facade.
 */

package io.github.nickji2019.kernelsymbolextractor.sample.android;

import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.PhysicalRange;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Public blocking PhysicalLayout caller, compiled only against staged Maven artifacts. */
final class PhysicalLayoutSmoke {
    private static final String ROW =
            "0x20000000, 0x01000000, \"Kernel\", AddMem, SYS_MEM, SYS_MEM_CAP, Reserv, WRITE_BACK_XN";

    /** Prevents instantiation of the physical-layout smoke utility. */
    private PhysicalLayoutSmoke() {}

    /** Checks physical address extraction and the expected unavailable cases. */
    static void verify() {
        byte[] payload = ("[MemoryMap]\n" + ROW + "\n").getBytes(StandardCharsets.US_ASCII);
        ArtifactSource elfSource = source(elfFdt(payload));
        KernelInput.ElfWithDeviceTrees elf =
                (KernelInput.ElfWithDeviceTrees) KernelInput.elfWithDeviceTrees(elfSource);
        DeviceTreeChild child =
                DeviceTreeChild.elfOffset(
                        elf, UInt64.fromBits(4096), UInt64.fromBits(fdt(payload).length));
        DeviceTreeView view = DeviceTreeView.base(child);
        FactQuery.PhysicalRegion region = FactQuery.physicalRegion(view, "Kernel");
        FactQuery.KernelPhysicalLoad load = FactQuery.kernelPhysicalLoad(view);
        FactQuery.KernelPhysicalOffset offset = FactQuery.kernelPhysicalOffset(view);

        PreparationOutcome preparation =
                KernelResources.prepare(KernelSource.elfWithDeviceTrees(elfSource));
        if (!(preparation instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException(
                    "prepared ELF DeviceTree did not complete: " + preparation);
        FactReport report;
        try (PreparedResources prepared = ready.resources()) {
            FdtBlob blob =
                    prepared.resources().stream()
                            .map(FdtBlob.class::cast)
                            .findFirst()
                            .orElseThrow();
            ExtractionOutcome<CombinedFactReport> outcome =
                    AndroidKernelExtractors.analyzer()
                            .analyzePrepared(
                                    AnalysisRequest.of(region, load, offset),
                                    List.of(),
                                    java.util.Map.of(),
                                    java.util.Map.of(child, blob),
                                    List.of());
            if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> completed))
                throw new IllegalStateException(
                        "blocking prepared PhysicalLayout analysis did not complete: " + outcome);

            report = completed.report();
            FactResult<FactValue.PhysicalRegionValue> result = report.result(region);
            if (result.state() != FactState.VALUE
                    || !result.complete()
                    || result.candidates().size() != 1)
                throw new IllegalStateException("Kernel region result: " + result.state());
            PhysicalRange range = result.candidates().get(0).value().range();
            if (!range.base().toUnsignedString().equals("536870912")
                    || !range.size().toUnsignedString().equals("16777216"))
                throw new IllegalStateException("unexpected firmware-declared region: " + range);

            assertNoCandidate(report.result(load));
            assertNoCandidate(report.result(offset));

            if (result.supportingFacts().size() != 1)
                throw new IllegalStateException("expected one typed payload supporting fact");
            SupportingFact<?> supporting = result.supportingFacts().get(0);
            if (!(supporting.query() instanceof FactQuery.DeviceTreeProperty propertyQuery)
                    || !propertyQuery.path().equals("/sw/uefi/uefiplat")
                    || !propertyQuery.propertyName().equals("payload"))
                throw new IllegalStateException(
                        "unexpected supporting query: " + supporting.query());
            FactValue.DeviceTreePropertyValue property =
                    (FactValue.DeviceTreePropertyValue)
                            supporting.result().candidates().get(0).value();
            if (!java.util.Arrays.equals(payload, property.bytes()))
                throw new IllegalStateException("supporting property did not retain exact bytes");

            FactEvidence factEvidence = result.candidates().get(0).evidence().get(0);
            if (!(factEvidence instanceof CandidateEvidence evidence))
                throw new IllegalStateException("region value must retain ready CandidateEvidence");
            if (evidence.providerKind() != ProviderKind.PHYSICAL_LAYOUT
                    || evidence.source().providerAttempt().kind() != ProviderKind.PHYSICAL_LAYOUT
                    || !(evidence.location() instanceof EvidenceLocation.ViewAndLeaf location))
                throw new IllegalStateException(
                        "region evidence is missing its provider or leaf provenance");
            EvidenceLocation.ArtifactByteRange viewRange =
                    (EvidenceLocation.ArtifactByteRange) location.viewLocation();
            EvidenceLocation.ArtifactByteRange leafRange =
                    (EvidenceLocation.ArtifactByteRange) location.leafLocation();
            EvidenceLocation.ViewAndLeaf propertyLocation =
                    (EvidenceLocation.ViewAndLeaf)
                            supporting.result().candidates().get(0).evidence().get(0).location();
            EvidenceLocation.ArtifactByteRange propertyViewRange =
                    (EvidenceLocation.ArtifactByteRange) propertyLocation.viewLocation();
            long rowStart = new String(payload, StandardCharsets.US_ASCII).indexOf(ROW);
            long expectedViewOffset = propertyViewRange.offset().toBits() + rowStart;
            if (viewRange.offset().toBits() != expectedViewOffset
                    || leafRange.offset().toBits() != 4096L + expectedViewOffset
                    || viewRange.length().toBits() != ROW.length()
                    || !leafRange.length().equals(viewRange.length()))
                throw new IllegalStateException(
                        "evidence does not identify the full matching MemoryMap row");
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "could not close prepared PhysicalLayout fixture", failure);
        }

        var merged = CombinedFactReport.merge(report.request(), report.producer(), List.of(report));
        var original = report.result(region).supportingFacts().get(0);
        var result = merged.result(region);
        if (!result.usable() || result.supportingFacts().size() != 1)
            throw new IllegalStateException("region or its supporting fact was lost after close");
        var support = result.supportingFacts().get(0);
        var candidate = support.result().candidates().get(0);
        if (!support.query().equals(original.query())
                || candidate.evidence().get(0).source()
                        != original.result().candidates().get(0).evidence().get(0).source()
                || !(candidate.value() instanceof FactValue.DeviceTreePropertyValue property)
                || !java.util.Arrays.equals(payload, property.bytes()))
            throw new IllegalStateException("merge changed the payload or its source after close");
        assertNoCandidate(merged.result(load));
        assertNoCandidate(merged.result(offset));
    }

    /** Checks that a fact result contains no candidate. */
    private static void assertNoCandidate(FactResult<?> result) {
        if (result.state() != FactState.NO_CANDIDATE
                || !result.complete()
                || !result.candidates().isEmpty())
            throw new IllegalStateException(
                    "expected complete no-candidate result, got " + result.state());
    }

    /** Builds an ELF fixture containing an FDT payload. */
    private static byte[] elfFdt(byte[] payload) {
        byte[] tree = fdt(payload);
        int spanOffset = 4096;
        byte[] result = new byte[spanOffset + tree.length];
        result[0] = 0x7f;
        result[1] = 'E';
        result[2] = 'L';
        result[3] = 'F';
        result[4] = 2;
        result[5] = 1;
        result[6] = 1;
        ByteBuffer elf = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN);
        elf.putShort(16, (short) 2)
                .putShort(18, (short) 183)
                .putInt(20, 1)
                .putLong(32, 64)
                .putShort(52, (short) 64)
                .putShort(54, (short) 56)
                .putShort(56, (short) 1);
        elf.putInt(64, 1)
                .putInt(68, 5)
                .putLong(72, spanOffset)
                .putLong(80, 0)
                .putLong(88, 0)
                .putLong(96, tree.length)
                .putLong(104, tree.length)
                .putLong(112, 4096);
        System.arraycopy(tree, 0, result, spanOffset, tree.length);
        return result;
    }

    /** Builds an FDT fixture containing the requested payload. */
    private static byte[] fdt(byte[] payload) {
        ByteArrayOutputStream structure = new ByteArrayOutputStream();
        beginNode(structure, "");
        beginNode(structure, "sw");
        beginNode(structure, "uefi");
        beginNode(structure, "uefiplat");
        word(structure, 3);
        word(structure, payload.length);
        word(structure, 0);
        structure.write(payload, 0, payload.length);
        align(structure);
        word(structure, 2);
        word(structure, 2);
        word(structure, 2);
        word(structure, 2);
        word(structure, 9);
        byte[] strings = "payload\0".getBytes(StandardCharsets.US_ASCII);
        int structureOffset = 56;
        int stringsOffset = structureOffset + structure.size();
        int totalSize = stringsOffset + strings.length;
        return ByteBuffer.allocate(totalSize)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(0xd00dfeed)
                .putInt(totalSize)
                .putInt(structureOffset)
                .putInt(stringsOffset)
                .putInt(40)
                .putInt(17)
                .putInt(16)
                .putInt(0)
                .putInt(strings.length)
                .putInt(structure.size())
                .putLong(0)
                .putLong(0)
                .put(structure.toByteArray())
                .put(strings)
                .array();
    }

    /** Writes an FDT begin-node token and its NUL-terminated name. */
    private static void beginNode(ByteArrayOutputStream structure, String name) {
        word(structure, 1);
        byte[] bytes = (name + "\0").getBytes(StandardCharsets.US_ASCII);
        structure.write(bytes, 0, bytes.length);
        align(structure);
    }

    /** Pads the stream to the next four-byte boundary. */
    private static void align(ByteArrayOutputStream out) {
        while ((out.size() & 3) != 0) out.write(0);
    }

    /** Writes a 32-bit big-endian word. */
    private static void word(ByteArrayOutputStream out, int value) {
        byte[] bytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array();
        out.write(bytes, 0, bytes.length);
    }

    /** Creates a byte-array source for the fixture. */
    private static ArtifactSource source(byte[] bytes) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the fixture byte length. */
                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    /** Reads a fixture byte range. */
                    @Override
                    public ByteChunk readFully(long offset, int length) {
                        return ByteChunk.copyOf(
                                ByteBuffer.wrap(bytes, Math.toIntExact(offset), length)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** Implements the close contract without releasing any resources. */
                    @Override
                    public void close() {}
                };
    }
}
