# Caller-owned code rules

Start with [one runnable PRIO rule](../../docs/tutorials/first-code-rule.md). The 1.1.0 examples also include [address relations](requests/address-relations.json), [a captured value](requests/captured-value.json) and [an atomic attempt](requests/atomic-event.json). Use CLI 1.1.0 or later for those extensions.

The [address and event examples](address-relations.md) show the same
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

## Sony 5.10 Boot example

[This request](requests/sony-510-boot.json) supplies 19 explicit rules for 15
task fields, plus eight symbol queries and two layout queries. It uses the Boot
image's own symbols. The field queries select only ARM64 disassembly, so BTF
cannot hide a missing Code result. Both `real_cred` and `pi_blocked_on` require
two independent Code recipes.

```sh
kse extract --request samples/code-rules/requests/sony-510-boot.json \
  --input kernel=boot.img --output sony-report.json
```

An exit status of 1 can accompany a completed report. Inspect each
`outputUsable` and the corresponding raw result. A candidate alone does not
satisfy a two-recipe requirement. The optional CLI tests use
`KSE_TEST_510_BOOT_IMAGE` for SO-54C and `KSE_TEST_BOOT_IMAGE` for A301SO.
