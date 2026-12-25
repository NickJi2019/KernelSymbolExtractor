package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.FailureStage;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionPhase;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction;
import io.github.nickji2019.kernelsymbolextractor.api.code.BuiltinCodeRule;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeAddressMapping;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionRequirement;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeFunctionWindow;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationId;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationResult;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRelationStatus;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRule;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeSymbolBinding;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.code.MemberOffsetRule;
import io.github.nickji2019.kernelsymbolextractor.api.code.OffsetPattern;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceFamily;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEntry;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ElfCodeRegion;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph;
import java.util.*;

/** Per-call structured rule scheduling. No input, decoder handle, or result survives this call. */
public final class CodeRuleCoordinator {
    private CodeRuleCoordinator() {}
    public static FactDependencyGraph plan(FactDependencyGraph base, CodeRuleSet rules) {
        ArrayList<FactQuery<?>> queries = new ArrayList<>(base.getPlannedRequest().queries());
        ArrayList<FactQuery<?>> hidden = new ArrayList<>(base.getHiddenQueries());
        for (FactQuery<?> query : base.getCallerQueries()) for (CodeRule rule : rules.rules()) {
            if (!applies(query, rule)) continue;
            for (FactQuery<?> dependency : required(rule)) if (!queries.contains(dependency)) {
                queries.add(dependency); hidden.add(dependency);
            }
        }
        return new FactDependencyGraph(base.getCallerRequest(), new AnalysisRequest(queries),
                base.getCallerQueries(), hidden, base.getEdges());
    }
    public static boolean applies(FactQuery<?> query, CodeRule rule) {
        return query.providers().allows(ProviderKind.ARM64_DISASSEMBLY) && rule.target().matches(query);
    }
    public static boolean accepts(KernelResource resource) { return resource instanceof Arm64Image || resource instanceof ElfCodeRegion; }
    static FactQuery.SymbolLookup symbol(String name) { return FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE, ProviderKind.SYMBOL); }
    private static List<FactQuery<?>> required(CodeRule rule) {
        ArrayList<FactQuery<?>> result = new ArrayList<>();
        if (rule instanceof MemberOffsetRule member) {
            result.add(symbol(member.pattern().function()));
            if (member.pattern() instanceof OffsetPattern.CallArgumentAddress call) result.add(symbol(call.callee()));
        } else for (CodeFunctionRequirement function : ((BuiltinCodeRule) rule).functions())
            for (String name : function.symbolNames()) result.add(symbol(name));
        result.add(FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL));
        return result;
    }
    public static List<ObservationBatch> collect(AnalysisRequest request, CodeRuleSet rules,
            List<KernelResource> resources, FactReport dependencies, PreparedResourcesAccess.CallBorrow borrow) {
        ArrayList<ObservationBatch> batches = new ArrayList<>();
        Aarch64DecoderDiscovery.Selection backend = null;
        for (FactQuery<?> query : request.queries()) {
            if (!(query instanceof FactQuery.MemberOffset)
                    || !query.providers().allows(ProviderKind.ARM64_DISASSEMBLY)) continue;
            if (rules.rules().stream().noneMatch(rule -> applies(query, rule))) {
                batches.add(unsupported(query, dependencies.producer()));
                continue;
            }
            for (CodeRule rule : rules.rules()) {
            if (!applies(query, rule)) continue;
            if (resources.stream().noneMatch(CodeRuleCoordinator::accepts)) {
                batches.add(noInput(query, rule, dependencies.producer()));
                continue;
            }
            for (KernelResource resource : resources) {
                if (!accepts(resource)) continue;
                if (backend == null) backend = Aarch64DecoderDiscovery.discover();
                batches.add(execute(query, rule, resource, dependencies, borrow, backend));
            }
        }
        }
        return batches;
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObservationBatch unsupported(FactQuery query, ExtractorBuildIdentity producer) {
        StableCode reason = new StableCode("code.rule_unsupported");
        ProviderAttempt provider = new ProviderAttempt(ProviderKind.ARM64_DISASSEMBLY,
                ProviderTerminalState.NOT_APPLICABLE, reason, producer, List.of());
        FactResult result = new FactResult(FactState.UNSUPPORTED, false, List.of(),
                List.of(new FactAttempt.FromProvider(query, provider, FactAttempt.State.UNAVAILABLE, reason)), List.of());
        return new ObservationBatch(AnalysisRequest.of(query), producer, ProviderKind.ARM64_DISASSEMBLY,
                List.of(new FactEntry(query, result)), List.of(provider), List.of());
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObservationBatch noInput(FactQuery query, CodeRule rule, ExtractorBuildIdentity producer) {
        StableCode reason = new StableCode("code.no_input");
        ProviderAttempt provider = new ProviderAttempt(ProviderKind.ARM64_DISASSEMBLY,
                ProviderTerminalState.NOT_APPLICABLE, reason, producer, List.of());
        CodeRuleObservation observation = new CodeRuleObservation(rule, CodeRuleObservation.Terminal.NO_INPUT,
                false, List.of(), List.of());
        FactResult result = new FactResult(FactState.NO_CANDIDATE, false, List.of(),
                List.of(new FactAttempt.FromProvider(query, provider, FactAttempt.State.SKIPPED,
                        reason, Optional.of(observation))), List.of());
        return new ObservationBatch(AnalysisRequest.of(query), producer, ProviderKind.ARM64_DISASSEMBLY,
                List.of(new FactEntry(query, result)), List.of(provider), List.of());
    }
    private static ObservationBatch execute(FactQuery<?> query, CodeRule rule, KernelResource resource,
            FactReport report, PreparedResourcesAccess.CallBorrow borrow, Aarch64DecoderDiscovery.Selection backend) {
        ArrayList<SupportingFact<?>> supports = new ArrayList<>();
        for (FactQuery<?> dependency : required(rule)) {
            // Static _text is needed only to map an ELF section. Raw Linux Image format defines
            // _text byte zero; the header's text_offset describes load placement instead.
            if (resource instanceof Arm64Image && dependency instanceof FactQuery.SymbolLookup lookup
                    && lookup.symbolName().equals("_text") && lookup.addressSpace() == AddressSpace.STATIC_VIRTUAL) continue;
            supports.add(support(dependency, report));
        }
        if (backend instanceof Aarch64DecoderDiscovery.Unavailable unavailable)
            return observation(query, rule, resource, report.producer(), List.of(), false,
                    "code." + unavailable.failure().name().toLowerCase(Locale.ROOT), List.of(), supports);
        boolean dependenciesReady;
        if (rule instanceof BuiltinCodeRule builtin) {
            dependenciesReady = true;
            for (CodeFunctionRequirement function : builtin.functions()) {
                if (function.role().equals("TARGET")) {
                    boolean any = false;
                    for (String name : function.symbolNames()) {
                        FactResult<FactValue.AddressValue> result = report.result(symbol(name));
                        if (result.usable()) any = true;
                        else if (!result.complete() || result.state() != FactState.NO_CANDIDATE) dependenciesReady = false;
                    }
                    dependenciesReady &= any;
                } else for (String name : function.symbolNames()) dependenciesReady &= report.result(symbol(name)).usable();
            }
            if (resource instanceof ElfCodeRegion) dependenciesReady &= report.result(
                    FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL)).usable();
        } else dependenciesReady = supports.stream().allMatch(item -> item.result().usable());
        if (!dependenciesReady) return observation(query, rule, resource, report.producer(), List.of(), false,
                "code.symbol_dependency_unavailable", List.of(), supports);
        if (rule instanceof BuiltinCodeRule builtin)
            return executeBuiltin(query, builtin, resource, report.producer(), report, borrow,
                    ((Aarch64DecoderDiscovery.Ready) backend).factory(), supports);
        MemberOffsetRule member = (MemberOffsetRule) rule;
        long startPc = address(report, symbol(member.pattern().function()));
        long startByte = startPc;
        long endPc;
        if (resource instanceof Arm64Image image) {
            if (image.endianness() != Endianness.LITTLE || image.declaredImageSize().toBits() < 0)
                return observation(query, rule, resource, report.producer(), List.of(), false,
                        "code.target_unsupported", List.of(), supports);
            long declared = image.declaredImageSize().toBits();
            endPc = (declared == 0 ? image.size() : Math.min(image.size(), declared)) & ~3L;
        } else {
            ElfCodeRegion region = (ElfCodeRegion) resource;
            if (region.elfMachine() != 183 || region.endianness() != Endianness.LITTLE)
                return observation(query, rule, resource, report.producer(), List.of(), false,
                        "code.target_unsupported", List.of(), supports);
            long text = address(report, FactQuery.symbol("_text", AddressSpace.STATIC_VIRTUAL, ProviderKind.SYMBOL));
            long virtual = text + startPc;
            if (Long.compareUnsigned(virtual, text) < 0 || Long.compareUnsigned(virtual, region.sectionVirtualAddress().toBits()) < 0)
                return observation(query, rule, resource, report.producer(), List.of(), false,
                        "code.mapping_unproven", List.of(), supports);
            startByte = virtual - region.sectionVirtualAddress().toBits();
            endPc = startPc + ((region.size() - startByte) & ~3L);
        }
        if (startPc < 0 || startByte < 0 || startByte > resource.size() - 4 ||
                (startPc & 3) != 0 || startPc >= endPc)
            return observation(query, rule, resource, report.producer(), List.of(), false,
                    "code.function_mapping_unproven", List.of(), supports);
        Aarch64Decoder.OpenResult opened = ((Aarch64DecoderDiscovery.Ready) backend).factory().open();
        if (opened instanceof Aarch64Decoder.OpenResult.Failed failed)
            return observation(query, rule, resource, report.producer(), List.of(), false,
                    "code.decoder_" + failed.failure().name().toLowerCase(Locale.ROOT), List.of(), supports);
        Aarch64Decoder decoder = ((Aarch64Decoder.OpenResult.Ready) opened).decoder();
        CodePatternEvaluation result;
        Throwable primary = null;
        try {
            Long callee = member.pattern() instanceof OffsetPattern.CallArgumentAddress call
                    ? address(report, symbol(call.callee())) : null;
            result = EngineBridge.evaluateCodePattern(resource, borrow, startPc, startByte, endPc,
                    member.pattern(), callee, decoder);
        } catch (RuntimeException | Error failure) {
            primary = failure;
            throw failure;
        } finally { closeDecoder(decoder, primary); }
        return observation(query, rule, resource, report.producer(), result.byteOffsets(), result.complete(),
                result.reason(), result.instructions(), supports);
    }
    private record CachedWord(int raw, Aarch64Decoder.Step step) {}
    private static ObservationBatch executeBuiltin(FactQuery<?> query, BuiltinCodeRule rule, KernelResource resource,
            ExtractorBuildIdentity producer, FactReport report, PreparedResourcesAccess.CallBorrow borrow,
            Aarch64Decoder.Factory factory, List<SupportingFact<?>> supports) {
        if (!(resource instanceof Arm64Image image))
            return observation(query, rule, resource, producer, List.of(), false,
                    "code.builtin_binding_pending", List.of(), supports);
        long declared = image.declaredImageSize().toBits();
        if (image.endianness() != Endianness.LITTLE || declared < 0)
            return observation(query, rule, resource, producer, List.of(), false,
                    "code.target_unsupported", List.of(), supports);
        long limit = (declared == 0 ? image.size() : Math.min(declared, image.size())) & ~3L;
        Aarch64Decoder.OpenResult opened = factory.open();
        if (opened instanceof Aarch64Decoder.OpenResult.Failed failed)
            return observation(query, rule, resource, producer, List.of(), false,
                    "code.decoder_" + failed.failure().name().toLowerCase(Locale.ROOT), List.of(), supports);
        Aarch64Decoder owner = ((Aarch64Decoder.OpenResult.Ready) opened).decoder();
        LinkedHashMap<Long, CachedWord> cache = new LinkedHashMap<>();
        Aarch64Decoder borrowed = new Aarch64Decoder() {
            public Step decodeOne(int raw, long pc) {
                CachedWord previous = cache.get(pc);
                if (previous != null) return previous.raw() == raw ? previous.step() : new Step.Failed(Failure.DECODE_FAILED);
                Step step = owner.decodeOne(raw, pc); cache.put(pc, new CachedWord(raw, step)); return step;
            }
            public CloseResult close() { return new CloseResult.Closed(); }
        };
        Throwable primary = null;
        try {
            ArrayList<CodeFunctionWindow> windows = new ArrayList<>();
            ArrayList<CodeWordRecord> instructions = new ArrayList<>();
            for (CodeFunctionRequirement function : rule.functions()) {
                if (function.role().equals("TARGET")) continue;
                if (function.symbolNames().size() != 1)
                    return observation(query, rule, resource, producer, List.of(), false,
                            "code.function_role_unresolved", instructions, supports);
                String name = function.symbolNames().iterator().next();
                long start = address(report, symbol(name));
                if (start < 0 || (start & 3) != 0 || start > limit - 4)
                    return observation(query, rule, resource, producer, List.of(), false,
                            "code.function_mapping_unproven", instructions, supports);
                CodeFunctionBounds bounds = EngineBridge.discoverCodeFunctionBounds(image, borrow, start, start, limit, borrowed);
                instructions.addAll(bounds.instructions());
                if (!bounds.complete()) return observation(query, rule, resource, producer, List.of(), false,
                        bounds.reason(), instructions, supports);
                windows.add(new CodeFunctionWindow(rule.relation(), name, UInt64.fromBits(start),
                        UInt64.fromBits(bounds.endPcExclusive()), SymbolAddressCoordinate.TEXT_RELATIVE));
            }
            ArrayList<CodeSymbolBinding> bindings = new ArrayList<>();
            if (rule.relation() == CodeMemberRelationId.COMM || rule.relation() == CodeMemberRelationId.PI_WAITERS) {
                CodeFunctionWindow caller = windows.get(0);
                bindings.add(providerBinding(rule.relation(), "CALLER", caller.symbolName(), report));
                if (rule.relation() == CodeMemberRelationId.PI_WAITERS)
                    bindings.add(providerBinding(rule.relation(), "TARGET", "rb_erase", report));
                else {
                    Set<String> targetNames = rule.functions().stream().filter(function -> function.role().equals("TARGET"))
                            .findFirst().orElseThrow().symbolNames();
                    record TargetCall(String name, long pc) {}
                    ArrayList<TargetCall> matchedCalls = new ArrayList<>();
                    for (CodeWordRecord record : instructions) {
                        if (!(record.decode() instanceof CodeWordRecord.Decode.Recognized recognized)
                                || recognized.instruction().mnemonic() != Aarch64Instruction.Mnemonic.BL) continue;
                        var operands = recognized.instruction().operands();
                        if (operands.size() != 1 || !(operands.get(0) instanceof Aarch64Instruction.PcTarget target)) continue;
                        for (String name : targetNames) if (report.result(symbol(name)).usable()
                                && target.address().toBits() == address(report, symbol(name)))
                            matchedCalls.add(new TargetCall(name, record.textRelativePc().toBits()));
                    }
                    if (matchedCalls.size() != 1) return observation(query, rule, resource, producer, List.of(), false,
                            "code.comm_target_call_unresolved", instructions, supports);
                    bindings.add(providerBinding(rule.relation(), "TARGET", matchedCalls.get(0).name(), report));
                }
            }
            CodeMemberRelationQuery relationQuery = new CodeMemberRelationQuery(UInt64.fromBits(0),
                    Set.of(rule.relation()), bindings, windows, null);
            ExtractionOutcome<CodeMemberRelationReport> outcome = EngineBridge.analyzeCodeMemberRelations(image,
                    relationQuery, () -> new Aarch64Decoder.OpenResult.Ready(borrowed), borrow);
            if (outcome instanceof ExtractionOutcome.Cancelled<CodeMemberRelationReport>)
                throw new KernelExtractionCancelledException(KernelExtractionPhase.ANALYSIS, CancellationReason.CALLER_REQUEST);
            if (outcome instanceof ExtractionOutcome.Failed<CodeMemberRelationReport> failed) {
                if (failed.stage() == FailureStage.CLEANUP) throw new CleanupFailure();
                return observation(query, rule, resource, producer, List.of(), false,
                        failed.failure().detailCode().value(), instructions, supports);
            }
            if (!(outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport> completed))
                return observation(query, rule, resource, producer, List.of(), false,
                        "code.builtin_input_rejected", instructions, supports);
            CodeMemberRelationResult result = completed.report().relations().get(0);
            boolean complete = result.status() != CodeRelationStatus.INSUFFICIENT_EVIDENCE;
            List<UInt64> offsets = result.candidates().stream().map(CodeMemberRelationCandidate::byteOffset)
                    .collect(java.util.stream.Collectors.toList());
            String reason = result.diagnostics().isEmpty() ? "none" : result.diagnostics().get(0).code().value();
            return observation(query, rule, resource, producer, offsets, complete, reason,
                    instructions, supports, Optional.of(result));
        } catch (RuntimeException | Error failure) { primary = failure; throw failure; }
        finally { closeDecoder(owner, primary); }
    }
    private static CodeSymbolBinding providerBinding(CodeMemberRelationId relation, String role, String name, FactReport report) {
        FactQuery.SymbolLookup query = symbol(name);
        SupportingFact<FactValue.AddressValue> backing = new SupportingFact<>(query, report.result(query));
        return new CodeSymbolBinding(relation, role, name, UInt64.fromBits(address(report, query)),
                SymbolAddressCoordinate.TEXT_RELATIVE, SymbolSource.PROVIDER_EVIDENCE, false, Optional.of(backing));
    }
    private static void closeDecoder(Aarch64Decoder decoder, Throwable primary) {
            Throwable cleanup = null;
            try {
                if (decoder.close() instanceof Aarch64Decoder.CloseResult.Failed) cleanup = new CleanupFailure();
            } catch (RuntimeException | Error failure) { cleanup = failure; }
            if (cleanup != null) {
                if (primary instanceof Error && !(cleanup instanceof VirtualMachineError && !(primary instanceof VirtualMachineError))) {
                    if (primary != cleanup) primary.addSuppressed(cleanup);
                } else if (cleanup instanceof Error fatal) {
                    if (primary != null && primary != fatal) fatal.addSuppressed(primary);
                    throw fatal;
                } else {
                    CleanupFailure failure = cleanup instanceof CleanupFailure existing ? existing : new CleanupFailure(cleanup);
                    if (primary != null && primary != failure) failure.addSuppressed(primary);
                    throw failure;
                }
            }
    }
    public static final class CleanupFailure extends RuntimeException {
        CleanupFailure() {}
        CleanupFailure(Throwable cause) { super(cause); }
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static SupportingFact<?> support(FactQuery query, FactReport report) { return new SupportingFact(query, report.result(query)); }
    private static long address(FactReport report, FactQuery.SymbolLookup query) {
        return report.result(query).candidates().get(0).value().value().toBits();
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObservationBatch observation(FactQuery query, CodeRule rule, KernelResource resource,
            ExtractorBuildIdentity producer, List<UInt64> values, boolean complete, String reason,
            List<CodeWordRecord> instructions, List<SupportingFact<?>> supports) {
        return observation(query, rule, resource, producer, values, complete, reason, instructions, supports, Optional.empty());
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ObservationBatch observation(FactQuery query, CodeRule rule, KernelResource resource,
            ExtractorBuildIdentity producer, List<UInt64> values, boolean complete, String reason,
            List<CodeWordRecord> instructions, List<SupportingFact<?>> supports,
            Optional<CodeMemberRelationResult> builtinProof) {
        StableCode code = new StableCode(reason);
        ProviderAttempt provider = new ProviderAttempt(ProviderKind.ARM64_DISASSEMBLY,
                ProviderTerminalState.COMPLETED, code, producer, List.of());
        ResourceOrigin origin = resource.origin();
        SourceAttempt source = new SourceAttempt(query.scope(), origin.sourceKind(), origin.format(),
                SourceState.READY, code, UInt64.fromBits(resource.size()), provider);
        CodeAddressMapping mapping;
        if (resource instanceof ElfCodeRegion region) {
            SupportingFact<?> text = supports.stream().filter(support -> support.query() instanceof FactQuery.SymbolLookup lookup
                    && lookup.symbolName().equals("_text") && lookup.addressSpace() == AddressSpace.STATIC_VIRTUAL)
                    .findFirst().orElse(null);
            if (text == null || !text.result().usable()) mapping = null;
            else mapping = new CodeAddressMapping.ElfSection(origin, UInt64.fromBits(resource.size()),
                    ((FactValue.AddressValue) text.result().candidates().get(0).value()).value(), region.sectionVirtualAddress());
        } else mapping = new CodeAddressMapping.LinuxImage(origin, UInt64.fromBits(resource.size()));
        CodeRuleObservation ruleObservation = new CodeRuleObservation(rule, !values.isEmpty()
                ? CodeRuleObservation.Terminal.MATCH : complete ? CodeRuleObservation.Terminal.NO_MATCH
                : CodeRuleObservation.Terminal.INCOMPLETE, complete, instructions, supports, builtinProof, Optional.ofNullable(mapping));
        ArrayList<ValueCandidate<FactValue.OffsetValue>> candidates = new ArrayList<>();
        EvidenceMethod method = new EvidenceMethod(ProviderKind.ARM64_DISASSEMBLY, EvidenceFamily.CODE_ANALYSIS,
                new StableCode(rule instanceof BuiltinCodeRule builtin
                        ? "code.builtin." + builtin.relation().name().toLowerCase(Locale.ROOT) : "code.caller.member_offset"), Set.of(FactKind.MEMBER_OFFSET));
        for (UInt64 value : values) {
            List<FactEvidence> evidence = List.of(new CandidateEvidence(FactKind.MEMBER_OFFSET, method, source,
                    new EvidenceLocation.Derived("code.member_offset"), List.of(), Optional.of(ruleObservation)));
            candidates.add(new ValueCandidate<>(new FactValue.OffsetValue(value, OffsetBase.STRUCT_MEMBER), VerificationLevel.SINGLE_SOURCE,
                    io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.satisfies(query, evidence), evidence));
        }
        FactResult result = new FactResult(candidates.size() > 1 ? FactState.CONFLICT
                : candidates.size() == 1 ? FactState.VALUE : FactState.NO_CANDIDATE, complete, candidates,
                List.of(new FactAttempt.FromSource(query, source, values.isEmpty()
                        ? complete ? FactAttempt.State.MISS : FactAttempt.State.UNAVAILABLE
                        : FactAttempt.State.CANDIDATE, code, Optional.empty(), Optional.of(ruleObservation))), List.of(), supports);
        return new ObservationBatch(AnalysisRequest.of(query), producer, ProviderKind.ARM64_DISASSEMBLY,
                List.of(new FactEntry(query, result)), List.of(provider), List.of(source));
    }
}
