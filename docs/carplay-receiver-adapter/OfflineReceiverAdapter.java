package moi3.performance.carplaycontract;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;
import static moi3.performance.carplaycontract.ReceiverContract.*;

/**
 * Reference manager implementing the unchanged V2 Port. Use exclusively on
 * the existing single worker, behind DurableSessionGate. All backend effects
 * are conditional test calls, not native commands. No vehicle I/O exists here.
 */
public final class OfflineReceiverAdapter implements Port {
    private final Backend backend;
    private final String incarnation;
    private final LongSupplier monotonic;
    private final long handshakeBudget,recoveryBudget;
    private long startedAt,restoreAt,lastTime;
    private boolean clockSeen;
    private final Map<String,Long> clients=new LinkedHashMap<>();
    private Snapshot current;
    private Preflight preflight;
    private Key key;
    private Lease lease;
    private Observation lastObservation;
    private Order restoreOrder;
    private Readback lastReadback;
    private Disposition disposition;
    private RecoveryReceipt recovered;
    private long revision,orders,sessions,generation,frameSequence;
    private Video lastVideo;
    private boolean latched,terminalError;
    OfflineReceiverAdapter(Backend backend,String incarnation,LongSupplier monotonic,long handshakeBudget,long recoveryBudget){
        this.backend=Objects.requireNonNull(backend);
        if(incarnation==null||!incarnation.matches("[A-Za-z0-9._-]{1,96}")||incarnation.equals("-"))
            throw new IllegalArgumentException("distinct fixture incarnation required");
        this.incarnation=incarnation;this.monotonic=Objects.requireNonNull(monotonic);
        if(handshakeBudget<=0||recoveryBudget<=0)throw new IllegalArgumentException("positive fixture watchdog budgets required");
        this.handshakeBudget=handshakeBudget;this.recoveryBudget=recoveryBudget;
        publish(Phase.UNAVAILABLE,Source.UNKNOWN,Reason.ASSETS_PENDING,Admission.unknown(),UNKNOWN,NO,true);
    }
    private void publish(Phase phase,Source source,Reason reason,Admission admission,Proof owner,Proof video,boolean force){
        Binding binding=key==null?null:key.binding;
        if(!force&&current!=null&&current.phase==phase&&current.source==source&&current.reason==reason
            &&Objects.equals(current.binding,binding)&&current.admission.same(admission)&&current.ownLease==owner
            &&current.liveEvidence==video&&Objects.equals(current.disposition,disposition)&&Objects.equals(current.recovered,recovered))return;
        if(revision==Long.MAX_VALUE)throw new IllegalStateException("revision exhausted");
        // YES means this logical state publication is current; it never
        // turns any unknown native assertion in Admission into positive proof.
        current=new Snapshot(incarnation,++revision,phase,source,reason,binding,admission,YES,owner,video,disposition,recovered);
    }
    private void latch(Reason reason){
        latched=true;
        publish(Phase.RECOVERY_REQUIRED,Source.UNKNOWN,reason,Admission.unknown(),UNKNOWN,NO,false);
    }
    private Admission activeAdmission(Observation o){
        return new Admission(YES,o.integrity==YES?YES:UNKNOWN,o.parked,o.aaClear,UNKNOWN,UNKNOWN);
    }
    private long time(){
        long now=monotonic.getAsLong();
        if(clockSeen&&now-lastTime<0)throw new IllegalStateException("fixture monotonic regression");
        clockSeen=true;lastTime=now;return now;
    }
    private boolean elapsed(long since,long budget){long age=time()-since;return age<0||age>=budget;}
    private long orderSerial(){if(orders==Long.MAX_VALUE)throw new IllegalStateException("order sequence exhausted");return ++orders;}
    private String sessionId(){if(sessions==Long.MAX_VALUE)throw new IllegalStateException("session identity exhausted");return "adapter-"+(++sessions);}
    private void refreshPreflight(){
        Preflight p=backend.preflight();
        if(p==null){publish(Phase.UNAVAILABLE,Source.UNKNOWN,Reason.PORT_UNAVAILABLE,Admission.unknown(),UNKNOWN,NO,false);return;}
        if(preflight!=null&&(p.version<preflight.version||p.version==preflight.version&&!p.same(preflight)
            ||preflight.environment!=null&&p.environment!=null&&!preflight.environment.boot.equals(p.environment.boot))){
            latch(Reason.IDENTITY_CHANGED);return;
        }
        boolean changed=preflight==null||!p.sameContext(preflight);
        preflight=p;
        if(p.fresh==YES&&(p.receiptClear==NO||p.gateAbsent==NO||p.owner==Ownership.OWN||p.owner==Ownership.FOREIGN)){
            latch(Reason.RECOVERY_UNVERIFIED);return;
        }
        Phase phase=p.admissible()?(terminalError?Phase.ERROR:Phase.IDLE):Phase.UNAVAILABLE;
        Source source=p.verifiedContext()&&p.ownershipVerified==YES&&p.route==Route.NATIVE&&p.owner==Ownership.UNOWNED?Source.NATIVE:Source.UNKNOWN;
        // A non-admissible but physically restored native route may still
        // communicate the prior receipt, provided current native clear proof exists.
        if(terminalError&&p.nativeClear())phase=Phase.ERROR;
        else if(recovered!=null&&p.nativeClear())phase=Phase.IDLE;
        publish(phase,source,phase==Phase.UNAVAILABLE?(p.capabilities.assets(p.environment)?Reason.ADMISSION_BLOCKED:Reason.ASSETS_PENDING):
            phase==Phase.ERROR?(disposition!=null&&disposition.action==Action.START&&disposition.outcome==Outcome.REJECTED?Reason.ADMISSION_BLOCKED:Reason.RECOVERY_VERIFIED):Reason.IDLE,p.admission(),p.verifiedContext()&&p.ownershipVerified==YES&&p.owner==Ownership.UNOWNED?NO:UNKNOWN,NO,changed);
    }
    private boolean acceptObservation(Observation o){
        if(o==null||lease==null||!o.owns(lease)||o.integrity!=YES){
            latch(Reason.IDENTITY_CHANGED);return false;
        }
        if(lastObservation!=null&&(o.version<lastObservation.version||o.version==lastObservation.version&&!o.same(lastObservation))){
            latch(Reason.IDENTITY_CHANGED);return false;
        }
        lastObservation=o;return true;
    }
    private boolean videoValid(Observation o){
        long next=o.activeGeneration;
        if(next<=0||next<generation)return false;
        if(next>generation){generation=next;frameSequence=0;lastVideo=null;}
        Video v=o.video;
        if(v==null||!v.valid(lease,next)||v.frameSequence<frameSequence)return false;
        // Same presentation sequence may be reported repeatedly only with
        // identical positive evidence; origin freshness is a separate proof.
        if(v.frameSequence==frameSequence&&lastVideo!=null&&!v.equals(lastVideo))return false;
        frameSequence=v.frameSequence;lastVideo=v;return true;
    }
    private void projectActive(Observation o){
        if((current.phase==Phase.STARTING||current.phase==Phase.READY)&&elapsed(startedAt,handshakeBudget)){
            beginRestore(o,null,Reason.TIMEOUT);return;
        }
        if(o.linkConnected!=YES||o.parked!=YES||o.aaClear!=YES){
            beginRestore(o,null,o.linkConnected==NO?Reason.DISCONNECTED:Reason.EVIDENCE_LOST);return;
        }
        boolean guarded=o.guard==Guard.READY||o.guard==Guard.RUNNING;
        // Track the active generation even before projection. A first LIVE
        // observation from an older generation cannot establish authority.
        if(o.activeGeneration<generation){beginRestore(o,null,Reason.EVIDENCE_LOST);return;}
        boolean video=videoValid(o);
        if(guarded&&o.route==Route.OWN_PROJECTION&&o.gate==YES&&video){
            publish(Phase.LIVE,Source.CARPLAY,Reason.LIVE_VERIFIED,activeAdmission(o),YES,YES,false);return;
        }
        if(current.phase==Phase.LIVE||o.route==Route.OWN_PROJECTION){
            beginRestore(o,null,Reason.EVIDENCE_LOST);return;
        }
        if(guarded&&o.route==Route.NATIVE&&o.gate==YES){
            publish(Phase.READY,Source.NATIVE,Reason.CHANNEL_READY,activeAdmission(o),YES,NO,false);return;
        }
        if(o.guard==Guard.STARTING&&o.route==Route.NATIVE&&current.phase==Phase.STARTING){
            publish(Phase.STARTING,Source.NATIVE,Reason.START_REQUESTED,activeAdmission(o),YES,NO,false);return;
        }
        beginRestore(o,null,Reason.EVIDENCE_LOST);
    }
    private void beginRestore(Observation observation,Request manual,Reason reason){
        if(latched||restoreOrder!=null||!active(current.phase)||lease==null||lastObservation==null
            ||!observation.same(lastObservation)||!observation.owns(lease)||observation.integrity!=YES){
            latch(Reason.RECOVERY_UNVERIFIED);return;
        }
        Order order=new Order(orderSerial(),Kind.RESTORE,key,lease,observation.version);
        restoreOrder=order;lastReadback=null;restoreAt=time();
        terminalError=manual==null;
        Reply reply;
        try{reply=backend.apply(order);}catch(RuntimeException unknown){latch(Reason.RESPONSE_UNKNOWN);return;}
        if(reply==null||!reply.matches(order)||reply.effect==Effect.UNKNOWN){latch(Reason.RESPONSE_UNKNOWN);return;}
        if(reply.effect==Effect.NO_EFFECT){
            // Only a correlated explicit no-effect response to a manual STOP
            // and independently unchanged owned evidence permits another
            // manual request. Automatic safety restoration never retries.
            Observation after=backend.observe(lease);
            if(manual!=null&&after!=null&&after.same(observation)&&after.owns(lease)&&after.integrity==YES){
                restoreOrder=null;
                disposition=new Disposition(manual.id,Action.STOP,Outcome.REJECTED,revision+1,key.binding);
                publish(current.phase,current.source,Reason.ADMISSION_BLOCKED,activeAdmission(after),YES,current.liveEvidence,true);
            }else latch(Reason.RECOVERY_UNVERIFIED);
            return;
        }
        if(manual!=null)disposition=new Disposition(manual.id,Action.STOP,Outcome.ACCEPTED,revision+1,key.binding);
        publish(Phase.RESTORING,Source.UNKNOWN,reason,Admission.unknown(),UNKNOWN,NO,true);
        // Delivery alone cannot construct a RecoveryReceipt.
    }
    private void refreshRestoring(){
        if(elapsed(restoreAt,recoveryBudget)){latch(Reason.TIMEOUT);return;}
        Readback r=backend.readback(restoreOrder);
        if(r==null||!r.correlated(restoreOrder)||lastReadback!=null&&(r.version<lastReadback.version
            ||r.version==lastReadback.version&&!r.same(lastReadback))){latch(Reason.RECOVERY_UNVERIFIED);return;}
        lastReadback=r;
        if(r.owner==Ownership.FOREIGN||r.route==Route.OTHER){latch(Reason.IDENTITY_CHANGED);return;}
        if(r.state==RecoveryState.PENDING)return;
        if(!r.restored(restoreOrder)){latch(r.state==RecoveryState.FAILED?Reason.TIMEOUT:Reason.RECOVERY_UNVERIFIED);return;}
        recovered=new RecoveryReceipt(key.binding,revision+1);
        key=null;lease=null;restoreOrder=null;lastObservation=null;lastReadback=null;preflight=null;
        generation=0;frameSequence=0;lastVideo=null;
        // Only assertions explicitly covered by the independent receipt.
        publish(terminalError?Phase.ERROR:Phase.IDLE,Source.NATIVE,Reason.RECOVERY_VERIFIED,
            new Admission(UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,YES,YES),NO,NO,true);
    }
    // Called only on the existing worker. May read native evidence or perform
    // a conditional restoration of the known session; never a UI-thread API.
    @Override public synchronized Snapshot read(){
        if(latched)return current;
        try{
            if(key==null){time();refreshPreflight();}
            else if(current.phase==Phase.RESTORING)refreshRestoring();
            else if(active(current.phase)){
                time();Observation o=backend.observe(lease);
                if(acceptObservation(o))projectActive(o);
            }else latch(Reason.RECOVERY_UNVERIFIED);
        }catch(RuntimeException unavailable){
            if(key!=null)latch(Reason.PORT_UNAVAILABLE);
            else {publish(Phase.UNAVAILABLE,Source.UNKNOWN,Reason.PORT_UNAVAILABLE,Admission.unknown(),UNKNOWN,NO,false);}
        }
        return current;
    }
    private void remember(RequestId id){
        Long previous=clients.get(id.client);
        if(previous!=null&&id.sequence<=previous||previous==null&&clients.size()>=64)
            throw new IllegalStateException("duplicate or exhausted fixture client identity");
        clients.put(id.client,id.sequence);
    }
    private void start(Request request){
        Preflight p=preflight;
        if(p==null||!p.admissible())throw new IllegalStateException("preflight not admissible");
        key=new Key(new Binding(incarnation,sessionId(),p.environment.transport),p.environment);
        Order order=new Order(orderSerial(),Kind.START,key,null,p.version);
        startedAt=time();
        Reply reply;
        try{reply=backend.apply(order);}catch(RuntimeException unknown){latch(Reason.RESPONSE_UNKNOWN);return;}
        if(reply==null||!reply.matches(order)||reply.effect==Effect.UNKNOWN){latch(Reason.RESPONSE_UNKNOWN);return;}
        if(reply.effect==Effect.NO_EFFECT){
            Preflight after=backend.preflight();
            if(after==null||!after.nativeClear()||after.version<p.version||after.version==p.version&&!after.same(p)
                ||!key.environment.equals(after.environment)){latch(Reason.RECOVERY_UNVERIFIED);return;}
            key=null;preflight=after;terminalError=!after.admissible();
            disposition=new Disposition(request.id,Action.START,Outcome.REJECTED,revision+1,null);
            publish(after.admissible()?Phase.IDLE:Phase.ERROR,Source.NATIVE,Reason.ADMISSION_BLOCKED,after.admission(),NO,NO,true);return;
        }
        lease=reply.lease;lastObservation=null;generation=0;frameSequence=0;lastVideo=null;terminalError=false;
        Observation o=backend.observe(lease);
        if(!acceptObservation(o))return;
        if(o.version<=order.expectedVersion){latch(Reason.IDENTITY_CHANGED);return;}
        disposition=new Disposition(request.id,Action.START,Outcome.ACCEPTED,revision+1,key.binding);
        publish(Phase.STARTING,o.route==Route.NATIVE?Source.NATIVE:Source.UNKNOWN,Reason.START_REQUESTED,activeAdmission(o),YES,NO,true);
        projectActive(o);
    }
    @Override public synchronized void submit(Request request){
        Objects.requireNonNull(request);
        Snapshot before=current;Preflight prior=preflight;
        Snapshot now=read();
        if(latched)throw new IllegalStateException("blocked request");
        if(!request.matches(now)){
            // A revalidation can discover autonomous restoration between the
            // durable gate's last snapshot and this invocation. Correlate a
            // proven no-effect rejection to the requested STOP while keeping
            // the already-issued restoration and its pending receipt.
            if(request.matches(before)&&request.action==Action.STOP&&restoreOrder!=null
                &&now.phase==Phase.RESTORING&&request.binding.equals(now.binding)){
                remember(request.id);
                disposition=new Disposition(request.id,Action.STOP,Outcome.REJECTED,revision+1,request.binding);
                publish(Phase.RESTORING,Source.UNKNOWN,now.reason,Admission.unknown(),UNKNOWN,NO,true);
                return;
            }
            // No START was even dispatched: if the same environment is still
            // independently native/clear, report a correlated safe rejection.
            if(request.matches(before)&&request.action==Action.START&&key==null&&prior!=null
                &&preflight!=null&&preflight.nativeClear()&&prior.environment.equals(preflight.environment)){
                remember(request.id);terminalError=!preflight.admissible();
                disposition=new Disposition(request.id,Action.START,Outcome.REJECTED,revision+1,null);
                publish(terminalError?Phase.ERROR:Phase.IDLE,Source.NATIVE,Reason.ADMISSION_BLOCKED,preflight.admission(),NO,NO,true);
                return;
            }
            throw new IllegalStateException("stale or blocked request");
        }
        remember(request.id);
        try{
            if(request.action==Action.START)start(request);
            else beginRestore(lastObservation,request,Reason.STOP_REQUESTED);
        }catch(RuntimeException unavailable){latch(Reason.RESPONSE_UNKNOWN);}
    }
}
