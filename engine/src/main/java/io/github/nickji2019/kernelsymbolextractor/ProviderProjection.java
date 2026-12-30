package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.execution.*;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedOperation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.AnalysisRequestAdapter;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.SymbolInput;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.stream.Collectors;


/** Projects provider evidence without selecting or invoking an implementation. */
final class ProviderProjection {
    private ProviderProjection() {}

    /**
     * Maps an image byte range through coordinate mappings, returning no location when it cannot be
     * represented.
     */
    static EvidenceLocation mapPreparedImageRange(
            UInt64 imageOffset, UInt64 length, List<CoordinateMapping> mappings) {
        java.math.BigInteger offset = new java.math.BigInteger(imageOffset.toUnsignedString());
        java.math.BigInteger size = new java.math.BigInteger(length.toUnsignedString());
        for (int index = mappings.size() - 1; index >= 0; index--) {
            CoordinateMapping mapping = mappings.get(index);
            if (mapping instanceof CoordinateMapping.Exact exact) {
                java.math.BigInteger output =
                        new java.math.BigInteger(exact.outputOffset().toUnsignedString());
                java.math.BigInteger limit =
                        output.add(new java.math.BigInteger(exact.length().toUnsignedString()));
                if (offset.compareTo(output) < 0 || offset.add(size).compareTo(limit) > 0)
                    return null;
                offset =
                        new java.math.BigInteger(exact.inputOffset().toUnsignedString())
                                .add(offset.subtract(output));
            } else if (mapping instanceof CoordinateMapping.ContainerRangeOnly container) {
                offset = new java.math.BigInteger(container.inputOffset().toUnsignedString());
                size = new java.math.BigInteger(container.inputLength().toUnsignedString());
            }
            if (offset.add(size).bitLength() > 64) return null;
        }
        return new EvidenceLocation.ArtifactByteRange(
                UInt64.fromBits(offset.longValue()), UInt64.fromBits(size.longValue()));
    }

    /** Reports whether a provider kind supports this query for the concrete input type. */
    static boolean supports(ProviderKind kind, FactQuery<?> query, Object input) {
        if (!PreparedOperation.supports(kind, query)) return false;
        if (kind != ProviderKind.SYMBOL) return input != null;
        AddressSpace requested = PreparedOperation.requestedSpace(query);
        if (requested == null || input == null) return false;
        if (input instanceof SymbolInput.SystemMap)
            return requested == AddressSpace.STATIC_VIRTUAL
                    || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof SymbolInput.ProcKallsyms)
            return requested == AddressSpace.RUNTIME_VIRTUAL
                    || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof SymbolInput.KallsymsText text)
            return requested == text.declaredSpace() || requested == AddressSpace.TEXT_RELATIVE;
        if (input instanceof KernelResource resource) {
            AddressSpace nativeSpace =
                    resource instanceof SymbolText text
                            ? text.addressSpace()
                            : AddressSpace.STATIC_VIRTUAL;
            return PreparedOperation.acceptsSymbol(query, nativeSpace);
        }
        return requested == AddressSpace.STATIC_VIRTUAL || requested == AddressSpace.TEXT_RELATIVE;
    }

    /** Assembles an observation batch from a provider report and its dependency report. */
    private static ObservationBatch assemble(
            AnalysisRequest request, ProviderReport report, FactReport dependencies, Object input) {
        if (request == null)
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_FIELD, "request");
        ProviderAttempt providerAttempt =
                new ProviderAttempt(
                        report.kind(),
                        report.terminal(),
                        report.reasonCode(),
                        report.producer(),
                        report.diagnostics());
        java.util.IdentityHashMap<SourceReport, java.util.Map<FactScope, SourceAttempt>> byRaw =
                new java.util.IdentityHashMap<>();
        java.util.IdentityHashMap<SourceReport, KernelResource> resourceByRaw =
                new java.util.IdentityHashMap<>();
        java.util.ArrayList<SourceAttempt> sources = new java.util.ArrayList<>();
        List<KernelResource> resourceInputs = resourceInputs(input);
        for (int rawIndex = 0; rawIndex < report.sources().size(); rawIndex++) {
            SourceReport raw = report.sources().get(rawIndex);
            if (rawIndex < resourceInputs.size())
                resourceByRaw.put(raw, resourceInputs.get(rawIndex));
            java.util.LinkedHashSet<FactScope> scopes = new java.util.LinkedHashSet<>();
            for (FactQuery<?> query : request.queries())
                if (supports(report.kind(), query, input)) scopes.add(query.scope());
            if (scopes.isEmpty()
                    && !request.queries().isEmpty()
                    && !(input instanceof KernelResource && report.kind() == ProviderKind.SYMBOL))
                scopes.add(request.queries().get(0).scope());
            else if (scopes.isEmpty() && !request.queries().isEmpty())
                scopes.add(FactScope.kernelImage());
            java.util.LinkedHashMap<FactScope, SourceAttempt> scoped =
                    new java.util.LinkedHashMap<>();
            for (FactScope scope : scopes) {
                SourceAttempt source =
                        new SourceAttempt(
                                scope,
                                raw.sourceKind(),
                                raw.detectedFormat(),
                                raw.state(),
                                raw.reasonCode(),
                                raw.sourceByteCount(),
                                providerAttempt);
                scoped.put(scope, source);
                sources.add(source);
            }
            byRaw.put(raw, scoped);
        }
        java.util.ArrayList<FactEntry<?>> entries = new java.util.ArrayList<>();
        for (int index = 0; index < request.queries().size(); index++)
            entries.add(
                    projectQuery(
                            request.queries().get(index),
                            AnalysisRequestAdapter.legacyHandle(index),
                            report,
                            providerAttempt,
                            byRaw,
                            resourceByRaw,
                            dependencies,
                            input));
        return new ObservationBatch(
                request,
                report.producer(),
                report.kind(),
                entries,
                List.of(providerAttempt),
                sources);
    }

    /** Returns the kernel resources represented by a provider input. */
    private static List<KernelResource> resourceInputs(Object input) {
        if (input instanceof KernelResource resource) return List.of(resource);
        if (input instanceof List<?> list
                && list.stream().allMatch(KernelResource.class::isInstance)) {
            java.util.ArrayList<KernelResource> resources = new java.util.ArrayList<>(list.size());
            for (Object value : list) resources.add((KernelResource) value);
            return List.copyOf(resources);
        }
        return List.of();
    }

    /**
     * Projects one analyzer observation into a typed fact entry, binding its evidence and
     * provenance.
     */
    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactEntry<T> projectQuery(
            FactQuery<?> untyped,
            String factKey,
            ProviderReport report,
            ProviderAttempt providerAttempt,
            java.util.IdentityHashMap<SourceReport, java.util.Map<FactScope, SourceAttempt>> byRaw,
            java.util.IdentityHashMap<SourceReport, KernelResource> resourceByRaw,
            FactReport dependencies,
            Object input) {
        FactQuery<T> query = (FactQuery<T>) untyped;
        if (!query.providers().allows(report.kind()))
            return new FactEntry<>(
                    query,
                    new FactResult<>(
                            FactState.UNSUPPORTED, false, List.of(), List.of(), List.of()));
        var request = AnalysisRequestAdapter.toLegacy(AnalysisRequest.of(query));
        ProbeSpec probe = request.facts().get(0).probes().get(0);
        boolean applicable =
                supports(report.kind(), query, input)
                        && ProviderProbeCatalog.accepts(report.kind(), probe)
                        && report.sources().stream()
                                .noneMatch(source -> source.state() == SourceState.REDACTED);
        java.util.LinkedHashMap<T, java.util.List<FactEvidence>> groups =
                new java.util.LinkedHashMap<>();
        java.util.ArrayList<RecoveredCandidate<T>> recovered = new java.util.ArrayList<>();
        boolean partialEvidence = false;
        java.util.ArrayList<FactAttempt> attempts = new java.util.ArrayList<>();
        java.util.LinkedHashSet<io.github.nickji2019.kernelsymbolextractor.api.id.StableCode>
                diagnostics = new java.util.LinkedHashSet<>();
        report.diagnostics().stream()
                .map(ExtractionDiagnostic::detailCode)
                .forEach(diagnostics::add);
        boolean complete = applicable && report.terminal() == ProviderTerminalState.COMPLETED;
        boolean failed = applicable && report.terminal() == ProviderTerminalState.FAILED;
        if (applicable) {
            for (SourceReport raw : report.sources()) {
                SourceAttempt source = byRaw.get(raw).get(query.scope());
                List<ProviderObservation> matched =
                        raw.observations().stream()
                                .filter(
                                        item ->
                                                item.factKey().equals(factKey)
                                                        && item.probe().equals(probe))
                                .collect(Collectors.toList());
                FactAttempt.State state;
                io.github.nickji2019.kernelsymbolextractor.api.id.StableCode reason =
                        raw.reasonCode();
                if (!matched.isEmpty()
                        && matched.stream()
                                .allMatch(
                                        item ->
                                                item instanceof ProviderObservation.Candidate
                                                        || item
                                                                instanceof
                                                                ProviderObservation
                                                                        .RecoveryCandidate)) {
                    state = FactAttempt.State.CANDIDATE;
                    reason =
                            new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                    "none");
                    for (ProviderObservation observation : matched) {
                        FactValue candidateValue;
                        EvidenceLocation candidateLocation;
                        List<SupportObservation> supports;
                        RecoveryStatus recoveryStatus = null;
                        DamageObservation recoveryDamage = null;
                        if (observation instanceof ProviderObservation.Candidate candidate) {
                            candidateValue = candidate.value();
                            candidateLocation = candidate.location();
                            supports = candidate.supports();
                        } else {
                            ProviderObservation.RecoveryCandidate candidate =
                                    (ProviderObservation.RecoveryCandidate) observation;
                            candidateValue = candidate.value();
                            candidateLocation = candidate.location();
                            supports = List.of();
                            recoveryStatus = candidate.status();
                            recoveryDamage = candidate.damage();
                        }
                        if (query.valueClass().isInstance(candidateValue)) {
                            T value = query.valueClass().cast(candidateValue);
                            List<SupportObservation> boundSupports =
                                    bindSupports(supports, raw, source, resourceByRaw.get(raw));
                            EvidenceLocation location =
                                    bindLocation(
                                            candidateLocation, raw, source, resourceByRaw.get(raw));
                            if (recoveryStatus == null) {
                                groups.computeIfAbsent(
                                                value, ignored -> new java.util.ArrayList<>())
                                        .add(
                                                new CandidateEvidence(
                                                        query.factKind(),
                                                        EvidenceMethod.forQuery(
                                                                report.kind(), query),
                                                        source,
                                                        location,
                                                        boundSupports));
                            } else {
                                RecoveryEvidence evidence =
                                        new RecoveryEvidence(
                                                EvidenceMethod.forQuery(ProviderKind.BTF, query),
                                                source,
                                                location,
                                                recoveryStatus);
                                recovered.add(
                                        new RecoveredCandidate<>(
                                                query,
                                                value,
                                                evidence,
                                                bindDamage(
                                                        recoveryDamage,
                                                        raw,
                                                        source,
                                                        resourceByRaw.get(raw))));
                                if (recoveryStatus == RecoveryStatus.UNIQUE_WITHIN_OCCURRENCE)
                                    groups.computeIfAbsent(
                                                    value, ignored -> new java.util.ArrayList<>())
                                            .add(evidence);
                                else partialEvidence = true;
                            }
                        } else
                            diagnostics.add(
                                    new io.github.nickji2019.kernelsymbolextractor.api.id
                                            .StableCode("fact.type_mismatch"));
                    }
                } else if (matched.size() == 1
                        && matched.get(0) instanceof ProviderObservation.Miss miss) {
                    state = FactAttempt.State.MISS;
                    reason = miss.reason();
                } else if (matched.size() == 1
                        && matched.get(0) instanceof ProviderObservation.Unavailable unavailable) {
                    state = FactAttempt.State.UNAVAILABLE;
                    reason = unavailable.reason();
                    complete = false;
                    partialEvidence |=
                            raw.state() == SourceState.PARTIAL
                                    || raw.state() == SourceState.BTF_CORRUPT
                                            && !raw.damageObservations().isEmpty();
                } else if (matched.size() == 1
                        && matched.get(0) instanceof ProviderObservation.Failed failure) {
                    state = FactAttempt.State.FAILED;
                    reason = failure.reason();
                    complete = false;
                    failed = true;
                } else {
                    state =
                            raw.state() == SourceState.READY
                                    ? FactAttempt.State.FAILED
                                    : FactAttempt.State.UNAVAILABLE;
                    partialEvidence |=
                            raw.state() == SourceState.PARTIAL
                                    || raw.state() == SourceState.BTF_CORRUPT
                                            && !raw.damageObservations().isEmpty();
                    complete = false;
                    failed |= state == FactAttempt.State.FAILED;
                }
                attempts.add(new FactAttempt.FromSource(query, source, state, reason));
            }
            if (report.sources().isEmpty() && failed)
                attempts.add(
                        new FactAttempt.FromProvider(
                                query,
                                providerAttempt,
                                FactAttempt.State.FAILED,
                                report.reasonCode()));
        }
        boolean authoritative =
                groups.values().stream()
                        .flatMap(List::stream)
                        .anyMatch(
                                evidence ->
                                        evidence instanceof CandidateEvidence
                                                && evidence.source().state() == SourceState.READY);
        if (authoritative) {
            groups.values()
                    .forEach(
                            evidence ->
                                    evidence.removeIf(
                                            item ->
                                                    !(item instanceof CandidateEvidence)
                                                            || item.source().state()
                                                                    != SourceState.READY));
            groups.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        } else if (partialEvidence) groups.clear();
        boolean promotedRecovery =
                groups.values().stream()
                        .flatMap(List::stream)
                        .anyMatch(RecoveryEvidence.class::isInstance);
        java.util.ArrayList<ValueCandidate<T>> candidates = new java.util.ArrayList<>();
        for (var group : groups.entrySet()) {
            List<FactEvidence> evidence = List.copyOf(group.getValue());
            candidates.add(
                    new ValueCandidate<>(
                            group.getKey(),
                            evidenceLevel(evidence),
                            policySatisfied(query, evidence),
                            evidence));
        }
        boolean isolatedBtfFailure =
                authoritative
                        && report.kind() == ProviderKind.BTF
                        && report.terminal() == ProviderTerminalState.COMPLETED;
        FactState state =
                !diagnostics.isEmpty()
                        ? FactState.INVALID
                        : failed && !isolatedBtfFailure
                                ? FactState.FAILED
                                : partialEvidence && !authoritative
                                        ? FactState.PARTIAL
                                        : candidates.size() > 1
                                                ? FactState.CONFLICT
                                                : candidates.size() == 1
                                                        ? FactState.VALUE
                                                        : !applicable
                                                                ? FactState.UNSUPPORTED
                                                                : FactState.NO_CANDIDATE;
        List<SupportingFact<?>> supporting = List.of();
        if (query instanceof FactQuery.InitializedObject object && dependencies != null) {
            FactQuery.StructLayout layout =
                    FactQuery.structLayout(
                            object.scope(), object.typeName(), object.verification());
            FactQuery.SymbolLookup symbol =
                    FactQuery.symbol(
                            object.scope(),
                            object.symbolName(),
                            AddressSpace.TEXT_RELATIVE,
                            object.verification());
            supporting =
                    List.of(
                            supporting(layout, dependencies.result(layout)),
                            supporting(symbol, dependencies.result(symbol)));
            if (supporting.stream().anyMatch(item -> item.result().state() == FactState.INVALID))
                state = FactState.INVALID;
            else if (supporting.stream()
                    .anyMatch(item -> item.result().state() == FactState.FAILED))
                state = FactState.FAILED;
            else if (supporting.stream()
                    .anyMatch(item -> item.result().state() == FactState.CONFLICT)) {
                state = FactState.CONFLICT;
                candidates.clear();
            }
            if (state == FactState.INVALID
                    || state == FactState.FAILED
                    || state == FactState.CONFLICT) complete = false;
        }
        return new FactEntry<>(
                query,
                new FactResult<>(
                        state,
                        (authoritative || promotedRecovery || complete)
                                && state != FactState.INVALID
                                && state != FactState.FAILED
                                && state != FactState.PARTIAL,
                        candidates,
                        attempts,
                        List.copyOf(diagnostics),
                        supporting,
                        recovered));
    }

    /** Binds a damage observation to its source attempt and resource coordinates. */
    private static DamageObservation bindDamage(
            DamageObservation damage,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        return new DamageObservation(
                damage.reason(),
                bindDamageRanges(damage.checkedRanges(), raw, source, resource),
                bindDamageRanges(damage.unknownRanges(), raw, source, resource));
    }

    /** Binds each damage range to the source and resource coordinates. */
    private static List<DamageRange> bindDamageRanges(
            List<DamageRange> ranges,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        return ranges.stream()
                .map(
                        range ->
                                new DamageRange(
                                        range.logicalRange(),
                                        bindLocation(
                                                range.sourceLocation(), raw, source, resource)))
                .collect(Collectors.toList());
    }

    /** Maps a provider location to the corresponding public source location. */
    private static EvidenceLocation bindLocation(
            EvidenceLocation location,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        if (!(location instanceof EvidenceLocation.ArtifactByteRange viewRange)) return location;
        if (resource instanceof SymbolText) return location;
        if ((raw.sourceKind() == SourceKind.ARM64_IMAGE
                        || raw.sourceKind() == SourceKind.ANDROID_BOOT)
                && raw.conversionSteps().stream()
                        .anyMatch(
                                step ->
                                        step.operation()
                                                == ArtifactConversionOperation.IMAGE_BTF_SLICE))
            return bindImageBtfLocation(viewRange, raw, source);
        java.util.ArrayList<ViewProvenance.Conversion> steps = new java.util.ArrayList<>();
        EvidenceLocation leafLocation = viewRange;
        if (resource != null) {
            ResourceOrigin origin = resource.origin();
            List<ArtifactConversionStep> conversions = origin.steps();
            List<CoordinateMapping> mappings = origin.mappings();
            if (resource instanceof ElfSymbolTable
                    && !mappings.isEmpty()
                    && mappings.get(0) instanceof CoordinateMapping.Exact exact) {
                java.math.BigInteger rootOffset =
                        new java.math.BigInteger(exact.inputOffset().toUnsignedString())
                                .add(
                                        new java.math.BigInteger(
                                                viewRange.offset().toUnsignedString()));
                if (rootOffset.bitLength() > 64)
                    throw new ModelConstructionException(
                            ModelConstructionException.Reason.INVALID_VALUE, "location");
                leafLocation =
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(rootOffset.longValue()), viewRange.length());
            }
            for (int index = 0; index < conversions.size(); index++) {
                ArtifactConversionStep step = conversions.get(index);
                CoordinateMapping mapping = mappings.get(index);
                steps.add(
                        new ViewProvenance.Conversion(
                                step.operation(),
                                step.inputOffset(),
                                step.inputLength(),
                                step.outputFormat(),
                                step.outputByteCount(),
                                mapping));
            }
            if (raw.conversionSteps().size() > conversions.size()) {
                for (int index = conversions.size();
                        index < raw.conversionSteps().size();
                        index++) {
                    ArtifactConversionStep step = raw.conversionSteps().get(index);
                    CoordinateMapping mapping =
                            new CoordinateMapping.Exact(
                                    step.inputOffset(), UInt64.fromBits(0), step.outputByteCount());
                    steps.add(
                            new ViewProvenance.Conversion(
                                    step.operation(),
                                    step.inputOffset(),
                                    step.inputLength(),
                                    step.outputFormat(),
                                    step.outputByteCount(),
                                    mapping));
                }
            }
        } else if (!raw.conversionSteps().isEmpty()) {
            for (ArtifactConversionStep step : raw.conversionSteps()) {
                CoordinateMapping mapping;
                if (step.operation() == ArtifactConversionOperation.GZIP_DECOMPRESS
                        || step.operation() == ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS) {
                    mapping =
                            new CoordinateMapping.ContainerRangeOnly(
                                    step.inputOffset(), step.inputLength());
                } else {
                    mapping =
                            new CoordinateMapping.Exact(
                                    step.inputOffset(), UInt64.fromBits(0), step.inputLength());
                }
                steps.add(
                        new ViewProvenance.Conversion(
                                step.operation(),
                                step.inputOffset(),
                                step.inputLength(),
                                step.outputFormat(),
                                step.outputByteCount(),
                                mapping));
            }
        } else return location;
        ViewProvenance provenance =
                new ViewProvenance.SingleSourcePath(
                        source, source, steps, ViewTerminal.completed());
        return new EvidenceLocation.ViewAndLeaf(location, leafLocation, provenance, source);
    }

    /** Binds an image BTF record range to its artifact and view provenance. */
    private static EvidenceLocation bindImageBtfLocation(
            EvidenceLocation.ArtifactByteRange recordRange,
            SourceReport raw,
            SourceAttempt source) {
        List<ArtifactConversionStep> sourceSteps = raw.conversionSteps();
        if (sourceSteps.isEmpty()) throw invalidBtfLocation();
        int tableStepIndex = -1;
        for (int index = 0; index < sourceSteps.size(); index++)
            if (sourceSteps.get(index).operation() == ArtifactConversionOperation.IMAGE_BTF_SLICE)
                tableStepIndex = index;
        if (tableStepIndex < 0 || tableStepIndex != sourceSteps.size() - 1)
            throw invalidBtfLocation();
        ArtifactConversionStep tableStep = sourceSteps.get(tableStepIndex);
        java.math.BigInteger recordOffset =
                new java.math.BigInteger(recordRange.offset().toUnsignedString());
        java.math.BigInteger recordLength =
                new java.math.BigInteger(recordRange.length().toUnsignedString());
        java.math.BigInteger tableLength =
                new java.math.BigInteger(tableStep.outputByteCount().toUnsignedString());
        if (recordLength.signum() == 0 || recordOffset.add(recordLength).compareTo(tableLength) > 0)
            throw invalidBtfLocation();

        ArrayList<CoordinateMapping> mappings = new ArrayList<>(sourceSteps.size());
        ArrayList<ViewProvenance.Conversion> conversions = new ArrayList<>(sourceSteps.size());
        for (ArtifactConversionStep step : sourceSteps) {
            CoordinateMapping mapping;
            if (step.operation() == ArtifactConversionOperation.GZIP_DECOMPRESS
                    || step.operation() == ArtifactConversionOperation.LZ4_LEGACY_DECOMPRESS) {
                mapping =
                        new CoordinateMapping.ContainerRangeOnly(
                                step.inputOffset(), step.inputLength());
            } else {
                mapping =
                        new CoordinateMapping.Exact(
                                step.inputOffset(), UInt64.fromBits(0), step.inputLength());
            }
            mappings.add(mapping);
            conversions.add(
                    new ViewProvenance.Conversion(
                            step.operation(),
                            step.inputOffset(),
                            step.inputLength(),
                            step.outputFormat(),
                            step.outputByteCount(),
                            mapping));
        }
        EvidenceLocation mapped =
                mapPreparedImageRange(recordRange.offset(), recordRange.length(), mappings);
        if (!(mapped instanceof EvidenceLocation.ArtifactByteRange leaf))
            throw invalidBtfLocation();
        UInt64 rootBytes = source.sourceByteCount();
        if (rootBytes == null
                || new java.math.BigInteger(leaf.offset().toUnsignedString())
                                .add(new java.math.BigInteger(leaf.length().toUnsignedString()))
                                .compareTo(new java.math.BigInteger(rootBytes.toUnsignedString()))
                        > 0) throw invalidBtfLocation();
        ViewProvenance provenance =
                new ViewProvenance.SingleSourcePath(
                        source, source, conversions, ViewTerminal.completed());
        return new EvidenceLocation.ViewAndLeaf(recordRange, leaf, provenance, source);
    }

    /** Creates the model-construction failure used for an invalid BTF location. */
    private static ModelConstructionException invalidBtfLocation() {
        return new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "location");
    }

    /** Binds supporting observations to the source attempt and resource. */
    private static List<SupportObservation> bindSupports(
            List<SupportObservation> supports,
            SourceReport raw,
            SourceAttempt source,
            KernelResource resource) {
        java.util.ArrayList<SupportObservation> result = new java.util.ArrayList<>(supports.size());
        for (SupportObservation item : supports) {
            java.util.Optional<SourceAttempt> bound =
                    item.source().isPresent() ? item.source() : java.util.Optional.of(source);
            EvidenceLocation location =
                    source.providerAttempt().kind() == ProviderKind.SYMBOL
                            ? bindLocation(item.location(), raw, source, resource)
                            : item.location();
            result.add(
                    new SupportObservation(
                            item.query(),
                            item.value(),
                            item.method(),
                            location,
                            bound,
                            bindSupports(item.supports(), raw, source, resource),
                            item.dependencyLink()));
        }
        return List.copyOf(result);
    }

    /** Wraps a supporting fact query and result in the typed report model. */
    @SuppressWarnings("unchecked")
    static SupportingFact<?> supporting(FactQuery<?> query, FactResult<?> result) {
        return new SupportingFact<>((FactQuery<FactValue>) query, (FactResult<FactValue>) result);
    }

    /** Derives the verification level represented by the supplied evidence. */
    private static VerificationLevel evidenceLevel(List<? extends FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence.level(
                evidence);
    }

    /** Checks whether evidence meets the verification policy declared by the query. */
    static boolean policySatisfied(FactQuery<?> query, List<? extends FactEvidence> evidence) {
        return io.github.nickji2019.kernelsymbolextractor.api.internal.EvidenceIndependence
                .satisfies(query, evidence);
    }

    /** Maps a provider outcome directly to the typed provider-fact outcome. */
    static ExtractionOutcome<ProviderFactReport> direct(
            AnalysisRequest request, ExtractionOutcome<ProviderReport> outcome) {
        return direct(request, outcome, null, null);
    }

    /** Projects an analyzer report outcome into typed provider facts. */
    static ExtractionOutcome<ProviderFactReport> projectAnalyzerReport(
            AnalysisRequest request,
            ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies,
            Object input) {
        return direct(request, outcome, dependencies, input);
    }

    /** Projects an analyzer report outcome into its intermediate observation batch. */
    static ExtractionOutcome<ObservationBatch> projectAnalyzerObservations(
            AnalysisRequest request,
            ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies,
            Object input) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            try {
                return new ExtractionOutcome.Completed<>(
                        assemble(request, completed.report(), dependencies, input));
            } catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(
                        FailureStage.RECONCILIATION,
                        new ExtractionFailure(
                                new StableCode("projection.failed"),
                                new StableCode("report.invalid")));
            }
        }
        if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(
                ((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
    }

    /** Projects a provider outcome using the supplied dependencies and input context. */
    static ExtractionOutcome<ProviderFactReport> direct(
            AnalysisRequest request,
            ExtractionOutcome<ProviderReport> outcome,
            FactReport dependencies,
            Object input) {
        if (outcome instanceof ExtractionOutcome.Completed<ProviderReport> completed) {
            try {
                ObservationBatch batch = assemble(request, completed.report(), dependencies, input);
                ProviderAttempt attempt = batch.attempts().get(0);
                return new ExtractionOutcome.Completed<>(
                        new ProviderFactReport(
                                request,
                                batch.producer(),
                                batch.kind(),
                                batch.entries(),
                                batch.sources(),
                                attempt));
            } catch (RuntimeException invalid) {
                return new ExtractionOutcome.Failed<>(
                        FailureStage.RECONCILIATION,
                        new ExtractionFailure(
                                new StableCode("projection.failed"),
                                new StableCode("report.invalid")));
            }
        }
        if (outcome instanceof ExtractionOutcome.Rejected<ProviderReport> rejected)
            return new ExtractionOutcome.Rejected<>(rejected.stage(), rejected.failure());
        if (outcome instanceof ExtractionOutcome.Failed<ProviderReport> failed)
            return new ExtractionOutcome.Failed<>(failed.stage(), failed.failure());
        return new ExtractionOutcome.Cancelled<>(
                ((ExtractionOutcome.Cancelled<ProviderReport>) outcome).reason());
    }

}
