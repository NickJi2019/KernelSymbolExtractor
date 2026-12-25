package io.github.nickji2019.kernelsymbolextractor.api;



public enum FailureStage {
    NATIVE_INTEGRITY,
    NATIVE_INITIALIZATION,
    COORDINATION,
    RECONCILIATION,
    CLEANUP,
    RESOURCE,
    INTERNAL_INVARIANT
}
