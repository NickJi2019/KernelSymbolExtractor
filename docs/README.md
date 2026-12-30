# Kernel Symbol Extractor documentation

**English** · [简体中文](README_ZH.md)

[Project home](../README.md) · [Get started](#get-started) · [Find an input](#start-with-your-file) · [CLI](guides/cli.md) · [API reference](reference/api.md) · [Roadmap](ROADMAP.md)

## Get started

**Command line** · [Download the JVM or Android CLI and read a JSON report](guides/cli.md). The example needs no kernel image.

**Java and Kotlin**

1. [Install the JVM or Android dependency](guides/installation.md).
2. [Call a symbol lookup directly](tutorials/first-symbol.md) or [display a result in Android](tutorials/android.md).
3. [Check whether the result is usable before reading a candidate](guides/reading-results.md).
4. [Check when your calling style releases the input](reference/inputs.md#when-can-i-change-or-release-inputs).

After the first integration, explore [all six providers](tutorials/extraction.md) or [your first Code rule](tutorials/first-code-rule.md).

Since 1.1.0, you can also [extract in the background and show progress](guides/async-extraction.md).
See the [1.1.0 release notes](release-notes/1.1.0.md).

## Start with your file

| Input | Query and example | Further reading |
|---|---|---|
| `System.map` | [Look up symbols](tutorials/extraction.md#symbols) | [Address spaces](reference/inputs.md#symbol-text) |
| Raw BTF | [Inspect a type and enum](tutorials/extraction.md#btf-types) | [Preview the header](guides/inspect-metadata.md#check-a-standalone-btf-header) |
| `boot.img` | [Query symbols and types together](tutorials/extraction.md#boot-image) | [Reuse a prepared Image](guides/reuse-image.md) |
| ARM64 Image or a `boot.img` containing one | [Check a constant return value with Code](tutorials/extraction.md#code) | [Author rules in Java or Kotlin](guides/code-rules.md) |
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
- [CLI and output selection](guides/cli.md) covers structured requests and JSON reports.
- [Android compatibility](tutorials/android.md#android-compatibility): compile SDK, Java APIs and sample baseline.
- [Release notes](release-notes/1.1.0.md): version scope and compatibility changes.

- [Code rule contract (1.1.0)](reference/code-rules.md): AST, captures, atomics and memory domains; [compatibility changes](release-notes/1.1.0.md).

## Develop KSE

[CONTRIBUTING](../CONTRIBUTING.md) is the maintainer entry point for builds,
tests, module boundaries, publishing and engineering practices. Internal plans
and historical research are linked there; callers do not need them to use the library.
