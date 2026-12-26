/*
 * Defines what a code rule asks the analyzer to prove.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

/** Caller-declared fact identity produced by a code rule. */
public sealed interface CodeTarget permits MemberTarget, PredicateTarget {}
