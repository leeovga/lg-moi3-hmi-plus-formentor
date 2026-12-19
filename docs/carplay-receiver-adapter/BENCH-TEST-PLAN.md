# Future receiver bench acceptance plan — blocked

This is a test design, not operational instructions. No installation, activation, on-road testing or signal injection is authorized. Execute only after the native evidence review, independent permission, a controlled isolated bench and reviewed recovery mechanism exist. Vehicle instruments and warnings must not be modified; if the display or its normal functions are affected, halt and use the approved recovery plan.

## Device / connection matrix

Vehicle target: CUPRA Formentor 2022, 1.5 TSI 150 CV, LG MOI3 firmware 1989, HMI H42.325.153. Phone models and OS versions are user-reported, not independently verified. Confirm exact installed phone/vehicle versions before any future test.

| ID | Phone | OS (reported) | CarPlay transport | Initial goal | Bench status |
|---|---|---|---|---|---|
| CP01 | iPhone 18 Pro | iOS 27.3 | Wired | Apple Maps secondary navigation presentation | Pending |
| CP02 | iPhone 18 Pro | iOS 27.3 | Wireless | Apple Maps secondary navigation presentation | Pending |
| CP03 | iPhone 15 Plus | iOS 27.3 | Wired | Apple Maps secondary navigation presentation | Pending |
| CP04 | iPhone 15 Plus | iOS 27.3 | Wireless | Apple Maps secondary navigation presentation | Pending |

Apple Maps first; Google Maps and Waze are separate potential capabilities, not assumed supported. The fixture labels wired/wireless simulate transport identity, not real protocol handshakes or radio/USB behavior.

## Gates and measurements

1. **Evidence review:** Confirm permission/licenses, reference hash and installed manifest, exact firmware fingerprints, supplier APIs and ARM ABI, supported secondary navigation surface, independent ownership and presentation evidence, recovery and protection of native displays.
2. **Isolated bench dry run:** Native port bounded-call and journal tests with controlled failure injection only in the bench; verify no side effects on unknown/foreign or stale context. Confirm normal-state snapshot and an approved independent recovery path.
3. **Per matrix cell:** Prove link, capability, correct boot/session/surface/owner, renderer presentation and freshness; measure connection and presentation latency, interruption and restoration time using monotonic timestamps. Validate clear startup and menu state, no synthetic success without actual presentation, no unintended provider changes.
4. **Fault and recovery coverage per supported mode:** Controlled link loss, stop/automatic-restoration conflict, stale/delayed acknowledgments, missing renderer evidence, expired evidence, unexpected lifecycle change, reboot epoch and another provider claiming the surface. Verify no foreign state modification and no duplicated restoration; verify independent original-state readback. Missing evidence is a blocked or failed case, not a pass.
5. **Compatibility regression:** Normal cockpit instruments/warnings, OEM navigation, HMI menus, Android Auto, audio and connection behavior are unchanged or restored to the known baseline. Do not assume a simultaneous navigation capability. Verify no native provider is disrupted.
6. **Release review:** Every relevant matrix cell and regression requires observed evidence, reviewed bounds (not fixture timeout defaults), reproducible build and a safe recovery plan. Any unexplained blank/frozen cockpit, warning/instrument anomaly, ownership conflict, incomplete rollback, reboot or unbounded call is a stop criterion. Report incomplete cases as pending/failed; do not authorize deployment based on bench results alone.

Record test ID, exact versions, firmware/build and asset checksums where authorized, connection type, boot/session/surface identities, timings, evidence status, observed baseline and final readback, result, and sanitized failure detail. Never publish credentials, proprietary package contents, personal locations or navigation history.
