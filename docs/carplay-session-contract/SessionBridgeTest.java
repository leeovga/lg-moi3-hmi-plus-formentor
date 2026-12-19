package moi3.performance.carplaycontract;

import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

public final class SessionBridgeTest {
    private static int cases, checks;
    private static void check(boolean yes,String label) {
        if(!yes)throw new AssertionError(label);
        checks++;
    }
    private static void test(String name,Runnable action) {
        try{action.run();cases++;System.out.println("PASS "+name);}
        catch(Throwable failure){throw new AssertionError(name,failure);}
    }
    private static void reject(Runnable r) {
        try{r.run();}catch(IllegalArgumentException|NullPointerException expected){checks++;return;}
        throw new AssertionError("invalid DTO accepted");
    }
    private static final class Fixture {
        final SimulatedManager m=new SimulatedManager("manager-1");
        final MenuSessionBridge ui=new MenuSessionBridge(m,"ui-1");
        Fixture(){this(true);}
        Fixture(boolean ready){
            if(ready)m.admission(SimulatedManager.good(),Source.NATIVE);
            ui.refresh();
        }
        void arm(){check(ui.setPreference(true),"preference");}
        Binding start(){
            arm();check(ui.askStart(),"ask");check(ui.confirmStart(),"submit");
            check(ui.view().phase==Phase.STARTING,"starting");
            return m.read().binding;
        }
        Binding live(){Binding b=start();m.ready(b,1);m.live(b,2,1);ui.refresh();return b;}
        void phase(Phase p,Source s){MenuSessionBridge.View v=ui.refresh();check(v.phase==p,"phase "+p+" was "+v.phase);check(v.source==s,"source "+s);}
    }
    private static final class OverridePort implements Port {
        final SimulatedManager m;
        Snapshot override;
        boolean missing;
        OverridePort(SimulatedManager m){this.m=m;}
        public Snapshot read(){return missing?null:override==null?m.read():override;}
        public void submit(Request r){m.submit(r);}
    }
    private static Snapshot copy(Snapshot s,long rev,Phase phase,Source source,Binding binding,
                                 Proof lease,Proof live,Disposition disposition,RecoveryReceipt recovered) {
        return new Snapshot(s.incarnation,rev,phase,source,s.reason,binding,s.admission,YES,lease,live,disposition,recovered);
    }
    public static void main(String[] args) {
        test("default unavailable and preference not permission",()->{
            Fixture f=new Fixture(false);
            check(!f.ui.view().preference,"default off");
            f.arm();f.phase(Phase.UNAVAILABLE,Source.UNKNOWN);
            check(!f.ui.askStart()&&!f.ui.confirmStart()&&f.m.submissions==0,"no receiver request");
        });
        test("compatible fixture still needs local consent",()->{
            Fixture f=new Fixture();
            check(!f.ui.askStart()&&!f.ui.confirmStart(),"explicit preference required");
            check(f.m.starts==0,"no start");
        });
        test("six admission assertions each fail closed for NO and UNKNOWN",()->{
            for(int i=0;i<6;i++)for(Proof value:new Proof[]{NO,UNKNOWN}){
                Fixture f=new Fixture();
                Proof[] p={YES,YES,YES,YES,YES,YES};p[i]=value;
                f.m.admission(new Admission(p[0],p[1],p[2],p[3],p[4],p[5]),Source.NATIVE);
                f.ui.refresh();f.ui.setPreference(true);
                check(!f.ui.askStart()&&!f.ui.confirmStart()&&f.m.starts==0,"blocked "+i+" "+value);
            }
        });
        test("native source must be positively verified",()->{
            for(Source s:new Source[]{Source.UNKNOWN,Source.ANDROID_AUTO}){
                Fixture f=new Fixture();f.m.admission(SimulatedManager.good(),s);
                f.arm();check(!f.ui.askStart(),"invalid source");check(f.m.starts==0,"zero starts");
            }
        });
        test("confirmation cancellation sends nothing",()->{
            Fixture f=new Fixture();f.arm();check(f.ui.askStart(),"ask");
            f.ui.cancelStart();check(!f.ui.confirmStart()&&f.m.submissions==0,"cancelled");
        });
        test("changing consent cancels confirmation",()->{
            Fixture f=new Fixture();f.arm();check(f.ui.askStart(),"ask");
            check(f.ui.setPreference(false)&&!f.ui.confirmStart(),"disabled consent");check(f.m.starts==0,"zero starts");
        });
        test("revision changes invalidate previously approved confirmation",()->{
            Fixture f=new Fixture();f.arm();check(f.ui.askStart(),"ask");
            f.m.admission(SimulatedManager.good(),Source.NATIVE);
            check(!f.ui.confirmStart()&&f.m.submissions==0,"approval tied to revision");
        });
        test("dispatch rechecks after confirmation",()->{
            Fixture f=new Fixture();f.arm();check(f.ui.askStart(),"ask");f.m.rejectAtDispatch=true;
            check(f.ui.confirmStart(),"attempt");
            check(f.m.starts==0&&f.m.read().disposition.outcome==Outcome.REJECTED,"not accepted");
            check(f.ui.view().phase==Phase.IDLE&&!f.ui.view().requestPending,"explicit rejection");
        });
        test("ready is native; live needs separate proof; stop restores",()->{
            Fixture f=new Fixture();Binding b=f.start();f.phase(Phase.STARTING,Source.NATIVE);
            f.m.ready(b,1);f.phase(Phase.READY,Source.NATIVE);
            f.m.live(b,2,1);f.phase(Phase.LIVE,Source.CARPLAY);
            check(f.ui.requestStop(),"stop");f.phase(Phase.RESTORING,Source.UNKNOWN);
            check(!f.ui.view().canStart&&!f.ui.view().canStop,"restoration locked");
            f.m.recovered(b);f.phase(Phase.IDLE,Source.NATIVE);
            check(f.m.starts==1&&f.m.restores==1,"one opening and closing");
        });
        test("double confirm and duplicate start cannot dispatch",()->{
            Fixture f=new Fixture();Binding b=f.start();
            check(!f.ui.confirmStart()&&!f.ui.askStart(),"duplicates blocked");
            check(f.m.starts==1&&f.m.read().binding.equals(b),"same binding");
        });
        test("manager revalidates replay and wrong incarnation",()->{
            Fixture f=new Fixture();Snapshot s=f.m.read();
            Request r=new Request(new RequestId("ui-direct",1),Action.START,s);
            f.m.submit(r);f.m.submit(r);
            check(f.m.starts==1,"replay no effect");
            f.m.disconnected(f.m.read().binding);f.m.recovered(f.m.read().binding);
            f.m.submit(r);check(f.m.starts==1,"stale revision no start");
            SimulatedManager foreign=new SimulatedManager("other-manager");
            foreign.admission(SimulatedManager.good(),Source.NATIVE);foreign.submit(r);
            check(foreign.starts==0,"foreign incarnation");
        });
        test("preference and reset are locked during active and restoration",()->{
            Fixture f=new Fixture();Binding b=f.start();
            check(!f.ui.setPreference(false),"starting locked");
            f.m.ready(b,1);check(!f.ui.setPreference(false),"ready locked");
            f.m.live(b,2,1);check(!f.ui.setPreference(false),"live locked");
            check(f.ui.requestStop(),"stop");check(!f.ui.setPreference(false),"restoring locked");
            f.m.recovered(b);f.ui.refresh();check(f.ui.setPreference(false),"local reset after readback");
        });
        test("duplicate stop and disconnect don't duplicate restore",()->{
            Fixture f=new Fixture();Binding b=f.live();check(f.ui.requestStop(),"stop");
            check(!f.ui.requestStop(),"duplicate stop");f.m.disconnected(b);f.m.timeout(b);
            check(f.m.restores==1,"single restore");f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
        });
        test("disconnect in Starting Ready Live, no auto retry",()->{
            for(int phase=0;phase<3;phase++){
                Fixture f=new Fixture();Binding b=f.start();
                if(phase>=1)f.m.ready(b,1);if(phase>=2)f.m.live(b,2,1);f.ui.refresh();
                f.m.disconnected(b);f.phase(Phase.RESTORING,Source.UNKNOWN);
                f.m.disconnected(b);check(f.m.restores==1,"single restore");
                f.m.recovered(b);f.phase(Phase.ERROR,Source.NATIVE);
                for(int i=0;i<4;i++)f.ui.refresh();
                check(f.m.starts==1,"no auto retry");
            }
        });
        test("every required live-proof failure restores",()->{
            for(int i=0;i<6;i++){
                Fixture f=new Fixture();Binding b=f.live();
                boolean[] v={true,true,true,true,true,true};v[i]=false;
                f.m.observe(b,3,true,Phase.LIVE,false,v[0],v[1],1,v[2],v[3],v[4],v[5]);
                f.phase(Phase.RESTORING,Source.UNKNOWN);
                check(f.m.restores==1,"lost proof");
            }
        });
        test("new generation and stale generation",()->{
            Fixture f=new Fixture();Binding b=f.live();f.m.live(b,3,2);f.phase(Phase.LIVE,Source.CARPLAY);
            f.m.live(b,4,1);f.phase(Phase.RESTORING,Source.UNKNOWN);
        });
        test("stale sequence/foreign binding not live",()->{
            Fixture f=new Fixture();Binding b=f.start();f.m.ready(b,1);
            f.m.live(b,1,1);f.m.live(new Binding("manager-1","foreign"),5,1);
            f.phase(Phase.READY,Source.NATIVE);
        });
        test("each recovery assertion required; recovery latch",()->{
            for(int i=0;i<8;i++){
                Fixture f=new Fixture();Binding b=f.live();f.m.disconnected(b);f.ui.refresh();
                boolean[] v={true,true,true,true,true,true,true,true};v[i]=false;
                f.m.readback(b,v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7]);
                f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
                f.m.recovered(b);f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
                check(!f.ui.askStart()&&!f.ui.setPreference(false),"recovery cannot reset");
            }
        });
        test("timeout and boot identity loss",()->{
            Fixture f=new Fixture();Binding b=f.start();f.m.timeout(b);f.phase(Phase.RESTORING,Source.UNKNOWN);
            f.m.timeout(b);f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            Fixture g=new Fixture();Binding c=g.live();
            g.m.observe(c,3,false,Phase.LIVE,false,true,true,1,true,true,true,true);
            g.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);check(g.m.restores==0,"no stale owner restore");
        });
        test("20 manual reconnect cycles reject old session actions",()->{
            Fixture f=new Fixture();Binding old=null;
            for(int i=0;i<20;i++){
                Binding b=f.start();if(old!=null){f.m.disconnected(old);f.m.live(old,99,1);f.phase(Phase.STARTING,Source.NATIVE);}
                f.m.ready(b,1);f.m.live(b,2,1);f.phase(Phase.LIVE,Source.CARPLAY);
                f.m.disconnected(b);f.phase(Phase.RESTORING,Source.UNKNOWN);f.m.recovered(b);f.phase(Phase.ERROR,Source.NATIVE);old=b;
            }
            check(f.m.starts==20&&f.m.restores==20,"balanced cycles");
        });
        test("lost acknowledgement after dispatch resolved only from snapshot",()->{
            Fixture f=new Fixture();f.arm();check(f.ui.askStart(),"ask");f.m.loseAfterDispatch=true;
            check(f.ui.confirmStart(),"attempt");MenuSessionBridge.View v=f.ui.view();
            check(v.requestPending&&v.phase==Phase.RECOVERY_REQUIRED&&!v.canStart&&!v.canStop,"uncertain");
            check(!f.ui.askStart()&&!f.ui.confirmStart()&&f.m.submissions==1,"no retry");
            f.m.readFails=false;f.phase(Phase.STARTING,Source.NATIVE);
            check(!f.ui.view().requestPending&&f.m.starts==1,"correlated acknowledgement");
        });
        test("unknown delivery before dispatch stays blocked until correlated",()->{
            Fixture f=new Fixture();f.arm();check(f.ui.askStart(),"ask");f.m.loseBeforeDispatch=true;
            check(f.ui.confirmStart(),"attempt");f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            for(int i=0;i<3;i++)check(f.ui.refresh().requestPending,"still pending");
            check(!f.ui.askStart()&&f.m.submissions==1&&f.m.starts==0,"no resend");
            f.m.deliverDeferred();f.phase(Phase.STARTING,Source.NATIVE);check(f.m.starts==1,"one delivery");
        });
        test("lost stop acknowledgement not a successful restoration",()->{
            Fixture f=new Fixture();Binding b=f.live();f.m.loseAfterDispatch=true;
            check(f.ui.requestStop(),"attempt");f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            check(!f.ui.requestStop()&&f.m.restores==1,"no duplicate stop");
            f.m.readFails=false;f.phase(Phase.RESTORING,Source.UNKNOWN);
            f.m.recovered(b);f.phase(Phase.IDLE,Source.NATIVE);
        });
        test("read failure cannot display cached CarPlay and may reconcile",()->{
            Fixture f=new Fixture();f.live();f.m.readFails=true;f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            check(!f.ui.view().canStop&&!f.ui.view().canStart,"no actions without read");
            f.m.readFails=false;f.phase(Phase.LIVE,Source.CARPLAY);
        });
        test("lost read while idle cancels confirmation",()->{
            Fixture f=new Fixture();f.arm();check(f.ui.askStart(),"ask");f.m.readFails=true;
            f.phase(Phase.UNAVAILABLE,Source.UNKNOWN);f.m.readFails=false;
            check(!f.ui.confirmStart()&&f.m.starts==0,"old confirmation invalid");
        });
        test("manager incarnation change invalidates UI without targeting old owner",()->{
            SimulatedManager m=new SimulatedManager("old");m.admission(SimulatedManager.good(),Source.NATIVE);
            OverridePort p=new OverridePort(m);MenuSessionBridge ui=new MenuSessionBridge(p,"ui");
            ui.refresh();ui.setPreference(true);ui.askStart();ui.confirmStart();
            SimulatedManager other=new SimulatedManager("new");other.admission(SimulatedManager.good(),Source.NATIVE);
            p.override=other.read();
            check(ui.refresh().phase==Phase.RECOVERY_REQUIRED&&!ui.requestStop()&&!ui.askStart(),"incarnation invalid");
            p.override=null;check(ui.refresh().phase==Phase.RECOVERY_REQUIRED,"no auto unlock");
        });
        test("revision regression and same-revision mutation rejected",()->{
            for(boolean regress:new boolean[]{true,false}){
                SimulatedManager m=new SimulatedManager("manager");m.admission(SimulatedManager.good(),Source.NATIVE);
                OverridePort p=new OverridePort(m);MenuSessionBridge ui=new MenuSessionBridge(p,"ui");ui.refresh();
                Snapshot s=m.read();
                p.override=copy(s,regress?s.revision-1:s.revision,Phase.IDLE,Source.UNKNOWN,null,NO,NO,null,null);
                check(ui.refresh().phase==Phase.UNAVAILABLE&&!ui.askStart(),"revision conflict");
            }
        });
        test("bare idle label cannot close an observed active binding",()->{
            SimulatedManager m=new SimulatedManager("manager");m.admission(SimulatedManager.good(),Source.NATIVE);
            OverridePort p=new OverridePort(m);MenuSessionBridge ui=new MenuSessionBridge(p,"ui");
            ui.refresh();ui.setPreference(true);ui.askStart();ui.confirmStart();
            Snapshot s=m.read();p.override=copy(s,s.revision+1,Phase.IDLE,Source.NATIVE,null,NO,NO,s.disposition,null);
            check(ui.refresh().phase==Phase.RECOVERY_REQUIRED&&!ui.askStart(),"no correlated receipt");
        });
        test("wrong or old receipt cannot close a session",()->{
            for(boolean old:new boolean[]{true,false}){
                SimulatedManager m=new SimulatedManager("manager");m.admission(SimulatedManager.good(),Source.NATIVE);
                OverridePort p=new OverridePort(m);MenuSessionBridge ui=new MenuSessionBridge(p,"ui");
                ui.refresh();ui.setPreference(true);ui.askStart();ui.confirmStart();Snapshot s=m.read();
                RecoveryReceipt r=new RecoveryReceipt(old?s.binding:new Binding("manager","foreign"),old?s.revision:s.revision+1);
                p.override=copy(s,s.revision+1,Phase.IDLE,Source.NATIVE,null,NO,NO,s.disposition,r);
                check(ui.refresh().phase==Phase.RECOVERY_REQUIRED&&!ui.askStart(),"invalid receipt");
            }
        });
        test("unrelated disposition cannot release an uncertain request",()->{
            SimulatedManager m=new SimulatedManager("manager");m.admission(SimulatedManager.good(),Source.NATIVE);
            OverridePort p=new OverridePort(m);MenuSessionBridge ui=new MenuSessionBridge(p,"ui");
            ui.refresh();ui.setPreference(true);ui.askStart();m.loseBeforeDispatch=true;ui.confirmStart();
            Snapshot s=m.read();
            Disposition foreign=new Disposition(new RequestId("foreign-ui",1),Action.START,Outcome.REJECTED,s.revision+1);
            p.override=copy(s,s.revision+1,Phase.IDLE,Source.NATIVE,null,NO,NO,foreign,null);
            check(ui.refresh().requestPending&&!ui.askStart(),"foreign disposition ignored");
        });
        test("mismatched disposition action fails closed",()->{
            SimulatedManager m=new SimulatedManager("manager");m.admission(SimulatedManager.good(),Source.NATIVE);
            OverridePort p=new OverridePort(m);MenuSessionBridge ui=new MenuSessionBridge(p,"ui");
            ui.refresh();ui.setPreference(true);ui.askStart();m.loseBeforeDispatch=true;ui.confirmStart();
            Snapshot s=m.read();
            Disposition wrong=new Disposition(new RequestId("ui",1),Action.STOP,Outcome.ACCEPTED,s.revision+1);
            p.override=copy(s,s.revision+1,Phase.IDLE,Source.NATIVE,null,NO,NO,wrong,null);
            check(ui.refresh().requestPending&&!ui.askStart(),"wrong action not acknowledged");
        });
        test("unknown freshness cannot authorize or display source",()->{
            SimulatedManager m=new SimulatedManager("manager");m.admission(SimulatedManager.good(),Source.NATIVE);
            OverridePort p=new OverridePort(m);MenuSessionBridge ui=new MenuSessionBridge(p,"ui");ui.refresh();
            Snapshot s=m.read();
            p.override=new Snapshot(s.incarnation,s.revision+1,Phase.IDLE,Source.NATIVE,s.reason,null,
                s.admission,UNKNOWN,NO,NO,null,null);
            ui.setPreference(true);check(!ui.askStart()&&ui.view().source==Source.UNKNOWN,"unknown freshness");
        });
        test("stop cannot target a stale session after replacement",()->{
            Fixture f=new Fixture();Binding b=f.live();Snapshot prior=f.m.read();
            Request stop=new Request(new RequestId("other-ui",1),Action.STOP,prior);
            f.m.disconnected(b);f.m.recovered(b);f.phase(Phase.ERROR,Source.NATIVE);
            Binding next=f.start();f.m.submit(stop);
            check(f.m.starts==2&&f.m.restores==1&&f.m.read().binding.equals(next),"stale stop not sent to new owner");
        });
        test("invalid snapshots and invalid requests fail structurally",()->{
            Fixture f=new Fixture();Snapshot s=f.m.read();
            reject(()->copy(s,s.revision,Phase.LIVE,Source.CARPLAY,null,NO,NO,null,null));
            Binding b=new Binding(s.incarnation,"own");
            reject(()->copy(s,s.revision,Phase.LIVE,Source.CARPLAY,b,YES,NO,null,null));
            reject(()->copy(s,s.revision,Phase.READY,Source.CARPLAY,b,YES,NO,null,null));
            reject(()->copy(s,s.revision,Phase.RESTORING,Source.NATIVE,b,YES,NO,null,null));
            reject(()->copy(s,s.revision,Phase.STARTING,Source.NATIVE,new Binding("foreign","x"),YES,NO,null,null));
            reject(()->new Request(new RequestId("ui",1),Action.STOP,s));
            reject(()->new RequestId("ui",0));
            reject(()->new Binding(" ","x"));
            reject(()->copy(s,s.revision,Phase.IDLE,Source.NATIVE,null,NO,NO,
                new Disposition(new RequestId("ui",1),Action.START,Outcome.ACCEPTED,s.revision+1),null));
        });
        System.out.println("PASS "+cases+" scenarios; "+checks+" checks");
    }
}
