# 未发布：结构化 Code 规则

[English](unreleased.md) · **简体中文** · [文档首页](../README_ZH.md)

本页记录 `codex/code-main-design` 中的未发布源码变化；未分配新 Maven 版本、未发布制品，也未修改 0.1.0 的能力声明。

- 新增统一 Java AST／工厂、Kotlin DSL 和显式 `KernelExtractors.withCodeRules(...)` 配置入口。默认入口仍使用空规则；当前 builtin 仅含已有 PRIO、PID/TGID 三规则。
- 新增 `ARM64_DISASSEMBLY` provider、`CODE_ANALYSIS` evidence family，以及共享关系求值、完整 observation/proof、候选 witness selection 与物理来源去重。新增枚举成员可能要求调用者更新穷举分派。
- `CandidateEvidence` 新增两个 optional record components：`codeRule`、`codeSelection`；`FactAttempt.FromSource`／`FromProvider` 新增 `codeRule`。旧构造器描述符保留供非 Code 用途，但 record components、反射、结构相等性和调用者自有序列化形状发生变化。调用者应显式更新自己的持久化合同；本库不定义 report wire 格式。
- Code 候选必须引用完整 proof 中该值的全部 witnesses；空 selection、错误目标/值、裁剪 witness 或缺少对应 attempt 会被拒绝。旧候选构造器不能用来伪造 Code evidence。纯 merge 保留未完成状态。
- SLEIGH 已进入正式 service 和共享 JNI：JAR 打包 macOS arm64 native/SLA，Android AAR 打包 arm64-v8a native、consumer keep 规则与许可。固定来源、SLA、native identity/摘要在构建或装载时核对；Android 清单最低版本现明确为 API 31。其他 JVM 平台后端尚未提供，缺后端保持具名不完整结果。

[规则指南](../guides/code-rules_ZH.md)包含实际 Java／Kotlin 编写入口与验证命令。当前测试使用既有 PRIO、PID/TGID 向量及来源/控制变体，没有推导新字段规则。本地正式 JAR、Android AAR 及 release R8 consumer 由独立平台门验收，清单见[当前计划](../plan/code-provider-design.md#m4-正式后端装载与平台打包)。ELF Code 视图、predicate 查询、真实镜像、实体设备及已发布 Maven 版本的 Code 消费尚未验收。
