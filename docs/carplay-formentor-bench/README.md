# Formentor — read-only diagnostics and first vehicle baseline

**Status: offline diagnostic review implemented and tested. Normal, stationary vehicle baseline can be recorded by the owner. Native CarPlay-cluster test remains blocked.**

Target: CUPRA Formentor 2022, 1.5 TSI 150 CV, LG MOI3, firmware 1989,
HMI H42.325.153. Owner reports HMI+ Beta 1, no authorized USB67 yet. Do not
upgrade, install, or change the current HMI+ just to collect this baseline.
Confirm exact installed release and phone OS first. No remote or automatic
vehicle access is provided. No real vehicle results are claimed.

## Source evidence

Pinned fork commit [69c756ba64806723bd11af2b75ff501ed096ea5f](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/tree/69c756ba64806723bd11af2b75ff501ed096ea5f):
- [CarplayTrialSettings.java](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/69c756ba64806723bd11af2b75ff501ed096ea5f/Tools/hmi-local/overlay/performance/src/moi3/performance/CarplayTrialSettings.java#L37-L47) reads a small `carplay.properties` file and recognizes nine textual states.
- [carplay_trial.py](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/69c756ba64806723bd11af2b75ff501ed096ea5f/Tools/hmi-oncar/usb_install/carplay_trial.py#L54-L59) emits a two-line plaintext state/detail record.
- [Trial.tick](https://github.com/leeovga/lg-moi3-hmi-plus-formentor/blob/69c756ba64806723bd11af2b75ff501ed096ea5f/Tools/hmi-oncar/usb_install/carplay_trial.py#L321-L335) checks guard labels and a gate before reporting ready/live. Those label files do **not** themselves establish independent presentation, current boot/session identity, ownership, or causal recovery.
- [Upstream FAQ](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/FAQ.md) and [README](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/README.md#recovery) document the existing export-diagnostics option, not the contents of every release's export.

Upstream [issue #60](https://github.com/jilleb/lg-moi3-hmi-plus/issues/60)
was still open on 2026-12-19, with another user expressing interest but
no visible maintainer authorization. The owner confirmed no authorized
USB67 access. When checked, upstream main resolved to a05e87a53... and the
previous experimental CarPlay file paths could not be fetched there; this
does not establish why. No sync, upstream modification, or assumption of
authorization is made. Keep the existing fork revision pinned and wait for
review of permitted source/asset access.

## What was implemented

| File | Scope |
| --- | --- |
| diagnostic_review.py | Review explicitly selected local status/guard copies; strict known labels, sanitized fixed classifications, no live file polling or requests. |
| HistoricalDiagnosticProvider.java | Separate offline review timeline; rejects malformed labels, sequence gaps/replays/equivocation, clock and review epoch changes. Backend always unavailable. |
| baseline_review.py | Validate owner-reported normal CarPlay baseline for four device/transport combinations; no native approval. |
| baseline-template.json | Blank editable synthetic checklist prefilled with reported target and Beta 1 label; version and all observations unconfirmed. |
| test_diagnostic_review.py | Unit tests for local-copy parsing, redaction, baseline and stop criteria. |
| HistoricalDiagnosticTest.java / test-historical-diagnostics.py | Synthetic Python-to-Java replay and tests with the existing V2 worker/journal; no native effects. |
| FIRST-VEHICLE-BASELINE.es.md | Owner-facing stationary baseline procedure, not experimental deployment. |

### Diagnostic constraints

The actual export contents vary by release and have not been obtained;
neither named status file is assumed to be exported or present in Beta 1.
Only parse copies if already available via ordinary authorized diagnostics.
Do not access internal vehicle paths, service menus or privileged interfaces
to acquire them. No network, native libraries, system services, process
commands, writes, archive extraction, or installed-menu changes.

The status parser recognizes the public writer's literal two-line format,
not the full Java Properties grammar. The guard parser accepts a deliberately
restricted whitespace-separated key/value subset; the full native format
is unknown. Unexpected syntax becomes invalid rather than guessed. The local
limit for guard copies (8192 bytes), token count and allowed token syntax
are diagnostic policy, not validated native protocol limits. The status
limit (2048 bytes) follows the published Java reader. Copies are opened
read-only and final symlinks/nonregular files rejected; parent paths and
local filesystem trust remain caller responsibilities. Change detection is
best-effort and does not authenticate origin, freshness or immutability.

No raw detail, paths, personal data or unknown guard values are emitted.
An apparent matching live pair yields CORROBORATED_LABEL_ONLY; missing
files remain unknown; contradictions or error/restoring/rebootRequired
labels trigger review, not an instruction to reboot or restore.
Every result explicitly retains native_enabled=false, live_proven=false,
recovery_proven=false and causal_identity_verified=false.

The Java provider accepts only bounded fixed labels and independently
checks the Python classification. Caller-declared review epoch, ordinal and
tick are *historical review metadata* (not trusted boot or capture time).
Its bounded in-memory timeline rejects gaps, old ordinals, conflicting
duplicates, epoch and clock changes; duplicate identical labels add no new
evidence. Review-stop latches in that instance; no persistence or automatic
unlock is implied. It does not authenticate origin or enforce a native
lifecycle transition graph. The original V2 durable journal remains a
separate boundary. The provider delegates only to the existing permanently
unavailable backend, has no effects delegate, and never publishes V2 live
or restored proof. It is not wired into the installed HMI+ menu.

### Normal vehicle baseline

[Follow the Spanish first-baseline plan](FIRST-VEHICLE-BASELINE.es.md).
Record ordinary Apple Maps on the infotainment screen and the original
cockpit/instruments, audio, ordinary disconnect and baseline restoration.
No destination, account, phone identifier, VIN or location is needed.
Each record is owner-reported, not electronic evidence. Even all four
positive cells yield BASELINE_RECORDED_REVIEW_REQUIRED and native disabled.
A cockpit anomaly, incomplete return to baseline or unexpected anomaly
halts the checklist. Stop immediately on any abnormal system behavior.

## Offline validation

From repository root:
```sh
python3 docs/carplay-formentor-bench/diagnostic_review.py
python3 docs/carplay-formentor-bench/baseline_review.py docs/carplay-formentor-bench/baseline-template.json
python3 -m unittest discover -s docs/carplay-formentor-bench -p test_diagnostic_review.py -v
python3 docs/carplay-formentor-bench/test-historical-diagnostics.py
```

With explicit independently authorized local diagnostic copies, the reader
help lists status/guard file arguments; the local-copy flag is an operator
declaration, not proof of permission or provenance. There is deliberately
no default path. No user vehicle log was read in this phase.

Verified on synthetic data on 2026-12-19:
- 49 Python diagnostic/baseline tests passed.
- 198 Java scenarios / 838 checks passed, including 176 Python-to-Java
  label combinations, duplicate/old/contradictory timeline data, and
  V2 journal retention in both transport fixtures. Classfile major 52
  checked; compiler used Java 8 source/target because release-8 signatures
  were unavailable; supplier Java APIs/ARM linkage not verified.
- Previous 63/193 native compatibility, 31 static-review tests, 107/803
  receiver adapter, 11 inventory tests, and 99/1810 V2 regression scenarios
  passed again. No proprietary/native code executed.

## Release / trial gate

| Gate | State |
| --- | --- |
| Offline V2, adapter, firmware diagnostics and historical review | Exercised on synthetic data |
| Actual car normal stationary baseline | Awaiting owner observations |
| Authorized USB67 provenance and actual firmware/receiver inventory | Blocked |
| Native API, ARM linkage and independent surface/owner/transport/presentation evidence | Blocked |
| Reviewed bounded recovery, preservation of instruments/OEM/AA, isolated bench | Blocked |
| Experimental stationary CarPlay-cluster demonstration in Formentor | Not ready; no test authorization from offline results |

The first car observation is possible now **only with the current normal
installation**. If the owner obtains authorized assets, keep them out of
GitHub; inspect hashes, licensed interface contracts and matching ABI,
establish independent evidence in controlled bench tests, and review an
approved recovery path before any native experiment. The missing inputs
are a hard engineering dependency, not an enable switch.
