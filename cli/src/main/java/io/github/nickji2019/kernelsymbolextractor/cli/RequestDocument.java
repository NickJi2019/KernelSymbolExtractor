/*
 * Defines the CLI request model and binds its declared sources and queries to runtime artifacts.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.toList;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.*;

import java.nio.file.Path;
import java.util.*;

/** CLI-owned syntax and bindings; it is not another engine request model. */
final class RequestDocument {
    private final Map<String, Object> syntax;
    private final List<Source> sources;
    private final Bound validated;

    Map<String, Object> syntax() { return syntax; }
    List<Source> sources() { return sources; }
    /**
     * Validates the declared sources, code rules, and query identifiers when constructing the
     * document.
     */
    RequestDocument(Map<String, Object> syntax, List<Source> sources) {
        this.syntax = Collections.unmodifiableMap(new LinkedHashMap<>(syntax));
        this.sources = List.copyOf(sources);
        Map<String, Path> placeholders = new LinkedHashMap<>();
        for (Source source : sources) placeholders.put(source.id(), Path.of(""));
        validated = RequestCodec.bind(this, placeholders, null);
    }

    /** Declares a named source and the routing metadata needed to build its kernel input. */
    record Source(
            String id,
            SourceKind kind,
            BtfTarget target,
            AddressSpace space,
            UInt64 textImageOffset) {
        /** Routes a bound artifact through this declaration as a kernel source. */
        KernelSource route(Path source) {
            return switch (kind) {
                case ANDROID_BOOT -> KernelSource.androidBoot(source);
                case ARM64_IMAGE -> KernelSource.arm64Image(source);
                case RAW_BTF -> KernelSource.rawBtf(source, target);
                case SYSFS_BTF_VMLINUX -> KernelSource.sysfsBtf(source, target);
                case SYSTEM_MAP -> KernelSource.systemMap(source);
                case KALLSYMS_TEXT -> KernelSource.kallsymsText(source, space);
                case PROC_KALLSYMS -> KernelSource.procKallsyms(source);
                case ELF_VMLINUX -> KernelSource.elfVmlinux(source);
                case RAW_FDT -> KernelSource.rawFdt(source);
                case VENDOR_BOOT -> KernelSource.vendorBoot(source);
                case DTBO -> KernelSource.dtbo(source);
                case ELF_DEVICE_TREES -> KernelSource.elfWithDeviceTrees(source);
                case IOMEM -> KernelSource.iomem(source);
            };
        }

        /** Creates the device-tree kernel input represented by this source declaration. */
        KernelInput treeInput(KernelSource source) {
            return switch (kind) {
                case RAW_FDT -> KernelInput.rawFdt(source);
                case VENDOR_BOOT -> KernelInput.vendorBoot(source);
                case DTBO -> KernelInput.dtbo(source);
                case ELF_DEVICE_TREES -> KernelInput.elfWithDeviceTrees(source);
                default -> throw JsonDocument.bad("request.tree_source_kind", "$.views");
            };
        }
    }

    /** Contains the validated request and its resolved source, artifact, and view bindings. */
    record Bound(
            AnalysisRequest request,
            CodeRuleSet rules,
            List<String> queryIds,
            Map<String, KernelSource> sources,
            Map<String, DeviceTreeView> views) {
        /** Validates the bound request components and freezes their collections. */
        Bound {
            queryIds = List.copyOf(queryIds);
            sources = Collections.unmodifiableMap(new LinkedHashMap<>(sources));
            views = Collections.unmodifiableMap(new LinkedHashMap<>(views));
        }

        /** Returns artifact identity to declared source identifier mappings. */
        Map<KernelSource, String> sourceIds() {
            var ids = new IdentityHashMap<KernelSource, String>();
            sources.forEach(
                    (id, source) -> {
                        if (ids.put(source, id) != null)
                            throw JsonDocument.bad("request.aliased_source_binding", "$.sources");
                    });
            return ids;
        }
    }

    /** Returns the immutable template validated when this document was constructed. */
    Bound validate() {
        return validated;
    }

    /** Check identities captured by declaration planning before using any rebound resources. */
    Map<DeviceTreeView, DeviceTreeView> rebindings(Bound bound) {
        if (bound.rules() != validated.rules() || !validated.queryIds().equals(bound.queryIds())
                || !validated.views().keySet().equals(bound.views().keySet())
                || !validated.sources().keySet().equals(bound.sources().keySet()))
            throw JsonDocument.bad("request.binding_mismatch", "$");
        for (var entry : validated.sources().entrySet()) {
            var expected = entry.getValue();
            var actual = bound.sources().get(entry.getKey());
            if (actual == expected || actual.kind() != expected.kind()
                    || !actual.btfTarget().equals(expected.btfTarget())
                    || !actual.addressSpace().equals(expected.addressSpace()))
                throw JsonDocument.bad("request.binding_mismatch", "$.sources");
        }
        var views = new IdentityHashMap<DeviceTreeView, DeviceTreeView>();
        if (!validated.views().isEmpty()) {
            var ids = validated.sourceIds();
            for (var entry : validated.views().entrySet()) {
                var before = entry.getValue();
                var after = bound.views().get(entry.getKey());
                checkChild(before.baseChild(), after.baseChild(), ids, bound);
                if (before instanceof DeviceTreeView.Overlay overlay) {
                    if (!(after instanceof DeviceTreeView.Overlay actual)
                            || overlay.overlays().size() != actual.overlays().size())
                        throw JsonDocument.bad("request.binding_mismatch", "$.views");
                    for (int i = 0; i < overlay.overlays().size(); i++)
                        checkChild(overlay.overlays().get(i), actual.overlays().get(i), ids, bound);
                } else if (!(after instanceof DeviceTreeView.Base))
                    throw JsonDocument.bad("request.binding_mismatch", "$.views");
                views.put(before, after);
            }
        }
        var nodes = JsonDocument.array(syntax.get("queries"), "$.queries");
        for (int i = 0; i < validated.queryIds().size(); i++) {
            var before = validated.request().queries().get(i);
            var after = bound.request().queries().get(i);
            if (before == after && !((Map<?, ?>) nodes.get(i)).containsKey("view")) continue;
            var expected = ModelNodes.fields(before);
            var actual = ModelNodes.fields(after);
            var view = views.get(expected.remove("view"));
            if (view == null || view != actual.remove("view") || !expected.equals(actual))
                throw JsonDocument.bad("request.binding_mismatch", "$.queries[" + i + "]");
        }
        return views;
    }

    private static void checkChild(DeviceTreeChild before, DeviceTreeChild after,
            Map<KernelSource, String> ids, Bound bound) {
        if (bound.sources().get(ids.get(before.input().source())) != after.input().source()
                || !Objects.equals(before.childIndex(), after.childIndex())
                || !Objects.equals(before.elfOffset(), after.elfOffset())
                || !Objects.equals(before.elfTotalSize(), after.elfTotalSize()))
            throw JsonDocument.bad("request.binding_mismatch", "$.views");
    }

    /** Resolves this document's source declarations against the supplied artifacts. */
    Bound bind(Map<String, Path> artifacts) {
        if (!artifacts
                .keySet()
                .equals(
                        new LinkedHashSet<>(
                                sources.stream()
                                        .map(Source::id)
                                        .collect(
                                                collectingAndThen(
                                                        toList(), Collections::unmodifiableList)))))
            throw JsonDocument.bad("request.source_bindings", "$.sources");
        return RequestCodec.bind(this, artifacts, validated);
    }

}
