# 使用 Code provider 并读懂报告

[English](code-provider.md) · **简体中文** · [文档首页](../README_ZH.md)

[安装 KSE](../../README_ZH.md#安装) · [编写规则](code-rules_ZH.md) · [API 入口](../reference/api_ZH.md)

Code 根据规则判断指令能为某项查询提供什么证据。它和其他 provider 共用 `FactReport`。
已有查询和报告时，可以直接跳到[读取结果](#read)。

## 什么时候会运行 Code？

| 调用者的选择 | 实际作用 |
|---|---|
| 使用默认的 `KernelExtractors.extract` 或无参 `KernelAnalyzer` | 规则集为空，所有规则均由调用者显式提供。 |
| 使用 `KernelExtractors.withCodeRules(example.TaskRules.create())` | 返回可复用的 `KernelExtractor`。后续调用要使用这个实例的 `extract` 或 `analyzer()`。 |
| 查询允许 `ProviderKind.ARM64_DISASSEMBLY` | 允许 Code 参与。仍需存在与查询匹配的规则。 |
| 调用 `query.matchesCodeTarget(rule.target())` | 只比较目标与作用域。不会执行规则，也不检查 provider 选择。 |

`example.TaskRules` 来自 [samples/code-rules](../../samples/code-rules/README.md)，使用示例前将该源码加入应用。

配置、输入和查询分开传递。规则是提取器配置，输入仍是 `KernelSource`。
当前仅支持内核镜像作用域的成员偏移和布尔查询。[调用者样例](../../samples/code-rules/README.md)提供三个成员的规则，布尔查询需要调用者提供同名规则。
[规则指南](code-rules_ZH.md)列出了示例规则、Java 工厂和 Kotlin DSL。

Code 使用准备后的 `Arm64Image`。准备层负责容器和解压。仅有符号文本或 ELF 代码视图不能代替这份资源。
一次性调用 `extract` 会管理准备和关闭。使用 `analyzePrepared` 时，调用者须保持资源所有者打开，调用返回后仍负责关闭。

JVM 与 Android 共用 Java SLEIGH 后端。Android AAR 通过依赖引入同版本的 engine JAR。
不需要另装原生库。平台要求为 Java 17+ 或 Android API 31+。

<a id="read"></a>
## 读取结果

例如，一个布尔查询可能有明确的 `false` 答案，也可能因为分析未完成而没有答案。
下面的 Java 17 类接收已有报告和原查询。它打印每次尝试的原因以及候选关联的证据索引，只返回符合查询策略的值。
对布尔查询，`Optional.of(new FactValue.FlagValue(false))` 与 `Optional.empty()` 含义不同。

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

- **整项查询**看 `result.usable()`。它要求状态为 `VALUE`、候选满足策略且证据可用。自 1.1.0 起，合格局部 Code 支持可以在覆盖不完整时可用，见[覆盖合同](../reference/code-rules_ZH.md#evidence)。多个 provider 给出冲突值时，保留候选供检查。
- **单次规则执行**看 `attempts()`。即使没有候选，也可能有原因和观察记录。普通尝试可以没有 `codeRule()`。
- **单个候选**看 `evidence()`。一个候选可以同时有多种来源。每份 Code 证据的索引只对应本份观察记录的 `semanticProof().witnesses()`，不能跨记录使用。

## 为什么没有可用值？

| 看到的结果 | 如何解读 |
|---|---|
| `code.rule_unsupported` | 没有适用规则。仅请求 Code 或查询布尔值时可见，可能没有观察记录。允许多个来源时，其他 provider 仍可作答。 |
| `code.no_input` / `NO_INPUT` | 有适用规则，但没有可供分析的 Image。 |
| `MATCH` | 至少有一条支持候选的证据。若 `complete=false`，分析仍未覆盖全部范围。 |
| `NO_MATCH` | 已检查完规则范围，未得到匹配。不能据此填入数值零或布尔假。 |
| `INCOMPLETE` | 没有得到足以判定结果的完整证据。查看尝试原因和依赖。 |
| `FAILED` | 这次执行失败。查看 `reason()` 和诊断，例如后端资源读取失败。 |
| `UNSUPPORTED` | 观察记录可表达不支持。不要假定每个不支持的查询都会创建这条记录。 |

后端无法读取 SLEIGH 语言文件时报告 `code.decoder_open_failed`，文件与预期版本不符时报告 `code.decoder_version_mismatch`。两种情况都不会切换到其他解码器。

`CodeRuleObservation` 位于 `api.fact`，`CodeSemanticProof` 和 `CodeWitnessSelection` 位于 `api.code`。
更多信息见[报告与验证](reading-results_ZH.md)、[CLI 输出](cli_ZH.md)和[1.1.0 迁移说明](../release-notes/1.1.0_ZH.md)。
