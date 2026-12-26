/*
 * Tracks source and conversion provenance for a completed or failed artifact view.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionOperation;
import io.github.nickji2019.kernelsymbolextractor.api.resource.CoordinateMapping;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;

import java.util.List;
import java.util.Optional;

/** Finite immutable lineage for a read-only view over caller sources. */
public sealed interface ViewProvenance
        permits ViewProvenance.SingleSourcePath, ViewProvenance.CompositeView {
    /** Rejects cycles in the provenance contribution graph. */
    private static void validateAcyclic(List<Contribution> contributions) {
        java.util.Set<ViewProvenance> active =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.Set<ViewProvenance> done =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Contribution contribution : contributions)
            visit(contribution.inputProvenance(), active, done);
    }

    /** Performs active and completed set traversal to detect provenance cycles. */
    private static void visit(
            ViewProvenance node,
            java.util.Set<ViewProvenance> active,
            java.util.Set<ViewProvenance> done) {
        if (done.contains(node)) return;
        if (!active.add(node)) invalid("provenance");
        if (node instanceof CompositeView composite)
            for (Contribution contribution : composite.contributions())
                visit(contribution.inputProvenance(), active, done);
        active.remove(node);
        done.add(node);
    }

    /** Throws a model-construction error naming the invalid provenance field. */
    private static void invalid(String field) {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    /** Converts an unsigned 64-bit value to its positive BigInteger representation. */
    private static java.math.BigInteger unsigned(UInt64 value) {
        return new java.math.BigInteger(value.toUnsignedString());
    }

    /**
     * Returns the terminal state of this view's provenance.
     *
     * @return terminal state of the view
     */
    ViewTerminal terminal();

    /**
     * Describes one artifact conversion and the byte-coordinate mapping it produced.
     *
     * @param operation artifact conversion operation
     * @param inputOffset starting byte offset in the input artifact
     * @param inputLength byte length of the input region
     * @param outputFormat format produced by the conversion
     * @param outputByteCount byte count of the converted artifact
     * @param mapping coordinate mapping produced by the conversion
     */
    record Conversion(
            ArtifactConversionOperation operation,
            UInt64 inputOffset,
            UInt64 inputLength,
            DetectedFormat outputFormat,
            UInt64 outputByteCount,
            CoordinateMapping mapping) {
        /** Validates conversion offsets, lengths, formats, output size, and mapping. */
        public Conversion {
            ModelSupport.require(operation, "operation");
            ModelSupport.require(inputOffset, "inputOffset");
            ModelSupport.require(inputLength, "inputLength");
            ModelSupport.require(outputFormat, "outputFormat");
            ModelSupport.require(outputByteCount, "outputByteCount");
            ModelSupport.require(mapping, "mapping");
            if (inputLength.toBits() == 0) invalid("inputLength");
            if (unsigned(inputOffset).add(unsigned(inputLength)).bitLength() > 64)
                invalid("inputLength");
            if (mapping instanceof CoordinateMapping.Exact exact
                    && (!exact.inputOffset().equals(inputOffset)
                            || (operation == ArtifactConversionOperation.ELF_BTF_SECTION
                                            || operation
                                                    == ArtifactConversionOperation.DTBO_ENTRY_SLICE
                                    ? !exact.outputOffset().equals(UInt64.fromBits(0))
                                            || !(exact.length().equals(inputLength)
                                                    || exact.length().equals(outputByteCount)
                                                            && unsigned(exact.length())
                                                                            .compareTo(
                                                                                    unsigned(
                                                                                            inputLength))
                                                                    <= 0)
                                    : !exact.length().equals(inputLength)))) invalid("mapping");
            if (mapping instanceof CoordinateMapping.ContainerRangeOnly container
                    && (!container.inputOffset().equals(inputOffset)
                            || !container.inputLength().equals(inputLength))) invalid("mapping");
        }
    }

    /**
     * Tracks the root and current source through a sequence of conversions to a terminal view.
     *
     * @param root root source attempt
     * @param source current source attempt represented by the path
     * @param steps conversion steps from the root source to this source
     * @param terminal terminal state of the view
     */
    record SingleSourcePath(
            SourceAttempt root, SourceAttempt source, List<Conversion> steps, ViewTerminal terminal)
            implements ViewProvenance {
        /**
         * Creates a single-source path whose root is the given source.
         *
         * @param source source attempt used as both root and current source
         * @param steps conversion steps from the root source to this source
         * @param terminal terminal state of the view
         */
        public SingleSourcePath(
                SourceAttempt source, List<Conversion> steps, ViewTerminal terminal) {
            this(source, source, steps, terminal);
        }

        /** Validates the source chain, conversion continuity, and terminal state. */
        public SingleSourcePath {
            ModelSupport.require(root, "root");
            ModelSupport.require(source, "source");
            steps = ModelSupport.copyList(steps, "steps");
            ModelSupport.require(terminal, "terminal");
        }
    }

    /**
     * Connects a composite-view contribution to its input provenance and optional source.
     *
     * @param role role of this contribution in the composite view
     * @param inputProvenance provenance of the input view
     * @param source source attempt of the input view, when it has a single source
     */
    record Contribution(
            ContributionRole role, ViewProvenance inputProvenance, Optional<SourceAttempt> source) {
        /**
         * Creates a contribution and derives its source from the input provenance.
         *
         * @param role role of this contribution in the composite view
         * @param inputProvenance provenance of the input view
         */
        public Contribution(ContributionRole role, ViewProvenance inputProvenance) {
            this(role, inputProvenance, sourceOf(inputProvenance));
        }

        /** Validates role, input provenance, and any explicit source reference. */
        public Contribution {
            ModelSupport.require(role, "role");
            ModelSupport.require(inputProvenance, "inputProvenance");
            ModelSupport.require(source, "source");
            Optional<SourceAttempt> expected = sourceOf(inputProvenance);
            if (!sameOptionalReference(expected, source)) invalid("source");
        }

        /** Returns the source attempt associated with a provenance node when one exists. */
        private static Optional<SourceAttempt> sourceOf(ViewProvenance provenance) {
            ModelSupport.require(provenance, "inputProvenance");
            return provenance instanceof SingleSourcePath path
                    ? Optional.of(path.source())
                    : Optional.empty();
        }

        /** Compares optional source references by object identity. */
        private static boolean sameOptionalReference(
                Optional<SourceAttempt> left, Optional<SourceAttempt> right) {
            return left.isPresent() == right.isPresent()
                    && (left.isEmpty() || left.get() == right.get());
        }
    }

    /**
     * Describes a composite artifact view assembled from ordered contributions.
     *
     * @param operation stable code identifying the composite operation
     * @param contributions contributions that form the composite view
     * @param terminal terminal state of the view
     */
    record CompositeView(
            StableCode operation, List<Contribution> contributions, ViewTerminal terminal)
            implements ViewProvenance {
        /**
         * Validates the operation, contribution list, and terminal state and rejects provenance
         * cycles.
         */
        public CompositeView {
            ModelSupport.require(operation, "operation");
            contributions = ModelSupport.copyList(contributions, "contributions");
            ModelSupport.require(terminal, "terminal");
            if (contributions.size() < 2 || contributions.get(0).role() != ContributionRole.BASE)
                invalid("contributions");
            for (int index = 1; index < contributions.size(); index++)
                if (contributions.get(index).role() != ContributionRole.OVERLAY)
                    invalid("contributions");
            boolean requiredInputsComplete =
                    contributions.stream()
                            .allMatch(
                                    item ->
                                            item.inputProvenance().terminal()
                                                    instanceof ViewTerminal.Completed);
            if (terminal instanceof ViewTerminal.Completed && !requiredInputsComplete)
                invalid("terminal");
            validateAcyclic(contributions);
        }
    }
}
