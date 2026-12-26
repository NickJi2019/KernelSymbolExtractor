/*
 * Pairs a layout member with the outcome of reading that member.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A member's BTF layout and independently readable initialization state.
 *
 * @param layout layout type
 * @param read member read result
 */
public record MemberResult(LayoutMember layout, ReadResult read) {
    /** Validates the layout metadata and read result. */
    public MemberResult {
        ModelSupport.require(layout, "layout");
        ModelSupport.require(read, "read");
    }

    /**
     * Compares member results by their layout and read outcome.
     *
     * @param other object to compare
     * @return whether this value is equal to the specified object
     */
    @Override
    public boolean equals(Object other) {
        return SupportStructure.graphEquals(this, other);
    }

    /**
     * Hashes the layout metadata and read outcome.
     *
     * @return hash code for this value
     */
    @Override
    public int hashCode() {
        return SupportStructure.graphHash(this, () -> {});
    }

    /** Represents a member read as a value, unsupported, unavailable, or invalid. */
    public sealed interface ReadResult permits Value, Unsupported, Unavailable, Invalid {}

    /**
     * Carries the decoded value obtained for a member.
     *
     * @param value represented value
     */
    public record Value(InitializedValue value) implements ReadResult {
        /** Requires a non-null initialized value. */
        public Value {
            ModelSupport.require(value, "value");
        }

        /**
         * Compares member read values by decoded content.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return SupportStructure.graphEquals(this, other);
        }

        /**
         * Hashes the decoded member value.
         *
         * @return hash code for this value
         */
        @Override
        public int hashCode() {
            return SupportStructure.graphHash(this, () -> {});
        }
    }

    /**
     * Reports that a member cannot be decoded for a stated reason.
     *
     * @param reason reason code
     */
    public record Unsupported(StableCode reason) implements ReadResult {
        /** Requires a stable reason code. */
        public Unsupported {
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Reports that a member could not be read for a stated reason.
     *
     * @param reason reason code
     */
    public record Unavailable(StableCode reason) implements ReadResult {
        /** Requires a stable reason code. */
        public Unavailable {
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Reports that a member read was rejected as invalid for a stated reason.
     *
     * @param reason reason code
     */
    public record Invalid(StableCode reason) implements ReadResult {
        /** Requires a stable reason code. */
        public Invalid {
            ModelSupport.require(reason, "reason");
        }
    }
}
