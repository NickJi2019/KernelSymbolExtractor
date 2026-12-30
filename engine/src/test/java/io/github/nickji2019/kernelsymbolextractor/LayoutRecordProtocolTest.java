/*
 * Exercises validation of the layout record protocol and cleanup failures.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.validation.LayoutTokenStore;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Tests candidate layout comparison and protocol validation. */
final class LayoutRecordProtocolTest {
    private static final KernelRecord.SourceRef SOURCE = new KernelRecord.SourceRef(0, 0);
    private static final FactQuery.StructLayout QUERY =
            FactQuery.structLayout("foo", new VerificationPolicy.RequireIndependentFamilies(1));
    private static final EvidenceMethod METHOD =
            new EvidenceMethod(
                    ProviderKind.BTF,
                    EvidenceFamily.TYPE_INFO,
                    new StableCode("btf.struct_layout"),
                    java.util.Set.of(FactKind.STRUCT_LAYOUT));
    private static final StableCode REASON = new StableCode("source.test");
    private static final AnalysisRequest REQUEST = AnalysisRequest.of(QUERY);

    /** Creates a temporary record protocol sink for validation assertions. */
    private static RecordProtocolSink sink() throws Exception {
        RecordProtocolSink sink = new RecordProtocolSink(REQUEST, record -> {}, true);
        sink.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        sink.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
        return sink;
    }

    /** Creates a candidate reference with the supplied ordinal. */
    private static KernelRecord.CandidateRef ref(long ordinal) {
        return new KernelRecord.CandidateRef(SOURCE, 0, 0, ordinal);
    }

    /** Starts a candidate record sequence for the given ordinal. */
    private static void begin(RecordProtocolSink sink, long ordinal) throws Exception {
        sink.accept(
                new KernelRecord.LayoutCandidateBegin(
                        QUERY,
                        METHOD,
                        ref(ordinal),
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(24), UInt64.fromBits(24))));
    }

    /** Emits a tree record at the requested bit offset. */
    private static void tree(RecordProtocolSink sink, long ordinal, long bitOffset)
            throws Exception {
        KernelRecord.CandidateRef candidate = ref(ordinal);
        begin(sink, ordinal);
        sink.accept(
                new KernelRecord.LayoutTypeBegin(
                        candidate, new LayoutShape.Struct("foo", UInt64.fromBits(16), 1)));
        sink.accept(new KernelRecord.LayoutMember(candidate, "bar", UInt64.fromBits(bitOffset), 3));
        sink.accept(new KernelRecord.LayoutTypeBegin(candidate, new LayoutShape.Pointer()));
        sink.accept(new KernelRecord.LayoutTypeEnd(candidate));
        sink.accept(new KernelRecord.LayoutTypeEnd(candidate));
        sink.accept(new KernelRecord.LayoutCandidateEnd(candidate));
    }

    /** Emits the supplied fact terminal record. */
    private static void terminal(RecordProtocolSink sink, KernelRecord.FactEnd end)
            throws Exception {
        sink.accept(
                new KernelRecord.SourceEnd(
                        SOURCE,
                        DetectedFormat.RAW_BTF,
                        SourceState.READY,
                        UInt64.fromBits(64),
                        List.of(),
                        REASON));
        sink.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
        sink.accept(end);
    }

    /** Lists scratch directories present before a cleanup test. */
    private static Set<String> scratchDirs() throws IOException {
        try (var paths = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return paths.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("kse-layout-"))
                    .collect(java.util.stream.Collectors.toSet());
        }
    }

    private static final DamageObservation DAMAGE =
            new DamageObservation(REASON, List.of(), List.of());

    private static KernelRecord.RecoveryCandidate recovered(long ordinal, RecoveryStatus status) {
        return new KernelRecord.RecoveryCandidate(
                QUERY, METHOD, ref(ordinal),
                new FactValue.StructLayoutValue(
                        new LayoutType.StructType("foo", UInt64.fromBits(16), List.of())),
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(24), UInt64.fromBits(24)),
                status, DAMAGE);
    }

    private static KernelRecord.SourceEnd damaged(SourceState state, DamageObservation damage) {
        return new KernelRecord.SourceEnd(
                SOURCE, DetectedFormat.RAW_BTF, state, UInt64.fromBits(64),
                List.of(), REASON, List.of(damage));
    }

    private static void finishRecovery(RecordProtocolSink sink) throws Exception {
        sink.accept(damaged(SourceState.PARTIAL, DAMAGE));
        sink.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.COMPLETED, REASON));
    }

    @Test
    void recoveredLayoutRequiresMatchingDamageAndCannotAlsoBeATokenTree() throws Exception {
        var unique = recovered(0, RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE);
        var unrelated = new DamageObservation(new StableCode("other.damage"), List.of(), List.of());
        for (KernelRecord invalid : List.of(
                damaged(SourceState.READY, DAMAGE),
                damaged(SourceState.BTF_CORRUPT, DAMAGE),
                damaged(SourceState.PARTIAL, unrelated),
                recovered(1, RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE))) {
            try (var protocol = sink()) {
                protocol.accept(unique);
                assertThrows(IllegalStateException.class, () -> protocol.accept(invalid));
            }
        }
        try (var protocol = sink()) {
            protocol.accept(unique);
            assertThrows(IllegalStateException.class, () -> begin(protocol, 1));
        }
        try (var protocol = sink()) {
            tree(protocol, 0, 1);
            assertThrows(IllegalStateException.class, () ->
                    protocol.accept(recovered(1, RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE)));
        }
    }

    @Test
    void recoveredLayoutChecksWinnerPolicyConflictAndUnresolvedReferences() throws Exception {
        var value = new KernelRecord.FactEnd.Value(
                0, QUERY, ref(0), VerificationLevel.SINGLE_SOURCE, true);
        var partial = new KernelRecord.FactEnd.Partial(0, QUERY, List.of(ref(0)), REASON);
        for (RecoveryStatus status : RecoveryStatus.values()) {
            boolean unique = status == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE;
            try (var protocol = sink()) {
                protocol.accept(recovered(0, status));
                finishRecovery(protocol);
                protocol.accept(unique ? value : partial);
            }
            for (var invalid : List.of(
                    unique ? partial : value,
                    new KernelRecord.FactEnd.Partial(0, QUERY, List.of(), REASON),
                    new KernelRecord.FactEnd.Partial(0, QUERY, List.of(ref(1)), REASON),
                    new KernelRecord.FactEnd.Conflict(0, QUERY),
                    new KernelRecord.FactEnd.Value(0, QUERY, ref(1), VerificationLevel.SINGLE_SOURCE, true),
                    new KernelRecord.FactEnd.Value(0, QUERY, ref(0), VerificationLevel.SINGLE_SOURCE, false))) {
                try (var protocol = sink()) {
                    protocol.accept(recovered(0, status));
                    finishRecovery(protocol);
                    assertThrows(IllegalStateException.class, () -> protocol.accept(invalid));
                }
            }
        }
    }

    /** Checks full layout comparison and rejection of forged conflicts and winners. */
    @Test
    void comparesFullLayoutAndRejectsForgedConflictOrWinner() throws Exception {
        try (RecordProtocolSink equal = sink()) {
            tree(equal, 0, 1);
            tree(equal, 1, 1);
            terminal(
                    equal,
                    new KernelRecord.FactEnd.Value(
                            0, QUERY, ref(0), VerificationLevel.SINGLE_SOURCE, true));
        }
        try (RecordProtocolSink forgedConflict = sink()) {
            tree(forgedConflict, 0, 1);
            tree(forgedConflict, 1, 1);
            assertThrows(
                    IllegalStateException.class,
                    () -> terminal(forgedConflict, new KernelRecord.FactEnd.Conflict(0, QUERY)));
        }
        try (RecordProtocolSink forgedWinner = sink()) {
            tree(forgedWinner, 0, 1);
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            terminal(
                                    forgedWinner,
                                    new KernelRecord.FactEnd.Value(
                                            0,
                                            QUERY,
                                            ref(1),
                                            VerificationLevel.SINGLE_SOURCE,
                                            true)));
        }
        try (RecordProtocolSink different = sink()) {
            tree(different, 0, 1);
            tree(different, 1, 8);
            tree(different, 2, 7);
            terminal(different, new KernelRecord.FactEnd.Conflict(0, QUERY));
        }
    }

    /** Checks rejection of missing children and incomplete candidates. */
    @Test
    void rejectsMissingChildAndIncompleteCandidate() throws Exception {
        try (RecordProtocolSink missingChild = sink()) {
            begin(missingChild, 0);
            missingChild.accept(
                    new KernelRecord.LayoutTypeBegin(
                            ref(0), new LayoutShape.Struct("foo", UInt64.fromBits(16), 1)));
            missingChild.accept(
                    new KernelRecord.LayoutMember(ref(0), "bar", UInt64.fromBits(1), 3));
            assertThrows(
                    IllegalStateException.class,
                    () -> missingChild.accept(new KernelRecord.LayoutTypeEnd(ref(0))));
        }
        try (RecordProtocolSink incomplete = sink()) {
            begin(incomplete, 0);
            incomplete.accept(
                    new KernelRecord.LayoutTypeBegin(
                            ref(0), new LayoutShape.Struct("foo", UInt64.fromBits(16), 0)));
            assertThrows(
                    IllegalStateException.class,
                    () -> incomplete.accept(new KernelRecord.LayoutCandidateEnd(ref(0))));
        }
    }

    /** Checks that abort terminals require failure and cannot be accepted as values. */
    @Test
    void abortRequiresFailureAndCannotBecomeValue() throws Exception {
        try (RecordProtocolSink aborted = sink()) {
            begin(aborted, 0);
            aborted.accept(
                    new KernelRecord.LayoutTypeBegin(
                            ref(0), new LayoutShape.Struct("foo", UInt64.fromBits(16), 1)));
            aborted.accept(
                    new KernelRecord.LayoutCandidateAbort(ref(0), new StableCode("btf.malformed")));
            aborted.accept(
                    new KernelRecord.SourceProbeState(
                            QUERY,
                            METHOD,
                            SOURCE,
                            0,
                            0,
                            KernelRecord.SourceProbeState.State.FAILED,
                            new StableCode("btf.malformed")));
            aborted.accept(
                    new KernelRecord.SourceEnd(
                            SOURCE,
                            DetectedFormat.RAW_BTF,
                            SourceState.READY,
                            UInt64.fromBits(64),
                            List.of(),
                            REASON));
            aborted.accept(new KernelRecord.ProviderEnd(0, ProviderTerminalState.FAILED, REASON));
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            aborted.accept(
                                    new KernelRecord.FactEnd.Value(
                                            0,
                                            QUERY,
                                            ref(0),
                                            VerificationLevel.SINGLE_SOURCE,
                                            true)));
        }
        try (RecordProtocolSink dangling = sink()) {
            begin(dangling, 0);
            dangling.accept(
                    new KernelRecord.LayoutCandidateAbort(ref(0), new StableCode("btf.malformed")));
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            dangling.accept(
                                    new KernelRecord.SourceEnd(
                                            SOURCE,
                                            DetectedFormat.RAW_BTF,
                                            SourceState.READY,
                                            UInt64.fromBits(64),
                                            List.of(),
                                            REASON)));
        }
    }

    /** Verifies that the independent validator classifies scratch write and deletion failures. */
    @Test
    void independentValidatorClassifiesScratchWriteAndDeleteFailures() throws Exception {
        RecordProtocolSink write =
                new RecordProtocolSink(
                        REQUEST,
                        record -> {},
                        SourceKind.RAW_BTF,
                        new LayoutTokenStore.Faults() {
                            /** Injects a scratch write failure before writing. */
                            @Override
                            public void beforeWrite() throws IOException {
                                throw new IOException("write");
                            }
                        });
        write.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        write.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
        begin(write, 0);
        LayoutTokenStore.Problem writeFailure =
                assertThrows(
                        LayoutTokenStore.Problem.class,
                        () ->
                                write.accept(
                                        new KernelRecord.LayoutTypeBegin(
                                                ref(0),
                                                new LayoutShape.Struct(
                                                        "foo", UInt64.fromBits(16), 0))));
        assertFalse(writeFailure.cleanup());
        assertSame(writeFailure, write.layoutProblem());
        write.close();

        RecordProtocolSink deletion =
                new RecordProtocolSink(
                        REQUEST,
                        record -> {},
                        SourceKind.RAW_BTF,
                        new LayoutTokenStore.Faults() {
                            /** Injects a scratch deletion failure before removal. */
                            @Override
                            public void beforeDelete() throws IOException {
                                throw new IOException("delete");
                            }
                        });
        deletion.accept(new KernelRecord.ProviderBegin(0, ProviderKind.BTF));
        deletion.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.RAW_BTF));
        begin(deletion, 0);
        deletion.accept(
                new KernelRecord.LayoutTypeBegin(
                        ref(0), new LayoutShape.Struct("foo", UInt64.fromBits(16), 0)));
        deletion.accept(new KernelRecord.LayoutTypeEnd(ref(0)));
        deletion.accept(new KernelRecord.LayoutCandidateEnd(ref(0)));
        assertTrue(assertThrows(LayoutTokenStore.Problem.class, deletion::close).cleanup());
    }

    /** Checks that source, provider, and validator cleanup all run and return cleanup failures. */
    @Test
    void sourceProviderAndValidatorCleanupAllRunAndReturnCleanup() throws Exception {
        Set<String> before = scratchDirs();
        byte[] strings = new byte[] {0, 'i', 'n', 't', 0, 'f', 'o', 'o', 0, 'b', 'a', 'r', 0};
        ByteBuffer buffer =
                ByteBuffer.allocate(24 + 40 + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) 0xeb9f)
                .put((byte) 1)
                .put((byte) 0)
                .putInt(24)
                .putInt(0)
                .putInt(40)
                .putInt(40)
                .putInt(strings.length);
        buffer.putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        buffer.putInt(5).putInt((4 << 24) | 1).putInt(16).putInt(9).putInt(1).putInt(32);
        buffer.put(strings);
        byte[] bytes = buffer.array();
        AtomicInteger sourceCloses = new AtomicInteger();
        ArtifactSource source =
                () ->
                        new ArtifactSource.ReadLease() {
                            /** Returns the size of the synthetic source. */
                            @Override
                            public long size() {
                                return bytes.length;
                            }

                            /** Reads the requested source range. */
                            @Override
                            public ByteBuffer readFully(long offset, int length) {
                                return ModelSupport.copyBytes(
                                        ByteBuffer.wrap(bytes, (int) offset, length)
                                                .slice()
                                                .asReadOnlyBuffer());
                            }

                            /** Closes the source and may report a cleanup error. */
                            @Override
                            public void close() throws IOException {
                                sourceCloses.incrementAndGet();
                                throw new IOException("source close");
                            }
                        };
        AtomicInteger providerDeletes = new AtomicInteger();
        AtomicInteger validatorDeletes = new AtomicInteger();
        LayoutTokenStore.Faults provider =
                new LayoutTokenStore.Faults() {
                    /** Injects a deletion failure for the first cleanup participant. */
                    @Override
                    public void beforeDelete() throws IOException {
                        providerDeletes.incrementAndGet();
                        throw new IOException("provider delete");
                    }
                };
        LayoutTokenStore.Faults validator =
                new LayoutTokenStore.Faults() {
                    /** Injects a deletion failure for the next cleanup participant. */
                    @Override
                    public void beforeDelete() throws IOException {
                        validatorDeletes.incrementAndGet();
                        throw new IOException("validator delete");
                    }
                };
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelScan.scanBtfSourceForTest(
                        REQUEST,
                        TestSources.borrow(source),
                        SourceKind.SYSFS_BTF_VMLINUX,
                        BtfTarget.AARCH64_LE,
                        record -> {},
                        provider,
                        validator);
        ExtractionOutcome.Failed<?> failure =
                assertInstanceOf(ExtractionOutcome.Failed.class, outcome);
        assertEquals(FailureStage.CLEANUP, failure.stage());
        assertEquals(1, sourceCloses.get());
        assertEquals(1, providerDeletes.get());
        assertEquals(1, validatorDeletes.get());
        assertEquals(before, scratchDirs());
    }
}
