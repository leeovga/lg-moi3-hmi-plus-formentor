package moi3.performance;

import java.nio.file.*;
import moi3.performance.carplaycontract.*;
import moi3.performance.carplaycontract.RecoveryIntegrationTest.Harness;
import static moi3.performance.CarplayMenuSettings.*;
import static moi3.performance.carplaycontract.SessionContract.*;

public final class MenuRecoveryRowsTest {
    private static int cases,checks;
    private interface Checked{void run()throws Exception;}
    private static void test(String name,Checked c)throws Exception{
        try{c.run();cases++;System.out.println("PASS "+name);}catch(Throwable e){throw new AssertionError(name,e);}
    }
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    private static boolean action(CarplayMenuPresenter p,int kind){return p.action(kind,p.project(kind).revision);}
    public static void main(String[] args)throws Exception{
        Path root=Paths.get(args[0]);
        for(String locale:new String[]{"es","en"}){
            TileText.setLocale(locale);
            test(locale+" default facade remains inert and new rows are read-only",()->{
                CarplayMenuSettings.refresh();
                check(CarplayMenuSettings.owns(LOCAL_STATUS)&&CarplayMenuSettings.owns(TRANSPORT_STATUS),"reserved rows");
                boolean collides=false;try{CarplayMenuSettings.assertDisjoint(new int[]{TRANSPORT_STATUS});}catch(IllegalStateException expected){collides=true;}
                check(collides,"expanded ID collision check");
                check(CarplayMenuSettings.diagnostic(LOCAL_STATUS)&&CarplayMenuSettings.diagnostic(TRANSPORT_STATUS),"diagnostic visible");
                check(!CarplayMenuSettings.config(LOCAL_STATUS)&&!CarplayMenuSettings.config(TRANSPORT_STATUS),"diagnostic only");
                check(CarplayMenuSettings.information(LOCAL_STATUS)&&CarplayMenuSettings.information(TRANSPORT_STATUS),"read only");
                check(!CarplayMenuSettings.enabled(LOCAL_STATUS)&&!CarplayMenuSettings.enabled(TRANSPORT_STATUS),"no action");
                check(!CarplayMenuSettings.enabled(START)&&!CarplayMenuSettings.enabled(STOP),"no native receiver");
                check(CarplayMenuSettings.label(LOCAL_STATUS).contains(locale.equals("es")?"No disponible":"Unavailable"),"status localized");
                check(CarplayMenuSettings.label(TRANSPORT_STATUS).contains(locale.equals("es")?"Sin verificar":"Not verified"),"transport localized");
                for(LocalStatus s:LocalStatus.values())check(!TileText.text("maps.carplay.menu.local."+s.name()).isEmpty(),"local key");
                for(Transport t:Transport.values())check(!TileText.text("maps.carplay.menu.transport."+t.name()).isEmpty(),"transport key");
                int[] rows=CarplayMenuSettings.subpageKinds();java.util.Set<Integer> ids=new java.util.HashSet<>();
                for(int id:rows)check(ids.add(id),"unique row");
            });
            for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
                test(locale+" "+t+" row flow and recovery from fresh presenter",()->{
                    try(Harness h=new Harness(Files.createTempDirectory(root,"row-"),t)){
                        CarplayMenuPresenter p=new CarplayMenuPresenter(new MenuSessionBridge(h.port(),"row-ui"));
                        check(action(p,ALLOW_TRIAL)&&action(p,START)&&action(p,CONFIRM_START),"start requested");
                        String pending=p.label(LOCAL_STATUS);
                        check(pending.contains(locale.equals("es")?"Respuesta pendiente":"Response pending"),"pending localized");
                        check(!p.enabled(START)&&!p.enabled(STOP)&&!p.enabled(RESET),"blocked while pending");
                        p.leave();h.pump();p.refresh();
                        check(h.starts()==1,"leave did not duplicate or cancel");
                        h.ready();h.live();p.refresh();
                        String link=t==Transport.WIRED?(locale.equals("es")?"Por cable":"Wired"):(locale.equals("es")?"Inalámbrica":"Wireless");
                        check(p.label(TRANSPORT_STATUS).contains(link)&&p.enabled(STOP),"transport displayed only with observed binding");
                        long old=p.project(STOP).revision;
                        h.expire();
                        check(!p.action(STOP,old)&&h.submissions()==1,"stale row release rejected");
                        check(p.label(LOCAL_STATUS).contains(locale.equals("es")?"Recuperación requerida":"Recovery required"),"local recovery visible");
                        check(p.label(TRANSPORT_STATUS).contains(locale.equals("es")?"Sin verificar":"Not verified"),"transport suppressed when stale");
                        h.pump();p.refresh();check(p.enabled(STOP),"fresh coherent session");
                        h.restart();p=new CarplayMenuPresenter(new MenuSessionBridge(h.port(),"new-row-ui"));
                        check(p.label(STATUS).contains(locale.equals("es")?"Recuperación requerida":"Recovery required"),"fresh UI sees lock");
                        check(!p.enabled(ALLOW_TRIAL)&&!p.enabled(START)&&!p.enabled(STOP)&&!p.enabled(RESET),"no reset or actions");
                        h.disconnect();h.recover();p.refresh();
                        check(p.enabled(ALLOW_TRIAL)&&!h.dirty(),"receipt permits manual rearm");
                        check(h.submissions()==1,"no unsolicited stop or start");
                    }
                });
            }
        }
        test("manager revision-only change invalidates old row even if labels match",()->{
            TileText.setLocale("en");
            try(Harness h=new Harness(Files.createTempDirectory(root,"row-revision-"),Transport.WIRED)){
                CarplayMenuPresenter p=new CarplayMenuPresenter(new MenuSessionBridge(h.port(),"revision-ui"));
                check(action(p,ALLOW_TRIAL),"armed");
                long before=p.project(START).revision;String label=p.label(START);
                h.changedRevision();
                check(!p.action(START,before)&&h.submissions()==0,"no stale row action");
                check(p.label(START).equals(label)&&p.revision()>before,"label same, revision advanced");
                check(action(p,START)&&action(p,CONFIRM_START),"reconfirm latest");
                h.pump();check(h.starts()==1,"only the new request");
            }
        });
        test("local status-only change advances presenter revision, cancels stale click",()->{
            TileText.setLocale("en");
            final class Controlled implements LocalPort {
                LocalStatus status=LocalStatus.INITIALIZING;
                public LocalObservation observeLocal(){return new LocalObservation(status,null);}
                public Snapshot read(){return null;}
                public void submit(Request r){throw new AssertionError("no submit");}
            }
            Controlled c=new Controlled();CarplayMenuPresenter p=new CarplayMenuPresenter(new MenuSessionBridge(c,"ui"));
            long previous=p.revision();check(!p.enabled(ALLOW_TRIAL),"initializing blocks");
            c.status=LocalStatus.UNAVAILABLE;p.refresh();
            check(p.revision()>previous&&p.enabled(ALLOW_TRIAL),"new status revises projection");
            c.status=LocalStatus.CLOSED;
            check(!p.action(ALLOW_TRIAL,p.revision())&&!p.enabled(ALLOW_TRIAL),"close rejects stale release");
        });
        System.out.println("PASS "+cases+" native menu recovery scenarios; "+checks+" checks");
    }
}
