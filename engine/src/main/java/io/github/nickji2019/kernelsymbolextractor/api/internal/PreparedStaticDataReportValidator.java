/*
 * Validates prepared static-data reports against their request and dependency report.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.Endianness;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderObservation;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.probe.SourceReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;

import java.math.BigInteger;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** A3c validation for typed Image handles and their declared dependency graph. */
@InternalEngineApi
public final class PreparedStaticDataReportValidator {
    /** Prevents construction of the static prepared-report validator. */
    private PreparedStaticDataReportValidator() {}

    /**
     * Checks that reported initialized-object dependencies and evidence are valid for the request.
     */
    @InternalEngineApi
    public static boolean validDependencies(AnalysisRequest request, FactReport dependencies) {
        if (request == null
                || dependencies == null
                || dependencies.attempts().stream()
                        .anyMatch(a -> a.kind() == ProviderKind.STATIC_DATA)) return false;
        for (FactQuery<?> query : request.queries()) {
            if (!(query instanceof FactQuery.InitializedObject object)
                    || !object.scope().equals(FactScope.kernelImage())) return false;
            if (!dependencies.request().queries().contains(object)) return false;
            FactQuery.StructLayout layout =
                    FactQuery.structLayout(
                            object.scope(), object.typeName(), object.verification());
            FactQuery.SymbolLookup symbol =
                    FactQuery.symbol(
                            object.scope(),
                            object.symbolName(),
                            AddressSpace.TEXT_RELATIVE,
                            object.verification());
            if (!dependencies.request().queries().contains(layout)
                    || !dependencies.request().queries().contains(symbol)) return false;
            FactResult<?> layoutResult = dependencies.result(layout);
            FactResult<?> symbolResult = dependencies.result(symbol);
            if (layoutResult == null || symbolResult == null) return false;
        }
        return !request.queries().isEmpty();
    }

    /**
     * Validates the prepared-only provider ledger using the converted query index as its handle.
     */
    @InternalEngineApi
    public static boolean validPreparedProvider(
            AnalysisRequest request,
            ProviderReport provider,
            FactReport dependencies,
            Arm64Image image,
            Long expectedRootSize,
            UInt64 textImageOffset) {
        if (request == null
                || provider == null
                || provider.kind() != ProviderKind.STATIC_DATA
                || dependencies == null
                || image == null
                || request.queries().isEmpty()
                || textImageOffset == null
                || provider.sources().size() != 1) return false;
        List<FactQuery<?>> queries = request.queries();
        Set<String> expected = new HashSet<>();
        for (int index = 0; index < queries.size(); index++) {
            FactQuery<?> query = queries.get(index);
            if (!(query instanceof FactQuery.InitializedObject object)
                    || !object.scope().equals(FactScope.kernelImage())) return false;
            expected.add(AnalysisRequestAdapter.legacyHandle(index));
        }
        SourceReport source = provider.sources().get(0);
        if (source.sourceKind() != image.origin().sourceKind()
                || !Set.of(
                                SourceState.READY,
                                SourceState.FORMAT_UNSUPPORTED,
                                SourceState.EMPTY,
                                SourceState.READ_FAILED,
                                SourceState.DENIED,
                                SourceState.SOURCE_CORRUPT,
                                SourceState.TARGET_MISMATCH,
                                SourceState.LIMIT_EXCEEDED,
                                SourceState.NOT_OPENED)
                        .contains(source.state())
                || source.observations().size() != queries.size()
                || !source.reasonCode().equals(provider.reasonCode())
                || !source.reasonCode().value().equals(expectedReason(source.state())))
            return false;
        if (source.state() == SourceState.NOT_OPENED) {
            if (expectedRootSize != null
                    || source.detectedFormat() != DetectedFormat.UNKNOWN
                    || source.sourceByteCount() != null
                    || !source.conversionSteps().isEmpty()) return false;
        } else if (source.state() == SourceState.READY
                || source.state() == SourceState.FORMAT_UNSUPPORTED
                || source.state() == SourceState.EMPTY
                || source.state() == SourceState.SOURCE_CORRUPT
                || source.state() == SourceState.TARGET_MISMATCH
                || source.state() == SourceState.LIMIT_EXCEEDED) {
            if (expectedRootSize == null
                    || source.sourceByteCount() == null
                    || source.sourceByteCount().toBits() != expectedRootSize
                    || source.detectedFormat() != image.origin().format()
                    || !source.conversionSteps().equals(image.origin().steps())) return false;
        } else if (source.state() == SourceState.READ_FAILED
                || source.state() == SourceState.DENIED) {
            if (expectedRootSize == null
                    || source.sourceByteCount() == null
                    || source.sourceByteCount().toBits() != expectedRootSize
                    || source.detectedFormat() != image.origin().format()
                    || !source.conversionSteps().equals(image.origin().steps())) return false;
        }
        Set<String> seen = new HashSet<>();
        boolean anyFailed = false;
        for (ProviderObservation observation : source.observations()) {
            String handle = observation.factKey();
            if (!expected.contains(handle)
                    || !seen.add(handle)
                    || !(observation.probe() instanceof ProbeSpec.InitializedObject probe))
                return false;
            int index = Integer.parseInt(handle.substring("kse.internal.query.".length()));
            FactQuery.InitializedObject query = (FactQuery.InitializedObject) queries.get(index);
            if (!probe.symbolName().equals(query.symbolName())
                    || !probe.typeName().equals(query.typeName())) return false;
            if (source.state() == SourceState.READY) {
                if (observation instanceof ProviderObservation.Candidate candidate) {
                    if (!validCandidate(query, candidate, dependencies, image, textImageOffset))
                        return false;
                } else if (observation instanceof ProviderObservation.Unavailable unavailable) {
                    if (!validUnavailable(
                            query,
                            unavailable,
                            dependencies,
                            image,
                            textImageOffset,
                            source.state())) return false;
                } else if (observation instanceof ProviderObservation.Failed failed) {
                    if (!failed.reason().equals(source.reasonCode())) return false;
                    anyFailed = true;
                } else return false;
            } else if (source.state() == SourceState.NOT_OPENED
                    || source.state() == SourceState.READ_FAILED
                    || source.state() == SourceState.DENIED
                    || source.state() == SourceState.EMPTY
                    || source.state() == SourceState.FORMAT_UNSUPPORTED) {
                if (!(observation instanceof ProviderObservation.Unavailable unavailable)
                        || !validUnavailableReason(
                                query, unavailable, dependencies, source.state())) return false;
            } else if (!(observation instanceof ProviderObservation.Failed failed)
                    || !failed.reason().equals(source.reasonCode())) return false;
        }
        if (!seen.equals(expected)) return false;
        ProviderTerminalState terminal =
                source.state() == SourceState.READY
                        ? anyFailed ? ProviderTerminalState.FAILED : ProviderTerminalState.COMPLETED
                        : source.state() == SourceState.TARGET_MISMATCH
                                        || source.state() == SourceState.SOURCE_CORRUPT
                                        || source.state() == SourceState.LIMIT_EXCEEDED
                                ? ProviderTerminalState.FAILED
                                : ProviderTerminalState.NOT_APPLICABLE;
        return provider.terminal() == terminal;
    }

    /**
     * Checks candidate object contents against dependencies, image metadata, and expected text
     * offset.
     */
    private static boolean validCandidate(
            FactQuery.InitializedObject query,
            ProviderObservation.Candidate observation,
            FactReport dependencies,
            Arm64Image image,
            UInt64 expectedTextImageOffset) {
        if (!(observation.value() instanceof FactValue.InitializedObjectValue value)
                || !(observation.location() instanceof EvidenceLocation.InitializedObject location)
                || !value.symbolName().equals(query.symbolName())
                || !value.typeName().equals(query.typeName())
                || !location.symbolName().equals(query.symbolName())
                || !location.typeName().equals(query.typeName())
                || !location.symbolTextOffset().equals(value.textRelativeOffset())
                || !location.textImageOffset().equals(expectedTextImageOffset)
                || !location.objectByteSize().equals(value.value().byteSize())) return false;
        BigInteger mapping = unsigned(location.textImageOffset());
        BigInteger symbolOffset = unsigned(value.textRelativeOffset());
        BigInteger start = mapping.add(symbolOffset);
        BigInteger end = start.add(unsigned(location.objectByteSize()));
        BigInteger effective = unsigned(location.effectiveImageByteCount());
        BigInteger declared = unsigned(image.declaredImageSize());
        BigInteger imageSize = BigInteger.valueOf(image.size());
        BigInteger expectedEffective = declared.min(imageSize);
        if (start.bitLength() > 64
                || end.bitLength() > 64
                || !location.imageByteOffset().equals(UInt64.fromBits(start.longValue()))
                || effective.signum() <= 0
                || image.endianness() != Endianness.LITTLE
                || image.declaredImageSize().toBits() <= 0
                || effective.compareTo(expectedEffective) != 0
                || end.compareTo(effective) > 0) return false;
        FactQuery.StructLayout layout =
                FactQuery.structLayout(query.scope(), query.typeName(), query.verification());
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        query.scope(),
                        query.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        query.verification());
        FactResult<FactValue.StructLayoutValue> layouts = dependencies.result(layout);
        FactResult<FactValue.AddressValue> symbols = dependencies.result(symbol);
        if (layouts == null
                || symbols == null
                || !layouts.usable()
                || !symbols.usable()
                || !validDependencySupports(query, observation.supports(), dependencies))
            return false;
        ValueCandidate<FactValue.StructLayoutValue> layoutCandidate = layouts.candidates().get(0);
        ValueCandidate<FactValue.AddressValue> symbolCandidate = symbols.candidates().get(0);
        return layoutCandidate.value().layout().byteSize().equals(value.value().byteSize())
                && symbolCandidate.value().value().equals(value.textRelativeOffset());
    }

    /** Checks whether an observed support node matches the corresponding evidence item. */
    private static boolean supportMatches(SupportObservation support, FactEvidence evidence) {
        return evidence instanceof CandidateEvidence ordinary
                && support.query().factKind() == ordinary.factKind()
                && support.method().equals(evidence.method())
                && support.location().equals(evidence.location())
                && support.source().orElse(null) == evidence.source()
                && support.supports().equals(evidence.supports());
    }

    /** Checks that support roots fit the allowed traversal budget and graph constraints. */
    private static boolean validSupportBudget(List<SupportObservation> roots) {
        /** Stores one support node and its traversal-exit marker for iterative validation. */
        record Frame(SupportObservation item, boolean exit) {}
        IdentityHashMap<SupportObservation, Byte> states = new IdentityHashMap<>();
        java.util.ArrayDeque<Frame> pending = new java.util.ArrayDeque<>();
        long count = 0;
        for (SupportObservation root : roots) pending.push(new Frame(root, false));
        while (!pending.isEmpty()) {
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
                count = Math.addExact(count, 1);
            } catch (ArithmeticException overflow) {
                return false;
            }
            pending.push(new Frame(frame.item(), true));
            for (SupportObservation child : frame.item().supports())
                pending.push(new Frame(child, false));
        }
        return count >= roots.size();
    }

    /**
     * Checks whether an unavailable initialized-object observation is consistent with its
     * dependencies and image.
     */
    private static boolean validUnavailable(
            FactQuery.InitializedObject query,
            ProviderObservation.Unavailable observation,
            FactReport dependencies,
            Arm64Image image,
            UInt64 textImageOffset,
            SourceState sourceState) {
        if (!validUnavailableReason(query, observation, dependencies, sourceState)) return false;
        FactQuery.StructLayout layout =
                FactQuery.structLayout(query.scope(), query.typeName(), query.verification());
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        query.scope(),
                        query.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        query.verification());
        FactResult<?> layoutResult = dependencies.result(layout);
        FactResult<?> symbolResult = dependencies.result(symbol);
        if (!layoutResult.usable() || !symbolResult.usable()) return true;
        if (sourceState != SourceState.READY) return true;
        if (!observation.reason().value().equals("static.object_out_of_range")) return false;
        FactValue.StructLayoutValue layoutValue =
                (FactValue.StructLayoutValue) layoutResult.candidates().get(0).value();
        FactValue.AddressValue symbolValue =
                (FactValue.AddressValue) symbolResult.candidates().get(0).value();
        BigInteger start = unsigned(textImageOffset).add(unsigned(symbolValue.value()));
        BigInteger end = start.add(unsigned(layoutValue.layout().byteSize()));
        BigInteger effective =
                unsigned(image.declaredImageSize()).min(BigInteger.valueOf(image.size()));
        return start.bitLength() > 64 || end.bitLength() > 64 || end.compareTo(effective) > 0;
    }

    /**
     * Checks that an unavailable observation carries the reason implied by source and dependency
     * state.
     */
    private static boolean validUnavailableReason(
            FactQuery.InitializedObject query,
            ProviderObservation.Unavailable observation,
            FactReport dependencies,
            SourceState sourceState) {
        FactQuery.StructLayout layout =
                FactQuery.structLayout(query.scope(), query.typeName(), query.verification());
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        query.scope(),
                        query.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        query.verification());
        FactResult<?> layoutResult = dependencies.result(layout);
        FactResult<?> symbolResult = dependencies.result(symbol);
        if (layoutResult == null || symbolResult == null) return false;
        if (!layoutResult.usable())
            return observation.reason().value().equals(dependencyReason("layout", layoutResult));
        if (!symbolResult.usable())
            return observation.reason().value().equals(dependencyReason("symbol", symbolResult));
        if (sourceState == SourceState.READY)
            return observation.reason().value().equals("static.object_out_of_range");
        return observation
                .reason()
                .value()
                .equals("static." + sourceState.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Derives a stable dependency-failure reason from a subject and result. */
    private static String dependencyReason(String subject, FactResult<?> result) {
        return "static.dependency_"
                + subject
                + "_"
                + result.state().name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Checks that support observations reference the expected dependency facts. */
    private static boolean validDependencySupports(
            FactQuery.InitializedObject query,
            List<SupportObservation> supports,
            FactReport dependencies) {
        FactQuery.StructLayout layout =
                FactQuery.structLayout(query.scope(), query.typeName(), query.verification());
        FactQuery.SymbolLookup symbol =
                FactQuery.symbol(
                        query.scope(),
                        query.symbolName(),
                        AddressSpace.TEXT_RELATIVE,
                        query.verification());
        FactResult<?> layoutResult = dependencies.result(layout);
        FactResult<?> symbolResult = dependencies.result(symbol);
        if (layoutResult == null
                || symbolResult == null
                || !layoutResult.usable()
                || !symbolResult.usable()) return false;
        ValueCandidate<?> layoutCandidate = layoutResult.candidates().get(0);
        ValueCandidate<?> symbolCandidate = symbolResult.candidates().get(0);
        int layoutIndex = 0, symbolIndex = 0;
        boolean symbolGroupStarted = false;
        for (SupportObservation support : supports) {
            DependencyLink link = support.dependencyLink().orElse(null);
            if (link == null) return false;
            if (support.query().equals(layout)) {
                if (symbolGroupStarted) return false;
                if (!link.query().equals(layout)
                        || link.candidate() != layoutCandidate
                        || !support.value().equals(layoutCandidate.value())
                        || layoutIndex >= layoutCandidate.evidence().size()
                        || !supportMatches(support, layoutCandidate.evidence().get(layoutIndex++)))
                    return false;
            } else if (support.query().equals(symbol)) {
                symbolGroupStarted = true;
                if (!link.query().equals(symbol)
                        || link.candidate() != symbolCandidate
                        || !support.value().equals(symbolCandidate.value())
                        || symbolIndex >= symbolCandidate.evidence().size()
                        || !supportMatches(support, symbolCandidate.evidence().get(symbolIndex++)))
                    return false;
            } else return false;
        }
        return layoutIndex == layoutCandidate.evidence().size()
                && symbolIndex == symbolCandidate.evidence().size()
                && validSupportBudget(supports);
    }

    /** Returns the expected unavailable reason for the given source state. */
    private static String expectedReason(SourceState state) {
        return switch (state) {
            case READY -> "provider.completed";
            case NOT_OPENED,
                    EMPTY,
                    READ_FAILED,
                    DENIED,
                    SOURCE_CORRUPT,
                    TARGET_MISMATCH,
                    LIMIT_EXCEEDED,
                    FORMAT_UNSUPPORTED ->
                    "static." + state.name().toLowerCase(java.util.Locale.ROOT);
            default -> "";
        };
    }

    /** Converts an unsigned 64-bit value to a nonnegative BigInteger. */
    private static BigInteger unsigned(UInt64 value) {
        return new BigInteger(value.toUnsignedString());
    }
}
