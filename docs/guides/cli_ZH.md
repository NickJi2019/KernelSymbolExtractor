# KSE 命令行工具

[English](cli.md) · **简体中文** · [文档首页](../README_ZH.md) · [v1.1.0](https://github.com/NickJi2019/KernelSymbolExtractor/releases/tag/v1.1.0)

按运行平台下载一个 ZIP，解压后保留完整目录。两种启动脚本接受同一份请求，输出格式也相同。

| 运行平台 | 下载 | 环境要求 |
|---|---|---|
| macOS · Linux · Windows | [kse-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-1.1.0.zip) | Java 17+ |
| Android shell | [kse-android-1.1.0.zip](https://github.com/NickJi2019/KernelSymbolExtractor/releases/download/v1.1.0/kse-android-1.1.0.zip) | Android 12+ (API 31+) · ADB |

[示例](#第一次查询) · [JVM](#jvm) · [Android](#android) · [结果](#读取报告) · [退出码](#文件失败与限制)

## 第一次查询

在空目录中创建 `System.map`，写入以下一行。这个测试文件只包含一个符号，地址为 `0x1020`。

```text
0000000000001020 T demo_symbol
```

在同一目录中保存以下内容为 `request.json`。来源 ID `symbols` 对应命令中的 `--input symbols=System.map`，文件路径由命令行指定。

```json
{
  "format": "kse.request",
  "revision": 1,
  "sources": [{"id": "symbols", "kind": "system_map"}],
  "queries": [{
    "id": "demo",
    "kind": "symbol_lookup",
    "symbolName": "demo_symbol",
    "addressSpace": "static_virtual"
  }]
}
```

将 ZIP 放在这两个文件旁边，按运行平台选择下面一组命令。重复运行时请更换输出文件名，KSE 不会覆盖已有报告。

## JVM

**macOS · Linux**

```sh
unzip kse-1.1.0.zip
./kse-1.1.0/bin/kse extract --request request.json \
  --input symbols=System.map --output report.json
```

**Windows PowerShell**

```powershell
Expand-Archive .\kse-1.1.0.zip -DestinationPath .
.\kse-1.1.0\bin\kse.bat extract --request request.json --input symbols=System.map --output report.json
```

## Android

在已连接 ADB 的电脑上用 POSIX shell 执行以下命令。启动脚本使用系统的 `app_process`，设备上无需安装 APK 或额外的 Java 运行时。

如果 `adb devices` 列出多台设备，先用 `export ANDROID_SERIAL=emulator-5554` 选择目标，将示例序列号换成实际值。

```sh
unzip kse-android-1.1.0.zip
dir=$(adb shell mktemp -d /data/local/tmp/kse.XXXXXX) || exit 1
adb push kse-android-1.1.0 request.json System.map "$dir/"
adb shell chmod 755 "$dir/kse-android-1.1.0/bin/kse"
adb shell "$dir/kse-android-1.1.0/bin/kse" extract \
  --request "$dir/request.json" --input symbols="$dir/System.map" \
  --output "$dir/report.json"
adb pull "$dir/report.json" android-report.json
```

进程沿用当前 shell 用户的权限。输入快照目录依次取 `KSE_TMPDIR`、`TMPDIR` 或默认值 `/data/local/tmp`，目录必须存在且可写。低于 API 31 时返回退出码 2。

## 读取报告

预期退出码为 `0`，报告包含 `"terminal": "completed"`。本例的地址是十进制字符串 `"4128"`，即 `0x1020`。安装了 [jq](https://jqlang.org/) 时，可沿第一项输出的引用读取选中值。Android 示例请将最后一行文件名换为 `android-report.json`。

```sh
jq -r '
  (.nodes | INDEX(.id)) as $nodes
  | $nodes[.outputs[0].ref]
  | select(.outputUsable)
  | $nodes[.selectedCandidate.ref]
  | $nodes[.value.ref].value
' report.json
```

请求执行完成后，个别查询仍可能缺值或有冲突。请逐项检查 `outputUsable`。如需将 JSON 写入标准输出，使用 `--output -`。

### 报告字段速查

| 字段 | 读取方式 |
|---|---|
| `request` | 核对本次请求和查询顺序。 |
| `outputs` | 每项对应一条查询。沿 `selectedCandidate` 读取选中值，沿 `rawResult` 查看原始分歧。 |
| `nodes` | 用 `ref` 匹配节点的 `id`。编号只在当前报告内有效，不能据此判断两个来源属于同一内核。 |
| `report` | 查看候选、证据、恢复情况和各次尝试。 |
| `preparation` | 查看输入准备与转换过程。 |

64 位地址、偏移和有符号整数写成十进制字符串，字节使用 Base64。布尔值 `false` 是有效结果。CLI 可导出报告，不能重新导入报告做合并。

## 请求选项

默认在内核镜像范围查询，使用所有适用的提供者，要求一个独立证据类别。显式指定 `providers` 时列表不能为空。

| 输入或能力 | 请求字段 |
|---|---|
| 原始 BTF 或 sysfs BTF | 必填 `target`，取 `aarch64_le` 或 `aarch64_be`。 |
| 保存的 kallsyms | 必填 `addressSpace`。 |
| Image 或 boot 中的初始化对象 | 用十进制字符串设置 `textImageOffset`。 |
| Code | 用 `codeRules.rules` 传入规则。1.1.0 的内置集合为空，打开 `includeBuiltins` 也不会添加规则。 |

查看[输入格式与限制](../reference/inputs_ZH.md)和[规则示例](../../samples/code-rules/README.md)。示例仅针对 Android 5.10 ARM64，尚未广泛验证。

设备树 query 的 `view` 引用顶层 `views` 中的 ID。例如：

```json
{
  "views": [
    {"id": "active", "kind": "overlay",
     "baseChild": {"source": "base", "childIndex": 1},
     "overlays": [{"source": "overlays", "childIndex": 0}]}
  ]
}
```

这是请求片段；`base`、`overlays` 仍须在 sources 中声明。顺序是 overlay 应用顺序。ELF child 使用 `source`、`elfOffset`、`elfTotalSize`，后两项为十进制字符串；不能与 `childIndex` 混用。缺失 child 不会改选第一项。

自定义规则使用 `codeRules.rules`；冻结后的 AST 使用 `node` 标签，例如 `pattern.exists`、`pattern.returns`、`expression.load`。offset 变量按名字引用，整数常量的 `bits` 为有符号 64 位十进制字符串。Java/Kotlin DSL 的 lambda 不进入文档；它们仍只是[同一 AST 的编写入口](code-rules_ZH.md)。生成的 `request.schema.json`、`report.schema.json` 位于 CLI JAR 根目录，构建时也在 `cli/build/generated/resources/schema/`；引用、预算及语义由 codec 和 Java 构造器继续校验。

## 默认关闭的自动选值

<details>
<summary>Java 中的等价调用</summary>

```java
var raw = report.result(query);            // 原始结果，语义不变
var normal = report.output(query);         // 等价于 output(query, false)
var chosen = report.output(query, true);   // 显式启用
if (chosen.outputUsable()) {
    var value = chosen.selectedCandidate().orElseThrow().value();
}
```

</details>

CLI 加 `--auto-select` 才启用。原 `FactState`、`complete`、`policySatisfied`、`usable()` 不变。新的输出状态 `CONFLICT_WITH_USABLE_VALUE` 表示按选择策略可用，同时原报告仍有冲突；不能把它当作原查询已经没有分歧。

策略 `independent-evidence-v1` 先检查资格，再用同一独立性 owner 分组。同一物理证据、重复 helper 或换 label 不增加支持；一个组包含不同值时属于 mixed，不支持任一值。每个 family 权重相等，一致度是各 family 内支持比例的平均值，用精确分数返回，**不是正确概率**。

| 情况 | 处理 |
|---|---|
| 原结果已 usable | 保持该值 |
| 只有同值与可解释缺值 | 缺值不算反对；原结果仅因独立缺口不可用时，需要至少 2 个合格独立支持且满足原 policy |
| 有真正不同值 | 唯一领先值需至少 3 个支持组、一致度至少 3/4、支持减去反对与 mixed 至少 2，并满足原 policy |
| 平票、开放未知、截断、污染或依赖冲突 | 不自动提升 |

例如同一 family 的 `v,v,gap,gap` 与 `v,v,w,gap` 不同：前者一致度 1、路径覆盖 2/4；后者有真实冲突，一致度 2/3，达不到冲突选择门槛。`v,v,v,w,gap` 可以选 v，但仍保留 w 和冲突状态。

只将有结构化依据的缺失作为 gap，不能从缺符号断言它由内联或优化造成。自 1.1.0 起的行为要求候选自身的 Code observation 覆盖完整或具备合格局部支持；没有这类支持的开放 Any/部分证明不能靠其他票数补全，见[Code 证据合同](../reference/code-rules_ZH.md#evidence)。非 Code 候选若报告不完整、又无局部闭域证明，也保守弃权。解释中保留分组、每个候选/每个 family 的统计、覆盖路径、排除证据和阻断原因。

## 文件、失败与限制

仅当查询或依赖需要符号时，CLI 才在分析阶段定位 Image 内的 kallsyms。输入准备失败优先返回，定位读取失败的阶段为 `analysis`。

每个声明的 ID 都必须绑定路径。CLI 在打开输入前按查询及其依赖选择来源。未选中的路径可以不存在，缺少选中的文件仍会导致调用失败。规范化请求保留全部 ID，`preparation` 只列实际尝试。没有选中输入时不创建快照目录。

每个选中的 ID 必须指向普通文件。即使两个 ID 绑定同一路径，也分别创建私有稳定快照。快照读取到 EOF，不设置每个来源或单次调用的总字节额度；磁盘或 I/O 失败仍报告失败，取消和清理语义不变。请求上限 8 MiB UTF-8、深度 64、单字符串 64 KiB、64 个来源、1024 个查询；未知字段、重复 key、错误引用及 revision 都拒绝。

输出目标通过 `CREATE_NEW` 直接打开：已有文件、符号链接或竞争创建的目标均不会被覆盖。执行和输入资源清理完成后才开始写报告，不创建临时报告，也不使用硬链接。写入过程中目标可见；写入失败、取消或进程终止可能留下不完整文件，CLI 不自动删除。`--output -` 直接写入 caller 的 stdout，只 flush、不关闭；诊断只到 stderr。输出开始后发生错误会返回失败，不重开文件、不覆盖已写字节，也不追加第二份失败 JSON。

| 退出码 | 含义 |
|---|---|
| 0 | 完整文档写出，所有 query 的输出可用；启用选择时仍需查看冲突状态 |
| 1 | 完整文档写出，至少一项输出不可用 |
| 2 | 参数、文档或绑定无效 |
| 3 | 硬失败、I/O、输出或清理失败 |
| 130 | 调用线程取消；OS 终止信号的最终进程码由 JVM/OS 决定 |

可写出的硬失败使用 `terminal: "failed"` 与具名 phase/reason/detail，不附带伪造的 FactReport。CLI 不读取 proc/sysfs 或网络来补输入，也不发布 Maven artifact。

## 1.1.0 的 Code 节点扩展

以上 1.1.0 下载包含捕获、显式地址、原子及内存域节点支持。手写请求请查[Code 节点标签与字段](../reference/code-rules_ZH.md#wire)；模型构造限制与序列化字段是不同层面的校验。

从[第一条规则](../tutorials/first-code-rule_ZH.md)运行本地 CLI。换用以下请求时，请同时提供包含对应函数的镜像和符号表。

- [地址与事件](../../samples/code-rules/requests/address-relations.json) — `bpf_get_current_comm`, `queue_me`, `show_state_filter`
- [捕获与条件](../../samples/code-rules/requests/captured-value.json) — `get_task_cred`
- [原子尝试](../../samples/code-rules/requests/atomic-event.json) — `lock_attempt`
