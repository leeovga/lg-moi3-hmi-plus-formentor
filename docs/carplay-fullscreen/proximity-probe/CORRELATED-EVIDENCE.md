# FS09–FS12: correlated diagnostic and admission status (22 December 2026)

This is the next development increment after FS05 and the independent stream,
composition and proximity studies. It is an offline diagnostic, not a native
provider, listener, renderer port, or installable artifact.

## Source and blocker recheck

On 22 December the latest observed upstream commit remained
[256ae1b1](https://github.com/jilleb/lg-moi3-hmi-plus/tree/256ae1b1c13ddefe3c61e41f770b86bbe19bc9bc).
The available code-search responses for FullLink, DSICarplay, carplay2 and
fullscreen produced no hits; APPROXIMATED found the existing widget consumer.
One separate query was rate-limited. These are scoped negative results, not
proof that the factory receiver lacks dynamic resizing. The public comments
on [issue 60](https://github.com/jilleb/lg-moi3-hmi-plus/issues/60) discuss
the public cluster test and field reports, not the main-display provider.

Apple's [WWDC19](https://developer.apple.com/videos/play/wwdc2019/252/) and
[WWDC23](https://developer.apple.com/videos/play/wwdc2023/10150/) describe
dynamic view areas, coordinated resizing and safe areas, but not the
availability of an OEM API in this MOI3 reference.

Re-ran the real local USB19 preflight with the compilation option:
40 payload and 16 module hashes matched the reference manifest; main, DSI
and OSGi providers MISSING; compilation BLOCKED_INPUT. No stock classes
were executed. There is no authorized original provider in the local
project input. This is the actual blocker, not a failing unit test.

## Integrated offline correlation

CorrelatedEvidence owns one stream and one composition reader for a precise
fixture session. It compares only distinct non-overlapping increasing
windows. Shared monotonic clock and stream-to-surface instance attribution
are explicit prerequisites; neither can be established by equal timestamps.
A temporal or source discontinuity clears the baseline; clean samples start
again at baseline, not a comparison across missing evidence. Clock regression
permanently stops the collector. No duplicate accepted sequence is reused.

The result separates changed stream only, changed projection rectangle only,
both changed, changed surrounding surfaces only, and the other combinations.
Replacement of the projected surface identity is a separate outcome, not
a resize. The FS05 observation is not converted into generated measurements.

A single attributed proximity callback can be associated with the capture
window, if verified on the same clock/session. Absence, invalidity, or a
stale/replayed event is NOT FAR. Even a correlated NEAR/FAR callback does not
prove sensor health, causation, priority clearance, touch mapping, resize
capability or independent return. It is not a controller observation.
The owner-reported visual test is not a callback. No callback acquisition
or automatic transition is implemented.

The tests cover 74 new groups, two synthetic transports, source conflicts,
clock skew, callbacks, replay, stale/foreign observations, baseline
discontinuity and seven comparison outcomes. Age 500 ms and skew 40 ms
are test parameters, not timings measured on the car. The caller must
independently establish provenance and event serialization; the collector
is not an attestation system. No on-car code is compiled by this test.

## Real advancement criteria (do not promote on fixture success)

| Phase | Current outcome | Required new evidence |
| --- | --- | --- |
| FS09 | Correlation contract tested offline; actual binding BLOCKED | Authorized matching stock main JAR; any relevant DSI/OSGi dependency with trusted digest; main-display owner + attribution, lifetime, validity semantics, verified capture clocks and stream/surface identity. |
| FS10 | Passive callback correlation tested offline; actual sensor connection BLOCKED | Verified global host through Home and Full Link; real near/far callback delivery on both transports, bounded lifecycle and clean withdrawal in bench. |
| FS11 | Prior isolated controller and bench validation remain available; actual resize/return BLOCKED | Supported negotiated view-area operation, two real layouts, correct safe area/touch map, independently validated OEM priority and fallback, successful fault recovery in matching off-car environment. No substitute by hiding UI, scaling video or guessing a call. |
| FS12 | NOT ADMITTED | Real provider/host binding and verified build, independent safety review and matching bench reception/recovery. A passive, time-limited parked diagnostic is a separate earlier milestone, if its read-only host and recovery are proven. Neither has been met. |

No need for repeated FS01–FS05, another visual observation or a USB update.
The first useful vehicle test should measure a new fact, not reproduce
the baseline. Once a verified passive implementation is available and the
bench gate passes, collect actual sensor callbacks during Home -> CarPlay ->
Home across both transports, plus the paired visibility or stream evidence
where validated; stop on any display, control, audio, or lifecycle anomaly.
Only after the independent dynamic layout and restoration gate passes can a
parked manual resize/return be considered, then automatic proximity in a
separate test. If the operation is unsupported, retain OEM layout.

No installer, no ARM deployment, no fake provider, no remote access to the
vehicle. `vehicle_test_allowed=false`. No implicit background execution:
monitor public/authorized developments and resume on a material new input,
not by inventing progressively more synthetic approval states.

Reproduce: `python3 -B docs/carplay-fullscreen/proximity-probe/test-probe.py`.
