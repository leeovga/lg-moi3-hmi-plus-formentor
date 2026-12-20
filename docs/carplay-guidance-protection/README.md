# CarPlay cluster — independent guidance protection (offline)

## Scope

Target profile: CUPRA Formentor (LG MOI3, firmware 1989, HMI H42.325.153).
The design preserves the normal navigation maneuver arrow and distance, central CarPlay
and the native cockpit instruments/warnings. A street name is not required by the
observed baseline. A full projected Apple Maps map is **not yet available**.
No hypothesis about the physical/compositor location of these indicators is encoded:
both combined and separated layouts require independent evidence of visibility and
correctness. No personal route, real cockpit data, binaries or credentials are included.

This is an isolated, synthetic experiment layered on the offline adapter at commit
`4a6d6965e2f07aa3e37211511cf36aadd8266db2`. Applying the patch to temporary sources does
not install anything, modify firmware or enable any native receiver. The previous
documentation and adapter files are not changed in the branch.

## Contract

An independent evidence producer is a future prerequisite, not implemented here.
It must attest the exact same boot/profile/inventory/surface/transport, capture stage
and observation version; active evidence must bind to the exact owned lease, recovery
to the exact restoration order as well. Assertions must be freshly observed, not
inferred from a video frame, connection status, command success or prior observation.

| Situation | Required evidence / behavior |
|---|---|
| Baseline, active route | Native guidance source intact; current maneuver arrow and distance visible and correct, no stale/obscured content; instruments and warnings preserved. |
| Baseline, no route | Verified no route; no residual arrow/distance. No current maneuver is needed. |
| Before START | Missing, stale, negative or mismatched evidence blocks admission. Fixture also revalidates the same proof at effect dispatch. |
| During STARTING, READY, LIVE | Loss causes one conditional restoration **only** when the current lease and route integrity are established. Uncertain identity or conflicting same-version evidence latches recovery without a destructive effect. |
| RESTORING | No receipt until independent, causal recovery evidence proves native route, released lease and correct guidance/instruments/warnings. Ambiguous or negative completed readback leaves the journal locked. |

Distance and maneuver may legitimately change as routing progresses. Evidence must
refer to the current expected navigation context, not identical historical values.
The optional street name is not a gate. Positive proof about the absence of a stale
maneuver is required even with no active route. The model conservatively treats
missing evidence as unavailable. V2 menu API stays unchanged; missing baseline
guidance feeds its incomplete admission, not false link or Android Auto claims.
The fixture is a model of serialized conditional effects, not evidence that the actual
LG receiver supports equivalent atomicity. No native provider is selected or unlocked.

## Tests

From the repository root:

```sh
python3 docs/carplay-guidance-protection/test-guidance.py
```

The runner applies the existing V2 menu/worker patches and this adapter patch to a
temporary copy, compiles Java 8 bytecode, builds the prior public synthetic C parser
fixture, runs the earlier adapter suite and then runs new protected integration
tests through the real offline durable gate and mailbox.
Results on 2026-12-19: **107 prior receiver scenarios / 803 checks**, **106 new
scenarios / 506 checks**, all passing. Both fixture transports covered.
The installed compiler did not support `--release 8`; `-source 8 -target 8` was used
and class major version 52 verified. API compatibility with the actual car runtime
has not been verified. Tests include loss during admission/active/recovery, reroute
and cancellation, stale capture, foreign lease/stage/order and dispatch race.

## Public release checkpoint

Await the developer's announced public CarPlay cluster test. Inspect its release
notes, documented compatibility, distribution/authorization, changes to receiver
components (including USB67 only if publicly documented), surface ownership,
guidance behavior, supported firmware and documented recovery. Do not locate or
use internal releases or infer a native ABI from this contract. No vehicle-side
installation/test of the experimental receiver until a supported public baseline,
independent evidence mechanism and a verified recovery path are established.
