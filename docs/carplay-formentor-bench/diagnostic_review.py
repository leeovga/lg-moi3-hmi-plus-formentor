#!/usr/bin/env python3
"""Offline review of explicitly selected copies of public-source diagnostic files.
Never polls the vehicle, sends requests, changes a file, or authenticates evidence.
"""
import argparse
import json
import os
from pathlib import Path
import re
import stat

STATUS_LIMIT = 2048  # public CarplayTrialSettings reader bound
GUARD_LIMIT = 8192   # local reviewer limit; not a verified native format limit
STATES = {"idle", "checking", "starting", "ready", "live", "restoring", "error", "rebootRequired", "unavailable"}
GUARD_STATES = {"waiting_stream", "live", "live_idle"}

def read_copy(path, limit):
    path = Path(path)
    if path.is_symlink(): raise ValueError("symlink")
    flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0)
    with os.fdopen(os.open(path, flags), "rb") as stream:
        before = os.fstat(stream.fileno())
        if not stat.S_ISREG(before.st_mode) or not 0 < before.st_size <= limit:
            raise ValueError("unsupported local file")
        data = stream.read(limit + 1)
        after = os.fstat(stream.fileno())
        if len(data) != before.st_size or len(data) > limit or (
                before.st_size, before.st_mtime_ns, before.st_ctime_ns) != (
                after.st_size, after.st_mtime_ns, after.st_ctime_ns):
            raise ValueError("changed input")
        return data

def ascii_text(data, limit):
    if not isinstance(data, bytes) or not 0 < len(data) <= limit:
        raise ValueError("size/type")
    text = data.decode("ascii")
    if any(ord(c) < 32 and c not in "\r\n\t" or ord(c) > 126 for c in text):
        raise ValueError("non-printable")
    text = text.replace("\r\n", "\n")
    if "\r" in text: raise ValueError("bare CR")
    return text

def parse_status(data):
    """Match the public writer's two-line literal format, not a generic
    Java Properties decoder. Reject ambiguous escapes, extra keys and duplicates.
    Detail can contain private text: it is never returned, classified or printed.
    """
    lines = ascii_text(data, STATUS_LIMIT).splitlines()
    if len(lines) != 2 or not lines[0].startswith("state=") or not lines[1].startswith("detail="):
        raise ValueError("unexpected status format")
    state = lines[0][len("state="):]
    if state not in STATES: raise ValueError("unknown state")
    if "\t" in lines[1] or "\\" in lines[1] or len(lines[1][len("detail="):]) > 180:
        raise ValueError("unexpected detail format")
    return state

def parse_guard(data):
    """Only recognize unambiguous whitespace-separated key=value tokens.
    Public trial code tests these names; actual complete guard schema is unknown.
    Do not look for substrings inside free-form messages or infer gate/owner.
    """
    tokens = ascii_text(data, GUARD_LIMIT).split()
    if not 0 < len(tokens) <= 256: raise ValueError("token limit")
    values = {}
    for token in tokens:
        if not re.fullmatch(r"[a-zA-Z_][a-zA-Z0-9_.-]{0,63}=[A-Za-z0-9._:/-]{1,128}", token):
            raise ValueError("unrecognized guard syntax")
        key, value = token.split("=", 1)
        if key in values: raise ValueError("duplicate key")
        values[key] = value
    guard = values.get("state")
    guard = "MISSING" if guard is None else guard if guard in GUARD_STATES else "OTHER"
    routed = values.get("cluster_routed")
    if routed is not None and routed not in ("0", "1"): raise ValueError("invalid route label")
    if routed is None: routed = "MISSING"
    return guard, routed

def classify(status, guard, routed):
    if "INVALID" in (status, guard, routed) or status in ("error", "rebootRequired", "restoring"):
        return "REVIEW_STOP"
    if status == "MISSING": return "NO_STATUS"
    if status == "live":
        if guard in ("live", "live_idle") and routed == "1": return "CORROBORATED_LABEL_ONLY"
        if guard == "waiting_stream" or routed == "0": return "CONFLICTING_LABELS"
        return "UNCONFIRMED_LIVE_LABEL"
    if status == "ready" and guard == "waiting_stream" and routed != "1":
        return "CORROBORATED_LABEL_ONLY"
    if status in ("idle", "checking", "ready", "unavailable") and (
            guard in ("live", "live_idle") or routed == "1"):
        return "CONFLICTING_LABELS"
    return "STATUS_LABEL_ONLY"

def review(status=None, guard=None):
    """Byte copies only; absence means unknown, never native/clear."""
    s, g, route = "MISSING", "MISSING", "MISSING"
    if status is not None:
        try: s = parse_status(status)
        except (ValueError, UnicodeError): s = "INVALID"
    if guard is not None:
        try: g, route = parse_guard(guard)
        except (ValueError, UnicodeError): g, route = "INVALID", "INVALID"
    return {"schema": 1, "source": "UNTRUSTED_LOCAL_COPY", "status_label": s,
            "guard_label": g, "route_label": route,
            "classification": classify(s, g, route), "native_enabled": False,
            "live_proven": False, "recovery_proven": False,
            "causal_identity_verified": False}
def review_files(status_file=None, guard_file=None):
    def optional(path, limit):
        if path is None: return None
        try: return read_copy(path, limit)
        except (OSError, ValueError): return b""  # invalid, not missing
    return review(optional(status_file, STATUS_LIMIT), optional(guard_file, GUARD_LIMIT))

def bridge_line(report):
    """Fixed allowlisted labels only; never raw file content or personal data."""
    return "|".join(("HMI_HINT_V1", report["status_label"], report["guard_label"],
                      report["route_label"], report["classification"]))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--status-copy", type=Path)
    parser.add_argument("--guard-copy", type=Path)
    parser.add_argument("--local-copy", action="store_true", help="confirm explicit local copies, not a live vehicle path")
    parser.add_argument("--bridge", action="store_true", help="emit only fixed review labels for offline replay")
    args = parser.parse_args()
    if (args.status_copy or args.guard_copy) and not args.local_copy:
        parser.error("select copies that you are authorized to inspect; confirm --local-copy")
    report = review_files(args.status_copy, args.guard_copy)
    print(bridge_line(report) if args.bridge else json.dumps(report, indent=2, sort_keys=True))
    return 2 if report["classification"] in ("REVIEW_STOP", "CONFLICTING_LABELS") else 0
if __name__ == "__main__": raise SystemExit(main())
