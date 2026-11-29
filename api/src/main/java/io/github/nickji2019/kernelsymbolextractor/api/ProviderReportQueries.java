package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ProviderReportContractValidator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class ProviderReportQueries {
    private ProviderReportQueries() {}

    static void validate(ExtractionRequestSet request, ExtractorBuildIdentity producer,
            ProviderReport run, ProviderKind kind) {
        ModelSupport.require(request, "request");
        ModelSupport.require(producer, "producer");
        ModelSupport.require(run, "provider");
        if (run.kind() != kind || !producer.equals(run.producer())
                || !ProviderReportContractValidator.valid(request, run))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "provider");
    }

    static <T extends FactValue> ProbeLookup<T> lookup(ExtractionRequestSet request,
            ProviderReport run, ProbeSpec probe, Class<T> valueClass) {
        boolean requested = request.facts().stream().anyMatch(f -> f.probes().contains(probe));
        if (!requested) return new ProbeLookup<>(new ProbeLookup.NotRequested<>(), List.of());
        LinkedHashSet<T> distinct = new LinkedHashSet<>();
        List<SourceProbeResult<T>> sources = new ArrayList<>();
        boolean invalid = false;
        for (SourceReport source : run.sources()) {
            Map<String, List<ProviderObservation>> byFact = new LinkedHashMap<>();
            for (ProviderObservation observation : source.observations()) {
                if (Objects.equals(observation.probe(), probe))
                    byFact.computeIfAbsent(observation.factKey(), ignored -> new ArrayList<>())
                            .add(observation);
            }
            List<ProviderObservation> first = null;
            for (List<ProviderObservation> group : byFact.values()) {
                if (first == null) first = group;
                else if (first.size() != group.size()) invalid = true;
                else for (int i = 0; i < first.size(); i++)
                    if (!sameObservation(first.get(i), group.get(i))) invalid = true;
            }
            if (first == null) {
                if (source.state() == SourceState.READY) invalid = true;
                sources.add(run.terminal() == ProviderTerminalState.FAILED
                        ? new SourceProbeResult.Failed<>(source.state(), source.reasonCode())
                        : new SourceProbeResult.Unavailable<>(source.state(), source.reasonCode()));
                continue;
            }
            List<T> candidates = new ArrayList<>();
            for (ProviderObservation observation : first) {
                if (observation instanceof ProviderObservation.Candidate c) {
                    if (!valueClass.isInstance(c.value())) invalid = true;
                    else { T value = valueClass.cast(c.value()); candidates.add(value); distinct.add(value); }
                }
            }
            if (!candidates.isEmpty()) {
                if (candidates.size() != first.size() || source.state() != SourceState.READY)
                    invalid = true;
                sources.add(new SourceProbeResult.Candidates<>(source.state(), candidates));
            } else if (first.size() == 1 && first.get(0) instanceof ProviderObservation.Miss m) {
                if (source.state() != SourceState.READY) invalid = true;
                sources.add(new SourceProbeResult.Miss<>(source.state(), m.reason()));
            } else if (first.size() == 1 && first.get(0) instanceof ProviderObservation.Unavailable u) {
                sources.add(new SourceProbeResult.Unavailable<>(source.state(), u.reason()));
            } else if (first.size() == 1 && first.get(0) instanceof ProviderObservation.Failed f) {
                sources.add(new SourceProbeResult.Failed<>(source.state(), f.reason()));
            } else {
                invalid = true;
                sources.add(new SourceProbeResult.Failed<>(source.state(), source.reasonCode()));
            }
        }
        ProbeLookup.CandidateResolution<T> resolution = invalid ? new ProbeLookup.Invalid<>()
                : distinct.isEmpty() ? new ProbeLookup.NoCandidate<>()
                : distinct.size() == 1 ? new ProbeLookup.Value<>(distinct.iterator().next())
                : new ProbeLookup.Conflict<>(new ArrayList<>(distinct));
        return new ProbeLookup<>(resolution, sources);
    }

    private static boolean sameObservation(ProviderObservation a, ProviderObservation b) {
        if (a.getClass() != b.getClass()) return false;
        if (a instanceof ProviderObservation.Candidate x && b instanceof ProviderObservation.Candidate y)
            return x.value().equals(y.value()) && x.location().equals(y.location()) &&
                    x.supports().equals(y.supports());
        if (a instanceof ProviderObservation.Miss x && b instanceof ProviderObservation.Miss y)
            return x.reason().equals(y.reason());
        if (a instanceof ProviderObservation.Unavailable x && b instanceof ProviderObservation.Unavailable y)
            return x.reason().equals(y.reason());
        if (a instanceof ProviderObservation.Failed x && b instanceof ProviderObservation.Failed y)
            return x.reason().equals(y.reason());
        return false;
    }
}
