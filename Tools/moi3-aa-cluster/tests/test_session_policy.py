"""Acceptance and contract tests for the isolated session model.

    python3 -m unittest discover -s Tools/moi3-aa-cluster/tests -p 'test_session_policy.py' -v
"""
from dataclasses import replace
from itertools import product
import unittest

from session_policy import (
    Admission, Availability, Command, Guard, Observation, Receipt,
    RecoveryEvidence, Route, SessionPolicy, State,
)


ADMIT = Admission(True, True, Route.NATIVE, Availability.CLEAR, Receipt.CLEAR)


def good_recovery(session):
    return RecoveryEvidence(session, True, True, True, True, True)


class FakeReceiverPort:
    """Records abstract commands only; no real receiver or system calls."""

    def __init__(self):
        self.commands = []

    def accept(self, decision):
        if decision.command is not None:
            self.commands.append((decision.session, decision.command))
        return decision


class SessionPolicyTests(unittest.TestCase):
    def setUp(self):
        self.policy = SessionPolicy()
        self.port = FakeReceiverPort()

    def start(self):
        result = self.port.accept(self.policy.request_start(ADMIT))
        self.assertEqual(result.state, State.STARTING)
        self.assertIs(result.command, Command.START_OWN_SESSION)
        self.assertIsNotNone(result.session)
        return result.session

    def observe(self, session, seq, guard, route, gate=True, video=False):
        return self.port.accept(self.policy.observe(
            Observation(session, seq, guard, route, gate, video)
        ))

    def live(self):
        session = self.start()
        self.assertEqual(self.observe(session, 1, Guard.WAITING_STREAM, Route.NATIVE).state,
                         State.READY)
        self.assertEqual(self.observe(session, 2, Guard.LIVE, Route.OWN_SESSION, video=True).state,
                         State.LIVE)
        return session

    def assert_restore_once(self, session):
        self.assertEqual(self.port.commands, [
            (session, Command.START_OWN_SESSION), (session, Command.REQUEST_ORDERED_RESTORE)
        ])

    def test_initial_state_does_not_activate(self):
        self.assertEqual(self.policy.state, State.IDLE)
        self.assertIsNone(self.policy.session)
        self.assertEqual(self.port.commands, [])

    def test_explicit_start_issues_only_one_command(self):
        session = self.start()
        self.assertEqual(self.port.commands, [(session, Command.START_OWN_SESSION)])
        self.assertEqual(self.policy.state, State.STARTING)

    def test_cp_sess_03_active_aa_never_preempted(self):
        result = self.port.accept(self.policy.request_start(replace(ADMIT, aa=Availability.BUSY)))
        self.assertEqual(result.state, State.IDLE)
        self.assertIsNone(result.session)
        self.assertEqual(self.port.commands, [])

    def test_admission_fail_closed_exhaustive(self):
        # 2x2x4x3x3 = 144 distinct admission evidence combinations.
        for profile, receiver, route, aa, receipt in product(
            (False, True), (False, True), Route, Availability, Receipt
        ):
            with self.subTest(profile=profile, receiver=receiver, route=route, aa=aa, receipt=receipt):
                policy = SessionPolicy()
                decision = policy.request_start(Admission(profile, receiver, route, aa, receipt))
                allowed = profile and receiver and route is Route.NATIVE and aa is Availability.CLEAR and receipt is Receipt.CLEAR
                self.assertEqual(decision.command is Command.START_OWN_SESSION, allowed)
                self.assertEqual(decision.state is State.STARTING, allowed)
                if receipt is Receipt.RETAINED:
                    self.assertEqual(decision.state, State.RECOVERY_REQUIRED)

    def test_retained_receipt_blocks_even_later_positive_admission(self):
        self.policy.request_start(replace(ADMIT, receipt=Receipt.RETAINED))
        result = self.port.accept(self.policy.request_start(ADMIT))
        self.assertEqual(result.state, State.RECOVERY_REQUIRED)
        self.assertEqual(self.port.commands, [])

    def test_rejected_then_fresh_valid_admission(self):
        self.policy.request_start(replace(ADMIT, profile_verified=False))
        self.assertEqual(self.policy.state, State.UNAVAILABLE)
        self.start()

    def test_ready_requires_native_route_and_verified_gate(self):
        session = self.start()
        self.assertEqual(self.observe(session, 0, Guard.STARTING, Route.NATIVE, False).state,
                         State.STARTING)
        self.assertEqual(self.observe(session, 1, Guard.WAITING_STREAM, Route.NATIVE, False).state,
                         State.STARTING)
        self.assertEqual(self.observe(session, 2, Guard.WAITING_STREAM, Route.NATIVE).state,
                         State.READY)
        self.assertEqual(len(self.port.commands), 1)

    def test_live_evidence_exhaustive(self):
        # 8x4x2x2 = 128 possible snapshots from Starting.
        for guard, route, gate, video in product(Guard, Route, (False, True), (False, True)):
            with self.subTest(guard=guard, route=route, gate=gate, video=video):
                policy = SessionPolicy()
                session = policy.request_start(ADMIT).session
                decision = policy.observe(Observation(session, 0, guard, route, gate, video))
                live = guard is Guard.LIVE and route is Route.OWN_SESSION and gate and video
                self.assertEqual(decision.state is State.LIVE, live)
                if route is Route.OWN_SESSION and not live and guard is not Guard.RESTORING:
                    self.assertEqual(decision.state, State.RESTORING)

    def test_live_loss_exhaustive(self):
        for guard, route, gate, video in product(Guard, Route, (False, True), (False, True)):
            with self.subTest(guard=guard, route=route, gate=gate, video=video):
                policy = SessionPolicy()
                session = policy.request_start(ADMIT).session
                policy.observe(Observation(session, 0, Guard.LIVE, Route.OWN_SESSION, True, True))
                decision = policy.observe(Observation(session, 1, guard, route, gate, video))
                live = guard is Guard.LIVE and route is Route.OWN_SESSION and gate and video
                self.assertEqual(decision.state, State.LIVE if live else State.RESTORING)
                if live or guard is Guard.RESTORING:
                    self.assertIsNone(decision.command)
                else:
                    self.assertIs(decision.command, Command.REQUEST_ORDERED_RESTORE)

    def test_recovery_proof_exhaustive(self):
        # 32 possible success/absence combinations: exactly one is accepted.
        for proofs in product((False, True), repeat=5):
            with self.subTest(proofs=proofs):
                policy = SessionPolicy()
                session = policy.request_start(ADMIT).session
                policy.request_stop(session)
                decision = policy.recovered(RecoveryEvidence(session, *proofs))
                self.assertEqual(decision.state, State.IDLE if all(proofs) else State.RECOVERY_REQUIRED)

    def test_cp_sess_01_gate_loss_demotes_live(self):
        session = self.live()
        result = self.observe(session, 3, Guard.LIVE, Route.OWN_SESSION, False, True)
        self.assertEqual(result.state, State.RESTORING)
        self.assert_restore_once(session)

    def test_cp_sess_02_routing_loss_demotes_live(self):
        session = self.live()
        result = self.observe(session, 3, Guard.WAITING_STREAM, Route.NATIVE)
        self.assertEqual(result.state, State.RESTORING)
        self.assert_restore_once(session)

    def test_video_loss_demotes_live(self):
        session = self.live()
        result = self.observe(session, 3, Guard.LIVE, Route.OWN_SESSION, True, False)
        self.assertEqual(result.state, State.RESTORING)
        self.assert_restore_once(session)

    def test_live_idle_is_not_treated_as_verified_live(self):
        session = self.live()
        self.assertEqual(self.observe(session, 3, Guard.LIVE_IDLE, Route.OWN_SESSION, True, True).state,
                         State.RESTORING)
        self.assert_restore_once(session)

    def test_unknown_ownership_requests_own_ordered_restore(self):
        session = self.live()
        self.assertEqual(self.observe(session, 3, Guard.LIVE, Route.OTHER, True, True).state,
                         State.RESTORING)
        self.assert_restore_once(session)

    def test_adapter_already_restoring_no_duplicate_command(self):
        session = self.live()
        result = self.observe(session, 3, Guard.RESTORING, Route.UNKNOWN, False)
        self.assertEqual(result.state, State.RESTORING)
        self.assertIsNone(result.command)
        self.port.accept(self.policy.request_stop(session))
        self.assertEqual(self.port.commands, [(session, Command.START_OWN_SESSION)])
        self.assertEqual(self.policy.recovered(good_recovery(session)).state, State.ERROR)

    def test_duplicate_start_preserves_existing_session(self):
        session = self.live()
        decision = self.port.accept(self.policy.request_start(ADMIT))
        self.assertEqual(decision.state, State.LIVE)
        self.assertEqual(decision.session, session)
        self.assertEqual(len(self.port.commands), 1)

    def test_duplicate_stop_and_ticks_do_not_duplicate_recovery(self):
        session = self.live()
        self.port.accept(self.policy.request_stop(session))
        self.port.accept(self.policy.request_stop(session))
        self.observe(session, 3, Guard.EXITED, Route.NATIVE)
        self.observe(session, 4, Guard.LIVE, Route.OWN_SESSION, True, True)
        self.assertEqual(self.policy.state, State.RESTORING)
        self.assert_restore_once(session)

    def test_guard_exit_requests_ordered_recovery(self):
        session = self.live()
        self.assertEqual(self.observe(session, 3, Guard.EXITED, Route.UNKNOWN, False).state,
                         State.RESTORING)
        self.assert_restore_once(session)

    def test_gate_loss_while_ready(self):
        session = self.start()
        self.observe(session, 1, Guard.WAITING_STREAM, Route.NATIVE)
        self.assertEqual(self.observe(session, 2, Guard.WAITING_STREAM, Route.NATIVE, False).state,
                         State.RESTORING)
        self.assert_restore_once(session)

    def test_operator_stop_verified_recovery_returns_idle(self):
        session = self.live()
        self.port.accept(self.policy.request_stop(session))
        result = self.policy.recovered(good_recovery(session))
        self.assertEqual(result.state, State.IDLE)
        self.assertIsNone(result.session)
        self.assert_restore_once(session)

    def test_fault_verified_recovery_returns_error_no_auto_restart(self):
        session = self.live()
        self.observe(session, 3, Guard.ERROR, Route.UNKNOWN, False)
        result = self.policy.recovered(good_recovery(session))
        self.assertEqual(result.state, State.ERROR)
        self.assertIsNone(result.session)
        self.assert_restore_once(session)

    def test_each_missing_recovery_proof_blocks_restart(self):
        fields = ("guard_stopped", "receiver_released", "native_route_verified",
                  "receipt_clear", "other_provider_unchanged")
        for field in fields:
            with self.subTest(field=field):
                policy = SessionPolicy()
                session = policy.request_start(ADMIT).session
                policy.request_stop(session)
                result = policy.recovered(replace(good_recovery(session), **{field: False}))
                self.assertEqual(result.state, State.RECOVERY_REQUIRED)
                self.assertEqual(result.session, session)
                self.assertIsNone(policy.request_start(ADMIT).command)
                self.assertIsNone(policy.recovered(good_recovery(session)).command)
                self.assertEqual(policy.state, State.RECOVERY_REQUIRED)

    def test_recovery_timeout_blocks_no_repeat_restore(self):
        session = self.live()
        self.port.accept(self.policy.request_stop(session))
        self.port.accept(self.policy.timeout(session))
        self.assertEqual(self.policy.state, State.RECOVERY_REQUIRED)
        self.assertIsNone(self.policy.request_start(ADMIT).command)
        self.assert_restore_once(session)

    def test_startup_timeout_requests_restore(self):
        session = self.start()
        self.port.accept(self.policy.timeout(session))
        self.assertEqual(self.policy.state, State.RESTORING)
        self.assert_restore_once(session)

    def test_stale_sequence_cannot_promote_or_demote(self):
        session = self.live()
        self.observe(session, 2, Guard.EXITED, Route.UNKNOWN, False)
        self.observe(session, 1, Guard.ERROR, Route.UNKNOWN, False)
        self.observe(session, -1, Guard.ERROR, Route.UNKNOWN, False)
        self.assertEqual(self.policy.state, State.LIVE)
        self.assertEqual(len(self.port.commands), 1)

    def test_reconnect_rejects_all_late_events_from_old_session(self):
        first = self.live()
        self.port.accept(self.policy.request_stop(first))
        self.policy.recovered(good_recovery(first))
        second = self.start()
        self.assertGreater(second, first)
        self.observe(first, 9, Guard.LIVE, Route.OWN_SESSION, True, True)
        self.port.accept(self.policy.request_stop(first))
        self.port.accept(self.policy.timeout(first))
        self.policy.recovered(good_recovery(first))
        self.assertEqual(self.policy.state, State.STARTING)
        self.assertEqual(self.policy.session, second)
        self.assertEqual(self.port.commands, [
            (first, Command.START_OWN_SESSION), (first, Command.REQUEST_ORDERED_RESTORE),
            (second, Command.START_OWN_SESSION),
        ])

    def test_unexpected_recovery_evidence_does_not_clear_active_session(self):
        session = self.live()
        self.assertEqual(self.policy.recovered(good_recovery(session)).state, State.LIVE)
        self.assertEqual(self.policy.session, session)

    def test_stop_with_no_session_is_noop(self):
        self.port.accept(self.policy.request_stop(None))
        self.port.accept(self.policy.timeout(1))
        self.assertEqual(self.policy.state, State.IDLE)
        self.assertEqual(self.port.commands, [])

    def test_repeated_sessions_and_fault_recovery_never_auto_start(self):
        for index in range(1, 21):
            session = self.live()
            self.assertEqual(session, index)
            self.port.accept(self.policy.request_stop(session))
            self.policy.recovered(good_recovery(session))
            self.assertEqual(self.policy.state, State.IDLE)
        starts = [c for c in self.port.commands if c[1] is Command.START_OWN_SESSION]
        restores = [c for c in self.port.commands if c[1] is Command.REQUEST_ORDERED_RESTORE]
        self.assertEqual(len(starts), 20)
        self.assertEqual(len(restores), 20)


if __name__ == "__main__":
    unittest.main(verbosity=2)
