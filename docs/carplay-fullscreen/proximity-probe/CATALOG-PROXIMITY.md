# USB19 — alternative proximity discovery (offline, 2026-12-22)

Reference: HMI H42.325.153, release 20261204-usb19. The local authorized copy
matches its manifest for 40 payloads and 16 module overlays; the module digest
is pinned by the analyzer. This is consistency, not supplier authenticity.
Nothing from the original archive or user diagnostic data is published.

## Evidence

The embedded datamonitor catalog has 21,891 declarations. In addition to the
existing ASL APPROXIMATED (1647) consumer, the exact typed catalog has six
declarations belonging to two candidate paths:

- DSI keypanel: DSIKeyPanelListener.updateProximity; also declares
  updateAdvancedProximity. Prefer the distance-only declaration if a
  passive, read-only path can be verified; do not capture coordinates or
  advanced object data. The keyboard/display instance, distance semantics,
  validity and delivery while projection is foreground are unknown.
- RSI resource/input: GeneratedInputTarget.getProximitySensorState and
  its optional form; GeneratedProximitySensorState.getIsApproximated and
  its optional form. The namespace is a nav2 app adapter, not proof of
  a global service. No verified lifetime, instance or subscription.

All six have vehicle=0 and provider=0. USB19 bytecode (javap, no class
loading in the target) of Catalog$Entry confirms column 8 = vehicle and
column 9 = provider. ObservationLogger's constructor requires vehicle=true
and layer DSI or ASL client API before group admission. Thus none of these
six is a direct sweep candidate. This is also the predicate in the current
public source. The upstream generic CatalogSources can plan DSI callbacks
for selected visible declarations, but that is not a qualified, continuously
available observation path while CarPlay covers the UI. Its generic
interceptor also inspects callback arguments, which is not an appropriate
minimal diagnostic for advanced proximity. ScreenSignals' existing read-only
RSI temperature path does not establish an input-resource binding.

References in the upstream tree:
- [Catalog.java](https://github.com/jilleb/lg-moi3-hmi-plus/blob/main/Tools/hmi-datamonitor/src/moi3/datamonitor/Catalog.java)
- [ObservationLogger.java](https://github.com/jilleb/lg-moi3-hmi-plus/blob/main/Tools/hmi-datamonitor/src/moi3/datamonitor/ObservationLogger.java)
- [CatalogSources.java](https://github.com/jilleb/lg-moi3-hmi-plus/blob/main/Tools/hmi-datamonitor/src/moi3/datamonitor/CatalogSources.java)
- [DataMonitor.java](https://github.com/jilleb/lg-moi3-hmi-plus/blob/main/Tools/hmi-datamonitor/src/moi3/datamonitor/DataMonitor.java)

These are declarations and filter analysis, not a sensor measurement.

## Reproduce with the local authorized reference

    python3 -B catalog_proximity.py /path/to/authorized-USB19.zip
    python3 -B test_catalog_proximity.py

The report contains fixed labels, declaration counts and flags, never raw
catalog content, callback arguments or private diagnostics. The analyzer
checks manifest consistency, main/module pinned hashes, nested archive
limits, and exact declaration keys and signatures. Ten synthetic regressions
exercise the parser and archive screening. Included in test-probe.py.

## Decision and next gate

Keep the existing ASL property as the primary candidate; DSI and RSI are
alternatives, not additional subscriptions to enable now. No generic debug
monitor or modified logger on the car, no interception of input events and
no property writes. First establish a trusted provider, exact runtime
service/instance and host lifecycle. A future narrow diagnostic may compare
boolean near/far (or an explicitly calibrated distance-only observation)
against the user's reported foreground context with the car parked. No
projection resize, sidebar changes, climate interception or installation
is justified by these declarations alone.

`vehicle_test_allowed = false` remains unchanged.
