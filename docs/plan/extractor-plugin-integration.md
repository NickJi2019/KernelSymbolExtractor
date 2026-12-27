# KSE 的 LS 适配插件接入设计

[当前计划](MASTER-PLAN.md) · [库模块边界](../development/module-boundaries_ZH.md)

2026-12-26。状态为设计草案，只修改文档。宿主 SDK 正在重构，本文记录已查看源码、当前设计及尚缺合同，不声明外部接口已冻结或接入已验证。沿用用户既有不新增独立审查的要求，本轮由作者自检，未启动实现、构建、发布或跨仓修改。

## 名称与归属

| 名称 | 运行和扩展对象 | 本文含义 |
|---|---|---|
| LS 插件 | LS 插件系统 | 使用 LS SDK、Operation、资源服务及发行机制的安装单元 |
| KSE 的 LS 适配插件 | LS 插件系统 | 在 KSE 仓库维护，向 LS 暴露 KSE 提取与可选源码生成能力；仓库归属不改变其插件类型 |
| LLVM LS 插件 | LS 插件系统 | 提供工具链能力，供适配插件通过 LS Operation 调用 |
| KSE 扩展 | KSE 库 | provider、解码后端或规则等库级扩展，各自沿现有扩展接口接入，不拥有 LS 插件生命周期 |

下文“适配插件”和“生成入口”均指 LS 集成层。KSE 扩展可以由普通 JVM／Android 调用者使用，也可以被 LS 适配插件组合使用。当前不把这些扩展统称为已实现统一安装机制的“KSE 插件系统”。源码规则生成的通用逻辑属于 KSE，LS 工具链调用属于适配层。

## 目标与设计决定

在本仓库维护独立提取插件，供多个业务后端通过宿主公开 Operation 使用 KSE。插件负责资源适配与流程组织。业务调用者选择查询、规则和结果用途，KSE 核心继续拥有分析与归并。需要源码辅助生成时，由独立生成入口调用已选择的 LLVM 工具链插件。

插件 SDK、工具链和宿主生命周期只进入适配层。现有 Java API、AST／DSL、Maven 两库以及 CLI 提取路径保持原合同。普通提取无需 LLVM，源码生成是额外能力。CLI 与直接引用库的生成环境另行适配，不把宿主执行方式扩散进核心库。

## 调查基线

本轮查看的是本机现有宿主开发工作树，HEAD 为 `fcf800ff76aa443e01c385a836074d9669bc2f3e`，另有大量未提交修改。以下路径均相对该宿主源码根，指向本轮读取的工作树内容，不能用 HEAD 单独复现。KSE 本轮起点为 `39d3ad87eb721fadbbce1070c585d8986ab6759c`。未复制或修改宿主文件。

| 证据位置 | 观察 | 对接入的影响 |
|---|---|---|
| `plugin-devel/api/.../OperationAnnotations.kt`、`OperationIdentity.kt` | 有 `@Operation`、`Operations.resolve<T>()` 和本地直接调用入口 | 使用具名普通 Operation，按 caller/domain 已选绑定调用 |
| `bundled-plugins/diagnose/.../DiagnoseCallerA.kt`、`DiagnoseVersionOperation.kt` | 实际样例直接标记具体 Operation 类，并通过构造器注入调用 | 不强制作者拆接口与 Contribution，不手写分派器 |
| `plugin-devel/api/.../PluginRuntimeContracts.kt`、`RunResources.kt` | Context 暴露 ResourceLibrary、ArtifactStore、files/storage，存在 snapshot/open/ingest API | 资源与产物适配复用 SDK，具体权限和释放语义仍须跟随 SDK 实现 |
| `bundled-plugins/diagnose/build.gradle.kts` | 已使用 `org.lsposed.lsprivilege.plugin-sdk`，有 DEX bundle、Feature 和 repository 构建 | 沿正常 SDK 发行路径，不采用旧插件 ZIP 协议 |
| `tools/engineering/openspec/changes/felix-connect-plugin-runtime/design.md` | 当前正文已转为精确依赖／类型来源图，移除 Felix/DS 运行时方向，保留 Feature/Repository 描述 | 文档目录名不能代表当前架构，不引入 OSGi 动态运行依赖 |
| `tools/engineering/openspec/changes/plugin-sdk-exact-design/design.md` | 普通 Operation 是本地调用，显式跨进程转发由声明者拥有 | 不把 `resolve` 当远程执行或容器启动 |
| `tools/engineering/openspec/changes/complete-plugin-host-non-ui/design.md` §5 | 规划具名 tool capability、精确工具版本、host/target、argv、工作目录及输入输出身份 | 可作为 LLVM 对接需求依据，尚非可调用 API |
| 对 `plugin-devel`、`shared/src`、`bundled-plugins` 的相关源码搜索 | 未发现 LLVM/Clang 插件实现或 `ToolCapabilityDescriptor`／`ToolBindingStore` 实现 | 本轮不能提供真实 LLVM 方法签名，也不能声称现有模块编译服务已满足生成需求 |

宿主部分旧文件仍有 transport/encoder 结构。最新 local-only 约定优先，KSE 不按这些遗留类型设计透明跨进程调用。SDK 现有发布脚本不证明已有可用外部发行版本，实施时须选择实际发布坐标。

## 模块与发行

| 逻辑部分 | 依赖和责任 |
|---|---|
| 现有 `engine`／`android` | 不依赖插件 SDK、LLVM 插件或业务后端 |
| KSE 的 LS 适配插件 | 本仓库的独立 LS 适配模块，调用 KSE 公共 API，拥有 Operation、输入资源适配与结果交付 |
| 源码生成集成 | LS 适配层的可选入口，组织 KSE 生成逻辑与 LLVM LS 插件的调用 |
| LLVM LS 插件 | 外部维护，拥有编译器安装、版本选择、host 执行能力、进程和编译输出 |
| 外部调用者 | 以版本化合同消费插件，不复制 KSE 源码，不引用本地工程路径 |

安装单元固定为一个 KSE 的 LS 适配插件，包含普通提取与源码生成两个入口。源码生成无需第二个安装操作；LLVM LS 插件仍是外部按需提供的工具链。

分离生成入口的原因是 SDK 会解析构造与签名依赖。普通提取 Operation 的签名、构造器和初始化路径均不得引用 LLVM 实现类型。两个入口不共享一个提前构造 LLVM 的总入口对象。生成入口在调用时通过 SDK 的实际绑定机制取得工具能力；其公共输入输出使用 KSE／适配层模型，LLVM 类型只出现在生成实现内部。按需指依赖解析和实例创建，不指隐式下载或自动安装 LLVM。

同一插件的安装描述必须允许 LLVM 不在基础依赖闭包中；生成调用才要求相应精确绑定。不能仅靠 Kotlin lazy 掩盖宿主安装时的必需依赖。SDK 若暂不支持这个粒度，先交付同一插件的普通提取入口，生成入口明确不可用，等待 SDK 合同补齐；不改成两个插件，也不把 LLVM 变成普通提取的强制依赖。首批不预建统一可选依赖框架。

未来插件发行沿 SDK 的 DEX bundle／Feature／Repository 路径，Android 以 API 31+ 为初始目标。发行产物单独提供，普通 Maven 消费者不会传递引入 SDK 或工具链。包名、工件坐标及最终组合方式在 SDK 发布版本确定后冻结，本轮不修改发布集合。Desktop 插件加载不能由现有 JVM 库可运行推定。

```mermaid
flowchart TD
    C[LS 业务调用者] --> E[LS 适配插件的提取 Operation]
    subgraph P[一个 KSE 的 LS 适配插件]
      E
      G[源码生成 Operation]
    end
    C --> G
    E --> K[KSE 公共 API]
    E --> R[宿主 Resource 与 Artifact 服务]
    G --> T[工具链公开 Operation]
    T --> L[LLVM LS 插件与编译进程]
    G --> A[源码关系到 KSE AST]
    A --> E
    K --> F[完整 FactReport]
    F --> C
    H[宿主精确绑定与类型来源图] -.-> E
    H -.-> G
    H -.-> T
```

## 调用合同与类型身份

拟议的两个业务入口分别表达“执行已给定提取请求”与“根据指定源码上下文生成规则”。名称只用于讨论，不是已存在 SDK 类型。

| 入口 | 输入 | 返回 | LLVM |
|---|---|---|---|
| 普通提取 | 既有请求、显式规则、输入资源绑定 | 完整 FactReport | 不解析、不创建 |
| 源码生成 | 目标事实、源码与构建上下文、已选工具绑定；可选目标二进制用于核对 | 生成的 CodeRuleSet、适用范围、生成依据与诊断 | 调用时按需解析 |

源码生成成功不等于规则已由目标二进制验证。生成返回必须区分生成候选、目标验证结果及无法验证的原因；缺失符号不能被写成验证通过。生成完成后调用者可把规则传给普通提取入口，或保存复用；首批不额外增加第三个“生成并提取”合同。AST／DSL 继续表达规则语义，不携带 LS 资源租约或工具句柄。

普通提取请求包含既有 `AnalysisRequest`、显式 `CodeRuleSet` 以及输入 ID 到宿主资源引用的绑定。调用者不能借输入字符串让插件猜测其他插件私有文件路径。普通本地返回保留完整 `FactReport`，自动输出选择保持默认关闭，不能只返回 winner 或替业务后端写配置。

优先采用本地强类型调用。KSE 模型进入 Operation 参数／返回签名后，其递归类型闭包必须来自同一实际类来源。LS 适配插件与调用者各自私有打包相同 JAR 并不建立共享类型。未来 SDK 的精确图需要为交互类型建立共同 API 节点，caller 通过公开合同工件编译，运行时使用同一来源。私有 SLEIGH 实现和资源留在提取实现侧，不能由任意父加载器兜底。

这不要求现在把 KSE 重新拆成多个 Maven 库。首批可以给现有 KSE 工件确定唯一共享来源，再根据实际 SDK 打包能力决定部署节点。若 SDK 尚无法表达 Java record／sealed DTO 的类型闭包，先记录其真实失败，不自动改成 JSON 或偷偷复制 DTO 绕过。

目前 CLI 的 `RequestCodec`、`ReportWriter` 是包内实现，不能宣称插件已经可以直接复用公开序列化 API。普通本地调用无需序列化。需要保存请求或导出报告时，再从 CLI 提取其既有 codec 到共享应用层模块，保持同一格式，并让 CLI／插件共同调用；不复制第二份 codec，也不把 JSON 变成核心 Java 对象的固有协议。

业务端调用可使用 SDK 的构造注入或 `context.operations.resolve<具体操作类型>()`。发布元数据与创建入口由 SDK 生成，多个兼容实现交给宿主现有绑定机制选择。这里不增加提取器 registry。跨进程需求采用 SDK 的显式容器入口或合同声明者的转发实现，文件路径、资源引用及结果传输随该物理边界具体设计。

## 输入、返回与取消

一次调用按以下顺序组织。

1. 从本次绑定取得资源快照／读者，形成可供 KSE 随机读取的稳定输入。一次取得后不重新按 live 候选选择来源。
2. 插件创建并拥有 KSE 输入适配资源，调用阻塞 Java API。插件 Operation 可按 SDK 采用 suspend 入口，调度适配留在插件层。
3. KSE 返回完整终态报告并结束自己的内部工作。插件收束适配任务，关闭自己创建的通道、映射和临时输入，不关闭借用对象或删除调用者输入。
4. 需要持久化时，先把报告／规则写入宿主 ArtifactStore 并获得提交结果，再交付可长期读取的引用。返回对象不持有已关闭输入句柄。

取消必须传播给正在执行的 KSE 工作或工具链操作，并等待实际使用者结束后释放材料。单纯取消 coroutine 等待不证明 Java 工作线程或编译进程已停止。LLVM 插件拥有其子进程的终结与输出关闭，适配插件的生成入口在该确认之后释放输入租约和中间产物。实际取消接线须待 SDK／工具链终态合同确定，不新增 Future 或轮询到核心 Java API。

| 情况 | 返回含义 |
|---|---|
| 找不到提取插件或绑定冲突 | 宿主现有具名不可用结果，未进入 KSE |
| 工具链缺失、不兼容或多候选未选定 | 仅源码生成入口不可用，普通提取入口仍可用 |
| LLVM 非零退出或输出不完整 | 生成失败及工具诊断，不把部分输出当成已生成规则 |
| KSE 有冲突、缺值或分析不完整 | Operation 可以完成并携带原始 FactReport，调用完成不代表字段可用 |
| 取消、输入读取失败或适配层异常 | 沿 SDK 对应终态交付，保留实际副作用状态 |
| 报告已生成但 Artifact 写入失败 | 区分分析结果与交付失败，不回报“已保存”，不重复执行提取 |

## LLVM 插件需要提供什么

以下是待对接的能力需求，不是本仓库替工具链插件定义的冻结 API。

| 能力 | 需要确认的内容 |
|---|---|
| 工具身份和选择 | 编译器、版本、资源目录、执行 host、输出 target；Android 可执行性不能由目标为 ARM64 推定 |
| 编译上下文 | argv、工作目录、头文件与生成文件、宏、配置、逐文件命令，按需含链接／LTO 信息 |
| 输入与输出 | 源码树和编译材料如何被执行方访问，如何交付 AST／IR／诊断／目标文件及其身份 |
| 执行与终态 | 原始退出事实、取消、进程退出确认、输出关闭和材料释放顺序 |
| 原始与参考构建 | 原工具链记录和新执行生成的参考产物分别标明，不把参考编译当目标镜像的构建证明 |

先复用工具执行能力。若已有操作只接受“构建内核模块”，需要由工具链 owner 扩展通用编译／前端任务能力，或提供明确的源码分析操作。KSE 不硬编码工具安装路径，也不向宿主索取一个隐式全局 shell。具体类型和操作 ID 等待实际 LLVM 设计提供。

Clang AST 的输出能辅助规则生成，尚不证明已具备字段关系切片、调用者选择及机器码观测点对应。生成器仍由 KSE 拥有这些算法。首批仅使用既有 PRIO、PID/TGID，生成规则不会自动加入 builtin。

## 参考机制与取舍

| 参考 | 复用及适配 | 本设计回看 |
|---|---|---|
| 宿主当前具体 Operation 样例和精确类型图设计 | 普通类型调用、生成创建入口、caller/domain 选择、共享签名闭包 | 避免额外 RPC／registry，SDK 施工点显式保留，不能照抄旧 dispatcher 或旧 ZIP 示例 |
| [JVM 类型身份规则](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-5.html)及[OSGi 模块规范](https://docs.osgi.org/specification/osgi.core/8.0.0/framework.module.html) | 相同类名与相同 bytes 不足以代替实际共享类来源；发行描述与运行路由分开 | 只借鉴类型来源和组件分发，当前宿主不恢复 OSGi／Felix 运行时 |
| [Gradle Toolchains](https://docs.gradle.org/current/userguide/toolchains.html) | 工具选择、具体工具实例与使用任务分开 | 借鉴工具身份与任务使用边界，不引入 Gradle 到 Android 运行时，不假定 Java toolchain 能提供 Clang |
| [Clang LibTooling](https://clang.llvm.org/docs/LibTooling.html) | 用实际编译上下文解析 C 语义 | 复用成熟前端，执行适配归 LLVM 插件，源码到 KSE 规则的降低归生成器 |

上述复用不增加本轮依赖。对比后的关键取舍是保留一个提取适配层、把 LLVM 可选依赖隔离到生成入口、让交互类型和物理资源各有明确来源。没有新通用插件框架或编译器封装层的需求证据。

## 分批范围与待对接项

首批实施只需普通提取 Operation、资源适配和 SDK 打包，以已有 PRIO、PID/TGID 请求为消费路径。之后再接源码生成与 LLVM。首批可独立完成，不以完整 LLVM 插件落地为前提。

实施前需确认的施工接口包括 SDK 的外部发布版本和插件构建入口、当前精确图对 KSE 签名闭包与 SLA 资源的处理、Resource／Artifact 的稳定读取和释放行为。生成批另需实际 LLVM 合同、执行平台能力及取消终态。这些缺项不阻止本设计记录，也不等同于宿主功能已经失败。

未来只核对相关行为：正常提取与缺符号／冲突报告、没有 LLVM 时普通提取可调用、工具缺失／非零退出／取消、跨插件类型身份以及 Android SLA 资源装载。最终结果以真正调用和产物事实为准，本轮均未运行。不新增独立 CI 流程，不测试无关 provider。

本轮改动仅本页及 MASTER-PLAN 入口。未来拟修改范围是独立插件模块、按需共享的应用层 codec 和其必要构建接线。LS 业务后端、LLVM 实现、核心 Java API 以及当前发布配置不在本轮修改范围。SDK 更新后按以上具名接口重新核对，无需随宿主每项内部重构重写整体设计。
