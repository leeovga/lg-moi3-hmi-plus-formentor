"""Read-only, offline validation of synthetic display-management replies.

Based on the public HMI+ Trial.surface()/route() contract. The expected
binding and independently verified ownership are abstract adapter evidence;
this module does not contact the display service or grant route ownership.
"""
from dataclasses import dataclass
import re

from session_policy import Route


NATIVE_ROUTE = "navi-kombi-renderingsurface"
PROJECTED_ROUTE = "surfaceid://7005"
TARGET_DISPLAY = "navi-kombi-display"
TARGET_ID = "33"
_UUID = re.compile(r"[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")


@dataclass(frozen=True)
class Binding:
    session: int
    boot: str
    surface_uuid: str


def valid_binding(binding):
    return (isinstance(binding, Binding) and type(binding.session) is int
            and binding.session > 0 and isinstance(binding.boot, str)
            and bool(binding.boot.strip()) and isinstance(binding.surface_uuid, str)
            and _UUID.fullmatch(binding.surface_uuid) is not None)


@dataclass(frozen=True)
class SurfaceSnapshot:
    collection: object
    detail: object
    ownership_verified: bool
    owner: Binding | None = None


@dataclass(frozen=True)
class SurfaceResult:
    route: Route
    surface_uuid: str | None
    reason: str


def _unknown(reason):
    return SurfaceResult(Route.UNKNOWN, None, reason)


def inspect_surface(snapshot: SurfaceSnapshot, expected: Binding | None = None):
    if expected is not None and not valid_binding(expected):
        return _unknown("invalid-expected-binding")
    if snapshot.owner is not None and not valid_binding(snapshot.owner):
        return _unknown("invalid-owner-binding")
    collection, detail = snapshot.collection, snapshot.detail
    if not isinstance(collection, dict) or collection.get("status") != "ok":
        return _unknown("collection-not-verified")
    rows = collection.get("data")
    if not isinstance(rows, list) or not all(isinstance(row, dict) for row in rows):
        return _unknown("invalid-collection")
    if any(row.get("internalIdentifier") == 33 for row in rows):
        return _unknown("ambiguous-identifier-type")
    candidates = [row for row in rows if row.get("internalIdentifier") == TARGET_ID]
    if len(candidates) != 1:
        return _unknown("target-not-unique")
    candidate = candidates[0]
    uid = candidate.get("id")
    if not isinstance(uid, str) or not _UUID.fullmatch(uid):
        return _unknown("invalid-target-uuid")
    if sum(isinstance(row.get("id"), str) and row["id"].lower() == uid for row in rows) != 1:
        return _unknown("duplicate-target-uuid")
    if any(row is not candidate and row.get("name") == NATIVE_ROUTE for row in rows):
        return _unknown("conflicting-native-surface")
    if expected is not None and uid != expected.surface_uuid:
        return _unknown("target-identity-changed")
    if not isinstance(detail, dict) or detail.get("status") != "ok":
        return _unknown("detail-not-verified")
    row = detail.get("data")
    if not isinstance(row, dict) or row.get("id") != uid or row.get("internalIdentifier") != TARGET_ID:
        return _unknown("target-detail-mismatch")
    display = row.get("display")
    if not isinstance(display, dict) or display.get("name") != TARGET_DISPLAY:
        return _unknown("wrong-display")
    if (type(row.get("width")) is not int or type(row.get("height")) is not int
            or (row["width"], row["height"]) != (1280, 480)):
        return _unknown("wrong-geometry")
    name = row.get("name")
    if "name" in candidate and candidate["name"] != name:
        return _unknown("collection-detail-route-mismatch")
    if name not in (NATIVE_ROUTE, PROJECTED_ROUTE):
        return _unknown("unrecognized-route")
    if snapshot.ownership_verified is not True:
        return _unknown("ownership-not-verified")
    if snapshot.owner is not None and (expected is None or snapshot.owner != expected):
        return SurfaceResult(Route.OTHER, uid, "foreign-owner")
    if name == NATIVE_ROUTE:
        return SurfaceResult(Route.NATIVE, uid, "native-route-verified")
    if expected is not None and snapshot.owner == expected:
        return SurfaceResult(Route.OWN_SESSION, uid, "own-projection-verified")
    return _unknown("projection-without-owner")
