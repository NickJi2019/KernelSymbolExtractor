# 我可以使用这个候选值吗？

[English](evidence-and-verification.md) · **简体中文**

[文档首页](../README_ZH.md) · [API 入口](../reference/api_ZH.md)

从 `result.usable()` 开始。它要求结果为 `VALUE`、候选满足策略且证据可用。通常要求覆盖完整；自 1.1.0 起的行为也允许合格局部 Code 支持在搜索不完整时可用。边界见[Code 证据合同](code-rules_ZH.md#evidence)。候选值的 `evidenceLevel()` 表示支撑该值的证据等级。`policySatisfied()`
说明这些支持是否达到要求的门槛。

## 两个输入一致时会怎样？

对于同一个查询，类型相同且值相等的结果会共用一个候选值。检查
`candidate.evidence()`，查看其背后的观测。例如，两个 System.map 快照可能会对同一个静态地址得出一致结果，同时使用相同的查找方法。它们并不能证明存在两种独立方法。

不同的值会分别保留。即使某个候选值满足的策略比另一个更严格，KSE 也不会通过给它们排序来解决分歧。如果某个依赖项存在冲突，请查看[依赖项和诊断信息](../guides/reading-results_ZH.md#诊断结果)。从损坏输入中恢复的观测会单独列出。

## 如何理解证据等级

证据族描述产生答案的证据类型，例如类型信息或符号表。提取规则则指出在某个证据族中获取该证据的具体方式。

| 级别            | 对此候选值的含义                                                   |
|-----------------|--------------------------------------------------------------------|
| `SINGLE_SOURCE` | 一个独立组。多个观测可以属于该组。                                 |
| `SAME_METHOD`   | 同一证据族中的两个或更多独立组。                                   |
| `CROSS_METHOD`  | 两个或更多不同的证据族支持该值。                                   |

在同一个证据族内，同一种提取规则产生的观察结果合并计数。即使有多个输入，只要使用同一种方法，也无法据此证明证据相互独立。

## 策略参数

| 策略                                        | 可接受的参数                                                     |
|--------------------------------------------|------------------------------------------------------------------|
| `RequireIndependentFamilies(minimum)`      | 包含 1 和 5，介于两者之间的整数                                  |
| `AllowIndependentRecipes(family, minimum)` | 非空且不是 `DERIVED` 的证据族，以及至少为 2 的最小值             |

无效参数会在构造期间引发 `ModelConstructionException`。有效门槛仍可能高于某个查询可用的证据量。

## 何时请求更强的验证

对于 `typeSize` 等查询，默认策略是
`RequireIndependentFamilies(1)`。当一种方法足够时，保留此默认值。例如，独立的 BTF 表可能是你唯一的来源。

如果应用要求两个证据族的结果一致，请在创建查询时提出此要求。从 `io.github.nickji2019.kernelsymbolextractor.api.fact` 导入 `FactQuery` 和 `VerificationPolicy`。

```java
var policy = new VerificationPolicy.RequireIndependentFamilies(2);
var strictSize = FactQuery.typeSize("timespec64", policy);
```

将 `strictSize` 传给提取操作以及 `report.result(strictSize)`。如果只有 BTF 证据，完整且没有歧义的答案可以具有 `VALUE` 状态，但其候选值上的 `policySatisfied()` 和结果上的 `usable()` 仍都会返回 `false`。更严格的门槛不会凭空产生另一个提供者。

当同一特定证据族中的多个独立提取规则已足够时，使用 `AllowIndependentRecipes(family, minimum)`。只有该证据族中的组会计入。最小值为二，且证据族不能是 `DERIVED`。因此，一个候选值即使在两个证据族中各有一个提取规则，达到 `CROSS_METHOD`，仍可能不满足此策略。
