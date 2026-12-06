# AGENTS.md — Kernel Symbol Extractor 工程纪律

> 项目刚从 GhostLock 拆出，当前以用户要求和已批准计划为准。本文只约束本 repository；GhostLock 的运行架构、backend 状态和门禁不自动成为本库事实。

## 1. 最高原则与质疑义务

`docs/development/软件工程守则.md` 是本项目原创的软件工程思想来源，效力高于本文及其它项目文档。本文和其它规范是针对 Kernel Symbol Extractor 的工程裁剪，不得放宽守则中的需求追溯、模块独立、接口与实现分离、评审和验证原则。

任何要求若会破坏先设计后实现、单一权威、一处读取、阶段门、产物身份、真实输入判据或独立审查，执行者必须先停止受影响动作，指出条款、证据、冲突与代价，并给出合规替代。只有用户在知情后明确要求越过，才可执行；同批记录越过内容、确认者、风险和偿还时机。

合规要求必须高效执行，不得借流程扩大范围或拖延。每次质疑、拒绝或知情强制确认在当前计划的沿革位置留一行可检索记录。

## 2. 开发流程：Explore → Design → Implement → Verify

- 只读取当前任务需要的文件与条款，证据足够即停止探索。
- S/M/L 分级、批次、设计产物和验证要求以 `docs/development/engineering-standards.md` 为准。
- 公共API／Java object model、Maven坐标／发布、caller-owned serialization边界、JNI/native边界和跨repository集成均为L级：先更新唯一计划，完成作者自检与独立design-critic，取得用户明确批准后才能实现。普通构建系统改动为S级；涉及artifact identity、Maven发布或JNI/native边界的部分仍按对应L级处理。
- 一批只做一类事；上批适用门通过后再进入下一批。同一 gate 连续失败两次即停批并回到根因定位。
- 收到纠正时立即停止受影响实现和委派，更新直接执行入口；不得保留旧入口继续生效，也不得把 `NOT_RUN` 改写成 `PASS`。

### 参考项目双向对照

- 出现新需求或新问题时，设计前先识别其职责、owner、data-flow、failure、lifecycle、extension 等相关概念；从计划已登记或领域成熟项目中选择相关参考（当前包括 drgn、Volatility 3、angr/CLE，但不限于此），优先查官方文档、官方源码和规范等一手来源。记录概念映射、可复用机制、不可照抄之处，以及能否直接复用现成库／组件；不适配时说明许可证、语言、平台、资源模型等具体原因。不得只列项目名或模仿表面 API。
- 设计完成后、作者自检和独立 critic 前，按同一组参考概念逐项评价设计：说明相同点、差异及理由，并检查重复造轮子、过度设计、能力缺口、错误抽象层／owner 和参考项目已知陷阱；发现问题先修设计再送 critic。
- L 级的调查与评价写入唯一计划；M 级写入该批设计说明／变更说明。S 级仅在纯机械、无新需求／问题且无设计判断时可注明不触发深入调查；不得把实质设计降级为 S 级规避。
- 无相关成熟参考时，记录搜索范围、未找到的内容及采用自有设计的理由；不得为满足流程硬套无关项目。
- 调查和评价不授权新增依赖、复制代码、改变 license 或扩大范围；任何复用仍须遵守供应链、许可和批准流程。

## 3. 作者自检与独立设计审查

- 作者交付设计或最终实现前，沿真实 caller 核对入口、输入、返回／副作用、失败、取消、资源终结和依赖方向；直接修正原交付，不另造自检报告。
- 新 L 级设计，或实质改变目标／范围、公共合同、owner／生命周期、失败语义、发布身份或验收判据时，必须由非作者、只读 design-critic 审查。critic 不编辑文件、不跑产品门。
- critic 必须检查参考项目双向对照的调查与评价是否真实完成、证据是否适当，以及结论是否反映在设计中；不得以机械列文档或项目名代替审查。
- critic 的阻断必须说明适用要求、证据位置、本批后果和关闭条件。仅格式、未实现状态或个人偏好不能单独成为阻断。
- critic 阻断未按原条件关闭，不得进入对应批准 gate；设计通过不代表实现、发布、真实镜像或设备验证通过。

## 4. 库边界与单一权威

- 本 repository 是 Kernel Symbol Extractor 源码、公共 API、构建和发布元数据的唯一权威。
- 通用 engine 不得依赖 GhostLock、CVE、backend、profile path、具体符号全集、UI、DataStore 或 GhostLock runtime wire。
- 新架构以类型化 `AnalysisRequest`／`FactQuery<T>` 表达 caller 需求；各 provider、综合入口与纯合并入口通过同一观测账本投影 immutable `FactReport`，保留候选、provider／来源证据、完整性和终态。当前 `ExtractionRequestSet` 仅是迁移期间的现有合同，不能成为第二套未来事实权威。不同来源是否属于同一内核由 caller 保证；library 不附加来源摘要或全局同核身份声明，不选择 GhostLock profile 字段，也不宣称 exploit／root／KernelSU 成功。
- GhostLock 只能消费已发布的固定 Maven 版本；禁止复制本库源码、Git submodule、production `includeBuild` substitution、checked-in AAR/JAR 或按失败自动回退旧 Rust extractor。
- 同一事实只有一处 owner；provider 只产 evidence，不写 profile、不选 winner、不修改共享全局 map。
- 面向调用者的 Java 方法保持阻塞并直接返回终态，不暴露异步会话、Future、回调注册或进度轮询。内部并行可以使用普通 Java Thread，或在支持它的 JVM 上使用虚拟线程；两者都必须是本次调用拥有、返回前收束的实现细节。任务完成、取消和清理按确定的事件／阶段推进，不以定时或忙等轮询驱动。Android 运行路径只使用其实际支持的线程能力。

## 5. Maven、版本与供应链

- 展示名：`Kernel Symbol Extractor`；GitHub repository：`NickJi2019/KernelSymbolExtractor`；主 Maven artifact：`kernel-symbol-extractor`；主许可证：Apache-2.0。
- `groupId` 冻结为发布者已在 Maven Central Portal 验证的 `io.github.nickji2019`；变更 namespace 视为新的 L 级发布身份设计，不得静默漂移。
- release signing owner 固定为 `Nick Ji <nickji2019@outlook.com>`，OpenPGP fingerprint 固定为 `C69DF4389839222BDC89891D2431E67A03D11018`。私钥、口令和吊销证书不得进入 repository；变更 signing identity 视为 L 级发布身份修订。
- 使用 SemVer。`0.x` 期间每次不兼容 API 变化必须在 release notes 明示；同一 version 永不覆盖重发，修复必须升版本。
- 发布必须包含 POM、Gradle Module Metadata、sources、API docs、签名和许可证信息。包含 Capstone source／binary 时，按其 BSD 条款在源码和每个相应 binary package 保留 `LICENSE.TXT`／notice。
- `软件工程守则.md` 必须保持项目原创并受 Apache-2.0 覆盖；未经来源和再分发权利核验，不得把外部课件、图片或整理版正文重新引入 repository 或发布物。
- release tag、version、published coordinates、checksums/signatures 和构建输入必须可对应。动态版本、version range、`latest.*`、隐式仓库 fallback 和未经身份核验的本地发布物不得进入 production consumer。

## 6. Native、资源与安全边界

- generic engine 只依赖 vendor-neutral `Aarch64Decoder` SPI 与 immutable DTO；Capstone/JNI 类型、枚举 ordinal、裸指针和 handle 不得越过 adapter。
- native allocation、JNI reference、mapping、channel、PFD、temp file、内部子任务和 decoder handle 必须有唯一 owner 与明确终结顺序；取消先停止／join 使用者，再解除 mapping 和关闭／删除底层资源。
- decoder 失败必须形成具名 typed failure；不得降级为 `objdump` 文本 regex、`opStr` 猜测、kernel-family 常量或旧 extractor fallback。
- 不记录 boot image 内容、用户路径、密钥、Maven token、PGP private key 或其它敏感数据。发布凭据只从安全环境注入，不写入 repository、日志或测试 fixture。

## 7. 构建、测试与证据

- 构建与发布逻辑统一写入 Gradle KTS；产物只写 repository 内各 module 的 `build/`。不创建独立 shell 构建包装、源码副本、rollback 脚本或验证包。
- 验证按改动面选择：contract/unit、parser malformed/boundary corpus、provider/reconciliation、determinism/cancellation、JNI lifecycle、Android AAR/JVM resource、isolated Maven consumer 和 publication metadata。
- profile 文件存在、真实镜像 extraction 成功、GhostLock profile 可消费、攻击链成功是四个不同结论，必须分别给证据；不能相互替代。
- 对真实 kernel/version 支持的声明至少在测试／发布证据中绑定输入 image/fingerprint、library version、request revision、完整 terminal report；输入 fingerprint 不进入 library 的 Java report。设备依赖或端到端声明还须真实设备证据。
- 测试报告写实际通过／失败／错误／跳过计数；构建成功、旧日志或报告生成成功不能替代所声称的行为。

## 8. 文件、协作与 Git

- 保全用户和其他人的工作树改动。禁止 `checkout`、`restore`、`stash`、`reset`、`clean` 及等效写回；不擅自恢复或删除他人改动。
- 共享工作树只允许一个写入流；可并行的其它工作必须只读并有明确边界。构建目录也只允许一个 writer。
- 编辑使用定点修改；不创建源码／文档冗余副本、`MODIFIED_FILE`、`DIFF_FILE`、`VERIFICATION.txt`、baseline/rollback fixture 或演练目录。
- 项目内普通文件的 basename（含去掉扩展名后的 stem）不得以空格加数字结尾；发现即按 iCloud 垃圾清理，执行前先确认匹配项仅位于本仓库内。
- 未经用户明确要求，不 commit、push、建 tag、创建 GitHub release 或发布 Maven artifact。

## 9. 文档入口

- 唯一计划入口：`docs/plan/MASTER-PLAN.md`。
- 工程分级、构建、发布和证据：`docs/development/engineering-standards.md`。
- 作者自检与独立审查：`docs/development/design-review-principles.md`。
- 文档类型、计划模板、图和迁移：`docs/development/documentation-standards.md`。
- 触及结构、公共合同、native owner 或发布流时，同批更新唯一计划与对应 Mermaid 图；历史只保留沿革／迁移指针，不留两份活动正文。
