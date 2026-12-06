package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import java.util.IdentityHashMap;
import java.util.List;

/** Built-in pure JVM providers and stateless report combination. */
public final class KernelExtractors {
    private KernelExtractors() {}

    public static KernelAnalyzer analyzer() { return new KernelAnalyzer(); }

    public static <I> ExtractionOutcome<AnalysisSummary> scan(
            AnalysisRequest request, ProviderCall<I> call, KernelRecordSink sink) {
        return KernelScan.scan(request, call, sink);
    }

    public static ExtractionOutcome<AnalysisSummary> scanSymbols(
            SymbolInput input, SymbolSelection selection, KernelRecordSink sink) {
        return KernelScan.scanSymbols(input, selection, sink);
    }

    public static KernelStreamingProvider<BtfInput> btf() {
        return new KernelStreamingProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.BTF; }
            @Override public boolean supports(FactQuery<?> query, BtfInput input) {
                return KernelExtractors.supports(kind(), query)
                        && (input instanceof BtfInput.Raw || input instanceof BtfInput.Materials);
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, BtfInput input) {
                try {
                    if (request == null || input == null)
                        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(new StableCode("request.invalid"),
                                        new StableCode("btf.input_invalid")));
                    if (input instanceof BtfInput.Raw raw)
                        return direct(request, EngineBridge.extractRawBtf(
                                AnalysisRequestAdapter.toLegacy(request), raw), null, input);
                    if (!(input instanceof BtfInput.Materials materials))
                        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                                new ExtractionFailure(new StableCode("request.invalid"),
                                        new StableCode("btf.input_invalid")));
                    return direct(request, EngineBridge.extractBtf(
                            AnalysisRequestAdapter.toLegacy(request), materials.values()), null, input);
                } catch (OutOfMemoryError allocation) {
                    if (Thread.currentThread().isInterrupted())
                        return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
                    return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                            new ExtractionFailure(new StableCode("resource.failed"),
                                    new StableCode("resource.allocation_failed")));
                }
            }
            @Override public ExtractionOutcome<AnalysisSummary> scan(
                    AnalysisRequest request, BtfInput input, KernelRecordSink sink) {
                if (input instanceof BtfInput.Raw raw) return EngineBridge.scanRawBtf(request, raw, sink);
                return KernelScan.scanEagerBtf(request, input, sink);
            }
        };
    }

    static ExtractionOutcome<ProviderReport> extractBtfObservations(
            AnalysisRequest request, BtfInput.Materials materials) {
        return EngineBridge.extractBtf(request == null ? null : AnalysisRequestAdapter.toLegacy(request),
                materials == null ? null : materials.values());
    }

    public static KernelEvidenceProvider<SymbolInput> symbols() {
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.SYMBOL; }
            @Override public boolean supports(FactQuery<?> query, SymbolInput input) {
                return KernelExtractors.supports(kind(), query) && input != null;
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, SymbolInput input) {
                return direct(request, EngineBridge.extractSymbols(
                        request == null ? null : AnalysisRequestAdapter.toLegacy(request), input), null, input);
            }
        };
    }

    public static KernelEvidenceProvider<StaticDataInput> staticData() {
        return new KernelEvidenceProvider<>() {
            @Override public ProviderKind kind() { return ProviderKind.STATIC_DATA; }
            @Override public boolean supports(FactQuery<?> query, StaticDataInput input) {
                return KernelExtractors.supports(kind(), query) && input != null;
            }
            @Override public ExtractionOutcome<ProviderFactReport> extract(
                    AnalysisRequest request, StaticDataInput input) {
                var outcome = EngineBridge.extractStaticData(
                        request == null ? null : AnalysisRequestAdapter.toLegacy(request), input);
                return input instanceof StaticDataInput.AndroidBootWithFacts withFacts
                        ? direct(request, outcome, withFacts.dependencies(), input) : direct(request, outcome, null, input);
            }
        };
    }

    public static ExtractionOutcome<CombinedFactReport> merge(
            AnalysisRequest request, List<ProviderFactReport> reports) {
        try {
            if (request == null || reports == null || reports.isEmpty()) return rejected("request.invalid");
            checkMergeInterrupted();
            java.util.ArrayList<ProviderFactReport> copied = new java.util.ArrayList<>(reports.size());
            for (int index = 0; index < reports.size(); index++) {
                checkMergeInterrupted();
                ProviderFactReport report = reports.get(index);
                if (report == null) return rejected("request.invalid");
                copied.add(report);
            }
            List<ProviderFactReport> owned = List.copyOf(copied);
            IdentityHashMap<ProviderFactReport, Boolean> seen = new IdentityHashMap<>();
            for (ProviderFactReport report : owned) {
                checkMergeInterrupted();
                if (seen.put(report, true) != null)
                    return rejected("report.duplicate");
                if (!request.equals(report.request())) return rejected("request.mismatch");
                if (!owned.get(0).producer().equals(report.producer())) return rejected("producer.mismatch");
            }
            checkMergeInterrupted();
            CombinedFactReport report = CombinedFactReport.merge(
                    request, owned.get(0).producer(), owned);
            checkMergeInterrupted();
            return new ExtractionOutcome.Completed<>(report);
        } catch (java.util.concurrent.CancellationException cancelled) {
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (ModelConstructionException invalid) {
            try { checkMergeInterrupted(); }
            catch (java.util.concurrent.CancellationException cancelled) {
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            }
            return rejected("report.invalid");
        } catch (RuntimeException failure) {
            try { checkMergeInterrupted(); }
            catch (java.util.concurrent.CancellationException cancelled) {
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            }
            return failed("projection.failed");
        }
    }

    private static void checkMergeInterrupted() {
        if (Thread.currentThread().isInterrupted())
            throw new java.util.concurrent.CancellationException("typed report merge cancelled");
    }

    private static boolean supports(ProviderKind kind, FactQuery<?> query) {
        return switch (kind) {
            case BTF -> query.factKind() == FactKind.MEMBER_OFFSET || query.factKind() == FactKind.TYPE_SIZE
                    || query.factKind() == FactKind.STRUCT_LAYOUT || query.factKind() == FactKind.ENUM_VALUE;
            case SYMBOL -> query.factKind() == FactKind.SYMBOL_LOOKUP
                    || query.factKind() == FactKind.SYMBOL_NEIGHBOR;
            case STATIC_DATA -> query.factKind() == FactKind.INITIALIZED_OBJECT;
            case ARM64_DISASSEMBLY -> false;
        };
    }

    private static boolean supports(ProviderKind kind, FactQuery<?> query, Object input) {
        if (!supports(kind, query)) return false;
        if (kind != ProviderKind.SYMBOL) return input != null;
        AddressSpace requested = query instanceof FactQuery.SymbolLookup lookup ? lookup.addressSpace()
                : query instanceof FactQuery.SymbolNeighbor neighbor ? neighbor.addressSpace() : null;
        if (requested == null || input == null) return false;
        if (input instanceof SymbolInput.SystemMap)
            return requested == AddressSpace.STATIC_VIRTUAL || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof SymbolInput.ProcKallsyms)
            return requested == AddressSpace.RUNTIME_VIRTUAL || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof SymbolInput.KallsymsText text)
            return requested == text.declaredSpace() || requested == AddressSpace.TEXT_RELATIVE;
        return requested == AddressSpace.STATIC_VIRTUAL || requested == AddressSpace.TEXT_RELATIVE;
    }

    private static ObservationBatch assemble(AnalysisRequest request, ProviderReport report,
            FactReport dependencies, Object input) {
        if (request == null) throw new ModelConstructionException(
                ModelConstructionException.Reason.NULL_FIELD, "request");
        ProviderAttempt providerAttempt = new ProviderAttempt(report.kind(), report.terminal(),
                report.reasonCode(), report.producer(), report.diagnostics());
        java.util.IdentityHashMap<SourceReport, java.util.Map<FactScope, SourceAttempt>> byRaw =
                new java.util.IdentityHashMap<>();
        java.util.ArrayList<SourceAttempt> sources = new java.util.ArrayList<>();
        for (SourceReport raw : report.sources()) {
            java.util.LinkedHashSet<FactScope> scopes = new java.util.LinkedHashSet<>();
            for (FactQuery<?> query : request.queries()) if (supports(report.kind(), query, input)) scopes.add(query.scope());
            if (scopes.isEmpty() && !request.queries().isEmpty())
                scopes.add(request.queries().get(0).scope());
            java.util.LinkedHashMap<FactScope, SourceAttempt> scoped = new java.util.LinkedHashMap<>();
            for (FactScope scope : scopes) {
                SourceAttempt source = new SourceAttempt(scope, raw.sourceKind(), raw.detectedFormat(), raw.state(),
                        raw.reasonCode(), raw.sourceByteCount(), providerAttempt);
                scoped.put(scope, source);
                sources.add(source);
            }
            byRaw.put(raw, scoped);
        }
        java.util.ArrayList<FactEntry<?>> entries = new java.util.ArrayList<>();
        for (int index = 0; index < request.queries().size(); index++)
            entries.add(projectQuery(request.queries().get(index), AnalysisRequestAdapter.legacyHandle(index),
                    report, providerAttempt, byRaw, dependencies, input));
        return new ObservationBatch(request, report.producer(), report.kind(), entries,
                List.of(providerAttempt), sources);
    }

    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactEntry<T> projectQuery(FactQuery<?> untyped, String factKey,
            ProviderReport report, ProviderAttempt providerAttempt,
            java.util.IdentityHashMap<SourceReport, java.util.Map<FactScope, SourceAttempt>> byRaw,
            FactReport dependencies, Object input) {
        FactQuery<T> query = (FactQuery<T>) untyped;
        var request = AnalysisRequestAdapter.toLegacy(AnalysisRequest.of(query));
        ProbeSpec probe = request.facts().get(0).probes().get(0);
        boolean applicable = supports(report.kind(), query, input)
                && ProviderProbeCatalog.accepts(report.kind(), probe)
                && report.sources().stream().noneMatch(source -> source.state() == SourceState.REDACTED);
        java.util.LinkedHashMap<T, java.util.List<CandidateEvidence>> groups = new java.util.LinkedHashMap<>();
        java.util.ArrayList<FactAttempt> attempts = new java.util.ArrayList<>();
        java.util.LinkedHashSet<io.github.nickji2019.kernelsymbolextractor.api.id.StableCode> diagnostics =
                new java.util.LinkedHashSet<>();
        report.diagnostics().stream().map(ExtractionDiagnostic::detailCode).forEach(diagnostics::add);
        boolean complete = applicable && report.terminal() == ProviderTerminalState.COMPLETED;
        boolean failed = applicable && report.terminal() == ProviderTerminalState.FAILED;
        if (applicable) {
            for (SourceReport raw : report.sources()) {
                SourceAttempt source = byRaw.get(raw).get(query.scope());
                List<ProviderObservation> matched = raw.observations().stream()
                        .filter(item -> item.factKey().equals(factKey) && item.probe().equals(probe)).toList();
                FactAttempt.State state;
                io.github.nickji2019.kernelsymbolextractor.api.id.StableCode reason = raw.reasonCode();
                if (!matched.isEmpty() && matched.stream().allMatch(
                        item -> item instanceof ProviderObservation.Candidate)) {
                    state = FactAttempt.State.CANDIDATE;
                    reason = new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("none");
                    for (ProviderObservation observation : matched) {
                        ProviderObservation.Candidate candidate = (ProviderObservation.Candidate) observation;
                        if (query.valueClass().isInstance(candidate.value())) {
                            T value = query.valueClass().cast(candidate.value());
                            List<SupportObservation> supports = bindSupports(candidate.supports(), source);
                            EvidenceLocation location = bindLocation(candidate.location(), raw, source);
                            groups.computeIfAbsent(value, ignored -> new java.util.ArrayList<>()).add(
                                    new CandidateEvidence(query.factKind(), EvidenceMethod.forQuery(report.kind(), query),
                                            source, location, supports));
                        } else diagnostics.add(new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                "fact.type_mismatch"));
                    }
                } else if (matched.size() == 1 && matched.get(0) instanceof ProviderObservation.Miss miss) {
                    state = FactAttempt.State.MISS; reason = miss.reason();
                } else if (matched.size() == 1 && matched.get(0) instanceof ProviderObservation.Unavailable unavailable) {
                    state = FactAttempt.State.UNAVAILABLE; reason = unavailable.reason(); complete = false;
                } else if (matched.size() == 1 && matched.get(0) instanceof ProviderObservation.Failed failure) {
                    state = FactAttempt.State.FAILED; reason = failure.reason(); complete = false; failed = true;
                } else {
                    state = raw.state() == SourceState.READY ? FactAttempt.State.FAILED
                            : FactAttempt.State.UNAVAILABLE;
                    complete = false;
                    failed |= state == FactAttempt.State.FAILED;
                }
                attempts.add(new FactAttempt.FromSource(query, source, state, reason));
            }
            if (report.sources().isEmpty() && failed)
                attempts.add(new FactAttempt.FromProvider(query, providerAttempt, FactAttempt.State.FAILED,
                        report.reasonCode()));
        }
        java.util.ArrayList<ValueCandidate<T>> candidates = new java.util.ArrayList<>();
        for (var group : groups.entrySet()) {
            List<CandidateEvidence> evidence = List.copyOf(group.getValue());
            candidates.add(new ValueCandidate<>(group.getKey(), evidenceLevel(evidence),
                    policySatisfied(query, evidence), evidence));
        }
        FactState state = !diagnostics.isEmpty() ? FactState.INVALID
                : failed ? FactState.FAILED : candidates.size() > 1 ? FactState.CONFLICT
                : candidates.size() == 1 ? FactState.VALUE
                : !applicable ? FactState.UNSUPPORTED : FactState.NO_CANDIDATE;
        List<SupportingFact<?>> supporting = List.of();
        if (query instanceof FactQuery.InitializedObject object && dependencies != null) {
            FactQuery.StructLayout layout = FactQuery.structLayout(object.scope(), object.typeName(),
                    object.verification());
            FactQuery.SymbolLookup symbol = FactQuery.symbol(object.scope(), object.symbolName(),
                    AddressSpace.TEXT_RELATIVE, object.verification());
            supporting = List.of(supporting(layout, dependencies.result(layout)),
                    supporting(symbol, dependencies.result(symbol)));
            if (supporting.stream().anyMatch(item -> item.result().state() == FactState.INVALID)) state = FactState.INVALID;
            else if (supporting.stream().anyMatch(item -> item.result().state() == FactState.FAILED)) state = FactState.FAILED;
            else if (supporting.stream().anyMatch(item -> item.result().state() == FactState.CONFLICT)) {
                state = FactState.CONFLICT;
                candidates.clear();
            }
            if (state == FactState.INVALID || state == FactState.FAILED || state == FactState.CONFLICT) complete = false;
        }
        return new FactEntry<>(query, new FactResult<>(state, complete && state != FactState.INVALID
                && state != FactState.FAILED, candidates, attempts, List.copyOf(diagnostics), supporting));
    }

    private static EvidenceLocation bindLocation(EvidenceLocation location, SourceReport raw,
            SourceAttempt source) {
        if (!(location instanceof EvidenceLocation.ArtifactByteRange viewRange)
                || raw.conversionSteps().isEmpty()) return location;
        java.util.ArrayList<ViewProvenance.Conversion> steps = new java.util.ArrayList<>();
        for (ArtifactConversionStep step : raw.conversionSteps()) {
            CoordinateMapping mapping;
            if (step.operation() == ArtifactConversionOperation.GZIP_DECOMPRESS
                    || step.operation() == ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS) {
                mapping = new CoordinateMapping.ContainerRangeOnly(step.inputOffset(), step.inputLength());
            } else {
                mapping = new CoordinateMapping.Exact(step.inputOffset(), UInt64.fromBits(0), step.inputLength());
            }
            steps.add(new ViewProvenance.Conversion(step.operation(), step.inputOffset(), step.inputLength(),
                    step.outputFormat(), step.outputByteCount(), mapping));
        }
        ViewProvenance provenance = new ViewProvenance.SingleSourcePath(source, steps,
                ViewTerminal.completed());
        return new EvidenceLocation.ViewAndLeaf(location, viewRange, provenance, source);
    }

    private static List<SupportObservation> bindSupports(List<SupportObservation> supports,
            SourceAttempt source) {
        java.util.ArrayList<SupportObservation> result = new java.util.ArrayList<>(supports.size());
        for (SupportObservation item : supports) {
            java.util.Optional<SourceAttempt> bound = item.source().isPresent()
                    ? item.source() : java.util.Optional.of(source);
            result.add(new SupportObservation(item.query(), item.value(), item.method(),
                    item.location(), bound, bindSupports(item.supports(), source), item.dependencyLink()));
        }
        return List.copyOf(result);
    }

    @SuppressWarnings("unchecked")
    private static SupportingFact<?> supporting(FactQuery<?> query, FactResult<?> result) {
        return new SupportingFact<>((FactQuery<FactValue>) query, (FactResult<FactValue>) result);
    }

    private static VerificationLevel evidenceLevel(List<CandidateEvidence> evidence) {
        long families = evidence.stream().map(item -> item.method().family()).distinct().count();
        long recipes = evidence.stream().map(item -> List.of(item.method().family(), item.method().recipeCode()))
                .distinct().count();
        return families > 1 ? VerificationLevel.CROSS_METHOD
                : recipes > 1 ? VerificationLevel.SAME_METHOD : VerificationLevel.SINGLE_SOURCE;
    }

    static boolean policySatisfied(FactQuery<?> query, List<CandidateEvidence> evidence) {
        VerificationPolicy policy;
        if (query instanceof FactQuery.MemberOffset item) policy = item.verification();
        else if (query instanceof FactQuery.TypeSize item) policy = item.verification();
        else if (query instanceof FactQuery.StructLayout item) policy = item.verification();
        else if (query instanceof FactQuery.EnumValue item) policy = item.verification();
        else if (query instanceof FactQuery.SymbolLookup item) policy = item.verification();
        else if (query instanceof FactQuery.SymbolNeighbor item) policy = item.verification();
        else policy = ((FactQuery.InitializedObject) query).verification();
        java.util.Set<EvidenceFamily> families = new java.util.HashSet<>();
        java.util.Set<EvidenceRecipe> recipes = new java.util.HashSet<>();
        for (CandidateEvidence item : evidence) {
            families.add(item.method().family());
            recipes.add(new EvidenceRecipe(item.method().family(), item.method().recipeCode()));
        }
        if (policy instanceof VerificationPolicy.RequireIndependentFamilies required)
            return families.size() >= required.minimum();
        VerificationPolicy.AllowIndependentRecipes required =
                (VerificationPolicy.AllowIndependentRecipes) policy;
        return required.family() != EvidenceFamily.DERIVED
                && recipes.stream().filter(recipe -> recipe.family() == required.family()).count()
                        >= required.minimum();
    }

    private record EvidenceRecipe(EvidenceFamily family,
            io.github.nickji2019.kernelsymbolextractor.api.id.StableCode recipeCode) {}

    private static ExtractionOutcome<ProviderFactReport> direct(
            AnalysisRequest request, ExtractionOutcome<ProviderReport> outcome) {
        return direct(request, outcome, null, null);
    }

    static ExtractionOutcome<ProviderFactReport> projectAnalyzerReport(
            AnalysisRequest request, ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies, Object input) {
        return direct(request, outcome, dependencies, input);
    }

    static ExtractionOutcome<ObservationBatch> projectAnalyzerObservations(
            AnalysisRequest request, ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies, Object input) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            try { return new ExtractionOutcome.Completed<>(assemble(request, completed.report(), dependencies, input)); }
            catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(FailureStage.RECONCILIATION,
                        new ExtractionFailure(new StableCode("projection.failed"), new StableCode("report.invalid")));
            }
        }
        if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
    }

    private static ExtractionOutcome<ProviderFactReport> direct(
            AnalysisRequest request, ExtractionOutcome<ProviderReport> outcome, FactReport dependencies,
            Object input) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            try {
                ObservationBatch batch = assemble(request, completed.report(), dependencies, input);
                ProviderAttempt attempt = batch.attempts().get(0);
                return new ExtractionOutcome.Completed<>(new ProviderFactReport(request, batch.producer(),
                        batch.kind(), batch.entries(), batch.sources(), attempt));
            }
            catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(FailureStage.RECONCILIATION,
                        new ExtractionFailure(new StableCode("projection.failed"),
                                new StableCode("report.invalid")));
            }
        }
        if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
    }

    private static ExtractionOutcome.Rejected<CombinedFactReport> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    private static ExtractionOutcome.Failed<CombinedFactReport> failed(String detail) {
        return new ExtractionOutcome.Failed<>(FailureStage.RECONCILIATION,
                new ExtractionFailure(new StableCode("reconciliation.failed"), new StableCode(detail)));
    }
}
