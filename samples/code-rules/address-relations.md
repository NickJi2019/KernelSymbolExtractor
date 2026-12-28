# 地址、条件与事件关系

这些是未发布的通用 AST 扩展。规则仍由 caller 提供，builtin 为空。完整 Java 样例为 [AddressTaskRules.java](java/example/AddressTaskRules.java)；基础三条和下述数组来源只在研究记录中的 Sony Android 5.10 ARM64 输入验证，不保证跨版本适用。

## Kotlin

导入 `api.code.*`、`api.code.dsl.*` 和 `CodeRoot.SystemRegister.SP_EL0`。以下声明与 Java 样例的 AST 等价性由现有 SLEIGH DSL 测试覆盖：

```kotlin
val rules = codeRules {
    val comm = offset("comm")
    val normal = offset("normal_prio")
    val tasks = offset("tasks")

    memberOffset("task_struct", "comm", comm, inFunction("bpf_get_current_comm") {
        val current = systemRegister(SP_EL0)
        underGuard(current, RulePattern.Guard.ROOT_NONZERO)
        callArguments("strncpy",
            0 to rootValue(argument(0)),
            1 to addressOf(current + comm),
            2 to (rootValue(argument(1)) and bits64(0xffffffffL)))
    })

    memberOffset("task_struct", "normal_prio", normal, inFunction("queue_me") {
        val priority = read32(systemRegister(SP_EL0) + normal)
        store(rootValue(argument(0)), select(
            compare(CodeCondition.Operator.SIGNED_LESS, priority, u32(100)),
            priority, u32(100)))
    })

    memberOffset("task_struct", "tasks", tasks, inFunction("show_state_filter") {
        val initial = globalAddress("init_task")
        compareAt(compare(CodeCondition.Operator.EQUAL,
            read64(initial + tasks) - tasks, rootValue(initial)))
    })
}
```

## Java

Java 使用相同节点和验证，不经过 Kotlin receiver。例如 normal_prio，简写方法来自 `CodePatterns` 的静态导入：

```java
var offset = CodePatterns.offset("normal_prio");
var priority = read32(addressOf(CodeRoot.SystemRegister.SP_EL0, offset));
var relation = store(scope("queue_me"), rootValue(argument(0)),
    select(compare(CodeCondition.Operator.SIGNED_LESS, priority, u32(100)),
        priority, u32(100)));
var rule = CodeRules.memberOffset("task_struct", "normal_prio", offset, relation);
```

`100` 是优先级关系中的常数；成员偏移仍是变量，没有填入 Sony 的答案。

## 对应语义

| 写法 | AST／含义 |
|---|---|
| `rootValue(root)` | RootValue，根本身的值／地址 |
| `addressOf(current + comm)` | Add(RootValue(current), OffsetValue(comm))；不读取内容 |
| `read32(current + normal)` | Read(U32, Add(...))；显式根、32位读取 |
| `read64(pointer + next)` | 在已读取的指针上继续求未知位移 |
| `compare(SIGNED_LESS, a, b)` | CodeCondition；有符号比较由操作符表达 |
| `select(condition, a, b)` | Select；两个结果宽度相同 |
| `store(address, value)` | 同一写入的目的地址和值，宽度必须匹配 |
| `callArguments(...)` | 全部参数来自同一次调用，位置唯一 |
| `compareAt(condition)` | 观察比较操作，不断言比较结果为真 |
| `underGuard(root, ROOT_NONZERO)` | 只在这个入口条件域内给结论 |

旧 `load32(task + offset)` 仍构造依赖 enclosing relation root 的 Load，旧 Java 方法与请求继续可用。新 `read32`／`read64` 将根直接放入表达式，适合多个对象及嵌套关系。没有 enclosing root 的 Store、CallArguments、CompareAt 拒绝混入旧 Load，以免含义不明确。

Read 匹配实际捕获的读取值。同一事件中重复使用相同 Read 子表达式，必须对应同一个读取身份，不能重新读取指针后拼成同一个已捕获对象。非栈写入不会使旧内存内容被复用为后来读取的值，也不据此声称相关内存未改变。

SLEIGH 内部的条件跳过单条 COPY 被归一为 Select，其它未支持微控制流保持 unknown。有符号条件保留减法溢出关系，不能把 LT 换成 unsigned less，或忽略 N/V 的关联。这里支持可解释的形式，不是通用路径求解器。

Guarded 只限定单 scope 的入口参数／SP_EL0 零或非零条件。它不跨多个函数复用参数身份，不把条件外行为标为通过。未知调用、未支持效果、超限和无法关闭的路径仍会使报告不可用。

完整请求、终态和剩余规则缺口见 [Sony研究入口](../../docs/analysis/kernel-5.10-rules/README.md)。当前没有宣称全部运行时 alternatives、原子语义或设备行为通过。


## 实际值捕获与条件域

```kotlin
val rules = codeRules {
    val realCred = offset("real_cred")
    memberOffset("task_struct", "real_cred", realCred, inFunction("get_task_cred") {
        captureValue("credential", RulePattern.UseKind.LOAD_RESULT,
            read64(argument(0) + realCred)) { credential ->
            underCondition(compare(CodeCondition.Operator.NOT_EQUAL, credential, bits64(0)))
            valueAt(RulePattern.UseKind.LOAD_RESULT, read32(credential))
        }
    })
}
```

对应Java节点为 `captureValue(scope, capture("credential", ScalarWidth.U64), kind, expected, condition, child)`；condition及child通过 `capturedValue(capture)` 引用同一值。完整Java写法见[规则指南](../../docs/guides/code-rules.md#capture-an-actual-value-and-continue)。两种语言的AST等价性已有SLEIGH DSL测试。

捕获来自真实事件，先绑定未知偏移，再约束读出的指针非空，沿原执行状态完成当前指令后继续usage读取。它不是入口task非空，也不是重新读一次同址内存。条件不得新增Read，只能引用已绑定值、入口根、常数与已求offset。child限同scope叶关系或嵌套capture/guard，不能把独立All/Any当时序。空域不会给可用结果；域外通过ConditionDomainExcluded记录，原无条件来源仍保持未闭合。Sony请求13条原指令求得1912，不将此数字写入规则。

### 调度入口的嵌套捕获

`AddressTaskRules.piBlockedSchedule()`给出完整Java样例。Kotlin等价写法如下；所有成员偏移均为变量，`0x30`是两个worker标志的掩码。

```kotlin
val rules = codeRules {
    val blocked = offset("pi_blocked_on")
    val stateOffset = offset("task_state")
    val flagsOffset = offset("task_flags")
    memberOffset("task_struct", "pi_blocked_on", blocked, inFunction("schedule.cfi_jt") {
        val current = systemRegister(SP_EL0)
        captureValue("state", RulePattern.UseKind.LOAD_RESULT, read64(current + stateOffset)) { state ->
            underCondition(compare(CodeCondition.Operator.NOT_EQUAL, state, bits64(0)))
            captureValue("flags", RulePattern.UseKind.LOAD_RESULT, read32(current + flagsOffset)) { flags ->
                underCondition(compare(CodeCondition.Operator.EQUAL, flags and u32(0x30), u32(0)))
                compareAt(compare(CodeCondition.Operator.EQUAL, read64(current + blocked), bits64(0)))
            }
        }
    })
}
```

执行器从实际CFI跳表入口跟随直接B到body，不需要新增符号或通用“去掉.cfi_jt”规则。Sony该来源15条指令求得2200，边界是捕获条件域中的首次比较，后续调度／返回和worker调用不在此结论内。

## 原子输入事件与陷阱前终点

`AtomicAccess`观察每条前缀上的第一个原子写尝试，不承诺修改成功、锁已获取、内存序或函数返回。CAS有两个操作数（expected/update），独占写有一个写入值，SET/CLEAR有一个掩码。已知操作种类或值不匹配即结束该前缀；不跳过它寻找后续写。需要跨越原子写时，已知同址同宽LDXR/STXR配对分出成功0和失败1；中间普通store会使监视状态未知。CAS/SET/CLEAR返回fresh旧值，后续读不复用写入常量。缺失监视器证明、尚未建立完整状态不变式的重试循环和未知调用仍报告未闭合；这些能力不承诺锁已获取。

Java（沿用`CodePatterns`静态导入）：

```java
var lock = offset("lock");
var attempt = atomicAccess(scope("lock_attempt"),
        RulePattern.AtomicKind.COMPARE_EXCHANGE,
        addressOf(argument(0), lock), u32(0), u32(1));
```

Kotlin使用相同模型：

```kotlin
val rules = codeRules {
    val lock = offset("lock")
    memberOffset("task_struct", "pi_lock", lock, inFunction("lock_attempt") {
        atomicAccess(RulePattern.AtomicKind.COMPARE_EXCHANGE,
            addressOf(argument(0) + lock), u32(0), u32(1))
    })
}
```

只求首次独占读地址时，可使用`valueAt(..., EXCLUSIVE_LOAD_RESULT, read32(addressOf(...)))`。普通LOAD_RESULT不冒充exclusive read，普通Store也不会命中STXR。Sony的pi_lock短关系使用这个读终点；较长写尝试仍有竞争slowpath未关闭。

real_cred的短关系使用现有`compareAt(scope("get_task_cred"), compare(EQUAL, read64(addressOf(argument(0), d)), bits64(0)))`。它证明读取后的判空用途，终点在陷阱之前；旧usage读取关系继续保留`code.trap_resume_unproven`。不能把BRK或BUG表标记当成无条件终止，也不凭更短关系改写旧报告。

pi_top_task使用同一通用比较节点，旧donor和新donor参数具有不同角色：

```java
var donor = offset("donor");
var relation = compareAt(scope("rt_mutex_setprio"), compare(EQUAL,
        read64(addressOf(argument(0), donor)), rootValue(argument(1))));
```

Sony原始静态前缀在首次比较处闭合；static-key启用hook的运行视图另有义务，不包含在这个结果中。


## 捕获原子结果后继续

Java复用原来的输入事件，结果单独绑定：

```java
var status = capture("status", ScalarWidth.U32);
var relation = captureAtomicResult(status,
    atomicAccess(scope("lock_attempt"), RulePattern.AtomicKind.EXCLUSIVE_STORE,
        addressOf(argument(0), lock), bits64(1)),
    compare(CodeCondition.Operator.EQUAL, capturedValue(status), u32(0)),
    returnsAll(scope("lock_attempt"), argument(0), zeroExtend64(capturedValue(status))));
```

Kotlin在同一function中写为：

```kotlin
captureAtomicResult("status", RulePattern.AtomicKind.EXCLUSIVE_STORE,
    addressOf(argument(0) + lock), bits64(1)) { status ->
    underCondition(compare(CodeCondition.Operator.EQUAL, status, u32(0)))
    returnsAll(argument(0), zeroExtend64(status))
}
```

这要求实际LDXR/STXR配对和产生的状态，不能让未知monitor凭空成功；选择status=1会进入失败分支。CAS的capture是旧内存值，不是0/1状态或拟写入值。Sony完整规则见[PI阻塞用途](../../docs/analysis/kernel-5.10-rules/request-pi-blocked-atomic-result.json)及[PI树根检查](../../docs/analysis/kernel-5.10-rules/request-pi-waiters-chain.json)。两者明确保留条件域，原无条件请求不被替换。

LSE路径应单独捕获CAS旧值：`atomicAccess(scope, COMPARE_EXCHANGE, address, u32(0), u32(1))`，再声明旧值等于零并续行。它不需要也不应伪造一次LDXR或STXR状态。完整可执行请求见[pi_blocked_on LSE](../../docs/analysis/kernel-5.10-rules/request-pi-blocked-lse.json)与[pi_waiters LSE](../../docs/analysis/kernel-5.10-rules/request-pi-waiters-lse.json)。两者用现有Java/Kotlin DSL对应的同一AST表示；仅在所记录的派生静态视图及条件域验证，同一host的LL/SC与LSE不能各算独立一票。

## task-group的按CPU索引来源

Java入口是`AddressTaskRules.taskGroupArray()`。Kotlin等价写法由SLEIGH DSL测试核对：

```kotlin
val rules = codeRules {
    val group = offset("sched_task_group")
    val cfs = offset("group_cfs_rq")
    val cpu = offset("task_cpu")
    memberOffset("task_struct", "sched_task_group", group,
        inFunction("task_change_group_fair") {
            underGuard(argument(1), RulePattern.Guard.ROOT_ZERO)
            val taskGroup = read64(argument(0) + group)
            val array = read64(taskGroup + cfs)
            val index = zeroExtend64(read32(argument(0) + cpu)) shl 3
            valueAt(RulePattern.UseKind.LOAD_RESULT, read64(array + index))
        })
}
```

这表达TASK_SET_GROUP（完整X1=0）入口的首次`tg->cfs_rq[task_cpu(p)]`读取。三个offset都是未知量；左移3来自ARM64指针槽宽度，不是布局答案。`Read(Add(Read(Add(Read(...), offset)), ShiftLeft(ZeroExtend(Read32(...)), 3)))`保留同一task根、指针链、索引来源和步长；错误task根或字节步长不能匹配。此局部来源不证明后面的helper、返回、锁成功或全部type输入；旧sched_cgroup_fork来源独立保留。
