# Kernel Symbol Extractor documentation

**English** · [简体中文](README_ZH.md)

KSE answers questions about kernel metadata supplied by your application.
Start with one symbol lookup, then reuse the same source/query/report model
for BTF types, initialized data, device trees and physical layout.
These pages cover [version 0.1.0](release-notes/0.1.0.md), available from
Maven Central and [GitHub Packages](guides/installation.md#github-packages).

## Get started

1. [Install the JVM or Android dependency](guides/installation.md).
2. [Run a Java lookup](tutorials/first-symbol.md) or [display the same result in Android](tutorials/android.md).
3. [Run all five extraction examples](tutorials/extraction.md) with the supplied files.
4. [Interpret candidates, failures and conflicts](guides/reading-results.md).

## Start with your file

| Input | Complete example | Further reading |
|---|---|---|
| `System.map` | [Look up symbols](tutorials/extraction.md#symbols) | [Address spaces](reference/inputs.md#symbol-text) |
| Raw BTF | [Inspect a type and enum](tutorials/extraction.md#btf-types) | [Preview the header](guides/inspect-metadata.md#check-a-standalone-btf-header) |
| `boot.img` | [Query symbols and types together](tutorials/extraction.md#boot-image) | [Reuse a prepared Image](guides/reuse-image.md) |
| Boot image and symbol map | [Read an object's integer member](tutorials/extraction.md#initialized-data) | [Image mapping](guides/initialized-data.md) |
| DTB | [Read properties and memory](tutorials/extraction.md#device-tree) | [Containers and overlays](guides/device-trees.md) |
| DTB with a firmware memory map | [Read a named region](tutorials/extraction.md#physical-layout) | [Evidence limits](reference/physical-layout.md#evidence-limits) |

[Scan records as they arrive](tutorials/extraction.md#streaming-scans) or
[learn how sources, providers and reports fit together](explanation/extraction-model.md).

For other inputs, [check format support](reference/inputs.md),
[inspect metadata](guides/inspect-metadata.md) or
[prepare and reuse resources](guides/prepared-resources.md).

## Look up a contract

- [API entry points](reference/api.md): which class to use and where to find its API documentation.
- [Input support](reference/inputs.md): source families, compression and format boundaries.
- [Evidence and verification](reference/evidence-and-verification.md): what agreement and evidence levels mean.
- [Physical layout](reference/physical-layout.md): region queries and limits of firmware evidence.
- [Android compatibility](tutorials/android.md#android-compatibility): compile SDK, Java APIs and sample baseline.
- [Release notes](release-notes/0.1.0.md): version scope and compatibility changes.

## Develop KSE

The current branch also has an [unreleased Code rule guide](guides/code-rules.md) and
[compatibility notes](release-notes/unreleased.md), covering the Java AST, Kotlin DSL
and the production Java SLEIGH backend with generic predicates. See also [structured requests, CLI and optional output selection](guides/cli.md). These are separate from the 0.1.0 tutorials above.

[CONTRIBUTING](../CONTRIBUTING.md) is the maintainer entry point for builds,
tests, module boundaries, publishing and engineering practices. Internal plans
and historical research are linked there; callers do not need them to use the library.
