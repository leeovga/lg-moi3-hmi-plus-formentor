#!/usr/bin/env python3
"""Review manually recorded, stationary baseline observations. No device I/O.
Never certifies firmware, a native receiver, roadworthiness or release readiness.
"""
import argparse
import json
import re
from pathlib import Path
from diagnostic_review import read_copy

LIMIT = 32768
MATRIX = {
    "CP01": ("iPhone 18 Pro", "wired"),
    "CP02": ("iPhone 18 Pro", "wireless"),
    "CP03": ("iPhone 15 Plus", "wired"),
    "CP04": ("iPhone 15 Plus", "wireless"),
}
CHECKS = ("main_carplay", "apple_maps_main", "cockpit_instruments_normal",
          "audio_controls_normal", "normal_disconnect", "baseline_restored")
VALUES = {"pass", "fail", "not_observed"}
ROOT_KEYS = {"schema", "vehicle", "stationary", "unmodified_normal_session", "observations"}
VEHICLE_KEYS = {"firmware", "hmi", "hmi_plus", "version_confirmed"}
ROW_KEYS = {"id", "phone", "transport", "ios", *CHECKS, "unexpected_anomaly"}

def unique(pairs):
    out = {}
    for k, v in pairs:
        if k in out: raise ValueError("duplicate JSON key")
        out[k] = v
    return out

def decode(raw):
    if not isinstance(raw, bytes) or len(raw) > LIMIT: raise ValueError("input size")
    return json.loads(raw.decode("utf-8"), object_pairs_hook=unique,
                      parse_constant=lambda _: (_ for _ in ()).throw(ValueError("nonfinite")))

def exact(value, keys):
    return isinstance(value, dict) and set(value) == keys

def report(state="BASELINE_PENDING"):
    return {"state": state, "evidence": "USER_REPORTED_ONLY", "native_enabled": False,
            "cluster_live_proven": False, "release_approved": False,
            "cases": dict.fromkeys(MATRIX, "PENDING"), "vehicle_version_match": "UNVERIFIED"}

def review(doc):
    output = report()
    def invalid(): return report("INVALID_RECORD")
    if not exact(doc, ROOT_KEYS) or type(doc["schema"]) is not int or doc["schema"] != 1:
        return invalid()
    v = doc["vehicle"]
    if not exact(v, VEHICLE_KEYS) or any(type(doc[k]) is not bool for k in ("stationary", "unmodified_normal_session")):
        return invalid()
    if type(v["version_confirmed"]) is not bool or not all(isinstance(v[k], str) and len(v[k]) <= 64 and
          re.fullmatch(r"[A-Za-z0-9 ._+()-]*", v[k]) is not None for k in ("firmware", "hmi", "hmi_plus")):
        return invalid()
    if v["firmware"] and v["firmware"] != "1989" or v["hmi"] and v["hmi"] != "H42.325.153":
        output["vehicle_version_match"] = "MISMATCH"
    elif v["firmware"] == "1989" and v["hmi"] == "H42.325.153" and v["hmi_plus"].strip() and v["version_confirmed"]:
        output["vehicle_version_match"] = "REPORTED_MATCH"
    rows = doc["observations"]
    if not isinstance(rows, list) or len(rows) > len(MATRIX): return invalid()
    seen = set(); failure = False; halt = False
    for row in rows:
        if not exact(row, ROW_KEYS) or not isinstance(row["id"], str) or row["id"] not in MATRIX or row["id"] in seen:
            return invalid()
        ident = row["id"]; seen.add(ident)
        if (row["phone"], row["transport"]) != MATRIX[ident] or not isinstance(row["ios"], str) or (
                row["ios"] and not re.fullmatch(r"[0-9]{1,2}\.[0-9]{1,2}(?:\.[0-9]{1,2})?", row["ios"])):
            return invalid()
        if type(row["unexpected_anomaly"]) is not bool or any(not isinstance(row[k], str) or row[k] not in VALUES for k in CHECKS):
            return invalid()
        if row["unexpected_anomaly"] or row["cockpit_instruments_normal"] == "fail" or row["baseline_restored"] == "fail":
            halt = True; output["cases"][ident] = "STOP_REVIEW"
        elif any(row[k] == "fail" for k in CHECKS):
            failure = True; output["cases"][ident] = "REPORT_FAILURE"
        elif row["ios"] and all(row[k] == "pass" for k in CHECKS):
            output["cases"][ident] = "REPORTED_PASS"
    if halt: output["state"] = "STOP_REVIEW"
    elif output["vehicle_version_match"] == "MISMATCH": output["state"] = "TARGET_MISMATCH"
    elif not doc["stationary"] or not doc["unmodified_normal_session"]: output["state"] = "BASELINE_CONDITIONS_UNCONFIRMED"
    elif failure: output["state"] = "BASELINE_ISSUE"
    elif output["vehicle_version_match"] == "REPORTED_MATCH" and all(x == "REPORTED_PASS" for x in output["cases"].values()):
        output["state"] = "BASELINE_RECORDED_REVIEW_REQUIRED"
    return output

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("record", nargs="?", type=Path)
    args = parser.parse_args()
    try: result = review(decode(read_copy(args.record, LIMIT))) if args.record else report()
    except (OSError, ValueError, UnicodeError, RecursionError): result = report("INVALID_RECORD")
    print(json.dumps(result, indent=2, sort_keys=True))
    return 2 if result["state"] in ("STOP_REVIEW", "INVALID_RECORD", "TARGET_MISMATCH", "BASELINE_ISSUE") else 0
if __name__ == "__main__": raise SystemExit(main())
