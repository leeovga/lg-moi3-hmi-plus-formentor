package moi3.performance.carplaycontract;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;
import static moi3.performance.carplaycontract.ReceiverContract.*;

/**
 * Entirely synthetic backend. Conditional apply simulates the native owner's
 * transaction; no native libraries, sockets, services, apps or vehicle I/O.
 */
final class FixtureReceiver implements Backend {
    static final class Unavailable implements Backend {
        private final Capabilities no=new Capabilities(Scope.UNAVAILABLE,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,
            UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN);
        public Preflight preflight(){return new Preflight(1,null,no,YES,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,Route.UNKNOWN,Ownership.UNKNOWN);}
        public Reply apply(Order order){throw new AssertionError("unavailable backend must never dispatch");}
        public Observation observe(Lease expected){throw new AssertionError("unavailable backend");}
        public Readback readback(Order expected){throw new AssertionError("unavailable backend");}
    }
    Environment environment;
    Capabilities caps=goodCapabilities();
    Proof fresh=YES,transportVerified=YES,ownershipVerified=YES,parked=YES,aaClear=YES,receipt=YES,gateAbsent=YES;
    Route route=Route.NATIVE;
    Ownership owner=Ownership.UNOWNED;
    Lease lease;
    private long version=1,leaseSerial;
    private Observation observed;
    private Readback recovery;
    private Order restore;
    private final Set<String> used=new HashSet<>();
    boolean failPreflight,failObservation,failReadback;
    Effect nextEffect=Effect.APPLIED;
    boolean throwAfterEffect,wrongReply;
    Runnable beforeApply,beforeObserve,beforePreflight;
    int observeCountdown,preflightCountdown;
    int startCalls,restoreCalls,starts,restores,reads;
    FixtureReceiver(Transport transport){environment=env(transport);}
    static Environment env(Transport t){
        return new Environment("fixture-boot",PLATFORM,PROFILE,TRAIN,HMI,"fixture-inventory",
            new Surface("00000000-0000-0000-0000-000000000033",SURFACE_ID,DISPLAY,WIDTH,HEIGHT,YES,YES),t);
    }
    static Capabilities goodCapabilities(){
        return new Capabilities(Scope.FIXTURE_ONLY,YES,YES,YES,YES,YES,YES,YES,YES,YES,YES,YES);
    }
    synchronized void change(){version++;}
    synchronized long version(){return version;}
    @Override public synchronized Preflight preflight(){
        reads++;
        if(beforePreflight!=null&&--preflightCountdown==0){Runnable hook=beforePreflight;beforePreflight=null;hook.run();}
        if(failPreflight)throw new IllegalStateException("fixture preflight unavailable");
        return new Preflight(version,environment,caps,fresh,transportVerified,ownershipVerified,parked,aaClear,receipt,gateAbsent,route,owner);
    }
    @Override public synchronized Reply apply(Order order){
        if(order.kind==Kind.START)startCalls++;else restoreCalls++;
        if(beforeApply!=null){Runnable hook=beforeApply;beforeApply=null;hook.run();}
        if(!used.add(order.key.binding.incarnation+":"+order.serial))throw new AssertionError("repeated order");
        Effect effect=nextEffect;nextEffect=Effect.APPLIED;
        if(effect==Effect.UNKNOWN)return new Reply(order,Effect.UNKNOWN,null);
        if(order.kind==Kind.START){
            Preflight p=preflight();
            if(effect==Effect.NO_EFFECT||!p.admissible()||p.version!=order.expectedVersion||!order.key.environment.equals(p.environment))
                return new Reply(order,Effect.NO_EFFECT,null);
            if(lease!=null)throw new AssertionError("second fixture lease");
            lease=new Lease(order.key,"fixture-owner-"+(++leaseSerial));starts++;
            restitutionInputs(false);
            setObservation(Guard.STARTING,Route.NATIVE,YES,NO,0,null);
        }else{
            if(effect==Effect.NO_EFFECT||observed==null||observed.version!=order.expectedVersion
                ||!observed.owns(order.lease)||observed.integrity!=YES||!Objects.equals(lease,order.lease))
                return new Reply(order,Effect.NO_EFFECT,null);
            if(restore!=null)throw new AssertionError("repeated fixture restoration");
            restore=order;restores++;change();
            recovery=new Readback(restore,version,environment,RecoveryState.PENDING,YES,YES,YES,
                UNKNOWN,UNKNOWN,NO,UNKNOWN,UNKNOWN,Ownership.OWN,Route.UNKNOWN);
        }
        if(throwAfterEffect){throwAfterEffect=false;throw new IllegalStateException("fixture reply lost");}
        if(wrongReply){wrongReply=false;return new Reply(order,Effect.APPLIED,new Lease(order.key,"foreign-owner"));}
        return new Reply(order,Effect.APPLIED,lease);
    }
    private void restitutionInputs(boolean clear){
        receipt=clear?YES:NO;gateAbsent=clear?YES:NO;owner=clear?Ownership.UNOWNED:Ownership.OWN;route=Route.NATIVE;
    }
    @Override public synchronized Observation observe(Lease expected){
        reads++;
        if(beforeObserve!=null&&--observeCountdown==0){Runnable hook=beforeObserve;beforeObserve=null;hook.run();}
        if(failObservation)throw new IllegalStateException("fixture observation unavailable");
        return observed;
    }
    @Override public synchronized Readback readback(Order expected){
        reads++;
        if(failReadback)throw new IllegalStateException("fixture readback unavailable");
        return recovery;
    }
    synchronized void setObservation(Guard guard,Route currentRoute,Proof connected,Proof gate,long generation,Video video){
        change();route=currentRoute;
        observed=new Observation(version,environment,lease,fresh,YES,ownershipVerified,connected,gate,parked,aaClear,YES,
            owner,currentRoute,guard,generation,video);
    }
    synchronized void ready(){setObservation(Guard.READY,Route.NATIVE,YES,YES,0,null);}
    synchronized Video video(long gen,long seq){return new Video(lease,gen,seq,Codec.H264,WIDTH,HEIGHT,YES,YES,YES,YES);}
    synchronized void live(long gen,long seq){setObservation(Guard.RUNNING,Route.OWN_PROJECTION,YES,YES,gen,video(gen,seq));}
    synchronized void disconnect(){setObservation(Guard.RUNNING,observed.route,NO,observed.gate,observed.activeGeneration,observed.video);}
    synchronized void override(Observation value){observed=value;version=Math.max(version,value.version);}
    synchronized Observation observation(){return observed;}
    synchronized Order restoreOrder(){return restore;}
    synchronized void complete(){
        if(restore==null)throw new AssertionError("restore not requested");
        change();
        recovery=new Readback(restore,version,environment,RecoveryState.COMPLETE,YES,YES,YES,YES,YES,YES,YES,YES,Ownership.UNOWNED,Route.NATIVE);
        lease=null;observed=null;restore=null;restitutionInputs(true);
    }
    synchronized void override(Readback value){recovery=value;version=Math.max(version,value.version);}
    synchronized Readback recovery(){return recovery;}
}
