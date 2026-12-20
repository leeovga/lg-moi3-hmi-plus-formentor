package moi3.performance.carplaycontract;

import java.nio.file.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;
import static moi3.performance.carplaycontract.ReceiverContract.*;
import static moi3.performance.carplaycontract.GuidanceProtection.*;

public final class GuidanceProtectionTest {
    private static Path root;
    private static int cases,checks;
    private interface Checked {void run()throws Exception;}
    private static void test(String name,Checked action)throws Exception{
        try{action.run();cases++;System.out.println("PASS "+name);}catch(Throwable e){throw new AssertionError(name,e);}
    }
    private static void check(boolean value,String what){if(!value)throw new AssertionError(what);checks++;}
    private static final class Harness implements AutoCloseable{
        final FixtureReceiver b;
        final OfflineReceiverAdapter a;
        final RecoveryJournal j;
        final AsyncSessionMailbox box;
        long sequence;
        Harness(Transport t)throws Exception{
            b=new FixtureReceiver(t);a=new OfflineReceiverAdapter(b,"guidance-fixture",()->100L,1000,1000);
            j=RecoveryJournal.createFixture(Files.createTempDirectory(root,"guidance-"));
            box=new AsyncSessionMailbox(new DurableSessionGate(a,j.store()),()->100L,100);
        }
        void pump(){if(!box.pump())throw new AssertionError("worker cycle");}
        Snapshot snapshot(){return box.read();}
        void request(Action action){box.submit(new Request(new RequestId("guidance-ui",++sequence),action,snapshot()));pump();}
        void start()throws Exception{pump();check(snapshot().startAllowed(),"start eligible");request(Action.START);
            check(b.starts==1&&j.load().dirty(),"start persisted");}
        void live()throws Exception{start();b.ready();pump();b.live(1,1);pump();check(snapshot().phase==Phase.LIVE,"verified live");}
        void restore()throws Exception{b.complete();pump();check(!j.load().dirty()&&snapshot()!=null&&snapshot().source==Source.NATIVE,"verified recovery");}
        void locked()throws Exception{check(j.load().dirty()&&j.load().locked&&box.read()==null,"persistent fail closed");}
        public void close()throws Exception{box.closeUi();j.close();}
    }
    private static void noRoute(FixtureReceiver b){b.navigation=Navigation.NO_ROUTE;b.arrow=NO;b.distance=NO;b.maneuver=UNKNOWN;}
    private static void route(FixtureReceiver b){b.navigation=Navigation.ACTIVE_ROUTE;b.arrow=YES;b.distance=YES;b.maneuver=YES;}
    private static final String[] FAULTS={"missing sample","stale sample","unverified receiver freshness","unverified source","provider loss","instrument loss",
        "warning loss","occluded","arrow missing","distance missing","wrong maneuver","stale guidance","unknown navigation","foreign version",
        "absent-route stale arrow","absent-route stale distance"};
    private static void fault(FixtureReceiver b,String fault){
        switch(fault){
            case "missing sample":b.omitGuidance=true;break;
            case "stale sample":b.guidanceFresh=UNKNOWN;break;
            case "unverified receiver freshness":b.fresh=UNKNOWN;break;
            case "unverified source":b.independent=UNKNOWN;break;
            case "provider loss":b.provider=NO;break;
            case "instrument loss":b.instruments=NO;break;
            case "warning loss":b.warnings=UNKNOWN;break;
            case "occluded":b.unobscured=NO;break;
            case "arrow missing":b.arrow=NO;break;
            case "distance missing":b.distance=UNKNOWN;break;
            case "wrong maneuver":b.maneuver=NO;break;
            case "stale guidance":b.noStale=NO;break;
            case "unknown navigation":b.navigation=Navigation.UNKNOWN;break;
            case "foreign version":b.guidanceVersionOffset=1;break;
            case "absent-route stale arrow":noRoute(b);b.arrow=YES;break;
            case "absent-route stale distance":noRoute(b);b.distance=YES;break;
            default:throw new AssertionError(fault);
        }
    }
    private static void reset(FixtureReceiver b){
        b.omitGuidance=false;b.fresh=YES;b.guidanceFresh=YES;b.independent=YES;b.provider=YES;b.instruments=YES;b.warnings=YES;
        b.unobscured=YES;b.noStale=YES;b.guidanceVersionOffset=0;route(b);
    }
    private static Observation withEvidence(Observation o,Evidence evidence,long v){
        return new Observation(v,o.environment,o.lease,o.fresh,o.identityVerified,o.ownershipVerified,o.linkConnected,o.gate,
            o.parked,o.aaClear,o.integrity,o.owner,o.route,o.guard,o.activeGeneration,o.video,evidence);
    }
    private static Evidence evidence(FixtureReceiver b,Stage stage,Environment e,Lease l,long v,long serial){
        return b.guidance(stage,e,l,v,serial);
    }
    public static void main(String[] args)throws Exception{
        root=Paths.get(args[0]);
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            test(t+" route start/change/cancel, no street name necessary",()->{
                try(Harness h=new Harness(t)){
                    noRoute(h.b);h.live();
                    route(h.b);h.b.live(1,2);h.pump();check(h.snapshot().phase==Phase.LIVE,"new guidance valid");
                    h.b.live(1,3);h.pump();check(h.snapshot().phase==Phase.LIVE,"next current maneuver valid");
                    noRoute(h.b);h.b.live(1,4);h.pump();check(h.snapshot().phase==Phase.LIVE,"no route verified");
                    h.request(Action.STOP);h.restore();check(h.b.restores==1,"one restoration");
                }
            });
            for(String f:FAULTS){
                test(t+" admission "+f,()->{
                    try(Harness h=new Harness(t)){
                        fault(h.b,f);h.pump();check(h.snapshot()!=null&&!h.snapshot().startAllowed(),"no start");
                        check(h.b.startCalls==0&&!h.j.load().dirty(),"no effect or dirty journal");
                    }
                });
                test(t+" active "+f,()->{
                    try(Harness h=new Harness(t)){
                        h.live();fault(h.b,f);h.b.live(1,2);h.pump();
                        // Lost global freshness means owner is also unverified: no effect.
                        if(f.equals("unverified receiver freshness")){h.locked();check(h.b.restores==0,"no destructive recovery");return;}
                        check(h.snapshot()!=null&&h.snapshot().phase==Phase.RESTORING&&h.b.restores==1,"one owned restore");
                        h.pump();check(h.j.load().dirty(),"pending no receipt");
                        reset(h.b);h.restore();check(h.b.restores==1,"no retry");
                    }
                });
                test(t+" restoration "+f,()->{
                    try(Harness h=new Harness(t)){
                        h.live();h.request(Action.STOP);fault(h.b,f);h.b.complete();h.pump();h.locked();
                        check(h.b.restores==1,"no second restore");
                    }
                });
            }
            test(t+" guidance lost between admission and START condition",()->{
                try(Harness h=new Harness(t)){
                    h.pump();h.b.beforeApply=()->{h.b.arrow=NO;h.b.change();};
                    h.request(Action.START);check(h.b.starts==0&&h.b.startCalls==1,"conditional rejection");
                    check(!h.j.load().dirty(),"no native effect");check(!h.snapshot().startAllowed(),"no repeat");
                }
            });
            test(t+" false stage, foreign identity, foreign lease and wrong restore serial",()->{
                try(Harness h=new Harness(t)){
                    h.live();Observation o=h.b.observation();
                    Environment other=FixtureReceiver.env(t==Transport.WIRED?Transport.WIRELESS:Transport.WIRED);
                    Lease foreign=new Lease(o.lease.key,"other-fixture-owner");long v=o.version;
                    check(!evidence(h.b,Stage.BASELINE,o.environment,null,v,0).valid(Stage.ACTIVE,o.environment,o.lease,v,0),"wrong stage");
                    check(!evidence(h.b,Stage.ACTIVE,other,o.lease,v,0).valid(Stage.ACTIVE,o.environment,o.lease,v,0),"wrong environment");
                    check(!evidence(h.b,Stage.ACTIVE,o.environment,foreign,v,0).valid(Stage.ACTIVE,o.environment,o.lease,v,0),"wrong lease");
                    check(!evidence(h.b,Stage.RESTORED,o.environment,o.lease,v,8).valid(Stage.RESTORED,o.environment,o.lease,v,9),"wrong order");
                    // Changed proof at same version is equivocation, not a basis for a restore.
                    h.b.arrow=NO;h.b.override(withEvidence(o,evidence(h.b,Stage.ACTIVE,o.environment,o.lease,v,0),v));
                    h.pump();h.locked();check(h.b.restoreCalls==0,"no effect on inconsistent snapshot");
                }
            });
            test(t+" recovery evidence for another restore cannot clear journal",()->{
                try(Harness h=new Harness(t)){
                    h.live();h.request(Action.STOP);h.b.complete();Readback r=h.b.recovery();
                    Evidence wrong=evidence(h.b,Stage.RESTORED,r.environment,r.restore.lease,r.version,r.restore.serial+1);
                    h.b.override(new Readback(r.restore,r.version,r.environment,r.state,r.fresh,r.identityVerified,
                        r.afterRestore,r.guardStopped,r.receiverReleased,r.receiptClear,r.othersUnchanged,r.gateAbsent,r.owner,r.route,wrong));
                    h.pump();h.locked();check(h.b.restores==1,"no new restore");
                }
            });
            test(t+" disconnect while route active and verified no route after restore",()->{
                try(Harness h=new Harness(t)){
                    h.live();h.b.disconnect();h.pump();check(h.snapshot().phase==Phase.RESTORING,"disconnect");
                    noRoute(h.b);h.restore();check(h.b.restores==1,"recovered with no route");
                }
            });
        }
        System.out.println("GUIDANCE: "+cases+" cases, "+checks+" checks; all synthetic.");
    }
}
