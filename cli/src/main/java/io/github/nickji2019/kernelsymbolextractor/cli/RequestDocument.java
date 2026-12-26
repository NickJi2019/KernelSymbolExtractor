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

import java.io.IOException;
import java.util.*;

/** CLI-owned syntax and bindings; it is not another engine request model. */
record RequestDocument(Map<String, Object> syntax, List<Source> sources) {
    /**
     * Validates the declared sources, code rules, and query identifiers when constructing the
     * document.
     */
    RequestDocument {
        syntax = Collections.unmodifiableMap(new LinkedHashMap<>(syntax));
        sources = List.copyOf(sources);
    }

    /** Declares a named source and the routing metadata needed to build its kernel input. */
    record Source(
            String id,
            SourceKind kind,
            BtfTarget target,
            AddressSpace space,
            UInt64 textImageOffset) {
        /** Routes a bound artifact through this declaration as a kernel source. */
        KernelSource route(ArtifactSource source) {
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
        KernelInput treeInput(ArtifactSource source) {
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
            Map<String, ArtifactSource> artifacts,
            Map<String, DeviceTreeView> views) {
        /** Validates the bound request components and freezes their collections. */
        Bound {
            queryIds = List.copyOf(queryIds);
            sources = Collections.unmodifiableMap(new LinkedHashMap<>(sources));
            artifacts = Collections.unmodifiableMap(new LinkedHashMap<>(artifacts));
            views = Collections.unmodifiableMap(new LinkedHashMap<>(views));
        }

        /** Returns artifact identity to declared source identifier mappings. */
        Map<ArtifactSource, String> sourceIds() {
            var ids = new IdentityHashMap<ArtifactSource, String>();
            artifacts.forEach(
                    (id, source) -> {
                        if (ids.put(source, id) != null)
                            throw JsonDocument.bad("request.aliased_source_binding", "$.sources");
                    });
            return ids;
        }
    }

    /** Validates that request references and bindings are mutually consistent. */
    Bound validate() {
        Map<String, ArtifactSource> placeholders = new LinkedHashMap<>();
        for (Source source : sources) placeholders.put(source.id(), new UnboundSource());
        return bind(placeholders);
    }

    /** Resolves this document's source declarations against the supplied artifacts. */
    Bound bind(Map<String, ArtifactSource> artifacts) {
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
        return RequestCodec.bind(this, artifacts);
    }

    /** Represents a declared artifact source before the corresponding file is bound. */
    private static final class UnboundSource implements ArtifactSource {
        /** Rejects reads until the declared source has been bound to an artifact. */
        @Override
        public ReadLease openRead() throws IOException {
            throw new IOException("source.unbound");
        }
    }
}
