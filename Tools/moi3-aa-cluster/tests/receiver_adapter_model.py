"""Serializable, isolated adapter contract between the session model and receiver.

No files, processes, sockets, real clock, firmware or system calls. Every
input is an abstract verified-evidence requirement for a future adapter,
NOT a claimed field of the native guard. Orders are scoped to a binding and
must be revalidated under the native owner's lock before any execution.
"""
from dataclasses import dataclass

from session_policy import (
    ACTIVE, Admission, Availability, Command, Guard, Observation, Receipt,
    RecoveryEvidence, Route, SessionPolicy, State,
)
from surface_policy import Binding, SurfaceSnapshot, inspect_surface, valid_binding


@dataclass(frozen=True)
class Preflight:
    boot: str
    boot_verified: bool
    profile_verified: bool
    receiver_assets_verified: bool
    aa: Availability
    receipt: Receipt
    surface: SurfaceSnapshot


@dataclass(frozen=True)
class VideoEvidence:
    binding: Binding
    generation: int
    configured: bool
    initial_idr_seen: bool
    frame_presented: bool
    freshness_verified: bool


@dataclass(frozen=True)
class ReceiverObservation:
    binding: Binding
    observed_boot: str
    boot_verified: bool
    sequence: int
    guard: Guard
    surface: SurfaceSnapshot
    gate_verified: bool
    active_generation: int | None
    video: VideoEvidence | None


@dataclass(frozen=True)
class RecoveryReadback:
    binding: Binding
    observed_boot: str
    boot_verified: bool
    surface: SurfaceSnapshot
    guard_stopped: bool
    receiver_released: bool
    receipt_clear: bool
    other_provider_unchanged: bool
    after_restore_verified: bool


@dataclass(frozen=True)
class Order:
    command: Command
    binding: Binding


@dataclass(frozen=True)
class ReceiverLease:
    observed_boot: str
    boot_verified: bool
    owner: Binding | None
    ownership_verified: bool


@dataclass(frozen=True)
class AdapterDecision:
    state: State
    binding: Binding | None
    order: Order | None
    reason: str


def admission_evidence(preflight: Preflight):
    surface = inspect_surface(preflight.surface)
    boot_ok = (preflight.boot_verified is True and isinstance(preflight.boot, str)
               and bool(preflight.boot.strip()))
    evidence = Admission(preflight.profile_verified is True and boot_ok,
                         preflight.receiver_assets_verified is True,
                         surface.route, preflight.aa, preflight.receipt)
    return evidence, surface


def may_dispatch_start(order: Order, fresh: Preflight):
    """Pure precondition for a start, to be called under the real owner lock.

    An adapter must ALSO enforce its own single-use order/ownership contract;
    calling this predicate does not perform that lock or activate anything.
    """
    if order.command is not Command.START_OWN_SESSION or not valid_binding(order.binding):
        return False
    a, surface = admission_evidence(fresh)
    return (a.profile_verified is True and a.receiver_verified is True
            and a.route is Route.NATIVE and a.aa is Availability.CLEAR
            and a.receipt is Receipt.CLEAR
            and fresh.boot == order.binding.boot
            and surface.surface_uuid == order.binding.surface_uuid)


def may_dispatch_restore(order: Order, lease: ReceiverLease):
    """Check receipt ownership, not surface name; no operation on foreign leases."""
    return (order.command is Command.REQUEST_ORDERED_RESTORE
            and valid_binding(order.binding) and lease.boot_verified is True
            and lease.observed_boot == order.binding.boot
            and lease.ownership_verified is True and valid_binding(lease.owner)
            and lease.owner == order.binding)


class _IntegrationPolicy(SessionPolicy):
    def binding_lost(self, session, reason):
        # A boot discontinuity invalidates the old ownership identity;
        # do not emit a restore order targeting a stale boot.
        if self._matches(session) and self.state in ACTIVE + (State.RESTORING,):
            self.state = State.RECOVERY_REQUIRED
            return self._decision(reason)
        return self._decision("non-active-or-stale-binding")

    def confirmed_disconnect(self, session):
        if not self._matches(session):
            return self._decision("stale-or-foreign-session")
        return self._restore("receiver-disconnected")


class ReceiverAdapterModel:
    """One serialized event stream. No native adapter is implemented here."""

    def __init__(self):
        self._policy = _IntegrationPolicy()
        self.binding = None
        self._sequence = -1
        self._highest_generation = 0

    @property
    def state(self):
        return self._policy.state

    def _no_order(self, reason):
        return AdapterDecision(self.state, self.binding, None, reason)

    def _convert(self, decision):
        binding = self.binding
        if decision.command is not None:
            assert valid_binding(binding)
        order = Order(decision.command, binding) if decision.command is not None else None
        if decision.session is None:
            self.binding = None
        return AdapterDecision(decision.state, self.binding, order, decision.reason)

    def order_is_current(self, order: Order):
        """Check lifecycle in addition to fresh native ownership evidence.

        This is a serial, in-memory check, not an atomic native dispatch.
        The real adapter must serialize this with execution and use a
        manager-incarnation identity that cannot repeat across restarts.
        """
        if not self._same_binding(order.binding):
            return False
        return ((order.command is Command.START_OWN_SESSION and self.state is State.STARTING)
                or (order.command is Command.REQUEST_ORDERED_RESTORE
                    and self.state is State.RESTORING))

    def start(self, preflight: Preflight):
        evidence, surface = admission_evidence(preflight)
        d = self._policy.request_start(evidence)
        if d.command is Command.START_OWN_SESSION:
            # Positive admission guarantees a verified canonical surface.
            assert d.session is not None and surface.surface_uuid is not None
            self.binding = Binding(d.session, preflight.boot, surface.surface_uuid)
            self._sequence = -1
            self._highest_generation = 0
        return self._convert(d)

    def _same_binding(self, binding):
        return self.binding is not None and valid_binding(binding) and binding == self.binding

    def _boot_matches(self, observed, verified):
        return verified is True and isinstance(observed, str) and observed == self.binding.boot

    def observe(self, sample: ReceiverObservation):
        if not self._same_binding(sample.binding):
            return self._no_order("stale-or-foreign-binding")
        if self.state not in ACTIVE + (State.RESTORING,):
            return self._no_order("non-active-binding")
        if type(sample.sequence) is not int or sample.sequence < 0 or sample.sequence <= self._sequence:
            return self._no_order("stale-or-invalid-observation")
        self._sequence = sample.sequence
        if not self._boot_matches(sample.observed_boot, sample.boot_verified):
            return self._convert(self._policy.binding_lost(sample.binding.session, "boot-not-verified"))
        if self.state is State.RESTORING:
            return self._no_order("restoration-in-progress")
        route = inspect_surface(sample.surface, self.binding).route
        gen = sample.active_generation
        if type(gen) is int and gen > 0 and gen >= self._highest_generation:
            self._highest_generation = gen
            v = sample.video
            video_ok = (v is not None and valid_binding(v.binding) and v.binding == self.binding
                        and type(v.generation) is int and v.generation == gen
                        and v.configured is True and v.initial_idr_seen is True
                        and v.frame_presented is True and v.freshness_verified is True)
        else:
            video_ok = False
        return self._convert(self._policy.observe(Observation(
            self.binding.session, sample.sequence, sample.guard, route,
            sample.gate_verified is True, video_ok,
        )))

    def stop(self, binding: Binding):
        if not self._same_binding(binding):
            return self._no_order("stale-or-foreign-binding")
        return self._convert(self._policy.request_stop(binding.session))

    def disconnected(self, binding: Binding):
        if not self._same_binding(binding):
            return self._no_order("stale-or-foreign-binding")
        return self._convert(self._policy.confirmed_disconnect(binding.session))

    def timeout(self, binding: Binding):
        if not self._same_binding(binding):
            return self._no_order("stale-or-foreign-binding")
        return self._convert(self._policy.timeout(binding.session))

    def recovered(self, readback: RecoveryReadback):
        if not self._same_binding(readback.binding):
            return self._no_order("stale-or-foreign-binding")
        if self.state is not State.RESTORING:
            return self._no_order("unexpected-recovery-evidence")
        if not self._boot_matches(readback.observed_boot, readback.boot_verified):
            return self._convert(self._policy.binding_lost(readback.binding.session, "recovery-boot-not-verified"))
        surface = inspect_surface(readback.surface, self.binding)
        native = (surface.route is Route.NATIVE and readback.surface.owner is None
                  and readback.after_restore_verified is True)
        return self._convert(self._policy.recovered(RecoveryEvidence(
            readback.binding.session, readback.guard_stopped, readback.receiver_released,
            native, readback.receipt_clear, readback.other_provider_unchanged,
        )))
