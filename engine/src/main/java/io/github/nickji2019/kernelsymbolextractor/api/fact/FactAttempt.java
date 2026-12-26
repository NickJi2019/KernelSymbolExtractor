package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

import java.util.Optional;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleObservation;

/**
 * One typed query's relationship to an attempted provider call or source.
 */
public sealed interface FactAttempt permits FactAttempt.FromSource,
        FactAttempt.FromProvider, FactAttempt.NoInput {
    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "attempt");
    }

    FactQuery<?> query();

    State state();

    StableCode reason();

    enum State {CANDIDATE, MISS, UNAVAILABLE, FAILED, SKIPPED, NO_INPUT}

    record FromSource(FactQuery<?> query, SourceAttempt source, State state,
                      StableCode reason, Optional<ViewProvenance> viewProvenance,
                      Optional<CodeRuleObservation> codeRule) implements FactAttempt {
        public FromSource(FactQuery<?> query, SourceAttempt source, State state, StableCode reason) {
            this(query, source, state, reason, Optional.empty(),Optional.empty());
        }
        public FromSource(FactQuery<?> query, SourceAttempt source, State state, StableCode reason,
                          Optional<ViewProvenance> viewProvenance) {
            this(query,source,state,reason,viewProvenance,Optional.empty());
        }

        public FromSource {
            ModelSupport.require(query, "query");
            ModelSupport.require(source, "source");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            ModelSupport.require(viewProvenance, "viewProvenance");
            ModelSupport.require(codeRule,"codeRule");
            if(codeRule.isPresent() && (source.providerAttempt().kind()!=ProviderKind.ARM64_DISASSEMBLY
                    || !codeRule.get().rule().target().matches(query))) invalid();
            if (state == State.NO_INPUT || !query.scope().equals(source.scope())) invalid();
            if (viewProvenance.isPresent() && !containsSource(viewProvenance.get(), source)) invalid();
        }

        private static boolean containsSource(ViewProvenance provenance, SourceAttempt source) {
            if (provenance instanceof ViewProvenance.SingleSourcePath path)
                return path.source() == source;
            for (ViewProvenance.Contribution contribution :
                    ((ViewProvenance.CompositeView) provenance).contributions())
                if (contribution.source().orElse(null) == source || containsSource(
                        contribution.inputProvenance(), source)) return true;
            return false;
        }
    }

    record FromProvider(FactQuery<?> query, ProviderAttempt provider, State state,
                        StableCode reason, Optional<CodeRuleObservation> codeRule) implements FactAttempt {
        public FromProvider(FactQuery<?> query, ProviderAttempt provider, State state, StableCode reason) {
            this(query,provider,state,reason,Optional.empty());
        }
        public FromProvider {
            ModelSupport.require(query, "query");
            ModelSupport.require(provider, "provider");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            ModelSupport.require(codeRule,"codeRule");
            if(codeRule.isPresent() && (provider.kind()!=ProviderKind.ARM64_DISASSEMBLY
                    || !codeRule.get().rule().target().matches(query))) invalid();
            if (state == State.NO_INPUT) invalid();
        }
    }

    record NoInput(FactQuery<?> query, StableCode reason) implements FactAttempt {
        public NoInput {
            ModelSupport.require(query, "query");
            ModelSupport.require(reason, "reason");
        }

        @Override
        public State state() {
            return State.NO_INPUT;
        }
    }
}
