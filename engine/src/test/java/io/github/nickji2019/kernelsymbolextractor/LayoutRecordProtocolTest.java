package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutMember;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutShape;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.LayoutTokenStore;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class LayoutRecordProtocolTest {
    private static final KernelRecord.SourceRef SOURCE = new KernelRecord.SourceRef(0, 0);
    private static final FactQuery.StructLayout QUERY = FactQuery.structLayout("foo",
            new VerificationPolicy.RequireIndependentFamilies(1));
    private static final EvidenceMethod METHOD = new EvidenceMethod(ProviderKind.BTF,
            EvidenceFamily.TYPE_INFO, new StableCode("btf.struct_layout"),
            java.util.Set.of(FactKind.STRUCT_LAYOUT));
    private static final StableCode REASON = new StableCode("source.test");
    private static final AnalysisRequest REQUEST = AnalysisRequest.of(QUERY);

    private static RecordProtocolSink sink() throws Exception {
        RecordProtocolSink sink = new RecordProtocolSink(REQUEST, record -> {}, true);
        sink.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        sink.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
        return sink;
    }

    private static KernelRecord.CandidateRef ref(long ordinal) {
        return new KernelRecord.CandidateRef(SOURCE, 0, 0, ordinal);
    }

    private static void begin(RecordProtocolSink sink, long ordinal) throws Exception {
        sink.accept(new KernelRecord.LayoutCandidateBegin(QUERY, METHOD, ref(ordinal),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(24))));
    }

    private static void tree(RecordProtocolSink sink, long ordinal, long bitOffset)
            throws Exception {
        KernelRecord.CandidateRef candidate = ref(ordinal);
        begin(sink, ordinal);
        sink.accept(new KernelRecord.LayoutTypeBegin(candidate,
                new LayoutShape.Struct("foo", UInt64.fromBits(16), 1)));
        sink.accept(new KernelRecord.LayoutMember(candidate, "bar",
                UInt64.fromBits(bitOffset), 3));
        sink.accept(new KernelRecord.LayoutTypeBegin(candidate, new LayoutShape.Pointer()));
        sink.accept(new KernelRecord.LayoutTypeEnd(candidate));
        sink.accept(new KernelRecord.LayoutTypeEnd(candidate));
        sink.accept(new KernelRecord.LayoutCandidateEnd(candidate));
    }

    private static void terminal(RecordProtocolSink sink, KernelRecord.FactEnd end)
            throws Exception {
        sink.accept(new KernelRecord.SourceEnd(SOURCE, DetectedFormat.RAW_BTF,
                SourceState.READY, UInt64.fromBits(64), List.of(), REASON));
        sink.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
        sink.accept(end);
    }

    @Test void comparesFullLayoutAndRejectsForgedConflictOrWinner() throws Exception {
        try (RecordProtocolSink equal = sink()) {
            tree(equal, 0, 1);
            tree(equal, 1, 1);
            terminal(equal, new KernelRecord.FactEnd.Value(0, QUERY, ref(0),
                    VerificationLevel.SINGLE_SOURCE, true));
        }
        try (RecordProtocolSink forgedConflict = sink()) {
            tree(forgedConflict, 0, 1);
            tree(forgedConflict, 1, 1);
            assertThrows(IllegalStateException.class, () -> terminal(forgedConflict,
                    new KernelRecord.FactEnd.Conflict(0, QUERY)));
        }
        try (RecordProtocolSink forgedWinner = sink()) {
            tree(forgedWinner, 0, 1);
            assertThrows(IllegalStateException.class, () -> terminal(forgedWinner,
                    new KernelRecord.FactEnd.Value(0, QUERY, ref(1),
                            VerificationLevel.SINGLE_SOURCE, true)));
        }
        try (RecordProtocolSink different = sink()) {
            tree(different, 0, 1);
            tree(different, 1, 8);
            tree(different, 2, 7);
            terminal(different, new KernelRecord.FactEnd.Conflict(0, QUERY));
        }
    }

    @Test void rejectsMissingChildAndIncompleteCandidate() throws Exception {
        try (RecordProtocolSink missingChild = sink()) {
            begin(missingChild, 0);
            missingChild.accept(new KernelRecord.LayoutTypeBegin(ref(0),
                    new LayoutShape.Struct("foo", UInt64.fromBits(16), 1)));
            missingChild.accept(new KernelRecord.LayoutMember(ref(0), "bar", UInt64.fromBits(1), 3));
            assertThrows(IllegalStateException.class, () -> missingChild.accept(
                    new KernelRecord.LayoutTypeEnd(ref(0))));
        }
        try (RecordProtocolSink incomplete = sink()) {
            begin(incomplete, 0);
            incomplete.accept(new KernelRecord.LayoutTypeBegin(ref(0),
                    new LayoutShape.Struct("foo", UInt64.fromBits(16), 0)));
            assertThrows(IllegalStateException.class, () -> incomplete.accept(
                    new KernelRecord.LayoutCandidateEnd(ref(0))));
        }
    }

    @Test void abortRequiresFailureAndCannotBecomeValue() throws Exception {
        try (RecordProtocolSink aborted = sink()) {
            begin(aborted, 0);
            aborted.accept(new KernelRecord.LayoutTypeBegin(ref(0),
                    new LayoutShape.Struct("foo", UInt64.fromBits(16), 1)));
            aborted.accept(new KernelRecord.LayoutCandidateAbort(ref(0),
                    new StableCode("btf.malformed")));
            aborted.accept(new KernelRecord.SourceProbeState(QUERY, METHOD, SOURCE, 0, 0,
                    KernelRecord.SourceProbeState.State.FAILED,
                    new StableCode("btf.malformed")));
            aborted.accept(new KernelRecord.SourceEnd(SOURCE, DetectedFormat.RAW_BTF,
                    SourceState.READY, UInt64.fromBits(64), List.of(), REASON));
            aborted.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.FAILED, REASON));
            assertThrows(IllegalStateException.class, () -> aborted.accept(
                    new KernelRecord.FactEnd.Value(0, QUERY, ref(0),
                            VerificationLevel.SINGLE_SOURCE, true)));
        }
        try (RecordProtocolSink dangling = sink()) {
            begin(dangling, 0);
            dangling.accept(new KernelRecord.LayoutCandidateAbort(ref(0),
                    new StableCode("btf.malformed")));
            assertThrows(IllegalStateException.class, () -> dangling.accept(
                    new KernelRecord.SourceEnd(SOURCE, DetectedFormat.RAW_BTF,
                            SourceState.READY, UInt64.fromBits(64), List.of(), REASON)));
        }
    }

    @Test void independentValidatorClassifiesScratchWriteAndDeleteFailures() throws Exception {
        RecordProtocolSink write = new RecordProtocolSink(REQUEST, record -> {},
                SourceKind.RAW_BTF, new LayoutTokenStore.Faults() {
                    @Override public void beforeWrite() throws IOException { throw new IOException("write"); }
                });
        write.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        write.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
        begin(write, 0);
        LayoutTokenStore.Problem writeFailure = assertThrows(LayoutTokenStore.Problem.class,
                () -> write.accept(new KernelRecord.LayoutTypeBegin(ref(0),
                        new LayoutShape.Struct("foo", UInt64.fromBits(16), 0))));
        assertFalse(writeFailure.cleanup());
        assertSame(writeFailure, write.layoutProblem());
        write.close();

        RecordProtocolSink deletion = new RecordProtocolSink(REQUEST, record -> {},
                SourceKind.RAW_BTF, new LayoutTokenStore.Faults() {
                    @Override public void beforeDelete() throws IOException { throw new IOException("delete"); }
                });
        deletion.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        deletion.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
        begin(deletion, 0);
        deletion.accept(new KernelRecord.LayoutTypeBegin(ref(0),
                new LayoutShape.Struct("foo", UInt64.fromBits(16), 0)));
        deletion.accept(new KernelRecord.LayoutTypeEnd(ref(0)));
        deletion.accept(new KernelRecord.LayoutCandidateEnd(ref(0)));
        assertTrue(assertThrows(LayoutTokenStore.Problem.class, deletion::close).cleanup());
    }

    @Test void sourceProviderAndValidatorCleanupAllRunAndReturnCleanup() throws Exception {
        Set<String> before = scratchDirs();
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0};
        ByteBuffer buffer = ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0)
                .putInt(24).putInt(0).putInt(40).putInt(40).putInt(strings.length);
        buffer.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        buffer.putInt(5).putInt((4 << 24) | 1).putInt(16)
                .putInt(9).putInt(1).putInt(32);
        buffer.put(strings);
        byte[] bytes = buffer.array();
        AtomicInteger sourceCloses = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes, (int) offset, length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() throws IOException {
                sourceCloses.incrementAndGet();
                throw new IOException("source close");
            }
        };
        AtomicInteger providerDeletes = new AtomicInteger();
        AtomicInteger validatorDeletes = new AtomicInteger();
        LayoutTokenStore.Faults provider = new LayoutTokenStore.Faults() {
            @Override public void beforeDelete() throws IOException {
                providerDeletes.incrementAndGet(); throw new IOException("provider delete");
            }
        };
        LayoutTokenStore.Faults validator = new LayoutTokenStore.Faults() {
            @Override public void beforeDelete() throws IOException {
                validatorDeletes.incrementAndGet(); throw new IOException("validator delete");
            }
        };
        ExtractionOutcome<AnalysisSummary> outcome = KernelScan.scanBtfSourceForTest(REQUEST,
                source, SourceKind.SYSFS_BTF_VMLINUX, BtfTarget.AARCH64_LE,
                record -> {}, provider, validator);
        ExtractionOutcome.Failed<?> failure = assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.CLEANUP, failure.stage());
        assertEquals(1, sourceCloses.get());
        assertEquals(1, providerDeletes.get());
        assertEquals(1, validatorDeletes.get());
        assertEquals(before, scratchDirs());
    }

    private static Set<String> scratchDirs() throws IOException {
        try (var paths = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return paths.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("kse-layout-"))
                    .collect(java.util.stream.Collectors.toSet());
        }
    }
}
