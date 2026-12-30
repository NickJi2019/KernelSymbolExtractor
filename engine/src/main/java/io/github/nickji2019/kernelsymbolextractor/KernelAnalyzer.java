/*
 * Coordinates prepared resource analysis and merges provider results into one fact report.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.PreparedSelection;

import java.util.*;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;


/** Blocking coordination of caller-selected providers with one final fact projection. */
public final class KernelAnalyzer {
    private final AnalysisCoordinator coordinator;

    /** Creates an analyzer with no code rules; callers supply rules explicitly. */
    public KernelAnalyzer() {
        this(new CodeRuleSet(List.of()));
    }

    /** Creates an analyzer using the supplied code rules. */
    KernelAnalyzer(CodeRuleSet codeRules) {
        this(codeRules, KernelExtractors.preparedBindings());
    }

    KernelAnalyzer(CodeRuleSet codeRules, AnalysisBindings bindings) {
        coordinator = new AnalysisCoordinator(codeRules, bindings, KernelAnalyzer.class.getClassLoader());
    }

    /**
     * Analyzes caller-selected prepared resources without reopening their source roots. The caller
     * retains ownership of every resource and its PreparedResources owner.
     *
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request, List<? extends KernelResource> resources) {
        return analyzePrepared(request, resources, Map.of(), Map.of(), List.of());
    }

    /**
     * Runs explicit external calls before borrowing selected prepared BTF and Symbol resources.
     *
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @param externalCalls explicitly selected external provider calls
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(request, resources, Map.of(), Map.of(), externalCalls);
    }

    /**
     * Runs prepared BTF, Symbol, and mapped Image StaticData phases under one call borrow. Image
     * mappings are keyed by the selected {@link Arm64Image} object identity. The caller retains
     * ownership of every resource and its PreparedResources owner.
     *
     * @param request caller query set
     * @param resources selected prepared views in observation order
     * @param textImageOffsets byte offsets of {@code _text} in the selected Images
     * @param externalCalls explicitly selected external provider calls
     * @return one final report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(request, resources, textImageOffsets, Map.of(), externalCalls);
    }

    /**
     * Runs prepared BTF, Symbol, typed DeviceTree and mapped StaticData under one call borrow.
     * DeviceTree selectors remain detached from resource ownership; each selected FDT child must be
     * explicitly associated with its still-open prepared blob in {@code deviceTreeBindings}.
     *
     * @param request caller query set
     * @param resources caller-selected BTF, Symbol, and Image views
     * @param textImageOffsets byte offsets of {@code _text} for selected Images
     * @param deviceTreeBindings selector-to-blob associations for selected FDT children
     * @param externalCalls explicitly selected external provider calls
     * @return one final caller-only report or a terminal failure
     */
    public ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls) {
        return analyzePrepared(
                request, resources, textImageOffsets, deviceTreeBindings, externalCalls, List.of());
    }

    /**
     * Analyzes prepared resources, binds image and device-tree metadata, and combines their
     * provider facts.
     */
    ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls,
            List<ResourceAttempt> emptyRootAttempts) {
        return analyzePrepared(request, resources, textImageOffsets, deviceTreeBindings,
                externalCalls, emptyRootAttempts, null, null);
    }

    /** High-level task coordination; explicit prepared callers retain their serial contract. */
    ExtractionOutcome<CombinedFactReport> analyzePrepared(
            AnalysisRequest request,
            List<? extends KernelResource> resources,
            Map<Arm64Image, UInt64> textImageOffsets,
            Map<DeviceTreeChild, FdtBlob> deviceTreeBindings,
            List<? extends ProviderCall<?>> externalCalls,
            List<ResourceAttempt> emptyRootAttempts,
            ExtractionExecution execution,
            PreparedSelection ownedPlan) {
        return coordinator.analyzePrepared(request, resources, textImageOffsets, deviceTreeBindings,
                externalCalls, emptyRootAttempts, execution, ownedPlan);
    }
}
