/*
 * Validates provider reports against request, observation, evidence, state, and resource-boundary
 * contracts.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.probe.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;

import java.util.*;

/** Structural contract shared by public report constructors and the engine. */
public final class ProviderReportContractValidator {
    private static final Set<SourceState> BTF_HARD =
            EnumSet.of(SourceState.BTF_AMBIGUOUS, SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> SYMBOL_HARD =
            EnumSet.of(
                    SourceState.SOURCE_CORRUPT,
                    SourceState.SYMBOL_AMBIGUOUS,
                    SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> BTF_STATES =
            EnumSet.of(
                    SourceState.READY,
                    SourceState.PARTIAL,
                    SourceState.BTF_ABSENT,
                    SourceState.FORMAT_UNSUPPORTED,
                    SourceState.SOURCE_CORRUPT,
                    SourceState.BTF_CORRUPT,
                    SourceState.BTF_AMBIGUOUS,
                    SourceState.TARGET_MISMATCH,
                    SourceState.EMPTY,
                    SourceState.READ_FAILED,
                    SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> SYMBOL_STATES =
            EnumSet.of(
                    SourceState.READY,
                    SourceState.SYMBOL_ABSENT,
                    SourceState.FORMAT_UNSUPPORTED,
                    SourceState.SOURCE_CORRUPT,
                    SourceState.SYMBOL_AMBIGUOUS,
                    SourceState.REDACTED,
                    SourceState.DENIED,
                    SourceState.EMPTY,
                    SourceState.READ_FAILED,
                    SourceState.LIMIT_EXCEEDED);
    private static final Set<SourceState> IMAGE_STATES =
            EnumSet.of(
                    SourceState.READY,
                    SourceState.FORMAT_UNSUPPORTED,
                    SourceState.EMPTY,
                    SourceState.READ_FAILED,
                    SourceState.DENIED,
                    SourceState.SOURCE_CORRUPT,
                    SourceState.TARGET_MISMATCH,
                    SourceState.LIMIT_EXCEEDED,
                    SourceState.NOT_OPENED);
    private static final Set<SourceState> IMAGE_HARD =
            EnumSet.of(
                    SourceState.SOURCE_CORRUPT,
                    SourceState.TARGET_MISMATCH,
                    SourceState.LIMIT_EXCEEDED);

    /** Prevents construction of this stateless contract utility. */
    private ProviderReportContractValidator() {}

    /** Checks whether a provider report satisfies the request and its report contract. */
    public static boolean valid(ExtractionRequestSet request, ProviderReport provider) {
        return valid(request, provider, () -> {});
    }

    /**
     * Checks the provider report while invoking the supplied checkpoint during bounded validation
     * work.
     */
    static boolean valid(
            ExtractionRequestSet request, ProviderReport provider, Runnable checkpoint) {
        if (request == null
                || provider == null
                || RequestContractValidator.validate(
                                request, RequestContractValidator.REPORT_LIMITS, checkpoint)
                        != null) return false;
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
            case STATIC_DATA -> validStaticData(provider, expected, checkpoint);
            case DEVICE_TREE -> false;
            case PHYSICAL_LAYOUT, ARM64_DISASSEMBLY -> false;
        };
    }

    /**
     * Checks observation and nested support counts and rejects cyclic support graphs or arithmetic
     * overflow.
     */
    private static boolean validBudgets(ProviderReport provider, Runnable checkpoint) {
        long observations = 0, supports = 0;
        for (SourceReport source : provider.sources()) {
            checkpoint.run();
            try {
                observations = Math.addExact(observations, source.observations().size());
            } catch (ArithmeticException overflow) {
                return false;
            }
            for (ProviderObservation observation : source.observations()) {
                checkpoint.run();
                if (!(observation instanceof ProviderObservation.Candidate candidate)) continue;
                /** Tracks a support node and whether its traversal frame is exiting. */
                record Frame(SupportObservation item, boolean exit) {}
                // Identity states distinguish an active DFS path from an already completed node,
                // so shared support subtrees remain valid while back edges are rejected.
                java.util.ArrayDeque<Frame> pending = new java.util.ArrayDeque<>();
                java.util.IdentityHashMap<SupportObservation, Byte> states =
                        new java.util.IdentityHashMap<>();
                for (SupportObservation support : candidate.supports())
                    pending.push(new Frame(support, false));
                while (!pending.isEmpty()) {
                    checkpoint.run();
                    Frame frame = pending.pop();
                    byte state = states.getOrDefault(frame.item(), (byte) 0);
                    if (frame.exit()) {
                        states.put(frame.item(), (byte) 2);
                        continue;
                    }
                    if (state == 1) return false;
                    if (state == 2) continue;
                    states.put(frame.item(), (byte) 1);
                    try {
                        supports = Math.addExact(supports, 1);
                    } catch (ArithmeticException overflow) {
                        return false;
                    }
                    // Push the exit frame before children so each node stays active until its
                    // descendants have been checked.
                    pending.push(new Frame(frame.item(), true));
                    List<SupportObservation> children = supportChildren(frame.item(), checkpoint);
                    for (int index = children.size() - 1; index >= 0; index--)
                        pending.push(new Frame(children.get(index), false));
                }
            }
        }
        return true;
    }

    /**
     * Validates BTF or symbol source states and observations against the provider's expected
     * probes.
     */
    private static boolean validBtfOrSymbol(
            ProviderReport provider, List<Key> expected, Runnable checkpoint) {
        if (provider.sources().isEmpty()) return false;
        boolean btf = provider.kind() == ProviderKind.BTF;
        Set<SourceState> allowed = btf ? BTF_STATES : SYMBOL_STATES;
        Set<SourceState> hard = btf ? BTF_HARD : SYMBOL_HARD;
        Set<Key> expectedSet = new HashSet<>(expected);
        boolean anyReady = false,
                anyPartial = false,
                anyScannedBtfDamage = false,
                anyFailed = false;
        boolean anyHard = false;
        for (SourceReport source : provider.sources()) {
            checkpoint.run();
            if (hard.contains(source.state())) anyHard = true;
        }
        for (SourceReport source : provider.sources()) {
            checkpoint.run();
            SourceState state = source.state();
            if (!allowed.contains(state)) return false;
            if (btf && !validBtfDamage(source)) return false;
            if (state == SourceState.READY) anyReady = true;
            if (btf && state == SourceState.PARTIAL) anyPartial = true;
            if (btf && (state == SourceState.BTF_CORRUPT || state == SourceState.TARGET_MISMATCH))
                anyScannedBtfDamage = true;
            Map<Key, List<ProviderObservation>> groups = group(source, checkpoint);
            if (!sameKeys(groups.keySet(), expectedSet, checkpoint)
                    || !btf && !consistent(groups, checkpoint)) return false;
            for (List<ProviderObservation> family : groups.values()) {
                checkpoint.run();
                ProviderObservation first = family.get(0);
                boolean valid;
                if (hard.contains(state))
                    valid = family.size() == 1 && first instanceof ProviderObservation.Failed;
                else if (anyHard
                        || state != SourceState.READY && !(btf && state == SourceState.PARTIAL))
                    valid = family.size() == 1 && first instanceof ProviderObservation.Unavailable;
                else if (btf
                        && state == SourceState.PARTIAL
                        && first instanceof ProviderObservation.RecoveryCandidate) {
                    valid =
                            family.stream()
                                    .allMatch(
                                            observation ->
                                                    observation
                                                                    instanceof
                                                                    ProviderObservation
                                                                                    .RecoveryCandidate
                                                                            recovery
                                                            && validRecoveryCandidate(
                                                                    source, recovery));
                } else if (btf && state == SourceState.PARTIAL)
                    valid =
                            family.size() == 1
                                    && (first instanceof ProviderObservation.Unavailable
                                            || first instanceof ProviderObservation.Miss
                                            || first instanceof ProviderObservation.Failed);
                else if (first instanceof ProviderObservation.Candidate) {
                    valid = true;
                    for (ProviderObservation observation : family) {
                        checkpoint.run();
                        if (!(observation instanceof ProviderObservation.Candidate)) {
                            valid = false;
                            break;
                        }
                    }
                } else if (first instanceof ProviderObservation.Miss) valid = family.size() == 1;
                else if (first instanceof ProviderObservation.Unavailable)
                    valid = !btf && family.size() == 1;
                else valid = first instanceof ProviderObservation.Failed && family.size() == 1;
                if (!valid || hasCandidateDependencyLink(family, checkpoint)) return false;
                if (first instanceof ProviderObservation.Failed) anyFailed = true;
            }
        }
        ProviderTerminalState terminal =
                anyHard || anyFailed && !btf
                        ? ProviderTerminalState.FAILED
                        : !anyReady && !anyPartial && !anyScannedBtfDamage
                                ? ProviderTerminalState.NOT_APPLICABLE
                                : ProviderTerminalState.COMPLETED;
        return provider.terminal() == terminal;
    }

    /**
     * Checks that BTF damage ranges are tied to valid byte locations in the final converted source
     * view.
     */
    private static boolean validBtfDamage(SourceReport source) {
        if (source.state() == SourceState.PARTIAL && source.damageObservations().isEmpty())
            return false;
        UInt64 viewSize =
                source.conversionSteps().isEmpty()
                        ? source.sourceByteCount()
                        : source.conversionSteps()
                                .get(source.conversionSteps().size() - 1)
                                .outputByteCount();
        if (viewSize == null) return source.damageObservations().isEmpty();
        for (DamageObservation damage : source.damageObservations())
            for (DamageRange range : concat(damage.checkedRanges(), damage.unknownRanges())) {
                if (!(range.sourceLocation() instanceof EvidenceLocation.ArtifactByteRange location)
                        || !rangeWithin(location, viewSize)
                        || !range.logicalRange().start().equals(location.offset())
                        || !range.logicalRange()
                                .endExclusive()
                                .equals(addExact(location.offset(), location.length())))
                    return false;
            }
        return true;
    }

    /**
     * Checks that a recovery candidate is supported by partial BTF damage and has a compatible
     * probe, value, and location.
     */
    private static boolean validRecoveryCandidate(
            SourceReport source, ProviderObservation.RecoveryCandidate recovery) {
        if (source.state() != SourceState.PARTIAL
                || !ProviderProbeCatalog.accepts(ProviderKind.BTF, recovery.probe())
                || !source.damageObservations().contains(recovery.damage())) return false;
        UInt64 viewSize =
                source.conversionSteps().isEmpty()
                        ? source.sourceByteCount()
                        : source.conversionSteps()
                                .get(source.conversionSteps().size() - 1)
                                .outputByteCount();
        if (viewSize == null
                || !(recovery.location() instanceof EvidenceLocation.ArtifactByteRange location)
                || !rangeWithin(location, viewSize)) return false;
        if (recovery.damage().checkedRanges().isEmpty()
                && recovery.damage().unknownRanges().isEmpty()) return false;
        if (recovery.probe() instanceof ProbeSpec.MemberOffset
                || recovery.probe() instanceof ProbeSpec.BtfMemberOffset)
            return recovery.value() instanceof FactValue.OffsetValue value
                    && value.offsetBase() == OffsetBase.STRUCT_MEMBER;
        if (recovery.probe() instanceof ProbeSpec.BtfTypeSize)
            return recovery.value() instanceof FactValue.OffsetValue value
                    && value.offsetBase() == OffsetBase.TYPE_SIZE;
        if (recovery.probe() instanceof ProbeSpec.BtfEnumValue)
            return recovery.value() instanceof FactValue.SignedValue;
        if (recovery.probe() instanceof ProbeSpec.BtfStructLayout layoutProbe)
            return recovery.value() instanceof FactValue.StructLayoutValue value
                    && value.layout().name().equals(layoutProbe.typeName());
        return false;
    }

    /** Combines checked and unknown damage ranges for validation. */
    private static List<DamageRange> concat(List<DamageRange> left, List<DamageRange> right) {
        ArrayList<DamageRange> result = new ArrayList<>(left.size() + right.size());
        result.addAll(left);
        result.addAll(right);
        return result;
    }

    /**
     * Checks whether an artifact byte range lies within the reported source size without unsigned
     * overflow.
     */
    private static boolean rangeWithin(EvidenceLocation.ArtifactByteRange range, UInt64 size) {
        java.math.BigInteger offset = new java.math.BigInteger(range.offset().toUnsignedString());
        java.math.BigInteger length = new java.math.BigInteger(range.length().toUnsignedString());
        java.math.BigInteger bound = new java.math.BigInteger(size.toUnsignedString());
        return offset.compareTo(bound) <= 0
                && offset.add(length).compareTo(bound) <= 0
                && length.signum() > 0;
    }

    /** Adds unsigned offsets and lengths, returning null when the range cannot be represented. */
    private static UInt64 addExact(UInt64 offset, UInt64 length) {
        java.math.BigInteger sum =
                new java.math.BigInteger(offset.toUnsignedString())
                        .add(new java.math.BigInteger(length.toUnsignedString()));
        return sum.bitLength() > 64 ? null : UInt64.fromBits(sum.longValue());
    }

    /**
     * Validates static-data source state, initialized-object observations, evidence and
     * image-coordinate bounds.
     */
    private static boolean validStaticData(
            ProviderReport provider, List<Key> expected, Runnable checkpoint) {
        if (provider.sources().size() != 1) return false;
        SourceReport source = provider.sources().get(0);
        SourceState state = source.state();
        if ((source.sourceKind() != SourceKind.ANDROID_BOOT
                        && source.sourceKind() != SourceKind.ARM64_IMAGE)
                || !IMAGE_STATES.contains(state)) return false;
        if (state == SourceState.NOT_OPENED
                && (source.detectedFormat() != DetectedFormat.UNKNOWN
                        || source.sourceByteCount() != null
                        || !source.conversionSteps().isEmpty())) return false;
        boolean failed = false;
        for (ProviderObservation observation : source.observations()) {
            checkpoint.run();
            if (observation instanceof ProviderObservation.Failed) {
                failed = true;
                break;
            }
        }
        ProviderTerminalState terminal =
                IMAGE_HARD.contains(state) || state == SourceState.READY && failed
                        ? ProviderTerminalState.FAILED
                        : state == SourceState.READY
                                ? ProviderTerminalState.COMPLETED
                                : ProviderTerminalState.NOT_APPLICABLE;
        if (provider.terminal() != terminal || source.observations().size() != expected.size())
            return false;
        Map<Key, List<ProviderObservation>> grouped = group(source, checkpoint);
        if (!sameKeys(grouped.keySet(), new HashSet<>(expected), checkpoint)
                || !consistent(grouped, checkpoint)) return false;
        long finalSize =
                source.conversionSteps().isEmpty()
                        ? source.sourceByteCount() == null ? 0 : source.sourceByteCount().toBits()
                        : source.conversionSteps()
                                .get(source.conversionSteps().size() - 1)
                                .outputByteCount()
                                .toBits();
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
                        || effective != null && !effective.equals(loc.effectiveImageByteCount()))
                    return false;
                mapping = loc.textImageOffset();
                effective = loc.effectiveImageByteCount();
                long base = mapping.toBits(), at = base + loc.symbolTextOffset().toBits();
                long end = at + loc.objectByteSize().toBits(), limit = effective.toBits();
                if (Long.compareUnsigned(at, base) < 0
                        || Long.compareUnsigned(end, at) < 0
                        || Long.compareUnsigned(limit, 0) <= 0
                        || Long.compareUnsigned(limit, finalSize) > 0
                        || Long.compareUnsigned(end, limit) > 0
                        || loc.imageByteOffset().toBits() != at) return false;
            }
        }
        return true;
    }

    /**
     * Checks that initialized-object evidence contains matching layout and text-relative symbol
     * dependencies.
     */
    private static boolean validObjectSupports(
            ProviderObservation.Candidate candidate,
            ProbeSpec.InitializedObject probe,
            FactValue.InitializedObjectValue value,
            Runnable checkpoint) {
        if (candidate.supports().isEmpty()) return false;
        DependencyLink layout = null, symbol = null;
        int layoutIndex = 0, symbolIndex = 0;
        for (SupportObservation support : candidate.supports()) {
            checkpoint.run();
            DependencyLink link = support.dependencyLink().orElse(null);
            if (link == null || link.candidate().evidence().isEmpty()) return false;
            if (link.query() instanceof FactQuery.StructLayout query) {
                if (symbol != null
                        || !query.typeName().equals(probe.typeName())
                        || !(link.candidate().value() instanceof FactValue.StructLayoutValue found)
                        || !found.layout().byteSize().equals(value.value().byteSize()))
                    return false;
                if (layout != null && !layout.equals(link)) return false;
                layout = link;
                if (layoutIndex >= link.candidate().evidence().size()
                        || !supportMatches(
                                support,
                                link.candidate().evidence().get(layoutIndex++),
                                checkpoint)) return false;
            } else if (link.query() instanceof FactQuery.SymbolLookup query) {
                if (layout == null
                        || !query.symbolName().equals(probe.symbolName())
                        || query.addressSpace() != AddressSpace.TEXT_RELATIVE
                        || !(link.candidate().value() instanceof FactValue.AddressValue found)
                        || !found.value().equals(value.textRelativeOffset())) return false;
                if (symbol != null && !symbol.equals(link)) return false;
                symbol = link;
                if (symbolIndex >= link.candidate().evidence().size()
                        || !supportMatches(
                                support,
                                link.candidate().evidence().get(symbolIndex++),
                                checkpoint)) return false;
            } else return false;
            if (!support.value().equals(link.candidate().value())) return false;
        }
        return layout != null
                && symbol != null
                && layoutIndex == layout.candidate().evidence().size()
                && symbolIndex == symbol.candidate().evidence().size();
    }

    /**
     * Checks that a support observation agrees with its referenced fact evidence in method,
     * location and nested support.
     */
    private static boolean supportMatches(
            SupportObservation support, FactEvidence evidence, Runnable checkpoint) {
        return (!(evidence instanceof CandidateEvidence ordinary)
                        || support.query().factKind() == ordinary.factKind())
                && !(evidence instanceof RecoveryEvidence)
                && support.method().equals(evidence.method())
                && support.location().equals(evidence.location())
                && support.supports().equals(evidence.supports());
    }

    /** Detects forbidden dependency links among provider candidate observations. */
    private static boolean hasCandidateDependencyLink(
            List<ProviderObservation> observations, Runnable checkpoint) {
        for (ProviderObservation observation : observations) {
            checkpoint.run();
            if (observation instanceof ProviderObservation.Candidate candidate
                    && hasDependencyLink(candidate.supports(), checkpoint)) return true;
        }
        return false;
    }

    /** Detects whether any support tree contains a dependency link. */
    private static boolean hasDependencyLink(
            List<SupportObservation> supports, Runnable checkpoint) {
        java.util.Set<SupportObservation> seen =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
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

    /**
     * Collects direct support children and evidence supports reachable through a dependency link.
     */
    private static List<SupportObservation> supportChildren(
            SupportObservation support, Runnable checkpoint) {
        ArrayList<SupportObservation> children = new ArrayList<>(support.supports());
        if (support.dependencyLink().isPresent()) {
            for (FactEvidence evidence : support.dependencyLink().get().candidate().evidence()) {
                checkpoint.run();
                children.addAll(evidence.supports());
            }
        }
        return children;
    }

    /** Groups a source's observations by fact key and probe. */
    private static Map<Key, List<ProviderObservation>> group(
            SourceReport source, Runnable checkpoint) {
        Map<Key, List<ProviderObservation>> groups = new LinkedHashMap<>();
        for (ProviderObservation observation : source.observations()) {
            checkpoint.run();
            groups.computeIfAbsent(
                            new Key(observation.factKey(), observation.probe()),
                            ignored -> new ArrayList<>())
                    .add(observation);
        }
        return groups;
    }

    /** Checks that groups for the same probe have consistent normalized observation results. */
    private static boolean consistent(
            Map<Key, List<ProviderObservation>> groups, Runnable checkpoint) {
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
                else if (observation instanceof ProviderObservation.RecoveryCandidate recovery)
                    normalized.add(
                            List.of(
                                    recovery.getClass(),
                                    recovery.value(),
                                    recovery.location(),
                                    recovery.status(),
                                    recovery.damage()));
            }
            List<List<Object>> previous = byProbe.putIfAbsent(entry.getKey().probe(), normalized);
            if (previous != null && !normalizedEquals(previous, normalized, checkpoint))
                return false;
        }
        return true;
    }

    /** Compares normalized observation rows, checking cancellation at each nested comparison. */
    private static boolean normalizedEquals(
            List<List<Object>> left, List<List<Object>> right, Runnable checkpoint) {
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

    /** Checks set equality while checking cancellation between keys. */
    private static boolean sameKeys(Set<Key> left, Set<Key> right, Runnable checkpoint) {
        if (left.size() != right.size()) return false;
        for (Key key : left) {
            checkpoint.run();
            if (!right.contains(key)) return false;
        }
        return true;
    }

    /** Identifies an observation family by fact key and probe. */
    private record Key(String fact, ProbeSpec probe) {}
}
