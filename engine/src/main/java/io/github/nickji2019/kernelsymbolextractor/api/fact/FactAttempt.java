/*
 * Describes whether a query was evaluated from a source, provider, or no input.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Optional;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;

/** One typed query's relationship to an attempted provider call or source. */
public sealed interface FactAttempt
        permits FactAttempt.FromSource, FactAttempt.FromProvider, FactAttempt.NoInput {
    /** Rejects inconsistent query, state, reason, or provenance combinations. */
    private static void invalid() {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "attempt");
    }

    /**
     * Returns the query associated with this attempt.
     *
     * @return fact query associated with the attempt
     */
    FactQuery<?> query();

    /**
     * Returns the state reached by this attempt.
     *
     * @return attempt state
     */
    State state();

    /**
     * Returns the stable reason for a non-value attempt, when present.
     *
     * @return stable reason code
     */
    StableCode reason();

    /** Identifies the result states recorded for an attempted query. */
    enum State {
        /** The attempt produced a candidate value for the query. */
        CANDIDATE,
        /** The source or provider did not produce a candidate for the query. */
        MISS,
        /** The selected provider or source cannot perform the requested query. */
        UNAVAILABLE,
        /** The attempt ended in failure. */
        FAILED,
        /** The attempt was skipped by the extraction process. */
        SKIPPED,
        /** No suitable input was available for the attempt. */
        NO_INPUT
    }

    /**
     * Records a fact attempt tied to a source and optional view or code-rule provenance.
     *
     * @param query fact query to evaluate
     * @param source source attempt that produced the fact
     * @param state state value
     * @param reason reason code
     * @param viewProvenance view provenance
     * @param codeRule code rule observation
     */
    record FromSource(
            FactQuery<?> query,
            SourceAttempt source,
            State state,
            StableCode reason,
            Optional<ViewProvenance> viewProvenance,
            Optional<CodeRuleObservation> codeRule)
            implements FactAttempt {
        /**
         * Creates a source-backed attempt without view or code-rule details.
         *
         * @param query fact query to evaluate
         * @param source source attempt for the input artifact
         * @param state state value
         * @param reason reason code
         */
        public FromSource(
                FactQuery<?> query, SourceAttempt source, State state, StableCode reason) {
            this(query, source, state, reason, Optional.empty(), Optional.empty());
        }

        /**
         * Creates a source-backed attempt with optional view provenance.
         *
         * @param query fact query to evaluate
         * @param source source attempt for the input artifact
         * @param state state value
         * @param reason reason code
         * @param viewProvenance view provenance
         */
        public FromSource(
                FactQuery<?> query,
                SourceAttempt source,
                State state,
                StableCode reason,
                Optional<ViewProvenance> viewProvenance) {
            this(query, source, state, reason, viewProvenance, Optional.empty());
        }

        /**
         * Validates source identity and consistency of optional provenance with the attempt state.
         */
        public FromSource {
            ModelSupport.require(query, "query");
            ModelSupport.require(source, "source");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            ModelSupport.require(viewProvenance, "viewProvenance");
            ModelSupport.require(codeRule, "codeRule");
            if (codeRule.isPresent()
                    && (source.providerAttempt().kind() != ProviderKind.ARM64_DISASSEMBLY
                            || !codeRule.get().rule().target().matches(query))) invalid();
            if (state == State.NO_INPUT || !query.scope().equals(source.scope())) invalid();
            if (viewProvenance.isPresent() && !containsSource(viewProvenance.get(), source))
                invalid();
        }

        /** Checks whether view provenance includes the attempt's source. */
        private static boolean containsSource(ViewProvenance provenance, SourceAttempt source) {
            if (provenance instanceof ViewProvenance.SingleSourcePath path)
                return path.source() == source;
            for (ViewProvenance.Contribution contribution :
                    ((ViewProvenance.CompositeView) provenance).contributions())
                if (contribution.source().orElse(null) == source
                        || containsSource(contribution.inputProvenance(), source)) return true;
            return false;
        }
    }

    /**
     * Records a fact attempt tied directly to a provider attempt.
     *
     * @param query fact query to evaluate
     * @param provider provider attempt
     * @param state state value
     * @param reason reason code
     * @param codeRule code rule observation
     */
    record FromProvider(
            FactQuery<?> query,
            ProviderAttempt provider,
            State state,
            StableCode reason,
            Optional<CodeRuleObservation> codeRule)
            implements FactAttempt {
        /**
         * Creates a provider-backed attempt without code-rule details.
         *
         * @param query fact query to evaluate
         * @param provider provider attempt
         * @param state state value
         * @param reason reason code
         */
        public FromProvider(
                FactQuery<?> query, ProviderAttempt provider, State state, StableCode reason) {
            this(query, provider, state, reason, Optional.empty());
        }

        /** Validates provider identity and consistency of optional code-rule evidence. */
        public FromProvider {
            ModelSupport.require(query, "query");
            ModelSupport.require(provider, "provider");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            ModelSupport.require(codeRule, "codeRule");
            if (codeRule.isPresent()
                    && (provider.kind() != ProviderKind.ARM64_DISASSEMBLY
                            || !codeRule.get().rule().target().matches(query))) invalid();
            if (state == State.NO_INPUT) invalid();
        }
    }

    /**
     * Records that a query had no usable input and the reason it could not be attempted.
     *
     * @param query fact query to evaluate
     * @param reason reason code
     */
    record NoInput(FactQuery<?> query, StableCode reason) implements FactAttempt {
        /** Requires a query and stable reason. */
        public NoInput {
            ModelSupport.require(query, "query");
            ModelSupport.require(reason, "reason");
        }

        /**
         * Reports the no-input state for this attempt.
         *
         * @return state of this attempt
         */
        @Override
        public State state() {
            return State.NO_INPUT;
        }
    }
}
