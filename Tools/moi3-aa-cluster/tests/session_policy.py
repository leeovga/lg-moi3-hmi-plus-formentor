"""Experimental, pure session policy for offline tests only.

This module is deliberately outside the runtime/installer. Its typed inputs
are abstract evidence requirements, NOT field names of the native guard or
receiver. It opens no files, sockets, services, processes or vehicle routes.
The future adapter must derive evidence from verified, exact-firmware sources
and independently enforce ownership, locking, and ordered recovery.
"""
from dataclasses import dataclass
from enum import Enum, auto


class State(Enum):
    IDLE = auto()
    UNAVAILABLE = auto()
    STARTING = auto()
    READY = auto()
    LIVE = auto()
    RESTORING = auto()
    ERROR = auto()
    RECOVERY_REQUIRED = auto()


class Availability(Enum):
    CLEAR = auto()
    BUSY = auto()
    UNKNOWN = auto()


class Receipt(Enum):
    CLEAR = auto()
    RETAINED = auto()
    UNKNOWN = auto()


class Route(Enum):
    NATIVE = auto()      # positively identified factory navigation route
    OWN_SESSION = auto() # positively owned by this session, not just projected
    OTHER = auto()
    UNKNOWN = auto()


class Guard(Enum):
    STARTING = auto()
    WAITING_STREAM = auto()
    LIVE = auto()
    LIVE_IDLE = auto()   # semantics not yet established for the real guard
    RESTORING = auto()
    EXITED = auto()
    ERROR = auto()
    UNKNOWN = auto()


class Command(Enum):
    START_OWN_SESSION = auto()
    REQUEST_ORDERED_RESTORE = auto()


@dataclass(frozen=True)
class Admission:
    profile_verified: bool
    receiver_verified: bool
    route: Route
    aa: Availability
    receipt: Receipt


@dataclass(frozen=True)
class Observation:
    session: int
    sequence: int      # monotonically increasing within this manager/session
    guard: Guard
    route: Route
    gate_verified: bool
    current_video_verified: bool


@dataclass(frozen=True)
class RecoveryEvidence:
    session: int
    guard_stopped: bool
    receiver_released: bool
    native_route_verified: bool
    receipt_clear: bool
    other_provider_unchanged: bool


@dataclass(frozen=True)
class Decision:
    state: State
    session: int | None
    command: Command | None
    reason: str


ACTIVE = (State.STARTING, State.READY, State.LIVE)


class SessionPolicy:
    """One serialized event stream; no actual device actions.

    Tickets are local monotonically increasing session identifiers, not
    persistent boot IDs or native receiver tokens. The adapter must serialize
    events, bind tickets to real ownership, verify evidence freshness, and
    never execute a command belonging to a stale ticket.
    """

    def __init__(self):
        self.state = State.IDLE
        self.session = None
        self._counter = 0
        self._last_sequence = -1
        self._after_restore = State.ERROR

    def _decision(self, reason, command=None):
        return Decision(self.state, self.session, command, reason)

    def _matches(self, session):
        return type(session) is int and self.session is not None and session == self.session

    def request_start(self, evidence: Admission):
        if self.state is State.RECOVERY_REQUIRED:
            return self._decision("recovery-required")
        if self.state in ACTIVE + (State.RESTORING,):
            return self._decision("session-already-owned")
        self.session = None
        if evidence.receipt is Receipt.RETAINED:
            self.state = State.RECOVERY_REQUIRED
            return self._decision("retained-receipt")
        if (evidence.profile_verified is not True or evidence.receiver_verified is not True
                or evidence.receipt is not Receipt.CLEAR):
            self.state = State.UNAVAILABLE
            return self._decision("prerequisites-not-verified")
        if evidence.route is not Route.NATIVE or evidence.aa is not Availability.CLEAR:
            self.state = State.IDLE
            return self._decision("provider-busy-or-unverified")
        self._counter += 1
        self.session = self._counter
        self._last_sequence = -1
        self.state = State.STARTING
        return self._decision("admitted", Command.START_OWN_SESSION)

    def _restore(self, reason, terminal=State.ERROR, owner_already_restoring=False):
        if self.state not in ACTIVE:
            return self._decision("non-active-session")
        self.state = State.RESTORING
        self._after_restore = terminal
        # The adapter must direct this request ONLY to the proven session
        # owner; it never grants permission to manipulate a foreign route.
        command = None if owner_already_restoring else Command.REQUEST_ORDERED_RESTORE
        return self._decision(reason, command)

    def observe(self, evidence: Observation):
        if not self._matches(evidence.session):
            return self._decision("stale-or-foreign-session")
        if self.state not in ACTIVE:
            return self._decision("non-active-session")
        if (type(evidence.sequence) is not int or evidence.sequence < 0
                or evidence.sequence <= self._last_sequence):
            return self._decision("stale-or-invalid-observation")
        self._last_sequence = evidence.sequence
        if evidence.guard is Guard.RESTORING:
            return self._restore("owner-already-restoring", owner_already_restoring=True)
        if evidence.guard in (Guard.EXITED, Guard.ERROR, Guard.UNKNOWN):
            return self._restore("guard-not-confirmed")
        if evidence.route not in (Route.NATIVE, Route.OWN_SESSION):
            return self._restore("route-ownership-not-confirmed")

        live = (evidence.guard is Guard.LIVE
                and evidence.route is Route.OWN_SESSION
                and evidence.gate_verified is True
                and evidence.current_video_verified is True)
        if live:
            self.state = State.LIVE
            return self._decision("live-confirmed")

        # CP-SESS-01/02: any fresh loss of a required Live predicate
        # invalidates Live. Do not retry or silently re-enter Ready.
        if self.state is State.LIVE:
            return self._restore("live-evidence-lost")
        if evidence.route is Route.OWN_SESSION:
            return self._restore("projected-without-live-evidence")
        if evidence.guard is Guard.WAITING_STREAM and evidence.gate_verified is True:
            self.state = State.READY
            return self._decision("ready-with-native-route")
        if evidence.guard is Guard.STARTING and self.state is State.STARTING:
            return self._decision("starting-with-native-route")
        if self.state is State.STARTING and evidence.guard is Guard.WAITING_STREAM:
            # Gate setup may still be in progress. A trusted timeout or
            # explicit failure from the future adapter must end this wait.
            return self._decision("waiting-for-verified-gate")
        return self._restore("inconsistent-or-lost-readiness")

    def request_stop(self, session):
        if not self._matches(session):
            return self._decision("stale-or-foreign-session")
        return self._restore("operator-stop", terminal=State.IDLE)

    def timeout(self, session):
        """Called only for a trusted external timeout, not a local timer."""
        if not self._matches(session):
            return self._decision("stale-or-foreign-session")
        if self.state is State.RESTORING:
            self.state = State.RECOVERY_REQUIRED
            return self._decision("recovery-timeout")
        return self._restore("session-timeout")

    def recovered(self, evidence: RecoveryEvidence):
        if not self._matches(evidence.session):
            return self._decision("stale-or-foreign-session")
        if self.state is not State.RESTORING:
            return self._decision("unexpected-recovery-evidence")
        if not all(value is True for value in (
            evidence.guard_stopped, evidence.receiver_released,
            evidence.native_route_verified, evidence.receipt_clear,
            evidence.other_provider_unchanged,
        )):
            self.state = State.RECOVERY_REQUIRED
            return self._decision("recovery-not-verified")
        self.state = self._after_restore
        self.session = None
        return self._decision("recovery-verified")
