# 结构化请求、CLI 与输出选择（未发布）

[English](cli.md) · **简体中文** · [文档首页](../README_ZH.md)

当前分支的 `:cli` 把 JSON 请求绑定到现有 Java API，并导出完整报告图。JVM 版运行时需要 Java 17+，Android shell 版支持 API 31+；它不进入 Android AAR，也没有新的 Maven 发布坐标。现有 Java/Kotlin 调用者继续使用类型化对象。

## Android shell（API 31+）

Android 使用单独的 DEX 发行包，命令参数、请求 JSON、报告 JSON 与退出码均与 JVM 版相同：

```sh
./gradlew :cli-android:installDist
adb push cli-android/build/install/kse-android /data/local/tmp/
adb shell chmod 755 /data/local/tmp/kse-android/bin/kse
adb shell /data/local/tmp/kse-android/bin/kse extract \
  --request /data/local/tmp/request.json \
  --input kernel=/data/local/tmp/Image \
  --input symbols=/data/local/tmp/System.map \
  --output /data/local/tmp/report.json
adb pull /data/local/tmp/report.json .
```

发行目录包含 `bin/kse`、`lib/kse.jar` 和许可。`kse.jar` 是 AGP 生成的 DEX／资源容器，由脚本通过系统 `app_process` 启动，无需安装 APK、额外 Java 或 native 库。`:cli-android:distZip` 生成可移动 ZIP。支持当前 shell 有权读取的普通文件；运行工具不会改变 UID 或授予 root 权限。

临时目录依次取 `KSE_TMPDIR`、`TMPDIR`、`/data/local/tmp`，必须已存在且可写，仅用于输入快照；快照仍由 CLI 创建并清理。文件报告使用 `CREATE_NEW` 直接写入，不需要硬链接，可直接指定设备路径。上例直接在设备写文件后拉到主机；也可用 `--output -` 将 JSON 输出到 stdout。API 31 以下返回退出码 2。

## 运行一个请求

在已配置的维护者构建环境运行：

```sh
./gradlew :cli:installDist
cli/build/install/kse/bin/kse extract --request request.json \
  --input kernel=Image --input symbols=System.map --output report.json
```

可以整体移动 `cli/build/install/kse`，保留其中 `bin`、`lib` 和许可证。运行时不需要 Gradle、Ghidra 安装目录或 native 库。输入路径只在命令行绑定；JSON 使用稳定的 caller source ID，不保存路径。

以下 `request.json` 请求已有 PRIO 规则；符号表与镜像属于同一内核，由调用者保证。

```json
{
  "format": "kse.request",
  "revision": 1,
  "sources": [
    {"id": "kernel", "kind": "arm64_image"},
    {"id": "symbols", "kind": "system_map"}
  ],
  "codeRules": {
  "rules": [
    {
      "node": "member_offset_rule",
      "target": {
        "node": "member_target",
        "typeName": "task_struct",
        "memberPath": [
          "prio"
        ]
      },
      "pattern": {
        "node": "pattern.returns",
        "scope": {
          "node": "code_scope",
          "function": "task_prio",
          "callees": []
        },
        "root": {
          "node": "root.argument",
          "index": 0
        },
        "cases": [
          {
            "node": "pattern.return_case",
            "guard": "always",
            "expression": {
              "node": "expression.subtract",
              "left": {
                "node": "expression.load",
                "width": "u32",
                "offset": "prio"
              },
              "right": {
                "node": "expression.constant",
                "width": "u32",
                "bits": "100"
              }
            }
          }
        ]
      },
      "label": null,
      "output": "prio"
    }
  ]
},
  "queries": [
    {
      "id": "prio",
      "kind": "member_offset",
      "typeName": "task_struct",
      "memberPath": ["prio"],
      "providers": ["arm64_disassembly"]
    }
  ]
}
```

示例规则通过 `codeRules.rules` 显式给出。`includeBuiltins` 保留，缺省 false；开启时合并当前为空的 `CodeRules.builtin()`。这些规则仅适用于 Android 5.10 ARM64，未经广泛验证，因此暂不纳入 builtin。[samples/code-rules](../../samples/code-rules/README.md) 提供包含 PRIO／PID／TGID 的完整 Java 和 JSON 样例。query 的 scope 缺省为 kernel image，verification 缺省为一个独立 family；providers 缺省沿 Java 的 applicable providers，显式空数组拒绝。

支持现有 16 类 query、13 类 source 声明和全部 6 个 provider。原始 BTF/sysfs BTF 必须声明 `target`（`aarch64_le` 或 `aarch64_be`）；saved kallsyms 必须声明 `addressSpace`。需要静态对象映射时，在 image/boot source 上明确提供 `textImageOffset` 十进制字符串。文件格式和能力仍受[已有输入边界](../reference/inputs_ZH.md)约束；接受一种 source 声明不等于任意输入都能提取成功。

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

## 读取报告

完成封套含 `request`、`report`、`preparation`、`outputs` 和 `nodes`。复合节点用文档内 `id` 和 `{"ref":"n…"}` 共享引用。数值相等的两个来源对象不会被合并成一个身份；ID 不是跨报告身份或同核证明。

原报告保留候选、recovered candidates、全部 attempts、支持事实、损坏/恢复、来源与转换坐标、Code proof/witness/selection。`preparation` 单独保存公开资源准备入口的 attempts；不会伪造 provider 结果补进去。`outputs` 是对应 query 顺序的输出投影，继续引用同一原始结果和候选。

64 位地址、偏移和有符号数是由字段类型定义的十进制字符串；普通计数/索引是 JSON 整数，bytes 是 base64，布尔 false 是正常值。`null`、空候选、false 和不完整状态有不同含义。当前支持请求读写与报告导出，不支持导入 JSON 报告后 merge。

## 默认关闭的自动选值

Java 的现有获取方法保留；新增重载不要求迁移调用方式：

```java
var raw = report.result(query);            // 原始结果，语义不变
var normal = report.output(query);         // 等价于 output(query, false)
var chosen = report.output(query, true);   // 显式启用
if (chosen.outputUsable()) {
    var value = chosen.selectedCandidate().orElseThrow().value();
}
```

CLI 加 `--auto-select` 才启用。原 `FactState`、`complete`、`policySatisfied`、`usable()` 不变。新的输出状态 `CONFLICT_WITH_USABLE_VALUE` 表示按选择策略可用，同时原报告仍有冲突；不能把它当作原查询已经没有分歧。

策略 `independent-evidence-v1` 先检查资格，再用同一独立性 owner 分组。同一物理证据、重复 helper 或换 label 不增加支持；一个组包含不同值时属于 mixed，不支持任一值。每个 family 权重相等，一致度是各 family 内支持比例的平均值，用精确分数返回，**不是正确概率**。

| 情况 | 处理 |
|---|---|
| 原结果已 usable | 保持该值 |
| 只有同值与可解释缺值 | 缺值不算反对；原结果仅因独立缺口不可用时，需要至少 2 个合格独立支持且满足原 policy |
| 有真正不同值 | 唯一领先值需至少 3 个支持组、一致度至少 3/4、支持减去反对与 mixed 至少 2，并满足原 policy |
| 平票、开放未知、截断、污染或依赖冲突 | 不自动提升 |

例如同一 family 的 `v,v,gap,gap` 与 `v,v,w,gap` 不同：前者一致度 1、路径覆盖 2/4；后者有真实冲突，一致度 2/3，达不到冲突选择门槛。`v,v,v,w,gap` 可以选 v，但仍保留 w 和冲突状态。

只将有结构化依据的缺失作为 gap，不能从缺符号断言它由内联或优化造成。候选自身的 Code observation 必须完整；有执行但开放的 Any/部分证明不能靠其他票数补全。非 Code 候选若报告不完整、又无局部闭域证明，也保守弃权。解释中保留分组、每个候选/每个 family 的统计、覆盖路径、排除证据和阻断原因。

## 文件、失败与限制

输入只接受 caller 提供的普通文件，先复制成私有稳定快照；每个 source 上限 512 MiB，一次总量 1 GiB。内部 parser/decompression 仍有自己的更严格限制。请求上限 8 MiB UTF-8、深度 64、单字符串 64 KiB、64 个来源、1024 个查询；未知字段、重复 key、错误引用及 revision 都拒绝。

输出目标通过 `CREATE_NEW` 直接打开：已有文件、符号链接或竞争创建的目标均不会被覆盖。执行和输入资源清理完成后才开始写报告，不创建临时报告，也不使用硬链接。写入过程中目标可见；写入失败、取消或进程终止可能留下不完整文件，CLI 不自动删除。`--output -` 直接写入 caller 的 stdout，只 flush、不关闭；诊断只到 stderr。输出开始后发生错误会返回失败，不重开文件、不覆盖已写字节，也不追加第二份失败 JSON。

| 退出码 | 含义 |
|---|---|
| 0 | 完整文档写出，所有 query 的输出可用；启用选择时仍需查看冲突状态 |
| 1 | 完整文档写出，至少一项输出不可用 |
| 2 | 参数、文档或绑定无效 |
| 3 | 硬失败、I/O、输出或清理失败 |
| 130 | 调用线程取消；OS 终止信号的最终进程码由 JVM/OS 决定 |

可写出的硬失败使用 `terminal: "failed"` 与具名 phase/reason/detail，不附带伪造的 FactReport。CLI 不读取 proc/sysfs 或网络来补输入，也不发布 Maven artifact。
