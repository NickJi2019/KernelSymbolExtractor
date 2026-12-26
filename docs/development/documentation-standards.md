# Kernel Symbol Extractor 文档规范

## 1. 类型与位置

| 类型             | 目的                                                  | 位置                                       |
|------------------|-------------------------------------------------------|--------------------------------------------|
| README／快速开始 | 让 consumer 完成一次依赖与调用，并按任务导航          | `README.md`                                |
| 操作指南         | 准备／复用资源等具体 caller 任务                      | `docs/guides/`                             |
| API／格式参考    | request、report、limits、版本、错误语义和现行模块边界 | `docs/reference/`、生成 API docs           |
| 解释／ADR        | 为什么选择某架构或依赖                                | `docs/analysis/adr/`                       |
| L 级计划         | 实现前的目标、范围、门和进度                          | `docs/plan/`，由 `MASTER-PLAN.md` 唯一索引 |
| 发布说明         | 每个不可变版本的行为、兼容与已知限制                  | GitHub release + repository release notes  |
| 原始验证记录     | 真实 image/device 的可重放条件与结果                  | `docs/analysis/gates/`                     |

同一内容只定义一处，其余链接。迁移时旧路径只留日期、原因和新权威入口，不复制计划正文。

## 2. 写作

- 中文工程文档短、直接、可核对；公共 README/API docs 可按 consumer 需要提供中英双语。
- 事实写具体 version、coordinate、fingerprint、命令、exit 与计数；不用“应该、无缝、完全支持”。
- `request`、`report`、`provider`、`gate` 等合同词保持一致；一个概念不并用多个名称。
- KSE 文档只说明通用内核分析和下游调用者责任；不得命名外部产品、外部安全事项标识或产品专属执行流程，也不得保留对应链接、配置路径、环境变量或测试类名。历史证据改用中立描述并保留可核验的
  hash、数值、日期、run ID 和终态。
- 遇到必须脱敏的历史记录时，明确标记被省略的路径或片段；注明保留的哈希和跨度指向原始记录，并将脱敏后的当前漂移核验／复现状态记为
  `NOT_VERIFIED`。不得把替换内容描述成原始、可运行或已复现的材料。保留中立内核事实和证据状态。
- 计划与 gate 记录区分设计、实现、发布、真实镜像和设备结论，不外推证据。
- 本项目不以页数／行数设文档门；按读者、职责和权威拆分。

## 3. 计划模板

```markdown
# <代号>：<主题>计划（YYYY-MM-DD）
## 现状与基线
## 目标、非目标与约束
## 改动清单
## 数据流／控制流差异
## 兼容性与失败恢复
## 验证矩阵
## 明确保留
## 进度与批准 gate
```

公共 API、JNI/native owner、Maven publication 或跨 repository data flow 的 L 级改动必须包含 Mermaid
图。图只表达拓扑／时序，正文说明理由和例外；一个结构只保留一张权威图。

## 4. 发布文档

每个 release 至少记录：

- coordinates、version、tag/commit 与 publication checksums/signing identity；
- public API／serialized revision 兼容变化；
- target matrix 与实际验证状态；
- Capstone 及其它第三方版本、license/provenance；
- 已知限制，尤其是未验证 kernel/image/device；
- consumer upgrade／migration 要求。

不得把 mutable README badge、Maven index 可见性或上传成功当成 release 行为已验收。

## 5. 文件与沿革

- 历史不得静默删除；被取代方案在原计划沿革中说明何时、由谁、为何取代。
- 不为审查制造 plan copy、input pack、diff bundle、rollback document 或第二份状态表。
- 外部 consumer只记录自己拥有的 adapter/request/projector 与 pinned dependency；library internals 只链接本 repository
  的权威文档。
