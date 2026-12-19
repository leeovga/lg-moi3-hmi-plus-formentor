package moi3.performance;

import java.util.*;
import moi3.performance.carplaycontract.MenuSessionBridge;
import moi3.performance.carplaycontract.TestPort;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.CarplayMenuSettings.*;

/** Pure row projections and event dispatch, not vendor widget rendering. */
public final class CarplayMenuBindingTest {
    private static int cases, checks;
    private static void check(boolean value,String name){if(!value)throw new AssertionError(name);checks++;}
    private static void test(String name,Runnable r){
        try{r.run();cases++;System.out.println("PASS "+name);}
        catch(Throwable failure){throw new AssertionError(name,failure);}
    }
    private static final String P="maps.carplay.menu.";
    private static String t(String key){return TileText.text(P+key);}
    private static String fmt(String key,String sub){return TileText.format(P+key,t(sub));}
    private static boolean tap(CarplayMenuPresenter p,int kind){return p.action(kind,p.project(kind).revision);}
    private static final class Fixture{
        final TestPort port;
        final CarplayMenuPresenter p;
        Fixture(){this(true);}
        Fixture(boolean compatible){
            port=new TestPort(compatible);
            p=new CarplayMenuPresenter(new MenuSessionBridge(port,"fixture-ui"));
        }
        void arm(){check(tap(p,ALLOW_TRIAL),"enable preference");}
        void start(){
            arm();check(tap(p,START),"ask start");
            check(port.starts()==0,"no start before confirmation");
            check(tap(p,CONFIRM_START),"confirm start");
            check(port.starts()==1,"one start");
            phase(Phase.STARTING,Source.NATIVE);
        }
        void live(){start();port.ready(1);phase(Phase.READY,Source.NATIVE);port.live(2,1);phase(Phase.LIVE,Source.CARPLAY);}
        void phase(Phase phase,Source source){
            p.refresh();
            check(p.label(STATUS).equals(fmt("statusValue","phase."+phase.name())),"phase "+phase+" got "+p.label(STATUS));
            check(p.label(ACTIVE_SOURCE).equals(fmt("sourceValue","source."+source.name())),"source "+source+" got "+p.label(ACTIVE_SOURCE));
        }
    }
    public static void main(String[] args) {
        test("runtime default inert, all possible row actions blocked except local preference",()->{
            CarplayMenuSettings.refresh();
            check(!CarplayMenuSettings.checked(ALLOW_TRIAL),"default off");
            check(CarplayMenuSettings.label(REASON).equals(fmt("reasonValue","reason.ASSETS_PENDING")),"USB67 pending");
            check(CarplayMenuSettings.action(ALLOW_TRIAL,CarplayMenuSettings.revision()),"local preference");
            check(CarplayMenuSettings.checked(ALLOW_TRIAL)&&!CarplayMenuSettings.enabled(START),"still disabled");
            for(int i=119;i<=156;i++)if(i!=ALLOW_TRIAL&&i!=RESET)
                check(!CarplayMenuSettings.action(i,CarplayMenuSettings.revision()),"inert row "+i);
            check(CarplayMenuSettings.action(RESET,CarplayMenuSettings.revision()),"local reset");
            check(!CarplayMenuSettings.checked(ALLOW_TRIAL),"reset off");
        });
        test("IDs are disjoint, all owned rows enumerated once",()->{
            Set<Integer> ids=new HashSet<Integer>();
            for(int kind:CarplayMenuSettings.subpageKinds()){
                check(CarplayMenuSettings.owns(kind)&&kind!=ENTRY&&ids.add(kind),"unique "+kind);
            }
            check(ids.size()==35,"subpage row count");
            check(!CarplayMenuSettings.owns(119)&&!CarplayMenuSettings.owns(156),"bounds");
            CarplayMenuSettings.assertDisjoint(ClusterMapSettings.kinds());
            try{CarplayMenuSettings.assertDisjoint(new int[]{155});throw new AssertionError("collision");}
            catch(IllegalStateException expected){checks++;}
            check(CarplayMenuSettings.information(STATUS)&&CarplayMenuSettings.information(VIDEO),"read-only diagnostics");
            check(CarplayMenuSettings.actionRow(START)&&CarplayMenuSettings.actionRow(STOP),"native action templates");
        });
        test("unavailable fixture exposes no confirm rows or real ownership",()->{
            Fixture f=new Fixture(false);f.arm();f.phase(Phase.UNAVAILABLE,Source.UNKNOWN);
            check(!f.p.enabled(START)&&!f.p.config(STOP)&&!f.p.config(CONFIRM_START),"blocked controls");
            check(f.p.label(RECEIVER).equals(fmt("receiverValue","proof.NO")),"no receiver lease");
            check(f.p.label(GATE).equals(t("gate")),"no independent gate inference");
        });
        test("plain snapshot ticks do not churn revisions",()->{
            Fixture f=new Fixture();long rev=f.p.revision();
            for(int i=0;i<100;i++)f.p.refresh();
            check(f.p.revision()==rev,"same view stable");
        });
        test("start confirmation and separate cancel control",()->{
            Fixture f=new Fixture();f.arm();check(f.p.enabled(START),"start enabled");check(tap(f.p,START),"ask");
            check(f.p.config(CONFIRM_START)&&f.p.config(CANCEL_START)&&!f.p.config(CONFIRM_STOP),"correct rows");
            check(!f.p.enabled(START)&&!f.p.enabled(ALLOW_TRIAL)&&!f.p.enabled(RESET),"locked while confirming");
            check(!tap(f.p,CONFIRM_STOP)&&f.port.submissions()==0,"wrong row inert");
            check(tap(f.p,CANCEL_START)&&!f.p.config(CONFIRM_START),"cancel");
            check(!tap(f.p,CONFIRM_START)&&f.port.submissions()==0,"no submit");
        });
        test("approval stale after preflight changes even if same visible summary",()->{
            Fixture f=new Fixture();f.arm();tap(f.p,START);
            long rendered=f.p.project(CONFIRM_START).revision;
            f.port.changedRevision();
            check(!f.p.action(CONFIRM_START,rendered),"stale manager snapshot");
            check(!f.p.config(CONFIRM_START)&&f.port.submissions()==0,"confirmation closed");
        });
        test("stale rendered release cannot re-arm or cancel new confirmation",()->{
            Fixture f=new Fixture();f.arm();tap(f.p,START);long old=f.p.project(CONFIRM_START).revision;
            tap(f.p,CANCEL_START);tap(f.p,START);
            check(!f.p.action(CONFIRM_START,old)&&f.p.config(CONFIRM_START),"old release ignored");
            check(f.port.starts()==0,"no start");
        });
        test("start rows and source update to Ready then Live only on evidence",()->{
            Fixture f=new Fixture();f.start();
            check(!f.p.config(START)&&f.p.config(STOP)&&f.p.enabled(STOP),"stop action visible");
            check(!f.p.enabled(ALLOW_TRIAL),"active local preference lock");
            f.port.ready(1);f.phase(Phase.READY,Source.NATIVE);
            check(f.p.label(VIDEO).equals(fmt("videoValue","proof.NO")),"not live yet");
            f.port.live(2,1);f.phase(Phase.LIVE,Source.CARPLAY);
            check(f.p.label(VIDEO).equals(fmt("videoValue","proof.YES")),"positive video proof");
            check(f.p.label(RECEIVER).equals(fmt("receiverValue","proof.YES")),"own lease");
            check(f.p.label(GATE).equals(t("gate")),"no fake independent gate");
        });
        test("stop needs its own confirmation; cancel leaves session intact",()->{
            Fixture f=new Fixture();f.live();check(tap(f.p,STOP),"ask stop");
            check(f.p.config(CONFIRM_STOP)&&!f.p.config(CONFIRM_START),"separate confirm");
            check(!tap(f.p,CONFIRM_START)&&f.port.restores()==0,"wrong row cannot stop");
            check(tap(f.p,CANCEL_STOP),"cancel");f.phase(Phase.LIVE,Source.CARPLAY);
            check(f.port.restores()==0&&!f.p.config(CONFIRM_STOP),"no restore");
            check(tap(f.p,STOP)&&tap(f.p,CONFIRM_STOP),"confirmed stop");
            f.phase(Phase.RESTORING,Source.UNKNOWN);
            check(!f.p.config(START)&&!f.p.config(STOP)&&!f.p.enabled(RESET),"restoring locked");
            f.port.recover();f.phase(Phase.IDLE,Source.NATIVE);
        });
        test("stop confirmation cannot target changed snapshot",()->{
            Fixture f=new Fixture();f.live();tap(f.p,STOP);long old=f.p.project(CONFIRM_STOP).revision;
            f.port.live(3,2);
            check(!f.p.action(CONFIRM_STOP,old)&&!f.p.config(CONFIRM_STOP),"changed observation closes confirmation");
            check(f.port.restores()==0,"no restore dispatched");
        });
        test("navigation away clears confirmations but not preference or sessions",()->{
            Fixture f=new Fixture();f.arm();tap(f.p,START);f.p.leave();
            check(!f.p.config(CONFIRM_START)&&f.p.checked(ALLOW_TRIAL),"start cancelled on leaving");
            check(!tap(f.p,CONFIRM_START)&&f.port.starts()==0,"no dispatch from stale view");
            tap(f.p,START);tap(f.p,CONFIRM_START);f.port.ready(1);f.port.live(2,1);f.p.refresh();
            tap(f.p,STOP);f.p.leave();
            check(!f.p.config(CONFIRM_STOP)&&f.port.restores()==0,"stop cancelled, no auto restore");f.phase(Phase.LIVE,Source.CARPLAY);
        });
        test("navigation away cannot clear pending ambiguous start",()->{
            Fixture f=new Fixture();f.arm();tap(f.p,START);f.port.loseBeforeDispatch();
            check(tap(f.p,CONFIRM_START),"attempt");f.p.leave();f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            check(f.p.label(REQUEST_STATUS).equals(t("requestPending")),"still pending");
            check(!f.p.enabled(START)&&!f.p.enabled(RESET)&&f.port.submissions()==1,"no retry/reset");
            f.port.deliverDeferred();f.phase(Phase.STARTING,Source.NATIVE);
            check(f.port.starts()==1&&!f.p.config(CONFIRM_START),"reconciled once");
        });
        test("disconnect in Starting Ready Live cancels stop confirmation and restores",()->{
            for(int phase=0;phase<3;phase++){
                Fixture f=new Fixture();f.start();
                if(phase>=1)f.port.ready(1);if(phase>=2)f.port.live(2,1);f.p.refresh();tap(f.p,STOP);
                f.port.disconnect();f.phase(Phase.RESTORING,Source.UNKNOWN);
                check(!f.p.config(CONFIRM_STOP)&&!tap(f.p,CONFIRM_STOP)&&f.port.restores()==1,"restored once");
                f.port.recover();f.phase(Phase.ERROR,Source.NATIVE);check(f.port.starts()==1,"no auto reconnect");
            }
        });
        test("incomplete recovery latches controls and local reset",()->{
            Fixture f=new Fixture();f.live();f.port.disconnect();f.p.refresh();f.port.invalidRecovery();
            f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            check(!f.p.enabled(START)&&!f.p.enabled(RESET)&&!f.p.enabled(ALLOW_TRIAL),"all blocked");
            check(!tap(f.p,RESET),"reset no cure");
            f.p.leave();f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
        });
        test("loss of gate hides CarPlay; current phase is restoring",()->{
            Fixture f=new Fixture();f.live();f.port.loseGate(3);f.phase(Phase.RESTORING,Source.UNKNOWN);
            check(!f.p.enabled(START)&&!f.p.enabled(STOP),"blocked");
        });
        test("read loss hides cached map and diagnostic proofs",()->{
            Fixture f=new Fixture();f.live();f.port.readFails(true);f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            check(f.p.label(VIDEO).equals(fmt("videoValue","proof.UNKNOWN")),"video unknown");
            check(f.p.label(RECEIVER).equals(fmt("receiverValue","proof.UNKNOWN")),"owner unknown");
            check(f.p.label(FRESHNESS).equals(fmt("freshValue","proof.UNKNOWN")),"freshness unknown");
            check(!f.p.enabled(START)&&!f.p.enabled(STOP),"no commands");
            f.port.readFails(false);f.phase(Phase.LIVE,Source.CARPLAY);
        });
        test("lost stop response is not a verified recovery",()->{
            Fixture f=new Fixture();f.live();tap(f.p,STOP);f.port.loseAfterDispatch();
            check(tap(f.p,CONFIRM_STOP),"attempt stop");f.phase(Phase.RECOVERY_REQUIRED,Source.UNKNOWN);
            check(f.p.label(REQUEST_STATUS).equals(t("requestPending"))&&!f.p.enabled(RESET),"uncertain stop");
            f.port.readFails(false);f.phase(Phase.RESTORING,Source.UNKNOWN);f.port.recover();f.phase(Phase.IDLE,Source.NATIVE);
            check(f.port.restores()==1,"no repeat");
        });
        test("admission diagnostics and no false Android Auto takeover",()->{
            Fixture f=new Fixture();f.arm();f.port.aaBusy();f.phase(Phase.IDLE,Source.ANDROID_AUTO);
            check(!f.p.enabled(START)&&f.p.label(AA).equals(fmt("aaValue","proof.NO")),"AA occupied");
            f.port.parkedUnknown();f.phase(Phase.IDLE,Source.NATIVE);
            check(!f.p.enabled(START)&&f.p.label(STATIONARY).equals(fmt("stationaryValue","proof.UNKNOWN")),"parked unverified");
        });
        test("rejection at dispatch displayed as reason, not Live",()->{
            Fixture f=new Fixture();f.arm();tap(f.p,START);f.port.rejectAtDispatch();tap(f.p,CONFIRM_START);
            f.phase(Phase.IDLE,Source.NATIVE);
            check(f.p.label(REASON).equals(fmt("reasonValue","reason.ADMISSION_BLOCKED"))&&f.port.starts()==0,"rejection");
        });
        test("active source and row labels do not contain internal identifiers",()->{
            Fixture f=new Fixture();f.live();
            for(int kind:CarplayMenuSettings.subpageKinds()){
                String label=f.p.label(kind);
                check(!label.contains("fixture-manager")&&!label.contains("fixture-ui")&&!label.contains("fixture-1"),"opaque ID hidden "+kind);
            }
        });
        test("bounded events and five latest visible",()->{
            Fixture f=new Fixture();
            for(int i=0;i<80;i++)check(tap(f.p,ALLOW_TRIAL),"toggle");
            check(f.p.eventCount()==30,"bounded list");
            for(int i=EVENT_FIRST;i<=EVENT_LAST;i++)check(f.p.diagnostic(i)&&!f.p.label(i).isEmpty(),"visible event "+i);
        });
        test("distinct row projections ES and EN, all enums localized",()->{
            for(String locale:new String[]{"es","en"}){
                TileText.setLocale(locale);
                Fixture f=new Fixture();f.live();f.p.refresh();
                check(f.p.project(STATUS).label.equals(fmt("statusValue","phase.LIVE")),"localized status "+locale);
                check(f.p.project(STOP).enabled&&!f.p.project(START).enabled,"projected controls");
                for(int kind:CarplayMenuSettings.subpageKinds())
                    if(kind<EVENT_FIRST||kind>EVENT_LAST||f.p.diagnostic(kind))
                        check(!f.p.label(kind).isEmpty()&&!f.p.label(kind).contains("{0}"),"translated "+kind+" "+locale);
                for(Phase v:Phase.values())check(!t("phase."+v.name()).isEmpty(),"phase key");
                for(Reason v:Reason.values())check(!t("reason."+v.name()).isEmpty(),"reason key");
                for(Source v:Source.values())check(!t("source."+v.name()).isEmpty(),"source key");
                for(Proof v:Proof.values())check(!t("proof."+v.name()).isEmpty(),"proof key");
                check(f.p.label(ACTIVE_SOURCE).equals(locale.equals("es")?"Fuente activa: CarPlay":"Active source: CarPlay"),"actual formatting");
            }
        });
        test("20 cycles update UI and disregard late disconnect",()->{
            Fixture f=new Fixture();f.arm();Binding old=null;
            for(int i=0;i<20;i++){
                check(tap(f.p,START)&&tap(f.p,CONFIRM_START),"explicit new start");
                if(old!=null)f.port.lateDisconnect(old);
                f.phase(Phase.STARTING,Source.NATIVE);
                f.port.ready(1);f.port.live(2,1);f.phase(Phase.LIVE,Source.CARPLAY);
                old=f.port.binding();check(tap(f.p,STOP)&&tap(f.p,CONFIRM_STOP),"explicit stop");
                f.phase(Phase.RESTORING,Source.UNKNOWN);f.port.recover();f.phase(Phase.IDLE,Source.NATIVE);
            }
            check(f.port.starts()==20&&f.port.restores()==20,"balanced");
        });
        System.out.println("PASS "+cases+" row binding scenarios; "+checks+" checks");
    }
}
