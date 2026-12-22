# FS05 — display composition and surface evidence (2026-12-22)

Target: 2022 CUPRA Formentor, firmware 1989, HMI H42.325.153.
No native integration, vehicle installer, or change of display layers.

## Field observation — FS05

Owner-reported visual observations, with the original user-facing controls:

| Step | Reported observation |
| --- | --- |
| Open factory climate | CarPlay does not visibly resize; climate UI overlays it |
| Close climate | Previous CarPlay screen returns |
| Leave CarPlay for native CUPRA Home | Native proximity-dependent label behavior is visible again |
| Re-enter CarPlay | Connection apparently persists |

This is a user report, not instrumentation, pixel measurement, internal session
identity, or proof of a stream event. The observation supports UI coexistence
as a working hypothesis; it does not establish a compositor, its z-order,
a live proximity signal behind projection, or a dynamic layout operation.
Do not repeat FS01–FS05 merely to obtain the same visual evidence.

## New static evidence

The already-authorized USB19 archive matches 40 payloads and 16 module
overlays to its own manifest. A fixed datamonitor digest matches the prior
reference. Against its 21,891 catalog entries, 22 exact getter declarations
(including optional forms) were located in the navigation-adapter namespace
`generated.de.vw.mib.appadapter.nav2.lib.rsi.resource.displaymanagement`:

- `GeneratedDisplay`: `getCurrentVisibleSurfaces`, `getRenderingSurfaces`,
  width/height and control-client metadata.
- `GeneratedRenderingSurface`: width/height, top-left X/Y, parent display
  and internal identifier metadata.

All 22 have vehicle=0 and provider=0, so they are not ordinary observation
sweep candidates. The namespace may be limited to navigation; names do not
prove that it enumerates the main-display Full Link projection or all native
surfaces. No screenshot API is used or needed. The separate displaymanagement
DSI catalog contains a DisplayContext with an id and list of displayables,
not an identified main compositor callback. Do not equate any list with the
entire physical display or interpret array order as z-order.
A public repository code search for getCurrentVisibleSurfaces,
getRenderingSurfaces and DisplayManagement returned no matches at the
observed upstream source; search coverage is not exhaustive.

Bounded static analysis of all 389 classes in the 16 manifest-consistent
overlays found zero exact candidate class or typed member references,
zero candidate definitions and zero name-only references. The scanner
does not invent a supplier-specific descriptor for the Display return type.
Other erased Java return types are compared only as typed symbolic leads.
Read-only getters and class declarations do not establish service registration,
permissions, delivery, provenance or native geometry. The source branch,
catalog and module overlays do not include the needed provider implementation.
The scan is not an exhaustive analysis of stock or reflective consumers.

## Phase 3C — composition normalization, implemented offline

`CompositionEvidence` accepts only an attributed, fresh, scoped list that
is externally declared complete *within that source*, with verified role
mapping and coordinate frame in the fixture. The input is bound to the
same exact synthetic session and main-display label. It rejects duplicate
surface labels, ambiguous CarPlay surfaces, foreign session, stale or
pre-session observations, invalid rectangles, missing/oversized lists.
A rectangle must fit the declared coordinate extent; if this source permits
off-screen geometry a separate validated coordinate contract is needed.
The diagnostic bounds (64 surfaces, dimensions up to 16,384) are defensive
fixture choices, not hardware specifications.

An opaque test label is not a raw supplier ID; no account, text, screenshot,
or notification content is collected. Actual role attribution (including
native climate, factory sidebar and projection) remains unverified. Unknown
surface roles cannot establish native priority. A list that lacks the
projection reports only absence in that source and cannot imply disconnect.

For distinct later observations from the same collector with matching
display extent and stable projection identity, the comparator distinguishes:

- Changed surrounding reported surfaces with stable projection rectangle.
- Changed reported projection rectangle.
- Unchanged reported scene.
- Changed surface identity or insufficient evidence.

It does not assert pixel visibility, occlusion/z-order, safe-area, input
mapping, independent return, priority clearance, or dynamic resize.
The synthetic FS05 sequence tests the first classification, rather than
converting the owner's visual report into synthetic measurements. No import
into the effect controller, no listener binding, no runtime artifact.
90 Java groups across wired and wireless fixtures and 10 Python regression
cases. The existing projection scanner is parameterized and revalidated.
No real dimensions or source times from the Formentor were assumed.

## Remaining phases

1. **3D — authorized provider binding**: identify an actual read-only main-screen
   catalog source and lifecycle. Establish surface role mapping, coordinate
   frame, validity and coverage. Confirm which DSI CarPlay namespace delivers
   stream events, and correlate the two observations within the exact same
   session. Keep `APPROXIMATED` capture independent of Home view visibility.
2. **3E — renderer/priority contract**: separately verify that a supported
   operation renegotiates the primary presentation area and updates safe-area
   and touch together. A changed reported rectangle alone may just be
   compositor translation, clipping or scaling. Require independently
   verified factory/native controls, warning/parking/climate priority and a
   native exit path. Never infer priority-clear from an empty surface list.
3. **4 — authorized bench**: validate both transports with actual components,
   run a manual round trip and fault injection off-vehicle first; prohibit
   writes when attribution, state or recovery are uncertain.
4. **6 — parked vehicle**: only after provider, host, safe readback and
   recovery gates, optionally a narrow time-limited passive diagnostic.
   No geometry mutation during that diagnostic; may test motion near/far
   and factory Home/CarPlay/climate transitions once with the recorder ready.

`vehicle_test_allowed=false`; no new vehicle test or download is justified
yet. Do not use the generated fixtures as actual firmware components.

## Reproduce

    python3 -B catalog_composition.py /path/to/authorized-USB19.zip
    python3 -B test_catalog_composition.py
    python3 -B test-probe.py
