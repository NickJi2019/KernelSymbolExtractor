package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.*;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Structural contract shared by public report constructors and the engine. */
public final class ProviderReportContractValidator {
    private ProviderReportContractValidator() {}
    private record Key(String fact, ProbeSpec probe) {}
    private static final Set<SourceState> BTF_HARD = EnumSet.of(SourceState.BTF_CORRUPT,
            SourceState.BTF_AMBIGUOUS, SourceState.TARGET_MISMATCH, SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> SYMBOL_HARD = EnumSet.of(SourceState.SOURCE_CORRUPT,
            SourceState.SYMBOL_AMBIGUOUS, SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> BTF_STATES = EnumSet.of(SourceState.READY,
            SourceState.BTF_ABSENT, SourceState.FORMAT_UNSUPPORTED, SourceState.SOURCE_CORRUPT,
            SourceState.BTF_CORRUPT, SourceState.BTF_AMBIGUOUS, SourceState.TARGET_MISMATCH,
            SourceState.EMPTY, SourceState.READ_FAILED, SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> SYMBOL_STATES = EnumSet.of(SourceState.READY,
            SourceState.SYMBOL_ABSENT, SourceState.FORMAT_UNSUPPORTED, SourceState.SOURCE_CORRUPT,
            SourceState.SYMBOL_AMBIGUOUS, SourceState.REDACTED, SourceState.DENIED,
            SourceState.EMPTY, SourceState.READ_FAILED, SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> IMAGE_STATES = EnumSet.of(SourceState.READY,
            SourceState.FORMAT_UNSUPPORTED, SourceState.EMPTY, SourceState.READ_FAILED,
            SourceState.DENIED, SourceState.SOURCE_CORRUPT, SourceState.TARGET_MISMATCH,
            SourceState.LIMIT_EXCEEDED, SourceState.NOT_OPENED);
    private static final Set<SourceState> IMAGE_HARD = EnumSet.of(SourceState.SOURCE_CORRUPT,
            SourceState.TARGET_MISMATCH, SourceState.LIMIT_EXCEEDED);

    public static boolean valid(ExtractionRequestSet request, ProviderReport provider) {
        if (request == null || provider == null ||
                RequestContractValidator.validate(request, RequestContractValidator.REPORT_LIMITS) != null)
            return false;
        List<Key> expected = new ArrayList<>();
        for (FactRequirement fact : request.facts())
            for (ProbeSpec probe : fact.probes())
                if (ProviderProbeCatalog.accepts(provider.kind(), probe))
                    expected.add(new Key(fact.key(), probe));
        if (expected.isEmpty() || !validBudgets(request, provider)) return false;
        return switch (provider.kind()) {
            case BTF, SYMBOL -> validBtfOrSymbol(provider, expected);
            case ARM64_DISASSEMBLY -> false;
            case STATIC_DATA -> validStaticData(provider, expected);
        };
    }

    private static boolean validBudgets(ExtractionRequestSet request, ProviderReport provider) {
        if (provider.sources().size() > ReportContractLimits.ROOT_ARTIFACTS
                || provider.diagnostics().size() > ReportContractLimits.DIAGNOSTICS) return false;
        long observations = 0, supports = 0;
        Map<String, Integer> candidateCounts = new HashMap<>();
        for (SourceReport source : provider.sources()) {
            observations += source.observations().size();
            if (observations > ReportContractLimits.PROVIDER_OBSERVATIONS) return false;
            for (ProviderObservation observation : source.observations()) {
                if (!(observation instanceof ProviderObservation.Candidate candidate)) continue;
                int count = candidateCounts.merge(candidate.factKey(), 1, Integer::sum);
                if (count > ReportContractLimits.CANDIDATES_PER_FACT) return false;
                record Frame(SupportObservation item, int depth) {}
                java.util.ArrayDeque<Frame> pending = new java.util.ArrayDeque<>();
                for (SupportObservation support : candidate.supports()) pending.add(new Frame(support, 1));
                while (!pending.isEmpty()) {
                    Frame frame = pending.removeLast();
                    if (++supports > ReportContractLimits.EVIDENCE_DEPENDENCIES
                            || frame.depth() > ReportContractLimits.EXPRESSION_DEPTH) return false;
                    for (SupportObservation nested : frame.item().supports())
                        pending.add(new Frame(nested, frame.depth() + 1));
                    if (frame.item().dependencyLink().isPresent()) {
                        DependencyLink link = frame.item().dependencyLink().get();
                        supports += link.candidate().evidence().size();
                        if (supports > ReportContractLimits.EVIDENCE_DEPENDENCIES) return false;
                        for (CandidateEvidence evidence : link.candidate().evidence())
                            for (SupportObservation nested : evidence.supports())
                                pending.add(new Frame(nested, frame.depth() + 1));
                    }
                }
            }
        }
        return true;
    }

    private static boolean validBtfOrSymbol(ProviderReport provider, List<Key> expected) {
        if (provider.sources().isEmpty()) return false;
        boolean btf = provider.kind() == ProviderKind.BTF;
        Set<SourceState> allowed = btf ? BTF_STATES : SYMBOL_STATES;
        Set<SourceState> hard = btf ? BTF_HARD : SYMBOL_HARD;
        Set<Key> expectedSet = new HashSet<>(expected);
        boolean anyReady = false, anyFailed = false;
        boolean anyHard = provider.sources().stream().anyMatch(s -> hard.contains(s.state()));
        for (SourceReport source : provider.sources()) {
            SourceState state = source.state();
            if (!allowed.contains(state)) return false;
            if (state == SourceState.READY) anyReady = true;
            Map<Key, List<ProviderObservation>> groups = group(source);
            if (!groups.keySet().equals(expectedSet) || !consistent(groups)) return false;
            for (List<ProviderObservation> family : groups.values()) {
                ProviderObservation first = family.get(0);
                boolean valid;
                if (hard.contains(state)) valid = family.size() == 1 && first instanceof ProviderObservation.Failed;
                else if (anyHard || state != SourceState.READY)
                    valid = family.size() == 1 && first instanceof ProviderObservation.Unavailable;
                else if (first instanceof ProviderObservation.Candidate)
                    valid = family.stream().allMatch(ProviderObservation.Candidate.class::isInstance);
                else if (first instanceof ProviderObservation.Miss)
                    valid = family.size() == 1;
                else if (first instanceof ProviderObservation.Unavailable)
                    valid = !btf && family.size() == 1;
                else valid = first instanceof ProviderObservation.Failed && family.size() == 1;
                if (!valid || family.stream().anyMatch(o -> o instanceof ProviderObservation.Candidate c
                        && hasDependencyLink(c.supports()))) return false;
                if (first instanceof ProviderObservation.Failed) anyFailed = true;
            }
        }
        ProviderTerminalState terminal = anyHard || anyFailed ? ProviderTerminalState.FAILED
                : !anyReady ? ProviderTerminalState.NOT_APPLICABLE : ProviderTerminalState.COMPLETED;
        return provider.terminal() == terminal;
    }

    private static boolean validStaticData(ProviderReport provider, List<Key> expected) {
        if (provider.sources().size() != 1) return false;
        SourceReport source = provider.sources().get(0);
        SourceState state = source.state();
        if ((source.sourceKind() != SourceKind.ANDROID_BOOT
                && source.sourceKind() != SourceKind.ARM64_IMAGE) || !IMAGE_STATES.contains(state)) return false;
        if (state == SourceState.NOT_OPENED && (source.detectedFormat() != DetectedFormat.UNKNOWN
                || source.sourceByteCount() != null || !source.conversionSteps().isEmpty())) return false;
        boolean failed = source.observations().stream().anyMatch(ProviderObservation.Failed.class::isInstance);
        ProviderTerminalState terminal = IMAGE_HARD.contains(state) || state == SourceState.READY && failed
                ? ProviderTerminalState.FAILED
                : state == SourceState.READY ? ProviderTerminalState.COMPLETED
                : ProviderTerminalState.NOT_APPLICABLE;
        if (provider.terminal() != terminal || source.observations().size() != expected.size()) return false;
        Map<Key, List<ProviderObservation>> grouped = group(source);
        if (!grouped.keySet().equals(new HashSet<>(expected)) || !consistent(grouped)) return false;
        long finalSize = source.conversionSteps().isEmpty()
                ? source.sourceByteCount() == null ? 0 : source.sourceByteCount().toBits()
                : source.conversionSteps().get(source.conversionSteps().size() - 1).outputByteCount().toBits();
        UInt64 mapping = null, effective = null;
        for (List<ProviderObservation> observations : grouped.values()) {
            if (observations.size() != 1) return false;
            ProviderObservation observation = observations.get(0);
            if (IMAGE_HARD.contains(state)) {
                if (!(observation instanceof ProviderObservation.Failed)) return false;
            } else if (state != SourceState.READY) {
                if (!(observation instanceof ProviderObservation.Unavailable)) return false;
            } else if (!(observation instanceof ProviderObservation.Failed)
                    && !(observation instanceof ProviderObservation.Unavailable)) {
                if (!(observation instanceof ProviderObservation.Candidate candidate)
                        || !(candidate.probe() instanceof ProbeSpec.InitializedObject probe)
                        || !(candidate.value() instanceof FactValue.InitializedObjectValue value)
                        || !(candidate.location() instanceof EvidenceLocation.InitializedObject loc)
                        || !validObjectSupports(candidate, probe, value)
                        || !value.symbolName().equals(probe.symbolName())
                        || !value.typeName().equals(probe.typeName())
                        || !loc.symbolName().equals(probe.symbolName())
                        || !loc.typeName().equals(probe.typeName())
                        || !loc.symbolTextOffset().equals(value.textRelativeOffset())
                        || !loc.objectByteSize().equals(value.value().byteSize())
                        || mapping != null && !mapping.equals(loc.textImageOffset())
                        || effective != null && !effective.equals(loc.effectiveImageByteCount())) return false;
                mapping = loc.textImageOffset(); effective = loc.effectiveImageByteCount();
                long base = mapping.toBits(), at = base + loc.symbolTextOffset().toBits();
                long end = at + loc.objectByteSize().toBits(), limit = effective.toBits();
                if (Long.compareUnsigned(at, base) < 0 || Long.compareUnsigned(end, at) < 0
                        || Long.compareUnsigned(limit, 0) <= 0 || Long.compareUnsigned(limit, finalSize) > 0
                        || Long.compareUnsigned(end, limit) > 0
                        || loc.imageByteOffset().toBits() != at) return false;
            }
        }
        return true;
    }

    private static boolean validObjectSupports(ProviderObservation.Candidate candidate,
            ProbeSpec.InitializedObject probe, FactValue.InitializedObjectValue value) {
        if (candidate.supports().isEmpty()) return false;
        DependencyLink layout = null, symbol = null;
        int layoutIndex = 0, symbolIndex = 0;
        for (SupportObservation support : candidate.supports()) {
            DependencyLink link = support.dependencyLink().orElse(null);
            if (link == null || link.candidate().evidence().isEmpty()) return false;
            if (link.query() instanceof FactQuery.StructLayout query) {
                if (symbol != null || !query.key().equals(candidate.factKey() + ".layout")
                        || !query.typeName().equals(probe.typeName())
                        || !(link.candidate().value() instanceof FactValue.StructLayoutValue found)
                        || !found.layout().byteSize().equals(value.value().byteSize())) return false;
                if (layout != null && !layout.equals(link)) return false;
                layout = link;
                if (layoutIndex >= link.candidate().evidence().size()
                        || !supportMatches(support, link.candidate().evidence().get(layoutIndex++)))
                    return false;
            } else if (link.query() instanceof FactQuery.SymbolLookup query) {
                if (layout == null || !query.key().equals(candidate.factKey() + ".symbol")
                        || !query.symbolName().equals(probe.symbolName())
                        || query.addressSpace() != AddressSpace.TEXT_RELATIVE
                        || !(link.candidate().value() instanceof FactValue.AddressValue found)
                        || !found.value().equals(value.textRelativeOffset())) return false;
                if (symbol != null && !symbol.equals(link)) return false;
                symbol = link;
                if (symbolIndex >= link.candidate().evidence().size()
                        || !supportMatches(support, link.candidate().evidence().get(symbolIndex++)))
                    return false;
            } else return false;
            if (!support.value().equals(link.candidate().value())) return false;
        }
        return layout != null && symbol != null
                && layoutIndex == layout.candidate().evidence().size()
                && symbolIndex == symbol.candidate().evidence().size();
    }

    private static boolean supportMatches(SupportObservation support, CandidateEvidence evidence) {
        return support.probe().equals(evidence.probe())
                && support.location().equals(evidence.location())
                && support.family() == ProviderProbeCatalog.family(evidence.providerKind())
                && support.supports().equals(evidence.supports());
    }

    private static boolean hasDependencyLink(List<SupportObservation> supports) {
        for (SupportObservation support : supports) {
            if (support.dependencyLink().isPresent() || hasDependencyLink(support.supports())) return true;
        }
        return false;
    }

    private static Map<Key, List<ProviderObservation>> group(SourceReport source) {
        Map<Key, List<ProviderObservation>> groups = new LinkedHashMap<>();
        for (ProviderObservation observation : source.observations())
            groups.computeIfAbsent(new Key(observation.factKey(), observation.probe()),
                    ignored -> new ArrayList<>()).add(observation);
        return groups;
    }

    private static boolean consistent(Map<Key, List<ProviderObservation>> groups) {
        Map<ProbeSpec, List<List<Object>>> byProbe = new HashMap<>();
        for (Map.Entry<Key, List<ProviderObservation>> entry : groups.entrySet()) {
            List<List<Object>> normalized = new ArrayList<>();
            for (ProviderObservation observation : entry.getValue()) {
                if (observation instanceof ProviderObservation.Candidate c)
                    normalized.add(List.of(c.getClass(), c.value(), c.location(), c.supports()));
                else if (observation instanceof ProviderObservation.Miss m)
                    normalized.add(List.of(m.getClass(), m.reason()));
                else if (observation instanceof ProviderObservation.Unavailable u)
                    normalized.add(List.of(u.getClass(), u.reason()));
                else if (observation instanceof ProviderObservation.Failed f)
                    normalized.add(List.of(f.getClass(), f.reason()));
            }
            List<List<Object>> previous = byProbe.putIfAbsent(entry.getKey().probe(), normalized);
            if (previous != null && !previous.equals(normalized)) return false;
        }
        return true;
    }


}
