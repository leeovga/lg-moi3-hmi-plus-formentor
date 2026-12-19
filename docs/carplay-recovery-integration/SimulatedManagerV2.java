package moi3.performance.carplaycontract;

import java.util.Objects;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/**
 * Test-only, serialized fixture. Implements the prior Python acceptance model
 * at the presentation boundary, NOT the native state machine or an adapter.
 * Every positive proof is invented test data. No I/O or vehicle commands.
 */
final class SimulatedManagerV2 implements Port {
    final String incarnation;
    private Snapshot current;
    private long revision, ticket, sequence=-1, generation;
    private Phase terminal=Phase.ERROR;
    private Disposition disposition;
    private RecoveryReceipt recovered;
    private Admission preflight=Admission.unknown();
    int starts, restores, submissions;
    boolean rejectAtDispatch, loseBeforeDispatch, loseAfterDispatch, readFails;
    private Request deferred;
    private Transport transport;
    void transport(Transport next){transport=Objects.requireNonNull(next);}
    void override(Snapshot s){current=Objects.requireNonNull(s);revision=s.revision;}
    SimulatedManagerV2(String incarnation,Transport transport) {
        this.transport=Objects.requireNonNull(transport);
        this.incarnation=incarnation;
        publish(Phase.UNAVAILABLE,Source.UNKNOWN,Reason.ASSETS_PENDING,null,NO,NO);
    }
    static Admission good() {return new Admission(YES,YES,YES,YES,YES,YES);}
    private void publish(Phase p,Source source,Reason reason,Binding binding,Proof lease,Proof live) {
        Admission shown=binding==null?preflight:new Admission(preflight.profile,preflight.assets,
            preflight.parked,preflight.aaClear,UNKNOWN,UNKNOWN);
        current=new Snapshot(incarnation,++revision,p,source,reason,binding,shown,YES,lease,live,disposition,recovered);
    }
    void admission(Admission next,Source nativeSource) {
        preflight=Objects.requireNonNull(next);
        if(active(current.phase)||current.phase==Phase.RESTORING||current.phase==Phase.RECOVERY_REQUIRED){
            publish(current.phase,current.source,current.reason,current.binding,current.ownLease,current.liveEvidence);return;
        }
        Phase p=next.receiptClear==NO?Phase.RECOVERY_REQUIRED:
            next.profile!=YES||next.assets!=YES||next.receiptClear!=YES?Phase.UNAVAILABLE:Phase.IDLE;
        publish(p,p==Phase.RECOVERY_REQUIRED?Source.UNKNOWN:nativeSource,
            p==Phase.UNAVAILABLE?Reason.ASSETS_PENDING:p==Phase.IDLE?Reason.IDLE:Reason.RECOVERY_UNVERIFIED,null,NO,NO);
    }
    @Override public Snapshot read() {
        if(readFails)throw new IllegalStateException("simulated missing read");
        return current;
    }
    @Override public void submit(Request r) {
        submissions++;
        if(loseBeforeDispatch){loseBeforeDispatch=false;deferred=r;throw new IllegalStateException("simulated unknown delivery");}
        dispatch(r);
        if(loseAfterDispatch){loseAfterDispatch=false;readFails=true;throw new IllegalStateException("simulated lost acknowledgement");}
    }
    void deliverDeferred() {if(deferred!=null){Request r=deferred;deferred=null;dispatch(r);}}
    private void dispatch(Request r) {
        // This fixture serves one client, with one unresolved request. A replay
        // of the most recent request returns without a second logical effect.
        if(disposition!=null&&disposition.id.equals(r.id))return;
        if(!incarnation.equals(r.expectedIncarnation))return; // do not adopt foreign requests
        boolean accepted=r.matches(current)&&!rejectAtDispatch&&(r.action==Action.STOP||preflight.complete()&&transport!=Transport.UNKNOWN);
        rejectAtDispatch=false;
        Binding acceptedBinding=r.action==Action.STOP?r.binding:accepted?new Binding(incarnation,"fixture-"+(++ticket),transport):null;
        disposition=new Disposition(r.id,r.action,accepted?Outcome.ACCEPTED:Outcome.REJECTED,revision+1,acceptedBinding);
        if(!accepted){
            publish(current.phase,current.source,Reason.ADMISSION_BLOCKED,current.binding,current.ownLease,current.liveEvidence);
        }else if(r.action==Action.START){
            starts++;sequence=-1;generation=0;
            publish(Phase.STARTING,Source.NATIVE,Reason.START_REQUESTED,acceptedBinding,YES,NO);
        }else restore(Reason.STOP_REQUESTED,Phase.IDLE);
    }
    private void restore(Reason reason,Phase after) {
        if(!active(current.phase))return;
        terminal=after;restores++;
        publish(Phase.RESTORING,Source.UNKNOWN,reason,current.binding,YES,NO);
    }
    private boolean matches(Binding b) {return b!=null&&b.equals(current.binding);}
    /** Abstract independent presentation evidence, all values synthetic. */
    void observe(Binding b,long seq,boolean sameBoot,Phase claimed,boolean routeNative,boolean ownRoute,
                 boolean gate,long gen,boolean configured,boolean idr,boolean frame,boolean freshFrame) {
        if(!matches(b)||seq<0||seq<=sequence||!active(current.phase)&&current.phase!=Phase.RESTORING)return;
        sequence=seq;
        if(!sameBoot){identityLost();return;}
        if(current.phase==Phase.RESTORING)return;
        boolean video=gen>0&&gen>=generation&&configured&&idr&&frame&&freshFrame;
        if(gen>generation)generation=gen;
        if(claimed==Phase.LIVE&&ownRoute&&!routeNative&&gate&&video){
            publish(Phase.LIVE,Source.CARPLAY,Reason.LIVE_VERIFIED,b,YES,YES);return;
        }
        if(current.phase==Phase.LIVE||ownRoute||!routeNative||claimed==Phase.LIVE){
            restore(Reason.EVIDENCE_LOST,Phase.ERROR);return;
        }
        if(claimed==Phase.READY&&gate){
            publish(Phase.READY,Source.NATIVE,Reason.CHANNEL_READY,b,YES,NO);return;
        }
        if(claimed!=Phase.STARTING||current.phase!=Phase.STARTING)restore(Reason.EVIDENCE_LOST,Phase.ERROR);
    }
    void ready(Binding b,long seq){observe(b,seq,true,Phase.READY,true,false,true,0,false,false,false,false);}
    void live(Binding b,long seq,long gen){observe(b,seq,true,Phase.LIVE,false,true,true,gen,true,true,true,true);}
    void disconnected(Binding b){if(matches(b))restore(Reason.DISCONNECTED,Phase.ERROR);}
    void timeout(Binding b){
        if(!matches(b))return;
        if(current.phase==Phase.RESTORING)publish(Phase.RECOVERY_REQUIRED,Source.UNKNOWN,Reason.TIMEOUT,b,UNKNOWN,NO);
        else restore(Reason.TIMEOUT,Phase.ERROR);
    }
    void identityLost(){
        if(active(current.phase)||current.phase==Phase.RESTORING)
            publish(Phase.RECOVERY_REQUIRED,Source.UNKNOWN,Reason.IDENTITY_CHANGED,current.binding,UNKNOWN,NO);
    }
    void readback(Binding b,boolean sameBoot,boolean sameSurface,boolean afterRestore,boolean nativeUnowned,
                  boolean guardStopped,boolean receiverReleased,boolean receiptClear,boolean othersUnchanged) {
        if(!matches(b)||current.phase!=Phase.RESTORING)return;
        if(sameBoot&&sameSurface&&afterRestore&&nativeUnowned&&guardStopped&&receiverReleased&&receiptClear&&othersUnchanged){
            recovered=new RecoveryReceipt(b,revision+1);
            // Only the two proven fields are refreshed by this readback; the
            // other current synthetic admission inputs retain their values.
            preflight=new Admission(preflight.profile,preflight.assets,preflight.parked,preflight.aaClear,YES,YES);
            publish(terminal,Source.NATIVE,Reason.RECOVERY_VERIFIED,null,NO,NO);
        }else publish(Phase.RECOVERY_REQUIRED,Source.UNKNOWN,Reason.RECOVERY_UNVERIFIED,b,UNKNOWN,NO);
    }
    void recovered(Binding b){readback(b,true,true,true,true,true,true,true,true);}
}
