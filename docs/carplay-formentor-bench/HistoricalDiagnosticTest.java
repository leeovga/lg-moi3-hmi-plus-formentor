package moi3.performance.carplaycontract;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.Arrays;
import static moi3.performance.carplaycontract.HistoricalDiagnosticProvider.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.ReceiverContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

public final class HistoricalDiagnosticTest {
    private static int cases,checks;
    private static final String IDLE="HMI_HINT_V1|idle|MISSING|MISSING|STATUS_LABEL_ONLY";
    private static final String LIVE="HMI_HINT_V1|live|live|1|CORROBORATED_LABEL_ONLY";
    private static final String CONFLICT="HMI_HINT_V1|live|waiting_stream|0|CONFLICTING_LABELS";
    private static final String ERROR="HMI_HINT_V1|rebootRequired|MISSING|MISSING|REVIEW_STOP";
    interface Test{void run()throws Exception;}
    static void test(String name,Test f)throws Exception{f.run();cases++;System.out.println("PASS "+name);}
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    static HistoricalDiagnosticProvider initial(){
        HistoricalDiagnosticProvider p=new HistoricalDiagnosticProvider();
        check(p.accept("capture",1,100,IDLE)==ReviewState.RECORDED,"initial diagnostic");
        return p;
    }
    static void blocked(HistoricalDiagnosticProvider p){
        Preflight f=p.preflight();
        check(f.capabilities.scope==Scope.UNAVAILABLE,"unavailable scope");
        check(!f.admissible()&&!f.nativeClear()&&!f.verifiedContext(),"no proof");
        check(f.route==Route.UNKNOWN&&f.owner==Ownership.UNKNOWN,"no inferred owner/source");
    }
    static void stopped(HistoricalDiagnosticProvider p,ReviewState state){
        check(state==ReviewState.REVIEW_STOP&&p.reviewState()==ReviewState.REVIEW_STOP,"review latched");
        check(p.lastHint()==null,"not publishing stale hint");
        check(p.accept("capture",2,101,LIVE)==ReviewState.REVIEW_STOP,"no automatic reset");
        blocked(p);
    }
    public static void main(String[] args)throws Exception{
        List<String> bridge=Files.readAllLines(Paths.get(args[0]),StandardCharsets.US_ASCII);
        for(String line:bridge){
            HistoricalDiagnosticProvider p=new HistoricalDiagnosticProvider();
            Hint hint=Hint.parse(line);
            ReviewState actual=p.accept("synthetic-local-copy",1,100,line);
            check(actual==(hint.stop()?ReviewState.REVIEW_STOP:ReviewState.RECORDED),"Python/Java label parity");
            blocked(p);cases++;
        }
        System.out.println("PASS "+bridge.size()+" synthetic Python-to-Java label combinations");
        test("empty provider blocked",()->{HistoricalDiagnosticProvider p=new HistoricalDiagnosticProvider();check(p.reviewState()==ReviewState.EMPTY,"empty");blocked(p);});
        test("ordered labels never grant admission",()->{
            HistoricalDiagnosticProvider p=initial();
            check(p.accept("capture",2,101,LIVE)==ReviewState.RECORDED,"historical live");
            check("live".equals(p.lastHint().status),"historical label");blocked(p);
        });
        test("identical replay is not new evidence",()->{
            HistoricalDiagnosticProvider p=initial();check(p.accept("capture",1,100,IDLE)==ReviewState.DUPLICATE,"duplicate");
            check(p.accept("capture",2,100,LIVE)==ReviewState.RECORDED,"next sequence");blocked(p);
        });
        test("same sequence equivocation",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",1,100,LIVE));});
        test("same sequence changed time",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",1,101,IDLE));});
        test("sequence regression",()->{HistoricalDiagnosticProvider p=initial();p.accept("capture",2,101,LIVE);stopped(p,p.accept("capture",1,102,IDLE));});
        test("missing sequence",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",3,101,LIVE));});
        test("initial sequence must start at one",()->{HistoricalDiagnosticProvider p=new HistoricalDiagnosticProvider();stopped(p,p.accept("capture",2,100,LIVE));});
        test("clock regression",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",2,99,LIVE));});
        test("review epoch change",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("other",2,101,LIVE));});
        test("invalid epoch",()->{HistoricalDiagnosticProvider p=new HistoricalDiagnosticProvider();stopped(p,p.accept("bad epoch",1,100,LIVE));});
        test("negative time",()->{HistoricalDiagnosticProvider p=new HistoricalDiagnosticProvider();stopped(p,p.accept("capture",1,-1,LIVE));});
        test("forged classification",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",2,101,"HMI_HINT_V1|live|MISSING|MISSING|CORROBORATED_LABEL_ONLY"));});
        test("unexpected raw text",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",2,101,"state=live\ndetail=private"));});
        test("unknown protocol",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",2,101,LIVE.replace("V1","V2")));});
        test("mixed invalid guard state",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",2,101,"HMI_HINT_V1|live|INVALID|1|REVIEW_STOP"));});
        test("conflicting labels stop review",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",2,101,CONFLICT));});
        test("recovery warning stops review",()->{HistoricalDiagnosticProvider p=initial();stopped(p,p.accept("capture",2,101,ERROR));});
        for(Transport t:Arrays.asList(Transport.WIRED,Transport.WIRELESS)){
            test(t+" historical live cannot enable V2 menu",()->{
                HistoricalDiagnosticProvider p=initial();p.accept("capture",2,101,LIVE);
                try(RecoveryJournal j=RecoveryJournal.createFixture(Files.createTempDirectory(Paths.get(args[1]),"hint-"))){
                    OfflineReceiverAdapter port=new OfflineReceiverAdapter(p,"review-manager",()->1000L,1000,1000);
                    AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(port,j.store()),()->1000L,100);
                    check(box.pump(),"pumped");
                    Snapshot value=box.read();
                    check(value!=null&&value.phase==Phase.UNAVAILABLE&&value.source==Source.UNKNOWN&&!value.startAllowed(),"no live/admission");
                    MenuSessionBridge ui=new MenuSessionBridge(box,"review-ui");ui.refresh();
                    check(ui.setPreference(true)&&!ui.askStart()&&!ui.askStop(),"no start or stop");
                    check(!j.load().dirty(),"no fabricated journal");
                    box.closeUi();
                }
            });
            test(t+" historical idle cannot clear a retained lease",()->{
                HistoricalDiagnosticProvider p=initial();Path dir=Files.createTempDirectory(Paths.get(args[1]),"dirty-");
                Binding binding=new Binding("old-manager","old-session",t);
                try(RecoveryJournal j=RecoveryJournal.createFixture(dir)){j.save(RecoveryJournal.Record.clean(),RecoveryJournal.Record.bound(binding,5));}
                try(RecoveryJournal j=RecoveryJournal.open(dir)){
                    OfflineReceiverAdapter port=new OfflineReceiverAdapter(p,"review-manager",()->1000L,1000,1000);
                    AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(port,j.store()),()->1000L,100);
                    box.pump();check(box.read()==null&&box.status()==LocalStatus.RECOVERY_REQUIRED,"no synthetic restore");
                    check(j.load().dirty()&&j.load().locked,"retained journal");
                    box.closeUi();
                }
            });
        }
        System.out.println("PASS "+cases+" historical diagnostic scenarios; "+checks+" checks");
    }
}
