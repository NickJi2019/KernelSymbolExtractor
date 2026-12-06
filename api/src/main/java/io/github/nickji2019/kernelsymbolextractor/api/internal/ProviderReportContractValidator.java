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
        return valid(request, provider, () -> {});
    }

    static boolean valid(ExtractionRequestSet request, ProviderReport provider, Runnable checkpoint) {
        if (request == null || provider == null ||
                RequestContractValidator.validate(request, RequestContractValidator.REPORT_LIMITS, checkpoint) != null)
            return false;
        List<Key> expected = new ArrayList<>();
        for (FactRequirement fact : request.facts()) {
            checkpoint.run();
            for (ProbeSpec probe : fact.probes())
                if (ProviderProbeCatalog.accepts(provider.kind(), probe))
                    expected.add(new Key(fact.key(), probe));
        }
        if (expected.isEmpty() || !validBudgets(provider, checkpoint)) return false;
        return switch (provider.kind()) {
            case BTF, SYMBOL -> validBtfOrSymbol(provider, expected, checkpoint);
            case ARM64_DISASSEMBLY -> false;
            case STATIC_DATA -> validStaticData(provider, expected, checkpoint);
        };
    }

    private static boolean validBudgets(ProviderReport provider, Runnable checkpoint) {
        long observations = 0, supports = 0;
        for (SourceReport source : provider.sources()) {
            checkpoint.run();
            try { observations = Math.addExact(observations, source.observations().size()); }
            catch (ArithmeticException overflow) { return false; }
            for (ProviderObservation observation : source.observations()) {
                checkpoint.run();
                if (!(observation instanceof ProviderObservation.Candidate candidate)) continue;
                record Frame(SupportObservation item, boolean exit) {}
                java.util.ArrayDeque<Frame> pending = new java.util.ArrayDeque<>();
                java.util.IdentityHashMap<SupportObservation, Byte> states = new java.util.IdentityHashMap<>();
                for (SupportObservation support : candidate.supports()) pending.push(new Frame(support, false));
                while (!pending.isEmpty()) {
                    checkpoint.run();
                    Frame frame = pending.pop();
                    byte state = states.getOrDefault(frame.item(), (byte) 0);
                    if (frame.exit()) { states.put(frame.item(), (byte) 2); continue; }
                    if (state == 1) return false;
                    if (state == 2) continue;
                    states.put(frame.item(), (byte) 1);
                    try { supports = Math.addExact(supports, 1); }
                    catch (ArithmeticException overflow) { return false; }
                    pending.push(new Frame(frame.item(), true));
                    List<SupportObservation> children = supportChildren(frame.item(), checkpoint);
                    for (int index = children.size() - 1; index >= 0; index--)
                        pending.push(new Frame(children.get(index), false));
                }
            }
        }
        return true;
    }

    private static boolean validBtfOrSymbol(ProviderReport provider, List<Key> expected, Runnable checkpoint) {
        if (provider.sources().isEmpty()) return false;
        boolean btf = provider.kind() == ProviderKind.BTF;
        Set<SourceState> allowed = btf ? BTF_STATES : SYMBOL_STATES;
        Set<SourceState> hard = btf ? BTF_HARD : SYMBOL_HARD;
        Set<Key> expectedSet = new HashSet<>(expected);
        boolean anyReady = false, anyFailed = false;
        boolean anyHard = false;
        for (SourceReport source : provider.sources()) {
            checkpoint.run();
            if (hard.contains(source.state())) anyHard = true;
        }
        for (SourceReport source : provider.sources()) {
            checkpoint.run();
            SourceState state = source.state();
            if (!allowed.contains(state)) return false;
            if (state == SourceState.READY) anyReady = true;
            Map<Key, List<ProviderObservation>> groups = group(source, checkpoint);
            if (!sameKeys(groups.keySet(), expectedSet, checkpoint) || !consistent(groups, checkpoint)) return false;
            for (List<ProviderObservation> family : groups.values()) {
                checkpoint.run();
                ProviderObservation first = family.get(0);
                boolean valid;
                if (hard.contains(state)) valid = family.size() == 1 && first instanceof ProviderObservation.Failed;
                else if (anyHard || state != SourceState.READY)
                    valid = family.size() == 1 && first instanceof ProviderObservation.Unavailable;
                else if (first instanceof ProviderObservation.Candidate) {
                    valid = true;
                    for (ProviderObservation observation : family) {
                        checkpoint.run();
                        if (!(observation instanceof ProviderObservation.Candidate)) { valid = false; break; }
                    }
                }
                else if (first instanceof ProviderObservation.Miss)
                    valid = family.size() == 1;
                else if (first instanceof ProviderObservation.Unavailable)
                    valid = !btf && family.size() == 1;
                else valid = first instanceof ProviderObservation.Failed && family.size() == 1;
                if (!valid || hasCandidateDependencyLink(family, checkpoint)) return false;
                if (first instanceof ProviderObservation.Failed) anyFailed = true;
            }
        }
        ProviderTerminalState terminal = anyHard || anyFailed ? ProviderTerminalState.FAILED
                : !anyReady ? ProviderTerminalState.NOT_APPLICABLE : ProviderTerminalState.COMPLETED;
        return provider.terminal() == terminal;
    }

    private static boolean validStaticData(ProviderReport provider, List<Key> expected, Runnable checkpoint) {
        if (provider.sources().size() != 1) return false;
        SourceReport source = provider.sources().get(0);
        SourceState state = source.state();
        if ((source.sourceKind() != SourceKind.ANDROID_BOOT
                && source.sourceKind() != SourceKind.ARM64_IMAGE) || !IMAGE_STATES.contains(state)) return false;
        if (state == SourceState.NOT_OPENED && (source.detectedFormat() != DetectedFormat.UNKNOWN
                || source.sourceByteCount() != null || !source.conversionSteps().isEmpty())) return false;
        boolean failed = false;
        for (ProviderObservation observation : source.observations()) {
            checkpoint.run();
            if (observation instanceof ProviderObservation.Failed) {
                failed = true;
                break;
            }
        }
        ProviderTerminalState terminal = IMAGE_HARD.contains(state) || state == SourceState.READY && failed
                ? ProviderTerminalState.FAILED
                : state == SourceState.READY ? ProviderTerminalState.COMPLETED
                : ProviderTerminalState.NOT_APPLICABLE;
        if (provider.terminal() != terminal || source.observations().size() != expected.size()) return false;
        Map<Key, List<ProviderObservation>> grouped = group(source, checkpoint);
        if (!sameKeys(grouped.keySet(), new HashSet<>(expected), checkpoint)
                || !consistent(grouped, checkpoint)) return false;
        long finalSize = source.conversionSteps().isEmpty()
                ? source.sourceByteCount() == null ? 0 : source.sourceByteCount().toBits()
                : source.conversionSteps().get(source.conversionSteps().size() - 1).outputByteCount().toBits();
        UInt64 mapping = null, effective = null;
        for (List<ProviderObservation> observations : grouped.values()) {
            checkpoint.run();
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
                        || !validObjectSupports(candidate, probe, value, checkpoint)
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
            ProbeSpec.InitializedObject probe, FactValue.InitializedObjectValue value, Runnable checkpoint) {
        if (candidate.supports().isEmpty()) return false;
        DependencyLink layout = null, symbol = null;
        int layoutIndex = 0, symbolIndex = 0;
        for (SupportObservation support : candidate.supports()) {
            checkpoint.run();
            DependencyLink link = support.dependencyLink().orElse(null);
            if (link == null || link.candidate().evidence().isEmpty()) return false;
            if (link.query() instanceof FactQuery.StructLayout query) {
                if (symbol != null || !query.typeName().equals(probe.typeName())
                        || !(link.candidate().value() instanceof FactValue.StructLayoutValue found)
                        || !found.layout().byteSize().equals(value.value().byteSize())) return false;
                if (layout != null && !layout.equals(link)) return false;
                layout = link;
                if (layoutIndex >= link.candidate().evidence().size()
                        || !supportMatches(support, link.candidate().evidence().get(layoutIndex++), checkpoint))
                    return false;
            } else if (link.query() instanceof FactQuery.SymbolLookup query) {
                if (layout == null || !query.symbolName().equals(probe.symbolName())
                        || query.addressSpace() != AddressSpace.TEXT_RELATIVE
                        || !(link.candidate().value() instanceof FactValue.AddressValue found)
                        || !found.value().equals(value.textRelativeOffset())) return false;
                if (symbol != null && !symbol.equals(link)) return false;
                symbol = link;
                if (symbolIndex >= link.candidate().evidence().size()
                        || !supportMatches(support, link.candidate().evidence().get(symbolIndex++), checkpoint))
                    return false;
            } else return false;
            if (!support.value().equals(link.candidate().value())) return false;
        }
        return layout != null && symbol != null
                && layoutIndex == layout.candidate().evidence().size()
                && symbolIndex == symbol.candidate().evidence().size();
    }

    private static boolean supportMatches(SupportObservation support, CandidateEvidence evidence,
            Runnable checkpoint) {
        return support.query().factKind() == evidence.factKind()
                && support.method().equals(evidence.method())
                && support.location().equals(evidence.location())
                && support.supports().equals(evidence.supports());
    }

    private static boolean hasCandidateDependencyLink(List<ProviderObservation> observations,
            Runnable checkpoint) {
        for (ProviderObservation observation : observations) {
            checkpoint.run();
            if (observation instanceof ProviderObservation.Candidate candidate
                    && hasDependencyLink(candidate.supports(), checkpoint)) return true;
        }
        return false;
    }

    private static boolean hasDependencyLink(List<SupportObservation> supports, Runnable checkpoint) {
        java.util.Set<SupportObservation> seen = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<SupportObservation> pending = new java.util.ArrayDeque<>(supports);
        while (!pending.isEmpty()) {
            checkpoint.run();
            SupportObservation support = pending.pop();
            if (!seen.add(support)) continue;
            if (support.dependencyLink().isPresent()) return true;
            for (SupportObservation child : support.supports()) pending.push(child);
        }
        return false;
    }

    private static List<SupportObservation> supportChildren(SupportObservation support, Runnable checkpoint) {
        ArrayList<SupportObservation> children = new ArrayList<>(support.supports());
        if (support.dependencyLink().isPresent()) {
            for (CandidateEvidence evidence : support.dependencyLink().get().candidate().evidence()) {
                checkpoint.run();
                children.addAll(evidence.supports());
            }
        }
        return children;
    }

    private static Map<Key, List<ProviderObservation>> group(SourceReport source, Runnable checkpoint) {
        Map<Key, List<ProviderObservation>> groups = new LinkedHashMap<>();
        for (ProviderObservation observation : source.observations()) {
            checkpoint.run();
            groups.computeIfAbsent(new Key(observation.factKey(), observation.probe()),
                    ignored -> new ArrayList<>()).add(observation);
        }
        return groups;
    }

    private static boolean consistent(Map<Key, List<ProviderObservation>> groups, Runnable checkpoint) {
        Map<ProbeSpec, List<List<Object>>> byProbe = new HashMap<>();
        for (Map.Entry<Key, List<ProviderObservation>> entry : groups.entrySet()) {
            checkpoint.run();
            List<List<Object>> normalized = new ArrayList<>();
            for (ProviderObservation observation : entry.getValue()) {
                checkpoint.run();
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
            if (previous != null && !normalizedEquals(previous, normalized, checkpoint)) return false;
        }
        return true;
    }

    private static boolean normalizedEquals(List<List<Object>> left, List<List<Object>> right,
            Runnable checkpoint) {
        if (left.size() != right.size()) return false;
        for (int row = 0; row < left.size(); row++) {
            checkpoint.run();
            List<Object> a = left.get(row), b = right.get(row);
            if (a.size() != b.size()) return false;
            for (int column = 0; column < a.size(); column++) {
                checkpoint.run();
                Object x = a.get(column), y = b.get(column);
                if (x instanceof List<?> && y instanceof List<?>) {
                    if (!x.equals(y)) return false;
                } else if (!java.util.Objects.equals(x, y)) return false;
            }
        }
        return true;
    }

    private static boolean sameKeys(Set<Key> left, Set<Key> right, Runnable checkpoint) {
        if (left.size() != right.size()) return false;
        for (Key key : left) {
            checkpoint.run();
            if (!right.contains(key)) return false;
        }
        return true;
    }


}
