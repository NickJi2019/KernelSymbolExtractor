/*
 * Binds CLI file inputs, prepares kernel resources, invokes the analyzer, and owns
 * prepared-resource cleanup.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.EngineBridge;
import io.github.nickji2019.kernelsymbolextractor.*;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.*;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection;

import java.io.*;
import java.nio.file.Path;
import java.util.*;

/** Coordinates one command-line analysis execution. */
final class CliExecution {
    /** Carries the bound request, completed fact report, and resource-preparation attempts. */
    record Completed(
            RequestDocument.Bound bound, FactReport report, List<ResourceAttempt> preparation) {}

    /**
     * Represents a terminal CLI failure with its phase, stable code, detail, and process status.
     */
    static final class Terminal extends IOException {
        final String phase, code, detail;
        final int exit;

        /** Creates a terminal failure with its phase, stable code, detail, and exit status. */
        Terminal(String phase, String code, String detail, int exit) {
            super(code);
            this.phase = phase;
            this.code = code;
            this.detail = detail;
            this.exit = exit;
        }
    }

    /**
     * Binds input files, prepares resources, analyzes the request, and returns its report and
     * preparation attempts.
     */
    static Completed execute(RequestDocument document, Map<String, Path> paths) throws IOException {
        SnapshotSources.checkpoint();
        var validated = document.validate();
        if (!paths.keySet().equals(validated.sources().keySet()))
            throw JsonDocument.bad("request.source_bindings", "$.sources");
        var mapped = Collections.newSetFromMap(new IdentityHashMap<KernelSource, Boolean>());
        for (var source : document.sources())
            if (source.textImageOffset() != null) mapped.add(validated.sources().get(source.id()));
        var template = PreparedSelection.describe(List.copyOf(validated.sources().values()),
                validated.request(), validated.rules(), mapped);
        var selected = template.selectedOrdinals();
        Set<String> ids = new HashSet<>();
        for (int index : selected) ids.add(document.sources().get(index).id());
        Map<String, Path> capture = new LinkedHashMap<>();
        paths.forEach((id, path) -> { if (ids.contains(id)) capture.put(id, path); });
        SnapshotSources.checkpoint();
        try (SnapshotSources snapshots = capture.isEmpty() ? null : SnapshotSources.capture(capture);
                Prepared owners = new Prepared()) {
            var actual = new LinkedHashMap<>(paths);
            if (snapshots != null) actual.putAll(snapshots.sources());
            var bound = document.bind(actual);
            var selection = template.bind(bound.request(), document.rebindings(bound));
            List<KernelResource> resources = new ArrayList<>();
            List<ResourceAttempt> preparation = new ArrayList<>();
            for (int index : selected) {
                SnapshotSources.checkpoint();
                var source = bound.sources().get(document.sources().get(index).id());
                PreparationOutcome outcome = EngineBridge.prepareSelected(selection, index, source);
                if (outcome instanceof PreparationOutcome.Ready ready) {
                    owners.items.add(ready.resources());
                    resources.addAll(ready.resources().resources());
                    preparation.addAll(selection.collectPreparation(index, ready.resources()));
                } else if (outcome instanceof PreparationOutcome.Cancelled)
                    throw new Terminal("preparation", "call.cancelled", "none", 130);
                else if (outcome instanceof PreparationOutcome.Rejected rejected)
                    throw new Terminal(
                            "preparation",
                            rejected.failure().code().value(),
                            rejected.failure().detailCode().value(),
                            3);
                else {
                    var failed = (PreparationOutcome.Failed) outcome;
                    throw new Terminal(
                            "preparation",
                            failed.failure().code().value(),
                            failed.failure().detailCode().value(),
                            3);
                }
            }
            Map<Arm64Image, UInt64> offsets = new IdentityHashMap<>();
            for (var declaration : document.sources())
                if (declaration.textImageOffset() != null)
                    for (KernelResource resource : resources)
                        if (resource instanceof Arm64Image image
                                && image.origin().root() == bound.sources().get(declaration.id()))
                            offsets.put(image, declaration.textImageOffset());
            Map<DeviceTreeChild, FdtBlob> trees = new LinkedHashMap<>();
            var requestedViews = selection.requestedViews();
            for (DeviceTreeView view : bound.views().values()) {
                if (!requestedViews.contains(view)) continue;
                bindTree(view.baseChild(), resources, trees);
                if (view instanceof DeviceTreeView.Overlay overlay)
                    for (DeviceTreeChild child : overlay.overlays())
                        bindTree(child, resources, trees);
            }
            var outcome = PreparedAnalysisAccess.analyze(
                    selection, bound.rules(), resources, offsets, trees);
            if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> completed)
                return new Completed(bound, completed.report(), List.copyOf(preparation));
            if (outcome instanceof ExtractionOutcome.Cancelled<?>)
                throw new Terminal("analysis", "call.cancelled", "none", 130);
            if (outcome instanceof ExtractionOutcome.Rejected<?> rejected)
                throw new Terminal(
                        "analysis",
                        rejected.failure().code().value(),
                        rejected.failure().detailCode().value(),
                        3);
            var failed = (ExtractionOutcome.Failed<?>) outcome;
            throw new Terminal(
                    "analysis",
                    failed.failure().code().value(),
                    failed.failure().detailCode().value(),
                    3);
        }
    }

    /**
     * Binds one selected device-tree child to a compatible prepared FDT blob or fails the request.
     */
    private static void bindTree(
            DeviceTreeChild child,
            List<KernelResource> resources,
            Map<DeviceTreeChild, FdtBlob> bindings)
            throws Terminal {
        FdtBlob selected = null;
        for (KernelResource resource : resources)
            if (resource instanceof FdtBlob blob
                    && blob.origin().root() == child.input().source()) {
                boolean matches =
                        child.usesElfSpan()
                                ? blob.origin().sourceOffset().equals(child.elfOffset())
                                        && UInt64.fromBits(blob.size()).equals(child.elfTotalSize())
                                : blob.childIndex().isPresent()
                                        && blob.childIndex().getAsInt() == child.childIndex();
                if (matches) {
                    if (selected != null && selected != blob)
                        throw new Terminal("binding", "device_tree.ambiguous_child", "none", 2);
                    selected = blob;
                }
            }
        if (selected != null) bindings.put(child, selected);
    }

    /** Owns prepared kernel resources for one CLI execution. */
    private static final class Prepared implements AutoCloseable {
        final List<PreparedResources> items = new ArrayList<>();

        /** Closes the owned resources and reports aggregated cleanup failures. */
        public void close() throws IOException {
            IOException failure = null;
            for (int i = items.size() - 1; i >= 0; i--)
                try {
                    items.get(i).close();
                } catch (IOException next) {
                    failure = SnapshotSources.add(failure, next);
                }
            if (failure != null) throw new Terminal("cleanup", "resources.close_failed", "none", 3);
        }
    }
}
