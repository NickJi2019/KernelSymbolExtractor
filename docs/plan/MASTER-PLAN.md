# KSE 当前计划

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

性能证据位于 [jdk-input-c-20261229](/Users/nickji/.codex/builds/KernelSymbolExtractor/evidence/jdk-input-c-20261229)：1,000 次相同 25 查询绑定，allocated 183,201,264→6,064,616 bytes（约 -96.7%），单次计时 230.99→12.48 ms。快照+逐字节比较+关闭的三个样本为原 48.08/35.52/42.92 ms、新 85.75/20.43/21.36 ms，冷启动波动明显，不单独承诺稳定传输倍率。第一次 direct fill 计时有回退，后续无并行测量的 old/new/new/old/old/new 三对中，100,000 次 fill 的 heap allocated 中位数 18,689,816→11,201,384 bytes、direct 30,674,904→12,000,000 bytes；对应耗时中位数 67.58→66.80 ms、91.33→66.87 ms。主要可信结论是分配下降；JIT／调度变动存在，不以一次计时冒充普遍性能。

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

R-JDK-MAIN-AB-REAL：请求 SHA256 和两镜像／产物 SHA256 绑定在 [持久证据目录](/Users/nickji/.codex/builds/KernelSymbolExtractor/evidence/jdk-input-main-20261228) 的 A-identity.json／B-identity.json。Sony 5.10 与 5.15 各 25 项完整 JSON 分别 98,466／242,588 bytes，A/B 逐字节一致，terminal 均 completed；5.10 保留 exit 1 的未全命中状态，5.15 exit 0。5.15 完整 BTF 流 1,874 条、330,528 bytes，含 621 个 TypeBegin／TypeEnd、592 个 Member，A/B SHA256 均 57969225424743a34e6f1918f75a489a85848784a7f706dcc6543bf922b7fa3f。公开扫描仍分别构建 provider LayoutTokenStore 和 RecordProtocolSink validator，完成时核对完整 summary，不共享 token store；两个成功流均关闭且临时目录为空。记录边界观测到两轮相同的 95,650 bytes／2 文件临时占用，该数字不声明捕获所有时刻的峰值。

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

## 当前状态与整理批次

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

## 待设计需求：CLI 双入口与源码辅助规则生成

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

当前执行入口：用户已授权在新基线上按已审设计分批移植统一结构化规则、AST／DSL和SLEIGH provider，
仅用已有PRIO、PID/TGID验收，不推导新规则。执行批次与进度见[Code设计的当前实施批次](code-provider-design.md#当前实施批次)。
此授权取代下文文档迁移阶段的“只迁文档”限制；迁移结果和旧树冻结状态保留。

用户选择“采用 main 新基线，保留旧研究树供后续移植”。分支 `codex/code-main-design`
基于 main 的 `c7f22534f73b29e6feeb49488bf8312e272b43a7`，沿用其完善后的双语文档、共享示例和维护者导航。
[Code provider 与结构化规则设计](code-provider-design.md) 是本入口指向的唯一活动 Code 设计正文，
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
