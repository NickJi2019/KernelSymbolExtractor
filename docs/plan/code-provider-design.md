# Code provider、结构化规则与编写入口设计

[返回当前计划](MASTER-PLAN.md) · [当前发布文档](../README_ZH.md)

## 当前实施批次

正式后端由 [MASTER-PLAN 的 J2](MASTER-PLAN.md) 完成 Java SLEIGH 替换；P1已实施下文G2B的通用predicate扩展，平台门状态以唯一计划为准。下文M1–M4为当时的实施沿革，其中predicate未开放和JNI平台限制不再描述当前实现。G2/G2A/G2B仍保存语义设计，当前执行批次只由MASTER-PLAN维护。所有批次均未在此工作中发布。

用户已授权在新基线上按已审设计分批实施统一规则、Java AST／Kotlin DSL与SLEIGH provider，仅复用PRIO、PID/TGID关系验收。本节取代迁移阶段及下方历史记录中的暂停／仅文档授权；不改变G2/G2A语义，不推导新规则，不提交或发布。

| 批次 | 文件与行为闭包 | 验收及状态 |
|---|---|---|
| M1 编写模型 | 新增api/ScalarWidth及api/code下OffsetVariable、CodeRoot、CodeScope、CodeExpression、RulePattern、CodeRule、MemberTarget、MemberOffsetRule、CodeRuleSet、CodePatterns、CodeRules、package-info；新增api/code/dsl/CodeRuleDsl.kt。统一验证留Java模型，Kotlin仅临时作用域与冻结 | 已实施，Java/Kotlin20项通过，原基线回归815项中767通过/48跳过 |
| M2 最小纵向provider | 中性SPI、隔离SLEIGH适配、统一关系runtime、Code资源绑定及报告证据闭包；PRIO、PID/TGID、局部／跨调用／global均走同一入口 | 已完成，Java合同29项、真实SLEIGH36项全通过；只读审查阻断已关闭；最终engine824项中776通过/48跳过/0失败/0错误 |
| M3 文档与整体验证 | 更新双语规则指南、API/导航/模块边界和未发布说明，明确与0.1.0区分 | 已完成；文档caller只读复核无阻断、局部可复制性建议已修正；真实镜像／平台打包／发布仍NOT_RUN |

M1是本次L级移植的首个可单独验证子批。Returns、CallArgument、ValueAt、All、Any、DifferentOffsets均按G2/G2A实现编写模型，后续同一runtime接收；M1不提供伪执行入口。G2B的predicate事实扩展仍保留在设计，不混入本轮三字段验证。

M1兼容与资源：这些类型在main均不存在，新增ScalarWidth只提供U32/U64供规则表达；没有旧构造兼容层。现行五字段CandidateEvidence暂不改，M2才按已审兼容合同扩展。DSL block同步一次、成功/异常均关闭builder，规则集深冻结，不打开输入或native。用户block异常原样传播，模型错误使用ModelConstructionException。All中过滤所引用变量须由同一组合每条可成功分支绑定；不能从不保证绑定的Any支路借变量。

M1绑定传递明确为：Returns取各case表达式变量的并集（constant case可以为空，运行时仍须有可行绑定返回）；CallArgument/ValueAt取表达式变量；All取子关系保证绑定集的并集；Any取交集；DifferentOffsets不产生绑定。最终member output在整条关系保证绑定集中验证，不在Any子节点过早验证。过滤在其所在All及外层All保证绑定上下文内验证；Any不能把某一支路的私有绑定传给其它支路。因此Returns(ZERO→constant, NONZERO→load(pid))合法；Any(Rpid,Rtgid)投影pid非法；All(Any(Rpid,Rtgid),Rpid,Rtgid,DifferentOffsets(pid,tgid))合法，兄弟关系提供两变量的必需绑定。这是G2/G2A绑定合同的实施澄清，不增加新节点或求值能力。

参考回查沿G2/G2A已登记的一手资料：Clang工厂／ast-grep组合对应Java树；Kotlin builders只承担编写表面；CodeQL关系对应绑定验证；不新增语言运行时、parser、依赖或模块。相同规则树供Java/Kotlin使用，函数scope不等同机器路径，验证策略不进入DSL。作者已沿构造→拒绝→冻结→传入未来配置入口核对，M1无资源终结或当前发布行为变化；native和实际报告兼容评审留在M2具体闭包，不能以M1通过替代。

沿革 CODE-PORT-01：用户明确恢复新基线实施；旧研究树保持只读。各批适用门通过再进入下批，旧实验通过不冒充新树验收。

M1实施前审查：code_integration_critic阻断0；rule_author_consumer已确认Returns/Any/All绑定澄清及手写入口。新增验收文件为engine/src/test/java/.../CodeRuleModelTest.java与engine/src/test/kotlin/.../CodeRuleDslTest.kt。

沿革 M1-COMPILE-01：同一构建检查连续两次未通过，依阶段门停批定位；第一次为record accessor遮蔽同名静态children验证器（已显式限定RulePattern）；第二次为DslMarker正确隐藏外层Function receiver，使ReturnCases内bits64/load32不可见。保留marker，通过ReturnCases显式转交同一Function表达式工厂修正，不削弱scope/lifetime验证。未进入M2，待编译及行为检查通过。

M1结果：Java/Kotlin定向20项通过，0失败/错误/跳过；engine回归815项，767通过/48跳过/0失败/0错误。只读caller复核无构造行为阻断；按其意见补完整多caller AST相等断言和Function仍open时ReturnCases已关闭断言后，20项再次全通过。JDK21运行Gradle、编译目标Java17，Javadoc生成通过（原有缺注释warnings保留）。M1门关闭，进入已预审通过的M2a；此结果不代表provider或native验证。

### M2a 中性SPI与隔离SLEIGH适配接线

M1通过后先移植真实语义底座，再接同一规则runtime及报告。M2a文件闭包：main internal/bridge/Aarch64Decoder.java、InstructionSemantics.java；engine/src/sleighTest/java/.../sleigh/SleighDecoderFactory.java及SleighAdapterTest.java；engine/src/sleighTest/native/semantic.cpp和CMakeLists.txt；engine/sleigh-test.gradle.kts及engine/build.gradle.kts的apply接线；sleighTest/resources下唯一test service描述。没有新增Gradle module、Maven制品或production service，Java模型不依赖适配器。后续M2b将本SPI用于provider；不存在后端时保留typed failure/unknown，不回退旧decoder。

SPI仅Factory.open、Decoder.liftWindow(四个word,pc)、close；沿G1 OpenResult/LiftResult/CloseResult和具名failure，删除旧decodeOne及其巨大Capstone映射。InstructionSemantics冻结为本计划G2的revision3，256ops/3inputs/4612longs，SP_EL0及scratch flags与新7种效果按明确tag转换。Java验证node width/slice/arity/target及完整消费；native验证默认RAM、机器分支、窗口/PC不变性及预算。OPAQUE_BOOLEAN只允许已审三种纯布尔效果；其他opcode整条UNKNOWN。

原native Owner、每resource上下文、JNI临界转移finally、线程约束和幂等close保持。handle只在适配器私有实现；版本/语言摘要不符拒绝。固定Ghidra源码仍为前文revision（本轮只读确认HEAD与clean），从已有本地源码构建并记录输入digest/notice，不联网、不复制第三方源码。Gradle任务负责CMake与语言编译，输出仅engine/build/sleigh-test，语言摘要核对固定值。本地host门用现有JDK21、CMake与Ninja；source路径只作为构建输入，生产caller不配置后端路径。将来打包的提取目录/载入策略、Android完整装载与发布身份仍须独立批次，不用test service冒充发布接入。

M2a验收：PRIO LOAD/SUB/RET、PID/TGID SP_EL0/SEXT/ZEXT/SHL/OR/CBZ及原三marker真实lift；wire旧版/坏arity/越界slice/尾部垃圾拒绝；同PC不同窗口拒绝、不同context不污染；open/translate/close/移交失败和预中断，所有本批native owners归零。原四字窗口在EOF不补值的检查属于M2b资源runtime门。参考仍为Ghidra官方p-code与固定源码；机器控制目标和pcode内部跳转分开，不添加第二IR框架。此接线无现行公共签名或发布内容变化，M2b再审报告record兼容。

沿革 M2A-BUILD-01：两次隔离构建未通过后停止进入后续实现并定位；第一处是Copy.source遮蔽源码目录变量，改名ghidraSource；第二处是语言摘要doLast捕获Gradle脚本对象，与默认配置缓存不兼容。源码核验与生成语言身份核验任务显式声明不兼容配置缓存，仍每次执行身份核验，常规engine任务缓存不改；native测试执行结果与Gradle整体成功分开记录。

M2a结果：Gradle整体exit0，真实JNI适配13项通过/0失败/0错误/0跳过；含补充的调用前中断标志保留与owner关闭检查。provider开始前取消仍留M2b，不能由该SPI检查替代。非作者实现定点审查无实质阻断；语言摘要通过固定值核验，test输入显式包括native与SLA文件。两个隔离任务的配置缓存限制已声明，Gradle正常完成并丢弃该任务图缓存。

### M2b 共享求值与provider报告接线

本批先在现行Arm64Image准备路径完成统一AST→SLEIGH→报告闭环；boot/raw/gzip等准备仍由既有parser负责。ELF Code视图及平台打包是后续格式／平台批，不为验证本批另造parser。M1已接受的Returns、CallArgument、ValueAt、All/Any/DifferentOffsets及Argument/SP_EL0/global/pointer来源均接同一runtime；只搬既有三字段及其宿主/来源变体，不新增字段推导。CodeRules.builtin在此阶段只返回三个普通MemberOffsetRule，不挂入其余十二目标或旧solver；十五项扩展保持原计划。

具体文件闭包：新增KernelExtractor配置值对象；修改KernelExtractors、KernelAnalyzer，将显式CodeRuleSet送入既有一次prepare/borrow/merge；新增internal/provider/code的CodeRuleCoordinator、SemanticCodeSession、SemanticPatternRuntime，以及internal/bridge/Aarch64DecoderDiscovery。新增api/code的CodeWordRecord、CodeAddressMapping（本批LinuxImage坐标）、CodeSemanticProof（含Witness/Obligation）、CodeRuleObservation、CodeWitnessSelection；修改CandidateEvidence、FactAttempt、FactGraph、EvidenceIndependence、ProviderKind、EvidenceFamily、ProviderProbeCatalog、EvidenceMethod、FactTargetProjection和FactDependencyGraph的Code枚举/证据接线，以及编译器指出的既有provider穷举分派（只补新kind不支持原操作分支）。CodeRules补三个既有规则。测试在engine/src/test的CodeEvidenceTest、CodeProviderContractTest及sleighTest的SleighRulesIntegrationTest，沿用M1编写tests。源码外不新增运行服务、依赖、模块或发布物。

配置与兼容：默认KernelExtractors.extract及new KernelAnalyzer仍使用空CodeRuleSet；withCodeRules(base, extras...)只按显式输入追加不可变规则，返回阻塞KernelExtractor，提供extract及配置后的analyzer以复用prepared入口。不加入尚未证明的默认Code生产后端；sleighTest服务供集成验收，生产缺后端为具名不完整观测。CandidateEvidence新增codeRule/codeSelection两个optional，保留五参数构造（两者为空，仅非Code）；FactAttempt.FromSource新增codeRule，保留旧四/五参数构造和viewProvenance，FromProvider保留旧四参数构造。record组件/反射/相等性形状改变以及新provider/family枚举的穷举源码影响须在未发布说明明示；旧构造二进制描述符保留，旧方法/非Code结果不变，不覆盖发布版本。

公开配置值提供`extract(KernelSource, FactQuery<?>...)`、`extract(List<? extends KernelSource>, FactQuery<?>...)`及`analyzer(): KernelAnalyzer`。`configured.analyzer().analyzePrepared(request, resources[, textImageOffsets, deviceTreeBindings, externalCalls])`沿当前ExtractionOutcome合同，仅借用已准备资源，不再prepare、不接管caller owner。默认空规则完全跳过Code规划、后端发现及Code attempt；仅caller显式只选Code的请求按UNSUPPORTED终态报告，不影响旧默认结果。Code存在时，其依赖mergePlanned阶段独立于hasMappedStaticData；borrow eligible显式纳入Code接受的Arm64Image。

证据闭包沿G2A：Code候选必须携带同一完整observation/proof和非空selection；构造检查范围/映射/物理支持，FactGraph核对目标、STRUCT_MEMBER、值、输出以及同值witness全集，并核对attempt对同一observation的引用及dependencies与supportingFacts。非Code不能挂Code引用；Code不能借旧构造逃过校验。投影/纯merge保留codeRule与selection，复用FactGraph校验；EvidenceIndependence只按同mapping及root对象身份的逐输出binding sites保守union-find合组，任何交集或分离未证不得加票。G2B predicateValue/CodePredicateQuery未在本批开放。

执行与资源：协调器只向FactDependencyGraph加入显式宿主、callee/global及必要_text查询，消费其终态；每次collect唯一SemanticCodeSession按resource拥有reader、四字窗口/lift账本、预算和native context，串行执行。支持范围内所有规则共享读取与翻译；caller借用结束前先关闭native，cleanup failure走既有CLEANUP异常终态，中断标志保留。未知opcode/控制/调用/地址/预算不产伪成功，符号缺失闭域与冲突/未完成分开；依赖INVALID/FAILED/CONFLICT沿既有报告传播。无匹配规则UNSUPPORTED，有规则无输入NO_CANDIDATE且complete=false。

求值直接执行G2合同：路径状态含值、root条件、stack及调用上下文；只常量/精确root零非零可分支。Return continuation、callee-saved/SP恢复、caller clobber、私有栈16KiB/128槽、深度2和每关系128绑定按原界限执行；字段写未知，ValueAt STORE_VALUE仅在写前观察匹配值。Returns域开放不生成关系witness，同一变量赋值须满足全部可行返回；局部前缀保留已证witness并标覆盖未闭合。All/Any连接正关系；DifferentOffsets可作为待绑定过滤随tuple传到外层All，最终必须解析，不能因求值顺序丢失合法的外层绑定。global常量地址只在_text4KiB对齐已证时解释；每次pointer读取具有独立identity，不读静态初值。

验收：旧PRIO五向量、PID/TGID packed与marker；Java/Kotlin同AST进同一公开extract；同helper复用不重复计数、独立inline支持、不同候选CONFLICT、Any未知不被掩盖；局部无RET与一/两层callee、global及重复指针读负例；共享read/lift、EOF、缺失/冲突符号、后端缺失、wire/native失败、预中断/执行中取消/cleanup；伪造空selection/错误目标/值/裁剪witness及纯merge拒绝。现行非Code回归最后运行一次。各项先NOT_RUN，实际适用范围据结果记录，不据旧日志宣称通过。

参考与作者回查：仍沿G2/G2A已审Ghidra、angr调用效应/有界展开、CodeQL关系及Clang工厂映射；现行FactGraph/FactDependencyGraph作为唯一报告校验与依赖owner，不引入angr运行时、独立solver/report或全局map。作者沿公开配置→prepare→依赖→borrow→共享lift→关系→selection→merge→close核对，旧研究的专用BuiltinCodeRule、OffsetPattern与decodeOne不接回；新增配置对象只持规则数据，是多次阻塞调用需要的独立配置状态。

## 当前基线与授权

### M4 正式后端装载与平台打包

**历史 JNI 实施记录，正式后端已由 J2 取代。**

> 正式后端当前使用 Java runtime，来源、隔离、owner、打包和验收以 [MASTER-PLAN J2](MASTER-PLAN.md) 为唯一入口。以下 M4 native 装载、平台矩阵与 wire 条目保留为差分 oracle 的沿革，不再定义正式后端；本文件 AST／DSL／中性 SPI 合同不变。


用户已授权继续正式JVM/Android接入，仅已有PRIO、PID/TGID验证，禁止新增规则和发布。属于JNI/native、资源owner、平台及artifact内容的L级增量；两个现有Maven坐标不变、不增加module/classifier，不执行publishToMavenLocal、远程发布、commit或push。旧研究树保持只读。

**目标矩阵与兼容。** 本批可构建/运行的JVM是macOS arm64、Java17字节码/JDK21执行；其他JVM平台无对应bundled native时typed NATIVE_UNAVAILABLE，不能称为支持。Android先arm64-v8a，固定NDK28.2.13676358、CMake3.22.1，API31及以上为已文档化Java API基线；补齐AAR minSdk31以如实表达List.copyOf等既有要求（此前manifest写1，文档已要求31，属于manifest兼容形状修正，未发布说明明示）。16KiB ELF页对齐与4KiB/16KiB ART执行分开验证。现无连接设备，有已安装API31与API35 16KiB模拟器；仅以临时运行方式启动，不修改其配置、不wipe或保存新snapshot。模拟器结果不冒充实体设备或真实kernel支持。

**参考调查与双向评价。**

| 参考及一手来源 | 概念、复用与差异 | 本批评价 |
|---|---|---|
| [Xerial SQLiteJDBCLoader](https://github.com/xerial/sqlite-jdbc/blob/master/src/main/java/org/sqlite/SQLiteJDBCLoader.java)、[其临时目录清理问题](https://github.com/xerial/sqlite-jdbc/issues/1155) | 采用平台资源选择、私有临时文件、显式System.load、classloader生命周期；不引SQLite依赖、不复制代码 | 无caller自定义native路径、系统库搜索fallback或目录扫描清理。只删除本次owner创建的路径；失败必须具名，临时产物与VM已装载镜像不同owner |
| [Android CMake集成](https://developer.android.com/studio/projects/configure-cmake)、[JNI边界](https://developer.android.com/ndk/guides/jni-tips) | 复用AGP externalNativeBuild/AAR ABI打包和System.loadLibrary；单一JNI实现、阻塞、线程归属 | Android不解压动态库、不需要Context、不引平台类型进AST或SPI；JNI名字由consumer规则保留，不带测试故障开关 |
| [Android 16KiB页](https://developer.android.com/guide/practices/page-sizes) | 使用r28c与显式ELF对齐，检查APK和实际ART | ELF检查、AAR/APK内容和16KiB设备执行是不同门，不能用交叉编译替代运行 |
| 固定Ghidra revision的Sleigh::initialize/SleighBase::decode与许可证、certification.manifest | 继续复用SLEIGH；其默认initialize通过路径打开SLA，protected decode可由小型子类从内存加载，再调用现有initialize初始化缓存 | 采用已验证SHA的bounded SLA bytes，JNI不接受caller文件路径；不复制Ghidra初始化算法、不修改其源码、不引第二parser。内存加载须原字回放既有向量验证 |

原源码revision `8ca9077040cc43cd790babcfccf19475622a3e9a` 与SLA摘要保持不变。构建仅使用已存在、revision和clean状态核验通过的本地Ghidra checkout；允许构建时显式指定其目录，默认沿现有研究位置，不在运行时读取此路径，也不自动拉取或fallback其他版本。维护者构建前提写文档。Apache-2.0正文、NOTICE、涉及的Bison生成器例外header、许可manifest及输入digest随包含binary的JAR/AAR保留；Android静态libc++的NDK NOTICE也随AAR保留。系统zlib动态链接，不打入额外zlib源码。来源与许可核验只覆盖实际SLEIGH源/语言，不把Ghidra UI或图标带入。

**单一实现与装载。** 将native/CMake从sleighTest移动到engine/src/main/cpp，production Java适配器置于internal/sleigh。唯一production service位于engine main resources；Android消费同一engine factory，不添加第二factory造成ServiceLoader歧义。factory只在实际Code open时装载，空规则/非Code调用不加载native。默认规则仍为空，正式装载不等于隐式启用builtin。

固定构建描述文件 `engine/src/main/sleigh/backend.properties` 是Ghidra revision、SLA摘要、wire3与JNI ABI revision的owner。Gradle生成manifest，包含KSE版本、JNI源码摘要与native identity；CMake把同一identity编入native握手，Java检查后再open。JVM包内native另带SHA-256与长度，SLA固定摘要和长度上限在读取时验证。identity仅标识backend/build输入，不加入用户FactReport或作跨来源同核声明。Java工厂不依赖Android类；Dalvik VM走System.loadLibrary("kse_sleigh")，JVM按OS/arch选择包内路径，其余平台缺资源返回具名失败。没有运行时库/SLA路径属性或加载失败后换实现。

JVM提取库至本classloader唯一、权限受限的临时目录，bounded copy及digest核验后System.load。成功后立即删除所拥有的临时文件和目录；加载的native image由VM/classloader拥有至卸载，禁止伪称decoder.close会卸载库。finally同样处理失败路径，删除失败保留typed CLEANUP_FAILED且不开始分析；不扫描其他调用的临时文件、不用deleteOnExit掩盖清理。装载结果在classloader内同步一次，失败终态不忙等重试。SLA验证后的私有bytes可由该loader复用；每次openNative复制到其临时C++流，只让resource-owned Owner持有已解析语义，无SLA临时文件。JNI资源移交维持unique_ptr→Java ready的finally闭包，先close所有decoder再释放borrow。

失败映射：平台/资源缺失或System.loadLibrary/装载失败为NATIVE_UNAVAILABLE；内容digest、native identity或wire不符为VERSION_MISMATCH／SEMANTIC_CONTRACT；owner构造失败为OPEN_FAILED，实际native allocation failure具名ALLOCATION_FAILED；native/Java致命错误不吞掉。装载临时清理失败为CLEANUP_FAILED，对应Code失败attempt；已经打开decoder的close失败继续沿现有顶层CLEANUP终态。错误不记录输入内容、用户路径或凭据。

**产物取舍。** engine JAR提供Java/Kotlin、service、SLA、法律资源与当前JVM平台native；Android AAR提供arm64-v8a/libkse_sleigh.so并依赖同版本engine。维持现有两坐标意味着Android消费的engine还可能携带未使用的macOS资源（当前约630KiB）；Android loader不尝试装载它。本轮接受此明确体积代价，不为消除此体积增加variant/classifier、平台registry或caller配置。sourcesJar纳入本库JNI/CMake/固定构建描述，二进制provenance不含用户绝对路径。

**文件闭包与顺序。**

1. M4a共享正式底座/JVM：移动engine/src/sleighTest/native/{semantic.cpp,CMakeLists.txt}至engine/src/main/cpp；新增internal/sleigh的SleighDecoderFactory、NativeBindings、SleighLibrary与backend.properties；将现有wire解析移入正式factory。新增engine/sleigh.gradle.kts统管来源、host编译、SLA编译、资源及legal打包；engine/build.gradle.kts接线main/service/sourcesJar。sleigh-test.gradle.kts只保留隔离故障测试编排，测试factory只装饰正式decoder，不再拥有第二JNI/wire实现。测试classpath以过滤后的main资源替换production service，仅测试故障decorator；正式packaged门只使用原始JAR/service。现有Sleigh*Test移到相同internal测试包、更新fault wrapper，保留故障/close/线程/窗口检查，CodeProviderContractTest原“生产无后端”例改为正式入口成功，缺资源/坏摘要另在loader边界检查。新增PackagedSleighTest从实际JAR执行既有三规则；新增loader边界测试。M4a通过再进M4b。
2. M4b Android：android/build.gradle.kts的NDK/CMake、ABI、minSdk、测试runner及必要固定androidx测试依赖；android/consumer-rules.pro替换旧不存在adapter规则，保持唯一factory构造和JNI符号类；同一个CMake Android分支不建host编译器、不使用host JNI头，静态libc++、16KiB链接对齐。新增CodeBackendInstrumentedTest，复用既有三字段向量；接通既有androidTest/jvmLinkageTest source与依赖，保留既有其他测试，不清理样本。CodeRuleCoordinator新增两处Stream.toList改为API31可用Collectors.toList；其它生产文件只有真实Android linkage失败证据时再定点登记必要闭包。
3. M4c验证/文档：packaged JAR与AAR内容、唯一service、identity/digest/legal、JNI导出和ELF对齐；公开JVM/ART提取、重复调用与并行独立context、取消/cleanup、默认无Code，以及engine/Android相关回归。更新双语Code指南、模块边界、Android说明和unreleased；不把模拟器或合成向量写成真实内核支持，不发布。

**阶段门。** 作者已核对配置→service→平台装载→SLA验证→context→borrow→关闭→报告，新的变量仅为loader/packaging/内存SLA入口。非作者code_integration_critic及rule_author_consumer均已只读审查通过，阻断0；按用户本次授权实施，不另加无必要确认。两者要求实际接通consumerProguardFiles并验证release shrink后的装载，纳入M4b。每个gate连续失败两次先定位根因。M4最终执行结果见下表；旧M2/M3通过未被当作本批证据。

```mermaid
flowchart TD
    Rules[Explicit CodeRuleSet] --> Engine[Existing coordinator and bounded runtime]
    Engine --> Factory[One production SleighDecoderFactory]
    Factory --> Loader[Classloader-owned library and verified SLA bytes]
    Loader --> JVM[JAR native resource / private temp / System.load]
    Loader --> ART[AAR ABI library / System.loadLibrary]
    JVM --> JNI[One JNI bridge and fixed identity]
    ART --> JNI
    JNI --> Context[Per-resource SLEIGH owner / in-memory SLA decode]
    Context --> Report[Existing evidence ledger and FactReport]
    Context --> Close[Decoder close before borrow release]
```

**M4最终结果（本地源码构建，未发布）。** 独立设计/实现critic及caller复审均已关闭阻断。新规则数0，现有PRIO/PID/TGID语义不变。

| 门 | 实际结果 |
|---|---|
| engine完整回归 | 828项：780通过、48跳过、0失败、0错误；Gradle exit0，6m55s |
| 正式适配器的SLEIGH集成 | 36通过、0失败/错误/跳过；包括原DSL、来源、异常及资源门 |
| 实际JAR入口 | 2通过、0失败/错误/跳过；三字段、唯一service、重复/并行context |
| Android host | 25项：22通过、3跳过、0失败、0错误 |
| API31 / 4096页 ART | CodeBackend/JvmPlatformLinkage/MemoryFile共11通过、0失败/错误/跳过 |
| API35 / 16384页 ART | 同三类11通过、0失败/错误/跳过；getconf实际确认16384 |
| release R8固定Maven consumer | 两个平台各1通过、0失败/错误/跳过；每项公开extract重复两次、三字段精确值/usable/complete |
| 产物归属与打包 | generatePom/metadata+本地staging；releaseRuntimeClasspath两个GAV/SHA-256对应本次产物；.module文件名/长度/摘要一致；唯一engine service，AAR无第二service，test fault decorator不入JAR |
| Android native/legal | AAR含arm64-v8a .so、consumer proguard及Ghidra/NDK legal；ELF各PT_LOAD为0x4000；library测试APK和最终release APK均通过zipalign -c -P 16 4 |
| 文档 | 中英文规则指南、模块边界、Android说明、unreleased和MASTER同步；相对文件链接核对通过，git diff --check通过 |

本次环境：JDK21、Java17目标，macOS arm64；Android构建NDK28.2.13676358/CMake3.22.1。API31模拟器fingerprint为`google/sdk_gphone64_arm64/emulator64_arm64:12/SE1A.220630.001.A1/9056438:userdebug/dev-keys`；API35为`google/sdk_gphone16k_arm64/emu64a16k:15/AE3A.240806.043/12960925:userdebug/dev-keys`。两个只读AVD会话由本批启动并在完成后关闭，未wipe或保存snapshot。

本地engine JAR SHA-256：`12c1f6fdd43a025503c89d0e2b37b079506d9a9d95302ee4e3df0480faa1d307`；Android AAR：`48b5c9239d70a3183e5936af8efd79a5ad9ba80c4fa5bd82578874bfb20eefd2`。路径分别为`engine/build/libs/engine-0.1.0.jar`和`android/build/outputs/aar/android-release.aar`；当前version元数据0.1.0仅指未发布本地构建，不表示覆盖已发布版本。SLA/源码revision由backend.properties固定；合成输入保留在测试源码，不新增真实镜像支持声明。

已完成的正式平台边界为macOS arm64 JVM与Android arm64-v8a API31+；其它JVM平台未提供后端。完整Kotlin stdlib/DSL shrink优化、真实内核、实体设备、ELF Code视图、predicate以及发布仍未验收或未授权。首次未过滤ART运行的11项fixture缺失失败单独保留下方沿革，未写成PASS。构建来源/打包任务当前不复用configuration cache；这是构建限制，不是运行时fallback。

沿革 M4-AUTH-01：用户明确将test-only适配器推进正式JVM/Android运行与打包；保留三字段范围和不发布限制，M4取代M2/M3平台接入延期状态，真实输入/其他平台仍分开报告。

M4a执行：macOS arm64正式JAR的唯一service与PRIO/PID/TGID、重复/并行独立context两项通过；迁移后的SLEIGH集成36项及入口/loader7项通过，均0失败/0错误/0跳过。首次测试编译漏KernelSource import，定点补齐后通过；不是native失败。Ghidra内存初始化通过同一既有向量。构建任务显式不兼容configuration cache，当前会丢弃cache并输出说明，不影响成功结果。

M4a独立审查记录：M4A-OWNER-01要求目录创建后立即保护并分别尝试文件/目录清理、SecurityException归CLEANUP_FAILED且不覆盖fatal Error；M4A-ALLOC-01要求lift bad_alloc也归ALLOCATION_FAILED；M4A-MANIFEST-01要求坏Properties格式归VERSION_MISMATCH。均定点修正，增加wire/malformed反例，OWNER提交原critic复审后才进入后批。

M4a复审关闭：原critic核对上述三项原条件均满足、阻断0；重跑SLEIGH36/JAR2/入口与loader8全通过，0失败/错误/跳过。M4b-GATE-01：Android构建连续两次失败后停批定位；首次是AGP9旧sourceSets访问类型不兼容，按官方SourceDirectories改generated variant资源接线；第二次是新增测试误写ArtifactSource.open而合同为openRead，已逐项重新核对测试caller入口/prepare/lease签名后定点修正。两次均非native语义失败，不扩大产品合同，恢复本批验证。

M4b产物归属补充：原caller要求releaseRuntimeClasspath解析的两份KSE产物按GAV及SHA-256与本次staging清单核对，拒绝project component/substitution；生成.module的文件名、长度、摘要也须对应本次复制内容。只检查本次明确文件集合，不clean或删除历史证据。相同0.1.0坐标不能替代该字节身份门；此本地验证不表示0.1.0发布物已更新。

M4b执行沿革：API31首次未过滤instrumentation运行24项，13通过、11因旧真实输入fixture/run-id缺失失败；未篡改旧测试或将其记PASS。按本批改动面选择CodeBackend/JvmPlatformLinkage/MemoryFile三类重跑11项全通过；旧真实BTF/boot门仍不属于本批支持结论。release sample产品APK R8已成功，test APK先缺AndroidX runner引用的Error Prone注解、补implementation后又引入仅JDK有的Modifier；连续两次失败后停批定位依赖角色，核对注解为CLASS保留、非运行时调用，改固定error_prone_annotations:2.36.0为androidTestCompileOnly，使R8可解析注解而不将JDK工具注解打进APK。不抑制missing-class检查、不新增生产依赖，恢复该门。

M4b-R8-HARNESS-01：release测试APK构建后，API31 runner在测试开始前缺kotlin.jvm.internal.Lambda。根因是instrumentation与被测APK共享stdlib、应用R8不可见另一个APK的runner引用。sample仅额外保留kotlin.**以维持跨APK测试框架引用；KSE代码仍照常shrink/obfuscate，factory/JNI仍只由AAR consumer规则保护。这验证Java入口/backend的R8装载，不宣称Kotlin stdlib完整压缩或DSL shrink优化已验收；未运行测试的崩溃不计通过。

M4b细化：android默认minSdk31、arm64-v8a，consumerProguardFiles实际注册；CMake从engine extra读取同一来源/identity，构建前依赖verifySleighProvenance；AAR classes.jar包含独立前缀的Ghidra legal和NDK NOTICE，native在jni/arm64-v8a。androidTest接既有jvmLinkage源码及固定runner1.6.2、ext:junit1.2.1，新增既有三规则、默认无Code、重复/并发、预取消与资源关闭检查。release shrink复用samples/android-consumer：新增同一三字段公开调用smoke及instrumentation，release使用debug签名仅供本地验证、R8开启，consumer只通过固定版本Maven依赖。根verification Gradle任务仅generatePom/metadata并将本次JAR/AAR及其元数据复制到build/code-consumer-repository供独占仓库解析；不调用任何publish任务、不写MavenLocal、不修改发布坐标/版本、不冒称已发布版本。不引新module/source副本。API31与API35 16KiB分别运行library debug instrumentation和sample release instrumentation，使用自身启动的只读AVD会话；验证完关闭该会话。ELF PT_LOAD与APK zipalign单独检查，不由设备成功推定。样例/构建细化送原caller只读复核，不改变公开合同或生命周期。

M2b结果：29项Java模型/DSL/报告/配置合同通过，36项真实SLEIGH适配/规则/DSL集成通过，均0失败/0错误/0跳过。包含PRIO原五向量、PID/TGID packed/marker及宽度/shift/guard/同offset负例、同helper去重与独立inline、冲突、Any未知、两层call、global/pointer及重复读拒绝、栈生命周期/局部覆盖/逃逸、循环/预算、真实四字EOF、native失败/预取消/执行中取消/cleanup、无后端和BTF+无Code输入，以及纯merge selection与不完整投影。源码fixture为相应测试类的固定向量；原始测试输出可由Gradle重生。

M2b独立实现审查：code_integration_critic的M2B-STACK-01/M2B-FAIL-01已按原条件修正并复审关闭；rule_author_consumer的no-input适用性与pure-merge完整性传播两项亦已修正、行为验证并复审关闭。native failure立即终止本关系、保留失败义务并清空候选，后续Any预算分支不再执行；不是把失败降成普通UNKNOWN。post-index SLEIGH可能先写SP后LOAD，当前指令按pre/post分配区间检查，指令完成后释放slots。此实现澄清不扩展原frame或失败合同。

沿革 M2B-VOCAB-03：完整回归中的旧EnumVocabularyTest仍冻结main的枚举集合，检测到本批已批准的CODE_ANALYSIS/ARM64_DISASSEMBLY新增项。按实际枚举尾部追加更新测试期望，不放宽闭集断言；后续回归结果单独记录。

M3最终验证：使用JDK21执行`./gradlew :engine:test :engine:javadoc --console=plain`，Gradle exit0，5m33s；XML共824项，776通过/0失败/0错误/48跳过。此前旧枚举断言失败已由本次完整回归关闭。`./gradlew :engine:sleighTest --console=plain`最终36通过/0失败/0错误/0跳过，含Kotlin DSL公开提取调用；29项Code合同已包含在engine计数内，不重复累计。Javadoc任务通过（复用当前源码生成物），当前普通JAR不含SLEIGH adapter、native、SLA或service；新文档本地链接与`git diff --check`通过。新规则数为0，builtin为既有三个目标；旧研究树保持不变，未commit/push/发布。当前本地构建版本仍为0.1.0元数据，不代表新增Code能力已作为该版本发布。

沿革 M2B-COMPILE-01：新增provider枚举后两次编译检查先后指出既有便捷入口和旧ProviderReport validator的穷举未覆盖；已停批检查全部Java provider分派，旧合同入口明确不接受Code，Code仅通过新观测账本进入。修正后重跑编译和集成门，不将编译失败计作行为验证。

沿革 M2B-TEST-COMPILE-02：补充测试两次编译失败后停批核对当前API；原因是测试误引ByteChunk包名、VerificationLevel名称及非公开CombinedFactReport构造。改为现行resource包和公开ProviderFactReport→merge入口；不为迁就测试增开API。只读审查的M2B-STACK-01、M2B-FAIL-01与完整性传播问题按原设计修正并补回归，未关闭前不进入M3验收。

用户于2026-12-26明确选择“采用 main 新基线，保留旧研究树供后续移植”。当前分支 `codex/code-main-design` 从本地main提交 `c7f22534f73b29e6feeb49488bf8312e272b43a7` 建立；迁移阶段只接入设计和文档索引，随后用户授权上文M1–M3实施。不改发布物，不commit/push，也没有对带未提交代码的旧分支强行执行rebase。

旧分支 `codex/code-research-preserved` 的HEAD仍为 `a2f9d4ba2947cc952af8b70ae08523e64f18aac1`，其未提交G0/G1/G2源码、测试和文档保留。该HEAD只标识旧基线，不能当成包含所有未提交实验成果的Git快照。旧MASTER明确冻结为迁移前历史，本文件是新的Code活动设计正文；总入口始终是[MASTER-PLAN](MASTER-PLAN.md)。

main的当前发布是0.1.0元数据能力，两个模块为`:engine`、`:android`；已发布范围以[版本说明](../release-notes/0.1.0_ZH.md)为准。本计划Code/DSL/SLEIGH内容不属于0.1.0；当前已实施的接口与隔离验证见上文M1–M3和[规则指南](../guides/code-rules_ZH.md)，未实施的G2B仍为设计。

| 责任 | 当前main实际拥有 | 后续Code移植需要新增／补齐 |
|---|---|---|
| 输入准备与资源 | KernelResources、PreparedResources、metadata资源及来源映射 | Code可用的有界资源视图／坐标合同；不复制格式parser |
| 查询与归并 | AnalysisRequest、FactQuery、FactReport、ObservationBatch、QuerySemantics、FactGraph | Code查询选择、CODE_PREDICATE及Code观测字段的统一投影 |
| 证据验证 | EvidenceIndependence按family/recipe处理 | 候选witness selection及物理支持去重；当前main没有旧Code物理去重分支 |
| 规则与配置 | main无api.code、KernelExtractor配置对象、withCodeRules | Java模型／工厂、Kotlin编写包、配置入口、所有示例所需类型 |
| provider／native | main无ARM64_DISASSEMBLY、CODE_ANALYSIS、Aarch64Decoder、CodeRuleCoordinator、decoder-shared或jvm-decoder模块 | 隔离SLEIGH适配与同一求值器；不恢复旧字段solver、Capstone或旧默认Code入口 |
| 报告模型 | CandidateEvidence现为五字段record，无codeRule/selection | 拟添加两个optional引用并保留现有非Code用法；FactGraph闭包校验及兼容性测试 |

下文沿用旧研究的G0–G2B标识以便追溯，**“已审”只指语义设计，“已验证”只指明确标注的旧研究证据**。旧研究内的API过渡构造器、legacy builtin兼容路径不是当前main的产品事实；后续若无需它们即可不迁入。对现行0.1.0 API的修改必须按当前工程规范做真实兼容审查，不能以“研究版变化”豁免。

## 目标、保留范围与后续批次

保留已审方向：同源SLEIGH最小JNI适配、Java友好的不可变规则AST、Kotlin编写入口、共享有界值流执行器、带来源/完整性/终态的既有报告；多调用者物理交叉验证与普通predicate事实也由同一模型承载。先复用已有PRIO、PID/TGID和旧代码形态检测条件，不推导新的字段规则。十五项目标的后续前期推导仍以用户确认的common-android12-5.10为依据，研究来源不等于二进制验证。

| 阶段 | 当前状态与恢复实施时的入口 |
|---|---|
| 文档迁移 | 已完成新MASTER索引、本文件及旧MASTER冻结指针；M3基于main原导航补充未发布接口 |
| G0/G1旧成果 | 保留作迁移参考；新树M2a/M2b已独立验证固定SLEIGH来源、16字节窗口、resource-owned context和规则路径 |
| 首个Code移植批 | 上文M1–M3记录新树API/资源/报告接线与实际结果；不把旧全engine通过当新树通过 |
| G2/G2A | 复用本文件已审合同：PID/TGID、局部/跨调用/global、Java/Kotlin、多来源交叉验证；保持明确UNKNOWN边界 |
| G2B | 普通代码形态predicate和absence；仅迁移已存在的检测语义，不新增补丁算法 |
| 平台/发布 | 正式JVM/Android和本地固定坐标consumer改由M4独立门记录；真实镜像、实体设备、发布及默认Code启用仍未验收/未授权 |

## 文档如何随实现补齐

只在已实现且对应验证通过后更新面向调用者的页面；不预建空Code指南或把草案放进0.1.0教程。

| 实施产物 | 对应文档位置 |
|---|---|
| 新公共API与证据合同 | Java Javadoc为签名权威；扩充现有`docs/reference/api.md`及`api_ZH.md`索引、证据参考 |
| 第一条可运行Code调用 | 在现有共享Java/Android示例结构中增加已验证例子，链接统一extraction教程；不复制第二套示例工程 |
| 规则编写与多来源查询 | 能力成立后增加按任务组织的Code指南，中英文导航同批连接；DSL示例由编译门验证 |
| 资源/格式支持变化 | 修改现有输入和prepared-resource指南，不把parser合同搬到规则指南 |
| 架构/native变化 | 修改现有维护者模块边界／构建说明；计划只记录未完成项和证据 |
| 首次发布Code | 新版本release notes说明实际支持与兼容变化，不修改0.1.0已发布能力声明 |

## 集成职责与冻结的底层约束

M2已建立的链路为`KernelAnalyzer → CodeRuleCoordinator → SemanticCodeSession/Runtime → ObservationBatch → 现有reconciliation → FactReport`。资源准备、借用、归并owner沿main；M4将SLEIGH适配器迁入engine正式service/JNI，JVM和Android共享实现。平台矩阵、装载及验收以M4为准。pypcode仅为旧实验对照工具，Python不进入Java/Android调用链。

旧G1已验证的最小约束继续作为移植输入：`liftWindow(List<Integer> fourWords,long pc)`提供真实16字节窗口，每次翻译消费4字节；EOF不补NOP/零。每collect每resource独占native context，按PC记录窗口不变性，防止SLEIGH缓存跨resource复用。COPY/LOAD/ADD/SUB/ZEXT等中性效果及wire revision2属于旧G1；G2扩展为下文revision3。私有handle不越过adapter，取消先收束使用者再关闭context/borrow。原预算4096words/1024lifts/4096states/8192表达式、256ops/3inputs/4612longs为移植参考边界，不公开为caller配置。

旧G0来源固定Ghidra revision `8ca9077040cc43cd790babcfccf19475622a3e9a`，SLA SHA-256 `4413de530fd253a480416a1e10a7b503dcc868fbfdff6a7a6f42035d306486df`。旧G0 host/ART各12项通过；旧G1最终定向28项通过，旧广回归1102项中1053通过/49跳过/0失败/0错误，但部分后续修正只重跑定向门。此记录不是当前main或新工作树的验证。G1持久结果`result.json` SHA-256 `4cb1ccbaeb8ce7e90cba866c796b2bc6f89780292fac06afa3b6b850e3b896ef`，原研究证据位置和精确运行材料保留在旧树冻结记录，不为迁移复制实验包。

### 公开调用、规则与报告

普通调用保持阻塞式，source 与查询形状不因 lifter 变化：

```java
var query = FactQuery.memberOffset("task_struct", "prio");
var report = KernelExtractors.extract(source, query);
var result = report.result(query);
// 候选、complete、usable 和 diagnostics 仍通过既有 FactResult 消费。
```

拟新增 `ProviderKind.ARM64_DISASSEMBLY` 与 `EvidenceFamily.CODE_ANALYSIS`，沿用旧研究命名，不将其误称为当前 0.1.0 枚举成员，也不另增 SLEIGH provider kind。拟新增的 `KernelExtractors.withCodeRules(CodeRules.builtin(), customRule)` 表达显式内置加自定义；`builtin()` 的十五条成员目标最终均返回普通 `MemberOffsetRule` 数据。库内选择后端，caller 不提供 pcode、native handle、运行循环或回调。规则构造零 I/O，非法 scope/类型/未绑定输出在打开 source 前拒绝。

旧研究草案中的 `FunctionRef/OffsetVar/RulePattern`、位宽表达式、present/returnsAll/samePath/before/distinctPhysical 是声明描述。首个纵向批仅冻结 returned-load/sub 与 returnsAll 必需子集，其余语义在各自批次冻结，禁止先建全语言空壳。未知规则操作不能默默忽略；构造不接受尚未发布的节点种类。返回值的计算位宽与 ABI 宽度显式区分，W0 的零扩展在语义适配层处理。

拟新增 `CodeRuleObservation`，接入现有 FactReport：使用通用不可变 witness，含冻结规则描述、候选绑定、物理站点引用、逐义务状态、来源映射与依赖。义务状态为 SATISFIED / REFUTED / UNKNOWN；候选引用同一 observation 中的 witness。每项义务明确作用域（函数返回集、调用前缀、局部访问集合或 loop attempt），未知原因用稳定 code，展示列表截断不影响底层完整性位。字段名对应关系仍是规则作者的领域声明，不能由指令证据自动证明 C 类型语义。

**原子等未证完整语义的结构发现只进入 attempt 的 provisional bindings，不进入 `ValueCandidate`。** 完整满足存在性关系但其覆盖尚未穷尽的 witness 可进入 ValueCandidate，但 complete=false、usable=false；二者在类型与投影上区分。只有全部适用义务及依赖完整、唯一候选且满足现行 verification，才可 usable。BTF 候选不能关闭缺后端或未完成的适用 Code 义务；显式 BTF-only 查询不运行 Code。跨规则同物理站点重复不得提升独立证据等级，SLEIGH 与机制补充信息也只算同一个站点。

### 职责、数据流和中性边界

```mermaid
flowchart TD
  Q[Source + FactQuery + immutable rules] --> P[Prepare and dependency planning]
  P --> C[CodeRuleCoordinator: bind resources symbols and domains]
  C --> R[Per-call resource-scoped byte and lift ledger]
  R --> A[Aarch64Decoder liftWindow SPI]
  A --> S[Production SLEIGH adapter and private Java runtime]
  JVM[Bundled JVM library] --> S
  Android[AAR ABI library] --> S
  S --> N[Immutable neutral instruction semantics]
  N --> E[One CFG value-flow and rule evaluator]
  E --> O[CodeRuleObservation: full proof and witness selections]
  O --> B[ObservationBatch]
  B --> F[Existing reconciliation and FactReport]
  E --> Z[Join users and close decoder before releasing borrow]
```

- **Preparation/依赖 owner：** 现有 `PreparedResources`、`FactDependencyGraph` 负责字节租约和 Symbol 查询。Code 只消费依赖终态；符号冲突、缺失或不完整保留原证据，不能任选地址。基于Arm64Image及拟新增的AArch64 LE ElfCodeRegion有界视图建立Code坐标绑定；ElfCodeRegion不属于当前main。raw Image 的 text 起点与 ELF section virtual/file offset 分别检查有符号/无符号溢出，不凭下一符号地址断言函数结束。
- **一次读取与复用：** 每次调用按 resource occurrence＋已证坐标＋PC 存一份字节/语义记录，多个规则共用。映射未证不能做跨 view 去重；父子资源复用仅沿现有 prepare 的 occurrence 身份。禁止跨调用全局缓存。窗口边界发现与求值读取同一记录，规则选择/量化域的覆盖单独保存，不能把某前缀已分析当全函数完整。
- **adapter：** 拟引入唯一 vendor-neutral `Aarch64Decoder` SPI，采用 G1 已冻结的内部 `liftWindow(fourWords, pc)` 操作和中性不可变 `InstructionSemantics` 结果（语义成功、具名 unknown 或 typed failure）。当前 main 没有 decodeOne 低层 Code scan；本批不为旧 scan 恢复 Capstone。Code 路径只使用 liftWindow，不能再从 mnemonic 猜一次语义；factory/handle 保持同一资源生命周期；内部版本握手包含 wire revision 与 language bundle 身份，版本不符拒绝。具体稳定 wire tag 和逐字段编码在 G0 验证后于 G1 冻结，禁止 enum ordinal 传输。
- **中性结构：** InstructionSemantics 包含输入 word/PC/长度、按指令局部编号的 typed operations、显式寄存器 slice/常量/临时值、地址空间、机器控制目标与微控制目标两个不同类型，以及 memory order/exclusive 机制的已知或未知属性。运算集仅为已验证规则需要的 bitvector 算术/比较/扩展、load/store、branch/call/return；不导出 pypcode/Ghidra 对象、任意 userop、native 指针。临时编号只在单指令内部有效；物理出处固定为同一资源坐标和指令，op 数量不创造独立证据。
- **架构补充 owner：** adapter 内唯一 AArch64 normalization 实现 W/X alias、SP/ZR、SP_EL0、ABI 寄存器位置及经审查的 acquire/release/exclusive 机制。每个效果保留来自 SLEIGH 或具名架构补充的来源；按指令编码族分派，不按字段/函数分派。两来源矛盾则 semantic_conflict；未识别 userop 或未解释内部跳转保留 unknown，不扫描文本或默认为无副作用。STXR 的条件 STORE、status 与 reservation 必须作为一个具名效果处理，不能扁平成必执行 STORE。
- **engine：** 在纯 JVM 中构建有界机器 CFG、定义版本和关系求值。JNI 提供单指令内部控制语义，engine 不把其 const-space 相对跳转加入机器 CFG。唯一执行器共享给 builtin/caller；规则变量的跨函数 join 只允许 offset 等声明的标量，绝不把不同函数的 current root 当同一实例。

### 值流、覆盖和失败语义

生产值流使用 worklist 到稳定状态，寄存器/flags 每定义产生新值，合流保留候选或 Unknown。不能像实验按文件顺序单次代入再用 dominance 修补。算术区分 bitvector 模运算与 checked 地址/offset，未知别名的写或调用按可能影响的内存/寄存器杀相关值；未证明影响范围时保守扩大 Unknown。调用前缀只论证调用入状态，返回后必须应用 ABI clobber 和未知内存写。不可判定间接边、缺函数边界、窗口出口、预算耗尽形成前沿；控制相关的 unknown 也影响对应量化域。

returnsAll 要求至少一个可达正常返回且全覆盖；已知不符则 REFUTED，未决返回为 UNKNOWN。present 的 witness 必须证明自身值流与可达路径，未知后继不必否定它，但不能因此声称该查询其它候选已穷尽。absence/唯一性必须闭合被量化集合。samePath/before 以可行路径约束和执行顺序求解，不能用 PC 排序或“同一 CFG 可达”替代；无法证明路径兼容返回 UNKNOWN。循环先仅识别实验的单 attempt 结构，保留 UNKNOWN；完整原子批才处理 reservation 生命周期、每次重试 fresh load、status 对应同一次 store、别名破坏、循环状态合流。完整静态关系也不承诺运行时终止或写成功。

| 情况 | provider 观测／最终投影要求 |
|---|---|
| 无匹配规则 | UNSUPPORTED；现有 NOT_APPLICABLE 路径，不创建虚假候选 |
| 有规则但无接受资源 | NO_INPUT attempt；NO_CANDIDATE、complete=false |
| 有资源/规则但后端缺失、语言不支持或符号/映射未证 | INCOMPLETE、具名原因；不得以 NOT_APPLICABLE 排除义务 |
| 全部义务闭合且无 witness | NO_MATCH、complete=true；NO_CANDIDATE |
| 已证 witness，覆盖完整 | MATCH；由现有归并产生 VALUE 或 CONFLICT，不任选 winner |
| 有未知语义、路径、预算或原子结构候选 | INCOMPLETE；provisional 留 attempt，已证候选可保留但整体不可用 |
| native open/translate、输入读取或分配失败 | 具名 FAILED provider attempt，FactState.FAILED、complete=false；原因存 attempt，不作为普通根 diagnostics 触发 INVALID；不能伪装 NO_MATCH 或损坏恢复 PARTIAL |
| JNI 结构/身份不一致 | typed VERSION_MISMATCH/semantic_contract failure；受影响 provider 失败且无被污染候选 |
| 中断/关闭失败 | 使用已有调用级 Cancelled/cleanup failure；关闭失败不返回成功报告 |

稳定原因至少区分 `code.semantic_unknown`、`code.semantic_conflict`、`code.backend_unavailable`、`code.mapping_unproven`、`code.coverage_open`、`code.budget_exhausted`、`code.atomic_obligation_open`，不是靠异常 message 分支。细分子原因保留阶段和站点而不记录输入内容或用户路径。纯 merge 只投影已执行的义务、证据及失败，不运行 lifter、不重做数据流，也不以一次成功重试抹去另一份失败义务。

`INCOMPLETE` 是 CodeRuleObservation 终态，不是 FactState.PARTIAL 的别名：纯语义/覆盖未知按候选数投影 VALUE／CONFLICT／NO_CANDIDATE，complete=false；具名未知原因保存于 attempt/obligation。现有 FactResult 的普通根 diagnostics 非空会升级 INVALID，不用于装这些预期未知。PARTIAL/recoveredCandidates 仅保留已有损坏输入恢复合同；该机制不承载原子结构候选。依赖已有 INVALID/FAILED/CONFLICT 仍按现有优先级传播，不能为了保持上述候选数分类抹去依赖状态。

### owner、取消与构建

一次 extract 的既有资源 scope 为唯一 owner。analyzePrepared 仅借用 caller owner；每次调用 native context 独占线程，首批串行，无线程池/异步接口。native context、language reader、JNI locals 和转移 DTO 的每次分配都有统一 finally 清理，半初始化失败也关闭已取得资源。不可中断的单指令 JNI 调用须先返回才释放其 context；每次调用只翻译一条四字节指令，读取前文冻结的16字节窗口，并限制 emitted ops/bytes 上限，在 emission 中检查内部工作预算，不能仅在 Java 收到巨大结果后截断。Java worklist、join、候选和报告上限归本次调用的预算账本，由拟引入的SemanticCodeSession统一计数；不恢复旧CodeFixedBudgetLedger路径，预算耗尽不降级或无限重试。返回前收束所有使用者→关 decoder/native→释放 borrow→按原 owner 规则关闭底层资源，cleanup 优先和 interrupt 保留沿用原合同。

旧研究的 `decoder-shared` 和平台包装仅作迁移参考，当前 main 未包含这些文件或 JVM decoder 模块；本次不恢复它们。后续平台接线由受审实施批建立，不新增公开 Maven 模块或独立下载服务。SLEIGH源码、生成语言文件、工具与 notice 必须精确锁定版本/digest，并随适用 package 携带许可；当前 pypcode wheel 的 language-file 对应证据不等于完整 core revision。G0 必须查明完整可构建源码身份、再分发条款和最小依赖集合，必要生成工具由 Gradle KTS 编排，运行时不联网。保留当前 Maven namespace/signing owner 和两个已发布制品的事实；Capstone 已从 main 移除，不因保留旧研究材料而重新引入。同一个 Code 查询只使用 SLEIGH 语义路径，不用两个后端投票或回退。


## 已审规则合同

以下是拟在新基线实现的合同；其中描述旧研究状态或过渡构造的段落只用于追溯，以本文件开头的当前main基线为准。

### G2 统一关系与有界宿主分析（L级，已审语义设计；实施状态见M2）

原研究阶段曾授权按差距分析推进；随后用户暂停实现，当前仅授权以 main 新基线迁移已审文档。验收仍只用已有 PRIO、PID/TGID 关系，先不推导新规则。本节取代G1“仅单Load/单函数returnsAll”的下一批执行限制；G1结果保留历史，不把它升级成全语言能力。后续移植先用隔离 test-only SLEIGH service 验证；新工作树现在没有 service、生产default 或新 Code 发布物。原十五项草案仅作为方向，本批不直接实现全DSL；无ABI边界的global→内部处理是本批明确必需范围，见后文增补。PRIO输入来自CodePrioRecipeTest及先前五向量；PID/TGID输入直接复用CodeMemberRelationCoordinatorTest的packed与Mondrian-marker两组，不重新调查字段来源。

**已识别问题与owner：** G1规则表达、具体值流和证据量化均过窄。拟重建MemberOffsetRule、CodeRuleCoordinator、SemanticCodeSession和SemanticPatternRuntime，接入当前main的ObservationBatch及FactReport单一authority；不将这些Code类描述为当前已经存在。另线程只读指出：两次矛盾条件的may-reach返回不能满足“至少一个可行返回”的合同。本批先用精确反例复核并修复，不继续把无条件过近似可达当存在性证明；沿革记为G2-FEASIBILITY-01，未关闭前不宣称新范围完整。

#### 最小公共合同

- 新sealed `RulePattern`为结构化规则的统一根。旧研究的G1 ReturnedExpression迁移为同一Returns关系；当前main没有OffsetPattern或legacy Code入口，不为迁移恢复专用求值器或旧默认规则。旧路径源码只留研究树参考。
- 拟新增 `MemberOffsetRule(target, RulePattern pattern, Optional<String> label, OffsetVariable output)`。旧研究2/3参数构造及OffsetPattern返回类型不属于0.1.0发布兼容承诺；新构造以本计划明确output的Java/Kotlin示例为准，不恢复无必要的旧层。未来发布须说明新增Code能力及实际影响，不能覆盖0.1.0。
- `OffsetVariable(name)`是不可变标量绑定名，不持有状态；函数间join只共享这些byte offset，不把对象实例当同一个。`CodeRoot.Argument(index0..7)`和`CodeRoot.SystemRegister.SP_EL0`分别声明对象来源；同一leaf的所有Load以其root为基准。不同leaf重新建立入口对象；真实调用通过实际值传递保持同一对象来源。
- `CodeScope(function, List<String> callees)`登记宿主及允许展开的本地callee集合；最多16个callee，符号只定位而不当语义证据，不扫描无限caller。调用深度最多2，递归/未登记目标/未解析间接边均UNKNOWN。caller/outer-caller宿主通过显式多个leaf表达，缺helper符号不推断inline。
- 新增CodeExpression的Load/Constant/Subtract、ZeroExtend、SignExtend、ShiftLeft（固定合法位数）、BitOr；Load显式使用OffsetVariable，不要求恢复旧研究单参构造。width仅U32/U64，每表达式<=32节点/16深、<=8个Load。多Load共享绑定名时必须匹配同一offset；组合并不自动产生多个独立证据。
- `RulePattern.Returns(scope, root, List<ReturnCase>)`量化该scope的正常返回；ReturnCase为Guard ALWAYS/ROOT_ZERO/ROOT_NONZERO + expression；每guard最多一条，ALWAYS不与其它guard混用。每个返回必须匹配一条已被路径条件证明的case；允许不绑定offset的常量case，但至少一个可行返回须绑定输出。PID/TGID的原packed与null-guard关系用同一Returns和两个named Load表达。
- `RulePattern.CallArgument(scope, root, callee, argument, expression)`量化“每条路径第一次到达指定callee的调用前缀”，是显式有限局部域。证明call入状态的参数值；到目标调用即结束该前缀，不宣称后续callee返回或后续其它调用完整。存在性命中必须有可行前缀；其它未闭合前缀保留候选但complete=false。不存在目标调用且全部前缀闭合为NO_MATCH。
- `All(children)`按相同offset变量natural join，`Any(children)`并集绑定；All是各关系同时成立，不暗示来自同一路径或存在事件先后关系。需要同一路径的数据关系放在同一个sink表达式内。本批不开放任意before/samePath或原子关系空壳。
- `DifferentOffsets(left,right)`是All中已绑定标量的过滤约束，不能单独形成证据或跨未绑定OR分支引用。每规则<=32关系节点、深<=8、最多16个变量。每个Any支路必须能绑定output；All可由其它子项绑定。非法构造在source open前拒绝；规则只是数据，无callback/I/O。

示意（表达的是已存在规则，不是新字段推导）：

```java
var pid = offset("pid"); var tgid = offset("tgid");
var packed = or(signExtend(load(U32, pid), U64),
                shiftLeft(zeroExtend(load(U32, tgid), U64), 32));
var relation = all(returns(scope("bpf_get_current_pid_tgid"), systemRegister(SP_EL0),
    whenRootNonzero(packed), whenRootZero(constant(U64, -22))), different(pid, tgid));
var pidRule = memberOffset("task_struct", "pid", pid, relation);
var tgidRule = memberOffset("task_struct", "tgid", tgid, relation);
```

PRIO的同一load/sub表达式可用于独立helper Returns，也可用于登记host的CallArgument。后者在helper有真实call时展开已登记callee，在局部计算直接出现时使用host对象来源。报告只说登记host内关系成立，不声称编译器已内联。

#### 无ABI边界的内部关系与global来源（当前批必需）

用户经关联研究线程补充：宿主内部global读取→内部处理也必须覆盖，不能把参数/调用/返回当所有关系的必要条件。本节增补为当前G2合同，未审实现不得遗漏。`CodeRoot.GlobalAddress(symbol)`表达&G；`CodeRoot.PointerLoad(parent, fixedByteDisplacement)`表达从已证地址/对象的一次64位pointer读取，global指针槽用PointerLoad(GlobalAddress(G),0)。其结构深<=8，位移为声明的已知非负字节数，不从本批新增字段推导。支持current、entry及已证间接load作为父来源；实际指针数值不读取、不假定静态镜像初值等于运行期指针。

每次pointer load产生独立定义identity（含来源、地址、调用上下文和本次动态分析读取编号）；同一结果经寄存器复制仍同identity，多次global重读不自动相等。单个sink表达式内所有task-relative Load必须绑定同一个实际root identity；不同leaf仅join标量offset，不推断对象实例相同。root角色是caller规则声明及实际dataflow的组合，不由地址数值自动声明task类型。

新增`RulePattern.ValueAt(scope,root,UseKind,expression)`，UseKind为SUBTRACT_RESULT/BIT_OR_RESULT/STORE_VALUE，描述入口可行路径上第一次匹配该内部使用关系的前缀；不要求函数有正常返回，不要求目标属于CALL/RET。每条路径顺序求值对应效果，明确不匹配继续搜索，未知可能匹配则保持开放，不越过未知语义。匹配时保存绑定、root定义与物理使用站点后截止该前缀；循环回到匹配之后的行为不在FIRST_MATCH量化域内。STORE_VALUE只观察写入前的value关系，不声称一般字段写入offset推导或写成功。这足以把已有PRIO表达式移入host内部运算/写入，把已有PID/TGID packed表达式移入host内部OR；仍未新增字段规则。

global symbol及_text坐标由现有symbol provider提供。本批对PC-relative地址只在已证_text按4KiB对齐时使用text-relative常量计算（ADRP页基与该平移相容）；未证对齐、未解析GOT/relocation或symbol冲突打开映射义务，不能把立即数猜成global。raw/ELF的函数字节映射与global地址推导分别验证，不读取global数据初值。此限制保留到以后完整静态虚拟PC/reloc合同，不用错误地址扩大支持。

补充验收：相同PRIO/PID/TGID关系置于无CALL/RET的host内部；&G与load(&G)相互混淆负例；global槽初始字节变化不改变符号对象身份推导；单次load复制可以联合、多次重读不能拼为同一对象；一层已证pointer load来源；未证_text对齐/缺global符号/未解析地址不产可用结果。这些都是既有关系的来源/宿主变体，不调查新目标字段。

#### 值流、路径与调用合同

同一runtime按有界路径状态worklist处理。每状态含寄存器值、frame私有栈槽、显式路径条件和调用上下文；不在合流时将不同路径的值任意拼成witness。初始参数各有不同root identity，SP_EL0是具名架构root，SP为当前frame根；跨真实调用按实参值传入，跨独立leaf根隔离。表达式保留load物理站点与来源；native仅负责效果，不知道pid/prio/函数名。

本批路径可行性只决定常量条件与“未修改入口root等于/不等于0”的条件，重复读取/复制同一个root使用同一约束。相反约束支路直接不可行；其它依赖条件或未解析控制返回UNKNOWN，不以枚举两个may分支制造存在性。不同独立入口root约束可同时满足；寄存器截断、非零偏移和内存加载条件不在此精确域内时保持UNKNOWN。Returns必须存在至少一个已证可行且绑定输出的正常返回；仅有常量返回或不可达返回不产生候选。visited状态包括寄存器/约束/栈状态与PC，稳定自环可关闭该无返回路径但不能制造返回；增长或未知循环由预算终结。

关系成立、量化域闭合、候选搜索闭合分别计算：所有Returns案例验证并有可行绑定返回，才形成该leaf witness；任何Returns的每个witness必须是同一变量赋值同时满足所有可行正常返回，采用约束统一/交汇而非逐返回并集；常量case不约束offset。只要Returns域仍开放就不产任何关系witness（局部匹配仅留obligation，不进入All）；两个返回对同一变量要求不同offset也不形成witness。CallArgument允许已证可行局部前缀witness保留，剩余前缀UNKNOWN使coverage=false。Any保留成功分支候选和未知分支义务；All仅输出所有必需关系witness join成功的绑定。已证符号缺失是该登记scope空域，不暗示inline；symbol冲突/失败/不完整保持对应依赖状态和未闭合覆盖。未知间接边不会因当前图上找不到目标而被关闭。

直接CALL用raw pcode的target线索加AArch64 ABI建模，不能把pcode CALL本身当完整调用。允许集合内的callee使用同一runtime至正常返回，将返回值和路径约束带回caller；x0..18/x30按调用边界clobber，仅x0返回值恢复，callee-saved x19..29必须逐项证明恢复，callee返回后的NZCV及临时flags统一失效UNKNOWN，不沿用caller旧flags。正常出口必须证明RET实际目标为本次调用的continuation，SP恢复；入口最外层也追踪独立return-continuation身份，复制及已证栈保存恢复可保留该身份。已证内部地址RET作为内部转移继续分析，其余目标UNKNOWN，不将任意RET当正常返回；不支持的callee效果停止该路径。未登记调用若恰是CallArgument的目标只取调用前参数后终止该前缀；其它未知调用不能被当无副作用越过。函数展开深度/递归和坐标均由当前资源及symbol依赖绑定；不跨resource借函数体。

STORE首批仅支持已证明位于本frame分配区的私有栈槽（[currentSP, entrySP)半开区间内、按完整访问宽度检查、未逃逸、<=16KiB），用于成对spill/restore；这是正常AAPCS调用的frame所有权前提，不推广到任意内存。重叠/部分stack store先使所有重叠旧slot失效，再记录本次完整slot；无法证明load完整来自同一slot则UNKNOWN。其它写入、SP逃逸、未知alias均打开覆盖并停止路径，不证明一般task字段写关系。对结构分析仍不声称机器实际运行无异常或已证明原子终止。

每collect继续共享真实字节/lift缓存及resource-owned context；新状态/表达式共用既有预算（4096words/1024lifts/4096states/8192expr），另每条路径最多32条件、每frame128栈槽、调用深度2、每关系至多128绑定组合；任何耗尽保留具名UNKNOWN，失败不切legacy。worker/取消/close顺序沿G1；没有新增异步服务。

#### 中性wire、证据与投影

wire revision升级3，G0计数probe不变。沿用原tag1..11，增加SIGN_EXTEND12、SHIFT_LEFT13、BIT_OR14、CALL15、STORE16、OPAQUE_BOOLEAN17；register37映射SP_EL0，38..42映射固定语言的tmpCY/tmpOV/tmpNG/tmpZR/shift_carry，寄存器shape仍检查切片与位宽。LOAD/STORE只接受同一默认RAM；CALL/branch机器地址与const微控制继续区分。固定SLEIGH的普通ADD仍会写内部tmp flags；官方源码/实测输出显示INT_CARRY/INT_SCARRY/INT_SLESS为纯二元布尔运算。本批将这三类精确效果映射OPAQUE_BOOLEAN（两inputs、1byte output），runtime只havoc该output，不猜其值、不抹其它寄存器；被相关branch使用则UNKNOWN。其余未知opcode仍整条UNKNOWN，不泛化成可忽略指令。原长数组上界4612及256ops/3inputs不变。Java parser与native显式tag switch同步，旧revision拒绝。固定语言SP_EL0在pcode中为实际register读；PAC/BTI三个原marker经固定SLEIGH翻译为零ops，本批沿该固定语言结果，不扩成普遍auth语义支持。

拟引入CodeSemanticProof，不另建report：采用旧设计的status/reason/byteOffset/returnSites，并包含coverageClosed、Witness(offsetBindings, physicalSites)、Obligation(scope,kind,status,domainClosed,reason)。SATISFIED表示有已证绑定，允许coverageClosed=false；REFUTED仅闭合无绑定，UNKNOWN为无已证绑定且未闭合。单候选byteOffset仅是输出变量的便捷投影，多候选时为空；完整性使用coverageClosed与依赖，不从SATISFIED推断。每个witness/return/obligation的物理站点必须引用observation.instructions内的记录；raw/mapping和supportingFacts仍唯一。新基线不恢复G1过渡构造重载，不把多变量binding当独立票数。

CodeRuleCoordinator按关系树规划symbol查询，但依赖就绪不再全有或全无：每leaf懒读其函数/实际callee依赖，Any中明确缺失的替代scope不阻止另一完整scope。所有查询过的缺失/冲突/失败支撑保留；不能为了让OR成功隐藏失败依赖。同resource内聚合后交既有ObservationBatch，值去重但不同offset保留CONFLICT。未知分支可与有效候选同存，complete=false。native/contract failure保持FAILED且清除受污染本次关系结果；pure merge不重新求值。

```mermaid
flowchart TD
  D[MemberOffsetRule: output variable + RulePattern] --> P[Coordinator plans scope symbols]
  P --> E[One SemanticPatternRuntime]
  E --> S[SemanticCodeSession: bytes and lift per resource]
  S --> N[SLEIGH neutral wire revision 3]
  N --> V[Bounded path values and feasible root conditions]
  V --> C[Declared call expansion and local first-call scopes]
  C --> J[All joins / Any union / scalar constraints]
  J --> W[Bindings + physical support + obligations + coverage]
  W --> O[New CodeRuleObservation through existing ObservationBatch]
  O --> F[Existing FactReport reconciliation]
```

#### 参考双向对照与作者自检

已实际阅读[angr reaching definitions FunctionHandler](https://docs.angr.io/en/latest/api/angr.analyses.reaching_definitions.html)：其interfunction_level限制展开深度，FunctionCallData.depends区分输入、输出和callsite效应；采用有界上下文与明确clobber职责，不复制按函数名handler体系，因为本批用普通规则和实际callee语义，不增加业务solver。现成Python/VEX运行时不适配Java/Android阻塞/资源模型，复用既有SLEIGH而不引新依赖。

已实际阅读[Ghidra p-code operation reference](https://ghidra.re/ghidra_docs/languages/html/pcodedescription.html)：CALL/RETURN只提供控制线索、不自带ABI栈/参数语义；STORE空间和宽度、SEXT与ZEXT差别在adapter严格映射。回查因此把ABI/栈和调用展开留在engine，机器与微控制边界留在adapter；避免把native lift当完整程序分析。沿既有CLE坐标分层保持source映射owner，不新增loader。

作者沿caller构造→非法拒绝→依赖→scope解析→真实字节→lift→可行前缀→关系join→观测→merge→close核对：无字段分派、无缺symbol即inline推断、无may-reach存在性、无未知call越过、无跨resource函数混绑。All独立义务不冒充samePath，有限域不冒充整函数/全部host。当前不实现一般写关系、任意条件求解、任意内联调试来源或原子语义，均不影响三个既有验收目标。

后续移植文件面：在api/code新增RulePattern、CodeRoot、CodeScope、OffsetVariable、CodeExpression、CodePatterns、CodeRules、CodeRuleSet、CodeRule、MemberTarget、MemberOffsetRule、CodeAddressMapping、CodeSemanticProof和CodeRuleObservation；在internal/provider/code新增SemanticPatternRuntime、SemanticCodeSession、CodeRuleCoordinator（含统一mapping helper）；internal/bridge新增Aarch64Decoder和InstructionSemantics；现有api/internal/EvidenceIndependence补必要物理支撑去重。旧研究的decoder-shared/src/test/sleigh/semantic.cpp、engine/src/sleighTest的SleighDecoderFactory及集成tests是移植参考，当前main没有这些source roots／模块；首个移植批须先登记Gradle接线、完整模型闭包和native文件归属再实施，不把参考目录当既有生产模块。无OffsetPattern专用层。公共变更说明沿本计划，不扩大发布。

G2原定验收范围（新树已运行子集与结果见M2b；未列为通过的边界不得外推）：原PRIO五向量与原PID/TGID packed/marker两组须通过；相同callee/inline-host/一层两层真实call共用规则表达；Any缺失/完整/未知/冲突，All同值/冲突/未绑定拒绝，负例wrong root/SEXT/ZEXT/shift/guard/同offset；矛盾双分支不可达返回、未知条件、回边、call clobber/NZCV失效、wrong-return-target、callee-saved未恢复、非栈store/alias、栈保存恢复/部分覆盖/区间越界、未登记call、递归/深度/状态预算、共享lift与物理证据、构造零I/O、wire旧版/畸形、错误/取消/close均按改动选择；从旧门提取适用于新合同的配置/direct规则/merge/DTO检查，并验证现行非Code API兼容；公共API compile与docs、Android native交叉构建分别记录。真实Image/完整ART/AAR/Maven默认切换仍NOT_RUN，不借合成门冒充。

G2-CALLFRAME-01：独立critic要求明确continuation/SP/callee-saved恢复、NZCV失效、活动frame区间及部分覆盖；非作者 code_integration_critic 已定点复审关闭，基础设计阻断0。G2-BINDING-01：明确Returns同一绑定跨全部返回统一，UNKNOWN Returns不产witness，常量case不约束offset；原关闭条件已核对。补充纯布尔输出havoc以覆盖固定SLEIGH的ADD lowering，不引入字段分派。此历史通过不覆盖下节新增编写入口／多来源验证设计，也不撤销用户随后暂停实施的裁定。

2026-12-26 沿革：用户曾授权G2设计并实施，限定已有PRIO、PID/TGID验收；新增G2-FEASIBILITY-01纠正may-reach与可行存在性的混淆。随后用户暂停实现并要求先完善人类编写入口；当前仅推进下节设计与只读审查，不沿用旧实施入口继续写代码。

### G2A 规则编写与多来源验证

**状态：L级设计审查及调用者体验问题已关闭；历史暂停已由当前M1–M3授权取代，编写模型与接线已实施，结果见顶部。** 本节是Java／Kotlin编写合同和多调用者交叉验证的唯一设计正文，补充G2，不代替其root、局部路径、callee、资源与UNKNOWN合同。旧研究树的十五项语言探索仍是历史方向；不新增字段推导，不将十五项推广验证塞入本批。

#### 基线、目标与范围

旧研究树迁移前核对（不是当前main）：`CodeExpression` 已有部分 G2 表达式数据，`OffsetPattern.ReturnedExpression` 仍是 G1 单 Load 合同，统一 `RulePattern` 与 Kotlin DSL 尚不存在。`CodeRuleSet` 按结构去重；`CodeRuleCoordinator` 给所有 custom member rule 使用 `code.caller.member_offset`；`EvidenceIndependence` 先按相同 recipe 合组，并只用完整 instructions 的包含关系识别部分物理复用。因此“多个 custom rule 已能算独立来源”不成立，两个 caller 带不同前缀但共享 helper 也不能靠现状完整去重。

本节交付：可手写的完整 PRIO、PID/TGID Java／Kotlin 对照；变量／作用域／构建失败语义；两种入口同 AST；多个宿主／调用点提供同一字段候选并交叉验证；原有输入的验收矩阵。函数名只定位，字段标签是作者声明，不是机器证据 oracle。单源示例不限制可登记来源数，也不把 returnsAll 强加给局部证据。

原设计只改旧研究树的MASTER；本轮活动正文迁入本文件，由新MASTER索引。未来实施的文件面在 G2 清单基础上增加 `engine/src/main/kotlin/.../api/code/dsl/CodeRuleDsl.kt`（含 DSL receiver／临时表达式包装）和该包的编写合同；Java 工厂仍在 `CodePatterns`／`CodeRules`，不另建 Java DSL 模块或第二执行器。公共模型验证、`CodeSemanticProof`、`EvidenceIndependence`、`CodeRuleCoordinator` 按同一职责划分建立或补齐；新增 `api/code/CodeWitnessSelection.java`，修改 `api/fact/CandidateEvidence.java` 和 `FactGraph.java` 的候选关联校验，`FactTargetProjection`／既有 report 构造只转交同一验证owner。未来 Java/Kotlin 对照 tests 位于 engine 的test源码目录；真实 SLEIGH tests的source set接线需随首个移植批明确，main当前没有sleighTest。此清单不是当前实施授权。

#### 两种编写入口，一个公共模型

Java 是完整公共入口：immutable Java model＋static factories，签名不含 Kotlin FunctionN、Unit、Sequence、receiver、协程或后端对象。Kotlin DSL 是同一 `:engine` 内的可选导入包，只构造和返回 `CodeRuleSet`；暂不新增 artifact、plugin、脚本运行时或 compiler plugin。现有 engine 已有 Kotlin 实现和 JVM 插件，因此这里只承诺 Java 调用不需要使用或新增 DSL 依赖，不能声称整个 engine 不依赖 Kotlin runtime。既有 Maven 身份、Java 17 target 和阻塞 extract 不变。

```mermaid
flowchart LR
  J[Java factories] --> M[Immutable Java rule AST and shared validation]
  K[Kotlin builders: transient scope checks] --> J
  M --> R[CodeRuleSet: ordinary rules per source]
  R --> C[Existing CodeRuleCoordinator and semantic runtime]
  C --> W[Witness bindings and per-output physical support]
  W --> O[Existing observation ledger]
  Q[FactQuery verification policy] --> I[Existing EvidenceIndependence owner]
  O --> I
  I --> F[Existing reconciliation and FactReport]
```

本图只定义编写／交叉验证的边界，G2 的机器 CFG／JNI 图仍负责执行内部；不复制该拓扑。`All` 是关系合取、`Any` 是绑定并集；验证策略归 `FactQuery`，不能在 DSL 再设一个 minimum、winner 或 vote owner。多个来源有冲突时保留所有候选，达到最低佐证数也不能多数决。

Java 拟议工厂（下文省略 `CodePatterns.*`／`CodeRules.*` 等静态导入，名称尚未发布）：

| 工厂 | 结果与合同 |
|---|---|
| `offset(String)` | `OffsetVariable`，规则内按名字 join；不同 MemberOffsetRule 的变量作用域独立 |
| `scope(String, String... callees)` | `CodeScope`，显式宿主／允许展开集合，不自动搜索全部 caller |
| `argument(int)`／`systemRegister(...)`／`globalAddress(String)`／`pointerLoad(root,long)` | G2 对象来源；地址、指针读取和入口参数不混同 |
| `load32(offset)`／`u32(long)`／`bits64(long)` | `CodeExpression`；u32 只接受 0..0xffffffff，bits64 接受 long 的原始64位模式 |
| `subtract(a,b)`／`signExtend64(a)`／`zeroExtend64(a)`／`shiftLeft(a,n)`／`bitOr(a,b)` | 同一 Java AST；显式 width 检查，不隐式混宽 |
| `returnsAll(scope,root,expression)` | Returns＋唯一 ALWAYS case |
| `returnsAll(scope,root,ReturnCase...)`／`caseOf(guard,expression)` | Returns＋显式 ZERO/NONZERO cases；不接受 Java predicate callback |
| `callArgument(scope,root,callee,index,expression)` | G2 首次指定调用前缀关系；callee 不必返回 |
| `valueAt(scope,root,useKind,expression)` | G2 首次匹配内部使用前缀关系；不要求 RET |
| `allOf(RulePattern...)`／`anyOf(RulePattern...)`／`differentOffsets(a,b)` | G2 join／union／已绑定标量过滤，空组合拒绝 |
| `memberOffset(type,member,output,pattern)` | 普通 `MemberOffsetRule`；目标和输出显式，保持既有 memberPath 重载方向 |

Kotlin 顶层 `codeRules { ... }` 返回普通 `CodeRuleSet`；只由最外层 `memberOffset(...)` 添加最终规则。`inFunction(symbol, callees = listOf(...)) { ... }` 返回一个 `RulePattern`，不自动注册。每个 Function receiver 恰好登记一次终端关系：`returnsAll`、`callArgument` 或 `valueAt`；零次或多次均拒绝，避免只取 lambda 最后一行而静默丢规则。函数块里的终端方法返回 Unit；`allOf/anyOf` 在已完成关系之间显式组合。

使用同一个 `@DslMarker` 约束 Rules／Function／ReturnCases receiver；marker 只防误用隐式 receiver，不替代实际 scope 检查。临时 `ScopedRoot/ScopedExpr/RootGuard` 包装携带当前 Function 构建身份；跨 Function 捕获另一 root/expression 即拒绝，即使 symbol 文本相同。G2 每 leaf 仍恰有一个 root：从该 leaf 的 scoped reads/guards 确定，多个不同 root 拒绝；Java factory 显式传 root。`task + offset` 仅形成 root＋一个字节偏移变量的临时地址，不能隐式推广为任意地址算术。guards 必须属于同一 root。

DSL block 由 caller 同步执行一次，结束时冻结快照；返回值不保留 callback、receiver 或 mutable builder。成功／异常都关闭 builder，逃逸 receiver 的后续使用为构造错误，不影响已冻结快照。调用者自己在 Kotlin block 内执行的任意代码不属于 KSE 的零 I/O 保证；KSE builders 不打开 source、不创建 decoder、不启动任务。extract 的取消／资源终结沿 G2；构造异常沿既有 `ModelConstructionException`，不转换为 provider UNKNOWN，不吞 caller block 的异常。

#### 完整 PRIO、PID/TGID：Kotlin

以下是编写合同示例，当前不可当成已发布／可编译 API。SP_EL0 和 guard/useKind 常量通过对应枚举导入。

```kotlin
val rules = codeRules {
    val prio = offset("prio")
    val prioRelation = inFunction("task_prio") {
        val task = argument(0)
        val value = load32(task + prio)
        returnsAll(value - u32(100))
    }
    memberOffset("task_struct", "prio", offset = prio, where = prioRelation)

    val pid = offset("pid")
    val tgid = offset("tgid")
    val packedReturns = inFunction("bpf_get_current_pid_tgid") {
        val task = systemRegister(SP_EL0)
        val pidValue = signExtend64(load32(task + pid))
        val tgidValue = zeroExtend64(load32(task + tgid))
        val packed = pidValue or (tgidValue shl 32)
        returnsAll {
            case(task.isZero(), bits64(-22))
            case(task.isNonZero(), packed)
        }
    }
    val packedRelation = allOf(packedReturns, differentOffsets(pid, tgid))
    memberOffset("task_struct", "pid", offset = pid, where = packedRelation)
    memberOffset("task_struct", "tgid", offset = tgid, where = packedRelation)
}

// sources 由 caller 提供；同一规则集可复用，提取调用仍阻塞。
val extractor = KernelExtractors.withCodeRules(rules)
val prioQuery = FactQuery.memberOffset("task_struct", "prio")
val pidQuery = FactQuery.memberOffset("task_struct", "pid")
val tgidQuery = FactQuery.memberOffset("task_struct", "tgid")
val report = extractor.extract(sources, prioQuery, pidQuery, tgidQuery)
val prioResult = report.result(prioQuery)
val pidResult = report.result(pidQuery)
val tgidResult = report.result(tgidQuery)
```

#### 完整 PRIO、PID/TGID：Java

```java
var prio = offset("prio");
var prioRelation = returnsAll(scope("task_prio"), argument(0),
        subtract(load32(prio), u32(100)));
var prioRule = memberOffset("task_struct", "prio", prio, prioRelation);

var pid = offset("pid");
var tgid = offset("tgid");
var packed = bitOr(signExtend64(load32(pid)),
        shiftLeft(zeroExtend64(load32(tgid)), 32));
var packedReturns = returnsAll(scope("bpf_get_current_pid_tgid"),
        systemRegister(SP_EL0),
        caseOf(ROOT_ZERO, bits64(-22)),
        caseOf(ROOT_NONZERO, packed));
var packedRelation = allOf(packedReturns, differentOffsets(pid, tgid));
var pidRule = memberOffset("task_struct", "pid", pid, packedRelation);
var tgidRule = memberOffset("task_struct", "tgid", tgid, packedRelation);

var rules = new CodeRuleSet(List.of(prioRule, pidRule, tgidRule));
var extractor = KernelExtractors.withCodeRules(rules);
var prioQuery = FactQuery.memberOffset("task_struct", "prio");
var pidQuery = FactQuery.memberOffset("task_struct", "pid");
var tgidQuery = FactQuery.memberOffset("task_struct", "tgid");
var report = extractor.extract(sources, prioQuery, pidQuery, tgidQuery);
var prioResult = report.result(prioQuery);
var pidResult = report.result(pidQuery);
var tgidResult = report.result(tgidQuery);
```

拟引入的 `withCodeRules(CodeRuleSet, CodeRule...)` 沿用旧研究 append 语义；以上只注册这三个 custom rules，不暗中添加 builtin。如 caller 要合用未来以普通规则组成的builtin base，须明确传入，不以 DSL 默认选择覆盖 caller。

#### AST 对照与精确语义

```text
prioRule = MemberOffset(task_struct.prio, output=prio,
  Returns(scope=task_prio, root=Argument(0),
    ALWAYS -> Subtract(Load(U32, prio), Constant(U32, 100))))

packedRelation = All(
  Returns(scope=bpf_get_current_pid_tgid, root=SystemRegister(SP_EL0),
    ROOT_ZERO -> Constant(U64, 0xffffffffffffffea),
    ROOT_NONZERO -> BitOr(
      SignExtend(Load(U32, pid), U64),
      ShiftLeft(ZeroExtend(Load(U32, tgid), U64), 32))),
  DifferentOffsets(pid, tgid))
pidRule  = MemberOffset(task_struct.pid,  output=pid,  packedRelation)
tgidRule = MemberOffset(task_struct.tgid, output=tgid, packedRelation)
```

- OffsetVariable 按现有 G2 rule-local name 相等：同名有意 join，不以 Kotlin val 名或 Java 对象地址决定。`offset("pid")` 的重复声明表示同一变量；需要不同变量必须不同名。跨两个最终规则不因同名而直接 join，最终按字段目标和值归并。当前不添加 lexical hygienic macro 或自动 alpha-renaming。
- `Load` 是读取模式，`val value = ...` 是模式复用，不是自动声明一个机器 SSA read/event。每次实际匹配保留真实 def-use 身份；同一 sink 中 task 来源必须是同一个实际 root 定义。重复书写读取模式不证明两次机器读取值相等，不能因相同地址折叠读事件。跨返回可匹配不同站点，但 offset 统一。本节不声称支持任意“把同一个实际 load 绑定后在任意事件复用”；将来确有此需求时须显式 Read binding 合同，不能拿 Java 引用相等或 data class equals 冒充。G2 global PointerLoad 的实际 root 身份约束保持。
- Kotlin 变量定义顺序不要求机器加载顺序；packed 向量先读 TGID、再读 PID 仍符合。两个来源不能跨不兼容路径、对象或读取快照拼接。
- PRIO 是32位模减法，不是无限精度整数或64位减法。PID 符号扩展、TGID 零扩展后左移32；不将最终高32位无条件称作 TGID。`bits64(-22)` 只是同宽二补码常量，不暗示所有64位表达式使用有符号算术。
- 返回 cases 是互斥的 root 条件约束，不是 Kotlin if 的运行结果。每个正常返回须被已证条件覆盖；常量 case 不绑定字段，至少一个可行正常返回必须绑定输出。同一 binding 满足全部正常返回，未决 Returns 不产 witness；不证明函数必终止，也不要求没有证据的 case 人为存在。
- Kotlin `==`／`!=` 比较宿主对象，不创建规则；用 `isZero/isNonZero`、`differentOffsets`，不开放 Boolean callback／隐式 truth。规则 `allOf` 不提供 samePath 或 before；多函数共享的只是偏移，不能假定它们运行在同一次调用或同一个 task。
- 公共 Java model 负责 width／variable／guard／组合检查；Kotlin 只追加 receiver provenance 和临时地址检查。两者正常化后结构相同，Java 不接受 Kotlin 能表达而公共 model 无法表达的特殊节点。诊断沿稳定 reason＋字段路径，例如 `pattern.cases[1].expression.width`，不新建错误报告协议，不依赖编译器捕获源码行号。

#### 多个调用者来源：一致性、佐证数与冲突分别负责

本需求中的 caller 是被分析内核的宿主函数／调用点，不是 Java/Kotlin 调用库的进程。不能用“列出几个函数名”宣称交叉验证；每个来源须独立形成完整关系或具名未完成义务，最后保留其绑定和物理依据。

三种组合有不同职责：

| 编写方式 | 语义与用途 |
|---|---|
| `allOf(A, B)` | 同一规则的必需关系，按共享 offset 自然连接；可用于两条互补关系共同确定一个候选。不自动意味着两份独立佐证；无交集不静默抛弃子义务／绑定原因 |
| `anyOf(A, B)` | 同一规则的备选关系；并集且保留未知／冲突，不 first-success。不因为两个支路成功就自动提升佐证数 |
| 对同一 member 注册 A/B/C 三条普通规则＋query verification | 每个来源各自产 candidate/attempt；existing reconciliation 按同值合并 evidence，不同值保留 CONFLICT。最低独立来源数由唯一 FactQuery 策略决定 |

**推荐第三种用于多 caller 交叉验证**，而不是把所有来源放进 All 过滤掉不同值，或在 Kotlin 发明第二个 crossCheck 投票器。需要“所有指定关系均必需”时明确 All；需要“至少两个独立来源同值且没有冲突／未完成义务”时用 query policy。

以下 `prio_caller_a`、`prio_caller_b`、`prio_sink` 是拟议合成验收符号，只将已有 PRIO 表达式放进不同宿主，不是新发现的真实内核字段来源。A 通过真实 call 使用 task_prio 并在 sink 调用前观察参数，B 内部直接计算；root 索引是 fixture 声明，不是任意函数名就能证明 task 角色。真实内核来源仍需作者提供对应语义锚。

```kotlin
val crossCheckedRules = codeRules {
    val prio = offset("prio")

    val helper = inFunction("task_prio") {
        val task = argument(0)
        returnsAll(load32(task + prio) - u32(100))
    }
    val callerA = inFunction("prio_caller_a", callees = listOf("task_prio")) {
        val task = argument(0)
        callArgument(callee = "prio_sink", index = 0,
            value = load32(task + prio) - u32(100))
    }
    val callerB = inFunction("prio_caller_b") {
        val task = argument(1)
        valueAt(SUBTRACT_RESULT, load32(task + prio) - u32(100))
    }
    memberOffset("task_struct", "prio", offset = prio, where = helper)
    memberOffset("task_struct", "prio", offset = prio, where = callerA)
    memberOffset("task_struct", "prio", offset = prio, where = callerB)
}
val query = FactQuery.memberOffset("task_struct", "prio",
    VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2))
val report = KernelExtractors.withCodeRules(crossCheckedRules).extract(sources, query)
```

Java 同样可以表达全部来源与策略，没有 Kotlin-only crossCheck 节点：

```java
var prio = offset("prio");
var expression = subtract(load32(prio), u32(100));
var helper = returnsAll(scope("task_prio"), argument(0), expression);
var callerA = callArgument(scope("prio_caller_a", "task_prio"),
        argument(0), "prio_sink", 0, expression);
var callerB = valueAt(scope("prio_caller_b"), argument(1),
        SUBTRACT_RESULT, expression);
var crossCheckedRules = new CodeRuleSet(List.of(
        memberOffset("task_struct", "prio", prio, helper),
        memberOffset("task_struct", "prio", prio, callerA),
        memberOffset("task_struct", "prio", prio, callerB)));
var query = FactQuery.memberOffset("task_struct", "prio",
        new VerificationPolicy.AllowIndependentRecipes(EvidenceFamily.CODE_ANALYSIS, 2));
var report = KernelExtractors.withCodeRules(crossCheckedRules).extract(sources, query);
```

这里的 AST 仍是三个 MemberOffsetRule，分别包 Returns／CallArgument／ValueAt，query 携带既有 VerificationPolicy。PID/TGID 多来源同理：每个已登记宿主独立构造 packed relation 并投影两个输出，再为两个 query 分别指定策略。不能把 pidRule 与 tgidRule 当作同一字段的两份佐证，也不能把 `Any` 的两个分支或同一物理读取的两个标签算两份。

**物理独立性所需补齐（实际实现尚缺）：** 每个 semantic witness 在拟引入的 CodeSemanticProof 内记录完整物理证明站点及逐变量的字段绑定站点；函数／关系 scope 从 observation.rule 与 obligations 关联。All 为一份联合证明，不把每个子条件当票；Any 每个成功分支保留各自 witness 但保守合成该规则的 support unit，本批不因一个 rule 中分支多而增加票数。Returns 的多个出口是同一来源的共同义务，也不分别计数。PID/TGID 各自按自己的输出绑定投影 support，同一 packed witness 保持共同来源。

`EvidenceIndependence` 保持唯一 owner：对新 semantic Code evidence，不能仅因相同 `code.caller.member_offset` recipe 合并，也不能因不同 label、函数名、callee 调用上下文或 pattern 名而判独立。每个已证来源按实际 resource occurrence＋经过证明的物理坐标核对其 offset-binding support；共享任一必要字段绑定站点则不能计成两组。A/B 带不同 caller 前缀、实际同用 helper load 时仍一组；B 真正在自身代码有独立 load/sub 支撑，才可能提供第二组。无法证明来源分离时保守不增加组数；同一 leaf 多次执行、相同 bytes 的别名 view、复制输入不能凭包装变成独立证明。物理映射与去重沿现有 prepare owner，不引入镜像摘要或跨资源同核声明。

物理域判据冻结为保守最小范围：只有两份 `CodeAddressMapping` 均存在、其 `resourceOrigin().root()` 为同一 caller 对象身份、完整 mapping 值相等时，才在该同一可证域内比较 `imageOffset` 对应的4字节指令范围。binding sites 无交集才可增加组数；同坐标 raw word 不一致不构成独立支持。不同 root 对象、不同转换链／mapping、跨 Image/ELF view 即使 PC 不同，也只得到“分离未证”，本批不算独立。完全相同 mapping 的重复view仍按站点去重；不同mapping的别名view保守合组。这不声称其它来源不是同核，不引入源摘要、路径比较或跨资源同核判断。

实现先沿现有 union-find 对复用或分离未证关系保守合组，传递相连的 support 算一组，不求最大独立子集；这是明确的保守下界，不声称精确最大独立数。新基线不引入旧 builtin／无selection的历史Code evidence兼容路径；新Code候选统一提供完整proof和selection。已有非Code evidence继续沿其现行合同处理。已有 FactReport 各入口与 pure merge 必须调用同一 owner，无第二份计数缓存或 display-only 独立性结论。

一个来源有多个 output 值时，support 必须与对应 binding 关联，不能用 observation 的全体 instructions 给所有 candidate 共用并误计其它候选的独立来源。冻结以下字段闭包，不复制一份裁剪后的 observation：

```text
CodeSemanticProof.Witness(
  Map<OffsetVariable, UInt64> offsetBindings,
  List<UInt64> physicalSites,
  Map<OffsetVariable, List<UInt64>> offsetBindingSites,
  Optional<Boolean> predicateValue) // G2B定义非offset判定；member witness为空

CodeWitnessSelection(List<Integer> witnessIndexes)
CandidateEvidence(..., Optional<CodeRuleObservation> codeRule,
                       Optional<CodeWitnessSelection> codeSelection)
```

每个 witness 的 physicalSites 是完整必要物理证明支持，offsetBindingSites 是其中约束对应字段位移的站点；两者去重、有界、同一坐标规则。每个绑定变量必须有非空binding sites，所有binding sites属于physicalSites，所有physicalSites唯一引用 observation.instructions 中的记录并通过 mapping 检查。全体返回中的同字段站点均保留，不可只选最方便独立的一次；表达式中协助证明输出的其它字段读取保留完整支持，但独立性按所投影字段的必要绑定站点核算。共享 helper 算同组的判据不能只看调用点。

`codeSelection` 是当前 candidate 对完整 proof 的引用，索引**非空**、去重、升序、范围合法；不能选择任意非空子集。对于 MemberOffsetRule，它必须恰好选中 proof 中 `offsetBindings[rule.output] == candidate OffsetValue.value` 的**全部** witness。不存在对应witness的candidate不能用空集合冒充全集。`CandidateEvidence` 构造验证 selection依赖semanticProof及索引范围；`CodeRuleObservation` 构造验证物理支持／变量结构；既有 `FactGraph.validateQueryResult` 验证 query 的 member target、OffsetBase.STRUCT_MEMBER、candidate值、输出变量和selection全集的关联。Provider／Combined report与pure merge已有入口都走此owner，不能只信coordinator生成正确。当前0.1.0的五参数构造保留为两个新optional均为空的非Code入口；record组件扩展的反射、相等性和二进制影响须在实施前兼容评审，并在新版本说明中披露实际变化。

新Code evidence必须同时携带codeRule、semantic proof和selection，不能用非Code五参数构造省略它们来冒充新Code支持，也不能猜选第一个witness。FactGraph须按provider／证据类型拒绝缺少这些字段的Code候选；非Code候选不得挂载Code selection。旧G1四字段proof及legacy builtin只留旧树参考，不成为当前main的兼容义务。

计数使用被选 witness 对应输出的 binding sites 并集，一份CandidateEvidence仍是一份来源unit；筛掉Any中同值的共享helper支路来抬高组数会被全集校验拒绝。attempt继续引用完整observation；各candidate指向同一完整proof及各自selection。所有列表/映射深冻结，沿G2每关系128绑定及字节/站点预算约束，不新增公开budget。

caller可沿 `result.candidates()[i].evidence()` → `CandidateEvidence.codeRule().semanticProof().witnesses()` 与 `codeSelection().witnessIndexes()` 查对应绑定；`offsetBindingSites[rule.output]` 给出实际重用站点，再经 `codeRule.mapping/instructions` 核对其物理域。verification level／policySatisfied／FactResult.usable仍是既有结果，不新建公开票数或分组权威。静态对象校验只保证报告内部一致，不假称重新执行proof或验证caller自行伪造的机器语义。

| 多来源结果 | 最终行为（CODE 最低2组） |
|---|---|
| helper 与 callerA 都132，均依赖 helper 同一字段读取 | 一候选；物理组数1；verification 不满足，不 usable |
| 上述两者＋callerB 独立读取得到132，义务闭合 | 一候选；物理组数2；满足策略后仍按其它既有完整性门判断 usable |
| A=132、B=136，均为完整合法来源 | 两候选、CONFLICT；不因 All 无交集改成“没找到”，不多数决 |
| A=132，B局部 witness=132但其它适用前缀未决 | 保留已证候选和支持，complete=false、不可用；缺口不被最低计数掩盖 |
| A完整，B明确无符号／无匹配且查询域闭合 | 保留 B 的空域原因；本身不创造佐证，最低2未达则不可用 |
| native／契约失败 | 沿 G2 FAILED；其它来源成功不抹去失败或伪装完成 |

#### 参考调查与设计回查

本节引用只用于设计机制，不复制代码、不增加依赖或改变许可。此前调研的 Semgrep／Coccinelle 提供人类可读规则的旁证，本批具体决策按下表可直接映射的概念评价，不凑项目数量。

| 一手参考 | 概念／采用机制 | 回查差异、直接复用判断 |
|---|---|---|
| [Clang AST Matchers](https://clang.llvm.org/docs/LibASTMatchers.html) | creator functions 构造 matcher 树；命名绑定和组合 | Java 工厂是完整入口，Kotlin 只是便捷表面。Clang 匹配源码 AST，C++／Clang 节点不是 KSE 的机器值流；不引入 Clang runtime，不复制 matcher 实现 |
| [MLIR PDLL](https://mlir.llvm.org/docs/PDLL/) | 人类前端围绕 PDL IR、类型和约束构造 | 两入口生成同 Java AST，模型和执行分层。PDLL 仍在发展，且依赖 MLIR 操作／重写基础，不把它当稳定二进制分析组件；不引入 MLIR 或完整编译器框架 |
| [Joern data-flow steps](https://docs.joern.io/cpgql/data-flow-steps/) | JVM 宿主 DSL，明确 source/sink 和路径 | CallArgument／ValueAt 保留局部观察域；Joern 路径可达不等于 Returns 全称证明，受限搜索不能静默当 absent。不引入其 Scala CPG 与独立数据库生命周期 |
| [CodeQL predicates](https://codeql.github.com/docs/ql-language-reference/predicates/) | predicate 表达元组关系 | All 按标量绑定连接，Any并集；独立证据数由验证层处理。QL/database 服务不是所需 Java/Android 嵌入组件；不引入 QL 执行体系 |
| [ast-grep rule object](https://ast-grep.github.io/reference/rule.html) | 小型递归原子／关系／组合模型 | 不将树位置关系当执行顺序，也不默认按顺序匹配 DSL 语句。不引入源码 parser 或 YAML 作为第二权威 |
| [Kotlin builders](https://kotlinlang.org/docs/type-safe-builders.html)、[operators](https://kotlinlang.org/docs/operator-overloading.html) | receiver builder、DslMarker、命名 infix | 直接用已有 Kotlin 语言／编译工具，无新依赖；marker不代替scope验证，==仍是宿主Boolean，block仅构造期间运行 |

作者回查：Java 不经 Kotlin callback；无脚本/JNI类型泄漏；普通规则/验证请求/报告 owner 不变。多来源独立性不以方法名计票，未知不变成功。Load 是模式而非自动 SSA binder 的边界写明，不以实现便利暗示当前 AST 已支持任意事件身份；全局 root 实际 identity 继续由runtime维护。普通 Java/Kotlin helper 可以返回规则数据，但用户不能向分析器注册可执行 predicate。源码示例只用既有三字段关系，多个 caller 仅作为合成宿主形态，不推导新的真实来源。

#### 验收矩阵、调用者审查和当前门

设计门：非作者只读 critic 检查本节合同与参考双向对照；另一非作者从公开示例出发写出 Java/Kotlin 多来源调用、解释 scope／guard／输出和同 helper 的独立性，必要时阅读现有源码定位缺口，不编辑文件、不跑产品门。作者先完成上述实际源码核对，不把历史 G2 critic 当本次通过。

| 后续实施验收 | 判据／当前状态 |
|---|---|
| Java/Kotlin 编写对照 | 两者冻结同结构 AST／CodeRuleSet；Java无需Kotlin receiver入口；编译和执行均 NOT_RUN |
| 原 PRIO 五向量 | 132／136／改名NOP132；错误base/def-use无候选；沿既有输入，不写死offset；NOT_RUN（新入口） |
| 原 PID/TGID packed、marker | 0x618/0x61c、0x5c8/0x5cc；保留SEXT/ZEXT/guard差异与共享物理来源；NOT_RUN（新入口） |
| 作用域／构造错误 | 跨Function捕获、混root、未绑定output、混width、重复guard、ALWAYS混条件、空组合、零/多终端、closed builder使用均在source open前拒绝；NOT_RUN |
| 宿主语言边界 | val声明顺序不强制机器顺序；==不构造predicate；block异常不产生部分rule set；快照不受逃逸builder影响；NOT_RUN |
| 多caller与独立性 | 上表同helper1组／独立inline2组／132与136冲突／未知不闭合；改label、重复注册、别名view不加票；同一candidate只取自己的support；NOT_RUN |
| 单一验证owner | direct provider、combined、pure merge对同一账本输出同验证级别和完整性；多候选不能交叉借支持；空selection、无对应witness候选、筛去同值witness均拒绝；NOT_RUN |
| 资源与支持边界 | 沿G2取消、close、预算、真实16byte lift；本节不额外创建resource/worker；真实image、完整ART、AAR/Maven启用仍NOT_RUN |

2026-12-26 沿革 G2A-AUTHORING-01：用户暂停实现并要求先推进 Java/Kotlin 编写设计；本节取代继续实施入口，保留已有源码但不运行或宣称新入口通过。
2026-12-26 沿革 G2A-CROSS-SOURCE-01：用户指出单函数示例遗漏多个调用者交叉验证；已补多来源普通规则＋既有query策略、物理支持关联与实际缺口，拒绝以label/相同helper多次调用凑独立证据；只改设计。
2026-12-26 沿革 G2A-MODEL-01：作者核对后纠正“Java使用整个engine无需Kotlin runtime”的过强说法；只保证Java公共签名及调用不依赖DSL。明确Load模式复用不自动绑定机器读取事件，防止把宿主val当SSA。

### G2B 代码形态判定

**状态：既有L级设计已审；用户现授权按本节实施，当前进度以MASTER-PLAN P1为准。本轮独立审查按用户指示豁免。** 用户要求旧 Rust 提取器的格式／代码形态识别与修复特征判断也能由统一 AST 承载。本节只映射已经存在的旧检测条件，不推导新的字段或新的修复算法，不运行旧 CLI 或任何设备操作。

#### 已核对的旧行为与能力缺口

只读历史源码基线为提交 `91bda87a70672d65abe0fcecb1ce983a63688df3`，旧 extractor 的 `src/derive.rs` blob `9d32e27d320bd4736d0461c9cb0dfc2218615b64`（66–96行，319–338行测试）和 `src/boot.rs` blob `84da8345d460c524d99e525ff2fe6a674769e5a7`（211–270行）。外部仓库名称／路径省略，保留Git对象身份供原来源核对；此处不复制旧代码或其产品配置。只读核对而非复跑，旧测试当前运行状态NOT_RUN。

旧检测定位唯一 `remove_waiter` 符号，扫描到下一符号或起点＋0x2000的较小边界，借反汇编文本检测实际 MRS SP_EL0 形态；出现则旧检查接受，未出现则返回旧“已修复”错误；符号缺失／冲突或disassemble失败另为检查失败。旧tests只是带／不带MRS的文本样本，不是完整CFG或补丁正确性证明。新模型保留可表达的识别关系，不继承objdump正则、按下一符号断言函数结束、固定扫描上限后把未发现变不存在的弱点。

格式须分清 owner：旧 `BootImage::load/from_android_boot` 接 Android boot v3/v4、raw Arm64 Image、gzip及boot内legacy LZ4，提取／解压后才检查代码。KSE已由preparation负责这些输入分类、转换与来源映射；规则只消费已准备的可接受代码资源及其typed provenance，不在AST重复写parser/解压器。“格式”若指指令／代码形态，则由本节 event pattern 承载。不能把坏格式、解压失败或缺函数解释为“不含旧形态”。

旧研究模型只有 `CodeRule.target(): MemberTarget` 和member输出；当前main尚无CodeRule，不足以表达无offset的真假事实。仅增加Kotlin语法无法补齐；需同批补公共query/target/report类型，保持同一账本。

#### 泛型事实与 AST 合同

新增普通 `PredicateTarget(String key)` 与sealed `CodeTarget`；`MemberTarget`实现CodeTarget，新 `CodeRule.target()`返回CodeTarget，MemberOffsetRule协变返回MemberTarget，新增 `CodePredicateRule(PredicateTarget target, RulePattern pattern, Optional<String> label)`。不迁入旧BuiltinCodeRule类型，内置成员规则同样使用MemberOffsetRule。没有漏洞编号、固定修复标签或调用者业务枚举写进engine；key仅是caller定义的事实身份，与MemberTarget中的类型/成员声明同属调用者语义，库不按key分派。

新增 `FactKind.CODE_PREDICATE`、`FactQuery.CodePredicate` 及 `FactQuery.codePredicate(key[, VerificationPolicy])`，值类型复用既有 `FactValue.FlagValue`。query保留FactScope／ProviderSelection及既有验证策略；目前仅Code provider支持，默认仍沿现行provider选择合同，不另建provider kind。多个同key规则按同一事实归并；caller负责同key的语义一致，库保留不同布尔候选为CONFLICT。key必须非空、受现有string约束，无动态注册器。CodeTarget/CodeRule是相对main的新增类型，旧研究返回类型变动不冒充已发布API破坏；CandidateEvidence等现行公共类型扩展的真实兼容影响须单独说明，不能覆盖旧Maven版本。

`QuerySemantics.sameFact` 对CodePredicate明确使用query类＋FactScope＋key；`identity`返回key，不落入现有KernelPhysicalOffset尾部cast。`verification`显式返回该query策略，不落入null默认。不同key/不同scope绝不归并；同key/scope而provider selection或verification不同可沿既有pure projection重新过滤和验算，不改变事实身份，不丢旧attempt和未知义务。本节复用G2A唯一编写／归并图，新增的是target与结果值种类，不增执行或报告路径。

`RulePattern` 新增 `Exists(CodeScope scope, CodeEventPattern event)`；首个event仅 `CodeEventPattern.SystemRegisterRead(SP_EL0)`，只识别实际机器指令的已验证系统寄存器读取效果，不把规则声明root或分析器的初始符号状态当一次读取。沿中性 `InstructionSemantics` 的实际寄存器输入及其物理word映射取证，不能退回opStr/文本regex；若中性效果不足以区分实际read，adapter须具名UNKNOWN，本设计不授权猜测。

Exists量化登记宿主及其明确允许展开callee范围内的可行指令事件，使用G2同一个资源／CFG／可行性runtime；不要求RET，不自动搜索调用者或自动内联。每个已证可行匹配形成空offset binding的正关系witness，物理站点非空。All／Any仍按G2合取／并集与开放域合同组合；存在性侧条件可以与有输出的member关系组合，但不能单独构造MemberOffsetRule，因为它不绑定output。`CodePredicateRule`将关系是否成立投影为boolean，而非强求虚构offset。

**内部关系与最终Boolean投影严格分开：** Exists内部仍返回正关系集合；闭合无匹配是空集合，开放无匹配是空集合加未完成义务，二者均不创建false tuple。All对成功绑定做natural join，Any做并集，不能将absence记录放入其中。CodePredicateRule允许已有Returns/CallArgument/ValueAt及Exists的合法组合：它对关系最终绑定作存在量化，只要求存在一组满足完整关系的绑定，不要求某个member输出。true证据保留所用内部offsetBindings供审阅，不伪造MemberTarget，也不丢弃绑定支持；false要求最终关系域闭合且集合为空。原MemberOffsetRule额外要求输出变量被绑定的条件仍在该rule边界检查；无变量的Returns用于predicate时仍要求至少一个可行正常返回，不能空真。

| 内部组合 | 最终predicate投影 |
|---|---|
| All：A闭合无匹配、B闭合有匹配 | 空集且闭合 → false；A的absence不会成为join成功tuple |
| Any：A闭合无匹配、B闭合有匹配 | 成功集合 → true；不会同时输出false与true |
| Any：A有已证witness、B开放 | true候选，complete=false，保留B义务 |
| All：A有witness、B开放无witness | 未完成且无最终成功tuple → 无候选、UNKNOWN |
| All：A闭合无匹配、B仍开放 | 本批保守保留未完成 → 无候选；不以逻辑短路掩盖已声明适用义务 |
| All：两关系各有offset绑定但共享变量值不一致，全部闭合 | 无一致赋值 → false；子关系绑定仍保留在义务证据，不输出伪造offset |

全树完成后才生成predicateValue及false absence证据记录；这些记录只用于public proof和候选投影，不再送回关系执行器。不同source规则的真假冲突由reconciliation处理，不与单棵关系的Any混淆。

- 存在完整可行witness：`FlagValue(true)`；其它适用搜索未闭合时保留候选且complete=false。仅图上的may-reach或未解guard不能制造witness。
- 已有完整、有效、非空的函数分析域，且全部相关事件检查闭合而无witness：`FlagValue(false)`，complete=true。缺symbol、函数范围未证、截断、未知opcode/间接边、预算耗尽不能走此分支。
- 无witness且域开放：没有boolean候选、INCOMPLETE；已由原合同转入provider attempt的typed失败保持FAILED；查不到scope是不可检查，不是false。稳定闭合的无返回循环也可证明其有限指令集合内无匹配，不要求运行时终止；增长/未知状态仍UNKNOWN。
- false表示“在声明并已闭合的代码域内不存在这个形态”，不自动表示任意补丁正确或系统不存在漏洞；版本适用性、修复版本语义和产品策略仍由caller拥有。

CodePredicateRule的relation可产生true/false两种可观察结果，但一个完整判定不会同时为二者；多来源不同结论保留为FactState.CONFLICT。不可检查、错误和false不合并成一个Boolean默认值，不使用`getOrDefault(false)`。

异常边界不改变：`KernelExtractor.extract`在preparation/analysis/cleanup发生既有hard failure时仍可抛`KernelExtractionException`，取消抛`KernelExtractionCancelledException`；构造错误仍为`ModelConstructionException`。上面的报告状态只描述本次调用成功返回report时的观测，不能理解成所有输入失败均转成FactState.FAILED或extract保证不抛异常。

#### Java／Kotlin 同一规则与结果读取

规则key选择描述观测，而非把“已修复”预写进类型；以下是旧识别条件的结构化表达，不是新的补丁推导。

```kotlin
val detectionRules = codeRules {
    val readsCurrent = inFunction("remove_waiter") {
        exists(systemRegisterRead(SP_EL0))
    }
    codePredicate("remove_waiter.reads_sp_el0", where = readsCurrent)
}
val query = FactQuery.codePredicate("remove_waiter.reads_sp_el0")
val report = KernelExtractors.withCodeRules(detectionRules).extract(sources, query)
val result = report.result(query)
// 先检查 result.usable()，再读取唯一 FlagValue；不可用时消费attempt/obligation。
```

```java
var readsCurrent = exists(scope("remove_waiter"), systemRegisterRead(SP_EL0));
var rule = codePredicate("remove_waiter.reads_sp_el0", readsCurrent);
var query = FactQuery.codePredicate("remove_waiter.reads_sp_el0");
var report = KernelExtractors.withCodeRules(rule).extract(sources, query);
var result = report.result(query);
// result.usable() 成立后，result.candidates().get(0).value().value() 才是可消费布尔值。
```

```text
CodePredicateRule(target="remove_waiter.reads_sp_el0",
  Exists(scope="remove_waiter", event=SystemRegisterRead(SP_EL0)))
    -> CodeRuleObservation -> CandidateEvidence -> FlagValue(true/false)
    -> existing FactReport
```

DSL Function receiver因此新增`exists`为第四种互斥终端，仍恰一次；最外层`codePredicate`仅注册普通CodePredicateRule。Java工厂 `exists(scope,event)`／`systemRegisterRead(register)`／`codePredicate(key,pattern)`拥有等价能力。All/Any规则仍是数据；不向分析器提交caller lambda，不新增“fixed” callback或脚本解释器。

如调用者沿用旧检测决策，true对应“匹配旧版仍读取current的特征”，false对应“完整检查未发现该旧特征”；只有调用者已登记的版本适用条件足以支持补丁含义时才可映射修复状态。不存在此适用性证据时应展示形态结论／待定，而非由KSE宣称漏洞状态。新增正向修复形态可日后用同一AST登记独立predicate，但不在本轮凭空推导或拿旧反汇编文本当新二进制corpus。

#### 与 G2A 候选证据闭包的统一

G2A的Witness增加 `Optional<Boolean> predicateValue`；MemberOffsetRule witness的该值为空且offsetBindings非空。CodePredicateRule最终true witness的predicateValue=true，保留内部关系的offsetBindings/offsetBindingSites（纯SystemRegisterRead时二者为空）；false witness的predicateValue=false且无成功offset binding，是最终投影生成的完整absence证明记录。true保留存在性的完整可行路径／事件支持；false保留已闭合域全部必要指令和obligation，并非一个不存在的命中点。physicalSites仍非空，符合对应资源mapping；absence不能只给一个return站点。只有相应判定完成才可生成这两种public witness，不混入内部All/Any关系集合。

CodeSemanticProof的status继续表示关系真假：true为SATISFIED，false为REFUTED，未决为UNKNOWN；`byteOffset`对predicate为空，即使其内部关系使用offset变量。CodeRuleObservation对此rule在true/false均为MATCH（有已证明的事实值），status与terminal的约束按rule类型验证；false必须完整闭域，true可保留未闭合覆盖。旧MemberOffsetRule的REFUTED仍是没有offset候选、NO_MATCH，不被这个映射改变。构造时拒绝member witness带predicateValue、false witness带成功offset binding、同一predicate proof内真假混合及status矛盾；true内部绑定仍须通过G2A全部站点关联校验。

CandidateEvidence仍使用G2A非空CodeWitnessSelection；predicate candidate选择完整proof中predicateValue等于该FlagValue的**全部**witness。false也必须选择真实absence证明记录，不能用空selection。`FactGraph.validateQueryResult`同样核对query key、rule target、FlagValue、selection全集和状态。为predicate的独立性取被选witness的完整physicalSites并集，沿G2A同物理域保守合组；不能把同一scope的存在性/不存在性两种措辞计作两份证据。没有第二份报告、第二个布尔solver或单独修复状态全局map。

#### 改动面、参考回查与验收

后续代码文件闭包：G2A清单外新增 `api/code/CodeTarget.java`、`PredicateTarget.java`、`CodePredicateRule.java`、`CodeEventPattern.java`；修改CodeRule、MemberTarget、RulePattern、CodePatterns/CodeRules/DSL、FactKind/FactQuery、CodeSemanticProof/CodeRuleObservation、CodeRuleCoordinator、SemanticPatternRuntime、FactGraph及`api/internal/QuerySemantics.java`；EvidenceMethod支持集合及既有report的kind分派／公共ABI tests随同一合同闭包更新。FactValue.FlagValue、Source/PreparedResources、阻塞调用、资源owner和Maven坐标不变；native效果若不足，必须在原中性SPI/adapter设计处补证，不能引入旧Rust运行时或fallback。此为设计影响清单，尚不授权实施。

参考复用G2A的Clang/ast-grep原子predicate＋组合、CodeQL关系与Joern路径机制；回查指出其“无匹配”必须结合KSE的closed-domain合同，不能机械翻译成false。Ghidra中性寄存器操作来源沿[Ghidra p-code参考](https://ghidra.re/ghidra_docs/languages/html/pcodedescription.html)及G2的架构分层；格式准备沿既有library parser，不复刻旧Rust decoder/正则。旧检测的源码阅读只证明旧算法是什么，不证明该算法覆盖所有补丁变体或这些样本当前可运行。

设计后验收须覆盖：Java/Kotlin生成同predicate AST；实际MRS正例、闭合无MRS负例、unreachable MRS不能作为可行存在性、不同寄存器、截断/预算/未知指令/缺函数/冲突符号不变false；无RET但闭合循环的absence；原boot/raw/gzip/legacy LZ4 preparation入口与同一已准备代码身份，不写parser进AST；true/false互冲突及同helper证据去重；伪造空absence支持、空selection、混rule类型、wrong key/value、裁剪同值witness在report/merge构造拒绝。旧tests仅字符串，后续二进制fixtures须有明确独立预期，当前未创建或运行。以上均NOT_RUN，真实修复状态/真实镜像/设备支持未验证。

组合与merge增补验收：上表All/Any真假/UNKNOWN组合；predicate对带offset关系存在量化且保留内部绑定；false证据不能被join；不同key/scope不merge，同key策略/selection变化按QuerySemantics重验；成员规则不得混入predicateValue，predicate byteOffset不得因内部offset变非空；hard failure/取消沿原异常路径而非false。均NOT_RUN。

2026-12-26 沿革 G2B-PREDICATE-01：用户要求AST承载旧检测能力；已核对旧历史源码，补普通predicate事实／存在性与完整absence，不把格式准备或特定产品修复判决塞进通用engine。只设计，不恢复源码实施。


## 迁移自检与审查记录

2026-12-26 用户选择main新基线；旧研究树全部源码保留，旧计划加冻结指针。新树沿用main现有文档分类和双语页面，仅新增本计划正文与MASTER索引。G2A/G2B此前只读设计审查和caller体验均已关闭问题；本轮非作者code_integration_critic定点迁移审查通过，阻断0。已关闭ElfCodeRegion、builtin base和旧BuiltinCodeRule三处基线表述，确认已审语义未迁丢、现行五字段CandidateEvidence兼容责任明确。此结论只关闭文档迁移门。

迁移核对：13个本地文档链接可解析；新文档无尾随空白或截断标记，git diff --check通过。旧树除本计划外495个已跟踪／未忽略文件的内容校验与迁移前一致（SHA-256 `33db4bbfc60a89852164577469f1ac916f51e411e2b8cd73bde6d4545b32253a`）；旧HEAD不变。新树仅MASTER与本设计文件有改动，未提交、推送或运行构建。旧审查与旧实验不自动证明迁移后的代码可运行。

当前所有新树Code构建、测试、native装载、真实镜像、设备和发布门均NOT_RUN。本轮不恢复源码实施、不推导新规则、不改变0.1.0用户文档或发布事实。

