package io.github.nickji2019.kernelsymbolextractor.sample.android;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import dalvik.system.BaseDexClassLoader;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessObservation;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAccessShape;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeNumericProof;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationDiagnostic;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationSymbolEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationTerminal;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationVerification;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSemanticConfidence;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSymbolBinding;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderSummary;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.CoordinateMapping;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

public final class StagedRuntimeTest {
    private static final String R2G3_TAG = "KSE-R2-G3";
    private static final String R2F1_INPUT = "r2f1-kernel-6.6";
    private static final String R2F1_IMAGE_SHA256 =
            "ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9";

    @Test public void loadsNativeLibraryFromTargetApplication() {
        String name = "kernel_symbol_extractor_decoder";
        String file = System.mapLibraryName(name);
        ApplicationInfo app = InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getApplicationInfo();
        // Check the same loader that resolves the loadLibrary call below.
        BaseDexClassLoader loader = (BaseDexClassLoader) StagedRuntimeTest.class.getClassLoader();
        String path = loader.findLibrary(name);
        assertNotNull("Native library missing from the installed sample", path);
        assertTrue("Native library resolved outside the target application",
                path.equals(app.sourceDir + "!/lib/arm64-v8a/" + file)
                        || path.equals(app.nativeLibraryDir + "/" + file));
        System.loadLibrary(name);
    }

    @Test public void readsSyntheticReportAfterResourceClose() {
        AndroidConsumerSmoke.verifyMetadataAvailability();
    }

    @Test public void preparesResourcesAndChecksFailurePriority() {
        AndroidConsumerSmoke.verifyKernelResourcePreparationContract();
    }

    @Test public void stagedReleaseKeepsMoveWideTypedParityAndCallArgumentResult() {
        AndroidConsumerSmoke.verifyMoveWideDecoderParity();
    }

    @Test public void readsCredAndCallArgumentReportsAfterPreparedOwnerClose() {
        AndroidConsumerSmoke.verifyCodeReportsSurviveResourceClose();
    }

    @Test public void overlappingCredEvidenceRemainsInsufficientAfterPreparedOwnerClose()
            throws Exception {
        byte[] bytes = new byte[256];
        ByteBuffer image = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, bytes.length);
        bytes[56] = (byte) 'A'; bytes[57] = (byte) 'R';
        bytes[58] = (byte) 'M'; bytes[59] = (byte) 'd';
        image.putInt(64, 0xd5384114).putInt(68, 0xf943c288)
                .putInt(72, 0x911e0289).putInt(76, 0xc89ffd35)
                .putInt(80, 0xd65f03c0);
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(Arrays.copyOfRange(bytes,
                        (int) offset, (int) offset + length)).asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        PreparationOutcome prepared = KernelResources.prepare(KernelSource.arm64Image(source));
        assertTrue(String.valueOf(prepared), prepared instanceof PreparationOutcome.Ready);
        CodeMemberRelationReport report;
        try (PreparedResources owner = ((PreparationOutcome.Ready) prepared).resources()) {
            Arm64Image arm64 = (Arm64Image) owner.resources().stream()
                    .filter(Arm64Image.class::isInstance).findFirst().orElseThrow();
            CodeFunctionWindow overlap = new CodeFunctionWindow(CodeMemberRelationId.CRED,
                    "commit_creds", UInt64.fromBits(64), UInt64.fromBits(84),
                    SymbolAddressCoordinate.TEXT_RELATIVE);
            CodeFunctionWindow samePhysicalWindow = new CodeFunctionWindow(CodeMemberRelationId.CRED,
                    "prepare_creds", UInt64.fromBits(64), UInt64.fromBits(84),
                    SymbolAddressCoordinate.TEXT_RELATIVE);
            ExtractionOutcome<CodeMemberRelationReport> outcome =
                    AndroidConsumerSmoke.analyzeCodeMemberRelations(arm64,
                            new CodeMemberRelationQuery(UInt64.fromBits(0),
                                    Set.of(CodeMemberRelationId.CRED), List.of(),
                                    List.of(overlap, samePhysicalWindow), null));
            assertTrue(String.valueOf(outcome),
                    outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
            report = ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
        }
        CodeMemberRelationResult relation = report.relations().get(0);
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal());
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status());
        assertFalse(relation.usable());
        assertTrue(relation.candidates().isEmpty());
        assertEquals("code_member_relation.physical_evidence_not_independent",
                relation.diagnostics().get(0).code().value());
    }

    @Test public void probesCredOnOptInGkiImage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath(R2F1_INPUT);
        if (!input.isFile()) Log.i(R2G3_TAG, "revision=R2-G3 outcome=NOT_RUN input=missing");
        assumeTrue("R2-F1 opt-in input is missing", input.isFile());
        assertEquals("R2-F1 input identity mismatch", R2F1_IMAGE_SHA256, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();

            @Override public long size() { return size; }

            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-F1 bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }

            @Override public void close() throws IOException { file.close(); }
        };

        assertG1CommitCredsParity(source);
        assertG5dTargetPathParity(source);

        PreparationOutcome preparation = KernelResources.prepare(KernelSource.arm64Image(source));
        assertTrue("R2-G5e fixed input preparation must be Ready",
                preparation instanceof PreparationOutcome.Ready);
        PreparationOutcome.Ready ready = (PreparationOutcome.Ready) preparation;

        ExtractionOutcome<CodeMemberRelationReport> outcome;
        try (PreparedResources owner = ready.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().stream()
                    .filter(Arm64Image.class::isInstance).findFirst().orElseThrow();
            CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.CRED), List.of(), List.of(
                    new CodeFunctionWindow(CodeMemberRelationId.CRED, "prepare_creds",
                            UInt64.fromBits(0xe1e9cL), UInt64.fromBits(0xe2198L),
                            SymbolAddressCoordinate.TEXT_RELATIVE),
                    new CodeFunctionWindow(CodeMemberRelationId.CRED, "commit_creds",
                            UInt64.fromBits(0xe2444L), UInt64.fromBits(0xe274cL),
                            SymbolAddressCoordinate.TEXT_RELATIVE)), null);
            outcome = AndroidConsumerSmoke.analyzeCodeMemberRelations(image, query);
        }
        assertTrue("R2-G5e fixed input analysis must be Completed",
                outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
        CodeMemberRelationReport report =
                ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
        assertAndLogSafeProvisionalCredCandidates(report);
        Log.i(R2G3_TAG, "revision=R2-G6a kind=facade " + outcomeSummary(report)
                + " paritySites=19 semanticSites=7 scanLines=3"
                + " candidateLines=2 observationLines=6");
    }

    @Test public void provesPrioOnOptInGkiImage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath(R2F1_INPUT);
        if (!input.isFile()) Log.i(R2G3_TAG, "revision=R2-G7 outcome=NOT_RUN input=missing");
        assumeTrue("R2-G7 opt-in input is missing", input.isFile());
        assertEquals("R2-G7 input identity mismatch", R2F1_IMAGE_SHA256, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();

            @Override public long size() { return size; }

            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G7 bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }

            @Override public void close() throws IOException { file.close(); }
        };

        long start = 0xf2830L;
        long end = 0xf2840L;
        ArrayList<CodeWordRecord> scanned = new ArrayList<>();
        ExtractionOutcome<CodeScanSummary> scanOutcome = AndroidKernelExtractors.scanCode(
                new CodeInput.Arm64Image(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), record -> {
                    if (record instanceof KernelRecord.CodeWord word) scanned.add(word.record());
                });
        assertTrue("R2-G7 bounded scan must complete",
                scanOutcome instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        CodeScanSummary scan = ((ExtractionOutcome.Completed<CodeScanSummary>) scanOutcome).report();
        assertEquals(4, scan.emittedWords());
        assertTrue(scan.rawCoverageComplete());
        assertEquals(4, scanned.size());
        Aarch64Instruction.Mnemonic[] expected = { Aarch64Instruction.Mnemonic.LDR,
                Aarch64Instruction.Mnemonic.SUB, Aarch64Instruction.Mnemonic.RET };
        for (int index = 0; index < expected.length; index++) {
            CodeWordRecord record = scanned.get(index);
            assertTrue("R2-G7 reachable site must be typed",
                    record.decode() instanceof CodeWordRecord.Decode.Recognized);
            Aarch64Instruction instruction =
                    ((CodeWordRecord.Decode.Recognized) record.decode()).instruction();
            assertEquals(expected[index], instruction.mnemonic());
            assertEquals(start + index * 4L, instruction.pc().toBits());
            assertEquals(instruction.pc(), record.textRelativePc());
        }

        PreparationOutcome preparation = KernelResources.prepare(KernelSource.arm64Image(source));
        assertTrue("R2-G7 fixed input preparation must be Ready",
                preparation instanceof PreparationOutcome.Ready);
        CodeMemberRelationReport report;
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            Arm64Image image = (Arm64Image) owner.resources().stream()
                    .filter(Arm64Image.class::isInstance).findFirst().orElseThrow();
            CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.PRIO), List.of(), List.of(
                    new CodeFunctionWindow(CodeMemberRelationId.PRIO, "task_prio",
                            UInt64.fromBits(start), UInt64.fromBits(end),
                            SymbolAddressCoordinate.TEXT_RELATIVE)), null);
            ExtractionOutcome<CodeMemberRelationReport> outcome =
                    AndroidConsumerSmoke.analyzeCodeMemberRelations(image, query);
            assertTrue("R2-G7 fixed input analysis must be Completed",
                    outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
            report = ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
        }
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal());
        CodeMemberRelationResult relation = report.relations().get(0);
        assertEquals(CodeMemberRelationId.PRIO, relation.id());
        assertEquals(CodeRelationStatus.MATCH, relation.status());
        assertTrue(relation.usable());
        assertTrue("R2-G7 complete relation must have no diagnostics",
                relation.diagnostics().isEmpty());
        assertEquals(1, relation.candidates().size());
        CodeMemberRelationCandidate candidate = relation.candidates().get(0);
        assertEquals("prio", candidate.memberLabel());
        assertEquals(0x84L, candidate.byteOffset().toBits());
        assertEquals(CodeAccessShape.MEMBER_VALUE, candidate.accessShape());
        assertEquals(CodeSemanticConfidence.HIGH, candidate.semanticConfidence());
        assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification());
        assertTrue(candidate.numericProof().taskBaseProven());
        assertTrue(candidate.numericProof().displacementConsistent());
        assertTrue(candidate.numericProof().rangeComplete());
        assertTrue(candidate.numericProof().cfgComplete());
        CodeAccessObservation observation = candidate.observations().get(0);
        assertEquals("ENTRY_X0@f2830", observation.taskBaseOrigin());
        assertEquals("task_prio.return_sub_immediate", observation.accessRole());
        assertEquals(3, observation.encodedWordsLe().size());
        assertEquals(List.of(Aarch64Instruction.Mnemonic.LDR,
                        Aarch64Instruction.Mnemonic.SUB, Aarch64Instruction.Mnemonic.RET),
                observation.instructionChain().stream()
                        .map(Aarch64Instruction::mnemonic)
                        .collect(java.util.stream.Collectors.toList()));
        logCompleteRedactedRelationReport(report, "R2-G7-redacted-v1", "R2-G7");
        Log.i(R2G3_TAG, "revision=R2-G7 kind=facade inputSha=" + R2F1_IMAGE_SHA256
                + " request=PRIO/task_prio/f2830-f2840 terminal=" + report.terminal()
                + " status=" + relation.status() + " usable=" + relation.usable()
                + " candidateCount=1 byteOffset="
                + Long.toUnsignedString(candidate.byteOffset().toBits())
                + " taskBaseOrigin=" + observation.taskBaseOrigin()
                + " chain=LDR_W,SUB_W_IMMEDIATE,RET encodedCount=3");
    }

    @Test public void scansPidTgidTypedFormsOnOptInGkiImage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath(R2F1_INPUT);
        if (!input.isFile()) Log.i(R2G3_TAG, "revision=R2-G8a outcome=NOT_RUN input=missing");
        assumeTrue("R2-G8a opt-in input is missing", input.isFile());
        assertEquals("R2-G8a input identity mismatch", R2F1_IMAGE_SHA256, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G8a bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };

        long start = 0x263e1cL;
        long end = 0x263e40L;
        ArrayList<KernelRecord> records = new ArrayList<>();
        ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
                new CodeInput.Arm64Image(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), records::add);
        assertTrue("R2-G8a bounded scan must complete",
                outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        CodeScanSummary summary = ((ExtractionOutcome.Completed<CodeScanSummary>) outcome).report();
        assertEquals(Map.of(SourceState.READY, 1L), summary.analysis().sourceCounts());
        assertTrue(summary.rawCoverageComplete());
        assertEquals(9, summary.emittedWords());
        assertEquals(9, summary.recognizedWords() + summary.otherWords()
                + summary.undecodedWords());

        List<KernelRecord.CodeWord> words = records.stream()
                .filter(KernelRecord.CodeWord.class::isInstance)
                .map(KernelRecord.CodeWord.class::cast)
                .collect(java.util.stream.Collectors.toList());
        assertEquals(9, words.size());
        assertEquals(9, words.stream().map(word -> word.record().textRelativePc()).distinct().count());
        assertEquals(9, words.stream().map(word -> word.record().imageOffset()).distinct().count());
        List<KernelRecord.ProviderBegin> providerBegins = records.stream()
                .filter(KernelRecord.ProviderBegin.class::isInstance)
                .map(KernelRecord.ProviderBegin.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<KernelRecord.SourceBegin> sourceBegins = records.stream()
                .filter(KernelRecord.SourceBegin.class::isInstance)
                .map(KernelRecord.SourceBegin.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<KernelRecord.SourceEnd> sourceEnds = records.stream()
                .filter(KernelRecord.SourceEnd.class::isInstance)
                .map(KernelRecord.SourceEnd.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<KernelRecord.ProviderEnd> providerEnds = records.stream()
                .filter(KernelRecord.ProviderEnd.class::isInstance)
                .map(KernelRecord.ProviderEnd.class::cast)
                .collect(java.util.stream.Collectors.toList());
        assertEquals(1, providerBegins.size());
        assertEquals(1, sourceBegins.size());
        assertEquals(1, sourceEnds.size());
        assertEquals(1, providerEnds.size());
        assertEquals(providerBegins.get(0).providerOrdinal(), providerEnds.get(0).providerOrdinal());
        assertEquals(sourceBegins.get(0).source(), sourceEnds.get(0).source());
        assertEquals(SourceState.READY, sourceEnds.get(0).state());
        assertEquals(ProviderTerminalState.COMPLETED, providerEnds.get(0).terminal());

        Aarch64Instruction[] typed = new Aarch64Instruction[8];
        for (int index = 0; index < typed.length; index++) {
            CodeWordRecord record = words.get(index).record();
            assertEquals(start + index * 4L, record.textRelativePc().toBits());
            assertEquals(record.textRelativePc(), record.imageOffset());
            typed[index] = ((CodeWordRecord.Decode.Recognized) record.decode()).instruction();
            assertEquals(record.textRelativePc(), typed[index].pc());
            Log.i(R2G3_TAG, "revision=R2-G8a kind=typed-site pc=0x"
                    + Long.toUnsignedString(record.textRelativePc().toBits(), 16)
                    + " imageOffset=0x"
                    + Long.toUnsignedString(record.imageOffset().toBits(), 16)
                    + " mnemonic=" + typed[index].mnemonic()
                    + " operands=" + renderG8aSafeOperands(typed[index].operands()));
        }
        assertG8aRegisterAndSystem(typed[0], Aarch64Instruction.Mnemonic.MRS, 8,
                Aarch64Instruction.SystemRegisterName.SP_EL0);
        assertEquals(Aarch64Instruction.Mnemonic.CBZ, typed[1].mnemonic());
        assertExactRegister(typed[1].operands().get(0), 8, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertEquals(0x263e34L, ((Aarch64Instruction.PcTarget)
                typed[1].operands().get(1)).address().toBits());
        assertG8aLoad(typed[2], Aarch64Instruction.Mnemonic.LDR, 9,
                Aarch64Instruction.Width.W32, 8, 1564);
        assertG8aLoad(typed[3], Aarch64Instruction.Mnemonic.LDRSW, 8,
                Aarch64Instruction.Width.X64, 8, 1560);
        assertEquals(Aarch64Instruction.Mnemonic.ORR, typed[4].mnemonic());
        assertExactRegister(typed[4].operands().get(0), 0, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertExactRegister(typed[4].operands().get(1), 8, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        Aarch64Instruction.Register shifted = (Aarch64Instruction.Register)
                typed[4].operands().get(2);
        assertEquals(9, shifted.number());
        assertEquals(Aarch64Instruction.Width.X64, shifted.width());
        assertEquals(Aarch64Instruction.Role.GENERAL, shifted.role());
        assertEquals(new Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 32),
                shifted.shift());
        assertEquals(Aarch64Instruction.Extend.none(), shifted.extend());
        assertG8aReturn(typed[5]);
        assertEquals(Aarch64Instruction.Mnemonic.MOVN, typed[6].mnemonic());
        assertExactRegister(typed[6].operands().get(0), 0, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertEquals(new Aarch64Instruction.MoveWideImmediate(21, 0),
                typed[6].operands().get(1));
        assertG8aReturn(typed[7]);

        ExtractorBuildIdentity identity = summary.analysis().producer();
        Log.i(R2G3_TAG, "revision=R2-G8a inputSha=" + R2F1_IMAGE_SHA256
                + " request=scanCode/263e1c-263e40 terminal=Completed"
                + " version=" + identity.version() + " sourceState=READY"
                + " emittedWords=" + summary.emittedWords()
                + " recognized=" + summary.recognizedWords()
                + " other=" + summary.otherWords() + " undecoded=" + summary.undecodedWords()
                + " rawCoverageComplete=" + summary.rawCoverageComplete()
                + " typedSites=MRS,CBZ,LDR_W,LDRSW_X,ORR_X_LSL32,RET,MOVN_X,RET");
    }

    @Test public void scansCommPrefixTypedParityOnOptInGkiImage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath(R2F1_INPUT);
        if (!input.isFile()) Log.i(R2G3_TAG, "revision=R2-G9a outcome=NOT_RUN input=missing");
        assumeTrue("R2-G9a opt-in input is missing", input.isFile());
        assertEquals("R2-G9a input identity mismatch", R2F1_IMAGE_SHA256, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G9a bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };

        long start = 0x263e60L;
        long end = 0x263eacL;
        Map<Long, CodeWordRecord> words = new HashMap<>();
        ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
                new CodeInput.Arm64Image(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), record -> {
                    if (record instanceof KernelRecord.CodeWord word) {
                        assertTrue("R2-G9a duplicate PC", words.put(
                                word.record().textRelativePc().toBits(), word.record()) == null);
                    }
                });
        assertTrue("R2-G9a bounded scan must complete",
                outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        CodeScanSummary summary = ((ExtractionOutcome.Completed<CodeScanSummary>) outcome).report();
        assertEquals("R2-G9a library version", "0.1.0-SNAPSHOT",
                summary.analysis().producer().version());
        assertEquals(Map.of(SourceState.READY, 1L), summary.analysis().sourceCounts());
        assertEquals(19, summary.emittedWords());
        assertTrue(summary.rawCoverageComplete());
        assertEquals(19, summary.recognizedWords() + summary.otherWords()
                + summary.undecodedWords());
        assertEquals(19, words.size());

        Aarch64Instruction stp = g9aSite(words, 0x263e64L, Aarch64Instruction.Mnemonic.STP, 3);
        assertExactRegister(stp.operands().get(0), 29, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertExactRegister(stp.operands().get(1), 30, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        Aarch64Instruction.Memory stack = (Aarch64Instruction.Memory) stp.operands().get(2);
        assertExactRegister(stack.base(), 31, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.STACK_POINTER);
        assertTrue(stack.index().isEmpty());
        assertEquals(-16, stack.displacement());
        assertEquals(Aarch64Instruction.Addressing.PRE_INDEX, stack.addressing());
        assertTrue(stack.writeback());

        Aarch64Instruction mov = g9aSite(words, 0x263e68L, Aarch64Instruction.Mnemonic.MOV, 2);
        assertExactRegister(mov.operands().get(0), 29, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertExactRegister(mov.operands().get(1), 31, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.STACK_POINTER);

        Aarch64Instruction and = g9aSite(words, 0x263e78L, Aarch64Instruction.Mnemonic.AND, 3);
        assertExactRegister(and.operands().get(0), 2, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertExactRegister(and.operands().get(1), 1, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertEquals(0xffff_ffffL,
                ((Aarch64Instruction.Immediate) and.operands().get(2)).value());

        Aarch64Instruction bl = g9aSite(words, 0x263e80L, Aarch64Instruction.Mnemonic.BL, 1);
        assertEquals(0x702640L,
                ((Aarch64Instruction.PcTarget) bl.operands().get(0)).address().toBits());

        ExtractorBuildIdentity producer = summary.analysis().producer();
        Log.i(R2G3_TAG, "revision=R2-G9a kind=scan-summary inputSha=" + R2F1_IMAGE_SHA256
                + " outcome=Completed"
                + " rangeStart=0x" + Long.toUnsignedString(summary.range().start().toBits(), 16)
                + " rangeEnd=0x" + Long.toUnsignedString(summary.range().end().toBits(), 16)
                + " emittedWords=" + summary.emittedWords()
                + " recognized=" + summary.recognizedWords()
                + " other=" + summary.otherWords() + " undecoded=" + summary.undecodedWords()
                + " rawCoverageComplete=" + summary.rawCoverageComplete()
                + " emittedRecordCount=" + summary.analysis().emittedRecordCount()
                + " diagnosticsTruncated=" + summary.analysis().diagnosticsTruncated()
                + " sourceCounts=" + summary.analysis().sourceCounts());
        Log.i(R2G3_TAG, "revision=R2-G9a kind=producer"
                + " distribution=" + producer.distributionKind()
                + " coordinate=" + producer.rootCoordinate()
                + " version=" + producer.version()
                + " sourceCommit=" + producer.sourceCommit()
                + " sourceTreeState=" + producer.sourceTreeState());
        for (int index = 0; index < summary.analysis().providers().size(); index++) {
            ProviderSummary provider = summary.analysis().providers().get(index);
            Log.i(R2G3_TAG, "revision=R2-G9a kind=provider index=" + index
                    + " providerKind=" + provider.kind()
                    + " terminal=" + provider.terminal()
                    + " reason=" + provider.reason().value());
        }
    }

    private static Aarch64Instruction g9aSite(Map<Long, CodeWordRecord> words, long pc,
            Aarch64Instruction.Mnemonic mnemonic, int operandCount) {
        CodeWordRecord record = words.get(pc);
        assertNotNull("R2-G9a fixed site missing", record);
        assertEquals(UInt64.fromBits(pc), record.textRelativePc());
        assertEquals(UInt64.fromBits(pc), record.imageOffset());
        Aarch64Instruction instruction = ((CodeWordRecord.Decode.Recognized)
                record.decode()).instruction();
        assertEquals(UInt64.fromBits(pc), instruction.pc());
        assertEquals(mnemonic, instruction.mnemonic());
        assertEquals(operandCount, instruction.operands().size());
        Log.i(R2G3_TAG, "revision=R2-G9a kind=typed-site pc=0x"
                + Long.toUnsignedString(instruction.pc().toBits(), 16)
                + " imageOffset=0x" + Long.toUnsignedString(record.imageOffset().toBits(), 16)
                + " mnemonic=" + instruction.mnemonic()
                + " operands=" + renderG8aSafeOperands(instruction.operands()));
        return instruction;
    }

    @Test public void analyzesCommRelationOnOptInGkiImage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath(R2F1_INPUT);
        if (!input.isFile()) Log.i(R2G3_TAG, "revision=R2-G9c outcome=NOT_RUN input=missing");
        assumeTrue("R2-G9c opt-in input is missing", input.isFile());
        assertEquals("R2-G9c input identity mismatch", R2F1_IMAGE_SHA256, sha256(input));
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G9c bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset); file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.arm64Image(source));
        assertTrue("R2-G9c Image preparation must be ready",
                preparation instanceof PreparationOutcome.Ready);
        CodeMemberRelationReport report;
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.COMM), List.of(
                    new CodeSymbolBinding(CodeMemberRelationId.COMM, "TEXT_ANCHOR", "_text",
                            UInt64.fromBits(0xffffffc080000000L),
                            SymbolAddressCoordinate.KERNEL_VIRTUAL,
                            SymbolSource.CALLER_ASSERTION, true),
                    new CodeSymbolBinding(CodeMemberRelationId.COMM, "TARGET", "strscpy_pad",
                            UInt64.fromBits(0xffffffc080702640L),
                            SymbolAddressCoordinate.KERNEL_VIRTUAL,
                            SymbolSource.CALLER_ASSERTION, true)),
                    List.of(new CodeFunctionWindow(CodeMemberRelationId.COMM,
                            "bpf_get_current_comm", UInt64.fromBits(0x263e60L),
                            UInt64.fromBits(0x263eacL), SymbolAddressCoordinate.TEXT_RELATIVE)),
                    "fixed System.map and raw Image fingerprints are recorded together");
            ExtractionOutcome<CodeMemberRelationReport> outcome =
                    AndroidConsumerSmoke.analyzeCodeMemberRelations(image, query);
            assertTrue("R2-G9c relation analysis must complete",
                    outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
            report = ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
        }
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal());
        CodeMemberRelationResult relation = report.relations().get(0);
        assertEquals(CodeMemberRelationId.COMM, relation.id());
        assertEquals(CodeRelationStatus.MATCH, relation.status());
        assertTrue(relation.usable());
        assertTrue(relation.diagnostics().isEmpty());
        CodeMemberRelationCandidate candidate = relation.candidates().get(0);
        assertEquals(0x830L, candidate.byteOffset().toBits());
        assertEquals(CodeAccessShape.MEMBER_ADDRESS, candidate.accessShape());
        assertEquals(CodeNumericProof.ProofScope.TARGET_CALL_PREFIX,
                candidate.numericProof().scope());
        CodeAccessObservation observation = candidate.observations().get(0);
        assertEquals(CodeAccessObservation.Direction.ADDRESS, observation.direction());
        assertEquals(0, observation.accessWidthBytes());
        assertEquals(0x263e74L, observation.textRelativePc().toBits());
        assertEquals(observation.textRelativePc(), observation.imageOffset());
        assertEquals(List.of(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.MOV,
                Aarch64Instruction.Mnemonic.BL), observation.instructionChain().stream()
                .map(Aarch64Instruction::mnemonic).collect(java.util.stream.Collectors.toList()));
        assertEquals(List.of(0x263e6cL, 0x263e74L, 0x263e7cL, 0x263e80L),
                observation.instructionChain().stream().map(item -> item.pc().toBits())
                        .collect(java.util.stream.Collectors.toList()));
        assertTrue(candidate.symbolEvidence().stream().anyMatch(item ->
                item.role() == CodeRelationSymbolEvidence.Role.CALLER
                        && item.textRelativePc().toBits() == 0x263e60L));
        assertTrue(candidate.symbolEvidence().stream().anyMatch(item ->
                item.role() == CodeRelationSymbolEvidence.Role.TARGET
                        && item.textRelativePc().toBits() == 0x702640L
                        && item.source() == SymbolSource.CALLER_ASSERTION));
        assertTrue(candidate.symbolEvidence().stream().anyMatch(item ->
                item.role() == CodeRelationSymbolEvidence.Role.TEXT_ANCHOR
                        && item.textRelativePc().toBits() == 0L
                        && item.source() == SymbolSource.CALLER_ASSERTION));
        logCompleteRedactedRelationReport(report, "R2-G9c-redacted-v1", "R2-G9c");
        Log.i(R2G3_TAG, "revision=R2-G9c inputSha=" + R2F1_IMAGE_SHA256
                + " systemMapSha=4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10"
                + " request=COMM/bpf_get_current_comm/263e60-263eac target=702640"
                + " terminal=" + report.terminal() + " offset=0x830 usable=true"
                + " encodedWords=REDACTED");
    }

    @Test public void analyzesExistingRelationsOnOptInMondrianBoot() throws Exception {
        String bootSha = "9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713";
        String snapshotSha =
                "624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2";
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath("mondrian-boot_b.img");
        if (!input.isFile())
            Log.i(R2G3_TAG, "revision=R2-G10a outcome=NOT_RUN input=missing");
        assumeTrue("R2-G10a opt-in input is missing", input.isFile());
        assertEquals("R2-G10a boot input size mismatch", 201326592L, input.length());
        assertEquals("R2-G10a boot input identity mismatch", bootSha, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G10a bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset); file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
        Log.i(R2G3_TAG, "revision=R2-G10a kind=preparation "
                + preparationSummary(preparation) + " bootSha=" + bootSha
                + " snapshotSha=" + snapshotSha + " inputSize=" + input.length());
        assertTrue("R2-G10a Android boot preparation must be ready",
                preparation instanceof PreparationOutcome.Ready);

        CodeMemberRelationReport report;
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            List<Arm64Image> images = new ArrayList<>();
            for (KernelResource resource : owner.resources())
                if (resource instanceof Arm64Image image) images.add(image);
            assertEquals("R2-G10a must prepare exactly one Arm64Image", 1, images.size());
            Arm64Image image = images.get(0);
            ResourceOrigin origin = image.origin();
            assertTrue("R2-G10a resource must retain the prepared root", origin.root() == source);
            assertEquals(SourceKind.ANDROID_BOOT, origin.sourceKind());
            assertEquals(DetectedFormat.ANDROID_BOOT, origin.format());
            assertEquals(4096L, origin.sourceOffset().toBits());
            assertEquals(44443132L, origin.sourceLength().toBits());
            assertEquals(44443132L, image.size());
            assertEquals(42139648L, image.declaredImageSize().toBits());
            assertEquals("R2-G10a must have one boot conversion step", 1,
                    origin.steps().size());
            ArtifactConversionStep step = origin.steps().get(0);
            assertEquals(ArtifactConversionOperation.BOOT_KERNEL_SLICE, step.operation());
            assertEquals(4096L, step.inputOffset().toBits());
            assertEquals(44443132L, step.inputLength().toBits());
            assertEquals(DetectedFormat.ARM64_IMAGE, step.outputFormat());
            assertEquals(44443132L, step.outputByteCount().toBits());
            assertEquals("R2-G10a boot slice must have one exact root mapping", 1,
                    origin.mappings().size());
            assertTrue("R2-G10a boot slice mapping must be exact",
                    origin.mappings().get(0) instanceof CoordinateMapping.Exact);
            CoordinateMapping.Exact mapping =
                    (CoordinateMapping.Exact) origin.mappings().get(0);
            assertEquals(4096L, mapping.inputOffset().toBits());
            assertEquals(0L, mapping.outputOffset().toBits());
            assertEquals(44443132L, mapping.length().toBits());

            List<CodeFunctionWindow> windows = List.of(
                    new CodeFunctionWindow(CodeMemberRelationId.PRIO, "task_prio",
                            UInt64.fromBits(0x1b4d8cL), UInt64.fromBits(0x1b4da0L),
                            SymbolAddressCoordinate.TEXT_RELATIVE),
                    new CodeFunctionWindow(CodeMemberRelationId.PID,
                            "bpf_get_current_pid_tgid", UInt64.fromBits(0x37d16cL),
                            UInt64.fromBits(0x37d198L),
                            SymbolAddressCoordinate.TEXT_RELATIVE),
                    new CodeFunctionWindow(CodeMemberRelationId.TGID,
                            "bpf_get_current_pid_tgid", UInt64.fromBits(0x37d16cL),
                            UInt64.fromBits(0x37d198L),
                            SymbolAddressCoordinate.TEXT_RELATIVE),
                    new CodeFunctionWindow(CodeMemberRelationId.COMM, "bpf_get_current_comm",
                            UInt64.fromBits(0x37d214L), UInt64.fromBits(0x37d27cL),
                            SymbolAddressCoordinate.TEXT_RELATIVE));
            List<CodeSymbolBinding> bindings = List.of(
                    new CodeSymbolBinding(CodeMemberRelationId.COMM, "TARGET", "strscpy_pad",
                            UInt64.fromBits(0x9d7334L),
                            SymbolAddressCoordinate.TEXT_RELATIVE,
                            SymbolSource.CALLER_ASSERTION, true));
            String sameImageAssertion = "boot sha256 " + bootSha
                    + " and proc-kallsyms snapshot sha256 " + snapshotSha
                    + " are caller-asserted same-image inputs; snapshot runtime strscpy_pad "
                    + "0xffffffe08bfd7334 minus runtime _text 0xffffffe08b600000 "
                    + "normalizes to text-relative 0x9d7334";
            CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.PRIO, CodeMemberRelationId.PID,
                            CodeMemberRelationId.TGID, CodeMemberRelationId.COMM),
                    bindings, windows, sameImageAssertion);
            ExtractionOutcome<CodeMemberRelationReport> outcome =
                    AndroidConsumerSmoke.analyzeCodeMemberRelations(image, query);
            assertTrue("R2-G10a relation analysis must complete",
                    outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
            report = ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
            logCompleteRedactedRelationReport(report, "R2-G10a-redacted-v1", "R2-G10a");
        }

        assertEquals("R2-G10a must return exactly four relations", 4,
                report.relations().size());
        Map<CodeMemberRelationId, CodeMemberRelationResult> relations = new HashMap<>();
        for (CodeMemberRelationResult relation : report.relations())
            assertTrue("R2-G10a duplicate relation " + relation.id(),
                    relations.put(relation.id(), relation) == null);
        assertEquals(Set.of(CodeMemberRelationId.PRIO, CodeMemberRelationId.PID,
                CodeMemberRelationId.TGID, CodeMemberRelationId.COMM), relations.keySet());
        assertG10aUsableMatch(relations.get(CodeMemberRelationId.PRIO), 0x84L);
        assertG10aUsableMatch(relations.get(CodeMemberRelationId.PID), 0x5c8L);
        assertG10aUsableMatch(relations.get(CodeMemberRelationId.TGID), 0x5ccL);

        CodeMemberRelationResult comm = relations.get(CodeMemberRelationId.COMM);
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, comm.status());
        assertFalse("R2-G10a COMM must remain unusable", comm.usable());
        assertFalse("R2-G10a COMM must retain a named diagnostic",
                comm.diagnostics().isEmpty());
        for (CodeRelationDiagnostic diagnostic : comm.diagnostics()) {
            assertFalse("R2-G10a COMM diagnostic code must be named",
                    diagnostic.code().value().isEmpty());
            assertFalse("R2-G10a COMM must not retain the invalid caller binding diagnostic",
                    diagnostic.code().value().equals(
                            "code_member_relation.comm_binding_invalid"));
        }
    }

    @Test public void analyzesDirectStrncpyCommOnOptInMondrianBoot() throws Exception {
        String bootSha = "9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713";
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath("mondrian-boot_b.img");
        if (!input.isFile())
            Log.i(R2G3_TAG, "revision=R2-G11c outcome=NOT_RUN input=missing");
        assumeTrue("R2-G11c opt-in input is missing", input.isFile());
        assertEquals("R2-G11c boot input identity mismatch", bootSha, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G11c bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
        Log.i(R2G3_TAG, "revision=R2-G11c kind=preparation "
                + preparationSummary(preparation) + " bootSha=" + bootSha);
        assertTrue("R2-G11c Android boot preparation must be ready",
                preparation instanceof PreparationOutcome.Ready);
        CodeMemberRelationReport report = null;
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            List<Arm64Image> images = new ArrayList<>();
            for (KernelResource resource : owner.resources())
                if (resource instanceof Arm64Image image) images.add(image);
            assertEquals("R2-G11c must prepare exactly one Arm64Image", 1, images.size());
            Arm64Image image = images.get(0);
            CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.COMM), List.of(new CodeSymbolBinding(
                    CodeMemberRelationId.COMM, "TARGET", "strncpy",
                    UInt64.fromBits(0x9d7678L), SymbolAddressCoordinate.TEXT_RELATIVE,
                    SymbolSource.CALLER_ASSERTION, true)),
                    List.of(new CodeFunctionWindow(CodeMemberRelationId.COMM,
                            "bpf_get_current_comm", UInt64.fromBits(0x37d214L),
                            UInt64.fromBits(0x37d27cL),
                            SymbolAddressCoordinate.TEXT_RELATIVE)),
                    "fixed boot sha256 " + bootSha
                            + " and text-relative strncpy coordinate are caller asserted same Image");
            ExtractionOutcome<CodeMemberRelationReport> outcome =
                    AndroidConsumerSmoke.analyzeCodeMemberRelations(image, query);
            if (outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport> completed) {
                report = completed.report();
                logCompleteRedactedRelationReport(report, "R2-G11c-redacted-v1", "R2-G11c");
                Log.i(R2G3_TAG, "revision=R2-G11c kind=outcome state=COMPLETED"
                        + " reportComplete=true terminal=" + report.terminal());
            } else {
                logG11cNonCompletedOutcome(outcome);
            }
            assertTrue("R2-G11c relation analysis must complete",
                    outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
        }

        assertNotNull("R2-G11c completed report missing", report);
        CodeMemberRelationResult relation = report.relations().stream()
                .filter(item -> item.id() == CodeMemberRelationId.COMM)
                .findFirst().orElseThrow();
        assertEquals(CodeRelationStatus.MATCH, relation.status());
        assertTrue("R2-G11c COMM must be usable", relation.usable());
        assertEquals(1, relation.candidates().size());
        CodeMemberRelationCandidate candidate = relation.candidates().get(0);
        assertEquals(0x790L, candidate.byteOffset().toBits());
        assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification());
        assertTrue(candidate.numericProof().taskBaseProven());
        assertTrue(candidate.numericProof().displacementConsistent());
        assertTrue(candidate.numericProof().rangeComplete());
        assertTrue(candidate.numericProof().cfgComplete());
        CodeAccessObservation access = candidate.observations().get(0);
        assertEquals(List.of(Aarch64Instruction.Mnemonic.MRS,
                Aarch64Instruction.Mnemonic.ADD, Aarch64Instruction.Mnemonic.BL),
                access.instructionChain().stream().map(Aarch64Instruction::mnemonic)
                        .collect(java.util.stream.Collectors.toList()));
        assertEquals("bpf_get_current_comm.strncpy.x1_address", access.accessRole());
        assertTrue(candidate.numericProof().corroboratingSites().contains(
                "bpf_get_current_comm.call_strncpy"));
        assertFalse(candidate.numericProof().corroboratingSites().contains(
                "bpf_get_current_comm.mov_x1"));
        assertTrue(candidate.symbolEvidence().stream().anyMatch(item ->
                item.role() == CodeRelationSymbolEvidence.Role.TARGET
                        && item.symbolName().equals("strncpy")
                        && item.textRelativePc().toBits() == 0x9d7678L
                        && item.source() == SymbolSource.CALLER_ASSERTION));
        Log.i(R2G3_TAG, "revision=R2-G11c inputSha=" + bootSha
                + " request=COMM/bpf_get_current_comm/37d214-37d27c target=strncpy@9d7678"
                + " status=" + relation.status() + " usable=" + relation.usable()
                + " offset=0x790 chain=MRS,ADD,BL encodedWords=REDACTED");
    }

    @Test public void scansCommTypedCensusOnOptInMondrianBoot() throws Exception {
        String bootSha = "9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713";
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath("mondrian-boot_b.img");
        if (!input.isFile())
            Log.i(R2G3_TAG, "revision=R2-G11a outcome=NOT_RUN input=missing");
        assumeTrue("R2-G11a opt-in input is missing", input.isFile());
        assertEquals("R2-G11a boot input size mismatch", 201326592L, input.length());
        assertEquals("R2-G11a boot input identity mismatch", bootSha, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G11a bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };

        long start = 0x37d214L;
        long end = 0x37d27cL;
        ArrayList<KernelRecord> records = new ArrayList<>();
        ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
                new CodeInput.AndroidBoot(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), records::add);

        List<KernelRecord.SourceBegin> sourceBegins = records.stream()
                .filter(KernelRecord.SourceBegin.class::isInstance)
                .map(KernelRecord.SourceBegin.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<KernelRecord.SourceEnd> sourceEnds = records.stream()
                .filter(KernelRecord.SourceEnd.class::isInstance)
                .map(KernelRecord.SourceEnd.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<CodeWordRecord> words = records.stream()
                .filter(KernelRecord.CodeWord.class::isInstance)
                .map(KernelRecord.CodeWord.class::cast)
                .map(KernelRecord.CodeWord::record)
                .collect(java.util.stream.Collectors.toList());
        CodeScanSummary summary = outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>
                ? ((ExtractionOutcome.Completed<CodeScanSummary>) outcome).report() : null;

        logG11aOutcome(outcome);
        for (int index = 0; index < sourceBegins.size(); index++) {
            KernelRecord.SourceBegin begin = sourceBegins.get(index);
            Log.i(R2G3_TAG, "revision=R2-G11a kind=source_begin index=" + index
                    + " source=" + begin.source() + " sourceKind=" + begin.kind());
        }
        for (int index = 0; index < sourceEnds.size(); index++)
            logG11aSourceEnd(index, sourceEnds.get(index));
        if (summary != null) {
            Log.i(R2G3_TAG, "revision=R2-G11a kind=summary emitted="
                    + summary.emittedWords() + " recognized=" + summary.recognizedWords()
                    + " other=" + summary.otherWords() + " undecoded="
                    + summary.undecodedWords() + " rawCoverageComplete="
                    + summary.rawCoverageComplete());
        } else {
            Log.i(R2G3_TAG, "revision=R2-G11a kind=summary state=UNAVAILABLE");
        }
        for (int index = 0; index < words.size(); index++)
            logG11aCodeWord(index, words.get(index));
        long recognized = words.stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Recognized).count();
        long other = words.stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Other).count();
        long undecoded = words.stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Undecoded).count();
        Log.i(R2G3_TAG, "revision=R2-G11a kind=method_complete recordCount="
                + records.size() + " sourceBeginCount=" + sourceBegins.size()
                + " sourceEndCount=" + sourceEnds.size() + " wordCount=" + words.size()
                + " recognized=" + recognized + " other=" + other
                + " undecoded=" + undecoded);

        assertTrue("R2-G11a bounded scan must complete",
                outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        assertEquals("R2-G11a must emit one source begin", 1, sourceBegins.size());
        assertEquals(SourceKind.ANDROID_BOOT, sourceBegins.get(0).kind());
        assertEquals("R2-G11a must emit one source end", 1, sourceEnds.size());
        KernelRecord.SourceEnd sourceEnd = sourceEnds.get(0);
        assertEquals(sourceBegins.get(0).source(), sourceEnd.source());
        assertEquals(DetectedFormat.ANDROID_BOOT, sourceEnd.format());
        assertEquals(SourceState.READY, sourceEnd.state());
        assertEquals("R2-G11a must have one boot conversion step", 1,
                sourceEnd.conversionSteps().size());
        ArtifactConversionStep step = sourceEnd.conversionSteps().get(0);
        assertEquals(ArtifactConversionOperation.BOOT_KERNEL_SLICE, step.operation());
        assertEquals(4096L, step.inputOffset().toBits());
        assertEquals(44443132L, step.inputLength().toBits());
        assertEquals(44443132L, step.outputByteCount().toBits());
        assertEquals(26, words.size());
        assertEquals(26, new LinkedHashSet<>(words.stream()
                .map(CodeWordRecord::textRelativePc)
                .collect(java.util.stream.Collectors.toList())).size());
        for (int index = 0; index < words.size(); index++) {
            CodeWordRecord word = words.get(index);
            assertEquals(start + index * 4L, word.textRelativePc().toBits());
            assertEquals(word.textRelativePc(), word.imageOffset());
        }
        assertNotNull(summary);
        assertEquals(26, summary.emittedWords());
        assertTrue(summary.rawCoverageComplete());
        assertEquals(26, summary.recognizedWords()
                + summary.otherWords() + summary.undecodedWords());
        assertEquals(recognized, summary.recognizedWords());
        assertEquals(other, summary.otherWords());
        assertEquals(undecoded, summary.undecodedWords());
    }

    @Test public void diagnosesCredOnOptInMondrianBoot() throws Exception {
        String bootSha = "9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713";
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath("mondrian-boot_b.img");
        if (!input.isFile())
            Log.i(R2G3_TAG, "revision=R2-G12a outcome=NOT_RUN input=missing");
        assumeTrue("R2-G12a opt-in input is missing", input.isFile());
        assertEquals("R2-G12a boot input size mismatch", 201326592L, input.length());
        assertEquals("R2-G12a boot input identity mismatch", bootSha, sha256(input));

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G12a bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };

        G12aScanWindow[] scans = {
                scanG12aWindow(source, "prepare_creds", 0x1963a0L, 0x196794L, 253,
                        new long[] { 0x1963d0L, 0x1963d4L, 0x1963e0L, 0x1963e4L }),
                scanG12aWindow(source, "get_task_cred", 0x1969b4L, 0x196ab0L, 63,
                        new long[] { 0x1969dcL, 0x1969e0L, 0x196a7cL, 0x196a90L }),
                scanG12aWindow(source, "commit_creds", 0x196b88L, 0x197058L, 308,
                        new long[] { 0x196ba8L, 0x196bacL, 0x196bb0L })
        };
        for (G12aScanWindow scan : scans) assertG12aScanWindow(scan);

        PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
        Log.i(R2G3_TAG, "revision=R2-G12a kind=preparation "
                + preparationSummary(preparation) + " bootSha=" + bootSha
                + " inputSize=" + input.length());
        assertTrue("R2-G12a Android boot preparation must be ready",
                preparation instanceof PreparationOutcome.Ready);

        CodeMemberRelationReport report = null;
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            List<Arm64Image> images = new ArrayList<>();
            for (KernelResource resource : owner.resources())
                if (resource instanceof Arm64Image image) images.add(image);
            Log.i(R2G3_TAG, "revision=R2-G12a kind=prepared_resources arm64ImageCount="
                    + images.size());
            assertEquals("R2-G12a must prepare exactly one Arm64Image", 1, images.size());
            CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.CRED), List.of(), List.of(
                    new CodeFunctionWindow(CodeMemberRelationId.CRED, "prepare_creds",
                            UInt64.fromBits(0x1963a0L), UInt64.fromBits(0x196794L),
                            SymbolAddressCoordinate.TEXT_RELATIVE),
                    new CodeFunctionWindow(CodeMemberRelationId.CRED, "commit_creds",
                            UInt64.fromBits(0x196b88L), UInt64.fromBits(0x197058L),
                            SymbolAddressCoordinate.TEXT_RELATIVE)), null);
            ExtractionOutcome<CodeMemberRelationReport> outcome =
                    AndroidConsumerSmoke.analyzeCodeMemberRelations(images.get(0), query);
            if (outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport> completed) {
                report = completed.report();
                logCompleteRedactedRelationReport(report, "R2-G12a-redacted-v1", "R2-G12a");
                logG12aFrontiers(report);
                Log.i(R2G3_TAG, "revision=R2-G12a kind=relation_outcome state=COMPLETED"
                        + " reportComplete=true terminal=" + report.terminal());
            } else {
                logG12aRelationOutcome(outcome);
            }
            assertTrue("R2-G12a relation analysis must complete",
                    outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
        }

        assertNotNull("R2-G12a completed report missing", report);
        assertEquals("R2-G12a must return exactly one relation", 1, report.relations().size());
        assertEquals(CodeMemberRelationId.CRED, report.relations().get(0).id());
    }

    @Test public void decodesLdarOnOptInMondrianBoot() throws Exception {
        String bootSha = "9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713";
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath("mondrian-boot_b.img");
        if (!input.isFile())
            Log.i(R2G3_TAG, "revision=R2-G12b outcome=NOT_RUN input=missing");
        assumeTrue("R2-G12b opt-in input is missing", input.isFile());
        assertEquals("R2-G12b boot input size mismatch", 201326592L, input.length());
        assertEquals("R2-G12b boot input identity mismatch", bootSha, sha256(input));
        Log.i(R2G3_TAG, "revision=R2-G12b kind=input_identity bootSha=" + bootSha
                + " inputSize=" + input.length());

        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G12b bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset);
                file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };

        long start = 0x1969b4L;
        long end = 0x196ab0L;
        long targetPc = start + 0x2cL;
        ArrayList<KernelRecord> records = new ArrayList<>();
        ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
                new CodeInput.AndroidBoot(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), records::add);
        List<KernelRecord.SourceBegin> sourceBegins = records.stream()
                .filter(KernelRecord.SourceBegin.class::isInstance)
                .map(KernelRecord.SourceBegin.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<KernelRecord.SourceEnd> sourceEnds = records.stream()
                .filter(KernelRecord.SourceEnd.class::isInstance)
                .map(KernelRecord.SourceEnd.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<CodeWordRecord> words = records.stream()
                .filter(KernelRecord.CodeWord.class::isInstance)
                .map(KernelRecord.CodeWord.class::cast)
                .map(KernelRecord.CodeWord::record)
                .collect(java.util.stream.Collectors.toList());
        List<CodeWordRecord> targetWords = words.stream()
                .filter(word -> word.textRelativePc().toBits() == targetPc)
                .collect(java.util.stream.Collectors.toList());
        CodeScanSummary summary = outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>
                ? ((ExtractionOutcome.Completed<CodeScanSummary>) outcome).report() : null;

        logG12bOutcome(outcome);
        for (int index = 0; index < sourceBegins.size(); index++) {
            KernelRecord.SourceBegin begin = sourceBegins.get(index);
            Log.i(R2G3_TAG, "revision=R2-G12b kind=source_begin index=" + index
                    + " source=" + begin.source() + " sourceKind=" + begin.kind());
        }
        for (int index = 0; index < sourceEnds.size(); index++) {
            KernelRecord.SourceEnd sourceEnd = sourceEnds.get(index);
            Log.i(R2G3_TAG, "revision=R2-G12b kind=source_end index=" + index
                    + " source=" + sourceEnd.source() + " format=" + sourceEnd.format()
                    + " state=" + sourceEnd.state() + " reason="
                    + g12bSourceReason(sourceEnd.reason().value()) + " conversionCount="
                    + sourceEnd.conversionSteps().size());
            for (int stepIndex = 0; stepIndex < sourceEnd.conversionSteps().size(); stepIndex++) {
                ArtifactConversionStep step = sourceEnd.conversionSteps().get(stepIndex);
                Log.i(R2G3_TAG, "revision=R2-G12b kind=conversion sourceEndIndex=" + index
                        + " stepIndex=" + stepIndex + " operation=" + step.operation()
                        + " inputOffset=" + Long.toUnsignedString(step.inputOffset().toBits())
                        + " inputLength=" + Long.toUnsignedString(step.inputLength().toBits())
                        + " outputFormat=" + step.outputFormat() + " outputByteCount="
                        + Long.toUnsignedString(step.outputByteCount().toBits()));
            }
        }
        if (summary == null) {
            Log.i(R2G3_TAG, "revision=R2-G12b kind=summary state=UNAVAILABLE");
        } else {
            Log.i(R2G3_TAG, "revision=R2-G12b kind=summary emitted="
                    + summary.emittedWords() + " recognized=" + summary.recognizedWords()
                    + " other=" + summary.otherWords() + " undecoded="
                    + summary.undecodedWords() + " rawCoverageComplete="
                    + summary.rawCoverageComplete());
        }
        if (targetWords.isEmpty()) {
            Log.i(R2G3_TAG, "revision=R2-G12b kind=typed_site relativePc=0x2c state=MISSING");
        } else {
            for (CodeWordRecord word : targetWords) {
                String category;
                String mnemonic = "NA";
                String operands = "NA";
                if (word.decode() instanceof CodeWordRecord.Decode.Recognized recognized) {
                    category = "RECOGNIZED";
                    mnemonic = recognized.instruction().mnemonic().name();
                    operands = renderG8aSafeOperands(recognized.instruction().operands());
                } else if (word.decode() instanceof CodeWordRecord.Decode.Other) {
                    category = "OTHER";
                } else {
                    category = "UNDECODED";
                }
                Log.i(R2G3_TAG, "revision=R2-G12b kind=typed_site relativePc=0x2c"
                        + " imageOffset=0x"
                        + Long.toUnsignedString(word.imageOffset().toBits(), 16)
                        + " decode=" + category + " mnemonic=" + mnemonic
                        + " operands=" + operands);
            }
        }
        Log.i(R2G3_TAG, "revision=R2-G12b kind=method_complete reportComplete="
                + (summary != null) + " recordCount=" + records.size()
                + " sourceBeginCount=" + sourceBegins.size() + " sourceEndCount="
                + sourceEnds.size() + " wordCount=" + words.size()
                + " targetCount=" + targetWords.size());

        assertTrue("R2-G12b bounded scan must complete",
                outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        assertEquals(1, sourceBegins.size());
        assertEquals(SourceKind.ANDROID_BOOT, sourceBegins.get(0).kind());
        assertEquals(1, sourceEnds.size());
        KernelRecord.SourceEnd sourceEnd = sourceEnds.get(0);
        assertEquals(sourceBegins.get(0).source(), sourceEnd.source());
        assertEquals(DetectedFormat.ANDROID_BOOT, sourceEnd.format());
        assertEquals(SourceState.READY, sourceEnd.state());
        assertEquals(1, sourceEnd.conversionSteps().size());
        ArtifactConversionStep step = sourceEnd.conversionSteps().get(0);
        assertEquals(ArtifactConversionOperation.BOOT_KERNEL_SLICE, step.operation());
        assertEquals(4096L, step.inputOffset().toBits());
        assertEquals(44443132L, step.inputLength().toBits());
        assertEquals(DetectedFormat.ARM64_IMAGE, step.outputFormat());
        assertEquals(44443132L, step.outputByteCount().toBits());
        assertEquals(63, words.size());
        assertEquals(63, new LinkedHashSet<>(words.stream().map(CodeWordRecord::textRelativePc)
                .collect(java.util.stream.Collectors.toList())).size());
        for (int index = 0; index < words.size(); index++) {
            assertEquals(start + index * 4L, words.get(index).textRelativePc().toBits());
            assertEquals(words.get(index).textRelativePc(), words.get(index).imageOffset());
        }
        assertNotNull(summary);
        assertEquals(start, summary.range().start().toBits());
        assertEquals(end, summary.range().end().toBits());
        assertEquals(63, summary.emittedWords());
        assertEquals(63, summary.recognizedWords()
                + summary.otherWords() + summary.undecodedWords());
        assertEquals(words.stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Recognized).count(),
                summary.recognizedWords());
        assertEquals(words.stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Other).count(),
                summary.otherWords());
        assertEquals(words.stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Undecoded).count(),
                summary.undecodedWords());
        assertTrue(summary.rawCoverageComplete());
        assertEquals(1, targetWords.size());
        CodeWordRecord target = targetWords.get(0);
        assertEquals(targetPc, target.textRelativePc().toBits());
        assertEquals(target.textRelativePc(), target.imageOffset());
        assertTrue("R2-G12b target must be publicly typed",
                target.decode() instanceof CodeWordRecord.Decode.Recognized);
        Aarch64Instruction ldar = ((CodeWordRecord.Decode.Recognized) target.decode()).instruction();
        assertEquals(target.textRelativePc(), ldar.pc());
        assertEquals(Aarch64Instruction.Mnemonic.LDAR, ldar.mnemonic());
        assertEquals(2, ldar.operands().size());
        assertExactRegister(ldar.operands().get(0), 19, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertExactMemory(ldar.operands().get(1), 10, 0);
    }

    private static void logG12bOutcome(ExtractionOutcome<CodeScanSummary> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<?>) {
            Log.i(R2G3_TAG, "revision=R2-G12b kind=outcome state=COMPLETED");
        } else if (outcome instanceof ExtractionOutcome.Rejected<?> rejected) {
            Log.i(R2G3_TAG, "revision=R2-G12b kind=outcome state=REJECTED stage="
                    + rejected.stage() + " code="
                    + g12bFailureCode(rejected.failure().code().value())
                    + " reason=" + g12bFailureDetail(
                    rejected.failure().detailCode().value()));
        } else if (outcome instanceof ExtractionOutcome.Failed<?> failed) {
            Log.i(R2G3_TAG, "revision=R2-G12b kind=outcome state=FAILED stage="
                    + failed.stage() + " code="
                    + g12bFailureCode(failed.failure().code().value())
                    + " reason=" + g12bFailureDetail(
                    failed.failure().detailCode().value()));
        } else if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled) {
            Log.i(R2G3_TAG, "revision=R2-G12b kind=outcome state=CANCELLED reason="
                    + cancelled.reason());
        }
    }

    private static String g12bSourceReason(String value) {
        return switch (value) {
            case "provider.completed", "input.open_failed", "input.read_failed",
                    "input.denied", "input.empty", "code.not_android_boot",
                    "code.boot_corrupt", "code.boot_version", "code.not_raw_image",
                    "code.image_size", "code.image_flags", "code.big_endian" -> value;
            default -> "UNCLASSIFIED";
        };
    }

    private static String g12bFailureCode(String value) {
        return switch (value) {
            case "request.invalid", "input.invalid", "scan.failed" -> value;
            default -> "UNCLASSIFIED";
        };
    }

    private static String g12bFailureDetail(String value) {
        return switch (value) {
            case "code.null", "code.mapping_out_of_range", "code.decoder_contract",
                    "code.native_unavailable", "code.version_mismatch", "code.open_failed",
                    "code.option_failed", "code.allocation_failed", "code.invalid_pc",
                    "code.address_overflow", "code.decode_failed", "code.thread_violation",
                    "code.closed", "code.cleanup_failed", "code.decoder_cleanup_failed",
                    "resource.cleanup_failed", "scan.sink_failed", "input.source_contract",
                    "resource.scratch_failed", "code.scan_exception" -> value;
            default -> "UNCLASSIFIED";
        };
    }

    private static G12aScanWindow scanG12aWindow(ArtifactSource source, String role, long start,
            long end, int expectedWords, long[] sites) {
        ArrayList<KernelRecord> records = new ArrayList<>();
        ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
                new CodeInput.AndroidBoot(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), records::add);
        List<KernelRecord.SourceBegin> sourceBegins = records.stream()
                .filter(KernelRecord.SourceBegin.class::isInstance)
                .map(KernelRecord.SourceBegin.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<KernelRecord.SourceEnd> sourceEnds = records.stream()
                .filter(KernelRecord.SourceEnd.class::isInstance)
                .map(KernelRecord.SourceEnd.class::cast)
                .collect(java.util.stream.Collectors.toList());
        List<CodeWordRecord> words = records.stream()
                .filter(KernelRecord.CodeWord.class::isInstance)
                .map(KernelRecord.CodeWord.class::cast)
                .map(KernelRecord.CodeWord::record)
                .collect(java.util.stream.Collectors.toList());
        CodeScanSummary summary = outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>
                ? ((ExtractionOutcome.Completed<CodeScanSummary>) outcome).report() : null;

        logG12aScanOutcome(role, outcome);
        for (int index = 0; index < sourceBegins.size(); index++) {
            KernelRecord.SourceBegin begin = sourceBegins.get(index);
            Log.i(R2G3_TAG, "revision=R2-G12a kind=source_begin role=" + role
                    + " index=" + index + " source=" + begin.source()
                    + " sourceKind=" + begin.kind());
        }
        for (int index = 0; index < sourceEnds.size(); index++)
            logG12aSourceEnd(role, index, sourceEnds.get(index));
        if (summary == null) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=scan_summary role=" + role
                    + " state=UNAVAILABLE");
        } else {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=scan_summary role=" + role
                    + " emitted=" + summary.emittedWords()
                    + " recognized=" + summary.recognizedWords()
                    + " other=" + summary.otherWords()
                    + " undecoded=" + summary.undecodedWords()
                    + " rawCoverageComplete=" + summary.rawCoverageComplete());
        }
        for (long site : sites) {
            List<CodeWordRecord> matches = words.stream()
                    .filter(word -> word.textRelativePc().toBits() == site)
                    .collect(java.util.stream.Collectors.toList());
            if (matches.isEmpty()) {
                Log.i(R2G3_TAG, "revision=R2-G12a kind=typed_site role="
                        + g12aTypedRole(role)
                        + " relativePc=" + g12aTypedRelativePc(role, site)
                        + " state=MISSING");
            } else {
                for (CodeWordRecord match : matches) logG12aTypedSite(role, match);
            }
        }
        Log.i(R2G3_TAG, "revision=R2-G12a kind=scan_log_complete role=" + role
                + " recordCount=" + records.size() + " sourceBeginCount="
                + sourceBegins.size() + " sourceEndCount=" + sourceEnds.size()
                + " wordCount=" + words.size());
        return new G12aScanWindow(role, start, end, expectedWords, sites.clone(), outcome,
                sourceBegins, sourceEnds, words, summary);
    }

    private static void assertG12aScanWindow(G12aScanWindow scan) {
        assertTrue("R2-G12a " + scan.role() + " scan must complete",
                scan.outcome() instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        assertEquals("R2-G12a " + scan.role() + " source begin count", 1,
                scan.sourceBegins().size());
        assertEquals(SourceKind.ANDROID_BOOT, scan.sourceBegins().get(0).kind());
        assertEquals("R2-G12a " + scan.role() + " source end count", 1,
                scan.sourceEnds().size());
        KernelRecord.SourceEnd sourceEnd = scan.sourceEnds().get(0);
        assertEquals(scan.sourceBegins().get(0).source(), sourceEnd.source());
        assertEquals(DetectedFormat.ANDROID_BOOT, sourceEnd.format());
        assertEquals(SourceState.READY, sourceEnd.state());
        assertEquals("R2-G12a " + scan.role() + " boot conversion count", 1,
                sourceEnd.conversionSteps().size());
        ArtifactConversionStep step = sourceEnd.conversionSteps().get(0);
        assertEquals(ArtifactConversionOperation.BOOT_KERNEL_SLICE, step.operation());
        assertEquals(4096L, step.inputOffset().toBits());
        assertEquals(44443132L, step.inputLength().toBits());
        assertEquals(DetectedFormat.ARM64_IMAGE, step.outputFormat());
        assertEquals(44443132L, step.outputByteCount().toBits());
        assertEquals(scan.expectedWords(), scan.words().size());
        assertEquals(scan.expectedWords(), new LinkedHashSet<>(scan.words().stream()
                .map(CodeWordRecord::textRelativePc)
                .collect(java.util.stream.Collectors.toList())).size());
        for (int index = 0; index < scan.words().size(); index++) {
            CodeWordRecord word = scan.words().get(index);
            assertEquals(scan.start() + index * 4L, word.textRelativePc().toBits());
            assertEquals(word.textRelativePc(), word.imageOffset());
        }
        for (long site : scan.sites()) assertEquals("R2-G12a " + scan.role()
                + " fixed site must occur exactly once", 1, scan.words().stream()
                .filter(word -> word.textRelativePc().toBits() == site).count());
        assertNotNull(scan.summary());
        assertEquals(scan.start(), scan.summary().range().start().toBits());
        assertEquals(scan.end(), scan.summary().range().end().toBits());
        assertEquals(scan.expectedWords(), scan.summary().emittedWords());
        assertTrue(scan.summary().rawCoverageComplete());
        assertEquals(scan.expectedWords(), scan.summary().recognizedWords()
                + scan.summary().otherWords() + scan.summary().undecodedWords());
        assertEquals(scan.words().stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Recognized).count(),
                scan.summary().recognizedWords());
        assertEquals(scan.words().stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Other).count(),
                scan.summary().otherWords());
        assertEquals(scan.words().stream().filter(word ->
                word.decode() instanceof CodeWordRecord.Decode.Undecoded).count(),
                scan.summary().undecodedWords());
    }

    private static void logG12aScanOutcome(String role,
            ExtractionOutcome<CodeScanSummary> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<?>) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=scan_outcome role=" + role
                    + " state=COMPLETED");
        } else if (outcome instanceof ExtractionOutcome.Rejected<?> rejected) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=scan_outcome role=" + role
                    + " state=REJECTED stage=" + rejected.stage() + " code="
                    + rejected.failure().code().value() + " reason="
                    + rejected.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Failed<?> failed) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=scan_outcome role=" + role
                    + " state=FAILED stage=" + failed.stage() + " code="
                    + failed.failure().code().value() + " reason="
                    + failed.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=scan_outcome role=" + role
                    + " state=CANCELLED reason=" + cancelled.reason());
        }
    }

    private static void logG12aSourceEnd(String role, int index,
            KernelRecord.SourceEnd sourceEnd) {
        Log.i(R2G3_TAG, "revision=R2-G12a kind=source_end role=" + role
                + " index=" + index + " source=" + sourceEnd.source()
                + " format=" + sourceEnd.format() + " state=" + sourceEnd.state()
                + " sourceByteCount=" + (sourceEnd.sourceByteCount() == null ? "UNAVAILABLE"
                : Long.toUnsignedString(sourceEnd.sourceByteCount().toBits()))
                + " reason=" + sourceEnd.reason().value()
                + " conversionCount=" + sourceEnd.conversionSteps().size());
        for (int stepIndex = 0; stepIndex < sourceEnd.conversionSteps().size(); stepIndex++) {
            ArtifactConversionStep step = sourceEnd.conversionSteps().get(stepIndex);
            Log.i(R2G3_TAG, "revision=R2-G12a kind=conversion role=" + role
                    + " sourceEndIndex=" + index + " stepIndex=" + stepIndex
                    + " operation=" + step.operation() + " inputOffset="
                    + Long.toUnsignedString(step.inputOffset().toBits()) + " inputLength="
                    + Long.toUnsignedString(step.inputLength().toBits()) + " outputFormat="
                    + step.outputFormat() + " outputByteCount="
                    + Long.toUnsignedString(step.outputByteCount().toBits()));
        }
    }

    private static void logG12aTypedSite(String role, CodeWordRecord word) {
        String category;
        String mnemonic = "NA";
        String operands = "NA";
        if (word.decode() instanceof CodeWordRecord.Decode.Recognized recognized) {
            category = "RECOGNIZED";
            mnemonic = recognized.instruction().mnemonic().name();
            operands = renderG8aSafeOperands(recognized.instruction().operands());
        } else if (word.decode() instanceof CodeWordRecord.Decode.Other) {
            category = "OTHER";
        } else {
            category = "UNDECODED";
        }
        Log.i(R2G3_TAG, "revision=R2-G12a kind=typed_site role=" + g12aTypedRole(role)
                + " relativePc=" + g12aTypedRelativePc(role,
                word.textRelativePc().toBits())
                + " imageOffset=0x" + Long.toUnsignedString(word.imageOffset().toBits(), 16)
                + " decode=" + category + " mnemonic=" + mnemonic
                + " operands=" + operands);
    }

    private static void logG12aRelationOutcome(
            ExtractionOutcome<CodeMemberRelationReport> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=relation_outcome state=REJECTED stage="
                    + rejected.stage() + " code=" + rejected.failure().code().value()
                    + " reason=" + rejected.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Failed<?> failed) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=relation_outcome state=FAILED stage="
                    + failed.stage() + " code=" + failed.failure().code().value()
                    + " reason=" + failed.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled) {
            Log.i(R2G3_TAG, "revision=R2-G12a kind=relation_outcome state=CANCELLED reason="
                    + cancelled.reason());
        }
    }

    private static void logG12aFrontiers(CodeMemberRelationReport report) {
        for (CodeMemberRelationResult relation : report.relations()) {
            int limit = Math.min(16, relation.diagnostics().size());
            boolean truncationRisk = relation.diagnostics().size() >= 16;
            for (int index = 0; index < limit; index++) {
                CodeRelationDiagnostic diagnostic = relation.diagnostics().get(index);
                String role = g12aFrontierRole(diagnostic.sourceReference());
                Log.i(R2G3_TAG, "revision=R2-G12a kind=frontier index=" + index
                        + " stableCode=" + g12aStableCode(diagnostic.code().value())
                        + " role=" + role + " relativePc="
                        + g12aFrontierRelativePc(role, diagnostic.textRelativePc())
                        + " reason=" + g12aFrontierReason(role, diagnostic.message())
                        + " truncationRisk=" + truncationRisk);
            }
        }
    }

    private static String g12aStableCode(String value) {
        return switch (value) {
            case "code_member_relation.incomplete",
                    "code_member_relation.physical_site_conflict",
                    "code_member_relation.physical_evidence_not_independent" -> value;
            default -> "UNCLASSIFIED";
        };
    }

    private static String g12aFrontierRole(String sourceReference) {
        if ("prepare_creds".equals(sourceReference)) return "prepare_creds";
        if ("commit_creds".equals(sourceReference)) return "commit_creds";
        return "UNMAPPED";
    }

    private static String g12aFrontierRelativePc(String role, UInt64 pc) {
        if (pc == null) return "UNMAPPED";
        long value = pc.toBits();
        if (role.equals("prepare_creds") && Long.compareUnsigned(value, 0x1963a0L) >= 0
                && Long.compareUnsigned(value, 0x196794L) < 0)
            return "0x" + Long.toUnsignedString(value - 0x1963a0L, 16);
        if (role.equals("commit_creds") && Long.compareUnsigned(value, 0x196b88L) >= 0
                && Long.compareUnsigned(value, 0x197058L) < 0)
            return "0x" + Long.toUnsignedString(value - 0x196b88L, 16);
        return "UNMAPPED";
    }

    private static String g12aTypedRelativePc(String role, long pc) {
        if (role == null) return "UNMAPPED";
        long start;
        long end;
        switch (role) {
            case "prepare_creds" -> { start = 0x1963a0L; end = 0x196794L; }
            case "get_task_cred" -> { start = 0x1969b4L; end = 0x196ab0L; }
            case "commit_creds" -> { start = 0x196b88L; end = 0x197058L; }
            default -> { return "UNMAPPED"; }
        }
        if (Long.compareUnsigned(pc, start) < 0 || Long.compareUnsigned(pc, end) >= 0)
            return "UNMAPPED";
        return "0x" + Long.toUnsignedString(pc - start, 16);
    }

    private static String g12aTypedRole(String role) {
        if ("prepare_creds".equals(role) || "get_task_cred".equals(role)
                || "commit_creds".equals(role)) return role;
        return "UNMAPPED";
    }

    private static String g12aFrontierReason(String role, String message) {
        if (role.equals("UNMAPPED")) return "UNCLASSIFIED";
        String prefix = role + ":";
        if (message == null || !message.startsWith(prefix)) return "UNCLASSIFIED";
        String token = message.substring(prefix.length());
        return switch (token) {
            case "node_budget", "edge_budget", "state_budget", "observation_budget",
                    "provenance_budget", "reachable_undecoded", "reachable_other",
                    "unknown_effect", "unknown_base", "join_conflict", "narrow_write",
                    "may_return", "reachable_indirect_branch", "direct_branch_target_missing",
                    "conditional_branch_target_missing", "successor_out_of_window",
                    "address_overflow", "record_coordinate_mismatch",
                    "reachable_return_missing", "exception", "target_not_reached",
                    "target_not_direct_call", "unverified_control",
                    "arithmetic_overflow" -> token;
            default -> "UNCLASSIFIED";
        };
    }

    private record G12aScanWindow(String role, long start, long end, int expectedWords,
            long[] sites, ExtractionOutcome<CodeScanSummary> outcome,
            List<KernelRecord.SourceBegin> sourceBegins,
            List<KernelRecord.SourceEnd> sourceEnds, List<CodeWordRecord> words,
            CodeScanSummary summary) {}

    private static void logG11aOutcome(ExtractionOutcome<CodeScanSummary> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<?>) {
            Log.i(R2G3_TAG, "revision=R2-G11a kind=outcome state=COMPLETED");
        } else if (outcome instanceof ExtractionOutcome.Rejected<?> rejected) {
            Log.i(R2G3_TAG, "revision=R2-G11a kind=outcome state=REJECTED stage="
                    + rejected.stage() + " code=" + rejected.failure().code().value()
                    + " reason=" + rejected.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Failed<?> failed) {
            Log.i(R2G3_TAG, "revision=R2-G11a kind=outcome state=FAILED stage="
                    + failed.stage() + " code=" + failed.failure().code().value()
                    + " reason=" + failed.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled) {
            Log.i(R2G3_TAG, "revision=R2-G11a kind=outcome state=CANCELLED reason="
                    + cancelled.reason());
        }
    }

    private static void logG11cNonCompletedOutcome(
            ExtractionOutcome<CodeMemberRelationReport> outcome) {
        if (outcome instanceof ExtractionOutcome.Rejected<?> rejected) {
            Log.i(R2G3_TAG, "revision=R2-G11c kind=outcome state=REJECTED stage="
                    + rejected.stage() + " code=" + rejected.failure().code().value()
                    + " detail=" + rejected.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Failed<?> failed) {
            Log.i(R2G3_TAG, "revision=R2-G11c kind=outcome state=FAILED stage="
                    + failed.stage() + " code=" + failed.failure().code().value()
                    + " detail=" + failed.failure().detailCode().value());
        } else if (outcome instanceof ExtractionOutcome.Cancelled<?> cancelled) {
            Log.i(R2G3_TAG, "revision=R2-G11c kind=outcome state=CANCELLED reason="
                    + cancelled.reason());
        }
    }

    private static void logG11aSourceEnd(int index, KernelRecord.SourceEnd sourceEnd) {
        Log.i(R2G3_TAG, "revision=R2-G11a kind=source_end index=" + index
                + " source=" + sourceEnd.source() + " format=" + sourceEnd.format()
                + " state=" + sourceEnd.state() + " sourceByteCount="
                + (sourceEnd.sourceByteCount() == null ? "UNAVAILABLE"
                : Long.toUnsignedString(sourceEnd.sourceByteCount().toBits()))
                + " reason=" + sourceEnd.reason().value() + " conversionCount="
                + sourceEnd.conversionSteps().size());
        for (int stepIndex = 0; stepIndex < sourceEnd.conversionSteps().size(); stepIndex++) {
            ArtifactConversionStep step = sourceEnd.conversionSteps().get(stepIndex);
            Log.i(R2G3_TAG, "revision=R2-G11a kind=conversion sourceEndIndex=" + index
                    + " stepIndex=" + stepIndex + " operation=" + step.operation()
                    + " inputOffset=" + Long.toUnsignedString(step.inputOffset().toBits())
                    + " inputLength=" + Long.toUnsignedString(step.inputLength().toBits())
                    + " outputFormat=" + step.outputFormat() + " outputByteCount="
                    + Long.toUnsignedString(step.outputByteCount().toBits()));
        }
    }

    private static void logG11aCodeWord(int index, CodeWordRecord word) {
        String category;
        String mnemonic = "NA";
        String operands = "NA";
        if (word.decode() instanceof CodeWordRecord.Decode.Recognized recognized) {
            category = "RECOGNIZED";
            mnemonic = recognized.instruction().mnemonic().name();
            operands = renderG8aSafeOperands(recognized.instruction().operands());
        } else if (word.decode() instanceof CodeWordRecord.Decode.Other) {
            category = "OTHER";
        } else {
            category = "UNDECODED";
        }
        Log.i(R2G3_TAG, "revision=R2-G11a kind=code_word index=" + index
                + " pc=0x" + Long.toUnsignedString(word.textRelativePc().toBits(), 16)
                + " imageOffset=0x" + Long.toUnsignedString(word.imageOffset().toBits(), 16)
                + " decode=" + category + " mnemonic=" + mnemonic
                + " operands=" + operands);
    }

    private static void assertG10aUsableMatch(CodeMemberRelationResult relation,
            long expectedOffset) {
        assertNotNull("R2-G10a relation missing", relation);
        assertEquals(CodeRelationStatus.MATCH, relation.status());
        assertTrue("R2-G10a relation must be usable: " + relation.id(), relation.usable());
        assertEquals("R2-G10a relation must have one candidate: " + relation.id(), 1,
                relation.candidates().size());
        CodeMemberRelationCandidate candidate = relation.candidates().get(0);
        assertEquals(expectedOffset, candidate.byteOffset().toBits());
        assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification());
    }

    private static String preparationSummary(PreparationOutcome preparation) {
        if (preparation instanceof PreparationOutcome.Ready) return "outcome=READY";
        if (preparation instanceof PreparationOutcome.Rejected rejected)
            return "outcome=REJECTED stage=" + rejected.stage() + " code="
                    + rejected.failure().code().value() + " detail="
                    + rejected.failure().detailCode().value();
        if (preparation instanceof PreparationOutcome.Failed failed)
            return "outcome=FAILED stage=" + failed.stage() + " code="
                    + failed.failure().code().value() + " detail="
                    + failed.failure().detailCode().value();
        return "outcome=CANCELLED reason="
                + ((PreparationOutcome.Cancelled) preparation).reason();
    }

    @Test public void analyzesPackedPidAndTgidOnOptInGkiImage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File input = context.getFileStreamPath(R2F1_INPUT);
        if (!input.isFile()) Log.i(R2G3_TAG, "revision=R2-G8c outcome=NOT_RUN input=missing");
        assumeTrue("R2-G8c opt-in input is missing", input.isFile());
        assertEquals("R2-G8c input identity mismatch", R2F1_IMAGE_SHA256, sha256(input));
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            private final RandomAccessFile file = new RandomAccessFile(input, "r");
            private final long size = file.length();
            @Override public long size() { return size; }
            @Override public synchronized ByteChunk readFully(long offset, int length)
                    throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size || length > size - offset)
                    throw new IOException("R2-G8c bounded read rejected");
                byte[] bytes = new byte[length];
                file.seek(offset); file.readFully(bytes);
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() throws IOException { file.close(); }
        };
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.arm64Image(source));
        assertTrue("R2-G8c Image preparation must be ready",
                preparation instanceof PreparationOutcome.Ready);
        CodeMemberRelationReport report;
        long start = 0x263e1cL;
        long end = 0x263e40L;
        try (PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.PID, CodeMemberRelationId.TGID), List.of(), List.of(
                    new CodeFunctionWindow(CodeMemberRelationId.PID,
                            "bpf_get_current_pid_tgid", UInt64.fromBits(start), UInt64.fromBits(end),
                            SymbolAddressCoordinate.TEXT_RELATIVE),
                    new CodeFunctionWindow(CodeMemberRelationId.TGID,
                            "bpf_get_current_pid_tgid", UInt64.fromBits(start), UInt64.fromBits(end),
                            SymbolAddressCoordinate.TEXT_RELATIVE)), null);
            ExtractionOutcome<CodeMemberRelationReport> outcome =
                    AndroidConsumerSmoke.analyzeCodeMemberRelations(image, query);
            assertTrue("R2-G8c relation analysis must complete",
                    outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport>);
            report = ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
        }
        assertEquals(CodeRelationTerminal.COMPLETE, report.terminal());
        assertEquals(2, report.relations().size());
        int[] expectedWords = { 0xd5384108, 0xb40000a8, 0xb9461d09, 0xb9861908,
                0xaa098100, 0xd65f03c0, 0x928002a0, 0xd65f03c0 };
        List<Aarch64Instruction.Mnemonic> expectedMnemonics = List.of(
                Aarch64Instruction.Mnemonic.MRS, Aarch64Instruction.Mnemonic.CBZ,
                Aarch64Instruction.Mnemonic.LDR, Aarch64Instruction.Mnemonic.LDRSW,
                Aarch64Instruction.Mnemonic.ORR, Aarch64Instruction.Mnemonic.RET,
                Aarch64Instruction.Mnemonic.MOVN, Aarch64Instruction.Mnemonic.RET);
        for (CodeMemberRelationResult relation : report.relations()) {
            assertEquals(CodeRelationStatus.MATCH, relation.status());
            assertTrue(relation.usable());
            assertTrue(relation.diagnostics().isEmpty());
            assertEquals(1, relation.candidates().size());
            CodeMemberRelationCandidate candidate = relation.candidates().get(0);
            assertEquals(relation.id() == CodeMemberRelationId.PID ? 0x618L : 0x61cL,
                    candidate.byteOffset().toBits());
            assertEquals(2, candidate.observations().size());
            String ownRole = relation.id() == CodeMemberRelationId.PID
                    ? "task_pid.packed_unshifted_signed"
                    : "task_tgid.packed_shifted_zero_extended";
            String peerRole = relation.id() == CodeMemberRelationId.PID
                    ? "task_tgid.packed_shifted_zero_extended"
                    : "task_pid.packed_unshifted_signed";
            assertEquals(ownRole, candidate.observations().get(0).accessRole());
            assertEquals(peerRole, candidate.observations().get(1).accessRole());
            for (CodeAccessObservation observation : candidate.observations()) {
                boolean pidSource = observation.accessRole()
                        .equals("task_pid.packed_unshifted_signed");
                assertEquals("bpf_get_current_pid_tgid", observation.functionName());
                assertEquals("bpf_get_current_pid_tgid", observation.siteRole());
                assertEquals("SP_EL0@263e1c", observation.taskBaseOrigin());
                assertEquals(pidSource ? 0x263e28L : 0x263e24L,
                        observation.textRelativePc().toBits());
                assertEquals(observation.textRelativePc(), observation.imageOffset());
                assertEquals(pidSource ? 0x618L : 0x61cL,
                        observation.effectiveDisplacement());
                assertEquals(4, observation.accessWidthBytes());
                assertEquals(CodeAccessObservation.Direction.READ, observation.direction());
                assertEquals(java.util.Arrays.stream(expectedWords).boxed()
                        .collect(java.util.stream.Collectors.toList()),
                        observation.encodedWordsLe());
                assertEquals(expectedMnemonics, observation.instructionChain().stream()
                        .map(Aarch64Instruction::mnemonic)
                        .collect(java.util.stream.Collectors.toList()));
            }
            assertEquals(candidate.observations().get(0).instructionChain(),
                    candidate.observations().get(1).instructionChain());
            assertEquals(candidate.observations().get(0).encodedWordsLe(),
                    candidate.observations().get(1).encodedWordsLe());
            Aarch64Instruction[] typed = candidate.observations().get(0).instructionChain()
                    .toArray(new Aarch64Instruction[0]);
            assertG8aRegisterAndSystem(typed[0], Aarch64Instruction.Mnemonic.MRS, 8,
                    Aarch64Instruction.SystemRegisterName.SP_EL0);
            assertEquals(0x263e34L, ((Aarch64Instruction.PcTarget)
                    typed[1].operands().get(1)).address().toBits());
            assertG8aLoad(typed[2], Aarch64Instruction.Mnemonic.LDR, 9,
                    Aarch64Instruction.Width.W32, 8, 0x61c);
            assertG8aLoad(typed[3], Aarch64Instruction.Mnemonic.LDRSW, 8,
                    Aarch64Instruction.Width.X64, 8, 0x618);
            assertEquals(Aarch64Instruction.Mnemonic.ORR, typed[4].mnemonic());
            assertEquals(new Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 32),
                    ((Aarch64Instruction.Register) typed[4].operands().get(2)).shift());
            assertG8aReturn(typed[5]);
            assertEquals(new Aarch64Instruction.MoveWideImmediate(21, 0),
                    typed[6].operands().get(1));
            assertG8aReturn(typed[7]);
            assertTrue(candidate.numericProof().taskBaseProven());
            assertTrue(candidate.numericProof().displacementConsistent());
            assertTrue(candidate.numericProof().rangeComplete());
            assertTrue(candidate.numericProof().cfgComplete());
        }
        ExtractorBuildIdentity identity = AndroidConsumerSmoke.producerIdentity();
        assertEquals("R2-G8c library version", "0.1.0-SNAPSHOT", identity.version());
        logCompleteRedactedRelationReport(report, "R2-G8c-redacted-v1", "R2-G8c");
        Log.i(R2G3_TAG, "revision=R2-G8c inputSha=" + R2F1_IMAGE_SHA256
                + " request=PID+TGID/bpf_get_current_pid_tgid/263e1c-263e40"
                + " terminal=" + report.terminal() + " pidOffset=0x618 tgidOffset=0x61c"
                + " relationCount=2 candidateCount=2 observationCount=4 encodedWords=REDACTED"
                + " version=" + identity.version() + " rootCoordinate=" + identity.rootCoordinate()
                + " sourceCommit=" + identity.sourceCommit()
                + " sourceTreeState=" + identity.sourceTreeState());
    }

    private static void assertG8aRegisterAndSystem(Aarch64Instruction instruction,
            Aarch64Instruction.Mnemonic mnemonic, int destination,
            Aarch64Instruction.SystemRegisterName system) {
        assertEquals(mnemonic, instruction.mnemonic());
        assertExactRegister(instruction.operands().get(0), destination,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        assertEquals(system, ((Aarch64Instruction.SystemRegister)
                instruction.operands().get(1)).name());
    }

    private static void assertG8aLoad(Aarch64Instruction instruction,
            Aarch64Instruction.Mnemonic mnemonic, int destination,
            Aarch64Instruction.Width width, int base, long displacement) {
        assertEquals(mnemonic, instruction.mnemonic());
        assertExactRegister(instruction.operands().get(0), destination, width,
                Aarch64Instruction.Role.GENERAL);
        assertExactMemory(instruction.operands().get(1), base, displacement);
    }

    private static void assertG8aReturn(Aarch64Instruction instruction) {
        assertEquals(Aarch64Instruction.Mnemonic.RET, instruction.mnemonic());
        assertExactRegister(instruction.operands().get(0), 30, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
    }

    private static String renderG8aSafeOperands(List<Aarch64Instruction.Operand> operands) {
        ArrayList<String> rendered = new ArrayList<>();
        for (Aarch64Instruction.Operand operand : operands) {
            if (operand instanceof Aarch64Instruction.Register register) {
                rendered.add("reg:" + register.number() + ":" + register.width() + ":"
                        + register.role() + ":" + register.shift().kind() + ":"
                        + register.shift().amount() + ":" + register.extend().kind() + ":"
                        + register.extend().amount());
            } else if (operand instanceof Aarch64Instruction.Memory memory) {
                rendered.add("mem:base=" + memory.base().number() + ":"
                        + memory.base().width() + ":" + memory.base().role()
                        + ":indexPresent=" + memory.index().isPresent()
                        + ":disp=" + memory.displacement()
                        + ":addressing=" + memory.addressing()
                        + ":writeback=" + memory.writeback());
            } else if (operand instanceof Aarch64Instruction.SystemRegister system) {
                rendered.add("system:" + system.name());
            } else if (operand instanceof Aarch64Instruction.PcTarget target) {
                rendered.add("target=0x" + Long.toUnsignedString(target.address().toBits(), 16));
            } else if (operand instanceof Aarch64Instruction.MoveWideImmediate immediate) {
                rendered.add("moveWide:imm16=" + immediate.imm16() + ":shift="
                        + immediate.shift());
            } else if (operand instanceof Aarch64Instruction.Immediate immediate) {
                rendered.add("immediate=" + immediate.value());
            } else {
                throw new AssertionError("R2-G8a unexpected typed operand");
            }
        }
        return String.join(",", rendered);
    }

    private static final ThreadLocal<String> REPORT_REVISION = new ThreadLocal<>();

    private static void logCompleteRedactedRelationReport(CodeMemberRelationReport report,
            String schema, String revision) {
        if (!schema.startsWith(revision + "-") || REPORT_REVISION.get() != null)
            throw new AssertionError("invalid complete-report revision scope");
        REPORT_REVISION.set(revision);
        try {
        logReport("report.schema", schema);
        logReport("report.terminal", report.terminal().name());
        logReport("report.textImageOffset", unsigned(report.textImageOffset()));
        logOrigin("report.resourceOrigin", report.resourceOrigin());
        logReport("report.relationCount", Integer.toString(report.relations().size()));
        for (int relationIndex = 0; relationIndex < report.relations().size(); relationIndex++) {
            CodeMemberRelationResult relation = report.relations().get(relationIndex);
            String relationPath = "report.relation[" + relationIndex + "]";
            logReport(relationPath + ".id", relation.id().name());
            logReport(relationPath + ".status", relation.status().name());
            logReport(relationPath + ".usable", Boolean.toString(relation.usable()));
            logReport(relationPath + ".diagnosticCount",
                    Integer.toString(relation.diagnostics().size()));
            for (int diagnosticIndex = 0;
                    diagnosticIndex < relation.diagnostics().size(); diagnosticIndex++) {
                CodeRelationDiagnostic diagnostic = relation.diagnostics().get(diagnosticIndex);
                String diagnosticPath = relationPath + ".diagnostic[" + diagnosticIndex + "]";
                logReport(diagnosticPath + ".code", diagnostic.code().value());
                logReport(diagnosticPath + ".message", "REDACTED");
                logReport(diagnosticPath + ".sourceReference", "REDACTED");
                logReport(diagnosticPath + ".textRelativePc",
                        diagnostic.textRelativePc() == null ? "null"
                                : unsigned(diagnostic.textRelativePc()));
                logReport(diagnosticPath + ".encodedWordLe",
                        diagnostic.encodedWordLe() == null ? "null" : "REDACTED");
            }
            logReport(relationPath + ".candidateCount",
                    Integer.toString(relation.candidates().size()));
            for (int candidateIndex = 0;
                    candidateIndex < relation.candidates().size(); candidateIndex++) {
                CodeMemberRelationCandidate candidate = relation.candidates().get(candidateIndex);
                String candidatePath = relationPath + ".candidate[" + candidateIndex + "]";
                logReport(candidatePath + ".memberLabel", candidate.memberLabel());
                logReport(candidatePath + ".byteOffset", unsigned(candidate.byteOffset()));
                logReport(candidatePath + ".accessShape", candidate.accessShape().name());
                logReport(candidatePath + ".semanticConfidence",
                        candidate.semanticConfidence().name());
                logReport(candidatePath + ".verification", candidate.verification().name());
                CodeNumericProof proof = candidate.numericProof();
                logReport(candidatePath + ".numericProof.taskBaseProven",
                        Boolean.toString(proof.taskBaseProven()));
                logReport(candidatePath + ".numericProof.displacementConsistent",
                        Boolean.toString(proof.displacementConsistent()));
                logReport(candidatePath + ".numericProof.rangeComplete",
                        Boolean.toString(proof.rangeComplete()));
                logReport(candidatePath + ".numericProof.cfgComplete",
                        Boolean.toString(proof.cfgComplete()));
                logReport(candidatePath + ".numericProof.scope", proof.scope().name());
                logReport(candidatePath + ".numericProof.corroboratingSiteCount",
                        Integer.toString(proof.corroboratingSites().size()));
                for (int siteIndex = 0; siteIndex < proof.corroboratingSites().size(); siteIndex++)
                    logReport(candidatePath + ".numericProof.corroboratingSite[" + siteIndex + "]",
                            proof.corroboratingSites().get(siteIndex));
                logReport(candidatePath + ".observationCount",
                        Integer.toString(candidate.observations().size()));
                for (int observationIndex = 0;
                        observationIndex < candidate.observations().size(); observationIndex++)
                    logObservation(candidatePath + ".observation[" + observationIndex + "]",
                            candidate.observations().get(observationIndex));
                logReport(candidatePath + ".symbolEvidenceCount",
                        Integer.toString(candidate.symbolEvidence().size()));
                for (int evidenceIndex = 0;
                        evidenceIndex < candidate.symbolEvidence().size(); evidenceIndex++) {
                    CodeRelationSymbolEvidence evidence = candidate.symbolEvidence().get(evidenceIndex);
                    String evidencePath = candidatePath + ".symbolEvidence[" + evidenceIndex + "]";
                    logReport(evidencePath + ".role", evidence.role().name());
                    logReport(evidencePath + ".symbolName", evidence.symbolName());
                    logReport(evidencePath + ".textRelativePc", unsigned(evidence.textRelativePc()));
                    logReport(evidencePath + ".imageOffset", unsigned(evidence.imageOffset()));
                    logReport(evidencePath + ".source", evidence.source().name());
                }
            }
        }
        logReport("report.complete", "true");
        } finally {
            REPORT_REVISION.remove();
        }
    }

    private static void logOrigin(String path, ResourceOrigin origin) {
        logReport(path + ".root", "REDACTED");
        logReport(path + ".sourceKind", origin.sourceKind().name());
        logReport(path + ".format", origin.format().name());
        logReport(path + ".sourceOffset", unsigned(origin.sourceOffset()));
        logReport(path + ".sourceLength", unsigned(origin.sourceLength()));
        logReport(path + ".stepCount", Integer.toString(origin.steps().size()));
        for (int stepIndex = 0; stepIndex < origin.steps().size(); stepIndex++) {
            ArtifactConversionStep step = origin.steps().get(stepIndex);
            String stepPath = path + ".step[" + stepIndex + "]";
            logReport(stepPath + ".operation", step.operation().name());
            logReport(stepPath + ".inputOffset", unsigned(step.inputOffset()));
            logReport(stepPath + ".inputLength", unsigned(step.inputLength()));
            logReport(stepPath + ".outputFormat", step.outputFormat().name());
            logReport(stepPath + ".outputByteCount", unsigned(step.outputByteCount()));
        }
        logReport(path + ".mappingCount", Integer.toString(origin.mappings().size()));
        for (int mappingIndex = 0; mappingIndex < origin.mappings().size(); mappingIndex++) {
            CoordinateMapping mapping = origin.mappings().get(mappingIndex);
            String mappingPath = path + ".mapping[" + mappingIndex + "]";
            if (mapping instanceof CoordinateMapping.Exact exact) {
                logReport(mappingPath + ".kind", "EXACT");
                logReport(mappingPath + ".inputOffset", unsigned(exact.inputOffset()));
                logReport(mappingPath + ".outputOffset", unsigned(exact.outputOffset()));
                logReport(mappingPath + ".length", unsigned(exact.length()));
            } else if (mapping instanceof CoordinateMapping.ContainerRangeOnly range) {
                logReport(mappingPath + ".kind", "CONTAINER_RANGE_ONLY");
                logReport(mappingPath + ".inputOffset", unsigned(range.inputOffset()));
                logReport(mappingPath + ".inputLength", unsigned(range.inputLength()));
            } else {
                throw new AssertionError("unhandled coordinate mapping");
            }
        }
    }

    private static void logObservation(String path, CodeAccessObservation observation) {
        logOrigin(path + ".resourceOrigin", observation.resourceOrigin());
        logReport(path + ".functionName", observation.functionName());
        logReport(path + ".siteRole", observation.siteRole());
        logReport(path + ".textRelativePc", unsigned(observation.textRelativePc()));
        logReport(path + ".imageOffset", unsigned(observation.imageOffset()));
        logReport(path + ".taskBaseOrigin", observation.taskBaseOrigin());
        logReport(path + ".effectiveDisplacement",
                Long.toUnsignedString(observation.effectiveDisplacement()));
        logReport(path + ".accessWidthBytes", Integer.toString(observation.accessWidthBytes()));
        logReport(path + ".direction", observation.direction().name());
        logReport(path + ".accessRole", observation.accessRole());
        logReport(path + ".encodedWordsLe.count",
                Integer.toString(observation.encodedWordsLe().size()));
        logReport(path + ".encodedWordsLe.values", "REDACTED");
        logReport(path + ".instructionCount",
                Integer.toString(observation.instructionChain().size()));
        for (int instructionIndex = 0;
                instructionIndex < observation.instructionChain().size(); instructionIndex++)
            logInstruction(path + ".instruction[" + instructionIndex + "]",
                    observation.instructionChain().get(instructionIndex));
    }

    private static void logInstruction(String path, Aarch64Instruction instruction) {
        logReport(path + ".pc", unsigned(instruction.pc()));
        logReport(path + ".mnemonic", instruction.mnemonic().name());
        logReport(path + ".operandCount", Integer.toString(instruction.operands().size()));
        for (int operandIndex = 0; operandIndex < instruction.operands().size(); operandIndex++)
            logOperand(path + ".operand[" + operandIndex + "]",
                    instruction.operands().get(operandIndex));
    }

    private static void logOperand(String path, Aarch64Instruction.Operand operand) {
        if (operand instanceof Aarch64Instruction.Register register) {
            logReport(path + ".kind", "REGISTER");
            logRegister(path, register);
        } else if (operand instanceof Aarch64Instruction.Immediate immediate) {
            logReport(path + ".kind", "IMMEDIATE");
            logReport(path + ".effectiveValue", Long.toString(immediate.value()));
        } else if (operand instanceof Aarch64Instruction.MoveWideImmediate immediate) {
            logReport(path + ".kind", "MOVE_WIDE_IMMEDIATE");
            logReport(path + ".imm16", Integer.toString(immediate.imm16()));
            logReport(path + ".shift", Integer.toString(immediate.shift()));
        } else if (operand instanceof Aarch64Instruction.PcTarget target) {
            logReport(path + ".kind", "PC_TARGET");
            logReport(path + ".address", unsigned(target.address()));
        } else if (operand instanceof Aarch64Instruction.Memory memory) {
            logReport(path + ".kind", "MEMORY");
            logRegister(path + ".base", memory.base());
            logReport(path + ".indexPresent", Boolean.toString(memory.index().isPresent()));
            if (memory.index().isPresent()) logRegister(path + ".index", memory.index().get());
            logReport(path + ".displacement", Long.toString(memory.displacement()));
            logReport(path + ".addressing", memory.addressing().name());
            logReport(path + ".writeback", Boolean.toString(memory.writeback()));
        } else if (operand instanceof Aarch64Instruction.SystemRegister register) {
            logReport(path + ".kind", "SYSTEM_REGISTER");
            logReport(path + ".name", register.name().name());
        } else {
            throw new AssertionError("unhandled operand");
        }
    }

    private static void logRegister(String path, Aarch64Instruction.Register register) {
        logReport(path + ".number", Integer.toString(register.number()));
        logReport(path + ".width", register.width().name());
        logReport(path + ".role", register.role().name());
        logReport(path + ".shiftKind", register.shift().kind().name());
        logReport(path + ".shiftAmount", Integer.toString(register.shift().amount()));
        logReport(path + ".extendKind", register.extend().kind().name());
        logReport(path + ".extendAmount", Integer.toString(register.extend().amount()));
    }

    private static void logReport(String path, String value) {
        String revision = REPORT_REVISION.get();
        if (revision == null) throw new AssertionError("complete-report revision is not set");
        Log.i(R2G3_TAG, "revision=" + revision + " kind=complete_report " + path + "=" + value);
    }

    private static String unsigned(UInt64 value) {
        return value.toUnsignedString();
    }

    private static void assertG5dTargetPathParity(ArtifactSource source) {
        Map<String, Aarch64Instruction> sites = new HashMap<>();
        Map<String, FixedTypedSite> semanticSites = new HashMap<>();
        scanG5dWindow(source, "prepare_creds", 0xe1e9cL, 0xe2198L,
                new long[]{0x7c, 0xa0, 0xc4, 0xe8, 0x10c, 0x1ec, 0x1f4, 0x204,
                        0x20c, 0x230, 0x238, 0x254, 0x25c, 0x280, 0x288, 0x2a4,
                        0x2ac, 0x2d8}, new long[]{0x30, 0x3c, 0x40}, sites, semanticSites);
        scanG5dWindow(source, "commit_creds", 0xe2444L, 0xe274cL,
                new long[]{0xe0}, new long[]{}, sites, semanticSites);
        CodeScanSummary getTaskSummary = scanG5dWindow(source, "get_task_cred",
                0xe1c60L, 0xe1cecL, new long[]{}, new long[]{0x10, 0x18, 0x70, 0x80},
                sites, semanticSites);
        assertEquals("R2-G6a get_task_cred emitted count", 35,
                getTaskSummary.emittedWords());
        assertEquals("R2-G6a get_task_cred classification count",
                getTaskSummary.emittedWords(), getTaskSummary.recognizedWords()
                        + getTaskSummary.otherWords() + getTaskSummary.undecodedWords());
        assertEquals("R2-G5d fixed site count", 19, sites.size());
        for (Map.Entry<String, Aarch64Instruction> entry : sites.entrySet()) {
            Aarch64Instruction instruction = entry.getValue();
            List<Aarch64Instruction.Operand> operands = instruction.operands();
            switch (instruction.mnemonic()) {
                case BICS -> {
                    assertEquals(entry.getKey(), 3, operands.size());
                    assertRegister(operands.get(0), Aarch64Instruction.Width.X64,
                            Aarch64Instruction.Role.ZERO);
                    assertRegister(operands.get(1), Aarch64Instruction.Width.X64,
                            Aarch64Instruction.Role.GENERAL);
                    assertRegister(operands.get(2), Aarch64Instruction.Width.X64,
                            Aarch64Instruction.Role.GENERAL);
                }
                case ORR -> {
                    assertEquals(entry.getKey(), 3, operands.size());
                    assertRegister(operands.get(0), Aarch64Instruction.Width.W32,
                            Aarch64Instruction.Role.GENERAL);
                    assertRegister(operands.get(1), Aarch64Instruction.Width.W32,
                            Aarch64Instruction.Role.GENERAL);
                    assertRegister(operands.get(2), Aarch64Instruction.Width.W32,
                            Aarch64Instruction.Role.GENERAL);
                }
                case LDXR -> {
                    assertEquals(entry.getKey(), 2, operands.size());
                    assertRegister(operands.get(0), Aarch64Instruction.Width.W32,
                            Aarch64Instruction.Role.GENERAL);
                    assertG5dMemory(operands.get(1));
                }
                case STXR -> {
                    assertEquals(entry.getKey(), 3, operands.size());
                    assertRegister(operands.get(0), Aarch64Instruction.Width.W32,
                            Aarch64Instruction.Role.GENERAL);
                    assertRegister(operands.get(1), Aarch64Instruction.Width.W32,
                            Aarch64Instruction.Role.GENERAL);
                    assertG5dMemory(operands.get(2));
                }
                case STLXR -> {
                    assertEquals(entry.getKey(), 3, operands.size());
                    assertRegister(operands.get(0), Aarch64Instruction.Width.W32,
                            Aarch64Instruction.Role.GENERAL);
                    assertRegister(operands.get(1), Aarch64Instruction.Width.X64,
                            Aarch64Instruction.Role.GENERAL);
                    assertG5dMemory(operands.get(2));
                }
                default -> throw new AssertionError(entry.getKey() + " unexpected " +
                        instruction.mnemonic());
            }
        }
        assertAndLogG6aSemanticSites(semanticSites);
    }

    private static CodeScanSummary scanG5dWindow(ArtifactSource source, String role, long start,
            long end, long[] relativeSites, long[] semanticRelativeSites,
            Map<String, Aarch64Instruction> sites, Map<String, FixedTypedSite> semanticSites) {
        Set<Long> expected = new LinkedHashSet<>();
        for (long relative : relativeSites) expected.add(relative);
        Set<Long> semanticExpected = new LinkedHashSet<>();
        for (long relative : semanticRelativeSites) semanticExpected.add(relative);
        ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
                new CodeInput.Arm64Image(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), record -> {
                    if (!(record instanceof KernelRecord.CodeWord word)) return;
                    long relative = word.record().textRelativePc().toBits() - start;
                    if (expected.contains(relative)) {
                        assertTrue("R2-G5d site must be publicly typed",
                                word.record().decode()
                                        instanceof CodeWordRecord.Decode.Recognized);
                        Aarch64Instruction instruction = ((CodeWordRecord.Decode.Recognized)
                                word.record().decode()).instruction();
                        assertTrue("R2-G5d site delivered twice", sites.put(
                                role + "+0x" + Long.toHexString(relative), instruction) == null);
                    }
                    if (semanticExpected.contains(relative)) {
                        assertTrue("R2-G6a site must be publicly typed",
                                word.record().decode()
                                        instanceof CodeWordRecord.Decode.Recognized);
                        Aarch64Instruction instruction = ((CodeWordRecord.Decode.Recognized)
                                word.record().decode()).instruction();
                        assertEquals("R2-G6a instruction PC mismatch",
                                word.record().textRelativePc(), instruction.pc());
                        FixedTypedSite fixed = new FixedTypedSite(role, relative,
                                word.record().imageOffset().toBits(), instruction);
                        assertTrue("R2-G6a site delivered twice", semanticSites.put(
                                role + "+0x" + Long.toHexString(relative), fixed) == null);
                    }
                });
        assertTrue(role, outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        CodeScanSummary summary = ((ExtractionOutcome.Completed<CodeScanSummary>) outcome).report();
        assertTrue(role, summary.rawCoverageComplete());
        Log.i(R2G3_TAG, "revision=R2-G6a kind=scan role=" + role
                + " emitted=" + summary.emittedWords()
                + " recognized=" + summary.recognizedWords()
                + " other=" + summary.otherWords()
                + " undecoded=" + summary.undecodedWords()
                + " rawCoverageComplete=" + summary.rawCoverageComplete());
        return summary;
    }

    private static void assertAndLogG6aSemanticSites(Map<String, FixedTypedSite> sites) {
        assertEquals("R2-G6a fixed semantic site count", 7, sites.size());
        assertEquals("R2-G6a physical site count", 7, sites.values().stream()
                .map(FixedTypedSite::imageOffset).distinct().count());

        FixedTypedSite prepareLoad = fixedSite(sites, "prepare_creds", 0x30,
                0xe1e9cL, 0xe2198L, Aarch64Instruction.Mnemonic.LDR, 2);
        assertExactRegister(prepareLoad.instruction().operands().get(0), 21,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        assertExactMemory(prepareLoad.instruction().operands().get(1), 22, 2080);
        logG6aLoad(prepareLoad, 21, 22, 2080);

        FixedTypedSite prepareMove = fixedSite(sites, "prepare_creds", 0x3c,
                0xe1e9cL, 0xe2198L, Aarch64Instruction.Mnemonic.MOV, 2);
        assertExactRegister(prepareMove.instruction().operands().get(0), 1,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        assertExactRegister(prepareMove.instruction().operands().get(1), 21,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        logG6aMove(prepareMove, 1, 21);

        FixedTypedSite prepareCall = fixedSite(sites, "prepare_creds", 0x40,
                0xe1e9cL, 0xe2198L, Aarch64Instruction.Mnemonic.BL, 1);
        assertTrue("R2-G6a BL target missing", prepareCall.instruction().operands().get(0)
                instanceof Aarch64Instruction.PcTarget);
        Aarch64Instruction.PcTarget target = (Aarch64Instruction.PcTarget)
                prepareCall.instruction().operands().get(0);
        assertEquals("R2-G6a BL target", 0x10011e0L, target.address().toBits());
        logG6aTarget(prepareCall, target.address().toBits());

        FixedTypedSite getTaskMoveIn = fixedSite(sites, "get_task_cred", 0x10,
                0xe1c60L, 0xe1cecL, Aarch64Instruction.Mnemonic.MOV, 2);
        assertExactRegister(getTaskMoveIn.instruction().operands().get(0), 20,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        assertExactRegister(getTaskMoveIn.instruction().operands().get(1), 0,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        logG6aMove(getTaskMoveIn, 20, 0);

        FixedTypedSite getTaskLoad = fixedSite(sites, "get_task_cred", 0x18,
                0xe1c60L, 0xe1cecL, Aarch64Instruction.Mnemonic.LDR, 2);
        assertExactRegister(getTaskLoad.instruction().operands().get(0), 19,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        assertExactMemory(getTaskLoad.instruction().operands().get(1), 20, 2072);
        logG6aLoad(getTaskLoad, 19, 20, 2072);

        FixedTypedSite getTaskMoveOut = fixedSite(sites, "get_task_cred", 0x70,
                0xe1c60L, 0xe1cecL, Aarch64Instruction.Mnemonic.MOV, 2);
        assertExactRegister(getTaskMoveOut.instruction().operands().get(0), 0,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        assertExactRegister(getTaskMoveOut.instruction().operands().get(1), 19,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        logG6aMove(getTaskMoveOut, 0, 19);

        FixedTypedSite getTaskReturn = fixedSite(sites, "get_task_cred", 0x80,
                0xe1c60L, 0xe1cecL, Aarch64Instruction.Mnemonic.RET, 1);
        assertExactRegister(getTaskReturn.instruction().operands().get(0), 30,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Role.GENERAL);
        logG6aRegister(getTaskReturn, 30);
    }

    private static FixedTypedSite fixedSite(Map<String, FixedTypedSite> sites, String role,
            long relativePc, long start, long end, Aarch64Instruction.Mnemonic mnemonic,
            int operandCount) {
        FixedTypedSite site = sites.get(role + "+0x" + Long.toHexString(relativePc));
        assertNotNull("R2-G6a fixed site missing", site);
        assertEquals(role, site.role());
        assertEquals(relativePc, site.relativePc());
        long pc = site.instruction().pc().toBits();
        assertTrue("R2-G6a site outside fixed window",
                Long.compareUnsigned(pc, start) >= 0 && Long.compareUnsigned(pc, end) < 0);
        assertTrue("R2-G6a image offset outside fixed window",
                Long.compareUnsigned(site.imageOffset(), start) >= 0
                        && Long.compareUnsigned(site.imageOffset(), end) < 0);
        assertEquals("R2-G6a zero-mapping physical coordinate", pc, site.imageOffset());
        assertEquals("R2-G6a relative PC mismatch", relativePc, pc - start);
        assertEquals("R2-G6a mnemonic mismatch", mnemonic, site.instruction().mnemonic());
        assertEquals("R2-G6a operand count mismatch", operandCount,
                site.instruction().operands().size());
        return site;
    }

    private static void assertExactRegister(Aarch64Instruction.Operand operand, int number,
            Aarch64Instruction.Width width, Aarch64Instruction.Role role) {
        assertTrue("R2-G6a register operand missing",
                operand instanceof Aarch64Instruction.Register);
        Aarch64Instruction.Register register = (Aarch64Instruction.Register) operand;
        assertEquals("R2-G6a register number", number, register.number());
        assertEquals("R2-G6a register width", width, register.width());
        assertEquals("R2-G6a register role", role, register.role());
        assertEquals(Aarch64Instruction.Shift.none(), register.shift());
        assertEquals(Aarch64Instruction.Extend.none(), register.extend());
    }

    private static void assertExactMemory(Aarch64Instruction.Operand operand, int base,
            long displacement) {
        assertTrue("R2-G6a memory operand missing", operand instanceof Aarch64Instruction.Memory);
        Aarch64Instruction.Memory memory = (Aarch64Instruction.Memory) operand;
        assertExactRegister(memory.base(), base, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Role.GENERAL);
        assertTrue("R2-G6a memory index must be absent", memory.index().isEmpty());
        assertEquals("R2-G6a memory displacement", displacement, memory.displacement());
        assertEquals("R2-G6a memory addressing", Aarch64Instruction.Addressing.OFFSET,
                memory.addressing());
        assertFalse("R2-G6a memory writeback", memory.writeback());
    }

    private static String g6aSitePrefix(FixedTypedSite site) {
        return "revision=R2-G6a kind=site role=" + site.role()
                + " relativePc=0x" + Long.toUnsignedString(site.relativePc(), 16)
                + " imageOffset=" + Long.toUnsignedString(site.imageOffset())
                + " mnemonic=" + site.instruction().mnemonic();
    }

    private static void logG6aLoad(FixedTypedSite site, int destination, int base,
            long displacement) {
        Log.i(R2G3_TAG, g6aSitePrefix(site) + " dst=X" + destination + "/64 base=X" + base
                + "/64 displacement=" + displacement + " addressing=OFFSET writeback=false");
    }

    private static void logG6aMove(FixedTypedSite site, int destination, int source) {
        Log.i(R2G3_TAG, g6aSitePrefix(site) + " dst=X" + destination + "/64 src=X" + source
                + "/64");
    }

    private static void logG6aTarget(FixedTypedSite site, long target) {
        Log.i(R2G3_TAG, g6aSitePrefix(site) + " target=0x"
                + Long.toUnsignedString(target, 16));
    }

    private static void logG6aRegister(FixedTypedSite site, int register) {
        Log.i(R2G3_TAG, g6aSitePrefix(site) + " register=X" + register + "/64");
    }

    private record FixedTypedSite(String role, long relativePc, long imageOffset,
            Aarch64Instruction instruction) {}

    private static void assertRegister(Aarch64Instruction.Operand operand,
            Aarch64Instruction.Width width, Aarch64Instruction.Role role) {
        Aarch64Instruction.Register register =
                (Aarch64Instruction.Register) operand;
        assertEquals(width, register.width());
        assertEquals(role, register.role());
        assertEquals(Aarch64Instruction.Shift.none(), register.shift());
        assertEquals(Aarch64Instruction.Extend.none(), register.extend());
    }

    private static void assertG5dMemory(Aarch64Instruction.Operand operand) {
        Aarch64Instruction.Memory memory = (Aarch64Instruction.Memory) operand;
        assertRegister(memory.base(), Aarch64Instruction.Width.X64,
                memory.base().number() == 31 ? Aarch64Instruction.Role.STACK_POINTER :
                        Aarch64Instruction.Role.GENERAL);
        assertTrue(memory.index().isEmpty());
        assertEquals(0, memory.displacement());
        assertEquals(Aarch64Instruction.Addressing.OFFSET, memory.addressing());
        assertFalse(memory.writeback());
    }

    private static void assertAndLogSafeProvisionalCredCandidates(
            CodeMemberRelationReport report) {
        assertEquals("R2-G5e relation count", 1, report.relations().size());
        CodeMemberRelationResult relation = report.relations().get(0);
        assertEquals(CodeRelationTerminal.PARTIAL, report.terminal());
        assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status());
        assertFalse(relation.usable());
        assertTrue("R2-G5e candidate bound", relation.candidates().size() <= 4);
        assertEquals("R2-G5e fixed candidate count", 2, relation.candidates().size());
        ArrayList<CodeMemberRelationCandidate> candidates =
                new ArrayList<>(relation.candidates());
        candidates.sort((left, right) -> Long.compareUnsigned(
                left.byteOffset().toBits(), right.byteOffset().toBits()));
        assertEquals("R2-G5e first fixed candidate", 2072L,
                candidates.get(0).byteOffset().toBits());
        assertEquals("R2-G5e second fixed candidate", 2080L,
                candidates.get(1).byteOffset().toBits());
        for (CodeMemberRelationCandidate candidate : candidates) {
            assertEquals(CodeSemanticConfidence.LOW, candidate.semanticConfidence());
            assertEquals(CodeRelationVerification.CODE_INFERRED, candidate.verification());
            CodeNumericProof proof = candidate.numericProof();
            assertFalse(proof.taskBaseProven());
            assertTrue(proof.displacementConsistent());
            assertFalse(proof.rangeComplete());
            assertFalse(proof.cfgComplete());
            assertTrue("R2-G5e corroborating-site bound",
                    proof.corroboratingSites().size() <= 8);
            ArrayList<String> corroboratingSites =
                    new ArrayList<>(proof.corroboratingSites());
            corroboratingSites.sort(String::compareTo);
            assertTrue("R2-G5e observation bound", candidate.observations().size() <= 8);
            assertEquals(3, candidate.observations().size());
            assertEquals(3, candidate.observations().stream()
                    .map(observation -> observation.imageOffset().toBits()).distinct().count());
            String candidateOffset = Long.toUnsignedString(candidate.byteOffset().toBits());
            Log.i(R2G3_TAG, "revision=R2-G5e kind=candidate member="
                    + candidate.memberLabel() + " byteOffset=" + candidateOffset
                    + " accessShape=" + candidate.accessShape()
                    + " confidence=" + candidate.semanticConfidence()
                    + " verification=" + candidate.verification()
                    + " taskBaseProven=" + proof.taskBaseProven()
                    + " displacementConsistent=" + proof.displacementConsistent()
                    + " rangeComplete=" + proof.rangeComplete()
                    + " cfgComplete=" + proof.cfgComplete()
                    + " corroboratingSites=" + String.join(",", corroboratingSites)
                    + " observations=" + candidate.observations().size());

            ArrayList<CodeAccessObservation> observations =
                    new ArrayList<>(candidate.observations());
            observations.sort(Comparator.comparing(CodeAccessObservation::siteRole)
                    .thenComparing((left, right) -> Long.compareUnsigned(
                            left.textRelativePc().toBits(), right.textRelativePc().toBits())));
            for (CodeAccessObservation observation : observations) {
                long functionStart = fixedFunctionStart(observation.functionName());
                long functionEnd = fixedFunctionEnd(observation.functionName());
                long pc = observation.textRelativePc().toBits();
                assertTrue("R2-G5e observation PC outside fixed window",
                        Long.compareUnsigned(pc, functionStart) >= 0
                                && Long.compareUnsigned(pc, functionEnd) < 0);
                Log.i(R2G3_TAG, "revision=R2-G5e kind=observation candidateOffset="
                        + candidateOffset + " function=" + observation.functionName()
                        + " siteRole=" + observation.siteRole()
                        + " direction=" + observation.direction()
                        + " accessRole=" + observation.accessRole()
                        + " relativePc=0x" + Long.toUnsignedString(pc - functionStart, 16)
                        + " imageOffset="
                        + Long.toUnsignedString(observation.imageOffset().toBits())
                        + " width=" + observation.accessWidthBytes()
                        + " displacement=" + observation.effectiveDisplacement());
            }
        }
    }

    private static long fixedFunctionStart(String functionName) {
        if ("prepare_creds".equals(functionName)) return 0xe1e9cL;
        if ("commit_creds".equals(functionName)) return 0xe2444L;
        throw new AssertionError("R2-G5e unknown observation function");
    }

    private static long fixedFunctionEnd(String functionName) {
        if ("prepare_creds".equals(functionName)) return 0xe2198L;
        if ("commit_creds".equals(functionName)) return 0xe274cL;
        throw new AssertionError("R2-G5e unknown observation function");
    }

    private static void assertG1CommitCredsParity(ArtifactSource source) {
        long start = 0xe2444L;
        long end = 0xe274cL;
        Map<Long, Aarch64Instruction> sites = new HashMap<>();
        ExtractionOutcome<CodeScanSummary> outcome = AndroidKernelExtractors.scanCode(
                new CodeInput.Arm64Image(source, UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end)), record -> {
                    if (!(record instanceof KernelRecord.CodeWord word)) return;
                    long offset = word.record().textRelativePc().toBits() - start;
                    if (!isG1Site(offset)) return;
                    assertTrue("R2-G1 site must be publicly typed",
                            word.record().decode() instanceof CodeWordRecord.Decode.Recognized);
                    Aarch64Instruction instruction =
                            ((CodeWordRecord.Decode.Recognized) word.record().decode()).instruction();
                    assertEquals("R2-G1 site PC mismatch", word.record().textRelativePc(),
                            instruction.pc());
                    assertTrue("R2-G1 site delivered twice", sites.put(offset, instruction) == null);
                });
        assertTrue("R2-G1 public code scan did not complete",
                outcome instanceof ExtractionOutcome.Completed<CodeScanSummary>);
        CodeScanSummary summary = ((ExtractionOutcome.Completed<CodeScanSummary>) outcome).report();
        assertTrue("R2-G1 public code scan lost raw coverage", summary.rawCoverageComplete());
        assertEquals("R2-G1 fixed site count", 12, sites.size());

        assertEmpty(sites, 0x0, Aarch64Instruction.Mnemonic.PACIASP);
        assertImmediate(sites, 0x100, Aarch64Instruction.Mnemonic.DMB, 0, 15);
        assertLdp(sites, 0x25c, Aarch64Instruction.Addressing.OFFSET, false);
        assertLdp(sites, 0x264, Aarch64Instruction.Addressing.POST_INDEX, true);
        assertEmpty(sites, 0x268, Aarch64Instruction.Mnemonic.AUTIASP);
        assertImmediate(sites, 0x270, Aarch64Instruction.Mnemonic.BRK, 0, 0xffff);
        assertImmediate(sites, 0x274, Aarch64Instruction.Mnemonic.BRK, 0, 0xffff);
        assertPrfm(sites, 0x28c);
        assertLdxr(sites, 0x290);
        assertStxr(sites, 0x298);
        assertPrfm(sites, 0x2a8);
        assertLdxr(sites, 0x2ac);
    }

    private static boolean isG1Site(long offset) {
        return offset == 0x0 || offset == 0x100 || offset == 0x25c || offset == 0x264
                || offset == 0x268 || offset == 0x270 || offset == 0x274
                || offset == 0x28c || offset == 0x290 || offset == 0x298
                || offset == 0x2a8 || offset == 0x2ac;
    }

    private static Aarch64Instruction site(Map<Long, Aarch64Instruction> sites, long offset,
            Aarch64Instruction.Mnemonic mnemonic, int operands) {
        Aarch64Instruction instruction = sites.get(offset);
        assertNotNull("R2-G1 fixed site missing", instruction);
        assertEquals("R2-G1 mnemonic mismatch", mnemonic, instruction.mnemonic());
        assertEquals("R2-G1 operand count mismatch", operands, instruction.operands().size());
        return instruction;
    }

    private static void assertEmpty(Map<Long, Aarch64Instruction> sites, long offset,
            Aarch64Instruction.Mnemonic mnemonic) {
        site(sites, offset, mnemonic, 0);
    }

    private static void assertImmediate(Map<Long, Aarch64Instruction> sites, long offset,
            Aarch64Instruction.Mnemonic mnemonic, long minimum, long maximum) {
        Aarch64Instruction instruction = site(sites, offset, mnemonic, 1);
        assertTrue("R2-G1 immediate operand missing",
                instruction.operands().get(0) instanceof Aarch64Instruction.Immediate);
        long value = ((Aarch64Instruction.Immediate) instruction.operands().get(0)).value();
        assertTrue("R2-G1 immediate outside architectural field", value >= minimum && value <= maximum);
    }

    private static void assertPrfm(Map<Long, Aarch64Instruction> sites, long offset) {
        Aarch64Instruction instruction = site(sites, offset, Aarch64Instruction.Mnemonic.PRFM, 2);
        assertTrue("R2-G1 PRFM option missing",
                instruction.operands().get(0) instanceof Aarch64Instruction.Immediate option
                        && option.value() >= 0 && option.value() <= 31);
        assertMemory(instruction.operands().get(1), Aarch64Instruction.Addressing.OFFSET,
                false, 0L);
    }

    private static void assertLdxr(Map<Long, Aarch64Instruction> sites, long offset) {
        Aarch64Instruction instruction = site(sites, offset, Aarch64Instruction.Mnemonic.LDXR, 2);
        assertValueRegister(instruction.operands().get(0), Aarch64Instruction.Width.X64);
        assertMemory(instruction.operands().get(1), Aarch64Instruction.Addressing.OFFSET,
                false, 0L);
    }

    private static void assertStxr(Map<Long, Aarch64Instruction> sites, long offset) {
        Aarch64Instruction instruction = site(sites, offset, Aarch64Instruction.Mnemonic.STXR, 3);
        assertValueRegister(instruction.operands().get(0), Aarch64Instruction.Width.W32);
        assertValueRegister(instruction.operands().get(1), Aarch64Instruction.Width.X64);
        assertMemory(instruction.operands().get(2), Aarch64Instruction.Addressing.OFFSET,
                false, 0L);
    }

    private static void assertLdp(Map<Long, Aarch64Instruction> sites, long offset,
            Aarch64Instruction.Addressing addressing, boolean writeback) {
        Aarch64Instruction instruction = site(sites, offset, Aarch64Instruction.Mnemonic.LDP, 3);
        assertValueRegister(instruction.operands().get(0), Aarch64Instruction.Width.X64);
        assertValueRegister(instruction.operands().get(1), Aarch64Instruction.Width.X64);
        assertMemory(instruction.operands().get(2), addressing, writeback, null);
    }

    private static void assertValueRegister(Aarch64Instruction.Operand operand,
            Aarch64Instruction.Width width) {
        assertTrue("R2-G1 value register missing", operand instanceof Aarch64Instruction.Register);
        Aarch64Instruction.Register register = (Aarch64Instruction.Register) operand;
        assertEquals("R2-G1 register width mismatch", width, register.width());
        assertTrue("R2-G1 register role mismatch",
                register.role() != Aarch64Instruction.Role.STACK_POINTER);
        assertEquals(Aarch64Instruction.Shift.none(), register.shift());
        assertEquals(Aarch64Instruction.Extend.none(), register.extend());
    }

    private static void assertMemory(Aarch64Instruction.Operand operand,
            Aarch64Instruction.Addressing addressing, boolean writeback, Long displacement) {
        assertTrue("R2-G1 memory operand missing", operand instanceof Aarch64Instruction.Memory);
        Aarch64Instruction.Memory memory = (Aarch64Instruction.Memory) operand;
        assertEquals(Aarch64Instruction.Width.X64, memory.base().width());
        assertTrue(memory.base().role() != Aarch64Instruction.Role.ZERO);
        assertTrue(memory.index().isEmpty());
        assertEquals(addressing, memory.addressing());
        assertEquals(writeback, memory.writeback());
        if (displacement != null) assertEquals(displacement.longValue(), memory.displacement());
    }

    private static String sha256(File input) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        try (FileInputStream stream = new FileInputStream(input)) {
            for (int count; (count = stream.read(buffer)) != -1; )
                digest.update(buffer, 0, count);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest.digest()) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }

    private static String outcomeSummary(CodeMemberRelationReport report) {
        CodeMemberRelationResult relation = report.relations().get(0);
        return "outcome=COMPLETED terminal=" + report.terminal()
                + " status=" + relation.status() + " usable=" + relation.usable()
                + " candidates=" + relation.candidates().size()
                + " diagnosticCount=" + relation.diagnostics().size()
                + " diagnosticLimit=16 truncationRisk=" + (relation.diagnostics().size() == 16);
    }
}
