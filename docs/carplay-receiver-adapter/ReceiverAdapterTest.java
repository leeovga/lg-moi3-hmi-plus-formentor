package moi3.performance.carplaycontract;

import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;
import static moi3.performance.carplaycontract.ReceiverContract.*;
import static moi3.performance.carplaycontract.RecoveryJournal.Mode;

public final class ReceiverAdapterTest {
    private static Path root;
    private static int cases,checks;
    private interface Checked{void run()throws Exception;}
    private static void test(String name,Checked action)throws Exception{
        try{action.run();cases++;System.out.println("PASS "+name);}catch(Throwable e){throw new AssertionError(name,e);}
    }
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    private static void rejected(Checked action)throws Exception{
        try{action.run();}catch(IllegalArgumentException|IllegalStateException|IOException expected){checks++;return;}
        throw new AssertionError("expected rejection");
    }
    private static Path dir()throws IOException{return Files.createTempDirectory(root,"receiver-");}
    private static final class Harness implements AutoCloseable{
        final Path directory=dir();
        final FixtureReceiver backend;
        final OfflineReceiverAdapter adapter;
        final AtomicLong clock=new AtomicLong(100);
        RecoveryJournal journal;
        AsyncSessionMailbox box;
        long sequence;
        Harness(Transport transport)throws IOException{
            backend=new FixtureReceiver(transport);adapter=new OfflineReceiverAdapter(backend,"fixture-manager",clock::get,1000,1000);
            journal=RecoveryJournal.createFixture(directory);install();pump();
        }
        void install(){box=new AsyncSessionMailbox(new DurableSessionGate(adapter,journal.store()),clock::get,100);}
        void pump(){if(!box.pump())throw new AssertionError("worker cycle");}
        Snapshot snapshot(){return box.read();}
        void request(Action a){box.submit(new Request(new RequestId("ui-fixture",++sequence),a,snapshot()));pump();}
        void start()throws IOException{request(Action.START);check(backend.starts==1&&journal.load().mode==Mode.BOUND,"accepted START persisted");}
        void live()throws IOException{start();backend.ready();pump();backend.live(1,1);pump();check(snapshot().source==Source.CARPLAY,"live proof");}
        void restore()throws IOException{backend.complete();pump();check(!journal.load().dirty()&&snapshot()!=null&&snapshot().source==Source.NATIVE,"verified restore");}
        void restart()throws IOException{box.closeUi();journal.close();journal=RecoveryJournal.open(directory);install();pump();}
        void locked()throws IOException{
            check(box.status()==LocalStatus.RECOVERY_REQUIRED&&box.read()==null,"local lock with no source");
            check(journal.load().locked&&journal.load().dirty(),"persistent lock");
        }
        @Override public void close()throws IOException{box.closeUi();journal.close();}
    }
    private static Capabilities cap(Scope scope,int missing){
        Proof[] p={YES,YES,YES,YES,YES,YES,YES,YES,YES,YES,YES};
        if(missing>=0)p[missing]=UNKNOWN;
        return new Capabilities(scope,p[0],p[1],p[2],p[3],p[4],p[5],p[6],p[7],p[8],p[9],p[10]);
    }
    private static Environment alterEnv(Environment e,String field){
        Surface s=e.surface;
        switch(field){
            case "platform":return new Environment(e.boot,"foreign",e.profile,e.train,e.hmi,e.inventory,s,e.transport);
            case "profile":return new Environment(e.boot,e.platform,"other",e.train,e.hmi,e.inventory,s,e.transport);
            case "train":return new Environment(e.boot,e.platform,e.profile,"other",e.hmi,e.inventory,s,e.transport);
            case "hmi":return new Environment(e.boot,e.platform,e.profile,e.train,"other",e.inventory,s,e.transport);
            case "boot":return new Environment("other-boot",e.platform,e.profile,e.train,e.hmi,e.inventory,s,e.transport);
            case "inventory":return new Environment(e.boot,e.platform,e.profile,e.train,e.hmi,"other-inventory",s,e.transport);
            case "transport":return new Environment(e.boot,e.platform,e.profile,e.train,e.hmi,e.inventory,s,e.transport==Transport.WIRED?Transport.WIRELESS:Transport.WIRED);
            case "unknownTransport":return new Environment(e.boot,e.platform,e.profile,e.train,e.hmi,e.inventory,s,Transport.UNKNOWN);
            case "uuid":s=new Surface("00000000-0000-0000-0000-000000000034",s.id,s.display,s.width,s.height,s.unique,s.detailVerified);break;
            case "id":s=new Surface(s.uuid,"bad",s.display,s.width,s.height,s.unique,s.detailVerified);break;
            case "display":s=new Surface(s.uuid,s.id,"other-display",s.width,s.height,s.unique,s.detailVerified);break;
            case "width":s=new Surface(s.uuid,s.id,s.display,640,s.height,s.unique,s.detailVerified);break;
            case "height":s=new Surface(s.uuid,s.id,s.display,s.width,720,s.unique,s.detailVerified);break;
            case "unique":s=new Surface(s.uuid,s.id,s.display,s.width,s.height,NO,s.detailVerified);break;
            case "detail":s=new Surface(s.uuid,s.id,s.display,s.width,s.height,s.unique,UNKNOWN);break;
            default:throw new AssertionError(field);
        }
        return new Environment(e.boot,e.platform,e.profile,e.train,e.hmi,e.inventory,s,e.transport);
    }
    private static Observation obs(Observation o,long version,Environment e,Lease l,Proof fresh,Proof identity,Proof owned,
                                   Ownership owner,Route route,Proof gate,Guard guard,long gen,Video v,Proof integrity){
        return new Observation(version,e,l,fresh,identity,owned,o.linkConnected,gate,o.parked,o.aaClear,integrity,owner,route,guard,gen,v);
    }
    private static Readback readback(Readback r,Order order,long version,RecoveryState state,Environment e,int lost){
        Proof[] p={YES,YES,YES,YES,YES,YES,YES,YES};
        if(lost>=0)p[lost]=UNKNOWN;
        return new Readback(order,version,e,state,p[0],p[1],p[2],p[3],p[4],p[5],p[6],p[7],Ownership.UNOWNED,Route.NATIVE);
    }
    private static void waitPhase(LocalPort port,Phase expected)throws InterruptedException{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(System.nanoTime()<deadline){
            Snapshot s=port.read();if(s!=null&&s.phase==expected){checks++;return;}Thread.sleep(2);
        }throw new AssertionError("expected phase "+expected);
    }
    public static void main(String[] args)throws Exception{
        root=Paths.get(args[0]);
        java.util.List<String> parserEvents=Files.readAllLines(Paths.get(args[1]),java.nio.charset.StandardCharsets.US_ASCII);
        test("default unavailable port cannot authorize START or native effects",()->{
            OfflineReceiverAdapter adapter=new OfflineReceiverAdapter(new FixtureReceiver.Unavailable(),"unavailable-fixture",()->100L,1000,1000);
            try(RecoveryJournal j=RecoveryJournal.createFixture(dir())){
                AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(adapter,j.store()),()->100L,100);
                box.pump();Snapshot s=box.read();
                check(s!=null&&s.phase==Phase.UNAVAILABLE&&s.source==Source.UNKNOWN&&!s.startAllowed(),"no native proof");
                MenuSessionBridge ui=new MenuSessionBridge(box,"unavailable-ui");ui.refresh();
                check(ui.setPreference(true)&&!ui.askStart()&&!ui.askStop(),"no start or stop");
                check(!j.load().dirty(),"clean stays clean");
            }
        });
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            test(t+" end-to-end V2 menu, journal, adapter and verified presentation",()->{
                try(Harness h=new Harness(t)){
                    MenuSessionBridge ui=new MenuSessionBridge(h.box,"menu-client");ui.refresh();
                    check(ui.setPreference(true)&&ui.askStart()&&ui.confirmStart(),"manual start queued");
                    check(ui.view().localStatus==LocalStatus.COMMAND_PENDING,"pending local observation");
                    h.pump();check(ui.refresh().phase==Phase.STARTING&&ui.view().transport==t,"independent start readback");
                    Binding binding=h.snapshot().binding;
                    check(h.snapshot().disposition.binding.equals(binding)&&h.journal.load().transport==t,"correlated V2 ack");
                    h.backend.ready();h.pump();check(ui.refresh().source==Source.NATIVE,"ready is native");
                    h.backend.live(1,1);h.pump();check(ui.refresh().source==Source.CARPLAY&&ui.view().transport==t,"verified synthetic frame");
                    check(ui.askStop()&&ui.confirmStop(),"stop queued");
                    h.pump();check(ui.refresh().phase==Phase.RESTORING&&ui.view().source==Source.UNKNOWN,"no stale video");
                    check(h.journal.load().mode==Mode.STOP_PENDING&&h.backend.restores==1,"one restore and journal pending");
                    h.pump();check(h.journal.load().dirty(),"pending readback not receipt");
                    h.restore();check(ui.refresh().phase==Phase.IDLE&&ui.view().source==Source.NATIVE,"readback synthesizes receipt");
                    check(h.backend.starts==1&&h.backend.restores==1&&h.backend.startCalls==1&&h.backend.restoreCalls==1,"exactly two conditionals");
                }
            });
            test(t+" 25 serialized connect/disconnect/recovery cycles",()->{
                try(Harness h=new Harness(t)){
                    SetTracker identities=new SetTracker();
                    for(int i=0;i<25;i++){
                        h.request(Action.START);Snapshot s=h.snapshot();
                        check(s!=null&&s.phase==Phase.STARTING&&identities.add(s.binding),"unique session");
                        h.backend.ready();h.pump();h.backend.live(1,1);h.pump();
                        check(h.snapshot().source==Source.CARPLAY,"frame");
                        h.backend.disconnect();h.pump();check(h.snapshot().phase==Phase.RESTORING,"disconnect restore");
                        h.restore();h.pump();check(h.snapshot().phase==Phase.ERROR,"error restored permits explicit new start");
                    }
                    check(h.backend.starts==25&&h.backend.restores==25&&h.backend.startCalls==25&&h.backend.restoreCalls==25,"no automatic retry");
                }
            });
            for(Phase phase:new Phase[]{Phase.STARTING,Phase.READY,Phase.LIVE}){
                test(t+" disconnect at "+phase+" restores only known owner",()->{
                    try(Harness h=new Harness(t)){
                        h.start();if(phase!=Phase.STARTING){h.backend.ready();h.pump();}
                        if(phase==Phase.LIVE){h.backend.live(1,1);h.pump();}
                        h.backend.disconnect();h.pump();check(h.snapshot().phase==Phase.RESTORING&&h.backend.restores==1,"restore once");
                        h.restore();check(h.backend.restoreCalls==1,"no retry");
                    }
                });
            }
            test(t+" dirty journal reopened while LIVE does not publish or send",()->{
                try(Harness h=new Harness(t)){
                    h.live();h.restart();MenuSessionBridge ui=new MenuSessionBridge(h.box,"reopened");
                    check(ui.refresh().phase==Phase.RECOVERY_REQUIRED&&!ui.askStart()&&!ui.askStop(),"dirty restart blocked");
                    check(h.backend.startCalls==1&&h.backend.restoreCalls==0,"no speculative stop");
                    h.backend.disconnect();h.pump();check(h.box.read()==null&&h.journal.load().dirty(),"only same owner's manager restores");
                    h.restore();check(ui.refresh().source==Source.NATIVE&&h.backend.restoreCalls==1,"verified receipt unlocks");
                }
            });
        }
        for(int i=0;i<11;i++){
            final int missing=i;
            test("missing capability "+missing+" blocks matching transport",()->{
                Transport t=missing==10?Transport.WIRELESS:Transport.WIRED;
                try(Harness h=new Harness(t)){
                    h.backend.caps=cap(Scope.FIXTURE_ONLY,missing);h.backend.change();h.pump();
                    check(h.snapshot()!=null&&!h.snapshot().startAllowed()&&h.backend.startCalls==0,"independent capability mandatory");
                    check(!h.journal.load().dirty(),"clean marker");
                }
            });
        }
        test("unavailable scope with all positive flags remains blocked",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.backend.caps=cap(Scope.UNAVAILABLE,-1);h.backend.change();h.pump();
                check(!h.snapshot().startAllowed()&&h.backend.startCalls==0,"no authority from flags alone");
            }
        });
        for(String field:new String[]{"platform","profile","train","hmi","id","display","width","height","unique","detail","unknownTransport"}){
            test("unsupported preflight "+field+" never authorizes",()->{
                try(Harness h=new Harness(Transport.WIRED)){
                    h.backend.environment=alterEnv(h.backend.environment,field);h.backend.change();h.pump();
                    check(h.snapshot()!=null&&!h.snapshot().startAllowed()&&h.backend.startCalls==0,"profile/surface gate");
                    check(!h.journal.load().dirty(),"no journaled intent");
                }
            });
        }
        test("noncanonical UUID rejected at boundary",()->{
            rejected(()->new Surface("1-1-1-1-1",SURFACE_ID,DISPLAY,WIDTH,HEIGHT,YES,YES));
            rejected(()->new Surface("AAAAAAAA-0000-0000-0000-000000000033",SURFACE_ID,DISPLAY,WIDTH,HEIGHT,YES,YES));
        });
        test("independent ownership, transport, stationarity and AA proof required",()->{
            for(int i=0;i<5;i++)try(Harness h=new Harness(Transport.WIRED)){
                if(i==0)h.backend.ownershipVerified=UNKNOWN;
                if(i==1)h.backend.transportVerified=UNKNOWN;
                if(i==2)h.backend.parked=NO;
                if(i==3)h.backend.aaClear=NO;
                if(i==4)h.backend.fresh=UNKNOWN;
                h.backend.change();h.pump();check(!h.snapshot().startAllowed()&&h.backend.startCalls==0,"no affirmative proof");
                check(h.snapshot().source!=Source.CARPLAY,"no fake projection");
            }
        });
        test("existing receipt, gate or foreign owner blocks CLEAN before dispatch",()->{
            for(int i=0;i<3;i++)try(Harness h=new Harness(Transport.WIRED)){
                if(i==0)h.backend.receipt=NO;if(i==1)h.backend.gateAbsent=NO;if(i==2)h.backend.owner=Ownership.FOREIGN;
                h.backend.change();h.pump();h.locked();check(h.backend.startCalls==0&&h.backend.restoreCalls==0,"no foreign changes");
            }
        });
        test("preflight revision equivocation blocks even without pending command",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.backend.parked=NO; // deliberately no version advance
                h.pump();h.locked();check(h.backend.startCalls==0,"no effect");
            }
        });
        test("changed transport invalidates consent and never silently switches",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                MenuSessionBridge ui=new MenuSessionBridge(h.box,"row-client");ui.refresh();
                check(ui.setPreference(true)&&ui.askStart(),"confirmed against old binding context");
                h.backend.environment=alterEnv(h.backend.environment,"transport");h.backend.change();h.pump();
                check(!ui.confirmStart()&&h.backend.startCalls==0,"old confirmation canceled");
                check(ui.askStart()&&ui.confirmStart(),"new consent");h.pump();
                check(ui.refresh().transport==Transport.WIRELESS&&h.backend.starts==1,"new transport explicitly started");
            }
        });
        test("preflight recheck inside conditional START rejects a race without effect",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.backend.beforeApply=()->{h.backend.parked=NO;h.backend.change();};
                h.request(Action.START);
                check(h.backend.startCalls==1&&h.backend.starts==0,"atomic revalidation prevented effect");
                check(h.snapshot()!=null&&h.snapshot().disposition.outcome==Outcome.REJECTED&&!h.journal.load().dirty(),"safe no-effect rejection");
                check(!h.snapshot().startAllowed(),"parked proof lost");
            }
        });
        test("preflight changes to foreign owner inside START reject without false clear",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.backend.beforeApply=()->{h.backend.owner=Ownership.FOREIGN;h.backend.change();};
                h.request(Action.START);h.locked();check(h.backend.starts==0&&h.backend.restoreCalls==0,"no foreign mutation");
            }
        });
        test("START unknown delivery or lost applied reply never replayed",()->{
            for(boolean applied:new boolean[]{false,true})try(Harness h=new Harness(Transport.WIRED)){
                if(applied)h.backend.throwAfterEffect=true;else h.backend.nextEffect=Effect.UNKNOWN;
                h.request(Action.START);h.locked();h.restart();h.locked();
                check(h.backend.startCalls==1&&h.backend.starts==(applied?1:0)&&h.backend.restoreCalls==0,"no inferred rollback");
            }
        });
        test("START applied reply without correlated independent lease proof blocks",()->{
            for(boolean wrong:new boolean[]{false,true})try(Harness h=new Harness(Transport.WIRED)){
                if(wrong)h.backend.wrongReply=true;else h.backend.failObservation=true;
                h.request(Action.START);h.locked();check(h.backend.starts==1&&h.backend.restoreCalls==0,"unverified identity never restored");
            }
        });
        test("explicit START no effect only clears positively native route",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.backend.nextEffect=Effect.NO_EFFECT;h.request(Action.START);
                check(h.snapshot().disposition.outcome==Outcome.REJECTED&&!h.journal.load().dirty(),"proved no effect");
                check(h.backend.startCalls==1&&h.backend.starts==0,"zero effects");
            }
        });
        for(String field:new String[]{"boot","uuid","inventory","transport","lease","ownership","identity","freshness","foreignRoute","integrity","regression","equivocation"}){
            test("active "+field+" conflict blocks without dispatch to unknown owner",()->{
                try(Harness h=new Harness(Transport.WIRELESS)){
                    h.live();Observation o=h.backend.observation();
                    Environment e=o.environment;Lease l=o.lease;Proof fresh=YES,identity=YES,owned=YES,integrity=YES;
                    Ownership owner=Ownership.OWN;Route route=o.route;long rev=o.version+1;Proof gate=YES;
                    if(field.equals("boot")||field.equals("uuid")||field.equals("inventory")||field.equals("transport"))e=alterEnv(e,field);
                    if(field.equals("lease"))l=new Lease(o.lease.key,"foreign-owner");
                    if(field.equals("ownership"))owned=UNKNOWN;if(field.equals("identity"))identity=NO;
                    if(field.equals("freshness"))fresh=UNKNOWN;if(field.equals("foreignRoute"))route=Route.OTHER;
                    if(field.equals("integrity"))integrity=UNKNOWN;if(field.equals("regression"))rev=o.version-1;
                    if(field.equals("equivocation")){rev=o.version;gate=NO;}
                    h.backend.override(obs(o,rev,e,l,fresh,identity,owned,owner,route,gate,o.guard,o.activeGeneration,o.video,integrity));
                    h.pump();h.locked();check(h.backend.restoreCalls==0,"no restore against uncertain identity");
                }
            });
        }
        test("READY stays native despite valid byte/presentation evidence on native route",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.start();h.backend.setObservation(Guard.RUNNING,Route.NATIVE,YES,YES,1,h.backend.video(1,1));h.pump();
                check(h.snapshot().phase==Phase.READY&&h.snapshot().source==Source.NATIVE&&h.snapshot().liveEvidence==NO,"route is independent");
            }
        });
        for(String field:new String[]{"configured","idr","presented","fresh","codec","width","height","foreignLease","generation","frameSequence","gate","guard","activeGeneration"}){
            test("projected map loses "+field+" evidence and restores exactly once",()->{
                try(Harness h=new Harness(Transport.WIRED)){
                    h.live();Observation o=h.backend.observation();
                    Proof configured=YES,idr=YES,presented=YES,fresh=YES,gate=YES;
                    Codec codec=Codec.H264;int w=WIDTH,ht=HEIGHT;Lease lease=o.lease;
                    long gen=1,seq=2,activeGen=1;Guard guard=Guard.RUNNING;
                    if(field.equals("configured"))configured=NO;if(field.equals("idr"))idr=UNKNOWN;
                    if(field.equals("presented"))presented=NO;if(field.equals("fresh"))fresh=UNKNOWN;
                    if(field.equals("codec"))codec=Codec.UNKNOWN;if(field.equals("width"))w=1279;if(field.equals("height"))ht=481;
                    if(field.equals("foreignLease"))lease=new Lease(o.lease.key,"foreign-video");
                    if(field.equals("generation"))gen=2;if(field.equals("frameSequence"))seq=0;if(field.equals("gate"))gate=NO;
                    if(field.equals("guard"))guard=Guard.FAILED;if(field.equals("activeGeneration"))activeGen=0;
                    Video video=new Video(lease,gen,seq,codec,w,ht,configured,idr,presented,fresh);
                    h.backend.override(obs(o,o.version+1,o.environment,o.lease,YES,YES,YES,Ownership.OWN,Route.OWN_PROJECTION,gate,guard,activeGen,video,YES));
                    h.pump();check(h.snapshot().phase==Phase.RESTORING&&h.snapshot().source==Source.UNKNOWN,"not live");
                    h.restore();check(h.backend.restoreCalls==1,"one restoration");
                }
            });
        }
        test("regressing frame sequence in same generation is not fresh presentation",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();h.backend.live(2,7);h.pump();check(h.snapshot().source==Source.CARPLAY,"new positive generation");
                h.backend.live(2,6);h.pump();check(h.snapshot().phase==Phase.RESTORING,"old frame rejected");h.restore();
            }
        });
        test("new generation without independently presented IDR does not retain LIVE",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();h.backend.setObservation(Guard.RUNNING,Route.OWN_PROJECTION,YES,YES,2,null);h.pump();
                check(h.snapshot().phase==Phase.RESTORING,"prior video not reused");h.restore();
            }
        });
        test("loss of movement/AA admission restores only current owned route",()->{
            for(boolean aa:new boolean[]{false,true})try(Harness h=new Harness(Transport.WIRED)){
                h.live();if(aa)h.backend.aaClear=NO;else h.backend.parked=NO;
                h.backend.live(1,2);h.pump();check(h.snapshot().phase==Phase.RESTORING,"experimental parked policy");h.restore();
            }
        });
        test("autonomous disconnect racing explicit STOP yields one restoration and correlated rejection",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();h.backend.observeCountdown=2;h.backend.beforeObserve=h.backend::disconnect;
                h.request(Action.STOP);
                check(h.snapshot()!=null&&h.snapshot().phase==Phase.RESTORING&&h.snapshot().disposition.action==Action.STOP
                    &&h.snapshot().disposition.outcome==Outcome.REJECTED,"no-effect stop correlated");
                check(h.backend.restoreCalls==1&&h.journal.load().mode==Mode.STOP_PENDING,"one autonomous restore");
                h.restore();check(h.backend.restoreCalls==1,"receipt clears pending stop without replay");
            }
        });
        test("same native-clear preflight changes during manager revalidation reject START without receiver call",()->{
            try(Harness h=new Harness(Transport.WIRELESS)){
                h.backend.preflightCountdown=2;h.backend.beforePreflight=()->{h.backend.parked=NO;h.backend.change();};
                h.request(Action.START);
                check(h.snapshot()!=null&&h.snapshot().disposition.outcome==Outcome.REJECTED&&!h.journal.load().dirty(),"correlated no-effect");
                check(h.backend.startCalls==0,"no backend conditional call");
            }
        });
        test("manual STOP revalidation race rejects without speculative restoration",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();h.backend.beforeApply=()->{
                    Observation o=h.backend.observation();
                    h.backend.override(obs(o,o.version+1,o.environment,o.lease,YES,YES,UNKNOWN,Ownership.FOREIGN,Route.OTHER,YES,o.guard,o.activeGeneration,o.video,YES));
                };
                h.request(Action.STOP);h.locked();check(h.backend.restoreCalls==1&&h.backend.restores==0,"conditional restore returned no effect");
            }
        });
        test("manual STOP explicit no-effect allows new explicit request, never retry",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();h.backend.nextEffect=Effect.NO_EFFECT;h.request(Action.STOP);
                check(h.snapshot()!=null&&h.snapshot().disposition.outcome==Outcome.REJECTED&&h.journal.load().mode==Mode.BOUND,"still owned");
                h.pump();check(h.backend.restoreCalls==1&&h.backend.restores==0,"no automatic repeat");
                h.request(Action.STOP);h.restore();check(h.backend.restoreCalls==2&&h.backend.restores==1,"manual retry only");
            }
        });
        test("automatic restore no-effect or lost reply latches; no repeat",()->{
            for(boolean applied:new boolean[]{false,true})try(Harness h=new Harness(Transport.WIRELESS)){
                h.live();if(applied)h.backend.throwAfterEffect=true;else h.backend.nextEffect=Effect.NO_EFFECT;
                h.backend.disconnect();h.pump();h.locked();h.pump();check(h.backend.restoreCalls==1&&h.backend.restores==(applied?1:0),"single attempt");
            }
        });
        for(int i=0;i<8;i++){
            final int lost=i;
            test("recovery readback missing proof "+lost+" retains journal",()->{
                try(Harness h=new Harness(Transport.WIRED)){
                    h.live();h.request(Action.STOP);Readback r=h.backend.recovery();
                    h.backend.override(readback(r,r.restore,r.version+1,RecoveryState.COMPLETE,r.environment,lost));
                    h.pump();h.locked();h.restart();h.locked();check(h.backend.restoreCalls==1,"no restore replay");
                }
            });
        }
        for(String wrong:new String[]{"order","boot","uuid","transport","causality","timeout","equivocation","foreignOwner","foreignRoute"}){
            test("recovery "+wrong+" cannot produce receipt",()->{
                try(Harness h=new Harness(Transport.WIRELESS)){
                    h.start();h.request(Action.STOP);Readback r=h.backend.recovery();h.pump(); // remember pending
                    Environment e=r.environment;Order order=r.restore;long ver=r.version+1;RecoveryState state=RecoveryState.COMPLETE;
                    Ownership owner=Ownership.UNOWNED;Route route=Route.NATIVE;
                    if(wrong.equals("order"))order=new Order(order.serial+1,Kind.RESTORE,order.key,order.lease,order.expectedVersion);
                    if(wrong.equals("boot")||wrong.equals("uuid")||wrong.equals("transport"))e=alterEnv(e,wrong);
                    if(wrong.equals("causality"))ver=order.expectedVersion;
                    if(wrong.equals("timeout"))state=RecoveryState.FAILED;if(wrong.equals("equivocation"))ver=r.version;
                    if(wrong.equals("foreignOwner"))owner=Ownership.FOREIGN;if(wrong.equals("foreignRoute"))route=Route.OTHER;
                    h.backend.override(new Readback(order,ver,e,state,YES,YES,YES,YES,YES,YES,YES,YES,owner,route));
                    h.pump();h.locked();check(h.backend.restoreCalls==1,"no receipt or repeat");
                }
            });
        }
        test("restart of manager with old owned lease cannot adopt it",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();h.box.closeUi();h.journal.close();h.journal=RecoveryJournal.open(h.directory);
                OfflineReceiverAdapter other=new OfflineReceiverAdapter(h.backend,"new-manager",h.clock::get,1000,1000);
                AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(other,h.journal.store()),h.clock::get,100);
                box.pump();check(box.status()==LocalStatus.RECOVERY_REQUIRED&&box.read()==null&&h.journal.load().locked,"new incarnation blocked");
                check(h.backend.startCalls==1&&h.backend.restoreCalls==0,"no old-owner effect");
            }
        });
        test("callback from prior wired lease cannot be substituted for a new wireless lease",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();Observation old=h.backend.observation();h.backend.disconnect();h.pump();h.restore();
                h.backend.environment=alterEnv(h.backend.environment,"transport");h.backend.change();h.pump();h.request(Action.START);
                check(h.snapshot().binding.transport==Transport.WIRELESS&&!h.snapshot().binding.equals(old.lease.key.binding),"new independent lease");
                h.backend.override(old);h.pump();h.locked();check(h.backend.restores==1,"no restoration of old identity");
            }
        });
        for(Phase phase:new Phase[]{Phase.STARTING,Phase.READY}){
            test("fixture watchdog "+phase+" deadline restores only scoped lease",()->{
                try(Harness h=new Harness(Transport.WIRED)){
                    h.start();if(phase==Phase.READY){h.backend.ready();h.pump();}
                    h.clock.addAndGet(999);h.pump();check(h.snapshot().phase==phase,"not expired");
                    h.clock.incrementAndGet();h.pump();
                    check(h.snapshot().phase==Phase.RESTORING&&h.snapshot().reason==Reason.TIMEOUT&&h.backend.restoreCalls==1,"one conditional recovery");
                    h.restore();check(h.backend.restoreCalls==1,"no auto retry");
                }
            });
        }
        test("fixture restoration deadline latches even if a later readback is complete",()->{
            try(Harness h=new Harness(Transport.WIRELESS)){
                h.live();h.request(Action.STOP);h.clock.addAndGet(1000);h.pump();h.locked();
                h.backend.complete();h.pump();h.locked();check(h.backend.restoreCalls==1,"no retry or automatic unlock");
            }
        });
        test("monotonic clock regression during owned session latches without dispatch",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.live();h.clock.decrementAndGet();h.pump();h.locked();
                check(h.backend.restoreCalls==0,"unverified timing cannot authorize an effect");
            }
        });
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            test(t+" public C parser fixture to Java presentation evidence",()->{
                try(Harness h=new Harness(t)){
                    h.start();h.backend.ready();h.pump();
                    Lease lease=h.backend.lease;
                    VideoEvidenceTracker tracker=new VideoEvidenceTracker(lease);
                    check(parserEvents.size()==8,"actual C event trace");
                    for(int i=0;i<parserEvents.size();i++){
                        String[] parts=parserEvents.get(i).split(" ");long seq=Long.parseLong(parts[0]),gen=Long.parseLong(parts[1]);
                        VideoEvidenceTracker.Event event=VideoEvidenceTracker.Event.valueOf(parts[2]);
                        check(tracker.consume(lease,seq,gen,event)==(i!=7),"parser output accepted unless malformed");
                        check(tracker.evidence(lease,gen,seq,UNKNOWN,YES)==null,"no renderer confirmation, no proof");
                        if(event==VideoEvidenceTracker.Event.FIRST_IDR||event==VideoEvidenceTracker.Event.FRAME){
                            check(tracker.evidence(new Lease(lease.key,"wrong-renderer"),gen,seq,YES,YES)==null,"foreign renderer");
                            check(tracker.evidence(lease,gen,seq,YES,UNKNOWN)==null,"renderer freshness required");
                            check(tracker.evidence(lease,gen,seq-1,YES,YES)==null,"old frame rejected");
                            Video v=tracker.evidence(lease,gen,seq,YES,YES);
                            check(v!=null&&v.valid(lease,gen),"independent synthetic readback correlated");
                            // First generation reaches adapter LIVE only after
                            // the explicit invented renderer confirmation.
                            if(gen==1){h.backend.setObservation(Guard.RUNNING,Route.OWN_PROJECTION,YES,YES,gen,v);h.pump();
                                check(h.snapshot().source==Source.CARPLAY,"verified fixture projection");}
                        }else check(tracker.evidence(lease,gen,seq,YES,YES)==null,"config/skip/stop/error not a frame");
                    }
                    h.backend.setObservation(Guard.RUNNING,Route.OWN_PROJECTION,YES,YES,3,null);h.pump();
                    check(h.snapshot().phase==Phase.RESTORING,"corrupt parser cannot retain live");h.restore();
                }
            });
        }
        test("parser metadata equivocation/foreign generation cannot manufacture video evidence",()->{
            try(Harness h=new Harness(Transport.WIRED)){
                h.start();Lease l=h.backend.lease;VideoEvidenceTracker tracker=new VideoEvidenceTracker(l);
                check(tracker.consume(l,1,1,VideoEvidenceTracker.Event.CONFIG),"config");
                check(!tracker.consume(l,1,1,VideoEvidenceTracker.Event.FIRST_IDR),"repeated event latches");
                check(!tracker.consume(l,2,2,VideoEvidenceTracker.Event.CONFIG)&&tracker.evidence(l,2,2,YES,YES)==null,"fresh config cannot silently clear parser conflict");
            }
        });
        test("worker integration opens journal and closes UI while live without implicit stop",()->{
            Path d=dir();FixtureReceiver backend=new FixtureReceiver(Transport.WIRELESS);
            OfflineReceiverAdapter adapter=new OfflineReceiverAdapter(backend,"scheduled-fixture",System::nanoTime,TimeUnit.SECONDS.toNanos(10),TimeUnit.SECONDS.toNanos(10));
            OfflineSessionRuntime runtime=new OfflineSessionRuntime(adapter,()->RecoveryJournal.createFixture(d),
                System::nanoTime,TimeUnit.SECONDS.toNanos(2),10);
            try{
                waitPhase(runtime,Phase.IDLE);
                runtime.submit(new Request(new RequestId("scheduled-ui",1),Action.START,runtime.read()));waitPhase(runtime,Phase.STARTING);
                backend.ready();waitPhase(runtime,Phase.READY);backend.live(1,1);waitPhase(runtime,Phase.LIVE);
                runtime.close();check(runtime.observeLocal().status==LocalStatus.CLOSED,"no UI wait");
                runtime.awaitClosed(5,TimeUnit.SECONDS);
                try(RecoveryJournal j=RecoveryJournal.open(d)){check(j.load().mode==Mode.BOUND&&j.load().transport==Transport.WIRELESS,"lease persists");}
                check(backend.starts==1&&backend.restoreCalls==0,"no implicit stop");
            }finally{runtime.close();runtime.awaitClosed(5,TimeUnit.SECONDS);}
        });
        System.out.println("PASS "+cases+" receiver adapter scenarios; "+checks+" checks");
    }
    private static final class SetTracker {
        final java.util.Set<Binding> values=new java.util.HashSet<>();
        boolean add(Binding b){return values.add(b);}
    }
}
