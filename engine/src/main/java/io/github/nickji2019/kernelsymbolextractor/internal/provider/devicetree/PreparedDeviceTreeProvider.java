/*
 * Builds device-tree facts from prepared base and overlay blobs while retaining source and
 * composite-view provenance.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.devicetree;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.internal.identity.BuildIdentityProvider;
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtParser;
import io.github.nickji2019.kernelsymbolextractor.internal.input.fdt.FdtSpan;
import io.github.nickji2019.kernelsymbolextractor.internal.session.*;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static io.github.nickji2019.kernelsymbolextractor.internal.session.AnalyzerOutcomeException.*;

/** Internal prepared-resource evidence production; the caller retains every resource owner. */
public final class PreparedDeviceTreeProvider {
    /** Prevents construction of this static provider. */
    private PreparedDeviceTreeProvider() {}

    /**
     * Collects planned device-tree observations from prepared blobs, composing selected overlays
     * and preserving source provenance.
     */
    public static List<ObservationBatch> collectPreparedDeviceTree(
            AnalysisRequest planned,
            Map<DeviceTreeChild, FdtBlob> bindings,
            PreparedResourcesAccess.CallBorrow borrow,
            OperationCheckpoint checkpoint,
            IdentityHashMap<DeviceTreeView.Overlay, OverlayComposer.Result> compositions,
            ClassLoader identityLoader) {
        ArrayList<ObservationBatch> reports = new ArrayList<>();
        ArrayList<PreparedBaseGroup> bases = new ArrayList<>();
        ArrayList<PreparedOverlayGroup> overlays = new ArrayList<>();
        for (FactQuery<?> query : planned.queries()) {
            DeviceTreeView view = deviceTreeViewOrNull(query);
            if (view == null
                    || !query.providers()
                            .allows(
                                    query instanceof FactQuery.PhysicalRegion
                                                    || query instanceof FactQuery.KernelPhysicalLoad
                                                    || query
                                                            instanceof
                                                            FactQuery.KernelPhysicalOffset
                                            ? ProviderKind.PHYSICAL_LAYOUT
                                            : ProviderKind.DEVICE_TREE)) continue;
            List<DeviceTreeChild> children = selectedChildren(view);
            if (children.stream().anyMatch(child -> !bindings.containsKey(child))) continue;
            if (view instanceof DeviceTreeView.Base base) {
                PreparedBaseGroup group =
                        bases.stream()
                                .filter(
                                        item ->
                                                item.view == base
                                                        && item.scope.equals(query.scope()))
                                .findFirst()
                                .orElse(null);
                if (group == null) {
                    group = new PreparedBaseGroup(base, query.scope());
                    bases.add(group);
                }
                group.queries.add(query);
            } else {
                PreparedOverlayGroup group =
                        overlays.stream()
                                .filter(
                                        item ->
                                                item.view == view
                                                        && item.scope.equals(query.scope()))
                                .findFirst()
                                .orElse(null);
                if (group == null) {
                    group = new PreparedOverlayGroup((DeviceTreeView.Overlay) view, query.scope());
                    overlays.add(group);
                }
                group.queries.add(query);
            }
        }
        for (PreparedBaseGroup group : bases) {
            checkpoint.check();
            FdtBlob blob = bindings.get(group.child);
            FdtSpan span = preparedSpan(group.child, blob);
            FdtParser.Tree tree = null;
            String failure = null;
            SourceState state = SourceState.READY;
            boolean all = false;
            java.util.HashSet<kotlin.Pair<String, String>> properties = new java.util.HashSet<>();
            for (FactQuery<?> query : group.queries) {
                if (requiresAllDeviceTreeProperties(query)) all = true;
                else properties.addAll(selectedPropertiesFor(query));
            }
            try {
                tree =
                        new FdtParser(
                                        (BoundedReader)
                                                EngineBridge.preparedFdtReader(blob, borrow),
                                        checkpoint)
                                .parse(all ? null : properties);
            } catch (FdtParser.Malformed malformed) {
                failure = malformed.getMessage();
                state = SourceState.SOURCE_CORRUPT;
            } catch (FdtParser.OutputCapacity capacity) {
                throw preparedResourceFailure(capacity.getReason());
            } catch (OptionalAccessDenied denied) {
                failure = "input.denied";
                state = SourceState.DENIED;
            } catch (OptionalReadFailed readFailure) {
                failure = "input.read_failed";
                state = SourceState.READ_FAILED;
            } catch (OperationStop stopped) {
                throw preparedCancelled(stopped);
            }
            ExtractorBuildIdentity producer =
                    BuildIdentityProvider.INSTANCE.current(identityLoader);
            ProviderAttempt attempt =
                    new ProviderAttempt(
                            ProviderKind.DEVICE_TREE,
                            failure == null
                                    ? ProviderTerminalState.COMPLETED
                                    : ProviderTerminalState.FAILED,
                            new StableCode(failure == null ? "none" : failure),
                            producer,
                            List.of());
            SourceAttempt source = preparedChildSource(group.scope, blob, state, failure, attempt);
            SourceAttempt root =
                    blob.origin().sourceKind() == SourceKind.RAW_FDT
                            ? source
                            : preparedRootSource(group.scope, blob, borrow, attempt);
            ViewProvenance.SingleSourcePath path = preparedSourcePath(root, source, blob, failure);
            List<SourceAttempt> sources = root == source ? List.of(source) : List.of(root, source);
            ArrayList<FactEntry<?>> entries = new ArrayList<>(planned.queries().size());
            for (FactQuery<?> query : planned.queries())
                entries.add(
                        group.queries.contains(query)
                                ? deviceTreeEntry(query, tree, failure, source, span, path)
                                : unsupportedEntry(query));
            reports.add(
                    new ObservationBatch(
                            planned,
                            producer,
                            ProviderKind.DEVICE_TREE,
                            entries,
                            List.of(attempt),
                            sources));
        }
        for (PreparedOverlayGroup group : overlays) {
            checkpoint.check();
            ArrayList<PreparedOverlayChild> preparedMaterials = new ArrayList<>();
            for (DeviceTreeChild child : selectedChildren(group.view)) {
                FdtBlob blob = bindings.get(child);
                preparedMaterials.add(
                        new PreparedOverlayChild(
                                child,
                                blob,
                                loadPreparedOverlayChild(child, blob, borrow, checkpoint)));
            }
            List<OverlayChildMaterial> materials =
                    preparedMaterials.stream()
                            .map(PreparedOverlayChild::material)
                            .collect(Collectors.toList());
            PreparedOverlayChild failedMaterial =
                    materials.stream()
                            .map(
                                    item ->
                                            preparedMaterials.stream()
                                                    .filter(prepared -> prepared.material == item)
                                                    .findFirst()
                                                    .orElseThrow())
                            .filter(item -> item.material.failure() != null)
                            .findFirst()
                            .orElse(null);
            String failure = failedMaterial == null ? null : failedMaterial.material.failure();
            DeviceTreeChild failureChild =
                    failedMaterial == null ? null : failedMaterial.material.child();
            boolean unsupported = false;
            OverlayComposer.Result composed = null;
            if (failure == null)
                try {
                    OverlayComposer composer = new OverlayComposer(checkpoint);
                    composed =
                            composer.apply(
                                    composerInput(materials.get(0)),
                                    materials.subList(1, materials.size()).stream()
                                            .map(PreparedDeviceTreeProvider::composerInput)
                                            .collect(Collectors.toList()));
                    compositions.put(group.view, composed);
                } catch (OverlayComposer.Failure invalid) {
                    failure = invalid.getCode();
                    unsupported = invalid.getUnsupported();
                    if (invalid.getChild() != null) failureChild = invalid.getChild();
                } catch (OperationStop stopped) {
                    throw preparedCancelled(stopped);
                } catch (OutOfMemoryError allocation) {
                    throw new AnalyzerOutcomeException(resourceFailure());
                }
            ExtractorBuildIdentity producer =
                    BuildIdentityProvider.INSTANCE.current(identityLoader);
            ProviderAttempt attempt =
                    new ProviderAttempt(
                            ProviderKind.DEVICE_TREE,
                            failure == null
                                    ? ProviderTerminalState.COMPLETED
                                    : ProviderTerminalState.FAILED,
                            new StableCode(failure == null ? "none" : failure),
                            producer,
                            List.of());
            IdentityHashMap<FdtBlob, SourceAttempt> roots = new IdentityHashMap<>();
            IdentityHashMap<DeviceTreeChild, SourceAttempt> childSources = new IdentityHashMap<>();
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> childPaths =
                    new IdentityHashMap<>();
            ArrayList<SourceAttempt> sources = new ArrayList<>();
            for (PreparedOverlayChild material : preparedMaterials) {
                FdtBlob priorOwnerBlob =
                        roots.keySet().stream()
                                .filter(item -> borrow.sharesOwner(item, material.blob))
                                .findFirst()
                                .orElse(null);
                SourceAttempt root = priorOwnerBlob == null ? null : roots.get(priorOwnerBlob);
                if (root == null) {
                    root = preparedRootSource(group.scope, material.blob, borrow, attempt);
                    roots.put(material.blob, root);
                    sources.add(root);
                }
                SourceAttempt childSource =
                        preparedChildSource(
                                group.scope,
                                material.blob,
                                material.material.state(),
                                material.material.failure(),
                                attempt);
                childSources.put(material.material.child(), childSource);
                childPaths.put(
                        material.material.child(),
                        preparedSourcePath(
                                root, childSource, material.blob, material.material.failure()));
                sources.add(childSource);
            }
            ArrayList<ViewProvenance.Contribution> contributions =
                    new ArrayList<>(materials.size());
            for (int index = 0; index < materials.size(); index++) {
                OverlayChildMaterial material = materials.get(index);
                contributions.add(
                        new ViewProvenance.Contribution(
                                index == 0 ? ContributionRole.BASE : ContributionRole.OVERLAY,
                                childPaths.get(material.child())));
            }
            ViewTerminal terminal =
                    failure == null
                            ? ViewTerminal.completed()
                            : ViewTerminal.failed(new StableCode(failure));
            ViewProvenance.CompositeView provenance =
                    new ViewProvenance.CompositeView(
                            new StableCode("device_tree.overlay.apply"), contributions, terminal);
            ArrayList<FactEntry<?>> entries = new ArrayList<>(planned.queries().size());
            for (FactQuery<?> query : planned.queries())
                entries.add(
                        group.queries.contains(query)
                                ? overlayFactEntry(
                                        query,
                                        composed,
                                        provenance,
                                        materials,
                                        childSources,
                                        childPaths,
                                        failure,
                                        unsupported,
                                        failureChild)
                                : unsupportedEntry(query));
            reports.add(
                    new ObservationBatch(
                            planned,
                            producer,
                            ProviderKind.DEVICE_TREE,
                            entries,
                            List.of(attempt),
                            sources));
        }
        return reports;
    }

    /** Calculates the bounded span occupied by a prepared device-tree child in its blob. */
    private static FdtSpan preparedSpan(DeviceTreeChild child, FdtBlob blob) {
        long rootOffset = PreparedResourcesAccess.fdtBlobRootOffset(blob);
        int ordinal = child.childIndex() == null ? 0 : child.childIndex();
        return new FdtSpan(rootOffset, blob.size(), ordinal);
    }

    /** Loads and validates the material needed to compose one prepared overlay child. */
    private static OverlayChildMaterial loadPreparedOverlayChild(
            DeviceTreeChild child,
            FdtBlob blob,
            PreparedResourcesAccess.CallBorrow borrow,
            OperationCheckpoint checkpoint) {
        FdtSpan span = preparedSpan(child, blob);
        FdtParser.Tree tree = null;
        String failure = null;
        SourceState state = SourceState.READY;
        try {
            checkpoint.check();
            tree =
                    new FdtParser(
                                    (BoundedReader) EngineBridge.preparedFdtReader(blob, borrow),
                                    checkpoint)
                            .parse(null);
        } catch (FdtParser.Malformed malformed) {
            failure = malformed.getMessage();
            state = SourceState.SOURCE_CORRUPT;
        } catch (FdtParser.OutputCapacity capacity) {
            throw preparedResourceFailure(capacity.getReason());
        } catch (OptionalAccessDenied denied) {
            failure = "input.denied";
            state = SourceState.DENIED;
        } catch (OptionalReadFailed readFailure) {
            failure = "input.read_failed";
            state = SourceState.READ_FAILED;
        } catch (OperationStop stopped) {
            throw preparedCancelled(stopped);
        }
        return new OverlayChildMaterial(child, span, tree, null, failure, state);
    }

    /** Creates the source attempt for the prepared base blob in a device-tree view. */
    private static SourceAttempt preparedRootSource(
            FactScope scope,
            FdtBlob blob,
            PreparedResourcesAccess.CallBorrow borrow,
            ProviderAttempt attempt) {
        ResourceOrigin origin = blob.origin();
        return new SourceAttempt(
                scope,
                origin.sourceKind(),
                origin.format(),
                SourceState.READY,
                new StableCode("resource.ready"),
                UInt64.fromBits(borrow.rootSourceSize(blob)),
                attempt);
    }

    /**
     * Creates a source attempt for a prepared child using its recorded source state and failure
     * reason.
     */
    private static SourceAttempt preparedChildSource(
            FactScope scope,
            FdtBlob blob,
            SourceState state,
            String failure,
            ProviderAttempt attempt) {
        DetectedFormat format =
                state == SourceState.READ_FAILED || state == SourceState.DENIED
                        ? DetectedFormat.UNKNOWN
                        : DetectedFormat.FDT;
        return new SourceAttempt(
                scope,
                SourceKind.RAW_FDT,
                format,
                state,
                new StableCode(failure == null ? "fdt.ready" : failure),
                UInt64.fromBits(blob.size()),
                attempt);
    }

    /**
     * Builds provenance for a prepared source, combining the root and child source attempts when
     * needed.
     */
    private static ViewProvenance.SingleSourcePath preparedSourcePath(
            SourceAttempt root, SourceAttempt source, FdtBlob blob, String failure) {
        ArrayList<ViewProvenance.Conversion> conversions = new ArrayList<>();
        ResourceOrigin origin = blob.origin();
        if (!origin.steps().isEmpty()) {
            ArtifactConversionStep step = origin.steps().get(origin.steps().size() - 1);
            CoordinateMapping mapping =
                    origin.mappings().isEmpty()
                            ? null
                            : origin.mappings().get(origin.mappings().size() - 1);
            if (step.operation() == ArtifactConversionOperation.DTBO_ENTRY_SLICE) {
                long declaredSize = blob.dtboEntry().orElseThrow().declaredSize();
                mapping =
                        new CoordinateMapping.Exact(
                                step.inputOffset(),
                                UInt64.fromBits(0),
                                UInt64.fromBits(blob.size()));
                conversions.add(
                        new ViewProvenance.Conversion(
                                step.operation(),
                                step.inputOffset(),
                                UInt64.fromBits(declaredSize),
                                DetectedFormat.FDT,
                                UInt64.fromBits(blob.size()),
                                mapping));
            } else {
                if (mapping == null)
                    mapping =
                            new CoordinateMapping.ContainerRangeOnly(
                                    step.inputOffset(), step.inputLength());
                conversions.add(
                        new ViewProvenance.Conversion(
                                step.operation(),
                                step.inputOffset(),
                                step.inputLength(),
                                step.outputFormat(),
                                UInt64.fromBits(blob.size()),
                                mapping));
            }
        }
        ViewTerminal terminal =
                failure == null
                        ? ViewTerminal.completed()
                        : ViewTerminal.failed(new StableCode(failure));
        return new ViewProvenance.SingleSourcePath(root, source, conversions, terminal);
    }

    /** Converts loaded overlay-child material into an input for the overlay composer. */
    private static OverlayComposer.Input composerInput(OverlayChildMaterial material) {
        return new OverlayComposer.Input(material.child(), material.span(), material.tree());
    }

    /**
     * Builds the fact entry for an overlay query from the composition result and its provenance.
     */
    private static FactEntry<?> overlayFactEntry(
            FactQuery<?> query,
            OverlayComposer.Result composed,
            ViewProvenance.CompositeView provenance,
            List<OverlayChildMaterial> materials,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> childSources,
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> childPaths,
            String failure,
            boolean unsupported,
            DeviceTreeChild failureChild) {
        if (failure != null) {
            SourceAttempt source =
                    childSources.get(
                            failureChild == null ? materials.get(0).child() : failureChild);
            StableCode reason = new StableCode(failure);
            return entry(
                    query,
                    new FactResult<>(
                            unsupported ? FactState.UNSUPPORTED : FactState.FAILED,
                            false,
                            List.of(),
                            List.of(
                                    new FactAttempt.FromSource(
                                            query,
                                            source,
                                            unsupported
                                                    ? FactAttempt.State.UNAVAILABLE
                                                    : FactAttempt.State.FAILED,
                                            reason,
                                            java.util.Optional.of(provenance))),
                            List.of()));
        }
        if (query instanceof FactQuery.DeviceTreeNode node) {
            FdtParser.Node found =
                    composed.getTree().getNodes().stream()
                            .filter(item -> item.getPath().equals(node.path()))
                            .findFirst()
                            .orElse(null);
            if (found == null)
                return overlayMiss(node, materials, childSources, provenance, "fdt.node.absent");
            OverlayComposer.NodeOrigin origin = composed.getNodeOrigins().get(node.path());
            SourceAttempt source =
                    origin == null
                            ? childSources.get(materials.get(0).child())
                            : childSources.get(origin.getChild());
            EvidenceLocation leaf =
                    origin == null
                            ? new EvidenceLocation.Derived("device_tree.overlay.node")
                            : new EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(origin.getRootOffset()), UInt64.fromBits(4));
            EvidenceLocation location =
                    new EvidenceLocation.ViewAndLeaf(
                            origin == null
                                    ? new EvidenceLocation.Derived("device_tree.overlay.node")
                                    : new EvidenceLocation.ArtifactByteRange(
                                            UInt64.fromBits(origin.getViewOffset()),
                                            UInt64.fromBits(4)),
                            leaf,
                            provenance,
                            source);
            List<SupportObservation> supports =
                    overlayControlSupports(
                            query.scope(),
                            origin == null ? List.of() : origin.getControls(),
                            childSources,
                            childPaths);
            return overlayCandidate(
                    node,
                    new FactValue.DeviceTreeNodeValue(node.path()),
                    source,
                    location,
                    provenance,
                    "device_tree.overlay.node",
                    supports);
        }
        if (query instanceof FactQuery.DeviceTreeMemory
                || query instanceof FactQuery.DeviceTreeReservedMemory)
            return overlayStructuredMemoryEntry(
                    query, composed, provenance, materials, childSources, childPaths);
        String path =
                query instanceof FactQuery.DeviceTreeProperty property
                        ? property.path()
                        : ((FactQuery.DeviceTreeCompatible) query).path();
        String name =
                query instanceof FactQuery.DeviceTreeProperty property
                        ? property.propertyName()
                        : "compatible";
        FdtParser.Property property =
                composed.getTree().getProperties().stream()
                        .filter(item -> item.getPath().equals(path) && item.getName().equals(name))
                        .findFirst()
                        .orElse(null);
        if (property == null)
            return overlayMiss(query, materials, childSources, provenance, "fdt.property.absent");
        OverlayComposer.PropertyOrigin origin =
                composed.getOrigins().get(new OverlayComposer.PropertyKey(path, name));
        SourceAttempt source = childSources.get(origin.getChild());
        EvidenceLocation location =
                new EvidenceLocation.ViewAndLeaf(
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(origin.getViewOffset()),
                                UInt64.fromBits(origin.getLength())),
                        new EvidenceLocation.ArtifactByteRange(
                                UInt64.fromBits(origin.getRootOffset()),
                                UInt64.fromBits(origin.getLength())),
                        provenance,
                        source);
        String recipe =
                "device_tree.overlay."
                        + origin.getRecipe().name().toLowerCase(java.util.Locale.ROOT);
        List<SupportObservation> supports =
                overlayControlSupports(
                        query.scope(), origin.getControls(), childSources, childPaths);
        if (query instanceof FactQuery.DeviceTreeProperty exact)
            return overlayCandidate(
                    exact,
                    new FactValue.DeviceTreePropertyValue(path, name, property.getBytes()),
                    source,
                    location,
                    provenance,
                    recipe,
                    supports);
        FactQuery.DeviceTreeCompatible compatible = (FactQuery.DeviceTreeCompatible) query;
        try {
            return overlayCandidate(
                    compatible,
                    new FactValue.DeviceTreeCompatibleValue(
                            path, FdtValues.INSTANCE.compatible(property.getBytes())),
                    source,
                    location,
                    provenance,
                    recipe,
                    supports);
        } catch (FdtParser.Malformed malformed) {
            StableCode reason = new StableCode(malformed.getMessage());
            return entry(
                    compatible,
                    new FactResult<>(
                            FactState.INVALID,
                            false,
                            List.of(),
                            List.of(
                                    new FactAttempt.FromSource(
                                            query,
                                            source,
                                            FactAttempt.State.FAILED,
                                            reason,
                                            java.util.Optional.of(provenance))),
                            List.of(reason)));
        }
    }

    /** Builds a miss entry when the requested overlay fact has no composed candidate. */
    private static FactEntry<?> overlayMiss(
            FactQuery<?> query,
            List<OverlayChildMaterial> materials,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> sources,
            ViewProvenance.CompositeView provenance,
            String reason) {
        SourceAttempt source = sources.get(materials.get(0).child());
        return entry(
                query,
                new FactResult<>(
                        FactState.NO_CANDIDATE,
                        true,
                        List.of(),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.MISS,
                                        new StableCode(reason),
                                        java.util.Optional.of(provenance))),
                        List.of()));
    }

    /**
     * Creates supporting observations for overlay controls and maps each control to its
     * contributing source.
     */
    private static List<SupportObservation> overlayControlSupports(
            FactScope scope,
            List<OverlayComposer.ControlOrigin> controls,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> sources,
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> paths) {
        ArrayList<SupportObservation> result = new ArrayList<>(controls.size());
        for (OverlayComposer.ControlOrigin control : controls) {
            FactQuery.DeviceTreeProperty supportQuery =
                    new FactQuery.DeviceTreeProperty(
                            scope,
                            DeviceTreeView.base(control.getChild()),
                            control.getPath(),
                            control.getName());
            SourceAttempt source = sources.get(control.getChild());
            EvidenceLocation location =
                    new EvidenceLocation.ViewAndLeaf(
                            new EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(control.getViewOffset()),
                                    UInt64.fromBits(control.getLength())),
                            new EvidenceLocation.ArtifactByteRange(
                                    UInt64.fromBits(control.getRootOffset()),
                                    UInt64.fromBits(control.getLength())),
                            paths.get(control.getChild()),
                            source);
            EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.DEVICE_TREE, supportQuery);
            result.add(
                    new SupportObservation(
                            supportQuery,
                            new FactValue.DeviceTreePropertyValue(
                                    control.getPath(), control.getName(), control.getBytes()),
                            method,
                            location,
                            source,
                            List.of()));
        }
        return List.copyOf(result);
    }

    /**
     * Creates a candidate fact entry from a value, source location, composite provenance, recipe,
     * and support facts.
     */
    private static <T extends FactValue> FactEntry<T> overlayCandidate(
            FactQuery<T> query,
            T value,
            SourceAttempt source,
            EvidenceLocation location,
            ViewProvenance.CompositeView provenance,
            String recipe,
            List<SupportObservation> supports) {
        EvidenceMethod method =
                new EvidenceMethod(
                        ProviderKind.DEVICE_TREE,
                        EvidenceFamily.IMAGE_METADATA,
                        new StableCode(recipe),
                        java.util.Set.of(query.factKind()));
        CandidateEvidence evidence =
                new CandidateEvidence(query.factKind(), method, source, location, supports);
        ValueCandidate<T> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(candidate),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.CANDIDATE,
                                        new StableCode("none"),
                                        java.util.Optional.of(provenance))),
                        List.of()));
    }

    /** Returns the device-tree children selected by the view, in overlay application order. */
    public static List<DeviceTreeChild> selectedChildren(DeviceTreeView view) {
        if (view instanceof DeviceTreeView.Base) return List.of(view.baseChild());
        DeviceTreeView.Overlay overlay = (DeviceTreeView.Overlay) view;
        ArrayList<DeviceTreeChild> selected = new ArrayList<>(overlay.overlays().size() + 1);
        selected.add(overlay.baseChild());
        selected.addAll(overlay.overlays());
        return selected;
    }

    /** Extracts the device-tree view carried by a supported query. */
    private static DeviceTreeView deviceTreeView(FactQuery<?> query) {
        if (query instanceof FactQuery.DeviceTreeNode node) return node.view();
        if (query instanceof FactQuery.DeviceTreeProperty property) return property.view();
        if (query instanceof FactQuery.DeviceTreeCompatible compatible) return compatible.view();
        if (query instanceof FactQuery.DeviceTreeMemory memory) return memory.view();
        if (query instanceof FactQuery.DeviceTreeReservedMemory reserved) return reserved.view();
        throw new IllegalArgumentException("not a device-tree query");
    }

    /**
     * Builds an overlay memory fact entry from the composed tree and evidence of its contributing
     * children.
     */
    private static FactEntry<?> overlayStructuredMemoryEntry(
            FactQuery<?> query,
            OverlayComposer.Result composed,
            ViewProvenance.CompositeView provenance,
            List<OverlayChildMaterial> materials,
            IdentityHashMap<DeviceTreeChild, SourceAttempt> childSources,
            IdentityHashMap<DeviceTreeChild, ViewProvenance.SingleSourcePath> childPaths) {
        FdtParser.Tree tree = composed.getTree();
        SourceAttempt source = childSources.get(materials.get(0).child());
        boolean reserved = query instanceof FactQuery.DeviceTreeReservedMemory;
        try {
            List<FdtValues.MemoryNode> nodes =
                    reserved
                            ? FdtValues.INSTANCE.reservedMemoryNodes(tree)
                            : FdtValues.INSTANCE.memoryNodes(tree);
            if (nodes.isEmpty())
                return overlayMiss(
                        query,
                        materials,
                        childSources,
                        provenance,
                        reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent");
            ArrayList<FactValue.DeviceTreeRange> ranges = new ArrayList<>();
            for (FdtValues.MemoryNode node : nodes)
                for (FdtValues.Range range : node.getRanges())
                    ranges.add(
                            new FactValue.DeviceTreeRange(
                                    node.getPath(),
                                    UInt64.fromBits(range.getBase()),
                                    UInt64.fromBits(range.getSize())));
            FactValue value =
                    reserved
                            ? new FactValue.DeviceTreeReservedMemoryValue(ranges)
                            : new FactValue.DeviceTreeMemoryValue(ranges);
            java.util.LinkedHashSet<OverlayComposer.PropertyKey> used =
                    new java.util.LinkedHashSet<>();
            for (FdtValues.MemoryNode node : nodes) {
                used.add(new OverlayComposer.PropertyKey(node.getPath(), "reg"));
                if (!reserved)
                    used.add(new OverlayComposer.PropertyKey(node.getPath(), "device_type"));
                int slash = node.getPath().lastIndexOf('/');
                String parent = slash <= 0 ? "/" : node.getPath().substring(0, slash);
                used.add(new OverlayComposer.PropertyKey(parent, "#address-cells"));
                used.add(new OverlayComposer.PropertyKey(parent, "#size-cells"));
            }
            ArrayList<CandidateEvidence> evidence = new ArrayList<>();
            for (OverlayComposer.PropertyKey key : used) {
                OverlayComposer.PropertyOrigin origin = composed.getOrigins().get(key);
                if (origin == null) continue;
                SourceAttempt leafSource = childSources.get(origin.getChild());
                EvidenceLocation location =
                        new EvidenceLocation.ViewAndLeaf(
                                new EvidenceLocation.ArtifactByteRange(
                                        UInt64.fromBits(origin.getViewOffset()),
                                        UInt64.fromBits(origin.getLength())),
                                new EvidenceLocation.ArtifactByteRange(
                                        UInt64.fromBits(origin.getRootOffset()),
                                        UInt64.fromBits(origin.getLength())),
                                provenance,
                                leafSource);
                evidence.add(
                        new CandidateEvidence(
                                query.factKind(),
                                new EvidenceMethod(
                                        ProviderKind.DEVICE_TREE,
                                        EvidenceFamily.IMAGE_METADATA,
                                        new StableCode(
                                                "device_tree.overlay."
                                                        + origin.getRecipe()
                                                                .name()
                                                                .toLowerCase(
                                                                        java.util.Locale.ROOT)),
                                        java.util.Set.of(query.factKind())),
                                leafSource,
                                location,
                                overlayControlSupports(
                                        query.scope(),
                                        origin.getControls(),
                                        childSources,
                                        childPaths)));
            }
            if (evidence.isEmpty())
                return overlayMiss(
                        query,
                        materials,
                        childSources,
                        provenance,
                        reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent");
            return typedCompositeCandidateEntry(
                    castQuery(query), query.valueClass().cast(value), evidence, source, provenance);
        } catch (FdtValues.Unrepresentable unsupported) {
            StableCode reason = new StableCode(unsupported.getReason());
            return entry(
                    query,
                    new FactResult<>(
                            FactState.UNSUPPORTED,
                            false,
                            List.of(),
                            List.of(
                                    new FactAttempt.FromSource(
                                            query,
                                            source,
                                            FactAttempt.State.UNAVAILABLE,
                                            reason,
                                            java.util.Optional.of(provenance))),
                            List.of()));
        } catch (FdtParser.Malformed malformed) {
            StableCode reason = new StableCode(malformed.getMessage());
            return entry(
                    query,
                    new FactResult<>(
                            FactState.INVALID,
                            false,
                            List.of(),
                            List.of(
                                    new FactAttempt.FromSource(
                                            query,
                                            source,
                                            FactAttempt.State.FAILED,
                                            reason,
                                            java.util.Optional.of(provenance))),
                            List.of(reason)));
        }
    }

    /** Builds a typed candidate entry for a value assembled from multiple source evidence items. */
    private static <T extends FactValue> FactEntry<T> typedCompositeCandidateEntry(
            FactQuery<T> query,
            T value,
            List<CandidateEvidence> evidence,
            SourceAttempt source,
            ViewProvenance.CompositeView provenance) {
        ValueCandidate<T> candidate =
                new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE, true, evidence);
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(candidate),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.CANDIDATE,
                                        new StableCode("none"),
                                        java.util.Optional.of(provenance))),
                        List.of()));
    }

    /**
     * Returns the device-tree view for a supported query, or null when the query is unrelated to
     * device trees.
     */
    public static DeviceTreeView deviceTreeViewOrNull(FactQuery<?> query) {
        return isDeviceTreeQuery(query) ? deviceTreeView(query) : null;
    }

    /** Returns whether a query is handled by the device-tree provider. */
    private static boolean isDeviceTreeQuery(FactQuery<?> query) {
        return query instanceof FactQuery.DeviceTreeNode
                || query instanceof FactQuery.DeviceTreeProperty
                || query instanceof FactQuery.DeviceTreeCompatible
                || query instanceof FactQuery.DeviceTreeMemory
                || query instanceof FactQuery.DeviceTreeReservedMemory;
    }

    /** Returns whether the query requires the complete selected set of device-tree properties. */
    private static boolean requiresAllDeviceTreeProperties(FactQuery<?> query) {
        return query instanceof FactQuery.DeviceTreeMemory
                || query instanceof FactQuery.DeviceTreeReservedMemory;
    }

    /**
     * Returns the property path/name pairs that should be retained while parsing a device-tree
     * query.
     */
    private static java.util.Set<kotlin.Pair<String, String>> selectedPropertiesFor(
            FactQuery<?> query) {
        if (query instanceof FactQuery.DeviceTreeProperty property)
            return java.util.Set.of(new kotlin.Pair<>(property.path(), property.propertyName()));
        if (query instanceof FactQuery.DeviceTreeCompatible compatible)
            return java.util.Set.of(new kotlin.Pair<>(compatible.path(), "compatible"));
        return java.util.Set.of();
    }

    /** Maps a leaf span within a device-tree view to evidence coordinates and source provenance. */
    private static EvidenceLocation leafLocation(
            FdtSpan span,
            long viewOffset,
            int length,
            ViewProvenance.SingleSourcePath path,
            SourceAttempt source) {
        if (span == null) throw new IllegalArgumentException("missing span for candidate evidence");
        long rootOffset = Math.addExact(span.getOffset(), viewOffset);
        return new EvidenceLocation.ViewAndLeaf(
                new EvidenceLocation.ArtifactByteRange(
                        UInt64.fromBits(viewOffset), UInt64.fromBits(length)),
                new EvidenceLocation.ArtifactByteRange(
                        UInt64.fromBits(rootOffset), UInt64.fromBits(length)),
                path,
                source);
    }

    /** Builds an unsupported result for a query that the device-tree provider cannot serve. */
    private static <T extends FactValue> FactEntry<T> unsupportedEntry(FactQuery<T> query) {
        return new FactEntry<>(
                query,
                new FactResult<>(FactState.UNSUPPORTED, false, List.of(), List.of(), List.of()));
    }

    /** Builds a structured-memory fact entry from a parsed tree and its source span. */
    private static FactEntry<?> structuredMemoryEntry(
            FactQuery<?> query,
            FdtParser.Tree tree,
            SourceAttempt source,
            FdtSpan span,
            ViewProvenance.SingleSourcePath provenance,
            boolean reserved) {
        try {
            List<FdtValues.MemoryNode> nodes =
                    reserved
                            ? FdtValues.INSTANCE.reservedMemoryNodes(tree)
                            : FdtValues.INSTANCE.memoryNodes(tree);
            if (nodes.isEmpty())
                return miss(
                        castQuery(query),
                        source,
                        reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent",
                        provenance);
            ArrayList<FactValue.DeviceTreeRange> ranges = new ArrayList<>();
            ArrayList<CandidateEvidence> evidence = new ArrayList<>();
            java.util.LinkedHashSet<kotlin.Pair<String, String>> used =
                    new java.util.LinkedHashSet<>();
            for (FdtValues.MemoryNode node : nodes) {
                used.add(new kotlin.Pair<>(node.getPath(), "reg"));
                if (!reserved) used.add(new kotlin.Pair<>(node.getPath(), "device_type"));
                int slash = node.getPath().lastIndexOf('/');
                String parent = slash <= 0 ? "/" : node.getPath().substring(0, slash);
                for (String cellName : List.of("#address-cells", "#size-cells"))
                    used.add(new kotlin.Pair<>(parent, cellName));
                for (FdtValues.Range range : node.getRanges())
                    ranges.add(
                            new FactValue.DeviceTreeRange(
                                    node.getPath(),
                                    UInt64.fromBits(range.getBase()),
                                    UInt64.fromBits(range.getSize())));
            }
            for (FdtParser.Property property : tree.getProperties()) {
                if (!used.contains(new kotlin.Pair<>(property.getPath(), property.getName())))
                    continue;
                EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.DEVICE_TREE, query);
                evidence.add(
                        new CandidateEvidence(
                                query.factKind(),
                                method,
                                source,
                                leafLocation(
                                        span,
                                        property.getOffset(),
                                        property.getBytes().length,
                                        provenance,
                                        source),
                                List.of()));
            }
            if (evidence.isEmpty())
                return miss(
                        castQuery(query),
                        source,
                        reserved ? "fdt.reserved_memory.absent" : "fdt.memory.absent",
                        provenance);
            FactValue value =
                    reserved
                            ? new FactValue.DeviceTreeReservedMemoryValue(ranges)
                            : new FactValue.DeviceTreeMemoryValue(ranges);
            return typedCandidateEntry(
                    castQuery(query), query.valueClass().cast(value), evidence, source, provenance);
        } catch (FdtValues.Unrepresentable unsupported) {
            StableCode reason = new StableCode(unsupported.getReason());
            return entry(
                    query,
                    new FactResult<>(
                            FactState.UNSUPPORTED,
                            false,
                            List.of(),
                            List.of(
                                    new FactAttempt.FromSource(
                                            query,
                                            source,
                                            FactAttempt.State.UNAVAILABLE,
                                            reason,
                                            java.util.Optional.of(provenance))),
                            List.of()));
        } catch (FdtParser.Malformed malformed) {
            StableCode reason = new StableCode(malformed.getMessage());
            return entry(
                    query,
                    new FactResult<>(
                            FactState.INVALID,
                            false,
                            List.of(),
                            List.of(
                                    new FactAttempt.FromSource(
                                            query,
                                            source,
                                            FactAttempt.State.FAILED,
                                            reason,
                                            java.util.Optional.of(provenance))),
                            List.of(reason)));
        }
    }

    /** Builds a typed candidate entry from candidate evidence tied to one source path. */
    private static <T extends FactValue> FactEntry<T> typedCandidateEntry(
            FactQuery<T> query,
            T value,
            List<CandidateEvidence> evidence,
            SourceAttempt source,
            ViewProvenance.SingleSourcePath provenance) {
        ValueCandidate<T> candidate =
                new ValueCandidate<>(value, VerificationLevel.SINGLE_SOURCE, true, evidence);
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(candidate),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.CANDIDATE,
                                        new StableCode("none"),
                                        java.util.Optional.of(provenance))),
                        List.of()));
    }

    /** Builds a device-tree fact entry from a parsed tree or parse failure. */
    private static FactEntry<?> deviceTreeEntry(
            FactQuery<?> query,
            FdtParser.Tree tree,
            String parseFailure,
            SourceAttempt source,
            FdtSpan span,
            ViewProvenance.SingleSourcePath provenance) {
        if (parseFailure != null) return failedEntry(query, source, parseFailure, provenance);
        if (query instanceof FactQuery.DeviceTreeNode node) {
            FdtParser.Node found =
                    tree.getNodes().stream()
                            .filter(item -> item.getPath().equals(node.path()))
                            .findFirst()
                            .orElse(null);
            if (found == null) return miss(node, source, "fdt.node.absent", provenance);
            return candidate(
                    node,
                    new FactValue.DeviceTreeNodeValue(node.path()),
                    source,
                    leafLocation(span, found.getOffset(), 4, provenance, source),
                    provenance);
        }
        if (query instanceof FactQuery.DeviceTreeMemory memory)
            return structuredMemoryEntry(memory, tree, source, span, provenance, false);
        if (query instanceof FactQuery.DeviceTreeReservedMemory reserved)
            return structuredMemoryEntry(reserved, tree, source, span, provenance, true);
        FdtParser.Property property;
        String path;
        if (query instanceof FactQuery.DeviceTreeProperty exact) {
            path = exact.path();
            property =
                    tree.getProperties().stream()
                            .filter(
                                    item ->
                                            item.getPath().equals(path)
                                                    && item.getName().equals(exact.propertyName()))
                            .findFirst()
                            .orElse(null);
            if (property == null) return miss(exact, source, "fdt.property.absent", provenance);
            return candidate(
                    exact,
                    new FactValue.DeviceTreePropertyValue(
                            path, property.getName(), property.getBytes()),
                    source,
                    leafLocation(
                            span,
                            property.getOffset(),
                            property.getBytes().length,
                            provenance,
                            source),
                    provenance);
        }
        if (query instanceof FactQuery.DeviceTreeCompatible compatible) {
            path = compatible.path();
            property =
                    tree.getProperties().stream()
                            .filter(
                                    item ->
                                            item.getPath().equals(path)
                                                    && item.getName().equals("compatible"))
                            .findFirst()
                            .orElse(null);
            if (property == null)
                return miss(compatible, source, "fdt.compatible.absent", provenance);
            try {
                return candidate(
                        compatible,
                        new FactValue.DeviceTreeCompatibleValue(
                                path, FdtValues.INSTANCE.compatible(property.getBytes())),
                        source,
                        leafLocation(
                                span,
                                property.getOffset(),
                                property.getBytes().length,
                                provenance,
                                source),
                        provenance);
            } catch (FdtParser.Malformed malformed) {
                StableCode reason = new StableCode(malformed.getMessage());
                return new FactEntry<>(
                        compatible,
                        new FactResult<>(
                                FactState.INVALID,
                                false,
                                List.of(),
                                List.of(
                                        new FactAttempt.FromSource(
                                                query,
                                                source,
                                                FactAttempt.State.FAILED,
                                                reason,
                                                java.util.Optional.of(provenance))),
                                List.of(reason)));
            }
        }
        throw new IllegalArgumentException("unsupported raw FDT query");
    }

    /** Builds a failed fact entry while preserving the source and view path. */
    private static <T extends FactValue> FactEntry<T> failedEntry(
            FactQuery<T> query,
            SourceAttempt source,
            String reason,
            ViewProvenance.SingleSourcePath path) {
        StableCode failure = new StableCode(reason);
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.FAILED,
                        false,
                        List.of(),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.FAILED,
                                        failure,
                                        java.util.Optional.of(path))),
                        List.of()));
    }

    /** Builds a no-candidate fact entry while preserving the source and view path. */
    private static <T extends FactValue> FactEntry<T> miss(
            FactQuery<T> query,
            SourceAttempt source,
            String reason,
            ViewProvenance.SingleSourcePath path) {
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.NO_CANDIDATE,
                        true,
                        List.of(),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.MISS,
                                        new StableCode(reason),
                                        java.util.Optional.of(path))),
                        List.of()));
    }

    /** Builds a candidate fact entry with its evidence location and view provenance. */
    private static <T extends FactValue> FactEntry<T> candidate(
            FactQuery<T> query,
            T value,
            SourceAttempt source,
            EvidenceLocation location,
            ViewProvenance.SingleSourcePath path) {
        EvidenceMethod method = EvidenceMethod.forQuery(ProviderKind.DEVICE_TREE, query);
        CandidateEvidence evidence =
                new CandidateEvidence(query.factKind(), method, source, location, List.of());
        ValueCandidate<T> candidate =
                new ValueCandidate<>(
                        value, VerificationLevel.SINGLE_SOURCE, true, List.of(evidence));
        return new FactEntry<>(
                query,
                new FactResult<>(
                        FactState.VALUE,
                        true,
                        List.of(candidate),
                        List.of(
                                new FactAttempt.FromSource(
                                        query,
                                        source,
                                        FactAttempt.State.CANDIDATE,
                                        new StableCode("none"),
                                        java.util.Optional.of(path))),
                        List.of()));
    }

    /** Casts a query to the value type required by the provider's generic entry builders. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static FactEntry<?> entry(FactQuery query, FactResult result) {
        return new FactEntry(query, result);
    }

    /** Returns a query with the requested fact-value type for internal entry construction. */
    @SuppressWarnings("unchecked")
    private static <T extends FactValue> FactQuery<T> castQuery(FactQuery<?> query) {
        return (FactQuery<T>) query;
    }

    /** Groups selected base-view queries that share a fact scope. */
    private static final class PreparedBaseGroup {
        final DeviceTreeView.Base view;
        final DeviceTreeChild child;
        final FactScope scope;
        final ArrayList<FactQuery<?>> queries = new ArrayList<>();

        /** Creates a base-view query group associated with its evidence scope. */
        PreparedBaseGroup(DeviceTreeView.Base view, FactScope scope) {
            this.view = view;
            this.child = view.baseChild();
            this.scope = scope;
        }
    }

    /** Groups selected overlay-view queries that share a fact scope. */
    private static final class PreparedOverlayGroup {
        final DeviceTreeView.Overlay view;
        final FactScope scope;
        final ArrayList<FactQuery<?>> queries = new ArrayList<>();

        /** Creates an overlay-view query group associated with its evidence scope. */
        PreparedOverlayGroup(DeviceTreeView.Overlay view, FactScope scope) {
            this.view = view;
            this.scope = scope;
        }
    }

    /** Associates an overlay child with its prepared blob and loaded composition material. */
    private record PreparedOverlayChild(
            DeviceTreeChild child, FdtBlob blob, OverlayChildMaterial material) {}

    /** Stores the identity and scope used while collecting one physical-layout fact. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private record OverlayChildMaterial(
            DeviceTreeChild child,
            FdtSpan span,
            FdtParser.Tree tree,
            String rootFailure,
            String failure,
            SourceState state) {}
}
