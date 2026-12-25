# macOS 本地 lifter 功能比较

日期：2026-12-23。当前比较 SLEIGH/pypcode、VEX/PyVEX 与 Remill 对现有
ARM64 规则向量的实际表示。只评估 macOS 本地功能，不改生产后端；Android/JVM
Java→JNI 探针已暂停。**逐指令 lift 成功不等于十五项规则提取成功。**

## 输入与已执行范围

输入复用现有 [规则协调测试](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/provider/code/CodeMemberRelationCoordinatorTest.kt)、
[PRIO 测试](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/provider/code/CodePrioRecipeTest.kt)、
[REAL_CRED 测试](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/provider/code/CodeRealCredRecipeTest.kt)和
[PI_TOP_TASK 测试](../../engine/src/test/kotlin/io/github/nickji2019/kernelsymbolextractor/internal/provider/code/CodePiTopTaskRecipeTest.kt)的机器字，
保留相同 little-endian bytes 与 PC。十五个规则向量组覆盖十五项成员：PID/TGID 共用一组，
CRED 分为 commit/prepare 两组；另有十个 load/store/CAS 机制对照组。
合计 25 组、73 次机器字输入，包含重复指令，不是 73 种不同指令。

| 候选 | 本地固定环境与调用 | 已完成结果 | 不能据此声称 |
|---|---|---|---|
| SLEIGH/pypcode | pypcode 4.1.0，Python 3.14.11，macOS arm64；`AARCH64:LE:64:v8A`；每字调用 disassemble/translate | 25/25 组、73/73 次产生反汇编及一个 IMARK 来源 | 指令解释执行正确、完整内存模型、十五规则已实现或平台集成 |
| VEX/PyVEX | pyvex/archinfo 10.0.9，同一 Python/主机；每字 `pyvex.lift(..., max_inst=1)` | 同输入 25/25 组、73/73 次各消费 4 bytes/1 instruction，未见 NoDecode | 消费了指令便完整保留其语义；十五规则已提取 |
| Remill | v6.0.1（`0e324aee8c67a63ec759ef379dcfafa0b3cb1448`）、LLVM 23.1.8、实际选中的 XED 2025.06.08，macOS arm64 | 未产出 CLI；同组向量语义测试 NOT_RUN | 本次工具链未构建完成，不表示 Remill 的指令语义较差或 macOS 普遍不可用 |

Remill 最终重试使用未修改的 v6.0.1 源码，并显式修正 `XED_DIR` 指向 2025.06.08；
此前缓存仍指向旧 XED 导致的枚举报错已消失，不能归因于新 XED 不兼容。最终阻点是
`lib/BC/Util.cpp:1939,2122` 引用本机 LLVM 23 不提供的 `convert_from_fp16`／
`convert_to_fp16` intrinsic。保留了构建日志，未继续修改源码移植；没有 CLI，因而不评价
其 SP_EL0、原子、位宽或十五项规则的语义覆盖。较早 v5.0.5 尝试只保留为历史。

本轮未构造 KSE 规则执行器、跨指令 SSA、CFG 或解释器，也未运行真实 kernel 输入。
没有据此计算十五项规则的成功率。未做速度、内存或包体积基准。

## 同一组指令的实测差异

| 检查点 | SLEIGH/pypcode 实际输出 | VEX/PyVEX 实际输出 |
|---|---|---|
| 32 位 load/sub、64 位符号扩展 | PRIO 有 LOAD32、显式 zext、SUB32；PID/TGID 有 zext/sext、左移 32 和 OR | 对应 LDle:I32、32Uto64/Sub32、32Sto64 与位运算 |
| `MRS SP_EL0` | 显式 `x8 = sp_el0` 或 `x20 = sp_el0` | 六个输入实例均只有 IMark/NEXT，无目标寄存器写入、sysreg read 或 helper |
| flags/条件分支 | NORMAL_PRIO 显式计算条件 flags，B.EQ 使用 ZR，目标为机器 PC | 保存 lazy `cc_op/cc_dep*`，分支调用 `arm64g_calculate_condition`；需要消费其 helper 语义 |
| LDAR 与普通 LDR | 值效果均为 LOAD；未见 acquire 元数据 | LDAR 的 LOAD 后有 `MBusEvent-Imbe_Fence` |
| STLR 与普通 STR | 值效果均为 STORE；未见 release 元数据 | STLR 的 STORE 前有 fence |
| LDXR | 对本组输出普通 LOAD，未见建立 reservation | `LDle-Linked`，区别于普通 load |
| STXR | 条件 STORE、`ExclusiveMonitorPass`/`ExclusiveMonitorsStatus` userops 和 status zext；userops 未被解释 | `STle-Cond` 返回成功位，经扩展/XOR 1 写 X11，显式保留条件存储及状态 |
| CAS/CASA/CASL/CASAL | 四种 W-register 形式的 raw pcode 相同；LOAD、内部条件分支、STORE、旧值写 W1 | 都用 CASle；CASA 在 CAS 前、CASL 在 CAS 后、CASAL 前后有 fence，CAS 无 fence |
| CAS 的 W1 输出 | raw 输出写 W1，未见显式 X1 zext | 32Uto64 后写 X1 |
| CALL/RET | CALL 目标、LR 更新、RETURN 控制目标可见 | Ijk_Call/Ret 与 guest-state 更新可见 |

这些是表示差异，未验证全部 ARM 并发/内存序模型。SLEIGH 的 W1 观察未经过解释执行，
不称 CPU 行为错误。STXR userop 的参数 `0x10` 也不能直接当实际 STORE 的访问宽度；
宽度应读 value varnode，userop 参数语义保持未解释。

VEX 的 SP_EL0 结果另用 `opt_level=0` 复查，仍然没有这些效果；支持的 MIDR_EL1
对照词在两个优化级别均有 dirty helper 和目标寄存器赋值。固定包的 ARM64 MRS 分支
有若干命名寄存器处理，未见 SP_EL0 case。这不是本次默认优化删掉了一个有效赋值。
它影响现有 **PID、TGID、cred、seccomp、comm、atomic_flags** 六项规则的 current 来源；
不能由“25 组可消费”掩盖。

## 十五项语义需求及仍需 KSE 做的分析

下表描述所需关系，不表示这些关系已经由实验执行。普通 IR 运算可见之后，
仍需要 KSE 连接作用域、值版本、路径和证据。

| 成员 | 所需值/控制关系 | 侧事实或上层责任 |
|---|---|---|
| prio | entry 地址＋d 的 load32，减立即数，流向返回 | ABI 参数/返回、def-use、正常返回覆盖 |
| seccomp | SP_EL0 root 的 load32 与返回 | current 来源；mode 零子位移的领域声明 |
| real_cred | entry＋d、LDAR64、copy、return64 | acquire 侧事实及返回 lineage |
| cred | commit load/STLR 与 prepare load 的 d 相同 | release、跨函数 join、独立物理站点；两个 root 不等于同一运行时实例 |
| normal_prio | 两处 load32、比较、条件支路跳过 store，另一支将 baseline 值写到 peer | flags 版本、branch polarity、路径兼容、同 root 不同 d |
| pi_blocked_on | ENTRY_X1 值写入 ENTRY_X2＋d | 输入值版本、call/clobber、局部 store 约束 |
| pi_top_task | 同 root/d 的 load/store，store 值来自 ENTRY_X1 | donor 来源、局部读写站点约束 |
| sched_task_group | 未调整 entry root 上的 store64 | root 与所量化写集合，未知影响范围 |
| pi_lock | entry＋d 的 CASA32，旧值/条件写 | 原子机制、acquire、地址 producer；内部微分支不等于机器 CFG 分支 |
| comm | SP_EL0＋d，经可穿透 copy 到绑定 call 的 X1 | 目标符号、ABI 参数、调用前缀 |
| pi_waiters | entry＋d 到 rb_erase 的 X1 | 符号绑定、前缀、原始 ADD 形状（若配方保留该限制） |
| pid | sext(low32) OR (zext(high32) << 32)，非零 root 支返回；零支返回已知常量 | 不可无条件替换为 concat；guard/return 对应、peer 独立性 |
| tgid | 同一 packed-return 关系，取 shifted/zero-extended 源的 d | 不混绑 own/peer d；同一函数路径的来源 |
| tasks | 两个 pointer load，再作 next.prev/prev.next 两次间接 store | 同路径、store 顺序、alias/未知写、来源与物理独立性 |
| atomic_flags | parent bit0 guard；child＋d 的 LDXR→OR1→STXR，status 非零回 fresh load | reservation/同 attempt/地址/status；SCC 与循环覆盖，不保证运行时终止或成功 |

PID/TGID 向量的常量支实际是 `MOVN #21`，即 -22，不是固定 -1。该常量与条件应由
具体配方/输入绑定，不可凭示例替换。所有输出 d 仍来自指令地址关系，不硬填字段偏移。

以下四项对三种候选使用同一评价尺度，不能算成某一 raw lifter 的失败：

1. 按每次定义构造寄存器、flags、临时存储的值版本；raw 单字输出不等于跨指令 SSA。
2. 建立机器 CFG、同路径/顺序/循环关系，区分 CAS/STXR 内部 IR 分支与真实机器目标。
3. 做 ABI、函数/符号绑定、别名、跨函数 join、量词局部覆盖，以及 Unknown 与多候选报告。
4. 保留原机器来源。一条指令的多个 IR op 只能算同一个物理站点，不能凑成多份独立证据。

报告/DTO 不需要重跑这些求解过程；实验也没有引入 proof replay、hash 或平行报告体系。

## 当前采用判断

SLEIGH 能为现有普通值流提供候选底座，但不能单靠 raw pcode 满足全部 atomic/order
义务；必须保留源指令/机制信息并核对相应侧事实。VEX 在本组原子机制上提供更多显式
IR，但 SP_EL0 缺失直接阻断这六项规则的 current 来源，不能原样替换现有分析底座。
Remill 在本机固定工具链上未完成构建，语义比较保持 NOT_RUN，不能按未运行项目给功能低分。

功能层面的下一候选建议是继续用 SLEIGH 验证最小的 KSE 语义适配与规则关系：它在本组保留
关键 current 来源和普通值流，但须补清原子/order 与寄存器别名的边界。VEX 若继续候选，
先处理 SP_EL0 效果和 condition helper，并核清固定包的许可材料；这不是法律结论。
本轮没有选定生产依赖、实施十五项规则或宣布平台支持，不把“可 lift”写成“无需分析层”。

## 原始材料与本机复跑入口

共同目录为本机 `~/.codex/builds/KernelSymbolExtractor/evidence/sleigh-feasibility-20261223/`。
它在 repository 外，不是生产构建或新的发布模块。

| 相对共同目录的路径 | 内容 |
|---|---|
| `pypcode-local/lift_matrix.py` | 原始输入/逐字 disassemble/translate；对应 venv 的 Python 运行 |
| `pypcode-local/results/matrix.json`, `matrix.txt` | 25 组机器字、PC、反汇编与逐指令 pcode |
| `pypcode-local/manifest.md` | 固定包、下载物、版本/语言文件对应关系及范围 |
| `vex-local/lift_matrix.py` | 读取上述 JSON 的完全相同 cases；对应 venv 的 Python 运行 |
| `vex-local/results/matrix.json`, `matrix.txt` | 逐字 IRSB、消费长度、instruction count 与 jumpkind |
| `vex-local/probe_sysreg_opt_levels.py` | SP_EL0 两词与 MIDR_EL1 对照；默认/零优化级别 |
| `vex-local/results/sysreg-opt-levels.json`, `.txt` | sysreg 复查原始输出 |
| `vex-local/manifest.md` | 固定包、来源和功能观察；固定包许可材料的不一致仅作记录，未作法律结论 |
| `remill-local/result.md` | v5 历史、固定 v6.0.1 重试、工具链与实际执行命令；最终语义 NOT_RUN |
| `remill-local/build-v6-xed2025.log` | 显式修正 XED 后的最终 intrinsic 编译阻点 |
| `remill-local/build-v6.0.1/CMakeCache.txt` | 实际 LLVM/XED 选择，避免把旧缓存错误归因到新依赖 |

pypcode 的两个 AArch64 language 文件与官方 Ghidra 12.2 指定提交一致，不据此宣称其
整个 vendored core 的 revision 相同。PyVEX 以实际 10.0.9 包内的 LibVEX 为准，
不套用 master 版本或其它 release 的结论。Remill 的最终结果仅为本机工具链阻点与未执行边界；未来其它版本/工具链需另给实际结果。
