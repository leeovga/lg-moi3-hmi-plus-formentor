"""Public receiver-control contract, offline with in-memory doubles only.

The exact-firmware assets are deliberately NOT loaded. No real sockets,
process identities, filesystem permissions, receiver enablement, or phone
services are involved. We exercise the public check/enable/disable methods,
not main() or load_receiver(), and keep the original file unchanged.
"""
from contextlib import contextmanager
import copy
import importlib.util
from pathlib import Path
import stat
import sys
import unittest
from types import SimpleNamespace


SOURCE = Path(__file__).resolve().parents[1] / "carplay-receiver-control.py"
FAKE_SOCKET = "/run/aid-map.sock"
FAKE_GATE = "/fixture/gate"
OWNER = {"pid": 42, "start": "fixture-generation", "boot": "fixture-boot"}


class ReceiverWorld:
    """Strict double; all records and metadata are invented and in memory."""

    def __init__(self):
        spec = importlib.util.spec_from_file_location("offline_receiver_control", SOURCE)
        self.control = importlib.util.module_from_spec(spec)
        previous = sys.dont_write_bytecode
        try:
            spec.loader.exec_module(self.control)
        finally:
            sys.dont_write_bytecode = previous
        self.receipt = self.control.RECEIPT
        self.records = {}
        self.enabled = False
        self.capability = True
        self.verified = True
        self.receiver_state = "loaded"
        self.enable_error = False
        self.disable_error = False
        self.gate_identity = (17, 100)
        self.socket_meta = SimpleNamespace(st_mode=stat.S_IFSOCK | 0o600,
                                           st_uid=986, st_gid=44)
        self.calls = []
        self.locked = False
        self.control.os = SimpleNamespace(
            path=SimpleNamespace(lexists=self.exists),
            lstat=self.lstat, unlink=self.unlink,
        )
        self.receiver = SimpleNamespace(
            GATE=FAKE_GATE, status=self.status, activation_lock=self.lock,
            atomic=self.atomic, document=self.document, set_enabled=self.set_enabled,
        )

    @contextmanager
    def lock(self):
        if self.locked:
            raise AssertionError("Unexpected nested fixture lock")
        self.locked = True
        self.calls.append("lock")
        try:
            yield
        finally:
            self.locked = False
            self.calls.append("unlock")

    def exists(self, path):
        if path == self.receipt:
            return path in self.records
        if path == FAKE_GATE:
            return self.enabled
        raise AssertionError("Unexpected simulated path " + path)

    def status(self):
        return {"receiver_loaded_verified": self.verified, "state": self.receiver_state,
                "capability_enabled": self.capability, "gate_enabled": self.enabled}

    def lstat(self, path):
        if path == FAKE_SOCKET:
            if self.socket_meta is None:
                raise FileNotFoundError("collector fixture absent")
            return self.socket_meta
        if path == FAKE_GATE and self.enabled:
            return SimpleNamespace(st_dev=self.gate_identity[0], st_ino=self.gate_identity[1])
        raise AssertionError("Unexpected simulated lstat " + path)

    def atomic(self, path, value):
        if not self.locked or path != self.receipt:
            raise AssertionError("Unexpected simulated receipt write")
        self.calls.append("receipt:" + value["phase"])
        self.records[path] = copy.deepcopy(value)

    def document(self, path):
        if not self.locked or path != self.receipt:
            raise AssertionError("Unexpected simulated receipt read")
        return copy.deepcopy(self.records[path])

    def set_enabled(self, value):
        if not self.locked:
            raise AssertionError("Simulated gate operation outside receiver lock")
        self.calls.append("gate:on" if value else "gate:off")
        if (value and self.enable_error) or (not value and self.disable_error):
            raise RuntimeError("fixture gate operation failed")
        self.enabled = value

    def unlink(self, path):
        if not self.locked or path != self.receipt:
            raise AssertionError("Unexpected simulated unlink")
        self.calls.append("receipt:remove")
        del self.records[path]

    def check(self):
        return self.control.check(self.receiver, self.receipt)

    def enable(self, owner=OWNER):
        return self.control.enable(self.receiver, self.receipt, copy.deepcopy(owner))

    def disable(self, owner=OWNER):
        return self.control.disable(self.receiver, self.receipt, copy.deepcopy(owner))


class ReceiverContractTests(unittest.TestCase):
    def setUp(self):
        self.w = ReceiverWorld()

    def test_check_is_read_only(self):
        self.assertTrue(self.w.check()["receiver_loaded_verified"])
        self.assertFalse(self.w.enabled)
        self.assertEqual(self.w.calls, [])

    def test_receiver_not_verified_refused(self):
        self.w.verified = False
        with self.assertRaises(ValueError):
            self.w.enable()
        self.assertFalse(self.w.enabled)
        self.assertEqual(self.w.records, {})

    def test_receiver_not_loaded_refused(self):
        self.w.receiver_state = "fixture-not-loaded"
        with self.assertRaises(ValueError):
            self.w.enable()
        self.assertFalse(self.w.enabled)

    def test_capability_not_verified_refused(self):
        self.w.capability = False
        with self.assertRaises(ValueError):
            self.w.enable()
        self.assertFalse(self.w.enabled)

    def test_existing_receipt_refused_without_removal(self):
        self.w.records[self.w.receipt] = {"fixture": "other-owner"}
        with self.assertRaises(ValueError):
            self.w.enable()
        self.assertEqual(self.w.records[self.w.receipt], {"fixture": "other-owner"})
        self.assertNotIn("gate:on", self.w.calls)

    def test_existing_gate_refused(self):
        self.w.enabled = True
        with self.assertRaises(ValueError):
            self.w.enable()
        self.assertTrue(self.w.enabled)
        self.assertEqual(self.w.records, {})

    def test_missing_or_wrong_collector_refused(self):
        invalid = (
            None,
            SimpleNamespace(st_mode=stat.S_IFREG | 0o600, st_uid=986, st_gid=44),
            SimpleNamespace(st_mode=stat.S_IFSOCK | 0o600, st_uid=0, st_gid=44),
            SimpleNamespace(st_mode=stat.S_IFSOCK | 0o600, st_uid=986, st_gid=0),
            SimpleNamespace(st_mode=stat.S_IFSOCK | 0o666, st_uid=986, st_gid=44),
        )
        for metadata in invalid:
            with self.subTest(metadata=metadata):
                w = ReceiverWorld()
                w.socket_meta = metadata
                with self.assertRaises((ValueError, FileNotFoundError)):
                    w.enable()
                self.assertEqual(w.records, {})
                self.assertNotIn("gate:on", w.calls)

    def test_enable_disable_ordered_receipt(self):
        result = self.w.enable()
        self.assertTrue(result["enabled"])
        self.assertTrue(self.w.enabled)
        self.assertEqual(self.w.records[self.w.receipt]["phase"], "enabled")
        self.assertEqual(self.w.calls, ["lock", "receipt:opening", "gate:on", "receipt:enabled", "unlock"])
        self.assertEqual(self.w.disable(), {"enabled": False, "owned_gate": True})
        self.assertFalse(self.w.enabled)
        self.assertEqual(self.w.records, {})
        self.assertEqual(self.w.calls[-4:], ["lock", "gate:off", "receipt:remove", "unlock"])

    def test_wrong_owner_does_not_disable_gate(self):
        self.w.enable()
        with self.assertRaises(ValueError):
            self.w.disable(dict(OWNER, start="foreign-generation"))
        self.assertTrue(self.w.enabled)
        self.assertIn(self.w.receipt, self.w.records)
        self.assertNotIn("gate:off", self.w.calls)

    def test_changed_gate_identity_retains_receipt(self):
        self.w.enable()
        self.w.gate_identity = (17, 101)
        with self.assertRaises(ValueError):
            self.w.disable()
        self.assertTrue(self.w.enabled)
        self.assertIn(self.w.receipt, self.w.records)

    def test_incomplete_receipt_retained(self):
        self.w.enable()
        self.w.records[self.w.receipt]["phase"] = "opening"
        with self.assertRaises(ValueError):
            self.w.disable()
        self.assertTrue(self.w.enabled)
        self.assertIn(self.w.receipt, self.w.records)

    def test_enable_failure_cleans_lease_if_rollback_succeeds(self):
        self.w.enable_error = True
        with self.assertRaises(RuntimeError):
            self.w.enable()
        self.assertFalse(self.w.enabled)
        self.assertNotIn(self.w.receipt, self.w.records)
        self.assertIn("gate:off", self.w.calls)

    def test_enable_and_rollback_failure_retains_receipt(self):
        self.w.enable_error = True
        self.w.disable_error = True
        with self.assertRaises(RuntimeError):
            self.w.enable()
        self.assertIn(self.w.receipt, self.w.records)
        self.assertEqual(self.w.records[self.w.receipt]["phase"], "opening")

    def test_disable_failure_retains_receipt(self):
        self.w.enable()
        self.w.disable_error = True
        with self.assertRaises(RuntimeError):
            self.w.disable()
        self.assertTrue(self.w.enabled)
        self.assertIn(self.w.receipt, self.w.records)

    def test_disable_without_receipt_does_not_touch_foreign_gate(self):
        self.w.enabled = True
        self.assertEqual(self.w.disable(), {"enabled": False, "owned_gate": False})
        self.assertTrue(self.w.enabled)
        self.assertNotIn("gate:off", self.w.calls)


if __name__ == "__main__":
    unittest.main(verbosity=2)
