# P-EXTRACT-X-001：Kernel Symbol Extractor 独立 Maven 库与 GhostLock 集成计划（2026-11-19）

> 状态：历史L级总设计已完成作者自检与非作者design-critic，2026-11-18用户批准G0，K0 identity/bootstrap证据已关闭。其后K1 canonical-wire/KMP exact contract曾由独立critic复审为阻断0，但用户在任何production API实现前于2026-11-19改定公共边界：只接受／返回Java object，持久化、序列化、格式转换与导出归调用者；实现采用Java public API + Kotlin/JVM engine + 项目自有JNI/Capstone，并明确不要CLI。该方向实质取代旧KMP／codec／五坐标设计，旧critic PASS只留沿革，不授权新实现；active replacement的critic首轮2个阻断与1个重要项已经两轮定点复审全部关闭，最终总判“可进入Java-object/JVM/no-CLI replacement用户批准gate；阻断0／重要0／建议0”。用户2026-11-19在展示精确批准范围后回复“继续”，据此先开放并关闭G1R；四module／四坐标/no-CLI replacement bootstrap及local publication/signing/isolated-consumer门现已关闭。用户随后在收到G1R交付及“K1须单独授权”的明确边界后再次回复“继续”，据此只开放K1 production implementation；K1现已完成Java object contract、internal Kotlin/JVM fake-provider coordinator、reconciler与engine verifier，并通过96项contract tests及边界门；implementation定点复审关闭3个阻断与1个重要项，最终阻断0／重要0／建议0。K2 的 Java 输入合同与有界读取已验收。用户随后要求 K2 改为阻塞调用并由caller调度线程；该版设计曾经非作者复审为阻断0，但在实施前用户于2026-11-20再次改定为每次只运行一个选定provider、caller协调多次调用、library提供无状态合并。单次全provider顺序执行方案已被取代，新K2修订已完成作者自检；独立审查提出的3项阻断与1项重要已由同岗定点复审全部关闭，阻断0／重要0／建议0；用户在收到本版调用形状与审查结论后于2026-11-20回复“继续”，据此只批准K2单provider同步调用与无状态合并的实施；K2单provider同步实现和本地验证已完成，；用户2026-11-20明确批准跳过当前不可构造的跨provider同fact冲突测试，该项记NOT_RUN，K2已关闭并进入K3。K3当前合同的BTF来源和K4 Symbol provider已按§13完成本地适用门；K5-D内部AArch64 decoder/JNI已获用户批准并通过Android AVD及本地适用门，K5-C1 raw Image／SP_EL0 Code provider已通过本地适用门；其它Code查询、K5-P、Maven upload/release与GhostLock接入仍分别按后继gate推进。展示名仍为**Kernel Symbol Extractor**，repository=`NickJi2019/KernelSymbolExtractor`，主API artifact保留`kernel-symbol-extractor`，主许可证仍为Apache-2.0；Capstone 5.0.9窄JNI、typed evidence与fail-closed consensus保留。
> 当前工作树仍为 §3.1 所述三模块，本地历史验收见 §13；它不再定义未来首发范围。用户 2026-11-26 要求 CDA GREENFIELD 重设计，唯一活动新目标为 §0.5 的两 artifact 候选；A、B 批已获实施批准并通过各自本地适用门，C 已获实施批准并通过本地适用门；四坐标 G1R 与 K1 记录仅保留历史证据。
> 2026-11-20 用户采纳新的来源边界：库提供由 caller 显式调用的内核 artifact 转换函数；BTF provider 只处理已准备的 BTF 表；物理布局事实由单独 provider 取证，不放进 BTF 或“杂项”桶。K2/K3a 已实现的 `extract(BTF, boot/raw Image)` 内部拆镜像路径只作为历史验收，不再授权后续扩展。原K3第二批新公共合同、来源身份与merge修订曾完成作者自检、非作者设计复审并获用户批准，但此后由K3-R对象合同取代；旧设计批准和旧代码证据不算K3-R验收。用户要求公开方法阻塞、内部可使用普通Java线程或受支持JVM的虚拟线程且不得轮询；现行K3-R仍用阻塞顺序执行，未声称并行优化。K3-R运行时实施与验收见§13。
> 2026-11-20 用户进一步裁定：跨来源同核由 caller 保证，库不比较来源摘要、不作身份告警；ID、报告和构建身份不附加无用摘要。§13 K3-R 取代 K3b revision-2 的同核比较。用户随后质疑公共结果为何仍需生成ID；§13 已改为只保留caller事实键、结果嵌套来源对象、无公开生成ID的现行设计。此前K3-R设计复审结论仅对应撤回前版本；现行修订的独立定点复审为阻断0／重要0，用户随后回复“批准”。运行时合同批和独立发布摘要清理批均已通过本地适用门；Maven Central上传／release仍未执行。发布保留Maven publisher和Central要求的checksum/signature，不另造publication-set摘要清单。
> 基线：library repository branch `main`，HEAD `7eef99f`（`Initial commit`）；迁移前 GhostLock source baseline 为 branch `dev`、HEAD `4996d25cee32794e0631a8401104820f253ca95b`。本计划迁移后的文档改动尚未提交。GhostLock 当前工作树的 P-BACKEND-X-002/决策03、App/RunHost 与其它计划改动均不属于本库写入范围。
> 需求与时间视点：公共边界只接收／返回 immutable Java object；实现用 Kotlin/JVM，Capstone 经项目自有 JNI 调用；旧 Rust extractor 最终弃用，库不内置 GhostLock、CVE、profile path、符号全集、文件／URI adapter、serializer、exporter 或 CLI。旧“caller 逐个 provider 调用加无状态 merge”是当前已实现能力，用户后加阻塞自动并行识别；§0.5 新目标保留两种调用和纯 merge，但统一请求、账本、投影与结果。GhostLock 的 43499、98260 owner 各自声明查询，未来只消费固定版本 Maven artifact；新目标的制品组成见 §0.5。
> 权威：本文件是 Kernel Symbol Extractor 架构、Maven 发布、GhostLock 集成批次和验证的唯一在办计划。GhostLock 原路径只保留迁移指针；旧 `plugin-extract-*.md` 仅保留历史。原计划中“在 GhostLock 仓库新增 `extractor-*` module／由 `:app` 编译 decoder native source”的内容被本版取代，不再是实施入口。

## 0. 活跃计划、冲突与阶段门

### 0.1 活跃计划判定

| 计划或现状 | 关系与裁定 |
|---|---|
| `P-BACKEND-X-002/决策03` | 当前候选把 extractor 放在 preparation plane：Host 拥有 draft/调度/freeze，provider 以 finite job 发布 immutable Document/Artifact。独立库可以先设计、实现和发布；GhostLock production adapter 必须等决策03获用户认可并在真实 extractor consumer 批次冻结 exact provider API 后再接，不能把本计划当成对决策03的认可或旁路。 |
| 现行 GhostLock runtime/profile owner | 43499/98260 真攻击 backend 仍 source-only/frozen，98260 compile-time header 仍是实验参数权威。本计划 App 集成先做 report-only；只有另行完成 backend/profile owner 与真机门，才允许 runtime 消费 extractor 输出。 |
| `docs/analysis/plugin-extract-spec-design.md`、`plugin-extract-disasm-design.md` | 复用 typed query 与 structured ARM64 pattern 的思想；冻结并取代 sequential fallback、profile-first、自带符号表和 first-success short-circuit。 |
| `tools/extract_rs/**` | K0 起冻结为 legacy oracle，只用于已知正确 corpus 的 differential test；禁止新增功能、禁止继续作为新 profile 的生产权威；K8 切换完成后删除源码与构建接线。 |
| `LegacyProfileConverter.kt` | 明确保留，只负责历史 v1/v2→3 导入；新 extractor 不调用、不修改、不把其 seeded defaults 当证据。 |
| `NickJi2019/KernelSymbolExtractor` repository/Maven namespace | repository、Apache-2.0 `LICENSE`与初始commit已存在；主API artifact=`kernel-symbol-extractor`。2026-11-18用户确认Portal namespace `io.github.nickji2019`已验证，现冻结为`groupId`；并授权从实际生效Git配置读取public identity。POM developer固定为`Nick Ji <nickji2019@outlook.com>`、organization=`NickJi2019`、organizationUrl=`https://github.com/NickJi2019`。release signing owner同一，OpenPGP fingerprint=`C69DF4389839222BDC89891D2431E67A03D11018`；G1R已为四坐标重跑local metadata与20/20签名演练并通过，公钥keyserver distribution仍留K6发布前关闭。 |

### 0.2 阶段门

1. **G0（设计 gate）**：本文件完成作者自检、独立 design-critic 阻断为 0、用户明确批准架构；G0 前只允许用户已授权的计划迁移与通用文档骨架，不得写 production contract/parser、配置 publication、申请／使用发布凭据或接入 App。
2. **G1（历史 library bootstrap gate）**：2026-11-18 的KMP五坐标／CLI skeleton、POM、signing与provenance gate曾通过；identity、namespace、license、key与历史证据继续有效，但该module/publication topology已被2026-11-19用户方向取代，不能作为current build gate或实施授权。
3. **G1R（历史 replacement bootstrap gate）**：四模块替换、无 CLI 和本地发布门已在 K1 前通过；§3.1 与 §13「首发范围收敛」只记当时三模块工作树及其验收，不再授权新首发拓扑。新目标与后继实施入口为 §0.5。
4. **G2（历史 provider gate）**：当时按 Java object contract、来源转换、单provider报告与无状态合并逐个移植 BTF、kallsyms、disassembly；K3b-G/E/C 与 K4 的已运行验收保留为当前实现证据，不再作为新架构的未来 provider 实施入口。新目标的分批与门见 §0.5。
5. **G3（publication gate）**：库的 corpus、native packaging/lifecycle、POM、sources/docs、签名、第三方 notice 与隔离 consumer resolution 全部通过后，才发布不可变的 `0.x` Maven 版本；同一 version 禁止覆盖重发。
6. **G4（GhostLock integration gate）**：P-BACKEND-X-002/决策03 已获用户认可，真实 extractor consumer 的 provider boundary 已获批；GhostLock 只固定一个 `kernel-symbol-extractor-android` Maven version并验证其全部传递artifact/checksum，先report-only，不从library source、caller export格式或旧Rust fallback读取第二路径。
7. **G5（product cutover gate）**：真实 boot corpus、Android/AVD、profile v3 loader 与对应 backend 的设备门均通过后，才能把 Maven library 标为 GhostLock production dependency，并断开 Rust 生产入口。
8. **G6（retire gate）**：确认 GhostLock 无 Rust caller/Gradle/package/release 引用，library corpus 已承接仍需的 oracle expectations 后，才删除 `tools/extract_rs`。旧 Git 历史仍保留。

### 0.3 2026-11-20 来源转换与 provider 边界取代决定

本裁定取代 K2/K3a 的“每次 `extract` 在内部识别 boot/Image、解出 BTF，再运行 BTF provider”作为未来实现方向；保留单 provider 阻塞调用、caller 调度、无状态合并、Java object 输入输出、caller-owned 文件／URI 获取与持久化／导出。K3a 的真实 A301SO BTF 对拍仍证明旧入口在该输入上的行为，不证明新入口已实现。

```mermaid
flowchart LR
  C[Caller selects source kind] --> X[Source-specific BTF conversion]
  X --> B[BTF material]
  B --> BP[One BTF provider call]
  C --> SP[Symbol provider call]
  C --> CP[Code provider call]
  C --> A[Blocking AndroidKernelAnalyzer]
  C --> PP[Future PhysicalLayout source methods]
  BP --> BR[BtfReport with typed probe lookup]
  BR -. used inside analysis .-> A
  BR --> MO[MemberOffsetResults capability]
  SP --> SR[SymbolReport with typed probe lookup]
  SR -. used inside analysis .-> A
  CP --> CR[CodeReport with typed probe lookup]
  A --> AR[KernelAnalysisReport with typed query results]
  CR -. future CodeMemberOffset .-> MO
  PP --> PR[Direct PhysicalLayout report]
  BR --> M[Caller optionally submits reports to stateless merge]
  SR --> M
  CR --> M
  PR --> M
  M --> R[MergedReport with final fact lookup]
```

- BTF路径由caller显式调用来源专用转换函数，再把无lease的BTF材料交给BTF provider；转换函数不产`FactResolution`，BTF provider不解析boot/container，也不隐式调用转换函数。所有provider实现共同的阻塞`extract(request, typedInput)`接口；非BTF来源通过各provider的明确输入类型直接产报告，不为统一形状强加转换层。库内部负责各自格式识别、必要解压、边界核验和来源记录，不读取caller路径，也不落盘或导出结果。
- `boot.img → kernel payload → 可选解压 → BTF 表`、`vmlinux ELF → .BTF` 与独立／live BTF 应收敛到同一种无lease的只读 BTF 材料；无 BTF、损坏、不支持、限额和取消保留不同结果。转换结果记录所选来源种类、实际格式、已执行转换步骤和来源状态；BTF字节由材料对象有界持有。转换返回前关闭其取得的lease，不把隐含会话或未关闭handle交给caller。现行K3b-G/E/C已覆盖计划内的五类BTF来源及所需Image压缩格式；其它来源按后继批次定型。
- 由caller保证多张镜像／snapshot属于同一目标；库不生成来源指纹、caller grouping或同核绑定状态，也不因不同来源或版本自动拒绝合并。每次单provider提取直接返回可用的事实报告；`merge`接收caller选定的报告并重算事实，保持来源观测与冲突语义。caller若持久化结果，自己验证保存格式和业务归属；report版本信息供caller执行其版本政策。
- `vendor_boot` 头部的 `kernel_addr` 是镜像元数据来源，可为 `kernel_phys_load` 提供候选；它不是 BTF，也不是 `kernel_phys_offset` 的独立证明。`kernel_addr` 的低 20 位等于 `0x80000` 只能说明它与某个 MiB 边界相差 512 KiB，不能排除内核加载在真正 DRAM 起点之上多个 MiB。若这些值要进入通用 report 与合并，后继增加按物理布局事实命名的 provider 及对应请求类型；不把这一步藏在转换结果或 BTF provider 中。该 provider 不纳入本次暂停的 K3 实施；GhostLock 完整替换前再以实际来源与真机需求确定批次。
- GhostLock 取证（2026-11-20）：`YuKongA/ghostlock-app#333` 的 `vendor_boot` 解析曾进入共同历史；当前 `dev` 在后续 `7102d378` 删除该入口，`origin/main` 仍有显式 `--vendor-boot`，而 payload 自动分区提取仍只选 `boot`、`xbl_config`、`uefi`。`#111` 已纠正从 MTK `_text` 虚拟地址误推物理加载地址；`#315` 以设备证据把 MT6788 的两个物理字段固定为 `0x40000000`。历史提交 `93d3b2ec` 修正宿主 `/proc/iomem` 污染，但不在当前 `dev` 或 `origin/main` 祖先中。后继设计必须让caller显式选择来源方法，库在结果中保留该来源种类；不得把现存 CLI 的隐式宿主读取、MTK 压缩标志或对齐启发式搬作物理地址的确认规则。
- 本节只冻结职责与调用方向。K3b-G的精确公共合同与验收见§13「K3b-G」，该批已实施；K3-R及更早批次的接口、限额和来源身份设计属于历史基线，不是新接口的实施依据。物理地址之外的审计缺口按用户裁定推迟到各自批次，不记作已通过。

### 0.4 GhostLock 联发科 kernel phys 来源核对（2026-11-20）

本节只保存来源研究，供后续物理布局 provider 设计取证；不扩大 K3 的 BTF 范围，也不把 GhostLock CLI 的来源优先级设为库策略。

| 来源 | 已核实事实 | 约束 |
|---|---|---|
| Android `vendor_boot` v3/v4 | AOSP 头部偏移 16 的 `uint32_t kernel_addr` 声明物理加载地址；没有单独的 DRAM 基址字段。[AOSP vendor boot](https://source.android.com/docs/core/architecture/partitions/vendor-boot-partitions) | 可作为 `kernel_phys_load` 的具名来源；不能独立证明 `kernel_phys_offset`，头部本身也不是 BTF 表。 |
| Android `boot` v0–v2 / v3–v4 | 旧头部有 `kernel_addr`；v3/v4 的头部不再有它。[AOSP boot header](https://source.android.com/docs/core/architecture/bootloader/boot-image-header) | 按实际头部版本分派，不从通用 `boot.img` 名字推物理字段。 |
| rooted `/proc/iomem` 与 kallsyms | GhostLock 的 `iomem.rs` 从最低 `System RAM` 和可接受的底部 `reserved` carveout 求基址；从 `Kernel code` 起点减去 `_stext - _text` 求加载地址。`tools/mtk-phys/mtk-phys.sh` 也走此路，且会临时修改 `kptr_restrict`。 | 库只处理 caller 显式提供的 snapshot；不自行读取宿主 `/proc`，不修改 sysctl。 |
| `xbl_config` FDT、`uefi` memory map、`--phys` | GhostLock `main.rs` 依次尝试这些加载地址来源；`--phys` 仅给加载地址。OTA `payload.rs` 自动选择 `boot`、可选 `xbl_config`、可选 `uefi`，没有自动选择 `vendor_boot`。 | 它们是不同格式／来源，未来只能以显式输入、独立来源记录和适用格式分派处理。 |

[PR #333](https://github.com/YuKongA/ghostlock-app/pull/333) 在 `main` 增加显式 `--vendor-boot`，先读 20 字节头部，再取 `kernel_addr`；该提交也在 `dev` 祖先中，但当前 `dev` 的后继 `7102d378` 大范围 squash 删除了 `vendor_boot` 入口，不能据此推断删除动机。PR 修正过“MiB 对齐即等于 DRAM 基址”的错误，却仍在低 20 位为 `0x80000` 时推导 `kernel_phys_offset = kernel_addr - 0x80000`。这仍不是证明：Linux arm64 允许 Image 位于 DRAM 起点之上的 2 MiB 对齐基址；例如 DRAM 从 `0x40000000` 开始、Image 位于 `0x40280000`，该算法会错报 `0x40200000`。[arm64 booting](https://docs.kernel.org/arch/arm64/booting.html)

[PR #111](https://github.com/YuKongA/ghostlock-app/pull/111) 因 MTK `_text` 虚拟地址误导入物理加载地址并导致设备冻结，收窄了 `_text` fallback；[PR #84](https://github.com/YuKongA/ghostlock-app/pull/84) 删除过少一个十六进制零的错误加载地址；[PR #315](https://github.com/YuKongA/ghostlock-app/pull/315) 凭 MT6788 设备运行证据把加载地址和基址均固定为 `0x40000000`。实际消费处的直接映射由 `kernel_phys_load + image_offset - kernel_phys_offset` 决定，错一个字段就可能使目标地址失效。当前 `iomem.rs` 在无显式输入时还会尝试宿主 `/proc/iomem` 和缓存；本地历史修正 `93d3b2ec` 不在当前 `dev` 或 `origin/main` 祖先中。

### 0.5 CDA GREENFIELD：按调用者能力重建库架构（2026-11-26；A、B 批已通过本地门，C 已通过本地适用门）

**取代与状态。** 用户要求参照 LLVM Object 库，从顶层重新设计，不以已实现的接口、模块数或 K5-C3a 草案为前提。本节是新目标的唯一活动设计候选；§3 的三模块拓扑、§4／§13 的已实现 API 与验收记录仍准确描述当前工作树和历史，但与本节冲突的未来目标停止作为实施入口。K5-C3a 的旧批准请求已撤回；本节已完成非作者定点复审（阻断 0），用户已明确批准 A 批共同结果与最小同步 scan 实施，随后批准 B 批 Symbol 和 C 批 BTF／StaticData／初始化对象实施；D 批已获用户明确实施批准；E–F、Maven 身份与 GhostLock 仍未获本轮实施批准。LLVM 的 `ObjectFile`／`SymbolicFile`／`SymbolRef` 分层仅作为“格式解析与通用可查询记录分离”的参考，不引入 LLVM、持久 `Binary` 对象或其 C++ 生命周期。[ObjectFile](https://llvm.org/doxygen/classllvm_1_1object_1_1ObjectFile.html) · [SymbolicFile](https://llvm.org/doxygen/classllvm_1_1object_1_1SymbolicFile.html) · [SymbolRef](https://llvm.org/doxygen/classllvm_1_1object_1_1SymbolRef.html)。

**能力与约束（CDA 自顶向下）。** GhostLock 先声明所需内核事实、显式提供来源，取得可解释的候选及证据；它自己保证多来源同核、判断 43499／98260 路线、计算 profile 后处理并决定导出。库的低层调用一次只运行一个所选 provider，高层阻塞调用可在本次调用内并行运行互不依赖的 provider，再在依赖满足后读取静态对象；两种入口必须共享同一请求和结果语义。单次输入／输出只为 Java 对象；无 CLI、公开异步会话、后台轮询、路径／URI／PFD、进程级事实缓存、隐式 host `/proc` 读取、全局同核摘要或 GhostLock/CVE 规则。正常 Linux kernel 大小不得因任意固定额度被拒；不可信长度、格式边界、溢出、取消和可用资源失败仍显式保护。不同 provider 对同一类型化事实都可产候选，不能用一个 `probe -> 唯一 provider owner` 表阻止 BTF 与 Code 同报成员偏移。

| 顶层需求 | 已知证据与未知 | 设计后果／验证 |
| --- | --- | --- |
| 单个真实内核的 BTF、Symbol、Code、静态对象和物理元数据查询 | 已有 A301SO／GKI／SDK／AVD 的分层样本；98260 三个 site 尚缺通用定位判据 | 先让真实 BTF/Symbol/Code 的返回值能独立解释；98260 不能凭 header 常量宣称支持 |
| 任意正常规模不受随意固定配额限制 | 当前文本 64MiB／100万条、压缩 Image 128MiB、公共对象列表等固定门仍存在；无代表性上界测量 | 单次流式扫描与选择性索引；容量声称须用不同规模真实内核和峰值内存测量，不凭 A301SO 外推 |
| 多来源同一事实的候选与证据等级 | 已有候选视图；真实跨 provider 同事实仍未过门 | 同值归组、异值冲突；等级仅由独立方法与依据得出，不以来源副本数或概率数字代替 |
| Android 与普通 JVM 的可执行库入口 | 当前公开执行实现集中于 Android AAR；普通 JVM 只得到 API 模型 | 通用纯 JVM 解析能力由主 Maven artifact 公开；Android artifact 仅补平台 Capstone/JNI 能力；是否有非 Android Code decoder 保持未知，不伪造可用 |

**最小拓扑与可执行入口。** 首发目标为两个发布 artifact：`kernel-symbol-extractor` 包含 Java 公共合同、Kotlin/JVM 纯解析执行与 BTF/Symbol/StaticData provider；`kernel-symbol-extractor-android` 依赖主 artifact，封装 Android arm64-v8a Capstone/JNI decoder。主 artifact 的 `KernelExtractors` 提供 `btf()/symbols()/staticData()`、阻塞 `analyzer()` 和无状态 merge；Android 的 `AndroidKernelExtractors` 复用同一个 analyzer，并增加阻塞 `scanCode` 原始指令记录流。Code 不是 analyzer 的 provider fact；D2 退出旧 Code probe 后，Android analyzer 只协调 BTF、Symbol 和 StaticData。缺 DSO 时 `scanCode` 按 D 的终态表返回具名 `NATIVE_UNAVAILABLE`，其余纯 JVM 查询照常；版本不符、JNI 内部故障与 cleanup 分别返回具名硬失败。普通 JVM 主 artifact 不依赖 Android/JNI/Capstone，也不提供没有 decoder 的 Code 扫描。现有 `:api/:engine` 的合并属于后续 F 批，不在 D 修改构建；Maven groupId、名称、Apache-2.0、签名身份和版本策略不变。通用层只经内部 `Aarch64Decoder` SPI 接收 Android 实现，不使用 ServiceLoader、动态 provider 扫描或额外 orchestration 框架。

```mermaid
flowchart LR
  Caller[Caller declares fact queries and typed sources] --> Public[KernelExtractors: JVM provider and analyzer]
  Caller --> AndroidPublic[AndroidKernelExtractors: scanCode and shared analyzer]
  Public --> Core[Pure JVM core: one execution and projection]
  AndroidPublic --> Core
  Core --> Source[Source adapters: boot Image ELF BTF text proc snapshot]
  Source --> Parse[Format parsers: bounded sequential read]
  Parse --> Facts[Typed BTF Symbol StaticData Physical facts]
  Parse --> CodeStream[Code raw records via synchronous scan]
  Facts --> Evidence[One candidate and evidence projection]
  Evidence --> Report[Provider reports and combined report: same result contract]
  Report --> Caller
  CodeStream --> Caller
  Android[Android artifact: JNI Capstone decoder] -->|internal decoder SPI| AndroidPublic
  Caller -->|route profile export and same-kernel grouping| App[Caller-owned decisions]
```

**公共查询和报告。** 唯一 `AnalysisRequest` 由有序 `FactQuery<T>` 构成，每项有 caller key、类型化语义和可选验证策略；语义是 `MemberOffset`、`TypeSize`、`EnumValue`、`SymbolLookup`、`SymbolNeighbor`、`InitializedObject`、`PhysicalValue` 等能力，不把来源名或 provider 名硬编码为事实种类。每个 provider 实现共同阻塞 `KernelEvidenceProvider<I>.extract(request, typedInput)`，只认自身可回答的查询；高层 `KernelAnalyzer.analyze(request, List<ProviderCall<?>>)` 接受 caller 选好的来源调用并复用同一解析／归并内核。保留 caller 选择多份既有报告再组合的无状态 `merge(request,List<ProviderFactReport>)`；它仅接受库定义并通过公共构造校验的原始单 provider 报告，不能接受 analyzer／merge 报告或 scan summary；每份报告的有序查询、caller key、类型与策略必须与传入的 immutable request 全等，同一报告对象重复出现则 `Rejected`。两个独立调用即使读取相同来源也保留为两个 attempt，不能凭来源名称／字节相同推断独立性，证据等级不得因副本数量升高。merge 只连接各报告的原始 attempt 账本并调用同一投影，不运行 provider、不核验不同来源同核、不读取嵌套的派生结果、不维护独立 `FactResult` 算法；不一致请求、重复报告、未通过公共构造校验或非 direct 报告均在入账前 `Rejected`。直接报告、综合报告与 merge 报告实现同一 `FactReport`：`result(FactQuery<T>)` 按本次请求中同一查询对象给类型化 `FactResult<T>`，按 caller 字符串键的 `fact(key)` 只给 `FactResult<? extends FactValue>`，不靠未校验强转伪造泛型安全。结果包含有序 `ValueCandidate<T>`（值、证据位置／方法／来源、等级与依据）、`VALUE/NO_CANDIDATE/CONFLICT/UNAVAILABLE/FAILED/INVALID` 及 completeness；`usable()` 必须同时满足唯一值、完整覆盖和 caller 策略。BTF/Symbol 专用报告只增加类型化便利查询，不维持第二套事实结果或 winner；共享事实能力用共同接口，例如 BTF 实现 `MemberOffsetResults`。现行 `KernelAnalysisRequest/QueryResult/ObjectResolution`、`MergedReport/FactResult` 与新候选报告的并列权威须在迁移批收敛，不保留两个生产归并算法。D2 后的 Code 仅经独立 `scanCode` 交付原始记录，不进入 `FactQuery`、`FactReport` 或 analyzer；若将来需要 Code 派生事实或共同成员偏移能力，须另立 L 批设计、审查和批准。

**唯一观测账本与入口终态。** 每个直接 provider、综合 analyzer、纯 merge 和同步 scan 都使用同一概念账本：有序 `ProviderAttempt → SourceAttempt → QueryObservation`，每个被请求且适用的 source/query 对恰有一个终态族（零或多个 `Candidate`，或单个 `Miss/Unavailable/Failed`）；未提供可回答来源另记 `NoInput`，不等同于 `Miss`。`SourceAttempt` 独立保留 caller 声明的来源种类、实际格式、转换步骤、READY/EMPTY/REDACTED/DENIED/READ_FAILED/CORRUPT/UNSUPPORTED 等状态与原因；`ProviderAttempt` 保留完成、不可用或硬失败，`FactResult` 只从账本投影而不另存可变 winner。一个来源硬坏时该来源所有 query 候选无效，别的来源仍可完成；单项 Miss/Unavailable 不清除别项候选。四种入口共用 `Completed(report)`（含来源／查询级失败）、输入非法的 `Rejected`、内部／清理／sink 失败且无可用 report 的 `Failed`、中断且无 report 的 `Cancelled`；`Completed` 只代表本次账本完整闭合，不能当作每项值成功。公开对象重建检查每项请求的覆盖、来源状态与观测族、证据位置和投影一致；caller 自行保证多来源同核，不加摘要或身份拒绝。

**Symbol 作为记录而非地址映射。** 内部不可变 `SymbolRecord` 至少保留名称、原始值／坐标、来源可证明的类型／绑定／节或文本类型字母、可选真实大小、来源位置；缺少字段明确 unknown，不从下一符号推断 size。各格式适配器解析为同一记录能力。公开 `SymbolLookup` 支持精确名称与可声明的类型筛选，输出所有有效候选；名称片段筛选与按地址邻近查询是明确的查询模式，按格式可证明的记录类别、无符号地址与确定性别名顺序执行。`SymbolNeighbor` 返回相邻记录的地址、类型、来源和所用过滤条件；它只是扫描线索，不能称函数边界。`_text`／`_head` 均作为普通具名记录；选择哪个为地址基准由请求明确声明或使用经单独验证的坐标转换合同，不隐式复制旧 Rust fallback。Symbol 来源不在报告里永久保存整张表，按请求单次顺扫或建本次调用内的最小索引；广泛匹配通过同步流式访问交付而不构造无界列表。

**来源、证据与生命周期。** Caller 用各来源专用 Java 输入类型声明 boot/Image/ELF/裸 BTF/sysfs BTF/System.map/kallsyms/proc snapshot/vendor_boot/iomem 等；库检查实际字节格式并记录转换步骤，但不根据扩展名猜身份。外层 OTA/payload 选择、跨镜像同核和持久化都属于 caller。BTF provider 只吃显式转换后的 BTF material；Symbol、Code、StaticData 等分别读取所需来源；高层入口可以替 caller 执行已显式列出的转换／依赖步骤，但单 provider 不隐式运行别的 provider。一次调用拥有来源 lease、解压状态、解析索引、decoder 与内部线程，结束或取消前确定性收束；没有跨调用 live session。普通查询返回紧凑不可变 report；可能产生整表规模记录的查询另有同步 `scan(request,input,KernelRecordSink)`，当前线程顺序回调 Java 对象并返回最终 summary。最小流式合同纳入首批 A：按账本顺序发来源／候选／来源终态／事实终态 Java 记录，候选在所属来源成功闭合前暂定；若该来源后续坏表或读失败，最终来源终态使其此前候选全部无效，caller 只可在 `Completed` 后按最终有效账本提交。来源失败可由完整 `Completed(report)` 如实表达，sink 抛错／中断／cleanup 则分别为无报告 `Failed/Cancelled/Failed`；没有假成功或后台流。流式路径与普通路径共用解析和结果判定，不形成第二权威。

**失败与取舍。** 输入无效在打开来源前 `Rejected`；来源缺失／拒绝／删减／不支持、单项 miss、坏表、同值／异值、资源不足、中断和清理失败各有独立状态，不补零、不 first-success。某来源读失败不抹掉其它独立来源已经完成的有效证据；真实结构损坏不能留下该坏来源的半成品成功值。流式先发候选后遇坏记录按上段来源终态作废，首批 A 需验证该原子性与取消／cleanup／sink 优先级，不能把此前未批准的 raw-BTF 流式差异当成已实施。组合入口的独立 provider 可并行，依赖对象查询只在所需 BTF/Symbol/静态字节有效时运行；所有任务和资源在返回前收束，无轮询和公开 Future。方案比较：保留三套公开 orchestrator 会继续造成结果语义分裂；一次解析持有完整 `Binary` 会抬高常驻内存并暴露 handle；动态插件发现没有第三方 provider 需求；把所有事实塞入单 provider 会让来源格式和事实能力耦合。因此选择小核心、来源适配器、共同事实投影及可选 Android adapter。若将来有真实非 Android Code consumer、第三方 provider 或查询负载测量，再重开对应模块／扩展点决定。

**迁移与可验证门。** 分批：A 冻结统一事实／候选／状态合同、原始单 provider 报告专用 merge、最小 scan 账本和候选作废语义，验证普通 JVM 与 Android 两门面以及隔离 Java 消费者；merge 定向验证重复报告、不同请求、analyzer／merge／scan 产物误入及两次读取同一来源不虚增证据等级。B 在 A 的同步 scan 上重做 Symbol 记录与精确／筛选／邻近查询，对 A301SO/GKI/5.10、别名／零地址／重名／乱序做真实和合成对拍；C 将 BTF/StaticData 与旧 analyzer 的初始化对象接到同一归并，旧公开入口只在同结果对拍后退出；D 在 A 的同步 scan 上做 Code 原始范围读取及真实 Capstone 指令／覆盖门，再迁移 SP_EL0 专用探针；E 逐路径移除其余任意固定容量门，做不同 kernel 大小及 Android 峰值内存测量；F 在全套隔离 Maven consumer 与 publication metadata 通过后迁移两 artifact 发布集，最后才在 GhostLock 固定版本 report-only 接入。B/D 仅完成相应新查询的流式交付，不得以 A 的最小 scan 机制冒充 E 的全路径容量验收；E 未过不得称任意正常规模可用或进入正式 release/use。每批只改自己的生产闭包，原入口在等价性验证前保持可用，但没有两个并行结果权威。容量与跨 provider 相同事实、真实 A301SO Code、98260 site、PhysicalLayout、Maven Central 和设备结果均保持 `NOT_RUN` 直到各自实际门。结构 fitness checks：主 artifact 对 Android/JNI/Capstone 零依赖；同一 fact 只有一套 projection；所有公开 extract/scan 阻塞并在返回前关闭资源；无 GhostLock/profile 字面量；正常构建不依赖排除带编号源码副本；真实样本检查候选值、状态、来源与内存而不是只看 build exit。

**A 批实施证据（2026-11-26；本地适用门通过）。** 用户在看到 §0.5 已审目标后明确回复“批准实施 A 批”。新增 `AnalysisRequest`／`FactQuery<T>`／`FactReport`／类型化 `FactResult<T>`；旧派生结果改名 `DerivedFactResult`。直接 provider、阻塞并行 analyzer 与纯 merge 共用 `CandidateProjection`，后者拒绝重复原始报告及错 request。`KernelExtractors` 提供普通 JVM BTF／Symbol／StaticData 入口，Android 门面复用同一 analyzer；新通用 `MemberOffset` 查询已在真实 A301SO boot.img 返回 `task_struct.cred = 1944`，Symbol 查询返回 `init_cred` 相对 `_text` 的 `46,126,472`。最小同步 scan 合同已在合成流式 provider 中验证：先交付暂定候选、随后来源变为 `BTF_CORRUPT` 时不能以该候选结束为有效值；sink 抛错、中断、取消及清理失败有定向测试。当前内置 provider 的 scan 仍先完成解析再顺序发记录，解析期间流式输出、Symbol／Code 广泛扫描与无任意容量限制分别属于 B／D／E，不能据此宣称完成。过时的带编号 StaticData 源码副本导致构建重定义，已移除该单文件。最终以真实 A301SO fixture 运行 `:api:test :engine:test :android:testDebugUnitTest verifyObjectSourceBoundaries verifyNoCliSurface verifyApiJdeps verifyIsolatedConsumers verifyPublicationMetadata`，exit 0；JUnit XML：API 31 项、engine 104 项（7 项旧可选样本跳过）、Android host 23 项，失败／错误均 0，其余跳过 0；独立 Java／Android Maven 消费者与本地 publication metadata 通过。A 批只关闭共同结果和最小 scan 合同的本地门；B–F、完整流式容量、Maven Central 上传、GhostLock 接入和真机结果仍 `NOT_RUN`。

**B 批 Symbol 记录与查询设计（2026-11-26；独立复审阻断 0，用户已批准实施）。** 基线：`TextSymbolParser` 只保留请求名称和 `_text`，`ElfSymbolParser` 只保留被请求的记录并把 ELF 类型写成 `T`；`SymbolEvidenceProvider` 按名称分组后只输出地址，当前 `KernelScan` 对内置 provider 是完成解析后的重放。GhostLock 旧 `kallsyms.rs::find_function/find_data_symbol` 用大小写无关的名称片段与文本类型字母找路线线索；它的唯一值选择和 `_text`／`_head` 回退不迁入本库。B 的目标是让 caller 从真实记录自行判断，库只负责解析、筛选、邻近关系和证据。B 不改 Code、物理值、初始化对象组合、GhostLock 路线规则、Maven 发布集或 E 批的全路径容量承诺。 同岗非作者 design-critic 首轮四项阻断与一项重要均已按下述定点修订关闭，复审结论为阻断 0／重要 0／建议 0，可进入 B 实施批准 gate；该审查不代表代码、真实样本或发布通过。

- **公共结果和选择器。** 新增不可变 `SymbolRecord` Java 值：原名、无符号原始地址及其坐标、来源可证明的 `FUNCTION/DATA/ABSOLUTE/PERCPU/OTHER/UNKNOWN` 类别、可选原始文本类型字母或 ELF type/binding/section、可选 ELF `st_size`、来源位置。缺项显式为空；文本表不推断大小，ELF `STT_NOTYPE` 不因位于可执行节就伪称函数。新增 `SymbolSelection` 的 `ExactName(name)`、`AllFragments(fragments)` 与 `Neighbor(target,space,direction)` 三种互斥选择；均可附类别条件，文本型来源还可附显式原始类型字母集合。空名称、空片段集合、空片段或空字母集合非法。片段采用逐 UTF-16 code unit 的 ASCII A–Z 折叠，非 ASCII code unit 原样精确比较，不作 Unicode normalization；多个片段必须全部命中，同一片段可在名称任意位置出现。原始类型字母过滤只匹配文本／embedded 有此字段的记录，ELF 不伪造字母。扫描使用既有 `KernelRecordSink`，新增 `KernelRecord.SymbolMatch(SymbolRecord)` 事件；`scanSymbols(SymbolInput, SymbolSelection, KernelRecordSink)` 在当前线程按 `ProviderBegin → SourceBegin → SymbolMatch* → SourceEnd → ProviderEnd` 回调并返回 `AnalysisSummary`，不发 `FactEnd`。由 A 的记录协议检查来源终态、计数、sink 失败和中断；`SymbolMatch` 在所属来源 `READY` 且外层 `Completed` 前暂定。此枚举是多条记录，不伪装为 `FactResult.CONFLICT`，也不另造 sink／缓存整表。
- **来源类别映射。** 文本与 embedded kallsyms：`T/t` 为 FUNCTION，`D/d/B/b/R/r` 为 DATA，`A/a` 为 ABSOLUTE；其他字母为 OTHER，缺字母为 UNKNOWN，字母本身原样保留。仅凭文本字母不宣称 PERCPU。ELF：`SHN_ABS` 为 ABSOLUTE；经已校验节名判明 `.data..percpu` 或其点号子节时为 PERCPU；其余已定义且 `SHF_ALLOC` 的 `STT_FUNC` 为 FUNCTION、`STT_OBJECT` 为 DATA、`STT_NOTYPE` 为 UNKNOWN，其余类型为 OTHER；绑定和节索引原样保留。无节名表或无法证明节名时不推断 PERCPU，仍按可证明的 ELF 类型分类。类别过滤发生在地址邻近选择前；UNKNOWN 只匹配显式 UNKNOWN 或不过滤，不隐式当作 FUNCTION/DATA。旧 Rust 的 `dDbB` 搜索可由 caller 选择这四个原始字母精确复现，库不内置 GhostLock 路线优先级。
- **类型化事实查询与 probe 身份。** 保留 A 的 `FactQuery.SymbolLookup` → `FactValue.AddressValue`，按精确名称返回所有不同有效地址候选；新增可选类别条件，旧构造方式等价于不过滤。其 `ProbeSpec.SymbolAddress(name,space,category)` 的相等性包含类别；`FactQuery.SymbolNeighbor(target,space,direction,category)` 对应独立 `ProbeSpec.SymbolNeighbor`，相等性包含无符号目标、坐标、方向和类别。`AnalysisRequestAdapter`、`ProviderProbeCatalog`、请求验证与报告重建均按这些完整 probe 身份工作，不把同名不同过滤条件或多个邻近目标坍缩。邻近方向只含 `BEFORE`（严格小于目标）和 `AFTER`（严格大于目标），按无符号地址比较、无环绕；先按类别筛选，再按地址选最近的一个地址组。同址别名归为一个 `FactValue.SymbolNeighborValue`，内含地址、坐标和按记录名再按原始序号排序的不可变别名摘要（名称、类别、原始类型、可选真实大小），来源位置仍在候选证据；不同来源别名摘要不同可产生真实冲突。目标恰好等于记录地址时该地址组不算邻居。无满足条件的邻居是 `NO_CANDIDATE`；所需坐标不符、目标或候选为脱敏零地址、`TEXT_RELATIVE` 无唯一非零 `_text` 或转换下溢是 `UNAVAILABLE`；损坏来源不能留下有效候选。不同来源仍由 A 的唯一 `CandidateProjection` 投影，B 不另写 winner/可信度算法。
- **解析、扫描 owner 与数据流。** `KernelExtractors.scanSymbols(input,selection,sink)` 是主 JVM artifact 的唯一公开扫描入口，返回 A 已定义的 `ExtractionOutcome<AnalysisSummary>`，不另建 report 或事实投影；Android caller 经 Android artifact 的同版本主依赖直接调用此入口。`KernelRecord.SymbolMatch` 只携原始记录，不参与 `CandidateProjection`；`RecordProtocolSink` 在事实查询模式仍验证 `FactEnd`，在 Symbol 枚举模式只验证同一 `ProviderBegin/SourceBegin/SourceEnd/ProviderEnd` 顺序、计数和来源作废。`TextSymbolParser`、`ElfSymbolParser`、`EmbeddedKallsymsParser` 逐条产出内部记录并保留可证明字段；共享选择器只看这些字段。精确名称只保留请求对应的最小索引，邻近只保留目标前后需要的地址组，广泛匹配直接向 sink 发送。文本以固定读缓冲和跨块行状态顺读；ELF `.symtab` 按 24 字节条目分块读，`.strtab` 通过有界窗口按 `st_name` 定位并严格校验 NUL 和 UTF-8，不整表常驻。`_text` 和 `_head` 是普通记录；只有 caller 显式请求 `TEXT_RELATIVE` 时按已证明的唯一 `_text` 转换，不自动换 `_head`。来源读坏、sink 抛错、中断和 cleanup 按 A 的外层终态返回；回调记录在 `Completed` 且所属来源 `READY` 前只算暂定。
- **Image 内嵌表的有限工作集。** `Arm64Image` 的 raw Image 与 `AndroidBoot` 中未压缩的 kernel payload 用同一 `SourceReader` 的有界切片直接随机读；gzip／legacy LZ4 payload 在本次调用内以固定大小缓冲顺序解压到私有临时随机读 scratch，不能建立完整 decoded `ByteArray`。scratch 是每次调用新建、仅本次调用独占的内部解析工作集，放在进程私有目录，创建时拒绝符号链接并使用独占新建与仅进程可读写权限；不跨调用复用／缓存，不暴露 Path、File 或 handle，也不是给 caller 的落盘或导出对象。以 checked-long 计数顺序写完再供随机读；创建／写／读／磁盘空间失败为无 report 的具名 `Failed(COORDINATION)`。取消或任何失败先停并 join 使用者，关闭 reader、writer 和 FD，再删除 scratch；删除失败优先返回无 report 的 `Failed(CLEANUP)`，不交付 summary。进程崩溃时不宣称保证删除遗留文件，也不引入跨调用清扫。解压长度、输入区间与算术溢出继续受格式边界校验；本批不撤销 E 负责的旧容量门。`EmbeddedKallsymsParser` 用有界页缓存查 token/marker/count；每个结构候选按索引配对名称和地址，第一遍完整校验与查 `_text/_end`，第二遍只收集被请求的最小索引或向 scan sink 发匹配，遇另一个有效候选时逐条比较两个候选的表而不保存全量 `names/addresses/flags`；遍数与 query 数和匹配数无关。候选结构若最终歧义或损坏，已发 `SymbolMatch` 的来源以非 READY `SourceEnd` 作废。raw、boot、gzip、legacy LZ4 的真实样本门记录每类遍数、峰值内存及 scratch 清理；普通 JVM 与 Android 隔离消费者分别验证 scratch 可创建、关闭、删除且正常／失败后残留为 0，缺原始样本时不伪称该格式通过。
- **实施闭包与验证。** 公共改动限 `api` 的 Symbol 查询／记录／scan DTO，`engine` 的 Symbol 解析器、单 provider、scan 适配与桥接，Java/Android 隔离消费者的 B 调用样例及同批计划图；旧 Symbol 入口保留到等价性对拍。合成 corpus 覆盖同名不同地址、同址别名、无序地址、目标恰命中、无前后邻居、过滤后无邻居、无符号地址 0／最大值、同名异类别条件、多邻近目标、绝对／percpu、文本类型与 ELF type/binding/size、坏 UTF-8／截断表、类别不可判定、片段 AND 与 ASCII 折叠边界、候选先发后坏来源、sink／中断／cleanup。真实 A301SO、GKI、5.10 分别比较精确查询与 scan 记录的地址、类型、状态和来源，并针对 GhostLock 已知路线片段做正负筛选对拍；隔离 Java 与 Android Maven consumer 编译并执行，publication metadata 不得漂移。样本没有某格式时明确 `NOT_RUN`，不以合成数据冒充。B 只验收 Symbol 记录扫描路径不整表常驻；Image 解压及其他固定预算、跨 kernel 规模的峰值内存门仍属于 E。

**B 批实施进度（2026-11-26；历史阶段，收尾见后文）。** 用户在 B 设计独立复审阻断 0 后明确回复“批准”。已接通 `SymbolFilter`、`SymbolSelection`、`FactQuery.SymbolNeighbor`、`KernelRecord.SymbolMatch` 和主 JVM `KernelExtractors.scanSymbols`；文本与 ELF 逐记录解析，ELF 符号表按固定块读取并缓存节名，公开记录保留 ELF 原始 type／节索引，内嵌 kallsyms 去掉全量名称／地址数组并改有界页缓存，raw／boot 镜像用来源切片，gzip／legacy LZ4 用单次调用的私有 scratch，结束删除。真实 A301SO boot 的 direct 旧值对拍和 `init_cred` raw record scan 已通过；Pixel_5 raw Image 与测试侧重编码 legacy LZ4 的 `init_cred` raw record 对拍 1 项通过；合成 gzip／LZ4 scratch 清理、文本过滤／邻近／坏来源作废、`TEXT_RELATIVE` 双遍锚点与 ELF 类型保留定向测试通过。以 A301SO boot、Pixel_5 raw／测试侧重编码 LZ4、proc 快照为输入，执行 `:api:test :engine:test :android:testDebugUnitTest verifyObjectSourceBoundaries verifyNoCliSurface verifyApiJdeps verifyIsolatedConsumers verifyPublicationMetadata --no-build-cache`，exit 0；JUnit XML 为 API 31、engine 116、Android host 23、隔离 Android consumer 9 项，失败／错误 0，engine 跳过 6，其余跳过 0。隔离 Java Maven consumer 编译通过，隔离 Android consumer 9 项含压缩 Symbol scan scratch 清理通过。随后为缺失的 gzip 输入找到 SDK Android 33／35 原始 `kernel-ranchu`，定向重跑 `realSdkImagesClassifyEmbeddedSymbols`，raw、两份原始 gzip 的直接查询及 `init_task` record scan 均通过，JUnit 1 项、失败／错误／跳过 0；此前完整套件的 6 跳过计数仍按原运行如实保留。B 的真实 GKI ELF 对拍、完整异常矩阵和峰值内存取证仍 `NOT_RUN`；原始厂商 legacy LZ4 未取得，不能把测试侧重编码视为厂商格式证据。不得把 B 写为完成。

**B 批真实 5.10 来源补验（2026-11-26）。** GitHub issue [#301](https://github.com/LSPosed/LSPrivilege/issues/301) 附有同一 5.10.168 构建的 `boot.zip` 与 `kallsyms.txt`；两份附件当前 HTTP 200，ZIP CRC 通过。解出 `boot.img` 67,108,864 字节，测试侧 SHA-256 `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438`；文本 SHA-256 `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`。将文本声明为 `RUNTIME_VIRTUAL`、镜像记录保留 `STATIC_VIRTUAL`，分别减去各自 `_text` 后，`init_task=0x278bf80`、`init_cred=0x27a0bf8` 完全一致；`init_task` 的 record 类别与原始类型亦一致。绝对地址差异符合运行时地址随机化；测试依据同一 `_text` 相对位置对拍，不据此宣称绝对地址一致。新增 `real510BootMatchesAttachedKallsymsSnapshot` 定向测试 1 项、失败／错误／跳过 0；含 A301SO、5.10、Pixel_5 与 SDK gzip 的完整 engine 套件 117 项，失败／错误 0、跳过 3（真实 GKI ELF 两项、完整 A301SO profile 一项）。另找到 issue [#670](https://github.com/LSPosed/LSPrivilege/issues/670) 的 5.10.198 `boot.zip` 及 [#798](https://github.com/LSPosed/LSPrivilege/issues/798) 的 `boot.img`／`uefi.elf`／`xbl_config.elf` 组合；已验证下载、ZIP CRC 和内部文件列表，尚未把它们算作库解析通过。

**Mondrian 真机补验（2026-11-26）。** `adb -s b4541958` 上已使用 root adbd 读取当前 `_b` 槽 `boot_b` 与非零 `/proc/kallsyms` 快照；构建指纹为 `POCO/mondrian_global/mondrian:15/AQ3A.250226.002/OS3.0.5.0.VMNMIXM:user/release-keys`，内核 `5.10.252-gki-gabcbe4b2bc10`，`/sys/kernel/btf/vmlinux` 不存在。`kptr_restrict` 从 2 临时设为 0 仅用于快照，退出时恢复并复核为 2。输入仅存于 git 忽略的 `build/test-input/`：`mondrian-boot_b.img` 201,326,592 字节，SHA-256 `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713`（与设备侧一致）；`mondrian-proc-kallsyms.txt` 17,630,504 字节，SHA-256 `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`。新增环境变量门控的 `realMondrianBootMatchesLiveKallsymsSnapshot`：同一请求分别走 `AndroidBoot` 与 `ProcKallsyms`，两来源均 `READY`，`_text`、`init_task`、`init_cred` 相对 `_text` 对拍一致；`init_task=0x26aa1c0`、`init_cred=0x267eef0`。定向 `:engine:test --tests '*SymbolProviderTest.realMondrianBootMatchesLiveKallsymsSnapshot' --rerun-tasks` 退出 0，JUnit 1 项、失败／错误／跳过均 0。设备 `/proc/slabinfo` 和 `/sys/kernel/slab/mm_struct/object_size` 均报告 `mm_struct` 对象大小 960；这不自动证明 GhostLock 配置中的分配步长。GhostLock 当前 `dev` 版旧提取器在同一 boot 与 kallsyms 上运行 `--analysis --iomem /dev/null`，报告无嵌入 BTF、`pselect chain not attempted`、`mm_struct size unavailable`。现成 PR #721 工作树 `7fc8d2ab` 在同一输入上实际运行 `--analysis` 与 `--format conf`：无 BTF pselect 分析因缺少 `futex_wait_requeue_pi` 符号而失败；`mm_cache_init` 指令分析得到对象大小／对齐后步长均为 `0x3c0`（960）；该 release 未列入 verified family，输出配置仍将 `kernelsnitch.mm_struct_sz`、cred 模板、waiter 成员偏移留为 null，multicast `waiter_off=96` 仅是保留的系列常量而非本镜像推导值。两次旧提取器命令均退出 0，只证明分析／候选输出成功，不证明候选可运行。真机攻击路线、KSE Code 分析和完整 profile 对拍仍 `NOT_RUN`。

**B 批收尾证据（2026-11-26；本地适用门关闭）。** 从 Android 官方构建 12345991 重新取得同一 GKI ELF `vmlinux`，大小 173,513,248 字节，SHA-256 `7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b` 与先前记录完全相同；测试新增真实 ELF `init_task` 的 `DATA/STT_OBJECT` 原始记录和 `tcp_zerocopy_receive` 函数片段扫描，地址／类型与 NDK `llvm-nm -n` 对拍，定向测试通过。真实 A301SO boot、该 GKI ELF、issue #301 5.10 boot、Mondrian 当前槽 boot 与非零 proc 快照、Pixel_5 raw Image／proc 快照、Android 33／35 SDK 原始 gzip 和测试侧 legacy LZ4 再编码输入均进入同一 `:api:test :engine:test` 本地运行；exit 0，JUnit XML API 31、engine 119，失败／错误 0，只有既有完整 A301SO GhostLock profile RED 测试因缺 profile 输入而跳过 1。随后补入乱序同址别名、多目标邻近、过滤后无候选合成矩阵，定向测试 1 项通过、失败／错误／跳过 0；它只改测试，不改变生产 API 或 parser。真实 raw、boot、gzip、测试侧 LZ4 扫描均检查私有 scratch 调用前后计数相同；JVM heap pool 复位后记录扫描峰值 used 约 GKI ELF 329 MB、A301SO boot 339 MB、SDK raw 330 MB、SDK gzip 330 MB、测试侧 LZ4 420 MB。这些数字包含测试进程存活对象，不是单次净增，也不证明 E 批的无固定额度或所有正常内核规模。此前 B 生产代码对应的 Android host 23 项、隔离 Android consumer 9 项、隔离 Java 编译和 publication metadata 门已通过；本轮只追加 JVM 测试，不重复声称被取消的 Android 门通过。一次全门重跑先遇 `build/` 内带数字后缀的重复生成 `.class` 导致测试发现器失败，随后清理模块 build 输出并得到上述核心门；此后 Android／publication 重跑因同类重复生成文件持续出现而中止，沿用上次未改变生产代码时已通过的对应门。原始厂商 legacy LZ4 实物仍未取得，保持 `NOT_RUN`；测试侧再编码只证明该编码路径。B 的本地 Symbol 功能和适用门至此关闭，完整 GhostLock profile、设备执行与 E 批容量门仍未关闭。

**C 批已批准设计（2026-11-26；独立复审阻断 0，本地适用门已通过）。** C 将纯 JVM 的 BTF、StaticData 和已初始化对象分析接到同一 `FactReport/FactResult`；旧 `KernelAnalysisCoordinator/KernelAnalysisReport/ObjectResolution` 及其公开入口按下述完整迁移名单在等价对拍后退出。BTF 仍只接受 caller 显式转换的 `List<BtfMaterial>`；Symbol 沿用 B 输入。C 不新增 Code、物理 provider、GhostLock profile 规则、5.10 无 BTF 布局推断、E 批容量改造或 Maven 发布变更。

- **公开 Java 合同。** 新增 `FactQuery.StructLayout(key,typeName,verification)`，复用现有不可变 `FactValue.StructLayoutValue` 和 `LayoutType.StructType`，包含类型大小、已解析成员的名称与位布局；BTF 直接查询和对象依赖共用该值。`InitializedObject` 保持现有参数。`AnalysisRequest.withObjectDependencies(List<FactQuery<?>>)` 对每个对象查询先插入普通公开事实 `StructLayout(key+".layout",typeName,verification)` 和 `SymbolLookup(key+".symbol",symbolName,TEXT_RELATIVE,verification)`；调用者可直接查看这两个结果。生成键碰撞在请求创建时拒绝。同语义依赖只解析一次。未声明等价布局及符号依赖的对象请求，在打开来源前 `Rejected(object.dependencies_required)`，不得用隐藏查询绕过报告的请求覆盖校验。
- **StaticData 输入。** `AndroidBootWithFacts(source,textImageOffset,FactReport dependencies)` 供单 provider 直接调用；`AndroidBootForAnalysis(source,textImageOffset)` 只供阻塞 analyzer。直接使用后者在打开来源前 `Rejected(static.dependencies_required)`。依赖报告必须由本库构造、请求与本次全等、包含每个对象已终结的公开布局及符号事实；可来自直接调用的纯合并，不能来自 StaticData 自身。依赖事实缺失或冲突是该对象不可读，不是输入非法。caller 负责多来源同核。
- **执行和结果。** caller 用 `withObjectDependencies` 建请求，列出 BTF、Symbol、StaticData 三个 `ProviderCall` 后调用 `KernelAnalyzer.analyze`，阻塞取得一个报告。BTF/Symbol 各解析一次，互不依赖来源可并行，同一个 `ArtifactSource` 对象串行；全部结束后仅对布局、`_text` 相对符号地址均唯一、完整、满足策略且可映射的对象读取 Image 字节。其余对象不读取 Image、不生成对象候选；对象项给出区分布局／符号缺失、冲突或失败的具名不可用原因。布局与符号各自 `FactResult.candidates()` 必须保留所有原始候选及每个候选的完整来源证据，仍作为同一最终 `FactReport` 的公开 companion 事实返回；调用者可用请求中的 companion query 逐项取得，不能因对象不可读而删掉或压成一句诊断。直接路径是 caller 先执行 BTF/Symbol、合并依赖报告、再传 `AndroidBootWithFacts`，最终用同一请求合并 StaticData 报告；两路径由 `CandidateProjection` 得到逐项相等的值、候选、证据和终态；对拍时 direct 合并按 analyzer 的 BTF、Symbol、StaticData call 顺序入账。无公开 session、Future、轮询。
- **来源和失败。** 新增 `SourceState.NOT_OPENED`，表示输入合法但全部对象依赖不足、Image 未打开；对应对象各有 `Unavailable`，provider 为 `NOT_APPLICABLE`。部分对象可读时 Image 来源 `READY`，缺依赖对象仍为 `Unavailable`；报告校验允许此混合并保持每 source/query 恰一终态族。无 BTF 的 5.10 保留 Symbol 事实，对象的 `FactResult` 为 `NO_CANDIDATE` 且 `complete=false`，相应 `FactAttempt` 带具名 `UNAVAILABLE`；没提供 BTF call 时，布局事实的 `FactAttempt.State` 是 `NO_INPUT`，不能伪称 `Miss`。单对象算术溢出、映射越界或布局值本身不可用是该项 `Unavailable`，不执行其字节读取；lease open/read/readFully 短读、解压或来源结构损坏均为来源级失败，作废该 Image 来源所有对象候选。非法输入或错误依赖报告在 open 前 `Rejected`，内部不变量和清理失败为无 report `Failed`，中断为无 report `Cancelled`。lease、缓冲和工作线程在返回前终结，结果不引用 live bytes。
- **证据、文件和门。** StaticData 主候选只代表实际读取的 Image 字节；嵌套 support 保留 BTF 布局与 Symbol 地址的原值、来源种类、方法和位置，且不抬高独立证据等级。公开 companion 事实及完整来源 attempt 仍在同一报告。`:api` 扩查询／请求工厂、StaticData 输入、source 状态、依赖证据快照和校验，复用已有布局值；`:engine` 改 BTF/StaticData provider、analyzer 调度并退出旧 analyzer；`:android` 只更新 facade/隔离消费者，不改 JNI。真实 A301SO boot 对拍 `init_cred` 完整对象、布局和地址，direct 与 analyzer 两路逐项一致；合成门覆盖多对象部分成功、共享依赖、冲突、缺来源、无 BTF 5.10、坏布局／边界、来源读坏、取消、清理和重入。隔离 JVM/Android Maven consumer 实际调用，publication metadata 不变。完整 profile、Code 布局、E 容量和 Maven Central 保持 `NOT_RUN`。本段为已批准的 C 实施合同；最终适用门记录见下文。

**C 阻断定点修订（2026-11-26；同岗复审已关闭）。**

- **依赖绑定。** `SupportObservation` 增加可选 typed `DependencyLink`（原构造方式等价于空 link）；StaticData 候选的 support 按布局证据组、符号证据组排列，每条 winning dependency evidence 恰对应一条 support；其他 provider 不得附这类 link。每个 link 存完整 `FactQuery`（含 caller key／策略）、唯一可用 `ValueCandidate` 及其全部 `CandidateEvidence`；evidence 自带 `callOrdinal/sourceOrdinal/observationOrdinal`、provider/source/format、probe、位置和原 supports。它随 `ProviderObservation.Candidate.supports` 一起保存在原始 `ProviderReport`，因此单 provider 报告、纯 merge 和 analyzer 都能重建，不能只放在 `StaticDataReport` 外壳。StaticData 执行时与传入的依赖 `FactReport` 逐项全等核对查询、值、策略满足、complete、全部 evidence 及 producer；错误 request、缺失、重复、非 winning 值、错配或额外 link 在打开 Image 前 `Rejected(static.dependency_invalid)`。support 先列布局再列符号，组内按 call/source/observation 排序；每条 support 的原 `probe/value/location/family` 与所映射的单条 evidence 一致，整个组的 link 快照全等且不得缺项／重复，不把多条证据压成一个伪 location；对象值的 `typeName/textRelativeOffset/byteSize` 与两 link 的值相符。公共 `ProviderReport`／`StaticDataReport` 构造校验支持字段、link 内容和对象值的结构一致性；最终 `CombinedFactReport` 以公开 companion facts 和原始 BTF/Symbol attempts 全等核对每个 link 的 evidence 索引与内容，缺失、重复、错配拒绝整个合并。多 call/source 同值证据全部保留，按 `CandidateProjection` 的 call/source/observation 顺序排列；异值是冲突，不选首个。嵌套 support 只解释依赖，不计入独立证据等级。测试包含同值多来源、异值冲突时全部候选及证据仍从最终报告可读、对象无候选且不打开 Image、顺序、篡改和 direct/analyzer 全字段对拍。
- **来源／对象终态真值表。** 请求无依赖键、错误报告或输入不合法：`Rejected`，Image open=0，无 report。依赖全部不可用（包括依赖 `CONFLICT`）：companion 事实仍保留全部候选和证据；对象无候选，StaticData source=`NOT_OPENED`、format=`UNKNOWN`、byteCount=`null`、steps=`[]`、每项 `Unavailable(static.dependency_*)`，provider=`NOT_APPLICABLE`。部分可用且 Image 成功：source=`READY`，可读项 `Candidate`，缺依赖／单对象算术或边界问题为 `Unavailable`，provider=`COMPLETED`；前者 `VALUE/complete=true`，后者 `NO_CANDIDATE/complete=false`。Image open/read/readFully 不足、解压损坏或表级来源坏：source 为相应 `READ_FAILED/SOURCE_CORRUPT`，所有对象候选作废、各项 `Unavailable` 或在硬损坏时 `Failed`，provider 依现有来源状态规则为 `NOT_APPLICABLE/FAILED`；已经读取的对象不保留成功。内部错误／cleanup：无 report `Failed`；取消：无 report `Cancelled`。报告校验放宽 `READY` 混合 `Candidate/Unavailable` 且 terminal=`COMPLETED`，不得用单项 `Failed` 把其它对象的 `complete` 误降；`NOT_OPENED` 只允许上述 tuple，不能伪造已读格式。相应合成门覆盖两个对象中一项缺依赖、另一项越界、lease 短读、source 损坏和取消。
- **旧 API 同批退出。** 旧执行/结果面完整名单：`AndroidKernelAnalyzer`、`KernelAnalysisCoordinator`、`KernelAnalysisInput`、`KernelAnalysisRequest`、`KernelQuery`、`QueryResult`、`KernelAnalysisReport`、`ObjectResolution` 及只服务它们的桥接方法。先在同批测试中用旧 API 对 A301SO 完整对象取证，再用新 direct/analyzer 对拍；通过后删除旧公开入口、旧 DTO 和内部 coordinator，不留下并行结果算法或无 owner 的兼容桥。更新 `0.x` 不兼容 API release note、API surface dump 与 isolated Java/Android 消费者负门，确认旧类／方法不再暴露，新调用能编译运行；若 GhostLock 或其它实际 consumer 仍使用旧面，须在该 consumer 迁移的另批门前保持当前发行版，不以隐式桥伪称完成 C。


**C 设计审查结论（2026-11-26）。** 非作者只读 design-critic 首轮提出 `KSE-C-DEPENDENCY-01`、`KSE-C-FAILURE-02`、`KSE-C-MIGRATION-03` 三项阻断；上述定点修订经同岗复审均 CLOSED，阻断 0／重要 0。用户已批准实施 C；审查不等于生产实现、真实 A301SO 验收、发布或 GhostLock 设备成功。
**C 当前调用结构（已实施）。**

```mermaid
flowchart LR
  Q[AnalysisRequest: object, layout, symbol] --> A[Blocking KernelAnalyzer]
  B[BTF material] --> BP[Caller selected BTF provider]
  S[Symbol input] --> SP[Caller selected Symbol provider]
  BP --> A
  SP --> A
  A --> D[Caller selected StaticData provider with dependency report]
  I[Android boot Image input] --> D
  D --> R[CombinedFactReport]
  R --> L[Layout candidates]
  R --> Y[Symbol candidates]
  R --> O[Object candidates or unavailable reason]
```

**C 批实施与本地验收（2026-11-26）。** 用户在三项设计阻断关闭后明确回复“批准”。`FactQuery.StructLayout` 与对象 companion 工厂、BTF 布局候选、`StaticDataInput.AndroidBootWithFacts/AndroidBootForAnalysis`、依赖证据 link、`NOT_OPENED` 来源状态以及两阶段阻塞 `KernelAnalyzer` 已接入共同 `FactReport`。综合入口保留调用者选择的 provider；同一依赖有异值时保留全部布局／符号候选和证据，对象不可用且不打开 Image。旧 `AndroidKernelAnalyzer` 与 `KernelAnalysis*` 对象结果面在真实 A301SO 对拍后移除；不兼容变更见未发布的 0.x release note。真实 A301SO 的直接三步与 analyzer 逐项结果、来源及 attempt 对拍通过；真实 5.10 boot 无 BTF 时保留 Symbol 事实且 Image 不打开；真实 A301SO 加 GKI ELF 的布局冲突保留两个来源候选；两个可读对象遇 Image 读失败均无候选。校验还覆盖缺失 support 的伪造合并、部分对象成功、调用者 provider 执行及其异常不交付部分报告。最终本地命令 `:api:test :engine:test :android:testDebugUnitTest verifyObjectSourceBoundaries verifyNoCliSurface verifyApiJdeps verifyIsolatedConsumers verifyPublicationMetadata --no-configuration-cache --no-watch-fs --no-build-cache` exit 0；JUnit XML API 34、engine 127（8 项因其它可选 fixture／完整 profile 未提供而跳过）、Android host 13、隔离 Android consumer 9，失败／错误均 0；隔离 Java consumer 编译通过，publication metadata 只在本地 staging 验证。完整 GhostLock profile、厂商原始 legacy LZ4、E 批容量、真实 Android 设备执行、Maven Central 与 GhostLock 集成均未由此门证明。

**D 批已批准设计（2026-11-27；独立审查阻断 0，已实施，最终门见下）。** D 把现有 Code 的窄 `CodeSpEl0Read` 结果迁为可按需消费的原始 AArch64 指令扫描；只提供 caller 指定范围的机器字、TEXT_RELATIVE PC、Image 内偏移和可证明的解码字段，不内置 43499／98260 路线、函数识别、调用图、profile 几何或 SP_EL0 是否使目标可利用的判断。Android arm64-v8a 的 Capstone/JNI 仍是唯一已实现 decoder；普通 JVM 主 artifact 不伪装拥有 native 解码。D 不扩展压缩 Code 来源、ELF Code、物理值，也不承担 E 批的其它路径容量清理。

- **公开入口与 DTO。** Android 门面新增阻塞 `AndroidKernelExtractors.scanCode(CodeInput, CodeRange, KernelRecordSink): ExtractionOutcome<CodeScanSummary>`；实现只委托通用 engine 的一次扫描 owner，并由 Android 提供现有 `Aarch64Decoder.Factory`。`CodeRange(start,end)` 是 caller 声明的半开 TEXT_RELATIVE 范围，4 字节对齐、无符号严格递增；不沿用 legacy `CodeWindow` 的 8192 字节总长上限。范围必须映射到本次 Image 且可被 Java `ArtifactSource.ReadLease` 的有符号长度表示；超界／溢出在读取范围前 `Rejected(INPUT_ACQUISITION)`。`KernelRecord.CodeWord(SourceRef, CodeWordRecord)` 每个位置一条，记录原始 32 位机器字、PC、Image 内偏移以及 `Recognized(Aarch64Instruction)`、`Other`、`Undecoded` 三态；`Aarch64Instruction` 和 typed operand/shift/extend/memory/system-register DTO 是平台无关的不可变 Java 值，由现有内部 decoder DTO 严格转换，不暴露 Capstone 枚举、文本反汇编、JNI handle 或内部 `bridge` 类型。`Other` 和 `Undecoded` 保留原始字但不伪造操作数。`CodeScanSummary` 包含现有 `AnalysisSummary`、所请求范围、发出的 word 数及三态计数；仅当外层 Completed、唯一来源 READY、word 数精确等于范围长度/4 且首条 PC=start、第 n 条 PC=start+4n、末条 pc+4=end、wordCount=(end-start)/4、每条 imageOffset=textImageOffset+pc 均经无符号 checked arithmetic 证明未溢出且最终映射端不超过有效 Image 时，原始字节覆盖完整；语义分析还须按所需指令逐字处理 `Other/Undecoded`，不能把无命中自动解释成不存在。
- **事件、失败和资源。** 同步事件序为 `ProviderBegin → SourceBegin → CodeWord* → SourceEnd → ProviderEnd`。扩展同一 `RecordProtocolSink`：只允许 Code kind 发 `CodeWord`，检查单一来源、相邻 PC 恰差4、起终点、Image 偏移映射、word/count 与 summary 一致；每条记录在对应 `SourceEnd.READY` 且外层 Completed 之前都是暂定的。读取按固定小块进行，既不一次物化整个窗口，也不保留全部指令；来源 read/短读、格式／映射损坏、sink 抛错、中断或 decoder 报硬失败时，不交付可误用的完整覆盖结果，已发记录须由非 READY `SourceEnd` 或无 report outer outcome 作废。`Step.Undecoded` 是该字语义未解码，仍允许原始覆盖成功；`Step.Failed` 为具名 native failure。decoder 在 lease 关闭前关闭；清理失败优先于部分结果，线程与资源均在方法返回前收束。raw Image 和 boot raw payload 的现有识别/映射/来源分类复用一处实现，不复制第二个 header parser；boot 的 `CodeWord.imageOffset` 相对 kernel Image，boot 容器偏移由 `SourceEnd` 的转换步骤说明。
- **迁移与门。** D1 先新增原始扫描并保留现有专用 probe 作为对拍 oracle；随后在 D2 用同一 A301SO `remove_waiter` 可信窗口对拍旧 `CodeSpEl0Read` 的命中 PC、机器字与新 `CodeWord`，在 Android arm64-v8a AVD 上用真实 Capstone/JNI 扫描实际 A301SO boot 输入，记录完整覆盖、未知字和来源终态。只有新调用与隔离消费者可用、上述真实 native 对拍通过后，才同批移除旧 `CodeSpEl0Read`/`CodeReport.spEl0Read`、Android 旧 Code facade 与仅服务旧 probe 的报告/校验分支；受影响的 recognizer 样例和公开 API 负门同步迁移，不留两个生产 Code 判断权威。现有 B 批 `SymbolNeighbor(AFTER)` 可给 caller 一个最近更大符号作为扫描上界，但它不是函数真实终点；无可信窗口或解码不足时 GhostLock 不能从无命中推出适配结论。测试含 0/末尾/非对齐/溢出/超镜像范围，raw 与 boot 的跨块连续性、`Other/Undecoded`、晚期 read 失败的暂定记录作废、sink/中断/cleanup/native 错误、重复或跳 PC 的协议拒绝；实际 A301SO 与 AVD Capstone 的正向指令、word/PC/偏移、覆盖计数对拍，以及隔离 Java/Android consumer、publication metadata 和无 CLI/Android 反向依赖门。若真实 A301SO native 输入或设备门不可用，D2 和旧探针删除保持 `NOT_RUN`，不得以 typed fake 或合成镜像代替。0.x release note 明示不兼容 Code API；不修改 GhostLock production、不上传 Maven。

```mermaid
flowchart LR
  Caller[Caller chooses source and half-open code range] --> AndroidScan[Android scanCode blocking call]
  AndroidScan --> Engine[One Code scan owner: Image mapping and chunked read]
  Decoder[Android Capstone adapter] -->|internal decoder SPI| Engine
  Engine --> Records[CodeWord records: raw word, PC, typed decode state]
  Records --> Sink[Caller sink]
  Engine --> Summary[CodeScanSummary: source state and coverage counts]
  Summary --> Caller
```

**D 实施文件闭包。** `:api` 新增 `CodeRange`、`CodeWordRecord`、平台无关 typed instruction/operand DTO、`CodeScanSummary` 和 `KernelRecord.CodeWord`；`:engine` 新增单一 `CodeScanCoordinator`，通过 `EngineBridge` 取得内部 decoder factory，并扩展 `RecordProtocolSink` 对 Code 记录做顺序和覆盖核对；现有 `CodeExtractionCoordinator` 的 raw Image/boot header 识别与坐标映射提取为同一私有读取组件，D1 旧 probe 复用此组件；`:android` 只在 `AndroidKernelExtractors` 增加入口并注入既有 `AndroidDecoderFactory`。D2 触及 `ProbeSpec`、`ProviderProbeCatalog`、`CodeReport`、`CodeWindow`、`RecognitionCall.Code`、`AndroidKernelRecognizer`、`AndroidCodeProvider`、旧 `CodeExtractionCoordinator` 与其专属 `EngineBridge.extractCode`；仅为旧 Code probe 服务的类／分支删除，BTF/Symbol/StaticData 与通用 Flag 值类型保留。`AndroidKernelRecognizer` 在 D2 继续服务 BTF/Symbol，不再接受旧 Code recognition call；需要 Code 原始事实的 caller 改用 `scanCode`。D2 的旧调用迁移与删除属于同一批准范围，不能提前执行。

**D 公开指令合同定点修订。** `CodeWordRecord(UInt64 textRelativePc, UInt64 imageOffset, int encodedWordLeBits, Decode decode)` 的 `int` 只表示从 Image 按 little-endian 组合所得的原始 32 位位型，不把 Java signed `int` 当地址或有符号指令值；PC 和 offset 均为无符号 `UInt64`。`Decode` 是 sealed `Recognized(Aarch64Instruction)`／`Other`／`Undecoded`：内部 `Step.Decoded` 且 mnemonic 非 `OTHER` 唯一映射 `Recognized`，`Step.Decoded(OTHER)` 唯一映射 `Other`，`Step.Undecoded` 唯一映射 `Undecoded`；内部 `Step.Failed` 不生成记录。`Aarch64Instruction(UInt64 pc, Mnemonic mnemonic, List<Operand> operands)` 只允许现有内部 decoder 的闭合 mnemonic token `MRS/BL/STP/SUB/ADD/CMP/ADRP/LDR/STR/STLR/MOV`，固定长度 4；`pc` 必须等于所属 CodeWord 的 PC。`Operand` 是 sealed `Register/Immediate/PcTarget/Memory/SystemRegister`：Register 保留 0..31 编号、`W32/X64` 宽度、`GENERAL/STACK_POINTER/ZERO` role、`NONE/LSL/LSR/ASR/ROR` shift 及 0..63 amount、`NONE/UXTB/UXTH/UXTW/UXTX/SXTB/SXTH/SXTW/SXTX` extend 及 0..63 amount；与内部 DTO 同样禁止 GENERAL 编号31、特殊 role 非31、同时非 NONE 的 shift 和 extend。Immediate 与 Memory displacement 为 Java signed `long`；PcTarget 为无符号 `UInt64`；Memory 的 index 用 `Optional<Register>` 表示可缺失，base 必有，保留 `OFFSET/PRE_INDEX/POST_INDEX` 和 writeback，tuple 约束与内部 decoder 一致；SystemRegister 保留 `SP_EL0/OTHER`。所有构造器校验、list defensive copy、operand 顺序和 enum token 均由公共 Java 模型固定；内部到公共逐 variant 一对一映射，除 `OTHER/Undecoded` 外不丢字段。现有 22 条独立 raw word/PC typed 向量必须全部穿过新转换层到 `CodeWord` 后逐字段对拍，另有 `OTHER`、`Undecoded`、坏 tuple、PC 不一致及失败负门；不提前增加内部 decoder 尚不支持的 mnemonic。

**D 扫描终态真值表定点修订。** 入口 `Rejected`（null、映射溢出／越界；非法 range 在构造阶段抛模型异常）不发送任何记录、无 summary；映射检查允许先读取 header，但必须在发 `ProviderBegin` 前完成。正常来源发送 `ProviderBegin/SourceBegin/CodeWord*/SourceEnd(READY)/ProviderEnd(COMPLETED)` 并返回 `Completed(CodeScanSummary)`；`Other/Undecoded` 仍各占一个原始 word，计入对应计数，原始覆盖可完整但语义未必完整。来源 open 失败／拒绝、header 或扫描中 read/短读失败分别生成 `SourceEnd(READ_FAILED或DENIED, reason=input.open_failed/input.denied/input.read_failed)` 与 `ProviderEnd(NOT_APPLICABLE)`；格式不支持或空来源为 `FORMAT_UNSUPPORTED/EMPTY + NOT_APPLICABLE`；已识别的 header/结构损坏或目标端序不符为 `SOURCE_CORRUPT/TARGET_MISMATCH + FAILED`，各有原格式状态与具名 reason；这些均返回 `Completed` summary，若此前发出 CodeWord，其来源不是 READY，所有记录仍为暂定且不可提交，coverage=false。此类来源失败在能形成 summary 时必须补发 SourceEnd 和 ProviderEnd，不能任选 outer Failed。

decoder `open` 的 `NATIVE_UNAVAILABLE` 返回无 report 的 `Failed(NATIVE_INITIALIZATION, code.native_unavailable)`；`VERSION_MISMATCH` 为 `Failed(NATIVE_INTEGRITY, code.version_mismatch)`；`OPEN_FAILED/OPTION_FAILED/ALLOCATION_FAILED` 分别为 `Failed(NATIVE_INITIALIZATION, code.open_failed/code.option_failed/code.allocation_failed)`；其它异常 open failure 为 `Failed(NATIVE_INTEGRITY, code.decoder_contract)`。`Step.Failed` 的全部 `Failure` token（含 `NATIVE_UNAVAILABLE/VERSION_MISMATCH/OPEN_FAILED/OPTION_FAILED/ALLOCATION_FAILED/INVALID_PC/ADDRESS_OVERFLOW/DECODE_FAILED/THREAD_VIOLATION/CLOSED/CLEANUP_FAILED`）均为无 report 的 `Failed(NATIVE_INTEGRITY, code.<failure_token>)`；硬 native 错误不得编码为 source miss/corrupt。sink 抛错为无 report `Failed(COORDINATION, scan.sink_failed)`；caller interrupt 为无 report `Cancelled(CALLER_REQUEST)` 且返回时保留中断标志；decoder.close 失败为无 report `Failed(CLEANUP, code.decoder_cleanup_failed)`；lease.close 失败为无 report `Failed(CLEANUP, resource.cleanup_failed)`，两者优先于此前 source/native/sink/cancel 结果但不得清除原中断标志。所有无 report outer outcome 不发送成功 SourceEnd/ProviderEnd，已发记录无条件作废；若错误发生在二者已发之后，仍以 outer outcome 作废记录。summary 仅随 Completed 存在，含唯一 source 的状态、terminal/reason 和各 word 状态计数；`RecordProtocolSink` 核对事件与 summary 的完整一致性，禁止失败后再发 CodeWord。覆盖正负门含单个 4-byte word、跨块、最后 `pc+4=end`、最高可表示映射端及其溢出。

**D2 旧面精确退出补充。** 迁移名单还包括 `EvidenceLocation.CodeWindow/BootCodeWindow/CodeInstruction` 三个旧 probe 专用 variant，以及 `RequestContractValidator`、`ProviderReportContractValidator` 中只服务 `CodeSpEl0Read` 的分支；D2 的 API surface 负门逐名确认它们与 `CodeWindow`、`CodeReport`、`RecognitionCall.Code` 已退出。仍被新 stream 使用的 `ProviderKind.ARM64_DISASSEMBLY` 和通用 `FactValue.FlagValue` 保留。

**D 入口拒绝与双重清理判据。** `CodeRange`/`CodeInput` 的非法构造参数在 Java 模型构造时抛 `ModelConstructionException(INVALID_VALUE)`，尚无扫描调用或事件；已经构造的非 null `CodeRange` 不存在“内部非法范围”状态。`scanCode` 的 null input/range/sink 返回无事件、无 summary 的 `Rejected(REQUEST_VALIDATION, request.invalid/code.null)`；读取 header 后发现范围映射溢出或越过有效 Image，返回无事件、无 summary 的 `Rejected(INPUT_ACQUISITION, input.invalid/code.mapping_out_of_range)`，两种映射错误共用这一 stable detail。decoder.close 与 lease.close 同时失败时，按终结顺序优先报告 `Failed(CLEANUP, code.decoder_cleanup_failed)`；lease.close 失败仅作为内部 suppressed 诊断，不写公开结果或日志。若 decoder.close 成功而 lease.close 失败，报告 `Failed(CLEANUP, resource.cleanup_failed)`；二者都优先于此前的 source/native/sink/cancel 结果并保留原有 interrupt flag。负门分别覆盖非法构造、三个 null 入参、映射溢出/越界、双 cleanup 同现和单独 lease cleanup。

**D 批实施状态（2026-11-27）。** D1 阻塞 `scanCode` 公开入口、`CodeWord` 原始流、typed 解码 DTO、单一 Image/boot 映射读取和协议检查已实施。D2 门在 Pixel_5 arm64-v8a AVD 上用真实 A301SO `boot.img` 和 Capstone/JNI 检查 `[0x17773f0,0x1777904)`：外层 Completed，唯一来源 READY，`325` 个机器字完整覆盖，命中 PC=`0x1777430`、原始字=`0xd5384114`，与旧 `CodeSpEl0Read` 的 PC/word 一致；此对拍在旧接口删除前实际通过。随后删除旧 Code probe/report/recognizer 面、专属实现及证据位置。主库仍为三模块工作树；E–F、Maven 发布与 GhostLock 集成未获本轮实施批准。本地版本为 `0.1.0-SNAPSHOT`；实际输入为 `A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`（47,517,696 bytes，SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`），请求为该 `CodeRange`，不把 fingerprint 放入 Java report。最终 `KSE_TEST_BOOT_IMAGE=... ./gradlew :api:test :engine:test :android:testDebugUnitTest verifyObjectSourceBoundaries verifyNoCliSurface verifyApiJdeps verifyPublicationMetadata --no-configuration-cache --no-watch-fs --no-build-cache --quiet` exit 0；此前同批 `verifyIsolatedConsumers` exit 0。JUnit XML API 35/0失败/0错误/0跳过，engine 123/0/0/13，Android host 13/0/0/0，隔离 Android consumer 9/0/0/0，隔离 Java consumer 编译与本地 publication metadata 通过。跳过项是其它可选输入或 host 环境测试，本次真实 A301SO code parity test 未跳过。旧接口删除后的 arm64-v8a AVD `CapstoneAndroidLoadTest` 6/6 通过，包含上述真实镜像扫描与 22 条 typed 向量。

```mermaid
flowchart LR
  Caller[Android caller] --> Facade[AndroidKernelExtractors.scanCode]
  Facade --> Scan[Engine CodeScanCoordinator]
  Scan --> Map[Shared raw Image and boot mapping]
  Scan --> Decode[Android Capstone decoder]
  Scan --> Stream[CodeWord to caller sink]
  Scan --> Summary[CodeScanSummary]
```

**D 设计审查结论（2026-11-27）。** 同岗非作者只读 design-critic 首轮指出 `KSE-D-AUTHORITY-01`、`KSE-D-DTO-02`、`KSE-D-TERMINAL-03`、`KSE-D-COVERAGE-04` 四项阻断与 `KSE-D-MIGRATION-05` 一项重要；上述定点修订经同岗两次复审全部 CLOSED。审查输入快照 SHA-256=`5672b3866ea5cdd20f912ea53116937ae2508ca8eedb88f1eaf233eaa283fa6f`，结论为可进入仅 D 批实施批准 gate，阻断 0／重要 0／建议 0；用户随后明确回复“批准”，授权 D1/D2 按已审门逐步实施。设计审查不证明生产实现、真实 A301SO/AVD native 验收、发布或 GhostLock 设备成功。

**E 批入口与分批（2026-12-02；E3c 已获批准并完成，E3b 仍 OPEN；E4a 设计审查阻断0，待用户批准）。** 用户要求基础设施库移除任意固定额度，使用流式读取和输出，使正常 Linux kernel 的已支持处理在合理资源内完成；保留格式边界、真实来源长度、算术／Java 可表示性检查、取消与资源失败。本节取代 §2572 起的 K5 旧流式实施入口；旧首批 raw BTF 审查和批准不自动授权本节生产改动，实施前的 `BtfStreamInput.Raw` 与部分 BTF reader/index 代码当时仅为未接通的现状，不能作为 E1 的完成证据。E1 先关闭 raw BTF 直接标量路径；E2 关闭 BTF 布局、boot/Image/ELF/sysfs 转换与压缩路径；E3 关闭 Symbol 文本／ELF／内嵌 kallsyms 和 Code 范围路径；E4 关闭 StaticData、初始化对象、综合入口、merge 与公开请求／报告模型的固定数量门；E5 用不同规模真实 kernel、超旧额度的有效合成输入和 Android 峰值内存收尾。通常每一子批通过自己的适用门后才进入下一子批设计／实施；E3c 已经用户批准先于 E3b 收尾并通过本地门。2026-12-02 用户要求将 E4 中不依赖 E3b 的设计与子批实施依赖单独审查；拟议 E4a 仅为公开请求／报告固定计数及纯 merge，已完成本节作者自检与非作者 design-critic（阻断0），用户于 2026-12-02 明确批准 E4a 实施，故可在 E3b OPEN 时按本子批适用门执行。当前仅开放 E4a 用户实施批准 gate，未获批准前不解除生产顺序门。StaticData／初始化对象的读取与 owner 改造另列 E4b 后继设计；AndroidBoot 现场 Symbol→analyzer 真实验收、E4 总门、E5、F 发布与通用容量门继续等待 E3b 完成。E1 的通过不代表整个 E 完成。E 不更改 Maven 坐标、Android native decoder、GhostLock profile 或 F 批发布拓扑。

**E1 真实调用与合同。** Caller 已取得 raw BTF 字节来源时，用同一个阻塞 BTF provider 选择 `BtfInput.Raw(ArtifactSource, BtfTarget)`，再调用 `KernelExtractors.scan(AnalysisRequest, new ProviderCall<>(KernelExtractors.btf(), input), KernelRecordSink)`；返回 `ExtractionOutcome<AnalysisSummary>`。`Raw` 固定声明 `SourceKind.RAW_BTF`，验证成功时检测格式为 `DetectedFormat.RAW_BTF`；它不代表 sysfs、boot/Image 或 ELF 来源，也不把这些容器转换藏入 provider。同一 provider 的 `BtfInput.Materials(List<BtfMaterial>)` 承接现有显式转换结果，并继续提供 `extract` 的紧凑不可变 `ProviderFactReport`。为让 `Raw` 和 `Materials` 共用 `KernelEvidenceProvider<BtfInput>`／`KernelStreamingProvider<BtfInput>`，本批将现有 `KernelExtractors.btf()` 的输入泛型迁为 `BtfInput`；`BtfStreamInput.Raw` 被其取代并退出公开面，不并存两个 BTF provider。Android 门面只委托同一纯 JVM provider。`extract(Raw)` 和 `extract(Materials)` 均返回紧凑完整报告并复用同一 BTF 查询核心，仍可能因完整报告构造受现行公共报告额度限制；`scan(Materials)` 在 E2 前沿用明确标记的 eager 重放适配，不冒充来源流式读取。E1 的无任意额度承诺只覆盖 `scan(Raw)` 三种直接标量 `MemberOffset`、`TypeSize`、`EnumValue` 的来源解析与输出；`StructLayout`／其它查询在首次 source open 和首次 sink 事件之前 `Rejected(REQUEST_VALIDATION, btf.stream_scalar_only)`。E2 再解除布局限制。其它 BTF 来源先调用现有显式转换函数并走 `Materials`，直到 E2 的来源专用流式路径落地。

**E1 唯一解析与容量。** `BtfByteReader.Memory/Source` 继续是同一 BTF header、type、string 验证与查询核心的两种读取适配；raw 扫描使用每次调用自己的 `ReadLease` 和总计不超过 1 MiB 的固定读取缓存（两个 512 KiB 槽，避免 type 与 string 交替访问时反复读取），不构造完整 `BtfData`、完整字符串表、完整 type 对象表、完整候选列表或已发记录列表。由已验证 header 的 `type_len/str_len`、来源 `size()` 和 checked-long 算术界定可读区；每 128 个 type 保存一个 offset checkpoint，按 1024 个 long 分页。该索引是 `O(typeCount/128)`，不是固定驻留：u32 `type_len` 最多 4,294,967,295 字节、每个 type 至少 12 字节，故最多 357,913,941 个 type、2,796,203 个 checkpoint、2731 页；纯有效 long payload 最多 22,369,624 字节，按整页分配为 22,372,352 字节。在 64-bit JVM/ART、引用不超过 8 字节、数组头不超过 64 字节的明确布局前提下，2731 个整页和顶层引用数组合计不超过 22,569,048 字节；目标 Android/JVM 的实际布局和峰值另行实测，不能将这个条件上界当通用保证。页数、数组长度、偏移和分配大小均先做 checked 算术；超 Java 可表示范围形成 `SourceState.LIMIT_EXCEEDED` 和 `ProviderEnd.FAILED`，可捕获且清理能够完成的分配失败形成无 summary 的 `Failed(FailureStage.RESOURCE, resource.allocation_failed)`，不得写成 `BTF_CORRUPT` 或 `Completed`。`FailureStage.RESOURCE` 是本批新增的公开枚举值；进程级 OOM 无法承诺可恢复 typed outcome。请求名称先去重，一次完整 type 顺扫建立最小命中 type ID／offset 索引；同一来源完整扫描次数不随查询数增加；成员路径通过显式工作栈和 `(typeId,pathIndex)` cycle 检查，移除 64 层深度门，迭代结果按请求和 BTF 声明顺序输出。每个 probe 的在线归并状态只保留最多两个不同的标量值、最小 candidateRef、候选出现与失败标志；probe 成功闭合时才把该状态归入 fact，probe 失败则丢弃其暂定状态。多于两个不同值仍是 Conflict，不为计算数量收集其余值。内部工作量目标为 `O(验证的来源字节 + 已请求可达 type/成员 + 已发记录)`；峰值驻留包含固定读取窗口、稀疏 checkpoint、请求自身、命中索引和当前可达路径，但不驻留完整 BTF、完整候选或完整事件。`ByteChunk` 的窗口大小不是来源总量上限。E1 仅移除 `scan(Raw)` 的旧 BTF 字节、type、string 与 candidate/event 驻留额度；`AnalysisRequest` 的 1,048,576 项公开列表门、其它公开请求／报告／对象数量门和 eager 路径仍留 E4，不宣称 E1 可接受任意查询数。BTF header、type ID/u32 长度、Java 数组索引、checked arithmetic、实际 lease 长度与 cycle 是必要保护。解析与 sink 在 caller 当前线程完成，中断在分块及 type/路径循环检查，返回前关闭 lease；没有公开 Future、计时器或轮询。

**E1 输出、失败及收敛。** 复用现有 `KernelRecord` 与 `RecordProtocolSink`，按 `ProviderBegin → SourceBegin → ScalarCandidate/SourceProbeState → SourceEnd → ProviderEnd → FactEnd` 交付；每个 candidate 到其 probe 与来源最终成功前均为暂定。一个 probe 在已发 candidate 后遇坏类型时允许一次 `SourceProbeState.FAILED` 作废该 probe 的先前 candidate，`MISS/UNAVAILABLE` 仍只允许零 candidate；来源最终非 `READY` 时其全部 candidate 作废。现行 `FactEnd.Conflict` 的 `distinctValueCount` 不是调用者做冲突判断的必要信息，且现有重放路径甚至可能传入候选条数而非不同值数；E1 将它收敛为只有 fact ordinal/key 的 `Conflict` 终态，候选值及证据仍由前面的记录交付。新版 `RecordProtocolSink` 为每个 source/fact/probe 只保存两个不同的标量值和最小引用，拒绝无来源引用、错 fact/probe ordinal、重复终态、FAILED 后再发 candidate、错误 FactEnd 或缺失终态；不保存完整事件日志。旧 `KernelScan` 重放路径也按同一无 count 合同发 Conflict，0.x release note 明示此公开变更。来源 open/read/denied、格式不支持或损坏返回有相应 SourceEnd/ProviderEnd 的 Completed summary；sink 抛错为无 summary `Failed(COORDINATION)`，中断为保留中断标志的 `Cancelled`，lease 关闭失败优先为无 summary `Failed(CLEANUP)`，此前全部事件不可提交。null／不支持的 request/input/sink 在打开前无事件 `Rejected`。`Completed` 只说明事件账本闭合；caller 必须检查来源终态与 FactEnd 后使用候选。E1 不引入第二套归并算法：现有 BTF eager 收集与新 stream 均调用同一 type/query 核心；其结果在共同可表示的请求上逐候选值、证据、顺序和终态对拍。0.x release note 说明 `btf()` 输入泛型、`FactEnd.Conflict` 和 `FailureStage.RESOURCE` 的迁移。

**E1 raw BTF 终态真值表。** 该表只作用于 E1 的单个 `Raw` 来源和每个事实唯一一个 BTF 标量 probe；不重定义现有多来源 eager/merge 的归约。`SourceBegin.kind` 必须为 `RAW_BTF`，成功的 `SourceEnd.format` 必须为 `RAW_BTF`；失败前尚未识别时允许 `UNKNOWN`。一个 probe 有 candidate 时不得再报 `MISS/UNAVAILABLE`，可以报一次 `FAILED`；`FAILED` 后不得再发该 probe 的 candidate。`SourceEnd` 必须出现一次；只有其状态为 `READY` 且该 probe 未 `FAILED`，其 candidate 和 `FactInvalidReason` 才有效。否则它们连同 winner、证据等级与策略贡献全部作废，不能据暂定值结束为 `Value/Conflict/Invalid`。

| 当前事实的最终 source/probe 条件，按本表从上到下判定 | 对应 FactEnd |
|---|---|
| `READY`，本 probe `FAILED`，此前 candidate 可有可无 | `Failed` |
| `BTF_CORRUPT`／`BTF_AMBIGUOUS`／`SOURCE_CORRUPT`／`TARGET_MISMATCH`／`LIMIT_EXCEEDED` | `Failed` |
| `BTF_ABSENT`／`FORMAT_UNSUPPORTED`／`EMPTY`／`READ_FAILED`／`DENIED`／`NOT_OPENED`；不得保留 candidate | `Unavailable` |
| `READY`，本 probe 未失败，但有有效 `FactInvalidReason` | `Invalid(reasonCount=有效原因记录数)` |
| `READY`，无有效原因，至少两个不同的有效标量值 | `Conflict` |
| `READY`，无有效原因，恰一个不同的有效标量值 | `Value` |
| `READY`，无有效原因、无有效值，且本 probe `MISS` | `Missing` |

`ProviderEnd` 按整个调用汇总，不能按一个事实决定：source 为上述硬失败状态则 `FAILED`；为上述软不可用状态则 `NOT_APPLICABLE`；为 `READY` 且任一事实的 probe `FAILED` 则 `FAILED`；为 `READY` 且所有 probe 均未失败则 `COMPLETED`。因此一个事实的 `Value` 可以与另一个事实失败导致的 `ProviderEnd.FAILED` 共存，但该 `Value` 仅保留事实和候选信息，不可提交使用；caller 可用条件必须同时满足 outer `Completed`、该 source `READY`、本 probe 未失败、`ProviderEnd.COMPLETED`、该事实 `Value.policySatisfied=true`。这与现行 `CandidateProjection` 在 provider terminal 非 `COMPLETED` 时令所有事实 `complete=false`、`FactResult.usable()` 要求 complete 的规则一致。`RecordProtocolSink` 仍验证两事实终态及全局 terminal 的真实汇总，不因 A 的 `Value` 错误要求全局 `COMPLETED`；验收增加 A `Value` + B `Failed`、`ProviderEnd.FAILED`、A 不可用的 stream/eager 对拍。`READY` + 无 candidate、无 `MISS/FAILED` 的缺失 probe 记录属于协议错误，不自行推断 `Missing`。`READY` + `UNAVAILABLE`、非 READY + `MISS`、非 READY + 与该行不兼容的 probe 终态、错误 ProviderEnd 均属协议错误；非 READY 可发 `UNAVAILABLE`（软失败）或 `FAILED`（硬失败）作为原因记录，但来源最终状态是本表唯一裁决者。成功 source 的每个 probe 必须以 candidate、`MISS` 或 `FAILED` 闭合。`Invalid` 的原因记录数用 checked-long 计数，0 不合法；目前直接 BTF 事实仅接受现行类型／约束验证产生的原因，因错误可重复出现而逐条计数，不用无限 distinct 集合。`Conflict` 的在线 reducer 只需保存前两个不同值；第三个及后续异值仍发给 caller，但不扩大状态。`Value.winner` 必须是所有有效同值 candidate 按 `(sourceOrdinal,probeOrdinal,candidateOrdinal)` 字典序最小的引用；本批每事实只有一个 BTF recipe，因此 `VerificationLevel.SINGLE_SOURCE`，`RequireIndependentFamilies(1)` 才满足策略，较高 minimum 或 `AllowIndependentRecipes` 均不满足。校验器不信任 provider 的 FactEnd，而独立从同一事件重算值、最小引用、等级、策略和 source/provider 兼容性；每个 probe 最多保留两个不同值、最小引用、状态及计数。现有其它 scan 模式维持各自既有协议，仅 `Conflict` 去除 count 的公开构造合同共同迁移。

**E1 验收和后继触发。** JVM 与 arm64 AVD 各运行小型有效 raw BTF、正常真实规模 raw BTF，以及分别越过旧 128 MiB 整表门和 1,000,000 type 门的有效 raw BTF fixture；超旧门 fixture 保持少量输出，不用超大公开 request 绕过 E4 边界。另测 0/1/边界 header、截短读、假巨大长度、type cycle、超过旧 64 深度的有效路径、checkpoint 第 1024/1025 条及第 2730/2731 页边界、u32 最大值的 checked 上界计算、同名多候选、candidate→`FAILED`、晚期 source 失败、重复同值、第三异值、错误 winner/level/policy/terminal、sink 抛错、中断、双重失败时 cleanup 优先与 lease 恰关一次。真实 A301SO、AVD live BTF、GKI ELF 中抽出的 raw BTF 在相同请求下对拍现有 BTF 值及 raw 来源证据；boot/ELF/sysfs 原来源身份只由各自 `Materials` 路径保留。测试内部采用确定性的 parser/chunk/checkpoint 阶段观测钩子或平台 profiler，覆盖首个 candidate 前、全部事件之间与 cleanup 前；记录每次最大 reader 读取、checkpoint/page 峰值、命中索引和路径工作栈峰值、Java heap 与适用 native 高水位、完整 type pass 数、lease 数、已发事件数。该观测不进入公共接口、不靠轮询；JVM 和 AVD 验收均断言一次 lease、读取缓存合计不超过 1 MiB、无完整 `BtfData`／candidate list／event list，能使偷偷整表物化的实现失败。有效超旧 parser 门输入必须成功，非法格式必须维持对应 typed 终态；不把某个任意峰值数额设成新的输入额度。仅构建成功或单一 A301SO 通过不能关闭容量门。公共 API、engine、Android host、隔离 Java/Android consumer、publication metadata 与无 CLI／反向依赖门按改动面重跑。E2 的 boot/压缩转换、布局树、E3 Symbol、E4 公开请求／报告额度和综合结果与最终 E5 容量声称继续 NOT_RUN。工程规范 §6 中“库版本内置的有界解析预算”在 E 子批实施时须定点改为格式派生边界、分块工作集和真实资源失败，不能让旧任意额度从规范反向恢复。

**E1 设计审查结论（2026-11-27）。** 非作者只读 critic 对终态真值表、容量范围、稀疏索引驻留、JVM/Android 高水位验收及 Raw 来源种类作定点复审；四项原阻断与来源字段缺口均关闭，最终阻断 0／重要 0／建议 0。只开放 E1 用户实施批准 gate；生产代码、超旧门 fixture、真实 BTF 和 Android 峰值尚未验证，E2–E5 不因此获实施批准。

**E1 实施与本地验收（2026-11-27；E1 关闭）。** 用户明确批准 E1 后，公共 BTF 输入合为 `BtfInput.Raw/Materials`，raw 标量 scan 已由一个来源 lease 分块读取并同步发出候选与终态；旧 `BtfStreamInput` 退出。读取缓存为两个 512 KiB 槽；type 名称先按请求名称哈希建立命中索引，避免每个 type 与所有查询逐个比较；成员路径改为迭代栈。`FactEnd.Conflict` 移除冗余数量，增加 `FailureStage.RESOURCE`，0.x release note 已记录。真实 A301SO boot 的 raw BTF 切片、GKI ELF 的 `.BTF` 切片及 Pixel_5 BTF 快照在 size/member 查询上与紧凑 provider 报告对拍通过；BTF scan 定向 JVM 测试 16 项、raw 协议伪造测试 2 项，失败／错误／跳过均 0；覆盖 checkpoint 第 1024/1025 条实际页分配、2730/2731 页与 u32 上界的解析器页数计算、超过旧 64 层的成员路径、已发候选后的读失败与同名坏类型作废、同值重复／第三异值冲突、匿名类型循环、空输入及截短／假巨大 header。有效 129 MiB 字符串表与 1,000,001 type 的虚拟输入在 JVM 和 Pixel_5 arm64 AVD 均通过；AVD 仪器测试 2 项、失败／错误／跳过 0，使用预先放入 `/data/local/tmp` 的真实 Pixel_5 BTF 快照，因为该 AVD 的应用进程无法读取 `/sys/kernel/btf/vmlinux`。JVM 定向测试断言单 lease、读取缓存不超过 1 MiB、三次完整 type pass；AVD 同进程采样的 Java heap 已用量峰值分别为真实 Pixel_5 BTF 200,605,136 字节、129 MiB 字符串表 32,519,344 字节、1,000,001 type 8,544,360 字节；对应 native heap 峰值至多 9,192,384 字节，单次读取至多 524,288 字节；AVD 内部容量复测两类大输入的缓存峰值均为 1,048,576 字节，checkpoint 分别为 1 与 8 页，完整 type pass 均为 3。JVM 测试进程两类超旧门输入的已用 heap 峰值分别为 266,787,808 与 331,035,008 字节，缓存峰值均为 1,048,576 字节，checkpoint 页分别为 1 与 8。上述是测试进程的采样已用量，不是单次解析的增量分配或跨设备保证。最后一次 engine 全套 141 项、失败／错误 0、跳过 6 项可选样本；API 35 项、Android host 13 项（均无跳过）、本地发布 metadata、隔离 Java/Android consumer 与无 CLI／源码边界／API jdeps 均通过。构建目录出现带编号的重复生成文件时，按用户本轮指示分别执行 Gradle 模块 `clean` 后重跑；根 `build/test-input` 真实样本未清理。E1 适用门按已审判据关闭：第 2730/2731 页和 u32 上界验证的是解析器实际使用的 checked 页数计算，第 1024/1025 条验证了实际页分配；没有执行接近 4 GiB 的整表解析，不能外推该极值的运行时间或 Android 驻留。E2–E5 仍 `NOT_RUN`。

```mermaid
flowchart LR
  Caller[Caller owns raw BTF source and typed request] --> Input[BtfInput.Raw]
  Input --> Provider[One blocking BTF provider; E1 raw scalar scan implemented]
  Provider --> Reader[Validated chunked BTF reader]
  Reader --> Core[One type and query core]
  Core --> Stream[Provisional scalar records to caller sink]
  Core --> Summary[Final source and fact terminals]
  Prepared[BtfInput.Materials from explicit conversion; eager replay] --> Provider
  Selected[Explicit scanFrom boot / Image / ELF / sysfs; E2a implemented] --> View[Per-call BTF view, scratch for compressed Image]
  View --> Core
```

**E2 设计与状态（2026-11-27；E2a 已批准实施并通过适用门，E2b 已获实施批准并通过本地与 AVD 适用门）。** E2 按依赖拆成 E2a「非 raw 来源的标量流式扫描」和 E2b「布局结果流式扫描」；E2b 已关闭设计阻断并经用户单独批准实施。旧 `KernelBtfConversions.from*` 将整个 BTF 拷贝到 `BtfData`，旧 eager 路径的 `ArtifactResolver` 对压缩 Image 用完整 `DecodedKernelImage.bytes`，`BtfIndex.structLayout` 用 `allRecords().filter` 与递归 `LayoutType.StructType` 构造全树，且有深度 16、数组元素数 64、解压后 Image 128 MiB、BTF 表 `BtfData.MAX_BYTES` 和 temporary bytes 门。这些现状只说明 E2 的改动点，不能计为 E2b 验收。

**E2a 调用合同与来源边界。** 保留 `KernelExtractors.btf().scan(request, new BtfInput.Raw(source,target),sink)` 及旧的 `KernelBtfConversions.fromRaw/fromSysfsVmlinux/fromAndroidBoot/fromArm64Image/fromVmlinux` 紧凑材料入口，旧入口的 eager 限制留在 E4 处理并在文档标明。增加明确命名的阻塞方法 `KernelBtfConversions.scanFromSysfsVmlinux(request,source,target,sink)`、`scanFromAndroidBoot(...)`、`scanFromArm64Image(...)`、`scanFromVmlinux(...)`，均返回 `ExtractionOutcome<AnalysisSummary>`；调用者选择来源路径，方法内部仅转换出本次调用拥有的随机读取 BTF 表视图，再复用 E1 的同一个 BTF 查询核心和 `KernelRecord` 终态协议。无公开 `PreparedBtf`、长期会话、Future 或自动探测分派；BTF provider 仍只解析 BTF 表，不承担 boot/ELF 格式识别。`SourceBegin.kind` 保留调用者选择的 `SYSFS_BTF_VMLINUX/ANDROID_BOOT/ARM64_IMAGE/ELF_VMLINUX`；`SourceEnd.format` 是根来源实测格式，`conversionSteps` 逐步记录 boot kernel slice、gzip/legacy LZ4 解压、Image BTF slice 或 ELF `.BTF` section；不因源不同重写候选值，也不计算来源摘要或同核身份。`scanFrom*` 的 sink 只接受本次调用内同步事件；outer outcome 返回后所有读取资源已终结。E2a 对 `StructLayout` 仍在开源前 `Rejected(REQUEST_VALIDATION,btf.stream_scalar_only)`，E2b 再解除，避免把 eager 布局伪称流式。

**E2a 实现与资源判据。** 将 boot header、ELF section、Image header 与 BTF 候选发现改为基于来源 `ReadLease` 的 bounded slice reader，不创建完整内核或 BTF `ByteArray`。未压缩 boot/Image/ELF/sysfs 都在一个来源 lease 上以 checked-long 的 `(base,length)` 视图读表。gzip/legacy LZ4 仅对调用者已选中的 kernel payload 解压；使用已有分块 `decodeTo` 写入一次调用独占、可随机读的私有 scratch 文件，然后在 scratch 中寻找 BTF，最终先结束 BTF reader，再关闭 scratch channel、删除 scratch，最后关闭来源 lease。现有 `ScratchImage` 的单 owner、权限和异常清理语义可复用；容量只由真实源长度、格式字段、checked arithmetic、磁盘/内存实际可用性与 Java 可表示性界定，不以 `maxArtifactBytes/maxTemporaryBytes/MAX_IMAGE_BYTES` 或固定 header/padding 总字节数作任意拒绝。保留 gzip CRC/ISIZE 与 legacy LZ4 block 格式自身的长度边界和非法回引用检查；ISIZE 是模 2^32 校验，不是解压总量门。LZ4 单块固定工作缓冲来自该格式的块规则，不限制块数或整张 Image。读失败、损坏、格式不支持、目标不匹配、真实资源耗尽与 cleanup 失败仍用 E1 已有 typed terminal/outer failure 区分；中断在读取、解压、发现及扫描循环检查，不发出已终结后的事件。源或 scratch 的最终失败使此前候选暂定无效，cleanup 失败优先于已有 summary。`scanFrom*` 的 BTF core 与 `scan(Raw)` 用同一查询算法，不能复制第二份 parser。

**E2a 公开入口矩阵与兼容。** JVM 新四个 `scanFrom*` 方法由 `KernelBtfConversions` 持有；Android 同名四方法由 `AndroidBtfConversions` 只委托 engine 同一实现，不独立维护格式解析。`KernelExtractors.btf().scan(BtfInput.Raw)` 继续只接 standalone raw BTF；`KernelExtractors.btf().scan(BtfInput.Materials)` 继续现有 eager replay；五个既有 `from*` 继续返回 `BtfConversionOutcome`，不自动改为流式。E2a 的四个 `scanFrom*` 与 `scan(Raw)` 对三种标量查询发相同 `ScalarCandidate` 协议；对 `StructLayout` 都在 open/sink 事件前拒绝。`scan(Materials)` 遇 `StructLayout` 仍按现有 `FactCandidate(StructLayoutValue)` 重放，不转换成布局事件。E2b 的统一 layout 记录合同未冻结，E2a 绝不声称 layout 已流式；E2b 须再经独立审查和单独用户批准。

**E2a 压缩接受谓词。** 只删除总 Image、gzip 可选 header 和尾部零填充的固定字节额度，读取最多走到 caller 选定 payload 的真实末尾，且每一步 checked-long。其余现行 grammar 保留：gzip 只接受一个 `CM=8` 的 deflate member，`CM!=8` 为 `FORMAT_UNSUPPORTED/input.compression_unsupported`，FLG 保留位必须为 0，FEXTRA 长度由 u16 字段给出，FNAME/FCOMMENT 必须在 selected payload 内找到 NUL，FHCRC 若出现必须匹配，deflate 必须结束，CRC32 必须匹配，ISIZE 与总解压字节数的低 32 位相等；单个 member 后允许任意长度全零填充，紧接第二 gzip member 为 `FORMAT_UNSUPPORTED/input.compression_unsupported`，其它非零尾部为 `SOURCE_CORRUPT/input.compressed_corrupt`。legacy LZ4 只接受一个 legacy frame；每个 block 的解码长度不超过 8,388,608 字节，编码长度不超过 `8,388,608 + floor(8,388,608/255) + 16` 字节（checked arithmetic）；MAX 与 MAX+1 均入负门，块数和总 Image 不受固定额度；短块之后非终止块、非法回引用、截短块、错误长度和终止前 EOF 为 `SOURCE_CORRUPT/input.compressed_corrupt`，已识别的第二 legacy/modern frame 为 `FORMAT_UNSUPPORTED/input.compression_unsupported`，有效终止后允许任意长度全零填充，非零尾部为 `SOURCE_CORRUPT`。保持现行可接受的 EOF 结束及零长度终止两种 legacy 结尾；offset=0 的合法编码兼容不得误拒。新设计不扩大到 multi-member gzip、modern LZ4 或多 frame。格式字段/checked 算术无法表示才是 `LIMIT_EXCEEDED`；旧额度触发的 `input.compressed_limit` 不得用于有效总量、header 或 padding。以上逐项是负门用例，不靠只有 happy-path 的对拍。

**E2a owner 与失败矩阵。** 每次调用的 owner 树固定为：engine call 拥有 source lease；若压缩，source lease 内层拥有 decoded Image scratch；若发现 BTF，在 scratch 或 source 的 bounded view 内层拥有 BTF reader；scan sink wrapper 不拥有 caller sink。正常和异常均逆序关闭 BTF reader、scratch channel、删除 scratch 文件/目录、source lease；每个终结动作都尝试一次，即使前一动作失败。源 open/read 权限或 I/O 失败作为可识别来源终态 `DENIED/READ_FAILED` 并在可清理时返回 `Completed(summary)`；格式/校验失败为对应非 READY `SourceEnd` 和 `Completed(summary)`；scratch create/write/read/disk-full 是本次调用的资源失败，返回无 summary `Failed(RESOURCE,resource.scratch_failed)`，不伪装为来源缺失；sink 抛错为无 summary `Failed(COORDINATION)`；中断为保留中断标志的 `Cancelled`。任一 reader/channel close 或 scratch delete/source lease close 失败均使 outer 成为无 summary `Failed(CLEANUP)`；其它已经发生的失败只作 suppressed 诊断，若多个 cleanup 同时失败，以逆序第一个失败为公开主因，后续 cleanup 失败也作 suppressed，不覆盖主因。所有已发候选在 outer 非 Completed 或来源非 READY 时均不可提交；不得因失败而发伪造的成功终态。成对注入 source read+scratch delete、sink 抛错+source close、interrupt+scratch close、scratch write+source close，断言所有资源均尝试清理且唯一主因符合此矩阵。

**E2a 格式范围。** 本批沿用现行已支持格式：Android boot v3/v4、ARM64 Image、ELF vmlinux、raw/sysfs BTF、单成员 gzip 与 legacy LZ4。UEFI、vendor_boot、其它 boot 版本和新压缩格式须另行设计，不因移除额度而声称支持。

**E2b 目标及兼容（设计独立复审阻断 0；已获实施批准并落地）。** `FactQuery.StructLayout` 仍请求一份完整结构布局。E2b 只改变 `scan(BtfInput.Raw)` 与 E2a 四条来源专用 `scanFrom*` 对此查询的结果表达：同步向 caller sink 发送一棵树的不可变 Java 事件，最后返回 `ExtractionOutcome<AnalysisSummary>`；`FactEnd.Value.winner` 引用其中一份完整候选，summary 不装布局树。`scan(BtfInput.Materials)`、紧凑 `extract`、`BtfReport.layoutOf` 和 `FactValue.StructLayoutValue` 保持旧对象合同及其原有限制；新流式逻辑值不保证可转成旧 `LayoutType`，caller 可选择自己收集并承担其内存成本。三个既有标量查询的记录与终态不变；不同查询可在一次阻塞调用内共存。布局事件不是 `ScalarCandidate` 或 `FactCandidate`，不得伪装成紧凑对象。`FactQuery.StructLayout.valueClass()` 仍为紧凑路径的类型声明，scan 以查询种类而非 `valueClass()` 选择流式投影；本批不改查询对象和紧凑报告 API。

**E2b Java 记录合同。** 在 `KernelRecord` 增加六个不可变 record：`LayoutCandidateBegin(String factKey, ProbeSpec.BtfStructLayout probe, CandidateRef candidate, EvidenceLocation location)`、`LayoutTypeBegin(CandidateRef candidate, LayoutShape shape)`、`LayoutMember(CandidateRef candidate, String name, UInt64 bitOffset, int bitWidth)`、`LayoutTypeEnd(CandidateRef candidate)`、`LayoutCandidateEnd(CandidateRef candidate)`、`LayoutCandidateAbort(CandidateRef candidate, StableCode reason)`。`LayoutShape` 是公开 sealed 接口，只有 `Struct(String name, UInt64 byteSize, int memberCount)`、`Array(UInt64 count)`、`Integer(int widthBits, boolean signed)`、`Pointer()`、`Unsupported(StableCode reason)` 五种不可变 record；它只表达当前节点，不持有 child。`memberCount` 是 BTF vlen，范围 0..65535；`count` 与 `byteSize` 是无符号 u32，以 `UInt64` 承载并在构造器拒绝超过 `0xffff_ffff`；`bitOffset` 是 BTF 成员精确位坐标（u32，以 `UInt64` 承载），`bitWidth` 为 0..255，不能先除以 8；`widthBits` 只接受 8/16/32/64。`name` 非 null，允许 BTF 匿名成员／匿名 struct 的空字符串；沿用现行 BTF 名称解码行为，公开字符串按 Java UTF-16 code unit 序列判等，不新增严格 UTF-8 拒绝；`Unsupported.reason` 非 null 且使用现有稳定原因码，包括类型循环、匿名成员、重复成员、位域／类型不支持；`Abort.reason` 为实际失败码。所有 ref、probe、location、shape 非 null。record 构造器拒绝越界和空必填项，跨 record 的父子、序号与终态关系由独立协议校验。`ProbeSpec.BtfStructLayout` 为现有布局 probe 变体，不另造查询语义或 ID。

**E2b 树语法与坐标。** 对一个事实/来源/probe 的每个 BTF struct 匹配，按 BTF type 表顺序分配从 0 开始的 `CandidateRef.candidateOrdinal`。一个候选的完整语法是 `CandidateBegin, TypeBegin(Struct root), children, TypeEnd, CandidateEnd`，同一候选的所有事件连续且 `CandidateRef` 完全相同。`Struct(memberCount=N)` 恰有 N 组按声明顺序的 `LayoutMember, child type subtree`；`Array` 恰有一个 element subtree，count 只是数组长度，不复制 count 棵子树；`Integer/Pointer/Unsupported` 是叶；每个 `TypeBegin` 恰有一个配对 `TypeEnd`。只有 struct 内可出现 `LayoutMember`，它必须紧贴其 child 的 `TypeBegin`；根必须是 Struct。类型别名先沿 BTF type id 解引用，别名本身不发节点；重复引用可重复发子树，循环在对应位置发 `Unsupported(btf.type_cycle)` 叶，扫描栈记录当前路径的 type id。`LayoutMember` 从 BTF 成员编码拆分：`kind_flag=0` 时 `bitOffset=rawU32, bitWidth=0`；`kind_flag=1` 时 `bitOffset=rawU32 & 0x00ff_ffff, bitWidth=rawU32 >>> 24`；事件只传拆分后的精确位坐标，不把含位宽的 raw u32 当 offset；需要 byte offset 的 caller 只有在 `bitWidth==0 && bitOffset%8==0` 时自行除以 8。当前 `LayoutType` 对匿名／位域等的旧退化规则不能抹去新事件的原始坐标。候选只有在 `CandidateEnd` 且语法栈清空后完整；若读取在树中途失败而 sink 仍可写，发 `LayoutCandidateAbort` 清空当前候选栈，紧随同 ref/probe 的 `SourceProbeState.FAILED` 或非 READY 的 `SourceEnd`；若 sink 抛错／中断而无法写 Abort，则直接返回无报告 outer `Failed/Cancelled`，不再发终态。`SourceEnd READY`、`ProviderEnd`、各事实 `FactEnd` 和 outer `Completed` 之后才可提交为最终有效值。已发节点后源读失败、截断、坏 type、sink 抛错、中断或 cleanup 失败，均不能把半棵树或同 probe 的较早候选提交；probe 失败使本 probe 早期候选失效，源级失败使该源全部候选失效。`FactEnd.Value` 只能引用完整、最终有效的候选。

**E2b 值相等性与冲突。** 唯一逻辑值是候选树的规范化 token 序列：先序 `Struct(name,byteSize,memberCount)`、每个成员的 `Member(name,bitOffset,bitWidth)` 和 child、`Array(count)` 与唯一 element、`Integer(widthBits,signed)`、`Pointer`、`Unsupported(reason)`，并保留每个容器的 `TypeEnd`。严格逐 token 比较种类与字段，字符串按 Java `String.equals` 的 UTF-16 code unit 序列、数值按无符号数值比较；不比较 source/probe/candidate ref、evidence location、BTF type id 或文件偏移，不计算摘要。一个事实的第一份完整候选是比较基准；后续完整候选只要有一个 token 或长度不同即构成不同值，最终为 `FactEnd.Conflict`，第三及后续候选仍完整发送并校验。若同 probe 后来失败、源最终非 READY、provider/outer 失败，则该受影响事实不能报告 `Value/Conflict`；不得用早期相等/冲突覆盖失败。仅完整且最终有效的候选参与 `FactEnd.Value.winner` 和 policy 判定；winner 依现有来源、probe、candidate 序号顺序选取，validator 独立重算，不能信任 provider 的终态声明。

**E2b 比较资源与失败 owner。** BTF 查询核心按 type 顺序扫描，迭代栈生成布局事件，不调用 `allRecords().filter` 或构造 `LayoutType`/成员列表；只保留当前类型路径、当前 member 索引及各活跃 struct 的重名检测集合。provider 为首次完整候选的 token 建一份单次调用私有、只追加 scratch；每个布局事实存首候选在 scratch 中的 `(offset,length)`，后续候选边生成边随机读基准并比较，不保留完整后续树；发现不同后仍读完并输出该候选。独立 `RecordProtocolSink` 从实际流入事件另建一份自己的 scratch 与自己的结构栈、比较游标，绝不共享 provider 的比较结果或文件。scratch 每条 token 用私有版本的 `tag(1 byte) + payloadLength(u64 checked) + payload` 帧表示，payload 中无符号数字固定 8 字节、int 固定 4 字节、boolean 1 字节、文本为 UTF-16 code unit 数量 u64 加逐个 u16 code unit；按字段顺序写，不依赖 Java `toString`、对象序列化或 hash。帧边界、候选段 `(offset,length)` 和文件实际长度均 checked-long 校验；此私有编码不成为公开 wire 或持久化合同。每边最多一个 scratch 文件与通道，按需创建；驻留大小随查询数与当前树深度增长，不随布局总节点数增长。实际调用链保持 `KernelScan` 外层构造 `RecordProtocolSink` → `EngineBridge` → `BtfScanCoordinator`/`SourceReader`；内层先终结 provider 比较 scratch、BTF view/解压 scratch、来源 lease，`EngineBridge` 返回后外层再终结 validator scratch。无论 inner outcome 是 Completed/Failed/Cancelled，外层都在 finally 尝试关闭并删除 validator scratch；每一层即使先前清理失败也继续尝试其余资源。outer 统一裁定：任意 inner/outer close 或 delete 失败优先为 `Failed(CLEANUP,resource.cleanup_failed)`；否则任意 provider/validator scratch create/write/read 或 disk-full 失败为 `Failed(RESOURCE,resource.scratch_failed)`；否则 sink 抛错为 `Failed(COORDINATION,scan.sink_failed)`；否则中断为 `Cancelled(CALLER_REQUEST)`；其它输入/解析失败沿原有来源/probe/outer 分类。内外层双 cleanup 或 source+provider+validator 三故障的公开主因仍唯一是 CLEANUP，伴随失败只作内部诊断且不输出敏感数据。取消先停止本调用使用者再清理，不能留下后台工作。provider/validator 的 create/write/read/close/delete、source read、sink 和中断叠加失败均列为 typed 负门。`FactEnd` 已发送时仍属暂定记录，只有所有清理成功并返回 outer `Completed` 后才可采用；任何 scratch 失败都不能返回 `Completed`。

**E2b 逐文件范围与验证。** 生产只改 `:api` 的 `KernelRecord`/新增 `LayoutShape`，`:engine` 的 `BtfIndex` 布局遍历、`BtfScanCoordinator` 查询分派、`RecordProtocolSink` 独立协议与比较、`KernelScan.java` 入口验证及 outer validator 终结，以及所需内部单 owner scratch 辅助；`KernelBtfConversions` 与 Android facade 方法签名不变。`KernelScan.scanBtfSourceInternal` 与通用 Raw 入口均只放行三类既有标量查询加 `StructLayout`，其余查询仍在开源前 `Rejected(REQUEST_VALIDATION,btf.stream_scalar_only)`；四个 `scanFrom*` 和 Raw 各有 StructLayout 与标量混合请求的入口/终态门。流式 scan 删除人为深度 16、数组元素数 64、完整布局成员列表及大小门；保留 BTF u16/u32 格式、checked arithmetic、循环及实际资源失败保护。测试覆盖 Java record 构造边界、kind_flag=0/1 与高8位非零时的 bitOffset=1/7/8、bitWidth 和相等性、零成员、零长度数组、深度 17/65、数组 count 65/最大 u32、同名完整相同/不同/第三异值、匿名与不支持成员、循环、候选截断/错序/伪 winner/伪 Conflict、已发节点后坏类型/源失败、sink 中断、provider+validator+source 双／三故障与全资源终结；真实 A301SO/GKI/Pixel_5 样本比较旧紧凑布局在其可表示范围内的同名成员与值，超旧门的有效大布局断言无完整布局对象/事件列表与分块读取。Android AVD、API/engine/Android host、隔离消费者与发布元数据按公共合同改动重跑；原始厂商 LZ4 的 `NOT_RUN` 不因本批改写。更新 README、未发布 0.x 说明、唯一计划和 Mermaid；不改 GhostLock、Maven 发布或紧凑 API。

**E2b 独立设计复审结论（2026-11-27）。** 同岗非作者只读 critic 对修订后的唯一计划定点复审，`KSE-E2-LAYOUT-03`、`KSE-E2B-OWNER-04`、`KSE-E2B-CALLPATH-05` 均 CLOSED；最终阻断 0／重要 0／建议 0，可进入仅 E2b 的用户实施批准 gate。最后审查输入 SHA-256=`1069b419e52f15febfa96ee8a9fd12feb0e8990d618a98043a9f6d70081569b6`。本结论不证明 E2b 生产实现、测试、真实来源、Android/AVD、发布或 GhostLock 集成；这些仍 `NOT_RUN`。

**E2b 实施与适用门（2026-11-27；本地与 AVD 门关闭）。** 用户在独立设计复审阻断 0 后明确回复“批准实施 E2b”。`:api` 新增浅层 `LayoutShape` 和六种 `KernelRecord` 布局记录；`:engine` 在 raw 与四种 E2a 来源扫描中接受标量/布局混合请求，按 BTF type 顺序以迭代栈发出完整树或 `LayoutCandidateAbort`。`kind_flag` 的低 24 位/高 8 位分别作为精确 bitOffset/bitWidth，数组只发一个 element 子树；旧紧凑布局对象和 `scan(Materials)` 保持原限制。provider 与独立 `RecordProtocolSink` 各有本次调用私有的磁盘 token 比较文件，不保存整棵布局；来源、provider 与 validator 的双/三 cleanup 故障统一以 CLEANUP 终结，文件均尝试删除。README、未发布 0.x 说明及本图已同步。

**E2b 验证证据。** 合成门覆盖 65 层嵌套、5000 成员、零成员 struct、匿名成员、类型循环、数组 count=0/65/u32 MAX、位域高8位拆分、同值/异值/第三异值、伪造 winner/Conflict、缺 child/半棵树、候选开始后读失败与 Abort、比较文件 create/write/read/delete 和来源+provider+validator 三重 cleanup。真实 A301SO boot、GKI ELF 与 Pixel_5 BTF 快照在布局+标量混合请求中得到完整 `LayoutCandidateEnd` 与 Value 终态；压缩 Image 的 raw/gzip/测试侧 legacy LZ4、sysfs、boot 路由亦通过混合请求。最终带三真实 fixture 的 `:api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata` exit 0，JUnit XML：API 36、engine 169（8 项其它可选样本跳过）、Android host 13，失败/错误均 0；隔离 Java/Android consumer、local staging metadata、无 CLI/源码边界/API jdeps 均通过。Pixel_5 arm64-v8a AVD 的整组 BTF 仪器测试 6 项失败/错误/跳过均 0；最终改动后真实 sysfs BTF 布局定向复验 1 项通过。5000 成员 JVM 样本采样 Java heap 已用高水位 50,644,776 字节、比较文件 843,632 字节、最大来源读取 60,072 字节；AVD 真实 BTF 布局采样 552 个成员、Java heap 201,014,272、native heap 9,218,272、比较文件 89,342、最大来源读取 524,288 字节。采样值含进程其它对象与两个比较文件，不代表单次调用增量或任意设备上限。原始厂商 LZ4 实物仍 `NOT_RUN`；GhostLock 集成、正式发布与 E3–E5 仍 `NOT_RUN`。

**E2 验收。** E2a 用同一个请求逐值、来源种类、格式、转换步骤和终态对拍现有 `from*`→`BtfInput.Materials` 路径，样本包含真实 A301SO boot、raw/gzip Image、测试侧把真实 Image 再编码的 legacy LZ4、GKI ELF `.BTF`、AVD `/sys/kernel/btf/vmlinux` 快照；另用有效超旧 Image/BTF/boot source 门的合成输入和压缩畸形、截短、CRC/ISIZE、ELF section 越界、boot header 越界、scratch 写／删失败、sink 抛错和中断验证资源终结与 typed 失败。E2b 对拍同名布局、嵌套 struct、数组超过旧 64、深度超过旧 16、匿名/不支持成员、循环、坏类型在已发节点后出现及第三异值；用大布局 fixture 断言解析与输出不生成完整布局树或节点列表。JVM 与 Android 均记录单次调用 lease 数、最大读取块、scratch 大小与删除结果、Java/native 高水位；对有效超旧门输入断言成功，而不另设任意峰值额度。API、engine、Android、隔离消费者和 publication metadata 依改动面重跑；E2a 不通过不得宣称容器流式，E2b 不通过不得宣称布局流式。原始厂商 legacy LZ4 样本若未获得，记 `NOT_RUN`，测试侧再编码不能冒充原始厂商证据。E3–E5 仍 `NOT_RUN`。

**E2a 独立设计审查结论（2026-11-27）。** 非作者只读 critic 首轮提出入口兼容、压缩 grammar、owner/失败终结及布局合同四项阻断；E2a 的前三项经定点复审全部 CLOSED，最终 E2a 阻断 0／重要 0／建议 0，可进入仅 E2a 用户实施批准 gate。审查输入 SHA-256=`36e7b0efc9e9f3a461f8c2c61868eaa624f5b4d31d78c76b08f8af8ab1cdb123`。E2b 布局合同阻断仍 OPEN，不在本次批准范围；设计审查不代表生产实现、真实样本、Android、发布或 GhostLock 验收。

**E2a 实施与本地验收（2026-11-27；E2a 关闭）。** 用户看到明确 E2a 范围和独立审查阻断 0 后回复“批准”。`:engine` 增加四条来源专用阻塞 `scanFrom*` 入口并接入 E1 同一 BTF 查询核心（E2b 后统一为 `BtfIndex.scanQueries`）；`:android` 同名方法委托 engine。boot/Image/ELF/sysfs 以单来源 lease、checked-long BTF slice 扫描；gzip/legacy LZ4 通过 `decodeTo` 分块写单次调用私有 scratch，再从 scratch 定位 BTF，返回前逆序终结。流式 ELF 逐节读取 header/名称，不构造完整 section/name 表；streaming gzip 的 header、padding 和总 Image 不再受旧固定门，ISIZE 取输出大小低 32 位。`ScratchImageFaults` 是仅内部按调用传入的测试故障接缝，默认无动作，不增加公共配置或全局状态。`RecordProtocolSink` 对五种直接 BTF 来源复用 E1 的标量事实协议并核对根格式；`BtfInput.Materials` 和旧 `from*` 仍为 eager，`StructLayout` 对新入口开源前拒绝。README 和未发布 0.x 说明已同步；未发布 Maven、未接 GhostLock。

**E2a 适用门证据。** 真实 A301SO boot 的 `task_struct.mm=1312` 与大小 `4608`、GKI ELF 的 `task_struct` 大小 `4800`、Pixel_5 BTF 快照均从新入口取得 READY/Value；合成 raw/gzip/legacy LZ4 Image、boot、sysfs 返回相同标量和各自来源格式。有效 129 MiB BTF string table、解压后超过旧 128 MiB 的 gzip Image、200 MiB boot root（选中的 kernel payload 很小）、超过旧 1 MiB 的 gzip 可选名称与零尾均成功；legacy LZ4 的精确 encoded MAX/MAX+1、gzip CM/CRC/ISIZE/第二 member/非零尾/截短、boot/ELF 越界及请求提前拒绝均覆盖。临时文件 create/append/read/delete 的定点故障注入验证 RESOURCE/CLEANUP；source read+scratch delete、interrupt+scratch delete、scratch append+source close、sink+source close 的双故障验证 cleanup 优先、lease 关闭与临时目录删除。最后一次带 A301SO/GKI/Pixel_5 fixture 的 `:api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata` exit 0；JUnit XML 为 API 35、engine 155（其中 8 项其它可选样本未注入）、Android host 13，失败/错误 0；隔离 Java/Android consumer、本地发布 metadata 与无 CLI/源码边界/API jdeps 均通过。Pixel_5 arm64-v8a AVD 的 BTF 仪器测试 5 项失败/错误/跳过 0，包含真实 BTF 快照、超旧门的 BTF 与 gzip Image；超旧门测试的同进程采样 Java heap 已用高水位分别为 25,952,952 与 4,660,304 字节，native heap 为 4,684,048 与 4,722,512 字节，最大来源读取块分别为 52 与 65,536 字节。这些是测试进程的采样已用量，不是单次解析的增量或跨设备保证。原始厂商 legacy LZ4 样本 `NOT_RUN`；测试侧再编码不冒充厂商输入。E2b 布局流式合同已在后续定点复审关闭阻断；实施与门禁结果见下文独立证据，E3–E5 继续 `NOT_RUN`。

**E3 入口与顺序（2026-12-02；E3c 已获用户批准并通过本地适用门，E3b 仍 OPEN）。** E3 按当前消费者已能调用的入口分成 E3a「Symbol 文本与 ELF」、E3b「boot/Image 内嵌 kallsyms」、E3c「Code 范围」。E3a 已通过适用门，E3b1/E3b2a–d 的窄范围已通过；E3b 完整目标仍受 `SEARCH-01`、`CAP-01` 与 `ALGO-02` 阻断。Long/u32 局部表示范围已由 E3b2d 关闭，不代表容量债或完整发现算法已关闭。原“E3b1/E3b2 均完成后再核对 E3c”的顺序现仅改为：用户同意 E3c 作为独立 Code 批先行定向审计与设计，且已明确批准其实施；不把 E3b 标成完成；E3a、E3b、E3c 三者全部通过才称 E3 完成，E4／E5／F 既有总门不提前。此改序的设计推进已获用户同意，不继承旧 E3b 审查或实施授权。`KernelScan.scanSymbols(input, selection, sink)` 保持同步阻塞；Android consumer 经同版本 engine 依赖直接调用 `KernelExtractors.scanSymbols`／`KernelScan.scanSymbols`，原始 `SymbolMatch` 只在本次调用中推送给 caller，`SourceEnd`／`ProviderEnd` 与 `AnalysisSummary` 返回后才确定整源有效性；caller 负责保存或丢弃之前收到的暂定记录。Code 的真实 caller 已提供 `CodeInput`、`TEXT_RELATIVE CodeRange` 与 `textImageOffset`，经 `AndroidKernelExtractors.scanCode` 读取 caller 指定的原始指令范围；这条路径不消费 embedded kallsyms、不由 Code provider 隐式发现 Symbol 表，所需 anchor／范围由 caller 自行核验并传入。`scanCode` 当前已以 16 KiB 块逐条输出 `CodeWord`；定向审计确认唯一兼容缺口是 `CodeImageAccess.prepare` 的 boot u32 `kernel_size` 有符号读取；该缺口已按 E3c 最小闭包修复，证据见紧随其后的实施记录。E3 不改变选择语义、符号地址空间、Code 解码投影、Maven 坐标或 GhostLock profile。

**E3c Code 最小设计（2026-12-01；2026-12-02 用户明确批准实施，已按本节完成）。** 取代 E3 入口中「先审计疑点再确定闭包」的待定描述；保留 D 批 `scanCode` 公共合同、16 KiB 读取窗、逐字同步输出、来源终态和 E3b 全部 OPEN 项。真实 Android caller 调用 `AndroidKernelExtractors.scanCode(CodeInput.AndroidBoot(source, textImageOffset), CodeRange(start,end), sink)`；raw Image 走 `CodeInput.Arm64Image`。caller 自行核验 anchor 与范围，库不隐式运行 Symbol provider。当前 `CodeScanCoordinator` 在一次调用中持有一份 source lease，在 header／mapping 校验后打开 decoder，以 16,384-byte 窗口读取并逐个交付 `CodeWord`；已发记录在 `SourceEnd`、`ProviderEnd` 与外层 `Completed` 确认前均为暂定。`CodeRange` 的对齐、非空与有符号 `Long` 可表示长度检查、`CodeImageAccess.mappedOffset` 的无符号溢出／有效 Image 界检查已存在；未发现 Code 总输入或范围的任意固定额度。唯一确认的缺口是 boot v3/v4 头部 u32 `kernel_size` 由有符号 `getInt(8)` 读取，把 `0x80000000..0xffffffff` 的有效高位长度误报 `SOURCE_CORRUPT`；实现将其扩展为无符号 `Long` 并保留真实 source 长度验证。

**E3c 行为、文件与资源边界。** 仅在 `CodeImageAccess.prepare` 将 boot `kernel_size` 按无符号 u32 扩为 `Long`，再验证 `1 <= kernel_size <= source.size - 4096`；继续用现有 `Long` payload offset／size、Image header、映射和逐块读取。`kernel_size=0` 或超过真实来源仍为 `SOURCE_CORRUPT`；u32 高位本身不是损坏或资源超限。生产文件限 `:engine` 的 `CodeImageAccess.kt` 与 `CodeScanCoordinatorTest.kt`；若审查发现其它实质缺口，先修订本节及范围再审。不改公共 API、`CodeRange`、`CodeScanCoordinator`、`RecordProtocolSink`、decoder/JNI、Symbol/BTF、Android facade 或 GhostLock。owner 顺序仍为 source lease → decoder；先关闭 decoder 再关闭 lease，双 cleanup 保持 decoder cleanup 优先，失败不返回有效 summary；中断保留 interrupt flag。映射越界／溢出在发记录前 `Rejected(INPUT_ACQUISITION, code.mapping_out_of_range)`；坏 header 保留具名非 READY 来源终态；晚期读失败可带暂定字但 `rawCoverageComplete=false`；sink/native/cleanup 的 typed 外层失败不伪装为 READY。无新临时文件、全图复制、隐式缓存或后台任务。

**E3c 验收与证据界。** host JVM 使用稳定、稀疏的 `ArtifactSource` 表示超过 2 GiB 的 boot v3/v4；boot header 位于来源 offset 0，ARM64 Image header 位于 kernel payload offset 4096，且其 `image_size` (`declared size`) 设为 0（或至少覆盖该测试范围），避免有效 Image 长度截断合成 `kernel_size`。以小 `CodeRange` 分别读取 u32 `kernel_size=0x7fffffff`、`0x80000000` 与 `0xffffffff` 的已知对齐 word；最大值用 payload-relative `[0xfffffff8,0xfffffffc)`，验证最后完整 4-byte word 读取结束于 `0xfffffffc`，`kernel_size` 末尾剩余 3 bytes `[0xfffffffc,0xffffffff)` 不读取。经 `KernelScan.scanCodeInternal` 与 fake typed decoder 断言实际读取偏移、word、转换长度、事件顺序和完整终态；不分配整镜像，也不把合成来源称作真实内核。另测 `kernel_size=0`、高位长度超过 source、截短 header/read、映射边界及无符号 wrap、晚期读取、中断、sink/decoder/lease 故障与双 cleanup，核对无效暂定输出、lease 恰关闭一次和 cleanup 优先。保留跨 16 KiB 测试，记录最大单次读取不超过 16,384 bytes，内存驻留不随范围总字节数增长。真实 A301SO boot 既定 `[0x17773f0,0x1777904)` 的 325-word 值、raw Image 等价输入与 native Capstone/JNI 路径在可用环境按 fingerprint 重跑；不同规模正常 Linux kernel 正确值须同独立已登记 oracle 对拍，缺输入记 `NOT_RUN`，无独立 oracle 记 `NOT_GOLDEN`。实施后按改动面运行 engine/API/Android host、隔离消费者、native/Android 真实路径与发布元数据适用门，记录命令、版本、输入指纹、exit、通过／失败／错误／跳过；不设旧 Rust 速度硬门。E3c 通过只关闭 Code 批；E3b `SEARCH-01`／`CAP-01`／`ALGO-02`／Long-u32、完整 E3 与 E4/E5/F 仍 OPEN。

**E3c 实施与验证证据（2026-12-02；本地适用门通过）。** `CodeImageAccess.prepare` 现以 `Integer.toUnsignedLong(prefix.getInt(8))` 取得 boot v3/v4 `kernel_size`，继续校验其不超过 `source.size - 4096`；其它生产文件、公共合同、CodeRange、coordinator/native 实现均未变。稀疏来源 engine 测试覆盖 `0x7fffffff`／`0x80000000`／`0xffffffff`、v3/v4、零及高位超来源；`0xffffffff` 用 payload-relative `[0xfffffff8,0xfffffffc)`，实际读至 `0xfffffffc`，未读尾三字节，并验证转换长度、读取字、record 顺序和 READY 完结；既有跨窗测试另断言最大来源读取不超过 16,384 bytes。定向 `CodeScanCoordinatorTest` 最终 exit 0，12 tests，failures/errors/skips 0；首轮有 1 failure：新增 fixture 为 `0x7fffffff` 构造了未对齐 `CodeRange`，改为范围内最近的完整对齐 word 后重跑通过。启用 `KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img` 的 `A301SoProfileParityTest.codeScanReadsRemoveWaiterFromActualBootPayload` exit 0，其真实 boot SHA-256 为 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`，325-word 范围和值通过；该 engine 测试用 fake typed decoder，不能视作 JNI／Capstone 运行证据。最终完整适用命令 `KSE_TEST_BOOT_IMAGE=<上述路径> ./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata --offline --no-build-cache --no-configuration-cache --no-watch-fs --max-workers=1 --rerun-tasks` 在 JDK 21／Gradle 9.7 exit 0（130 actionable tasks）；JUnit API 37 项（失败 0、错误 0、跳过 0）、engine 195 项（失败 0、错误 0、跳过 16）、Android host 14 项（失败 0、错误 0、跳过 0）。该轮 A301SO parity 类 4 项均实际运行且 0 失败／错误／跳过；隔离 Java／Android consumer 与 publication metadata 通过，Android arm64 JNI AAR debug/release native build 通过。`adb devices -l` 无连接设备，因此 A301SO raw Image 等价输入与真机／native Capstone/JNI 运行仍 `NOT_RUN`；本机也无可用独立 oracle 的不同规模 kernel，规模对拍为 `NOT_RUN`／`NOT_GOLDEN`。JDK 25 首次 Gradle 命令在 `:api:compileJava` 后无进展并由执行者中断（exit 130），改用 JDK 21；首次 `clean` 因锁定 Capstone 源未展开而失败，执行 `unpackCapstone` 后 `clean` exit 0，不把失败尝试算作通过。该批只有局部整数读取／校验行为变化，类结构与 UML 时间视点均未变，无需更新 UML。E3c 只关闭 Code 批；E3b 相关阻断及 E3 总门仍 OPEN。


**E3a 基线与目标。** `TextSymbolParser.walk` 已按 64 KiB 块读取，却以 64 MiB 整源、1,000,000 行和 4096 字节单行拒绝有效文本；`ElfSymbolParser.walk` 已按最多 2730 个符号一块读取，却一次装入完整 section header 表，并以 65,536 节、1,000,000 符号、64 MiB 字符串表和 4096 字节名称拒绝有效 ELF。入口继续使用 `SymbolInput.SystemMap/KallsymsText/ProcKallsyms/Vmlinux` 与 `SymbolSelection.ExactName/AllFragments/Neighbor`，不新增会话、配置预算、异步或公开材料类型。 旧 `extract` 紧凑报告入口继续沿用旧额度，直到 E4；E3a 的取消固定额度仅作用于 `scanSymbols`。`TextSymbolParser` 的总大小与记录数由实际 `source.size`、checked-long 计数及读取成功限定；行以固定读取窗口扫描，字段按需要增长，只有待发匹配项构造 `SymbolRecord`。`ElfSymbolParser` 逐节读取 64 字节 section header，在首遍确认唯一 `.symtab`／关联 string table 与范围后逐块遍历符号；不持有整个 section 表或字符串表，名称按 NUL 寻址分块读取，section 名仅在符号分类或过滤实际需要时读取；缓存限制为当前节或有固定驻留上界的窗口，不随 section 数永久增长。ELF 规范字段仍决定可表示范围，越界、非法 UTF-8 和结构错误继续按既有 typed 终态处理。字段长度／计数经过 checked 算术后若超出 Java 对象可表示范围，返回 `Completed`，`SourceEnd` 为 `LIMIT_EXCEEDED`、`ProviderEnd` 为 `FAILED`；source 打开／读取／权限失败保持 `Completed` 的 `READ_FAILED`／`DENIED`；可捕获的内部资源分配失败返回不带 summary 的 `Failed(RESOURCE, resource.allocation_failed)`，进程级 OOM 不承诺 typed outcome。sink 失败仍为 `Failed(COORDINATION, scan.sink_failed)`，中断为 `Cancelled`；lease 关闭失败为 `Failed(CLEANUP)` 且优先于已捕获的失败。`Neighbor` 的最优同地址候选是该选择语义本身需要的待输出集合，允许按实际候选数增长；`TEXT_RELATIVE` 首遍只保留一个 `_text` 地址与 seen/conflict 状态，不存所有地址，确认唯一后再扫描输出，不能在前半次发现值后提前终止。

**E3a 文件边界与验收。** 生产改动限 `TextSymbolParser.kt`、`ElfSymbolParser.kt`，必要的 `SymbolScanCoordinator.kt` `_text` 常量状态和资源错误映射与 `RecordProtocolSink.java` 协议修正；若需修改公开 Java 记录类型、已有 `SymbolSelection` 或跨 provider 行为，先修订本节并重新审查差异。`SymbolImageAccess`、`EmbeddedKallsymsParser`、`CodeScanCoordinator` 本批冻结。JVM 与 Android host 以公开入口验证三种文本来源及 ELF 的 exact、fragment、neighbor、`TEXT_RELATIVE`，对拍现有正常 fixture 的值、顺序、来源证据与终态；有效文本分别超过旧 64 MiB／1,000,000 行／4096 字节行，有效 ELF 分别超过旧 1,000,000 符号／64 MiB string table／4096 字节名称，section 扩展计数按真实格式边界构造，不能以小输出或仅构造对象冒充解析成功。另测截短读、格式越界、坏 UTF-8、计数溢出、可捕获的内部资源分配失败、sink 抛错、中断、已发记录后晚期源失败、sink／中断与 lease 关闭双故障及 lease 恰关闭一次；超旧行数且大量不同／相同 `_text` 地址的输入确认不建地址集合。记录最大读取块、Java heap 高水位与输出记录数，确认驻留由固定读取窗口、当前单条文本记录／ELF 名称及按输出规模必须保留的 `Neighbor` 同地址候选决定，不随已扫描记录总数增长；单个超长有效名称仍受 Java 对象可表示性和真实可用资源约束。真实 GKI `vmlinux` 与独立 System.map／kallsyms 文本／proc 快照按实际可得样本对拍；不存在的真实样本记 `NOT_RUN`，5.10 boot 的内嵌表路径留在 E3b。API/engine/Android host、隔离 Java/Android 消费者与发布元数据按改动面运行，失败／错误／跳过分别报告；本批证据不代替 E3b/E3c、Maven 发布或 GhostLock 集成。

**E3a 独立设计审查结论（2026-11-27）。** 同岗非作者只读 critic 首轮提出 Android 入口事实、资源失败矩阵与 `_text` 常量状态 3 项阻断及 boot 样本越界 1 项重要问题；原设计已定点修订，资源矩阵经定点复审、其余按原关闭条件机械核对，最终阻断 0／重要 0／建议 0。E3a 可进入用户实施批准 gate；E3b/E3c 不随之获批准。实现、真实样本、Android、发布和 GhostLock 验收仍 `NOT_RUN`。

**E3a 实施与适用门（2026-11-27；本地门关闭）。** 用户明确批准 E3a 后，`scanSymbols` 文本路径移除 64 MiB 整源、1,000,000 行与 4096 字节行的任意拒绝，ELF 路径移除 65,536 节、1,000,000 符号、64 MiB string table 与 4096 字节名称的任意拒绝；ELF section header 逐节读取、符号分块读取、section name 仅缓存当前引用，`TEXT_RELATIVE` 的 `_text` 唯一性仅保存首值和冲突位。旧紧凑 `extract` 仍走原 `walk` 并保留额度，符合 E4 边界；公开 Java 签名未变。可捕获解析阶段 `OutOfMemoryError` 映射为无 summary 的 `Failed(RESOURCE, resource.allocation_failed)`；source read、sink、中断和 cleanup 按已审矩阵分层。README 与未发布 0.x 说明已同步。

**E3a 验证证据。** 有效虚拟文本超过旧 64 MiB 与 1,000,000 行、单行超过 4096 字节；有效稀疏 ELF 超过旧 1,000,000 符号、64 MiB string table、4096 字节名称，并单独覆盖扩展 section count 65,537。超过 100 万重复／不同 `_text` 地址、已发记录后 source I/O／可捕获资源失败、资源失败+关闭、sink+关闭、中断+关闭均通过。公开入口 JVM 定向最大读取块 65,536 字节；测试进程 heap-pool peak 在孤立大文本测试为 328,853,144 字节、孤立大 ELF 测试为 239,725,744 字节，包含测试进程本身与分配高水位，不能当作解析器保留堆大小。最终带真实样本强制重跑的 `:api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata` 及 Android 新增 host 测试均 exit 0；JUnit XML：API 36、engine 177（13 跳过）、Android host 14，失败／错误 0。真实 A301SO boot（SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`）为冻结的 E3b 路径回归通过，不作 E3a 来源证明；Mondrian root adb `/proc/kallsyms` 快照（SHA-256 `00f82058998a039688de24dd910c2ddaf96f42810ed44d3eeca141e7ac11ef69`）解析 `init_task` 与快照相符，地址全零，终态正确为 `REDACTED`。本机缺先前 GKI `vmlinux` 与独立 System.map 样本，两类真实来源对拍仍 `NOT_RUN`；E3b/E3c、E4/E5、正式发布和 GhostLock 集成亦未运行。

**E3b1 窄批设计（2026-11-28；独立审查阻断 0，用户已批准并实施）。** 现有公开阻塞调用 `KernelExtractors.scanSymbols(new SymbolInput.AndroidBoot(source), selection, sink)` 或 `...Arm64Image(...)` 不变。E3b1 只解除 Image 准备层的 128 MiB 总量门：raw Image 直接使用来源切片；gzip/legacy LZ4 调用现有 `CompressedKernelDecoder.decodeTo` 的 `streaming=true` 且 `maxImageBytes=Int.MAX_VALUE.toLong()`，将输出分块写入本次调用独占的 `ScratchImage`；第 `Int.MAX_VALUE+1` 字节写入前即停止。`SymbolScanCoordinator` 的 boot/Image 分支改走内部 `SymbolImageAccess.useStreaming`，仍交给原 `EmbeddedKallsymsParser.walk`。旧 `use` 与紧凑 `extract` 继续按原额度运行。由于 parser、`EmbeddedImage.size` 仍用 `Int`，本批能力范围明确为 `128 MiB < Image size <= Int.MAX_VALUE`；boot header 的 kernel_size 先以无符号 u32/Long 读取并 checked 校验其在 source 内；高位有效值若超过 `Int.MAX_VALUE`，与 raw Image 的总长度超过 `Int.MAX_VALUE` 一样，在构造 Int view 前返回 `Completed` 的 `SourceEnd.LIMIT_EXCEEDED`／`ProviderEnd.FAILED`，原因是本批 parser 的 Java 可表示性，不得误报来源坏或格式不支持。`Int.MAX_VALUE` 以内的 boot payload 才转换为 Int。真正解析超过 `Int.MAX_VALUE` 的 Image、无符号 u32 的完整范围和 Long parser 留 E3b2。legacy LZ4 的 8 MiB 单块和导出的压缩块界来自格式，仍保留。现有 `digitRun` 识别语法、`MAX_WORK`／`MARKER_WINDOW`／`NAME_SEARCH`、1,000,000 symbols／256-byte token／4096-byte name，以及六种地址模式、选择与歧义语义完全不变；超旧 parser 额度按当前 typed 终态返回。

**E3b1 owner、失败和验收。** 单次调用持有来源 lease→必要时 scratch→parser 页缓存；返回前停止扫描、释放页缓存、关闭并删除 scratch、关闭来源 lease。scratch create/write/read 的可捕获失败返回无 summary 的 `Failed(RESOURCE, resource.scratch_failed)`；scratch/lease 关闭删除失败返回 `Failed(CLEANUP)` 并优先于较早失败。source open/read/deny 保持 `Completed` 的 `READ_FAILED`／`DENIED`，sink 抛错为 `Failed(COORDINATION, scan.sink_failed)`，中断为 `Cancelled`。生产边界只含 `SymbolImageAccess.kt`、必要的 `SymbolScanCoordinator.kt` 错误映射及测试；若 `CompressedKernelDecoder`／`ScratchImage` 自身有必要缺口，先修订边界并定点复审，不顺带改 parser 或公共 API。公开 `scanSymbols(AndroidBoot/Arm64Image,...)` 黑盒验收有效 `>128 MiB` raw 及 gzip／测试侧 legacy LZ4 解出的 Image，表本身落在旧 parser 额度内；逐值、来源步骤、顺序和终态对拍小图等价 fixture，覆盖 boot v3/v4、exact/fragment/neighbor/TEXT_RELATIVE。边界门覆盖 raw、boot payload、gzip、LZ4 解码输出的 `Int.MAX_VALUE`／`Int.MAX_VALUE+1`（允许虚拟 source／decoder seam，不能实分配 2 GiB）；MAX 成功进入现有 parser，MAX+1 在构造 Int view 或多写一个字节之前产生上述 `LIMIT_EXCEEDED`，并检验 MAX+1 与 cleanup 双故障的 cleanup 优先。故障矩阵覆盖 scratch create/write/read/delete、source 晚期读失败、source close 与 scratch/sink/interrupt 双故障，核对无可用终态、lease 恰关闭一次及 scratch 删除；记录读取块、scratch 字节和内存高水位。真实 A301SO boot、可得 SDK Image 和 5.10 boot 作未回归对拍；合成大 Image 不冒充真实大内核。JVM、Android host、隔离消费者和 publication metadata 按改动面验证，无真实来源记 `NOT_RUN`。E3b1 PASS 只证明 Image 准备层，**E3b 和 E3 总目标仍 OPEN**。

**E3b1 独立审查结论（2026-11-28）。** 首轮 E3b1 定点审查提出 `KSE-E3B1-LIMIT-01`：raw／boot／decoded Image 的 `Int.MAX_VALUE` 边界和失败状态未闭合。按关闭条件修订上限、u32 边界判定、MAX/MAX+1 与 cleanup 门后，同岗非作者只读 critic 定点复审确认 CLOSED；E3b1 最终阻断 0／重要 0／建议 0，可进入仅 E3b1 用户实施批准 gate。当时 E3b2 的两项搜索阻断保持 OPEN；本结论不证明生产实现、真实大内核、Android/AVD、发布或 GhostLock 集成。

**E3b1 实施与验证（2026-11-28；本地适用门关闭）。** 用户明确批准后，`scanSymbols` 的 boot/Image 分支接入内部 `SymbolImageAccess.useStreaming`；raw 大 Image 仍按来源切片读取，gzip／legacy LZ4 以 `decodeTo(streaming=true, maxImageBytes=Int.MAX_VALUE.toLong())` 写入私有 scratch；高位 boot kernel_size 先按 u32 检查范围，raw／boot／decoded 超过 parser 的 Int 上界统一返回 `LIMIT_EXCEEDED`，旧紧凑 `extract` 与 `EmbeddedKallsymsParser.walk` 未改。`SymbolScanCoordinator` 将 scratch 读写／创建故障映射为 `Failed(RESOURCE)`，cleanup 优先。公开入口的合成 `>128 MiB` raw、boot v3/v4、gzip、测试侧 legacy LZ4 全部恢复 `init_task=0x1800` 且为 `READY`，来源转换步骤与 ProviderBegin→SourceBegin→SymbolMatch→SourceEnd→ProviderEnd 顺序逐项断言；大 gzip 的 fragment 与 `TEXT_RELATIVE` neighbor 查询也通过。虚拟 raw／boot 的 Int MAX/MAX+1 边界、缩尺 gzip/LZ4 的写前拒绝、scratch create/write/read/delete、source 晚期读与关闭、sink/interrupt 与 cleanup 双故障均通过；大镜像测试确认 scratch 回收，测试进程 heap-pool peak 为 526,189,184 字节，包含测试自身分配，不能当作解析器驻留。全模块 `clean` 后 `:api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata` 在 JDK 21、`--no-build-cache --offline --no-watch-fs --max-workers=1` 下 exit 0，JUnit XML：API 36（跳过 0）、engine 183（跳过 26）、Android host 14（跳过 3），失败／错误均 0；新增测试断言后 `:engine:test --rerun-tasks` 再次 exit 0。真实 A301SO `boot.img` 的 `realA301soBootStreamsSelectedRawRecord` 单独强制执行 1 项、跳过／失败／错误 0；5.10 boot 与原始厂商 legacy LZ4 未提供，仍 `NOT_RUN`。构建过程中曾因 iCloud 同步的 `Documents` 恢复 `build/` 编号副本造成 API 测试类和 Android D8 重复定义，按用户指示执行全模块 Gradle `clean` 后完整门禁通过；不把失败尝试记为通过。E3b1 验收时 E3b2 两项设计阻断与整个 E3b/E3 总目标仍 OPEN，未发布 Maven、未集成 GhostLock。

**E3b2 设计阻断沿革。** 独立 critic 当时提出 `KSE-E3B-SEARCH-01`（性能证明条件已由下文最新用户裁定取代，正确性/容量仍 OPEN）：移除 `MAX_WORK` 后，重复伪 token／marker／count 的重叠候选可能反复回扫到 O(N²)；须冻结全调用单调搜索、候选区间去重及 `TEXT_RELATIVE` 表描述符复用，给出基于 decoded Image 字节和已验证表字节的全局 work/read 上界，并用两档密集伪特征 fixture 验证。`KSE-E3B-TOKEN-02`：移除 `MAX_TOKEN` 后沿用 `Array<ByteArray>` 会复制 token payload；须改为 256 个 checked image-backed `(offset,length)` 描述符，按需展开名称，验证长 token、缺 NUL／截断、资源故障和驻留。E3b2a 定点复审已确认 `KSE-E3B-TOKEN-02` 在 token 发现/驻留子范围 CLOSED；`KSE-E3B-SEARCH-01` 仍 OPEN，完整 E3b2 设计阻断 1；其余 Long 偏移、无符号 u32 count、搜索额度移除与对应规模门也由 E3b2 承接。**E3b1 的窄批审查通过不关闭 E3b2 阻断。**

**E3b2 原完整目标入口（2026-11-28；以下为待修设计，设计审查阻断 1，未获批准）。** 真实 caller 继续同步调用 `KernelExtractors.scanSymbols(new SymbolInput.AndroidBoot(source), selection, sink)` 或 `...Arm64Image(...)`；Android consumer 经同版本 engine 直接调用该入口。库只在本次调用内打开一个 `ArtifactSource.ReadLease`，Android boot v3/v4 以 header 的无符号 u32 kernel_size 显式取 kernel payload，raw Image 用来源切片随机读，gzip/legacy LZ4 将解压输出分块写入本次调用私有的 `ScratchImage`，从 Image 中恢复结构唯一的 kallsyms，再按 `SymbolSelection` 发出原始 `SymbolMatch`。已发记录仍须由 `SourceEnd`／`ProviderEnd` 和外层 `Completed` 共同确认；caller 负责保存或放弃暂定记录。本批不新增公开材料、异步、格式自动分派、Code/StaticData 能力或 GhostLock profile 逻辑，亦不扩大到 vendor_boot/UEFI/OTA 外层解包。

**E3b2 目标基线与范围（未通过设计审查）。** 旧紧凑 `extract` 使用的 `SymbolImageAccess.use` 仍拒绝超过 128 MiB 的 raw/decoded Image 与超过 `Int.MAX_VALUE` 的随机读取视图；`PreparedSymbolAccess.Ready`、`EmbeddedImage`、`IndexedImageBytes` 以及 kallsyms 候选位置均使用 `Int`。`EmbeddedKallsymsParser` 还以 1,000,000 符号、4096 字节解码名称、67,108,864 工作计数、4 MiB marker 搜索窗、0x40000 名称搜索窗和 256 字节 token 拒绝候选；其中搜索窗及工作计数是实现额度，不能当作 Linux kallsyms 格式。沿用 E3b1 的内部 `SymbolImageAccess.useStreaming`，新增 `EmbeddedKallsymsParser.walkStreaming`，由 `SymbolScanCoordinator` 的 boot/Image 分支调用；旧 `use`／`walk` 与紧凑 `extract` 保留原额度直到 E4。`Ready.size`、`EmbeddedImage.size`、页号、候选位置和所有位置加减均改为 checked `Long`；u32 `kallsyms_num_syms` 与 marker 按无符号 `Long` 解释，relative/percpu 地址位模式保持现有语义。数组长度仍由单次读取块或当前名称的 Java 可表示性限定，不能把 `Int.MAX_VALUE` 当镜像大小上限。

**E3b2 搜索与驻留（token 子范围设计已关闭，完整目标待关闭 SEARCH-01）。** 保留现有 `digitRun` token 特征作为当前支持的内嵌表识别语法，不宣称识别所有 Linux kallsyms 布局。流式路径按 Image 长度顺序扫描；遇到特征后，依据 256 个 u16 token index 与 256 个 NUL 终止 token 推回 token table 起点，先完整核对 token/index 再检查 marker。marker 必须紧邻 token table、仅有对齐零填充；从尾部反向验证单调 u32 offset 到首项零，相邻 marker 的差值先按每 256 个编码名称的格式长度上下界预筛、在 names 解码时再逐组核对真实偏移，不沿用旧 `0x200..0x40000` 猜测；count 由 marker 数推得范围，名称表起点搜索只使用末组至多 256 个、每个编码长度至多 `0x3fff+2` 的格式几何上界。删除流式路径的 `MAX_WORK`、`MARKER_WINDOW`、`NAME_SEARCH`、`MAX_SYMBOLS`、`MAX_TOKEN` 和 `MAX_NAME` 人为额度；每个候选按 token→marker→count→names→六种地址模式逐级验证，遇首个不满足条件的结构立即停止该候选，不对同一候选重启全 Image 搜索。marker 表用 image-backed view 按需读取，不构造与符号数同比例的 `List<Int>`；token 表至多 256 项、当前位置页缓存固定，名称只保留当前解码工作区与 caller 实际请求的候选；`Neighbor` 同地址并列结果可按实际待输出规模增长。所有源长度、u32 字段、乘法、对齐和 `UInt64` 位置在读取前 checked；超 Java 单对象可表示的有效名称为 `LIMIT_EXCEEDED`，真实内存/磁盘失败为 `RESOURCE`，不以来源损坏替代。旧/new absolute、relative、percpu 六种模式及 `_text`／`_end` 与 Image 大小互证、多个不同有效表报 `SYMBOL_AMBIGUOUS`、结构不成立时报原有缺失或损坏终态，均保留。搜索对重复伪 token／marker/count 的非命中输入必须在源长度界内确定前进，支持线程中断；不得靠固定尝试次数或 deadline 终止正常有效 Image。

**E3b2 转换、owner 与失败。** raw Image 不复制整个 kernel；压缩路径调用已有 `CompressedKernelDecoder.decodeTo(..., maxImageBytes=Long.MAX_VALUE, streaming=true)`，以可校验格式和实际 `source.size()` 限定输入，gzip CRC/ISIZE、单 member、padding 规则保持 E2a 语义。legacy LZ4 的 8 MiB 解压块和由此导出的压缩块上界是[格式定义](https://github.com/lz4/lz4/blob/dev/doc/lz4_Frame_format.md)，保留；它不是 Image 总量额度。单次调用 owner 为 `SymbolScanCoordinator`，持有顺序为来源 lease→必要时 scratch→随机读页缓存；返回前先停止扫描，再释放页缓存、关闭并删除 scratch，最后关闭来源 lease。scratch create/write/read 等可捕获资源失败返回无 summary 的 `Failed(RESOURCE, resource.scratch_failed)`，scratch/lease 关闭删除失败返回 `Failed(CLEANUP)` 并覆盖较早失败；来源 open/read/deny 保持 `Completed` 的 `READ_FAILED`／`DENIED`，格式畸形和目标不符保留 source 终态，sink 抛错为 `Failed(COORDINATION, scan.sink_failed)`，中断为 `Cancelled`。进程级 OOM 不承诺可恢复；可捕获的解析内存分配失败沿 E3a `Failed(RESOURCE, resource.allocation_failed)`。非 `READY` 源前已发 `SymbolMatch` 均是不可用的暂定记录。

**E3b2 生产边界与验收。** 生产文件限 `SymbolImageAccess.kt`、`EmbeddedKallsymsParser.kt`、`IndexedImageBytes.kt`、必要的 `SymbolScanCoordinator.kt`；`CompressedKernelDecoder.decodeTo`、`ScratchImage` 若实测发现格式/owner 缺口，仅修订这一必要闭包并定点复审，不扩大旧 `decode()` 或公开 Java 接口。测试以公开入口覆盖 boot v3/v4、raw Image、gzip 与测试侧 legacy LZ4 的 exact/fragment/neighbor/TEXT_RELATIVE，逐值、来源步骤、顺序与终态对拍现有正常 fixture；有效 raw/decoded Image 超过旧 128 MiB、符号数超过 1,000,000、有效 token 与末组名称几何超过旧 `MAX_TOKEN`/`NAME_SEARCH`，并以有效大表越过旧工作计数；旧 4 MiB marker window 的边界用可随机读取的虚拟 marker 段验证反向解析与 checked 长度，不以只构造对象冒充完整符号扫描。另测 `Int.MAX_VALUE` 邻近随机读与 u32 最大计数的 checked 计算、重复伪 token/marker/count 的确定性前进、旧/new 与 absolute/relative/percpu、同值重复/异值歧义、坏长度/地址越界、gzip CRC/ISIZE/截断及 legacy LZ4 块边界；source 晚期读失败、sink、中断、scratch create/write/read/delete 和来源关闭双故障均核对无可用终态、lease 恰关一次及 scratch 删除。JVM 与 Android host 记录最大读取块、页缓存/名称工作区、scratch 字节及删除、扫描阶段与 Java/native 高水位；Pixel_5 arm64 AVD 若可启动，用真实 A301SO boot 与超旧容量输入复核 Android 资源。真实 A301SO boot、可得的 5.10 boot、SDK raw/gzip Image 对拍旧值；无来源则 `NOT_RUN`，测试侧再编码 LZ4 不冒充原始厂商样本。API/engine/Android host、隔离消费者与 publication metadata 按改动面验证；E3b 不借 E3a、E2b 或 E3c 的结果宣称全 E 完成。

**E3b2a token 子批设计（2026-11-28；独立定点复审阻断 0／重要 0／建议 0，用户已批准并实施）。** 真实 caller 仍同步调用 `KernelExtractors.scanSymbols(AndroidBoot/Arm64Image, selection, sink)` 并按 `Completed`、`SourceEnd`、`ProviderEnd` 判断前面推送的暂定 `SymbolMatch` 是否可用。本子批仅在 E3b1 已支持的 `Image.size <= Int.MAX_VALUE` 内，把旧 `MAX_TOKEN=256` 的 token 解析换成格式驱动的原位 token 描述符，使一个实际被符号名称引用、长度 257..4096 字节的有效 token 可从公开入口得到 `READY` 和正确符号。`MAX_WORK`、`MARKER_WINDOW`、`NAME_SEARCH`、`MAX_SYMBOLS`、`MAX_NAME`、Int 位置及原有 count/names/六地址模式保持；本批不宣称整个 E3b2 的 Long 或无任意额度目标已完成。

**E3b2a 搜索、驻留与失败。** token 前端在 Image 上单调顺序扫描并维护最近 256 个 NUL 分隔项的边界和 ASCII/非空谓词；只有完整匹配 `0\0...9\0` 且始于 token 边界的 `digitRun` 才成为候选。候选按已见终止符序号放入有限前瞻队列，过期即移除；特征本身已有 10 个终止 NUL，随后再读 198 个终止 NUL 才到 token 255 的末端，此刻冻结环形缓存中的 256 个 checked span 与谓词结果。随后最多前瞻 7 字节零 padding 和 512 字节 u16 index，前瞻内的 NUL 不改变该快照；index 越 Image 界则候选无效。读取 unsigned `index[48]`，checked 求 `tokenStart=digitAt-index[48]`，要求 `snapshot[0].segmentStart <= tokenStart < snapshot[0].firstNul`，且 `snapshot[0].lastNonPrintable < tokenStart`；无坏字节时用 -1 哨兵，不执行可能下溢的 `segmentStart-1`。这是 marker 尾部未以 NUL 结束时 token 0 与前缀合并的情形。快照第 48 项必须等于 digitAt；验证时把第 0 项起点归一为 tokenStart，其余 255 项使用原分隔起点，再逐项核对非空、可打印 ASCII、相对 offset 与 256 个 index 完全相同、跨度不侵入 padding/index；每段只需记录最后一个非打印字节位置，不从 tokenStart 重读 payload。有效表只留下 256 个 immutable image-backed `(Long offset, Long length)`，按实际名称引用按需展开，无 token payload 副本。同一 token span 的重复特征只验证一次。前端按已扫描 Image 字节和每候选固定 256 项、最多 519 字节前瞻给出局部线性工作界；后端仍受原 `MAX_WORK` 约束，不以局部界替代全调用 `SEARCH-01`。未被名称引用的任意长、NUL 终止 token 仍可形成有效表；只有实际展开名称超过保留的 `MAX_NAME` 时才按旧后端语义拒绝，缺 NUL 或越界则 token 候选无效。来源读取、scratch、sink、中断和 cleanup 仍按 E3b1 owner/终态，未获完整表不输出可用结果。

**E3b2a 验收与后继。** 用公开入口通过 raw、boot、gzip 和测试侧 LZ4 的确切、片段、相邻及 `TEXT_RELATIVE` 查询对拍旧表；新增一个被名称实际引用的 257..4096 字节 token，最终名称仍在 `MAX_NAME` 内，证明旧 256 限制解除。白盒覆盖 digitRun 落在另一 token 尾部、处于错误序号、197/198/199 个后续 NUL、空 token、BE marker 尾字节非零且 token 0 前无 NUL 的有效表、tokenStart 在第 0 段起点/内部/终止 NUL/之前四种边界、最后非打印字节在 tokenStart 前一字节/等于 tokenStart/落在 token0 内部、全可打印的伪 marker 尾部配错误 index、未引用且超过 4096 字节的最后 token、最后 token 缺 NUL、index[48] 下溢、index 截断、大小端错误、重复命中同一 span、来源晚期读/中断/cleanup 故障；用密集伪特征与共享长 token 的两档规模分别记录 backing-reader 字节、逻辑工作、最大单次读及 token 驻留，检验候选快照与不重扫 payload。真实 A301SO boot 强制对拍；没有的 5.10/原厂 LZ4 样本记 `NOT_RUN`。适用 API/engine/Android host、隔离 consumer、发布元数据门按改动面执行。E3b2a 只按其窄范围判通过；`SEARCH-01` 与 E3b2 完整目标继续 OPEN。当时提出的全调用 work/read 理论界已由本节最新用户裁定取代；后继仍须核验 marker/count/names/地址表正确性、`TEXT_RELATIVE` 描述符复用及独立容量语义，不得用 `C×source.size` 尝试预算拒绝正常有效表。

**E3b2a 实施与验证（2026-11-28；本地适用门关闭）。** 用户批准后，公开 `scanSymbols(AndroidBoot/Arm64Image,...)` 的 Image 分支改用内部 `walkTokenStreaming`；紧凑 `extract` 的旧 token 起点搜索及其它后端额度未改。新前端在 digitRun 已有的 10 个终止符后再等 198 个，于 token255 的终止处冻结 256 个边界；最多 519 字节前瞻核对 padding/index，token 只保留 image-backed Long span。BE marker 尾部无 NUL 时，token0 可从首段内部恢复；仅在名称实际引用时解码 token。公开入口 300 字节已引用 token 返回 `READY` 与正确地址，5000 字节未引用最后 token 不被误拒；损坏 index、终止区域、BE token0/index 的负例均无可用匹配。两档伪特征分别扫描 40,000/80,000 字节、验证 1,975/3,975 个前端候选，backing-reader 均只读对应 40,000/80,000 字节，环形缓存峰值 256 项；未引用长末 token 5,000/10,000 字节的输入分别扫描/读取 9,096/14,096 字节、前端候选均 1、环形缓存峰值均 256。以上只量测 token 前端及其测试样本，不外推整个 kallsyms 后端的全局性能。完整门 `:api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata` 用 JDK 21、`--offline --no-build-cache --no-watch-fs --max-workers=1 --rerun-tasks` exit 0；JUnit XML：API 36（跳过 0）、engine 188（跳过 15）、Android host 14（跳过 0），失败／错误均 0。真实 A301SO `boot.img` 的 `realA301soBootStreamsSelectedRawRecord` 未跳过且通过；5.10 boot、原始厂商 LZ4 与 Android/AVD 设备门仍 `NOT_RUN`。本批未发布 Maven、未集成 GhostLock；`KSE-E3B-SEARCH-01` 和完整 E3b2/E3b 仍 OPEN。

**E3b2b 设计与范围（2026-11-28；作者自检完成，独立审查阻断 0；用户批准并于 2026-11-28 实施）。** 本批只消除公开 boot/Image `TEXT_RELATIVE` 邻近扫描对同一 Image 的第二次完整 kallsyms 搜索。原 `SymbolScanCoordinator.walkWithAnchor` 先调用 `walkTokenStreaming` 遍历全部记录以找 `_text`，随后再调用一次相同 parser 完成邻近筛选；每次调用都重新做 token→marker→count→names→六种地址模式。真实 caller 的 `KernelExtractors.scanSymbols(AndroidBoot/Arm64Image, Neighbor(..., TEXT_RELATIVE,...), sink)`、阻塞终态、暂定 `SymbolMatch` 与 caller 自有调度不变。本批不移除 `MAX_WORK`、`MARKER_WINDOW`、`NAME_SEARCH`、`MAX_SYMBOLS`、`MAX_NAME` 或 `Int` Image 视图，不改变紧凑 `extract`、其它来源的 `walkWithAnchor`、公共 API 或发布身份；因而不声称关闭 `KSE-E3B-SEARCH-01` 或完成 E3b2。

**E3b2b 数据流与最小改动。** `EmbeddedKallsymsParser` 在一次 `walkTokenStreaming` 内完成现有全部候选验证和歧义比较。现有 `decodeAddresses` 只把非 `A/a`、非 absolute-percpu 且非零地址的 `_text` 作为普通锚点，允许重复 `_text` 指向同一地址，拒绝不同非零地址，并验证 `_end-_text=declaredSize`；将这个已验证值附在调用内选中的 `Candidate`。等价候选仍按现有 `equivalent` 规则去重，不同有效候选仍先返回 `SYMBOL_AMBIGUOUS`，不提前发邻近结果。仅当全 Image 搜索已确定唯一候选、且开始 `emitEntries` 之前，parser 经内部回调交付该锚点；`SymbolScanCoordinator` 对 boot/Image 的 `TEXT_RELATIVE Neighbor` 在同一次 walk 中设置 `textAnchor`，随后接收该 walk 的逐条记录并保持现有最近地址组和别名筛选。`READY` 仍只在 `emitEntries` 成功后返回，预先交付锚点不代表源已成功。其它选择及来源继续原路径。回调只传标量 `Long`，不暴露 Image、页缓存、地址表或可逃逸 descriptor；现有 `Candidate` 与其 token span、marker/name 布局在本次调用内复用，emit 所需地址布局按当前方式从该候选重新求得，歧义/失败/取消时丢弃，来源 lease、scratch、页缓存仍由现有 owner 在返回前关闭。生产修改限 `EmbeddedKallsymsParser.kt` 和 `SymbolScanCoordinator.kt`，必要定向测试在现有 `:engine` 测试文件中；不新增并行任务、Future、deadline 或配置额度。

**E3b2b 失败语义与验收。** 若验证未得唯一候选，不调用锚点回调；有效内嵌 `Candidate` 本就要求普通非零且一致的 `_text`，所以旧两遍路径的 `symbol.text_anchor_unavailable` 对这个 Image 分支不可达，不增设替代终态。脱敏零地址、下溢、损坏地址、第二有效表歧义及 source 晚期读失败保持现有 source/outer 终态，已发记录只在 `Completed` 且源 `READY` 时可用。sink 抛错、中断、scratch/source cleanup 故障仍走现有优先级；锚点不得使失败结果变成 `READY`。公开入口用 raw、boot、gzip、测试侧 LZ4 对拍 exact/fragment/neighbor 与 `TEXT_RELATIVE` 的结果、顺序和终态，另测同值 `_text` 重复、冲突 `_text`、两张不同有效表、零地址及晚期读取/中断/cleanup；保留真实 A301SO boot 强制运行。内部计数只在测试 seam 记录完整 token 搜索启动次数和各阶段访问次数，`TEXT_RELATIVE Neighbor` 对单一 Image 应为一次搜索、一次最终记录遍历，且输出与旧两次 walk 一致；两档密集伪特征比较该入口的搜索次数、backing-reader 字节和逻辑工作，不从页缓存命中推断没有逻辑重扫。执行受影响 engine/API/Android host、隔离消费者与 publication metadata 门，按实际 XML 报告通过/失败/跳过，原始厂商 LZ4 和设备若无样本仍记 `NOT_RUN`。此窄批用户可观察收益是相同邻近结果在一次 Image 搜索中返回；仍不能给整个后端基于 Image 大小的线性 work/read 界。

**E3b2b 实施与验证（2026-11-28；本窄批关闭，`KSE-E3B-SEARCH-01` 继续 OPEN）。** `EmbeddedKallsymsParser.Candidate` 保存 `decodeAddresses` 已验证的普通非零 `_text`；唯一候选和歧义检查完成后、`emitEntries` 前仅经内部 `Long` 回调交给 `SymbolScanCoordinator`。boot/Image `TEXT_RELATIVE Neighbor` 在同一 `walkTokenStreaming` 调用中设置 anchor 并执行最终记录遍历；其它来源与选择、compact `extract`、六地址模式、现有预算、`Int` Image 视图和 owner/cleanup 保持不变。内部测试 seam 统计搜索启动、地址候选访问与最终记录访问；小型 raw Image 公开入口得一个 `init_task` 邻居且 metrics 为 1 次搜索/4 次记录访问，双有效表歧义返回 `SYMBOL_AMBIGUOUS` 且无 `SymbolMatch`。指定真实 A301SO boot 路径 `/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`（SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`）的公开 text-relative neighbor 返回 `init_task`、终态 `READY`；同输入 internal metrics 恰为一次 kallsyms 搜索，记录与公开入口一致。JDK 21 完整命令 `:api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata --offline --no-build-cache --no-watch-fs --max-workers=1 --no-configuration-cache` exit 0；JUnit XML 为 API 36（跳过 0）、engine 189（跳过 15）、Android host 14（跳过 0），失败／错误均 0；隔离 Java/Android consumer 与 publication metadata 均通过。首次强制全量重跑遇到 iCloud 编号重复 class 输出，经 Gradle `clean` 后重跑通过；`clean` 任务图不含 `unpackCapstone`，正常 `externalNativeBuildDebug` 仍依赖 provenance、Capstone unpack、CMake configure/build。5.10 boot、原始厂商 LZ4、Android/AVD 设备验证均 `NOT_RUN`；本批不发布 Maven、不集成 GhostLock、不关闭 `SEARCH-01` 或完整 E3b2/E3。

**E3b2 后续 SEARCH-01 直接入口（OPEN，2026-11-28 用户最新裁定）。** 搜索必须覆盖 token→marker→count→names→六地址模式与 `TEXT_RELATIVE`，不以裸 offset 去重吞掉有效候选或真实双表歧义；真实输入成功、容量和恶意输入终态以本节“SEARCH-01 最新用户裁定与成功判据”为唯一现行入口。旧物理并集/近线性证明及旧 Rust 速度领先要求只留沿革；`MAX_WORK` 是否误拒正常有效 Image 是独立容量问题，不能因放宽性能目标自动保留或把 `LIMIT_EXCEEDED` 改成缺失。Long offset/u32 count 及规模门继续独立。

**E3b2c names-pass reuse 中间批设计（2026-11-28；同岗定点复审关闭此前阻断 2／重要 1 及 `KSE-E3B2C-LEASE-04`，本窄批最终阻断 0／重要 0／建议 0；用户已批准实施）。** 本批只减少每个完整 names descriptor 的重复名称解析，不声称关闭 `KSE-E3B-SEARCH-01`。真实 caller、单次 `walkTokenStreaming`、E3b2b 的 `_text` 锚点、暂定记录与终态不变；保留当前 `MAX_WORK`、`MARKER_WINDOW`、`NAME_SEARCH`、`MAX_SYMBOLS`、`MAX_NAME`、E3b1 的 `Int` Image/u32 范围及旧紧凑 `extract`。marker/count 跨 descriptor 的全调用去重、物理 read 上界和 Long/u32 完整范围不属于本批，分别保留 SEARCH-01 OPEN 与 E3b2d 后续。不得增加固定候选数、窗口或 deadline 来伪装上界；本批不宣称 `O(N+Vphysical+O)`。为安全复用跨次读取的 NameFacts，本批新增 `ArtifactSource.ReadLease` same-range 字节稳定公开合同，属于公共 API 合同改变与 L 级范围；原“本批不改 API”边界撤回。生产/API 范围为 `ArtifactSource.java`、`EmbeddedKallsymsParser.kt`、必要的 `IndexedImageBytes.kt` 读计量及现有 API/engine 合同测试；不改 coordinator、owner 或发布身份。实际测试 seam 的 `O` 由测试 sink 收到的 `KernelRecord.SymbolMatch` 事件计数，不在 `SymbolScanCoordinator` 添加 production counter。

**Descriptor 身份与重复访问。** 保留 E3b2a token identity `(endianness, tokenStart, tokenIndexEnd)`，仅完整核对的 256 项 token/index 身份进入现有 marker/count 搜索。names descriptor 的完整键为 `(token identity, endianness, markerStart, markerEnd, countAt, count, encoding)`；不能仅凭 `countAt` 或物理区间合并不同 token、marker 链、count 或普通/ULEB 解释。当前嵌套枚举以 token、marker tuple、countAt/count、encoding 的完整组合各遍历一次作为唯一性机制；定向计数须证实同一键不会重复发射，不建立保存全部 `D` 项的全局 descriptor map。不同键的 names 字节可重叠，必须分别解析和验证，不能把缓存命中或页账本当成已完成语义验证。若仍可能从不同路径发射同键，本批不得声称已去重；先修订遍历身份与内存界并重新复审。`Vsemantic` 定义为每个不同完整 descriptor 首次语义解析触及的 marker/count 字节、编码名称字节与引用 token payload 字节之和；同一物理字节被不同 descriptor 使用时按 descriptor 重复计入。`D` 记录不同 descriptor 数，`Vsemantic` 仅是测量量，可能随重叠 descriptor 超线性增长，不得视为物理区间并集或 `N` 的函数。密集重叠 corpus 必须暴露 `D` 与 `Vsemantic` 的增长关系。

**names 与六地址模式状态。** 每个完整 descriptor 只执行一次名称语义解析：沿用现有普通/ULEB 长度、`MAX_NAME`、ASCII/type、marker 每 256 项相对偏移和尾部对齐零填充校验，并建临时 `NameFacts`。每个 index 保存一字节 flags（type 是否 `A`、是否 `a`、name 是否 `_text`、是否 `_end`）、编码 token-reference 数和解码字节数；`hasText`、`hasEnd`、ULEB extension 汇总状态也随 descriptor 保存。为保持现有 `Work` 配额阈值与中断检查点，每个地址模式按原 name walk 的每项、每个 token reference 和解码字节重放相同的 `work.tick` 序列，但不再构造名字字符串或重新做名称语义判断。`MAX_SYMBOLS=1,000,000` 时单份状态 payload 上限为 `1,000,000 + 2*4,000,000 = 9,000,000` bytes；搜索期最多同时保留当前 descriptor 与唯一暂存候选两份（18,000,000 bytes），加上有界对象头、256 项 token span 和 marker 向量。逐一 checked 分配，失败为 `Failed(RESOURCE,resource.allocation_failed)`；唯一候选确认后只保留其状态到最终输出遍历，歧义／失败／取消立即丢弃。六种模式仍分别按 index 顺序读取地址表并执行原有 unsigned 单调、重复 `_text`/`_end` 同值允许且异值拒绝、非零与 `_end-_text=declaredSize`、relative base、`A/a` 和 absolute-percpu 排除规则；percpu 的正负 raw 值仍按当前 `entryAddress` 规则分类。每个模式在自己的 raw address 上重新计算 `absolutePerCpu`/ordinary，不把模式相关事实错误缓存到 `NameFacts`。完整候选确定前不发记录；最终选中表按当前 emit 行为重新解码名称一次以生成结果和执行 caller 邻居筛选。

**工作配额、read 计量与明确边界。** 保留当前 `MAX_WORK` 及其 `LIMIT_EXCEEDED` 终态；名称事实复用必须以等价 tick/checkpoint 序列维持现有额度语义，不把它当成全调用 `N` 线性证明。当前 marker/count 外层搜索仍可能在多个 token/marker/count descriptor 上重叠；`D`、`Vsemantic`、地址模式记录访问 `A`、最终候选遍历 `F`、caller 实际输出 `O` 都必须分别计量，不能把 `Vsemantic` 写成 `N+Vphysical+O` 上界。本批结束时曾把全调用 work/read 理论界及移除 `MAX_WORK` 列为独立后续设计门；该性能理论界现已被下文用户新裁定取代，`MAX_WORK` 的容量语义仍 OPEN。`IndexedImageBytes` 当前为 8 个 65,536-byte LRU 页，驻留上限 524,288 bytes。区间/descriptor 账本只能保存身份与验证状态，不能在页被 eviction 后返回原始 bytes，也不能抑制应发生的 `readFully`；不声称物理区间 ledger 去重了底层 read。定义 `L` 为实际 indexed-byte 请求数，`P` 为实际 page-cache miss 数，`R` 为底层读取字节数；精确口径为 `R = Σ_miss min(65,536, N - floor(pageStart/65,536)*65,536)`，因每个 miss 至少由一次 indexed-byte 请求引发，`P ≤ L` 且 `R ≤ 65,536*P ≤ 65,536*L`。该式是 page cache 的实际/最坏读放大界，不声称 `R ≤ N+Vsemantic`。增加 miss 与 `R` 计量，但不改变 LRU 容量。names fact 缓存会省略六模式中重复的名称 payload read；仅在实际发生的 source read 失败时保留现有 `READ_FAILED` 分类，不能承诺因删去的冗余 read 才会触发的 fault injection 仍发生。

**Lease 字节稳定性新合同（L 级前置，`KSE-E3B2C-LEASE-04`）。** 现有 [ArtifactSource.java](../../api/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/ArtifactSource.java) JavaDoc 仅保证 fixed length 与 repeatable read，未保证同一 lease 内同一范围的字节不变，故不足以支持 `NameFacts` 跨模式复用。本候选要求把 `ReadLease` 明确为：从 `openRead()` 成功至 `close()` 开始，lease 内逻辑字节序列固定；任一合法 `(offset,length)` 的重复 `readFully` 返回相同字节，重叠范围与该固定序列逐字一致。修订文件为该 JavaDoc，并在 API 合同测试覆盖同范围重复、不同切分及重叠读取的一致性、各 lease 自身固定且独立的生命周期；不要求不同 lease 观察同一版本。engine 测试以可观测 source 证明消费者交错读取时的缓存事实符合合同。当前库没有公开的生产 `ArtifactSource` 实现，来源由调用者提供；`CodeScanCoordinator` 的适配 lease 持有并委托既有 lease，必须继承同一稳定性。二进制方法签名不变，但这是外部实现者的行为合同强化：不可变来源可直接提供固定视图；可变来源须通过锁定版本、版本句柄或其它有界机制在 lease 生命周期内固定内容。不得要求每 lease 复制整个来源，不增加任意大小 quota，也不默认为 backing 文件不会变化。若实现者不能稳定提供或固定版本，`openRead()` 必须以现有 `IOException` 失败路径拒绝建立 lease；调用方沿各入口既有 open-failure 分类退出（如 `input.open_failed`／source `READ_FAILED`，Code scan 按其当前合同归入输入获取阶段），不能继续扫描或把不稳定读取缓存为事实。现有调用者须确保其提供的 `ArtifactSource` 符合新合同；接口签名兼容不代表行为兼容。此公开合同改变是 L 级前置，已通过 critic 定点复审；仍须用户明确批准，未批准不得实施 NameFacts 跨模式复用。

**E3b2c 验收与定点复审条件。** 公开 raw/boot v3/v4、gzip 与测试侧 LZ4 入口继续对拍 exact/fragment/neighbor/`TEXT_RELATIVE` 的值、事件顺序、来源步骤与终态；name facts 必须逐项对拍当前六模式结果。语料覆盖重复同值与冲突 `_text`/`_end`、A/a、percpu 正负 raw、普通/ULEB、模式歧义、两个有效表歧义和 NameFacts 分配失败。增加恶意重叠 descriptor corpus：多个不同 token/marker/count/encoding identity 的 names 前缀重叠，含一个后段有效 descriptor；逐项报告 `N,Vsemantic,D,A,F,O,L,P,R`、NameFacts 最大 resident bytes、IndexedImageBytes 最大驻留页和最大单次 `readFully`。断言不同键不被合并、同键仅由一次枚举语义解析、现有 `MAX_WORK` 仍给出原 typed `LIMIT_EXCEEDED`；不要求 Vsemantic 随 N 线性，也不从该 corpus 宣称关闭 SEARCH-01。强制超过 8 页的交错名称/token/marker/address 访问造成 eviction，检查 page miss 次数与底层读取长度逐项符合上述 `R` 定义；注入必需位置的 late read、sink、中断、scratch/lease 双故障，核对现有终态和恰一次清理。真实 A301SO boot 必须走公开路径和 `_text` neighbor；可得 SDK raw/gzip 按 fingerprint 对拍，5.10、原始厂商 LZ4、Android 设备缺样本记 `NOT_RUN`。仅当 critic 接受：(1) 本批诚实收窄为 per-descriptor name fact reuse，不再宣称 SEARCH-01/`N+Vphysical+O`；(2) compact flags 对六种模式覆盖了所有类型、重复锚点与 percpu 分支且容量/lifetime 如上；(3) page miss read 口径准确且没有 ledger-after-eviction 伪命中；(4) 已由 critic 确认 same-range 字节稳定 JavaDoc、外部实现者行为兼容/失败边界及 API 合同测试范围满足 L 级门；(5) 少掉冗余 read 的 fault 语义条件可接受，才提交用户实施批准。未获公开合同批准时不实施 NameFacts 跨模式复用；保留本候选、`MAX_WORK` 和 SEARCH-01，不进入实现。E3b2d 的 Long/u32 范围继续独立 OPEN。

**E3b2c 实施与验证（2026-11-28；窄批本地适用门通过，SEARCH-01/MAX_WORK/Long-u32 后续仍 OPEN）。** `ArtifactSource.ReadLease` JavaDoc 明确同 lease 生命周期内逻辑字节序列稳定、重复与重叠范围一致；可变来源须固定版本，否则 `openRead()` 以 `IOException` 失败。API 合同测试验证重复、重叠、分块及不同 lease 的独立版本固定；没有要求整份来源快照。Parser 每个完整 names descriptor 执行一次语义解析并保存 compact `NameFacts`，六种地址模式复用 flags/token-reference/expanded-byte 事实，同时按原顺序重放 `Work.tick`；`MAX_WORK`、既有语法/终态、owner 与旧 compact `extract` 保持。IndexedImageBytes 实测 L/P/R 与最多 8 个 65,536-byte 页的驻留及最大读长度；测试 O 取实际 sink 的 SymbolMatch 事件数，没有 coordinator 生产计数逻辑。重叠语料两档为 N=3072 LE（D=4,Vsemantic=382,A=51,F=4,O=1,L=4,786,P=1,R=3,072，NameFacts峰值243 bytes，驻留1页，最大读取3,072 bytes）及 N=4096 BE（D=4,Vsemantic=382,A=41,F=4,O=1,L=5,742,P=1,R=4,096，NameFacts峰值81 bytes，驻留1页，最大读取4,096 bytes）；每档 `nameFactsPasses=D`，后段有效候选仍返回 `init_task`、0x1800，不同 descriptor key 分别处理。LRU eviction 用例实际10次请求/10次miss，R=589,841 bytes（8整页加17 bytes尾页），驻留8页、最大单次读取65,536 bytes。NameFacts 注入分配失败得到 `Failed(RESOURCE,resource.allocation_failed)` 且无 SymbolMatch；双有效表仍 `SYMBOL_AMBIGUOUS` 且无匹配。真实 A301SO boot（SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`）公开 `_text` 邻近查询为 `init_task`、READY、相对地址46,412,800；内部一次搜索计量与公开输出一致，N=47,512,064、Vsemantic=13,348,876、D=2、A=478,003、F=159,332、O=1、L=72,308,528、P=952、R=62,388,736、NameFacts驻留上限2,867,976 bytes、驻留8页、最大读取65,536 bytes。完整 JDK 21 命令 `KSE_TEST_BOOT_IMAGE=<A301SO boot.img> ./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata --offline --no-build-cache --no-watch-fs --no-configuration-cache --max-workers=1` exit 0；该全门 XML 为 API 37（0失败/0错误/0跳过）、engine 192（0/0/15）、Android host 14（0/0/0），A301SO 用例执行通过，隔离 Java/Android consumers、K2 contract 与 publication metadata 通过。移除不在批准范围内的 coordinator O counter 后，受影响的 5 个 engine 定向测试再次 JDK 21 exit 0，XML 5项（0失败/0错误/0跳过）；该次覆盖重叠、真实 A301SO、单搜索公开/内部对拍、分配失败和 LRU eviction。5.10 boot、原始厂商 LZ4、Android/AVD 设备门为 `NOT_RUN`；未发布 Maven、未集成 GhostLock。此证据不关闭 `SEARCH-01`，也不证明无 `MAX_WORK` 的全调用上界或 Long/u32 支持。

**E3b2d Long/u32 最小设计（2026-12-02；独立审查关闭、用户明确批准实施）。** 本批细化 E3b2 的 Image 长度与 kallsyms 表位置／计数表示决定。上层已定约束：公开 `KernelExtractors.scanSymbols(AndroidBoot/Arm64Image, ExactName/Neighbor, sink)` 同步返回完整终态；caller 持有来源与 sink，库持有本次 lease 和必要时的私有 scratch；已发 `SymbolMatch` 在 `SourceEnd`／`ProviderEnd` 前仍为暂定。当前 `SymbolImageAccess.useStreaming` 在 `Int.MAX_VALUE` 拒绝 raw／boot payload／解压 Image；`PreparedSymbolAccess.Ready`、`EmbeddedImage.size`、`IndexedImageBytes.size`、`TokenScanMetrics.imageSize` 及 parser 的 token／marker／count／names／地址表位置多处使用 `Int`。本批消除这些位置的表示截断，boot 头 u32 `kernel_size` 仍以无符号 `Long` 读取，不把有效大来源折回负偏移。`DecodedKernelImage` 的 ByteArray/Int 和旧紧凑 `extract` 保留 eager 边界，本批不宣称其可处理大 Image。

**E3b2d 行为、文件与保留。** `:engine` 生产边界为 `SymbolImageAccess.kt` 的 streaming 准备和压缩输出上限、`SymbolScanCoordinator.kt` 的准备结果交接、`EmbeddedKallsymsParser.kt` 的流式 Image／descriptor／表位置及 u32 count 持有、`IndexedImageBytes.kt` 的 Long 页键与 checked 读取范围；测试限直接受影响的 engine 用例。若 `CompressedKernelDecoder.decodeTo` 或 `ScratchImage` 的 Long 输出链仍有实际窄化，先把具体闭包和验证补入本节并定点复审。raw／boot 依据真实来源长度、boot u32 无符号长度及 checked slice；gzip／legacy LZ4 依据实际解压字节数与格式校验。格式 u32 最大值按无符号 `Long` 表达；Java `Long` 之外的来源位置、当前块／数组不可表示长度和真实内存不足分别按已存在的具名边界或资源失败处理，不把旧固定 quota 伪装为机器边界。加法、乘法、对齐、页定位及 u32 count 到循环／数组索引的转换须在读取或分配前 checked；单次 `readFully` 仍限 `ByteChunk.MAX_BYTES`，仅将已证明落在当前块范围的索引转为 `Int`。u32 count 高位不得变负数或被截断；现有 `MAX_SYMBOLS` 与按 count 分配的 `NameFacts` 数组仍是 `CAP-01` 容量债，高位 count 本批可以如实返回现行额度终态，不能把额度称为格式或 Java 固有上界。`MAX_WORK`、`MAX_NAME`、`MARKER_WINDOW`、`NAME_SEARCH`、marker delta 剪枝、搜索次序、六种地址模式和双有效表歧义规则不改；marker/count 搜索窗口留给 `ALGO-02`。公共 API、记录／终态合同、Android facade、Code/BTF、旧 compact 路径和 Maven 身份不变，不增加整图复制、新固定额度或后台 owner。

**E3b2d 验收与后继依赖。** 用稳定稀疏 `ArtifactSource`／reader 验 raw、boot v3/v4，用受控 decoder 输出接缝验压缩计数字节，而不实分配 2 GiB；定点覆盖 `Int.MAX_VALUE`／`Int.MAX_VALUE+1`、boot u32 高位／`0xffffffff`，并对 count=`0x80000000`／`0xffffffff` 逐项断言按无符号 `Long` 解码为 `2147483648L`／`4294967295L`，验证 checked count→数组索引／循环边界及 count 派生表范围几何，不发生负数、截断、乘加回绕或越界读取。若命中现存任意额度（包括 `MAX_SYMBOLS`），断言具名容量终态 `SourceState.LIMIT_EXCEEDED`、`ProviderTerminalState.FAILED` 及对应稳定 reason；不得把额度拒绝报告为 `SYMBOL_ABSENT`。Java 可表示性／安全分配边界与真实来源越界分别覆盖，并各自断言现有适用的具名终态；不把真实来源越界等同额度拒绝，也不预先改写其失败语义。高位 count 局部 corpus 若被 marker、搜索窗口或 `MAX_WORK` 阻止从公开入口发现，须标为 parser／表示层局部性质，只证明 u32 解码与 checked 几何，不声称公开提取或 `READY`。对高偏移 token／marker／names／地址表位置，从偏移处读取小块对拍字节、页命中、最大读取长度及无回绕。稀疏 >2 GiB 用例分别记录 raw／boot 的公开准备结果、parser 私有高位位置读取，以及受控 decoder 的局部输出证明；准备结果至多证明输入准备成功，私有读取与 decoder 接缝至多证明各自局部范围，不得写成公开 Symbol scan `READY`。另测真实 source 越界、不可安全分配的 count、算术溢出、截短表、晚期读取／scratch 失败、sink 抛错、中断及 lease／scratch 双重清理故障；断言具名 `SourceEnd`／`ProviderEnd` 或无 summary 的外层失败／取消、暂定记录不可用、lease 恰关闭一次与 cleanup 优先。A301SO、issue #301、Mondrian 和 AOSP GKI 6.6 raw/gzip 已指纹样本作为未回归对拍，按实际执行记通过／失败／跳过或 `NOT_RUN`；历史通过不算本批运行。实施后按改动面运行 engine/API/Android host、隔离消费者和发布元数据适用门，本设计本身不记测试通过。即使本批局部表示门通过，`MAX_WORK` 等仍可能阻止公开大图完成；公开 >2 GiB `READY`、逐项跨旧额度有效表、完整表发现与恶意输入确定终态留给后继 `CAP-01`／`ALGO-02`／`SEARCH-01` 设计、独立审查及用户批准后的联合门。旧 Rust 速度和近线性证明仅作诊断；E3b／E3 不因 E3b2d 局部通过而关闭。

**E3b2d 实施与验证（2026-12-02；窄批本地适用门通过，E3b 后续债保持 OPEN）。** `PreparedSymbolAccess.Ready`、`EmbeddedImage.size`、`IndexedImageBytes.size`／LRU 页键、`TokenScanMetrics.imageSize` 及 parser 的 token、marker、count、names、address-table 位置现用 `Long`；读取块仍受 `ByteChunk.MAX_BYTES` 限制，页内数组索引只在固定 65,536-byte 页内转成 `Int`。boot `kernel_size` 与 kallsyms u32 count 以无符号 `Long` 解码；count 通过 `checkedSymbolCount` 检查 `1..MAX_SYMBOLS` 后才转数组索引，额度失败保持 `LIMIT_EXCEEDED`／`FAILED`／`symbol.scan_limit`。Long 加法和对齐溢出使用同一具名限态。raw／boot streaming preparation 允许 `Int.MAX_VALUE` 与 `Int.MAX_VALUE+1`；压缩输出累计由 `CompressedKernelDecoder.decodeTo` 的 checked Long 计数限制为 `Long.MAX_VALUE`，`ScratchImage` 以 Long 文件偏移读写。decoder／scratch 未发现总输出窄化，因此未改其 owner、资源生命周期或终态。非 streaming 的旧 Image 准备额度、`DecodedKernelImage`／旧紧凑 `extract`、`MAX_WORK`、`MAX_SYMBOLS`、名称／marker／搜索限制与算法均保留；不改变公开 API、sink、取消及清理合同。

**E3b2d 局部边界与样本证据。** JDK 21 定向用例证明稀疏 raw／boot Image 在 `Int.MAX_VALUE` 与 `Int.MAX_VALUE+1` 长度均可准备为 Long view；`IndexedImageBytes` 在大于 `Int.MAX_VALUE` 的页偏移读取与重复命中一致，最大单读仍为 65,536 bytes。高偏移 u32 fixture 将 `0x80000000`／`0xffffffff` 解码为 `2147483648L`／`4294967295L`，两者在数组长度 gate 上返回 `symbol.scan_limit`；`checkedAdd(Long.MAX_VALUE,1)` 同样映射为该 typed limit。count=1,000,001 的约 2 MiB 合成结构表具有匹配的 3,907-entry marker 几何，实际公开 `scanSymbols` 返回 `SourceEnd=LIMIT_EXCEEDED`、`ProviderEnd=FAILED`、稳定 reason `symbol.scan_limit`，没有发出暂定 `SymbolMatch`。高 u32 个数不构造数百万 marker 的公开扫描样本；它们的证据仅是高偏移 u32 解码和数组边界检查，不表示公开 scan 对该类完整表 READY。没有公开 >2 GiB READY、全范围超额表支持、设备或 Maven upload 结论。

**E3b2d 完整本地适用门（JDK 21；exit 0）。** `KSE_TEST_BOOT_IMAGE`、`KSE_TEST_510_BOOT_IMAGE/KALLSYMS`、`KSE_TEST_MONDRIAN_BOOT_IMAGE/KALLSYMS`、`KSE_TEST_AOSP_GKI66_DIR` 均以绝对路径注入，避免测试工作目录改变相对路径含义。完整命令 `./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` 在 `/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home` 下 exit 0；JUnit API 37（失败 0／错误 0／跳过 0）、engine 200（0／0／12）、Android host 14（0／0／0）。此前 Android dex transform 一次因 Gradle 生成目录状态失败；按已授权的本地 `./gradlew clean` exit 0 后，完整门连同隔离 Android consumer 重跑成功。A301SO boot SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`、issue #301 boot/kallsyms `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438`／`f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`、Mondrian boot/snapshot `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713`／`624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`、AOSP GKI raw/gzip/System.map `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`／`994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`／`4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10` 四组对应的真实回归各执行且通过；AOSP raw/gzip 仍与独立同树 System.map 对拍。12 个其它可选／设备环境用例跳过。隔离 Java 与 Android consumer、K2 contract、publication metadata 均通过；Android AVD／设备与 Maven 实际发布未运行。实现改的是现有类字段／私有偏移宽度，未改变模块、owner、调用或依赖结构，仓库没有独立当前 UML 需更新；总体 E3b／E3 与 `CAP-01`／`ALGO-02`／完整 `SEARCH-01` 仍 OPEN。

**E3b2 SEARCH-01 算法研究沿革（2026-11-28；原性能门已被下文用户裁定取代）。** 旧方案曾追求 `O(N+Vphysical+O)` 或近线性的全调用 work/read 界；4 MiB 重叠零 marker 区与密集 token 候选表明物理字节并集不能吸收重复探测。反向 marker 两尾检查可局部收敛，但 count 几何区间的简单 join 上界 `Q≤4T×ceil(G/8)` 仍可能很大，NameFacts 仅复用同 descriptor 的六模式名称事实。这些反例与 `N,T,Q,L,P,R` 计数仍用于排障和恶意输入回归；旧物理并集线性证明、pre-join endpoint 索引及其驻留上界不再是 SEARCH-01 的批准或验收前置。未提出该索引的生产实施批准；正确性、容量和资源终态仍按下文独立判断。

**SEARCH-01 上游源码对照与决策依据（2026-11-28；研究证据补录，非实施批准）。** [ida-kallsyms 的 `find_num_syms`](https://github.com/mephi42/ida-kallsyms/blob/145e58f63659000433539614fa882544571e04cb/find_kallsyms.py#L152-L214) 从已猜定的 marker 起点逆向计算 `next_name_offset`，复用后缀的名称数，但 count 只试名称前 4/8/12/16 字节；其 [CLI 整文件 `fp.read()`](https://github.com/mephi42/ida-kallsyms/blob/145e58f63659000433539614fa882544571e04cb/find-kallsyms#L15-L16) 与 [逐 markerEnd 枚举](https://github.com/mephi42/ida-kallsyms/blob/145e58f63659000433539614fa882544571e04cb/find_kallsyms.py#L304-L356) 没有给本库全调用驻留/读取界或多有效表歧义证明。[vmlinux-to-elf](https://github.com/marin-m/vmlinux-to-elf/blob/300aa607c34a44701604e99827b9bd4aa3a65144/vmlinux_to_elf/core/kallsyms.py#L1239-L1360) 也复用逆向 DP，却在 [marker 搜索对每种宽度最多试 32 个零候选、取最多 3000 项](https://github.com/marin-m/vmlinux-to-elf/blob/300aa607c34a44701604e99827b9bd4aa3a65144/vmlinux_to_elf/core/kallsyms.py#L1144-L1237)，并在 [多个 digitRun 候选时按后续 ASCII 启发式选一](https://github.com/marin-m/vmlinux-to-elf/blob/300aa607c34a44701604e99827b9bd4aa3a65144/vmlinux_to_elf/core/kallsyms.py#L817-L901)；这些规则不能作为本库删除任意额度或保留全部候选的证明。[Linux 生成端](https://github.com/torvalds/linux/blob/3dbdc13bd4b313b3d94c0f719378a4641a39db46/scripts/kallsyms.c#L405-L485) 写出已知符号的 names/marker/token，[内核消费端](https://github.com/torvalds/linux/blob/3dbdc13bd4b313b3d94c0f719378a4641a39db46/kernel/kallsyms.c#L119-L149) 从已知表的 marker 定位名称，两者都不做任意 Image blob discovery。可借的最小步骤是在同一 `(token 语义, encoding, markerAt)` 下缓存逆向名称后缀；它不能单独去掉跨 marker 或 `T×G` 的重复工作，不能关闭 `KSE-E3B-SEARCH-01`。上述源码没有公开的 A301SO 全调用 work/read benchmark，本库按下文最新判据自测。

**SEARCH-01 最新用户裁定与成功判据（2026-11-28；判据措辞经同岗 critic 定点复审，阻断 0／重要 0／建议 0；`CAP-01`、`ALGO-02` 仍 OPEN）。** 用户最新要求“性能比旧提取器高只是建议，只要合理的 linux kernel 输入能正常提取就行”，取代此前“快于旧 Rust”的 wall 中位数硬门及仅 benchmark 实施批；旧 `O(N+Vphysical+O)`／近线性证明也不再是验收前置。GhostLock Rust 同输入比较仅作可选异常诊断，须披露 Rust 构建完整符号 map 而 KSE 只交付所选记录的工作差异；不要求 benchmark harness、速度领先或新的固定耗时阈值。`KSE-E3B-SEARCH-01` 及原搜索机制阻断 `ALGO-02` 仍 OPEN；本轮证据不批准 production 算法修改。既有 A301SO 通过只证明该输入的 smoke/已登记值，不自动成为跨样本正确性 PASS。

**公开入口与最小真实样本矩阵。** 验收目标是合理真实 Linux kernel 的公开 `KernelExtractors.scanSymbols(AndroidBoot/Arm64Image, ExactName/Neighbor, sink)` 从原始 boot／Image 输入取得正确 `SymbolMatch` 与 `READY` 终态；不得用“当前支持语法／可表示范围”把任意 parser 搜索额度排除在正确性目标外。至少重跑真实 A301SO boot（SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`）的 `init_task` 确切查询和 `_text` 相邻查询，将其作为该镜像的 smoke 与已登记值回归，不单独据此声称跨样本正确。独立 GOLDEN 候选已存在于 `build/test-input/`：Mondrian boot `mondrian-boot_b.img`（SHA-256 `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713`）与保存的非零 kallsyms snapshot `mondrian-proc-kallsyms.txt`（SHA-256 `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`），以及同一 issue #301 5.10.168 构建的 `issue-301/boot.img`（SHA-256 `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438`）和 `issue-301-kallsyms.txt`（SHA-256 `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`）。计划 §146–148 记录这两组不同构建的同构建 kallsyms 对拍历史曾 `READY` 且值一致；`realMondrianBootMatchesLiveKallsymsSnapshot` 与 `real510BootMatchesAttachedKallsymsSnapshot` 的历史通过不代替本轮确认。AOSP GKI 6.6 official raw/gzip Image 与 `System.map` 已按同一固定 Gitiles commit 和 build-id `12996908` 取得并完成本轮公开入口对拍，准确文件指纹与结果见下文；这补充一组不同构建的独立 GOLDEN，不扩大生产范围。至少一组不同构建独立 golden 已按当前文件路径与 SHA 重跑，证据见下文；本轮完成的三组定向回归均通过，但不外推所有 Linux kernel。Mondrian 保存的非零快照是早先设备读取；另一时点当前 live `/proc/kallsyms` 364,853 行地址全零（`kptr_restrict=2`），不能把当前 live 状态和历史 snapshot 混作同一输入。本轮使用保存的早先 snapshot；设备 `b4541958` 当前报告 Linux 5.10.252-gki-gabcbe4b2bc10，boot 已保存且 `/sys/kernel/btf/vmlinux` 不存在，这些事实不撤销已保存 pair 的 golden 身份。历史 B 批还记录 Android 33／35 SDK 原始 `kernel-ranchu` raw/gzip 输入回归通过；本轮 SDK 文件/门未重跑，仍 `NOT_RUN`。每项记录原始输入指纹、kernel／来源、库版本、请求、独立 oracle 与来源、实际记录和完整终态；Rust 差异仅作辅助证据。不支持的来源／压缩格式记具名不支持；测试侧重编码 LZ4 不冒充原始厂商镜像。

**SEARCH-01 本轮真实输入定向复核（2026-11-28；JDK 21；仅三项 engine tests）。** 按路径核验 A301SO boot SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；`build/test-input/issue-301/boot.img` SHA-256 `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438` 与 `issue-301-kallsyms.txt` SHA-256 `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；`mondrian-boot_b.img` SHA-256 `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713` 与 `mondrian-proc-kallsyms.txt` SHA-256 `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`。首个 JDK 21 尝试停在 included-build `DirectorySnapshotter` 遍历，约 2.5 分钟无进展后中断（exit 130）；JDK 21 `./gradlew clean --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --console=plain` exit 0 后，同一门重跑 exit 0。命令为：`KSE_TEST_BOOT_IMAGE=<A301SO boot.img> KSE_TEST_510_BOOT_IMAGE=build/test-input/issue-301/boot.img KSE_TEST_510_KALLSYMS=build/test-input/issue-301-kallsyms.txt KSE_TEST_MONDRIAN_BOOT_IMAGE=build/test-input/mondrian-boot_b.img KSE_TEST_MONDRIAN_KALLSYMS=build/test-input/mondrian-proc-kallsyms.txt ./gradlew :engine:test --tests '*SymbolProviderTest.realA301soBootStreamsSelectedRawRecord' --tests '*SymbolProviderTest.real510BootMatchesAttachedKallsymsSnapshot' --tests '*SymbolProviderTest.realMondrianBootMatchesLiveKallsymsSnapshot' --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`（`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home`）。JUnit XML 为 3 项、失败 0、错误 0、跳过 0。A301SO public scan exact `init_cred` 及 `_text` 前邻查询均 `READY`，`init_task` TEXT_RELATIVE=46,412,800；内部计数一次搜索、`N=47,512,064`、`D=2`、`A=478,003`、`F=159,332`、`O=1`。Issue #301 public boot scan 与匹配 kallsyms 均 `READY`，`init_task - _text=0x278bf80`、`init_cred - _text=0x27a0bf8`。Mondrian boot 与保存的非零 kallsyms snapshot 均 `READY`，两侧相对值一致：`init_task - _text=0x26aa1c0`、`init_cred - _text=0x267eef0`。这是当前代码对这三份已指纹样本的公开 Symbol scan 回归，不代表真机现况、所有 Linux kernel、容量债关闭或 SEARCH-01 完成；SDK raw/gzip 本轮 `NOT_RUN`。

**AOSP GKI 6.6 build 12996908 真实 Symbol GOLDEN（2026-11-28；JDK 21 定向门通过）。** 四文件均经 Gitiles `?format=TEXT` 下载并 Base64 解码，来自 [固定 commit `6104d37087c872b8183f8483ba32e3bc165d3517`](https://android.googlesource.com/kernel/prebuilts/6.6/arm64/+/6104d37087c872b8183f8483ba32e3bc165d3517/)（tree `fcdda62886176765738fb6a2c3474715c0b4d173`）的同一树；其 `prebuilt-info.txt` 报告 `kernel-build-id=12996908`（36 bytes，SHA-256 `96037b5ac91575c58b12e632580793ec7cc6b931b7c1ec191e3fb8f3e99ac1f6`）。原始文件仅保存于 ignored `build/test-input/aosp-gki66-12996908/`，未另存下载副本：`kernel-6.6` 36,317,696 bytes，SHA-256 `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`；`kernel-6.6-gz` 14,538,534 bytes，SHA-256 `994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`；`System.map` 4,682,565 bytes，SHA-256 `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`。`file` 将 raw 识别为 little-endian ARM64 4K-page Linux Image，`gzip -t` 通过，`gzip -dc kernel-6.6-gz | cmp - kernel-6.6` exit 0，逐字节相同。新增 env-gated `realAospGki66RawAndGzipMatchSystemMap` 仅用公开 `KernelExtractors.scanSymbols`：对 `_text`、`init_task`、`init_cred` 分别扫描 `System.map`、raw Image、原始 gzip Image；三种来源均 `READY`／Provider `COMPLETED`，raw 和 map 无 conversion，gzip 记录 `GZIP_DECOMPRESS`。所有绝对地址与独立同构建 `System.map` 完全一致：`_text=0xffffffc080000000`、`init_task=0xffffffc0820be280`、`init_cred=0xffffffc0820d0548`；后两者相对 `_text` 分别 `0x20be280`、`0x20d0548`，raw/gzip 值及类别一致。命令 `KSE_TEST_AOSP_GKI66_DIR=build/test-input/aosp-gki66-12996908 ./gradlew :engine:test --tests '*SymbolProviderTest.realAospGki66RawAndGzipMatchSystemMap' --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`（`JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home`）exit 0；JUnit XML 1 test、0 failures／0 errors／0 skipped。当前门仅为该已指纹官方 GKI Image 与同树 System.map 的 host JVM 真实输入测试；非设备执行、非全套门，也不关闭 `CAP-01`、`ALGO-02`、完整 `SEARCH-01`。

**容量、安全与验收边界（`CAP-01` OPEN；`ALGO-02` OPEN；无代码 gate）。** 当前 `EmbeddedKallsymsParser` 的以下门槛都可能拒绝结构有效的内核表，必须逐项作为 E3b 后续容量债处理，不得称为 kallsyms 格式边界或以“当前支持语法”排除在正常提取目标外：`MAX_WORK=67,108,864`、`MAX_SYMBOLS=1,000,000`、`MAX_NAME=4096`、`MARKER_WINDOW=4 MiB`、`NAME_SEARCH=0x40000`，以及 marker 相邻 offset delta 的 `0x200..0x40000` 筛选。E3b 后续设计须为每一项提出移除或由格式可证约束／checked 输入几何／可解释真实资源失败替代的方案，并用确实跨越旧阈值但结构有效的输入边界测试证明不会误拒；对不能证明为格式约束的候选窗口和 marker delta，不得继续静默剪枝有效表。`MAX_TOKEN=256` 是旧 compact extraction 路径的单 token 字节长度上限；E3b2a 已从 public streaming 路径移除该上限。Public streaming kallsyms token table 的 256 项 token/index 是格式结构项数，不是 token 字节长度限制，也不列作任意容量债。E3b2d 已关闭 streaming Long Image／u32 count 的局部表示边界；旧 compact `extract` 保留原 Int 边界。`ALGO-02` 要求另行设计并审查搜索发现算法，使完整有效表不会被搜索顺序遗漏或被第二张有效表掩盖，同时为恶意输入给出确定性有界处理、typed 终态、及时取消和正确清理；目前没有满足该要求的实现 gate，也没有 production 算法实施批准。以结构有效且越过每项旧限制的输入验证容量语义，以真实独立样本验证常见内核；合成语料不能替代 GOLDEN。容器／codec 不支持、确实不存在表、超出明确机器表示边界、真实资源失败及用户取消分别使用自身终态，不能把额度误拒伪装成这些结果。work／reader bytes／CPU／RSS 与可选旧 Rust对比只作诊断，没有速度倍率门。验收报告给出实际样本、输入指纹、oracle、通过／失败／跳过计数和终态；未运行为 `NOT_RUN`，无独立 oracle 为 `NOT_GOLDEN`。SEARCH-01、CAP-01、ALGO-02 未经独立设计审查和用户批准不得转为实现完成。

```mermaid
flowchart LR
  Caller[Caller chooses source-specific scanFrom method; E2a implemented] --> View[Per-call BTF table view]
  Source[boot / Image / ELF / sysfs source] --> View
  Source --> Decode[Chunked gzip or legacy LZ4 to private scratch when needed]
  Decode --> View
  View --> Core[Existing E1 BTF parser and query core]
  Core --> Scalar[Scalar records in E2a]
  Core --> Layout[Layout candidate / type / member / abort events; E2b implemented]
  Scalar --> Sink[Caller-owned synchronous sink]
  Layout --> Sink
  Layout --> Compare[Per-call private comparison scratch in provider and validator]
  View --> Close[Close view, scratch, source before return]
```

**E3b2e/f 剩余债分批设计入口（2026-12-02；e已审查并完成窄批，f待独立设计审查）。** 本次细化 E3b2 的“流式公开扫描不得以任意额度拒绝结构有效表”及“全 Image 发现唯一有效表”上层目标；E3b2d 的 Long/u32 局部表示门已经通过，不把它重开。分成依赖的两批：E3b2e 仅把完整 256 名组的 marker delta 旧上界改为 Linux 编码可证的几何界，并做跨旧界的公开扫描；E3b2f 在 e 的适用门通过后，**联合**处理 `MAX_WORK`、`MAX_SYMBOLS`、`MAX_NAME`、`MARKER_WINDOW`、`NAME_SEARCH`、完整表发现与 `SEARCH-01`。f 的候选窗口移除、count 驻留和多表歧义彼此耦合，不能把局部超过旧额度的私有计算写成公开成功，也不为 e 的窄门强制公开极端大图 `READY`。f 的具体搜索/驻留算法、恶意输入处理和逐文件设计仍待另行定稿、独立审查；`CAP-01`／`ALGO-02`／`SEARCH-01` 与 E3b 均保持 OPEN。此分批不改变 caller、公共 API、六种地址模式、旧 compact `extract`、Maven 身份或 E4/E5/F 依赖。

**E3b2e 首批可实施设计：完整组 marker delta（独立 critic 阻断0；已获用户授权实施）。** 当前 public `KernelExtractors.scanSymbols(AndroidBoot/Arm64Image, selection, sink)` 经 `SymbolScanCoordinator` 的 streaming Image 分支调用 `EmbeddedKallsymsParser.walkTokenStreaming`；当前 `readMarkers` 对相邻 u32 offset 使用 `0x200..0x40000` 预筛，可能在 names/count 验证前漏掉有效表。Linux v6.6 [生成端](https://github.com/torvalds/linux/blob/v6.6/scripts/kallsyms.c#L404-L485)写 u32 count、每 256 名一个 marker、256 项 token/index，并要求每个编码名引用数 `1..0x3fff`，其长度前缀 1 或 2 字节；[消费端](https://github.com/torvalds/linux/blob/v6.6/kernel/kallsyms.c#L119-L146)按 marker 和逐名编码长度移动。因此相邻 marker 恰跨**完整 256 名**，每名最少 1 字节前缀加 1 字节 token index，最多 `0x3fff` 个 index 加 2 字节前缀：delta 的必要范围是 `512..256*(0x3fff+2)=0x400100`，再受 u32 offset 单调及实际 names 范围约束。末组到 `markerAt` 的距离不是相邻 marker delta；它另含最多 7 字节对齐零填充，几何上界为 `256*(0x3fff+2)+7=0x400107`，后续搜索设计须分别使用，不能拿相邻 delta 界直接套末组。v6.6 生成器 `KSYM_NAME_LEN=512` 是该版本生成器的原名输入限制，不是此编码布局的通用解码名上限，也不为现有 `MAX_NAME=4096` 辩护；本批的跨旧界语料只证明可接受的编码结构，不冒称 v6.6 未修改生成器会实际输出。仅修改 `EmbeddedKallsymsParser.kt` streaming `readMarkers` 的 delta 预筛为上述 checked 格式界；若同函数还供旧 compact `walk/parse` 使用，则在现有 streaming 参数处区分，保留 compact 行为，避免暗改其额度。最终组的不足 256 名不由相邻 delta 约束，仍由 count、names 与 marker 对位验证。保留 `MAX_WORK`、`MAX_SYMBOLS`、`MAX_NAME`、两个搜索窗、当前 token 特征与候选顺序；本批只关闭 delta 这一项局部容量债，不声称完整发现或全表唯一性。没有新固定 quota、第二 owner 或跨调用缓存。

**E3b2e 证据与终态。** 在现有 engine 测试中造由独立 fixture builder 明确编码的两组以上表：前一完整组 delta 为旧上界 `0x40000` 两侧及大于旧界但不超过 `0x400100` 的有效值，末组短且 `_text`、`_end` 与地址表满足当前六模式中的既有一种；每个名称须实际解出 type 加非空 name；token/name 内容和期望地址由 fixture 定义而非被测 parser 反算。经 public raw Image、boot 与必要的 gzip 路径核对 exact、neighbor、`TEXT_RELATIVE` 的记录、顺序、`SourceEnd`／`ProviderEnd`／外层终态；另在受控 parser 接缝核对 `512`、`0x400100` 与 `0x400101` 的完整组必要界、非单调／u32 越界、末组不误套完整组界。接缝的几何极值不代替当前 `MAX_NAME` 下公开有效表，公开跨旧界样本须将展开名控制在现行限内。结构有效且跨旧上界的公开 fixture 必须实际到 `READY` 才算本批通过；如当前 `NAME_SEARCH`、`MAX_WORK` 或其它旧额度阻挡，缩减非目标特征而仍保持真实跨界，不能把局部 `readMarkers` 通过冒充 public `READY`。公开双有效表歧义、损坏 token/index、source 晚期读、中断、sink 与 lease/scratch cleanup 双故障保持原 typed 终态和暂定记录规则，owner 仍是本次调用且返回前恰一次清理。按改动面执行 engine/API/Android host、隔离消费者与 publication metadata 适用门，并重跑已指纹 A301SO、issue #301、Mondrian、AOSP GKI raw/gzip 的可得公开 GOLDEN；报告命令、指纹、oracle、exit 与通过／失败／错误／跳过，未运行明确记 `NOT_RUN`。本批不要求 >2 GiB public `READY`，不以旧 Rust 速度或近线性证明为门。固定独立 critic 已核对完整组几何、旧 compact 隔离、公开跨界 fixture 的现存额度边界及 f 的剩余债；阻断0，进入已授权实施。

**E3b2e 实施与验证（2026-12-02；窄批本地适用门通过，后续债保持 OPEN）。** `EmbeddedKallsymsParser.readMarkers` 现在依据既有 `streamingTokens` 区分范围：public streaming 完整 marker delta 为 checked `0x200..0x400100` 且 u32 单调；旧 compact 路径仍为 `0x200..0x40000`。`MAX_WORK`、`MAX_SYMBOLS`、`MAX_NAME=4096`、搜索窗、候选顺序、六种地址模式、owner、公共合同与 Maven 身份未改。独立 fixture 的 258 名表有 256 名完整首组及 `_text`/`_end` 两名短末组；首组 delta `0x3ffff`、`0x40000`、`0x40001`、`0x100200` 均经公开 raw Image exact 查询到 `READY`、`ProviderEnd=COMPLETED`、`_end=0x2000`。公开最大可达样本 `0x100200=256*(4096展开字节+2字节ULEB前缀)`；`0x400100` 是格式几何必要上界，不在当前 `MAX_NAME` 下冒称为公开可达样本。受控 `markerDeltaAllowed` seam 覆盖 streaming `512`、`0x400100`、拒绝 `0x400101`、低界、非单调和 u32 越界，并确认 compact `0x40000`/拒绝`0x40001`；短末组通过真实公开扫描，不套相邻完整组 delta 界。跨旧界 `0x40001` 另外经 public raw、Android boot payload 和 gzip exact 路径返回完整 READY/COMPLETED 事件；`TEXT_RELATIVE Neighbor(AFTER,0x800)` 返回 `_end` 于绝对地址`0x2000`。测试侧实际观测 `countAt=64`、`markerAt=262232`、两者距离`262168`、`delta=0x40001`、parser `workUnits=2,618,372`、`scannedBytes=270,337`、`candidateProbes=1`。JDK 21 完整门命令 `./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0；API 37、engine 202、Android host 14，合计253，失败0／错误0／跳过16。全门中 A301SO 路径有效并执行；其它三组当时的相对 fixture 环境路径未被测试进程解析，故不将其跳过计为通过。四组随后以绝对输入路径在定向 JDK 21 `:engine:test` 重跑均实际执行且 XML 4／0／0／0：A301SO boot SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；issue #301 boot `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438` 与同构建 kallsyms `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；Mondrian boot `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713` 与保存快照 `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`；AOSP GKI 6.6 同树 raw `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`、gzip `994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`、System.map `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`；三项 GKI 地址逐字节对拍 `_text=0xffffffc080000000`、`init_task=0xffffffc0820be280`、`init_cred=0xffffffc0820d0548`。本地隔离 Java/Android consumer、K2 contract、publication metadata 与 API jdeps 均过；未发布 Maven。`CAP-01` 其它额度、`ALGO-02`、`SEARCH-01`、E3b/E3、设备门及 E3b2f 仍 OPEN／NOT_RUN；本批不宣称全表唯一发现、越过其余额度或设备支持。

**E3b2f 后继目标与具名未知（非本次实施设计）。** f 必须以格式 count/u32、真实 Image 长度和 checked Long 几何枚举全部候选，在**完成整图扫描**后才确定唯一表或 `SYMBOL_AMBIGUOUS`；发现首表不能提前返回或提前交付可用记录。去掉 4 MiB marker、`0x40000` count 名称搜索和 `MAX_WORK` 的误拒，不能改成候选个数、耗时或总读字节的新任意阈值；去掉 `MAX_SYMBOLS` 的按 count 整表数组，并使名称展开按当前记录/实际需求有界驻留，去掉 `MAX_NAME` 的固定拒绝。有限 Image、u32 count/offset 与编码长度可给确定的候选与循环边界，checked 算术、取消检查、真实分配/读取失败仍分别给 typed 终态。须分别构造结构有效且超过每项旧界的语料及独立 oracle；`NAME_SEARCH` 和 delta 可用小语料，`MAX_WORK`／`MAX_SYMBOLS`／`MAX_NAME` 各自需独立跨界证明。E3b2d 的 1,000,001 名 quota fixture 仅到达 count/marker 额度判断，其中单字节展开名不足 type 加非空 name，不能用作 f 的有效大表 oracle；f 必须另造每名完整合法、marker/count/address 互相一致的语料。现有 257 名及长 token 用例也不证明 `0x3fff` 编码长度或 ULEB `0x7f/0x80` 边界，f 的 NAME_SEARCH/名称容量门须单独覆盖。stock Linux v6.6 生成端的 `KSYM_NAME_LEN=512` 原名输入约束使其末组几何上界至多 `256*(512+2)+7=0x20207`，低于旧 `NAME_SEARCH=0x40000`；因此不能声称已见 v6.6 原样生成的真实镜像遭该窗口漏检。跨旧窗测试针对本 parser 已接受的 `0x3fff` 编码语法及跨版本承诺，须明示其独立结构 oracle，不能冒称 stock v6.6 生成器产物。`MARKER_WINDOW>4 MiB` 若仅靠 u32 marker 数，至少需超过 1,048,576 项 marker（约 268,435,456 名），会同时跨 `MAX_SYMBOLS`／`MAX_WORK`；不能用 4 MiB names 区或单一私有位置测试假称公开门通过。可用稀疏且可重放的有效输入与受控读取核对共同闭包，但 public 完整结果与真实资源终态须如实记证据界；性能分析交由外部 profiler。具名未知：没有 token 数字特征的合法 v6.6 表能否由现有前端发现；所有候选的无漏枚举与有限驻留如何同时成立；极端有效表的可运行资源界。f 定稿须据固定源码和最小实验解决这些问题；合理真实 Linux kernel 的正确公开提取为硬目标，恶意输入须可取消、有限且具名失败，旧 Rust 性能仅诊断。

**E3b2f 具体设计（2026-12-02；F0-SCOPE-01 critic CLOSED／阻断0；设计不是生产实现／门通过）。** 本段细化上段的完整发现和容量目标，取代 §0.5 旧 `digitRun` 作为“支持语法”的搜索决定；已完成 E3b2a–e 的局部证据及旧 compact `extract` 不回写。固定依据为 Linux [v6.6 生成端](https://github.com/torvalds/linux/blob/v6.6/scripts/kallsyms.c#L365-L458)、[v6.6 消费端](https://github.com/torvalds/linux/blob/v6.6/kernel/kallsyms.c#L35-L119)和[头文件](https://github.com/torvalds/linux/blob/v6.6/include/linux/kallsyms.h#L15-L20)：所支持的 ARM64 v6.6 生成路径以 `output_label` 的 `.balign 8` 放置 count；共同的前向段是 u32 count、names、每 256 名一个 u32 marker、256 个 ASCIZ token、256 个 u16 token index；旧地址布局的地址表在 count 前，新地址布局的地址表在 index 后，二者须分别验证；index offset 随每项含 NUL 的长度**严格递增**，token 可以为空串（仍占一个 NUL）。`0..9` 连续单字节 token 是当前样本特征，不是格式保证。v6.6 生成器 `KSYM_NAME_LEN=512` 是该版本原名输入缓冲上限；普通路径的单字节长度最多 255；ULEB 路径的长度最多 `0x3fff`，首字节带续位时必须有第二字节且第二字节不得再带续位；256 项 token/index 是解析语法；不能据此声称其它 Linux 版本同样限制，也不能把空 token 拒成无效。允许空 token 的表仍须由被引用记录展开出类型和非空名称；没有有效名称的候选失败。

**发现与关联（`ALGO-02`，单一 Image 全扫描）。** 不再由 token 特征反向猜 marker/count。按实际 Image 长度枚举所支持 ARM64 生成布局的每个 8-byte 对齐 count 位置（非 ARM64 对齐须另行设计，不借此推断）：先读非零 u32，checked 计算 names 起点、最小记录字节数、`ceil(count/256)*4` marker 空间及 token/index 最小空间，超出来源即跳过；不以某一地址布局作所有模式的共同预筛。全零 count 区域每个位置只做这些常数检查；零密集但非零 count 的候选仍须按后续链验证，不能称为常数处理。对留下的位置，分别按已支持的普通单字节长度 `1..255` 与 ULEB 长度 `1..0x3fff`（首字节带续位时读取第二字节，第二字节续位为零）路径，从 names 起点流式走**恰好 count 条**非零编码记录，用 checked Long 跳到 names 末尾，要求到 marker 首项之间仅有对齐零填充。marker 起点由 names 末尾对齐唯一确定，项数由 count 唯一确定；逐项核对首项零、u32 严增和与每第 256 条记录起点完全相等，完整组仅用已证 `0x200..0x400100` 必要几何筛，末组按实测记录边界。token 起点由 marker 末端对齐唯一确定；顺读**恰好 256 个**可为空的 ASCIZ，核对字符语法、padding、其后 512 字节 index 的每项 offset 与 ASCIZ 起点完全一致且严格递增，不能借 `digitRun`、marker 窗口或最后 token 的任意长度上限剪枝。这样 count、names、marker、token、index 构成同一前向链；任一完整表都存在其真实 count 起点，且每个真实起点会被枚举。完成 token 验证后以第二次 names 流核对 token 引用、展开 type/非空名称、`_text`／`_end`；旧 absolute/relative/percpu 地址表从 count 前按各自宽度与 base 规则定位，新 absolute/relative/percpu 地址表从 index 后按各自对齐、宽度与 base 规则定位；六模式分别按 count、Image 大小和既有地址语义验证，不能用新布局的位置裁掉旧布局。每个通过的物理表以 count 起点、names/marker/token/index/地址区间、mode、全部展开名称/type、地址/percpu 标志及 `_text`／`_end` 锚点形成语义描述符；ordinary 与 ULEB 只是解码路径，不单独构成表身份。同一 count 与各物理区间、mode 下，若两条路径得到的名称/type、地址、percpu 标志和锚点逐值相同，则归一为同一有效表；若逐值不等价，则按既有歧义语义处理。**两张物理区间不同的完整有效表仍为 `SYMBOL_AMBIGUOUS`**，即使查询只命中第一表。必须扫描到 Image 尾部才发布唯一 `READY` 的可用记录及 `_text`。完整 names/token/index 且六种地址模式均无效的候选只在没有完整有效表时使终态为 `SOURCE_CORRUPT`／`symbol.address_table_corrupt`；若存在唯一完整有效表，该坏地址候选不改变 `READY`；若有两张不同物理区间的完整有效表，仍为 `SYMBOL_AMBIGUOUS`。没有完整有效表且没有完整 names/token/index 坏地址候选时按现有 absent 语义返回 `SYMBOL_ABSENT`。不得以首表、局部命中或暂定 sink 事件提前成功。

**F-RESOURCE-02 具名未知与 f0 边界。** count 前向方案尚未解决可被不可信 Image 触发的重叠 names record 重复工作。独立 critic 指定的 1 MiB motif 中，每 8 bytes 重复 `[07 00 01 00 00 00 00 00]`；每个 8-byte count slot 前4 bytes 是 LE `65,543`，后4 bytes 零填充，所以 `namesStart=countAt+8`；随后记录长度字节为 `07`、后续7 bytes 为 token refs，每条记录跨8 bytes。候选数 C 必须根据实际来源尾部几何及候选预筛精确计数，不能把估算 65,536 当样本事实。每个候选走 count 条后，`namesEnd=countAt+8+65,543*8=countAt+524,352`，`markerAt=align(namesEnd)`；该位置仍落在重复 motif 中，第一个 u32 读为 `65,543`，与格式首 marker 0 不符。错误根因是候选几何末端未接到真实 marker 表，不人为把 marker 元素改零。当前估算的朴素重复 visits 约为 C×65,543；准确 C、record visits 和截止尾部的可行候选数须由实验 fixture 按真实 source size 实测。该反例证明仅有有限图像与 interrupt 不足以给出可接受搜索代价，也没有证明所有语义重叠输入的终态/资源闭包。

**f0 内部几何实验（不切换生产／public 路径；`F-RESOURCE-02` 仍 OPEN）。** f0 限于 `:engine` 现有 `SymbolProviderTest` 中的 test-only 原型，不接入 `EmbeddedKallsymsParser.walkTokenStreaming`、`SymbolScanCoordinator` 生产分支、公开结果或 source/provider terminal，不替换当前算法，不增加磁盘 scratch 或新 owner。用两条分开的 primitive-array 视图（ordinary 与 ULEB）保存 `offset → nextOffset/sentinel`；只针对上述单一8-byte-stride motif 建立 `rankByOffset` 与 `endpointByRank`，通过 `rank(start)+count` 直接取得 count-step endpoint。这个 rank/endpoint 快路只适用于 f0 的单相位链，不构成一般分支/合流图的 level-ancestor 证明。所有数组由一个测试调用局部持有；输入来源/reader 与数组均由该 test fixture 生命周期拥有，finally/interrupt 路径关闭 reader 并释放引用，无临时磁盘文件。生产 token/type/name/`_text`/`_end`、marker 相位、地址模式仍不属于此原型；不能把几何 next(cursor) 说成完整 names 语义缓存，也不能推断其一般工作是 O(U+C)。

**f0 正确性、停止与通过条件（性能分析由外部 profiler 负责）。** 对 1 MiB motif 及逐档放大的相同 pattern，独立 oracle 逐项核算 count slot、namesStart、count-step endpoint、align 后 markerAt 和该位置四字节值；候选 C 由准确 source 尾部几何/候选预筛算出并同时报告锚点总数、完整 count-step 查询数、marker 首项廉价筛选数。ordinary/ULEB 每个 unique cursor 至多解析一次，count-step 查询不得逐条走65,543条记录；断言 U、C、transition decode count、count-step endpoint queries、marker 首项检查数、数组驻留几何与 source reader bytes 的精确关系，并验证 interrupt 后 reader 关闭和数组引用释放。endpoint 后先读 markerAt 首个 u32 作廉价筛选，motif 的 markerAt 落在重复 count 记录，故首项不匹配；记录有多少候选到达完整 marker 检查，不改写输入来强行制造零 marker。停止条件仅为测试调用收到中断、实际数组分配失败或来源读取故障；不设候选数/工作/耗时额度。每次停止均释放数组引用、关闭 reader，实验记未通过/未完成，不翻译为任何 public 状态。f0 通过只证明该 motif 单链的 transition arrays 避免 C×count 重走，并核对数组驻留几何；若任一 cursor 重复解码、count query 仍线性走记录、decode／查询计数与独立几何 oracle 不符、oracle 端点不符、reader 未关闭或数组引用未释放，f0 不通过并保持 `F-RESOURCE-02` OPEN。即使通过，它也不证明一般有向无环图祖先查询、marker/token/name/address 的 C×M/C×L 重叠工作、任意输入的资源终态或生产可用性；后续仍须另设计这些机制并由 critic 复审。f0 本身不是算法批准或实现授权。

**f0 test-only 实验实测（2026-12-02；非 production／public gate）。** `SymbolProviderTest.f0SingleChainGeometryAvoidsRepeatedCountWalks` 仅建立内存 motif 与 primitive arrays，没有调用 parser/coordinator/public scan，不产生 `SourceState`／`READY`。独立公式为 `U=N/8`，`C=U−65,543−1`（末端需能容纳完整 names count-step 与 4-byte marker 首项）；oracle 对每个候选独立算 `namesStart=countAt+8`、`endpoint=countAt+8+65,543*8=countAt+524,352`、`markerAt=align(endpoint)` 并核对该处 u32 仍为 65,543。最终 JDK 21 定向 Gradle 命令 exit 0，XML 为 tests=1、failures=0、errors=0、skipped=0。1 MiB：U=131,072、C/endpoint queries/marker checks=65,528、两路径 transition decodes=262,144 (=2U)、primitive arrays=7,864,328 B、reader bytes=786,368、caller-thread CPU=27.713 ms、RSS 样本最大值=127,664,128 B、oracle mismatch=0。2 MiB：U=262,144、C/endpoint queries/marker checks=196,600、decodes=524,288 (=2U)、数组=15,728,648 B、reader bytes=2,097,088、caller-thread CPU=9.621 ms、RSS 样本最大值=157,564,928 B、mismatch=0；`C₂−C₁=U₂−U₁` 符合固定尾部窗口公式，不将 CPU 抖动设为门槛。2 MiB 查询阶段中断：请求到 reader close 后本地返回 28,750 ns，reader bytes=525,224，数组引用在 finally 清空且 readerClosed=true；取消时已完成 117 个 endpoint/marker checks，非 0 结果明确是中断前进度。RSS 是进程在数组存在时及运行前后通过 `ps` 取得的样本最大值，不是峰值剖析器。首个 JDK 21 Gradle build 因 included-build snapshot 无输出而手动中断，exit 130；之后 `gradle clean` exit 0。最终代码一次 rerun 曾遇 Kotlin `compileTestKotlin` 缓存输出缺失；其后 `gradle clean` 首次因 clean 触发 Android CMake 重配置且缺 locked Capstone source 失败，`:android:unpackCapstone` exit 0 后 clean exit 0，最终定向门 exit 0。测试构造器的两个初始断言缺陷已在 debug 中修复：count u32 重组遗漏已读取的首字节；两倍输入的 C 按独立公式增长约三倍，移除错误的 `C₂=2C₁` 断言，改为检查 `C₂−C₁=U₂−U₁`。这项小样本只证明限定 motif 的每路径唯一 cursor 解码和 count-step O(1) endpoint 查询，未证明一般图算法、真实语义层、恶意输入资源闭包、`F-RESOURCE-02` 关闭或任何产品支持状态；`F-RESOURCE-02`／`ALGO-02`／`CAP-01`／`SEARCH-01`／E3b/E3 保持 OPEN。

**f1 待审 test-only 实验设计（2026-12-02；单一假设，未实施）。** 假设：多个 count 候选指向同一真实 marker/token/index 尾部时，精确共享物理尾部的 marker 与 token 语义事实能减少重复工作，且仍按不同 count/names 物理区间保留候选身份。先在 `:engine` test-only 原型构造双候选：countAt=0 为 264，countAt=8 为 263；后者 LE `[07 01 00 00]` 同时是前者第一条长度 7 的记录头，之后每条占 8 bytes。两条 names 流均在 offset 2120 结束，markerAt=2120，marker 数均为 2，值均须为 `[0,2048]`；每 256 条 checkpoint 分别相对各自 namesStart 核算。独立构造 256 个可为空的 ASCIZ token、严格递增 index、合法 type/非空 name 及共享尾部的 `_text`／`_end`，再尝试 index 后的 new-absolute 地址表。两个 count 的锚点索引差 1，相邻地址可以相等；但双候选完整有效性仍是实验未知，须由独立手写 offset、名称、地址 oracle 先逐值证明，才能称两张物理不同的表及预期歧义。若证明失败，报告首个冲突字节和判据，不把几何样本冒充有效表或放宽目标。随后尝试 K<=256 个同 markerCount、共享尾部候选；逐项证明 count 字节亦为前一条合法记录、endpoint、marker 相位、token/index 与地址，实际可构造 K 不预设。对照逐候选独立参考解码与 test-only exact 复用原型，断言 unique record/group、C、marker 比较、token 展开、reader bytes 与数组驻留的精确计数，并验证 interrupt 后 reader close；若工作仍随 C×marker 项数或 C×共享 names 长度增长，假设未通过。不得用概率 hash、任意候选/时间/字节额度或 B+tree/HLD 整套索引替代精确验证。数组和 reader 仍由测试调用拥有，失败/中断在 finally 释放并只记录实验结果；不接生产 parser/coordinator/public scan，不产生 SourceState/ProviderEnd。即使通过，f1 也仅证明实测共享尾部族；一般分支/合流、不同 token 表、ordinary/ULEB 非等价、六地址模式和恶意输入资源闭包仍未知，`F-RESOURCE-02`、`CAP-01`、`ALGO-02`、`SEARCH-01` 继续 OPEN。critic 核对双候选完整有效性及物理身份、歧义未漏、K 族相位和语义、实测工作计数、owner/中断收束与结论边界。只有后续完整生产设计经独立审查、公开有效跨界表与全部适用门通过，才可切 public 路径。

**f1 test-only 实测（2026-12-02；仅双候选原型）。** `SymbolProviderTest.f1SharedTailKeepsDistinctCompleteCandidateIntervals` 以手写布局／字节 oracle 验证 countAt=0/count=264 与 countAt=8/count=263：names intervals 分别 `[8,2120)`、`[16,2120)`；各自 names end 都是 markerAt=2120，marker 各为 `[0,2048]`，两组 256 项 checkpoint 均按各自 namesStart 得 2048。offset 8 的 8-byte slot `[07 01 00 00 00 00 00 00]` 同时是 B 的 count 与 A 首记录的长度和 7 refs；256 个 ASCIZ token 与严格递增 u16 index 在共享尾部只解码一次。每条记录均展开为 `T` 加非空名称，A 的 index 1／262 与 B 的 index 0／261 分别得到 `_text`／`_end`；index 后 new-absolute 64-bit 地址表位于 3816，264 个 u64 地址严格递增且 `< declared Image size 8192`，两候选分别得到 `_text`／`_end` 地址 `0x1004/0x1418` 与 `0x1000/0x1414`。逐候选独立 raw-byte reference walk 与精确复用原型的每个名称序列相同；names intervals 和 count identity 仍分别保留。实测 C=2、marker group=1、marker comparisons=2（逐候选朴素为4）、unique record decodes=264（逐候选总计527）、token expansions=1,848（逐候选总计3,689）、token entries=256、reader bytes=8,061、caller CPU=11.760 ms、进程 RSS 粗采样最大值=153,862,144 B；独立中断 reader 读103 bytes 后在请求至 close 28,917 ns 收束，两个 reader 最终均 closed。JDK 21 定向命令 `:engine:test --tests 'io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolProviderTest.f1SharedTailKeepsDistinctCompleteCandidateIntervals'` 最终 exit 0，XML tests=1/failures=0/errors=0/skipped=0。首次 oracle 运行因测试构造器在 offset 9 写入 token ref `00`，与 B count 期望的 `01` 冲突而失败；按同一格式约束修复 token/ref 编码后通过，没有放宽格式。没有尝试 K>2：简单 stride-8 平移的第三候选 countAt=16 需要 count 262 的首字节 `06`，但同一 byte 是共享 names record header `07`，该特定构造族不能扩展；不据此断言其它构造不可能。首轮 Gradle 定向任务因 included-build `DirectorySnapshotter.snapshotFile` 无进展而以 exit 130 中断；获准的 `clean` 首次遇缺 locked Capstone source 导致 Android CMake 两项失败，`:android:unpackCapstone` exit 0 后 `clean` exit 0，定向 JDK 21 门最终通过。实验仅证明此双候选共享尾部族的物理区间身份保留与精确访问复用；RSS 是 `ps` 粗采样而非峰值剖析，interrupt 是测试 reader 收束演示。没有调用 production parser/coordinator/public scan，没有产生 `SourceState`／`ProviderEnd`；`F-RESOURCE-02`、`CAP-01`、`ALGO-02`、`SEARCH-01` 与 E3b/E3 继续 OPEN，未形成生产算法或产品支持结论。

**逐项验收与证据界。** 测试构造器必须独立于 production parser 生成完整 count/names/marker/256 token/index/地址六模式及 `_text`、`_end`，另由手写布局或独立参考解码器核对精确 offset、名称、地址及 expected terminal；不能用受测 parser 重算 oracle。分别跨 `MAX_WORK=67,108,864` 的实际 parser 工作、`MAX_SYMBOLS=1,000,000` 条**每条 type+非空 name 有效**记录、`MAX_NAME=4096` 展开字节、`NAME_SEARCH=0x40000` 的真实 count 到 names 末组定位距离，覆盖 `0x7f/0x80` 和 `0x3fff` 编码边界；包含所有记录编码长度 `<=0x7f` 的完整表必须经 public raw Image 得到 `READY`，且 ordinary/ULEB 两条解码路径归一为同表；再测跨 `0x7f` 的名称长度按实际合法编码得到 `READY`，不把路径差异当第二表。容量用例适用 boot/gzip 路径和 `TEXT_RELATIVE` neighbor 对拍。另测无数字 token（含空 token）、两张物理不同完整有效表、同一物理区间/mode 下 ordinary 与 ULEB 等价解释、语义不等价解释、完整 names/token/index 但坏地址表仅存时 `SOURCE_CORRUPT`，以及该坏候选先于/后于唯一有效表时均 `READY` 且有效表记录一致；两张不同物理区间完整有效表仍 `SYMBOL_AMBIGUOUS`。覆盖六地址模式、密集零与密集伪 count、损坏 token/index/marker、晚期读、中断和 cleanup。f0 只运行前述 in-memory primitive-array 几何原型：独立 oracle 核对 count-step endpoint、派生 `markerAt` 与该处重复 motif 的 u32；不经 public 入口、不断言 `SourceState`／`READY`。以 U、C、transition decode、count-step endpoint 查询、reader bytes、数组驻留几何、独立 oracle 与中断后清理闭包判断实验，不宣称一般 DAG ancestor 或外存资源可行。无论结果如何，`F-RESOURCE-02` 仍 OPEN，完整 f 生产方案另行设计审查。后续生产候选、终态顺序、ordinary/ULEB等价、六模式、超旧容量有效公开结果及 >4MiB marker 必须另按完整 f gate 评审和验收。若真实完整设计/索引无法在可信资源条件下满足恶意输入的有限响应，保留具名阻断，不以几何原型、理论界或局部私有验证宣称 `CAP-01`／E3b 通过。按后续获批生产改动面运行 API/engine/Android host、隔离 Java/Android consumer、K2 contract、publication metadata 与可得的已指纹 GOLDEN；实际命令、指纹、独立 oracle、exit、通过／失败／错误／跳过逐项记录。旧 Rust 比速仅建议诊断。公共 API、阻塞调用、六地址语义、caller 暂定事件责任、旧 compact `extract`、Maven 身份、E4/E5/F 依赖均保留；已有 f0 局部实测，但仍无 f 生产代码或产品门证据。

**E3b2f2 `MAX_NAME` 独立生产子批设计（2026-12-02；非作者 critic 阻断0；用户已批准实施，适用本地门已通过）。** 本批只解除 public streaming 展开名称的任意 4096 字节拒绝，不接 f0/f1 test-only 原型，不实施 f 的完整发现方案。现行 `visitNames` 分配 `ByteArray(MAX_NAME+1)` 且超界返回 false，`parseNames` 和 `emitEntries` 共用该 visitor；有效长名因此可被误报 `SYMBOL_ABSENT`。真实 caller 仍同步调用 `KernelExtractors.scanSymbols(AndroidBoot/Arm64Image, selection, sink)`，事件在 `SourceEnd`／`ProviderEnd` 前仍暂定。保留 token 特征反向搜索、`MAX_WORK`、`MAX_SYMBOLS`、`NAME_SEARCH`、`MARKER_WINDOW`、现行 marker delta、六地址模式与歧义判据。Linux [v6.6 生成端](https://github.com/torvalds/linux/blob/v6.6/scripts/kallsyms.c#L365-L458)的 `KSYM_NAME_LEN=512` 仅限制该版本原始符号名输入；本 parser 可接受的 token 展开语法不受它约束。编码记录长度 `1..0x3fff`、256 token/index 项、type、打印性与非空名称校验保持。

**f2 数据流与文件边界。** `EmbeddedKallsymsParser.kt` 中 public streaming 的名称验证改为逐 token 引用、逐展开字节读取：checked `Long` 累加展开长度及 work，每条第一个字节为合法 type，后续须在 `0x21..0x7e`，至少 type 加一个非空名称字节；用固定长度比较识别 `_text`／`_end`，不为每条记录建完整 ByteArray/String。`NameFacts` 仍按 descriptor 持有 flags、引用数、展开长度并复用六模式；`Work.tick` 重放改用 checked Long，不在未证明可表示时窄化为 Int。现行 `MAX_WORK` 计量与中断检查保留。共用 `visitNames` 须以 `streamingTokens` 策略或独立 visitor 隔离旧 compact `parse` 的 4096 行为；`ElfSymbolParser.EAGER_MAX_NAME` 亦不动。因当前 `emitEntries` 先给所有名称建 String 而 `SymbolScanCoordinator.kt` 后筛 selection，仅允许在这两个 engine 文件之间传入原 `SymbolSelection`：ExactName 逐字比较；AllFragments 按 `SymbolSelectionRules` 的 ASCII 折叠做跨 token 片段匹配；Neighbor 根据地址、方向、空间、type/category filter 先确定最近坐标及全部同地址 aliases，再仅为最终并列 index 构造 String/record。Exact/Fragment 的同名匹配逐条发出，不缓存或去重。`TEXT_RELATIVE` 仍用已验证 `_text` 锚点，输出顺序、事件与 coordinator 一致；不改 public API、其它来源、owner 或 Maven 身份。

**f2 终态与独立 oracle。** 全表名称、marker、地址和 `_text`／`_end` 继续验证；不得因 selection 命中提前返回或漏掉不同完整物理表的 `SYMBOL_AMBIGUOUS`。普通/ULEB 无扩展的同表仍归一；坏 names 且无表维持 `SYMBOL_ABSENT`，names 合法但六地址均坏维持 `SOURCE_CORRUPT`；唯一有效表不被另一坏候选覆盖。必需输出的单名称超过 Java 单对象可表示长度给 `SourceEnd=LIMIT_EXCEEDED`／`ProviderEnd=FAILED`、`symbol.scan_limit`，真实 `OutOfMemoryError` 给外层 `Failed(RESOURCE,resource.allocation_failed)`，均不得化成 `ABSENT`；晚读、取消、sink、cleanup 保持原终态及优先序。`SymbolProviderTest` 构造 count=256 的完整有效 public raw Image：目标 encoded payload 是 1 个 type token 加 64 次 64-byte `x` token，共 65 refs、展开 4097 bytes；另有短 `_text`／`_end`、每 256 名 marker、256 token/index、new-absolute 地址表及 `_end-_text=declaredSize`。token table 保留现行发现器所需 `0..9` 数字特征，仅保证本窄批可达，不称其为格式保证。独立手写 byte/offset 与 token 展开 oracle 核对名称、type、地址、终态，并证明 `MAX_WORK`、`MAX_SYMBOLS`、`NAME_SEARCH`、marker 窗口与 delta 未先阻挡；不从受测 parser 反推预期。派生 boot v3/v4、gzip，覆盖 Exact/Fragment/Neighbor/`TEXT_RELATIVE`、filter、aliases、无关长名按需对象构造、ordinary `0x7f`／ULEB `0x80`／编码 `0x3fff` 格式界、损坏 type/打印性/引用、真实晚读、分配失败、中断、sink 与 lease/scratch 双清理，核对暂定事件失效和 lease 恰关闭一次。超 Java 对象界用受控接缝证明，不实分配巨物。

**f2 审查与门。** 非作者 critic 定点核对选择下推等价、checked 长度与资源分类、跨界有效 oracle、compact 隔离及本批独立性；阻断0后经用户批准实施。实施后跑 JDK21 定向 parser/selection 回归、API/engine/Android host、`verifyK2Contract`、`verifyIsolatedConsumers`、`verifyPublicationMetadata`，并按现有 GOLDEN 重跑四组已指纹 A301SO、issue #301、Mondrian、AOSP GKI 6.6 raw/gzip 的 public 查询；缺输入记 `NOT_RUN`，记录命令、指纹、exit、JUnit 通过／失败／错误／跳过及终态。本批通过只关闭 `MAX_NAME` 子债；`F-RESOURCE-02`、其余 `CAP-01`、`ALGO-02`、`SEARCH-01`、E3b/E3、设备门和 Maven 发布仍 OPEN。

**f2 实施与验证（2026-12-02；JDK 21，最终完整适用门通过）。** public streaming 现在逐 token 引用、逐展开字节验证名称，使用 checked `Long` 累计展开长度和 work；首字节 type、后续 `0x21..0x7e`、至少一个非空 name 字节、`_text`／`_end` 判定仍在名称物化前完成。名称不超过 Java 单对象安全数组界时，准确输出仅在 selection 匹配后创建 byte/string；Exact 逐字节比较、AllFragments 使用 ASCII 折叠跨 token 搜索，匹配重复仍逐条输出。Neighbor 首遍按地址、方向、空间、type/category filter 选最近坐标及全部并列 index，第二遍只为这些 aliases 创建名称和 record；`TEXT_RELATIVE` 继续使用候选已验证 `_text` 锚点。超过单对象安全界返回 `LIMIT_EXCEEDED/symbol.scan_limit`；实际名称、matcher、别名及结果对象分配失败转 `RESOURCE/resource.allocation_failed`。取消、sink 失败、晚读与外层 source/scratch cleanup 仍由原调用 owner 收束。普通路径保留完整候选与歧义扫描，不因 selection 提前终止。旧 compact `walk/parse` 仍执行 `MAX_NAME=4096` 行为；不改公共 API、其它来源、owner、Maven 身份或 f0/f1 原型。
新增独立构造的完整 public raw Image：type 加 4096-byte name 共 4097 expanded bytes，Exact 查询实际 `READY` 并核对完整名称、type/地址及 completed terminal；同一边界的 compact `walk` 仍拒绝该表。另有实际含 5000-byte 未选名称的有效表，Exact 仅输出 `init_task`；selection 矩阵逐条核对 Exact 两个同名结果、AllFragments 三个满足全部片段的结果、Neighbor 最近坐标下两个重复别名及一个不同名 alias 的顺序，以及 DATA category／raw `T` 字母过滤。局部 JDK 21 测试最终 XML 2/0/0/0；开发中发现并修复 matcher 下标与相应 expected 值，未改宽验收条件。
最终完整命令 `./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`，在 JDK 21／Gradle 9.7、四组真实样本环境均为绝对路径时 exit 0（130 actionable tasks）。JUnit XML：API 37/0/0/0，engine 205/0/0/12，Android host 14/0/0/0；engine 的12项为可选来源／设备环境跳过，失败／错误均0。A301SO `boot.img` `/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`、issue #301 `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301/boot.img` 与 `issue-301-kallsyms.txt`、Mondrian `mondrian-boot_b.img` 与 `mondrian-proc-kallsyms.txt`、AOSP GKI 6.6 `aosp-gki66-12996908/{kernel-6.6,kernel-6.6-gz,System.map}` 的四个登记 GOLDEN 测试均本轮实际运行；登记 SHA 与独立对拍值沿用 E3b2e 证据。K2 contract、隔离 Java／Android consumer、publication metadata staging 与 API jdeps 通过，Android debug/release native build 完成；未上传 Maven。`MAX_NAME` 子债关闭；`F-RESOURCE-02`、其它 `CAP-01`、`ALGO-02`、`SEARCH-01`、E3b/E3、设备门及正式发布仍 OPEN／NOT_RUN。

**E3b2f3 test-only 分支合流 count-step 实验（2026-12-02；单一几何假设；非作者 critic 阻断0；test-only 实施与 JDK 21 定向门已通过）。** 本批只验证 count-forward 图中不同入口合流后的精确 endpoint 查询和共享 edge 工作量；不延伸 f1 的完整有效表结论。固定 byte oracle：8-byte 对齐的 countAt=8 是 LE 16，countAt=16 是 LE 15；A 从 16 的首记录跨 16 bytes 到 32（ordinary 长度 15），B 从 24 的首记录跨 8 bytes 到 32（ordinary 长度 7），countAt16 字节同时是 A 的记录头与 payload，offset 24 的 07 同时是 A 的 payload 与 B 的记录头。32 起有 15 个长度 7、每项占 8 bytes 的共享记录边，末端 152。独立 raw-byte walk 逐 byte 核对重叠、每条边 [start,end)、两入口在 32 合流与 count 步数：A 的 16 步落在 152，B 的 15 步落在 144；ordinary 与 ULEB 对这些小于 0x80 的记录同向。offset 16 同时是 B 的 count 位置与 A 的真实记录起点；前向候选/记录图从 16 分别进入 B 的 namesStart=24 和 A 的 recordNext=32，再由 B 的首记录在 32 合流。count 起点边与 record 边须标不同类型，count-step 只计 record 边。同一确定性共享后缀不能令两者都在 152 结束：A 合流后还需 15 步，B 仅需 14 步；B 若在 144 接零 marker，又与 A 在 144 的最后一条非零长度记录冲突。因此本 fixture 不放 marker/token/index/address，不称两张完整有效表、歧义或 public READY；记录首个冲突 offset，不改 expected endpoint 凑共享尾部语义。

**f3 查询、测量和停止判据。** 在 :engine test-only 内对同一批 bytes 建 ordinary/ULEB 的精确 offset→next/sentinel 图，离线反向 DFS 仅在已证明的路径上以 `path[depth-count]` 回答 count-step endpoint；对 144、152 两个终点分别保留路径上下文，禁止拿 152 的路径回答 B。每个入口另由不调用被测图或 DFS 的 raw-byte reader 逐条推进 count 次，比较全部中间 offset、最终 endpoint 和首个 mismatch。固定小例 C=2、逐候选 visits=31、unique record edges=17（两条首边加共享 15 条），均为手算 oracle，非实测值。可复制互不相交的同构小例测总量增长；若另有可逐 byte 证明的参数化分支族，才扩展共享后缀长度或单图候选数，逐档断言 C、U、unique `(mode,offset)` decode、DFS edge visits、endpoint queries、朴素 visits、reader bytes 与数组驻留 bytes 的精确关系；若查询仍按候选重走共享后缀、任一 cursor 重复解码、endpoint 不符或 reader／数组未清理，实验不通过。测试调用独占 reader 和数组，正常、读取失败、分配失败及 interrupt 均在 finally 清空引用并关闭 reader，断言中断后 reader 关闭且数组引用释放；停止只由实际中断/故障触发，不设任意候选、时间、字节或工作额度，不创建磁盘 scratch。JDK 21 仅跑定向 :engine:test 并记命令、exit、JUnit 通过/失败/错误/跳过。非作者 critic 只读核对 byte oracle、双终点、工作计数、owner/中断与结论边界；通过只证明此测试图的 count-step 查询，不接生产 parser/coordinator/public scan 或 SourceState。一般分支图、完整有效候选的 marker/token/name/address 共享、ordinary/ULEB 非等价、恶意输入资源闭包及生产方案仍未证明；`F-RESOURCE-02`、其余 `CAP-01`、`ALGO-02`、`SEARCH-01`、E3b/E3 保持 OPEN，完整 f 仍需独立设计审查与适用产品门。

**f3 test-only 实测（2026-12-02）。** 新增 `SymbolProviderTest.f3BranchMergeCountStepQueriesMatchIndependentRawWalks`，只用独立合成 bytes 和局部 reader/数组，不接生产 parser、coordinator 或 public scan。raw-byte oracle 确认 countAt 8/16 的 LE16/LE15、offset 16/24 的重叠字段、A/B 首边均到32、共享边及完整中间 offset；各自 endpoint 为152/144，首个不可共享冲突符合上述手算。JDK 21.0.11 定向命令 `./gradlew -Dorg.gradle.java.home=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home :engine:test --tests io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolProviderTest.f3BranchMergeCountStepQueriesMatchIndependentRawWalks --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0；JUnit XML 为 tests=1, skipped=0, failures=0, errors=0。ordinary 与 ULEB 各实测 C=2、U=17、unique decode=17、DFS edge visits=17、endpoint queries=2、逐候选 raw visits=31、raw reader=31 bytes、graph reader=17 bytes、驻留 primitive arrays=996 bytes；CPU 分别 5,100,000 ns／81,000 ns，RSS 粗样本均 29,765,496 bytes。中断请求至 close=39,292 ns，readerClosed=true；注入读取失败及模拟分配失败均在 finally 清数组并关闭 reader。早期开发断言发现两处实验代码几何假设错误（A 首边长度与反向 DFS 分支上下文），均按计划修复后定向门通过，oracle 和预期 endpoint 未改。RSS 含测试进程其它对象，单例小图 CPU/RSS 不是规模趋势证明。仅此 count-step 共享图实验通过，不声称完整有效表、歧义、READY、一般图或生产行为；所有其余容量与 E3b/E3 状态保持 OPEN。

**E3b2f4 test-only 分支合流 count-step 实验设计（2026-12-02；独立 critic 阻断 0；按用户已授权的 E3b 范围实施）。** 本批只检验 f3 的抽象双入口图以外，在**完整有效表前提**下的非平凡分支合流 count-step endpoint 是否能精确复用每个 `(decode mode, physical offset)` 的 record edge；共享 marker/token/name/address 的语义优化不在本批。仍仅在 `:engine` 的 `SymbolProviderTest` 建 test-only reader／primitive-array 原型，不调用 `EmbeddedKallsymsParser`、`SymbolScanCoordinator` 或公开扫描；不改生产文件、API、语法、六地址模式、终态或资源 owner。f1 已证明完整双表共享尾部，但其首边直接进入第二入口；f3 的不同首边合流尚无完整 marker/token/index/address 表。本批先证明一个不同首边合流的双表 fixture 真正完整有效，再用同一端点查询方法做参数化图测试；若前提不能成立，报告第一处字节或语义冲突并停批，不以抽象图结果替代完整表前提。

**f4 完整表可行性与独立 oracle。** 固定候选字节几何为 A `countAt=0,count=16,namesStart=8`，B `countAt=16,count=15,namesStart=24`；A 前两条 record 为 `8→16`（长度7）、`16→32`（长度15，offset16 的首4字节也须是 B 的 LE count 15），B 首条为 `24→32`（长度7，offset24 的长度字节也是 A 的 token ref），再由 32 起 14 条长度7的共享 record 到 namesEnd=markerAt=144。独立构造一项 marker `[0]`、256 个 ASCIZ token 与严格递增 index、每条 type 加非空 name、同一 new-absolute 地址尾部，并把 `_text`／`_end` 放在共享记录中，例如物理记录32/48，分别是 A index2/4、B index1/3。地址尾部两个候选均读同一前缀的不同长度；须逐项证明 ordinary 地址非降序、`_text` 前无更小 ordinary 地址、`_end` 后无更大 ordinary 地址、两锚点及各自 `_end−_text=declaredSize`，不能因共用物理尾部自动判二者语义有效。构造器写完后，独立 raw-byte/reference oracle 不调用被测图，逐 byte 核对双重身份、每条中间 offset、完整 names/marker/token/index/地址和两张不同物理区间表的名称/type/地址；如果任何 token ref、marker 相位、地址或锚点无法同时成立，记录第一处冲突并停批，不能降低“完整有效表”前提或调整 expected endpoint。仅此前提通过后，增加 `K=3,8,16` 个不同首边于同一 cursor 合流的 byte-backed count-step 图：`countAt(i)=8+8i`、`namesStart(i)=16+8i`、`join=16+8K`，首边长度 `8*(K−i)−1`，首 count 为 `8K`，其余 count 由重叠记录头的原始 LE bytes 决定；`K=3` 的三个首边应为 `16→40`、`24→40`、`32→40`，count 为 `24,23,15`。扩展图只检验几何，不冒称又构成完整表；复制互不相交的分量形成 U/C 档位。ordinary 与 ULEB 对 `<0x80` 首字节应同向；另用合法两字节 ULEB 前缀的独立分量验证两模式 next 分歧，不把两模式合并索引。每个图入口的全部中间 offset／endpoint 仍由独立 raw walk 核对。

**f4 查询、资源与停止判据。** 对同一 bytes 分别建立 ordinary／ULEB 精确 `offset→next/sentinel`，只在独立 oracle 证明的可达 edge 上建反向邻接；有效 edge 严格向前，离线反向 DFS 保留当前路径，仅在该入口的路径上下文内回答 count-step 祖先，不能拿另一分支的 endpoint 路径代答。逐入口独立 raw walk 是结果 oracle，不参与被测图／DFS。对完整双表和参数化图逐档记录 C、U、unique `(mode,offset)` 解码、DFS edge visits、endpoint queries、朴素 record visits、reader bytes、primitive arrays 峰值字节、独立 oracle 对应的计数关系；若任一 endpoint／中间 offset 不符、同一 `(mode,offset)` 重复解码、DFS 访问数超过 U、查询沿共享后缀逐条重走、数组驻留随 C×后缀长度复制，或实际读取／驻留与断言不符，实验失败。该计数可直接反证或支持**本原型在实测图上**的 O(U+C) 查询工作；性能表现由外部 profiler 分析；此处计数不证明一般复杂度或生产可用。reader 与数组由本次测试调用持有；正常、实际读取故障、模拟分配故障和 interrupt 均在 finally 关闭 reader、清除引用并断言中断后 reader 关闭、数组引用释放；仅实际中断／故障停止，不设候选、时间、读字节或 work 任意额度，也不建磁盘 scratch。JDK 21 只跑定向 `:engine:test`，记命令、exit 与 JUnit 通过／失败／错误／跳过；非作者 critic 只读核对完整表 byte/语义 oracle、非平凡多分支、模式分离、准确计数和 owner／中断。通过仅允许说独立证明有效的双表及抽象扩展图的 count-step 查询通过；共享 marker/token/name/address 的**生产复用**、所有候选的恶意输入资源闭包、生产算法及 public 门仍待后续单独设计与验证，`F-RESOURCE-02`、`CAP-01` 其余额度、`ALGO-02`、`SEARCH-01` 和 E3b/E3 均保持 OPEN。
**f4 test-only 实施与定向证据（2026-12-02；本地窄门通过，按用户裁定移除库内性能采样）。** `f4CompleteTwoCountSharedMergeFixtureHasIndependentRawOracle` 用独立 raw-byte walk 证明 LE32 count 16/15、namesStart 8/24、首边 8→16→32 与 24→32、共享记录至 marker 144；marker[0]=0、对齐零填充、token 起点 152、256 ASCIZ token 和严格递增 u16 index。两个候选全部 16/15 行均与独立字面 `(name,type,address)` tuples 对拍；共享物理 32/48 为 `_text`/`_end`，A index 2/4、B index 1/3，地址前缀 `a0=a1=a2=t`、`a3..a15=e` 满足非降序、锚点边界、两表 `_end−_text=declaredSize` 和图像范围，完整双表有效性成立。K=3/8/16 ordinary/ULEB 图逐中间 offset 与 endpoint 对拍，C/U=3/26、8/71、16/143；每个 `(mode,offset)` 唯一 decode 一次，DFS edge visits=U、endpoint queries=C；两字节 ULEB `80 01` next=138，ordinary 对同一首字节拒绝。读故障注入发生于 forward graph 建立期间，allocation failure 注入于 reverse adjacency 建立期间；两者均在 reader 和数组 owner 已建立后触发，finally 清空全部数组引用并关闭 reader；interrupt 也经 finally 关闭。JDK 21.0.11 定向命令 `./gradlew -Dorg.gradle.java.home=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home :engine:test --tests io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolProviderTest.f4CompleteTwoCountSharedMergeFixtureHasIndependentRawOracle --tests io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolProviderTest.f4ParameterizedCountStepBranchGraphsMatchRawWalks --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0；JUnit tests=2, skipped=0, failures=0, errors=0。首次 Gradle 运行受预存重复 build-identity 阻断，按用户明确授权 Gradle clean exit 0 后重跑通过；未使用 Git clean。CPU、RSS 和时延由外部 profiler 负责，不作为本测试门禁。f4 只证明此双表 fixture 与所测图，不接 production parser/coordinator/public scan，不构成 READY、ambiguity、一般图或 E3b/E3 完成证据；`F-RESOURCE-02`、其余 `CAP-01`、`ALGO-02`、`SEARCH-01` 仍 OPEN。

**E3b2f 性能职责裁定与 M 级私有清理实施证据（2026-12-02；本地适用门通过）。** 用户明确要求性能分析交外部 profiler；f0–f4 中旧 CPU、RSS、耗时与中断时延只作历史观测，不再是验收条件。已从 `EmbeddedKallsymsParser`、`SymbolScanCoordinator` 与 `IndexedImageBytes` 删除 production `TokenScanMetrics` 类型、传递和采集；`Work.tick`、checkpoint、checked work 累计及 `MAX_WORK` 判定保留。`SymbolProviderTest` 删除旧 parser/cache/performance 计量用例及 f0/f1/f3 的 CPU/RSS/时延采样与输出，保留 f0/f3/f4 的 C/U、decode、endpoint、独立 oracle 与 reader/数组 cleanup 断言；无 CPU/RSS/process/nanoTime 采集调用。取消、public/terminal 合同、selection、六地址模式、owner 与旧 compact 行为未改。原 `failNameFactsAllocation` metrics flag 改为 coordinator 的 `resourceAllocationFailure()` 纯分类 helper；测试只核对 `Failed(RESOURCE,resource.allocation_failed)` 映射，不声称实际分配故障、parser OOM 捕获路径或无匹配 end-to-end 已确定触发。生产中 NameFacts 的可捕获 OOM→`SymbolAllocationFailure` 及 coordinator RESOURCE catch 仍接线，未由本批故障注入实测。`MAX_WORK` 的取消/替代仍待独立完整发现／容量算法设计、审查与公开跨界验证；`F-RESOURCE-02`、其它 `CAP-01`、`ALGO-02`、`SEARCH-01` 与 E3b/E3 继续 OPEN。

**M 批验证与真实输入（2026-12-02）。** JDK 21／Gradle 9.7 完整命令 `KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img KSE_TEST_510_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301/boot.img KSE_TEST_510_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301-kallsyms.txt KSE_TEST_MONDRIAN_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-boot_b.img KSE_TEST_MONDRIAN_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-proc-kallsyms.txt KSE_TEST_AOSP_GKI66_DIR=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/aosp-gki66-12996908 ./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0（130 actionable tasks）。JUnit XML: API 37/0 skipped/0 failures/0 errors; engine 205/12/0/0; Android host 14/0/0/0. K2 contract, API jdeps, isolated Java/Android consumers, publication metadata staging, Android debug/release native builds all passed. The final full run used the correct absolute paths: A301SO boot `/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`, issue #301 boot and kallsyms at `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301/boot.img` and `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301-kallsyms.txt`, Mondrian boot and saved kallsyms at `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-boot_b.img` and `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-proc-kallsyms.txt`, and AOSP GKI 6.6 `kernel-6.6`, `kernel-6.6-gz`, and `System.map` under `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/aosp-gki66-12996908/`. Full-run JUnit XML confirms all four GOLDEN cases executed; JUnit XML is API 37/0/0/0, engine 205/12/0/0, Android host 14/0/0/0. An earlier full attempt left an orphan `NOTICE 10` in `api/build/resources/main`; after confirming source resources have no duplicate and `prepareLegalResources` inputs are only root LICENSE/NOTICE, `unpackCapstone clean` and a following `unpackCapstone` both exited 0; the clean-output full gate above passed. No Git cleanup or publication occurred.

**E3b2c historical evidence clarification (2026-12-02).** The dated E3b2c paragraph above records the then-existing metrics and injected NameFacts allocation failure test as historical evidence. The M batch removed that test injection and production metrics seam; its current replacement verifies only the RESOURCE classification helper as stated above. Do not read the historical injection record as evidence that this M batch deterministically exercised the production parser’s allocation-failure path.

**E3b2f5 单 marker `NAME_SEARCH` 几何子批设计（2026-12-02；独立审查阻断0，已获实施授权并完成）。** 本批细化 E3b2f 对合法完整表不受任意 count 回溯窗漏检的上层目标，只处理恰有一个 marker、count 为 1..256 的 public streaming 表。当前 `KernelExtractors.scanSymbols(Arm64Image/AndroidBoot, selection, sink)` 经 `SymbolScanCoordinator` 调用 `EmbeddedKallsymsParser.walkTokenStreaming`：`readMarkers` 得到唯一 marker 后，`approximate=markerAt−markers.last()=markerAt`，但反向 count 位置只查至 `markerAt−NAME_SEARCH`，其中 `NAME_SEARCH=0x40000`。单个合法 ULEB 名称记录最多占 `0x3fff` 个 token 引用加 2 字节长度前缀，故 256 条的编码跨度 `L≤256*(0x3fff+2)=0x400100`；count 在 8 字节对齐位置、names 从 `countAt+8` 开始、marker 在 `align8(namesEnd)`，所以 `markerAt−countAt=8+align8(L)≤0x400108`。这个**格式推出的单 marker 上界**替换该分支的旧固定搜索窗；对 `markers.size>1` 仍保留当前 `NAME_SEARCH`，不把单 marker 推导套给多 marker。扫描仍按原 8 字节 count 位置顺序、检查真实 Image 长度与 checked Long 减法，不增加候选数、耗时或读字节配额，也不改变无数字 token 的发现前端。实现仅改 `engine/.../internal/symbol/EmbeddedKallsymsParser.kt` 的 streaming count 搜索下界与相应受控几何检查；`engine/.../internal/symbol/SymbolProviderTest.kt` 增加独立 fixture 与公开回归。旧 compact `walk/parse` 的 `NAME_SEARCH=0x40000`、`MAX_NAME` 及其它旧行为不变。公共 API、六地址模式、selection、事件顺序、source/reader/scratch owner 与 Maven 身份不变。

**f5 独立公开 oracle 与终态。** 测试构造完整 ARM64 raw Image，64-byte header 的 `ARMd` magic 位于 offset 56，header 与表字段不重叠：countAt=64、count=256、namesStart=72，前两条编码出 `_text`／`_end`（编码占 7／6 bytes），后 254 条各以合法两字节 ULEB 前缀编码 1033 个引用，展开为合法 type 加非空可打印名称；首 marker 为 0，names 末端只补对齐零。由独立算式得到 `L=7+6+254*(1033+2)=262903`、`markerAt−countAt=8+align8(L)=0x40300`，已跨旧 `0x40000` 且远低于 `0x400108`。256 个 ASCIZ token 与严格递增 u16 index 均由独立 builder 逐 byte 写入，并保留现行发现器要求的连续单字节 `0`…`9` token 特征；其后写完整 new-absolute 64-bit 地址表，使 `_text=0x1000`、`_end=0x2000`、普通地址非降且 `_end−_text=declaredSize=0x1000`。独立 raw-byte walk 核对每条记录的起止、type/name、marker/token/index、256 个地址、Image header 与完整来源长度；不能从受测 parser 反推 expected。旧`0x40000` floor 的独立几何断言证明其排除`countAt=64`，新`0x400108` floor 包含该位置；旧实现变更前没有运行此public fixture，故旧public结果及`SYMBOL_ABSENT/symbol.no_table`基线为`NOT_RUN`，不能把几何推断记成实测。新公开`scanSymbols(Arm64Image, ExactName("_end"))`取得唯一`_end`精确地址，事件顺序为ProviderBegin、SourceBegin、暂定SymbolMatch、READY SourceEnd、COMPLETED ProviderEnd，且Completed携带的`AnalysisSummary`计数相符，不能用私有parser seam代替。另经boot/gzip和`TEXT_RELATIVE Neighbor`路径对拍。已有通用测试继续覆盖坏候选、歧义与终态；f5 fixture没有单独构造坏地址候选与双物理有效表，故这些新几何下的特定情形为`NOT_RUN`。保留普通／ULEB 归一、六模式和既有真实输入回归。fixture 的 256 count、一个 marker、实际 Image 长度与 4 MiB marker 回溯界须逐项证明不先触发其它额度；`MAX_WORK` 保持生产原值，公开 READY 即为本 fixture 未被该额度截断的实际证据，不增库内性能采样。读取失败、中断、sink 异常及 cleanup 继续使用既有 typed 终态与 caller 暂定事件规则，必要定向回归核对 lease 恰关闭一次。CPU、RSS 和时延只由外部 profiler 测量。

**f5 审查、门与剩余债。** 本批修正一类已支持编码的公开漏检；它不解除多 marker `NAME_SEARCH`、`MAX_WORK`、`MAX_SYMBOLS`、`MARKER_WINDOW`、无数字 token 发现及重叠候选重复工作。单 marker 最坏需检查的对齐 count 位置有格式有限界，但全调用面对多个伪 token/marker 的资源闭包仍未证明，`F-RESOURCE-02`、`CAP-01` 其余额度、`ALGO-02`、`SEARCH-01`、E3b/E3 均 OPEN；不能由本 fixture 推断所有正常 Linux kernel 或恶意输入均完成。非作者 critic 须核对几何上界、独立完整表 oracle、public 可达性、旧 compact 隔离、失败与资源边界；阻断关闭并获用户批准后才实施。实施后按改动面跑 JDK 21 API/engine/Android host、K2 contract、API jdeps、隔离 Java/Android consumer、publication metadata，重跑已指纹 A301SO、issue #301、Mondrian、AOSP GKI 6.6 raw/gzip GOLDEN；逐项记实际命令、输入指纹、expected/oracle、exit、通过／失败／错误／跳过，缺真实输入记 `NOT_RUN`。设备及 Maven 发布不随本批标为通过。


**E3b2f5 实施、自检与门证据（2026-12-02；本地适用门通过）。** `EmbeddedKallsymsParser` 仅在 `streamingTokens && markers.size == 1` 时用 `SINGLE_MARKER_NAME_SEARCH=0x400108` 计算 count 搜索 floor；多 marker 和 compact 分支继续使用 `NAME_SEARCH=0x40000`。f5 独立 raw Image 测试在 offset 0..63 写完整 header（`ARMd`@56、declared size=`0x1000`），countAt=64/count=256/namesStart=72，markerAt=`0x40340`、tokenAt=`0x40348`、indexAt=`0x40548`、addressAt=`0x40748`、source tail=`0x40f48`。256 个 raw walk tuples 含 type/name/address；ULEB name 跨度 `262903` bytes，marker-count delta=`0x40300`；显式几何断言证明旧 floor 大于 countAt、新 floor 不大于 countAt。该 Image 从 public `scanSymbols` 返回精确 `_end=0x2000`，READY/COMPLETED；事件顺序及 `AnalysisSummary` 计数一致。raw、Android boot、gzip 和 TEXT_RELATIVE Neighbor 对拍均通过。旧代码在实施前未运行该 public fixture，旧 public `SYMBOL_ABSENT` 基线为 `NOT_RUN`，只记录独立 floor 几何推断。f5 fixture 不单独构造坏地址候选及两张物理有效表；此搜索窗口下的特定坏候选/歧义 proof 为 `NOT_RUN`，既有通用相关测试保留。公开成功证明本 fixture 未被 256 项 count、Image 长度或 `MAX_WORK` 截断，不外推全恶意输入资源闭包。

JDK 21／Gradle 9.7 完整命令：`KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img KSE_TEST_510_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301/boot.img KSE_TEST_510_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301-kallsyms.txt KSE_TEST_MONDRIAN_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-boot_b.img KSE_TEST_MONDRIAN_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-proc-kallsyms.txt KSE_TEST_AOSP_GKI66_DIR=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/aosp-gki66-12996908 ./gradlew -Dorg.gradle.java.home=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0 (130 actionable tasks). Final JUnit XML: API 37 tests, 0 skipped/failures/errors; engine 206 tests, 12 skipped, 0 failures/errors; Android host 14 tests, 0 skipped/failures/errors. XML confirms f5, A301SO, issue #301 5.10.168 boot+snapshot, Mondrian boot+saved snapshot and AOSP GKI 6.6 raw/gzip+System.map GOLDEN tests all executed. Inputs and SHA-256: A301SO boot `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`; issue #301 boot `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438`, kallsyms `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`; Mondrian boot `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713`, saved kallsyms `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`; GKI kernel-6.6 raw `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`, gzip `994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`, System.map `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`. K2 contract, isolated Java/Android consumers, publication metadata staging and API `jdeps` passed (`java.base` only); Android debug/release native builds passed. `git diff --check` exit 0. No device gate, Maven Central publication, or commit was performed. `F-RESOURCE-02`, multi-marker `NAME_SEARCH`, remaining `CAP-01`, `ALGO-02`, `SEARCH-01`, E3b/E3 remain OPEN.

**E3b2f6 多 marker `NAME_SEARCH` 几何子批设计（2026-12-02；独立审查阻断0；已实施；本地适用门通过）。** 本批继续细化 E3b2f「合法完整表不因任意 count 回溯窗漏检」的目标，只处理 public streaming 中 `markers.size>1` 的 count 搜索下界，不改变单 marker f5 的 `0x400108` 或旧 compact `walk/parse` 的 `NAME_SEARCH=0x40000`。真实调用链仍为 `KernelExtractors.scanSymbols(Arm64Image/AndroidBoot, selection, sink)` → `SymbolScanCoordinator` → `EmbeddedKallsymsParser.walkTokenStreaming`；输入、同步返回、暂定事件、READY/失败终态、source lease 和 reader/scratch owner 不变。当前多 marker 分支用 `approximate=markerAt−markers.last()`，却只回溯 `0x40000`；最后一个 marker 的值是从 namesStart 起算的最后一组起点，不必按 8 字节对齐。令其值为 `p`、最后一组实际编码长度为 `G`、末端零填充为 `q`。`visitNames` 每 256 条核对 marker、最终要求 `align8(namesEnd)=markerAt` 且填充全零；有效表有 `approximate−countAt=8+G+q`。最后一组含 1..256 条，每条最多 `0x3fff` 个 token 引用加 2 字节 ULEB 长度前缀，故 `G≤256*(0x3fff+2)=0x400100`；`q∈0..7`，得到可达到的统一上界 `0x40010f`。f5 的 `0x400108` 不能用于多 marker：当 `p mod 8=1`、`G=0x400100` 时 `q=7`。本批仅把 public streaming 多 marker 的 floor 改为 `max(0, approximate−0x40010f)`，按原顺序检查 8 字节对齐 count 位置且包含 floor；不增加候选、时间、读字节或 work 任意额度，不改 marker delta、u32 检查、六地址模式、token 发现、selection、API、Maven 身份或终态判据。有效表的 marker 值仍须落在 u32 范围并严格递增；`readMarkers` 的相邻 marker delta 上界只约束已出现的相邻组，不约束最后一组长度，故最后一组上界必须由 record 格式及 `visitNames` 给出。`checkedAdd`／实际 Image 长度守卫继续生效；本批不解除 >u32 marker 表、`MAX_SYMBOLS`、`MAX_WORK`、`MARKER_WINDOW` 或其它 `CAP-01` 债。

**f6 独立完整表 oracle 与公开验收。** 在现有 `SymbolProviderTest` 定点增加 512 行 raw ARM64 Image：64-byte header 与表不重叠，`countAt=64`、`namesStart=72`；首组 `_text`／`_end` 两条占 7／6 bytes，253 条 2-reference 名称各占 3 bytes，另 1 条 4-reference 名称占 5 bytes，使第二组 marker `p=777` (`mod 8=1`，满足现有 marker delta `0x200..0x400100`)。第二组 256 条各用两字节 ULEB 长度和 1033 个引用，占 `G=256*(1033+2)=0x40b00`；由独立算式得到 `namesEnd=265809`、`markerAt=265816`、`q=7`、`approximate−countAt=0x40b0f`。旧 floor=`approximate−0x40000=2895` 排除 countAt=64，新 `0x40010f` floor 经 0 截断后包含它。两个 marker、仅对齐零填充、256 个 ASCIZ token／严格递增 u16 index、发现器所需连续单字节 `0`…`9` token，以及完整 new-absolute 512 项地址尾部由独立 builder 写入；`_text=0x1000`、`_end=0x2000`、其它 ordinary 地址非降，且 `_end−_text=declaredSize=0x1000`。不调用被测 parser helper 的 raw-byte reader 逐条核对 512 条 `(offset,next,type,name,address)`、两组 marker 相位、token/index、地址、header 和真实 source tail；expected 不从 parser 结果反推。显式断言 count≤`MAX_SYMBOLS`、两个 marker 的 u32 值及 delta、Image 长度、token 与 marker 相距小于 4 MiB，旧窗排除／新窗纳入 count；公开 READY 才证明此 fixture 未被现有 `MAX_WORK` 截断。经公开 `scanSymbols(Arm64Image, ExactName("_end"))` 断言唯一精确地址、ProviderBegin → SourceBegin → 暂定 SymbolMatch → READY SourceEnd → COMPLETED ProviderEnd 与 `AnalysisSummary` 计数；另对 raw/Android boot/gzip 和 `TEXT_RELATIVE Neighbor` 入口做必要对拍，保留 f5 单 marker 和 compact 回归。若在实现前未运行旧 public fixture，旧 `SYMBOL_ABSENT` 基线记录为 `NOT_RUN`，只把旧 floor 漏检称为独立几何推断。

**f6 失败边界、审查与门。** 扩大搜索范围后，坏地址候选与唯一完整有效表共存仍应由有效表胜出；仅坏地址候选为 `SOURCE_CORRUPT`，两张物理不同的完整有效表为 `SYMBOL_AMBIGUOUS`，ordinary/ULEB 归一照旧。新 fixture 只证明其单个有效表，不自动证明这些组合在新几何下均已构造；通用既有回归与适用定向失败／歧义测试须实际运行，未构造的特定组合明记 `NOT_RUN`。读取失败、中断、sink 异常及 cleanup 保留现有 typed 终态、暂定事件和唯一 lease 关闭规则，适用定向回归按实际结果报告。作者自检后由非作者 critic 只读核对相位上界、完整 oracle、public 可达性、compact/f5 隔离和失败资源边界；阻断关闭后在既有 E3b 授权内实施。实施后运行 JDK 21 `:api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps` 与 Android debug/release native 构建适用门，重跑已指纹 A301SO、issue #301、Mondrian、AOSP GKI 6.6 raw/gzip GOLDEN；逐项记录实际命令、输入身份、exit、JUnit 通过／失败／错误／跳过，缺失输入记 `NOT_RUN`。CPU、RSS、时延只交外部 profiler，不加库内采样。通过只关闭多 marker 旧 count 窗口的本 fixture 漏检；不能声称所有多 marker 表或恶意输入资源闭包通过。`F-RESOURCE-02`、其余 `CAP-01`、`ALGO-02`、`SEARCH-01`、E3b/E3、设备门及正式 Maven 发布继续 OPEN／NOT_RUN。

**E3b2f6 实施、自检及适用门证据（2026-12-02；本地门通过）。** `EmbeddedKallsymsParser.scan` 仅对 `streamingTokens && markers.size>1` 使用 `MULTI_MARKER_NAME_SEARCH=0x40010f`；单 marker 继续用 f5 的 `0x400108`，compact 和其它旧路径继续用 `NAME_SEARCH=0x40000`。`f6MultiMarkerSearchReachesComplete512RowImagePastLegacyWindow` 构造独立完整 Image：64-byte header、countAt=64/count=512/namesStart=72；首组 marker p=777，record bytes 为 anchors 7/6 + 253×3 + 5；末组 256 个 ULEB record 各为 2+1033 bytes，G=0x40b00；namesEnd=265809，7-byte 零填充，markerAt=265816，markers=[0,777]，approximate−countAt=0x40b0f。raw oracle 直接核对 header declared size 与 `ARMd` magic，逐项 walk 并比对全部 512 个 offset/next/type/name/address tuple，检查 marker/token/index/address/table 末端、256 个 ASCIZ token 与 index、digit-token discovery motif 及 new-absolute `_text=0x1000`、`_end=0x2000` 和 declared-size 差。legacy floor 排除 countAt、`0x40010f` floor 包含；raw public Image、Android boot、gzip 均返回 READY/COMPLETED、期望 `_end` 地址及事件顺序/AnalysisSummary；`TEXT_RELATIVE` Neighbor 的 `_end` 也匹配。修改前旧实现 public SYMBOL_ABSENT baseline 为 **NOT_RUN**（几何显示 floor 排除 countAt，不伪称实际旧代码运行）；f6 几何专属的坏地址共存与双完整表歧义构造均 **NOT_RUN**，既有通用失败/歧义回归随完整 engine suite 实际运行通过，但不替代上述 f6 专属 proof。JDK 21.0.11 focused 命令 `./gradlew -Dorg.gradle.java.home=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home :engine:test --tests io.github.nickji2019.kernelsymbolextractor.internal.symbol.SymbolProviderTest.f6MultiMarkerSearchReachesComplete512RowImagePastLegacyWindow --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0，JUnit 1/0/0/0。最终完整命令沿用 f5 本段所列八个 `KSE_TEST_*` 绝对路径环境变量及 Gradle 命令，exit 0（130 actionable tasks）；JUnit API 37/0/0/0、engine 207/12/0/0、Android host 14/0/0/0。K2 contract、隔离 Java/Android consumer、publication metadata staging、API jdeps（`java.base` only）、Android debug/release native builds 均通过。重跑输入 SHA-256 与 f5 已记值一致：A301SO `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；issue #301 boot/kallsyms `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438` / `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；Mondrian boot/snapshot `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713` / `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`；GKI 6.6 raw/gzip/System.map `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9` / `994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71` / `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`. `git diff --check` exit 0。作者自检确认真实 public caller 与 source/reader owner、六地址识别、失败/终态/event order 未改变；仍不据此关闭 `F-RESOURCE-02`、其它 `CAP-01`、`ALGO-02`、`SEARCH-01`、E3b/E3。设备与正式 Maven 发布未运行。

**E3b2f7 无数字 token 特征的公开发现窄批设计（2026-12-02；非作者独立审查阻断0，已授权实施）。** 本批细化 E3b2f 的「合理 ARM64 Linux Image 中完整 kallsyms 表不得因 `digitRun` 搜索特征漏检」目标，不替代 f 的 count-forward 全候选方案或 `F-RESOURCE-02` 资源闭包。真实 caller 仍同步调用 `KernelExtractors.scanSymbols(Arm64Image/AndroidBoot, ExactName/AllFragments/Neighbor, sink)`，Android consumer 通过同版本 engine 调用；`SymbolScanCoordinator` 的 public streaming 分支仍调用 `EmbeddedKallsymsParser.walkTokenStreaming`。当前 token 前端只在 token[48..57] 恰为 `0\0`…`9\0` 时冻结候选，并在空 token 处清空环；[Linux v6.6 生成端](https://github.com/torvalds/linux/blob/v6.6/scripts/kallsyms.c)只为符号实际使用的字符建立单字符 token，余位按压缩收益填充或保持空，不保证该数字序列；其 64-bit ARM64 `output_label` 使用 8 字节对齐。完整表可因此被误报 `SYMBOL_ABSENT`。本批只替换 public streaming 的 token 候选枚举；生产文件限 `EmbeddedKallsymsParser.kt`，测试限现有 `SymbolProviderTest.kt`，必要的文档同步限 README 与未发布说明。若需要改 coordinator、reader、公开合同或其它生产文件，先修订本设计并复审差异。旧 compact `walk/parse`、公共 API、Image 准备、marker/count/name/address 后端、选择语义、六地址模式或 Maven 身份不变；后端的 `MAX_WORK`、`MAX_SYMBOLS`、`MARKER_WINDOW`、f5/f6 名称几何窗和其余容量债继续生效。

**f7 索引锚点与资源边界。** 在 `IndexedImageBytes` 上按 Image offset 单调扫描，保持最近至多 264 个以 NUL 终止的 span（空 span 也保留）、各 span 的起止位置及可打印性；每 64 KiB 或更密检查取消。每个 8 字节对齐、尚容得下 512 字节 index 的位置先检查来源字节序的 256 个 u16：`index[0]=0`，其后因每个 ASCIZ 至少占一个 NUL 而严格递增，全部在 u16 范围。只有完整 index 签名才检查其前至多八个可能的 token255 终止 NUL／0..7 字节零填充；对每种相位从环中取恰好 256 个 span，以 `tokenStart=span255.start-index[255]` 求 8 字节对齐的非负起点，逐项核对相对 index、token0 可位于前一 marker 非打印前缀之后的边界、每个 token 的可打印 ASCII（允许空）、全部 NUL 与尾端 padding，且不复制 token payload。token255 的起点仍由 u16 index 约束，**其长度不由 index[255] 约束**；即使最后 token 很长，也从已经扫描的 span 得到起点，禁止从每个签名向后/向前按 token 长度重扫。一个完整 512 字节签名与同字节序另一个 8 字节对齐完整签名不能在 512 字节内重叠：移位处是前一个签名的正值 index，却须是后者的零首项；故完整签名数至多受 `Image.size/512` 约束，每个最多八种相位、每相位 256 项验证，固定环与页缓存驻留不随 Image 长度增长。未通过完整签名的 8 字节位置只作必要前缀检查；不按每 8 字节调用 `Work.tick` 制造新的大 Image 有效输入误拒，较重的已验证候选仍进入原后端的 work/checkpoint 规则。checked Long/u16、真实来源边界、read/interrupt 与本次调用的 lease/scratch 唯一 owner 保持；解析器不存所有候选或提前返回首表。若前端签名密集造成后端重复搜索并先触发 `MAX_WORK`，仍按现行 `LIMIT_EXCEEDED/symbol.scan_limit`，不能把本批说成完整恶意输入资源证明。

**f7 独立 oracle、终态与门。** 现有 `SymbolProviderTest` 用独立字节构造器生成两张**分别单独运行**的完整 256 行 ARM64 raw Image：64-byte header 与 `countAt=64` 不重叠，names 中每条展开为合法 type 加非空名称，包含 `_text`、`_end`；一个零 marker、256 个 ASCIZ token 与严格递增 u16 index、完整 new-absolute 地址尾部，`_text=0x1000`、`_end=0x2000`、普通地址非降且 `_end-_text=declaredSize=0x1000`。第一张 token 表不含 `0\0`…`9\0` 连续特征；第二张另含一个空 token，且未引用的 token255 长于 65,535 字节、token255 **起点**相对 tokenStart 仍可由 u16 表示，并选尾部长度使 index 前有 1..7 字节零 padding。两张均由不调用生产 parser 的 raw-byte reader 核对 Image header/source tail、每条 `(offset,next,type,name,address)`、marker、全部 token/index、空项、长末项、padding 与六模式中选用的 new-absolute 布局；旧实现的 public `SYMBOL_ABSENT` 只在实际运行后才记为基线，否则 `NOT_RUN`。公开 raw/boot/gzip `ExactName("_end")` 与 `TEXT_RELATIVE Neighbor` 须取得相同地址与顺序，事件为 ProviderBegin → SourceBegin → 暂定 SymbolMatch → READY SourceEnd → COMPLETED ProviderEnd，Completed 的 `AnalysisSummary` 计数与输出一致；不能以私有 token seam 代替公开 READY。另以同一 Image 放置两个物理不同完整有效表验 `SYMBOL_AMBIGUOUS`，坏地址候选与唯一好表共存验好表优先，仅坏地址候选验 `SOURCE_CORRUPT`；ordinary/ULEB 等价解释仍归一。定向核对无效 index/字节序/截断、空 token 被引用但展开名称无 type 或为空、长 token/source 晚读、取消、sink 与 lease/scratch cleanup，已发记录在完整 source/provider 终态前保持暂定。四组已指纹 GOLDEN（A301SO、issue #301、Mondrian、AOSP GKI 6.6 raw/gzip+System.map）按绝对路径重跑，缺输入记 `NOT_RUN`；JDK 21 跑 engine/API/Android host、K2 contract、隔离 Java/Android consumer、publication metadata、API jdeps 及适用 native 构建，记录命令、输入指纹、exit 与 JUnit 通过/失败/错误/跳过。CPU/RSS/时延只交外部 profiler。作者自检后交非作者只读 critic 核对索引锚点无漏、空/长 token 与 padding、独立 oracle、公开终态、compact 隔离和恶意候选失败边界；阻断关闭并获适用实施批准后才改生产。通过只关闭此 `digitRun`/空 token 漏检窄范围；`MAX_WORK`、其余 `CAP-01`、完整 `ALGO-02`、`F-RESOURCE-02`、`SEARCH-01`、E3b/E3、设备门与正式 Maven 发布均保持 OPEN／`NOT_RUN`。


**E3b2f7 实施与验证（2026-12-02；f7 窄批完成，后续目标保持 OPEN）。** `EmbeddedKallsymsParser.tokenCandidates` 的 public streaming 分支现在单调扫描 `IndexedImageBytes`，维护至多264个 NUL 终止 span（包含空项），每64KiB检查取消；在有完整512字节余量的8字节对齐位置，先核验本来源字节序下256个 u16 index 的首项为0且其后严格递增，再由最近256个 span 的 token255 起点减去无符号 `index[255]` 推得 tokenStart。候选逐项核对 offset、token0 前缀边界、可打印 ASCII、NUL 终止、0..7字节零填充和512字节 index；token payload 不复制，token255 不再受旧256字节上限限制。旧 compact `walk/parse` 与其 digitRun 路径、marker/count/name/address 后端、六模式、当前额度、owner、终态及公共合同均保持原样。

现有 `SymbolProviderTest` 的两张独立 raw fixture 均为256行完整表，含有效 `T_text`、`Dinit_task`、`T_end`、`Dpercpu` 和252个合法非空行；第一张 token表不含连续 `0\0`…`9\0`，第二张另含未引用空 token及65,540字节 token255，index[255] 起点仍在 u16 范围内，长末项后有5字节零 padding。独立 raw-byte oracle 不调用 production parser，逐行解析长度、token refs、type/name、offset/next 和地址，并核验全部256个 token、index、marker、alignment及地址；`_text=0x1000`、`init_task=0x1800`、`_end=0x2000`，其余地址不超过 `_end`。短行同时允许 ordinary 与一字节 ULEB 等价解码。两张 fixture 经公开 raw、boot、gzip ExactName `_end` 到 `READY/COMPLETED`，公开 `TEXT_RELATIVE Neighbor(AFTER,0x7ff)` 到 `READY/COMPLETED`；事件顺序、source/provider终态和 `AnalysisSummary` 的 READY source、provider终态及 emittedRecordCount 均与 sink 记录一致。重复无数字特征的公开负向/故障矩阵验证：两张物理有效表得 `SYMBOL_AMBIGUOUS` 且不交付匹配；坏地址单表得 `SOURCE_CORRUPT`，坏地址与好表共存时好表优先并 `READY`；重复 index 得 `SYMBOL_ABSENT`；截断地址尾得 `SOURCE_CORRUPT`；空 token 被引用且展开名称为空不 `READY`；little-endian 数据仅改大端 header flag 得 `SYMBOL_ABSENT`。公开取消在固定 offset0、至少64KiB 的扫描页 read handshake 后触发，返回 `Cancelled` 且关闭 source lease；gzip no-digit 表上的 sink 故障返回 `scan.sink_failed`，source lease恰关一次且临时 scratch 数量回到基线。有效 big-endian kallsyms 表本批未构造；测试只核对字节序不匹配的拒绝。

JDK 21 最终完整门命令为 `KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img KSE_TEST_510_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301/boot.img KSE_TEST_510_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301-kallsyms.txt KSE_TEST_MONDRIAN_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-boot_b.img KSE_TEST_MONDRIAN_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-proc-kallsyms.txt KSE_TEST_AOSP_GKI66_DIR=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/aosp-gki66-12996908 ./gradlew -Dorg.gradle.java.home=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`，exit 0。JUnit XML 为 API 37/0/0/0、engine 211/0/0/12、Android host 14/0/0/0（各为 tests/failures/errors/skipped）；四组 absolute-path GOLDEN 均实际运行：A301SO boot SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；issue #301 boot/kallsyms `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438`／`f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；Mondrian boot/snapshot `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713`／`624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`；AOSP GKI 6.6 raw/gzip/System.map `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`／`994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`／`4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`。K2 contract、隔离 Java/Android consumers、publication metadata、API jdeps（`java.base` only）及 Android debug/release native builds 通过；focused f7 JUnit 4/0/0/0。`git diff --check` exit 0。设备、正式 Maven 发布、valid big-endian 表、f7 独立长末项 late-read failure、同批 sink+close 双故障、以及性能 profiler 未运行；`MAX_WORK`、其余 `CAP-01`、完整 `ALGO-02`、`F-RESOURCE-02`、`SEARCH-01`、E3b/E3 继续 OPEN／NOT_RUN，本批不作容量闭包或全 kernel 支持声明。

**E3b2f8 完整容量／发现设计复核（2026-12-02；作者设计，生产实施 BLOCKED，待独立 design-critic）。** 本段细化上述 E3b2f 已定的全 Image 发现、无任意额度和公开终态目标；f0/f1/f3/f4 是 test-only 证据，f2/f5/f6/f7 已完成各自窄门。本段不撤销这些结果，也不把 f0–f4 原型升格为生产算法。真实 caller 为阻塞的 `KernelExtractors.scanSymbols(AndroidBoot/Arm64Image, selection, sink)`；调用内的 source lease、解码 scratch、`IndexedImageBytes` 页缓存和临时候选只由本次调用持有，返回前按使用者停止、reader/scratch 关闭的顺序收束。`SymbolMatch` 在唯一完整有效表经全 Image 检查并发出 `READY SourceEnd`／`COMPLETED ProviderEnd` 前仍为暂定；不能因查询命中或找到首表提前认定成功。公共 Java 合同、六地址模式、旧 compact `walk/parse`、Maven 身份和其它 provider 不在拟议生产范围。

**已定格式与可直接实现的几何边界。** 对所支持的 ARM64 8-byte 对齐生成布局，在来源实际长度内逐个枚举 count 位置并读无符号 u32；只用 checked `Long` 推导 names 最少空间、`ceil(count/256)` 个 u32 marker、256 个 ASCIZ token、512-byte u16 index 和每种地址布局各自所需的尾部或前置空间，不把 `Int` 或 boot 的 u32 `kernel_size` 窄化为 Java 数组大小。每条编码名含 1 或 2 字节长度前缀及 `1..0x3fff` 个引用；完整组 marker delta 必在 `0x200..0x400100` 且精确等于第 256 条后 cursor 的相对位置；末组以真实记录末端和 0..7 字节零填充定位，不用 `MARKER_WINDOW` 或 `NAME_SEARCH` 回溯。逐候选 ordinary 和 ULEB 分别按原始字节确定 next offset，不把两种模式仅按 offset 合并；每个完整候选的 count/names/marker/token/index/六地址区间及逐值名称、type、地址、percpu、`_text`／`_end` 是身份和等价比较依据。ordinary/ULEB 若物理区间、mode 与逐值语义相同，归一为一张表；不同物理区间的两张完整有效表为 `SYMBOL_AMBIGUOUS`。完整 names/token/index 但所有地址模式坏的候选只在无有效表时给 `SOURCE_CORRUPT/symbol.address_table_corrupt`；唯一好表优先于坏地址候选；两张好表优先于坏地址候选并给歧义。只在全 Image 枚举完成后发布所选表的匹配事件。checked 算术、实际源界、取消与真实读／分配故障分别保留现有 typed 终态；不得用新的候选数、时间、读字节或 work quota 代替旧额度。

**拟议内部结构及其未证前提。** 候选的 name record 图以 `(decode mode, physical offset) → (next offset 或 invalid)` 作精确键，边仅向更大 offset；count 入口另存 `(countAt, unsigned count, mode, namesStart)`，不能把共享 cursor 当成共享表身份。`(mode, offset)` 只可复用下一条记录的**几何边**；marker 检查还依赖该 count 的 namesStart 与行序 `index mod 256`，token 引用的 type/name 语义依赖同一候选的 token 表，地址解释依赖该候选的 mode 与表位置。这些状态不能按 offset 单键缓存或跨 ordinary/ULEB、256 行相位、不同 count 身份混用。可按物理区间缓存 marker/token/index 的已验证事实，token payload 仍是 image-backed span；地址模式逐个读取并保留各自语义。唯一暂存有效候选只需 count、区间、mode、锚点及供最终重读的精确描述符；最终名称仅对 caller 实际匹配或 Neighbor 并列项物化。超过 100 万条时不得再用 `ByteArray(count)`、两个 `IntArray(count)` 或 `List<Long>` marker 保存整表，也不能为每个候选保存完整名称序列；同一 lease 的相同范围字节稳定合同允许重读。图缓存或区间索引若按所有可达 cursor 增长，必须在真实分配失败时给 `RESOURCE/resource.allocation_failed`，并证明正常输入不会因任意额度失败；允许按来源实际字节占用的空间增长，不承诺常数内存。`MAX_WORK` 的生产删除须与这个共享访问机制一起审查，不能仅删 `Work.tick` 的上限。理想关系是每种模式每个实际建立的 record edge 只解码一次，count-step 查询不沿已共享尾部逐候选重走，marker/token/index 同一物理区间只验证一次，最终输出随实际匹配量增长；这仍是待证明的设计假设，**不是已验证的全调用 O(N+U+C+O) 上界**。f0 单链、f1 双有效表共享尾、f3/f4 分支合流只证明各自 fixture；尚未证明任意 count 入口图的精确 endpoint 查询、不同终点路径上下文、重叠 marker/token/name/address 的语义复用和全 Image 候选驻留可以同时成立。简单逐候选前向走到 marker 在有限 Image 上最终会停，但可在密集非零伪 count 中反复扫描共享记录：令 N 为 Image 字节数、C 为通过廉价几何筛的 count 入口、R 为其逐候选 record visits，朴素路径的名称阶段为 O(R)，R 最坏可随 C×N 增长；后续 token/marker/六地址模式又可能按候选重复。这个有限循环界不等于可接受的响应或驻留界，且不能以任意超时/工作额度掩盖。特别是 f0 只证单链、f1 只证 C=2 共享尾，f3/f4 的限定 DAG 也没有证明一般图的 endpoint 与语义层；u32 count 最多 4,294,967,295，而仅 marker 项数的 u32 count 推导上界已可达 16,777,216 项，不能再用当前 3,907 项列表结论外推驻留。若找不到可核验的全图共享算法及实际资源失败终态，本生产设计保持 **`F-RESOURCE-02` 阻断**，不得批准删除 `MAX_WORK` 或宣布 `CAP-01`／`ALGO-02`／`SEARCH-01` 关闭。

**独立 oracle 与公开门。** 首先以独立字节构造器和不调用生产 parser 的 raw-byte reader 构造至少 1,000,001 条完整合法 ARM64 表：每条展开为 type 加非空名，首末含 `_text`／`_end`，count、每 256 条 marker、256 个 ASCIZ token／严格递增 u16 index、new-absolute 地址尾及 `_end−_text=declaredSize=Image 实长` 逐项核对；一引用、两字节展开的行可使完整组 delta 恰为 `0x200`。1,000,001 条需 3,907 个 marker，1,000,193 条需 3,908 个 marker，分别跨 `checkedSymbolCount` 和 `readMarkers` 现存边界；后者当前可能漏成 `SYMBOL_ABSENT`。公开 raw、boot、gzip 的 ExactName/Neighbor／`TEXT_RELATIVE` 必须得到独立预期值、事件顺序和 `READY/COMPLETED`，并在选择无匹配项时仍验证整表及歧义。另造使实际旧 `Work.tick` 超过 67,108,864 且其余格式合法的完整表，独立 reference walk 证明每条名称／地址及来源长度，公开 READY 才能关闭 `MAX_WORK`；不能仅用现有单字节 `A` 的 quota fixture、私有计数或更改额度常量代替。>4 MiB marker 回溯须有足够多的完整 marker／names／地址，先核对 u32 可表示与实际资源可运行性；若只有稀疏位置或几何私有测试，记 `NOT_GOLDEN` 而不记公开成功。用 f1/f4 完整双表族和更密集伪 count/共享尾族核对候选物理身份、ordinary/ULEB 归一、仅坏地址／好坏共存／双好表优先级、取消／晚读／分配／sink／cleanup 终态；每个 fixture 的独立 oracle 必须给精确 count 入口、全部 record offset、marker 相位、token/index、六模式中适用地址及预期终态，不能由受测图求 expected。四组已指纹 GOLDEN（A301SO、issue #301、Mondrian、AOSP GKI 6.6 raw/gzip 对 System.map）按绝对路径重跑；按改动面执行 JDK 21 engine/API/Android host、K2 contract、隔离 Java/Android consumer、publication metadata、API jdeps 与适用 native 构建，记命令、输入指纹、exit、JUnit pass/failure/error/skip。性能分析只交外部 profiler；测试中的边／endpoint／oracle 数量仅用于验证正确性和重复访问假设，不设库内 CPU/RSS/时延采样或吞吐门。

**阶段门与作者自检结论。** 先以独立设计或受控 test-only 实验关闭一般图 endpoint、共享物理尾部语义与驻留/取消的三个具名未知，再由非作者只读 critic 核对全候选无漏、复杂度与真实故障闭包；阻断未关闭前不切 production `EmbeddedKallsymsParser`／`SymbolScanCoordinator`／`IndexedImageBytes`，也不把局部 `MAX_SYMBOLS` 删除说成完整容量通过。必要生产文件预计仅上述三处及 `SymbolProviderTest`；如实际需要改 `SymbolImageAccess`、公开 API 或 owner，先更新本段并复审差异。作者沿 caller 检查入口、暂定输出、坏候选优先级、取消、source lease/scratch 的唯一 owner 与终态后，确认现有 f0–f4 证据无法证明所需一般共享算法，故本次交付为**具名阻断设计**，不是可实施生产方案；设备门、正式 Maven 发布、E3b/E3 和 `F-RESOURCE-02`／其余 `CAP-01`／`ALGO-02`／`SEARCH-01` 继续 `OPEN`／`NOT_RUN`。

**E3b2f9 一般 count-step endpoint 查询的纯设计推导（2026-12-02；作者自检完成，非作者定点审查阻断0；无测试／生产实施）。** 本段只关闭 f8 的第一个**算法未知的设计推导**：给定有限 Image 中已经通过廉价几何筛的 count 入口，如何在 ordinary 与 ULEB 各自确定性的 record-edge 图上，精确回答“从 namesStart 走 unsigned count 条后到何处”。它不改变生产 `EmbeddedKallsymsParser`、公共 caller、终态或 f8 其余阻断，不声称已经验证完整 kallsyms 候选。f0 单链、f1 双候选、f3/f4 小型分支合流实验只是与此推导相容的实例，不是证明依据。

**算法及不变量。** 对每种解码模式分别建立图：节点为实际可达的物理 `Long` offset，边 `x→next(x)` 只在该模式的 record 长度前缀完整、长度在格式范围内、payload 在真实 Image 内且 `next(x)>x` 时存在；每条已验证有效边的**目标 offset 必须建成节点**，包括恰到 Image 尾部或目标处无法再解出一条有效 record 的位置；这些目标节点无有效后继时才是根。“有效边到达 terminal 节点”是一次成功的 count-step，“从该 terminal 节点再走一步”才无效，不能把二者合成一条 invalid 边。所有候选的 `namesStart` 均作为入口，但 count 起点、count 值及后续表身份始终分别保存。逐入口沿边发现节点，遇到已建立节点即停止；每个 `(mode,offset)` 只解析一次几何边。所有有效边严格递增，故无环且每节点出度至多 1；把边反向后得到以无后继节点为根的森林，分支合流成为共享祖先。将每个请求 `(entry, k=unsigned count)` 挂在 entry 节点；建完图后从各根以**迭代** DFS 走反向邻接，路径数组按根到当前节点保存物理 offset。当前节点深度为 d 时，`k<=d` 的精确答案是路径位置 `d−k`；`k>d` 表示在走够 k 条记录前遇到无后继，候选几何无效。`k=0` 返回 entry 本身，虽然生产 count 仍须非零。DFS 回退时删除本分支的路径尾部，不把另一分支的路径用于本入口。答案只给 record 末端 offset；候选还须分别验证 `endpoint<=markerAt`、末尾零填充、从 namesStart 计的每 256 行 marker 相位、token/type/name 语义和六地址模式，不能因两个入口 endpoint 相同就合并表身份。

**正确性与最坏界。** 严格增加的边保证每条路径有限并排除环；每个节点唯一后继保证反向森林中的根到该节点路径恰是其原图后继链的逆序。因此 DFS 深度 d 的第 `d−k` 项恰为从该入口执行 k 次 `next` 的节点，且到达根的第 d 次后继仍为合法 endpoint、仅第 d+1 次无效；证明对任意分支数、合流层数和不同 count 均成立，不依赖 f1/f4 的固定 byte motif。令 U 为两种模式合计实际发现的唯一 offset 节点数，C 为通过廉价筛的 count 入口数，Q 为离线挂接的 count-step 查询数。以有序 offset→node-id 映射给出确定的 O((U+C+Q) log(U+1)) 建图／挂接最坏时间，边解析各 O(1) 次、反向邻接与迭代 DFS 为 O(U+Q)；若每入口只问最终 endpoint，Q=C。节点、反向邻接、查询桶及 DFS 路径需 O(U+Q) 空间，`Long` offset/深度与分段存储避免把 u32 count 或 >2 GiB Image 窄成单个 Java 数组。实际读取的记录前缀/长度由格式至多两字节，图阶段只解析**几何**，不展开 token 名称；有序映射的逐节点查找提供上述最坏界，不把哈希平均界写成最坏界。图按当前 source lease 生命周期持有，取消在扫描、建邻接和 DFS 的有界检查点生效，读取或真实分配失败按 f8 的 typed 终态收束；没有时间、候选、工作量或读字节 quota。O(U+Q) 仍可随 Image／候选增长，不能声称常数驻留或恶意输入已达到可接受资源闭包。

**独立验证计划及继续阻断。** 证明优先；若需受控 test-only 验证，在测试中从与被测索引无关的显式边表逐入口朴素走 k 次作 oracle，参数化单链、星形合流、不同层的多次分支合流、多个根、同 offset 在 ordinary/ULEB 下不同后继、`k=0`／恰好深度／深度+1／u32 最大值，并以独立 byte-backed oracle 特别覆盖最后一条合法 record 恰到 `markerAt`（marker 首项不必是合法 record）和恰到 Image 尾部两种 terminal vertex，均要求 `k=depth` 返回该 offset、`k=depth+1` 无效；并覆盖 `Long` offset 越过 2 GiB。对小规模所有严格递增的可选后继图穷举，逐入口逐 k 比对 endpoint；较大参数族扩展 U、C 和共享尾部长度，断言每 `(mode,offset)` 仅解码一次、DFS 每边一次、每 query 只取对应路径位置，注入读失败／分配失败／中断验证 owner 清理，不采集库内 CPU/RSS/时延。byte-backed fixture 仍用独立 raw walk 验 ordinary/ULEB 长度和 offset，抽象边表不能代替完整 Linux kallsyms 表的公开 `READY`／歧义门。若要连每 256 行 marker checkpoint 都用此离线方法，Q 将是**所有候选所需 checkpoint 查询总数**，可远大于 C；本段未证明该 Q 的资源界，也未解决 token/marker/name/address 在多个候选间的语义共享或完整表有效性。故 f8 的 `F-RESOURCE-02`、`MAX_WORK`／`MAX_SYMBOLS`、`CAP-01`／`ALGO-02`／`SEARCH-01` 与 E3b/E3 均继续 OPEN；f9 只提供可供独立 critic 核对的普遍 endpoint 算法及其局部界，审查通过也不授权生产切换。

**E3b2f10 后继完整发现／容量设计修订（2026-12-02；作者自检完成，待非作者 design-critic；生产未获批准）。** 用户最新裁定停止 E3b 性能优化，以合理 Linux kernel 输入能够正确公开提取为硬目标。本段取代 f8 把共享 record-edge 图、跨候选语义复用和 `O(N+U+C+O)` 当作生产实施前置的决定；f8 的格式、身份、歧义、资源与公开 oracle 判据仍有效，f9 的 endpoint 推导及 f0/f1/f3/f4 实验仅是可选实现研究的历史证据，不是本批必须实施或通过的门。旧 `MAX_WORK` 等任意额度不能因取消性能门而保留或换成候选数、读字节、耗时额度。`F-RESOURCE-02` 的现行关闭条件改为下述完整正确性、有限来源界、取消、实际资源失败与公开验收；`CAP-01`／`ALGO-02`／`SEARCH-01` 和 E3b/E3 在生产实现及适用门完成前仍 OPEN。本设计修订不继承 f8/f9 的生产授权，也不把新 test-only 百万行 fixture 当成生产通过。

**数据流与有限界。** 真实 caller 仍同步调用 `KernelExtractors.scanSymbols(Arm64Image/AndroidBoot, selection, sink)`；单次调用独占 source lease、必要的解压 scratch、随机读窗口和当前候选。按所支持 ARM64 v6.6 的 8-byte count 对齐，在实际可读 Image 全范围枚举每个 count 位置；从 u32 count、ordinary／ULEB 长度前缀、每256行一个 u32 marker、256个 ASCIZ token、256个 u16 index、六种地址布局及 Image 实长，用 checked Long 算术计算并验证候选。先按各地址布局独立验证必要空间，不以某一种布局排除其它模式；逐候选沿名称记录前向走恰好 count 条，允许不同候选重读同一来源字节。每条记录的下一位置严格增加且不得越过实际来源边界；marker 相位按该候选的 namesStart 与行序逐组核验，末组依实际记录末端和0..7字节零填充定位；token/index 按同一物理区间和严格递增 offset 验证，名称展开与 type/非空名语义、地址及 `_text`／`_end` 互证按候选自身完成，不跨 count 或 ordinary／ULEB 混用上下文。普通与 ULEB 若同一物理表逐值等价则归一；不同物理区间的两张完整有效表即歧义。唯一完整表只能在 Image 枚举结束后用于 selection 与发出匹配；坏地址候选与好表共存时好表胜出，仅坏地址候选为 `SOURCE_CORRUPT/symbol.address_table_corrupt`，无完整结构为 `SYMBOL_ABSENT`。若 N 为有限 Image 字节、C 为通过廉价几何筛的 count 入口数，则 C≤ceil(N/8)，每入口两个长度模式、每模式最多六种地址验证；每个候选编码名称记录至多占 N 字节，而每个 token 展开又至多读取 N 字节，故包含重复展开、逐值比较和所选表重读的保守工作／读取上界为 `O(N + C×N² + O)`，O 为实际输出。此界可能很慢，但对有限来源必然有限，不是额外接受条件；实现不得通过整表缓存或新增 quota 掩盖它。压缩输入先按既有 gzip／legacy LZ4 格式完整验证并写本次私有 scratch；仅当实际解码完成才有有限 N，不能用压缩大小冒充解码界，也不承诺压缩炸弹自动限时。

**驻留、终态与 owner。** 当前候选以 offset/count/mode、256项 image-backed token span、当前名称／地址和少量锚点表示；marker 通过流式逐项比较，必要时重读名称以验证每256行 checkpoint；不建立按 count 比例的 `ByteArray`／`IntArray`、`List<Long>` 或完整名称列表。唯一已验证候选只保存精确物理描述符与锚点；同一物理表的 ordinary／ULEB 语义比较和最终 selection 按同一 lease 重读，`Neighbor` 同址并列项只随真实待输出集合增长。单个必须物化的 Java 名称或输出对象超可表示范围为 `LIMIT_EXCEEDED`；合法可表示工作集实际分配失败为无 summary 的 `Failed(RESOURCE, resource.allocation_failed)`，scratch 创建／写／读失败沿现有 `Failed(RESOURCE, resource.scratch_failed)`，进程级 OOM 不承诺恢复。来源 open/read/deny、格式坏、sink 失败仍沿既有 typed 终态；各外层候选、名称、marker、token、地址、输出和解压循环设置有界间隔的线程中断检查，返回 `Cancelled`。返回前先停使用者，关闭页 reader，再关闭并删除 scratch，最后关闭 source lease；cleanup 失败优先为无 report 的 `Failed(CLEANUP)`。任何此前 `SymbolMatch` 均为暂定，只有 `Completed` 且 `SourceEnd READY`／`ProviderEnd COMPLETED` 才可用；无首表早退或部分成功。旧 compact `extract`／`walk`、公共 Java 合同、六地址语义、Maven 身份和其它 provider 不在本批生产范围；预计仅改 `EmbeddedKallsymsParser`、必要的 `SymbolScanCoordinator`／`IndexedImageBytes` 与相应测试，若需扩大 owner 或 `SymbolImageAccess`，先审设计差异。

**独立验收与阶段门。** 独立 byte-backed/raw-byte oracle 逐条核验至少 1,000,001 与 1,000,193 条完整合法表的 count、名称 type/非空展开、全部 marker／token／index、地址和 `_end−_text=Image` 实长；公开 raw、boot v3/v4、gzip 入口的 ExactName、AllFragments、Neighbor／`TEXT_RELATIVE` 均须 `READY/COMPLETED` 且匹配值、顺序、来源步骤和 summary 正确，无命中仍须验证整图。分别以结构有效输入跨现存 `MAX_WORK`、`MAX_NAME`、marker 搜索窗和 count 回溯界，不能从百万行两例推断其余各门；>4 MiB marker 表若资源不足以跑完整公开输入，记 `NOT_GOLDEN`，不伪称通过。独立多表 oracle 覆盖 ordinary／ULEB 等价归一、不同物理双好表歧义、仅坏地址、好坏共存、无完整表与 late invalid；故障矩阵覆盖晚期 source read、真实或可控分配失败、sink、中断、scratch create/write/read/delete、source close 及双故障，核对终态、暂定记录作废、lease 恰关一次和 scratch 无残留。重跑已登记指纹的 A301SO、issue #301、Mondrian、AOSP GKI 6.6 raw/gzip 与独立 System.map，对缺少的原厂 LZ4、有效大端或设备输入如实记 `NOT_RUN`；按改动面执行 JDK 21 engine/API/Android host、K2、隔离 Java/Android consumer、publication metadata、API jdeps 与适用 native 构建，记录实际命令、指纹、exit 及 JUnit 通过／失败／错误／跳过。不设 CPU、RSS、时延或旧 Rust 速度门，外部 profiler 只供诊断。作者自检已沿真实 caller 核对唯一表确认时点、坏候选优先级、owner、取消、cleanup、终态及输出规模：即使本设计的百万行公开例通过，未覆盖的格式／失败门仍不能称 E3b 完成；本段须先经非作者只读 critic 关闭阻断、再获用户批准，方可改生产。设备、正式 Maven 发布与 E4/E5/F 总门仍 `NOT_RUN`／OPEN。

**E3b2f10 test-only 百万行 oracle 实施诊断（2026-12-03；生产未获批准，E3b OPEN）。** `SymbolProviderTest.largeLegalKallsymsTablesHaveRawOracleAndExposeCurrentLimitBoundary` 构造并以独立 raw-byte oracle 验证 1,000,001 条／3,907 marker 与 1,000,193 条／3,908 marker 的完整合法表。公开 raw scan 现状分别为 `LIMIT_EXCEEDED/symbol.scan_limit` 和 `SYMBOL_ABSENT/symbol.no_table`；后者证明 marker+1 表被漏检，不是 E3b 成功。测试核对事件与 source/provider terminal/reason、lease 单次 open/close，并在大表首读处取消，得到 `Cancelled`、单次 close 且无终结事件。JDK `21.0.11` 定向 `:engine:test` 为 1/0/0/0；定点独立代码复核阻断 0，f10 design-critic 正式确认阻断 0。该 test-only 证据不授权或证明生产实现，f10 生产仍 `BLOCKED`；E3b/E3 及其余适用门保持 `OPEN`／`NOT_RUN`。

**E3b2f10 生产实施与本地适用门（2026-12-03；用户明确批准；非作者最终代码复核阻断0；E3b/E3 仍 OPEN）。** 生产改动限于 `EmbeddedKallsymsParser`、`IndexedImageBytes`、`SymbolScanCoordinator`：公开 Image streaming 路径按有限 Image 与格式/Long 边界枚举及完整验证，不再施加 `MAX_SYMBOLS`、`MAX_WORK`、`MAX_NAME`、marker 搜索窗或 count 回溯额度；唯一候选只保留描述符并从同一 lease 重读；普通／ULEB 同物理表逐值比较；歧义延迟到完整 Image 枚举后结算；compact legacy `extract`／`walk` 路径保留旧额度和终态。可表示分配的窄 OOME 边界映射为 `Failed(RESOURCE,resource.allocation_failed)`，Neighbor tie 列表创建／增长／排序和 `SymbolMatch` 物化在真实 owner 注入失败；gzip scratch 与 source lease 清理断言通过。新 raw oracle 逐行核对合法 table 字节：1,000,001 与 1,000,193 行公开 raw `ExactName` 均 `READY/COMPLETED`。两种规模均实际运行完整12格矩阵：raw、boot v3、boot v4、gzip × `ExactName`、`AllFragments`、`Neighbor(TEXT_RELATIVE)`，共24次公开 scan；逐格核对 match 名称／地址、事件顺序、source kind、format、source size、完整 conversion steps、source/provider 终态及 summary。两规模的 AllFragments／Neighbor 值均由独立 raw oracle 核对；JDK21 该矩阵测试用时29.966秒。另以8,196行、展开名均不超过4,096字节的表独立计算旧 work 67,133,466（阈值67,108,864），公开 `ExactName` 成功；5,000字节 referenced token 成功；count 回溯 fixture 的最后一个 name marker offset 为4,196,352，并由 raw oracle 验证 marker delta 与地址／token 几何，公开扫描 `READY`，该证据只关闭旧 `NAME_SEARCH` 回溯缺口，不表示 marker 数组自身大于4MiB。短前缀 ordinary／ULEB 等价、不同物理双好表歧义、仅坏地址、好坏共存、late invalid 后继续全图、双好表后的 late read failure／cancel 均有公开 oracle。大表无命中用例的 raw Image 为15,019,624字节，观测到 read end 到达 Image 末端；另在两个有效物理表上查询不存在名称，仍得到 `SYMBOL_AMBIGUOUS` 且无 SymbolMatch，证明扫描没有因 selection 无命中而略过后续完整候选。

**物理 marker 数组 >4MiB 状态。** 至少1,048,577个marker才令 `markerCount*4` 严格大于4MiB；最小符号数为268,435,457。每行至少展开2字节且每256条marker delta至少512字节，因此名称区域至少536,870,914字节；即使采用4字节 relative 地址表，地址至少1,073,741,828字节，连同4,194,308字节 marker 表，Image 总大小下界约1,614,807,050字节（约1.50GiB），公开扫描至少走约2.68亿行。该规模不属于合理 Linux kernel Image 验收输入，本轮未构造或运行，按计划记 `NOT_GOLDEN`；不得以4,196,352字节的 name marker offset 冒充物理 marker 数组大小。原厂 LZ4、有效大端 Image、设备与真实 consumer 产品集成仍 `NOT_RUN`。

清理与双故障 oracle 明确断言：scratch create／append／read／delete 各阶段 source lease 恰关一次且 scratch 回到基线；早期 create/write/read 失败无 SymbolMatch，delete 失败可已有暂定 `init_task` SymbolMatch，但结果为无 summary 的 `Failed(CLEANUP)` 且无 `SourceEnd`／`ProviderEnd`。source read+close 双故障为 `Failed(CLEANUP)`、无终结事件；source close 独立失败同样抑制终结事件。既有 read+scratch-delete、sink+delete、interrupt+delete 优先级测试继续通过。

最终有真实输入的完整门在 JDK `21.0.11`／Gradle `9.7.0` 执行，命令为 `./gradlew :api:test :engine:test :android:testDebugUnitTest :android:assembleDebug :android:assembleRelease verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps verifyObjectSourceBoundaries verifyNoCliSurface --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`，并设置 `KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`、`KSE_TEST_510_BOOT_IMAGE=build/test-input/issue-301/boot.img`、`KSE_TEST_510_KALLSYMS=build/test-input/issue-301-kallsyms.txt`、`KSE_TEST_MONDRIAN_BOOT_IMAGE=build/test-input/mondrian-boot_b.img`、`KSE_TEST_MONDRIAN_KALLSYMS=build/test-input/mondrian-proc-kallsyms.txt`、`KSE_TEST_AOSP_GKI66_DIR=build/test-input/aosp-gki66-12996908`（全部路径在执行时为绝对路径）。最终测试快照 exit 0，141 actionable tasks；JUnit API 53/0/0/0、engine 228/0/0/12、Android host 23/0/0/0（依次 tests/failures/errors/skipped）。四组已登记 GOLDEN 均实际运行并通过：A301SO boot SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；issue #301 boot／kallsyms `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438`／`f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；Mondrian boot／snapshot `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713`／`624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`；AOSP GKI raw／gzip／System.map `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`／`994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`／`4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`。K2 contract、publication metadata、隔离 Java／Android consumers、API jdeps（仅`java.base`）、object source boundaries、no-CLI 与 arm64 debug/release native/AAR 门通过。物理 marker 数组大于4MiB `NOT_GOLDEN`；Android instrumentation、真实设备与原厂 LZ4 `NOT_RUN`；`CAP-01`、`ALGO-02`、`SEARCH-01`、`F-RESOURCE-02`、E3b/E3 不因本地结果而关闭。`git diff --check` 通过。

**E3b／E3 本地适用门最新结案（2026-12-03；状态与证据回填）。** 以本节 f10 已批准的正确性、有限来源界、取消、实际资源失败和公开验收判据核对 `KernelExtractors.scanSymbols(Arm64Image/AndroidBoot, selection, sink)`：只有外层 `Completed`、`SourceEnd READY` 与 `ProviderEnd COMPLETED` 同时成立，先前推送的 `SymbolMatch` 才可用；无命中仍检查全 Image，双好表仍报歧义，失败或清理故障不交付可用部分结果。f10 的 24 格公开容量矩阵与独立 raw oracle、跨旧 `MAX_WORK`／名称／回溯界、四组已指纹 GOLDEN、故障／取消／清理断言、有限 Image 的保守 `O(N+C×N²+O)` 界、JDK 21 最终适用门 exit 0 及非作者代码复核阻断 0，已满足 `CAP-01`、`ALGO-02`、`SEARCH-01`、`F-RESOURCE-02` 在本地适用范围的现行关闭条件；四项均记 `CLOSED`。E3a 与 E3c 的本地门此前已通过，故 E3b 与 E3 的**本地适用门**亦记 `CLOSED`。这是对上方实施时仍写 `OPEN` 的时间点状态回填，不修改 f10 判据，不恢复 f8/f9 的共享图或性能前置。物理 marker 数组 >4 MiB 需至少 268,435,457 条／约 1.50 GiB Image，维持 `NOT_GOLDEN`；合成大端 Image 已有公开 `READY` 用例，但真实大端 Image `NOT_RUN`；Pixel_5 legacy LZ4 是测试侧再编码，原厂 LZ4 `NOT_RUN`；Android instrumentation、真实设备与真实 consumer 产品集成均 `NOT_RUN`。本地结案不能推出 E4 总门、E5 不同规模与 Android 峰值、F、正式 Maven 发布或 GhostLock 产品门通过；这些各按自身依赖和判据继续推进。

**E3b 外部单次扫描性能基线（2026-12-02；诊断观测，不作门禁）。** Dirty local `0.1.0-SNAPSHOT` Maven staging，经隔离 Java consumer `testRuntimeClasspath` 直接运行 test-source `SymbolScanPerfRunner`；macOS 27.3 arm64（Mac17,6，18 CPU，128 GiB）、Oracle JDK 21.0.11、Gradle 9.7.0。每个独立 Java 进程先做 2 次 warmup，再对同一公开 `KernelExtractors.scanSymbols` 做 5 次单次计时；fixture 初始化、文件 size/SHA-256、expected `_text` reference 与 delta 解析均在计时外。每次要求 `Completed`、`SourceEnd READY`、provider `COMPLETED` 及选中值符合 oracle；fixture 文件页缓存为热态。下表为每个进程 5 次 scan 的 median（范围）及 `/usr/bin/time -l` 直接跟踪该 Java PID 的 maximum resident set；外层 wall 含 JVM 启动、初始化与全部 7 次扫描。GOLDEN 输入绝对路径及 SHA-256 指纹已登记于本节各 fixture 记录；下列值仅代表这些输入和 selection。

| 输入 / selection | 大小 | scan median（每进程；ms） | max RSS（每进程） |
|---|---:|---:|---:|
| A301SO boot；Neighbor before `init_task`，相对 `_text` delta `0x2c43400` | 47,517,696 B | 678.44 (675.93–685.50)；662.96 (658.13–669.19) | 1,380,237,312 B；1,387,364,352 B |
| issue #301 5.10 boot；exact `init_task`，delta `0x278bf80` | 67,108,864 B | 747.50 (742.81–763.93)；761.59 (758.60–786.31) | 1,376,649,216 B；1,382,776,832 B |
| Mondrian boot；exact `init_task`，delta `0x26aa1c0` | 201,326,592 B | 670.32 (663.56–676.30)；695.83 (695.16–703.43) | 1,380,712,448 B；1,374,797,824 B |
| AOSP GKI 6.6 raw；exact `_text=0xffffffc080000000` | 36,317,696 B | 548.19 (536.79–558.73) | 1,377,730,560 B |
| AOSP GKI 6.6 gzip；exact `_text=0xffffffc080000000` | 14,538,534 B | 645.58 (628.97–757.38)；649.71 (641.75–655.04) | 1,377,550,336 B；1,381,285,888 B |

A301SO 另以 `-Xmx512m` 跑 2 warmups+5 scans，7/7 均 READY，median 678.78 ms (678.01–692.50)，max RSS 422,625,280 B；此仅为 JVM 低堆诊断，不是库／Android 内存限额。JFR 单独 profile artifact：`build/diagnostics/kse-a301-symbol-scan.jfr`，SHA-256 `520f71d0d53d6a5de918fb4f5fee3065531b5a5c9b9c9e2521923543f0199814`；1751 个 ObjectAllocationSample 的最高样本权重归属 `IndexedImageBytes.get:15`（约84.7%）、`EmbeddedKallsymsParser.tokenCandidates:243`（约4.2%）、`visitNames:371`（约2.2%）。这些是采样权重而非精确分配字节；GC 23 次，最大一次 GC 前 heap 约1228.8 MiB、后约6.7 MiB，故高 RSS 不代表相同规模的 live objects。JFR 没有作为基线计时。可复现命令模板（每个 fixture 替换已登记的 `<kind> <fixture> <sha256> <format> <selection> <name> <expected-hex>` 参数；`CP` 由 Gradle 打印）：`CP="$(./gradlew -p samples/java-consumer -Dorg.gradle.java.home=$JDK21 -PstagedRepository=$PWD/build/staging-deploy -PkseVersion=0.1.0-SNAPSHOT printTestRuntimeClasspath --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --console=plain -q)"; /usr/bin/time -l $JDK21/bin/java [-Xmx512m] [-XX:StartFlightRecording=filename=build/diagnostics/kse-a301-symbol-scan.jfr,settings=profile,dumponexit=true] -cp "$CP" io.github.nickji2019.kernelsymbolextractor.sample.SymbolScanPerfRunner <kind> <fixture> <sha256> <format> <selection> <name> <expected-hex> 2 5`。定向编译、`verifyPublicationMetadata`、`verifyIsolatedJavaConsumer` 均通过；runner 留在 consumer test source，9 个 staged archives 不含 runner class。此四组有限观测不外推为普遍性能结论；不改变 `F-RESOURCE-02`、`CAP-01`、`ALGO-02`、`SEARCH-01` 或 E3b/E3 的 OPEN 阻断。

**E4a 独立子批与顺序差异（2026-12-02；L 级作者设计，独立审查阻断0，用户已批准实施）。** 上层 E4 目标是消除 StaticData、初始化对象、综合入口、纯 merge 和公开请求／报告模型的任意固定数量门；本子批仅细化其中已经物化为 Java 对象的公共 request／report 合同与纯 merge。原顺序要求 E3b→E4；用户已批准 E4a 在 E3b 的 `F-RESOURCE-02`／`CAP-01`／`ALGO-02`／`SEARCH-01` 未关闭时，按本子批自己的批准与适用门实施。其依赖输入是由 caller 提交的 immutable `AnalysisRequest`、`ProviderFactReport`，不调用 `EmbeddedKallsymsParser`；直接 caller 为 `KernelExtractors.merge(request,reports)`，Android 同版本调用者可经 `AndroidKernelReports.merge`，结果仍是阻塞的 `ExtractionOutcome<CombinedFactReport/MergedReport>` 和同一事实投影。`KernelAnalyzer.analyze` 的输出也消费公共报告构造器，但其调度、provider 读取和 StaticData 阶段不在本批；先用纯 merge 和公共构造器证明合同，不把 analyzer 整体称为已无容量门。E4a 通过后才可独立设计 E4b 的 StaticData／初始化对象局部读取与输出，以及综合入口的进一步改造；E4 总门和 E5、F 仍依赖 E3b 与这些后继批。

**E4a 基线、实现闭包与失败语义。** 当前 `ModelSupport.PUBLIC_LIST_HARD_MAX=1,048,576` 拒绝公开列表，`ReportContractLimits` 固定 facts=1024、probes/fact=64、root artifacts=32、candidates/fact=256、provider observations=65536、providers=4、diagnostics=4096、evidence dependencies=256、expression nodes=4096、expression depth=64、BTF nesting depth=64；`RequestContractValidator`、`ProviderReportContractValidator`、`StandardLimits/RequestValidator`、`ReportMerger/EvidenceReconciler` 各消费其中额度，不能只改一个常量。E4a 对已提供的有限 Java 列表与其 immutable 副本移除任意固定**数量**拒绝，逐处用实际 `List.size()`／Java `int` 可表示性、checked `long` 汇总、结构合同、循环和可用内存约束；不接受 null、重复 key/probe/report、错 request/producer、错 provider/source/observation/terminal 或不完整证据，不放宽来源格式和 parser 额度。公开对象构造遇无效结构仍抛 `ModelConstructionException`；阻塞 merge 遇可归因的无效提交仍 `Rejected(REQUEST_VALIDATION)`，归并内部错误仍 `Failed(RECONCILIATION)`，中断仍 `Cancelled`，不得以删限额把错结构算 `Completed`。可恢复的资源失败须无部分 report 并按现有 `FailureStage.RESOURCE` 归类；进程级 OOM 与公共构造器的分配异常不承诺总能转为 typed outcome。实现文件仅限 `api` 的公共列表复制、请求／报告 validator 和单一额度来源，以及 `engine` 的纯 request／report／merge 消费者（含重叠 `StandardLimits`）；如需改变 provider parser、`KernelAnalyzer` 调度、`KernelScan`、`ArtifactSource`、Android native 或任何 owner，先修订并复审差异。公共 Java 方法签名、`FactQuery`/`FactResult` 类型、同一 `CandidateProjection`、producer 身份、caller-owned 序列化及 Maven 坐标不变；0.x release notes 说明固定数量拒绝语义变化。

**E4a 输出路径与可独立验收门。** `KernelExtractors.scan`、`scanSymbols`、Android `scanCode` 的事件流与 summary 是已存在的另一输出路径，不能把它们的流式能力外推到本批 immutable `extract`／`merge`／`analyze` 完整报告；大量候选、证据或 diagnostics 的完整报告必须确实驻留，E4a 只消除任意数字拒绝，不保证任意数量对象在有限 heap 中成功。以不经 parser 的测试构造器分别提供合法 BTF、Symbol、StaticData 的公开 provider 报告，同一请求和 producer 下验单份与多份 merge 的候选、证据、顺序、冲突及终态；Code 当前是 `CodeWord`／`CodeScanSummary` 记录流，没有可并入 `ProviderFactReport` 的 Code provider report，不能伪造第四类报告来制造通过，须用公开 Code scan 的现有合成记录回归证明 E4a 未改变它，并显式断言伪造 `ARM64_DISASSEMBLY` 报告不能通过公共 validator。测试 oracle 由手写 request、source、observation、期望候选和终态构造，不能调用被测 merger 计算 expected；各旧额度验证 0/1/旧界/旧界+1 的有效对象及必要的实际 Java 可表示边界，独立覆盖重复、错版本／producer、非法 source terminal、缺失支持、循环、累计计数溢出、中断和失败后无部分报告。对非常大的有效对象采用可控规模与资源观测，不以取消常量或编译成功替代旧界+1 公开调用的实际 `Completed`；对于语义上不能合法超过的字段，写明格式／类型依据而非伪造输入。先验公共构造器，再验纯 merge；最终按改动面运行 API/engine/Android host、隔离 Java/Android Maven consumer、publication metadata 与 API jdeps／无反向依赖门，并记录真实 tests/failures/errors/skipped。缺实际旧界+1 运行记 `NOT_RUN`；真实 AndroidBoot Symbol→analyzer、StaticData Image 容量、不同规模 kernel／Android 峰值和正式 Maven 发布均不由本批关闭。性能分析依用户裁定交外部 profiler，不在库内追加 CPU/RSS/时延采样。

**E4b 后继触发与作者自检。** `StaticDataInput.AndroidBootWithFacts` 可消费已有 `FactReport`，但当前 `StaticDataExtractionCoordinator` 仍按完整 Image 打开来源，并在 `ArtifactResolver.prepareSymbolImage` 中对 raw／decoded payload 物化 `ByteArray`；另有 source 大小、对象 1 MiB、解码深度与数组长度门。E4b 须独立设计必要的局部读取或内部 scratch、唯一 lease／scratch owner、取消先停使用者再关闭删除、已发候选作废和终态，不能在 E4a 顺手删除常量。`KernelAnalyzer.analyze` 对 `InitializedObject` 先运行布局／Symbol provider，再绑定完成的报告给 StaticData；只有 caller 自带有效 Symbol 事实的子路径可独立核验，真实 AndroidBoot 内嵌 kallsyms→analyzer 仍待 E3b。作者沿上述 caller 自检：E4a 即使按自己的构造／merge 门成功，上层 E4 的 StaticData、综合入口、真实来源与全路径容量仍可能失败；故不将局部门写成 E4 总门。2026-12-02 用户要求审查本顺序差异，同岗非作者 critic 已定点复审两项阻断 CLOSED、总阻断0；用户于 2026-12-02 明确批准仅实施 E4a。生产代码尚未实施，产品门均 `NOT_RUN`；E3b f8/f9 的阻断与既有实验／窄批状态均不变。

**E4a critic 首轮阻断的定点修订（2026-12-02；同岗非作者定点复审两项 CLOSED）。** `KSE-E4A-DEPTH-01`：原文拟移除 expression/dependency depth=64，却未给当前 `RequestContractValidator.visit`、`EvidenceReconciler.resolve/evaluate`、`ProviderReportContractValidator.hasDependencyLink` 及深 `CheckedExpression.equals/hashCode` 的非递归替代；合法深链可能耗尽 Java 栈，不能只删门。`KSE-E4A-CANCEL-02`：真实 `KernelExtractors.merge` 不调用 Kotlin `ReportMerger`，而是构造 `CombinedFactReport`→`RecognitionReport.projectChecked`→`CandidateProjection.project`→`FactReportProjection`；这些长循环目前没有中断检查，原实现文件范围及“merge 中断仍 Cancelled”的承诺均不足。同岗定点复审已关闭 `KSE-E4A-CANCEL-02`；`KSE-E4A-DEPTH-01` 在下述两公开入口 oracle 修订后经同岗定点复审 CLOSED；总阻断0，只开放用户实施批准 gate。

**E4a 深图算法、共享与结构验证。** 在 `RequestContractValidator` 从每个 DerivedExpression 的显式栈遍历收集引用，按 request 原序建立 fact key→依赖邻接表，缺 key 仍 `dependency.missing`；用三色状态与显式 `(key,nextDependency)` 栈做 postorder 拓扑，灰色返边仍 `dependency.cycle`，黑色节点直接复用，不随菱形共享 DAG 的路径数重走。单个表达式按节点 identity 建显式 postorder 栈与结果 memo，保留左右操作数顺序、`Missing/Invalid/Value` 传播、checked 算术、type/constraint/verification 语义；灰色节点视为非法结构，避免循环对象无限遍历。`EvidenceReconciler` 按上述拓扑顺序每 fact 解析一次，引用只查已完成的结果，不再递归 `resolve` 或 `evaluate`；最终报告仍按 request 原序排列，`dependencyKeys` 仍按首次出现顺序。所有节点、边、观测及支持链累计用 checked `long`，仅在实际 Java 集合索引／分配需要时收窄到 `int`；溢出和不可表示大小按既有无 report 的资源／请求失败渠道归因，不用 `Int` 环绕或固定深度替代。`ProviderReportContractValidator.hasDependencyLink` 与 support/dependencyLink 图验证用显式栈、identity 灰黑状态和已验证节点 memo；检测环、缺失引用与错来源后仍拒绝该结构，已验证共享尾部不重复展开，保留每条实际 support 边的来源及顺序。深 `CheckedExpression` 与 `ProbeSpec.DerivedExpression` 的结构 `equals/hashCode` 改为显式成对节点栈及后序 identity memo；相同值的非同一实例保持相等且 hash 一致，不能只按 identity 比较或让 `HashSet`／投影索引在深结构上重新递归。对深 `SupportObservation` 的 record/list 相等与 hash 路径、`ProviderReportContractValidator.consistent` 和对象依赖比对也须逐 caller 定点核对并改用等价的迭代规范化或迭代比较；若实际需要扩大公共结构合同，先复审差异，不留下另一条栈溢出旁路。

**E4a 真实 merge 取消与无部分结果。** `KernelExtractors.merge` 拥有本次同步调用的取消检查；在输入快照／逐份身份核验／报告构造与每个大循环、表达式或 support 节点、候选分组／排序、共享投影、typed `FactReportProjection` 前后检查 `Thread.currentThread().isInterrupted()`，对固定大小处理块也检查，避免大列表中断长时间不生效。`CombinedFactReport`、`RecognitionReport.projectChecked`、`CandidateProjection.project`、`FactReportProjection` 以及它们调用的公共 validator 接收仅内部传递的本次调用 checkpoint；公开构造器仍保持现有签名与构造异常合同，不暴露异步、callback、进度或全局状态。`merge` 在最终 immutable 对象完整构造并做最后一次取消检查后才返回 `Completed`；中途取消保留线程中断标志并返回无 report 的 `Cancelled(CALLER_REQUEST)`，不能被现有宽泛 `catch(RuntimeException)→Rejected(report.invalid)` 吞掉。输入校验已经确定的 `Rejected` 仍按原请求／报告原因返回；一旦执行期观察到中断，取消优先于随后普通投影异常，明确资源终结失败若实际存在仍优先于取消；内部不变量失败为无 report 的 `Failed(RECONCILIATION)`，可恢复资源失败按 `Failed(RESOURCE)`，不把它们伪装成 malformed caller report。E4a 没有打开来源或持有 native/scratch，临时索引、memo 和未完成投影只由本次调用持有并在返回时丢弃；其它 provider 的 lease/任务收束属于其 owner，本批不改。

**E4a 定点公开 oracle 与实施文件。** 分两条公开入口验收：typed `KernelExtractors.merge` 只承载 `AnalysisRequest` 的直接查询，以实际可构造的旧数量界+1 有效对象验证候选、证据、顺序、冲突及 typed 结果；legacy `AndroidKernelReports.merge` 才承载 `ExtractionRequestSet` 的 DerivedExpression，以旧 depth 64/65 及更深的表达式链、fact 依赖链、宽菱形共享 DAG、相同结构不同实例、缺 key、自环／双节点环验证实际值与 `dependencyKeys` 顺序。两者均使用手写 expected 值与终态，断言每唯一节点只解析一次、共享边不重复计票，深结构相等与报告重建不栈溢出。另用合法深 support 链及共享尾部验公共构造与 merge，循环/错链验拒绝；对实际公开对象可构造的旧额度各取边界与旧界+1，不能把抽象私有图测试充作 public merge 成功。以可控的线程中断在输入核验后、`CandidateProjection` 索引中、逐 fact 投影中、`FactReportProjection` typed 转换中注入，断言 `Cancelled`、标志保留、无可读部分报告且后续正常调用可复现完整结果；再验 malformed input 与中断的先后优先级、投影异常及资源失败各自终态，不以 sleep 或轮询驱动取消。必要生产闭包除原列出的 `ModelSupport`、请求／报告 validator、`ReportContractLimits`、`StandardLimits/RequestValidator`、`ReportMerger/EvidenceReconciler`，还包括 `CheckedExpression`／`ProbeSpec.DerivedExpression` 的深结构相等语义、`KernelExtractors.merge`、`CombinedFactReport`、`RecognitionReport`、`CandidateProjection`、`FactReportProjection` 与适用的 support 相等／对象依赖验证；仅围绕同一公共对象／纯 merge 的深度和中断问题定点改动。改动若触及 parser、StaticData Image 读取、E3b、analyzer 调度或新公开接口，先更新本节并复审；E4a 本地门仍按前段隔离消费者与 publication metadata 执行，未运行一律 `NOT_RUN`。

**E4a 接口语义核对（同岗 critic 定点复审已关闭 DEPTH-01）。** `AnalysisRequest` 的 sealed `FactQuery` 没有 DerivedExpression，`AnalysisRequestAdapter.toLegacy` 也不生成它；typed `KernelExtractors.merge` 只能验直接查询和共享候选投影。`CandidateProjection.resolve` 对内部直接传入的 legacy `ProbeSpec.DerivedExpression` 当前给 `UNSUPPORTED`、空候选及 `candidate.derived_projection_unavailable`，E4a 不改变这一语义。只有公开 `AndroidKernelReports.merge(ExtractionRequestSet, …)` 经 `EngineBridge.merge`→`ReportMerger.merge`→`EvidenceReconciler.reconcile` 实际求派生值；上段旧深度+1、共享 DAG 与失败 oracle 均归此入口。typed 在投影索引、逐 fact 和 typed 转换中验中断；legacy 在显式拓扑构建及逐节点求值中验中断。两条入口分别记录 `Completed/Rejected/Cancelled/Failed` 和无部分报告，不得以 typed 的 `UNSUPPORTED` 或私有测试代替 legacy 的实际深链值。

**E4a per-call checkpoint 可见性差异（2026-12-02；bridge surface 已批准，adapter surface 待批）。** JDK 21 全量测试发现将隐式 checkpoint 放进 `ModelSupport.copyList`／`CheckedExpression.equals/hashCode` 会改变普通公共对象构造与 `KernelAnalyzer.analyze` 的预中断终态；公共 DTO 旧构造器须保持旧行为，禁止 ThreadLocal／进程共享状态。bridge 固定为 `api.MergeProjectionBridge.project(AnalysisRequest, ExtractorBuildIdentity, List<ProviderAttempt>)`，创建本次局部 checkpoint，并调用同包 package-private DTO overload；其直接调用合同为无效输入 `ModelConstructionException`，预中断/途中取消保留 flag 并抛标准 `CancellationException`，投影运行故障抛 `IllegalStateException`（engine 映射 `Failed(RECONCILIATION)`），仅可恢复且可清理资源失败映射 `Failed(RESOURCE)`，进程级 OOM 不承诺 typed outcome，无失败路径返回部分对象。engine 入口在 bridge 前后检查中断；bridge 内检查 validator、`RecognitionReport`、`CandidateProjection` comparator、`FactReportProjection`、依赖校验和最终返回前。

实现核对发现 `AnalysisRequestAdapter.toLegacy(AnalysisRequest)` 位于 `api.internal`，当前单一转换权威内部遍历所有 `request.queries()` 并创建 `FactRequirement`。`api` 包 checkpoint 对它不可见；将同一 mapper 提到 `api` package-private helper 也不可由旧 adapter 跨包调用，复制算法会形成双权威而拒绝。备选一是在 bridge 调用该 adapter 前后检查：保留一个新增 bridge 方法、无第二 public surface，但 adapter 大循环取消响应最坏与请求条目数成正比；转换后立即观察中断，保留 flag，在任何 validator/projection 前取消且不返回部分对象。备选二是在既有 `api.internal.AnalysisRequestAdapter` 增加 `public static ExtractionRequestSet toLegacyInterruptibly(AnalysisRequest)`，旧 `toLegacy` 保持不检查中断，两入口共用唯一 `private convert(request, interruptibly)` 权威；该方法不暴露 callback，却是新增的、普通 classpath 可调用 public surface，虽在 internal 包内也不视为隐藏。critic 指定选备选二保留请求转换循环可中断。用户在看到确切新增签名 `AnalysisRequestAdapter.toLegacyInterruptibly(AnalysisRequest)`、审查阻断0与代价后回复“继续”；本会话按语境记录为批准该第二 surface。批准对象为现有 `api.internal.AnalysisRequestAdapter` 的 public static 方法；代价是除 `MergeProjectionBridge.project(...)` 外再增加一个普通 classpath 可调用方法，即使它位于 internal 包也不能视为隐藏 API。直接调用合同须在进入转换前、每个 query（或有证明的固定块）处理前，以及构造 `ExtractionRequestSet(facts)` 后返回前检查；发现中断时不清除 flag，抛标准 `CancellationException`，不返回部分 request。null 等非法输入继续沿旧 `toLegacy` 的返回／构造异常行为处理，不重分类成取消或新异常；旧 `toLegacy` 预中断语义不变。双 surface 方案已有独立 critic 阻断0和本轮用户明确批准；现可按单一 private mapper 实施，不得复制转换逻辑。验证新增 isolated Java consumer 直接调用 `toLegacyInterruptibly` 正/负例、普通 `toLegacy` 预中断行为保持、`javap`／API diff 同时显示 bridge 与 adapter 两个签名；另用公开 `KernelExtractors.merge` 构造超旧 facts 界合法输入，worker 观察 adapter 调用后中断，断言最终 `Cancelled`、flag 保留、无 partial report。其他 API/engine/Android/consumer/publication/jdeps/GOLDEN 门仍按完整 E4a 验收执行。

**E4a validator callable 与公开中途取消证据差异（2026-12-02；原 critic 方案B阻断0，用户已批准）。** 定向复审发现本批还增加了两个未获批准的 classpath public callable：`RequestContractValidator.validate(ExtractionRequestSet, Limits, Runnable)` 与 `ProviderReportContractValidator.valid(ExtractionRequestSet, ProviderReport, Runnable)`；HEAD 中两类各只有无 callback 的旧 public 方法。真实调用分别是 engine `RequestValidator`→请求校验和 engine `ReportMerger`→provider 校验；typed API 的 `RecognitionReport` 也在 bridge path 需要 provider validator checkpoint。将 callback overload 简单改 package-private 会使 engine 跨 module 无法调用。方案 A 保留这两个 public `Runnable` overload：改动最小、validator 仍各自是唯一算法 authority，但新增两个 classpath callable并将任意回调暴露给普通 consumer。方案 B 把 callback overload 收为 `api.internal` 同包 package-private，由新增 `api.internal.MergeValidationBridge` 的 `public static StableCode validateRequest(ExtractionRequestSet, RequestContractValidator.Limits)` 与 `public static boolean validateProvider(ExtractionRequestSet, ProviderReport)` 建本次局部 interrupt check 后委托同一 validator 算法；engine 跨包及 `api` 内 bridge projection caller 都能调用，不复制 validator 算法、不暴露 `Runnable`，普通 DTO/analyzer 继续走旧无 callback validator。B 同样新增两个 public callable，并增加一个 public internal 类；B 的直接输入/无效结构仍映射到现有 INVALID/false，预中断或途中中断保留 flag 并抛标准 `CancellationException`，runtime validator bug 向 engine 传播后归 `Failed(RECONCILIATION)`；不使用 ThreadLocal。作者按最小暴露选择 B，审前不实施；`javap`／API diff 必须呈现全部新增 callable，isolated consumer 核对直接合同，最终需用户批准额外 surface。

**E4a validator bridge 批准记录（2026-12-02）。** Sol 独立设计复审阻断0后，用户明确批准方案 B，代价为新增 `api.internal.MergeValidationBridge` classpath public class 及两个可直接调用方法：`validateRequest(ExtractionRequestSet, RequestContractValidator.Limits)`、`validateProvider(ExtractionRequestSet, ProviderReport)`；两个 `Runnable` validator overload 收为包内实现。null request/limits/provider 保留旧 `request.invalid`／`false` 优先于中断；非null 输入进入遍历前及遍历中观察到中断则保留 flag 并抛标准 `CancellationException`。旧两参数 validator、普通 `RecognitionReport`/DTO 构造及 `KernelAnalyzer` 路径维持不读线程中断；engine custom `ExtractionLimits` 映射不变。可开始按此实施。公开 merge adapter 第二 query 的 deterministic JDI 取消 oracle于本日通过，5/0/0/0；事件由测试子进程触发，无生产hook或新增取消surface。

取消验收也需按真实可观测边界裁定。公开 `KernelExtractors.merge` 的 pre-interrupted、旧界+1合法 request oracle通过并证明 `Cancelled`/flag保留/no partial；`AnalysisRequestAdapter.toLegacyInterruptibly` 的 package-private per-query callback seam 可确定地在第二 query 中断并证明转换循环逐项响应/标准异常/flag保留/恢复调用成功。**公开 merge 在 adapter 转换循环中途同步中断的 E2E 已由 JDK21 测试子进程 JDI 事件确定性验证**：公开 request 仍为 immutable record/list，测试无生产 hook；child VM 在 `AnalysisRequestAdapter.checkInterrupted` 的目标 worker 第三次方法进入事件（转换前检查、query 0、query 1）被挂起，测试通过 `ThreadReference.interrupt()` 后恢复。child 报 `Cancelled(CALLER_REQUEST)`、中断标志保留、没有 Completed/report，清除标志后的同一请求重试完整返回 1,025 facts。定向 XML 5/0/0/0；有界事件队列与进程退出等待，不使用忙等或计时触发。该测试仅证明本批具体 adapter loop 公共调用中途取消，不扩大其它取消路径结论。

**E4a JDK 21 完整适用门（2026-12-02；作者运行成功，非作者代码复审阻断0，E4a本批完成）。** 定向调查确定 A301 完整合法报告被拒绝的根因是 `SupportStructure.graphEquals` 对 List 节点先比较具体实现类；`ObjectDependencyContractValidator` 构造 `ArrayList`，真实候选的 `supports` 来自 `List.copyOf`，内容相同但实现类不同。比较改为对 List／Optional 按接口语义迭代，同时保留 null 与空列表的差异；API 回归覆盖可变／不可变 List、null／empty，API `DependencyLinkScaleTest` 3/0/0/0，两个真实 A301 `KernelAnalyzerTest` 用例通过。非作者代码复审另发现 StaticData validator 原 `stream().anyMatch` 扫描没有 checkpoint；改为每个 observation 先运行 checkpoint，保留 first-Failed 短路语义。新增 2,048 项 public `KernelExtractors.merge` JDI oracle：目标 worker 在 `validStaticData` 第二观察点被中断，返回 Cancelled、flag 保留、无 report；清除 flag 后同 worker 成功返回 2,048 query。定向 XML `TypedMergeCancellationTest` 6/0/0/0。该修正后的全门在 JDK 21 下最终 exit 0（130 actionable tasks）。JUnit XML：API 50/0/0/0、engine 218/0/0/12、Android host 23/0/0/0（tests/failures/errors/skipped）。A301SO boot，issue #301 boot＋kallsyms，Mondrian boot＋saved kallsyms，AOSP GKI 6.6 raw＋gzip＋System.map 四组 GOLDEN 均在 engine XML 中实际执行，均无失败或跳过；A301 BTF/Symbol 与 public analyzer 对拍也实际执行。K2 contract、隔离 Java 与 Android consumers（含 Android debug assemble/native build）、publication metadata、本地 `jdeps`（API 仅 `java.base`）通过。`javap -public` 确认 `MergeValidationBridge` 两个已批准方法可见，两个 validator 的带 Runnable overload 已不在 public API，`AnalysisRequestAdapter.toLegacyInterruptibly(AnalysisRequest)` 是另一个已批准 callable。构建前后全树普通文件 basename/stem 编号规则匹配均为0；`git diff --check` 通过。此门不关闭 E4b、E4 总目标、E5、F、设备／真实 AndroidBoot Symbol→analyzer、正式 Maven 发布或 E3b/E3 相关 OPEN 项；原 reviewer 定点复审发现的唯一阻断已 CLOSED，总阻断0，E4a本批完成。

**E4a 代码复审关闭（2026-12-02）。** 原 reviewer 对 StaticData observation checkpoint 的唯一阻断经定点复审 CLOSED，总阻断0；E4a 本批完成。E4b、E4 总门、E3b/E3、设备门和正式发布维持 OPEN／NOT_RUN。

**E4b StaticData／InitializedObject 局部读取与输出（2026-12-02；设计复审阻断0、用户已批准；KSE-E4B-SOURCE-01 经 Sol 定点复审阻断0并获用户批准，修正与全门已通过；非作者代码复审阻断0，E4b 本批完成）。** 本子批细化上层 §0.5 E4 的 StaticData／初始化对象路径；E4a 已完成，E3b/E3 的 `F-RESOURCE-02`、`CAP-01`、`ALGO-02`、`SEARCH-01` 仍 OPEN。本批目标是让 caller 已提供合法 BTF 布局与 `_text` 相对 Symbol 事实时，正常 Linux kernel 大小的 AndroidBoot Image 及由该布局描述的对象不再因为任意固定的来源字节、对象字节、成员数、数组数或解码深度额度被拒绝／截断。保留 Image/boot 格式、真实来源长度、地址空间、checked unsigned 算术、Java 对象和集合可表示性、调用所需内存／scratch 空间、格式定义的宽度与损坏判定。`ByteChunk.MAX_BYTES` 是单次 lease 读取的分块合同，按块读，不将它外推为对象／Image 总量上界。E4a 的公共 request／report 数量门不重做；不新增公开异步、进度轮询、来源哈希、库内性能 profiler、GhostLock profile 语义或 Maven 身份变化。若一个对象最终完整 `InitializedObjectValue` 本身超过可表示／可分配的 Java 图，本次调用按资源失败且无部分报告，不宣称无限内存。

**真实 caller、权威和必要闭包。** 隔离 Java consumer `JavaConsumerSmoke.directInitializedObject` 用 `AnalysisRequest.withObjectDependencies` 和已经完成的 BTF/Symbol `FactReport` 调用 `KernelExtractors.staticData().extract(request, AndroidBootWithFacts)`，随后按现有唯一投影 merge；Android consumer 经 `AndroidStaticDataProvider` 委托同一 engine。综合入口 `KernelAnalyzer.analyze(request,[BTF,Symbol,StaticData(AndroidBootForAnalysis)])` 先完成依赖 provider，再绑定报告给 StaticData，最后经同一 `CombinedFactReport` 投影。`StaticDataExtractionCoordinator` 目前在依赖已可用后打开一次 Image，`ArtifactResolver.prepareSymbolImage` 将整个 raw/decoded Image 放进 `ByteArray`；source 仍受 `StandardLimits.btf.maxArtifactBytes`，对象受 1 MiB，`decodeStruct/decode` 深度 4／数组 64，`LayoutType.StructType`、`InitializedValue.StructValue` 的成员 4096／大小 1 MiB及 `ArrayType/ArrayValue` 的 64，BTF `BtfIndex.layoutOf` 另有深度 16／数组 64；这些是本路径的固定额度，须沿同一生产读链一起处理。设计采用现有 `SymbolImageAccess.useStreaming` 的受作用域 `BoundedReader`：raw Image 为原 source 的 slice，gzip/legacy LZ4 用本次调用独占的 `ScratchImage` 解码并随机按需读；仅在确定有效依赖及格式后读取对象实际成员所需的字节，使用 `Long` offset 和 `ByteChunk` 分块，不生成整 Image 或整对象 `ByteArray`。固定成员／数组／深度门改为由有效布局实际结构、有限 Java `List`、checked 字节范围和逐节点可分配资源决定；BTF 布局构造与对象解码使用显式栈／迭代后序，识别真实类型环并保持 `Unsupported/Invalid` 语义，不用递归栈或另一固定深度替代。公共值图也属于同一有限资源闭包：`SupportStructure` 的构造比较／相等／hash，`FactValue`、`LayoutType`、`InitializedValue` 及其嵌套成员的公共构造校验，以及 validator、projection、merge 对这些值的比较均须避免落回 record 自动生成的递归 `equals/hashCode` 或递归遍历；用有界工作栈和逐节点可分配资源处理，维持既有类型、字段顺序、List 内容语义与 null/empty 区别，不以另一个深度常数替代。深对象必须可由公开 Java API 在旧深度界成功构造并经直接抽取／分析及 merge；以独立构造的、深度为旧界 + 1 且内容相等的不同实例作 public direct/analyzer/merge oracle，同时验证深图相等与 hash 一致；超过可表示／可分配 Java 图时以无部分结果的资源失败结束。仅支持现有可解释的标量、指针、相应数组和 struct；其它 BTF 形状继续显式 `Unsupported`，不是成功零值。布局、对象值、support/evidence 保持现有公共类型与同一报告投影，不引入第二个对象权威或公共大对象流 API。生产候选文件限 `api` 的 `LayoutType`、`InitializedValue`、`FactValue`／相关结构校验与唯一迭代图算法，`engine` 的 `StaticDataExtractionCoordinator`、`BtfIndex` 布局构造、`SymbolImageAccess` 必要的复用与 `StandardLimits` 的本路径检查；`KernelAnalyzer` 仅在证明现有取消／终态拼接缺口时定点修改。不得扩大到 kallsyms parser、Code、JNI、BTF 全路径容量或发布拓扑；若实施发现额外公共合同／owner 差异，先修订本设计并定点复审。

**失败、取消、资源与输出顺序。** 依赖请求不匹配／未声明仍在打开 Image 前 `Rejected`；依赖已请求但不唯一、不完整或不可用，保留所有 companion 候选与证据，对该对象给具名 `Unavailable`，全部不可用时 Image open=0／`NOT_OPENED`。地址或布局的单对象越界只使该项 `Unavailable`；无效 boot/Image、压缩损坏、读取失败、target mismatch 的 source 状态及所有已暂存对象候选作废沿 C 批真值表，不把先读到的对象作为成功。只有本次受作用域读取、所有需要的对象解码、source/decoder/scratch 终结、provider 构造及最终投影均成功后才返回 `Completed`；provider 内暂存值不公开，若使用现有同步 scan 发暂定记录，最终 source terminal 必须使失败来源的全部候选失效，sink 抛错则无 summary/report。`SourceReader.use` 唯一拥有 lease；`SymbolImageAccess.useStreaming` 在其内唯一拥有 scratch，decoder 写完→`finish`→按需读→退出使用者→关闭 scratch channel 并删文件／目录→关闭 lease；不并行持有读者，取消在分块、布局／成员／数组遍历、构造报告前后检查并保留 interrupt flag，所有使用者返回后才释放底层资源。**故障 owner 与映射唯一落在 StaticData 本次受作用域读取链**：`SymbolImageAccess`／`ScratchImage` 保留并传播可区分 scratch create/write/read/space 故障的 typed 原因；StaticData 开启 scoped 分类后将这些原因映到现有 `ExtractionOutcome.Failed(RESOURCE)`。caller 来源 I/O read 失败沿 C 批既有语义成为 `Completed` 中的 `SourceState.READ_FAILED`，无可用对象候选。caller `ArtifactSource` 合同违约必须沿 C 批 2257／2260 行成为无报告 `Failed(COORDINATION, input.source_contract)`：`SourceReader.readFully` 对非 `IOException`、null／长度不符 block 抛 `InputFailed(input.source_contract)`；`SourceReader.use` 对 `openRead`／`size` 合同违约亦抛该 `InputFailed`。在 StaticData 生产路径中，`OptionalReadFailed` 由 coordinator 内层映成 READ_FAILED；当前内层 `catch(InputFailed)` 会把 readFully 路径的 `input.source_contract` 错收为 READ_FAILED，而其外层 `catch(InputFailed)`（协调器第186–187行）已可正确返回 COORDINATION。修订后的最小实现差异仅是让内层 `input.source_contract` `InputFailed` 原样重抛至既有外层映射；不改变 `OptionalReadFailed` I/O 分支、`ScratchResourceFailed` RESOURCE 分支、cleanup／cancel 优先序或其它 provider。`InputCleanupFailed` 无条件优先为无报告 `Failed(CLEANUP)`，即使其清理期间已有 scratch/resource/read/cancel 主因；取消在清理成功时为无报告 `Cancelled` 并保留 flag，cleanup 失败则由 cleanup 终态优先；资源失败不产部分 report，单对象越界仍只为该项 `Unavailable`。进程级 OOM 不保证可转 typed outcome。不得以 `LIMIT_EXCEEDED` 掩盖有效的旧额度+1 输入，也不得吞掉 cleanup 失败。该差异只要求纠正 StaticData 对 `InputFailed(input.source_contract)` 的局部映射，不修改 C 批 source terminal 真值表或重新定义第二套失败表。

**独立子路径、oracle 与门禁。** 本批可独立于 E3b 验收 direct `AndroidBootWithFacts`：测试手写／独立 raw-byte oracle 给有效布局、有效 `_text` 相对 Symbol companion 及 provenance，分别驱动 raw boot、gzip、legacy LZ4 的公开 `extract`，并用 caller 选择的已完成 BTF/Symbol 报告驱动 `AndroidBootForAnalysis` 的公开 `analyze`；两者逐对象比较值、成员状态、来源位置、conversion steps、支持证据、source/provider/fact terminal 和 direct merge 顺序。对每处原任意额度做实际可构造的旧界、旧界+1 公共调用；对象字节、数组元素、成员数量、嵌套深度与 >旧 Image/source 上界分别用独立布局／字节公式验真，证明正常格式成功而非仅常量被删除。**公共值图 oracle 单独构造字段相同但对象身份不同的深 `LayoutType`、`InitializedValue`、dependency/support/evidence 图，在旧深度界与旧界 + 1 上分别通过 public direct `extract`、`analyze`、纯 `KernelExtractors.merge`；断言构造及 request/provider validation、projection/merge 均不抛 `StackOverflowError`，等值判断与 `hashCode` 一致，并保留普通浅值的 record 字段语义。** 公开故障矩阵至少逐入口覆盖 direct 与 analyzer 的 scratch create/write/read/space 失败、caller source I/O read／contract 失败、取消、cleanup failure，以及主故障与取消叠加 cleanup failure；I/O read 失败期望 `Completed(report)` 且 source=`READ_FAILED`、无候选；source contract 违约期望 direct 与 analyzer 均为无报告 `Failed(COORDINATION, input.source_contract)`；scratch 故障仍为 `Failed(RESOURCE)`，cleanup failure 优先 `Failed(CLEANUP)`，取消在 cleanup 成功时为 `Cancelled` 并保留 interrupt flag，所有失败均无 partial report且核对 scratch close/delete 次数。覆盖 0/1、最后一个有效字节、越界、unsigned 加法溢出、压缩截断/膨胀、短读、多个对象先成功后读错、预中断与循环中断、恢复调用及同一 source lease 串行；用 fault seam/JDI 或确定性事件触发，不加生产测试钩子或定时轮询。内部 decoder 分块工作量、实际读取区间、唯一 scratch 与 close/delete 次数作正确性断言；CPU/RSS/耗时交外部 profiler，E5 再测 Android 峰值。运行 API/engine/Android host 适用单测、隔离 Java/Android Maven consumer、publication metadata、API jdeps／无反向依赖和已有 GOLDEN，记录版本、输入 fingerprint、命令、exit 与 tests/failures/errors/skipped。真实 AndroidBoot 内嵌 Symbol→analyzer 完整链仍依赖 E3b 的一般候选发现／资源闭包；E4 总门、E5 不同规模 kernel/Android 峰值、F、设备与正式 Maven 发布保持 `NOT_RUN`，不得由本子路径推断通过。作者自检沿 direct、analyzer 和异常返回逐项核对：即使本批 oracle 成功，E3b 内嵌 Symbol、全 E4 和 E5 结果仍可能失败，故只开放 E4b 自身的审查与批准 gate，生产代码／产品门均 `NOT_RUN`。


**E4b 实施、自检与适用门（2026-12-02；source-contract finding 已按批准修正，非作者复审阻断0，E4b 本批完成）。** 原批准范围内的 `api` 固定计数／大小限制移除与深值图迭代相等/hash/校验/投影/合并闭包已实施；`engine` StaticData 使用单一 `SourceReader.use` lease、作用域 `SymbolImageAccess.useStreaming`、raw slice／唯一私有 scratch、按需成员读取和显式帧栈；BTF layout 构造使用迭代栈。StaticData 显式开启 scratch typed fault 分类；`ScratchImage` checkpoint 的 `OperationStop` 原样传播。E4b direct／analyzer 成功、scratch RESOURCE、取消／cleanup 优先、old-limit+1、深图、600 MiB 虚拟 Image、对象／数组／成员规模测试均通过。

Sol 对 source-contract 差异作独立定点复审阻断0，用户随后明确批准恢复 C 批既有合同。`StaticDataExtractionCoordinator` 内层 `catch(InputFailed)` 只对 detail=`input.source_contract` 原样重抛，由已有外层映射为 `Failed(COORDINATION, input.source_contract)`；`OptionalReadFailed` I/O 仍成为 source=`READ_FAILED`，其它 provider、scratch RESOURCE、cleanup/cancel 未改。direct `AndroidBootWithFacts` 和 analyzer `AndroidBootForAnalysis` 同一故障矩阵分别验证 source `IOException`→`Completed(report)` + READ_FAILED/no usable object，与 `IllegalStateException` 合同违约→无 report 的 `Failed(COORDINATION,input.source_contract)`。定向 `StaticDataStreamingScaleTest` 3/0/0/0；连同 `SymbolProviderTest` 54/0/0/11 和 `BtfContainerScanTest` 14/0/0/1，定向合计71/0/0/12。

**作者自检（2026-12-03）。** direct 与 analyzer 两真实 caller 仍汇入同一 coordinator/source owner；source contract 沿 `SourceReader` `InputFailed` 传播，不转为 source state；I/O 继续走 `OptionalReadFailed`。修正仅一处重抛，不增加 public API 或 owner；scratch RESOURCE、cleanup 优先、cancel/interrupt 与无 partial 不变。Sol 定点复审和用户批准后，原 reviewer 对该差异复审阻断0；修正后 direct/analyzer oracle 与完整适用门均实际通过。

**非作者复审关闭沿革（2026-12-03）。** 原 code reviewer 对 KSE-E4B-SOURCE-01 定点确认阻断 CLOSED、总阻断0；E4b 本批完成。此结论不关闭 E3b/E3、E4 总门、E5、设备或正式发布。

修正后的完整适用门在 JDK `21.0.11`／Gradle `9.7.0` 执行：`KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img KSE_TEST_510_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301/boot.img KSE_TEST_510_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-301-kallsyms.txt KSE_TEST_MONDRIAN_BOOT_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-boot_b.img KSE_TEST_MONDRIAN_KALLSYMS=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/mondrian-proc-kallsyms.txt KSE_TEST_AOSP_GKI66_DIR=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/aosp-gki66-12996908 ./gradlew -Dorg.gradle.java.home=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home :api:test :engine:test :android:testDebugUnitTest :android:assembleDebug :android:assembleRelease verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`; exit 0。最终 XML API 53/0/0/0、engine 222/0/0/12、Android host 23/0/0/0。修正后的 direct/analyzer source-I/O/source-contract 矩阵实际执行通过。A301SO boot、issue #301 boot + saved kallsyms、Mondrian boot + saved kallsyms、AOSP GKI 6.6 raw/gzip + System.map 四组 GOLDEN testcase 均实际执行，skip/failure/error 均 0；输入 fingerprint 沿用本计划 E3b2f5 已登记的四组绝对路径与 SHA-256。K2 contract、隔离 Java/Android Maven consumers、publication metadata staging、API `jdeps`（仅 `java.base`）、source boundary/no-CLI 检查以及 Android debug/release arm64-v8a native build 均通过。构建前后编号 basename/stem 普通文件均为0；`git diff --check` 通过。此证据不关闭 E3b/E3 `F-RESOURCE-02` 等 OPEN 项，也不替代真实 AndroidBoot 内嵌 Symbol→analyzer 一般发现闭包、E4 总门、E5 峰值、设备或 Maven 正式发布；非作者代码复审现为阻断0、E4b 本批完成；E3b/E3、E4 总门、E5、设备与正式发布仍 OPEN／NOT_RUN。

**E4c 综合入口可达的内嵌 Symbol 路径（2026-12-03；L 级待独立审查与用户实施批准，生产／门禁 `NOT_RUN`）。** 这项设计细化 §0.5 E4 的真实 AndroidBoot Symbol→`KernelAnalyzer` 总门，前置 E3b／E3 **本地适用门**已按上文最新结案 `CLOSED`；不重写其历史 OPEN 记录，也不将 public `scanSymbols` 的通过外推到 compact `extract`。现有 caller 以自己取得并确认同核的 boot `ArtifactSource`，先调用 `KernelBtfConversions.fromAndroidBoot(source,BtfTarget.AARCH64_LE)` 得到 `BtfMaterial`，再用 `AnalysisRequest.withObjectDependencies(List.of(new FactQuery.InitializedObject("cred.initialized","init_cred","cred",policy)))` 建立公开布局和 `_text` 相对 Symbol companion 查询，按 BTF、Symbol、StaticData 顺序传入 `ProviderCall<>(KernelExtractors.btf(),new BtfInput.Materials(...))`、`ProviderCall<>(KernelExtractors.symbols(),new SymbolInput.AndroidBoot(source))`、`ProviderCall<>(KernelExtractors.staticData(),new StaticDataInput.AndroidBootForAnalysis(source,UInt64.fromBits(0)))`，阻塞调用 `KernelExtractors.analyzer().analyze(request,calls)`。返回 `Completed(report)` 后逐项检查 companion 布局／符号及对象 `FactResult` 的候选、证据、`usable()`、source/provider/fact 终态和完整 attempt；不能仅以外层 `Completed` 当成功。测试侧绑定输入绝对路径、SHA-256、library version 和 request；来源身份及跨来源同核仍由 caller 保证，指纹不进入 Java report。现有 `KernelAnalyzerTest.realA301ObjectDirectAndAnalyzerReturnSameFacts` 已在真实 A301SO 对拍 `init_cred` 176-byte 对象及 direct/analyzer 的逐 fact、attempt、source；这只证明该输入和当时额度内行为。

**E4c 缺口、最小改动与失败闭包。** 当前 `KernelExtractors.symbols().extract` 经 `EngineBridge.extractSymbols`、`StandardLimits.btf`、`SymbolExtractionCoordinator` 走 `EmbeddedKallsymsParser.walk` 和 `SymbolImageAccess.use`；它仍有 `MAX_SYMBOLS=1,000,000`、`MAX_WORK`、marker/名称回溯窗口、512 MiB source 与旧 Image／压缩解码上限。`SymbolEvidenceProvider`、`RequestValidator`、`ReportMerger` 也仍消费本路径的固定 request/candidate/observation 额度。E3b 通过的是 `scanSymbols` 的 `useStreaming`／`walkTokenStreaming` 完整发现路径。E4c 在现有 Symbol provider 内让 AndroidBoot／Arm64Image 的 compact `extract` 复用同一流式来源准备与完整表解析核验，仍只把本次请求的 exact/neighbor、必要 `_text` anchor 和证据送现有 `SymbolQueryCollector`、`SymbolEvidenceProvider` 与共同投影；不能逐 query 调用 public scanner 再拼报告，因为这会重复开来源、改变 attempt/owner 和可能丢失歧义与证据。同步收敛 Symbol compact `extract` 中任意固定 source/request/candidate/observation 额度；BTF provider 与显式转换对同一 analyzer request 的剩余额度归 E4d，故 E4c 只证明旧 Symbol 表界以上的合理对象查询，不宣称整个 analyzer 可接受旧 request 数量界以上的请求；已物化的完整 report 仍受实际 Java `int`/`Long` 可表示性、checked 算术和可分配内存限制，不能保证无限结果。保留格式定义、真实来源长度、BTF/符号地址语义和同一报告类型，不增加公开 API、后台 session、CLI、来源摘要或库内性能门；不引入第二套 Symbol parser 或事实 projection。所有预期按故障发生的 provider 及入口判定，`Completed(analyzer)` 本身不证明所请求 fact 可用；以下终态仅表示单独一路径故障、没有额外 provider 提供等值候选：① **来源 I/O read 失败**：直接 Symbol `extract` 返回 `Completed(ProviderFactReport)`，该 provider 的 source 为 `READ_FAILED`、terminal=`NOT_APPLICABLE`，目标 observation=`Unavailable`，相应 Symbol fact 无候选／`NO_CANDIDATE`、`complete=false`；analyzer 保留 `ProviderAttempt.Completed` 与同一 `READ_FAILED` source，Symbol 的 `FactAttempt` 为 `UNAVAILABLE`，fact 仍无候选且不可用。对 `InitializedObject`，若缺失的是布局或 `_text` 依赖，StaticData 仍按已完成 analyzer 语义返回 source=`NOT_OPENED`、terminal=`NOT_APPLICABLE`，对象 fact 无候选／不完整。StaticData 自身的 I/O read 失败在 direct 下同为 `Completed` + `READ_FAILED` + 无对象候选，在 analyzer object 路径下为 StaticData `ProviderAttempt.Completed`、source=`READ_FAILED`，对象事实无候选／不完整。② **source contract 违约 (`COORDINATION,input.source_contract`) 或 scratch `RESOURCE` 失败发生在 Symbol**：direct 各返回同 stage 的 `Failed`、无 provider/source report 和无 fact result；analyzer 当前会把除 `CLEANUP`／`INTERNAL_INVARIANT` 外的 provider `Failed` 记为 `ProviderAttempt.Stopped(state=FAILED)`，随后外层仍可 `Completed(CombinedFactReport)`。该停止项没有 `ProviderReport`／source row，目标 Symbol fact 有 `FactAttempt.FAILED`、无候选且不可用（`FactState.FAILED`）；若请求对象，StaticData 对缺失 companion 返回 source=`NOT_OPENED`、terminal=`NOT_APPLICABLE`，对象 fact 是无候选／不完整。相同 `RESOURCE` 若发生在 StaticData direct 抽取则为无报告 `Failed(RESOURCE)`；analyzer 的对象专用串联路径直接传播此 `Failed`，没有 StaticData attempt、source 或最终 CombinedFactReport。③ **硬失败 (`CLEANUP`、`INTERNAL_INVARIANT`) 或协调器 worker/最终重建失败**：direct 返回具名 stage 的 `Failed`、不产 provider report；analyzer 不把它降格成 Stopped attempt，而返回无部分 `CombinedFactReport` 的 `Failed`，因此没有最终 attempts/sources/facts；StaticData 阶段不在失败的前序 provider 后启动。④ **取消**：direct 和 analyzer 均返回 `Cancelled`、不产报告／source/fact，调用内 worker 先收束再释放 lease/scratch，并保留 interrupt flag；若 cleanup 自身失败则 `CLEANUP` 优先。可捕获的 scratch 资源故障映 `RESOURCE`，不混同为来源 I/O 的 `READ_FAILED`；单对象越界仍是该对象的具名 `Unavailable` observation，而非整 provider 成功值。

**E4c 可验收门与 E4d 后继。** 用现有真实 A301SO boot 的公开 Java direct 三步（BTF、Symbol、dependency merge、`AndroidBootWithFacts` StaticData、final merge）和 analyzer 三 call 逐 query 比较值、候选顺序、support/evidence、来源转换步骤、source/provider/fact terminal、attempt 与 producer；对象字节/成员和 `init_cred` 相对 `_text` 地址另由登记的独立 BTF/raw-byte oracle 核对，而非由 analyzer 反算 expected。公开百万行端到端 oracle 必须是一个可执行的同核合成纵切片：生成含有效 ARM64 `AndroidBoot` 头与 embedded kallsyms 的 Image，分别构造 `count=1,000,000` 和 `count=1,000,001` 两档；两档都含 `_text`、唯一 `init_cred` 与 `_end`，完整逐行合法的 type+非空名、正确的 count/marker 相位、每 256 项 marker、256 个 ASCIZ token 与严格递增 u16 index、适用地址表及尾部对齐。raw-byte oracle 独立逐项核对全部记录、名称展开、地址、marker/token/index 几何和 Image 边界；header declared size 必须等于实际 Image 字节数，`_end−_text` 必须等于该长度，`init_cred−_text` 必须指向 Image 内实际保留的对象区，对象区不得覆盖 kallsyms 表。配对一份独立 synthetic raw BTF 字节来源；由同一 synthetic-build fixture specification 生成并记录其 SHA-256，使用公开 `KernelBtfConversions.fromRaw(btfSource,BtfTarget.AARCH64_LE)` 转换为 `BtfMaterial`，再经 BTF `Materials` provider 取得唯一 `struct cred` 布局（至少含一个可独立解码的标量成员）；caller 明确声明 boot Image 与 raw BTF 属于同一 synthetic kernel，库不认证同核。把已知对象字节按该布局写入上述 `init_cred` 地址。request 使用 `AnalysisRequest.withObjectDependencies` 请求 `InitializedObject("cred.initialized","init_cred","cred",policy)`；将上述 BTF `Materials`、Symbol `AndroidBoot`、StaticData `AndroidBootForAnalysis` 依序传给 public `KernelAnalyzer.analyze`；并运行等价 direct provider→dependency merge→StaticData→final merge 路径。期望事实由 fixture 生成器之外的 raw kallsyms/BTF/对象字节 oracle 给定；逐项断言布局和 Symbol companion、`init_cred` 地址、成员值／位置、候选与 evidence、source/provider/fact terminal、attempt ordinal、producer，以及 direct/analyzer 结构相等。为配对输入记录 boot 与 BTF 各自 SHA-256、fixture 规格/生成器 revision、library build identity、request/query revision。表在超过旧 compact quota 后仍须公开返回唯一完整结果，任何缺表、ambiguous、长度／几何错误或终态不符均使该格失败；这样同一用例同时验证 E3b 流式符号发现结果确实穿过 analyzer handoff 并到达 StaticData 对象值，而非只验证独立 Symbol 查询或用预填符号绕过 kallsyms。另以 E3b 已核验的 1,000,001／1,000,193-symbol raw/boot fixture 和独立 oracle 验 compact direct `symbols().extract` 的旧表界／旧界+1、双完整表歧义、坏地址与好表共存、无命中全图、gzip/LZ4、可构造的 >旧 source 上界、Symbol direct `extract` 的请求／候选／observation 旧界+1 公开结果；analyzer 的超旧 request 数量界待 E4d 全链闭合后再核对。不能合理构造的大小只记 `NOT_GOLDEN`，不虚构 PASS。按 direct/analyzer 双入口按上款矩阵核对 I/O、source contract、scratch RESOURCE、取消、cleanup 及主故障叠加 cleanup 的无部分报告、close/delete 次数和恢复调用；特别断言 Symbol 处的 `RESOURCE` 可使 analyzer 外层 `Completed` 但 Symbol/object fact 无候选且不可用，StaticData 自身 `RESOURCE` 则 direct/analyzer 均无最终报告；硬失败仍无部分报告。使用确定性事件/JDI，不加生产测试钩子或定时轮询。运行 API/engine/Android host、隔离 Java/Android consumer、publication metadata、API jdeps 与已有 GOLDEN，记录真实 tests/failures/errors/skipped；性能采样不作为门。**E4c 即使通过也不关闭 E4。** 现有 `TextSymbolParser`/`ElfSymbolParser` 的 compact direct `extract` 仍有 `EAGER_MAX_*`，BTF `BtfInput.Raw/Materials` compact `extract` 与 boot/Image/ELF/sysfs 显式转换仍经 `StandardLimits.btf` 的来源、type、string、临时字节、request/candidate/observation 等固定额度；这些属于 E4d 的独立 L 级路径收敛设计与适用门，须在实施前细化 caller、owner、oracle 和保留的格式边界、完成非作者审查及用户批准。Code 只有已由 E3c 覆盖的公开 `scanCode` 记录流，没有 Code provider `extract`/analyzer fact；不为 E4d 伪造此入口。E4 总门仅在 E4a、E4b、E4c、E4d 各自适用门及真实综合调用均通过后才可 `CLOSED`；E5 仍只负责不同规模真实 kernel 与 Android 峰值验收，不能承接 E4 未完成的生产容量改造。F、正式 Maven 发布、GhostLock 与设备结论保持各自门禁。

**E4c 独立设计审查定点结论（2026-12-03）。** `TERMINAL-01` 与 `ORACLE-02` 均 `CLOSED`；本轮定点审查阻断 0，待用户实施批准。生产实现与产品门禁仍为 `NOT_RUN`，不表示 E4c 已实施或验收通过。

**E4c 实施与本地验证（2026-12-03；最终非作者代码复核通过）。** 用户批准 E4c 后，AndroidBoot／Arm64Image compact Symbol `extract` 已复用 `SymbolImageAccess.useStreaming` 与 `EmbeddedKallsymsParser.walkTokenStreaming`；解析器逐行临时构造 `String`／`SymbolEntry` 并交给现有 collector，collector 仅留存请求命中的 exact／neighbor 项、必要的已验证 `_text` anchor 和证据，非命中项处理后丢弃，不驻留全表。source/request/candidate/observation 固定额度仅在此两种 Symbol 输入路径放宽，BTF 保留其限额；Boot/Image lease cleanup 优先语义为局部策略，默认 SourceReader 行为未改。scratch／分配 OOM 映为 `RESOURCE`，cleanup 硬失败仍优先。direct／analyzer 故障与取消矩阵已通过定向验收。

公开同核合成对象纵切片现分别覆盖 `count=1,000,000` 与 `count=1,000,001`：每档都以独立 kallsyms 几何、Boot 头、raw BTF v1 字段与对象字节 oracle 检查输入，并逐项比较 direct BTF→Symbol→merge→StaticData→final merge 与 public analyzer 的事实、attempt/source 和对象值。caller 声明 boot 与独立 raw BTF 属同一 synthetic kernel；对象 `cred.value` 均读得 `0x12345678`。新增 public direct `SymbolNeighbor(TEXT_RELATIVE)` 用例，以独立 ARM64 relative-image raw oracle 经 Arm64Image 与 AndroidBoot 两种入口验证 anchor、nearest、同址 tie aliases 和 DATA filter。

最终 JDK 21 本地适用门 exit 0：API 53/0 失败/0 错误/0 跳过，engine 240/0/0/12 跳过，Android host 23/0/0/0，isolated Android consumer 9/0/0/0；isolated Java consumer 编译、`verifyK2Contract`、publication metadata、`verifyApiJdeps`（仅 `java.base`）、源码边界、Android Debug/Release assemble 均通过。engine 跳过均为未提供的 AVD/proc、GKI ELF/DWARF、SDK／legacy LZ4、GhostLock profile 或真实冲突类可选输入，相关能力保持 `NOT_GOLDEN`／`NOT_RUN`。门禁用 `env JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home /bin/sh -c` 固定 Launcher 与 Gradle daemon 为 JDK21，再 `export` 下表中的 KSE_TEST_* 输入变量后执行 `./gradlew :api:test :engine:test :android:testDebugUnitTest :android:assembleDebug :android:assembleRelease verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`；所有命令均以 KSE 仓库根目录为 cwd。

| 实际 GOLDEN | 通过用例 | 输入路径与 SHA-256 |
|---|---|---|
| A301SO | `realA301ObjectDirectAndAnalyzerReturnSameFacts`、`realA301soBootRecoversEmbeddedTable` | `/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img` — `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027` |
| issue-301 5.10 | `real510BootMatchesAttachedKallsymsSnapshot` | `build/test-input/issue-301/boot.img` — `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438`; `build/test-input/issue-301-kallsyms.txt` — `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837` |
| Mondrian | `realMondrianBootMatchesLiveKallsymsSnapshot` | `build/test-input/mondrian-boot_b.img` — `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713`; `build/test-input/mondrian-proc-kallsyms.txt` — `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2` |
| AOSP GKI 6.6 | `realAospGki66RawAndGzipMatchSystemMap` | `build/test-input/aosp-gki66-12996908/kernel-6.6` — `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`; `kernel-6.6-gz` — `994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`; `System.map` — `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10` |

`SymbolProviderTest.kt` 修改 mtime 2026-12-03 23:07:30 EST，最终 engine XML mtime 23:12:34 EST，测试源先于本次结果。Gradle 输出中的编号 class/XML 冲突经 KSE `gradle clean` 清除；复核无编号测试源码或当前 build class/XML，`git diff --check` 通过。最终非作者代码复核判定阻断 0／重要 0／建议 0，故 E4c 本地适用门 `CLOSED`；E4d、E4 总门、E5、设备、正式发布、GhostLock 产品门仍未关闭。

**E4d1 Text／ELF Symbol compact 路径设计基线（2026-12-03；L 级作者设计）。** 本批细化上层 §0.5 E4 的其余 Symbol `extract` 输入，前置 E4c 本地适用门已 `CLOSED`，不重做 AndroidBoot／Arm64Image 内嵌表。真实 Java caller 用 `AnalysisRequest` 的 `FactQuery.SymbolLookup`／`SymbolNeighbor`，明确选择 `SymbolInput.SystemMap(source)`、`KallsymsText(source,declaredSpace)`、`ProcKallsyms(source)` 或 `Vmlinux(source)`，调用阻塞的 `KernelExtractors.symbols().extract(request,input)`；需要共同报告时传 `ProviderCall<>(KernelExtractors.symbols(),input)` 给 `KernelExtractors.analyzer().analyze(request,List.of(call))`。`Completed(report)` 只表示有终态报告；caller 还须检查 `SourceReport` 的 `READY/REDACTED/SYMBOL_ABSENT/READ_FAILED/...`、provider terminal、查询候选和 `usable()`，不能将零地址或被删减的 proc 值当作静态地址。多来源是否同核、输入快照及持久化身份仍由 caller 负责，库不附加摘要。现有四种输入的直接查询和真实 GOLDEN 测试只证明当时额度内的行为，不证明正常大小的 Text／ELF compact 路径已无任意拒绝。

**E4d1 基线与最小生产闭包。** 当前 `SymbolExtractionCoordinator` 对这四种输入仍用 `StandardLimits.btf.maxArtifactBytes=512 MiB`，Text 分支调用 `TextSymbolParser.walk(...,streaming=false)`，后者有 64 MiB 文本、1,000,000 record、4096-byte line 门；ELF 分支调用 `ElfSymbolParser.walk(...,streaming=false)`，后者有 65,536 section、1,000,000 symbol、64 MiB string table、4096-byte name 门。公开 `scanSymbols` 已使用同一 parser 的 `walkStreaming`，无需第二份 parser；本批在现有 direct coordinator 中改用它们及原有 `SymbolQueryCollector`、`SymbolEvidenceProvider`、`ReportMerger`，只保留请求命中的 exact/nearest/tie 和必要 `_text` anchor，仍对整份来源做格式及歧义核验。`TEXT_RELATIVE` neighbor 若需预先取得 anchor，允许在同一固定视图 lease 内确定性重扫，第二遍结束前不承诺候选有效；不得用按 query 逐次公开 scan 后拼报告来替代同一 provider attempt。Text/ELF 路径的 `RequestValidator`、`SymbolEvidenceProvider`、`ReportMerger.finish` 仍消费 `StandardLimits.btf` 的 facts/probes、candidate/observation、support/depth 等任意额度；沿 E4c 已有 `limitsFor` 局部策略将本路径可达的这些数量门收敛为实际 Java `List`/`int` 可表示、checked-long 计数和可用资源，不改 BTF 路径的额度。保留 Text 语法、UTF-8、16 hex 位地址、声明的地址空间、proc redaction、零地址、absolute/percpu、过滤、别名/同址 tie、ELF64/AArch64/endianness、section 范围、普通 `.symtab` 与 unsupported extended symbol-index 分类。ELF extended section count 是格式可表达值，65,536 不是格式上界；`ByteChunk.MAX_BYTES` 仅限制一次读取。单条文本行／符号名若超过 Java 单个 `String`/array 可表示或实际可分配范围，及 checked range 溢出，给具名资源／表示失败，不以另一任意阈值或静默截断代替。公共 Java 签名、`FactReport` 类型、Maven 身份、caller-owned serialization、Code、JNI 均不变；0.x release note 记录旧固定拒绝语义的变化。

**E4d1 终态、owner 与可执行验收。** 一次阻塞调用只拥有本次打开的 `ArtifactSource.ReadLease`、解析当前行/名称缓冲及请求命中记录；同一 source 对象在 analyzer 内仍串行，跨调用无存活 worker、session 或 mapping。本路径沿 `SourceReader.use` 的本地策略明确启用 cleanup failure 优先，不改变其它 provider 的默认 owner；来源读失败是 `Completed(report)` 且 source=`READ_FAILED`、无可用候选；格式损坏、无表、redacted 与歧义维持各自 source/provider/fact 终态；source contract 违约是无报告 `Failed(COORDINATION,input.source_contract)`，可恢复分配失败是无报告 `Failed(RESOURCE,resource.allocation_failed)`，取消为保留 interrupt flag 的 `Cancelled`，关闭失败优先无报告 `Failed(CLEANUP)`。已找到的候选在整份 Text／ELF 来源最终核验前不能被提交；报告只在 close 成功且尝试账本闭合后交付。测试用独立编码的 System.map/kallsyms/proc 文本与 ELF64 bytes/section/symbol/string oracle，逐项覆盖 0/1、上述每个旧界与旧界+1（>512 MiB 来源用按读取区间生成合法字节的虚拟 `ArtifactSource`，另用较小实体文件核对同一语义；若某格式几何不可构造则列出证明并记 `NOT_GOLDEN`）、长行/名称、ELF extended count、重复/冲突、_text 缺失或歧义、TEXT_RELATIVE 最近邻与同址别名、DATA/FUNCTION 过滤、absolute/percpu、零地址及 proc 全零 redaction；expected 值/位置来自原始 bytes 和手写表，不调用被测 scan 计算。每一来源经 public direct `extract` 与单 call analyzer 比较查询值、候选/证据顺序、source/provider/fact terminal、attempt ordinal 和 producer；实际可得的 System.map、saved kallsyms、GKI ELF 与 proc 快照按绝对路径、SHA-256、library version 和 request 记 GOLDEN，缺输入记 `NOT_RUN`。故障矩阵逐 direct/analyzer 核对 open/read/contract、循环中断、分配与 close，及主故障叠加 close 的优先级、无部分 report、lease close 恰一次和恢复调用；确定性事件/JDI，不加生产测试钩子或计时轮询。最终按改动面运行 API/engine/Android host、隔离 Java/Android Maven consumer、publication metadata、API jdeps／源码边界及既有 GOLDEN，记录命令、exit 与 tests/failures/errors/skipped；不新增性能门。E4d1 只关闭这四种 Symbol compact 路径；BTF `from*`／`extract(Raw/Materials)` 及多 provider analyzer 同请求的旧额度须由 E4d2 独立 L 级设计和适用门关闭，E4 总门、E5、F、设备与正式发布均不由本批提前关闭。

**E4d1 独立设计审查（2026-12-03；状态补录）。** 非作者 design-critic 对本设计给出阻断 0／重要 0／建议 1，结论为可进入本批实施批准 gate；该结论不批准生产或宣称门禁通过。建议在实施时把 `_text` anchor 从 `HashSet`／全部 named 候选收敛为“唯一值＋冲突标志”，用大量互异 `_text` 的有效输入验证驻留、冲突与不可用终态；这是实施优化建议，若改变证据或失败合同须定点复审。本段只记录当时设计审查结论，不代表生产授权；后续实施状态见下一节。

**E4d1 实施与本地验证（2026-12-04；非作者最终源码／测试复核阻断 0／重要 0／建议 0；本地适用门 `CLOSED`）。** 用户已批准并按上述设计实施：Text/SystemMap/KallsymsText/ProcKallsyms 与 ELF/Vmlinux compact `symbols().extract` 复用 streaming parser，局部收敛该路径的固定来源、request/report/candidate/observation 配额；保留现有公开 API、终态与 lease owner，`_text` 仅保留唯一 anchor 与冲突标志。作者自检确认请求值由独立文本/ELF bytes oracle 校验、完整输入在报告提交前扫描完毕、cleanup hard failure 在本路径优先、BTF 默认额度及 E4d2 未触及；未改变 Maven/API ABI，本次 release note 已记录旧拒绝边界移除，组件/module 拓扑不变，仓库没有对应全局 UML 文件。故障矩阵和旧界/旧界+1 public direct/analyzer 定向门已通过。

JDK 21 本地门按阶段完成：`:api:test :engine:test :android:testDebugUnitTest :android:assembleDebug :android:assembleRelease verifyApiJdeps` 相关任务通过；全套 XML 为 API 53/0/0/0、engine 258/0/0/32、Android host 23/0/0/0（依次为 tests/failures/errors/skipped）。该次 engine XML 来自未注入 `KSE_TEST_*` 的 `verifyK2Contract`／剩余门阶段，32 项保持 skipped，不据此宣称真实输入通过。随后 env-enabled 公开定向命令 `:engine:test --tests ...` exit 0，10/0/0/0：E4d1 五项 `SymbolRecordQueryTest`（GKI System.map、GKI ELF/vmlinux、issue-301 saved kallsyms、Pixel 5 proc、Mondrian proc）各实际 PASS；四项既有 GOLDEN（A301SO boot、issue-301 boot+snapshot、Mondrian boot+snapshot、AOSP GKI raw/gzip+System.map）各实际 PASS；`KernelAnalyzerTest.realA301ObjectDirectAndAnalyzerReturnSameFacts` 实际 PASS。实际五项输入及 SHA-256：`build/test-input/aosp-gki66-12996908/System.map` `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`；`build/test-input/gki-android15-6.6-2024-08-r7-vmlinux` `7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b`；`build/test-input/issue-301-kallsyms.txt` `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；`build/test-input/pixel5-proc-kallsyms.txt` `31848417b865f8cea0569294205ec49d8496724d59e08d04632f0c5792d00616`；`build/test-input/mondrian-proc-kallsyms.txt` `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`。四组 GOLDEN 指纹：A301SO boot `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；issue-301 boot/snapshot `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438` / `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；Mondrian boot/snapshot `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713` / `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`；GKI raw/gzip/System.map `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9` / `994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71` / `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`。

编号生成物干扰已按 KSE 规则在本仓库已确认的 ignored build/output 子树内逐路径删除 10,022 个普通文件，保留 `build/test-input`、源码与未编号文件；之后 `verifyK2Contract` exit 0（含 K1 contract 与 Android debug test-assemble/dex），`verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps` exit 0，isolated Android consumer XML 为 9/0/0/0，`testDebugUnitTest` 与 assemble 成功，API jdeps 仅 `java.base`。编号文件复扫为 0，`git diff --check` 通过。此前第一次 engine suite 暴露的三项旧配额预期已按新合同更新并定向通过；Gradle `:android:clean` 因锁定 Capstone source 不可用而失败，未用其结果；随后仅用 `:api:clean :engine:clean` 并精确清理确认过的编号 build copies，K2/D8 门通过。原单调用全门未获得整体 exit 0：清理前该调用在 K2 的 D8 transform 被编号生成副本阻断；清理后改为分段续门并分别取得上述 exit 0，不能合并表述为一个成功的单调用全门。上述本地证据不关闭 E4d2、E4 总门、E5、设备、正式发布或 GhostLock 产品门；它们仍 OPEN／`NOT_RUN`。

**E4d2 BTF compact、显式转换与全 analyzer 请求收口（2026-12-03；L 级作者设计；非作者设计审查与用户实施批准已完成；最终代码复核阻断 0／重要 0／建议 0，E4d2 本地适用门 CLOSED）。** 本批细化 §0.5 E4 的最后一组未闭合路径，E4d1 的设计审查不授权本批实施。真实 caller 已有三类阻塞 Java 用法：直接 `KernelExtractors.btf().extract(request,new BtfInput.Raw(source,target))`；先用 `KernelBtfConversions.fromRaw/fromSysfsVmlinux/fromAndroidBoot/fromArm64Image/fromVmlinux(source,target)` 显式取得 `BtfMaterial`，再以 `BtfInput.Materials(List<BtfMaterial>)` 调同一 provider；或将已选择的 BTF、Symbol、StaticData `ProviderCall` 交给 `KernelExtractors.analyzer().analyze(request,calls)`，其中 `InitializedObject` 用 `AnalysisRequest.withObjectDependencies` 公开布局及符号 companion。返回的 conversion `Completed(material)` 必须再检查 material 的 `state/format/steps`，extraction `Completed(report)` 必须再检查候选、来源、provider/fact 终态及 `usable()`；库不验证不同来源同核，也不生成输入摘要。现有 E1/E2 `scan(Raw)`／`scanFrom*` 流式记录路径保留供不需要完整 BTF 表/报告的 caller；`scan(Materials)` 的 eager 重放随本批 compact 报告上限收敛，但不冒充直接来源流。Code 仍无 BTF/Code 共同 fact 入口。

**E4d2 基线、表示界和唯一读取核心。** `BtfData.copyOf(ByteBuffer)` 目前公开 `MAX_BYTES=134,217,728`，`ArtifactResolver.convert`、`ElfBtfLocator.locate` 也以该值拒绝 BTF 表；这是任意 128 MiB 门。完整 `BtfData` 的 `ByteBuffer.remaining()/size()` 是 `int`，超过其可表示容量不能经现有 `BtfMaterial` 公共对象返回；本批将 `MAX_BYTES` 的公开含义收敛为 Java `int` 表示上界（保留字段以免删除已发布名称），`copyOf` 对任何非空、可表示且实际可分配的窗口尝试复制，实际分配失败不伪称格式损坏；0.x release note 明示常量语义及旧固定拒绝变化。`ByteChunk.MAX_BYTES` 只限单次读取。当前 `ExtractionCoordinator.convert` 先以 512 MiB root source 拒绝；旧 `ArtifactResolver.convert` 对 gzip/LZ4 物化整 Image、对 ELF 构造 section/name 表，另有 128 MiB decoded Image、1 MiB gzip header/padding、65,536 ELF section、1 MiB section-name table、512 MiB temporary、1,000,000 BTF discovery signature 等路径限额。E4d2 让五条 `from*` 复用 E2a `ArtifactResolver.streamBtf` 的同一来源格式识别、boot/Image/ELF/sysfs 转换、分块解压与 BTF 唯一发现；把它的内部 BTF table view 仅在这条 compact 路径复制为最终 `BtfData`，raw BTF 由同一 `inspectBtfCandidate` 语义接入，不新建第二 parser 或公开 session。根来源、压缩后 Image、ELF 节表/名称和候选搜索由真实长度、BTF/ELF/u32 字段、checked-long 范围、有限本次 scratch 与实际资源界定；最终 BTF 表由 `ByteBuffer`/Java 对象表示和实际分配界定。ELF extended section count 可超过 65,536，不能误作 u16 上限；gzip ISIZE 是模 2^32 校验，不是总量额度；legacy LZ4 单块格式长度与 8 MiB 工作块保留，不限制块总数。`BtfMaterial.conversionSteps` 和 `SourceReport.conversionSteps` 目前各有 16 项硬门；BTF provider 会原样把 material 的 steps 传给 SourceReport，故本批须同步移除两处任意条数门，只保留非 null、不可变副本和每步结构校验。库内五种转换仍只生成实际发生的有限步骤，不用人为条数拒绝 caller 构造的合法 material。

**E4d2 converter 缓冲差异（2026-12-04；L 级定点设计；非作者复审阻断 0，用户本轮已批准实施；已按设计实现，最终代码复核阻断 0／重要 0／建议 0，E4d2 本地适用门 CLOSED）。** 现有 `streamBtf` 的 `onTable` 只给 `BoundedReader(size: Long, readFully(offset: Long, length: Int): ByteChunk)`；`ScratchImage` 是本次调用的分块读取磁盘 scratch。公开 `BtfData.copyOf(ByteBuffer)` 总会分配并复制完整堆表；先把 table view 收到 heap `ByteBuffer`／`ByteArray` 再调用它会同时驻留两份全表。最小单堆表接线是在 `:api` 的同一个 `io.github.nickji2019.kernelsymbolextractor.api` Java package 增加 public、仅供 engine 内部使用的 `BtfDataFillBridge`，其 `public static BtfData copyFrom(int length, ChunkReader reader)` 接受 nested `public @FunctionalInterface ChunkReader`，唯一方法为 `ByteChunk readFully(long offset, int length)`；`BtfData` 增加仅同包可见的同步填充工厂。工厂检查非零 `int` 长度，只调用一次 `ByteBuffer.allocate(length)`，按 checked offset 与每块 `1..ByteChunk.MAX_BYTES` 读取并核对块长度，复制进最终 owned buffer，全部成功才 `flip` 并构造只读 `BtfData`。callback 无法接触 mutable buffer，异常／取消不交付半成品。原公开 `copyOf(ByteBuffer)` 的复制与不可变合同保持，`MAX_BYTES` 仅按本批已定 Java 表示界修订。Java 的 package-private 方法不能从 `api.internal` 子包调用，不能将该包名与此接线同时写成可行；这个同包 public bridge 是新增可见字节码，但不是普通 caller 的新转换入口，也没有公开 session、回调注册或异步行为。

`ArtifactResolver.streamBtf` 在 `onTable` 中先用 checked size 判定 `1..Integer.MAX_VALUE`，越界沿本批原定 `LIMIT_EXCEEDED`，可表示时同步调用 bridge 并以既有 table view 的 `readFully` 供块；bridge 不重开来源、不保存 callback／source identity／scratch 引用。填充完才退出 table view，随后关闭删除 scratch，最后由 `SourceReader.use` 关闭 lease；返回的 material 只持有最终 owned heap。每块前后经本次 checkpoint 检查中断并保留 flag；来源短读／I/O 与 contract 错误沿既定 `READ_FAILED`／`Failed(COORDINATION,input.source_contract)`，可恢复分配失败无 material 且为 `Failed(RESOURCE,resource.allocation_failed)`，scratch 故障为 `Failed(RESOURCE,resource.scratch_failed)`，scratch 删除或 lease close 失败优先 `Failed(CLEANUP)`。测试以独立 BTF v1 oracle 和稳定按区间供字节的 source，覆盖旧 128 MiB 与 128 MiB+1 有效表，经 public `copyOf`、`fromRaw`、至少一个 embedded `from*` 及后续 `extract(Raw/Materials)` 核对完整 bytes、size、steps、事实与终态；故障矩阵定点注入 read/contract/interrupt/可恢复 OOM 及叠加 cleanup，核对无半成品、close/delete 恰一次和恢复调用。同一 `ArtifactSource` 对象经 Raw BTF 与其它 provider call 的 identity 分组、串行 lease 和 attempt 顺序仍按原 E4d2 验收。新增桥的公开字节码须核 API surface、`:api` jdeps 仅 `java.base`、隔离 Java／Android Maven consumer 和 publication metadata，并写 0.x release note。此方案把完整 BTF 堆驻留从约两份降到一份加分块缓冲；若只用原 `copyOf`，须如实接受约双表 heap 峰值与 OOM 风险。新增 public bridge 和填充边界的非作者定点设计复审阻断 0，用户已批准实施；实现与最终代码复核阻断 0／重要 0／建议 0 的状态见下方记录。

**Converter bridge 独立设计审查结论（2026-12-04；状态补录）。** 非作者定点复审阻断 0；用户已批准实施。实施后已核对新增 public API 的文档、异常、长度、chunk 和 copy 合同；public bridge 字节码可由外部 caller 调用，API surface、隔离 Java／Android consumer、publication metadata 和 API `jdeps` 已纳入本批适用门。最终代码复核已确认阻断 0／重要 0／建议 0，E4d2 本地适用门 CLOSED；E4 总门及后续门状态见当前边界。

**E4d2 compact provider 与综合入口。** `extract(Raw)` 仍是“选定来源转换为本次持有的 BTF table→`Materials` 同一解析/投影”的路径；`extract(Materials)` 不自动打开原来源，只解析 caller 已持有的 immutable 表。`ExtractionCoordinator.extractBtf` 的 32 materials、512 MiB 累计表，以及 `BtfIndex.parse(...,streaming=false)` 的 1,000,000 type、128 MiB string、64 nesting、按 type 估算 temporary 字节，`BtfEvidenceProvider` 的 candidate/observation、`RequestValidator`／`ReportMerger` 的 facts/probes/dependency/support/diagnostic 等任意数量门，改按实际 finite materials/queries、BTF u32 type/string 长度、每条记录最小字节数、cycle 检查、Java `List`/`int` 可表示性、checked-long 汇总和可用内存处理；完整 `FactReport` 会驻留实际候选和证据，不能承诺无限报告。沿现有 `BtfByteReader.Memory` 与 `BtfIndex` 的同一语义核心实现，不把 `scanQueries` 的浅层 layout 事件伪装成完整 `StructLayoutValue`；深布局构造沿 E4b 的迭代对象图，完整对象不可分配时 typed RESOURCE 而非截断。`StandardLimits.btf` 的 parser 专用旧值不再经 `EngineBridge.extractBtf/extractRawBtf/convertBtf` 传到此路径；`EngineBridge.extractStaticData` 及 `StaticDataExtractionCoordinator` 仍以它验证同一 analyzer request 并在 `ReportMerger.finish` 使用旧计数，故本批还须将 StaticData 的 request/report 数量策略收敛，保持 E4b 已验的 Image 局部读取与对象解码不变。仅为当前实际读取路径使用一处内部表示/资源边界策略，不把修改本身扩散到已关闭的 Symbol/Code scan。`KernelAnalyzer` 当前 `sourceOf` 识别 Symbol、StaticData、Code Image 的 source，但遗漏 `BtfInput.Raw`；E4d2 目标是增加 `BtfInput.Raw.source()` 并继续用 identity 分组，使同一 `ArtifactSource` 对象的 Raw BTF 与另一 source-bearing provider call 串行、独立 source identity 的组仍可并行。`BtfInput.Materials` 只带不可变 material 列表、不持有原 ArtifactSource identity，不能按转换来源信息猜测或重建 source 分组。验收用同一个可追踪 ArtifactSource 实例构造 public Raw BTF call 与 Symbol/StaticData call，request 同时包含各 provider 可处理 query；断言 open/close 事件严格按 call 顺序组成 `open,close,open,close`、`maxActiveLease=1`、每个 lease 只关闭一次，并断言 attempt ordinal 保持 caller 顺序。只为当前实际读取路径使用一处内部表示/资源边界策略，不把修改本身扩散到已关闭的 Symbol/Code scan。相同 request 穿过 BTF、Symbol、StaticData 和共同 `CandidateProjection` 后，不得由任一旧 provider/request/report 数量门拒绝可表示的输入。只在现有 direct 路径可证明旧门残留时定点改 `StandardLimits`/validator/merger 与错误分类，不新建 analyzer、事实 authority 或公共异步 API。

**E4d2 终态、owner 与独立验收。** `from*` 每次调用只拥有一个 source lease，压缩 Image 使用本次私有 scratch；先结束 table reader/复制，再关闭并删除 scratch、最后关闭 lease，返回的 `BtfData` 是自有字节且不引用已关闭资源。`extract(Materials)` 仅持有本次索引/报告对象，caller 继续拥有提交的 material。格式错、BTF 缺失、target mismatch、冲突与短读分别保留具名 material/source 状态；BTF table 长度超过 `ByteBuffer`/Java `int` 表示界时 `from*` 返回 `Completed(material)` 且 `state=LIMIT_EXCEEDED`、无 `BtfData`，`extract(Raw)` 形成同一来源状态的 `Completed(report)` 且无可用候选，不能伪造 `READY` 或当作 malformed；来源 I/O 读失败为 `Completed(material/report)` 中的 `READ_FAILED` 且无可用候选，source contract 违约为无报告 `Failed(COORDINATION,input.source_contract)`。可恢复的 table/scratch/index/report 分配失败为无部分结果 `Failed(RESOURCE,resource.allocation_failed/resource.scratch_failed)`，中断为 `Cancelled` 并保留 flag，cleanup 失败优先 `Failed(CLEANUP)`；公共 `BtfData.copyOf` 构造器不能保证将进程级 OOM 转成 typed outcome，阻塞入口应对可恢复失败做最小分类。测试从 public `BtfData.copyOf`、五条 `from*`、`btf().extract(Raw/Materials)`、`btf().scan(Materials)`、`KernelExtractors.merge` 和多 call `analyzer` 逐入口验 0/1/旧界/旧界+1：独立 BTF v1 bytes/type/string/layout oracle 证明 128 MiB+1 的有效表、1,000,001 type、65 层有效链、33 materials、257 同名有效候选及 65,537 observations；observation +1 必须由 **一份 READY `BtfMaterial` 与 65,537 个唯一 layout query keys** 产生，每个 key 独立对应一个 observation/candidate，以同时超过旧 fact 和 observation 门，不能拆成 65,537 个 material。另以按区间生成合法字节的稳定虚拟来源验证 >512 MiB root/decoded Image、ELF 65,537 sections 与 >1 MiB section names、gzip header/padding 越旧界；无法在当前完整 Java 对象模型表示的 >`int` BTF 表只检验公开 scan 可交付且 compact 以具名表示/资源失败结束，不伪造 `BtfMaterial READY`。BTF Image discovery 再以独立 oracle 构造并逐项核验 **1,000,001 个 false-positive BTF magic signatures 后紧接一份有效 raw BTF 表**：使用有效 ARM64 Image 头，经 public `KernelBtfConversions.fromArm64Image` 搜索；每个 false positive 的 version 为支持值，但 type/string offsets 均为 u32 最大值且大于其剩余可读范围，从而由 header-range 检查独立判为 `Noise`；末尾有效表的 header、type/string 区间、字符串和 expected layout/value 由 raw-byte oracle 检查。oracle 逐个核对假签名偏移/字段及尾部 valid BTF bytes，并断言材料保留尾表精确 source offset 与 `IMAGE_BTF_SLICE` 步骤；单有被测 `Completed` 不算通过。17 步 provenance 闭包用一个带 17 个结构有效 `ArtifactConversionStep` 的有效 `BtfMaterial`，将同一 material 经 `BtfInput.Materials` 依次送入 public `btf().extract`、`KernelExtractors.merge`、`KernelAnalyzer.analyze` 与 `btf().scan`；逐路径断言 `ProviderFactReport/SourceReport` 或 `KernelRecord.SourceEnd` 的 steps 与输入 17 项完全相等、顺序保持，同时验证 steps 与 observations 非空、不可变复制，输入 list 之后修改不影响 material/report，传入 null list/step 仍拒绝。再以同一超旧 request 经 public BTF、Symbol、StaticData direct→merge 与 analyzer 对拍查询值、候选、support/evidence、来源转换步骤、attempt、producer 和 terminal；独立 oracle 给 expected，不以被测 scan 反算。故障/取消矩阵覆盖 open/read/contract、scratch create/write/read/space/delete、BtfData/index/report 分配、主故障叠加 cleanup、前一对象成功后读错、重入及同 source lease 串行，核对 close/delete 次数和没有部分报告；用确定性 seam/JDI，不加生产钩子或计时轮询。真实 A301SO boot、GKI ELF/raw BTF、SDK Image 和可得 sysfs BTF 按绝对输入路径、SHA-256、library build identity、request 及完整 terminal 复跑；原厂 LZ4、真实设备缺输入仍 `NOT_RUN`。运行 API/engine/Android host、隔离 Java/Android consumer、publication metadata、API jdeps/边界门并记 tests/failures/errors/skipped；不设 CPU/RSS/耗时 gate。只有 E4d1、E4d2 各自适用门及真实全链门均通过才可关闭 E4；E5 只做不同规模真实 kernel 和 Android 峰值验证，F/设备/发布/产品门另行取证。

**E4d2 独立设计审查结论（2026-12-03；状态补录）。** 原非作者 critic 定点复审确认 `SAME-SOURCE-01` 与 `STEPS-02` 均 CLOSED，最终阻断 0／重要 0／建议 0；E4d2 设计审查已通过。用户本轮已明确批准 E4d2 实施；实现与本地适用门状态见下方记录。E4d1 既有审查状态保持不变；E4 总门、E5、F、设备与正式发布仍 OPEN／`NOT_RUN`。

**E4d2 实施与本地验证记录（2026-12-04；最终代码复核阻断 0／重要 0／建议 0，本地适用门 CLOSED）。** 按用户已批准范围完成：BTF `MAX_BYTES` 改为 Java `int` 表示上界；同包 public `BtfDataFillBridge` 对 table view 分块复制为唯一 owned 表；五条 `from*` 统一走 streaming discovery；Raw source identity 纳入 analyzer 分组；materials、facts/report 与 observation/candidate 计数按 checked `Long`、各实际 Java List 的 `int` 表示界和实际分配分类；BTF compact request 使用 representation/resource limits；BTF 材料与报告 16-step 限额移除；Materials 的 OOM 外层按 `RESOURCE` 映射，cleanup hard failure 优先。新增／更新的 public direct、extract、merge/analyzer/scan、独立 BTF v1 bytes/type/string/layout oracle、128 MiB+1 全字节摘要、BTF `Integer.MAX_VALUE+1` 表示边界、65,537 ELF sections 与超 1 MiB section-name、BE enum/type 与错端序 `BTF_CORRUPT`、source/fault/cleanup 测试均纳入当前 engine suite；表达式 4,096/64 内部防护保留，因没有内置 typed BTF/StaticData public 路径生成 `DerivedExpression`，不为不可达入口造 public oracle。作者自检核对五个 source route 共用唯一 parser/discovery，returned BtfData 不引用已关闭 scratch/lease；Raw conversion 的 cleanup、RESOURCE 和 contract 语义按 public fault cases 检查；SourceReader 的全局其它 provider close 策略未改变。

JDK 21 全门命令为 `env JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home PATH=/Library/Java/VirtualMachines/jdk-21.jdk/Contents/Home/bin:/usr/bin:/bin:/usr/sbin:/sbin KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img KSE_TEST_ELF_VMLINUX=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/gki-android15-6.6-2024-08-r7-vmlinux ./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps :android:assembleDebug :android:assembleRelease`，最终 exit 0，Gradle 141 tasks（34 executed、107 up-to-date）；API XML 55/0/0/0，engine 272/0/0/16，Android host 23/0/0/0，isolated Android consumer XML 9/0/0/0。A301 boot 输入 47,517,696 bytes，SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；GKI ELF 输入 173,513,248 bytes，SHA-256 `7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b`。A301 direct/analyzer InitializedObject 对拍、boot/raw BTF、Symbol 与 Android host 实测均未 skip；GKI raw BTF/DWARF、ELF/NM、container 与 Symbol ELF 实测均未 skip。engine 16 skip 是未提供 System.map、其它 kernel/GKI、AVD/proc/sysfs BTF、SDK／原厂压缩样本或设备输入；其中 `realGkiSystemMapMatchesDirectAnalyzerAndRawLines` 是 `NOT_RUN`，不记 PASS。首次总门 exit 1（engine 272 项中 4 fail、16 skip）：一项 Long observation 旧值断言、两项 gzip/LZ4 旧 1 MiB padding 限额预期、一项合法超 1 MiB gzip name header 预期，均按本批已批准表示/无任意 header-padding 限额合同修正；gzip target mismatch 未携带已完成解压 step 的终态报告缺陷也已修正。受影响 23 项定向门通过；第二次全门 exit 0，失败／错误均 0。首次尝试曾遇 `JAVA_HOME invalid`，经 JDK 21 `java_home`、安装路径与 `gradlew --version` 核验后重启；该环境错误未进入产品任务。此轮按用户授权从忽略的 `api/build`、`engine/build`、`android/build` 精确删除编号普通生成副本 2,132 个（分别 1,270、860、2；`.cxx` 0），不触及 `build/test-input`、源码或未编号 peer；完成后复扫均为 0。`verifyK2Contract`、隔离 consumer、publication metadata、API `jdeps`（仅 `java.base`）、Android debug/release assemble 均在成功全门中执行；`git diff --check` 通过。非作者最终代码复核阻断 0／重要 0／建议 0，E4d2 本地适用门 CLOSED；E4 总门、E5、F、设备、正式发布与 GhostLock 产品门仍 OPEN／`NOT_RUN`。

**E4 本地总门真实输入重跑记录（2026-12-04；非作者证据独立复核阻断 0／重要 0／建议 1；唯一建议按 critic 明确意见关闭，E4 本地总门 CLOSED）。** 对当前代码在 JDK 21.0.11 下执行本批完整任务集合；最后有效命令是在同一 shell 获取 `JAVA_HOME="$(/usr/libexec/java_home -v 21)"`、将其 `bin` 前置 `PATH`、导出下列输入变量后运行，且追加 `--rerun-tasks` 强制真实执行测试：

```sh
./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps :android:assembleDebug :android:assembleRelease --rerun-tasks
```

命令 exit 0，Gradle 141/141 tasks executed。JUnit XML：API 55/0/0/0，engine 272/0/0/1，Android host 23/0/0/0，isolated Android consumer 9/0/0/0；失败与错误均为 0。K2/K1 contract、隔离 Java/Android consumers、publication metadata、API `jdeps`（仅 `java.base`）及 Android debug/release assemble 均在同一命令通过。engine 唯一 skip 是 `A301SoFullGhostLockParityTest.completeRealBootProjectionMustEqualProductionProfile`，因本次没有提供 `KSE_GHOSTLOCK_PROFILE`；记 `NOT_RUN`，不算通过，也不关闭 GhostLock 门。首次仅注入 env 的命令虽 exit 0，但三个测试任务为 `UP-TO-DATE`，未执行真实输入，不能作验收证据；此后同一输入的强制重跑才作为本记录依据。另有间歇 Gradle wrapper `JAVA_HOME invalid` preflight，两次均未启动任何任务；核对 `java_home -v21`、可执行 JDK、`java -version` 和 `gradlew --version` 后，以同 shell 导出路径启动成功。这些 preflight 及 up-to-date 结果均不记作产品门 PASS。

本次实际注入输入及 SHA-256：A301SO `boot.img` `/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img` `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；issue-301 5.10 `build/test-input/issue-301/boot.img` `d27e101a8f4ac1808399fa21f5a4fd31e2aa74ea3b4c037eeae38a6543635438` 与 `issue-301-kallsyms.txt` `f472f9b83dab30f5fedf83df813018ddd5975b6f7467b551ad8f79e0e5851837`；AOSP GKI 6.6 `aosp-gki66-12996908/System.map` `4363df902a7af6c2ff4a6c9e5431f289a6049d5e845e1e97d029271786907f10`、`kernel-6.6` `ab8c4114a9f2dddf811ca3fb0b56ff006ef212bdf2dfed1b1559699f5406bce9`、`kernel-6.6-gz` `994b3aeb16185a45d59219eae4e7de945d420f788882b98ff77ea1ac2e731d71`；GKI ELF `build/test-input/gki-android15-6.6-2024-08-r7-vmlinux` `7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b`；Mondrian `mondrian-boot_b.img` `9448f9d78460a07a2be3abb71786c75178c2c78a7fb394e3beb8d91fe26a1713` 与 `mondrian-proc-kallsyms.txt` `624aba99c83eb111577220ec7d99bfda075385d8de38764da95b576294c9adf2`；Pixel 5 `pixel5-proc-kallsyms.txt` `31848417b865f8cea0569294205ec49d8496724d59e08d04632f0c5792d00616`、`pixel5-image.raw` `a96d650611b72ec7e2b0b8bb3c2e4fc04e0fa670aaaadd419b763928b0383035`、`pixel5-image.lz4`（测试侧再编码 legacy LZ4）`feadc1b26179863a8bffb48b4966051e0f50e951b3984c6a0bb4cc1ef3165db3`、`pixel5-live-vmlinux.btf` `757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022`；Android 33 `google_apis/arm64-v8a/kernel-ranchu` gzip `251891dabb9155fcd2dc5ffc01f96fc442414ed77b53f64e2e7d457bdcb7a374`；Android 35 `google_apis_playstore/arm64-v8a/kernel-ranchu` 6.6 gzip `a9dda2ae115395ea352bca2201294b4df0020a7f425cbfae879ee66a03a8f19f`。已核测试中声明的格式、大小、端序、BTF 偏移／长度与这些输入身份匹配；上述 paths 分别用于 `KSE_TEST_BOOT_IMAGE`、`KSE_TEST_510_*`、`KSE_TEST_GKI_SYSTEM_MAP`、`KSE_TEST_AOSP_GKI66_DIR`、`KSE_TEST_ELF_VMLINUX`、`KSE_TEST_MONDRIAN_*`、`KSE_TEST_PROC_KALLSYMS`、`KSE_TEST_RAW_ARM64_IMAGE`、`KSE_TEST_GZIP_IMAGE`、`KSE_TEST_GZIP_66_IMAGE`、`KSE_TEST_LZ4_LEGACY_IMAGE`、`KSE_TEST_LIVE_BTF_FILE`。

实际未 skip 的关键 testcase 包含 `KernelAnalyzerTest.realA301ObjectDirectAndAnalyzerReturnSameFacts`（事实、attempt、source parity）、`realA301PartialObjectKeepsOtherObjectComplete`、`real510WithoutBtfKeepsSymbolAndDoesNotOpenImage`；`BtfEvidenceProviderTest.realA301soBootFourFieldsAndRawSlice`、`realGkiRawBtfMatchesDwarf`、`realAvdLiveSysfsBtfUsesDeclaredSourceRoute`、`realAvdGzipAndReencodedLegacyLz4MatchRawImageAndLiveBtf`；`BtfScanTest.realRawBtfScansMatchCompactProviderValues` 与 `BtfContainerScanTest.realA301SoBootMatchesRawSliceWhenAvailable`／`realGkiElfAndPixelSysfsBtfScanWhenAvailable`；`SymbolRecordQueryTest.realGkiSystemMapMatchesDirectAnalyzerAndRawLines`、`realGkiElfMatchesDirectAnalyzerAndNmOracle`、`realIssue301SavedKallsymsMatchesDirectAnalyzerAndRawLines`、`realMondrianProcMatchesDirectAnalyzerAndRawLines`、`realPixel5ProcMatchesDirectAnalyzerAndRawLines`；`SymbolProviderTest.realAospGki66RawAndGzipMatchSystemMap`、`real510BootMatchesAttachedKallsymsSnapshot`、`realMondrianBootMatchesLiveKallsymsSnapshot`、`realProcKallsymsSnapshotStreamsRawInitTask`、`realSdkImagesClassifyEmbeddedSymbols`、`sdkRawAndReencodedLegacyLz4ScanSameSymbolRecord`；Android host `realA301soBootProducesBtfAndSymbolCandidates` 与 `realA301soReturnsLayoutSymbolAndInitializedObject`。当前生成输出中的编号副本在执行前后均为 0，未清理或改动 `build/test-input`；最终 `git diff --check` 通过。证据状态为：d1/d2 本地门及 E4 全真实输入本地门已执行通过；非作者证据独立复核阻断 0／重要 0／建议 1；唯一建议按 critic 明确意见关闭，E4 本地总门 `CLOSED`。Pixel 5 的 legacy LZ4 是测试侧再编码，原厂 legacy LZ4 仍 `NOT_RUN`。E5、F、设备、正式发布与 GhostLock 产品门继续 OPEN／`NOT_RUN`。

**E5 不同规模真实 kernel、有效超旧额度与 Android 峰值收尾（2026-12-04；L 级作者设计，待非作者 design-critic 与用户实施批准；E5 本地／AVD 适用门 `NOT_RUN`）。** 本批设计形成时，前置 E3/E4 本地适用门和 E4 真实输入总门按当时记录为 `CLOSED`；其后 E4d2 必需验收缺项已被发现，当前状态按下文纠正记录为 `OPEN`。不以当时状态替代当前证据。会改变方案的三项问题已按现状收敛：① E1–E4 已有公开流式、compact 和 analyzer 入口及旧界+1 独立 oracle，E5 不需新生产 API、算法或内置 profiler；只有证据揭示可复现缺陷时才定点回到对应设计/实施批。② 现有可登记真实输入跨 AOSP GKI 6.6 raw Image 36,317,696 bytes／gzip 14,538,534 bytes、Pixel 5 raw Image 46,754,304 bytes与 live BTF 5,731,074 bytes、A301SO boot 47,517,696 bytes、issue-301 5.10 boot 67,108,864 bytes、GKI ELF 173,513,248 bytes、Mondrian boot 201,326,592 bytes；它们能覆盖多种实际大小和格式，但不证明任意 kernel family。③ Android `RawBtfScanInstrumentedTest` 已有 arm64-v8a ART 上的真实 BTF、129 MiB string、1,000,001 type、>128 MiB decoded gzip 及 heap/native/读取缓存采样入口；该类现有大表用 absent 查询，只证明扫描可完成，并未证明命中大 string 或 type 表尾部的值正确，E5 必须补正向尾项 oracle。当前 `adb devices -l` 无在线设备，故 Android 高水位仍 `NOT_RUN`，不能以 host JVM XML 或 Android host unit test 替代。④ Android 峰值测试必须每个目标各用一次过滤后的独立 instrumentation 进程；同一进程内多方法的累计高水位不得拆算成各 provider 的峰值。E5 是验证批：不得增加固定 CPU、耗时、RSS、PSS、heap 数值阈值来充当输入额度，不做无证据优化，不扩 CLI、GhostLock profile、Maven 发布或新来源身份合同。

**E4d2／E4 当前验收状态纠正与新增证据（2026-12-04）。** 非作者定点复核发现，已批准的 E4d2 §0.5 要求以 public `KernelBtfConversions.fromArm64Image` 验证 1,000,001 个 false-positive BTF magic 后仍找到末尾有效表；现已在 `ElfBtfLocatorTest.publicArm64ImageFindsValidTailBtfAfterOneMillionFalseMagicHeaders` 补入可执行 public oracle。独立 raw-byte 断言逐一核对 1,000,001 个假头签名、BTF v1 几何和两个越出 Image 剩余范围的 offset（故为 Noise），并核末尾 BTF 的 header、INT 记录及 `target\0` 字符串；public conversion 为 `ARM64_IMAGE/READY`，`IMAGE_BTF_SLICE` 记录绝对 Image offset `24,000,088`／长度 48，BTF fact 值为 4、provider `COMPLETED`、fact `VALUE/complete/usable`、source `READY`，candidate evidence offset 按 BTF 表内坐标为 24。新 oracle 首轮未加 provider/fact terminal 断言时全门也曾 exit 0、143/143 tasks executed，但不作为最终 E4d2 验收；补齐断言后的定向 `:engine:test --tests io.github.nickji2019.kernelsymbolextractor.internal.input.ElfBtfLocatorTest` 为 14/0/0/0。补断言后第一次定向命令在 Gradle tasks 启动前报告 `JAVA_HOME` invalid；只读核对 `java_home -v 21`、JDK home/bin/java 与 `java -version` 均为 JDK 21.0.11，相同 env 下 `./gradlew --version` exit 0，之后定向和全门均正常启动，该 preflight 不算产品失败。最终 JDK 21.0.11 全门以 §672 同一 KSE_TEST_* 路径和 env 设定运行 `:api:clean :engine:clean :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps :android:assembleDebug :android:assembleRelease --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`，exit 0、143/143 tasks executed；JUnit API 55/0/0/0、engine 273/0/0/1、Android host 23/0/0/0、isolated Android consumer 9/0/0/0，四组真实 GOLDEN 与已登记真实来源测试按 §672 记录实际执行。唯一 skip 是无 `KSE_GHOSTLOCK_PROFILE` 的 GhostLock profile 对拍，`NOT_RUN`。`verifyK2Contract`、隔离 Java/Android consumers、publication metadata、API jdeps（仅 `java.base`）、Android debug/release assemble 均成功；构建身份为 `0.1.0-SNAPSHOT`、sourceCommit `74b0f3cfe958f7d4377196604926b33e8b4d0015`、sourceTreeState `DIRTY`；测试源 mtime 早于 JUnit XML，构建后编号 generated files 为 0，`git diff --check` 通过。非作者最终复核确认本补门阻断 0／重要 0／建议 0；据此该项以及 E4d2、E4 本地适用门均 `CLOSED`。GhostLock profile 对拍仍因缺 `KSE_GHOSTLOCK_PROFILE` 为 `NOT_RUN`；E5a/E5b/E5 总门仍 `OPEN`。早先 E4d2/E4 门禁记录保留为历史证据，不把此前缺 oracle 的 run 算作该项 PASS。

**E5 真实资产候选（只作候选，不自动纳入通过矩阵）。** KSE 已有 issue-670 与 issue-798 的公开 GitHub 附件 ZIP，已对两附件做流式 SHA-256 并与本地 ZIP 精确比对。LSPrivilege [#798](https://github.com/LSPosed/LSPrivilege/issues/798) 的 TB520FU `boot.and.other.files.zip`（16,834,101 bytes；SHA-256 `77a949b7efd8de0bfa0c698a7cf2d917b98e5112c8fa2cd3e2778e0e5b36e156`）与本地 `build/test-input/issue-798-boot-and-other.zip` 同字节，内含 100,663,296-byte `boot.img`、`uefi.elf`、`xbl_config.elf`；Android boot header 与内嵌 Linux banner 均已核，banner 精确为 `6.1.138-android14-11-g2ecae636cf9b-ab14676408`。boot payload 在 offset 4096 有 `ARMd` Image，声明 Image 大小 36,110,336 bytes；原始 bytes 中存在唯一结构可界定的 BTF v1 header（绝对 offset 23,364,588，`type_len=3,332,028`、`str_len=2,306,466`），其 string table 含 `cred` 与 `task_struct`，未见明文 `init_cred`。这些结果证明 boot/BTF 格式输入基础，不证明 public BTF 转换已成功，也不证明 compressed kallsyms 表可用、其中含可解析的 `init_cred`、或 StaticData 可取得其对象值；kallsyms 名称经 token 压缩，明文缺失本身也不能判定不存在。GhostLock `docs/profile/SUPPORTED_DEVICES.md:39` 将其列为 Lenovo Yoga Tab Plus (TB520FU)，工作区现存 release merge 输出 `kernel_profiles/index.conf:28` 也列同一 profile（此 build 输出未独立证明新鲜度）；可将它作为 E5 可选输入，仅按实际由 public direct/parser 路径证实可用的能力验收；若 kallsyms、`init_cred` 或对象布局/字节没有实际可用证据，不强制完整 StaticData 对象链，也不能把文件存在或 BTF header 核对当 E5 PASS。LSPrivilege [#670](https://github.com/LSPosed/LSPrivilege/issues/670) 的 Infinix X6710 `boot.zip`（20,711,795-byte ZIP）与本地 `issue-670-boot.zip` SHA-256 `f956cabf92c1a664ca95c0b574075ad1eefc157ce75ddfddfdc28e0a7ac89884` 相同，boot 为 67,108,864 bytes，issue 声称 kernel `5.10.198-android12-9-00036-g85b72e945a8d-ab11958844`；该 device/kernel 不在当前 GhostLock `SUPPORTED_DEVICES.md`，只可作为可选额外厂商样本，不能用于证明受支持 profile。LSPrivilege [#293](https://github.com/LSPosed/LSPrivilege/issues/293) Samsung SM-A266B `boot.img.7z.zip`（17,263,178-byte ZIP）与 [PR #24](https://github.com/LSPosed/LSPrivilege/pull/24) Redmi 14C `boot.zip`（14,588,786-byte ZIP）在查验时公开附件 HEAD 均返回 HTTP 200，但未下载或核对内容；两设备/精确 kernel identity 均未列在当前 GhostLock 支持表，也不在 KSE 本地 `build/test-input`。GhostLock 支持表/profile identity 可核的 Pixel 9 Pro / 9 Pro Fold 为 `6.1.162-android14-11-g752d9c17787d-ab15574904`（`SUPPORTED_DEVICES.md:46`、当前生成 index `:40`）；[LSPrivilege PR #136](https://github.com/LSPosed/LSPrivilege/pull/136) 给出 `caiman` CP41.260731.005.B1 与 `comet` ZP11.260717.006 身份，但不含镜像附件，当前未证明精确 build OTA 仍可直接取得。Google Android 17 QPR2 OTA 路径 `https://developer.android.com/about/versions/17/qpr2/download-ota` 当前 HTTP 301 重定向到官方 full OTA 索引 `https://developers.google.com/android/ota`（页面更新日 2026-12-02，未核到目标 CP41.260731.005.B1 的可直接附件）；该页称系统镜像仅供个人 Pixel/Nexus 设备使用，并声明不得拆解、反编译、逆向、修改或再分发，下载使用另受 Google 与设备第三方条款约束。把该 OTA 当 KSE 解析输入可能受这些限制，是保守的条款风险推断，不是已证明的法律结论；在授权／许可与 exact build 文件可得性均核清前，列为不可用候选。以上公开附件均未声明可再分发许可；本表只记录取证，不把候选自动设为 E5 必须输入、已获许可或 PASS。

**E5a 可独立执行的 JVM 真实规模与有效容量矩阵。** 以 E4 当前 JDK 21 全门的同一真实输入集合和 `--rerun-tasks` 重跑公开 BTF `scan/extract/from*`、Symbol `scanSymbols/extract`、StaticData direct、`KernelAnalyzer.analyze` 与纯 merge；按具体可用事实选择 request：A301SO 的 `init_cred` 初始化对象完整 direct/analyzer，GKI ELF 与 System.map 的独立 nm/raw-line oracle，issue-301/Mondrian/Pixel 5 的 Symbol 与 redaction，Pixel 5 sysfs BTF 与 SDK gzip／测试侧 legacy LZ4 的转换、AOSP GKI raw/gzip 对拍。TB520FU #798 仅是可选输入；先用 public BTF conversion／Symbol extraction 验证候选能力，再按确实成功且有独立 oracle 的 route 记录结果；若完整对象链所需的 kallsyms、`init_cred` 或对象布局／字节没有实际可用证据，不强制该链，也不因此将 E5 记失败或称链路已通过。不要求无 BTF 的镜像伪造对象成功。每一行记录绝对输入路径和 SHA-256、库 build identity、request/query revision、来源 kind/format/steps、候选值与证据、完整 source/provider/fact terminal、attempt 顺序、exit 与 JUnit tests/failures/errors/skipped；caller 保证同核，库报告不加摘要。独立合成 oracle 复用 E1–E4 已通过的 128 MiB+1 有效 BTF 表／129 MiB strings／1,000,001 type、1,000,001 与 1,000,193 条有效 embedded Symbol、>512 MiB 有效来源与 decoded Image、65,537 ELF sections、65,537 唯一 BTF query observations、旧深度/成员/对象+1；这些已存在的 oracle 在当前同一构建下仍需返回正确完整值与终态，而非仅没有 `LIMIT_EXCEEDED`。1,000,001 个 false-positive BTF magic 后接有效尾表的 public `fromArm64Image` oracle 已新增并通过定向门及当前 E4 适用全门；非作者最终复核阻断 0／重要 0／建议 0，故此 oracle 可作为 E5a 已闭合覆盖复用。此外，Android/engine 共用的 129 MiB string 正向 fixture 必须把一个有效可查询类型名（例如 `target`）放在 string table 尾部，独立从 raw bytes 断言 header 的 `header_len=24`、`type_off=0`、`type_len=16`、`str_off=16`、`str_len=135266304`，raw INT record 的 `name_off=135266297`、`info=1<<24`、`size=4`、`encoding=32`，以及 string 起点 `40+135266297` 的 `target\0` 七个原始字节；public `TypeSize(target)` 应为 `4`，候选位置应为 BTF type record offset `24`，并以 `SourceEnd READY` 和 `FactEnd.Value` 闭合，不能只查询 absent name。1,000,001-type fixture 的最后一个 type 必须是可查询的 present 类型；独立核 BTF header、`type_len=1,000,001×16`、末项偏移 `24+1,000,000×16`、末项 `name_off=8`、kind/size/encoding=INT/4/32、string offset 8 的 `target\0` 及 type ID `1,000,001`，public direct scan 和 compact report 要返回该末项 `TypeSize=4`、record byte offset `24+1,000,000×16` 及正确 source/provider/fact terminal。expected 不得调用生成器参数回算或被测 parser 计算。各输入的生成规则、原始 bytes/几何及 expected 独立于被测 parser/analyzer；不可构造的格式边界写 `NOT_GOLDEN` 并给证明，缺实际输入写 `NOT_RUN`，不得用空 skip 代替成功。只保留已登记的 `build/test-input` 真实资产与测试侧虚拟来源，不把原厂 LZ4、真实大端 Image 或 GhostLock profile 伪装成已有 GOLDEN。E5a 仅补当前版本多规模与容量证据，可在 E5b AVD 不在线时先行验收，但不单独关闭 E5。

**E5a public 正向尾项 JVM 补验（2026-12-04；非作者最终复核阻断0／重要0／建议0，E5a JVM 本地适用门 `CLOSED`）。** `BtfScanTest.publicRawScanAndCompactReportFindPresentTypeAt129MiBStringTail` 与 `publicRawScanAndCompactReportFindPresentMillionAndFirstType` 现对同一 `BtfInput.Raw` 正向查询 129 MiB string-table 尾部 `target` 与 1,000,001 个 type 的末项 `target`，分别覆盖 public `KernelExtractors.scan` 与 compact `KernelExtractors.btf().extract`。独立 raw-byte oracle 核 header、string/type lengths、尾 INT record/name offset、`target\0` 与表大小几何；两入口均断言值4、evidence offset、source `READY`、provider `COMPLETED`、fact `VALUE/complete/usable`。定向命令 `:engine:test --tests io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfScanTest.publicRawScanAndCompactReportFindPresentTypeAt129MiBStringTail --tests io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfScanTest.publicRawScanAndCompactReportFindPresentMillionAndFirstType --rerun-tasks` 在 JDK21 exit 0，2/0/0/0。随后 env-enabled `:api:test :engine:test :android:testDebugUnitTest --rerun-tasks` 注入 §672 已登记的同一 `KSE_TEST_*` 输入集合，exit 0、28 actionable tasks executed；JUnit API 55/0/0/0、engine 275/0/0/1、Android host 23/0/0/0，engine 唯一 skip 是未提供 `KSE_GHOSTLOCK_PROFILE` 的 profile 对拍（`NOT_RUN`）。§672 登记的 A301SO、GKI ELF/System.map、AOSP GKI66、issue-301 5.10、Mondrian、Pixel 5 与 SDK raw/gzip/测试侧再编码 LZ4 输入在同一 env-enabled engine suite 中实际执行；对应路径、摘要与具体真实 testcase 仍见 §672。构建身份 `0.1.0-SNAPSHOT`／sourceCommit `74b0f3cfe958f7d4377196604926b33e8b4d0015`／`DIRTY`，测试源码 mtime 早于最终 XML；构建后编号生成文件0，`git diff --check` 通过。首轮编译的 Byte 分支类型错误和首个运行的独立 `str_len` oracle误算（19 被写成20）已修正；未降低几何、数量或 terminal 断言。E5a JVM 本地适用门经非作者最终复核阻断0／重要0／建议0，现 `CLOSED`；E5b Android 与 E5 总门仍 `OPEN`／`NOT_RUN`。TB520FU #798 的表内伪 magic 行为仍按下一节记录为独立 `NOT_GOLDEN`／待 L 级审查，不由此补验推定通过。

**E5a 可选 #798 真实输入诊断（2026-12-04；NOT_GOLDEN，不纳入必测矩阵）。** `/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/issue-798/boot.img` 为 100,663,296 bytes，SHA-256 `754a0703491e2a58417db60d8d96d00f4d90305a13cbef66d37d73c886c4af52`。独立原始字节检查确认 Android boot v4、Image payload offset 4,096，`ARMd` 在 Image header offset 56；有效 little-endian BTF v1 span 是 boot bytes `[23,364,588, 29,003,106)`，header 24 bytes、type_len 3,332,028、str_len 2,306,466。raw record oracle 位于 BTF type area：`task_struct` record offset 26,000、size 4,800、member `mm` offset 11,520 bits；`cred` record offset 34,256、size 176。boot Image 内 offset 725,135 的 big-endian v1 magic 因 type/string offsets 均超剩余范围为 `Noise`；offset 26,561,660 的 little-endian 假候选 header 为 `header_len=0,type_off=167,772,160,type_len=125,838,str_off=0,str_len=33,554,432`，该位置剩余 Image 9,552,772 bytes，按当前 resolver 首个失败字段 `header_len<24` 归 `btf.malformed`。虽然独立有效 BTF span 已被前一候选识别，该较后 invalid candidate 令 public `KernelBtfConversions.fromAndroidBoot` 返回 `Completed(material)` 且 `material.state=BTF_CORRUPT`；这不是 BTF 表长度／raw slice 几何错误，而是当前 discovery 对 Image 中重叠畸形签名的拒绝行为。仅用诊断测试试过两次：首轮另有 ARMd offset 断言写错（应为 Image offset 56）并遇到 numbered generated class discovery 错误；第二轮清理 API/engine module outputs 后编译通过、class 错误消失，raw header／record oracle 通过，但 public material `READY` 预期失败为实际 `BTF_CORRUPT`。诊断测试源码已撤下，没有被当作通过或默认测试。按批准计划 #798 是可选来源，本批不改 production discovery 语义；它的 public BTF/Symbol 能力保持 `NOT_GOLDEN`／`NOT_RUN`，不宣称 BTF、symbol 或对象链支持。后续 production 修复须独立 L 级差异审查与批准。

**E5b Android 高水位和收口判据。** 在有明确 ABI、API level、build fingerprint、内核版本与 `ANDROID_SERIAL` 的 arm64-v8a AVD 上，每个独立目标单独运行一次 instrumentation method，而非把多个目标放在一个测试进程。先定义已核实的 adb 序列号并构建安装：`serial="$(adb devices | awk '$2 == "device" {print $1}')"; test -n "$serial"; test "$(printf '%s\n' "$serial" | wc -l | tr -d ' ')" -eq 1; export ANDROID_SERIAL="$serial"; ./gradlew :android:installDebug :android:installDebugAndroidTest`。每次目标运行前由 host runner 在唯一 run-id 目录中预置所需文件（例如 A301SO boot 或已核验 Pixel 5 BTF），在启动 ART 前用设备端 `sha256sum` 核对；保留已有 `/data/local/tmp/kse-pixel5-vmlinux.btf`，只清理由本次 run-id 创建的确切目录。随后执行 `adb -s "$ANDROID_SERIAL" shell am force-stop io.github.nickji2019.kernelsymbolextractor.android`，确认 `pidof` 为空，再按目标 method 单独调用 Gradle filter：`ANDROID_SERIAL="$ANDROID_SERIAL" ./gradlew :android:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.nickji2019.kernelsymbolextractor.android.RawBtfScanInstrumentedTest#valid129MiBStringFindsTailTypeOnArm64Art --rerun-tasks`；将方法名分别替换为本次单独目标，例如 `validMillionAndOneTypesFindsTailTypeOnArm64Art`、`gzipImageBeyondOld128MiBLimitCompletesOnArm64Art`、`realSysfsBtfStreamsLayoutAndScalarOnArm64Art` 或新增的 `realA301BootPublicObjectHandoffOnArm64Art`，每次 Gradle 调用仅运行一个过滤方法。上述 runner filter 和 force-stop 命令目前是待实机验证的执行方案，`adb devices -l` 当前无设备；首次 AVD 可用时必须由单次 XML/runner log 证明恰好执行目标方法，并由测试 marker 证明 PID/starttime 与上一目标不同。若 filter 失效、额外运行其他方法或进程身份未分离，该目标记 `NOT_RUN`，不得合并累计高水位；先定位 runner 命令后再测。每个方法起始记录 PID 与 `/proc/self/stat` starttime ticks、serial/AVD 名、ABI、API、build fingerprint、`uname -r`、库 build identity、fixture SHA、request revision；下一目标前 force-stop 并确认旧 PID 消失，新方法记录的 `(PID,starttime)` 必须与上一目标不同。同一目标重复运行须使用同一 AVD image/build 与同一 fixture digest；小／大输入对照分别记录各自 digest，并固定同一 AVD image/build、request revision 与测量方法。测试结束后 host runner 先收集该 invocation 的完整 Gradle/JUnit XML 与原始 instrumentation log，再仅删除本次唯一 run-id 暂存文件，清理 owner 是启动测试的 host runner，退出/崩溃时仍按 run-id 查证并回收，不由被测 provider 擅自删掉外部预置输入。

单独目标至少为：Pixel 5 live BTF 正常样本；129 MiB string 的 present tail type（`valid129MiBStringFindsTailTypeOnArm64Art`）；1,000,001 type 的 present tail record（`validMillionAndOneTypesFindsTailTypeOnArm64Art`）；>128 MiB gzip Image（`gzipImageBeyondOld128MiBLimitCompletesOnArm64Art`）；同一 A301SO boot 的 BTF→Symbol→StaticData direct/merge 与 analyzer `init_cred` 对象链；以及小/大、相同 request 的有效合成输入驻留组成对比。小、大两份 bytes 本来不同，分别记录绝对路径与 SHA-256；只在同一 AVD image/build、相同 request revision、相同测量事件/方法下作资源组成比较，不要求两输入摘要相同。若重复运行同一规模/同一 target，必须重用同一输入 digest。129 MiB string 与 1,000,001 type 的 public query 必须匹配 E5a 独立 raw-byte oracle、值、evidence byte range、`SourceEnd READY` 及 provider/fact terminal；只扫描并命中 absent 查询不合格。scratch 输入用测试侧 staged 文件，`/data/local/tmp` 的 Pixel 5 快照必须先和登记 SHA-256 核对；不得把测试侧再编码 LZ4记为厂商格式。每次单目标进程内记录操作前后 `/proc/self/status` 的 `VmHWM`、`VmRSS`、`Runtime` heap 已用/已提交/max、`Debug.getNativeHeapAllocatedSize()` 和 `Debug.MemoryInfo`，并在 source-read、record sink、转换完成/清理边界确定事件采样；记录 scratch 观察值、最大单次读取、lease/close/delete 次数和完整终态。`VmHWM` 是整个进程存活期间的 RSS 高水位，隔离进程使每个目标都有独立进程级高水位，但不能把它归因成一个 provider 独占分配；heap/native/PSS 的离散采样只证明采样点观测下界，不是连续精确峰值；scratch 离散观察同样不是精确磁盘高水位。若需声称连续高水位，必须附可复核系统 profiler 原始轨迹与采样范围。统计值用于解释结果，不增加随意硬阈值。验收要求公开正确值、完整 source/provider/fact terminal、资源关闭与可解释的驻留组成；若见到整 Image/全表的意外复制、OOM、cleanup 泄漏或错误终态，定位对应已批准生产路径并按既有批次处理，不先改 E5 判据。若 AVD 不在线、输入身份未核、进程身份未分离或 `VmHWM` 取不到，Android 峰值项保持 `NOT_RUN`，E5 不 `CLOSED`；AVD 高水位不等于真实物理设备支持。E5a/E5b 及 E3/E4 依赖证据同一版本、输入身份和必要非作者复核均闭合后，才可将 E5 标为本地/AVD 适用门 `CLOSED`；F 发布、真机、GhostLock 产品门仍各自 `NOT_RUN`。本设计只授权评审与后续用户批准请求，不授权现在运行门或改生产。

**E5b Android 单目标与最终构建 cohort 实施证据（2026-12-04；非作者最终代码／证据复核阻断0／重要0／建议0，E5b 本地 API33 AVD 适用门 `CLOSED`）。** 用户已批准 E5a/E5b 后，`RawBtfScanInstrumentedTest` 的七个独立目标均在 SupportStructure API 兼容修复后的同一生产 source/build identity 上重跑，使用独立 Gradle 单方法 filter 和 `--rerun-tasks`；每次先 `am force-stop` 并核旧 test PID 已消失。Pixel_5 AVD 为 `emulator-5554`、API 33、`arm64-v8a`、fingerprint `google/sdk_gphone64_arm64/emu64a:13/TE1A.240213.009/12342917:userdebug/dev-keys`、kernel `5.15.119-android13-8-00034-gd34029c8258b-ab10871489`。库 identity 均为 `0.1.0-SNAPSHOT`、coordinate `io.github.nickji2019:kernel-symbol-extractor`、source commit `74b0f3cfe958f7d4377196604926b33e8b4d0015`、tree `DIRTY`；同一 AAR SHA-256 为 `22a1636b159f4abe2a2ce882394bbd698fef9af215fb7fb88e7595afa10fe36c`，instrumentation APK 主机文件 SHA-256 为 `77457e9f51dfc6b76ed7268093d4675541ef7cf8847abefc603378261d781174`。每个 invocation 从 instrumentation `Context` 实际 `ApplicationInfo.sourceDir` 读取已安装包，测试内 SHA-256 必须与主机 APK 一致，并记录 package `io.github.nickji2019.kernelsymbolextractor.android.test`、设备路径、AAR 与 APK 摘要；不存在单独的 app APK（此 Android module 是 library）。七个 JUnit XML 各为 1/0/0/0，PID/starttime 唯一。每个 run-id 目录含完整 Gradle log、JUnit XML、完整 device logcat、目标 PID instrumentation log 和 host 输入/清理记录，路径为 `build/e5b-final-evidence/e5b-final-<target>-20261204-04/`；七个 run-id 及清理清单如下。表中 `VmHWM/VmRSS` 和 PSS 单位为 KiB，heap/native 为 byte；每对内存值为 invocation `before-work → after-work` 离散采样。HWM 是进程存活期高水位，heap/native/PSS 是采样点观测，不是 provider 精确连续峰值。`app_tmp` 只表示该进程私有临时目录在采样点观察到的 `kse-*` 字节数，不归因为单次 provider 的 scratch 峰值；各 run 的 before-work 与 after-work 值均为 0。小/大输入各自使用其 SHA，request、AVD/build 与测量方法相同。真实 boot 与 live BTF 由本轮 host runner 放入唯一 run-id staging，设备端摘要与本地匹配；之后只删除本轮目录，旧 `/data/local/tmp/kse-pixel5-vmlinux.btf` 未改动。

| 单方法目标 | 输入大小与 SHA-256 | PID / start ticks；request revision | 终态、lease / 最大 read | 内存采样：HWM/RSS；heap used / committed；native；PSS；scratch |
|---|---|---|---|---|
| `smallRawBtfTargetOnArm64Art` (`e5b-final-raw-small-20261204-04`) | virtual raw BTF 48 B；`fb10290ed1710307657f0d47dd552dd553bcdffb004ea4cb45b47907f6dee7d1` | `14437/426154`；`btf-type-size-target-v1` | Source READY、provider COMPLETED、Fact Value=4；1/1；48 B | `104420/104420 → 108400/108800 KiB`; heap `3206112/201326592 → 4140272/201326592 B`; native `4803376→4919984 B`; PSS `19372→21058 KiB`; app_tmp sample max/end `0/0 B` |
| `valid129MiBStringFindsTailTypeOnArm64Art` (`e5b-final-string-20261204-04`) | virtual raw BTF 135,266,344 B（129 MiB string）；`a10739e87121b5794e5999071831e64d5b1a26d7d9a7bdd8b63a99d26811f117` | `13005/350785`；`btf-type-size-target-v1` | Source READY、provider COMPLETED、tail Fact Value=4；1/1；524,288 B | `204520/107736 → 204520/110312 KiB`; heap `4388632/8260879 → 5833560/6227054 B`; native `4684336→4759520 B`; PSS `20549→22751 KiB`; app_tmp sample max/end `0/0 B` |
| `validMillionAndOneTypesFindsTailTypeOnArm64Art` (`e5b-final-types-20261204-04`) | virtual raw BTF 16,000,051 B（1,000,001 types）；`77bc0e54c6d9cd4fd4fd4624cda60785b8472b2cf2057cd34054762c847be590` | `13213/352508`；`btf-type-size-target-v1` | Source READY、provider COMPLETED、tail Fact Value=4；1/1；524,288 B | `138236/138236 → 301932/110720 KiB`; heap `35351520/201326592 → 4651264/6550015 B`; native `4798144→4760144 B`; PSS `51005→23319 KiB`; app_tmp sample max/end `0/0 B` |
| `smallGzipImageTargetOnArm64Art` (`e5b-final-gzip-small-20261204-04`) | decoded Image 173 B；GZIP 源 SHA-256 `bfabcc23f4908d2e3f73ac3b44b5e5e0139dd7ef54847c406fcd2733ced57a91`；压缩源大小 `NOT_RECORDED` | `13411/354029`；`image-type-size-int-v1` | Source READY、provider COMPLETED、Fact Value=4；1/1；57 B | `104564/104564 → 109476/109196 KiB`; heap `3206112/201326592 → 4164848/201326592 B`; native `4804944→4906080 B`; PSS `19585→21245 KiB`; app_tmp sample max/end `173/0 B` |
| `gzipImageBeyondOld128MiBLimitCompletesOnArm64Art` (`e5b-final-gzip-large-20261204-04`) | decoded Image 134,217,901 B（>128 MiB）；GZIP 源 SHA-256 `cf2812d25683c1d7ad872872f9b0cfecadd31ff385a30816c891311fdfc1157f`；压缩源大小 `NOT_RECORDED` | `13622/355478`；`image-type-size-int-v1` | Source READY、provider COMPLETED、Fact Value=4、decompression step output >134,217,728; 1/1；65,536 B | `107024/107024 → 302904/110736 KiB`; heap `3750816/201326592 → 4325776/5251053 B`; native `4796480→4750864 B`; PSS `20135→22781 KiB`; app_tmp sample max/end `134217901/0 B` |
| `realPixel5BtfSingleTargetOnArm64Art` (`e5b-final-pixel5-live-20261204-04`) | host-staged Pixel BTF 5,731,074 B；`757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022` | `13833/357096`；`task-struct-layout-size-v1` | Source READY、provider complete、两项 Fact Value；1/1；524,288 B | `104472/104472 → 301904/112940 KiB`; heap `3156960/201326592 → 2584664/4317357 B`; native `4825568→4644224 B`; PSS `19429→23991 KiB`; app_tmp sample max/end `89342/0 B` |
| `realA301BootPublicObjectHandoffOnArm64Art` (`e5b-final-a301-20261204-04`) | `/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`，47,517,696 B；`5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027` | `14058/361286`；`a301-init-cred-object-v1` | BTF conversion/direct BTF+Symbol+StaticData merge 与 analyzer 均完成；init_cred object usable、size=176、attempt/source parity；5/5；1,048,576 B | `103968/103968 → 303528/122952 KiB`; heap `3173344/201326592 → 12796288/18350702 B`; native `4780704→4756256 B`; PSS `19356→34289 KiB`; app_tmp sample max/end `0/0 B` |

上述七个 run-id 目录均含独立 XML、完整 Gradle log、完整 invocation device logcat 与目标 PID instrumentation 原始 log；每份 instrumentation START marker 的 APK SHA 与宿主文件 SHA 一致，AAR 摘要亦一致。129MiB 与 million-type 的 positive tail 另有 E5a public raw-byte oracle 与 exact value/offset/Source READY/provider/fact terminal。gzip 输入由 instrumentation 进程构造，记录 SHA 及解压后有效 Image 大小；压缩源字节数未被该版本 instrumentation 记录，明确 `NOT_RECORDED`，不补造。一个首次 129MiB 调用因主机注入的 fixture SHA 手工多写字符而在扫描前失败，独立 raw-byte 几何及 SHA 纠正后重跑通过；失败 XML 与日志留在 `e5b-final-string-20261204-03/` 作为输入参数错误诊断，不计七项 cohort。A301 在 M 修复前曾因 Android API 33 不存在 `Class.isRecord()` 得到 `NoSuchMethodError`，仅作为兼容缺陷诊断，不计当前 cohort；修复后 DEX/source scan 无 API34 record-reflection 符号。原始厂商 LZ4、物理设备与 GhostLock profile 均未因此通过；AVD 内存数据不归因为 provider 独占峰值，也不外推 API31 或物理设备。

同一最终 source/build identity 的 JDK21 本地适用门命令为 `./gradlew :api:test :engine:test :android:testDebugUnitTest verifyK2Contract verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps :android:verifyAndroidNativeAar :android:assembleDebug :android:assembleRelease --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`，注入 §672 列出的全套 `KSE_TEST_*` 路径及 `ANDROID_SERIAL=emulator-5554`；Gradle exit 0，142/142 tasks executed，约 5m59s。原始日志与按 api/engine/android/android-consumer 分目录归档的 XML 在 `build/e5b-final-evidence/full-gate-20261204-01/`；XML：API 55/0/0/0、engine 275/0/0/1、Android host 23/0/0/0、隔离 Android consumer 9/0/0/0；唯一 skip 是缺 `KSE_GHOSTLOCK_PROFILE` 的 GhostLock profile parity（`NOT_RUN`），隔离 Java consumer compile-only 成功。K2、consumer definitions、Java/Android isolated consumers、publication metadata、API jdeps（仅 `java.base`）、no-CLI/source boundaries、Android Native AAR、debug/release assemble 均成功。测试源码 mtime 早于测试 XML；最终 AAR/APK SHA 与七次 invocation marker 相同，numbered generated 文件复扫 0，`git diff --check` 通过。E5b 七个最终 cohort 与 JDK21 全量本地门经非作者最终代码／证据复核阻断0／重要0／建议0，E5b 本地 API33 AVD 适用门 `CLOSED`；该证据不外推 API31 或真实设备。E5 总门仍 OPEN，E5a 维持 CLOSED；#798 表内假 magic 差异仍 OPEN/NOT_GOLDEN，原始厂商 LZ4、物理设备、GhostLock profile 与发布仍 NOT_RUN。

**E5-798 已确认 BTF 表内伪 magic 的发现差异（2026-12-04；非作者最终 design-critic 复核阻断0／重要0／建议0，SPAN-01 CLOSED；用户已批准实施）。** 本设计只修 §0.5 E5a 可选真实 TB520FU #798 暴露的 embedded BTF 候选身份判定；E5a JVM 与 E5b API33 AVD 已通过的本地适用门仍 `CLOSED`，不倒写其证据。真实 `build/test-input/issue-798/boot.img` 为 100,663,296 bytes，SHA-256 `754a0703491e2a58417db60d8d96d00f4d90305a13cbef66d37d73c886c4af52`；独立 raw-byte oracle 已核 Android boot v4 的 Image payload、little-endian BTF v1 有效绝对 span `[23,364,588,29,003,106)`，其中 task_struct size 4,800、成员 mm 偏移 11,520 bits、cred size 176。offset 26,561,660 的 `9f eb 01 00` 位于该已确认 BTF 的 type bytes 内，伪 header `header_len=0,type_off=167,772,160,type_len=125,838,str_off=0,str_len=33,554,432`；修复前的诊断发现，`ArtifactResolver.inspectBtfCandidate` 因 string offset 为 0 未走 Noise、因 header_len<24 判 `btf.malformed`，`discoverBtf` 的后见 Invalid 覆盖早先唯一 Valid，公开 `fromAndroidBoot` 当时错返 `BTF_CORRUPT`。同一张表的 type/string bytes 是被识别产物的数据，不能在其内部重新认领独立 embedded 表；这是来源几何判定，不以 #798 型号或 kernel 常量特判。

**唯一发现规则与终态。** 只在 AndroidBoot／Arm64Image 的 `discoverBtf` 顺序搜索中，当 `inspectBtfCandidate` 返回 `Valid(span)` 后，以 checked `Long` 计算相对 Image 的 `[span.imageOffset,span.imageOffset+span.length)`；该 `Valid` 只表示候选通过 header、来源跨度及 string 首尾等几何认领，不表示已经完整验证 BTF type records 的语义。认领后将该 span 视为单一 payload，跳过范围内全部 magic，并从 end 位置继续搜索；即使后续 provider 解析发现外层 type record 损坏，也不得回到 span 内选择看似完整的嵌套 header。end 处第一个字节也必须检查，跨当前 65,536-byte 分块或 overlap 边界不得跳漏或重复，真实来源范围仍由现有 header/span 检查保证。不保存全量候选、不新增签名数、时间、大小或内存配额；现有块读取、checkpoint、取消与 scratch owner 均不改变。两份**不重叠**几何 Valid 仍立即 `BTF_AMBIGUOUS`；唯一几何 Valid 加任一表外 Invalid 仍 `BTF_CORRUPT`，即使 Invalid 位于其前或后；只有表外 Invalid 为 `BTF_CORRUPT`，没有 Valid/Invalid 为 `BTF_ABSENT`；唯一几何 Valid 且无表外 Invalid 才继续现有 target 比对并为 `READY`／`TARGET_MISMATCH`。后续 BTF extraction／scan 若发现已认领外层的 type record 损坏，必须以现有 typed failure 终结，不能回退到该 span 内的候选。这里把有效表内部另一个字节上看似完整的 header 也视为该表数据，不算独立表；若要改变此独立性定义须先定点复审。Raw BTF、sysfs 与 ELF `.BTF` 的精确位置校验不经 Image 搜索跳跃，坏 header 仍 `BTF_CORRUPT`。本差异只改变重叠表内签名的公开 `BTF_CORRUPT`／`BTF_AMBIGUOUS` 可能结果，不改变其它无表／表外坏表的 fail-closed 合同；没有新 Java API、source identity、后台 worker、CLI、Maven 坐标或序列化权威。

**公开验收、owner 与关门边界。** 用独立读取原始 #798 boot bytes 的 oracle 再验 boot/Image 头、有效表 header/type/string span、伪头位置及包含关系；取该确切 span 作为 raw BTF 对照，经 public `KernelBtfConversions.fromRaw`、`fromAndroidBoot` 比较 BTF bytes、size、`BOOT_KERNEL_SLICE/IMAGE_BTF_SLICE` 转换步骤和 `SourceState.READY`，再分别由 `BtfInput.Materials` 报告与 public `scanFromAndroidBoot` 查询 task_struct size 4,800、mm 1,440 bytes、cred size 176，逐项检查值、候选位置、source/provider/fact terminal、完整性及 producer；Android facade 的同入口委托和 API33 AVD 以同 SHA staged boot 至少做一次公开 conversion/scan 回归，不以 host 通过代替 ART。合成独立 oracle 矩阵包含：外层几何 span 已认领但 type record 损坏、其内部含 valid-looking header；要求 public `from*` conversion 可因几何有效而为 `READY`，随后 public extract/scan 按现有 typed failure 失败，不得产生 usable fact、部分候选或回退选中内部 header，并验证 cleanup failure 优先；另覆盖有效表 type/string 内 malformed magic 与看似完整的嵌套 header；表 end 恰落分块边界、end 第一字节第二表、跨块起止；表前／表后 Invalid、仅 Invalid、无表、两份不重叠 Valid；E4d2 已存在的 1,000,001 个表前 `Noise` 后尾部 Valid 的 public `fromArm64Image` 用例须继续 `READY`，不能以跳表误跳尾表。按 public `fromAndroidBoot/fromArm64Image` 和 `scanFromAndroidBoot/scanFromArm64Image` 验状态与无部分候选；raw/sysfs/ELF malformed 回归保持原终态。来源 I/O read→`READ_FAILED`、source contract→`Failed(COORDINATION)`、中断→`Cancelled` 且 flag 保留、scratch 分配/写/读→`Failed(RESOURCE)`、scratch 删除或 lease close→`Failed(CLEANUP)` 优先；尤其晚期表外 Invalid、主故障叠加 cleanup 时不得交付早先 Valid 的候选／material，核每个 lease close 恰一次、scratch 删除和恢复调用。仅改 `:engine` 内 `ArtifactResolver` 的 Image 发现游标及必要测试/0.x 失败语义 release note；`SourceReader`、`ScratchImage` 与公共 DTO 不改，现有 E3/E4/E5a/E5b 门和适用 API/engine/Android host、API33 AVD、隔离 consumer、publication/API jdeps 按改动面复验并记录 exit 与 XML。#798 原是 E5 **可选**真实样本，不能把文件存在倒改为先前必测；但已证实的合法表被已支持来源路由错判，E5 本地／API33 AVD 总门经最终非作者代码／证据复核阻断0／重要0／建议0，现 `CLOSED`；本结论不外推 E5 全局容量或 #798 Symbol／对象黄金。若 #798 Symbol/对象链仍无独立可用证据，只记对应 `NOT_GOLDEN`，不把 BTF 修复外推到其余能力；F、真实物理设备、GhostLock 产品门仍另行取证。

**E5-798 实施与本地验收记录（2026-12-04；最终非作者复核阻断0／重要0／建议0；#798 与 E5 本地／API33 AVD 总门 `CLOSED`）。** `ArtifactResolver.discoverBtf` 仅改变 AndroidBoot／Arm64Image 的 Image 搜索游标：几何有效 span 认领后按 checked end 跳过表内 magic；Raw/sysfs/ELF 路由不改。新增 `ElfBtfLocatorTest` 的 `imageSpanClaimsNestedMagicButTypedFailureDoesNotFallBack`、`imageStringPayloadMagicIsDataInsideClaimedSpan`、`imageSearchChecksTheFirstByteAtSpanEndAndAcrossChunkBoundary`、`imageInvalidHeadersOutsideClaimedSpanRemainFatalBeforeOrAfterIt` 与既有 `publicArm64ImageFindsValidTailBtfAfterOneMillionFalseMagicHeaders` 覆盖外层 type 损坏后的 typed failure／不回退、type/string 区域内 magic、span end／65,536 边界、表外前后坏表及 million-noise 尾表。未压缩 Image 无表的 `BTF_ABSENT` 在既有 `BtfEvidenceProviderTest.absentMalformedWrongRouteAndTargetMismatchAreDistinct`；压缩 Image 解码后无表及两表 `BTF_AMBIGUOUS` 在既有 `CompressedKernelDecoderTest.decodedImageAndBtfStatesRemainDistinct`，新增 span-end用例也直接核表相邻／跨块两表 ambiguity。真实 #798 JVM 用例对整份 100,663,296-byte boot 流式固定 SHA-256 `754a0703491e2a58417db60d8d96d00f4d90305a13cbef66d37d73c886c4af52`，并保留独立 raw BTF bytes/header/layout oracle 与 public conversion／extract／scan facts。release note 说明表内 magic 的新归属语义和表外 Invalid、两独立有效表及其他输入路由不变。

最终源码下 JDK21 API+engine 命令 `./gradlew :api:test :engine:test --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain`（注入既有真实来源全套 `KSE_TEST_*` 与 `KSE_TEST_798_BOOT_IMAGE`）exit 0，14/14 tasks executed；XML API 16/55/0/0/0，engine 23/280/0/0/1，唯一 skip 是缺 `KSE_GHOSTLOCK_PROFILE` 的 GhostLock profile parity（`NOT_RUN`）。最终 `ElfBtfLocatorTest.xml` 19/0/0/0，含真实 #798 public test PASS 和整份 boot SHA assertion。

Android/K2/AAR/assemble 分段 `./gradlew :android:testDebugUnitTest verifyK2Contract :android:verifyAndroidNativeAar :android:assembleDebug :android:assembleRelease -x :api:test -x :engine:test --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0，113 tasks executed；API／engine tests 已由上述最终源码分段执行，K2 其余任务、Android host 23/0/0/0、Native AAR 及 Debug/Release assemble 完成。`verifyIsolatedConsumers verifyPublicationMetadata verifyApiJdeps -x :api:test -x :engine:test --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0，64 tasks executed；隔离 Java／Android consumer、publication metadata 成功，API jdeps 仅 `java.base`。

Android `:android:clean` exit 0 后 `:android:assembleDebug :android:assembleAndroidTest -x :api:test -x :engine:test --offline --no-daemon --no-configuration-cache --no-watch-fs --no-build-cache --max-workers=1 --rerun-tasks --console=plain` exit 0，75 tasks executed。最终 API33 过滤命令 `:android:connectedDebugAndroidTest -x :api:test -x :engine:test -Pandroid.testInstrumentationRunnerArguments.class=io.github.nickji2019.kernelsymbolextractor.android.RawBtfScanInstrumentedTest#realIssue798BootSkipsInSpanMagicOnArm64Art` 加本 run-id 的 `kseRunId/kseFixturePath/fixtureSha256/requestRevision/kseSerial/kseAvdName/kseLibraryArtifactSha256/kseInstrumentationApkSha256` 参数 exit 0，64 tasks（5 executed、59 up-to-date），XML恰 1/0/0/0。run-id `e5-798-finalapk-20261204-02` 的唯一 PID/starttime 为 `25095/1010914`；fixture／instrumentation APK／AAR SHA 分别为 `754a0703…c4af52`、`424264b1…0e1df6`、`22a1636b…fe36c`。AVD 为 Pixel_5 API33 arm64-v8a；fingerprint/kernel、完整原始 XML/device logcat、test-result protobuf/textproto、设备 SHA 与 staging cleanup 证据在 `build/e5-798-evidence/e5-798-finalapk-20261204-02/`。采样 VmHWM 301,784 KiB、最大离散 VmRSS 291,480 KiB、heap 191,237,264 B、native heap 5,050,816 B、PSS 203,362 KiB、app tmp 0、最大读取 1,048,576 B、leases 2/2；除 VmHWM 进程高水位外其余为离散采样，不能称 provider 精确峰值。

环境记录：首次 Android/K2 命令因 `api/build` 中恢复的空格数字后缀测试 class 被依赖 `:api:test` 错误发现而失败；仅排除已由最终源码独立通过的 `:api:test`、`:engine:test` 后该段通过。最终 APK 首次 connected 尝试因编号副本造成 D8 `AndroidKernelRecognizer$WorkerFailure 5.class` duplicate 而未运行测试；一次 `:android:clean` 与 assemble 后重试成功。曾出现两次 Gradle wrapper 启动前的间歇 invalid JAVA_HOME，`/usr/libexec/java_home -v21` 与 `./gradlew --version` 确认 Java 21.0.11，未启动任务的调用不算产品失败。空格数字后缀副本仅精确清理自已确认 ignored 的 api/engine/android `build/` 子树；最终收尾又删除 engine/build/docs 中29个编号生成副本并复扫 api/engine/android build、src、root build/test-input 均为0，root真实输入未变。失败／clean／分段日志与 XML 分别归档在 `build/e5-798-evidence/segment-android-01/`、`segment-android-02/`、`segment-api-engine-02/`、`segment-consumers-01/` 和 `e5-798-finalapk-20261204-01/`。最终非作者代码／证据复核阻断0／重要0／建议0，#798 与 E5 本地／API33 AVD 总门 `CLOSED`；#798 Symbol／init_cred／StaticData 仍 `NOT_GOLDEN`，F／真实物理设备／原厂 legacy LZ4／真实 BE 镜像／GhostLock 产品门／正式发布仍 `OPEN`／`NOT_RUN`。


## 1. 现状与问题定义

### 1.1 已证实现状

- 当前 GhostLock 工程只有 `:app` module；没有活动的 Kotlin kernel extractor，也没有 Kernel Symbol Extractor Maven dependency。
- 当前实际 extractor 是 `tools/extract_rs` 的 Rust CLI。它同时承担 boot/OTA 解析、BTF、embedded/live kallsyms、ARM64 推导、43499 特定检查、默认值与 profile 输出。
- `tools/extract_rs/src/symbols.rs` 内置 43499 symbol/struct/member 表；`main.rs`、`report.rs` 还内置 route、credential、multicast geometry、patch predicate 与 profile 路径。因此它不是“通用引擎 + backend 输入”。
- 已冻结的 plugin spec 使用 `profile -> BTF -> kallsyms -> disasm` 顺序，首个成功值立即返回。该执行模型无法发现 BTF 与反汇编冲突，也不能由caller逐项取得证据后进行完整互验。
- 当前无 BTF 路径会使用 `target.h` 或 kernel-family defaults 补缺；已有 5.10 门禁说明这不等于完成了反汇编提取。
- 98260 需要的不只是 symbol 地址，还包括 type size、member offset、call-site/instruction capture、derived address、静态符号和 runtime-only facts。裸 `List<String>` 不能表达这些语义。

### 1.2 核心问题

旧实现把以下五种职责压在一个程序里：

1. 获取 boot/vmlinux/BTF/kallsyms 等 artifact；
2. 判断 artifact 是否属于同一 kernel build；
3. 解析/分析 artifact；
4. 决定 43499 要什么值以及值是否足够可信；
5. 把结果写成 GhostLock profile。

这导致 symbol 表、fallback、profile owner 与 parser 相互耦合。新架构必须把“**通用取证机制**”与“**backend 要求什么、如何投影**”彻底分开。

## 2. 目标、非目标与不变量

### 2.1 目标

1. 在独立 `kernel-symbol-extractor` repository 中以 Java 实现 public object contract、以 Kotlin/JVM 实现 engine/parser/analyzer，并由 Android facade 调用项目自有 JNI adapter。Generic engine 只依赖 vendor-neutral internal `Aarch64Decoder` 与 immutable Java DTO，禁止调用 Rust、Capstone API 或 `objdump`。Capstone/JNI 由库的 Android 实现封装。
2. caller提供自己取得的可读字节对象。BTF来源由caller显式调用来源专用转换函数，BTF provider只消费无lease材料；Symbol、Code等非BTF provider按各自来源专用 typed input 在单次阻塞调用内拥有读取lease和必要容器解析，不强加公共转换材料。K3b-G先覆盖普通裸BTF、sysfs BTF、Android boot及ARM64 Image，K3b-E再增补ELF `vmlinux`；K4和物理布局来源另批定型。OTA/payload分区选择与外层解包由caller负责。
3. 底层每次 `extract` 只执行caller指定的一个provider；caller决定底层多次调用的顺序、线程、重试与纳入合并的provider集合。新增的阻塞 `recognize` 是明确的高层例外：caller提交一组类型化provider调用，本库拥有并行任务组与同值候选归并。单个provider不得因首个candidate成功而跳过该provider内其它适用来源或recipe。
   公开来源转换、单provider提取与无状态`merge`均为阻塞调用；单次提取的report已能直接取fact，caller只在需要组合多个report时调用merge。K3b-G将取代现有`prepareBtf/extract(BTF)/ProviderEvidence`入口，并移除本库公开operation deadline及内部计时线程；内部并行若后续有测量依据，只能在本次调用内拥有并收束，不增加对外异步或轮询。
4. 对同一 semantic fact 的 candidate 做类型化归一、依赖核对与合并；异值冲突 fail-closed。不同来源是否属于同一内核由caller负责，库不为此生成身份或摘要。
5. generic engine 不包含 CVE、backend、profile path 或具体 symbol/member 字面量；43499 与 98260 各自拥有并传入类型化 `ExtractionRequestSet`。
6. 支持 5.10 无 BTF：kallsyms 负责定位/边界，ARM64 structured disassembly 负责提取 backend 声明的值；不得回落到 kernel-family 常量。
7. extraction report 与 schema-v3 profile 分离。只有 backend-owned projector 和 publication gate 能把满足策略的 fact 写入 profile。
8. 相同输入字节、请求与库版本在相同内部预算下产生结构相等、顺序稳定的Java report；library不定义这些对象的持久化bytes。
9. 主 Java API 坐标固定为 `<verified-group>:kernel-symbol-extractor:<exact-version>`；GhostLock 只直接依赖同版本 Android facade `<verified-group>:kernel-symbol-extractor-android:<exact-version>`，其传递 API/engine 版本必须 exact 一致，不让 App 选择或拼装 parser/decoder 版本。

### 2.2 非目标

- v1 不实现所有 CPU 架构；先实现 ARM64 decoder SPI 与 ARM64 provider。
- v1 不承诺完整 C decompiler。这里的“反编译提取”指 decoded instruction + bounded control/data-flow recipe，不做反汇编文本正则。
- 不通过 kernel major/release 猜 offset、地址、KASLR slide 或 profile 值。
- 不修改 sysctl、SELinux、`kptr_restrict`，也不向 extractor 提供任意 shell command。
- 不把 extraction 成功等同 exploit 成功、KSU 成功或设备 supported。
- K7 report-only 不把 98260 从 compile-time header 偷换为 runtime profile；该迁移另立攻击关键路径批次。
- 不修改 `LegacyProfileConverter.kt`，不恢复旧 v1/v2 生成路径。
- 不碰 `kernelsnitch/`、waiter/race/payload/route/exec 算法。
- 不提供 CLI、文件／URI／PFD-based public input、report/request 序列化格式适配器、database writer、report exporter 或 caller data signature；这些属于调用者。内核 artifact 的有界解包、解压与 BTF 表转换按 §0.3 由库提供显式 Java object 函数。
- 首个发布批不承诺 Maven Central 以外的镜像仓、Gradle plugin、iOS/Linux Native、Web/Wasm 或稳定 `1.0` API；这些只有真实 consumer 后再细化。

### 2.3 强制不变量

- 一个 backend membership authority：`Backends.all`；不得新增 `ExtractionBackends.all`。
- 一个fact使用caller给出的稳定String事实键，一个backend一份最终request set；共享模板只能被显式组合，不能隐式扩展。
- provider 只返回证据，不写 profile、不改全局 map、不选择 winner。
- report 中 `MISSING`、`DENIED`、`REDACTED`、`FAILED`、`CONFLICT` 必须保持可区分，不能坍缩为 `0` 或默认值。
- live与offline来源是否同核由caller判定；库的提取与合并不比较来源身份声明，不生成同核绑定状态。事实值冲突仍按请求的合并规则返回`Conflict`。
- library 永不直接生成 GhostLock profile；后续 GhostLock projector 只能产其获批的 schema 3，输出 key 来自 GhostLock native-generated manifest，而非本库或 Kotlin 手抄跨端字段全集。
- library public boundary只允许Java object；不得接受／返回caller persistence bytes、Path/File/URI/PFD、JSON tree、serializer node或持久化格式专用DTO。公共字节来源与转换后的BTF材料也必须是Java object，保留来源种类与转换状态；caller对落盘、跨进程编码、持久化格式迁移、签名与导出负全责。
- 不得使用进程级跨调用缓存保存 extraction fact、artifact parse result、request 或 report。每份返回报告可以按本节 K5 已批准设计惰性持有其自身不可变候选视图；该缓存随报告生命周期结束。Android native loader 每个进程只持有一个状态 owner。
- library repo 是 extractor 源码唯一权威；GhostLock 禁止复制 library source、vendored project、Git submodule、`includeBuild` production substitution 或 checked-in AAR/JAR。
- Maven release identity = verified coordinates + immutable version + published checksums/signatures；GhostLock 的 dependency verification 只接受获批 release bytes，不按仓库先后顺序静默替换同版本。

## 3. 总体架构

### 3.1 Module 与依赖方向

下图保留重设计前的三模块首发目标沿革，不再是新架构的实施目标；CDA GREENFIELD 新目标及其图以 §0.5 为准。图中 decoder SPI／JNI、raw Image 与 Android boot raw payload 的 SP_EL0 Code provider，以及候选识别首批已在当前工作树落地；其它 Code 查询、完整流式容量、Maven release 和 GhostLock consumer 仍未完成。

```mermaid
flowchart LR
  subgraph LibraryRepo[kernel-symbol-extractor repository]
    API[api Java object model<br/>old typed reports and new FactQuery FactReport<br/>shared CandidateProjection and report validator]
    ENGINE[engine Kotlin JVM<br/>provider execution and validator<br/>new KernelExtractors analyzer merge scan]
    SYMBOL[engine Symbol provider and scanSymbols<br/>text ELF and embedded kallsyms record reader]
    SCRATCH[engine private per-call Image scratch<br/>gzip and legacy LZ4 random read]
    DECODER[engine internal AArch64<br/>decoder SPI and DTO<br/>K5-D implemented]
    CODE[engine Code query<br/>raw Image and boot raw payload SP_EL0<br/>K5-C1 and C2 implemented]
    ANDROID[android facade AAR<br/>AndroidKernelExtractors delegates shared analyzer<br/>arm64-v8a project JNI]
    RECOG[android blocking recognizer<br/>candidate API implemented]
    ADAPTER[android private<br/>Capstone JNI adapter<br/>K5-D implemented]
    ANDROID --> API
    ANDROID --> ENGINE
    RECOG --> API
    RECOG --> ENGINE
    ENGINE --> API
    ENGINE --> SYMBOL
    SYMBOL --> SCRATCH
    ENGINE --> DECODER
    ENGINE --> CODE
    CODE --> DECODER
    ANDROID --> ADAPTER
    ADAPTER --> DECODER
  end

  CENTRAL[Maven Central<br/>signed immutable version set]
  API -->|same-version Java API JAR| CENTRAL
  ENGINE -->|same-version transitive engine JAR| CENTRAL
  ANDROID -->|same-version Android facade| CENTRAL

  subgraph App[GhostLock repository]
    DEP[one exact direct dependency<br/>kernel-symbol-extractor-android]
    PREP[approved preparation provider adapter]
    R43499[43499 request set and projector]
    R98260[98260 request set<br/>report-only first]
    PROFILE[profile-v3 publication gate]
    DEP --> PREP
    PREP --> R43499
    PREP --> R98260
    R43499 --> PROFILE
    R98260 -. no runtime publication .-> PROFILE
  end

  CENTRAL --> DEP
  R43499 --> API
  R98260 --> API
```

以下三模块与三坐标是当前工作树及旧发布目标的描述，不再是 §0.5 重设计后的未来首发决定：`:api`、`:engine`、`:android`。当前主 API 坐标 `io.github.nickji2019:kernel-symbol-extractor:<version>` 只提供 Java 17-compatible immutable object model；当前 Android facade 传递同版本 API 与 Kotlin/JVM engine。新两制品目标须经独立发布迁移批验证。

当前工作树已在 `:engine` 加入公开 `KernelExtractors`，普通 JVM 可调用 BTF、Symbol、StaticData provider、阻塞 analyzer、纯 merge 与最小 scan；它仍依赖 `:api` 的旧报告作为迁移桥，尚未变成 §0.5 的两制品发布目标。

Capstone 由 Android facade 封装。Android AAR 内唯一项目 JNI DSO 静态链接 AArch64-only Capstone。消费者不直接依赖 `capstone-*` artifact，不接触 JNA、Capstone struct/ordinal、native pointer 或 CMake/source。GhostLock 只直接声明 Android facade 一个 Maven dependency。

| repository/module | 发布身份与职责 | 禁止依赖／暴露 |
|---|---|---|
| `kernel-symbol-extractor/:api` | Java `java-library`；Maven 主 API `kernel-symbol-extractor`；immutable request/input/report/outcome/value object、enum、public facade interface | Kotlin stdlib/coroutines、Android、文件／URI／PFD、serializer/exporter、Capstone/JNI、GhostLock/CVE/profile |
| `kernel-symbol-extractor/:engine` | Kotlin/JVM；传递 artifact `kernel-symbol-extractor-engine`；validator、provider coordinator、artifact/parser、dependency graph、reconciler、object verifier；包与实现不承诺 consumer SPI | public Kotlin-only type、platform I/O、GhostLock、Capstone public type、caller-selected serialization |
| `kernel-symbol-extractor/:android` | Android AAR `kernel-symbol-extractor-android`；Java facade implementation、Android runtime glue、`arm64-v8a` 项目 JNI DSO与license；依赖 API/engine | ContentResolver/PFD ownership、GhostLock service/catalog/profile、多个 JNI DSO、外部 Capstone/JNA API |
| GhostLock `:app`/future provider package | 只直接依赖 exact `kernel-symbol-extractor-android`；构造 request/input Java object，拥有 ContentResolver/PFD/service、显式调用库 artifact 转换函数、持久化格式转换、export 与 profile publication | engine internals、Capstone API、library source/CMake、Rust runtime fallback |

当前依赖方向为 `:android → :engine → :api`，Android 也直接依赖 API。K2 在 `:engine` 增加 `io.github.nickji2019.kernelsymbolextractor.internal.bridge` 二进制桥；本段仅记录当前工作树与旧分批意图。§0.5 新目标收敛 `:api/:engine` 后，不保留供调用者触及的 bridge、Capstone 类型或双份事实投影；具体移除和发布兼容须在迁移批验收。

`ContentResolver`、PFD、file/path/URI、GhostLock provider draft/cutoff、App service process、backend request sets 的持久化／Binder DTO／导出格式与 profile projection 全部留在 caller。K2 的 `ExtractionInput` 只能由 Java object（例如 bounded `ArtifactSource` interface）组成；library 不接受 path/URI/file name，不决定对象如何取得、落盘、跨进程或导出。仓库中不保留 `:cli` module、production CLI source、CLI watchdog、命令行格式或CLI功能门；只保留阻止这些表面重新出现的negative `verifyNoCliSurface`。未来任何命令行工具都是独立caller，不属于本repository或Maven release。

### 3.2 caller-owned 持久化格式转换，不设 library wire

本段的 `ExtractionRequestSet`／`MergedReport` 名称描述当前工作树，未来合同以 §0.5 为准。request object的编译期owner仍是GhostLock backend；library只验证收到的对象并返回report object。调用者可以自行选择JSON、CBOR、Proto、数据库、Binder DTO或完全不持久化，但这些格式、serializer、schema migration、签名与导出bytes均不是library API或兼容性承诺。对象经外部格式往返后，caller先验证其自有envelope／record的真实性、完整性和版本，再按业务合同重建public Java report；可交给当前无状态`merge`参与事实重算。未来纯 `merge` 保留此能力，但须委托 §0.5 的唯一账本与投影，不保留旧 `FactResult` 算法。库的对象图检查和事实重算不能认证caller格式或证明重建的观测来自真实来源。

### 3.3 组件职责

本段仅说明当前实现和历史验收，不是新架构的活动目标。早期“协调器单次调用遍历全部provider”的图已由K2单provider决定取代；当前boot/Image内部转换路径只保留于§13的K3a/K3-R验收沿革。K3b-G的现行调用关系与已实现公共入口见§13「K3b-G」及§14.4，K3b-E另增ELF来源；K3b-C已在现有Image来源入口内增加gzip与legacy LZ4转换。GhostLock的backend request、profile投影与发布门仍属于caller；新目标只读 §0.5。

## 4. 公共 Java object contract（当前K3-R基线与历次设计沿革）

本章的K1/K2对象图、identity、`ReportExpectation/ReportVerifier`、`ExtractionLimits`及deadline细节记录现有实现和历史决策。K3b-G的已实施合同和验收在§13「K3b-G」与§14.1/§14.4；它们均不是 CDA GREENFIELD 新架构的未来实施入口。新目标的公共事实、入口、发布拓扑与迁移只以 §0.5 为准。§5–§12中针对旧对象图和调度的叙述也按历史／当前工作树时间视点读取。

### 4.1 类型化 request object，不接受 descriptor bytes

调用者以 `ExtractionRequestSet` Java object声明fact requirement；library不知道GhostLock/CVE，也不读取JSON、配置文件或其它descriptor bytes。每个fact显式包含value type、required、probe objects、constraints与verification policy，因此address、member offset、type size与后继instruction capture不会坍缩成裸字符串。

三个版本域保持分离：

- `descriptorRevision` 版本化request object semantics；
- `modelRevision` 版本化report object semantics；
- Maven `groupId:artifactId:version` 与 `ExtractorBuildIdentity` 标识实现／发布物。

这些revision不是caller serializer schema。调用者若把object转成JSON/Proto/database row，格式版本与migration由调用者自己定义；library既不提供codec，也不认证其bytes。

### 4.2 value必须携带coordinate

public Java `FactValue`区分unsigned/signed/flag/text/address/offset；address携带 `AddressSpace`，offset携带 `OffsetBase`。64位unsigned使用 `UInt64` object，不暴露Kotlin `ULong`。禁止在未知slide/base时把runtime VA当static VA，也禁止把struct member、type size、instruction-PC与image-base offset当作同一种long。

### 4.3 通用probe object

descriptor revision 1只含symbol address、BTF member offset/type size/enum value与checked derived expression。所有probe均是immutable Java object；provider必须运行全部applicable probe，不按首个成功短路。

`Arm64InstructionCapture`不在revision 1放placeholder；K5根据43499/98260真实recipe inventory冻结revision 2。后继pattern只匹配decoded opcode/operand object，不匹配反汇编文本。

### 4.4 provider是engine internal contract

`EvidenceProvider`、registry、context与result全部位于Kotlin/JVM engine internal package。provider只返回candidate/miss/unavailable/failed draft，不写profile、不访问BackendSpec、不修改共享map、不生成global EvidenceId或最终resolution。Capstone/JNI adapter也是platform implementation detail，不是public extension SPI。

### 4.5 report object不是profile或持久化格式

现行K3-R的`KernelExtractionReport`是一份immutable Java result object，保留producer、request、provider observations、fact resolutions与typed diagnostics；K3b-G目标进一步按§13改为单provider直接返回并保留各内层provider producer。它不实现Serializable/Parcelable，不承诺JSON字段、数据库schema、canonical bytes或library-owned digest。

GhostLock projector按accepted job核对report完整request与外层、各内层provider producer，再把满足backend policy的fact投影成自己的schema-v3 profile。caller负责report object的任何落盘、跨进程转换、格式迁移、导出和bytes签名；library永不直接写profile或输出文件。

### 4.6 K1 Java-object/JVM exact-contract amendment（critic阻断0，用户已精确批准）

2026-11-19 用户在查看 K1 后明确要求：library 只接受／返回 Java object，落盘、序列化、格式转换与导出归调用者；随后确认采用 Java public API + Kotlin/JVM engine + 项目自有 JNI/Capstone，并明确不要 CLI。本节因此取代此前已经过 critic 的 KMP/canonical-JSON exact contract。旧审查只证明旧候选在当时自洽，不覆盖本节；production Java/Kotlin/C、module 删除／改名与 publication topology 变更都必须等本节作者自检、独立 critic 阻断清零和用户再次批准。

#### 4.6.1 K1 public/internal 与后继批边界

K1 public surface 只存在于纯 Java `:api` module，包括 immutable request/value/verification/limit/build-identity/evidence/resolution/report/outcome object，以及 object-only `ReportVerifier` interface。K1 不提供 request/report codec、JSON tree、byte document、serializer annotation、file/path/URI/PFD、database adapter、exporter、CLI 或 public provider SPI。

K1 internal surface 位于 Kotlin/JVM `:engine`，包括 object graph snapshot/validator、`ReportVerifier` 的唯一 production implementation、provider SPI、prepared-input fixture、dependency graph、reconciler、coordinator、internal semantic fingerprint 与 SHA-256 implementation。fake provider/resource 只放 test source。Kotlin stdlib与coroutines只能是 engine 的实现依赖，不得出现在 `:api` POM或 public signature。

以下入口不在 K1 创建：

- `ExtractionInput`、`ArtifactSource` 与 public `KernelSymbolExtractor.extract`：K2 在真实 object-based input acceptance 与 resource owner存在后冻结；public input不得包含 path/file/URI/PFD，内部会话状态不进入public API；
- BTF、symbol、boot、archive parser：K2–K4逐批实现；
- `Arm64InstructionCapture`、decoder DTO、JNI 与 Capstone：K5 按真实 recipe inventory冻结；Capstone类型永不进入public API；
- Android facade 的生产实现与 native binary 分别留在 K2/K5，K1 只交付模块骨架和对象合同；
- 任何CLI产品：repository settings、main source与publication中均不保留CLI module、main entry、格式或例外；历史执行记录中的旧CLI字样只作已被替代的物证。

K1 internal coordinator 接收已验证、已绑定且不含live handle的 `PreparedExtraction` test object，证明调度、ledger、reconciliation和cleanup语义；它不证明真实文件／设备输入已经实现。

#### 4.6.2 Java public object规则

`:api` 使用Java source、JDK toolchain 21、Java 17 bytecode。所有public DTO遵守：

- ordinary final immutable class、enum或Java 17 sealed interface + final permitted implementations；不使用record作为首次ABI，避免把构造器／component形状过早固化；
- 字段private final，只提供JavaBean-free的同名accessor，例如 `id()`、`facts()`；实现structural `equals/hashCode`；
- collection参数先读取`size()`并以absolute `PUBLIC_LIST_HARD_MAX=1_048_576`拒绝超限，再在该有界范围逐项检查null并`List.copyOf`；返回同一owned unmodifiable list，不暴露array或mutable collection；
- constructor只执行null、null element、absolute collection hard cap与defensive-copy等局部construction contract；这三类失败统一抛public `ModelConstructionException`，不得泄漏`NullPointerException`／裸`IllegalArgumentException`。ID grammar、字段范围、dependency、revision、Unicode与跨字段semantic validation由engine acceptance／verifier返回typed failure；
- 不实现 `Serializable`／`Parcelable`，不带Jackson/Gson/kotlinx/Proto/Binder annotation，不提供no-arg serializer constructor；
- public signature禁止Kotlin `suspend/Result/Pair/Triple/ULong`、value class、function type、`Flow/Deferred/CoroutineScope`；
- public signature禁止 `ByteArray/byte[]` 作为request/report格式载体。K2 artifact source若使用 `ByteBuffer`／bounded read object，只表达调用期内容访问，不表达serializer或持久化格式；
- nullable字段在JavaDoc和API dump中显式标记；不得以magic empty string/zero代替absence。

本文写作`Owner`的“exact variants”一律实现为该sealed interface下的nested `public static final` permitted class，例如`ExtractionOutcome.Completed`、`ExtractionOutcome.Rejected`与`ReportVerificationResult.Rejected`；不得用同包top-level重名class、开放继承或隐式class-name token。文中省略owner前缀只为可读性，不改变Java qualified name。

public construction ABI固定如下，不允许K1实现自行增加builder、overload或serializer constructor：

- 每个有字段的ordinary final class与nested variant恰有一个`public` constructor，参数顺序、Java类型和nullable性严格等于本节相应shape／variant括号中的字段顺序；accessor与字段同名；
- 每个stable ID／`StableCode`恰有`public Type(String value)`；`Sha256`恰有`public Sha256(String lowercaseHex)`。constructor只做上述construction contract，grammar由acceptance/verifier typed拒绝；
- 每个无字段variant使用private constructor与`public static Type instance()` singleton；enum只暴露列出的constant；
- `UInt64`只保留本节列出的两个public static factory，不开放constructor；`parse`只接收1–20位ASCII decimal，超出unsigned 64-bit或非法字符抛`NumberFormatException`，它是显式parse convenience而非session semantic validation；
- `ReportVerifier`没有public implementation constructor，由platform facade提供；`ReportVerificationResult.Verified`使用singleton，`Rejected`使用唯一list constructor；
- 未显式写`nullable`的所有reference、所有list及list element均non-null。唯一nullable字段是`ExtractorBuildIdentity.sourceCommit`、`ArtifactIdentity.parent`、`SourceCapability.artifactId`、`ProviderObservation.Miss/Unavailable/Failed.probeRef`，以及`ExtractionDiagnostic.factId/providerId/artifactId`。

```java
public final class ModelConstructionException extends IllegalArgumentException {
    public enum Reason { NULL_FIELD, NULL_ELEMENT, COLLECTION_HARD_LIMIT }
    public ModelConstructionException(Reason reason, String fieldName);
    public Reason reason();
    public String fieldName();
}
```

`fieldName`是API声明中的固定ASCII property name，不回显caller内容。constructor必须在复制collection前先做有界size检查；verifier随后以iterative traversal的独立total-node/depth hard cap防止嵌套object graph放大。恶意自定义collection在size／indexed read期间抛出的异常作为caller programming fault原样传播，不伪装成可信session outcome。

Java caller compile gate必须只依赖 `kernel-symbol-extractor` API JAR，即可构造、遍历、比较所有K1 public object并引用 `ReportVerifier` contract；其compile/runtime classpath不得需要Kotlin stdlib、coroutines、Android、JNA或Capstone。纯API JAR不伪造可工作verifier factory：K1由`:engine`测试唯一internal implementation，K2起由Android facade把该implementation作为Java `ReportVerifier`返回给caller。

64位无符号值不暴露Kotlin `ULong`，统一使用：

```java
public final class UInt64 implements Comparable<UInt64> {
    private final long bits;

    public static UInt64 fromBits(long bits);
    public static UInt64 parse(String unsignedDecimal);
    public long toBits();
    public String toUnsignedString();
    @Override public int compareTo(UInt64 other);
}
```

`UInt64` equality按raw 64 bits，比较／十进制转换使用unsigned semantics；engine所有address/offset/size checked arithmetic都通过唯一internal helper，不用signed comparison猜测。

#### 4.6.3 request、value、constraint与expression object

所有stable ID是独立final Java value object，exact集合为 `RequestSetId/FactId/ProviderId/ArtifactId/EvidenceId/ObservationId/RecipeId/IdentityClaimId/Sha256/ArchitectureId/ArtifactKindId/SourceId/SourceKindId/ComponentId/StableCode`。每个只含 `String value`（`Sha256` accessor名为 `lowercaseHex()`）；semantic validator要求ID为1–128 bytes ASCII并匹配 `[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*`，SHA-256为64 lowercase hex。对象class identity是类型边界，不能把任意String跨ID种类替换。

所有public String必须是well-formed Unicode scalar sequence；任何unpaired UTF-16 surrogate在acceptance／verifier中以`unicode.invalid`拒绝。byte ceiling按逐code point UTF-8长度计算，不做Unicode normalization、locale fold或replacement；扫描到ceiling+1立即停止，不先分配UTF-8 byte array。revision 1 exact ceiling为：

| 字段 | 规则与UTF-8 byte ceiling |
|---|---|
| stable ID／`StableCode` | 1–128 ASCII bytes，并满足上述grammar |
| probe `symbolName/typeName/memberName/memberPath`与`FunctionOffset.symbolName` | 1–512 bytes |
| `FactValue.TextValue.value` | 0–4096 bytes |
| identity claim banner/release value | 1–1024 bytes |
| build `rootCoordinate` | exact `io.github.nickji2019:kernel-symbol-extractor`；不接受caller override |
| build/component `version` | 1–128 ASCII bytes，匹配`[A-Za-z0-9][A-Za-z0-9._+\-]{0,127}`；RELEASE不得以`-SNAPSHOT`结尾 |
| build `sourceCommit` | nullable；非null时只能是40或64 lowercase hex bytes |
| verifier `objectPath` | engine生成的ASCII，1–4096 bytes；caller传入的issue不被当作可信结果 |

identity claim kind是closed vocabulary，不用自由字符串猜语义：

| `StableCode` literal | value grammar | strength |
|---|---|---|
| `kernel.build_id` | 2–128 lowercase hex chars，偶数长度 | `STRONG` |
| `kernel.text_sha256` | 64 lowercase hex chars | `STRONG` |
| `kernel.btf_sha256` | 64 lowercase hex chars | `STRONG` |
| `kernel.banner` | 上表well-formed Unicode text | `WEAK` |
| `kernel.release` | 上表well-formed Unicode text | `WEAK` |

revision 1不提供`anchor_tuple`字符串编码，也不提供任何identity-anchor claim kind/value type；symbol/disassembly所称anchor只作为`EvidenceCandidate.dependencies`中的普通fact evidence，不进入`KernelIdentityClaim`。若K2真实输入证明三种STRONG digest claim不足，必须在后继L级修订中先冻结typed anchor字段／范围／比较／strength/verifier semantics并提升model revision，不能在revision 1用新kind或delimiter tuple旁路。valid grammar但不在上表的claim kind以`kind.unknown`拒绝。

`StableCode`按字段分成closed与opaque两类：`KernelIdentityClaim.kind`、`ExtractionFailure.code`和engine生成的`ReportVerificationIssue.code`是closed；`ProviderObservation` reason、`ProviderApplicabilityReport.NotApplicable.reason`、`ExtractionDiagnostic.code/detailCode`及`FactResolution.Invalid.reasonCodes`只要grammar合法即可作为opaque label保留，verifier不得按未知opaque literal改变resolution。closed extraction failure exact literals为`request.invalid`、`input.acquisition_failed`、`identity.mismatch`、`native.identity_mismatch`、`native.initialization_failed`、`coordination.failed`、`reconciliation.failed`、`cleanup.failed`、`internal.invariant`；verifier issue exact literals为`object.null`、`object.null_element`、`object.cycle`、`object.mutable_read`、`object.limit`、`unicode.invalid`、`string.limit`、`revision.unsupported`、`kind.unknown`、`code.invalid`、`code.unknown`、`state.invalid`、`order.invalid`、`duplicate`、`expectation.mismatch`、`ledger.invalid`、`dependency.invalid`、`resolution.mismatch`、`verification.issue_limit`。

计划中便于阅读的旧大写符号不进入Java object：`LIMIT_EXCEEDED`映射为opaque `limit.exceeded`，`PROVIDER_CONTRACT_VIOLATION`映射为`provider.contract_violation`，`NATIVE_IDENTITY_MISMATCH`映射为closed failure `native.identity_mismatch`；其它K2–K5 provider-specific opaque code必须遵守grammar并在相应provider批测试，不借新literal改变model semantics。

request exact shape：

```java
public final class ExtractionRequestSet {
    RequestSetId id;
    int descriptorRevision;
    List<FactRequirement> facts;
}

public final class FactRequirement {
    FactId id;
    FactValueType valueType;
    boolean required;
    List<ProbeSpec> probes;
    List<ValueConstraint> constraints;
    VerificationPolicy verification;
}
```

`descriptorRevision=1`。facts size=1–effective `maxFacts`；每个fact probes size=1–`maxProbesPerFact`，constraints size=0–`maxProbesPerFact`。fact顺序、probe顺序、constraint顺序与member path顺序是caller声明语义并保留；同一object graph内FactId唯一，相同semantic probe不能重复。

`FactValueType`／`FactValue` exact variants：

| type | variants与字段 |
|---|---|
| `FactValueType` | `UnsignedType`、`SignedType`、`FlagType`、`TextType`、`AddressType(AddressSpace addressSpace)`、`OffsetType(OffsetBase offsetBase)` |
| `FactValue` | `UnsignedValue(UInt64 value)`、`SignedValue(long value)`、`FlagValue(boolean value)`、`TextValue(String value)`、`AddressValue(UInt64 value, AddressSpace addressSpace)`、`OffsetValue(UInt64 value, OffsetBase offsetBase)` |

`AddressSpace` exact enum为 `RUNTIME_VIRTUAL/STATIC_VIRTUAL/IMAGE_RELATIVE/TEXT_RELATIVE/PHYSICAL`；`OffsetBase` exact enum为 `STRUCT_MEMBER/TYPE_SIZE/INSTRUCTION_PC/IMAGE_BASE`。不同space/base不得隐式转换。

`ValueConstraint` exact variants：

- `EqualTo(FactValue expected)`
- `NonZero`
- `UnsignedRange(UInt64 minimumInclusive, UInt64 maximumInclusive)`
- `SignedRange(long minimumInclusive, long maximumInclusive)`
- `MultipleOf(UInt64 divisor)`

UnsignedRange／SignedRange要求minimum<=maximum；MultipleOf divisor不得为0；EqualTo expected和range种类必须与所属FactValueType兼容。`TextValue`、probe name与member string使用本节固定String ceiling。

`CheckedExpression` exact variants为 `Constant(FactValue value)`、`Reference(FactId factId)`、`Add(CheckedExpression left, CheckedExpression right)`、`Subtract(CheckedExpression left, CheckedExpression right)`、`Multiply(CheckedExpression left, CheckedExpression right)`、`BitAnd(CheckedExpression left, CheckedExpression right)`、`ShiftLeft(CheckedExpression value, int bits)`、`ShiftRight(CheckedExpression value, int bits)`。只接受numeric value；所有运算逐步checked，禁止wrap/coerce。表达式必须至少含一个Reference；self/missing/cycle拒绝。合法组合沿用：同类unsigned/signed加减、address/offset加减unsigned、同space address-address→unsigned、同base offset-offset→unsigned、unsigned multiply/bit-and/0–63 shift；bits只允许0–63，其余拒绝。

`ProbeSpec` revision 1 exact variants：

- `SymbolAddress(String symbolName, AddressSpace requestedSpace)`
- `BtfMemberOffset(String typeName, List<String> memberPath)`
- `BtfTypeSize(String typeName)`
- `BtfEnumValue(String typeName, String memberName)`
- `DerivedExpression(CheckedExpression expression)`

symbolName/typeName/memberName均非空；memberPath size=1–effective `maxBtfNestingDepth`且每段非空。CheckedExpression node/depth分别不超过effective `maxExpressionNodes/maxExpressionDepth`。

`Arm64InstructionCapture`仍留K5；真实recipe盘点后若增加variant，提升descriptor revision，不在K1放placeholder。

`VerificationPolicy` exact variants：

- `RequireIndependentFamilies(int minimum)`，K3-R起minimum=1–5；1表示caller允许单方法值满足请求策略，GhostLock projector仍可要求更高等级；
- `AllowIndependentRecipes(EvidenceFamily family, int minimum)`，minimum=2–effective `maxProbesPerFact`且family不能为DERIVED。

probe/result type、constraint compatibility、independence与derived不计验证票等判据沿用本计划§7；这些是object semantic validation，不是serializer schema。

#### 4.6.4 limits与build identity

`ExtractionLimits`是immutable Java object，revision 1 exact fields：

```text
maxFacts
maxProbesPerFact
maxRootArtifacts
maxArtifactBytes
maxTotalArtifactBytes
maxArchiveEntries
maxArchiveEntryBytes
maxDecompressedBytes
maxBtfTypes
maxBtfNestingDepth
maxBtfStringBytes
maxKallsymsLines
maxKallsymsLineBytes
maxDisassemblyScanBytes
maxDisassemblyMatches
maxExpressionNodes
maxExpressionDepth
maxEvidenceDependencies
maxCandidatesPerFact
maxProviderObservations
maxProviders
maxDiagnostics
maxVerificationIssues
maxTemporaryBytes
operationDeadlineMillis
```

上述顺序同时是唯一public constructor参数顺序。revision 1 type与absolute ceiling如下；所有值minimum=1，MAX+1在读取输入规模、分配collection／buffer或遍历payload前typed拒绝：

| 字段组 | Java type | absolute MAX |
|---|---|---|
| `maxFacts` | `int` | 65,536 |
| `maxProbesPerFact` | `int` | 1,024 |
| `maxRootArtifacts` | `int` | 256 |
| `maxArtifactBytes/maxArchiveEntryBytes` | `UInt64` | 1,099,511,627,776（1 TiB） |
| `maxTotalArtifactBytes/maxDecompressedBytes/maxTemporaryBytes` | `UInt64` | 4,398,046,511,104（4 TiB） |
| `maxArchiveEntries` | `int` | 1,000,000 |
| `maxBtfTypes` | `int` | 16,777,216 |
| `maxBtfNestingDepth/maxExpressionDepth` | `int` | 256 |
| `maxBtfStringBytes/maxDisassemblyScanBytes` | `UInt64` | 1,073,741,824（1 GiB） |
| `maxKallsymsLines` | `int` | 100,000,000 |
| `maxKallsymsLineBytes` | `UInt64` | 1,048,576（1 MiB） |
| `maxDisassemblyMatches/maxProviderObservations` | `int` | 1,048,576 |
| `maxExpressionNodes/maxDiagnostics` | `int` | 65,536 |
| `maxEvidenceDependencies/maxCandidatesPerFact/maxProviders` | `int` | 4,096 |
| `maxVerificationIssues` | `int` | 1,024 |
| `operationDeadlineMillis` | `long` | 604,800,000（7 days） |

`ExtractionLimits` itself必须先用fixed scalar comparisons通过本表，之后才可把任一值用于allocation／loop bound；UInt64 ceiling用unsigned compare。cross-field还要求`maxArtifactBytes<=maxTotalArtifactBytes`、`maxArchiveEntryBytes<=maxDecompressedBytes`。object verifier另有不受caller limits放大的`OBJECT_GRAPH_HARD_MAX_NODES=2_097_152`与`OBJECT_GRAPH_HARD_MAX_DEPTH=256`：先shallow取得并验证两份limits，再以iterative stack遍历；每次push前递增node/depth计数，超限只生成`object.limit`，不递归、不继续扩展该branch。每个list先检查constructor已冻结的`PUBLIC_LIST_HARD_MAX`和effective per-field limit，再迭代。

verification issues最多收集`maxVerificationIssues`项；在report snapshot与expectation两份limits通过各自absolute scalar检查、但尚未证明structural equality时，allocation／收集上限取两者`maxVerificationIssues`的较小值；两份limits exact相等后该值自然等于accepted effective limit。检测到更多问题时停止普通issue收集，并把最后一个槽固定为`ReportVerificationIssue(code=verification.issue_limit, objectPath=$)`，随后按§4.6.5 comparator排序。任一份`maxVerificationIssues`无效／超absolute ceiling时，它不能控制allocation，只返回一个`ReportVerificationIssue(code=object.limit, objectPath=$.report.request.effectiveLimits.maxVerificationIssues)`，若无效值来自expectation则path为`$.expectation.effectiveLimits.maxVerificationIssues`；两份均无效时最多构造这两项，并按§4.6.5 comparator输出。K1不猜production defaults，test显式构造；K2只有真实Android测量后才能增加standard factory。K2在首个Maven release前从revision-1 `ExtractionLimits`删除已实现但因单次调用只执行一个provider而失去含义的`maxConcurrentProviders`字段、constructor参数和accessor，并同步调整validator、equality及合成fixture；report/expectation仍以修改后的同一limits结构做exact比较。旧`maxCanonicalReportBytes`删除，因为library不产生report bytes；对象规模由上述limits、object hard cap与§4.6.3 String ceiling共同限制。若真实parser证明预算不足，须修订object model并审查，不能读取未进入effective limits的环境配置。

`ExtractorBuildIdentity`保留为Java value object：

```text
DistributionKind distributionKind
String rootCoordinate
String version
String sourceCommit (nullable)
SourceTreeState sourceTreeState
```

`DistributionKind=RELEASE/LOCAL`，`SourceTreeState=CLEAN/DIRTY/UNKNOWN`。主API coordinate固定 `io.github.nickji2019:kernel-symbol-extractor`；§3.1 的发布集合同version/build identity。RELEASE必须non-SNAPSHOT、non-null commit、CLEAN tree；LOCAL不能被projector当release。

Gradle生成的 `build-identity.json` 是library自身Maven build metadata，不是request/report格式，也不构成caller data serializer。K3-R后public build identity不含manifest摘要，生成JSON也已删除重复的dependency-lock digest；JSON只记录group、artifact、version、commit、tree state与modules，不包含自身、container或dependency-lock的摘要。K6不再新增signed `publication-set.json`，发布产物集合由既有POM／Gradle metadata／签名与Maven publisher的checksum对应。API不提供caller override或通用JSON codec；platform facade/engine从generated class/resource取得identity并注入report。

strict dependency lock仍由Gradle锁定与实际依赖图校验，不再重复散列进build identity。K1 engine曾以同版本coroutines core/test作为runtime依赖；K2同步改单provider调用后移除不再使用的coroutines。API POM保持零runtime dependency。

#### 4.6.5 report、evidence ledger与稳定对象顺序

`KernelExtractionReport`不再是可持久化envelope，只是immutable Java result object：

```java
public final class KernelExtractionReport {
    int modelRevision;
    ExtractorBuildIdentity producer;
    RequestSnapshot request;
    KernelIdentity identity;
    List<ArtifactIdentity> artifacts;
    EnvironmentReport environment;
    List<ProviderRun> providerRuns;
    List<ResolvedFact> facts;
    List<ExtractionDiagnostic> diagnostics;
}

public final class RequestSnapshot {
    ExtractionRequestSet requestSet;
    ExtractionLimits effectiveLimits;
}

public final class ResolvedFact {
    FactId id;
    FactResolution resolution;
}
```

`modelRevision=1`只版本化Java object semantics，不承诺任何JSON/Proto/database schema。report嵌入完整defensive-copied request snapshot，而不是 `canonicalRequestSha256`；accepted expectation用structural equality比较完整request与effective limits。同ID但任一fact/probe/constraint/policy不同即不相等。report没有library-owned byte digest；调用者若导出或签名，只能对自己的format bytes负责。

identity/evidence exact object与唯一constructor字段为：

- `KernelIdentity(ArchitectureId architectureId, Endianness endianness, int wordSizeBits, IdentityBindingState binding, List<KernelIdentityClaim> claims)`；`wordSizeBits`只允许32或64，claims至少一项，BOUND至少含一个STRONG claim；
- `KernelIdentityClaim(IdentityClaimId id, StableCode kind, String value, IdentityClaimStrength strength, List<ArtifactId> artifactIds)`；artifactIds至少一项，kind/value/strength受§4.6.3 closed表约束；
- `ArtifactIdentity(ArtifactId id, ArtifactKindId kind, SourceKindId sourceKind, ArtifactDisposition disposition, UInt64 byteCount, Sha256 sha256, ArtifactParent parent nullable, List<IdentityClaimId> identityClaimIds)`；byteCount>0且不超过effective `maxArtifactBytes`；
- `ArtifactParent(ArtifactId artifactId, UInt64 offset, UInt64 length)`；length>0，`offset+length`checked且不超过parent byteCount，parent graph无self/cycle；
- `EnvironmentReport(List<SourceCapability> capabilities)`；
- `SourceCapability(SourceId sourceId, SourceKindId sourceKind, SourceCapabilityState state, ArtifactId artifactId nullable)`；
- `ComponentBuildIdentity(ComponentId componentId, String version, Sha256 buildIdentityManifestSha256)`；
- `ProbeRef(FactId factId, int probeIndex)`；probeIndex>=0且小于对应fact probe count；
- `ObservationRef(ProviderId providerId, ObservationId observationId)`；
- `EvidenceCandidate(EvidenceId id, FactId factId, FactValue value, EvidenceFamily family, ProviderId providerId, RecipeId recipeId, List<ArtifactId> artifactIds, EvidenceLocation location, List<ObservationRef> dependencies, ComponentBuildIdentity componentBuild)`；non-DERIVED candidate至少一项artifact，DERIVED candidate至少一项dependency；
- `ProviderRun(ProviderId providerId, EvidenceFamily family, ComponentBuildIdentity componentBuild, ProviderApplicabilityReport applicability, ProviderTerminalState terminalState, List<ProviderObservation> observations)`；即使run没有Candidate，component identity仍由report携带并与expectation exact比较；
- `ExtractionDiagnostic(DiagnosticSeverity severity, StableCode code, FactId factId nullable, ProviderId providerId nullable, ArtifactId artifactId nullable, StableCode detailCode)`。

这些support type同属model revision 1，exact定义为：

- `Endianness=LITTLE/BIG`；`IdentityBindingState=BOUND/PARTIAL`；`ArtifactDisposition=ACCEPTED/QUARANTINED`。mismatch不伪造成第三种kernel identity，而由QUARANTINED artifact与diagnostic保留；candidate只能引用ACCEPTED artifact；
- `IdentityClaimStrength=STRONG/WEAK`；claim按§4.6.3 closed kind/value grammar验证，不把WEAK-only claims升级为BOUND；
- `SourceCapabilityState=ABSENT/DENIED/REDACTED/EMPTY/CORRUPT/UNSUPPORTED/AVAILABLE`；只有AVAILABLE可带artifactId，其他state必须为null；
- `EvidenceFamily=TYPE_INFO/SYMBOL_TABLE/CODE_ANALYSIS/RUNTIME_OBSERVATION/IMAGE_METADATA/DERIVED`；DERIVED永不计independent票；
- `ProviderApplicabilityReport`为sealed `Applicable`或`NotApplicable(StableCode reason)`；`ProviderTerminalState=NOT_APPLICABLE/COMPLETED/FAILED`。每个ProviderExpectation的probeRefs非空；report为每个expected ordinary provider保留一个run，run的provider/family/component/applicability必须与expectation exact相等。NotApplicable必须对应NOT_APPLICABLE且observations为空；Applicable的每个expected ProbeRef必须至少有一个带相同non-null ProbeRef的terminal observation且不得出现extra ProbeRef。Applicable run在没有任何`ProviderObservation.Failed`时只能是COMPLETED，在至少有一个Failed时只能是FAILED；nullable ProbeRef只允许额外的provider-wide Miss/Unavailable/Failed记录，永不代替逐ProbeRef terminal coverage；
- `DiagnosticSeverity=INFO/WARNING/ERROR`；diagnostic的fact/provider/artifact可nullable，但code/detailCode非空且无自由文本payload；
- `ComponentBuildIdentity`字段为`ComponentId componentId/String version/Sha256 buildIdentityManifestSha256`；同一componentId只出现一次。

`KernelIdentityClaim.kind`在Java object中使用`StableCode`而非raw String。其余字段使用本节列出的ID/value object、enum与nullable规则，不允许`Object`、generic map或格式树替代。

`EvidenceLocation` exact variants与数值范围为：

- `ArtifactByteRange(ArtifactId artifactId, UInt64 offset, UInt64 length)`：length>0，checked end不超过对应artifact byteCount；
- `FunctionOffset(ArtifactId artifactId, String symbolName, UInt64 functionStart, AddressSpace addressSpace, UInt64 instructionOffset, int byteLength)`：instructionOffset unsigned，byteLength=1–1,048,576，`functionStart+instructionOffset+byteLength`逐步checked；
- `LiveRecord(SourceId sourceId, UInt64 recordIndex)`：0-based，必须小于该source kind适用的effective record limit；没有更窄source limit时使用`maxProviderObservations`；
- `Derived(ProbeRef probeRef)`：直接指向request object中的derived probe，不暴露serializer hash。

`ProviderObservation` exact variants为 `Candidate(ObservationId observationId, ProbeRef probeRef, EvidenceCandidate candidate)`、`Miss/Unavailable/Failed(ObservationId observationId, ProbeRef probeRef nullable, StableCode code)`。report object中不存在Cancelled observation；provider-local budget耗尽是`Failed(code=limit.exceeded)`。

所有public list均owned/unmodifiable。request semantic list保留caller顺序；set-like output list由engine按以下完整comparator产生，verifier要求相同顺序且拒绝duplicate／key collision，不静默排序修复不可信report：

| list | comparator与唯一性 |
|---|---|
| identity claims | `claim.id.value`；ID唯一 |
| claim artifact IDs | `artifactId.value`；元素唯一非空 |
| artifacts | `artifact.id.value`；ID唯一 |
| artifact claim IDs | `claimId.value`；元素唯一 |
| capabilities | `sourceId.value`；SourceId唯一 |
| provider runs | `(family.name,providerId.value)`；ProviderId全局唯一 |
| observations | `observationId.value`；run内唯一 |
| candidate artifact/dependency IDs | artifact按`artifactId.value`；dependency按`(providerId.value,observationId.value)`；各自元素唯一，dependency不得self |
| report facts | `factId.value`；key set exact等于request |
| verification families/recipes | `enum.name`／`recipeId.value`；元素唯一，DERIVED不得计票 |
| resolution／conflict-group evidence IDs | `evidenceId.value`；各自元素唯一；同一evidence只进入其exact-value group |
| missing observation refs | `(providerId.value,observationId.value)`；pair唯一闭合 |
| invalid reason codes | `StableCode.value`；唯一非空 |
| conflict groups | `FactValueComparator`；value唯一且至少2组 |
| diagnostics | `(severity.name,code,factId,providerId,artifactId,detailCode)`；全字段tuple，exact duplicate拒绝 |
| expectation component builds | `componentId.value`；ComponentId唯一 |
| expectation providers／其probe refs | provider按`(family.name,providerId.value)`且ProviderId唯一；每个probeRefs按`(factId.value,probeIndex)`唯一排序，component必须出现在component builds |
| verifier issues | `(objectPath,code.value)`；exact duplicate拒绝 |

所有String比较使用unsigned UTF-8 byte lexicographic order；tuple中的nullable字段统一`null < non-null`，不得使用locale、default charset或identity hash。`FactValueComparator`按固定variant rank `UNSIGNED/SIGNED/FLAG/TEXT/ADDRESS/OFFSET`，再按unsigned/signed/boolean/UTF-8 string以及space/base enum name比较；该comparator只服务object determinism／verification，不定义caller export bytes。

global evidence ID仍由coordinator生成：`ev.<sha256(length-prefixed UTF-8 providerId, observationId)>`。Derived recipe ID使用internal type-tagged、length-prefixed expression-tree semantic fingerprint；该fingerprint无public encode/decode API，不接受caller bytes，也不承诺等于任何外部序列化hash。

#### 4.6.6 reconciliation与total outcome

`FactResolution` exact variants与support object为：

- `VerifiedCrossMethod(FactValue value, List<EvidenceId> evidenceIds, VerificationSummary verification)`
- `CorroboratedSameMethod(FactValue value, List<EvidenceId> evidenceIds, VerificationSummary verification)`
- `SingleSource(FactValue value, List<EvidenceId> evidenceIds, VerificationSummary verification)`
- `Missing(List<ObservationRef> observationRefs)`
- `Conflict(List<ConflictValueGroup> valueGroups)`
- `Invalid(List<StableCode> reasonCodes, List<EvidenceId> evidenceIds)`
- `ConflictValueGroup(FactValue value, List<EvidenceId> evidenceIds)`是ordinary final class；每组evidenceIds非空且只引用该value，valueGroups至少2项、按`FactValueComparator`唯一排序；
- `VerificationSummary(boolean policySatisfied, List<EvidenceFamily> independentFamilies, List<RecipeId> independentRecipeIds)`；两list均set-like排序且DERIVED不允许出现。

前三种resolution的evidenceIds非空；Missing可在全部provider NotApplicable时为空；Invalid的reasonCodes非空，evidenceIds可为空但存在时必须闭合。`VerificationSummary`与resolution strength分离。任一candidate违反type/coordinate/constraint/identity/dependency即整个fact `Invalid`，不能丢坏票；无candidate为Missing；全部有效值exact相等才判strength；两个不同值即Conflict，即使2:1也不多数表决。Derived依赖可追溯但永远不提高independent family/recipe count。

`ExtractionOutcome` exact variants保持Java object：

- `Completed(KernelExtractionReport report, ReportExpectation expectation)`
- `Rejected(RejectionStage stage, ExtractionFailure failure)`
- `Failed(FailureStage stage, ExtractionFailure failure)`
- `Cancelled(CancellationReason reason)`

`RejectionStage=REQUEST_VALIDATION/INPUT_ACQUISITION`；`FailureStage=IDENTITY/NATIVE_INTEGRITY/NATIVE_INITIALIZATION/COORDINATION/RECONCILIATION/CLEANUP/INTERNAL_INVARIANT`，删除旧SERIALIZATION stage；`CancellationReason=CALLER_REQUEST/OPERATION_DEADLINE`。`ExtractionFailure(StableCode code, StableCode detailCode)`使用§4.6.3 closed failure code与opaque detailCode；exact stage→code映射依次为`REQUEST_VALIDATION→request.invalid`、`INPUT_ACQUISITION→input.acquisition_failed`、`IDENTITY→identity.mismatch`、`NATIVE_INTEGRITY→native.identity_mismatch`、`NATIVE_INITIALIZATION→native.initialization_failed`、`COORDINATION→coordination.failed`、`RECONCILIATION→reconciliation.failed`、`CLEANUP→cleanup.failed`、`INTERNAL_INVARIANT→internal.invariant`，不相容由verifier以`state.invalid`拒绝。

K2改定后，上述`ExtractionOutcome`只代表无状态`merge`产生的最终report或merge自身失败；不再代表一次provider调用。一次调用返回新的Java sealed `ProviderOutcome`：`Completed(ProviderEvidence evidence)`、`Rejected(RejectionStage stage, ExtractionFailure failure)`、`Failed(FailureStage stage, ExtractionFailure failure)`、`Cancelled(CancellationReason reason)`。caller以本次调用参数识别非Completed属于哪个所选provider；这样null kind也能在调用source前typed拒绝。普通provider取证失败属于`Completed`中的`ProviderTerminalState.FAILED`及逐probe Failed observation，只有输入/身份/资源/内部执行失败才用外层非Completed。`ProviderEvidence`是不可变中间证据对象，含所选`ProviderKind`、`RequestSnapshot`、producer/component identities、完整同批`KernelIdentity`、artifact graph、`EnvironmentReport`、恰好一个`ProviderExpectation`和`ProviderRun`、diagnostics；它不含`ResolvedFact`，不能作为最终profile输入。

`ProviderEvidence`唯一public constructor及同名accessor按以下顺序定义；所有list遵守§4.6.2的非空、元素检查、defensive copy与稳定结构相等：

```java
ProviderEvidence(int modelRevision, ProviderKind kind,
    ExtractorBuildIdentity producer, RequestSnapshot request,
    List<ComponentBuildIdentity> componentBuilds, KernelIdentity identity,
    List<ArtifactIdentity> artifacts, EnvironmentReport environment,
    ProviderExpectation expectation, ProviderRun run,
    List<ExtractionDiagnostic> diagnostics)
```

**K2阶段历史决议（revision-1，K3b revision-2起由§13取代）。** `modelRevision`与最终report使用同一受支持revision。`kind`须与`expectation.providerId/family`及`run.providerId/family`的内置映射一致；`expectation`与`run`只描述这一kind。共同准备冻结完整root来源/身份声明；provider后来发现的子产物只增加证据provenance，不改变本次共同`KernelIdentity`的任何字段或共同根的`identityClaimIds`。若该子产物必须提供身份声明，须先在对应provider实现批次把有界识别纳入所有调用共同执行的准备阶段，再允许merge比较。外部重建的`ProviderEvidence`在merge时按K1 object graph hard caps重新快照和验证，不能凭public constructor视为可信。

`ProviderKind`是首发内置provider的public Java enum，固定`BTF/SYMBOL/ARM64_DISASSEMBLY`，各自映射§6.1唯一provider ID与family。它只用于显式选择，不能注入任意实现；尚未在当前版本实现的kind返回typed`Rejected(REQUEST_VALIDATION, ExtractionFailure(request.invalid, provider.unavailable))`，其中`provider.unavailable`只作为opaque detailCode，不作为closed primary code；不伪造NotApplicable证据。K3–K5逐批启用对应实现，首个Maven release前按发布矩阵验证。§6.1的kernel metadata仅作后继候选；当前公共`ProbeSpec`没有相应请求类型，K2不为它新增占位provider或事实。

每个内置kind的完整请求覆盖集合由`ExtractionRequestSet`和受支持descriptor revision的封闭`ProbeSpec → ProviderKind`映射推导，不能由provider或caller声明覆盖范围。revision 1中`BtfMemberOffset/BtfTypeSize/BtfEnumValue → BTF`、`SymbolAddress → SYMBOL`、`DerivedExpression → merge中的engine.derived`；`ARM64_DISASSEMBLY`在K5增加`Arm64InstructionCapture`并提升descriptor revision前不可运行。`extract`在打开source前拒绝没有对应ProbeRef的kind，使用`Rejected(REQUEST_VALIDATION, ExtractionFailure(request.invalid, provider.no_requested_probes))`；`NotApplicable`仍保留该kind由完整request推导的全部ProbeRef，只是不产生observation。K2的`merge`及production `ReportVerifier`复用同一封闭映射，按`(factId, probeIndex)`重算每份证据／最终expectation的exact ProbeRef集合，缺项或额外项分别typed拒绝／给出`expectation.mismatch`；`engine.derived`另按derived expression规则核验。K1任意fake-provider fixture只作迁移测试入口，不扩张production内置映射。

单次`extract`的调用线程中断或deadline到达时，engine在当前有限调用返回后的检查点停止，resource cleanup成功后返回`ProviderOutcome.Cancelled`，cleanup失败返回`ProviderOutcome.Failed(CLEANUP)`。调用者的`ArtifactSource`及lease遵守§K2输入合同，因中断抛异常时保留interrupt标志；engine先检查该标志再按普通source/provider失败分类，不把取消误报为来源失败。cleanup期间暂存并清除interrupt标志，在返回前恢复。非`ProviderOutcome.Completed`不返回部分`ProviderEvidence`；`merge`非`ExtractionOutcome.Completed`不返回部分report／expectation。

#### 4.6.7 object-only ReportVerifier

public verifier只接受Java object：

```java
public final class ReportExpectation {
    ExtractionRequestSet requestSet;
    ExtractionLimits effectiveLimits;
    ExtractorBuildIdentity producer;
    List<ComponentBuildIdentity> componentBuilds;
    List<ProviderExpectation> providers;
    KernelIdentity identity;
    List<ArtifactIdentity> artifacts;
}

public final class ProviderExpectation {
    ProviderId providerId;
    EvidenceFamily family;
    ComponentBuildIdentity componentBuild;
    ProviderApplicabilityReport applicability;
    List<ProbeRef> probeRefs;
}

public final class ReportVerificationIssue {
    StableCode code;
    String objectPath;
}

public interface ReportVerifier {
    ReportVerificationResult verify(
        KernelExtractionReport report,
        ReportExpectation expectation
    );
}
```

`ReportExpectation`在K1由单次accepted-session产生；K2改为由无状态`merge`在验证全部提交的`ProviderEvidence`的共同请求、输入身份、producer与limits之后构造静态收据。它只列caller提交的provider，每个provider的exact ProbeRef集合由§4.6.6的request＋kind映射重算并与中间证据比较，component identity与动态applicability来自该次已验证的中间证据；K1的`PreparedExtraction` fixture继续作为历史测试入口。它与report重复request／identity／artifact／provider plan，用于核对本次合并提交集合的静态身份；Applicable provider的每个expected ProbeRef必须在当前report至少有一个带相同non-null ProbeRef的terminal observation，extra／缺失probeRef拒绝，nullable provider-wide observation不能满足该coverage。它不含observation count/value、environment动态结果、最终ledger或report commitment，不能证明同一ProbeRef下的某个candidate没有被整体删除／替换。expectation随最终`ExtractionOutcome.Completed`一起作为Java object返回；caller可以为test或外部格式重建相同object，但持久化时两对象的真实性、完整性与相互绑定完全由caller保护。

`ReportVerificationResult`为sealed Java object：`Verified`无字段，`Rejected(List<ReportVerificationIssue> issues)`至少一项并按§4.6.5排序；它不复用session `ExtractionOutcome.Rejected`，也不抛异常传达不可信report。

`:engine` 内部 `EngineReportVerifier` 是该interface的唯一production implementation，依赖共享snapshot/validator/derived evaluator/reconciler；它不进入public package，也不允许caller替换进extractor session。K1 engine test直接验证该implementation。K2冻结public facade时，Android facade经§3.1唯一`EngineBridge`取得该实现，并以 `ReportVerifier reportVerifier()` 暴露同一实例；caller只看Java interface，实际runtime classpath由Android facade传递带入engine。只依赖API JAR的consumer可以处理DTO和声明verifier依赖，但不能在缺少platform implementation时声称完成semantic verification。

`objectPath`使用format-neutral grammar：root为`$`，其后第一段固定为`.report`或`.expectation`以区分两个输入，后续property为`.javaPropertyName`，list index为`[decimal]`，例如`$.report.providerRuns[0].observations[2]`；仅不归属于任一输入节点的全局截断issue使用裸`$`。它不是JSON Pointer且不表示caller export格式。

verifier对caller构造／外部格式重建的object一律不信任，顺序固定：

1. defensive snapshot整个report/expectation graph；以identity-based visiting set拒绝object reference cycle、mutable-read drift、null、unknown implementation、非法model/descriptor revision、超过limits与非法state组合；
2. structural exact比较完整request object、effective limits、producer、component builds、kernel identity和artifact identity；对内置ordinary provider另按受支持revision的request＋kind封闭映射重算expected ProbeRef集合，并与expectation exact比较，缺项／额外项给出`expectation.mismatch`；只按request条件允许唯一`engine.derived` run；
3. 验证run的provider/family/component/applicability与expectation exact相等，Applicable provider的expected ProbeRef逐项至少一个带同一non-null ProbeRef的terminal observation、nullable provider-wide observation不计coverage、NotApplicable无observation且没有额外ProbeRef，再从当前report中仍存在的全部Candidate observation重建ledger，验证provider/family/component注入、EvidenceId、accepted artifact与dependency DAG；resolution不得隐藏当前ledger中存在的candidate；
4. 按fact dependency topological order，以与coordinator相同pure evaluator重建derived observations/candidates；
5. 用同一 `EvidenceReconciler` 从全部accepted candidates重算type/coordinate/constraint、conflict、independence、strength、policy与完整 `List<ResolvedFact>`；
6. 对不能由静态expectation重建的environment、ordinary observations与diagnostics只验证state/ref/limit/order，不声称重获其原始完整集合；再用这些已验证dynamic snapshots、重建后的ledger/derived/facts及静态identity构造semantic comparison graph，要求与report exact structural equality且排序满足§4.6.5。若conflict candidate仍在当前ProviderRun ledger却被resolution隐藏、strength/policy伪造、derived dependency错误、expected provider run被删、build identity错误或implementation unknown，全部Rejected。

verifier的证明边界固定为“当前完整object graph／当前ledger的语义自洽 + 合并提交集合的静态身份／ProbeRef coverage核对”，不证明caller JSON/database/Binder bytes的真实性，也不证明environment、ordinary observations/candidates、diagnostics等dynamic结果相对原执行的完整性。若攻击者从同一ProbeRef的两个conflicting Candidate observations中整体删除一个，并同步把Conflict改成由剩余ledger正确推出的SingleSource，semantic verifier允许该coherent object graph；对environment或diagnostics做同样保持引用/state自洽的coherent rewrite亦不在其证明范围。caller-authenticated envelope／record必须在object重建前拒绝这些byte/record删改。K7必须按“caller真实性／完整性验证 → 重建report+expectation → facade verifier → backend projector”顺序设计，不得把后两步冒充第一步。

#### 4.6.8 internal provider/coordinator shape

K1 internal `EvidenceProvider`/registry、`PreparedExtraction`、`ProviderContext`均不公开。K2 的同步`extract`只解析一个`ProviderKind`对应的descriptor并判定其applicability；`NotApplicable`形成该provider的terminal run，`Applicable`只collect该provider全部适用probe/recipe。单个provider的普通失败形成该provider的typed terminal Failed observation；不会隐式启动其它provider。`ProviderEvidence`包含恰好一个run和该run的expectation；`merge`校验caller提交的全部中间证据，再按§4.6.5稳定顺序组装最终report。

provider与public ledger之间只有一条internal draft contract：

```kotlin
internal data class ProviderResult(
    val observations: List<ProviderObservationDraft>,
)

internal sealed interface ProviderObservationDraft {
    val observationId: ObservationId

    data class Candidate(
        override val observationId: ObservationId,
        val probeRef: ProbeRef,
        val value: FactValue,
        val recipeId: RecipeId,
        val artifactIds: List<ArtifactId>,
        val location: EvidenceLocation,
        val dependencies: List<ObservationRef>,
    ) : ProviderObservationDraft

    data class Miss(
        override val observationId: ObservationId,
        val probeRef: ProbeRef?,
        val code: StableCode,
    ) : ProviderObservationDraft

    data class Unavailable(
        override val observationId: ObservationId,
        val probeRef: ProbeRef?,
        val code: StableCode,
    ) : ProviderObservationDraft

    data class Failed(
        override val observationId: ObservationId,
        val probeRef: ProbeRef?,
        val code: StableCode,
    ) : ProviderObservationDraft
}
```

draft不能设置global EvidenceId/factId/providerId/family/componentBuild。单次coordinator按选定provider descriptor和mandatory candidate ProbeRef注入metadata并生成稳定ID。单次调用完成run-local ID/probe/budget/payload validation，形成一个`ProviderEvidence`；跨provider observation index、dependency target/kind/SCC与quarantine fixed-point由`merge`在看到全部提交证据后执行，不能把跨调用暂时dangling的ref提前判为失败。malformed run丢弃原payload，并按该provider expectation中排序后的每个ProbeRef各产一个engine-owned `Failed(probeRef=<expected>, code=provider.contract_violation)`；第N项的observation ID exact为`engine.provider_failed.`后接N的zero-based ASCII decimal。不得只产一个nullable provider-wide failure而留下未终结probe。provider exception与在任何probe结果前发生的provider-local fatal同样为所有expected ProbeRef生成该确定性Failed集合；caller另行发起的provider调用不受影响。该合成数量在本provider执行前计入`maxProviderObservations`预算，无法容纳时该次调用在运行provider前typed失败。

`engine.derived`只在`merge`注册唯一internal descriptor并提交相同draft，经过相同materializer；无derived probe时run不存在。对caller提供的证据，缺失/跨provider dangling ref由merge拒绝；对刚由library生成且在相同已提交证据集合内仍dangling的ref是INTERNAL_INVARIANT。

单次`extract`只在本provider terminal且资源按owner逆序cleanup成功后交付不可变`ProviderEvidence`。`merge`在选定provider证据齐全且通过共同身份/对象图核验后构造dependency DAG，按FactId顺序reconcile并构造最终`KernelExtractionReport`与`ReportExpectation`。没有serialization/final-byte阶段，也没有report byte cache。

#### 4.6.9 历史 replacement bootstrap、文件面与K1 gates

旧 KMP 五坐标和 CLI skeleton 的构建证据留作历史。G1R 实施时采用以下四模块，当前首发范围见 §3.1 与 §13：

- `settings.gradle.kts` modules exact为 `:api/:engine/:android/:jvm`；
- 删除旧空 `:library/:capstone-android/:capstone-jvm/:cli` module build文件／目录，不留副本、alias或兼容wrapper；
- `:api` 使用 `java-library`，artifact=`kernel-symbol-extractor`；
- `:engine` 使用Kotlin/JVM，artifact=`kernel-symbol-extractor-engine`，只由platform facade传递消费；
- `:android` 使用Android library，artifact=`kernel-symbol-extractor-android`；
- `:jvm` 使用Java/Kotlin JVM，artifact=`kernel-symbol-extractor-jvm`；
- 四坐标同version/build identity，重新执行POM、sources/Javadoc、metadata/checksum/signing rehearsal与空缓存isolated Java/Android consumer；旧五坐标PASS不外推。

K1 production允许写入：

- `api/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/**` 的本节object model；
- `engine/src/main/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/**` 的snapshot/validator/`EngineReportVerifier`/provider/reconciler/coordinator/fingerprint；
- `api/src/test/**`、`engine/src/test/**`、独立 `samples/java-consumer` 与 `samples/android-consumer`；
- Gradle dependency locks、generated build identity producer，以及必要计划／README／NOTICE同步。

K1禁止写入真实parser/input/facade/native、Android service、desktop loader、CLI、serialization/exporter、GhostLock production source、publication upload/tag/release。实现gate：

1. `javac` isolated consumer只依赖staged API JAR，按API dump逐一调用每个revision-1 class／nested variant的唯一constructor或factory、读取／比较object并编译引用`ReportVerifier` interface；负向API scan拒绝额外builder/overload/no-arg constructor。`:engine` test调用唯一`EngineReportVerifier`实现；API POM和`jdeps`无Kotlin/coroutines/Android/JNA/Capstone；
2. constructor defensive copy与`ModelConstructionException`的null/null-element/list-hard-max证明；每个limit与bounded int/UInt64/location/string/list覆盖0/1/MAX/MAX+1，另覆盖unpaired surrogate、UTF-8 ceiling±1、closed unknown claim/failure/issue code、opaque unknown provider code、all enum/sealed variants、cycle/mutable-read/unknown implementation。`maxVerificationIssues`覆盖1/MAX/overflow terminal issue，任何拒绝均断言exact typed code/path；
3. randomized provider completion与caller collection insertion重复运行，report object structural equality、list order与hashCode完全相同；
4. all-applicable scheduling、no short-circuit、provider exception isolation、contract-violation quarantine与derived同一materializer；contract violation／provider fatal按排序后的每个expected ProbeRef合成exact Failed且数量预检，COMPLETED/FAILED状态与Failed observation双向一致；
5. 1/2/2+1 candidate、cross-family、same-family、derived、coordinate/identity mismatch exact resolution；candidate仍在ledger但被SingleSource隐藏、expected ProbeRef无non-null terminal observation、nullable provider-wide observation冒充coverage、extra ProbeRef、provider run component mismatch、fake strength/policy、wrong dependency/provider/build/model revision全部被object verifier拒绝；另测“同一ProbeRef保留一条candidate、删除另一条并同步改resolution”为semantic verifier可接受的coherent graph，明确只能由caller-authenticated persistence gate拒绝；
6. K1历史gate曾以显式取消、deadline和parent Job取消验证children joined、resource order与0 report／expectation；K2替换为调用线程中断、deadline和同步清理验收；
7. source/API scan确认无KMP、CLI、codec/serializer/exporter、Path/File/URI/PFD、GhostLock/CVE/profile、Capstone/JNA/native pointer及public callback SPI；
8. K1 首次验收复跑当时 G1R 四坐标本地发布门。首发调整后按 §13 重新验证。真实 parser/image/native/device 独立取证。

## 5. Artifact 获取、环境探测与 identity binding

### 5.1 支持的输入

K2 的 Java `ExtractionInput` object 支持三种组合：

1. `OfflineArtifacts`：caller提供代表boot/vendor_boot、raw Image、vmlinux、BTF、System.map/kallsyms、OTA ZIP/payload内容的bounded `ArtifactSource` objects；
2. `LiveSnapshots`：caller先读取live BTF/kallsyms/iomem与kernel metadata，再以immutable snapshot/source objects传入；library不自行打开 `/sys`／`/proc` path；
3. `Hybrid`：offline image + live snapshot，但必须先证同一 kernel build。

所有输入object统一成只读 `KernelArtifactSet`。每个 `ArtifactRef` 保存：

- artifact kind 与 source kind；
- content fingerprint；
- 可重复读取的 bounded byte source；
- caller source read／engine parse capability 状态；
- kernel identity evidence；
- parent artifact 与 byte range（例如 boot 中的 Image、Image 中的 BTF）。

### 5.2 探测caller提供的source object，不扫描路径

caller声明required root与optional discovery source objects；engine对每个已提供或明确不可提供的潜在来源记录以下互斥状态：

```text
ABSENT
DENIED
REDACTED
EMPTY
CORRUPT
UNSUPPORTED
AVAILABLE
```

具体规则：

- caller提供的kallsyms snapshot全零地址为 `REDACTED`，不能提供 address candidate；
- caller source object报告授权／读取失败为 `DENIED`；library不接收path去自行重试；
- 独立BTF来源本身格式损坏时该来源为`CORRUPT`；已识别boot/Image内嵌BTF的type解析失败则保留外层来源`AVAILABLE`，由BTF provider给typed `Failed`，不写成“设备没有BTF”；
- 非 ARM64 image 让 ARM64 provider 变为 `UNSUPPORTED`，其他 provider 继续；
- explicit root object不会短路caller同时提供的embedded/live discovery objects；所有可用来源都保留为独立observation。未提供且未声明capability的OS路径不能由library猜测或扫描。

### 5.3 identity gate

```mermaid
stateDiagram-v2
  [*] --> Discovered
  Discovered --> Bound: revision-1 strong digest claims agree
  Discovered --> Partial: only one artifact or insufficient identity facts
  Discovered --> Mismatch: any strong identity fact conflicts
  Partial --> Bound: additional evidence agrees
  Partial --> Mismatch: additional evidence conflicts
  Bound --> ProviderInput
  Partial --> SingleArtifactOnly
  Mismatch --> Quarantined
  Quarantined --> [*]
```

- `uname -r`/release 字符串只能作为弱提示，不能单独把 live `/proc/kallsyms` 与 offline boot 绑定。
- revision 1强identity evidence只允许§4.6.3冻结的build-id、kernel text SHA-256与BTF SHA-256；banner/release单独只算WEAK。revision 1不承诺identity-anchor claim；provider中的symbol/disassembly anchor仍只是candidate dependency。真实K2输入若需要typed identity anchor，必须提升model revision并重新审查，不使用`anchor_tuple`字符串编码。
- `Mismatch` artifact 被隔离，不能进入同一 fact 的 consensus。
- `Partial` 可在单 artifact 内提取 candidate，但不得虚构跨 artifact 验证。

## 6. Provider 选择与单次调用边界

### 6.1 provider 集合

1. `BtfEvidenceProvider`
   - embedded BTF；
   - explicit BTF；
   - live `/sys/kernel/btf/vmlinux`；
   - type/member/enum/size。
2. `SymbolEvidenceProvider`
   - explicit System.map/kallsyms；
   - live `/proc/kallsyms`；
   - embedded kallsyms recovery，覆盖 pre-6.4、6.4+、absolute/relative/percpu variants；
   - vmlinux ELF symbol table（若提供）。
3. `Arm64DisassemblyProvider`
   - 只依赖项目自有 `Aarch64Decoder` SPI 与 immutable typed DTO；production decode 由独立 Capstone adapter 提供；
   - bounded function/region scan；
   - typed instruction pattern、capture 与受限 data-flow；
   - 不执行外部 `objdump`，不解析工具文本。
4. `KernelMetadataProvider`（后继候选，首发不作为可选`ProviderKind`）
   - release/build-id/banner/image layout/FDT/iomem 等只读事实；
   - 当前`ProbeSpec`没有相应事实请求类型；若真实caller提出需求，另批设计其请求和证据合同。公共准备阶段读取的metadata只用于输入/内核身份，不伪装成该provider的fact observation。

首发`ProviderKind`到报告身份的映射固定为：

| kind | ProviderId | EvidenceFamily | 首个实现批 |
|---|---|---|---|
| `BTF` | `engine.btf` | `TYPE_INFO` | K3 |
| `SYMBOL` | `engine.symbol` | `SYMBOL_TABLE` | K4 |
| `ARM64_DISASSEMBLY` | `engine.arm64_disassembly` | `CODE_ANALYSIS` | K5 |

### 6.2 单次只执行指定 provider；caller 协调，library 合并

`extract(providerKind, requestSet, input)` 对caller阻塞，只运行§6.1中被选定的一个provider。provider可读取同类的多个来源并完成该provider全部适用probe/recipe；首个candidate不使它内部短路。内部可在本次调用范围内并行处理独立工作，但所有任务必须在返回前完成或取消并收束；不公开异步会话，也不自动转去其它provider。GhostLock决定选择哪些provider、调用顺序、调用所在的线程、重试和取消；不同调用的资源与状态互不共享。调度和禁止轮询的现行约束见§13。

```mermaid
flowchart LR
  CALLER[Caller selects provider and schedules call] --> EXTRACT[One blocking extract call]
  EXTRACT --> PREFLIGHT[Read and fingerprint declared inputs]
  PREFLIGHT --> ONE[Run selected provider only]
  ONE --> EVIDENCE[Immutable provider evidence]
  EVIDENCE --> MERGE[Caller invokes stateless merge]
  MERGE --> REPORT[Reconcile selected evidence into final report]
```

**K2阶段历史准备规则（K3b revision-2起由§13取代）。** 每次调用的公共准备只做受限来源读取、格式识别、根产物身份/内容摘要及kernel identity binding，以形成可比较的共同根输入快照；不会运行其它provider或生成其它family的candidate。所选provider可从同一根产物发现自己的子产物，其ID须带provider命名空间并稳定生成。每次调用重新取得并关闭独立source lease，故同一批输入会被重复读取与准备；caller须提供稳定快照。disassembly为定位区域可在自己的调用内建立有界symbol anchor索引，但不执行`SymbolEvidenceProvider`、不以它的family产证据；若caller要独立symbol证据，须单独调用symbol provider。

**K2阶段历史合并规则（K3b revision-2起由§13取代）。** caller把取得的provider证据Java对象交给`merge(requestSet, evidence)`。它只读取传入对象，不读取源、不开资源、不运行provider；先校验证据列表非空、每种provider至多一份、按request＋kind重算的完整ProbeRef集合，以及request/producer/effective limits/完整EnvironmentReport、共同根ArtifactIdentity与KernelIdentity exact一致，再把各provider子产物按稳定ID并入同一artifact graph，检查冲突、依赖、derived facts并reconcile。各份diagnostics先逐份验证，再按§4.6.5完整字段tuple取稳定并集并遵守`maxDiagnostics`；重复的公共诊断只保留一条，结果不依赖证据提交顺序。不同输入字节、来源状态、kernel identity或library build的结果不能混合；同一子产物ID若定义不同也拒绝。未提交的provider不出现在最终report，merge也不替caller决定哪些方法必需；GhostLock须在自己的request/projector门核对report中的provider集合。普通provider失败可保留为该provider的terminal Failed observation并参与合并；单次调用若顶层`Rejected/Failed/Cancelled`，caller须处理、重试或只合并其余证据作为诊断；GhostLock不得把缺少必需provider的report发布为profile。

每次`extract`保留自己的deadline和线程中断终态；`merge`是另一次阻塞的有界纯计算。caller需要跨多次调用的总截止时间时自行管理。内部不得靠循环查询任务、时钟或进度状态来等待／推进；取消和截止时间处理须服从§13的确定性完成事件与阶段边界。所有无语义list仍按§4.6.5比较器排序，不按调用完成先后或map insertion排序。

### 6.3 Android 与大文件 limits

`ExtractionLimits` 至少限制：

- request 数、每 fact probe 数；
- boot/vmlinux/OTA/payload 最大输入字节；
- ZIP entry 数、单 entry 与总解压大小；
- BTF type 数、nesting depth、string table 大小；
- kallsyms 行数与行长；
- 每条 disassembly recipe 的最大扫描字节与命中数；
- provider 总数、operation deadline、临时空间。

所有 parser 用 checked arithmetic；任何 offset+length overflow、越界、解压炸弹或 recursion 超限都生成具名 `Failed`，不截断后继续。

## 7. 交叉验证与失败语义

### 7.1 证据依赖图

每个 candidate 必须带：

- `EvidenceFamily`：`TYPE_INFO`、`SYMBOL_TABLE`、`CODE_ANALYSIS`、`RUNTIME_OBSERVATION`、`IMAGE_METADATA`；
- `ArtifactRoot`：boot、vmlinux、live snapshot、external BTF 等根；
- `dependencies`：anchor、base、slide、parent candidate；
- byte range/function/pattern hit；
- normalized value 与 coordinate space。

例：以 embedded kallsyms 的函数地址为 anchor，再从同一 Image 反汇编出的 offset，确实是 `CODE_ANALYSIS` candidate，但它依赖该 kallsyms anchor。它不能被算成对“anchor 地址”的第二张独立票；对“field offset”则可以与 BTF 的同一 semantic value比较。

### 7.2 resolution 状态

`FactResolution` 的six-variant exact Java object fields只在§4.6.6维护；本节只定义状态判据，不保留第二份API shape，也不存在library wire token。

| 状态 | 判据 | profile publication |
|---|---|---|
| `VerifiedCrossMethod` | 至少两种可比较、dependency policy 满足的方法得到同一值 | 允许，仍须 backend projector completeness gate |
| `CorroboratedSameMethod` | 同方法族的多个互不依赖且 recipe ID 不同的 witness 得到同一值；仅换 artifact root 不制造新 recipe 票 | 仅当该 fact 的 backend policy 明确允许；必须保留降级标签 |
| `SingleSource` | 只有一个有效 candidate | 默认禁止生产 profile；可输出 report |
| `Missing` | 无 candidate，保留 unavailable/miss 原因 | 禁止 required fact publication |
| `Conflict` | 两个或更多有效 candidate 归一化后不同 | 一律 fail-closed；禁止多数票 |
| `Invalid` | request、identity、normalization、constraint 或 dependency 不合法 | 禁止 publication |

`FactResolution`没有`Cancelled`：单次extract或merge取消／超时时都不产生最终report。provider-local budget exhaustion作为`Failed(code=limit.exceeded)` observation参与最终`Missing/Invalid`诊断；只有已提交的`ProviderEvidence`非空、身份一致、reconciliation成功时才可能由merge得到`Completed(report,expectation)`。

### 7.3 verification policy

Java `VerificationPolicy` sealed object variants exact为`RequireIndependentFamilies(minimum)`与`AllowIndependentRecipes(family,minimum)`，字段与判据只在§4.6.3维护。

- 不提供“first wins”或“majority wins”。
- 多个 parser 读取同一份截断 snapshot 不算多个 artifact roots。
- 旧 profile 只能作为 regression baseline，不能作为生成同一 profile 时的独立验证来源，避免循环证明。
- equality 默认 exact；只有事实本身有明确容差语义时才可声明 tolerance，kernel offset/address/size 不使用容差。

### 7.4 5.10 无 BTF

5.10 支持路径为：

1. symbol providers 恢复/读取 symbol table，定位函数与 text 边界；
2. backend 为一个 field 提供至少两个可审计、边界受限的 ARM64 recipe（若现实代码存在两个 witness）；
3. disassembly provider 保留 anchor dependencies；
4. 两个 recipe 同值时最多是 `CorroboratedSameMethod`，不能伪装成 BTF+disasm 的 `VerifiedCrossMethod`；
5. backend policy 决定该 fact 是否允许以 same-method corroboration 发布。未明确允许就保持 report-only；
6. 不存在第二 witness 时为 `SingleSource`，不得用 5.10 family default 补齐。

因此“支持无 BTF”指能实际分析并给出证据状态，不是保证每个任意字段都能自动变成 production-confirmed。

## 8. GhostLock-owned request set 与 profile projector

### 8.1 Maven library 接入 preparation plane

Kernel Symbol Extractor 只暴露单provider同步`extract(kind,request,input) → ProviderOutcome`与无状态`merge(request,evidence) → ExtractionOutcome`，不认识GhostLock package、backend membership、profile store或UI。GhostLock的production integration服从尚待用户认可的P-BACKEND-X-002/决策03：

- Host 拥有 revisioned preparation draft、provider pin、调度、取消、迟到结果丢弃与 run cutoff；
- extractor provider 以 finite job 调用固定版本 library，只发布 immutable report/document/artifact；
- backend owner 声明自己需要的输入/facts，并在 cutoff 后从批准的 frozen artifact 读取；
- request set/projector 归实际 backend/provider package，不进入 Maven library，也不在 Host 建第二份 CVE switch；
- exact provider API、manifest、execution domain 与 store 不在本轮预写；它们等决策03获用户认可后，由真实 extractor consumer 批次细化、独立审查和批准。

在 production provider 获批前，GhostLock 只允许 test/analysis 入口显式构造 request set 对 Maven release 做 report-only 验证；不得把临时直连伪装成最终 provider owner，也不得新增 `BackendSpec.extractionSpec` 作为旧设计旁路。

### 8.2 43499

后续 GhostLock 43499 consumer 的 request owner 拥有：

- 43499 需要的 symbol address；
- `task_struct`/`cred`/waiter 等 member/size；
- pselect、logger、waiter/trigger 前置条件的 ARM64 recipes；
- 43499-private geometry 与 patch predicate 所需 facts；
- 每个 fact 的 verification policy。

后续 GhostLock 43499 projector owner 拥有：

- `FactId -> native manifest field` 映射；
- backend completeness；
- vulnerability/route predicate；
- profile v3 draft 投影。

generic engine 中不得出现 `CVE-2026-43499`、`init_task`、`init_cred`、`rt_mutex_waiter` 或 43499 profile path 的字面量。共享 query 可以由 backend-side `CommonKernelAbiRequirements` 显式组合，但最终 request set 仍由 43499 owner 构造。

### 8.3 98260 两阶段

**GhostLock report-only 批：**

- `Cve98260ExtractionSpec` 声明 timer alloc/call sites、timer/slab geometry、task/cred/security layout、static symbols 与 trigger prerequisite；
- 与 `avd_61_params.h`、`a301so_515_params.h` 做逐字段 evidence diff；
- runtime-only facts（KASLR slide、trace event ID、PFN、当前 boot 的 dynamic address/calibration）明确标 `RUNTIME_DISCOVERED`，不得写入静态 request/profile；
- mismatch 输出 `Conflict`，不自动改 header。

**后续 profile/runtime migration：**

- 另立 L 级批次，先定义 native schema/manifest owner、98260 Kotlin `BackendSpec` 与 projector；
- profile 读取点只能有一个；compile-time header 在真机门后同批退役；
- 该批触及攻击关键路径，必须走 AVD/真机冷机门与 `device-gates/` 归档。

### 8.4 三种权威不得混合

| authority | 回答 | owner |
|---|---|---|
| backend/plugin parameter declaration | backend 运行时需要哪些参数 | 获批后的 backend/plugin package owner |
| `ExtractionRequestSet` | 哪些 artifact/method 能提取和验证这些 facts | GhostLock backend/provider request owner |
| native-generated manifest | profile/wire 真实允许哪些 field | native schema/export |

白盒 gate 必须证明：required `PROFILE` 参数都有 request；projector 只写 manifest field；`RUNTIME_DISCOVERED` 不被静态 extractor 伪造；有 result 但无 destination 的 fact 只留 report。

## 9. Profile projection 与 publication

```mermaid
sequenceDiagram
  participant B as GhostLock request owner
  participant A as GhostLock preparation adapter
  participant E as Generic engine
  participant P as GhostLock backend projector
  participant M as Native manifest
  participant S as Profile v3 store

  B->>A: accepted request object
  loop caller-selected provider kinds
    A->>E: extract(kind, request object, stable input objects)
    E-->>A: one ProviderOutcome after cleanup
  end
  A->>E: merge(request, completed evidence)
  E-->>A: final ExtractionOutcome with report and expectation
  A->>P: validated final report
  P->>M: validate destination and completeness
  alt all required facts satisfy policy
    P-->>A: schema-v3 draft
    A->>S: atomic publish
  else missing conflict provisional invalid
    P-->>A: publication refused with diagnostics
  end
```

本图只描述GhostLock K7/K8的后继consumer flow，不是library API对GhostLock class／process的依赖。request owner、input source adapter、provider选择/调度/重试、preparation adapter、projector、native manifest、report object的任何转换／持久化和profile store全部留在GhostLock；library每次只运行一个指定provider，并以纯Java object合并结果。

规则：

- report 比 profile 信息更丰富；provenance、conflict、parser diagnostics 不进 runtime wire。
- required fact未达policy时，不写“半份可执行profile”。caller可以自行转换／保存诊断report object，library不落盘。
- projector 必须 deterministic；同一 report 两次投影得到相同 canonical profile bytes。
- profile 写入采用 temp + fsync/close + atomic replace 的 app-private publication 语义；失败时旧 profile 不变。
- extractor 不读取 profile 作为事实来源；允许把旧 profile 放在 UI diff 中，但不得计入 consensus。

## 10. Android adapter、进程与资源所有权

### 10.1 进程边界

library不创建Android component／service／Binder contract，不选择consumer进程，也不杀死承载进程；它只提供Java object facade，input source object背后的ContentResolver/PFD/file/URI与跨进程转换均由caller实现。需要crash／OOM／native hard-hang隔离的consumer必须把调用放进自己拥有的disposable process，并在进程边界外持有session repository。

GhostLock K7 的候选是 app-private preparation service process，而不是主 UI 或攻击 `:flowhost`：

- `:flowhost` 是攻击执行 owner，不能混入大文件 parser 生命周期；
- 独立进程限制 parser crash/OOM 对 UI 和攻击 host 的影响；
- UI 只持 session token/progress，不持 boot bytes。

该service、manifest、Binder DTO、watchdog和death→terminal mapping均由GhostLock后续获批的exact consumer design拥有，不是本库公共合同。其Binder只应传caller-owned小型DTO、session token与`ParcelFileDescriptor`，禁止传boot/vmlinux/BTF/kallsyms大`ByteArray`；service侧再构造library `ArtifactSource` object。repository不提供CLI或process launcher。

### 10.2 resource ownership

| resource | 创建者 | owner | 借用者/区间 | 终结顺序 |
|---|---|---|---|---|
| caller input source object | caller打开真实PFD/channel/file/network并构造K2 `ArtifactSource` | caller拥有真实handle；每次library调用只拥有该次独立取得的source lease object | artifact resolver与选定provider只读借用 | 该次acceptance失败关闭已取得的lease；该次调用terminal后关闭lease；真实handle是否duplicate及底层落盘由caller contract决定，library从不猜path或关闭未转交owner |
| decompressed/staged file | artifact resolver | session temp store | parser/provider | providers terminal → close mappings → delete temp |
| mapped/read window | artifact cache | artifact cache | provider task | task stop → release view → cache close |
| parsed BTF/symbol/image index | 本次公共准备或选定provider | 本次调用的analysis cache | 选定provider的batch queries | 该provider terminal → cache close/drop；跨调用不共享 |
| packaged Capstone native library | Android build/release | immutable app native library | process loader，仅初始化时读取 | 进程生命周期内保持已加载 |
| Capstone `cs_handle` + options | `CapstoneAarch64Decoder.open` | 单个 decoder instance | 当前 provider 的唯一执行任务独占；不跨线程共享 | provider terminal/finally → `cs_close` 一次 → CLOSED；重复 close 幂等且不再进 JNI |
| reusable `cs_insn *` | native open (`cs_malloc`) | 同一 decoder handle | 每次固定 4-byte `decodeOne` native frame，串行复用 | 每次先复制完整 typed result；decoder close 时 `cs_free`，随后 `cs_close`；异常/invalid 不转移 owner |
| JNI local references / pinned arrays | 每次 native call | 当前 JNI frame | 仅该次固定长度 decode | 所有返回/异常分支先 release/unpin、delete/pop local frame；不保留 global ref，不把 native pointer 暴露给 Kotlin |
| 本次调用内的 provider 执行任务 | coordinator | 本次阻塞调用 | 当前 provider 的唯一执行任务 | 当前有限调用返回 → provider 终止 → close borrowed views/resources |
| provider evidence | 单次extract | caller | 后续无状态merge | immutable value；不引用live channel/mapping；每次调用独立交付 |
| final report | merge/reconciler | caller | projector/UI diagnostic | immutable value；不引用live channel/mapping |

每次`extract`各有唯一acceptance线性化点：request/provider validation成功、该次全部caller source lease取得且immutable request snapshot生成之后，并且早于选定provider执行。transfer前异常关闭该次已取得的临时lease；transfer后只有该次内部owner关闭lease。仍处于Provisional时若调用线程被中断或deadline到达，等待当前source调用返回后逆序关闭临时lease，再返回`ProviderOutcome.Cancelled`；不得从另一线程提前关闭仍在使用的lease。访问者必须先停止，再解除mapping/stream关联，再关闭lease。`ProviderEvidence`与最终report都不得保存live buffer slice、source handle或caller serializer node；`merge`不拥有资源终结责任。

### 10.3 单provider调用与合并终态

```mermaid
stateDiagram-v2
  [*] --> Provisional
  Provisional --> Rejected: request/provider/input acquisition invalid
  Provisional --> Accepted: request snapshot sealed; leases transferred
  Provisional --> Cancelling: caller interrupt or call deadline
  Accepted --> Staging: bounded read and common identity binding
  Staging --> Running: selected provider only
  Running --> Finalizing: one provider run terminal
  Finalizing --> CompletedProvider: cleanup succeeded; ProviderEvidence returned
  Accepted --> Cancelling: caller interrupt or call deadline
  Staging --> Cancelling: caller interrupt or call deadline
  Running --> Cancelling: caller interrupt or call deadline
  Finalizing --> Cancelling: interrupt or deadline before return
  Accepted --> Failing: session fatal
  Staging --> Failing: input identity or integrity failure
  Running --> Failing: selected provider internal failure
  Finalizing --> Failing: cleanup failure
  Cancelling --> Cancelled: current finite call returned; resources closed
  Cancelling --> Failing: cleanup failed
  Failing --> Failed: resources closed; no ProviderEvidence
  Rejected --> [*]
  CompletedProvider --> [*]
  Cancelled --> [*]
  Failed --> [*]
```

每次`extract`有独立acceptance点、deadline和资源owner。Java调用线程中断时，engine在有限source/native调用返回后停止所选provider，暂存并清除中断标志以逆序清理资源，返回前恢复中断标志；清理成功返回`ProviderOutcome.Cancelled(CALLER_REQUEST)`，清理失败返回`ProviderOutcome.Failed(CLEANUP)`。deadline同理返回`ProviderOutcome.Cancelled(OPERATION_DEADLINE)`。中途取消或fatal时不返回部分`ProviderEvidence`。普通provider失败形成一个含逐probe Failed observation的terminal run，清理成功仍返回`ProviderOutcome.Completed`，以便merge保留其失败证据。

`merge`只有caller传入的Java objects，没有lease、mapping或native handle。它先核对request、证据列表非空且kind唯一，以及完整输入/identity/版本快照，再核对每份provider run及其依赖；重复kind、跨kernel或改写的不可信object返回`ExtractionOutcome.Rejected(REQUEST_VALIDATION, ExtractionFailure(request.invalid, <稳定detailCode>))`，不构造report。结构合法后按§4.6.6 pure evaluator/reconciler生成最终`ExtractionOutcome.Completed(report,expectation)`；若merge被中断/超时则返回`ExtractionOutcome.Cancelled`，内部不变量或reconciliation失败返回`ExtractionOutcome.Failed`。最终`Completed`只说明已提交证据成功合并，不证明未提交provider执行过，也不代替GhostLock的publication policy。

K2须把现有K1协程协调器、`suspend` provider/resource SPI和取消信号改为同步、单provider执行与线程中断检查，并从engine运行依赖移除不再使用的coroutines。普通调用方不取得`ExtractionSession`、`CompletionStage`、provider child或内部状态机。每个disassembly调用由本次调用内的唯一执行任务独占decoder/`cs_handle`；同一handle不共享、不并发修改option。取消在当前固定4-byte native decode返回后生效，下一条指令前检查并在`finally`关闭decoder。invalid/truncated input、JNI exception、allocation failure、提前返回或cancellation不得降级解析`opStr`，也不得绕过`cs_free/cs_close`。

固定长度 native call 若仍超过 hard deadline，不能在线程内安全关闭其正在借用的 handle/input。library 不能承诺 in-process recovery，也不能擅自终止 consumer；front-end 终态按其自有隔离边界分开：

- **Android consumer**：需要 hard deadline 的 GhostLock adapter 在其 disposable preparation process 内自有独立 watchdog；超时由该 adapter 写一条不含载荷的 terminal diagnostic 后终止自己的 process。app进程的repository以Binder death把当前session封为caller-owned `decoder.process_died` failure，关闭自己持有的PFD/token，并只为下一次显式session rebind新进程；不自动重放当前request。OS回收stuck native handle/mapping，app进程不得先从外部关闭其借用的底层资源。具体class、failure mapping与重绑策略在GhostLock G4/K7冻结，不进入library API。
library K5测试只证明正常／异常／cooperative-cancel路径的`cs_free→cs_close`。Android binder death、当前session失败和下一显式session才rebind由GhostLock K7 consumer instrumentation证明。

## 11. CBN 与冻结决策

| 决策 | A | B | C | 选择与翻转条件 |
|---|---|---|---|---|
| repository/module 边界 | 所有代码塞GhostLock `:app` | 独立 repository，模块按 §3.1 | KMP root／public Capstone support拼装面 | 2026-11-19 用户选 B 并收敛首发平台。真实桌面调用者出现后单独评估桌面 JVM facade。出现真实非 JVM 调用者且用户重新裁定 Java 对象边界时才重审 KMP |
| request 形状 | `List<String>` | typed Java `FactRequirement + ProbeSpec` objects | 任意Kotlin callback／脚本DSL或library-owned格式bytes | 选B；A无法表达offset/size/capture，C无法审计且违反object-only边界 |
| method 调度 | first-success fallback | library在一次调用内执行多个provider | caller每次指定一个provider，随后调用library无状态merge | 2026-11-20 用户再次改定选C；caller拥有方法选择、线程、顺序、重试和总截止时间。相同输入的公共准备会重复执行；库仍拥有跨方法冲突判定，不在单次调用内隐式运行其它provider |
| ARM64 分析 | 调外部 `objdump` 并 regex 文本，文本/alias 不稳定 | pure Kotlin structured subset decoder，encoding/alias/边界由项目长期维护 | Capstone 5.0.9 + 项目自有窄 JNI adapter | 采用路线 A，即本表 C。首发平台与验收见 §11.1–11.2。只有 v5 出现无法回避的正确性或安全缺陷，或 adapter/corpus 维护成本连续两次超过 decoder 子集实现，且替代或升级 corpus 全绿时翻转 |
| consensus | 第一票/多数票 | dependency-aware、冲突 fail-closed | backend 任意 callback 选值 | 选 B；没有翻转条件 |
| report/profile | engine 直接产 43499 HOCON | neutral evidence report + backend projector | report 全塞 profile | 选 B；没有翻转条件 |
| Android 运行位置 | consumer UI 进程 | GhostLock-approved disposable preparation process | GhostLock attack RunHost | library 只提供阻塞提取 API，不创建 GhostLock process；GhostLock consumer exact design 在 G4 冻结。默认选择隔离 preparation process，禁止复用攻击 RunHost |
| 98260 cutover | extractor 直接改 header/runtime | report-only 对拍，再独立迁移 | 永久保持双权威 | 选 B；真机门通过后进入单一 profile authority，禁止 C |
| 旧 Rust | 立即删除，失去 oracle/corpus | GhostLock 冻结 oracle → Maven release/report-only 对拍 → G5 单点 cutover → G6 删除 | 永久双实现／运行时 fallback | 选中间路线；library 不依赖 Rust，GhostLock 在 G5 后不得保留 runtime fallback |

### 11.1 2026-11-04 decoder 选型记录：路线 A

**裁定。** ARM64语义解码采用 Capstone `5.0.9`，通过项目自有的 AArch64-only JNI adapter 接入。K5 首发 native target 为 Android `arm64-v8a`，待该批验证。早期桌面方案含五个 host classifier 和私有 loader，已按 §13 退出首发。

**边界。** JNI 只负责把输入 byte window、起始 VA 与受限 decode options 交给 Capstone，并在 native allocation 释放前复制出项目自有 immutable DTO。DTO 必须覆盖 Rust 全链路已经依赖的 register id/width、immediate、PC-relative target、memory base/index/displacement、pre/post-index/writeback、shift/extend、alias 与 system-register 语义；`cs_insn`、`cs_detail`、裸指针、Capstone enum ordinal、JNA/Kotstone 类型均不得越过 adapter。recipe、evidence dependency、bounded scan、checked arithmetic、consensus 与 backend request set 继续由 Kotlin engine 拥有。

**未选方案。** 不把 external `objdump` 文本/regex 设为生产权威；不自行维护 pure Kotlin AArch64 decoder；不采用 Kotstone 作为生产 ABI 层。Kotstone 只可作为 API 参考或非权威试验输入，不能出现在公共 contract、evidence 或 profile 中。

**来源锁定。** 2026-11-04 以 Capstone 官方 [5.0.9 release](https://github.com/capstone-engine/capstone/releases/tag/5.0.9) 和 [version history](https://www.capstone-engine.org/changelog.html) 为外部事实来源：tag object=`841cee33c3c630cf7d321a64f47aefe7b0b8da99`，peeled commit=`022575848782a4801fd150fdbc927effcbca0864`；官方 tag archive bytes=`7654476`、SHA-256=`0619da31af08152600af95c481527ef6d756c0a8404fca7544a4fdf6dfc2c0f9`。首次实现只接受这个 digest 的 vendored source，并保留其 BSD-3-Clause `LICENSE.TXT`。CMake 固定 `BUILD_SHARED_LIBS=OFF`、`BUILD_STATIC_LIBS=ON`、`CAPSTONE_ARCHITECTURE_DEFAULT=OFF`、`CAPSTONE_ARM64_SUPPORT=ON`、`CAPSTONE_BUILD_DIET=OFF`、`CAPSTONE_BUILD_TESTS=OFF`、`CAPSTONE_BUILD_CSTOOL=OFF`、`CAPSTONE_BUILD_CSTEST=OFF`、`CAPSTONE_INSTALL=OFF`；adapter DSO/JNI library 自身按各 target 构建。官方 release page 在核实日仍把 v6 列为 alpha，因此 v6 不是首次实现基线；该外部状态在每次依赖升级评审时重新核实，不写成永久事实。

**代价与门禁。** 本路线新增 Android arm64-v8a native packaging、JNI 内存和异常边界、Capstone license/notice、版本锁定与旧 Rust 的适用字段 differential test。K5 按 §11.2 完成 packaging、typed parity、lifecycle 和 license 验证后才可标记 decoder 为 production。升级或更换 decoder 必须用同一 corpus、malformed/truncated input、operand-detail 与资源释放门重新评审。2026-11-22 K5-D 设计修订了旧句的 oracle 归属：旧 Rust/yaxpeax 先渲染文本再 regex，不能证明完整 typed DTO；项目原创指令向量的预期由 Arm ISA 独立确定，Rust 仅对其实际覆盖的字段做辅助差分，未降低 typed parity 判据。

**阶段语义。** 本记录只落实 decoder 选型，现由独立 library repository 承担 implementation/packaging。G0 仍要求 design-critic 阻断归零和用户对完整架构的明确批准；G0 后 library 批可独立推进，GhostLock provider/backend integration 仍必须等待 G4，不能以 library 已发布替代 GhostLock 自身批准。

### 11.2 路线 A F2 技术债与偿还门

| 组件/未来扩展 | 当前技术债与风险 | owner | 产生批次 | 触发/验收 | 最迟偿还 |
|---|---|---|---|---|---|
| Android arm64-v8a native artifact | 待实现构建、loader 与缺 ABI 的失败语义 | `android` facade | K5 | Android target 构建、加载并解码固定样例。缺失或错架构返回 typed init failure | K5 完成前 |
| typed operand parity | alias、W/X、SP/ZR、pre/post/writeback、PC-relative target 可能映射错误 | decoder adapter + engine corpus | K5 | 与 K5-D 项目原创 word/PC/expected DTO 向量按所有归一化字段一致；预期由 Arm ISA 独立确定，不由 Capstone 生成。旧 Rust 仅对实际覆盖字段做辅助差分；生产 matcher 不比较渲染文本 | K5 完成前 |
| native 生命周期 | handle/`cs_insn`/JNI ref 在异常、取消、重复 close、长循环可能泄漏 | decoder adapter | K5 | invalid/truncated、exception、cancel、early return、double close、独立 handle 并发、百万次循环 RSS/native allocation 有界 | K5 完成前 |
| source/provenance/license | vendored source、archive digest、BSD notice 可能漂移或漏包 | build/release owner | K0/K5 | provenance lock 对拍 tag commit 和 archive digest。含 native 库的产物须带 license/notice | K5 完成前 |
| Capstone 升级 | v5 安全/正确性修复或未来稳定 v6 可能要求 ABI/enum 重映射 | decoder owner | future | 修改唯一 lock，重跑 Android packaging、typed corpus、malformed input、lifecycle 与 Rust differential。公共 DTO 隔离 vendor enum | 首次需要升级的独立 L amendment |
| 第二 CPU 架构 | 当前 SPI 命名/DTO 只覆盖 AArch64，不能假装通用 ISA | engine owner | future | 第二架构有真实 backend request 后先增独立 decoder SPI/provider，不在 AArch64 DTO 塞条件字段 | 第二架构实现前 |

## 12. 预计文件清单

实现前一批一类事；下列按 repository 分开。library 文件由本 repository 拥有；GhostLock 文件只在其独立 consumer 批获批后修改。某批若发现必须超出，先修订对应 repository 的唯一计划并按影响复审。

### 12.1 Gradle/module

历史 G1R 实现文件面：

- `settings.gradle.kts`
- root `build.gradle.kts`、`gradle.properties`、`gradle/libs.versions.toml`、wrapper／publication verification
- `api/build.gradle.kts`
- `engine/build.gradle.kts`
- `android/build.gradle.kts`
- `jvm/build.gradle.kts`

G1R已删除旧空 `library/capstone-android/capstone-jvm/cli` module目录并更新settings；未留alias、deprecated wrapper、composite substitution或冗余副本。旧G1执行日志只留本计划沿革。

### 12.2 Java API object

public package固定 `io.github.nickji2019.kernelsymbolextractor.api`，source位于：

- `api/src/main/java/**/id/{RequestSetId,FactId,ProviderId,ArtifactId,EvidenceId,ObservationId,RecipeId,IdentityClaimId,Sha256,ArchitectureId,ArtifactKindId,SourceId,SourceKindId,ComponentId,StableCode}.java`
- `api/src/main/java/**/{UInt64,ModelConstructionException}.java`
- `api/src/main/java/**/{ExtractionRequestSet,FactRequirement,FactValueType,FactValue,ProbeSpec,ValueConstraint,CheckedExpression,VerificationPolicy,ExtractionLimits}.java`
- `api/src/main/java/**/{ExtractorBuildIdentity,KernelIdentity,KernelIdentityClaim,ArtifactIdentity,ArtifactParent,EnvironmentReport,SourceCapability,ComponentBuildIdentity,EvidenceCandidate,EvidenceLocation,ProviderObservation,ProviderRun}.java`
- `api/src/main/java/**/{FactResolution,ConflictValueGroup,VerificationSummary,KernelExtractionReport,RequestSnapshot,ResolvedFact,ExtractionFailure,ExtractionOutcome}.java`
- `api/src/main/java/**/{ReportExpectation,ProviderExpectation,ReportVerifier,ReportVerificationResult,ReportVerificationIssue}.java`

K2再增加object-only `ExtractionInput/ArtifactSource/KernelSymbolExtractor/ProviderOutcome/ProviderEvidence/ProviderKind`。普通调用方每次同步`extract(kind,request,input)`只取得该provider证据，需最终fact时显式调用无状态`merge(request,evidence)`取得`ExtractionOutcome`。public API不出现`ExtractionSession`、`CompletionStage`、Kotlin package/type、codec/serializer、file/path/URI/PFD、Capstone/JNA或GhostLock。

### 12.3 Kotlin/JVM engine

- `engine/src/main/kotlin/**/internal/objectgraph/{ObjectGraphSnapshot,ObjectGraphValidator}.kt`
- `engine/src/main/kotlin/**/internal/provider/EvidenceProvider.kt`
- `engine/src/main/kotlin/**/internal/session/ExtractionCoordinator.kt`
- `engine/src/main/kotlin/**/internal/reconcile/{EvidenceDependencyGraph,EvidenceReconciler,DerivedEvaluator}.kt`
- `engine/src/main/kotlin/**/internal/identity/{SemanticFingerprint,BuildIdentityProvider}.kt`
- `engine/src/main/kotlin/**/internal/crypto/Sha256.kt`
- K2新增`engine/src/main/kotlin/**/internal/bridge/{InternalEngineApi,EngineBridge,PlatformRuntimeServices}.kt`；K5只在该bridge增加vendor-neutral decoder factory/DTO，不增加caller SPI

K2–K5再按批增加environment/artifact/BTF/symbol/disassembly implementation。engine package不是public extension SPI；测试通过Kotlin friend path注入fake，不为测试公开provider。

### 12.4 Android facade 与 Capstone adapter（K2/K5）

- `android/src/main/java/**/AndroidKernelSymbolExtractor.java`与internal Kotlin/JNI bridge
- `native/capstone-adapter/{CMakeLists.txt,capstone_decoder_jni.c,capstone_decoder_contract.h}`
- `third_party/capstone-5.0.9/**`，只允许§11.1固定archive bytes
- Android `arm64-v8a` JNI output只在 `android/build/`

项目 JNI DSO 静态链接 Capstone，仅导出 registered natives。Public facade 只收发 API objects。

### 12.5 明确无CLI

G1R完成后的repository不得包含`cli/`、main-source／published main class、命令行parser、exit-code contract、stdout/stderr report、file converter或CLI distribution；旧空`cli/` skeleton已随G1R删除且未留alias/wrapper/substitution。samples与test fixtures只用于isolated Maven/API gate，不是产品工具。未来caller若需要CLI，在本repository之外依赖published Java facade自行实现。

### 12.6 GhostLock integration（K7/K8另批）

- GhostLock Gradle只直接声明exact `kernel-symbol-extractor-android`，并锁定传递API/engine/native identities；
- GhostLock request owner构造Java request object；
- GhostLock preparation plane拥有ContentResolver/PFD/service与 `ArtifactSource` implementation；
- Binder DTO、report conversion/persistence/export、projector与profile atomic publication全部归GhostLock；
- library不新增GhostLock source module、submodule、composite build、checked-in AAR/JAR或Rust fallback。

### 12.7 Tests/docs

- `samples/java-consumer/**` 从 staging 解析 API JAR，以空白 Gradle 缓存验证 Java 编译；
- `samples/android-consumer/**`：只从staging解析Android facade；
- API Java tests：immutability、equals/hashCode、Java compile/API surface；
- engine tests：object validation、provider scheduling、ledger/reconciler/verifier/cancellation；
- K5 platform tests 覆盖 Android native packaging/load、typed parity 和 lifecycle；
- README、NOTICE、API docs与release provenance；不生成或交付caller data format文档。

## 13. 实施批次

### D0：计划权威与通用文档迁移（本轮文档批）

- 将计划正文移至本 repository；GhostLock 原路径只留迁移指针。
- 建立 project-local `AGENTS.md`、工程／审查／文档规范、MASTER 入口、README 与 NOTICE；D0 最初按用户要求复制通用思想来源，其 scope 只覆盖本 repository。
- D0 最初把该守则引用的 206 张配图一并复制以避免本地断链；正文自述来源是 11 份外部课件但未附再分发许可，因此当时只允许本地迁移，不授权 commit、push 或 distribution。该权利未知随后按 K0 既定关闭条件由项目原创守则取代，不把原课件纳入 repository。
- 不创建 production module、Gradle publication 或 Maven artifact；本批完成不等于 G0。

### K0：library build／release identity bootstrap（历史已完成；module topology 已被替代）

本节保留2026-11-18实际执行证据。其KMP、五坐标与CLI topology已被2026-11-19用户方向取代，只能证明namespace、POM identity、签名路径与当时bootstrap；不得作为current implementation入口或G1R通过证据。

- 固定 Maven Central verified namespace、公开 developer/copyright identity 与 release signing owner；用户已确认 `io.github.nickji2019` 验证完成，signing owner/key fingerprint 亦已关闭，但 K6 完成公钥分发和真实 release gates 前仍不得发布。
- 关闭通用课件材料的再分发权利未知：用户已批准删除独立库副本并用项目原创规则替换；GhostLock 原件继续由 GhostLock repository 自行管理，不迁入本库发布物。
- 建立 Gradle wrapper、KMP root、Android/JVM support module 与 unpublished CLI skeleton；CLI 直接 project-depend `:library`，不等待 staging publication；本批不实现 parser。
- 配置 Apache-2.0 POM、sources/API docs、Gradle metadata、signing 和 local staging repository；credentials 只从安全环境注入。
- 在 GhostLock 冻结旧 Rust production 现状与 oracle/corpus 来源；不改 Rust 行为。盘点 boot/BTF/kallsyms 样本 fingerprint、来源、预期与许可，没有精确 identity 不进入 golden。

**K0 Explore（2026-11-18）：**

- Maven Central 官方说明：使用 GitHub identity 登录时通常自动授予 `io.github.<github-username>` verified namespace，但真实状态只在发布者自己的 Portal namespace 页面可见；公开搜索不能替代账户验证。[namespace 官方说明](https://central.sonatype.org/register/namespace/)
- 官方公开搜索 API 对 `g:"io.github.nickji2019"` 返回 `numFound=0`；这只证明当前没有公开 artifact，不证明 namespace 状态。用户随后明确回复 `io.github.nickji2019`“已验证好”，因此该值冻结为 `groupId`；此处只记录用户账户侧确认，不把公开搜索误写成验证物证。
- repository 初始 commit 的 author name 为 `Nick Ji`。用户随后明确允许读取 Git 设置；实际生效的 global Git identity 为 `Nick Ji <nickji2019@outlook.com>`，故 POM developer 固定为该 name/email、`https://github.com/NickJi2019`、organization=`NickJi2019`、organizationUrl=`https://github.com/NickJi2019`，不另行推断身份。用户在本机生成同 UID 的 Ed25519 OpenPGP key；`gpg --list-secret-keys` 确认 signing-capable private key 可见，完整 fingerprint=`C69DF4389839222BDC89891D2431E67A03D11018`、无 expiry。私钥、口令与 `openpgp-revocs.d` 吊销证书均只留用户 GnuPG home，不进入 repository。
- K0 工具链按 2026-11-18 官方兼容范围冻结为 Gradle 9.7.0、Kotlin 2.4.21、AGP 9.3.1、Dokka 2.2.0、JDK toolchain 21／JVM bytecode 17、Android compileSdk 37／minSdk 31。初始版本为 `0.1.0-SNAPSHOT`，用于本地 staging，不能冒充 Central release。
- Central 当前要求 sources、API docs/Javadoc、完整 POM metadata 与每个上传文件的 GPG/PGP signature；同时官方明确说明目前没有官方 Central Portal Gradle plugin。[发布要求](https://central.sonatype.org/publish/requirements/)／[Gradle Portal 说明](https://central.sonatype.org/publish/publish-portal-gradle/)。因此 K0 只使用 Gradle `maven-publish`／`signing` 生成并验证 local staging bundle，不引入第三方上传 plugin；Portal transport 留 K6 在实际发布前另行冻结，G0 不授权上传。

**K0 Implement／Verify（2026-11-18）：**

- 建立 Gradle wrapper 9.7.0，并锁定官方 distribution SHA-256 `84fbba45c7f4c64abc77460e1c00f541e9f960e3c7ed2538f1ede19eacd873ae`；`:library` 使用 KMP + Android-KMP，`:capstone-android` 使用独立 `com.android.library`，`:capstone-jvm` 使用 Java library，`:cli` 只以 project dependency 消费 `:library` 且无 publication。
- local staging 固定产生同版本五坐标：root `kernel-symbol-extractor`、targets `kernel-symbol-extractor-{android,jvm}`、runtime support `kernel-symbol-extractor-capstone-{android,jvm}`。root Gradle metadata 指向两个 target；Android/JVM target POM 分别只把对应 support artifact 作为 runtime dependency。
- 每个坐标生成主 JAR/AAR、POM、Gradle Module Metadata、sources、Javadoc/API-doc classifier 及 SHA-256/SHA-512；POM 含 Apache-2.0、SCM、issue tracker，以及已确认的 `Nick Ji <nickji2019@outlook.com>`／GitHub profile／organization 字段。所有 JAR 由 Gradle producer 加入根 `LICENSE`/`NOTICE`。当前 skeleton 无 public source，故 compile/test 显示 `NO-SOURCE`，Dokka JAR 只有许可元数据；K1 有真实 API 后必须由同一 producer 生成真实 API pages，不能把 K0 空内容冒充 release 文档。
- signing plugin 已接入全部 publication：CI 路径只从 `KSE_SIGNING_KEY_ID`／`KSE_SIGNING_KEY`／`KSE_SIGNING_PASSWORD` 读取内存密钥；本机路径仅在显式 `KSE_SIGNING_USE_GPG=true` 时通过 GnuPG agent 使用固定 fingerprint，构建不读取或保存口令。普通 snapshot staging 未显式启用时仍 `SKIPPED`。两个 fail-closed 负向门均按预期 exit 1：snapshot 加 `-Prelease=true` 拒绝于 `Release publication requires a non-SNAPSHOT VERSION_NAME.`；非 snapshot release 未提供 GPG／in-memory signatory 时拒绝于 `No configured signatory`，不会复用 staging 中旧 `.asc` 冒充本次签名。
- `./gradlew :library:verifyKmp` exit 0；`:library:allTests`=`NO-SOURCE`。`./gradlew :cli:test :capstone-android:assembleRelease :capstone-jvm:test` exit 0；两个 test task均为 `NO-SOURCE`，只证明 skeleton/target packaging 可构建。
- `./gradlew verifyPublicationMetadata` 首轮按非 timestamped snapshot 文件名检查而失败，并暴露 verifier configuration-cache capture；定点改为从每坐标 `maven-metadata.xml` 解析 timestamp/build number并使用带声明输入的 task type。随后两次 exit 0，后一轮明确 `Configuration cache entry reused`；校验覆盖五坐标完整性、checksums、POM字段、root target 引用与 target support 依赖。
- 首轮交付自检运行 Kotlin 2.4 生成的三个 `checkPomFileFor*Publication`，均明确失败于缺少 developer `email`、`organization`、`organizationUrl`；未用猜测地址或占位符绕过。用户随后明确允许从 Git 设置读取邮箱，实际生效值为 `nickji2019@outlook.com`，并采用与已验证 namespace／GitHub owner 一致的 organization identity。补齐后，三个 POM check 与 `verifyPublicationMetadata` 同命令 exit 0；追加完整 K0 结构门（`:library:verifyKmp`、CLI/support 构建测试、三个 POM check、五坐标 metadata）亦 exit 0。parser/API tests 仍为 `NO-SOURCE`；因此只把 **Central POM gate 改为 PASS**，不把行为或 publication 写成通过。
- 首次真实 signed-release rehearsal 以仅本地 `-PVERSION_NAME=0.1.0 -Prelease=true` 运行，暴露三个 KMP publication 共用同一 Dokka JAR、多个 Sign task 争用同一 `.asc` 的 Gradle implicit-dependency failure。修复为 root/JVM/Android 各自拥有独立 Javadoc JAR producer 后，同一 gate exit 0；校验器亦从五类必需文件扩为遍历每个实际 staged payload，覆盖额外的 Kotlin tooling metadata。最终五坐标共 26 个 `.asc`，逐个 `gpg --verify` 均为 `VALIDSIG`，26/26 完整 fingerprint 均是 `C69DF4389839222BDC89891D2431E67A03D11018`；复跑明确 `Configuration cache entry reused`。这只是本地签名 rehearsal，`0.1.0` 未发布、未形成 release identity。
- 对 Central 支持的 `keyserver.ubuntu.com` 与 `keys.openpgp.org` 只读查询当前均返回 404，说明该公钥尚不可检索。按 Central 官方要求，K6 真实发布前必须把公钥分发到受支持 keyserver 并从独立查询路径取回完整 fingerprint；本批不代用户执行不可逆的公钥公开动作。
- 用户明确批准以项目原创规则关闭外部课件 gate。删除前确认独立库正文与 GhostLock 原件 `cmp` exit 0，206 张配图逐文件 SHA-256 manifest diff exit 0，且副本目录无 symlink；随后只把独立库 `docs/development/images/` 移入系统废纸篓，GhostLock 的正文与 206 张原图保持不动。原路径 `docs/development/软件工程守则.md` 已替换为项目原创、Apache-2.0 覆盖的精简守则，并解除 `.gitignore` 排除；repository 不再包含外部课件正文或图片。
- 构建产物只写 repository 内 `build/` local staging；source tree 仅包含本批批准的 Gradle／POM／原创文档与计划改动。没有 Maven Central upload、Git commit/push/tag/release，也没有 GhostLock dependency 改动。

**GhostLock legacy oracle／corpus 只读盘点（2026-11-18）：**

- 盘点基线为 GhostLock commit `4996d25cee32794e0631a8401104820f253ca95b`；`tools/extract_rs` tree=`b955969fd345eec6f60806e3abd8093b28fcc76d`，`Cargo.lock` SHA-256=`897f885c0500006c57877de341aa2b7596731ba4d1eaf02fad736d0e9c1ef9e5`，`app/src/test/resources/profile-legacy` tree=`25b59970f871ea291f08dc5ef04814dac92cc9fa`。这两个 scoped path 的 `git status --short` 为空；只冻结身份，没有修改或运行 Rust。
- current tree 的非文档 caller 只有 standalone `tools/verify_kernels.py` 调用 `tools/extract_rs/target/release/ghostlock-extract`；未找到 App/Gradle production caller。README 中“App 内生成 profile”的旧描述不能代替 current source caller，不迁入新库事实。

| 候选材料 | 身份／来源／许可现状 | K0 裁定 |
|---|---|---|
| 真实 `boot.img`／raw `Image`／BTF／kallsyms bytes | 排除 `.git/.gradle/build/.cxx/target` 后，GhostLock source tree 未找到此类输入文件；A301SO／PD2361 文档只给 release、部分值或截断 hash，没有可对拍 bytes、完整 SHA-256、取得来源与再分发许可 | **不进入 golden**；K2-K4 前须逐个补齐完整 input identity、来源、许可和 expected report |
| `report.rs` A301SO 5.15.189 values 与 `profile-legacy/*.conf` | 是输出 expectation/profile；没有绑定同一输入 bytes 与完整 fingerprint。GhostLock root license 为 Apache-2.0，但这不能替代设备 firmware bytes 的权利证明 | 可作需求线索，不得宣称真实 image corpus或支持证据 |
| Rust 内联 synthetic BTF/kallsyms/unit fixtures | 由 Apache-2.0 项目代码运行时构造，绑定上述 commit/tree；不是独立真实镜像 corpus，也没有现成 byte manifest | K1/K3/K4 可按公共合同重建并保留来源 commit；迁移前先赋予每个 fixture canonical bytes SHA-256/expected verdict |
| `plugin-probe-conformance/**` 与 `plugin-probe-golden.tsv` | GhostLock plugin TSV wire 的 60+ case corpus，与 generic kernel parser 输入不同 | 排除，不复制到本库，不用它冒充 extractor corpus |

因此 K0 没有复制任何 GhostLock fixture/image；Rust tree 只作后续 differential oracle 的冻结来源。没有精确 input identity 的历史值保持 `NOT_GOLDEN`。

### G1R：Java/JVM replacement bootstrap（历史四坐标）

- 在§4.6新设计通过独立critic且获用户明确批准后，把settings唯一module集合改为`:api/:engine/:android/:jvm`；删除旧空`:library/:capstone-android/:capstone-jvm/:cli`目录和接线，不留alias、兼容wrapper或冗余副本。
- 固定四坐标：`kernel-symbol-extractor`、`kernel-symbol-extractor-engine`、`kernel-symbol-extractor-android`、`kernel-symbol-extractor-jvm`；同version/build identity原子staging。API POM零runtime依赖；Android/JVM facade分别传递exact-version API与engine。
- 重跑POM、sources/Javadoc、Gradle metadata、checksums、签名演练、dependency graph与空缓存isolated Java/Android consumer。旧五坐标PASS只留历史，不能外推。
- 本批只替换build/publication skeleton，不写object model、parser、native、GhostLock consumer，也不上传／发布。
- 2026-11-19实施结果：settings唯一module集合为`:api/:engine/:android/:jvm`，旧`:library/:capstone-android/:capstone-jvm/:cli`空骨架及其构建产物已从工作树移除；`:api`为Java 17-compatible零依赖JAR，`:engine`为Kotlin/JVM JAR，`:android`为AAR，`:jvm`为JAR，四module均使用JDK toolchain 21、严格dependency lock且无production Java/Kotlin/C/H source。
- `./gradlew verifyNoCliSurface`、`./gradlew :api:assemble :engine:assemble :android:assembleRelease :jvm:assemble`、`./gradlew publishAllPublicationsToStagingRepository verifyPublicationMetadata`与`./gradlew verifyIsolatedConsumers`均exit 0并各自保存configuration-cache entry。staging只有四个批准坐标；API POM依赖为0，engine传递same-version API并声明Kotlin stdlib/coroutines runtime，Android/JVM facade的内部项目依赖只传递same-version API+engine，同时保留各自Gradle插件产生的Kotlin runtime metadata；四主产物内嵌字节相同的LOCAL build identity及各坐标唯一资源路径，避免Android传递合并冲突。
- `verifyPublicationMetadata`同时核验POM public identity、Gradle metadata、sources/Javadoc、全部payload的SHA-256/SHA-512、许可资源和四坐标依赖图。任务自有空Gradle home从0开始下载Gradle，Java API、desktop JVM facade、Android facade三个sample均只经exclusive staging repository解析Maven坐标并build／graph-check通过；没有project dependency、composite、dependency substitution或`mavenLocal()`旁路。
- 本地`0.1.0-g1r-rehearsal`以`signingRehearsal=true`和显式GnuPG路径生成20个`.asc`，逐个`gpg --verify`均为`VALIDSIG`，20/20完整fingerprint=`C69DF4389839222BDC89891D2431E67A03D11018`；它仍是DIRTY tree的LOCAL rehearsal，不是release。snapshot加`release=true`按预期exit 1于non-SNAPSHOT门，强制签名但无signatory按预期exit 1；最终staging已恢复默认`0.1.0-SNAPSHOT`无签名结构集。
- G1R只证明build/publication skeleton；production compile仍为`NO-SOURCE`。没有commit/push/tag、Maven Central upload、GhostLock dependency、真实parser/native/image、AVD或device动作；K1等待用户另行授权。

### K1：Java object contract + fake provider + reconciler

- 已按§4.6在`:api`实现71个纯Java source files组成的immutable object model与`ReportVerifier` interface；在`:engine`实现19个Kotlin/JVM internal source files组成的snapshot/validation、唯一`EngineReportVerifier`、fake-provider coordinator、ledger、derived evaluator、dependency graph、reconciler与cleanup lifecycle。没有request/report codec或library-owned bytes。
- `./gradlew verifyK1Contract` exit 0：API 13项、engine 83项，共96项测试全部通过，failure/error/skipped均为0；`verifyK1SourceBoundaries`确认71个API与19个engine production文件均在批准路径，`verifyApiJdeps`确认API JAR module dependency exact为`java.base`，`verifyNoCliSurface`通过。
- K1 implementation独立只读审查首轮给出3个阻断与1个重要项：取消异常可能被reconciliation通用异常映射吞掉且大遍历缺少checkpoint、derived逐轮全图fixed-point违反批准的topological contract、Gate 2边界／精确code-path证据不全，以及whole-run dependency quarantine反复重建全图。作者按原条件改为取消原样传播与有界checkpoint、确定性fact拓扑单遍、补齐边界矩阵、一次建图后队列传播，并增加64层derived链和64-provider隔离链复杂度回归；同一审查岗定点复审逐项确认CLOSED，最终阻断0／重要0／建议0。
- fake providers已证明全applicable provider启动、首个成功不短路、异常／伪造取消隔离、contract violation整run隔离、冲突不多数表决、bad candidate不从ledger丢弃、derived复算、object graph structurally equal且稳定有序、explicit/deadline/parent取消后join children并逆序关闭资源；cleanup失败替换原结果。
- object verifier已覆盖provider/probe/component/build/model/static receipt一致性、terminal state双向一致、identity／coordinate／type／constraint／dependency fail-closed、伪造strength/policy、issue collection hard cap和coherent ledger rewrite边界。Java sample只依赖API object contract并构造、读取、比较revision-1 public types；API surface scan拒绝额外public type、constructor、builder、setter或可变instance field。
- K1不解析真实boot/BTF/kallsyms，不创建`ExtractionInput`／public facade／ARM64 recipe占位API；这些分别留K2/K5。真实parser/image/native/Capstone/AVD/device均`NOT_RUN`。Java-object/JVM replacement design已完成独立critic且阻断为0；用户在G1R交付后已另行明确批准K1 production implementation。旧KMP/canonical-wire critic PASS不覆盖本批。

### 首发范围收敛：移除桌面 JVM 发布壳

2026-11-19，用户在看到三模块方案后回复「继续吧」。本批收敛独立库的发布范围。基线为 `7eef99f` 加已验收的 G1R/K1 本地工作树。桌面 `:jvm` 只有构建配置和依赖锁，`samples/jvm-consumer` 仅作该坐标的解析样例。本次取代 G1R 的四坐标拓扑，已取得的四坐标演练结果保留在原历史批次。

发布集合以 §3.1 为权威。本批冻结 Java 对象 ABI、引擎和 Android 模块行为、namespace 和签名身份。调用者继续负责落盘、格式转换和导出。

实施范围为 `settings.gradle.kts`、根 `build.gradle.kts`、`jvm/build.gradle.kts`、`jvm/gradle.lockfile`、`samples/jvm-consumer` 的两个 Gradle 文件及空 smoke 类。移除桌面模块与样例后，从现有任务去除相应发布、内嵌身份、隔离解析和依赖锁输入，保留现有 Java 与 Android sample。同步独立库的 `README.md`、`docs/plan/MASTER-PLAN.md` 与 `docs/development/` 内工程规范和审查原则。GhostLock 的迁移指针、计划入口与路线图仅作状态投影，权威仍由此计划维护。K2 至后继批保持原授权边界。

验收按三个坐标执行原有检查。运行 `verifyK1Contract` 和三个模块的组装，复核 API 的 `java.base` 依赖与 96 项对象合同测试。清空本地 staging 后核对 exact 三坐标、POM、Gradle metadata、依赖版本、构建身份、许可和 SHA-256/SHA-512，再从独立空缓存构建 Java 与 Android sample。单独以 rehearsal 版本核对 15 个签名的固定完整指纹，完成后恢复默认未签名 SNAPSHOT。缺坐标、多坐标、剩余桌面发布入口和身份不一致均使对应验收失败。正式发布、真实解析、native 和设备门仍为 `NOT_RUN`。

独立设计审查提出 `KSE-3MOD-TOPOLOGY-01`。旧模块脱离 settings 后仍可能以目录、样例或依赖锁残留。验收补齐以下精确检查。

- `verifyNoCliSurface` 要求 settings 模块集合恰为 `:api/:engine/:android`，并拒绝遗留 `jvm/`，包括原构建文件和锁。
- `verifyConsumerDefinitions` 要求 `samples/` 中恰有 `java-consumer` 与 `android-consumer`。Java 样例只解析 API，Android 样例解析同版本 API、engine 和 Android 三坐标。
- `generateBuildIdentity` 在散列前验证输入恰为 `settings-gradle.lockfile`、`api/gradle.lockfile`、`engine/gradle.lockfile` 和 `android/gradle.lockfile`。任何缺失或额外的项目锁使任务失败。identity 的散列协议与其余字段沿用原合同。

审查者允许由作者按上述字面条件机械核对关闭。上述三个任务已执行通过。最终工作树恰有三个 Gradle 子模块和两个隔离样例，原桌面模块目录已移除。按上述四个锁文件重新计算的 SHA-256 与构建身份一致。`KSE-3MOD-TOPOLOGY-01` 按原条件关闭。

2026-11-19 本地验收均 exit 0。

- `./gradlew --no-build-cache projects verifyK1Contract :api:assemble :engine:assemble :android:assembleRelease` 列出并组装三个模块。JUnit XML 共 96 项通过（API 13，engine 83），失败、错误、跳过均为 0。API JAR 的 `jdeps` 结果为 `java.base`。API、engine 和 Android 的源码及测试与本批基线一致。
- `KSE_SIGNING_USE_GPG=true ./gradlew -PVERSION_NAME=0.1.0-three-modules-rehearsal -PsigningRehearsal=true verifyPublicationMetadata` 验证 15/15 签名，完整指纹均为 `C69DF4389839222BDC89891D2431E67A03D11018`。
- `./gradlew verifyIsolatedConsumers` 从空白 Gradle 缓存构建 Java 和 Android 样例。最终本地 staging 恰有 §3.1 的三个 `0.1.0-SNAPSHOT` 坐标，`.asc` 为 0。三个产物的共同身份为 `LOCAL/DIRTY`，锁摘要为 `a836186ba37185ed600073d0ddeb8cf4aa578e101b84bc3177d6ec0c64bf116b`。

### K2：artifact/environment/identity

#### Java 输入合同与限额读取

2026-11-19，用户看过 Java 输入草案，确认多个 source 可供不同内部 provider 使用，并回复「那继续吧」。本批以 `7eef99f` 加已验收的 K1 和三坐标工作树为基线，先实现通用输入对象与读取租约。使用项目自建内存字节样本验证。真正的 extraction facade 需要完整的 accepted-session 路径，不在此批发布占位 `start()`。后续格式识别、身份归并和 provider 保持各自批次状态。

```mermaid
flowchart LR
  Caller[Caller-owned stable data] --> Input[ExtractionInput]
  Input --> Gate[Validate declarations and limits]
  Gate --> Scope[Scoped read lease owner]
  Scope --> Read[Read immutable byte blocks]
  Read --> Cleanup[Close leases in reverse order]
```

公共 Java 类型位于 `:api`。下列字段依次对应唯一 public constructor 的参数及同名 accessor。Object list 延续 K1 的非空、逐元素检查和 immutable copy 规则。两组 source 的身份标签与输入顺序保留。

| 类型 | 形状 |
|---|---|
| sealed `ExtractionInput` | `OfflineArtifacts(List<ArtifactInput> artifacts)`、`LiveSnapshots(List<ArtifactInput> snapshots)`、`Hybrid(OfflineArtifacts offline, LiveSnapshots snapshots)` |
| sealed `ArtifactInput` | `Provided(SourceId id, ArtifactKindId kindHint, boolean required, ArtifactSource source)`、`Unavailable(SourceId id, ArtifactKindId kindHint, boolean required, UnavailableReason reason)`。两 variant 共用 `id/kindHint/required` accessors |
| `UnavailableReason` | `ABSENT/DENIED`。调用者的声明与引擎是否实际读到内容分别记录 |
| `ArtifactSource` | `ReadLease openRead() throws IOException`。每次成功返回属于本次调用、可独立关闭的租约。发出前的部分打开由 source 自行清理 |
| nested `ArtifactSource.ReadLease` | extends `AutoCloseable`。`long size()`、`ByteChunk readFully(long offset, int length) throws IOException`、`void close() throws IOException`。size 在租约内固定，内容支持重复位置读取。接口实现负责有限 I/O 等待 |
| `ByteChunk` | public `MAX_BYTES=1_048_576`，`static ByteChunk copyOf(ByteBuffer readOnlyWindow)`、`int size()`、`ByteBuffer asReadOnlyBuffer()`。工厂只接受只读 buffer 的 remaining 区段，范围 1 到 MAX_BYTES。复制到独立存储且保留输入游标。每次读取只读视图使用独立游标。空引用走 K1 construction exception，非只读或长度越界抛 `IllegalArgumentException` |

K2的调用者来源合同补充：`openRead/size/readFully/close` 若观察到调用线程中断，必须保持interrupt标志直到返回库代码；若捕获会清除标志的`InterruptedException`，须先重新设置interrupt标志，再返回或抛出与方法签名相容的异常。库在每次调用这些方法后、把任何异常分类为普通来源失败前，先检查interrupt标志。库不能检测已被caller source吞掉且未恢复的中断；这样的source违反输入合同。K2须把这项约束写进`ArtifactSource` JavaDoc，现有K2输入实现与样例据此回归。

输入 variant 用结构相等。含 source 的 variant 按 source 对象引用比较，对 source 无额外调用。ByteChunk 按复制后的内容相等。输入描述对象既无 raw handle，也没有由其申请的租约。库只关闭成功取得的租约，底层原始存储由调用者管理。此次 API 增量保留现有 request/report revision、既有类型与签名和只依赖 `java.base` 的编译边界。

引擎的 internal `ArtifactInputScope.use(input, limits, checkpoint, operation): T` 提供同步作用域。它只持有 read lease，在同一线程调用打开、读取和关闭。操作借用按输入顺序排列的来源视图，以 SourceId 回链到原声明组。读取接口仅在该作用域及进入线程可用，结果在关闭成功后返回。K2入口由caller安排工作线程；library只观察同一单调 deadline。当前检查点在验证及每次打开、查询大小、读前和读后观察停止。取消期间等正在执行的 source 调用返回，再逆序关闭每个已取得的租约，不以提前关闭代替取消。scope 外部仍持有的原始 source 属调用者。

此作用域始终处于会话成立前。它交付的是调用者内部操作的返回值，只有完整会话入口在以后才能依 K1 的既有 acceptance 规则交付 `ExtractionOutcome`；本作用域没有 public outcome 或 acceptance 点。输入拒绝通过内部 `Rejected(stage, detailCode)` 异常分类，用于未来入口的 `REQUEST_VALIDATION` 或 `INPUT_ACQUISITION` 映射。调用者内部操作抛出的异常在关闭成功时原样传播。

| 条件 | 验收判据 |
|---|---|
| 限额无效、组为空、SourceId/种类提示语法错误、跨组重复 SourceId | 使用现有语义校验，按 `REQUEST_VALIDATION` 结束。source 命中次数为 0 |
| 读源声明数超过 `maxRootArtifacts` | `Provided` 在打开前计入待接收 root 数，`Unavailable` 不计。组合总声明数受既有公开集合 hard cap 约束。从第一个 source 打开前拒绝越界 |
| 声明缺失、`openRead()` 抛 `IOException` 或 size 为零 | 必需来源以 `INPUT_ACQUISITION` 拒绝。可选来源的声明缺失、拒绝访问、I/O 打开失败和空内容分别记录为 `input.absent`、`input.denied`、`input.open_failed` 和 `input.empty`，继续其它来源。所有来源不可读时拒绝整批，原因 `input.no_readable_source` |
| 其它 source 调用异常 | `openRead` 的其它普通异常、`size` 或 `readFully` 的普通异常分别拒绝为 `input.open_failed`、`input.size_failed` 或 `input.read_failed`。调用后的检查点可先观察到停止。拒绝详情不回显 source 异常文本 |
| lease 非法、重用同一 lease 对象，或 size 超限 | 记录租约后立即核验。任一负长度、超单体或累计限额、重复租约均为内部 `Rejected(INPUT_ACQUISITION, …)`。已取得的租约按对象身份至多关闭一次 |
| 越界、块超长、短读或 null | 无效范围在调用 source 前拒绝。返回块非 null 且长度严格等于请求值。回调之后再检查停止，取消时丢弃在途读取结果 |
| 第 N 项失败、显式停止、回调抛异常 | 逆序尝试每个已取得 lease 的 close，即使已有 close 失败也继续。按下文确定唯一异常和附加顺序 |

关闭结果优先级如下。检查点通过 `CancellationException` 表达停止。关闭期间没有检查点打断逆序清理。

1. 若进入清理前的异常是取消或 JVM `Error`，保留同一个实例为主异常，按清理顺序把所有其它关闭异常附加到它。
2. 否则，按清理顺序，首个由 close 抛出的取消或 `Error` 原样传播。其它 close 异常依次附加，再附加已有普通失败。若没有这类 close 异常且操作原本成功，则关闭后再检查一次停止；该检查点的取消异常原样传播，关闭异常按清理顺序附加。
3. 在其余情况中，只要有 close 失败，就抛内部 `CleanupFailed`，首个关闭失败为 cause，后续关闭失败按清理顺序附加，原普通失败最后附加。关闭全成功时，原普通异常原样传播。关闭失败永远不能交付成功值。同一异常实例不附加到自己。

合成验收矩阵覆盖各 source 方法的 `IOException`、普通运行时异常和取消，`openRead()` 和 `readFully()` 分别返回 null，必需、可选和全不可读分支，两个组的合计 `Provided` 数为 0/1/MAX/MAX+1，读取负偏移、0/1/MAX/MAX+1 长度、末端精确对齐、越界、溢出和短读，作用域外或其它线程的借用在调用底层 lease 前同步拒绝，重复 lease 对象，多个 close 失败的优先顺序，以及独立只读视图与不可变内容。

本批文件面为 `:api` 上表五个 Java 文件及 API 精确面/不可变测试，`:engine` 的 `internal/input/ArtifactInputScope.kt` 与对应内部测试，既有 Java 隔离样例和根 Gradle 现行边界检查。旧 K1 行为用原测试回归，当前边界仅允许列出的 Java 输入类型，继续拒绝 public facade、provider SPI、平台与 native 依赖。验收另检查源码、Java JAR 的 `jdeps`、三个本地坐标的 metadata 和空缓存 Java/Android 样例。应用仓库与发布凭据均在本批范围之外。

**状态。** 独立设计审查首次提出 `KSE-K2-INPUT-FAILURE-01` 与 `KSE-K2-INPUT-LEASE-02`。定点复审逐项关闭，阻断 0、重要 0、建议 0。本批按用户已确认的输入方案实施。K2 输入合同验收单独记录，K2 整体不据此置完成。

**验收。** 2026-11-19，`verifyK1Contract` 通过。JUnit XML 为 API 17 项、engine 100 项，合计 117 项，0 失败、0 错误、0 跳过。输入边界新增 21 项。源码检查覆盖 76 个 Java 文件、20 个引擎文件。主 API JAR 的 `jdeps` 结果仍为 `java.base`。初次运行的 JDK 25.0.3 在 `:android:javaDocReleaseGeneration` 失败，使用本机 JDK 21.0.11 重跑 `./gradlew verifyK1Contract verifyIsolatedConsumers` exit 0。三个本地 `0.1.0-SNAPSHOT` 的发布元数据通过检验，空白 Gradle 缓存的 Java、Android 样例均通过。Java 样例从 staging 主坐标编译新增输入类型。读取和租约只用合成数据验证。

#### 读取输入内容摘要

本批实现 §5.1 已计划的 content fingerprint 数据项，复用 K2 已验收的 `ArtifactInputScope`。内部 `ArtifactContentFingerprints.read` 在同一个租约中从头到尾读取每个可读来源，每块至多 `ByteChunk.MAX_BYTES`。输出记录来源 ID、实际读满的字节数和 SHA-256。可选不可读来源保留原原因和声明顺序。相同字节的两个来源仍分别记录。本批摘要仅描述所读取的字节，内核身份归并另有证据合同。

限额、失败、取消和逆序关闭沿用已有读取作用域。只有本次读取与清理全部成功后返回不可变结果列表，结果不保存字节视图或租约。范围限 `:engine` 的 `ArtifactContentFingerprints.kt`、现有 `Sha256.kt` 和对应测试，公共 Java 类型与已批准的会话合同保留。用预先计算的合成字节摘要覆盖短输入、跨块正好读满、不可读来源、第二块失败／取消和关闭失败。

**验收。** 2026-11-19 使用 JDK 21，干净工作产物上运行 `./gradlew --no-build-cache verifyK1Contract verifyPublicationMetadata`，exit 0。JUnit XML 为 API 17 项、engine 105 项，合计 122 项通过，失败、错误、跳过均为 0。新增 5 项用项目自建合成字节和 `shasum -a 256` 独立算出的预期值验证摘要、读取顺序和清理。源码检查为 76 个 API 文件、21 个 engine 文件，API JAR 仍只依赖 `java.base`。三个本地 `0.1.0-SNAPSHOT` 坐标的元数据验收通过。

#### 报告身份一致性回归

按 §5.3 核对已声明的 `BOUND`。两条同类 `STRONG` 声明各自关联至少一个 `ACCEPTED` 产物且值不同时，`ReportGraphValidator` 在该对象的 `identity.binding` 返回 `state.invalid`。只关联 `QUARANTINED` 产物的声明保留在报告中。用合成 Java 对象覆盖冲突、值相同及隔离产物三种情况，验证报告和预期对象使用相同判据。

**验收。** 2026-11-19，新增的冲突回归在修复前收到 `Verified`。修复后使用 JDK 21 运行 `./gradlew --no-build-cache --rerun-tasks verifyK1Contract`，exit 0。JUnit XML 为 API 17 项、engine 108 项，合计 125 项通过，失败、错误、跳过均为 0。新增的三项验证全部使用合成对象。

#### 来源可用状态

按 §5.2 将读取阶段能确定的可选来源状态与稳定原因一起保存在内部观测中。`ArtifactInputScope` 是这四种读取结果的分类入口。`ArtifactContentFingerprints` 按原顺序交付每个 `SourceId` 的观测。

| 读取阶段的事实 | 状态 | 原因 |
|---|---|---|
| 调用者声明 `UnavailableReason.ABSENT` | `ABSENT` | `input.absent` |
| 调用者声明 `UnavailableReason.DENIED` | `DENIED` | `input.denied` |
| 可选来源的 `openRead()` 抛 `IOException` | `DENIED` | `input.open_failed` |
| 可选来源的租约长度为零 | `EMPTY` | `input.empty` |

读满的来源返回 `Fingerprinted`，记录内容长度和摘要。报告验证器要求 `EnvironmentReport.capabilities` 按 `SourceId` 排序，`AVAILABLE` 必须引用报告内存在的产物，`ABSENT`、`DENIED`、`EMPTY` 等状态的产物引用为空。调用者声明的拒绝由 `DENIED` 表达，内部观测保留详细的稳定原因码。会话形成报告时需要可信的来源种类与产物关联，来源声明中的 `ArtifactKindId` 属于产物种类提示。

本批覆盖 `ArtifactInputScope.kt`、`ArtifactContentFingerprints.kt` 与对应现有测试。合成输入测试验证多个 `SourceId` 的状态、原因、顺序与摘要。`EngineReportVerifierTest.kt` 另用手工构造的 Java 报告和预期对象验证可用来源与被拒来源共存，并检查状态与产物引用不一致时的拒绝路径。必需来源的失败、取消及清理按已批准的输入合同处理。

**验收。** 2026-11-19 使用 JDK 21 运行 `./gradlew --no-build-cache verifyK1Contract`，exit 0。JUnit XML 为 API 17 项、engine 110 项，合计 127 项通过，失败、错误、跳过均为 0。引擎重跑并包含两项新增报告回归，API 测试结果为 up-to-date。证据覆盖内部读取和合成报告验证两个入口。会话组装 `EnvironmentReport` 尚未接入。

#### 隔离证据的身份校验

按 §5.3，含 `ACCEPTED` 产物的 `BOUND` 对象至少需要一条与已接受产物关联的强身份声明。只有隔离产物提供强声明时，共用的 `ReportGraphValidator` 在报告及预期对象的 `identity.binding` 给出 `state.invalid`。合成回归使已接受产物只声明弱证据，将唯一的强证据与隔离产物关联，再通过 `EngineReportVerifier` 核对两个错误位置。协调器现有的全隔离样例继续验证 `Invalid` 事实的诊断报告。

**验收。** 2026-11-19，新的合成回归在修复前返回 `Verified`。清理 `:api`、`:engine` 的重复构建副本并修正全隔离报告的兼容性后，使用 JDK 21 运行 `./gradlew --no-build-cache verifyK1Contract`，exit 0。API 17 项、engine 111 项，合计 128 项通过，失败、错误、跳过均为 0。新回归与现有全隔离诊断回归均通过。

#### 会话启动前验证来源状态

`ExtractionCoordinator` 对 `PreparedExtraction` 已提供的来源状态按 `SourceId` 排序，并在启动 Provider 前复用 `ObjectGraphValidator.validateEnvironment` 核对状态与产物引用。验证失败返回现有的 `Failed(INTERNAL_INVARIANT)` 和对应校验原因，随后沿会话路径关闭资源。通过校验的同一份不可变 `EnvironmentReport` 用于归并和最终报告。

本批修改限 `ExtractionCoordinator.kt`、`ExtractionCoordinatorTest.kt` 和测试用 `TestFixtures.kt`。合成回归验证 `DENIED` 携带产物引用时 Provider 启动次数为零、资源逆序关闭。成功报告用例同时验证来源顺序。读取结果到 `PreparedExtraction` 的组装仍是 K2 的后续工作。

**验收。** 2026-11-19 使用 JDK 21 重建 API 和引擎的生成产物。修复前协调器回归记录 Provider 已启动。修复后运行 `./gradlew --no-build-cache verifyK1Contract`，exit 0，API 17 项、engine 112 项，合计 129 项通过，失败、错误、跳过均为 0。合成回归确认无效状态在启动前失败、资源逆序关闭，成功报告的来源按 `SourceId` 排序。

#### K2 单provider调用与无状态合并设计（2026-11-20 用户批准实施；验收例外获批）

**基线与目标。** `ArtifactInputScope.use` 当前在返回前关闭全部租约；`ArtifactContentFingerprints.read` 只返回来源 ID、长度、摘要或不可用原因。`PreparedExtraction` 的环境、产物和身份仍由合成 fixture 填入。K2需从真实Java `ExtractionInput` 建立一次调用只运行一个provider的生产路径；该调用独立接受输入、移交/关闭租约并返回不可变`ProviderEvidence`，由caller决定是否继续调用其它provider及何时执行无状态`merge`。公共输入／输出仍只使用 Java object；caller 拥有来源对象的底层获取、持久化、格式转换与导出。K3 的 BTF 与 K4 的 symbol provider 不在此会话批实现。

```mermaid
sequenceDiagram
  participant C as Java caller
  participant E as Android facade and engine
  participant P as Selected provider
  participant M as Stateless merger
  C->>E: extract(BTF, requestSet, frozenInput) on caller worker
  E->>E: validate, read and fingerprint inputs, bind identity
  E->>P: run BTF provider only
  P-->>E: one terminal provider run
  E-->>C: ProviderOutcome with immutable evidence after cleanup
  C->>E: extract(SYMBOL, same requestSet and frozenInput)
  E->>E: independent read, fingerprint and identity binding
  E-->>C: ProviderOutcome with symbol evidence after cleanup
  C->>M: merge(requestSet, completedEvidence)
  M->>M: validate matching snapshots and reconcile
  M-->>C: final ExtractionOutcome and report
```

**公共调用形状。** `KernelSymbolExtractor`公开两个Java object方法：

```java
ProviderOutcome extract(ProviderKind kind, ExtractionRequestSet requestSet, ExtractionInput input);
ExtractionOutcome merge(ExtractionRequestSet requestSet,
                        List<ProviderEvidence> evidence);
```

Android Maven facade的唯一public构造与调用入口固定为：

```java
public final class AndroidKernelSymbolExtractor implements KernelSymbolExtractor {
    public AndroidKernelSymbolExtractor();
    @Override public ProviderOutcome extract(ProviderKind kind,
        ExtractionRequestSet requestSet, ExtractionInput input);
    @Override public ExtractionOutcome merge(ExtractionRequestSet requestSet,
        List<ProviderEvidence> evidence);
    public ReportVerifier reportVerifier();
}
```

该类位于`io.github.nickji2019.kernelsymbolextractor.android`，Android caller直接`new AndroidKernelSymbolExtractor()`。构造不接收或持有`Context`、source、request、session或native handle；只建立同版本immutable bridge/services与verifier引用，不读取输入、加载native库或创建线程。K5所需JNI库仅在选定disassembly调用中按既定typed初始化失败语义加载。`reportVerifier()`返回该facade持有的同一无状态implementation，独立于任何一次`extract/merge`。Android隔离Maven consumer须从这个构造入口实际调用两种方法与verifier，并检查构造时没有source读取或native初始化副作用。

`extract`对caller阻塞且只运行`kind`对应的一个provider；它在返回前关闭本次所有lease、mapping和临时资源，不保留跨调用session、缓存、executor或callback。内部执行线程的现行约束见本节“K3 调度纠正”。库从经真实Android测量的标准配置取得本次`effectiveLimits`并写入`ProviderEvidence.request`；caller不构造限额。任一null参数与当前版本未实现的kind在调用source前形成typed`ProviderOutcome.Rejected`。`ProviderKind`与§6.1首发的三个provider一一对应；一个provider可读取同类多个来源，但不得隐式运行另一provider。

**K2阶段历史证据规则（K3b revision-2起由§13取代）。** `ProviderEvidence`是`ProviderOutcome.Completed`携带的Java object，包含所选kind、完整request/effectiveLimits snapshot、producer/component builds、共同kernel identity、完整来源状态、根产物与该provider发现的子产物、该provider的expectation/run及diagnostics，没有`facts()`，不能单独作为最终profile。`merge`只接受非空证据列表，且每种`ProviderKind`恰好一份；它从完整request与kind重算每份evidence的exact ProbeRef集合，缺项、额外项、重复kind及跨版本/request/limits/来源字节与状态/身份混合均typed拒绝。比较同一批输入时，相同根的整个`ArtifactIdentity`（包括ID、kind、sourceKind、disposition、byteCount、SHA-256、null parent及identityClaimIds）、对应`SourceCapability`与共同`KernelIdentity`须structural exact相等；子产物按provider命名空间的稳定ID并集，重名异定义拒绝，所有parent必须闭合到共同根。不同provider的component identities按ID无冲突地合并。报告的`providerRuns`只包含已提交的provider，不暗示其它方法已运行。合并时才构造`ReportExpectation`、计算derived facts和所有`ResolvedFact`；只有合并后的`ExtractionOutcome.Completed`可供GhostLock projector检查发布策略。merge输入即使是caller重建的object也须先做有界结构和语义验证；它无法认证caller自有持久化格式的真实性。

**43499调用示意。** GhostLock以自己的工作调度分别取得`ProviderOutcome`，检查每次的`Completed`或处理`Rejected/Failed/Cancelled`，再把取得的证据交给`merge`。GhostLock可调整调用顺序或并行调用；每次库调用均阻塞至内部任务和资源收束后返回。caller并行调用时，其`ArtifactSource`须支持同时打开独立lease。GhostLock在自己的request/projector门核对本批必须执行的方法，不能把只含BTF的一份最终report当成“所有方法已验证”。若一次调用失败，caller可重试或只合并其余证据作为诊断；缺少必需provider的最终report不得由GhostLock发布为profile。

```java
AndroidKernelSymbolExtractor extractor = new AndroidKernelSymbolExtractor();
ProviderOutcome symbols = extractor.extract(ProviderKind.SYMBOL, request, input);
ProviderOutcome disasm = extractor.extract(ProviderKind.ARM64_DISASSEMBLY, request, input);
if (symbols instanceof ProviderOutcome.Completed s
        && disasm instanceof ProviderOutcome.Completed d) {
    ExtractionOutcome finalResult = extractor.merge(
        request,
        List.of(s.evidence(), d.evidence()));
    if (finalResult instanceof ExtractionOutcome.Completed done
            && extractor.reportVerifier().verify(done.report(), done.expectation())
                instanceof ReportVerificationResult.Verified) {
        // GhostLock先检查report().providerRuns()包含必需方法，再按策略使用report().facts()。
    }
}
```

**取消边界。** 每次`extract`各自有单调deadline；调用线程中断时等当前有限source/native调用返回，停止本provider、逆序清理，恢复interrupt标志并返回`ProviderOutcome.Cancelled(CALLER_REQUEST)`；deadline返回`ProviderOutcome.Cancelled(OPERATION_DEADLINE)`。caller source须按§K2输入合同保留interrupt标志，库在普通来源错误分类前检查它。`merge`是另一次有界纯计算，在caller线程检查interrupt/deadline并以`ExtractionOutcome.Cancelled`终止，不发布半份report。跨多次调用的总截止时间、取消与重试由GhostLock拥有。

**来源到报告。** 内部 resolver 对每个已声明的 `SourceId` 保留一条带原组别的观测；`OfflineArtifacts` 与 `LiveSnapshots` 的来源种类分别固定为 `source.offline`、`source.live_snapshot`，`Hybrid` 保留两组原次序。`ArtifactKindId kindHint` 仅指导识别，实际 `ArtifactIdentity.kind` 由受限解析确定。根产物 ID 在 provider 执行前按声明次序分配；同字节的两个来源保留不同根产物与 provenance。内部观测是 `sourceId/sourceKind/state/detailCode/rootArtifactId?`，其中原因码不进入 `EnvironmentReport`。同一来源观测一次性建立根产物和 `AVAILABLE` capability；其 `artifactId` 必须独占地指向该根产物（`parent=null`），`sourceKind` 与根产物完全相同。每个根产物恰有一条这样的 capability；两个来源不能共享一个根产物 ID，子产物只通过 `ArtifactParent` 回链。可访问但身份未能合并的根产物仍为 `AVAILABLE` 来源，产物本身标为 `QUARANTINED`，不得产生可接受 candidate。其它状态的报告引用为 null。按 `SourceId` 排序后创建唯一不可变 `EnvironmentReport`，由 `PreparedExtraction`、reconciler 和最终 report 共用；`ReportExpectation` 按 §4.6.7 不把动态 environment 当成静态收据。校验器要在 provider 执行前及外部 report verification 时拒绝非根、错误 sourceKind、重复引用和未被 capability 引用的根产物；这种结构核对不证明 caller 重建报告时的原始来源真实性。

**多来源身份集合。** 一份 report 只承载一个可合并的 kernel build。每个产物沿 `ArtifactParent` 归到其来源根；同根的已识别子产物可提供该根的 build-id、text SHA-256、BTF SHA-256 等 §4.6.3 强声明。两个根之间只有至少一条**同 kind、同 value 的 STRONG 声明**才有正向绑定边；同 kind 而 value 不同的任何强声明是冲突，优先于其它相同声明，同根出现同 kind 异 value 也视为冲突。弱 banner/release 不产生边。多根全部进入同一 `ACCEPTED` 集合的条件是：正向绑定图连通、任意可比较强声明均无冲突，且 architecture／endianness／word size 相容；此时 binding=`BOUND`。单根无强声明冲突且有强声明时可 `BOUND`，只有弱声明时为 `PARTIAL`，均只允许该一个根及其子产物参与 candidate。单根内部强声明冲突，或多根不能满足正向绑定、存在强声明冲突、只有弱声明时，所有已建立的根及其子产物均标 `QUARANTINED`，binding=`PARTIAL` 并保留关联声明与稳定诊断；被选定的provider仍到terminal，但candidate不得作为有效证据。完全没有合法身份声明，或根之间的 architecture／endianness／word size 互斥且无法构造单一 `KernelIdentity` 时，返回 `Failed(IDENTITY, identity.mismatch, <稳定原因>)`，不发布部分报告。无论来源是否 `required`，都不以输入顺序或票数挑选获胜内核；`required` 仍只约束获取与读满。

生产组装与 verifier 共用上述 report 可见的身份判据：`PARTIAL` 最多一个 `ACCEPTED` 根；`BOUND` 必须有至少一个 `ACCEPTED` 根和与其关联的 STRONG 声明，多个 `ACCEPTED` 根必须由正向强声明图连接且无同 kind 冲突；被隔离的根不能拥有 `ACCEPTED` 子产物或有效 candidate。报告中全部根隔离时，`PARTIAL` 与诊断表示“本次无可合并身份”，不表示一个可用的弱绑定内核；这取代先前合成用例允许全隔离 `BOUND` 的判定，测试须随新规则更新。验证器只检验当前对象图和静态 expectation；原始字节、逐根架构信息和 caller 声明的真实性不在现有 Java report 中，故它不能单独重读源字节、验证 SHA-256／架构判断真实性或证明环境动态结果未被 caller 改写。首版尚未发布，公共类字段不变，本次收紧的是语义校验。

| 来源观测 | 会话结果／报告状态 |
|---|---|
| `Unavailable(ABSENT/DENIED)`、可选 `openRead` 的 `IOException`、可选零长度 | 保留 `ABSENT/DENIED/EMPTY` 与内部原因；`artifactId=null`。必需来源在 acceptance 前 `Rejected(INPUT_ACQUISITION)`，不产生报告 |
| 已接受会话中的可选 `readFully` `IOException` | 丢弃该来源的部分 staging，记录 `DENIED` 与 `input.read_failed`；其它来源继续。必需来源的同类失败是会话 `Failed(COORDINATION, coordination.failed, input.read_failed)`，无部分报告 |
| `readFully` 返回 null／短块、source 运行时异常或预算／算术违规 | source 合同或会话完整性失败，返回 `Failed(COORDINATION, coordination.failed, <稳定原因>)`；不会降级为 `DENIED`，无部分报告 |
| 读满且成功识别、建立根 `ArtifactIdentity` | `AVAILABLE` 且引用该产物；仅内容 SHA-256 不足以认定 kernel identity |
| 已声明来源内容明确删减、损坏或格式不受支持 | `REDACTED/CORRUPT/UNSUPPORTED`，`artifactId=null`；逐来源详细原因保留内部。特定 provider 不支持某架构由其 applicability 表示，不把整份可读来源改成 `UNSUPPORTED` |

`sourceKind` 表示 caller 声明组的逻辑来源，不证明底层字节实际上来自设备或磁盘。`required` 只约束来源必须可获取并读满，不保证其格式能满足某个 fact。对已声明来源一源一行；boot 内未发现 BTF 且 caller 未声明独立 BTF 来源时，K3 的 provider 用 `NotApplicable/Miss` 表达该发现，不虚构一个没有 `SourceId` 的 `EnvironmentReport` 行。§14.2 的“BTF=ABSENT”应按此区分来源状态和 provider 结果。若 future consumer 需要逐来源的 public 原因，须另行修订 Java model；revision 1 的 `ExtractionDiagnostic` 没有 `SourceId`，不能声称它能回链每个不可用来源。

**所有权与失败。** 每次extract的预接受owner用现有验证／获取规则取得独立lease；失败时逆序关闭已取得者。接受点与 §10.2 一致：request snapshot 已冻结且全部可取得的 lease 已转交内部 session，早于本次staging/选定provider执行。`ArtifactInputScope.use` 的 digest 实现可复用块读取与摘要算法，不能作为生产会话的租约 owner，也不能在关闭后重新打开 source 冒充同一次 acceptance。本次调用使用单一读owner与有界、可重复读取的内部artifact视图，provider 只借用视图；interrupt/deadline 等当前 source 调用返回，停止继续取证，再关闭视图、staging 和 lease。每次`extract`进入时建立的单调deadline只覆盖该次acquisition、staging和选定provider；阻塞中不从别的线程关闭正在被借用的 lease。

**K2 本批范围与验证。** `:api` 增加`ProviderKind`、`ProviderEvidence`、`ProviderOutcome`与含`extract/merge`两个方法的Java `KernelSymbolExtractor` interface，并从未发布的revision-1 `ExtractionLimits`删除`maxConcurrentProviders`、将`sessionDeadlineMillis`改为`operationDeadlineMillis`，并将`CancellationReason.SESSION_DEADLINE`改为`OPERATION_DEADLINE`。`:engine`建立每次只接受一个provider的同步owner、标准限额、完整来源快照/归一化/身份绑定、生产`PreparedExtraction`构造和唯一`internal.bridge`；从现有coordinator拆出单provider materialization与无状态合并，两者复用同一ledger/reconciler/verifier规则。`:android`接入同版本facade。K2不实现BTF、symbol或disassembly provider；当前版本对尚未实现的kind在打开source前返回typed unavailable。K2以内部合成provider验证成功路径，以真实boot/raw Image corpus验证共同输入准备与身份绑定；不把合成结果称作真实符号提取。

合成Java/API与engine测试覆盖：从request＋kind映射出完整ProbeRef集合、删除一个ProbeRef及其observation仍被merge拒绝；同一调用只运行选定provider且其它provider计数为0；相同稳定输入的两次调用分别打开/关闭租约；普通provider失败留在其`ProviderRun`，不阻止caller运行别的provider；中断/每次deadline/cleanup failure没有部分证据；预中断时source调用数为0；caller source恢复interrupt标志后抛`IOException`归取消。merge测试覆盖空列表、重复kind与不同完成顺序，request/limits/build、完整EnvironmentReport、共同根整个ArtifactIdentity（含kind/disposition/identityClaimIds）和KernelIdentity任一不一致时拒绝；不同provider子产物允许并集，但同ID异定义或parent不闭合拒绝；两次相同公共diagnostic按完整tuple稳定去重、同provider同类型多candidate冲突fail-closed；合法跨provider同fact冲突按用户2026-11-20批准记NOT_RUN，待出现兼容provider再补测；derived只计算一次、只含已提交run的最终report与expectation、reconstructed object的有界结构验证，以及merge中断/超时无部分report。Java/Android隔离消费者从本地staging坐标验证`new AndroidKernelSymbolExtractor()`的exact构造、无Context持有／构造期source或native副作用、两种方法及verifier入口、未实现provider的typed结果和无状态merge边界；真实镜像与设备证据单独记录。K3–K5的真实parser/native、Maven release、GhostLock依赖/profile publication继续留后继批。

**逐文件写入面。** 新增`api/src/main/java/**/api/{ProviderKind,ProviderEvidence,ProviderOutcome,KernelSymbolExtractor}.java`、`engine/src/main/kotlin/**/internal/session/SessionOwner.kt`、`internal/input/ArtifactResolver.kt`、`internal/identity/KernelIdentityBinder.kt`、`internal/reconcile/ProviderEvidenceMerger.kt`、`internal/bridge/{EngineBridge,PlatformRuntimeServices,InternalEngineApi}`与`android/src/main/java/**/android/AndroidKernelSymbolExtractor.java`；定点修改现有`ExtractionLimits.java`、`CancellationReason.java`、`ReportVerifier.java`与`ArtifactSource.java`的JavaDoc、`ArtifactInputScope.kt`、`ArtifactContentFingerprints.kt`、`PreparedExtraction.kt`、`ExtractionCoordinator.kt`、`EvidenceProvider.kt`、`ProviderMaterializer.kt`、`ObjectGraphValidator.kt`、`ReportGraphValidator.kt`、`EngineReportVerifier.kt`、`engine/build.gradle.kts`、依赖锁和根`build.gradle.kts`。根构建门为唯一新API与Android facade定点开放，继续拒绝public session/stage/callback、Kotlin/Android/格式/CLI类型进入`:api`，拒绝engine平台依赖与native source。对应`:api/:engine`测试、Java/Android isolated consumer和必要受限corpus同批更新。若实现需要清单外production文件，先回计划说明原因和判据。K1 fake-provider协程测试须按单provider调用与纯合并语义迁移，旧PASS只作历史；除上述限额与取消命名外，公共Java report/request结构、Maven坐标和caller数据出口保持原边界。

**设计沿革与审查。** 2026-11-19非作者只读critic对`start → ExtractionSession → completion()`方案的四项finding曾全部关闭。用户随后纠正链式调用和内部状态；2026-11-20一次阻塞`extract(request,input)`但库内顺序运行全部provider的修订也曾经同岗定点复审为阻断0，其中`KSE-K2-BLOCK-INTERRUPT-01`在设计层关闭。用户在该版实施前再次要求每次仅解析一种provider，并明确选择“library无状态合并、GhostLock协调多次调用”。本节及§6.2/§10取代前述两个会话方案，旧critic PASS不授权本次公共合同、owner与报告组装修订；本轮已完成作者自检；非作者审查提出`KSE-K2-MERGE-PROBE-01`、`KSE-K2-MERGE-ROOT-02`、`KSE-K2-FACADE-03`三个阻断与`KSE-K2-MERGE-DIAGNOSTIC-04`一个重要项。作者已在原计划补充request＋kind完整ProbeRef重算、共同根完整对象比较、exact Android facade和诊断稳定并集，同岗只读定点复审已按原关闭条件逐项关闭，结论为阻断0／重要0／建议0，可进入用户明确批准gate；用户于2026-11-20在收到精确设计及审查结论后回复“继续”，本次K2实施获准。当时尚未运行本次实现测试、真实镜像或设备门；实施结果见下节。

**K2实施证据与获批验收例外（2026-11-20）。** `:api`现提供阻塞`extract(kind, requestSet, input)`与无状态`merge(requestSet, evidence)`的Java合同；`:engine`已移除生产协程入口及其直接runtime/test依赖，以单次调用owner完成真实来源读取、Android boot v3/v4与raw ARM64 Image识别、根/子产物摘要、共同身份绑定、单provider物化及清理；`:android`零参门面和仅供其使用的bridge已接通。首版三个内置provider仍按设计在source打开前返回typed `provider.unavailable`，合成provider只证明引擎执行路径，不代表BTF、symbol或指令实际解析。`kernel.text_sha256`的K2证据值取归一化ARM64 Image完整字节范围的SHA-256；boot容器另有完整root摘要，后继provider不得把该值解释成可单独定位的ELF section摘要。

使用JDK 21.0.11执行`./gradlew --no-build-cache verifyK2Contract verifyPublicationMetadata verifyIsolatedConsumers`，exit 0；JUnit XML为API 17项、engine 100项、隔离Android样例1项，合计118项，失败／错误／跳过均为0。API JAR `jdeps`仅见`java.base`。两个隔离消费者各用空白Gradle cache从本地三个`0.1.0-SNAPSHOT`坐标读取，Android样例实际构造门面、调用`extract/merge/reportVerifier`。真实A301SO boot v4输入的整个boot摘要由`shasum -a 256`独立得到`5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`；kernel payload长`47512064`字节，独立SHA-256为`83a36d57811b16e3742150a72236727300cbceb345850eca6aad0dd826dd0232`，受限Java来源测试核对归一化结果。该证据只证明读取、身份与门面，不证明真实符号／偏移、设备运行或发布。

2026-11-20按AGENTS.md §1、§2对K2原验收提出定点质疑：descriptor revision 1的BTF probe返回offset/signed，SYMBOL probe返回address，FactRequirement只有一个valueType，合法请求不能让两者对同一fact产生候选；ARM64 probe留待K5。因此原“合法跨provider同fact候选冲突”用例不可构造。同岗非作者critic已只读核对类型映射，结论相同。用户随后明确回复“批准跳过‘两个不同 provider 对同一事实给出冲突值’测试，进入K3”。K2该项记NOT_RUN，不冒充PASS；已通过的同provider同类型多candidate冲突回归证明当前fail-closed路径。若后继provider引入可共用值类型，须补跨provider回归；此前不得宣称跨方法冲突已验证。本次不增加public ProbeSpec或放宽request映射。沿革记录：2026-11-20 · AGENTS §1/§2 · 用户知情批准K2跨provider同fact测试NOT_RUN并进入K3 · 代价为该冲突路径未验证 · 偿还时机为出现可比较provider的批次。

#### 后续既有目标

- 后续计划保留 boot/raw Image normalization、capability 状态与 identity binding。
- 覆盖 offline/live mismatch；release 相同但 text fingerprint 不同必须拒绝合并。

### K3：BTF provider

- 只移植 BTF parser/provider；与 Rust 已知正确 corpus 对拍。
- 覆盖 anonymous/nested member、bitfield、enum64、endianness、truncation、cycle/depth/overflow。
- K3 完成前不进入 kallsyms。

#### K3 第一批：镜像内嵌 BTF 的真实取证（2026-11-20，用户授权进入K3；设计审查阻断0；首批实现与适用门通过）

**基线与目标。** K2 的公共输入、同步单provider执行及无状态合并已通过适用门；`ArtifactResolver`在本批开始前只识别Android boot v3/v4与raw ARM64 Image，`KernelIdentityBinder`只建立text digest声明，生产`BTF`在打开来源前返回`provider.unavailable`。用户2026-11-20批准把当前不可构造的跨provider同fact冲突用例记`NOT_RUN`并进入K3。本批只让已识别Image中的内嵌BTF产生真实`BtfMemberOffset/BtfTypeSize/BtfEnumValue`证据，不改变Java公共对象或Maven坐标；独立/live BTF根与ELF `.BTF`仍属K3后续，K3整体保持进行中，K4不提前开始。A301SO boot v4的现有受限输入中，独立只读扫描在boot偏移`36569676`找到一个BTF v1 header，声明范围`5788519`字节并落在kernel payload内；该范围SHA-256为`384f6f4915762a2d6e6a2686b590b951df29f8bb053dec2ae7ffe9e7d27af598`。这是设计时的独立候选范围证据；本批末的library解析和字段验收另见下方实施证据。独立按Linux BTF布局只读解码133452个type record，得到task_struct大小4608字节、mm成员偏移1312字节、rt_mutex_waiter大小88字节和pi_tree_entry偏移24字节；它们作为本批真实输入的外部expected值，不能由新parser重算作oracle。

**数据与控制流。** `SessionOwner`仍独占本次调用的来源lease。公共输入准备在每次已接受的调用中对已识别Image做有界BTF header/range探测，保持同一输入在未来各provider调用下的根、子产物和`KernelIdentity`相同；不运行BTF probe或其它provider。header须匹配Linux BTF v1的magic、endianness、flags、`hdr_len`及相对header末端的type/string区间；Image扫描命中完整BTF magic/version/flags后，只有`type_off`和`str_off`相对该命中点都已越出剩余Image的弱命中才按噪声忽略；A301SO假阳性big-endian命中位于boot偏移`36760464`，其`hdr_len=32768`、`type_off=4221501696`、`str_off=195035392`，两处section offset均不可能落在该Image内，故不遮蔽真实BTF。只要任一section offset仍落在剩余Image内，即视为可信候选；`hdr_len<24`、header/section计算越界或区间不闭合须typed失败。`hdr_len`不设4096经验上限，扩展header只有在完整范围闭合时才认领；公共识别以checked arithmetic检查两区间落在Image内、type_off四字节对齐、type区间不跨入string区间、string首尾NUL，选定provider再检查每个type record和被引用字符串的终止；不以caller的`kindHint`认定格式，不采用旧Rust“选最大候选”或延伸声明外string tail的启发式。无候选时不新增子产物；每个Image内唯一有效范围产生确定性ID为`artifact.root.N.btf`的公共`kernel.btf`子产物（N是既有root ordinal）；raw Image下parent为该root，boot下parent为`artifact.root.N.kernel`，offset均相对实际parent的Image字节，byteCount与SHA-256只覆盖声明范围，`claim.btf.N`的`kernel.btf_sha256`强声明同时回链子产物。BTF候选按每个已识别Image独立判零个／唯一／多个；仅同一个Image内有多个不同的有效范围才不择一、不认领该Image的BTF子产物或声明，并由选定BTF provider给该来源typed歧义失败，未来其它provider仍可运行；不同来源各有一个BTF不算歧义，分别保留产物和候选，再由既有root identity gate比较共同强声明；可信候选的坏header/range在BTF调用中形成typed失败，不读取越界；只有弱扫描命中时也按内嵌BTF缺失返回NOT_APPLICABLE。boot/root来源仍按其自身可读性标`AVAILABLE`，BTF内部格式损坏由选定BTF provider的typed失败表达，不把整个boot来源改成`CORRUPT`。

公共准备向本次内部上下文只交不可变BTF发现状态（无候选／唯一范围／损坏／歧义）及唯一范围的sourceId、子产物ID、source绝对偏移和长度；provider借用同一owner的ArtifactView读取，candidate位置则使用BTF子产物内的相对offset。只有选定`BTF`时才建立BTF type索引并执行所有request映射出的BTF ProbeRef；production descriptor在请求校验后按冻结kind映射确定，BTF的applicability在公共输入探测后冻结，不能因原K2的null descriptor前置拒绝而略过来源；`SYMBOL/ARM64_DISASSEMBLY`仍未实现，也不借公共探测运行BTF查询。descriptor的`engine.btf/TYPE_INFO`、component build及完整ProbeRef覆盖由engine冻结，caller不能注入provider。不存在内嵌BTF时返回带完整expectation的`NOT_APPLICABLE(btf.no_embedded_btf)` run；可信候选的header/range/type/string损坏时各相关ProbeRef给`Failed(btf.malformed)`，同Image多个有效BTF范围给`Failed(btf.ambiguous)`，未知BTF kind给`Failed(btf.kind_unsupported)`，解析预算超限给`Failed(btf.limit_exceeded)`，均不发布该来源候选；普通单probe确实缺失给`Miss(btf.not_found)`，其它probe继续。解析遵循Linux内核BTF格式：按magic选择字节序，逐kind核对固定/可变record尺寸和string边界，未知kind不猜record长度；`maxBtfTypes/maxBtfNestingDepth/maxBtfStringBytes/maxTemporaryBytes/maxProviderObservations`与本次deadline在分配、遍历和产出前生效。旧Rust只作已知正确语义的对拍oracle；其未检查slice、名称重复取最大、`wrapping_add`、未终止字符串和enum64符号处理不移植为成功规则。

**取值与失败。** 同名类型和匿名内嵌路径均枚举所有可解析匹配，不按成员数挑一个；BTF provider先为每个预期ProbeRef保留一条terminal observation名额，再按fact暂存并在追加每个candidate前检查`maxCandidatesPerFact`及剩余`maxProviderObservations`预算；超限丢弃该fact全部暂存候选，对该fact所有BTF ProbeRef给`Failed(btf.limit_exceeded)`，不让合法但过量输入落成`provider.contract_violation`或部分候选；同一ProbeRef的任一已匹配类型/来源发生不可表示或解析失败时，丢弃该ProbeRef全部暂存candidate，只发布一个`Failed`；多种失败按sourceId、typeId、record offset的稳定次序取第一项code，不让其它可表示匹配伪装为完整结论。全部匹配可表示且未超限时，同值保留不同位置的candidate，异值交给现有reconciler判`Conflict`。memberPath按声明顺序逐层走内嵌struct/union及匿名成员，typedef/const等限定符受深度和cycle检查；不隐式解引用指针。`BtfMemberOffset`只产字节偏移`OffsetValue(STRUCT_MEMBER)`；bitfield或非字节对齐成员因公共值不含位宽而分别给该ProbeRef的`Failed(btf.bitfield_unrepresentable)`或`Failed(btf.offset_unaligned)`，不截断位偏移。`BtfTypeSize`产`OffsetValue(TYPE_SIZE)`，数组乘法与累计偏移checked，溢出给`Failed(btf.size_overflow)`或`Failed(btf.offset_overflow)`；type循环/深度超限分别给`Failed(btf.type_cycle)`、`Failed(btf.depth_limit)`；`BtfEnumValue`产`SignedValue`，无法在signed long表达的unsigned enum64给`Failed(btf.enum_out_of_range)`而不环绕。上述逐ProbeRef失败使run terminal为`FAILED`；类型或成员确实不存在才给`Miss(btf.not_found)`，其它probe仍继续。每个candidate以BTF子产物ID、对应type/member/enum record的`ArtifactByteRange`和稳定recipe/observation ID回链；多来源或重复record不合并、不选winner。解析器局部异常进入该provider的terminal failure，调用cleanup后仍返回可合并的失败证据；来源I/O、取消、deadline和cleanup沿K2 owner规则处理，无部分证据。

**范围与验收。** `ProviderEvidenceMerger`把且仅把`artifact.root.N.btf`视为另一类公共子产物，核对其`kernel.btf` kind、同N root或kernel child parent、sourceKind、parent范围闭合、`claim.btf.N`双向回链，且`kernel.btf_sha256` claim.value exact等于该child.sha256；每份提交证据的公共BTF子产物ID集合及同ID完整`ArtifactIdentity`必须exact一致，仍拒绝其它越过选定provider namespace的child。生产写入限`ArtifactResolver.kt`、`KernelIdentityBinder.kt`、`ExtractionCoordinator.kt`、`EvidenceProvider.kt`/`ProviderContext`、`ProviderEvidenceMerger.kt`、新增`internal/btf/{BtfIndex,BtfEvidenceProvider}.kt`；对应engine测试、`README.md`与本计划定点更新，不改公共API、Android门面、Gradle/module或GhostLock。先以项目自建小BTF fixture和旧Rust已知正确fixture验证type/member/enum、匿名/嵌套、重复名冲突、同名一可表示一bitfield/enum越界时只有Failed无部分candidate，以及maxCandidatesPerFact/maxProviderObservations的MAX/MAX+1、boot与raw两个来源各一个BTF的非歧义合并及同root双BTF歧义、bitfield、enum64 signed最小/最大及unsigned signed-long边界、大小端、缺失和恶意header与伪magic噪声（包括`hdr_len=23`可信坏header、仅改为`4097`但范围不闭合的可信坏header、真正闭合的`4097`扩展header、假阳性+真BTF、仅假阳性、仅坏header）/重叠或未对齐section/非NUL首尾string/record/string引用/cycle/overflow，并核对各稳定reason code及run terminal；再从真实A301SO boot输入按完整SHA/范围确认BTF子产物，查询至少一个已由独立oracle核对的字段值。无BTF镜像须`NOT_APPLICABLE`，坏BTF须有typed失败；重复调用的report身份相同，BTF候选经公开`extract → merge → ReportVerifier`可复核；两来源各一个BTF时公共child集合可合并，同ID异定义、缺少公共child、错误kind/parent/sourceKind/claim及伪装成公共ID的其它child均拒绝；source只开关一次且不建线程。运行受影响unit/contract、publication metadata及隔离Java/Android消费者门；真实镜像只证明该输入的字段取证，不推出设备运行、GhostLock profile可用或Maven release。独立/live BTF来源身份、ELF、与boot无法证同一内核时的关系在K3后续单独细化，当前不得用来源名称或caller hint强行绑定。

**K3第一批设计审查。** 2026-11-20同岗非作者critic只读核对K3a的公共BTF子产物namespace/合并约束、逐ProbeRef失败和预算保留、双来源歧义、format边界及真实镜像oracle；作者已在原计划定点关闭所提事项。复审结论为阻断0／重要0，可实施用户已授权的K3a范围；production、真实镜像解析、独立/live BTF、设备与发布均未据此通过。

**K3第一批复审补录与实施证据（2026-11-20）。** 实现中A301SO Image出现一处偶发big-endian魔数命中。首版仅以`hdr_len`在24–4096外过滤的澄清经同岗非作者critic定点复审提出阻断`KSE-K3A-HDRLEN-NOISE-01`：它会把可信坏header误判为无BTF，并错误拒绝可闭合的扩展header。原计划已改为按两个section offset均越出剩余Image区分弱命中，可信坏header typed失败，闭合扩展header可认领；同岗定点复审确认原阻断关闭，剩余阻断／重要项均0。该审查只证明设计语义，后续代码与测试分别过门。

生产BTF在已识别raw ARM64 Image与Android boot v3/v4内提供type size、member offset、enum值；公共准备对各provider调用建立相同BTF child/claim身份，单次调用借用同一source lease，provider失败无部分candidate，merge验证公共子产物、父子范围和digest声明。项目合成BTF corpus及GhostLock旧Rust `plugin::tests::image_btf`已知正确fixture对拍覆盖named/anonymous成员、enum64大小端与signed边界、重复类型冲突、不可表示分支、限额MAX/MAX+1、两来源各一个与同Image双BTF、header可信度、重叠／未对齐section、string端点／引用、record引用、cycle/depth/overflow、miss、伪造公共child和重复调用确定性。真实A301SO boot输入由测试核对完整boot SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`、kernel SHA-256 `83a36d57811b16e3742150a72236727300cbceb345850eca6aad0dd826dd0232`、BTF child长`5788519`、Image相对偏移`36565580`及BTF SHA-256 `384f6f4915762a2d6e6a2686b590b951df29f8bb053dec2ae7ffe9e7d27af598`；由library提取的四值分别为`task_struct.size=4608`、`task_struct.mm=1312`、`rt_mutex_waiter.size=88`、`rt_mutex_waiter.pi_tree_entry=24`，与独立只读解码一致，且`extract → merge → ReportVerifier`通过。

JDK 21.0.11在最终生产代码和测试增补后执行`:engine:clean :engine:test --no-build-cache`及`./gradlew verifyK2Contract verifyPublicationMetadata verifyIsolatedConsumers --no-build-cache`，两次均exit 0。最终JUnit XML：API 17项、engine 114项、隔离Android样例1项，合计132项，失败／错误／跳过均0；隔离Java样例执行compile和坐标校验。前两次完整门禁受旧生成目录的同名` 2.class`／` 3.class`冲突副本阻断，三个module的Gradle clean清理后通过；一次K2真实boot旧测试期待2个产物，按新公共BTF child改为3个并逐一核对强声明后通过。该结果只证明K3首批内嵌BTF和本地staging／消费者兼容；K3整体仍进行中，独立/live BTF根和ELF `.BTF`未实现，设备、Maven Central与GhostLock集成均未运行。

#### K3 第二批：显式 BTF 准备与单 provider 输入（历史revision-2，已由K3-R取代）

**真实调用。** GhostLock 从自己的 URI／文件／设备读取适配器构造 `ArtifactInput`，在自己的工作线程上对每个要用的来源调用一次库的 `prepareBtf`。库阻塞读取并在返回前关闭租约；成功结果是自包含、不可变、无 `close()` 的 Java BTF 表对象及转换来源记录。GhostLock 把一项或多项准备结果交给一次 BTF provider 调用，取得 `ProviderEvidence`，再决定是否合并其它 provider 的 evidence。调用者控制线程、来源集合、重试、跨来源归组与 report/profile 存储；库不持有隐藏会话或线程。示意如下，异常状态也通过 typed outcome 返回：

```java
BtfPreparationOutcome prepared = extractor.prepareBtf(
    bootInput, SourceOrigin.OFFLINE, BtfTarget.AARCH64_LE);
if (prepared instanceof BtfPreparationOutcome.Completed completed) {
    ProviderOutcome btf = extractor.extract(ProviderKind.BTF, requestSet,
        new ExtractionInput.BtfTables(List.of(completed.preparation())));
    // caller selects completed evidence and invokes merge(requestSet, evidence)
}
```

**公共合同草案。** `KernelSymbolExtractor`增加阻塞 `BtfPreparationOutcome prepareBtf(ArtifactInput source, SourceOrigin origin, BtfTarget target)`。`SourceOrigin.OFFLINE/LIVE_SNAPSHOT` 分别映射既有 `source.offline/source.live_snapshot`；不能由 `ArtifactInput.kindHint` 推断来源分组。`BtfTarget` revision 1含 `AARCH64_LE/AARCH64_BE`，明确 caller 为裸 BTF 声明的架构、位宽和内核字节序；[Linux BTF文档](https://docs.kernel.org/bpf/btf.html)说明magic可识别目标字节序，[ARM64 boot协议](https://kernel.org/doc/html/v6.14/arch/arm64/booting.html)规定现代Image flags bit 0标记内核字节序，因此能验证时必须与声明相符；后续ELF的`EI_DATA/e_machine`同理验证。旧Image头部无法证明的部分在转换记录标为`CALLER_DECLARED`。`BtfPreparationOutcome`是 `Completed(BtfPreparation)`、`Rejected(stage,failure)`、`Failed(stage,failure)`、`Cancelled(reason)` 四种 Java sealed variant，stage/failure/reason沿用现有 API 类型。`BtfPreparation` 是只读 Java interface，只暴露 `sourceId/origin/required/producer/effectiveLimits/target/state/sourceByteCount/sourceSha256/reasonCode/trace/btfByteCount/btfSha256` 这组数据（来源未完整读取时来源长度／摘要同为null；未识别根时trace为null；非READY时BTF长度／摘要同为null；reasonCode始终存在）；engine 的私有不可变实现额外封装有界 BTF bytes/index 与来源图，不暴露构造器、handle、租约或内部 parser 状态。调用者只需把这个 Java 对象交给 BTF provider；外部 interface 实现、旧 producer/limits 或与内部表不一致的对象在 `extract` 入口 typed 拒绝。状态区分 `READY`、`BTF_ABSENT`、`SOURCE_UNAVAILABLE`、`FORMAT_UNSUPPORTED`、`SOURCE_CORRUPT`、`BTF_CORRUPT`、`BTF_AMBIGUOUS`、`LIMIT_EXCEEDED`；required 来源缺失／读取失败遵守 K2 顶层拒绝或失败语义，optional 来源返回有状态的 `Completed`。`ExtractionInput.BtfTables(List<BtfPreparation>)` 是新 provider 专用输入；`extract(BTF, …)` 只接受它，旧 `OfflineArtifacts/LiveSnapshots/Hybrid` 对 BTF 在打开来源前返回 `btf.preparation_required`，其它 provider 不因本批自动调用转换。所有准备结果在 BTF 调用完成前保留，非 READY 来源仍进入环境状态和 BTF applicability／failure 判定，不被静默丢弃；若整组没有可识别的来源根，则返回 typed `Failed(IDENTITY, identity.no_recognized_kernel)`，不伪造空身份报告。

**来源与限额。** `ArtifactConversionTrace(sourceId, rootArtifactId, outputArtifactId, targetEvidence, steps)`在来源被识别为受支持根且完整摘要可得时存在；无可识别根时仍可记录已读来源的字节长度／摘要，但没有 trace 或伪造 root。`ArtifactConversionStep(operation, inputArtifactId, outputArtifactId, inputOffset?, inputLength?, outputKind, outputByteCount, outputSha256)`按线性顺序记录有界切片；offset/length相对紧前一步输入，等于切片输出字节数，并与输出artifact的`ArtifactParent`、kind、大小、SHA-256相符。`targetEvidence`区分`CALLER_DECLARED/HEADER_CONFIRMED`，原始来源长度／摘要由root `ArtifactIdentity`给出。本批操作码为 `BOOT_KERNEL_SLICE`、`IMAGE_BTF_SLICE`；后续 ELF/压缩步骤在各自批次细化，不预设非连续产物的 parent 规则。裸 BTF 无转换步骤，`rootArtifactId==outputArtifactId`且 BTF digest等于原始来源digest。boot/Image 无BTF、BTF损坏或索引超限时，trace停在最后已确认的kernel image；只有其`READY`结果能以派生BTF child作为`outputArtifactId`，长度／摘要须与私有表完全一致。raw BTF的零步trace始终以原始`kernel.btf` root作为`outputArtifactId`，包括`BTF_CORRUPT/LIMIT_EXCEEDED`；这只证明原始字节身份，不声称解析成功。已识别raw BTF即使类型记录损坏仍可有root和字节摘要，但 provider对其返回失败、无部分candidate；未能识别为raw BTF的坏magic不伪造root。`ProviderEvidence`、`KernelExtractionReport`、`ReportExpectation`均在 `artifacts` 后追加按 `SourceId` 排序的 `List<ArtifactConversionTrace>`，verifier核对root、步骤、输出artifact及BTF claim回链。它是数据来源陈述，不是通过对象构造就能验证的密码学真实性；caller存储其外部表示时仍负责真实性。来源 `kindHint` 只辅助错误分类，不代替 magic/header 或 BTF header 检查。每个 prepare 调用最多打开一次独立 lease；完整来源 hash、每一步大小与累计临时内存按 `ExtractionLimits` 和 deadline 检查，先检查预算再分配；取消、读取失败和 close 失败均不返回半成品。BTF表和转换记录由 caller 持有到丢弃对象；库不跨调用缓存。现有`BtfIndex`的`Reader`读取原lease且保留准备调用的checkpoint；本批必须改为自持有界BTF字节与索引，并把查询时的checkpoint从`extract`参数传入，不能在第二次调用沿用已过期的准备deadline或已关闭lease。每次调用有独立deadline，caller负责多次调用的总耗时；`extract(BTF)`对完整列表先拒绝重复`SourceId`、producer/limits/target不一致，再核对`maxRootArtifacts/maxTotalArtifactBytes/maxTemporaryBytes`的全组合计和request预算，不以逐表通过代替整组通过。K3 首批的 `BtfIndex` 查询语义、逐 ProbeRef 失败和候选预算不变，但解析索引移到准备阶段，provider只查询已准备的 BTF 表，不扫描 boot、ELF 或压缩流。

**完整来源观测。** revision-2的`SourceCapability`在既有`sourceId/sourceKind/state/artifactId`后增加nullable `sourceByteCount/sourceSha256`；两字段必须同为null（未能完整读取）或同为非null（已完整读取并计算摘要）。已识别根时两字段与root大小／摘要exact相等；未识别但已读完的坏容器／不支持格式仍保留完整摘要，无根且无trace；读中失败不把部分hash当完整输入。`ReportExpectation`在新增conversion trace后也加入`EnvironmentReport`，与`ProviderEvidence/KernelExtractionReport`中的环境一起冻结来源状态和摘要；`ReportVerifier`检查report与expectation的环境exact相等，再核对每个capability的root／摘要结构。库只验证对象关系和自己刚读出的hash，不把caller持久化对象的结构一致性当来源真实性证明。

**多来源BTF决议。** BTF provider先按`SourceId`稳定顺序检查所有准备结果：有任一`BTF_CORRUPT/BTF_AMBIGUOUS/LIMIT_EXCEEDED`就给所有BTF ProbeRef对应的`Failed`观测，原因取首个坏来源的`btf.malformed/btf.kind_unsupported/btf.ambiguous/btf.limit_exceeded`，不发布其它READY来源的部分candidate。没有这些硬失败而至少一项`READY`时只查询全部READY表；optional的`BTF_ABSENT/SOURCE_UNAVAILABLE/FORMAT_UNSUPPORTED/SOURCE_CORRUPT`仅留各自`SourceCapability`、不产候选，也不阻止其它READY取证。没有READY但有已识别根时，BTF provider为`NOT_APPLICABLE(btf.no_table)`；无已识别根依前述identity失败，不制造空report。因此`READY+SOURCE_CORRUPT`及`READY+FORMAT_UNSUPPORTED`仍能给候选，`BTF_ABSENT+SOURCE_CORRUPT`为NOT_APPLICABLE，三者均保留无根来源的状态及完整可读时的摘要。

**格式识别优先级。** 先检查offset 0的`ANDROID!`；少于44字节或v3/v4头部尺寸、kernel范围损坏为`SOURCE_CORRUPT`，能读取offset40的版本但为v0/v1/v2或未知版本则为`FORMAT_UNSUPPORTED`，完整v3/v4内含本批未支持的gzip/LZ4 payload也为`FORMAT_UNSUPPORTED`，都不降级重解读。[AOSP boot头部文档](https://source.android.com/docs/core/architecture/bootloader/boot-image-header)确认旧版本本身是有效格式。否则分别做有界结构验证：raw Image至少64字节、offset 56为`ARMd`、`res2/res3/res4`全零、flags的保留位4–63全零，非零`image_size`不得小于64；`image_size=0`按ARM64旧头允许，无法由旧flags证明的目标字节序只作caller声明。raw BTF须offset 0有任一字节序magic，且version/flags、header和type/string区间按K3a闭合规则可信；type records的深入解析在识别后进行。仅Image结构可信时按Image（即使`code0`前两字节碰巧是BTF magic）；仅BTF结构可信时按raw BTF（即使其offset56碰巧是`ARMd`）；两者都可信返回`Failed(stage=COORDINATION, failure=coordination.failed/input.format_ambiguous)`，无准备对象或root。两种magic都出现但两种结构都坏时为`SOURCE_CORRUPT`且无root；只有raw BTF magic而header坏时仍认领raw BTF根并给`BTF_CORRUPT`；只有Image magic且头部截断或非零image_size小于64为`SOURCE_CORRUPT`；保留位或`res2/res3/res4`非零按未来扩展保守归`FORMAT_UNSUPPORTED`。`kindHint`不决定胜者，未知magic为FORMAT_UNSUPPORTED。Image头字段的判据来自[ARM64 boot协议](https://kernel.org/doc/html/v6.14/arch/arm64/booting.html)，不得用`image_size<=文件长度`误拒含BSS的合法Image。

**合并与身份草案（revision-2 历史，已被 K3-R 取代）。** 公共 `modelRevision` 提至 2，request `descriptorRevision` 仍为 1；BTF准备结果／evidence／report／expectation记录相同来源链，旧revision-1对象不能按新规则伪装为revision-2。现有按调用内 ordinal 生成的 `artifact.root.N` ID 改为 `artifact.root.` 加 `SHA-256("kse-root-v2\0" || UTF8(SourceId) || 0x00 || raw source SHA-256 bytes)` 的64字符小写十六进制表示，保证不同 provider 各自只读所需来源时不会错误碰撞；同 ID 不同定义拒绝。对应子产物ID以该root ID追加 `.kernel`／`.btf`，claim ID以同一root摘要生成，recipe中的root标识也由ordinal改为该摘要，避免不同调用次序改变证据身份。本批只产生连续切片子产物并用 `ArtifactParent` 核对范围；解压形成的非连续产物ID与衍生来源规则留待压缩批设计，caller `SourceId` 的 `kse.` 前缀从本批起保留给库，避免后续碰撞。独立raw BTF的root kind为`kernel.btf`、带`kernel.btf_sha256`强声明；boot/raw Image同时保留`kernel.text_sha256`，有BTF时再加`kernel.btf_sha256`。`merge(requestSet, evidence)`本身是 caller 对所提交来源属于同一目标的声明：所有已接受根的完整kernel Image SHA-256相同且其它强声明不冲突时为 `BOUND`；只有BTF摘要相同、没有共同完整kernel Image摘要或其它结构相容但不能独立绑定的组合均为新 `CALLER_GROUPED`，保留各来源为可用证据，绝不称为 `BOUND`。单根本身为 `BOUND`；revision-2中 `PARTIAL/QUARANTINED` 不表示caller grouping。同一`SourceId`在不同provider evidence中出现时，`SourceCapability`完整字段必须exact一致；任何`ABSENT/DENIED/AVAILABLE`状态变化、来源类别变化、完整读取指纹变化或root ID／定义变化都返回`Failed(IDENTITY, identity.mismatch)`，不选一边；两边未读且状态相同可去重，两个相同指纹／状态可合并。相同kind强声明异值或架构／字节序／位宽矛盾也以同一失败终态拒绝。merge对root、环境、claim与转换记录作有界并集，保持request/limits/build exact一致和provider kind唯一；同SourceId两边都有trace时按下段的有界前缀规则合并；不相容trace仍以`Failed(IDENTITY, identity.mismatch)`拒绝。`ReportVerifier`从最终report/expectation复算身份绑定、来源根和trace结构；它不持有原始provider evidence，不能重演merge入参间的逐份比较。上述 `KernelIdentity.binding` 消费要求已失效；revision-3 的 `VerifiedCrossMethod` 只表示caller所提交的不同方法证据同值，目标同一性由caller负责。

**K3b 同源转换链合并修订（2026-11-20，待独立复审和用户批准）。** 原先要求同`SourceId`的trace完全相同，与同一boot/Image分别调用BTF和Symbol provider矛盾：BTF准备会新增`IMAGE_BTF_SLICE`并以BTF子产物为终点，Symbol调用按单provider边界只到Image，不能隐式搜索BTF来凑相同trace。修订为：先要求两份`SourceCapability`全部字段、root artifact ID／定义和公共转换步骤exact相同；两条trace的`steps`必须有一条是另一条的完整前缀，较短链的`outputArtifactId`必须等于较长链在下一步骤的`inputArtifactId`（等长时终点必须相同）。合并取较长链；`targetEvidence`取两份中较强的`HEADER_CONFIRMED`，否则为`CALLER_DECLARED`。输入顺序不得影响选择；额外BTF子产物、父子范围、摘要与BTF强声明仍须由提供较长链的原evidence及最终report分别通过既有图校验。相同root但步骤分叉、不同终点或相同来源的能力／指纹冲突仍返回`Failed(IDENTITY, identity.mismatch)`；没有原始字节的reconstructed evidence不能仅凭trace自证真实。非BTF provider继续只做自己的来源归一化，不扫描BTF；BTF provider继续独立准备和查询。门禁加同`SourceId`的boot/Image BTF evidence与合法合成Symbol evidence短长链、反向提交顺序、等长不同`targetEvidence`、分叉链和来源指纹冲突；真实Symbol provider属于K4，不在本批声称通过。此修订只改变merge对同源trace的相容性判定；L级差异在审查和批准前不实施。

**状态与终态矩阵。** 完整且唯一的raw/内嵌 BTF为`READY`，根及BTF claim可复核；完整boot/Image但没有BTF为`BTF_ABSENT`，根仍`AVAILABLE`、BTF provider在全组无READY/坏BTF时为`NOT_APPLICABLE`；可信坏BTF、同Image多个有效BTF或解析预算超限分别为`BTF_CORRUPT/BTF_AMBIGUOUS/LIMIT_EXCEEDED`，已识别根仍`AVAILABLE`，BTF provider即使另有READY也以稳定原因码`FAILED`且无部分candidate。依上述双签名规则认领raw BTF后，其offset 0匹配任一BTF magic即形成`kernel.btf`根，完整读取后即使长度小于24、version/flags不支持、header或section越界、type record损坏，也返回`Completed(preparation.state=BTF_CORRUPT)`并保留root/零步trace/原始摘要；对应reason分别用`btf.malformed`或`btf.kind_unsupported`，provider按同一原因生成失败观测，无BTF candidate。offset 0 magic不匹配（即使`kindHint`写BTF）为`Completed(preparation.state=FORMAT_UNSUPPORTED)`，完整可读时保留来源摘要但无root/trace；已支持版本的坏boot/Image容器边界为`Completed(preparation.state=SOURCE_CORRUPT)`且无root/trace；已识别但本批不支持的版本／扩展为`Completed(preparation.state=FORMAT_UNSUPPORTED)`，无其它根时顶层identity失败。raw BTF magic或Image可靠flags与声明target相反、可信内嵌BTF与Image flags相反，统一返回`BtfPreparationOutcome.Failed(stage=IDENTITY, failure=ExtractionFailure(code=identity.mismatch, detailCode=btf.target_mismatch))`：关lease，不发布`BtfPreparation`、root或trace，caller可修正target后重试；扫描仍先按K3a弱命中规则忽略噪声，不能把A301的假BE magic当冲突。optional `Unavailable/open/read`映射`ABSENT/DENIED`并继续其它来源；required依K2顶层拒绝／失败；取消、超时、close失败各以既有typed终态返回且不泄漏lease。不同字节序的raw BTF在匹配的`BtfTarget`下分别可解析；A301SO真实boot v4的Image `image_size=48168960`、flags=`0xA`（bit0为LE）是本批回归输入。`ReportVerifier`要求每个转换trace有且仅有一个对应已识别来源根、source capability和最终输出；同root的冲突trace、断链、错误range/hash/claim均拒绝，不能靠只写trace伪造真正的源字节验证。trace列表每份最多`maxRootArtifacts`项，本批每项最多2个切片步骤；公开对象和snapshot均实施该限制及绝对节点上限，步骤的nullable offset/length只为后续非切片格式保留，不在本批放宽当前切片规则。

**限额失败分层。** lease声明的来源大小超`maxArtifactBytes/maxTotalArtifactBytes`在读取前返回`Rejected(stage=INPUT_ACQUISITION, failure=input.acquisition_failed/limit.exceeded)`，没有准备对象；来源可完整读取并识别root、但BTF索引超`maxBtfTypes/maxBtfStringBytes/maxTemporaryBytes`时返回`Completed(preparation.state=LIMIT_EXCEEDED, reasonCode=btf.limit_exceeded)`，不保留部分index，后续BTF provider以同一原因全组Failed。多份准备对象单独合规但合计越过`maxRootArtifacts/maxTotalArtifactBytes/maxTemporaryBytes`时，`extract(BTF)`在查询前返回`Rejected(stage=REQUEST_VALIDATION, failure=request.invalid/object.limit)`；这些路径都不发布部分evidence。

**K3 分批、逐文件范围和门。** 本批实现上述公共合同、merge修订、独立/live raw BTF、现有uncompressed Android boot v3/v4与raw ARM64 Image的显式准备，旧自动 boot-to-BTF 入口退出生产。API改动限`KernelSymbolExtractor`、`ExtractionInput`、`ProviderEvidence`、`KernelExtractionReport`、`ReportExpectation`、`SourceCapability`、`IdentityBindingState`及新增准备／来源／转换 Java model；Android门面只增加委托；engine限`EngineBridge`、`SessionOwner`／`ExtractionCoordinator`、`ArtifactResolver`／`KernelIdentityBinder`、`BtfIndex`／`BtfEvidenceProvider`、`ProviderEvidenceMerger`、`ObjectGraphValidator`／`ReportGraphValidator`／`ObjectGraphSnapshot`／`EngineReportVerifier`及其直接使用的排序和候选ID逻辑；测试、隔离consumer、`README.md`与本唯一计划随合同更新。`ObjectGraphSnapshot`必须登记report/expectation两个新trace列表、步骤列表、SourceCapability与步骤的nullable字段和各自上限；merger对ProviderEvidence中的trace列表作同等有界校验，否则rev2对象会被现有`kind.unknown`门拒绝或在merge前失去限额。此批不改Gradle module/坐标、Maven release或GhostLock production，不把`vendor_boot`物理布局、Symbol、disassembly、OTA ZIP/payload当作BTF解析。下一批在同一准备入口增加ELF64 `.BTF`、gzip与旧式分块LZ4，未知格式仍为`FORMAT_UNSUPPORTED`；K3整体要在这些来源与失败矩阵过门后才可关闭。旧Rust `boot.rs`的gzip、LZ4 legacy多块、短块终止／零填充、offset-0填零仅作格式案例；下一批须以限额和截断测试核对这些行为，不移植其无界`read_to_end`、固定256MiB上限、选最大BTF候选、延长声明外字符串或虚拟地址推物理地址。验证覆盖公开Java/Android调用、独立/live BTF与A301SO同一四字段对拍、无BTF/损坏/多候选/大小端、预算0/1/MAX/MAX+1、预中断／deadline／cleanup、重复调用确定性、不同来源merge／同名冲突／`CALLER_GROUPED`与强身份冲突，以及`ReportVerifier`对伪造来源链的拒绝；随后运行受影响contract/unit、publication metadata和隔离消费者门。真实镜像对拍不外推Maven release、GhostLock profile或设备成功。

**K3第二批设计审查（2026-11-20）。** 作者沿当前Java/Android facade、K3a BTF index/来源owner、merge/verifier和真实A301SO头部完成自检；同岗非作者critic只读审查初稿及定点修订。无根来源指纹、重复SourceId状态、raw BTF坏头/target、trace和预算终态、双格式签名、Android boot版本、不适用/损坏分层、`ObjectGraphSnapshot`写入面与§14旧矩阵均按原条件关闭；最终阻断0／重要0，可进入用户批准gate；用户2026-11-20随后回复“批准”，授权本节K3第二批生产实现及适用验证。这只是设计结论，不是production、真实镜像复验、设备、GhostLock或发布通过。

**K3 调度纠正（2026-11-20 用户新裁定；已恢复实施）。** 本条取代§6.2与早期K2叙述中的“库不创建worker／只在caller线程执行内部工作”，也取代K3第二批沿用的循环式deadline／interrupt checkpoint安排；单provider、阻塞Java方法、调用者决定调用线程和无状态merge保留。公开的`prepareBtf`、`extract`、`merge`与验证入口只在调用完成后返回Java终态对象；不增加`Future`、`CompletionStage`、异步session、回调注册、查询状态或进度轮询。用户随后明确普通Java线程同样可用于内部并行；相互独立的来源任务可以由本次调用拥有的普通线程处理，或在运行时支持时由虚拟线程处理，且不把启用并行作为K3第二批验收前提。现有`:api/:engine/:android`产物目标Java 17；[Android `Thread` API](https://developer.android.com/reference/java/lang/Thread)明确当前Android未实现虚拟线程，因此Android只能选择兼容的普通线程或顺序执行。[Java 21虚拟线程文档](https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html)说明虚拟线程适合等待I/O的并发，不能假定BTF CPU解析会因虚拟线程本身加速；并行是否启用须以相互独立的实际工作和测量为依据。

内部任务推进以输入读取完成、解析阶段完成、任务完成和截止时间触发等确定事件为界；等待使用阻塞join／屏障等事件机制，不使用`sleep`、忙等、反复查询`Future.isDone`、时钟或进度状态。遍历字节／类型本身仍是正常算法循环，不夹带按迭代次数／固定时间间隔读取时钟或任务状态的轮询；中断／取消在具名的有界阶段边界响应。deadline由一次性定时等待事件发布停止状态，调用返回前join计时线程；若底层同步read/native调用不响应中断，仍按“有限调用返回后才清理”的资源边界处理，不在使用中强行关闭lease或handle。每个来源lease由唯一调用线程拥有，结果和失败原因按caller输入顺序归并。K3-R当前顺序实现只在调用开始／完成、来源取得与读取完成、BTF解析或单个probe完成、合并阶段边界检查停止状态；字节扫描、BTF记录和support遍历循环不做时钟或状态轮询。预中断、阻塞读取后deadline和close失败已回归；这不表示底层不可中断read可被deadline抢占。可选普通／虚拟线程优化须另有运行时分派和性能证据，不把未实现的并行记作K3通过。

本次作者自检仅核对阻塞Java入口、Android运行时、来源lease owner、取消和清理终态、旧单线程措辞与验收差异；同岗非作者design-critic对初版及普通Java线程增补分别只读定点审查，两次均为阻断0／重要0。用户此轮对同步公开接口、内部可使用普通或虚拟线程、无轮询的直接裁定是约束来源；设计审查不代表生产代码符合新约束或适用门通过。

### K3-R：Java 对象结果收敛与去除运行时摘要（2026-11-20 用户批准；运行时批已验收）

**现状、目标与边界。** 旧 K3b 把来源内容摘要、各类生成 ID、全局内核身份、双份 report/expectation 和 verifier 串成公共证据图。真实 `prepareBtf` 会为报告额外读取完整 source、Image 与 BTF 范围；A301SO boot 三个哈希范围合计约 100.8 MB。用户已裁定：caller 自行保证各来源属于同一 Linux 内核，库对跨来源同一性不校验、不告警；库每次阻塞处理一个 provider，caller 决定何时调用无状态 `merge`；公开输入输出只用 Java 对象，无 CLI、会话、轮询或库内持久化。K3-R 移除运行时所有内容摘要和公开生成 ID，保留解析格式、字节边界、预算、请求类型和资源终态的必要验证。K3 原解析增量仍暂停，本批先收敛合同，真实 K3 实现另按批准和门推进。

**唯一需要的键。** `FactRequirement.key` 是 caller 自选的1–128 UTF-8字节well-formed Unicode字符串，例如 `task_struct.cred`，用于从 `report.facts().get(key)` 取值，也供 `CheckedExpression.Reference(key)` 指向另一事实；同一 request 中按Java String exact相等判唯一，区分大小写，不做Unicode normalization或locale fold；0/1/128/129字节与unpaired surrogate均在验收中定点覆盖。它不标识来源、产物或一次运行，不哈希。删除公开 `RequestSetId`、`FactId`、`ProviderId`、`ObservationId`、`EvidenceId`、`ArtifactId`、`RecipeId`、`SourceId`、`IdentityClaimId`、`ArchitectureId`、`ComponentId` 及 `Sha256`；`ProviderKind`、`SourceOrigin`、检测出的格式枚举和 typed reason 保留语义。来源按单次 provider 输入顺序保留，caller 如需文件名／路径／自己的持久化主键，自行在自己的记录中保存，不送库做身份验证。库不为同一来源的跨调用关系建键。

**公开方法和 Java 对象形状。** `KernelSymbolExtractor` 保持三个阻塞方法：`prepareBtf(ArtifactInput, SourceOrigin, BtfTarget) -> BtfPreparationOutcome`、`extract(ProviderKind, ExtractionRequestSet, ExtractionInput) -> ProviderOutcome`、`merge(ExtractionRequestSet, List<ProviderEvidence>) -> ExtractionOutcome`。`ExtractionRequestSet` 只含有序 `List<FactRequirement>`，不再有 request ID／descriptor revision；`FactRequirement` 把 `FactId` 换成 `String key`，保留 value type、required、probe objects、constraints、verification policy。`ArtifactInput` 的可读／不可用两种形态保留，但删除 `SourceId` 和仅为 identity 使用的 source-kind ID；来源类型由调用入口的 `SourceOrigin` 与实际格式识别给出。`BtfPreparation` 仍是只读、自包含的 Java 对象，内部持有已准备的 BTF 表，公开 state、目标、长度和必要的转换步骤，不暴露租约／handle／内容摘要；caller 直接把它交给 `ExtractionInput.BtfTables`。

43499 owner 的单字段调用示意（`bootSource` 是 caller 自己的 `ArtifactSource`）：

```java
FactRequirement cred = new FactRequirement(
    "task_struct.cred", new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true,
    List.of(new ProbeSpec.BtfMemberOffset("task_struct", List.of("cred"))),
    List.of(), new VerificationPolicy.RequireIndependentFamilies(1));
ExtractionRequestSet request = new ExtractionRequestSet(List.of(cred));
ArtifactInput boot = new ArtifactInput.Provided(bootSource, true);
BtfPreparationOutcome preparation = extractor.prepareBtf(boot, SourceOrigin.OFFLINE, BtfTarget.AARCH64_LE);
if (!(preparation instanceof BtfPreparationOutcome.Completed prepared)) return;
ExtractionInput input = new ExtractionInput.BtfTables(List.of(prepared.preparation()));
ProviderOutcome provider = extractor.extract(ProviderKind.BTF, request, input);
if (!(provider instanceof ProviderOutcome.Completed completed)) return;
ExtractionOutcome merged = extractor.merge(request, List.of(completed.evidence()));
if (!(merged instanceof ExtractionOutcome.Completed done)) return;
KernelExtractionReport report = done.report();
FactResult result = report.facts().get("task_struct.cred");
if (result.resolution() instanceof FactResolution.Value value && value.policySatisfied()) {
    FactValue.OffsetValue offset = (FactValue.OffsetValue) value.value();
    // 43499 owner decides whether and how this offset enters its profile.
}
```

`ProviderOutcome.Completed` 携带库生成、不可变的 `ProviderEvidence` Java 对象。public `ProviderEvidence` 是只读 interface，engine 使用私有 final implementation；caller 无须看内部 ledger，在同一进程中把它交给 `merge`，也可读取 `kind`、终态和诊断。merge先检查对象是本库 engine implementation，再读取其冻结内容；caller 自行实现的 interface、不同classloader/版本的实现均typed拒绝。对象不持有lease、线程、native handle或全局会话；跨进程恢复中间 evidence 不是本次合同。最终 `KernelExtractionReport` 是可读取的不可变 Java 对象：`RequestSnapshot(requestSet, effectiveLimits)`、`ExtractorBuildIdentity`（coordinate/version/commit/tree state，无摘要）、`Map<String, FactResult> facts` 按 request 顺序迭代、`List<ProviderReport> providers` 按 caller 交给 merge 的顺序保留。`FactResult` 含 `FactResolution`：`Value(FactValue, VerificationLevel, boolean policySatisfied)`、`Missing`、`Conflict(List<FactValue>)`、`Invalid(List<StableCode>)`。`VerificationLevel` 的 `SINGLE_SOURCE/SAME_METHOD/CROSS_METHOD` 只说明已提交证据的关系，不声称来源同核；`policySatisfied`按该fact的`VerificationPolicy.minimum`及去重后的独立family/recipe数计算；`RequireIndependentFamilies(1)`允许单BTF值返回`Value(..., SINGLE_SOURCE, true)`，但不替GhostLock决定业务充分性，GhostLock只有在其业务要求、value type和此布尔值均满足后才使用Value。每条 `ProviderReport` 至少包含 `kind`、`ProviderTerminalState`、typed reason/diagnostics 和 `sources`；`Completed` 的普通provider也可以有 `FAILED` 或 `NOT_APPLICABLE` 终态，这些状态与 `COMPLETED` 在最终report中可区分。同一kind提交多次仍有多条ProviderReport，不折叠。每条ProviderReport内按该次调用的输入顺序嵌套 `SourceReport`，每项含 origin、检测格式、state、声明长度、按顺序的 `ConversionStep` 和该来源的 `ProviderObservation`；requested observation直接带fact key、对应`ProbeSpec`、结果值／位置或原因，并可带有界的只读`List<SupportObservation>`；support只嵌probe/value/location/family及更早的support，不单独请求fact，也不携带生成ID。disasm的动态symbol anchor作为同一来源下candidate的support嵌入，不能给anchor自身算第二票。derived FactResult另提供从CheckedExpression.Reference提取的有序`List<String> dependencyKeys`；库在merge时检查这些key存在、无环、支持对象深度／数量受limits约束。未命中的来源仍在 `SourceReport` 中。report 不再重复列全局 artifact/environment/identity 图，转换链是来源内的普通步骤列表。最终 report 只承载轻量结构化结果，不持有 `BtfPreparation` 的索引／原始镜像 bytes／lease。

`ExtractionOutcome.Completed` 只返回 report；删除重复的公开 `ReportExpectation` 和 `ReportVerifier`。库在返回 Completed 前根据所提交 provider evidence 计算并核对事实结果；caller 如把 report 转成自己的格式并落盘，真实性、格式版本和读取后的使用判据由 caller 负责。report 无内容摘要、签名或库内序列化。`ExtractorBuildIdentity` 缩为 Maven coordinate／version／source commit/tree state，删除 manifest 摘要；component build identity 不再作为 caller 必须理解的报告字段。当前未发布的 revision-2 构造不提供兼容承诺；Maven 坐标和 groupId 不变。

```mermaid
sequenceDiagram
  participant C as Caller
  participant L as Library
  C->>L: prepareBtf(boot source object)
  L-->>C: self-contained BtfPreparation
  C->>L: extract(BTF, request, BtfTables)
  L-->>C: ProviderEvidence Java object
  C->>L: extract(SYMBOL, request, symbol source object)
  L-->>C: ProviderEvidence Java object
  C->>L: merge(request, chosen evidence objects)
  L-->>C: report.facts by caller key + nested provider/source details
```

**合并和失败。** `merge` 验证 request 的完整结构、evidence 来自兼容的库版本、所有提交evidence的effective limits structural exact一致（不同则入口typed拒绝）、provider／probe 结果的类型与按此唯一limits合计的预算；同一 `ProviderKind` 的多次调用结果可以一并提交，顺序由 caller 给定。它不比较或去重不同来源，也不验证来源状态／内容在不同 provider 下相等；同一个evidence被提交两次会保留两次。同一`ProviderKind`不会新增independent family票；同一method内只有结构不同且依赖独立的`ProbeSpec`才可新增recipe票；重复的`ProbeSpec`结构定义或相同直接依赖链都不新增recipe票。任一candidate的值类型／约束／依赖无效时该fact为`Invalid`，优先于其它有效candidate的`Value`或`Conflict`，无效票不被静默丢弃；Miss/Unavailable/Failed观测本身不等于无效candidate。全部candidate有效时，异值形成`Conflict`，同值按实际方法和probe关系计算verification level；缺失、损坏、不适用、超限、取消和 cleanup 仍保留 typed 终态。单次调用的 `ProviderOutcome.Completed` 只意味着本 provider 结束且资源已清理；顶层 Rejected／Failed／Cancelled 不带部分 evidence。merge 结果只依赖 caller 提交的有序列表，不承诺换序后的 report 对象相等；内部线程完成顺序不得改变一次调用的结果。

**范围和验收。** 第一批仅改 `:api` 的 request/input/outcome/report/evidence/source/probe/转换对象与 `:engine` 对应 resolver、provider materializer、reconciler、validator/bridge；Android facade 只同步方法签名，Java/Android 隔离消费者和 README 同步。移除完整来源、Image、BTF、build manifest、生成 ID 和 derived recipe 的运行时摘要计算；测试侧可以独立对真实镜像求 SHA 记录输入证据，不能写入库 report。验收从 GhostLock 43499 的 `task_struct.cred` BTF member offset 与 `init_task` symbol address 两个事实出发：直接通过 caller fact key 取结果，查看同值／异值／缺失，查看 provider 内各来源状态；engine-private synthetic provider fixture验证异值必为`Conflict`、重复提交同一method/probe不增加独立票，不能把合成结果称为公开跨provider路径已通过。另覆盖两个外观相同来源均保留、输入顺序、当前已实现的A301SO boot四字段、无BTF／坏BTF、EMPTY/0、恶意边界、预算、预中断／取消／close failure、公开API Java编译与Android facade调用，以及动态anchor support和derived dependencyKeys。真实跨provider同fact冲突须待K5等出现同类型兼容provider后验证；三条disasm独立recipe仍留K5，当前均记`NOT_RUN`。K4的Symbol地址与BTF偏移属于不同值类型，K4只能先验证跨provider报告合并而不能关闭该同fact冲突项。当前代码中的raw BTF分支与多BTF列表须随API重构做回归；若仍有未完成的K3b能力，保留对应NOT_RUN并留在K3b后继门，不以本次合同批的合成结果宣称raw/live/mixed来源已经验收。旧 §14 的 ID／SHA／identity／expectation/verifier 验收由本段取代，实施前同步直接验收表；不把旧 PASS 记作本合同 PASS。

**K3-R 设计审查。** 作者按真实43499调用、API/owner/失败与取消、Maven身份和本批验收作定点自检，直接修订本节。非作者 design-critic 对事实键／策略、来源和依赖展示、provider终态、计票、合成fixture与真实门边界逐项只读定点复审；现行设计差异阻断0／重要0，可进入对应用户批准gate。此结论不表示生产代码、A301SO重新对拍、raw/mixed BTF、Maven发布、GhostLock接入或设备验证通过。

**运行时批实施证据。** 用户在现行对象设计及复审阻断0后回复“批准”。`:api`、`:engine`、`:android` 已收敛到阻塞 `prepareBtf/extract/merge`、caller事实键、嵌套来源报告和无公开生成ID／内容摘要／report verifier；BTF查询仍只读取已准备表，merge保留caller提交顺序且不判断跨来源同核。合并时核对私有evidence实现、request／producer／limits、来源／观测／候选及嵌套support预算；超限typed拒绝，值类型／约束／依赖坏票仍为`Invalid`。调用者持有已完成的Java对象并自行决定存储和使用。Android文档产物改由JDK Javadoc生成，以避开当前Android Gradle插件Dokka读取sealed Java class的`PermittedSubclasses requires ASM9`错误，Maven javadoc JAR仍正常生成。旧模块`build/`内的同名冲突副本通过对应模块Gradle clean清理，未改动来源文件。

JDK 21.0.11 下 `./gradlew verifyK2Contract --no-build-cache` 与 `./gradlew verifyIsolatedConsumers --no-build-cache` 均exit 0；API 13项、engine 24项、隔离Android样例1项，合计38项，失败／错误／跳过均0。Java样例从空缓存解析staging坐标并编译，Android样例从空缓存解析staging坐标并实际调用三个facade入口；`verifyApiJdeps`仍只见`java.base`。engine测试中的真实A301SO boot v4经新公开`prepareBtf→extract(BTF)→merge`路径核对task_struct大小4608、mm偏移1312、rt_mutex_waiter大小88、pi_tree_entry偏移24；测试侧独立记录输入SHA-256=`5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`，report无该摘要。合成raw BTF、多来源、坏BTF、预算、取消及close失败回归通过。真实跨provider同fact冲突、三条disasm recipe、独立/live/mixed BTF完整K3b来源验收、Maven Central发布、GhostLock消费及设备行为仍为`NOT_RUN`；不沿用旧K3b或撤回前K3-R验收。

**独立发布清理批实施证据。** 运行时合同适用门通过后，已删除项目自写的`GenerateRepositoryChecksumsTask`、其`.sha256/.sha512`复核和`build-identity.json`中重复的dependency-lock digest；未新增`publication-set.json`／payload摘要清单。Gradle 9的Maven publisher仍自动为标准payload与metadata产生`.md5/.sha1/.sha256/.sha512`，这些文件属于publisher输出，不由本库自写任务二次哈希；staging中校验文件的二次校验副本为0。`VerifyPublicationMetadataTask`只核对必需payload、POM/依赖图、build identity、publisher的`.md5/.sha1`存在以及无二次校验副本，不重新计算内容摘要。Gradle Wrapper的`distributionSha256Sum`继续校验下载的构建工具；这些值均不进入Java report。

JDK 21.0.11下普通snapshot `./gradlew verifyPublicationMetadata --no-build-cache` exit 0；本地 `KSE_SIGNING_USE_GPG=true ./gradlew -PVERSION_NAME=0.1.0-three-modules-rehearsal -PsigningRehearsal=true verifyPublicationMetadata verifyIsolatedConsumers --no-build-cache` exit 0，15/15个PGP签名均由固定fingerprint `C69DF4389839222BDC89891D2431E67A03D11018` 验证；隔离Java编译、隔离Android实际facade调用与JUnit均通过。该签名演练只写本地staging，不构成Maven Central上传或release。工程守则§7及Central checksum/signature边界继续有效。

### K3b-G：CDA GREENFIELD，从调用者能力重新推导公共架构（已实施并通过本批适用门）

**裁定与基线。** 用户2026-11-21明确要求不使用CDA EVOLUTION来修补现有API；本批按GREENFIELD从caller能力和约束推导目标，再用K3-R代码核对可行性与迁移成本。撤回K3b-S四入口加旧`BtfPreparation/ProviderEvidence`的待批准设计及其审查结论，不能以该结论进入实施。已确认的用户约束仍有效：Java object输入输出、无CLI和库内落盘、公开方法阻塞且无轮询、每次提取一个provider、caller决定线程/多次调用/同核归属与何时合并、库不作来源身份检查或多余摘要、容器到BTF的转换由caller显式调用、每类来源使用单独公开输入类型或方法。（USER-STATED）

**能力与责任。** GhostLock 43499需要的不只是BTF成员偏移：符号地址、内核代码分析和物理加载/基址事实也各有原始来源；每次单provider结果应可直接查看，第二份报告到手后才需要合并。旧Rust入口证明boot/raw Image、kallsyms、xbl_config、UEFI和可选iomem是不同材料，OTA/payload先由caller选择分区；真实A301SO boot与GKI raw BTF已通过现行解析器对拍。（VERIFIED）同一boot/Image/ELF可服务多个provider，来源种类、实际字节格式和取证方法是三个独立维度。（DERIVED）GhostLock生产consumer与K4/物理布局provider的确切Java调用尚未实现，接口细节留给各自批次定型。（UNKNOWN）

**完整来源图（2026-11-21用户纠正）。** 下表按原始输入分类，不按扩展名`.img`或provider命名分类。同一行可产生多种材料；库返回的`SourceKind`表示caller选择的来源方法，`DetectedFormat`表示读到的格式，二者都不认证来源是否属于同一内核。表中的“后续”是架构接缝，不表示相应Java方法或解析器已经实现。

| 原始来源类别 | 可交给库的材料或事实 | 对应provider与阶段 |
|---|---|---|
| 普通裸`.BTF`、`/sys/kernel/btf/vmlinux`快照 | 原始BTF表；两种来源分别声明，字节格式同为raw BTF | BTF；K3b-G的`btfFromRaw`／`btfFromSysfsVmlinux` |
| Android `boot.img` | kernel payload中的BTF、embedded kallsyms、可反汇编的ARM64代码；旧版boot头还可能声明`kernel_addr` | BTF K3b-G；Symbol K4；Code K5；旧boot头物理字段待PhysicalLayout批 |
| 裸ARM64 `Image`、受支持的压缩内核 | BTF、embedded kallsyms、ARM64代码 | BTF K3b-G现仅raw Image；压缩格式后续；Symbol K4；Code K5 |
| ELF `vmlinux` | `.BTF`；若实际存在且需求确认，`.symtab`和`.text`可分别供符号与代码分析 | `.BTF` K3b-E；其它ELF节在K4/K5按样本和caller需求定型，不因文件名自动声称支持 |
| `System.map`、显式kallsyms文本、`/proc/kallsyms`快照 | 符号表；proc地址须保留runtime坐标，全零地址按redacted处理 | Symbol K4；三种来源分别声明，不能把文本外观相同当成来源相同 |
| Android `vendor_boot` | 头部`kernel_addr`可给`kernel_phys_load`候选；不单独证明`kernel_phys_offset` | PhysicalLayout后续专门批；不是BTF来源 |
| `xbl_config`、UEFI内存表、`/proc/iomem`快照 | FDT／内存布局／RAM和Kernel code范围等物理地址线索；iomem推导加载地址可能还需显式符号anchor | PhysicalLayout后续专门批；每种来源单独声明，不隐式读取宿主`/proc` |
| caller显式给出的物理地址值（旧Rust `--phys`） | 仅作为`kernel_phys_load`的caller声明值，不自动推出`kernel_phys_offset` | 若纳入库报告，PhysicalLayout批使用独立类型化Java输入；库没有CLI参数入口 |
| OTA ZIP、`payload.bin`、下载URL | 传输/分区容器，先选出`boot`、`vendor_boot`、`xbl_config`、`uefi`等真实分区 | GhostLock负责获取、解包、选分区，再按上面的来源入口调用库；库不提供OTA/URL入口 |

`init_boot`等尚未确认承载本库所需事实的镜像，不因`.img`后缀自动进入BTF、Symbol或PhysicalLayout；若将来有确切事实和输入样本，再增加独立来源方法。`kernel_phys_load`与`kernel_phys_offset`是不同事实；仅有vendor_boot头字段不能填后者。release/banner/build-id这类元数据只有被caller声明为所需fact时才设计对应provider，不建“杂项”桶。

| Owner | 拥有的工作与数据 | 返回或交给下一层 |
|---|---|---|
| caller | 路径/PFD/下载、OTA分区、来源是否同核、线程与业务必需性 | 可重复读取的`ArtifactSource`、事实请求；自行保存结果与profile |
| 来源转换 | 选定来源的容器识别、受限切片/解压、来源状态 | 无lease的不可变`BtfMaterial`等provider材料 |
| 单provider提取 | 各provider实现共同`extract(request, typedInput)`接口；一调用只运行这个provider | 可直接使用的不可变`KernelExtractionReport` |
| 无状态合并 | 按caller提交次序汇集报告并重算请求事实 | 同型`KernelExtractionReport`；不判断同核 |

这张owner表描述BTF的必要转换路径；它不强迫每种来源先构造一层公共material。Symbol/Code/PhysicalLayout使用同一个provider接口，但各自定义明确的Java输入类型；来源变体决定本次provider内部的读取路径。只有容器解包或跨provider复用有真实需要时，才增加对应的不可变材料转换。示意调用是`symbolProvider.extract(request, new SymbolInput.ProcKallsyms(snapshotSource))`；PhysicalLayout的输入类型和失败矩阵留其专门批定型。Code或iomem推导如需要符号anchor，由caller显式传入前一次结果中的类型化值，库不隐式运行Symbol provider。同一个boot/Image可被caller交给不同provider；每次调用独立开闭lease，库不维护跨调用会话或缓存。

**K3b-G当前调用图。** 实线是本批实际BTF路径；K4/K5/K5-P的来源与provider见上表，尚未落地。

```mermaid
sequenceDiagram
  participant C as Java caller
  participant X as Source-specific BTF converter
  participant B as BTF provider
  participant M as Stateless report merger
  C->>X: btfFromAndroidBoot(source, target)
  X->>X: Open, inspect, copy BTF, close lease
  X-->>C: BtfConversionOutcome(BtfMaterial)
  C->>B: extractBtf(request, materials)
  B-->>C: ExtractionOutcome(report with facts)
  opt Caller has another completed report
    C->>M: merge(request, reports)
    M-->>C: ExtractionOutcome(recalculated facts)
  end
```

**本批最小Java入口。** K3b-G先落地BTF这一条纵切片，选来源专用方法直接接收`ArtifactSource`和`BtfTarget`，不要求caller再套`ArtifactInput.Provided/Unavailable`、填写来源枚举或准备会话。四个阻塞方法返回`BtfConversionOutcome`；K3b-E在ELF解析就绪时增加`btfFromVmlinux`。`extractBtf(ExtractionRequestSet, List<BtfMaterial>)`只解析/查询已转换的BTF表，返回`ExtractionOutcome`，其中`Completed`直接携带完整`KernelExtractionReport`。`merge(ExtractionRequestSet, List<KernelExtractionReport>)`同样返回`ExtractionOutcome`；单provider报告不需要经过merge才能读取`facts()`。K4的Symbol、K5的Code和专门的PhysicalLayout在后续批次实现共同provider接口，并以各自输入类型明确来源，按真实样本冻结精确签名；`SourceKind`随这些批次增补，不用BTF的四种来源值代表所有信息来源。

**公共签名草案（Java 17）。**

```java
interface KernelSymbolExtractor {
    BtfConversionOutcome btfFromRaw(ArtifactSource source, BtfTarget target);
    BtfConversionOutcome btfFromSysfsVmlinux(ArtifactSource source, BtfTarget target);
    BtfConversionOutcome btfFromAndroidBoot(ArtifactSource source, BtfTarget target);
    BtfConversionOutcome btfFromArm64Image(ArtifactSource source, BtfTarget target);
    ExtractionOutcome extractBtf(ExtractionRequestSet request, List<BtfMaterial> materials);
    ExtractionOutcome merge(ExtractionRequestSet request, List<KernelExtractionReport> reports);
}
```

K3b-E才增加`btfFromVmlinux(ArtifactSource, BtfTarget)`；未来Symbol/物理布局入口由各自批次定义。`ArtifactSource`继续只提供本次调用的有界随机读取lease，方法不接收文件名或Android类型。

| 来源方法 | 结果`SourceKind` | 成功时的`DetectedFormat` |
|---|---|---|
| `btfFromRaw` | `RAW_BTF` | `RAW_BTF` |
| `btfFromSysfsVmlinux` | `SYSFS_BTF_VMLINUX` | `RAW_BTF` |
| `btfFromAndroidBoot` | `ANDROID_BOOT` | `ANDROID_BOOT` |
| `btfFromArm64Image` | `ARM64_IMAGE` | `ARM64_IMAGE` |
| 后继`btfFromVmlinux` | `ELF_VMLINUX` | `ELF` |

K3b-G的`BtfMaterial.state`与BTF`SourceReport.state`共用`SourceState`：`READY/BTF_ABSENT/FORMAT_UNSUPPORTED/SOURCE_CORRUPT/BTF_CORRUPT/BTF_AMBIGUOUS/TARGET_MISMATCH/EMPTY/READ_FAILED/LIMIT_EXCEEDED`；reasonCode解释具体失败。`SourceKind`区分原始来源类别，`SourceState`描述该provider处理这份来源的结果，不能以BTF状态值当成来源种类。`BTF_AMBIGUOUS`表示同一来源中有多个不能唯一选择的BTF表，`TARGET_MISMATCH`表示已识别的字节序与caller声明的`BtfTarget`矛盾，二者都没有可用`BtfData`。`SourceReport`只报告实际提交给该provider的材料；K4/K5/K5-P按各自provider增加必要状态值并限定其适用集合，不要求Symbol/PhysicalLayout复用`BTF_ABSENT`等BTF专用值。目标API移除旧`SourceOrigin/SourceCapabilityState/BtfPreparationState`三层并列状态；`CancellationReason`只保留caller interrupt，不保留`OPERATION_DEADLINE`。`extractBtf`对空材料列表或没有BTF probe的request作typed拒绝；`merge`对空报告列表作typed拒绝。


**Java对象合同。** `BtfMaterial`是普通可公开构造的不可变Java值：library返回的`sourceKind`由所选方法确定，`detectedFormat`由字节确定，另有`BtfTarget/state/reasonCode/sourceByteCount/conversionSteps`及仅`READY`时存在的`BtfData`；caller重建时可声明这些元数据，库不认证其真实来源。`sourceByteCount`表示成功取得lease时该lease声明的总长度；`openRead()`失败而未取得长度时为null，读中失败仍保留已知总长度，EMPTY为0。`conversionSteps`只列已完成的步骤。公共构造验证READY恰有BtfData、非READY没有BtfData、大小与步骤有界。`BtfData`是`final` Java值，`copyOf(ByteBuffer)`在检查大小后复制输入窗口到自有存储，`size()`给字节数，`asReadOnlyBuffer()`每次返回独立位置的只读view，不暴露可写数组；构造期间caller须保持输入窗口稳定。调用返回后材料不依赖source lease、解析器索引、线程、deadline、producer或limits。转换校验容器边界和BTF header，`extractBtf`在本次阻塞调用中解析完整BTF记录并按请求查询；若记录损坏，最终`SourceReport`可将该材料的READY细化为`BTF_CORRUPT`，不产candidate。`BtfConversionOutcome.Completed`既可携带READY，也可携带各类非READY材料；caller可选择把非READY材料交给`extractBtf`纳入来源报告，或不纳入。参数无效为typed`Rejected`，中断为`Cancelled`，资源关闭失败为`Failed(CLEANUP)`，后三种不返回部分材料。没有来源时caller不调用转换；是否缺少必需材料由caller判定，不要求向库提交`Unavailable`占位。

**转换失败映射与字节上限。** `BtfData`长度接受`1..134_217_728`字节（128 MiB，沿用当前engine的BTF字符串预算量级）；`copyOf`对null、0或MAX+1在分配副本前抛`ModelConstructionException(NULL_FIELD/INVALID_VALUE)`，MAX以内才复制，1字节对象可构造但`extractBtf`会将其判为坏BTF。转换同时沿用当前单来源最大`536_870_912`字节；lease声明长度超过它在读取前返回`Completed(LIMIT_EXCEEDED)`，输出BTF范围超过128 MiB在复制前返回同状态。两项上限作为当前库版本的内部安全参数，不给caller公开配置；用A301SO/GKI样本核对可用性与峰值内存，不承诺这些上限适合任意内核。`BtfData`是BTF材料字节，不是caller持久化格式。

| 来源转换阶段 | 返回与字段规则 |
|---|---|
| 参数null或不合法的Java对象 | `Rejected(REQUEST_VALIDATION)`；不调用`openRead()` |
| 进入前或操作中发现caller线程中断，包括IOException同时保留interrupt flag | 清理后`Cancelled(CALLER_REQUEST)`；不交付部分material，返回时保留中断标志；cleanup失败优先`Failed(CLEANUP)` |
| `openRead()`抛IOException，且无中断 | 清理后`Completed(READ_FAILED)`；`sourceByteCount=null`、`DetectedFormat.UNKNOWN`、步骤空、无BtfData |
| `openRead()`或`size()`违反Java source合同抛非IOException异常、返回null lease或负长度 | 清理后`Failed(COORDINATION, input.source_contract)`；不交付material；Java虚拟机致命错误不伪装为typed结果 |
| `size()==0`，或声明长度超单来源上限 | 分别`Completed(EMPTY)`且byteCount=0、`Completed(LIMIT_EXCEEDED)`且byteCount为声明长度；格式UNKNOWN、步骤空、无BtfData，不读内容 |
| `readFully()`抛IOException，且无中断 | 清理后`Completed(READ_FAILED)`；保留已知声明长度、已完整识别的格式和已完成步骤；未完成的格式签名仍为UNKNOWN，不交付BtfData |
| `readFully()`返回null/错误长度，或其它caller source合同违反 | 清理后`Failed(COORDINATION, input.source_contract)`；不交付material |
| 格式完整识别后无BTF、不支持、容器或BTF损坏、多表歧义、target不符、BTF范围超限 | `Completed`并分别给对应`SourceState`；`sourceByteCount`为声明长度、格式为已识别格式、步骤仅含已完成项、无BtfData；尚未完整识别任何格式则UNKNOWN |
| READY | 完整读取并校验容器边界/BTF header，byteCount为声明长度、格式为已识别格式、步骤完整、BtfData长度在1..MAX |
| 任何已打开lease的`close()`失败 | `Failed(CLEANUP)`优先于原状态/取消；不交付material |

`DetectedFormat`只有在完整读取相应格式签名后才从UNKNOWN变为该格式；Android boot版本不支持仍可识别为`ANDROID_BOOT`，raw/sysfs BTF认出magic后即为`RAW_BTF`。步骤列表只保存已完整执行的切片/解压步骤；不为部分步骤编造终点。所有`Completed`材料都保留由调用方法确定的`SourceKind`和caller给出的`BtfTarget`，即使格式UNKNOWN或读取失败。公开`BtfMaterial`构造可保存caller重建的数据，但在`extractBtf`入口须重新检查状态、BtfData大小与对象边界；不把它当engine私有许可令牌。

`KernelExtractionReport`直接保留`ExtractionRequestSet`、caller事实键到`FactResult`的有序映射、生成本报告的`ExtractorBuildIdentity`及按调用顺序的`ProviderReport`；不再重复公开`RequestSnapshot/ExtractionLimits`。每个`ProviderReport`另保留产生该provider观测的`ExtractorBuildIdentity`，使合并后的不同版本来源仍可逐项查看；版本字符串不是内容摘要。来源报告保留`SourceKind/DetectedFormat/state/sourceByteCount/reasonCode/conversionSteps/observations`；若READY材料在提取阶段才确认为坏表，报告state改为BTF_CORRUPT并记录该原因，材料对象本身不变。这些报告类保留可公开构造的不可变Java对象，防御性复制列表和map；caller重建时可填写声明信息，但库不把它当成原始来源认证。BTF provider内部仍只产观测，由共享reconciler把单provider观测变成完整report，按现有Value/Missing/Conflict/Invalid与验证策略给事实终态。`merge`接受公开、不可变的Java报告，包括caller按自有格式重建的有效对象；不要求engine私有`ProviderEvidence` token。它从内嵌观测重算事实，不信任输入报告已有的`facts()`；校验请求、每个provider/source对请求probe的完整覆盖、值类型、对象边界与本次内部资源限额，不比较来源、来源顺序对应关系、producer是否相同、同核身份或内容哈希。重复提交保留来源条目，但同一方法/探针不凭重复提交增加独立验证票。合并报告外层producer表示当前merge实现版本，caller按自身消费政策检查所有内层provider版本；没有报告摘要。

**观测覆盖与终态。** 每个提交给`extractBtf`的材料成为一个`SourceReport`，对request内每个BTF probe至少给出一个`Candidate/Miss/Unavailable/Failed`观测；多值可有多个Candidate，但不能以空观测掩盖请求。`BTF_ABSENT/FORMAT_UNSUPPORTED/EMPTY/READ_FAILED/SOURCE_CORRUPT`材料不产candidate；若没有READY且没有下述硬失败，provider为`NOT_APPLICABLE`，事实为Missing。任何材料的`BTF_CORRUPT/BTF_AMBIGUOUS/TARGET_MISMATCH/LIMIT_EXCEEDED`，或READY材料在完整BTF解析时被确认为坏表，都会使该次BTF provider为`FAILED`且整次调用无candidate；问题来源的每个probe为Failed，其它来源的每个probe为Unavailable，保留各自来源状态。READY与普通非READY材料并列且无硬失败时，READY照常查询，非READY逐probe为Unavailable。单个probe查询失败也保留Failed观测并使provider为FAILED；本批不以它抹去其它probe已取得的candidate，事实规则按各观测重算。`merge`对公开报告按request和provider kind重算每个source的probe覆盖；缺失或多出不合请求的probe为typed Rejected，合法的多Candidate按既有冲突/无效规则处理。

**公开报告合并的事实边界。** K3b-G的`merge`按request重算BTF provider应覆盖的probe集合；当前尚未实现的Symbol/Disassembly provider报告在K4/K5冻结其观测规则前typed拒绝，后继才可跨方法合并。BTF报告至少一个provider、每个provider至少一个source；每个source/probe恰属于一个终态族：一个或多个Candidate，或恰一个Miss、Unavailable、Failed，不能把Candidate与其它状态混放，也不能重复Miss/Unavailable/Failed。普通非READY source的probe只能Unavailable，硬失败source的probe只能Failed；READY source的probe通常Candidate/Miss/Failed，只有另一source硬失败导致整次停止时才能Unavailable。任一硬失败source出现时，本provider所有source都不能含Candidate，且其terminal必须为FAILED；无硬失败时，有Failed观测则terminal=FAILED，无Failed且无READY则terminal=NOT_APPLICABLE，否则terminal=COMPLETED。`merge`从这些source和observations复核terminal，拒绝状态/观测/terminal自相矛盾的公开报告；值类型、约束或依赖无效的Candidate按现行事实规则形成`FactResult.Invalid`，不通过删除坏Candidate伪造Value。`SourceKind`和`DetectedFormat`仅保留caller提交的声明与检测元数据，不在merge里校验两者配对、同核归属、producer相等或原始字节真实性。

**调用者看到的路径。** GhostLock拿到boot字节源，调用`btfFromAndroidBoot(source, target)`，再把得到的`BtfMaterial`交给`extractBtf(request, List.of(material))`；该次返回的report已可用`facts().get("task_struct.cred")`取值，也能查看来源状态。若另有Symbol报告，caller再调用`merge(request, List.of(btfReport, symbolReport))`。BTF转换只处理该来源路径，`extractBtf`不再拆boot；不同来源可在同一次BTF调用的有序列表中并列。`/sys/kernel/btf/vmlinux`和普通裸BTF都检测为`RAW_BTF`，但由各自方法导出不同`SourceKind`；字节本身不能证明sysfs出身，caller对语义来源负责。

**边界、失败与安全。** 来源转换在已实现的Android boot/Image路径内识别容器；将来有真实压缩样本时，可在相同来源方法内按header增加有界解压分支，K3b-G不宣称gzip/LZ4已支持。已知GhostLock输入无需单独公共`analyze`预检和二次打开。错路格式给`FORMAT_UNSUPPORTED`，可信损坏给对应`CORRUPT`，不偷偷走别的公开路由。每次转换至多打开一个lease并在返回前关闭；BTF材料只持有受限字节副本，提取与合并不重新打开来源。移除公开`ExtractionLimits`的25字段配置、operation deadline及其内部定时线程；库版本内置受限解析预算并把MAX/MAX+1作为行为门，当前真实样本必须在预算内。caller负责超时和调度；库在有界阶段响应线程中断，不能声称可抢占不响应中断的caller I/O。解析不可信字节仍检查长度、偏移、预算和类型；不记录路径/内容，不联网、不持久化、不缓存跨调用材料。公开report可由caller重建，因此它自身不证明原始字节真实性；GhostLock消费保存结果时须核对其自有格式和accepted job。一个来源损坏时不伪造candidate，当前fail-closed provider终态保留；caller可用其它材料再发起一次BTF调用。若真实来源超出现有预算，凭样本和峰值内存测量修订限额，不通过无界开关。

**方案比较。** 单个自动识别入口不能表达caller已知的语义来源；先`analyze`后转换增加重复读取和输入变化窗口；上一版专用方法仍沿用`ArtifactInput`可用性包装、engine token式`BtfPreparation/ProviderEvidence`以及“先merge才有facts”的调用负担。每类来源一个公开输入record也可满足分类，但本批四个来源方法无需额外构造层，失败结果与来源种类由方法自然对应。选择方法并非证明来源真实性；若真实来源种类增长使方法组难以阅读，可在下一次API版本基于调用证据换成专用输入类型。重复解析BTF字节与复制内存的成本需要A301SO/GKI实测（REQUIRES-MEASUREMENT），不得预建跨调用缓存或性能承诺。

**迁移与验收。** 首个正式Maven版本与GhostLock production consumer均未接入，故可在单独L级合同批替换未发布snapshot API，不建兼容层或迁移用户数据。`:api`改`KernelSymbolExtractor/KernelExtractionReport/ProviderReport/SourceReport/ExtractionOutcome/CancellationReason/FailureStage`，新增`BtfConversionOutcome/BtfMaterial/BtfData/SourceKind/SourceState`，保留`ArtifactSource/ByteChunk/BtfTarget/DetectedFormat/ArtifactConversionStep/ProviderKind/ProviderObservation`及现行类型化request/fact模型。精确删除旧公开类型`ArtifactInput/ExtractionInput/BtfPreparation/BtfPreparationOutcome/BtfPreparationState/ProviderEvidence/ProviderOutcome/ExtractionLimits/RequestSnapshot/SourceOrigin/SourceCapabilityState/UnavailableReason`；K3-R已删除的`ReportExpectation/ProviderExpectation/ReportVerifier/ReportVerificationResult/ReportVerificationIssue`也不得复活；`CancellationReason.OPERATION_DEADLINE`和`FailureStage.IDENTITY`从enum移除。`:engine`改bridge、lease owner、BTF转换/提取、reconciler和deadline实现，`:android`改facade，两种隔离consumer、README及直接验收表同步；仅按确切引用扩展范围。先完成本合同与现有raw/boot/Image BTF路径、单provider直接结果和无状态report merge，再由K3b-E单独接ELF，不混入K4或物理布局。黑盒检查Java API无公开异步/会话/旧泛化输入与限额配置、四来源分类及错路、raw/sysfs同格式不同来源、READY/非READY、恶意边界、预中断与close failure、lease一次开闭、单BTF报告直接取43499 fact、公开报告重建后合并、异值冲突、混合producer逐项保留与重复票；真实A301SO四字段和GKI raw BTF/DWARF值重跑，隔离Java编译及Android facade实际调用。单批适用门未过不得进入ELF；真实live节点仍`NOT_RUN`。用真实样本记录转换后BTF字节大小、峰值内存及转换/提取耗时；目标阈值须由GhostLock实际调用体验确定，当前不虚构。

**翻转条件与待定项。** 如GhostLock必须直接处理未知blob，才设计单次有界识别入口；如BTF复制/重复解析的实测成本不可接受，再比较租约无关的压缩存储或受限索引表示；K4符号与物理布局来源在其批次由真实caller定型。产物版本和输入指纹可写入外部测试证据，不进入Java结果。此设计需作者自检、非作者只读审查及用户明确批准后才可修改生产API；旧K3b-S审查结论不外推。

**K3b-G设计审查沿革（2026-11-21）。** 作者沿真实43499调用、公开对象、source lease、失败、合并、版本和适用门完成BTF纵切片的定点自检；非作者同岗design-critic只读审查并定点复审，`MATERIAL-01/MERGE-02/SURFACE-03`按原条件关闭，当时阻断0／重要0／建议0。用户随后指出方案未回答BTF以外来源；本批补全原始来源到Symbol/Code/PhysicalLayout的图和后继接缝。同岗非作者对这项实质差异另做只读定点复审，核对GhostLock Rust实际输入、物理字段归属、每调用单provider、OTA caller边界和K3b-G/K4/K5/K5-P批次接缝，结论阻断0／重要0／建议0；修订后的设计可进入K3b-G用户批准gate。两轮审查均不证明生产代码、Gradle门、真实镜像复验、Maven发布、GhostLock接入或设备行为。

**K3b-G实施与验收（2026-11-21）。** 用户在看到BTF以外的完整来源分类后回复“继续吧”，据此只批准K3b-G合同批。`:api`现提供四个来源专用阻塞转换方法、无lease的公开`BtfMaterial/BtfData`、`extractBtf`直接返回带facts的report及公开report无状态`merge`；`:engine`按来源路径转换、在提取调用内解析BTF、按完整probe观测复算事实，移除deadline timer和公开limits；`:android` facade、README、Java与Android隔离consumer同步。12个旧公开类型及两个旧enum token已从API源码/JAR移除，未引入来源摘要、同核检查或CLI。K3b-G只实现BTF纵切片；Symbol、Code、PhysicalLayout、ELF容器仍各属后继批。

最终本地命令以`KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`和`KSE_TEST_ELF_VMLINUX=/Users/nickji/Downloads/gki-android15-6.6-2024-08-r7-vmlinux`为测试输入，执行`./gradlew :api:clean :engine:clean :android:clean verifyK2Contract verifyIsolatedConsumers --no-build-cache --console=plain -q`，exit 0。`:api:test` 14项、`:engine:test` 30项、隔离Android consumer `testDebugUnitTest` 1项，三者失败／错误／跳过均0；API `jdeps`仅`java.base`、no-CLI/source boundary、Android release/AndroidTest组装、本地staging POM/metadata与空缓存隔离Java/Android消费均通过。真实A301SO boot（测试侧SHA-256=`5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`）返回`task.size=4608/task.mm=1312/waiter.size=88/waiter.pi=24`，转换出的BTF为`5788519`字节、offset`36569676`；同一镜像BTF只读切片以raw方法再交给本库，混合材料同值。GKI `vmlinux`（测试侧SHA-256=`7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b`）仅由测试侧切出`5870685`字节`.BTF`作为raw来源，本库返回`task.size=4800/task.mm=1440/task.cred=2080`，与已有DWARF oracle一致；本库仍未解析ELF容器。

最终完整门中的一次真实样本测试JVM内测量：A301SO boot转换`97.1 ms`、BTF提取`75.0 ms`、raw切片转换`2.1 ms`；GKI raw切片转换`1.4 ms`、BTF提取`32.8 ms`。相应操作后按JVM各heap pool峰值求和得到约`130/219/254/231/323 MB`；它包含同一测试进程的已有分配，不能当作单次操作增量或生产内存阈值。此前两次Android构建门在dex阶段遇到`build/`内带数字后缀的重复生成class/JAR，定点查明是输出目录重复产物；移除那一个冲突class并清理三模块构建输出后，定点dex门与上述完整门通过。重复产物出现机制未证实，未归因于解析器。真实live sysfs BTF、Maven Central正式签名上传、GhostLock消费和设备运行仍`NOT_RUN`。

### K3b-E：ELF64 vmlinux 中的 `.BTF`（已实施并通过本批适用门）

**接续取证与边界。** K3-R已能显式准备raw BTF、Android boot v3/v4及raw ARM64 Image中的BTF；`extract(BTF)`只查询已准备表。2026-11-21对真实A301SO boot的现有测试增加只读切片来源：独立断言boot内BTF起点`36569676`、长度`5788519`，把该范围作为单独的`ArtifactSource`交给`prepareBtf`，得到`RAW_BTF/READY/零转换步骤`；同一次BTF provider调用按`ANDROID_BOOT, RAW_BTF`输入顺序保留两条来源，四个既有oracle值一致。`KSE_TEST_BOOT_IMAGE=... ./gradlew :engine:test --no-build-cache`在JDK21下exit 0，engine JUnit 24项，失败／错误／跳过0。这证明真实BTF字节的raw与混合格式路径，不证明另一份独立kernel文件或live设备来源。`GhostLock_6_6` AVD的`adb shell ls -l /sys/kernel/btf/vmlinux`返回`Permission denied`，`adb root`返回`adbd cannot run as root in production builds`；AVD已关闭，真实live BTF门仍为`NOT_RUN`，不把合成`LIVE_SNAPSHOT`测试冒充设备证据。

**真实ELF可行性取证（尚非库验收）。** 从[Android官方构建12345991](https://ci.android.com/builds/submitted/12345991/kernel_aarch64/latest/vmlinux)取得`kernel_aarch64`的`vmlinux`，对应[AOSP构建记录](https://android.googlesource.com/platform/system/bpf/+/432d1508089514ef47670cf5419e24a9c34b80a2)。输入大小`173513248` bytes，测试侧SHA-256=`7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b`；只读读取ELF header/section table得到ELF64 LE、`ET_DYN`、`EM_AARCH64=183`、57个section，`.BTF`为`SHT_PROGBITS/SHF_ALLOC`、offset`23548552`、size`5870685`，与BTF header声明的有效长度相同，另有独立`.BTF_ids`。文件大小低于当前engine私有限额`maxArtifactBytes=536870912`。样本保存在repository外，不进入源码或Maven产物；尚未通过本库`prepareBtf`，真实ELF解析门仍`NOT_RUN`。

**第二份真实raw BTF对拍。** 将上述GKI `vmlinux`的`.BTF`范围作为只读切片`ArtifactSource`输入现有`prepareBtf`，状态为`RAW_BTF/READY/零转换步骤`。独立`llvm-dwarfdump`从同一GKI的DWARF得到`task_struct`大小`0x12c0=4800`、`mm`偏移`0x5a0=1440`、`cred`偏移`0x820=2080`，均与本库BTF provider和merge返回值一致。`KSE_TEST_BOOT_IMAGE=... KSE_TEST_ELF_VMLINUX=... ./gradlew :engine:test --no-build-cache`在JDK21下exit 0，JUnit 25项、失败／错误／跳过0。这证明不同内核的真实raw BTF及三个字段对拍，不证明库已解析ELF容器或live设备节点。

**保留的格式取证。** 上述真实GKI ELF与独立raw `.BTF`对拍，以及Linux BTF、AAELF64和ELF gABI的格式依据，继续作为下方K3b-E设计的输入证据。旧`prepareBtfFromVmlinux`、`BtfPreparation`、`SourceOrigin`和deadline等接口/失败/逐文件范围属于撤回的旧候选，不授权生产实施。真实ELF经库解析、live节点、Maven发布及设备验证仍`NOT_RUN`。

**现行设计的基线、目标与边界。** K3b-G的四个来源方法及`extractBtf`已通过本地适用门；GKI样本的`.BTF`只有测试侧按固定offset切出后才通过库的raw入口，ELF容器仍未通过库。K3b-E只让caller提供的AArch64 ELF64 `vmlinux`经一次阻塞转换成为现有无lease `BtfMaterial`，然后照常调用`extractBtf`；不增加公开会话、自动探测入口、磁盘路径、文件输出、hash、同核核验、Symbol/Code provider、ELF其它section提取或压缩section解码。`/sys/kernel/btf/vmlinux`仍走独立的raw BTF方法，不因名称相同而改路。caller提供可重复读取的`ArtifactSource`并负责读取线程、来源归属及何时合并报告。此设计取代本节上一段旧候选的待定接受谓词；历史取证和K3b-G已验合同保留，仅影响K3b-E。（USER-STATED／VERIFIED／DERIVED）

**当时公共合同与实际调用（已由K4-T取代）。** 在`KernelSymbolExtractor`增加`BtfConversionOutcome btfFromVmlinux(ArtifactSource source, BtfTarget target)`；在`SourceKind`增加`ELF_VMLINUX`，`DetectedFormat`增加`ELF`，`ArtifactConversionOperation`增加`ELF_BTF_SECTION`。这些是本批当时新增的公开语义，不增公开输入对象或provider。GhostLock的43499 caller当时先调用`btfFromVmlinux(vmlinuxSource, AARCH64_LE)`；若为`Completed`且`material.state()==READY`，把`material`放入`extractBtf(request, List.of(material))`，直接从`Completed.report().facts()`取`task_struct`字段。现行调用为`AndroidBtfConversions.fromVmlinux`、`AndroidBtfProvider.extract`与`BtfReport`类型化getter；需要最终事实判定时由caller调用`AndroidKernelReports.merge`取得`MergedReport.fact(key)`。若转换结果非READY，caller根据其来源状态决定重试或改用另一来源；库不会自行运行其它provider。`BtfMaterial.sourceKind=ELF_VMLINUX`声明所选入口，`detectedFormat=ELF`表示识别到ELF magic；二者不证明文件名、路径或同核。

```mermaid
flowchart LR
  C[Java caller: vmlinux ArtifactSource] --> E[btfFromVmlinux: one source lease]
  E --> H[ELF64 header and bounded section names]
  H --> S[unique plain .BTF section]
  S --> B[existing BTF header validation and bounded copy]
  B --> M[owned BtfMaterial; lease closed]
  M --> P[caller invokes extractBtf]
  P --> R[当时的 KernelExtractionReport facts; K4-T 已取代]
```

**ELF64接受谓词与有界读取。** 只按文件头和section结构定位，不能按文件名或全文件扫描BTF magic猜测`.BTF`。先检查完整4字节ELF magic；识别后要求完整64字节ELF64 header、`EI_CLASS=ELFCLASS64`、`EI_DATA=LSB/MSB`、`EI_VERSION=e_version=1`、`e_ehsize=64`、`e_machine=EM_AARCH64(183)`、`e_type=ET_EXEC(2)`或`ET_DYN(3)`，两种endianness分别对应`BtfTarget.AARCH64_LE/BE`。有section table时要求`e_shentsize=64`，table范围完全在source内；支持gABI的`e_shnum=0`扩展计数（真实计数取section 0的`sh_size`）及`e_shstrndx=SHN_XINDEX`扩展索引（取section 0的`sh_link`），且均经过有界下标/乘加检查。`e_shoff=0,e_shnum=0`表示合法无section table，结果为`BTF_ABSENT`；有table但`e_shstrndx=SHN_UNDEF`的布局暂归`FORMAT_UNSUPPORTED`，无效的非零name-table索引则为`SOURCE_CORRUPT`。可用name table须为范围内的`SHT_STRTAB`；每个被读取的`sh_name`须指向该表内以NUL结尾的名字。按名称**精确**匹配一个`.BTF`，不把`.BTF.ext`、`.BTF_ids`或`.BTF.base`当成表。唯一`.BTF`须为`SHT_PROGBITS`，且无`SHF_COMPRESSED`；不要求`SHF_ALLOC`，不解析或修改其它flag。该section的`sh_offset/sh_size`范围完全在source内，大小不超过`BtfData.MAX_BYTES=134217728`，其BTF magic、header和声明的type/string跨度必须在section内且endianness与ELF及target一致。与现有raw路径一致，若section末尾有超出BTF声明跨度的填充，只复制经header核定的BTF跨度；转换步骤的`inputLength`仍记section原始长度。ELF解释依据为[ELF gABI header/扩展计数](https://gabi.xinuos.com/v42/elf/02-eheader.html)、[section和压缩flag](https://gabi.xinuos.com/v42/elf/03-sheader.html)、[Linux BTF `.BTF`与`.BTF_ids`定义](https://github.com/torvalds/linux/blob/master/Documentation/bpf/btf.rst)。

ELF header的AArch64 `e_flags`必须为0，非零作为不支持的AArch64变体。section 0须为gABI sentinel：`sh_name/sh_type/sh_flags/sh_addr/sh_offset/sh_addralign/sh_entsize=0`；`sh_size`仅在`e_shnum=0,e_shoff>0`时保存真实section数（须至少`SHN_LORESERVE`），否则为0；`sh_link`仅在`e_shstrndx=SHN_XINDEX`时保存真实name-table索引（须至少`SHN_LORESERVE`且小于section数），否则为0；`sh_info`仅在`e_phnum=PN_XNUM`时可存非零扩展program-header数，否则为0。无section table时须同时满足`e_shoff=0,e_shnum=0,e_shstrndx=SHN_UNDEF`；其余section 0或table/header组合不合法归`SOURCE_CORRUPT`。section-name `SHT_STRTAB`若有`SHF_COMPRESSED`则为`FORMAT_UNSUPPORTED`，本批不解压名字；非空表的首字节和末字节均须为NUL，每个被用到的`sh_name`须在表内找到NUL终止符；合法空STRTAB且所有`sh_name=0`归`BTF_ABSENT`，非零引用归`SOURCE_CORRUPT`。这些规则基于[AAELF64的`e_flags`](https://github.com/ARM-software/abi-aa/blob/main/aaelf64/aaelf64.rst)、[gABI section 0 sentinel](https://gabi.xinuos.com/v42/elf/03-sheader.html)和[gABI string table](https://gabi.xinuos.com/v42/elf/04-strtab.html)。

沿用本版本私有`maxArtifactBytes=536870912`与`maxTemporaryBytes=536870912`；K3b-E另给section header数上限`65536`、name table字节上限`1048576`，均只在engine内部，超限为`LIMIT_EXCEEDED`。通过`SourceReader`最多一次打开、分块读取header/table/name/BTF，单次`readFully`不超过`ByteChunk.MAX_BYTES`；不把173MB样本整体载入heap，不为校验身份读取全文件。`BtfData`仅持有已验证跨度的受限副本，`extractBtf`不重开源。`ArtifactConversionStep(ELF_BTF_SECTION, section file offset, section原始长度, RAW_BTF, 已复制的BTF字节数)`仅在复制及验证完成后追加。输入长度、offset、计数和乘加先检边界再分配或读取；不抛出未分类的数组/算术异常。

**失败、取消与兼容语义。** 下表的“状态”均为`BtfConversionOutcome.Completed(BtfMaterial)`；`sourceByteCount`在成功取得lease长度后为实际声明长度，`sourceKind`始终为`ELF_VMLINUX`。完整ELF magic一旦读到，即使随后section读取失败，`detectedFormat`仍为`ELF`；magic未读到或不匹配为`UNKNOWN`。非READY无`BtfData`，步骤只保留已完成转换（本路径最多一个）。

| 条件 | 终态／理由类别 |
|---|---|
| 非ELF错路、ELF32、其它machine/type/version、AArch64 `e_flags!=0`、非64字节section entry、有table但`e_shstrndx=SHN_UNDEF`或指定name section非`SHT_STRTAB`、name STRTAB有`SHF_COMPRESSED`、`.BTF`为非`SHT_PROGBITS`或有`SHF_COMPRESSED` | `FORMAT_UNSUPPORTED`；理由区分`input.format_unsupported`与`btf.section_unsupported` |
| ELF magic后header截断、无效section 0 sentinel或扩展编码、无表但header索引非零、无效section table/name索引、越界section/name引用、非空STRTAB首尾非NUL或引用未终止、`.BTF`文件范围越界 | `SOURCE_CORRUPT`，`input.elf_corrupt` |
| 合法但无section table、合法空section-name STRTAB，或name table中无精确`.BTF` | `BTF_ABSENT`，`btf.no_table` |
| 多个精确`.BTF` section | `BTF_AMBIGUOUS`，`btf.ambiguous` |
| 唯一`.BTF`为空、BTF magic/header或声明的type/string跨度损坏、BTF字节序与ELF不一致 | `BTF_CORRUPT`，`btf.malformed`或现行细分code；若header有效而type记录坏，转换仍为READY，由现行`extractBtf`给typed provider失败 |
| 合法ELF header的字节序与已选target不同 | `TARGET_MISMATCH`，`btf.target_mismatch`；通过此检查后BTF字节序与ELF不同只归`BTF_CORRUPT` |
| 来源、section、section数、name table或临时字节超内部上限 | `LIMIT_EXCEEDED`，相应`limit.exceeded`／`btf.limit_exceeded` |
| 零字节source、打开/读取IOException | 分别`EMPTY`、`READ_FAILED`；打开失败时byteCount为null，读取失败保留已知byteCount与已识别format |
| null参数、source合同违反、close失败、线程中断 | 分别outer`Rejected(REQUEST_VALIDATION)`、`Failed(COORDINATION)`、`Failed(CLEANUP)`、`Cancelled(CALLER_REQUEST)`；close失败覆盖先前普通结果，任何终态返回前关闭lease |

判定顺序为来源长度/ELF magic、ELF header能力与ELF↔target字节序、section table/name合法性、精确`.BTF`数量、section能力与限额、BTF header及BTF↔ELF字节序、拷贝。ELF与target不同先归`TARGET_MISMATCH`；该检查通过后若BTF与ELF不同，唯一结果为`BTF_CORRUPT`，不会再归`TARGET_MISMATCH`。同一输入有多个缺陷时按先检测的阶段报告，不对全部缺陷做昂贵的二次扫描。内存不足等JVM致命`Error`不伪装为typed格式失败。公开enum新增值对未发布的`0.1.0-SNAPSHOT`构成源码switch兼容注意项，在首个release说明中列出，不保留旧接口适配层。

**逐文件改动范围。** `:api`只改`KernelSymbolExtractor.java`及上述三个enum；`:engine`只改`EngineBridge.kt`、`ArtifactResolver.kt`，新增私有`input/ElfBtfLocator.kt`，复用现有`SourceReader`与BTF header检查逻辑；如实测需要将现有私有BTF header检查从`ArtifactResolver`移到一个私有文件，先在本计划定点补范围再改。`:android`只改`AndroidKernelSymbolExtractor.java`。同步改API surface/enum测试、engine ELF格式与真实GKI测试、隔离Java/Android consumer调用和`README.md`对应来源说明；受影响的直接测试fixture可定点调整。`extractBtf`、report/merge事实规则、其它provider、Gradle发布配置与Maven身份保持现状。

**验证矩阵与明确保留。** 黑盒通过公开`btfFromVmlinux→extractBtf`对拍真实GKI三个DWARF oracle值（4800/1440/2080），确认转换步骤offset`23548552`、section长度/输出`5870685`、`ELF_VMLINUX/ELF/READY`、单次开闭lease及report来源保留；同一`.BTF`走现有raw入口返回同值。合成最小ELF fixture覆盖LE/BE、`ET_EXEC/ET_DYN`、无表及无表时非法name索引、无`.BTF`、重复、`.BTF_ids`不误认、`.BTF`压缩/非`SHT_PROGBITS`、name section压缩/非`SHT_STRTAB`、非零AArch64 `e_flags`、section 0普通/扩展计数和索引的合法与非法编码、name STRTAB首尾NUL/空表/坏引用、header/section/name边界、长度MAX/MAX+1、ELF↔target先行不匹配、ELF==target但BTF相反、BTF坏header、错路、读取/close失败和预中断。API enum测试应正向冻结`ELF_VMLINUX`且负向确认未出现`VMLINUX`。ELF fixture的预期offset与事实值独立于被测locator构造。跑API contract、engine单测、Android facade及隔离Java/Android Maven消费者的全部适用门；记录真实GKI转换/提取耗时、BTF长度和heap峰值，外部测试可计算输入SHA作样本身份，不写入Java结果。真正的sysfs live权限、其它ELF变体、压缩ELF/BTF、Symbol/Code/PhysicalLayout、Maven Central上传、GhostLock生产消费和设备门仍分别`NOT_RUN`；本批不得以GKI静态ELF成功替代它们。

**K3b-E设计审查与批准状态（2026-11-21）。** 作者按43499 caller入口、`BtfMaterial→extractBtf`返回、ELF/BTF边界、source lease终结、错误/中断和本批验证做定点自检，纠正样本限额owner。非作者同岗只读critic初审提出`KSE-K3BE-ELF-01`（AArch64 flags、section 0与name table接受谓词）、`KSE-K3BE-ENDIAN-02`（字节序失败优先级）及`KSE-K3BE-PROJECTION-03`（前向表`SourceKind` token不一致）；作者在原计划补充接受/失败/负门并统一`ELF_VMLINUX`，critic定点复审关闭01/02，03由Lead按原条件机械核对关闭。最终阻断0／重要0／建议0。用户在看到本版精确设计并被询问是否批准K3b-E实施后，明确要求“完成K3”，据此授权本批实施；该指令不替代真实ELF、Gradle、发布、GhostLock或设备验收。独立审查核对了真实GKI的静态ELF布局与现行lease结构，不证明库已解析ELF；实施与真实ELF门在执行前仍`NOT_RUN`。

**K3b-E实施与验收（2026-11-21）。** `:api`增加阻塞`btfFromVmlinux`及`ELF_VMLINUX/ELF/ELF_BTF_SECTION`三个公开枚举值，`:engine`新增私有`ElfBtfLocator`并在现有`ArtifactResolver`内复用BTF header检查与有界复制，`:android` facade和两种隔离Maven consumer同步。ELF只按header、section table与name table找唯一普通`.BTF`，无需扫描整个173MB文件，不运行Symbol/Code provider、不生成来源hash或公开异步状态。合成ELF测试覆盖LE/BE、ET_EXEC/ET_DYN、缺失/重复、错路、section 0扩展计数与索引、压缩、不合法边界、MAX/MAX+1、target/BTF端序分级、读/close失败与中断；source lease返回前关闭。

以`KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`和`KSE_TEST_ELF_VMLINUX=/Users/nickji/Downloads/gki-android15-6.6-2024-08-r7-vmlinux`为输入，运行`./gradlew :api:clean :engine:clean :android:clean verifyK2Contract verifyIsolatedConsumers --no-build-cache --console=plain`，exit 0。JUnit XML为`:api:test`14项、`:engine:test`40项、隔离Android consumer 2项，失败／错误／跳过均0；真实A301SO及GKI两项均在XML中为实际执行且通过。真实GKI ELF经新公开入口返回`ELF_VMLINUX/ELF/READY`，转换步骤offset`23548552`、section输入长度和BTF输出长度均`5870685`；随后`extractBtf`返回`task.size=4800/task.mm=1440/task.cred=2080`，与同文件raw BTF和独立DWARF oracle一致。该样本测试已核对文件大小`173513248`及测试侧SHA-256=`7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b`；摘要不进入Java报告。单次测试进程记录GKI ELF转换`2.60 ms`、提取`33.00 ms`、对应heap pool峰值求和约`260/446 MB`；峰值含测试进程其它分配，不能解释成该操作的增量上限。API `jdeps`仍只见`java.base`，Android release/AndroidTest组装、本地staging metadata、隔离Java编译与隔离Android facade实际调用通过。此批不证明live sysfs读取、压缩格式、Maven Central发布、GhostLock集成或设备行为。

**K3b-live真实来源补验（2026-11-21）。** 已安装的`Pixel_5` Google APIs ARM64 AVD（ADB serial `emulator-5554`，内核`5.15.119-android13-8-00034-gd34029c8258b-ab10871489`）允许`adb root`；从设备实际`/sys/kernel/btf/vmlinux`读出`5731074`字节，设备`sha256sum`与`adb exec-out cat`取得的测试侧快照同为`757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022`。快照只放在repository的`build/test-input/`，未加入源码或发布物；AVD取证后已关闭。新增可选真实来源测试`realAvdLiveSysfsBtfUsesDeclaredSourceRoute`，设置`KSE_TEST_LIVE_BTF_FILE`运行`:engine:test --tests ...`，exit 0且JUnit XML 1项、失败／错误／跳过0；公开`btfFromSysfsVmlinux → extractBtf`返回`SYSFS_BTF_VMLINUX/RAW_BTF/READY`、零转换步骤及`task_struct`三个非零类型化事实，转换／提取耗时约`8.85/75.10 ms`。测试侧仅验证该AVD的真实live字节身份、路由和可解析事实，不把三值称为独立DWARF oracle或真实设备攻击验证。

进一步设置`KSE_TEST_LIVE_BTF_FILE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/pixel5-live-vmlinux.btf`与`KSE_TEST_RAW_ARM64_IMAGE=/Users/nickji/Documents/Program/Project/KernelSymbolExtractor/build/test-input/pixel5-image.raw`运行同一`:engine:test --tests 'io.github.nickji2019.kernelsymbolextractor.internal.btf.BtfEvidenceProviderTest.realAvdLiveSysfsBtfUsesDeclaredSourceRoute' --no-build-cache --console=plain`，exit 0，JUnit XML仍为1项且失败／错误／跳过0。新增断言通过公开`btfFromArm64Image`从SDK gzip测试侧解出的`46754304`字节raw Image定位BTF，转换步骤offset为`35968196`，返回的`BtfData`与公开sysfs方法返回的AVD live BTF逐字节相等；这同时验证两条实际来源路由，不把测试侧预解压说成库已支持gzip。

### K3b-C：gzip 与 legacy LZ4 内核 Image 转换（已实施并通过本地适用门）

**需求、样本与范围。** K3原目标要求普通Image、Android boot内kernel payload的gzip及旧式分块LZ4最终进入同一BTF表路径；K3b-G已批准在现有来源方法内增加有界压缩分支，K3b-E已关闭ELF。本批只补这两种内核压缩格式，不解ramdisk、vendor_boot、OTA、现代LZ4 frame、压缩ELF/BTF，也不进入Symbol/Code/PhysicalLayout。实际安装的`Pixel_5` Android 33 Google APIs系统镜像`kernel-ranchu`是gzip压缩文件（`251891dabb9155fcd2dc5ffc01f96fc442414ed77b53f64e2e7d457bdcb7a374`，解出ARM64 Image `46754304`字节、测试侧SHA-256=`a96d650611b72ec7e2b0b8bb3c2e4fc04e0fa670aaaadd419b763928b0383035`），Image内有BTF magic；测试侧从Image offset`35968196`按BTF header声明切出`5731074`字节，与上方AVD实际live sysfs快照逐字节相同，此比较不进入库的来源验证。为覆盖legacy多块路径，测试侧使用本机官方`lz4 1.10.0 -l`把该真实Image再编码为`29430437`字节的legacy frame（SHA-256=`feadc1b26179863a8bffb48b4966051e0f50e951b3984c6a0bb4cc1ef3165db3`），`lz4 -t`独立确认可还原`46754304`字节；它不是厂商原始LZ4镜像。两份转换后的测试文件只在repository的`build/test-input/`，不纳入源码/发布物。（USER-STATED／VERIFIED）

**选择与公共合同。** 由caller先解压会把格式判定、上限、来源步骤和错误分类分散到各consumer，违背已批准的库内显式转换职责；为压缩格式另加公开会话/方法会把同一种Image来源拆成额外调用状态。维持阻塞`btfFromArm64Image(source,target)`和`btfFromAndroidBoot(source,target)`：前者仍声明`SourceKind.ARM64_IMAGE`，从根字节区分raw Image、gzip、legacy LZ4，`DetectedFormat`增`GZIP`和`LZ4_LEGACY`；后者根格式仍为`ANDROID_BOOT`，仅由header声明的kernel payload起点检查raw/gzip/legacy LZ4，`BOOT_KERNEL_SLICE.outputFormat`写实际payload格式。`ArtifactConversionOperation`增`GZIP_DECOMPRESS`、`LZ4_LEGACY_DECOMPRESS`，解压步骤的输入offset/length相对紧前一阶段，输出格式`ARM64_IMAGE`、输出字节数为完整解出的Image长度；随后`IMAGE_BTF_SLICE`相对解出的Image计offset。raw、ELF和sysfs BTF现有路由不改；`BtfMaterial`、`extractBtf`、report和`merge`的公开形状不增状态。公开枚举/Javadoc变化属于L级，批准前不改生产代码。（DERIVED）

**K3b-C当前转换图（已实施）。** 图中两条公开入口保持阻塞，压缩分支只在库内运行，`extractBtf`始终只接收无lease材料。

```mermaid
flowchart LR
  Caller[Java caller] --> Boot[btfFromAndroidBoot]
  Caller --> Image[btfFromArm64Image]
  Boot --> Payload[受boot header限定的kernel payload]
  Image --> Payload
  Payload -->|raw Image| Validate[Image header与target验证]
  Payload -->|gzip或legacy LZ4| Decode[有界解压]
  Decode --> Validate
  Validate --> Scan[有界BTF发现与复制]
  Scan --> Material[BtfMaterial]
  Material --> Provider[extractBtf返回report]
```

**单kernel-frame接受谓词与失败。** 先以offset0的`ANDROID!`确定boot root；在standalone root或boot限定的payload内，gzip/LZ4的offset0签名先于偶然出现于offset56的`ARMd`，其余情况下`ARMd`和可信Image header才走raw。gzip以`1f 8b`认领，要求完整RFC 1952固定header、`CM=8`、`FLG`保留位5–7全零；`CM!=8`返回`FORMAT_UNSUPPORTED`，保留位非零返回`SOURCE_CORRUPT`。支持`FEXTRA/FNAME/FCOMMENT/FHCRC`，其header总长超过1MiB返回`LIMIT_EXCEEDED`，FHCRC须等于此前header CRC32低16位。只接受**一个**完整gzip member，按raw DEFLATE解出Image并核对trailer CRC32/ISIZE；其后只能有至多1MiB零填充。第二个以`1f 8b`起头的member（即使其余header坏）为`FORMAT_UNSUPPORTED`，其它非零尾部/部分第二magic为`SOURCE_CORRUPT`，零填充超限为`LIMIT_EXCEEDED`。这一定义不委托`GZIPInputStream`决定是否吞尾段或串联member。（DERIVED）

legacy LZ4只以小端magic`02 21 4c 18`认领，每个压缩块有4字节小端长度，块输出最多8MiB。完整8MiB块后可接下一块、精确区间EOF或Linux 4字节零结束标记；短块只是最后一块的特征，必须紧接精确EOF或零结束标记，不能单凭短块静默忽略余量。零标记后仅允许至多1MiB零填充；短块后或完整块边界遇到第二个legacy/现代LZ4 frame magic为`FORMAT_UNSUPPORTED`，其它非零余量、部分长度、越界块、坏引用为`SOURCE_CORRUPT`，零填充/解出量超限为`LIMIT_EXCEEDED`。offset=0不是标准LZ4 block；仅在本legacy兼容分支显式填零并受相同块/总量上限约束，以旧Rust观察与参考C行为为兼容依据，真实MTK厂商样本仍`NOT_RUN`。现代LZ4 frame作为root/payload直接给`FORMAT_UNSUPPORTED`。（DERIVED）

错路或其它压缩magic为`FORMAT_UNSUPPORTED`，完整boot头但kernel范围非法为`SOURCE_CORRUPT`。认领的压缩流头/主体/校验截断或损坏为`SOURCE_CORRUPT`，解出内容不是ARM64 Image为`FORMAT_UNSUPPORTED`，含`ARMd`但Image header其它字段损坏为`SOURCE_CORRUPT`，保留位/不支持的Image字段沿现行`FORMAT_UNSUPPORTED`，已识别Image与target位不符为`TARGET_MISMATCH`。BTF缺失、坏表、重复表及BTF endian仍沿现有`BTF_ABSENT/BTF_CORRUPT/BTF_AMBIGUOUS/TARGET_MISMATCH`规则。失败不产BTF字节；每次最多打开一个caller source lease，返回前关闭；中断和close失败沿用现行typed终态。（DERIVED）

**转换步骤的精确坐标。** boot头与kernel边界可信且payload格式已认领时，`BOOT_KERNEL_SLICE`记`inputOffset=4096`相对原boot、`inputLength=kernel_size`、`outputFormat=ARM64_IMAGE/GZIP/LZ4_LEGACY`、`outputByteCount=kernel_size`；这一步只报告声明的payload切片，包含任何尾随填充。standalone compressed source没有boot step。`GZIP_DECOMPRESS`或`LZ4_LEGACY_DECOMPRESS`只在完整流、trailer/end规则及Image header已确认后追加，`inputOffset=0`相对紧前一步payload（standalone则相对source）、`inputLength=实际消费到gzip trailer/LZ4精确EOF或零标记末尾的字节数`，**排除**允许的尾随零填充；`outputFormat=ARM64_IMAGE`、`outputByteCount=完整解出的Image长度`。完整解压但非Image不谎称已得到Image；target不符时已确认的解压步骤可以保留。`IMAGE_BTF_SLICE`只在BTF复制成功后追加，offset/length相对解出的Image（raw路径则相对raw Image），输出`RAW_BTF`；无BTF/坏BTF只保留已完成的boot/decompress步骤，不发部分BTF。raw boot/Image已有的步骤语义维持，新增测试固定raw/boot、有/无零填充的全部offset、length和outputByteCount。（DERIVED）

**有界解码与所有权。** root仍受`maxArtifactBytes=512MiB`限制；在现有`maxTemporaryBytes=512MiB`预算背景下单独把解出的Image限制为`128MiB`，超限为`LIMIT_EXCEEDED`，若未来真实样本超出再凭测量修订。gzip使用私有RFC 1952 header/trailer reader、JDK `Inflater(true)`与`CRC32`，不使用`GZIPInputStream`的尾段行为；decoder从`SourceReader`的受限kernel区间分块读取，按`Inflater.getRemaining()`核定真正消耗的DEFLATE字节，随后精确读8字节trailer和尾部。`Inflater.end()`在正常/失败/取消时确定调用；decoder关闭不关闭caller lease，外部lease只由`SourceReader.use`终结。legacy LZ4使用私有纯Kotlin分块解码，不增加native/Maven依赖：每块最多输出8MiB，压缩块长度最多`8MiB + 8MiB/255 + 16`；正常偏移须在已解出的本块范围内，重叠match逐字节复制。两种decoder在header、块、输出和尾段每次有界阶段检查中断；`ByteChunk`单次读取不超过1MiB。完成解压后将同一Image累加buffer移交私有有界内存reader，释放decoder块缓冲，不再复制第二份完整Image；复用Image校验和BTF发现，不重开caller来源，内存reader不进入公共API。真实gzip验收记录heap峰值，不能用缩小限额的单测替代生产峰值。格式依据为[RFC 1952](https://www.rfc-editor.org/rfc/rfc1952.html)、[LZ4 legacy frame](https://github.com/lz4/lz4/blob/dev/doc/lz4_Frame_format.md)、[LZ4 block](https://github.com/lz4/lz4/blob/dev/doc/lz4_Block_format.md)及[AOSP boot header](https://source.android.com/docs/core/architecture/bootloader/boot-image-header)。（DERIVED）

私有decoder的限额参数可由测试调小，以0/1/MAX/MAX+1边界验证生产相同分支；不为边界测试创建多个128MiB文件。

**实施范围与门。** `:api`只增两个`DetectedFormat`和两个`ArtifactConversionOperation`值并修正步骤Javadoc；`:engine`定点改`ArtifactResolver`、必要的`SourceReader`私有reader接缝，新增私有压缩解码文件；`:android`不改方法签名，只在既有facade调用的隔离测试中覆盖压缩输入。测试对真实SDK gzip、解出的raw Image及测试侧legacy LZ4走公开方法和同一BTF请求，对拍三路事实、来源种类、根格式、转换步骤和输入/输出长度，并在测试侧对拍同内核live sysfs BTF字节；再把压缩字节包成boot v3/v4 fixture测同样路径。损坏矩阵覆盖0/1/短header、gzip坏method→FORMAT_UNSUPPORTED/保留FLG→SOURCE_CORRUPT/可选header累计超1MiB→LIMIT_EXCEEDED/FHCRC/trailer/截断/第二member与坏第二header/非零尾段/零填充MAX与MAX+1/解压MAX与MAX+1、LZ4多块/短块+精确EOF/零结束标记与填充/短块后非零余量/第二frame/offset0/坏offset/坏block size/截断/超额、解出非Image/坏Image/target不符、BTF无表/坏表/重复、wrong route、read/close失败及预中断/过程中断。真实SDK gzip是原始压缩来源；legacy LZ4只有真实Image的测试侧再编码与合成边界，不能称真实MTK厂商镜像已验。适用门为API enum/surface、engine parser/provider、Android facade、`verifyK2Contract`与`verifyIsolatedConsumers`；记录命令、真实输入指纹、JUnit计数和限制，K3整体只在本批通过且live补验证据已归档后关闭。


**作者自检与gate（2026-11-21）。** 以43499 caller拿到boot/Image字节并只需BTF事实为入口核对：caller无需知道压缩状态、不接收会话/线程/句柄；转换在同一阻塞调用内结束并关闭唯一外部lease，`extractBtf`只处理私有复制的BTF字节。新公开token只表示实际压缩格式和已执行解压步骤，失败保持typed且不产生半成品；不把LZ4测试侧再编码称厂商镜像验收，不向report添加来源hash或同核判断。真实gzip、legacy多块、错误矩阵和Java/Android消费构成实施后门。非作者同岗只读critic首审提出`KSE-K3BC-GZIP-01`（gzip单member语法及失败分类）、`KSE-K3BC-TRACE-02`（实际消费字节的步骤坐标）和`KSE-K3BC-LZ4-03`（legacy短块结束条件）；已在原计划定点修订并复审关闭，最终阻断0／重要0／建议0，可进入用户批准gate。按本库`AGENTS.md` §2，用户2026-11-21在获知本版公开枚举/失败合同及独立审查结论后明确回复“批准”，本批生产实现已获授权；实施与适用门在动手前仍`NOT_RUN`。

**K3b-C实施与验收（2026-11-21）。** 公开入口及返回形状维持不变；`:api`增加`DetectedFormat.GZIP/LZ4_LEGACY`和两个解压操作枚举，并移除`BtfMaterial`中“根来源必须大于解出的BTF”的错误构造约束。`:engine`仅在caller选定的Image/boot来源路径内判别格式、有界解压、验证Image头与target、复用现有BTF发现；私有内存reader接过解出buffer，不把压缩状态、线程或lease交给caller。Android facade方法签名不变。gzip单member、header可选字段/FHCRC、DEFLATE/trailer CRC/ISIZE、尾随零规则及legacy LZ4多块、短块结束、零标记、offset-0兼容规则均按上段接受谓词实现；损坏、超限、错路、target不符、BTF缺失/损坏/重复、读/关失败与中断有typed终态。boot压缩读取失败只保留已完成的boot切片；解压步骤只在完整Image确认后加入，输入长度排除允许的零填充。作者交付核对了43499 caller只需选来源方法、交无lease材料给BTF provider的路径，单一lease关闭、取消、失败不产半表及report来源步骤传递。（VERIFIED）

最终以`KSE_TEST_BOOT_IMAGE`指向A301SO `boot.img`、`KSE_TEST_ELF_VMLINUX`指向GKI ELF、`KSE_TEST_LIVE_BTF_FILE`指向Pixel_5 AVD live BTF快照、`KSE_TEST_RAW_ARM64_IMAGE`指向其解出的raw Image、`KSE_TEST_GZIP_IMAGE`指向SDK `kernel-ranchu`、`KSE_TEST_LZ4_LEGACY_IMAGE`指向同Image的测试侧legacy再编码文件，执行`./gradlew :api:clean :engine:clean :android:clean verifyK2Contract verifyIsolatedConsumers --no-build-cache --console=plain`，exit 0。最终JUnit XML为API 15项、engine 50项、隔离Android消费者3项，失败／错误／跳过均0；隔离Java消费者从本地staging解析坐标并编译、隔离Android消费者实际调用facade、`verifyPublicationMetadata`与`verifyApiJdeps`通过。真实测试在测试侧核对gzip SHA-256=`251891dabb9155fcd2dc5ffc01f96fc442414ed77b53f64e2e7d457bdcb7a374`、raw Image=`a96d650611b72ec7e2b0b8bb3c2e4fc04e0fa670aaaadd419b763928b0383035`、legacy再编码=`feadc1b26179863a8bffb48b4966051e0f50e951b3984c6a0bb4cc1ef3165db3`与AVD live BTF=`757ae35527759c736c1f70b88bcaeda97946e9e77e3aa8d8dd645ae9d0217022`；库report不包含这些摘要。legacy文件含6个块（前5个完整8MiB、末块短块），独立`lz4 -t`也确认其还原尺寸。公开gzip、legacy与raw Image三路均得`46754304`字节Image下offset`35968196`的同一BTF表，与live sysfs BTF字节逐个相同；BTF请求中的`task_struct`大小与`mm`偏移事实一致。合成boot v3/v4、尾随零、有界与错误矩阵也通过。最终完整套件里的`pixel5_gzip_convert`约`225.03 ms`，heap pool峰值used之和`347792840`字节；`pixel5_legacy_lz4_convert`约`176.08 ms`、`418158824`字节。该峰值含同一测试进程先前存活对象，不能当作单次调用净增内存；解出Image的生产上限为128MiB。K3当前BTF来源目标因此关闭；原始MTK厂商LZ4镜像、Symbol/Code/PhysicalLayout、Central发布、GhostLock接入及设备攻击门仍未验收。（VERIFIED／NOT_RUN）

### K4：共同provider接口与Symbol provider

**K4-T：按来源能力分型的报告与值（2026-11-22，设计复审阻断0；用户回复“继续”批准实施）。** 用户要求BTF提取后得到`BtfReport`，通过报告的方法查询成员偏移和类型大小，并让各报告继承一个公共report interface或abstract class。这一要求取代K4现行“所有provider只返回`KernelExtractionReport.facts(): Map<String,FactResult>`、调用者按字符串键和`FactValue`强转”的公共读取合同；保留阻塞单provider调用、显式BTF转换、caller协调多次调用、无状态merge、Java object边界、来源与证据、caller负责GhostLock profile投影。K4已实施行为仍是基线，不能把本候选写成已落地。

**直接调用目标。** `BtfReport`、`SymbolReport`、`CodeReport`实现共同只读`ExtractionReport`；共同接口只暴露producer、source/terminal/diagnostics等跨provider元数据，不提供通用字符串事实map作为主要消费入口。`BtfReport.memberOffset(type,path)`返回`ProbeLookup<OffsetValue>`，`typeSize(type)`返回`ProbeLookup<OffsetValue>`，`enumValue(type,member)`返回`ProbeLookup<SignedValue>`；`SymbolReport.addressOf(name,space)`返回`ProbeLookup<AddressValue>`；`CodeReport.spEl0Read(window)`返回`ProbeLookup<FlagValue>`。这些provider专属getter只按类型化`ProbeSpec`聚合**本次provider的原始观测**，不应用任一`FactRequirement`的constraints、verification或派生表达式；同一probe即使在多个fact里出现，getter仍只有一个原始查询结果。`ProbeLookup<T>`为只读Java aggregate，含正交的`candidateResolution`（Value/Conflict/NoCandidate/Invalid/NotRequested）及按`run.sources`原顺序一一对应的不可变`List<SourceProbeResult<T>>`，不宣称policySatisfied或跨provider验证等级。每个SourceProbeResult显式区分Candidates（可有同名异值多候选）、Miss、Unavailable(reason,state)、Failed(reason,state)；source非READY且无观测仍以对应Unavailable/Failed呈现，不把来源失败冒充已确认缺失。NoCandidate只表示没有候选，绝不代表全部来源成功；Value或Conflict即使与其它来源Unavailable/Failed并存也保留完整source列表，caller不能将其解释为全来源成功。NotRequested时source结果为空。Invalid只表示观测类型/结构不合。这个probe级视图不改变MergedReport按factKey的现行reconciler判定。测试需覆盖同源多Candidate冲突、不同来源Value+Unavailable、Value+Failed、无候选+Unavailable/Failed、READY Miss、重复probe跨fact以及source顺序。完整的fact约束、verification、依赖和跨provider冲突仍由现有reconciler按factKey处理。同一provider调用仍传有界`ExtractionRequestSet`，报告方法不触发I/O、解析、线程或新provider。`BtfMaterial`是转换结果，不是`BtfReport`。

**类型、重建与合并。** `ExtractionReport`为sealed公共接口，恰有`ProviderExtractionReport`与`MergedReport`两条分支；共同只读字段为完整request、当前报告producer、按提交顺序的provider runs。`ProviderExtractionReport`为sealed接口，只允许`BtfReport`、`SymbolReport`、`CodeReport`；每个实例恰含一个与子类型匹配kind的`ProviderReport`，其sources/terminal/diagnostics由该run给出。三种报告有public constructor供caller重建，参数为完整request、producer、run；构造时非null、不可变快照、list有界、kind匹配，且外层producer必须与唯一run.producer完全相等；getter结果不单独存储，而从request+run observations重算。公开重建仍不等于可信：作为merge输入时由engine内部validator复核request、run、observation和限额；不恢复已删除的公开ReportVerifier。`MergedReport`也有public constructor供caller重建，参数为完整request、producer、按顺序的provider runs与最终facts；它不承载另一个可作为merge输入的报告树。caller直接消费其自行重建的MergedReport时负责自身序列化产物的真实性；库只对本次merge返回的MergedReport保证事实经重算。`KernelEvidenceProvider<I,R extends ProviderExtractionReport>.extract(request,I)`返回`ExtractionOutcome<R>`，其中Completed持有R；Rejected/Failed/Cancelled仍无半份报告。

provider getter的公开结果名为`ProbeLookup<T>`，与最终`FactResult`严格分型；它不声称满足调用者verification或constraints。相同source+probe因多个fact重复产生的观测在getter中按`(provider调用, source序号, ProbeSpec)`合为一份，值与状态必须一致；公开重建报告若同组不一致则typed拒绝，不能任取或增加独立票。provider报告不提供`fact(factKey)`；单provider下若需最终约束/policy判定，caller也调用`merge(request,List.of(report))`。已存在的observation/reconciler及限额在engine内部继续按**factKey**决定最终Value/Missing/Conflict/Invalid，不复制一套判定器。`AndroidKernelReports.merge(request,List<? extends ProviderExtractionReport>)`返回`ExtractionOutcome<MergedReport>`，只接受上述三类provider报告；Java raw list传入其它对象、null、错subtype/kind、外层/内层producer不一致、空列表或不同request均typed拒绝。`MergedReport`的producer为执行本次merge的库版本；其provider runs按输入报告顺序平铺，保留各run原producer，不把merged结果再投入merge，也不双计票。`MergedReport.fact(String factKey)`返回唯一最终`FactResult`（含FactValue类型、policySatisfied及依赖），键来自原`ExtractionRequestSet`，不按provider getter推断owner。两个provider都为同一factKey提交不同probe时，merge汇集两者观测再判定；derived-only fact在所有直接依赖被合并后才求值；同一probe跨多个fact各按自身约束与policy独立求值。merge不运行provider、不验证同核、不改变单次调用硬失败作用域。此处保留merged fact的通用值容器，因为跨provider fact未必有唯一provider种类；若caller只需BTF/Symbol原始值，直接使用对应类型化报告getter。engine内部validator从request+provider runs重算本次merge的facts，不信任输入携带的任何预存值；对伪造、错序、错kind、producer不一致及递归merge作负门，不能用类型化getter绕开现有验证。

**本批边界与验证。** 本候选只重构`:api`报告、outcome与provider泛型、`:engine`报告构造／reconciler／merge适配、`:android`三个provider和report facade，并同步Java/Android隔离消费者、API surface、README与当前／目标图；不新增数据读取、5.10布局recipe、PhysicalLayout、GhostLock production接入或发布。先用真实A301SO BTF/Symbol原请求对拍旧报告与新getter的27项值，再测未请求与已请求但缺失的区别、值类型、冲突、invalid、失败/取消无报告、派生表达式、重建伪造报告及merge重算；通过API/engine/Android、隔离Maven消费者与publication metadata适用门。设计完成作者自检和非作者critic后，向用户展示精确Java调用与失败语义，再取得单独生产实现批准。

**K4-T 实施与验证（2026-11-22）。** 用户在已展示调用合同与独立复审阻断0后回复“继续”，授权本批实施。公开API已以`ExtractionReport`分支、`BtfReport`／`SymbolReport`／`CodeReport`、泛型`ExtractionOutcome<R>`及`KernelEvidenceProvider<I,R>`取代旧`KernelExtractionReport`；`ProbeLookup<T>`分离候选归约与每来源有序的`SourceProbeResult<T>`，`MergedReport.fact(key)`保持按原request与observations重算的最终事实。BTF/Symbol/Code提取仍各为一次阻塞调用，merge只接受单次provider报告。engine对同一source/probe跨fact的观测序列做一致性核对；不恢复公开ReportVerifier。Java/Android隔离消费者、README与目标图已同步；未新增数据读取或GhostLock profile投影。

**K4-U：按可提供的事实共享报告能力（2026-11-22，独立复审阻断0；用户批准实施）。** 用户指出K4-T只按provider种类分型，未让BTF与Code对同一种`member offset`提供共同的结果接口。此要求取代“调用者只能按`BtfReport`或`CodeReport`具体类读取成员偏移”的目标；保留各provider的来源/证据及独立调用、`ProbeLookup<OffsetValue>`的值与每来源状态、`MergedReport.fact(key)`的最终合并语义。公共`MemberOffsetResults`是能力接口，声明`ProbeLookup<FactValue.OffsetValue> memberOffset(String type, List<String> path)`；`BtfReport`实现它。Code在后继实际`CodeMemberOffset`查询及证据判据通过前**不实现**该接口，也不返回永远`NotRequested`来伪装支持；Code查询落地的同批让`CodeReport`实现同一接口。接口按事实能力命名，不能以`ExtractionReport`公共基类承诺所有报告都能给成员偏移。`FactValue.OffsetValue`及`OffsetBase.STRUCT_MEMBER`是两个来源共同的值语义，来源和方法仍由各自`ProviderReport`/observation保留，不把Code推断冒充BTF声明。若Code同一type/path有多个窗口/recipe，getter按其请求中该语义键的所有CodeMemberOffset probes汇集原始候选，保留冲突和每来源状态；具体Code probe的上下文/唯一性在相应Code批冻结，不在本批预设指令模式。

本批只给`:api`增加能力接口并令`BtfReport`实现，更新API surface、隔离Java/Android消费者、README及目标图；现有BTF getter的参数、返回值、状态和资源语义均不变，Symbol/Code生产行为不变。验证从`MemberOffsetResults`变量调用真实A301SO BTF报告查询`task_struct.pid=1496`，并覆盖接口只读、原有未请求/缺失/冲突状态、producer/来源不丢失；Code当前不宣称实现该查询。设计经作者自检、非作者critic和用户批准后才能改生产API；不把本候选的设计审查或BTF接口通过宣称为5.10 Code布局已实现。

**K4-U 实施与验证（2026-11-22）。** 用户在看到精确范围与独立审查阻断0后明确回复“批准”。新增公共`MemberOffsetResults`，`BtfReport`实现该接口且复用原`memberOffset`的`ProbeLookup<OffsetValue>`实现；`CodeReport`未实现该接口。API合同测试、真实A301SO对拍及Java/Android隔离消费者均通过接口类型调用；README与目标Mermaid已同步。使用`KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img ./gradlew -I engine/build/k4t-verify.init.gradle :api:test :engine:test --tests '*A301SoProfileParityTest' verifyIsolatedConsumers verifyPublicationMetadata --no-build-cache --no-watch-fs --console=plain`，exit 0。JUnit XML：API 26项、engine定向1项，失败／错误／跳过均0；隔离Java/Android消费者与publication metadata门exit 0。沿用§K4-T所述隔离输出目录以避开既有异常`build/`；本批未重跑标准输出目录门、完整engine suite或设备instrumentation。当前结果只证明BTF报告共用能力接口及其真实A301SO字段值，不证明Code成员偏移、GhostLock profile、Maven Central或设备运行。未commit/push。

原module `build/`中已有`compressed,dataless`且显示65535 links的异常生成目录，Gradle `DefaultOutputSnapshotter`在标准`:engine:compileKotlin`两次停滞；精确build-only递归删除被工具自动审批拒绝，因此保留原目录。用位于`engine/build/k4t-verify.init.gradle`的一次性诊断init script仅把`:api/:engine/:android`输出重定向到各自module的`build/k4t-verify/`，不改生产Gradle KTS；该隔离路径下`:api:test :engine:test verifyPublicationMetadata`、`:android:testDebugUnitTest`、`verifyIsolatedConsumers`均exit 0。最后增加三项API负门（含`NotRequested`不可带来源结果的构造不变量）后，`:api:test verifyIsolatedConsumers verifyPublicationMetadata`再跑exit 0。JUnit XML：API 26项、engine 81项（6项未注入对应真实fixture而跳过；A301SO boot对拍未跳过）、Android host 1项、隔离Android消费者5项，失败/错误均0；隔离Java消费编译及Maven解析通过。以`ANDROID_SERIAL=QV770MFGJ1`在A301SO Android 15真机执行`:android:connectedDebugAndroidTest`，6项通过、0失败/错误/跳过，证明本库synthetic JNI/Code instrumented路径在该设备执行；不证明GhostLock profile或攻击链。上述验证均使用隔离module输出；标准输出目录门仍因既有异常生成文件未重跑，不能将隔离门冒称标准门。未commit/push或发布Maven。

**标准输出卡点定点排查（2026-11-22）。** 只读遍历`:api/:engine/:android`旧`build/`发现3373个macOS `dataless`标记项（其中一个目录），多为带` 2`、` 3`等重复后缀的生成文件。`android/build/docs/android-javadoc/script-files`曾报告65535 links且其子文件均为`compressed,dataless`；读取其中一个子文件的首字节约5秒后，该文件及目录恢复普通flags／links，表明快照卡点与旧输出的本地占位内容取回有关。没有删除或改写旧目录；占位项的云端提供者与这些重复后缀的具体成因尚未确认。隔离输出下同一构建任务通过，因此标准旧目录的故障不构成解析器或新Java报告API的编译失败证据；标准路径门仍`NOT_RUN`，不以隔离门改写。

**K5-SD 重新设计（历史候选；2026-11-22；独立审查阻断0，未获实施批准）。** 取代上一个已批准但尚未验收的公开`ImageWord64(textRelativeOffset)`设计，以及“GhostLock从BTF/Symbol报告算出Image字节位置”的调用合同；保留单provider阻塞调用、caller提供来源并确保同核、caller调度多次调用、无状态同request merge及GhostLock拥有profile投影。旧方案的真实A301SO字节证据和Image有效长度修正仍有效；旧方案的三个阻断已关闭只作历史审查，不批准本版接口。当前工作树含旧方案的部分API/engine/Android代码，编译通过而真实A301SO测试因错误的`declaredSize > decodedSize`判据返回`NoCandidate`；这是未验收的中途实现，不把它称为完成或作为新合同的兼容承诺。新设计获批后在原文件定点改写，不保留两套并列公开入口。

**职责。** GhostLock只选择“哪个对象、哪个成员”及哪些结果进入43499 profile，并提供boot/Image来源、已经单独运行的`SymbolReport`与`BtfReport`、它所确认的`_text`在解出Image中的字节位置。Static Data provider只解析本次Image和调用者提交的既有Java报告；不在内部重新运行Symbol/BTF provider，也不判断多份来源同核。库负责读取两个报告的归约结果、检查唯一值/地址空间/结构边界、用无符号checked arithmetic从对象symbol位置与成员起点偏移映射到Image字节、读取从该起点开始的完整8字节并返回值与Image来源证据。Word64AtMemberStart只证明读取位置是BTF报告给出的成员起点，不宣称该成员自身存储宽度为8字节，也不验证objectSymbol确实具有typeName类型；这两项由caller选择和确认。GhostLock无需读原始偏移、计算地址或理解boot容器；它仍负责把原始对象成员值解释为自身的能力连续段、引用槽数量及signed profile数字。不能把某个profile的4槽、非零筛选或`caps_*`命名写进库。

**公开调用合同。** 保留共同`KernelEvidenceProvider<I,R>`与每次一个provider。`StaticDataInput.AndroidBoot(ArtifactSource image, SymbolReport symbols, BtfReport types, UInt64 textImageOffset)`及`Arm64Image(...)`为两种来源输入。请求probe改为`ProbeSpec.Word64AtMemberStart(String objectSymbol, String typeName, List<String> memberPath)`，fact类型为`UnsignedType`；报告为`StaticDataReport.word64AtMemberStart(objectSymbol,typeName,memberPath) -> ProbeLookup<UnsignedValue>`。调用者必须先让Symbol报告请求`SymbolAddress(objectSymbol,TEXT_RELATIVE)`，让BTF报告请求`BtfTypeSize(typeName)`与`BtfMemberOffset(typeName,memberPath)`；库从这两个报告的getter取得唯一值，且要求`addressSpace=TEXT_RELATIVE`、`offsetBase=TYPE_SIZE/STRUCT_MEMBER`、`memberOffset+8 <= typeSize`、`textImageOffset+symbolOffset+memberOffset+8 <= effectiveImageByteCount`。库先按各报告自身request运行既有无状态report校验，再预检本次全部probe所需的Symbol/BTF getter；`NotRequested`依赖为`Rejected(REQUEST_VALIDATION,static.dependency_not_requested)`，已请求但`NoCandidate`/`Conflict`/`Invalid`为`Rejected(INPUT_ACQUISITION,static.dependency_missing/conflict/invalid)`。任一依赖不满足时整次调用无report、不开Image来源、不返回部分candidate；所有依赖唯一且有效才开始Image读取。即使BTF/Symbol报告来自别的内核，库只做结构验证、不作同核验证；caller提供与来源对应的报告。Static报告只保留经完整报告校验后取得的Symbol/BTF数值作为算术依赖及本次Image来源证据，不复制上游report的location，也不宣称在Static报告中保留上游provider/source provenance；caller需要上游证据时持有原报告。engine在读取getter前必须用既有report validator完整校验两份提交的provider report。`EvidenceLocation`保留对象名、成员路径、`textImageOffset`、已计算Image偏移及有效Image字节数，重建只验对象图算术自洽，不重新认证来源字节。

调用者形状：先分别调用BTF与Symbol provider，取得两个报告；再构造只含所需`Word64AtMemberStart` probes的request，调用一次`AndroidStaticDataProvider.extract(request, new StaticDataInput.AndroidBoot(bootSource, symbolReport, btfReport, textImageOffset))`；从`StaticDataReport.word64AtMemberStart("init_cred","cred",List.of("cap_permitted"))`取得原始值。两个阶段request不同，旧报告与新报告不能直接merge；若需统一MergedReport，caller另建同时包含SymbolAddress、BtfTypeSize、每个BtfMemberOffset和Word64AtMemberStart的superset request C，以同一个ExtractionRequestSet实例依次重跑Symbol、BTF、Static，只合并C的三份报告；只含Static probe的阶段B request无法运行BTF或Symbol，不能放宽已有merge合同。GhostLock只需知道它要读的成员名；“自动列出某个BTF结构的所有成员与类型”不是现有BTF报告能力，需要独立设计，不能用已知profile偏移伪装自动发现。此批按明确成员名查询，不宣称独立发现全部12个cred profile项。

**真实输入与读取边界。** A301SO boot v4 `kernel_size=47512064`、Image header声明`image_size=48168960`、payload起点4096；声明大小可覆盖非文件驻留尾部，不能因其大于实得字节就判`SOURCE_CORRUPT`。本provider只读`effectiveImageByteCount=min(nonzero declaredImageSize,decodedImageBytes)`以内的完整字，越界typed拒绝，不补零、不读短字。直接只读取证：`init_cred`相对`_text`为46126472；成员偏移48/56/64读到`0x1ffffffffff`，128/136/144/152读到四个与现有profile相符的64位指针。该证据仅证明A301SO指定位置；真实门须从Symbol/BTF实际报告取得对象位置与成员偏移后再请求Static Data，不能用profile数值作为输入。

**依赖失败合同与边界。** 上述整次预检只核对两个已完成provider报告的对象图、请求覆盖及唯一值，不重读其原始来源，也不证明同核。`BtfReport`须含`BtfTypeSize`和每条所需`BtfMemberOffset`，`SymbolReport`须含TEXT_RELATIVE的目标`SymbolAddress`；两份report由caller提交，StaticData不隐式运行其它provider。缺失/冲突/无效/未请求各有具名顶层`Rejected`，不把它们变为零值或静态Image的`READ_FAILED`。成功时每个`Word64AtMemberStart`产生一个`UnsignedValue`候选，算术依赖记录BTF类型大小、成员起点和Symbol anchor数值，且不冒充上游来源证据，且所有Image位置均按同一有效长度验证；没有任何probe可以使用另一probe的错误依赖继续读。若将来要求未知成员自动枚举，须先新增BTF成员元数据查询，属于另一批；本批明确成员路径即可满足调用者选择所需事实的职责边界。

**范围与验证。** `:api`用新的`Word64AtMemberStart`、input/report/evidence合同取代部分旧代码；`:engine`Static Data coordinator消费两个既有报告并验证依赖、Image有效字节及重建support链；`:android`只作阻塞委托。保留已有BTF/Symbol解析、Code/Capstone/JNI、Maven坐标与GhostLock生产代码。测试覆盖唯一/缺失/冲突/未请求依赖、地址空间/offset base不符、member+8/object+member+8溢出、declared>decoded与declared<decoded两个边界、压缩/坏格式、read/close/中断、伪造report与跨request merge拒绝；真实A301SO阶段A/B对拍指定cred成员及原始镜像字节。先作者自检、非作者critic、用户批准，再修改中途production实现并运行API/engine/Android、隔离消费者、publication metadata与真实样本门；标准旧`build/`目录的dataless故障继续独立记`NOT_RUN`。

**K5-SD 重新设计审查（2026-11-22）。** 非作者只读critic对新合同提出MEMBER-SEMANTICS-01、CROSS-REPORT-EVIDENCE-02、MERGE-REQUEST-03三个阻断；作者定点改为Word64AtMemberStart的诚实宽度语义、只保留上游已验证数值而不冒充其来源证据，以及统一merge用superset request C。同岗定点复审确认三项CLOSED，最终阻断0／重要0／建议0，可进入新设计用户批准gate。此审查不批准生产修改，旧ImageWord64中途代码仍未验收。

**用户纠正与基线（2026-11-21，CDA GREENFIELD设计草案）。** 用户要求一个共同接口、各provider实现它，取代2026-11-21已审但尚未批准／实施的“BTF `extractBtf`＋Symbol六个`extractSymbolsFrom...`方法”并列入口；旧critic PASS只保留沿革，不授权本版合同。现行K3的`KernelSymbolExtractor`把BTF转换、BTF查询和merge放在同一接口，后继provider若继续加方法会迫使调用者记多套入口。保留Java对象边界、阻塞终态、每次一个provider、caller自己协调多次调用和无状态merge；BTF查询现有的`List<BtfMaterial>`及同批硬失败作用域不变，boot到BTF的显式转换与BTF provider只消费已转换BTF表也保留。K4的parser能力和下列来源／失败判据沿用本节已审的独立事实部分，但新的公开合同须重新审查。没有已发布正式版本或GhostLock production consumer，故本批可替换未发布API而不加兼容层。

**K4 当时的共同提取接口（Java 17；以下非泛型签名已由上文 K4-T 取代）。**

```java
public interface KernelEvidenceProvider<I> {
    ExtractionOutcome extract(ExtractionRequestSet request, I input);
}
```

`extract`在调用线程阻塞到终态并完成本次资源清理，`I`由各内置provider固定为明确的Java输入类型；无需`ProviderKind`参数、公开会话、Future、回调或registry。`AndroidBtfProvider implements KernelEvidenceProvider<List<BtfMaterial>>`，与K3相同，单次查询caller提交的非空材料列表；入口先防御复制列表，再按原有材料顺序处理，任一材料硬失败仍清空本次BTF provider的候选。`AndroidSymbolProvider implements KernelEvidenceProvider<SymbolInput>`，单次只处理一个`SymbolInput`来源；它按输入变体选择文本、ELF或Image路径，不调用BTF或Code provider。后继Code/PhysicalLayout也实现同一接口，各自输入类型在对应批次定型。该接口是内置provider的共同调用合同，不承诺任意第三方provider注册或自定义`ProviderKind`被报告合并接受。

**来源类型与其它操作。** `SymbolInput`是公开sealed Java接口，六个不可变变体为`SystemMap(ArtifactSource)`、`KallsymsText(ArtifactSource, AddressSpace declaredSpace)`、`ProcKallsyms(ArtifactSource)`、`AndroidBoot(ArtifactSource)`、`Arm64Image(ArtifactSource)`和`Vmlinux(ArtifactSource)`；构造时检查null和显式文本仅能声明`STATIC_VIRTUAL/RUNTIME_VIRTUAL`。每个变体仍独立表达用户要求的来源类别，`SourceKind`新增`SYSTEM_MAP/KALLSYMS_TEXT/PROC_KALLSYMS`，其它复用`ANDROID_BOOT/ARM64_IMAGE/ELF_VMLINUX`；检测格式与来源声明分开。`AndroidBtfConversions`保留五种来源专用静态转换方法（`fromRaw/fromSysfsVmlinux/fromAndroidBoot/fromArm64Image/fromVmlinux`），返回现有`BtfConversionOutcome`，caller取`BtfMaterial`后交给BTF provider；转换函数不运行BTF provider。无状态`AndroidKernelReports.merge(request, reports)`沿用现行report合并合同，接收任意caller选择的BTF／Symbol报告，不验证同核。此拆分不引入公共泛化`ExtractionInput`、多provider调度器或跨调用缓存。

**调用者看到的流程。**

```java
KernelEvidenceProvider<SymbolInput> symbols = new AndroidSymbolProvider();
ExtractionOutcome symbolOutcome = symbols.extract(
    request, new SymbolInput.AndroidBoot(bootSource));

BtfConversionOutcome converted = AndroidBtfConversions.fromAndroidBoot(
    bootSource, BtfTarget.AARCH64_LE);
// converted 为 Completed 时，material 已脱离source lease
KernelEvidenceProvider<List<BtfMaterial>> btf = new AndroidBtfProvider();
ExtractionOutcome btfOutcome = btf.extract(request, List.of(
    ((BtfConversionOutcome.Completed) converted).material()));
// 两份Completed report需要组合时，caller调用AndroidKernelReports.merge
```

两个provider调用互不隐式触发；`Completed.report().facts()`可直接按caller事实键读取，`providers()/sources()`给来源和失败原因。BTF转换自身若Rejected/Failed/Cancelled，caller无需调用BTF provider。`SymbolInput`不持有打开的lease；Symbol provider每次至多打开一个source lease并在返回前关闭。`BtfMaterial`仍是无lease的只读Java对象。解析坏表可由`Completed(report)`的FAILED provider/source呈现；调用参数错误、资源清理失败和中断仍为顶层`Rejected/Failed/Cancelled`，没有半份报告。

**公开状态。** `DetectedFormat`新增`SYMBOL_TEXT`，表示确实解析到文本符号行，不认证其来源。`SourceState`新增`SYMBOL_ABSENT/SYMBOL_AMBIGUOUS/REDACTED/DENIED`；`SOURCE_CORRUPT`承载坏文本／ELF／内嵌表，普通I/O为`READ_FAILED`。`SourceReport.sourceByteCount`仅在open失败而长度未知的DENIED/READ_FAILED时可为null；`AccessDeniedException/SecurityException`从caller的`ArtifactSource`抛出才判DENIED，未提交source不能让库凭空产生访问拒绝报告。其它IOException保持READ_FAILED，source合同违反或close失败为顶层Failed。K4-S的Symbol读取单独分类DENIED；K4-R及后续BTF转换维持现行READ_FAILED等状态映射，`BtfMaterial`构造器只加状态白名单以拒绝新增的Symbol专属状态。

`SourceState`按provider限定，不因它是一个公共枚举就允许跨族状态。K4-R保持下表现有BTF行为；K4-S增补Symbol状态时，`BtfMaterial`构造器和BTF provider入口只接受BTF列，`ReportMerger`按`ProviderKind`检查每个`SourceReport`，跨族状态一律`Rejected(provider.contract_violation)`，不从不可信报告推断provider。`SourceReport`自身没有provider kind，故只检查通用字段和“未知长度只可用于READ_FAILED或DENIED”；DENIED在BTF报告中仍被merge拒绝，BTF转换的未知长度仍只允许READ_FAILED。

| provider | 允许的source状态 | 硬失败状态；其余非READY是不可用或已知格式无表 |
|---|---|---|
| BTF | `READY/BTF_ABSENT/FORMAT_UNSUPPORTED/SOURCE_CORRUPT/BTF_CORRUPT/BTF_AMBIGUOUS/TARGET_MISMATCH/EMPTY/READ_FAILED/LIMIT_EXCEEDED` | `BTF_CORRUPT/BTF_AMBIGUOUS/TARGET_MISMATCH/LIMIT_EXCEEDED`，维持K3单次调用范围 |
| Symbol | `READY/SYMBOL_ABSENT/FORMAT_UNSUPPORTED/SOURCE_CORRUPT/SYMBOL_AMBIGUOUS/REDACTED/DENIED/EMPTY/READ_FAILED/LIMIT_EXCEEDED` | `SOURCE_CORRUPT/SYMBOL_AMBIGUOUS/LIMIT_EXCEEDED`，只清空本次Symbol provider候选 |

`merge`逐份验证报告，每个`ProviderReport`内部仍按其全部sources计算硬失败与terminal；不同调用提交的同kind报告只按caller顺序并列，不扩大单次调用的硬失败范围。caller若要把多份BTF材料作为一个失败域，传给同一次`AndroidBtfProvider.extract`；选择多次调用再merge会得到多个独立失败域。此选择、来源与是否同核均归caller。

**坐标与事实。** `AndroidSymbolProvider.extract`只处理请求中的`SymbolAddress` probes；无此probe或请求对象无效则在打开来源前`Rejected`。每个Symbol probe均有一个终态族（可含多个Candidate）。与该路来源坐标相同的请求返回`AddressValue`，`TEXT_RELATIVE`用同一表中只有一个非零地址值的`_text`作无符号减法；若`_text`缺失、重复异值或结果下溢，只对相应probe给`Unavailable`，不猜KASLR slide。`RUNTIME_VIRTUAL`请求遇静态来源、`STATIC_VIRTUAL`请求遇proc、`IMAGE_RELATIVE/PHYSICAL`请求遇任一路Symbol时也各给`Unavailable(symbol.space_unavailable)`，允许caller用同一完整request分别调用多个来源。来源有可用符号但所请求名称不存在为`Miss`；原始绝对地址为零不产candidate；若请求名称只匹配零地址，proc／显式runtime文本给`Unavailable(symbol.address_redacted)`，离线来源给`Unavailable(symbol.zero_address)`；有效`_text`自身换算出的`TEXT_RELATIVE=0`仍是合法结果。只有proc／显式runtime文本的有效核心记录地址全部为零时来源为`REDACTED`，所有Symbol probe为`Unavailable`；离线文本全零仍为READY但不给零地址Value。相同名字不同非零值保留多个Candidate并由现有reconciler形成`Conflict`；相同值的重复记录不增加独立family／recipe票。内嵌表有多个完整结构候选是`SYMBOL_AMBIGUOUS`硬失败，不任取一个；这与同一有效表内的重名冲突不同。`SYMBOL_ABSENT`只表示所选来源没有可解析符号表，不等于某个请求名称不存在。已识别损坏、歧义或预算超限为硬失败且本次Symbol provider不返回半成品candidate；这些输入处理结果仍由顶层`Completed(report)`携带，内部`ProviderTerminalState.FAILED`及每个`Failed/Unavailable`观测解释原因；顶层`Failed`只给lease清理、source合同或内部异常。`REDACTED/DENIED`等不可用输入的fact通常为`Missing`，caller从`SourceReport`区分原因。EMPTY、无表、拒绝访问、redacted、普通I/O失败为不可用状态。`merge`按provider种类分别重算probe覆盖和硬失败集合，允许Symbol的READY来源对不适用坐标／单项redaction产生`Unavailable`；BTF现行判据保留。报告与观察仍按caller提交顺序保留，事实从观测重算，不核验跨来源身份或同核。

**三类读取路径。** 文本用有界逐块行读取，支持十六进制地址、单字符类型、非空symbol和显式文本／proc的可选`[module]`列；只纳入核心内核记录，模块记录不冒充核心符号；System.map、显式文本和proc三路的`A/a`类型一律视为absolute/percpu而不标成`STATIC_VIRTUAL/RUNTIME_VIRTUAL`候选。请求名仅有`A/a`时给`Unavailable(symbol.absolute_or_percpu)`，同名普通非零候选存在时只保留普通候选且不混放；全零判定只看有效核心记录。行中的空格／制表符、末行有无换行均明确处理；非空畸形行、非法十六进制或过长行使整份来源`SOURCE_CORRUPT`，不静默跳过。ELF路径只接受现行ELF64 AArch64可支持的字节序及有界section表，读取`SHT_SYMTAB`链接的字符串表；忽略未定义、COMMON、FILE/SECTION、绝对常量、非可加载节和零地址记录，不把`.dynsym`冒充完整内核符号表；缺`.symtab`为`SYMBOL_ABSENT`，多个可用`SHT_SYMTAB`为`SYMBOL_AMBIGUOUS`，坏链接／边界为`SOURCE_CORRUPT`；`st_value`按ELF链接时虚拟地址报告，不推断运行时load bias。boot/Image路径复用K3的boot v3/v4切片、raw Image校验、gzip和legacy LZ4有界解压；在确认Image后，仅搜索kallsyms token table/index、压缩名字、markers、`num_syms`、addresses/offsets及可选relative base，支持[v5.10](https://github.com/torvalds/linux/blob/v5.10/scripts/kallsyms.c)与[v6.6](https://github.com/torvalds/linux/blob/v6.6/scripts/kallsyms.c)所见pre-6.4／6.4+布局及absolute/relative/percpu地址编码；Image头决定字节序，两种relative/percpu解码分别完整校验且仅取结构唯一者，不用负offset占比猜模式；每个候选须通过计数、边界、marker对齐、符号解码、`_text/_end`及地址范围一致性校验，不依赖`load_module`或BTF节作任选条件。Image头声明大小可大于落盘长度（尾随零被裁掉），不能把文件长度强行当`_end-_text`。只保留结构唯一的表；内部预算至少界定文本总字节、行数、单行长度、ELF符号数及内嵌候选／解码工作量，现有128MiB Image上限继续生效；不存在为`SYMBOL_ABSENT`，识别到的坏表为`SOURCE_CORRUPT`，多份完整表为`SYMBOL_AMBIGUOUS`。文本和ELF证据位置指向来源字节或proc记录序号；boot/Image证据位置指向**解压后的Image**内实际`addresses/offsets`表项；relative/percpu候选的support另记同表relative base及`_text`锚点位置，`conversionSteps`只记录已完成的boot切片／解压，不虚构一个连续的kallsyms切片。`TEXT_RELATIVE`候选的support中记同表`_text`观察，避免只给换算结果却丢失anchor。


**ELF `.symtab`接受／拒绝（依据[ELF gABI节表](https://gabi.xinuos.com/v42/elf/03-sheader.html)与[符号表](https://gabi.xinuos.com/v42/elf/05-symtab.html)）。** 仅接受现行ELF解析器支持的ELF64 AArch64 `ET_EXEC/ET_DYN`、有界节表及唯一`SHT_SYMTAB`；节表为零或无symtab是`SYMBOL_ABSENT`。`sh_entsize`必须为24、`sh_size`须为24的正整数倍且含全零第0项，符号数不超过1,000,000；`sh_link`必须指向同文件内未压缩的`SHT_STRTAB`，字节数不超过64MiB、首字节NUL，所有非零`st_name`须落在表内且有NUL终止；名字超过4096字节先报`LIMIT_EXCEEDED`，表尾仍无NUL才是`SOURCE_CORRUPT`。引用的普通`st_shndx`必须落在节表内；`SHN_UNDEF/SHN_ABS/SHN_COMMON`、FILE/SECTION和非`SHF_ALLOC`节不产生地址候选，符号类型仅`NOTYPE/OBJECT/FUNC`有资格。若symtab或linked STRTAB带`SHF_COMPRESSED`，明确`FORMAT_UNSUPPORTED(symbol.elf_compressed_unsupported)`；若遇`SHN_XINDEX`且其`SHT_SYMTAB_SHNDX`关联表`sh_link`指向当前symtab、`sh_entsize=4`、`sh_size=4×符号数`且范围完整，明确`FORMAT_UNSUPPORTED(symbol.elf_extended_index_unsupported)`，缺失／损坏关联表为`SOURCE_CORRUPT`。越界、溢出、entry尺寸不符、错误link、字符串未终结或非法节索引均为`SOURCE_CORRUPT`，不跳过坏entry继续给候选；多个可用symtab为`SYMBOL_AMBIGUOUS`。预算超限为`LIMIT_EXCEEDED`。此窄接受集保证遇未实现的合法ELF特性时不把错误值标为地址。

**Image内嵌表接受／拒绝（依据Linux [v5.10生成器](https://github.com/torvalds/linux/blob/v5.10/scripts/kallsyms.c)和[v6.6生成器](https://github.com/torvalds/linux/blob/v6.6/scripts/kallsyms.c)）。** 只枚举两种64位Image顺序，相关区域按内核生成器的8字节对齐和零填充校验：

| 布局 | 顺序 | 名称长度 |
|---|---|---|
| v5.10型 | `addresses`或`u32 offsets` → 可选`relative_base` → `num_syms` → names → markers → 256 token字符串 → 512字节token index | 单字节正长度 |
| v6.6型 | `num_syms` → names → markers → 256 token字符串 → 512字节token index → `addresses`或`u32 offsets` → 可选`relative_base` | 一或两字节ULEB128，最大`0x3fff`；第三字节拒绝 |

地址仅尝试三种明确编码：absolute为每项一个目标字节序的64位地址、没有relative base；普通base-relative为`base + unsigned32(offset)`；absolute-percpu为`signed32(offset)<0`时`base - 1 - signed32(offset)`，非负时为绝对percpu值。所有运算检查uint64越界。`absolute-percpu`的非负项不当作`STATIC_VIRTUAL/RUNTIME_VIRTUAL`候选，若请求该名且无普通非零候选，给`Unavailable(symbol.absolute_or_percpu)`；同名普通非零候选存在时只保留普通候选，零地址／A类型不与Candidate混放；其余符号按无符号地址排序校验；`_text/_end`各须只有一个非零地址值，`_end > _text`且`_end - _text`等于Image头非零`image_size`（落盘Image可因尾随零裁剪而较短）；relative两模式还要求`_text=relative_base`，请求的普通符号须落在`[_text,_end]`。Image头`image_size=0`不能建立该校验，typed返回`FORMAT_UNSUPPORTED(symbol.image_size_unavailable)`。每种编码独立做完整结构验证，不能以负offset比例选择。两种长度解码若全部长度字节小于128且得到同一物理表，视为同一候选；其它重复扫描也按完整原始表范围、模式及解码结果去重，结构不同但都有效则`SYMBOL_AMBIGUOUS`。没有有效token/index与连贯count/name/marker结构为`SYMBOL_ABSENT`；已识别完整名字结构而地址表坏为`SOURCE_CORRUPT`；有效候选超过1为`SYMBOL_AMBIGUOUS`。不扫描BTF辅助选表。

**内置预算和边界门。** 文本最多64MiB／1,000,000条有效记录／单行4096字节；ELF最多1,000,000个符号、64MiB关联字符串；Image继续限解出128MiB，内嵌最多1,000,000个符号；仅保留一个完整候选，发现第二个不同候选立即`SYMBOL_AMBIGUOUS`。扫描最多67,108,864个工作单位：每次token起点、marker起点、名字长度／解码字节、地址项检查各计一，超过即`LIMIT_EXCEEDED`，不分配下一候选。测试可把相同私有限额注入较小值验证0/1/MAX/MAX+1，不建立公开预算参数。ELF门增加24字节entry及其±1、`sh_size`余数、坏`sh_link`、无NUL、压缩symtab/strtab、有效/坏SHNDX配对；内嵌门增加两顺序、u8/ULEB 127/128/0x3fff/0x4000、三地址公式的0/负1/最大值/溢出、同表重复扫描去重与真双表歧义、每个预算MAX/MAX+1。

```mermaid
flowchart LR
  Caller[Caller: request + Java input] --> Interface[KernelEvidenceProvider I .extract]
  BtfMaterial[List of BtfMaterial: caller 显式转换] --> Btf[BTF provider implements interface]
  SymbolInput[SymbolInput: 单一来源变体] --> Symbol[Symbol provider implements interface]
  Interface --> Btf
  Interface --> Symbol
  Btf --> BtfReport[BtfReport: typed raw probe lookup]
  Symbol --> SymbolReport[SymbolReport: typed raw probe lookup]
  BtfReport --> Merge[Caller 按需 AndroidKernelReports.merge]
  SymbolReport --> Merge
  Merge --> MergedReport[MergedReport: final fact lookup]
```


**实施批次。** K4-R先只重构公共provider合同及现行BTF路径：`:api`以`KernelEvidenceProvider<I>`替换未发布`KernelSymbolExtractor`，BTF的`List<BtfMaterial>`输入、每次多材料的硬失败作用域及报告语义不变；`:engine`让原BTF解析与无状态merge继续共用现行验证／reconciler；`:android`以`AndroidBtfProvider`、`AndroidBtfConversions`及`AndroidKernelReports`替换旧facade，隔离Java/Android消费者同步。K4-R的BTF现行真实样本、source lease、对象边界、报告事实、单次多材料硬失败、跨报告合并和本地发布图均须回归，门未过不进入K4-S。K4-S再加`SymbolInput`、`AndroidSymbolProvider`及私有文本／ELF／内嵌parser，`ReportMerger`按provider种类验证probe覆盖与允许状态，但不扩大既有BTF跨报告硬失败作用域；共用`ArtifactResolver`的boot/Image准备与`ElfBtfLocator`的section表读取，保持BTF目标校验和原状态。两段均不触及K5/K5-P、GhostLock production consumer或Maven Central发布。

**验收与证据。** K4-R先证明同一个公开`extract`入口的BTF单材料与多材料调用均与K3 `extractBtf`相同，尤其READY+`BTF_CORRUPT`同次无candidate；两份分别调用再merge保留两份provider及原跨报告语义，Java/Android隔离消费者须编译并实际调用新接口，API dump不留旧`KernelSymbolExtractor`或`AndroidKernelSymbolExtractor`。K4-S增补状态后，构造`BtfMaterial`时逐一拒绝Symbol专属状态；由公开`SourceReport`重建的BTF报告含Symbol专属状态、Symbol报告含BTF专属状态时merge均typed拒绝，DENIED未知长度只可由Symbol报告接受。合成表还覆盖文本格式／模块列／三路`A/a`与同名普通symbol优先／0地址／单项与全表redaction、静态对运行时坐标、TEXT_RELATIVE缺失／重复／下溢anchor、重名同值与异值、行和总量0/1/MAX/MAX+1、非法UTF-8／截断、ELF endian/section link/entry boundary/无.symtab、内嵌token/index/marker/name/offset边界、pre-6.4与6.4+、absolute/relative/percpu、候选0/1/多、Image声明大小大于文件、压缩坏输入、read/open/denied/close/cancel及merge BTF+Symbol。真实GKI ELF用独立`nm`值对拍`.symtab`的`_text/init_task/init_cred`；A301SO boot已有旧Rust恢复记录，作为内嵌解析的真实必达样本；已识别为5.15.119／6.6.30的SDK Image先判明是否含可恢复表，含表者须经公开路径完整恢复，无表者只能报告`SYMBOL_ABSENT`。这些结果分别与既存profile或旧Rust解析器做**差分**，不能把旧解析器自身算独立真值。若取得同一kernel的System.map，再补独立逐符号对拍；缺失则明确`NOT_RUN`。Pixel_5 AVD的`/proc/kallsyms`快照为204286行且地址全零，只能验证REDACTED，不能声称非零runtime地址已验。每份真实输入指纹和来源、库版本、request及完整报告只记在测试证据，不进Java report。最终跑API/engine/Android适用门、隔离Maven Java/Android消费者及publication metadata；记录实际通过／失败／跳过。若6.4+或percpu真实可用样本缺失，合成覆盖与真实覆盖分别记录，不能把模拟样本写成真实kernel支持。

**文件边界。** K4-R既有生产文件为`:api`的`KernelSymbolExtractor.java`、`:engine`的`EngineBridge.kt`、`ExtractionCoordinator.kt`、`ReportMerger.kt`和`:android`的`AndroidKernelSymbolExtractor.java`；新增`:api/KernelEvidenceProvider.java`和`:android`三个BTF／merge公开类，删除旧未发布入口，测试、API surface gate、隔离样例及README同步。K4-S再改`:api`的`SourceKind.java`、`SourceState.java`、`DetectedFormat.java`、`SourceReport.java`、`BtfMaterial.java`、`ArtifactSource.java` Javadoc，新增`SymbolInput.java`；`:engine`增私有Symbol parser／collector并定点改`EngineBridge.kt`、`SourceReader.kt`、`ReportMerger.kt`、`ArtifactResolver.kt`、`ElfBtfLocator.kt`；`:android`新增`AndroidSymbolProvider.java`，测试／隔离样例／README同步。共享读取重构必须用现有BTF真实样本回归，不能改变其target和失败语义。

**作者自检（2026-11-21，修订版）。** 沿GhostLock 43499的`init_task`与BTF偏移需求核对：调用者持有一个具体provider，每次`extract(request, typedInput)`阻塞返回同型report；来源类型选择唯一Symbol路径，BTF转换仍由caller显式调用且provider只查询表。BTF多材料输入和单次硬失败作用域保留，caller只在选择多次调用时按需无状态merge；所有lease在返回前关闭，报告无source hash／同核判断。K4-R先保住真实BTF门，K4-S才追加Symbol解析；旧六方法设计的critic PASS不能授权本次公开合同。

**旧设计审查沿革（2026-11-21）。** 原六个Symbol来源方法的ELF、内嵌与文本类型三项finding曾由独立critic关闭（当时阻断0）；用户随后改定为共同provider接口，原PASS不授权K4-R/K4-S。parser接受／拒绝和真实样本判据留在上文，本次接口与owner差异须重新只读审查。

**本版设计审查（2026-11-21，定点复审关闭）。** 独立critic首轮提出`KSE-K4-COMMON-MERGE-01`（单材料BTF拆分会改变同批硬失败作用域）及`KSE-K4-STATE-02`（共用SourceState枚举新增Symbol值后，BTF材料和报告可误收跨族状态）两个阻断。现行修订保留BTF `List<BtfMaterial>`输入与一次调用的失败域，并冻结BTF/Symbol状态白名单、构造／入口／merge拒绝点及跨族负门；同岗定点复审已按原关闭条件确认两项均CLOSED；本版设计阻断0／重要0／建议0，可进入用户批准gate。

**K4-R实施与验收（2026-11-21）。** 用户在看到共同接口调用形状及审查结论后回复“批准”，授权K4实施。`:api`以`KernelEvidenceProvider<I>.extract`替换未发布旧接口；`:android`拆为`AndroidBtfProvider`、`AndroidBtfConversions`、`AndroidKernelReports`，`:engine` bridge保留现有BTF多材料算法和合并语义；source boundary、Java/Android隔离消费者、README和API surface已同步。首次回归因`build/classes`下带空格后缀的重复生成`.class`被Gradle误识别为测试类而失败；源码目录无该副本，按双次失败规则停止同批重复并定位，使用Gradle模块`clean`清掉生成目录后重跑。`JAVA_HOME`为JDK21，`./gradlew :api:clean :engine:clean :android:clean verifyK2Contract verifyIsolatedConsumers --no-daemon --max-workers=2 --no-build-cache --console=plain`最终exit 0；API 15项、engine 50项中的46项、隔离Android 3项失败／错误0，engine真实输入4项当时因环境变量未设而跳过。随后以计划§13 K3b-C同一六份真实路径设置`KSE_TEST_BOOT_IMAGE/KSE_TEST_ELF_VMLINUX/KSE_TEST_LIVE_BTF_FILE/KSE_TEST_RAW_ARM64_IMAGE/KSE_TEST_GZIP_IMAGE/KSE_TEST_LZ4_LEGACY_IMAGE`，执行`./gradlew :engine:test --no-daemon --max-workers=2 --no-build-cache --rerun-tasks --console=plain`，exit 0，engine 50项失败／错误／跳过均0。此批关闭共同接口的BTF迁移，Symbol parser及K4-S门尚未运行。

**K4-S实施与验收（2026-11-21）。** API加入六种SymbolInput变体和Symbol专属状态；engine加入有界文本、ELF .symtab、boot/Image内嵌kallsyms读取及单来源Symbol evidence collector；Android加入AndroidSymbolProvider。每次extract阻塞返回，source lease在返回前关闭。合成测试覆盖三种文本来源的模块列、A类型、全零与单项地址、空间不匹配、重名冲突与_text锚点，文本行／记录数边界、坏UTF-8、open/read/denied/close/cancel，ELF双字节序、缺表、坏link/entry、压缩节和扩展索引，以及内嵌pre-6.4／6.4+布局、absolute/relative/percpu、双字节序、坏token index／名字／地址表、0/1/多表、Image声明大小大于文件和坏gzip。跨族SourceState经公开对象重建再merge均typed拒绝；隔离Android消费者实际调用BTF与Symbol两个共同接口实现并无状态合并两类事实。旧生成目录带空格后缀的.class曾使API测试执行器失败，api/src无对应文件；Gradle模块clean后回归。JDK21执行命令 ./gradlew :api:clean :engine:clean :android:clean verifyK2Contract verifyIsolatedConsumers --no-daemon --max-workers=2 --no-build-cache --no-watch-fs --console=plain，exit 0；API 17项、engine 61项、隔离Android 4项失败／错误／跳过均0，隔离Java编译、jdeps仅java.base、AAR、本地staging POM/metadata及无CLI/source boundary通过。随后增加proc真实快照和内嵌负例，以同一真实输入环境运行 ./gradlew :engine:test --rerun-tasks --no-daemon --max-workers=2 --no-build-cache --no-watch-fs --console=plain，exit 0，engine最终64项失败／错误／跳过均0。

真实报告（库版本0.1.0-SNAPSHOT，测试请求键见SymbolProviderTest）分别为：GKI ELF（既有测试侧SHA-256 7569135032c26cf8035dfaf62993508610d7c996288b42f24bc54787072f357b）为ELF_VMLINUX/ELF/READY，_text=ffffffc080000000、init_task=ffffffc08202cac0、init_cred=ffffffc08203ed30，三者与独立nm -n一致；A301SO boot（既有SHA-256 5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027）为ANDROID_BOOT/READY，相对_text的init_task=46412800、init_cred=46126472，与既存debug profile和另行运行的旧Rust解析器一致。5.15.119 SDK raw Image（既有SHA-256 a96d650611b72ec7e2b0b8bb3c2e4fc04e0fa670aaaadd419b763928b0383035）及其原始gzip（既有SHA-256 251891dabb9155fcd2dc5ffc01f96fc442414ed77b53f64e2e7d457bdcb7a374）均READY且相对偏移45686016/45401304；6.6.30 SDK gzip（SHA-256 a9dda2ae115395ea352bca2201294b4df0020a7f425cbfae879ee66a03a8f19f）READY且相对偏移34261696/34336048，分别与旧Rust的pre-6.4／6.4+恢复结果一致；旧Rust差分不是独立地址真值。Pixel_5 AVD /proc/kallsyms快照（204286行、9299349字节、SHA-256 31848417b865f8cea0569294205ec49d8496724d59e08d04632f0c5792d00616）返回PROC_KALLSYMS/SYMBOL_TEXT/REDACTED、provider NOT_APPLICABLE，两个runtime请求均Missing。上述摘要只存在测试／计划证据，不进入Java report。对应真实输入的provider终态除proc外均COMPLETED，请求事实均为Value；完整观测／来源／事实经公开report断言而非把构建成功代替行为。尚无同kernel的独立System.map、非零runtime快照或可确认absolute-percpu编码的真实Image，三项真实对拍NOT_RUN；synthetic percpu覆盖不能写成真实kernel支持。Central发布、GhostLock接入与设备攻击门仍属后续批。

作者自检又发现Symbol单probe的candidate预算原落入顶层Rejected，已按获批失败语义改为报告中的LIMIT_EXCEEDED/FAILED，清空该来源候选并由定点测试覆盖。最终使用上述八个真实输入环境变量再次执行 ./gradlew :api:clean :engine:clean :android:clean verifyK2Contract verifyIsolatedConsumers --no-daemon --max-workers=2 --no-build-cache --no-watch-fs --console=plain，exit 0；JUnit XML最终API 17项、engine 64项、隔离Android 4项失败／错误／跳过均0；隔离Java编译与本地staging metadata同门通过。真实Symbol报告的request、provider、来源、转换步骤、观测与事实在engine JUnit XML的system-out中以值而非对象地址记录。

**跨provider测试边界。** K4的BTF+Symbol合并只覆盖不同类型的fact键；现有BTF偏移和Symbol地址不能构造同一fact的跨provider异值，原获批`NOT_RUN`项继续留给出现同类型证据的K5。

### K5：ARM64 structured disassembly

**2026-11-22 真实调用盘点（Explore，尚未冻结公共合同）。** 下表只记录 GhostLock 当前有代码或目标参数的需求，不把旧 Rust 的 CLI、profile 默认值或插件 `spec` 方法链搬入库。Code provider 仍须由 caller 单独调用，符号／BTF 事实由 caller 显式提供。

| 调用需求 | GhostLock 当前证据 | Code 所需输入与可报告的中性事实 | 当前缺口 |
|---|---|---|---|
| 43499 `remove_waiter` 检查 | `tools/extract_rs/src/main.rs` 调用 `derive.rs::ensure_rtmutex_43499_unpatched`；旧实现扫描 `mrs xN, sp_el0` | Image 代码窗口、`remove_waiter` 符号起点和函数界；报告系统寄存器读取匹配与指令位置，是否接受该内核由 caller 判定 | 需以结构化 system-register operand 核对真实镜像；不能将文本 regex 或旧漏洞结论做库内硬编码 |
| 43499 select-stack 几何 | `derive.rs::derive_pselect_layout` 读多个函数中的 `bl`、`stp/sub sp`、`add sp`、`cmp`、内存写；同时依赖 `rt_mutex_waiter` BTF 字段和符号边界 | Image、函数／调用目标地址、BTF 字段值及 caller 给定阈值；报告调用边、frame/local/threshold 的有界指令证据，最终 route 几何由 caller 请求的类型化关系决定 | 旧函数混有 43499 常量 `route_nfds=320`、可行性判断和 profile 投影，不能整体移植到 generic engine |
| 43499 netfilter logger 槽 | `derive.rs::derive_nf_logger_registration` 用 `mov/ldr/adrp+add/add lsl/stlr/cmp/bl`，还读取 Image 数据字与 BTF enum/type | Image、`nf_log_register`/`nfnetlink_log_init` 等符号和 BTF 值；报告地址构造、索引和 store/call 证据 | 需明确代码证据与数据字读取的边界；不得在 Code 调用内隐式运行 BTF／Symbol provider |
| 43499 5.x multicast 几何与 TCP inline 探测 | `derive.rs::multicast_waiter_off` 读取两条函数链的 frame、`ip_setsockopt` 的 `mov/add`、`futex_wait_requeue_pi` 的 `add`；`tcp_zerocopy_receive_inlined` 查直接 `bl` | Image、符号边界和 caller 显式常量；报告 frame、栈局部与直接调用证据 | 旧 5.x 常量和 route 选择属于 GhostLock；5.10 无 BTF fixture 要分别覆盖真实可证明的代码证据 |
| 98260 timer/task/cred 分配 call-site | `avd_61_params.h` 与 `a301so_515_params.h` 固定三个静态 site 及 low21；`timer.c` 使用它们。两份现有设备门称这些值经 Image/BTF/kallsyms/disassembly 人工取证；PLZ110 debug profile另有 timer/copy_process 候选值且标 unverified | 目标是从 Image/ELF `.text`、符号 anchor 与指令位置报告可复核的 call-site 地址；low21 为 caller 可计算的派生值 | GhostLock 仓库当前没有从指令定位这三个 site 的可重放 extractor recipe；固定 header 值及设备日志可作为精确样本对拍，不能单独证明通用算法；先明确 call-site 的指令判据和函数窗口 |

旧 `tools/extract_rs/src/spec.rs` 的 `pc/imm/disp/reg/pcoff` 和 1–3 条指令匹配仅是未接入 GhostLock production consumer 的插件能力参考，不能据此宣称 43499／98260 recipe 已覆盖。Code-provider 子批之前须把上表中可复用的指令谓词、捕获、函数窗口与依赖事实定义为 Java object 请求，再决定首批实际支持哪些完整查询；98260 的三个 site 在定位判据和真实输入齐备前保持 `NOT_RUN`。本段仅为需求取证，不批准公共 Code API 或生产实现。

**K5-D 子批：仅建立结构化 AArch64 解码边界（设计已审、用户已批准并实施）。** 实施前基线是三模块没有 JNI DSO、decoder SPI 或 Code provider；§11.1 已选 Capstone 5.0.9。98260 call-site 定位规则尚不完整，故先验证 decoder 的平台与所有权边界，再设计公开 Code probe；本子批不增加 `ProbeSpec`、`CodeInput`、`AndroidCodeProvider` 或面向调用者的解码入口，现有 BTF/Symbol 调用与 Maven 坐标保持原合同。此拆分只改变 K5 的实施顺序，不把 K5 记为完成。

- `:engine` 增加仅供库内使用的 `Aarch64Decoder`/factory 与 immutable instruction/operand DTO；跨模块必须经既有 `internal.bridge` 的 `@InternalEngineApi` JVM 可见接缝，不能把 SPI 发布到 `:api` 或新增 caller SPI。DTO 表达指令 PC、项目归一化助记符、寄存器编号和 W/X/SP/ZR 区别、立即数、PC 相对目标、内存 base/index/displacement、pre/post/writeback、shift/extend、system register。归一化助记符采用 Capstone 5.0.9 最终公开 `cs_insn.id` 映射，例如 MOV alias 就是 `MOV`；不声称同时保留底层 ORR/MOVZ/MOVN encoding opcode，也不读取 vendor 私有 `MCInst`。本子批 mnemonic 映射白名单为 `MRS/BL/STP/SUB/ADD/CMP/ADRP/LDR/STR/STLR/MOV`；有效 `NOP` 刻意不映射，必须归 `OTHER` 且不带 operand。其它未映射的有效 id 同理；无效的 4 字节字给出 `UNDECODED`，两者都不能通过反汇编文本猜测。DTO 不携带 Capstone 枚举、native handle 或可变 buffer；generic engine 不 import Android/JNI/Capstone。
- `:android` 增项目私有 JNI adapter 与唯一 AArch64 DSO，静态链接 §11.1 锁定的 Capstone source，构建只产 `arm64-v8a`。adapter 每次打开独立 `cs_handle`、启用 detail、分配单个可复用 `cs_insn`；每次只解码一个对齐的 4-byte word，先复制成项目 DTO，再返回 Java/Kotlin。当前无 Code provider，adapter 仅由同模块测试直接调用；后继 provider 经显式 factory 参数接入 engine，不设置进程全局 decoder registry。
- 生命周期由单个 decoder instance 拥有：打开失败清理已分配资源；正常、异常或中断停止后，先释放 `cs_insn` 再 `cs_close`，重复 close 幂等；同一 handle 不并发使用或跨调用缓存。JNI frame 不保留全局引用／pinned array；输入与输出均为当前调用拥有的有界副本。单次 native decode 不可强行中断，线程中断在相邻固定 4-byte 步骤检查；hard hang 的进程隔离属 GhostLock 后继 consumer，不扩展库的公开异步 API。
- 影响文件限定为 `:engine` 的私有 decoder SPI/DTO及其单测、`:android` 的 Gradle/CMake/JNI adapter、vendored Capstone provenance/license/notice 和 Android native instrumentation、唯一计划及 build/source 边界检查。无 decoder 生产消费者前不修改 `:api`、现有 BTF/Symbol provider、GhostLock、CLI、发布版本或 Maven 上传逻辑；若构建验证必须触及根 Gradle，仅添加本 DSO 的可复现任务与依赖。
- 验收先以本段自写 A64 汇编向量和 Arm ISA 语义冻结 typed DTO 预期，再由 `:android` instrumentation 在真实 Android arm64-v8a 环境直接调用私有 adapter 做 load/decode parity；覆盖 MRS system-register、BL PC target、STP/SUB/ADD/CMP、ADRP+ADD、LDR/STR/STLR、MOV alias、register width/SP/ZR、memory addressing 与 shift/extend。负向覆盖缺 ABI／wrong arch 的内部初始化失败、未对齐 PC、无效字、JNI 异常、native allocation failure、取消、提前返回、重复 close、跨线程使用、独立 handle 并发及长循环分配有界；`int` 入参已排除非 4 字节，截断来源留给后继 Code provider 验收。AAR 内 DSO、Capstone 原版 `LICENSE.TXT`／notice、provenance lock 均须核对。隔离 Android consumer 在无公开 Code 入口的本子批只验证 staging 坐标、AAR 内容和现有 BTF/Symbol 行为，不声称已通过 consumer 原生解码；该项留待 Code provider 子批。测试只证明 decoder 与包装，不把任一 43499/98260 完整 recipe、K5 Code provider、Maven Central release 或 GhostLock 设备支持记为 PASS。具体命令和计数在实施批记录。

**K5-D 唯一内部合同。** `Aarch64DecoderFactory.open()`返回 `Ready(Aarch64Decoder)` 或 `Failed(DecoderFailure)`；成功实例固定在创建它的线程使用。`decodeOne(int encodedWordLe, long pcBits)`接收恰好一个 A64 32-bit little-endian 指令字（例如字节 `02 00 00 94` 传 `0x94000002`）和无符号 64-bit PC bits；`pcBits`须 4-byte 对齐。`int` 已固定长度，源端不足 4 字节属于后继 Code provider 的 `SOURCE_CORRUPT`，不进入 decoder。返回 `Decoded(Instruction)`、`Undecoded` 或 `Failed(DecoderFailure)`；无效编码是 `Undecoded`，已解码但未归一化的指令是 `Decoded(OTHER, empty operands)`，绝不把 native 初始化／状态／映射故障伪装成这两者。`Instruction.pc`原样保存无符号 PC bits，固定长度 4；立即数为解码后的有符号 `long` 语义值，不声称携带原始 encoding field width，后继 capture 若需截断／符号扩展须显式指定位宽。PC 相对目标依 A64 指令语义计算（`BL`相对当前 PC，`ADRP`相对当前 4KiB 页），无符号加减越界为 `ADDRESS_OVERFLOW`，不绕回零。内存位移为有符号字节数，pre/post 与 writeback 分别保留；寄存器角色区分普通31号、SP 与 ZR，不能仅以裸编号表示。

| 内部阶段 | 失败／终态合同 |
|---|---|
| `open` | 缺 DSO／错 ABI 为 `NATIVE_UNAVAILABLE`；Capstone 版本不符为 `VERSION_MISMATCH`；`cs_open`/detail option/`cs_malloc` 失败分别为 `OPEN_FAILED`/`OPTION_FAILED`/`ALLOCATION_FAILED`。任何半开资源在返回 `Failed` 前释放。 |
| `decodeOne` | 未对齐 PC 为 `INVALID_PC`；无符号目标溢出为 `ADDRESS_OVERFLOW`；native/JNI 内部错误为 `DECODE_FAILED`；跨线程为 `THREAD_VIOLATION`；关闭后为 `CLOSED`。这些均为 `Failed`，不返回半条 instruction。 |
| `close` | 创建线程上正常关闭后为 `CLOSED`；同线程重复 close 无副作用；释放失败为具名 `CLEANUP_FAILED`，后继 provider 将其映射到现有顶层 `FailureStage.CLEANUP`，本子批不新增公共失败枚举。 |

此内部合同以 `:engine` fake factory 测试和 `:android` adapter instrumentation 对同一组 word/PC/预期 DTO 运行；adapter 不自行定义另一套期望。Android Gradle 固定本机可用的 NDK `30.0.16248370`、CMake `3.22.1`、`arm64-v8a` ABI filter 和 §11.1 Capstone/CMake 选项；源码来源锁与 native artifact 检查属于同一 Gradle 任务图。

**K5-D 最小独立向量（全部 PC=`0x1000`，除注明外）。** 字节由本项目自写的 A64 汇编行经 Android NDK 30.0.16248370 Clang 21.0.0 组装，再由同版 LLVM objdump 21.0.0 对拍；指令语义按 Arm 官方 [A64 ISA instruction reference DDI0602](https://developer.arm.com/documentation/ddi0602/2026-03) 与 [Armv8-A Instruction Set Architecture, issue 1.1](https://developer.arm.com/-/media/Arm%20Developer%20Community/PDF/Learn%20the%20Architecture/Armv8-A%20Instruction%20Set%20Architecture.pdf) 独立填写。测试固化下列 word/PC/归一化字段；实施时将这些自写汇编行、expected DTO 与字节表作为同一个项目原创 fixture 入库，NDK 版本由 Gradle 固定，预期不得由 Capstone 运行结果生成。不复制外部 corpus 或 Arm 文本，因而没有第三方 fixture digest／再分发许可；项目自写 fixture 随 Apache-2.0 发布。旧 Rust/yaxpeax 仅对它实际输出的指令位置／文本含义做辅助差分，不充当完整 typed DTO 真值。

| 指令字 | 必须核对的归一化字段 |
|---|---|
| `d5384100` | `MRS X0, SYS(SP_EL0)` |
| `94000002` | `BL target=0x1008`；高位 PC=`0xffffffc000001000` 时 target=`0xffffffc000001008`；PC=`0xfffffffffffffffc` 时 `ADDRESS_OVERFLOW` |
| `a9be7bfd` / `d10103ff` | `STP X29,X30,[SP,-32] pre,writeback` / `SUB SP,SP,64` |
| `910083e0` / `f100041f` | `ADD X0,SP,32` / `CMP X0,1`（公开 alias） |
| `90000000` / `91048c00` | PC=`0x1ffc` 时 `ADRP X0,targetPage=0x1000` / `ADD X0,X0,0x123` |
| `f9400420` / `f9000420` / `c89ffc20` | `LDR X0,[X1,+8]` / `STR X0,[X1,+8]` / `STLR X0,[X1]` |
| `aa0103e0` / `2a1f03e0` | `MOV X0,X1` / `MOV W0,WZR`，均按 Capstone 最终公开 alias id 归一化 |
| `b94007e0` / `f8408420` / `f81f8c20` | `LDR W0,[SP,+4]` / `LDR X0,[X1],+8 post,writeback` / `STR X0,[X1,-8] pre,writeback` |
| `8b021020` / `8b224820` / `8b820c20` | `ADD X0,X1,X2 LSL#4` / `ADD X0,X1,W2 UXTW#2` / `ADD X0,X1,X2 ASR#3` |
| `d503201f` | 有效 `NOP`，因不在本批 mnemonic 映射白名单，必须为 `Decoded(OTHER, empty operands)`；同批负向检查映射表确实不含 `NOP` |
| `ffffffff` | `Undecoded`；与 `OTHER` 和 native `Failed` 分开 |

**K5-D 设计审查与关闭（2026-11-22）。** 非作者只读 critic 首轮提出 `KSE-K5D-SEAM-01`（内部合同／Capstone alias 边界）、`KSE-K5D-ORACLE-02`（typed DTO 独立预期）两个阻断；按原条件补入上述合同、alias 裁定、自写向量和 §11.1／§11.2 验收修订后，同岗定点复审确认两项 `CLOSED`。另有 `KSE-K5D-OTHER-03` 重要项要求给有效但未映射的指令加入可证伪向量；Lead 按 critic 原定机械关闭条件核对：NDK Clang/LLVM 对 `d503201f` 独立组装／反汇编为 `NOP`，本批映射白名单明确排除 `NOP`，本段矩阵要求同一 engine/Android corpus 断言 `Decoded(OTHER, empty operands)` 和映射表负向项，故该项 `CLOSED`。现行设计阻断0／重要0／建议0，可进入仅 K5-D 的用户批准 gate；实现、真实 Android arm64 验证、公开 Code provider 和 GhostLock 集成均未由本审查证明。

**K5-D 实施与适用门（2026-11-22）。** 用户在审查后回复“批准”，仅授权本子批。`:engine` 已增加同版本内部 `Aarch64Decoder`/不可变 DTO；`:android` 已增加包内 adapter、唯一 `arm64-v8a` JNI DSO 和静态 Capstone 5.0.9。原版 source archive 的 SHA-256 为 `0619da31af08152600af95c481527ef6d756c0a8404fca7544a4fdf6dfc2c0f9`，原版 `LICENSE.TXT` 为 `65e9ed46a59976eda8f5bd1ea79a680dea38dd299c760bc9a8d87a764ef5029b`，tag peeled commit 与两者由 Gradle provenance lock 校验；AAR 内容门确认仅有一个 arm64 DSO，许可证字节与源相同且含 notice。`llvm-readelf -d` 对 DSO 只见系统 `libm/libdl/libc` 依赖，没有独立 `libcapstone.so`。JNI 私有 open 协议独立传状态和指针，避免 Android 高位指针被当成负数错误码；Capstone `MRS SP_EL0` 实际 operand 类型及 extended register 的 shift/extend 归一化已用设备向量纠正。故障注入只经包内测试入口，生产调用固定零阶段，不进入公共 API。

同批 `./gradlew verifyK2Contract verifyIsolatedConsumers :android:verifyAndroidNativeAar :android:connectedDebugAndroidTest :android:testDebugUnitTest :engine:test --no-daemon --max-workers=2 --no-build-cache --no-watch-fs --console=plain` 在 `ANDROID_SERIAL=emulator-5554` 下 exit 0；Pixel_5 AVD 的 `ro.product.cpu.abi=arm64-v8a`。XML 计数：API 17项、engine 66项（其中8项旧真实样本因本轮未注入fixture而跳过）、Android host 1项、隔离Android consumer 4项、AVD instrumentation 5项；失败/错误均0，AVD 5项跳过0。22条项目原创word/PC向量在AVD逐条核对完整 typed operand；设备测试另覆盖无效PC/目标越界、线程所有权/中断/重复关闭、两线程独立句柄各1万次、半开故障清理、JNI普通异常和 OOME 映射。`verifyPublicationMetadata` 和 Java/Android 固定坐标隔离消费均通过；Javadoc 后续定点门确认内部 bridge 未进入 engine API docs。此结论只覆盖内部 decoder 与 Android AVD，不构成公开 Code provider、43499/98260 recipe、真实物理设备、正式 Maven Central release 或 GhostLock 集成通过。不同 ABI 的真实 Android 运行与 native hard-hang 进程隔离未执行，分别留后继 consumer/平台门。

**K5-C1 修订设计（2026-11-22；独立复审、用户批准并实施）。** 首批只提供 raw AArch64 little-endian Image 的 `MRS X0..X30, SP_EL0` 窗口查询，作为 43499 `remove_waiter` 的中性证据。直接 `BL`、boot/压缩 Image、ELF、其它 43499 几何及 98260 call-site 留后批；K5-D 内部 decoder 不变。

**Java 调用合同。** `AndroidCodeProvider implements KernelEvidenceProvider<CodeInput>`；本批 `CodeInput` 只有 `Arm64Image(ArtifactSource source, UInt64 textImageOffset)`。后者是 caller 声明的 raw Image 中 `_text` 字节偏移，库不从 Symbol 报告推断它。`textImageOffset` 必须4-byte对齐，未对齐在读取来源前按 `REQUEST_VALIDATION` 拒绝。`CodeWindow(UInt64 start, UInt64 end)` 使用 `TEXT_RELATIVE` 半开字节区间：非空、4-byte 对齐、长度4..8192；无 label、无自定义寄存器条件。唯一 probe 为 `ProbeSpec.CodeSpEl0Read(CodeWindow)`，只匹配 decoder DTO 的 MRS、目的寄存器 X0..X30、系统寄存器 SP_EL0，排除 W/SP/XZR/OTHER。record 的 equality/hashCode 由所有语义字段决定；同一 fact 内重复 probe 为 `Rejected(REQUEST_VALIDATION)`，不同 fact 中的同一 probe 可共用一次扫描，但每个 `(factKey,probe)` 都要各自产生完整 Candidate/Unavailable/Failed observation，且这些事实不互相增加 verification 的独立来源数。probe 必须配 `FlagType`。单请求最多64个 Code probe、实际解码总量最多1 MiB、每 probe 最多64个命中，所有 `(factKey,probe)` observation 合计最多256条 support（沿用 `maxEvidenceDependencies`）；扫描可共享但报告预算按实际展开数量计。上述各项的0/1/MAX/MAX+1 必测。

映射公式为 `imageByteOffset = textImageOffset + textRelativePc`，逐次检查无符号加法不回绕，`textImageOffset + end <= imageSize`；映射越界是 `Rejected(INPUT_ACQUISITION, code.mapping_out_of_range)`。GhostLock 可从 Symbol report 取得 `remove_waiter` 的 `TEXT_RELATIVE` start，但必须自行提供可信 end（例如其掌握的下一个函数边界）和 `textImageOffset`。缺任一值就不请求 Code；`start+8192` 不能冒充函数结束。调用形状为 `codeProvider.extract(requestWith(new CodeSpEl0Read(new CodeWindow(start,end))), new CodeInput.Arm64Image(imageSource,textImageOffset))`；实际代码仍用现有 `FactRequirement`/`ExtractionRequestSet` 组装 request。返回 false 只证明完整声明窗口内无匹配指令，不证明函数完整、内核已修复或漏洞状态。后批 TCP 的两个 handler 必须各用独立 fact，再由 GhostLock 明确做 OR，普通 merge 不做 OR。

**来源和 owner。** 本批只接受未压缩 raw Image；gzip、legacy LZ4、Android boot、ELF、未知格式均 `FORMAT_UNSUPPORTED`。沿现有 Image header 判据：至少64字节、offset56为 `ARMd`、LE offset16的 image_size 不在1..63、offset24 flags 的 bits4+ 为零、offset32/40/48保留字均零；flags bit0标记 BE 时拒绝为 `TARGET_MISMATCH`，不得传 LE decoder。image_size=0 使用 source size，非零时不得超过 source size。复用 `SourceKind.ARM64_IMAGE`、`DetectedFormat.ARM64_IMAGE`、`ProviderKind.ARM64_DISASSEMBLY`。每次调用拥有一个来源 lease 和一个 decoder handle，返回前按 decoder→lease 顺序关闭；无公开异步、轮询或隐式 Symbol/BTF 调用。

**报告与终态。** 完整扫描产生一个 `Candidate(FlagValue)`，location 是新增 `EvidenceLocation.CodeWindow(start,end,textImageOffset,TEXT_RELATIVE)`。true 的 supports 为1..64条、按无符号 PC 严格递增；false 的 supports 为空。每条 support 的 probe 与父 Candidate 完全相同、family=`CODE_ANALYSIS`、value=`UnsignedValue(word)` 且 word≤0xffffffff、location 为新增 `CodeInstruction(textRelativePc,imageByteOffset,4)`，PC 必须在窗口内，两个 offset 满足映射公式；merge 不重新调用 native decoder；只对本批 SP_EL0 使用 A64 固定编码作纯 Java 复核：`(word & 0xffffffe0) == 0xd5384100` 且低5位目的寄存器不为31。生产提取仍以 decoder typed DTO 匹配，不从渲染文本猜测。Code report 重建及 stateless merge 均验证这些不变量，含 false带支持、true无支持、乱序、重复、越窗、word溢出、probe不符；伪造报告为 typed `RECONCILIATION` 失败。Code source 白名单为 `READY/FORMAT_UNSUPPORTED/EMPTY/READ_FAILED/DENIED/SOURCE_CORRUPT/TARGET_MISMATCH/LIMIT_EXCEEDED`：完整扫描为 `READY + COMPLETED + Candidate`；不支持格式、空来源、读取失败或拒读为 `NOT_APPLICABLE + Unavailable`；无效 word/格式损坏、BE target mismatch 或超预算为 hard `FAILED + Failed`，清空本次所有 Candidate；不能返回未扫完的 false。有效 OTHER 继续扫描。decoder open/DSO失败为顶层 `Failed(NATIVE_INITIALIZATION)`，decode native失败为 `Failed(NATIVE_INTEGRITY)`，中断为 `Cancelled`；任何 decoder/lease close 失败优先成为顶层 `Failed(CLEANUP)`，不发布 partial report。两次 close 都失败时 decoder close 为公开主因；lease close 只作内部 suppressed cause，不进入 public object、日志或 partial report。无效 Java object 在构造或 `REQUEST_VALIDATION` 拒绝，不读来源。

**审查与验收。** 首轮独立审查的 `KSE-K5C1-WINDOW-01`、`CONTRACT-02`、`SOURCE-03`、`REPORT-04` 四项阻断由本修订逐项回应，并已由同岗按原条件定点复审关闭，结论见下文。合成门覆盖正/负/多命中、XZR/SP/W、OTHER、invalid word、映射/预算边界、读取/解码/关闭/取消及报告重建负例；Android AVD 与隔离 Maven Android consumer 必须实际调用公开 provider。真实 5.10 no-BTF Image 对拍仅在取得可信 end 与映射后执行，缺输入记 NOT_RUN。本批不证明其它来源、BL、98260、物理设备、GhostLock projector 或攻击成功。纯设计修订不跑产品门；生产代码需复审阻断清零和用户明确批准。

**K5-C1 定点复审结论（2026-11-22）。** 同一非作者只读 critic 对首轮四项阻断逐项复审：`KSE-K5C1-WINDOW-01`、`CONTRACT-02`、`SOURCE-03`、`REPORT-04` 均 CLOSED；最终阻断0／重要0／建议0，可进入 K5-C1 用户批准 gate。该结论仅针对上文收窄后的 raw Image + SP_EL0 设计；不授权公开 API 生产实现，也不证明真实 Image、AVD、GhostLock 或 Maven 发布行为。

**K5-C1 实施与本地验收（2026-11-22）。** 用户看到精确 Java 调用、设计范围和复审结论后回复“批准”，授权本子批生产实现。`:api` 增 `CodeInput.Arm64Image`、`CodeWindow`、`ProbeSpec.CodeSpEl0Read` 与 Code 证据位置；`:engine` 增 raw Image 读取、窗口映射、有界扫描、typed MRS 匹配和 Code 报告重建检查；`:android` 增 `AndroidCodeProvider` 和私有 decoder factory。共享 `ExtractionRequestSet` 可同时含 Symbol/BTF probe，Code 调用只执行自身 probe；同一 Code probe 跨 fact 共用扫描但各自产生观察。README、目标 Mermaid、source boundary 与隔离 Maven Android 消费者已同步。

本地 `ANDROID_SERIAL=emulator-5554 ./gradlew verifyK2Contract verifyIsolatedConsumers :android:verifyAndroidNativeAar :android:connectedDebugAndroidTest --no-daemon --max-workers=2 --no-build-cache --no-watch-fs --console=plain` exit 0。最终 JUnit XML：API 18 项、engine 79 项（8 项既有真实来源测试本轮未注入 fixture 而跳过）、Android host 1 项、Pixel_5 arm64-v8a AVD 6 项、隔离 Android consumer 5 项；失败／错误均 0，除上述 8 项外跳过 0。AVD 新测试经公开 provider 和真实 Capstone JNI 将自写 `MRS X0,SP_EL0` 返回为 true，检查命中 PC 和来源关闭；隔离 Android consumer 从本地 staging Maven 坐标实际调用公开 Code provider，宿主无 DSO 时得到 `NATIVE_INITIALIZATION`，没有把宿主失败说成原生解析成功。合成门覆盖正/负、多命中、XZR/W/SP 排除、OTHER、无效字、映射越界、BE 标记、65 个命中上限、跨 fact 扫描、native decode/close、来源 read/close、取消和伪造 word 的 merge 拒绝。执行中先后定位并清除仅位于 Gradle build 目录的重名生成文件；`clean` 与产品门分开调用以避免 Gradle 同任务图调度冲突。真实 5.10 no-BTF Image 的可信函数 end 与 `_text` 映射未齐，真实对拍 `NOT_RUN`；本批不宣称 GhostLock、物理设备或发布支持。未 commit/push，遵守本库 AGENTS §8。

**A301SO 43499 全字段对拍盘点（2026-11-22）。** 对 GhostLock 当前生产 5.15.189 profile 的54个赋值逐项分类；真实 boot.img SHA-256 `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027`，新增 `A301SoProfileParityTest` 经BTF转换和Symbol提取直接核对27个可查询值（15个task_struct成员、2个waiter成员、cred类型大小、9个Symbol地址），27/27相等；定向Gradle测试1项通过、0失败、0错误、0跳过。余27项尚无直接完整提取：7项是release/schema/kernel_major/recommend_shizuku/两个null物理值/fallback选择；3项是waiter_off、buffer_size、compact_waiter；2项是collisions及mm_struct_sz；14项是cred模板的caps_offset、usage、caps值/数量与ref槽位/指针值；1项是loggers数组槽地址。`cred.cap_inheritable`的BTF偏移40不等于profile `cred.caps_offset=48`，后者旧Rust从init_cred非零能力值选择；BTF `sizeof(mm_struct)=992`不等于profile `mm_struct_sz=1024`，后者为对象步长；`loggers`符号偏移45096272不等于profile槽地址45096280，旧Rust通过代码及BTF推导数组索引。三者均不能把原始BTF/符号值直接映射为profile值。此盘点不覆盖debug-only generator/execution/perf参数或98260独立实验header，也不证明本库能产出完整GhostLock配置、设备运行或产品支持。

**K5-C2 已实施：A301SO boot 到 Code（2026-11-26）。** 用户在确认下一步是 Code 后回复“好，做”。基线：公开 `CodeInput.Arm64Image` 只接受 raw Image，唯一 Code probe 是 `CodeSpEl0Read`。A301SO 的 boot v4 为 47,517,696 字节，kernel payload 在 4096，长度 47,512,064，为未压缩 ARM64 Image；Image header 声明 `image_size=48,168,960`，其中非文件驻留尾部不得被读取。旧 Symbol resolver 能解析 boot，但会整份复制到 byte array；Code 尚不能消费 boot。本批只增加 `CodeInput.AndroidBoot(ArtifactSource source, UInt64 textImageOffset)`，沿用 `AndroidCodeProvider.extract(request,input)`、`CodeReport.fact(key)`、SP_EL0 probe、阻塞终态和 caller 负责 `_text` 映射/跨 provider 合并的合同。调用者直接传自己声明的 boot 来源，不让 Code 隐式运行 Symbol 或 BTF，也不新增文件/CLI/异步入口。按 §0.3 现行裁定，显式公共转换只属于 BTF 路径；Code 的 AndroidBoot 是来源专用 typed input，Code 调用内拥有一次 lease 和容器核验，不增加 Code material/conversion API。

Code 调用拥有一个 boot lease 与唯一内部 descriptor/reader owner，并复用同一 boot v3/v4 header 判据：root 至少4096字节、magic=`ANDROID!`、version 为3或4、header_size 在1580..4096、`kernel_size>0` 且不超过 root size−4096；payloadOffset 固定4096。magic 不匹配、版本不支持或已识别的非 raw payload 为 `FORMAT_UNSUPPORTED`；magic 正确但 header/长度不合法为 `SOURCE_CORRUPT`；空 root 为 `EMPTY`；read/deny 沿 K5-C1 的 `READ_FAILED`/`DENIED`。raw ARM64 Image 至少64字节、offset56=`ARMd`、flags bits4+ 与保留字段按 K5-C1 判据、flags bit0 为 BE 时 `TARGET_MISMATCH`；非零 declared image_size 1..63 为 `SOURCE_CORRUPT`，0 表示使用完整 payload 长度，非零且超过 payload 长度不腐坏，只允许读取 `effectiveImageByteCount=min(declared,payloadLength)`，非零且小于 payload 长度则以 declared 为界。仅按需读取 Code 窗口，不复制整份未压缩 Image。`imageByteOffset=textImageOffset+textRelativePc` 相对 payload，以 effective 界校验；底层 boot read offset=`4096+imageByteOffset`，两步均 checked unsigned arithmetic。decoder 在 lease 前关闭。

READY 来源报告为 `SourceKind.ANDROID_BOOT`、`DetectedFormat.ANDROID_BOOT`，有且只有一个 `BOOT_KERNEL_SLICE(inputOffset=4096,inputLength=kernel_size,outputFormat=ARM64_IMAGE,outputByteCount=kernel_size)`；`sourceByteCount` 是 root boot 大小。boot 的候选 location 新增 `EvidenceLocation.BootCodeWindow(start,end,textImageOffset,effectiveImageByteCount,TEXT_RELATIVE)`，与现有 raw Image 的 `CodeWindow` 分开，记录本次读取后确认的有效边界。`CodeInstruction.imageByteOffset` 仍只存 payload-relative 值，boot absolute 只由 step.inputOffset 加该值 checked 推导，不新增第二坐标权威。公开报告构造和无状态 merge 共用校验：root size≥4096 且 step.inputOffset+step.inputLength≤root size、step.outputByteCount=step.inputLength、同一 source 的所有 BootCodeWindow.effectiveImageByteCount 全等且 0<effectiveImageByteCount≤step.outputByteCount、每个 location 的 `textImageOffset+end≤effectiveImageByteCount`、support 与窗口映射相等且不溢出。报告重建只核验对象内部一致性，不重读来源并声称能重新认证 header 的 declared image_size；真正的 `min(declared,payloadLength)` 由本次 provider 读取时验证。

AndroidBoot Code 的非 READY 来源统一 `conversionSteps=[]`，仅 READY 可以声明完成 `BOOT_KERNEL_SLICE`。`EMPTY` 为 `DetectedFormat.UNKNOWN`；magic 不匹配为 `FORMAT_UNSUPPORTED+UNKNOWN`；magic 已匹配但版本不支持、payload 为 gzip/LZ4/ELF 或其它非 raw 格式为 `FORMAT_UNSUPPORTED+ANDROID_BOOT`；已匹配但 header/长度或 raw Image 损坏为 `SOURCE_CORRUPT+ANDROID_BOOT`；BE 为 `TARGET_MISMATCH+ANDROID_BOOT`。打开／读取拒绝或失败为 `DENIED/READ_FAILED`，格式为 `UNKNOWN`（尚未识别）或 `ANDROID_BOOT`（已识别）；超既有解析预算 `LIMIT_EXCEEDED` 亦可在识别前后分别带 `UNKNOWN/ANDROID_BOOT`。上述状态只允许 `SourceKind.ANDROID_BOOT`；`SOURCE_CORRUPT/TARGET_MISMATCH/LIMIT_EXCEEDED` 对应 `ProviderTerminalState.FAILED` 和每个请求的 `ProviderObservation.Failed`，其余非 READY 状态对应 `NOT_APPLICABLE` 和 `Unavailable`。public validator 与 merge 共用这份白名单，拒绝失败来源夹带一步链、伪造候选或同源跨窗口 effective 不一致；负门覆盖这些组合。Code window 越界仍为 `Rejected(INPUT_ACQUISITION)`；native、取消和关闭沿 K5-C1 规则，任何部分扫描不交付成功。

本批文件范围：`:api` 的 `CodeInput` 与 Code 来源报告校验，`:engine` Code coordinator 和复用的内部 boot slice，`:android` 原 provider 必要分派，相关 contract/engine/Android/隔离消费者测试、README 与本计划 Mermaid；不动 GhostLock production、Symbol/BTF/StaticData 行为或发布坐标。验收覆盖合成 v3/v4、错误 header/size、非 raw payload、declared 大于/小于 payload、边界映射、命中/未命中、跨 fact 复用、中断/关闭和伪造转换报告；arm64 AVD 用真实 Capstone 识别合成 boot 指令；隔离 Maven Android consumer、JNI AAR 和本地 metadata 跑适用门。真实 A301SO 是本批必过门：以该 boot 的已登记 fingerprint `5f250c28ecee017fb956180a93a1fc6a22dedb6ecaaad7a6c0f513d3dc202027` 绑定输入，调用 Symbol provider 分别查询 `remove_waiter` 与按地址排序的下一函数边界 `rt_mutex_adjust_prio_chain`，期望 TEXT_RELATIVE start=`0x17773f0`、end=`0x1777904`；caller 对该 A301SO 镜像声明 `textImageOffset=0`，与现有真实 Static Data 对拍的映射一致。Code request 是 `CodeSpEl0Read(CodeWindow(0x17773f0,0x1777904))`，独立 raw-word 检查在该 Image 窗口发现恰一条 `MRS X20,SP_EL0`，PC=`0x1777430`、word=`0xd5384114`。公开 Code 结果须为 true、恰一条相应 support、READY Android boot source/一步转换，且与同一 payload 的 raw Image Code 查询同值；这项真实门未 PASS 就不能关闭 C2。这里的独立 word 检查只用于测试预期，生产 matcher 仍以 typed decoder DTO 为准。本批不宣称 `slide_loggers_0_1` 已求得，也不新建 whole-image 缓存、全局同核验证或 kernel-family 偏移。

```mermaid
flowchart LR
    BOOT[caller Android boot source] --> INPUT[CodeInput.AndroidBoot]
    INPUT --> SLICE[validated kernel payload slice]
    SLICE --> CODE[Code provider: CodeSpEl0Read]
    CODE --> REPORT[CodeReport candidates and source steps]
    REPORT --> CALLER[caller decides later merge]
```

**K5-C3 后继入口（2026-11-26 边界纠正，未实施）。** 用户要求库忠实返回从镜像、BTF、符号表和指令得到的原始事实，GhostLock 自行计算并写入 `slide_loggers_0_1`。旧 Rust 有两条路径：`derive_nf_logger_registration` 以 `loggers + NF_LOG_TYPE_ULOG * 8` 计算槽地址，并用 `nf_log_register`／`nfnetlink_log_init` 指令、`nfulnl_logger.type` 原始字和 BTF 核对；缺证时 `resolve_symbols` 预填 `loggers+0x10`，且旧入口允许该启发式值留下。A301SO 的 `loggers=45096272`、profile 槽位 `45096280`，差值8对应旧推导的枚举值1乘8，不是 Symbol provider 漏加8；旧 `+0x10` 不是此镜像的已证实槽位。新库的 Symbol report 只返回 `loggers` 等符号的原始地址，BTF report 只返回 `nf_logger.type` 成员偏移、类型大小和枚举原值，StaticData report 只返回镜像原始对象／成员值，Code report 只返回指定窗口内的原始机器字、指令地址、解码操作数和来源；均不返回名为 `slide_loggers_0_1` 的候选、不在 provider 或库内综合入口做 `+8`、`*8`、`+0x10` 或 GhostLock 配置投影。调用者可提供可信函数窗口供 Code 返回指令事实；GhostLock 自行分析注册函数的 logger 指针、type load、数组基址、`#4`／`#3` 索引移位、`STLR`、MAX 比较，以及 init 函数的唯一 `BL`、UNSPEC=0 和 logger 实参，并决定是否接受这些证据、计算 `loggers + enum * pointerWidth` 并映射为 profile 值；缺证、歧义或矛盾时不能把旧 Rust 的 `loggers+0x10` 冒充提取事实。C3 公共 probe／结果模型、失败语义、报告重建和真实指令向量仍须另行设计、独立审查并获实施批准；当前库仅有 C1/C2 的 SP_EL0 查询，尚无上述 Code 原始指令报告，也尚未产出此配置项。

**K5-C3 边界纠正复审。** 既有非作者只读 design-critic 对上述职责分界及旧 Rust 两条路径定点复审，冻结段落的 SHA-256=`ad524a79a865ff3ed3676b2615e5dda2f1b5a031e53077354c53aaf585f6db54`，结论阻断0／重要0；仅确认后继设计方向，不授权 C3 公共接口或生产实现，也不证明真实镜像、GhostLock 接入、发布和设备行为。

**SP_EL0 职责纠正（2026-11-26，后继目标，未实施）。** 用户确认 `remove_waiter` 是否读取 `SP_EL0` 及其对43499适配的意义由 GhostLock 判定。旧 Rust `ensure_rtmutex_43499_unpatched` 在 `remove_waiter` 窗口找 `MRS xN, SP_EL0`，未找到时普通提取流程提前退出；这是一项 GhostLock 适配规则，不是库的原始内核值，更不构成漏洞或设备成功证明。已实现的 `CodeSpEl0Read`／`CodeReport.spEl0Read` 仍只返回指定窗口的布尔匹配与命中指令证据，C1/C2 的历史实现和验收记录保持真实，但该专用公开查询不是后继通用 Code 合同的目标。后继 Code 原始指令查询落地时，由它返回 caller 指定窗口内的机器字、指令地址、解码操作数和来源；现行 `SymbolReport.addressOf("remove_waiter")` 只给起点，不给可信终点；A301SO C2 测试另查具名下一函数 `rt_mutex_adjust_prio_chain` 才拼出窗口，不能推广为通用函数边界。后继迁移先设计中性的 Symbol 下一更大 TEXT_RELATIVE 符号边界能力：报告起点、最近更大地址、来源和重复／歧义状态；此地址只是可核对的扫描上界，不自动证明函数完整。GhostLock 用取得的边界构造 CodeWindow，并在自己的代码中判断是否存在 `MRS X0..X30, SP_EL0` 及是否接受该内核；缺边界、歧义、坐标不一致、end<=start或窗口不可覆盖时不得用固定8192字节补齐，也不能从窗口无命中推断已修复。旧查询的移除／迁移须待上述 Symbol 能力和原始 Code 查询都已实现、适用验证通过，再与隔离消费者和真实 A301SO 对拍同批完成，不允许先删掉唯一可用的 Code 入口。具体公共类型、来源/失败合同与窗口覆盖判据仍待独立设计审查和实施批准；目前不能标记“SP_EL0 已交给调用者的代码迁移完成”。

**SP_EL0 边界复审。** 非作者只读 critic 首轮提出 `KSE-SPRAW-WINDOW-01`：现行 SymbolReport 只有起点，不能冒充通用函数边界。上述定点修订与 MASTER-PLAN 同步后，同岗复审确认该阻断 CLOSED，最终阻断0／重要0；冻结正文 SHA-256=`ff1ebae8cef12abaf7b7985466c6db41885e140b9affeb36de9c79fe489ff962`。该结论仅关闭职责与输入来源方向，未授权新 Symbol/Code API 或旧查询迁移。

**K5-C3a Symbol 扫描上界旧设计（2026-11-26；用户指出 Symbol 能力不足，实施批准入口已撤回）。** 用户要求库按需返回原始内核事实，GhostLock 自行判定 SP_EL0、三路线及 profile 字段；以下只给 Symbol 最近更大可执行符号地址的设计虽经独立审查阻断清零，但用户在批准前指出 Symbol 功能不足，故不得作为实施入口。现行公开 `SymbolAddress` 只能按精确名字取地址；旧 Rust `kallsyms::find_function/find_data_symbol` 还做名字片段候选发现，`derive::relative_symbols/disassemble_symbol` 使用整张表的相邻地址（并非仅可执行记录），`main` 在 `_text` 缺失时曾尝试 `_head`。这些能力和语义差异须先按通用库边界重新盘点，区分原始符号发现／记录元数据／按地址邻近查询与 GhostLock 的 route/profile 决策，然后重写本批合同、验收并重新独立审查。当前计划正文的 C3a API、失败和门仅保留撤回设计的分析沿革，不授予生产实现；现行窄 `CodeSpEl0Read` 保留。通用 Code 指令报告仍是后继 C3b 的目标；PhysicalLayout、发布与 GhostLock production 不在这次设计修订范围。

```mermaid
flowchart LR
  Caller[GhostLock caller] -->|Symbol request: anchor name| Symbol[Symbol provider C3a planned]
  Symbol -->|start and nextStart with source| Caller
  Caller -->|future Code request after own coordinate check| Code[Code provider C3b deferred]
  Code -->|raw words and typed decoded instructions| Caller
  Caller -->|own route and profile rules| Profile[GhostLock profile candidate]
```

| 批次 | 公共 Java object 合同 | 真实 caller 用法和中性含义 |
| --- | --- | --- |
| C3a Symbol 上界 | `ProbeSpec.NextSymbolBoundary(String anchorName, AddressSpace.TEXT_RELATIVE)`、`FactValueType.SymbolBoundaryType`、`FactValue.SymbolBoundaryValue(UInt64 start, UInt64 nextStart, AddressSpace.TEXT_RELATIVE)`；`SymbolReport.nextSymbolBoundary(name)` 给 `ProbeLookup<SymbolBoundaryValue>`，`fact(key)` 同时保留候选视图。构造要求 unsigned `nextStart>start`，probe 只允许静态 TEXT_RELATIVE。 | GhostLock 请求 `remove_waiter` 或其它可执行符号名，得到唯一 anchor 的起点和同一符号表中最近的严格更大可执行符号地址。它是可核对的扫描上界，**不是函数大小或函数完整性的证明**；caller 负责核对它与 Code Image 为同核、同坐标，再决定是否构造 `CodeWindow`。 |
| C3b Code 原始窗口，后继待设计 | 目标是按需返回 caller 指定窗口中的原始机器字、地址和项目自有的 typed decoder 结果；不公开 Capstone 类型、native handle、异步会话或轮询。公开 DTO、流式交付方式、完整覆盖与资源合同均未冻结。 | GhostLock 自行解释 SP_EL0、TCP 内联及栈几何。C3a 的 Symbol 上界不能使“完整函数扫描”自动成立。 |

**C3a 逐来源的可接受记录。** `SystemMap` 与静态 `KallsymsText` 只取无 `[module]` 后缀、类型 `T/t/W/w`、raw 地址非零的记录；`AndroidBoot`／`Arm64Image` 的内嵌 kallsyms 同取 `T/t/W/w`，并排除 absolute 与 per-cpu 记录；ELF `Vmlinux` 只取普通已定义节中 `SHF_ALLOC|SHF_EXECINSTR` 均成立、`STT_FUNC` 或 `STT_NOTYPE`、raw 地址非零的 `.symtab` 记录，排除 `STT_OBJECT`、特殊节索引与重定位前对象。`_text` raw 地址必须是同表唯一非零值；它本身换算出的 TEXT_RELATIVE 0 合法，不能当 raw 零地址删掉。目标 anchor 必须满足该来源同一可接受谓词，且 raw 地址 unsigned 不小于 `_text`；在所有可接受记录中用 unsigned 比较选严格大于 anchor raw 地址的最小值，再对两者减同一个 `_text`。文本/内嵌/ELF 记录顺序不作假设；同一最小地址上的多个名字按 UTF-8 字节字典序、再按来源记录字节位置选一条确定性见证，不把同址别名判成地址冲突。此上界可能被函数内部局部标签截短，也可能因缺失符号过长，caller 不能把它认作函数完整性证明。

**C3a 证据与失败。** 每个候选的 `Candidate.location` 指向 anchor 记录；`supports` 固定先放 `_text` anchor、再放确定性选中的最近更大符号记录，两项均为 `EvidenceFamily.SYMBOL_TABLE`，携带原始静态地址、名字与来源位置；同一候选不得混入另一 source 的记录。公共 validator 检查 probe/value 型别、start/end 无符号顺序、`_text` 和 successor support 的形状、地址换算、source 范围与 `EvidenceLocation` 结构；重建只能校验报告内部一致性，**不能重读原表证明它真的最近**。同名 anchor 若有多个不同的可接受 raw 地址，分别求上界并各产一个候选，`ProbeLookup` 归约为 `Conflict`，source 仍 `READY` 且 provider 可为 `COMPLETED`；同址多记录只选来源位置最小的 anchor 作为该地址候选见证。若多地址中任一地址没有可接受的严格更大后继，本次 query 整体为单个 `Unavailable(symbol.boundary_incomplete)`，不输出部分候选或误选 first-success，其它独立 probe 仍照常返回。单个 anchor 无后继为 `Miss(symbol.boundary_no_successor)`；同名不存在为 `Miss(symbol.boundary_anchor_not_found)`，存在但 raw 0／绝对／percpu／非可执行则为 `Unavailable(symbol.boundary_anchor_unusable)`；无唯一 `_text` 为 `Unavailable(symbol.text_anchor_unavailable)`，运行时 proc 输入为 `Unavailable(symbol.boundary_runtime_space)`。open/read/denied 沿现有来源状态 `READ_FAILED`/`DENIED` 与 query `Unavailable`、provider `NOT_APPLICABLE`；坏表、表级 `SYMBOL_AMBIGUOUS` 或现有额度触发沿 `SOURCE_CORRUPT`/`SYMBOL_AMBIGUOUS`/`LIMIT_EXCEEDED` 与 query `Failed`、provider `FAILED`，不因单个名称多候选升级来源终态。不得以 8192 字节窗口或另一表的地址替代。解析器目前只保留 requested names；本批在同一 source lease 上先定位 anchor，再第二遍扫描找 unsigned 最小后继，只留必要见证，不把整张表永久存入报告。A301SO 真 boot 已用旧 Rust `symbols_near` 只读核对 `remove_waiter=0x17773f0`、最近后继 `rt_mutex_adjust_prio_chain=0x1777904`（差 `0x514`）；这一个 oracle 不外推其它函数边界。

**C3b 后继未知（原精确草案已撤回）。** 首轮非作者审查提出 `KSE-C3B-OUTPUT-01`（任意长度窗口一次性物化与已定流式容量目标冲突）、`KSE-C3B-DTO-02`（公开指令/操作数合同不完整）和 `KSE-C3B-COVERAGE-04`（严格递增不足以证明每个4字节位置都被覆盖）。原 `InstructionWindowValue(List<Aarch64Instruction>)`、只删 8192/64/1MiB 局部门及既定 C3b 逐文件范围均撤回，不能作为生产入口。后继必须重新设计同步、按需、资源有界的交付形状，逐项处理 Code 路径及公共对象图实际固定额度，冻结完整 DTO（含旧 pselect 依赖而内部尚缺的 `LDP/RET` 和 SP 恢复操作数）、源窗口首尾/每字连续/映射/未解码的可验证覆盖语义，以及中断、sink或报告失败与资源关闭的优先级；然后由同岗独立审查、取得用户明确批准。现行窄 SP_EL0 探针保留到后继通用能力真实验证并另批迁移。

**C3a 兼容、文件范围与 gate。** 新 probe 不改变既有 `SymbolAddress` 查询或 Code/BTF/StaticData 的输入、输出、失败语义；Symbol 仍由同一 `KernelEvidenceProvider<SymbolInput,SymbolReport>` 阻塞调用，来源 lease 在返回前关闭。本批沿用现行 Symbol parser/coordinator 的 eager 路径与固定容量门（包括文本、ELF、内嵌 kallsyms 的条目/字节上限和 artifact 上限）；二遍扫描只限制本次新增查询的额外工作状态，**不代表已经达到用户要求的无任意固定额度及流式处理目标**。后继 Symbol 容量迁移须移除这些任意固定门并验证正常 Linux kernel 规模，完成前 C3a 不作为满足最终容量要求的 release/use 验收依据，也不从 A301SO 单一样本外推通用规模。公共修改限于`:api` 的 `ProbeSpec`、`FactValueType`、`FactValue`、`SymbolReport`、request/report 校验与新增边界值测试；engine限于`SymbolExtractionCoordinator`、`SymbolEvidenceProvider`、`SymbolSourceData`、三个 Symbol 解析器及定向测试；Android 只补隔离消费者调用测试，另更新本计划、目标 Mermaid、README/API docs。不修改 GhostLock production、不新增 CLI、不改 Maven 坐标。适用门覆盖乱序记录、同名多地址全有后继时 `Conflict`、多地址部分无后继时整体 `Unavailable`、同查询另有独立 probe、同址别名、多个最近更大别名、无后继、raw 零／相对零、数据／函数／absolute／percpu、全零／runtime、跨坐标、open/read/denied、坏表/表级歧义/额度、报告伪造 support 和 A301SO 真值；还要用真实 6.1/6.6 SDK Image 检查 provider 的候选/来源状态，但不能作为生产 profile 对拍。隔离 Java/Android 消费者、公共 API surface 与本地发布元数据仍须通过。相同 gate 连续失败两次即停并定位，不能把旧测试输出或候选报告当成新门通过。C3a 的验收仅打开 C3b 重新设计入口，不等于批准或验收 C3b。

**K5-C3a 独立设计审查（2026-11-26）。** 非作者只读 critic 对本批提出 `KSE-C3A-BOUNDARY-03`（符号记录资格、候选与来源失败映射）及 `KSE-C3A-CAPACITY-05`（现行固定容量门不能冒充最终目标）；作者在上述原设计中定点修订，critic 以设计正文 SHA-256=`a6e34cb38f593e39060e7d6bbdd2b43bbafc41bfbbe3dac14630e9df03b86b07` 复审，均 CLOSED，结论为仅 C3a 可进入用户实施批准 gate，阻断0／重要0／建议0。原 C3b 草案的 `KSE-C3B-OUTPUT-01`、`KSE-C3B-DTO-02`、`KSE-C3B-COVERAGE-04` 已撤回为后继未知，不随本批批准。此审查不证明实现、真实镜像通用性、GhostLock 集成或发布。

**K5-C2 设计审查（2026-11-26）。** 既有非作者只读 design-critic 首轮提出 `KSE-K5C2-AUTHORITY-01`、`SOURCE-02`、`A301-GATE-03` 三个阻断。作者定点修正：把显式公开转换限定为 BTF；补齐 A301SO declared 大于 payload 的有效长度、唯一 boot slice、Code 报告坐标/失败白名单及同源窗口一致性；真实 `remove_waiter` 指令设为必过门。critic 以修订版计划 SHA-256=`dfaa9da1a00934506258e04781066eb2871864937d604e6ff9a8333cfe940903` 定点复审，三项均 CLOSED，结论为可进入仅 K5-C2 的用户批准 gate，阻断0／重要0／建议0。这项审查发生在用户随后明确批准实施和生产验证之前；它本身不构成实现、真实镜像、AVD或发布证据。

**K5-C2 实施与验收（2026-11-26）。** 用户在上述设计审查阻断清零后明确回复“批准”，授权仅本批。`:api` 新增 `CodeInput.AndroidBoot` 和 `EvidenceLocation.BootCodeWindow`，报告构造/无状态 merge 共用 Code source、conversion、effective 长度与 support 的校验；`:engine` Code provider 用 boot v3/v4 header 取得 kernel payload 切片，按需读取 CodeWindow，不复制整个 raw Image；`:android` recognizer 对两种 CodeInput 均能取得共享来源身份，已有公开 Code provider 继续同步调用。README、隔离消费者、目标 Mermaid 同步。A301SO 的真实 boot SHA-256 由既有 parity 测试及本批输入记录绑定；Symbol provider 查询 `remove_waiter=0x17773f0`、下一函数 `rt_mutex_adjust_prio_chain=0x1777904`，Code provider 用 `textImageOffset=0` 取 `0x17773f0..0x1777904`，返回 true，唯一 support 在 `0x1777430`，word=`0xd5384114`，来源 READY、boot payload offset=4096。本机测试中的 Code decoder 为 typed fake，仅验证真实 boot 读取、来源与报告；Android arm64 AVD 则用真实 Capstone/JNI 对合成 boot payload 验证相同公开入口。两层证据不得互相冒充：尚未把完整 47MB A301SO boot 传入 AVD 用真实 native 解码。

最终适用门以 `KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`、`ANDROID_SERIAL=emulator-5554` 运行 `./gradlew -I engine/build/k5c2-verify.init.gradle -Pkotlin.compiler.execution.strategy=in-process :api:test :engine:test :android:testDebugUnitTest :android:connectedDebugAndroidTest :android:verifyAndroidNativeAar verifyIsolatedConsumers verifyPublicationMetadata --no-daemon --max-workers=1 --no-build-cache --no-configuration-cache --no-watch-fs --console=plain`，exit 0；API 31、engine 92（6项既有无关样本跳过，A301SO Code 未跳过）、Android host 23、AVD 7、隔离 Android consumer 6，均失败/错误0，其余跳过0；隔离 Java consumer、native AAR 与本地发布 metadata 均通过。临时 init 规则排除工作树已有的同名 `StaticDataExtractionCoordinator 2.kt`，并只清除 `build/` 中遗留的带编号无效生成副本；不修改该源码副本。原始无排除规则的 engine build 仍不能据此标 PASS，该工作树缺陷须独立处理；本批测试明确是使用暂时 init 规则的通过结果，规则文件已在测试后移除。正式 Maven 上传、GhostLock integration、完整 43499 `slide_loggers_0_1` 推导与设备 exploit 门仍 `NOT_RUN`。本批未 commit/push。

- 来源为Android boot、raw Image或确证有可用`.text`的ELF `vmlinux`，由Code provider的不同输入类型明确区分；symbol anchor如需参与定位，由caller显式提供已取得的类型化结果，不在Code调用内隐式运行Symbol provider。具体输入对象按43499/98260 recipe inventory定型。
- K5-D 先按上表已确认的 opcode/operand 需求实现并验证 `Aarch64Decoder` SPI/immutable DTO 与 Capstone 5.0.9 AArch64-only 窄 JNI adapter；公开 Code provider 及其 pattern/capture 合同必须等 43499／98260 的实际 recipe inventory 与缺口收敛后另批冻结。generic engine/provider 不 import adapter、JNI 或 Capstone 类型。
- 按 §11.1 固定 tag/commit/archive digest 与 CMake options，构建 Android arm64-v8a。验证缺 ABI、wrong arch、native load 与 license/notice 失败语义。
- 每增加一个 opcode family，先按官方 A64 ISA 自写 word/PC/expected DTO 向量，再映射 typed DTO；旧 Rust 仅对其实际覆盖字段辅助差分。normalized parity 覆盖 register id/width、SP/ZR、immediate、PC-relative target、memory base/index/displacement、pre/post/writeback、shift/extend、alias 与 system register；生产路径不比较 rendered text。
- lifecycle gate 覆盖 invalid/truncated input、JNI exception、取消、提前返回、重复 close、独立 handle 并发与长循环 native allocation/RSS 有界；同一 handle 禁止共享。
- 加 5.10 no-BTF 双 recipe fixture；不使用 rendered text regex、`opStr` fallback 或外部工具。§11.2 全部 K5 debt 未清零时，K5 不得置完成。

### K5-P：PhysicalLayout provider（后继专门批，精确合同待定）

本节保留历史研究与撤回记录；首发前的现行 PhysicalLayout 设计入口是 §0.5 F2。以下旧 P1 `PhysicalInput.Fdt` 不恢复为生产入口，F2 需独立设计、审查及批准。

- `kernel_phys_load`与`kernel_phys_offset`分别请求、分别报告；Android `vendor_boot`和旧版`boot`头、`xbl_config` FDT、UEFI内存表、`/proc/iomem`快照均为不同来源，不借BTF或“杂项”provider解析。旧Rust `--phys`的caller显式值若要进库报告，另用类型化Java输入标明其声明性质，不伪装成从镜像解析。只有实际格式可证明的值才产相应解析candidate；尤其`vendor_boot.kernel_addr`不能单独推出DRAM基址。
- 若iomem或代码布局推导需要`_text/_stext`等符号anchor，caller显式传入先前结果，报告保留依赖；本provider不隐式运行Symbol，也不从宿主`/proc`读取。真实来源样本、请求键、坐标类型、输入变体及失败矩阵在本批另行设计和审查。
- GhostLock 43499 profile含两个physical字段；K7若要把它们作为library已验证fact进入完整projector，须先通过本批相应来源验收。若GhostLock另有获批的caller-owned值和消费规则，K7须明确标明它们不来自本provider；不能因BTF报告成功而宣称physical字段已解析。

**K5-P1 原始 FDT 物理来源旧草案（2026-12-04；已撤回，禁止作为实施入口）。** 用户已纠正输入边界：Sony `.sin` 是应先经标准转换得到分区 IMG 的容器；raw FDT 切片也不能冒充 IMG。以下原始 FDT 入口、来源身份、坐标和验收设计仅留作历史研究，须根据真实 SIN→IMG 转换产物的内部格式重新设计 K5-P1 公共合同、重新完成作者自检、独立 critic 与用户实施批准。`PhysicalInput.Fdt` 和相关 enum/facade 当前均未实现，也未获实施授权。GhostLock `build/xbl-physical-probe/REPORT.md` 的 A301SO `25B1.sin`（SHA-256 `4ae7e6649d668773c411511af71c29224ec3d6184abb9bcab797c50053bc8ecb`）展开后第二个 FDT 在 bundle offset `0xb71d5c`，长度 `0xdc65`，SHA-256 `0cb1d77ded936cd1940a715a0a89b895751d8a47c5aae75c5aacc81fc0c58e98`，其 payload 含 `0xA8000000, 0x10000000, "Kernel"`；这只是旧探针的研究线索，尚非标准转换所得 IMG 的来源证据或可消费报告。

**旧草案的 SIN 结构取证与边界。** 只读检查展开字节在 `0x1020` 起观察到 0x50 间距的记录候选：每项前 8 字节可按 little-endian offset/size 解释，后续字节含 NUL 结尾名称；`xbl_config` 候选为 `[0xa3a000,0xb60b74)`，`xbl_ramdump` 为 `[0xb61000,0xb8e028)`。后续 `0x1390` 处另有非零 offset/size、名称为空的记录候选；现有证据未冻结整个 table 的终止边界、记录总数/几何是否普遍固定、未知/空名记录规则、全表正负识别判据及其它 Sony SIN 变体。字符串扫描或硬编码上述 offset 不足以作为解析合同。因此 P1 不接收 `.sin`，不枚举/验证 Sony table，不生成 `SONY_SIN_BOOTLOADER` 身份，不声称直接 SIN 支持；可先交付原始 FDT 材料路径。Sony bundle 识别、完整表几何与跨样本正负 corpus 留 K5-P 后继专门设计。原始 Qualcomm `xbl_config` FDT、独立 UEFI ELF、旧 boot/vendor_boot、iomem 和 caller 声明值也仍是不同后继来源。物理 load 与 offset 分开；P1 不产生 `kernel_phys_offset`。真实 `xbl_config` carved segment 无 FDT magic，旧 Rust `--xbl-config`/`--uefi` 尝试未给物理值；#798 `xbl_config.elf`/`uefi.elf` 是不同格式，不属于本批输入。

**旧草案公共合同、入口与文件范围（已撤回）。** `:api` 增加不可变 `PhysicalInput.Fdt(ArtifactSource)`、`FactQuery.KernelPhysicalLoad(key,verification)`、对应 `ProbeSpec.KernelPhysicalLoad`、`ProviderKind.PHYSICAL_LAYOUT`、`SourceKind.FLATTENED_DEVICE_TREE`、`DetectedFormat.FLATTENED_DEVICE_TREE`、`ProviderProbeCatalog` 唯一 owner/family 映射及必要的报告投影合同。值用现有 `FactValue.AddressValue(UInt64,AddressSpace.PHYSICAL)`，不引入 GhostLock profile 字段。公开 JVM facade 是 `KernelExtractors.physicalLayout()`，返回 `KernelEvidenceProvider<PhysicalInput>`；调用形状为 `KernelExtractors.physicalLayout().extract(analysisRequest, new PhysicalInput.Fdt(fdtArtifactSource))`，在调用线程完成并返回现有 `ExtractionOutcome<ProviderFactReport>`。Java 隔离 consumer 必须实际调用该 facade；Android 使用现有 ArtifactSource 适配能力调用相同 JVM API，不增加另一套 facade 或另行命名 API。`:engine` 仅新增原始 DTB/FDT parser、payload 行解析、协调和证据投影；相应 `:api/:engine/:android` 测试、隔离 Java/Android consumer 和未发布 0.x release note 同批更新。只允许为新 query/probe/source/value 做必要 adapter、validator、reconciler 闭包修改；不改 BTF/Symbol/Code/StaticData、GhostLock production、Maven identity 或 CLI。

```mermaid
flowchart LR
  C[Caller-selected raw FDT ArtifactSource] --> P[KernelExtractors physicalLayout JVM provider]
  P --> F[Validate FDT and exact payload MemoryMap]
  F --> R[Physical load candidate with FDT byte range]
  R --> M[Existing direct report and stateless merge]
  M --> G[Caller decides same-kernel association and profile value]
  S[Sony SIN extraction] -. separate later batch .-> C
```

**旧草案解析、坐标与终态（已撤回）。** 单次调用拥有唯一 source lease，流式/有界读取输入 FDT；严格校验 header、总长、struct/string 块、token、深度与 property 边界，再仅解析精确节点 `/sw/uefi/uefiplat` 的 `payload`，只在 `[MemoryMap]` 节内按完整行读取 64-bit base/size 和引号标签 `Kernel`。拒绝注释/节外/其它节点伪行；有效值要求 size>0 且 base+size 无溢出。地址按输入原值保留，不额外假定内核页大小或实施未由此格式证明的对齐筛选。每个 observation 的唯一位置域就是 caller 提供的原始 FDT 字节偏移，不含 SIN、gzip 或 bundle 坐标；report 不声称输入来自哪个固件分区。FDT 行重复且 base 相同归为同值证据，不抬高独立 family/recipe；多个不同 base 保留冲突候选，不能取首项。完整扫描无有效行是 READY+Miss；签名不是 FDT 为 FORMAT_UNSUPPORTED，已识别 FDT 损坏为 SOURCE_CORRUPT，I/O、cancel、close failure 遵循既有 typed failure/终态，失败无部分候选。source lease 由调用单一 owner 开/关；不建 scratch、缓存或读宿主 `/proc`。FDT 只是固件候选，不是设备运行证明，同核关联及 profile 消费由 caller 决定。

**旧草案验证与 gate（已撤回）。** 下列合成矩阵曾拟覆盖 FDT header/token/string/property 越界与损坏、错误节点/节、注释和伪行、无 Kernel、重复同值、冲突、u64 溢出、未对齐但语法有效地址原样保留、晚期损坏不得泄漏早期候选、read/close failure 和取消，并断言 source/probe/fact/outer terminal、原始 FDT 坐标和单 lease close。以独立切出的 A301SO DTB 作为公开 JVM consumer 的真实验收入口这一条已失效；新真实门必须以标准转换所得的分区 IMG 为输入，并由该 IMG 的内部格式和坐标决定。原始 FDT oracle 可继续用于只读对照，不充当 IMG 支持。此草案未经过独立 critic、用户实施批准或产品验证，状态为 `WITHDRAWN/NOT_RUN`。

### K6：Maven staging、isolated consumers 与首个 release

- repository 与发布集合中没有CLI。Java和Android样例只从staging Maven repository解析各自声明的坐标，并使用空白Gradle缓存验证。样例禁止project dependency、composite build或local substitution。Android样例须真实调用来源专用BTF转换、`AndroidBtfProvider.extract`及`AndroidKernelReports.merge`入口；K3-R后无公开`ReportVerifier`。
- 将 fingerprint `C69DF4389839222BDC89891D2431E67A03D11018` 的公钥分发到 Maven Central 支持的 keyserver，并从独立查询路径取回；不得上传私钥、口令或吊销证书。
- 验证 §3.1 的同版本原子发布集合、POM/metadata、sources/API docs、签名、Apache/Capstone notice、平台必需checksums 与空缓存 resolution；不新增publication-set或自建payload摘要清单。
- 首个 release 使用获批的 `0.x` version；release tag/commit/coordinates/bytes 一一对应，同版本不可覆盖。Maven Central release 完成仍只证明 library 可发布，不证明 GhostLock 已集成或任何 kernel supported。

### K7：GhostLock report-only consumer

- 前置：P-BACKEND-X-002/决策03 已获用户认可，GhostLock 已为真实 extractor consumer 批冻结 exact provider API、execution domain、files 和 gates。
- GhostLock只直接声明一个exact `kernel-symbol-extractor-android` Maven dependency并锁定其全部传递artifact identity；不得使用source/composite/local same-version substitution。
- accepted job固定完整`ExtractionRequestSet`与固定Maven version；只有report中的request、外层producer以及各个内层provider producer的coordinate/version都与accepted job相符，才进入GhostLock projector。跨来源同核、report来源与业务充分性由GhostLock按自己的输入和消费合同负责；stale／local／mismatched producer report fail-closed。
- 43499 request set/projector与98260 request set/header diff分别由GhostLock owner实现。若caller按自有格式保存report，GhostLock先按自己的格式合同验证真实性、版本和完整性，再重建自己的消费数据并检查accepted job，最后进入projector；库不定义、读取、签名或验证该格式，可以重建公开Java report交给merge，但库不认证该重建结果的原始来源。98260不改header/runtime。旧report+expectation+facade verifier路径由K3-R取代，GhostLock K7 实施前须同步其自身计划和真实consumer接口。
- Android service/process、ContentResolver/PFD、caller到`ArtifactSource`的转换、session/cancellation与caller-owned report artifact lifecycle归GhostLock preparation plane；library不直接接收PFD或写profile。

### K8：GhostLock product cutover

- 43499 schema-v3 profile round-trip、native loader、AVD 与对应真机 gate全部通过后，才允许单点把 production extraction authority切到固定 Maven release。
- 98260 仍 report-only，除非另批 profile/runtime migration 已批准并通过攻击关键路径真机门。
- cutover 后禁止运行时 fallback 到 Rust；caller判断的来源／report不匹配、conflict、producer版本不符或required fact未确认时保留旧 profile不变。

### K9：删除 GhostLock Rust legacy

- 查全 GhostLock repo、Gradle、release、文档、CI、package caller 为 0。
- 删除 `tools/extract_rs` 与 Cargo/build 接线；保留已迁移的 fixture expectations、来源指针、沿革与 Git 历史。
- GhostLock 最终 UML／README／introduction／architecture log 与本库 release docs分别按各自 owner 收口。

每批只做一类事；同批 gate 连续失败两次立即停止并回 debug，不继续下一个 provider。

### B-IDE-LOCK：取消依赖锁（2026-11-26 用户裁定；已实施）

**基线与目标。** 根 `build.gradle.kts` 的 `subprojects.dependencyLocking { lockAllConfigurations(); lockMode=STRICT }` 将 IDEA 同步创建的 `:android:debugRuntimeClasspathCopy` 也纳入严格锁定，但 `android/gradle.lockfile` 不含该临时配置的锁状态，IDE 同步因而失败。用户明确要求取消锁，让 IDE 自由解析依赖；本批取代此前全配置严格锁定策略。目标是所有子项目均不启用 Gradle dependency locking，IDE 临时配置及普通 Gradle 配置都由现有版本声明与仓库正常解析。代价是传递依赖版本可随仓库解析结果变化；发布前仍须执行隔离消费者、POM/Gradle metadata、传递依赖图及签名/产物身份检查，release version 不可覆盖重发。

**控制流、文件范围与保留。** 从根 `build.gradle.kts` 删除 `LockMode` import 与唯一 `dependencyLocking` block；删除 `settings-gradle.lockfile`、`api/gradle.lockfile`、`engine/gradle.lockfile`、`android/gradle.lockfile`，避免仓库继续宣称锁状态。`settings.gradle.kts` 未启用锁定，样例亦无项目锁，故不改动。`gradle/libs.versions.toml` 固定直接插件/测试依赖版本、Maven 坐标、native provenance、build identity、发布 metadata 与 GhostLock consumer 边界保持现行合同；此前已删除的 `dependencyLockSha256` 不恢复。没有依赖锁缺失的失败分支；真正的依赖不可解析仍按 Gradle 原错误失败。不新增 IDE 专属配置或替代锁机制。

**验证。** 先用 IDEA 问题的构建入口或等价 IDE tooling sync 复现并检查 `debugRuntimeClasspathCopy` 可解析，再执行受影响的 Android/Java 构建与本地发布 metadata、隔离消费者门；逐项记录实际结果，不以普通 CLI 构建成功代替 IDE 同步成功。审查范围仅此构建策略差异，不触及 C3a/C3b 生产实现或已保留的 Maven release gate。此 L 级构建系统变更完成作者自检和独立 design-critic 后，使用用户本轮“取消锁”的明确实施授权。

**审查与实施证据。** 非作者只读 design-critic 对上述构建策略差异给出阻断0／重要0／建议1（IDE 同步须单独取证），确认可按用户本轮明确指令实施。根脚本唯一 `LockMode` import 和锁定 block 已移除，四个项目锁文件已删除，未修改版本目录、发布或生产解析代码。真实 IntelliJ IDEA 2026.3 日志中，本项目原先在 18:38:49 因 `debugRuntimeClasspathCopy` 缺锁而 sync failed；修改后 19:03:01 `onSuccess(RESOLVE_PROJECT:0)`，19:03:02 `onImportFinished` 且 sync finished（7.614 秒），可证明本次 IDE 项目同步已越过原错误。`./gradlew :android:dependencies --configuration debugRuntimeClasspath` exit 0；`:api:test` 62 项、失败／错误／跳过均0。完整 `:api:test :engine:test :android:testDebugUnitTest verifyPublicationMetadata verifyIsolatedConsumers` 命令 exit 1，停在工作树已有的 `StaticDataExtractionCoordinator 2.kt` 与原文件重名定义、旧 API 引用所致 `:engine:compileKotlin`，后续 Android 单测、publication metadata 与隔离 consumer 均未运行；不得把本次记作全门 PASS。此已有源码副本不属于取消锁批次，未改动。

## 14. 验证矩阵

### 14.1 Contract 与架构守卫（K3b-G当前实现；后继provider另批）

| 用例 | 预期 |
|---|---|
| Java API dump、隔离 Java/Android consumer | K3b-G验收时公开入口为四个来源专用阻塞BTF转换方法、`extractBtf`和报告`merge`；单provider report直接有facts，K3b-E再增加`vmlinux`方法。API dump负向断言§13 K3b-G「迁移与验收」列出的12个旧公开类型及5个旧verifier类型全部不存在，`CancellationReason.OPERATION_DEADLINE`、`FailureStage.IDENTITY`两个enum token不存在；不得只删除facade引用而让孤立类型留在JAR。caller事实键仍为String，无公开生成ID、来源摘要、CLI或平台类型。K3-R旧入口PASS不算本项通过 |
| fact key 0/1/128/129 UTF-8字节、unpaired surrogate、重复键、缺失或循环 derived reference、重复无意义 probe | typed request rejection/acceptance；key按Java String exact比较，不归一化；完整 request 对象而非 request ID 是 merge 对齐依据 |
| 任一 public null field/element、字符串或 list 0/1/MAX/MAX+1、unpaired surrogate、算术溢出 | exact typed constructor／acceptance结果；预算先于大分配或遍历 |
| 同一 caller key 取回 BTF offset 与 symbol address | `report.facts().get(key)` 返回对应 FactResult；Value携带policySatisfied，值类型、address space、offset base保持独立 |
| 同一次调用线程完成顺序变化 | 同一有序输入产生相同 source/observation/fact 结果；报告顺序由 caller 的输入与 merge 列表决定 |
| caller重建的不可变report、不同request、超限或错类型观测 | 合法Java report可merge；请求/对象边界不合则typed拒绝，候选值类型或约束错误形成`FactResult.Invalid`；合并从观测重算facts，不检查来源同核或内容身份 |
| 把 report 转成自有格式再重建／篡改 | caller 对其格式、真实性、版本和消费判据负责；library 无公开 verifier，不声称能认证原始 source bytes |
| source 中出现非法格式、范围、类型或 BTF target 字节序不符 | typed format/target failure；不因删除身份摘要而接受损坏数据 |
| report直接包含的request、外层或任一provider producer coordinate/version与accepted job不一致，或Maven POM/依赖图/签名不相容 | caller消费门／发布门拒绝；commit/tree state作为report中的构建元数据保留，只有caller另行固定其预期值时才作相等门；构建身份无manifest摘要，仍遵守平台checksum/signature要求 |
| `:engine` import Android/GhostLock/CVE/backend/profile/Capstone/JNI，或 public API 暴露平台/serializer 类型 | 架构／API surface gate 失败 |
| Java/Android 样例绕过 staging 坐标，或仓库出现 CLI artifact | isolated-consumer／no-CLI gate 失败 |
| 外部材料缺少来源／再分发授权进入发布物 | repository provenance gate 失败 |

### 14.2 来源状态与调用者身份边界

| 输入 | 预期 |
|---|---|
| boot 含 BTF+kallsyms | K3b-G后caller调用`btfFromAndroidBoot`并用`extractBtf`直接读取BTF事实；Symbol/Disassembly由其后继批各自调用，caller按需合并报告 |
| 5.10 boot 无 BTF | BTF准备状态 `BTF_ABSENT`；该次 provider 不适用，后续其它provider可独立调用 |
| `/proc/kallsyms` 快照地址全零或`ArtifactSource`明确报访问拒绝 | K4 Symbol调用分别保留`REDACTED`／`DENIED` typed状态，不伪造address candidate；caller负责取得快照，库不直接打开`/proc`路径。caller根本未取得并提交source时，库无法报告DENIED；普通I/O失败为`READ_FAILED` |
| 已识别的BTF表损坏 | K3b-G按BTF_CORRUPT保留来源失败并停止该次BTF provider候选，不把它与kallsyms状态合并成一类 |
| 标准转换后的分区 IMG、原始 FDT `payload` 研究线索、`vendor_boot`、旧boot头、`xbl_config`、UEFI内存表、`/proc/iomem`、caller显式物理值 | K5-P1 原 raw FDT 入口已撤回；待按标准 SIN→IMG 转换产物的真实内部格式重设计来源与解析合同。仅有`kernel_addr`或显式load值不填`kernel_phys_offset`，K3b-G BTF成功不算本项通过 |
| ELF `vmlinux`的`.BTF/.symtab/.text` | 分别属于BTF、Symbol、Code解析路径，只有实际存在且对应批次验收的节才可报告成功；不能以ELF容器识别替代各节解析 |
| OTA ZIP或`payload.bin` | caller先取得所需分区，再以该分区真实来源类别调用库；不向库传URL/容器充当boot来源 |
| 两个来源字节不同、状态不同或外观元数据相同 | caller提交的每份来源结果均按调用顺序保留；库不比较／哈希／去重／警告，也不声称同核 |
| 零长度来源 | 转换结果为EMPTY且声明长度为UInt64(0)，无BTF字节或伪造candidate；是否把该结果纳入提取由caller决定 |
| 非 ARM64 输入 | 选定 provider 按其能力给 unsupported；不影响 caller 独立调用其它provider |

### 14.3 Parser/provider

- BTF：type/member 0/1/多，nested/anonymous、bitfield、enum/enum64、endian、truncation、cycle、depth/MAX、overflow。
- K4 Symbol：`System.map`、显式文本、proc快照、ELF `.symtab`、boot/Image内嵌表分别以`SymbolInput`变体进入`AndroidSymbolProvider.extract`；unique/missing/duplicate、全零与单项redaction、static/runtime/TEXT_RELATIVE、absolute/relative/percpu、pre-6.4/6.4+、malformed/line limit/table boundary及BTF+Symbol merge按§13 K4验收。
- ARM64：anchor 0/1/多、pattern 0/1/多、occurrence 越界、width/sign、ADRP+ADD、load/store displacement、branch/literal、undecodable word、function boundary、scan 0/1/MAX/MAX+1。
- 每个 parser 必须有 malformed/fuzz/property corpus；任何输入不触发 unclassified exception、OOM 或越界读取。

### 14.4 单provider直接结果、来源转换、无状态合并与取消（K3b-G目标）

本节记录已实现并验收的K3b-G接口基线；K4-R把`extractBtf(request, materials)`映射为`AndroidBtfProvider.extract(request, materials)`，把原转换方法与`merge`拆到独立公开类。K4-T又取代下述第3、5项的公开报告形状：单provider直接返回对应`BtfReport`／`SymbolReport`／`CodeReport`，原始值由类型化getter读取；最终事实须调用`AndroidKernelReports.merge`并从`MergedReport.fact(key)`读取。下述第3、5项仅为K3b-G当时验收记录，不是现行API。其余多材料、失败作用域和报告行为仍保留；K4-S新增的Symbol状态白名单及跨族拒绝按§13 K4验收，不将本节的BTF-only report merge约束冒充K4最终合同。

1. 四个来源专用BTF转换方法各自在caller线程阻塞，最多打开一个source lease并在返回前关闭；`extractBtf`只处理转换所得BTF字节，不重开boot/raw/sysfs来源或运行Symbol/Disassembly。转换后的`BtfMaterial`不持有lease、线程、解析器索引或内部deadline。
2. 转换不为生成来源/Image/BTF摘要而读完整范围；允许为实际转换与格式判定读取必要字节，越界、坏格式、压缩格式未支持和预算超限有typed终态。普通raw BTF与sysfs快照同为`RAW_BTF`检测格式，但`SourceKind`分别来自其公开方法；无法从字节认证sysfs出身。
3. `ExtractionRequestSet`无request ID，`FactRequirement.key`唯一，derived reference通过同一键定位。`extractBtf`一次调用直接返回完整`KernelExtractionReport`，facts map含且仅含请求键并按请求顺序迭代；无须调用merge才能取单provider事实。
4. `BtfConversionOutcome.Completed`可带READY或非READY材料；非READY无`BtfData`，由caller决定是否加入`extractBtf`输入。一个provider调用内多个材料按输入顺序成为多个`SourceReport`；同样格式/长度/状态的材料不合并或去重。没有来源时caller不调用转换，不向库填`Unavailable`占位；业务必需性由caller判断。对`openRead/size/readFully/close`、中断和source合同违反逐项核§13失败表的outer outcome、UNKNOWN/已识别格式、null/已知byteCount与已完成步骤；`BtfData.copyOf`做0/1/128MiB/128MiB+1边界和不可变view检查。
5. `merge`接受caller所选的非空`KernelExtractionReport`列表，包括公开Java对象重建的有效报告，按提交顺序保留provider/source条目。它从来源观测重算请求事实，不信任输入预存的facts；检查完整request、BTF probe覆盖、每source/probe唯一终态族、SourceState↔观测、provider terminal重算、对象边界与总预算，结构矛盾typed拒绝；Candidate值类型/约束/依赖无效成为Invalid。不核验SourceKind↔DetectedFormat配对、source身份、producer是否相同或跨来源同核。重复同method/probe不增加独立票，异值为Conflict，缺失为Missing；K4/K5前重建的Symbol/Disassembly报告typed拒绝。
6. 同一fact有两个不同有效值时为Conflict；有效与类型/约束/依赖无效candidate并存时为Invalid，不丢弃坏票后返回Value。Miss/Unavailable/Failed观测不自动构成无效candidate。单BTF候选在`RequireIndependentFamilies(1)`下可为满足策略的Value，在minimum=2下仍可显示值但`policySatisfied=false`；重复提交BTF报告不能提高独立family数。
7. BTF材料READY与SOURCE_CORRUPT/FORMAT_UNSUPPORTED并列时保留来源状态；非READY材料无candidate，READY仍可查询。任一BTF表损坏、多表歧义、target不符或超限使本次provider为FAILED并清空该次全部candidate，逐source/probe保留Failed或Unavailable观测；无READY且无硬失败时返回Missing/NOT_APPLICABLE。BTF记录损坏、重复/坏边界及限额按typed失败测试。
8. 预中断、读取时中断和close failure均返回相应typed终态，无部分`BtfMaterial`/report，所有已打开lease按owner顺序关闭。库不启动deadline计时线程或按时间轮询；caller调度/超时，底层read须遵守其有界I/O与中断合同。内部线程若未来启用，返回前必须join。
9. K3-R曾以`prepareBtf→extract(BTF)→merge`对拍A301SO boot四字段；K3b-G须以`btfFromAndroidBoot→extractBtf`直接对拍相同oracle，并回归raw BTF、混合来源和GKI raw BTF/DWARF三字段。真实live节点、ELF容器经库解析、跨provider真实冲突及三条disasm recipe分别保持NOT_RUN直至其批次验证。
10. API surface、单源lease、copy/parse峰值内存与耗时、报告重建合并、相同输入决定性、同kind多次报告顺序、MAX/MAX+1预算及隔离Maven Java/Android消费者为适用门；测试侧可记录输入SHA作外部证据，Java report和构建身份对象不增加内容摘要。

### 14.5 Reconciliation

| candidate 集合 | 结果 |
|---|---|
| BTF offset 与 independent disasm offset 一致 | `Value(value, CROSS_METHOD, policySatisfied)` |
| 两个不同 disasm probe recipe 一致、无 BTF | `Value(value, SAME_METHOD, policySatisfied)` |
| 单 candidate | `Value(value, SINGLE_SOURCE, policySatisfied)`；policySatisfied按request策略可为false |
| 两个有效值不同 | `Conflict(values)` |
| 两个一致、第三个不同 | 仍 `Conflict(values)`，禁止多数票 |
| 零 candidate | `Missing` |
| 任一candidate类型／约束／依赖无效，即使另有有效值 | `Invalid(reasonCodes)`优先于Value/Conflict；Miss/Unavailable/Failed不算无效candidate |
| dependent candidate 使用 symbol anchor | 对 anchor 自身不计成独立方法；derived结果按request的键引用与checked arithmetic计算 |

### 14.6 GhostLock backend/profile（K7/K8，library release 的后继门）

- 43499 required PROFILE parameter ↔ request fact ↔ native manifest destination 三向覆盖。
- 43499 不再使用 kernel-family default；旧 Rust 只对已知正确样本 differential。
- 98260 以 AVD 6.1 与 A301SO 5.15 逐字段对 header，runtime-only fact 不出现在静态输出。
- 只有满足 backend policy 的 facts 能进 draft；required `SingleSource/Missing/Conflict/Invalid` 不发布；顶层 `Cancelled` 没有 report，因此不可能进入 projector。
- schema必须为3；unknown/stale key拒绝；diagnostics是否进入GhostLock profile由其既有schema决定；`LegacyProfileConverter`无新caller，library不定义profile wire。
- 同一已验证report object重复projection得到相同GhostLock-owned schema-3 canonical bytes。
- report中的完整request、外层producer以及每个内层provider producer的coordinate/version与accepted job或pinned Maven release不符均拒绝projection；来源是否同核由GhostLock的caller输入合同判定，local build report不冒充Maven release。库不在report中公开effective limits。

### 14.7 Android/library 与 GhostLock product 分层

- library Android gate：AAR从staging Maven resolve、`arm64-v8a` DSO/load、caller-owned source object／大文件/中断/mapping close、固定fixture的report与其登记预期structurally equal；library public API不接收PFD/URI，超时由caller调度且不作为库公开deadline门。
- GhostLock integration gate：Content URI/PFD到source object的caller-owned转换、caller/service death、rotation/rebind、URI revoke、caller-owned report artifact与profile atomic publication；由GhostLock K7 exact design拥有。
- AVD 对同一 kernel 的 offline image 与 live BTF/kallsyms分别取值并由GhostLock确认归属；库的merge只比较所提交事实值，不宣称来源身份绑定。该门只证明该 image/session extraction。
- profile loader gate 通过不等于 attack gate；生产 profile cutover仍跑对应 backend 的 AVD/真实冷机 gate。
- 触及 43499/98260 攻击参数消费点时，固定 route、KernelSU 未预载、完整日志、写验证与 GhostLock `docs/analysis/device-gates/` 记录缺一不可。

### 14.8 每批命令（实现时记录 literal output/exit）

```text
./gradlew :api:test :api:jar
./gradlew :engine:test
./gradlew :android:assembleRelease :android:assembleAndroidTest
./gradlew verifyPublicationMetadata
./gradlew publishAllPublicationsToStagingRepository
./gradlew verifyIsolatedConsumers
./gradlew verifyNoCliSurface
git diff --check
```

K5 decoder 子批另有固定入口：

```text
./gradlew :android:verifyCapstoneProvenance :android:verifyAndroidNativeAar :android:testDebugUnitTest :engine:test
ANDROID_SERIAL=<ANDROID_SERIAL> ./gradlew :android:connectedDebugAndroidTest
```

证据以 Gradle exit code、provenance/AAR 校验任务及真实 JUnit XML 为准：provenance 锁核对 5.0.9 tag/commit、source 与原版许可证摘要，AAR 校验唯一 arm64-v8a DSO 及许可证/notice 完整字节；instrumentation 在 arm64-v8a 设备上逐条断言 22 个固定 word/PC 及 typed operand，覆盖 load、生命周期和故障注入。本批不以手写`PASS`文字代替可证伪断言。Native hard-hang 仍按 §10.3 归 caller-owned process isolation。Target 缺失、wrong arch、loader fallback 到外部命令、native allocation 无界或 typed parity 不一致均使适用测试 exit non-zero。真实设备 ABI 由`adb getprop ro.product.cpu.abi`单独核对；XML 从实际执行模块的`build/test-results/**/*.xml`及`android/build/outputs/androidTest-results/connected/debug/`统计。

只运行与该批有关的最小门后，再在 cutover 最终树运行完整矩阵。测试结果以退出码和 `build/test-results/**/*.xml` 全量计数为准；不得只写“通过”。

## 15. 兼容、失败恢复与迁移语义

- D0 只迁移文档权威；GhostLock production authority 不变。
- K0-K6 期间旧 Rust 仅在 GhostLock 作为冻结 oracle/现状，library 不调用或打包 Rust；首个 Maven release 不改变任何 GhostLock runtime authority。
- K7 只接固定 Maven release并做 report-only；一个批次只能有一个 report/profile publisher，不把 test adapter 当 production owner。
- K8 切换必须是单点：先证明固定 Maven bytes 的输出与 loader/device gate，再把 production extraction authority 从 Rust 改到 library；不得长期自动 fallback 回 Rust。
- Kotlin provider failure 不调用 Rust fallback；它产生显式 report 状态。
- K8 后 Rust 不再生成 profile；K9 删除。library release 失败以新 version 修复，不覆盖旧 version；consumer 恢复只能显式改回已验证旧 coordinate。源码恢复来源仅为 Git/Time Machine，由 owner 操作；本计划不授权工作树 git 写回。
- caller发现来源与report不对应、provider conflict、Maven产物身份不符或required fact未确认时保持旧profile不变；库不判断不同来源是否属于同一内核。
- request/report object与caller-owned profile格式都不携带运行时secret/SPI/port；runtime-only facts继续通过既有session/frame owner。

## 16. 明确保留

- GhostLock `LegacyProfileConverter.kt`、profile schema 3/JCS/GLKv3 与唯一 backend/plugin catalog authority均由 GhostLock 原样保留；本库不复制或读取。
- GhostLock 43499/98260 攻击算法、route、waiter、race、payload、handoff 与资源顺序保留；library 批不触碰。
- 98260 `target_params.h`/target headers 在 K7 report-only 中保留为当前实验权威；不自动覆盖。
- GhostLock `kernelsnitch/` 冻结状态保留。
- 本库首期只支持 ARM64 decoder；其它 ISA、Gradle plugin、iOS/Linux Native/Wasm 与稳定 1.0 API 保留为后续需求。
- 不提交 boot/vmlinux/BTF/kallsyms 大样本、Maven/PGP secret、build 产物或 local machine configuration。

## 16.1 K5-A 综合分析入口候选（2026-11-22；待精确设计与审查）

用户认可一次调用自动组合多种内核事实。此方向取代尚未获实施批准的 K5-SD `Word64AtMemberStart` 两阶段主调用；旧 `ImageWord64` 部分代码和 A301SO `NoCandidate` 测试仍是未验收中途实现。保留单 provider 接口供单独查询、Java object 边界、阻塞返回、caller 确保来源同核、GhostLock 独占 profile 规则和发布。高层入口在一次调用内按确定顺序使用所需 provider，返回前关闭资源，不暴露会话、Future、callback 或轮询。

拟议公开形状为 `AndroidKernelAnalyzer.analyze(KernelAnalysisInput, KernelAnalysisRequest) -> ExtractionOutcome<KernelAnalysisReport>`。Input 按来源种类携带 caller-owned `ArtifactSource` 和必要的 `_text` Image 映射；Request 是有序的类型化查询列表，可请求符号地址、成员偏移、类型大小、已初始化对象，以及后继确有实现的 Code/Physical 事实。报告按请求顺序给每项独立的类型化结果，并保留实际使用的来源与 provider 证据；首批直接查询沿用ProbeLookup的状态，对象查询的状态见下文K5-A1结果/失败修订。整个调用无有效报告的请求错误、执行/清理故障或中断走 outer outcome；一个查询缺失或不支持不抹掉其它查询的结果。具体 sealed 类型、预算和归约规则待下一轮精确合同冻结。

`InitializedObject`只是综合报告的一类查询结果，可包含多个 BTF 成员和值。要自动列出 `init_cred` 的多个成员，BTF 能力必须增加成员名、解析后 kind、存储宽度、偏移和嵌套关系；读取仅限实际存在的 Image 字节，不能把全部成员强当 64 位，不能从 `objectSymbol` 名称推定其 BTF 类型。数组、位域、union、匿名成员、typedef 和单字段 wrapper 的接受规则需另行冻结；不支持者逐成员标明状态。A301SO 的真实字节证据保留，但新门必须从综合入口实际产生位置、布局和值，不能用 profile 的 offset 预填。

GhostLock 从综合报告取原始内核事实，然后自行计算 43499 的 `caps_count/ref_count`、选槽、对象步长、空值政策和 schema 字段；库不输出 GhostLock profile 或攻击成功结论。Code/Physical 尚未支持的查询不得以旧 Rust 常量或零值伪造成功。下一步先盘点 A301SO 54 项与现有 provider 能力，冻结来源变体、混合来源冲突、逐查询失败、报告证据、BTF 成员布局和迁移范围，经作者自检、独立 critic 和用户批准后才改 production；首批只验 BTF+Symbol+初始化对象的纵切片，不宣称完整 profile。标准 build 目录的 dataless 卡点仍为独立 `NOT_RUN`。

**K5-A1 设计审查（2026-11-26）。** 作者对照真实A301SO BTF、54项profile、现有Java report/outcome类型及资源边界自检。非作者只读critic首轮提出REQUEST-BINDING-01、FAILURE-MATRIX-02、LAYOUT-EVIDENCE-03三个阻断；定点修订冻结typed run/request/query绑定、直接query与对象query失败状态、BTF完整布局/ImageData证据、provider/type映射和两层总优先级。末轮复审确认三项CLOSED，最终阻断0／重要0／建议0，可进入本版K5-A1用户批准gate。此审查不授权生产代码，不证明旧ImageWord64中途实现、真实综合入口、Maven发布或GhostLock设备结果。

**A301SO 43499 配置覆盖（2026-11-26，真实profile 54个赋值；映射不代表已实现）。**

**K5-A1 第一纵切片精确合同（2026-11-26；独立审查阻断0，用户已回复“批准”）。** 首批公开`KernelAnalysisInput.AndroidBoot(ArtifactSource boot, UInt64 textImageOffset)`，只认已支持的boot v3/v4及其中raw/gzip/legacy LZ4 ARM64 Image。`KernelAnalysisRequest(List<KernelQuery>)`的有序、非空、无重复列表首批仅允许`MemberOffset(type,path)`、`TypeSize(type)`、`SymbolAddress(name,TEXT_RELATIVE)`、`InitializedObject(symbol,type)`四类；不暴露目前无法执行的Code/Physical query subtype，后批按真实provider增补。入口位于`:android`，公开Java模型在`:api`，engine复用现有BTF转换、BTF/Symbol provider及受限Image准备；一份boot source可由本次调用顺序打开多个lease，caller须提供跨lease稳定快照。`textImageOffset`只由caller声明，库做界限检查但不猜物理加载地址、不生成同核摘要。没有公共CLI、后台线程、缓存或跨调用session。

现有`ExtractionReport.request()`固定返回`ExtractionRequestSet`，不能让新`KernelAnalysisRequest`硬塞进去。本批新增仅含`producer()/providers()`的共同`KernelReport`父接口，现有`ExtractionReport`继承它并保留原request签名；`ExtractionOutcome<R>`的泛型上界相应从`ExtractionReport`放宽为`KernelReport`，不改变四种终态的构造和失败语义；`KernelAnalysisReport`实现`KernelReport`，含原完整`KernelAnalysisRequest`、producer、与request顺序一一对应的`List<QueryResult>`和实际运行的`List<ProviderExtractionReport>`；不能从报告生成profile ID/摘要。`QueryResult`是sealed按query种类分型：前三类分别携带现有`ProbeLookup<OffsetValue/AddressValue>`，初始化对象携带`ObjectResolution`。直接查询的`NotRequested`不应出现（query由本次request生成）；多来源同值/异值沿现有reconciler规则，不做first-success或多数票。首批只有单一boot来源，所以真实多来源冲突门保持`NOT_RUN`，不能宣称解决多镜像合并。`ObjectResolution`区分`Value(InitializedObjectValue)`、`Missing`、`Conflict`、`Invalid`、`Unsupported`、`Failed`，优先级与来源映射见下文K5-A1结果/失败修订；`Value`含symbol/type、BTF对象size、相对`_text`位置、对象成员列表及各自状态。成员结果可为`IntegerValue(bits,width,signed)`、`PointerValue(staticVirtualAddress)`、受限`ArrayValue`/`StructValue`，或`Unsupported/Unavailable`，不能用0/null代替。报告保留BTF/Symbol/Image的原始provider/source/转换证据；对象成员的Image位置不得冒充BTF或Symbol来源位置。公共对象图重建验证query覆盖、类型、provider状态、算术范围及成员预算，但不认证caller私有持久化格式或不同来源同核。

执行顺序固定：先将boot显式准备为BTF material并运行本次需要的BTF probes，再用同一boot来源的独立lease运行所需Symbol probes，最后仅当对象的BTF布局与Symbol anchor均为唯一有效候选时读取其Image静态字节。内部各provider按本次请求派生自己的`ExtractionRequestSet`，高层report不假装这些内部request相同，也不把它们交给旧`AndroidKernelReports.merge`；高层按原query映射结果、保留原始provider reports和依赖关系。某一查询缺失/损坏/不支持不得抹掉其它可完成查询；若BTF源失败，Symbol仍继续，依赖BTF的对象结果为相应`Missing/Failed`。非法公开输入/重复query/超内置预算在打开source前`Rejected(REQUEST_VALIDATION)`；中断返回`Cancelled`且无report；lease/decoder清理失败返回`Failed(CLEANUP)`且无report；不可恢复的内部合同违例返回`Failed(INTERNAL_INVARIANT)`且无report。普通来源open/read/format/解析失败按其对应query保留`Unavailable/Failed`，本次若仍有可构造的逐query结果则外层`Completed`，不伪造成功值。单次调用的资源与全部内部任务均在返回前终结，不轮询。

**BTF布局与对象读取可证谓词。** 在当前`BtfIndex`基础上新增有界成员元数据读取：选定具名STRUCT必须唯一（多同名不以第一项胜出），成员保留原BTF索引、名字、bit offset、解析后kind/width，typedef/const/volatile/restrict/type-tag按现有有界resolver展开。首批解码字节对齐且无bitfield的INT(1/2/4/8字节、BTF_INT_OFFSET=0、BTF_INT_BITS=size*8)、AArch64 PTR(8字节)，以及限定深度的具名STRUCT与元素个数有界的INT/PTR数组；union、匿名成员、bitfield、非标准整数宽度、环或过深类型逐成员`Unsupported/Invalid`，不得读取跨成员字节。整数按BTF_INT_SIGNED保留有符号标记及原始bits，指针保持STATIC_VIRTUAL位型，不进行KASLR重定位。数组/结构是嵌套Java值，不为每个元素增加GhostLock键。对象size和每个成员`offset+width`分别做checked arithmetic；Image字节可读界为`min(nonzero header image_size, 实际解出Image字节数)`，声明大于文件不构成坏格式；位置溢出或超界的成员为`Unavailable`，不读短值、不补零。对象根位置超界时整个对象结果为`Failed`，不影响独立BTF/Symbol查询。每次最多128个query、每个对象4096个成员、嵌套深度4、数组64元素、对象可读取范围1MiB、单次初始化数据总读取4MiB；MAX/MAX+1及预算先于大分配测试。具体数值为首批实现内置限额，API不暴露调参。

**真实A301SO布局事实与验收。** 对boot中偏移36569676的真实BTF只读扫描：`cred`为STRUCT size176、26个直接成员；`cap_inheritable/permitted/effective/bset/ambient`分别从40/48/56/64/72开始，类型`kernel_cap_t`经typedef指向8字节STRUCT，其`cap`是两个32位元素的数组，故不能把`cap_permitted`直接冒充一个BTF INT64。`user`/`user_ns`/`ucounts`/`group_info`分别位于128/136/144/152，均为PTR；中途测试把后两者名字对调，须修正。旧profile的`caps_value=0x1ffffffffff`可由`cap_permitted.cap`两个小端32位元素组合，但是否选择三个连续能力槽以及四个引用槽仍由GhostLock决定。真实门须用公开综合入口在未输入这些期望offset的条件下得到上述布局/原始值，并对独立boot字节和旧profile差分；不得用profile数值构造请求。BTF格式判据依据Linux官方BTF文档对INT encoding、member bit offset及kind_flag的定义（https://kernel.org/doc/html/v5.12/bpf/btf.html），不能用猜测的Java字段宽度替代BTF信息。

**逐文件与门。** `:api`新增分析输入/请求/query/result/对象值Java模型及`KernelReport`共同父接口，使现有sealed `ExtractionReport`与新`KernelAnalysisReport`共享producer/providers而不改变旧request类型；`:engine`扩BtfIndex的布局元数据和高层coordinator，复用现有BTF/Symbol入口，定点替换未验收的StaticData旧字读取路径与报告重建；`:android`新增`AndroidKernelAnalyzer`委托。README、目标图、API surface和隔离Java/Android消费者同批更新；不改Capstone/JNI、Maven坐标、GhostLock production、Code/Physical算法。合成门覆盖四种query组合、单项缺失与其它项成功、同名BTF冲突、成员类型/数组/位域/union、大小端/压缩/坏boot、`declaredSize`与文件长度两方向边界、open/read/close/中断、重复query、预算和伪造报告；真实A301SO门逐项核对27项现有直接事实及新增`init_cred`布局/多个成员值。API/engine/Android、隔离消费者、publication metadata按适用门执行；标准旧输出目录故障不以隔离输出冒称通过。设计经作者自检、非作者critic和用户明确批准后才允许改production。

**K5-A1 绑定修订（2026-11-26，回应独立审查）。** 高层report不保存裸`ProviderReport`列表，而按实际执行顺序保存不可变的`List<ProviderExtractionReport>`；每份typed报告自身携带完整内部`ExtractionRequestSet`、producer、provider run与source observations；新综合报告另以`runs()`取得typed列表，继承的`KernelReport.providers()`按run顺序投影其`ProviderReport`，不把两种List混为同一个Java返回类型。每个高层`QueryResult`携带其高层request ordinal及受限`(runIndex, ProbeSpec)`引用；同一ordinal只对应原request中一个query，引用不能指向别的kind或不存在的probe。内部fact key只在本次分析内由query序号及固定probe序号确定（例如十进制`q0.p0`），不成为持久身份或caller输入。首批run顺序唯一为BTF、Symbol、ImageData，某类无需求则该run不存在；从高层query集合确定性重建每个run的完整内部request、fact valueType/probe和依赖引用，验证时拒绝少run、额外run、错序、错request/kind/producer、错ordinal/probe、重复/缺失query result。`InitializedObject`的BTF布局probe、Symbol anchor probe与ImageData对象读取probe均须有各自typed provider report，不得作为高层coordinator旁路事实；高层只重算映射，不把不同内部request交给旧`merge`。公开重建仍无法认证caller原始来源真实性，保留这一边界。

**K5-A1 结果/失败修订。** 前三类直接query直接保留现有`ProbeLookup`，不再另造统一`Missing/Failed/Unsupported`枚举：其`CandidateResolution`仍仅为`Value/Conflict/NoCandidate/Invalid`，每来源`Candidates/Miss/Unavailable/Failed`说明`NoCandidate`成因，绝不返回`NotRequested`。BTF不存在/格式不支持/普通open-read失败令相关直接query为`NoCandidate + source Unavailable`；BTF损坏、同名STRUCT多定义或预算超限为`NoCandidate + source Failed`且BTF run `FAILED`；Symbol不存在为`NoCandidate + source Miss`，重名异值为`Conflict`。独立Symbol若可用，仍给出Value。对象的BTF布局或Symbol anchor为NoCandidate时`ObjectResolution.Missing`，任一为Conflict时`Conflict`，任一Invalid时`Invalid`；上游source Failed时对象`Failed`优先于Missing，Conflict优先于Missing但不压过Failed。已满足依赖而Image open/read/format失败时对象`Failed`，结构格式本批不支持时对象`Unsupported`；对象根位置溢出/越界为`Failed`，单成员位置越界仅该成员`Unavailable`，成员类型在首批规则外仅该成员`Unsupported`。所有query无Value而来源/失败证据完整时外层仍`Completed(report)`；非法高层request先`Rejected`，caller中断优先`Cancelled`，close/cleanup故障优先`Failed(CLEANUP)`，内部不变量故障为`Failed(INTERNAL_INVARIANT)`，后三种均无report且覆盖先前逐query结果。不能把BTF absent、Symbol miss或Unsupported成员变为0值。

**K5-A1 布局与字节证据修订。** BTF provider新增`ProbeSpec.BtfStructLayout(typeName)`与`FactValue.StructLayoutValue`，由同一个`BtfIndex`在现有内置预算内枚举唯一具名STRUCT；其candidate location指向BTF类型记录及有序成员记录，值包含类型size、BTF声明顺序的全部直接成员（含不支持项）的name、bit offset、解析后kind/width、子类型及受限结构/数组节点。多个同名STRUCT即BTF run `BTF_AMBIGUOUS/FAILED`，不选第一项。`BtfReport.layoutOf(typeName)`返回该probe的原始lookup；现有offset/size getter不变。ImageData provider新增`ProbeSpec.InitializedObject(symbol,type)`，输入为本次已经完整验证的BTF/Symbol typed报告和同一boot来源，按上述布局与anchor读可用成员，生成`FactValue.InitializedObjectValue`及Image位置/有效长度证据；provider candidate的supports为空；跨run依赖仅由高层query的受限run/probe引用表达，不复制上游BTF/Symbol位置到Image source。高层对象result引用这三个run/probe，validator要求布局完整、Image对象值的成员顺序/类型/offset与布局值逐项相符、Image位置按checked arithmetic在可读上界内、受限引用对应的布局/anchor值与对象计算值一致；不能从公开重建再次验证真实镜像字节。

**K5-A1 provider映射与引用唯一性（2026-11-26）。** 新增`FactValueType.StructLayoutType`仅匹配`FactValue.StructLayoutValue`，新增`FactValueType.InitializedObjectType`仅匹配`FactValue.InitializedObjectValue`；同步`FactValue/FactValueType/ProbeSpec` sealed permits、`RequestValidator.expected`、`EvidenceReconciler.matchesType`和report重建。机械映射为：`BtfMemberOffset -> OffsetType(STRUCT_MEMBER) -> BTF/BtfReport.memberOffset`；`BtfTypeSize -> OffsetType(TYPE_SIZE) -> BTF/BtfReport.typeSize`；`BtfStructLayout -> StructLayoutType -> BTF/BtfReport.layoutOf`；`SymbolAddress(TEXT_RELATIVE) -> AddressType(TEXT_RELATIVE) -> SYMBOL/SymbolReport.addressOf`；`InitializedObject -> InitializedObjectType -> STATIC_DATA/StaticDataReport.initializedObject`。ImageData是`ProviderKind.STATIC_DATA`的职责名，不新增第五种kind或并列report；旧公开`ImageWord64`在本批移除。每个高层query生成上述固定probe，内部fact key仅由本次query ordinal及probe ordinal确定。StaticData candidate不使用`SupportObservation`伪装跨run身份，`supports()`为空；高层`QueryResult`对BTF布局、Symbol anchor、StaticData对象值分别保存唯一`(runIndex, ProbeSpec)`引用。`KernelAnalysisReport.runs()`为唯一跨run绑定权威，validator从高层request重算run索引/probe/fact覆盖并逐值校验三者；不增加另一份run引用到现有`SupportObservation`。前段“supports带run引用/校验support值”由本段取代。

**K5-A1 总优先级（2026-11-26）。** 对象依赖同时出现多种状态时唯一顺序为`Failed > Invalid > Conflict > Missing > Value`；`Unsupported`只在依赖均为唯一有效值后由本批不支持的Image格式或成员类型产生，单成员Unsupported不抹掉其它成员Value。全局终态唯一顺序为`Failed(CLEANUP) > Cancelled(CALLER_REQUEST) > Failed(INTERNAL_INVARIANT) > Completed(report)`；非法request在任何来源打开前`Rejected(REQUEST_VALIDATION)`，与后续运行终态不并存。若中断期间close也失败，返回`Failed(CLEANUP)`且无report；中断与内部不变量同现返回`Cancelled`且无report；cleanup与内部不变量同现返回`Failed(CLEANUP)`且无report。测试逐对组合以上依赖状态和外层终态，并核对无部分report与关闭次数。

值模型固定：`IntegerValue(UInt64 bits, int widthBits, boolean signed)`仅允许8/16/32/64位，`bits`的高于width位必须为0，signed标志来自BTF_INT_SIGNED而非Java符号位；按Image header小端读取，不自动符号扩展。`PointerValue(UInt64 bits, STATIC_VIRTUAL)`固定64位且不做KASLR重定位。`ArrayValue(elementType, List<InitializedValue>)`按索引0..count-1排序，count不超过64；`StructValue(typeName, byteSize, List<MemberResult>)`按BTF声明顺序，成员保留相对根对象的byte offset/bit width/解析后kind和自身`Value/Unsupported/Unavailable/Invalid`。typedef/qualifier解析遵守有界resolver；具名STRUCT最多嵌套4层。匿名成员、union、bitfield、BTF_INT_OFFSET非零、BTF_INT_BITS与size不等、数组元素非本批受支持类型、重复成员名与循环分别为对应成员`Unsupported`或`Invalid`（循环/坏BTF记录为`Invalid`且不读字节），不猜数组或结构的单个64位值。真实A301SO必达形状为`cap_permitted -> StructValue(kernel_cap_struct,8) -> cap -> ArrayValue[unsigned IntegerValue(32),unsigned IntegerValue(32)]`，不得折成BTF INT64；`user/user_ns/ucounts/group_info`依次为偏移128/136/144/152的64位STATIC_VIRTUAL pointer。GhostLock如需旧profile的64位cap值，按自己选槽规则组合两个原始32位元素；库不定义`caps_count/ref_count`。

| 组别 | 数量 | 字段及事实来源 | K5-A 首批 |
| --- | ---: | --- | --- |
| BTF成员偏移 | 17 | `task_struct` 15项；`route.multicast_waiter.task_offset/lock_offset` 2项 | 直接查询，旧库真实镜像对拍已通过 |
| BTF类型大小 | 1 | `cred.copy_size` | 直接查询，旧库真实镜像对拍已通过 |
| Symbol位置 | 9 | `offset.*` 除 `slide_loggers_0_1` | 直接查询，旧库真实镜像对拍已通过 |
| 初始化对象与GhostLock选择 | 12 | `cred.caps_offset/count/value`；`ref0..3_offset`、`ref_count`、`ref0..3_image` | 库返回`init_cred`成员类型、宽度及原始值；连续能力段和引用槽选择归GhostLock；本批不宣称12项均可自动投影 |
| 后继代码／布局或配置判据 | 6 | `route.multicast_waiter.waiter_off/buffer_size/compact_waiter`、`kernelsnitch.mm_struct_sz/collisions`、`offset.slide_loggers_0_1` | 不从BTF/Symbol/对象值猜测；逐项在后继批认领 |
| GhostLock policy/schema或尚未提供的物理值 | 9 | 顶层`release/schema_version/kernel_major/recommend_shizuku/kernel_phys_load/kernel_phys_offset`六项；`fallback.to`；`cred.usage_offset/usage_value` | GhostLock拥有；两个物理null不是Physical provider已解析的证明 |
| **合计** | **54** | 27项已由现有BTF/Symbol真实对拍，27项仍需新取证或GhostLock规则 | 本批只验可验证纵切片 |

**真实 GhostLock caller 全配置验收门（2026-11-26，RED）。** 用户纠正了合成样本模拟：验收须读取真实 A301SO `boot.img` 与 GhostLock 生产版 5.15.189 profile，完整提取或由 GhostLock 计算54项后逐项比较，不能以profile期望值预填、用旧 Rust 输出代替新库，或将未计算项当作通过。`A301SoFullGhostLockParityTest` 已绑定真实 boot SHA-256、直接读取生产 profile 并断言54个赋值，调用现有阻塞综合入口提取27个 BTF/Symbol 事实和 `init_cred` 对象，再由测试侧按对象原始成员计算12个 cred 字段。以 `KSE_TEST_BOOT_IMAGE=.../img/boot.img`、`KSE_GHOSTLOCK_PROFILE=.../app/src/main/assets/kernel_profiles/5.15.189-android13-8-00016-g51bba4309aac-ab14546557.conf` 运行单项 `:engine:test` 两次：均1项失败、0错误、0跳过；第二次先核对已计算字段，39/39与生产值一致，再因15项缺失而失败。缺失逐项为 `release/schema_version/kernel_major/recommend_shizuku/kernel_phys_load/kernel_phys_offset`、`route.multicast_waiter.waiter_off/buffer_size/compact_waiter`、`fallback.to`、`kernelsnitch.collisions/mm_struct_sz`、`cred.usage_offset/usage_value`、`offset.slide_loggers_0_1`。同一门连续两次失败后停止重跑，根因是当前库尚无通用 Code 指令事实且 GhostLock caller 的策略/布局投影未接入；这份 RED 是真实验收缺口，不是代码编译失败，也不证明完整54项可生成。合成 `GhostLockCallerSimulationTest` 已撤销，不作为替代验收。

**43499 三路线 caller 请求与结果盘点（2026-11-26；仅需求取证，不冻结新 API 或宣称设备支持）。** 本表补足上文只覆盖 A301SO 多播的范围。取证来源是 GhostLock `tools/extract_rs/src/{main,analysis,derive,report,symbols,boot}.rs`、`app/src/main/assets/kernel_profiles/` 的 A301SO 5.15.189、6.1.138 Android 14、6.6.89 Android 15、6.12.23 Android 16 配置及两个 6.x `include` 模板。旧 CLI 用本机 A301SO boot、Android SDK 34 的 6.1.23 `kernel-ranchu`、SDK 35 的 6.6.30 `kernel-ranchu` 各运行 `--analysis` 与 `--format conf`，六次 exit 0；SDK 镜像不是所列生产 profile 的对应镜像，不能作为生产值对拍。三张镜像的三条函数探针都显示 available，但建议分别为 multicast/medium、tcp/medium、pselect/high；A301SO pselect waiter 定位不唯一，6.1 pselect 几何不可行（shift 12），6.6 推导 `waiter_shift=-2`。这证明路径探针、几何可推导、选路建议、候选配置和真机支持必须分开。

| 共同输入或结果 | Kernel Symbol Extractor 应交付的中性事实及状态 | GhostLock 43499 caller/projector 拥有的计算或选择 |
| --- | --- | --- |
| 来源准备／初判 | caller 显式提供 boot/Image/BTF/ELF/符号文本等 source；库按对应公开转换能力报告实际格式、解压、kernel payload、release（待实现）、BTF 和符号可用状态。OTA 分区选择与下载由 caller；不能从宿主 `/proc` 隐式代替目标设备输入。 | 选择并协调哪些 artifact 属于同一内核，决定缺材料时是否继续。旧 CLI 只取 OTA 的 boot、xbl_config、uefi；不能据此把其它分区当作已支持。 |
| 符号坐标 | `_text`/`_head` 基址及 `init_task`、`init_cred`、`empty_zero_page`、`root_task_group`、`selinux_state`、`selinux_blob_sizes`、`security_hook_heads`、`nfulnl_logger`、`sysctl_bootid` 的原始／TEXT_RELATIVE 地址和缺失／歧义状态；`loggers` 另作原始符号。`remove_waiter` 等路线函数也由 caller 按名请求。 | 九个直接 `offset.*` 配置值的投影；`slide_loggers_0_1` 使用 `loggers`、BTF 枚举／类型与代码证据计算，不能把旧 `loggers+0x10` 启发式当作库事实。 |
| BTF／初始化对象 | `task_struct` 十五个成员偏移；按需提供 `rt_mutex_waiter` 成员／大小、`cred` 布局／大小以及 Image 中 `init_cred` 的类型化原始成员和值。来源缺失或冲突逐项返回状态。 | 将对象原值选成 `caps_offset/count/value`、`ref0..3_offset/image`、`ref_count`、`copy_size` 等配置；6.x 共用 `credential-6x.conf` 的十五个字段是 GhostLock 模板，不因模板存在便宣称从镜像提取。`usage_offset` 的 null 与 `usage_value`（5.x 256／6.x 1）也由 GhostLock 定。 |
| 物理与其它配置 | 后继 PhysicalLayout 可对 caller 明确给出的 xbl_config、uefi、iomem 等材料给出 `kernel_phys_load/offset` 候选及来源，未实现时保持缺失；BTF 的 `sizeof(mm_struct)` 是独立事实。 | 选物理候选或显式 null；`kernelsnitch.collisions`、作为 slab 步长的 `mm_struct_sz`、schema、`kernel_major` 投影、`recommend_shizuku`、执行参数、主／回退路线与 profile 写入均归 GhostLock。BTF 大小不能直接充作 slab 步长。 |
| 43499 原语 | Code 返回 caller 指定可信窗口内的原始指令及完整覆盖／失败状态；现行 `CodeSpEl0Read` 只提供窄的 MRS SP_EL0 命中事实。Symbol 当前只给 `remove_waiter` 起点，通用可信终点尚待设计。 | 判断 `remove_waiter` 是否读 SP_EL0、能否接受 43499 路线；无完整可信窗口时不得把无命中解释为已修复。 |

| 路线与覆盖样本 | 旧代码实际需要的中性查询／可观察结果 | GhostLock 最终路线字段及缺失处理 |
| --- | --- | --- |
| `multicast_waiter`：A301SO 主路线五字段 | Symbol/Code：`ip_mc_msfadd` 或 `ip_mc_source` 探针；`__arm64_sys_setsockopt`、`__sys_setsockopt`、`sock_common_setsockopt`、`udp_setsockopt`、`ip_setsockopt`，以及 `__arm64_sys_futex`、`do_futex`、`futex_wait_requeue_pi` 的可信窗口、调用与栈帧；`ip_setsockopt` 中与拷贝长度 264 对应的局部位置，futex waiter 局部位置。BTF：`rt_mutex_waiter.task/lock/pi_tree_entry`。旧静态式为 `(Σsetsockopt帧−greqs偏移)−(Σfutex帧−waiter局部偏移)`，A301SO 实测 `0x358−0x2f8=0x60`。 | GhostLock 计算／选择 `waiter_off`、`buffer_size`，投影 BTF `task_offset/lock_offset`，按目标布局选择 `compact_waiter`；A301SO 分别为 96、264、48、56、1。任一事实不明时不得借用 A301SO 常量；保留部分候选与缺项原因。 |
| `tcp_zerocopy`：生产 6.1 主路线一字段 | Symbol `tcp_zerocopy_receive`；符号被内联时，Code 核对 `do_tcp_getsockopt` 或 `do_tcp_setsockopt` 到 `tcp_zerocopy_vm_insert_batch` 的调用；release／家族是独立来源事实。旧工具没有 TCP 专属几何推导。 | GhostLock 在已证实布局上选择 `compact_waiter`；6.1 样本为 1。探针存在不证明真机可运行。生产 6.1 同时声明 `fallback.to=select_stack` 与回退的 `waiter_shift=1`，但旧 CLI 单次 `--format conf` 只生成一个路线分支，不能替 GhostLock 自动填回退。 |
| `select_stack`：生产 6.6／6.12 主路线一字段，6.1 可作回退 | Symbol/Code 核对 `__arm64_sys_pselect6` 到 `core_sys_select`（可经 `do_pselect`）、`__arm64_sys_futex` 到 `futex_wait_requeue_pi`（可经 `do_futex`）的真实调用与栈帧；Code 定位 `core_sys_select` 的 fd_set 缓冲区、阈值和 waiter 局部位置；BTF 提供 `rt_mutex_waiter.pi_tree/pi_tree_entry` 与 `wake_state`。旧算法用 GhostLock 选择的 `nfds=320` 证明栈路径，再算两侧栈深差的 8 字节字序号，配置值为 `shift−2`。 | GhostLock 计算 `waiter_shift`；生产样本 6.6 为 -2、6.12 为 0，6.1 回退为 1。旧 CLI 的家族默认值是配置政策，不是库提取值；若真实推导证明不可行，不得用家族默认掩盖。主路线或回退路线缺证时分别报告，不把单路线报告伪装成完整 profile。 |

**配置字段数核对。** 按 schema 1 profile 的最终赋值计数，`include` 展开后同名覆盖只算一次：A301SO 多播 54 项；6.1 TCP 主路线加 pselect 回退 51 项；6.6 与 6.12 pselect 主路线各 50 项。这些是 GhostLock 配置字段数，不是库必须产生的原始事实数。四份样本均有顶层元数据4、物理字段2、`task_struct`15、`offset`10、`cred`15、`kernelsnitch`2；差异是多播路线5／TCP路线1／pselect路线1，以及 fallback 字段1或2。6.x 的 `cred` 与 `kernelsnitch` 由 `credential-6x.conf`、`kernelsnitch-6x.conf` 提供：`copy_size=136`、`usage_value=1`、`caps_offset=48`、`caps_count=5`、`caps_value=-1`、引用槽为null；`collisions=4`，6.1 的 `mm_struct_sz=1024` 覆盖模板null，而6.6／6.12保持null。路线执行参数另属 GhostLock：`execution-tcp-zerocopy.conf` 有 `attempts=2000`、`arm_sequence=16`、`post_receive_hold_iterations=20000`；`execution-select-stack.conf` 有 `enter_delay_us=50000`、`timeout_us=200000`、`consumer_max_calls=1`、`consumer_burst_calls=1`。这些参数不进入库查询或库报告。

**逐步失败／返回要求。** 每项查询须区分未请求、格式不支持、缺失、歧义、读取或解码失败、已完整扫描但无匹配；分析层保留函数窗口、指令位置、BTF 成员、符号来源和中间几何证据。函数探针 available 不等于几何可行；旧 `--analysis` 不输出全部符号、cred、logger 或最终几何，`--format conf` 的 stderr 也不是完整值清单，必须检验其实际配置输出。A301SO stderr 的 `missing: struct_slab_cache` 是旧全字段汇总，不代表所选多播路线缺少一个运行字段；旧 CLI 的 `unverified candidate` 日志和 exit 0 不能升级为设备支持。现有库已覆盖 A301SO 27 项 BTF/Symbol 直接值、类型化 `init_cred` 对象及专用 SP_EL0 窗口查询；通用指令报告、下一符号边界、三路线几何所需 Code 证据、PhysicalLayout、GhostLock 主／回退组合及生产 6.x 镜像逐字段对拍仍未完成。本盘点不增公共类型、不变更既有批准范围；这些能力各按后继 L 级设计、审查和批准 gate 推进。

**K5-A1 实施证据（2026-11-26，实施批；未关闭全部验收）。** 用户在独立审查阻断0后明确回复“批准”。现有工作树已加入阻塞`AndroidKernelAnalyzer.analyze`，Android facade委托engine内的`KernelAnalysisCoordinator`；有序四类`KernelQuery`、`KernelAnalysisReport`及其typed run绑定已落地；BTF具名STRUCT布局、ImageData的BTF宽度读取、逐对象越界失败、公共对象图重建校验已经落地，旧公开`ImageWord64`已移除。真实`A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img`经公开入口同次得到原27项BTF/Symbol直接值；`init_cred`结构大小176、26个直接成员，能力字段按`kernel_cap_struct.cap[2]`读取，四个指针成员按128/136/144/152布局读取。对象越界保留其他直接值，缺失布局保留Symbol值，来源open失败、close失败、调用前中断、同名STRUCT重复、bitfield单probe失败而布局可用，以及三次读取租约全部关闭均有定向测试。新增定向验证：Image头声明长度短于对象末尾时对象查询返回Failed而不读取；构造布局中的成员越过176字节对象时仅该成员Unavailable，循环类型和重复成员标Invalid，其它成员仍有Value。`KSE_TEST_BOOT_IMAGE=.../img/boot.img ./gradlew -I engine/build/k4t-verify.init.gradle :api:test :engine:test :android:testDebugUnitTest --offline --no-build-cache --no-watch-fs --max-workers=1 --console=plain`在隔离module输出目录exit 0；最近完整XML计数API 27、engine 84（6项跳过）、Android host 15，失败／错误均0。`verifyIsolatedConsumers verifyPublicationMetadata`针对最终公共模型在本地staging与新隔离目录重跑exit 0，隔离Java编译及Android消费者测试/assemble通过。本轮另以公开报告模型测试24种对象依赖状态组合及错误优先级拒绝，以公开Android入口测试中断/清理/合同错误的三种终态组合、BTF读失败但Symbol独立成功和租约关闭；以公开StaticData provider测试5个1MiB对象在打开Image前触发总预算拒绝。标准旧输出目录、设备instrumentation、真实跨来源冲突、其余合成失败组合及GhostLock产品消费仍`NOT_RUN`；本批不据此宣称完整profile、设备成功或Maven Central发布。

### K5 容量方案修订（2026-11-26，首批已获用户批准；实施差异待复审）

**取代关系。** 用户明确要求移除任意固定额度，同时保留必要的输入保护；随后否决已审的“删除 4 MiB 门并按剩余 heap 估算输出节点数”方案，改要求流式读取与输出，使正常规模 Linux kernel 的任意已支持处理有足够资源完成。旧方案的审查通过不授权实施。现行 4 MiB、1 MiB、128 query 等阈值依然存在；本节是待审目标，不是当前能力。首轮非作者审查提出 `KSE-STREAM-CONTRACT-01`、`PIPELINE-02`、`BOUNDS-03`、`BATCH-04` 四项阻断；三轮定点修订后，首批raw BTF三标量范围的四项均已关闭。后继布局、其它provider及压缩路径不在此批准范围。

**目标与使用边界。** 已支持的正常 kernel 内容不因任意固定文件大小、查询数、成员数或扫描工作量常数被拒绝。格式字段范围、真实来源长度、checked arithmetic、Java/Android 可表示范围和畸形输入保护仍有效；不能承诺有限设备处理无限输入。按需查询集合先去重，解析工作不得随查询数反复完整扫描同一来源。来源是否属于同一 kernel 仍由 caller 保证；无库内 CLI、文件导出、格式序列化、计时线程、轮询或跨调用 session。

**公开输出形态候选（高层目标，首批不公开）。** 一次调用保持阻塞：`ExtractionOutcome<AnalysisSummary> analyzeTo(KernelAnalysisInput input, KernelAnalysisRequest request, KernelRecordSink sink)`。`KernelRecordSink.accept(KernelRecord) throws Exception`只在调用线程同步执行，调用返回前所有来源 lease 和内部任务已经结束。`ExtractionOutcome<R>`仅移除`R extends KernelReport`上界，四种终态及现有`Completed.report(): R`保持原义；`AnalysisSummary`不冒充包含完整 observations 的`KernelReport`，只保留 producer、每 provider 终态、按`SourceState`汇总的计数、已发记录数及有限诊断/截断标志。旧 eager `extract/merge`继续只处理完整报告，流式记录不能交给旧 merge 冒充完整报告；只有旧 eager adapter 产生可 merge 的完整报告，公开流不承诺无损重建旧报告。高层`analyzeTo`是现有 K5-A1 协调入口的流式形式，按需求顺序调用 BTF、Symbol、ImageData，不是新的 provider 或 caller 可见的异步会话；低层单 provider 调用仍一次只运行一种 provider。

**记录模型候选。** `KernelRecord`为可扩展接口，已知记录字段不可变且不含来源 lease/可变 buffer；复合字段在构造时自有复制，null 一律拒绝。最终拟公开记录为`ProviderBegin(providerOrdinal,kind)`、`SourceBegin(providerOrdinal,sourceOrdinal,sourceKind)`、`ScalarCandidate(queryOrdinal,sourceRef,probe,scalarValue,evidence)`、`CandidateSupport(queryOrdinal,sourceRef,candidateOrdinal,evidence)`、`SourceQueryState(queryOrdinal,sourceRef,Miss|Unavailable|Failed,reason)`、`LayoutNode(queryOrdinal,sourceRef,path,memberOrdinal,shallowType,byteOffset,bitWidth,sizeOrCount)`、`ObjectNode(queryOrdinal,sourceRef,path,memberOrdinal,shallowType,byteOffset,sizeOrCount)`、`ObjectScalar(queryOrdinal,sourceRef,path,memberOrdinal,byteOffset,IntegerValue|PointerValue)`、`ObjectMemberState(queryOrdinal,sourceRef,path,memberOrdinal,Unsupported|Unavailable|Invalid,reason)`、`SourceEnd(sourceRef,format,state,conversionSteps,reason)`、`ProviderEnd(providerOrdinal,terminal,reason)`、`QueryEnd(queryOrdinal,resolutionKind,reason)`。`sourceRef=(providerOrdinal,sourceOrdinal)`在本次调用中从0按顺序分配；只有先发`SourceBegin`的来源可被引用，不得跨调用使用。`path`是不可变Field(name)/Index(long)段列表；容器节点只携带浅层STRUCT/ARRAY信息，空容器也发一个节点；scalarValue只允许标量，不嵌套完整结构/数组树。ordinal和offset非负，字段宽度/大小符合对应格式，状态枚举与reason非null；各record构造器拒绝错误变体。直接候选/支持、BTF布局和初始化对象值均能逐条表达，来源转换证据在`SourceEnd`报告。

**流完整性与失败。** 在线状态机核对每provider恰一次Begin/End、每来源恰一次Begin/End、每请求query恰一次QueryEnd、引用只指向已开始且尚未结束的来源、候选支持指向已有candidate、记录数及summary终态/来源计数可从已发记录机械重算；重复、遗漏或错序不能返回Completed。输出固定provider顺序BTF→Symbol→ImageData，同provider按请求顺序；对象成员按Image字节偏移再按BTF声明序号确定性发出，记录保留`memberOrdinal`供caller恢复声明顺序，避免压缩Image为乱序成员逐个重解压。所有记录在最终Completed前属于暂存证据；任何非Completed使本次记录整体无效，caller只在Completed后提交自己的profile/文件/数据库事务。sink第一次抛错后不再调用sink；`InterruptedException`恢复中断标志并返回Cancelled，其它Exception返回`Failed(COORDINATION,output.sink_failed)`；cleanup失败优先于中断，中断优先于sink/普通失败。允许sink同线程重入另一独立调用，但caller须保持本次来源在全部lease间稳定且回调不得改写它；库不使用全局可变状态，也不承诺回滚caller已经产生的副作用。

**唯一解析核心与访问次数。** 各 provider 只有一套内部解析/事实owner：核心逐条产生 observation，在线per-query reducer只保留首个有效值、冲突/Invalid/NoCandidate与必要来源终态；eager adapter才选择收集成旧完整报告。不得为流式入口另复制 BTF、kallsyms、StaticData parser 或归并规则。本次高层 boot 最多 BTF 1 次顺序 Image pass、embedded Symbol 2 次（定位token/index/marker/table；再读紧凑地址索引并逐名解码）、ImageData 1 次按偏移顺序 pass；跳过未请求阶段，gzip/LZ4完整解压遍数上界为`(BTF?1:0)+(Symbol?2:0)+(ImageData?1:0)`，与query/成员数无关。每pass独占一个`ReadLease`并在下一pass前关闭；跨lease快照稳定由caller保证。raw来源按`ReadLease.size()`和容器section/payload读；压缩路径只持有固定窗口、BTF的typeId→record offset紧凑索引及本次可达名称、Symbol token/index/marker与紧凑地址索引、每query reducer和当前待发记录，不保留整份解压Image/BTF或全部已发记录。BTF图用迭代遍历及cycle detection，同次可达节点最多处理一次；具体一遍扫描建索引的可行性必须由首个BTF纵切片证明，不能用每query重读替代。

**不可信输入的可执行界。** BTF type/string长度取已校验header，ELF读取限于已校验section表，文本读取限于lease大小；首批仅接收raw BTF，不修改压缩Image的接受与失败语义。后续压缩批须用固定窗口完整校验gzip member／LZ4 frame及编码尾部，并分别统计实际解压字节数与ARM64 Image声明的effective可读边界；内核事实可读范围沿现行规则取实际解压长度与非零声明长度的较小值，不能仅因解压内容超过声明长度判`SOURCE_CORRUPT`。超Java可表示范围须返回`LIMIT_EXCEEDED`。该批的格式派生解压资源界与真实corpus证据仍待定点设计审查，未冻结前不得实施。总扫描工作目标为`O(完整pass数×经验证的来源/解压字节 + 可达BTF节点 + 已发记录)`；chunk/扫描循环检查caller中断，由caller在自己的线程施加总截止时间，不暴露库内timer。诊断容量达到保护界时发确定性截断状态，不改变事实结果。假巨大但仍在可表示范围的Image声明需要caller中断才能停止；不宣称库会自动识别所有压缩炸弹。

**首条BTF路径的输入边界。** 当前`BtfMaterial.READY`必持有`BtfData`整表副本，且`AndroidBtfConversions.fromRaw`先完成整表复制；要求流式入口再接收该material会在解析前违反内存目标。第一批增加来源专用Java输入`BtfStreamInput.Raw(ArtifactSource source, BtfTarget target)`，让`AndroidBtfProvider.extractTo(request,input,sink)`在一次阻塞调用中完成raw BTF格式确认、按块解析与结果交付；它不要求caller先构造`BtfData`。新旧路径共用同一内部BTF reader/index/事实生成核心：新路径从本次source lease的窗口读取，旧`extract(List<BtfMaterial>)`从已有`BtfData`窗口读取并收集完整报告。两者只有输入所有权和结果收集方式不同，解析、冲突与失败规则只有一份。旧转换入口继续可用，但明确为eager路径；后续BTF来源各用单独stream输入变体，继续保留来源种类区分。`ArtifactSource`和sink都由caller持有，所有打开的lease由本次调用在返回前关闭；不让`BtfMaterial`保存未关闭句柄或内部session。

**provider接口收敛与首批冻结范围。** 当前`KernelEvidenceProvider<I,R>`只声明`extract(request,I)`，且BTF的`I`是`List<BtfMaterial>`；因此首批`extractTo(request,BtfStreamInput.Raw,sink)`明确是同一个`AndroidBtfProvider`上的过渡重载，不另建第二套provider抽象，也不假称它已满足现有泛型接口。旧`extract(List<BtfMaterial>)`保持可调用。后续在所有已支持provider都有真实流式路径时，BTF的接口参数`I`明确迁移为sealed `BtfProviderInput`，其`Materials(List<BtfMaterial>)`与`RawSource(ArtifactSource,BtfTarget)`等来源变体共用`KernelEvidenceProvider<BtfProviderInput,BtfReport>`；旧`extract(List<BtfMaterial>)`只作兼容重载，届时才把阻塞`extractTo(request,I,sink)`提升为`KernelEvidenceProvider`的共同方法。这个后继公共泛型变更另作L批审查，完成前不得称共同流式接口已收敛；在此之前不使用会先构建完整报告的默认流式适配器。第一批只冻结raw BTF直接标量所需的公开记录：provider/source begin/end、标量candidate、source-probe状态和fact end，以及sink/summary/终态；上文object记录是后续ImageData批的目标草案，不能在首批作为已实现API或验收项。`KernelRecord`应为可扩展接口，已知record仍是不可变公开值类；consumer处理未知的将来record时必须有默认分支，在线生产者验证拒绝本次不认识的record。高层`analyzeTo`须等BTF、Symbol与ImageData流式路径都具备后再公开，避免首批入口暗中走eager路径。此收敛取代上文“首批冻结全部record”和“第一批即有高层analyzeTo”的宽泛表述；最终合同仍需同岗critic复审后才能请求用户批准。

**单变量批次与门。** 第一批只冻结raw BTF直接标量所需record/sink/outcome合同，并让raw BTF的真实路径走唯一流式core；旧BTF eager入口使用同一core作收集适配。随后依次迁移其它BTF来源、Symbol文本/ELF、compressed Image内嵌kallsyms、ImageData逐成员输出、A301SO高层综合与旧`analyze`切换，最后处理Code和其它已支持来源。未迁移入口继续标记eager且保留现行阈值，任何阶段不得宣称全库已流式化；首发前各批须通过。每来源用现有真实证据等级核对raw/live BTF、A301SO boot、GKI ELF、SDK gzip、legacy LZ4的合成再编码限定、Symbol文本/ELF/Image及Code，原厂LZ4缺样本仍为NOT_RUN。合成测试覆盖错序/伪造record、sink阻塞/抛错、取消/cleanup、格式边界、压缩炸弹与超过旧额度的有效输入；至少两个规模点记录来源读次数、完整解压遍数、解压字节、扫描步数、已发记录数和峰值驻留，证明库内存不随完整Image或已发记录总数线性增长。真实A301SO最终核对原27项及`init_cred`全部已支持成员。API、engine、Android host、隔离Maven消费者和publication metadata按改动面重跑；设备门有可用设备时补验，不用host结果冒称设备。首批raw BTF三标量范围的同岗定点复审已关闭四项阻断；用户已在看过调用示例后明确批准首批生产修改。后继批次另审，不由此结论外推。

**BTF内核改造的具体落点。** 现行`BtfEvidenceProvider`先把`BtfData`复制成`ByteArray`，`BtfIndex.parse`再复制完整string表并建立逐类型对象列表。首批统一为按offset读的内部BTF reader：旧`BtfData`和新`ArtifactSource`仅提供不同reader适配，header/type记录/字符串验证及probe求值只存在于同一核心。首次顺序扫描type section时以分段primitive索引只保存typeId→记录offset，其余字段按需由同一reader重读，依据header声明范围和实际来源长度检验；字符串section顺序校验终止符及被引用的offset，按请求名称匹配，不复制整份string table。只对请求可达的type图迭代展开并检测cycle；布局流式输出留后继批设计；首批旧eager仍按现有完整布局路径收集`LayoutType.StructType`。这使raw BTF流式路径的驻留量随类型索引及请求可达布局增长，不随完整BTF字节数或所有输出record增长；若真实BTF语法证明某类全局验证必须保留额外索引，先把其字节量和owner写入本节再实施。

**首批只读容量取证（2026-11-26）。** A301SO boot的kernel payload实际为47,512,064字节，ARM64 Image头声明48,168,960字节；其BTF表type区3,393,676字节、string区2,394,819字节，按当前kind/vlen步长扫描有133,452条type记录。若仅以每记录5个32位primitive字段估算，索引约2,669,040字节，实际实现还需计入数组容量、名称匹配与可达布局，不把这个粗算当峰值内存证明。现有Pixel 5 raw Image实际46,754,304字节、头声明47,448,064字节；测试侧legacy LZ4输入为29,430,437字节，尚未在本次只读取证里重新解压对拍。这两份raw Image的实际长度均小于头声明值；该观察只说明当前样本的effective读取边界，不证明gzip/LZ4解压member的合法总长度上界。压缩路径实施前须另验完整member与尾部语义。

**定点复审沿革与合同修订（2026-11-26）。** 同岗只读critic首轮定点复审给出`CONTRACT-01 OPEN`、`PIPELINE-02 OPEN`、`BOUNDS-03 OPEN`、`BATCH-04 CLOSED`；此处记录当时的修订沿革，最终首批结论见本节末尾。以下首批精确合同取代上文记录模型候选中按高层query命名的字段、`CandidateSupport`及对象记录；这些只保留为后继目标草案。首批完整入口是`ExtractionOutcome<AnalysisSummary> AndroidBtfProvider.extractTo(ExtractionRequestSet request, BtfStreamInput.Raw input, KernelRecordSink sink)`。`Raw`是不可变公开Java值类型，构造时拒绝null source/target；caller持有source及sink，本次调用拥有并关闭其打开的所有lease，sink不持有lease。`ExtractionOutcome`放宽泛型上界而不改四种终态。`AnalysisSummary`为不可变Java值类型：`ExtractorBuildIdentity producer`、按执行顺序的`List<ProviderSummary>`（首批仅一个BTF）、`Map<SourceState,Long> sourceCounts`、`long emittedRecordCount`、`boolean diagnosticsTruncated`；集合防御复制，计数非负、按实际sink已接受的记录数计算，内部计数用`Math.addExact`，溢出返回具名`LIMIT_EXCEEDED`而非Completed。`ProviderSummary`含kind、terminal、reason；来源计数按`SourceEnd.state`统计。失败/取消时已发记录仍不构成完整结果。

**首批逐条记录。** `ProviderBegin/End`与`SourceBegin/End`沿上文顺序；`SourceEnd`增加`UInt64 sourceByteCount`，仅`READ_FAILED`或`DENIED`可为null，`EMPTY`必须为0，与现行`SourceReport`一致。每条事实记录用`factOrdinal`（request的有序`FactRequirement`序号）、`factKey`（须等于该fact.key）、`probeOrdinal`（该fact的`probes`序号）和原`ProbeSpec`共同绑定，拒绝错位；不使用高层`queryOrdinal`。标量`ScalarCandidate(factOrdinal,factKey,probeOrdinal,sourceRef,candidateOrdinal,FactValue,EvidenceLocation)`中`candidateOrdinal`在同一来源、fact、probe内从0递增，value不得为布局或对象树。布局使用`LayoutCandidateBegin(factOrdinal,factKey,probeOrdinal,sourceRef,candidateOrdinal,EvidenceLocation,rootName,rootByteSize)`作为有证据的根，后续`LayoutMemberNode(candidateRef,path,memberOrdinal,shallowType,byteOffset,bitWidth,sizeOrCount)`的path非空且memberOrdinal为声明序号；空结构只发Begin。`SourceProbeState(factOrdinal,factKey,probeOrdinal,sourceRef,Miss|Unavailable|Failed,reason)`只用于无candidate的单probe状态。raw BTF现行support为空，首批不公开`CandidateSupport`；若出现非空support则本批实现须先停下修订合同，不能静默丢失。每fact在全部相关source结束后恰发一个分型`FactEnd`：`Value(factOrdinal,factKey,winnerCandidateRef,VerificationLevel,policySatisfied)`、`Missing(factOrdinal,factKey)`、`Conflict(factOrdinal,factKey,distinctValueCount)`、`Invalid(factOrdinal,factKey,reasonCount)`；Conflict涉及的不同值已在此前candidate流中出现，Invalid的每条原因先由`FactInvalidReason(factOrdinal,factKey,StableCode)`发出，末尾count作在线完整性校验，均不在单条记录积累无界列表。候选引用由sourceRef、factOrdinal、probeOrdinal、candidateOrdinal组成；流状态机拒绝不存在或越界引用。布局Value可引用`LayoutCandidateBegin`而无需在`FactEnd`重复完整布局；同值比较由唯一reconciler在产生FactEnd前完成。上文`QueryEnd`仅为未来高层目标，首批不用。诊断若产生，首批只能通过summary的截断标志及有界诊断记录表达，不承诺从流重建旧`ProviderReport`。

**首批BTF驻留与失败界（取代全type分页索引与瞬时heap预检）。** 解析header并验证`type_len`、`str_len`均落在真实`ReadLease.size()`内后，顺序扫描type记录并每128个type只保存一个绝对record offset checkpoint；查找typeId时从其checkpoint向前顺扫至多127条type记录，检查每条长度和边界。`Nmax=floor(type_len/12)`是格式给出的最多record数；`Cmax=ceil(Nmax/128)`，checkpoint纯payload最坏为`8*Cmax`字节；在u32 `type_len`最大值下，`Nmax<=357,913,941`、`Cmax<=2,796,203`、payload<=22,369,624字节。实现按固定1024项`long[]`分页，最多`ceil(Cmax/1024)`页；每页的1024项、页引用表与数组头按目标JVM/Android平台实际布局核定上界并写入对应测试，分配前用checked arithmetic验证页数、引用表长度和总量可表示，不以`Runtime.freeMemory()`或某次瞬时可用heap作为正确性门。reader窗口按`ByteChunk.MAX_BYTES`及一个BTF字段最大长度定上界；名称比较直接使用caller已有request与BTF string section偏移，不复制整张string表或另建全量name cache；诊断仅保留固定长度的当前状态并以截断标志报告。首批不输出完整布局树；成员路径与类型大小的递归沿现行受限路径运行，深度上限仍保留并如实报告`LIMIT_EXCEEDED`，本批不声称已移除该阈值。完整布局的无固定深度限制流式遍历、cycle detection和固定大小节点引用留单独L批设计与复审，不能由raw标量批推定。任何格式长度/索引/栈所需计数溢出或Java不可表示均在分配前返回`LIMIT_EXCEEDED`且不返回Completed；正常内存不足仍是运行环境失败，不能用捕获`OutOfMemoryError`冒充格式拒绝。128是查找性能/索引驻留的内部步长，不是来源、查询或输出额度。A301SO的133,452条type约需1,043个checkpoint，即8,344字节payload，实际峰值另计页、窗口与当前布局栈并在实施时测量。首批只覆盖raw BTF；压缩Image的完整member验证与资源界是后继批的独立审查项，不能以本批通过声称已解决。

**第二轮合同修订（沿革，最终首批范围见下文）。** `ExtractionRequestSet`允许`DerivedExpression`，但首批raw BTF流只承诺直接BTF probe；若任一fact含DerivedExpression或其它非BTF probe，必须在第一次`openRead()`前返回`Rejected(REQUEST_VALIDATION, ExtractionFailure(request.invalid, btf.stream_scalar_only))`，不得发任何record。派生事实属于后继流式reconciler批，首批不称“全部已支持处理”。对直接BTF事实，`FactEnd.Value.winnerCandidateRef`取同值有效候选中按`sourceOrdinal,probeOrdinal,candidateOrdinal`字典序最小者；其余同值候选仍可逐条发出，在线validator对错误winner作拒绝。布局浅层类型冻结为公开sealed `ShallowLayoutType`：`IntegerType(int widthBits,boolean signed)`只允许8/16/32/64；`PointerType()`；`StructType(String name,UInt64 byteSize)`；`ArrayType(ElementKind elementKind,int elementWidthBits,boolean elementSigned,long count)`，elementKind只为INTEGER或POINTER，INTEGER验证width/signed，POINTER的width=0且signed=false，count非负并受BTF u32计数界；`UnsupportedType(StableCode reason)`。后继布局批拟以`LayoutCandidateBegin`作为唯一空path根，含rootName/rootByteSize和证据位置；每个`LayoutMemberNode`必须有非空`path`且末段为该成员的`Field(name)`，`memberOrdinal`为同一父path下从0起的BTF声明序号，`byteOffset`是相对于布局根的非负字节偏移，`bitWidth`取BTF编码的0..255，`shallowType`是上述完整变体；同一candidate内path和父path/memberOrdinal不得重复。STRUCT节点可有后继成员，ARRAY节点的元素形状已经在浅层类型中完整表达，不展开每个元素。旧`LayoutType`完整树仅由eager adapter建立；此首批浅层记录不承诺重建完整旧报告。

**第三轮首批收敛（取代本节所有“首批布局”表述）。** 首批raw BTF只允许`BtfMemberOffset`、`BtfTypeSize`、`BtfEnumValue`三类直接标量probe；`BtfStructLayout`与`DerivedExpression`以及非BTF probe均在第一次source open、第一次sink accept之前以`Rejected(REQUEST_VALIDATION, ExtractionFailure(request.invalid, btf.stream_scalar_only))`拒绝整个请求。首批公开记录仅`ProviderBegin/End`、`SourceBegin/End`、`ScalarCandidate`、`SourceProbeState`、`FactInvalidReason`、分型`FactEnd`，不公开`LayoutCandidateBegin`、`LayoutMemberNode`或`ShallowLayoutType`，因此没有`sizeOrCount`双权威，也没有完整path记录。上述布局类型和节点定义只作后继设计素材，不是本批合同。旧eager布局入口继续按现有限额与失败规则运行；无固定深度阈值的流式布局需要单独证明深链/宽树的内存与时间界，未审前不得宣称完成本库全部容量目标。

**checkpoint实际分配上界。** 首批采用`long[][]`，外层引用表最多2731项，每个内层`long[1024]`；最大实际元素数`2731×1024=2,796,544`，元素payload为22,372,352字节，区别于有效项payload 22,369,624字节。按每数组对象头及对齐最多64字节、每外层引用最多8字节保守计算，整个索引最多`22,372,352 + 2731×64 + 2731×8 + 64 = 22,569,048`字节；目标JVM/Android若不能证明此对象布局上界，实施前须收紧模型再复审，不能把测试测量当作设计上界。每次分配前以checked arithmetic验证页数和索引长度，0/1/127/128/129及u32最大type_len逐点测试；reader同时只持有一个至多`ByteChunk.MAX_BYTES=1,048,576`字节的窗口，不复制完整strings；当前probe只复用caller的request字符串，不建立额外全量名称缓存。首批保留现行BTF成员路径和类型大小递归深度限制并返回原typed失败，未声称消除该任意固定阈值；移除它属于后继容量批，须有不会随恶意深链耗尽heap的设计与审查。

**首批定点复审最终状态。** 同一非作者只读critic对第三轮首批raw BTF三标量范围确认`KSE-STREAM-CONTRACT-01 CLOSED`、`KSE-STREAM-BOUNDS-03 CLOSED`；此前`KSE-STREAM-PIPELINE-02`、`KSE-STREAM-BATCH-04`已CLOSED，合计阻断0，可进入首批用户批准gate。此结论仅批准请求范围与设计审查状态，不证明代码、性能、真实raw BTF、其它来源、完整布局、发布或设备。实施前须机械核对目标JVM/ART数组布局上界；无法证明则收紧模型并重审。用户已在看过调用示例后明确回复“批准”，仅授权首批raw BTF三标量实施；上文失败语义差异另审另批。

**实施中发现的流式失败语义差异（独立复审阻断0，待用户批准）。** 用户已批准上述首批；公开Java record/outcome和共用BTF reader/index的实现已开始，但尚无`extractTo`生产入口，也未宣称本批通过。旧`BtfIndex`可在同一probe的前几个匹配类型产生candidate后，遇后续类型cycle、bitfield或算术错误；旧eager provider先收集再丢弃该probe候选并报告`Failed`。流式sink已收到的candidate无法撤回，上文“`SourceProbeState`只用于无candidate”的规则会让正常已支持失败语义无法表达。拟作最小修订：candidate在该probe完成前为暂定；`SourceProbeState.Failed`允许在同一source/fact/probe的candidate之后出现，表示之前该probe的candidate全部作废，`Miss/Unavailable`仍只能在没有candidate时出现；SourceEnd时对无Failed状态的candidate按原reconciler归约，每fact只保留distinct值、最小candidateRef和各probe recipe等紧凑状态，不保存全部已发record。在线validator据此拒绝Failed之后再发同probe candidate、重复终态及错误FactEnd；caller仍只在整个`Completed`后使用结果。此差异需同岗critic定点审查及用户对差异明确批准，未获批准前不实现该失败路径或流式生产入口；已批准的其他范围不因此扩大。首批代码门当前还受工作树原有重复Kotlin源文件与旧测试输出影响，独立构建目录/定向排除可隔离，但`ExtractionOutcome`泛型放宽使既有Kotlin测试中的raw `Completed`断言需要显式报告类型，均未记PASS。

**该差异定点审查及当前实施证据。** 同岗非作者只读critic确认上述单向作废语义保持旧eager的实质结果，阻断0，可进入仅此差异的用户批准gate；用户先前的首批批准不自动覆盖。实现时须验证candidate后Failed使该probe候选无效，其他probe独立归约，非法顺序不能Completed，sink/取消/cleanup仍使整流无效。已做的无差异代码工作：公开Java模型`:api:compileJava`通过；共用BTF reader/index和旧eager adapter的`:engine:compileKotlin`通过；独立构建目录排除工作树原有同名Kotlin副本后，定向`BtfEvidenceProviderTest` 15项中11通过、4跳过、失败/错误0。流式公开入口、真实raw BTF、性能和完整适用门仍`NOT_RUN`，不得据此宣称首批完成。

### K5 候选列表与自动并行识别首批（2026-11-26；已批准并通过本地适用门）

**需求与批次。** 用户要求一个事实返回多个候选；候选有类型化值、来源／分析依据和置信度；库提供一次阻塞的自动并行入口，把同一事实从多个 provider 得到的同值证据归组。置信度采用用户选择的“证据等级＋依据”，不造 0–100 概率。来源是否同核仍由 caller 保证，库不做身份哈希、不写 GhostLock profile、不替 caller 选异值 winner。首批只更改自动入口的事实结果；单 provider `BtfReport/SymbolReport/CodeReport` 保留原始证据查询，不在本批改 getter。现有 `AndroidKernelAnalyzer` 与旧 `MergedReport` 标记旧入口，直到 candidate 模型覆盖初始化对象和派生事实后再迁移；它们不参与新入口，不能作为新入口另一事实权威。新入口只调用现有 provider 并以一个新 candidate reconciler 归组，不由旧 `FactResolution` 反推来源。旧入口继续按原语义运行，0.x API 迁移在 release notes 明示。

**唯一请求及调用。** 新入口用现有 `ExtractionRequestSet` 作为唯一请求权威，保留 `FactRequirement` 的类型、约束、验证策略和同一事实的多个 `ProbeSpec`；不用无这些字段、又缺 Code query 的 `KernelAnalysisRequest`。公共阻塞方法为 `AndroidKernelRecognizer.recognize(ExtractionRequestSet request, List<RecognitionCall> calls)`。类型化 `RecognitionCall.btf(List<BtfMaterial>)`、`symbols(SymbolInput)`、`code(CodeInput)` 分别绑定内置 provider 和原有 Java 输入；BTF 的整个列表是**一个调用/一个硬失败域**，不能拆成多份 singleton。boot、vmlinux、压缩 Image 等仅在 BTF 路径由 caller 显式转换为无 lease 材料；Symbol 和 Code 由 caller 构造来源专用 typed input，单次调用拥有解析与 lease；本批不新增隐式 boot 转换，也无需缺失的 `BtfTarget`。一份 request 可给同一事实列出多个适用 probe，recognizer 根据统一的、不可由 caller 配置的 `ProviderProbeCatalog` 把同一 request 交给相应 call；该 catalog 放在 `:api` 供 Java report 校验与 `:engine` 的 planner、request validator、reconciler 共用，由现有 `RequestValidator.expected` 映射迁入，provider 实现不维护第二份能力表。现有 Code 仅支持 `CodeSpEl0Read`，其是否与别的 probe 得到同一类型值由 caller 的事实请求决定；不得宣称 Code 已能查成员偏移。没有匹配 probe 的 call 记为 Skipped，不打开输入。当前没有两个内置 provider 对同一实际事实的重叠能力；合并机制可处理，真实 `CROSS_METHOD` 留后继 Code 能力完成后验证。

**首批 probe 闭包。** BTF owner 为 `BtfMemberOffset/BtfTypeSize/BtfEnumValue`，Symbol owner 为 `SymbolAddress`，Code owner 为现有 `CodeSpEl0Read`；这五类直接标量 probe 可以同在一份 request，结果由各自有输入的 call 产生。`BtfStructLayout`、`InitializedObject`、`DerivedExpression` 及其任意混合 request 在打开第一个 source 前整体 `Rejected(REQUEST_VALIDATION, request.unsupported_probe_in_recognizer)`；StaticData provider、布局、初始化对象与派生依赖在后继批加入并按依赖阶段执行，不在首批做无依据的自动并行。若某个已支持 probe 没有相应 `RecognitionCall`，该 probe 得到 `FactAttempt.NoInput(callOrdinal=-1,sourceOrdinal=-1)`，不会打开其它来源；若该事实没有任何可执行 probe，则 `UNSUPPORTED/complete=false`，若还有已执行 probe，则保留其候选或 Miss、并置 `complete=false`；即使已找到同值也不得当作完整事实。无 call 与 `NotRequested` 绝不混淆。

**唯一事实结果。** 公共签名返回 `ExtractionOutcome<RecognitionReport>`。`RecognitionReport implements KernelReport`，持有非空 `ExtractorBuildIdentity producer`、按 request 次序的 `Map<String,CandidateResult<FactValue>> facts`、按 call 次序的 `List<ProviderAttempt> attempts` 和按 `(callOrdinal,sourceOrdinal)` 次序的 `List<SourceAttempt> sources`；每个 `ProviderAttempt.Completed` 直接持有本次调用已验证的原始 `ProviderReport`；`providers()` 按 callOrdinal 从这些 Completed attempt 有序投影，不重建报告。外层 producer 与每个 run 的 producer 必须全等；`SourceAttempt`、fact attempts 和 candidate evidence 均由这些原始报告派生，公开构造时逐项核对全等，不允许出现独立的第二套来源事实。`FactLookup<T extends FactValue>` 是 sealed `NotRequested<T> | CandidateResult<T>`；`fact(key)` 返回 `FactLookup<FactValue>`，未请求 key 为 NotRequested。`SourceAttempt` 含 callOrdinal、sourceOrdinal、source kind、detected format、state 和 reason；无候选的 fact attempt 也能据 ordinal 找回来源。所有公开构造器拒绝 null、负数的真实 ordinal、重复/悬空 ordinal、事实 key 与 request 不一致、无证据的候选以及状态/列表不匹配；所有入参列表与 map defensive copy 后保持不可变，不引入新的任意 hard cap，首批仍受既有 provider 预算约束。

每个 `CandidateResult` 有 `FactState state`、`boolean complete`、不可变 `List<ValueCandidate<FactValue>> candidates`、`List<FactAttempt>`、`List<StableCode> diagnostics`。事实终态为 `VALUE`（恰一个有效不同值）、`CONFLICT`（至少两个）、`NO_CANDIDATE`（全部 Miss 或 Unavailable）、`UNSUPPORTED`（无可执行 probe）、`FAILED`（无候选且至少一调用失败）、`INVALID`（候选值类型、坐标或请求约束错误）；provider 报告自身结构/来源/ordinal 合同违规是 outer `Failed`，不交付 report。优先级 `INVALID > CONFLICT > VALUE > FAILED > NO_CANDIDATE > UNSUPPORTED`。`complete=true` 当且仅当每个请求的直接 probe 都有对应 call、所有适用 call 都以有效 Completed 结束、且每个对应 source/probe 结果为 Candidate 或 Miss；NoInput、Unavailable、Failed、Rejected、Cancelled、Skipped、未完成 source 任一出现即 false。若有值且另一个调用失败，保留候选并置 `complete=false`；仅 `state=VALUE && complete && candidate.policySatisfied` 可成为事实消费值，冲突/无效或未完成不得作为库认可的唯一值。每个 `ValueCandidate` 有 `FactValue value`、`VerificationLevel confidence`、`boolean policySatisfied`、不可变 `List<CandidateEvidence> evidence`。每个证据绑定 `callOrdinal+sourceOrdinal+observationOrdinal`，并含 provider kind、source kind、detected format、probe、位置和 supports；每个 `FactAttempt` 绑定 `callOrdinal+sourceOrdinal+probeOrdinal`，状态分型 Candidate/Miss/Unavailable/Failed/Skipped/NoInput，含 reason，尚未产生 source 的状态使用 `sourceOrdinal=-1`，NoInput 的 callOrdinal 也为 -1。全局 `ProviderAttempt` 绑定 callOrdinal、provider kind、分型 outcome（Completed/Rejected/Failed/Cancelled/Skipped）和 reason；只有 Completed 持有 provider terminal 及完整、不可变的原始 `ProviderReport`，其 kind/producer/source 表必须与外层字段全等。独立 recipe 的精确 key 为 `(EvidenceFamily, ProbeSpec.equals)`，故同一 probe 的重复 source/observation 不增加票；`supports` 是依据而非额外票；`CROSS_METHOD` 只由不同 family 的有效证据支持同一类型化 `FactValue` 得出，`SAME_METHOD` 只由同 family 两个不同 recipe key 得出，否则 `SINGLE_SOURCE`。候选与证据按 call/source/observation ordinal 排序，fact 按请求序，最终结果与线程完成顺序无关。同值仅组一个候选；不同值全部保留。违反约束/类型的观察使事实 `INVALID` 且记录诊断，不作为有效候选；保留现行 fail-closed，不把它降成 warning。

```mermaid
flowchart LR
    Caller[request + typed calls] --> Plan[one provider descriptor]
    Plan --> BTF[one BTF call]
    Plan --> Symbol[Symbol calls]
    Plan --> Code[Code calls]
    BTF --> Group[one candidate reconciler]
    Symbol --> Group
    Code --> Group
    Group --> Report[fact state + candidates + attempts]
    Report --> Caller
```

**并行与终结。** 每个 `RecognitionCall` 是一个任务；BTF material 已拥有独立字节，Symbol/Code 输入暴露 `ArtifactSource`。相同 `ArtifactSource` **对象身份**的多个 call 在同一任务组串行执行；不同任务组可并行，`ArtifactSource` 原合同的 fresh independently closeable lease 是跨组使用前提，不尝试猜测两种包装对象是否指向同一文件。工作线程上界为 `min(availableProcessors, taskGroupCount)` 且至少1，由本次调用拥有；按 callOrdinal 稳定入队，阻塞等待完成事件并 join 全部任务，不计时轮询。每个 provider 关闭自己的 read lease；recognizer 只在全部任务收束后归组，不跨任务共享可变 report。请求无效在打开输入前 `Rejected`；provider 正常返回的 Failed/Rejected/Cancelled 或 Completed 但 terminal 非成功记局部 attempt，保留其它 provider 的证据；异常、worker 启动失败、报告合同违规或任意资源关闭失败使整个调用 `Failed`，取消 siblings、join 后不交付 report。caller 中断时 signal 全部、join、确认资源关闭并恢复中断标志，然后 `Cancelled`；若清理失败则 `Failed` 优先。所有资源关闭完成前不得返回，局部失败导致 `complete=false`，不隐藏缺失证据。对不可响应中断的底层 I/O，调用会等待其退出；不伪称能强制终止 Java thread。

**容量、验收与原批次。** 首批复用现行 eager provider 和预算；它**不完成**用户此前要求的全路径流式/无任意固定额度目标，也不声称超过现行 1024 facts、256 candidates/fact、65536 observations、128 MiB BTF 等额度的输入成功。并行任务同时持有多个 eager report；A301SO host 定向测试在 BTF 显式转换后、两组并行识别前重置 heap pool 峰值，观察到调用前约115,858,368字节、调用中峰值约581,953,568字节（单次样本，含 JVM/测试进程驻留，非 Android 设备峰值）；该结果证明本机资源足够完成，不证明低内存 Android 环境或其它正常 kernel 已满足容量目标，后继流式迁移须继续降低峰值。已批准但未完成的 raw-BTF 三标量 `extractTo` 生产路径从本设计审查起暂停在当前部分代码状态；未批准的 candidate-after-Failed 差异不进入新入口。新候选入口作为后继批顺序实施；后续恢复流式时以本候选合同重新审定 sink/作废规则，不并行修改同一 API/engine 面。首批验收分两层：内部合成报告证明同值跨 family 合并、异值冲突、重复证据不增票；公开入口真实 A301SO 证明各内置 provider 可用查询、局部失败并存、确定顺序、中断/lease 终结。真实跨 provider 同一事实和 `CROSS_METHOD` 记 `NOT_RUN`，直到实际第二种能力落地。当前新入口和候选报告已按下文证据实现；旧 BTF 定向测试只作回归，不替代新入口验收。

**实施文件边界与迁移。** 新增 `:api` 的 `FactLookup`、`CandidateResult`、`ValueCandidate`、`CandidateEvidence`、`FactAttempt`、`SourceAttempt`、`ProviderAttempt`、`RecognitionReport`、`RecognitionCall`、`ProviderProbeCatalog`；修改 `:engine` 的 `RequestValidator.kt`、`EvidenceReconciler.kt`、`ReportMerger.kt` 共用 probe/family 规则，并新增 `RecognitionCoordinator`（调度）和 `CandidateReconciler`（唯一新候选归并）；`:android` 新增 `AndroidKernelRecognizer`，现有 BTF/Symbol/Code provider 只按共同 catalog 校验，不改其底层 public 调用签名。`StaticDataReport/AndroidStaticDataProvider/StaticDataInput` 连同 `AndroidKernelAnalyzer/KernelAnalysisReport/MergedReport` 在本批保留并维持现行行为；新 recognizer 暂不覆盖 StaticData、layout、initialized object、derived expression。测试改动限于 `api/src/test` 的新模型合同、`engine/src/test` 的分派/合并/并行/取消、`android/src/test` 的公开入口，以及 `samples/java-consumer`、`samples/android-consumer` 的隔离调用；现有真实 A301SO parity 测试沿用且增加新入口定向断言。`README.md` 给新旧入口选择及容量限制，K6 首个包含本 API 的 0.x release notes 明示新 API 与旧入口迁移关系；本批不修改 GhostLock consumer、不发布。以上是本设计的 exact production/test/sample/doc 范围，若实施发现新 contract 差异须返回设计门。

**独立审查与实施证据。** 首轮阻断5／重要1，经同岗定点复审冻结输入 SHA-256=`7fa0c072b0471b6f2bc32624887828b87ce193a95c639a1263d958c09038c487`，六项 finding 均 CLOSED，阻断0／重要0／建议0；用户随后明确批准首批实施，保留现行 eager 预算及真实跨 provider 同事实 `NOT_RUN` 边界。`RecognitionCall`／`RecognitionReport`／候选、来源、attempt 和事实终态对象已在 `:api` 实现；`:engine` 共用 `ProviderProbeCatalog`、`FactValueRules` 并完成归并；`:android` 用阻塞线程组调度，同一 `ArtifactSource` 实例串行，独立来源并行，返回前 join。公开 Android 定向测试覆盖同值/异值、无输入、开源前拒绝、清理失败、同源串行、不同源并行、调用者中断与真实 A301SO boot 的 BTF/ Symbol 候选；纯归并测试覆盖合成跨 family、冲突、重复证据与局部失败，不能据此声称真实跨 provider 同事实提取。以 `KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img` 执行 `./gradlew :api:test :engine:test :android:testDebugUnitTest --offline --init-script engine/build/k5stream-verify.init.gradle --no-build-cache --max-workers=1 --quiet` exit 0，JUnit XML API 28项/跳过0、engine 88项/跳过6、Android host 23项/跳过0，三者失败／错误均0；真实 A301SO 新入口测试未跳过。`verifyIsolatedConsumers verifyPublicationMetadata` 同隔离 init exit 0，Java 与 Android 隔离消费者编译/测试/assemble及本地发布元数据通过。标准构建目录仍有工作树预存重复 Kotlin 源文件，本批以隔离输出与定向排除验收，不触碰该文件。完整流式容量、真实 `CROSS_METHOD`、设备门、正式发布、GhostLock 集成仍 `NOT_RUN`。

### K5 候选视图统一（2026-11-26；独立审查阻断0，用户已批准并实施）

**调用者合同。** 用户认可让单 provider 报告和自动并行报告都以 `fact(key)` 返回同一 `FactLookup<FactValue>`／`CandidateResult<FactValue>`；report 仍保留完整原始 provider/source/observation，`memberOffset()`、`typeSize()`、`addressOf()` 等现行 `ProbeLookup` 方法仍供原始 probe 排查，不改返回类型。`factKey` 是唯一事实身份：同一 probe 可服务于不同约束或验证策略的事实，不能只按 probe 名取候选。新增 `CandidateFactReport extends KernelReport`，仅定义 `request()` 与 `fact(String key)`；`ProviderExtractionReport` 和 `RecognitionReport` 实现，`MergedReport` 的现有 `FactResult fact(key)` 暂保留旧 API，不假装两种 `fact` 返回类型已经统一。单 provider 调用示例：`ExtractionOutcome<BtfReport> outcome = new AndroidBtfProvider().extract(request, materials);`，完成后 `outcome.report().fact("cred.size")` 与认知入口 `recognition.report().fact("cred.size")` 返回同一候选类；前者的证据 `callOrdinal=0`，后者保留实际 call 次序。单 provider 的独立证据等级按其实际 probe recipe 得出，一条来源通常为 `SINGLE_SOURCE`，同一 family 不同 recipe 可为 `SAME_METHOD`，不能仅因多次重复相同 probe 抬级。

**唯一计算点与驻留。** 把现有 Kotlin `CandidateReconciler` 的纯归并算法迁入 `:api` 包内 package-private `CandidateProjection`，输入 `ExtractionRequestSet`、有序 `ProviderAttempt` 和 producer，输出按 factKey 排序的候选结果；engine 删除旧算法并仅委托此类，不公开第二个组装入口。投影先顺扫每份原始报告的 observation 建立只含引用的 factKey/probe 索引，再按请求顺序归组，目标复杂度为 `O(observations + requestedFacts + emittedEvidence)`，不对每个 fact 重扫全部 observations。类型/约束通过现有共用 `FactValueRules`，provider family/probe owner 通过现有 `ProviderProbeCatalog`；不得保留第二套 Kotlin/Java 置信度、冲突或 completeness 判定。直接 BTF（含 layout）、Symbol、Code、StaticData 的 raw candidate 都按相同规则纳入；单 provider 的 terminal FAILED/NOT_APPLICABLE、source Miss/Unavailable/Failed、异值及非法值与现行自动报告同样标记，不把 `ExtractionOutcome.Completed` 误读为事实可用。原始报告是事实与证据唯一权威，候选只是可重算视图，不增加 ID/哈希/同核验证。

现行四个 provider report `record` 在本批改成保留原三参公开构造器及同名 accessor 的 `final class`；值相等/hashCode只取原 `request/producer/provider` 三字段，内部新增每报告自有的 `volatile` 不可变 candidate map。构造时做下述一次完整合同验证，但不生成 candidate map；首次 `fact(key)` 在报告实例锁内计算一次并发布不可变 map，后续及并发查询只读该 map，命中为 `O(1)`，未请求 key 返回 `NotRequested`。缓存仅属于该 report，不用全局/跨 report map；recognizer 未调用 provider report 的 `fact` 时不产生四份冗余缓存，`RecognitionReport` 用同一投影一次生成并校验其已有事实 map。此为内部惰性派生状态，对外 report 内容仍不可变。完整遍历调用者可按 request key 连续 `fact(key)`，只触发首轮一次投影；没有新的公开 `CandidateProjection` 函数。为使 engine 不依赖 Java package-private 类，`RecognitionReport` 新增公开三参构造器 `RecognitionReport(ExtractionRequestSet request, ExtractorBuildIdentity producer, List<ProviderAttempt> attempts)`：它在 `:api` 内从 attempts 派生 sources 与 candidate map，再交现有五参公开重建构造器作全等校验；旧五参签名保持，caller 可重建但不能伪造。`:engine` 的 `CandidateReconciler` 只调用三参构造器或直接删除，不引用 package-private `CandidateProjection`。三参构造器是现有报告的一种安全构造方式，不暴露另一套候选算法。

**唯一结构验证。** 在 `:api.internal` 放唯一纯 `ProviderReportContractValidator` 与 `ReportContractLimits`，后者为现行报告级预算（fact/probe、provider/source、observation、candidate、diagnostic、support等）单一常量来源；`:engine` 的 `StandardLimits` 对重合额度读取该来源，不维护两份数字。把 `ReportMerger.validProvider*`、其 location/support/terminal/状态/覆盖和总预算判据及 `RequestValidator` 中构造报告必须用的纯 request 判据迁入此 validator；原 Kotlin validator/merger 委托共享实现，仅 parser-specific/跨报告归并逻辑留在 engine。四个 provider report 公开构造器先调用同一 validator，非法公开重建立即 `ModelConstructionException`；live provider 因合同违规的调用仍转 outer `Failed` 且不交付报告；`CandidateProjection` 只接受已验证 provider report。它覆盖 BTF/Symbol/Code/StaticData 四类 source 状态与 provider terminal、每 source/fact/probe 观测覆盖及唯一终态族、BTF/ Symbol 硬失败域、Code 位置/字/支持链、StaticData 位置和值范围、producer 与报告总预算。`ReportMerger` 调用同一 validator 核验提交报告，并独立检查跨报告累计预算与 fact resolution，不留下 Java/Kotlin 两套结构谓词；运行时失败渠道沿已有 typed outcome，不把构造异常当 parse 失败。

**派生事实边界。** 现有 `ProbeSpec.DerivedExpression` 无直接 `ProviderObservation.Candidate`，而 `CandidateEvidence` 当前必须回链到一次真实 observation；本批不伪造来源或把依赖事实的原始证据冒充当前 fact 的独立票。若某 fact 含 `DerivedExpression`（含与直接 probe 混合），单 provider 的 `fact(key)` 返回 `CandidateResult(state=UNSUPPORTED, complete=false, candidates=[], diagnostics=[candidate.derived_projection_unavailable])`；原报告和旧 `MergedReport` 的既有派生结论仍可按原 API 读取，`ProbeLookup` 不变。自动 recognizer 仍在打开来源前整体拒绝含派生 probe 的请求。后继批须先增加分型 analysis evidence 和派生候选/依赖置信度合同，才能把派生事实纳入统一消费入口；本批不称“全部来源/全部事实已经统一”。

**验证、迁移与文件。** 本批更改 `:api` 的 `CandidateFactReport`、`ProviderExtractionReport`、四个 typed provider report（record→final class，保留原三参构造器/accessor）、`RecognitionReport` 的新三参安全构造与旧五参重建校验、package-private `CandidateProjection`，新增 `api.internal` 共用报告合同/预算；`:engine` 的 `CandidateReconciler` 仅通过 `RecognitionReport` 三参构造器转发或删除、`ReportMerger`/`RequestValidator` 委托共用合同，重叠 `StandardLimits` 额度引用唯一常量。BTF/Symbol/Code/StaticData provider 的 extract 签名、raw report/ProbeLookup 和 Android 生命周期不改。`api/src/test` 验同一 report 的 factKey 约束隔离、单 provider 同值/异值/失败/无请求/派生 sentinel 及公开重建负门，逐类覆盖 BTF/Symbol/Code/StaticData 的 request、producer、terminal、state、observation、location、supports 与合计预算0/1/MAX/MAX+1，并对照 engine merge 同样拒绝；`engine/src/test` 验两入口同一纯投影；`android/src/test` 与现有 A301SO 测试验真实单 provider 与 recognizer 同一 fact 值/证据等级。另用两个事实/观测规模点、连续遍历全部 key、同 key 重复调用和多线程并发读取检查只构造一次候选 map、返回对象 identity 不变、顺序稳定，记录调用前后 heap 峰值或分配与索引构建次数，证明不按查询数反复扫描；不能仅靠时长断言。Java/Android 隔离消费者和本地发布元数据门重跑。README 和隔离消费者示例改用 `fact(key)` 主入口，0.x release notes 记录新增接口及 `MergedReport`/derived 暂存边界；不修改 GhostLock、发布或恢复暂停的 raw-BTF 流式批。用户的“好”确认统一方向；本 L 级公共合同已完成作者自检；独立首轮2阻断/1建议，经同岗定点复审冻结输入 SHA-256=`b3782d502e9e2821c7b4f5bc403e1d6c8d3f44c0e3b43319dfd13a3737497b2e`，三项均 CLOSED，阻断0／重要0／建议0，用户已明确回复“批准实施”；生产代码已按本节边界落地，门禁证据见本节后续记录。

**K5 候选视图统一实施与验收（2026-11-26）。** 用户在独立审查阻断0后明确回复“批准实施”。`:api` 新增 `CandidateFactReport`、每报告惰性候选缓存及统一 `CandidateProjection`；四种 typed provider report 改为保留三参构造器、同名访问器和值相等的 final class。`RecognitionReport` 新三参入口只投影一次，旧五参重建仍逐项核对；`:engine` 的候选归并只委托该入口。纯请求与 provider 结构判据移至 `api.internal`，报告预算常量由 `ReportContractLimits` 提供，`RequestValidator` 和 `ReportMerger` 委托共用判据。非法公开重建在构造处抛 `ModelConstructionException`；live provider 调用仍由现有 typed outcome 归档。raw `ProbeLookup`、旧 `MergedReport.fact` 和 GhostLock 消费端未改。

新增或改写的 API 用例覆盖 factKey 约束隔离、256/257 候选边界、惰性缓存的同实例与并发读取、16 和 256 个事实全量遍历、派生 sentinel 和非法重建即时拒绝；engine 现有 BTF/Symbol/Code/StaticData 结构及失败测试改在构造处断言，Code 和真实 A301SO 初始化对象新增候选断言；Android 真实 A301SO 比较单 provider BTF/Symbol 与 recognizer 的候选值及证据等级。以 `KSE_TEST_BOOT_IMAGE=/Users/nickji/Downloads/A301SO_SoftBank_JP_67.2.A.3.178/img/boot.img` 在新 Gradle 进程执行 `:api:test :engine:test :android:testDebugUnitTest`，exit 0；JUnit XML 为 API 31项、engine 88项（6项与本输入无关而跳过）、Android host 23项，三者失败／错误0，A301SO相关用例实际执行。`verifyIsolatedConsumers verifyPublicationMetadata` 用最终本地 Maven staging 运行 exit 0，隔离 Java/Android 消费、Android assemble 及发布元数据均通过。Android 真实识别测试记录宿主测试进程 heap 读取前157,969,488字节、峰值618,559,312字节；这不是每报告增量或低内存 Android 保证。两个规模点的缓存测试证明同一报告只保留一份候选 map，代码审阅确认 observation 单次索引；没有精确分配次数仪表。发布、GhostLock 集成、真实跨 provider 同事实、设备产品门仍 `NOT_RUN`。

原先为算法说明构造的 BTF offset 加 Symbol address 同事实跨 family 用例现在被统一请求校验拒绝；它不再作为有效跨方法证据。待出现兼容能力后补真实跨方法测试。

### F0：首发前公共 API 与分析编排收敛（F0a-R 实施、本地验证与最终独立复审完成；0 blocker／0 important／0 suggestion）

**扩围取代。** 用户以 A301SO 分区 IMG 分类要求补入 DeviceTree、PhysicalLayout 与模块命名空间。本修订取代本节原来“F0 关闭后直接进入 F 发布”的顺序：首发发布须等待 F0、F1 DeviceTree 与 F2 PhysicalLayout 的各自适用门关闭；F3 的模块 scope 合同在 F0a-R 冻结，`.ko` 解析器后置于首发。下文原 F0a–F0d 的已审设计仅是沿革，扩围后的批准入口为 F0a-R/F0b-R 与下述 F1–F3；先前阻断 0 不批准扩围部分或 production 实施。

**取代范围与基线。** 用户要求在首个正式 Maven 版本前参考 drgn、Volatility 3 与 angr CLE 重新优化库接口。本节原范围取代 §0.5 中尚未发布的未来公共 API 冻结；扩围后的发布前置与批次以本节“扩围取代”及 F1–F3 为准；A–E 已实现的 parser、真实输入证据、Capstone/JNI 边界和失败事实不撤销，也不因本设计重写为通过或失败。当前工作树仍有两套公开模型：新 `AnalysisRequest/FactQuery/FactReport` 经 `AnalysisRequestAdapter` 转为旧 `ExtractionRequestSet/ProbeSpec/ExtractionReport`；`LegacyKernelEvidenceProvider`、`BtfReport/SymbolReport/MergedReport/RecognitionReport` 与新报告并存。`AnalysisRequest.withObjectDependencies` 要 caller 注入 `.layout/.symbol`，`KernelAnalyzer` 又要求 `StaticDataInput.AndroidBootForAnalysis` 恰为最后一个 call；Code 只经 `scanCode` 返回原始指令，`ProviderProbeCatalog` 仍把共同事实绑定到单一 provider。现有 analyzer 虽按 source object identity 分组，组内各 provider 仍分别打开 lease、拆 boot、准备 Image，未形成一次调用拥有的共同材料图。以上是 F0 的待改基线，不把现有实现本身当成目标合同。

**外部参考的适用边界。** drgn 的 `Program` 只用于“以类型化查询取得类型、符号和对象”的 caller 手感，不引入 Python、mutable target、live-memory session 或其 LGPL native 依赖。Volatility 3 的 requirements/automagic 只用于内部依赖规划，layers 只用于调用内只读来源视图；不引入全局 Context、配置树、自动寻找 host 文件、plugin lifecycle、ISF wire 或 VSL 源码。CLE 的 loader/backend 只用于“容器/压缩/地址映射适配”与“事实语义 provider”分层；不引入 Python、进程装载、共享库重定位、VEX/符号执行或持久 Binary。SARIF/GraphQL 只可作为未来 exporter 或部分成功语义参考，不进入 Java 核心合同；本批不新增 exporter。官方参考：[drgn Program](https://drgn.readthedocs.io/en/latest/api_reference.html) · [Volatility 3 automagic](https://volatility3.readthedocs.io/en/develop/volatility3.framework.automagic.html) · [CLE loading](https://docs.angr.io/en/stable/core-concepts/loading.html)。

**F0a-R 对象关系参考与裁剪（2026-12-05）。** 此表只用于公共 Java object graph 的设计比较；上段的解析、调度和语言边界仍适用。

| 参考 | 可借鉴的查询／归属关系 | KSE 的对应选择及边界 |
|---|---|---|
| drgn `Program`／`Object`／`Type`／`Module` | 顶层查询返回带类型和模块归属的对象，可沿对象关系理解来源 | `FactReport.result(query)` 返回带候选、scope 和来源对象引用的事实；保留所有候选、冲突和 evidence level，不采用任意 winner 或 live-memory `Program` owner |
| Volatility 3 `Context`／layer graph／object metadata | 对象 metadata 可指向产生它的 layer，layer 有父子关系 | `ViewProvenance` 保留不可变 path／contribution 对象引用及坐标；不复制全局 Context、字符串 layer registry 或 layer 名称查找 |
| angr CLE `Loader`／`Backend` | loader 管容器，backend 管具体对象，父子关系直达对象 | 来源转换与事实 provider 分层，`SourceAttempt` 直接指向本次 `ProviderAttempt`；不复制全局 loader state、hash 或永久 Binary 身份 |

**目标与非目标。** F0 的目标是让 caller 只声明“哪些来源、哪些 provider、哪些事实”，库在一次阻塞调用内自动完成格式准备、依赖展开、确定性调度和候选投影；direct 单 provider、综合 analyze 与纯 merge 仍共用同一事实语义。非目标是替换现有 boot/BTF/Symbol/StaticData/kallsyms/ELF/gzip/legacy-LZ4 parser，引入 Python 或完整 angr，改变 GhostLock profile/route/43499/98260 owner，校验多份来源是否同核，增加 hash/报告摘要/持久 cache/公开异步 session，或在没有语义 oracle 时把任意反汇编位移冒充具名 kernel fact。输入输出仍只为 Java object；落盘、URI/PFD/Path、serialization/export、同核保证、候选采用和 `+8`/SP_EL0/profile 后处理仍由 caller 负责。

**目标调用形状。** 下列名称是本 L 级设计要冻结的语义；具体 package 和 record 名在 F0a-R 逐文件 API surface 自检中可作不改变语义的定点调整。普通 caller 不写 query key、不展开依赖、不排列 StaticData，也不接触内部 material：

```java
var taskCred = FactQuery.memberOffset("task_struct", "cred");
var credSize = FactQuery.typeSize("cred");
var initCred = FactQuery.initializedObject("init_cred", "cred");
var initCredAddress = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE);

var request = AnalysisRequest.of(taskCred, credSize, initCred, initCredAddress);
var boot = KernelInput.androidBoot(source, BtfTarget.AARCH64_LE, UInt64.fromBits(0));

ExtractionOutcome<CombinedFactReport> outcome = KernelExtractors.analyzer()
        .analyze(request, boot);

FactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
FactResult<FactValue.OffsetValue> result = report.result(taskCred);
// The report's candidate evidence and attempts reference the same SourceAttempt
// and its ProviderAttempt directly; supporting facts expose query + result.
SourceAttempt sourceAttempt = result.candidates().get(0).evidence().get(0).source();
ProviderAttempt providerAttempt = sourceAttempt.providerAttempt();
```

高级 caller 仍可直接 `provider.extract(request, typedInput)` 一次运行一个 provider，并把若干 `ProviderFactReport` 交给纯 `merge(request, reports)`；direct BTF 继续只消费 raw/prepared BTF 输入，boot→BTF 是显式 conversion，不能偷跑其它 provider。综合 `analyze` 可以对 caller 已显式给出的 boot/Image/ELF 来源在调用内部执行相同 conversion，并把所得 view 交给 BTF provider；这不改变 direct provider 的边界。direct StaticData 若没有 caller 提供的已验证依赖报告，对 `InitializedObject` 返回 `NO_INPUT/UNAVAILABLE`，不能隐式运行 BTF/Symbol；只有综合入口自动安排依赖。原始 `scanSymbols`、`scanCode` 和共同同步 scan 合同保留为低层流式能力。

**查询与结果合同。** `FactQuery<T>` 的语义字段构成身份，删除必须由 caller 编造的字符串 key；`AnalysisRequest` 保持有序且拒绝语义完全重复的 query。常用静态 factory 使用单来源默认策略，另有显式 verification overload，不要求 builder 或链式状态。`AnalysisRequest` 只保存 caller 声明的 query；`InitializedObject` 等内部依赖由私有 `QueryPlanner` 以类型化语义节点生成，不作为伪 caller query 混入 report。`FactReport.result(query)` 是主查询入口，删除 `fact(String)`；caller 若需 profile path，自行保留 `query -> path` 映射。

直接、综合和 merge 报告只保留一套 `FactResult<T>`：state、complete、按值分组的 `ValueCandidate<T>`、attempts、diagnostics，以及只读的 `supportingFacts`。`SupportingFact<T>` 公开构造合同仅为“库派生的 typed `FactQuery<T>` 语义 + 对应 `FactResult<T>`”；它只是当前结果的解释边，不会被加入 caller 的 `AnalysisRequest`，也不能通过 `FactReport.result(...)` 冒充 caller 请求的顶层项。planner 必须产生有限无环依赖图；共享依赖可被多个顶层结果引用，结果对象自身不可在构造后改变。普通直接事实的 `supportingFacts` 为空；派生事实递归暴露其直接依据。`ValueCandidate.confidence` 改为准确的 `evidenceLevel`，仍携带完整依据；不使用概率。

**F0a-R 公共对象引用与旧报告 API 退出（2026-12-05 用户新裁定）。** 用户明确把原 F0d 的旧报告模型清理提前并入本批，撤回公开 `EvidenceContext`、`REPORT_LOCAL`／`AGGREGATE` 域和 owner token，也撤回“legacy 至 F0d + 单向 adapter”的上一版方案。最终只有一套不可变、有限无环的 `FactReport` 对象图；不建 compatibility layer、平行 target provenance 类型或双轨输出。现有公共名称直接按闭包处理：`ProviderAttempt` 改为无 `Completed/Stopped` 与 `report()` 回边的引用身份 `final class`（kind、terminal、reason／诊断），`SourceAttempt` 改为引用身份 `final class`（source kind、detected format、scope、state、reason／byte count、单向 `ProviderAttempt` 引用）；二者字段 final、集合防御复制、继承 `Object.equals/hashCode`。`FactReport.attempts()`／`sources()` 分别返回这两个最终节点。`CandidateEvidence` 与 `FactAttempt` 在原名上改为直接对象引用；`ViewProvenance`、`EvidenceLocation`、`SupportObservation` 也引用同一最终 `SourceAttempt`。旧 public ordinal/ref 形状在报告 assembly 边界退出，不留下 adapter 或 public sentinel。`AndroidKernelRecognizer`、`AndroidKernelReports`、engine merge/append 及本仓库所有实际 callers 和 samples 同批迁到唯一 `FactReport`／`CombinedFactReport` 路径；任何必要的低层 merge 能力归并进最终 `FactReport`，不得保留 `MergedReport` 或 parallel report return type。GhostLock 外部 consumer 不迁移。

**逐文件报告闭包。** 下表规则完整覆盖活动 API 及其 `sealed permits/extends`、泛型返回和调用闭包；不得以另一个兼容 DTO 延迟迁移。

| 类型／入口 | F0a-R 去留与迁移规则 |
|---|---|
| `FactReport` / `CombinedFactReport` | 保留为唯一最终 direct/analyze/merge 返回合同；`result(FactQuery<T>)` 提供类型化 `FactResult<T>`；必要低层 merge/append 能力并入 `FactReport` 语义。 |
| `ProviderReport` | 保留必要低层 provider terminal、source 与 diagnostic 能力；只作为唯一最终报告/attempt 所需能力，不构成包裹 `FactReport` 的平行报告返回类型。 |
| `ProviderAttempt` / `SourceAttempt`、`CandidateEvidence` / `FactAttempt` | 按上文收敛为身份节点与直接对象引用；同步更新所有 sealed `permits/extends`、构造器和泛型返回，不留旧分型或 ordinal adapter。 |
| `ExtractionReport`、`ProviderExtractionReport`、`KernelReport`、`ProviderReportQueries` | 删除旧返回层及只服务这些类型的查询面；将仍由真实 caller 使用的 terminal/source/diagnostic 或类型化查询能力迁入 `ProviderReport`／最终 direct report owner，再删旧类型。 |
| `DerivedFactResult` | 删除独立派生结果模型；派生事实统一为 `FactResult<T>`，由 `SupportingFact<T>(query, result)` 保留解释关系。 |
| `CandidateFactReport`、`FactLookup`、`fact(String)` | 待所有 direct provider report class 的泛型返回与 caller 同批迁到最终 `FactReport` 后删除；不保留字符串键兼容入口或平行候选容器。 |
| `MergedReport` / `RecognitionReport` / `ProviderCallSummary` / `CandidateResult` 及仅旧报告使用的 bridge/projection/adapter | 本批删除；迁移 `AndroidKernelReports`、engine merge/append 与所有本仓库 caller/sample/test 到唯一最终报告后，不得在 F0d 留存。 |


最终 `FactAttempt` 在原名上改为 sealed 分型：有来源者直接持有 `SourceAttempt`；已发生 provider call 但无来源者直接持有 `ProviderAttempt`；`NoInput(query, reason/diagnostic)` 无任何调用／来源引用。`SourceAttempt` 仅单向引用 `ProviderAttempt`。`CandidateEvidence.source()`、有来源的 `SupportObservation`／`EvidenceLocation` 和 view provenance 沿同一图直达。`SupportingFact<T>` 只含库派生 `FactQuery<T>` 与对应 `FactResult<T>`，脱离外层 report 仍可递归解释证据。最终报告可达图不得暴露 call/source/probe/observation/contribution ordinal、`SourceRef`、`CandidateRef`、`RecognitionReport`、旧报告 DTO/adapter 或 `-1` sentinel；内部 ledger 可暂存编号，但 report assembly 必须解析为最终对象引用。public `KernelRecord` 低层 streaming ordinal/ref 是明确保留的独立合同，不纳入此负向门；不为本批改 parser/provider/scanner。

`FactReport.attempts()`／`sources()` 和结果中的列表只决定展示顺序，不定义引用身份。外观相同的独立 `ProviderAttempt`／`SourceAttempt` 不相等；同一输入图共享引用及 merge／append 后的边保持 `==`，事实值与 candidate group 另按值语义。构造与 assembly 校验 direct ref、READY/view terminal、scope/method/provider/provenance、required contribution 和 supporting DAG；不合法结构拒绝构造，不通过丢候选掩盖。来源节点单向引用 provider 节点，不回持 provenance，避免构造环；provenance 作为独立有限 DAG 交给 evidence/view。公开 `KernelRecord` 数字 `SourceRef`／`CandidateRef` 保持独立低层流合同，最终 `FactReport` 可达图不含编号。

下列先前已写但**尚未实施**的方案仅留沿革：direct `REPORT_LOCAL` 自足 ordinal ledger、aggregate 借 owner ledger、递归 remap／rebind、`EvidenceContext` 与 owner token。它们不属于 F0a-R 活动合同，也不作为实现或验收入口。

```mermaid
flowchart LR
  Report[FactReport / CombinedFactReport: sole final report] --> Result[FactResult]
  Report --> Provider[ProviderAttempt: final identity class]
  Report --> Source[SourceAttempt: final identity class]
  Result --> Hidden[SupportingFact: query + result]
  Hidden --> Result
  Result --> Candidate[ValueCandidate / CandidateEvidence]
  Result --> Attempt[FactAttempt source or provider variant]
  Candidate --> Source[SourceAttempt: final identity class]
  Attempt -->|source variant| Source
  Attempt -->|provider variant, no source| Provider[ProviderAttempt: final identity class]
  Attempt -->|NoInput: query + reason, no refs| NoInput
  Source -->|one-way execution ref| Provider
  Candidate --> View[ViewProvenance: direct path / contribution refs]
  View --> Contribution[Contribution: required inputProvenance]
  Contribution --> ChildView[child ViewProvenance]
  ChildView --> Source
  Ledger[private ordinal ledger] -->|assembly resolves refs once| Report
  Merge[merge / append] --> Report
  Call[ProviderCall: provider + typed input] --> ProviderSPI[KernelEvidenceProvider]
  ProviderSPI -->|supports each typed query| Ledger
  ProviderSPI -->|undeclared candidate| Reject[Reject whole call]
```

`SingleSourcePath` 可直接引用其 `SourceAttempt`；每个 `Contribution` 必须引用一个 `inputProvenance`，不得只保存 role 或可空来源。只有 `SingleSourcePath` contribution 可另行直接引用一个 `SourceAttempt`；嵌套 `CompositeView` 必须通过 child `ViewProvenance` 递归到 leaf，不复制／扁平化 source 引用来绕过 provenance。整个 provenance 图有限且无环；嵌套 composite 合法，回边／自环构造必须拒绝。

投影和合并保留每个输入的**全部** provider attempts 与 source attempts（含 StaticData、无 source、Skipped／Rejected／Failed／Cancelled 及未产候选的来源），按 caller 选定次序展示；不能只从有 candidate 的 evidence 推导节点。report assembly 用内部 transient ordinal 定位本次实际对象后，公开 candidate evidence、`FactAttempt`、`EvidenceLocation`／`ViewProvenance` 和递归 `SupportObservation` 都直接引用最终同名类型。merge 换序和连续 append 不修改输入报告，不重编号，也不基于内容合并相同外观的独立节点；若克隆节点，递归重连全部边。

派生事实的隐藏依赖终态递归汇总为 `INVALID > FAILED > CONFLICT > VALUE`，沿每条 supporting edge 检查全部 children，不以 sibling 的 `VALUE` 掩盖失败。任一 required hidden dependency 为 `FAILED` 时，派生顶层为 `FAILED`、`complete=false`、不可用；仍保留已有候选、支持图、reason、attempt 与 evidence ledger 供解释和诊断。`INVALID` 优先于 `FAILED`；`FAILED` 优先于依赖冲突或已有值。仅在依赖终态允许时才依据既有候选/策略判断 usable value；不能把失败重写为 `NO_CANDIDATE` 或凭 sibling 值变成 `VALUE`。

依赖有异值时顶层对象没有 usable candidate，状态为 `CONFLICT`，但不得丢弃依赖结果。例如 `InitializedObject("init_cred", "cred")` 的 `memberOffset("cred", ...)` 依赖若有两个异值，则顶层 `FactResult<InitializedObjectValue>` 必须为 `CONFLICT`、candidate list 为空，并在 `supportingFacts` 中保留该 member-offset `FactResult` 的两个按值分组候选、各自 provider/source evidence、attempt 和 diagnostic；其它已闭合的 symbol/type-size 依赖也保留。caller 可沿 `result.supportingFacts()` 解释失败，但库不任选依赖值、不创建伪顶层结果，也不要求 caller 预先知道或请求这些依赖。

**F0a-R scope 与坐标合同。** `FactQuery<T>` 的语义身份必须包含不可变 `FactScope`，至少区分 `KernelImage` 与 caller 声明名称的 `KernelModule`；现有不带 scope 的便捷 factory 默认 `KernelImage`，不能凭输入种类改变其含义。一次 `AnalysisRequest` 内，`moduleName` 就是逻辑模块 scope；caller 将不同制品放入同一 `moduleName` 时，库按同 scope 的候选与冲突规则处理，不另造模块实例 ID，也不从字节、hash 或文件名推断制品身份。不同 `moduleName` 与 `KernelImage` 的同名事实彼此隔离，不相互填补缺失或提升证据等级。模块 BTF 类型、ELF 符号与代码地址只在其模块 scope 内归并；模块符号的原始 `st_value` 使用明确的 section-relative 坐标，附节标识与节内偏移，不借用 vmlinux 的 `TEXT_RELATIVE`、运行时地址或跨模块绝对值。F0a-R 冻结上述 Java object 合同、默认值、查询相等性与报告查找/merge 规则；`.ko` ELF/BTF parser 属 F3 后继实现，不为未解析模块伪造事实。

**F0a-R view provenance 合同。** 一个 caller root `ArtifactSource` 可产生多个只读 child view；多个 root/child 也可按 caller 的选择组成一个 view。公共 `ViewProvenance` 是有限、无环、不可变的图：`SingleSourcePath` 直接引用 root 与 child 的 target `SourceAttempt` 并记录有序转换路径；`CompositeView` 记录明确的组合 operation 与有序 `Contribution(role, inputProvenance)` 对象，role 至少区分 `BASE` 与 `OVERLAY`，列表位置给出顺序且不公开 contribution ordinal。每个 `Contribution` 必须有非空 `inputProvenance`；只有该输入 provenance 为 `SingleSourcePath` 时才可额外直接引用其 `SourceAttempt`，若它是 `CompositeView`，必须沿 child provenance 递归解析 leaf，不允许扁平化成对来源的直接边。`Contribution` 不采用 `SourceRef` 或字符串 registry。只读子图可在同一次调用内共享；不建立跨调用 ID、hash、来源摘要或同核认证。每个 root、child 与 composite view 各有可检查的终态；合成树中所选 base 和每个 overlay 都是 required contribution，任一贡献 root/child 失败即使该贡献的属性后来被覆盖，也使该合成 view 的全部候选无效。失败不抹掉不依赖该贡献的独立 view 或 sibling；root lease/read 合同失败使依赖该 root 的未完成 view 失败。为避免 source/provenance 对同一 `SourceAttempt` 的构造环，来源节点先以不可变 root／child 归属关系构造，provenance 作为由这些节点组成的独立 DAG 交给 evidence／view，不能靠可变回填字段建环。

每个候选同时保留最终 view 中被查询值的位置、直接贡献该值的叶位置以及从贡献到最终值的组合/覆盖依据；未贡献最终值的 required overlay 仍在 `CompositeView` 中并影响终态。`SingleSourcePath` 的每步坐标映射明确分为 `EXACT` 与 `CONTAINER_RANGE_ONLY`：slice/ELF section 等经证明的仿射映射才能从 leaf offset 精确回溯 root offset；gzip/legacy LZ4 等解压步骤只可回溯到祖先输入的容器区间，不得声称解压输出的单个字节精确对应某个压缩输入 byte。overlay materialization 同样保留直接贡献位置与合成依据，不伪造一个 root leaf offset。现有单层 `ArtifactByteRange` 与线性 `ArtifactConversionStep` 不足以表达多 DTB/DTBO/ELF FDT 及跨 root overlay；F0a-R 冻结此 Java object 构造校验、路径/组合/坐标/终态语义，具体转换操作在 F1/F2 冻结。

**来源与 provider 合同。** 高层来源使用每类独立的 immutable Java 输入类型：Android boot、ARM64 Image、ELF vmlinux、raw BTF、sysfs BTF snapshot、System.map、kallsyms text、`/proc/kallsyms` snapshot；vendor_boot、DTBO、ELF 内嵌 FDT 和物理来源留 F1/F2 各自专门合同。声明来源家族与库检测到的字节格式继续分开，分区 IMG 是待验的容器字节而非凭文件名选择 provider。公共 `ArtifactSource`/stable `ReadLease` 保留，F0 不添加 Path/URI/PFD adapter。各 provider 继续实现一个共同阻塞接口；caller 显式传 provider instance，不使用 ServiceLoader、动态扫描或全局 registry。关闭 `ProviderProbeCatalog` 的“一个 query kind 只能由一个 provider 回答”假设，改为 provider capability relation；能力绑定 `(provider instance, typed input, query semantics, available source view)`，不得由 query kind 单独推导固定 owner。

**SPI-02 外部 provider 支持裁定（2026-12-05）。** 选择并冻结此前用户批准的“显式外部 provider 受支持并严格验证”。`KernelEvidenceProvider<I>` 的公共实现面保留；调用者显式传入 provider instance 与匹配的 typed input，不使用 `ServiceLoader`、动态扫描、全局 registry 或新增插件 ABI。`supports` 必须同时绑定该 provider instance 与 typed input，并对本次 request 的每个 query 逐项核验；provider 返回任何未声明支持 query 的 candidate 时整次调用按 typed invalid/rejected outcome 拒绝，不丢弃 candidate 后继续归并。`ProviderProbeCatalog` 只表达 capability relation，不假设 query kind 有单一 provider owner。逐文件闭包为 `KernelEvidenceProvider.java`（保留公共实现合同）、`ProviderCall.java`（收敛 provider/input 配对及支持声明）、`ProviderProbeCatalog.java`（收敛为 provider + typed input + query 的能力关系）、`KernelAnalyzer.java`（逐 query 校验并拒绝未声明 candidate）；补 isolated external provider 正向 fixture（已声明并返回 candidate）与反向 fixture（未声明却返回 candidate，必须拒绝）。不改 parser/provider 解析算法；闭包以外文件冻结。

**F0b-R L 级设计：自动依赖与调用内双私有图（2026-12-05；实现闭包与适用本地门已完成；最终独立实现复审 0 blocker／0 important／0 suggestion；本地实现门关闭）。** 本段取代上方 F0 的 `analyze(request,List<ProviderCall<?>>)` 作为普通综合入口、`AndroidBootForAnalysis` 最后顺序及 caller 手写依赖 query/report；保留 F0a-R 的对象报告合同、direct provider、显式 BTF conversion、direct StaticData 显式已验证依赖及纯 merge。此前 F0b 简述和图以本段为唯一实施设计；F1/F2 尚未冻结的 adapter 只接下述内部边界。实现前基线：`KernelAnalyzer` 按 source identity 把现有 `ProviderCall` 分组并行，却以最后一个 StaticData call 特例递归调用且要求顶层显式 `StructLayout/SymbolLookup`；`SourceReader.use`、`ArtifactResolver.streamBtf`、`SymbolImageAccess.useStreaming` 和 StaticData coordinator 各自开关 lease／解析 boot／解压，故同 root 不复用。Git `log --all --` 对这些路径仅有 bootstrap commit `74b0f3c`；当前工作树的 F0a-R 改动是设计基线，不得回退。首轮 3 blocker（`HIDDEN-REQUEST-01`、`PUBLIC-INPUT-02`、`OBJECT-KEY-03`）、2 important、1 suggestion，以及后续复审提出的资源／cleanup 失败粒度、sink 专项范围和 provider report identity closure 均已由独立 critic 定点复审确认 CLOSED；双图＋串行修订旧审查结论保留为历史。实施追踪发现的 caller-only CombinedFactReport 构造与 borrowed MaterialView 传递闭包已按批准合同补齐，并已通过最终独立实现复审（0 blocker／0 important／0 suggestion）；F0b-R 本地实现门关闭状态与适用全门结果见下方实施与本地验证状态。

**F0b-R 实施与本地验证状态（2026-12-06；本地实现门 CLOSED）。** 用户批准当前 F0b-R 实施闭包后，旧综合 analyze overload 与 `AndroidBootForAnalysis` 已删除并迁移仓内 caller；analyzer 采用 private `AnalysisScope`/`QueryPlanner`、材料图与事实依赖图、validated `ObservationBatch`/ledger 及 caller-only projection bridge。外部 provider 按完整 planned query filtered once，并在依赖它的 fact node 归并前调用；同 root 共用一个 lease，所有 root/provider 由调用者线程确定性串行；BTF 观测沿 `ExtractionCoordinator.convert → extractBtf → BtfEvidenceProvider.collect`，`BtfScanCoordinator`、`KernelScan`/records/sink 保持冻结。ObservationBatch 在导入 ledger 前验证支持图与来源/provenance 闭包；失败路径与清理测试覆盖 caller-thread 中断恢复及无报告后材料留存；按批准的 B 聚合语义，坏 boot BTF 保留 raw layout candidate 和失败 attempt、使 layout/object 失败并令 StaticData `NOT_OPENED`，独立 Symbol candidate 保留；另有有效嵌入 BTF 的 initialized-object VALUE fixture 和 root≠leaf 的合法 hidden dependency analyzer fixture。最终全门命令 `./gradlew :api:test :engine:test :android:testDebugUnitTest verifyObjectSourceBoundaries verifyApiJdeps verifyIsolatedConsumers verifyPublicationMetadata --no-daemon --console=plain` 通过：API 72 tests／0 failures／0 errors／0 skipped，engine 284／0／0／33 skipped，Android 11／0／0／3 skipped；source boundary（111 API／45 engine）、`jdeps=java.base`、isolated Java/Android consumers 和 publication metadata 均通过。最终独立实现复审为 0 blocker／0 important／0 suggestion。真实 A301SO/设备门、正式 Maven 发布、GhostLock 集成与 F1/F2/F3 仍未关闭；本地实现门关闭不改变这些状态。

**真实 Java caller 与公共面。** 唯一新增公共输入面为密封、不可变 `KernelInput`（API module），每项持有 caller 给出的同一个 `ArtifactSource` 引用、声明的格式家族及该家族必需的语义参数；首批 factory 为 `androidBoot(source,target,textImageOffset)`、`arm64Image(source,target)`、`vmlinux(source,target)`、`rawBtf(source,target)`、`sysfsBtf(source,target)`、`systemMap(source)`、`kallsymsText(source,space)`、`procKallsyms(source)`。`textImageOffset` 使用现有 `UInt64`，与 `StaticDataInput` 已有合同一致；它表示 caller 声明的内核 text 在 Android boot 解出的 Image 坐标中的无符号偏移。factory 对 null 拒绝；根据已验证 Image 长度做 checked `textImageOffset + 所需范围`，溢出、负向 Java 表示或超出 Image 的读取按现有具名范围失败处理，不通过坐标值推断或探测 boot 格式。text Image 坐标与 BTF target 是事实解释所需的 caller 声明，不是 boot parse、decompress 或依赖执行指令。相同 source 引用可在输入列表中重复以请求不同明示 view；相同 root 的互斥格式声明若不能由实际字节同时成立，分别给相应 child 格式终态，不静默改路由。`KernelAnalyzer.analyze(AnalysisRequest, KernelInput...)` 是普通阻塞入口，返回 `ExtractionOutcome<CombinedFactReport>`；需要显式外部 provider 时用 `analyze(request,List<KernelInput>,List<ProviderCall<?>> externalCalls)`，其中 external call 仍绑定自己的 typed input。内置 BTF/Symbol/StaticData 由 analyzer 按输入能力和 query 自动调用，caller 不列 provider、转换步骤或依赖 query；不使用全局 provider registry。旧 `analyze(request,List<? extends ProviderCall<?>>)` 删除并迁移仓内 caller/test/sample，避免它继续承诺无法共享材料的第二综合入口；直接 `provider.extract(request,typedInput)` 和 `KernelExtractors.merge(request,reports)` 不变。Java 泛型擦除下 varargs 与三参形式明确区分，不新增 public `AnalysisScope`、material、plan、thread、Future、callback 或进度 handle。现有上方示例与本段签名一致；具体实现若发现 factory 名调整需要先定点更新本段。

例如 caller 只声明所要的顶层事实及同一 root；不请求 `StructLayout` 或 `SymbolLookup` 依赖，不构造 `BtfMaterial`／`AndroidBootWithFacts`，也不排列 StaticData：

```java
ArtifactSource bootBytes = /* caller-owned, stable lease source */;
var cred = FactQuery.initializedObject("init_cred", "cred");
var taskCred = FactQuery.memberOffset("task_struct", "cred");
var wanted = AnalysisRequest.of(cred, taskCred);
var boot = KernelInput.androidBoot(bootBytes, BtfTarget.AARCH64_LE, UInt64.fromBits(0));
ExtractionOutcome<CombinedFactReport> outcome =
        KernelExtractors.analyzer().analyze(wanted, boot);
if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
    FactResult<FactValue.InitializedObjectValue> value = done.report().result(cred);
    // Inspect state, complete, candidates, attempts and supportingFacts before use.
}
```

**私有 planner、材料键与状态。** 每次调用新建唯一 `AnalysisScope`；其材料侧 `MaterialGraph` 内的 `IdentityHashMap<ArtifactSource,RootPlan>` 只按 Java `==` 归 root。不同 `ArtifactSource` 实例即便 `equals`、路径、名称、字节全同也绝不共享 lease、材料或 attempt；同一个对象实例的一次调用只 `openRead` 一次，取一份 stable `ReadLease`，不跨调用缓存。每 root 一个 lease 的所有访问均在调用者线程串行；现有 `ReadLease` 未声明并发安全，不能因不同 child 误判可并发。同 root 的声明型 view 与转换缓存键为 `(root 引用身份, 父 view 身份, conversion kind, 完整不可变参数)`；只比较本次 scope 的参数值，不以内容推断等价。每节点一份终态与只读结果，状态依次为计划中／运行中／成功或具名失败；单 owner 完成一次，后继只能在终态后消费。根、child 与（F1 后）composite 独立终结；请求同一转换的两个消费者共享已完成 node 与只读 reader/index，不重复 boot header parse、slice、gzip/LZ4 decode 或 materialization。只保留仍有下游消费者的 scratch/index，最后消费者离开后按资源栈释放；大 Image 用既有 streaming/scratch，不把完整镜像提升为 public object 或强制常驻。BTF 表定位/索引、Symbol 索引各按其实际复用参数独立缓存，不把坏 BTF child 扩大为整个 Image 失败。报告只拷贝不可变值、位置和 provenance，不引用 live reader。

`QueryPlanner` 在事实侧 `FactDependencyGraph` 中对每个顶层 `FactQuery` 根据类型、scope、verification 和已声明输入生成有限 DAG。每次综合调用同时冻结不可变 `callerRequest`（精确为 caller 传入的 `AnalysisRequest`）和私有 `plannedRequest`。`plannedRequest.queries` 按稳定首次发现顺序包含 caller 顶层 queries，随后按 caller query 顺序递归展开每个 object 的 exact hidden dependencies；按 `FactQuery` 的值语义去重，保留首次出现的原 `FactQuery` 对象，不重建或仅按名字去重。hidden dependency query 只作为内部调度／provider 观测请求：最终 `CombinedFactReport.request` 与最终 `FactReport.request` 必须逐项、逐序与 `callerRequest` 完全相等（沿用并覆盖现有 `CombinedFactReport` request equality 合同）；hidden queries 只可出现在 `SupportingFact` 依赖图，不出现在最终 report 的 `request`、顶层 `entries` 或 `result(query)` key。各内置 provider 仅收到其 capability relation 过滤后的 `plannedRequest` 子集，且一次综合内部 observation 不先构造受 exact-request 校验的公共 `ProviderFactReport`：它将逐 query 的 provider/source observation 直接写入本调用唯一 ledger。这样各 provider 无需伪装其报告 request 等于完整计划，也没有第二报告权威；direct provider 路径仍按原 `ProviderFactReport` 合同执行，不改变。

普通 BTF/Symbol 查询连接能回答它的全部候选 view；`InitializedObject(scope,symbol,type,policy)` 私下生成恰好同 scope/policy 的 `StructLayout(type)` 与 `SymbolLookup(symbol,TEXT_RELATIVE)` 依赖，两者可被多个 object 复用。每个显式外部 `ProviderCall` 在一次 `analyze` 中最多调用一次：analyzer 以完整 `plannedRequest` 为输入，对绑定到该 call 的 provider instance 与 typed input 逐 query 执行 `supports(provider,input,query)` 过滤，保留 planned 顺序；仅当过滤后非空，才据该有序 query 子集构造一次 `AnalysisRequest` 并调用 provider。该次返回的 `ProviderFactReport.request` 必须与传入的非空子 request 逐项逐序完全相等。不得先用 caller 顶层子集调用，再另用 hidden 子集调用，也不得让一次 top-level observation 重复进入 ledger。若支持子集为空，不构造空 `AnalysisRequest`、不调用 provider；仅为该外部 call 记录 `ProviderAttempt(NOT_APPLICABLE)`，不伪造 `SourceAttempt` 或 query attempt。非空时，整份报告须 exact 匹配该子 request，且其 `FactGraph` 必须整体通过该 request 与图边/引用的合同校验。任何 request 外 query，或任何不在支持子集／`supports=false` query 上绑定的 candidate、attempt 或 source observation，均使整次调用 `Rejected`，不可丢弃后继续归并。验证通过后，报告中 top-level 与 hidden query 的全部 observations 只导入调用内 ledger 一次，不直接 merge 该 planned report；导入必须保留完整的 identity closure：可原样保留已验证、不可变的对象节点，或一次性克隆并重连其 candidate、source、attempt、`SupportingFact`、`DependencyLink` 等所有对象引用，禁止拆成脱离图的值。只把对应 planned node 的 validated observations 挂入 ledger；hidden query 不成为最终顶层 entry，但其 `SupportingFact` 递归引用必须在最终 caller-only `FactReport` 图中闭合。故 provider 只声明 top-level query 时仍可贡献 top-level 事实；不声明某 hidden query 表示该 provider 不参与，内置或其它外部 provider 仍可回答，无人支持时 object 按标准 unavailable/no-candidate 语义形成结果。未知输入无法接入内部材料图，不假设外部 provider 能共享 root、lease 或转换；若其自行读取同一 source，该额外 open 不纳入内置“一 root 一次”保证。

planner 为隐藏依赖定义两类私有 key，不能把 owner identity 混进共享节点 key。`DependencyNodeKey` 是完整 dependency `FactQuery` 的值语义（至少覆盖该 dependency query 自身的 semantic identity、scope、verification、dependency kind、typeName 或 symbolName、addressSpace；此处 query identity 绝不是 owner `InitializedObject` 的 identity），不得退化为 name/size；相同完整 dependency query 共享一个 node，不同 scope 或 verification/policy 自然得到不同 node。`ObjectDependencyEdgeKey` 是 `(owner InitializedObject query, dependency kind)`，每个 InitializedObject 对自己的 layout 与 symbol dependency 各保留独立 edge，edge 明确指向对应 `DependencyNodeKey` 的 node。即使多个 object 共享相同 dependency node，它们仍有不同 owner edge；object 只消费自己两条 edge 指向节点的候选。禁止事后在全局候选表按 `name + size == 1` 查找绑定。共享 node 内的多个来源/provider 候选全部保留并按既有 conflict 规则处理；不同 scope/policy 的 node 互不混用。`FactQuery` 值语义去重只决定相同查询 observation 共用一次 planned query，不合并 owner edge，因此共享依赖观察不会抹掉每个 object 的独立归属。

**双图 owner 与唯一桥接。** `AnalysisScope` 拥有两张不同的调用内私有图，不抽象成同一个 `Graph<Node>`。`MaterialGraph` 以 `ArtifactSource` 引用身份及完整转换参数为键，拥有 root lease、container parse／slice／decompress、child `MaterialView`、scratch／index、位置映射、各 material terminal 与逆序 cleanup；其中没有 `FactQuery`／`FactResult`、candidate 或 verification。`FactDependencyGraph` 以完整 `FactQuery` 值为节点身份，拥有 caller／hidden fact node、`DependencyNodeKey`、`ObjectDependencyEdgeKey`、candidate／attempt／state／`SupportingFact` 及调用内 observation ledger；其中没有 lease、reader、scratch、decoder 或材料清理权。两图唯一的生产桥是内置 provider execution：短期借用只读 `MaterialView`，将校验过的 `ObservationBatch`／observations 写入对应 fact node／ledger，随后释放借用；外部 provider 仍只走独立 typed input 与已验证报告导入，不取得 `MaterialView`。材料失败按已有来源／事实 attempt 语义映射，`FactResult` 不持有 live material。投影前闭合事实图及所有引用边，释放材料图后 immutable report 仍自足。上述四个名称只是候选私有职责名，可由 `AnalysisScope` 内部文件和少量私有 record 实现，不冻结四个类。无 public `Context`／`Layer`／`Requirement`／registry、通用 `GraphNode` 基类、字符串节点注册表或动态 planner DSL；F1/F2 分别增加 material adapter 与 fact provider，不混图。

**实施闭包补丁：caller-only report 投影与材料借用 seam（本次待复审）。** 现有 `CombinedFactReport.merge(request, reports)` 的 exact-request 检查必须保持原样；它不能用 `plannedRequest` 的 provider reports 直接形成 caller-only report，且私有构造器目前只接受一个完整 request 键集。增加最小 API 内部 seam：新增单一职责 `CombinedFactReportProjectionBridge`，其内部用途入口接收 exact `callerRequest`、producer、按 caller query 顺序且键集合恰等于 caller request 的最终 `FactResult` map，以及已验证 graph root 的 provider/source attempts。Java package-private 构造不可跨 Java package 或 Gradle module 调用；因此 bridge 与 `CombinedFactReport` 放在同一 Java package，作为单独的 internal-named bridge type，供 engine module 调用。`CombinedFactReport` 只将现有构造器可见性从 private 收敛为 package-private；不增加该类型的 public callable method，也不更改 `merge` 校验。该 bridge type/方法虽需跨 module 可见，明确属于 `api` 实现接缝，标记为 internal/unsupported-for-callers，并纳入 API surface 检查的唯一新增例外；不是新增 caller 业务入口。构造仍经过同一个 `CombinedFactReport` 构造校验：query 数量/键覆盖精确 caller request、FactGraph closure、acyclic `SupportingFact` 与 source→provider identity。planner 只能把 caller query 的最终结果放入顶层 map；hidden dependency 仅从 caller result 的 `SupportingFact` 递归到达。构造前对 ledger 根与 projected roots 做 identity-closure 检查；允许保留不可变已验证节点的原始引用，或只做一次完整图克隆并重连 candidate/evidence/source/provider attempt/fact attempt/`SupportingFact`/`SupportObservation`/`DependencyLink`/`ViewProvenance` 全部边。禁止把这些对象拆成独立值后重建并留下悬空或身份错边。构造出的 report 必须在 `MaterialGraph` 释放后独立可读；不得引用 lease、reader、view、decoder、scratch 或 material owner。direct `CombinedFactReport.merge`、`append` 与 direct provider exact-report 合同完全不变。该 seam 是跨模块内部构造桥，不新增 caller 工作流；唯一需改的既有公共类型文件 `CombinedFactReport.java` 只收敛私有构造器可见性，不增加 public 方法或改现有公开行为。

**材料借用接缝与所有权。** `AnalysisScope`/`MaterialGraph` 是 analyzer 路径唯一 owner：一次 `ArtifactSource.openRead` 创建一个 `SourceReader`/lease；MaterialGraph 准备并持有可复用的 root/child `MaterialView`、必要 decoder、mapping、scratch 与 index，直到所有同步借用返回并按消费者计数释放。新增的 `MaterialView` 是 engine 内部、只读、无 close/retain/owner-transfer 能力的借用视图；有效期仅限当前串行 coordinator/provider 调用栈，不得存入 coordinator 字段、候选、attempt、report、异步任务或缓存到下一次调用。真实 BTF 抽取链是 `EngineBridge.extractRawBtf → ExtractionCoordinator.convert/extractBtf → BtfEvidenceProvider.collect`；analyzer borrowed BTF seam 落在 `ExtractionCoordinator.convert`，令其接受借用的 `ArtifactResolver`／已准备 BTF table/view，并继续由 `extractBtf` 与既有 `BtfEvidenceProvider` 收集 observations。`BtfScanCoordinator` 只服务 `KernelScan` sink/`AnalysisSummary` 路径，不加入 F0b borrowed coordinator 闭包，`KernelScan.scan`、records、sink 及其 owner/cleanup 语义冻结。`SymbolExtractionCoordinator` 与 `StaticDataExtractionCoordinator` 各增加 analyzer-only borrowed-view 路径，分别消费同一 boot Image 的 Symbol child、StaticData Image view；这些 analyzer 路径不得调用 `SourceReader.use`、`SymbolImageAccess.useStreaming` 的 owner/close 入口，也不得再次打开 source 或重新解压。`ArtifactResolver` 与 `SymbolImageAccess` 将“准备/持有转换材料”与“在既有 view 上借用读取”拆开；借用者只可调用受限读取/索引操作，owner 在最后借用退出后清理 scratch/index/decoder，最后关闭 root lease。direct provider 路径保持 owner 模式：BTF/Symbol/StaticData 的原直接入口仍各自在现有 owner 边界获取并关闭资源，BTF 仍走 `EngineBridge.extractRawBtf → ExtractionCoordinator.convert/extractBtf → BtfEvidenceProvider.collect` 原链，不接受 analyzer 的 borrowed view，也不改变 direct report/attempt 语义。禁止 coordinator/provider 关闭或延长 `MaterialView` 生命周期；禁止 direct owner 将借入 view retain 到返回之后。

**参考项目双向对照（本次修订）。** 从本批职责反查：drgn 的 [Program](https://drgn.readthedocs.io/en/latest/api_reference.html) 提示一次分析有明确 owner；本设计由 `AnalysisScope` 拥有调用内资源，但 report 是离线不可变候选图，不复制 live `Object` 或同名对象任意 winner。Volatility 3 的 [automagic／layers](https://volatility3.readthedocs.io/en/develop/volatility3.framework.automagic.html) 区分材料层叠和 requirement 满足，支持两图分离；本批 query 已由 caller 明示，不复制可变 `Context`、字符串 layer registry 或 automagic。CLE 的 [Loader／Backend](https://docs.angr.io/en/stable/core-concepts/loading.html) 提示 root→child adapter 与事实读取分工；本批仅缓存一次调用的显式转换，不复制自动依赖加载、rebase、完整 binary cache 或 hash。反向检查：双图避免通用节点同时承担材料生命周期和事实候选；串行执行足以满足一次调用内复用与确定终结，不需要第二调度抽象。三者的 Python／C 扩展或 Python 装载框架面向 live memory、可变分析上下文或进程二进制装载，与本库 Java object API、Android/JVM 阻塞调用和调用内 lease 模型不适配，不能直接复用现成库／组件；本次不新增依赖、复制代码或改变许可。

本次新增 seam 也按同一对照收敛：drgn 的 `Program` 提供单一 owner 语境，映射为 scope 只持有 lease/material，coordinator 只在同步调用中借用 view；Volatility 的 Context/layer 可变状态不适合复制，因此本设计不让 coordinator 自己注册、持有或释放材料；CLE 的 parent/child loading 关系映射为 MaterialGraph 持 child view 与转换生命周期，读取结果只向 FactDependencyGraph 写入闭合 observation。三者均不提供 caller-only report projection 的可照搬 Java API；投影只由本库内部 bridge 完成，沿用 FactGraph 与 CombinedFactReport 现有校验，不建立第二报告权威。

先分别完成 BTF 与 Symbol 观测及归并，再检查精确依赖节点的 `usable()` 与冲突；只有依赖有效才从同 root 的 decoded Image 读静态字节。两个依赖候选冲突时，依赖 `SupportingFact` 保留该 exact node 的全部 candidate/source/method，object 按既有 `INVALID > FAILED > CONFLICT > VALUE` 优先级为不可用，绝不 first-success；缺 layout、symbol、映射或 no-source 分别留下原有具名终态。

**调度、展示与失败闭包。** 首批完全由调用者线程确定性串行执行：先冻结完整 plannedRequest，再按依赖的稳定拓扑运行 root／material／内置 provider／fact node 及 external call；同级以 caller `KernelInput` 输入顺序、query 顺序、外部 `ProviderCall` 输入顺序打破平局。external filtered call 在依赖它的 fact node 归并之前运行，每个 call 仍最多一次；依赖终态到达后才运行后继。同 root 与不同 root 均不并行；不创建 `ExecutorService`、`Future`、worker 或虚拟线程，不预建调度 hook。根、child、provider、query 先按 caller 输入顺序与 query 顺序分配稳定展示槽，外部 calls 按传入顺序；执行先后只填槽，不能改变按值归组、状态、证据等级或冲突判定。调用输入换序时事实语义（typed 值集合、state、complete、支持关系）等价，展示顺序按新的显式选择稳定。F1 的多 DTB/entry 必须由 caller 选 base、entry 与 overlay 顺序；跨 root `CompositeView` 只按该显式选择形成有序 required contribution，任何贡献 child 失败即使属性后来被覆盖也令该合成 view 无效；不影响不依赖它的 sibling/独立 view。共同 root 的 open/read/size 稳定性或短读合同失败使该 root 所有尚未完成的 child 失败，已完成且不再访问 root 的独立证据可保留；尚未闭合的来源候选作废。BTF child 腐坏不抹同 Image 已独立完成的 Symbol。普通 provider 在其 report/attempt 中产生的 `RESOURCE`、`Rejected` 及其它 provider-local terminal 依现有规则局部化，不升级成 scope 硬失败；这与请求非法或 provider capability/output contract violation 导致的调用级 `Rejected` 不同；scope 自身无法创建 lease、material 或 scratch 等 `RESOURCE` 是顶层 `Failed(RESOURCE, stable-code)`，`CLEANUP` 与 `INTERNAL_INVARIANT` 也是顶层 hard `Failed`。请求构造非法或 provider 合同违约为 `Rejected`；来源局部失败仍可 `Completed(report)` 且事实失败／不完整。cleanup 与 cancel 同时发生时，内部 `Throwable`／suppressed 信息用于选择 cleanup 优先级及诊断，但不承诺公开异常 cause 链；公开只观察稳定的 `Failed(CLEANUP, stable-code)`，并恢复调用线程 interrupt flag。E4b 已批准的 source-contract 语义保持不变：direct `AndroidBootWithFacts` 与 analyzer 使用的 boot input 均将 source IOException 表达为 `Completed(report)` + `READ_FAILED`，source contract violation 仍为无报告 `Failed(COORDINATION,input.source_contract)`；scope 的资源/cleanup 终态不重写这一区分。中断在打开、读取、转换、provider 调用、事实投影之间的确定性边界及已有 stream checkpoint 响应；遇中断停止后续调度，在当前线程退出当前借用后逆序释放 decoder/native frame、mapping、scratch/channel、root lease，清理期间暂存并恢复调用线程中断标志；没有 join 阶段。direct parser 若现有实现没有后台任务则保持原状。F0b analyze 专项不增加 sink，也不把 sink 抛错纳入其 fault matrix；`KernelScan` 现有 sink 回归独立保留且不受本设计改动。无 reader、decoder、scratch 或 lease 可在返回后存活。跨 root 并行仅在未来外部 profiler 证明必要后另行设计、验证，非 F0b gate。

**owner 与保护。** caller 拥有 `ArtifactSource` 对象；scope 的材料图拥有各 root 的 lease、材料节点与清理栈，material node 借用父 reader，内置 provider 短期借用只读 view，fact node 只收已校验 observation，单独的 scratch owner 到最后消费者离开才关闭；`SourceReader.use` 的“每 provider 开关 lease”需在综合路径变为 scope 借用入口，direct 路径仍自行拥有 lease。所有边界用 checked offset/length 算术，短读、非法 size、超过已证格式边界、解压膨胀、循环依赖、深度和实际分配失败给具名失败；沿用已批准的流式和选择性索引保护，不新设会拒绝正常大小内核的任意固定额度。没有来源 hash/ID/同核认证或路径比较，不公开 deadline；caller 保证不同 root 同核并负责自己的调度/超时。decoder owner 只在 Code/F0c 或后继 adapter 真正使用时创建；F0b 不引入 Code fact 或改变 JNI。

```mermaid
flowchart LR
  Caller["caller: typed queries + ordered KernelInput"] --> Analyze["blocking KernelAnalyzer: caller thread"]
  Analyze --> Scope["one-call AnalysisScope: serial schedule + cleanup"]
  Scope --> Material["private MaterialGraph: source identity + full conversion parameters"]
  Material --> Roots["root lease: open/read once"]
  Roots --> Conversion["container parse / slice / decompress"]
  Conversion --> Views["read-only child MaterialView + mapping + material terminal"]
  Views --> BtfPath["ExtractionCoordinator.convert (borrowed ArtifactResolver/table/view) → extractBtf → BtfEvidenceProvider.collect"]
  Views --> SymbolCoordinator["SymbolExtractionCoordinator: borrowed view"]
  Views --> StaticCoordinator["StaticDataExtractionCoordinator: borrowed Image view"]
  Material --> Cleanup["scratch / index / reverse cleanup"]
  Scope --> Facts["private FactDependencyGraph: full FactQuery value"]
  Facts --> Nodes["caller + hidden nodes / exact keys + owner edges"]
  Views --> Bridge["built-in provider execution: validated ObservationBatch"]
  BtfPath --> Bridge
  SymbolCoordinator --> Bridge
  StaticCoordinator --> Bridge
  Nodes --> Bridge
  Bridge --> Ledger["fact nodes + single observation ledger"]
  Analyze --> External["explicit external ProviderCall: own typed input, filtered once"]
  External --> Validate["validate whole ProviderFactReport"]
  Validate --> Ledger
  Ledger --> CloseFacts["close fact graph + reference edges"]
  CloseFacts --> ProjectionBridge["internal CombinedFactReport projection bridge"]
  CloseFacts --> Release["release MaterialGraph before return"]
  Cleanup --> Release
  Release --> ProjectionBridge
  ProjectionBridge --> Projection["caller-only immutable FactReport projection"]
  Projection --> Report["CombinedFactReport / ExtractionOutcome"]
  Report --> Caller
  Views -. "F1/F2: separate material adapters later" .-> FutureViews["caller-selected composite view"]
  FutureViews -. "future fact providers" .-> Bridge
```

**资源与依赖时序（同一 boot）。** `openRead → parse boot once → slice → decode Image once → BTF child/provider observations → Symbol child/provider observations → close exact hidden layout/symbol fact nodes → StaticData read from same Image → close fact graph/reference edges → release material borrows → reverse close scratch/channel/root lease → project immutable report → return`；无 StaticData 可在依赖前读。各 root 依 caller 顺序与稳定拓扑串行推进；如 hidden fact 需外部 observation，则在归并前插入其一次 filtered call。展示顺序由槽固定，无 join。中断按上述确定边界停止尚未开始的节点并在当前线程清理。F1/F2 仅在另批完成 adapter 设计和验证后，分别增加 material adapter 和 fact provider，并将 provenance 接到对应边界；F0b 不预先实现 DeviceTree/PhysicalLayout。

**逐文件实施闭包（按批准闭包实施并验证）。** `api/.../KernelInput.java` 新增上述唯一公共 root 输入；`api/.../StaticDataInput.java` 删除仅供 analyzer 的 `AndroidBootForAnalysis`，保留 direct `AndroidBootWithFacts`；`api/.../CombinedFactReport.java` 仅将 private constructor 收敛为 package-private、保留同一验证路径，`merge`/`append`/request equality 不变且不新增 public method；新增同 package 的 internal-named `CombinedFactReportProjectionBridge.java`，作为 engine 可调用的唯一 caller-only 构造 seam，其 internal 标记和 API surface 检查例外必须明确；`engine/.../KernelAnalyzer.java` 替换旧 List<ProviderCall> 综合签名、特例和分组，调度 planner/scope、外部 provider 校验、FactDependencyGraph 投影与材料 owner 终结；`engine/.../KernelExtractors.java` 只为内置 provider 增私有 view 借用接线，direct/merge 签名不动；`engine/.../internal/session/{AnalysisScope,QueryPlanner,SourceReader,MaterialView}.kt` 建两类私有职责：MaterialGraph 的 root/转换/终结/cleanup owner 与 FactDependencyGraph 的完整 query key、`DependencyNodeKey`/`ObjectDependencyEdgeKey`、candidate/attempt/state/SupportingFact 及 owner→exact-node 边；`MaterialView` 是无 close/retain 的只读借用值，不得越过同步 coordinator 调用；可合在 scope 文件并用少量私有 record，不要求新增四个类；只通过只读 MaterialView→已校验 ObservationBatch 桥接；`engine/.../internal/input/{ArtifactResolver,SymbolImageAccess,ScratchImage}.kt` 拆分 owner preparation/cleanup 与已准备 view 的 borrowed read/index 操作，保留原 parser 算法；实际 compact BTF analyzer 借用链只改 `engine/.../internal/session/ExtractionCoordinator.kt`（`convert` 接受 borrowed `ArtifactResolver`/已准备 table/view，并沿 `extractBtf` 调用既有 `BtfEvidenceProvider.collect` 形成 observations）；不得把 `BtfScanCoordinator.kt` 列入 F0b 必改闭包，它仅承载 `KernelScan` sink/`AnalysisSummary` 旁路，`KernelScan.scan`、records、sink 与其资源 owner 全部冻结。`engine/.../internal/symbol/SymbolExtractionCoordinator.kt` 与 `engine/.../internal/staticdata/StaticDataExtractionCoordinator.kt` 的 analyzer borrowed-view 路径各接收既有 view，不调用 `SourceReader.use` 或 material owner close/streaming owner 入口；direct 路径仍由现有 owner 边界拥有并关闭资源。StaticData coordinator 必须接收每个 `InitializedObject` 的 exact layout/symbol node edge，并在 node 内聚合完整候选，禁止全局 name/size 查找；`android/.../AndroidKernelExtractors.java` 仅将综合 facade 转发到新入口；`samples/java-consumer`、`samples/android-consumer` 及对应 API/engine/Android tests 迁移真实 caller 与注入 fault fixtures，包括 caller-only report bridge 的精确 request/键集合/identity closure、材料 close 前后可访问性与 no-retain、真实 BTF 借用链只触达 `ExtractionCoordinator.convert/extractBtf` 和 `BtfEvidenceProvider.collect`、BTF direct/analyzer 两路径共用事实算法但分别 owner/borrow、Symbol/StaticData 共用 root/view 的 open/decode 计数、direct owner 与 analyzer borrower 生命周期，以及同 type 不同 scope、同 symbol 不同 verification/policy、多个 object 共享 `DependencyNodeKey` 但各保留独立 `ObjectDependencyEdgeKey`、node 内多来源冲突完整保留；同时断言现有 `KernelScan` scan/records/sink 回归合同保持，不新增 F0b sink fault 专项。若依赖查找要求触及其它 production 文件，先扩本表并重新审查；`api` 的 `FactQuery` 值相等合同或 `CombinedFactReport` request equality 需调整时，必须把确需修改的公共类型加入本闭包；parser/provider 的事实算法、`KernelScan` 原始流和 F1/F2/F0c/F0d 代码均冻结。

**实施后验证矩阵（已运行适用本地门；真实输入与设备专门门仍按证据状态标记）。** 黑盒 Java/Android isolated consumer：只给 `InitializedObject` 顶层 query 与一个 boot，最终 Combined/FactReport 的 request 与原 caller query 列表逐序相等；hidden `SupportingFact` 可访问且 hidden query 不在 request/entries/result key；验证现有 CombinedFactReport request equality，并覆盖重复 query/value-equal 首次保留对象。caller-only projection bridge 专项断言 public `merge(request,reports)` 仍拒绝非 exact request；bridge 只接受 caller key 的精确有序投影并复用 CombinedFactReport 构造校验；遗漏/额外 key、request 顺序/值不符、悬空 identity、错绑 source/provider、循环 supporting graph 均不能产出 report；正例在 ledger 与最终 report 中递归遍历 candidate/evidence/source/provider attempt/fact attempt/SupportingFact/SupportObservation/DependencyLink/ViewProvenance，验证身份闭包，并在材料图关闭后继续读取所有值与支持链。provider observation 测试确认内置 provider 只收 capability 过滤后的 planned 子集、内部不构造公共 ProviderFactReport、direct provider exact request 合同不变；外部 provider 验证每个 ProviderCall 最多调用一次、以完整 plannedRequest 按 provider+typed input 的 supports=true 过滤且保留顺序、非空才构造一次 AnalysisRequest、返回 request exact equality、top-level 与 hidden observations 仅导入 ledger 一次并最终 caller-only 投影；支持集为空时不构造空 request、不调用 provider，仅产生 NOT_APPLICABLE ProviderAttempt 且无伪造 source/query attempt。仅声明 top-level 可贡献 top-level；声明 exact hidden query 可贡献 dependency；不支持 hidden query 的外部 provider 可跳过该项，由其它 provider 回答或按 unavailable/no-candidate 形成 object 结果；只有其 request 越界或实际返回 supports=false/子 request 以外绑定的 candidate、attempt、source 才整次 Rejected。identity closure 正例断言导入及最终递归 SupportingFact/DependencyLink 的对象边闭合、引用身份按保留/重连规则一致；畸形 ProviderFactReport 的悬空/错绑引用在导入前校验并导致 Rejected；另断言若实现仅复制值而断开有效引用则该正例失败，不把实现缺陷伪装成 provider 输入拒绝。任意输入顺序比较事实语义、各自选定顺序下完整展示稳定；direct BTF conversion/direct StaticData 显式依赖/纯 merge 保持。白盒计数 fixture：同一 source identity 的 boot open/header parse/decompress/material 各恰一次，多 child/重复转换参数复用；`equals` 相同但不同实例不复用；BTF analyzer 借用路径精确覆盖 `ExtractionCoordinator.convert` 接收 borrowed `ArtifactResolver`/table/view 并由 `extractBtf` 调用既有 `BtfEvidenceProvider.collect`；direct BTF 仍沿 `EngineBridge.extractRawBtf → ExtractionCoordinator.convert/extractBtf → BtfEvidenceProvider.collect` 由原路径 owner 资源。`BtfScanCoordinator` 不进入 F0b analyzer seam，`KernelScan.scan`/records/sink 保持既有合同；Symbol 与 StaticData analyzer borrowed-view 路径读取同一已准备 view、不再 open/parse/decompress、不 close/retain，direct owner 路径各自在原调用边界关闭；强制借用回调退出后 owner 可正常逆序关闭，故障/取消时借用退出先于清理。`SourceReader` 与 `MaterialView` 不可从 analyzer scope 返回、保存进报告或被 direct provider 接管。`equals` 相同但不同 source 实例不复用；同 root 与不同 root 均在调用者线程按输入顺序和稳定拓扑串行，外部 call 也按输入顺序最多一次；无并发访问、线程创建或 join。依赖 fixture：同 type 不同 scope、同 symbol 不同 verification/policy 产生不同 `DependencyNodeKey`；多个 object 对共享 `DependencyNodeKey` 各自保留独立 `ObjectDependencyEdgeKey`；多个 source/provider 候选在 node 内完整保留并冲突；object 只消费自身 edge 指向的 node；缺 layout/symbol/映射、坏 BTF 不抹独立 Symbol、root 读失败只影响其未完成 child、sibling child 失败不抹独立 view；F1 后再以 vendor_boot base＋另一 root DTBO overlay 检查 required 一侧失败、覆盖位置与顺序。fault fixture：零/一/上限附近及深事实 DAG、材料转换循环检测、短读、checked 溢出、OOM、在打开／读取／转换／provider／投影边界及已有 stream checkpoint 中断、cleanup 与 cancel 同时发生的稳定公开终态、所有 reader/decoder/scratch/lease 终结且无返回后访问；另断言报告释放材料图后仍可独立访问全部值／位置／provenance／SupportingFact，FactResult 不持 live material；不含 F0b sink 抛错专项，`KernelScan` 既有 sink 回归照常独立执行。parser corpus 保留坏 boot/ELF/BTF、gzip/legacy LZ4 与 compact kallsyms 的独立 expected，不由 planner 自算 oracle。真实 A301SO boot 以已登记 fingerprint/版本/request 对拍 BTF、Symbol、StaticData 值、state、source/provenance 与资源计数；缺真实输入时标 `NOT_RUN`，不得以 build 代替。适用 API/engine/Android、source boundary、jdeps、隔离消费者与 publication metadata 门已在用户批准实施后执行；正式发布、GhostLock、物理设备另有门。

**作者自检与定点复审。** 自检沿真实 Java caller 核实：旧 `analyze(request,List<ProviderCall<?>>)` 删除并迁移仓内调用者；新 `KernelInput` factory 仅使用现有 `UInt64 textImageOffset`，与 `StaticDataInput` 合同一致，坐标范围用 checked 校验；一次 scope 仅内置 root 共用一个 lease，外部 provider 独立且逐 query 声明，缺少能力不会被误判为合同违约；root、child、sibling 的失败影响范围和当前线程逆序关闭顺序均有定义，E4b source-contract 语义不变；F1/F2/F0c/F0d 仍为非目标。hidden query 使用 `FactQuery` 值语义稳定去重，最终 request 只投影 caller queries；对象以独立 `ObjectDependencyEdgeKey` 绑定完整 `DependencyNodeKey`，owner 不进入共享 node key，scope/policy 不同不共享节点，多个候选保留。补丁闭包增加 caller-only projection bridge，保留 public merge 的 exact equality；`CombinedFactReport` 不新增 public method，跨 module bridge 标为内部且由 API surface fixture 约束；BTF/Symbol/StaticData 的 borrowed-view 路径不取得 owner/close 权，direct provider 路径仍自行开关 lease；report 输出不持有 MaterialView、reader 或 scratch。测试覆盖 ledger/report identity closure 与 direct/analyzer owner-lifetime 对偶。前版已关闭 finding 及双图＋串行复审结论只属于各自审查版本，不能代替本次针对新增构造 bridge、可见性边界和 coordinator 借用闭包的复审；本次待非作者独立定点复审。用户批准、生产实施、产品门与真实输入结论均尚未发生。

**Code 共同事实边界。** Capstone 与现有原始范围 scan 保留。AArch64 word/operand 或某条 GhostLock site 本身不能证明 `MemberOffset(type, member)`、`TypeSize` 或具名 symbol。Code 只有在另批定义了与 GhostLock/CVE 无关的 typed semantic recipe、site binding、坐标规则、歧义终态和独立 oracle 后，才可为与 BTF 相同的 `FactQuery<T>` 产生候选；同值可形成 cross-method evidence，异值保留冲突。没有该证明时 Code 对共同事实返回 `UNSUPPORTED/NO_CANDIDATE`，只经 `scanCode` 交付原始记录。GhostLock 仍自行决定 43499/98260 路径、SP_EL0 含义、函数窗口和 profile 后处理。F0 不能为了展示跨 provider 同事实而硬编码 A301SO 或某个 CVE recipe。

**分批与文件边界。** F0 不作为一个大提交实施：

1. **F0a-R 公共查询/结果/scope/provenance 与旧报告 API 删除。** 冻结无 caller key 的 `FactQuery` factory、`AnalysisRequest.of`、唯一 `FactResult/FactReport`、`SupportingFact` 解释图、scope、view provenance、坐标与双位置证据；直接把 `ProviderAttempt`／`SourceAttempt` 收敛为无回边引用身份节点，改 `CandidateEvidence`／`FactAttempt` 为对象引用，并同批删除 `MergedReport`、`RecognitionReport`、`ProviderAttempt.Completed/Stopped`、旧 `ProviderCallSummary`／`CandidateResult`、`ExtractionReport`、`ProviderExtractionReport`、`KernelReport`、`ProviderReportQueries`、`DerivedFactResult` 与仅服务旧报告的投影/桥接。迁移所有本仓库报告消费者、`AndroidKernelReports`、engine merge/append 与样例，更新 release notes；内部 `KernelRecord` 流式 ordinal/ref 保留。direct/provider report 的泛型返回、sealed permits/extends 与 `fact(String)` 调用同步迁至 `FactReport.result(FactQuery<T>)`；必要低层 merge 能力归并到最终 `FactReport`。不得加 compatibility layer、平行报告类型或延迟迁移。只改报告合同及调用闭包；BTF/Symbol/StaticData/Code/boot/ELF/BTF parser/provider 的解析和证据产生行为冻结，F0b/F1/F2/F3 不开放。
2. **F0b-R 自动依赖与调用内材料图。** 增私有 planner/`AnalysisScope` 的材料图与事实依赖图，允许一 root 多 child view，取消 `withObjectDependencies`、StaticData 最后顺序和 caller-supplied analyzer dependency report；对同一 boot 的 BTF+Symbol+StaticData 验证一次容器准备和确定终结，验证 sibling 失败与 root 失败的不同作用域。保持 direct BTF 显式 conversion、direct StaticData 显式依赖的低层能力；F1/F2 的新容器 adapter 后接此图。
3. **F0c Code 事实能力。** 先给出至少一种非 CVE 专属、可独立证明的 typed recipe 与真实/合成 oracle，才允许 Code 实现共同 fact；否则本批以明确“不进入共同 fact、保留 raw scan”关闭，不伪造能力。
4. **F0d 后继清理与发布门。** 仅在另行批准后评估 `ExtractionRequestSet/FactRequirement/ProbeSpec/AnalysisRequestAdapter/LegacyKernelEvidenceProvider/BtfReport/SymbolReport` 等非本次报告闭包的第二权威，以及 sample `api.internal` import；`MergedReport` 及本表列出的旧报告/返回路径已列入 F0a-R 删除清单，并从 F0d 工作清单移除，不得复活。F0d 的 API/engine/Android、真实样本、隔离消费者、publication metadata 和发布准备门仍独立开放；F publication 仍须等待 F1/F2 各自关闭。

每子批生产文件清单在实施前只细化本批闭包；其它 production 文件冻结。大量现有工作树改动属于此前 E4/E5，不得由 F0 回退、清理或冒充本批实现。

**F0a-R 实际报告调用闭包与顺序（实施清单；仅此闭包获本次删除授权）。** 下表逐组列出当前源码命中和目标；只因 `KernelRecord` 低层记录命中的 parser/scan 文件不属于重写范围。若某一行调查发现必须改 parser/provider 的取证逻辑或 GhostLock repository consumer，标 `NOT AUTHORIZED` 并停止该动作。

| 顺序 | 文件 | F0a-R 动作 |
|---|---|---|
| 1 API 节点 | `api/.../ProviderAttempt.java`、`SourceAttempt.java`、`CandidateEvidence.java`、`FactAttempt.java`、`EvidenceLocation.java`、`ViewProvenance.java`、`SupportObservation.java`、`SupportingFact.java` | 同名终态节点与直接对象引用；删 `Completed/Stopped`、`SourceRef`、`contributionOrdinal` 和报告 ordinal；保留 provenance DAG/双位置约束与 `NoInput` 无引用。 |
| 2 API 报告 | `api/.../FactReport.java`、`FactResult.java`、`ValueCandidate.java`、`CombinedFactReport.java`、`ProviderFactReport.java`、`SourceReport.java`、`FactReportProjection.java`、`MergeProjectionBridge.java`、`ProviderCandidateCache.java`、`ObjectDependencyContractValidator.java`、`ProviderReport.java` | 保留唯一 `FactReport`／`CombinedFactReport` 最终报告路径；保留 `ProviderReport` 必要的低层终态、source、diagnostic 能力，不让它形成 parallel report；投影/merge 必要能力收敛到最终报告 owner。 |
| 3 API 旧报告闭包 | `api/.../CandidateFactReport.java`、`FactLookup.java`、`CandidateProjection.java`、`ExtractionReport.java`、`ProviderExtractionReport.java`、`KernelReport.java`、`ProviderReportQueries.java`、`DerivedFactResult.java`、`RecognitionReport.java`、`ProviderCallSummary.java`、`CandidateResult.java`、`internal/LegacyEvidenceBridge.java`、`internal/ProviderFactReportBridge.java`、`internal/ProviderReportContractValidator.java` | direct report classes 的泛型返回、调用者、sealed `permits/extends` 与 `fact(String)` 迁移后删除 `CandidateFactReport`／`FactLookup`／`fact(String)`、旧报告与派生 DTO；`DerivedFactResult` 收敛为 `FactResult<T>` + `SupportingFact<T>`；旧 bridge/adapter/projection 删除，不留双轨。 |
| 4 provider SPI | `api/.../KernelEvidenceProvider.java`、`ProviderCall.java`、`ProviderProbeCatalog.java`、`engine/.../KernelAnalyzer.java` | 保留公开 provider 实现面；收敛 typed provider/input support 声明与 capability relation；analyzer 对 request 每项 query 逐一验证并拒绝未声明 candidate。新增 isolated external provider 正反 fixtures；不改 parser/provider 解析算法，不加 ServiceLoader/registry。 |
| 5 engine 装配 | `engine/.../KernelAnalyzer.java`、`KernelExtractors.java`、`KernelScan.java`、`RecordProtocolSink.java`、`internal/bridge/EngineBridge.kt`、`internal/reconcile/CandidateReconciler.kt`、`ReportMerger.kt`、`internal/session/ExtractionCoordinator.kt` | 保留调用内 ledger/stream ordinal，在 report assembly 一次解析对象引用；入口、merge、append 直接产唯一最终报告，不再产旧报告；BTF analyzer seam 只落 `ExtractionCoordinator.convert/extractBtf` 与既有 `BtfEvidenceProvider.collect` 接线，不把 `BtfScanCoordinator` 纳入闭包；`KernelScan.scan`、records、sink、`AnalysisSummary` 与其资源 owner 保持冻结。 |
| 6 provider 边界 | `api/.../LegacyKernelEvidenceProvider.java`、`api/.../BtfReport.java`、`SymbolReport.java`、`StaticDataReport.java`、`engine/.../internal/btf/BtfEvidenceProvider.kt`、`internal/symbol/SymbolEvidenceProvider.kt`、`android/.../AndroidBtfProvider.java`、`AndroidSymbolProvider.java`、`AndroidStaticDataProvider.java` | 核对 `extract` 返回类型并仅在最终报告边界适配；保留 BTF/Symbol/StaticData 低层 direct 能力与既有解析。若返回类型变更必须侵入 parser/provider 算法，标 `NOT AUTHORIZED`。 |
| 7 Android/样例/文档 | `android/.../AndroidKernelRecognizer.java`、`AndroidKernelReports.java`、所有 Android 报告 callers、`samples/java-consumer/.../JavaConsumerSmoke.java`、`samples/android-consumer/.../AndroidConsumerSmoke.java`、`README.md`、`README_ZH.md`（若存在）、`docs/release-notes/unreleased-0.x.md` | 所有 Android caller、`AndroidKernelReports`、两个示例和说明迁到唯一最终报告；必要低层 merge 能力转入 `FactReport`，删除旧 `MergedReport` facade。GhostLock 外部 consumer 未授权迁移。 |
| 8 tests/gates | `api/src/test/.../ApiSurfaceTest.java`、`RecognitionReportContractTest.java`、`TypedReportTest.java`、`FactScopeProvenanceContractTest.java`、`ViewProvenanceReferenceTest.java`、`MergeProjectionBridgeTest.java`；`engine/src/test/.../KernelAnalyzerTest.java`、`CandidateReconcilerTest.kt` 与 record-protocol fixtures；`android/src/test/.../AndroidKernelRecognizerTest.java`、`AndroidKernelReportsMergeTest.java`；两个 `samples/*/src/test`；isolated external provider positive/negative fixtures | 正向 fixture 证明外部 provider 对已声明 typed query 可贡献 candidate；负向 fixture 证明未声明支持的 candidate 被整次拒绝。API surface 负向门拒绝旧类型、旧泛型返回、`fact(String)`、`Completed/Stopped`、`ProviderCallSummary`、报告 ordinal/ref/sentinel/adapter；保留 `KernelRecord` protocol tests；隔离 Java/Android consumer 编译运行。 |

**迁移验收差异表。** `RecognitionReport`／`ProviderAttempt.Completed.report()`／旧 `ProviderCallSummary`／`CandidateResult`：F0a 退出；`ProviderAttempt`／`SourceAttempt`／`CandidateEvidence`／`FactAttempt`：原名收敛为引用模型；`ViewProvenance.SourceRef`／`EvidenceLocation.contributionOrdinal`：退出，改同一 source 对象和有序 contribution 结构；`SupportingFact`：只保留 query + result；`NoInput`：无调用/来源引用；`KernelRecord.SourceRef/CandidateRef`：低层流式例外，保留。不得引入新的平行 target provenance 类型。

**验证矩阵。** 事实值／candidate group 按值语义比较；最终 `ProviderAttempt`／`SourceAttempt` 按引用身份比较，外观相同的不同实例满足 `a != b` 且 `!a.equals(b)`，同一输入图共享边与 merge/append 后的边满足 `==`。独立比较 state、complete、candidate groups、evidence level/method/reason、attempt/failure state/reason、diagnostics 与递归 supporting-fact；展示顺序只按 caller 选择核对，不能用内容/hash/path 合并节点。

F0a-R 以 Java 编译/API surface/泛型门验证 factory、重复语义拒绝、结果查找和无 string-key；direct、analyze、merge、Android facade 从同一 observation ledger 直接组装唯一 `FactReport`／`CombinedFactReport`，任何 public return、sealed `permits/extends` 与泛型签名都不得继续暴露 `MergedReport`、`ExtractionReport`、`ProviderExtractionReport`、`KernelReport`、`DerivedFactResult` 或旧 provider report 路径。必要低层 merge/append 能力须在最终报告路径内验证。隔离 Java/Android consumer 的报告示例从 `FactReport.result(query)` 沿 candidate、attempt、source、provider、view、递归 `SupportingFact(query,result)` 访问，不读取旧报告或报告 ordinal。SPI-02 正向 isolated external provider fixture 绑定显式 instance 与 typed input，对每个请求 query 声明 supports 后返回 candidate 并成功进入最终报告；反向 fixture 返回未声明支持的 candidate，整个调用必须按 typed invalid/rejected outcome 失败，不能静默丢弃或继续 merge。负向 API 门扫描全部公共报告类型、字段、构造器、accessor、泛型返回、sealed hierarchy 与报告可达图：`MergedReport`、`RecognitionReport`、`ProviderAttempt.Completed/Stopped`、旧 `ProviderCallSummary`／`CandidateResult`、`ExtractionReport`／`ProviderExtractionReport`／`KernelReport`／`ProviderReportQueries`／`DerivedFactResult`、`CandidateFactReport`／`FactLookup`／`fact(String)`、平行 target provenance 类型、legacy bridge/adapter、报告 ordinal/ref、`-1` sentinel 均不得存在；`ProviderReport` 只保留必要低层 terminal/source/diagnostic 能力；`KernelRecord` 的独立低层流记录 ordinal/ref 明确排除。

黑盒 fixture 覆盖所有实际 provider calls 与 sources（含 no-source、stopped/rejected/skipped/cancelled、无候选来源），`SourceAttempt -> ProviderAttempt` 单向边，`FactAttempt` 的 source/provider/无引用 `NoInput` 三分型；零 provider 与无适用 provider 不伪造调用。验证同名节点 final、字段 final、防御复制且不覆盖 `equals/hashCode`；两个外观相同的独立节点不相等。旧 report API 的消费者测试同批迁移，不能保留 compatibility fixture。公共构造校验悬空引用、scope/method/provider/provenance 不匹配与 READY/terminal 不一致；最终图递归可遍历且不回达旧 DTO/adapter。

`ViewProvenance` fixture 覆盖单源路径、单层及至少两层嵌套 `CompositeView`、每个 `Contribution` 必有 `inputProvenance`、仅 `SingleSourcePath` 可另有直接 `SourceAttempt`、递归 leaf 追踪、共享子图、有限 DAG 与自环/多节点环拒绝。另以可构造黑盒 fixture 断言：顶层 InitializedObject 为 `CONFLICT` 且零 candidate，`supportingFacts` 中仍可取得两个异值 member-offset candidate 及各自 source/provider evidence，并且这些依赖不在 caller request 或 report 顶层。对象图 fixture 覆盖脱离外层 report 的 direct supporting fact、merge 换序、连续 append 两次、递归 support、hidden `FAILED` + sibling `VALUE`、StaticData、无 source 与 Skipped/Rejected call；逐项断言顶层及递归节点的 candidate evidence、attempt、provenance、support observation 均直接引用正确的 target 对象。连续 append 后新报告都可遍历；复用输入 target 不可变节点或显式克隆并重连全部边均可，不重新编号。公共构造的悬空、不匹配 scope/method/provider/provenance、READY 与 terminal 不符及非法 source/provider 分型应拒绝。hidden `FAILED` fixture 断言派生顶层 `FAILED`/incomplete/unusable，同时保留候选、支持图、reason 与证据；递归优先级 `INVALID > FAILED > CONFLICT > VALUE` 不随 sibling 顺序改变。scope fixture 断言无 scope factory 默认 `KernelImage`，不同 `moduleName` 和 `KernelImage` 的同名事实不得归并；两个制品声明同一 `moduleName` 时按同 scope 保留冲突，不生成实例 ID。模块地址按节标识与 section-relative 偏移查找；以两个 root 的 vendor_boot base + DTBO overlay 黑盒 fixture 验证 `SingleSourcePath/CompositeView` 的有序 BASE/OVERLAY contributions、overlay 顺序改变及属性覆盖、最终 view 位置与直接贡献 leaf 位置；任一侧失败令合成候选无效，独立 view/sibling 保留。slice/section 的 `EXACT` 坐标与 gzip/LZ4 的 `CONTAINER_RANGE_ONLY` 只回溯祖先容器区间分别断言，overlay 不伪造 root leaf offset；公共报告可重建/校验有限无环 provenance，且无 hash 或持久 ID。

F0b-R 覆盖内部依赖不出现在 caller request、最终 report request exact caller equality、重复 FactQuery 值语义去重且保留首次 query 对象、provider/source call 任意换序后事实语义等价、给定顺序下完整展示稳定、外部 ProviderCall 一次 filtered call、空支持集 NOT_APPLICABLE、exact report/FactGraph 校验、ledger 到 caller-only projection bridge 的精确 key 集合与 identity closure、public merge 对非 exact report 仍拒绝、材料图关闭后 report 仍可递归访问、借用 view 越界/retain/close 被拒绝、direct owner 与 analyzer borrower 两条生命周期、BTF/Symbol/StaticData 共用已准备材料且各自不再 open/decode/close、缺布局/符号/映射、同 type 不同 scope／同 symbol 不同 policy、多个 object 的 exact edge 与共享 observation、依赖冲突完整保留候选、坏 BTF view 不抹同来源独立 Symbol 证据、共同 root 读取失败影响其未完成 child、vendor_boot base 与另一 root 的 DTBO overlay 任一侧失败使 required composite 无效但不抹独立 view/sibling、同 source 的 open/boot parse/decompress 次数、一 root 多 child 的转换复用、跨 root overlay 顺序及覆盖属性的解释位置、所有 root 与外部 call 的确定性串行、取消/短读/溢出/OOM/cleanup。parser corpus 保留坏 boot/ELF/BTF、gzip/legacy-LZ4、compact kallsyms 和完整发现矩阵；expected 不由新 planner 重算。F0c 覆盖 typed decoder 全字段、site-to-fact 独立 oracle、零/多 site、坐标与函数范围歧义、JVM 无 decoder 和 Android DSO 失败；原始 scan 与共同 fact 分开断言。F0d 跑 API/engine/Android、jdeps、source-boundary、隔离 Maven Java/Android consumers、publication metadata，并以 A301SO、#798、GKI/AVD 已登记输入对拍旧值；GhostLock report-only、正式发布、物理设备、原厂 LZ4、真实 BE 与未登记 Code recipe 继续按各自 gate 保持 `NOT_RUN`。

**明确保留。** Java object-only、阻塞终态、direct 单 provider、caller 选择多次调用与纯 merge、自动综合入口、候选列表/证据等级/依据、caller 保证同核、无来源摘要/身份拒绝、无 CLI/公开 Future/session/轮询、无固定任意正常规模额度、必要格式/溢出/实际资源保护、现有 Capstone 窄 JNI 与 parser 算法、caller-owned serialization/export/profile/route/后处理全部保留。扩围前 F0 设计审查通过不等于扩围设计通过或实现、Maven release、GhostLock integration 或设备支持。

**新增 IMG 分类与责任。** A301SO 的 79 个分区 IMG 是输入清单，不是 79 个 provider，也不由扩展名决定解析方式。下表依据已完成的分类观察给出候选能力与边界；每条生产路径仍须验证标准转换后的 IMG 实际格式、来源坐标和独立 oracle，未列入的 IMG 不自动获得事实能力。

| 输入家族与本次观察 | 库能力与 owner | 首发边界 |
| --- | --- | --- |
| `boot` v4：主内核，无 DTB；`init_boot`/`recovery`：`kernel_size=0` | 既有 boot/Image/BTF/Symbol/StaticData/Code 只处理实际存在的 kernel payload；无 DTB 或零 kernel 不能伪造 DeviceTree/内核候选 | 保留现有解析与显式 `NO_INPUT`/不可用终态；不按文件名补缺 |
| `vendor_boot`：bootconfig 与三份拼接 DTB | F1 容器适配器分出各 child DTB、各自终态与来源路径；DeviceTree provider 处理被选树 | 不把 bootconfig、DTB 地址或旧 `kernel_addr` 推断成 DRAM 基址 |
| `dtbo`：23 个有效 FDT entry | F1 验证 table/entry；caller 显式选择 entry 与 overlay 顺序，库按选择形成 tree 视图并记录每步 provenance | 不默认首项，不把备选 overlay 自动归并为同一已生效树 |
| 三套 `xbl_config`：各为含两份 FDT 的 ELF；`/sw/uefi/uefiplat.payload` 自定义 MemoryMap 文本含 `Kernel` 区间 `0xA8000000` | F1 验证 ELF→FDT child 与节点/属性；F2 可按严格 payload 语法产生具名物理区间及 firmware declaration 证据 | 此值未获运行时证明；`reserved-memory`、`dtb_addr`、load 与 DRAM offset 均不可互换 |
| `super`：八个逻辑分区；`system_dlkm`/`vendor_dlkm` 含 `.ko`、BTF、Symbol | caller 拆 super/文件系统并给模块 ELF；F0a-R 冻结 `KernelModule` scope，F3 后继做 `.ko` parser | 首发不支持 super/文件系统解包，也不把 `.ko` 当 `ELF_VMLINUX` |
| `vbmeta`/GPT 与其它固件 IMG | caller 负责身份/分区关系；其余格式尚无已证实的 GhostLock 内核事实 | 不建按文件名命名的 provider，不给 report 添未验证候选 |

**F1：DeviceTree 事实能力（首发前独立 L 批）。** 公共查询分为 exact 节点/属性、`compatible`、`memory` 与 `reserved-memory` 的结构化事实；原始 property bytes 与依据父节点 `#address-cells/#size-cells` 解出的区间必须分别命名，不能用一个无类型整数掩盖编码和坐标。大树枚举使用现有阻塞同步 stream，exact 查询走不可变 `FactResult`；source/child/解析与未命中终态遵守共同账本。输入为明确的 raw FDT **材料**、经实际格式验证的 vendor_boot 多 DTB、DTBO table 的 caller 所选 entry/overlay 顺序及 ELF 内嵌 FDT；caller 还必须为 vendor_boot 或 xbl_config ELF 中的 FDT 明确选择 base，库不按 first-success 代选；raw FDT 材料不是分区 IMG 或 Sony `.sin`。F1 不解析 `.sin`，不把旧 K5-P1 `PhysicalInput.Fdt` 草案复活为物理入口。验证包括格式/header/token/property/深度/大小端与 `reg` cell 边界，三 DTB、23 entry、ELF 双 FDT 的独立坐标/终态，跨 vendor_boot+DTBO 两 root 的 overlay 顺序、属性覆盖与直接贡献位置、单侧失败令合成视图无效但独立 view 保留、取消/cleanup、真实转换后 IMG 对拍；未指定 base/overlay 选择或缺独立组合 oracle 时，只枚举各自独立的 FDT material，不产生合成 tree fact，也不声称运行时选用。

**F2：PhysicalLayout 事实能力（首发前独立 L 批，依赖 F1 已验证 FDT 视图）。** `PhysicalRange(base,size)` 采用 checked 无符号算术并保留区间语义；`kernel_phys_load`、`kernel_phys_offset`（DRAM 基址语义）与具名 physical region 分别请求、分别出候选和终态。仅有 region、`vendor_boot.kernel_addr`、`dtb_addr` 或 `reserved-memory` 不自动证明其它事实。F2 可将 F1 中 `/sw/uefi/uefiplat.payload` 的严格自定义 `[MemoryMap]` 文本解释为 `Kernel` 区间候选，evidence method 明示 firmware declaration，并附 root ELF→FDT child→property→完整行的叶位置；它不宣称设备实际加载到该地址。只有独立格式/设备依据证明该条目的 base 就是内核加载地址时，才可另产 `kernel_phys_load` 的具名 firmware-declared 候选；否则该查询保持无候选。该条目在任何情况下都不单独证明 `kernel_phys_offset`。旧 boot/vendor_boot 头、UEFI memory map、caller 提供的 iomem 快照或显式物理值若进入本批，必须逐来源另有已证语义与独立验证，不能以 FDT/MemoryMap 的验收代替。F2 验证缺失、同值、异值、越界、假行、其它节点、source/child 失败、与真实运行证据不一致时保留候选/冲突且不自动采信；GhostLock 负责选用、充分性和 profile 投影。

**F3：模块事实（scope 首发冻结，`.ko` parser 首发后实施）。** F0a-R 已冻结 `KernelModule` 查询身份、来源 scope 与 section-relative 地址合同。F3 以后才为 caller 交付的 `.ko` ELF、模块 BTF 和 Symbol 建专门输入/格式适配与 provider 能力，检查 ELF section/relocation/BTF 依赖及模块内同名、跨模块同名、vmlinux 同名的隔离；若需运行时 module load base，由 caller 显式提供独立来源并另审转换语义，不用 `st_value` 假充绝对地址。首发没有 `.ko` 解析或 super/文件系统解包能力，release notes 与 isolated consumer 必须明示。标准 Sony SIN→分区 IMG、OTA payload、super、sparse image、ext4/EROFS 和文件抽取均在 caller preparation plane；以后若移入库，分别先做容器合同与授权，不能通过新增 `SourceKind` 名称假定已支持。

**GhostLock 目标调用形状（F1/F2 实现后的示意，非现有 API）。** Caller 先按自己的输入合同完成 SIN→分区 IMG、super/文件系统中的文件提取并保证多来源同核；caller 还明确给出 vendor_boot 的 `selectedBaseDtb`、xbl_config ELF 的 `selectedXblFdt`，以及 DTBO entry 选择和 overlay 顺序；库验证各容器，并只按被选 base 与 required overlays 形成 composite view。随后 caller 提交 Java `ArtifactSource` 与这些选择：

```java
var load = FactQuery.kernelPhysicalLoad();
var dram = FactQuery.kernelPhysicalOffset();
var memory = FactQuery.deviceTreeMemory("/memory");
var request = AnalysisRequest.of(load, dram, memory);
UInt64 textImageOffset = /* caller-declared _text offset in decoded kernel Image */;
var inputs = List.of(KernelInput.androidBoot(boot, BtfTarget.AARCH64_LE, textImageOffset),
        KernelInput.vendorBoot(vendorBoot, selectedBaseDtb),
        KernelInput.dtbo(dtbo, selectedEntriesInOverlayOrder),
        KernelInput.elfWithDeviceTrees(xblConfigImg, selectedXblFdt));
var outcome = KernelExtractors.analyzer()
        .analyze(request, inputs.toArray(KernelInput[]::new));
// GhostLock selects which base participates in each composition; no implicit base merge.
// It inspects state, candidates, evidence method and view/leaf provenance.
// It decides whether a firmware-declared Kernel range is sufficient for its profile.
```

上例不表示当前 API 已实现；F1/F2 的具体 Java record 名称在各批独立设计中冻结。`KernelModule` 查询可写为 `FactQuery.symbol(FactScope.kernelModule("module-name"), "symbol", SECTION_RELATIVE)`，但在 F3 parser 实施前仅具合同语义，不能返回模块解析成功。

**扩围验证与发布顺序。** F0a-R 追加默认 KernelImage、显式 KernelModule、跨 scope 同名拒合并、module section-relative 坐标、有限无环 `ViewProvenance`、跨 root required contributions、双位置证据、`EXACT/CONTAINER_RANGE_ONLY` 映射、各 view 独立终态和无额外 ID/hash 的 Java/API/merge fixture。F0b-R 追加一源多 child 与跨 root composite、required 一侧失败和独立 view 不受影响的作用域、每个转换参数只准备一次、选定顺序的展示稳定性、单 lease/reader/decoder/scratch 终结及当前线程中断清理。F1/F2 各按上述真实输入与独立 oracle 跑 public JVM/Android、parser corpus、isolated consumer、publication metadata 和资源故障门；未跑的真实设备仍 `NOT_RUN`。F publication 只在 F0、F1、F2 各自审查、批准、实现与适用门关闭后恢复；F3 parser 是首发后目标，不冒充首发能力。F0a-R 的旧报告 API 删除不得因未来 F3 parser 未实现而回退为双轨。

**作者自检与批准 gate（扩围后）。** 原 F0 审查及 hidden dependency／对象引用方案的审查结论均为历史，不覆盖本次旧报告 API 删除。用户 2026-12-05 明确批准把原 F0d 的该精确删除闭包并入 F0a-R：同名 `ProviderAttempt`／`SourceAttempt` 收敛、旧报告类型/ordinal 退出、全部本仓库 caller 与样例迁移；parser/provider 解析算法、GhostLock 外部 consumer、F0b/F1/F2/F3、正式发布仍在本批范围之外。用户此前已批准直接对象引用、旧报告 API 删除及显式外部 provider 支持。最终实现完成后，针对 `REPORT-01`、`SPI-02` 与 `CLOSURE-03` 的旧报告路径、逐 query fail-closed 校验及逐文件调用闭包均已按逐文件表落地；未改 BTF/Symbol/StaticData/Code/boot/ELF/BTF 解析或 provider 取证算法。

**F0a-R 实施与验证状态（2026-12-05）。** 本批生产/API、engine 装配、Android caller、测试与隔离 consumer fixture 已完成迁移；对象引用图递归闭包与 hidden `FactResult` 状态聚合、显式外部 provider 正反 analyzer 路径均已加入回归覆盖。清理后 `:api:clean :api:test` 通过，67 tests、0 failures、0 errors、0 skipped；清理后完整 `:engine:test` 通过，269 tests、0 failures、0 errors、33 skipped，耗时 4m39s；`verifyIsolatedConsumers` 通过，含 Java consumer declared candidate 正向接受与 undeclared candidate 整次 Rejected 的真实 analyzer 路径，以及 Android consumer assemble/unit tests。权威 gate 前全仓 source/build 空格数字尾缀文件扫描为 0；此前 Android native clean 使用 `clean -x :android:externalNativeBuildCleanDebug -x :android:externalNativeBuildCleanRelease` 规避已知 Capstone clean 生成源问题，sample Android consumer 另经其 Gradle `clean`。F0a-R 实施、本地验证与最终独立复审均已完成；最终复审结论为 0 blocker／0 important／0 suggestion。F0b/F1/F2/F3、publication、GhostLock 集成、真实设备／产品门均未因此关闭或宣称完成。

## 17. 实时进度

状态约定：`[ ]` 未开始，`[~]` 当前唯一进行中，`[x]` 有证据完成，`[-]` 明确取消。每次状态变化同批更新本节。

- [x] E0：读取最高守则、设计/工程/文档规范与活跃计划。
- [x] E1：只读审计现有 Rust extractor、plugin spec、BTF/kallsyms/disasm、Kotlin/profile 接缝。
- [x] E2：形成 module/contract/provider/identity/consensus/backend/projector/lifecycle 架构。
- [x] E2a：用户裁定 ARM64 decoder 路线 A；Capstone 5.0.9 + 项目自有窄 JNI adapter 的边界、代价、翻转条件与非批准语义已记录于 §11.1。
- [x] D0：用户建立 `NickJi2019/KernelSymbolExtractor` repository，并明确授权把计划与通用工程文档迁入；GhostLock 原计划路径已改成单一迁移指针。本项只表示文档权威迁移，不表示 G0。
- [x] E3：非作者 design-critic 以冻结快照完成首审与两轮定点复审；`KSE-WIRE-01`、`KSE-OWNER-02`、`KSE-BUILD-03`、`KSE-PROJECTION-04` 全部关闭，最终总判“可进入 G0 用户批准 gate；阻断 0”。最终实质复审输入 SHA-256=`b866a7770fad17b225adef3cbd0c64045630f17d6550b41f1ad7b73e53ef0231`；其后只机械同步本状态，不改变设计。
- [x] G0：2026-11-18 用户在 design-critic 阻断清零后明确回复“批准”；授权只开放 K0，不授权 publication、GhostLock consumer 或产品／设备门。
- [x] K0（历史）：用户已确认Portal namespace `io.github.nickji2019`，并授权使用实际Git identity补齐public POM；release signing owner/fingerprint已冻结。Gradle/KMP/Android/JVM skeleton、五坐标local structural staging、Central POM metadata、metadata/checksum/签名/依赖图gate、GhostLock legacy oracle/corpus只读盘点，以及外部课件正文／206图的项目原创替换均已完成。替换后完整snapshot gate exit 0；因`NOTICE` bytes变化而重新生成的signed rehearsal仍为26/26 `VALIDSIG`且fingerprint唯一匹配。公钥keyserver distribution留K6；这些证据中的KMP／五坐标／CLI topology已被用户2026-11-19方向取代，不能冒充G1R或object API通过。
- [x] G1（历史）：当时的library bootstrap gate已关闭；identity／namespace／POM／签名路径／repository provenance证据继续有效，但module/publication topology已作废。该gate不授权G1R、K1、Maven publication、GhostLock consumer或任何产品／设备结论。
- [x] K1旧候选审查（已被替代）：旧§4.6 KMP/canonical-wire exact-contract曾由同一critic复审为阻断／重要／建议0，冻结SHA-256=`62826ca06ce58ac1735d92f3604df81339aa9c5d0e2489085d5c0f781418d356`；production未开始。该PASS不覆盖Java-object/JVM/no-CLI replacement。
- [x] E4：2026-11-19用户冻结“只接受／返回Java object，caller负责落盘／序列化／格式转换／导出”，确认Java public API + Kotlin/JVM engine + 项目自有JNI/Capstone，并明确不要CLI。非作者critic首轮给出`KSE-JOBJ-CONTRACT-01`、`KSE-JOBJ-VERIFY-02`两个阻断与`KSE-JOBJ-RULES-03`一个重要项；首次定点复审关闭后两项，末轮定点复审确认revision-1删除未定义identity-anchor承诺后关闭CONTRACT，最终总判可进入replacement用户批准gate，阻断0／重要0／建议0。最终实质复审输入SHA-256=`06732eb9d61536e30917839d06f39bd800c57bf3da10149662b13adb087380ff`；production source、GhostLock Maven dependency仍为0，旧空CLI/module skeleton未提前删除。Gradle、publication、产品、AVD与设备门均未运行，保持`NOT_RUN`。
- [x] E5：2026-11-19用户在收到完整replacement设计、critic阻断0结论及“批准只开放G1R”的精确范围后回复“继续”，据此关闭replacement用户批准gate；不外推K1实现、Maven upload/release、GhostLock consumer或产品／设备门。
- [x] G1R（历史四坐标）：no-CLI replacement bootstrap 已关闭。当时 POM/metadata/checksum、20/20 本地签名与空缓存 Java/JVM/Android consumer 均通过。
- [x] K1：用户已在G1R交付及精确边界说明后另行回复“继续”；Java object contract、internal fake-provider coordinator、reconciler与engine verifier已实现。96项contract tests、API surface／source boundary、`jdeps=java.base`、四坐标local staging/signing与isolated Java/JVM/Android consumer门通过；implementation定点复审关闭3个阻断与1个重要项，最终阻断0／重要0／建议0；真实parser/image/native/Capstone/AVD/device均`NOT_RUN`。
- [x] 首发范围收敛：桌面发布壳和样例已移除，三模块本地验收见 §13。
- [x] K2：单provider阻塞extract与无状态merge已实现；真实A301SO boot v4的受限来源读取、归一化和身份绑定已验证，API 17项、engine 100项、隔离Android消费者1项均通过，local publication metadata和Java/Android隔离消费者门通过。K2交付时内置BTF、SYMBOL、ARM64_DISASSEMBLY provider按设计返回typed unavailable，真实符号／偏移／指令及设备运行当时未验证。用户2026-11-20知情批准跳过revision 1下不可构造的合法跨provider同fact冲突测试，该项记NOT_RUN；同provider同类型冲突回归已通过。此例外不证明跨方法冲突，后续出现可比较provider时补验。
- [x] K3（总目标，非独立批次）：现行合同的A301SO boot四字段、独立raw BTF、GKI ELF `.BTF`三字段和Pixel_5 AVD真实live sysfs BTF已分别经库实际路径取证；真实SDK gzip与测试侧legacy LZ4再编码的压缩Image经公开路由得到同一BTF字节和事实。K3本地适用门关闭；原始厂商LZ4、Symbol/Code/PhysicalLayout、发布、GhostLock集成及设备门不由此推定通过。
- [x] K3-R运行时批：现行Java对象设计经作者自检、非作者定点复审阻断0／重要0及用户明确批准；公共生成ID、运行时内容摘要、双份expectation/verifier已移除，阻塞Java入口、无状态合并、Android facade和隔离消费者已按上文证据验收。
- [x] K3-R独立发布清理批：项目自写的额外摘要任务和build identity内重复lock digest已删除；Gradle publisher的标准checksum/signature与wrapper校验保留。普通staging门、本地15/15签名演练和隔离Java／Android消费者门已通过；Central上传仍未执行。
- [x] K3b raw/mixed格式定点取证：A301SO boot中的真实BTF字节以独立只读切片输入，raw与boot两种格式同次BTF调用得到四字段同值；官方GKI独立内核的raw `.BTF`对照DWARF三字段同值，engine 25项全绿。AVD live BTF因系统权限不可读，设备来源验收仍`NOT_RUN`。
- [x] K3b-S旧候选撤回：用户明确要求不采用上一版增量修订前提；其四方法方案和非作者审查结论只保留沿革，不再进入用户批准或生产实施。
- [x] K3b-G：按GREENFIELD从调用者能力和约束重新设计公共来源／转换／提取／合并合同；BTF纵切片及用户补正后的完整来源图分别完成作者自检与非作者定点复审，最终阻断0／重要0／建议0。用户2026-11-21在看到BTF以外来源分类后回复“继续吧”，批准本批生产合同实施；代码及K3b-G适用门已按本节真实样本、对象合同、Android和隔离消费者证据关闭，不外推后继provider或正式发布。
- [x] K3b-E ELF `.BTF`：新`vmlinux`专用入口、ELF64接受谓词和typed失败经作者自检、非作者定点复审、用户“完成K3”授权后实施；API14项、engine40项、隔离Android2项均0失败／错误／跳过，真实GKI ELF直达BTF三字段与raw/DWARF同值。该批只关闭ELF路径，不外推live或压缩内核。
- [x] K3b-live真实来源补验：Pixel_5 AVD的`/sys/kernel/btf/vmlinux`已由root adb读取，设备/测试快照大小与SHA-256相同；公开sysfs方法及BTF provider从该字节获得三个类型化事实，定点JUnit 1项实际通过。不外推独立DWARF oracle或真机攻击门。
- [x] K3b-C压缩Image：真实SDK gzip与测试侧legacy LZ4六块再编码经公开入口、同BTF字节和事实、完整损坏矩阵、Android/Java隔离消费者及本地发布元数据验收；设计审查阻断0／重要0／建议0，用户已明确批准，最终适用门exit 0，计数见§13。
- [x] K4：用户2026-11-21改定为一个共同`KernelEvidenceProvider<I>`接口，各provider实现`extract(request, typedInput)`；§13已修订K4-R接口／BTF迁移和K4-S Symbol路径。原六方法设计及其critic PASS仅保留沿革，本版作者自检完成、独立首轮2个阻断已由同岗定点复审关闭，最终阻断0／重要0／建议0；用户已批准K4；K4-R共同接口及BTF迁移已通过本地适用门和真实样本，K4-S Symbol provider已通过本地适用门、隔离消费者和真实pre-6.4／6.4+样本；独立System.map、非零runtime与真实percpu对拍仍为NOT_RUN。
- [-] K5旧后继实施入口：K5-D内部decoder/JNI、K5-C1 raw Image／SP_EL0及K5-C2 Android boot raw payload／SP_EL0已经用户批准并通过当时适用门，已实现能力不撤销；旧 K5 的压缩Image、ELF代码、BL/栈几何/netfilter后继实施安排被 §0.5 取代，不再标“当前进行中”。真实43499完整recipe和98260三个call-site定位仍未关闭，按新目标另批取证。
- [x] K5 候选入口首批：用户要求候选列表、证据等级和库内阻塞并行识别；独立审查阻断清零后已获用户明确批准，Java对象、候选归并、阻塞Android调度、真实A301SO双类事实、API/engine/Android本地门及隔离消费者/元数据门按上文证据通过。实际同事实跨内置provider、流式容量和初始化对象覆盖未完成；已批准的 raw-BTF `extractTo` 部分实现仍暂停，未批准的 candidate-after-Failed 差异不执行。
- [x] K5 候选视图统一：用户已在独立审查阻断0后明确批准实施；四类单 provider `fact(key)`、统一投影与验证、raw probe 保留及 API／engine／Android、真实 A301SO 和隔离消费者／发布元数据适用门已按 §13 实际证据通过。派生候选、正式发布、GhostLock 集成和设备产品门留后继。
- [~] CDA GREENFIELD 新架构：§0.5 唯一活动目标已完成非作者定点复审（阻断 0）；用户明确批准的 A 批统一查询／候选包装、JVM provider／analyzer／merge 与最小同步 scan 已通过本地适用门，合成流式来源作废、隔离消费者及文档同批收口；B–F 尚未获本轮实施批准。
- [ ] K5-P：PhysicalLayout独立provider；具体来源合同待真实样本和43499/K7请求冻结，当前不宣称已解析物理字段。
- [ ] K6：Maven staging、isolated Java/Android consumers 与首个 immutable `0.x` release。
- [ ] K7：GhostLock 固定 Maven release 的 report-only provider／request/projector integration。
- [ ] K8：GhostLock profile/product single-point cutover 与 AVD/真机门。
- [ ] K9：删除 GhostLock Rust legacy 与两 repository 最终文档收口。

## 18. 批准 gate

**§0.5 新架构 gate（2026-11-26）。** 用户要求按 LLVM Object 参考用 CDA GREENFIELD 自顶向下重设计，授权设计与只读审查，不等于批准替换公开 API、三模块或发布集合。旧 K5-C3a 实施请求已撤回；§0.5 独立审查阻断清零并向用户展示具体目标后，须另获明确实施批准，且该批准**只开放 A 批共同结果与最小 scan 合同**，不自动批准 B–F。A–F 按依赖分批，A 的共同结果/最小 scan 合同通过适用门前不实施 B/D；两制品发布迁移须经 F 的发布身份与隔离消费者门，GhostLock 集成及真机结果仍另受原 gate 约束。A 批本地适用门已通过，Maven 上传 `NOT_RUN`。

本文件只设计架构。用户2026-11-18对G0的批准、K0/G1历史bootstrap与旧K1 canonical-wire critic PASS均保留沿革，但用户2026-11-19在production实现前实质改定公共合同、语言／module topology和CLI边界，因此旧批准不外推。Java-object/JVM/no-CLI replacement已完成作者自检与独立critic，最终阻断0／重要0／建议0；用户首次回复“继续”只授权G1R四module／四坐标bootstrap，现已按上述证据关闭。用户随后在收到G1R交付及“K1须单独授权”的精确边界后再次回复“继续”，只授权§4.6及§13 K1的Java object contract、fake provider、reconciler与engine verifier implementation；K1现已按上述证据关闭。§13记录首发范围收敛及三坐标验收。用户在看过K2输入草案后同意继续，Java输入合同已实现并以合成输入验收。K2原异步会话方案和后继单次全provider顺序方案均曾经非作者复审为阻断0，但用户在两者实施前再次改定为每次只运行一个选定provider、caller协调、library无状态合并；旧PASS均不授权本次合同变化。当前新设计已完成作者自检、非作者首轮审查并修订，同岗复审已清零；用户2026-11-20回复“继续”批准本次K2实施，并在了解当前类型模型与解析器状态后明确批准将跨provider同fact冲突测试记NOT_RUN、进入K3；K2按§13证据和该例外关闭。K3-R现行对象修订已完成作者自检和非作者定点复审（阻断0／重要0），用户随后明确回复“批准”；运行时批与独立发布清理批均按上文证据关闭。用户2026-11-21要求撤回以现有API为前提的K3b-S候选，改由K3b-G从caller能力重新推导公共合同；旧K3b-S审查结论与K3-R实现批准不授权K3b-G生产改动。K3b-G的BTF纵切片及用户补正后的完整来源图已分别完成独立定点复审，阻断0／重要0／建议0；用户2026-11-21在看到完整来源分类及已审设计后回复“继续吧”，批准K3b-G生产合同批。K3b-E已完成本版作者自检与非作者定点复审，阻断0／重要0／建议0，用户随后要求“完成K3”授权本批实施；ELF路径已通过真实GKI及适用本地门，live来源已按§13补验，K3b-C压缩Image也经用户批准及完整本地适用门，K3当前BTF来源目标关闭；K4/K5/K5-P、Maven Central upload/release、GhostLock dependency/provider、profile、AVD与真机cutover仍分别取证和批准。

K3b-C的现行设计、三项审查finding关闭条件、实施与验收证据见§13；非作者复审阻断0／重要0／建议0，用户已明确批准K3b-C的L级公开枚举与压缩失败合同，生产实现及适用本地门已通过，K3总目标已关闭。原始厂商LZ4、K4及后续批次仍按各自范围取证。

K4为新的L级公共provider接口、BTF迁移及Symbol公开输入／失败合同。2026-11-21用户在K3交付后要求“继续”，据此完成原六方法方案的探索、GREENFIELD设计和独立审查；其`KSE-K4-ELF-01`、`KSE-K4-EMBED-02`、`KSE-K4-TEXTSPACE-03`当时关闭，但用户在生产批准前改定为各provider实现共同接口，原审查结论不能外推。§13现行共同接口设计完成作者自检；独立首轮`KSE-K4-COMMON-MERGE-01`、`KSE-K4-STATE-02`两个阻断已由同岗定点复审关闭，最终阻断0／重要0／建议0，可进入用户批准gate。用户随后回复“批准”，授权本版K4实施；K4-R已按§13证据通过本地和真实BTF门，K4-S Symbol实现已按§13证据通过本地适用门、隔离消费者及真实GKI、A301SO和SDK Image回归；独立System.map、非零runtime与真实percpu对拍仍为NOT_RUN。

2026-11-26 用户新增候选列表及自动并行识别要求，采用证据等级加依据。§13 新修订首轮独立审查阻断5／重要1，最终同岗定点复审阻断0／重要0／建议0；用户在获知首批保留现行解析预算、真实跨provider同事实需后继第二种能力后明确批准首批 production。该批 Java对象、engine归并和Android阻塞调度已按§13证据通过本地适用门；旧 K5-A1 与 raw-BTF `extractTo` 批的批准不外推本新入口，正式发布、GhostLock 集成、真实跨 provider 同事实验证仍属后继门。

用户随后认可让单 provider 报告和 recognizer 共用 `fact(key)` 候选结果。§13 候选视图统一设计为新的 L 级公共接口批，保留原始 `ProbeLookup` 诊断入口和旧 `MergedReport`；派生事实因无直接原始 observation 明确为本批未覆盖。独立首轮2阻断/1建议经同岗定点复审关闭，最终阻断0／重要0／建议0；用户明确回复“批准实施”。本批生产代码及适用验证已按 §13 实施证据完成；旧候选入口首批批准未用于本批授权。
