# 第一条 Code 规则：从返回值求成员偏移

[English](first-code-rule.md) · **简体中文**

[文档首页](../README_ZH.md) · [规则指南](../guides/code-rules_ZH.md) · [API 入口](../reference/api_ZH.md)

从仓库根目录运行。需要项目的 JVM 构建环境、POSIX shell 和 Python 3。示例在临时目录中生成一个 512 字节的合成 ARM64 Image，无需设备。

## 把已知关系写成规则

假设目标函数的行为可以简化为 `return p->prio - 100;`。第一个参数 `p` 指向对象，成员宽度为 32 位。已知常量是 100，要求的是成员相对 `p` 的字节偏移。

```text
MemberOffset(task_struct.prio, output=prio)
└── Returns(scope=task_prio, root=Argument(0))
    └── ReturnCase(ALWAYS)
        └── Subtract
            ├── Load(U32, OffsetVariable("prio"))
            └── Constant(U32, 100)
```

打开[完整请求](../../samples/code-rules/requests/first-prio.json)。`pattern.returns` 要求所有可行正常返回使用同一个偏移。`offset` 和 `output` 中的 `prio` 引用同一个变量。`queries` 只请求这个字段，并限定使用 Code。

## 运行并读取偏移

```sh
./gradlew :cli:installDist
work=$(mktemp -d)
python3 - "$work" <<'PYTHON'
import struct, sys
from pathlib import Path
work = Path(sys.argv[1])
image = bytearray(512)
struct.pack_into("<Q", image, 16, len(image))
struct.pack_into("<I", image, 56, 0x644d5241)
# ldr w0, [x0, #48] / sub w0, w0, #100 / ret
struct.pack_into("<III", image, 256, 0xb9403000, 0x51019000, 0xd65f03c0)
(work / "Image").write_bytes(image)
(work / "System.map").write_text("0000000000001000 T _text\n0000000000001100 T task_prio\n")
PYTHON
status=0
cli/build/install/kse/bin/kse extract \
  --request samples/code-rules/requests/first-prio.json \
  --input kernel="$work/Image" --input symbols="$work/System.map" \
  --output "$work/report.json" || status=$?
printf 'CLI exit %s\n' "$status"
python3 - "$work/report.json" <<'PYTHON'
import json, sys
with open(sys.argv[1]) as stream:
    report = json.load(stream)
if report["terminal"] != "completed":
    raise SystemExit(report["terminal"])
nodes = {item["id"]: item for item in report["nodes"]}
def resolve(link):
    return nodes[link["ref"]]
output = resolve(report["outputs"][0])
raw = resolve(output["rawResult"])
print(raw["state"], raw["complete"], output["outputUsable"])
if output["outputUsable"]:
    print(resolve(resolve(output["selectedCandidate"])["value"])["value"])
PYTHON
```

CLI 退出码为 0。预期输出为 `value True True` 和 `48`。符号表中 `task_prio` 比 `_text` 高 `0x100`，所以函数位于镜像第 256 字节处。48 来自第一条指令中的位移，规则里没有这个数字。将 `0xb9403000` 换成 `0xb9403400`，从创建临时目录开始重跑，偏移应变为 52。

若只保留 `System.map` 中的 `_text`，请换一个输出文件名再运行。CLI 退出码为 1。此时输出 `no_candidate True False`。查询已完成，仍没有可用偏移，不能用 0 代替。

<a id="local"></a>
## 多读一个字段，结果会变吗？

在仓库根目录用刚构建的 CLI 运行[对照样例](../../samples/code-rules/compare-prio.py)。每个场景先列出退出码、状态、覆盖完整性、输出可用性和选中偏移。缩进行列出候选、策略是否通过和 `规则标签@镜像字节位置`。例如 `task_prio@256` 中的 256 是指令位置，72 才是候选成员偏移。

```sh
python3 samples/code-rules/compare-prio.py
```

前三个场景在原函数开头加了一次无关读取。返回值仍由偏移 48 处的字段算出。

```asm
ldr w8, [x0, #72]
ldr w0, [x0, #48]
sub w0, w0, #100
ret
```

```text
case       exit  state         complete  usable  output
load          0  value         yes       yes         72
  candidate 72  policy met    task_prio@256
subtract      0  value         yes       yes         48
  candidate 48  policy met    task_prio@260
return        0  value         yes       yes         48
  candidate 48  policy met    task_prio@260
```

**第一个场景选中了错误的字段。** `load` 只要求从参数 0 指向的对象读取 32 位值，偏移 72 也符合。给变量取名 `prio` 不会增加匹配条件。`subtract` 要求读取结果参与减 100 的运算，`return` 还要求所有正常返回都满足这个关系。两者在这里都找到了 48。

`outputUsable=true` 表示结果符合请求的规则和策略。要判断规则是否足以识别目标字段，试着像上面这样加入容易混淆的读取。见[从源码选择约束](../guides/code-rules_ZH.md#derive)。

## 区分不匹配和判断未完成

接下来，函数的一条分支仍返回上述减法结果。另一条分支的行为决定了我们能得出什么结论。

| 样例 | 另一条分支 | 结果 | 报告如何解释 |
|---|---|---|---|
| `mismatch` | 直接返回 | `no_candidate`, `complete=True` | `code.no_match`，已确认有正常返回不符合关系 |
| `unknown` | 尝试独占写后返回 | `no_candidate`, `complete=False` | `code.exclusive_monitor_unproven`，无法确定独占监视器状态，全返回检查未完成 |
| `local` | 与 `unknown` 相同 | `value`, `complete=False` | 改查局部减法，偏移 48 可用。另一条路径的返回行为仍未确定 |

最后看证据是否独立。`shared` 和 `distinct` 用只含一个目标字段的函数演示计票，要求两组支持。前者的两个分支汇合到同一条读取指令，候选 48 的策略判定为假。后者各有一条独立读取，判定为真。继续看[跨函数验证](../guides/code-rules_ZH.md#callers)，了解最后四个场景中缺失来源和冲突的区别。
