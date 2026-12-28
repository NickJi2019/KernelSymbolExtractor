/*
 * Supplies preparation and analysis helpers for prepared analyzer tests.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionFailure;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.RejectionStage;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;

import java.io.IOException;
import java.util.*;

/** Test-only bridge that expresses legacy fixture roots through the public prepared caller path. */
public final class PreparedAnalyzerTestSupport {
    /** Prevents construction of this test support utility. */
    private PreparedAnalyzerTestSupport() {}

    /** Prepares one kernel input and returns its preparation outcome. */
    public static PreparationOutcome prepare(KernelInput input) {
        if (input == null) return KernelResources.prepare(null);
        return KernelResources.prepare(source(input));
    }

    /** Prepares the supplied inputs and analyzes them with the standard calls. */
    public static ExtractionOutcome<CombinedFactReport> analyze(
            AnalysisRequest request, KernelInput... inputs) {
        if (inputs == null) return KernelExtractors.analyzer().analyzePrepared(null, List.of());
        return analyze(request, List.of(inputs), List.of());
    }

    /** Runs analysis using the supplied provider calls and inputs. */
    public static ExtractionOutcome<CombinedFactReport> analyze(
            AnalysisRequest request,
            List<KernelInput> inputs,
            List<? extends ProviderCall<?>> calls) {
        if (request == null || inputs == null || calls == null)
            return KernelExtractors.analyzer().analyzePrepared(null, List.of());
        List<PreparedResources> owners = new ArrayList<>();
        IdentityHashMap<KernelInput, PreparedResources> byInput = new IdentityHashMap<>();
        Map<InputSelection, PreparedResources> bySelection = new HashMap<>();
        try {
            for (DeviceTreeView view : views(request))
                for (DeviceTreeChild child : children(view)) {
                    boolean declared = inputs.stream().anyMatch(input -> input == child.input());
                    if (!declared) return rejected("device_tree.input_not_declared");
                }
            for (KernelInput input : inputs) {
                if (byInput.containsKey(input)) continue;
                InputSelection selection = InputSelection.of(input);
                PreparedResources existing = bySelection.get(selection);
                if (existing != null) {
                    byInput.put(input, existing);
                    continue;
                }
                PreparationOutcome preparation = KernelResources.prepare(source(input));
                if (!(preparation instanceof PreparationOutcome.Ready ready))
                    return preparationTerminal(preparation);
                owners.add(ready.resources());
                byInput.put(input, ready.resources());
                bySelection.put(selection, ready.resources());
            }
            List<KernelResource> resources =
                    owners.stream().flatMap(owner -> owner.resources().stream()).toList();
            Map<Arm64Image, UInt64> textOffsets = new IdentityHashMap<>();
            for (KernelInput input : inputs)
                if (input instanceof KernelInput.AndroidBoot boot) {
                    PreparedResources owner = byInput.get(input);
                    for (KernelResource resource : owner.resources())
                        if (resource instanceof Arm64Image image)
                            textOffsets.put(image, boot.textImageOffset());
                }
            Map<DeviceTreeChild, FdtBlob> bindings = new IdentityHashMap<>();
            for (DeviceTreeView view : views(request)) {
                for (DeviceTreeChild child : children(view)) {
                    PreparedResources owner = byInput.get(child.input());
                    if (owner == null) continue;
                    for (KernelResource resource : owner.resources())
                        if (resource instanceof FdtBlob blob && matches(child, blob))
                            bindings.put(child, blob);
                }
            }
            return KernelExtractors.analyzer()
                    .analyzePrepared(request, resources, textOffsets, bindings, calls);
        } finally {
            closeReverse(owners);
        }
    }

    /** Runs analysis using the standard provider calls. */
    public static ExtractionOutcome<CombinedFactReport> analyze(
            AnalysisRequest request, List<KernelInput> inputs) {
        return analyze(request, inputs, List.of());
    }

    /** Creates a kernel source corresponding to the input variant. */
    private static KernelSource source(KernelInput input) {
        if (input instanceof KernelInput.AndroidBoot value)
            return TestSources.androidBoot(value.source());
        if (input instanceof KernelInput.Arm64Image value)
            return TestSources.arm64Image(value.source());
        if (input instanceof KernelInput.Vmlinux value)
            return TestSources.elfVmlinux(value.source());
        if (input instanceof KernelInput.RawBtf value)
            return TestSources.rawBtf(value.source(), value.target());
        if (input instanceof KernelInput.SysfsBtf value)
            return TestSources.sysfsBtf(value.source(), value.target());
        if (input instanceof KernelInput.SystemMap value)
            return TestSources.systemMap(value.source());
        if (input instanceof KernelInput.KallsymsText value)
            return TestSources.kallsymsText(value.source(), value.space());
        if (input instanceof KernelInput.ProcKallsyms value)
            return TestSources.procKallsyms(value.source());
        if (input instanceof KernelInput.RawFdt value) return TestSources.rawFdt(value.source());
        if (input instanceof KernelInput.VendorBoot value)
            return TestSources.vendorBoot(value.source());
        if (input instanceof KernelInput.Dtbo value) return TestSources.dtbo(value.source());
        if (input instanceof KernelInput.ElfWithDeviceTrees value)
            return TestSources.elfWithDeviceTrees(value.source());
        throw new IllegalArgumentException("unsupported test fixture input: " + input);
    }

    /** Converts a preparation terminal into an analysis outcome. */
    private static ExtractionOutcome<CombinedFactReport> preparationTerminal(
            PreparationOutcome outcome) {
        if (outcome instanceof PreparationOutcome.Cancelled value)
            return new ExtractionOutcome.Cancelled<>(value.reason());
        if (outcome instanceof PreparationOutcome.Rejected value)
            return new ExtractionOutcome.Rejected<>(value.stage(), value.failure());
        if (outcome instanceof PreparationOutcome.Failed value)
            return new ExtractionOutcome.Failed<>(value.stage(), value.failure());
        throw new IllegalArgumentException("unexpected preparation outcome " + outcome);
    }

    /** Builds a rejected outcome with the supplied detail code. */
    private static ExtractionOutcome<CombinedFactReport> rejected(String detailCode) {
        return new ExtractionOutcome.Rejected<>(
                RejectionStage.REQUEST_VALIDATION,
                new ExtractionFailure(
                        new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                "request.invalid"),
                        new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode(
                                detailCode)));
    }

    /** Returns the device tree views requested by the analysis. */
    private static List<DeviceTreeView> views(AnalysisRequest request) {
        List<DeviceTreeView> result = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            if (query instanceof FactQuery.DeviceTreeNode value) result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeProperty value) result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeCompatible value)
                result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeMemory value) result.add(value.view());
            else if (query instanceof FactQuery.DeviceTreeReservedMemory value)
                result.add(value.view());
            else if (query instanceof FactQuery.PhysicalRegion value) result.add(value.view());
            else if (query instanceof FactQuery.KernelPhysicalLoad value) result.add(value.view());
            else if (query instanceof FactQuery.KernelPhysicalOffset value)
                result.add(value.view());
        }
        return result;
    }

    /** Returns the children exposed by a device tree view. */
    private static List<DeviceTreeChild> children(DeviceTreeView view) {
        List<DeviceTreeChild> result = new ArrayList<>();
        result.add(view.baseChild());
        if (view instanceof DeviceTreeView.Overlay overlay) result.addAll(overlay.overlays());
        return result;
    }

    /** Checks whether a child corresponds to the supplied FDT blob. */
    private static boolean matches(DeviceTreeChild child, FdtBlob blob) {
        if (blob.origin().root() != child.input().source()) return false;
        if (child.usesElfSpan()) return blob.origin().sourceOffset().equals(child.elfOffset());
        return blob.childIndex().isPresent() && blob.childIndex().getAsInt() == child.childIndex();
    }

    /** Closes prepared owners in reverse acquisition order. */
    private static void closeReverse(List<PreparedResources> owners) {
        IOException failure = null;
        for (int i = owners.size() - 1; i >= 0; i--)
            try {
                owners.get(i).close();
            } catch (IOException closeFailure) {
                if (failure == null) failure = closeFailure;
                else failure.addSuppressed(closeFailure);
            }
        if (failure != null)
            throw new IllegalStateException("prepared test owner close failed", failure);
    }

    /** Captures the input family, source, and declaration used for deduplication. */
    private record InputSelection(Class<?> family, KernelSource source, Object declaration) {

        /** Creates a comparable selection key from a kernel input. */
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

        /** Compares this selection key with another object. */
        @Override
        public boolean equals(Object other) {
            return other instanceof InputSelection value
                    && family == value.family
                    && source == value.source
                    && declaration.equals(value.declaration);
        }

        /** Computes the selection key hash code from its identity fields. */
        @Override
        public int hashCode() {
            return 31 * (31 * family.hashCode() + System.identityHashCode(source))
                    + declaration.hashCode();
        }
    }
}
