package moi3.fullscreen.diagnostic;

import de.vw.mib.hmi.internal.CommonHmiServices;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Offline lifecycle contract for a future, independently verified HMI host.
 * No entry point, service discovery, thread creation, layout or vehicle writes.
 * A lease must outlive the view and permit exact-observer cleanup even after
 * revocation. A real lease provider is deliberately NOT supplied here.
 */
public final class HostProximitySession implements AutoCloseable {
    public interface LeaseProvider { Lease acquire(); }
    public interface Lease {
        CommonHmiServices common();
        /** True only while the same provider/epoch is current; no reacquisition. */
        boolean isCurrent();
        /** Release the borrowed provider only after observer cleanup. */
        void release();
    }
    public enum State { READY, RUNNING, STOPPED, FAILED }
    public enum Reason { NONE, REQUESTED, LEASE_UNAVAILABLE, LEASE_INVALID, LEASE_FAILURE,
        CLOCK, PUMP_GAP, PROBE_FINISHED, PROBE_FAILURE, DETACH_FAILURE, RELEASE_FAILURE }
    private static final long MAX_PUMP_GAP_NS=3000000000L;
    private final Thread owner=Thread.currentThread();
    private final LeaseProvider provider;
    private final LongSupplier clock;
    private State state=State.READY;
    private Reason reason=Reason.NONE, healthFailure=Reason.NONE;
    private Lease lease;
    private GlobalProximityProbe probe;
    private long lastClock,lastPump;
    private boolean lifecycleBusy,sourceBusy,releaseAttempted;

    public HostProximitySession(LeaseProvider provider,LongSupplier clock) {
        this.provider=Objects.requireNonNull(provider);this.clock=Objects.requireNonNull(clock);
    }
    private void ownerOnly(){if(Thread.currentThread()!=owner)throw new IllegalStateException("owner event thread required");}
    private void enter(){ownerOnly();if(lifecycleBusy||sourceBusy)throw new IllegalStateException("reentrant lifecycle");lifecycleBusy=true;}
    public State state(){ownerOnly();return state;}
    public Reason reason(){ownerOnly();return reason;}
    public boolean vehicleTestAllowed(){return false;}
    public String traceTsv(){ownerOnly();return probe==null?"":probe.traceTsv();}
    public GlobalProximityProbe.Reason probeReason(){ownerOnly();return probe==null?GlobalProximityProbe.Reason.NONE:probe.endReason();}
    private boolean failHealth(Reason why){if(healthFailure==Reason.NONE)healthFailure=why;return false;}
    private boolean healthy(){
        if(healthFailure!=Reason.NONE)return false;
        long now;
        try {
            now=clock.getAsLong();
            if(Math.subtractExact(now,lastClock)<0)return failHealth(Reason.CLOCK);
            if(Math.subtractExact(now,lastPump)>MAX_PUMP_GAP_NS)return failHealth(Reason.PUMP_GAP);
        }catch(RuntimeException|LinkageError failure){return failHealth(Reason.CLOCK);}
        lastClock=now;
        try {if(lease==null||!lease.isCurrent())return failHealth(Reason.LEASE_INVALID);}
        catch(RuntimeException|LinkageError failure){return failHealth(Reason.LEASE_FAILURE);}
        return true;
    }
    private void requireHealthy(){if(!healthy())throw new IllegalStateException("host lease or pump invalid");}
    private final class GuardedSource implements GlobalProximityProbe.Source {
        private final Moi3ProximitySource delegate;
        private boolean attempted;
        GuardedSource(Moi3ProximitySource delegate){this.delegate=delegate;}
        @Override public void subscribe(GlobalProximityProbe.Listener listener){
            ownerOnly();sourceBusy=true;
            try{requireHealthy();attempted=true;delegate.subscribe(listener);}
            finally{sourceBusy=false;}
        }
        @Override public boolean read(boolean fallback){
            ownerOnly();sourceBusy=true;
            try{requireHealthy();boolean result=delegate.read(fallback);requireHealthy();return result;}
            finally{sourceBusy=false;}
        }
        @Override public void unsubscribe(GlobalProximityProbe.Listener listener){
            ownerOnly();sourceBusy=true;
            // No health gate here: a revoked lease must still permit cleanup.
            try{if(attempted)delegate.unsubscribe(listener);}
            finally{sourceBusy=false;}
        }
    }
    /** Explicit one-time start. Never invoked by tick or a view change. */
    public void start(){
        enter();
        try {
            if(state!=State.READY)throw new IllegalStateException("one-shot host session");
            try{lastPump=lastClock=clock.getAsLong();}
            catch(RuntimeException|LinkageError failure){finish(Reason.CLOCK,true);return;}
            try{lease=provider.acquire();}
            catch(RuntimeException|LinkageError failure){finish(Reason.LEASE_FAILURE,true);return;}
            if(lease==null){finish(Reason.LEASE_UNAVAILABLE,true);return;}
            if(!healthy()){finish(healthFailure,true);return;}
            try {
                Moi3ProximitySource source=new Moi3ProximitySource(lease.common());
                if(!healthy()){finish(healthFailure,true);return;}
                probe=new GlobalProximityProbe(new GuardedSource(source),1647,clock,120000,512);
                state=State.RUNNING;probe.start();
                if(!healthy()){finish(healthFailure,true);return;}
                assess();
            }catch(RuntimeException|LinkageError failure){finish(Reason.LEASE_FAILURE,true);}
        }finally{lifecycleBusy=false;}
    }
    private void assess(){
        if(probe.state()==GlobalProximityProbe.State.FAILED){
            finish(healthFailure==Reason.NONE?Reason.PROBE_FAILURE:healthFailure,true);
        }else if(probe.state()==GlobalProximityProbe.State.STOPPED)finish(Reason.PROBE_FINISHED,false);
    }
    /** Must be called by the same live event-thread host, roughly every second. */
    public void tick(){
        enter();
        try{
            if(state!=State.RUNNING)return;
            if(!healthy()){finish(healthFailure,true);return;}
            lastPump=lastClock;
            probe.tick();assess();
        }finally{lifecycleBusy=false;}
    }
    /** Operator context, not a projection-identification API; never renews pump health. */
    public void mark(GlobalProximityProbe.Context context){
        enter();
        try{
            Objects.requireNonNull(context);
            if(state!=State.RUNNING)return;
            if(!healthy()){finish(healthFailure,true);return;}
            probe.mark(context);assess();
        }finally{lifecycleBusy=false;}
    }
    private void finish(Reason why,boolean failed){
        if(state==State.STOPPED||state==State.FAILED)return;
        state=failed?State.FAILED:State.STOPPED;reason=why;
        if(probe!=null){
            probe.close();
            if(probe.endReason()==GlobalProximityProbe.Reason.DETACH){
                // Quarantine: release cannot be considered safe while an observer
                // may still be attached. Neither detach nor release is retried.
                state=State.FAILED;reason=Reason.DETACH_FAILURE;return;
            }
            if(probe.state()==GlobalProximityProbe.State.FAILED){
                state=State.FAILED;
                if(why==Reason.REQUESTED)reason=healthFailure==Reason.NONE?Reason.PROBE_FAILURE:healthFailure;
            }
        }
        if(lease!=null&&!releaseAttempted){
            releaseAttempted=true;
            try{lease.release();lease=null;}
            catch(RuntimeException|LinkageError failure){state=State.FAILED;reason=Reason.RELEASE_FAILURE;}
        }
    }
    @Override public void close(){enter();try{finish(Reason.REQUESTED,false);}finally{lifecycleBusy=false;}}
}
