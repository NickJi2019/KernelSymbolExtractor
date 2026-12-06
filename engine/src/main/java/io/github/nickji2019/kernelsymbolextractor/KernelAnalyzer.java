package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedImageOwner;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.AnalysisPlanOwner;
import io.github.nickji2019.kernelsymbolextractor.internal.session.FactDependencyGraph;
import io.github.nickji2019.kernelsymbolextractor.internal.session.RootMaterial;
import io.github.nickji2019.kernelsymbolextractor.internal.session.MaterialChildTerminal;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ScratchImageFaults;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Blocking coordination of caller-selected providers with one final fact projection. */
public final class KernelAnalyzer {
    private final ScratchImageFaults scratchFaults;
    KernelAnalyzer() { this(new ScratchImageFaults() {}); }
    KernelAnalyzer(ScratchImageFaults scratchFaults) { this.scratchFaults = scratchFaults; }

    /** Runs built-in providers over caller declared roots on this thread. */
    public ExtractionOutcome<CombinedFactReport> analyze(AnalysisRequest request,
            KernelInput... inputs) {
        if (inputs == null) return rejected("request.invalid");
        try { return analyze(request, List.of(inputs), List.of()); }
        catch (RuntimeException invalid) { return rejected("request.invalid"); }
    }

    /** Runs built-ins and then the explicitly supplied providers on this thread. */
    public ExtractionOutcome<CombinedFactReport> analyze(AnalysisRequest request,
            List<KernelInput> inputs, List<? extends ProviderCall<?>> externalCalls) {
        if (request == null || inputs == null || externalCalls == null)
            return rejected("request.invalid");
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        try {
            List<KernelInput> ownedInputs = List.copyOf(inputs);
            List<ProviderCall<?>> ownedCalls = List.copyOf(externalCalls);
            AnalysisPlanOwner plan = EngineBridge.planAnalysis(request, ownedInputs, scratchFaults);
            return plan.withOpenRoots(roots -> withLeases(request, plan.getPlannedRequest(), roots,
                    plan.getFactGraph(), ownedCalls));
        } catch (AnalyzerInterrupted stopped) {
            Thread.currentThread().interrupt();
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        } catch (AnalyzerOutcomeException stopped) {
            @SuppressWarnings("unchecked")
            ExtractionOutcome<CombinedFactReport> outcome =
                    (ExtractionOutcome<CombinedFactReport>) stopped.outcome;
            return outcome;
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return resourceFailure();
        } catch (RuntimeException invalid) {
            if (EngineBridge.isCleanupFailure(invalid))
                return new ExtractionOutcome.Failed<>(FailureStage.CLEANUP,
                        new ExtractionFailure(new StableCode("cleanup.failed"),
                                new StableCode("resource.cleanup_failed")));
            if (EngineBridge.isSourceContractFailure(invalid))
                return failed(FailureStage.COORDINATION, "input.source_contract");
            if (EngineBridge.isScratchResourceFailure(invalid))
                return failed(FailureStage.RESOURCE, "resource.scratch_failed");
            return failed(FailureStage.COORDINATION, "analysis.input_invalid");
        }
    }

    private ExtractionOutcome<CombinedFactReport> withLeases(AnalysisRequest caller,
            AnalysisRequest planned, List<RootMaterial> leases, FactDependencyGraph factGraph,
            List<ProviderCall<?>> externalCalls) {
            ArrayList<ObservationBatch> builtIns = new ArrayList<>();
            ExtractionRequestSet legacy = AnalysisRequestAdapter.toLegacy(planned);
            boolean wantsBtf = planned.queries().stream().anyMatch(q -> q.factKind() == FactKind.MEMBER_OFFSET
                    || q.factKind() == FactKind.TYPE_SIZE || q.factKind() == FactKind.ENUM_VALUE
                    || q.factKind() == FactKind.STRUCT_LAYOUT);
            boolean wantsSymbols = planned.queries().stream().anyMatch(q -> q.factKind() == FactKind.SYMBOL_LOOKUP);
            ExtractionOutcome<CombinedFactReport> externalOutcome = externalCalls.isEmpty()
                    ? null : analyzeExternalCalls(planned, externalCalls);
            if (externalOutcome != null
                    && !(externalOutcome instanceof ExtractionOutcome.Completed<CombinedFactReport>))
                return externalOutcome;
            if (externalOutcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done)
                factGraph.recordExternal(done.report());
            for (RootMaterial lease : leases) {
                for (KernelInput input : lease.inputs()) {
                    if (Thread.currentThread().isInterrupted())
                        throw new AnalyzerInterrupted(new InterruptedException());
                    if (wantsSymbols) collectSymbols(legacy, planned, input, lease, builtIns);
                    if (wantsBtf) collectBtf(legacy, planned, input, lease, builtIns);
                }
            }
            for (ObservationBatch batch : builtIns) factGraph.record(batch);
            int observedBeforeStaticData = builtIns.size();
            CombinedFactReport dependencies = factGraph.mergePlanned();
            if (planned.queries().stream().anyMatch(q -> q.factKind() == FactKind.INITIALIZED_OBJECT)) {
                for (RootMaterial lease : leases) for (KernelInput input : lease.inputs()) {
                    if (input instanceof KernelInput.AndroidBoot boot) {
                        PreparedImageOwner image = preparedImage(lease, SourceKind.ANDROID_BOOT);
                        StaticDataInput.AndroidBootWithFacts staticInput =
                                new StaticDataInput.AndroidBootWithFacts(boot.source(),
                                        boot.textImageOffset(), dependencies);
                        AnalysisRequest providerRequest = supportedRequest(planned,
                                KernelExtractors.staticData(), staticInput);
                        if (providerRequest.queries().isEmpty()) continue;
                        var raw = EngineBridge.extractStaticDataBorrowed(
                                AnalysisRequestAdapter.toLegacy(providerRequest), staticInput,
                                image, lease.checkpoint());
                        addProjection(providerRequest, raw, KernelExtractors.staticData(), staticInput,
                                dependencies, builtIns);
                    }
                }
            }
            for (ObservationBatch batch : builtIns.subList(observedBeforeStaticData, builtIns.size()))
                factGraph.record(batch);
            return new ExtractionOutcome.Completed<>(factGraph.merge());
    }

    private static void collectSymbols(ExtractionRequestSet request, AnalysisRequest planned,
            KernelInput input, RootMaterial lease,
            List<ObservationBatch> reports) {
        SymbolInput symbols = null;
        if (input instanceof KernelInput.AndroidBoot boot) symbols = new SymbolInput.AndroidBoot(boot.source());
        else if (input instanceof KernelInput.Arm64Image image) symbols = new SymbolInput.Arm64Image(image.source());
        else if (input instanceof KernelInput.Vmlinux image) symbols = new SymbolInput.Vmlinux(image.source());
        else if (input instanceof KernelInput.SystemMap map) symbols = new SymbolInput.SystemMap(map.source());
        else if (input instanceof KernelInput.KallsymsText text)
            symbols = new SymbolInput.KallsymsText(text.source(), text.space());
        else if (input instanceof KernelInput.ProcKallsyms proc) symbols = new SymbolInput.ProcKallsyms(proc.source());
        if (symbols == null) return;
        if (!lease.beginSymbol(symbols)) return;
        AnalysisRequest providerRequest = supportedRequest(planned, KernelExtractors.symbols(), symbols);
        if (providerRequest.queries().isEmpty()) return;
        SourceKind kind = sourceKind(input);
        PreparedImageOwner image = (kind == SourceKind.ANDROID_BOOT || kind == SourceKind.ARM64_IMAGE)
                ? preparedImage(lease, kind) : null;
        var raw = EngineBridge.extractSymbolsBorrowed(AnalysisRequestAdapter.toLegacy(providerRequest),
                symbols, lease.reader(), image, lease.checkpoint());
        MaterialChildTerminal symbolTerminal = terminalState(raw);
        lease.recordSymbolTerminal(symbols, symbolTerminal.getState(), symbolTerminal.getReason());
        addProjection(providerRequest, raw, KernelExtractors.symbols(), symbols, null, reports);
    }

    private static void collectBtf(ExtractionRequestSet request, AnalysisRequest planned,
            KernelInput input, RootMaterial lease,
            List<ObservationBatch> reports) {
        BtfTarget target;
        SourceKind kind;
        PreparedImageOwner image = null;
        if (input instanceof KernelInput.AndroidBoot boot) {
            target = boot.target(); kind = SourceKind.ANDROID_BOOT;
            image = preparedImage(lease, kind);
        } else if (input instanceof KernelInput.Arm64Image arm) {
            target = arm.target(); kind = SourceKind.ARM64_IMAGE;
            image = preparedImage(lease, kind);
        } else if (input instanceof KernelInput.Vmlinux elf) {
            target = elf.target(); kind = SourceKind.ELF_VMLINUX;
        } else if (input instanceof KernelInput.RawBtf raw) {
            target = raw.target(); kind = SourceKind.RAW_BTF;
        } else if (input instanceof KernelInput.SysfsBtf sysfs) {
            target = sysfs.target(); kind = SourceKind.SYSFS_BTF_VMLINUX;
        } else return;
        if (!lease.beginBtfConversion(kind, target)) return;
        BtfConversionOutcome converted = EngineBridge.convertBtfBorrowed(lease.reader(), kind,
                target, lease.checkpoint(), image);
        if (converted instanceof BtfConversionOutcome.Completed done) {
            lease.recordBtfTerminal(kind, target, new MaterialChildTerminal(
                    done.material().state(), done.material().reasonCode().value()));
            BtfInput.Materials materials = new BtfInput.Materials(List.of(done.material()));
            AnalysisRequest providerRequest = supportedRequest(planned, KernelExtractors.btf(), materials);
            if (!providerRequest.queries().isEmpty())
                addProjection(providerRequest, KernelExtractors.extractBtfObservations(providerRequest, materials),
                        KernelExtractors.btf(), materials, null, reports);
        } else {
            lease.recordBtfTerminal(kind, target, new MaterialChildTerminal(
                    SourceState.NOT_OPENED, "conversion.failed"));
            BtfInput.Raw raw = new BtfInput.Raw(input.source(), target);
            AnalysisRequest providerRequest = supportedRequest(planned, KernelExtractors.btf(), raw);
            if (converted instanceof BtfConversionOutcome.Failed failed) {
                if (failed.stage() == FailureStage.CLEANUP || failed.stage() == FailureStage.INTERNAL_INVARIANT)
                    throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(failed.stage(), failed.failure()));
                if (failed.failure().detailCode().value().equals("input.source_contract"))
                    throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(FailureStage.COORDINATION,
                            failed.failure()));
                if (failed.stage() == FailureStage.RESOURCE)
                    throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                            failed.failure()));
                if (!providerRequest.queries().isEmpty())
                    reports.add(stoppedReport(providerRequest, KernelExtractors.btf(), raw,
                            failed.failure().detailCode()));
            } else if (converted instanceof BtfConversionOutcome.Rejected rejected) {
                if (!providerRequest.queries().isEmpty())
                    reports.add(stoppedReport(providerRequest, KernelExtractors.btf(), raw,
                            rejected.failure().detailCode()));
            } else if (converted instanceof BtfConversionOutcome.Cancelled cancelled) {
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(cancelled.reason()));
            }
        }
    }

    private static MaterialChildTerminal terminalState(ExtractionOutcome<ProviderReport> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed
                && !completed.report().sources().isEmpty()) {
            var source = completed.report().sources().get(0);
            return new MaterialChildTerminal(source.state(), source.reasonCode().value());
        }
        if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new MaterialChildTerminal(SourceState.NOT_OPENED,
                    failed.failure().detailCode().value());
        return new MaterialChildTerminal(SourceState.NOT_OPENED, "provider.not_opened");
    }

    private static PreparedImageOwner preparedImage(RootMaterial lease, SourceKind kind) {
        return (PreparedImageOwner) lease.prepareImage(kind);
    }

    @SuppressWarnings("unchecked")
    private static AnalysisRequest supportedRequest(AnalysisRequest planned,
            KernelEvidenceProvider<?> provider, Object input) {
        KernelEvidenceProvider<Object> typed = (KernelEvidenceProvider<Object>) provider;
        return new AnalysisRequest(planned.queries().stream()
                .filter(query -> typed.supports(query, input)).toList());
    }

    private static ExtractionOutcome<ProviderReport> conversionFailure(BtfConversionOutcome outcome) {
        if (outcome instanceof BtfConversionOutcome.Rejected rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof BtfConversionOutcome.Failed failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        if (outcome instanceof BtfConversionOutcome.Cancelled cancelled)
            return new ExtractionOutcome.Cancelled<>(cancelled.reason());
        throw new IllegalArgumentException("unexpected conversion outcome");
    }

    private static void addProjection(AnalysisRequest request,
            ExtractionOutcome<ProviderReport> outcome, KernelEvidenceProvider<?> provider,
            Object input, FactReport dependencies, List<ObservationBatch> reports) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            ExtractionOutcome<ObservationBatch> projected = KernelExtractors.projectAnalyzerObservations(
                    request, new ExtractionOutcome.Completed<>(completed.report()), dependencies, input);
            if (projected instanceof ExtractionOutcome.Completed<ObservationBatch> done) reports.add(done.report());
            else throw new IllegalStateException("validated provider projection failed");
        } else if (outcome instanceof ExtractionOutcome.Cancelled<ProviderReport> cancelled) {
            throw new AnalyzerOutcomeException(new ExtractionOutcome.Cancelled<>(cancelled.reason()));
        } else if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected) {
            reports.add(stoppedReport(request, provider, input, rejected.failure().detailCode()));
        } else if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed) {
            if (failed.stage() == FailureStage.CLEANUP || failed.stage() == FailureStage.INTERNAL_INVARIANT)
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(failed.stage(), failed.failure()));
            if (failed.failure().detailCode().value().equals("input.source_contract"))
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(FailureStage.COORDINATION,
                        new ExtractionFailure(new StableCode("analysis.failed"),
                                new StableCode("input.source_contract"))));
            if (failed.failure().detailCode().value().equals("resource.scratch_failed"))
                throw new AnalyzerOutcomeException(new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                        new ExtractionFailure(new StableCode("resource.failed"),
                                failed.failure().detailCode())));
            reports.add(stoppedReport(request, provider, input, failed.failure().detailCode()));
        }
    }

    private static ObservationBatch stoppedReport(AnalysisRequest request,
            KernelEvidenceProvider<?> provider, Object input, StableCode reason) {
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                KernelAnalyzer.class.getClassLoader());
        ProviderAttempt attempt = new ProviderAttempt(provider.kind(), ProviderTerminalState.FAILED,
                reason, producer, List.of());
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) entries.add(stoppedEntry(query, provider, input, attempt, reason));
        return new ObservationBatch(request, producer, provider.kind(), entries, List.of(attempt), List.of());
    }

    private static <T extends FactValue> FactEntry<T> stoppedEntry(FactQuery<T> query,
            KernelEvidenceProvider<?> provider, Object input, ProviderAttempt attempt, StableCode reason) {
        boolean supported = supports(provider, query, input);
        FactResult<T> result = supported
                ? new FactResult<>(FactState.FAILED, false, List.of(),
                        List.of(new FactAttempt.FromProvider(query, attempt, FactAttempt.State.FAILED, reason)), List.of())
                : new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of());
        return new FactEntry<>(query, result);
    }

    private static CombinedFactReport combine(AnalysisRequest request,
            List<ProviderFactReport> reports) {
        if (reports.isEmpty()) return ((ExtractionOutcome.Completed<CombinedFactReport>)
                new KernelAnalyzer().complete(request, List.of())).report();
        return CombinedFactReport.merge(request, reports.get(0).producer(), reports);
    }

    private static SourceKind sourceKind(KernelInput input) {
        if (input instanceof KernelInput.AndroidBoot) return SourceKind.ANDROID_BOOT;
        if (input instanceof KernelInput.Arm64Image) return SourceKind.ARM64_IMAGE;
        if (input instanceof KernelInput.Vmlinux) return SourceKind.ELF_VMLINUX;
        if (input instanceof KernelInput.SystemMap) return SourceKind.SYSTEM_MAP;
        if (input instanceof KernelInput.KallsymsText) return SourceKind.KALLSYMS_TEXT;
        if (input instanceof KernelInput.ProcKallsyms) return SourceKind.PROC_KALLSYMS;
        throw new IllegalArgumentException("input has no symbol source kind");
    }

    private static final class AnalyzerInterrupted extends RuntimeException {
        AnalyzerInterrupted(InterruptedException cause) { super(cause); }
    }
    private static final class AnalyzerOutcomeException extends RuntimeException {
        final ExtractionOutcome<?> outcome;
        AnalyzerOutcomeException(ExtractionOutcome<?> outcome) { this.outcome = outcome; }
    }

    private ExtractionOutcome<CombinedFactReport> analyzeExternalCalls(
            AnalysisRequest request, List<? extends ProviderCall<?>> calls) {
        try {
            return analyzeInternal(request, calls);
        } catch (OutOfMemoryError allocation) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            return resourceFailure();
        }
    }

    private ExtractionOutcome<CombinedFactReport> analyzeInternal(
            AnalysisRequest request, List<? extends ProviderCall<?>> calls) {
        if (request == null || calls == null) return rejected("request.invalid");
        List<ProviderCall<?>> owned;
        try { owned = List.copyOf(calls); }
        catch (RuntimeException invalid) { return rejected("request.invalid"); }
        if (Thread.currentThread().isInterrupted())
            return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
        if (owned.isEmpty()) return complete(request, List.of());

        ArrayList<AttemptResult> gathered = new ArrayList<>();
        for (int index = 0; index < owned.size(); index++) {
            if (Thread.currentThread().isInterrupted())
                return new ExtractionOutcome.Cancelled<>(CancellationReason.CALLER_REQUEST);
            ProviderCall<?> call = owned.get(index);
            List<FactQuery<?>> supported = request.queries().stream().filter(call::supports).toList();
            if (supported.isEmpty()) {
                gathered.add(new AttemptResult(index, null, ProviderTerminalState.NOT_APPLICABLE,
                        new StableCode("analysis.no_matching_query"), null,
                        call.provider(), call.input()));
                continue;
            }
            AnalysisRequest providerRequest;
            try { providerRequest = new AnalysisRequest(supported); }
            catch (RuntimeException invalid) { return rejected("request.invalid"); }
            ExtractionOutcome<ProviderFactReport> outcome;
            try { outcome = call.extract(providerRequest); }
            catch (RuntimeException providerFailure) {
                gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                        new StableCode("analysis.provider_failed"), null,
                        call.provider(), call.input()));
                continue;
            }
            if (outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed) {
                ProviderFactReport report = completed.report();
                if (!providerRequest.equals(report.request()) || call.kind() != report.kind())
                    return rejected("provider.report_capability_mismatch");
                try {
                    validateCapabilities(providerRequest, call, report);
                    ProviderFactReport expanded = expandToRequest(request, providerRequest, report);
                    gathered.add(new AttemptResult(index, expanded, null, null, report.producer(),
                            call.provider(), call.input()));
                } catch (ProviderContractFailure invalid) {
                    return rejected("provider.report_capability_mismatch");
                } catch (RuntimeException invalid) {
                    return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
                }
            } else if (outcome instanceof ExtractionOutcome.Rejected<ProviderFactReport> rejected) {
                gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                        rejected.failure().detailCode(), null, call.provider(), call.input()));
            } else if (outcome instanceof ExtractionOutcome.Failed<ProviderFactReport> providerFailure) {
                if (providerFailure.stage() == FailureStage.CLEANUP
                        || providerFailure.stage() == FailureStage.INTERNAL_INVARIANT)
                    return new ExtractionOutcome.Failed<>(providerFailure.stage(), providerFailure.failure());
                if (call.input() instanceof StaticDataInput.AndroidBootWithFacts
                        && providerFailure.failure().detailCode().value().equals("input.source_contract"))
                    return new ExtractionOutcome.Failed<>(FailureStage.COORDINATION, providerFailure.failure());
                if (providerFailure.stage() == FailureStage.RESOURCE) {
                    gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                            providerFailure.failure().detailCode(), null, call.provider(), call.input()));
                } else gathered.add(new AttemptResult(index, null, ProviderTerminalState.FAILED,
                        providerFailure.failure().detailCode(), null, call.provider(), call.input()));
            } else if (outcome instanceof ExtractionOutcome.Cancelled<ProviderFactReport> cancelled) {
                return new ExtractionOutcome.Cancelled<>(cancelled.reason());
            }
        }
        return complete(request, gathered);
    }

    private static ProviderFactReport expandToRequest(AnalysisRequest request,
            AnalysisRequest providerRequest, ProviderFactReport report) {
        ProviderAttempt primary = report.attempts().stream()
                .filter(attempt -> attempt.kind() == report.kind()).findFirst()
                .orElseThrow(ProviderContractFailure::new);
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (providerRequest.queries().contains(query)) {
                entries.add(entry(query, report.result(castQuery(query))));
            } else {
                entries.add(entry(query, new FactResult<>(FactState.UNSUPPORTED, false,
                        List.of(), List.of(), List.of(), List.of())));
            }
        }
        List<SourceAttempt> primarySources = report.sources().stream()
                .filter(source -> source.providerAttempt() == primary).toList();
        return new ProviderFactReport(request, report.producer(), report.kind(), entries,
                primarySources, primary);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static FactEntry<?> entry(FactQuery query, FactResult result) {
        return new FactEntry(query, result);
    }

    private ExtractionOutcome<CombinedFactReport> complete(AnalysisRequest request,
            List<AttemptResult> gathered) {
        try {
            ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(
                    KernelAnalyzer.class.getClassLoader());
            ArrayList<ProviderFactReport> reports = new ArrayList<>();
            IdentityHashMap<ProviderFactReport, Boolean> seenReports = new IdentityHashMap<>();
            for (AttemptResult item : gathered) {
                if (item.producer != null && !item.producer.equals(producer))
                    return rejected("producer.mismatch");
                if (item.report != null && seenReports.put(item.report, true) != null)
                    return failed(FailureStage.RECONCILIATION, "analysis.duplicate_report");
                if (item.report != null) {
                    reports.add(item.report);
                } else {
                    reports.add(stoppedReport(request, producer, item.provider, item.input,
                            item.terminal, item.reason));
                }
            }
            return new ExtractionOutcome.Completed<>(CombinedFactReport.merge(request, producer, reports));
        } catch (RuntimeException invalid) {
            return failed(FailureStage.RECONCILIATION, "analysis.report_invalid");
        }
    }

    private static Object sourceOf(Object input) {
        if (input instanceof BtfInput.Raw raw) return raw.source();
        if (input instanceof SymbolInput symbols) return symbols.source();
        if (input instanceof StaticDataInput data) return data.source();
        if (input instanceof CodeInput.Arm64Image image) return image.source();
        if (input instanceof CodeInput.AndroidBoot boot) return boot.source();
        return null;
    }

    private static ProviderFactReport stoppedReport(AnalysisRequest request, ExtractorBuildIdentity producer,
            KernelEvidenceProvider<?> provider, Object input, ProviderTerminalState terminal, StableCode reason) {
        ArrayList<FactEntry<?>> entries = new ArrayList<>();
        ProviderAttempt attempt = new ProviderAttempt(provider.kind(), terminal, reason, producer, List.of());
        for (FactQuery<?> query : request.queries())
            entries.add(stoppedEntry(query, provider, input, terminal, reason, attempt));
        return new ProviderFactReport(request, producer, provider.kind(), entries, List.of(),
                attempt);
    }

    private static <T extends FactValue> FactEntry<T> stoppedEntry(FactQuery<T> query,
            KernelEvidenceProvider<?> provider, Object input, ProviderTerminalState terminal, StableCode reason,
            ProviderAttempt attempt) {
        FactResult<T> result = terminal == ProviderTerminalState.NOT_APPLICABLE
                ? new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of())
                : supports(provider, query, input)
                    ? new FactResult<>(FactState.FAILED, false, List.of(),
                            List.of(new FactAttempt.FromProvider(query, attempt, FactAttempt.State.FAILED, reason)),
                            List.of())
                : new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of());
        return new FactEntry<>(query, result);
    }

    private static void validateCapabilities(AnalysisRequest request, ProviderCall<?> call,
            ProviderFactReport report) {
        validateCapabilities(request, call.provider(), call.input(), report);
    }

    private static void validateCapabilities(AnalysisRequest request, KernelEvidenceProvider<?> provider,
            Object input, ProviderFactReport report) {
        for (FactQuery<?> query : request.queries()) {
            boolean supported = supports(provider, query, input);
            FactResult<?> result = report.result(castQuery(query));
            if (!supported && (result.state() != FactState.UNSUPPORTED || !result.candidates().isEmpty()
                    || result.attempts().stream().anyMatch(item -> item.state() != FactAttempt.State.NO_INPUT
                            && item.state() != FactAttempt.State.SKIPPED)))
                throw new ProviderContractFailure();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    @SuppressWarnings("unchecked")
    private static boolean supports(KernelEvidenceProvider<?> provider, FactQuery<?> query, Object input) {
        return ((KernelEvidenceProvider<Object>) provider).supports(query, input);
    }

    private static ExtractionOutcome.Rejected<CombinedFactReport> rejected(String detail) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new StableCode("request.invalid"), new StableCode(detail)));
    }

    private static ExtractionOutcome.Failed<CombinedFactReport> failed(FailureStage stage, String detail) {
        return new ExtractionOutcome.Failed<>(stage, new ExtractionFailure(
                new StableCode("analysis.failed"), new StableCode(detail)));
    }

    private static ExtractionOutcome.Failed<CombinedFactReport> resourceFailure() {
        return new ExtractionOutcome.Failed<>(FailureStage.RESOURCE,
                new ExtractionFailure(new StableCode("resource.failed"),
                        new StableCode("resource.allocation_failed")));
    }

    private record AttemptResult(int ordinal, ProviderFactReport report,
            ProviderTerminalState terminal, StableCode reason, ExtractorBuildIdentity producer,
            KernelEvidenceProvider<?> provider, Object input) {}
    private static final class ProviderCancelled extends RuntimeException {}
    private static final class ProviderContractFailure extends RuntimeException {}
    private static final class ProviderHardFailure extends RuntimeException {
        final FailureStage stage;
        final ExtractionFailure failure;
        ProviderHardFailure(FailureStage stage, ExtractionFailure failure) {
            this.stage = stage;
            this.failure = failure;
        }
    }
}
