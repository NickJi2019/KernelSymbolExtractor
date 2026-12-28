# 未发布说明

Code提取将可用性与全路径覆盖分开：从lift语义定位LOAD_RESULT目标，完整局部关系满足既有验证策略后即可提前完成。All/Any保留绑定语义，显式全返回与负predicate仍保留覆盖要求。候选selection允许同值witness的非空分组，重复物理位置不能增加票数；AST/DSL、Java签名和报告字段不变。SLEIGH累计窗口额度也改为仅debug启用。此为未发布的行为修订；Sony原始/LSE两份pi_top_task请求已能返回覆盖不完整但可用的局部证据。

Code语义工作额度改为仅debug启用：在provider初始化前设置`-Dkse.debug.semanticLimits=true`。生产默认不再因这些额度终止，取消和未支持语义报告保留，公共AST/DSL/Java API不变；此项取代下文历史条目中“预算不变”的说明。取消额度不保证在现有内存内完成，所选Sony长路径在1GiB JVM堆配置下出现堆耗尽。

同一次规则运行可复用相同输入和PC的纯算术、位运算、比较及选择结果，减少重复表达式构造。内存、原子及系统读取不缓存；既有执行预算和公共AST/DSL/API保持不变。

无溢出的正常量乘积可参与条件比较：先证明原标量全取值域乘系数不会超出结果位宽，再保留读取身份与整数缩放关系。常量区间逆映射使用精确上取整；双变量无符号关系使用有界单调传播。可能溢出、双变量乘法及未支持的有符号缩放关系仍未知；超过既有条件预算也不判为无解。公共 AST/DSL/API 不变。 反向且系数成比例的无符号约束会先作精确矛盾检查，避免不可行子分支靠反复提高下界耗尽预算；未发现矛盾仍须完成既有可行性检查。同址fresh读取不会因此合并。

连续位片段可与其它标量参与比较，但求解器只在当前分支对原读取的全部约束都局限于同一片段时消去未观察位。一元位域条件同步重映射，片段范围保持为[0,2^bits)；有符号比较按结果位宽解释。完整值关联、重叠的不同片段及跨界条件仍保留未知，同址新读取保持独立。该能力属于内部执行语义，不新增公共AST节点。

SLEIGH间接调用保留实际目标值。映射内已证明且对齐的常量目标复用既有调用匹配与callee准入；未知目标报告`code.call_target_unproven`，不再笼统归为不支持效果。公共AST/DSL/API不变，不猜回调目标或返回行为。

连续高位常量掩码可以通过显式对齐和无符号整数差界与标量比较，保留读取身份。已观察循环使用最小后向活跃集投影缓存键，未知后继和隐式调用边界仍保守处理；公共AST/DSL/API与预算不变。Sony长来源仍有未闭合义务。

范围比较和零测试支持同宽、同值、互补常量移位形成的旋转，保留原读取身份及模常量算术。允许范围或补集分解沿用现有条件预算，零位旋转保持原值；公共AST/DSL/API不变。

同宽标量比较支持一侧或两侧SELECT结果，每一臂保留对应guard与原读取身份；常量臂复用既有比较语义。未知guard/arm及条件预算耗尽继续明确报告，公共AST/DSL/API不变。

支持零扩展布尔结果的比较与零测试，保留两端原条件的关联；周期切片搜索在完整共同周期无解后停止重复遍历，保持跨周期最小可行值。既有预算和公共AST/DSL/API不变，跨变量传播未解决时继续明确报告。

Code条件求解支持同宽标量模差的符号判断，分别保留回绕与未回绕情况、原读取身份和路径约束；公共AST/DSL/API及预算保持不变。

Code条件求解支持同宽常量XOR的精确区间逆映射，以及非连续常量AND掩码的零/非零判断。保留原读取身份与条件关联，继续遵守区间/分支预算；不将未支持的双变量位运算比较视为可行。

已观察后继证明更多寄存器不再使用时，Code执行器会按指令位置重建旧访问键，保持完整条件依赖、读值别名及调用状态。预算和原执行状态不变；仍活跃的递增值不能作为循环不变量合并。

条件组合和状态键的读值规范化按确定结构顺序执行，修复同一输入在不同JVM中可能产生不同循环义务的问题；不改变公共模型或预算。

Code执行器支持同宽布尔掩码与SELECT结果的零测试，并修复未解决条件因没有其它共享约束而被误判可行的问题。已知矛盾仍可证明不可达；未知条件不会生成任意可行见证。公共AST/DSL/API保持不变。

未知条件的有界前向标量单臂可保守汇合：相同寄存器值保留，不同值变为UNKNOWN。仅在臂内没有内存、控制或可观察事件且不写SP等特殊状态时适用；不任选路径、不增加规则条件。Sony局部PMR变体的PI关系可据此继续，完整PMR状态仍未建模。

固定内部证据站点及CLI JSON对象键的输出顺序，消除观察到的跨JVM报告字节差异。数组语义、公共Witness构造器的调用者顺序和格式revision保持不变。

Code执行器对ICC_PMR_EL1加入保守系统标量投影：不相关读写可继续，读值仍未知，不推断写后读相等。修正未知值因缺少具体位宽而被误当作不匹配的问题；相关读取、写入与原子输入现在保留未证明，不生成虚假的完整未命中。公共AST/DSL/API不变，完整PMR架构状态仍未建模。

新增 `RulePattern.CaptureAtomicResult`，沿CaptureValue的词法作用域、条件域和同状态续行捕获原子结果。Java/Kotlin的captureAtomicResult共用CLI模型；独占写结果是U32状态，CAS/SET/CLEAR是访问宽度的旧值。原原子尝试行为不变，sealed穷尽分支消费者需处理新节点。

本研究分支新增通用 `CodeCapture`、`CodeExpression.CapturedValue` 和 `RulePattern.CaptureValue`，Java/Kotlin构造同一模型，CLI请求和报告可往返。既有方法与默认行为保持；对sealed表达式／关系作穷尽分支的源码消费者需处理新节点。捕获条件只约束实际事件后的声明域，不表示域外已证明。详见[规则说明](../guides/code-rules_ZH.md)。尚未发布。

结构化 Code 变化已归入 [1.0.0（尚未发布）](1.0.0_ZH.md)。
- 新增通用OnFirstAtomic及Java/Kotlin DSL、CLI节点，按首个原子事件分派LL/SC与LSE关系；未选中分支闭合无匹配，真实未知仍保留。原Java调用方法和builtin空规则集不变。
- 新增通用原子ADD输入与旧值捕获，接入Java/Kotlin DSL、CLI及首事件分派。公共表达式宽度不变，不推断后续读取值或内存序等价。
- 执行报告新增ExecutionCoverage义务投影，保留每个关系域遇到的不同未知原因；不改变候选、完整性、首因或公共模型构造。

- Add explicit `CodePrivateRegion` / `WithPrivateMemory` conditional domains, Java factories and Kotlin `privateMemory`. Existing requests keep no extra regions. Bounds, overlap, alias invalidation and escape checks preserve unknown obligations; this is not an automatic SCS or exception-return guarantee. CLI request/report descriptors retain the declarations.

- Add finite `CodeMemorySpan` / `WithMemorySeparation` domains and Kotlin `separateMemory`, preserving existing private-domain constructors and JSON shapes. Full-width matching can preserve private slots across declared-disjoint shared writes; shared atomic reads remain fresh and private-address escape remains unknown.

新增动态访问内存分离声明，接通 Java/Kotlin AST 与 CLI。仅在完整地址及精确宽度匹配时，按调用者显式前提保留私有内容；稳定区间 API 不变。

接入 SLEIGH 带零保护的无符号除法，保留 AArch64 零除及 W/X 零寄存器行为；公共规则 API 不变。
