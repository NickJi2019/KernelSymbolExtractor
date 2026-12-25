# Code analysis reference

This reference describes prepared-resource scanning, bounded member relations,
and local call-argument analysis. These advanced APIs require caller-selected
Image views and function coordinates. Start with [direct extraction](../../README.md#direct-extraction)
for typed fact queries and builtin rule selection, or the
[resource guide](../guides/prepared-resources.md) for ownership and preparation.
Examples use caller-provided synthetic coordinates; they are not runnable against
a kernel until the caller supplies matching inputs and validated ranges.

## Streaming scans

For large symbol or BTF scans, the blocking scan APIs stream provisional records
to a caller-owned sink. A record is usable only after the complete outcome and
its source, provider, and fact terminal states confirm completion. Android code
scanning uses `AndroidKernelExtractors.scanCode(CodeInput, CodeRange,
KernelRecordSink)` and reports raw words plus typed decoder outcomes; consumers
own instruction interpretation.

## Typed decoder forms

The typed AArch64 vocabulary includes the bounded forms of `PACIASP`,
`AUTIASP`, `BRK`, unsigned-immediate `PRFM`, 64-bit plus verified 32-bit
`LDXR`/`STXR`, `DMB`, 64-bit `LDP`, zero-shift `BICS X`, non-alias zero-shift
`ORR W`, `ORR X` with an `LSL #32` third input, `LDRSW X` unsigned-offset
loads, `STLXR W status, X value, [X/SP base]`, and the narrow 64-bit
`AND Xd, Xn, #0xffffffff` form documented for the current
decoder. `LDRSW` recognition records its X64 destination and memory operand;
it does not claim an 8-byte load or a member-relation effect. Unverified aliases,
widths, shifts, addressing forms, and operand
shapes remain `Other`; callers must not infer broader register or memory
effects from a recognized mnemonic. The member dataflow treats the verified
shifted `ORR X` and `LDRSW` forms according to their exact private semantics and treats the newly
verified logical and exclusive forms only as their exact GPR writes; exclusive
stores do not become definite member-write observations. In member
relation analysis, a valid `BRK` is an exception frontier with no ordinary
fallthrough. The local call-argument analyzer conservatively stops at all
these bounded exclusive/logical mnemonics as well as the earlier eight.
The exact `STP X29, X30, [SP, #-16]!` prefix preserves tracked GPRs,
`MOV X29, SP` writes X29 without copying a task source, and the narrow `AND`
writes only its destination. Direct `BL` effects additionally require the raw
signed imm26 target to agree with decoder detail; this does not remove the
existing conservative may-return frontier.

## Member relation terminals and evidence

For `AndroidKernelExtractors.analyzeCodeMemberRelations`, check each result's
`status()` and `usable()` before inspecting diagnostics. The
[CodeRelationDiagnostic contract](../../engine/src/main/java/io/github/nickji2019/kernelsymbolextractor/api/code/CodeRelationDiagnostic.java)
defines the stable codes for unsupported relations, unsupported bindings and
incomplete observations. Use `code().value()` for classification. Treat an
unrecognized code as an unspecified reason for the reported status.

## CRED

For the implemented CRED relation, an Image offset identifies one physical
instruction site. Role labels do not make repeated references independent: a
candidate requires distinct physical sites for the `commit_creds` load,
`commit_creds` release store, and `prepare_creds` load. Repeated-only evidence
reports `code_member_relation.physical_evidence_not_independent`; disagreement
about the PC, raw word, or typed decode at one Image offset reports
`code_member_relation.physical_site_conflict`. Both remain
`INSUFFICIENT_EVIDENCE` and unusable.

An incomplete CRED analysis may retain one or more provisional candidates when
the observed `commit_creds` load, `commit_creds` release store, and
`prepare_creds` load agree on a displacement at three distinct Image offsets.
These candidates are investigation aids only: the relation remains
`INSUFFICIENT_EVIDENCE` and `usable() == false`, confidence is `LOW`, and the
numeric proof records an unproved task base, incomplete range, and incomplete
control flow. Do not project such a candidate as a structure member offset.
The attached observations are the three selected physical sites; diagnostics
are bounded frontier samples, not complete candidate-specific path proofs.
Physical identity conflicts suppress provisional candidates, and an incomplete
analysis with no common displacement remains insufficient rather than becoming
`NO_MATCH`. Complete CRED inputs keep their existing `MATCH`, `AMBIGUOUS`, or
`NO_MATCH` rules.

## PRIO

The implemented PRIO relation accepts a bounded `task_prio` function only when
the reachable typed instructions prove one entry-X0-relative 32-bit load, a
verified `SUB W..., W..., #immediate`, and exactly one normal `RET` whose W0
input carries that derived value. A usable candidate is `MEMBER_VALUE`, `HIGH`,
and `CODE_INFERRED`; its single `task_prio.return_sub_immediate` observation
contains the ordered LDR, SUB, and RET words and typed instructions and marks
the base as `ENTRY_X0@<entry-pc>`. The function name, a lone load, a fixed
offset, or a source-level scheduling constant is never a substitute for this
machine chain. Missing or multiple returns, incomplete control/data flow, an
unsupported compiler shape, or a PRIO-specific symbol binding remains
insufficient and unusable. Bindings for other relations do not block PRIO.

## SECCOMP

The implemented SECCOMP relation requires one bounded `prctl_get_seccomp`
window and no SECCOMP-specific symbol binding. A usable result proves the exact
`MRS ..., SP_EL0` → 32-bit `LDR W0, [task, #d]` → `RET` source-to-sink chain,
including matching raw words, typed operands, physical PCs, complete control
flow, and a unique reachable W0 return. Its `MEMBER_ADDRESS`, `HIGH`,
`CODE_INFERRED` candidate reports `byteOffset() == d` for the embedded
`task_struct.seccomp` base because `mode` is the zero-offset first member of
that object. It is not the offset of `seccomp.mode`, `filter`, or another
submember taken in isolation. Overwritten or multiple returns, a non-SP_EL0
base, incomplete/unknown control flow, an unrepresentable W32 unsigned-load
displacement, or a SECCOMP-specific binding cannot produce a usable candidate.
Treat any relation-local insufficient result as unproved; decoder/read and
cleanup failures remain call-level outcomes.

## PI_WAITERS

The implemented PI_WAITERS relation requires one bounded, text-relative
`rt_mutex_dequeue_pi` window and one caller-asserted, same-Image
`TARGET=rb_erase` binding. A usable result proves entry `X0`, optionally through
producer-certified register-preserving prefix instructions, reaches an unshifted
`ADD X1, X0, #imm12` and then a uniquely bound `BL rb_erase`. Public CALLER
evidence names the window entry, while the ADDRESS observation names the selected
ADD site; they can be different PCs but must use one unsigned, non-wrapping Image
mapping and satisfy `caller <= ADD < BL`. Its `MEMBER_ADDRESS`, `MEDIUM`,
`CODE_INFERRED` candidate is the address
of the embedded `rb_root_cached` base passed in X1; it is not an rbtree node,
the cached-leftmost pointer, or a fixed source-level offset. The raw ADD must
have `sh=0`, fixed bit 23 clear, `Rd=X1`, and `Rn=X0`, and must agree with the
typed operands and reported displacement. Shifted/reserved forms, an overwritten
X1, duplicate or missing target calls, a cropped or over-budget window, a wrong
caller name, or a mismatched binding/typed BL target remain insufficient and
unusable.

## Shared coordinate validation

The caller-supplied `textImageOffset` is carried by every usable relation
result as `textImageOffsetEvidence()`. The value is a relation-local projection
of the query mapping, not a symbol lookup and not a value inferred by
subtracting the observation PC from its Image offset. The public model checks
unsigned, non-wrapping `_text`-relative mappings for every selected observation,
every PC in its public instruction chain, and every symbol-evidence coordinate.
Each observation's physical Image offset must match its selected PC. The
enclosing report additionally requires every usable relation to carry the report
mapping and every one of its observations to carry the report `ResourceOrigin`.
These public checks, including relation-specific raw and typed gates, validate
only the supplied immutable DTO. A manually constructed usable DTO that passes
them does not prove that its encoded words were read from the Image or that its
CFG or value chain is complete; only the library's bounded production analysis
can supply that provenance and completeness evidence.
`ResourceOrigin.sourceLength()` is the input source length and is not treated as
the effective Image size by this public check; the producer's bounded reader
owns actual readability.

## Request SECCOMP and PI_WAITERS

This minimal Java call uses the public Android facade and a bounded
`prctl_get_seccomp` window whose addresses are relative to `_text`:

```java
CodeMemberRelationQuery seccomp = new CodeMemberRelationQuery(
        UInt64.fromBits(textImageOffset), Set.of(CodeMemberRelationId.SECCOMP),
        List.of(),
        List.of(new CodeFunctionWindow(CodeMemberRelationId.SECCOMP,
                "prctl_get_seccomp", UInt64.fromBits(functionStartFromText),
                UInt64.fromBits(functionEndFromText),
                SymbolAddressCoordinate.TEXT_RELATIVE)),
        null);
ExtractionOutcome<CodeMemberRelationReport> outcome =
        AndroidKernelExtractors.analyzeCodeMemberRelations(image, seccomp);
if (outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport> completed) {
    CodeMemberRelationReport report = completed.report();
    CodeMemberRelationResult relation = report.relations().stream()
            .filter(item -> item.id() == CodeMemberRelationId.SECCOMP)
            .findFirst().orElseThrow();
    if (relation.status() == CodeRelationStatus.MATCH && relation.usable()) {
        UInt64 mappedText = relation.textImageOffsetEvidence().orElseThrow();
        if (!mappedText.equals(report.textImageOffset()))
            throw new IllegalStateException("relation mapping mismatch");
        long seccompOffset = relation.candidates().get(0).byteOffset().toBits();
        // Consume only after the relation-local terminal and usability checks.
    }
}
```

`CodeMemberRelationResult` is now a six-component record. The retained
five-argument constructor keeps existing source and constructor-descriptor
calls for nonusable results; it supplies an empty mapping. A usable result for
any relation constructed through that legacy overload is intentionally rejected
because it lacks the required anchor.
Callers that reflect over record components, compare whole records, or own a
serialized form must account for the new `Optional<UInt64>` component during
this `0.x` API change. Library reports always provide it for every usable relation;
callers do not need to read internal implementation classes.

The same blocking Java API, including the Android facade, can request SECCOMP
and PI_WAITERS together. Both windows and the PI_WAITERS target must describe
the same prepared Image; the caller remains responsible for that assertion and
consumes each relation only after its own `MATCH && usable` check:

```java
CodeMemberRelationQuery relations = new CodeMemberRelationQuery(
        UInt64.fromBits(textImageOffset),
        Set.of(CodeMemberRelationId.SECCOMP, CodeMemberRelationId.PI_WAITERS),
        List.of(new CodeSymbolBinding(CodeMemberRelationId.PI_WAITERS,
                "TARGET", "rb_erase", UInt64.fromBits(rbEraseFromText),
                SymbolAddressCoordinate.TEXT_RELATIVE,
                SymbolSource.CALLER_ASSERTION, true)),
        List.of(
                new CodeFunctionWindow(CodeMemberRelationId.SECCOMP,
                        "prctl_get_seccomp", UInt64.fromBits(seccompStartFromText),
                        UInt64.fromBits(seccompEndFromText),
                        SymbolAddressCoordinate.TEXT_RELATIVE),
                new CodeFunctionWindow(CodeMemberRelationId.PI_WAITERS,
                        "rt_mutex_dequeue_pi", UInt64.fromBits(piWaitersStartFromText),
                        UInt64.fromBits(piWaitersEndFromText),
                        SymbolAddressCoordinate.TEXT_RELATIVE)),
        "all supplied windows and rb_erase are from this prepared Image");
ExtractionOutcome<CodeMemberRelationReport> outcome =
        AndroidKernelExtractors.analyzeCodeMemberRelations(image, relations);
if (outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport> completed) {
    for (CodeMemberRelationResult relation : completed.report().relations()) {
        if (relation.status() == CodeRelationStatus.MATCH && relation.usable()) {
            long embeddedBaseOffset = relation.candidates().get(0).byteOffset().toBits();
            // Interpret the value according to relation.id(); do not select a fixed fallback.
        }
    }
}
```

## PID and TGID

The implemented PID and TGID relations accept a bounded
`bpf_get_current_pid_tgid` function only when one complete analysis proves the
SP_EL0 task base, guard branch, distinct signed and zero-extended READ4 sources,
ORR X packing with the zero-extended input shifted left by 32, one packed return,
and one typed constant guard return. A paired request reuses the same graph and
budget ledger. PID reports the unshifted signed source; TGID reports the shifted
zero-extended source. Each candidate contains two observations in own-then-peer
order, identified by `task_pid.packed_unshifted_signed` and
`task_tgid.packed_shifted_zero_extended`. The peer observation proves the packed
relationship and is not a second candidate. Its ordered chain exposes selected
typed sites only; callers cannot replay the producer's complete CFG or
completeness gates from the DTO.

If paired explicit windows do not resolve to the same canonical bounded
function, both relations report `code_member_relation.paired_window_conflict`.
Use the diagnostic code rather than its display message. Unsupported compiler
shapes, extra or unknown returns, incomplete budgets, and same-relation symbol
bindings remain insufficient and unusable. The engine does not use fixed PID or
TGID offsets or a kernel-family fallback.

## COMM code-member relation

`CodeMemberRelationId.COMM` proves the address passed as X1 to the unique bounded call from
`bpf_get_current_comm` to `strscpy_pad` or `strncpy`. A usable result has one `MEMBER_ADDRESS`
candidate, one `ADDRESS` observation with width `0`, and a `TARGET_CALL_PREFIX` numeric proof. Its
selected instruction evidence is either the physical-PC ordered MRS, ADD, MOV X1, BL chain or the
direct MRS, ADD X1, BL chain; `byteOffset()` is the checked ADD displacement. This is a
code-inferred named relationship, not BTF/DWARF layout evidence and not a general kernel-version
constant.

The engine first tries the prepared Image's embedded kallsyms for `_text`,
`bpf_get_current_comm`, `strscpy_pad`, and `strncpy`. An explicit `TARGET` is strict and never
falls back to the other supported name. Without one, exactly one physical BL in the bounded window
must select one uniquely named embedded target. An explicit caller window may fill a missing caller
and the following relation-scoped bindings may fill missing target/text coordinates:

```java
PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
if (!(preparation instanceof PreparationOutcome.Ready ready)) {
    if (preparation instanceof PreparationOutcome.Rejected rejected) {
        // Inspect rejected.stage() and rejected.failure().
    } else if (preparation instanceof PreparationOutcome.Failed failed) {
        // Inspect failed.stage() and failed.failure().
    } else {
        // Preparation was cancelled; do not construct a relation query.
    }
    return;
}
try (PreparedResources owner = ready.resources()) {
    Arm64Image image = owner.resources().stream()
            .filter(Arm64Image.class::isInstance).map(Arm64Image.class::cast)
            .findFirst().orElse(null);
    if (image == null) {
        // Inspect owner.attempts(); Ready may contain no matching resource.
        return;
    }
    CodeMemberRelationQuery comm = new CodeMemberRelationQuery(
            UInt64.fromBits(textImageOffset), Set.of(CodeMemberRelationId.COMM),
            List.of(
                    new CodeSymbolBinding(CodeMemberRelationId.COMM, "TEXT_ANCHOR", "_text",
                            UInt64.fromBits(textVirtual), SymbolAddressCoordinate.KERNEL_VIRTUAL,
                            SymbolSource.CALLER_ASSERTION, true),
                    new CodeSymbolBinding(CodeMemberRelationId.COMM, "TARGET", "strncpy",
                            UInt64.fromBits(targetVirtual), SymbolAddressCoordinate.KERNEL_VIRTUAL,
                            SymbolSource.CALLER_ASSERTION, true)),
            List.of(new CodeFunctionWindow(CodeMemberRelationId.COMM, "bpf_get_current_comm",
                    UInt64.fromBits(callerVirtual), UInt64.fromBits(callerEndVirtual),
                    SymbolAddressCoordinate.KERNEL_VIRTUAL)),
            "window and symbols are from the same prepared Image");
    ExtractionOutcome<CodeMemberRelationReport> outcome =
            AndroidKernelExtractors.analyzeCodeMemberRelations(image, comm);
    if (outcome instanceof ExtractionOutcome.Completed<CodeMemberRelationReport> completed) {
        CodeMemberRelationReport report = completed.report();
        CodeMemberRelationResult relation = report.relations().stream()
                .filter(item -> item.id() == CodeMemberRelationId.COMM).findFirst().orElseThrow();
        if (relation.status() == CodeRelationStatus.MATCH && relation.usable()) {
            CodeMemberRelationCandidate candidate = relation.candidates().get(0);
            CodeNumericProof.ProofScope scope = candidate.numericProof().scope();
            List<CodeRelationSymbolEvidence> provenance = candidate.symbolEvidence();
            SymbolSource callerSource = provenance.stream()
                    .filter(item -> item.role() == CodeRelationSymbolEvidence.Role.CALLER)
                    .findFirst().orElseThrow().source();
            SymbolSource targetSource = provenance.stream()
                    .filter(item -> item.role() == CodeRelationSymbolEvidence.Role.TARGET)
                    .findFirst().orElseThrow().source();
            // This synthetic example expects its caller-controlled coordinates to remain assertions.
            if (scope != CodeNumericProof.ProofScope.TARGET_CALL_PREFIX
                    || callerSource != SymbolSource.CALLER_ASSERTION
                    || targetSource != SymbolSource.CALLER_ASSERTION)
                throw new IllegalStateException("COMM proof/provenance contract mismatch");
            long commOffset = candidate.byteOffset().toBits();
            // A PARTIAL outer report can still contain this usable COMM result. Consume the
            // offset only after the relation-local status, usability, proof, and provenance checks.
        } else {
            // Classify insufficiency by diagnostic.code().value(); never treat it as member absence.
        }
    } else {
        // Handle Rejected, Failed, or Cancelled according to the outcome type.
    }
}
```

The coordinates in this example are caller-validated synthetic placeholders. They are not evidence
that a boot image, emulator, or physical device has passed COMM extraction.

Caller assertions require both `sameImageAsserted=true` and a non-blank query assertion. A
caller-supplied `source=EMBEDDED_KALLSYMS` is never trusted by itself: it must match this call's
actual parser result. Embedded/caller conflicts, missing or multiple target BL sites, incomplete
prefix control/data flow, and exhausted budgets remain `INSUFFICIENT_EVIDENCE` and unusable.
Inspect each candidate's immutable `symbolEvidence()` to distinguish `EMBEDDED_KALLSYMS` from
`CALLER_ASSERTION`. Embedded caller+target binding yields `HIGH` semantic confidence; any required
caller assertion yields `MEDIUM`.

## Local call-argument analysis

For an Android-only local call-argument query, keep the prepared `Arm64Image`
owner open and provide caller-asserted symbol roles plus a function window from
that same Image:

The names and addresses in this example are synthetic and cannot be used
unchanged against a real kernel. A real caller must provide resources, symbols,
and ranges that it has selected and validated.

```java
CodeCallArgumentQuery query = new CodeCallArgumentQuery(textImageOffset,
    List.of(
        new CodeCallSymbolBinding("TEXT", "_text", textAddress,
            SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.CALLER_ASSERTION, true),
        new CodeCallSymbolBinding("CALLER", "example_setup", callerAddress,
            SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.CALLER_ASSERTION, true),
        new CodeCallSymbolBinding("TARGET", "example_resource_create", targetAddress,
            SymbolAddressCoordinate.KERNEL_VIRTUAL, SymbolSource.CALLER_ASSERTION, true)),
    List.of(new CodeCallFunctionWindow("example_setup", callerAddress,
        callerEndAddressExclusive, SymbolAddressCoordinate.KERNEL_VIRTUAL)),
    "all addresses were selected from this prepared Image", "example_setup",
    "example_resource_create", CodeCallArgumentRegister.X1);
ExtractionOutcome<CodeCallArgumentReport> outcome =
    AndroidKernelExtractors.analyzeCodeCallArgument(image, query);
if (outcome instanceof ExtractionOutcome.Completed<CodeCallArgumentReport> done) {
    for (CodeCallArgumentSite site : done.report().sites()) {
        for (CodeCallArgumentCandidate candidate : site.candidates()) {
            UInt64 rawArgumentBits = candidate.rawValue(); // exact unsigned X-register bits at BL
        }
    }
}
```

A matching call always remains `UNRESOLVED` with a `SITE_LOCAL_CONSTANT`
value, when one is proved, and an `all_paths_unproved` frontier. The report is
`PARTIAL` when any matching call or incomplete site census exists; `COMPLETE`
means the bounded window was fully decoded and contains no matching direct call.
The caller-provided window and same-Image assertion do not prove control-flow
reachability or symbol authenticity. KSE does not interpret or round the raw
argument.
