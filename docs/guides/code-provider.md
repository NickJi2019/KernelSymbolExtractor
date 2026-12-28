# Use the Code provider and read its report

**English** · [简体中文](code-provider_ZH.md) · [Documentation](../README.md)

[Install KSE](../../README.md#install) · [Author rules](code-rules.md) · [API entry points](../reference/api.md)

Code uses rules to evaluate instruction evidence for a query. It shares the same `FactReport` as other providers.
If you already have a report and a query, skip to [reading the result](#read).

## When does Code run?

| Caller choice | Effect |
|---|---|
| Default `KernelExtractors.extract` or no-argument `KernelAnalyzer` | The rule set is empty; all rules must be supplied explicitly. |
| `KernelExtractors.withCodeRules(example.TaskRules.create())` | Returns a reusable `KernelExtractor`. Use that instance's `extract` or `analyzer()` for subsequent calls. |
| Query allows `ProviderKind.ARM64_DISASSEMBLY` | Code can participate if a rule matches the query. |
| `query.matchesCodeTarget(rule.target())` | Compares identity and scope only. It neither executes a rule nor checks provider selection. |

`example.TaskRules` comes from [samples/code-rules](../../samples/code-rules/README.md); add that source to your application to use the example.

Rules configure the extractor. Inputs remain `KernelSource` objects. Code currently handles member offsets and
boolean queries in kernel-image scope. The [caller sample](../../samples/code-rules/README.md) supplies three member rules. A boolean query requires a caller-supplied rule
with the matching key. See [authoring rules](code-rules.md) for sample rules, Java factories and Kotlin DSL.

Code consumes a prepared `Arm64Image`. Preparation handles containers and decompression.
Symbol text alone and ELF code views cannot substitute for this resource.
A one-shot `extract` manages preparation and cleanup. With `analyzePrepared`, keep the owner open for the
duration of the call and close it yourself afterwards.

JVM and Android use the same Java SLEIGH backend. The Android AAR depends on the matching engine JAR.
No native installation is required. Consumers need Java 17+ or Android API 31+.

<a id="read"></a>
## Read the result

A boolean query can return an explicit `false` or remain unanswered because analysis was incomplete.
This Java 17 class accepts an existing report and the original query. It prints attempt reasons and
candidate witness indexes, then returns a value only when the query policy permits it.
For a boolean query, `Optional.of(new FactValue.FlagValue(false))` is distinct from `Optional.empty()`.

```java
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import java.util.Optional;

public final class CodeReportReader {
    public static <T extends FactValue> Optional<T> read(
            FactReport report, FactQuery<T> query) {
        FactResult<T> result = report.result(query);
        System.out.printf("%s complete=%s usable=%s%n",
                result.state(), result.complete(), result.usable());

        for (FactAttempt attempt : result.attempts()) {
            System.out.printf("%s %s%n", attempt.state(), attempt.reason().value());
            if (attempt instanceof FactAttempt.FromSource source) {
                source.codeRule().ifPresent(CodeReportReader::describe);
            } else if (attempt instanceof FactAttempt.FromProvider provider) {
                provider.codeRule().ifPresent(CodeReportReader::describe);
            }
        }

        for (var candidate : result.candidates()) {
            for (var evidence : candidate.evidence()) {
                if (evidence instanceof CandidateEvidence item && item.codeRule().isPresent()) {
                    var selection = item.codeSelection().orElseThrow();
                    System.out.printf("%s witnesses=%s%n",
                            candidate.value(), selection.witnessIndexes());
                }
            }
        }
        return result.usable()
                ? Optional.of(result.candidates().get(0).value())
                : Optional.empty();
    }

    private static void describe(CodeRuleObservation observation) {
        System.out.printf("Code %s complete=%s dependencies=%d%n",
                observation.terminal(), observation.complete(),
                observation.dependencies().size());
    }
}
```

- **Query** — Check `result.usable()`. It requires a `VALUE` result whose candidate satisfies policy and whose evidence is usable. In this unreleased branch, qualified local Code support can be usable with incomplete coverage; see the [coverage contract](../reference/code-rules.md#evidence). Conflicting candidates remain available for inspection.
- **Rule execution** — Check `attempts()` even when there are no candidates. An attempt can carry a reason without a `codeRule()` observation.
- **Candidate** — Inspect `evidence()`. A candidate may have several sources. Each Code selection indexes only the `semanticProof().witnesses()` of its own observation.

## Why is there no usable value?

| Result | Interpretation |
|---|---|
| `code.rule_unsupported` | No rule applied. A Code-only or boolean query can report this without an observation. Other allowed providers may still answer a mixed query. |
| `code.no_input` / `NO_INPUT` | A rule applied but there was no suitable Image. |
| `MATCH` | At least one witness supports a candidate. Coverage can still be incomplete when `complete=false`. |
| `NO_MATCH` | The search closed without a match. Do not substitute zero or boolean false. |
| `INCOMPLETE` | Analysis lacked sufficient evidence to decide. Inspect the attempt reason and dependencies. |
| `FAILED` | Execution failed. Check `reason()` and diagnostics, for example for an unreadable backend resource. |
| `UNSUPPORTED` | An observation can express lack of support. An unsupported query need not produce an observation. |

An unreadable SLEIGH language file produces `code.decoder_open_failed`. A mismatched file produces `code.decoder_version_mismatch`. Neither case falls back to a different decoder.

`CodeRuleObservation` lives in `api.fact`. `CodeSemanticProof` and `CodeWitnessSelection` live in `api.code`.
See [reading results](reading-results.md), [CLI output](cli.md) and [development build migration notes](../release-notes/1.0.0.md).
