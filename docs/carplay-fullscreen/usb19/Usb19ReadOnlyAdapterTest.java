package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import static moi3.fullscreen.fixture.Usb19ReadOnlyAdapter.*;
import static moi3.fullscreen.fixture.FullscreenController.Proof.*;

public final class Usb19ReadOnlyAdapterTest {
    private static int cases;
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private static void run(String name,Runnable r){r.run();cases++;System.out.println("PASS "+name);}
    private static Sample sample(long time,long sensorTime,Proof linkActive,Link link,Proof identity,
        SensorSource sensor,Proof healthy,Boolean raw,CanvasSource canvas,Integer w,Integer h){
        return new Sample(time+1,time,sensorTime,linkActive,link,identity,sensor,healthy,raw,canvas,w,h);
    }
    private static Sample good(long time,boolean near){
        return sample(time,time,YES,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,YES,near,CanvasSource.SKIN_PROPERTY,1200,480);
    }
    private static final Usb19ReadOnlyAdapter A=new Usb19ReadOnlyAdapter(100,50);
    public static void main(String[] args){
        run("fresh present true is near",()->check(A.describe(good(100,true),100).proximity==Proximity.NEAR,"near"));
        run("fresh present false is far only with proof",()->check(A.describe(good(100,false),100).proximity==Proximity.FAR,"far"));
        run("default false is unknown",()->check(A.describe(sample(100,100,YES,Link.CARPLAY,YES,SensorSource.DEFAULT_VALUE,YES,false,CanvasSource.SKIN_PROPERTY,1200,480),100).proximity==Proximity.UNKNOWN,"default false"));
        run("default true is unknown",()->check(A.describe(sample(100,100,YES,Link.CARPLAY,YES,SensorSource.DEFAULT_VALUE,YES,true,CanvasSource.SKIN_PROPERTY,1200,480),100).proximity==Proximity.UNKNOWN,"default true"));
        run("unknown source does not prove presence",()->check(A.describe(sample(100,100,YES,Link.CARPLAY,YES,SensorSource.UNKNOWN,YES,false,CanvasSource.SKIN_PROPERTY,1200,480),100).proximity==Proximity.UNKNOWN,"unknown source"));
        run("missing health cannot prove proximity",()->{
            for(Proof health:new Proof[]{NO,UNKNOWN})check(A.describe(sample(100,100,YES,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,health,false,CanvasSource.SKIN_PROPERTY,1200,480),100).proximity==Proximity.UNKNOWN,"health");
        });
        run("missing raw value unknown",()->check(A.describe(sample(100,100,YES,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,YES,null,CanvasSource.SKIN_PROPERTY,1200,480),100).proximity==Proximity.UNKNOWN,"missing raw"));
        run("stale sensor with fresh observation",()->check(A.describe(sample(100,49,YES,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,YES,false,CanvasSource.SKIN_PROPERTY,1200,480),100).proximity==Proximity.UNKNOWN,"stale sensor"));
        run("future sensor rejected",()->check(A.describe(sample(100,101,YES,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,YES,false,CanvasSource.SKIN_PROPERTY,1200,480),100).proximity==Proximity.UNKNOWN,"future"));
        run("stale observation no carplay or geometry",()->{
            Reading r=A.describe(good(100,false),201);
            check(r.proximity==Proximity.UNKNOWN&&r.carPlayActive==UNKNOWN&&r.configuredWidth==null,"stale");
        });
        run("generic full link not proof of carplay",()->check(A.describe(sample(100,100,YES,Link.UNKNOWN,UNKNOWN,SensorSource.CONFIRMED_SAMPLE,YES,false,CanvasSource.SKIN_PROPERTY,1200,480),100).carPlayActive==UNKNOWN,"generic"));
        run("other projection excluded",()->{
            for(Link link:new Link[]{Link.ANDROID_AUTO,Link.OTHER})check(A.describe(sample(100,100,YES,link,UNKNOWN,SensorSource.CONFIRMED_SAMPLE,YES,false,CanvasSource.SKIN_PROPERTY,1200,480),100).carPlayActive==NO,"other");
        });
        run("contradictory link inactive",()->check(A.describe(sample(100,100,NO,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,YES,false,CanvasSource.SKIN_PROPERTY,1200,480),100).carPlayActive==NO,"link mismatch"));
        run("configured dimensions do not prove actual surface",()->{
            Reading r=A.describe(good(100,false),100);
            check(r.configuredWidth==1200&&r.measuredGeometry()==UNKNOWN&&r.nativeResizeCapability()==UNKNOWN&&!r.vehicleTestAllowed(),"geometry");
        });
        run("default 800x480 labeled fallback not actual",()->{
            Reading r=A.describe(sample(100,100,YES,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,YES,false,CanvasSource.FALLBACK_DEFAULT,800,480),100);
            check(r.canvasSource==CanvasSource.FALLBACK_DEFAULT&&r.configuredWidth==800&&r.measuredGeometry()==UNKNOWN,"fallback");
        });
        run("invalid dimensions rejected",()->{
            for(Integer w:new Integer[]{null,-1,0,16385})check(A.describe(sample(100,100,YES,Link.CARPLAY,YES,SensorSource.CONFIRMED_SAMPLE,YES,false,CanvasSource.SKIN_PROPERTY,w,480),100).configuredWidth==null,"bad width");
        });
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            run("policy blocked throughout 100 plausible samples "+t,()->{
                Key key=new Key("fixtureBoot","fixtureSession","fixtureDisplay","fixtureInventory","1989","H42.325.153","MQB37_SE_HIGH_EU",t);
                FullscreenController policy=new FullscreenController(key,300,100,50,500,500);
                for(int i=1;i<=100;i++){
                    long time=i*20;
                    Observation o=A.policyInput(key,good(time,false),time);
                    check(o.capable==UNKNOWN&&o.enabled==NO&&o.ownership==UNKNOWN&&o.geometry==UNKNOWN&&o.manualReturn==UNKNOWN,"unproved authority");
                    check(policy.update(o,time)==null,"no mutation");
                }
                check(policy.pending()==null&&policy.state()==State.UNVERIFIED,"no pending intent");
            });
        }
        run("no known manual return",()->check(A.describe(good(100,false),100).independentNativeReturn()==UNKNOWN,"manual return"));
        System.out.println("RESULT: "+cases+" read-only adapter groups passed; zero layout intents.");
    }
}
