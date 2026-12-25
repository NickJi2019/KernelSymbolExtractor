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
public sealed interface ViewProvenance permits ViewProvenance.SingleSourcePath,
        ViewProvenance.CompositeView {
    ViewTerminal terminal();

    record Conversion(ArtifactConversionOperation operation, UInt64 inputOffset, UInt64 inputLength,
            DetectedFormat outputFormat, UInt64 outputByteCount, CoordinateMapping mapping) {
        public Conversion {
            ModelSupport.require(operation, "operation");
            ModelSupport.require(inputOffset, "inputOffset");
            ModelSupport.require(inputLength, "inputLength");
            ModelSupport.require(outputFormat, "outputFormat");
            ModelSupport.require(outputByteCount, "outputByteCount");
            ModelSupport.require(mapping, "mapping");
            if (inputLength.toBits() == 0) invalid("inputLength");
            if (unsigned(inputOffset).add(unsigned(inputLength)).bitLength() > 64) invalid("inputLength");
            if (mapping instanceof CoordinateMapping.Exact exact
                    && (!exact.inputOffset().equals(inputOffset)
                            || (operation == ArtifactConversionOperation.ELF_BTF_SECTION
                                    || operation == ArtifactConversionOperation.DTBO_ENTRY_SLICE
                                    ? !exact.outputOffset().equals(UInt64.fromBits(0))
                                            || !(exact.length().equals(inputLength)
                                                    || exact.length().equals(outputByteCount)
                                                            && unsigned(exact.length())
                                                                    .compareTo(unsigned(inputLength)) <= 0)
                                    : !exact.length().equals(inputLength)))) invalid("mapping");
            if (mapping instanceof CoordinateMapping.ContainerRangeOnly container
                    && (!container.inputOffset().equals(inputOffset)
                            || !container.inputLength().equals(inputLength))) invalid("mapping");
        }
    }

    record SingleSourcePath(SourceAttempt root, SourceAttempt source, List<Conversion> steps,
            ViewTerminal terminal) implements ViewProvenance {
        public SingleSourcePath(SourceAttempt source, List<Conversion> steps, ViewTerminal terminal) {
            this(source, source, steps, terminal);
        }
        public SingleSourcePath {
            ModelSupport.require(root, "root");
            ModelSupport.require(source, "source");
            steps = ModelSupport.copyList(steps, "steps");
            ModelSupport.require(terminal, "terminal");
        }
    }

    record Contribution(ContributionRole role, ViewProvenance inputProvenance,
            Optional<SourceAttempt> source) {
        public Contribution(ContributionRole role, ViewProvenance inputProvenance) {
            this(role, inputProvenance, sourceOf(inputProvenance));
        }
        public Contribution {
            ModelSupport.require(role, "role");
            ModelSupport.require(inputProvenance, "inputProvenance");
            ModelSupport.require(source, "source");
            Optional<SourceAttempt> expected = sourceOf(inputProvenance);
            if (!sameOptionalReference(expected, source)) invalid("source");
        }
        private static Optional<SourceAttempt> sourceOf(ViewProvenance provenance) {
            ModelSupport.require(provenance, "inputProvenance");
            return provenance instanceof SingleSourcePath path ? Optional.of(path.source()) : Optional.empty();
        }
        private static boolean sameOptionalReference(Optional<SourceAttempt> left,
                Optional<SourceAttempt> right) {
            return left.isPresent() == right.isPresent()
                    && (left.isEmpty() || left.get() == right.get());
        }
    }

    record CompositeView(StableCode operation, List<Contribution> contributions,
            ViewTerminal terminal) implements ViewProvenance {
        public CompositeView {
            ModelSupport.require(operation, "operation");
            contributions = ModelSupport.copyList(contributions, "contributions");
            ModelSupport.require(terminal, "terminal");
            if (contributions.size() < 2 || contributions.get(0).role() != ContributionRole.BASE)
                invalid("contributions");
            for (int index = 1; index < contributions.size(); index++)
                if (contributions.get(index).role() != ContributionRole.OVERLAY) invalid("contributions");
            boolean requiredInputsComplete = contributions.stream().allMatch(item ->
                    item.inputProvenance().terminal() instanceof ViewTerminal.Completed);
            if (terminal instanceof ViewTerminal.Completed && !requiredInputsComplete) invalid("terminal");
            validateAcyclic(contributions);
        }
    }

    private static void validateAcyclic(List<Contribution> contributions) {
        java.util.Set<ViewProvenance> active = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());
        java.util.Set<ViewProvenance> done = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());
        for (Contribution contribution : contributions) visit(contribution.inputProvenance(), active, done);
    }

    private static void visit(ViewProvenance node, java.util.Set<ViewProvenance> active,
            java.util.Set<ViewProvenance> done) {
        if (done.contains(node)) return;
        if (!active.add(node)) invalid("provenance");
        if (node instanceof CompositeView composite)
            for (Contribution contribution : composite.contributions())
                visit(contribution.inputProvenance(), active, done);
        active.remove(node);
        done.add(node);
    }

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    private static java.math.BigInteger unsigned(UInt64 value) {
        return new java.math.BigInteger(value.toUnsignedString());
    }
}
