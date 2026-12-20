# CarPlay Fullscreen — automatic factory sidebar
## Scope and status

Independent research project for the LG MOI3 SE/CUPRA platform, firmware 1989,
HMI H42.325.153 on a 2022 Formentor. Target: use the **central display** for CarPlay
with the factory sidebar hidden when idle, and reveal it when a hand approaches.
The Apple CarPlay status bar is not a target. Preserve essential native commands,
warnings, climate/defogging access, parking/camera views and normal audio and touch.
No cluster, Android Auto, firmware, native receiver or installed system changes.
No experimental build or installer is available at this stage.
No private USB67 content is necessary for the research; the actual main-display
interfaces may still require matching, lawfully available reference components.

Baseline: fork main and upstream main both observed at
`a05e87a53c0fb10088ad87a1f75295cad990b6be`. Work on
`feature/carplay-fullscreen` independently of `feature/carplay-cluster`.
No merge or release until the integration and safety gates are met.

## Evidence map (2026-12-20)

| Evidence | Status and implication |
|---|---|
| CUPRA Formentor June 2022 owner manual, technical data, [infotainment](https://www.cupra.com/content/dam/public/cupra-website/owners/cupra-manuals/brochures/cupra-formentor/CUPRA_FORMENTOR_from_JUNE_2022_English.pdf) | The Connect System documents proximity sensing and gesture controls. Not proof of a specific signal stream in Full Link. |
| [NativePerformanceGate.java, lines 419–429 and 474–485](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/Tools/hmi-local/overlay/performance/src/moi3/performance/NativePerformanceGate.java#L419-L429) | HMI+ observes ASL system property `APPROXIMATED` in the tile view lifecycle; reads a boolean and updates title/dot visibility. The existing default false is suitable for the tile but must NOT be treated as proven hand-away in this experiment. Global signal does not establish hand position or distance. Full Link lifecycle and availability unverified. |
| [PictureFramePage.java L258-L260](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/Tools/hmi-local/overlay/performance/src/moi3/performance/PictureFramePage.java#L258-L260) | Existing playback control changes visibility from proximity. No projection resizing. |
| [TileSettingsPanel.java L107-L116](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/Tools/hmi-local/overlay/performance/src/moi3/performance/TileSettingsPanel.java#L107-L116) | Native settings anchor `ProximityOnOff`. Does not prove a separate setting for Full Link. |
| [CarStatusEntry.java L35-L46, L100-L129](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/Tools/hmi-datamonitor/src/moi3/datamonitor/CarStatusEntry.java#L35-L46) | Finds `TABBAR_MAIN` specifically under `ScreenArea_CarDesktopTabbar`, then syncs touch geometry for a CarDesktop entry. This is a different context, not a proven owner of the left Full Link bar. Do not copy its mutation strategy into Full Link. |
| [DesktopLayout.java L110-L118](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/Tools/hmi-local/overlay/desktop-pages/src/moi3/desktop/DesktopLayout.java#L110-L118) | HMI+ constructs native screen areas with matching position/alignment/scale properties for Home tiles. Not a CarPlay receiver interface. |
| [Apple WWDC19 Advances in CarPlay Systems](https://developer.apple.com/videos/play/wwdc2019/252/) and [WWDC23 Optimize CarPlay for vehicle systems](https://developer.apple.com/videos/play/wwdc2023/10150/) | Multiple declared view/safe areas and coordinated resizing exist in CarPlay in principle. WWDC19 describes user-triggered resizing and an available exit button. Proximity-driven resizing on this OEM receiver is NOT established. No arbitrary commands, binary offsets or protocol assumptions. |
| [HMI+ BUILD.md](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/BUILD.md) and [docs/EXTENDING.md](https://github.com/jilleb/lg-moi3-hmi-plus/blob/a05e87a53c0fb10088ad87a1f75295cad990b6be/docs/EXTENDING.md) | Supplier JARs, reference hashes, target runtime and module discovery verification are required. The source export is not a complete native development kit. |

Normal factory behavior (approach reveals tile labels) has been reported working on
the target car. That is user-observed functional evidence, not an instrumented
measurement of `APPROXIMATED` while CarPlay owns the foreground. Public source
searches did not identify a verified Full Link sidebar owner, primary CarPlay
view-area change API or active-session geometry. Search results were partly
rate-limited; absence in the available search is **not proof** of absence.
A July 2026 [commercial claim](https://m2autopassion.com/blog/activation-carplay-fullscreen-porsche-audi-vw-seat-skoda)
includes Formentor fullscreen but does not establish LG 1989 compatibility,
dynamic proximity functionality or provide a verified implementation. No
vendor coding/retrofit method is adopted by this project.

## Functional requirements

- Default OFF; no projection changes without explicit opt-in and verified capability.
- Actual fullscreen uses a validated native view-area change with correct render, safe area
  and touch mapping. Hiding or clipping a bar alone is not success.
- Initial mode on entering/returning to CarPlay is native. Only consider expanded mode
  after the original layout, native-control fallback and fresh away evidence are verified.
- Approaching the screen requests the normal CUPRA layout; stay there during contact,
  native control menus, pending gestures or a visibility/parking/camera event.
- After genuine away + interaction idle, proposed hide delay 3000 ms, configurable
  only after timing tests. The sensor is binary, not a measured distance.
- If the sensor is missing, disabled, stale or unknown, keep/restore normal layout.
  Drop-outs must not be interpreted as away; snapshot age/health and lifecycle matter.
- No changes while a finger is down or events are queued. Require an acknowledged
  geometry/touch update across both layouts before reporting success.
- Rapid near/away changes must not cause repeated layout requests, tap displacement
  or a loop. A verified manual return-to-native path independent of proximity is mandatory.
- Native warnings/controls, parking/camera and other priority views always take precedence.
  Do not disable existing safety controls, manufacture alerts or inject touches.
- On disconnect, app switch, reset, exception or unsupported profile preserve/restore
  the original layout under verified ownership. Lock the feature when restoration
  cannot be independently established; do not make competing writes.
- Tests begin stationary in an offline simulator/bench. No implementation may be
  used on public roads until safety, legal/driver-distraction requirements, native
  control fallback and compatibility are independently established.

## Development phases and gates

| Phase | Deliverable | Exit gate |
|---|---|---|
| 0 — Public source research | This document, baseline and evidence map | Link known symbols, mark unknowns; no runtime changes |
| 1 — Non-invasive baseline | See FS01–FS04 in TEST-PLAN.es.md; verify proximity behavior and native paths | Target unit and layout independently documented without modifying software |
| 2 — Isolated state/policy | Pure Java controller and fake port; tri-state proximity, lifecycle, debounce, delay, touch/priority arbitration | Unit tests: no effect on unknown input, no swallowing touches, one conditional restore only with exact ownership; no native calls |
| 3 — Native identification, read-only | Match exact 1989/HMI inventory and supplier reference; identify sidebar/host view, actual view/safe areas and touch ownership; determine if CarPlay supports in-session resizing | Reproducible matched interfaces and independently verified safe way to restore stock; STOP if not available or unsupported |
| 4 — Simulator integration | Two view areas through a supported port, explicit acknowledgement, fallback button/native path, watchdog, coordinated touch hit mapping | Realistic offline bench: geometry and touch verification, reconnect, failure and ownership rollback; no stretched or cropped output |
| 5 — HMI+ menu | Default OFF, proximity behavior, delay and explicit native return; hide unsupported feature; add translations and preserve AA/cockpit settings | Non-invasive menu and module discovery; matched provider still blocked without evidence |
| 6 — Vehicle stationary validation | Authorized matching public/reference components, verified build and ARM linkage, recovery rehearsal off-vehicle first; test matrix on both transports | Verified rollback, normal controls, no touch/alert/audio/other-source regressions; abort at first anomaly |
| 7 — Release decision | Document supported revisions, evidence and known limitations; versioned candidate in separate branch | Independent review before deployment; no road use authorization from simulation or parked tests alone |

The roadmap prioritizes a read-only investigation of the primary receiver in
parallel with the pure controller. A vehicle package is not planned until all
prerequisites and recovery are satisfied. If runtime resizing is not supported,
retain the factory layout; do not implement a stretched/overlaid imitation or
automatic reconnect loop. A user-triggered supported expansion may be evaluated
separately instead of automatic proximity.
