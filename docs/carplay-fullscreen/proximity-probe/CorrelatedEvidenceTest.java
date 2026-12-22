package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import static moi3.fullscreen.fixture.CorrelatedEvidence.*;
import moi3.fullscreen.fixture.ProjectionStreamEvidence.Visibility;
import moi3.fullscreen.fixture.ProjectionStreamEvidence.Stream;
import moi3.fullscreen.fixture.ProjectionStreamEvidence.Namespace;
import moi3.fullscreen.fixture.ProjectionStreamEvidence.Parameters;
import java.util.Arrays;

public final class CorrelatedEvidenceTest {
    private static int groups;
    private static Key key(String s,Transport t){return new Key("boot",s,"central","fixture","1989","H42.325.153","MQB37_SE_HIGH_EU",t);}
    private static void check(boolean b,String name){if(!b)throw new AssertionError(name);groups++;System.out.println("PASS "+name);}
    private static Visibility v(Key k,long seq,long at){return new Visibility(k,seq,at,Proof.YES,Proof.YES,true,Proof.YES,false);}
    private static Stream s(Key k,long seq,long at,boolean resized){return new Stream(k,Namespace.CARPLAY,seq,at,Proof.YES,Proof.YES,new Parameters(1000,600,resized?1000:900,600,0,0));}
    private static CompositionEvidence.Surface surf(String id,CompositionEvidence.Role role,int x,int w){return new CompositionEvidence.Surface(id,role,new CompositionEvidence.Rect(x,0,w,600));}
    private static CompositionEvidence.Snapshot scene(Key k,long seq,long at,boolean resize,boolean climate,boolean replaced){
        CompositionEvidence.Surface cp=surf(replaced?"new":"cp",CompositionEvidence.Role.CARPLAY,resize?0:100,resize?1000:900);
        CompositionEvidence.Surface bar=surf("bar",CompositionEvidence.Role.OEM_CONTROL,0,100);
        CompositionEvidence.Surface overlay=surf("climate",CompositionEvidence.Role.OEM_CONTROL,200,600);
        return new CompositionEvidence.Snapshot(k,seq,at,Proof.YES,Proof.YES,Proof.YES,Proof.YES,1000,600,
            climate?Arrays.asList(cp,bar,overlay):resize?Arrays.asList(cp):Arrays.asList(cp,bar));
    }
    private static CorrelatedEvidence collector(Key k){return new CorrelatedEvidence(k,Namespace.CARPLAY,100,500,40);}
    private static Callback p(Key k,long seq,long at,Proximity value){return new Callback(k,seq,at,Proof.YES,value);}
    private static Result sample(CorrelatedEvidence e,Key k,long seq,long at,boolean streamResize,boolean rectResize,boolean climate,boolean replaced,Callback p){
        return e.observe(v(k,seq,at),s(k,seq,at+5,streamResize),scene(k,seq,at+10,rectResize,climate,replaced),p,Proof.YES,Proof.YES,at+15);
    }
    private static boolean blocked(Result r){return !r.vehicleTestAllowed()&&r.sensorHealthy()==Proof.UNKNOWN&&r.priorityClear()==Proof.UNKNOWN
        &&r.touchMap()==Proof.UNKNOWN&&r.nativeResizeCapability()==Proof.UNKNOWN&&r.nativeReturn()==Proof.UNKNOWN;}
    public static void main(String[] args){
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            Key k=key("one",t);
            boolean[][] cases={{false,false,false,false},{false,false,true,false},{true,false,false,false},
                {false,true,false,false},{true,true,false,false},{true,false,true,false},{false,false,false,true}};
            CorrelatedEvidence.Change[] changes={Change.SAME_REPORTED_SCENE_AND_STREAM,Change.SURROUNDING_SURFACES_ONLY,
                Change.STREAM_ONLY,Change.PROJECTION_RECT_ONLY,Change.RECT_AND_STREAM,Change.OTHER_SURFACES_AND_STREAM,Change.SURFACE_IDENTITY_CHANGED};
            for(int i=0;i<cases.length;i++){
                CorrelatedEvidence e=collector(k);
                Result b=sample(e,k,1,200,false,false,false,false,null);
                check(b.status==Status.BASELINE&&blocked(b),"initial independent reports are baseline "+i+" "+t);
                boolean[] c=cases[i];Result r=sample(e,k,2,300,c[0],c[1],c[2],c[3],p(k,1,307,Proximity.NEAR));
                check(r.status==Status.COMPARED&&r.change==changes[i]&&r.proximity==ProximityCandidate.NEAR_CALLBACK&&blocked(r),"classified correlation "+changes[i]+" no permission "+t);
            }
            CorrelatedEvidence gap=collector(k);
            sample(gap,k,1,200,false,false,false,false,null);
            check(sample(gap,k,2,900,false,true,false,false,null).status==Status.BASELINE,"long observation gap breaks baseline "+t);
            CorrelatedEvidence e=collector(k);
            check(sample(e,k,1,200,false,false,false,false,p(k,1,207,Proximity.FAR)).proximity==ProximityCandidate.FAR_CALLBACK,"correlated FAR event only "+t);
            check(sample(e,k,2,230,false,false,false,false,p(k,1,207,Proximity.FAR)).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"no replay of callback within skew "+t);
            check(sample(e,k,3,300,false,false,false,false,null).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"silence not FAR "+t);
            check(sample(e,k,4,400,false,false,false,false,p(key("foreign",t),2,407,Proximity.NEAR)).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"foreign callback "+t);
            check(sample(e,k,5,500,false,false,false,false,p(k,2,100,Proximity.FAR)).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"uncorrelated callback "+t);
            check(sample(e,k,6,600,false,false,false,false,new Callback(k,2,607,Proof.UNKNOWN,Proximity.FAR)).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"unattributed callback "+t);
            check(sample(e,k,7,700,false,false,false,false,p(k,2,707,Proximity.UNKNOWN)).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"unknown callback "+t);
            check(sample(e,k,8,800,false,false,false,false,p(k,2,807,Proximity.FAR)).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"unknown callback cannot be rewritten "+t);
            check(sample(e,k,9,900,false,false,false,false,p(k,3,930,Proximity.FAR)).proximity==ProximityCandidate.NO_CORRELATED_EVENT,"future callback "+t);
            check(e.observe(v(k,10,1000),s(k,10,1005,false),scene(k,10,1045,false,false,false),null,Proof.YES,Proof.YES,1050).status==Status.UNVERIFIED,"cross-source skew "+t);
            check(sample(e,k,11,1100,false,false,false,false,null).status==Status.BASELINE,"no comparison over missing window "+t);
            check(sample(e,k,11,1200,false,false,false,false,null).status==Status.UNVERIFIED,"replayed sequence "+t);
            check(sample(e,k,12,1300,false,false,false,false,null).status==Status.BASELINE,"new baseline after replay "+t);
            check(e.observe(v(k,13,1400),s(k,13,1405,false),scene(k,13,1410,false,false,false),null,Proof.UNKNOWN,Proof.YES,1415).status==Status.UNVERIFIED,"unknown clock mapping "+t);
            check(e.observe(v(k,14,1500),s(k,14,1505,false),scene(k,14,1510,false,false,false),null,Proof.YES,Proof.NO,1515).status==Status.UNVERIFIED,"unknown stream-to-surface mapping "+t);
            check(e.observe(v(k,15,1600),s(key("foreign",t),15,1605,false),scene(k,15,1610,false,false,false),null,Proof.YES,Proof.YES,1615).status==Status.UNVERIFIED,"foreign stream "+t);
            check(e.observe(new Visibility(k,16,1700,Proof.YES,Proof.YES,true,Proof.YES,true),s(k,16,1705,false),scene(k,16,1710,false,false,false),null,Proof.YES,Proof.YES,1715).status==Status.UNVERIFIED,"conflicting projections "+t);
            check(sample(e,k,17,1800,false,false,false,false,null).status==Status.BASELINE,"baseline after conflict "+t);
            check(sample(e,k,18,1805,false,false,false,false,null).status==Status.UNVERIFIED,"overlapping windows "+t);
            check(e.observe(v(k,19,1900),s(k,19,1905,false),scene(k,19,1910,false,false,false),null,Proof.YES,Proof.YES,2500).status==Status.UNVERIFIED,"stale bundle "+t);
            check(sample(e,k,20,2000,false,false,false,false,null).status==Status.CLOCK_REJECTED,"backwards clock "+t);
            check(sample(e,k,21,2600,false,false,false,false,null).status==Status.CLOCK_REJECTED,"clock fault terminal "+t);
        }
        System.out.println(groups+" correlated evidence groups passed (fixtures only)");
    }
}
