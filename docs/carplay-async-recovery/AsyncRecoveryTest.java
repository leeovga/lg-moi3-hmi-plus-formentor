package moi3.performance.carplaycontract;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;
import static moi3.performance.carplaycontract.RecoveryJournal.*;
import moi3.performance.carplaycontract.RecoveryJournal.Record;

/** All receiver state in these tests is invented; files are temporary fixtures. */
public final class AsyncRecoveryTest {
    private static Path root;
    private static int cases,checks;
    private interface Checked {void run()throws Exception;}
    private static void test(String name,Checked action)throws Exception{
        try{action.run();cases++;System.out.println("PASS "+name);}
        catch(Throwable failure){throw new AssertionError(name,failure);}
    }
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    private static void rejected(Checked action)throws Exception{
        try{action.run();}catch(IOException|IllegalStateException|IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("expected rejection");
    }
    private static Path dir()throws IOException{return Files.createTempDirectory(root,"case-");}
    /** Test-only transport wraps the previous unchanged synthetic manager. */
    private static final class Backend implements Port {
        final SimulatedManager m;
        final AtomicInteger calls=new AtomicInteger();
        volatile CountDownLatch readEntered,readRelease,submitEntered,submitRelease;
        volatile RecoveryJournal journal;
        boolean checkJournal,failRead;
        Snapshot override;
        Backend(String epoch){m=new SimulatedManager(epoch);m.admission(SimulatedManager.good(),Source.NATIVE);}
        private static void await(CountDownLatch entered,CountDownLatch release){
            if(entered==null)return;
            entered.countDown();
            try{if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("test barrier timeout");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
        }
        public Snapshot read(){
            await(readEntered,readRelease);
            if(failRead)throw new IllegalStateException("fixture read failure");
            return override==null?m.read():override;
        }
        public void submit(Request r){
            if(checkJournal)try{
                Record marker=journal.load();
                if(marker.mode!=(r.action==Action.START?Mode.START_PENDING:Mode.STOP_PENDING)
                    ||!marker.client.equals(r.id.client)||marker.sequence!=r.id.sequence)
                    throw new AssertionError("dispatch did not have durable marker");
            }catch(IOException e){throw new AssertionError(e);}
            calls.incrementAndGet();
            await(submitEntered,submitRelease);m.submit(r);
        }
    }
    private static final class Fixture implements AutoCloseable{
        final Path directory;
        final Backend backend;
        final AtomicLong clock=new AtomicLong(100);
        RecoveryJournal journal;
        AsyncSessionMailbox box;
        long serial;
        Fixture()throws IOException{
            directory=dir();backend=new Backend("manager-1");
            journal=RecoveryJournal.createFixture(directory);
            install(journal.store());cycle();
        }
        void install(Store store){
            backend.journal=journal;backend.checkJournal=true;
            box=new AsyncSessionMailbox(new DurableSessionGate(backend,store),clock::get,100);
        }
        void cycle(){check(box.pump(),"worker cycle");}
        Request request(Action a){return new Request(new RequestId("fixture-client",++serial),a,box.read());}
        Binding start()throws IOException{
            box.submit(request(Action.START));cycle();
            check(journal.load().mode==Mode.BOUND,"bound marker");
            check(box.read()!=null&&box.read().phase==Phase.STARTING,"starting snapshot");
            return box.read().binding;
        }
        Binding live()throws IOException{
            Binding b=start();backend.m.ready(b,1);cycle();backend.m.live(b,2,1);cycle();
            check(box.read()!=null&&box.read().source==Source.CARPLAY,"live snapshot");return b;
        }
        void restart()throws IOException{
            box.closeUi();journal.close();
            journal=RecoveryJournal.open(directory);install(journal.store());
        }
        @Override public void close()throws IOException{box.closeUi();journal.close();}
    }
    private static Snapshot alter(Snapshot s,long rev,Phase phase,Source source,Binding binding,
                                  Proof lease,Proof video,Disposition disposition,RecoveryReceipt receipt){
        return new Snapshot(s.incarnation,rev,phase,source,s.reason,binding,s.admission,YES,lease,video,disposition,receipt);
    }
    private static void await(CountDownLatch latch)throws InterruptedException{
        if(!latch.await(5,TimeUnit.SECONDS))throw new AssertionError("worker failed to enter test barrier");
    }
    private static void nonblocking(Checked action)throws Exception{
        ExecutorService ui=Executors.newSingleThreadExecutor();
        try{ui.submit(()->{action.run();return null;}).get(2,TimeUnit.SECONDS);}
        finally{ui.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        root=Paths.get(args[0]);
        test("explicit clean fixture and strict reopen",()->{
            Path d=dir();rejected(()->RecoveryJournal.open(d));
            try(RecoveryJournal j=RecoveryJournal.createFixture(d)){check(j.load().equals(Record.clean()),"clean");}
            try(RecoveryJournal j=RecoveryJournal.open(d)){check(!j.load().dirty(),"reopened clean");}
            rejected(()->RecoveryJournal.createFixture(d));
        });
        test("exclusive journal owner",()->{
            Path d=dir();
            try(RecoveryJournal j=RecoveryJournal.createFixture(d)){rejected(()->RecoveryJournal.open(d));}
            try(RecoveryJournal j=RecoveryJournal.open(d)){check(!j.load().dirty(),"lock released");}
        });
        test("corrupt, truncated, oversized markers fail closed without replacement",()->{
            for(byte[] bad:new byte[][]{"nonsense".getBytes(StandardCharsets.US_ASCII),
                "CPRECOVERY-1\nCLEAN\n".getBytes(StandardCharsets.US_ASCII),new byte[4096]}){
                Path d=dir();try(RecoveryJournal j=RecoveryJournal.createFixture(d)){}
                Path marker=d.resolve("recovery.marker");Files.write(marker,bad);
                rejected(()->RecoveryJournal.open(d));
                check(java.util.Arrays.equals(bad,Files.readAllBytes(marker)),"preserved invalid content");
            }
        });
        test("checksum detects a syntactically valid edited record",()->{
            Path d=dir();try(RecoveryJournal j=RecoveryJournal.createFixture(d)){}
            Path p=d.resolve("recovery.marker");byte[] old=Files.readAllBytes(p);
            String altered=new String(old,StandardCharsets.US_ASCII).replace("CLEAN\n0","CLEAN\n1");
            Files.write(p,altered.getBytes(StandardCharsets.US_ASCII));rejected(()->RecoveryJournal.open(d));
        });
        test("marker and lock symlinks rejected",()->{
            Path d=dir(),target=dir().resolve("target");Files.write(target,new byte[]{1,2});
            Files.createSymbolicLink(d.resolve("recovery.marker"),target);rejected(()->RecoveryJournal.open(d));
            Path d2=dir();Files.createSymbolicLink(d2.resolve("recovery.lock"),target);
            rejected(()->RecoveryJournal.createFixture(d2));
            check(Files.readAllBytes(target).length==2,"foreign target unchanged");
        });
        test("compare-and-save rejects mismatched expected marker",()->{
            try(RecoveryJournal j=RecoveryJournal.createFixture(dir())){
                rejected(()->j.save(Record.clean().lock(),Record.clean()));
                check(j.load().equals(Record.clean()),"no mutation");
            }
        });
        test("manual start persists before dispatch and stop before restoration",()->{
            try(Fixture f=new Fixture()){
                Binding b=f.live();check(f.backend.calls.get()==1,"one start submit");
                f.box.submit(f.request(Action.STOP));f.cycle();
                check(f.journal.load().mode==Mode.STOP_PENDING,"stop pending marker");
                check(f.box.read()!=null&&f.box.read().phase==Phase.RESTORING,"restore displayed");
                f.backend.m.recovered(b);f.cycle();
                check(f.journal.load().equals(Record.clean()),"matching receipt cleans");
                check(f.backend.calls.get()==2&&f.box.read().source==Source.NATIVE,"one stop submit");
            }
        });
        test("50 actual file journal cycles, no auto retry",()->{
            try(Fixture f=new Fixture()){
                for(int i=0;i<50;i++){
                    Binding b=f.live();f.backend.m.disconnected(b);f.cycle();
                    check(f.journal.load().mode==Mode.BOUND,"restoring ownership recorded");
                    f.backend.m.recovered(b);f.cycle();
                    check(!f.journal.load().dirty()&&f.box.read().phase==Phase.ERROR,"restored");
                }
                check(f.backend.calls.get()==50&&f.backend.m.restores==50,"50 opens and logical closes");
            }
        });
        test("UI read enqueue and status do not wait for blocked worker read",()->{
            try(Fixture f=new Fixture()){
                Request r=f.request(Action.START);
                f.backend.readEntered=new CountDownLatch(1);f.backend.readRelease=new CountDownLatch(1);
                ExecutorService worker=Executors.newSingleThreadExecutor();
                try{
                    Future<Boolean> slow=worker.submit(f.box::pump);await(f.backend.readEntered);
                    nonblocking(()->{
                        check(f.box.read()!=null,"cached coherent snapshot");f.box.submit(r);
                        check(f.box.status()==AsyncSessionMailbox.Status.COMMAND_PENDING,"queued");
                        check(f.box.read()==null,"pending hides snapshot");
                    });
                    check(!f.box.pump(),"other worker rejected");
                    f.backend.readRelease.countDown();check(slow.get(5,TimeUnit.SECONDS),"read finishes");
                    f.backend.readEntered=null;f.backend.readRelease=null;
                    f.cycle();check(f.backend.calls.get()==1,"queued work survived publication");
                }finally{if(f.backend.readRelease!=null)f.backend.readRelease.countDown();worker.shutdownNow();}
            }
        });
        test("UI remains responsive during blocked submit; slot stays owned",()->{
            try(Fixture f=new Fixture()){
                Request r=f.request(Action.START);f.box.submit(r);
                f.backend.submitEntered=new CountDownLatch(1);f.backend.submitRelease=new CountDownLatch(1);
                ExecutorService worker=Executors.newSingleThreadExecutor();
                try{
                    Future<Boolean> slow=worker.submit(f.box::pump);await(f.backend.submitEntered);
                    nonblocking(()->{
                        check(f.box.read()==null,"in-flight not live");
                        check(f.box.status()==AsyncSessionMailbox.Status.COMMAND_PENDING,"pending");
                        rejected(()->f.box.submit(r));
                    });
                    check(f.journal.load().mode==Mode.START_PENDING,"marker exists while receiver blocked");
                    f.backend.submitRelease.countDown();check(slow.get(5,TimeUnit.SECONDS),"submit completes");
                    check(f.backend.calls.get()==1&&f.journal.load().mode==Mode.BOUND,"single dispatch");
                }finally{f.backend.submitRelease.countDown();worker.shutdownNow();}
            }
        });
        test("32 concurrent submissions yield exactly one slot",()->{
            try(Fixture f=new Fixture()){
                Snapshot s=f.box.read();ExecutorService pool=Executors.newFixedThreadPool(32);
                CountDownLatch start=new CountDownLatch(1);AtomicInteger accepted=new AtomicInteger();
                List<Future<?>> results=new ArrayList<Future<?>>();
                try{
                    for(int i=0;i<32;i++){
                        final int n=i;results.add(pool.submit(()->{
                            start.await();try{f.box.submit(new Request(new RequestId("parallel-"+n,1),Action.START,s));accepted.incrementAndGet();}
                            catch(IllegalStateException expected){}return null;
                        }));
                    }
                    start.countDown();for(Future<?> v:results)v.get(5,TimeUnit.SECONDS);
                    check(accepted.get()==1,"one CAS winner");
                    f.cycle();check(f.backend.calls.get()==1&&f.backend.m.starts==1,"one backend start");
                }finally{pool.shutdownNow();}
            }
        });
        test("cache expiry and monotonic regression block dispatch",()->{
            try(Fixture f=new Fixture()){
                Request r=f.request(Action.START);f.clock.addAndGet(101);
                check(f.box.read()==null&&f.box.status()==AsyncSessionMailbox.Status.UNAVAILABLE,"aged read");
                rejected(()->f.box.submit(r));f.cycle();check(f.box.read()!=null,"new read");
                f.clock.decrementAndGet();check(f.box.read()==null,"clock regression");
                rejected(()->f.box.submit(r));check(f.backend.calls.get()==0,"no backend submit");
            }
        });
        test("slow response does not reset freshness age",()->{
            try(Fixture f=new Fixture()){
                f.backend.readEntered=new CountDownLatch(1);f.backend.readRelease=new CountDownLatch(1);
                ExecutorService worker=Executors.newSingleThreadExecutor();
                try{
                    Future<Boolean> slow=worker.submit(f.box::pump);await(f.backend.readEntered);
                    f.clock.addAndGet(101);f.backend.readRelease.countDown();slow.get(5,TimeUnit.SECONDS);
                    check(f.box.read()==null,"late reply expired");
                }finally{f.backend.readRelease.countDown();worker.shutdownNow();}
            }
        });
        test("fresh dispatch revalidation rejects changed revision",()->{
            try(Fixture f=new Fixture()){
                f.box.submit(f.request(Action.START));
                f.backend.m.admission(SimulatedManager.good(),Source.NATIVE);f.cycle();
                check(f.backend.calls.get()==0&&!f.journal.load().dirty(),"no dispatch or marker");
                check(f.box.read()==null&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"local rejection conservative");
                f.cycle();check(f.backend.calls.get()==0,"no retry");
            }
        });
        test("close before claim discards queued intent without dispatch",()->{
            try(Fixture f=new Fixture()){
                f.box.submit(f.request(Action.START));f.box.closeUi();
                check(!f.box.pump()&&f.backend.calls.get()==0&&!f.journal.load().dirty(),"not claimed");
                check(f.box.status()==AsyncSessionMailbox.Status.CLOSED,"closed");
            }
        });
        test("close during claimed dispatch preserves marker",()->{
            try(Fixture f=new Fixture()){
                f.box.submit(f.request(Action.START));
                f.backend.submitEntered=new CountDownLatch(1);f.backend.submitRelease=new CountDownLatch(1);
                ExecutorService worker=Executors.newSingleThreadExecutor();
                try{
                    Future<Boolean> inFlight=worker.submit(f.box::pump);await(f.backend.submitEntered);
                    nonblocking(()->{f.box.closeUi();check(f.box.read()==null,"closed UI");});
                    check(f.journal.load().dirty(),"durable intent retained");
                    f.backend.submitRelease.countDown();inFlight.get(5,TimeUnit.SECONDS);
                    check(f.journal.load().mode==Mode.BOUND&&f.backend.calls.get()==1,"owned after claimed start");
                    check(f.box.status()==AsyncSessionMailbox.Status.CLOSED,"no UI reopening");
                }finally{f.backend.submitRelease.countDown();worker.shutdownNow();}
            }
        });
        test("write failure before dispatch produces no backend effect",()->{
            try(Fixture f=new Fixture()){
                Store actual=f.journal.store();
                f.install(new Store(){
                    public Record load()throws IOException{return actual.load();}
                    public void save(Record a,Record b)throws IOException{throw new IOException("fixture disk failure");}
                });
                f.cycle();f.box.submit(f.request(Action.START));f.cycle();
                check(f.backend.calls.get()==0&&!f.journal.load().dirty(),"not dispatched");
                check(f.box.read()==null&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"blocked");
            }
        });
        test("external corruption after enqueue prevents dispatch and is not reset",()->{
            try(Fixture f=new Fixture()){
                f.box.submit(f.request(Action.START));Path marker=f.directory.resolve("recovery.marker");
                byte[] damaged=new byte[]{1,2,3};Files.write(marker,damaged);f.cycle();
                check(f.backend.calls.get()==0&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"no effects");
                check(java.util.Arrays.equals(damaged,Files.readAllBytes(marker)),"no silent rewrite");
                rejected(()->f.journal.load());
            }
        });
        test("missing dirty marker blocks reopen, no implicit clean initialization",()->{
            try(Fixture f=new Fixture()){
                f.live();f.box.closeUi();f.journal.close();Files.delete(f.directory.resolve("recovery.marker"));
                rejected(()->RecoveryJournal.open(f.directory));
                check(!Files.exists(f.directory.resolve("recovery.marker")),"no silent bootstrap");
                check(f.backend.calls.get()==1,"only the prior start");
            }
        });
        test("uncertain write after atomic commit still never dispatches, survives reopen",()->{
            try(Fixture f=new Fixture()){
                Store actual=f.journal.store();
                f.install(new Store(){
                    public Record load()throws IOException{return actual.load();}
                    public void save(Record a,Record b)throws IOException{actual.save(a,b);throw new IOException("fixture lost storage acknowledgement");}
                });
                f.cycle();f.box.submit(f.request(Action.START));f.cycle();
                check(f.backend.calls.get()==0&&f.journal.load().mode==Mode.START_PENDING,"uncertain marker");
                f.restart();f.cycle();check(f.box.read()==null&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"reopen dirty");
                check(f.backend.calls.get()==0,"no resend");
            }
        });
        test("delivery unknown before dispatch, marker blocks restart and no replay",()->{
            try(Fixture f=new Fixture()){
                f.backend.m.loseBeforeDispatch=true;f.box.submit(f.request(Action.START));f.cycle();
                check(f.journal.load().mode==Mode.START_PENDING&&f.backend.m.starts==0,"pending");
                f.restart();f.cycle();check(f.box.read()==null&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"persisted");
                rejected(()->f.box.submit(new Request(new RequestId("new-client",1),Action.START,f.backend.m.read())));
                check(f.backend.calls.get()==1,"no new send");
                f.backend.m.deliverDeferred();f.cycle();
                check(f.journal.load().mode==Mode.BOUND&&f.box.read()==null,"bound but restarted");
                f.backend.m.disconnected(f.backend.m.read().binding);f.cycle();
                f.backend.m.recovered(f.backend.m.read().binding);f.cycle();
                check(!f.journal.load().dirty()&&f.box.read().phase==Phase.ERROR,"correlated recovery");
            }
        });
        test("lost ACK after actual synthetic start reconciles, never resends",()->{
            try(Fixture f=new Fixture()){
                f.backend.m.loseAfterDispatch=true;f.box.submit(f.request(Action.START));f.cycle();
                check(f.journal.load().mode==Mode.START_PENDING&&f.box.read()==null&&f.backend.m.starts==1,"lost ACK");
                f.backend.m.readFails=false;f.cycle();
                check(f.box.read().phase==Phase.STARTING&&f.journal.load().mode==Mode.BOUND&&f.backend.calls.get()==1,"resolved");
            }
        });
        test("start rejection clears only with native unowned and receipt clean",()->{
            try(Fixture f=new Fixture()){
                f.backend.m.rejectAtDispatch=true;f.box.submit(f.request(Action.START));f.cycle();
                check(!f.journal.load().dirty()&&f.backend.m.starts==0,"explicit safe rejection");
                check(f.box.read()!=null&&f.box.read().disposition.outcome==Outcome.REJECTED,"correlated rejection visible");
            }
        });
        test("start ACK skipped acceptance snapshot never adopts later binding",()->{
            try(Fixture f=new Fixture()){
                f.backend.m.loseAfterDispatch=true;f.box.submit(f.request(Action.START));f.cycle();
                f.backend.m.readFails=false;Binding b=f.backend.m.read().binding;f.backend.m.ready(b,1);
                f.cycle();check(f.journal.load().mode==Mode.START_PENDING&&f.box.read()==null,"no STARTING ACK snapshot");
                check(f.journal.load().floor==f.backend.m.read().revision,"persist later revision");
                f.backend.m.disconnected(b);f.backend.m.recovered(b);f.cycle();
                check(f.journal.load().dirty()&&f.backend.calls.get()==1,"unbound receipt not enough");
            }
        });
        test("restart with known active binding blocks even same manager until receipt",()->{
            try(Fixture f=new Fixture()){
                Binding b=f.live();long floor=f.journal.load().floor;f.restart();f.cycle();
                check(f.journal.load().floor>=floor&&f.box.read()==null&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"active before restart");
                rejected(()->f.box.submit(new Request(new RequestId("new-ui",1),Action.STOP,f.backend.m.read())));
                f.backend.m.disconnected(b);f.cycle();f.backend.m.recovered(b);f.cycle();
                check(!f.journal.load().dirty()&&f.box.read()!=null&&f.box.read().phase==Phase.ERROR,"same binding recovery");
            }
        });
        test("restart while stop pending requires correlated receipt",()->{
            try(Fixture f=new Fixture()){
                Binding b=f.live();f.box.submit(f.request(Action.STOP));f.cycle();
                check(f.journal.load().mode==Mode.STOP_PENDING,"stop journal");
                f.restart();f.cycle();check(f.box.read()==null,"restarted restoring");
                f.backend.m.recovered(b);f.cycle();
                check(f.box.read().phase==Phase.IDLE&&!f.journal.load().dirty(),"closed through receipt");
                check(f.backend.calls.get()==2,"no repeated stop");
            }
        });
        test("lost stop ACK blocks restart and reconciles without resending",()->{
            try(Fixture f=new Fixture()){
                Binding b=f.live();f.backend.m.loseAfterDispatch=true;f.box.submit(f.request(Action.STOP));f.cycle();
                check(f.journal.load().mode==Mode.STOP_PENDING&&f.box.read()==null,"uncertain stop");
                f.restart();f.cycle();check(f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"restart blocks");
                f.backend.m.readFails=false;f.cycle();check(f.box.read()==null&&f.journal.load().dirty(),"still restoring");
                f.backend.m.recovered(b);f.cycle();
                check(f.box.read().phase==Phase.IDLE&&!f.journal.load().dirty()&&f.backend.calls.get()==2,"restored no replay");
            }
        });
        test("explicit stop rejection retains binding; only manual reconfirmation retries",()->{
            try(Fixture f=new Fixture()){
                Binding b=f.live();f.backend.m.rejectAtDispatch=true;f.box.submit(f.request(Action.STOP));f.cycle();
                check(f.journal.load().mode==Mode.BOUND&&f.box.read().disposition.outcome==Outcome.REJECTED,"retained binding");
                f.cycle();check(f.backend.calls.get()==2,"no automatic retry");
                f.box.submit(f.request(Action.STOP));f.cycle();
                check(f.journal.load().mode==Mode.STOP_PENDING,"new explicit stop");
                f.backend.m.recovered(b);f.cycle();check(!f.journal.load().dirty()&&f.backend.calls.get()==3,"receipt");
            }
        });
        test("old or foreign receipt cannot clear durable binding",()->{
            for(boolean old:new boolean[]{true,false})try(Fixture f=new Fixture()){
                Binding b=f.live();Snapshot s=f.backend.m.read();
                RecoveryReceipt receipt=new RecoveryReceipt(old?b:new Binding(b.incarnation,"foreign"),old?s.revision:s.revision+1);
                f.backend.override=new Snapshot(s.incarnation,s.revision+1,Phase.IDLE,Source.NATIVE,Reason.RECOVERY_VERIFIED,
                    null,SimulatedManager.good(),YES,NO,NO,s.disposition,receipt);
                f.cycle();check(f.journal.load().locked&&f.journal.load().dirty(),"bad receipt latch");
                f.restart();f.cycle();check(f.box.read()==null,"latch persisted");
            }
        });
        test("identity change and revision equivocation persist locked marker",()->{
            for(boolean changeEpoch:new boolean[]{true,false})try(Fixture f=new Fixture()){
                f.live();Snapshot s=f.backend.m.read();
                if(changeEpoch){SimulatedManager other=new SimulatedManager("foreign");other.admission(SimulatedManager.good(),Source.NATIVE);f.backend.override=other.read();}
                else f.backend.override=alter(s,s.revision,Phase.READY,Source.NATIVE,s.binding,YES,NO,s.disposition,null);
                f.cycle();check(f.journal.load().locked&&f.box.read()==null,"identity conflict");
                f.restart();f.cycle();check(f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"durable latch");
            }
        });
        test("incomplete recovery latches across restart even with later idle label",()->{
            try(Fixture f=new Fixture()){
                Binding b=f.live();f.backend.m.disconnected(b);f.cycle();
                f.backend.m.readback(b,true,true,true,true,true,true,false,true);f.cycle();
                check(f.journal.load().locked,"native proof missing");
                f.restart();f.cycle();check(f.box.read()==null,"cannot clear");
            }
        });
        test("read failure and stale cache suppress live without clearing marker",()->{
            try(Fixture f=new Fixture()){
                f.live();f.backend.failRead=true;f.cycle();
                check(f.box.read()==null&&f.journal.load().dirty()&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"not live");
                f.backend.failRead=false;f.cycle();check(f.box.read().source==Source.CARPLAY,"fresh coherent read");
                f.clock.addAndGet(101);check(f.box.read()==null&&f.box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"aged live");
            }
        });
        test("old immutable request replay rejected after recovery",()->{
            try(Fixture f=new Fixture()){
                Request old=f.request(Action.START);f.box.submit(old);f.cycle();
                Binding b=f.box.read().binding;f.backend.m.disconnected(b);f.cycle();f.backend.m.recovered(b);f.cycle();
                rejected(()->f.box.submit(old));check(f.backend.calls.get()==1,"no replay");
            }
        });
        test("previous MenuSessionBridge uses async mailbox without blocking",()->{
            try(Fixture f=new Fixture()){
                MenuSessionBridge ui=new MenuSessionBridge(f.box,"bridge-fixture");
                ui.refresh();check(ui.setPreference(true)&&ui.askStart()&&ui.confirmStart(),"manual start queued");
                check(ui.view().requestPending&&!ui.view().canStart,"unknown response remains pending");
                f.cycle();check(ui.refresh().phase==Phase.STARTING&&!ui.view().requestPending,"matching ack");
                Binding b=f.box.read().binding;f.backend.m.ready(b,1);f.cycle();f.backend.m.live(b,2,1);f.cycle();
                check(ui.refresh().source==Source.CARPLAY&&ui.askStop()&&ui.confirmStop(),"stop queued");
                f.cycle();check(ui.refresh().phase==Phase.RESTORING,"restore");
                f.backend.m.recovered(b);f.cycle();check(ui.refresh().phase==Phase.IDLE&&!f.journal.load().dirty(),"receipt");
            }
        });
        test("abrupt child JVM exit preserves intent",()->{
            Path crashDir=root.resolve("abrupt");
            try(RecoveryJournal j=RecoveryJournal.open(crashDir)){
                check(j.load().mode==Mode.START_PENDING,"child persisted intent before halt");
                check(Files.isRegularFile(crashDir.resolve("fixture-effect")),"synthetic dispatch marker");
                Backend b=new Backend("crash-manager");b.checkJournal=false;
                AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(b,j.store()),()->100L,100);
                box.pump();check(box.read()==null&&box.status()==AsyncSessionMailbox.Status.RECOVERY_REQUIRED,"dirty restart blocked");
                check(b.calls.get()==0,"no replay after process exit");
            }
        });
        System.out.println("PASS "+cases+" async/recovery scenarios; "+checks+" checks");
    }
}
