/*
 * Defines the decoder lifecycle and results used to lift ARM64 instruction windows.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;

import java.util.List;
import java.util.Objects;

/** Internal semantic boundary. A call owns each decoder and closes it on its owning thread. */
@InternalEngineApi
public interface Aarch64Decoder {
    /**
     * Lifts four ARM64 instruction words at the supplied program counter into semantics or a typed
     * outcome.
     */
    LiftResult liftWindow(List<Integer> fourWords, long pc);

    /** Closes the decoder and reports whether cleanup succeeded. */
    CloseResult close();

    /** Creates ARM64 decoder instances that can be opened, used and closed. */
    @FunctionalInterface
    interface Factory {
        /** Opens a decoder and returns either a ready instance or a typed failure. */
        OpenResult open();
    }

    /** Identifies failures while creating, using or closing an ARM64 decoder. */
    enum Failure {
        NATIVE_UNAVAILABLE,
        VERSION_MISMATCH,
        OPEN_FAILED,
        ALLOCATION_FAILED,
        THREAD_VIOLATION,
        CLOSED,
        CLEANUP_FAILED,
        SEMANTIC_CONTRACT,
        TRANSLATE_FAILED
    }

    /** Identifies why instruction semantics could not be represented. */
    enum SemanticUnknown {
        UNSUPPORTED_EFFECT,
        BUDGET_EXHAUSTED,
        BACKEND_UNAVAILABLE
    }

    /** Represents the outcome of opening a decoder. */
    sealed interface OpenResult {
        /** Carries an initialized decoder after a successful open. */
        record Ready(Aarch64Decoder decoder) implements OpenResult {
            /** Requires and stores a decoder instance. */
            public Ready {
                Objects.requireNonNull(decoder);
            }
        }

        /** Carries the reason a decoder could not be opened. */
        record Failed(Failure failure) implements OpenResult {
            /** Validates and stores the open failure category. */
            public Failed {
                Objects.requireNonNull(failure);
            }
        }
    }

    /** Represents the outcome of lifting an instruction window. */
    sealed interface LiftResult {
        /** Carries the semantics successfully produced for an instruction window. */
        record Lifted(InstructionSemantics semantics) implements LiftResult {
            /** Requires and stores the lifted instruction semantics. */
            public Lifted {
                Objects.requireNonNull(semantics);
            }
        }

        /** Carries the reason a lifted instruction has unknown semantics. */
        record Unknown(SemanticUnknown reason) implements LiftResult {
            /** Validates and stores the semantic-unknown category. */
            public Unknown {
                Objects.requireNonNull(reason);
            }
        }

        /** Carries the reason instruction lifting failed. */
        record Failed(Failure failure) implements LiftResult {
            /** Validates and stores the lifting failure category. */
            public Failed {
                Objects.requireNonNull(failure);
            }
        }
    }

    /** Represents the outcome of closing a decoder. */
    sealed interface CloseResult {
        /** Indicates that decoder cleanup completed successfully. */
        record Closed() implements CloseResult {}

        /** Carries the reason decoder cleanup failed. */
        record Failed(Failure failure) implements CloseResult {
            /** Validates and stores the close failure category. */
            public Failed {
                Objects.requireNonNull(failure);
            }
        }
    }
}
