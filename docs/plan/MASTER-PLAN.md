# Kernel Symbol Extractor 计划入口

本文件只索引当前权威计划；状态以被链接计划正文为准。

| 代号 | 主题 | 当前状态 | 权威入口 |
|---|---|---|---|
| P-EXTRACT-X-001 | Java object API + Kotlin/JVM engine 独立 extractor、Maven 发布与 GhostLock consumer 集成 | K1、K2与K3各批已通过本地适用门。五类BTF来源专用转换、Image/boot内gzip和legacy LZ4、有界BTF解析、单provider直接报告与无状态合并已落地；最终API 15项、engine 50项、隔离Android消费者3项均0失败／错误／跳过，隔离Java消费及本地staging通过。真实A301SO boot四字段、GKI ELF `vmlinux`的`.BTF`三字段与raw BTF/DWARF oracle对拍通过；Pixel_5 AVD live BTF与SDK gzip Image及测试侧LZ4再编码的BTF字节/事实相同。K3总目标关闭；原始厂商LZ4尚未验收。用户要求改为一个公共接口由各provider实现；K4原六方法设计及旧审查PASS已撤回为沿革，新共同接口合同已写入唯一计划并完成作者自检；独立首轮2个阻断已由同岗定点复审关闭且用户已批准；K4-R共同接口及BTF迁移已通过本地与真实样本门，K4-S Symbol文本、ELF与内嵌表已通过本地适用门、隔离消费者及真实GKI、A301SO、5.15／6.6 SDK Image与AVD全零proc快照回归；独立System.map、非零runtime及真实percpu对拍仍未运行。K4最终JUnit XML为API 17项、engine 64项、隔离Android 4项，失败／错误／跳过均0；隔离Java消费及local staging metadata通过。K5-D内部AArch64 decoder/Capstone JNI子批经用户批准后已实现，22条typed向量、Pixel_5 arm64-v8a AVD的5项instrumentation、native AAR/许可证、host缺DSO负向及隔离消费者本地门通过；K5-C1公开raw Image/SP_EL0 Code provider已通过本地及设备synthetic门；K5-C2 Android boot raw payload/SP_EL0 已通过真实A301SO读取门与AVD synthetic native门，A301SO remove_waiter真实Capstone窗口对拍已在D完成，netfilter注册代码证据仍待后续；slide_loggers_0_1及remove_waiter的SP_EL0适配判断由GhostLock根据库的原始事实完成；专用CodeSpEl0Read已在D2退出；现有SymbolNeighbor(AFTER)可给最近更大符号，但并非可信函数结束边界。K4-T的BtfReport/SymbolReport保留，旧CodeReport已在D2退出，K4-U的MemberOffsetResults能力接口由BtfReport实现；真实A301SO boot的27项可查询profile值对拍通过，Code成员偏移仍未实现，原始Code字流已实现。K5-A1阻塞综合入口已通过真实A301SO的27项直接值及init_cred类型化对象定向门，本地API/engine/Android与隔离消费者/发布元数据门通过；完整合成失败矩阵与设备门仍未关闭。K5-P PhysicalLayout、正式Maven发布、GhostLock集成及真机产品门仍待后继批。当前工作树为`:api/:engine/:android`；新两制品目标见唯一计划 §0.5，E1、E2a、E2b 已获实施批准并通过本地适用门，E2b 的 Pixel_5 AVD 布局门亦通过；E3–E5、F 仍待后继 gate | [Kernel Symbol Extractor 架构、发布与集成计划](kernel-symbol-extractor-plan.md) |

## 当前边界

- 2026-11-27 E3a（Symbol 文本与 ELF 流式容量）经设计复审阻断 0 后获用户批准，生产实现与本地适用门已关闭；API 36、engine 177（13 跳过）、Android host 14 均零失败／错误，真实 Mondrian proc 快照为 `REDACTED`。GKI `vmlinux` 与独立 System.map 真实来源对拍仍 `NOT_RUN`；E3b 内嵌 kallsyms、E3c Code、E4–E5、F 仍待后继 gate。详情见唯一计划 §0.5。
- 2026-11-28 E3b 分成 E3b1 Image 准备层容量与 E3b2 kallsyms 搜索/Long 位置两批。E3b1 经独立定点复审阻断 0、用户批准后实施，本地 API 36、engine 183（26 跳过）、Android host 14（3 跳过）均 0 失败／错误，隔离消费者及发布元数据通过，真实 A301SO boot 符号扫描强制执行通过；E3b2a token 窄批经独立定点复审阻断 0、用户批准后已实施，本地 API 36、engine 188（跳过 15）、Android host 14 均 0 失败／错误，隔离消费者／发布元数据与真实 A301SO boot 公开扫描通过。TOKEN-02 在该子范围 CLOSED，SEARCH-01 仍 OPEN，完整 E3b2 设计阻断 1。E3b1/E3b2a 通过不等于 E3b 或 E3 完成。详情见唯一计划 §0.5。

- 2026-11-27 用户批准的 E2a 已完成：非 raw BTF 的 sysfs、Android boot、ARM64 Image、ELF vmlinux 四种显式阻塞标量流式入口接通；真实 A301SO/GKI/Pixel_5、超过旧固定额度的有效输入、Pixel_5 arm64-v8a AVD 5 项，以及 API/engine/Android host/隔离消费者/发布元数据/边界门通过。E2b 布局事件合同已由同岗独立复审关闭阻断 0／重要 0／建议 0，用户随后批准实施；API 36、engine 169、Android host 13 和 Pixel_5 AVD BTF 6 项均无失败/错误，具体跳过及样本边界见唯一计划 §0.5。

- 2026-11-27 用户已批准 E1。`BtfInput.Raw` 的阻塞标量流式扫描和单 lease 分块读取已接通；BTF JVM 定向 16 项与 raw 协议 2 项、真实 A301SO/GKI/Pixel_5 值对拍、Pixel_5 AVD 2 项、engine 全套 141 项及 API／Android host／隔离消费／本地发布元数据门均无失败。详细结果与剩余边界见唯一计划 §0.5。高页与 u32 上界按已审判据完成解析器 checked 页数计算，接近 4 GiB 的整表运行性能不在本批证据内；E1 本地适用门关闭；E2a 后续另获批准并通过本地门，E2b–E5 未获实施批准，旧 eager 路径的固定额度仍存在。

- 2026-11-27 D 批设计经非作者复审阻断 0／重要 0／建议 0，用户明确批准。阻塞 `scanCode` 和原始指令流已实现；Pixel_5 arm64-v8a AVD 上真实 A301SO boot 的 `remove_waiter` 窗口以 Capstone/JNI 对拍旧探针 PC=`0x1777430`、机器字=`0xd5384114` 且完整覆盖。D2 已移除旧 Code probe/report/recognizer 入口；本地全门结果见唯一计划 §0.5。此证据不证明 GhostLock product 设备门或 Maven 发布。

- 2026-11-26 A 批本地适用门通过后，B 批 Symbol 记录／精确查询／筛选／邻近查询的实施设计已写入唯一计划 §0.5；同岗非作者定点复审阻断 0／重要 0／建议 0，用户已明确批准实施 B 批；Symbol 记录、查询与同步扫描已在当前工作树接通，本地 API／engine／Android host／隔离 Maven consumer／发布元数据门通过；GitHub issue #301 的真实 5.10 boot 与 kallsyms 相对 `_text` 对拍通过，真实 GKI ELF 对拍、真实 raw/boot/gzip 与测试侧 LZ4 的 scratch 清理和 JVM heap pool 峰值已补验，B 的本地 Symbol 适用门关闭；厂商原始 legacy LZ4、E 批容量和完整 profile 仍未运行。C 设计经同岗非作者复审关闭三项阻断，用户已明确批准实施；BTF／StaticData／初始化对象现接入共同事实报告，旧公开对象分析入口在真实 A301SO 值对拍后退出，本地适用门已通过，API 34、engine 127（8 跳过）、Android host 13、隔离 Android consumer 9，失败／错误 0；完整记录见唯一计划 §0.5。

- 2026-11-26 用户要求以 LLVM Object 参考，用 CDA GREENFIELD 自顶向下重设计全库架构，允许取代旧目标。新设计在权威计划 §0.5；三模块拓扑及三套并存报告的旧未来目标已停止作为实施入口。新架构独立定点复审阻断 0，用户已明确批准 A 批实施；共同结果与最小同步 scan 已在当前三模块工作树迁移并通过 A 的本地适用门；内置解析期间流式输出和完整容量验证留 B／D／E。两制品 Maven 发布集与 GhostLock 接入没有据此改变。

- 2026-11-26 用户指出现有 Symbol 功能不足；K5-C3a“仅返回最近更大可执行符号地址”的实施批准入口已撤回。旧 Rust 还用名称片段发现函数／数据符号、整表邻近地址与 `_head` 回退；须重新区分通用符号事实与 GhostLock 路线判断，再设计、审查及批准。此前 C3a 审查阻断0只属撤回方案，不授权代码实施。

- 2026-11-26 用户在独立审查阻断清零后明确批准单 provider 与 recognizer 共用 `fact(key)` 候选视图。`:api` 四类报告、统一候选投影与公共报告校验已实施；raw `ProbeLookup` 和旧 `MergedReport` 保留，派生候选明确返回未支持。API 31、engine 88（6项跳过）、Android host 23项及隔离消费者／发布元数据门已通过，真实 A301SO 候选比较实际执行；范围以权威计划 §13 为准。

- 2026-11-26 候选列表与阻塞自动并行识别首批已按唯一计划 §13 完成：同一事实的类型化同值证据归组，返回候选、事实终态、来源/分析依据和证据等级；旧单 provider 入口保留。独立审查最终阻断0／重要0／建议0，用户明确批准后实施，API 28项、engine 88项（6项跳过）、Android host 23项和隔离Java/Android消费者、本地发布元数据门通过，失败／错误均0；真实A301SO boot 新入口双类事实未跳过。本机该次调用期间观测到约582MB测试进程heap峰值，不能外推低内存Android环境；已批准但未完成的 raw-BTF `extractTo` 部分代码仍暂停，未批准的 candidate-after-Failed 失败语义不执行。容量目标后继恢复，正式发布、GhostLock 集成、真实跨 provider 同事实证据均未完成。

- repository 已存在，库名 `Kernel Symbol Extractor`、artifact 前缀 `kernel-symbol-extractor` 和 Apache-2.0 已由用户裁定。
- 用户已于 2026-11-18 确认 Maven Central Portal 中 `io.github.nickji2019` 验证完成；该值现为冻结的 `groupId`。
- 用户已批准用项目原创守则替换本地课件整理版；独立库的外部正文与 206 张配图副本已移除，GhostLock 原件未改。当前 `软件工程守则.md` 为 Apache-2.0 覆盖的项目原创文档。
- G0 获批，G1/G1R 历史验收和 K1 的 96 项对象合同测试保留在权威计划。当前三模块工作树的依赖、签名演练和隔离消费者证据见该计划 §3.1 与 §13；这些历史证据不批准 §0.5 的两制品目标。K4-T 的 BTF／Symbol 报告保留，旧 Code 报告已在 D2 退出、原始 probe 查询及独立的最终事实合并；适用隔离输出门与未验项以权威计划 K4-T 实施段为准。公开边界为 Java 对象；调用者负责落盘、序列化、导出，以及何时调用库的格式转换函数。
- 2026-11-20 用户取代 K3 后续的隐式 boot-to-BTF 入口：caller 显式调用库的内核 artifact 转换函数，BTF provider 只消费准备好的 BTF Java 对象；§13 的原K3第二批合同曾完成作者自检、非作者只读审查及用户批准，随后被K3-R对象合同取代。用户要求公开方法阻塞、内部允许普通Java线程或受支持JVM的虚拟线程且不得轮询；现行顺序实现及后续调度约束见§13。GhostLock 联发科物理地址来源研究已收在权威计划 §0.4，物理布局 provider 不纳入 K3。
- 2026-11-20 用户要求清理来源验证及各类非必要摘要，明确跨来源同核由caller负责；K3-R 现行设计取代 K3b revision-2 的同核比较。撤回前设计审查结论只属历史；生成ID方案已撤回，现行公共合同经非作者定点复审（阻断0／重要0）及用户明确批准，运行时批与独立发布清理批已本地验收。旧K3b批准／验收不算K3-R通过；Central上传未执行。Gradle publisher仍自动生成标准checksum，PGP签名和wrapper校验保留，均不进入Java report。
- K0公开探索确认`io.github.nickji2019`尚无Central artifact，用户随后确认Portal namespace已验证，并明确允许从当前Git配置读取公开联系邮箱。POM developer identity已冻结为`Nick Ji <nickji2019@outlook.com>`、organization=`NickJi2019`、organizationUrl=`https://github.com/NickJi2019`；release signing fingerprint冻结为`C69DF4389839222BDC89891D2431E67A03D11018`。公钥分发留 K6 真实发布前关闭。当前仍不授权commit／push／upload。
