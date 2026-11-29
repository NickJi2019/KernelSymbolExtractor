package io.github.nickji2019.kernelsymbolextractor.api;

/** Whether a fact was requested, and its complete candidate result if so. */
public sealed interface FactLookup<T extends FactValue> permits FactLookup.NotRequested, CandidateResult {
    record NotRequested<T extends FactValue>() implements FactLookup<T> {}
}
