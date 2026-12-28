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
cli/build/install/kse/bin/kse extract \
  --request samples/code-rules/requests/first-prio.json \
  --input kernel="$work/Image" --input symbols="$work/System.map" \
  --output "$work/report.json"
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

预期输出为 `value True True` 和 `48`。符号表中 `task_prio` 比 `_text` 高 `0x100`，所以函数位于镜像第 256 字节处。48 来自第一条指令中的位移，规则里没有这个数字。将 `0xb9403000` 换成 `0xb9403400`，从创建临时目录开始重跑，偏移应变为 52。

若删去符号表中的 `task_prio` 行，CLI 会返回非零退出码。查看报告中的尝试原因，不能把缺值当成偏移 0。函数内联时可另写调用者或局部运算规则，见[多来源验证](../guides/code-rules_ZH.md#callers)。
