# Code 规则合同

[English](code-rules.md) · **简体中文**

[文档首页](../README_ZH.md) · [编写规则](../guides/code-rules_ZH.md) · [API 入口](api_ZH.md)

本页描述本分支的未发布扩展。Java 工厂、Kotlin DSL 和 CLI 共享同一个不可变模型；准确签名以 [CodePatterns](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/CodePatterns.java)、[CodeExpression](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/CodeExpression.java)、[RulePattern](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/RulePattern.java) 和生成的 Javadoc 为准。

<a id="expressions"></a>
## 值、地址与读取身份

| 节点 | 合同 |
|---|---|
| `Load(width, offset)` | 从关系声明的隐式 root 读取；旧写法继续有效。 |
| `RootValue` / `OffsetValue` / `Add` | 表达根值、待求偏移和显式地址；求地址本身不读取内存。 |
| `Read(width, address)` | 显式地址上的读取，可嵌套；同一事件内复用相同 Read 要匹配同一读取身份。 |
| `CodeCondition` | 同宽操作数的 EQUAL、NOT_EQUAL、SIGNED_LESS 或 UNSIGNED_LESS；有符号性由运算符声明。 |
| `Select` | 条件选择的两臂宽度相同；不能将未选臂拼成同一条路径的值。 |
| `CodeCapture` / `CapturedValue` | 带名称和位宽的词法捕获身份及其引用。 |

`Read` 表达地址来源，`Load` 依赖关系 root；没有隐式 root 的 Store、CallArguments 和 CompareAt 不能混用 Load。后续同址读取仍是新的观察，捕获和写入不会自动保证内存稳定。

<a id="relations"></a>
## 关系与作用域

| 关系 | 匹配与完成条件 |
|---|---|
| `Returns` | 至少有一个可行正常返回，同一绑定满足所有要求的返回条件；开放覆盖不能生成全返回见证。 |
| `ValueAt` | 在指定指令结果或用途处观察局部关系。 |
| `CallArgument` / `CallArguments` | 首次目标调用前的参数；多参数必须来自同一次调用，参数位置不重复。 |
| `Store` | 同一次普通写入的地址和值，不匹配独占写。 |
| `CompareAt` | 比较事件，不断言运行时比较结果为真。 |
| `Guarded` | 仅限定同一 scope 的入口参数／系统根零或非零域，不对域外作结论。 |
| `All` / `Any` | 自然连接／并集；不是执行顺序。All 的同名变量必须一致。 |
| `DifferentOffsets` | 过滤已有绑定，不产生新绑定。 |
| `Exists` | 观察实际中性指令事件；声明一个 root 本身不是事件。 |

只有 scope 显式允许的 callee 才展开。实际执行 callee 后保留计算得到的返回状态，不额外恢复旧 volatile 值。间接调用必须求得映射内、对齐的常量目标，否则为 `code.call_target_unproven`；函数名不推导回调目标或返回行为。

捕获在首个匹配事件求偏移并保留实际值，完成当前指令剩余效果后沿原状态执行 child。条件仅使用已绑定 capture、入口根、常数和已解偏移，不得新增读取。自由引用、重复名称、位宽不符、跨 scope 及以独立 All/Any 作为时序 child 会在完整规则构造时被拒绝。`ConditionDomain` 与 `ConditionDomainExcluded` 保留条件内／外的区别；空域、未知域不证明 absence。

<a id="atomic"></a>
## 原子事件

`AtomicAccess` 匹配每条前缀的首个原子写尝试：操作种类或已知输入不匹配时结束该前缀，不跳过它寻找下一次。它不证明写成功、持锁或内存序。

| 操作 | 输入 | `CaptureAtomicResult` 的值 |
|---|---|---|
| `EXCLUSIVE_STORE` | 写入值 | U32 状态，与数据宽度无关；只有监视器关系已建模时才区分成功0／失败1。 |
| `COMPARE_EXCHANGE` | expected、update | 访问宽度的旧内存值。 |
| `SET` / `CLEAR` / `ADD` | 掩码／加数 | 访问宽度的旧内存值。 |

`EXCLUSIVE_LOAD_RESULT` 保留独占读身份，不与普通 LOAD_RESULT 互换。`OnFirstAtomic` 选择首个事件种类并在同一事件交给 child；事件包含独占读和以上写操作。未知监视器不会因声明 status=0 而变为已知。后续同址读取仍 fresh；陷阱、未知调用和未证明的重试循环继续保留未知。

<a id="memory"></a>
## 私有内存和分离前提

以下声明由调用者承担，报告保留其条件域，不是自动推导的 ownership 或 NoAlias。

| 模型／Kotlin入口 | 前提与限制 |
|---|---|
| `CodePrivateRegion` / `privateMemory` | 入口通用寄存器0–29、有限有符号偏移、1–16384字节。调用和实际解释的callee期间区间有效、独占、无异步修改，与栈及其它声明区间分离；不提供初始内容。 |
| `CodeMemorySpan` / `separateMemory` | 入口参数、系统根或映射全局地址上的有限区间，与 child 的私有区域分离；不把普通区间变成私有或不变内存。PointerLoad 不是稳定入口根。 |
| `CodeMemoryAccess` / `separateAccess` | 显式U64地址模式及精确访问宽度；允许读取派生地址，但不能含待求offset或capture，每次访问独立匹配。 |

未知别名写会使私有槽失效；部分重叠、宽度不符或不匹配的地址不能保留槽。声明不允许私有指针逃逸、不总结未知调用，也不使共享原子读取稳定。报告在实际使用时记录 `code.declared_region_access_checked`、`code.declared_separation_applied` 或 `code.declared_access_separation_applied`。原请求与添加前提的请求必须分开解释。

<a id="evidence"></a>
## 可用性、覆盖与失败

`usable()` 是消费入口，`complete()` 独立表示覆盖。普通正向 Code 关系有合格局部见证、满足策略且依赖就绪时，可以在 complete=false 下可用。已知冲突、失败、损坏输入或不合格证据不因此变为可用；这项例外不普遍适用于其它 provider。无需打开自动选值即可使用合格的局部推测。

局部 LOAD_RESULT 会按位宽和数据依赖找线索，再解释实际根、条件、内存和调用；形状匹配本身不是证据。支持充分时可结束额外路径，其它声明来源仍保留尝试。`LocalSupport` 标记已满足的局部关系，不宣称全域覆盖。未搜索路径不证明不存在；负 predicate 需要非空已闭合域，显式 Returns 保留全返回要求。

`CodeWitnessSelection` 选择所属 observation 内同值见证的非空子集，完整 observation 仍保留所有见证。物理重叠保守合组，label和规则数量不产生独立票数。布尔见证使用 predicateValue，false 不能从无数据或未知推导。

检查完整 obligations，不能只看首个 reason：例如 `code.path_unproven`、`code.call_target_unproven`、`code.trap_resume_unproven`、`code.search_not_exhausted`。`EvaluationStop` 保留停止原因；后端/合同失败清除受影响关系候选并报告 FAILED。`StateInvariant` 表达事件域的不变状态检查，不证明循环终止。

生产默认没有语义工作额度，取消和输入校验仍生效；没有额度不保证有限时间或内存内完成。显式诊断模式 `-Dkse.debug.semanticLimits=true` 须在provider初始化前设置，其超限表示未完成，不是无解。支持范围还受运算语义限制：未支持的条件、稀疏关联或可能溢出的缩放关系保持未知。

当前可保守投影的 ICC_PMR_EL1 读写不提供已知值；写后重读仍未知。它不证明访问许可、中断状态、异常恢复或等待进度。未知条件的有限标量臂只能保留两侧相等的值；相关未知值不能用于编造地址或匹配。

<a id="wire"></a>
## CLI 节点标签与字段

节点使用 `node` 标签，字段按下表编码。表列出规则表达式和关系；完整请求外壳见[CLI指南](../guides/cli_ZH.md)。生成的 `request.schema.json` / `report.schema.json` 来自同一codec注册表；标签不是Kotlin函数名。整数bits用有符号十进制字符串，位宽和枚举使用模型定义的值。

| `node` | 字段 |
|---|---|
| `expression.root_value` | `root` |
| `expression.offset_value` | `offset` |
| `expression.add` | `left`, `right` |
| `expression.read` | `width`, `address` |
| `expression.select` | `condition`, `whenTrue`, `whenFalse` |
| `code_condition` | `operator`, `left`, `right` |
| `pattern.call_input` | `index`, `expression` |
| `pattern.call_arguments` | `scope`, `callee`, `inputs` |
| `pattern.guarded` | `root`, `guard`, `child` |
| `pattern.atomic_access` | `scope`, `kind`, `address`, `operands` |
| `pattern.store` | `scope`, `address`, `value` |
| `pattern.compare_at` | `scope`, `condition` |
| `code_capture` | `name`, `width` |
| `expression.captured_value` | `capture` |
| `code_memory_access` | `address`, `byteSize` |
| `pattern.with_access_separation` | `accesses`, `child` |
| `code_memory_span` | `root`, `byteOffset`, `byteSize` |
| `pattern.with_memory_separation` | `spans`, `child` |
| `code_private_region` | `entryRegister`, `byteOffset`, `byteSize` |
| `pattern.with_private_memory` | `regions`, `child` |
| `pattern.on_first_atomic` | `event`, `child` |
| `pattern.capture_value` | `scope`, `capture`, `kind`, `expected`, `condition`, `child` |
| `pattern.capture_atomic_result` | `capture`, `access`, `condition`, `child` |
| `expression.load` | `width`, `offset` |
| `expression.constant` | `width`, `bits` |
| `expression.subtract` | `left`, `right` |
| `expression.bit_and` | `left`, `right` |
| `expression.bit_or` | `left`, `right` |
| `expression.zero_extend` | `input`, `width` |
| `expression.sign_extend` | `input`, `width` |
| `expression.shift_left` | `input`, `amount` |
| `pattern.return_case` | `guard`, `expression` |
| `pattern.returns` | `scope`, `root`, `cases` |
| `pattern.call_argument` | `scope`, `root`, `callee`, `argument`, `expression` |
| `pattern.value_at` | `scope`, `root`, `kind`, `expression` |
| `pattern.exists` | `scope`, `event` |
| `pattern.all` | `children` |
| `pattern.any` | `children` |
| `pattern.different_offsets` | `left`, `right` |

旧节点形状保留；新版新增标签不代表旧版CLI能读取。请求和报告格式版本没有因此变化，旧程序可能拒绝未知标签；使用能理解全部节点的匹配版本。Java sealed hierarchy 的穷举调用者也需要增加对应分支。诊断和模型构造异常不能当作无匹配。
