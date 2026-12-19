"""Synthetic surface and ownership evidence, never actual display I/O."""
from dataclasses import replace
import unittest

from session_policy import Route
from surface_policy import (
    Binding, NATIVE_ROUTE, PROJECTED_ROUTE, SurfaceSnapshot,
    TARGET_DISPLAY, TARGET_ID, inspect_surface,
)

TARGET = "abcdef00-0000-0000-0000-000000000033"
OTHER = "abcdef00-0000-0000-0000-000000000034"
BOOT = "fixture-boot"
BINDING = Binding(1, BOOT, TARGET)


def snapshot(name=NATIVE_ROUTE, uid=TARGET, owner=None, verified=True):
    return SurfaceSnapshot(
        {"status": "ok", "data": [{"id": uid, "internalIdentifier": TARGET_ID, "name": name}]},
        {"status": "ok", "data": {"id": uid, "internalIdentifier": TARGET_ID,
                                   "name": name, "display": {"name": TARGET_DISPLAY},
                                   "width": 1280, "height": 480}},
        verified, owner,
    )


class SurfacePolicyTests(unittest.TestCase):
    def assert_unknown(self, snap, expected=None):
        self.assertIs(inspect_surface(snap, expected).route, Route.UNKNOWN)

    def test_native_unique(self):
        r = inspect_surface(snapshot())
        self.assertIs(r.route, Route.NATIVE)
        self.assertEqual(r.surface_uuid, TARGET)

    def test_own_projection_requires_exact_owner(self):
        self.assertIs(inspect_surface(snapshot(PROJECTED_ROUTE, owner=BINDING), BINDING).route,
                      Route.OWN_SESSION)

    def test_projection_without_owner(self):
        self.assert_unknown(snapshot(PROJECTED_ROUTE), BINDING)

    def test_foreign_owner_preserved(self):
        for name in (NATIVE_ROUTE, PROJECTED_ROUTE):
            for owner in (replace(BINDING, session=2), replace(BINDING, boot="other-boot"),
                          replace(BINDING, surface_uuid=OTHER)):
                with self.subTest(name=name, owner=owner):
                    self.assertIs(inspect_surface(snapshot(name, owner=owner), BINDING).route,
                                  Route.OTHER)

    def test_native_held_by_session_cannot_admit_another(self):
        s = snapshot(owner=BINDING)
        self.assertIs(inspect_surface(s).route, Route.OTHER)
        self.assertIs(inspect_surface(s, BINDING).route, Route.NATIVE)

    def test_missing_ownership_proof(self):
        for verified in (False, None, 1, "true"):
            with self.subTest(verified=verified):
                self.assert_unknown(snapshot(verified=verified))
                self.assert_unknown(snapshot(PROJECTED_ROUTE, owner=BINDING, verified=verified), BINDING)

    def test_malformed_binding_refused(self):
        for invalid in (replace(BINDING, session=True), replace(BINDING, session=0),
                        replace(BINDING, boot=""), replace(BINDING, surface_uuid="bad"), {}):
            with self.subTest(invalid=invalid):
                self.assert_unknown(snapshot(owner=invalid), BINDING)
                self.assert_unknown(snapshot(), invalid)

    def test_collection_error_and_invalid_rows(self):
        for collection in (None, {}, {"status": "error", "data": []},
                           {"status": "ok", "data": {}}, {"status": "ok", "data": [None]}):
            with self.subTest(collection=collection):
                self.assert_unknown(replace(snapshot(), collection=collection))

    def test_missing_or_duplicate_target_identifier(self):
        for rows in ([], [{"id": OTHER, "internalIdentifier": "34"}],
                     [{"id": TARGET, "internalIdentifier": "33"},
                      {"id": OTHER, "internalIdentifier": "33"}]):
            with self.subTest(rows=rows):
                self.assert_unknown(replace(snapshot(), collection={"status": "ok", "data": rows}))

    def test_ambiguous_numeric_target_id(self):
        s = snapshot()
        s.collection["data"].append({"id": OTHER, "internalIdentifier": 33})
        self.assert_unknown(s)

    def test_duplicate_uuid_even_if_other_identifier_or_uppercase(self):
        for uid in (TARGET, TARGET.upper()):
            s = snapshot()
            s.collection["data"].append({"id": uid, "internalIdentifier": "34"})
            self.assert_unknown(s)

    def test_conflicting_native_name_on_other_surface(self):
        s = snapshot(PROJECTED_ROUTE, owner=BINDING)
        s.collection["data"].append({"id": OTHER, "internalIdentifier": "34", "name": NATIVE_ROUTE})
        self.assert_unknown(s, BINDING)

    def test_unrelated_surface_does_not_override_target(self):
        s = snapshot()
        s.collection["data"].append({"id": OTHER, "internalIdentifier": "34", "name": "other"})
        self.assertIs(inspect_surface(s).route, Route.NATIVE)

    def test_canonical_uuid_shape(self):
        for uid in ("-" * 36, "a" * 36, TARGET.upper(), "", None, 33):
            with self.subTest(uid=uid):
                self.assert_unknown(snapshot(uid=uid))

    def test_surface_uuid_must_remain_bound(self):
        self.assert_unknown(snapshot(uid=OTHER), BINDING)

    def test_detail_error(self):
        for detail in (None, {}, {"status": "error", "data": {}}, {"status": "ok", "data": []}):
            self.assert_unknown(replace(snapshot(), detail=detail))

    def test_detail_must_correlate_identifier_and_uuid(self):
        for field, value in (("id", OTHER), ("internalIdentifier", 33), ("internalIdentifier", "34")):
            s = snapshot()
            s.detail["data"][field] = value
            self.assert_unknown(s)

    def test_wrong_display(self):
        for display in (None, "navi-kombi-display", {}, {"name": "main-display"}):
            s = snapshot()
            s.detail["data"]["display"] = display
            self.assert_unknown(s)

    def test_exact_integer_geometry(self):
        for width, height in ((1280, 720), (1920, 480), (1280.0, 480), ("1280", 480),
                              (True, 480), (1280, None)):
            s = snapshot()
            s.detail["data"].update(width=width, height=height)
            self.assert_unknown(s)

    def test_unrecognized_route_and_inconsistent_reads(self):
        self.assert_unknown(snapshot("alien-route"))
        s = snapshot()
        s.detail["data"]["name"] = PROJECTED_ROUTE
        self.assert_unknown(s, BINDING)


if __name__ == "__main__":
    unittest.main(verbosity=2)
