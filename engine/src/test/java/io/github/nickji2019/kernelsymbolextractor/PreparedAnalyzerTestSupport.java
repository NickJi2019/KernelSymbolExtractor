package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Test-only bridge that expresses legacy fixture roots through the public prepared caller path. */
public final class PreparedAnalyzerTestSupport {
    private PreparedAnalyzerTestSupport() {}

    public static PreparationOutcome prepare(KernelInput input) {
        if (input == null) return KernelResources.prepare(null);
        return KernelResources.prepare(source(input));
    }

    public static ExtractionOutcome<CombinedFactReport> analyze(
            AnalysisRequest request, KernelInput... inputs) {
        if (inputs == null) return KernelExtractors.analyzer().analyzePrepared(null, List.of());
        return analyze(request, List.of(inputs), List.of());
    }

    public static ExtractionOutcome<CombinedFactReport> analyze(AnalysisRequest request,
            List<KernelInput> inputs, List<? extends ProviderCall<?>> calls) {
        if (request == null || inputs == null || calls == null)
            return KernelExtractors.analyzer().analyzePrepared(null, List.of());
        List<PreparedResources> owners = new ArrayList<>();
        IdentityHashMap<KernelInput, PreparedResources> byInput = new IdentityHashMap<>();
        Map<InputSelection, PreparedResources> bySelection = new HashMap<>();
        try {
            for (DeviceTreeView view : views(request)) for (DeviceTreeChild child : children(view)) {
                boolean declared = inputs.stream().anyMatch(input -> input == child.input());
                if (!declared) return rejected("device_tree.input_not_declared");
            }
            for (KernelInput input : inputs) {
                if (byInput.containsKey(input)) continue;
                InputSelection selection = InputSelection.of(input);
                PreparedResources existing = bySelection.get(selection);
                if (existing != null) { byInput.put(input, existing); continue; }
                PreparationOutcome preparation = KernelResources.prepare(source(input));
                if (!(preparation instanceof PreparationOutcome.Ready ready))
                    return preparationTerminal(preparation);
                owners.add(ready.resources());
                byInput.put(input, ready.resources());
                bySelection.put(selection, ready.resources());
            }
            List<KernelResource> resources = owners.stream().flatMap(owner -> owner.resources().stream()).toList();
            Map<Arm64Image, UInt64> textOffsets = new IdentityHashMap<>();
            for (KernelInput input : inputs) if (input instanceof KernelInput.AndroidBoot boot) {
                PreparedResources owner = byInput.get(input);
                for (KernelResource resource : owner.resources())
                    if (resource instanceof Arm64Image image) textOffsets.put(image, boot.textImageOffset());
            }
            Map<DeviceTreeChild, FdtBlob> bindings = new IdentityHashMap<>();
            for (DeviceTreeView view : views(request)) {
                for (DeviceTreeChild child : children(view)) {
                    PreparedResources owner = byInput.get(child.input());
                    if (owner == null) continue;
                    for (KernelResource resource : owner.resources()) if (resource instanceof FdtBlob blob
                            && matches(child, blob)) bindings.put(child, blob);
                }
            }
            return KernelExtractors.analyzer().analyzePrepared(request, resources,
                    textOffsets, bindings, calls);
        } finally {
            closeReverse(owners);
        }
    }

    public static ExtractionOutcome<CombinedFactReport> analyze(AnalysisRequest request,
            List<KernelInput> inputs) {
        return analyze(request, inputs, List.of());
    }

    private static KernelSource source(KernelInput input) {
        if (input instanceof KernelInput.AndroidBoot value) return KernelSource.androidBoot(value.source());
        if (input instanceof KernelInput.Arm64Image value) return KernelSource.arm64Image(value.source());
        if (input instanceof KernelInput.Vmlinux value) return KernelSource.elfVmlinux(value.source());
        if (input instanceof KernelInput.RawBtf value) return KernelSource.rawBtf(value.source(), value.target());
        if (input instanceof KernelInput.SysfsBtf value) return KernelSource.sysfsBtf(value.source(), value.target());
        if (input instanceof KernelInput.SystemMap value) return KernelSource.systemMap(value.source());
        if (input instanceof KernelInput.KallsymsText value) return KernelSource.kallsymsText(value.source(), value.space());
        if (input instanceof KernelInput.ProcKallsyms value) return KernelSource.procKallsyms(value.source());
        if (input instanceof KernelInput.RawFdt value) return KernelSource.rawFdt(value.source());
        if (input instanceof KernelInput.VendorBoot value) return KernelSource.vendorBoot(value.source());
        if (input instanceof KernelInput.Dtbo value) return KernelSource.dtbo(value.source());
        if (input instanceof KernelInput.ElfWithDeviceTrees value) return KernelSource.elfWithDeviceTrees(value.source());
        throw new IllegalArgumentException("unsupported test fixture input: " + input);
    }

    private static final class InputSelection {
        private final Class<?> family;
        private final ArtifactSource source;
        private final Object declaration;

        private InputSelection(Class<?> family, ArtifactSource source, Object declaration) {
            this.family = family;
            this.source = source;
            this.declaration = declaration;
        }

        static InputSelection of(KernelInput input) {
            Object declaration = List.of();
            if (input instanceof KernelInput.AndroidBoot value)
                declaration = List.of(value.target(), value.textImageOffset());
            else if (input instanceof KernelInput.Arm64Image value)
                declaration = List.of(value.target());
            else if (input instanceof KernelInput.Vmlinux value)
                declaration = List.of(value.target());
            else if (input instanceof KernelInput.RawBtf value)
                declaration = List.of(value.target());
            else if (input instanceof KernelInput.SysfsBtf value)
                declaration = List.of(value.target());
            else if (input instanceof KernelInput.KallsymsText value)
                declaration = List.of(value.space());
            return new InputSelection(input.getClass(), input.source(), declaration);
        }

        @Override public boolean equals(Object other) {
            return other instanceof InputSelection value && family == value.family
                    && source == value.source && declaration.equals(value.declaration);
        }

        @Override public int hashCode() {
            return 31 * (31 * family.hashCode() + System.identityHashCode(source))
                    + declaration.hashCode();
        }
    }

    private static ExtractionOutcome<CombinedFactReport> preparationTerminal(PreparationOutcome outcome) {
        if (outcome instanceof PreparationOutcome.Cancelled value)
            return new ExtractionOutcome.Cancelled<>(value.reason());
        if (outcome instanceof PreparationOutcome.Rejected value)
            return new ExtractionOutcome.Rejected<>(value.stage(), value.failure());
        if (outcome instanceof PreparationOutcome.Failed value)
            return new ExtractionOutcome.Failed<>(value.stage(), value.failure());
        throw new IllegalArgumentException("unexpected preparation outcome " + outcome);
    }

    private static ExtractionOutcome<CombinedFactReport> rejected(String detailCode) {
        return new ExtractionOutcome.Rejected<>(RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                        "request.invalid"), new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                        detailCode)));
    }

    private static List<DeviceTreeView> views(AnalysisRequest request) {
        List<DeviceTreeView> result = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (query instanceof FactQuery.DeviceTreeNode value) result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeProperty value) result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeCompatible value) result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeMemory value) result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeReservedMemory value) result.add(value.view());
            else if (query instanceof FactQuery.PhysicalRegion value) result.add(value.view());
            else if (query instanceof FactQuery.KernelPhysicalLoad value) result.add(value.view());
            else if (query instanceof FactQuery.KernelPhysicalOffset value) result.add(value.view());
        }
        return result;
    }

    private static List<DeviceTreeChild> children(DeviceTreeView view) {
        List<DeviceTreeChild> result = new ArrayList<>();
        result.add(view.baseChild());
        if (view instanceof DeviceTreeView.Overlay overlay) result.addAll(overlay.overlays());
        return result;
    }

    private static boolean matches(DeviceTreeChild child, FdtBlob blob) {
        if (blob.origin().root() != child.input().source()) return false;
        if (child.usesElfSpan()) return blob.origin().sourceOffset().equals(child.elfOffset());
        return blob.childIndex().isPresent() && blob.childIndex().getAsInt() == child.childIndex();
    }

    private static void closeReverse(List<PreparedResources> owners) {
        IOException failure = null;
        for (int i = owners.size() - 1; i >= 0; i--) try { owners.get(i).close(); }
        catch (IOException closeFailure) {
            if (failure == null) failure = closeFailure; else failure.addSuppressed(closeFailure);
        }
        if (failure != null) throw new IllegalStateException("prepared test owner close failed", failure);
    }
}
