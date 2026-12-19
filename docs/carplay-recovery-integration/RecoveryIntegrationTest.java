package moi3.performance.carplaycontract;

import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;
import static moi3.performance.carplaycontract.RecoveryJournal.Mode;

public final class RecoveryIntegrationTest {
    private static Path root;
    private static int cases,checks;
    private interface Checked {void run()throws Exception;}
    private static void test(String name,Checked action)throws Exception{
        try{action.run();cases++;System.out.println("PASS "+name);}
        catch(Throwable e){throw new AssertionError(name,e);}
    }
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    private static void rejects(Checked task)throws Exception{
        try{task.run();}catch(IllegalArgumentException|IllegalStateException|IOException expected){checks++;return;}
        throw new AssertionError("expected rejection");
    }
    /** Public fixture methods permit the actual candidate presenter to be tested
     * from its own package; never linked by the native menu facade. */
    public static final class Harness implements AutoCloseable {
        final Path directory;
        final SimulatedManagerV2 manager;
        RecoveryJournal journal;
        AsyncSessionMailbox box;
        final AtomicLong clock=new AtomicLong(100);
        long seq;
        public Harness(Path directory,Transport transport)throws IOException{
            this.directory=directory;manager=new SimulatedManagerV2("manager-fixture",transport);
            manager.admission(SimulatedManagerV2.good(),Source.NATIVE);
            journal=RecoveryJournal.createFixture(directory);install();pump();
        }
        private void install(){box=new AsyncSessionMailbox(new DurableSessionGate(manager,journal.store()),clock::get,100);}
        public LocalPort port(){return box;}
        public void pump(){if(!box.pump())throw new AssertionError("fixture pump");}
        public void start(){box.submit(new Request(new RequestId("fixture-client",++seq),Action.START,box.read()));pump();}
        public void stop(){box.submit(new Request(new RequestId("fixture-client",++seq),Action.STOP,box.read()));pump();}
        public void ready(){manager.ready(manager.read().binding,1);pump();}
        public void live(){manager.live(manager.read().binding,2,1);pump();}
        public void disconnect(){manager.disconnected(manager.read().binding);pump();}
        public void recover(){manager.recovered(manager.read().binding);pump();}
        public void lateDisconnect(Binding b){manager.disconnected(b);pump();}
        public void changedRevision(){manager.admission(SimulatedManagerV2.good(),Source.NATIVE);pump();}
        public void expire(){clock.addAndGet(101);}
        public void transport(Transport next){manager.transport(next);}
        public void restart()throws IOException{box.closeUi();journal.close();journal=RecoveryJournal.open(directory);install();pump();}
        public boolean dirty()throws IOException{return journal.load().dirty();}
        public int starts(){return manager.starts;}
        public int submissions(){return manager.submissions;}
        @Override public void close()throws IOException{box.closeUi();journal.close();}
    }
    private static Harness fixture(Transport t)throws IOException{return new Harness(Files.createTempDirectory(root,"case-"),t);}
    private static Snapshot alter(Snapshot s,long revision,Binding b,Disposition d,RecoveryReceipt r){
        return new Snapshot(s.incarnation,revision,s.phase,s.source,s.reason,b,s.admission,s.fresh,s.ownLease,s.liveEvidence,d,r);
    }
    private static void barrier(CountDownLatch latch)throws InterruptedException{
        if(!latch.await(5,TimeUnit.SECONDS))throw new AssertionError("fixture barrier timeout");
    }
    private static void awaitStatus(LocalPort port,LocalStatus expected)throws InterruptedException{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(port.observeLocal().status!=expected&&System.nanoTime()<deadline)Thread.sleep(2);
        check(port.observeLocal().status==expected,"expected local status "+expected);
    }
    private static void nonblocking(Checked task)throws Exception{
        ExecutorService ui=Executors.newSingleThreadExecutor();
        try{ui.submit(()->{task.run();return null;}).get(2,TimeUnit.SECONDS);}
        finally{ui.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        root=Paths.get(args[0]);
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            test(t+" happy path through real mailbox, durable marker and bridge",()->{
                try(Harness h=fixture(t)){
                    MenuSessionBridge ui=new MenuSessionBridge(h.port(),"ui-fixture");ui.refresh();
                    check(ui.view().localStatus==LocalStatus.AVAILABLE&&ui.view().transport==Transport.UNKNOWN,"idle has no transport");
                    check(ui.setPreference(true)&&ui.askStart()&&ui.confirmStart(),"start queued");
                    check(ui.view().localStatus==LocalStatus.COMMAND_PENDING&&!ui.view().canStop&&!ui.view().canStart,"pending blocks");
                    h.pump();check(ui.refresh().phase==Phase.STARTING&&ui.view().transport==t,"bound acceptance");
                    check(h.journal.load().transport==t&&h.journal.load().mode==Mode.BOUND,"transport persisted");
                    h.ready();h.live();check(ui.refresh().source==Source.CARPLAY&&ui.view().transport==t,"live synthetic");
                    check(ui.askStop()&&ui.confirmStop(),"stop queued");h.pump();
                    check(ui.refresh().phase==Phase.RESTORING&&h.journal.load().mode==Mode.STOP_PENDING,"restoring");
                    h.recover();check(ui.refresh().source==Source.NATIVE&&ui.view().transport==Transport.UNKNOWN&&!h.dirty(),"restored");
                    check(h.submissions()==2,"exactly two requests");
                }
            });
            test(t+" delayed ACK with READY/LIVE binding is now recoverable",()->{
                try(Harness h=fixture(t)){
                    MenuSessionBridge ui=new MenuSessionBridge(h.port(),"delay-ui");ui.refresh();
                    h.manager.loseAfterDispatch=true;check(ui.setPreference(true)&&ui.askStart()&&ui.confirmStart(),"manual start");h.pump();
                    check(ui.refresh().requestPending&&h.journal.load().mode==Mode.START_PENDING,"uncertain");
                    h.manager.readFails=false;Binding b=h.manager.read().binding;
                    h.manager.ready(b,1);h.manager.live(b,2,1);h.pump();
                    check(h.box.read().source==Source.CARPLAY&&h.box.read().disposition.binding.equals(b),"late ack bound");
                    check(h.journal.load().transport==t&&h.journal.load().mode==Mode.BOUND,"persist late binding");
                    check(!ui.refresh().requestPending&&ui.view().source==Source.CARPLAY&&ui.view().transport==t,"UI reconciles same ACK");
                    check(h.submissions()==1,"no replay");
                }
            });
            test(t+" recovered before first ACK observation resolves correlated START",()->{
                try(Harness h=fixture(t)){
                    h.manager.loseAfterDispatch=true;h.start();h.manager.readFails=false;
                    Binding b=h.manager.read().binding;
                    h.manager.disconnected(b);h.manager.recovered(b);h.pump();
                    check(h.box.read().source==Source.NATIVE&&!h.dirty(),"same binding receipt after ACK");
                    check(h.submissions()==1,"no replay");
                }
            });
            test(t+" restart during unresolved START never dispatches, even if later live",()->{
                try(Harness h=fixture(t)){
                    h.manager.loseAfterDispatch=true;h.start();h.restart();
                    MenuSessionBridge ui=new MenuSessionBridge(h.port(),"reopened-ui");
                    check(ui.refresh().localStatus==LocalStatus.RECOVERY_REQUIRED&&ui.view().phase==Phase.RECOVERY_REQUIRED,"new UI sees durable lock");
                    check(!ui.setPreference(true)&&!ui.askStart()&&!ui.askStop(),"no action");
                    h.manager.readFails=false;Binding b=h.manager.read().binding;
                    h.manager.ready(b,1);h.manager.live(b,2,1);h.pump();
                    check(h.box.read()==null&&h.journal.load().mode==Mode.BOUND,"only reconcile identity, no live publication after restart");
                    h.disconnect();h.recover();check(ui.refresh().source==Source.NATIVE&&!h.dirty(),"verified restart recovery");
                    check(h.submissions()==1,"no automatic send");
                }
            });
            test(t+" disconnect and incomplete restore block new UI",()->{
                try(Harness h=fixture(t)){
                    h.start();h.ready();h.live();h.disconnect();
                    Binding b=h.manager.read().binding;
                    h.manager.readback(b,true,true,true,true,true,true,false,true);h.pump();h.restart();
                    MenuSessionBridge ui=new MenuSessionBridge(h.port(),"new-ui");
                    check(ui.refresh().phase==Phase.RECOVERY_REQUIRED&&ui.view().source==Source.UNKNOWN,"blocked and no stale source");
                    check(h.journal.load().locked&&!ui.view().canStart&&!ui.view().canStop,"persistent latch");
                }
            });
        }
        test("unknown transport cannot produce accepted fixture start",()->{
            try(Harness h=fixture(Transport.UNKNOWN)){
                h.start();check(h.starts()==0&&h.box.read().disposition.outcome==Outcome.REJECTED&&!h.dirty(),"unknown rejected");
                rejects(()->new Binding("manager","session",Transport.UNKNOWN));
            }
        });
        test("accepted ACK binding required; STOP disposition names target",()->{
            RequestId id=new RequestId("ui",1);Binding b=new Binding("m","s",Transport.WIRED);
            rejects(()->new Disposition(id,Action.START,Outcome.ACCEPTED,1,null));
            rejects(()->new Disposition(id,Action.START,Outcome.REJECTED,1,b));
            rejects(()->new Disposition(id,Action.STOP,Outcome.ACCEPTED,1,null));
            rejects(()->new Disposition(id,Action.STOP,Outcome.REJECTED,1,null));
            check(new Disposition(id,Action.STOP,Outcome.REJECTED,1,b).binding.equals(b),"rejected stop exact target");
        });
        test("delayed START ACK from another binding or transport cannot adopt current one",()->{
            for(boolean sameId:new boolean[]{false,true})try(Harness h=fixture(Transport.WIRED)){
                h.manager.loseAfterDispatch=true;h.start();h.manager.readFails=false;
                Snapshot s=h.manager.read();Binding foreign=new Binding(s.incarnation,sameId?s.binding.session:"foreign",Transport.WIRELESS);
                Disposition wrong=new Disposition(s.disposition.id,Action.START,Outcome.ACCEPTED,s.disposition.revision,foreign);
                h.manager.override(alter(s,s.revision+1,s.binding,wrong,null));h.pump();
                check(h.journal.load().locked&&h.box.read()==null,"mismatched ACK");
                h.restart();check(h.box.status()==LocalStatus.RECOVERY_REQUIRED,"latched after restart");
            }
        });
        test("STOP ACK with foreign transport cannot release journal",()->{
            try(Harness h=fixture(Transport.WIRELESS)){
                h.start();h.ready();h.live();h.manager.loseAfterDispatch=true;h.stop();
                h.manager.readFails=false;Snapshot s=h.manager.read();
                Binding wrong=new Binding(s.incarnation,s.binding.session,Transport.WIRED);
                h.manager.override(alter(s,s.revision+1,s.binding,new Disposition(s.disposition.id,Action.STOP,Outcome.ACCEPTED,s.disposition.revision,wrong),null));
                h.pump();check(h.journal.load().locked&&h.dirty(),"no release");
            }
        });
        test("receipt for same session string but other transport does not clear",()->{
            try(Harness h=fixture(Transport.WIRED)){
                h.start();h.disconnect();Binding b=h.manager.read().binding;
                h.manager.recovered(b);Snapshot s=h.manager.read();
                RecoveryReceipt bad=new RecoveryReceipt(new Binding(b.incarnation,b.session,Transport.WIRELESS),s.revision);
                h.manager.override(alter(s,s.revision,null,s.disposition,bad));h.pump();
                check(h.dirty()&&h.journal.load().locked,"foreign receipt");
            }
        });
        test("changing wired to wireless requires recovered prior session and new explicit START",()->{
            try(Harness h=fixture(Transport.WIRED)){
                h.start();Binding old=h.box.read().binding;h.live();
                h.transport(Transport.WIRELESS);h.pump();check(h.box.read().binding.equals(old),"no silent switch");
                h.disconnect();h.recover();h.start();Binding next=h.box.read().binding;
                check(!next.equals(old)&&next.transport==Transport.WIRELESS&&h.starts()==2,"new identity");
                h.lateDisconnect(old);check(h.box.read().binding.equals(next),"old callback ignored");
            }
        });
        test("format v1 never upgrades or silently clears even CLEAN",()->{
            Path d=Files.createTempDirectory(root,"old-");
            String payload="CPRECOVERY-1\nCLEAN\n0\n-\n-\n0\n0\n-\n0\n";
            byte[] sum=java.security.MessageDigest.getInstance("SHA-256").digest(payload.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            StringBuilder hex=new StringBuilder();for(byte b:sum)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            byte[] raw=(payload+hex+"\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            Path marker=d.resolve("recovery.marker");Files.write(marker,raw);
            rejects(()->RecoveryJournal.open(d));
            check(java.util.Arrays.equals(raw,Files.readAllBytes(marker)),"v1 preserved");
        });
        test("local observation cannot mix unavailable status and snapshot",()->{
            try(Harness h=fixture(Transport.WIRED)){
                rejects(()->new LocalObservation(LocalStatus.RECOVERY_REQUIRED,h.box.read()));
                rejects(()->new LocalObservation(LocalStatus.AVAILABLE,null));
                h.start();h.ready();h.live();h.expire();
                LocalObservation o=h.box.observeLocal();check(o.status==LocalStatus.RECOVERY_REQUIRED&&o.snapshot==null,"no stale video");
            }
        });
        test("worker initialization and close never make UI wait for journal open",()->{
            Path d=Files.createTempDirectory(root,"runtime-");CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
            AtomicReference<Thread> owner=new AtomicReference<>();
            SimulatedManagerV2 m=new SimulatedManagerV2("runtime-fixture",Transport.WIRED);
            m.admission(SimulatedManagerV2.good(),Source.NATIVE);
            OfflineSessionRuntime runtime=new OfflineSessionRuntime(m,()->{
                owner.set(Thread.currentThread());entered.countDown();
                try{barrier(release);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
                return RecoveryJournal.createFixture(d);
            },System::nanoTime,TimeUnit.SECONDS.toNanos(1),10);
            try{
                barrier(entered);nonblocking(()->{
                    check(owner.get()!=Thread.currentThread(),"worker owner");
                    check(runtime.observeLocal().status==LocalStatus.INITIALIZING,"initializing");
                    runtime.close();check(runtime.observeLocal().status==LocalStatus.CLOSED,"closed immediately");
                });
                release.countDown();runtime.awaitClosed(5,TimeUnit.SECONDS);
                try(RecoveryJournal j=RecoveryJournal.open(d)){check(!j.load().dirty(),"closed clean journal");}
            }finally{release.countDown();runtime.close();runtime.awaitClosed(5,TimeUnit.SECONDS);}
        });
        test("failed open exposes recovery required without backend calls",()->{
            Path d=Files.createTempDirectory(root,"missing-");AtomicInteger calls=new AtomicInteger();
            Port backend=new Port(){public Snapshot read(){calls.incrementAndGet();return null;}public void submit(Request r){calls.incrementAndGet();}};
            try(OfflineSessionRuntime runtime=new OfflineSessionRuntime(backend,()->RecoveryJournal.open(d),System::nanoTime,1000,10)){
                awaitStatus(runtime,LocalStatus.RECOVERY_REQUIRED);
                check(calls.get()==0&&runtime.read()==null,"no backend activity");
                runtime.close();runtime.awaitClosed(5,TimeUnit.SECONDS);
            }
        });
        test("close while worker submit blocked holds journal lock through completion",()->{
            Path d=Files.createTempDirectory(root,"worker-");CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
            AtomicInteger submits=new AtomicInteger();
            SimulatedManagerV2 m=new SimulatedManagerV2("runtime-fixture",Transport.WIRELESS);m.admission(SimulatedManagerV2.good(),Source.NATIVE);
            Port backend=new Port(){
                public Snapshot read(){return m.read();}
                public void submit(Request r){submits.incrementAndGet();entered.countDown();try{barrier(release);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}m.submit(r);}
            };
            OfflineSessionRuntime runtime=new OfflineSessionRuntime(backend,()->RecoveryJournal.createFixture(d),System::nanoTime,TimeUnit.SECONDS.toNanos(2),10);
            try{
                awaitStatus(runtime,LocalStatus.AVAILABLE);
                runtime.submit(new Request(new RequestId("runtime-ui",1),Action.START,runtime.read()));barrier(entered);
                nonblocking(()->{runtime.close();check(runtime.observeLocal().status==LocalStatus.CLOSED,"UI closed");});
                rejects(()->RecoveryJournal.open(d));
                release.countDown();runtime.awaitClosed(5,TimeUnit.SECONDS);
                try(RecoveryJournal j=RecoveryJournal.open(d)){check(j.load().mode==Mode.BOUND&&j.load().transport==Transport.WIRELESS,"journal kept through claimed send");}
                check(submits.get()==1,"no implicit stop or retry");
            }finally{release.countDown();runtime.close();runtime.awaitClosed(5,TimeUnit.SECONDS);}
        });
        System.out.println("PASS "+cases+" integration scenarios; "+checks+" checks");
    }
}
