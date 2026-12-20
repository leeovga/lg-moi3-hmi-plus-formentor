package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import static moi3.fullscreen.fixture.FullscreenController.Proof.*;
import static moi3.fullscreen.fixture.FullscreenController.Proximity.FAR;
import static moi3.fullscreen.fixture.FullscreenController.Proximity.NEAR;
import java.util.Arrays;

/** Simulated, conditional receiver. No native libraries or vehicle access. */
public final class FullscreenControllerTest {
    private static int cases, cycles;
    private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    private static Key key(Transport t){return new Key("boot1","session1","center","fixture1","1989","H42.325.153","MQB37_SE_HIGH_EU",t);}
    private static final class Fixture {
        final Key k;
        final FullscreenController c;
        long now=100,v=0,sensorAt=100,captureAt=100;
        boolean autoSensor=true;
        Layout layout=Layout.NATIVE;
        Owner owner=Owner.FACTORY;
        String token="factory";
        Proximity prox=FAR;
        // identity, ownership, freshness, sensor, enabled, capable, connected,
        // foreground, stationary, priority, idle, manual exit, geometry, safe area, touch, controls, audio
        final Proof[] p=new Proof[17];
        int requests, effects;
        Fixture(Transport t){this(key(t));}
        Fixture(Key k){this.k=k;c=new FullscreenController(k,300,100,100,500,500);Arrays.fill(p,YES);}
        Observation sample(){
            if(autoSensor)sensorAt=now;
            captureAt=now;
            return new Observation(k,++v,now,sensorAt,layout,owner,token,prox,
                p[0],p[1],p[2],p[3],p[4],p[5],p[6],p[7],p[8],p[9],p[10],p[11],p[12],p[13],p[14],p[15],p[16]);
        }
        Order update(Observation o){Order q=c.update(o,now);if(q!=null)requests++;return q;}
        Order tick(long ms){now+=ms;return update(sample());}
        void none(long ms){check(tick(ms)==null,"unexpected intent: "+c.state());}
        Order dwell(){
            none(0);for(int i=0;i<5;i++)none(50);
            Order q=tick(50);check(q!=null&&q.kind==Kind.EXPAND,"expected expand");return q;
        }
        /** Fixture CAS-like operation checks current identity and all synthetic dispatch guards. */
        void apply(Order q){
            boolean match=q.key.equals(k)&&q.expectedVersion==v&&q.expectedOwner.equals(token)&&q.from==layout
                &&now>=captureAt&&now-captureAt<=100&&p[0]==YES&&p[1]==YES&&p[2]==YES&&p[5]==YES&&p[8]==YES&&p[9]==YES&&p[10]==YES&&p[11]==YES;
            if(q.kind==Kind.EXPAND){
                match&=owner==Owner.FACTORY&&prox==FAR&&p[3]==YES&&p[4]==YES&&p[6]==YES&&p[7]==YES
                    &&now-sensorAt<=100&&p[12]==YES&&p[13]==YES&&p[14]==YES&&p[15]==YES&&p[16]==YES;
            }else match&=owner==Owner.EXPERIMENT;
            if(match){
                effects++;
                if(q.kind==Kind.EXPAND){layout=Layout.EXPANDED;owner=Owner.EXPERIMENT;token="lease-"+q.serial;}
                else {layout=Layout.NATIVE;owner=Owner.FACTORY;token="factory";}
            }
            c.complete(new Reply(q,match?Effect.APPLIED:Effect.NO_EFFECT,match?token:null),
                new Readback(q,sample(),YES,YES),now);
        }
        Order expand(){Order q=dwell();apply(q);check(c.state()==State.EXPANDED,"expand readback");return q;}
        void restore(){prox=NEAR;Order q=tick(1);check(q!=null&&q.kind==Kind.RESTORE,"restore intent");apply(q);check(c.state()==State.NATIVE&&layout==Layout.NATIVE,"native readback");}
        void noExpand(){for(int i=0;i<12;i++)none(50);}
    }
    private static Fixture f(){return new Fixture(Transport.WIRED);}
    private static void run(String name,Runnable r){r.run();cases++;System.out.println("PASS "+name);}
    public static void main(String[] args){
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            run("FT01 admission "+t,()->{
                for(int i=0;i<17;i++)for(Proof value:new Proof[]{NO,UNKNOWN}){
                    Fixture f=new Fixture(t);f.p[i]=value;f.noExpand();check(f.requests==0,"admission gate "+i);
                }
            });
            run("FT03/05 normal "+t,()->{Fixture f=new Fixture(t);f.expand();f.restore();check(f.effects==2&&f.requests==2,"exact effects");});
            run("FT16 50 complete cycles "+t,()->{
                Fixture f=new Fixture(t);
                for(int i=0;i<50;i++){f.prox=FAR;f.expand();f.restore();cycles++;}
                check(f.effects==100&&f.requests==100,"cycle count");
            });
        }
        run("FT01 unsupported firmware",()->{Fixture f=new Fixture(new Key("b","s","d","i","1990","H42.325.153","MQB37_SE_HIGH_EU",Transport.WIRED));f.noExpand();});
        run("FT01 unknown transport",()->{Fixture f=new Fixture(key(Transport.UNKNOWN));f.noExpand();});
        run("FT02 unknown sensor",()->{Fixture f=f();f.prox=Proximity.UNKNOWN;f.noExpand();});
        run("FT02 stale sample",()->{Fixture f=f();f.autoSensor=false;f.noExpand();});
        run("FT04 near resets dwell",()->{Fixture f=f();f.none(0);for(int i=0;i<5;i++)f.none(50);f.prox=NEAR;f.none(50);f.prox=FAR;f.expand();});
        run("FT06 sustained near",()->{Fixture f=f();f.prox=NEAR;f.noExpand();check(f.c.state()==State.NATIVE&&f.requests==0,"near preserves factory");});
        run("FT06 climate/priority before expansion",()->{Fixture f=f();f.p[9]=NO;f.noExpand();check(f.requests==0,"priority gate");});
        run("FT07 bounce",()->{Fixture f=f();for(int i=0;i<20;i++){f.prox=i%2==0?NEAR:FAR;f.none(50);}f.prox=FAR;f.expand();});
        run("FT07 gap between samples",()->{Fixture f=f();f.none(0);f.none(50);f.none(500);for(int i=0;i<5;i++)f.none(50);check(f.tick(50)!=null,"gap resets dwell");});
        run("FT07 repeated sample cannot satisfy dwell",()->{Fixture f=f();Observation o=f.sample();f.update(o);for(int i=0;i<10;i++){f.now+=50;check(f.update(o)==null,"stale repeat");}});
        run("FT08 touch inhibits expansion",()->{Fixture f=f();f.p[10]=NO;f.noExpand();f.p[10]=YES;f.expand();});
        run("FT08 touch defers restoration",()->{Fixture f=f();f.expand();f.p[10]=NO;f.prox=NEAR;f.none(10);check(f.c.state()==State.RETURN_DEFERRED,"deferred");f.p[10]=YES;f.restore();});
        run("FT08 touch arrives before dispatch",()->{Fixture f=f();Order q=f.dwell();f.p[10]=NO;f.apply(q);check(f.effects==0&&f.c.state()==State.NATIVE,"CAS rejection");f.p[10]=YES;f.noExpand();});
        run("FT08 near before dispatch",()->{Fixture f=f();Order q=f.dwell();f.prox=NEAR;f.apply(q);check(f.effects==0&&f.c.state()==State.NATIVE,"CAS rejection");});
        run("FT08 observation changes before dispatch",()->{Fixture f=f();Order q=f.dwell();f.none(1);f.apply(q);check(f.effects==0&&f.c.state()==State.NATIVE,"version race");});
        for(int i=12;i<17;i++){
            final int idx=i;
            run("FT09 rendition lost field "+i,()->{
                Fixture f=f();f.expand();f.p[idx]=UNKNOWN;Order q=f.tick(1);
                check(q!=null&&q.kind==Kind.RESTORE,"known owner recovery");
                f.p[idx]=YES;f.apply(q);check(f.c.state()==State.NATIVE,"verified recovery");f.noExpand();
            });
            run("FT09 incomplete expanded readback field "+i,()->{
                Fixture f=f();Order q=f.dwell();f.layout=Layout.EXPANDED;f.owner=Owner.EXPERIMENT;f.token="lease";
                f.p[idx]=NO;f.c.complete(new Reply(q,Effect.APPLIED,f.token),new Readback(q,f.sample(),YES,YES),f.now);
                check(f.c.state()==State.RETURN_DEFERRED,"never declare expanded without rendition");
                Order r=f.tick(1);check(r!=null&&r.kind==Kind.RESTORE,"conditional recovery");
                f.p[idx]=YES;f.apply(r);check(f.c.state()==State.NATIVE,"recovered");f.noExpand();
            });
        }
        run("FT10 native priority",()->{Fixture f=f();f.expand();f.p[9]=NO;f.none(1);check(f.c.state()==State.RETURN_DEFERRED,"priority");f.none(500);check(f.c.state()==State.LOCKED&&f.effects==1,"no mutation");});
        run("FT10 unknown priority",()->{Fixture f=f();f.expand();f.p[9]=UNKNOWN;f.none(1);f.none(500);check(f.c.state()==State.LOCKED,"priority unknown");});
        for(int i:new int[]{4,6,7}){
            final int idx=i;
            run("FT11 disconnect/switch/disable field "+i,()->{Fixture f=f();f.expand();f.p[idx]=NO;Order q=f.tick(1);check(q!=null&&q.kind==Kind.RESTORE,"exit");f.apply(q);check(f.c.state()==State.NATIVE,"native");f.p[idx]=YES;f.noExpand();});
        }
        run("FT12 sensor loss expanded",()->{Fixture f=f();f.expand();f.autoSensor=false;Order q=f.tick(101);check(q!=null&&q.kind==Kind.RESTORE,"sensor stale");f.apply(q);check(f.c.state()==State.NATIVE,"native");f.autoSensor=true;f.noExpand();});
        run("FT12 stale owner snapshot expanded",()->{Fixture f=f();f.expand();f.p[2]=UNKNOWN;f.none(1);check(f.c.state()==State.LOCKED,"no authoritative ownership");});
        run("FT13 missing ack",()->{Fixture f=f();Order q=f.dwell();f.none(500);check(f.c.state()==State.LOCKED,"timeout");f.apply(q);check(f.c.state()==State.LOCKED,"late reply cannot unlock");});
        run("FT13 unknown result",()->{Fixture f=f();Order q=f.dwell();f.c.complete(new Reply(q,Effect.UNKNOWN,null),new Readback(q,f.sample(),YES,YES),f.now);check(f.c.state()==State.LOCKED,"unknown");});
        run("FT13 dependent readback",()->{Fixture f=f();Order q=f.dwell();f.c.complete(new Reply(q,Effect.NO_EFFECT,null),new Readback(q,f.sample(),NO,YES),f.now);check(f.c.state()==State.LOCKED,"not independent");});
        run("FT13 noncausal readback",()->{Fixture f=f();Order q=f.dwell();f.c.complete(new Reply(q,Effect.NO_EFFECT,null),new Readback(q,f.sample(),YES,UNKNOWN),f.now);check(f.c.state()==State.LOCKED,"not causal");});
        run("FT13 stale observation as readback",()->{Fixture f=f();Observation o=f.sample();f.update(o);Order q=f.dwell();f.c.complete(new Reply(q,Effect.NO_EFFECT,null),new Readback(q,o,YES,YES),f.now);check(f.c.state()==State.LOCKED,"old readback");});
        run("FT13 old reply ignored",()->{Fixture f=f();Order old=f.expand();f.restore();f.prox=FAR;Order q=f.dwell();f.c.complete(new Reply(old,Effect.APPLIED,"old"),new Readback(old,f.sample(),YES,YES),f.now);check(f.c.pending().same(q),"old reply ignored");});
        run("FT14 capability disappears",()->{Fixture f=f();f.expand();f.p[5]=UNKNOWN;f.none(1);f.none(500);check(f.c.state()==State.LOCKED&&f.effects==1,"no unsupported reset");});
        run("FT15 restore no effect",()->{Fixture f=f();f.expand();f.prox=NEAR;Order q=f.tick(1);f.c.complete(new Reply(q,Effect.NO_EFFECT,null),new Readback(q,f.sample(),YES,YES),f.now);check(f.c.state()==State.LOCKED,"cannot claim restored");});
        run("FT15 partially restored",()->{Fixture f=f();f.expand();f.prox=NEAR;Order q=f.tick(1);f.p[15]=NO;f.apply(q);check(f.c.state()==State.LOCKED,"cannot claim restored without controls");});
        run("FT15 invalid restored owner",()->{Fixture f=f();f.expand();f.prox=NEAR;Order q=f.tick(1);f.layout=Layout.NATIVE;f.owner=Owner.FACTORY;f.token="different";f.c.complete(new Reply(q,Effect.APPLIED,f.token),new Readback(q,f.sample(),YES,YES),f.now);check(f.c.state()==State.LOCKED,"owner mismatch");});
        run("FT17 manual native request",()->{Fixture f=f();f.expand();f.c.requestNativeReturn();Order q=f.tick(1);check(q!=null&&q.kind==Kind.RESTORE,"manual intent");f.apply(q);check(f.c.state()==State.NATIVE,"native");f.noExpand();});
        run("FT18 independent exit missing",()->{Fixture f=f();f.expand();f.p[11]=UNKNOWN;f.none(1);f.none(500);check(f.c.state()==State.LOCKED,"no unverified transition");});
        run("FT19 foreign takeover",()->{Fixture f=f();f.expand();f.owner=Owner.FOREIGN;f.token="foreign";f.none(1);check(f.c.state()==State.LOCKED&&f.requests==1,"never touch foreign surface");});
        run("FT19 unexpected owner while pending",()->{Fixture f=f();f.dwell();f.token="different";f.none(1);check(f.c.state()==State.LOCKED,"owner changed");});
        run("FT19 restart with unknown prior lease",()->{Fixture f=f();f.layout=Layout.EXPANDED;f.owner=Owner.EXPERIMENT;f.token="orphan";f.noExpand();check(f.c.state()==State.UNVERIFIED,"no blind restoration");});
        run("FT08 stale dispatch",()->{Fixture f=f();Order q=f.dwell();f.now+=101;f.apply(q);check(f.effects==0&&f.c.state()==State.NATIVE,"stale dispatch rejected");});
        run("FT08 deferred deadline even if touch clears",()->{Fixture f=f();f.expand();f.p[10]=NO;f.prox=NEAR;f.none(1);f.p[10]=YES;f.none(500);check(f.c.state()==State.LOCKED,"expired deferral");});
        run("FT19 session replacement while expanded",()->{Fixture f=f();f.expand();Fixture other=new Fixture(new Key("boot1","session2","center","fixture1","1989","H42.325.153","MQB37_SE_HIGH_EU",Transport.WIRED));f.update(other.sample());check(f.c.state()==State.LOCKED&&f.requests==1,"session binding");});
        run("FT20 clock regression",()->{Fixture f=f();f.none(0);f.now--;f.update(f.sample());check(f.c.state()==State.LOCKED,"clock");});
        run("FT20 version regression",()->{Fixture f=f();Observation old=f.sample();f.update(old);f.none(1);f.update(old);check(f.c.state()==State.LOCKED,"version");});
        run("FT20 same version inconsistent payload",()->{Fixture f=f();f.none(0);f.v--;f.prox=NEAR;f.update(f.sample());check(f.c.state()==State.LOCKED,"same version conflict");});
        run("FT20 sensor clock regression",()->{Fixture f=f();f.none(0);f.autoSensor=false;f.sensorAt--;f.none(1);check(f.c.state()==State.LOCKED,"sensor clock");});
        System.out.println("RESULT: "+cases+" test groups, "+cycles+" complete simulated cycles; no failures.");
    }
}
