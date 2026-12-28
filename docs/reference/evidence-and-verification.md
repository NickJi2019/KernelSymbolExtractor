# Can I use this candidate?

**English** · [简体中文](evidence-and-verification_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

Start with `result.usable()`. It requires a `VALUE` result whose candidate meets policy and whose evidence is usable. Normally coverage must be complete; this unreleased branch also admits qualified local Code support with incomplete search coverage. See the [Code evidence contract](code-rules.md#evidence) for its limits. A candidate's
`evidenceLevel()` describes how it was supported. Its `policySatisfied()`
answers whether that support meets the requested threshold.

## What happens when two inputs agree?

For one query, equal typed values share a candidate. Inspect
`candidate.evidence()` to see the observations behind it. For example,
two System.map snapshots can agree on one static address while using the
same lookup method. They do not establish two independent methods.

Different values remain separate. Even if one candidate meets a stricter
policy than another, KSE does not resolve the disagreement by ranking them.
Inspect [supporting facts and diagnostics](../guides/reading-results.md#diagnose-a-result)
if a dependency is in conflict. Recovered observations from damaged input
have their own list.

## How to read the evidence level

A family describes what kind of evidence produced the answer, such as type
information or a symbol table. A recipe identifies a particular way to
obtain that evidence within a family.

| Level           | Meaning for this candidate                                            |
|-----------------|-----------------------------------------------------------------------|
| `SINGLE_SOURCE` | One independent group. Several observations can belong to that group. |
| `SAME_METHOD`   | Two or more independent groups within one family.                     |
| `CROSS_METHOD`  | Two or more distinct evidence families support the value.             |

Within a family, observations using the same recipe count together. Multiple
inputs alone do not establish independent evidence when they use the same
method.

## Policy arguments

| Policy                                     | Accepted arguments                                                 |
|--------------------------------------------|--------------------------------------------------------------------|
| `RequireIndependentFamilies(minimum)`      | 1 through 5 inclusive                                              |
| `AllowIndependentRecipes(family, minimum)` | A non-null family other than `DERIVED` and a minimum of at least 2 |

Invalid arguments raise `ModelConstructionException` during construction.
A valid threshold can still exceed the evidence available for a query.

## When to request stronger verification

The default for queries such as `typeSize` is
`RequireIndependentFamilies(1)`. Keep that default when a single method
is sufficient. For example, a standalone BTF table may be your only source.

If your application requires agreement across two families, request it
when creating the query. Import `FactQuery` and `VerificationPolicy` from
`io.github.nickji2019.kernelsymbolextractor.api.fact`.

```java
var policy = new VerificationPolicy.RequireIndependentFamilies(2);
var strictSize = FactQuery.typeSize("timespec64", policy);
```

Pass `strictSize` to extraction and to `report.result(strictSize)`. With
only BTF evidence, a complete, unambiguous answer can have state `VALUE`
and still return `false` from both `policySatisfied()` on its candidate
and `usable()` on the result. A stricter threshold does not create another
provider.

Use `AllowIndependentRecipes(family, minimum)` when multiple independent
recipes from one specific family are sufficient. Only groups in that family
count. The minimum is two and the family cannot be `DERIVED`. A candidate
with one recipe in each of two families can therefore be `CROSS_METHOD`
and still fail this policy.
