package moi3.fullscreen.diagnostic;

import de.vw.mib.hmi.internal.CommonHmiServices;
import static moi3.fullscreen.diagnostic.HostProximitySession.*;
import static moi3.fullscreen.diagnostic.GlobalProximityProbe.Context;

/** Test-only host/lease, never an OEM acquisition implementation. */
public final class HostProximitySessionTest {
    private static int cases;
    private static void require(boolean value){if(!value)throw new AssertionError();}
    private static void test(String name,Runnable task){task.run();cases++;System.out.println("PASS host: "+name);}
    private static void rejected(Runnable action){boolean caught=false;try{action.run();}catch(IllegalStateException e){caught=true;}require(caught);}
    private static final class Fixture implements Lease,LeaseProvider {
        final GlobalProximityProbeTest.Pool pool=new GlobalProximityProbeTest.Pool();
        long now=1000000000L;
        boolean absent,revoked,failAcquire,failHealth,failRelease,missingCommon,failClock;
        int acquires,commonCalls,releases,revokeAfterReads=-1;
        final HostProximitySession host=new HostProximitySession(this,()->{if(failClock)throw new IllegalStateException();return now;});
        @Override public Lease acquire(){acquires++;if(failAcquire)throw new IllegalStateException();return absent?null:this;}
        @Override public CommonHmiServices common(){commonCalls++;return missingCommon?null:()->pool;}
        @Override public boolean isCurrent(){if(failHealth)throw new IllegalStateException();return !revoked&&(revokeAfterReads<0||pool.reads<revokeAfterReads);}
        @Override public void release(){require(pool.unregisters==pool.registers);releases++;if(failRelease)throw new IllegalStateException();}
        void advance(long ms){now+=ms*1000000;}
        void pulse(boolean near){advance(100);pool.value=near;pool.deliver(1647);}
        void status(State state,Reason reason){require(host.state()==state&&host.reason()==reason&&!host.vehicleTestAllowed());}
        void cleaned(){require(acquires==1&&pool.registers==1&&pool.unregisters==1&&releases==1);host.tick();host.close();require(releases==1&&pool.unregisters==1);}
    }
    public static void main(String[] args){
        test("tick never implicitly acquires",()->{Fixture f=new Fixture();f.host.tick();f.host.mark(Context.HOME);require(f.acquires==0&&f.commonCalls==0);f.status(State.READY,Reason.NONE);});
        test("close before start is terminal",()->{Fixture f=new Fixture();f.host.close();rejected(f.host::start);require(f.acquires==0);f.status(State.STOPPED,Reason.REQUESTED);});
        test("missing lease fails without reads",()->{Fixture f=new Fixture();f.absent=true;f.host.start();f.status(State.FAILED,Reason.LEASE_UNAVAILABLE);require(f.acquires==1&&f.commonCalls==0&&f.pool.registers==0);rejected(f.host::start);});
        test("acquisition failure is caught",()->{Fixture f=new Fixture();f.failAcquire=true;f.host.start();f.status(State.FAILED,Reason.LEASE_FAILURE);require(f.releases==0&&f.commonCalls==0);});
        test("revoked before binding prevents provider access",()->{Fixture f=new Fixture();f.revoked=true;f.host.start();f.status(State.FAILED,Reason.LEASE_INVALID);require(f.commonCalls==0&&f.releases==1&&f.pool.registers==0);});
        test("missing CommonHmiServices releases lease",()->{Fixture f=new Fixture();f.missingCommon=true;f.host.start();f.status(State.FAILED,Reason.LEASE_FAILURE);require(f.releases==1&&f.pool.registers==0);});
        test("one lease and subscription through Home/USB/WiFi/Home",()->{Fixture f=new Fixture();f.host.start();for(Context c:new Context[]{Context.HOME,Context.CARPLAY_USB_REPORTED,Context.CARPLAY_WIFI_REPORTED,Context.HOME}){f.host.tick();f.host.mark(c);for(int i=0;i<3;i++){f.pulse(true);f.pulse(false);}f.advance(900);f.host.tick();}require(f.pool.reads==48&&f.commonCalls==1);f.host.close();f.status(State.STOPPED,Reason.REQUESTED);f.cleaned();});
        test("visible context is not authority or reacquisition",()->{Fixture f=new Fixture();f.host.start();f.host.mark(Context.UNKNOWN);f.host.mark(Context.CARPLAY_WIFI_REPORTED);require(f.acquires==1&&f.pool.registers==1&&f.pool.reads==0);f.host.close();f.cleaned();});
        test("revocation observed on tick stops and releases",()->{Fixture f=new Fixture();f.host.start();f.revoked=true;f.host.tick();f.status(State.FAILED,Reason.LEASE_INVALID);f.cleaned();});
        test("revocation before callback suppresses datapool reads",()->{Fixture f=new Fixture();f.host.start();f.revoked=true;f.pulse(true);require(f.pool.reads==0&&f.pool.unregisters==0&&f.releases==0);f.host.tick();f.status(State.FAILED,Reason.LEASE_INVALID);f.cleaned();});
        test("lease check throws and closes",()->{Fixture f=new Fixture();f.host.start();f.failHealth=true;f.host.tick();f.status(State.FAILED,Reason.LEASE_FAILURE);f.cleaned();});
        test("pump silence disables read on next callback",()->{Fixture f=new Fixture();f.host.start();f.advance(3100);f.pulse(true);require(f.pool.reads==0&&f.releases==0);f.host.tick();f.status(State.FAILED,Reason.PUMP_GAP);f.cleaned();});
        test("context mark cannot renew pump lease",()->{Fixture f=new Fixture();f.host.start();f.advance(2000);f.host.mark(Context.HOME);f.advance(1100);f.host.mark(Context.CARPLAY_USB_REPORTED);f.status(State.FAILED,Reason.PUMP_GAP);f.cleaned();});
        test("exact gap boundary allowed then later gap rejected",()->{Fixture f=new Fixture();f.host.start();f.advance(3000);f.host.tick();f.status(State.RUNNING,Reason.NONE);f.advance(3001);f.host.tick();f.status(State.FAILED,Reason.PUMP_GAP);f.cleaned();});
        test("clock regression or fault closes session",()->{Fixture f=new Fixture();f.host.start();f.now--;f.host.tick();f.status(State.FAILED,Reason.CLOCK);f.cleaned();Fixture g=new Fixture();g.host.start();g.failClock=true;g.host.tick();g.status(State.FAILED,Reason.CLOCK);g.cleaned();});
        test("probe duration expires even with healthy pump",()->{Fixture f=new Fixture();f.host.start();for(int i=0;i<120;i++){f.advance(1000);f.host.tick();}f.status(State.STOPPED,Reason.PROBE_FINISHED);require(f.host.probeReason()==GlobalProximityProbe.Reason.TIME_LIMIT);f.cleaned();});
        test("attach fault cleans exact observer before release",()->{Fixture f=new Fixture();f.pool.failAttach=true;f.host.start();f.status(State.FAILED,Reason.PROBE_FAILURE);f.cleaned();});
        test("detach fault quarantines lease without release or retry",()->{Fixture f=new Fixture();f.host.start();f.pool.failDetach=true;f.host.close();f.status(State.FAILED,Reason.DETACH_FAILURE);f.pulse(true);f.host.tick();f.host.close();require(f.pool.unregisters==1&&f.releases==0&&f.pool.reads==0);rejected(f.host::start);});
        test("release failure stays terminal without retry",()->{Fixture f=new Fixture();f.host.start();f.failRelease=true;f.host.close();f.status(State.FAILED,Reason.RELEASE_FAILURE);f.cleaned();rejected(f.host::start);});
        test("foreign lifecycle thread does not touch lease",()->{Fixture f=new Fixture();java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<Throwable>();Thread other=new Thread(()->rejected(f.host::start));other.setUncaughtExceptionHandler((t,e)->error.set(e));other.start();try{other.join();}catch(InterruptedException e){throw new AssertionError(e);}require(error.get()==null&&f.acquires==0);f.status(State.READY,Reason.NONE);});
        test("late callback and repeated close cannot restart",()->{Fixture f=new Fixture();f.host.start();f.host.close();f.pulse(true);require(f.pool.reads==0);f.cleaned();rejected(f.host::start);});
        test("foreign callback is detached by owner tick",()->{Fixture f=new Fixture();f.host.start();Thread other=new Thread(()->f.pool.deliver(1647));other.start();try{other.join();}catch(InterruptedException e){throw new AssertionError(e);}require(f.pool.reads==0);f.host.tick();f.status(State.FAILED,Reason.PROBE_FAILURE);f.cleaned();});
        test("revocation during first getter does not publish an observation",()->{Fixture f=new Fixture();f.host.start();f.revokeAfterReads=1;f.pulse(true);require(f.pool.reads==1&&!f.host.traceTsv().contains("\tCALLBACK\t"));f.host.tick();f.status(State.FAILED,Reason.LEASE_INVALID);f.cleaned();});
        test("pump gap on silent source stops without polling",()->{Fixture f=new Fixture();f.host.start();f.advance(3100);f.host.tick();f.status(State.FAILED,Reason.PUMP_GAP);require(f.pool.reads==0);f.cleaned();});
        test("synchronous initial callback remains ignored",()->{Fixture f=new Fixture();f.pool.initial=true;f.host.start();require(f.pool.reads==0);f.host.close();f.cleaned();});
        System.out.println(cases+" host lifecycle groups passed (test-only lease; no runtime binding)");
    }
}
