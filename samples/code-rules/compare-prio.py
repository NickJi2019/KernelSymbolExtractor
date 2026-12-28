"""Run from the repository root after ./gradlew :cli:installDist."""

import json
import struct
import subprocess
import tempfile
from pathlib import Path

base = json.loads((Path(__file__).parent / "requests/first-prio.json").read_text())
rule = base["codeRules"]["rules"][0]
returns = rule["pattern"]
value = returns["cases"][0]["expression"]
load = {
    "node": "pattern.value_at", "scope": returns["scope"], "root": returns["root"],
    "kind": "load_result", "expression": value["left"],
}
subtract = dict(load, kind="subtract_result", expression=value)
caller = {
    "node": "pattern.call_argument", "root": returns["root"],
    "scope": dict(returns["scope"], function="caller", callees=["task_prio"]),
    "callee": "sink", "argument": 0, "expression": value,
}
inline = dict(subtract, scope=dict(returns["scope"], function="inline"),
              root=dict(returns["root"], index=1))
two_sites = {"kind": "allow_independent_recipes", "family": "code_analysis", "minimum": 2}


def compare(name, functions, patterns, policy=base["queries"][0]["verification"]):
    rules = [dict(rule, pattern=p, label=p["scope"]["function"]) for p in patterns]
    request = dict(base, codeRules={"rules": rules}, queries=[dict(base["queries"][0], verification=policy)])
    image = bytearray(512)
    struct.pack_into("<Q", image, 16, len(image))
    struct.pack_into("<I", image, 56, 0x644d5241)
    symbols = ["0000000000001000 T _text"]
    for i, symbol in enumerate(("task_prio", "caller", "inline", "sink")):
        if symbol in functions:
            offset = 256 + i * 64
            code = functions[symbol]
            struct.pack_into("<" + "I" * len(code), image, offset, *code)
            symbols.append(f"{0x1000 + offset:016x} T {symbol}")
    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        (work / "Image").write_bytes(image)
        (work / "System.map").write_text("\n".join(symbols) + "\n")
        (work / "request.json").write_text(json.dumps(request))
        run = subprocess.run([
            "cli/build/install/kse/bin/kse", "extract", "--request", work / "request.json",
            "--input", f"kernel={work / 'Image'}", "--input", f"symbols={work / 'System.map'}",
            "--output", "-",
        ], stdout=subprocess.PIPE)
    if run.returncode not in (0, 1):
        run.check_returncode()
    report = json.loads(run.stdout)
    if report["terminal"] != "completed":
        raise SystemExit(report["terminal"])
    nodes = {node["id"]: node for node in report["nodes"]}

    def resolve(link):
        return nodes[link["ref"]]

    output = resolve(report["outputs"][0])
    raw = resolve(output["rawResult"])
    def yes(flag):
        return "yes" if flag else "no"

    selected = "-"
    if output["outputUsable"]:
        selected = resolve(resolve(output["selectedCandidate"])["value"])["value"]
    print(f"{name:<10} {run.returncode:>4}  {raw['state']:<12}  {yes(raw['complete']):<8}  "
          f"{yes(output['outputUsable']):<6}  {selected:>6}")

    # Each rule here binds one offset. A single observation may support several candidates.
    contributing = set()
    candidates = [resolve(link) for link in raw["candidates"]]
    for candidate in sorted(candidates, key=lambda c: int(resolve(c["value"])["value"])):
        offset = resolve(candidate["value"])["value"]
        policy = "met" if candidate["policySatisfied"] else "unmet"
        sources = set()
        for link in candidate["evidence"]:
            evidence = resolve(link)
            observation = resolve(evidence["codeRule"])
            contributing.add(observation["id"])
            label = resolve(observation["rule"])["label"]
            witnesses = resolve(observation["semanticProof"])["witnesses"]
            for index in resolve(evidence["codeSelection"])["witnessIndexes"]:
                witness = resolve(witnesses[index])
                for binding in witness["offsetBindingSites"]:
                    for site in binding["value"]:
                        sources.add(f"{label}@{site}")
        print(f"  candidate {offset}  policy {policy:<5}  {', '.join(sorted(sources))}")

    for link in raw["attempts"]:
        attempt = resolve(link)
        observation = resolve(attempt["codeRule"])
        if observation["id"] not in contributing:
            label = resolve(observation["rule"])["label"]
            print(f"  no candidate from {label}  {attempt['reason']}")


# ldr w0,[x0,#48] / sub w0,w0,#100 / ret
nop, ret, read, sub = 0xd503201f, 0xd65f03c0, 0xb9403000, 0x51019000
helper = [read, sub, ret]
print("case       exit  state         complete  usable  output")
# ldr w8,[x0,#72] reads an unrelated field before the actual computation.
extra = {"task_prio": [0xb9404808, *helper]}
compare("load", extra, [load])
compare("subtract", extra, [subtract])
compare("return", extra, [returns])

# cbz w1 skips the computation. Compare a plain return with an exclusive store.
branch = [0x34000081, *helper]
compare("mismatch", {"task_prio": [*branch, nop, ret]}, [returns])
unknown = {"task_prio": [*branch, 0xc8027c23, ret]}
compare("unknown", unknown, [returns])
compare("local", unknown, [subtract])

# Two branches reach the same load or distinct loads.
compare("shared", {"task_prio": [0x34000041, nop, read, ret]}, [load], two_sites)
compare("distinct", {"task_prio": [0x34000061, read, ret, read, ret]}, [load], two_sites)

# One observation, two offsets: ldr w0,[x0,#48] or ldr w0,[x0,#52].
compare("split", {"task_prio": [0x34000061, read, ret, 0xb9403400, ret]}, [load], two_sites)
# Both branches read the same unrelated field before computing the return.
both = {"task_prio": [0x340000a1, 0xb9404808, *helper, 0xb9404808, *helper]}
compare("weak", both, [load], two_sites)
compare("specific", both, [subtract], two_sites)

# Each function starts 64 bytes after the previous one. caller passes w0 to sink.
patterns = [returns, caller, inline]
functions = {"task_prio": helper, "sink": [ret],
             "inline": [0xb9403020, sub, ret]}  # ldr w0,[x1,#48]
compare("missing", functions, patterns, two_sites)
# Save LR, compute locally, bl sink, restore LR, ret.
direct = [0xa9bf7bfd, read, sub, 0x9400001d, 0xa8c17bfd, ret]
compare("agree", dict(functions, caller=direct), patterns, two_sites)
compare("conflict", dict(functions, caller=direct, inline=[0xb9403420, sub, ret]), patterns, two_sites)
# Save LR, bl task_prio, bl sink, restore LR, ret.
relay = [0xa9bf7bfd, 0x97ffffef, 0x9400001e, 0xa8c17bfd, ret]
compare("relay", {"task_prio": helper, "caller": relay, "sink": [ret]}, patterns, two_sites)
