package moi3.performance.carplaycontract;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/**
 * Lock-free UI-facing mailbox. Exactly one worker may pump at a time.
 * No worker is started by this class; the offline harness schedules cycles
 * on its executor. The future owner must choose verified freshness bounds,
 * establish orderly shutdown and keep all receiver/journal I/O off the UI.
 */
public final class AsyncSessionMailbox implements LocalPort {
    private static final class State {
        final Snapshot snapshot;
        final long received;
        final Request request;
        final boolean claimed,closed,risk,latched,localRejection;
        State(Snapshot snapshot,long received,Request request,boolean claimed,boolean closed,
              boolean risk,boolean latched,boolean localRejection){
            this.snapshot=snapshot;this.received=received;this.request=request;this.claimed=claimed;
            this.closed=closed;this.risk=risk;this.latched=latched;this.localRejection=localRejection;
        }
    }
    private final DurableSessionGate gate;
    private final LongSupplier monotonic;
    private final long maxAge;
    private final AtomicBoolean pumping=new AtomicBoolean();
    private final AtomicReference<State> state;
    /**
     * Construct on the worker: loading the gate/store may do I/O.
     * Age is a test policy input (nanoseconds), not a firmware recommendation.
     * The clock supplier on the UI path must be nonblocking.
     */
    AsyncSessionMailbox(DurableSessionGate gate,LongSupplier monotonic,long maxAge) {
        this.gate=Objects.requireNonNull(gate);
        this.monotonic=Objects.requireNonNull(monotonic);
        if(maxAge<=0)throw new IllegalArgumentException("positive fixture age required");
        this.maxAge=maxAge;
        state=new AtomicReference<State>(new State(null,0,null,false,false,gate.recoveryRisk(),gate.latched(),false));
    }
    private boolean fresh(State s) {
        if(s.snapshot==null||s.snapshot.fresh!=YES)return false;
        long age=monotonic.getAsLong()-s.received;
        return age>=0&&age<=maxAge;
    }
    /** One atomic observation (one State and one age check); no worker wait. */
    @Override public LocalObservation observeLocal(){
        State s=state.get();
        if(s.closed)return new LocalObservation(LocalStatus.CLOSED,null);
        if(s.latched||s.localRejection)return new LocalObservation(LocalStatus.RECOVERY_REQUIRED,null);
        if(s.request!=null)return new LocalObservation(LocalStatus.COMMAND_PENDING,null);
        if(fresh(s))return new LocalObservation(LocalStatus.AVAILABLE,s.snapshot);
        return new LocalObservation(s.risk?LocalStatus.RECOVERY_REQUIRED:LocalStatus.UNAVAILABLE,null);
    }
    @Override public Snapshot read(){return observeLocal().snapshot;}
    public LocalStatus status(){return observeLocal().status;}
    /**
     * Single CAS, never a blocking wait, and only one slot including in-flight.
     * A rejected enqueue is not a manager ACK; the existing UI bridge will
     * conservatively retain its uncertain request and never resend.
     */
    @Override public void submit(Request r) {
        Objects.requireNonNull(r);
        State s=state.get();
        if(s.closed||s.latched||s.localRejection||s.request!=null||!fresh(s)||!r.matches(s.snapshot))
            throw new IllegalStateException("mailbox not accepting request");
        State next=new State(s.snapshot,s.received,r,false,false,s.risk,s.latched,false);
        if(!state.compareAndSet(s,next))throw new IllegalStateException("mailbox changed; no retry");
    }
    /** UI closure prevents new/queued work. Claimed work is not cancelled. */
    public void closeUi(){
        for(;;){
            State s=state.get();if(s.closed)return;
            State closed=new State(null,0,s.claimed?s.request:null,s.claimed,true,s.risk,s.latched,s.localRejection);
            if(state.compareAndSet(s,closed))return;
        }
    }
    /** Worker only. False indicates a competing pump or closed mailbox. */
    public boolean pump(){
        if(!pumping.compareAndSet(false,true))return false;
        try{
            State s=state.get();
            if(s.closed)return false;
            Request claimed=null;
            // Atomic claim arbitrates close vs queued requests.
            if(s.request!=null&&!s.claimed&&!s.localRejection){
                State next=new State(s.snapshot,s.received,s.request,true,false,s.risk,s.latched,false);
                if(state.compareAndSet(s,next))claimed=s.request;
            }
            boolean localRejection=false;
            if(claimed!=null&&!gate.dispatch(claimed))localRejection=true;
            // A read beginning before a slow backend call is aged from its
            // beginning, NOT from the arrival of an arbitrarily delayed reply.
            long began=monotonic.getAsLong();
            Snapshot observed=gate.observe();
            publish(observed,began,localRejection);
            return true;
        }catch(RuntimeException failure){
            gate.failClosed();publish(null,0,true);return true;
        }finally{pumping.set(false);}
    }
    private void publish(Snapshot observed,long began,boolean rejected){
        for(;;){
            State s=state.get();
            Request pending=s.request;
            boolean resolved=false;
            if(s.claimed&&pending!=null&&observed!=null&&observed.disposition!=null){
                Disposition d=observed.disposition;
                resolved=pending.expectedIncarnation.equals(observed.incarnation)&&pending.id.equals(d.id)
                    &&pending.action==d.action&&d.revision>pending.expectedRevision
                    &&(pending.action!=Action.STOP||pending.binding.equals(d.binding));
            }
            // Never drop a newly enqueued request when publishing a read.
            State next=new State(s.closed?null:observed,began,resolved?null:pending,
                !resolved&&s.claimed,s.closed,gate.recoveryRisk(),gate.latched(),s.localRejection||rejected);
            if(state.compareAndSet(s,next))return;
        }
    }
}
