package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A member's BTF layout and independently readable initialization state.
 */
public record MemberResult(LayoutMember layout, ReadResult read) {
    public MemberResult {
        ModelSupport.require(layout, "layout");
        ModelSupport.require(read, "read");
    }

    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {
        });
    }

    public sealed interface ReadResult permits Value, Unsupported, Unavailable, Invalid {
    }

    public record Value(InitializedValue value) implements ReadResult {
        public Value {
            ModelSupport.require(value, "value");
        }

        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {
            });
        }
    }

    public record Unsupported(StableCode reason) implements ReadResult {
        public Unsupported {
            ModelSupport.require(reason, "reason");
        }
    }

    public record Unavailable(StableCode reason) implements ReadResult {
        public Unavailable {
            ModelSupport.require(reason, "reason");
        }
    }

    public record Invalid(StableCode reason) implements ReadResult {
        public Invalid {
            ModelSupport.require(reason, "reason");
        }
    }
}
