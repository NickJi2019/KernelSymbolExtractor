# Kernel Symbol Extractor 当前计划入口

## 当前工作：Maven 发布前结构与文档清理

目标是让调用者找到可用入口，让维护者分清模块、实现和发布边界。
本批不重做 API，不继续 Code 规则开发，也不执行 Maven 发布。

- [架构、发布与实施计划](kernel-symbol-extractor-plan.md)保留详细设计和历史验证。
- [直接调用与十五项规则的当前实现](kernel-symbol-extractor-plan.md#caller-multisource-rules)是该功能的权威说明；十五项均有 synthetic 公开入口正例，不等于真实内核全部可用。
- [模块与包边界](../reference/module-boundaries.md)记录现有 `engine ← android` 依赖和同版本内部 adapter 例外。
- [旧计划索引](previous-plan-index.md)完整保留先前的运行记录；它是历史，不是本轮状态表。

## 最新真实输入结论

已完成的 run `20261223T054842Z` 在 API 33／arm64-v8a Android 模拟器通过真实
native adapter 对一个 Android boot 输入执行直接提取，报告为 `COMPLETED`。
输入 SHA-256 为 `18003a5b5a371c7fdeab3a578f7240149139a62461cdd83f264894d2330d57d1`，
运行版本为本地未发布快照，请求修订 `sony-direct-all15-v1`。本轮仅重读既有证据，未重跑。

- 71 个查询中，十五项成员仅 `pid`、`tgid`、`prio` 有完整可用候选，且与事后参考比较一致；其余十二项不可用。
- 八个能够直接比较的 Symbol offset 均与参考一致；不将 caller 派生地址或业务字段纳入这一计数。参考配置未作为提取输入。
- harness 的 1 项测试通过只证明该次调用和记录完成，不是十五项成员全部通过，也不证明物理设备或完整内核支持。
- 十二项不足中，三项为 Symbol 依赖缺失、八项停在公共函数边界的 unknown effect、一项进入 SECCOMP 专用证明后不足。边界报告未保存具体未知指令类别，不能由已记录的窗口端点推断失败指令。

证据由该 run 的 `report.json`、`comparison.json` 和
`diagnostic-classification.json` 标识；报告 SHA-256 为
`00ed90cbc9b44f0a7644c42fd85831c57ea8b5cfe340c9f29ce8bf68ab780d85`。
这些既有记录与 synthetic 门、Maven 发布和设备验证分别解释。

## 本批变更与验证

本批文档整理按 M 级处理：README 保留首次依赖与直接调用，资源复用按任务放入
[指南](../guides/prepared-resources.md)，Code 合同放入
[参考](../reference/code-analysis.md)，物理布局只指向既有参考，避免重复维护。
新增模块参考只描述实际 owner、依赖方向和例外，不增加运行规则或模块。
这对应 Diátaxis 的任务／参考区分与小批评审；详细参考映射在模块参考末尾。
旧 README 的 `prepared-resources` 和 `comm-code-member-relation` 入口保留导航。

关联 S 级构建清理只把 engine 和 Android 的 Javadoc 排除模式统一为
`**/internal/**`，使内部桥接与语义实现不作为公共 API 文档交付。
源码包、运行二进制、公共类型名称、模块与 Maven 坐标不因此改变。
私有源码整理从 `ElfBtfLocator` 原样提取无 I/O 的 ELF section／unsigned／range helpers 到 `internal.input.elf.ElfSectionCodec`，使 `ElfSymbolParser` 依赖表示 owner；BTF 选择与读取、FDT domain 和现有 section directory owner 不改。删除无源码、测试、构建或反射引用的 `CheckedArithmetic`，历史审计保留。该 M 级设计经非作者只读审查后按最小依赖边界实施，公共 Java 包和模块保持。

源目录清理以 `rmdir` 移除已证为空的废弃 `api/src` 与误建目录树；
按既有仓库纪律删除 3,846 个经逐项 containment／非 symlink 核对的编号垃圾文件。
旧 `api/build` 的 56 份测试结果／报告和 `engine/bin` 的 129 份历史快照已按文件 SHA-256 核对迁出到持久证据目录；随后删除 1,080 份已核实的旧 API 生成文件及空目录，仓库中不再保留误导性的 `api/`、`engine/bin`。迁移清单 SHA-256 为 `c59e5571d358f76d1159b615d3064a4465c9059b2c0a6ce22b4448bc8ea95786`。

IDE MCP 已解析新 codec 并用调用层级确认 BTF 与 Symbol 两条实际调用链；三份生产文件和受影响测试 inspection 无 ERROR。IDE 定点构建成功，测试旧 constant 引用经 MCP patch 修正；初轮 extraction 发生于用户新增 IDE 指令之前，未声称由 IDE 完成提取。

验证：新增文档 31 处本地文件／anchor 链接、历史正文 byte-for-byte 保全、全树差异空白检查通过。首轮 Gradle 的 engine Javadoc JAR 已通过，但 Android Javadoc 因排除内部源码后缺少自身编译类而失败；定点加入 `compileReleaseJavaWithJavac` 的输出到文档 classpath 后，仅重跑失败与未到达的任务。

最终 JDK 21 定向门 exit 0（3m11s，25 actionable：10 executed／15 up-to-date）：

| 门 | 实际结果 |
|---|---|
| 四组原有 ELF／Symbol 测试 | 137 total：125 passed／0 failures／0 errors／12 skipped |
| 计数拆分（passed／failed／error／skipped） | ElfBtfLocator 19／0／0／1；ElfSectionDirectory 25／0／0／0；ElfVmlinuxPreparation 6／0／0／0；SymbolProvider 75／0／0／11 |
| API 源码边界／jdeps | 195 API／80 engine 文件通过；API-only 检查产物依赖仅 `java.base` |
| 两端 Javadoc JAR | engine 477 entries、Android 47 entries，`internal/` 页面均为 0；公开包 overview 存在 |
| 窄公共包例外 | ObservationBatch／BtfDataFillBridge／ChunkReader 页面及 KernelScan 五个隐藏方法均不出现在生成文档；运行时 codec／Android factory 类仍存在 |

12 项环境条件跳过不记为通过，没有另跑完整 1102 项套件。IDE 主源码与目标测试构建成功；后续对 Android 构建脚本执行 IDE build 时，该 IDE 的 JBR 缺少 `jlink` 导致环境失败，未改用户 IDE JDK 设置。显式 JDK 21 的 Gradle release 编译与 Javadoc 已通过，不能把这解释为 IDE Android 构建也通过。
原始日志分别为 `kse-release-cleanup-validation.log` 和 `kse-release-cleanup-validation-followup.log`；前者保留首轮失败，不被后者覆盖。六份原始材料（两份日志、四份当轮目标 XML）已逐文件 SHA-256 比对保存于持久 evidence run `release-structure-cleanup-20261223/validation`，未混入旧 BTF XML。Javadoc 仍有待补正文：engine 首轮报告 100 条 warning（输出上限口径，不声称穷尽），Android 报告 3 条默认构造器缺少说明的 warning；本批未声称全部 Javadoc 已补完。当前结果不证明 native 指令新增支持、真实输入未匹配项、设备或正式发布。

## 仍未完成

- ELF 专用 builtin 绑定、JVM 生产 native decoder、真实输入未匹配项的后续研究均不由本批关闭。
- Maven 签名、正式发布、物理设备和 downstream production 验收均未执行。
