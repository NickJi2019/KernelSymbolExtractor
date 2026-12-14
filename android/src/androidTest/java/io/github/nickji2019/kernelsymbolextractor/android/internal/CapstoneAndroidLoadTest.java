package io.github.nickji2019.kernelsymbolextractor.android.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.CodeDecoderProjection;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.File;
import java.io.RandomAccessFile;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import android.app.Instrumentation;
import android.os.ParcelFileDescriptor;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class CapstoneAndroidLoadTest {
    private static final String SONY_BOOT_SHA256 =
            "18003a5b5a371c7fdeab3a578f7240149139a62461cdd83f264894d2330d57d1";
    private static final long SONY_TEXT_IMAGE_OFFSET = 0L;
    private static final String MONDRIAN_BOOT_SHA256 =
            "9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713";
    private static final String MONDRIAN_KALLSYMS_SHA256 =
            "624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2";

    @Test public void sonyBootExtractsCredWithPackagedCapstone() throws Exception {
        android.os.Bundle arguments = InstrumentationRegistry.getArguments();
        String runId = requireArgument(arguments, "kseRunId");
        String fixturePath = requireArgument(arguments, "kseFixturePath");
        String fixtureSha = requireArgument(arguments, "fixtureSha256");
        String serial = requireArgument(arguments, "kseSerial");
        String avd = requireArgument(arguments, "kseAvdName");
        String aarSha = requireArgument(arguments, "kseLibraryArtifactSha256");
        String apkSha = requireArgument(arguments, "kseInstrumentationApkSha256");
        assertTrue("fixture must be staged under its run id",
                fixturePath.startsWith("/data/local/tmp/kse-code-cred-" + runId + "/"));
        assertEquals(SONY_BOOT_SHA256, fixtureSha);
        File boot = null;
        try {
            boot = copyStagedFixture(InstrumentationRegistry.getInstrumentation(), fixturePath, runId);
            assertEquals("device boot hash differs from independent source", fixtureSha, sha256(boot));
            System.out.println("KSE_CODE_CRED_START run_id=" + runId + " serial=" + serial +
                    " avd=" + avd + " fixture_sha256=" + fixtureSha + " aar_sha256=" + aarSha +
                    " instrumentation_apk_sha256=" + apkSha);
            ArtifactSource source = fileSource(boot);
            PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
            assertTrue("boot preparation failed: " + preparation,
                    preparation instanceof PreparationOutcome.Ready);
            PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources();
            try {
                Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
                CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                        java.util.Set.of(CodeMemberRelationId.CRED), List.of(), List.of(), null);
                ExtractionOutcome<CodeMemberRelationReport> outcome =
                        AndroidKernelExtractors.analyzeCodeMemberRelations(image, query);
                assertTrue("Sony CRED extraction failed: " + outcome,
                        outcome instanceof ExtractionOutcome.Completed<?>);
                CodeMemberRelationReport report =
                        ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
                CodeMemberRelationResult relation = report.relations().get(0);
                System.out.println("KSE_CODE_CRED_RESULT terminal=" + report.terminal() +
                        " status=" + relation.status() + " usable=" + relation.usable() +
                        " diagnostics=" + relation.diagnostics());
                assertEquals(CodeRelationTerminal.COMPLETE, report.terminal());
                assertEquals(CodeRelationStatus.MATCH, relation.status());
                assertTrue(relation.usable());
                CodeMemberRelationCandidate candidate = relation.candidates().get(0);
                assertEquals("independent byte oracle comparison after extraction",
                        0x780L, candidate.byteOffset().toBits());
                assertEquals(CodeSemanticConfidence.HIGH, candidate.semanticConfidence());
                assertTrue(candidate.numericProof().taskBaseProven());
                assertTrue(candidate.numericProof().displacementConsistent());
                assertTrue(candidate.numericProof().rangeComplete());
                assertTrue(candidate.numericProof().cfgComplete());
                assertEquals(java.util.Set.of("commit_creds", "prepare_creds"),
                        candidate.observations().stream().map(CodeAccessObservation::functionName)
                                .collect(java.util.stream.Collectors.toSet()));
                assertTrue(candidate.observations().stream().anyMatch(observation ->
                        observation.functionName().equals("commit_creds") &&
                                observation.direction() == CodeAccessObservation.Direction.WRITE &&
                                observation.instructionChain().stream().anyMatch(instruction ->
                                        instruction.mnemonic() == Aarch64Instruction.Mnemonic.STLR)));
                assertTrue(candidate.observations().stream().allMatch(observation ->
                        observation.instructionChain().stream().anyMatch(instruction ->
                                instruction.mnemonic() == Aarch64Instruction.Mnemonic.MRS &&
                                        instruction.operands().stream().anyMatch(operand ->
                                                operand instanceof Aarch64Instruction.SystemRegister system &&
                                                        system.name() == Aarch64Instruction.SystemRegisterName.SP_EL0))));
            } finally {
                owner.close();
            }
        } finally {
            if (boot != null) assertTrue("private staged fixture was not removed", boot.delete());
        }
    }

    @Test public void sonySameImageDiagnosticCensusOnDevice() throws Exception {
        android.os.Bundle arguments = InstrumentationRegistry.getArguments();
        String runId = requireArgument(arguments, "kseRunId");
        String fixturePath = requireArgument(arguments, "kseFixturePath");
        String fixtureSha = requireArgument(arguments, "fixtureSha256");
        String serial = arguments.getString("kseSerial");
        String avd = requireArgument(arguments, "kseAvdName");
        String hostModel = arguments.getString("kseHostModel");
        String hostApiText = arguments.getString("kseHostApi");
        String aarSha = requireArgument(arguments, "kseLibraryArtifactSha256");
        String apkSha = requireArgument(arguments, "kseInstrumentationApkSha256");
        assertTrue("fixture must be staged under its run id",
                fixturePath.startsWith("/data/local/tmp/kse-code-cred-" + runId + "/"));
        assertEquals(SONY_BOOT_SHA256, fixtureSha);

        org.junit.Assume.assumeTrue("host-selected device serial missing; diagnostic NOT_RUN",
                serial != null && !serial.isBlank());
        org.junit.Assume.assumeTrue("host model missing; diagnostic NOT_RUN",
                hostModel != null && !hostModel.isBlank());
        org.junit.Assume.assumeTrue("host SDK missing; diagnostic NOT_RUN",
                hostApiText != null && !hostApiText.isBlank());
        int hostApi;
        try {
            hostApi = Integer.parseInt(hostApiText);
        } catch (NumberFormatException invalidHostApi) {
            org.junit.Assume.assumeTrue("host SDK invalid; diagnostic NOT_RUN", false);
            return;
        }
        org.junit.Assume.assumeTrue("host SDK invalid; diagnostic NOT_RUN", hostApi > 0);

        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        String runtimeSerial;
        try {
            runtimeSerial = uiAutomationProperty(instrumentation, "ro.serialno");
        } catch (Exception propertyReadFailed) {
            org.junit.Assume.assumeTrue("runtime serial unreadable through UiAutomation; diagnostic NOT_RUN (" +
                    propertyReadFailed.getClass().getSimpleName() + ")", false);
            return;
        }
        String runtimeModel = android.os.Build.MODEL;
        int runtimeApi = android.os.Build.VERSION.SDK_INT;
        org.junit.Assume.assumeTrue("runtime serial missing; diagnostic NOT_RUN", !runtimeSerial.isBlank());
        org.junit.Assume.assumeTrue("runtime model missing; diagnostic NOT_RUN",
                runtimeModel != null && !runtimeModel.isBlank());
        org.junit.Assume.assumeTrue("runtime SDK missing; diagnostic NOT_RUN", runtimeApi > 0);
        org.junit.Assume.assumeTrue("runtime serial differs from host-selected device; diagnostic NOT_RUN; expected=" +
                serial + " actual=" + runtimeSerial, serial.equals(runtimeSerial));
        org.junit.Assume.assumeTrue("runtime model differs from host adb property; diagnostic NOT_RUN; expected=" +
                hostModel + " actual=" + runtimeModel, hostModel.equals(runtimeModel));
        org.junit.Assume.assumeTrue("runtime SDK differs from host adb property; diagnostic NOT_RUN; expected=" +
                hostApi + " actual=" + runtimeApi, hostApi == runtimeApi);

        File boot = null;
        String resultLine = null;
        List<String> windowLines = List.of();
        String symbolLine = null;
        try {
            boot = copyStagedFixture(instrumentation, fixturePath, runId);
            assertEquals("device boot hash differs from independent source", fixtureSha, sha256(boot));
            ArtifactSource source = fileSource(boot);
            PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
            assertTrue("boot preparation failed: " + preparation,
                    preparation instanceof PreparationOutcome.Ready);
            PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources();
            try {
                Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
                assertTrue("prepared Image did not retain the selected boot root",
                        image.origin().root() == source);
                assertExactImageMapping(image);

                SymbolFilter functionFilter = new SymbolFilter(
                        Optional.of(SymbolCategory.FUNCTION), Optional.empty());
                SymbolScan textScan = scanSymbols(image,
                        new SymbolSelection.ExactName("_text", SymbolFilter.any()));
                SymbolRecord text = exactlyOneSymbol(textScan, "_text");
                assertSymbolSource(image, source, textScan, textScan.matches().get(0), text);
                assertEquals(AddressSpace.STATIC_VIRTUAL, text.addressSpace());

                SymbolRecord commit = functionSymbol(image, source, "commit_creds", functionFilter);
                SymbolRecord prepare = functionSymbol(image, source, "prepare_creds", functionFilter);
                SymbolRecord commitCeiling = afterFunction(image, source, commit, functionFilter);
                SymbolRecord prepareCeiling = afterFunction(image, source, prepare, functionFilter);

                Aarch64Decoder.OpenResult open = CapstoneAarch64Decoder.open();
                CapstoneAarch64Decoder decoder = (CapstoneAarch64Decoder) assertInstanceOf(
                        Aarch64Decoder.OpenResult.Ready.class, open).decoder();
                try {
                    assertPaciaspKnownEdgeCases(decoder);
                    CensusResult commitCensus = linearCensus(image, decoder, text.address(),
                            commit, commitCeiling, "commit_creds");
                    CensusResult prepareCensus = linearCensus(image, decoder, text.address(),
                            prepare, prepareCeiling, "prepare_creds");
                    KnownEdgeStats commitEdges = knownEdgeCensus(image, decoder, text.address(),
                            commit, commitCeiling, commitCensus.classifications());
                    KnownEdgeStats prepareEdges = knownEdgeCensus(image, decoder, text.address(),
                            prepare, prepareCeiling, prepareCensus.classifications());
                    windowLines = List.of(formatWindow("commit_creds", commitCensus.stats(), commitEdges),
                            formatWindow("prepare_creds", prepareCensus.stats(), prepareEdges));
                    symbolLine = "KSE_CODE_DIAGNOSTIC_SYMBOLS text_va=0x" + hex(text.address().toBits()) +
                            " text_image_offset=0x" + hex(SONY_TEXT_IMAGE_OFFSET) +
                            " text_image_offset_basis=caller_assertion" +
                            " image_bytes=" + image.size() +
                            " commit_entry_va=0x" + hex(commit.address().toBits()) +
                            " commit_ceiling_va=0x" + hex(commitCeiling.address().toBits()) +
                            " prepare_entry_va=0x" + hex(prepare.address().toBits()) +
                            " prepare_ceiling_va=0x" + hex(prepareCeiling.address().toBits());

                    CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0),
                            java.util.Set.of(CodeMemberRelationId.CRED), List.of(), List.of(), null);
                    ExtractionOutcome<CodeMemberRelationReport> outcome =
                            AndroidKernelExtractors.analyzeCodeMemberRelations(image, query);
                    assertTrue("CRED facade did not complete; outcome=" + outcome.getClass().getSimpleName(),
                            outcome instanceof ExtractionOutcome.Completed<?>);
                    CodeMemberRelationReport report =
                            ((ExtractionOutcome.Completed<CodeMemberRelationReport>) outcome).report();
                    assertEquals(CodeRelationTerminal.PARTIAL, report.terminal());
                    CodeMemberRelationResult relation = report.relations().get(0);
                    assertEquals(CodeRelationStatus.INSUFFICIENT_EVIDENCE, relation.status());
                    assertTrue(!relation.usable());
                    assertTrue(relation.candidates().isEmpty());
                    resultLine = "KSE_CODE_DIAGNOSTIC_RESULT run_id=" + runId +
                            " serial=" + runtimeSerial + " model=" + runtimeModel +
                            " sdk=" + runtimeApi + " avd=" + avd + " fixture_sha256=" + fixtureSha +
                            " aar_sha256=" + aarSha + " instrumentation_apk_sha256=" + apkSha +
                            " terminal=" + report.terminal() + " status=" + relation.status() +
                            " usable=" + relation.usable() +
                            " diagnostics=" + safeDiagnosticSummary(relation.diagnostics());
                } finally {
                    assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
                }
            } finally {
                owner.close();
            }
        } finally {
            if (boot != null) assertTrue("private staged fixture was not removed", boot.delete());
        }
        System.out.println(symbolLine);
        for (String line : windowLines) System.out.println(line);
        System.out.println(resultLine);
    }

    @Test public void mondrianMmCacheCallerFrontierOnDevice() throws Exception {
        android.os.Bundle arguments = InstrumentationRegistry.getArguments();
        String runId = requireArgument(arguments, "kseRunId");
        String bootPath = requireArgument(arguments, "kseFixturePath");
        String bootSha = requireArgument(arguments, "fixtureSha256");
        String snapshotPath = requireArgument(arguments, "kseSnapshotPath");
        String snapshotSha = requireArgument(arguments, "snapshotSha256");
        String serial = requireArgument(arguments, "kseSerial");
        String hostModel = requireArgument(arguments, "kseHostModel");
        int hostApi = Integer.parseInt(requireArgument(arguments, "kseHostApi"));
        String aarSha = requireArgument(arguments, "kseLibraryArtifactSha256");
        String apkSha = requireArgument(arguments, "kseInstrumentationApkSha256");
        assertEquals(MONDRIAN_BOOT_SHA256, bootSha);
        assertEquals(MONDRIAN_KALLSYMS_SHA256, snapshotSha);
        String stagingRoot = "/data/local/tmp/kse-code-stride-" + runId + "/";
        assertEquals("boot path must be the exact run-scoped fixture", stagingRoot + "mondrian-boot.img",
                bootPath);
        assertEquals("snapshot path must be the exact run-scoped fixture", stagingRoot + "mondrian-kallsyms.txt",
                snapshotPath);

        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        String runtimeSerial = uiAutomationProperty(instrumentation, "ro.serialno");
        String runtimeModel = android.os.Build.MODEL;
        int runtimeApi = android.os.Build.VERSION.SDK_INT;
        assertEquals("runtime serial differs from selected Mondrian", serial, runtimeSerial);
        assertEquals("runtime model differs from selected Mondrian", hostModel, runtimeModel);
        assertEquals("runtime SDK differs from selected Mondrian", hostApi, runtimeApi);

        File boot = null;
        File snapshot = null;
        try {
            boot = copyStagedInput(instrumentation, bootPath, runId, "kse-code-stride-", ".img");
            snapshot = copyStagedInput(instrumentation, snapshotPath, runId,
                    "kse-code-stride-kallsyms-", ".txt");
            assertEquals("staged boot hash mismatch", bootSha, sha256(boot));
            assertEquals("staged symbol snapshot hash mismatch", snapshotSha, sha256(snapshot));

            ArtifactSource source = fileSource(boot);
            PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
            assertTrue("Mondrian boot preparation failed: " + preparation,
                    preparation instanceof PreparationOutcome.Ready);
            PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources();
            try {
                Arm64Image image = assertInstanceOf(Arm64Image.class, owner.resources().get(0));
                assertTrue("prepared Image did not retain selected boot root",
                        image.origin().root() == source);
                long textImageOffset = 0L;
                assertExactImageMapping(image, textImageOffset);

                SymbolFilter functions = new SymbolFilter(
                        Optional.of(SymbolCategory.FUNCTION), Optional.empty());
                SymbolScan textScan = scanSymbols(image,
                        new SymbolSelection.ExactName("_text", functions));
                SymbolScan mmScan = scanSymbols(image,
                        new SymbolSelection.ExactName("mm_cache_init", functions));
                SymbolScan cacheScan = scanSymbols(image,
                        new SymbolSelection.ExactName("kmem_cache_create_usercopy", functions));
                SymbolRecord text = exactlyOneSymbol(textScan, "_text");
                SymbolRecord mmInit = exactlyOneSymbol(mmScan, "mm_cache_init");
                SymbolRecord cacheCreate = exactlyOneSymbol(cacheScan, "kmem_cache_create_usercopy");
                SymbolRecord mmCeiling = afterFunction(image, source, mmInit, functions);
                for (SymbolScan scan : List.of(textScan, mmScan, cacheScan)) {
                    for (KernelRecord.SymbolMatch match : scan.matches())
                        assertSymbolSource(image, source, scan, match, match.record());
                }
                assertEquals(AddressSpace.STATIC_VIRTUAL, text.addressSpace());
                assertEquals(AddressSpace.STATIC_VIRTUAL, mmInit.addressSpace());
                assertEquals(AddressSpace.STATIC_VIRTUAL, cacheCreate.addressSpace());

                Map<String, List<Long>> snapshotSymbols = readProcSymbols(snapshot,
                        Set.of("_text", "mm_cache_init", "kmem_cache_create_usercopy"));
                assertEquals("_text same-device snapshot count", 1,
                        snapshotSymbols.getOrDefault("_text", List.of()).size());
                assertEquals("mm_cache_init same-device snapshot count", 1,
                        snapshotSymbols.getOrDefault("mm_cache_init", List.of()).size());
                assertEquals("kmem_cache_create_usercopy same-device snapshot count", 1,
                        snapshotSymbols.getOrDefault("kmem_cache_create_usercopy", List.of()).size());
                long imageMmOffset = checkedRelativeAddress(mmInit.address().toBits(), text.address().toBits());
                long imageCacheOffset = checkedRelativeAddress(
                        cacheCreate.address().toBits(), text.address().toBits());
                long snapshotText = snapshotSymbols.get("_text").get(0).longValue();
                long snapshotMmOffset = checkedRelativeAddress(
                        snapshotSymbols.get("mm_cache_init").get(0).longValue(), snapshotText);
                long snapshotCacheOffset = checkedRelativeAddress(
                        snapshotSymbols.get("kmem_cache_create_usercopy").get(0).longValue(), snapshotText);
                assertEquals("mm_cache_init Image/snapshot text-relative offset mismatch",
                        imageMmOffset, snapshotMmOffset);
                assertEquals("kmem_cache_create_usercopy Image/snapshot text-relative offset mismatch",
                        imageCacheOffset, snapshotCacheOffset);

                long startPc = textRelativePc(text.address(), mmInit.address(), image.size(), false);
                long nextFunctionPc = textRelativePc(text.address(),
                        mmCeiling.address(), image.size(), true);
                long endPc = Math.min(nextFunctionPc, Math.addExact(startPc, 0x2000L));
                assertTrue("mm_cache_init window is empty", Long.compareUnsigned(endPc, startPc) > 0);
                long imageStart = Math.addExact(textImageOffset, startPc);
                long imageEnd = Math.addExact(textImageOffset, endPc);
                assertTrue("caller-selected mapping is outside exact prepared mapping",
                        exactMappingCovers(image, imageStart, imageEnd));
                assertEquals("AArch64 caller PC alignment", 0L, imageStart & 3L);
                assertEquals("AArch64 caller end alignment", 0L, imageEnd & 3L);

                Aarch64Decoder.OpenResult opened = CapstoneAarch64Decoder.open();
                CapstoneAarch64Decoder decoder = (CapstoneAarch64Decoder) assertInstanceOf(
                        Aarch64Decoder.OpenResult.Ready.class, opened).decoder();
                try {
                    ArrayList<StrideWord> words = new ArrayList<>();
                    long typed = 0, other = 0, undecoded = 0, failed = 0;
                    long branches = 0, conditionalBranches = 0, indirectControl = 0, returns = 0;
                    ArrayList<Long> pcSamples = new ArrayList<>();
                    for (long pc = startPc; Long.compareUnsigned(pc, endPc) < 0; pc = Math.addExact(pc, 4L)) {
                        long imageOffset = Math.addExact(textImageOffset, pc);
                        int word = readWord(image, imageOffset);
                        Aarch64Decoder.Step step = decoder.decodeOne(word, pc);
                        Aarch64Instruction instruction = null;
                        String kind;
                        if (step instanceof Aarch64Decoder.Step.Failed) {
                            failed++;
                            kind = "failed";
                        } else {
                            CodeWordRecord.Decode projected = CodeDecoderProjection.project(
                                    word, pc, imageOffset, step).decode();
                            if (projected instanceof CodeWordRecord.Decode.Recognized recognized) {
                                typed++;
                                instruction = recognized.instruction();
                                kind = "typed";
                                Aarch64Instruction.Mnemonic mnemonic = instruction.mnemonic();
                                if (mnemonic == Aarch64Instruction.Mnemonic.B ||
                                        mnemonic == Aarch64Instruction.Mnemonic.B_COND ||
                                        mnemonic == Aarch64Instruction.Mnemonic.CBZ ||
                                        mnemonic == Aarch64Instruction.Mnemonic.CBNZ ||
                                        mnemonic == Aarch64Instruction.Mnemonic.TBZ ||
                                        mnemonic == Aarch64Instruction.Mnemonic.TBNZ) branches++;
                                if (mnemonic == Aarch64Instruction.Mnemonic.B_COND ||
                                        mnemonic == Aarch64Instruction.Mnemonic.CBZ ||
                                        mnemonic == Aarch64Instruction.Mnemonic.CBNZ ||
                                        mnemonic == Aarch64Instruction.Mnemonic.TBZ ||
                                        mnemonic == Aarch64Instruction.Mnemonic.TBNZ) conditionalBranches++;
                                if (mnemonic == Aarch64Instruction.Mnemonic.BR ||
                                        mnemonic == Aarch64Instruction.Mnemonic.BLR) indirectControl++;
                                if (mnemonic == Aarch64Instruction.Mnemonic.RET) returns++;
                            } else if (projected instanceof CodeWordRecord.Decode.Other) {
                                other++;
                                kind = "other";
                            } else {
                                undecoded++;
                                kind = "undecoded";
                            }
                        }
                        words.add(new StrideWord(pc, kind, instruction, word));
                        if (!kind.equals("typed") && pcSamples.size() < 8) pcSamples.add(pc);
                    }
                    ArrayList<StrideCall> matchedCalls = new ArrayList<>();
                    long typedBlCount = 0, otherInImageBlTargets = 0;
                    long outOfWindowBlTargets = 0, unresolvedBlTargets = 0;
                    for (int index = 0; index < words.size(); index++) {
                        Aarch64Instruction instruction = words.get(index).instruction();
                        if (instruction == null || instruction.mnemonic() != Aarch64Instruction.Mnemonic.BL)
                            continue;
                        typedBlCount++;
                        Optional<Long> target = instruction.operands().stream()
                                .filter(Aarch64Instruction.PcTarget.class::isInstance)
                                .map(Aarch64Instruction.PcTarget.class::cast)
                                .map(value -> value.address().toBits()).findFirst();
                        if (target.isEmpty()) {
                            unresolvedBlTargets++;
                        } else if (target.get() == imageCacheOffset) {
                            matchedCalls.add(new StrideCall(instruction.pc().toBits(), target.get(), index));
                        } else if ((target.get() & 3L) == 0 &&
                                Long.compareUnsigned(target.get(), image.size()) < 0) {
                            otherInImageBlTargets++;
                        } else {
                            outOfWindowBlTargets++;
                        }
                    }
                    ArrayList<String> callLines = new ArrayList<>();
                    for (StrideCall call : matchedCalls) {
                        ArgumentFrontier argument = traceArgumentX1(words, call.index());
                        callLines.add("KSE_MONDRIAN_STRIDE_CALL pc=0x" + hex(call.pc()) +
                                " target=0x" + hex(call.target()) +
                                " argument_x1_producer_pc=" +
                                (argument.producerPc() == null ? "none" : "0x" + hex(argument.producerPc())) +
                                " producer_class=" + argument.producerClass() +
                                " constant_proved=" + argument.constantProved() +
                                " frontier=" + argument.frontier());
                    }
                    String identityLine = "KSE_MOND_STRIDE_IDENTITY run_id=" + runId +
                            " serial=" + runtimeSerial + " model=" + runtimeModel + " sdk=" + runtimeApi +
                            " boot_sha256=" + bootSha + " kallsyms_sha256=" + snapshotSha +
                            " aar_sha256=" + aarSha + " instrumentation_apk_sha256=" + apkSha +
                            " decoder=packaged_android_jni_capstone_5.0";
                    String symbolsLine = "KSE_MOND_STRIDE_SYMBOLS text_va=0x" + hex(text.address().toBits()) +
                            " mm_cache_init_pc=0x" + hex(imageMmOffset) +
                            " mm_cache_init_occurrences=" + mmScan.matches().size() +
                            " after_symbol=" + mmCeiling.name() +
                            " after_symbol_pc=0x" + hex(nextFunctionPc) +
                            " kmem_cache_create_usercopy_pc=0x" + hex(imageCacheOffset) +
                            " kmem_cache_create_usercopy_occurrences=" + cacheScan.matches().size() +
                            " snapshot_mm_cache_init_pc=0x" + hex(snapshotMmOffset) +
                            " snapshot_kmem_cache_create_usercopy_pc=0x" + hex(snapshotCacheOffset) +
                            " snapshot_counts=1,1,1 coordinate_basis=ASSERTED text_image_offset=0x0";
                    String windowLine = "KSE_MOND_STRIDE_WINDOW start_pc=0x" + hex(startPc) +
                            " end_pc=0x" + hex(endPc) + " bytes=" + (endPc - startPc) +
                            " decoded=" + typed + " other=" + other + " undecoded=" + undecoded +
                            " failed=" + failed + " direct_matching_calls=" + matchedCalls.size() +
                            " typed_bl_total=" + typedBlCount +
                            " bl_target_exact_cache=" + matchedCalls.size() +
                            " bl_target_other_in_image=" + otherInImageBlTargets +
                            " bl_target_out_of_window=" + outOfWindowBlTargets +
                            " bl_target_unresolved=" + unresolvedBlTargets +
                            " branches=" + branches + " conditional_branches=" + conditionalBranches +
                            " indirect_control=" + indirectControl + " returns=" + returns +
                            " bounded_frontier_pc_samples=" + pcSamples.stream()
                                    .map(pc -> "0x" + hex(pc)).toList();
                    assertEquals("decoder failures in bounded interval", 0L, failed);
                    System.out.println(identityLine);
                    System.out.println(symbolsLine);
                    System.out.println(windowLine);
                    for (String line : callLines) System.out.println(line);
                    if (matchedCalls.isEmpty()) System.out.println(
                            "KSE_MOND_STRIDE_FRONTIER reason=stride.call_site_unreconstructed");
                    System.out.println("KSE_MOND_STRIDE_SCOPE stride_status=NOT_CLOSED " +
                            "frontier=stride.cache_identity_or_alignment_unproven " +
                            "cache_identity=NOT_CLOSED allocator_alignment=NOT_CLOSED operational_stride=NOT_CLOSED");
                    CodeCallArgumentQuery callQuery = new CodeCallArgumentQuery(
                            UInt64.fromBits(textImageOffset), List.of(
                                    new CodeCallSymbolBinding("TEXT", "_text", text.address(),
                                            SymbolAddressCoordinate.KERNEL_VIRTUAL,
                                            SymbolSource.EMBEDDED_KALLSYMS, true),
                                    new CodeCallSymbolBinding("CALLER", "mm_cache_init", mmInit.address(),
                                            SymbolAddressCoordinate.KERNEL_VIRTUAL,
                                            SymbolSource.EMBEDDED_KALLSYMS, true),
                                    new CodeCallSymbolBinding("TARGET", "kmem_cache_create_usercopy",
                                            cacheCreate.address(), SymbolAddressCoordinate.KERNEL_VIRTUAL,
                                            SymbolSource.EMBEDDED_KALLSYMS, true)),
                            List.of(new CodeCallFunctionWindow("mm_cache_init", mmInit.address(),
                                    mmCeiling.address(), SymbolAddressCoordinate.KERNEL_VIRTUAL)),
                            "same selected prepared Mondrian Image", "mm_cache_init",
                            "kmem_cache_create_usercopy", CodeCallArgumentRegister.X1);
                    ExtractionOutcome<CodeCallArgumentReport> callOutcome =
                            AndroidKernelExtractors.analyzeCodeCallArgument(image, callQuery);
                    assertTrue("public Android call-argument facade failed: " + callOutcome,
                            callOutcome instanceof ExtractionOutcome.Completed<?>);
                    CodeCallArgumentReport callReport =
                            ((ExtractionOutcome.Completed<CodeCallArgumentReport>) callOutcome).report();
                    assertEquals(CodeCallArgumentTerminal.PARTIAL, callReport.terminal());
                    assertEquals(1, callReport.sites().size());
                    CodeCallArgumentSite callSite = callReport.sites().get(0);
                    assertEquals(0x23539c4L, callSite.callPc().toBits());
                    assertEquals(0x440158L, callSite.targetPc().toBits());
                    assertEquals(CodeCallArgumentSiteState.UNRESOLVED, callSite.state());
                    assertEquals(1, callSite.candidates().size());
                    CodeCallArgumentCandidate callCandidate = callSite.candidates().get(0);
                    assertEquals(CodeCallArgumentGrade.SITE_LOCAL_CONSTANT, callCandidate.grade());
                    IndependentCallValue oracle = independentCallValue(image, decoder, textImageOffset,
                            startPc, nextFunctionPc, callSite.callPc().toBits());
                    assertEquals("independent successful typed-decode oracle", oracle.value(),
                            callCandidate.rawValue());
                    assertEquals(List.of(UInt64.fromBits(0x23539acL)), oracle.producers());
                    assertEquals(oracle.producers(), callCandidate.producerPcs());
                    assertTrue(callSite.frontiers().stream().anyMatch(frontier ->
                            frontier.reasonCode().equals("all_paths_unproved")));
                    System.out.println("KSE_MOND_CALL_ARGUMENT_RESULT site_pc=0x" +
                            hex(callSite.callPc().toBits()) + " target_pc=0x" + hex(callSite.targetPc().toBits()) +
                            " producer_pc=0x" + hex(oracle.producers().get(0).toBits()) +
                            " grade=" + callCandidate.grade() + " raw_value=private_checked");
                } finally {
                    assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
                }
            } finally {
                owner.close();
            }
        } finally {
            if (boot != null) assertTrue("private boot copy was not removed", boot.delete());
            if (snapshot != null) assertTrue("private snapshot copy was not removed", snapshot.delete());
        }
    }

    private record StrideWord(long pc, String kind, Aarch64Instruction instruction, int wordBits) {}
    private record StrideCall(long pc, long target, int index) {}
    private record ArgumentFrontier(Long producerPc, String producerClass,
            boolean constantProved, String frontier) {}

    private record IndependentCallValue(UInt64 value, List<UInt64> producers) {}

    /** Separate test oracle: accepts only Capstone-typed move-wide producers and checks their raw encoding. */
    private static IndependentCallValue independentCallValue(Arm64Image image, Aarch64Decoder decoder,
            long mapping, long startPc, long endPc, long callPc) throws Exception {
        ArrayList<StrideWord> words = new ArrayList<>();
        // The independent witness ends at the call whose argument is observed. Instructions
        // after that call are outside this value and may be unrelated/unknown effects.
        for (long pc = startPc; Long.compareUnsigned(pc, callPc) <= 0; pc = Math.addExact(pc, 4L)) {
            int bits = readWord(image, Math.addExact(mapping, pc));
            Aarch64Decoder.Step step = decoder.decodeOne(bits, pc);
            assertTrue("independent oracle decode must succeed", step instanceof Aarch64Decoder.Step.Decoded);
            Aarch64Decoder.Instruction instruction = ((Aarch64Decoder.Step.Decoded) step).instruction();
            CodeWordRecord.Decode projected = CodeDecoderProjection.project(bits, pc,
                    Math.addExact(mapping, pc), step).decode();
            words.add(new StrideWord(pc, "typed", projected instanceof CodeWordRecord.Decode.Recognized hit
                    ? hit.instruction() : null, bits));
        }
        int callIndex = -1;
        for (int i = 0; i < words.size(); i++) if (words.get(i).pc() == callPc) callIndex = i;
        assertTrue("call PC belongs to independently decoded window", callIndex >= 0);
        long knownMask = 0L;
        long value = 0L;
        ArrayList<UInt64> producers = new ArrayList<>();
        for (int i = callIndex - 1; i >= 0; i--) {
            StrideWord entry = words.get(i);
            Aarch64Instruction instruction = entry.instruction();
            if (instruction == null) {
                assertEquals("independent oracle rejects an unknown effect before a full definition",
                        -1L, knownMask);
                break;
            }
            if (instruction.mnemonic() == Aarch64Instruction.Mnemonic.BL ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.BLR ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.B ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.B_COND ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.CBZ ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.CBNZ ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.TBZ ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.TBNZ ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.BR ||
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.RET)
                throw new AssertionError("independent argument oracle encountered a control-flow frontier");
            Aarch64Instruction.Register destination = instruction.operands().stream()
                    .filter(Aarch64Instruction.Register.class::isInstance)
                    .map(Aarch64Instruction.Register.class::cast).findFirst().orElse(null);
            if (destination == null || destination.number() != 1) continue;
            assertTrue("oracle only accepts typed move-wide producers",
                    instruction.mnemonic() == Aarch64Instruction.Mnemonic.MOVZ ||
                            instruction.mnemonic() == Aarch64Instruction.Mnemonic.MOVN ||
                            instruction.mnemonic() == Aarch64Instruction.Mnemonic.MOVK);
            MoveWideEffect raw = classifyMoveWide(entry.wordBits());
            Aarch64Instruction.MoveWideImmediate typed = instruction.operands().stream()
                    .filter(Aarch64Instruction.MoveWideImmediate.class::isInstance)
                    .map(Aarch64Instruction.MoveWideImmediate.class::cast).findFirst().orElseThrow();
            assertEquals("successful typed decode matches encoded producer class",
                    instruction.mnemonic().name(), raw.kind().name());
            assertEquals(destination.number(), raw.destination());
            assertEquals(destination.width() == Aarch64Instruction.Width.W32 ? 32 : 64, raw.width());
            assertEquals(typed.imm16(), raw.immediate());
            assertEquals(typed.shift(), raw.lane());
            long laneMask = 0xffffL << raw.lane();
            long widthMask = raw.width() == 32 ? 0xffff_ffffL : -1L;
            long instValue = switch (raw.kind()) {
                case MOVZ -> ((long) raw.immediate() << raw.lane()) & widthMask;
                case MOVN -> widthMask ^ (((long) raw.immediate() << raw.lane()) & laneMask);
                case MOVK -> ((long) raw.immediate() << raw.lane()) & laneMask;
            };
            long writeMask = raw.kind() == MoveWideKind.MOVK ? laneMask |
                    (raw.width() == 32 ? 0xffff_ffff_0000_0000L : 0L) : -1L;
            long unresolved = writeMask & ~knownMask;
            value = (value & ~unresolved) | (instValue & unresolved);
            knownMask |= writeMask;
            producers.add(UInt64.fromBits(entry.pc()));
            if (knownMask == -1L) {
                java.util.Collections.reverse(producers);
                return new IndependentCallValue(UInt64.fromBits(value), List.copyOf(producers));
            }
        }
        throw new AssertionError("independent typed move-wide oracle did not establish all 64 bits");
    }

    private enum MoveWideKind { MOVN, MOVZ, MOVK }
    private record MoveWideEffect(MoveWideKind kind, int destination, int width,
            int lane, int immediate) {}

    private static MoveWideEffect classifyMoveWide(int word) {
        if (((word >>> 23) & 0x3f) != 0b100101) return null;
        int sf = (word >>> 31) & 1;
        int opc = (word >>> 29) & 0x3;
        int hw = (word >>> 21) & 0x3;
        int destination = word & 0x1f;
        if (opc == 0b01 || (sf == 0 && hw > 1)) return null;
        MoveWideKind kind = switch (opc) {
            case 0b00 -> MoveWideKind.MOVN;
            case 0b10 -> MoveWideKind.MOVZ;
            case 0b11 -> MoveWideKind.MOVK;
            default -> null;
        };
        if (kind == null) return null;
        return new MoveWideEffect(kind, destination, sf == 0 ? 32 : 64,
                hw * 16, (word >>> 5) & 0xffff);
    }

    private static int syntheticMoveWide(MoveWideKind kind, int width, int lane,
            int immediate, int destination) {
        int opc = switch (kind) {
            case MOVN -> 0b00;
            case MOVZ -> 0b10;
            case MOVK -> 0b11;
        };
        return (width == 64 ? 1 << 31 : 0) | (opc << 29) | (0b100101 << 23) |
                ((lane / 16) << 21) | ((immediate & 0xffff) << 5) | destination;
    }

    private record X1ConstantTrace(Long producerPc, String producerClass,
            boolean constantProved, String frontier) {}

    private static ArgumentFrontier traceArgumentX1(List<StrideWord> words, int callIndex) {
        int lower = Math.max(0, callIndex - 16);
        long knownMask = 0L;
        long knownValue = 0L;
        boolean sawX1Write = false;
        for (int index = callIndex - 1; index >= lower; index--) {
            StrideWord word = words.get(index);
            MoveWideEffect effect = classifyMoveWide(readWordBits(word));
            if (effect != null) {
                if (effect.destination() == 31 || effect.destination() != 1) continue;
                sawX1Write = true;
                long widthMask = effect.width() == 32 ? 0xffff_ffffL : -1L;
                long laneMask = 0xffffL << effect.lane();
                if (effect.kind() == MoveWideKind.MOVK) {
                    long newlyKnownLane = laneMask & ~knownMask;
                    knownValue = (knownValue & ~newlyKnownLane) |
                            (((long) effect.immediate() << effect.lane()) & newlyKnownLane);
                    knownMask |= laneMask;
                    if (effect.width() == 32) {
                        long newlyKnownUpper = 0xffff_ffff_0000_0000L & ~knownMask;
                        knownValue &= ~newlyKnownUpper;
                        knownMask |= 0xffff_ffff_0000_0000L;
                    }
                } else {
                    long value = (long) effect.immediate() << effect.lane();
                    if (effect.kind() == MoveWideKind.MOVN) value = ~value;
                    long newlyKnown = widthMask & ~knownMask;
                    knownValue = (knownValue & ~newlyKnown) | (value & newlyKnown);
                    knownMask |= widthMask;
                    if (effect.width() == 32) {
                        long newlyKnownUpper = 0xffff_ffff_0000_0000L & ~knownMask;
                        knownValue &= ~newlyKnownUpper;
                        knownMask |= 0xffff_ffff_0000_0000L;
                    }
                }
                if (knownMask == -1L)
                    return new ArgumentFrontier(word.pc(), "same_image_bitfield", true,
                            "argument_constant_proved");
                continue;
            }
            if (word.kind().equals("other")) {
                return new ArgumentFrontier(null, "unknown", false,
                        "argument_unknown_other_frontier");
            }
            if (!word.kind().equals("typed") || word.instruction() == null)
                return new ArgumentFrontier(null, "unknown", false, "argument_decode_frontier");
            Aarch64Instruction instruction = word.instruction();
            Aarch64Instruction.Mnemonic mnemonic = instruction.mnemonic();
            if (mnemonic == Aarch64Instruction.Mnemonic.BL || mnemonic == Aarch64Instruction.Mnemonic.BLR)
                return new ArgumentFrontier(null, "unknown", false, "argument_call_clobber_unmodeled");
            if (mnemonic == Aarch64Instruction.Mnemonic.B ||
                    mnemonic == Aarch64Instruction.Mnemonic.B_COND ||
                    mnemonic == Aarch64Instruction.Mnemonic.CBZ ||
                    mnemonic == Aarch64Instruction.Mnemonic.CBNZ ||
                    mnemonic == Aarch64Instruction.Mnemonic.TBZ ||
                    mnemonic == Aarch64Instruction.Mnemonic.TBNZ ||
                    mnemonic == Aarch64Instruction.Mnemonic.BR ||
                    mnemonic == Aarch64Instruction.Mnemonic.RET)
                return new ArgumentFrontier(null, "unknown", false, "argument_control_flow_unmodeled");
            boolean writebackAlias = instruction.operands().stream()
                    .filter(Aarch64Instruction.Memory.class::isInstance)
                    .map(Aarch64Instruction.Memory.class::cast)
                    .anyMatch(memory -> memory.writeback() && memory.base().number() == 1);
            if (writebackAlias)
                return new ArgumentFrontier(word.pc(), "typed_memory_writeback", false,
                        "argument_alias_write_unmodeled");
            List<Aarch64Instruction.Operand> operands = instruction.operands();
            boolean destinationWrite = switch (mnemonic) {
                case MOV, ADD, SUB, ADRP, LDR, MRS -> true;
                default -> false;
            };
            if (destinationWrite) {
                if (operands.isEmpty() || !(operands.get(0) instanceof Aarch64Instruction.Register destination))
                    return new ArgumentFrontier(word.pc(), "typed_destination_unknown", false,
                            "argument_effect_unmodeled");
                if (destination.role() != Aarch64Instruction.Role.GENERAL)
                    return new ArgumentFrontier(word.pc(), "typed_alias_unknown", false,
                            "argument_effect_unmodeled");
                if (destination.number() == 1)
                    return new ArgumentFrontier(word.pc(), "typed_alias_write", false,
                            "argument_value_chain_unproved");
                continue;
            }
            if (mnemonic == Aarch64Instruction.Mnemonic.STR ||
                    mnemonic == Aarch64Instruction.Mnemonic.STLR ||
                    mnemonic == Aarch64Instruction.Mnemonic.CMP) continue;
            return new ArgumentFrontier(word.pc(), "typed_effect_unknown", false,
                    "argument_effect_unmodeled");
        }
        return new ArgumentFrontier(null, sawX1Write ? "partial_chain" : "not_found_within_bound",
                false, "argument_last_def_unproved");
    }

    private static int readWordBits(StrideWord word) {
        return word.wordBits();
    }

    @Test public void mondrianX1MoveWideTraceHasFailClosedControls() {
        int nonAliasMovk = syntheticMoveWide(MoveWideKind.MOVK, 64, 32, 0x1357, 3);
        int x1Movz = syntheticMoveWide(MoveWideKind.MOVZ, 64, 0, 0x2468, 1);
        int x1Movn = syntheticMoveWide(MoveWideKind.MOVN, 64, 0, 0x2468, 1);
        int w1Movz = syntheticMoveWide(MoveWideKind.MOVZ, 32, 16, 0x9753, 1);
        int w1Movn = syntheticMoveWide(MoveWideKind.MOVN, 32, 16, 0x9753, 1);
        int w1Movk = syntheticMoveWide(MoveWideKind.MOVK, 32, 16, 0x9753, 1);
        int x1Movk = syntheticMoveWide(MoveWideKind.MOVK, 64, 16, 0x9753, 1);
        assertTrue(classifyMoveWide(nonAliasMovk) != null);
        assertTrue(traceSynthetic(nonAliasMovk, w1Movz).constantProved());
        assertTrue(traceSynthetic(x1Movz, x1Movk).constantProved());
        assertTrue(traceSynthetic(w1Movz, w1Movk).constantProved());
        assertTrue(traceSynthetic(x1Movz).constantProved());
        assertTrue(traceSynthetic(x1Movn).constantProved());
        assertTrue(traceSynthetic(w1Movz).constantProved());
        assertTrue(traceSynthetic(w1Movn).constantProved());
        assertTrue(!traceSynthetic(w1Movk).constantProved());
        assertTrue(!traceSynthetic(x1Movk).constantProved());

        int reservedOpc = (0b01 << 29) | (0b100101 << 23) | (1 << 5) | 1;
        int invalidWordLane = syntheticMoveWide(MoveWideKind.MOVZ, 32, 32, 0x1111, 1);
        int adjacentEncoding = syntheticMoveWide(MoveWideKind.MOVZ, 64, 0, 0x2222, 1) ^ (1 << 23);
        int zeroRegister = syntheticMoveWide(MoveWideKind.MOVZ, 64, 0, 0x3333, 31);
        assertTrue(classifyMoveWide(reservedOpc) == null);
        assertTrue(classifyMoveWide(invalidWordLane) == null);
        assertTrue(classifyMoveWide(adjacentEncoding) == null);
        assertTrue(!traceSynthetic(zeroRegister).constantProved());
        assertTrue(!traceSynthetic(unknownOtherWord()).constantProved());

        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        try {
            assertTrue(!traceTypedSynthetic(decoder, 0x94000000).constantProved());
            assertTrue(!traceTypedSynthetic(decoder, 0x14000000).constantProved());
            assertTrue(!traceTypedSynthetic(decoder, 0xaa0003e1).constantProved());
            assertTrue(!traceTypedSynthetic(decoder, 0xf8408c20).constantProved());
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
    }

    private static X1ConstantTrace traceSynthetic(int... words) {
        ArrayList<StrideWord> trace = new ArrayList<>();
        for (int index = 0; index < words.length; index++)
            trace.add(new StrideWord(index * 4L, "other", null, words[index]));
        trace.add(new StrideWord(words.length * 4L, "typed", null, 0));
        ArgumentFrontier result = traceArgumentX1(trace, words.length);
        return new X1ConstantTrace(result.producerPc(), result.producerClass(),
                result.constantProved(), result.frontier());
    }

    private static X1ConstantTrace traceTypedSynthetic(Aarch64Decoder decoder, int wordBits) {
        Aarch64Decoder.Step step = decoder.decodeOne(wordBits, 0);
        Aarch64Instruction instruction = assertInstanceOf(CodeWordRecord.Decode.Recognized.class,
                CodeDecoderProjection.project(wordBits, 0, 0, step).decode()).instruction();
        ArrayList<StrideWord> trace = new ArrayList<>();
        trace.add(new StrideWord(0, "typed", instruction, wordBits));
        trace.add(new StrideWord(4, "typed", null, 0));
        ArgumentFrontier result = traceArgumentX1(trace, 1);
        return new X1ConstantTrace(result.producerPc(), result.producerClass(),
                result.constantProved(), result.frontier());
    }

    private static int unknownOtherWord() {
        return 0;
    }

    private static boolean exactMappingCovers(Arm64Image image, long start, long end) {
        return image.origin().mappings().stream()
                .filter(CoordinateMapping.Exact.class::isInstance)
                .map(CoordinateMapping.Exact.class::cast)
                .anyMatch(mapping -> {
                    long mappingStart = mapping.outputOffset().toBits();
                    long mappingEnd = Math.addExact(mappingStart, mapping.length().toBits());
                    return Long.compareUnsigned(start, mappingStart) >= 0 &&
                            Long.compareUnsigned(end, mappingEnd) <= 0;
                });
    }

    private static long checkedRelativeAddress(long address, long textAddress) {
        assertTrue("symbol address precedes its own _text base",
                Long.compareUnsigned(address, textAddress) >= 0);
        return Math.subtractExact(address, textAddress);
    }

    private static Map<String, List<Long>> readProcSymbols(File snapshot, Set<String> requestedNames)
            throws Exception {
        HashMap<String, List<Long>> symbols = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(snapshot), StandardCharsets.US_ASCII))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.trim().split("\\s+");
                if (fields.length != 3) continue;
                String name = fields[2];
                if (!requestedNames.contains(name)) continue;
                try {
                    long address = Long.parseUnsignedLong(fields[0], 16);
                    symbols.computeIfAbsent(name, ignored -> new ArrayList<>()).add(address);
                } catch (NumberFormatException invalidAddress) {
                    throw new AssertionError("same-device symbol snapshot has malformed selected address");
                }
            }
        }
        return symbols;
    }

    private static File copyStagedInput(Instrumentation instrumentation, String path,
            String runId, String privatePrefix, String suffix) throws Exception {
        assertTrue("staged input path contains unsupported characters",
                path.matches("/data/local/tmp/kse-code-stride-[A-Za-z0-9_-]+/[A-Za-z0-9._-]+"));
        assertTrue(path.contains(runId));
        ParcelFileDescriptor pipe = instrumentation.getUiAutomation().executeShellCommand("cat " + path);
        File privateCopy = null;
        boolean keepCopy = false;
        try {
            privateCopy = File.createTempFile(privatePrefix, suffix,
                    instrumentation.getContext().getCacheDir());
            try (InputStream input = new FileInputStream(pipe.getFileDescriptor());
                    FileOutputStream output = new FileOutputStream(privateCopy)) {
                byte[] buffer = new byte[1024 * 1024];
                int count;
                while ((count = input.read(buffer)) >= 0) if (count != 0) output.write(buffer, 0, count);
            }
            pipe.close();
            keepCopy = true;
            return privateCopy;
        } finally {
            if (!keepCopy && privateCopy != null) privateCopy.delete();
            if (pipe.getFileDescriptor().valid()) pipe.close();
        }
    }

    private record SymbolScan(KernelRecord.SourceRef source,
            KernelRecord.SourceEnd sourceEnd, List<KernelRecord.SymbolMatch> matches) {}

    private record WindowStats(long startPc, long endPc, long byteLength, long wordCount,
            long typedCount, long otherCount, long undecodedCount, long brkEncodingCount,
            List<Long> pcSamples) {}

    private record KnownEdgeStats(long nodeCount, long edgeCount, long returnCount,
            long unresolvedFrontierCount, long otherFrontierCount, long undecodedFrontierCount,
            long indirectFrontierCount, long opaqueCallFrontierCount, long outOfWindowDirectCount,
            long outOfWindowFallthroughCount, long misalignedDirectTargetCount,
            long missingDirectTargetCount,
            long brkEncodingCount, long cycleBackEdgeCount, long paciaspKnownFallthroughCount,
            List<Long> pcSamples) {}

    private enum KnownEdgeDisposition { ADDED, OUT_OF_WINDOW }

    private record KnownEdgeResolution(String label, long targetPc,
            KnownEdgeDisposition disposition) {}

    private static final String VERIFIED_PACIASP_FALLTHROUGH = "verified_paciasp_fallthrough";
    private static final int PACIASP_WORD = 0xd503233f;

    private record CensusResult(WindowStats stats, Map<Long, String> classifications) {}

    private static SymbolRecord functionSymbol(Arm64Image image, ArtifactSource source,
            String name, SymbolFilter functionFilter) {
        SymbolScan scan = scanSymbols(image, new SymbolSelection.ExactName(name, functionFilter));
        SymbolRecord result = exactlyOneSymbol(scan, name);
        assertSymbolSource(image, source, scan, scan.matches().get(0), result);
        assertEquals(SymbolCategory.FUNCTION, result.category());
        assertEquals(AddressSpace.STATIC_VIRTUAL, result.addressSpace());
        return result;
    }

    private static SymbolRecord afterFunction(Arm64Image image, ArtifactSource source,
            SymbolRecord target, SymbolFilter functionFilter) {
        SymbolScan scan = scanSymbols(image, new SymbolSelection.Neighbor(target.address(),
                AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.AFTER, functionFilter));
        assertEquals("expected one AFTER function ceiling", 1, scan.matches().size());
        SymbolRecord result = scan.matches().get(0).record();
        assertSymbolSource(image, source, scan, scan.matches().get(0), result);
        assertEquals(SymbolCategory.FUNCTION, result.category());
        assertEquals(AddressSpace.STATIC_VIRTUAL, result.addressSpace());
        assertTrue("AFTER ceiling must be strictly greater",
                Long.compareUnsigned(result.address().toBits(), target.address().toBits()) > 0);
        assertEquals("AFTER ceiling must be aligned", 0L, result.address().toBits() & 3L);
        return result;
    }

    private static SymbolScan scanSymbols(Arm64Image image, SymbolSelection selection) {
        ArrayList<KernelRecord> records = new ArrayList<>();
        ExtractionOutcome<AnalysisSummary> outcome =
                KernelExtractors.scanSymbols(image, selection, records::add);
        assertTrue("symbol stream did not complete: " + outcome,
                outcome instanceof ExtractionOutcome.Completed<?>);
        List<KernelRecord.SourceBegin> begins = records.stream()
                .filter(KernelRecord.SourceBegin.class::isInstance)
                .map(KernelRecord.SourceBegin.class::cast).toList();
        List<KernelRecord.SourceEnd> ends = records.stream()
                .filter(KernelRecord.SourceEnd.class::isInstance)
                .map(KernelRecord.SourceEnd.class::cast).toList();
        List<KernelRecord.ProviderEnd> providers = records.stream()
                .filter(KernelRecord.ProviderEnd.class::isInstance)
                .map(KernelRecord.ProviderEnd.class::cast).toList();
        assertEquals(1, begins.size());
        assertEquals(1, ends.size());
        assertEquals(1, providers.size());
        assertEquals(ProviderTerminalState.COMPLETED, providers.get(0).terminal());
        assertEquals(SourceState.READY, ends.get(0).state());
        assertEquals(begins.get(0).source(), ends.get(0).source());
        assertEquals(providers.get(0).providerOrdinal(), begins.get(0).source().providerOrdinal());
        List<KernelRecord.SymbolMatch> matches = records.stream()
                .filter(KernelRecord.SymbolMatch.class::isInstance)
                .map(KernelRecord.SymbolMatch.class::cast).toList();
        assertTrue("symbol selection returned no records", !matches.isEmpty());
        for (KernelRecord.SymbolMatch match : matches)
            assertEquals(ends.get(0).source(), match.source());
        return new SymbolScan(ends.get(0).source(), ends.get(0), matches);
    }

    private static SymbolRecord exactlyOneSymbol(SymbolScan scan, String name) {
        assertEquals("symbol selection must return exactly one record for " + name,
                1, scan.matches().size());
        SymbolRecord record = scan.matches().get(0).record();
        assertEquals("symbol selection returned a different name", name, record.name());
        return record;
    }

    private static void assertSymbolSource(Arm64Image image, ArtifactSource source,
            SymbolScan scan, KernelRecord.SymbolMatch match, SymbolRecord record) {
        assertTrue("symbol scan did not read the selected prepared Image",
                image.origin().root() == source);
        assertEquals(SourceState.READY, scan.sourceEnd().state());
        assertEquals(scan.source(), match.source());
        assertEquals(scan.sourceEnd().source(), match.source());
        assertTrue("symbol record must retain a checked source location", record.location() != null);
    }

    private static CensusResult linearCensus(Arm64Image image, CapstoneAarch64Decoder decoder,
            UInt64 textAddress, SymbolRecord entry, SymbolRecord ceiling, String label) throws IOException {
        long startPc = textRelativePc(textAddress, entry.address(), image.size(), false);
        long endPc = textRelativePc(textAddress, ceiling.address(), image.size(), true);
        assertTrue("empty or reversed function interval " + label, endPc > startPc);
        assertEquals("function interval must be word aligned", 0L, (endPc - startPc) & 3L);
        long byteLength = endPc - startPc;
        assertTrue("validated function window exceeds the bounded byte range",
                Long.compareUnsigned(byteLength, ByteChunk.MAX_BYTES) <= 0);
        long typed = 0;
        long other = 0;
        long undecoded = 0;
        long brk = 0;
        long wordCount = 0;
        ArrayList<Long> otherSamples = new ArrayList<>();
        ArrayList<Long> undecodedSamples = new ArrayList<>();
        ArrayList<Long> brkSamples = new ArrayList<>();
        ArrayList<Long> typedSamples = new ArrayList<>();
        Map<Long, String> classifications = new HashMap<>();
        for (long pc = startPc; pc < endPc; pc = Math.addExact(pc, 4L)) {
            long imageOffset = checkedImageOffset(pc, image.size(), false);
            int word = readWord(image, imageOffset);
            Aarch64Decoder.Step step = decoder.decodeOne(word, pc);
            if (step instanceof Aarch64Decoder.Step.Failed failed)
                throw new AssertionError("linear census decoder failed at " + hex(pc) + ": " + failed.failure());
            CodeWordRecord projected = CodeDecoderProjection.project(word, pc, imageOffset, step);
            String classification = classification(projected.decode());
            classifications.put(pc, classification);
            if (projected.decode() instanceof CodeWordRecord.Decode.Recognized) {
                typed++;
                addPcSample(typedSamples, pc);
            } else if (projected.decode() instanceof CodeWordRecord.Decode.Other) {
                other++;
                addPcSample(otherSamples, pc);
                if (isBrkEncoding(word)) {
                    brk++;
                    addPcSample(brkSamples, pc);
                }
            } else {
                undecoded++;
                addPcSample(undecodedSamples, pc);
            }
            wordCount++;
        }
        ArrayList<Long> samples = new ArrayList<>();
        for (List<Long> categorySamples : List.of(otherSamples, undecodedSamples, brkSamples,
                typedSamples))
            if (!categorySamples.isEmpty()) addPcSample(samples, categorySamples.get(0));
        if (wordCount > 0) addPcSample(samples, endPc - 4L);
        return new CensusResult(new WindowStats(startPc, endPc, byteLength, wordCount,
                typed, other, undecoded, brk, List.copyOf(samples)), Map.copyOf(classifications));
    }

    private static KnownEdgeStats knownEdgeCensus(Arm64Image image, CapstoneAarch64Decoder decoder,
            UInt64 textAddress, SymbolRecord entry, SymbolRecord ceiling,
            Map<Long, String> linearClassifications) throws IOException {
        long start = textRelativePc(textAddress, entry.address(), image.size(), false);
        long end = textRelativePc(textAddress, ceiling.address(), image.size(), true);
        ArrayDeque<Long> pending = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        Map<Long, List<Long>> edges = new HashMap<>();
        Map<Long, String> edgeMarkers = new HashMap<>();
        ArrayList<Long> frontierSamples = new ArrayList<>();
        pending.add(start);
        long returns = 0;
        long otherFrontier = 0;
        long undecodedFrontier = 0;
        long indirectFrontier = 0;
        long opaqueCallFrontier = 0;
        long outOfWindowDirect = 0;
        long outOfWindowFallthrough = 0;
        long misalignedDirectTarget = 0;
        long missingDirectTarget = 0;
        long brk = 0;
        while (!pending.isEmpty()) {
            long pc = pending.removeFirst();
            if (Long.compareUnsigned(pc, start) < 0 || Long.compareUnsigned(pc, end) >= 0 ||
                    (pc & 3L) != 0) {
                outOfWindowDirect++;
                addPcSample(frontierSamples, pc);
                continue;
            }
            if (!visited.add(pc)) continue;
            long imageOffset = checkedImageOffset(pc, image.size(), false);
            int word = readWord(image, imageOffset);
            Aarch64Decoder.Step step = decoder.decodeOne(word, pc);
            if (step instanceof Aarch64Decoder.Step.Failed failed)
                throw new AssertionError("known-edge decoder failed at " + hex(pc) + ": " + failed.failure());
            CodeWordRecord projected = CodeDecoderProjection.project(word, pc, imageOffset, step);
            assertEquals("linear and known-edge decoder classification differ at " + hex(pc),
                    classification(projected.decode()), linearClassifications.get(pc));
            if (projected.decode() instanceof CodeWordRecord.Decode.Undecoded) {
                undecodedFrontier++;
                addPcSample(frontierSamples, pc);
                continue;
            }
            if (projected.decode() instanceof CodeWordRecord.Decode.Other) {
                KnownEdgeResolution paciasp = resolvePaciaspFallthrough(word, projected.decode(), pc, end);
                if (paciasp != null) {
                    if (paciasp.disposition() == KnownEdgeDisposition.OUT_OF_WINDOW) {
                        outOfWindowFallthrough++;
                        addFrontier(frontierSamples, paciasp.targetPc());
                    } else {
                        edgeMarkers.put(pc, paciasp.label());
                        edges.put(pc, List.of(paciasp.targetPc()));
                        pending.addLast(paciasp.targetPc());
                    }
                    continue;
                }
                otherFrontier++;
                if (isBrkEncoding(word)) brk++;
                addPcSample(frontierSamples, pc);
                continue;
            }
            Aarch64Instruction instruction =
                    ((CodeWordRecord.Decode.Recognized) projected.decode()).instruction();
            Aarch64Instruction.Mnemonic mnemonic = instruction.mnemonic();
            if (mnemonic == Aarch64Instruction.Mnemonic.RET) {
                returns++;
                edges.put(pc, List.of());
                continue;
            }
            if (mnemonic == Aarch64Instruction.Mnemonic.BR ||
                    mnemonic == Aarch64Instruction.Mnemonic.BLR) {
                indirectFrontier++;
                addPcSample(frontierSamples, pc);
                continue;
            }
            if (mnemonic == Aarch64Instruction.Mnemonic.BL) {
                opaqueCallFrontier++;
                addPcSample(frontierSamples, pc);
                continue;
            }
            ArrayList<Long> successors = new ArrayList<>();
            if (mnemonic == Aarch64Instruction.Mnemonic.B) {
                int result = addDirectTarget(instruction, start, end, successors, frontierSamples);
                if (result == 1) missingDirectTarget++;
                else if (result == 2) outOfWindowDirect++;
                else if (result == 3) misalignedDirectTarget++;
            } else if (isConditionalBranch(mnemonic)) {
                int result = addDirectTarget(instruction, start, end, successors, frontierSamples);
                if (result == 1) missingDirectTarget++;
                else if (result == 2) outOfWindowDirect++;
                else if (result == 3) misalignedDirectTarget++;
                if (!addFallthrough(pc, end, successors, frontierSamples)) outOfWindowFallthrough++;
            } else {
                if (!addFallthrough(pc, end, successors, frontierSamples)) outOfWindowFallthrough++;
            }
            edges.put(pc, List.copyOf(successors));
            pending.addAll(successors);
        }
        long edgeCount = edges.values().stream().mapToLong(List::size).sum();
        long cycleBackEdges = countCycles(edges);
        long paciaspKnownFallthrough = edgeMarkers.values().stream()
                .filter(VERIFIED_PACIASP_FALLTHROUGH::equals).count();
        long unresolved = otherFrontier + undecodedFrontier + indirectFrontier + opaqueCallFrontier +
                outOfWindowDirect + outOfWindowFallthrough + misalignedDirectTarget + missingDirectTarget;
        return new KnownEdgeStats(visited.size(), edgeCount, returns, unresolved, otherFrontier,
                undecodedFrontier, indirectFrontier, opaqueCallFrontier, outOfWindowDirect,
                outOfWindowFallthrough, misalignedDirectTarget, missingDirectTarget, brk, cycleBackEdges,
                paciaspKnownFallthrough, List.copyOf(frontierSamples));
    }

    private static KnownEdgeResolution resolvePaciaspFallthrough(int word,
            CodeWordRecord.Decode decode, long pc, long end) {
        // The edge is syntactic only; PACIASP's X30 effect remains unknown to this walker.
        if (word != PACIASP_WORD || !(decode instanceof CodeWordRecord.Decode.Other)) return null;
        long targetPc = Math.addExact(pc, 4L);
        if (Long.compareUnsigned(targetPc, end) >= 0) {
            return new KnownEdgeResolution(VERIFIED_PACIASP_FALLTHROUGH, targetPc,
                    KnownEdgeDisposition.OUT_OF_WINDOW);
        }
        return new KnownEdgeResolution(VERIFIED_PACIASP_FALLTHROUGH, targetPc,
                KnownEdgeDisposition.ADDED);
    }

    private static void assertPaciaspKnownEdgeCases(CapstoneAarch64Decoder decoder) {
        long pc = 0x1000L;
        CodeWordRecord.Decode paciasp = projectedDecode(decoder, PACIASP_WORD, pc);
        assertTrue("PACIASP case decoder projection changed", paciasp instanceof CodeWordRecord.Decode.Other);
        assertEquals("PACIASP case linear class changed", "other", classification(paciasp));
        KnownEdgeResolution exact = resolvePaciaspFallthrough(PACIASP_WORD, paciasp, pc, pc + 8L);
        assertTrue("PACIASP case did not produce a checked fallthrough", exact != null);
        assertEquals("PACIASP case edge label changed", VERIFIED_PACIASP_FALLTHROUGH, exact.label());
        assertEquals("PACIASP case target is not checked PC+4", pc + 4L, exact.targetPc());
        assertEquals("PACIASP case fell outside its window", KnownEdgeDisposition.ADDED,
                exact.disposition());

        int pacibspWord = 0xd503237f;
        CodeWordRecord.Decode pacibsp = projectedDecode(decoder, pacibspWord, pc);
        assertTrue("PACIBSP case decoder projection changed", pacibsp instanceof CodeWordRecord.Decode.Other);
        assertEquals("PACIBSP case linear class changed", "other", classification(pacibsp));
        assertTrue("PACIBSP case incorrectly produced a known edge",
                resolvePaciaspFallthrough(pacibspWord, pacibsp, pc, pc + 8L) == null);

        KnownEdgeResolution lastWord = resolvePaciaspFallthrough(PACIASP_WORD, paciasp, pc, pc + 4L);
        assertTrue("last-word PACIASP case was not recognized", lastWord != null);
        assertEquals("last-word PACIASP case did not stop at the ceiling",
                pc + 4L, lastWord.targetPc());
        assertEquals("last-word PACIASP case enqueued outside the window",
                KnownEdgeDisposition.OUT_OF_WINDOW, lastWord.disposition());
    }

    private static CodeWordRecord.Decode projectedDecode(CapstoneAarch64Decoder decoder,
            int word, long pc) {
        Aarch64Decoder.Step step = decoder.decodeOne(word, pc);
        if (step instanceof Aarch64Decoder.Step.Failed) {
            throw new AssertionError("PAC edge assertion decoder failed at " + hex(pc));
        }
        return CodeDecoderProjection.project(word, pc, pc, step).decode();
    }

    private static long countCycles(Map<Long, List<Long>> edges) {
        Map<Long, Integer> colors = new HashMap<>();
        long cycles = 0;
        for (long start : edges.keySet()) {
            if (colors.getOrDefault(start, 0) != 0) continue;
            ArrayDeque<long[]> stack = new ArrayDeque<>();
            colors.put(start, 1);
            stack.push(new long[]{start, 0});
            while (!stack.isEmpty()) {
                long[] frame = stack.peek();
                List<Long> successors = edges.getOrDefault(frame[0], List.of());
                if (frame[1] >= successors.size()) {
                    colors.put(frame[0], 2);
                    stack.pop();
                    continue;
                }
                long successor = successors.get((int) frame[1]);
                frame[1]++;
                int color = colors.getOrDefault(successor, 0);
                if (color == 1) cycles++;
                else if (color == 0 && edges.containsKey(successor)) {
                    colors.put(successor, 1);
                    stack.push(new long[]{successor, 0});
                }
            }
        }
        return cycles;
    }

    private static int addDirectTarget(Aarch64Instruction instruction, long start, long end,
            List<Long> successors, List<Long> frontierSamples) {
        Optional<Long> target = instruction.operands().stream()
                .filter(Aarch64Instruction.PcTarget.class::isInstance)
                .map(Aarch64Instruction.PcTarget.class::cast)
                .map(item -> item.address().toBits()).findFirst();
        if (target.isEmpty()) {
            addFrontier(frontierSamples, instruction.pc().toBits());
            return 1;
        }
        if ((target.get() & 3L) != 0) {
            addFrontier(frontierSamples, target.get());
            return 3;
        }
        if (Long.compareUnsigned(target.get(), start) < 0 ||
                Long.compareUnsigned(target.get(), end) >= 0) {
            addFrontier(frontierSamples, target.get());
            return 2;
        }
        successors.add(target.get());
        return 0;
    }

    private static boolean addFallthrough(long pc, long end, List<Long> successors, List<Long> frontierSamples) {
        long next = Math.addExact(pc, 4L);
        if (Long.compareUnsigned(next, end) >= 0) {
            addFrontier(frontierSamples, next);
            return false;
        }
        successors.add(next);
        return true;
    }

    private static void addFrontier(List<Long> samples, long pc) {
        if (samples.size() < 8 && !samples.contains(pc)) samples.add(pc);
    }

    private static boolean isConditionalBranch(Aarch64Instruction.Mnemonic mnemonic) {
        return switch (mnemonic) {
            case B_COND, CBZ, CBNZ, TBZ, TBNZ -> true;
            default -> false;
        };
    }

    private static boolean isBrkEncoding(int word) {
        return (word & 0xffe0001f) == 0xd4200000;
    }

    private static String classification(CodeWordRecord.Decode decode) {
        if (decode instanceof CodeWordRecord.Decode.Recognized) return "typed";
        if (decode instanceof CodeWordRecord.Decode.Other) return "other";
        return "undecoded";
    }

    private static long textRelativePc(UInt64 textAddress, UInt64 address, long imageSize,
            boolean allowEnd) {
        long text = textAddress.toBits();
        long target = address.toBits();
        assertTrue("function symbol precedes _text", Long.compareUnsigned(target, text) >= 0);
        long pc = target - text;
        assertTrue("function PC is outside the prepared Image",
                allowEnd ? Long.compareUnsigned(pc, imageSize) <= 0
                        : Long.compareUnsigned(pc, imageSize) < 0);
        assertEquals("function PC must be aligned", 0L, pc & 3L);
        return pc;
    }

    private static long checkedImageOffset(long textRelativePc, long imageSize, boolean allowEnd) {
        long imageOffset = Math.addExact(SONY_TEXT_IMAGE_OFFSET, textRelativePc);
        assertTrue("instruction offset is outside the prepared Image",
                allowEnd ? Long.compareUnsigned(imageOffset, imageSize) <= 0
                        : Long.compareUnsigned(imageOffset, imageSize) < 0);
        return imageOffset;
    }

    private static void assertExactImageMapping(Arm64Image image) {
        assertExactImageMapping(image, SONY_TEXT_IMAGE_OFFSET);
    }

    private static void assertExactImageMapping(Arm64Image image, long textImageOffset) {
        long requiredEnd = Math.addExact(textImageOffset, image.size());
        boolean covered = image.origin().mappings().stream()
                .filter(CoordinateMapping.Exact.class::isInstance)
                .map(CoordinateMapping.Exact.class::cast)
                .anyMatch(mapping -> {
                    long outputStart = mapping.outputOffset().toBits();
                    long outputEnd = Math.addExact(outputStart, mapping.length().toBits());
                    return Long.compareUnsigned(textImageOffset, outputStart) >= 0 &&
                            Long.compareUnsigned(requiredEnd, outputEnd) <= 0;
                });
        assertTrue("text-relative PC to Image offset has no exact prepared-image mapping", covered);
    }

    private static int readWord(Arm64Image image, long imageOffset) throws IOException {
        ByteBuffer bytes = image.readFully(imageOffset, Integer.BYTES).asReadOnlyBuffer()
                .order(ByteOrder.LITTLE_ENDIAN);
        return bytes.getInt();
    }

    private static void addPcSample(List<Long> samples, long pc) {
        if (samples.size() < 4 && !samples.contains(pc)) samples.add(pc);
    }

    private static String formatWindow(String role, WindowStats window, KnownEdgeStats graph) {
        return "KSE_CODE_DIAGNOSTIC_WINDOW role=" + role +
                " start_pc=0x" + Long.toUnsignedString(window.startPc(), 16) +
                " end_pc=0x" + Long.toUnsignedString(window.endPc(), 16) +
                " bytes=" + window.byteLength() + " aligned_words=" + window.wordCount() +
                " typed=" + window.typedCount() + " other=" + window.otherCount() +
                " undecoded=" + window.undecodedCount() + " brk_encodings=" + window.brkEncodingCount() +
                " bounded_pc_samples=" + window.pcSamples() + " known_nodes=" + graph.nodeCount() +
                " known_edges=" + graph.edgeCount() + " known_returns=" + graph.returnCount() +
                " unresolved_frontier=" + graph.unresolvedFrontierCount() +
                " frontier_other=" + graph.otherFrontierCount() +
                " frontier_undecoded=" + graph.undecodedFrontierCount() +
                " frontier_indirect=" + graph.indirectFrontierCount() +
                " frontier_opaque_call=" + graph.opaqueCallFrontierCount() +
                " frontier_out_of_window_direct=" + graph.outOfWindowDirectCount() +
                " frontier_out_of_window_fallthrough=" + graph.outOfWindowFallthroughCount() +
                " frontier_misaligned_direct_target=" + graph.misalignedDirectTargetCount() +
                " frontier_missing_direct_target=" + graph.missingDirectTargetCount() +
                " reachable_brk_encodings=" + graph.brkEncodingCount() +
                " cycle_back_edges=" + graph.cycleBackEdgeCount() +
                " paciasp_known_fallthrough=" + graph.paciaspKnownFallthroughCount() +
                " frontier_pc_samples=" + graph.pcSamples();
    }

    private static String uiAutomationProperty(Instrumentation instrumentation, String property)
            throws Exception {
        assertEquals("fixed property name", "ro.serialno", property);
        ParcelFileDescriptor pipe = instrumentation.getUiAutomation().executeShellCommand("getprop ro.serialno");
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (InputStream input = new FileInputStream(pipe.getFileDescriptor())) {
                byte[] buffer = new byte[256];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (count != 0) output.write(buffer, 0, count);
                }
            }
            return output.toString(StandardCharsets.UTF_8).trim();
        } finally {
            if (pipe.getFileDescriptor().valid()) pipe.close();
        }
    }

    private static String hex(long value) { return Long.toUnsignedString(value, 16); }

    private static String safeDiagnosticSummary(List<CodeRelationDiagnostic> diagnostics) {
        List<String> samples = diagnostics.stream().limit(8).map(diagnostic ->
                diagnostic.code().value() + "@" + (diagnostic.textRelativePc() == null ? "none" :
                        "0x" + hex(diagnostic.textRelativePc().toBits()))).toList();
        return "count=" + diagnostics.size() + " bounded_code_pc_samples=" + samples;
    }

    @Test public void realA301BootCodeStreamCoversSpEl0Reference() throws Exception {
        File image = new File(InstrumentationRegistry.getInstrumentation().getContext()
                .getFilesDir(), "a301-boot.img");
        assertTrue("real A301SO boot fixture is required", image.isFile());
        ArtifactSource source = () -> {
            RandomAccessFile file = new RandomAccessFile(image, "r");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException { file.close(); }
            };
        };
        long start = 0x17773f0L;
        long end = 0x1777904L;
        CodeRange range = new CodeRange(UInt64.fromBits(start), UInt64.fromBits(end));
        ArrayList<KernelRecord.CodeWord> words = new ArrayList<>();
        ArrayList<KernelRecord> terminals = new ArrayList<>();
        ExtractionOutcome<CodeScanSummary> scanned =
                io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors.scanCode(
                        new CodeInput.AndroidBoot(source, UInt64.fromBits(0)), range, record -> {
                            terminals.add(record);
                            if (record instanceof KernelRecord.CodeWord word) words.add(word);
                        });
        CodeScanSummary summary = assertInstanceOf(ExtractionOutcome.Completed.class,
                scanned).report() instanceof CodeScanSummary value ? value : null;
        assertTrue(summary.rawCoverageComplete());
        assertEquals((end - start) / 4, summary.emittedWords());
        assertEquals(summary.emittedWords(), summary.recognizedWords()
                + summary.otherWords() + summary.undecodedWords());
        assertEquals(SourceState.READY, ((KernelRecord.SourceEnd)
                terminals.get(terminals.size() - 2)).state());
        KernelRecord.CodeWord hit = words.stream().filter(word ->
                word.record().textRelativePc().toBits() == 0x1777430L).findFirst().orElseThrow();
        assertEquals(0xd5384114, hit.record().encodedWordLeBits());
        assertEquals(UInt64.fromBits(0x1777430L), hit.record().imageOffset());
        Aarch64Instruction instruction = assertInstanceOf(CodeWordRecord.Decode.Recognized.class,
                hit.record().decode()).instruction();
        assertEquals(Aarch64Instruction.Mnemonic.MRS, instruction.mnemonic());
        assertEquals(Aarch64Instruction.SystemRegisterName.SP_EL0,
                assertInstanceOf(Aarch64Instruction.SystemRegister.class,
                        instruction.operands().get(1)).name());
    }

    @Test public void projectAuthoredVectorParityAndLifecycle() throws Exception {
        Aarch64Decoder.OpenResult.Ready ready = assertInstanceOf(
                Aarch64Decoder.OpenResult.Ready.class, CapstoneAarch64Decoder.open());
        Aarch64Decoder decoder = ready.decoder();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(
                InstrumentationRegistry.getInstrumentation().getContext().getAssets()
                        .open("k5d-aarch64-vectors.tsv"), StandardCharsets.UTF_8))) {
            String line;
            int count = 0;
            while ((line = lines.readLine()) != null) {
                if (line.startsWith("#") || line.isBlank()) continue;
                String[] fields = line.split("\t", -1);
                int word = (int) Long.parseUnsignedLong(fields[0], 16);
                long pc = Long.parseUnsignedLong(fields[1], 16);
                Aarch64Decoder.Step step = decoder.decodeOne(word, pc);
                CodeWordRecord projected = CodeDecoderProjection.project(word, pc, pc, step);
                assertEquals(word, projected.encodedWordLeBits());
                assertEquals(pc, projected.textRelativePc().toBits());
                if (fields[2].equals("UNDECODED")) {
                    assertTrue("word=" + fields[0] + " step=" + step,
                            step instanceof Aarch64Decoder.Step.Undecoded);
                    assertTrue(projected.decode() instanceof CodeWordRecord.Decode.Undecoded);
                } else if (fields[2].equals("OTHER")) {
                    assertTrue(projected.decode() instanceof CodeWordRecord.Decode.Other);
                } else {
                    assertTrue("word=" + fields[0] + " step=" + step,
                            step instanceof Aarch64Decoder.Step.Decoded);
                    Aarch64Decoder.Instruction instruction =
                            ((Aarch64Decoder.Step.Decoded) step).instruction();
                    assertEquals(pc, instruction.pcBits());
                    assertEquals(4, instruction.byteLength());
                    assertEquals("word=" + fields[0], fields[2], instruction.mnemonic().name());
                    assertEquals("word=" + fields[0], fields[3], render(instruction.operands()));
                    Aarch64Instruction publicInstruction = ((CodeWordRecord.Decode.Recognized)
                            projected.decode()).instruction();
                    assertEquals(fields[2], publicInstruction.mnemonic().name());
                    assertEquals("word=" + fields[0], fields[3], renderPublic(publicInstruction.operands()));
                }
                count++;
            }
            assertEquals(22, count);
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
        assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        assertEquals(Aarch64Decoder.Failure.CLOSED,
                assertInstanceOf(Aarch64Decoder.Step.Failed.class,
                        decoder.decodeOne(0xd503201f, 0x1000)).failure());
    }

    @Test public void targetedControlFlowAndAtomicInstructionsKeepTypedNativeOperands() {
        int[][] vectors = {
                {0x14000002, 12}, // B +8
                {0x54000040, 13}, // B.cond +8
                {0xb4000040, 14}, // CBZ X0, +8
                {0xb5000040, 15}, // CBNZ X0, +8
                {0x36080040, 16}, // TBZ X0, #0, +8
                {0x37080040, 17}, // TBNZ X0, #0, +8
                {0xd61f0200, 18}, // BR X16
                {0xd63f0200, 19}, // BLR X16
                {0xd65f03c0, 20}, // RET
                {0x88e87f02, 21}, // CASA
                {0xf829311f, 22}, // STSET
                {0xf829111f, 23}, // STCLR
                {0xd2824681, 24}, // MOVZ X1, #0x1234
                {0x12800000, 25}, // MOVN W0, #0
                {0xf2f579a1, 26}, // MOVK X1, #0xabcd, LSL #48
        };
        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        try {
            for (int[] vector : vectors) {
                int word = vector[0];
                int wireId = vector[1];
                Aarch64Decoder.Step step = decoder.decodeOne(word, 0x1000);
                assertTrue("word=0x" + Integer.toHexString(word) + " wire=" + wireId +
                        " step=" + step, step instanceof Aarch64Decoder.Step.Decoded);
                Aarch64Decoder.Instruction decoded =
                        ((Aarch64Decoder.Step.Decoded) step).instruction();
                assertEquals("word=0x" + Integer.toHexString(word) + " decoded=" + decoded,
                        wireId, wireId(decoded.mnemonic()));
                CodeWordRecord projected = CodeDecoderProjection.project(word, 0x1000, 0x1000,
                        new Aarch64Decoder.Step.Decoded(decoded));
                Aarch64Instruction publicInstruction = assertInstanceOf(
                        CodeWordRecord.Decode.Recognized.class, projected.decode()).instruction();
                assertEquals(decoded.mnemonic().name(), publicInstruction.mnemonic().name());
                assertNewMnemonicOperands(wireId, publicInstruction.operands());
            }
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
    }

    private static void assertNewMnemonicOperands(int wireId,
            List<Aarch64Instruction.Operand> operands) {
        switch (wireId) {
            case 12, 13 -> {
                assertEquals(1, operands.size());
                assertPc(operands.get(0));
            }
            case 14, 15 -> {
                assertEquals(2, operands.size());
                assertRegister(operands.get(0), 0, Aarch64Instruction.Width.X64,
                        Aarch64Instruction.Role.GENERAL);
                assertPc(operands.get(1));
            }
            case 16, 17 -> {
                assertEquals(3, operands.size());
                assertRegister(operands.get(0), 0, Aarch64Instruction.Width.W32,
                        Aarch64Instruction.Role.GENERAL);
                assertEquals(1, assertInstanceOf(Aarch64Instruction.Immediate.class,
                        operands.get(1)).value());
                assertPc(operands.get(2));
            }
            case 18, 19 -> {
                assertEquals(1, operands.size());
                assertRegister(operands.get(0), 16, Aarch64Instruction.Width.X64,
                        Aarch64Instruction.Role.GENERAL);
            }
            case 20 -> {
                assertEquals(1, operands.size());
                assertRegister(operands.get(0), 30, Aarch64Instruction.Width.X64,
                        Aarch64Instruction.Role.GENERAL);
            }
            case 21 -> {
                assertEquals(3, operands.size());
                assertRegister(operands.get(0), 8, Aarch64Instruction.Width.W32,
                        Aarch64Instruction.Role.GENERAL);
                assertRegister(operands.get(1), 2, Aarch64Instruction.Width.W32,
                        Aarch64Instruction.Role.GENERAL);
                assertMemory(operands.get(2), 24, Aarch64Instruction.Width.X64);
            }
            case 22, 23 -> {
                assertEquals(2, operands.size());
                assertRegister(operands.get(0), 9, Aarch64Instruction.Width.X64,
                        Aarch64Instruction.Role.GENERAL);
                assertMemory(operands.get(1), 8, Aarch64Instruction.Width.X64);
            }
            case 24 -> {
                assertEquals(2, operands.size());
                assertRegister(operands.get(0), 1, Aarch64Instruction.Width.X64,
                        Aarch64Instruction.Role.GENERAL);
                assertEquals(new Aarch64Instruction.MoveWideImmediate(0x1234, 0), operands.get(1));
            }
            case 25 -> {
                assertEquals(2, operands.size());
                assertRegister(operands.get(0), 0, Aarch64Instruction.Width.W32,
                        Aarch64Instruction.Role.GENERAL);
                assertEquals(new Aarch64Instruction.MoveWideImmediate(0, 0), operands.get(1));
            }
            case 26 -> {
                assertEquals(2, operands.size());
                assertRegister(operands.get(0), 1, Aarch64Instruction.Width.X64,
                        Aarch64Instruction.Role.GENERAL);
                assertEquals(new Aarch64Instruction.MoveWideImmediate(0xabcd, 48), operands.get(1));
            }
            default -> throw new AssertionError("unexpected decoder vector " + wireId);
        }
    }

    private static void assertPc(Aarch64Instruction.Operand operand) {
        assertEquals(0x1008L, assertInstanceOf(Aarch64Instruction.PcTarget.class, operand)
                .address().toBits());
    }

    private static void assertRegister(Aarch64Instruction.Operand operand, int number,
            Aarch64Instruction.Width width, Aarch64Instruction.Role role) {
        Aarch64Instruction.Register register = assertInstanceOf(Aarch64Instruction.Register.class,
                operand);
        assertEquals(number, register.number());
        assertEquals(width, register.width());
        assertEquals(role, register.role());
    }

    private static void assertMemory(Aarch64Instruction.Operand operand, int baseNumber,
            Aarch64Instruction.Width width) {
        Aarch64Instruction.Memory memory = assertInstanceOf(Aarch64Instruction.Memory.class, operand);
        assertRegister(memory.base(), baseNumber, width, Aarch64Instruction.Role.GENERAL);
        assertTrue(memory.index().isEmpty());
        assertEquals(0, memory.displacement());
        assertEquals(Aarch64Instruction.Addressing.OFFSET, memory.addressing());
        assertEquals(false, memory.writeback());
    }

    private static int wireId(Aarch64Decoder.Mnemonic mnemonic) {
        return switch (mnemonic) {
            case MRS -> 1;
            case BL -> 2;
            case STP -> 3;
            case SUB -> 4;
            case ADD -> 5;
            case CMP -> 6;
            case ADRP -> 7;
            case LDR -> 8;
            case STR -> 9;
            case STLR -> 10;
            case MOV -> 11;
            case B -> 12;
            case B_COND -> 13;
            case CBZ -> 14;
            case CBNZ -> 15;
            case TBZ -> 16;
            case TBNZ -> 17;
            case BR -> 18;
            case BLR -> 19;
            case RET -> 20;
            case CASA -> 21;
            case STSET -> 22;
            case STCLR -> 23;
            case MOVZ -> 24;
            case MOVN -> 25;
            case MOVK -> 26;
            case OTHER -> 0;
        };
    }

    @Test public void invalidPcOverflowThreadAndInterrupt() throws Exception {
        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        try {
            assertFailure(decoder.decodeOne(0x94000002, 0x1001), Aarch64Decoder.Failure.INVALID_PC);
            assertFailure(decoder.decodeOne(0x94000002, -4L), Aarch64Decoder.Failure.ADDRESS_OVERFLOW);
            AtomicReference<Aarch64Decoder.Step> otherThread = new AtomicReference<>();
            Thread thread = new Thread(() -> otherThread.set(decoder.decodeOne(0xd503201f, 0x1000)));
            thread.start();
            thread.join();
            assertFailure(otherThread.get(), Aarch64Decoder.Failure.THREAD_VIOLATION);
            Thread.currentThread().interrupt();
            try {
                assertFailure(decoder.decodeOne(0xd503201f, 0x1000), Aarch64Decoder.Failure.DECODE_FAILED);
            } finally {
                Thread.interrupted();
            }
            assertInstanceOf(Aarch64Decoder.Step.Decoded.class, decoder.decodeOne(0xd503201f, 0x1000));
        } finally {
            decoder.close();
        }
    }

    @Test public void independentHandlesAndBoundedRepeatedDecode() throws Exception {
        Aarch64Decoder first = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> workerFailure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                Aarch64Decoder second = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                        CapstoneAarch64Decoder.open()).decoder();
                try {
                    start.await();
                    for (int i = 0; i < 10_000; i++) {
                        assertInstanceOf(Aarch64Decoder.Step.Decoded.class,
                                second.decodeOne(0x94000002, 0x1000));
                    }
                } finally {
                    assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, second.close());
                }
            } catch (Throwable failure) {
                workerFailure.set(failure);
            }
        });
        worker.start();
        try {
            start.countDown();
            for (int i = 0; i < 10_000; i++) {
                assertInstanceOf(Aarch64Decoder.Step.Decoded.class, first.decodeOne(0xd503201f, 0x1000));
            }
        } finally {
            first.close();
            worker.join();
        }
        assertEquals(null, workerFailure.get());
    }

    @Test public void partialOpenFaultsReleaseNativeResources() {
        for (int i = 0; i < 100; i++) {
            assertEquals(Aarch64Decoder.Failure.OPEN_FAILED,
                    assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,
                            CapstoneAarch64Decoder.openForTest(1)).failure());
            assertEquals(Aarch64Decoder.Failure.OPTION_FAILED,
                    assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,
                            CapstoneAarch64Decoder.openForTest(2)).failure());
            assertEquals(Aarch64Decoder.Failure.ALLOCATION_FAILED,
                    assertInstanceOf(Aarch64Decoder.OpenResult.Failed.class,
                            CapstoneAarch64Decoder.openForTest(3)).failure());
        }
        Aarch64Decoder decoder = assertInstanceOf(Aarch64Decoder.OpenResult.Ready.class,
                CapstoneAarch64Decoder.open()).decoder();
        try {
            assertInstanceOf(Aarch64Decoder.Step.Decoded.class, decoder.decodeOne(0xd503201f, 0x1000));
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
    }

    @Test public void jniExceptionsRemainTypedAndHandleRemainsUsable() {
        CapstoneAarch64Decoder decoder = (CapstoneAarch64Decoder) assertInstanceOf(
                Aarch64Decoder.OpenResult.Ready.class, CapstoneAarch64Decoder.open()).decoder();
        try {
            assertFailure(decoder.decodeForTest(0xd503201f, 0x1000, 1),
                    Aarch64Decoder.Failure.DECODE_FAILED);
            assertFailure(decoder.decodeForTest(0xd503201f, 0x1000, 2),
                    Aarch64Decoder.Failure.DECODE_FAILED);
            assertInstanceOf(Aarch64Decoder.Step.Decoded.class,
                    decoder.decodeOne(0xd503201f, 0x1000));
        } finally {
            assertInstanceOf(Aarch64Decoder.CloseResult.Closed.class, decoder.close());
        }
    }

    private static void assertFailure(Aarch64Decoder.Step step, Aarch64Decoder.Failure expected) {
        assertEquals(expected, assertInstanceOf(Aarch64Decoder.Step.Failed.class, step).failure());
    }

    private static String requireArgument(android.os.Bundle arguments, String key) {
        String value = arguments.getString(key);
        assertTrue("missing instrumentation argument " + key, value != null && !value.isBlank());
        return value;
    }

    private static File copyStagedFixture(Instrumentation instrumentation, String path,
            String runId) throws Exception {
        assertTrue("fixture path contains unsupported characters",
                path.matches("/data/local/tmp/kse-code-cred-[A-Za-z0-9_-]+/[A-Za-z0-9._-]+"));
        assertTrue(path.contains(runId));
        ParcelFileDescriptor pipe = instrumentation.getUiAutomation()
                .executeShellCommand("cat " + path);
        File privateCopy = null;
        boolean keepCopy = false;
        try {
            privateCopy = File.createTempFile("kse-code-cred-", ".img",
                    instrumentation.getContext().getCacheDir());
            try (InputStream input = new FileInputStream(pipe.getFileDescriptor());
                    FileOutputStream output = new FileOutputStream(privateCopy)) {
                byte[] buffer = new byte[1024 * 1024];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (count != 0) output.write(buffer, 0, count);
                }
            }
            pipe.close();
            keepCopy = true;
            return privateCopy;
        } finally {
            if (!keepCopy && privateCopy != null) privateCopy.delete();
            if (pipe.getFileDescriptor().valid()) pipe.close();
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[1024 * 1024];
        try (FileInputStream input = new FileInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read != 0) digest.update(buffer, 0, read);
            }
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) hex.append(String.format(java.util.Locale.ROOT,
                "%02x", value & 0xff));
        return hex.toString();
    }

    private static ArtifactSource fileSource(File image) {
        return () -> {
            RandomAccessFile file = new RandomAccessFile(image, "r");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length)
                        throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException { file.close(); }
            };
        };
    }

    private static <T> T assertInstanceOf(Class<T> type, Object value) {
        assertTrue("Expected " + type.getSimpleName() + " but got " + value, type.isInstance(value));
        return type.cast(value);
    }

    private static String render(List<Aarch64Decoder.Operand> operands) {
        List<String> values = new ArrayList<>();
        for (Aarch64Decoder.Operand operand : operands) {
            if (operand instanceof Aarch64Decoder.Register register) {
                values.add("R:" + reg(register));
            } else if (operand instanceof Aarch64Decoder.Immediate immediate) {
                values.add("I:" + immediate.value());
            } else if (operand instanceof Aarch64Decoder.PcTarget target) {
                values.add("P:" + Long.toUnsignedString(target.addressBits(), 16));
            } else if (operand instanceof Aarch64Decoder.Memory memory) {
                values.add("M:" + reg(memory.base()) + ":" +
                        (memory.index() == null ? "-" : reg(memory.index())) + ":" +
                        memory.displacement() + ":" + memory.addressing());
                assertEquals(memory.addressing() != Aarch64Decoder.Addressing.OFFSET, memory.writeback());
            } else if (operand instanceof Aarch64Decoder.SystemRegister system) {
                values.add("S:" + system.name());
            } else if (operand instanceof Aarch64Decoder.MoveWideImmediate immediate) {
                values.add("MW:" + immediate.imm16() + ":" + immediate.shift());
            } else {
                throw new AssertionError(operand);
            }
        }
        return String.join(",", values);
    }

    private static String reg(Aarch64Decoder.Register register) {
        String name = switch (register.role()) {
            case GENERAL -> (register.width() == Aarch64Decoder.Width.X64 ? "X" : "W") + register.number();
            case STACK_POINTER -> register.width() == Aarch64Decoder.Width.X64 ? "SP" : "WSP";
            case ZERO -> register.width() == Aarch64Decoder.Width.X64 ? "XZR" : "WZR";
        };
        if (register.shift().kind() != Aarch64Decoder.ShiftKind.NONE)
            name += "/" + register.shift().kind() + register.shift().amount();
        if (register.extend().kind() != Aarch64Decoder.ExtendKind.NONE)
            name += "/" + register.extend().kind() + register.extend().amount();
        return name;
    }

    private static String renderPublic(List<Aarch64Instruction.Operand> operands) {
        List<String> values = new ArrayList<>();
        for (Aarch64Instruction.Operand operand : operands) {
            if (operand instanceof Aarch64Instruction.Register register) {
                values.add("R:" + publicReg(register));
            } else if (operand instanceof Aarch64Instruction.Immediate immediate) {
                values.add("I:" + immediate.value());
            } else if (operand instanceof Aarch64Instruction.PcTarget target) {
                values.add("P:" + Long.toUnsignedString(target.address().toBits(), 16));
            } else if (operand instanceof Aarch64Instruction.Memory memory) {
                values.add("M:" + publicReg(memory.base()) + ":" +
                        memory.index().map(CapstoneAndroidLoadTest::publicReg).orElse("-") + ":" +
                        memory.displacement() + ":" + memory.addressing());
                assertEquals(memory.addressing() != Aarch64Instruction.Addressing.OFFSET,
                        memory.writeback());
            } else if (operand instanceof Aarch64Instruction.SystemRegister system) {
                values.add("S:" + system.name());
            } else if (operand instanceof Aarch64Instruction.MoveWideImmediate immediate) {
                values.add("MW:" + immediate.imm16() + ":" + immediate.shift());
            } else throw new AssertionError(operand);
        }
        return String.join(",", values);
    }

    private static String publicReg(Aarch64Instruction.Register register) {
        String name = switch (register.role()) {
            case GENERAL -> (register.width() == Aarch64Instruction.Width.X64 ? "X" : "W")
                    + register.number();
            case STACK_POINTER -> register.width() == Aarch64Instruction.Width.X64 ? "SP" : "WSP";
            case ZERO -> register.width() == Aarch64Instruction.Width.X64 ? "XZR" : "WZR";
        };
        if (register.shift().kind() != Aarch64Instruction.ShiftKind.NONE)
            name += "/" + register.shift().kind() + register.shift().amount();
        if (register.extend().kind() != Aarch64Instruction.ExtendKind.NONE)
            name += "/" + register.extend().kind() + register.extend().amount();
        return name;
    }
}
