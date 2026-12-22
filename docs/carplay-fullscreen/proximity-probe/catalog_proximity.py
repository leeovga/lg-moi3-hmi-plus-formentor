#!/usr/bin/env python3
"""Read only six relevant declarations from an already-authorized USB19 reference.

Neither provider code nor the catalog is executed or extracted. Catalog presence
does not identify the physical sensor, prove callbacks, or permit vehicle tests.
"""
import argparse
import io
import json
from pathlib import Path
import stat
import zipfile

from verify_provider import (Archive, BASE, USB19_MAIN_SHA256, validate_reference,
                             canonical, need, AuditError)
from audit_usb19 import sha, MAX_TOTAL

MODULE_SHA256 = "e7cdb9b766caac077c0a55955e7b0ae57dfab0153e295b9e5d3b62f532f208e1"
CATALOG = "moi3/datamonitor/catalog.tsv"
MAX_CATALOG = 8 * 1024 * 1024
MAX_JAR_ENTRIES = 20000
MAX_JAR_TOTAL = 64 * 1024 * 1024
MAX_ROWS = 30000
KEY = "org.dsi.ifc.keypanel.DSIKeyPanelListener"
RSI = "generated.de.vw.mib.appadapter.nav2.lib.rsi.resource.input."
# Exact structural keys and types only; ignore unrelated declarations.
EXPECTED = {
    ("DSI", "keypanel", KEY, "updates", "updateProximity"):
        ("dsi_distance", "int keyboardID, int distance, int validFlag"),
    ("DSI", "keypanel", KEY, "updates", "updateAdvancedProximity"):
        ("dsi_advanced", "int keyboardId, int objectId, int proximityArea, int x, int y, int distance, int width, int height, int elapsedTime, int validFlag"),
    ("RSI", "resource/input", RSI+"GeneratedInputTarget", "getters", "getProximitySensorState"):
        ("rsi_state", "ProximitySensorState"),
    ("RSI", "resource/input", RSI+"GeneratedInputTarget", "getters", "getProximitySensorStateOpt"):
        ("rsi_state_optional", "Optional<ProximitySensorState>"),
    ("RSI", "resource/input", RSI+"GeneratedProximitySensorState", "getters", "getIsApproximated"):
        ("rsi_boolean", "Boolean"),
    ("RSI", "resource/input", RSI+"GeneratedProximitySensorState", "getters", "getIsApproximatedOpt"):
        ("rsi_boolean_optional", "Optional<Boolean>"),
}


def read_catalog(data):
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        infos = jar.infolist()
        need(len(infos) <= MAX_JAR_ENTRIES and sum(i.file_size for i in infos) <= MAX_JAR_TOTAL, "JAR limits")
        seen = set()
        for i in infos:
            n = i.filename.rstrip("/")
            need(canonical(n) and n not in seen and not stat.S_ISLNK(i.external_attr >> 16)
                 and not i.flag_bits & 1, "invalid JAR member")
            seen.add(n)
        need(CATALOG in seen, "missing catalog")
        info = jar.getinfo(CATALOG)
        need(not info.is_dir() and info.file_size <= MAX_CATALOG, "catalog limit")
        return jar.read(info)


def parse_catalog(data):
    need(len(data) <= MAX_CATALOG, "catalog size")
    lines = data.decode("utf-8").splitlines()
    need(lines and lines[0] == "# data-monitor-catalog-v1", "catalog version")
    need(len(lines)-1 <= MAX_ROWS, "row limit")
    ids, found = set(), {}
    for line in lines[1:]:
        p = line.split("\t")
        need(len(p) == 10 and p[0] and p[0] not in ids, "invalid declaration")
        ids.add(p[0])
        need(p[8] in ("0", "1") and p[9] in ("0", "1"), "invalid flags")
        key = tuple(p[1:6])
        if key not in EXPECTED:
            continue
        label, typ = EXPECTED[key]
        need(p[6] == typ and label not in found, "ambiguous or changed declaration")
        vehicle, provider = p[8] == "1", p[9] == "1"
        # Current upstream ObservationLogger: only vehicle DSI/ASL candidates.
        # This is its group-admission predicate, not a guarantee of collection.
        found[label] = {"layer": key[0], "vehicle": vehicle, "provider": provider,
                        "upstream_logger_group_admission": vehicle and key[0] in ("DSI", "ASL client API")}
    need(len(found) == len(EXPECTED), "incomplete declaration set")
    return {"catalog_rows": len(ids), "matched_declarations": len(found),
            "declarations": found, "evidence": "CATALOG_DECLARATIONS_ONLY",
            "runtime_binding_verified": False, "sensor_mapping_verified": False,
            "vehicle_test_allowed": False}


def audit(path):
    need(Path(path).stat().st_size <= MAX_TOTAL, "reference ZIP limit")
    with zipfile.ZipFile(path) as z:
        a = Archive(z)
        summary = validate_reference(a)
        need(a.json(BASE+"manifest.json")["main_jar_sha256"] == USB19_MAIN_SHA256, "reference main differs")
        jar = a.read(BASE+"modules/datamonitor.jar")
        need(sha(jar) == MODULE_SHA256, "reference module differs")
        result = parse_catalog(read_catalog(jar))
    result["reference"] = summary
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("usb19", type=Path)
    try:
        result = audit(parser.parse_args().usb19)
    except (OSError, ValueError, TypeError, KeyError, AttributeError, RuntimeError, zipfile.BadZipFile):
        print(json.dumps({"evidence": "REFERENCE_REJECTED", "vehicle_test_allowed": False}))
        return 2
    print(json.dumps(result, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
