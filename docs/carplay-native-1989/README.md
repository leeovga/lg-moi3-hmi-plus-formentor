# Native compatibility layer — LG MOI3 1989

**Phase: offline compatibility diagnostics and blocked backend. Not a native receiver implementation or an installer.**

Target configuration: CUPRA Formentor (2022), LG MOI3, firmware 1989,
HMI H42.325.153. The designated profile/train in the prototype are
MOI3-LG-SE-1989 and MOI3_EU_SE_R9890L; actual installed fingerprints and
firmware train remain unverified. Only this experimental branch is affected.

## What this phase adds

```text
Authorized local metadata / file headers -> static_review.py -> review report
Supplied diagnostic capture -> Native1989Compatibility.inspect -> route hint
                                               (no positive native proof)

Existing V2 menu -> durable worker -> OfflineReceiverAdapter
                                     -> BlockedBackend (UNAVAILABLE)
                                        no delegate, no dispatch
```

- A read-only diagnostic boundary specific to 1989 which validates evidence
  shapes against source-evidenced identifiers, separate origins, subject
  identity, capture round, time bounds and transport. Conflicting or incomplete
  claims cannot form even a positive diagnostic route hint.
- A permanently blocked adapter extension point compiled against the unchanged
  receiver contract and V2 menu/worker. It contains no supplier calls, native
  commands, device paths, threads, sockets, JNI, new permissions or effect
  delegate. Matching reports do not unlock it.
- A read-only static reviewer for separately authorized copies of firmware and
  reference metadata. Compares reported digests to actual bytes and inspects
  ELF headers, not instructions or dynamic dependencies. No downloads,
  launches, extraction, imported vendor code or firmware modifications.

No previous runtime/menu, installer, original Android Auto implementation,
receiver control, or firmware is modified. No package is deployable as a result
of this phase.

## Source evidence and mapping

All links are pinned to the preceding commit in our fork,
[3af993342f546021605fd0dd6b427737de4d2047](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/tree/3af993342f546021605fd0dd6b427737de4d2047).

| Boundary | Public source evidence | What remains to verify |
| --- | --- | --- |
| General HMI compatibility | [README.md](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/README.md): LG MOI3 SE/CUPRA platform, H42.325.153 and 1988/1989. | Exact installed platform, train, profile and boot identity. General support is not native CarPlay support. |
| Installed inventory | [carplay_trial.py (payload)](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/Tools/hmi-oncar/usb_install/carplay_trial.py#L65-L91): installed compatibility variant 1989, claimed native support, matching receiver inventory, target and release, firmware hashes. | Authorized reference, actual inventory matching the full installed release, firmware fingerprints and authentic profile; no assumptions based on the boolean alone. |
| Display | [carplay_trial.py (surface/route)](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/Tools/hmi-oncar/usb_install/carplay_trial.py#L154-L173): collection plus detail, string internal identifier 33, UUID, navi-kombi-display, 1280x480, native or projected route. | Authentic, coherent observations from the same boot/session; ownership independent from route. |
| Java API and modules | [BUILD.md](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/BUILD.md) and [module_tools.py](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/Tools/hmi-oncar/module_tools.py): main supplier JAR hash, loader/configuration and module inventory, Java 8 bytecode and module API. | Actual supplier main/DSI/OSGi classes, exact APIs, module conflict checks and linkage. |
| ARM runtime | [selftest_arm.py](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/Tools/hmi-oncar/selftest_arm.py): AArch64 Java runtime, main JAR MIBHMI-STD-H42.325.153-bin.jar, runtime hashes and loader discovery/linkage check. | AArch64 JVM actual files and link test. **The JVM architecture is not proof of the separate receiver/helper ABI.** |
| Receiver | [carplay-receiver-control.py](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/Tools/moi3-aa-cluster/carplay-receiver-control.py): exact profile/assets, loaded/capability evidence, lock, owner receipt and gate identity. | Authenticated read-only evidence and review of native ownership/locking, expected receiver/header/dependencies, verified semantics and bounded native operations. |
| Video | [carplay_stream.h](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/3af993342f546021605fd0dd6b427737de4d2047/Tools/moi3-aa-cluster/carplay_stream.h): versioned AIDM/H264 parser, generation and geometry checks. | Actual negotiated secondary display, independently confirmed presentation, timing and transport/owner association. |
| Restore | Existing receiver/guard and trial source, plus [our V2 receiver contract](../carplay-receiver-adapter/README.md). | Guard-owned causal readback, preserved OEM/AA providers, safe bounded recovery and explicit operator review of uncertain outcomes. |

**Important identity distinction:** string `33` selects the secondary
navigation rendering-surface record. `surfaceid://7005` is the projected
route name, NOT an interchangeable rendering-surface identifier. Geometry
and the native route name are additional checks, not permission to claim
a surface. Route names cannot establish ownership, phone connection or
video presentation.

## Diagnostic contract (Java)

`Native1989Compatibility.java` accepts already-parsed maps and typed input
samples supplied by an offline caller; it does not parse a vendor JSON file
or call the display service. Each sample has an expected origin (firmware,
collection, detail, ownership, transport), boot UUID, capture round and
monotonic-origin tick. Same boot and round, nonfuture samples, caller-set age
and skew bounds, strict types, exact inventory digest shape and identity are
required. It compares current declared owner to an existing fixture lease
rather than adopting another owner. Explicit transport evidence is required;
no guessing from a route or model of phone.

Possible reports: INPUT_MISSING, INCOHERENT_CAPTURE, PROFILE_MISMATCH,
SURFACE_MISMATCH, TRANSPORT_UNVERIFIED, OWNER_UNVERIFIED, OWNER_CONFLICT,
or REVIEW_REQUIRED. The two positive route hints are candidate descriptions
only. All reports have nativeEnabled=false. All fields are assertions from
the caller, not signed or authenticated runtime evidence. Age and skew are
fixture policy, not validated firmware bounds. The diagnostic is stateless;
it does not authenticate sequence/replay across captures (the prior isolated
adapter separately tests lifecycle replay), and it assumes stable maps and a
single monotonic clock domain. The 256-row bound is intentionally local,
not an asserted hardware limit. No normalization result yields a verified
ReceiverContract Environment, capabilities, presentation or recovery receipt.

`BlockedBackend` only publishes an unavailable preflight. It has no effect
delegate, no way to convert a matching static report into positive evidence,
and rejects direct calls including START/RESTORE. A dirty prior journal
continues to require recovery; there is no invented readback or adoption.
The normal HMI+ facade is unchanged/inert. These tests do not establish native
service atomicity, release timing, compatibility of vendor APIs or interruption
of a blocked native process.

## Static review (Python)

`static_review.py` is complementary to the earlier USB67 read-only name
inventory, not a replacement or a validation of archive contents. Seven
explicit local inputs are supported after independent permission:

| Input role | Local comparison |
| --- | --- |
| manifest | HMI+ manifest main supplier hash |
| profile | exact target and release declaration; required receiver helper/digest declarations; declared firmware fingerprints |
| installed | 1989/native support claim and three source-evidenced receiver inventory names (not file contents) |
| main-jar | SHA-256 versus supplied manifest (no JAR structure/linkage check) |
| stock-receiver | SHA-256 versus profile, plus architecture identification from ELF header |
| jvm-java | AArch64 little-endian executable/shared-object header |
| jvm-library | AArch64 little-endian shared-object header |

The two ELF header checks are based on the public AArch64 JVM linkage tool.
Receiver ELF class, byte order, machine, file type and flags are parsed but
only architecture classification is reported; actual ABI, flags, symbols,
dependencies and loadability need independent verification. An unrecognized
receiver architecture remains unresolved. Synthetic header and JAR fixtures
are not executable or a valid supplier build.

The reviewer rejects malformed/duplicate-key JSON, nonfinite constants,
invalid/truncated ELF headers, missing roles, final symlinks, nonregular files
and file size violations. Inputs are explicit local paths, not paths read
from metadata. Hashing and header inspection use the same open read-only
descriptor; detected file changes fail. Parent paths and local filesystem
trust remain caller responsibilities. Reviewer resource bounds (1 MiB JSON,
512 MiB binary) are local limits. No raw file contents, source paths or
supplier hashes are included in output. The declared authorization flag
does not establish license, trusted provenance, or that manifest/profile
came from USB67. A match always means STATIC_REVIEW_REQUIRED, not “compatible”
or “enabled”. A header has no proof of dynamic linkage. The tool has not
been run against real USB67 or firmware in this phase.

Default safe invocation:
```sh
python3 docs/carplay-native-1989/static_review.py
```
Reports AWAITING_AUTHORIZED_INPUTS, native_enabled=false. Once independently
authorized copies have been obtained, the tool's help lists the seven local
input roles. Keep all proprietary inputs outside the checkout. Do not share
firmware, receiver assets or credentials in GitHub issues. The previous
`reference_inventory.py` can separately verify the published USB67 archive
checksum and name inventory; these reports are not yet cryptographically
bound to each other. No step runs a supplier binary or touches a vehicle.

## Validation

From repository root:
```sh
python3 docs/carplay-native-1989/test-native-1989.py
python3 -m unittest discover -s docs/carplay-native-1989 -p 'test_static_review.py' -v
python3 docs/carplay-receiver-adapter/test-receiver-adapter.py
python3 -m unittest discover -s docs/carplay-receiver-adapter -p 'test_reference_inventory.py' -v
```
The compatibility runner extracts only the existing V2 contract patches to
a temporary tree, compiles the previous adapter and new diagnostic, verifies
classfile major version 52, and uses an actual temporary V2 recovery journal.
No changes are applied to the deployed menu.

Verified 2026-12-19 with synthetic inputs:
- 63 Java compatibility scenarios / 193 checks, including wired/wireless
  candidate diagnostics, identity conflicts, numeric-ID confusion, stale
  samples, absent transport/owner evidence, unavailable V2 menu and retained
  dirty journal.
- 31 Python static reviewer tests, including malformed metadata/ELF, missing
  role, wrong profile/hash, wrong JVM architecture, and permission gating.
- Previous receiver adapter: 107 scenarios / 803 checks, plus 11 inventory tests.
- V2 menu/recovery regression: 99 scenarios / 1810 checks.
- Current environment compiles with Java 8 source/target because release-8
  signatures are unavailable; bytecode 52 is checked but real API linkage is
  unverified.

## Next gate

1. Obtain independently authorized USB67 and matching 1989 inputs.
2. Review exact provenance, full installed inventory, fingerprints and
   actual receiver/helper ABI and supplier class signatures. Validate the real
   release manifest against its files and a matching ARM linkage test.
3. Only after independently reviewed interfaces are documented, design the
   actual bounded read-only native evidence provider. Verify correlation,
   independent renderer evidence, owner lock semantics and readback
   without relying on unverified JSON claims.
4. Review the design for safe isolated bench execution before any effect
   implementation. Preserve instruments, warnings and other providers.
   All four phone/transport cases in the previous bench plan remain pending.

The next gate is a real evidence acquisition/review gate, not a flag to
enable an unverified receiver.
