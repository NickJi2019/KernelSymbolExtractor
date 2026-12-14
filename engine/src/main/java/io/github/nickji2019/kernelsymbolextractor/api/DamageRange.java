package io.github.nickji2019.kernelsymbolextractor.api;

/** A checked or unknown half-open range bound to finalized source evidence. */
public record DamageRange(CheckedInterval logicalRange, EvidenceLocation sourceLocation) {
    public DamageRange {
        ModelSupport.require(logicalRange, "logicalRange");
        ModelSupport.require(sourceLocation, "sourceLocation");
    }
}
