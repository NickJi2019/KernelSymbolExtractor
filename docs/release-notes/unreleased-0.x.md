# Unreleased 0.x API changes

### Public API responsibility packages

The main artifact now groups types by caller task: `api.resource` holds artifact
sources, bounded reads, preparation and owned views; `api.fact` holds typed
queries, values, reports and evidence; `api.code` holds instruction, rule and
proof contracts. Detached capability types live in `api.btf`, `api.symbol` and
`api.devicetree`; provider SPI/streaming and existing probe contracts live in
`api.provider` and `api.probe`. Shared numeric types, generic outcomes, exceptions
and producer identity remain in `api`; `api.id.StableCode` is unchanged.

This is an incompatible 0.x migration: 165 former root-level type files have new
packages, including 160 JVM-public types and hidden construction seams. Nested
binary class names and facade parameter/return descriptors change as well.
Existing callers must update imports and recompile; `api.*` does not import its
subpackages. Caller-owned reflection or persisted class names need corresponding
migration. There is no duplicate compatibility model or serialization adapter.
The class and nested-type shapes, validation behavior, blocking entry points and
resource ownership semantics are retained. Sealed families remain complete.

The source/package organization remains inside the same engine artifact; this
batch does not add a separate API artifact or change the engine Maven coordinate.
The separately approved JVM adapter is provided by the same-version
`kernel-symbol-extractor-jvm` artifact, with macOS arm64 native support.
No existing release version is overwritten; the next release must identify this
break explicitly. See the [package map](../reference/module-boundaries.md) and
[updated caller imports](../../README.md#direct-extraction).

### JVM decoder wrapper and shared native source

`io.github.nickji2019:kernel-symbol-extractor-jvm` adds a same-version
dependency on the main artifact and supplies the native decoder on macOS arm64.
The Android artifact continues to supply arm64-v8a. Engine-only installations
have no native decoder; unsupported JVM OS/architecture combinations return the
existing typed native-unavailable result. Select the appropriate wrapper for
the runtime; installing both factories is reported as an ambiguous backend.

The wrappers compile one non-published `decoder-shared` Java/JNI/C++ source
owner with the same pinned Capstone source and legal notices. Each owns its
platform loading and service registration. The JVM loader extracts one fixed
classpath dylib into a process-private temporary file and loads it lazily; there
is no download or persistent native cache. Native handle/thread/close behavior
remains in the shared implementation.

The isolated Java consumer exercises a public Code query through
`KernelExtractors.withCodeRules(...).extract(...)`; current execution evidence
and platform limits are recorded in the project plan below the approved design.

### Direct extraction, provider selections, and structured Code rules

`KernelExtractors.extract(KernelSource, FactQuery<?>...)` and its source-list
variant now return a materialized `CombinedFactReport` after internally closing
all resources acquired by the call. `KernelExtractor` is a reusable immutable
rule configuration from `withCodeRules`; it owns no source or native lifetime.

The builtin catalog contains 15 `task_struct` members: `atomic_flags`, `comm`, `cred`, `normal_prio`, `pi_blocked_on`, `pi_lock`, `pi_top_task`, `pi_waiters`, `pid`, `prio`, `real_cred`, `sched_task_group`, `seccomp`, `tasks`, and `tgid`. Each rule retains its function requirements and specialized proof obligations; an unmatched or incomplete function does not yield a usable offset. The specialized builtin evaluators currently execute on prepared `Arm64Image` views; `ElfCodeRegion` supports caller structural patterns, while builtin ELF binding remains unsupported (`code.builtin_binding_pending`).

The default uses builtin rules, the rule-only overload replaces them, the base
plus additional overload appends, and an empty rule configuration disables Code.
Hard extraction and cancellation terminals have named unchecked exceptions;
individual unsuccessful facts remain report results. The advanced prepare and
analyzePrepared entry points retain explicit outcomes and caller ownership.

All `FactQuery` records now include immutable `ProviderSelection`. Retained old
constructors select all applicable providers. Selection is part of query equality;
queries for the same fact with different selections have separate results. These
record component changes affect reflection and caller-owned serializers during
`0.x`, even when an existing constructor call still links. `CandidateEvidence`
and source/provider fact attempts also gain optional typed rule observations,
while their existing constructors remain available.

The pure `KernelExtractors.merge` now accepts `List<? extends FactReport>` and an
explicit target request. Reports need not have an identical request. Evidence,
attempts, and coverage are projected to the target selection, and supported raw
verification is recalculated. Empty reports are legal and produce incomplete
NO_INPUT results. A policy change lacking enough raw supporting observations
rejects the whole projection with `merge.verification_unavailable`. A failed
obligation is not erased by a later successful retry.

New structured Code descriptions include returned scalar loads and callee
argument addresses, plus finite builtin proof/function requirements. The report
retains caller/builtin provenance, dependencies, raw and typed sites, mapping
interpretation, and specialized proof results. Missing decoder/dependencies are
visible incomplete paths and do not suppress other provider candidates. The
engine artifact itself has no bundled native decoder. The JVM and Android
wrappers discover their same-version adapters lazily through service metadata;
configuration itself does not load native code.

`SymbolSource.PROVIDER_EVIDENCE` distinguishes resolved SYMBOL facts from explicit
caller assertions and same-Image embedded lookup. `CodeSymbolBinding` and
`CodeRelationSymbolEvidence` gain optional backing `SupportingFact` components,
with old constructors retained. Provider-backed coordinates require a matching,
usable, unique text-relative SYMBOL fact with actual source evidence. They do not
by themselves upgrade COMM's semantic confidence to the embedded dual-source HIGH
case. Their record reflection/serialization shape changes are part of this 0.x
migration.

Preparation can expose discontiguous `EmbeddedKallsymsTable` children and saved
`IomemText`; resource lists can contain more views than before. Symbol extraction
reuses prepared layouts, parent/child aliases do not duplicate an occurrence, and
independent non-overlapping validated tables keep their separate observations.
Competing interpretations of one occurrence remain ambiguous. Iomem labels are
not automatic kernel-load evidence. The existing native/JNI decoder proof gates
and caller-owned output serialization remain in force.


### Shared physical-coordinate validation for usable relations

Every usable `CodeMemberRelationResult` now requires its existing
`textImageOffsetEvidence` component to contain the originating query's `_text`
Image offset. Construction checks unsigned, non-wrapping mapping for every
observation's selected PC, every PC in its instruction chain, and every symbol
evidence coordinate; observation and symbol Image offsets must agree with that
mapping. `CodeMemberRelationReport` additionally rejects any usable relation
whose anchor differs from the report or whose observations do not all carry the
report `ResourceOrigin`. These public checks do not treat
`ResourceOrigin.sourceLength()` as the effective prepared Image length.
They validate the supplied immutable DTO only: even when a manually constructed
usable DTO passes the shared coordinate checks and its relation-specific raw and
typed gates, that does not prove the encoded words were read from the Image or
that the CFG or value chain is complete. Those provenance and completeness
claims require the library's bounded production analysis.

The retained five-argument result constructor still supplies an empty Optional.
It remains valid for nonusable results but now rejects `usable=true` for every
relation with `INVALID_VALUE`. This is an intentional incompatible semantic
change during `0.x`; the six-component record shape itself is unchanged from
the earlier SECCOMP addition. Relation-specific raw, typed, proof, lineage, and
symbol gates remain in force, including SECCOMP and the PI_WAITERS entry-prefix
contract. Decoder/JNI/native and Maven identity are unchanged.

### PI_WAITERS address-relation validation

The existing blocking code-member relation API can now produce a usable
`PI_WAITERS` candidate only for an exact, unshifted `ADD X1, X0, #imm12`
address passed to a uniquely bound same-Image `rb_erase` call. The public
result constructor independently checks the proof shape, raw and typed ADD/BL
identity, symbol evidence, and one unsigned non-wrapping mapping from text PCs
to Image offsets. CALLER evidence identifies the bounded function entry and may
precede the selected ADD after a producer-certified register-preserving prefix;
the public gate requires `caller <= ADD < BL` and `ENTRY_X0@caller`. It rejects
caller-coordinate subtraction underflow and
access or target addition wraparound, including forged DTOs whose wrapped
values otherwise compare equal. The raw BL target check likewise treats its
signed PC-relative delta inside the UInt64 address space: positive and negative
branches may cross Java's signed `long` boundary, but positive UInt64 wraparound
and negative UInt64 underflow are rejected before target equality is accepted.
Legal UInt64 coordinates with the high bit set remain accepted; no public
record component or method signature changed.

Pre-witness structural rejection, invalid target binding, and typed BL target
contradiction continue to use the generic stable code
`code_member_relation.incomplete`; diagnostic messages are descriptive rather
than classification keys. The PI_WAITERS-specific
`code_member_relation.pi_waiters_add_unshifted_required` code applies only
after an `EntryDirectAdd` witness has been selected and fails its exact ADD
gate. These synthetic contract checks do not establish support for a real
kernel Image, device, downstream integration, or published artifact.

### Breaking change to typed AArch64 mnemonics

`Aarch64Instruction.Mnemonic` now appends `PACIASP`, `AUTIASP`, `BRK`, `PRFM`,
`LDXR`, `STXR`, `DMB`, `LDP`, `BICS`, `ORR`, `STLXR`, and `LDRSW`. Source callers with exhaustive enum switches
must recompile and handle the new constants. The Android decoder recognizes
only the verified operand forms: fixed PACIASP/AUTIASP encodings, BRK immediate,
unsigned-immediate PRFM, 64-bit plus verified 32-bit LDXR/STXR, DMB immediate,
64-bit LDP signed offset or post-index, zero-shift BICS X, non-alias zero-shift
ORR W, ORR X with the third input shifted left by 32, LDRSW X unsigned-offset,
and STLXR with W status, X value and an X/SP base. Nearby aliases and
unsupported widths, shifts, or addressing forms remain `Other`. This 0.x
change also moves the 19 fixed target-path sites covered by those exact forms
from `Other` to recognized records, so `CodeScanSummary` counts can change.

A recognized BRK is an exception frontier and has no proved ordinary
fallthrough in member-relation control flow. The local call-argument trace stops
conservatively at each newly recognized mnemonic; typed recognition alone does
not prove register or memory effects, a return path, a CRED offset, or real
kernel support.

Typed `LDRSW` and shifted `ORR X` were decoder projections only in R2-G8a.
The later PID/TGID relation batch below adds their narrowly verified packed-value
effects; unsupported forms remain conservative unknown effects.

### Tested environments

These results apply to the local, unsigned snapshot built on 2026-12-14.
See [consumer requirements](../../README.md#consumer-requirements) for the
build settings and dependencies.

- The [updated Java sample](../plan/kernel-symbol-extractor-plan.md#provider-sample-boundary)
  ran on Temurin 17.0.21.1 and Oracle JDK 21.0.11 and 25.0.3 on macOS arm64.
  All three runs used the same compiled classes and dependencies. They
  covered provider selection for mixed requests and rejection of reports
  that exceeded the provider's declared scope.
- The [Android checks](../plan/kernel-symbol-extractor-plan.md#report-caller-javadoc)
  ran on arm64-v8a emulators at API levels 31, 33, 34 and 35. API 35 was
  tested with both 4 KiB and 16 KiB pages. Each environment passed 19 library
  tests. The [updated sample tests](../plan/kernel-symbol-extractor-plan.md#staged-resource-art)
  passed in all five configurations. They checked native library loading,
  resource preparation and failure handling, and access to a synthetic
  report after its resource owner closed.

An [additional decoder test](../plan/kernel-symbol-extractor-plan.md#art-operand-parity)
failed on the API 31 emulator. The debug test APK returned `OTHER` for a
synthetic instruction that the test expected to classify as `MOVN`. The
release AAR contains a different native binary. This case remains unverified
on that binary and on the other emulator configurations. Eleven library
instrumentation methods, physical devices and other ABIs remain untested
for that earlier snapshot.

A subsequent [R2-A fix](../plan/kernel-symbol-extractor-plan.md#r2-a-修复后验证与终态)
accepts Capstone's public `MOV` ID only when the original instruction encoding
proves `MOVN`. On the API 31 ARM64 emulator, the updated Debug native vector
test completed all original 15 vectors and added positive and negative
controls. The isolated Android sample exercised the staged Release AAR through
the public code scan and call argument APIs. Host tests passed 3/0/0/0, Debug
instrumentation passed 6/0/0/0 and the isolated sample passed 4/0/0/0
(pass/failure/error/skip). The two APK paths were tied to their respective
native binary hashes in the plan. This does not establish real image or
physical device support.

R2-G1 adds eight bounded typed instruction forms and a BRK exception frontier.
On an API 31 arm64-v8a emulator with 4 KiB pages, the staged Android caller
matched all 12 fixed sites in the opt-in GKI Image through the public code scan;
the native authored-vector and lifecycle selection passed 6/0/0/0. The same
real-input method passed 1/0/0/0 and still returned a partial, unusable CRED
report with 16 diagnostics at the delivery limit. This evidence does not prove
an offset, a complete function, a physical device, or general kernel support.

R2-G9a appends `AND` to the public and internal AArch64 mnemonic enums and
recognizes only the exact 64-bit `AND Xd, Xn, #0xffffffff` form with general
register operands. It also gives exact private effects to the fixed
`STP X29, X30, [SP, #-16]!` and `MOV X29, SP` prefix forms, and rejects `BL`
raw/detail target contradictions before a direct-call effect is produced.
Existing wire IDs and enum constants retain their order; nevertheless, source
callers that use an exhaustive enum `switch` may need to add an `AND` branch
when they recompile. This batch does not implement the COMM recipe, produce a
COMM offset, or remove conservative `MAY_RETURN` handling.

R2-G10b appends `BTI` to the public and internal AArch64 mnemonic enums. The
Android adapter recognizes only the exact `BTI c` word `0xd503245f` when
Capstone reports its public BTI instruction ID with zero explicit operands;
`BTI j`, `BTI jc`, ordinary HINT encodings, contradictory raw words and
nonzero operand or trailing wire fields remain rejected. The exact typed
zero-operand form preserves general-purpose registers on its normal
fallthrough path. Existing wire IDs and enum constants retain their order,
but source callers using exhaustive enum switches must add a `BTI` branch when
they recompile against this incompatible 0.x enum addition. This change alone
does not make the existing PID/TGID recipe usable, pass the full boot gate, or
prove physical-device or general kernel support.

R2-G12b appends `LDAR` to the public and internal AArch64 mnemonic enums without
reordering existing constants. The Android adapter recognizes only exact
`LDAR Wt, [Xn|SP]` and `LDAR Xt, [Xn|SP]` zero-displacement, no-writeback forms
whose raw W/X encoding, Capstone instruction ID, destination write, memory
read, register widths and complete wire fields agree. Destination WZR/XZR is
retained as the typed zero-register operand. `LDARB`, `LDARH`, `LDAXR`, `LDXR`,
ordinary `LDR`, contradictory raw/detail pairs and malformed trailing fields do
not borrow this typed form. Recompiled source callers with exhaustive enum
switches must add an `LDAR` branch, and previously `Other` LDAR records can now
increase `CodeScanSummary.recognizedWords()` while decreasing `otherWords()`.
This decoder-only change does not add a proved instruction effect or establish
a CRED/REAL_CRED offset, usable relation, physical-device result, or general
kernel support.

R2-G9c implements the public COMM relationship. It appends `ADDRESS` to
`CodeAccessObservation.Direction` (only `ADDRESS` uses width `0`), adds
`CodeNumericProof.ProofScope`, and adds immutable symbol provenance to
`CodeMemberRelationCandidate`. The old five-argument `CodeNumericProof` constructor defaults to
`BOUNDED_FUNCTION`; the old seven-argument candidate constructor defaults to an empty evidence
list. These compatibility constructors preserve their JVM descriptors, but adding record
components changes record component lists, generated equality/hash/string behavior, and source
exhaustiveness assumptions in this 0.x release. Recompile callers and handle the new enum value.

COMM now performs one bounded raw BL census, reuses those raw words for its target-prefix CFG and
dataflow witness, and returns a usable `CODE_INFERRED` candidate only for a unique
`bpf_get_current_comm` to `strscpy_pad` MRS/ADD/MOV-X1/BL chain with explicit embedded or
same-Image caller provenance. This does not claim a BTF layout, complete boot-image support,
physical-device support, or publication.

R2-G11c additively extends that COMM contract to the orthogonal combinations of target
`strscpy_pad` or `strncpy` and producer chain MRS/ADD-same-register/MOV-X1/BL or direct
MRS/ADD-X1/BL. An explicit `TARGET` remains strict and never falls back to the other name; without
one, a single raw census must select exactly one named physical BL. The access role and call proof
token carry the selected target name, and a three-site chain never claims a MOV site. Existing
`strscpy_pad` four-site strings and behavior remain unchanged. This is a 0.x behavioral extension,
not proof for an untested Image, emulator, physical device, or formal release.
Callers that manually construct a usable COMM DTO must now provide the exact ordered three- or
four-site proof list; reordered, duplicate, or additional proof tokens are rejected.

The shared ADD/SUB-immediate effect now accepts only the raw unshifted form with
bits 23:22 equal to `00`. A valid ISA form with bit 22 set is conservatively
reported as unsupported because the current typed instruction projection carries
the unshifted `imm12` but no immediate-shift field; bit 23 set is a contradictory
encoding for this instruction class. Manually constructed usable COMM and PRIO
results now independently verify the selected raw ADD/SUB class, width, operation,
registers and `imm12` against the typed chain. COMM also requires the ViaMove chain
to preserve the same task-derived ADD register until the MOV into X1, while the
DirectAdd chain must write X1 directly. Public DTO shapes are unchanged. Paths that
were previously accepted by misreading bit 23 as the shift bit can now become
incomplete and unusable; this does not claim general shifted-immediate support or
raw certification of every COMM instruction.

`CodeMemberRelationId.SECCOMP` now has an implemented bounded
`prctl_get_seccomp` recipe. A usable `MEMBER_ADDRESS/HIGH/CODE_INFERRED`
candidate requires a complete and unique raw/typed `MRS SP_EL0` → W32 LDR →
W0 return chain; the reported displacement is the embedded
`task_struct.seccomp` base because `mode` is its zero-offset first member, not a
separate mode/filter submember offset. Missing roles, incomplete or conflicting
flow, multiple returns, invalid W32 unsigned-load displacements, and
SECCOMP-scoped bindings remain unusable or fail through their existing typed
call-level path.

The public `CodeMemberRelationResult` record appended
`Optional<UInt64> textImageOffsetEvidence` in this earlier slice. Its original
SECCOMP-only semantics are superseded by the shared usable-relation contract at
the top of these release notes.

This is a `0.x` record-shape change: the generated accessor, record component
list, whole-record equality/hash/string behavior, reflection results, and any
caller-owned serialization of the record now include the new Optional. The
retained five-argument constructor preserves existing nonusable constructor calls
by supplying `Optional.empty()`. The shared contract above now rejects every
usable result passed through that legacy overload. No caller-owned
serialized format is migrated by the library. Decoder/JNI/native contracts,
Maven identity, and publication coordinates are unchanged.

The applicable same-source verification gates for this public model change
passed: the complete engine suite reported 938 tests with 42 skipped, Android
host tests reported 34 tests with 3 skipped, and the isolated Android consumer
reported 17 tests, all with zero failures and errors. K1/K2, API dependency and
source-boundary checks, native release AAR verification, publication metadata,
and isolated Java/Android consumer builds also passed. These synthetic, host,
and packaging results do not claim a real boot Image, device, downstream
production integration, or formal Maven release.

R2-G3 changes the observable result for incomplete CRED analysis. When three
distinct physical Image sites provide a `commit_creds` load, `commit_creds`
release store, and `prepare_creds` load with a common displacement, the existing
immutable result now retains a provisional candidate. It remains
`INSUFFICIENT_EVIDENCE`, `usable=false`, `LOW`, and `CODE_INFERRED`; its numeric
proof is `taskBaseProven=false`, `displacementConsistent=true`,
`rangeComplete=false`, and `cfgComplete=false`. Its observations contain only
the selected three sites. Multiple provisional candidates are ordered by
displacement. They are investigation aids and must not be projected as member
offsets. Physical identity conflicts still suppress all candidates, and an
incomplete analysis with no common displacement continues to report
`INSUFFICIENT_EVIDENCE` rather than `NO_MATCH`.
Complete-input CRED decisions and public Java signatures are unchanged.

### PRIO code-member relation

`CodeMemberRelationId.PRIO` now has an Image-backed recipe through the existing
blocking Android member-relation facade. It requires a bounded `task_prio`
function whose typed reachable instructions prove an entry-X0-relative W32
load, a raw/typed-verified SUB immediate derived from that load, and exactly one
normal RET receiving the derived W0 value. Complete proof produces one
`prio` / `MEMBER_VALUE` / `HIGH` / `CODE_INFERRED` candidate. Its single
`task_prio.return_sub_immediate` observation contains the ordered LDR, SUB and
RET instruction chain and reports `ENTRY_X0@<entry-pc>` as the task-base
origin. No fixed offset or scheduling constant is used as a fallback.

This changes PRIO from `recipe_not_implemented` to an implemented result and
adds PRIO-specific structural checks when constructing a usable
`CodeMemberRelationResult`. Unsupported shapes, incomplete paths, and zero or
multiple reachable returns remain insufficient and unusable. Symbol bindings
are now checked per relation: a binding for another relation does not make PRIO
pending, while a PRIO binding is still explicitly unsupported. The Java-only
isolated consumer can compile and inspect these existing DTOs but does not gain
a JVM decoder or PRIO execution facade.

### PID/TGID packed code-member relations

`CodeMemberRelationId.PID` and `TGID` now have Image-backed recipes through the
existing blocking Android member-relation facade. A single or paired request
analyzes one canonical bounded `bpf_get_current_pid_tgid` function once with one
reader, decoder, graph and budget ledger. The narrow grammar requires an
SP_EL0-derived task base, a CBZ guard, physically distinct READ4 sources using
LDRSW X and LDR W, ORR X with the zero-extended input shifted left by 32, one
packed RET and one raw/typed-verified MOVN guard RET. Every reachable return and
the graph, task and value-flow completeness gates must be accounted for.

A usable PID candidate owns the unshifted signed source offset; a usable TGID
candidate owns the shifted zero-extended source offset. Each candidate contains
exactly two observations, ordered own source then peer source, with stable roles
`task_pid.packed_unshifted_signed` and
`task_tgid.packed_shifted_zero_extended`. Both observations carry the same
physical-PC-ordered bounded typed chain. That chain is inspectable site evidence,
not a replay of the producer's complete CFG or completeness gates. Public result
construction now rejects a usable PID/TGID candidate unless labels, proof flags,
READ4 roles, independent coordinates, own offset, SP_EL0 origin, typed source to
ORR slots, packed RET and guard constant structure all agree.

R2-G10c expands that public evidence shape without adding record components or
enum constants. The original eight-site chain remains accepted. A producer may
now also return the exact eleven-site chain `BTI c, MRS, CBZ, PACIASP, LDR W,
LDRSW X, AUTIASP, ORR LSL #32, RET, MOVN, RET`; both PID/TGID observations retain
all eleven sites and their encoded words. A usable public result accepts only the
fixed marker words with zero typed operands, the existing two distinct READ4
sources, both returns, and the same guard/load/ORR structure. Other inserted,
missing, reordered, or altered marker shapes remain unusable, and direct forged
`usable=true` construction still fails with `usablePackedTaskIdRelationProof`.
Because callers may inspect observation chain length and contents, this is an
observable 0.x DTO evidence-shape change and callers should handle both exact
forms after recompiling. It does not add a fixed PID/TGID offset or establish a
full-boot, physical-device, downstream-production, or published-release result.

This changes PID and TGID from `recipe_not_implemented` to implemented results.
When both requested explicit windows resolve but identify different canonical
functions, both relations are insufficient with stable code
`code_member_relation.paired_window_conflict`; its message is not a classification
key. A missing window or same-relation binding affects only that relation, while
the other valid relation may still complete from the full paired witness. No
fixed member offset, MOVN constant, kernel-family table or fallback extractor is
used in production.

### Android collection compatibility

Fixed an Android resource preparation failure on API 33. The engine used
`Stream.toList()`, which requires API 34. Preparation, analysis, and report
merging now collect results with APIs available at the existing minimum SDK.
Public signatures and verification policies are unchanged.

### DeviceTree report merging

Fixed a `ClassCastException` when merging or appending reports with DeviceTree
candidates, including properties used as supporting facts for physical regions.
Existing callers can merge reports after closing prepared resources. Public
method signatures are unchanged.

### Breaking change to Code member relation diagnostics

Four cases previously reported as `code_member_relation.incomplete` now have
distinct values in `CodeRelationDiagnostic.code().value()`.

| Condition | New code |
|---|---|
| The requested relation has no implementation, with or without bindings | `code_member_relation.recipe_not_implemented` |
| The relation has an implementation and the query contains a binding for that relation | `code_member_relation.symbol_binding_pending` |
| Observations for one Image offset disagree about the PC, raw word, or typed decode | `code_member_relation.physical_site_conflict` |
| Required CRED roles only repeat physical instruction sites and cannot form an independent three-site proof | `code_member_relation.physical_evidence_not_independent` |
| Requested PID and TGID windows both resolve but identify different canonical bounded functions | `code_member_relation.paired_window_conflict` |

Other insufficient observations keep `code_member_relation.incomplete`.
At the time of this diagnostic-code split, Java signatures, diagnostic counts,
messages, `INSUFFICIENT_EVIDENCE` and `PARTIAL` were unchanged. R2-G3 later
adds one named primary message before bounded frontier samples on incomplete
empty-candidate paths; the total diagnostic limit remains 16. Callers matching
only the old code will miss the split cases. Check status and usability first,
then use the new codes for details. Across versions, leave generic and unknown
reasons unclassified.

CRED candidates now require distinct physical instruction sites for the
`commit_creds` load, `commit_creds` release store, and `prepare_creds` load.
Overlapping function windows remain valid when they contain an independent
three-site proof. Repeated role references alone no longer produce a usable
`MATCH / HIGH` candidate. Public method signatures are unchanged.

### Publication and analysis changes

The planned release uses three artifacts at the same version.
`io.github.nickji2019:kernel-symbol-extractor` contains the Java API and JVM
engine, and `io.github.nickji2019:kernel-symbol-extractor-android` contains
the Android facade and depends on the main artifact. The new
`io.github.nickji2019:kernel-symbol-extractor-jvm` contains the macOS arm64
decoder provider and depends on the main artifact. The former separate API
and engine coordinates are not published. This topology change is local
staging work and does not indicate a Maven Central release.

### Breaking change to resource ownership

Both `KernelAnalyzer.analyze(...)` overloads that took `KernelInput` roots
have been removed. Recompile Java and Android callers against the prepared
resource API. Independent conversion, scan, and `DeviceTreeChild` APIs remain
available.

1. Call `KernelResources.prepare(source)` for each selected `KernelSource`.
2. Check for `PreparationOutcome.Ready` before accessing the owner. Use
   try-with-resources for every `PreparedResources` owner, including when a
   later preparation fails.
3. Select the views needed for the request and call
   `analyzePrepared(request, resources)`. Keep their owners open until the
   blocking call returns. Handle rejection, failure, and cancellation before
   accessing a completed report.

The overload with explicit `ProviderCall<?>` values runs those calls before
built-in prepared BTF and Symbol analysis. Two additional overloads accept
per-image offsets, with the last also accepting explicit DeviceTree child
bindings. A binding must refer to an open prepared blob. The BTF search now
covers the full prepared Image view, including bytes beyond a declared Image
size.

The analyzer plans initialized-object dependencies internally. Inspect the
`SupportingFact` references in `CombinedFactReport` for those dependencies.
Hidden dependencies stay out of the top-level request. The report preserves
conflicting candidates and evidence. A failed or conflicting required
dependency prevents an initialized-object value. The earlier
`AnalysisRequest.withObjectDependencies(...)` path and
`StaticDataInput.AndroidBootForAnalysis` have been removed.

### Code raw Image declared-size compatibility

Code analysis now distinguishes an ARM64 raw Image header's declared in-memory
size from the bytes actually present in the file. A valid nonzero declaration
larger than the file no longer fails with `code.image_size`; Code may read only
the file-backed range, and a caller window extending past that range is still
rejected before the decoder opens. Invalid declarations (including values from
1 through 63 and values with bit 63 set), endianness checks, and Android boot
payload bounds are unchanged.

### Breaking change to the BTF provider input

`KernelExtractors.btf()` returns `KernelStreamingProvider<KernelResource>`.
The old `List<BtfMaterial>` and intermediate `BtfInput` call sites must
migrate. The `BtfInput.Raw` and `BtfInput.Materials` types still exist, but
neither implements `KernelResource`.

| Caller operation | Current input |
|---|---|
| Direct `extract` or `scan` on the JVM provider | One prepared `BtfTable` or `Arm64Image` |
| Direct `AndroidBtfProvider.extract` | One prepared `BtfTable` or `Arm64Image` |
| `KernelExtractors.extractBtf(request, tables)` | Caller-ordered `List<BtfTable>` with all owners open |
| Explicit `KernelBtfConversions.from*` or `AndroidBtfConversions.from*` | The original source and target, returning a separate conversion outcome |

For standalone tables, pass `KernelSource.rawBtf(source, target)` to
`KernelResources.prepare(...)`. The built-in provider cannot consume a
conversion material. See the [prepared resource example](../../README.md#prepared-resources).

### Other API and behavior changes

The Android Code API changed incompatibly in D. `AndroidCodeProvider`,
`CodeReport`, `CodeWindow`, `ProbeSpec.CodeSpEl0Read`, `RecognitionCall.Code`,
and the three Code-specific `EvidenceLocation` variants were removed.
Use the blocking `AndroidKernelExtractors.scanCode(CodeInput, CodeRange,
KernelRecordSink)` entry. It streams one `CodeWord` for every raw instruction word,
with its PC, Image offset, typed decode state, and a final `CodeScanSummary`.
The caller owns instruction interpretation, including `SP_EL0` decisions.

A3c adds blocking `KernelExtractors.extractStaticData(AnalysisRequest,
Arm64Image, FactReport, UInt64)` for caller-selected prepared Images. It uses
the typed object query's exact layout and `TEXT_RELATIVE` symbol dependencies,
preserves mixed request order, and reports module objects as unsupported. The
existing direct provider still accepts `StaticDataInput.AndroidBootWithFacts`.
Prepared Image candidates retain Image-local locations and root/container
provenance. Keep the selected `PreparedResources` owner open through the call.
`textImageOffset` is the byte offset of `_text` within that prepared Image view.

For source-backed prepared Images, public `readFully` reports a source
`AccessDeniedException` or `SecurityException` as an `IOException` with the
message `input.denied`. Provider reports have their own failure mapping.

The unused `BtfStreamInput.Raw` type has been removed.
`KernelRecord.FactEnd.Conflict` no longer carries a distinct value count.
The stream still delivers every candidate. `FailureStage.RESOURCE` identifies
a recoverable allocation failure during a scan.

E2a adds blocking `KernelBtfConversions.scanFromSysfsVmlinux`,
`scanFromAndroidBoot`, `scanFromArm64Image`, and `scanFromVmlinux`, with
matching `AndroidBtfConversions` methods. Each explicitly selected route
streams the three scalar BTF query kinds through the same parser as raw BTF.
Container and gzip/legacy LZ4 conversion now use per-call bounded reads and,
for compressed Image bytes, a temporary random-read file instead of a full
Image or BTF byte array. The `from*` material methods remain eager.
E2b adds streamed `StructLayout` records to raw and the four source-specific
scans. Layouts arrive as candidate, type and member records with exact bit
offsets. Incomplete candidates can be aborted, and complete layouts are
compared token by token for value or conflict. A failed or cancelled scan
does not produce a usable summary. Check source, provider, and fact terminals
before using emitted candidates.

E3a removes arbitrary whole-source, row, symbol, and string-table quotas from
the blocking `scanSymbols` text and ELF paths. ELF section headers are read on
demand, and the `_text` anchor check retains only one value and a conflict bit.
A recoverable allocation failure in the streaming parser is reported as
`FailureStage.RESOURCE`. Source read and cleanup failures remain distinct.

E4d1 removes fixed whole-source, text-byte, record, line/name, ELF-section,
symbol-count, and string-table limits from compact `symbols().extract` for
`SystemMap`, `KallsymsText`, `ProcKallsyms`, and `Vmlinux`. It reuses the
streaming parsers, keeps requested exact/neighbor evidence and only the unique
`_text` anchor needed for text-relative queries, and reports anchor conflicts
as unavailable. Symbol requests and reports are bounded by Java
representation, checked-long arithmetic, and resources actually available on
this route. Source cleanup failure takes precedence over a pending
read/allocation result and prevents report delivery; public method signatures
and the existing record-scan contract do not change.

E4d2 changes the public `BtfData.MAX_BYTES` meaning from the former 128 MiB
limit to `Integer.MAX_VALUE`, the largest table size representable by its
`ByteBuffer`-backed data model. It adds public `BtfDataFillBridge.copyFrom(...)`,
which synchronously copies validated chunks into one owned `BtfData`; callback
errors propagate and incomplete tables are not returned. The five explicit
`KernelBtfConversions.from*` routes now share streaming discovery and remove
their former fixed source, decoded-Image, gzip-header/padding, ELF section/name,
temporary-storage, and BTF-discovery rejection quotas. Inputs still obey format
and integer representation boundaries, checked arithmetic, and available
resources; this does not guarantee that every representable table can be
allocated.

For AndroidBoot and Arm64Image BTF discovery, a geometrically valid embedded
BTF span now claims its bytes: magic-looking sequences inside that span are
treated as table payload, and discovery resumes at the checked span end. This
can turn a previously corrupt or ambiguous result caused by an in-table false
header into a unique conversion. Typed extraction still reports malformed
records in the claimed table and does not fall back to an in-span nested
header. Invalid candidates outside a claimed span remain corrupt, and two
non-overlapping valid tables remain ambiguous. Raw BTF, sysfs, and ELF routes
keep their existing discovery behavior.

F0a-R introduces a keyless typed query and result contract. Build queries with
`FactQuery` factories and `AnalysisRequest.of(...)`; the query’s semantic fields
and `FactScope` now identify a fact. Unscoped factories use `KernelImage`, and
module facts use an explicit `KernelModule(moduleName)` scope. Module addresses
can be represented relative to a named section. `FactReport` exposes typed
`result(query)` values, safe provider/source summaries, and evidence provenance;
it no longer exposes legacy raw parser reports or string-key fact lookup.
External direct providers remain supported through typed `FactEntry` results
and `ProviderFactReport`; those reports can enter the same pure typed merge as
built-in provider results. The engine currently adapts its existing parsers at
the boundary. This API change does not add FDT/DTBO orchestration, physical
layout parsing, `.ko` parsing, or new source preparation.

The former report API has been removed without a compatibility facade.
`AndroidKernelRecognizer`, `AndroidKernelReports`, `RecognitionReport`,
`CandidateResult`, `FactLookup`, `CandidateFactReport`, `MergedReport`, and the
other legacy report DTOs are no longer available. Android callers should use
`AndroidKernelExtractors.analyzer()` with `KernelExtractors` providers and
`ProviderCall` inputs, or call a typed provider directly; inspect facts through
`FactReport.result(query)`. `KernelExtractors.merge(...)` accepts typed
`ProviderFactReport` objects and returns the same `CombinedFactReport` model as
the analyzer. Object-based reports preserve shared `ProviderAttempt` and
`SourceAttempt` references across their evidence graph. This is an incompatible
change within the unreleased `0.x` line; consumers must recompile and migrate.

F2 adds blocking typed queries for a named physical region, kernel physical
load, and kernel physical offset, each bound to an explicitly selected FDT
view. The current provider can return a `PHYSICAL_LAYOUT` candidate from the
supported UEFI `[MemoryMap]` text in `/sw/uefi/uefiplat:payload`; its evidence
means firmware declaration only. The region base is not used to infer either
address query. On a successfully scanned view without another source, load and
offset each return a complete `NO_CANDIDATE`; those provider paths remain
`NOT_RUN` until their gates close.

A3b changes Symbol extraction to consume caller-prepared `KernelResource` views.
`KernelExtractors.symbols()` now accepts `KernelResource` in `supports` and
`extract`, and `KernelExtractors.scanSymbols` / `KernelScan.scanSymbols` accept
`KernelResource`. Prepare a System.map, saved kallsyms/proc snapshot, Android
boot Image, or ELF vmlinux with `KernelResources.prepare(source)`, then
pass the returned `SymbolText`, `Arm64Image`, or `ElfSymbolTable` view directly
to the Symbol entry point while its `PreparedResources` owner remains open.
This is an incompatible API change in the unreleased 0.x line. Recompile
callers after migrating.

A3d changes the public DeviceTree scan API incompatibly. The former
`scanDeviceTree(DeviceTreeView, List<KernelInput>, DeviceTreeRecordSink)`
signature has been removed from both JVM and Android facades. Prepare the
selected source with `KernelResources.prepare(source)`, select its
`FdtBlob` resources, then call `scanDeviceTree(FdtBlob, sink)` for a single
base or `scanDeviceTree(FdtBlob, orderedOverlays, sink)` for a composite. Keep
all selected `PreparedResources` owners open until the synchronous scan returns.
