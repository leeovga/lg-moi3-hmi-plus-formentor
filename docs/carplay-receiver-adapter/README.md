# CarPlay Digital Cockpit — isolated receiver adapter (V2)

**Status: offline prototype only. Native activation is blocked.**

Target: CUPRA Formentor 2022, LG MOI3, firmware 1989 (train MOI3_EU_SE_R9890L to be verified against the installed inventory), HMI H42.325.153. The goal is Apple Maps on the secondary navigation display, while preserving the original cockpit, instruments and Android Auto behavior. This directory is not an installer or a replacement for Apple's receiver. It is not included in the deployed HMI+ menu or runtime.

## Separation of responsibilities

```text
V2 menu / SessionContract / MenuSessionBridge (unchanged)
    -> AsyncSessionMailbox / DurableSessionGate / RecoveryJournal
    -> OfflineReceiverAdapter (SessionContract.Port)
    -> ReceiverContract.Backend (conditional orders + independent evidence)
    -> FixtureReceiver OR Unavailable (no vehicle I/O)

Public C AIDM/H264 parser -> synthetic event trace
    -> VideoEvidenceTracker + separate simulated renderer acknowledgment
    -> observation (not a decoder or a real display)
```

The V2 durable worker records intent before dispatch. The prototype only supports the fixture scope and an unavailable backend. There is deliberately no production backend, no native linking, no modification to the existing Android Auto provider, and no new native activation switch. No firmware or proprietary components are bundled.

| File | Responsibility |
| --- | --- |
| ReceiverContract.java | Typed lease/order/observation/readback contract, capability and identity validation |
| OfflineReceiverAdapter.java | Session lifecycle, conditional dispatch, fail-closed evidence and recovery |
| FixtureReceiver.java | In-memory conditional backend and unavailable backend |
| VideoEvidenceTracker.java | Generation- and frame-bound independent presentation evidence |
| stream-evidence-fixture.c | Exercise the existing public C parser with synthetic messages |
| ReceiverAdapterTest.java | Adversarial and end-to-end V2 worker/journal scenarios |
| test-receiver-adapter.py | Apply only the V2 contract patches in a temporary tree and run C/Java tests |
| reference_inventory.py | Read-only optional authorized USB67 ZIP metadata inventory |
| test_reference_inventory.py | Synthetic ZIP tests |
| BENCH-TEST-PLAN.md | Future compatibility matrix and release gates |

## Receiver evidence and lifecycle

A command acknowledgment is never itself evidence of a displayed map. A fixture start requires verified boot and firmware identity, exact named secondary navigation surface, unique surface and expected geometry (1280x480), an available transport, parked/clear conditions, no foreign owner, no competing Android Auto navigation provider, fresh independent preflight and restoration baseline. Geometry and other profile data are test inputs, not evidence from this specific car.

The backend contract models atomic conditional operations bound to the exact session, owner lease, boot, surface, transport and expected observation version. The V2 client context invalidates stale requests. START delivery marked unknown never becomes an acknowledgment of success or an excuse for retry. A proven no-effect response requires independent evidence of the original clear route. Ownership/readback mismatch is not repaired by blindly resetting someone else's state.

READY is not LIVE. LIVE additionally requires matching current owner, guard, route, gate, transport and independent fresh presentation evidence for the current video generation. The public parser accepts AIDM/H264 data; the synthetic test establishes the separation between parser acceptance and renderer confirmation. Its slice payloads are structurally valid fixtures, not decodable video. No real video, CarPlay session or Apple Maps output has been demonstrated.

During an exactly owned session, lost evidence can trigger one conditional restore. Unknown or foreign identity, changed boot, route disagreement or invalid integrity latches the adapter without destructive action. A competing manual STOP and an automatic restore do not duplicate restoration. Restoration is complete only after independently observed causal readback correlated with the restoration order and original baseline; unknown result, timeout or mismatched readback remains blocked. An earlier manager epoch cannot silently adopt a live lease. No automatic new start.

The fixture uses injected monotonic time and test-chosen polling budgets for handshake and recovery, **not** verified firmware deadlines. The tests do not establish atomicity, delivery semantics, ownership locking, renderer presentation evidence or recoverability on the ARM target. Polling does not interrupt a blocked receiver call. A native implementation would need independently reviewed time bounds and supervision, verified integration APIs, and a recovery design tested on an isolated bench. No safety guarantee for a vehicle is implied.

## Public source and missing native evidence

Reference commit in our fork: [bc833ccbcea8582d8a9cd96ce6912bd436ec2715](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/tree/bc833ccbcea8582d8a9cd96ce6912bd436ec2715).

| Published source (pinned) | Evidence / gap |
| --- | --- |
| [BUILD.md](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/bc833ccbcea8582d8a9cd96ce6912bd436ec2715/BUILD.md) | Internal USB67 reference, matched installer engine, native cluster helper, receiver assets, installed manifest, supplier Java/DSI/OSGi libraries and ARM linkage. No available authorized reference archive here. |
| [README.md](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/bc833ccbcea8582d8a9cd96ce6912bd436ec2715/README.md) | General HMI/firmware compatibility, not evidence of working native CarPlay cluster on this vehicle. |
| [carplay_trial.py](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/bc833ccbcea8582d8a9cd96ce6912bd436ec2715/Tools/hmi-oncar/usb_install/carplay_trial.py) | 1989 installed inventory, firmware fingerprint and profile checks; native helper/probe names. Existing trial behavior is not executed or wired into this prototype. |
| [carplay-receiver-control.py](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/bc833ccbcea8582d8a9cd96ce6912bd436ec2715/Tools/moi3-aa-cluster/carplay-receiver-control.py) | Receiver profile, loaded/capability checks and ownership/guard/receipt references; actual installed profile, interfaces, receiver assets and runtime semantics still require verification. |
| [carplay_stream.h](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/bc833ccbcea8582d8a9cd96ce6912bd436ec2715/Tools/moi3-aa-cluster/carplay_stream.h) | Public parser semantics and stream metadata. No renderer confirmation or evidence of real AirPlay/CarPlay transport. |
| [carplay-vehicle-trial.py](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/bc833ccbcea8582d8a9cd96ce6912bd436ec2715/Tools/moi3-aa-cluster/carplay-vehicle-trial.py) | Public trial supervisor identifies guard-owned ordered cleanup; not a verified production adapter. |

The expected USB67 SHA-256, as documented upstream, is `302f4d4d7a815ba29b1a6eaca036d2cfebe19b53e607d6d9f7481b56b1be77ce`. The inventory checker checks this hash and presence/uniqueness of source-evidenced names (including manifest, engine, receiver profile, receiver helpers and native contract probes). Exact archive layouts, filenames, licensing, ABI, asset completeness and build reproducibility are not verified; name matches are not validated component contents. The declared local-copy authorization flag is not proof of permission. Checker resource limits are local review choices; this is not a general hardened archive scanner. It reads no member data and never extracts, downloads, imports or executes archived files. All outputs retain native_enabled=false.

Upstream [issue #60](https://github.com/jilleb/lg-moi3-hmi-plus/issues/60) was open when checked on 2026-12-19, with another user expressing interest in testing; no maintainer authorization was observed. Do not copy restricted packages or credentials to GitHub. Obtain access and permission independently.

## Offline validation

From the repository root, with Python 3, Git, Java/Javac and a C compiler:

```sh
python3 docs/carplay-receiver-adapter/test-receiver-adapter.py
python3 -m unittest discover -s docs/carplay-receiver-adapter -p 'test_reference_inventory.py' -v
python3 docs/carplay-receiver-adapter/reference_inventory.py
```

The final command without a local reference reports AWAITING_AUTHORIZED_REFERENCE. Only if independently permitted, point it to your *local* authorized reference ZIP using `--reference /local/authorized.zip --authorized-copy`. Even a complete name inventory reports REVIEW_REQUIRED, not activation.

Verified locally on 2026-12-19:
- 107 adapter scenarios, 803 checks (50 synthetic start/stop cycles with the V2 disk journal, 25 for each transport).
- 11 inventory unit tests using synthetic archives.
- V2 regression suite: 99 scenarios, 1810 checks.
- Existing Python cluster tests: 116 total, including 3 previously designated expected failures.
- Existing public C parser: 10 test groups passed.
- Java class major version 52 verified; this environment compiled using Java 8 source/target because the installed compiler did not provide release-8 signatures. This does not verify Java 8 APIs, vendor linkage, or binary compatibility.

Next gate: authorized USB67 inventory; inspect permitted firmware-specific contracts and installed inventory; confirm supplier SDK/ARM linkage and independent evidence mapping; design and review a bounded native port and recovery under test. Only then consider isolated bench testing. No deployment, integration with the installed menu, or live vehicle test is approved by these offline results.
