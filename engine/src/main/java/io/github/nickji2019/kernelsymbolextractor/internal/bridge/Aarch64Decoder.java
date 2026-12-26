package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import java.util.List;
import java.util.Objects;

/** Internal semantic boundary. A call owns each decoder and closes it on its owning thread. */
@InternalEngineApi
public interface Aarch64Decoder {
    LiftResult liftWindow(List<Integer> fourWords, long pc);
    CloseResult close();
    @FunctionalInterface interface Factory { OpenResult open(); }
    enum Failure { NATIVE_UNAVAILABLE, VERSION_MISMATCH, OPEN_FAILED, ALLOCATION_FAILED,
        THREAD_VIOLATION, CLOSED, CLEANUP_FAILED, SEMANTIC_CONTRACT, TRANSLATE_FAILED }
    enum SemanticUnknown { UNSUPPORTED_EFFECT, BUDGET_EXHAUSTED, BACKEND_UNAVAILABLE }
    sealed interface OpenResult {
        record Ready(Aarch64Decoder decoder) implements OpenResult {
            public Ready { Objects.requireNonNull(decoder); }
        }
        record Failed(Failure failure) implements OpenResult {
            public Failed { Objects.requireNonNull(failure); }
        }
    }
    sealed interface LiftResult {
        record Lifted(InstructionSemantics semantics) implements LiftResult {
            public Lifted { Objects.requireNonNull(semantics); }
        }
        record Unknown(SemanticUnknown reason) implements LiftResult {
            public Unknown { Objects.requireNonNull(reason); }
        }
        record Failed(Failure failure) implements LiftResult {
            public Failed { Objects.requireNonNull(failure); }
        }
    }
    sealed interface CloseResult {
        record Closed() implements CloseResult {}
        record Failed(Failure failure) implements CloseResult {
            public Failed { Objects.requireNonNull(failure); }
        }
    }
}
