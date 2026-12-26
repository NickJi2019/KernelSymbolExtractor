/*
 * Derives physical-layout facts from selected device-tree property observations and preserves
 * their source lineage.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.physical;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree.OverlayComposer;
import io.github.nickji2019.kernelsymbolextractor.internal.session.AnalyzerOutcomeException;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint;

import java.util.*;

/** Internal prepared-resource evidence production; the caller retains every resource owner. */
public final class PhysicalLayoutProvider {
    /** Prevents construction of this static provider. */
    private PhysicalLayoutProvider() {}

    /**
     * Collects physical-layout observations from prepared device-tree reports and overlay
     * compositions.
     */
    public static List<ObservationBatch> collectPreparedPhysicalLayout(
            AnalysisRequest planned,
            List<ObservationBatch> reports,
            PreparedResourcesAccess.CallBorrow borrow,
            OperationCheckpoint checkpoint,
            IdentityHashMap<DeviceTreeView.Overlay, OverlayComposer.Result> compositions,
            ClassLoader identityLoader) {
        ArrayList<ObservationBatch> result = new ArrayList<>();
        ExtractorBuildIdentity producer = BuildIdentityProvider.INSTANCE.current(identityLoader);
        for (FactQuery<?> query : planned.queries()) {
            if (!query.providers().allows(ProviderKind.PHYSICAL_LAYOUT)) continue;
            if (!(query instanceof FactQuery.PhysicalRegion
                    || query instanceof FactQuery.KernelPhysicalLoad
                    || query instanceof FactQuery.KernelPhysicalOffset)) continue;
            DeviceTreeView view =
                    query instanceof FactQuery.PhysicalRegion value
                            ? value.view()
                            : query instanceof FactQuery.KernelPhysicalLoad value
                                    ? value.view()
                                    : ((FactQuery.KernelPhysicalOffset) query).view();
            FactQuery.DeviceTreeProperty generated =
                    FactQuery.deviceTreeProperty(view, "/sw/uefi/uefiplat", "payload");
            FactQuery.DeviceTreeProperty propertyQuery =
                    planned.queries().stream()
                            .filter(
                                    item ->
                                            item instanceof FactQuery.DeviceTreeProperty property
                                                    && property.equals(generated))
                            .map(item -> (FactQuery.DeviceTreeProperty) item)
                            .findFirst()
                            .orElse(null);
            if (propertyQuery == null) continue;
            FactResult<?> propertyResult = null;
            for (ObservationBatch batch : reports) {
                if (batch.kind() != ProviderKind.DEVICE_TREE) continue;
                FactResult<?> candidate = batch.resultOrNull(propertyQuery);
                if (hasSelectedPropertyObservation(candidate, propertyQuery)) {
                    propertyResult = candidate;
                    break;
                }
            }
            if (propertyResult == null) continue;
            OverlayComposer.Result composition =
                    propertyQuery.view() instanceof DeviceTreeView.Overlay overlay
                            ? compositions.get(overlay)
                            : null;
            result.add(
                    physicalLayoutEntry(
                            query,
                            propertyQuery,
                            propertyResult,
                            producer,
                            checkpoint,
                            composition));
        }
        return result;
    }

    /**
     * Checks that a device-tree result contains an observation selected for the requested property
     * and view.
     */
    private static boolean hasSelectedPropertyObservation(
            FactResult<?> result, FactQuery.DeviceTreeProperty query) {
        if (result == null) return false;
        DeviceTreeView view = query.view();
        for (FactAttempt attempt : result.attempts()) {
            if (!(attempt instanceof FactAttempt.FromSource from)
                    || !from.query().equals(query)
                    || from.source().providerAttempt().kind() != ProviderKind.DEVICE_TREE
                    || from.viewProvenance().isEmpty()) continue;
            ViewProvenance provenance = from.viewProvenance().get();
            if (view instanceof DeviceTreeView.Base
                    && provenance instanceof ViewProvenance.SingleSourcePath path
                    && path.source() == from.source()) return true;
            if (view instanceof DeviceTreeView.Overlay overlay
                    && provenance instanceof ViewProvenance.CompositeView composite
                    && composite.contributions().size() == overlay.overlays().size() + 1
                    && composite.contributions().get(0).role() == ContributionRole.BASE
                    && composite.contributions().stream()
                            .skip(1)
                            .allMatch(item -> item.role() == ContributionRole.OVERLAY)
                    && composite.contributions().stream()
                            .anyMatch(item -> item.source().orElse(null) == from.source()))
                return true;
        }
        return false;
    }

    /**
     * Builds physical-layout entries from observed device-tree payloads, retaining exact evidence
     * locations and support.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ObservationBatch physicalLayoutEntry(
            FactQuery<?> query,
            FactQuery.DeviceTreeProperty propertyQuery,
            FactResult<?> propertyResult,
            ExtractorBuildIdentity producer,
            OperationCheckpoint checkpoint,
            OverlayComposer.Result overlayComposition) {
        boolean overlay = propertyQuery.view() instanceof DeviceTreeView.Overlay;
        FactAttempt.FromSource parentAttempt =
                propertyResult.attempts().stream()
                        .filter(FactAttempt.FromSource.class::isInstance)
                        .map(FactAttempt.FromSource.class::cast)
                        .findFirst()
                        .orElse(null);
        ViewProvenance parentPath =
                parentAttempt == null ? null : parentAttempt.viewProvenance().orElse(null);
        SourceAttempt selectedSource = parentAttempt == null ? null : parentAttempt.source();
        if (propertyResult.state() == FactState.VALUE
                && !propertyResult.candidates().isEmpty()
                && !propertyResult.candidates().get(0).evidence().isEmpty())
            selectedSource = propertyResult.candidates().get(0).evidence().get(0).source();
        SourceAttempt parentSource =
                parentPath instanceof ViewProvenance.SingleSourcePath single
                        ? single.source()
                        : selectedSource;
        ProviderTerminalState providerState = ProviderTerminalState.COMPLETED;
        String providerReason = "none";
        ViewTerminal selectedViewTerminal = parentPath == null ? null : parentPath.terminal();
        if (selectedViewTerminal instanceof ViewTerminal.Failed failedView) {
            providerState = ProviderTerminalState.FAILED;
            providerReason = failedView.reason().value();
        } else if (parentAttempt != null && parentAttempt.state() == FactAttempt.State.FAILED) {
            providerState = ProviderTerminalState.FAILED;
            providerReason = parentAttempt.reason().value();
        } else if (parentAttempt != null
                && parentAttempt.state() == FactAttempt.State.UNAVAILABLE) {
            // ProviderTerminalState has no UNSUPPORTED value. Keep the selected view's
            // unavailable terminal; a sibling's batch-wide failure is not this view's cause.
            providerState = ProviderTerminalState.NOT_APPLICABLE;
            providerReason = parentAttempt.reason().value();
        } else if ((propertyResult.state() == FactState.FAILED
                        || propertyResult.state() == FactState.INVALID
                        || propertyResult.state() == FactState.UNSUPPORTED)
                && parentAttempt == null) {
            providerState =
                    propertyResult.state() == FactState.UNSUPPORTED
                            ? ProviderTerminalState.NOT_APPLICABLE
                            : ProviderTerminalState.FAILED;
            providerReason =
                    propertyResult.state() == FactState.UNSUPPORTED
                            ? "device_tree.property.unsupported"
                            : "device_tree.property.failed";
        }
        OverlayComposer.PropertyOrigin overlayOrigin =
                overlayComposition == null
                        ? null
                        : overlayComposition
                                .getOrigins()
                                .get(
                                        new OverlayComposer.PropertyKey(
                                                "/sw/uefi/uefiplat", "payload"));
        boolean transformedProperty =
                overlay
                        && propertyResult.state() == FactState.VALUE
                        && query instanceof FactQuery.PhysicalRegion
                        && (overlayOrigin == null || !overlayOrigin.getExactSourceBytes());
        List<
                        io.github.nickji2019.kernelsymbolextractor.internal.provider.physical
                                .MemoryMapParser.Entry>
                parsedRows = null;
        String parseFailure = null;
        if (!transformedProperty
                && propertyResult.state() == FactState.VALUE
                && query instanceof FactQuery.PhysicalRegion) {
            FactValue.DeviceTreePropertyValue property =
                    (FactValue.DeviceTreePropertyValue) propertyResult.candidates().get(0).value();
            try {
                parsedRows =
                        new io.github.nickji2019.kernelsymbolextractor.internal.provider.physical
                                        .MemoryMapParser(checkpoint)
                                .parse(
                                        property.bytes(),
                                        ((FactQuery.PhysicalRegion) query).label());
            } catch (
                    io.github.nickji2019.kernelsymbolextractor.internal.provider.physical
                                    .MemoryMapParser.Invalid
                            invalid) {
                parseFailure = invalid.getMessage();
                providerState = ProviderTerminalState.FAILED;
                providerReason = parseFailure;
            } catch (
                    io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
                            stopped) {
                throw new AnalyzerOutcomeException(
                        new ExtractionOutcome.Cancelled<>(stopped.getReason()));
            }
        }
        ProviderAttempt provider =
                new ProviderAttempt(
                        ProviderKind.PHYSICAL_LAYOUT,
                        providerState,
                        new StableCode(providerReason),
                        producer,
                        List.of());
        ArrayList<SourceAttempt> sources = new ArrayList<>();
        ViewProvenance path = null;
        SourceAttempt source = null;
        if (parentPath != null) {
            path = copyPhysicalProvenance(parentPath, provider, sources, new IdentityHashMap<>());
            source = findCopiedSource(parentPath, path, selectedSource);
        } else if (parentSource != null) {
            source = copyPhysicalSource(parentSource, provider);
            sources.add(source);
            path =
                    new ViewProvenance.SingleSourcePath(
                            source,
                            source,
                            List.of(),
                            parentSource.state() == SourceState.READY
                                    ? ViewTerminal.completed()
                                    : ViewTerminal.failed(parentSource.reason()));
        }

        FactEntry<?> entry;
        if (transformedProperty) {
            entry =
                    physicalTerminal(
                            query,
                            propertyQuery,
                            propertyResult,
                            provider,
                            source,
                            path,
                            FactState.UNSUPPORTED,
                            "physical_layout.transformed_property_no_exact_line",
                            false);
        } else if (parseFailure != null) {
            entry =
                    physicalTerminal(
                            query,
                            propertyQuery,
                            propertyResult,
                            provider,
                            source,
                            path,
                            FactState.INVALID,
                            parseFailure,
                            false);
        } else if (propertyResult.state() == FactState.FAILED
                || propertyResult.state() == FactState.INVALID
                || propertyResult.state() == FactState.UNSUPPORTED) {
            FactState state =
                    propertyResult.state() == FactState.INVALID
                            ? FactState.FAILED
                            : propertyResult.state();
            String reason =
                    parentAttempt == null
                            ? "device_tree.property.failed"
                            : parentAttempt.reason().value();
            entry =
                    physicalTerminal(
                            query,
                            propertyQuery,
                            propertyResult,
                            provider,
                            source,
                            path,
                            state,
                            reason,
                            false);
        } else if (!(query instanceof FactQuery.PhysicalRegion region)) {
            entry =
                    physicalTerminal(
                            query,
                            propertyQuery,
                            propertyResult,
                            provider,
                            source,
                            path,
                            FactState.NO_CANDIDATE,
                            "physical_layout.value_not_observed",
                            true);
        } else if (propertyResult.state() == FactState.NO_CANDIDATE) {
            entry =
                    physicalTerminal(
                            query,
                            propertyQuery,
                            propertyResult,
                            provider,
                            source,
                            path,
                            FactState.NO_CANDIDATE,
                            "device_tree.property.absent",
                            true);
        } else {
            EvidenceLocation.ViewAndLeaf propertyLocation =
                    (EvidenceLocation.ViewAndLeaf)
                            propertyResult.candidates().get(0).evidence().get(0).location();
            try {
                ArrayList<ValueCandidate<?>> candidates = new ArrayList<>();
                LinkedHashMap<PhysicalRegionKey, ArrayList<CandidateEvidence>> grouped =
                        new LinkedHashMap<>();
                EvidenceLocation.ArtifactByteRange viewProperty =
                        (EvidenceLocation.ArtifactByteRange) propertyLocation.viewLocation();
                EvidenceLocation.ArtifactByteRange leafProperty =
                        (EvidenceLocation.ArtifactByteRange) propertyLocation.leafLocation();
                for (var row : parsedRows) {
                    long base;
                    long leaf;
                    try {
                        base = Math.addExact(viewProperty.offset().toBits(), row.getLineStart());
                        leaf = Math.addExact(leafProperty.offset().toBits(), row.getLineStart());
                    } catch (ArithmeticException overflow) {
                        throw new IllegalStateException(
                                "physical_layout.location_overflow", overflow);
                    }
                    EvidenceLocation location =
                            new EvidenceLocation.ViewAndLeaf(
                                    new EvidenceLocation.ArtifactByteRange(
                                            UInt64.fromBits(base),
                                            UInt64.fromBits(row.getLineLength())),
                                    new EvidenceLocation.ArtifactByteRange(
                                            UInt64.fromBits(leaf),
                                            UInt64.fromBits(row.getLineLength())),
                                    path,
                                    source);
                    EvidenceMethod method =
                            EvidenceMethod.forQuery(ProviderKind.PHYSICAL_LAYOUT, query);
                    CandidateEvidence evidence =
                            new CandidateEvidence(
                                    query.factKind(), method, source, location, List.of());
                    PhysicalRegionKey key =
                            new PhysicalRegionKey(row.getBase(), row.getSize(), row.getLabel());
                    grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(evidence);
                }
                for (Map.Entry<PhysicalRegionKey, ArrayList<CandidateEvidence>> group :
                        grouped.entrySet()) {
                    PhysicalRegionKey key = group.getKey();
                    FactValue.PhysicalRegionValue value =
                            new FactValue.PhysicalRegionValue(
                                    key.label(),
                                    new PhysicalRange(
                                            UInt64.fromBits(key.base()),
                                            UInt64.fromBits(key.size())));
                    candidates.add(
                            new ValueCandidate<>(
                                    value,
                                    VerificationLevel.SINGLE_SOURCE,
                                    true,
                                    group.getValue()));
                }
                SupportingFact<FactValue.DeviceTreePropertyValue> support =
                        new SupportingFact<>(
                                propertyQuery,
                                (FactResult<FactValue.DeviceTreePropertyValue>) propertyResult);
                FactState state =
                        candidates.size() > 1
                                ? FactState.CONFLICT
                                : candidates.isEmpty() ? FactState.NO_CANDIDATE : FactState.VALUE;
                FactAttempt attempt =
                        new FactAttempt.FromSource(
                                query,
                                source,
                                candidates.isEmpty()
                                        ? FactAttempt.State.MISS
                                        : FactAttempt.State.CANDIDATE,
                                new StableCode(
                                        candidates.isEmpty()
                                                ? "physical_layout.region.absent"
                                                : "none"),
                                java.util.Optional.of(path));
                entry =
                        new FactEntry(
                                query,
                                new FactResult(
                                        state,
                                        true,
                                        candidates,
                                        List.of(attempt),
                                        List.of(),
                                        List.of(support)));
            } catch (
                    io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
                            stopped) {
                throw new AnalyzerOutcomeException(
                        new ExtractionOutcome.Cancelled<>(stopped.getReason()));
            }
        }
        return new ObservationBatch(
                new AnalysisRequest(List.of(query)),
                producer,
                ProviderKind.PHYSICAL_LAYOUT,
                List.of(entry),
                List.of(provider),
                sources);
    }

    /**
     * Finds the copied source attempt corresponding to a selected source in copied view provenance.
     */
    private static SourceAttempt findCopiedSource(
            ViewProvenance original, ViewProvenance copied, SourceAttempt preferred) {
        if (preferred == null) return null;
        if (original instanceof ViewProvenance.SingleSourcePath sourcePath
                && copied instanceof ViewProvenance.SingleSourcePath copiedPath) {
            if (sourcePath.source() == preferred) return copiedPath.source();
            if (sourcePath.root() == preferred) return copiedPath.root();
            return null;
        }
        if (!(original instanceof ViewProvenance.CompositeView originalComposite)
                || !(copied instanceof ViewProvenance.CompositeView copiedComposite)
                || originalComposite.contributions().size()
                        != copiedComposite.contributions().size()) return null;
        for (int index = 0; index < originalComposite.contributions().size(); index++) {
            ViewProvenance.Contribution originalContribution =
                    originalComposite.contributions().get(index);
            ViewProvenance.Contribution copiedContribution =
                    copiedComposite.contributions().get(index);
            if (originalContribution.source().orElse(null) == preferred)
                return copiedContribution.source().orElse(null);
            SourceAttempt nested =
                    findCopiedSource(
                            originalContribution.inputProvenance(),
                            copiedContribution.inputProvenance(),
                            preferred);
            if (nested != null) return nested;
        }
        return null;
    }

    /**
     * Copies a source attempt under the physical-layout provider while retaining its source
     * metadata.
     */
    private static SourceAttempt copyPhysicalSource(
            SourceAttempt source, ProviderAttempt provider) {
        return new SourceAttempt(
                source.scope(),
                source.sourceKind(),
                source.detectedFormat(),
                source.state(),
                source.reason(),
                source.sourceByteCount(),
                provider);
    }

    /** Copies single-source or composite provenance and registers the copied source attempts. */
    private static ViewProvenance copyPhysicalProvenance(
            ViewProvenance original,
            ProviderAttempt provider,
            List<SourceAttempt> sources,
            IdentityHashMap<SourceAttempt, SourceAttempt> copied) {
        if (original instanceof ViewProvenance.SingleSourcePath path) {
            SourceAttempt root =
                    copied.computeIfAbsent(
                            path.root(),
                            item -> {
                                SourceAttempt result = copyPhysicalSource(item, provider);
                                sources.add(result);
                                return result;
                            });
            SourceAttempt source =
                    copied.computeIfAbsent(
                            path.source(),
                            item -> {
                                SourceAttempt result = copyPhysicalSource(item, provider);
                                sources.add(result);
                                return result;
                            });
            return new ViewProvenance.SingleSourcePath(root, source, path.steps(), path.terminal());
        }
        ViewProvenance.CompositeView composite = (ViewProvenance.CompositeView) original;
        ArrayList<ViewProvenance.Contribution> contributions = new ArrayList<>();
        for (ViewProvenance.Contribution contribution : composite.contributions()) {
            ViewProvenance input =
                    copyPhysicalProvenance(
                            contribution.inputProvenance(), provider, sources, copied);
            SourceAttempt source =
                    input instanceof ViewProvenance.SingleSourcePath single
                            ? single.source()
                            : null;
            contributions.add(
                    new ViewProvenance.Contribution(
                            contribution.role(), input, java.util.Optional.ofNullable(source)));
        }
        return new ViewProvenance.CompositeView(
                composite.operation(), contributions, composite.terminal());
    }

    /**
     * Builds a terminal physical-layout result with the requested state and reason, linked to its
     * property support.
     */
    private static FactEntry<?> physicalTerminal(
            FactQuery<?> query,
            FactQuery.DeviceTreeProperty propertyQuery,
            FactResult<?> propertyResult,
            ProviderAttempt provider,
            SourceAttempt source,
            ViewProvenance path,
            FactState state,
            String reason,
            boolean complete) {
        if (source == null) throw new IllegalStateException("physical layout source missing");
        FactAttempt.State attemptState =
                switch (state) {
                    case NO_CANDIDATE -> FactAttempt.State.MISS;
                    case UNSUPPORTED -> FactAttempt.State.UNAVAILABLE;
                    default -> FactAttempt.State.FAILED;
                };
        FactResult result =
                new FactResult(
                        state,
                        complete,
                        List.of(),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        attemptState,
                                        new StableCode(reason),
                                        java.util.Optional.of(path))),
                        List.of(),
                        List.of(new SupportingFact(propertyQuery, propertyResult)));
        return new FactEntry(query, result);
    }

    /** Keys a parsed memory region by its base, size, and label for candidate grouping. */
    private record PhysicalRegionKey(long base, long size, String label) {}
}
