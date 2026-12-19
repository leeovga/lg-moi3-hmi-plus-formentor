package moi3.performance.carplaycontract;

import java.util.Objects;

/**
 * Experimental menu/manager boundary. DTOs, not an on-wire format or native
 * authority. The manager must independently establish evidence and serialize
 * admission, ownership and recovery. No firmware or receiver API is used.
 */
public final class SessionContract {
    private SessionContract() {}
    public enum Phase { UNAVAILABLE, IDLE, STARTING, READY, LIVE, RESTORING, ERROR, RECOVERY_REQUIRED }
    public enum Source { UNKNOWN, NATIVE, ANDROID_AUTO, CARPLAY }
    public enum Proof { UNKNOWN, NO, YES }
    public enum Reason { ASSETS_PENDING, ADMISSION_BLOCKED, IDLE, START_REQUESTED, CHANNEL_READY,
        LIVE_VERIFIED, STOP_REQUESTED, DISCONNECTED, EVIDENCE_LOST, TIMEOUT,
        RECOVERY_VERIFIED, RECOVERY_UNVERIFIED, IDENTITY_CHANGED, RESPONSE_UNKNOWN, PORT_UNAVAILABLE }
    public enum Action { START, STOP }
    public enum Outcome { ACCEPTED, REJECTED }
    public static boolean active(Phase p) {
        return p==Phase.STARTING||p==Phase.READY||p==Phase.LIVE;
    }
    private static void require(boolean value,String problem) {
        if(!value)throw new IllegalArgumentException(problem);
    }
    private static String token(String value) {
        require(value!=null&&!value.trim().isEmpty()&&value.length()<=128,"invalid opaque identity");
        return value;
    }
    /** Each field is a positive, negative or unknown independent assertion. */
    public static final class Admission {
        public final Proof profile, assets, parked, aaClear, nativeUnowned, receiptClear;
        public Admission(Proof profile,Proof assets,Proof parked,Proof aaClear,Proof nativeUnowned,Proof receiptClear) {
            this.profile=Objects.requireNonNull(profile);this.assets=Objects.requireNonNull(assets);
            this.parked=Objects.requireNonNull(parked);this.aaClear=Objects.requireNonNull(aaClear);
            this.nativeUnowned=Objects.requireNonNull(nativeUnowned);this.receiptClear=Objects.requireNonNull(receiptClear);
        }
        public boolean complete() {
            return profile==Proof.YES&&assets==Proof.YES&&parked==Proof.YES
                &&aaClear==Proof.YES&&nativeUnowned==Proof.YES&&receiptClear==Proof.YES;
        }
        boolean same(Admission a) {
            return profile==a.profile&&assets==a.assets&&parked==a.parked&&aaClear==a.aaClear
                &&nativeUnowned==a.nativeUnowned&&receiptClear==a.receiptClear;
        }
        public static Admission unknown() {
            return new Admission(Proof.UNKNOWN,Proof.UNKNOWN,Proof.UNKNOWN,Proof.UNKNOWN,Proof.UNKNOWN,Proof.UNKNOWN);
        }
    }
    /** Incarnation and sequence together distinguish UI requests across restarts. */
    public static final class RequestId {
        public final String client;
        public final long sequence;
        public RequestId(String client,long sequence) {
            this.client=token(client);require(sequence>0,"invalid request sequence");this.sequence=sequence;
        }
        @Override public boolean equals(Object other) {
            if(!(other instanceof RequestId))return false;
            RequestId id=(RequestId)other;return sequence==id.sequence&&client.equals(id.client);
        }
        @Override public int hashCode(){return Objects.hash(client,sequence);}
    }
    /** The manager owns the mapping to the verified boot/surface/receiver lease. */
    public static final class Binding {
        public final String incarnation, session;
        public Binding(String incarnation,String session) {this.incarnation=token(incarnation);this.session=token(session);}
        @Override public boolean equals(Object other) {
            if(!(other instanceof Binding))return false;
            Binding b=(Binding)other;return incarnation.equals(b.incarnation)&&session.equals(b.session);
        }
        @Override public int hashCode(){return Objects.hash(incarnation,session);}
    }
    public static final class Disposition {
        public final RequestId id;
        public final Action action;
        public final Outcome outcome;
        public final long revision;
        public Disposition(RequestId id,Action action,Outcome outcome,long revision) {
            this.id=Objects.requireNonNull(id);this.action=Objects.requireNonNull(action);
            this.outcome=Objects.requireNonNull(outcome);require(revision>0,"invalid disposition revision");
            this.revision=revision;
        }
        boolean same(Disposition d) {
            return d!=null&&id.equals(d.id)&&action==d.action&&outcome==d.outcome&&revision==d.revision;
        }
    }
    /** Correlated completed restoration, not a bare state label. The manager
     * only creates it after independent post-restore readback of the same
     * identity, native unowned route, stopped guard, released receiver,
     * clear receipt and other providers unchanged.
     */
    public static final class RecoveryReceipt {
        public final Binding binding;
        public final long revision;
        public RecoveryReceipt(Binding binding,long revision) {
            this.binding=Objects.requireNonNull(binding);
            require(revision>0,"invalid recovery revision");this.revision=revision;
        }
        boolean same(RecoveryReceipt other) {
            return other!=null&&binding.equals(other.binding)&&revision==other.revision;
        }
    }
    public static final class Snapshot {
        public final String incarnation;
        public final long revision;
        public final Phase phase;
        public final Source source;
        public final Reason reason;
        public final Binding binding;
        public final Admission admission;
        public final Proof fresh, ownLease, liveEvidence;
        public final Disposition disposition;
        public final RecoveryReceipt recovered;
        public Snapshot(String incarnation,long revision,Phase phase,Source source,Reason reason,
                        Binding binding,Admission admission,Proof fresh,Proof ownLease,Proof liveEvidence,
                        Disposition disposition,RecoveryReceipt recovered) {
            this.incarnation=token(incarnation);require(revision>=0,"invalid revision");this.revision=revision;
            this.phase=Objects.requireNonNull(phase);this.source=Objects.requireNonNull(source);
            this.reason=Objects.requireNonNull(reason);this.binding=binding;this.admission=Objects.requireNonNull(admission);
            this.fresh=Objects.requireNonNull(fresh);this.ownLease=Objects.requireNonNull(ownLease);
            this.liveEvidence=Objects.requireNonNull(liveEvidence);this.disposition=disposition;this.recovered=recovered;
            boolean retained=active(phase)||phase==Phase.RESTORING||phase==Phase.RECOVERY_REQUIRED;
            require(binding==null||retained&&incarnation.equals(binding.incarnation),"foreign or unexpected binding");
            require(!active(phase)&&phase!=Phase.RESTORING||binding!=null,"missing session binding");
            require(ownLease!=Proof.YES||binding!=null,"owner without binding");
            require((phase==Phase.LIVE)==(source==Source.CARPLAY),"live/source mismatch");
            require(phase!=Phase.LIVE||fresh==Proof.YES&&ownLease==Proof.YES&&liveEvidence==Proof.YES,"live not proven");
            require(phase==Phase.LIVE||liveEvidence!=Proof.YES,"video proof outside live");
            require(phase!=Phase.READY||source==Source.NATIVE&&fresh==Proof.YES&&ownLease==Proof.YES,"ready not proven");
            require(phase!=Phase.RESTORING&&phase!=Phase.RECOVERY_REQUIRED||source==Source.UNKNOWN,"unknown restoration source");
            require(disposition==null||disposition.revision<=revision,"future disposition");
            require(recovered==null||incarnation.equals(recovered.binding.incarnation)&&recovered.revision<=revision,
                "foreign or future recovery receipt");
        }
        public boolean startAllowed() {
            return fresh==Proof.YES&&(phase==Phase.IDLE||phase==Phase.ERROR)&&binding==null
                &&ownLease==Proof.NO&&source==Source.NATIVE&&admission.complete();
        }
        public boolean stopAllowed() {return fresh==Proof.YES&&active(phase)&&binding!=null&&ownLease==Proof.YES;}
        /** An immutable revision may never change its contents. */
        public boolean same(Snapshot s) {
            return s!=null&&incarnation.equals(s.incarnation)&&revision==s.revision&&phase==s.phase
                &&source==s.source&&reason==s.reason&&Objects.equals(binding,s.binding)&&admission.same(s.admission)
                &&fresh==s.fresh&&ownLease==s.ownLease&&liveEvidence==s.liveEvidence
                &&(disposition==null?s.disposition==null:disposition.same(s.disposition))
                &&(recovered==null?s.recovered==null:recovered.same(s.recovered));
        }
    }
    public static final class Request {
        public final RequestId id;
        public final Action action;
        public final String expectedIncarnation;
        public final long expectedRevision;
        public final Binding binding;
        public Request(RequestId id,Action action,Snapshot snapshot) {
            this.id=Objects.requireNonNull(id);this.action=Objects.requireNonNull(action);
            Objects.requireNonNull(snapshot);
            expectedIncarnation=snapshot.incarnation;expectedRevision=snapshot.revision;
            require(action==Action.START?snapshot.startAllowed():snapshot.stopAllowed(),"action not allowed");
            binding=action==Action.STOP?snapshot.binding:null;
        }
        public boolean matches(Snapshot s) {
            return s!=null&&expectedIncarnation.equals(s.incarnation)&&expectedRevision==s.revision
                &&(action==Action.START?s.startAllowed():s.stopAllowed()&&binding.equals(s.binding));
        }
    }
    /**
     * read() returns one coherent snapshot; YES freshness requires current
     * independent evidence (not a cached label). submit() publishes an atomic
     * disposition in later snapshots, including on rejected requests; a
     * return/exception is never proof of acceptance or physical completion.
     * The owner revalidates the request and actual evidence under its lock.
     * No retry by the UI. Implementors must scope IDs to non-repeating
     * incarnations and retain unresolved dispositions until reconciled.
     */
    public interface Port {
        Snapshot read();
        void submit(Request request);
    }
}
