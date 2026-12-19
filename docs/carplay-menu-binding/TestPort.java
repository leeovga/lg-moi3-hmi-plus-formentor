package moi3.performance.carplaycontract;

import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/** Test adapter around the unchanged, previous test-only SimulatedManager. */
public final class TestPort implements Port {
    private final SimulatedManager m=new SimulatedManager("fixture-manager");
    public TestPort(boolean compatible) {
        if(compatible)m.admission(SimulatedManager.good(),Source.NATIVE);
    }
    public Snapshot read(){return m.read();}
    public void submit(Request r){m.submit(r);}
    public int starts(){return m.starts;}
    public int restores(){return m.restores;}
    public int submissions(){return m.submissions;}
    public Binding binding(){return m.read().binding;}
    public void ready(long seq){m.ready(binding(),seq);}
    public void live(long seq,long generation){m.live(binding(),seq,generation);}
    public void disconnect(){m.disconnected(binding());}
    public void recover(){m.recovered(binding());}
    public void invalidRecovery(){m.readback(binding(),true,true,true,true,true,true,false,true);}
    public void timeout(){m.timeout(binding());}
    public void identityLost(){m.identityLost();}
    public void readFails(boolean value){m.readFails=value;}
    public void loseBeforeDispatch(){m.loseBeforeDispatch=true;}
    public void loseAfterDispatch(){m.loseAfterDispatch=true;}
    public void deliverDeferred(){m.deliverDeferred();}
    public void rejectAtDispatch(){m.rejectAtDispatch=true;}
    public void changedRevision(){m.admission(SimulatedManager.good(),Source.NATIVE);}
    public void aaBusy(){m.admission(new Admission(YES,YES,YES,NO,YES,YES),Source.ANDROID_AUTO);}
    public void parkedUnknown(){m.admission(new Admission(YES,YES,UNKNOWN,YES,YES,YES),Source.NATIVE);}
    public void loseGate(long seq){m.observe(binding(),seq,true,Phase.LIVE,false,true,false,1,true,true,true,true);}
    public void lateDisconnect(Binding old){m.disconnected(old);}
}
