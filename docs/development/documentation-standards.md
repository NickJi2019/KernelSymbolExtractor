# Kernel Symbol Extractor 文档规范

## 1. 读者路径与内容归属

文档组织以 [SQLAlchemy 的文档首页](https://docs.sqlalchemy.org/en/20/)
和 [Unified Tutorial](https://docs.sqlalchemy.org/en/20/tutorial/index.html) 为具体参考：
统一入门路径，按用户任务查找指南，参考文档负责精确合同，版本变化单独呈现。
沿用 Diátaxis 的教程／指南／参考／解释分类，不复制数据库领域结构或引入网站构建系统。

| 入口／目录 | 唯一职责 |
|---|---|
| `README.md` | 项目用途、简短调用、进入文档；不承载维护者发布流程 |
| `docs/README.md` | 调用者的统一导航：入门顺序、任务索引、参考入口 |
| `docs/tutorials/` | 完整可运行的第一次调用与预期结果 |
| `docs/guides/` | 安装、结果读取、资源复用等具体任务 |
| `docs/reference/` | API 索引、支持范围、输入和证据合同；方法签名以 Javadoc 为准 |
| `docs/explanation/` | 来源到结果的概念及设计原因 |
| `CONTRIBUTING.md` | 维护者入口：构建、测试、贡献流程及发布文档链接 |
| `docs/development/` | 内部模块边界、发布操作和工程规范 |
| `docs/release-notes/` | 版本内容、兼容性及已知限制 |
| `docs/plan/`、`docs/analysis/` | 当前计划与历史研究，不混入调用者入门路径 |

同一操作只写一处，其余链接。教程和指南保留回到文档首页及 API 索引的导航。
仅导航的页面不复制实现合同；不为分类而建立大量只有一个文件的目录。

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
