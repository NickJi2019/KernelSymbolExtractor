# KSE 当前计划

## Sony 5.10 规则样例回归（M）

纠正落点：将研究树 19 条显式规则接入当前树的 CLI 样例和测试，取代只在研究目录验证的做法。沿用 samples/code-rules/requests、RequestCodec 和 CliTest 的真实 CLI 路径，Boot 由调用者提供。Linux kallsyms 只供定位，独立 BTF 查询供 5.15 对照，不替 Code 补票。无需另建解析器、生产内置规则或运行时依赖。保留原三规则样例，检查无镜像解码、5.10 全部字段、5.15 双来源不足反例以及完整输出。

验证：2c1fe64 产物、Java 17，SonyBootRulesTest 3 项通过，无失败、错误或跳过。SO-54C 5.10 字段 15/15 可用，合计 23/25，两张布局无表。A301SO 5.15 字段 14/15 可用，合计 24/25。另跑纯 BTF，15 个偏移与纯 Code 候选均一致。pi_blocked_on=2224 仅一条规则提供两份证据，仍不满足双规则要求。外置证据 sony510-research-2c1fe64/sony515，按镜像与策略区分，不推及其他设备。

## 1.1.0 集成回归 · API 31 兼容（M）

43264a5 共享输入定向 14 项全过，五门补测后 1291 通过、28 条件跳过。Java 及 Android 宿主 17 项和 D8、R8 冻结调用通过。追加 release APK 实测中异步通过，Code 抛出 NoSuchMethodError。R8 映射指向 SemanticPatternRuntime，main 同样含三处 Stream.toList。沿用本类已有 JDK Collectors.toList 收集顺序，不增加兼容层或改变消费者构建。Witness 仍由已有构造器冻结列表，Frame 用 List.copyOf 保留快照。仅修平台链接，不改推导或公共合同。先复核 API 31 两项，再核对最终回归、消费及真实报告。

## 1.1.0 集成回归 · 共享输入调度修正（M）

首轮候选 75bc4fe 触发 ExtractionTaskTest.sharedSourceDescriptorsDoNotOverlapAndCloseInReverseInputOrder 的并发读取断言。OwnedExtraction 准备时按底层输入分组，AnalysisCoordinator 分析时却按不同描述符分组。仅调整后者的 map 键，沿用 KernelSourceAccess.identity 和现有 ExtractionExecution.map。保留各根的来源、进度、投票、失败、取消及逆序释放。不同输入仍可并行。

沿用下文 singleflight 对照的按键隔离思路。此处同键操作各自执行且串行，不能共享返回值或吞掉一次读取。已有 Java IdentityHashMap 与调度器足够，无需增加锁、依赖或跨调用状态。以原共享输入、独立输入并发及取消清理测试验证，再跑 Java 17 五门、可用条件项及 Java、Android 隔离消费。

## R-SYMBOL-ON-DEMAND · 普通提取的 kallsyms 定位与按需查找（P0，最高优先级，定位下移与按需执行已验证）

用户将本项提到 C1 后的首位，先移交定位职责，再按实际需求查找。C2 继续暂停，SLEIGH 专项、跨 provider 合扫和 R-INDEX-01 预索引另行安排。

1. 普通提取仅准备必要输入及 Image 视图。移除该入口在 EngineBridge.prepareSelected 调用 discoverImageSymbols 的依赖。显式 prepare 及其已发布子表、后续查询和记录流保持兼容。
2. 在 Symbol 执行时按根合并显式查询和实际生效的 Code、Static Data 等隐含需求。无可执行需求时，kallsyms 定位、专用读取与名称物化均为零。需要时在本次借用内按 Image 及需求复用完整的正负发现，失败和取消不得记成缺失。复用 T1–T3 的验证与筛选，只保留必要锚点和命中，保留邻近查询所需范围。
3. 设计先核对原有子表枚举、来源身份和失败时点。不能只删回调或直接改走通用单表路径。保留多表独立证据、重复来源、冲突、损坏恢复、必要读取失败优先级、取消及借还。无索引时允许必要遍历，首个命中不能替代完整性检查。不扩大缓存，不建跨调用字典。

验收分别覆盖无需求、仅隐含需求、重复精确查询、多表冲突、邻近与显式准备兼容。分阶段记录真实定位次数、名称遍历和物化、读取与取消，核对 Sony 完整输出和同机性能。单纯移动耗时归属不计性能收益。


### N1 → I1 → I2（M，三批已实施并定向验证）

仅 EmbeddedKallsymsParser、IndexedImageBytes 与相关测试。沿用 Linux kallsyms 的压缩引用和首字符类型语义、T4 的 ripgrep 分块与 memchr 必要条件预筛。离线解析仍需保留所有合法分割、失败、冲突及取消；使用既有 reader、环和验证器，不引入索引库。N1 仅普通精确需求且同页严格字符字典，锚点并入长度掩码，可能命中仍原样核对。I1 页内对齐索引优先，跨页维持读取顺序，保留 M1。I1 确有收益再做 I2，延迟填充原 257 个边界，避免额外取页；不扩大缓存、不改 C2。每批定向测试、两镜像的探针及报告、A301SO speed 配对；无收益回到上一批。

```mermaid
flowchart LR
  P[现有页] --> I[索引必要条件与 M1]
  I --> R[恢复原边界并核对字典]
  R --> N[压缩长度及类型]
  N --> H[可能命中才全名核对]
  H --> V[各表原有布局验证与投票]
```

N1 同页严格字符字典及同页引用行走长度预筛，碰撞仍由原哈希和全名核对。I1 先筛同页索引首两项，保留跨页原读序，四对耗时 3.825 → 3.597 s 后进入 I2。I2 只丢弃本页下个探测块之前必被 257 个后续边界覆盖的记录，遇到可能的长 marker 停止跳过，探测块内保留所有结束解释。稀疏页继承原环。定向 15、38、39 项及补充 2 项，去重 47 项，无失败、错误、跳过。

沿用 T4 同两镜像和 25 项请求。各批 5.10/5.15 填页 870/892，readMarkers 290/312。共 51 份完整报告逐字节一致。A301SO speed，基线 58ec09490536，N1 1c91884adaf2，I1 b67bca562f8b，I2 747bb819d671。N1 单批机器速度不同（同批 1.707 → 1.668 s），不跨批相减。最终交错四组 base/I1/I2，耗时 4.113/3.574/3.240 s，CPU 3.601/2.892/2.603 s，RSS 182.79/181.03/180.04 MiB。另四对 PSS 95.78 → 96.81 MiB，私有 91.85 → 92.91 MiB，ART 累计 105 → 101 MB，热缓存 rchar 155.04 MiB 不变。400 Hz Simpleperf 各一次，定位 682 → 340、token 374 → 121、名称 246 → 156 样本。C2 保持暂停。证据 art/t4m1/n1i。

### Symbol 重复检查收口（M，已完成定向验证）

范围为 internal/input/symbol 的 TextSymbolParser、ElfSymbolParser、EmbeddedKallsymsParser 和 internal/provider/symbol 的 SymbolScanCoordinator，定向测试。沿用 T1–T3 的 Linux kallsyms 布局、T4 的分块策略及现有 JDK UTF-8 解码和 ELF 记录合同。对照 Linux [kallsyms.c](https://github.com/torvalds/linux/blob/master/kernel/kallsyms.c) 的压缩引用、类型前缀与逐项展开，复用一次展开所得长度和字符，不照搬已绑定单表假设。文本扩容、ELF 追加已有界限，保留本库损坏、编码与取消语义，直接复用现有 JDK 和解析器，不引入新依赖。

1. 文本去掉行终结时不可达的二次超限，ELF 去掉每块开始时重复的名称上限。验证边界、乱码、晚失败和清理。
2. 内嵌表去掉已由计数公式、索引读取得出的重复判断，合并旧/新相对布局的填充检查。保留原读序、候选范围和每表投票。验证大小端、短表、跨页、畸形与冲突。
3. 名称走查以引用长度和实际展开计数为准。精确名称随第一次字符遍历比较，片段沿用已验证长度；复用过滤逻辑。仅在已确认完整过滤的内嵌路径避免外层重复匹配。验证全名、空 token、片段、邻近、取消和失败，再对照 Sony 完整报告。

保留：无索引 Image 遍历到末尾、非命中记录的结构及名称合法性、哈希命中后的全名判断、地址单调与锚点、重叠候选等价、多表独立性、邻近全局平票和非内嵌入口过滤。保留分块片段匹配的资源边界，不建逐词缓存，不改 C2、公开 API、执行阶段或生产额度。

实测：三批 12、20、31 项，补充 5 项，去重 54 项，零失败、错误、跳过。外部计数探针原按 String 处理地址模式导致 VerifyError，已兼容 Encoding 并保留失败证据。Sony 5.10/5.15 JVM 25 项完整报告逐字节不变，Symbol 仍为 870/892 次填页。A301SO speed 同一请求，对照 T4+M1 ec0dae2f5542 和含地址简化的最终版 58ec09490536，预热各一次、四对交错，10 份报告一致。中位数耗时 4.193 → 4.127 s、CPU 3.653 → 3.539 s、RSS 182.42 → 181.96 MiB。无单独地址版设备对照，不能归因于单个修改，未复测分配和 PSS。证据在 art/t4m1 的 check*、final*。未改变查询主体对全部候选的结构验证。

### Symbol 地址解码简化（M，定向验证完成）

仅改 EmbeddedKallsymsParser.kt。沿用 T1–T3 对 Linux kallsyms 地址编码的核对，运行内核按构建配置选择解释，离线输入仍须逐一验证所有可能布局。复用 EmbeddedKallsymsTable.Encoding 的六种既有编码和顺序，删除字符串往返转换，在布局阶段确定 per-CPU 属性，逐行仅使用宽度、基址与标志。保留无符号溢出、地址顺序、锚点、多表及取消判据，不改 C2。定向核对六种布局、大小端、歧义、邻近、读取及中断和两份 Sony 完整报告。

9 项通过，失败、错误、跳过均为 0。JVM entryAddress 字节码已无模式字符串比较。Sony 5.10（退出 1，原有 14 项无候选）和 5.15（退出 0）的 25 项 CLI 报告逐字节等于 M1。证据在 art/t4m1/address*。本批未复测 ART 性能。

### T4 → M1 · 流式定位局部优化（M，已实施并定向验证）

仅改 EmbeddedKallsymsParser.kt 和相关测试。沿用 [ripgrep](https://github.com/BurntSushi/ripgrep/blob/master/crates/searcher/src/searcher/mod.rs) 分块读取和 [memchr](https://github.com/BurntSushi/memchr#algorithms-used) 廉价必要条件预过滤思路。二者不提供本库的变长字典、BE24 布局与借用失败合同，复用现有 Kotlin 分页器和验证器，不引入 native 或预读。
T4 用 257 个边界保存最近 256 段，验证成功前不复制集合，yield 前独立构造 spans。通过后 M1 在首遍对齐 NUL 上只看当前页，首个无法排除的长前缀即停，保留最多三个 marker 可达的完整 2320 字节近区。受限路径不跳计费。验证环绕、空段、跨页、多表冲突、短表、BE24、失败取消和 Sony 完整输出、页填充及 ART 对照。C2 暂停。

```mermaid
flowchart LR
  S[页内 NUL] --> R[257 个边界] --> T[原 token 验证]
  S --> P[保守排除前缀]
  P --> M[仍可能的 marker 区间]
  T --> M --> V[逐表完整验证]
```

验证：T4 11 项，M1 21 项及补测 10 项，去重 32 项，零失败、错误、跳过。计数探针首次缺少 ASM，修正 classpath 后核对。沿用 P0 两份镜像、1.1.0 和 revision 1 请求 05e5bbf74d8b，27 份完整报告逐字节一致。5.10 / 5.15 的 readMarkers 起点分别由 4,219,556 / 3,954,679 降至 290 / 312，填页 517 / 484 各降至 1；其余扫描和名称行数不变。长前缀或跨页无法确认时保留搜索范围，收益依赖布局。

A301SO speed，原版 025072de4cfc → T4 f657c0090b8b → M1 ec0dae2f5542，四组交错中位耗时 4.725 → 4.370 → 4.195 s，CPU 4.071 → 3.749 → 3.505 s，RSS 180.85 → 179.57 → 182.54 MiB。另四对原版与最终版 PSS 100.75 → 103.01 MiB，私有峰值 96.29 → 98.56 MiB，ART 累计分配 100.5 → 105 MB，rchar 185.23 → 155.04 MiB，read_bytes 均零。内存波动仍在，不宣称降低。另一次 400 Hz Simpleperf token 栈 491 → 369，队列相关 161 → 0，readMarkers 73 → 0 样本。原始证据见 P0 同级 art/t4m1。

### P0-1 · 入口核对与执行边界（用户已选 A，独立审查通过）

沿革 P0-FAILURE-ORDER：依 AGENTS.md 第 1、3 节暂停改变可见失败合同。CliExecution 逐根准备，OwnedExtraction 先收束准备任务，之后才运行 AnalysisCoordinator。根 A 定位读失败、根 B 输入准备失败时，延迟 A 的实际读取会改变先报告的错误和阶段。用户确认接受准备优先及定位归 analysis，保留清理优先、取消与具体原因，B 仅作沿革。

现状：EngineBridge.prepareSelected 通过 PreparedSelection.prepare 把发现回调传给 ResourcePreparation；ImageSymbolDiscovery 把描述和子表写入 owner。KernelExtractors.symbolViews 在请求筛选前枚举子表，AnalysisCoordinator 为每个子表单独投影。直接删除发现回调会让 walkPrepared 退回通用单表路径。子表 origin 与 Image 相同，保留独立投影次数和物理区域是必要条件。

审查修订：SourceProgress 计计划步骤、ExtractionProgress 规划后分母固定，未承诺按物理表计数。普通每个 Image 一步，内部每表一份独立投影，不动态扩分母。定位抛 AnalyzerOutcomeException 封装原 FailureStage 与原 code/detail 一致的 Failed，绕过 stoppedReport 和通用 analysis.failed 包装，取消优先和 cleanup 优先不变。验证普通单根读取失败、后根准备失败竞争、串并行及进度、CLI 同路、显式资源兼容。

采用 A（真正延迟）：普通 prepareSelected 只产资源视图，保留 ELF 及树的需求选择。Java 与 CLI 复用 ownedPlan 入口。在 AnalysisBindings 的默认 Symbol 操作绑定借用内的多报告执行，由 AnalysisCoordinator 在已有请求筛选、身份去重、借用之后执行。只对普通 Image 生效，替换实现不回调默认实现。SymbolExtractionCoordinator 按实际请求使用 SymbolQueryCollector.exactNamesOnly，调用一次 locate；按 locations 顺序复用 emitLocated，每表独立 collector、报告、投影及证据，空表仍投影定位终态。借用内消费完毕即释放，不把查询专用元数据写回 owner。来源仍用父 Image 坐标。定位硬失败需在进入普通可恢复读取捕获前映射到分析终态，禁止将失败当作缺失。显式 prepare、子表、记录流继续走旧路径。

淘汰 B（保持旧顺序）：普通 prepareSelected 只建视图，Java 和 CLI 在每根成功后、下一根及资源快照前调用按需 Symbol 发现，沿用原 owner、子表、失败及清理规则。定位仍占每根准备时段，不能按候选 A 宣称执行延迟。

```mermaid
flowchart LR
  A[普通输入] --> B[按需建立 Image 视图]
  B --> D[分析时按实际 Symbol 子请求借用]
  D --> F[定位并筛选]
  F --> G[逐表独立投影]
  H[显式 prepare] --> I[保持原子表和复用合同]
```

参照本计划 R-PROVIDER 的 Volatility 3 PluginInterface 与 drgn Program，复用声明与执行分离、有序查找机制。A 更接近按调用执行，B 保留旧失败时序；两者均不采用首命中停止及跨调用缓存。已有绑定、借用和投影足够，无需 Python/C 运行时或新依赖。验证补双根竞争、替换实现零默认调用、负发现不回退扫描、单/多 worker、显式准备原子表和原 selectedRows 地址读取故障向量。不能以替换旧断言来掩盖真实故障。

### P0-2 至 P0-4 · 实际执行与验证

普通 Java/CLI 只准备 Image 视图，实际 Symbol 步骤按已筛选子请求在原借用内定位。空发现消费原终态，多表逐张投影；不向普通 owner 写回查询索引。显式准备及记录流沿原路径。更新中英文异步及 CLI 指南。测试首次编译发现引用了其他测试的私有 reader，改用真实借用。替换测试原假设仅读一次头部，ResourcePreparation 的根格式与载荷格式检查各读一次，改断言完整范围 [0+64, 0+64]，无载荷读取。最终去重 30 通过、零失败/错误/跳过。CLI 在 IndexedImageBytes 第一次填页注入 OptionalReadFailed 后，纯 BTF 输出不变，符号查询退出 3，analysis / resource.read_failed。

Sony 5.10/5.15 JVM 完整报告及遍历计数与 C1 一致。5.15 纯 BTF 无符号扫描；仅 Code 隐含依赖、单符号、八符号各一次名称遍历，物化 4、3、9 个名称。A301SO speed，C1 fb052cf7592f → 025072de4cfc，14 份完整报告一致。Simpleperf 旧版 940 个 locate 栈经准备，新版 928 个均经 Symbol 执行。四对中位数耗时 4.728 → 4.707 s，CPU 4.083 → 4.127 s（四对均略升），RSS 180.24 → 182.77 MiB，另四对分配 98.5 → 99 MB、峰值 PSS 101.22 → 100.17 MiB，读取均 185.23 MiB / 3736 次。没有证明加速。证据在 C1 同级 art/p0。单符号仍检查 3954679 个 marker 候选，算法缩减留待独立归因；C2 未动。

## C1 · kallsyms 候选循环取消检查（M，已完成）

沿用 T1 的 Linux kallsyms 格式参照，离线扫描仍需拒绝无效候选。沿用 JDK Thread.isInterrupted 的非清除语义和 SourceReader 的读取检查，不能用清除中断标记的 interrupted 或缓存中断状态替代。仅流式廉价循环按 64 次工作检查，保留页、深入验证、终态、异常和已有额度边界。先 token 后 marker/count，C2 不动。定向验证后以 A301SO speed 对照完整报告、检查次数、取消响应及资源成本。

C1a 25 项、C1b 21 项，去重 39 项，零失败、错误或跳过。每批 Sony 5.10/5.15 报告逐字节一致。A301SO 5.15 同一 25 项请求，speed 547fae413a1a → fb052cf7592f，20 份报告一致。各四对中位数，耗时 5.480 → 4.724 s，CPU 4.833 → 4.063 s，最大 RSS 183.14 → 178.01 MiB，另测采样峰值 PSS 102.25 → 96.61 MiB，分配均为 105.5 MB，读取均为 185.23 MiB。内存有反向样本，不认定稳定下降。调用线程中断状态查询 12086515 → 3573196，Simpleperf token 和 marker/count 中断栈 291 → 10，保留 64 间隔，未扩大到 256。40 次取消均返回 130，无报告或残留。普通线程 marker 返回最大值 16.645 → 26.952 ms，独立探针首次观察中断中位数 6 → 11 µs，未证明尾延迟等价。原始证据见 T3 同级 art/c1。

## T1–T3 · 普通精确符号提取（M，已完成）

沿用 R-SYMBOL-SELECT 对 Linux kallsyms 的比较。内核按 token 引用展开名称，离线处理还需验证不可信表及独立候选，不能依赖运行内核的全局表或照搬首个命中即返回。复用现有扫描、名称哈希与地址校验。T1 仅在 token 本身验证完成后排除全空字典。T2 将普通入口本根实际精确需求送到已有发现回调。T3 校验时逐行匹配，只交接候选内稀疏命中，保留地址模式、独立性与终态判断，需求不覆盖则原路径。显式准备、邻近、记录流不消费查询专用结果。保持必要读取失败与取消，移除冗余读取不再触发专门针对该次读取的人工故障。每批定向测试和 Sony 两份完整报告对照，最终 A301SO speed 配对与独立诊断。不改缓存、额度或 C1/C2。

T1 13 项，T2 8 项，T3 18 项，需求不覆盖、必要地址读取失败及取消、伪候选后续读取补测 3 项。跨批次共 42 次执行、35 个不同测试，均通过，0 失败、错误、跳过。T1 使 Sony 5.15 marker 起点 8165010→3954679。T2 计数不变。T3 仅在精确集合一致且无其他选择条件时使用命中行，地址仍在原提取阶段读取。5.10 / 5.15 定位检查 142760 / 159332 行，正式全表行数均归零，正式窗口 43→5 / 48→6。JVM 计数探针逐批完整报告相同，5.10 仍有 14 个内部事实缺候选，退出 1。

外置 symbol-select-20261229/marker/token/queue/scalars/commit-855f91a/art/t123 保存 XML、base-id、new-id、visits.csv、timing.csv、memory.csv 与 cpu.csv。基线为 A+B1+B2。Sony A301SO speed 6 对中位耗时 7.257→5.529 秒，CPU 6.499→4.884 秒，峰值 RSS 178.67→182.75 MiB。独立 4 对诊断 ART 分配中位 122→105.5 MB、PSS 102.01→98.92 MiB、syscr 4415→3736、逻辑读取 227.67→185.23 MiB。RSS 上升原因未定。Simpleperf 单对定位 1725→1228 样本、正式 Symbol 253→2，调用次数另按 JVM 探针记录。22 份 ART 完整输出与原 5.15 桌面基准逐字节相同。没有放宽中断检查，也没有建立跨调用字典。

## ART 顺序搜索（M，A、B1、B2 完成）

Sony A301SO 5.15、855f91a、speed 的 Simpleperf 与 oatdump 显示双字节 NIO 分派和热页取模仍在内循环。沿用既有 Linux kallsyms 格式及 BTF envelope 判据，参考 JDK 堆缓冲的数组视图与现有有界页读取。只对自有 allocate 缓冲用底层数组，不假设调用者缓冲可取数组。A 在两个发现循环先筛首字节，原判据继续确认。B1 固定 64 KiB 页几何。B2 在页内找 NUL，回到候选检查后重取页面，不外借数组。保留检查点、读取次序、冲突、损坏与独立来源。各批只跑受影响测试，最终同机配对完整报告及性能。C1/C2、共享扫描与缓存扩容不在本批。

A 定向 27 通过，GKI ELF 与 Pixel sysfs BTF 组合样本缺失跳过 1。B1 通过 11，B2 通过 25，联合补测通过 5。新增大端跨窗反例首次误将扫描终态写成转换终态。核对 onDamage 与 sourceEnd 后分别断言扫描 PARTIAL、btf.target_mismatch 和损坏证据，以及转换 TARGET_MISMATCH，单测通过。总计 69 通过、0 失败、0 错误、1 跳过，保留初次反例失败 XML。

外置 symbol-select-20261229/marker/token/queue/scalars/commit-855f91a/art/abc-no-c 下 base-id、new-id 和上级 identity 绑定镜像、请求与产物。Sony 5.15 同机 speed 4 对中位耗时 9.311→7.254 s，CPU 8.606→6.505 s。独立 4 对诊断中位 ART 分配均 122 MB，PSS 100.97→101.53 MiB，新版一次短峰 126.82 MiB，逻辑读取均约 227.67 MiB。单对 400 Hz Simpleperf 中 BTF 发现 618→92 样本、token 搜索 876→623、中断查询 767→774。全部 18 份报告与原桌面报告逐字节一致。仅证实本机组合收益，没有消除重复遍历，不宣称内存下降。

## R-SYMBOL-SCALARS · 定位临时分配（M，已完成并收口）

沿用 R-SYMBOL-PREFIX 的 Linux kallsyms 对照。离线解析仍由 KSE 检查输入范围和字节序，复用 IndexedImageBytes 和 u32 的负值哨兵约定。外部 queue 探针在 5.15 冷启动中观察到填充检查的范围与迭代器分配、剩余 u16 装箱。先用顺序 while 保留空区间、短路与异常顺序，再以原生 Int 的 -1 表示 u16 越界。逐批验证受影响调用及同批 Sony 输出，比较冷、热定位 CPU 和分配后收口。队列、marker 算法、地址及名称回调、执行阶段均不调整。

P0 定向 20 项通过，Sony 两份混合报告逐字节一致。P1 定向 14 项通过，两批各 0 失败、错误、跳过。

最终产物 p1.jar SHA-256 `33ef202984387460cfadc5cc5f31c7bb3aabffed67dfb3cf3a84a4f951b85040`。外置 symbol-select-20261229/marker/token/queue/scalars 保存 XML、summary.json、边界结果和原始输出。双端序 131072 个取值、越界、空区间、短路、跨页错误传播和重试通过。三版 108 次性能提取报告逐字节一致，最终独立 Symbol 报告与筛选流 7373 / 7972 条匹配及终态不变。
相对 plain.jar，5.10 / 5.15 六次独立 JVM 首次定位分配中位数 43.36 → 40.61 / 33.75 → 32.63 MiB，首次 CPU 接近。两 JVM 各第 4–7 次热态定位分配约 32.75 / 28.65 MiB 不变，线程 CPU 234.17 → 199.92 / 279.68 → 240.95 ms。只评价定位阶段。不延伸至其他优化。

## R-SYMBOL-PREFIX · 顺序候选短路（M，完成，仅保留 token 索引否定复用）

沿用 R-SYMBOL-SELECT 的 Linux kallsyms 参照。内核消费构建时确定的索引，KSE 必须区分索引本身无效与当前 token 切分不匹配，不能假定首表有效或直接复用 C 查表实现。上轮 CPU 采样中 token 枚举占定位的 60.89% / 45.60%。仅在本次顺序枚举中记录首两项已证伪的索引位置，保留队列、取消检查与跨页原路径。第一批验证通过后，比较 marker 首字节预判与现有 zero 短路，仅保留实测有益的写法。保持阶段、页面、独立表及显式 prepare 合同，按同批 Sony 报告与流、分配、CPU、补页、时间和 RSS 对照。

第一批 21 项通过，含同一索引不同切分与空尾 token。两份 Sony 混合报告、独立 Symbol 报告及记录流逐字节一致。进入首字节预判与 zero 对照。

初版 token 在 5.15 线程分配中位数 33.87 → 36.03 MiB。字节码两次 u16 经 Integer，改用既有 u32 一次读取同页且已验证范围的首两个索引，按序拆分，复核分配。zero 两侧 marker CPU 样本增加，淘汰。首字节写法与调整后的 token 重新配对。

最终保留 plain.jar（SHA-256 `02c99a2dc7305442be6278be639e481cb1cfd1b806004d7c60f156e573874934`）。首字节预判相对 plain 两输入均仅 3/6 对更快，5.15 峰值 RSS 5/6 对更高。两种 marker 实验均已移除，重新构建逐字节等同 plain。token 初版和最终版各 21 项，初版两种 marker 与最终首字节对照各 14 项，各次 0 失败、错误、跳过。混合 25 项报告同 M4，独立 Symbol 报告与 init 流同上轮（7373 / 7972 匹配及终态）。
证据在外置 symbol-select-20261229/marker/token。初筛 summary.json，最终 final/identity.json、final/runs.jsonl、final.json 及 paired-alloc.json。5.10 / 5.15 前缀检查降至 1117935 / 961169，定位补页保持 1381 / 2006。每输入六对无插桩 CLI 中位数 0.895 → 0.845 / 1.090 → 1.035 秒，RSS 228.63 → 220.50 / 246.73 → 226.73 MiB。另六对线程探针定位 CPU 423.19 → 336.64 / 443.69 → 422.43 ms，分配 44.63 → 44.40 / 33.79 → 34.65 MiB。三轮初测和六轮追加分配值有波动，不能认定装箱是唯一原因或有稳定分配收益。

## R-SYMBOL-MARKER · 定位候选提前排除（M，两批定向验证已完成）

沿用 R-SYMBOL-SELECT 的 Linux kallsyms 对照与 twoB 基线。内核已知序号表位置，离线定位只能用本库 validMarkerSuffix 已要求的序号唯一性排除不可能布局，不能照搬内核索引查找或假定表存在。5.15 探针确认 680 次候选 marker 补页中 679 次已超前缀，95 个必需多项 BE24 的单 marker 窗口前两项重复。
先在读偏移前检查所需 marker 数，再仅对当前页能判定的单 marker 必需多项序列检查重复。保留传统布局、短序列、多表、完整后验、故障与取消，不改变阶段或缓存。逐批检查受影响用例，最终同输入对照两份 Sony 完整报告、读取、分配、耗时与 RSS。

第一批 11 项通过，两份完整报告与基线逐字节一致。5.15 候选 marker 补页 680 → 1，5.10 保持 2。进入第二批。

第二批 16 项通过，两批各 0 失败、错误及跳过。最终 second.jar SHA-256 为 `af40ed7481bb4beeb647dfcfcffe3161f005ce322817e6aac210c73f5a5b1053`。证据位于外置 symbol-select-20261229/marker，含 XML、身份、逐轮输出和 summary.json。两份 25 项混合报告、独立 Symbol 报告及 init 筛选完整流（7373 / 7972 个匹配及终态）逐字节不变。5.10 CLI 仍按预期退出 1。
每输入独立 JVM 交替顺序 6 对，另排除 1 对预热。5.10 / 5.15 定位补页 1381 → 1381 / 8861 → 2006，CLI 耗时中位数 0.930 → 0.930 / 1.285 → 1.090 秒，峰值 RSS 260.74 → 252.94 / 264.73 → 264.41 MiB，RSS 配对方向不一致。独立探针每版 3 次的定位线程分配中位数 42.39 → 42.29 / 41.99 → 33.64 MiB。读数为窗口填充，不等于物理磁盘 I/O。

## R-SYMBOL-SELECT · 普通查询的物化和名称复用（M，第一、二批已完成定向验证）

本次仅优化已定位 Image 上的普通精确查询及定位器内重复的名称检查。定位时点、显式 prepare 与独立表身份、顺序、失败阶段、取消、完整记录流及原验证职责保持不变。不迁移其他工作树，不做跨调用索引、共享遍历或生产额度。

基线沿用 M4 最终 JAR 和两份 Sony 输入及同一混合请求，摘要见外置 symbol-select-20261229/inputs。独立进程中以 ASM 统计窗口填充、名称访问、工厂与 Collector 调用，另用既有 M1 分段探针测线程分配量，均逐字节比对原报告。5.10 / 5.15 正式解码 142760 / 159332 条，均只保留 8 条。两者普通与 ULEB 各完整访问一次名称，且三个地址模式各完整访问一次。5.15 定位 9001 次填充中 6296 次来自 countAt、680 次来自 candidateMarkerAt，非本批范围。

参照 [Linux kallsyms.c](https://codebrowser.dev/linux/linux/kernel/kallsyms.c.html) 分离类型判别与名称展开。内核可直接访问构建时已知的表和索引，KSE 必须从原始输入识别边界、歧义和损坏，不能复用其 C 实现或假设排序。复用现有 Parser 和 Collector，不建全量名称字典。第一批由 SymbolExtractionCoordinator 将 SymbolQueryCollector 的精确需求传给 EmbeddedKallsymsParser，在既有 ASCII 校验中按名称哈希预筛，仍核对完整名称，保留锚点、邻近查询及全流。第二批先以原始长度高位判定第二种编码是否必然等价，再验证只在当前候选内复用地址检查所需分类，不能按未验证计数预分配或让数组随定位结果逃逸。每批先执行受影响用例并核对真实报告与探针。最终交错配对无探针耗时、RSS、临时文件占用，独立列出读取和分配量。

### 实施与对照

- 第一批 one.zip 10 项通过。仅已定位且无邻近请求的路径传递精确名称集合。沿原校验逐字节计算名称哈希，按有序整数数组预筛，命中后再比对字符串。保留 _text、_end、同名记录、原始类型和地址诊断。新增同一显式 owner 上不同查询、相对地址和同哈希异名反例。两份混合请求均只调用 9 次名称工厂和 Collector，保留 8 条。正式提取仍访问全部名称和地址。
- 第二批 twoA.zip 6 项通过。普通长度模式成功且所有前缀无高位时跳过等价 ULEB 重试，定位读数降至 1473 / 8965。twoB.zip 34 项和 supplement.zip 10 项在相同最终 JAR 去重共 43 项，43 通过、0 失败、0 错误、0 跳过。补测与先前通配符重合 1 项。每个已校验行保留一个分类字节，按已访问行增长。不同地址布局仍独立验地址、排序、基准和范围。Candidate 不再持有 NameFacts。紧凑路径保留原工作量计数，定位时点、显式枚举、清理、取消与冲突合同未改。
- 证据在外置 KernelSymbolExtractor/evidence/symbol-select-20261229。最终 twoB.jar SHA-256 为 `2f4c6fea8f2fc75e6f92f1ca9bfb83424a8b4e4f5e2a3b720c946f598aed74d3`，与 M4 的 23 个差异条目均为内部 Symbol 实现。两份独立 Symbol 报告与 init 片段筛选的完整记录流（7373 / 7972 个匹配，含终态）逐字节同 M3-4。所有配对及诊断的 25 项报告逐字节同 M4。
- summary.json 记录两组独立诊断。名称校验回调行数仅统计定位，713809 → 142760 / 796667 → 159332。定位页填充 1505 → 1381 / 9001 → 8861，逻辑交付 94.06 → 86.31 / 562.56 → 553.81 MiB。正式提取仍为 43 / 48 次。三轮线程累计分配中位数（MiB），定位 65.66 → 42.60 / 71.49 → 42.03，walkTable 113.88 → 13.50 / 126.95 → 14.77。
- pairs/runs.jsonl 采用 Java 17、新 JVM、默认堆，每输入每版排除一次预热，AB/BA 六对。5.10 / 5.15 耗时中位数 1.115 → 0.905 / 1.535 → 1.270 s，峰值 RSS 中位数 267.94 → 252.86 / 328.03 → 263.63 MiB。5.10 一对 RSS 增加。采样临时文件峰值仍为 48246784 / 47517696 B，全部正常清空。未证明物理磁盘 I/O 降幅。5.15 数量回查和候选 Marker 仍占 6976 次，未在本批修改。未进行跨阶段移动，也未建立预索引。

## R-PROVIDER · Core、Input、Parser 与 Provider 的职责（M2c、M3、M4 均已独立验收）

R-PROVIDER-MOD：用户裁定以内部模块化取代公开插件方向和自动替换草图，保留现有外部调用、默认静态组装、通用输入解耦和历史 P0–P2 证据。本节为唯一执行入口。评审会话已独立验收 M1、M2、M2b-1（生产差异、30+3 项测试和四组完整报告均已复核）。M2b-2 已独立验收（65+9+3 项、账本依赖与失败传播复核）。M2b-3 Java 高层已独立验收。M2b-4 CLI 已独立验收（89 项通过，CLI 诊断、快照、发布面、Sony 配对及追加 RSS 均已复核）。ELF 按需节已独立验收（60 项去重、入口边界、缺失及共享目录复核）。设备树子视图已独立验收（反例、读取、归属、次序及显式路径复核）。条件取得和压缩复用已核对。M2b 收口的 SLEIGH 阻断已修复，五门执行完毕。补跑后按任务与用例去重，1283 项中 1250 通过、0 失败、0 错误、33 条件跳过，独立评审已逐项复核 XML 全清单，M2b 最终验收通过。

### M4 总收口（最终独立验收通过）

M4-1 至 M4-4b 已独立验收。总门从 M4-4b 验收候选 7e24b7a9… 起步，发现并修复纯合并类初始化回退。以下结果对应修复后的 7ad514bb…，未提交、未发布，不涉及性能分支或新性能实验。

评审会话已独立核对最终产物摘要、公开描述符、正常派发及纯合并类加载。五门及补测去重后 1268 通过、0 失败、0 错误、28 条件跳过，相比 M2b 无删除、无新增跳过。17 个消费者用例、API 31 D8/R8 与样例均已复核。两份 Sony 25 项完整报告分别与 M2b 逐字节一致，默认 staging 摘要不变。下文所列验证限制仍适用。

#### M4-MERGE-INIT 纯合并隔离回退

首轮普通 engine:test 实际继承宿主 JDK 21（非目标运行时），两个 TypedMergeCancellationTest 子进程均在断点前退出。用 JDK 17 沿原 childClasspath 独立复现，KernelExtractors.<clinit> 在 PREPARED 建立方法引用时提前解析 EngineBridge，导致 NoClassDefFoundError。纯 merge 不应因固定组装而依赖提取器实现。评审会话独立确认，按既有静态组装与纯合并隔离合同收回该门。保留 child17.log 和首轮失败证据，不改测试、子进程类路径、断点或断言。

沿 Java 类初始化按首次主动使用触发的既有机制，将同一份清单放入私有静态 holder，preparedBindings() 和高层运行共用。保留方法引用、常规执行与顺序，不引入锁、可变缓存或回退。验证最小类路径与完整 JAR 的 merge 加载、原两项取消、正常执行及派发、公开面和最终候选五门。对默认未指定运行时的 Gradle Test 任务仅显式选择 Java 17 launcher，不改堆、超时或测试参数。

#### M4 最终候选自检

证据在外置 KernelSymbolExtractor/evidence/m4-final-20261229。首轮 initial21.zip 共 988 项，938 通过、2 失败、0 错误、48 跳过。修复后 final.jar SHA-256 为 `7ad514bbc0a3c0a67d353c2032cae485b4fe65af2564c6655711825e39405d74`。Java 17 定向 merge17.zip 8 项全部通过。最小类路径与完整包各合并 1025 项，均未装载 PreparedDefaults、EngineBridge 或树、物理布局、Code 三个执行类。正常替换的 dispatch.trace 与 M4-4b 一致，六个闭包逐类相同。446 个非 internal 公开类型的 javap 公开签名与描述符同 M2c。

- Java 17.0.21.1 默认五门原 XML 分别保留在 engine、sleigh、packaged、cli、dist 的 zip 中。engine:test 988 项中 940 通过、48 条件跳过。sleighTest 256、packagedSleighTest 3、cli:test 48、distributionTest 1 全通过。各门零失败、零错误。
- supplement.zip 只补跑跳过的 20 项，全部通过。原 M2b 默认已覆盖的 12 项恢复 A301SO 输入，另含 Sony 5.10、A301SO XBL、issue 798 三项和多表输入五项。按任务、类和用例名去重共 1296 项，1268 通过、0 失败、0 错误、28 条件跳过。matrix.json 和 skips.json 对照 M2b 补跑后 1283 项，新增 13、删除 0、新增跳过 0，解除 5 项多表跳过。余下缺指定快照、匹配配置、压缩镜像等条件，不计通过。
- 本地 build/m4-final-consumer 的 1.1.0 JAR 与 final.jar 逐字节一致，AAR SHA-256 为 `1cbf9ed6dd5f2c245ad1a33818578064d2c129f5b100bda9c513207830fa726d`，适配器 classes.jar 与 M2c 一致。模块元数据、消费者解析字节、原默认 staging 的 60 个文件摘要均核对。冻结调用者在 Java 17 上的两种资源、关闭、打开失败、查询及消费结果同 M2c。Java 4 项、Android release 本地单测 13 项全部通过。Java 默认样例输出 0x1020，首次误将默认模式与 all 比较，按相同 all 参数复核 25 行一致。
- 同指纹 API 31 只读模拟器，冻结入口 D8full 与 R8 均验证两种资源及大小、关闭和失败，Android 消费四项通过。D8 补同包资源前后 DEX 摘要相同，R8 和 release APK 均核对身份、SLA、说明及许可，服务条目按映射改为 META-INF/services/d，工厂名和内容保持。D8/R8 仍报告 Kotlin 元数据 2.5 超过支持的 2.4，D8 部分类重写告警随实现类变化。未证明元数据无损。另装调试样例，界面显示 0x1020。以上不代替实体设备或 release APK 端到端验证。
- mixed.input.sha256 顺序为请求、最终引擎、CLI、Sony 5.10、5.15。两份 25 项混合完整报告分别与 M2b 逐字节一致，终态均 completed。5.10 可用 11、无候选 14、退出 1，5.15 可用 25、退出 0。见 mixed.json 及两份 report.json。

复盘。仅验证可替换和静态闭包会漏掉类初始化触发的依赖。纯合并首次使用与 prepared 实际执行必须分开观察，前者已有原始最小类路径取消用例覆盖。此次保留原断言，不增加第二套组装。

### M4-4b 固定执行绑定

沿总图和原静态组装裁定。AnalysisBindings 现有普通操作及 StaticRead 已支持固定方法引用。仅追加三个有类型的执行合同，对应树、物理布局与 Code 原方法签名；默认引用只在 KernelExtractors.PREPARED 装配。树写入本次选中属性列表，物理布局读取该列表，Code 消费本次需求和原阶段报告。保持条件、调用次数、检查点、借还、合并、异常和身份加载器原位。不让合同默认回调具体实现，不引入注册或查找层。

```mermaid
flowchart LR
  A[KernelExtractors 固定清单] --> B[AnalysisBindings]
  A --> D[树、物理布局和 Code 的默认方法引用]
  C[AnalysisCoordinator] --> B
  B --> S[声明与观测数据合同]
```

逐边替换，核对被替换默认零调用、另两项独立、属性来源及阶段、故障取消、正常入口。按最终字节核对协调器和工作合同的传递依赖，另用 M3-4 原子集适配配置适配新增参数，在隔离目录独立编译排除三个执行实现，保留验收时原件。本批定向验证与最终回归分别记账。

#### M4-4b 实施与自检（已独立验收）

- AnalysisBindings:60、68、75 三个包内函数合同由 KernelExtractors:250–252 唯一默认组装。AnalysisCoordinator:514、516、611 在原位调用。树和物理布局仍共享本次属性列表、检查点、身份加载器；Code 仍在前批提交后取原依赖报告。未改执行方法、阶段或借还。定向 XML 去重 engine 17、CLI 1，18 通过，0 失败、错误、跳过，含正常入口、同类替换、属性隔离、失败、取消、A301SO、六 Provider 报告。
- 逐边替换测试每次只替换一项，另两项保持真实默认。对候选 JAR 另做 JDI 方法入口观测，三次顺序分别为替代树→物理→Code、树→替代物理→Code、树→物理→替代 Code。被替换的默认方法各 0 次，另两项各 1 次。树替换为空时物理方法仍调用但不产尝试，说明不能只用报告条目反推调用次数。
- 最终 JAR SHA-256 `7e24b7a9e5bd871f369575a95e09f1947deac4d8e583661b3324598bfcb8d063`。对 M4-4a 的 1239 → 1242 条目，17 项差异中 11 个既有嵌套类 javap -p -c 相同，余为三处生产类与三个合同。KernelExtractors 的 javap -public -s 一致。按 jdeps 包含嵌套类求传递闭包，AnalysisBindings 374、AnalysisCoordinator 551、OwnedExtraction 554、PreparedAnalysis 333、PreparedSelection 467、FactDependencyGraph 323。六组均无默认组装、EngineBridge、KernelAnalyzer 或具体 Provider 执行实现，provider 包仅见需求和映射声明。
- M3-4 适配器在本批证据目录内更新，三项未选择的执行绑定一旦误入立即失败。两子集同时排除三项具体执行、默认组装、对侧实现和专用定位。BTF 子集 428 个源码文件／1021 类，Symbol 子集 431／1011。原始源码独立构建，编译类路径无完整 engine 回流，按 JAR 清单与 JVM 加载日志复核。沿 M3-4 相同 Sony 5.10、5.15 Boot 输入，四份完整报告与四条记录流均逐字节等于当前完整组装及 M3-4 验收输出。5.10 的 BTF 缺失结果保留，不能解释为成功提取。
- 证据 `~/.codex/builds/KernelSymbolExtractor/evidence/m4-4b-20261229`，targeted.log、engine/cli 的 zip 与 JSON、candidate.jar、dispatch.trace、public.txt、changed.txt、classes.txt、closure.json、core.txt、subset.init.gradle.kts、Solo.java、两侧源码与类路径清单、运行加载日志、输出及 isolation.json。
- 复盘。组装点持有具体方法引用符合既定边界，工作合同仍有各自的参数和生命周期。此批证明三条执行边可替换及两种既定子集独立编译，不证明树扫描解析器等全部相关类可移除，不是精简发行或最终回归验收。独立评审已核对 18 项 XML、三次入口、六闭包、两个子集及八份输出，M4-4b 通过。

### M4-4a 视图与子项声明

评审会话已验收 M4-3 的 25 项、A301SO、转换／精确／缺失、多 view 和外部隔离。沿总图已批准的声明与执行边界，将原 PreparedDeviceTreeProvider 两个声明方法收归 internal.session.DeviceTreeSelection。只依赖查询、view 与子项模型。PreparedSelection 的描述、实际重绑与取得、AnalysisCoordinator 的预检与完整绑定、树分组及组合均用同一声明。

原三个调用点在取 view 后仍判断 PhysicalRegion 等类型，但原方法只返回五类树查询的 view，物理查询通过隐藏属性取得 view。收敛这一不可达分支，保留 ProviderSelection、身份、base 在先与 overlay 声明次序。完整性、错绑拒绝、资源归属和解析不移入声明。独立扫描及 CLI 绑定不是原两个方法的调用者，沿原合同验证，不扩展其实现。

```mermaid
flowchart LR
  S[PreparedSelection] --> D[DeviceTreeSelection]
  C[AnalysisCoordinator 预检与借用选择] --> D
  T[PreparedDeviceTreeProvider] --> D
  D --> Q[公共查询、view 和子项]
```

核对五类树请求、过滤和隐藏属性、多 view、错绑、缺绑定、实际重绑、顺序和真实 ELF 子项；复核声明类的静态闭包。CodeRuleDemand 与 StaticDataMappings 的职责按依赖核对，不单为包名迁移。执行边另批处理。

#### M4-4a 自检（已独立验收）

- 原四个视图／子项方法归并为 DeviceTreeSelection.selectedView 和 selectedChildren，五类树查询及允许的 Provider 才能选中。PreparedSelection、协调器两处与树实现均已切换。新增反例锁定五类查询、排除、物理请求无直接 view 和原子项身份、乱序下标。没有新增索引、跨次缓存或执行入口。
- 首次编译因移动范围误含相邻 requiresAllDeviceTreeProperties 失败，未进入测试，记录保留于 targeted.log。按原方法及 M4-3 字节码恢复，复核该方法指令一致。fixed.log 定向 XML engine 16、CLI 5，共 21 通过，0 失败、错误、跳过，含同一 A301SO ELF 指定子项、结构化内存、错绑、缺绑定、重绑、多 view、取消及 CLI 全报告。
- 证据 `~/.codex/builds/KernelSymbolExtractor/evidence/m4-4a-20261229`，engine/cli 的 zip 与 JSON、classes.txt、各类依赖清单、core.txt、changed.txt、candidate.jar。SHA-256 `46f649636c41771a56ed8878b4e82db1027539ec5c4c00df49e421b27582b507`。M4-3 到本批 1238 → 1239 条目，17 项差异限包私有 AnalysisCoordinator、PreparedSelection、PreparedDeviceTreeProvider 及其嵌套类和新增声明。公开面未变。
- 复盘。PreparedSelection 及嵌套类 175 条直接依赖中已无树实现；协调器对树实现仅剩 collectPreparedDeviceTree。DeviceTreeSelection、CodeRuleDemand（含 Match）、StaticDataMappings 分别 16、75、32 条 jdeps 直接依赖，除自身类型外只有 JDK 与公共模型／合同，不需要因包名搬迁。上述检查不证明整个 Core 已可移除三项实现。评审会话已复核 21 项 XML 和中性声明，M4-4a 通过。

### M4-3 树属性来源交接

M4-2 已验收。按下文来源合同与已审查的作用域复用边界，去掉 Core 保存的完整 overlay 组合和物理布局未使用的 borrow。现有 QueryPlanner 和物理布局各生成一遍 payload 描述，统一同一属性依赖的定义。树实现仅从本次所选分组交付对应属性，保留原查询（含 view）、该次 FactResult（含来源及终态）和精确来源字节标记。由树在同一次组合中按实际路径与属性名取精确性，不把组合对象、读取器或所有观测交给物理布局。保留既有 hasSelectedPropertyObservation、首个符合条件的 occurrence 和完整账本顺序，外部报告不能参与此次交接。

非 overlay、属性缺失、失败、转换、同属性不同 view、外部报告及取消分别核对。仅原 overlay 的 PhysicalRegion 值需要精确行来源。收口核查 Core 对具体实现的剩余边，仅登记差距，不在本批新设组装框架。

#### M4-3 实施与自检（已独立验收）

同一个 TreePropertyObservation.physicalDependency 定义用于规划、选择和消费。仅选中分组的实际属性条目进入交接，沿用该条目的查询与结果引用，组合内部按路径和名称取得精确性。未选分组的占位条目照旧进入树报告。物理布局保留原来源判据，只接收交接列表，不再取得所有批次、借用或完整组合。没有复制 payload，未改行解释、支持链和外部合并。临时集合与属性列表限本次调用，仍有依赖查询构造与 origin 查找开销，不宣称内存或耗时收益。

```mermaid
flowchart LR
  D[选中树分组及同次组合] --> B[原树观测批次]
  D --> P[所选属性查询与 view、该次结果、字节精确性]
  P --> L[物理布局检查原来源及终态]
  L --> R[物理布局观测批次]
  B --> G[账本]
  R --> G
  E[外部报告] --> G
```

定向 XML 去重 engine 22、CLI 3，25 通过，0 失败、错误、跳过。包含 A301SO xbl_config（SHA-256 `79d535f4228e01ff76b38154bbe350da1d89fedcdf05bbe1efe66e19846d0dca`）指定 ELF 子项。保留转换原向量，再同请求对照精确 overlay、转换 overlay 和缺失 base，分别 VALUE、UNSUPPORTED 和 NO_CANDIDATE。另以真实树属性报告作外部输入，未绑定视图的属性有值，但不能据此产生物理候选；仅绑定的同名兄弟视图产生一次物理尝试。覆盖非 overlay、失败来源、取消和 CLI 完整报告。

证据 `~/.codex/builds/KernelSymbolExtractor/evidence/m4-3-20261229`，targeted.log、engine/cli 的 zip 与 JSON、changed.txt、classes.txt、physical.txt、core.txt、candidate.jar。SHA-256 `50d8ece3d3acb6de780443c9097353240f8362be42b209df91b3f3287ec4e89f`。M4-2 到本批 1237 → 1238 个 JAR 条目，17 个差异中 12 个嵌套类 javap -p -c 一致，其余为包私有 AnalysisCoordinator、两个 Provider、QueryPlanner 和新增交接记录。PhysicalLayoutProvider 及嵌套类 103 条 jdeps 依赖已排除树实现和借用，physical 包到 devicetree 实现包直接边为零。

#### M4-3 收口差距（验收时基线，后续进度见 M4-4a）

总图是目标编译依赖。对照最终 JAR 的 jdeps 与 javap，解除 Provider 间的组合依赖尚不能证明 Core 与具体实现独立。AnalysisCoordinator 仍直接引用五个 provider 包内类型。以下按职责分开处理，不能将全部引用都算作执行实现，也不能仅移动类名宣称隔离。

|位置|仍有的边与后果|最小核对方向|
|---|---|---|
|AnalysisCoordinator.java:534、536、631|直接调用 PreparedDeviceTreeProvider.collectPreparedDeviceTree、PhysicalLayoutProvider.collectPreparedPhysicalLayout、CodeRuleCoordinator.collect，默认操作仍写死在通用执行代码|沿用 AnalysisBindings 的静态组装边界，核对替换与默认零调用，不移动合并、取消或归还时点|
|AnalysisCoordinator.java:89、100、144、155 与 PreparedSelection.kt:62–63、85、196–197|视图和子项判定仍引用 PreparedDeviceTreeProvider，即使换掉两个执行调用也会留下树实现依赖|选中子项和视图关系是声明知识，可与具体解析和组合分离，保留对象身份和校验次序|
|AnalysisCoordinator.java:395、426、553–562，PreparedAnalysis 和 PreparedSelection|StaticDataMappings 与 CodeRuleDemand 直接可见，属于声明与映射，不等于调用解码器；仍需按总图核清协调层可见的声明和实现边界|先查隔离闭包和替换所需最小合同，保留原 Rule 与映射身份；不新增注册框架|

M3 的 BTF 与 Symbol 子集通过不能外推为其余实现可物理移除。此次未修改上述组装和选择器归属，也未将 M4 总门标为通过。

### M4-2 Static Data 映射输入

复核 M2b 与 M3。PreparedSelection 已按声明选择 Image，QueryPlanner 在无映射时仍补入 layout 与 symbol，AnalysisBindings 已分别提供支持判定和借用读取。剩余问题是 AnalysisCoordinator 同时拥有偏移表复制、两次内核对象判定和每个输入的构造。按既有 CLE 映射与作用域复用对照，只迁移这段映射知识。调用者给定的偏移不可由来源或符号猜测，不引入第二张资源索引或依赖缓存。

由 Static Data 模块的 StaticDataMappings 接管原 IdentityHashMap 快照，按原遍历次序校验擦除后的键值，仍在外部调用前。保留原阶段入口的内核对象与选中 Image 身份交集判据。Core 负责前批 record 后清空、取消检查、一次 mergePlanned 和后批提交。随后按 selected 的每次出现，以原 Image、显式偏移及同一份依赖报告绑定过滤后的查询，保留 supports 在合并之后逐输入执行。借用、投影、失败分类和单独直接入口不变。偏移的无符号加法及范围判断仍由原解码处在依赖可用时逐对象处理。

验证错误映射与外部调用次序、未选和无映射、跨根依赖、重复 occurrence、早期证据提交次数、依赖终态、偏移越界与 CLI 混合报告，检查静态依赖及产物差异。不改 M4-3。

#### M4-2 实施与自检（已独立验收）

- 生产改动限 AnalysisCoordinator、internal.provider.staticdata.StaticDataMappings。原校验块内创建一次身份映射，外部调用前拒绝非法键值。仅遍历 selected 实际出现的视图，按同一阶段报告构造已有 AndroidBootWithFacts。无第二张表、预读、默认偏移或跨次保存。单独直接入口、MaterialView、typed handle 验证、借还、解码及失败映射未动。
- 新增跨根测试用无 BTF 的 Image 和单独的布局表。无映射时保留两项支持事实，UInt64 全一偏移报告 static.object_out_of_range，正确偏移 512 时对象可用。目标位置 2560 读取分别为 0、0、1。三次前批尝试严格为 Symbol、BTF、BTF，两次映射各追加一个 Static Data。原重复视图测试仍按 first、second、first 读取，三份证据共用同一份前批候选。核对 record 后 clear、后批提交与 Code 顺序，未把不同 occurrence 合并。
- 定向 XML 为 engine 8、CLI 1，9 通过，0 失败、错误、跳过。证据 `~/.codex/builds/KernelSymbolExtractor/evidence/m4-2-20261229`，targeted.log、engine/cli 的 zip 与 JSON、changed.txt、nested.txt、mappings.txt、candidate.jar。SHA-256 `0c5f4f48d7c228281584f067e2317df5d5764f5c082d48032fb75b793f10b9c0`。M4-1 到本批 1236 → 1237 个 JAR 条目，差异为新类、包私有协调器及其五个嵌套类，嵌套类 javap -p -c 一致。映射类 32 条静态依赖只涉及 JDK 和本库 API。
- 复盘。映射的输入合法性与对象范围不能合并预检。独立输入 owner 额外占用一个短生命周期对象，保留逐输入 supports 与原先每个 occurrence 的请求构造。没有性能收益或模块整体独立发行结论。评审会话已核实映射身份、时序、跨根证据及 9 项 XML，M4-2 通过。

### M4-1 Code 规则需求

M2b 已有单图、跨根选择和条件依赖。复查发现显式 prepared 建图后丢弃依赖，collect 对每个命中再展开；两入口还在 requested 和 collect 重做选择。仅把方法搬家会保留三处判断。沿本节已审查的声明先行和作用域复用原则，把匹配与原符号声明移到 Code 模块内的 CodeRuleDemand，按查询和规则原序保留实际对象及依赖，同一 Rule 身份在本次规划内只展开一次。复用既有 QueryPlanner 规范化和消费边，不另建图、通用注册表或跨调用缓存。

高层和同构建 CLI 在原来源选择处仅对有可行 Image 的命中贡献隐藏查询。CLI 绑定已有规则身份校验，只有树视图需要替换。显式入口在原校验后建图，保留无 Image 时向外部调用提供依赖的行为。执行按原阶段消费选择，保留仅 Code 或谓词触发、显式排除不产观测、无匹配和无输入的区别。原验证策略、地址空间、全局基址、支持链、借还、取消和终态不变。规则模块不接触来源选择、Symbol 实现、借用或解码器。

核对多规则同目标、不同验证、显式复用、无命中、无输入、外部调用、实际解码与取消、CLI 完整报告；检查依赖方向和公开面。仅迁移需求，映射与属性交接分别验收。

#### M4-1 实施与自检（已独立验收）

- CodeRuleDemand.select 以调用者顺序和 RuleSet 顺序生成查询与匹配列表，局部 IdentityHashMap 仅在选择时存在。原 symbol 至 required 方法正文逐字相同。PreparedSelection 对同一消费者只绑定一次 Image 需求，显式 PreparedAnalysis 直接贡献；AnalysisCoordinator 在原阶段检查需求，CodeRuleCoordinator.collect 顺序消费，去除空 map 回退、重新匹配和二次展开。未改语义会话或解码。
- 新反例覆盖同目标不同规则、不同验证、排除 Code、依赖对象复用，以及显式无 Image 的外部符号顺序、两条原 Rule 的 NO_INPUT 和 caller 投影。定向 XML 去重 engine 16+1、CLI 2，合计 19 通过，0 失败、错误、跳过。覆盖实际解码、借还、取消、无命中、来源条件和 CLI 六 Provider 完整报告。追加反例只跑新增方法。原弃用警告保留。
- 证据 `~/.codex/builds/KernelSymbolExtractor/evidence/m4-1-20261229`，engine、external、cli 各自的 zip 和 JSON，targeted.log、external.log、demand.txt、changed.txt、candidate.jar。SHA-256 `f4fe8504f3831997eba9dafb632eac90b02f7bfb0b659408f2018de7a1fff26c`。对 M3-4 最终 JAR 逐项比对，13 项差异，12 项 internal 及包私有 AnalysisCoordinator。ElfDemand 同文件行号移动，javap -p -c 一致。需求类及嵌套类 jdeps 共 75 条，未依赖其他内部实现。
- 复盘。单图只能说明账本构造次数，不能证明执行沿用同一规则。现在每个命中保留引用至当次调用结束，换取不重选、不重算；高扇出下有引用存储成本。本批未测耗时与 RSS。CodePredicate 被过滤仍触发阶段的旧边界予以保留，未调整借用及失败顺序。评审会话已复核选择、规则身份、两条无 Image 路径、阶段顺序和 19 项 XML，M4-1 通过。

### M3-4 双向物理隔离验证

沿 M3-0 验收合同。每侧从仓内原始 Java、Kotlin 和 SLEIGH 源码独立构建，排除完整组装和对侧实现、专用定位，保留共享 DTO、格式判定和独立校验存储。核查编译与运行类路径、清单、服务、反射、静态边和独立 JVM 加载。用同一 Boot、查询和构建身份对照默认报告与全量有序记录、终态和来源。用调用计数区分格式读取和实际发现，分别看命中、缺失、失败及复用隔离。条件输入先核对身份再补测，未具备条件的仍保留跳过。发现缺口先在此登记边界，不提前进入 M4。

#### M3-4 显式重复 Image 的窄修正

初版两套子集各自独立编译成功，Sony 5.10、5.15 的四份报告和四条完整流与默认入口逐字节相同。但高层同根去重掩盖了显式入口的缺口。M3-3 产物对同一个 Image 连续提交两次，命中和确定缺表都重复定位两次。原两次提交、来源和独立性判定必须保留。直接合并步骤或重放报告都会破坏该合同。

沿已验收的 R-INPUT-REUSE 与 Linux BTF 包络和 JDK 独立视图对照，复用原 DiscoverySet 的只读边界和损坏描述。仅在显式顺序调用中对同一操作和同一实际视图身份的重复需求绑定本次专用读取函数，按原次序执行每个步骤，借还和 worker 逻辑不变。Input 限定到同一 Arm64Image 的固定全范围、原目标和多表策略。只有定位正常完成且通过取消检查才保存结果，读失败保留失败分类，不转成缺表或重试发现。每次重新生成有界表 reader、材料及解析状态。直读、单次、不同根或视图、并行 worker 和后续调用不共享。没有全局缓存、扩大窗口、复用报告或改变公开合同。

复核计数、两次来源、缺表、损坏及冲突、取消、读取故障、多根并行、无关查询和跨调用。最终候选重新独立编译并核对两种组合。外部验证适配器只用于连接内部操作和检查记录，不能代替默认 Java 入口的失败及清理验证。

#### M3-4 实施、反例和自检（已独立验收）

```mermaid
flowchart LR
  A[显式选中视图] --> B{同一操作与视图重复}
  B -->|否| C[普通借用读取]
  B -->|是| D[本次绑定读取操作]
  D --> E{已完成定位}
  E -->|否| F[Input 扫描全范围]
  E -->|是| G[定位结果含缺失或损坏范围]
  F -->|完成并核对取消| G
  F -->|读取失败或取消| H[保持失败或取消]
  G --> I[每次独立有界读取与解析]
  I --> J[按原提交次序投影]
  C --> J
```

AnalysisCoordinator 在本次调用内按 operation 和实际 view 身份记录重复项，仅显式顺序调用绑定 repeatedRead。Symbol 子视图去重保持原行为。ArtifactResolver.PreparedImageDiscovery 只供重复的 Arm64Image 全范围多表读取，目标沿该视图的字节序。保存完成的表边界、损坏范围或确定缺失，发现读取失败只记类型以防自动重试。取消不提交，后续调用重新定位。未改读取窗口、投票合同、输出数、worker 分组或默认公开签名。

外置证据 m3-4-20261229，根目录是初次对照及 XML，最终证据以 final/matrix.json、final/isolation.json 和 final/candidate.jar 为准。候选 SHA-256 37189c1cb8f64f89b863adabf114426a668bdce76cc01321c16f2744ab5e69f3，版本 1.1.0，未发布。两套 Gradle 编译直接选仓内原始文件，使用独立空输出目录、关闭增量及构建缓存，依赖仅 kotlin-stdlib 2.5.0 和 annotations 13.0，Java 另见本侧 Kotlin 类。没有完整 engine 输出输入。BTF 子集 430 个源文件、1066 个 class，Symbol 子集 433 个源文件、1056 个 class。原始清单、javac 路径、服务文件、jdeps 和独立 JVM 类加载日志均已核对。公共 DTO、SymbolTextRecordSyntax 和 BtfEnvelope 格式检查保留。对侧 Provider、专用定位及完整组装不在子集。唯一服务为 SLEIGH decoder，无对侧反射绑定。最终六个通用闭包仍为 238、236、139、145、203、101，均无默认组装和两侧实现。公开 javap 对照 M3-3 不变。

|真实 Boot|报告|有序记录数，不含另存的终态|默认与隔离及修正前后|
|---|---|---:|---|
|Sony 5.15 BTF|15 个成员值|1874，含 15 个标量与两棵完整布局|一致|
|Sony 5.10 BTF|15 项无候选|21，含 17 项不可用|一致|
|Sony 5.15 Symbol|5 个值及 1 个无候选|7976，含 7972 个匹配|一致|
|Sony 5.10 Symbol|5 个值及 1 个无候选|7377，含 7373 个匹配|一致|

报告与流是独立调用。默认报告用 KernelExtractors.extract，流按需求准备后走公开 scan 或 scanSymbols。隔离报告走 OwnedExtraction、AnalysisCoordinator 和实际领域实现，流用实际 scanPrepared 与 RecordProtocolSink 校验完整终态。验证驱动只接内部操作，未复刻定位、解析或投影算法。比较每份报告的请求、构建身份、全部尝试、来源和逐项结果，流包含每条记录及终态。首次 Symbol 规范化发现 AddressValue 无值型 toString，已显式记录其三个字段并重新对照。初版空符号样本的旧 Boot 头未产生 Image，保留失败记录，以有效 v4 空镜像重新核验。

JDI 入口计数见 final/*.trace。默认与隔离报告和流每次各自定位一次，对侧零次。5.10 缺表未加载 BtfIndex。显式同 Image 两次提交，5.10 与 5.15 发现均由 2 降至 1，仍各两次执行、两个来源，old-duplicate 与 new-duplicate 报告逐字节相同。下一次调用重新定位一次。同根重复登记一次，不同根对象同路径两次。Symbol 正、负定位每根一次，已发布 owner 索引借用不重扫。替换测试记录支持判断、借用与流式计数，默认 BTF 未参与。两个 worker 以事件屏障实测同时进入不同根的发现。定向验证覆盖多表各自重读、冲突、损坏兄弟、独立家族门槛、跨调用、无关查询零新增读取、失败和取消。

最终 engine 83、CLI 3，按类与用例去重 86 通过、0 失败、0 错误、0 跳过。M3-3 条件跳过 14 项中补齐 8 项（多表目录、两份 Sony Boot、匹配摘要的 XBL），剩余 5 个固定 A2a 文件和 1 个指定 ELF 对照缺输入，仍为 NOT_RUN。旧记录不覆盖。首轮计数测试夹具误写 open，已按 ArtifactSource.openRead 修正。

**复盘**。此前计划把同根去重和显式重复视图放在一起，容易让高层通过掩盖底层重扫。验收必须同时计发现、逻辑操作、物理来源和独立证据。当前通过的是内部源码可移除与给定组合的输出等价。隔离入口仍需手动接线，未验证精简发行物。描述复用不消除每次 copyTable 和解析，也没有耗时或 RSS 收益结论。评审会话已复核最终摘要、八份输出、两份重复报告、正负计数、失败取消、多表并行和子集排除与加载，M3-4 通过。

### M3-3 分离组装和执行

沿已批准的内部调用合同顺序实施，保留公开入口、签名和原失败优先级。每步只跑受影响用例，依次核对以下职责。

1. 布局 token 存储归中性验证包。生产侧与协议验证侧分别创建、比较、终结，分别注入读写及清理故障，核对完整流。
2. 从 EngineBridge 分出准备、规划和执行职责。PreparedSelection 直接使用准备实现，旧桥签名按兼容范围委托。检查准备和选择不回指默认组装。
3. 默认入口持有不可变绑定，协调按绑定声明、借用及批量执行，流式按调用能力分派。解除 KernelScan 单例身份判断和 legacy 回调。保留 caller ProviderCall 追加语义。
4. 用相同 ProviderKind 替换绑定，经过报告与流式实际路径断言替换命中、默认零调用及协议、停止、失败行为。复核编译边与公开面。M3-4 已另行放行，结果见上节。

M3-3 已独立验收，复核 224 条去重 XML、六个闭包和替换计数。KernelExtractors 持有固定的 AnalysisBindings，按原 Symbol、BTF 顺序提供视图选择和借用操作。Symbol 展开后按视图身份去重，BTF 保留显式重复项。KernelAnalyzer 传入原入口加载器。OwnedExtraction 承接原调用快照和同步、异步共用的资源终结逻辑，AnalysisCoordinator 直接使用传入的绑定，ProviderProjection 负责事实投影。静态数据仍在依赖快照之后执行。ProviderCall 保持外部追加语义。

Java 高层和 CLI 均由 EngineBridge.prepareSelected 显式传入镜像定位函数。PreparedSelection 只根据需求传递该函数，ResourcePreparation 无默认定位器。旧桥的 preparedFdtReader 仍保留。包内故障注入方法随 LayoutTokenStore 移到 internal.validation 而改变内部参数类型，同版本测试适配同步更新。PreparedSelection.prepare 为内部调用，新增显式定位参数。未更改支持的公开签名。

```mermaid
flowchart LR
  A[KernelExtractors 与 KernelAnalyzer] --> B[AnalysisBindings]
  A --> O[OwnedExtraction]
  A --> C[AnalysisCoordinator]
  O --> C
  C --> B
  C --> P[ProviderProjection]
  O --> S[PreparedSelection]
  S --> I[ResourcePreparation]
  G[EngineBridge 绑定定位操作] --> S
  K[KernelScan] --> R[RecordScan]
  R --> V[RecordProtocolSink]
  V --> T[LayoutTokenStore 验证实例]
  F[BtfScanCoordinator] --> W[LayoutTokenStore 生产实例]
```

KernelScan 将通用分派交给 RecordScan，已拥有来源感知验证器的 prepared 流使用包内 CheckedPrepared 能力，其他流仍由通用协议验证。legacy materials 使用当前 provider 的 extract 和原记录发送逻辑，不再调用默认工厂。生产、验证两侧的布局存储分别创建和终结。跨批自检发现仅 Symbol 视图可去重，已将此选择归到绑定，并用重复表和重复映射镜像核对。

外置证据 m3-3-20261229。candidate.jar 与 engine-1.1.0.jar SHA-256 均为 97166fb97916a95552c021c446125bae92aa4050ed2c52984d580a034c217622。最初 preparation.txt 指向错误文件名，保留失败记录。preparation-valid.txt 是中间核查，最终以 classes.txt（18262 行）、closure.json 和 public.json 为准。非 internal 变动 class 中三个公开类的 javap -public -s 与 M3-2 一致。OwnedExtraction、AnalysisCoordinator、ProviderProjection、RecordScan、PreparedSelection、ResourcePreparation 的闭包依次为 238、236、139、145、203、101，均不到达 KernelExtractors、KernelAnalyzer、KernelScan、EngineBridge 或两侧具体 Provider。通用输入仍可到达共享的 SymbolTextRecordSyntax。

定向 XML 依次归档 layout、prepare、coordinator、cli、stream、replace、dispatch、owned、dispatch-final、repeat。results.json 按类和完整用例名保留最后结果，共 224 项，210 通过、0 失败、0 错误、14 条件跳过。跳过含 5 项固定 A2a 输入、3 项多表目录、6 项镜像或 ELF 条件，未据此声明真实输入通过。迁移时投影辅助函数及内部 prepare 调用点漏改造成编译失败，已补齐并保留首轮日志。

替换测试对同一 BTF 类型使用独立实现，完整报告与流式均断言特征值 73，sink 首条抛错后只交付一次并返回 scan.sink_failed。首次 JDI 方法事件跟踪在测试发现阶段过慢，断开探针，dispatch-counts.txt 不作计数证据。最终 dispatch-final-counts.txt 采用目标类准备事件和选定方法入口断点。替换借用 3 次（显式重复表两次、高层一次）、流式 2 次（完整和停止各一次），默认 BTF supports、extract、scan、借用及对应桥接入口均为 0。M3-4 验证另见上节。

### M3-2 准备与定位边界

按原 Input、Parser 分工和 Linux 格式对照，先解除 KernelImageAccess 对 ArtifactResolver 五个头部函数的依赖，再将直接表和 ELF 共用的 BTF 包络判定从整镜像搜索中分开。格式检查保持原偏移、大小端、ELF 对齐开关、损坏范围和失败次序。已有 Image、scratch 和借用生命周期不变。保留 SymbolTextRecordSyntax 的格式职责，IOMEM 不通过符号发现。显式和按需调用沿原策略，默认门面的组装依赖留给 M3-3。双向核对内部入口的静态路径，不将其算作 M3-4 的源码排除、运行时类加载或替换验证。

EngineBridge.preparedFdtReader 仓内零调用，但它是既有 JVM public static 方法。为保留既有描述符，不在本批删除，桥接拆分时保留兼容委托。M3-1 两处 Provider 已直接使用通用读取器。

M3-2 已独立验收，复核确认 29 项 XML、四执行闭包及非 internal class 一致。五个头部函数归入 KernelImageHeader.kt，PreparedKernelImage 与 ScratchResourceFailed 保持原包名，直接表、ELF 和整镜像扫描共享 BtfEnvelope。M3-1 与本批 JAR 比较，internal 包之外所有 class 逐字节一致，Kotlin 模块元数据有变化。

外置证据 m3-2-20261229，candidate.jar SHA-256 7fa7bd86b74c28d786b257137959907531bd0789c7458ab125e82b2361542293。image.zip 12 通过，envelope.zip 17 通过，共 29 通过、0 失败、0 错误、0 跳过。覆盖压缩根混读一次发现和一次 scratch 创建、空发现复用禁止重读、未选根、BTF 单需求不触发 Symbol 发现、IOMEM、ELF 对齐和歧义、损坏恢复、读取失败、取消及清理。

classes.txt 和 closure.json 沿用 M3-0 口径。SymbolExtractionCoordinator 196 → 191，SymbolScanCoordinator 186 → 178，均不再到达 ArtifactResolver、ElfBtfLocator，也不到达 BtfEnvelope 或 BTF Provider。ExtractionCoordinator 179 → 181，BtfScanCoordinator 170 → 172，均不到达 input.symbol 或 provider.symbol。默认组装仍连接两侧，留给 M3-3。双向物理去除、隐式类加载和完整发现计数矩阵仍待 M3-4。

### M3-1 解除通用代码回指

沿 M3-0 编译边核对。复用已用于 prepared 设备树与物理布局的入口加载器传参，合并时仅缺 producer 才查身份。保留无参数内部调用、原 try/catch 和 producer 校验。基础树和覆盖项直接沿已有 SourceReader.fromPrepared 借用，复用当前无状态 OperationCheckpoint，不增借用、关闭点或读取。原公开签名不变。按依赖拆开验证，最后用同口径 jdeps 和方法描述符检查。

M3-1 已独立验收，复核确认 17 条 XML、闭包及身份与借还。外置证据 m3-1-20261229，JAR 3a67c29d…，identity.zip 11 通过、fdt.zip 6 通过，合计 17 通过、0 失败、0 错误、0 跳过。KernelAnalyzer 三个投影点传原 class loader。验证了空投影指定及缺失身份、已有 producer 零读取、外部不匹配与关闭优先级、树与覆盖项绑定、缺子项零读、拒绝和读失败状态、调用后 owner 仍归调用者。调用两处复用 SourceReader.fromPrepared，原 EngineBridge.preparedFdtReader 保留 JVM 签名但不再由 Provider 调用。

与 M3-0 同口径，FactDependencyGraph 到 KernelAnalyzer 的静态路径已消失，闭包 299 → 125；PreparedDeviceTreeProvider 到 EngineBridge 的静态路径已消失，闭包 299 → 151。两处都不再到达 BTF 或 Symbol 实现。原方法描述符全部保留，internal.session.FactDependencyGraph 因跨包调用新增两个 Java public 的 ClassLoader 重载，公开门面无变化。KernelAnalyzer、KernelExtractors 闭包仍各 299，后续双向独立编译和类加载验证未运行。

### M3-0 实际依赖基线与分批（独立复核通过）

M2c 独立验收后，按既有 R-PROVIDER 设计核对静态依赖。M3-0 已独立验收。证据在外置 m3-0-20261229，输入为 C 的 a3e05a64… JAR。Java 17 jdeps -verbose:class -filter:none 对 1131 个库 class 去掉内部类后缀，得 490 个类名，其中 485 个参与跨类引用，共 3639 条去重库内有向边。closure.json 按类名追踪传递依赖。仅计本库，未解析外部依赖和反射，不能据此断言运行时零加载。

- internal.provider.btf 含 47 个 class（归并为 9），symbol 含 30 个（归并为 5）。KernelAnalyzer、KernelExtractors、EngineBridge、PreparedSelection、FactDependencyGraph、PreparedDeviceTreeProvider 各自静态可达 299 个归并类名（含自身），均覆盖两侧。BtfScanCoordinator、BtfEvidenceProvider 对 Symbol 实现零引用，SymbolExtractionCoordinator、SymbolScanCoordinator 对 BTF 实现零引用，但两条 Symbol 路径仍经 ArtifactResolver 可达 ElfBtfLocator。不能只按 provider 包过滤就宣布隔离。
- BTF 包外直连来自 KernelScan、RecordProtocolSink、EngineBridge、ExtractionCoordinator。Symbol 包外直连来自 EngineBridge。KernelScan.scan 还按 KernelExtractors.btf() 对象身份分派，legacyBtf() 回调默认组装。共享验证器持有 LayoutTokenStore.Faults 和 Problem，不能把验证器和生产侧布局检查一起排除。其余反向依赖见下文内部调用合同。

|顺序|最小改动与验收门|
|---|---|
|M3-1 解除通用代码回指|先处理 FactDependencyGraph.project 的加载器来源及 PreparedDeviceTreeProvider 两处借用适配。分开核验空输入、无 producer 身份与兼容拒绝，以及 FDT 绑定、借还、关闭与失败。检查两处直接反向引用消失，不声称整个依赖圈已解除。|
|M3-2 隔离准备和定位|沿现有 PreparedSelection、EngineBridge、ArtifactResolver 把共享 Boot/Image 准备和领域定位分开。保留 SymbolTextRecordSyntax 格式判定，切断纯 Symbol 到 BTF 定位实现的必经编译引用。以 ELF、IOMEM、压缩根及两类单需求核实来源顺序、故障、取消、未选零发现。|
|M3-3 分离组装和执行|沿原声明、借用和批量调用位置分离 KernelAnalyzer、KernelExtractors、EngineBridge、KernelScan 的默认绑定。把两侧共用的布局验证存储归入中性验证范围，保留生产与验证两份独立状态。检查原默认入口、流式失败、sink 停止及完整输出。相同 ProviderKind 的替换只改实现、绑定及测试，核对替换实现实际命中、默认实现零命中、Core 路由不变。|
|M3-4 双向移除与复用|两套内部源码集分别排除对侧实现、专用定位器和默认组装，独立编译；禁止完整 JAR 回流。核对 class 清单、静态边、服务和反射引用，独立 JVM 类加载日志及发现计数。各自从 Boot 跑报告和完整流，对照完整版本，另一侧 class 缺席、零加载、零发现。对同调用同根同范围、目标及策略兼容的命中和确定缺失分别查一次，失败或取消不得变成缺失。多表独立游标、不同范围及策略、不同根和跨调用不误用。复用 M2b 已有结果，新增计数只针对证据缺口。|

沿用既有静态组装和参考对照，不新增公开 SPI、生产额度或共享遍历。四批顺序已独立复核。M3-1 已验收，M3-2 已批准，后续两批未运行。

### M2c 单方法普通弃用（L，独立验收通过）

沿用 R-PREPARE-DEPRECATE 和 mod_critic、mod_caller 的无阻断审查。用户已批准 M2c-0 通过后依次实施。已固定 A（Central 1.0.0）、B（M2b 验收的 1.1.0）及旧调用字节码。现有 consumer-repository 与 B 不同，保留原样，Gradle 本地 Consumer 任务仅在本轮隔离到根 build/m2c-B、build/m2c-C。对 A 的稳定调用和 B 的完整调用分别验证，不掩盖原输入 API 的历史差异。

M2c-0 通过后，仅标注 KernelResources.prepare(KernelSource)，保留完整枚举、失败、取消与关闭。同步 9 对双语文档及两个共用样例的调用说明。规则、选项、流式扫描和显式视图选择不变。未远端发布，未全局禁用警告。

M2c-0 已通过。外置证据 m2c-20261229 的 A 使用与原发布摘要相同的 Central JAR/AAR（da430a0e…、683a32e1…），B 隔离发布 JAR 与验收文件逐字节一致（fe071db8…），AAR 为 1cbf9ed6…，两侧主文件与元数据核对通过。冻结 A 的 OldCaller 及 B 的完整 Java、Android 调用字节码。B 上真实枚举两类样本、关闭后拒读、缺失文件具名失败、Java smoke 与四个 Android 宿主合同通过。单独探查去掉 child 到 blob 绑定的直接查询，节点及区域均为 analysis.no_input，保留显式路径。旧 consumer-repository 摘要未变化。

M2c-1 至 M2c-3 证据位于同一外置目录。C 为候选 1.1.0（a3e05a64…）。B/C JAR 的 1219 个条目仅 KernelResources.class 字节变化，javap -p -s -c 一致，-v 差异为弃用元数据及源码行号。Javadoc 链接解析通过。两侧 AAR 相同，Java 和 Android 独立消费均核对解析文件与对应目录的字节。原 staging 60 个文件摘要未变。

- A 编译的稳定调用和 B 的冻结消费者在 C 上运行，枚举、关闭、失败及样例输出一致。Java 17 新编译两个直接调用产生两条目标警告，开启 -Werror 只因这两条警告预期失败。高层调用在严格模式无警告，返回 0x1020。First Symbol 全样例 25 行相同。C/tests.zip 和 passed.json 记录仅受影响的 Engine 10、Java consumer 1、Android release 宿主 10，共 21 通过、0 失败、0 错误、0 跳过。
- API 31 只读模拟器。独立消费者 release APK 经 R8 构建，First Symbol debug APK 冷启动显示 0x1020。冻结的 A 调用和 B Android 消费者与 C 组合，在模拟器上经 app_process 分别执行 D8 和 R8 探针，均验证 System.map、boot、关闭与缺失文件，四项 Android 合同通过。探针与实际 APK 检查分列，不声称执行了整套 instrumentation。
- 诊断保留。初次 JVM 驱动在 API 31 调用 Path.of 失败，改用 Paths.get，未重新编译 A 调用和 B 消费者。app_process 默认 /tmp 不存在，指定模拟器中本轮可写临时目录。D8 裸 dex 缺构建身份导致扫描失败，补入同一 C 产物的身份资源、再补齐与 debug APK 相符的六个资源分别通过，原三份 dex 的 SHA-256 均为 8d17b57e…（api31/resources.json）。release APK 五项资源与 C 一致，服务描述符未单列，R8 mapping 保留工厂。工具报告 Kotlin 2.5.0 元数据超过解析器 2.4.0 上限，未压制警告或更改工具链。独立评审已核对 21 条 XML、包差异、旧调用、警告、API 31 的相同 dex 对照、R8 和样例，M2c 验收通过。

### M2b 开工核对与最小分批

#### M2b-1 改动前的入口和失败顺序

|入口|现状|兼容要求|
|---|---|---|
|Java 阻塞与异步|KernelExtractors.java:348–397 快照参数、查询去重及预中断检查；ExtractionExecution.java:38–58 按 KernelSource 身份保留首次序号。两者进入 extractOwned:412–469，按底层输入身份分组 map，全根 prepare，join 后按槽接管所有 Ready，空资源尝试另传。此时才进入 analyzer|保留同步参数错误与预中断，异步启动后失败经任务终态。准备失败为 PREPARATION，清理优先并保留 suppressed；规划失败不能漏到 extractOwned 外层变成 analysis.unexpected_failure|
|综合及显式 prepared|KernelAnalyzer.java:481–534 先快照资源、offset、树绑定和外部调用，再在保护区构图、登记空尝试、校验必要绑定、执行外部调用并 recordExternal，随后构造内置步骤和借用|保留 request.invalid、缺 view、外部报告拒绝顺序与拒绝前无内置读取。保持中断、分配失败、协调失败的类型与阶段。显式 prepared 仍由 caller 持有，公开 prepare 继续完整枚举|
|CLI|Main.java:120–145 校验请求、全量绑定键和输出存在性。RequestDocument.java:36 已有占位模板。CliExecution.java:46–92 先全量 capture，再 bind，按声明序全量 prepare，绑定 offset 和所有 view 后进入同一 analyzer。RequestCodec.java:83–140 已复用规则和非 view 查询，view 捕获实际来源身份|当前未用路径缺失也可能先报 io/cli.io。声明、路径和输出错误保留退出 2，实际 I/O、准备和分析失败保留 phase 与退出 3，取消 130，清理失败优先。正常报告退出 0/1、请求顺序及来源引用保留|

AnalysisScope.kt 的“打开前”注释目前只描述目标。生产构图点在 KernelAnalyzer.java:517。EngineBridge.kt:974 → QueryPlanner.plan 构造图，CodeRuleCoordinator.java:50–68 在规则集合非空时复制 planned、hidden 再建一张图，即使规则没命中。FactDependencyGraph.java:62 的 preparationProvider 只管空准备投影，不足以判断输入可达性。允许某个 Provider 也不等于它有适用操作。

#### M2b-1 交付 · 同一次分析只构造一张事实图

首批生产文件限 AnalysisScope.kt、CodeRuleCoordinator.java、EngineBridge.kt、KernelAnalyzer.java，复用 FactDependencyGraph 既有构造与校验。沿下文声明先行、静态组装的参考边界，规则模块保留 applies、required、全局地址及 _text 的判据，仅贡献有序依赖，由静态组装点传给 QueryPlanner；会话层不反向引用规则实现。保留原 planPreparedAnalysis(request) 桥，旧内部 plan(graph,rules) 的兼容性先核对，不保留两套生产展开逻辑。

1. 先按原序登记 caller，展开 InitializedObject 的布局与 TEXT_RELATIVE 符号、Physical 的同 view 属性，最后按 caller、规则、required 原序补缺失查询。保留首个相等对象的身份、验证策略、地址空间、ProviderSelection、各类隐藏查询的重合处理及消费边。只在最后创建一次图。
2. 图的观测账本可变，仅由本次分析持有，不缓存到模板、来源或全局。本批仍在原分析位置规划，Java 同步、异步和 CLI 共用同一入口。不提前 I/O、不裁根、不改进度或失败时点，不动 CLI 源码。规则执行所需证据检查照常保留。
3. 门：用 AnalysisScopeTest、KernelAnalyzerTest 和受影响 Code、CLI 用例核对无规则、非空无命中、重复命中、显式同名依赖、全局地址、不同验证策略、多 view、InitializedObject 共享、缺绑定与外部拒绝。断言 planned/hidden 顺序、对象身份、消费边、单次构图及未新增 I/O。次数用测试或外部探针观察，不加生产计数器。核对公共可见面、完整输出与原终态。此批不宣称端到端收益。

实现前复核：仓内 CodeRuleCoordinator.plan(graph,rules) 唯一调用为 KernelAnalyzer:517，属于内部实现。保留 EngineBridge 原单参方法。沿用 M1 外部 JDI 统计 FactDependencyGraph 构造次数，实际完整 CLI 前后同请求比较，暂停数据不计时。证据 `~/.codex/builds/KernelSymbolExtractor/evidence/m2b1-plan-20261229`。

#### M2b-1 验证结果

四个计划内生产文件及 AnalysisScopeTest.kt。KernelAnalyzer 在原位置调用 EngineBridge.planPreparedAnalysis(request, rules)。无规则走原单参桥，有规则由 CodeRuleCoordinator.forEachDependency 按原顺序贡献，QueryPlanner 复用已有 LinkedHashMap 与首个绑定，最后一次建图。未改 FactDependencyGraph、输入、CLI、算法和执行时点。JAR 与 M2 按类比对，8 个 class 字节有变化（含嵌套类），javap -public -s 差异仅 internal 包：新增上述双参桥及 QueryPlanner.plan 的贡献参数重载，旧 CodeRuleCoordinator.plan(graph,rules) 替换为 forEachDependency。外部若自行链接该非合同内部方法将不再兼容。公共 KernelAnalyzer 描述符不变。见 surface.log。

引擎 30 项、CLI 3 项均通过，0 失败、错误或跳过。tests.zip、tests.json 与 test.log 可查。count.py 用同 JDK、依赖、输入及逐组固定请求，在新 JVM 只跟踪图构造器入口。改前 M2 6525e665…，改后 504c04a05c8e7497ae645bc6082d31ffaa4e69f6cdc44e89ebd1c67e34affa1a。5.10/5.15 混合均 2→1 次，退出 1/0，报告 98,466/242,588 B。5.15 去掉规则 1→1（216,309 B），只请求一个布局但携带三个成员规则 2→1（14,878 B），均退出 0。四组前后完整报告逐字节相同、临时目录空。暂停式追踪不能证明耗时或 RSS 收益。该批未重复全模块回归。

#### M2b-2 静态选择细化

评审纠正：撤回把事实矩阵放在 session 的草稿。默认操作在组装侧声明可接受资源、事实和空准备归属，既有 prepared 谓词复用它。通用选择仅按声明求交，替身分别更换输入、操作接受资源验证。未提前拆分发行物。评审再纠正：账本不反引组装，原空准备归属在准备尝试登记时传入。自检发现 FactDependencyGraph.mergeNode 独立消费布局和符号以生成 supportingFacts 并传播失败、无效与冲突。按兼容白名单保留这些消费边，映射条件只约束对象字节操作。

沿用下文 CLE 的容器与资源分离、LLVM 的作用域复用。这里只用声明，不能探测字节或跨声明缓存。Input 按 SourceKind 枚举可达资源。空准备仍投影到旧 provider（ELF 数据仍归 Static，IOMEM 仍归 Physical），不据此推断现有执行器能消费 ELF 数据或 IOMEM。Image 可供 Code，空准备不新增 Code 尝试。

在独立内部入口按声明对象首次序号保留每根需求。复用 prepared 事实与地址谓词，BTF 允许调用者声明模块，prepared Symbol、Code、映射对象限内核。树沿原 view 的子项身份选择，物理查询仅带入同 view 属性。规划器在规范去重处保留消费边。映射对象须有已声明偏移的 Image，Code 须有 Image 与适用规则。有效规则集为空即未启用。两者所需事实跨全部可行根独立选择，条件只标记下游操作，不吞掉同根确定需求。未知内容保留可能性，未选、空结果和读取失败不互相推断。沿用单图，旧调用不启用过滤。

#### M2b-2 验证与边界

SourceSelection 只做按声明身份、资源交集和绑定条件的选择。PreparedSelection 用默认声明和 QueryPlanner 的规范节点回调组装需求。CodeRuleCoordinator 按原匹配和 required 给出消费者及依赖，缺 Image 时不加入符号。已有显式准备仍走原计划。空准备由 PreparedOperation.emptyProviders 在 KernelAnalyzer 登记时按原查询顺序归属，FactDependencyGraph 不回引组装。该旧投影仅作兼容，后续实际筛选须按选中根的需求限定，不能把它当成执行许可。

外部证据目录 m2b2-selection-20261229（与 M2b-1 同父目录）。affected.zip 中除 SourceSelectionTest 外 65 项通过。选择测试以修正后的 selection.zip 9 项和 edges.zip 3 项为准，早期 8 项被覆盖不累加。按最终用例去重共 77 项通过、失败 0、错误 0、跳过 0。包含替换两端资源、原声明序号、作用域、条件和共享符号、禁用与未匹配规则、树绑定及缺少指定身份、全 13×6 空准备归属与子集次序。无映射对象同原计划对照空观测和注入 FAILED 的布局，均保留两项支持事实和相同对象结果。未以该测试声称已完成真实输入裁剪。

checks.log 记录 engine JAR 7aa11b6bcc65ff403170da85a263a1d7a8a55a235e9e986ce0e0cf978c4555e5。读即失败的替身未打开。类文件检查未见选择入口直接调用快照、借用、打开或 Image 符号发现，账本无 bridge 引用，通用选择无 Provider 实现引用，engine 其他类无 PreparedSelection 引用。这是静态检查，不替代后续实际打开计数。未重跑 CLI、Sony 或全套测试。git diff --check 通过。

#### M2b-3 Java 高层接入细化

复用已审查的声明选择及下文 CLE 的按需打开、JUnit 的选择与执行分离。来源失败和清理仍遵守原库合同，不引入外部调度器。核对 1.1.0 说明与调用者后，同步中英文输入、异步说明及入口注释。高层不再兼作无关文件可读性验证。显式 prepare 仍完整枚举，M2b-3 当时 CLI 仍全量快照。无版本或发布动作。

1. 保留 invocation 同步参数快照、去重、预中断及启动失败顺序。在 extractOwned 的任务体内检查取消，以 execution.roots 的紧凑下标规划一次，进度沿用首次原下标。声明规划不访问内容，不移动实际 view 绑定检查或外部调用。规划若未能产生可执行计划，不能靠全开未知根来探测竞争错误。保留分析阶段 COORDINATION/analysis.failed、RESOURCE/resource.allocation_failed 与取消映射。合法计划内先处理准备失败再分析，已选准备失败、晚到 Ready、清理失败优先与 suppressed 路径不变。
2. 未选根不入 map，直接 FINISHED 并结算一次准备单位；空选集仍走原分析、合并和清理。选中根按原底层身份串行、原槽位保留，join 后遍历所有槽位接管，成功仅按选中序号消费。Image 复用 M2 可选发现，普通 Java 无映射，保留报告依赖；Code 仅在规则适用下展开隐含符号。不声称已实现通用延迟取得、ELF 节或容器子视图裁剪。
3. 高层传入同一图，空准备按该根的查询与操作归属，不能广播到未使用的查询。显式入口继续原单次规划与原空准备投影。以负向 open、进度、共享身份、失败与生命周期测试和高层 Sony 5.10/5.15 的 17 类型、8 符号、25 混合完整输出、图与发现计数验证。JDI 暂停计数不作性能结论。

#### M2b-3 验收

外部证据 m2b3-java-20261229。high.zip 31 通过，related.zip 49 项中 48 通过，1 条件跳过（conflictingRealLayoutsKeepCandidatesAndClosePreparedOwners 缺带对应 .BTF 节的 ELF，检查了两个不适用的本地文件）。失败、错误 0。公开类 javap -public -s 相同。engine 7aa11b6b… → b59cc392815cbe8ca5e2c583918b26f443018fd83b37dfb000ab698516d44452。High.java 只借用既有请求解码与输出序列化，实际调用 Java 高层；before/after 内每组 identity.json 绑定输入、请求、版本、输出和计数。

Sony 5.10/5.15 的 17 类型、8 符号、25 混合六组各构图和打开一次，纯类型符号发现 1→0，另外四组 1→1。六组诊断与另四对 AB/BA 共 48 次无追踪进程的各组输出逐字节一致，scratch 均空。paired.json 中位数（提取 ms，进程峰值 RSS MiB）：5.10 类型 735.82→143.80，164.37→86.79；符号 749.86→750.85，196.37→193.89；混合 964.09→971.61，211.87→205.88。5.15 类型 1094.31→228.06，180.70→131.62；符号 1096.67→1076.34，186.07→187.25；混合 1358.92→1374.51，274.91→270.05。仅类型四对均加快，其余各组配对差有正有负。5 ms 采样临时文件峰值均 0，不证明无短时文件。

#### M2b-4 CLI 细化

评审纠正：首版仅重绑账本，根需求仍保留模板 view。绑定时使用同一份对象身份映射同时替换查询和消费者；Java 无重绑时不复制根需求。

细化核查：JDI 在旧两台 Sony 混合请求各观测到 required 6 次（3 次计划、3 次执行）。同一次选择按规则身份保存只读依赖，交给执行端按 Image 独立查证，不重复解释依赖结构。仅保留报告原有的每次观测独立查询身份，避免改变序列化引用。显式无选择入口仍走原路径。

复用上述按需选择与声明/执行分离原则。保留 Main 的声明语法、全绑定键和输出安全验证。RequestDocument.validate 的模板在快照前交给同构建内部桥，沿用 PreparedSelection 的同一规范展开。规划器暂存有序查询、隐藏依赖及边描述，绑定后才生成本次唯一可写账本。实际绑定保留非 view 查询和规则对象，按原查询序号、来源 ID 和 view 身份核对并替换树查询及隐藏物理属性。任一映射不符即拒绝，禁止回退全开、再次匹配展开或将占位根写进报告。不新增支持的公共调用或运行期注册。

按绑定迭代顺序仅捕获选中 ID，空集不创建目录；仅替换原映射中选中路径。按声明顺序准备选中根，使用原 offset、请求树及完整叠加链。保留实际 preparation 顺序和完整规范请求，不向原 CLI 账本新增高层专用空尝试。原 owner 终结、取消、输出与失败优先级不变。验证同路径不同 ID、无关坏路径、缺必要输入、零选、绑定拒绝、依赖和报告引用、发行物、API 及 Sony 完整结果与准备尝试。

```mermaid
flowchart TD
 A[Java 任务快照和预中断] --> B[单次声明选择与依赖展开]
 C[CLI 全量键与输出检查] --> B
 B -->|Java| D[原序槽位与未选完成]
 B -->|CLI| E[仅选中 ID 快照或零目录]
 E --> F[全量绑定核对并替换 view 身份]
 F --> G[按声明顺序准备]
 D --> H[按根需求准备与符号发现]
 G --> H
 H --> I[分析消费唯一事实图]
 I --> J[合并和原有清理]
```

#### M2b-4 自检与验收证据

外部证据目录 m2b4-cli-20261229。只比较 before 与 final，after 是绑定复核前的中间记录。engine b59cc392… → 366fad10e3ba425a02cc02e033c5ee8a9a5ffe66cb85be590cf713bd326d58f6，CLI cc0d5be9… → 756d5e117bbbccda4bb2b95a4ce04295d71935cb1e41d243ba478f2a76fe6374。surface.log、access.javap 记录比对。491 个原非 internal 类条目保留，变动类的 javap -public -s 一致。新增同版本 PreparedAnalysisAccess 为 Kotlin internal，JVM public，含 INSTANCE 与静态 analyze，标记 @InternalEngineApi。不是第三方 API，Java 字节码可见。两个 schema 逐字节一致。

engine.zip 71 通过，cli.zip 与 cli-final.zip 按最终方法替换为 17 通过，dist.zip 1 通过，共 89 通过、0 失败、错误或跳过。Gradle 首次未检测到 Java 17，显式指定已有 JDK 工具链后，Java 17 在仓外运行复制发行物成功。包含模板与实际树身份错位拒绝、隐含物理属性和 overlay 两个子根与账本同一对象、Java 无重绑复用原根、同路径双 ID 和原序、输出保护及取消测试。negative/ 记录独立发行物探针：空选集在临时目录不存在时仍返回 1，capture/copy/open 均 0；未用坏路径和未用同路径 ID 各只复制并打开所需根一次，剔除额外声明后完整 JSON 与单根一致；所需坏路径退出 3，已有输出退出 2 且未覆盖、无快照。

各组 identity.json 记录请求、输入、JAR、完整报告、退出码和计数。每组仅一根，JDI 各见一次复制、一次打开、一次构图。混合 required 6→3，执行阶段不重复展开。类型 Image 符号发现 1→0，其余各 1→1。配对不带追踪，独立进程、交替次序，时间含 CLI 启动与输出，RSS 为进程峰值，临时文件大小每 5 ms 采样。paired.json 48 次加 repeat.json 16 次，逐份与旧报告逐字节等价，包含 preparation 和原始序号，scratch 均清空。另 8 次 GC 日志不混入正式计时。

|Sony CLI|对数|可用 / 输出|退出|完整字节|耗时中位 ms|峰值 RSS 中位 MiB|临时峰值中位 MiB|
|---|---:|---:|---:|---:|---:|---:|---:|
|5.10 类型|4|0/17|1|24959|845→260|165.27→84.20|46.01→46.01|
|5.10 符号|4|8/8|0|47619|875→865|199.84→200.47|46.01→46.01|
|5.10 混合|4|11/25|1|98466|1115→1120|242.77→243.11|46.01→46.01|
|5.15 类型|4|17/17|0|168751|1220→355|181.87→132.04|45.32→45.32|
|5.15 符号|4|8/8|0|47619|1170→1150|196.49→197.15|45.32→45.32|
|5.15 混合|12|25/25|0|242588|1515→1525|293.07→298.59|45.32→45.32|

5.15 混合 RSS 首 4 对 274.11→305.05，补 8 对 294.74→292.56。合并后中位数差 +5.52，逐对差中位 +6.30，8 升 4 降。单独开启日志前后每次两次 Young GC，均降至约 18 MiB。尚不能归因或声称无回退。未强制 GC、调整堆或加生产额度。仅类型组有明确收益，未将结果外推到其他路径。

#### M2b ELF 按需节细化

- 沿用 CLE 的容器和子资源分工、LLVM 的单次请求复用。PreparedSelection 从同一根的直接及隐含需求确定表种类。Java 和 CLI 共用，显式 prepare 仍枚举全部，ELF 数据区没有高层执行绑定。不引入第二套目录、缓存或预探测。
- ElfSectionDirectory 仍负责共享结构、范围、重叠和名称表边界。一次目录遍历区分所有同名 .BTF 和非 .BTF 的 SHT_SYMTAB，纯符号也排除同名节。仅选中职责检查内容及其伴随表。保留原有字节序、损坏、歧义和读取失败判据。
- 评审纠正了只判断空 owner 的遗漏。实际选中但未产出表的职责单独归因，目录失败覆盖该根全部已选职责。成功根摘要不作为缺表，多节歧义保留每节准备明细，同根同职责只投影一次。工作线程不写账本，按原声明序汇入，显式调用仍使用现有报告。
- 评审阻断修正。公开入口和 CLI 只向 selection 交付序号与 owner。按根登记与容器细节在内部收束，CLI 仍单列普通空根明细，Java 保持原空根投影。
- 定向验证读取范围与次数、单侧缺失、损坏及多节、同名符号排除、混合恢复、显式枚举、资源关闭及 CLI 输出。Sony Image 不走 ELF 分支，不重复跑未受影响的性能组。

#### ELF 专项自检与证据

外部证据 m2b-elf-20261229。first-engine.zip 48、first-cli.zip 1。收回入口格式分支后重验受影响项及新增场景，engine.zip 16、cli.zip 4、recovery.zip 1。按类和方法去重共 60 项通过，失败、错误、跳过均为 0。首轮中未受入口修正影响的 25 项目录及 14 项选择测试沿用。七个节头逐个只读一次，未选表载荷不读，选中伴随读取故障仍终止并关闭。覆盖共享失败、双缺、部分缺失、同名碰撞、重复候选、独立有效符号与类型结果、显式全枚举、两种入口的普通空根差异。使用构造 ELF，未声称真实 GKI 或设备验证。共享探魔数和完整 ELF 头仍有前四字节重叠，保留原判错边界，不承诺跨阶段零重复字节。

安装目录与构建 jar 逐件 SHA-256 相同。engine fc0300d87c0b3e3c534032135e56292312485ebafeeb6d1349d0646296665455，CLI 2d1d9ed15392c7a4bcf82e605d5cf35a0784aebc5dfc9f7bab5d72fc74ec8f51。复用 M2b-4 前的 surface 基准，491 个原非 internal 类中变化项 javap -public -s 一致，仍仅新增已标内部的 PreparedAnalysisAccess。schema 字节检查未通过。schema.log 逐路径核对 request 相同，report 仅 value.address_value 和 fact_report 两个 required 数组顺序不同，成员与其余 JSON 完全一致。Schemas.class 与基准一致，Schemas.java 使用 Map.of 迭代顺序生成这两处列表。未更改生成器，保留可重复构建差异供评审。

#### M2b 设备树子视图细化

- 沿用 CLE 的容器边界与 LLVM 请求内复用。直接从已绑定的根需求和既有 selectedChildren 取 base、叠加链及物理隐含属性。以实际 source 对象身份限定根，根内按原 ordinal 或 ELF 文件偏移与总长度的精确二元组取并集。只去重取得，不改变原 view 对象、消费顺序或叠加顺序。不在 CLI 复制模板逻辑。
- 仍按原顺序先做共享检查。RAW_FDT 保留唯一根包络。VendorBootParser 逐项读串联 magic 和长度，保留 v4 尾及全区间校验。DtboTableParser 保留全部条目范围、原序、元数据和重叠检测。两者仅对选中子项读完整包络。ElfFdtLocator 保留 PT_LOAD 扫描、结构验证与候选重叠判定，之后才筛视图，不声称减少 ELF 扫描字节。显式 prepare 仍全枚举，旧直接路径不动。
- CLI 仍按原 view 绑定且缺项不补配。普通 Java 高层原先传空绑定，不在本专项引入自动绑定。避免裁剪使空 owner 把 READY 根摘要误当失败或把某个子项诊断广播给别的查询。保留共享失败、选中 I/O 失败及资源终结。仅验证受影响的容器、入口、绑定与输出。

- 边界评审反例确认。RAW_FDT 非零序号在 Java 和 CLI 均合法且为 analysis.no_input，不触发选择器不匹配拒绝。声明阶段排除不可能的原始序号，仍校验所有路径键。混合有效与损坏时 Java 旧空 owner 判断实测丢失 fdt.header，按子项先行登记。CLI 原有独立准备清单保持，缺绑定不强制生成额外 Provider 尝试。

#### 设备树子视图自检与证据

外部证据 m2b-tree-20261229。initial-engine/cli 34+3 通过，more-engine/cli 2+1 通过。评审反例 negative-engine/cli 2 通过、1 失败，修正后 engine/cli 9+5 通过。最终按类和方法去重 46 通过，失败、错误、跳过均为 0。保留修正前反例 XML。未重复运行无关 Sony Image 性能测试，未声称真实设备结果。

- 两子项样本只选第二项，未选 Vendor Boot 子项仅保留两次 4 B 定位，未选 DTBO 载荷零读，选中包络读 40 B，选中 I/O 故障 resource.read_failed 并关闭一次。ELF 精确二元组、嵌套冲突、显式枚举、跨根身份及顺序反转均有测试。CLI 准备序 0、2，应用序 2、0，最终属性来自 0。
- validatePreparedBindings 只拒绝已绑定但不匹配的选择器。completePreparedFdtBlobs 与 PreparedDeviceTreeProvider 均跳过不完整绑定。普通 Java 无自动绑定，混合反例中坏项 fdt.header、好项 analysis.no_input。CLI 有效项可用、坏项保留准备失败，未增补虚构绑定。
- 对 ELF 验收产物逐项比对 492 个非 internal 类字节相同。engine c2fd022f46b2c183195d710600675ce1ad55752e5a239754a7d1cee8fced998a，CLI 247d56d093b2e3ba8ee7edc3846baf7192214faee5deda4dcf0949a5fa5e91a6，安装目录逐件 cmp 一致。CLI 生成器未动，与前述 M2b-4 前基准相比 request schema 字节相同，report 仍有 required 顺序差异，排序后结构一致。

#### M2b 条件取得和压缩复用

- 按现有绑定逐一核对生产可达性。CodeRuleCoordinator.required 遍历作用域，DifferentOffsets 仅过滤且 RulePattern.validate 要求绑定，不能独立成规则。每个适用 Code 消费者均向有 Image 能力的同根请求符号。映射 InitializedObject 的直接依赖为同 scope 布局与 TEXT_RELATIVE 符号，两者均能从同根取得。SourceCapabilities 的两个 Image 来源都提供这两类能力。不能用合成 Need 证明有生产条件独占根。
- 沿用下文作用域所有权和资源复用原则。先验证条件不满足时的实际下游动作，不能因一个作用域缺符号跳过其他分支。SemanticPatternRuntime 按 scope 进入，StaticDataExtractionCoordinator 仅在 ready 非空时读取。复核 EngineBridge 单 owner 中的 decodeTo、scratch、发现、借用和清理。只为实际缺口改生产代码，不加通用延迟框架或新预算。
- 验证纯条件消费者、混合与空、合成压缩和真实可得样本、故障与关闭次序。按评审要求收口完整 Engine 与 CLI 回归，保留 schema 生成顺序已知问题，不弃用、不变发布面、不发布。

- 收口时启用 SHA-256 为 5f250c28… 的 A301SO，KernelResourcesContractTest 和 BtfScanTest 仍要求显式 owner 仅一项。前置 JAR 7aa11b6b… 与当前 c2fd022f… 实测相同的 Image 字节及附属表（159332 项）。按显式全枚举合同修正陈旧测试，保留原有坐标、提取和扫描判据，禁止移除表或放宽断言。

#### 条件与复用实测

证据 m2b-close-20261229。定向 7 项全通过，含真实生产选择组合、合成 GZIP 同时查询 BTF 和 Symbol、未选择零打开、一次显式准备两次借用、取消和 scratch 创建写读删除故障。未发现需要改生产实现的缺口。仅模拟 Need 的测试不作为生产可达性证据。

- LZ4 Legacy 真机来源 boot 样本 e8b909be5eefa33366d88e5fedce941998cc2142f6ed300b5dce00d96a73421c。JDI 实测同一次混合请求一次快照、一次打开、一次 scratch 创建、一次 decodeTo、六次 append 合计 47507968 B、一次 finish 和一次符号发现。owner、scratch、lease、快照按此序各关一次。独立 lz4 -dc 与显式 prepared 全镜像 SHA-256 均为 d47d9d63d6574e30a9d09c4bef858ff043b7cf388ae76203a4668580c8551c8b。25/25 可用，完整输出 255092 B 与 M2b-4 前 JAR 逐字节相同。不据此宣称设备验证。
- Sony 5.15 同一原始 Boot 的两组对照各一次打开和符号发现，scratch 为零。缺作用域、对象及布局时仍记录前置尝试，但没有进入 SemanticCodeSession.site 或 decodeStruct。独立 BTF 可用，对象未满足，退出 1。有效组进入两者，2/2 可用，退出 0。site 只记录首次进入，未据此计指令总数。两组报告和身份见 missing、mapped。额外核对 Sony 5.10 与 5.15 各 17 项类型、8 项符号、25 项混合，六组原始报告、退出码与上批相同，5.10 类型及混合仍为退出 1。无耗时结论。
- 复用键与边界未变，合成 GZIP 与真实 LZ4 分开验证。不同根的同一路径不折叠，不使用全局缓存。此次不为不可达的条件独占根增设框架，将来若新增不依赖同根前置事实的操作，须按上文后取得、失败和进度合同重新审查。

#### M2b 收口与独立门阻断

证据同目录 m2b-close-20261229。P0 cd7ec0eb…、前置 7aa11b6b…、当前 c2fd022f… 三份 owner 探针确认 A301SO 均为 Image 加同父表，镜像 47512064 B、摘要 83a36d57…、表 159332 项。首次完整 Engine 975 项中 937 通过、2 失败、0 错误、36 跳过，原始 first-full.zip 保留。两条旧测试修正后单独 2/2 通过。重跑 final-full.zip 中 Engine 939 通过、36 跳过，packagedSleighTest 3、CLI 48、distributionTest 1 全通过。supplement.zip 对原跳过的 Sony 5.10 无 BTF 对象、A301SO XBL 设备树、issue 798 固定镜像 3/3 通过。四个已完成任务去重 1027 项中 994 通过、33 条件跳过，失败和错误为零。另一个 sleighTest 未通过，不能计入以上结果或宣布全门通过。

- SleighRulesIntegrationTest:4132 期望 3 次 lift 实际 2。P0、前置、当前、原 Gradle 类路径四组 *-service.log 均仅装载 FaultInjectingSleighFactory，原测试原故障不改，均开关各一次。p0-sleigh.log 初步试验未隔离生产 SPI，触发双服务拒绝，不作为对照。以 *-service.log 和 *-pc.log 为准。JDI 证明 P0 和当前均为 next 0 → lift 0x100 → next 1 → lift 0x200 → stopped 时 supportRevision 为 0。SemanticPatternRuntime:428 的 StreamingComposite 每轮一个子工作，Leaf 每步一个状态。SemanticCodeSession.site 读四词只翻译一个 PC。原 fixture 在减法产生见证前就已失败，结果虽 FAILED 且清空，但不能证明先前见证撤销。
- 故障夹具方案。保留原两指令、0x200 故障、0x300 后续分支、3 次 lift 和全部失败断言。拟在第二分支使用嵌套 Any，第一子项为无符号的无翻译分支让出一轮，之后才是失败和循环。用现有 PRIO_TWO_SITES 防止第一处支持即提前完成。测试工厂按实际 lift 记录 PC，分别核对正对照中的偏移见证及故障运行的 0x100、0x104、0x200 顺序，并在故障前直接核对见证已产生，不以窗口读数替代。若不能同时证成，不接受此夹具。独立评审已同意仅修测试夹具，原两次翻译即失败路径独立保留。不改生产调度、断言或额度。增长用例先用隔离 JVM 验证诊断与默认取消行为。
- 另有持续展开。附加 sleighTest worker 运行 316 秒仍在 Value.hashCode 递归，停止本次专用 worker，退出 143，final-full.log 与 stall.log 保留。单独探测 completeStateInvariantCoversEventsWithoutProvingLoopTermination，P0 与当前 6 秒采样均在第 2991 行增长指针分支未完成（*-growing.log），非完整终态，不据此认定全门唯一阻塞点。单独评审语义状态增长与终结，不在 M2b 修改，不开启生产额度，不弃用。

- 复核后仅批准同一测试类原增长与关联输入按既有回边中断先例分开验证。SemanticPatternRuntime.visitKeys 保留寄存器结构及含活原子的条件。前者每一轮 X1 依赖上轮载入地址，后者每轮新读与仍活的 X1 比较，历史条件在回边继续累积，读编号规范化不能消除结构增长。当前判重没有保证这两条路径自然结束的依据。保留两个可闭合场景，原不完整和无候选断言在单独诊断 JVM 实测，默认配置只验证取消、中断及释放。不得据取消推断自然终态。

- 故障夹具实测见 sle-1.zip，3/3 通过。fixture-pc.log 与 fixture2-pc.log 错把继承的 java.lang.Record 构造器也设为断点，探针异常，不作证据。限定声明类型的 fixture-final-pc.log 显示 0x100 → 0x104 → 1 个见证 → 0x200 → 0 个见证，未到 0x300，开关各一次，exit=0。单点正对照得到偏移 132，早失败仍只翻译 0x100、0x200。
- 默认配置 sle-2.zip 覆盖上述三项、完整状态不变量、覆盖循环、原生打开与翻译故障、取消与清理，7 通过、0 失败、0 错误、0 跳过。原输入分别在 0x104、0x108 注入中断，逐次核对取消异常、中断保留、无存活 owner 及开关相等。独立 JVM 用既有 kse.debug.semanticLimits=true，修改前 growth-debug.log 为原方法直接调用，修改后 growth-junit-debug.log 为 JUnit 单方法 1 通过、0 失败、0 中止、0 跳过。两种模式不累加，未更改默认门。单独关联输入默认观察 10 秒未返回，非不收敛证明。完整 sleighTest 未重新完成，保持未通过。

- 评审复核后默认 :engine:sleighTest 单次全量尝试未通过。sle-full-default.log、sle-full-default.zip、sle-full-partial.zip、sle-full-assertions.log 与 sle-full-sample*.log 保留。XML 已记录 89 项，78 通过、10 失败、0 错误、1 跳过。SleighRulesIntegrationTest 的 complete 断言 648、883、972、1532、1792、1832，usable/outputUsable 702、2899，见证非空 2149，coverage 数量 2494（预期 2 实际 0）。独立失败已出现后按约停止本次专用 worker，退出 143。停止时深递归采样未包含调用测试帧，XML 跳过 unknownEffectsTruncationAndGrowingLoopDoNotProveAbsence，不能据此断言该项自然终态或唯一阻塞点。未扩修，未重复其他门。

- 同门停批后只读归属对照（同目录 ten-service.jsh、ten-identity.json、ten-p0.log、ten-current.log、ten-comparison.json）。从已归档 XML 精确选取上述 10 个失败方法，在 Java 17.0.21.1+2、debug=false、同一测试字节码和唯一 FaultInjectingSleighFactory 下分别加载 P0 cd7ec0eb27… 与当前 c2fd022f46…。每侧 10 个均于原断言失败，10 次 owners 检查均通过。按方法、行号、去对象地址的完整断言消息三方比对，10/10 与原 XML 一致。当前 JAR 对照本次构建 Java 793、Kotlin 338 个主类均相同。两份 JAR 的 Code provider 各 45 个类，其中 CodeRuleCoordinator、Scheduled、Pending 三个类字节不同。结论限于这 10 个首个失败点在 P0 已可复现，不能据此认定测试过时、实现正确或其余路径无回退。未重跑全门，未触及跳过项，完整门仍未通过。

#### SLEIGH 历史失败分批修正（M）

以下各轮待审、停批和未跑均记录当时状态。后续复验与验收以本段末尾 m2b-close-20261229 的五门记录为准。

取代停批入口。用户要求只修集成树，Code 性能分支留待性能阶段。证据在外置 sle-pair-20261229-022608 的 history/comparison.json 与 paired.json。#10 的同名输出用例通过，另九项不存在；#9 十项均已失败，首个断言消息与当前相同。沿用本计划 PR #9 的 angr 状态分组和停止分类对照，检查局部支持、覆盖和硬失败的独立性；沿用公共 FactResult.usable、LocalCodeEvidence 与 OutputSelector，不引入外部运行时或新模型。分类按本轮修改前行号。

- 首批仅核实 SleighRulesIntegrationTest 的 2899、702。2899 把 Any 的缺失分支等同于未取得局部支持，须核对单独 Any 的见证与输出原因，保留无正证据和依赖冲突的拒绝场景。702 把加载指针可能为零和非零路径上的正见证混同，核对真实空值分支、陷阱、唯一偏移和更严格策略下支持不足。只有确证原断言与既有合同相悖才修测试，禁止改策略或放宽断言。若发现合同冲突先停止。验证仅限两项和直接正反对照，验证清理、冲突及不可升级。
- 首批现场（同目录 usable/inspect.log、ret.log、root.log）。三规则均 MATCH，Any 独立也在 0x180 命中，存在已闭合 LocalSupport，输出 ORIGINAL_USABLE，不能要求 selection.proof_not_closed 排除它。无正见证时没有候选可排除，必须是 UNKNOWN 和 BLOCKED；重复符号冲突须保留 dependency_conflict。守卫原场景只读至 0x10c，偏移 48 已局部成立，要求两处时相同输入仍保留 48 且不可用。为直接验证空分支，用单独的显式返回关系将载入结果送往 W0，对照 CBZ X8 与 CBZ X0，前者确认 trap，后者应闭合。返回要求只用于反例，普通值查询不增加路径。两条原失败均属旧测试错误地把覆盖当作局部支持前提，仅修改上述测试类。

- 首批定向复验 m2b-close-20261229/usable-first.zip，默认 Java 17 sleighTest 6 通过、0 失败、0 错误、0 跳过。原输出用例改名 outputSelectionAcceptsLocallySupportedAnyButBlocksDependencyConflict；保留原三规则及冲突输入，新增独立 Any 正反对照。原守卫用例保留原值查询，新增 nonzeroTaskGuardExcludesNullRootButNotNullLoadedPointerOnReturn。对照组含独立站点策略、已观测冲突、缺失与开放谓词。仅修测试及本计划，不代表全门通过。其余批次待审。

- 后续待分批审查。648 的未知前缀与分支、883 的环绕域、972 的选择守卫、1532 的周期域、1792 的掩码、1832 的零位片均先失败于 complete，需分别区分局部提前结束与丢失应闭合路径，不能从首个失败推定后续值正确。2494 未得到预期两个覆盖原因，核对实际访问路径。2149 存在见证，需核对 All 是完整元组还是部分连接。3050 是第三个增长输入，#10 同一原始输入因表达式深度退出，#9 起默认不保证有限时间返回；另一个关联输入 #10 因 unsupported 返回，#9 已进入条件分区搜索。不得把停止进程解释成调用者取消。后续批次未获实施放行。

- 第二批六项完整性已放行，保留其余批次暂停。原默认单点足够导致汇合前先停；用既有 PRIO_TWO_SITES 实测 48/64 两项与完整冲突。其余分支向量的 LOAD_RESULT 在 LocalTargetSearch 无后续目标时按既有合同返回 code.search_not_exhausted，不能从空候选推断已排除。测试保留每个原输入与精确真假计算，命中要求局部支持和唯一 48；非命中在原输入核对 UNKNOWN 及原因，再单独只将末尾目标载入替换成 SP_EL0 事件（原位置之后仅 RET），复用 predicate 的已闭合 REFUTED 判据独立验证不可达。沿用已登记状态分类参考，区分前沿停止与事件可达性，不增加生产取证。只改同一测试类，分组验证。
- 周期域第四向量另有真实阻断。外置 sle-pair-20261229-022608/coverage 的 cases.log、scaled.stack、scaled2.stack 与 diagnostic.log 显示 3x=5y、x 奇 y 偶在默认传播中交替提高下界，观察 20 秒后由外部停止。诊断模式才给出旧断言 code.condition_budget。保留原输入，先验其余组，不把未终结归为 UNKNOWN，处理方案待审。

- 第二批已过部分见 m2b-close-20261229/cov-five.zip。默认定向 5 通过、0 失败、0 错误、0 跳过。旋转 480、条件选择 600、掩码 80 个原向量全部执行，另含重叠零位片、未知前缀与 48/64 完整冲突。第六项尚未通过。
- 第六项独立小批已获审查放行。coverage/orders.log 在隔离诊断 JVM 观察到两个反向非严格零界 Order（3、5 及 5、3），两个独立读的最低一位允许区间分别为 [1,2)、[0,1)。只在 SemanticPatternRuntime.consistentOrders 现有反向配对中，对无符号、非严格、零界、反向系数完全相同且两系数为奇数的等式，使用现有 Domain 与 intersect 检查显式低一位域是否不相交，仅在矛盾时拒绝该分区；其余保持原求解，禁止合并读身份。coverage/parity-check.log 为拟议判据小域检验，非产品门。保留原四个输入，复用事件标记验证负例，补 2×5=5×2、奇数同余、严格不等式及缺低位约束反例。原预算断言仅在限额先触发时成立，精确排除后用闭合反例验证；诊断行为另核对。仅改上述反向配对及同组 SLEIGH 回归，不改生产额度。

- 第六项小批实施与复验。仅在 consistentOrders 的既有反向约束配对调用 scaledParityConflict，限定上述等式及显式最低位域，不改其他求解、读身份、取消或额度。原四输入全保留，补双偶、反向奇偶、偶因子、缺最低位、严格小于与不等。默认定向 m2b-close-20261229/cov-scaled.zip 三项通过、0 失败、0 错误、0 跳过（含同组 scaledUnsignedBranches 的 12 个向量）。原周期域方法含新增对照共 0.547 秒。coverage/post-false.log 和 post-true.log 复核原异奇偶输入均自然返回，局部无候选 UNKNOWN/code.search_not_exhausted，独立事件为完整 false/code.no_match，无须触发诊断限额。此前 20 秒为单个仓外探针未结束的采样点，不作配对加速比。第二批六项已分组通过，完整门未重跑；覆盖原因、复合见证与增长循环仍待审查放行。

- 第三批（M）已放行，仅修 SleighRulesIntegrationTest 的 coverageReasons 与 cartesianJoin。沿用上述状态分类与真实局部见证合同，按调用核对停止、访问、证据、清理，不改求解器或公共 API。外置 sle-pair-20261229-022608/third/{false,true}.log 显示原载入在 0x108 命中，未执行 trap/wait，不能伪报原因。保留两个原输入，另用多站点查询和减法事件让两条路径均受检查，核对实际 PC、去重及偏移。原 All 相同叶在两种模式均已完成局部连接，保留原 70 选项树与 700 词并发对照，以真实绑定站点验证。另用跨函数 All 对比不相容的两个已满足叶、默认完整连接、诊断中途停止，检查局部子项不能冒充完整元组。两种模式均定向复验。之后单独修 unknownEffects 中第三个增长输入，其他额度相关方法仅观察，不进全门。

- 第三批默认 third-local.zip 与独立诊断 third-diag.log，各 3 通过、0 失败、0 错误或中止、0 跳过。覆盖原输入实际只访问 0x100/104/108，另一个双站点策略用例实际访问 0x114/118，区分 trap 与 wait 并按原因去重。原 All 依据取证的绑定位置核对树中真实载入值，保留 PID=48；跨函数不相容时两叶各自成立而连接 REFUTED，长右叶在默认模式两处绑定 48，诊断中途停止时左叶已满足而整个连接 UNKNOWN、无见证。
- 后续单独处理 unknownEffectsTruncationAndGrowingLoopDoNotProveAbsence。按上次独立证据和既有 checkGrowingPredicate 先例，仅第三个增长输入复用回边取消与隔离诊断双模式，其他有限输入原判据逐个保留。单独运行该方法，两种模式分别留证。

- 第三批已通过独立复核。unknownEffects 单独复验 unknown-local.zip 与 unknown-diag.log 各 1 通过、0 失败、0 错误或中止、0 跳过。默认第三输入在 0x104 验证取消、中断与释放；诊断保留原不完整、无候选判据。其他有限输入均执行，未验证默认自然终止。
- 后续仅定向观察。集成树 Java 17 JUnit Launcher，证据见 sle-pair-20261229-022608/third/inventory.json、observed.json 及对应日志。默认局部读取相关 41 项中 1 通过、40 项首次失败于 complete 预期 true 实际 false，其他完整性 7 项全通过。额度集成组默认 2 通过 4 失败，诊断 3 通过 3 失败。重试不变量、昂贵来源预算原因及提前停止时的陷阱原因两模式均失败，仅共享翻译上限的旧预期在诊断模式通过。求解器额度与取消 5 项两模式均通过。默认共 59 项，15 通过、44 断言失败；诊断单列 11 项，8 通过、3 断言失败。均无错误、跳过或超时。首个失败不证明后续向量结论，未改这些测试，待审查，不进全门。

#### SLEIGH 额度与语义访问（M）

本批取代等待入口，只准核实并修正 SleighRulesIntegrationTest 的四个旧断言。沿用已对照的 angr 状态分类思路和本库的 LocalSupport、StateInvariant、ExecutionCoverage 与 EvaluationStop，不引入第二套判据或产品额度。先测默认及隔离诊断的语义 PC、证据、开关与终态。retryLoop 原要求有不变量及后续 PID；expensiveSource 两种顺序均要求 PID/TGID 成功且早先字段保留预算原因；interleaved 要求独立成功、并发合计 1024；laterBudget 要求先 trap 后真实预算停止。仅在证据证明与既有合同不符时修夹具，保留原输入、实际触发与未访问的正反对照；默认有限输入应能越过诊断额度。若发现实现缺陷暂停本批。四项两模式分别定向验证。40 个完整性方法仅归类，完整门暂停。

- 现场见 sle-pair-20261229-022608/budget/{false,true}.log。原重试命中充分后未形成 StateInvariant，同输入请求两处独立支持才闭合回边，保留单处候选且不足以满足策略。原昂贵来源和带陷阱增长输入均先命中，未遇预算或陷阱；以 SUB 事件、两处支持和有限 1050 词旁路验证默认完成、诊断实际停止、已访问 trap 的优先与保留。两个 700 词函数默认分别完成，诊断合计 1024。11 个探针场景两模式均完成 owner 检查。区分指令预读与实际语义记录，仅修测试。

- 额度组定向复验（m2b-close-20261229/budget-local.zip、budget-diag.log）。原四项及新增有限长旁路对照，默认和隔离诊断各 5 通过、0 失败、0 错误或中止、0 跳过。原共享翻译场景默认 1400、诊断 1024，均核对实际 lift 和语义记录数。两种请求顺序保留 PID/TGID 及单处 48。真实 trap 先于预算停止，未访问的路径无此原因。本批只改测试与计划。
- 外置 sle-pair-20261229-022608/budget/groups.json 逐项记录另外 40 项首个失败断言和各自判据。按主验证点分为寄存器与守卫 5、关系比较与读取身份 12、位宽切片及周期域 13、算术缩放 5、独占与原子 3、跨函数 2。未修改或重跑这 40 项，未进全门，待独立审查。

#### SLEIGH 局部读取 40 项（M）

额度组两模式各 5/5 已通过独立验收。按 budget/groups.json 的 5、12、13、5、3、2 六组分别定向执行。仅调整 SleighRulesIntegrationTest 及计划。沿用本计划局部支持合同和 angr 状态分组的停止分类对照。正向保留原向量、精确值、物理绑定位置和独立读取身份。局部未命中保留 UNKNOWN，不以空候选推断反证；能保持前缀和目标语义的分支复用现有事件标记对照。守卫、原子分派、跨函数和路径合流按已有真实输入逐例检查，不把所有 complete 翻转。保留确实闭合结果的原要求。非旧断言问题保留复现后暂停该组，不改产品，其他组可独立继续。本批不跑全门。

- 六组分别执行 Gradle 默认 sleighTest。sle-pair-20261229-022608/forty/0..5 各有原始 XML 与日志，summary.json 逐项对齐方法名、循环头与原 32 位十六进制常量。5/5、12/12、13/13、5/5、3/3、2/2 通过，共 40 通过，0 失败、0 错误、0 跳过。物理位置检查使用绑定站点；守卫和跨函数事件保留入口条件及 helper 作用域；四个多偏移场景要求双站点，保留 complete、精确候选集合、冲突和不可用断言。共用检查方法的另六个直接调用方定向复验 6/6（forty-helper-callers.zip）。六组经独立复核放行，取代完整门暂停入口，先运行 Java 17 默认 sleighTest，通过后依次验证 packagedSleighTest、CLI、distributionTest、Engine，失败先定位。

- Java 17 默认完整 :engine:sleighTest 共 254，252 通过、2 失败、0 错误、0 跳过（m2b-close-20261229/sle-full-after40.log、.zip、.json）。后续 packagedSleighTest、cli:test、cli:distributionTest、engine:test 本轮均未运行。暂停全门，先审查实现缺陷。
- sle-pair-20261229-022608/after40/{check,lead}.log 记录定向对照。anyPreservesWitnessWithoutHidingUnknownBranch 第 3921 行旧不可用预期与单站点合同冲突。132 绑定在 0x100，unknown 的 Returns 与 ExecutionCoverage 均为 UNKNOWN（code.exclusive_monitor_unproven），双站点保留候选且不可用。rootReturnProjectionDoesNotNarrowOtherContextsAtTheSamePc 第 4570 行原输入两策略均无候选。0x180 在 [0,768) 精确映射内，0x110 的 RET 被静态搜索视为终点，入口无静态目标即被 process 剪掉；直接分支对照得到 132，额外入口使 0x180 可见仍未恢复原路径。保留原向量、同 PC 两上下文及 132 要求，待评审决定局部修复。

#### SLEIGH 局部读取的动态返回与 Any（M）

本批仅修既有合同。沿用本计划对 angr 状态分组及停止分类的对照，静态优先级不能代替当前状态判定。复用 JVM 的 LocalTargetSearch、语义队列与 session.site，不引入 Python 执行器或另一套地址映射。after40/lift.log 实测默认 RET 和 RET x9 都经 COPY 到相同中间寄存器，需要追溯当前指令内来源。

- 静态搜索仅保留可能改变控制流的返回来源与写 LR 的路径。普通未改写 LR 返回继续剪枝。LR 已是常量时，仅为可达返回保留探索机会。语义执行仍逐状态检查栈、保存寄存器、continuation 及原有常量目标范围与对齐，确定目标后在同一搜索对象补入新区域，保留已观察状态。RET 本身不提供读取见证。
- 自检沿 extract → LOAD_RESULT → process → RETURN → LOAD。静态线索仅影响调度与剪枝，不改变查询策略或合并。新区域复用原解码失败、取消检查与 decoder owner，禁止猜地址、整体展开、生产额度或放宽输出。Any 保留未知域、单站点支持与双站点不足的区分。
- 保留原同 PC 双上下文及 132 用例，补真返回、改写 x30、非法目标、动态链及支持策略对照。定向复验局部 miss、增长与停止后交审，完整门待复核。

- ret-local-a 初次 3 通过、1 失败、0 错误、0 跳过。新增动态链错将完整 physicalSites 当成偏移绑定，按实际合同分开断言完整六站点和唯一 0x200 绑定。ret-local-b 默认 Java 17 定向 XML 与方法清单逐项一致，20 通过、0 失败、0 错误、0 跳过。复核方已放行完整门及通过后的顺序回归。

- 本轮证据在 m2b-close-20261229，各 ret-* 均保留日志、XML 压缩包与统计 JSON。ret-full 默认 Java 17 sleighTest 256/256，原 254 项全部保留并增加两项。依次执行 ret-packaged 3/3、ret-cli 48/48、ret-dist 1/1，以上均零失败、错误、跳过。ret-engine 975 项中 939 通过、0 失败、0 错误、36 条件跳过，与 final-full 的 Engine 名单和跳过状态逐项一致。ret-supplement 使用 Sony 5.10、A301SO XBL 与 issue 798 的真实输入，原跳过清单中的同三项 3 通过、0 失败、0 错误、0 跳过。五门按任务和测试身份合并后共 1283 项，1250 通过、33 条件跳过，不另加定向测试。M2b 最终独立验收已通过。

### M2 验收沿革

M2-PARITY-02 验证：协议回归 28 通过，0 失败、错误或跳过，含恢复与完整表同异值正逆序、连续损坏引用、伪赢家与真实 sink 抛错。证据 protocol2.log、protocol2.json。原断言保留。解除前置阻断，恢复 M2 验证。独立复核 8 份等价报告、JAR 与两批清单，因通用协议面扩至 :engine:test 完整 JVM 门。cases.jsh 最终 10 例均 Completed，双侧终态与全记录一致。

M2 开工边界（原 L 级设计细化）：沿下文静态组装与原时序，EngineBridge 保持旧签名和异常出口，以内部可选的 Image 发现函数分开基础构造与完整枚举。默认接入 Input 的符号发现，空选择只构造基础 Image，不改变公开调用。只在移交 owner 后、Ready 发布前借用发现，失败沿原有清理路径，ExtractionExecution.prepared 仍在枚举完成后登记。无后取得、无调度或进度变更。沿用下文 drgn 的显式启用与 Volatility 的需求分离，不引入注册中心。原定位及解码保持。

PreparedResources 为每个 Image 按身份懒建一次专属条目，内部只读合同提供有序位置，子表仅持序号。受控适配保留旧 Object 桥返回同一实例及非格式对象往返，兼容值不进入常规解析。旧桥手工添加的非索引子项由 owner 单独按需保管，正常发现无第二份索引。按原验收矩阵检查默认、基础、空发现、多表、桥、压缩、失败、取消与终结，核对原 25 项 CLI 与 17 项相关路径。BtfEntryParityTest 补原缺失导入，后续新增断言归前置修复批。仓内构建不 clean，原脏文件保留。

### M2 交付（独立验收通过）

评审会话复核 91 份 XML、四类 javap、两份基础入口加载记录、8 份完整报告与构建身份，M2 按本批边界通过。以下跳过及未覆盖项保留。

通用校验器追加验收：:engine:test（无 clean，4m40s）从 XML 逐例及套件合计交叉核对 935 项，887 通过，0 失败，0 错误，48 跳过。原两组 28 + 47 均在 887 项内，未重复计数。48 项均由外部样本或配置前提未满足触发，含固定 ELF、BTF、多表目录、设备镜像、符号快照及参考 profile。首次跳过 KernelResourcesContractTest.realCompressedBootMatchesIndependentGzipBytesAndCoordinatesWhenConfigured 在全模块仍跳过，未配置 KSE_TEST_COMPRESSED_BOOT_IMAGE，不以合成压缩样本代替。详见 full.json、full-xml.zip、full.log 与 m2-xml.zip。未执行独立的 packaged SLEIGH 等模块外门。

证据 `~/.codex/builds/KernelSymbolExtractor/evidence/m2-image-boundary-20261229`。EngineBridge 的原入口固定组装 discoverImageSymbols，新增内部可空发现参数，只有基础路线不传发现；旧入口仍完整枚举。ImageSymbolIndex 定义只读位置，PreparedResources 通过父身份保存发现；EmbeddedKallsymsParser 发布前 List.copyOf，子表按序号回取。桥接旧值单独按需存储，格式位置错配拒绝，元数据空值检查仍早于范围校验，外部实现访问在 owner 锁外。借用和逆序关闭沿原失败出口。KernelResources、KernelExtractors、ExtractionExecution 无需变更。现有高层调用仍未切换为按需执行。

定向门：compile.log 及 m2.log 构建、测试通过；m2.json 47 项通过，失败、错误、跳过均 0。另有前置协议 28 项通过，两组选集无重叠。首次组合中依赖 KSE_TEST_COMPRESSED_BOOT_IMAGE 的真实压缩用例跳过且仍未验证，合成 gzip、LZ4、取消和 scratch 故障单列通过。四个改动资源类 javap -public -s 与 P0 一致。两份 Sony 独立 JVM 基础入口各取得唯一 Image、读取魔数并关闭，类加载日志未加载 ImageSymbolDiscoveryKt 或 EmbeddedKallsymsParser。未验证移除整个模块、Android/R8、发布或设备。

verify.py 按 M1 的 P0 身份固定镜像、请求、JDK、依赖及 17 项 caller，当前 JAR 6525e665d267ef4e35b870911614c9ed45e6414339cd7ddd15b5c897e75420d0。每份 Sony 分别核对 25 项 CLI、17 项普通报告、prepared 流和直读流，8/8 逐字节等于原同入口报告，退出及临时目录均符合预期。两侧流另逐字节互比相同。仅等价对照，无新性能结论。

M2 历史阻断 M2-PARITY：首次定向 46 项，44 通过、1 失败、1 条件跳过。BtfEntryParityTest 原 Completed 断言失败。原 P0 cd7ec0eb… 与本批首版 JAR 六样本终态及已发记录一致，四个损坏样本均 scan.sink_failed。*.cases.log 与 *.exceptions 保留定位证据。

### M2-PARITY 前置缺陷批（单列，独立设计复审通过）

M2-PARITY-02 停批定位：前置首轮 25 项 23 通过 2 失败。原六样本中坏串的唯一恢复仍在 RecordProtocolSink:397 遇统一 READY 限制，新手工正例同栈。追加 cases.jsh 核实唯一恢复 + 坏头 + 坏头、两次唯一恢复 + 坏头失败，逆序均通过；*.multi.log 保留。检查 BtfScanCoordinator 在 onDamage 重复追加 winner 并漏掉其他早先恢复。本条取代原“不改生产者”，扩界纳入 BtfScanCoordinator.kt 与 RawBtfRecordProtocolTest.java，将本事实所有恢复引用在发出时按序各记一次，只有 Partial 终态使用。对照 KernelExtractors:1602 与 FactGraph:323–331 已有唯一恢复合同，保留 READY 通路，例外仅限 raw BTF、PARTIAL 来源、事实未决为假、已独立核对 winner/策略、同源同事实唯一恢复引用且 damage 匹配。禁止普通 token/标量、混合完整树、未决或非对应来源借此成为 PARTIAL 赢家。重复唯一声明、损坏错配、空缺引用与冲突伪造继续拒绝。补双路线多表正逆序和负例。无 API 或格式算法改动。

M2-PARITY-02-R1（原条件复审关闭，设计阻断 0）：parity_critic 指出混合普通与恢复候选的 winner 污染。按 KernelExtractors:1653–1671，生产与检查各自在首个普通候选时清掉临时恢复聚合 first/second/winner，保留既有记录与引用；后续恢复不干扰普通候选。完整树继续独立比对 token。增加 UNIQUE 与 READY 正逆序、同异值、标量与布局的普通赢家断言和伪恢复赢家拒绝。仅恢复时仍核对引用、冲突及策略。

现行 KernelRecord.RecoveryCandidate 允许 StructLayoutValue，BtfScanCoordinator 对损坏表发恢复候选或 UNAVAILABLE，再按既有完整性与唯一性发 Partial 或 Value。RecordProtocolSink.checkRawSourceEnd 只数 token 树、checkLayoutFactEnd 在处理未知前要求候选或 MISS，错误拒绝上述序列。保留原公开合同、双侧校验和 token 完整性。参考本库标量恢复的独立校验和下文 libbpf 格式检查，格式可读不等于可断言唯一，不能靠终态反推事实。

历史首版范围（已由 -02 取代）仅调整 RecordProtocolSink 和 LayoutRecordProtocolTest、BtfEntryParityTest。按来源要求恢复布局只来自带对应 damage 的 PARTIAL，拒绝伪 READY、缺观察、同来源混入 token；有 UNAVAILABLE 或未决恢复且无完整布局时只认与恢复引用顺序完全相同的 Partial。唯一恢复用独立已收集的 first/second、winner、level 和 policy 校验 Value/Conflict。已有完整 token 树的分支继续原树比较，不让恢复项跳过校验。不改生产者、错误映射、模型或对外约定。回验首次六样本原断言，增加伪来源、缺失或伪引用、错误赢家、伪冲突、实际 sink 抛错及完整布局回归。此批通过才回到 M2。非作者 parity_critic 核对原合同及参考边界，阻断 0。所有来源终态均核对恢复布局与对应损坏，单来源单布局不允许重复唯一或与 token 混用，无候选 BTF_CORRUPT + UNAVAILABLE + damage 保留。

### M1 诊断与证据

M1（M 级，独立验收通过）：复核 P0 正式混合报告，固定相同 JAR、依赖、两份 Sony 输入和 25 项请求。复用 ProviderStages 的 JVM 阶段与线程分配计量，沿用 P2 JDI 断点按调用栈区分根读取、资源读取、发现与关闭。前者无法分辨逻辑字节，后者暂停线程，禁止拿断点耗时推算性能。嵌套阶段和上下层读取不累加。仅在外部证据目录 m1-cli-20261228-235042 补诊断，不改生产、项目构建或 API。逐运行检查退出码、报告全字节与临时目录，失败保留记录。未观察项明确标记，交独立验收后再决定 M2。

M1 交付目录 `~/.codex/builds/KernelSymbolExtractor/evidence/m1-cli-20261228-235042`。measure.py 从相邻 btf-p0-p2-20261228-220332/identity.json 校验两个镜像、请求、依赖、JDK 17 和 cd7ec0eb… 引擎（与工作树构建目录 JAR 同哈希，sourceCommit 为空，未声称当前源重建）。外部 Gradle KTS 离线扩展原探针，复用既有 ASM，增加请求、定位、合并、关闭与主线程监视器计数。trace.jsh 仅测调用和范围。audit.py 生成 summary.json，时间数组依次为 wall ms、线程分配 B、线程 CPU ns、监视器阻塞次数（仅 detail 有阻塞数据，stage 缺测）；读取数组为调用数、请求 B、去重 B。

复核 P0 24 份正式混合输出。每镜像 stage 3、detail 3、trace2 1，14/14 与对应完整报告逐字节相同，暂存目录均空。5.10 退出 1、11/25、98,466 B，5.15 退出 0、25/25、242,588 B，各含八个可用符号。首次 trace 误挂继承构造方法，JDI 错误 35 中止 1 次，无产品终态，按哈希清除本次残留快照并保留失败日志。已限定声明类与必要参数。产品测试未跑。以下两列为 detail 各三个新 JVM 的中位数，父项包含子项，重载仅记最外层，同名多次先逐进程求和。探针含自身开销，毫秒取整的零值不能解释为无成本。

|阶段|5.10 ms / MiB 分配|5.15 ms / MiB 分配|
|---|---:|---:|
|请求解码 / 快照|40 / 8.05，14 / 0.89|41 / 8.05，14 / 0.89|
|准备总计|596 / 74.57|875 / 80.49|
|其中符号定位|573 / 66.15|850 / 72.07|
|逐次准备减定位（含基础容器和其余准备）|23 / 8.42|25 / 8.42|
|符号提取（含一次 walkTable）|143 / 116.17|145 / 129.14|
|BTF 提取|111 / 1.86|175 / 31.94|
|其中 BTF 发现|106 / 0.22|101 / 0.32|
|投影 / 依赖合并 / 最终合并|6 / 0.88，4 / 0.68，2 / 0.19|13 / 1.77，8 / 1.82，6 / 1.36|
|Code collect|128 / 51.36|126 / 51.35|
|资源关闭 / 快照关闭 / JSON 写入|0 / 0.01，2 / 0.01，21 / 3.28|0 / 0.01，2 / 0.01，27 / 6.18|
|Main.run|1109 / 265.88|1467 / 320.79|

根 lease 的 readInto 请求按调用栈互斥分组。两个头各 64 B，其后每个根读都与资源层 readAdmitted 绝对位置和长度依次一致。各一次快照 copy、根 lease 构造、定位和 BTF 发现，关闭依次为 PreparedResources、lease、快照各一次。无 ScratchImage 创建或写入，两输入走直接 Image，压缩分支未覆盖。5.15 一次 copyTable 载荷 5,788,519 B（约 5.52 MiB），带探针阶段分配约 5.53 MiB，6 次填入，5.10 缺表。读取为逻辑请求，不能推算系统调用或物理 I/O。

|根层归属|5.10 次 / B|5.15 次 / B|
|---|---:|---:|
|头部|2 / 128|2 / 128|
|符号定位|1505 / 98628236|9001 / 589888000|
|符号提取|43 / 2818048|48 / 3145728|
|BTF 发现（含候选检查）|715 / 46856938|645 / 41728987|
|BTF 复制及其他|0 / 0，2 / 128|6 / 5788519，2 / 128|
|Code|22 / 88|22 / 88|
|合计|2289 / 148303566|9726 / 640551578|

两发现按根偏移半开区间求并后交集 46,854,796 / 41,727,058 B，覆盖 BTF 发现全部唯一范围。定位在准备、BTF 在分析，既有符号定位只一次，后续遍历仍读取内容。不能把重叠量计作可省字节，不能借此提前发现。混合请求实际需要符号，按需分离不会自动免除定位。监视器阻塞主线程六次均 0，不证明并发无等待。P0 无探针各六次当前版中位数为 1.205 / 1.715 s、峰值 RSS 270.76 / 332.09 MiB、采样临时逻辑峰值 48,246,784 / 47,517,696 B（与各自快照文件大小相同）。独立进程不相减。峰值存活堆、分阶段 RSS、故障注入、并发收益及其他来源未测。M1 独立验收已复算完整报告、读取配对、区间交集、构建身份和阶段中位数，以上缺项保留。共享遍历和符号算法未启动。

R-SOURCE-DECL：用户提出 prepare 仅标记输入。高层沿用既有来源描述与本次调用的来源列表登记，Provider 声明资源与事实，Core 负责决策与派发。取代 R-PREPARE-DEMAND 把决策放进 prepare 的分工，保留按需读取目标。公开枚举方法在 M2b 验收后由 M2c 标注普通弃用并保持行为兼容，M2–M4 依此执行，旧审查不覆盖本次差异。

R-INPUT-BOUNDARY：取代上一版由各 Provider 声明来源适配与发起发现的分工。Input 唯一维护 SourceKind 到可取得资源的关系，Core 将所需事实与接受资源的操作匹配。Parser 判断格式，Provider 解释查询。保留来源登记、显式完整枚举、M2b 后 M2c 普通弃用及全部历史证据。

R-INPUT-REUSE：本轮只细化按需发现与复用。沿用四方分工、CLI 快照前筛选和 M2b → M2c。取代把所有选中需求一律提前取得的解读。按根合并确定需求，先决事实决定的资源推迟至对应阶段。

### 决策背景与实测边界

基线 codex/jdk-input-main-integration 5cb5a39 加已有未提交 ASCII Proof。证据在下节目录。paired-summary.json 和 runs.jsonl 对应历史 C 验收 JAR 72556563… 与 cd7ec0eb…，前者生产源码对应 HEAD，嵌入 sourceCommit 为空。两镜像四入口各六对 AB/BA，96 次正式运行，16 次预热排除，完整输出同入口逐字节一致。5.15 混合 CLI 1.700→1.715 s、RSS 412.9→332.1 MiB，普通报告 1.350→1.350 s，prepared 流 4.050→1.315 s，直读 3.020→0.370 s。5.10 CLI 1.190→1.205 s，当前缺表 prepared/直读 0.875/0.240 s。主判据为混合 15 成员、2 布局、8 符号，5.15/5.10 可用 25/11，两者八个符号均有效。17 项专项两流在这两输入输出相同，5.15 共 1874 条；不能用独立进程差值分摊成本。

P0/P1 实测保留，repeated.json 单列同 JVM 数据。P1 合成损坏、读取失败、取消测试在编译期 AnalysisRequest 未解析，测试 NOT_RUN，entry-tests.log 保留。P2 diagnose.log 的 5.15/5.10 准备根读取分别 9003/1507 次、589888128/98628364 bytes，直读全流 1870/717 次、61743913/46857066 bytes。范围不同，均为接口交付量。完整子阶段归因和缓存命中率未关闭。停止补测，不把既有真实样本等价推广为通用合同证明。

### 现状基线与目标责任（以 R-INPUT-BOUNDARY 为准）

源码位置按本树类名定位。CliExecution.java:48 先 SnapshotSources.capture、bind，再逐源完整 prepare，把全部视图、偏移、树绑定交给 analyzePrepared，返回前先关 owners 再删快照。KernelExtractors.java:422 的高层路径也先准备，显式 prepared 由调用者持有。EngineBridge.kt:249–410 已有 ELF 节、原始表及文本分支，:711–747 创建 Image 后同步定位符号并登记索引与子表。KernelAnalyzer.java:517 起扩展请求、验证绑定、接外部报告，再编排内置步骤。KernelEvidenceProvider、KernelStreamingProvider、ProviderCall 已解决选定输入之后的执行，缺的是选定之前的专属发现与依赖声明。

**已有复用基线**。ExtractionExecution.java:38–54 按 KernelSource 对象身份去重，记录首次位置；:130 按身份分组，KernelAnalyzer.java:599 用 origin.root() 分组。同根步骤串行，跨根受 maxParallelSources 限制。EngineBridge.kt:430、536–624、697–709 已将正常 prepared 路径同一压缩载荷解压至一份 ScratchImage，连同 lease 移交 PreparedResources。SourceReader.kt:213 通过 borrow 读同一资源。没有证据表明每个 Provider 重开或重新解压。已确认的问题是 :731 在 Image 构造后立即定位符号。重复资源发现、不同算法访问重叠区间、同一 Parser 内重复遍历分别计量，不能由根读取交付量反推这些成本或物理磁盘流量。

|能力及现有文件|必须做什么、谁负责|执行时点及必须保留的语义|
|---|---|---|
|BTF，ArtifactResolver.kt、BtfEvidenceProvider.kt、BtfScanCoordinator.kt|Input 取得有界表与逐 occurrence 记录，Parser 解析索引，BTF Provider 消费查询并判断相关损坏|有适用查询或显式转换时。保留硬失败预检、歧义、缺表、局部恢复、物理顺序及布局独立验证，不为了枚举新增 Image 扫表|
|Symbol，SymbolExtractionCoordinator.kt、EmbeddedKallsymsParser.kt|Input 按需取得内嵌表、文本或 ELF 资源，格式解析器定位及解释，Symbol 按查询生成证据|显式完整枚举或符号依赖触发。已选父子去重，独立表全留，空子表时保留父视图尝试。算法冻结|
|Static Data，KernelAnalyzer.java:637、EngineBridge.extractPreparedStaticData|静态数据实现消费已映射范围、调用者给定的 text 偏移和依赖事实；保留单独输入路径|Image 映射分支在 mergePlanned 后，依赖不可用时保留原终态，不能猜偏移|
|Device Tree，PreparedDeviceTreeProvider.java|基础层提供 FDT blob，树实现校验选择与绑定，解析指定 view，组合 overlay|依赖完整绑定后，同一次调用同一 overlay 身份只组合一次，基础与叠加顺序不可交换|
|Physical Layout，PhysicalLayoutProvider.java:53|声明同一 view 的 /sw/uefi/uefiplat payload 属性依赖，消费符合来源条件的树观测和对应组合结果|在树之后，保留原 hasSelectedPropertyObservation 判据，不用其他树的合并值代替|
|ARM64 Disassembly，CodeRuleCoordinator.java:50、:213|按规则补入文本相对符号及需要的静态 _text，借 Image，规则与解码会话归实现|既有依赖合并后，保留支持链、无输入与不支持区分，BTF 成功不裁掉 Code|
|显式外部调用，KernelAnalyzer.java:502–529|调用者绑定 ProviderCall 的输入，保留原支持子集、扩回请求、报告核验及 recordExternal|原绑定验证后、内置分析前，维持调用次序、失败优先级与调用者所有权，不自动重复登记|

### 参考调查与取舍

|一手参考|可借鉴机制与设计反查|
|---|---|
|[drgn Program](https://drgn.readthedocs.io/en/latest/api_reference.html#drgn.Program.register_type_finder)|注册名称与启用顺序可分，重复名称拒绝。这里用调用前冻结的有序集合，所有选定来源参与，不能首个命中即停。C/Python Program 寿命与 Java 借用不同|
|[Volatility 3 PluginInterface 源码](https://github.com/volatilityfoundation/volatility3/blob/develop/volatility3/framework/interfaces/plugins.py)|需求检查和 run 分离。借鉴声明先行，缺少数据应保留逐项失败，不把 Python 上下文、配置树和输出模型移入库|
|[CLE Loader 源码](https://github.com/angr/cle/blob/master/cle/loader.py)|基础装载与自动依赖加载可区分。这里一次打开和映射，显式视图约束依赖范围。无需 Python 二进制装载器的全局地址空间及重定位|
|[JDK ServiceLoader](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/ServiceLoader.html)|可直接用于实现发现，惰性装载不处理需求、证据或清理。显式组装已满足当前范围，避免类路径发现及配置错误介入分析；不用动态 JAR、DI 或新依赖|
|[JUnit Platform LauncherConfig](https://docs.junit.org/current/api/org.junit.platform.launcher/org/junit/platform/launcher/core/LauncherConfig.Builder.html) 与 [TestEngine](https://github.com/junit-team/junit-framework/blob/main/junit-platform-engine/src/main/java/org/junit/platform/engine/TestEngine.java)|借鉴显式列出实现和发现、执行分离。测试描述树和事件无法表示 KSE 的来源与冲突，不引入测试运行时。|
|[LLVM New Pass Manager](https://llvm.org/docs/NewPassManager.html)|借鉴作用域内复用分析结果及限制跨层访问。这里的输入借用期和证据来源决定复用范围，无需引入 C++ IR、JNI 或任意按需递归执行。|
|[Dagger 多绑定](https://dagger.dev/dev-guide/multibindings.html) 与 [Producers](https://dagger.dev/dev-guide/producers.html)|能生成对象工厂集合和固定依赖调度。六个固定实现可直接静态构造，规则按请求产生的事实依赖和调用级取消仍需库判断，故无新增注解处理器、DI 或 Future 合同。|
|[Linux BTF 规范](https://docs.kernel.org/bpf/btf.html) 与 [libbpf btf.c](https://github.com/libbpf/libbpf/blob/master/src/btf.c)|magic 可识别字节序，区段偏移相对可扩展头末端。libbpf 的 btf_parse_elf 取得节后交 btf_new、btf_parse_type_sec。借鉴容器与表解析分离。保留本库借用窗口、逐出现损坏和多来源合同，不照搬连续内存或引入 C/JNI。|
|[LLVM 分析管理](https://llvm.org/docs/NewPassManager.html) 与 [Go singleflight](https://pkg.go.dev/golang.org/x/sync/singleflight#Group.Do)|前者按对象作用域复用仍有效的结果，后者合并同键在途调用。Input 借用两项语义，利用既有同根串行避免首次竞争。完成后复用缺失状态属于本库合同，不能靠在途合并实现。无需引入 LLVM、Go 运行时或等待框架。|

补充对照：[Gradle 配置规避](https://docs.gradle.org/current/userguide/task_configuration_avoidance.html) 区分需要激活其他任务的关系与纯顺序关系，故仅必要事实与资源进入闭包，绝不因约定执行顺序就启动 Symbol。借用 [LLVM 对跨层重复分析的警示](https://llvm.org/docs/NewPassManager.html) 将同一发现限制在一次调用的对应输入范围内。两者均无 KSE 的来源和损坏证据合同，不引入构建系统运行时或跨调用缓存。

### 决策与非目标

采用同一 engine 内的逻辑模块和静态组装。公开元数据仅增加下述单方法弃用标记与文档。公共 Java 源码调用、二进制描述符、泛型、枚举、已选工作结果及失败分类、CLI schema、Android 入口、Maven 坐标和产物集合保持原样。现有 ProviderCall 是 caller 提供输入的显式追加能力，没有替换默认实现的语义。移除旧草案的公开插件描述、注册、替换、自动发现和实现 ID 提案。无新公共入口、动态装载、全局容器、跨调用分析缓存、Gradle 子工程或发布拆分。本批不增异步表面；请求驱动的可观察差异见下文。

模块边界按文件职责和编译依赖判断。第一步留在原构建内，用独立编译和链接检查证明边界；只改包名、运行时禁用或 Kotlin internal 均不足以证明可移除。默认发行物仍带全能力。精简组装仅作内部隔离验收，不提供缺少原有公共方法的发行物。

```mermaid
flowchart TB
  A[公共入口与默认静态组装] --> C[Core 规划与调度及账本]
  A --> P[各独立实现]
  A --> I[Input 来源适配与资源生命周期]
  I --> T[共享格式 Parser]
  P --> T
  T --> F
  C --> D[能力声明与输入借用及工作合同]
  P --> D
  I --> D
  C --> F[公共查询和事实模型]
  D --> F[定位并筛选]
  P --> F
```

箭头为编译依赖。公共静态入口与 engine 内唯一默认清单归组装层，数据模型不回引组装。KernelAnalyzer 和 EngineBridge 现有同时负责入口与算法的文件先分离职责，禁止通用协调代码回调 KernelExtractors 静态工厂。保留公共签名所需的资源 DTO、ProviderKind 和查询类型，具体实现不通过常量、字段类型、静态初始化、反射类名或异常捕获泄漏到公共模型。核心判定合法事实、来源与证据家族，可以认识公共枚举，不按枚举挑选实现。 Input 可用穷举分支表达有限来源关系。Parser 依赖中性范围读取合同和领域值，不依赖具体 Input 管理器或 Provider。仅跨消费者共用的格式逻辑下沉，私有解析器可留在模块内，无统一解析框架。

### 内部调用合同与数据权威

下表是逻辑操作和持有关系，每行不要求新增一个类。仅在通用层必须调用多种实现的边界使用内部接口，其余复用原静态方法和 DTO。默认清单是固定、不可变、有序的函数或对象引用，构造不做 I/O。每次调用新建请求状态，不在清单保留输入、索引、解码会话或 sink。

|位置|输入 → 产出|唯一责任及约束|
|---|---|---|
|默认组装|现有入口与配置 → Provider 自带的声明及执行操作的有序清单|复用原入口的实现，同一职责只装配一次。新增同类实现仅改组装、实现及测试。无插件管理器、工厂链或可变注册表。|
|Input|来源声明 → 可能资源，选中需求 → 带来源的有界视图或状态|唯一掌握来源适配、所需范围、打开与快照、解压、共享、发现、借用及关闭。CLI SnapshotSources 是输入侧文件适配，仍在 CLI 作用域清理。相同根对象复用首次序号，同路径不同对象不合并。|
|需求扩展|原请求、规则、既有绑定描述 → 有序的必要 FactQuery 及其消费关系|模块只声明本项所需事实；Core 维护 caller 与 hidden 的规范对象、稳定顺序、原选择和验证策略。不可读内容、解析表或发起嵌套提取。|
|Parser|受限 reader、入口策略 → 格式定位结果或解析状态|定位器判定候选包络、字节序和检查范围。表解析器校验内部类型、字符串与引用，建立必要索引和局部损坏事实。不得选择证据或打开新根。|
|资源发现与交付|Input 根据需要调用定位器 → 有序的资源、缺失或损坏记录|Input 管候选资源的范围、原坐标、转换、借用期和诊断。可读不保证完整。Provider 只对查询形成值候选、相关损坏判断及来源证据。|
|批量执行|绑定的类型化输入、查询子集、已验证的必要事实、checkpoint → ObservationBatch 或既有流式记录|实现内保留具体 reader 和热循环，每一来源按原粒度执行，不逐字节、逐名称或逐查询进行服务查找。已绑定项封装类型配对，不在 Core 使用 Object 强转分派。|
|账本和投影|已有图、批次及显式外部报告 → 依赖结果及最终报告|沿用 FactDependencyGraph、原验证器和纯 merge。保留 producer 一致性、来源与独立 family；相同表的两个实现不增加独立票数。无新 PluginReport、序列化中转或插件私选 winner。|

默认清单直接绑定有类型配对的方法。复用 ProviderCall 的输入配对思路和 PreparedStep 的步骤位置，将查询子集和借用视图交给批量方法。可直接调用时不生成 Capability、WorkPlan、BoundWork 对象链。发现阶段与执行阶段按各自需要借用。显式 prepared 沿原共享 borrow，多来源 worker 各自借还。旧公开适配器接受 Image 时由输入适配取得表，内部 BTF 提取方法无需理解 Image。

隔离编译还须切断反向引用。FactDependencyGraph.project 在无 producer 时通过 KernelAnalyzer.class 取加载器，改由入口传同一构建身份来源，不可改变实际身份或兼容检查。PreparedDeviceTreeProvider 对 EngineBridge.preparedFdtReader 的依赖迁至通用借用适配。隔离组合直接绑定内部操作，不触发 KernelExtractors 的 BTF_PROVIDER 等静态字段；默认公开门面只在完整发行物中做兼容验收。

### 输入只登记，Provider 声明，Core 调度

**来源登记**。KernelSource 加本次 sources 列表表示可供查询的来源。现有 KernelSource.java:16–34 已携带 kind、输入窗口及目标元数据，Path 构造不打开文件。直接把描述放入本次 sources，CLI 用同一语义的声明 ID 与绑定。登记允许校验声明并保存身份、顺序和引用，不读内容、不探测、不获取 lease、不建快照、不发起 Provider 工作、不承诺内容可用。沿用原输入稳定期与 caller 所有权。无需再包一层 prepare 函数、全局注册表、隐式线程状态、延迟 Ready 或新会话。沿用 KernelExtractors.java:346–354 的同步与既有异步入口，二者在 extractOwned 执行同一规划。提交时保存来源与查询引用列表，不复制内容。调用者在取消后仍须保持输入稳定至清理完成。

**公开合同的取舍**。KernelResources.java 的 prepare(KernelSource) 直接返回 PreparationOutcome。PreparationOutcome.java:14–31 的 Ready 已移交可关闭的资源，其他终态表示本次准备已结束。若原地改成登记，调用者无从知道登记属于哪次请求，取资源、异常时点与关闭义务也会变化。Java 高层和 CLI 已在 M2b 迁至 PreparedSelection。M2c 已标注普通弃用，显式枚举仍可使用。

#### R-PREPARE-DEPRECATE · 单方法弃用

按用户决定，KernelResources.prepare(KernelSource) 已采用 [JDK 17 Deprecated](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/Deprecated.html) 的普通弃用语义，方法已加 @Deprecated(since = "1.1.0")（forRemoval 默认 false）与 Javadoc @deprecated，说明原因、适用替代及无等价替代的情形。1.0.0 发布版未弃用，首次标注版本为 1.1.0。保留静态签名、返回类型、完整枚举、同步失败与关闭义务，不引入自定义注解、运行时警告、删除日期或转为惰性登记。类、KernelSource、PreparationOutcome、PreparedResources、analyzePrepared 和 scan 均不随之弃用。

- 只求事实且高层支持的调用直接将来源和查询交给 KernelExtractors.extract，显式规则与选项须保留。Java 高层与 CLI 在 M2b 完成后均不经过该方法。
- docs/guides/inspect-metadata、device-trees、docs/reference/physical-layout 及对应双语文档和消费者样例涉及枚举、特定视图选择或重复借用。无等价替代的路径继续支持旧调用，明确标注原因和关闭责任。不能把 extract 描述为通用替代。无迁移路径时不安排移除。
- 对照 JDK 的普通弃用与计划移除之分，本次只发出编译期迁移提示。新编译的调用者可能因警告视为错误而构建失败，发布说明须披露。旧二进制继续链接，禁止全局关闭警告。

#### Core 如何使用声明

|责任方|提供给下一步的信息|限制|
|---|---|---|
|Provider 的静态声明|接受的领域资源类型、能回答的事实、类型配对的批量方法及必要的条件、规则和前置事实|不枚举容器、不读内容、不发起发现。允许仅依赖事实的派生操作。|
|静态组装|把上述声明和其实现按既有顺序一次交给 Core|仅连线，无第二份按来源或查询的路由表。声明不捕获输入、解析器、句柄或跨调用状态。|
|Core|展开事实并保留消费边，将操作需要的资源与 Input 给出的可能资源求交，汇总每根需求|只调度可能适用的操作，不按类别选择具体实现。无候选保留原查询，按原语义拒绝循环。|
|Input|按来源、目标、作用域和 view 判断资源是否可能取得，选中后决定发现时点与范围|不可能则不打开，未知时按需调用格式定位器。结果连同空状态复用，禁止先探测再全扫。|

例如 BTF 操作接受表资源，Input 知道 RAW、ELF 或 Image 如何取得表。规则模块只声明所需符号事实。取得 Image 不自动寻找任何表。沿用 JUnit 显式组装、CLE 容器与 LLVM 作用域复用的边界，发现职责由 Input 承担。

|入口|如何取得需求|准备和执行边界|
|---|---|---|
|高层 KernelExtractors.extract 及同一 extractOwned 路径|KernelExtractors.java:422 已有 queries、rules 和 rootSnapshot。将 :430 逐根无请求 prepare 改为先规划整次请求，由 Core 仅为选中根取得所需范围|同一计划贯穿准备、绑定和分析。准备只发布选中范围的内部 owner，协调器随后调用适用 Provider。保留原返回类型和调用级清理。|
|CLI 混合或单项|RequestDocument.validate() 已有声明模板、规则与 view，CliExecution.java:48 当前先全量 capture。改由同版本 engine 内部桥调用 Core 在快照前返回必要的来源 ID/序号和依赖选择，CLI 不维护第二张路由表|仅对这些 ID 运行 SnapshotSources.capture。选集为空时跳过 capture，避免 SnapshotSources.java:40 创建临时目录。完整验证声明、绑定键、别名和输出规则。RequestDocument.bind 仍需全量键，在原 bindings 上仅覆盖选中 ID 的快照路径，未选项仅作原声明和报告身份映射，禁止打开。CliExecution.java:51 准备循环只遍历选中 ID，不能遍历全部 bound.sources。以实际绑定对象重新关联 view 与查询，保留原 ID 和次序，不把模板占位 Path 或对象当实际来源。只绑定被请求的树及其完整 base/overlay 链。|
|KernelResources.prepare(source)（1.1.0 起弃用）|签名只有来源，无法获知尚未提交的请求。将显式枚举作为一种独立需求，沿用同一准备机制的全枚举范围|仅此无查询入口按既有清单返回全部可枚举视图、顺序及原尝试，不额外扫 Image 内 BTF。不得作为有请求路径的隐式前置。若要从该签名推断未来请求，必须改变调用合同，本次不新增公开重载。|
|已有 Ready + analyzePrepared / 单项 extract、scan|以 caller 选择的视图和实际请求求交|不重新准备、不补扫未交给分析器的根，不替 caller 关闭 owner。既有显式绑定合法性与外部调用顺序保留。直读 BTF 及纯 merge 保持各自入口与合同。|

#### 单一规划与分阶段发现

1. **形成需求**。先做无需内容的请求、声明与显式引用校验。沿 AnalysisScope.kt:18 和 CodeRuleCoordinator.java:50 的规则，在打开输入前生成一次规范事实计划。InitializedObject 补布局与符号，物理布局补同一 view 的属性，Code 按适用规则补必要符号。只展开请求允许且在来源描述下仍可能参与的消费者；隐藏查询按各自选择约束匹配，不能把外层选择机械套到依赖上。依赖可来自不同根。保持前述去重、验证和来源约束。不要因没有显式 SymbolLookup 就排除符号。
2. **筛选来源**。Input 对来源描述静态列出可能的资源和视图约束，Core 按规范查询、ProviderSelection、规则条件和资源类型求交，保留全部可能来源。计划只记录原序号、所需资源、查询子集和 view 关联。Input 据此选择实际字节范围。纯顺序约束不激活无关能力。
3. **绑定一次**。高层把已展开的图交给内部分析入口，KernelAnalyzer.java:517 不再对同一次调用重新 plan。CLI 模板预选只保留原始查询序号、依赖描述、来源 ID 和 view 引用关系，绑定后按相同序号映射到真实对象，生成唯一可写的 FactDependencyGraph。映射不一致在执行前拒绝，不临时回退到全量扫描。既有显式 prepared 入口自行规划一次。来源分类及空输入归属复用 Input 的来源关系和操作的资源声明，不能拿 FactDependencyGraph.preparationProvider 的失败投影表当完整能力表。
4. **按需读内容**。仅候选根取得 lease。容器只读建立所需子范围和验证其可信边界所需的目录、头和必要解压。ELF_VMLINUX 共享合法目录后按需处理 BTF、符号和数据区域；不得因只需 BTF 而解析无关符号伴随表，也不得略去共享边界、同名多节及损坏判据。Image 中 BTF 存在性未知，由 Input 调用格式定位器一次发现并交付，不允许先扫一遍确认存在再重扫。Symbol 仅在需求闭包包含对该根的符号工作或显式枚举时定位。树输入仅处理所需 view 的子项及其保证选择唯一性所需的元数据。基础容器共享不意味着同一页必定只读一次。
5. **按实际可用性执行**。发现结果区分可用、已确认缺失、损坏或歧义、读取失败、取消。已确认缺失不再创建相应解析器的后续索引或解码会话，保留原有缺失观测；部分损坏沿原恢复路径，不能等同于缺失。共享发现结果按本次根身份、范围、目标和职责复用，包含空结果。后继只消费已完成、满足证据条件的事实。一个来源命中不裁掉其他已选来源；不存在失败后自动换算法、补开未选择来源或静默改成全量 prepare。

#### 每个选中根的资源取得与复用

调度分组另有两处细节。现有 KernelExtractors.java:428 准备阶段按 KernelSourceAccess.identity 返回的底层 input 对象分组，分析阶段按 origin.root() 分组。共享底层 input 的两个声明可串行准备，不能因此折叠成一份来源证据。后续取得若触及同一受限底层输入，沿用其既有串行约束。显式 prepared 与 CLI 保持原串行调用方式。

1. **先合并，再按条件取得**。每次高层调用为实际取得的每个选中根沿用一个 PreparedResources 内部 owner。Core 在既有阶段屏障前汇总确定的资源需求并保留条件依赖。Input 依据有限的来源关系复用共同上游。原始载荷只借用受限视图，压缩载荷只在需要时解压一次，每个载荷共用一份 scratch；ELF 复用已验证的必要目录。先决事实未满足时不启动仅由该条件激活的下游取得，仍报告原依赖终态。若另一项独立需求已使用同一上游，不撤销它。CLI 对可能参与的根按既有稳定期预选快照，条件为假时跳过后续专属发现，不能把已创建的快照统计为未选择。
2. **三种身份分开**。来源按本次 KernelSource 对象及 CLI 声明身份区分，同路径不同对象、不同 ID 独立。调度按根身份串行，不以组号判断范围相等。资源复用须同一根下同一转换链、坐标范围、资源种类、目标、解释及验证条件兼容。只共享能证明适用的已检查事实，策略不同则分别完成必要检查，保持各入口的失败时点。发现输出按原 occurrence、次序、来源及损坏范围保留。多个消费方引用一次发现，不重复记同一尝试或增加独立性。不同查询的候选和诊断仍分别计算。
3. **一次发现的责任**。Input 对每个兼容范围独占取得权。未选不创建缺失；已选尚未取得可在必要阶段转为取得中。只有完成后才交付可用、已确认缺失或部分可用，缺失也复用，不建后续索引。部分可用必须带原损坏及未知范围，不可升级成全表有效。失败沿原入口传播，本次不自动重试；取消与未完成不发布可复用结果。关闭终止借用和复用。以上是逻辑状态，沿原 owner 和结果类型表达，无需通用状态机。允许发现时直接消费，暂定记录仍遵循原提交屏障。
4. **共享到哪一层**。Provider 不得绕过 owner 重开或解压。各工作项使用当前线程有效的借用和私有游标、窗口、可变解析状态；顺序步骤可沿原入口共用已取得的借用。只读范围、必要元数据和定位结果保留至最后必要使用点，大型临时状态随工作项释放。显式 prepared 后续调用仍可读取 owner 原已发布资源，不跨调用缓存新发现或按路径复用。并发的独立调用不共享发现状态。保留 PreparedResources.java:318 的 reader 锁和 :427 关闭等待，锁竞争未测。不开额外线程池、不加 Future、全局锁或通用 DAG。默认不扩大页缓存、不复制整镜像到堆、不做全量 mmap 或强并跨格式扫描。
5. **进度与失败**。ExtractionExecution.prepared(:267) 只看到当时的资源，sourceIndex 未命中为 -1。计划中的根步骤在 plan 封口前携带所属根的内部索引，进度仍映射首次原始位置。后取得的私有视图继承该根，在原步骤内消费，不追加公开清单、重复结算根或退成共享步骤。原有真正共享的步骤保持 -1。取得失败或取消时先归还临时借用并关闭未移交资源；成功只移交一次。取消竞态中已移交的 owner 全部接管，收束使用者后归还借用，再逆序释放 scratch、lease，最后 CLI 删除快照。保留中断恢复、清理错误优先级和被抑制异常。


仅有条件需求且暂未取得 owner 的根，准备阶段也结算一次根单位，后取得时不再结算。每个预排步骤内部处理发现到的零至多张表及其状态。已排步骤因条件不满足而结束时，只结算该步骤一次，不虚构实际发现或成功尝试。封口前已确定跳过的工作不进入步骤清单。故障、取消继续按既有终态结束，不补算成功进度。

#### R-IMAGE-PASS · 可选共享 Image 主遍历（拟议对照，默认关闭）

R-INPUT-REUSE 先消除同一发现的重复请求。本项只研究去重后仍有多个不同发现器需要同一已就绪 Image 的相同顺序块。决策单位为本次调用、同一根及转换链、同一 Image 范围和阶段内已确定的需求组。Input 在首个候选发现读取前只凭现有元数据和已证实的语义选择路径。不得为判断能否共享而探读。当前没有已证明可启用的组合，M2–M4 均沿独立路径。

**现状否决**。EngineBridge.kt:731 的符号定位处在 preparation，BTF Image 发现处在 analysis。CliExecution.java:53–92 中间还有其他根准备及树绑定，KernelAnalyzer.java:517–534 先验证绑定、执行并核验 externalCalls。任一步拒绝、失败或取消都可能让后续读取根本不发生。提前读 BTF 再暂存结论会改变读取、失败和取消的可见性。推迟符号定位也可能改变准备失败和 Ready 枚举。现有两个阶段不能合并。显式 prepare 不启动 BTF，显式 prepared 不重跑既有定位。M2b 迁移不会自动使两者兼容。

```mermaid
flowchart TD
  A[已就绪 Image 与本阶段确定需求] --> B[复用已有发现含缺失，去重]
  B --> C{剩余多个且事先证明兼容}
  C -->|否、未知或未获批| D[仅按原顺序执行剩余独立工作，可为零]
  C -->|是且另批批准启用| E[Input 顺序填满一块并退出读锁]
  E --> F[按原顺序同步交付独立只读视图]
  F --> G[各发现器独立处理边界和必要旁读]
  G -->|全部归还且仍需下一块| E
  G -->|完成| H[分别核验并按原时点交付结果]
  E -->|失败或取消| X[按原合同收束，不重跑]
  F -->|失败或取消| X
  G -->|失败或取消| X
  H -->|晚失败或取消| X
```

**进入对照的必要条件**。同一阶段仅为必要条件。还须证明各发现器在相同检查点已允许读取同一范围，块顺序、尾块、跳过范围、旁读、停止与错误优先级均可保持。原来先完成 A 再启动 B 时，逐块轮流执行可能使 B 的首次读取先于 A 的晚失败。凡存在此类提前工作、不同可观察读取边界、按调用次数变化的来源、无法保持故障归属、进度或取消语义的可能，均在发现 I/O 前否决。单项、未选、尚缺条件的项不参加，不为后来者回放前缀，不等待拼组。只读稳定 Image，解压输出不分流，不增整镜像副本、通用框架、并发或新缓存。

**块与解析器**。Input 持有一次顺序游标，按绝对 Image 坐标从受限 reader 填满块，短填充、越界或异常沿原错误处理。PreparedResources.java:318 的 reader 锁释放后才允许同步调用发现器。各自取得容量严格限定在有效区间的 slice 只读视图，显式设字节序。各视图游标独立，不得写入、异步保存、作为结果引用或越过本次交付。所有使用者归还后再复用存储。各自维护必要的有限边界字节、已检查和未知范围、跳过位置、计数、候选及结果。以 ArtifactResolver.kt:586–661 为例，原步长 65536、最多前看 3 字节，须按签名起点恰好处理一次，保留可信包络跳过及损坏后续搜寻。若跨块延迟令判定或失败顺序改变则不适用。独立随机读取使用各自受限借用、游标和暂存，不能覆盖主块、推进主游标、触发嵌套派发或回灌主遍历。公共交付一次不代表每个字节只读取一次。

**提交与终结**。保留独立表、损坏、缺失、尝试顺序与双侧验证。每次填充和交付间检查取消，保留原检查点。局部格式损坏依旧局部处理。需要终止的读取错误、取消和 sink 停止按原阶段停止，未完成结果不发布，不在出错后切回独立路径重跑。原有报告硬失败抑制、已交付前缀、SourceEnd 清理屏障和 owner 责任不变。

**参考反查**。[JDK ByteBuffer](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/ByteBuffer.html#asReadOnlyBuffer()) 的只读视图共享底层字节，独立 position/limit，初始字节序为 BIG_ENDIAN，故需限界、显式设置顺序并约束使用期。[Commons IO TeeInputStream](https://commons.apache.org/proper/commons-io/apidocs/org/apache/commons/io/input/TeeInputStream.html) 的 skip 和 reset 可能让分支漏字节或重复字节。只复用 JDK 视图，不用流复制代理，发现器不控制公共游标。

**显式枚举负对照**。BtfProfileMain.java:65–73 先显式 prepare，再由 caller 单独提交 17 项 btf().extract。两次调用不具共享资格。历史 btf-profiler-20261228-195039/extract-final 的 phases.tsv、hotspots.tsv 与 report.txt 对应准备 589888128、提取 47517634、累计 637405762 bytes。固定准备量并假设整个提取交付消失，算术上界向上取至 7.46%；保留 5788519 bytes 表副本交付时，(47517634 − 5788519) / 637405762 约 6.55%。两者仅为历史两段逻辑读量的反事实条件界，不能推导 CLI 上界、物理 I/O、耗时或任何混合收益。当前没有必须启用的调用路径，禁止人为制造第二项需求。

作者自检：按实际 caller 先排除跨调用、跨阶段与单项路径，再看共享的反例。若 A 在某块根据包络跳转而 B 仍需该区间，或 A 的旁读失败可阻止 B 启动，则不得基于正常样本的共同前缀猜测兼容。启用证明须覆盖该组合所有允许的控制流及故障，不能依赖运行中发现不兼容后再切换。共享块的交付顺序固定，但各自的逻辑检查范围、故障顺序与提交责任仍须单独核对。

#### BTF 交付边界与可融合执行

Input 是职责边界，调用时点取决于入口。Image 内 BTF 发现仍在原 analysis 阶段按需执行，发现读取错误不提前到 preparation。显式枚举只生成旧合同的视图。后续对已借 Image 做发现，不修改公开资源列表。流式交付可边解析边验证，图中提交屏障只约束待定终态。

- Boot/Image 共用一次基础载荷和必要解压。ArtifactResolver.kt:586 的发现循环归 Input 编排，:1321 的 inspectBtfCandidate 属于格式定位。噪声继续，可信表按包络前进，坏候选仅在 provenEnvelopeEnd 成立时越过，否则从下一字节继续。分别保存源与 Image 坐标、转换、检查区间、未知范围和原因。:305 按物理顺序交付表与损坏记录，不能把只有损坏的输入报为缺表。保留既有计数、歧义、硬失败抑制及恢复，不新增生产额度。
- RAW_BTF 直读沿 BtfScanCoordinator.kt:752 在首次解析时校验，不能为了分层额外读头。ELF 共享必要目录，保留多节、目标与伴随范围判据。各入口沿用原对齐、字节序与目标检查。:330 的 Source 解析以 endSource 控制 allowPartialPrefix，RAW 直读为 false，BtfEvidenceProvider.kt:375 普通材料为 true。复用定位必须兼容入口策略及已检查范围，不把较弱校验结果升级为强结论。
- 普通 prepared Image 沿 ExtractionCoordinator.kt:328 → ArtifactResolver.kt:767、806 → copyTable → Memory。prepared 流借用资源，直读经 :771 交给同一 scanTable 的 Source 窗口。交付合同只要求稳定有界读取和来源信息。连续复制或窗口是读取策略，M3 保留原策略。后续若比较，须同入口核对随机补读、峰值 RSS、材料存活期、晚失败和完整输出。
- 发现与解析可以融合，不能首表即提交。流式 :926 在本次拥有的 lease 与 Image scratch 成功关闭后才发布待定 SourceEnd；显式借用不关闭 caller owner。验证失败、晚读失败、取消、sink 停止与清理失败按原协议收束。Input 不因无关坏记录丢弃可恢复值，Provider 结合解析器的局部事实及未知范围判断相关性，保留所有候选与冲突。
- 后续 BTF 优先对照 BtfIndex.kt:188 普通重复名定位与 :237 scanQueries 全部不同根名批量定位。先评估已有批量遍历纳入单次根名，复用 :201 findNamedIds 的损坏记录与恢复唯一性。查询决定目标，解析器提供匹配，Input 不预建全量类型索引。一次根名定位不代表只读一遍表。验证与查询合并遍历另行评估。


#### 决策示例与边界

|实际请求及输入|应执行|必须省去|
|---|---|---|
|纯 BTF 查询，只有 RAW_BTF 或 SYSFS_BTF_VMLINUX|检查对应目标、表与所需查询|Boot 解包、Image 构造、内嵌符号发现、FDT、Code|
|明确限 BTF，Boot/Image 含表或缺表|建立必要的 Image 范围，执行 BTF 发现；缺表保留该入口的 absent/not applicable 和逐项不可用|任何 Symbol 定位、无关解码、二次存在性扫描|
|纯 Symbol，Boot/Image，无 BTF 依赖|按需取得符号资源并保留所有独立表与缺失状态|Image 内 BTF 发现次数、类型索引构建次数均为 0|
|BTF 与符号混合，只有 BTF 来源|回答可用类型事实，保留符号请求的原无适用输入结论|为不存在的 Image 做符号准备、伪造符号缺表读取|
|全部来源齐备，仅指定一个设备树 view|选中该 view 的 RAW_FDT、VENDOR_BOOT、DTBO 或 ELF_DEVICE_TREES 等实际绑定及所需叠加链，保留子项选择与原顺序|未选根快照、内核解压、BTF、Symbol、Code、未引用的树组合和反向激活 Physical Layout|
|输入仅声明 ANDROID_BOOT，要求设备树|按已支持的来源及绑定合同返回未满足或原绑定错误|不能把 Android Boot 当作 VENDOR_BOOT，不凭字节猜未声明的格式，不额外引入新解析能力|
|查询字段名相同但允许多个来源或规则|保留每个可能贡献证据的模块及其隐含需求|不得因先获得 BTF 值而撤销已选 Code 或 Symbol|
|25 项混合 CLI|复用稳定输入，按实际查询和规则保留符号、类型及适用 Code 工作，缺 BTF 不影响独立符号结果|无需求的树、重复准备、重复来源打开和独立证据裁剪|

#### 可观察行为变化与资源责任

- **未选择**是规划结果，不构造假 Ready、假缺表、假 ProviderAttempt 或成功值。调用者查询始终保留。完全无适用根时，空选集作为合法规划结果沿原无匹配语义投影，仍按 KernelAnalyzer.java:520 优先拒绝缺失的必要 view 绑定。公开 Java 入口仍拒绝调用者传入空来源列表。声明、枚举值、ID、绑定引用和安全输出校验照常执行；未使用路径不做内容 I/O，其不可读或损坏不再导致整次失败。仍需访问的共享目录、头部或容器损坏按原错误上报。
- **已选择但缺失**必须保留已发生的尝试，包括一个根部分视图就绪而另一项缺失。按所需职责归属，避免把一个空准备结果广播给所有能力，也避免准备与执行重复报告。CLI 完整保留规范化 request 和输出序号，preparation 仅列实际尝试。对照中允许消失的只有已证明未选工作的记录及其衍生引用重编号，不允许丢失相关来源、诊断、独立证据或原有实际失败。旧路径若只因无关输入失败，新路径允许成功，须在兼容性说明逐例列出。
- **进度与清理**。保留 ExtractionExecution 原根身份和首次序号。未选根从待准备直接记为已处理且零分析步骤，无借用、无 owner、无虚构准备尝试，现有每根单位只结算一次。不要将空 slot 强转 Ready；按原序接管所有实际 Ready，包括取消后已返回者。分析分母仍仅按已排定步骤、合并和清理封口。CLI 只回收实际创建的快照。原错误优先级在实际工作内保持，关停期间先收束再释放。
- 本裁定改变有请求入口的失败可见性、准备尝试与可能的进度轨迹，即使无签名变动也属于行为兼容性变更。实施前需按既有版本政策审查发布说明和消费方影响；不在本轮更改版本或发布。底层 @InternalEngineApi 供同构建 CLI 静态调用，不作为面向第三方的新 SPI；若隔离消费或 API 门无法维持边界则停在设计，不在 CLI 复制规划器。

### 需求、执行顺序和失败

1. 同一次分析先沿原入口校验请求和绑定。KernelExtractors.java:381–385 的高层可变参数查询按 equals 去重保留首项，不将该行为扩展到其他入口。Core 从静态组装提供的声明中选出本次适用的扩展操作，沿现有图生成规范查询。保留调用者顺序和对象引用，隐藏查询只在完整查询相等时复用，另保留消费侧的具体来源与视图约束。限制在现有类型化关系内，按首次出现顺序展开至无新增，记录每一消费边，已展开项不重复展开。检测环只针对必须先完成的工作关系，不把同一事实的多个生产者或 BTF 递归类型当成环。固定装配引入的环属于内部错误，调用者非法请求沿原拒绝路径，不添加外部错误码。无匹配、无输入、缺表、冲突和损坏沿原报告机制处理，不能把部分证据变成空成功。
2. 保持现有调用的可观察次序。显式 prepared 先按原时点处理 externalCalls（包括零匹配和失败），再绑定原生工作与 borrow。普通工作按资源出现顺序、原模块相对次序处理；同一父视图与已选的同一子表按对象身份去重，独立 occurrence 不合并。跨来源沿现有执行器收束并按计划顺序归并。第一版保持阶段屏障，不引入动态任务调度、同源并发或新的进度计算规则。实际分析步骤数随选择结果变化，根单位仍按上文结算。
3. 由默认组装保留原批次位置，核心只遍历这些操作。树属性观测及其来源信息先供同视图物理布局使用；映射静态数据需要时，提交前批一次，按原 mergePlanned 读取依赖；提交剩余批次后，规则分析需要时再取其所需的已合并事实。保留原始尝试顺序、缺失与冲突。每个批次仅 record 一次，最后一次 merge 只投影 caller。禁止把每个 Provider 完成变成一次完整投影，减少既有投影需另证等价。原有纯 merge 不触发 I/O。
4. 规则所需符号由规则模块贡献已有查询，保留 ProviderSelection、地址空间与支持链。Code 不直接访问 Symbol 或其索引，Static Data 不直接访问类型解析器。PhysicalLayoutProvider.java:75、180 仅需所选属性观测及该 overlay 属性是否有精确来源字节。由树实现从同一次组合提取只读出处信息，随选定 view、属性和 occurrence 交付；缺失或经过转换保持原判据，非 overlay 保持原逻辑。删除对 OverlayComposer.Result/PropertyOrigin/PropertyKey 的直接依赖，不将所有树的合并值或外部汇总报告当作指定视图的观测。
5. 外部 ProviderCall 仍按原支持子集执行并扩回 planned，沿 recordExternal 参与中间归并。旧 supports(query,input) 不增加调用或强制改为纯元数据匹配，extract 异常、能力不符和重复报告分别保留 analysis.provider_failed、provider.report_capability_mismatch、analysis.duplicate_report。原 supports 异常不重分类。无新来源家族、无同类自动覆盖。

### 输入所有权与调用路径

```mermaid
flowchart TD
  A[Java 或 CLI 登记来源，无内容读取] --> B[Core 按请求展开需求并筛选]
  P[Provider 声明能力及操作] --> B
  Q[查询和规则] --> B
  R[Input 静态来源与资源关系] --> B
  B --> V{必要声明与绑定引用有效}
  V -->|否| X[沿原入口拒绝]
  V -->|是| W{是否有候选根}
  W -->|否| Z[保留请求，不建快照目录]
  W -->|是| C[CLI 对预选根快照，Java 沿用登记]
  C -->|确定需要| B1[Input 取得或复用共同上游]
  C -->|仅有条件需求| J
  E[无请求的显式枚举] --> D[完整既有发现并发布 Ready]
  B1 --> F[Input 按根和兼容范围取得资源]
  B1 -->|失败或取消| K
  J -->|先决事实满足且有待执行项| B1
  F -->|已确认缺失| N[复用缺失并保留尝试]
  N --> J
  F -->|首次需要| T[格式定位器]
  T -->|返回范围与状态| F
  D -->|后续显式单项，按该入口校验| F
  D -->|后续 analyzePrepared| V1[校验绑定并执行及核验 externalCalls]
  V1 -->|通过| F
  V1 -->|拒绝、失败或取消| X1[停止内置分析，保留调用者 owner]
  F -->|可用或部分可用，复用已确认结果| H[Core 绑定操作，Input 提供借用]
  H --> I[Provider 按需解析并批量回答查询]
  Z --> J[原账本归并]
  J -->|先决事实不满足| O[保留依赖终态，结算已排步骤一次]
  O --> J
  I -->|普通报告| J
  I -->|流式| S[独立验证与暂定记录]
  S --> L[关闭流内自有输入及布局暂存]
  L -->|成功| U[提交待定 SourceEnd 与终态]
  L -->|失败| Y[沿原协议处理清理失败]
  U --> K
  Y --> K
  J -->|无待执行项| K[归还借用并清理自有资源]
  C -->|失败或取消| K
  F -->|失败或取消| K
  D -->|失败或取消| K
  I -->|失败或取消| K
```

- 基础准备只构造未发布 owner、只读范围和基础视图。Input 按 Core 的资源需求调用定位器，在原阶段登记子视图。保持原有失败传播，缺表等原本是状态的结果仍是状态。发现成功并完成子视图登记后发布一次；中途出错先归还发现借用，再关未发布 owner。完整枚举不新增 Image 上的 BTF 扫表。显式 prepared 使用者不重开根，直读不先构造完整 owner。
- 去掉 Arm64Image.java:23 的 Object 索引。现有公开 EmbeddedKallsymsTable 继续返回 image、count、encoding、regions 和原读取语义。Input 持有格式解析器产生的不可变定位结果，由实际执行该发现的 owner 在私有、按 Image 身份定位的专属结果中持有，父项保留包括零张表时的状态和原因，子项按原物理序号指向同一定位结果。实现使用一个受限、类型化的 Symbol 资源附件（资源适配侧定义只读合同，解析类型只在格式实现内），不建立通用服务字典、全局弱表或第二份索引。子表原 parserMetadata 迁为引用同一结果的序号；保留 @InternalEngineApi 既有桥签名及行为，桥只做受控转接，内部读取不再依赖任意 Object。未发现与已发现但为空严格区分，后者不得触发 walkTokenStreaming 重扫。无该模块的基础构造不触碰其实现。具体持有关系为 PreparedResources 私有适配状态 → 按父 Image 身份的一次写入条目 → 定位器创建的只读结果。附件合同只在内部资源适配边界，基础读取路径不查询它，条目只在需要的发现阶段创建。索引和子表序号在发布前一一核对。原桥按同一序号投影原元数据，不在子表再复制结果。
- PreparedResources 拥有实际 lease 及 scratch，借用期与 reader 锁沿原规则。执行结束先收束所有使用者，再归还借用，释放专属状态后按既有逆序释放底层资源。只读定位元数据不持 reader 或活动句柄；关闭后公开描述字段保持原可见性，禁止新读取。取消先停止派发再收束，原实现的 cleanup 优先级、被抑制异常、重入及中断恢复不变。显式 prepared 仅还借用，CLI 关闭 owners 后清理快照，高层自有资源在返回前闭合。普通输入对象与外部 ProviderCall 的 caller 所有权不变。
- 保留既有 KernelExtractors.scan(request, new ProviderCall<>(KernelExtractors.btf(), image), sink) 和 KernelBtfConversions.scan(request, source, target, sink) 的能力差异。沿用原生产端和消费端独立验证及 token store、已交付前缀、sink 停止、晚读失败和终态，不以整份报告模拟流。CLI 的快照、绑定、偏移、报告投影及输出身份保持原入口归属。

### 迁移顺序与文件边界

M1 仓内仅写入本计划。M2 增量设计非作者 m2_critic 复核参考、Java 与 Android 调用方、空结果及终结，阻断 0，按已批准文件边界实施。以下各批开工前按原等级核对实际文件和对应门，M1、M2 已验收，M2b-1 至 M2b-3 已验收，M2b-4 已独立验收，ELF 专项已验收，设备树子视图已验收。

|批次及 owner|范围与退出条件|
|---|---|
|M1 混合 CLI 归因与通用输入审计|CliExecution.java、SnapshotSources.java、JdkSources.java、SourceReader.kt、PreparedResources.java、ReportWriter.java 为观察点。先利用已有数据，补测另批批准。分开请求、快照、基础容器、发现、各能力、合并、JSON、清理，记录锁等待、复制、读取、分配和 RSS。根 lease、镜像逻辑读取、快照与表复制、解压次数及字节、发现与复用、锁等待、峰值存活内存、owner 关闭分别记录。现有证据先行，重叠读取、同根并行收益待证。|
|M2 首个纵向边界，静态组装与基础 Image|KernelResources.java、KernelExtractors.java 留入口；EngineBridge.kt 将原 711–747 拆成基础构造与按需资源发现，由 Input 调用原格式定位器 locate，不改 parser 算法。Arm64Image.java、PreparedResources.java、PreparedResourcesAccess.java、EmbeddedKallsymsTable.java 与 EmbeddedKallsymsParser.kt 的 walkPrepared/walkTable 仅迁所有权与读取。ExtractionExecution.java:267 核对已登记视图与后取得视图的根归属；为每个载荷确认一次移交与逆序关闭。保留无请求完整准备与失败门，另证基础构造无 Symbol 调用。|
|M2b 来源登记与 Core 调度，先于各入口 I/O|AnalysisScope.kt、CodeRuleCoordinator.java、FactDependencyGraph.java 与 KernelAnalyzer.java 共同收敛到一次规范规划；KernelResources.java、KernelExtractors.java、EngineBridge.kt、ExtractionExecution.java 将高层来源登记和实际打开分离，Core 按操作需求与 Input 来源关系选根，保留显式枚举；CliExecution.java、RequestDocument.java、SnapshotSources.java 和 RequestCodec.java 以模板和实际绑定串联，ReportWriter.java 核对实际尝试与原始 ID。ElfVmlinuxResourceClassifier.kt、DirectResourceClassifier.kt 和 FdtResourceClassifier.kt 逐类验证范围。先核实 API、CLI 及失败兼容差异，入口分批实施。同根确定需求合并，条件资源随先决事实取得；不新增同根并发。|
|M2c 公开方法弃用，依赖 M2b|只标注 KernelResources.java 的目标方法并同步中英文指南、API 文档、样例与发布说明。校验 API 差异限于预期弃用元数据，旧编译消费者继续链接并能枚举及关闭，新 Java 调用点开启 -Xlint:deprecation 验证目标警告与高层迁移后无该警告，核对 Android 消费及保留路径。|
|M3 BTF 与 Symbol 双向隔离|KernelAnalyzer、KernelExtractors 和 EngineBridge 分离组装。Input 经 ArtifactResolver、ElfBtfLocator 和 DirectResourceClassifier 调用格式定位器，SymbolTextRecordSyntax 留格式侧。ExtractionCoordinator、BtfEvidenceProvider、BtfScanCoordinator 消费对应资源，保持 IOMEM、ELF 及既有流式边界。FactDependencyGraph 的空输入归属沿 M2b 同一关系投影。验证双向移除和替换。检验兼容范围的正、负发现复用及独立游标。|
|M4 其余责任迁移|分别处理 CodeRuleCoordinator 的规则需求、Static Data 的映射输入、PreparedDeviceTreeProvider 与 PhysicalLayoutProvider 的属性来源交接，每批只迁一类责任。保留前述事实边界及阶段顺序。|
|R-IMAGE-PASS 拟议对照|M1 只核对已有分阶段证据。资源复用稳定后，另批审查 Input、ArtifactResolver 与适用发现器的可观察读序，满足前置条件才可申请独立对照。启用须再批准，无可比组合即停止。|
|以后单独研究|同源并行、新增公开准备重载、Gradle 拆分、报告投影优化、BTF 批量根名与成员复用均不在上述结构批。内部符号搜索算法继续暂停。|

### 验收矩阵与评审

R-IMAGE-PASS 复审：非作者 provider_critic 与 provider_caller 只读审查拟议对照，阻断 0。按建议补齐未获批时独立执行、显式单项与综合入口分支及外部报告登记拒绝用例。仅研究设计通过，当前可启用组合为零，未批准对照或实施。

显式 prepared 负向门包括 externalCalls 已返回成功但 recordExternal 拒绝。断言维持原终态、不增加内置借用或读取、caller owner 仍归调用者。单项入口不额外执行 externalCalls。

R-IMAGE-PASS 启用门（均未运行）。负向对照覆盖跨阶段、未选、单项、条件未满足、目标或范围不同、前序根失败、绑定拒绝、externalCalls 失败或取消、压缩中、跳过及提前停止，要求不进入共享遍历且无提前读取。对适用组合逐对比较独立路径的跨块签名、短尾、噪声、可信包络、多表和缺表、旁读重叠、部分填充、晚读失败、各交付间取消、sink 停止和清理失败。核对回调不持锁、游标隔离、无视图逃逸、无回灌或重试、实际读取顺序与阶段、完整输出字节、证据和进度及清理次数。

计量分列公共主遍历块数和字节、逐发现器接收量与 CPU、边界处理和额外随机读取次数及字节、结果提交与清理时点。另列根与 scratch 读取、锁等待、分配、峰值保留和 RSS、临时磁盘、总 CPU 与 wall。按相同入口、输入和请求做独立与共享配对，Sony 25 项混合 CLI 仍为主判据。仅在语义门全过、实际减少公共重复交付、端到端有稳定收益且资源与专项无不可接受回退时考虑启用。无有效重叠、额外成本抵消、结果不稳定或无法归因时维持独立。不得以直读流或历史上界代替实测。

|目标|对照与否决条件|
|---|---|
|公共合同|比较旧发布基线与变更前工作树各自的 Java 可见签名、描述符、枚举和既有调用，区分既有差异与本次新增差异。用相同固定坐标的隔离 staging 分别验证旧编译 caller 链接和新编译调用、Java 17、Android API 31/R8 及资源打包；无新增 public SPI、依赖、JNI 或发布身份变化。|
|声明与调度|仅登记时验证零内容读取、零发现、零租约与无跨调用残留。用内部替身分别改变 Input 可提供的资源和 Provider 可接受的资源及绑定操作，Core 与 CLI 无需改路由，验证所选批次、未选零调用、隐含依赖去重与循环拒绝。另用原 caller 验证显式 prepare 仍同步返回原终态、资源及关闭责任。|
|按需准备（必过）|对上表每行同时检查调用结果及负向计数：未选根 open、snapshot、解压和未用发现均为 0；仅对有 BTF 需求且进入发现阶段的 Image 范围，每次调用执行一次兼容策略的发现并复用结果（含缺表），纯 Symbol、无请求显式枚举及无 BTF 实现时 Image 内 BTF 发现次数均为 0，无关坏源不影响结果，相关读取故障照常失败。加测仅 FDT 的多根输入、缺少 overlay、ELF 多节、混合有表/缺表、仅隐含依赖、全根跳过（临时目录不可用时也无需创建）、必要 view 缺绑定、Java 空来源拒绝、相同根复用、取消清理及显式无请求枚举。Java 高层和 CLI 分别验证，不能用直读流代验。|
|调用级复用|Sony 25 项按实际载荷核对，另用已确认压缩输入覆盖压缩分支。正常高层实际需要同一压缩根的单一载荷时，根 lease、必要解压、共享 scratch 创建各 1 次，每种必要且兼容发现 1 次，owner、scratch、lease 各关闭 1 次。CLI 每个选中 ID 的快照创建与删除另计。若快照后条件不成立且无独立上游需求，该根分析 lease、解压及专属取得均为 0。若另有独立需求使用同一压缩载荷，根租约、解压和 scratch 创建各 1 次，条件专属发现 0 次。正常完成核对各根与总单位，分母封口后不变。未压缩解压及解压 scratch 均 0。缺表确认一次且不建 BTF 索引，独立符号仍执行。|
|复用边界|覆盖同对象重复、同路径不同对象及 CLI ID、目标或验证策略不同、多表、部分损坏、先决事实不满足、后取得子项进度、失败不重试、取得中取消、移交竞态及清理故障。断言未完成不可复用、独立表不合并、显式清单稳定、无重复计票。|
|真实移除|先静态检查基础层及任一实现无其他实现依赖（含 helper、bridge、初始化），再用不含对侧实现及默认组装的源码集合独立编译内部组合，在不含被排除 class 的运行路径从 Boot 执行 BTF 报告和完整流，反向执行 Symbol。保留公共合同及所需通用验证器。单独统计发现调用为零、无隐式加载；仅禁用或零命中均不算物理隔离。默认发行物另验原公开入口。|
|变化隔离|在既有来源声明可表达的范围内增加一种容器适配，只改 Input 及其格式实现即可交付已有资源；新增公开 SourceKind 另审模型兼容。同类提取算法替换只改实现、静态绑定与测试。两项均不得改 Core 路由。|
|替换和依赖|内部测试组装替换同一类别实现不改 Core/Input/其他实现。缺项、重复、循环、同表多实现、不同来源冲突、外部追加及 producer 不同分别核对原适用合同；不得重复计票。隐藏项不增加输出。覆盖 Code 隐含符号、映射静态数据、同属性不同 view、overlay 转换、无输入和空准备。|
|资源与失败|比较完整枚举顺序、父子去重、两个独立表、无表与损坏、借用中 close、晚读取失败、sink 停止、取消与 cleanup 同时发生。核对首次失败阶段、进度、实际关闭次数、无泄漏和双侧布局验证。|
|主性能与功能|同一固定输入、构建身份和请求，在同入口按上述可观察差异白名单比较 25 项 CLI 完整输出、候选、来源、冲突及终态，5.15/5.10 可用 25/11 且各 8 符号只作辅助。另验 17 项普通、prepared 流、直读流与缺表。无 profiler 交替配对及同 JVM 分列，结合分阶段 CPU、交付字节、RSS、分配和临时占用。结构迁移不新增整镜像复制、原有工作之外的整表复制、重扫或初始化；不得用删能力换速度。|

作者反查：按 KernelSource 登记 → Input 提供可达资源 → Core 选取 → CLI 选中快照 → Input 发现 → 解析及提取 → 归账与终结核对。对照 Linux BTF 与 libbpf，复用格式判断但保留逐表局部证据；按上述三个 BTF 入口反查，不新增阶段。显式枚举、外部调用、纯 merge、取消和借用合同保持。待实施设计明确共享定位器的最小文件边界、不同入口复用的判据和内部 CLI 桥的可见性。未实施。

R-INPUT-REUSE 作者自检：沿 Java 同根多查询、CLI 多 ID、显式准备后再借用、直读流与取消移交核对，区分文件快照、解压暂存、表材料与发现记录。

R-INPUT-REUSE 复审：非作者 provider_critic 和 provider_caller 只读核对资源、调用者、进度和终结。按 R-INPUT-REUSE-01 将一次取得限定于实际需要，条件为假时增加两组验收：无其他需求按上表为零；同一压缩载荷另有独立需求时，根租约、解压和 scratch 创建仍各一次，仅条件专属发现为零。按 R-INPUT-REUSE-02 补齐无 owner 根及已排条件步骤结算、成功时各根和总单位核对及失败取消不补记。作者按原条件核对关闭，无其他设计阻断。未实施、未测量。

R-INPUT-BOUNDARY 复审：非作者 provider_caller 沿 Java、CLI、显式借用及流式提交核对，阻断 0，已澄清发现错误保持原分析阶段。provider_critic 核对四层职责、三类入口及 Linux/libbpf 对照，提出 R-INPUT-01：原验收误要求所有选中 Image 扫 BTF。按原关闭条件限定到确有 BTF 发现需求的范围，补纯符号反向计数和显式枚举、移除场景，作者逐项核对关闭。仅设计，实施及产品门 NOT_RUN。

R-PROVIDER-REVIEW（历史）：旧插件方向的两份只读意见仅作沿革，不覆盖本次裁定。

R-PROVIDER-MOD-REVIEW（上一版）：作者自检完成。非作者 mod_critic 只读核对静态组装、参考取舍、模块隔离、兼容与终结，阻断 0。mod_caller 沿 Java、CLI、显式 prepared 和流式入口阅读源码，阻断 0。已按原入口核实并澄清根身份、首次索引及重复查询处理。旧审查结论仅适用于当时的模块边界。未授权实施，本次模块化的构建、性能、消费者、发布及设备门均 NOT_RUN。

R-PREPARE-DEMAND 自检（上一版）：原入口先 prepare 后取得图、CLI 先复制全部来源、空 slot 直接视作 Ready，均已纳入迁移。对照强依赖与顺序关系及作用域复用，排除反向激活、重复规划和预扫。已选与未选的兼容差异需单独验收。

R-PREPARE-DEMAND-REVIEW（上一版）：非作者 mod_critic 只读核对需求闭包、失败与进度、参考对照及验收边界，阻断 0。mod_caller 沿 Java、CLI、view 重绑与归还路径复审，阻断 0。已补齐空选集不建临时目录、仅按选中 ID 准备及必要绑定校验优先级。可进入设计批准阶段。未实施，产品与性能验证均 NOT_RUN。

R-SOURCE-DECL 自检：沿 KernelSource → extractOwned、CLI 声明 → 快照 → 绑定、显式 prepare → Ready → 归还三路核对。登记无资源，Core 在调用内派发，已选工作的取消、失败与终结沿用上文。非作者 mod_critic 与 mod_caller 分别只读复核架构及真实调用，阻断 0。已明确只为选中根取得所需范围。

R-PREPARE-DEPRECATE 自检：核对公开终态及元数据、树视图消费者，区分查询迁移和无等价替代的保留场景。非作者 mod_critic、mod_caller 只读复审阻断 0，核对 ImageQueries.inspectType 与 DeviceTreeScanSmoke.select 仍需保留显式资源选择。可进入设计批准阶段，未实施，产品验证 NOT_RUN。

R-PROVIDER 交接核对（上一版）：保留同步和异步共用入口、空选集绑定检查与 M2b → M2c 时点。下文历史批次授权不启动本轮实施。

## R-BTF-P0-P2 · 原版本总对照、直读入口与准备读取归因（历史，暂停）

用户经性能评审会话交接要求开始 P0/P1/P2，取代先前“仅接收不执行”；本轮仅诊断与已有入口比较，不进入 P3–P7 产品优化，不修改公共合同，不 commit/push。唯一 writer 为本会话，工作树 codex/jdk-input-main-integration；开始时无本树构建/测量进程，已记录原脏文件哈希。M 级测试工具批，仅允许本计划、test-only BtfEntryProbe 和 BtfEntryParityTest；产品 JAR、生产代码与既有 profiler 保持。后者只对照已有入口的完整有效/缺表/损坏记录与读取失败、取消和关闭，不修改旧断言。持久证据目录 `~/.codex/builds/KernelSymbolExtractor/evidence/btf-p0-p2-20261228-220332`。

P0 身份：旧输入集成验收 JAR 72556563… 与 C/after-artifacts.json 及最初 BTF 配对 identity.json 相同，封存为 head-engine.jar；当前 ASCII Proof cd7ec0eb… 封存为 ascii-engine.jar。原提交 13b4413 到 5cb5a39 的生产文件差异另核对；不将 JAR 自带 sourceCommit=null 冒充可签名溯源。相同 Sony 输入和请求，CLI 25 项、普通报告 17 项、prepared 完整流和现成直接流两版本各六对 AB/BA，预热排除。默认堆、不强制 GC，正式耗时/RSS/CPU/临时量不挂 profiler；分阶段、分配、读取与同 JVM 重复调用另外诊断。

P1 只对照现有 KernelResources.prepare→btf.scan 与 KernelBtfConversions.scan；两者均完整写出记录并经过原协议验证，保留原始来源信息，只在明确核对元数据差异之后比较公共事实/布局/终态。直读流不代替普通报告或 CLI 综合查询。新测试 caller 复用既有 17 项 request，所有 owner 在 finally/try-with-resources 中关闭；不使用空 sink，不缓存跨调用 BtfIndex。读取计数诊断使用原 profiler，P2 使用只读 JDI 调试现有字节码和既有 PrepareTrace agent，不改产品文件；调试运行不计性能。先精确归因根源交付，再记录候选/验证调用计数，未知逻辑访问/缓存命中不从字节交付反推。

参考与反向核对：OpenJDK JMH 的 Forking/PerInvokeSetup 示例说明独立进程避免 profile 混合及复用状态污染；本批不新增 JMH 依赖，复用现有新 JVM AB/BA 与 JFR。进程外预热不是新 JVM 的 JIT 预热，同 JVM 复用 prepared owner单列。计时含完整输出、独立验证与清理；分阶段工具的 thread allocation 不等于全进程 RSS。P2 遵循现有 source owner、read failure 和候选覆盖，不通过跳过候选或扩大缓存制造结果。

## R-BTF-ASCII-PROOF · 复用顺序名称检查结论

用户批准仅实施第一批：顺序字符串检查完整且无损坏、所有字节均为 ASCII 时，名称边界检查保留 offset 范围检查，复用已有检查结论，省去再次读取首字节。第二批查询恢复范围保持暂停，不迁 #2/#3，不扩大 16×16KiB 窗口缓存，不改变完整输出、损坏记录、两侧独立验证或生产额度。当前批为 M 级私有实现，范围仅 BtfIndex、对应 parser 测试和本计划；原工作树改动保留，不 commit/push。

设计与自检：ASCII 结论只在原顺序检查正常完成且 faults 为空后发布，检查过程中是局部累计值；读取异常、取消、未终止字符串和非 ASCII 保持原路径。仅增加一个表内布尔结论，无字符串副本、位图或新缓存；保留原 UTF-8 检查、检查点、诊断优先级和损坏区间。原始输入稳定性仍遵循既有借用合同。每次实际读取继续传播原 typed failure；减少读取不意味着承诺触发原本某个冗余读取序号上的注入故障。生产与消费侧的完整布局验证保持各自独立。

参考双向对照沿用本轮已核对的 [BTF 编码](https://docs.kernel.org/bpf/btf.html#string-encoding) 与 [libbpf btf.c](https://github.com/libbpf/libbpf/blob/master/src/btf.c)：名称使用偏移引用、结构解析与具体查询分离；libbpf 的基本合法性检查与 resolve_size 职责不同。这里复用现有字节扫描结论，不照搬 C 连续内存、全类型验证或新增 native 依赖；ASCII 是本次输入已检查的性质，不是 BTF 格式或 Sony 家族假设。收益定位为消除 name boundary 随机补页，不减少既有损坏观察范围。

验证：新增跨超过 16 个窗口的 ASCII 引用计数，覆盖类型与成员引用；保留 Unicode code-point/suffix/continuation、越界、坏 UTF-8、未终止尾部、诊断名称和取消测试。新增顺序检查中后段读取失败传播验证；选择受影响查询、容器恢复与完整布局/晚失败测试，不重跑输入缓冲和整数 reader 的未受影响门。同批 Sony 5.10（缺表负对照）/5.15、17 请求，两个冻结 JAR、相同 JDK17 与默认堆：四场景各六对 AB/BA、各版本一次预热排除；profiler extract/scan 各三对交替次序，读取计数/交付字节与 JFR 采样分配分别汇总。完整输出逐字节比较，另运行原有两侧 observer，保留原始日志、输出、JFR、XML 与产物身份于 `~/.codex/builds/KernelSymbolExtractor/evidence/btf-ascii-proof-20261228-213506`。基线 JAR 为 `8df8e518bef52535344c7816107c597cb41e0a7aa96898d78ba80e2a21ae1ecd`。

R-BTF-ASCII-PROOF-边界纠正：用户要求头尾损坏仍可提取，已记录为后续恢复入口核查；本批不增加头尾完好门槛，不改旧恢复语义。用户质疑独立查询校验/判定阶段：确认不新增阶段，读取时检查、提取时累计、结束时形成原报告；第二批仍未授权实施。

R-BTF-ASCII-PROOF-完成：产品改动仅 BtfIndex，一个表内布尔结论在完整检查后设置；新建带 recordFaults 的索引保留该结论。名称范围检查仍先执行，非 ASCII/坏尾部不走快路径。新增测试放在既有 BtfNameBoundaryTest：40 个字符串窗口、256 个结构同时覆盖类型名和成员名，ASCII 解析最多 44 次读取，非 ASCII 对照读取超过其三倍，256 个大小/偏移结果一致；大小端及 strict/partial 均覆盖。另验证 ASCII 偏移越界、首故障区间/诊断名和顺序检查中段 typed read failure。

受影响测试共 32 通过、0 失败/错误/跳过（名称边界类 6，provider 12，scan 8，container 6）；包含 Unicode/合法后缀/坏编码/未终止尾部/取消、无关坏字符串恢复、同名损坏唯一性、完整布局冲突与晚读取失败。没有放宽断言，没有重跑 reader 整数/缓冲等未受影响门。产物仅 BtfIndex 类族变化，after JAR `cd7ec0eb27a68dd6c5441033d21f295d18b86495176f5646d3a7b732c97373bb`；其余原有脏文件哈希未变。作者检查确认只跳过已检查字节的再次读取，不增加输入条件或状态机，损坏范围/完整输出/双侧布局验证均保持。

同批 Sony 两镜像与请求指纹复核通过；无 profiler 四场景各 6 对 AB/BA，48 次正式运行和 8 次预热排除。每对完整输出逐字节一致，也与既有 oracle 一致。下面是本轮配对中位数，不拼接此前批次绝对值：

| 场景 | wall 秒 before→after | 峰值 RSS MiB before→after |
| --- | --- | --- |
| Sony 5.10 CLI | 1.140→1.190 | 211.84→209.53 |
| Sony 5.15 CLI | 1.555→1.520 | 264.92→266.19 |
| Sony 5.10 缺表流 | 0.835→0.835 | 148.42→151.23 |
| Sony 5.15 完整流 | 1.260→1.240 | 180.45→181.65 |

Sony 5.15 完整流 wall 六对为三快三慢（before 1.23–1.29s、after 1.21–1.38s），CLI 四快两慢；不能宣称稳定端到端提速或 RSS 下降。5.10 CLI wall 增加 4.39%，缺表流 RSS 增加 2.80MiB，如实保留；该输入不执行 BTF 字符串检查，不能将其变化归因于本批快路径，也不通过强制 GC/生产堆参数调整消除表面差异。

Profiler 两输入 × extract/scan × 两版本 × 三轮，共 24 个新 JVM；全阶段 completed=true，无 DataLoss/SystemGC/环境参数事件，默认堆。读取是阶段根源接口次数/交付字节，不等于物理磁盘 IO；分配是 JFR 采样权重，不是存活堆：

| 场景 | 阶段读取次数 before→after | 阶段交付 bytes before→after | 阶段分配采样 MiB 中位数 before→after |
| --- | --- | --- | --- |
| Sony 5.10 普通提取 | 717→717 | 46,857,066→46,857,066 | 4.62→3.14 |
| Sony 5.10 缺表流 | 717→717 | 46,857,066→46,857,066 | 4.60→4.61 |
| Sony 5.15 普通提取 | 653→653 | 47,517,634→47,517,634 | 35.33→35.68 |
| Sony 5.15 完整流 | 11,219→1,870 | 214,906,512→61,743,913 | 39.12→37.64 |

三轮 Sony 5.15 完整流均少 9,349 次读取（83.33%）、153,162,599 交付 bytes（71.27%），与前轮名称边界补页分类吻合；分配采样前 38.94–39.88MiB、后 33.78–37.70MiB。带 profiler 的 scan-and-output 阶段中位数 0.3077→0.2461s，仅作定位证据，不替代无 profiler 总耗时。5.10 不执行本批路径，其分配采样差异不计收益；5.15 普通提取使用内存 reader，根源读取不变。

输出与独立性：5.15 完整流保持 1,874 条/330,528 bytes/SHA256 `57969225424743a34e6f1918f75a489a85848784a7f706dcc6543bf922b7fa3f`；17 项 VALUE，完整 CLI 报告逐字节一致。两输入两版本各跑一次原 observer，5.15 producer/validator 独立各 create=1/write=1834/read=0/delete=1，两份文件各 47,825 bytes，完整内容一致；此输入没有重复 layout 候选，read=0 不能冒充比较覆盖，完整比较由本轮 duplicateLayoutsCompareFullTreeAndReportConflict 验证。5.10 各自零 token、17 Unavailable、BTF_ABSENT/NOT_APPLICABLE。所有临时目录终结后为空；CLI 临时占用保持 48,246,784/47,517,696 bytes，流式两份 token 实际共存 95,650 bytes，采样可能漏峰，不误报临时磁盘减少。

证据：tests.json 与 new-xml/affected-xml、jar-identity.json、paired/identity.json/runs.jsonl、paired-summary.json、profile-runs.jsonl、profile-summary.json、profile-validation.json、independent-validation.json 及全部原始输出/JFR 在本节证据目录。第二批、头尾损坏恢复语义均未实施；未 commit/push。

## R-BTF-BUFFER-REUSE · 顺序扫描与窗口存储分批复用

用户批准先顺序扫描、后内部窗口，取代目前暂停的 prepared 流水线作为下一执行批。两批均 M 级私有实现，不改公共输入合同、不迁 #2／#3、不改变独立验证、完整输出或生产额度，不 commit/push。当前工作树已有改动保留；基线 JAR 2954beb930cfd8106d08614dd79ce33188d3596ed1c3f85f05e39ef7040ad713 已归档到持久证据 `~/.codex/builds/KernelSymbolExtractor/evidence/btf-buffer-reuse-20261228/baseline-engine.jar`。

第一批仅 ArtifactResolver 两条 BTF 发现循环：每次调用持有一个最大 65539 bytes 的扫描缓冲，clear/limit→现有 readInto→确认填满→flip→原检查循环。步长、三个重叠字节、候选次序、可信损坏包络跳过、取消和 typed read fault 均不变；扫描缓冲不逃逸，候选检查仍单独读取，不能覆盖扫描缓冲。第二批第一批门通过后才改 BtfByteReader.Source：仍 16 个 16 KiB LRU 窗口，复用窗口对象和存储；一个延迟分配的暂存块保证部分写入后失败不破坏旧缓存，成功后交换旧窗口存储供下次补读。小输入容量不超过源大小；最多 17 块（272 KiB）私有存储，16 块有效缓存仍为 256 KiB。不将新增暂存块隐瞒为零保留成本；它与 reader 同生命周期，不共享到公开 readFully 返回值、报告或其它调用。

参考与反查：直接复用 JDK [FileChannel positional read](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/channels/FileChannel.html) 的 caller-owned destination 和 [ByteBuffer](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/ByteBuffer.html) 的 clear/limit/flip，不引入池或第三方库。项目 SourceReader／CallBorrow／BoundedReader 已有 readInto 和错误分类，无新适配层。JDK 共享 view 不隔离写入，因此内部缓存不能通过公开只读 view 逃逸；读取暂存后再交换避免损坏旧窗口。readInto 默认实现仍可能经 readFully 分配，本批只保证支持直接填充的路径获益，不改变 fallback 合同。

验证预登记：第一批新增跨 64 KiB 签名／末尾短块／相同存储身份／部分填充失败／短填充／拒绝及中断用例，选择受影响容器恢复、来源顺序、硬失败及 prepared failure 测试；第二批保留原失败换页不淘汰旧缓存断言，新增完整缓存淘汰、部分写入失败重试、尾页再复用、大小端和大偏移计数，选受影响 reader/parser/流式验证测试，不重复第一批未受影响门。每批归档 JAR，记录差异仅预定类。Sony 5.10/5.15 相同输入和 17 请求：三版本（baseline、顺序缓冲、窗口复用）每场景六组三版本排列轮换，CLI/完整流四场景；另每场景每版本预热一次排除。无 profiler wall/峰值 RSS 与带 JFR 分配／根源读取计数分开；profiler extract/scan 两种入口、两份输入、各版本三轮。完整输出逐字节核对，独立 producer/validator observer 对三版本两输入各运行一次；故障及重复候选的完整比较由受影响定向测试保留。读取次数预期不减少，主要验证数组分配下降，不能用累计分配代替 retained heap 或 RSS。

```mermaid
flowchart LR
  S[顺序扫描私有缓冲] --> F[readInto 填满后检查]
  F --> D[原候选发现及损坏恢复]
  D --> P[原解析与两侧独立验证]
  W[窗口未命中] --> T[私有暂存块 readInto]
  T -->|失败| X[传播原失败 旧窗口保持]
  T -->|成功| C[交换窗口存储 旧块成为暂存]
  C --> P
  P --> O[完整输出]
```

R-BTF-BUFFER-REUSE-GATE：第一批 19 个不同测试通过，0 失败／错误；一个外部多表 fixture 用例最初因环境变量缺失跳过，随后找到原始 `btf-multi-001` 并在第二批补跑通过。第二批 31 个不同测试通过，0 失败／错误／跳过，两批最终共 50 个不同测试通过，无未关闭跳过。新计数证明扫描与转换的四次读取（含 7-byte 尾块）只使用一份数组；窗口 132 次补读只使用 17 份数组，部分写入和短填充失败后原 16 个窗口保持有效，重试不增加存储。64 KiB 边界两侧签名、大小端、跨页整数、损坏恢复、硬失败、来源顺序、读取失败／拒绝／中断、关闭和输出完整性均有受影响用例覆盖。仅强化了新短填充测试的 typed failure 断言，没有放宽旧断言；没有重跑不受影响的旧门。

产物归属：第一批 class 差异仅 ArtifactResolver 类族，JAR `f71457c34cd6bfc8c10c1667af8f1cf8cf1a51e55d52a52a1f3f973fdda11db8`；第二批相对第一批仅 BtfByteReader 类族，JAR `8df8e518bef52535344c7816107c597cb41e0a7aa96898d78ba80e2a21ae1ecd`。独立协议与 token store class 不变。起始仓内 JAR 曾因构建环境不同而不匹配旧指纹，未拿它当基线：先核对源码哈希，再用原 JDK21 构建恢复 2954beb9… 后归档；性能运行统一 JDK17.0.21.1。

Sony 无 profiler 配对完成：每场景六组三版本排列，共 72 次正式运行和 12 次预热排除，所有完整输出逐字节一致；默认堆、无强制 GC、无额外生产参数。下面均为本轮六次中位数，不与过去不同环境时段的绝对值拼接。

| 场景 | wall 秒：基线→顺序缓冲→窗口复用 | 峰值 RSS MiB：基线→顺序缓冲→窗口复用 | 最终 RSS 下降配对数 |
| --- | --- | --- | --- |
| Sony 5.10 CLI | 1.160→1.190→1.155 | 313.29→259.87→271.80 | 5/6 |
| Sony 5.15 CLI | 1.560→1.590→1.565 | 357.61→322.74→315.82 | 6/6 |
| Sony 5.10 缺表流 | 0.830→0.845→0.850 | 168.62→149.32→150.23 | 6/6 |
| Sony 5.15 完整流 | 1.245→1.245→1.230 | 234.05→227.41→191.79 | 6/6 |

耗时范围见 paired-summary.json；最终相对基线四场景中位数变化 -0.43%、+0.32%、+2.41%、-1.20%，不能声称稳定整体提速。尤其 5.10 缺表流略慢，六对为 2 快／1 平／3 慢，照录，不通过强制 GC 或堆参数掩盖。5.10 不存在 BTF 窗口解析、普通提取仍是 Memory reader，第二批这些场景的差异不能归因为窗口复用收益。CLI 临时磁盘各版保持 48,246,784／47,517,696 bytes；缺表流零临时文件；5.15 完整流采样存在漏峰，独立 observer 确认三个版本均为两份不同 token 文件，各 47,825 bytes，共存 95,650 bytes，内容哈希一致，全部正常清理。

Profiler 采用同一 test-only caller、相同 17 请求、三版本两输入 extract/scan 各三轮，合计 36 个新 JVM。所有完整输出一致、各阶段 completed=true、无 DataLoss／强制 GC／路径参数事件；原始 JFR、NMT、phases.tsv、hotspots.tsv 在 profiles/ 下。分配为 JFR 采样权重，以下只比较提取／扫描阶段，不将准备与输出阶段混入；读取为根源接口调用与交付字节，不代表物理磁盘 IO。

| 场景 | 分配采样 MiB 中位数：基线→顺序缓冲→窗口复用 | 每版完全相同的阶段读取次数／字节 |
| --- | --- | --- |
| Sony 5.10 普通提取 | 48.99→3.22→4.49 | 717／46,857,066 |
| Sony 5.10 缺表流 | 48.93→4.55→4.65 | 717／46,857,066 |
| Sony 5.15 普通提取 | 74.22→37.70→35.28 | 653／47,517,634 |
| Sony 5.15 完整流 | 243.41→204.09→37.64 | 11,219／214,906,512 |

Sony 5.15 完整流分配采样下降 84.54%、峰值 RSS 中位数下降 18.06%；普通提取下降 52.46%／CLI RSS 下降 11.69%。读取量没有减少，kallsyms 准备阶段没有优化；5.10 和普通提取在第二批的微小分配差异视为采样／JVM 行为波动。每个输入每版本的独立 observer 另跑一次：5.15 producer/validator 分别 create=1、write=1834、read=0、delete=1；5.10 各自无 token 创建或写入、close/delete hook=1。真实 5.15 每个 layout 只有一个候选，未触发重复候选读取比较；duplicateLayoutsCompareFullTreeAndReportConflict 等受影响用例验证完整比较，不把 observer read=0 当作比较覆盖。

证据索引：scan-buffer-gate.json、window-gate.json、final-tests.json、paired-identity.json、paired-summary.json、paired-deltas.json、profile-summary.json、profile-validation.json、independent-validation.json 及对应 XML／原始输出均在本轮持久目录。作者复核确认缓冲只在本次扫描／reader 内持有，报告不引用可变缓存；readFully 对外返回值未改，旧缓存直到补读全部成功才替换，失败清理和两侧独立验证均保持。未迁入 prepared 流水线、#2 或 #3，未 commit/push。

## R-BTF-PROFILER · 先测内存构成

用户追加要求提供可亲自运行 profiler 的单元测试入口。本小批为 M 级测试工具补充：新增普通 JUnit `BtfProfilingTest`，分别运行 prepared 普通提取与完整流，复用已有 17 项请求，不启动内置 JFR/NMT，不增加产品开关或新 Gradle 管线。采用已有外部镜像测试的 JUnit assumption 与资源终结方式：仅未配置 `KSE_BTF_PROFILE_INPUT` 时跳过；配置后输入无效、准备失败或输出不完整均失败。每项测试独立准备并关闭 owner，输出完整写入 JUnit 临时目录；完整流核对既有 Sony 5.15 的 1874 条／330528 bytes／SHA256，普通报告核对 17 项 VALUE 且 complete。仅运行新测试类；现有自动录制工具保留，流水线产品改动继续暂停。

JUnit 入口验证：仅运行 `:engine:test --tests '*BtfProfilingTest'`，2 通过、0 失败／错误／跳过，完整输出摘要断言通过，产品 JAR 仍为 2954beb9…。首次编译漏声明 close 的 IOException，修正测试方法声明后通过，未修改断言。XML 与运行日志保存在本轮持久证据目录 `btf-profiler-20261228-195039/junit-entry`。IDE 以 JUnit runner 选择 `extractPreparedBtf` 或 `scanPreparedBtf`，环境变量配置 `KSE_BTF_PROFILE_INPUT` 即可；不需要 NMT 参数或原来的自动录制 JavaExec task。JUnit setup/teardown 含准备与关闭，完整输出包含在测试负载内，临时输出由 JUnit 自动清理。

用户要求先加 profiler，暂停尚未开始的 prepared 流水线产品改动；已批准流水线目标保留，后续依据诊断证据推进。本批为 M 级测试工具，生产源码／JAR保持同名查询批次 2954beb930cfd8106d08614dd79ce33188d3596ed1c3f85f05e39ef7040ad713，不迁 #2／#3，不加公共依赖或生产额度，不 commit/push。

范围仅 test Java profiler 与 engine Gradle opt-in JavaExec 入口及本计划。复用 JDK17 的 JFR、MemoryMXBean、BufferPoolMXBean 和 Native Memory Tracking summary；不引入 agent／外部依赖，不强制 GC，不调整生产堆参数。记录 prepare、extract 或 scan-and-output、output、close 阶段；JFR 采样 CPU／对象分配和自然 GC 堆摘要，阶段快照记录已用／已提交堆、非堆、直接／映射缓冲及可用时的 ps RSS。RSS、NMT committed、GC 后 heap-used 与分配采样权重分别陈述，不能相互替代。JFR/NMT 会扰动运行，诊断不能冒充之前无 profiler 的性能配对。

输入读取量由只用于测试的原始源委托记录成功／部分实际传输字节，不计内部同字节计算访问；若准备后使用解压 scratch，该计数不覆盖 scratch 重读，不冒称全部 I/O。关闭 JFR 环境变量、系统属性、启动参数、文件读写路径等事件；输出只记录输入指纹／大小，不记录输入路径或内容。使用此前相同 17 个 BTF 请求和 Sony 5.15，普通提取／完整流各独立新 JVM，保留完整报告／records、JFR、NMT 和阶段摘要到持久外部证据目录。工具运行自身验证完整输出、正常终态和资源关闭，不重跑未改产品的旧测试。

参考与反查：采用 JDK 自带 JFR/NMT 的现有诊断分工；分配采样用于定位热点，MXBean/NMT用于区分内存口径，不能拿采样估计当精确逐对象分配或把 NMT 当 RSS。复用项目已有 test-only ProfileMain/Gradle 组织方式；不增加生产诊断开关、不发布 profiler 类。依据 [Recording API](https://docs.oracle.com/en/java/javase/17/docs/api/jdk.jfr/jdk/jfr/Recording.html)、[NMT 边界](https://docs.oracle.com/en/java/javase/17/vm/native-memory-tracking.html) 和 [OpenJDK 17 事件定义](https://github.com/openjdk/jdk17u/blob/master/src/hotspot/share/jfr/metadata/metadata.xml)；直接复用 JDK 组件，不复制外部实现。NMT 不覆盖所有非 JVM 原生分配，不能拿它拼出精确 RSS 归因。

入口为 `:engine:profileBtf`，只编译测试工具并运行指定 caller，不依赖 `test` task。保持与被诊断产物相同的构建 JDK；需要另选运行 JDK 时使用 `kse.btfProfileJava`，不能通过更换编译器混入字节码差异。

```sh
./gradlew :engine:profileBtf \
  -Pkse.btfProfileMode=extract \
  -Pkse.btfProfileInput=/absolute/path/to/boot.img \
  -Pkse.btfProfileOutput=/absolute/path/to/new-evidence-directory \
  --no-configuration-cache
```

`scan` 模式使用另一新目录；可选 `-Pkse.btfProfileJava=/absolute/path/to/jdk/bin/java`。JDK 必须提供 JFR 和 HotSpot NMT；RSS 使用 `/bin/ps`，不可用时记为 -1，不冒充零。输出 `profile.jfr`、`hotspots.tsv`、`phases.tsv`、分阶段 `nmt-*.txt`、输入指纹及完整报告／records。阶段 RSS 是离散快照，不是进程峰值；统计文件生成发生在录制停止之后，不能用整个工具进程的最大 RSS 代替提取阶段内存。JFR 文件可直接由支持 JFR 的分析器打开。

R-BTF-PROFILER-GATE：Sony 5.15 相同 17 请求，普通提取和完整流在独立新 JVM 完成；构建 JDK21、运行 JDK17.0.21.1，默认堆，无强制 GC。正式证据位于 `~/.codex/builds/KernelSymbolExtractor/evidence/btf-profiler-20261228-195039/{extract-final,scan-final}`，验证清单为同目录 `validation.json`。主 JAR SHA256 与上一批完全一致（2954beb9…），profiler 类未进入发布 JAR。两项诊断实际运行通过，17 项普通结果均 VALUE／complete=true；完整流 1874 条、330528 bytes，与上一批完整输出逐字节一致。两个 scratch 目录最终为空；两侧独立校验实现和产物字节未变，本批未重复运行旧测试或声称重跑独立 observer。

| 正式诊断阶段 | 阶段 wall（ms） | 阶段末 heap-used（MiB） | 阶段末 RSS（MiB） | 累计分配采样估计（MiB） | 根源累计交付（MiB） |
| --- | --- | --- | --- | --- | --- |
| 普通 caller：准备 | 931.10 | 36.01 | 222.08 | 79.25 | 562.56 |
| 普通 caller：BTF 提取 | 206.00 | 41.38 | 228.03 | 74.33 | 45.32 |
| 普通 caller：报告输出 | 12.56 | 41.38 | 228.64 | 8.14 | 0 |
| 完整流 caller：准备 | 993.19 | 36.02 | 222.80 | 80.75 | 562.56 |
| 完整流 caller：扫描与输出 | 258.69 | 36.03 | 329.12 | 243.38 | 204.95 |

本次仅各一条正式诊断录制，用于定位而非性能配对或稳定回退结论。表中交付量是源计数器的实际字节量，可能命中 OS 页缓存，不代表物理磁盘读取。输入为未压缩 ARM64 image slice，本次两阶段 root 计数能够覆盖该源读取；泛化到压缩输入时不覆盖解压 scratch。源计数包含重读，准备固定 9003 次、589888128 bytes；提取 653 次、47517634 bytes；完整流 11219 次、214906512 bytes。

首轮发现：实际 BTF 为 5788519 bytes（5.52 MiB）。普通提取整表分配栈 `copyTable` 约 5.52 MiB，仅占部分开销；表发现中的 `JdkSources.readFully` 字节数组采样约 37.82 MiB。完整流相同入口字节数组采样约 179.97 MiB；沿完整采样栈分类，窗口补充读相关分配权重共约 173.01 MiB（含 buffer 包装），发现扫描相关约 35.98 MiB。准备热点在 `EmbeddedKallsymsParser.visitNames`、地址 Long 装箱和 `IndexedImageBytes`。不能因为窗口保留仅约 256 KiB，就忽略反复 miss 后重新分配数组的累计成本；prepared 流水线仍需验证这项成本，不应直接把单次整表复制替换成大量重复窗口读取后宣称整体优化。

自然 GC 证据：普通提取阶段 GC 后 heap-used 为 25.38 MiB；完整流阶段最后一次自然 GC 为 195.98→20.03 MiB。支持大量短命对象的判断，不能当作精确 retained heap 或泄漏排除证明。默认 JVM heap committed 为 2080 MiB、实际 RSS 远小于该值，NMT 另含 GC、线程、代码、JFR 等提交内存；这些口径不可直接相加解释 RSS。生产堆参数没有调整。

沿革／自检：初次构建有 Gradle Kotlin 名称冲突，修正后运行成功；增加可选 runtime executable 时使用 setter 修正 DSL 编译错误，未修改产品或断言。初次工具试跑使用 JDK17 编译导致产物变化，已恢复原 JDK21 编译并核对主 JAR 完全一致。默认 profile.jfc 的 SystemProcess 会记录进程参数，试跑的两份 JFR 已删除；正式工具从空 Recording 显式开启所需事件，最终事件清单确认无系统进程／环境／参数／文件路径事件、无 DataLoss，所有阶段 completed=true。试跑数据不用于正式表格。流水线产品改动仍暂停，后续以本记录定位的复制、窗口补充读与准备热点为依据。

## R-BTF-NAME-REUSE · 同名查询定位复用

用户批准最小方案，本批 M 级，只共享名称定位，保留各入口现有求值与恢复语义。不迁 #2 的 BtfCandidateStore／落盘／OrderedRecords，不迁 #3；不改输入、公开 API、独立验证和 token store，不增加生产额度，不 commit/push。基线为已完成单表索引批次的原始 JAR 91fe957721b13e31c35c92ffb838339372c71c86ddc93776a5b83eb5d63b0c91，原产物归档至 ~/.codex/builds/KernelSymbolExtractor/evidence/btf-name-reuse-20261228-191923/before-engine.jar；保全已有未提交改动。

范围：BtfIndex 抽取 scanQueries 的名称分组／匹配，普通查询只准备重复定位名称；BtfEvidenceProvider 在硬失败抑制之后、逐查询之前接入；BtfScanCoordinator 仅在损坏恢复分支准备同样的名称集合。BtfScanMetrics 只增加观察计数；测试证明扫描减少与完整语义。只需一份每表 name→有序 type ID 列表，构建后内部只读，不复制不可变快照。重复 layout 恢复名称检查也复用；单次名称保留原路径。匹配缓存不包含查询结果、恢复结论或 traversalFaultNames。列表新增空间为重复名称命中数 O(H)，不能声称候选存储增长问题已解决。

机制来源与双向核对：复用当前 scanQueries 的请求名称去重、哈希分桶、精确字节比较及来源顺序；#2 已将 scanMatches 和消费分离，但其候选存储／顺序游标不属于本批。官方 libbpf src/btf.c 的 btf_find_by_name_kind 按名称／kind／type ID 定位，但返回首个命中，不适用本库全部候选与损坏恢复合同；不引入 C/JNI 或复制源码。参考：https://github.com/libbpf/libbpf/blob/master/src/btf.c 。本批仅内部定位复用，无新统一规划层。

干净表使用原哈希分桶＋精确比较；损坏表继续有边界的 nameEquals，不能将非法字符串升级为整批失败。表头遍历复用 withRecordHeader，不重新物化每个 Record。命中表保留故障记录；普通查询按原策略排除，validateRecoveryTypeName 则按原策略保留，避免误判唯一。未知后缀与 fault 账本、动态遍历故障、请求与来源顺序均不变。构建未完成不发布半成品；取消和资源读取失败不转成空命中。

```mermaid
flowchart LR
  P[当前表解析完成] --> H{全局硬失败}
  H -->|是| F[原状态报告]
  H -->|否| N[识别重复定位名称]
  N --> I[一次表头遍历建立完整命中列表]
  I --> Q[按原请求顺序求值
重复名称复用 单次名称原路径]
  Q --> R[原恢复检查与完整输出]
  R --> E[当前表结束
索引与名称列表一起释放]
```

验证顺序：先定向计数证明多个同名字段的根定位遍历减少，并核对缓存命中、空结果、单次名称不预建；再验证跨 kind／重复定义／layout 歧义／坏字符串／合法后缀／故障记录／未知后缀／动态故障／硬失败／来源顺序／取消和故障边界。只跑受影响测试，不重跑 reader 整数、输入和其它 provider。通过后沿用同批 Sony 四场景，六对 AB/BA、每版本预热一次排除，同 JDK17／依赖／默认堆，无强制 GC；记录 wall／RSS／磁盘，逐对完整字节比较，独立 observer 核对两侧 store。5.10 缺表和已批量定位的正常完整流为回退对照，普通提取及损坏恢复才是主要收益路径；保留上一批 RSS 未归因观测，不掩盖回退。

R-BTF-NAME-REUSE-GATE：48 个不同测试通过，0 失败／错误／跳过；9 个新测试、39 个受影响现有用例，三段分别 7、40、1，无重复用例。首次新测试误用 ProviderObservation.key 而非 factKey，编译阶段拒绝，未执行测试；修正访问器并保留日志，未改变断言含义。计数证明 foo 与 missing 各 15 次查询的根定位从 15 遍降到 1 遍，复用 15 次，分别保留 1／0 个 ID；单次名称不预建。普通 provider 15 请求实路通过；损坏 ARM64 镜像 3 个同根请求加 layout 恢复检查仅 1 遍、4 次复用，完整保留 3 个 RecoveryCandidate。故障记录唯一性、跨 kind、重复定义、坏字符串和合法后缀、半成品读取失败、来源顺序、硬失败、流式布局、取消和清理覆盖通过。没有重跑 reader 整数、输入准备、CLI 或其它 provider 套件。

产物 class 差异仅 BtfIndex、BtfEvidenceProvider、BtfScanCoordinator、BtfScanMetrics 类族；其余 class 相同，含 12 个独立协议／token store／reader class entry。after JAR SHA256 2954beb930cfd8106d08614dd79ce33188d3596ed1c3f85f05e39ef7040ad713。源码哈希核对确认本批未改变此前其它 Btf 文件；现在执行预登记 Sony 配对，所有日志／XML／计数和原产物身份在本轮证据目录。

R-BTF-NAME-REUSE-配对完成：同批 Sony 输入和请求、同 JDK17／依赖／默认堆，四场景各 6 对 AB/BA，48 次正式运行、8 次预热排除。24 对完整输出逐字节一致，退出码／终态保持，所有临时目录结束为空。无强制 GC，无生产堆参数调整。原始输出／日志、paired-summary.json、full-byte-comparisons.json、independent-validation.json 与 jar-identity.json 均在本轮证据目录。

| 场景 | wall 中位数 before→after（范围，秒） | RSS 中位数 before→after（MiB） | RSS 下降配对数 |
| --- | --- | --- | --- |
| 5.10 CLI | 1.120→1.115（1.10–1.13／1.07–1.16） | 237.55→237.91（+0.15%） | 3/6 |
| 5.15 CLI | 1.530→1.555（1.48–1.64／1.47–1.69） | 320.45→295.73（-7.71%） | 5/6 |
| 5.10 缺表流 | 0.765→0.785（0.76–0.82／0.77–0.82） | 167.63→168.05（+0.25%） | 2/6 |
| 5.15 完整流 | 1.210→1.195（1.18–1.26／1.18–1.22） | 237.49→225.73（-4.95%） | 6/6 |

磁盘：CLI 5.10／5.15 逻辑和分配块采样峰值每轮前后均为 48,246,784／47,517,696 bytes；5.10 缺表流零临时文件。5.15 完整流逻辑采样峰值中位数为 78,478.5→83,234 bytes，分配块为 81,920→86,016 bytes。采样实际间隔中位数约 7.54–7.57 ms，最大 18.45 ms；短命文件采样是漏峰下界。独立非计时诊断确认前后仍为两份不同文件、各 47,825 bytes，共存总量 95,650 bytes，内容哈希相同，不将采样差异当作实际磁盘增长。

完整输出与两侧独立验证：5.15 producer／validator 各自 create=1、write=1834、read=0、close/delete-hook=1，诊断完整输出与公共调用逐字节相同；本输入每个 layout 只有一个候选，没有触发重复候选读取比较，重复 layout 的完整比较由本轮 duplicateLayoutsCompareFullTreeAndReportConflict 等定向测试覆盖。5.10 两侧无 token 创建／写入，close hook 各执行一次。5.10 缺表流 21 条／3561 bytes；5.15 完整流 1874 条／330528 bytes；两个 CLI 输出 98466／242588 bytes、退出码 1／0，均保持。独立校验端和 token store class 字节未变。

作者收口：确定性证据证明的是根名称定位遍历减少，解析自身校验遍历没有删除。真实数据支持本轮 5.15 RSS 下降；CLI wall 中位数反而增加 25 ms，六对耗时三快三慢，不能声称稳定端到端提速，也不将整体差异分摊给未单独测量的子改动。5.10 缺表波动照录，不能用本批不同时间的绝对 RSS 消除上批未归因观测。重复名称命中 ID 列表新增 O(H) 保留，仍未解决超多同名候选的存储增长；单次名称不预建，生命周期只到当前表结束。没有迁入候选存储或 #3，没有新增生产额度，没有修改公共 API、输入准备和资源 owner；未 commit/push。

## R-BTF-INDEX-LIFETIME · 单张表索引生命周期

用户批准第一批，第二批候选存储继续冻结。本批为 M 级私有实现优化，仅修改 BtfEvidenceProvider、相应局部测试和本计划。基线为已完成 reader 优化的原始 JAR 15a59f4600c6302c03eaebcd661c7b12352e70bdc764d050e6aeb38a8dd24492；归档于 ~/.codex/builds/KernelSymbolExtractor/evidence/btf-index-lifetime-20261228-185334/before-engine.jar，作为配对测量输入。保留此前未提交成果，不 commit/push。

现状是先构造全部 Parsed/BtfIndex，再逐表查询；本批按来源顺序先检查材料级硬失败，再逐张解析与求值，仅将不可变 SourceReport 返回外层。独立方法栈帧拥有 Parsed 与索引，返回后报告不引用索引／reader／缓存。输入 materials 仍由本次调用持有，所有输出仍完整累积；不承诺 GC 立即回收或原始输入峰值下降。已对照 #2 的候选存储实现，当前生命周期问题位于 provider 外层，不能靠迁入候选存储解决，也无需迁入 #3。

硬失败必须保持全局抑制及 first-hard 来源顺序；即使有硬失败仍逐张解析，保留损坏范围和实际来源状态，不执行查询。当前 Memory + streaming=true 解析合同不会从 READY 产生 BTF_AMBIGUOUS 或 LIMIT_EXCEEDED：配置类型／字符串／临时量只在非 streaming 分支检查，u32 长度和 Memory 边界先验证后分配检查点，页数可表示。用低内部测试阈值固定该前提；不新增生产限制。损坏恢复、query-local Failed、全局候选／观测计数、无表终态和取消保持原语义。

参考双向核对沿用本轮设计调查的 Jackson 流式解析与结果物化分离概念：复用处理完输入单元便丢弃解析状态的生命周期；本库必须继续完整保留候选及损坏证据，不能套用丢弃输出的流式消费合同，也无需引入依赖／iterator 框架。设计回查 owner、失败与调用者返回：仅 provider 私有索引活跃范围改变，资源入口、两侧独立验证、完整输出、公共 API 均不变。

```mermaid
flowchart LR
  I[全部输入材料] --> H[按来源顺序检查硬失败]
  H --> P[解析当前表]
  P --> Q[无硬失败时完成全部请求
有硬失败时仅形成状态观测]
  Q --> R[返回不可变 SourceReport
索引与缓存不再被外层持有]
  R --> N{还有来源}
  N -->|是| P
  N -->|否| O[按原顺序完整 ProviderReport]
```

验证预登记：受影响的 provider 多来源顺序／硬失败／损坏恢复／聚合计数／query-local 失败／无表和取消用例；不重跑名称解码、reader 整数读取及其它 provider 已通过且未受影响的测试。使用上一批相同四场景 Sony 输入、同 JDK17／默认堆／依赖／请求，六对 AB/BA 交替，另各版本一次预热排除；测量 wall、峰值 RSS、临时磁盘观测，逐对完整字节对照，并复用独立 observer 核对两个验证 store。5.10 为缺表负对照，5.15 只有单表：它们用于完整性与回退检查，不能证明多表索引峰值改善。无强制 GC、无生产堆参数调整、无新增额度。未通过 gate 不进入额外优化。

R-BTF-INDEX-LIFETIME-GATE：21 项受影响测试通过，0 失败／错误／跳过，包括 5 项新增多来源生命周期合同用例、13 项现有 provider 恢复／失败／候选用例及 3 项多资源集成。首次命令将 --tests 放在 jar 后导致 Gradle 参数拒绝；随后新测试缺两处 fact 包 import 导致编译失败，分别定位并修正调用／导入，两个失败阶段均未执行测试，保留原日志；未调整任何断言。最终测试一次全过。查询与恢复块去除缩进后逐字相同；JAR class 差异仅 BtfEvidenceProvider.class，其余生产端／校验端／资源 owner 字节保持不变。单表可达性由 collectSource 私有栈帧及无索引返回引用确认，不冒称已测得 GC／多表 RSS 定量收益。开始预登记的 Sony 配对，门禁 XML 和命令保存在本轮证据目录。

R-BTF-INDEX-LIFETIME-配对完成：四场景各六对 AB/BA，48 次正式测量和 8 次排除预热。24 对完整输出逐字节一致，退出码和终态保持，临时目录结束全部为空。使用同一 Sony 输入、请求、JDK17 和依赖，无强制 GC 或生产堆参数调整。after JAR SHA256 为 91fe957721b13e31c35c92ffb838339372c71c86ddc93776a5b83eb5d63b0c91。原始日志、XML、完整输出、paired-summary.json、full-byte-comparisons.json 和 independent-validation.json 保存在本轮证据目录。

| 场景 | wall 中位数 before→after（范围，秒） | RSS 中位数 before→after（MiB） | RSS 下降的配对数 |
| --- | --- | --- | --- |
| 5.10 CLI | 1.145→1.145（1.12–1.16／1.12–1.18） | 280.34→289.16（+3.15%） | 2/6 |
| 5.15 CLI | 1.530→1.540（1.50–1.63／1.51–1.58） | 371.01→361.71（-2.51%） | 4/6 |
| 5.10 缺表流 | 0.795→0.780（0.78–0.82／0.77–0.80） | 167.20→167.79（+0.35%） | 2/6 |
| 5.15 完整流 | 1.190→1.190（1.18–1.21／1.18–1.19） | 244.58→244.59（+0.003%） | 2/6 |

磁盘：CLI 5.10／5.15 每轮采样峰值前后分别固定为 48,246,784／47,517,696 bytes，5.10 缺表流无文件。5.15 流的逻辑采样峰值中位数 78,480→85,845.5 bytes，分配块 86,016→90,112 bytes；实际采样间隔中位数约 7.54–7.60 ms，全局最大 13.93 ms。短命文件的轮询峰值是漏峰下界；非计时诊断确认前后均为两个不同 token 文件，每个 47,825 bytes，共存总量 95,650 bytes，内容哈希一致，不能把采样差异判作实际存储增长。

完整性与独立性：5.15 前后 producer／validator 均各自 create=1、write=1834、read=0、close/delete-hook=1；两个 store 独立创建，诊断输出与公共调用逐字节相同。本输入每个 layout 只有一个候选，未触发重复候选读取比较分支；独立协议代码未变，不重跑之前已通过且未受影响的协议门。5.10 无 BTF，两侧无创建／写入，close hook 仍各执行一次。5.10 缺表流为 21 条／3561 bytes，5.15 完整流为 1874 条／330528 bytes，CLI 输出为 98466／242588 bytes，退出码为 1／0，全部保持。

作者收口：外层只持有 SourceReport，私有 collectSource 栈帧返回后不再持有 Parsed/BtfIndex；32 来源混合顺序测试保留每张表的完整报告。解析块与查询／恢复块除缩进和显式 return 外逐字相同。Sony 数据只有无表和单表，不能验证多表 RSS 的定量收益；本轮未测出稳定耗时收益。保留 5.10 CLI RSS +8.82 MiB 的观测，未归因前不能称为已排除回退；也不将 5.15 CLI -9.30 MiB 全部归功于索引生命周期。本批完成，不扩大优化，不迁候选存储，不新增生产额度，不 commit/push。

## R-BTF-READER · 沿途记录与整数读取

用户批准按顺序实施两小批，第一批通过后才进入第二批。本轮按 M 级局部实现优化，基线为 N1/R1/R2 接合后的原始 JAR 010bd8cc773c7f428740bc175c6591745b331220f271671e857665ffa70dc225；归档该原始测量产物至 ~/.codex/builds/KernelSymbolExtractor/evidence/btf-reader-20261228-182834/before-engine.jar，防止正常 Gradle 构建覆盖配对输入，不构造回退源码／重打包 JAR。公共 API、结果／失败合同、owner、缓存容量不变，生产不增加工作额度，不 commit/push。

L1 只将 BtfIndex.record 的沿途 decode(...).second 替换为已有 recordLengthAt；该调用在 #3 工作树中实际继承自 #2 的 4467d70，两个 helper 已与本线逐字节一致。保留目标 decode、三个头字段读取、检查顺序和原检查点，不迁候选存储、OrderedRecords、记录缓存、DAG／token store。复用 BtfOrderedReadTest 的长度／错误优先级用例，补实际随机定位边界与读取失败覆盖，不迁其依赖顺序候选游标的测试。

L1 门通过后实施 I1：现有 u32 保留范围检查；Memory 使用绝对 getInt，Source 仅最近窗口完整包含四字节时 getInt，其他路径继续四次 byte。在私有最终视图上明确字节序，结果保留低 32 位；热路径按四次字节访问更新时钟和 byteWork，保持 LRU 相对顺序。复用现有失败不淘汰、跨窗口、长偏移测试，补无符号／端序／游标／边界、快路径统计和混合访问淘汰对照。参考 Lucene 10.3.1 BufferedIndexInput 的缓冲内整数读取与通用回退机制；本线保留 16×16 KiB 和现有边界／中断／故障语义，不引入 Lucene 依赖、全局池或统一 reader 重构。反向核对：无需复制参考实现的重新填充／位置管理体系，我们只利用既有热窗口。

两批只运行受影响门，不重跑此前名称缓存、CLI codec、Android／其它 provider 套件。最终沿用 btf-paired-20261228-180400 的四场景、每场景六对 AB/BA 交替和每版本一次排除预热，固定 JDK17／依赖／输入／请求，默认堆、无强制 GC；记录 wall、RSS、临时文件采样及实际间隔。保留全部输出，逐对逐字节核对并与既有完整输出比较。复用原 observer 单独验证 producer／validator 两个 store 的完整 token 写入和清理；5.10 保持缺表负对照，5.15 保持完整 1,874 条流。不将源码对象数当作实际堆分配，不将采样磁盘下界当作精确峰值。

L1-PASS：生产仅一处调用替换，3 项 BtfRecordLookupTest（其中长度／错误优先级用例复用既有 #2 测试）和 6 项受影响扫描／边界／失败用例共 9 通过，0 失败／错误／跳过。长度读取仍检查完整三个头字段；随机定位覆盖 1、127/128/129、255/256/257、乱序和非法 ID；未缓存沿途读取失败不能被跳过，重试可成功。原始 XML／日志保存在本轮证据目录。L1 gate 通过后进入 I1。

I1-PASS：20 项受影响测试全部通过，0 失败／错误／跳过：3 项整数读取、3 项现有源窗口、3 项受 reader 改动影响的记录定位、6 项扫描／错误／取消／清理和 5 项独立协议验证。Memory 覆盖 heap/direct、只读视图、大小端、无符号边界、非对齐偏移、原游标／mark／order 保持；Source 的混合读序列与逐字节 reader 的加载轨迹／byteWork／缓存载荷一致，跨窗口失败仍记录已经尝试的部分字节，旧窗口保留且可重试。源 reader 仅热窗口完整命中时快读，其他情况仍走原 byte 路径。两批共 25 个不同测试，L1 的 4 项因 reader 改动影响而在 I1 重跑，其余通过且无影响用例不重跑。

I1 产物 SHA256 15a59f4600c6302c03eaebcd661c7b12352e70bdc764d050e6aeb38a8dd24492；与本轮 before 原始 JAR 对照，class 差异仅 BtfIndex／BtfByteReader 类族，17 个协调／独立验证／执行 owner class entry 完全一致。配对使用原测量脚本和既有输入／请求，before 为已包含 N1/R1/R2 的 010bd8cc，不混用上轮 N1 前的 72556563 产物。

R-BTF-READER-配对完成：每场景六对 AB/BA 交替，共 48 个正式样本，另有 8 次预热排除；同 JDK17、默认堆、无强制 GC。全部 24 对逐字节相同，CLI 两份输出和 5.15 完整流也与原 C 输出一致。原始日志／XML／输出、paired-summary.json、identity.json、full-byte-comparisons.json、independent-validation.json 均保存在本轮证据目录。

| 场景 | 耗时中位数 before→after（范围，秒） | 峰值 RSS 中位数 before→after（MiB） | 本轮结果 |
| --- | --- | --- | --- |
| 5.10 CLI | 1.075→1.095（1.07–1.13／1.06–1.13） | 265.44→258.97 | 耗时 +1.9%，RSS -2.4%；缺表输入不作为 BTF 解码收益证明 |
| 5.15 CLI | 1.505→1.505（1.49–1.51／1.47–1.56） | 364.29→338.47 | 耗时中位数相同，六对 RSS 均降低，中位数 -7.1% |
| 5.10 缺表流 | 0.790→0.805（0.76–0.81／0.78–0.87） | 167.86→168.18 | 耗时 +1.9%、RSS +0.2%；负对照波动保留 |
| 5.15 完整流 | 1.200→1.205（1.17–1.31／1.18–1.25） | 245.51→239.80 | 耗时 +0.4%，RSS 五对下降／一对上升，中位数 -2.3% |

磁盘与完整性：CLI 5.10／5.15 的逻辑和分配块采样峰值每轮分别为 48,246,784／47,517,696 bytes，前后相同。5.10 缺表流零临时文件。5.15 流的轮询逻辑峰值中位数 77,637→85,173 bytes 是漏峰下界；实际采样间隔中位数约 7.55–7.58 ms，全局最大 14.28 ms。四次非计时 observer 诊断全部通过：5.15 前后均有两个不同文件、各 47,825 bytes、相同内容哈希，总共存大小 95,650 bytes；producer／validator 各独立 create=1、write=1834、read=0、close/delete-hook=1，诊断输出和公共调用逐字节相同。此输入每个 layout 只有一个候选，read=0 如实保留；独立比较分支由本轮五项协议测试覆盖。5.10 仍是 21 条缺表记录、17 项 Unavailable；5.15 仍是完整 1,874 条、330,528 bytes，两个 CLI JSON 为 98,466／242,588 bytes，退出码仍为 1／0。所有测量、预热和诊断临时目录结束为空。

作者收口：本轮只有已批准的一行沿途调用替换与 reader 内整数快路径；新增 BtfRecordLookupTest 和 BtfIntegerReadTest，未改此前已通过的测试。未迁 #2／#3 的候选／记录缓存／顺序游标／DAG／token 存储，未改公开调用和异步执行 owner，未新增生产额度。实际测量支持 RSS 改善，未测出稳定端到端耗时收益；不把源码物化减少冒称定量分配下降，也不把两项合计收益分摊到未单独测量的子项。没有追加优化或扩大范围，未 commit/push。

## R-BTF-PAIRED · 同输入优化前后配对测量

用户要求对 N1／R1／R2 整批做重复配对性能对照，保持完整输出和两侧独立验证，不迁入 #2／#3，不重跑未受影响测试。本批仅测量与证据记录，不改产品／测试实现，不 commit/push。复用原始构建产物，before 为 cli/build/install/kse/lib/engine-1.1.0.jar（SHA256 72556563a829cb2d0b5e0091e62eb1aa49a2472d39be979131602142df3f473f），after 为 engine/build/libs/engine-1.1.0.jar（010bd8cc773c7f428740bc175c6591745b331220f271671e857665ffa70dc225）。逐 JAR entry 对照，差异限 BtfIndex 类族、BtfByteReader.Source 及 ArtifactSource.ReadLease；后一项 javap -p -c -s 指令／签名完全相同，来自注释行号变化。其余生产端／校验端／执行 owner／CLI 依赖保持同一字节。

预登记：同一 Sony 5.10／5.15 输入 fingerprint、既有 25 查询 CLI 请求和 17 查询完整 BTF 流；四场景每个版本预热一次不入统计，再各做 6 对新 JVM 进程，AB／BA 交替且均衡，顺序执行无并发被测任务。使用同一 JDK 17、默认堆、相同 classpath（仅 engine JAR 切换），不强制 GC、不清系统文件缓存、不调生产参数。time -l 记录 wall／峰值 RSS；每进程独立临时目录，5 ms 轮询统计逻辑文件大小和文件系统报告的已分配块，记录采样间隔与最终清理。采样峰值是观测下界，不能冒称精确连续峰值。完整流计时使用既有 SonyStream public 模式，不加入逐记录磁盘扫描。

每轮检查退出码、完整输出字节／SHA256、终态及临时目录为空；与优化前的同轮结果及已有 C 输出核对（5.10 完整流新增配对覆盖，不冒充旧黄金输出）。另外对两输入和两版本各跑一次非计时诊断，使用已有 scanPreparedBtfForTest 与两个不同的 Faults observer，记录 producer／validator 各自 create／write／read／delete，完整流与公共调用逐字节比较。不修改验证算法、不复跑原单元测试。报告每组中位数、范围、逐对变化和磁盘观测，保留所有轮次；差异或清理失败即停止该批定位。

R-BTF-PAIRED-探测修正：两组 CLI 各 6 对已完成。首次 5.10 流式预热正常返回 Completed，但 provider 为 NOT_APPLICABLE／btf.no_table、BTF_ABSENT=1、17 项 Unavailable；测量脚本错误地要求所有镜像 provider COMPLETED，故停在该断言。保留原始记录与失败日志，显式将这份 5.10 输入列为无 BTF 负对照，要求前后都缺表且没有 token／scratch；不能据此声称该输入覆盖名称缓存或两侧布局验证。5.15 仍要求完整 BTF 流和两侧独立 store。只恢复尚未完成的流式测量，不重跑已完成 CLI，不改产品代码或输出断言为任意终态。

R-BTF-PAIRED-结果：四场景各 6 对、48 次正式新 JVM 运行，8 次预热不纳入统计；先前失败的 5.10 预热断言及其输出也保留。所有正式轮次输出前后逐字节相同、退出码和终态一致、结束临时目录为空。证据目录为 ~/.codex/builds/KernelSymbolExtractor/evidence/btf-paired-20261228-180400，包含原始输出／日志、runs.jsonl、paired-summary.json、identity.json、独立验证记录和测量脚本。未运行 Gradle 或单元测试，生产与测试源码身份和上一批 gate 完全一致。

| 场景 | 耗时中位数 before→after（范围，秒） | 峰值 RSS 中位数 before→after（MiB） | 判读 |
| --- | --- | --- | --- |
| 5.10 CLI | 1.105→1.095（1.09–1.12／1.09–1.12） | 316.16→305.65 | 耗时 -0.9%，不构成 BTF 解码收益证据 |
| 5.15 CLI | 1.535→1.560（1.50–1.59／1.50–1.68） | 405.16→385.11 | 耗时 +1.6%，4 对变慢／1 对相同／1 对变快；RSS 中位数 -4.9% |
| 5.10 BTF 缺表流 | 0.770→0.775（0.77–0.79／0.75–0.81） | 167.91→168.07 | 负对照基本相当，不能证明 BTF 名称／布局优化 |
| 5.15 完整 BTF 流 | 3.590→1.180（3.56–3.62／1.17–1.21） | 1700.94→244.12 | 六对均改善，耗时 -67.1%、RSS -85.6% |

磁盘：CLI 5.10／5.15 的 12 个正式样本各自都观测到 48,246,784／47,517,696 bytes，逻辑大小与文件系统报告的分配块之和相同；5.10 缺表流为零。5.15 完整流轮询峰值中位数 before=69,404、after=86,521.5 bytes，范围分别 57,468–95,650／76,149–89,888，属于采样下界而非真实增长。目标间隔 5 ms，实际轮次间隔中位数约 7.54–7.58 ms，最大全局间隔 17.60 ms。非计时诊断在生产端关闭前捕获前后均为两个不同 token 文件，各 47,825 bytes、合计 95,650 bytes，四文件的内容 SHA256 相同。此输入的 token store 只追加、随后关闭删除，最终共存大小未增加；不把轮询漏峰当作磁盘回退，也不把文件逻辑大小称为 APFS 唯一物理占用。

完整性与两侧验证：CLI 两份 JSON 仍是 98,466／242,588 bytes，分别 exit=1／0，与 C 历史完整输出相同；5.10 缺表流为 21 条／3,561 bytes、17 项 Unavailable；5.15 完整流为 1,874 条／330,528 bytes，与 C 相同，全部轮次 SHA256 一致。两输入×两版本共 4 个最终通过的非计时 observer 诊断输出均与公共调用逐字节一致。5.15 producer／validator 使用不同 observer，各 create=1、write=1834、read=0、close/delete-hook=1，各自消费全部 1,834 个布局 token，且两个独立文件内容完全一致；每个 layout 只有一个候选，因此未触发后续候选的磁盘比较 read，不能声称覆盖了该分支。本批未改相关算法，沿用上一批已通过的独立比较／故障单元证据而不重跑。

诊断修正沿革：首次 5.10 observer 诊断错误地将“没有 scratch 文件”理解为“不调用 beforeDelete”。实际 LayoutTokenStore.close 无条件执行清理 hook，即使从未创建文件；源码核对后仅修诊断预期为两侧各关闭一次，create/write/read 仍必须为零，保留失败日志并复验通过。没有放宽产品失败语义。原始 JAR 再次核验，17 个独立验证／协调／执行类 entry 前后字节一致，#2／#3 未纳入。结论只归于本批 N1/R1/R2 的整体接合，不把总收益分摊给未经单独测量的某个子优化；5.15 CLI 的小幅耗时回退仍如实保留，未据此追加产品改动。

## R-BTF-NAME-READ · #1 与局部读取优化接合

用户批准先迁入 #1 的名称按需解码和缓存，再分批处理 additional-fixes 的 BTF 读取优化。取代上批外层优化“不迁入 #1”的范围限制，仍不迁入 #2 候选存储、#3 布局 DAG／节点表／token store，不重构 provider 管线。基线为 codex/jdk-input-main-integration 的 5cb5a39；本批按 M 级既有私有实现接合，不改公共合同、输入 owner、格式或失败政策。生产不新增工作额度；缓存大小仅控制保留量，淘汰／不缓存后仍完整处理输入。沿用已批准的生产预算例外，不重新请求同一许可；本次未要求 commit/push 或发布。

顺序与范围：N1 仅迁入 7dd158d 相对其父的 BtfIndex 名称增量和 7 个对应回归测试，保留当前主线新增损坏恢复场景；正常字符串表只做范围／编码边界检查，需要输出或诊断名称时才解码。按字符串偏移缓存于单个索引，4096 项／1 MiB 字符载荷为保留上限，超大名称照常解码。N1 通过后，R1 仅迁入 b4377ba 的 BtfByteReader.Source 小窗口和热引用及其 3 项测试，16×16 KiB，读成功后才发布，不改变 readFully owner。R1 通过后，R2 仅迁入同提交 BtfIndex 的 namedRecords、具名 kind 掩码、NUL 边界修复和 BtfNamedLookupTest／BtfNameBoundaryTest；按序检查每个记录头，仅为名称和种类匹配项创建 Record。不会迁入 recordCache、ReplayNode、BtfCandidateStore、BtfScanCoordinator 恢复改动或 additional-fixes 的报告投影。

参考与反向核对：官方 [BTF 编码](https://docs.kernel.org/bpf/btf.html#type-and-string-encoding)以 name_off 引用 NUL 终止字符串，类型按物理顺序编号；[libbpf btf.c](https://github.com/libbpf/libbpf/blob/master/src/btf.c)保留原字节区与类型／字符串偏移访问。复用的是偏移访问、按需解释、共享原字节的机制；本库继续使用已有 Kotlin 索引和 JDK 缓冲，额外缓存仅承载 Java String，保留已有 UTF-8／损坏证据合同，不引入 native 依赖或照搬 C 指针、编辑／去重体系。R2 遍历全体头部而非建立第二个全局索引，保留来源顺序和取消检查；内部容量不是输入接受门槛。

验证：N1 跑 7 个迁入测试以及名称、损坏字符串、诊断与恢复相关现有测试；R1 跑窗口、跨页／长偏移、失败不淘汰、取消测试；R2 跑匹配／顺序／NUL／大小端／取消与相关流式完整报告、独立校验测试。保留 LayoutTokenStore、RecordProtocolSink 和执行 owner 原实现。适用时复用已有 Sony 输入／请求和完整报告做逐字节对照，不重复无影响的 CLI、Android、Code、ELF、FDT 门；每批记录真实计数，失败两次停批定位。

N1-PASS：仅应用 7dd158d 的 BtfIndex 与 BtfEvidenceProviderTest 两文件差异，未覆盖主线原有恢复逻辑。7 个名称缓存／编码边界测试及 14 个相关损坏、恢复、歧义与布局用例共 21 通过、0 失败／错误／跳过。覆盖空名、Unicode 码点后缀、畸形编码、超大名称不缓存仍接受、LRU 淘汰、跨索引隔离、诊断范围与读取取消。原始 XML／日志／源码和 JAR 身份保存在 ~/.codex/builds/KernelSymbolExtractor/evidence/btf-name-read-20261228-175439。N1 gate 通过后进入 R1。

R1-PASS：仅迁入 BtfByteReader.Source 的窗口几何与热引用及 3 个读取测试，3 个新测试和 1 个受窗口几何影响的跨窗口／取消测试共 4 通过、0 失败／错误／跳过。验证大小端、窗口交界／尾部、超过 4 GiB 偏移、16 页交错、读取失败不淘汰旧窗口和重试成功；缓存稳态载荷由 1 MiB 降至 256 KiB，此数不是进程 RSS。R1 XML／日志在同一证据目录。R1 gate 通过后进入 R2；additional-fixes 补丁依赖 #3 的 sizeOfIterative(record) 签名，不能整体套用，定点接合时保留本线 sizeOfIterative(record.id) 和原有 record(typeId)，不迁入 #3。

R2-VERIFY：名称预筛选与 NUL 边界迁入后，首次 25 项定向测试为 24 通过／1 失败／0 错误／跳过。失败的 layoutReadFailureAfterBeginAbortsIncompleteTree 用例依赖旧窗口淘汰造成一次后续读取；名称和窗口缓存接合后该读取不再必然发生。只修夹具：复用现有远处成员类型输入，确保开始布局后需要读取未保留的类型页；原有 abort、READ_FAILED、Unavailable 断言保持，新增实际故障读取次数、begin=1、end=0 断言。仅复跑该用例，1 通过／0 失败／错误／跳过，未重跑另外 24 项。首次失败 XML 与修复后 XML 分开保留。三个批次共覆盖 43 个不同测试，最终均有通过证据；不将初次失败抹除或称为一次全绿运行。

真实输入与完整性：使用与 C 同一 Sony 5.10／5.15 镜像 fingerprint、25 项请求 SHA256 05e5bbf74d8b15843c90cb43a3c25493234409cfaa03bc47b98763092dff87ff。两份 JSON 为 98,466／242,588 bytes，与 C 逐字节一致，退出码仍为 1／0；5.15 完整布局流 330,528 bytes、1,874 records 与 C 逐字节一致，SHA256 57969225424743a34e6f1918f75a489a85848784a7f706dcc6543bf922b7fa3f。完整流含 2 组候选 begin/end、621 对类型 begin/end、592 个成员和 17 项 Value，provider COMPLETED。生产端和 RecordProtocolSink 各自创建 LayoutTokenStore，未共享验证状态；独立校验的伪造／缺失／故障／清理 5 项测试通过。临时目录结束均为空，流式记录边界观测到两个文件合计 95,650 bytes，不冒称连续监测峰值。

本轮真实验证使用默认 JVM 堆，无强制 GC／生产参数变更。单次 CLI 5.10／5.15 耗时为 1.13／1.51 s，RSS 为 289,505,280／428,670,976 bytes；5.15 完整流为 1.28 s、295,567,360 bytes RSS。这些是本轮观测，不是配对统计性能结论；完整输出对照与性能结论分开。最终 engine JAR SHA256 010bd8cc773c7f428740bc175c6591745b331220f271671e857665ffa70dc225，原始日志、XML、完整输出、real-validation.json 与 final-identity.json 均在上述持久证据目录。

作者收口：生产仅 BtfIndex／BtfByteReader 两文件改变；BtfScanCoordinator、LayoutTokenStore、RecordProtocolSink、ExtractionExecution 与本批基线逐字节相同。输入、索引和 reader 的 owner／释放边界未变；名称缓存归单个索引，读取窗口归单个 reader，recent 只引用同一窗口对象，未增加输入快照、全局缓存或跨调用保留。#2／#3 未迁入，生产未增加输入或输出工作额度，超大名称不缓存仍接受。所有批次 gate 完成，仅本工作树留待审阅，未 commit/push。

## R-DOC-1.1-PATH · 调用者四步阅读路径

用户批准按本轮锐评统一“安装 → 首次调用 → 结果判断 → 输入释放”，中英文同步，面向调用者的当前版本统一 1.1.0；不重构目录、不改产品／样例源码，检查通过后提交并推送当前分支。取代上一批仅核对已改文件的文档收口范围。按 M 级文档修订处理，无公共合同或实现变化；沿用文档规范已登记的 Diátaxis 与 SQLAlchemy 任务导航参考：入门只呈现直接调用，精确存储与关闭合同归输入参考，指南按场景引用，迁移说明提供旧新对照，不新增框架或依赖。

范围为 README、docs 首页、安装／首次符号／Android／提取示例、结果／异步／准备指南、输入参考、CLI 和 1.1.0 迁移说明及其直接导航闭包。首页与首次调用移除辅助适配器依赖和不必要 clone，文件用 Path，内存用 ByteBuffer；独立快照仅作为确有可变别名隔离需求时的选项。同步、异步和显式准备的输入存活终点统一在输入参考，结果先判断 usable，再读取值；区分任务成功、事实可用及覆盖完整。当前下载命令／依赖／文档链接统一 1.1.0，历史发布说明和执行证据不改写成新版本。

作者自检沿四步逐页核对中英文和真实公开签名，检查相对链接／锚点及版本、旧术语、辅助调用残留；使用已有本地构建产物执行修改后的独立 Java 文档片段，不重跑产品行为套件，不将文档命令检查声称为远端制品发布验证。最终检查仅 Markdown 改动后推送，不合并 main 或发布制品。

R-DOC-1.1-PATH-VERIFY：31 个 Markdown 文件、519 处相对链接／锚点检查通过，`git diff --check` 通过。首页、首次符号、Android、输入参考、迁移、结果、异步和提取示例共 8 对页面的 32 个 Java 代码块中英文一致；当前调用者指南／教程／参考不再残留 1.0.0、FirstSymbol.snapshot、旧不可变来源或字节适配器表述，历史版本说明保留。首次调用明确保留 report 变量，与异步指南替换行一致。

使用 JDK 21 JShell 从文档代码块读取输入，在既有 samples/first-symbol/shared 工作目录执行内存查询、Path 查询、未命中、冲突 4 个不同场景，全部符合文档：0x1020、NO_CANDIDATE complete=true 与 MISS symbol.not_found、CONFLICT 及 0x1020/0x1030；首次符号收尾改成显式 report 变量后只复验该页。classpath 为现有 cli/build/install/kse/lib，engine-1.1.0.jar SHA256 72556563a829cb2d0b5e0091e62eb1aa49a2472d39be979131602142df3f473f。Android 两个方法体使用同一产物及本机 android-37.0/android.jar 完成签名编译检查，未实例化 Activity、未执行设备门。本轮没有产品／样例源码、构建脚本或测试文件改动，没有重跑产品测试，没有验证远端 1.1.0 下载制品可用性；推送文档不等于发布制品。

## R-JDK-MAIN-PUSH · 外层 A/B/C 推送前文档核对

用户要求先推送外层优化，并补充“push 之前检查文档”。本条取代下方 A/B/C 执行时的“不 commit/push”限制，仅授权本分支已有 A/B/C 成果及对应文档收口的提交与推送；不合并 main，不发布 Maven/tag/release，不迁入 #1–#3 或 additional-fixes 剩余 BTF 优化。历史执行记录保留。

本批为 S 级既有合同的文档与注释纠错，无新设计，不触发新的参考调查或独立设计门。核对双语输入所有权、异步终态、CLI 快照、1.1.0 迁移与教程调用；修正租约打开即固定字节的旧注释、教程版本／示例类数量／残留适配器表述，补充来源引用对输入存储的保留以及 B/C 的发布说明。只修改文档及一处内部注释，不改生产行为，沿用 A/B/C 已完成的行为与真实输入验证，不重跑未受影响测试。推送前执行差异、相对链接／锚点和注释之外源码身份核对；验证结果随后记入本节。

R-JDK-MAIN-PUSH-DOC：27 个改动 Markdown 文件共 385 处相对链接／锚点检查通过，修复历史 unreleased 文档失效链接并保留沿革；`git diff HEAD --check` 通过。C 六个生产文件的 SHA256 与 C-source-identity.json 全部一致，B 两个生产文件与批准提交 b4377ba 字节一致；ArtifactSource 本次收尾仅修改注释。BtfIndex、BtfByteReader、BtfScanMetrics 仍与 JDK 基线 7c5cef5 字节一致，不将基线已有运输适配／统计接线冒称本批新迁入 #1–#3 修复。复核已有 XML：B 24 通过，C2 36 通过，C3 44 通过／1 跳过，均 0 失败／错误；这些是原批证据，本次未重跑。当前授权推送 codex/jdk-input-main-integration，远端 main 不动，Maven／tag／release 不执行。

## R-JDK-MAIN-C · CLI 输入准备与 readInto 剩余开销

用户批准继续 C，取代 A/B 中暂缓 CLI 快照额度及 readInto 精简的状态。沿用 codex/jdk-input-main-integration 的 A+B 工作成果；不 commit/push/远端发布，不迁入 #1–#3。本批为 M 级内部实现优化，公开签名、JSON schema、完整输出、来源身份、异步执行 owner、取消与清理顺序不变。生产不新增额度；明确删除 SnapshotSources 的每输入 512 MiB／每调用 1 GiB 拒绝条件，保留范围／溢出／格式检查。工程守则第 6 节默认预算条款按用户此前及本轮明确裁定执行例外：不保证任意输入的资源消耗上限，真实 I/O／内存失败仍显式报告。

证据：RequestCodec.read 调用 document.validate，对占位来源完整解码规则／查询；CliExecution.execute 随后 bind 快照路径又做同一解码。规则与不引用 view 的查询不依赖输入，可在文档内保存一次类型化校验结果；设备树 views／含 view 的查询必须随本次来源身份重新绑定，不能返回占位来源。SnapshotSources 每输入堆缓冲 64 KiB，逐次 read/write；JdkSources.readInto 每块调用 readFully 产生 duplicate+slice+readonly 三视图；SourceReader 及 PreparedResources 的填充分支还为忽略的返回值各建 slice+readonly。上述调用链是静态分配证据，实际分配／耗时在改动前后使用 test profile 和相同真实输入记录。

参考与反向核对：复用 JDK 17 [FileChannel.transferTo](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/channels/FileChannel.html#transferTo(long,long,java.nio.channels.WritableByteChannel))，允许短传输或零传输，不假定一定零拷贝；分块调用保留中断检查，零传输使用原有缓冲 read/write 保证 EOF／无进展语义。复用 [ByteBuffer.duplicate](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/ByteBuffer.html#duplicate()) 的共享存储和独立游标，保留隔离下游失败游标所需的工作视图，只删除未使用返回视图。无需第三方库、mmap、Unsafe、全局缓存或新调度器；Android 路径只用既有可用的 NIO 方法。快照复制仍必要，transferTo 只改变传输方式；复用的是已验证的输入无关对象，不共享不同来源的可变状态。

按顺序实施 C1 快照传输、C2 文档内类型化结果复用、C3 readInto 视图精简。生产范围限 SnapshotSources、RequestDocument、RequestCodec、JdkSources、SourceReader、PreparedResources；对应 CLI 指南说明及定向测试可改。CLI 显式序列化合同与其它 JSON parser 额度不在本批重设计。C1 保持读取直到 EOF、非普通文件拒绝、取消优先及关闭后删快照；不以 Path 相等合并声明。C2 保留读取阶段完整校验，绑定前精确核对 source ID，设备树每次构造真实来源关系。C3 保留逐块范围与中断检查、异常分类、失败时调用者游标、源游标不变、独立输出快照及 prepared borrow 锁；不添加跨调用可变游标。

```mermaid
flowchart TD
  JSON[请求 JSON] --> V[一次解码与类型化校验]
  V --> D[文档拥有不可变规则与查询模板]
  Files[普通输入文件] --> S[分块 transferTo；零传输时缓冲读取至 EOF]
  S --> Snapshot[本次调用私有快照]
  D --> Bind[复用输入无关对象；重绑定设备树来源]
  Snapshot --> Bind
  Bind --> P[既有 prepare 与 analyzePrepared]
  P --> Fill[readInto 只保留必要的隔离游标]
  Fill --> Out[完整结果与独立字节快照]
  Out --> Close[关闭 prepared owner 后删除 CLI 快照]
```

验证：每批只跑变更影响的测试；C1 校验完整复制、旧额度之外、空文件、失败和中断清理、短／零传输；C2 校验规则／无 view 查询复用、设备树重绑定与非法请求仍在 I/O 前拒绝；C3 覆盖 heap/direct/readonly 输入、位置/mark/limit、分块／失败／取消与 prepared owner。最终复用原 Sony 5.10／5.15 的 25 项请求及 5.15 完整流，比较全部输出，记录默认堆耗时/RSS和临时清理；无强制 GC、无生产堆调整。未修改的 A/B 门不重复。

C1 完成：原始测量 before-input.log 中 1,000 次绑定为 183,201,264 allocated bytes／230,988,041 ns；快照复制+逐字节比较+关闭三次为 48.1／35.5／42.9 ms。before-fill.log 的 100,000 次填充为 heap 18,877,416 bytes、direct 30,400,000 bytes（含 JIT/逃逸分析实际效果，不用静态对象数冒充实际分配）。C1 6 个不同测试通过；收尾补上零传输后取消检查，避免中断后继续 fallback read，仅复跑该取消用例通过。旧额度以上的两个 512 MiB+1 文件均逐字节复制，全部快照删除。开始 C2。

C2 完成：文档以 final 字段保存一次完整校验结果；代码规则及无 view 查询复用，设备树每次重建输入与 view，绑定键检查保留。新增测试明确验证两次绑定使用不同实际来源，规则／无 view 查询身份复用、占位来源不逃逸、缺失／错误键仍拒绝。CLI codec／执行／报告组合 36 项通过，0 失败／错误／跳过；C1 字节复制代码未再修改。开始 C3。

C3 完成：SourceReader 与 PreparedResources 填充分支不再创建无消费者的 slice+readonly 返回视图，readFully 分支原有结果检查保持；target.hasRemaining 契约检查保留。SourceReader 的逐块隔离 slice 留下，失败不能推进调用者当前块游标；JdkSources 内存填充仅用一次调用私有 duplicate，保留每块中断检查，不跨调用共享可变游标。45 项定向测试中 44 通过、1 跳过、0 失败／错误，含 3 个新边界／故障用例、9 个异步生命周期、2 个 execution owner、8 个转换生命周期，以及 prepared composite／缓存跨页测试。跳过仍为 NOT_RUN，未重复 Android 打包／设备门。实现 owner／token store 与 main 一致，B 两文件仍与批准版本一致。

C 结果与自检：生产仅六文件 SnapshotSources、RequestDocument、RequestCodec、JdkSources、SourceReader、PreparedResources；CLI 私有快照和来源声明身份仍各自独立，EOF／零进展／中断／关闭异常路径已核对。源码预算例外只有已批准的快照字节额度移除，没有新增生产工作额度；其它 JSON schema／parser 行为未扩范围。M 级私有实现，无公共签名／序列化结构或 owner 变更，不触发新的 L 级设计门。新增两个 profile 入口和三类对照／合同测试属于 test，不进入发布主代码；性能回退疑点用既有 A 产物内的原始三个 class 家族进行只读 classloader 选择，不复制源代码／替换产品文件／构造 rollback jar。

性能证据位于 [jdk-input-c-20261229](~/.codex/builds/KernelSymbolExtractor/evidence/jdk-input-c-20261229)：1,000 次相同 25 查询绑定，allocated 183,201,264→6,064,616 bytes（约 -96.7%），单次计时 230.99→12.48 ms。快照+逐字节比较+关闭的三个样本为原 48.08/35.52/42.92 ms、新 85.75/20.43/21.36 ms，冷启动波动明显，不单独承诺稳定传输倍率。第一次 direct fill 计时有回退，后续无并行测量的 old/new/new/old/old/new 三对中，100,000 次 fill 的 heap allocated 中位数 18,689,816→11,201,384 bytes、direct 30,674,904→12,000,000 bytes；对应耗时中位数 67.58→66.80 ms、91.33→66.87 ms。主要可信结论是分配下降；JIT／调度变动存在，不以一次计时冒充普遍性能。

真实核对：C 前 artifact hashes 与上一轮 B-identity 完全相同。复用相同请求 SHA256 05e5bbf74d8b15843c90cb43a3c25493234409cfaa03bc47b98763092dff87ff 和同两镜像 fingerprint；5.10／5.15 的完整 25 项 JSON 分别 98,466／242,588 bytes，与 B 逐字节相同，exit 仍为 1／0、terminal=completed。5.15 完整流 1,874 records、330,528 bytes 与 B 相同；生产端和 RecordProtocolSink 的独立验证仍执行。CLI 临时文件 5ms 抽样峰值分别 48,246,784／47,517,696 bytes（抽样下界），两输入和完整流的临时目录均在结束后为空。序列测量 CLI 5.10 为 1.14s／300.94 MiB，5.15 为 1.55s／404.28 MiB；相较 B 的单次历史 1.16s／285.36 MiB、1.56s／428.31 MiB，耗时基本相当，不能宣称整体大幅提速。

RSS 疑点关闭范围：首次完整流为约 2199 MiB，高于 B 历史单次约 1701 MiB，因此追加仅切换 C 前后三个 fill 实现的六进程交替对照，全部当前其余实现相同、默认堆、未强制 GC。old 三轮 RSS 约 2195/2206/2219 MiB，新三轮约 2198/2197/1725 MiB；中位数 old 2206.11 MiB、新 2197.30 MiB，耗时中位数 4.11→4.04s。没有复现由 C3 导致的持续 RSS 上升，历史单点不能作为确定回退判据。六份完整流逐字节相同，清理全部成功；原始异常／波动记录均保留。producer／validator token store 未改变，不靠共享验证状态、限制输出或调整生产堆参数取得结果。

## R-JDK-MAIN-AB · JDK 输入接合与输入准备优化

用户已批准先实施 A 并通过受影响验证，再实施 B；本节为执行入口。工作树 `codex/jdk-input-main-integration` 基于远程 main `49c04d7126c2bd0a0dd67ce407f9db02ad732699`。A 复用已批准 JDK 输入基线 `7c5cef51af6c14e7c618ec55d96f12fe8329c83e` 相对 `070ef2a` 的改动，保留主线 #9/#10 功能与 1.1.0 身份。B 只迁入 `b4377ba` 相对父提交的 `IndexedImageBytes.kt`、`EmbeddedKallsymsParser.kt` 及 `IndexedImageBytesTest.kt`、`EmbeddedScalarReadTest.kt`，不引入 #1–#3、BTF 优化或报告投影增量。不改其他工作树，不 commit/push/远端发布；标准本地 Consumer 测试仓库只用于独立消费验证。

### A 合同与接合设计（L 级既有设计接合）

公开格式工厂保留 KernelSource 职责，输入仅 Path/ByteBuffer；移除受支持公开 ArtifactSource/ReadLease/ByteChunk/BtfData，BtfInput/SymbolInput 保留在 internal。复用基线 JdkSources、SourceReader、PreparedResources 的 borrowed read/readInto/独立 snapshot；输出使用只读 ByteBuffer，公共构造复制，库独占完成存储可内部移交。完整迁移文件范围以 `git diff --name-only 070ef2a 7c5cef5` 为清单，MASTER-PLAN 不覆盖；旧版本和旧功能说明按当前主线收口。

主线 ExtractionExecution、KernelExtractors、KernelAnalyzer 的异步/并发/取消/清理保留。新增 caller 闭包为 ExtractionTaskTest、ExtractionExecutionTest、AsyncExtractionTest、AsyncExtractionInstrumentedTest、LookupUi/LookupUiTest 及 async 文档。来源分组仍按内部来源对象身份，通过既有 KernelSourceAccess 增加隐藏 identity 访问，不按 Path.equals/ByteBuffer.equals 合并声明；同一 KernelSource 在一个 task 只准备一次。每个 reader 独立 cursor；缓存归本次 reader，不跨 worker 共享可变窗口。

输入从提交前到同步返回、异步 task 终态（含清理）或显式 PreparedResources.close 完成保持有效且内容稳定；cancel 只请求停止，不能提前修改/释放。Path factory 无 I/O，实际使用时开库拥有的 channel，不提供文件快照；ByteBuffer factory 固定 remaining 区间但不复制内容，caller mapping/native memory 不由库释放。失败路径保持具名失败、interrupt、worker join、反序关闭与 cleanup 优先级；公开结果不引用可复用窗口。准备 provenance/任务句柄保留输入的既有关系不在本批改写。

参考调查和反向核对沿用 JDK [ByteBuffer](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/ByteBuffer.html) 的共享存储/独立游标及 [FileChannel](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/channels/FileChannel.html) 的 positional read/中断关闭合同：直接复用现成 API；borrowed readonly 不等于 immutable snapshot，文件打开不阻止外部改写。独立输出在逃逸边界复制是必要差异；不新增 Okio 公共依赖、mmap/Unsafe、缓存池、输入 registry 或调度器。作者沿真实 CLI capture/bind、Java/Android async、prepared caller 与字节结果核对范围，现有故障 seam 留内部，isolated consumer 只用公开 JDK 入口。

```mermaid
flowchart TD
  J[Path / ByteBuffer] --> K[KernelSource 格式与目标]
  K --> E[主线执行 owner：同步或异步、来源身份分组]
  E --> P[prepare：借用内存或打开库拥有的文件]
  P --> R[区间资源；压缩 Image 流式写 scratch]
  R --> I[既有定位索引和 provider reader]
  I --> V[内部借用或 readInto 工作窗口]
  V --> O[完整领域输出；逃逸字节独立存储]
  O --> C[收束使用者、关 channel、删 scratch]
  C --> T[同步返回或异步终态]
```

验证：先 engine/CLI 生产和测试编译定位运输类型闭包，再运行受影响输入/转换/读取/公开结果/准备生命周期/异步执行测试及 CLI codec；Java isolated consumer 和 Android 编译/受影响 host test 检查公共调用迁移；设备不可用时不记 PASS。新增异步回归验证输入游标保持、同源去重、独立来源并发、取消后等待清理与结果独立。既有测试的数值、失败、清理断言不得为迁移放宽。编译失败连续两次回根因，已通过且后续未影响的测试不重跑。实际结果见本节 A 验证记录。

接合审查补充：公开 isolated consumer 不再拥有 ArtifactSource 故障注入入口；确切并发/latch/关闭次数和 accepted cancellation 断言保留在 engine 测试，消费端改验 Path/ByteBuffer 多来源同步异步结果、终态与公开取消竞争，不导出 test seam。库内 LookupUiTest 可用既有隐藏桥，LookupUi.start 接收既有 KernelSource；stop 只请求取消，输入仍须独立稳定到旧 task 终态。

R-JDK-MAIN-A-REVIEW：非作者 jdk_main_design_review 完成只读 design-critic 与 Java/Android caller 核查，阻断 0；确认既有隐藏 identity 桥、借用到终态、消费者黑盒与 engine 故障断言分工及 JDK 参考双向对照，无新增框架。设计审查不证明实现/性能/发布；已按用户批准进入 A。

R-JDK-MAIN-A-COMPILE：基线应用仅两处 first-symbol build.gradle.kts 文本冲突，保留主线 1.1.0 固定版本。第一次 engine/CLI 编译中生产与 CLI 测试编译通过，engine 测试仅新增 async 的 kallsymsText 故障来源仍走旧工厂；改为已有 TestSources，未改断言。第二次 engine/CLI/async example、Android host/instrumentation 测试编译全部通过。另发现主线新增 SLEIGH Java/Kotlin fixture 未包含在旧基线迁移，纳入同一输入闭包；Java 的源读取和 close 计数保留，Kotlin 的无故障字节来源直接用 ByteBuffer。

R-JDK-MAIN-A-CLI：首轮 CLI 35 项中 34 通过、1 失败；main JsonDocument.write 已按 key 排序，ReportVariantsTest 仍断言旧声明顺序，属于主线已有不一致。保留全部 9 个字段及精确顺序，将预期明确改为字母顺序；仅复跑该方法 1 通过。Android host 25 项中 22 通过、3 跳过。日志 /tmp/kse-jdk-a-compile.log、/tmp/kse-jdk-a-compile2.log、/tmp/kse-jdk-a-tests.log、/tmp/kse-jdk-a-tests2.log；engine 行为门及 consumer 尚未完成，不记 PASS。未运行真实设备。

R-JDK-MAIN-A-PASS：engine 定向 556 项中 517 通过、0 失败／错误、39 跳过，包含异步生命周期 9 项及执行 owner 故障 2 项全部通过；SLEIGH 输入／局部证据／取消 3 项通过。CLI 最终 35 个不同测试全部通过（仅复跑旧顺序断言 1 项）；Android library host 22 通过、3 跳过。独立 Java consumer 3 项通过，external-provider 公共调用程序通过；独立 Android consumer host 13 项通过，release/R8 和 instrumentation Java 编译通过，未运行设备。Android 消费端曾因 SDK 的 Buffer 返回类型使 position(...).put(...) 无法编译，拆开语句后通过，断言不变。R8 留有既有 Kotlin metadata 版本警告，不宣称无警告或设备兼容实测。

R-JDK-MAIN-A-DOC：独立复核确认执行 owner 两文件未改、内部故障与清理断言未削弱。DOC01 指出 inputs 文档误带入后续 BTF spill 段落，已删除；BTF candidate store 与 token store 增量未迁入。新 Javadoc 参数／返回说明补齐，最终 Javadoc 成功、0 警告，纯注释变更未重跑行为测试。Sony 5.10／5.15 使用原 25 项请求得到完整报告，分别 exit 1／0、terminal=completed；5.10 缺失输出不伪装为全部命中。输入 SHA256、请求 SHA256、A 产物身份和完整 JSON 在持久 evidence/jdk-input-main-20261228；B 将对照全部报告字段。A gate 已通过，开始 B。

### B 私有实现迁入（M 级，A gate 后）

只复用上述两处 production 增量：8×64 KiB 原始页号缓存与 hot/spare，填充成功后发布；unsignedInt 同页读取与越界 sentinel；TokenPart 环内复用；延迟名称工厂固定捕获值。定位索引与 emit 的独立读取保留；无全局缓存/统一扫描器。直接复用 A 的 readInto/JDK 存储，不另造抽象。验证两类对应测试、受影响 embedded/preparation 正确性及可用的同批真实输入；若无匹配真实输入则明确 NOT_RUN，不外推性能。A 未通过不得提前写入 B。

R-JDK-MAIN-B-PASS：按批准来源精确迁入四文件，内容与 b4377ba 对应文件完全一致。IndexedImageBytesTest 6 项、EmbeddedScalarReadTest 3 项、SymbolProviderTest 的 15 项受影响用例共 24 项全部通过，0 失败／错误／跳过。覆盖跨页与大偏移、unsigned 边界、直接填充与失败不发布、页重用、旧／新编码、token 长度、取消及关闭优先级；未重跑 A 已通过且不受影响的行为门。B 只修改两个 production 文件，无生产配额，缓存容量控制驻留工作集而不截断输入或结果。ExtractionExecution、ExtractionResourceScope、LayoutTokenStore 与 main 字节一致；A 后的 8 个 Java 注释收尾文件与 A 本地 sources artifact 非注释 token 一致。

R-JDK-MAIN-AB-REAL：请求 SHA256 和两镜像／产物 SHA256 绑定在 [持久证据目录](~/.codex/builds/KernelSymbolExtractor/evidence/jdk-input-main-20261228) 的 A-identity.json／B-identity.json。Sony 5.10 与 5.15 各 25 项完整 JSON 分别 98,466／242,588 bytes，A/B 逐字节一致，terminal 均 completed；5.10 保留 exit 1 的未全命中状态，5.15 exit 0。5.15 完整 BTF 流 1,874 条、330,528 bytes，含 621 个 TypeBegin／TypeEnd、592 个 Member，A/B SHA256 均 57969225424743a34e6f1918f75a489a85848784a7f706dcc6543bf922b7fa3f。公开扫描仍分别构建 provider LayoutTokenStore 和 RecordProtocolSink validator，完成时核对完整 summary，不共享 token store；两个成功流均关闭且临时目录为空。记录边界观测到两轮相同的 95,650 bytes／2 文件临时占用，该数字不声明捕获所有时刻的峰值。

单次默认堆观测（未强制 GC／未调堆）：5.10 CLI 1.79→1.16 秒、RSS 1305.6→285.4 MiB；5.15 CLI 2.79→1.56 秒、RSS 1316.7→428.3 MiB；5.15 完整流 4.98→3.85 秒、RSS 1722.1→1700.6 MiB。完整流计时含记录边界磁盘观测开销，样本各一次，仅说明本次运行，没有统计稳定性或设备性能声明。具体比较见 comparison.json、public-stream-validation.json 和原始日志。

R-JDK-MAIN-AB-PROBE：历史 SonyStream 的 debug 模式引用后续工作树才有的 scanPreparedBtfWithMetrics，A/B 均在反射查找失败，产出的空流不能作为等价证明。根因确定为测量入口不匹配，未向产品补接口／迁入 #3；改用同一既有工具的公开 scan 模式，获得上述非空完整流和成功终态。失败日志保留为 A-stream.log／B-stream.log，成功证据使用 A-public-stream.*／B-public-stream.*。未将未运行的设备测试记为通过，未发布 Maven 或合并本分支。

沿革：R-JDK-MAIN-AB-APPROVED 用户已明确批准 A→B；生产不新增额度，debug 只观测，保留格式/范围/算术检查。现有 CLI 快照额度与后续 readInto 视图精简属于 C，不混入本批；#8 新 token quota 不迁入。工程规范默认预算与用户裁定冲突按既有例外执行，不重新询问同一许可。独立接合审查已通过，用户批准无需重复请求。

## 功能 PR 合并与 1.1.0 文档收口

### MERGE-1.1.0-SLEIGH 修复批次

用户批准逐项区分过时测试与实现缺陷，修复后只复验受影响测试，通过后合并并继续优化。取代上一轮暂停调查入口，保留局部证据合同、无生产额度、显式未知／失败和返回关系的原要求。按 M 级既有合同缺陷修复；生产范围限 `LocalTargetSearch`、`SemanticPatternRuntime`，测试限 SLEIGH 规则场景及其公共断言，不修改公共模型、资源 owner 或引入新调度层。

设计：静态目标地址只用于调度，不能用一次地址访问抹去尚未解释的汇合状态；只有语义充分性或实际工作耗尽可结束。局部非命中保留 UNKNOWN／不完整，不升级成全域不存在；值断言保留唯一值、可用策略、完整证据及物理映射，非完整结果还必须具备已闭合 LocalSupport。事件后的未访问故障不强制继续取证，事件前／相关路径上已遇到的故障仍使结果 FAILED。不加步数额度，不把未知写成不存在，不改变可具体执行的有限计数循环。具体实现与验证结果在完成后补记。

定位修正：初步考虑把持续递推识别为 UNKNOWN，随后核对既有“无额度不保证有限时间完成”合同及 `SemanticCodeSession.DEBUG_LIMITS`，不新增任意回边停止语义。旧测试把增长状态在有限时间返回 UNKNOWN 当成必然，实际依赖已取消的生产工作额度。保留可闭合覆盖循环的 false 断言，增长场景改为在真实回边注入调用者中断，严格断言取消异常、保留中断和 owner 全部关闭；不声称解决任意循环的自动收敛。

门禁沿革：第一轮 16 项中 13 通过、3 失败，根因为默认一来源足够时测试仍要求穷尽冲突及旧输出原因；将冲突场景显式请求两处独立支持。第二轮仅重跑 3 项并加入取消场景，2 通过、2 失败后按第 2 节停批回查：实际局部前沿耗尽可合法 `complete=true`，而另一路 UNKNOWN 不应否决合格局部正证据。保留精确两偏移和冲突断言；补上真实遇到的 decoder 失败必须阻断输出的反例，不把这两种状态混为一谈。

参考对照：沿用 [angr 的状态分组／停止分类](https://docs.angr.io/en/latest/core-concepts/pathgroups.html) 区分 active、完成与失败；搜索优先级不等于语义闭合。其 [state options](https://docs.angr.io/en/latest/appendix/options.html) 将保守近似、unsupported resilience 与精确 symbolic 分开。本库复用现有 Visit／LocalSupport／UNKNOWN，无需引入 Python runtime 或第二个状态框架，不采用路径次数上限、fake return 或无约束成功替代。测试必须同时验证保留候选和拒绝伪否定，确保局部停止的差异写进证据。

逐项结论（下列均为 `SleighRulesIntegrationTest` 方法）：

| 原失败场景 | 分类与保留的判据 |
|---|---|
| `booleanMasksKeepBothOperandsAndBranchPolarities`、`selectedValuesKeepTheirGuardAndUnselectedArmSeparate`、`constantXorConditionsAgreeWithConcreteModularValues`、`isolatedBitSlicesCompareWithScalarsAtSignedAndUnsignedBoundaries`、`widenedConstantProductsKeepUnsignedOrderAndExactRounding` | 过时覆盖断言；原边界值／双极性组合、独立具体运算 oracle、精确偏移和非命中候选为空全部保留，局部未穷尽须给明确原因。 |
| `admittedCalleeSystemRegisterWritesRemainAfterReturn`、`interpretedCalleeRetainsActualVolatileAndPlatformRegisters`、`perCpuBaseIsNotTheTaskArgument` | 过时覆盖断言；实际写值及错误根对象仍不得生成候选，正确输入的值及物理证据仍精确核对。 |
| `symbolicCapturedReadAndContiguousSliceOrdersHaveWitnessesButDisjointMaskRemainsUnknown`、`constantComparisonDomainsExcludeImpossibleUnsignedAndSignedEdges`、`alignedMasksRetainFreshReadsAndUseAcyclicWitnesses` | 过时覆盖断言／value helper 误要求全域覆盖；保留新鲜读取、边界、不可满足路径和稀疏掩码未知的断言，不完整成功额外核验闭合 LocalSupport。 |
| `pointerCheckClosesBeforeTrapButDereferenceKeepsRecoveryUnknown` | 过时后缀原因断言；保留精确位移和局部证据，额外断言 trap PC 未进入取证 trace。 |
| `predicateFailureClearsEarlierEventWitness`（改名为 `predicateFailureOnRequiredPathFailsButUnvisitedSuffixDoesNot`） | 原故障注入在局部成功后的 RET；增加必经事件故障必须 FAILED／候选为空的反例，后缀故障仅在实际访问时有意义。 |
| `outputSelectionDistinguishesMissingPredicateScopesFromFalseAndOpenCode` | 过时选值合同；合格局部结果对应 ORIGINAL_USABLE，缺失／UNKNOWN 路由仍完整保留；相反值仍 CONFLICT，真实 decoder 失败阻断默认及显式选值。 |
| `terminalSuffixKeepsRuleVisibleReadsAndExcludedCallInputs`、`constraintsThroughDeadValuesPreserveBothFeasibleOffsetsAtAJoin` | 显式请求两处独立支持，保留全部两个偏移及 CONFLICT；默认一来源足够不要求穷尽。前者同时覆盖实现缺陷：一次地址访问不得清除另一汇合状态。生产仅删除静态目标耗尽时清空 pending 的七行，不引入整函数验证。 |

关闭结果：原 16 项和增长循环取消场景共 17 项，加上 `inferenceLocalSupportDoesNotRequireReturnCoverage`、`inferenceIndependentSitesSatisfyPolicyAndRepeatedSiteDoesNot`，共 19 个不同场景最终通过，0 未关闭失败／错误／跳过。分批为 13/16、2/4、4/4 通过；只重跑失败及新增／受影响场景，已通过且代码不再受影响的 13 项未重复。使用 JDK 21 Gradle、Temurin 17.0.21.1+2 和 `:engine:sleighTest --tests '*SleighRulesIntegrationTest.<对应方法>'`；末轮 exit 0，diff 检查通过。旧完整 suite 的中断记录仍为未完成，不声称全量 suite、真实镜像或 Android 已验证。功能阻断按局部合同关闭，可合并 #9；任意持续递推自动收敛未被承诺或实现。

用户要求先合并 PR #9 与 #10，重点检查注释和文档，再继续优化；两项功能归入 Maven 1.1.0，调用者文档按正式版本表述。本批在独立集成工作树合并，保留原 main 与所有性能工作树；授权必要的本地提交、PR 分支更新及远端合并，取代以下历史批次的禁止合并条款，不执行 Maven 上传或 tag。

按 M 级集成整理，沿用现有文档职责和已批准的两项功能合同；解决双语概念说明及版本说明冲突，统一版本、样例依赖与新增类型的 `@since 1.1.0`。不改变运行语义、公共签名或资源 owner，不重新设计管线。两项功能各自的设计与验证记录保留在下方。只运行组合后受影响的测试、Javadoc 和链接检查；实际 Maven 发布、GitHub release 和设备状态不由文档措辞推导。

本批验证：engine 定向 48 通过、0 失败／错误／跳过；CLI CodecTest 24 通过、0 失败／错误／跳过；Javadoc 成功且无 warning；异步双来源示例输出 `0x1020`、`8`；692 个相对链接／锚点有效；13 个 Java 文件非注释 token 不变。Gradle／engine test 使用 JDK 21，SLEIGH／CLI test 使用已安装的 Temurin 17.0.21.1+2。未重复 Android、真实镜像或性能验证。

阻断 MERGE-1.1.0-SLEIGH：扩大到现有 SLEIGH suite 后，已落盘 XML 为 44 通过、16 失败、0 错误、1 跳过；本轮未完成，不能作为全量结果。线程栈确认 `laterOverwriteProofCanForgetOldValuesButNotALiveRecurrence` 持续在 `solveConditions` 展开，执行者终止测试 JVM（exit 143），没有加入生产额度或调整生产堆。失败包括旧 `complete=true` 断言与局部搜索的 `code.search_not_exhausted` 分歧、开放 Code 自动选择和事件之后故障的期望分歧。`perCpuBaseIsNotTheTaskArgument`、`admittedCalleeSystemRegisterWritesRemainAfterReturn` 在合并树及 PR #9 工作树既有编译产物上同样失败；后者只是只读定位，不冒充本批重新构建验证。源码 `SemanticPatternRuntime.Leaf.advance/process` 明确会在局部目标耗尽／无后续目标时保留不完整，现有测试仍要求穷尽；尚不能把全部 16 项统一归为过时断言或产品缺陷。

按 AGENTS.md 第 2、7 节暂停 PR #9 合并和后续优化；关闭条件是逐项对照已批准的局部证据合同，修正实际缺陷或有证据地更新测试，并只复验受影响场景。用户的合并授权不解释为越过已知失败。PR #10 独立功能已有门禁与本批异步验证，于本批合入远端 main，合并提交 `bdd6acb8ffbd9228f4a34733daddd6a22ac69e7a`。1.1.0 文档和版本准备保留在 PR #9 集成修订中；Maven 上传及 release 未执行。

## Code AST/解析能力分支接入

当前裁定：性能优化停止；用户要求将能力和性能优化分支分开。此项取代上一版“性能依赖随能力一起迁入”的范围，不修改公共AST/DSL，不推导规则、不发布、不加独立审查。

| 分支 | 内容 |
|---|---|
| `codex/code-ast-parsing`（PR #9，基于main `070ef2a`） | 通用AST、Java/Kotlin DSL、CLI模型解析、SLEIGH运算语义、条件求解能力、捕获/原子/内存域、局部推测及证据终态 |
| `codex/code-runtime-performance`（叠加于能力分支） | 持久共享状态、惰性条件图、选择性区域合并、依赖结算释放、活跃性投影、DFS后备调度、跨状态计算/求解/规范化缓存及配套测试 |

能力分支使用普通集合复制状态、显式展开条件组合，不做上述跨状态复用。条件求解的支持范围和必要的读取身份规范化保留；局部目标定位、支持充分时完成和覆盖未闭合但可用属于推测语义，保留在能力分支。未知标量臂的保守解释也属于语义能力，不与已知互补区域的性能合并混淆。两分支都保持生产无工作额度、取消检查和显式未知报告。

```mermaid
flowchart LR
    AST[AST / Java / Kotlin / CLI] --> Semantic[SLEIGH与条件解释]
    Semantic --> Inference[局部支持与证据终态]
    Perf[性能分支: 共享 / 缓存 / 合并 / 释放] -.内部实现增量.-> Semantic
```

来源为 `codex/sony-5.10-rules-research` 的已实现改动；原树及main工作树的既有未提交改动完整保留。Sony规则/真实报告、profiler记录、Princess/KSMT PoC及研究工程规范不纳入本分支。研究历史位于原树 `docs/analysis/kernel-5.10-rules/`，不冒充新分支测试。

验证：本次使用研究阶段既有 `/tmp/kse-r15da-tests.gradle`，仅将测试JVM启动为本机已安装的JDK 21，不改项目Gradle。相关源码/测试编译通过；AST/DSL与证据22、CLI codec24、SLEIGH/条件解释57，共103项通过，失败0、错误0、跳过0；`git diff --check`通过。标准JDK 17验证仍未运行，不声称Android或真实镜像性能已重测。首次定向运行暴露一项缓存命中测试尚未迁走，随后将其与缓存实现一并迁至性能分支，能力断言未放宽。

Git沿革：`8c99bc4`及PR #9最初包含必要执行闭包；本批追加拆分提交，不重写或强推已发布的分支历史。性能分支以拆分后的能力提交为基线，差异只恢复既有性能实现；不是新的性能优化。

### PR #9 调用者文档修订

按用户确认的文档评估推进，沿用 main 的教程、任务指南、合同参考和版本说明分工。

1. 修复样例引用和见证说明，恢复布尔事件写法，核对构造限制。
2. 用合成输入演示第一条 PRIO 规则，复用现有多来源、地址、捕获和原子关系，补充请求和结果对照。
3. 同步中英文导航与迁移说明，按实际调用核对样例、CLI 和链接。仅修改文档、样例和注释，保留现有运行语义。

本批完成。中英文规则指南和地址样例对应的 6 段 Java、5 段 Kotlin 在补入导入与外围函数后编译通过。273 个相对链接及锚点有效。使用本地 CLI 在合成输入上得到 PRIO 48、修改后 52、缺符号时无候选，捕获与原子尝试均得到 48。地址组合请求通过解析并在缺符号时生成报告，未确认三个目标的实际命中。未重跑真实镜像、Android 或性能测试。

### PR #9 文档整理

用户要求按已提交main的文档标准补齐。以 `origin/main=070ef2a` 的documentation-standards及现有读者路径为准，不引入主工作树未提交改动。按M级文档整理：指南保留Java/Kotlin任务步骤，新增双语规则合同承载AST/作用域/捕获/原子/内存前提/CLI节点；同步结果、证据、CLI、导航和兼容说明。原研究细节保留在研究分支及Git历史，不再混入调用者样例。公共API源码只补Javadoc，声明和可执行token不变；不改实现或新增合同，不触发独立设计审查。

沿用main已登记的统一教程/任务指南/合同参考划分，不新建站点、验证task或重复schema。作者沿Java/Kotlin/CLI入口核对可用性、覆盖、条件域、构造失败及资源说明；节点标签/字段直接对照现有codec注册。验证仅含相对链接与锚点、双语节点表、Java非注释token一致性、Javadoc及diff检查；不重跑功能、Android或性能测试。状态：完成。309个相对链接/锚点有效；中英文各39个节点字段与codec一致；7个Java文件非注释token不变；`:engine:javadoc`成功且0 warning；diff检查通过。本批未重跑功能测试，前述103项结果属于能力拆分验证。

以下为main基线的历史计划，不代表当前分支仍在推进其中的工作。

## 历史状态与整理批次

R-ASYNC-01 基于 `070ef2a`，分支为 `codex/async-progress-design`。
用户已批准修订同步限制、设计与实现。A1 至 A3 已完成，见 [PR #10](https://github.com/NickJi2019/KernelSymbolExtractor/pull/10)。
本批不包含原工作树中其他批次的未提交变更，不涉及合并、打标签或发布。

| 工作 | 当前状态与权威入口 |
|---|---|
| Java SLEIGH、统一AST／DSL、predicate | 已实现并完成适用本地门；见下方J2、P1记录及[规则指南](../guides/code-rules_ZH.md) |
| 请求／报告JSON、CLI、自动输出选择 | 已完成；见C1／C2及[CLI指南](../guides/cli_ZH.md) |
| 1.0.0发布收尾 | 两库已发布；T14 已按原 d463c44 补齐 GitHub Release 和四附件，未重复 Maven 上传。 |
| 当前实现 | R-ASYNC-01：A1／A2／A3 完成；engine、Java17 与 API31 release consumer 实际结果见本节沿革。其他历史批次不在本工作树推进。 |

整理沿革 T1-20261226-01：用户要求“先代码和文档整理”。按M级文档结构整理、S级机械代码排版实施：范围为CLI生产Java、输出投影与独立性分组Java、双语CONTRIBUTING／模块边界／发布及规则指南、工程规范和本计划。动机是新增代码密集语句不易阅读，旧两模块／无SDK／0.1.0本地consumer说明与实现不符，历史R1暂停容易误读。沿既有文档规范的读者路径分工：CONTRIBUTING拥有构建和验证导航，模块边界拥有结构图，规则／CLI指南拥有使用合同，计划拥有状态与实际证据；只复用既有机制，不新增库或抽象。代码仅格式化，不优化imports或重写算法；验证Java token一致、diff与内部链接，语义token有差异即先定位。发布、签名修复、CI改动、新规则和独立审查不在本批；不自动commit或push。

合并沿革 MAIN-20261226-01：用户在P1／C1／C2完成后明确要求“合并到main”，授权保存当前开发线所需的本地提交及main合并，取代前述各批实施期间禁止commit／merge的限制；不授权push、tag或发布。目标为canonical checkout的本地main，合并前工作树干净且main为当前研究分支祖先，采用fast-forward保留全部已有历史。当前Java SLEIGH、predicate、CLI、输出选择及对应构建／文档一起纳入；实际验证沿用下方已完成门，无合并冲突时不重复同一源码的全量测试。独立审查沿用户既有豁免保持WAIVED；R1签名验收和远端CI仍未通过／未执行，不将本地合并写成1.0.0可发布证明。提交与合并身份由Git历史记录。

整理纠正 T1-GRADLE-01：用户指出新增Gradle存在大量不必要验证并要求删除，立即暂停排版，取代T1“构建任务不变”的范围限制。删除code-consumer-verification.gradle.kts的手写publication staging／manifest重复哈希／GPG再验签／嵌套Gradle空缓存包装，删除android-consumer-runtime.gradle.kts的自建AVD流程，删除CLI固定依赖重复扫描、普通打包前runtime反射／jdeps扫描及sample重复manifest检查。标准maven-publish拥有本地Consumer仓库输出，Gradle signing拥有签名，consumer直接用标准test／assembleRelease／connectedReleaseAndroidTest；不增加第二层包装，不改变坐标、版本、签名身份和实际测试。沿既有Gradle插件机制收敛owner，保留固定SLEIGH输入、适配锚点、许可、运行时边界和外置clean保护。旧verifySignedReleaseArtifacts失败记录保留为历史，不再作为已删除工具的发布阻断；实际签名及远端发布仍须成功，不能由删除检查得出PASS。同步workflow与双语维护者入口；只验证受影响配置、任务图和标准本地产物／consumer路径，不重复设备全量测试，不发布。

整理纠正 T2-VENDOR-01：用户删除SLEIGH相关和engine／android／cli构建脚本，要求先思考直接引入源码，取代T1继续构建／文档收尾入口。保留已暂存删除和其它改动，停止后续consumer任务；删除前T1组合构建已退出0，不代表删除后的工作树可构建。当前仅评估固定Java runtime源码纳入KSE内部源目录、源码层消除宿主依赖、标准Java17编译及固定SLA资源；尚未批准或实施导入。官方独立库[提议3652](https://github.com/NationalSecurityAgency/ghidra/issues/3652)仍为Future，[SoftwareModeling构建](https://github.com/NationalSecurityAgency/ghidra/blob/master/Ghidra/Framework/SoftwareModeling/build.gradle)带Project／Graph依赖。已有固定源码清单186文件、37614行，是调查起点而非独立编译闭包。缓存官方AARCH64.sla为495266 bytes／SHA256 `7d48076e27f5cd81d24be3dbbf21ea2e5cc3b84f9559e03e6446908d19f804c5`，不同于旧已验证资源495279 bytes／`4413de530fd253a480416a1e10a7b503dcc868fbfdff6a7a6f42035d306486df`；不得静默互换或移用旧语义PASS。

## R-ASYNC-01 · 异步调用、进度读取与多来源自动并行

### 现状与基线

在 `070ef2a`，`KernelExtractors.extractConfigured` 逐个准备来源，调用 `KernelAnalyzer.analyzePrepared`，最后由 `ExtractionResourceScope` 清理资源。
`PreparedResources` 按线程登记借用，`OperationCheckpoint` 检查当前线程中断。解码器和 `SemanticCodeSession` 不能跨线程共享。
同一 `ArtifactSource` 的多次读取未必得到同一版本，它也不保证并发安全。Android 最低 API 为 31。

### 目标与范围

保留同步调用，为 `KernelExtractors` 和配置规则的 `KernelExtractor` 增加异步调用和只读进度。两者自动并行处理独立来源。
继续使用 `KernelSource`、`FactQuery`、`CodeRuleSet` 和现有归并逻辑。显式准备分析、直接调用提供者、流式扫描、外部 `ProviderCall` 和纯归并沿用原串行路径。
不扩展设备树绑定或 `textImageOffsets`，不引入新模块、依赖、规则、发布坐标、UI 框架或 CLI 进度协议。

### 参考项目与设计选择

| 概念／一手来源 | 可复用机制 | 本设计对照、差异与不直接复用原因 |
|---|---|---|
| [Java 17 Future](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/Future.html)：等待、取消、完成 | 阻塞等待与安全发布的语义；内部标准并发原语 | 不把 Future.cancel 后的 done 当资源清理完成。公开 task 的 terminal 必须等 join／清理；直接 Future 缺少阶段进度且取消完成语义不匹配，不实现 Future、不暴露可 complete 的 CompletableFuture。 |
| [ThreadPoolExecutor](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/ThreadPoolExecutor.html)：并发上限、队列与拒绝 | 直接使用 JDK executor、completion queue／condition、join；不造线程框架 | 每次任务独占有限 worker，协调器只提交当前可运行的有限工作；不使用 commonPool、无界提交或 CallerRunsPolicy，避免提交线程执行提取和 worker 等自己的子任务。 |
| [Volatility 3 layer](https://volatility3.readthedocs.io/en/stable/volatility3.framework.interfaces.layers.html) 与 [plugin](https://volatility3.readthedocs.io/en/stable/volatility3.framework.interfaces.plugins.html)：依赖、销毁、扫描线程安全与进度 | 依赖决定可运行顺序、能力不等于线程安全、进度与分析结果分离 | 进度投影采用 immutable snapshot，不让 worker 执行用户 UI callback；不直接复用 Python context／plugin 或引入 Python runtime。现有 KSE resource owner、FactDependencyGraph 已覆盖相应职责；不增加 layer registry。 |
| [Android ThreadPoolExecutor](https://developer.android.com/reference/java/util/concurrent/ThreadPoolExecutor)：平台能力 | 平台线程和标准并发库在 API 31 范围内可用 | JVM／ART 共用 engine 实现，不新增 Android 调度器、不依赖虚拟线程、协程或 WorkManager；文档可用性不当作设备验证。 |

沿用既有资源作用域、按线程借用和查询依赖图。工作线程只暂存待归并的证据，协调器维护唯一账本。
任务在所有使用者退出后公布结果，工作线程无需等待自己提交的子任务或执行界面回调。

### 公共 API

同步 `extract` 保留原签名、阻塞行为、返回类型和异常类别。异步重载返回 `ExtractionTask`。
[API 索引](../reference/api_ZH.md)链接到方法签名和 Javadoc，[调用指南](../guides/async-extraction_ZH.md)说明进度、取消和输入生命周期。

| 操作 | 边界 |
|---|---|
| 提交 | 校验模型，复制来源列表和查询数组，按对象身份去重来源。此时不打开输入。后台 `openRead()` 固定本次读取的字节。 |
| 启动失败 | 无效参数同步抛 `ModelConstructionException`。提交线程已中断时保留中断标记，抛准备阶段取消异常。协调线程启动失败同步报告 `resource.execution_start_failed`，此时还未读源。 |
| 启动成功 | 即使任务已结束也返回句柄。工作线程启动失败通过任务报告，之前已开始的读取须先收束。 |
| 等待 | 可多次或并发等待同一份报告。等待被中断时清除等待线程的中断标记，任务继续执行。禁止任务线程等待自己。 |
| 关闭 | 任务自动清理。显式关闭会请求取消并等待清理，恢复等待期间的中断标记，只重新抛出清理失败。 |

### 执行过程与资源生命周期

```mermaid
flowchart TD
    Sync[同步 extract] --> Run[单次任务协调器]
    Async[异步 extractAsync] --> Task[任务句柄]
    Task --> Run
    Run --> Prepare[有界独立来源准备]
    Prepare --> Plan[封存步骤和依赖]
    Plan --> Base[按来源分组的基础 provider]
    Base --> Ledger[协调器唯一观测账本]
    Ledger --> Derived[DeviceTree 后 PhysicalLayout / StaticData 后 Code]
    Derived --> Ledger
    Ledger --> Merge[唯一终态报告投影]
    Merge --> Cleanup[停止调度、等待线程退出并清理资源]
    Cleanup --> Terminal[原子发布终态及结果]
    Run --> Progress[只读进度快照]
    Progress --> UI[调用者界面]
    Task --> Cancel[取消标记及中断]
    Cancel --> Cleanup
```

#### 调度与资源交接

1. 同步调用由调用线程协调，异步调用有专用协调线程。并行上限 P 取配置值和独立来源组数的较小值。P 为 1 时协调线程直接执行，其他情况用有界线程池，最多 P 个在途工作。相同 `ArtifactSource` 的描述符串行访问。
2. 准备成功后，工作线程先把资源持有者放入预分配的位置，再通知协调器。取消或失败不能丢失已准备的资源。未能交接时由准备线程关闭。
3. 来源内的基础分析串行，独立来源的 BTF 和符号分析可并行。每个线程自行借用和归还视图，在同一线程创建、使用和关闭解码器。协调器按输入、提供者和资源顺序调用 `FactDependencyGraph.record/merge`。
4. 收齐依赖证据再执行设备树、物理布局、初始化数据和 Code 分析。沿用原预算，不拆分单条规则、解码器或叠加层。
5. 停止调度后等待所有工作线程退出，再按输入逆序关闭已交接资源，最后发布终态。等待依靠完成事件和条件变量。解析和解压限制按来源计算，已准备的资源可能全部保留到归并结束。并行上限不能替代总内存预算。

#### 取消与失败

执行登记、取消和终态发布共用状态锁。取消中断所有正在执行的线程，包括正在准备或执行派生分析的协调线程。
进入清理时撤销执行登记，暂存并清除中断标记，清理后恢复。清理期间的新取消只登记请求。同步调用被中断时仍须等待退出并恢复中断标记。
若输入违反有界读取合同而永久阻塞，任务仍为 `RUNNING`，不能提前公布取消完成。

提供者可恢复的失败进入报告。遇到不可恢复的失败时停止派发并中断其余工作，按输入和步骤顺序选择已观察到的失败，未执行的步骤不生成诊断。
优先级依次为致命 `Error`、清理失败、提取失败、调用者取消、成功。清理时保留逆序遇到的首个失败，其余作为受抑制异常。
异常终态没有部分报告。每次等待或关闭都为普通异常生成独立实例，避免自抑制。致命错误保留原类别，关闭不再重复抛出。

### 进度计算

`ExtractionProgress` 在状态变化时发布不可变快照。界面可能跳过中间版本，读取不推动执行。阶段与结果独立，清理期间仍为 `RUNNING`。
每个去重来源准备完成计一步。准备结束后总步数固定为来源数、分析步数、一次归并和一次清理之和。没有适用分析的来源直接标记为 `FINISHED`。
来源进度保留首次输入索引，只计算其分析步骤。跨来源共享步骤只计入整体进度。快照不保存路径、输入字节、异常文本或报告。

按依赖判定跳过的步骤计为已处理。失败或取消未执行的步骤不补计数，准备失败时总步数可能始终未知。
只有生成报告并成功清理才能完成全部计数。长步骤内部没有连续百分比，进度不能用来估算耗时。

### 兼容性与改动清单

同步调用默认可在工作线程读取来源。需要调用线程亲和性时将同步并行度设为 1。异步调用的等待沿用原提取异常。
输入和查询稳定时，报告顺序与完成先后无关。提前终止可能使并行与串行观察到的错误集合不同。

| 文件／位置（均相对仓库） | 设计／实现职责 |
|---|---|
| `AGENTS.md`、本节 | 本轮修订约束与唯一活动设计、沿革、批准状态和本图。 |
| `engine/src/main/java/.../KernelExtractors.java`、`KernelExtractor.java` | 新入口／options 重载，原 validation 与 exception 映射提取共用；同步复用任务协调逻辑。 |
| `engine/src/main/java/.../api/execution/` | 新增 ExtractionTask、ExtractionOptions、ExtractionProgress、SourceProgress 和三个状态／阶段 enum；不可变数据与 Javadoc。 |
| `engine/src/main/java/.../internal/session/` | 单次执行 owner／调度实现；复用 ExtractionResourceScope、FactDependencyGraph，不增加第二投影器。 |
| `engine/src/main/java/.../KernelAnalyzer.java` | 提取既有 prepared 步骤与依赖阶段供内部调度，公开 prepared 入口继续原串行调用，原失败分类不复制。 |
| `engine/src/main/kotlin/.../internal/session/SourceReader.kt` | 仅核对／调整 cancellation checkpoint 接线与过时 caller-thread 注释；不重写 reader。 |
| `engine/src/main/java/.../api/resource/ArtifactSource.java`、`KernelInput.java` | 说明高层 source 线程／提交快照边界，去除将所有输入限定为阻塞调用的过时表述；不增加 source SPI 方法。 |
| `engine/src/test/`、`samples/java-consumer`、`samples/android-consumer` | 在既有测试／consumer 内验证新合同；不新建验证模块／脚本。 |
| `docs/reference/`、`docs/guides/`、`docs/development/module-boundaries.md`／`module-boundaries_ZH.md`、后续 release notes | 提供调用指南、运行时结构图和兼容性说明。 |

### 验证矩阵

| 行为／风险 | 实施时的判据 |
|---|---|
| 同步兼容及异步入参快照 | 原调用／异常测试；列表／数组提交后修改不影响任务；重复 root 只 open 一次、重复 query 保持原去重；无输入 I/O 阻塞启动。 |
| 自动并行与容量 | 用 latch 控制的两个独立来源证明同时进入 preparation／基础 provider；超过 P 的输入不超过 P 在途；多个独立来源且 P=1 时顺序与 source 调用线程身份保持原同步 caller（异步为协调线程）；同 ArtifactSource 多 descriptor 不并发。使用事件断言，不用耗时阈值自证。 |
| 依赖与确定性 | 人为颠倒完成顺序，BTF／Symbol／StaticData／Code 的已知候选、证据顺序及冲突与串行一致；单来源 decoder 与 borrow 不跨线程；缺失依赖不提前计算。 |
| 进度 | 准备未知分母、封存分母、0 个适用分析步骤、多个来源、跳过、硬失败、取消；revision／完成数单调、快照字段一致；读取无 I/O，失败／取消不补 100%，终态与结果可见性一致。 |
| 取消／join／清理 | 派发前、prepare 中、Ready 交接、分析、归并、清理及终态竞争；单来源长 source 步骤及多来源后的协调器 Code 阶段分别用事件控制验证 interrupt 到达下一 checkpoint；close 重复、多 waiter、等待中断不取消任务；所有成功 lease 恰关一次，失败槽不遗失，无 worker 在终态后读资源。 |
| 失败与资源 | 协调线程启动失败无打开源；首个／后续 worker 启动失败经任务终态暴露、已打开源仍完整清理；try-with-resources 中 await 与 close 同时 cleanup 失败不发生 self-suppression；soft provider failure 不取消其它源；并行硬失败、close failure、受控分配失败，验证优先级和无 partial report；source 阻塞违约不报告假终态。 |
| Java／Android API | 既有固定 staging 坐标的 isolated Java 与 API31 Android consumer 增加最小异步＋进度＋取消＋多来源案例；标准构建、受影响 unit／resource 门；不重复无关发布／设备全量验证。 |

A1 验证任务生命周期，A2 验证调度与归并，A3 验证独立调用者与兼容性。以下为该实现批次的结果。

| 验证 | 通过 | 失败 | 错误 | 跳过 |
|---|---:|---:|---:|---:|
| 核心库测试 | 808 | 0 | 0 | 48 |
| Android 本地单元测试 | 22 | 0 | 0 | 3 |
| Java 17 独立调用 | 1 | 0 | 0 | 0 |
| API 31 模拟器，release 与 R8 | 1 | 0 | 0 | 0 |

### 设计审批与实现沿革

R-ASYNC-CONFLICT-01：原 AGENTS §4 禁止异步与进度读取，提出冲突后暂停实现。用户批准保留同步入口并修订限制，先在独立工作树设计。
新增的返回后资源生命周期和并行内存压力由终态清理、单任务并行上限和对应测试约束。

作者沿同步、异步、取消和资源释放路径自检。独立设计审查与调用者审查要求明确协调线程取消、单线程行为和启动失败边界，并建议避免异常自抑制。
负责人按原条件核对 ASYNC-C2、CALLER-ASYNC-02，补齐线程登记、清理及两项事件验证后关闭 CALLER-ASYNC-01。
原独立审查者复核 ASYNC-C1、C3 后确认无阻断。设计审查未运行产品测试。

R-ASYNC-IMPLEMENT-01：用户随后批准最终设计与实现。`ExtractionExecution` 管理执行、进度和调度，`ExtractionTaskAccess` 负责跨包构造任务。

R-ASYNC-PR-20261228：用户要求“提pr”，取代本批此前的 commit／push 限制；检查 origin/main 与本批基线均为 070ef2a，无需重做集成或产品验证。仅提交本工作树的 R-ASYNC 实现、测试与文档，canonical main 的其它未提交内容仍保留原处；PR 沿用下列实际测试结果，不作远端 CI 或发布通过声明。

R-ASYNC-A1-TEST-01：首轮定向测试在 test compile 停止，新增测试误用缺少 AddressSpace 的 symbol 工厂；未运行行为测试。已改用现有 STATIC_VIRTUAL 合同，不改产品 API。

R-ASYNC-A1-ROOT-01：连续两次定向 gate 未通过后停批定位：第二次实际 18 tests／17 pass／1 failure／0 error／0 skip，根因为新增测试把可写 ByteBuffer 传给要求只读窗口的 ByteChunk.copyOf，触发正确的 input.source_contract；已修 fixture，不放宽源合同。两次均为测试调用未对齐既有 API，核对 AddressSpace 与只读输入后恢复 A1 验证，未进入 A2。

R-ASYNC-A1-PASS：修正 fixture 后同一定向命令 exit0，18 pass／0 failure／0 error／0 skip；覆盖原 direct API 15 项及新生命周期 3 项。A1 仅串行纵向路径通过，进入 A2 来源调度与真实步骤进度，不宣称完整功能已验收。

R-ASYNC-A2-TEST-01：首轮定向 143 tests／133 pass／1 failure／0 error／9 skip。唯一失败为旧顺序测试要求第一源完成准备后再出现第二源故障，默认并行不保证该时序；该基线显式 P=1 保持原判据，新增事件控制的并行准备／分析／取消／late owner 测试通过。补保留并行已观测其它硬失败为 suppressed，不以取消遮蔽硬失败。

R-ASYNC-A2-PASS：修正后原定向 143 tests／134 pass／0 failure／0 error／9 skip，exit0。补充协调器 Code 取消与线程创建故障注入后再完成 A2 最终门；skip 保持原测试平台假设，不改成 PASS。

R-ASYNC-A2-FINAL：加入协调器 Code 取消和 coordinator／后续worker启动失败后定向命令 exit0，146 tests／137 pass／0 failure／0 error／9 skip。进入 A3；现有 System.map、synthetic Code fixture 判据不外推真实 kernel 支持。

R-ASYNC-CALLER-IMPL-01：非作者实际调用阅读发现 reconciling 的取消异常会被 merge 的 RuntimeException 分类误吞；将取消检查移出仅包 graph.merge 的 try，保留实际报告无效分类。按原机械条件关闭，未扩大合同。

R-ASYNC-A3-IDENTITY：独立 consumer 仅使用本工作树 root build/consumer-repository 的新固定本地验证版本 `1.1.0-async-local.1`（CLI -PVERSION_NAME），不修改正式 VERSION_NAME，不覆盖已发布 1.0.0、不上传远端。正式下一版本仍由发布批次决定。

R-ASYNC-A3-ENGINE：`./gradlew :engine:test --console=plain` exit0，6m14s；77 suites，856 tests／808 pass／0 failure／0 error／48 skip。运行时为本机 JDK25，编译 target17；后续 Java17／ART consumer 分别给证据，不由本次 engine 门替代。JDK17 验证工具链使用官方 Temurin 17.0.21.1+2 macOS aarch64 tar，SHA256 `2a88ccb044a8fb00957be93245da6357c11b55717511509d147cbcc5d93b2109` 已核对，只解包到本工作树 root build/toolchains，不加入源码或发布物。

R-ASYNC-A3-ANDROID-01：首次 API31 connected consumer 在 instrumentation 初始化失败（ArtifactSource 原名不存在），尚未执行新行为。根因是新增测试直接引用受测 APK 中已被 R8 重命名的库类型；沿既有 CodeBackendSmoke 机制移动验证到 main 的 verifyAsync，仅 keep 该 consumer 入口，instrumentation 只调用入口，不保留整库或放宽 shrink。计划闭包包括既有 consumer proguard-rules.pro 的单方法增量。

R-ASYNC-A3-ANDROID-ROOT：同一 consumer gate 第二次在 compileReleaseJavaWithJavac 停止，未执行设备测试；停批核对移动后的 import／依赖闭包，根因为 main 原文件未导入 AddressSpace 和 KernelExtractionCancelledException。补齐这两个显式 import；无 junit 进入 main、无公共库修改，继续原定 consumer 门。

R-ASYNC-A3-R8-01：修正 consumer 跨 APK 入口后，API31 实际运行 1 test／0 pass／1 failure／0 error／0 skip，取消构造路径触发 VerifyError。mapping 将 rd 定位到 ModelSupport$$ExternalSyntheticCheckNotZero0，将 lc 定位到 KernelExtractionCancelledException；其 enum 参数被 R8 改为 int，但合成方法中的 ModelConstructionException.Reason 引用未一致改写。官方 [EnumUnboxingTreeFixer](https://r8.googlesource.com/r8/+/866a41b9785e10c2009b9d21c5d89275cd740c9b/src/main/java/com/android/tools/r8/ir/optimize/enums/EnumUnboxingTreeFixer.java)说明由 checkNotNull 克隆 int checkNotZero 的机制，与 mapping 对应；不是 source/算法错误。拟在现有 engine 资源 `META-INF/proguard/kse-sleigh.pro` 加只限定 ModelSupport.require(Object,String) 的禁优化保留规则，随 engine JAR 和既有 Android consumerProguardFiles 分发；允许重命名、不 keep 整库、不关闭 R8、不改 AGP/Kotlin/依赖。属已授权 API31 release 验收所必需的打包修复，加入本批文件闭包，公共合同／owner／坐标／许可／验收判据不变。作者核对 Java 不受规则影响，Android 从库产物读取，sample 不私藏该规则；定点 critic 后再实施验证。

R-ASYNC-A3-R8-APPROVAL：非作者 critic 定点核对 mapping、设备 XML、ModelSupport 和官方转换机制后，结论“可实施该定点打包修复；设计阻断 0”。只增加 require(Object,String) 的 -keepclassmembers,allowobfuscation，不加 allowoptimization；按已授权的原 API31 consumer 门验证。失败 APK SHA256 `3832584054ac87a1e6bcf94ac083f106ad56de0b867737dbe09e2008a6b48826`，R8 9.3.16，mapping hash `852d70c36706d17006276450b74c19b236bb457a5c427e63ad3513ed9f82e07e`；dexdump 显示 sget-object Reason.NULL_FIELD 后传入 int 参数。修复后的本地验证版本升为 `1.1.0-async-local.2`，保留 .1 不覆盖。

R-ASYNC-A3-PASS：最终 `1.1.0-async-local.2` 两库标准 Consumer repository 发布任务 exit0（仅本地 staging，sign tasks SKIPPED，不作发布签名声明）；Java17 isolated `AsyncExtractionTest` 1 pass／0 failure／0 error／0 skip，Android API31 arm64 emulator 的 release/R8 `AsyncExtractionInstrumentedTest` 1 pass／0 failure／0 error／0 skip。Android testDebugUnitTest 在同一生产代码上 25 tests／22 pass／0 failure／0 error／3 skip。API31 用 ANDROID_SERIAL 和 android.injected.device.serial 均指定 emulator-5554，仅选择新增 async instrumented class，未运行其它实体设备。R8 最终 configuration.txt 确认 ModelSupport.require 规则从库产物合入；正常多来源／进度与取消路径通过，R8 元数据 warning 仍由既有工具链产生，不当作失败或新工具链兼容承诺。

验证命令：Gradle 使用本机 JDK21，Android 设置现有 ANDROID_HOME；本地 staging 为 `:engine:publishAllPublicationsToConsumerRepository :android:publishAllPublicationsToConsumerRepository -PVERSION_NAME=1.1.0-async-local.2`；Java consumer 为 `-p samples/java-consumer -PkseVersion=1.1.0-async-local.2 -PstagedRepository=<本工作树>/build/consumer-repository -Porg.gradle.java.installations.paths=<本工作树>/build/toolchains/jdk-17.0.21.1+2/Contents/Home test --tests '*AsyncExtractionTest'`；Android consumer 同一 kseVersion／stagedRepository，执行 `connectedReleaseAndroidTest -Pandroid.injected.device.serial=emulator-5554 -Pandroid.testInstrumentationRunnerArguments.class=io.github.nickji2019.kernelsymbolextractor.sample.android.AsyncExtractionInstrumentedTest`。这些路径为本次可再生验证输出，不是 production 配置。

最终本地 JAR SHA256 `28a72efec66c36fced2a58e9fe06ad42a1077996c0604754a85e245363b515e6`；AAR SHA256 `3511f1212973d891438e1f96f78fb4ad3417873c210847b6484651bc14bafd0d`。最后仅增加 consumer shrink 规则及 consumer 入口修正，未改变已跑完整 engine 回归的 Java/Kotlin 生产逻辑，故未重复 6m14s 的全 engine 门。最终 diff whitespace、文档本地链接检查通过。

R-ASYNC-COMPLETE：A1／A2／A3 已完成。作者沿同步、异步、UI 只读快照、取消／后台 await／close、源生命周期核对最终交付；非作者 caller 发现的归并前取消误分类按指定条件关闭，R8 定点设计审查无阻断且实际门通过。实现已提交至 PR #10，尚未发布，正式版本仍未分配。步骤级进度不宣称单步骤连续百分比或性能加速；真实 kernel 镜像／实体设备支持没有本批新增证据。

R-ASYNC-DOC-01：用户要求按 main 的文档规范更新 PR #10。沿用[文档规范](../development/documentation-standards.md)中 SQLAlchemy 的统一导航和 Diátaxis 的任务分工。
文档首页和 API 索引链接到同一份双语指南，指南演示进度和取消，版本说明记录升级影响，模块边界保留执行关系。
复用首次查询的输入和快照适配器，不增加示例工程或依赖。验证双语链接、Java 17 示例和差异格式，产品合同与上述测试结论不变。

R-ASYNC-DOC-02（M）：用户批准按调用者路径修订文档并更新 PR #10。原指南把并行度配置放在首例，百分比可能提前显示 100%，且未演示界面退出。
沿用 DOC-01 的参考和分工，按同步迁移、进度与取消、示例、Javadoc、兼容性和验证整理。复用现有 Java 与 Android 示例资源，发布版教程仍用 1.0.0。
验证示例、边界状态、导航和生成文档，核对 Java 变更仅含注释。不改公开合同、实现或构建依赖。

DOC-02 验证（2026-12-28）：`:engine:javadoc :android:javaDocReleaseJar`、`:engine:test --tests '*ExtractionTaskTest'` 均退出 0，任务测试 9 通过、0 失败、0 错误、0 跳过。
仅在本地仓库生成 `1.1.0-async-docs.1`，签名跳过。按指南运行 Java 17 独立测试，1 通过、0 失败、0 错误、0 跳过。
Java 17 编译运行指南片段，双来源输出 `0x1020` 和 `8`。8 组快照显示检查通过，覆盖未知总数、运行中、200/201、取消请求和四种终态。
Android Activity 片段按 Java 17、SDK 37 编译通过，界面交互未实测。9 个 Java 文件去除 Javadoc 后与 `fe3a117` 相同。双语链接和差异格式检查通过。

R-ASYNC-DOC-03（M）：用户要求修正复审发现的示例问题。取代 DOC-02 用独立调用测试演示双来源查询的做法，保留原测试作为构建验证。
沿用首次查询教程的命令与源码对应方式，在 `samples/first-symbol/async` 复用输入和快照方法。`:engine` 通过独立示例源集和 JavaExec 运行，逐项输出查询结果。
沿用 Android View 的主线程更新、Handler 移除回调和现有 AndroidX 仪器测试，示例仅编入 `:android` 的 androidTest。取消按钮读当前任务，界面按版本刷新，后台取得结果后统一显示。
界面刷新与库内调度分离，不引入新依赖或改动发布源集。双语指南链接源码，维护者入口保留本地验证。核对构建任务图、正常与部分缺失输出、取消、切换任务和页面退出。

DOC-03 验证（2026-12-28）：JDK 21 下 `./gradlew -q :engine:runAsyncExample` 及两组缺失名称参数均退出 0。默认输出 `0x1020`、`8`，缺失符号时保留类型大小，缺失类型时保留符号地址。
`:android:connectedDebugAndroidTest` 仅选 `example.LookupUiTest`，API 31 模拟器上 6 通过、0 失败、0 错误、0 跳过。主线程创建真实控件，测试按钮取消、退出取消、迟到结果、快速切换和准备失败。200/201 使用构造的清理阶段快照，未测试完整 Activity 导航。
核对示例任务图及 `:engine:javadoc :engine:jar :android:assembleRelease`，构建退出 0。JAR 和 AAR 的 classes.jar 均不含示例类。未改正式版本或发布产物。

## 待设计需求：CLI 双入口、源码辅助规则生成与可选预索引

### R-INDEX-01 · 可选预索引与后续查询（路线图，未批准实现）

当前普通提取只围绕本次请求及必要依赖工作。用户提出的[可选预索引与交互查询](../ROADMAP_ZH.md#可选预索引与交互查询)留待后续设计，支持先建索引再提出新查询，并考虑流式返回匹配项。本条不改变当前准备阶段、资源生命周期或公开接口，也不要求普通提取为未来查询保留数据。

### R-TUI-01 · 参数调用与交互终端并存（已记录，未批准实现）

用户要求保留：现有 extract 参数／JSON 请求入口服务脚本，另提供显式 `kse tui` 终端应用，加载／组织请求、绑定输入、浏览候选／冲突／证据、保存请求和导出同一 JSON 报告。两者复用现有请求／执行／输出 owner，不改核心库 API；无参数交互启动行为待定。JLine、Lanterna、Mordant 的调查是候选比较，不是依赖选定或 Android 支持声明。Android API31 的真实 TTY／raw mode／终端恢复／信号能力需要按实际选型处理。当前仅保留需求，不新增依赖、模块、TUI 或测试／CI 流程。

### R-SOURCE-01 · 源码辅助 Code 规则生成（路线图，未批准实现）

对外发展方向统一维护于[公开路线图](../ROADMAP_ZH.md)，由中英文项目 README 和文档首页链接。覆盖固定源码／编译上下文生成现有 AST、GKI 自动定位、选定厂商源码匹配、全树目标与多 caller 发现，最终沿既有 Code provider 返回报告。

源码辅助生成尚未实施。首批目标限已有 PRIO、PID/TGID 样例，沿用 AST／DSL、Java API、请求／报告和空 builtin。

R-SOURCE-ROADMAP-20261226-01 按用户要求，将内部草稿改为 README 直达的双语功能清单，参考 [Neovim](https://neovim.io/roadmap/) 的短条目和 [Bun](https://github.com/oven-sh/bun/issues/159) 的分组勾选框，省去工程流程与未定排期。

## P-PLUGIN-01 · KSE 的 LS 适配插件接入（设计草案）

P-PLUGIN-01-SINGLE：用户确定一个 LS 适配插件、普通提取和源码生成两个入口，LLVM 按需依赖；取代此前安装单元待定。已补齐安装依赖、入口构造、返回与生成验证边界，KSE 扩展保持独立。本批不改集成实现。提交设计随下述 AOT CI 批次保存，先前不提交限制由本次 CI／prerelease 授权替代。

用户授权查看现有宿主 SDK 与 LLVM 设计，并设计本仓库维护的 LS 适配插件，不改实现。唯一设计正文为[KSE 的 LS 适配插件接入](extractor-plugin-integration.md)。普通提取与可选源码生成采用独立入口，核心库不依赖 LS 插件 SDK，工具链经 LS 普通本地 Operation 使用。

本轮已读取宿主当前工作树的 API、真实插件样例、SDK 构建及最新精确图设计。具体 LLVM 插件和工具能力实现未找到，SDK 与类型来源图仍在施工，不能按旧 ZIP／Felix／透明远程 Operation 路径冻结接入。首批普通提取可独立推进，实际 SDK 发布版本、类型闭包、资源租约及后续 LLVM 合同需在对应实施批核对。独立审查沿用户既有豁免，插件批只作者自检与文档检查，不构建或修改宿主；文档随 AOT 批次提交。

P-PLUGIN-01-20261226 用户说明宿主在施工，要求按复用工具链方向先设计。由只适用于主机的生成设想调整为按实际执行环境适配，CLI／直接引用库与插件调用分开接线；没有新增生产合同或能力声明。

P-PLUGIN-01-NAMING 用户要求区分 LS 插件与 KSE 插件。适配工件明确归为 LS 插件，provider／解码后端／规则明确归为 KSE 库级扩展，源码生成逻辑与 LS 工具链调用分开。撤回“独立生成入口必然单独安装”的预设，安装单元待实际 SDK 依赖粒度决定。

## AOT-01 · CLI Native Image 试验（已结束）

曾用 GraalVM Community 25.0.1 完成 macOS／Linux ARM64 与 x86_64、Windows x86_64 五平台编译及既有 PRIO／PID／TGID 合成输入验证；Windows ARM64 未支持。[成功 CI 52048162028](https://github.com/NickJi2019/KernelSymbolExtractor/actions/runs/52048162028) 总耗时 7 分 03 秒。试验不代表真实内核覆盖。

AOT-01-REMOVE：用户要求“测试完了，把 aot 删了”。移除 AOT workflow、Gradle 任务、反射配置生成器和发行包测试中的 native 分支，删除 aot-2-1 prerelease／标签及两轮 CI 的 AOT 附件；保留历史 CI 日志和本条试验结论。普通 JVM／Android CLI、Maven、LS 适配插件设计不变。此次仅机械移除，核对原 JVM 文件与试验前一致，不新增构建或验证流程。

## T14 · 补齐原提交的 1.0.0 GitHub Release（已完成）

T14-APPROVAL-01：用户明确授权按原发布提交 d463c443c19e5adc32ceef719c8a9aecb54af452 补 GitHub Release、上传四附件；禁止重复 Maven 上传或新增流程。Central 两库 1.0.0 已公开可下载，JAR／AAR 直接下载原始发布 bytes 并与仓库 checksum 对应。CLI ZIP 使用 detached release worktree 的原提交，仅执行 :cli:distZip :cli-android:distZip，exit0；无测试或 Maven task。Release notes 明示 CLI 重新构建，不宣称与原 CI 临时 ZIP 字节相同。

实际 Release：https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v1.0.0 ，正式 published、非 draft／prerelease；v1.0.0 tag 指向原 d463c44。四附件 state=uploaded，GitHub 返回的 SHA256：

| 附件 | SHA256 |
|---|---|
| kernel-symbol-extractor-1.0.0.jar | da430a0e09d52f6b3d18eca282412ca86ec2cc15e44f59d2aa72386dddec52d5 |
| kernel-symbol-extractor-android-1.0.0.aar | 683a32e10216bdff60a2c3fd643ac6b4f41ad51ee5aeeed10027a7056fa39c29 |
| kse-1.0.0.zip | dec869879791f2e1b40cae0ee40a67837c9dda33957fc34c9cd5c1f4ffb133e1 |
| kse-android-1.0.0.zip | 4717daf13937f6407b548054cf207ededabfa67f2f18f9cf628cba176942d89d |

建 tag 自动触发原提交的 push workflow 52010647667，立即取消；job 160811957325 确认在 setup-android 阶段 cancelled，Maven 上传步骤 skipped，未重复上传。恢复工作没有增加任何 workflow 或构建验证流程。Release worktree 保留于 /Users/nickji/.codex/worktrees/kse-release-1.0.0/KernelSymbolExtractor，主工作树代码未变。

## T13 · Release 403 的标签时机修正（已实施）

T13-ERROR-01：用户报告发布错误。只读查看 run 52008985283（d463c44）：CLI 构建成功，库签名／Central 与 GitHub Packages 上传步骤成功；Central 部署 83071b27-5249-4c55-b0f9-6a0c196f80d2 已接收、状态 publishing，最终 softprops 创建 v1.0.0 Release 返回 403 Resource not accessible by integration。日志明确 GITHUB_TOKEN 有 Contents:write／Packages:write，不是缺 contents 权限。运行结束时 main 已到 e9b3f11，目标提交相对 main 包含已删除 build.yml；GitHub 官方 Releases API 说明这类自动建 tag 需要 workflow 修改权限，而内置 GITHUB_TOKEN 无法取得。未发现 v1.0.0 tag／Release；两个 Central 1.0.0 POM 当前公开 HTTP404，不能把上传接受写成公开分发已完成。

依据 https://docs.github.com/en/rest/releases/releases 的权限合同，手动 main 发布在构建／Maven 上传前即用当前 GITHUB_SHA 创建并推送固定版本 tag；tag 触发／手动选择 tag 时沿既有 tag。最终 Release 使用已存在的同一 tag，避免在长构建后为旧提交补建 tag；权限问题会在上传前失败。仍为单 job Ubuntu，不新增验证门、PAT 或自动重试发布。修正随 main 提交推送，不创建实际 tag，不重跑 run 或 Maven 上传；此次 1.0.0 需先确认 Central 实际部署状态，再只补 GitHub Release，不能重发同版。

## T12 · 删除独立自动 build workflow（已实施）

T12-CORRECTION-01：用户指出只构建、不发布且不保存产物的独立 build 没有当前用途；删除 build.yml，不保留作为编译检查的替代入口。发布流程本身拥有实际打包，继续单 job Ubuntu，保持仅手动／v* 标签触发。普通 main 推送／PR 不再启动构建，不增加测试、验证或 artifact 流程。双语发布说明同步，历史 T10／T11 的普通构建描述由本节取代。随既有 main 修正提交推送，不建标签、不触发发布。

## T11 · 单 job Ubuntu 发布（已实施）

T11-CORRECTION-01：用户指出双发布 job 和 macOS runner 的排队成本，立即修正；原 macOS 为早期 native 构建遗留，Java SLEIGH 正式路径已无 host native 构建要求。build／publish 均改 ubuntu-24.04，发布只保留一个 job，顺序完成 CLI ZIP、两库签名上传、四个 GitHub Release 附件。删除 upload/download-artifact 中转、跨 job outputs／needs 和单独 release job；同一 workspace 原路径直接交给已有 softprops action，保留准确版本和同名不覆盖。Maven Central／GitHub Packages 是两个实际仓库目的地，保留各自上传任务，不是两次发布到同一仓库。

沿用现有 Gradle／AGP／Java21 打包，不增加 runner 矩阵、任务、测试或验证流程。合并后的 publish job 具有 contents:write 和 packages:write；Secrets 仍只注入 Maven 上传步骤。双语说明删除独立重跑 release job 的旧指引。按既有 main 修正授权提交推送，不建标签、不触发实际发布。

T11-RESULT-01：build 与 publish runner 均为 ubuntu-24.04，发布 workflow 仅一个 job；附件直接使用同 workspace 的 JAR／AAR／两个 CLI ZIP，已移除 artifact 中转及跨 job 变量。双语操作说明同步。仅做 YAML 解析及 diff 静态核对，不运行 Gradle、测试或远端发布。本次为前述已授权 main 交付的 CI 配置修正，随提交推送；当前新配置的 Ubuntu 远端执行结果尚未取得。

## T10 · 去掉 CI 的重复验证（已实施）

T10-CORRECTION-01：用户指出推送后 CI 仍有大量 verify／test，立即修正实际 workflow 入口。此前只删 Gradle 自定义门，保留了 CI 的测试／consumer 前置步骤，未完整贯彻简化要求。发布 workflow 删除 engine／SLEIGH／Android／CLI test/check、本地 Consumer 仓库发布和两个独立 consumer 步骤；PR／main CI 改为普通四类产物构建，不再执行测试或上传测试报告。不新增替代验证门，不触发发布。

仅复用标准 :engine:jar、:android:assembleRelease、:cli:distZip、:cli-android:distZip；发布保留 CLI 打包、库 signing／Maven 上传和四个 Release 附件。移除只为兼容测试安装的 JDK17，Gradle 仍用 JDK21。双语发布说明同步；本批不运行 Gradle 或测试，仅解析改动 YAML 和检查 diff。

T10-RESULT-01：原 verify.yml 已改为 build.yml，仅调用普通产物构建；发布 workflow 的 test／check／Consumer 仓库及独立 consumer 步骤已删除。YAML 解析和 diff 检查通过，没有运行 Gradle 或测试。此为上一轮已授权 main 提交／推送的遗漏修正，随补充提交推送；不建标签、不手动运行发布。

## MAIN-20261226-02 · 保存并推送当前工作

用户授权将当前全部改动保存为提交并推送 main；不新增或重跑验证流程。保留已有本地提交和隔壁结构整理，使用普通 commit／fast-forward push，不 force push、不建 tag、不触发 workflow_dispatch。发布 workflow 只监听 v* 标签或手动触发；推送 main 可能运行仓库原有 Verify workflow，不等于发布。

规则工件问题仅提出后续建议，未实施新坐标或模块：待有经过验证、可独立维护的规则时，可将具体规则作为可选 Maven 工件，由 caller 显式依赖并传入 withCodeRules；核心不反向依赖规则包。当前 builtin 为空，不发布空工件，Android 5.10 ARM64 三规则仍留 samples。具体分类、版本兼容及工件身份留待实际规则范围确定后设计。

## T9 · 保留空 builtin 入口（已实施）

T9-CORRECTION-01：用户纠正 T8 的移除范围：builtin 机制及入口保留，但当前目录为空；已有 PRIO／PID／TGID 仅适用于 Android 5.10 ARM64，且未经广泛验证，因此暂时不纳入 builtin，继续留 samples。立即取代 T8 删除 builtin API／CLI 开关的执行入口，不恢复三规则。以后内部按实际需求细分，当前只保留私有 BuiltinCodeRules owner，不预建分类 API 或层级；沿用已有审查豁免、不发布。

恢复 `CodeRules.builtin()`→私有空目录，CLI includeBuiltins 缺省 false、true 时合并当前空目录；规范化请求展开后写 false 和实际 rules，与旧合同一致。schema 恢复布尔字段。sample Java／JSON 显式调用不变，README／规则指南／迁移说明注明平台范围和未广泛验证，不把针对 sample 的合成测试当作泛化支持。仅验证 CodeRuleModelTest 与相关 CLI 回归，不重复 SLEIGH、BTF、Android 或设备验证。

T9-RESULT-01：空 builtin API／私有目录及 CLI 开关／schema／规范化输出已恢复，samples 中三规则不回流正式实现。CodeRuleModelTest 13、CLI 26 共 39 通过，失败／错误／跳过均 0；覆盖目录为空且不可修改、includeBuiltins=true 仍为空、和显式 sample 合用时仅得到 sample 三条规则、非法布尔拒绝与读写规范化。样例 README／Java 注释及双语指南／迁移说明均注明仅 Android 5.10 ARM64、未经广泛验证，未来分类不预实现。未运行无关测试或设备矩阵，未发布／提交／推送。

## T8 · 规则由 samples 显式提供（已实施）

T8-APPROVAL-01：用户要求将内置规则从库代码移出，并立即纠正目录为 samples；不创建 examples。当时按移除未发布的 `CodeRules.builtin()`、私有 BuiltinCodeRules 和 CLI includeBuiltins 开关实施（现由 T9 恢复空入口），三条既有 PRIO／PID／TGID 规则原样迁到 `samples/code-rules`。不推导新规则、不发布，沿用已有独立审查豁免。更正生效于当前直接执行入口。

沿既有 CodeRuleSet／AST 的 caller-owned 规则边界及 samples/first-symbol 的共享示例源码模式：样例 Java owner 为 `example.TaskRules.create()`，普通公开 builders 构造原 AST；对应完整 CLI 请求 JSON 放在同一 sample 中，调用者显式提交 codeRules.rules。库／CLI 正式源码和 Maven 产物不包含样例或内核符号规则；engine／SLEIGH／CLI 测试以 test source dir 编译同一份 Java 示例，独立 consumer 用各自 test/main source dir 读取同一 sample，不创建规则副本或回退入口。Kotlin 既有 DSL 用例与 Java sample 比较同一 AST。CLI 的读写／schema 删除 includeBuiltins，旧字段按未知字段拒绝；报告布局及其余节点语义不变。当前版本尚未发布，API／wire 删除写入 1.0.0 迁移说明。

仅验证受影响 Code model/provider、SLEIGH、CLI 与打包及 API31 sample 请求，不运行 BTF、engine 全量或无关模块。Gradle 仅增加普通示例 test source/resource directories 和 consumer source dir；不新增测试任务、发布物或依赖。

```mermaid
flowchart LR
    Samples[samples/code-rules Java and JSON] --> Caller[Caller supplies CodeRuleSet or request]
    Caller --> Engine[Generic AST and engine]
    Caller --> CLI[CLI explicit codeRules.rules]
    Tests[Existing Code and CLI tests] --> Samples
```

T8-RESULT-01：三规则原样移至 `samples/code-rules/java/example/TaskRules.java`，完整显式 CLI 请求位于 `samples/code-rules/requests/task-offsets.json`，README 说明 caller 编译／绑定。Java 与 JSON 的 AST 一致性、Kotlin DSL 与 Java 示例一致性均由现有相关测试覆盖。移除 builtin API／实现及 CLI 开关，schema 与规范化请求同步删除字段；非法旧开关按未知字段拒绝。独立 Java／Android sample consumer 显式编译同一份 sample。1.0.0 迁移说明和双语指南／模块边界同步。历史章节内的 builtin 行为均以本节为准。

验证实际计数：Code model／evidence／provider／DSL 定向 32、SLEIGH 49、正式 JAR 3、CLI 26、JVM 分发 1，合计 111 通过，失败／错误／跳过均 0。两个 CLI ZIP 重新打包成功；生产 engine／CLI JAR 没有 sample 类，engine .class 不含原规则函数名，CLI schema 没有旧开关。API31 普通 shell 使用 checked-in sample JSON 完成文件输出（exit 0）：PRIO=132、PID=1560、TGID=1564。未运行 engine／BTF 全量、独立 Maven consumer 或 Android facade 测试；未新增规则、未发布／提交／推送。

## T7 · GitHub Release 的 CLI 附件（已实施）

T7-APPROVAL-01：用户授权将 JVM／Android shell CLI 发行包接入 GitHub Release 附件，Maven 仍只发 engine／android 两个库，Gradle 简单且先不发布。仅扩展现有 workflow 产物链及双语发布说明，沿用已有独立审查豁免；不改变坐标、版本、签名 owner、Maven 任务和现有验证范围。

沿用 Gradle application／distribution 的 `:cli:distZip`、`:cli-android:distZip`，以及已有 upload-artifact→download-artifact→softprops/action-gh-release 链路。构建 ZIP 在远端发布步骤前完成，原路径加入同次运行 `release-assets`，release job 用当前版本准确匹配四个附件，保留缺失匹配失败和同名不覆盖；不增加拷贝脚本、验证任务或插件。CLI 模块不启用 maven-publish，因此不进入 Central／GitHub Packages 的 Maven publication。只做两个标准 ZIP 打包和 workflow／路径静态核对，不运行无关测试或触发远端操作。

```mermaid
flowchart LR
    Libraries[engine JAR and Android AAR] --> Maven[Central and GitHub Packages]
    Libraries --> Assets[Same-run release-assets]
    JVM[cli distZip] --> Assets
    Android[cli-android distZip] --> Assets
    Assets --> Release[GitHub Release with four attachments]
```

T7-RESULT-01：现有发布 workflow 已在上传 Maven 前执行两个标准 distZip，四个当前版本附件通过同次 release-assets 传递，release job 明确包含两个 ZIP 且发布说明注明运行要求。双语 publishing 指南同步。`:cli:distZip :cli-android:distZip` exit 0，实际文件为 `cli/build/distributions/kse-1.0.0.zip`、`cli-android/build/distributions/kse-android-1.0.0.zip`；YAML 解析及四附件／任务／同次依赖静态核对通过，git diff --check 通过。首轮 DEX 因 iCloud 编号 class 失败，只清除已确认仓内、未跟踪的相关 build 副本后重建成功；未新增 Gradle 逻辑、依赖或验证任务。没有运行任何测试任务、Maven 上传或远端工作流，未提交／推送／tag／发布。

## T6 · CLI 直接输出（已实施）

T6-APPROVAL-01：用户明确要求输出直接写、保留不覆盖已有文件、删除临时报告／硬链接，输入快照不变；仅验证 CLI 与 Android shell，不发布。该决定取代 T5-SHELL-OUTPUT-01 及历史 C1b 的完整后可见保证，沿用已有审查豁免。复用 JDK/Android 标准 Files.newOutputStream(CREATE_NEW) 的原子创建语义，不增加依赖或 Gradle 任务。文件只在执行资源清理后打开，stdout 由 caller 拥有。输出失败可留下不完整文件／流，保留现场，不删改既有目标；写入开始后不重开、不覆盖，也不追加失败 JSON。

`Main` 先取得完成报告或具名失败封套，再打开唯一输出流；私有 `CliOutput` 只拥有新建文件流或借用 stdout。文件流关闭、stdout 仅 flush 并检查 PrintStream 错误；输入 SnapshotSources 不作修改。更新现有输出测试与双语使用说明；验证现有 CLI 测试及 API 31 shell 的三字段文件输出、第二次运行不覆盖、stdout 三条相关路径。

```mermaid
flowchart LR
    Input[Unchanged input snapshots] --> Execute[Existing extraction and cleanup]
    Execute --> Document[Completed report or failure envelope]
    Document --> File[CREATE_NEW file stream]
    Document --> Stdout[Borrowed stdout]
```

T6-RESULT-01：CLI 现有测试加输出失败不追加文档回归共 25 通过、0 失败／错误／跳过。Android shell 发行目录及 ZIP 构建成功。API 31 arm64 普通 adb shell：直接写文件 exit 0，PRIO=132、PID=1560、TGID=1564，三项 outputUsable=true；同一目标再次执行 exit 2／output.exists，前后完整字节一致；stdout 再执行 exit 0 并输出同一三字段结果。首轮 DEX 被再次出现的两个仓内 CLI build 编号副本阻断，确认未跟踪且无 symlink 后定点删除，再构建通过；没有增加 Gradle 检查或执行 clean。未运行 engine／BTF／Android facade 测试，输入快照源码不变，未发布／提交／推送。双语指南已同步直接写语义和部分文件限制。

## T5 · Android shell CLI（已实施）

T5-APPROVAL-01：用户授权 Android shell API 31+ CLI，共用现有请求／报告格式，Gradle 保持简单，仅做最小相关验证，不发布；沿用已有独立审查豁免，不启动额外审查。保留隔壁 T3／T4 的当前结构及改动。

复用 [AOSP app_process](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/cmds/app_process/app_main.cpp) 的 main／CLASSPATH 入口及 AGP 的普通 DEX 打包，不手写 D8／R8 流水线。新增仅打包的 `:cli-android` application 模块依赖 `:cli`，不依赖 Android facade；其 APK 是 DEX 和资源容器，发行目录改名为 `lib/kse.jar`，无需安装 App。Gradle distribution 插件拥有 `installDist`／`distZip`；薄 shell launcher 提供 API 检查、明确临时目录与 `app_process` 启动。无新 Maven 坐标或运行时库。AGP 自动完成语言 backport；实际 API 31 smoke 若暴露库 API 缺口，定点修正 CLI，不能把 minSdk 提高冒充支持。

`ModelNodes` 继续按既有显式字段清单登记有序文档节点，改用普通 public accessor 方法的返回类型／泛型及 canonical constructor，不使用 API 34 的 RecordComponent 元数据；同一 owner 同时驱动读写与 schema，字段顺序及 wire 格式不变。shell 的 `KSE_TMPDIR`（否则 TMPDIR／/data/local/tmp）只经启动参数配置本进程 java.io.tmpdir，CLI 拥有随机输入快照并在返回前清理；当前报告写入行为已由 T6 改为 CREATE_NEW 直接输出。只运行相关 CLI 回归和 API 31 上既有 PRIO／PID／TGID 请求到输出 smoke，不跑 BTF、engine 全量或 Android facade 测试。

```mermaid
flowchart LR
    CLI[Shared CLI and wire format] --> Engine[Engine and Java SLEIGH]
    Package[cli-android AGP packaging] --> CLI
    Package --> DEX[DEX and resources container]
    Launcher[Shell launcher] --> ART[app_process API 31+]
    DEX --> ART
    ART --> Main[Existing CLI Main]
```

T5-COMPAT-01：首次 CLI 测试被仓内 iCloud 编号 class 副本阻断，只清理已确认仓内、未跟踪的相关 build 副本；随后 24 项通过。API 31 smoke 两轮暴露 Path.of／Stream.toList 的库 API 缺口后暂停重试并检查调用链：统一将 CLI 路径构造改为 Paths.get，限长输入改为普通 read 循环，Stream.toList 改为 API 31 collector 并保留不可修改及 nullable 元素语义。没有引入 core-library desugaring 依赖或修改 engine。另移除发行 JAR 的只读文件权限设置，避免 Gradle installDist 无法覆盖自身产物；不恢复旧打包检查。

T5-RESULT-01：`:cli:test` 实际 24 通过、0 失败／错误／跳过；`:cli-android:installDist :cli-android:distZip` 成功。API 31 arm64 模拟器中 shell `--help` 及既有三字段请求到完整 `kse.report` JSON 成功（exit 0），PRIO=132、PID=1560、TGID=1564，三项 outputUsable 均为 true。原先的 API 34 record 元数据依赖已移除，无新增运行时依赖。未运行 engine／BTF／Android facade 测试、未运行设备矩阵或独立审查、未发布／提交／推送。

T5-SHELL-OUTPUT-01（历史，已由 T6 直接输出取代）：该模拟器的 shell SELinux 拒绝 file link，直接文件输出按原语义返回 cli.io／exit 3，不降低原子不覆盖合同。Android 用法默认 `--output -` 配合主机或设备 shell 重定向，同一请求和报告格式保持不变；caller-owned 重定向不声明原子可见性。权限足够时仍可使用原文件模式。对应双语指南已明确，验证不把这个权限失败写成通过。

## T3 内部职责整理

按用户确定的职责树迁移，保留 T2 的 SLA、来源许可、求值逻辑和公开签名。对照 Java ServiceLoader 的 SPI 与实现分离、Parnas 信息隐藏和无环依赖原则，服务注册跟随 SPI 的二进制名，适配状态归后端，第三方源码只引用叶子支持包。沿用现有源码集和打包任务，不引入依赖。规则目录用同包非公开类，测试共享数据移到测试源码。同步 Gradle 测试过滤、服务文件、R8 和双语文档。验证包路径、引用、公开签名、引擎测试和打包。公开模型解耦另行设计。

```mermaid
flowchart LR
    Code[internal.provider.code] --> SPI[internal.decoder]
    Adapter[decoder.sleigh] --> SPI
    Adapter --> Vendor[sleigh.vendor]
    Vendor --> Support[sleigh.support]
    Adapter --> Support
```

T3 验证：迁移前后 engine JAR 用 javap 对照非 internal 的公开类型及其 public/protected 描述符，排除 iCloud 编号副本后相同。541 个源码包路径匹配，160 个上游文件仅在 vendor，二进制和源码 JAR 均无旧后端目录。CLI 首轮受编号 class 干扰，清理本次模块生成目录中的编号副本后通过。首次 SLEIGH 任务缺少 JDK 17，显式指定本机 JDK 17 后通过。全量 engine 误包含无关 BTF 长测，已中止（143），不计为通过。定向测试 Code 35、SLEIGH 49、打包 3、CLI 24，合计 111 通过，失败／错误／跳过均为 0。Android assembleRelease 通过，未运行设备测试。未提交、推送或发布。

## T4 · 解除 api.code 与 api.fact 的直接双向引用（已实施）

**目标**：规则作者无需引用报告类型。保留强类型规则、候选证据、失败终态、依赖引用与 CLI 文档格式。范围仅限两个包之间的方向，不承诺整个 API 包图无环。T3 的内部移动不依赖本方案。公开变更已在 1.0.0 发布前获批。

**改前依赖与取舍**：`CodeTarget.matches(FactQuery)` 及两个实现依赖查询和作用域；`CodeRuleObservation` 还引用 `SupportingFact`。反向引用集中在 `CandidateEvidence`、`FactAttempt`、`FactGraph`。沿用项目现有 FactQuery/FactResult 类型配对。参考 [Parnas 的信息隐藏](https://www.cs.lafayette.edu/~gexia/cs301/resources/parnas.html) 与 [Android API 的包依赖原则](https://source.android.com/docs/setup/contribute/api-guidelines)，让查询一侧负责解释作用域，规则只声明目标。保留报告到规则的单向依赖，避免把任意实现或类型转换引入证据记录。另建 evidence 包后若它仍引用 SupportingFact，只会转移环。无需新框架或运行时注册。

```mermaid
flowchart LR
    Consumer[Java / DSL / CLI] --> Fact[api.fact 查询与报告]
    Consumer --> Code[api.code 规则与证明]
    Fact --> Code
    Provider[internal.provider.code] --> Fact
    Provider --> Code
```

1. `CodeTarget` 保持 sealed，`MemberTarget`、`PredicateTarget` 只保留不可变身份。三个类型移除 `matches(FactQuery)`，在 `FactQuery` 增加 `default boolean matchesCodeTarget(CodeTarget target)`。迁移 `target.matches(query)` 到 `query.matchesCodeTarget(target)`。沿用现有种类、字段及 kernelImage 作用域判断，其他查询或空目标返回 false。provider 选择仍由协调器负责。
2. 仅将 `CodeRuleObservation`（连同嵌套 Terminal）移至 `api.fact`，保留组件顺序、构造校验和依赖对象身份。`CodeWitnessSelection` 与其余不依赖报告的证明值留在 `api.code`。新记录提供两个包级校验方法。第一阶段由 `CandidateEvidence` 构造器传入 factKind 和 selection，核对种类、MATCH 终态、证明存在性和索引边界。第二阶段由 `FactGraph` 在组图时传入真实查询、候选值和 selection，核对目标、值类型、偏移基准和精确见证集合。来源、尝试关联、依赖可达性和图一致性留在图层。两阶段均不增加公开字段，不提前或延后原异常。保留原异常原因与字段路径，禁止通过重建记录丢失引用相等性。
3. 同批更新 `FactAttempt` 两个记录、`CodeRuleCoordinator`、`FactTargetProjection`、`OutputSelector`、CLI `ModelNodes` 和相关测试及双语迁移说明。CLI 保持 `code_rule_observation`、字段名、枚举及排序。现有 Java 调用需更改 import、匹配调用并重新编译；旧类名与方法描述符会失效，Optional 泛型擦除不能保证兼容。旧包不保留回指 fact 的别名。
4. 验收：扫描 Java/Kotlin 源码并以编译后的类依赖复核两包间只剩 fact → code，检查间接路径是否引入新环。对照改动前后公开签名清单，白名单仅含上述变化。覆盖两类目标的匹配与不匹配、作用域、同源重复与冲突、无值终态、错误索引、依赖与来源错配、合并及输出投影。运行 Java/Kotlin、打包和 Android 消费样例及 CLI JSON 金样对照。

T4 独立复审：首轮指出构造器缺少查询与值，已修订第 2 点为分阶段校验。复审确认阻断 0，用户随后授权实施 T4。

### 本地验证

- Java/Kotlin 源码和 JAR 的 `jdeps` 均确认两个包间只剩 `api.fact → api.code` 的直接引用。既有的 `CodeAddressMapping → ResourceOrigin` 让包图仍可经过 `api.resource` 回到 `api.fact`，例如 `StaticDataInput.AndroidBootWithFacts` 持有 `FactReport`。未调整资源接口。
- 对比前后 `javap -protected -s`，归一化观察记录及其嵌套类型的包名、移除三个旧匹配声明和新增一个默认方法后，其他公开签名与描述符差异为零。见[迁移说明](../release-notes/1.0.0_ZH.md)。
- 定向 engine 49、SLEIGH 49、打包测试 3、CLI 24、本地 Maven 消费端 Java 1 和 Android 13 全部通过。CLI 测试断言观察节点的有序字段与终态。Android 模块清理编号 class 后，消费端 Release APK 构建成功，R8 有 Kotlin 元数据解析警告。未运行设备测试，未签名发布 Maven 制品。

## Java SLEIGH 源码直接集成（T2）

T2-APPROVAL-01：用户明确批准必要Java SLEIGH源码直接引入，保留原SLA及公共合同，使用已有PRIO／PID／TGID验证，Gradle简单且不新增独立审查、不发布。取代T2仅评估和停止实现限制。固定上游仍为`8ca9077040cc43cd790babcfccf19475622a3e9a`，原SLA摘要保持`4413de530fd253a480416a1e10a7b503dcc868fbfdff6a7a6f42035d306486df`。直接维护必要源码和小范围源码适配，不在日常构建下载Ghidra、生成补丁、裁剪或改包名。

T2实施边界：`engine/src/sleigh/java`保存私有命名空间中的上游派生源码与现有runtime入口；`engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh`保存固定SLA、许可与来源；原adapter只调整内部类型接线，public api／DSL冻结。重新编写engine／android／cli的简洁模块脚本，发布元数据和坐标保留，不恢复已删的SLEIGH脚本或冗余gate；标准sourceSets、JavaCompile、Jar、JUnit、maven-publish承担各自职责。源码层移除GUI、数据库、初始化、语言编译等宿主依赖；遇到真正执行依赖则保留正确实现，不用空stub。取消、线程约束、预算和具名失败保留。构建期源码依赖调查只用于本次移植，结果为可直接阅读／编译的源码，不进入新的生成流水线。参考官方SoftwareModeling依赖结构与Apache-2.0条款：复用runtime实现与固定语义数据，不复用整个应用模块；来源和修改说明随源码及发布物保留。阶段依次为独立Java17编译、provider旧规则测试、JAR与Android标准构建／consumer验证；实际通过再记录，不沿用旧产物PASS。独立审查按用户要求WAIVED。

T2-COMPILE-01：前两轮源码编译失败后暂停扩展，定位根因：首轮暴露原bytecode裁剪隐藏的宿主字段／分支、内联常量和嵌套构造器差异；第二轮是迁移ContextCache.putInt时误匹配上游注释中的旧签名，形成重复片段。先定点清除该片段及收拢源码接口，再重试编译，不放宽错误或引入官方JAR兜底。

```mermaid
flowchart LR
  Source[Vendored Java sources] --> Compile[Standard Java 17 compilation]
  Compile --> Engine[Engine JAR and private SLEIGH adapter]
  SLA[Fixed validated SLA and notices] --> Engine
  Engine --> Rules[Existing AST DSL and provider]
  Engine --> Android[Android facade via same-version dependency]
```

T2-VERIFY-SCOPE-01：用户纠正“没动btf就别测了”，立即停止正在执行的 :engine:test 全量轮次；该轮测试进程按要求终止（exit 143），不记为通过或产品失败。后续仅运行既有 SLEIGH／PRIO／PID／TGID、正式打包及相关 consumer 测试，不再执行未改动的 BTF、Android facade 全量测试。

T2-PACKAGE-01：Android consumer 首轮 R8 因仓内既有 iCloud 空格数字 .class 副本报 duplicate class；只读核查 1011 个匹配项均为仓内 build 目录下未跟踪文件、无越界或 symlink，按 AGENTS.md §8 删除这些副本后重新打包。不新增 Gradle 检查、不做全目录 clean、不修改 BTF 源码或运行其测试。

T2-RETIRE-01：正式源码纳入后退役原 src/sleighRuntime 生成输入及仅由已删除脚本启动的 src/sleighOracle／src/sleighDifferentialTest，避免保留失效入口；历史源码仍可按 Git 提交查看，旧差分结果保留为历史，不计入本批验证。当前验证继续使用已有 sleighTest／packagedSleighTest 和标准 consumer 测试，无新增门禁脚本。

### T2 交付与验证（2026-12-26）

必要 Java SLEIGH 已直接纳入 `engine/src/sleigh/java`：160 个上游派生文件及 3 个 KSE wrapper，使用私有 `vendor` namespace；普通 `compileJava --release 17` 接回原 `SleighDecoderFactory`。源码头记录上游原路径，固定 revision、适配说明、LICENSE／NOTICE 及原 SLA 放在 `engine/src/main/resources/META-INF/kernel-symbol-extractor/sleigh/`，随 JAR／sources JAR 分发。SLA 仍为 495279 bytes，摘要见上方 T2-APPROVAL-01。只去除应用启动、数据库／compiler spec 等宿主依赖；不引入 Ghidra／Guava 运行时依赖，不新增规则。

旧四个 SLEIGH Gradle 脚本、源码生成输入和失效 JNI 对照入口已退役；新的 engine／android／cli 脚本保留标准编译、打包、发布插件和已有测试入口。CI 去掉 JDK 25、SLA 编译工具及源码准备步骤。没有新验证框架、独立审查或发布操作。公开 Java 文件已有排版改动经 token 比较与 HEAD 一致；AST、Kotlin DSL 和 builtin 规则未作功能修改。模块边界、双语构建／规则说明、release notes 及 NOTICE 已同步。

| 本批实际执行 | 通过 | 失败 | 错误 | 跳过 |
|---|---:|---:|---:|---:|
| `:engine:sleighTest`，含 Java/Kotlin DSL、PRIO、PID/TGID、既有 predicate 与失败／资源用例 | 49 | 0 | 0 | 0 |
| `:engine:packagedSleighTest`，正式 JAR、SPI、规则及并发上下文 | 3 | 0 | 0 | 0 |
| `:cli:distributionTest`，Java 17 上仓外发行包请求到报告完整路径 | 1 | 0 | 0 | 0 |
| Java 17 独立 Maven consumer，`test --tests '*CodeBackendSmokeTest'` | 1 | 0 | 0 | 0 |
| Android 独立 Maven consumer，API 31 arm64 模拟器，`connectedReleaseAndroidTest` 的 `CodeBackendInstrumentedTest` | 1 | 0 | 0 | 0 |

普通 `publishAllPublicationsToConsumerRepository` 只写仓内 `build/consumer-repository`；consumer 显式指定 `kseVersion=1.0.0` 和该目录，经 `--refresh-dependencies` 解析。Android 使用 release R8 构建。重复 class 清理后重新打包并重跑 JAR／CLI／consumer；最终 JAR、AAR 内无空格数字副本，sources JAR 包含全部 160 个派生 source 文件，engine／sources JAR 均包含来源许可及同一 SLA，无旧 shaded 类或 native 库。没有新增测试任务来实现这些核对。

| 本地最终产物 | SHA-256 |
|---|---|
| `kernel-symbol-extractor-1.0.0.jar` | `6cda09f62628276cb7aab692c2c003e63034d4ad6f7db79bd1b981b7e143d8bc` |
| `kernel-symbol-extractor-1.0.0-sources.jar` | `8e7eebea65e31a515b7c4df0a872862162ad51c79e65d2eda5b657455582e984` |
| `kernel-symbol-extractor-android-1.0.0.aar` | `5324b09737a5ffdde5e2a13087c04c372d24ff82f50f61c77cb2703f4ed1d2a6` |

BTF／engine 全量轮次已按用户纠正中止，不计入本批通过；Android facade 全量测试未运行。本批只声明上述既有合成输入和 API 31 模拟器 Code 路径，不声称真实内核镜像或实体设备端到端通过。Android R8 输出 Kotlin metadata 解析警告，但构建及 instrumentation 均退出 0；没有顺带升级工具链或处理无关警告。远端 CI、签名发布、Maven Central／GitHub 上传未执行；未 commit／push／tag。

## 统一请求／报告、CLI 与自动输出选择（C1／C2已完成，未发布）

C1-SCOPE-01：用户在P1进行中追加所有provider请求／输出结构化及自动序列化CLI，并明确“保持java调用api不变”。扩展目标已授权；本节给出新增wire/CLI边界供批准，不把目标授权写成尚未交付设计的批准。当时产品实现入口为P1；本轮已按P1→C1a→C1b→C2顺序完成实现与适用验证，不把新CLI混入predicate语义门。用户“不再独立审查”继续适用，独立审查WAIVED；作者自检、实际验证和设计批准保留。没有发布、commit、push或新增内置规则授权。

C1-OUTPUT-01：用户追加输出获取函数的自动选择开关，默认关闭，按投票置信度选择最可用值，算法待设计。此要求修订输出投影范围，不授权改变engine候选归并、`FactResult.usable()`或独立性判定；保留全部原始报告。开关属于caller输出投影，不由provider选择winner。具体算法未批准前不得实现临时多数票、first-success或默认值；算法设计不阻塞P1及关闭开关的完整序列化路径。

C1-OUTPUT-02：用户纠正“只附加推荐”方案，要求与冲突并列表达“冲突但仍有可用值”。取代C1-OUTPUT-01中仅推荐字段的输出语义：输出状态增加`CONFLICT_WITH_USABLE_VALUE`，与`CONFLICT`并列；原始FactReport仍保留CONFLICT，兼容现有Java API。自动选择成功时，输出层明确提供可用的selected candidate，而不是仅作展示建议；算法、准入条件及启用时的退出码仍待设计。

C2-DESIGN-01：用户要求设计自动选择算法，重点区分“相同值加无值”和“不同值并存”。算法草案见本页C2，取代此前DESIGN_PENDING的空白占位，仍为PROPOSED／NOT_IMPLEMENTED，不授权新增提取规则。明确选择规则和覆盖率分离；不能从缺符号自行推断内联／优化原因。独立审查继续WAIVED。

C2-APPROVAL-01：用户以“好”确认上轮算法与接入方向，取代上述待批准状态；批准时实现为NOT_IMPLEMENTED，当前实施与验证状态以本节C2-TEST记录为准。执行顺序P1→C1a→C1b→C2。C2实施前补齐新增输出入口逐文件合同；保持旧Java API行为、默认关闭和既有规则范围，不新增独立审查或发布动作。

### 基线与约束

现有`AnalysisRequest`／`FactQuery<T>`已经统一六个provider的十五类查询，`FactReport`统一结果、候选、支持事实及provider/source身份。Code规则另由`CodeRuleSet`配置；P1新增普通predicate查询。接入前没有CLI、JSON协议或序列化依赖；现已新增独立`:cli`。现有engine的进程内合同继续是语义权威。

“保持Java调用API不变”约束C1不修改现有方法签名、构造器、返回类型、异常、阻塞行为、provider SPI或Android入口，不给公共模型添加JSON注解，不迫使Java caller使用文档对象。P1原已授权的predicate增量仍按G2B实施；C1不会再要求一轮Java调用迁移。Java caller继续直接构造`FactQuery`、配置`CodeRuleSet`、获取`FactReport`。

请求是声明式语法树；报告是带共享引用的证据图，不强行展开成重复树。不同provider统一文档封套和节点标签，不把BTF、symbol、device-tree查询伪装为Code的指令匹配表达式，也不重写它们的提取器。

### 参考调查与设计回查

| 参考及一手来源 | 概念映射、复用与差异 |
|---|---|
| [Volatility 3 basics](https://volatility3.readthedocs.io/en/latest/basics.html)，configuration tree、TreeGrid、renderer | 复用配置／执行／输出分离；KSE保留已有typed Java模型和账本，不复制Python Context、automagic或插件运行时。TreeGrid适合展示，但不足以保存KSE支持事实、witness和来源身份，不能直接用表格取代报告图。无需引入其Python依赖或复制其许可代码。 |
| [Microsoft SARIF教程](https://github.com/microsoft/sarif-tutorials/blob/main/docs/2-Basics.md)，对象表与引用 | 复用文档内ID／引用以保留共享节点；不套用告警、严重级别及rule violation含义。KSE包含偏移、类型和设备树事实，不能用SARIF告警充当通用FactReport。只借鉴机制，不引入.NET SDK或外部格式承诺。 |
| [JSON Schema对象约束](https://json-schema.org/understanding-json-schema/reference/object)，[schema拆分](https://json-schema.org/understanding-json-schema/structuring) | 使用2020-12、带标签union、`$defs`和封闭属性约束帮助手写及编辑器校验；schema不替代Java构造校验、引用身份或执行时语义。runtime只读随包schema，不请求网络上的`$ref`。 |
| [Jackson Core](https://github.com/FasterXML/jackson-core)，streaming API与read/write constraints | 使用成熟JSON token parser/generator，避免自写JSON词法器；显式映射KSE字段，不使用按类名反射的多态反序列化。依赖仅进入CLI。具体固定版本、digest、Apache-2.0 notice及JDK17兼容在C1a依赖引入前登记，未核验不得新增依赖；不使用动态版本。 |

设计回查：以上分别落实到CLI单向依赖、report身份表、封闭schema和有界codec；没有新增provider registry、通用表达式语言、第二套reconciliation或格式fallback。现有独立性判定读取原Java对象，只序列化判定及证据，不因JSON对象内容相同合并来源或重新计票。

### 所有权与数据流

只新增一个`:cli` application模块，含CLI私有文档节点、codec及I/O adapter；暂不新增可发布serialization库或Maven坐标。CLI作为本库caller拥有文档协议、路径绑定、输入快照和输出文件。engine／Android均不依赖CLI或JSON库。新的schema revision只在CLI文档封套出现，不加入`AnalysisRequest`／`FactReport`。

```mermaid
flowchart LR
    Java[Existing Java / Kotlin callers] --> API[Existing typed API]
    JSON[Versioned request document] --> Codec[CLI bounded decoder]
    Bindings[CLI input bindings] --> Bind[CLI source and view binding]
    Codec --> Bind
    Bind --> API
    API --> Prepare[Existing resource preparation]
    Prepare --> Analyze[Existing analyzer and providers]
    Analyze --> Ledger[Existing FactReport and reconciliation]
    Ledger --> Java
    Ledger --> Encode[CLI report graph encoder]
    Ledger --> Selection[Optional typed output selection]
    Selection --> Encode
    Encode --> Output[Versioned JSON report]
```

请求document先解析为CLI私有不可变节点，然后绑定成现有`KernelSource`、`KernelInput`、`DeviceTreeChild/View`、`AnalysisRequest`和`CodeRuleSet`。每个source ID在一次调用内只绑定一次；引用同一ID复用同一对象。多个来源同核仍由caller保证；不同ID不自动证明独立性。

执行统一使用现有`KernelResources.prepare`及配置后的`KernelAnalyzer.analyzePrepared`。普通查询及Code沿原资源集合；设备树明确构造child→FdtBlob绑定，保留base及overlay顺序；ELF设备树用准确offset/size，不能取首项或猜活动overlay。缺失选择保留现有失败／无候选语义，不降级到另一棵树。需要映射的静态数据沿现有映射合同，不通过JSON引入隐式物理地址或虚拟地址转换。不要复用直接`extract`的空tree-binding调用来声称覆盖device-tree。

### 请求格式与手写示例（已实现）

命令为`kse extract --request request.json --input kernel=boot.img --input types=vmlinux.btf --output report.json`。文档保存source ID及声明，实际路径由CLI参数绑定，路径不回写报告；同一ID重复绑定、未知ID、缺少绑定均拒绝。输出`-`表示stdout，日志只走stderr。相对文件路径按进程cwd解释。

```json
{
  "format": "kse.request",
  "revision": 1,
  "sources": [
    {"id": "kernel", "kind": "android_boot"},
    {"id": "types", "kind": "raw_btf", "target": "aarch64_le"}
  ],
  "codeRules": {"includeBuiltins": true, "rules": []},
  "queries": [
    {
      "id": "prio",
      "kind": "member_offset",
      "scope": {"kind": "kernel_image"},
      "typeName": "task_struct",
      "memberPath": ["prio"],
      "providers": ["btf", "arm64_disassembly"],
      "verification": {"kind": "require_independent_families", "minimum": 2}
    }
  ]
}
```

该示例只请求已有PRIO并要求两个独立证据family；不承诺任意输入都能满足。builtin展开调用本版本`CodeRules.builtin()`，当前仅PRIO/PID/TGID；规范化输出携带展开后的规则，不把布尔开关作为完整规则证据。缺省不加载builtin，显式规则与builtin共同冻结到同一`CodeRuleSet`。

请求覆盖下表的全部现行变体；节点字段一一映射已有Java合同，不增加CLI专用查询语义。

| 范围 | 文档内容 |
|---|---|
| 查询 | MemberOffset、TypeSize、StructLayout、EnumValue、SymbolLookup、SymbolNeighbor、InitializedObject；八类device-tree/physical查询；P1 CodePredicate |
| provider | BTF、SYMBOL、STATIC_DATA、DEVICE_TREE、PHYSICAL_LAYOUT、ARM64_DISASSEMBLY，wire使用明确登记的小写snake_case标签，不编码ordinal |
| 来源 | 全部13个SourceKind；raw/sysfs BTF明确target，kallsyms明确地址空间；只绑定caller提供的文件，不主动读取proc/sysfs、设备或网络 |
| 视图 | kernel image/module scope；device-tree base/overlay、准确child索引或ELF范围；共享引用保留身份与顺序 |
| 规则 | 既有CodeRule及全部表达式／关系节点，加P1 predicate/Exists；变量在同一rule中按名字绑定；DSL lambda不序列化，冻结后的AST可序列化 |
| 策略 | 现有RequireIndependentFamilies及AllowIndependentRecipes；providers可省略以沿Java默认，显式空数组拒绝，避免误以为表示“不选provider” |

每个请求query ID唯一；完全相等的重复Java query在解码时拒绝并指出字段位置，不静默别名。不同verification/provider选择保留为不同查询。未知revision、kind、字段、重复JSON key、悬空source/view/variable引用和不适用字段均拒绝；不执行脚本、类名、外部include或远程schema。

64位地址／偏移／有符号数使用带类型的十进制字符串，避免超过JSON消费者安全整数范围；小型计数及索引用JSON整数，二进制属性用base64，true/false用JSON boolean。`false`、`null`、字段缺省、空候选和unknown严格区分。读取支持固定revision，写出当前revision；不声称canonical bytes或跨版本逐字节相同。

### 输出图、失败与资源合同

输出封套包括`format: kse.report`、revision、producer、规范化请求、规则、调用终态及report图。图包含全部requested results、supporting results、candidates及recovered candidates、query attempts、provider attempts、source attempts、diagnostics、typed values、locations／origin／mapping／recovery／damage、Code observation／proof／obligations／witness／selection；不压平为key→value，不丢弃不可用结果，输出选择不得修改原图的归并结果。

输出获取／投影入口增加`autoSelect`布尔选项，缺省为false。Java没有默认参数：原入口保留签名与行为，新重载显式接受开关，原入口等价于传false；若新增输出入口，则同时提供无开关和显式开关重载。不修改`FactReport.result(query)`的返回类型或原始结果，也不改变Java直接提取API。CLI对应可选`--auto-select`，不写时关闭；这不是query的verification policy，不能改变事实身份或执行结果。

输出层状态沿用原事实状态，并增加与`CONFLICT`并列的`CONFLICT_WITH_USABLE_VALUE`（wire标签`conflict_with_usable_value`）。关闭autoSelect，或开启后算法弃权时，冲突保持`CONFLICT`、无selected candidate、输出不可用。仅在显式开启且经已批准算法选出满足其准入条件的候选时，输出为`CONFLICT_WITH_USABLE_VALUE`、输出可用，并携带非空selected candidate引用和完整选择依据；该值必须来自原报告普通候选集合，不能编造值或将recovered candidate提升为正常候选。原始报告、所有冲突候选、完整性、`policySatisfied`及原`FactResult.usable()`仍保留，不把原CONFLICT改成VALUE。新增输出状态不加入原`FactState`枚举，避免破坏旧Java调用者穷举分派；只由新增输出投影合同表达。

新增状态表示“按显式选择策略可用，证据仍有冲突”，不是原查询已满足验证策略。输出可用性与原报告可用性分别命名和定义，不能用两个同名且语义不同的`usable`字段造成混淆。无冲突结果沿原语义处理；FAILED、INVALID、PARTIAL、未知或缺候选不能只因开启开关提升为此状态。算法未实现时显式开启返回具名`output.auto_selection_unsupported`（参数功能不支持，退出2），不能静默忽略开关、假称置信度或返回首个候选。

算法草案、计票和弃权门见下文C2。批准并实现前，启用路径仍返回暂不支持；不得提前把草案阈值写入生产。AGENTS.md §4及软件工程守则§3保留engine归并和consumer充分性判断的职责；守则§6禁止通过多数票掩盖冲突，本设计通过显式保留冲突的新输出状态和完整原报告遵守该边界。

身份节点按一次遍历分配文档内ID，用引用保留共享关系；以Java对象身份建立provider/source/origin等身份表，不能以`equals`或字段摘要去重。支持事实图共享节点也仅输出一次，避免递归展开造成膨胀。ID不是跨报告身份、同核证明或来源独立性声明。图导出只用公共访问器，不反射私有实现、不反序列化live资源；实际路径、镜像全文、句柄、temp路径和异常原文不得进入日志或报告。显式查询返回的typed bytes属于报告结果，可以编码；不能把整个输入作为调试附件输出。

本批是请求read/write与报告write，报告JSON可被外部程序消费；不增加JSON→FactReport导入／纯merge命令。输出是执行快照，不是可重新导入后直接信任的证据凭据。后续如需报告导入，必须单独定义身份重建、图校验及producer兼容，不能用本批writer的存在声明往返已支持。

默认关闭时退出码：0表示已写出完整文档且所有请求`usable()`；1表示已写出文档但至少一个事实不可用（含conflict/no-candidate/unknown/partial）；2表示参数／文档／绑定无效；3表示调用硬失败、I/O或cleanup失败；130表示取消。C2实现后显式开启时，0依据所有请求的`outputUsable`，并仍在JSON中区分VALUE与CONFLICT_WITH_USABLE_VALUE及原始report状态；硬失败／取消优先级不变。谓词false在符合相应策略时也是可用值。能写出时，硬失败用具名phase/reason封套，不伪造FactReport；报告失败与stdout管道中断不能冒充有效输出。stderr只含稳定code和文档位置／source ID，不附带原始异常消息。

请求预算在CLI内集中定义并测试边界：8MiB UTF-8、深度64、单字符串64KiB、sources最多64、queries最多1024；Code规则继续受现有AST更严格限制。报告writer按图表迭代写出、保留共享节点，不静默截断任何集合。预算拒绝返回具名错误，不产生看似完整的部分JSON文件。

CLI对输入只读，先做有界私有快照后再提供稳定ReadLease；普通文件读取有大小／总量上限（实现前按现有image与decompression上限对齐），不把读取前后mtime相同当作快照证明。快照固定后多次borrow读取同一字节；不声称捕获了caller源文件某一原子版本。CLI拥有快照及prepared资源：执行停止／join→关闭prepared／leases→删除私有快照→直接写报告（T6）；cleanup失败为硬失败。调用线程中断沿现有取消机制传播，CLI shutdown hook请求取消并等待收束，不使用轮询工作流。

输出文件在同目录临时文件完整写出后提交，不覆盖已存在目标；stdout只作为单一JSON流，失败时不补第二个JSON对象。输出目标不得与输入相同。临时文件失败清理；标准流由宿主拥有、不关闭。CLI打包用Gradle application distribution，当前只构建本地分发，不增加发布任务。

### C2 独立证据选择算法（已实现并验证）

**目标与边界。** 对同一typed query、scope和地址空间内的候选，区分可用证据、没有证据、证据冲突以及执行故障。数值相近不算相同，地址不做隐式转换，候选按现有FactValue语义精确比较。autoSelect=false保持旧行为；true才允许下面的输出投影。不改变原报告的state/complete/policySatisfied/usable，不推导新的字段或符号识别算法。

**参考与回查。** [GCC inline文档](https://gcc.gnu.org/onlinedocs/gcc/Inline.html)说明全部调用被内联且地址未使用时可以不产生独立函数汇编；因此独立符号缺失不必反对从其他调用者取得的字段值，但无法据此证明某个具体输入为何缺符号。[Volatility缺值类型](https://volatility3.readthedocs.io/en/stable/simple-plugin.html)区分unreadable/unparsable/not-applicable/not-available，复用“缺值附理由”的边界，不把缺值变为普通数值或false。[scikit-learn VotingClassifier](https://scikit-learn.org/stable/modules/generated/sklearn.ensemble.VotingClassifier.html)区分hard voting和依赖已校准分类器概率的soft voting；KSE没有已标定错误概率，不能把票比称为正确率。复用计票／概率的区分，不引入Python、训练模型或概率依赖。三项参考分别落实到缺失分类、独立组及可解释的非概率一致度，不复制外部代码或引入依赖。

**1. 先分类，不直接把attempt当票。** 当前`FactAttempt.State`有CANDIDATE/MISS/UNAVAILABLE/FAILED/SKIPPED/NO_INPUT；单靠枚举不足以判定是否完整检查。结合source/provider终态、typed reason、Code observation的coverage/obligations和支持事实分类，不能解析异常文本猜原因。

| 分类 | 例子与处理 |
|---|---|
| 已证实值 | 正常candidate、证据及必要依赖有效；提供一个确定值。候选仅存在于列表中尚不足以获得投票资格 |
| 可解释缺值 | 完整符号搜索未找到规则需要的函数、闭域规则不匹配、输入中明确没有相关元数据；弃权，不支持也不反对任何字段值，单列coverage gap |
| 不适用／未配置 | query不支持该provider、未请求的规则、没有对应来源；不参加投票，不计入已尝试路径覆盖率，单列未覆盖能力。CLI明确要求却未绑定文件仍是参数错误 |
| 开放未知 | 解码未知、截断、搜索预算耗尽、符号搜索不完整、无法确定callee／地址映射；不是反对票，但阻止自动消解其可能影响的查询。不得伪装成“优化导致缺失” |
| 硬失败／污染 | FAILED、INVALID、相关PARTIAL／recovered、取消、错误映射、损坏输入、关键依赖冲突；按原失败/污染语义保留，不通过投票修复 |
| 明确不同值 | 另一个合格candidate，计作真实分歧。predicate的已证明false也是值；MISSING/MISS不自动转为false |

缺值理由必须具备允许列表及结构化证据；无法解释的INCOMPLETE/UNAVAILABLE默认进入开放未知。部分内联只影响一个独立取证路径时可以弃权；若它使所选值自身所需的关系、callee或依赖无法验证，则该候选不合格。闭域“规则不匹配”是该规则没有证据，并不自动否定另一个规则的数值。

**2. 在全部候选之间一起去重。** 同一次物理观测的重复引用、同一helper、alias、同一规则换label和pure merge重复输入不得产生新票。复用`EvidenceIndependence`的保守合组：Code沿选中witness的实际binding sites（predicate沿完整physical support）、相同mapping与root身份判断；非Code沿现有family/recipe分组。分离未证就合组。不能为每个value单独合组，否则同一物理支持可能分别给两个值投票。

一个组只涉及一个合格值时投一票；一个组包含多个不同值时，记录为mixed组，不支持任何一个值，但保留一份分歧权重。mixed不是无值，不能从分母删除。共享依赖若只是相同且已验证的定位信息，不额外生成票；依赖本身冲突则进入前置阻断。Code每个recipe/函数的witness数量不是票数。

**3. 一致度与覆盖率分开。** 对有值证据的每个family f，令`n_f`为该family已去重且涉及值的组数（含mixed），`s_f(v)`为只支持v的组数。每个family总权重为1：

`agreement(v) = average_f(s_f(v) / n_f)`

family内部多个独立调用者可以交叉验证，但不能凭大量Code规则将单独的TYPE_INFO证据淹没。第一版不设置BTF=100、Code=10等未经校准的优先级。`supportGroups(v)`、`opposingGroups(v)`、`mixedGroups`及分family明细同时输出；不存在有值组时agreement未定义，不输出0或100%。物理支持分离只构成工程上保守的独立性下界，不证明统计独立；同一编译器／规则建模的共同误差仍可能影响多组，不能由票数证明消除。

缺值／不适用不进入上述分母。覆盖率单列`valueRoutes / attemptedApplicableRoutes`及缺失、未知、未配置原因；路径按归一化query/provider/source/规则去重，不能把同一依赖的多层attempt重复算成多个路径。coverage是声明任务的执行覆盖描述，不是证据独立性或真实正确概率；缺失路径只影响覆盖描述和准入门，不作为数值反对票。第一版不把coverage乘入agreement，不以降低覆盖率的方式把相同值伪装成值冲突。

**4. 决策门。** 按顺序执行；前置阻断优先于分数。

1. 原`FactResult.usable()`为true时保持原正常输出；autoSelect=false时不再执行选择。硬终态、相关污染／开放未知、不能闭合的候选必要依赖或不可解释的报告不完整均不自动选值。仅有支持事实冲突而没有两个可比较的自身候选时，不编造第二个值，不用票数消解依赖冲突。
2. 各值使用合格证据子集重新检查原query的VerificationPolicy，不能直接信任过滤前candidate.policySatisfied；策略不满足则无可用选择。完整的对立值即使本身票少或不满足policy，仍计入分歧，不因过滤而消失。
3. 只有一种正常值，其他路径均为可解释缺值／不适用：这是`VALUE`，不是CONFLICT。若原不可用仅因这些独立缺值，至少两组独立合格支持并满足原policy时，允许输出`outputUsable=true`、selection reason为`consistent_with_gaps`。原report.complete仍保留false；缺失原因不抹去。一组支持不能通过一群弃权获得自动增强，原策略已足够且原usable为true的单组结果不受影响。
4. 存在不同正常值或mixed组：只有唯一领先v满足`supportGroups(v) >= 3`、`agreement(v) >= 3/4`、`supportGroups(v) - (opposingGroups(v) + mixedGroups) >= 2`，并通过上述policy及证据门，才输出`CONFLICT_WITH_USABLE_VALUE`。其余保持CONFLICT、不提供可用值；平票不按provider顺序、数值大小或先返回者打破。
5. 所有路径都无值时保持NO_CANDIDATE／UNSUPPORTED等原终态。已知predicate false作为正常值参与相同流程，不能与unknown或无候选混淆。

`3组、3/4、领先2组`是用户已确认的保守初始策略阈值，不是统计学证明或已测准确率；实施时用已知结构化报告构造与旧规则语义case验证。若实际query只有两种独立方法且相互反对，算法应明确弃权，不为了“总能给结果”调整阈值。

**5. 输出解释及兼容。** 每项输出保留raw state/complete、selection state、outputUsable、selected candidate引用、合格／被排除证据及原因、分组支持／反对／mixed统计、分family agreement和coverage gaps、策略身份及阈值。对外称“一致度”或“证据支持度”，不显示“75%正确率”。全部对立值与原证明图继续可达。关闭开关时无自动选择，旧Java入口和FactState不改。

owner修订：现有公开report只有VerificationLevel，不提供可安全复用的精确分组；CLI不得复制`EvidenceIndependence`或反射调用internal。C1a/C1b仍只实现关闭开关的codec/CLI；后续C2实现把分组结果作为engine内部单一owner的投影，由新增的可选typed输出入口调用，CLI只序列化返回值。沿用户允许的输出重载增加能力，不改变旧提取／result方法。须先细化该新增入口的逐文件合同再实施；不能以当前CLI-only范围偷改engine验证政策。

**6. 验收例表。** 下表v=132、w=136仅为算法算例，不是新增规则或内核偏移结论；除明确注明外，值来自相同family的独立、完整、可比较支持，autoSelect=true且原policy已满足；gap均为可解释缺值。

| 观测 | 预期 |
|---|---|
| v、v、gap、gap | VALUE；两组支持，一致度1，路径覆盖2/4；可按consistent_with_gaps输出，不是CONFLICT |
| v、gap、gap | 如原usable为true则保持；否则不能仅靠一致度1自动提升 |
| v、v、w、gap | CONFLICT；一致度2/3，拒绝自动选择，gap不算w的票 |
| v、v、v、w、gap | CONFLICT_WITH_USABLE_VALUE(v)；一致度3/4，支持3、反对1、领先2，仍保留w |
| v、w、98个gap | CONFLICT；一致度1/2，不是1/100，也不因缺值而任选 |
| v的同一helper重复9次、w一次 | 合组后1:1，CONFLICT |
| 20组Code支持v、1组TYPE_INFO支持w | family平均一致度1/2，CONFLICT；规则数量不能压过异类反证 |
| Code中2组v/1组w，TYPE_INFO中1组v | v一致度(2/3+1)/2=5/6，支持3、反对1，满足其他门时冲突但可用 |
| 3组v、1个mixed(v,w)组 | mixed占分母且保留冲突；3/4与领先2成立，其他门通过才可冲突但可用 |
| v、v、未知指令／截断 | 未知不是反对票，但阻止自动提升；不输出consistent_with_gaps |
| 3组v、自身地址映射或必要依赖冲突 | 不自动选择，票数不能修复依赖 |
| true、true、gap | 不把gap变为false；仍按正常同值准入门判断 |
| true、false、gap | 明确布尔冲突，1:1不选择 |
| 全部gap | 没有候选；agreement未定义，不输出默认值 |

追加性质检查：输入排列不影响选择；重复引用／改label不增加票；增加可解释缺值不改变agreement但降低相应覆盖率；固定组从支持变为反对或mixed不得提高该值分数；无效证据不能满足quorum；query策略加严不能从拒绝变为可用；原图及原Java可用性不变；自动输出JSON不能被当成原报告已无冲突。表中是验收判据，已执行项的真实计数见C2-TEST记录。

### 分批改动与验证

| 批次 | 文件闭包与验收 |
|---|---|
| P1（已有授权） | 原G2B AST／DSL／predicate执行及报告链路；沿下节矩阵验证；C1不改变该语义门 |
| C1a（已完成） | `settings.gradle.kts`、`cli/build.gradle.kts`、版本目录中固定JSON依赖；`cli/src/main/java/.../cli/`内RequestDocument、RequestCodec、ReportWriter及身份表；`cli/src/main/resources/`内request/report schema；`cli/src/test/`内固定格式corpus和codec测试。无engine/Android生产改动。覆盖全部query、source、value及evidence变体，旧Java入口编译不变；拒绝重复key/未知revision/越界/非法引用；UInt64最大值、共享identity、冲突、partial、predicate false与unknown的输出区分 |
| C1b（已完成） | 同一模块Main、source/view绑定、快照owner、退出码、distribution与进程集成测试；Java direct与CLI运行同一已有输入并比较语义，覆盖六provider、三字段、旧系统寄存器读取条件、设备树准确选择及overlay。取消／失败／cleanup与无部分文件；分发离开repository仍可运行，不隐含本地工具路径。更新双语使用文档、模块图、reference与未发布说明 |
| C2（已完成） | 统一证据分组内部投影、可选typed输出入口与选择解释、CLI开关；逐文件API合同已细化，按本页算例及性质验证；原Java行为和归并结果不变，不复制造独立性owner，不新增提取规则 |

实际gate状态见C1a/C1b/C2-TEST沿革记录。语义结果与现有公开Java调用对照，不用新codec自己生成预期再自证。已有Android consumer验证P1及C2 default-off/显式开启输出，CLI不进入AAR或Android依赖闭包；不为CLI重复无关设备全量测试。实际pass/failure/error/skip及命令记录在各批完成时。

作者自检：沿输入文本→字段/引用校验→现有typed对象→准确资源绑定→同一provider/账本→完整图导出→终结检查。已修正“所有来源都可走直接extract”假设：device-tree绑定需显式analyzePrepared；已排除按内容合并身份、将false视为失败、将缺证据写成false、把结果序列化当作可信报告导入等错误。独立审查按用户要求WAIVED；设计批准由C2-APPROVAL-01记录，不重新启动critic或重复请求批准。

C1a实施细化：JSON依赖固定`com.fasterxml.jackson.core:jackson-core:2.23.1`，Maven Central JAR SHA-256 `1c12e69c46a89eef0d503b7e34bf9c9571e7e1d1b01e700b64bfea6f09c9b0c2`（实施前以下载字节核对；不得以文本记录代替gate）。已检查JAR 603591 bytes、JsonFactory class major52、POM Apache-2.0；原JAR内LICENSE、NOTICE、FastDoubleParser及Schubfach notices随application distribution保留。仅CLI implementation依赖，无新发布坐标。

codec映射由CLI内显式class/tag白名单拥有；只调用已登记Java record的公共canonical constructor/accessor及少量非record公共工厂，不接受输入类名、不扫描classpath、不开放私有反射。各字段按Java公开合同编码；schema由同一描述表生成并随分发打包，避免维护另一份语义AST。schema约束形状，引用身份、预算及语义仍由codec与Java构造校验。request中query/规则为树，view/source以文档ID引用；report中所有复合模型使用文档节点引用和迭代队列，集合不按内容去重。新增类闭包包括`JsonDocument`（有界JSON语法）、`ModelNodes`（白名单与公开字段）、`RequestDocument/RequestCodec`、`ReportWriter`和`Schemas`；CLI仍无engine internal依赖。

C1a-TEST-01：首个Gradle脚本编译因`java`扩展遮蔽包名失败，改用显式JDK imports后`:cli:compileJava :cli:verifyJsonDependency`通过，固定digest及五项notice实际核验。首轮14项codec测试12通过/2失败：测试误用不存在的`at_or_before`（公开合同只有严格before/after）；两次独立source提取产生两个相等但不同identity的provider attempt，不能假设合为一个。修正用例，保留“两节点即使equals也不合并”的判据，不改产品归并。

C1a-TEST-02：第二轮17项16通过/1失败，同一gate连续两次失败，停止新增实现先定位。新增PARTIAL fixture将逻辑损坏区间[32,64)错误配到物理[0,64)，FactGraph在writer运行前按既有证据合同拒绝；参考现有ProviderFactReportGraphTest修成准确[32,64)映射。两轮既有失败均为测试输入假设，产品校验保留；根因定位后先单测该fixture，再恢复批次。

C1a-TEST-03：修正损坏范围后单项通过，随后`:cli:test` 17项全通过、failure/error/skip=0；覆盖16类query、13类source、6种provider选择模型、旧三字段实际Java后端、predicate真假／缺scope、冲突、PARTIAL恢复/损坏、共享引用和相等但不同身份、边界拒绝。request/report schema已由固定141条公开record描述生成并打包；报告导入不支持。结束C1a，进入C1b。

C1b实施细化：新增`Main`（参数、退出码与宿主标准流）、`SnapshotSources`（唯一私有快照owner）、`CliExecution`（现有public prepare/analyzePrepared绑定）、`CliOutput`（T6 已取代 AtomicOutput；直接新建文件或借用 stdout）。只接收普通文件，磁盘快照每来源最多512MiB、一次总量最多1GiB，分块复制并检查中断；该caller预算不提高engine现有128MiB eager image/decompression等内部限制，较大ELF仍由现有streaming边界决定。所有准备attempt在封套独立保存；public analyzePrepared没有emptyRootAttempts参数，CLI不调用package-private入口、不伪造provider证据。DT按root对象身份和childIndex或精确ELF span绑定，未找到保持未绑定，拒绝歧义；textImageOffset仅按明确source字段绑定对应Arm64Image。执行返回前关闭prepared与快照，report不读取已关闭资源。

C1b-TEST-01：`:cli:test` 23通过、0失败/错误/跳过；`:cli:distributionTest` 1通过、0失败/错误/跳过。六provider同一请求均有可用事实，CLI JSON与同一公开Java调用导出一致；旧三字段132/1560/1564仅是既有合成向量预期。vendor_boot child1、overlay及缺失child2分别验证；快照稳定性、已有/竞争输出不覆盖、断管／取消／错误码和安全失败封套通过。分发复制到测试临时位置、cwd离开仓库，在Java17进程执行三字段成功；未上传任何artifact。C1b完成，进入C2。

### C2 公共输出入口与实施闭包（已确认算法的接入细化）

`FactReport`只新增default `<T> FactOutput<T> output(FactQuery<T> query)`及`output(query, boolean autoSelect)`，无开关重载严格等价false；原`result(query)`及提取API不变。新增immutable `FactOutput<T>`保存原`FactResult<T>`引用、独立`FactOutputState`、`outputUsable`、来自原普通candidate集合的selected引用及`OutputSelection`解释。关闭时原usable值照常返回，不可用时selected为空；原report未变。无I/O、资源owner或后台任务；query不存在沿原result的具名模型异常。

`OutputSelection`嵌套不可变DTO表达独立group（family、值集合及原evidence引用）、各candidate score、精确分数Agreement（十进制分子/分母字符串，非概率）、规范化route与分类、排除证据及blocker，携带固定policy ID与阈值。覆盖率使用valueRoutes/attemptedRoutes两个整数，分母0不制造0%或100%。原输出及解释都可回溯原candidate/attempt/evidence，不重建摘要身份。CLI只序列化这些对象和output引用，`--auto-select`转发此开关；新增JSON状态只出现在FactOutput，不改变FactState或原report。

逐文件：`api/fact/FactReport` additive默认方法；新增`FactOutput`、`FactOutputState`、`OutputSelection`；`api/internal/EvidenceIndependence`将原union-find内部结果投影成共享group（旧level/satisfies仍调用同一owner）；新增`api/internal/OutputSelector`拥有资格、路线和决策。CLI的ModelNodes/Schemas/ReportWriter/Main只登记新DTO、输出数组和开关。测试新增`OutputSelectionTest`及真实JavaSLEIGH旧规则多caller/缺scope/冲突用例，既有Java/Android consumers增加default-off/new-overload编译与调用；不改变provider、AST/DSL或提取策略。

资格细化：不从SourceState.READY推断完整扫描。非Code证据在原result不完整且无局部闭域证明时阻断自动提升；Code逐obligation检查，只有完整SymbolLookup的NO_CANDIDATE能解释同scope缺失，不能只看aggregate reason字符串。必要支持事实FAILED/INVALID/PARTIAL/CONFLICT或开放不完整均阻断；完整缺失可作为独立route弃权，但不能补全缺失关系。完整NO_MATCH及已知不适用记录用typed状态/允许列表分类，其余UNAVAILABLE默认unknown。重复route按source身份或同Code root/mapping＋rule.target/pattern（不含label）去重，不能以provider重复调用或label增加coverage/vote；同一observation内多个witness仍沿原EvidenceIndependence的保守整体，不擅自拆票。具体分组阈值只由OutputSelector常量owner提供。

C2保守边界澄清：现有proof只有聚合reason，不能证明一个不完整Any中的正witness未受其它预算截断影响。因此投票候选自身的Code observation必须complete；完整候选可以与另一独立规则的缺失scope共同投影。开放observation只有“无任何已执行指令、无witness、所有未闭合obligation均对应完整缺失符号”才归可解释缺值；有执行但仍开放的组合规则继续阻断。这样不把聚合reason当成完整性证据，也不需要改变已冻结AST或伪造额外证明。

C2-TEST-01：`:engine:test --tests '*OutputSelectionTest'` 10通过/0失败/0错误/0跳过；`:engine:sleighTest` 49通过/0失败/0错误/0跳过。算例覆盖缺值与反证、3:1准入、98弃权、重复helper/label、family等权、mixed、policy收紧、unknown阻断、排列不变；真实Java后端验证PRIO四caller冲突及predicate同值加缺scope、true/false分歧、未知、不完整Any和依赖冲突。原result/候选引用和默认关闭保持。

C2-TEST-02：首轮组合回归：engine 841项（793通过/48跳过），SLEIGH 49通过，差分8通过，packaged 3通过，Android host 25项（22通过/3跳过），CLI 24通过，脱离仓库Java17分发1通过，独立Java consumer 2通过，以上失败/错误均0。Android API31 release/R8 consumer 0通过/1失败/0错误/0跳过：新增EvidenceIndependence.partition调用Collectors.toUnmodifiableList，ART缺该方法导致NoSuchMethodError；API35本轮未执行，不能沿用旧PASS。修正为显式ArrayList逐组List.copyOf后整体List.copyOf，保留不可变分组与原顺序，不改变算法/API、不扩大Android依赖。重验受影响输出选择、SLEIGH、CLI分发与独立consumer；日志build/c2-platform-verification.log保留首轮失败。

C2-TEST-03：兼容性修正后定点组合命令退出0（2m31s）。`:engine:test --tests '*OutputSelectionTest' --tests '*FactReportMergeContractTest'` 18通过；`:engine:sleighTest` 49通过；`:cli:test` 24通过；`:cli:distributionTest` 1通过；`verifyReleaseJavaConsumer` 2通过；`verifyReleaseAndroidConsumerDevices` 在API31/4096页和API35/16384页各1通过，以上failure/error/skip全部0。两Android门使用同一release/R8 APK SHA-256 `9eee7db69cbe0efe64052158a920d65b25680a61f63e34ea25960917bcd1c1ea`，验证旧PRIO/PID/TGID、predicate真假及新增输出重载。CLI开关实际证明默认冲突退出1、显式选择达门槛退出0，JSON同时保留原CONFLICT与CONFLICT_WITH_USABLE_VALUE。首轮完整回归与修正后定点回归分别记录，不把定点18项写成重新执行841项。C1/C2适用门完成；仍无真实内核／实体设备声明，未发布、提交、推送或新增内置规则。

复现：工作树默认仓内输出，JDK21执行Gradle并显式提供已固定的JDK17 toolchain路径与ANDROID_HOME。首轮命令为`./gradlew --no-configuration-cache --console=plain -Porg.gradle.java.installations.paths=<固定JDK17路径> :engine:test :engine:sleighTest :engine:javaSleighDifferentialTest :engine:packagedSleighTest :android:testDebugUnitTest :cli:test :cli:distributionTest verifyReleaseJavaConsumer verifyReleaseAndroidConsumerDevices`；修正后命令将engine:test限制为上述两个测试类、保留SLEIGH/CLI/两个独立consumer门。首轮及修正日志分别为`build/c2-platform-verification.log`、`build/c2-platform-recheck.log`；可再生日志不充当唯一持久证据，本页保留实际计数、失败根因和最终身份。

作者自检：原默认合同、predicate false、依赖冲突与自身冲突、精确分数／混合组、旧Java方法描述符及Android17类库边界逐项保留；精确运算只用JDK BigInteger内部，不引入概率模型／JSON依赖到engine。独立审查继续按用户要求WAIVED。执行本节不需要重复批准已确认的输出重载与算法。

Main保留阻塞调用；shutdown hook只中断调用线程并通过latch等待其清理结束，常规返回卸载hook，不创建轮询线程。正常Java中断返回130；OS终止信号最终进程码仍由JVM/OS决定。文件与 stdout 输出合同现由 T6 拥有，旧临时报告／hard link 发布方案已退役。schema补入硬失败封套，局部进程测试覆盖六provider、退出码／准确视图、快照稳定性、取消和分发脱离仓库启动。C1b阶段尚未实现选择时`--auto-select`退出2；C2已接入，当前行为由输出投影和上述退出码合同决定。

## G2B 通用 predicate 实施（P1，已完成）

P1-TEST-01：首个组合验证在新增Kotlin测试的括号错误处编译失败；修正后编译通过，SLEIGH 45项全部通过，Code模型35项中空predicate key拒绝测试1项失败。暂停组合重跑定位：ModelSupport.requireString仅拒绝null，不能代替非空key约束；在新target/query构造器补齐，不改变旧模型接受域。两次失败属于不同gate，分别记录，不以SLEIGH成功覆盖模型失败。

P1-TEST-02：补齐空key后定点门通过：`:engine:test --tests '*Code*Test'` 35/35，`:engine:sleighTest` 46/46，`:engine:packagedSleighTest` 3/3，均failure/error/skip=0。包含旧三字段、实际寄存器读/闭域absence/未知、缺scope、布尔冲突、完整selection与pure merge、独立性及raw/boot v3/v4 × plain/gzip/legacy LZ4的18个真假组合。完整回归与consumer仍在执行；首次平台命令错误选择不存在的`:android:testReleaseUnitTest`，未启动测试，沿现有CI改为`:android:testDebugUnitTest`。

P1-TEST-03：第一次全量回归的查询种类覆盖表尚列旧15种，`everyQueryKindRequiresEvidence`失败；其余执行结果另按XML登记。补入CodePredicate，保留EnumSet全覆盖及空证据拒绝断言，不减少覆盖范围；补测后再进入后续门。

P1-TEST-04：修正覆盖表后全量`:engine:test`实际830项：782通过、0失败、0错误、48跳过；`:engine:javaSleighDifferentialTest` 8通过、0失败/错误/跳过；`:android:testDebugUnitTest` 25项：22通过、0失败、0错误、3跳过。差分现同时检查三字段与两个真假predicate报告。独立Java consumer已完成，Android release/R8 APK已构建；设备运行门仍在执行，未据构建成功标PASS。

P1-TEST-05：组合平台命令退出0（7m26s）。独立Java consumer 2通过、0失败/错误/跳过；Android release/R8 consumer在API31/4096页与API35/16384页各1通过、0失败/错误/跳过。同一APK SHA-256 `df079f9a0d12b427df77a5d73fda2c4181917c4b78c11454937ee546f99ccfd9`。两平台均在一个smoke中检查PRIO、PID/TGID和predicate真假；这是固定合成输入的平台证据，不是实体设备／真实内核支持声明。P1适用门完成，开始C1a；未发布。

用户授权按既有G2B设计补齐AST、Java/Kotlin DSL、执行与完整报告链路，使用已有PRIO/PID-TGID及旧43499识别条件验证；不推导新规则，不发布、提交或合并。取代G2B“只设计”限制；J2后端保持，旧JNI仍仅对照。

P1-EXCEPTION-01：用户明确要求“别再搞独立审查了”，本批独立critic/caller审查WAIVED，不委派或等待。风险为公开sealed/record扩展缺少本轮独立意见；沿已审G2B合同实施、作者自检和实际验证仍执行。确认者用户；后续是否恢复独立审查由用户决定，不作为本批阻塞。

实施文件闭包沿`code-provider-design.md` G2B：CodeTarget/PredicateTarget/CodePredicateRule/CodeEventPattern，CodeRule/MemberTarget/RulePattern/工厂/DSL，FactKind/FactQuery/QuerySemantics/EvidenceMethod，CodeSemanticProof/Observation/CandidateEvidence/FactGraph/EvidenceIndependence，CodeRuleCoordinator/SemanticPatternRuntime；必要provider分派及公共合同测试同批补齐。不增加新事实账本、布尔solver、漏洞编号分派或输入格式parser。旧读取条件仅作为测试/调用者规则，内置仍为三字段。

执行细化：所有内部关系仍为正tuple集合；predicate只在整棵关系求值完成后投影true/false和absence证据。缺scope不可形成false；稳定重复状态可关闭Exists搜索，增长状态仍受预算限制。实际SP_EL0读必须来自已lift操作的寄存器输入，不能用初始root代替事件。false的证据必须覆盖本次已检查域和obligations，且query/target/value/selection在report与pure merge走同一校验。公开Witness追加predicateValue，保留原三参数成员构造入口；未发布1.0.0的sealed/record变化在发行说明登记。

参考复用既有G2B已完成的Ghidra中性效果、CodeQL关系、Clang/ast-grep事件组合与Joern source/sink对照，无新领域机制或依赖。设计回查：沿现有scope/CFG/资源owner，All/Any不混入false tuple、未闭合不变false，parser仍只由preparation拥有。作者自检沿query→rule→准备资源→同一解释器→proof/selection→报告/merge→close核对；本批无新外部资源owner。

```mermaid
flowchart LR
    Caller[Java factories / Kotlin DSL] --> AST[MemberOffsetRule / CodePredicateRule]
    Query[typed FactQuery] --> Coordinator[existing Code coordinator]
    AST --> Coordinator
    Prepare[existing format preparation] --> Coordinator
    Coordinator --> Runtime[shared bounded relation runtime]
    Runtime --> SPI[neutral SPI / Java SLEIGH]
    Runtime --> Projection[final offset or boolean projection]
    Projection --> Proof[Code observation / witness / obligations]
    Proof --> Ledger[existing report / reconciliation / pure merge]
```

验证分批：模型/DSL/报告拒绝与pure merge；真实Java后端的旧识别条件正负例、不可达/不同寄存器/闭环/未知/缺scope/截断/预算/组合/冲突/独立性；复跑原三字段规则与差分；已有raw/boot v3/v4/gzip/legacy LZ4准备入口；最终JVM JAR与独立Java/Android consumer、API31/API35 16K APK。本批新门初始NOT_RUN，不把J2旧计数覆盖为本批结果。


## Java SLEIGH 正式替换（J2，已完成；P1基线）

用户授权以 Java SLEIGH 替换正式 JNI 后端；取代 J1 的“仅隔离 PoC、不替换”限制。J1 已完成并作为差分和 ART 可行性证据；R1 发布／合并仍暂停。本批不改变 AST／DSL、Java 公共合同、Maven 坐标或版本，不推导新规则，不 commit/push/merge/tag 或发布。

J2-EXCEPTION-01：用户明确要求“别审查了有什么好审查的”，本批按最新指示豁免 AGENTS §2–3 和守则 §10 的非作者 design-critic／caller 审查，不再委派或等待审批。确认者：用户。风险：第三方裁剪、命名空间及打包边界缺少独立意见；作者自检和实际验证仍执行，独立审查记为 WAIVED 而非 PASS。偿还时机：以后用户恢复审查或发布收尾时再明确，不阻塞本次已授权实现。

实现分两批：J2a 正式 JVM 后端及打包；J2b Android AAR、独立 Maven consumer 与文档。沿用 J1 固定 Ghidra revision、SLA 摘要、适配片段、输入无关 R8 roots、线程 owner／1024 PC 账本／256 p-code 预算及 typed failure。每次 open 独占 runtime；close 释放 Java 引用与账本；资源流 try-with-resources 关闭。取消保持 OperationStop／中断标记，fatal Error 不吞掉，没有 native fallback。

构建职责：`sleigh.gradle.kts` 管固定源码、SLA 编译和资源；`sleigh-java.gradle.kts` 管 Java17 runtime 裁剪、命名空间隔离及身份／许可。固定 Ghidra 发行包仅作 build-time 编译参照；JDK25 编译 --release17，最终 closure 只依赖 JDK17；固定 SDK build-tools 37.0.0 R8 作构建工具。Gradle Shadow 9.4.3 仅为 build dependency，把 ghidra/generic/com.google 迁入 KSE internal namespace，避免污染 caller 的 Ghidra/Guava；Kotlin 不重打包。普通 JAR 内含裁剪类、SLA、许可、来源及适配记录，POM 不暴露 Ghidra／Guava runtime 依赖。sources JAR 含实际选用上游源码与适配来源／包映射。SLA 保持现有字节身份，仍由固定源码 C++ compiler 在构建时生成；运行时无 native 库，Android 不再需要 NDK／ABI filter。旧 JNI 移到显式 test-only oracle source set，不进入 production JAR/AAR/source publication，不参与 service discovery。

参考双向对照：继续复用 J1 的 Ghidra `SleighLanguage.parse/getPcode` 与 R8 closed-world classfile 机制；[Shadow 官方 relocation](https://gradleup.com/shadow/configuration/relocation/) 明确用于 Guava 等 classpath 冲突场景，以 ASM 改写字节码／引用而非自行编写 shading。与完整 Ghidra embedding 相同的是上游语义，差异是删除不可达 desktop/bootstrap/compiler 职责、内存加载固定 SLA；不能照搬宿主 Application 生命周期。与 Shadow 普通 fat JAR 不同的是仅嵌入已经闭合的私有 runtime，不打包整个 engine dependency graph 或 Kotlin；没有新增 public abstraction、backend registry 或重复规则。Apache-2.0 上游、Guava notices 随包；Shadow 是构建插件，不作为 consumer dependency。

```mermaid
flowchart LR
    Caller[Java / Kotlin / Android caller] --> AST[existing AST / DSL]
    AST --> Engine[Code engine / neutral SPI]
    Engine --> Service[sole Java SleighDecoderFactory]
    Service --> Runtime[private relocated Java runtime]
    Runtime --> SLA[verified fixed SLA resource]
    Oracle[test-only JNI oracle] -. semantic differential .-> Service
    JAR[ordinary JVM JAR with runtime and legal] --> AAR[Android facade / same-version dependency]
```

作者自检：caller 仍通过原入口阻塞返回 immutable report；SPI 不出现 Ghidra 类型；没有新外部资源 owner；缺失／损坏 SLA、取消、unsupported、budget、失败 poison、跨线程及 close 都沿现有语义验证。生产 service 唯一，JNI oracle 仅显式差分任务使用。包身份和 consumer 使用当前构建摘要核对；本地 staging 不等于发布。

验收：原 PRIO/PID-TGID 规则 23 项与 adapter lifecycle／failure；Java/JNI 原 4 项完整语义／report 差分；实际 Java17 packaged JAR 的 service、并发上下文、无 JNI/未隔离 Ghidra/Guava；Android AAR／POM／module/source/legal；空 Gradle home Java consumer 和 minified Android consumer；API31 与 API35/16K emulator 的真实 APK instrumentation。只声明固定合成 corpus，不扩展真实 kernel 支持。以下最终记录替代初始 NOT_RUN；J1 的 shell ART 结果不替代本批 APK 验证。


J2a 验证（2026-12-26）：`:engine:test :engine:sleighTest :engine:packagedSleighTest :engine:javaSleighDifferentialTest` exit0，耗时5m42s。engine 共824项：776通过、48跳过、0失败、0错误；Code专门门35项（原规则22、DSL1、adapter12）全部通过；实际Java17 packaged JAR 3项通过；差分4项与oracle装载4项全部通过。先前oracle manifest隔离classloader缺SPI类的问题已按迁移后的source set补齐classpath并复验关闭，没有修改规则预期值。J1的opt-in脚本及专用探针已退役，runtime单一来源迁至`src/sleighRuntime`，原差分迁至`sleighDifferentialTest`。正式生产路径与发布物不含JNI oracle。

J2b 已完成：最终资源／sources provenance与仅testRuntimeOnly的内部编译依赖已接入，避免Android project dependency重复打包runtime；`stageCodeConsumerArtifacts`核对普通JAR/AAR无native、主JAR内含隔离runtime/SLA/legal及当前metadata摘要。service keep由engine中的一份源文件拥有，同时供JAR及AAR打包。最终独立consumer与真实APK结果见下表。


J2-ANDROID-01：AAR与空缓存consumer构建通过后，API31设备门首次未运行到instrumentation：同名AVD已有其它运行实例，emulator拒绝第二实例。没有停止或修改既有emulator-5554。改用Android官方[ANDROID_AVD_HOME](https://developer.android.com/tools/variables)与[avdmanager create avd](https://developer.android.com/tools/avdmanager)在root build生成独立AVD定义，使用同一已安装API31/google_apis、API35/google_apis_ps16k arm64系统镜像；只终结本任务启动的process。定义与生成userdata为可再生构建输出，保留在root build；不复制用户AVD或注册到用户全局AVD目录。测试范围、API/page判据不变，运行门仍待完成。


J2-ANDROID-02：设备门连续第二次失败后停止重试并回到启动阶段定位。新独立API31 AVD上实际APK 1项通过；API35/16K在boot完成前被AGP安装，日志明确`Can't find service: package/activity`、0 tests，随后emulator才报告Boot completed。AGP没有替本任务等待此阶段。修正为独占日志reader以emulator的Boot completed事件完成future，120s仅作失败上限，再单次核对sys.boot_completed；无sleep／getprop轮询。终结emulator后join日志reader。运行门保持未通过，待按同一APK重跑两平台，不改产品／规则或测试预期。


**J2最终结果（2026-12-26）：正式Java后端、JVM/Android打包及本批独立consumer验收完成。** AST／DSL／规则实现无diff；仅原PRIO、PID/TGID。独立审查按用户要求WAIVED；作者自检和执行门通过。仍在`codex/code-main-design`，没有commit/push/merge/tag/远程发布；原R1签名及远端CI状态不被本地结果覆盖。

| 门 | 实际结果 |
|---|---|
| runtime闭包／隔离 | 167类，所有class major<=61，jdeps缺失0、native方法0，禁宿主／未隔离包检查通过；含legal/provenance共297829 bytes，不含SLA |
| engine回归 | 总824；通过776、跳过48、失败0、错误0；跳过仍保留，不计通过 |
| 原规则／DSL／adapter | 原规则22、DSL1、adapter12，共35通过；失败／错误／跳过均0 |
| Java17实际packaged JAR | 3通过；验证sole service、三字段重复／并发、runtime确实来自主JAR及无JNI／未隔离Ghidra/Guava；不从额外runtime.jar补classpath |
| Java17语义差分／JNI oracle | 原差分4、oracle装载4，共8通过；11条窗口、中性对象、1024账本、typed失败和4变体×3查询完整report；失败／错误／跳过均0 |
| Android host unit | 总25；通过22、跳过3、失败0、错误0 |
| 独立Java Maven consumer | 新空Gradle home/project cache，当前固定1.0.0 GAV及主JAR SHA核对；JUnit 2通过／0失败错误跳过，外部provider/analyzer编译运行合同门exit0；Java17工具链 |
| 独立Android Maven consumer | 新空Gradle home/project cache；当前两artifact版本／SHA／无project substitution核对；release与test APK均R8压缩，构建exit0 |
| API31 arm64 / 4096页 APK | 独立AVD、包内正式Java后端；1通过／0失败错误跳过；同test方法重复提取原三字段 |
| API35 arm64 / 16384页 APK | 同一APK；1通过／0失败错误跳过；不是shell app_process替代验收 |
| 清理／差异 | 本任务两个emulator process与日志reader已终结；既有emulator-5554保持运行；git diff --check通过 |

最终一组命令为`./gradlew --no-configuration-cache :engine:packagedSleighTest :engine:javaSleighDifferentialTest verifyReleaseJavaConsumer verifyReleaseAndroidConsumerDevices`，exit0，2m44s；本机显式提供现有JDK17路径供Gradle toolchain发现，Gradle用JDK21、上游source compiler用JDK25，ANDROID_HOME指已安装SDK。全回归前一组exit0；最后只因最终打包、classpath与设备启动修正重跑受影响门，没有重复全回归。设备门由官方avdmanager在root build创建独立定义，依靠Boot completed日志事件等待服务就绪；初次占用及过早安装失败保留在上述沿革，不计成功。

最终本地产物SHA-256（固定版本1.0.0，未发布）：

| 产物 | bytes / SHA-256 |
|---|---|
| 主JAR | 2530526 / `b99f36ecd41513d32cf9ec2903c56316b0449b858eeb39a62ef844eaad85c2b7` |
| Android AAR | 167922 / `a8b2422e1bdea1ee4755992784cdc4ff516849ada1534b590a015567e8be91a0` |
| 嵌入的裁剪runtime | 297829 / `50a7123fe584f20d71b0c2fa3071bdbff7c5bef635b78f7976c8988d22471ed7` |
| SLA | 495279 / `4413de530fd253a480416a1e10a7b503dcc868fbfdff6a7a6f42035d306486df`，与JNI基线相同 |
| 两平台同一release consumer APK | `4924a155172d3f2d7864ef33bda722a801904b38d4112595a9d2aae58acc7540` |

JVM实际运行证据为本机macOS arm64/Java17，Android为上述两种arm64模拟器。没有真实kernel镜像或实体设备的新支持声明，也没有Windows/Linux执行、远端CI或release signing通过声明。维护者构建仍通过C++ compiler生成同一SLA；运行时不装载native。CI配置已补JDK17/25/21和固定R8 build-tools，但未触发远端工作流。原J1完整结果及R1未闭合发布项保留为沿革。



J2-READINESS-01：用户追问AST／DSL是否承载完整需求，复核源码确认当前CodeRule仅permits MemberOffsetRule、target返回MemberTarget；RulePattern无Exists，Witness无predicateValue且要求offsetBindings非空。G2B的普通predicate／代码形态与闭域absence仍仅设计，未实施。J2完成只表示既有三字段与后端替换验收完成，不表示原需求全集完成；此前“剩下仅发布链路”判断过宽，在此纠正。若1.0.0范围包含用户已提出的旧43499相关形态判定，则先补齐已设计的通用predicate模型／Java与Kotlin入口／报告链路，再冻结公共sealed/record合同；不在本次问答中实施，也不推导新规则。15目标目前只验证PRIO、PID、TGID，其余可表达性未据此获证。


## 历史：R1发布设计与J1评估

以下保留被J2、P1、C1／C2及T1取代的设计与执行经过。旧命令、审批顺序、main未合并和额外验证门均不是当前操作入口；现状见页首，现行命令见[维护者指南](../../CONTRIBUTING_ZH.md)。

### Java runtime-only PoC（J1，已完成；J2 前置证据）

用户要求继续裁剪PoC、保持AST/DSL、仅已有PRIO/PID-TGID语义差分及JVM/Android验证，禁止替换正式后端或发布。此授权取代上次仅评估的限制；R1发布/merge继续暂停，其他工作树与已有未提交改动保留。

**J1当前结果（2026-12-26）：隔离PoC实现、JVM/ART执行门及最终实施复审已关闭。** critic与caller均完成只读复审；最后J1C-CLEANUP-01按原关闭条件定点修复并由Lead机械核对关闭，未留阻断。正式AST/DSL与production service/backend不变，无新规则、发布或合并。以下分批设计与失败沿革解释验收形成过程，不把早期NOT_RUN当最终状态。

| 验收门 | 实际结果 | 边界 |
|---|---|---|
| runtime闭包 | 最终167类、267840 bytes；全部major<=61，缺失依赖0、native方法0、禁止宿主类0 | JDK25编译/探索阶段仍引用固定官方JAR；最终JDK17/ART运行不带它们 |
| JDK17原规则/DSL | 23通过、0失败、0错误、0跳过 | 原22规则测试+1 Kotlin DSL测试，Java-only classpath |
| JDK17语义/报告差分 | 4通过、0失败、0错误、0跳过 | 11既有窗口与重复、1024账本边界/poison、open/cancel/error、4输入×3查询完整报告 |
| 同一ART harness的JDK17预运行 | 原始11指令/23pcode及生命周期检查、22规则+1 DSL通过 | 无正式native类可加载 |
| API31 arm64，4096字节页 | 同上，23规则/DSL通过，0失败/错误/跳过，live=0 | `GhostLock_Plugin_API31`，本次emulator-5580，只读AVD的shell ART进程 |
| API35 arm64，16384字节页 | 同上，23规则/DSL通过，0失败/错误/跳过，live=0 | `GhostLock_6_6_16K`，本次emulator-5582，只读AVD的shell ART进程 |
| 异常清理终态 | 4项通过；4个自有子进程均退出；force后join、原失败保留、3个清理动作独立执行、interrupt恢复均通过 | `verifyJavaSleighArtCleanup` exit0，未重跑规则/Android功能门 |

最终runtime PoC JAR SHA256 `4934215e47e83cfbc304b89d26aa281980667c18b14def121e6ca757a4128f04`（不含SLA与engine）；两个ART运行使用同一dex/resources JAR SHA256 `4e4a5efc3c888d071e22060acc344340057248e8264ccef04a05e38565a5be85`，含固定SLA/测试/engine与其依赖，不作为发布体积。push前核对serial/AVD/API/page-size，临时目录此前不存在；完成后只删除本次文件并停止本次实例，adb设备列表为空。无真实内核镜像、正常Android应用沙箱、AAR发布consumer或性能门的新增结论。

重放入口为`engine/sleigh-java-evaluation.init.gradle.kts`，共用`JAVA_HOME=<JDK21> ANDROID_HOME=<SDK> ./gradlew --no-configuration-cache --console=plain -I engine/sleigh-java-evaluation.init.gradle.kts`，首次须有固定`:engine:prepareSleighSource`输入与本机JDK25；顺序任务为`:engine:evaluateJavaSleighRuntime`、`:engine:javaSleighRulesTest`、`:engine:javaSleighDifferentialTest`、`:engine:packageJavaSleighArtProbe`、`:engine:evaluateJavaSleighArt31`、`:engine:evaluateJavaSleighArt35`。所有生成物在engine/build/sleigh-java-evaluation，源码/适配/清单/keep与测试持久保存在engine/src/sleighJavaEvaluation；init未应用到常规构建或发布。

按L级分批：J1a先切断Ghidra宿主bootstrap，证明只读固定SLA内存装载与四字窗口p-code；J1b收敛Java17可编译运行依赖并做中性语义/规则差分；J1c验证隔离Android API31/35 ART及取消/关闭。前一门失败不跳到下一门；不得把上次原包探针或DEX转换算作本批通过。

参考沿用下方R1-JAVA实测及固定上游源码。可复用的是SLA解码、决策树、ParserWalker和p-code emitter；不复用Application初始化、provider单例、文件系统发现、编译器、mtime/锁轮询和全局原型缓存。现有C++ adapter只作差分参照。源代码许可证为Apache-2.0，固定来源与原header/NOTICE保留；不引Joern另一revision或新production依赖。

J1a逐文件范围：扩展显式 `engine/sleigh-java-evaluation.init.gradle.kts`，新增 `engine/src/sleighJavaEvaluation` 内PoC调用代码及可审计适配片段。固定上游源码不写回；Gradle在engine/build内生成带原许可的编译输入（上游SleighLanguage + 精确锚点/唯一匹配的构造器补丁），这是生成的第三方适配输入，不是本库源码备份。先用官方JAR作为编译/运行参照，明确此阶段还不是独立runtime闭包；随后缩减/重新编译，最终产物不得包含Application/编译器/GUI或native后端。

内存构造器只接受当前固定SHA的SLA bytes，长度<=2MiB、解压沿上游MAX_FILE_SIZE上限；显式PackedDecode/Inflater流try-with-resources关闭。构造description只声明AARCH64 LE/64架构，不含field偏移或内核常量。从SLA建立地址空间、寄存器、context描述，不调用文件/pspec读取。每个decoder独占语言可变状态和context；J1a先不用跨调用缓存，每次parse前清除原型缓存，使保留量受单窗口约束。可共享只读表留到有证据再优化，PoC不建池或registry。

调用入口检查所属线程、关闭状态、中断；严格16字节窗口，同一PC内容变更不得复用旧context。上游异常不能经日志折叠成UNIMPLEMENTED成功：隔离适配路径需保留异常类别，发射器输出数<=256/临时变量<=1024，取消在装载、解析、发射边界检查并保持interrupt。J1a首先验证宿主切断，不声称全部取消/预算门已完成。J1b的Aarch64Decoder适配只在隔离classpath注册，生产service保持原状。

验证：固定SLA摘要、无Application初始化/系统属性写入/文件编译，已有11条四字窗口提升；随后与JNI逐项比较InstructionSemantics（含寄存器切片、常量、相对/机器分支目标、符号扩展），再用原规则测试完整报告/不完整证据；错误SLA、关闭/错线程/取消及budget具名失败单独验证。Android阶段使用同一PoC运行时，不能依靠原包或JNI回退。产物身份、实际计数和未运行项逐批回写本节。

```mermaid
flowchart LR
  Upstream[固定上游Java源码和许可证] --> Patch[显式隔离适配片段]
  Patch --> Runtime[只读SLA内存加载与有界decoder]
  SLA[固定AARCH64 SLA] --> Runtime
  Runtime --> SPI[既有InstructionSemantics]
  Native[现有JNI参照] --> Diff[逐项语义差分]
  SPI --> Diff
  Diff --> Rules[已有PRIO PID TGID规则]
  Rules --> Platforms[Java17与API31/35 ART]
```

作者自检：输入/失败/取消/终结与中性SPI合同保持，生成输入有单一固定来源，明确宿主切断与独立闭包是两道不同门，不预建双后端fallback。独立design-critic/caller审查待完成，实施门NOT_RUN。

J1-REVIEW-01：design-critic批准J1a，提醒parse/applyCommits及getPcode两处异常折叠均须在J1b适配前恢复分类，J1a不计typed failure通过。caller指出same-PC窗口身份约束不能弱化为清缓存：同实例同PC同16bytes可重复；同PC改变任何字节必须拒绝并沿现有SEMANTIC_CONTRACT/poison语义；不同实例可用不同字节，不同PC必须重算相对目标。每实例PC-window账本<=1024，清原型缓存不清身份账本。ProcessorContext和PseudoInstruction每窗口重建；ContextCache的lastValue是实例内单项缓存，与原型map分别说明。已停止受影响执行，先关闭原设计歧义，构造器片段尚未编译或运行。

J1a结果：caller已确认关闭，随后`evaluateJavaSleighMemory` exit0。适配SleighLanguage及probe用`--release17`编译，但依赖仍为官方Java25 JAR，运行JDK25，不称Java17独立通过。11条固定四字窗口/23 pcode；11次同窗口重复、1次同PC变更拒绝、1次poison、1次跨owner、1次PC相对目标验证均通过；Application未初始化、System properties未变化。class-load实际来自SoftwareModeling165类、Generic17类、Utility5类、Guava23类及本地4类；无pcodeCPort编译器类。Application仅由probe检测引用，另有OSFileNotFoundException类加载，不误称完全无宿主类型依赖。尚未验证全部预算/取消/typed failure或规则E2E。作者已核对原上游未写回、生成片段保留原许可、production source set/service未改。

J1b依赖收敛设计：用J1a实际加载类定位固定上游outer source作为初始集合，直接引用原路径编译，只有明确适配的文件由Gradle生成补丁输入。JavaCompile `--release17`先暴露源级兼容缺口，官方JAR只作该探索步骤编译参照，不能出现在最终运行classpath。加载轨迹不覆盖异常/取消，因此最终须静态闭包检查和这些路径测试，不能把动态集合当完整依赖。采用现成[R8 classfile输出](https://r8.googlesource.com/r8/+/refs/heads/main/README.md)去除宿主不可达方法，再以[jdeps缺失依赖检查](https://docs.oracle.com/en/java/javase/25/docs/specs/man/jdeps.html)、所有class major<=61、禁包/禁native检查验证独立产物；不手改class版本号、不掩盖缺失依赖。运行时adapter从固定SLA及上游寄存器表映射既有中性节点，直接比较现有JNI，不按expected字段值构造结果。若类型/方法闭包尚未收敛，则Java17门保持未通过，不提前进行Android验收。当前仅依赖收敛子批设计待审，错误分类与中性adapter细化随后独立审查。

J1B-CLOSURE-01：critic要求明确whole-program保留入口，已停止受影响实施并补齐：隔离`RawSleighRuntime`的构造、任意合约内四字window/PC提升、寄存器查询和close是R8 keep root，保留整个入口方法体，禁优化/改名；不以固定向量main作为唯一root。以本库实现的InstructionContext直接调用prototype，避免PseudoInstruction的listing/program宿主职责；额外地址context明确拒绝，AARCH64不接受delay-slot/next2依赖。显式保留中性adapter需要的PcodeOp/Varnode/Register/address访问器；不支持运行时反射发现，SLA bytes由caller提供。最终R8/jdeps只允许重编译源码、已声明第三方依赖与Java17系统库，无官方Ghidra JAR兜底，并在实际JDK17重放。当前机器无JDK17，使用官方固定版本/摘要工具链下载到本module build；不安装或改变系统JDK。上述关闭条件由作者机械核对关闭；原J1a实施复审阻断0。

**历史暂停点 R1-JAVA-01（后由J1／J2关闭）。** 用户追问 SLEIGH/JVM 后，复查固定 Ghidra 12.2 源码确认已有 Java `SleighLanguage.parse`、`SleighInstructionPrototype.getPcode` 和 `SleighCompile`。前序仅比较 C++ 独立引擎、Python wheel 和 SLA 数据，遗漏 Java 实现，JNI 选型的参考项目对照不完整。依 AGENTS §2，暂停受影响的后端发行方案冻结及最终合并，保留 M1–M4 和本地 R1 改动。先补 Java 最小依赖、Java 17/Android API 31 兼容、初始化、资源和失败语义调查，再形成经复审的取舍；不直接替换实现，不推导新规则。

**本次评估执行边界（用户已授权“评估”）。** 只增加显式 `-I engine/sleigh-java-evaluation.init.gradle.kts` 的隔离 Gradle 入口和 `engine/src/sleighJavaEvaluation/java` 调用探针，不接 production source set、service、依赖或发布。固定官方 12.2 release zip（SHA-256 `2c2cd776db3c1f6a097ba418922378ac3649cadd5e844a6f5f088ae628a7be67`），缓存及解包只在 engine/build/sleigh-java-evaluation；不复制上游源码、不修改已有 Ghidra checkout。探针使用已有 PRIO/PID-TGID 指令，先验证 Java p-code lift，记录实际类/模块加载、失败和构建字节码版本；没有实现中性语义 adapter 时不得将 lift 成功称为 KSE 三规则端到端通过。新探针文件是本库调用代码，第三方发行物保持原始 LICENSE/NOTICE，仅评估不再分发。必要工具来自本机 JDK25 和既有 Android SDK。源码静态检查补齐 Java17/Android 缺失 API、desktop 依赖、取消/错误/缓存owner；已足以否定原包直接接入时停止该路线，不为凑ART门修改上游或生产库。

参考调查补充：官方 `SoftwareModeling` 的直接 Java runtime/compiler 可复用，但包级构建依赖不等于实际运行最小闭包；Joern 的 [Maven Ghidra重打包](https://central.sonatype.com/artifact/io.joern/ghidra) 表明 JVM 嵌入已有实践，其固定版本是另一提交，不能当作当前revision或Android兼容证据；官方 [standalone issue #3652](https://github.com/NationalSecurityAgency/ghidra/issues/3652) 讨论独立库维护和上游同步成本，不能据此宣称Java不可用。最终对照原包复用、裁剪Java运行时、现有JNI三条路径，评估结果回写本节，不新增平行计划。

J1B-EXPLORE-02：R8探索入口连续两次失败，依§2停止重试并定位：第一次把Ghidra剩余类误放library，违反library不能继承program的边界；改为探索classpath后第二次仅缺Guava注解。固定上游Generic/build.gradle明确排除了这些compile-only注解，故官方发行包不提供。修正为显式隔离编译输入（jsr305 3.0.2、checker-qual 3.37.0、error_prone_annotations 2.21.1、j2objc-annotations 2.8，均沿Guava固定POM），不使用dontwarn；最终缺失检查仍无官方classpath。源码171份已release17编译成功，未计runtime门。JDK17工具链固定Temurin17.0.17+10/mac-aarch64，官方release资产SHA256 `856059de21518c2ff6eba6126ffc93390affe363c3ee205b3146a3bac3be0aa5`，仅落engine/build。

J1b收敛补充设计：首次R8探索成功后，jdeps暴露了未执行的错误日志、debug logger、XML handler与地址/context辅助类；说明动态集合不足。keep规则继续禁止RawSleighRuntime所有入口优化，允许非入口内部实现做R8标准优化，消除始终为null的debug/override和未使用宿主initializer；所有合法输入仍由保留的入口接收，不能用常量向量替代。错误路径提前纳入本批：SleighLanguage.parse的applyCommits捕获改为保留cause的运行时TRANSLATE失败；SleighInstructionPrototype.getPcode的NotYetImplemented仍为UNIMPLEMENTED，其他异常改抛带cause的失败且不记录日志；SleighParserContext的next2错误与RegisterBuilder重复寄存器错误改抛具名失败，避免宿主Msg依赖。PcodeEmitObjects在每次dump前检查interrupt和256操作上限，避免发射后才检查；预算异常与取消不被外层吞掉。上述均为精确源码锚点补丁，正常决策树/算术不改；close/线程/window账本沿J1a。最终adapter再把异常转换到已有SPI，不新增公共Failure或DSL节点。补充差异待critic审查；静态闭包尚未通过，规则/ART仍NOT_RUN。

J1B-CLOSURE-03：独立R8门两次失败后停止重试并检查真实调用引用：R8在优化前解析方法/字段引用，第一次直接处理完整重编译class时也要求待删宿主signature；改为先以官方classpath作探索类型参照生成中间class，再用仅Java17的最终R8检查，第二次准确暴露UniqueLayout、AddressRangeImpl、SegmentedAddress、DisassemblerContext四个未收敛定义。它们均有固定上游Java源码，加入显式源码清单而非忽略；jdeps只发现其中1项，故不能替代最终R8检查。Pair.isEqual两处由上游单行Objects.equals包装改成直接Objects.equals，去除SystemUtilities初始化，正常语义不变。编译/裁剪中间输入不是验收产物；最终运行与检查不携带官方JAR。补充错误/预算/优化边界设计已由critic通过（阻断0）。

J1B-RUNTIME-04：运行门前两次失败（Gradle JavaExec executable只读属性赋值、随后consumer编译发现R8默认移除checked Exceptions属性），依§2停下定位；已改用setExecutable并显式keep Exceptions，不通过放宽catch或改异常合同绕过。先前静态门实际通过：166 classes、266738 bytes、major<=61、缺失0、native0；该字节数/摘要仅为中间产物，不算运行通过。

J1b闭包运行结果：实际Temurin17.0.17运行隔离JAR成功，11条/23pcode、11重复、线程/关闭/中断/窗口poison等6项生命周期、1错误SLA、1相对地址均通过；宿主类型不可加载且系统属性不变。最终166类，266759 bytes（含Ghidra/Guava许可），major<=61、最终R8无官方classpath、jdeps缺失0、native方法0；依赖模块java.base/java.logging。本结果不是中性语义/规则差分或Android通过。

J1b中性adapter子批设计：仅在现有PoC目录新增`internal.sleigh.JavaSleighDecoderFactory`及差分/生命周期测试，Gradle隔离source set直接编译本库既有SPI，不修改AST/DSL/production service。factory从专用PoC资源读取固定SLA（2MiB上限、try-with-resources），每open独占RawSleighRuntime；寄存器按上游表映射现有43个中性ID，临时变量按单次发射首次出现顺序编号<=1024。LOAD/STORE检查首参空间ID确为默认data space并移除；BRANCH/CBRANCH/CALL仅默认code space的对齐8字节地址成为MACHINE_ADDRESS，p-code相对目标保持unsupported。操作种类/宽度/形状直接复用InstructionSemantics验证；unknown opcode/宽度为UNSUPPORTED_EFFECT，op/temp/账本预算为BUDGET_EXHAUSTED，输入或中性合同不符为SEMANTIC_CONTRACT，parse/emit异常为TRANSLATE_FAILED，缺失/坏SLA为OPEN_FAILED。所有lift Failed按现有JNI poison，Unknown不poison；null/长度错误沿JNI的前置失败不poison，错线程优先、close幂等且不清interrupt。中断保留flag并通过已有OperationStop(CALLER_REQUEST)进入统一取消链（含open阶段），不伪装成Failed/Unknown；致命Error向上传播，open在owner交付失败时finally关闭。

验证入口：一项JDK17差分测试同时显式打开JNI和Java，对已有PRIO/PID-TGID窗口逐个比较完整InstructionSemantics和失败终态；规则任务只有Java factory服务且剔除正式service、native资源/类。直接复用既有SleighRulesIntegrationTest与SleighDslIntegrationTest源码；原fault decorator由Gradle按唯一锚点生成Java版本，仅替换delegate/实际Java存活计数，原文件不写回，不复制规则或修改断言。对已有正例、闭合miss、不完整、冲突、多caller、cancel/cleanup验证；不增加规则。DSL仍编译到同一AST。额外差分报告比较现有三字段的候选/来源/完整性/证明/终态，不只比offset。Android在该JVM门通过后单独细化。此子批待作者/critic/caller审查，未进入实施。

J1B-ADAPTER-05：caller指出坏SLA不能统一OPEN_FAILED，原JNI把长度/摘要身份错误归VERSION_MISMATCH；停止受影响映射并改为专用LanguageIdentityException→VERSION_MISMATCH，缺失/读取/其余构造失败→OPEN_FAILED，补两类open断言。critic指出默认空间来源接线未写明：Raw新增只读codeSpaceId/dataSpaceId，分别来自language.getDefaultSpace/getDefaultDataSpace，并作为keep root；禁止硬编码或从首操作反推。原分类歧义由此取代，API/AST/DSL不变。

J1B-ADAPTER-06：规则门前两次失败后停下定位：init脚本资源目录File?类型需显式非空；随后adapter编译无法解析RuntimeFault.Code，因为R8只保留Exceptions而未保留InnerClasses。已补InnerClasses/EnclosingMethod/Signature，保持Java源调用合同；不是放宽测试断言。生成Java decorator同时移除原wire-only parse shim，规则classpath剔除正式adapter类和native资源。

J1b规则/差分结果：实际JDK17的`javaSleighRulesTest`复用原测试22规则+1 DSL，23通过/0失败/0错误/0跳过；`javaSleighDifferentialTest`4通过/0失败/0错误/0跳过，包括11窗口完整中性对象与重复、1024窗口账本及poison、identity/read/cancel/fatal分类，以及4组输入×3查询的完整报告等值。首次报告差分失败因测试两次创建不同ArtifactSource根身份，修为相同caller-owned source分别开新lease后通过，保留全部report字段比较而非删掉provenance。当前runtime 167类267700 bytes；本轮未动生产AST/DSL/backend。

J1c设计：显式init脚本新增ART包与运行入口，源码仍仅PoC目录。使用既有D8（build-tools37）min-api31将已闭合Java runtime、剔除native的engine、Java adapter、原23规则/DSL测试及必要JUnit断言/Kotlin库装成隔离dex JAR；main直接执行原测试方法与before/after，失败抛出且退出非0，不把D8成功算运行通过。先用JDK17运行相同main证明测试入口，再在API31与API35/16KiB arm64 AVD用[AOSP app_process](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/cmds/app_process/app_main.cpp)启动独立ART进程。JAR内保留SLA/service/身份/许可资源，校验无so/dylib/正式NativeBindings/SleighDecoderFactory；进程内也断言正式native类不可加载。该门证明ART shell进程下Java provider/规则/DSL，不声称Android应用沙箱、APK/AAR/consumer发布验证或真实kernel/device支持。

API31前置适配：自有constructor使用的[HexFormat](https://developer.android.com/reference/java/util/HexFormat)始于API34，改为固定小写hex循环；adapter使用的[InputStream.readNBytes](https://developer.android.com/reference/java/io/InputStream#readNBytes(int))始于API33，改为最多2MiB+1的分段read并逐块检查interrupt、零进展直接失败，保留try-with-resources。不增加desugar库，不用api35成功冒充api31；其他缺API按实际ART失败定位。每个AVD以read-only/no-snapshot启动，不改现有镜像；只往本次/data/local/tmp/kse-java-sleigh-poc写生成JAR及执行，结束仅停本次启动实例；serial/API/page-size和实际计数回写唯一计划。owner/cancel继续跑原规则资源计数断言，并运行Raw探针的关闭/线程/interrupt/身份项。JVM差分回归只因两处兼容适配重跑一次。J1c待独立critic批准。

J1C-CLEANUP-01：最终critic指出ART finally忽略rm/rmdir/emu kill退出码，某次调用抛异常会跳过后续终结，force后也未join；依§6暂停关闭J1并定点修复。现在每个已确认owner独立尝试、逐项检查退出码、保留原失败并附加cleanup suppressed；无原失败则cleanup失败使门失败；本次Process无论adb结果都destroy/force并等待确认退出，临时清除interrupt仅为完成join，随后恢复。adb wait子进程也走同一终结路径。只增加4项清理故障验证，不重跑规则/语义门；原两平台功能通过仍有效。

清理关闭证据：初次force fixture使用读stdin的cat，destroy关闭stdin后自行退出，未命中强制分支；改为忽略TERM且不依赖stdin的单进程fixture。`verifyJavaSleighArtCleanup` exit0，4项全部通过，实际forcedJoin=1、ownedProcessesExited=4、primaryPreserved=1、independentActions=3、interruptPreserved=1；git diff --check通过，adb列表为空。按critic授权的精确机械关闭条件关闭J1C-CLEANUP-01。后续生产后端选择/产品化设计仍须单独批准；本轮停止验证，不继续发布收尾。

### R1-JAVA 评估结果与建议（2026-12-26）

结论：Java SLEIGH 的核心提升能力已实测可用，值得做 runtime-only 裁剪；官方原包不适合直接替换本库 Java17/Android API31 后端。无需从 C++ 重写解码器，也不因已做JNI而排除Java。此次只评估，正式后端保持原样；后端最终选择及1.0合并仍待用户裁定和对应实施设计。

**可重放输入与范围。** 官方 zip 为上方固定 SHA；源码 revision 为 `8ca9077040cc43cd790babcfccf19475622a3e9a`。探针、Gradle显式入口分别位于 `engine/src/sleighJavaEvaluation/java/.../JavaSleighProbe.java` 和 `engine/sleigh-java-evaluation.init.gradle.kts`。调用 `SleighLanguage.parse` → `PseudoInstruction.getPcode`，使用现有两组11条指令，检查4字节长度、非空、无UNIMPLEMENTED、3 LOAD/3 RETURN。只验证原始p-code，不声称operand逐项等价、偏移提取、provider/AST/DSL端到端。探针源码和本节持久保留；下载、解包、class-load日志、DEX均为可再生engine/build输出。显式入口不进入日常构建、生产依赖、service或发布。

| 检查 | 实际结果 | 能证明什么／限制 |
|---|---|---|
| `evaluateJavaSleigh`，JDK25，官方Framework JAR集合 | exit0；1次探针成功，11/11条提升，0 UNIMPLEMENTED；23个p-code op | 49个可用JAR共42,028,899 bytes，仅14个实际加载；不是全部指令语义覆盖 |
| `evaluateJavaSleighReduced` | exit0；1次成功，11/11条，23 op | 14个JAR共16,779,670 bytes可运行；这是已验证的可用集合上界，不是严格最小闭包 |
| `evaluateJavaSleighPinnedLanguage` | exit0；1次成功，11/11条，23 op；装载前后核对SLA摘要 | 使用当前JNI后端同一份 `4413de53…486df` SLA（495,279 bytes），排除必须改语言数据的假设；未做完整Java/C++语义差分 |
| `evaluateJavaSleighJava17Sources` | FAILED：3个上游初始化源码产生5个 `SequencedCollection` 未找到错误 | 不修改源码仅设置release17不可行；官方关键class major69，原JAR也不是Java17二进制 |
| `evaluateJavaSleighDex`，build-tools37.0.0，min-api31/compile37 | D8任务成功，有旧第三方JAR InnerClasses/EnclosingMethod提示；同次Gradle总exit1来自上述Java17任务 | Java25字节码可以经当前D8转换，不能以字节码版本否定Android；未运行ART、R8和API31解析/提升 |
| API/加载追踪 | 本次无AWT/Swing类加载；Docking仅`ghidra.docking.settings.Settings`；JDK desktop模块仅观察到`java.beans.PropertyChangeEvent` | [PropertyChangeEvent](https://developer.android.com/reference/java/beans/PropertyChangeEvent)自Android API3已有，不是Android阻断。[SequencedCollection](https://developer.android.com/reference/java/util/SequencedCollection)自API35加入，当前API31需回移植或单独验证desugaring；不新增此依赖 |

执行命令使用本机JDK21启动Gradle、工具链JDK25运行探针，设置既有ANDROID_HOME；共同前缀为 `./gradlew --no-configuration-cache --console=plain -I engine/sleigh-java-evaluation.init.gradle.kts :engine:<task>`。Java17源码探针要求先有已核验的 `:engine:prepareSleighSource` 输入；pinned-language探针要求已有M4/R1生成、摘要匹配的SLA。前三次实际探针共3次成功/0失败，每次11条；不把33次指令执行当33条不同测试或三字段结果。Java17失败保留，不改写为PASS；原包直接复用路线据此停止，不为凑ART门另开移植。

**运行时观察。** 首次完整探针发生自动SLA重编译，整个初始化约2264ms；第二次加载已有SLA约517ms；固定KSE SLA约500ms，11条提升分别约12/12/15ms。均为单次观测，含Ghidra应用初始化，非稳定基准，不能与JNI宣称性能优劣。官方SLA摘要为`7d48076e…4c5`，与KSE由C++编译器生成的摘要不同；两者不可冒充同一制品。固定SLA探针已单独验证KSE字节未被Java重新编译替换。

**调用与owner对照。** `Application.initializeApplication` 使用进程静态实例、写headless/single-jar系统属性、初始化全局ID/错误显示，且重复初始化抛错；`SleighLanguageProvider` 是单例，语言和失败缓存持续存在。`SleighLanguage` 持有`ConcurrentHashMap`原型缓存及contextcache，当前parse路径未见本库所需容量门。文件装载还会扫描ldefs/pspec/slaspec、以最多100ms间隔等待锁，按mtime自动编译。上述是Ghidra桌面宿主合理职责，但不应原样引入KSE每次调用owner、确定阶段和固定资源身份。`getPcode` 对异常记录日志后返回UNIMPLEMENTED，适配时必须保留不完整/失败区分，不能转成空操作成功；文件路径也不能透入本库报告/日志。取消须在有界读取/解析/发射阶段响应，不能沿用锁轮询作为本库任务调度。

| 路线 | 复用收益 | 必要成本／本次判断 |
|---|---|---|
| 官方/Joern原包直接依赖 | 已有Java runtime/compiler，可在桌面JVM嵌入 | 官方Java25及宿主初始化与现合同不合；Joern是另一revision且整包重打包，不能直接解决API31和owner问题。本次不选为直接替换 |
| 固定上游源码，抽取只读SLA → p-code Java运行时 | 复用决策树、ParserWalker、p-code emitter；同SLA实测可用，可免JNI和按OS/ABI发包 | 有希望，建议作为下一独立PoC。需最小编译依赖闭包、Java17/API31适配、显式资源/缓存owner、具名失败、许可证/差分与升级维护；本次未实现，不能称已可发布 |
| 保留现有C++/JNI | 已有正式PRIO/PID-TGID、API31/35、R8验证基线，约208行自有native adapter；当前host dylib590,080 bytes、Android so1,146,720 bytes（未压缩） | 可作为1.0近期备选和Java差分参照；继续承担平台构建/打包/装载成本。已有投入不是排除Java的理由 |

下一PoC的最小验收建议：不改变AST/DSL/报告合同；同一SLA与既有指令 → 中性`InstructionSemantics`逐项差分 → 既有PRIO/PID-TGID规则输出与不完整证据一致 → Java17和API31/API35运行、取消及资源终结。当前probe的MemBuffer提供函数剩余字节、使用TaskMonitor.DUMMY；下一步须先收紧为KSE四字窗口并补取消，不能把现有probe当这些合同的证据。经验证的只读语言表可共享，可变context/prototype缓存须明确容量、线程和调用owner，不要求每次调用复制整包。仅在这一步成功后，决定是否替换production adapter。现阶段不新增双后端fallback、runtime选择API、通用SLEIGH平台或新规则。260个可映射的已加载上游外层源码、约55,965行仅反映本次路径涉及的源文件规模（含大量未执行方法），不是最小移植量/需修改行数，不能据此给精确工期。

```mermaid
flowchart LR
  SLA[同一固定AARCH64 SLA] --> Java[上游Java SLEIGH · 提升已实测]
  SLA --> Native[现有C++ JNI · 生产基线]
  Java -. 待PoC适配 .-> Neutral[中性InstructionSemantics]
  Native --> Neutral
  Neutral --> Rules[既有AST DSL与统一规则求值]
  Rules --> Reports[PRIO PID TGID终态与证据]
```

独立评估设计、结果design-critic及caller/owner复审均已通过（阻断0）；通过仅关闭评估交付，不授权生产替换。caller提出的四字输入窗口、只读表可共享和可变状态owner要求已加入下一PoC验收。R1-JAVA-02：依用户“评估”仅新增隔离探针；官方Java实现漏查已补实测，原包不适配不能外推为所有Java方案不可行。最后定点补强展开后JAR/语言资源与官方ZIP一致性检查，`prepareJavaSleighEvaluation`独立exit0；`git diff --check`通过，不重复已足够的提升检查。

源码证据：[Java 运行时](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/SleighLanguage.java)、[p-code 生成](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/SleighInstructionPrototype.java)、[Java 编译器](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/pcodeCPort/slgh_compile/SleighCompile.java)。固定版本整项目的 compiler/min Java 为 25；SoftwareModeling 依赖 Project/Graph，Graph 依赖 Docking。Java 实现存在不等于可原样作为 Java 17/Android 独立库，最小依赖及 ART 验证尚未完成。下表原 JNI 取舍须由本次调查补齐后重定。

R1 历史中间状态：当时版本、构建、签名、consumer 和 CI 脚本已有未提交修改。首次验签入口因 task 配置上下文失败已修；第二次生成两个 publication 签名后，公钥验签 GnuPG 进程 exit 2，根因未定位，不能计为通过。连续两次门失败后已停批；最终完整回归、空白 consumer 和 ART 尚未完成。调查期间不继续提交或合并这些未验收变更。

用户授权按1.0.0修通CI、审查冻结公共API、补齐签名及Java/Android独立consumer，并先合并main。本批取代此前“禁止commit/merge”的执行限制，仅授权为本次合并所需的提交与本地merge；不触发Maven/GitHub Packages上传、tag或GitHub Release。用户随后询问SLEIGH预编译库，调查结论纳入下表，不改变三字段及无新规则边界。

**基线与范围。** Code工作树为codex/code-main-design，原基线c7f22534；main新增的GitHub Packages与softprops已通过1979f95合入工作分支，M1–M4保存于8f29c36。main尚未快进，旧研究树保持冻结。R1设计审查通过，签名验收失败后的状态以上文为准，最终consumer/ART/实现审查未完成；M4结果仅为基线。

**1.0.0公共合同。** 文档支持的Java façade/immutable object model及Kotlin DSL公开使用方法（含ScopedExpr和builder）作为1.x兼容基线；明确排除internal包、@InternalEngineApi、@hidden内部桥及Kotlin internal生成入口；逐入口检查输入、结果、失败、取消、线程与资源owner。Java继续同步终态返回，DSL仅构造同一AST，默认空Code规则不变。现有record组件、构造器、sealed允许子类和enum集合冻结；未来若新增节点/枚举破坏调用者穷举、改变record形状或已有语义，必须新的major，不能用“功能新增”规避。向后兼容的新工厂/重载/新目标规则可按minor推进。运行时搜索预算/native wire/缓存为内部实现；搜索预算调整只能形成具名不完整结果，不能产生伪成功。公共构造接受域（包括AST深度/节点/变量及proof/witness集合上限）和拒绝语义属于兼容合同，不得以内部预算为由静默收紧既有合法输入；report不定义持久化wire，不保证跨版本proof列表逐字节相同，仍保证语义和完整性合同。公开Javadoc和现有规则/证据指南是合同入口，新增1.0.0双语release notes说明从0.1.0迁移、minSdk31和实际平台；不增加未来predicate/十五字段API空壳。独立caller按Java与Kotlin两条真实编写/消费路线审查冻结是否可接受。

### 来源对照与取舍

| 官方/成熟来源 | 具体调查与可复用机制 | 本批设计评价与差异 |
|---|---|---|
| [Ghidra 12.2 native构建](https://github.com/NationalSecurityAgency/ghidra/blob/Ghidra_12.2_build/Ghidra/Features/Decompiler/buildNatives.gradle)、[pypcode安装](https://api.angr.io/projects/pypcode/en/latest/guide.html#installation)、[ghidra-sleigh](https://github.com/patacca/ghidra-sleigh) | 官方sleigh/decompile是NativeExecutableSpec；pypcode有Python wheels；ghidra-sleigh供应预编译SLA数据 | 原调查漏掉Java实现。上述预编译包不是现有JNI的直接替换，但不能据此排除JVM复用；原“继续JNI”取舍由上方R1-JAVA评估取代，发布冻结保持暂停 |
| [GitHub hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) | macos-15为arm64；该虚拟机不支持嵌套虚拟化 | CI/publish改用macos-15构建当前平台矩阵；不为迁就Ubuntu临时扩充Linux后端。host与AAR/consumer构建进CI；实际arm64 ART沿现有本地API31/35只读AVD验证，不把hosted runner编译当ART通过 |
| [Gradle signing](https://docs.gradle.org/current/userguide/signing_plugin.html)、既有nmcp1.6.2 | sign(publications)覆盖制品及发布元数据；CI内存key、本地GnuPG agent均为既有能力 | 继续Gradle signing/nmcp，不造签名器；显式kse.signingBackend=gpg才用本地agent，默认沿CI内存注入。已登记指纹是身份权威，使用其公开证书验证实际签名；私钥不导出、不写仓库或日志 |
| [SemVer](https://semver.org/lang/zh-CN/)、Gradle发布/既有isolated samples | 1.0确立公共合同；Maven consumer按固定坐标独立解析 | 复用现有Java/Android样例和M4摘要检查，以空白Gradle home验证最终1.0.0；不要求所有未来规则完成，不将本地staging当已发布版本，不用project/includeBuild替代 |

### R1a 原拟构建、身份与冻结落点（受R1-JAVA暂停约束）

- `gradle.properties`版本改1.0.0；`engine/sleigh.gradle.kts`取消硬编码Homebrew路径。源码默认改为engine/build内专用依赖目录；新增显式prepareSleighSource任务，从官方固定release tag浅克隆并验证backend.properties中的完整revision，已有非匹配/脏输入拒绝，不覆盖。已有kse.ghidraSource显式本地目录保持可用；日常构建不静默下载，CI明确先运行准备任务。backend.properties增加匹配tag，仍是revision/SLA身份唯一owner。
- root公共signing脚本统一两模块已有signing选择；仅允许inMemory/gpg两种显式模式，releaseSigning=true不得跳过签名。从现有密钥环导出**公钥证书**到gradle用于离线核验，核对固定指纹；Gradle验证任务以仅公钥的临时GnuPG home核验全部主制品/sources/Javadoc/POM/module的.asc和指纹，不读取或复制私钥。未知/缺失/错误签名一律失败。
- M4 staging脚本扩展为最终版本的unsigned验证与signed发布验收共用同一文件集合；保留原stageCodeConsumerArtifacts入口，增加verifySignedReleaseArtifacts。从实际Gradle产物生成manifest，核对module引用和所有复制文件；签名与制品同源，无publish任务依赖。签名门是未来远端upload的前置依赖。
- 既有samples/java-consumer增加三字段公开Code smoke和runtime GAV/SHA/project-substitution检查，测试既有Java API和新Code；Android保留已验证release smoke。root的独立consumer任务依赖同一staging，分别创建新的空白Gradle home/project cache（build下按执行生成，不删除旧目录），用既有wrapper和明确kseVersion/stagedRepository执行；Java test+外部provider合同，Android verifyResolved+release/test APK构建。外置opt-in保持false，不使用main特有外置路径、不clean样本。
- `.github/workflows`接无上传的PR/main验证；发布workflow保留main现有Central+GitHub Packages+softprops行为，只修toolchain/source准备和验证前置。Gradle KTS拥有构建/签名/consumer逻辑，workflow仅准备工具和调任务。修CI不等于远端已运行；未push则明确远端NOT_RUN。
- 双语release notes/API兼容说明、publishing与Code构建说明同批更新；已发布0.1.0文档与示例继续使用原发布物，1.0.0未上传前不把安装指令改成可公开下载声明。

### R1b 原拟验证与合并（历史流程）

按顺序执行：独立设计/调用者冻结审查 → 1.0.0构建/合同与API文档 → 两模块签名及GAV/摘要/legal/metadata核验 → 空白缓存Java/Android Maven consumer → 两API的release ART三字段 → 独立实现审查 → 提交和main合并。签名失败只定位，不自动换key；同gate两次失败先停批根因定位。真实镜像/设备不在本次扩展支持声明中；没有新规则。

```mermaid
flowchart LR
  Source[Reviewed source and 1.0.0 identity] --> Input[Pinned Ghidra and platform tools]
  Input --> Artifacts[JAR AAR sources docs POM module]
  Artifacts --> Signed[Gradle signatures and pinned public-key verification]
  Signed --> Stage[One local staging manifest]
  Stage --> Java[Isolated Java Maven consumer]
  Stage --> Android[Isolated Android release consumer]
  Android --> ART[Local API31 and API35 16KiB ART]
  Java --> Review[Independent review]
  ART --> Review
  Review --> Main[Commit and merge main]
  Main -. later explicit publication .-> Upload[Central and GitHub Packages]
```

作者自检已沿source身份→build→signature→staging→独立解析→公开调用→结果→main检查；签名owner不变，调用者零native工具依赖，CI和本地ART分层，上传不包含在本次动作。独立发布design-critic已通过（阻断0）；caller指出内部桥排除和公开构造接受域两处歧义，已在上方原合同定点澄清，caller已复审确认关闭，阻断0。按现有用户授权实施，无额外确认层。

沿革 R1-API-01：独立caller要求排除内部桥并冻结公共构造接受域，直接修正合同，不新增接口。R1-GIT-01：已提交M1–M4为8f29c36并合并main为1979f95；保留GitHubPackages与softprops，main尚未快进。

沿革 R1-AUTH-01：用户要求1.0.0收尾并先merge main，授权必要提交/合并；保留无新规则和本次不上传。R1-MAIN-01：发现main新增GitHub Packages/softprops，合并保留，旧发布workflow不可覆盖回退。R1-PREBUILT-01：预编译SLA/Python wheel与KSE JNI职责不同，保留一次构建、消费者免编译的当前边界。

首版向 Java 和 Android 调用者提供内核元数据查询。范围见
[发布说明](../release-notes/0.1.0.md)，输入条件见
[格式参考](../reference/inputs.md)。

## 0.1.0 发布与示例验证

两个制品已可从 Maven Central 下载。用户要求安装和示例直接使用已发布版本。
按首次阅读审查意见，补齐五类能力的[输入、调用和结果](../tutorials/extraction.md)，
保留贡献者单独验证本地制品的路径。JVM 示例使用合成文件，Android 示例验证构建和 lint。
第二轮初读复审后，按用户要求把示例文件和查询逻辑移到 JVM 与 Android 的共享目录。
示例区分查询未命中、输入不可用和文件打开失败。独立 Java 工程用公开制品验证首页、
入门和完整调用，Android 构建与 lint 覆盖共享示例源码。
这些检查不覆盖真机运行或特定内核，发布记录见[版本说明](../release-notes/0.1.0.md)。

0.1.0 发布范围仅含元数据查询；后续 Code 设计单独跟踪，不属于本次发布范围。

[历史索引](history.md) 保留拆分前的计划、旧接口说明和审计数据入口。

## Code 设计迁移（2026-12-26）

M4已完成：SLEIGH正式接入macOS arm64 JVM JAR与Android arm64-v8a AAR，同一adapter/JNI/service，仍仅复用PRIO、PID/TGID，无新规则、无发布。engine828项中780通过/48跳过；SLEIGH36、实际JAR2全通过；Android host22通过/3跳过；API31和API35/16KiB ART各11通过，release R8固定Maven consumer各1通过。上述门均0失败/错误，独立审查阻断0。完整产物身份、初次fixture缺失失败、构建限制与平台边界见[Code设计M4](code-provider-design.md#m4-正式后端装载与平台打包)；它取代M2/M3的test-only边界。

Code 迁移沿革：用户当时授权在新基线上按已审设计分批移植统一结构化规则、AST／DSL和SLEIGH provider，
仅用已有PRIO、PID/TGID验收，不推导新规则。执行批次与进度见[Code设计的当前实施批次](code-provider-design.md#当前实施批次)。
此授权取代下文文档迁移阶段的“只迁文档”限制；迁移结果和旧树冻结状态保留。

用户选择“采用 main 新基线，保留旧研究树供后续移植”。分支 `codex/code-main-design`
基于 main 的 `c7f22534f73b29e6feeb49488bf8312e272b43a7`，沿用其完善后的双语文档、共享示例和维护者导航。
[Code provider 与结构化规则设计](code-provider-design.md) 记录该批 Code 设计，
包含 SLEIGH 接入、Java／Kotlin 编写入口、PRIO／PID/TGID、多调用者证据和普通代码形态 predicate。

旧分支 `codex/code-research-preserved` 的源码、未提交实验及原证据保留，旧计划冻结为历史。
文档迁移阶段只校正 main 与旧研究 API 的差异；该阶段限制现已被上文实施授权取代。
M1/M2 的 Java AST、Kotlin DSL、统一求值与 SLEIGH 隔离接线已实施，定向65项全通过；
独立实现审查阻断已关闭，M3双语文档同步完成。最终engine回归824项：776通过/48跳过/0失败/0错误；
隔离SLEIGH36项全通过，Gradle与Javadoc检查exit0。上述为M1–M3历史计数；Android native现由M4结果取代，真实输入／实体设备／发布仍未验收或未授权。
新增[规则指南](../guides/code-rules_ZH.md)与当时的未发布兼容说明（现归入 [1.1.0 说明](../release-notes/1.1.0_ZH.md)），不更改0.1.0发布范围。

沿革 MAIN-BASE-01：旧树带未提交研究成果，依 AGENTS.md §8 提出新基线或显式检查点提交两种路径；
用户选择前者，因此未提交、stash 或变基旧树。

## 文档入口整理（2026-12-26）

按用户要求参考 SQLAlchemy 的统一教程与任务导航，整理现有首版文档。
README 负责项目入口；docs/README 负责调用者阅读路径；CONTRIBUTING 负责维护者入口。
安装与发布操作分别集中，模块边界归维护者文档，API 索引指向现有源码和 Javadoc。
未改变公共 API、制品或发布状态，未将未来／历史研究混入当前使用指南。

```mermaid
flowchart TD
    Readme[README] --> Docs[调用者文档首页]
    Docs --> Learn[安装与第一次调用]
    Docs --> Tasks[按任务查指南]
    Docs --> Reference[API 与格式参考]
    Readme --> Contribute[CONTRIBUTING]
    Contribute --> Development[构建、模块与发布]
    Contribute --> Plan[当前计划与历史]
```

## Maven Central、GitHub Packages 与 GitHub Release

按用户要求，在 [Publish to Maven Central and GitHub Packages](../../.github/workflows/publish-maven-central.yml) 中使用两个 job。保留两个模块的 Maven 坐标、签名、Central 上传任务及 Release 附件来源。

- 新增 GitHub Packages 发布目标。按 [GitHub Gradle registry](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry) 和 [Gradle Maven Publish](https://docs.gradle.org/current/userguide/publishing_maven.html)，根 `build.gradle.kts` 统一注册本仓库的 Maven 发布地址，复用 engine 和 android 的签名 publication。只为 `publish` 增加 `packages: write`，Gradle 以运行人和内置令牌认证，不新增 Secret。消费示例仍使用 Central。
- 同一次 Gradle 调用执行 Central 和 GitHub Packages 两个目标。两处均成功后才进入 Release。仓库间无原子提交，部分失败时只补缺失的仓库和模块，不重发已发布版本。更新中英文发布说明；本地核对任务图、离线聚合、模拟 Maven 端点的两个模块和 CI 语法，不向远端发布或补发 0.1.0。
- `publish` 用 job 条件限定 `main` 或标签。读取 `VERSION_NAME` 后仅检查标签是否匹配，删除版本正则与 Secrets 预检。签名和认证交给 Gradle 与 Central。
- 按 [nmcp 1.6.2 的模块仓库布局](https://github.com/GradleUp/nmcp/blob/v1.6.2/nmcp/src/main/kotlin/nmcp/internal/DefaultNmcpExtension.kt#L17) 从各模块 `build/nmcp/m2` 直接选择当前版本主 JAR、AAR，省去复制和改名。[upload-artifact 保留公共根以下的目录](https://github.com/actions/upload-artifact#upload-using-a-wildcard-pattern)，softprops 递归匹配两个确切文件名。升级插件时用 `nmcpZipAggregation` 核对路径和聚合包内容。
- 按 GitHub Actions 的[同次运行制品传递](https://docs.github.com/en/actions/how-tos/writing-workflows/choosing-what-your-workflow-does/storing-and-sharing-data-from-a-workflow)和[单独重跑 job](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs)机制，`publish` 输出版本号、保存 JAR 和 AAR，`release` 通过 `needs` 取得版本和成功状态，下载本次制品。取消跨工作流触发、运行编号输入和运行身份查询。
- 仅 `release` 获得仓库内容写权限。按用户要求采用 [softprops/action-gh-release v3.1.1](https://github.com/softprops/action-gh-release/blob/v3.1.1/action.yml)，固定提交。由 Action 创建缺失标签、生成变更说明并上传本次构建的两个指定文件。正文保留 Maven 坐标、中英文文档和运行链接，取消手写摘要。缺文件失败，同名附件不覆盖。无需等待 Central 同步。
- 按用户要求删除标签和 Release 预检及跳过条件。`release` 只下载制品并调用 softprops。[已有标签的目标提交由 GitHub 保持不变](https://docs.github.com/en/rest/releases/releases#create-a-release)。Action 可复用草稿、更新正文并补齐缺失附件。GitHub 发布失败时只重跑 `release`。本地验证不上传，完整链路待下次正式发布验证。

```mermaid
flowchart TD
    Publish[publish · 同一次 Gradle 构建] --> Central[Maven Central]
    Publish --> Packages[GitHub Packages]
    Central --> Artifacts[输出版本并直接保存 nmcp 主 JAR 和 AAR]
    Packages --> Artifacts
    Artifacts --> Release[release · 下载本次制品]
    Release --> Attach[softprops · 发布说明和两个附件]
```

0.1.0 的运行没有保存制品。一次性补发只允许已核实的运行 `51882538745`、提交 `46de83f2b3cc0cddb9737cc138fa42de0d06f13d`、版本 `0.1.0` 和已记录的两个 Central 文件摘要，已通过[独立补发任务](https://github.com/NickJi2019/KernelSymbolExtractor/actions/runs/51887970989)创建 [v0.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v0.1.0)。公开下载的两个附件均与版本说明中的 SHA-256 一致，补发特例已删除。补标触发的旧上传任务已在 SDK 准备阶段取消，未执行 Maven 上传。

J2-BUILD-01：正式 runtime 构建入口两次失败后停止门重试并定位。首次是 applied Gradle script 不继承主脚本插件 classpath，改用脚本显式 buildscript 固定 Shadow；第二次是产物尚未解包时 CopySpec provider 在依赖解析阶段枚举 Guava JAR，属于任务输入时序问题。修正为发行包内固定 Guava 路径、由 prepare 任务先解包并核验；不放宽内容／摘要核验。两次均未执行 runtime 行为门，不计为语义失败。
