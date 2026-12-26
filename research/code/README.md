# Local SLEIGH rule prototype

This is a small, local-only experiment preserved with the code-research checkpoint. It is not a production backend or
supported KSE feature.

## Reproduction

Use Python 3.14.x and install the pinned dependency:

```sh
python3 -m pip install -r requirements.txt
python3 solve.py > results-stages.json
python3 lift_matrix.py
```

`solve.py` runs a declarative prototype against structured `pypcode.Translation.ops` and varnodes. Its fixed ARM64
instruction vectors and deterministic mutations are embedded in the script. `lift_matrix.py` disassembles and translates
the fixed instruction words embedded in that script and writes `results/matrix.json`.

The checked-in JSON files are the recorded outputs from the environment below. The prototypes do not interpret machine
code, prove CPU behavior, or implement the fifteen KSE code rules. They only record the limited matching and raw p-code
observations described by [`local-lifter-comparison_ZH.md`](../../docs/analysis/local-lifter-comparison_ZH.md).

## Recorded environment and retained evidence

- Runtime: macOS arm64, Python 3.14.11.
- Dependency: `pypcode==4.1.0`.
- Language ID: `AARCH64:LE:64:v8A`.
- External original evidence:
  `/Users/nickji/.codex/builds/KernelSymbolExtractor/evidence/sleigh-generic-rules-20261223/` and
  `/Users/nickji/.codex/builds/KernelSymbolExtractor/evidence/sleigh-feasibility-20261223/pypcode-local/`.
- The full local experiment, package artifacts and logs remain in those external evidence directories; they are
  intentionally not copied here.
