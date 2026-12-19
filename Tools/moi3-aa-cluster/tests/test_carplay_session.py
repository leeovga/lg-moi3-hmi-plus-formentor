"""Offline tests of the real public Trial controller, never a vehicle installer.

Run at the repository root:
    python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_carplay_session.py' -v

All vehicle-facing operations are replaced with a strict in-memory simulation.
The verified payload, native activation and renderer are test doubles, not
implementations of the unavailable firmware assets. No real process, device,
socket, mount, signal, network, or system service is accessed by these tests.
"""
import copy
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import posixpath
import unittest
from types import SimpleNamespace
from unittest.mock import Mock


SOURCE = (
    Path(__file__).resolve().parents[2]
    / "hmi-oncar" / "usb_install" / "carplay_trial.py"
)
NATIVE = "navi-kombi-renderingsurface"
PROJECTED = "surfaceid://7005"
UUID = "00000000-0000-0000-0000-000000000033"


class Refused(Exception):
    pass


def digest(data):
    return hashlib.sha256(data).hexdigest()


class World:
    """Models only the commands and paths explicitly exercised by Trial."""

    def __init__(self):
        # The real file is imported once per test with an injected fake engine.
        spec = importlib.util.spec_from_file_location("offline_carplay_trial", SOURCE)
        self.mod = importlib.util.module_from_spec(spec)
        self.mod.e = SimpleNamespace(Stop=Refused)
        spec.loader.exec_module(self.mod)
        m = self.mod
        self.files = {m.TARGET: b"synthetic-stock"}
        self.original = self.files[m.TARGET]
        self.patched = b"synthetic-transformed"
        self.boot_id = "synthetic-boot"
        self.events = []
        self.services = {m.AA: False, m.CP: True}
        self.route = NATIVE
        self.mount_source = None
        self.capability = False
        self.gate = False
        self.clock = 0.0
        self.block_lock = False
        self.guard_exited = False
        self.guard_stubborn = False
        self.route_fails = False
        self.receiver_loads = True
        self.pid = 12345  # simulated PID; never passed to real os.kill
        self.birth = "synthetic-birth"
        self.guard = SimpleNamespace(pid=self.pid, poll=self.poll)
        self.guard_launched = False
        self.release_dir = "/fixture/release"
        self.payload_dir = self.release_dir + "/cluster/carplay"

        m.e = SimpleNamespace(
            Stop=Refused, atomic=self.atomic, text=self.read_text,
            regular=self.regular, digest=lambda p: digest(self.read(p)),
            load=self.document, verify=Mock(), files=Mock(),
        )
        m.os = SimpleNamespace(
            path=SimpleNamespace(
                lexists=lambda p: p in self.files,
                isfile=lambda p: p in self.files,
                dirname=posixpath.dirname, join=posixpath.join,
            ),
            kill=self.kill, unlink=self.unlink, setsid=lambda: None,
        )
        m.open = self.open_lock
        m.fcntl = SimpleNamespace(LOCK_EX=2, LOCK_NB=4, flock=self.flock)
        m.time = SimpleNamespace(time=lambda: self.clock, sleep=self.sleep)
        m.subprocess = SimpleNamespace(Popen=self.launch)
        m.boot = lambda: self.boot_id
        m.birth = self.process_birth
        m.inode = self.inode
        self.device = SimpleNamespace(
            p=lambda path: path, current=lambda: self.release_dir,
            runner=self.run, label=Mock(),
        )
        self.activation = SimpleNamespace(
            prepare=Mock(),
            Metadata=lambda: SimpleNamespace(snapshot=lambda p: {"fixture": True},
                                              apply=Mock()),
            read=self.read, digest=digest,
            payload=lambda: {"stock_sha256": digest(self.original),
                             "patched_stock_sha256": digest(self.patched)},
            cp_elf=SimpleNamespace(patch=lambda original, sha: self.patched),
            create=self.create, atomic=self.atomic, document=self.document,
            set_capability=self.set_capability, set_enabled=self.set_enabled,
            status=lambda: {"receiver_loaded_verified": self.receiver_loads},
            gate_valid=lambda: self.gate, syncdir=Mock(), BUILD="fixture",
        )
        self.trial = m.Trial(self.device)
        self.install_manifest()
        # Staging and receiver loading require unavailable assets and are
        # deliberately replaced, independently of the real payload checks.
        self.trial.stage = Mock(side_effect=self.stage)

    def install_manifest(self):
        m = self.mod
        expected = {"runtime/carplay-receiver-profile.json": "fixture-hash"}
        self.files["/run/hmiplus/release"] = self.release_dir
        self.files[self.release_dir + "/installed.json"] = {
            "compatibility": {"native_variant": "1989", "native_enabled": True},
            "files": {"cluster/carplay/" + k: v for k, v in expected.items()},
        }
        self.files[self.payload_dir + "/runtime/carplay-receiver-profile.json"] = {
            "target": "MOI3-LG-SE-1989", "release": m.RELEASE,
            "firmware": {}, "stock_carplay_sha256": digest(self.original),
        }
        m.e.files.return_value = expected

    def stage(self, source):
        if source != self.payload_dir:
            raise AssertionError("Unexpected staged source")
        if self.mod.RECEIPT in self.files:
            raise Refused("Previous trial needs restoration")
        self.trial.activation = self.activation

    def atomic(self, path, value):
        self.files[path] = copy.deepcopy(value)

    def read(self, path):
        if path == self.mod.TARGET and self.mount_source is not None:
            return self.files[self.mount_source]
        return self.files[path]

    def read_text(self, path):
        value = self.read(path)
        return value.decode() if isinstance(value, bytes) else value

    def regular(self, path):
        self.read(path)
        return path

    def document(self, path):
        return copy.deepcopy(self.read(path))

    def create(self, path, value):
        if path in self.files:
            raise AssertionError("Fixture already exists")
        self.files[path] = value

    def unlink(self, path):
        self.events.append(("unlink", path))
        del self.files[path]

    def open_lock(self, path, mode):
        if path not in ("/run/hmiplus/install.lock", self.mod.BASE + "/guard.lock") or mode != "a":
            raise AssertionError("Unexpected file open: " + path)
        return io.StringIO()

    def flock(self, lock, flags):
        if self.block_lock:
            raise IOError("fixture lock busy")

    def sleep(self, seconds):
        self.clock += seconds

    def inode(self, path):
        if path == self.mod.TARGET and self.mount_source is None:
            return [1, 1]
        if path == self.mod.STATE + "/patched.carplay" or (
            path == self.mod.TARGET and self.mount_source is not None
        ):
            return [1, 2]
        raise AssertionError("Unexpected inode: " + path)

    def process_birth(self, pid):
        if pid != self.pid:
            raise AssertionError("Unexpected simulated PID")
        return self.birth if self.guard_launched and not self.guard_exited else None

    def poll(self):
        return 0 if self.guard_exited else None

    def launch(self, argv, **kwargs):
        if argv[:2] != ["python", self.mod.BASE + "/carplay-vehicle-trial.py"]:
            raise AssertionError("Unexpected process launch")
        if argv[2:] != [self.boot_id, UUID, "--phone-disconnected"]:
            raise AssertionError("Unexpected guard arguments")
        self.events.append(("guard", "launch"))
        self.guard_launched = True
        self.guard_exited = False
        return self.guard

    def kill(self, pid, sig):
        if pid != self.pid or sig != self.mod.signal.SIGTERM:
            raise AssertionError("Unexpected simulated signal")
        self.events.append(("guard", "stop"))
        if not self.guard_stubborn:
            self.guard_exited = True

    def set_capability(self, value):
        self.events.append(("capability", value))
        self.capability = value

    def set_enabled(self, value):
        self.events.append(("gate", value))
        self.gate = value

    def run(self, args, timeout):
        """Strict whitelist; no invocation of subprocess or external I/O."""
        m = self.mod
        cmd = tuple(args)
        self.events.append(cmd)
        if cmd[:4] == ("systemctl", "show", "-p", "ActiveState") and len(cmd) == 5:
            return "ActiveState=" + ("active" if self.services[cmd[4]] else "inactive")
        if len(cmd) == 3 and cmd[0] == "systemctl" and cmd[1] in ("start", "stop"):
            self.services[cmd[2]] = cmd[1] == "start"
            return ""
        if cmd == ("mount", "--bind", m.STATE + "/patched.carplay", m.TARGET):
            self.mount_source = cmd[2]
            return ""
        if cmd == ("umount", m.TARGET):
            self.mount_source = None
            return ""
        query = ("curl", "-g", "-fsS", "-m3")
        if cmd == query + (m.SURFACES,):
            return json.dumps({"status": "ok", "data": [{"internalIdentifier": "33", "id": UUID}]})
        if cmd == query + (m.SURFACES + "/" + UUID,):
            return json.dumps({"status": "ok", "data": {
                "id": UUID, "internalIdentifier": "33", "display": {"name": "navi-kombi-display"},
                "width": 1280, "height": 480, "name": self.route,
            }})
        if cmd == query + ("-H", "Content-Type: application/json", "-X", "POST",
                           m.SURFACES + "/" + UUID, "-d", '{"name":"navi-kombi-renderingsurface"}'):
            if not self.route_fails:
                self.route = NATIVE
            return json.dumps({"status": "error" if self.route_fails else "ok"})
        raise AssertionError("Unexpected simulated command: " + repr(cmd))

    def guard_status(self, state, routed, gate=True):
        self.files[self.mod.BASE + "/guard.status"] = (
            "state=%s\ncluster_routed=%d\n" % (state, routed)
        )
        self.gate = gate
        self.route = PROJECTED if routed else NATIVE


class SessionTests(unittest.TestCase):
    def setUp(self):
        self.w = World()
        self.t = self.w.trial
        self.m = self.w.mod

    def start(self):
        self.t.start()
        self.assertEqual(self.t.state, "starting")
        self.assertIsNotNone(self.t.receipt)
        self.assertEqual(self.w.route, NATIVE)

    def live(self):
        self.start()
        self.w.guard_status("live", 1)
        self.t.tick()
        self.assertEqual(self.t.state, "live")

    def assert_restored(self, state):
        self.assertEqual(self.t.state, state)
        self.assertEqual(self.w.route, NATIVE)
        self.assertIsNone(self.w.mount_source)
        self.assertFalse(self.w.gate)
        self.assertFalse(self.w.capability)
        self.assertIsNone(self.t.receipt)
        self.assertIsNone(self.t.lock)
        self.assertNotIn(self.m.RECEIPT, self.w.files)
        self.assertEqual(self.w.read(self.m.TARGET), self.w.original)

    def assert_no_changes(self):
        self.assertIsNone(self.w.mount_source)
        self.assertFalse(self.w.guard_launched)
        self.assertFalse(self.w.capability)
        self.assertFalse(any(c[0] in ("mount", "umount", "guard", "capability", "gate")
                             or c[:2] in (("systemctl", "start"), ("systemctl", "stop"))
                             for c in self.w.events))

    def test_idle_without_activation(self):
        self.t.initialize()
        self.assertEqual(self.t.state, "idle")
        self.assert_no_changes()

    def test_wrong_firmware_refused(self):
        self.w.files[self.w.release_dir + "/installed.json"]["compatibility"]["native_variant"] = "1988"
        self.t.initialize()
        self.assertEqual(self.t.state, "unavailable")
        self.assert_no_changes()

    def test_missing_receiver_manifest_refused(self):
        self.w.files[self.w.release_dir + "/installed.json"]["files"] = {}
        self.t.initialize()
        self.assertEqual(self.t.state, "unavailable")
        self.assert_no_changes()

    def test_wrong_profile_refused(self):
        self.w.files[self.w.payload_dir + "/runtime/carplay-receiver-profile.json"]["target"] = "fixture-wrong"
        self.t.initialize()
        self.assertEqual(self.t.state, "unavailable")
        self.assert_no_changes()

    def test_manifest_verification_error_refused(self):
        self.m.e.verify.side_effect = Refused("fixture integrity failure")
        self.t.initialize()
        self.assertEqual(self.t.state, "unavailable")
        self.assert_no_changes()

    def test_existing_install_lock_refused(self):
        self.w.block_lock = True
        self.t.start()
        self.assertEqual(self.t.state, "error")
        self.assert_no_changes()

    def test_start_ready_live_stop(self):
        self.start()
        self.w.guard_status("waiting_stream", 0)
        self.t.tick()
        self.assertEqual(self.t.state, "ready")
        self.assertEqual(self.w.route, NATIVE)
        self.w.guard_status("live", 1)
        self.t.tick()
        self.assertEqual(self.t.state, "live")
        self.t.stop()
        self.assert_restored("idle")
        self.assertTrue(self.w.services[self.m.CP])
        self.assertLess(self.w.events.index(("guard", "stop")),
                        self.w.events.index(("umount", self.m.TARGET)))

    def test_no_live_without_gate_or_route(self):
        self.start()
        self.w.guard_status("live", 1, gate=False)
        self.t.tick()
        self.assertEqual(self.t.state, "starting")
        self.w.guard_status("live", 0)
        self.t.tick()
        self.assertEqual(self.t.state, "starting")

    def test_guard_exit_restores(self):
        self.live()
        self.w.guard_exited = True
        self.t.tick()
        self.assert_restored("error")

    def test_repeated_start_stop_cycles(self):
        for _ in range(3):
            self.live()
            self.t.stop()
            self.assert_restored("idle")

    def test_gate_exception_restores(self):
        self.live()
        self.w.activation.gate_valid = Mock(side_effect=Refused("fixture gate read error"))
        self.t.tick()
        self.assert_restored("error")

    def test_receiver_start_timeout_restores(self):
        self.w.receiver_loads = False
        self.t.start()
        self.assert_restored("error")
        self.assertFalse(self.w.guard_launched)

    def test_foreign_route_refused_before_mount(self):
        self.w.route = PROJECTED
        self.t.start()
        self.assertEqual(self.t.state, "error")
        self.assert_no_changes()
        self.assertEqual(self.w.route, PROJECTED)

    def test_retained_owner_blocks_recovery(self):
        self.live()
        self.w.files[self.m.BASE + "/carplay-receiver-owner.json"] = {}
        self.w.guard_exited = True
        self.t.tick()
        self.assertEqual(self.t.state, "rebootRequired")
        self.assertIn(self.m.RECEIPT, self.w.files)
        self.assertIsNotNone(self.w.mount_source)
        before = list(self.w.events)
        self.t.tick()
        self.assertEqual(self.w.events, before)  # no automatic retry

    def test_guard_timeout_retains_receipt(self):
        self.live()
        self.w.guard_stubborn = True
        with self.assertRaises(Refused):
            self.t.stop()
        self.assertIn(self.m.RECEIPT, self.w.files)
        self.assertIsNotNone(self.w.mount_source)
        self.assertEqual(self.w.events.count(("guard", "stop")), 1)

    def test_route_restore_failure_blocks_recovery(self):
        self.live()
        self.w.route_fails = True
        self.w.guard_exited = True
        self.t.tick()
        self.assertEqual(self.t.state, "rebootRequired")
        self.assertIn(self.m.RECEIPT, self.w.files)
        self.assertIsNotNone(self.w.mount_source)

    def test_aa_pause_and_restore_current_upstream(self):
        # Characterization, not acceptance of preempting an active AA session.
        self.w.services[self.m.AA] = True
        for path in (self.m.BASE + "/cluster-live",
                     self.m.BASE + "/cluster-supervisor.sh",
                     self.w.release_dir + "/cluster/cluster-live-guarded",
                     self.w.release_dir + "/cluster/cluster-supervisor.sh"):
            self.w.files[path] = b"synthetic-matching-guard"
        self.start()
        self.assertFalse(self.w.services[self.m.AA])
        self.t.stop()
        self.assert_restored("idle")
        self.assertTrue(self.w.services[self.m.AA])

    def test_live_status_stale_until_guard_exit_current_upstream(self):
        # Characterization: while the fake guard remains alive, upstream does
        # not demote live upon loss of the gate or confirmed routing.
        self.live()
        self.w.guard_status("waiting_stream", 0, gate=False)
        self.t.tick()
        self.assertEqual(self.t.state, "live")
        self.w.guard_exited = True
        self.t.tick()
        self.assert_restored("error")

    @unittest.expectedFailure
    def test_spec_lost_gate_must_not_stay_live(self):
        self.live()
        self.w.gate = False
        self.t.tick()
        self.assertNotEqual(self.t.state, "live")

    @unittest.expectedFailure
    def test_spec_lost_routing_must_not_stay_live(self):
        self.live()
        self.w.guard_status("waiting_stream", 0)
        self.t.tick()
        self.assertNotEqual(self.t.state, "live")

    @unittest.expectedFailure
    def test_spec_active_aa_must_not_be_preempted(self):
        self.w.services[self.m.AA] = True
        for path in (self.m.BASE + "/cluster-live",
                     self.m.BASE + "/cluster-supervisor.sh",
                     self.w.release_dir + "/cluster/cluster-live-guarded",
                     self.w.release_dir + "/cluster/cluster-supervisor.sh"):
            self.w.files[path] = b"synthetic-matching-guard"
        self.t.start()
        self.assertTrue(self.w.services[self.m.AA])
        self.assertIsNone(self.w.mount_source)


if __name__ == "__main__":
    unittest.main(verbosity=2)
