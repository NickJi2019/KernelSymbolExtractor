# Caller-owned code rules

Start with [one runnable PRIO rule](../../docs/tutorials/first-code-rule.md). The checkout also includes [address relations](requests/address-relations.json), [a captured value](requests/captured-value.json) and [an atomic attempt](requests/atomic-event.json). Use a CLI built from this checkout for those extensions.

The unreleased [address and event examples](address-relations.md) show the same
Java/Kotlin AST for `comm`, `normal_prio`, and `tasks`, including explicit addresses,
conditional values, stores, and several arguments of one call. The [contract](../../docs/reference/code-rules.md) defines their conditional domains and limits; target measurements are kept outside caller documentation.

[Java rules](java/example/TaskRules.java) define the existing PRIO and PID/TGID
relations with the public AST builders. They are examples, not part of the KSE
library or its default behavior. They target Android 5.10 ARM64 only and have not been broadly validated.
They are therefore temporarily excluded from the built-in catalog. Supply
matching symbols and inspect the complete report; do not infer support for other
kernel versions, platforms or architectures.

```java
import example.TaskRules;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;

var extractor = KernelExtractors.withCodeRules(TaskRules.create());
```

The corresponding [complete CLI request](requests/task-offsets.json) contains
explicit `codeRules.rules` nodes. Use it unchanged with JVM or Android shell CLI:

```sh
kse extract --request samples/code-rules/requests/task-offsets.json \
  --input kernel=Image --input symbols=System.map --output report.json
```

Paths are bound at invocation; the request's source IDs are `kernel` and
`symbols`. Keep both inputs from the same kernel. For Android, copy the request
and inputs to accessible device paths and pass those paths to the same command.

KSE retains `CodeRules.builtin()`, which currently returns an empty immutable
rule set. CLI `includeBuiltins` is supported and defaults to false; enabling it
currently adds no rules. Use explicit `codeRules.rules` to run these examples.
An omitted rule set stays empty. Run [compare-prio.py](compare-prio.py) after building the JVM CLI to see how a
broad rule picks the wrong field and how [three functions contribute evidence](../../docs/guides/code-rules.md#callers). See the [rule guide](../../docs/guides/code-rules.md)
for Kotlin DSL and the [CLI guide](../../docs/guides/cli.md) for the wire format.

Tests and independent sample consumers compile this Java source in their own
source sets. Production engine/CLI source sets never compile or package it.
