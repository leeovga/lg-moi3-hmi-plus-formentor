package moi3.performance.carplaycontract;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.LongSupplier;
import static moi3.performance.carplaycontract.SessionContract.*;

/**
 * Standalone lifecycle candidate. No firmware paths, vehicle service or native
 * adapter. The caller supplies the test journal and synthetic backend.
 * All open/read/dispatch/write/close I/O stays on one dedicated worker.
 */
public final class OfflineSessionRuntime implements LocalPort,AutoCloseable {
    public interface JournalFactory {RecoveryJournal open()throws IOException;}
    private final ScheduledExecutorService worker;
    private final AtomicBoolean closed=new AtomicBoolean();
    private final AtomicReference<AsyncSessionMailbox> mailbox=new AtomicReference<>();
    private final CompletableFuture<Void> termination=new CompletableFuture<>();
    private volatile boolean failed;
    private RecoveryJournal journal; // owned exclusively by worker
    public OfflineSessionRuntime(Port backend,JournalFactory factory,LongSupplier clock,long maxAge,long pollMillis){
        Objects.requireNonNull(backend);Objects.requireNonNull(factory);Objects.requireNonNull(clock);
        if(maxAge<=0||pollMillis<=0)throw new IllegalArgumentException("positive fixture policy required");
        worker=Executors.newSingleThreadScheduledExecutor(r->{
            Thread t=new Thread(r,"offline-carplay-fixture");t.setDaemon(true);return t;
        });
        worker.execute(()->{
            if(closed.get())return;
            try{
                journal=factory.open();
                AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(backend,journal.store()),clock,maxAge);
                mailbox.set(box);
                // Close racing initialization must not enable an unpublished UI.
                if(closed.get())box.closeUi();
                else box.pump();
            }catch(IOException|RuntimeException failure){failed=true;}
        });
        // Fixture interval only; no verified production polling/timeout yet.
        worker.scheduleWithFixedDelay(()->{
            AsyncSessionMailbox box=mailbox.get();
            if(!closed.get()&&!failed&&box!=null)box.pump();
        },pollMillis,pollMillis,TimeUnit.MILLISECONDS);
    }
    @Override public LocalObservation observeLocal(){
        if(closed.get())return new LocalObservation(LocalStatus.CLOSED,null);
        if(failed)return new LocalObservation(LocalStatus.RECOVERY_REQUIRED,null);
        AsyncSessionMailbox box=mailbox.get();
        return box==null?new LocalObservation(LocalStatus.INITIALIZING,null):box.observeLocal();
    }
    @Override public Snapshot read(){return observeLocal().snapshot;}
    @Override public void submit(Request r){
        AsyncSessionMailbox box=mailbox.get();
        if(closed.get()||failed||box==null)throw new IllegalStateException("runtime not accepting");
        box.submit(r);
    }
    /** UI closure is not an implicit STOP. Do not interrupt a claimed send. */
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;
        AsyncSessionMailbox box=mailbox.get();if(box!=null)box.closeUi();
        worker.execute(()->{
            try{
                AsyncSessionMailbox latest=mailbox.get();
                if(latest!=null)latest.closeUi();
                if(journal!=null)journal.close();
                termination.complete(null);
            }catch(IOException|RuntimeException failure){termination.completeExceptionally(failure);}
        });
        // No shutdownNow: the owner must retain the lock until I/O finishes.
        worker.shutdown();
    }
    /** Test/owner thread only, NEVER the UI. */
    public void awaitClosed(long timeout,TimeUnit unit)throws InterruptedException,ExecutionException,TimeoutException{
        termination.get(timeout,unit);
    }
}
