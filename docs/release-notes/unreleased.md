# Unreleased: structured Code rules

**English** · [简体中文](unreleased_ZH.md) · [Documentation](../README.md)

These are source changes on `codex/code-main-design`. No new Maven version or artifact has been published; the 0.1.0 feature statement is unchanged.

- Added one Java AST/factory model, a Kotlin DSL and explicit `KernelExtractors.withCodeRules(...)` configuration. Default entry points keep an empty rule set. Built-ins currently contain only the existing PRIO and PID/TGID rules.
- Added `ARM64_DISASSEMBLY`, `CODE_ANALYSIS`, shared relation evaluation, complete observations/proofs, candidate witness selections and physical-support grouping. New enum constants may require callers to update exhaustive dispatch.
- `CandidateEvidence` adds optional `codeRule` and `codeSelection` record components. `FactAttempt.FromSource` and `FromProvider` add optional `codeRule`. Existing constructor descriptors remain for non-Code use, but record components, reflection, structural equality and caller-owned serialization shapes change. Callers must review their persistence contracts; the library does not define a report wire format.
- Code candidates must select every equal-value witness from a complete proof. Empty selections, wrong targets/values, trimmed witnesses and missing corresponding attempts are rejected. Legacy constructors cannot create Code evidence. Pure merge preserves incomplete coverage.
- SLEIGH now uses a production service and shared JNI. The JAR bundles macOS arm64 native code and SLA; the Android AAR supplies arm64-v8a native code, consumer keep rules and notices. Builds and loading verify the pinned source, SLA and native identity/digests. The Android manifest now explicitly requires API 31. Other JVM backends remain unavailable and produce a named incomplete observation.

See the [rule guide](../guides/code-rules.md) for the implemented Java/Kotlin authoring flow and validation command. Tests use existing PRIO/PID/TGID vectors and source/control variants, without deriving new field rules. Local production JAR, Android AAR and release R8 consumer validation have separate platform gates in the [current plan](../plan/code-provider-design.md#m4-正式后端装载与平台打包). ELF Code views, predicate queries, real-image/physical-device support and Code consumption from a published Maven release remain unvalidated.
