"""Integration simulation using the public receiver control with strict memory doubles.

No real vehicle, receiver assets, socket, shell, decoder, display, or process.
The fixture port is not a native adapter and cannot dispatch to hardware.
"""
from dataclasses import replace
import unittest

from receiver_adapter_model import (
    Preflight, ReceiverAdapterModel, ReceiverLease, ReceiverObservation,
    RecoveryReadback, VideoEvidence, may_dispatch_restore, may_dispatch_start,
)
from session_policy import Availability, Command, Guard, Receipt, State
from surface_policy import Binding, PROJECTED_ROUTE
from test_receiver_contract import ReceiverWorld
from test_surface_policy import BOOT, OTHER, TARGET, snapshot


def preflight(**changes):
    return replace(Preflight(BOOT, True, True, True, Availability.CLEAR,
                             Receipt.CLEAR, snapshot()), **changes)


class FixturePort:
    """Single-use serial fixture bridging abstract orders to the fake receiver."""
    def __init__(self, model):
        self.model = model
        self.world = ReceiverWorld()
        self.lease = None
        self.consumed = set()

    @staticmethod
    def owner(binding):
        return {"pid": 42, "start": "fixture-" + str(binding.session), "boot": binding.boot}

    def start(self, order, fresh):
        if (order in self.consumed or self.lease is not None
                or not self.model.order_is_current(order) or not may_dispatch_start(order, fresh)):
            return False
        self.consumed.add(order)
        self.world.check()
        try:
            self.world.enable(self.owner(order.binding))
        except (RuntimeError, ValueError, FileNotFoundError):
            return False
        self.lease = order.binding
        return True

    def restore(self, order, boot=BOOT, verified=True, ownership_verified=True):
        record = self.world.records.get(self.world.receipt, {})
        owner = self.lease if self.lease and record.get("owner") == self.owner(self.lease) else None
        lease = ReceiverLease(boot, verified, owner, ownership_verified)
        if (order in self.consumed or not self.model.order_is_current(order)
                or not may_dispatch_restore(order, lease)):
            return False
        self.consumed.add(order)
        try:
            result = self.world.disable(self.owner(order.binding))
        except (RuntimeError, ValueError, FileNotFoundError):
            return False
        if result.get("owned_gate") is not True:
            return False
        self.lease = None
        return True

    def readback(self, binding, **changes):
        return replace(RecoveryReadback(
            binding, BOOT, True, snapshot(), True, not self.world.enabled,
            self.world.receipt not in self.world.records, True, True), **changes)


class AdapterTests(unittest.TestCase):
    def setUp(self):
        self.model = ReceiverAdapterModel()
        self.port = FixturePort(self.model)

    def start(self):
        d = self.model.start(preflight())
        self.assertIs(d.state, State.STARTING)
        self.assertIs(d.order.command, Command.START_OWN_SESSION)
        self.assertTrue(self.port.start(d.order, preflight()))
        self.assertTrue(self.port.world.enabled)
        return d.binding

    def observation(self, binding, seq=1, **changes):
        video = VideoEvidence(binding, 1, True, True, True, True)
        return replace(ReceiverObservation(
            binding, BOOT, True, seq, Guard.LIVE,
            snapshot(PROJECTED_ROUTE, owner=binding), True, 1, video), **changes)

    def ready(self, binding, seq=1):
        d = self.model.observe(self.observation(binding, seq, guard=Guard.WAITING_STREAM,
                                               surface=snapshot(owner=binding), video=None))
        self.assertIs(d.state, State.READY)
        return d

    def live(self, binding, seq=2):
        d = self.model.observe(self.observation(binding, seq))
        self.assertIs(d.state, State.LIVE)
        self.assertIsNone(d.order)
        return d

    def assert_restore(self, d, binding):
        self.assertIs(d.state, State.RESTORING)
        self.assertEqual(d.order.binding, binding)
        self.assertIs(d.order.command, Command.REQUEST_ORDERED_RESTORE)

    def finish(self, d, terminal=State.ERROR):
        self.assertTrue(self.port.restore(d.order))
        result = self.model.recovered(self.port.readback(d.order.binding))
        self.assertIs(result.state, terminal)
        self.assertIsNone(result.binding)
        self.assertFalse(self.port.world.enabled)
        self.assertFalse(self.port.world.records)

    def test_clean_cycle_ready_live_user_stop(self):
        b = self.start()
        self.ready(b)
        self.live(b)
        d = self.model.stop(b)
        self.assert_restore(d, b)
        self.finish(d, State.IDLE)
        self.assertEqual(self.port.world.calls.count("gate:on"), 1)
        self.assertEqual(self.port.world.calls.count("gate:off"), 1)

    def test_admission_blocks_unavailable_or_foreign(self):
        for change in ({"boot_verified": False}, {"profile_verified": False},
                       {"receiver_assets_verified": False}, {"aa": Availability.BUSY},
                       {"aa": Availability.UNKNOWN}, {"receipt": Receipt.RETAINED},
                       {"receipt": Receipt.UNKNOWN}, {"surface": snapshot(verified=False)},
                       {"surface": snapshot(PROJECTED_ROUTE)}):
            with self.subTest(change=change):
                m = ReceiverAdapterModel()
                self.assertIsNone(m.start(preflight(**change)).order)
                self.assertNotIn(m.state, (State.STARTING, State.READY, State.LIVE))

    def test_start_rechecks_fresh_evidence_and_is_single_use(self):
        d = self.model.start(preflight())
        for change in ({"boot": "new-boot"}, {"boot_verified": False},
                       {"profile_verified": False}, {"receiver_assets_verified": False},
                       {"aa": Availability.BUSY}, {"aa": Availability.UNKNOWN},
                       {"receipt": Receipt.RETAINED}, {"receipt": Receipt.UNKNOWN},
                       {"surface": snapshot(uid=OTHER)}, {"surface": snapshot(verified=False)}):
            with self.subTest(change=change):
                self.assertFalse(self.port.start(d.order, preflight(**change)))
                self.assertEqual(self.port.world.calls, [])
        self.assertTrue(self.port.start(d.order, preflight()))
        self.assertFalse(self.port.start(d.order, preflight()))
        self.assertEqual(self.port.world.calls.count("gate:on"), 1)

    def test_rejected_start_can_end_without_receiver_mutation(self):
        d = self.model.start(preflight())
        self.assertFalse(self.port.start(d.order, preflight(aa=Availability.BUSY)))
        stop = self.model.disconnected(d.binding)
        self.assert_restore(stop, d.binding)
        self.assertFalse(self.port.restore(stop.order))
        self.assertIs(self.model.recovered(self.port.readback(d.binding)).state, State.ERROR)
        self.assertEqual(self.port.world.calls, [])

    def test_abandoned_start_order_never_dispatches_after_reconnect(self):
        old = self.model.start(preflight())
        self.model.disconnected(old.binding)
        self.assertIs(self.model.recovered(self.port.readback(old.binding)).state, State.ERROR)
        new = self.model.start(preflight())
        self.assertFalse(self.port.start(old.order, preflight()))
        self.assertEqual(self.port.world.calls, [])
        self.assertTrue(self.port.start(new.order, preflight()))

    def test_pending_restore_cannot_dispatch_after_recovery_timeout(self):
        b = self.start()
        d = self.model.stop(b)
        self.assertIs(self.model.timeout(b).state, State.RECOVERY_REQUIRED)
        self.assertFalse(self.port.restore(d.order))
        self.assertNotIn("gate:off", self.port.world.calls)

    def test_enable_failure_with_retained_receipt_blocks_recovery(self):
        d = self.model.start(preflight())
        self.port.world.enable_error = self.port.world.disable_error = True
        self.assertFalse(self.port.start(d.order, preflight()))
        self.assertIn(self.port.world.receipt, self.port.world.records)
        stop = self.model.disconnected(d.binding)
        self.assertFalse(self.port.restore(stop.order))
        self.assertIs(self.model.recovered(self.port.readback(d.binding)).state,
                      State.RECOVERY_REQUIRED)
        self.assertIsNone(self.model.start(preflight()).order)

    def test_duplicate_start_does_not_replace_active_binding(self):
        b = self.start()
        self.assertIsNone(self.model.start(preflight()).order)
        self.assertEqual(self.model.binding, b)
        self.ready(b)
        self.live(b)
        self.assertIsNone(self.model.start(preflight()).order)
        self.assertEqual(self.model.binding, b)

    def test_owner_completed_restore_with_independent_readback(self):
        b = self.start()
        d = self.model.observe(self.observation(b, guard=Guard.RESTORING))
        self.assertIs(d.state, State.RESTORING)
        self.assertIsNone(d.order)
        # Simulate the original owner closing its own lease. No extra order.
        self.assertTrue(self.port.world.disable(self.port.owner(b))["owned_gate"])
        self.port.lease = None
        self.assertIs(self.model.recovered(self.port.readback(b)).state, State.ERROR)
        self.assertEqual(self.port.world.calls.count("gate:off"), 1)

    def test_disconnect_in_each_active_phase(self):
        for phase in ("starting", "ready", "live"):
            with self.subTest(phase=phase):
                self.setUp()
                b = self.start()
                if phase != "starting":
                    self.ready(b)
                if phase == "live":
                    self.live(b)
                d = self.model.disconnected(b)
                self.assert_restore(d, b)
                self.assertIsNone(self.model.disconnected(b).order)
                self.assertIsNone(self.model.stop(b).order)
                self.finish(d)
                self.assertEqual(self.port.world.calls.count("gate:off"), 1)

    def test_gate_loss_with_guard_alive(self):
        b = self.start()
        self.live(b)
        d = self.model.observe(self.observation(b, 3, gate_verified=False))
        self.assert_restore(d, b)
        self.finish(d)

    def test_missing_or_changed_surface_after_live(self):
        for s in (snapshot(), snapshot(uid=OTHER), snapshot(PROJECTED_ROUTE, verified=False),
                  snapshot(PROJECTED_ROUTE, owner=Binding(9, BOOT, TARGET))):
            with self.subTest(s=s):
                self.setUp()
                b = self.start()
                self.live(b)
                d = self.model.observe(self.observation(b, 3, surface=s))
                self.assert_restore(d, b)
                self.finish(d)

    def test_video_metadata_is_not_presentation(self):
        for change in ({"configured": False}, {"initial_idr_seen": False},
                       {"frame_presented": False}, {"freshness_verified": False},
                       {"generation": 2}, {"binding": Binding(9, BOOT, TARGET)}):
            with self.subTest(change=change):
                self.setUp()
                b = self.start()
                self.ready(b)
                obs = self.observation(b, 2)
                d = self.model.observe(replace(obs, video=replace(obs.video, **change)))
                self.assert_restore(d, b)
                self.finish(d)

    def test_missing_video_never_declares_live(self):
        b = self.start()
        self.ready(b)
        self.assert_restore(self.model.observe(self.observation(b, 2, video=None)), b)

    def test_generation_changes_require_fresh_frame(self):
        b = self.start()
        self.live(b)
        v2 = replace(self.observation(b).video, generation=2)
        self.assertIs(self.model.observe(self.observation(b, 3, active_generation=2, video=v2)).state,
                      State.LIVE)
        self.assert_restore(self.model.observe(self.observation(b, 4, active_generation=3, video=v2)), b)

    def test_generation_regression_even_with_valid_frame(self):
        b = self.start()
        obs = self.observation(b, 1)
        self.assertIs(self.model.observe(replace(obs, active_generation=2,
                                                video=replace(obs.video, generation=2))).state, State.LIVE)
        self.assert_restore(self.model.observe(self.observation(b, 2)), b)

    def test_invalid_generation(self):
        for gen in (None, 0, -1, True, "1"):
            with self.subTest(gen=gen):
                self.setUp()
                b = self.start()
                self.assert_restore(self.model.observe(self.observation(b, active_generation=gen)), b)

    def test_stale_sequence_cannot_promote_or_demote(self):
        b = self.start()
        self.ready(b, 5)
        self.assertIs(self.model.observe(self.observation(b, 4)).state, State.READY)
        self.live(b, 6)
        for seq in (5, 6, True, -1):
            d = self.model.observe(self.observation(b, seq, gate_verified=False, observed_boot="other"))
            self.assertIs(d.state, State.LIVE)
            self.assertIsNone(d.order)

    def test_fresh_boot_mismatch_blocks_without_order(self):
        for change in ({"observed_boot": "new-boot"}, {"boot_verified": False}):
            with self.subTest(change=change):
                self.setUp()
                b = self.start()
                self.live(b)
                d = self.model.observe(self.observation(b, 3, **change))
                self.assertIs(d.state, State.RECOVERY_REQUIRED)
                self.assertIsNone(d.order)
                self.assertIsNone(self.model.start(preflight()).order)
                self.assertNotIn("gate:off", self.port.world.calls)

    def test_restore_order_rechecks_identity_and_is_single_use(self):
        b = self.start()
        d = self.model.stop(b)
        for kwargs in ({"boot": "new-boot"}, {"verified": False}, {"ownership_verified": False}):
            self.assertFalse(self.port.restore(d.order, **kwargs))
            self.assertNotIn("gate:off", self.port.world.calls)
        self.finish(d, State.IDLE)
        self.assertFalse(self.port.restore(d.order))
        self.assertEqual(self.port.world.calls.count("gate:off"), 1)

    def test_foreign_receipt_not_released(self):
        b = self.start()
        d = self.model.disconnected(b)
        self.port.world.records[self.port.world.receipt]["owner"] = {"pid": 99}
        self.assertFalse(self.port.restore(d.order))
        self.assertNotIn("gate:off", self.port.world.calls)
        self.assertIs(self.model.recovered(self.port.readback(b)).state, State.RECOVERY_REQUIRED)

    def test_changed_gate_or_disable_failure_retains_receipt(self):
        for attr, value in (("gate_identity", (17, 101)), ("disable_error", True)):
            with self.subTest(attr=attr):
                self.setUp()
                b = self.start()
                d = self.model.disconnected(b)
                setattr(self.port.world, attr, value)
                self.assertFalse(self.port.restore(d.order))
                self.assertIn(self.port.world.receipt, self.port.world.records)
                self.assertIs(self.model.recovered(self.port.readback(b)).state, State.RECOVERY_REQUIRED)
                self.assertIsNone(self.model.start(preflight()).order)

    def test_guard_exit_and_errors(self):
        for guard in (Guard.EXITED, Guard.UNKNOWN, Guard.ERROR, Guard.LIVE_IDLE):
            with self.subTest(guard=guard):
                self.setUp()
                b = self.start()
                self.live(b)
                d = self.model.observe(self.observation(b, 3, guard=guard))
                self.assert_restore(d, b)
                self.finish(d)

    def test_owner_already_restoring_does_not_repeat_command(self):
        b = self.start()
        d = self.model.observe(self.observation(b, guard=Guard.RESTORING))
        self.assertIs(d.state, State.RESTORING)
        self.assertIsNone(d.order)
        self.assertIsNone(self.model.disconnected(b).order)
        self.assertIs(self.model.timeout(b).state, State.RECOVERY_REQUIRED)

    def test_recovery_requires_all_readbacks_including_exact_surface(self):
        for change in ({"guard_stopped": False}, {"receiver_released": False},
                       {"receipt_clear": False}, {"other_provider_unchanged": False},
                       {"after_restore_verified": False},
                       {"surface": snapshot(uid=OTHER)}, {"surface": snapshot(verified=False)},
                       {"surface": snapshot(PROJECTED_ROUTE)}, {"observed_boot": "new-boot"},
                       {"boot_verified": False}):
            with self.subTest(change=change):
                self.setUp()
                b = self.start()
                d = self.model.stop(b)
                self.assertTrue(self.port.restore(d.order))
                self.assertIs(self.model.recovered(self.port.readback(b, **change)).state,
                              State.RECOVERY_REQUIRED)
                self.assertIsNone(self.model.start(preflight()).order)

    def test_own_lease_on_native_surface_is_not_recovery(self):
        b = self.start()
        d = self.model.stop(b)
        self.assertTrue(self.port.restore(d.order))
        self.assertIs(self.model.recovered(self.port.readback(b, surface=snapshot(owner=b))).state,
                      State.RECOVERY_REQUIRED)

    def test_timeouts_and_no_automatic_retry(self):
        b = self.start()
        d = self.model.timeout(b)
        self.assert_restore(d, b)
        self.assertIs(self.model.timeout(b).state, State.RECOVERY_REQUIRED)
        self.assertIsNone(self.model.recovered(self.port.readback(b)).order)
        self.assertIsNone(self.model.start(preflight()).order)

    def test_boot_change_while_restoring_blocks(self):
        b = self.start()
        self.model.stop(b)
        self.assertIs(self.model.observe(self.observation(b, observed_boot="new-boot")).state,
                      State.RECOVERY_REQUIRED)

    def test_late_events_after_reconnect_cannot_affect_next_session(self):
        old = self.start()
        d = self.model.disconnected(old)
        self.finish(d)
        new = self.start()
        self.assertNotEqual(old, new)
        self.ready(new)
        for event in (lambda: self.model.disconnected(old), lambda: self.model.stop(old),
                      lambda: self.model.timeout(old), lambda: self.model.observe(self.observation(old, 99)),
                      lambda: self.model.recovered(self.port.readback(old))):
            self.assertIs(event().state, State.READY)
        self.assertFalse(self.port.restore(d.order))
        self.live(new)

    def test_repeated_reconnects_no_leak_in_fixture(self):
        for _ in range(20):
            b = self.start()
            self.ready(b)
            self.live(b)
            self.finish(self.model.disconnected(b))
        self.assertEqual(self.port.world.calls.count("gate:on"), 20)
        self.assertEqual(self.port.world.calls.count("gate:off"), 20)


if __name__ == "__main__":
    unittest.main(verbosity=2)
