package io.github.nickji2019.kernelsymbolextractor.sample.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.android.AndroidKernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentGrade;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentRegister;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentSite;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentSiteState;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallArgumentTerminal;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallFunctionWindow;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeCallSymbolBinding;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeInput;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationTerminal;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeScanSummary;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSymbolBinding;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.InitializedValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutMember;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.MemberResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.CoordinateMapping;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfCodeRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfDataRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfSymbolTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;

public final class AndroidConsumerSmoke {
    private AndroidConsumerSmoke() {}

    public static CodeMemberRelationQuery commQuery(long textImageOffset, long callerStart,
            long callerEnd, long target) {
        return commQuery(textImageOffset, callerStart, callerEnd, "strscpy_pad", target);
    }

    public static CodeMemberRelationQuery commQuery(long textImageOffset, long callerStart,
            long callerEnd, String targetSymbol, long target) {
        return new CodeMemberRelationQuery(UInt64.fromBits(textImageOffset),
                Set.of(CodeMemberRelationId.COMM), List.of(new CodeSymbolBinding(
                CodeMemberRelationId.COMM, "TARGET", targetSymbol, UInt64.fromBits(target),
                SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)),
                List.of(new CodeFunctionWindow(CodeMemberRelationId.COMM,
                "bpf_get_current_comm", UInt64.fromBits(callerStart), UInt64.fromBits(callerEnd),
                SymbolAddressCoordinate.TEXT_RELATIVE)), "same prepared Image");
    }

    public static ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request, List<? extends KernelResource> resources,
            List<? extends ProviderCall<?>> calls) {
        return AndroidKernelExtractors.analyzer().analyzePrepared(request, resources, calls);
    }

    public static ExtractionOutcome<CombinedFactReport> analyzePreparedWithImageOffsets(
            AnalysisRequest request, List<? extends KernelResource> resources,
            java.util.Map<Arm64Image, UInt64> textImageOffsets,
            List<? extends ProviderCall<?>> calls) {
        return AndroidKernelExtractors.analyzer().analyzePrepared(request, resources, textImageOffsets, calls);
    }

    public static ExtractionOutcome<CodeCallArgumentReport> analyzeCodeCallArgument(
            Arm64Image image, CodeCallArgumentQuery query) {
        return AndroidKernelExtractors.analyzeCodeCallArgument(image, query);
    }

    public static ExtractionOutcome<CodeMemberRelationReport> analyzeCodeMemberRelations(
            Arm64Image image, CodeMemberRelationQuery query) {
        return AndroidKernelExtractors.analyzeCodeMemberRelations(image, query);
    }

    public static void verifyCodeCallArgumentFacadeIsLinked() {
        ExtractionOutcome<CodeCallArgumentReport> outcome = analyzeCodeCallArgument(null, null);
        if (!(outcome instanceof ExtractionOutcome.Rejected<CodeCallArgumentReport> rejected)
                || rejected.stage() != RejectionStage.REQUEST_VALIDATION
                || !"code_call_argument.null".equals(rejected.failure().detailCode().value()))
            throw new IllegalStateException("Android call-argument facade is not linked: " + outcome);
    }

    public static void verifyCodeReportsSurviveResourceClose() {
        byte[] bytes = resourceImage(256);
        ByteBuffer words = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        words.putInt(64, 0xd5384114).putInt(68, 0xf943c288).putInt(72, 0x911e0288)
                .putInt(76, 0xc89ffd15).putInt(80, 0xd65f03c0)
                .putInt(96, 0xd5384108).putInt(100, 0xf943c114).putInt(104, 0xd65f03c0)
                .putInt(128, 0xd2824680).putInt(132, 0x94000003);
        AtomicInteger closes = new AtomicInteger();
        CodeMemberRelationReport memberReport;
        CodeCallArgumentReport callReport;
        Arm64Image image;
        try (PreparedResources owner = prepareOne(
                KernelSource.arm64Image(resourceSource(bytes, closes)))) {
            image = (Arm64Image) owner.resources().get(0);
            CodeMemberRelationQuery memberQuery = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(CodeMemberRelationId.CRED), List.of(), List.of(
                    new CodeFunctionWindow(CodeMemberRelationId.CRED, "commit_creds",
                            UInt64.fromBits(64), UInt64.fromBits(84),
                            SymbolAddressCoordinate.TEXT_RELATIVE),
                    new CodeFunctionWindow(CodeMemberRelationId.CRED, "prepare_creds",
                            UInt64.fromBits(96), UInt64.fromBits(108),
                            SymbolAddressCoordinate.IMAGE_OFFSET)), null);
            ExtractionOutcome<CodeMemberRelationReport> member = analyzeCodeMemberRelations(image, memberQuery);
            if (!(member instanceof ExtractionOutcome.Completed<CodeMemberRelationReport> completed))
                throw new IllegalStateException("CRED facade did not complete: " + member);
            memberReport = completed.report();

            CodeCallArgumentQuery callQuery = new CodeCallArgumentQuery(UInt64.fromBits(0), List.of(
                    new CodeCallSymbolBinding("TEXT", "_text", UInt64.fromBits(0),
                            SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.CALLER_ASSERTION, true),
                    new CodeCallSymbolBinding("CALLER", "caller", UInt64.fromBits(128),
                            SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true),
                    new CodeCallSymbolBinding("TARGET", "target", UInt64.fromBits(144),
                            SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)),
                    List.of(new CodeCallFunctionWindow("caller", UInt64.fromBits(128),
                            UInt64.fromBits(136), SymbolAddressCoordinate.TEXT_RELATIVE)),
                    "same prepared Image", "caller", "target", CodeCallArgumentRegister.X0);
            callReport = completedCallArgument(image, callQuery).report();
        } catch (IOException failure) {
            throw new IllegalStateException("Code report resource close failed", failure);
        }
        if (closes.get() != 1) throw new IllegalStateException("Code report source close count");

        CodeMemberRelationResult relation = memberReport.relations().get(0);
        if (memberReport.terminal() != CodeRelationTerminal.COMPLETE
                || relation.status() != CodeRelationStatus.MATCH || !relation.usable()
                || relation.candidates().size() != 1
                || relation.candidates().get(0).byteOffset().toBits() != 0x780L
                || relation.candidates().get(0).observations().size() != 3
                || relation.candidates().get(0).observations().stream().anyMatch(observation ->
                        observation.encodedWordsLe().isEmpty()))
            throw new IllegalStateException("closed-owner CRED report mismatch: " + memberReport);
        if (callReport.terminal() != CodeCallArgumentTerminal.PARTIAL || callReport.sites().size() != 1
                || callReport.sites().get(0).callPc().toBits() != 132
                || callReport.sites().get(0).targetPc().toBits() != 144
                || callReport.sites().get(0).candidates().size() != 1
                || callReport.sites().get(0).candidates().get(0).rawValue().toBits() != 0x1234
                || callReport.sites().get(0).frontiers().stream().noneMatch(frontier ->
                        frontier.reasonCode().equals("all_paths_unproved")))
            throw new IllegalStateException("closed-owner call report mismatch: " + callReport);
        boolean rejectedAfterClose = false;
        try {
            image.readFully(64, 4);
        } catch (IllegalStateException expected) {
            rejectedAfterClose = true;
        } catch (IOException failure) {
            throw new IllegalStateException("Code report post-close read type", failure);
        }
        if (!rejectedAfterClose) throw new IllegalStateException("Code report image remained readable");
    }

    public static void verifyMoveWideDecoderParity() {
        int[] vectors = { 0x12800000, 0x129fffe4, 0x92a24681, 0xd2824681,
                0xf2f579a1, 0xaa0103e0, 0x52c00001, 0x12c00001 };
        byte[] imageBytes = resourceImage(128);
        ByteBuffer imageView = ByteBuffer.wrap(imageBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int index = 0; index < vectors.length; index++)
            imageView.putInt(64 + index * 4, vectors[index]);

        AtomicInteger scanCloses = new AtomicInteger();
        java.util.ArrayList<KernelRecord.CodeWord> words = new java.util.ArrayList<>();
        ExtractionOutcome<CodeScanSummary> scanned = AndroidKernelExtractors.scanCode(
                new CodeInput.Arm64Image(resourceSource(imageBytes, scanCloses), UInt64.fromBits(0)),
                new CodeRange(UInt64.fromBits(64), UInt64.fromBits(96)), record -> {
                    if (record instanceof KernelRecord.CodeWord word) words.add(word);
                });
        if (!(scanned instanceof ExtractionOutcome.Completed<CodeScanSummary> completed))
            throw new IllegalStateException("move-wide scan did not complete: " + scanned);
        CodeScanSummary summary = completed.report();
        if (summary.emittedWords() != 8 || summary.recognizedWords() != 6
                || summary.otherWords() != 0 || summary.undecodedWords() != 2
                || !summary.rawCoverageComplete() || words.size() != 8 || scanCloses.get() != 1)
            throw new IllegalStateException("move-wide scan coverage mismatch: " + summary);
        Aarch64Instruction.Mnemonic[] mnemonics = { Aarch64Instruction.Mnemonic.MOVN,
                Aarch64Instruction.Mnemonic.MOVN, Aarch64Instruction.Mnemonic.MOVN,
                Aarch64Instruction.Mnemonic.MOVZ, Aarch64Instruction.Mnemonic.MOVK,
                Aarch64Instruction.Mnemonic.MOV };
        int[] registers = { 0, 4, 1, 1, 1 };
        int[] immediates = { 0, 0xffff, 0x1234, 0x1234, 0xabcd };
        int[] shifts = { 0, 0, 16, 0, 48 };
        Aarch64Instruction.Width[] widths = { Aarch64Instruction.Width.W32,
                Aarch64Instruction.Width.W32, Aarch64Instruction.Width.X64,
                Aarch64Instruction.Width.X64, Aarch64Instruction.Width.X64 };
        for (int index = 0; index < words.size(); index++) {
            CodeWordRecord record = words.get(index).record();
            if (record.encodedWordLeBits() != vectors[index]
                    || record.textRelativePc().toBits() != 64L + index * 4L
                    || record.imageOffset().toBits() != 64L + index * 4L)
                throw new IllegalStateException("move-wide scan coordinate mismatch at " + index);
            if (index >= mnemonics.length) {
                if (!(record.decode() instanceof CodeWordRecord.Decode.Undecoded))
                    throw new IllegalStateException("reserved W32 lane was accepted at " + index);
                continue;
            }
            if (!(record.decode() instanceof CodeWordRecord.Decode.Recognized recognized)
                    || recognized.instruction().mnemonic() != mnemonics[index])
                throw new IllegalStateException("move-wide classification mismatch at " + index);
            if (index < 5) {
                var operands = recognized.instruction().operands();
                if (operands.size() != 2
                        || !(operands.get(0) instanceof Aarch64Instruction.Register register)
                        || register.number() != registers[index] || register.width() != widths[index]
                        || !(operands.get(1) instanceof Aarch64Instruction.MoveWideImmediate immediate)
                        || immediate.imm16() != immediates[index] || immediate.shift() != shifts[index])
                    throw new IllegalStateException("move-wide typed operands mismatch at " + index);
            } else {
                var operands = recognized.instruction().operands();
                if (operands.size() != 2
                        || !(operands.get(0) instanceof Aarch64Instruction.Register destination)
                        || destination.number() != 0 || destination.width() != Aarch64Instruction.Width.X64
                        || !(operands.get(1) instanceof Aarch64Instruction.Register source)
                        || source.number() != 1 || source.width() != Aarch64Instruction.Width.X64)
                    throw new IllegalStateException("register MOV typed operands mismatch");
            }
        }

        byte[] queryBytes = resourceImage(128);
        ByteBuffer.wrap(queryBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .putInt(64, 0x12800000).putInt(68, 0x94000003);
        AtomicInteger queryCloses = new AtomicInteger();
        ArtifactSource querySource = resourceSource(queryBytes, queryCloses);
        Arm64Image image = null;
        try (PreparedResources owner = prepareOne(
                KernelSource.arm64Image(querySource))) {
            image = (Arm64Image) owner.resources().get(0);
            if (image.origin().root() != querySource)
                throw new IllegalStateException("move-wide query source identity mismatch");
            CodeCallArgumentReport noCall = completedCallArgument(image, callQuery(68)).report();
            if (noCall.terminal() != CodeCallArgumentTerminal.COMPLETE
                    || !noCall.sites().isEmpty() || !noCall.diagnostics().isEmpty())
                throw new IllegalStateException("MOVN-only window was not complete: " + noCall);

            CodeCallArgumentReport withCall = completedCallArgument(image, callQuery(72)).report();
            if (withCall.terminal() != CodeCallArgumentTerminal.PARTIAL || withCall.sites().size() != 1)
                throw new IllegalStateException("MOVN call window terminal mismatch: " + withCall);
            CodeCallArgumentSite site = withCall.sites().get(0);
            if (site.callPc().toBits() != 68 || site.targetPc().toBits() != 80
                    || site.argumentRegister() != CodeCallArgumentRegister.X0
                    || site.state() != CodeCallArgumentSiteState.UNRESOLVED
                    || site.candidates().size() != 1
                    || site.candidates().get(0).rawValue().toBits() != 0x00000000ffffffffL
                    || site.candidates().get(0).grade() != CodeCallArgumentGrade.SITE_LOCAL_CONSTANT
                    || site.frontiers().stream().noneMatch(frontier ->
                            frontier.reasonCode().equals("all_paths_unproved")))
                throw new IllegalStateException("MOVN call candidate mismatch: " + site);
        } catch (IOException failure) {
            throw new IllegalStateException("move-wide query owner close failed", failure);
        }
        if (queryCloses.get() != 1) throw new IllegalStateException("move-wide query close count");
        boolean rejectedAfterClose = false;
        try {
            image.readFully(64, 4);
        } catch (IllegalStateException expected) {
            rejectedAfterClose = true;
        } catch (IOException failure) {
            throw new IllegalStateException("move-wide post-close read type", failure);
        }
        if (!rejectedAfterClose) throw new IllegalStateException("move-wide image remained readable after close");
    }

    private static ExtractionOutcome.Completed<CodeCallArgumentReport> completedCallArgument(
            Arm64Image image, CodeCallArgumentQuery query) {
        ExtractionOutcome<CodeCallArgumentReport> outcome = analyzeCodeCallArgument(image, query);
        if (!(outcome instanceof ExtractionOutcome.Completed<CodeCallArgumentReport> completed))
            throw new IllegalStateException("call-argument analysis did not complete: " + outcome);
        return completed;
    }

    private static CodeCallArgumentQuery callQuery(long callerEnd) {
        return new CodeCallArgumentQuery(UInt64.fromBits(0), List.of(
                new CodeCallSymbolBinding("TEXT", "_text", UInt64.fromBits(0),
                        SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.CALLER_ASSERTION, true),
                new CodeCallSymbolBinding("CALLER", "caller", UInt64.fromBits(64),
                        SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true),
                new CodeCallSymbolBinding("TARGET", "target", UInt64.fromBits(80),
                        SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.CALLER_ASSERTION, true)),
                List.of(new CodeCallFunctionWindow("caller", UInt64.fromBits(64),
                        UInt64.fromBits(callerEnd), SymbolAddressCoordinate.TEXT_RELATIVE)),
                "same prepared Image", "caller", "target", CodeCallArgumentRegister.X0);
    }

    public static ExtractionOutcome<ProviderFactReport> extractPreparedStaticData(
            AnalysisRequest request, Arm64Image image, FactReport dependencies, UInt64 textImageOffset) {
        return KernelExtractors.extractStaticData(request, image, dependencies, textImageOffset);
    }

    public static void verifyPreparedStaticDataFacade() {
        ExtractionOutcome<ProviderFactReport> outcome = extractPreparedStaticData(null, null, null, null);
        if (!(outcome instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected)
                || rejected.stage() != RejectionStage.REQUEST_VALIDATION
                || !"request.invalid/object.null".equals(rejected.failure().detailCode().value()))
            throw new IllegalStateException("prepared StaticData facade is not linked: " + outcome);

        byte[] imageBytes = resourceImage(256);
        ByteBuffer.wrap(imageBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(16, 256);
        imageBytes[64] = 0x5a;
        ArtifactSource imageSource = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return imageBytes.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(imageBytes, Math.toIntExact(offset), length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        FactQuery.InitializedObject object = FactQuery.initializedObject("init_android_smoke", "smoke", policy);
        FactQuery.StructLayout layout = FactQuery.structLayout(object.scope(), "smoke", policy);
        FactQuery.SymbolLookup symbol = FactQuery.symbol(object.scope(), object.symbolName(),
                AddressSpace.TEXT_RELATIVE, policy);
        AnalysisRequest request = AnalysisRequest.of(layout, symbol, object);
        ExtractorBuildIdentity producer = producerIdentity();
        LayoutType.StructType type = new LayoutType.StructType("smoke", UInt64.fromBits(1), List.of(
                new LayoutMember("value", UInt64.fromBits(0), 0,
                        new LayoutType.IntegerType(8, false))));
        ProviderFactReport btf = dependencyReport(request, layout, ProviderKind.BTF, SourceKind.RAW_BTF,
                DetectedFormat.RAW_BTF, new FactValue.StructLayoutValue(type), producer);
        ProviderFactReport symbols = dependencyReport(request, symbol, ProviderKind.SYMBOL,
                SourceKind.SYSTEM_MAP, DetectedFormat.SYMBOL_TEXT,
                new FactValue.AddressValue(UInt64.fromBits(64), AddressSpace.TEXT_RELATIVE), producer);
        FactReport dependencies = ((ExtractionOutcome.Completed<CombinedFactReport>) KernelExtractors.merge(
                request, List.of(btf, symbols))).report();
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.arm64Image(imageSource));
        if (!(preparation instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("prepared Image setup failed: " + preparation);
        try (PreparedResources owner = ready.resources()) {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            ExtractionOutcome<ProviderFactReport> decoded = extractPreparedStaticData(
                    request, image, dependencies, UInt64.fromBits(0));
            if (!(decoded instanceof ExtractionOutcome.Completed<ProviderFactReport> completed)
                    || completed.report().result(object).state() != FactState.VALUE
                    || completed.report().result(object).candidates().isEmpty())
                throw new IllegalStateException("prepared StaticData public call failed: " + decoded);
            FactValue.InitializedObjectValue value = (FactValue.InitializedObjectValue)
                    completed.report().result(object).candidates().get(0).value();
            MemberResult.Value member = (MemberResult.Value) value.value().members().get(0).read();
            if (((InitializedValue.IntegerValue) member.value()).bits().toBits() != 0x5aL)
                throw new IllegalStateException("prepared StaticData value mismatch");
        } catch (IOException failure) {
            throw new IllegalStateException("prepared Image close failed", failure);
        }
    }

    public static ExtractorBuildIdentity producerIdentity() {
        byte[] map = "1000 T build_identity_probe\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return map.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                return ByteChunk.copyOf(ByteBuffer.wrap(map, Math.toIntExact(offset), length)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() { }
        };
        FactQuery.SymbolLookup query = FactQuery.symbol("build_identity_probe", AddressSpace.STATIC_VIRTUAL,
                SymbolFilter.any(), new VerificationPolicy.RequireIndependentFamilies(1));
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.systemMap(source));
        if (!(preparation instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("provider identity setup failed: " + preparation);
        try (PreparedResources owner = ready.resources()) {
            ExtractionOutcome<ProviderFactReport> outcome = KernelExtractors.symbols().extract(
                    AnalysisRequest.of(query), owner.resources().get(0));
            if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed)
                return completed.report().producer();
            throw new IllegalStateException("provider identity extraction failed: " + outcome);
        } catch (IOException failure) {
            throw new IllegalStateException("provider identity owner close failed", failure);
        }
    }

    private static ProviderFactReport dependencyReport(AnalysisRequest request, FactQuery<?> declared,
            ProviderKind kind, SourceKind sourceKind, DetectedFormat format, FactValue value,
            ExtractorBuildIdentity producer) {
        ProviderAttempt provider = new ProviderAttempt(kind, ProviderTerminalState.COMPLETED,
                new StableCode("consumer.provider_completed"), producer, List.of());
        SourceAttempt source = new SourceAttempt(declared.scope(), sourceKind, format, SourceState.READY,
                new StableCode("consumer.source_ready"), UInt64.fromBits(1), provider);
        java.util.ArrayList<FactEntry<?>> entries = new java.util.ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (query.equals(declared)) entries.add(candidateEntry(query, value, source, kind));
            else entries.add(new FactEntry<>(query, new FactResult<>(FactState.UNSUPPORTED,
                    false, List.of(), List.of(), List.of())));
        }
        return new ProviderFactReport(request, producer, kind, entries, List.of(source), provider);
    }

    private static <T extends FactValue> FactEntry<T> candidateEntry(FactQuery<T> query, FactValue value,
            SourceAttempt source, ProviderKind kind) {
        T typed = query.valueClass().cast(value);
        CandidateEvidence evidence = new CandidateEvidence(query.factKind(),
                EvidenceMethod.forQuery(kind, query), source,
                new EvidenceLocation.ArtifactByteRange(UInt64.fromBits(0), UInt64.fromBits(1)), List.of());
        ValueCandidate<T> candidate = new ValueCandidate<>(typed, VerificationLevel.SINGLE_SOURCE,
                true, List.of(evidence));
        return new FactEntry<>(query, new FactResult<>(FactState.VALUE, true,
                List.of(candidate), List.of(), List.of()));
    }

    public static void verifyDeviceTreeScanContract() { DeviceTreeScanSmoke.verify(); }

    public static void verifyKernelResourcePreparationContract() {
        byte[] image = resourceImage(ByteChunk.MAX_BYTES + 16);
        byte[] boundary = { 11, 22, 33, 44, 55, 66, 77, 88 };
        System.arraycopy(boundary, 0, image, ByteChunk.MAX_BYTES - 3, boundary.length);
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = source(image, reads, closes, -1, false, false);
        PreparationOutcome outcome = KernelResources.prepare(KernelSource.arm64Image(source));
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("Image preparation failed: " + outcome);
        try (PreparedResources resources = ready.resources()) {
            Arm64Image prepared = (Arm64Image) resources.resources().get(0);
            requireBytes(new byte[] { 'A', 'R', 'M', 'd' }, bytes(prepared.readFully(56, 4)), "Image header");
            requireBytes(new byte[] { 0, 0, 0, 0 }, bytes(prepared.readFully(0, 4)), "zero offset");
            requireBytes(new byte[] { 0, 0, 0, 0 }, bytes(prepared.readFully(127, 4)), "nonsequential offset");
            requireBytes(new byte[] { 0 }, bytes(prepared.readFully(prepared.size() - 1, 1)), "last byte");
            byte[] left = bytes(prepared.readFully(ByteChunk.MAX_BYTES - 4L, 8));
            byte[] overlap = bytes(prepared.readFully(ByteChunk.MAX_BYTES - 2L, 8));
            for (int index = 0; index < 6; index++)
                if (left[index + 2] != overlap[index]) throw new IllegalStateException("overlap read mismatch");
            requireBytes(boundary, bytes(prepared.readFully(ByteChunk.MAX_BYTES - 3L, boundary.length)),
                    "cross-chunk boundary");
            if (prepared.readFully(1, ByteChunk.MAX_BYTES).size() != ByteChunk.MAX_BYTES)
                throw new IllegalStateException("maximum ByteChunk read mismatch");
            int readsBeforeOversize = reads.get();
            try {
                prepared.readFully(0, ByteChunk.MAX_BYTES + 1);
                throw new IllegalStateException("oversized read unexpectedly succeeded");
            } catch (IllegalArgumentException expected) { }
            if (reads.get() != readsBeforeOversize)
                throw new IllegalStateException("oversized read reached the source");
            int readsBeforePastEnd = reads.get();
            try {
                prepared.readFully(prepared.size(), 1);
                throw new IllegalStateException("past-end read unexpectedly succeeded");
            } catch (IllegalArgumentException expected) { }
            if (reads.get() != readsBeforePastEnd)
                throw new IllegalStateException("past-end read reached the source");
        } catch (IOException failure) {
            throw new IllegalStateException("Image owner close failed", failure);
        }
        if (closes.get() != 1) throw new IllegalStateException("Image source close count: " + closes.get());
        verifyKernelResourceFaultPriorities();
        verifyDirectResourcePreparation();
        verifyFdtResourcePreparation();
    }

    private static void verifyFdtResourcePreparation() {
        byte[] tree = fdtResourceBytes();
        AtomicInteger rawCloses = new AtomicInteger();
        verifyFdtSource(KernelSource.rawFdt(resourceSource(tree, rawCloses)), tree, DetectedFormat.FDT,
                0, tree.length, 0, rawCloses);
        AtomicInteger vendorCloses = new AtomicInteger();
        verifyFdtSource(KernelSource.vendorBoot(resourceSource(vendorBootResourceBytes(tree), vendorCloses)), tree,
                DetectedFormat.VENDOR_BOOT, 4096, tree.length, 0, vendorCloses);
        byte[] dtbo = dtboResourceBytes(tree);
        AtomicInteger dtboCloses = new AtomicInteger();
        PreparationOutcome dtboOutcome = KernelResources.prepare(KernelSource.dtbo(resourceSource(dtbo, dtboCloses)));
        if (!(dtboOutcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("DTBO preparation failed: " + dtboOutcome);
        FdtBlob dtboBlob;
        try (PreparedResources owner = ready.resources()) {
            dtboBlob = owner.resources().stream().filter(FdtBlob.class::isInstance)
                    .map(FdtBlob.class::cast).findFirst().orElseThrow();
            FdtBlob.DtboEntry entry = dtboBlob.dtboEntry().orElseThrow();
            if (entry.id() != 0x80000001L || entry.revision() != 0xffffffffL
                    || !entry.custom().equals(List.of(0L, 0x80000000L, 0xffffffffL, 3L))
                    || entry.declaredSize() != tree.length + 7L || dtboBlob.size() != tree.length
                    || dtboBlob.origin().sourceLength().toBits() != tree.length + 7L
                    || dtboBlob.childIndex().orElse(-1) != 0)
                throw new IllegalStateException("DTBO metadata or padded input span mismatch");
            verifyFdtBytes(dtboBlob, tree);
        } catch (IOException failure) { throw new IllegalStateException("DTBO owner close failed", failure); }
        verifyClosedFdt(dtboBlob, dtboCloses);
        AtomicInteger elfCloses = new AtomicInteger();
        verifyFdtSource(KernelSource.elfWithDeviceTrees(resourceSource(elfResourceBytes(tree), elfCloses)), tree,
                DetectedFormat.ELF, 4096, tree.length, null, elfCloses);
    }

    private static void verifyFdtSource(KernelSource selected, byte[] expected, DetectedFormat format,
            long expectedOffset, long expectedLength, Integer expectedChild, AtomicInteger closes) {
        PreparationOutcome outcome = KernelResources.prepare(selected);
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("FDT preparation failed: " + outcome);
        FdtBlob blob;
        try (PreparedResources owner = ready.resources()) {
            blob = owner.resources().stream().filter(FdtBlob.class::isInstance)
                    .map(FdtBlob.class::cast).findFirst().orElseThrow();
            if (blob.origin().format() != format || blob.origin().sourceOffset().toBits() != expectedOffset
                    || blob.origin().sourceLength().toBits() != expectedLength || blob.size() != expected.length)
                throw new IllegalStateException("FDT origin mismatch for " + selected.kind());
            if (expectedChild == null && blob.childIndex().isPresent()
                    || expectedChild != null && blob.childIndex().orElse(-1) != expectedChild)
                throw new IllegalStateException("FDT selector mismatch for " + selected.kind());
            verifyFdtBytes(blob, expected);
        } catch (IOException failure) { throw new IllegalStateException("FDT owner close failed", failure); }
        verifyClosedFdt(blob, closes);
    }

    private static void verifyClosedFdt(FdtBlob blob, AtomicInteger closes) {
        if (closes.get() != 1) throw new IllegalStateException("FDT source close count: " + closes.get());
        boolean rejected = false;
        try { blob.readFully(0, 1); }
        catch (IllegalStateException expected) { rejected = true; }
        catch (IOException failure) { throw new IllegalStateException("unexpected post-close read error", failure); }
        if (!rejected) throw new IllegalStateException("FDT read succeeded after owner close");
    }

    private static void verifyFdtBytes(FdtBlob blob, byte[] expected) throws IOException {
        requireBytes(java.util.Arrays.copyOfRange(expected, 0, 8), bytes(blob.readFully(0, 8)), "FDT header");
        requireBytes(java.util.Arrays.copyOfRange(expected, 64, 72), bytes(blob.readFully(64, 8)), "FDT nonsequential read");
        requireBytes(java.util.Arrays.copyOfRange(expected, 68, 72), bytes(blob.readFully(68, 4)), "FDT boundary read");
        byte[] a = bytes(blob.readFully(0, 8));
        byte[] b = bytes(blob.readFully(4, 8));
        for (int i = 0; i < 4; i++) if (a[i + 4] != b[i])
            throw new IllegalStateException("FDT overlapping read mismatch");
        try { blob.readFully(blob.size(), 1); throw new IllegalStateException("FDT past-end read succeeded"); }
        catch (IllegalArgumentException expectedFailure) { }
    }

    private static ArtifactSource resourceSource(byte[] data, AtomicInteger closes) {
        AtomicInteger reads = new AtomicInteger();
        return source(data, reads, closes, -1, false, false);
    }

    private static byte[] fdtResourceBytes() {
        byte[] bytes = new byte[72];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.BIG_ENDIAN);
        b.putInt(0, 0xd00dfeed).putInt(4, 72).putInt(8, 56).putInt(12, 72)
                .putInt(16, 40).putInt(20, 17).putInt(24, 16).putInt(32, 0).putInt(36, 16);
        b.putInt(56, 1).putInt(60, 0).putInt(64, 2).putInt(68, 9);
        return bytes;
    }

    private static byte[] vendorBootResourceBytes(byte[] tree) {
        int offset = 4096;
        byte[] bytes = new byte[offset + tree.length];
        System.arraycopy("VNDRBOOT".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, bytes, 0, 8);
        ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(8, 3).putInt(12, 4096)
                .putInt(24, 0).putInt(2096, 2112).putInt(2100, tree.length);
        System.arraycopy(tree, 0, bytes, offset, tree.length);
        return bytes;
    }

    private static byte[] dtboResourceBytes(byte[] tree) {
        int offset = 64, declared = tree.length + 7;
        byte[] bytes = new byte[offset + declared];
        ByteBuffer b = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.BIG_ENDIAN);
        b.putInt(0, 0xd7b7ab1e).putInt(4, bytes.length).putInt(8, 32).putInt(12, 32)
                .putInt(16, 1).putInt(20, 32).putInt(24, 4096).putInt(28, 0);
        b.putInt(32, declared).putInt(36, offset).putInt(40, 0x80000001).putInt(44, 0xffffffff)
                .putInt(48, 0).putInt(52, 0x80000000).putInt(56, 0xffffffff).putInt(60, 3);
        System.arraycopy(tree, 0, bytes, offset, tree.length);
        return bytes;
    }

    private static byte[] elfResourceBytes(byte[] tree) {
        int phoff = 64, segmentOffset = 4096;
        byte[] bytes = new byte[segmentOffset + tree.length];
        bytes[0] = 0x7f; bytes[1] = 'E'; bytes[2] = 'L'; bytes[3] = 'F';
        bytes[4] = 2; bytes[5] = 1; bytes[6] = 1;
        ByteBuffer b = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(16, 2).putInt(20, 1).putLong(32, phoff).putShort(52, (short) 64)
                .putShort(54, (short) 56).putShort(56, (short) 1);
        b.putInt(phoff, 1).putLong(phoff + 8, segmentOffset).putLong(phoff + 32, tree.length)
                .putLong(phoff + 40, tree.length);
        System.arraycopy(tree, 0, bytes, segmentOffset, tree.length);
        return bytes;
    }

    private static void verifyDirectResourcePreparation() {
        assertDirectBtf(SourceKind.RAW_BTF);
        assertDirectBtf(SourceKind.SYSFS_BTF_VMLINUX);
        assertMalformedDirectAttempt(new byte[] {(byte) 0x9f, (byte) 0xeb},
                source -> KernelSource.rawBtf(source, BtfTarget.AARCH64_LE));
        assertMalformedDirectAttempt(new byte[] {(byte) 0x9f, (byte) 0xeb},
                source -> KernelSource.sysfsBtf(source, BtfTarget.AARCH64_LE));
        assertMalformedDirectAttempt("0 T bad\u00a0name\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                KernelSource::systemMap);
        assertMalformedDirectAttempt("0 T bad\u00a0name\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                source -> KernelSource.kallsymsText(source, AddressSpace.RUNTIME_VIRTUAL));
        assertMalformedDirectAttempt("0 T bad\u00a0name\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                KernelSource::procKallsyms);
        assertDirectText(SourceKind.SYSTEM_MAP, AddressSpace.STATIC_VIRTUAL, "0 T _stext\n");
        assertDirectText(SourceKind.KALLSYMS_TEXT, AddressSpace.RUNTIME_VIRTUAL,
                "ffffffffffffffff T _text\n");
        assertDirectText(SourceKind.PROC_KALLSYMS, AddressSpace.RUNTIME_VIRTUAL, "0 T _text [mod]\n");
        verifyElfVmlinuxPreparation();
    }

    private static void verifyElfVmlinuxPreparation() {
        byte[] elf = elfVmlinuxBytes();
        AtomicInteger reads = new AtomicInteger(); AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = source(elf, reads, closes, -1, false, false);
        PreparationOutcome outcome = KernelResources.prepare(KernelSource.elfVmlinux(source));
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("ELF preparation failed: " + outcome);
        try (PreparedResources owner = ready.resources()) {
            if (owner.resources().size() != 4) throw new IllegalStateException("ELF view count");
            if (!owner.attempts().stream().skip(1).map(ResourceAttempt::childIndex)
                    .collect(Collectors.toList())
                    .equals(List.of(2, 3, 5, 6))) throw new IllegalStateException("ELF attempt order");
            ElfSymbolTable symbols = null; ElfCodeRegion code = null; ElfDataRegion data = null; BtfTable btf = null;
            for (KernelResource resource : owner.resources()) {
                if (resource instanceof ElfSymbolTable value) symbols = value;
                else if (resource instanceof ElfCodeRegion value) code = value;
                else if (resource instanceof ElfDataRegion value) data = value;
                else if (resource instanceof BtfTable value) btf = value;
            }
            if (symbols == null || code == null || data == null || btf == null)
                throw new IllegalStateException("ELF public view types");
            if (symbols.sectionIndex() != 3 || symbols.elfMachine() != 183
                    || symbols.addressSpace() != AddressSpace.STATIC_VIRTUAL
                    || code.sectionIndex() != 5 || data.sectionIndex() != 6 || btf.sectionIndex().orElse(-1) != 2)
                throw new IllegalStateException("ELF section metadata");
            verifyElfCoordinates(btf, source, 556, 25, DetectedFormat.RAW_BTF,
                    ArtifactConversionOperation.ELF_BTF_SECTION);
            verifyElfCoordinates(symbols, source, 581, 24, DetectedFormat.ELF_SYMBOL_TABLE,
                    ArtifactConversionOperation.ELF_SECTION_SLICE);
            verifyElfCoordinates(code, source, 606, 16, DetectedFormat.ELF_CODE_REGION,
                    ArtifactConversionOperation.ELF_SECTION_SLICE);
            verifyElfCoordinates(data, source, 622, 16, DetectedFormat.ELF_DATA_REGION,
                    ArtifactConversionOperation.ELF_SECTION_SLICE);
            requireBytes(new byte[] { (byte) 0x9f, (byte) 0xeb, 1, 0 }, bytes(btf.readFully(0, 4)), "ELF BTF start");
            requireBytes(new byte[] { 0, 0, 0, 0 }, bytes(btf.readFully(21, 4)), "ELF BTF end boundary");
            requireBytes(new byte[] { 0, 0, 0, 0 }, bytes(symbols.readFully(0, 4)), "ELF symbol sentinel");
            requireBytes(new byte[] { 0, 0, 0, 0 }, bytes(symbols.readFully(20, 4)), "ELF symbol end boundary");
            requireBytes(new byte[] { 0x7f, 0x7e, 0x7d, 0x7c }, bytes(code.readFully(0, 4)), "ELF code prefix");
            requireBytes(new byte[] { 0x7b, 0x7a, 0x79, 0x78, 0x77, 0x76, 0x75, 0x74 },
                    bytes(code.readFully(4, 8)), "ELF overlapping code window");
            requireBytes(new byte[] { 0x70 }, bytes(code.readFully(15, 1)), "ELF code end boundary");
            requireBytes(new byte[] { 16, 17, 18, 19 }, bytes(data.readFully(0, 4)), "ELF data prefix");
            requireBytes(new byte[] { 28, 29, 30, 31 }, bytes(data.readFully(12, 4)), "ELF data random window");
            requireBytes(new byte[] { 31 }, bytes(data.readFully(15, 1)), "ELF data end boundary");
        } catch (IOException failure) { throw new IllegalStateException("ELF owner close failed", failure); }
        if (closes.get() != 1) throw new IllegalStateException("ELF root close count: " + closes.get());
    }

    private static void verifyElfCoordinates(KernelResource resource, ArtifactSource source, long inputOffset,
            long inputLength, DetectedFormat stepFormat, ArtifactConversionOperation operation) {
        ResourceOrigin origin = resource.origin();
        if (origin.root() != source || origin.sourceKind() != SourceKind.ELF_VMLINUX
                || origin.format() != DetectedFormat.ELF || origin.sourceOffset().toBits() != inputOffset
                || origin.sourceLength().toBits() != inputLength || origin.steps().size() != 1
                || origin.mappings().size() != 1)
            throw new IllegalStateException("ELF origin mismatch for " + resource.getClass().getSimpleName());
        ArtifactConversionStep step = origin.steps().get(0);
        if (step.operation() != operation || step.inputOffset().toBits() != inputOffset
                || step.inputLength().toBits() != inputLength || step.outputFormat() != stepFormat
                || step.outputByteCount().toBits() != resource.size())
            throw new IllegalStateException("ELF conversion step mismatch");
        if (!(origin.mappings().get(0) instanceof CoordinateMapping.Exact exact)
                || exact.inputOffset().toBits() != inputOffset || exact.outputOffset().toBits() != 0
                || exact.length().toBits() != resource.size())
            throw new IllegalStateException("ELF mapping mismatch");
    }

    private static byte[] elfVmlinuxBytes() {
        byte[] names = { 0, '.', 's','h','s','t','r','t','a','b',0,'.','B','T','F',0,'.','s','y','m','t','a','b',0,
                '.', 's','t','r','t','a','b',0,'.','t','e','x','t',0,'.','d','a','t','a',0 };
        int shoff = 64, count = 7, nameOff = shoff + count * 64, btfOff = nameOff + names.length;
        int symOff = btfOff + 25, strOff = symOff + 24, textOff = strOff + 1, dataOff = textOff + 16;
        ByteBuffer elf = ByteBuffer.allocate(dataOff + 16).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        elf.put(0,(byte)0x7f).put(1,(byte)'E').put(2,(byte)'L').put(3,(byte)'F');
        elf.put(4,(byte)2).put(5,(byte)1).put(6,(byte)1).putShort(16,(short)3).putShort(18,(short)183)
                .putInt(20,1).putLong(40,shoff).putShort(52,(short)64).putShort(58,(short)64)
                .putShort(60,(short)count).putShort(62,(short)1);
        section(elf, shoff, 1, nameIndex(names, ".shstrtab"), 3, 0, 0, nameOff, names.length, 0, 0, 1, 0);
        section(elf, shoff, 2, nameIndex(names, ".BTF"), 1, 2, 0, btfOff, 25, 0, 0, 1, 0);
        section(elf, shoff, 3, nameIndex(names, ".symtab"), 2, 0, 0, symOff, 24, 4, 0, 8, 24);
        section(elf, shoff, 4, nameIndex(names, ".strtab"), 3, 0, 0, strOff, 1, 0, 0, 1, 0);
        section(elf, shoff, 5, nameIndex(names, ".text"), 1, 6, 0x1000, textOff, 16, 0, 0, 4, 0);
        section(elf, shoff, 6, nameIndex(names, ".data"), 1, 2, 0x2000, dataOff, 16, 0, 0, 4, 0);
        elf.position(nameOff);
        elf.put(names);
        elf.put(btfOff,(byte)0x9f).put(btfOff+1,(byte)0xeb).put(btfOff+2,(byte)1)
                .putInt(btfOff+4,24).putInt(btfOff+8,0).putInt(btfOff+12,0)
                .putInt(btfOff+16,0).putInt(btfOff+20,1).put(btfOff+24,(byte)0);
        for (int i=0;i<16;i++) { elf.put(textOff+i,(byte)(0x7f-i)); elf.put(dataOff+i,(byte)(i+16)); }
        return elf.array();
    }
    private static int nameIndex(byte[] names, String value) {
        byte[] needle = value.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        outer: for (int i=1;i+needle.length<names.length;i++) {
            for (int j=0;j<needle.length;j++) if (names[i+j] != needle[j]) continue outer;
            if (names[i+needle.length] == 0) return i;
        }
        throw new IllegalArgumentException("missing ELF name: " + value);
    }
    private static void section(ByteBuffer elf, int table, int index, int name, int type, long flags,
            long address, long offset, long size, int link, int info, int align, int entrySize) {
        int p = table + index * 64; elf.putInt(p,name).putInt(p+4,type).putLong(p+8,flags)
                .putLong(p+16,address).putLong(p+24,offset).putLong(p+32,size)
                .putInt(p+40,link).putInt(p+44,info).putLong(p+48,align).putLong(p+56,entrySize);
    }

    static void verifyMetadataAvailability() {
        var size = FactQuery.typeSize("int");
        var strict = FactQuery.typeSize("int", new VerificationPolicy.RequireIndependentFamilies(2));
        var missing = FactQuery.typeSize("absent");
        var empty = completedReport(AnalysisRequest.of(size), List.of());
        checkNoValue(empty.result(size), false, FactAttempt.State.NO_INPUT, "analysis.no_input");

        // A raw table with one 4-byte integer type and no other declarations.
        byte[] table = ByteBuffer.allocate(45).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 0xeb9f).put((byte) 1).put((byte) 0)
                .putInt(24).putInt(0).putInt(16).putInt(16).putInt(5)
                .putInt(1).putInt(1 << 24).putInt(4).putInt(32).put(ascii("\0int\0")).array();
        // Direct calls own and close each source; configuration remains reusable and input-free.
        var directCloses = new AtomicInteger();
        var directQuery = FactQuery.typeSize("int", ProviderKind.BTF);
        var directSource = KernelSource.rawBtf(resourceSource(table, directCloses), BtfTarget.AARCH64_LE);
        var single = KernelExtractors.extract(directSource, directQuery);
        var multiple = KernelExtractors.extract(List.of(directSource,
                KernelSource.rawBtf(resourceSource(table, directCloses), BtfTarget.AARCH64_LE)), directQuery);
        var callerRule = CodeRules.memberOffset("example", "length", CodePatterns.returnedLoad(
                "example_length", CodePatterns.argument(0), ScalarWidth.U32));
        var configured = KernelExtractors.withCodeRules(CodeRules.builtin(), callerRule)
                .extract(directSource, directQuery);
        for (var materialized : List.of(single, multiple, configured)) {
            var directResult = materialized.result(directQuery);
            if (!directResult.usable() || directResult.candidates().get(0).value().value().toBits() != 4)
                throw new IllegalStateException("direct extraction example failed: " + directResult);
        }
        if (directCloses.get() != 4) throw new IllegalStateException("direct calls leaked a source lease");

        var closes = new AtomicInteger();
        CombinedFactReport typed;
        try (var owner = prepareOne(KernelSource.rawBtf(resourceSource(table, closes), BtfTarget.AARCH64_LE))) {
            typed = completedReport(AnalysisRequest.of(size, strict, missing), owner.resources());
        } catch (IOException failure) {
            throw new IllegalStateException("type table close failed", failure);
        }
        if (closes.get() != 1) throw new IllegalStateException("table source close count");
        for (var query : List.of(size, strict)) {
            var result = typed.result(query);
            if (result.state() != FactState.VALUE || !result.complete() || result.usable() != (query == size)
                    || result.candidates().size() != 1
                    || result.candidates().get(0).value().value().toBits() != 4
                    || result.candidates().get(0).policySatisfied() != (query == size))
                throw new IllegalStateException("unexpected type result for " + query);
        }
        checkNoValue(typed.result(missing), true, FactAttempt.State.MISS, "btf.not_found");

        var label = FactQuery.symbol("demo_item", AddressSpace.STATIC_VIRTUAL);
        var independent = FactQuery.symbol("demo_item", AddressSpace.RUNTIME_VIRTUAL);
        var imageCloses = new AtomicInteger();
        var textCloses = new AtomicInteger();
        var otherCloses = new AtomicInteger();
        byte[] row = ascii("0000000000001200 D demo_item\n");
        CombinedFactReport mixed;
        try (var image = prepareOne(KernelSource.arm64Image(resourceSource(resourceImage(256), imageCloses)));
             var text = prepareOne(KernelSource.systemMap(resourceSource(row, textCloses)));
             var other = prepareOne(KernelSource.kallsymsText(resourceSource(row, otherCloses),
                     AddressSpace.RUNTIME_VIRTUAL))) {
            mixed = completedReport(AnalysisRequest.of(size, label, independent),
                    List.of(image.resources().get(0), text.resources().get(0), other.resources().get(0)));
        } catch (IOException failure) {
            throw new IllegalStateException("mixed source close failed", failure);
        }
        if (imageCloses.get() != 1 || textCloses.get() != 1 || otherCloses.get() != 1)
            throw new IllegalStateException("mixed source close count");
        var absent = mixed.result(size);
        checkNoValue(absent, false, FactAttempt.State.UNAVAILABLE, "btf.no_table");
        if (!(absent.attempts().get(0) instanceof FactAttempt.FromSource attempt)
                || attempt.source().state() != SourceState.BTF_ABSENT)
            throw new IllegalStateException("missing table lost its source state");
        // The Image also participates in the static query, but not in the runtime query.
        var shared = mixed.result(label);
        if (shared.attempts().stream().noneMatch(item -> item instanceof FactAttempt.FromSource source
                && source.state() == FactAttempt.State.UNAVAILABLE
                && source.source().sourceKind() == SourceKind.ARM64_IMAGE
                && source.source().state() == SourceState.FORMAT_UNSUPPORTED
                && source.reason().value().equals("symbol.image_size_unavailable")))
            throw new IllegalStateException("missing Image attempt: " + shared.attempts());
        checkTextResult(shared, SourceKind.SYSTEM_MAP, false);
        checkTextResult(mixed.result(independent), SourceKind.KALLSYMS_TEXT, true);
    }

    private static void checkTextResult(FactResult<FactValue.AddressValue> result, SourceKind kind, boolean complete) {
        if (result.state() != FactState.VALUE || result.complete() != complete || result.usable() != complete
                || result.candidates().size() != 1 || !result.candidates().get(0).policySatisfied()
                || result.candidates().get(0).value().value().toBits() != 0x1200
                || result.candidates().get(0).evidence().get(0).source().sourceKind() != kind)
            throw new IllegalStateException("unexpected " + kind + " result: " + result.state()
                    + ", complete=" + result.complete() + ", attempts=" + result.attempts());
    }

    private static PreparedResources prepareOne(KernelSource source) throws IOException {
        var outcome = KernelResources.prepare(source);
        if (!(outcome instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("preparation did not complete for " + source.kind());
        if (ready.resources().resources().size() != 1) {
            ready.resources().close();
            throw new IllegalStateException("expected one resource for " + source.kind());
        }
        return ready.resources();
    }

    private static CombinedFactReport completedReport(AnalysisRequest request, List<? extends KernelResource> inputs) {
        var outcome = analyzePrepared(request, inputs, List.of());
        if (!(outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done))
            throw new IllegalStateException("metadata analysis did not complete: " + outcome);
        return done.report();
    }

    private static void checkNoValue(FactResult<?> result, boolean complete, FactAttempt.State state, String reason) {
        if (result.state() != FactState.NO_CANDIDATE || result.complete() != complete
                || result.usable() || !result.candidates().isEmpty() || result.attempts().size() != 1
                || result.attempts().get(0).state() != state
                || !reason.equals(result.attempts().get(0).reason().value()))
            throw new IllegalStateException("expected " + reason + ", got " + result.state() + " " + result.attempts());
    }

    private static void assertDirectBtf(SourceKind kind) {
        byte[] btf = new byte[25];
        java.nio.ByteBuffer header = java.nio.ByteBuffer.wrap(btf).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        btf[0] = (byte) 0x9f; btf[1] = (byte) 0xeb; btf[2] = 1;
        header.putInt(4, 24); header.putInt(8, 0); header.putInt(12, 0);
        header.putInt(16, 0); header.putInt(20, 1);
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger btfCloses = new AtomicInteger();
        ArtifactSource input = source(btf, reads, btfCloses, -1, false, false);
        KernelSource btfSource = kind == SourceKind.RAW_BTF
                ? KernelSource.rawBtf(input, BtfTarget.AARCH64_LE)
                : KernelSource.sysfsBtf(input, BtfTarget.AARCH64_LE);
        PreparationOutcome btfOutcome = KernelResources.prepare(btfSource);
        if (!(btfOutcome instanceof PreparationOutcome.Ready btfReady)
                || btfReady.resources().resources().size() != 1
                || !(btfReady.resources().resources().get(0) instanceof BtfTable table))
            throw new IllegalStateException(kind + " preparation mismatch: " + btfOutcome);
        if (table.target() != BtfTarget.AARCH64_LE || table.endianness() != Endianness.LITTLE
                || table.size() != btf.length || table.origin().root() != btfSource.source()
                || table.origin().sourceKind() != kind
                || table.origin().format() != DetectedFormat.RAW_BTF)
            throw new IllegalStateException(kind + " metadata mismatch");
        requireBytes(new byte[] {(byte) 0x9f, (byte) 0xeb, 1, 0},
                bytes(readResource(table, 0, 4)), kind + " prefix");
        requireBytes(new byte[] {1, 0, 0, 0}, bytes(readResource(table, 20, 4)), kind + " tail");
        int beforeInvalid = reads.get();
        assertRejectedRead(table, table.size(), 1);
        assertRejectedRead(table, 0, ByteChunk.MAX_BYTES + 1);
        if (reads.get() != beforeInvalid) throw new IllegalStateException(kind + " invalid read reached source");
        closeDirectOwner(btfReady.resources(), table, btfCloses, kind.toString());
    }

    private static void assertRejectedRead(KernelResource resource, long offset, int length) {
        try { resource.readFully(offset, length); }
        catch (IllegalArgumentException expected) { return; }
        catch (IOException failure) { throw new IllegalStateException("wrong rejected-read exception", failure); }
        throw new IllegalStateException("invalid direct resource read succeeded");
    }

    private static void assertMalformedDirectAttempt(byte[] input,
            Function<ArtifactSource, KernelSource> factory) {
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger opens = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource root = () -> {
            opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return input.length; }
                @Override public ByteChunk readFully(long offset, int length) {
                    reads.incrementAndGet();
                    return ByteChunk.copyOf(java.nio.ByteBuffer.wrap(input,
                            Math.toIntExact(offset), length).slice().asReadOnlyBuffer());
                }
                @Override public void close() { closes.incrementAndGet(); }
            };
        };
        KernelSource source = factory.apply(root);
        PreparationOutcome outcome = KernelResources.prepare(source);
        if (!(outcome instanceof PreparationOutcome.Ready ready) || !ready.resources().resources().isEmpty())
            throw new IllegalStateException("malformed direct source did not return empty Ready: " + outcome);
        ResourceAttempt attempt = ready.resources().attempts().get(0);
        boolean btf = source.kind() == SourceKind.RAW_BTF || source.kind() == SourceKind.SYSFS_BTF_VMLINUX;
        if (attempt.root() != root || attempt.state() != (btf ? SourceState.BTF_CORRUPT : SourceState.SOURCE_CORRUPT)
                || !((btf ? "btf.malformed" : "symbol.text_malformed").equals(attempt.code().value())))
            throw new IllegalStateException("malformed direct attempt mismatch: " + attempt);
        if (opens.get() != 1) throw new IllegalStateException("malformed direct open count: " + opens.get());
        try { ready.resources().close(); }
        catch (IOException failure) { throw new IllegalStateException("malformed direct close failed", failure); }
        if (closes.get() != 1) throw new IllegalStateException("malformed direct close count: " + closes.get());
    }

    private static void assertDirectText(SourceKind kind, AddressSpace expectedSpace, String expectedText) {
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        byte[] expected = ascii(expectedText);
        ArtifactSource counted = source(expected, reads, closes, -1, false, false);
        KernelSource direct = switch (kind) {
            case SYSTEM_MAP -> KernelSource.systemMap(counted);
            case KALLSYMS_TEXT -> KernelSource.kallsymsText(counted, expectedSpace);
            case PROC_KALLSYMS -> KernelSource.procKallsyms(counted);
            default -> throw new IllegalArgumentException("unexpected direct text source");
        };
        PreparationOutcome outcome = KernelResources.prepare(direct);
        if (!(outcome instanceof PreparationOutcome.Ready ready)
                || ready.resources().resources().size() != 1
                || !(ready.resources().resources().get(0) instanceof SymbolText symbols))
            throw new IllegalStateException("symbol text preparation mismatch: " + outcome);
        if (symbols.addressSpace() != expectedSpace || symbols.size() != expected.length
                || symbols.origin().root() != direct.source()
                || symbols.origin().sourceKind() != direct.kind()
                || symbols.origin().format() != DetectedFormat.SYMBOL_TEXT)
            throw new IllegalStateException("symbol text metadata mismatch: " + direct.kind());
        requireBytes(java.util.Arrays.copyOfRange(expected, 2, Math.min(6, expected.length)),
                bytes(readResource(symbols, 2, Math.min(4, expected.length - 2))), direct.kind() + " window");
        requireBytes(new byte[] { expected[expected.length - 1] },
                bytes(readResource(symbols, expected.length - 1, 1)), direct.kind() + " last byte");
        int beforeInvalid = reads.get();
        assertRejectedRead(symbols, symbols.size(), 1);
        assertRejectedRead(symbols, 0, ByteChunk.MAX_BYTES + 1);
        if (reads.get() != beforeInvalid) throw new IllegalStateException(direct.kind() + " invalid read reached source");
        closeDirectOwner(ready.resources(), symbols, closes, direct.kind().toString());
    }

    private static void closeDirectOwner(PreparedResources owner, KernelResource resource,
            AtomicInteger closes, String label) {
        try { owner.close(); } catch (IOException failure) {
            throw new IllegalStateException(label + " close failed", failure);
        }
        if (closes.get() != 1) throw new IllegalStateException(label + " close count: " + closes.get());
        boolean rejected = false;
        try { resource.readFully(0, 1); }
        catch (IllegalStateException expected) { rejected = true; }
        catch (IOException failure) { throw new IllegalStateException(label + " post-close read type", failure); }
        if (!rejected) throw new IllegalStateException(label + " read succeeded after close");
    }

    private static ByteChunk readResource(KernelResource resource, long offset, int length) {
        try { return resource.readFully(offset, length); }
        catch (IOException failure) { throw new IllegalStateException("direct resource read failed", failure); }
    }

    private static byte[] ascii(String text) { return text.getBytes(java.nio.charset.StandardCharsets.US_ASCII); }

    public static void verifyKernelResourceFaultPriorities() {
        byte[] image = resourceImage(128);
        ArtifactSource openFailure = () -> { throw new IOException("open"); };
        expectFailure(KernelResources.prepare(KernelSource.arm64Image(openFailure)),
                FailureStage.RESOURCE, "resource.open_failed");

        AtomicInteger readCloses = new AtomicInteger();
        ArtifactSource readFailure = source(image, new AtomicInteger(), readCloses, 1, false, false);
        expectFailure(KernelResources.prepare(KernelSource.arm64Image(readFailure)),
                FailureStage.RESOURCE, "resource.read_failed");
        if (readCloses.get() != 1) throw new IllegalStateException("read failure did not close source");

        AtomicInteger interruptReadCalls = new AtomicInteger();
        AtomicInteger interruptReadCloses = new AtomicInteger();
        ArtifactSource interruptReadFailure = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return image.length; }
            @Override public ByteChunk readFully(long offset, int length) throws IOException {
                interruptReadCalls.incrementAndGet();
                Thread.currentThread().interrupt();
                throw new IOException("interrupted read");
            }
            @Override public void close() { interruptReadCloses.incrementAndGet(); }
        };
        Thread.interrupted();
        try {
            PreparationOutcome cancelled = KernelResources.prepare(KernelSource.arm64Image(interruptReadFailure));
            if (!(cancelled instanceof PreparationOutcome.Cancelled) || interruptReadCalls.get() != 1
                    || interruptReadCloses.get() != 1 || !Thread.currentThread().isInterrupted())
                throw new IllegalStateException("acquired-lease interrupt/read cancellation mismatch: " + cancelled);
        } finally { Thread.interrupted(); }

        ArtifactSource shortRead = source(image, new AtomicInteger(), new AtomicInteger(), 0, true, false);
        expectFailure(KernelResources.prepare(KernelSource.arm64Image(shortRead)),
                FailureStage.COORDINATION, "input.source_contract");

        try {
            ByteArrayOutputStream encoded = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(encoded)) { gzip.write(image); }
            AtomicInteger compressedReads = new AtomicInteger();
            AtomicInteger compressedCloses = new AtomicInteger();
            ArtifactSource failDuringDecode = source(encoded.toByteArray(), compressedReads,
                    compressedCloses, 3, false, false);
            expectFailure(KernelResources.prepare(KernelSource.arm64Image(failDuringDecode)),
                    FailureStage.RESOURCE, "resource.read_failed");
            if (compressedReads.get() < 3 || compressedCloses.get() != 1)
                throw new IllegalStateException("decode read fault/source close behavior mismatch");
        } catch (IOException failure) { throw new IllegalStateException("cannot build gzip fixture", failure); }

        AtomicInteger cleanupCloses = new AtomicInteger();
        ArtifactSource cleanupAfterInterrupt = source(image, new AtomicInteger(), cleanupCloses,
                1, false, true);
        try {
            PreparationOutcome interrupted = KernelResources.prepare(KernelSource.arm64Image(cleanupAfterInterrupt));
            expectFailure(interrupted, FailureStage.CLEANUP, "resource.cleanup_failed");
            if (!Thread.currentThread().isInterrupted() || cleanupCloses.get() != 1)
                throw new IllegalStateException("cleanup failure lost cancellation or source close");
        } finally { Thread.interrupted(); }

        AtomicInteger closeFaults = new AtomicInteger();
        ArtifactSource closeFailure = source(image, new AtomicInteger(), closeFaults, -1, false, true);
        PreparationOutcome result = KernelResources.prepare(KernelSource.arm64Image(closeFailure));
        if (!(result instanceof PreparationOutcome.Ready ready))
            throw new IllegalStateException("close-fault source should prepare: " + result);
        try {
            ready.resources().close();
            throw new IllegalStateException("source close fault unexpectedly succeeded");
        } catch (IOException expected) {
            if (!"injected close failure".equals(expected.getMessage()) || closeFaults.get() != 1)
                throw new IllegalStateException("source close failure mapping mismatch", expected);
        }

        AtomicInteger opens = new AtomicInteger();
        Thread.currentThread().interrupt();
        try {
            PreparationOutcome cancelled = KernelResources.prepare(KernelSource.arm64Image(() -> {
                opens.incrementAndGet(); throw new IOException("must not open");
            }));
            if (!(cancelled instanceof PreparationOutcome.Cancelled) || opens.get() != 0
                    || !Thread.currentThread().isInterrupted())
                throw new IllegalStateException("pre-interrupted preparation mismatch: " + cancelled);
        } finally { Thread.interrupted(); }
    }

    private static byte[] resourceImage(int size) {
        byte[] image = new byte[size];
        java.nio.ByteBuffer header = java.nio.ByteBuffer.wrap(image).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        header.putLong(16, 0); header.putLong(24, 0);
        header.put(56, (byte) 'A'); header.put(57, (byte) 'R');
        header.put(58, (byte) 'M'); header.put(59, (byte) 'd');
        return image;
    }

    private static ArtifactSource source(byte[] bytes, AtomicInteger reads, AtomicInteger closes,
            int failOnRead, boolean shortRead, boolean interruptAndCloseFailure) {
        return () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return bytes.length; }
            @Override public ByteChunk readFully(long offset, int length) throws IOException {
                int call = reads.incrementAndGet();
                if (call == failOnRead) {
                    if (interruptAndCloseFailure) Thread.currentThread().interrupt();
                    throw new IOException("injected read failure");
                }
                int actualLength = shortRead ? length - 1 : length;
                return ByteChunk.copyOf(java.nio.ByteBuffer.wrap(bytes, Math.toIntExact(offset), actualLength)
                        .slice().asReadOnlyBuffer());
            }
            @Override public void close() throws IOException {
                closes.incrementAndGet();
                if (interruptAndCloseFailure) throw new IOException("injected close failure");
            }
        };
    }

    private static void expectFailure(PreparationOutcome outcome, FailureStage stage, String code) {
        if (!(outcome instanceof PreparationOutcome.Failed failed) || failed.stage() != stage
                || !code.equals(failed.failure().code().value()))
            throw new IllegalStateException("unexpected preparation failure: " + outcome);
    }

    private static byte[] bytes(ByteChunk chunk) {
        java.nio.ByteBuffer view = chunk.asReadOnlyBuffer();
        byte[] result = new byte[view.remaining()];
        view.get(result);
        return result;
    }

    private static void requireBytes(byte[] expected, byte[] actual, String label) {
        if (!java.util.Arrays.equals(expected, actual)) throw new IllegalStateException(label + " mismatch");
    }

    public static void verifyPhysicalLayoutContract() { PhysicalLayoutSmoke.verify(); }

    public static ExtractionOutcome<CombinedFactReport> merge(
            AnalysisRequest request, List<ProviderFactReport> reports) {
        return KernelExtractors.merge(request, reports);
    }

    public static <T extends FactValue> FactResult<T> result(FactReport report, FactQuery<T> query) {
        return report.result(query);
    }
}
