package moi3.performance.carplaycontract;

import java.nio.file.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/** Child JVM fixture: halt after the durable START intention, during synthetic submit. */
public final class CrashProbe {
    public static void main(String[] args)throws Exception{
        Path dir=Paths.get(args[0]);Files.createDirectory(dir);
        RecoveryJournal journal=RecoveryJournal.createFixture(dir);
        SimulatedManager m=new SimulatedManager("crash-manager");m.admission(SimulatedManager.good(),Source.NATIVE);
        Port backend=new Port(){
            public Snapshot read(){return m.read();}
            public void submit(Request r){
                try{
                    if(journal.load().mode!=RecoveryJournal.Mode.START_PENDING)
                        throw new AssertionError("not journaled before dispatch");
                    Files.write(dir.resolve("fixture-effect"),new byte[]{1},StandardOpenOption.CREATE_NEW);
                }catch(java.io.IOException e){throw new AssertionError(e);}
                Runtime.getRuntime().halt(73); // ONLY this disposable child test JVM; no vehicle I/O
            }
        };
        AsyncSessionMailbox box=new AsyncSessionMailbox(new DurableSessionGate(backend,journal.store()),()->100L,100);
        box.pump();box.submit(new Request(new RequestId("crash-ui",1),Action.START,box.read()));box.pump();
        throw new AssertionError("expected synthetic process exit");
    }
}
