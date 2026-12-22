# USB19 — projection stream and visibility discovery (2026-12-22)

**Offline evidence only.** H42.325.153 on firmware 1989 is the target profile.
No native receiver, supplier JAR, live session or vehicle connection has been
verified. Nothing from the original archive or user diagnostics is published.

## New evidence from the same authorized reference

The catalog embedded in the pinned datamonitor module declares:
- `org.dsi.ifc.carplay.DSICarplayListener.updateStreamParameters` and
  `org.dsi.ifc.carplay2.DSICarplay2Listener.updateStreamParameters`:
  seven ints representing codec width/height, canvas width/height, canvas
  offsets and validity. The two namespaces are separate candidates; do not
  combine or assume both are delivered by the main-display receiver.
- Nine fields of `ServiceConfiguration` in each namespace: video resolution,
  window resolution, window offsets, touchpad resolution and
  windowTouchScreenCoordinates. They are configuration declarations, not proof
  of negotiated rendering, a dynamic change API or physical touch mapping.
- Six getters on `SmartphoneIntegrationBaseApi`: CarPlay and Android Auto
  projection-visible booleans, their validity getters, connection method and
  its validity getter. Visibility is not automatically connectivity, main-display
  identity or a mapping of the transport enumeration.

26 exact declarations in 21,891 catalog entries. All have vehicle=0; the six
ASL getters have provider=1. The stream and configuration declarations have
provider=0. The ordinary ObservationLogger group filter therefore admits
none of these as direct sweep candidates. A catalog of attributes is not an
exhaustive listing of methods or an authenticated runtime registry.

A bounded static scan of all 389 classes in the 16 manifest-consistent
module overlays found zero direct exact candidate definitions, class or
member references, zero name-only mismatches and zero references to nested
types of the named ASL base API. The scan uses the pinned catalog digest,
USB19 main-reference digest and internal module hashes; it searches only the
exact owners and JVM member signatures, not text strings. This negative
result is scoped to the overlays, not stock classes, reflective discovery,
other firmware, or the native receiver. No supplier authentication is implied.

## Read-only comparison contract

`ProjectionStreamEvidence` is standalone Java 8 fixture code, reusing the
existing synthetic profile/session identity. It is not a DSI listener,
ASL subscriber or port into the controller. An eventual authorized producer
would have to establish source identity, actual display, projection instance,
validity flag semantics, capture timestamps and transport independently.
The contract accepts no raw validity or connection-method enums as known
truth. It requires fresh valid paired visibility flags from the same session
and separately attributed, fresh stream parameters of one declared namespace.
No retained value after missing, invalid, foreign or conflicting observations.

Codec and canvas dimensions are independent. Offsets remain opaque; the
offline limits (16,384 dimensions, signed offset envelope +/-32,768) are
only a defensive sanity bound, not a claimed vehicle specification. No
assumption that a canvas fits a codec rectangle or the physical screen.
The comparison of two readings requires distinct later sequences,
non-overlapping capture windows, same collector/session and freshness.
It can report changed or unchanged *reported stream parameters* only.
No physical geometry, safe area, touch, native return or resize capability
is asserted. It does not modify Full Link or make any layout requests.

## Reproduction and gate

    python3 -B catalog_projection.py /path/to/authorized-USB19.zip
    python3 -B test_catalog_projection.py
    python3 -B test-probe.py

56 Java comparison groups across cable/Wi-Fi fixtures, 11 Python static
inventory regressions, previous probe/host/provider/catalog checks rerun.
The actual archive was read in memory; no vendor class executed.
The new code is compiled by the existing isolated Java 8 CI.
Keep `vehicle_test_allowed=false`; no package is produced. Before trying
a parked diagnostic we still need the authorized matched stock provider,
validated attribution/lifetime, a minimal passive read path and off-car
recovery. A stream-parameter change would be useful evidence but does not
prove that the factory sidebar can be hidden or a safe view-area transition
is available.
