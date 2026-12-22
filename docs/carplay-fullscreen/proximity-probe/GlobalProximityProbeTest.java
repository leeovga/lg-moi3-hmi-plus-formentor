package moi3.fullscreen.diagnostic;

import static moi3.fullscreen.diagnostic.GlobalProximityProbe.*;
import de.vw.mib.datapool.GlobalAslDatapool;
import de.vw.mib.datapool.ModelDatapoolObserver;
import de.vw.mib.hmi.internal.CommonHmiServices;
import java.util.ArrayList;
import java.util.List;

public final class GlobalProximityProbeTest {
    private static int cases;
    private static void require(boolean value){if(!value)throw new AssertionError();}
    private static void test(String name,Runnable action){action.run();cases++;System.out.println("PASS "+name);}
    // Explicit, minimal supplier-signature stand-ins, NOT OEM classes.
    static final class Pool implements GlobalAslDatapool {
        ModelDatapoolObserver observer;
        int registers,unregisters,reads;
        boolean present=true,value,initial,failAttach,failDetach,failRead,reenter;
        boolean inDelivery;
        int pd;
        @Override public void registerObserver(int id, ModelDatapoolObserver o,boolean flag) {
            require(id==1647&&!flag);registers++;observer=o;
            if(initial)deliver(id);
            if(failAttach)throw new IllegalStateException("attach");
        }
        @Override public void unregisterObserver(int id,ModelDatapoolObserver o) {
            require(id==1647&&o==observer&&!inDelivery);unregisters++;
            if(failDetach)throw new IllegalStateException("detach");
        }
        @Override public boolean getBoolean(int id,boolean fallback) {
            require(id==1647);reads++;if(failRead)throw new IllegalStateException("read");
            if(reenter){reenter=false;observer.datapoolValueChanged(id);}
            return present?value:fallback;
        }
        void deliver(int id){inDelivery=true;try{observer.datapoolValueChanged(id);}finally{inDelivery=false;}}
    }
    static final class Fixture {
        final Pool pool=new Pool();
        long now=2000000000L;
        final GlobalProximityProbe probe;
        Fixture(){this(120000,100);}
        Fixture(long duration,int max){
            CommonHmiServices common=()->pool;
            probe=new GlobalProximityProbe(new Moi3ProximitySource(common),1647,()->now,duration,max);
        }
        void advance(long ms){now+=ms*1000000L;}
        void emit(boolean value){pool.value=value;advance(10);pool.deliver(1647);}
        List<Event> callbacks(){
            List<Event> out=new ArrayList<Event>();
            for(Event e:probe.events())if(e.kind==Kind.CALLBACK)out.add(e);
            return out;
        }
        void state(State state, Reason reason){require(probe.state()==state&&probe.endReason()==reason&&!probe.vehicleTestAllowed());}
        void detached(){require(pool.unregisters==1);probe.tick();probe.close();require(pool.unregisters==1);}
    }
    private static void expectException(Runnable task){boolean failed=false;try{task.run();}catch(IllegalStateException|IllegalArgumentException ex){failed=true;}require(failed);}
    public static void main(String[] args) {
        test("no reads or subscription before explicit start",()->{
            Fixture f=new Fixture();f.probe.tick();require(f.pool.registers==0&&f.pool.reads==0);f.state(State.IDLE,Reason.NONE);
        });
        test("initial synchronous callback not counted",()->{
            Fixture f=new Fixture();f.pool.initial=true;f.probe.start();require(f.probe.ignoredWhileAttaching()==1&&f.callbacks().isEmpty()&&f.pool.reads==0);f.probe.close();f.detached();
        });
        test("same observer across home and reported CarPlay cable/Wi-Fi",()->{
            Fixture f=new Fixture();f.probe.start();
            f.probe.mark(Context.HOME);f.emit(true);f.emit(false);
            f.probe.mark(Context.CARPLAY_USB_REPORTED);f.emit(true);f.emit(false);
            f.probe.mark(Context.CARPLAY_WIFI_REPORTED);f.emit(true);f.emit(false);
            List<Event> e=f.callbacks();require(e.size()==6&&f.pool.registers==1&&f.pool.reads==12);
            for(int i=0;i<6;i++)require(e.get(i).value==(i%2==0?Value.NEAR:Value.FAR));
            require(e.get(0).context==Context.HOME&&e.get(2).context==Context.CARPLAY_USB_REPORTED&&e.get(4).context==Context.CARPLAY_WIFI_REPORTED);
            require(e.get(5).elapsedMillis>=e.get(4).elapsedMillis);
            f.probe.close();f.detached();
        });
        test("default false never becomes FAR if property missing",()->{
            Fixture f=new Fixture();f.probe.start();f.pool.present=false;f.emit(false);require(f.callbacks().get(0).value==Value.UNKNOWN);f.probe.close();
        });
        test("silent source not interpreted as FAR",()->{
            Fixture f=new Fixture();f.probe.start();f.advance(9000);f.probe.tick();require(f.callbacks().isEmpty()&&f.pool.reads==0);f.probe.close();
        });
        test("same-value callbacks remain observations, not proof of movement",()->{
            Fixture f=new Fixture();f.probe.start();f.emit(true);f.emit(true);require(f.callbacks().size()==2&&f.callbacks().get(1).value==Value.NEAR);f.probe.close();
        });
        test("wrong property stops without supplier read; detach on tick",()->{
            Fixture f=new Fixture();f.probe.start();f.pool.deliver(999);f.state(State.FAILED,Reason.WRONG_PROPERTY);require(f.pool.reads==0&&f.pool.unregisters==0);f.probe.tick();f.detached();
        });
        test("off-thread callback never reads native service",()->{
            Fixture f=new Fixture();f.probe.start();Thread other=new Thread(()->f.pool.deliver(1647));
            other.start();try{other.join();}catch(InterruptedException ex){throw new AssertionError(ex);}
            require(f.pool.reads==0);f.probe.tick();f.state(State.FAILED,Reason.CALLBACK_THREAD);f.detached();
        });
        test("read failure disables callback and defers detach",()->{
            Fixture f=new Fixture();f.probe.start();f.pool.failRead=true;f.emit(true);
            f.state(State.FAILED,Reason.READ);require(f.pool.unregisters==0);f.probe.tick();f.detached();
        });
        test("reentrant callback stops without recursive reads",()->{
            Fixture f=new Fixture();f.probe.start();f.pool.reenter=true;f.emit(true);
            f.state(State.FAILED,Reason.REENTRANT_CALLBACK);require(f.pool.reads==2);f.probe.tick();f.detached();
        });
        test("attach failure still attempts exact-observer cleanup once",()->{
            Fixture f=new Fixture();f.pool.failAttach=true;f.probe.start();f.state(State.FAILED,Reason.ATTACH);f.detached();
        });
        test("detach failure remains blocked, no retry or further read",()->{
            Fixture f=new Fixture();f.probe.start();f.pool.failDetach=true;f.probe.close();f.state(State.FAILED,Reason.DETACH);
            f.emit(true);require(f.pool.reads==0);f.detached();
        });
        test("late callbacks after stop ignored",()->{
            Fixture f=new Fixture();f.probe.start();f.probe.close();f.emit(true);require(f.pool.reads==0&&f.callbacks().isEmpty());f.detached();
        });
        test("duration bound",()->{
            Fixture f=new Fixture(1000,100);f.probe.start();f.advance(1000);f.pool.deliver(1647);
            f.state(State.STOPPED,Reason.TIME_LIMIT);require(f.pool.reads==0);f.probe.tick();f.detached();
        });
        test("event bound retains final reason",()->{
            Fixture f=new Fixture(10000,4);f.probe.start();f.emit(true);f.emit(false);f.emit(true);
            require(f.probe.events().size()==4);f.state(State.STOPPED,Reason.EVENT_LIMIT);f.probe.tick();f.detached();
        });
        test("clock rollback stops",()->{
            Fixture f=new Fixture();f.probe.start();f.emit(true);f.now-=20000000L;f.probe.tick();
            f.state(State.FAILED,Reason.CLOCK);f.detached();
        });
        test("one-shot lifecycle",()->{
            Fixture f=new Fixture();f.probe.start();expectException(f.probe::start);f.probe.close();expectException(f.probe::start);f.detached();
        });
        test("close before start never registers",()->{
            Fixture f=new Fixture();f.probe.close();expectException(f.probe::start);require(f.pool.registers==0);
        });
        test("fixed trace fields and reported context, no runtime admission",()->{
            Fixture f=new Fixture();f.probe.start();f.probe.mark(Context.CARPLAY_USB_REPORTED);f.emit(true);f.probe.close();
            String trace=f.probe.traceTsv();require(trace.startsWith("seq\telapsed_ms\tkind\toperator_context\tvalue\treason\n"));
            require(trace.contains("\tCALLBACK\tCARPLAY_USB_REPORTED\tNEAR\tNONE\n")&&!f.probe.vehicleTestAllowed());
        });
        test("reject missing service",()->{
            expectException(()->new Moi3ProximitySource(null));expectException(()->new Moi3ProximitySource(()->null));
        });
        System.out.println(cases+" probe groups passed (supplier-signature fixtures only)");
    }
}
