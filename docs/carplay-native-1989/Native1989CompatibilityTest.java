package moi3.performance.carplaycontract;

import java.nio.file.*;
import java.util.*;
import static moi3.performance.carplaycontract.Native1989Compatibility.*;
import static moi3.performance.carplaycontract.ReceiverContract.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

public final class Native1989CompatibilityTest {
    private static final String BOOT="00000000-0000-0000-0000-000000000001", ID="aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
        OTHER="bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb", SHA=String.join("",Collections.nCopies(64,"a"));
    private static int cases,checks;
    interface Test{void run()throws Exception;}
    static void test(String name,Test f)throws Exception{f.run();cases++;System.out.println("PASS "+name);}
    static void check(boolean value,String why){if(!value)throw new AssertionError(why);checks++;}
    static Map<String,Object> map(Object... args){
        Map<String,Object> result=new LinkedHashMap<>();
        for(int i=0;i<args.length;i+=2)result.put((String)args[i],args[i+1]);
        return result;
    }
    static <T> Sample<T> s(Origin o,T value){return new Sample<>(o,BOOT,"round-1",99,value);}
    static class Fixture{
        Firmware fw=new Firmware(PLATFORM,PROFILE,TRAIN,HMI,SHA);
        Map<String,Object> candidate=map("id",ID,"internalIdentifier","33","name",NATIVE_NAME);
        List<Object> rows=new ArrayList<>(Arrays.asList(candidate,map("id",OTHER,"internalIdentifier","34")));
        Map<String,Object> collection=map("status","ok","data",rows);
        Map<String,Object> row=map("id",ID,"internalIdentifier","33","name",NATIVE_NAME,"display",map("name",DISPLAY),"width",1280,"height",480);
        Map<String,Object> detail=map("status","ok","data",row);
        Sample<Firmware> a=s(Origin.FIRMWARE,fw);
        Sample<Map<String,?>> b=s(Origin.COLLECTION,collection),c=s(Origin.DETAIL,detail);
        Sample<Owner> d=s(Origin.OWNERSHIP,new Owner(OwnerState.UNOWNED,ID,null,YES,YES));
        Sample<Link> e=s(Origin.TRANSPORT,new Link(Transport.WIRED,YES));
        Lease lease;
        long now=100,age=10,skew=2;
        Report report(){return inspect(a,b,c,d,e,lease,now,age,skew);}
        void expect(Status status,RouteHint hint){Report r=report();check(r.status==status,"expected "+status+" got "+r.status);check(r.routeHint==hint,"route hint");check(!r.nativeEnabled,"native blocked");}
        void fail(Status status){expect(status,RouteHint.UNKNOWN);}
        void projected(Transport mode){
            candidate.put("name",PROJECTED_NAME);row.put("name",PROJECTED_NAME);
            e=s(Origin.TRANSPORT,new Link(mode,YES));
            lease=new Lease(new Key(new Binding("fixture-manager","fixture-session",mode),new Environment(BOOT,PLATFORM,PROFILE,TRAIN,HMI,SHA,
                new Surface(ID,SURFACE_ID,DISPLAY,WIDTH,HEIGHT,YES,YES),mode)),"fixture-owner");
            d=s(Origin.OWNERSHIP,new Owner(OwnerState.CLAIMED,ID,lease.ownerToken,NO,NO));
        }
    }
    interface Mutate{void apply(Fixture f);}
    static void negative(String label,Status expected,Mutate m)throws Exception{
        test(label,()->{Fixture f=new Fixture();m.apply(f);f.fail(expected);});
    }
    public static void main(String[] args)throws Exception{
        for(Transport t:Arrays.asList(Transport.WIRED,Transport.WIRELESS)){
            test(t+" coherent native candidate (not admission)",()->{Fixture f=new Fixture();f.e=s(Origin.TRANSPORT,new Link(t,YES));f.expect(Status.REVIEW_REQUIRED,RouteHint.NATIVE_CLEAR_CANDIDATE);});
            test(t+" coherent owned projection (not LIVE)",()->{Fixture f=new Fixture();f.projected(t);f.expect(Status.REVIEW_REQUIRED,RouteHint.OWN_PROJECTED_CANDIDATE);});
        }
        negative("missing firmware",Status.INPUT_MISSING,f->f.a=null);
        negative("missing collection",Status.INPUT_MISSING,f->f.b=null);
        negative("missing detail",Status.INPUT_MISSING,f->f.c=null);
        negative("missing owner",Status.INPUT_MISSING,f->f.d=null);
        negative("missing transport",Status.INPUT_MISSING,f->f.e=null);
        negative("incomplete sample",Status.INPUT_MISSING,f->f.c=s(Origin.DETAIL,null));
        negative("wrong origin",Status.INCOHERENT_CAPTURE,f->f.c=s(Origin.COLLECTION,f.detail));
        negative("different boot",Status.INCOHERENT_CAPTURE,f->f.c=new Sample<>(Origin.DETAIL,OTHER,"round-1",99,f.detail));
        negative("different round",Status.INCOHERENT_CAPTURE,f->f.c=new Sample<>(Origin.DETAIL,BOOT,"round-2",99,f.detail));
        negative("stale sample",Status.INCOHERENT_CAPTURE,f->f.c=new Sample<>(Origin.DETAIL,BOOT,"round-1",89,f.detail));
        negative("future sample",Status.INCOHERENT_CAPTURE,f->f.c=new Sample<>(Origin.DETAIL,BOOT,"round-1",101,f.detail));
        negative("fresh but excessive capture skew",Status.INCOHERENT_CAPTURE,f->f.c=new Sample<>(Origin.DETAIL,BOOT,"round-1",96,f.detail));
        negative("invalid boot UUID",Status.INCOHERENT_CAPTURE,f->f.a=new Sample<>(Origin.FIRMWARE,"foo","round-1",99,f.fw));
        negative("invalid clock",Status.INCOHERENT_CAPTURE,f->f.now=-1);
        negative("invalid age",Status.INCOHERENT_CAPTURE,f->f.age=0);
        negative("invalid skew",Status.INCOHERENT_CAPTURE,f->f.skew=-1);
        negative("wrong platform",Status.PROFILE_MISMATCH,f->f.a=s(Origin.FIRMWARE,new Firmware("other",PROFILE,TRAIN,HMI,SHA)));
        negative("wrong profile",Status.PROFILE_MISMATCH,f->f.a=s(Origin.FIRMWARE,new Firmware(PLATFORM,"1988",TRAIN,HMI,SHA)));
        negative("wrong train",Status.PROFILE_MISMATCH,f->f.a=s(Origin.FIRMWARE,new Firmware(PLATFORM,PROFILE,"1989",HMI,SHA)));
        negative("wrong HMI",Status.PROFILE_MISMATCH,f->f.a=s(Origin.FIRMWARE,new Firmware(PLATFORM,PROFILE,TRAIN,"other",SHA)));
        negative("unhashed inventory",Status.PROFILE_MISMATCH,f->f.a=s(Origin.FIRMWARE,new Firmware(PLATFORM,PROFILE,TRAIN,HMI,"fixture")));
        negative("collection failure",Status.SURFACE_MISMATCH,f->f.collection.put("status","error"));
        negative("detail failure",Status.SURFACE_MISMATCH,f->f.detail.put("status","error"));
        negative("missing collection data",Status.SURFACE_MISMATCH,f->f.collection.remove("data"));
        negative("numeric id",Status.SURFACE_MISMATCH,f->f.candidate.put("internalIdentifier",33));
        negative("7005 is not the cockpit identifier",Status.SURFACE_MISMATCH,f->f.candidate.put("internalIdentifier","7005"));
        negative("duplicate cockpit identifier",Status.SURFACE_MISMATCH,f->f.rows.add(map("id",OTHER,"internalIdentifier","33")));
        negative("case-insensitive duplicate UUID",Status.SURFACE_MISMATCH,f->f.rows.add(map("id",ID.toUpperCase(Locale.ROOT),"internalIdentifier","35")));
        negative("conflicting native route",Status.SURFACE_MISMATCH,f->f.rows.add(map("id",OTHER,"internalIdentifier","35","name",NATIVE_NAME)));
        negative("conflicting projection route",Status.SURFACE_MISMATCH,f->f.rows.add(map("id",OTHER,"internalIdentifier","35","name",PROJECTED_NAME)));
        negative("malformed collection row",Status.SURFACE_MISMATCH,f->f.rows.add("not a row"));
        negative("oversize collection",Status.SURFACE_MISMATCH,f->{while(f.rows.size()<=256)f.rows.add(map("id",OTHER,"internalIdentifier","35"));});
        negative("noncanonical UUID",Status.SURFACE_MISMATCH,f->f.candidate.put("id",ID.toUpperCase(Locale.ROOT)));
        negative("detail foreign UUID",Status.SURFACE_MISMATCH,f->f.row.put("id",OTHER));
        negative("detail numeric ID",Status.SURFACE_MISMATCH,f->f.row.put("internalIdentifier",33));
        negative("wrong display",Status.SURFACE_MISMATCH,f->f.row.put("display",map("name","main-display")));
        negative("wrong width",Status.SURFACE_MISMATCH,f->f.row.put("width",1920));
        negative("wrong height",Status.SURFACE_MISMATCH,f->f.row.put("height",720));
        negative("geometry not integer",Status.SURFACE_MISMATCH,f->f.row.put("width",1280.0));
        negative("route disagreement",Status.SURFACE_MISMATCH,f->f.row.put("name",PROJECTED_NAME));
        negative("unknown route",Status.SURFACE_MISMATCH,f->{f.row.put("name","other");f.candidate.put("name","other");});
        negative("transport unknown",Status.TRANSPORT_UNVERIFIED,f->f.e=s(Origin.TRANSPORT,new Link(Transport.UNKNOWN,YES)));
        negative("link lost",Status.TRANSPORT_UNVERIFIED,f->f.e=s(Origin.TRANSPORT,new Link(Transport.WIRED,NO)));
        negative("link unverifiable",Status.TRANSPORT_UNVERIFIED,f->f.e=s(Origin.TRANSPORT,new Link(Transport.WIRED,UNKNOWN)));
        negative("owner evidence unknown",Status.OWNER_UNVERIFIED,f->f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.UNKNOWN,ID,null,YES,YES)));
        negative("owner wrong subject",Status.OWNER_UNVERIFIED,f->f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.UNOWNED,OTHER,null,YES,YES)));
        negative("foreign claim before start",Status.OWNER_CONFLICT,f->f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.CLAIMED,ID,"foreign",NO,NO)));
        negative("receipt retained",Status.OWNER_UNVERIFIED,f->f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.UNOWNED,ID,null,NO,YES)));
        negative("gate present",Status.OWNER_UNVERIFIED,f->f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.UNOWNED,ID,null,YES,NO)));
        negative("contradictory owner token",Status.OWNER_UNVERIFIED,f->f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.UNOWNED,ID,"unexpected",YES,YES)));
        negative("projection without claim",Status.OWNER_UNVERIFIED,f->{f.candidate.put("name",PROJECTED_NAME);f.row.put("name",PROJECTED_NAME);});
        negative("projection foreign token",Status.OWNER_CONFLICT,f->{f.projected(Transport.WIRED);f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.CLAIMED,ID,"foreign",NO,NO));});
        negative("projection mismatched mode",Status.OWNER_CONFLICT,f->{f.projected(Transport.WIRED);f.e=s(Origin.TRANSPORT,new Link(Transport.WIRELESS,YES));});
        negative("projection mismatched inventory",Status.OWNER_CONFLICT,f->{f.projected(Transport.WIRED);f.a=s(Origin.FIRMWARE,new Firmware(PLATFORM,PROFILE,TRAIN,HMI,String.join("",Collections.nCopies(64,"b"))));});
        negative("projection no gate proof",Status.OWNER_UNVERIFIED,f->{f.projected(Transport.WIRED);f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.CLAIMED,ID,f.lease.ownerToken,NO,UNKNOWN));});
        negative("projection missing receipt",Status.OWNER_UNVERIFIED,f->{f.projected(Transport.WIRED);f.d=s(Origin.OWNERSHIP,new Owner(OwnerState.CLAIMED,ID,f.lease.ownerToken,YES,NO));});
        test("native backend blocked through unchanged V2 menu and durable journal",()->{
            Fixture f=new Fixture();f.expect(Status.REVIEW_REQUIRED,RouteHint.NATIVE_CLEAR_CANDIDATE);
            BlockedBackend backend=new BlockedBackend();
            try(RecoveryJournal j=RecoveryJournal.createFixture(Files.createTempDirectory(Paths.get(args[0]),"blocked-"))){
                OfflineReceiverAdapter port=new OfflineReceiverAdapter(backend,"native-review",()->100L,1000,1000);
                AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(port,j.store()),()->100L,100);
                check(box.pump(),"worker cycle");Snapshot v=box.read();
                check(v!=null&&v.phase==Phase.UNAVAILABLE&&v.source==Source.UNKNOWN&&!v.startAllowed(),"no admission");
                MenuSessionBridge ui=new MenuSessionBridge(box,"review-ui");ui.refresh();
                check(ui.setPreference(true)&&!ui.askStart()&&!ui.askStop(),"menu unavailable");check(!j.load().dirty(),"journal unchanged");
                box.closeUi();
            }
        });
        test("blocked backend cannot deliver an order even to direct caller",()->{
            Fixture f=new Fixture();f.projected(Transport.WIRED);
            BlockedBackend b=new BlockedBackend();
            for(Order order:Arrays.asList(new Order(1,Kind.START,f.lease.key,null,1),new Order(2,Kind.RESTORE,f.lease.key,f.lease,1))){
                try{b.apply(order);throw new AssertionError("order dispatched");}catch(IllegalStateException expected){checks++;}
            }
            try{b.observe(f.lease);throw new AssertionError("observation fabricated");}catch(IllegalStateException expected){checks++;}
            try{b.readback(new Order(2,Kind.RESTORE,f.lease.key,f.lease,1));throw new AssertionError("recovery fabricated");}catch(IllegalStateException expected){checks++;}
        });
        test("old bound journal remains blocked; no invented recovery",()->{
            Fixture f=new Fixture();f.projected(Transport.WIRELESS);
            Path dir=Files.createTempDirectory(Paths.get(args[0]),"dirty-");
            try(RecoveryJournal j=RecoveryJournal.createFixture(dir)){
                j.save(RecoveryJournal.Record.clean(),RecoveryJournal.Record.bound(f.lease.key.binding,5));
            }
            try(RecoveryJournal j=RecoveryJournal.open(dir)){
                OfflineReceiverAdapter port=new OfflineReceiverAdapter(new BlockedBackend(),"native-review",()->100L,1000,1000);
                AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(port,j.store()),()->100L,100);
                box.pump();check(box.read()==null&&box.status()==LocalStatus.RECOVERY_REQUIRED,"no synthetic restored state");
                check(j.load().dirty()&&j.load().locked,"retained receipt");box.closeUi();
            }
        });
        System.out.println("PASS "+cases+" native 1989 compatibility scenarios; "+checks+" checks");
    }
}
