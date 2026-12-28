# Your first Code rule: recover a member offset

**English** · [简体中文](first-code-rule_ZH.md)

[Documentation](../README.md) · [Rule guide](../guides/code-rules.md) · [API](../reference/api.md)

Run from the repository root with the project JVM build prerequisites, a POSIX shell and Python 3. You will create a synthetic 512-byte ARM64 Image in a temporary directory. No device is needed.

## Turn a known relation into a rule

Suppose the function reduces to `return p->prio - 100;`. Its first argument `p` points to the object and the member is 32 bits wide. We know the constant 100 and want the byte displacement of the member from `p`.

```text
MemberOffset(task_struct.prio, output=prio)
└── Returns(scope=task_prio, root=Argument(0))
    └── ReturnCase(ALWAYS)
        └── Subtract
            ├── Load(U32, OffsetVariable("prio"))
            └── Constant(U32, 100)
```

Open the [complete request](../../samples/code-rules/requests/first-prio.json). `pattern.returns` requires one offset across all feasible normal returns. The `offset` and `output` fields name the same variable, `prio`. The query requests only that field and restricts the provider to Code.

## Run the query and read the offset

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

Expect `value True True` followed by `48`. The symbol map places `task_prio` at `0x100` past `_text`, so the function starts at byte 256. The first instruction supplies the displacement 48. Replace `0xb9403000` with `0xb9403400` and repeat from the temporary directory step to obtain 52.

Remove the `task_prio` line and the CLI exits with a nonzero status. Inspect the attempts in the report. A missing answer gives no offset, including zero. If a function was inlined, see [cross-checking callers](../guides/code-rules.md#callers) for alternative relations.
