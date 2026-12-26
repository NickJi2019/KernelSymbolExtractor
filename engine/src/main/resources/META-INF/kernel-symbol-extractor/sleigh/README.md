# Vendored Java SLEIGH runtime

KSE includes the necessary Java SLEIGH runtime sources from
[Ghidra](https://github.com/NationalSecurityAgency/ghidra), tag `Ghidra_12.2_build`,
commit `8ca9077040cc43cd790babcfccf19475622a3e9a`.
The 160 upstream-derived Java files are under `engine/src/sleigh/java`, in
`io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor`.
Each file records its original upstream path and retains its Apache-2.0 header.
KSE maintains the adapter and RawSleighRuntime in `src/main/java` under
`internal.decoder.sleigh`. Both the adapter and the adapted sources use the
two exception types in `internal.decoder.sleigh.support`.
The upstream LICENSE and NOTICE are included in `legal/ghidra/` beside this file.

These sources are maintained directly. Ordinary Java compilation produces the
engine JAR, and its sources JAR includes the same sources. No Ghidra application,
official distribution JAR, Guava, source downloader, R8 closure pass, Shadow
relocation or native compiler participates in this build. These internal classes
are not a standalone Ghidra API or part of KSE's public compatibility contract.

## Adaptations

- Package names use the KSE private namespace. Unused types and members outside
  the runtime closure were removed from the original sources, not decompiled.
- SLA loading uses bounded memory streams and a fixed digest, without application
  bootstrap, language discovery, compiler specifications or filesystem access.
- Program/database overrides, overlay address handling and application callbacks
  are omitted; KSE supplies local byte buffers, plain address spaces and its own
  processor context. These adaptations target the fixed AArch64 language only.
- The source-file index uses two JDK maps instead of Guava's bidirectional map,
  preserving unique index ownership. Context equality uses the JDK operation.
- Cancellation and failure classification, bounded p-code emission, per-window
  prototype clearing and runtime ownership from the previous Java adapter remain.
  Each decoder owns its language, context and bounded PC/window ledger, and closes
  before its borrowed input is released. No runtime temporary file, native handle
  or worker thread is created.

## Original language resource

`AARCH64.sla` is the original KSE-validated resource compiled from the same fixed
Ghidra revision's `Ghidra/Processors/AARCH64/data/languages/AARCH64.slaspec`:

- Length: 495279 bytes
- SHA-256: `4413de530fd253a480416a1e10a7b503dcc868fbfdff6a7a6f42035d306486df`

It is carried forward unchanged, rather than replaced with the different SLA in
the official binary distribution. The runtime checks its identity before decoding.
Routine builds copy this resource; they do not recompile it.

## Maintenance

Review upstream changes against the paths in the source headers and make deliberate
source edits. A future upstream or SLA update is a separate change. The existing
`sleighTest` and `packagedSleighTest` suites cover PRIO, PID/TGID and provider
failure/resource behavior; Android uses the same engine through the facade's
fixed-version dependency. See `CONTRIBUTING.md` in the source repository for the
standard build and consumer commands. Historical JNI comparisons are recorded in
`docs/plan/MASTER-PLAN.md`; the former JNI oracle build is retired.
