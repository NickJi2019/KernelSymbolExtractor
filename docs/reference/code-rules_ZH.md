# Code 规则合同

[English](code-rules.md) · **简体中文**

[文档首页](../README_ZH.md) · [编写规则](../guides/code-rules_ZH.md) · [API 入口](api_ZH.md)

本页描述 1.1.0 的 Code 规则模型。Java 工厂、Kotlin DSL 和 CLI 共享同一个不可变模型。准确签名以 [CodePatterns](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/CodePatterns.java)、[CodeExpression](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/CodeExpression.java)、[RulePattern](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/RulePattern.java) 和生成的 Javadoc 为准。

## 从查询目标到读取表达式

```mermaid
flowchart TD
    CodeRuleSet --> CodeRule
    CodeRule --> CodeTarget
    CodeRule --> RulePattern
    RulePattern --> CodeExpression
    RulePattern --> CodeCondition
    RulePattern --> CodeCapture
    CodeCondition --> CodeExpression
    CodeExpression --> CodeRoot
    CodeExpression --> OffsetVariable
    CodeExpression --> CodeCapture
```

规则声明要回答的问题。关系指定在哪个事件检查值，表达式描述这个值的计算方式。`OffsetVariable` 代表待求位移，`CodeCapture` 保存某次观察到的实际值。组合关系可以嵌套，表达式也可以包含其他表达式。

<a id="expressions"></a>
## 值、地址与读取身份

| 节点 | 合同 |
|---|---|
| `Load(width, offset)` | 从关系声明的隐式根对象 读取。旧写法继续有效。 |
| `RootValue` / `OffsetValue` / `Add` | 表达根值、待求偏移和显式地址。求地址本身不读取内存。 |
| `Read(width, address)` | 显式地址上的读取，可嵌套。同一事件内复用相同 Read 要匹配同一读取身份。 |
| `CodeCondition` | 同宽操作数的 EQUAL、NOT_EQUAL、SIGNED_LESS 或 UNSIGNED_LESS。有符号性由运算符声明。 |
| `Select` | 条件选择的两臂宽度相同。不能将未选臂拼成同一条路径的值。 |
| `CodeCapture` / `CapturedValue` | 带名称和位宽的词法捕获身份及其引用。 |

`Read` 表达地址来源，`Load` 依赖关系的根对象。没有隐式根对象 的 Store、CallArguments 和 CompareAt 不能混用 Load。后续同址读取仍是新的观察，捕获和写入不会自动保证内存稳定。

<a id="relations"></a>
## 关系与作用域

| 关系 | 匹配与完成条件 |
|---|---|
| `Returns` | 至少有一个可行正常返回，同一绑定满足所有要求的返回条件。开放覆盖不能生成全返回见证。 |
| `ValueAt` | 在指定指令结果或用途处观察局部关系。 |
| `CallArgument` / `CallArguments` | 首次目标调用前的参数。多参数必须来自同一次调用，参数位置不重复。 |
| `Store` | 同一次普通写入的地址和值，不匹配独占写。 |
| `CompareAt` | 比较事件，不断言运行时比较结果为真。 |
| `Guarded` | 仅限定同一作用域的入口参数／系统根零或非零域，不对域外作结论。 |
| `All` / `Any` | 自然连接／并集。不是执行顺序。All 的同名变量必须一致。 |
| `DifferentOffsets` | 过滤已有绑定，不产生新绑定。 |
| `Exists` | 观察实际中性指令事件。声明一个根对象 本身不是事件。 |

KSE 只展开作用域中明确允许的被调用函数，并保留执行后的寄存器状态。间接调用必须求得映射内、对齐的常量目标，否则为 `code.call_target_unproven`。函数名不推导回调目标或返回行为。

首次匹配到目标指令时，KSE 记录实际值及已求出的偏移。执行完当前指令的其余操作后，KSE 从同一状态继续匹配子规则。条件仅使用已捕获的值、入口根、常数和已解偏移，不得新增读取。自由引用、重复名称、位宽不符、跨作用域及以独立 All/Any 作为后续子规则会在完整规则构造时被拒绝。`ConditionDomain` 与 `ConditionDomainExcluded` 保留条件内／外的区别。空域、未知域不能证明目标行为不存在。

<a id="atomic"></a>
## 原子事件

`AtomicAccess` 匹配每条前缀的首个原子写尝试：操作种类或已知输入不匹配时结束该前缀，不跳过它寻找下一次。它不证明写成功、持锁或内存序。

| 操作 | 输入 | `CaptureAtomicResult` 的值 |
|---|---|---|
| `EXCLUSIVE_STORE` | 写入值 | U32 状态，与数据宽度无关。只有监视器关系已建模时才区分成功0／失败1。 |
| `COMPARE_EXCHANGE` | expected、update | 访问宽度的旧内存值。 |
| `SET` / `CLEAR` / `ADD` | 掩码／加数 | 访问宽度的旧内存值。 |

`EXCLUSIVE_LOAD_RESULT` 保留独占读身份，不与普通 LOAD_RESULT 互换。`OnFirstAtomic` 选择首个事件种类并在同一事件上执行子规则。事件包含独占读和以上写操作。未知监视器不会因声明 status=0 而变为已知。随后对同一地址的读取仍作为独立读取处理。陷阱、未知调用和未证明的重试循环继续保留未知。

<a id="memory"></a>
## 私有内存和分离前提

以下声明由调用者承担，报告保留其条件域，不是分析器推导的所有权或无别名关系。

| 模型／Kotlin入口 | 前提与限制 |
|---|---|
| `CodePrivateRegion` / `privateMemory` | 入口通用寄存器0–29、有限有符号偏移、1–16384字节。函数及其被调用函数执行期间，区间有效、独占、无异步修改，与栈及其它声明区间分离。不提供初始内容。 |
| `CodeMemorySpan` / `separateMemory` | 入口参数、系统根或映射全局地址上的有限区间，与子规则的私有区域分离。不把普通区间变成私有或不变内存。PointerLoad 不是稳定入口根。 |
| `CodeMemoryAccess` / `separateAccess` | 显式U64地址模式及精确访问宽度。允许读取派生地址，但不能含待求偏移或捕获引用，每次访问独立匹配。 |

未知别名写会使私有槽失效。部分重叠、宽度不符或不匹配的地址不能保留槽。声明不允许私有指针逃逸、不总结未知调用，也不使共享原子读取稳定。报告在实际使用时记录 `code.declared_region_access_checked`、`code.declared_separation_applied` 或 `code.declared_access_separation_applied`。原请求与添加前提的请求必须分开解释。

### 构造时会被拒绝的组合

- `withPrivateMemory` 需要 1 至 4 个区域，每个区域使用不同的入口寄存器。不能嵌套私有域或直接包裹 `All`、`Any`、`DifferentOffsets`。
- `withMemorySeparation` 和 `withAccessSeparation` 各接受 1 至 16 个互不重复的声明。区间长度和访问宽度均为 1 至 16384 字节。区间终点不得超出有符号 64 位范围。
- 同时使用时，从外到内依次写 `WithAccessSeparation → WithMemorySeparation → WithPrivateMemory`。两种分离声明均可省略。允许在这些层之间插入 `Guarded`、`OnFirstAtomic`。单独声明分离而没有私有区域会抛出 `ModelConstructionException`。
- 若区间和私有区域基于同一个入口参数，二者不能重叠。精确访问模式的参数根不能使用私有区域的入口寄存器，即使位移不同也不行。

<a id="evidence"></a>
## 可用性、覆盖与失败

`usable()` 要求状态为 `VALUE`，唯一候选满足查询策略，并且覆盖完整或满足下列局部 Code 条件。调用者无需启用自动选值。见[覆盖与可用性对照](../tutorials/first-code-rule_ZH.md#local)。

当 `complete() == false` 时，以下条件必须同时成立：

- 所有候选证据都来自就绪、已完成的 Code 来源，且已选择见证。匹配记录有见证，语义检查通过，至少一项 `LocalSupport` 在其局部范围内闭合并满足。
- 每次尝试都有 Code 观测且没有失败。除合格的局部匹配外，还允许完整观测以及 `INCOMPLETE`、`NO_INPUT`、`UNSUPPORTED`。结果没有诊断或恢复候选。
- 递归依赖完整、无诊断、无恢复候选且可用。符号查询已确认无候选也允许。

例如，同一候选同时带有 Code 和 BTF 证据时，即使偏移一致，也不能用这条例外绕过覆盖要求。

局部 LOAD_RESULT 会按位宽和数据依赖找线索，再解释实际根、条件、内存和调用。形状匹配本身不是证据。支持充分时可结束额外路径，其它声明来源仍保留尝试。`LocalSupport` 标记已满足的局部关系，不宣称全域覆盖。未搜索路径不证明不存在。判定布尔结果为假需要非空已闭合域，显式 Returns 保留全返回要求。

访问过一个目标地址不代表抵达该地址的其它状态已经处理。查询的支持策略决定何时证据充分；一个来源即足够的策略不要求穷尽所有可能冲突的路径。实际遇到的失败仍是失败，但局部查询不为发现无关后缀是否出错而继续执行它。

`CodeWitnessSelection` 选择同一观测记录中支持该值的至少一条见证。原始记录保留所有见证。物理重叠保守合组，标签和规则数量不产生独立票数。布尔见证使用 predicateValue，false 不能从无数据或未知推导。

请检查所有验证条件及其原因码，例如 `code.path_unproven`、`code.call_target_unproven`、`code.trap_resume_unproven`、`code.search_not_exhausted`。`EvaluationStop` 保留停止原因。后端/合同失败清除受影响关系候选并报告 FAILED。`StateInvariant` 表达事件域的不变状态检查，不证明循环终止。

生产默认没有语义工作额度，取消和输入校验仍生效。没有额度不保证有限时间或内存内完成。显式诊断模式 `-Dkse.debug.semanticLimits=true` 须在提供者初始化前设置，其超限表示未完成，不是无解。支持范围还受运算语义限制：未支持的条件、稀疏关联或可能溢出的缩放关系保持未知。

当前可保守投影的 ICC_PMR_EL1 读写不提供已知值。写后重读仍未知。它不证明访问许可、中断状态、异常恢复或等待进度。未知条件的有限标量臂只能保留两侧相等的值。相关未知值不能用于编造地址或匹配。

<a id="wire"></a>
## CLI 节点标签与字段

节点使用 `node` 标签，字段按下表编码。表列出规则表达式和关系。完整请求外壳见[CLI指南](../guides/cli_ZH.md)。生成的 `request.schema.json` / `report.schema.json` 来自同一编解码器的注册表。整数 `bits` 用有符号十进制字符串，位宽和枚举使用模型定义的值。

先看[捕获请求](../../samples/code-rules/requests/captured-value.json)。`capture` 是带 `name` 和 `width` 的对象，引用处重复同一声明。`operator` 用 `not_equal` 这样的枚举名。`bits` 和 `byteOffset` 用十进制字符串，`index` 和 `byteSize` 用 JSON 整数。`inputs`、`operands`、`regions`、`spans` 和 `accesses` 都是数组。`offset` 引用使用变量名字符串。

运行 `./gradlew :cli:generateSchemas` 后，在 `cli/build/generated/resources/schema/request.schema.json` 中按 `node` 查找字段类型和必填项。即使 JSON 结构有效，未绑定的捕获引用或错误的位宽仍会被模型拒绝。报告中的节点可能通过 `ref` 引用，读取方法见[第一条规则](../tutorials/first-code-rule_ZH.md)。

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

旧节点形状保留。新版新增标签不代表旧版CLI能读取。请求和报告格式版本没有因此变化，旧程序可能拒绝未知标签。使用能理解全部节点的匹配版本。Java sealed hierarchy 的穷举调用者也需要增加对应分支。诊断和模型构造异常不能当作无匹配。
