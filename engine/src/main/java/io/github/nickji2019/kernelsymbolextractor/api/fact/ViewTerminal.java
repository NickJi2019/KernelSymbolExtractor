package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Terminal state for one immutable source or composite view.
 */
public sealed interface ViewTerminal permits ViewTerminal.Completed, ViewTerminal.Failed {
    static Completed completed() {
        return new Completed();
    }

    static Failed failed(StableCode reason) {
        return new Failed(reason);
    }

    record Completed() implements ViewTerminal {
    }

    record Failed(StableCode reason) implements ViewTerminal {
        public Failed {
            ModelSupport.require(reason, "reason");
        }
    }
}
