# Kernel Symbol Extractor 工程规范

> 本文维护实施细则；效力服从 repository 根目录 `AGENTS.md` 与 `软件工程守则.md`。当前产品设计与批准状态只以
> `docs/plan/MASTER-PLAN.md` 指向的唯一计划为准。

## 1. 变更分级与流程

所有变更按 Explore → Design → Implement → Verify 推进。

| 级别 | 判定                                                                                                                                           | 最小设计产物                                                                             | 验证                                                            |
|------|------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|-----------------------------------------------------------------|
| S    | 拼写、注释、纯格式且不改变含义、普通构建系统改动                                                                                               | 无                                                                                       | diff/link/check；构建系统改动执行受影响构建任务并核对相关任务图 |
| M    | 私有实现、普通缺陷、非公共测试或文档结构                                                                                                       | 动机、影响文件、行为差异、验证计划                                                       | 受影响 unit/integration/build                                   |
| L    | 公共 API／Java object model、Maven 坐标／版本／发布、caller serialization边界、JNI/native、artifact identity、跨 repository 集成或真实支持判据 | 唯一计划中的基线、目标／非目标、逐文件范围、数据／控制流、兼容与失败、验证矩阵、明确保留 | 作者自检、独立 critic、用户批准后实施；实现后跑全部适用门       |

收到新裁定时，用一句话写明“取代什么、保留什么、影响哪一批”，停止旧动作并更新直接入口。只有受影响的设计差异需要重审；不因小修重做未变化内容。

## 2. 批次与范围

- 一批一类事：repository/bootstrap、contract、artifact identity、单个 provider family、decoder、publication、consumer
  integration 和 legacy retirement 分批推进。
- 只细化即将实施的批次；后续需求记录目标、owner、未知和触发，不预写逐文件 API/状态机。
- 当前批未列入改动清单的 production 文件冻结。必须扩范围时先更新计划并取得原等级批准。
- 同一 gate 连续失败两次停止实现；先检查共同假设和真实入口，再决定修设计或继续 debug。

## 3. Repository 与依赖方向

```mermaid
flowchart LR
  Consumer[typed request consumer] --> Facade[Android facade]
  Facade --> API[public immutable Java API]
  Facade --> Engine[Kotlin JVM engine]
  Engine --> API
  Engine --> Providers[BTF and symbol providers]
  Engine --> Report[neutral evidence report]
  Report --> Consumer
```

- API/engine/provider 禁止 import downstream consumer、consumer-specific business rule、执行后端、UI 或 caller-owned
  schema。
- Android facade 依赖 engine；engine 不依赖 Android facade。
- request set 决定“提取什么”；library 决定“如何安全取证并报告”；consumer 决定“是否足够以及投影到哪里”。三者不得混成第二权威。
- public API 只暴露 immutable data、bounded inputs、typed state/failure 和明确 lifecycle；不暴露 file descriptor ownership
  ambiguity 或可执行 callback DSL。

## 4. Maven 与版本

- 首发坐标以[构建配置](../../build.gradle.kts) 为准。发布集使用同一 release version 和 build identity。Android 调用者直接声明
  Android facade，由它传递同版本 API 与 engine。Java 调用者可直接引用包含公开 API 的主库 JAR。
- `groupId`、SCM、developer/copyright identity 必须来自真实发布账号；示例值只能留在计划的待裁定项。
- 同一 release version 不可变。任何 byte、POM、metadata、notice 或 transitive graph 变化都必须升版本。
- Maven release/build identity标识生成report的库版本；request/report是进程内Java对象，不带公开revision或摘要，不定义wire或canonical
  bytes。不兼容API变更由Maven版本和release notes说明。report保留完整request与外层、各provider的producer
  coordinate/version；解析预算为库内部实现约束，不作为report字段。不同来源是否同核由caller保证，库不作来源身份核对。caller自有serialization／持久化真实性由caller验证。
- production consumer 禁用动态版本、version range、changing module、同版本多仓覆盖和自动本地 substitution。
- 发布前用空白 Gradle 缓存验证 Java 与 Android 样例各自的发布坐标、同版本传递依赖、public API 和 licenses。Android 发布门还验证
  正式 backend 装载与最小 extraction flow。样例禁止 project dependency、composite 和本地替换。

## 5. 构建与发布

- Gradle KTS 是 repository 的构建、测试与发布配置入口。当前项目包含发布模块 `:engine`、`:android` 和不发布Maven的独立应用 `:cli`，默认生成物写入 module
  `build/`。
- 两个模块使用标准 `maven-publish` 配置。`publishToMavenLocal` 将对应模块安装到当前用户的 Maven 本地仓库，不会发布到远程仓库。
- Engine 与 Android artifacts 使用同一 release version。发布物应包含 POM、Gradle Module Metadata、sources、API docs 和
  Apache-2.0 metadata。

## 6. 输入、错误与资源

- 默认不补复述代码的注释；保留公共 API 合同、许可、真实平台限制、非显然 owner/终结顺序和不能由类型表达的原因。
- 所有不可信输入都受库版本内置的有界解析预算约束，包括bytes、decompression、scan、type/dependency depth和candidate/diagnostic
  count；公开对象不提供`ExtractionLimits`或operation deadline。caller负责超时与调度，库在可中断的有界阶段响应中断。checked
  arithmetic溢出为typed failure。
- `ABSENT`、`DENIED`、`REDACTED`、`EMPTY`、`CORRUPT`、`UNSUPPORTED`、`FAILED`、`CONFLICT` 和 `CANCELLED` 不得坍缩成默认值或成功。
- first-success、majority vote、kernel-family offset default 和旧实现自动 fallback 禁止进入 production。
- 取消／关闭顺序：停止并 join 使用者 → unmap/close channel → close FD → 删除 temp。report 不得引用 live buffer 或 mapping。

## 7. 验证与证据

| 层                      | 证明什么                                                             | 不能证明什么                               |
|-------------------------|----------------------------------------------------------------------|--------------------------------------------|
| contract/unit           | validation、normalization、resolution、边界和 deterministic behavior | 真实镜像可解析、native packaging、设备支持 |
| parser corpus           | 已登记 bytes/fingerprint 下的解析结果与失败分类                      | 任意 kernel family 或设备端到端行为        |
| Java/Android packaging  | artifact metadata、Android package contents and API availability     | 调用者配置消费或设备端到端行为成功         |
| isolated Maven consumer | 发布坐标、metadata、transitive graph、API 和 runtime entry 可消费    | 下游调用者业务集成已批准／通过             |
| 下游调用者集成          | 固定 release 经实际 provider/request/projector 产生预期 artifact     | 目标设备端到端行为成功，除非另有设备门     |
| real image/device       | 绑定 fingerprint/version/request 的 extraction 或端到端行为          | 未测试 image/version/device 的普遍支持     |

测试覆盖正常／异常、有效／无效等价类和 0/1/MAX/MAX+1 边界。实际结果按结构化报告统计 pass/failure/error/skip；缺 producer 或
stale output 不得标 PASS。

## 8. 文件与 Git

- 搜索优先 `rg`／`rg --files`。定点编辑，不从部分读取全文写回大文件。
- 不创建备份副本、rollback artifact、验证包或临时源码树。正常 build output、固定测试 corpus 和原始门禁日志除外。
- 不用 `checkout`、`restore`、`stash`、`reset`、`git clean` 或等效写回来处理脏源码工作树。清理构建输出前确认目标只含可再生文件，并保留固定样本、原始门禁日志和历史验证证据。
- 新固定 corpus、不可再生测试资源和门禁证据放在 source/docs 或明确持久的外部位置，不放 module `build/`。已有根 `build/e5*`
  历史证据保留，不在当前批次搬迁。
- 未经用户明确要求，不 commit、push、tag、建 release 或执行 Maven publish。
