# 0.1.0 preview

The first release is in preparation. Its planned scope includes symbol
lookup, BTF layouts and type queries, mapped static data, device trees and
named firmware regions. Disassembly-based inference is outside this scope.

See [supported input formats](../reference/inputs.md) for prerequisites
and [consumer requirements](../../README.md#consumer-requirements) for setup.

## Public API responsibility packages

Applications using early development snapshots should update imports and
recompile. Sources live in `api.resource`, queries and reports in `api.fact`.
See [the full Java example](../tutorials/first-symbol.md).

## Tested environments

The tutorial ran against a development JAR on macOS. Final release artifact
verification is pending.
