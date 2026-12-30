package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelEvidenceProvider;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.code.CodeRuleDemand;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ObservationBatch;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint;
import io.github.nickji2019.kernelsymbolextractor.internal.session.TreePropertyObservation;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Immutable operations only. Inputs, borrows and results live in the current call. */
record AnalysisBindings(
        List<Operation> operations,
        KernelEvidenceProvider<StaticDataInput> staticData,
        StaticRead staticRead,
        TreeRead treeRead,
        PhysicalRead physicalRead,
        CodeRead codeRead) {
    AnalysisBindings {
        operations = List.copyOf(operations);
    }

    record Operation(
            KernelEvidenceProvider<KernelResource> provider,
            Function<KernelResource, List<? extends KernelResource>> views,
            boolean deduplicateViews,
            BorrowedRead extract,
            Function<KernelResource, BorrowedRead> repeatedRead,
            OwnedImageRead ownedImageRead) {
        Operation(KernelEvidenceProvider<KernelResource> provider,
                Function<KernelResource, List<? extends KernelResource>> views,
                boolean deduplicateViews, BorrowedRead extract,
                Function<KernelResource, BorrowedRead> repeatedRead) {
            this(provider, views, deduplicateViews, extract, repeatedRead, null);
        }

        Operation(KernelEvidenceProvider<KernelResource> provider,
                Function<KernelResource, List<? extends KernelResource>> views,
                boolean deduplicateViews, BorrowedRead extract) {
            this(provider, views, deduplicateViews, extract, ignored -> extract);
        }
    }

    /** An owned Image can yield independent reports without publishing child resources. */
    @FunctionalInterface
    interface OwnedImageRead {
        void run(AnalysisRequest request, Arm64Image image,
                PreparedResourcesAccess.CallBorrow borrow,
                java.util.function.Consumer<ExtractionOutcome<ProviderReport>> emit);
    }

    @FunctionalInterface
    interface BorrowedRead {
        ExtractionOutcome<ProviderReport> run(
                AnalysisRequest request, KernelResource resource,
                PreparedResourcesAccess.CallBorrow borrow);
    }

    @FunctionalInterface
    interface StaticRead {
        ExtractionOutcome<ProviderReport> run(
                ExtractionRequestSet request, AnalysisRequest typed,
                StaticDataInput.AndroidBootWithFacts input, Arm64Image image,
                PreparedResourcesAccess.CallBorrow borrow);
    }

    @FunctionalInterface
    interface TreeRead {
        List<ObservationBatch> run(
                AnalysisRequest planned, Map<DeviceTreeChild, FdtBlob> bindings,
                PreparedResourcesAccess.CallBorrow borrow, OperationCheckpoint checkpoint,
                List<TreePropertyObservation> selectedProperties, ClassLoader identityLoader);
    }

    @FunctionalInterface
    interface PhysicalRead {
        List<ObservationBatch> run(
                AnalysisRequest planned, List<TreePropertyObservation> selectedProperties,
                OperationCheckpoint checkpoint, ClassLoader identityLoader);
    }

    @FunctionalInterface
    interface CodeRead {
        List<ObservationBatch> run(
                List<CodeRuleDemand> demands, List<KernelResource> resources,
                FactReport dependencies, PreparedResourcesAccess.CallBorrow borrow);
    }
}
