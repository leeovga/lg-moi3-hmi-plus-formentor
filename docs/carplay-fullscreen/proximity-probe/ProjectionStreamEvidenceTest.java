package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import static moi3.fullscreen.fixture.ProjectionStreamEvidence.*;

public final class ProjectionStreamEvidenceTest {
    private static int count;
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;System.out.println("PASS "+name);}
    private static Key key(String session,Transport t){return new Key("boot",session,"central","fixture","1989","H42.325.153","MQB37_SE_HIGH_EU",t);}
    private static final Parameters P=new Parameters(1000,600,900,500,40,-10);
    private static final Parameters Q=new Parameters(1000,600,1000,600,0,0);
    private static Visibility v(Key k,long seq,long at,Boolean cp,Boolean aa){return new Visibility(k,seq,at,Proof.YES,Proof.YES,cp,Proof.YES,aa);}
    private static Stream s(Key k,Namespace n,long seq,long at,Parameters p){return new Stream(k,n,seq,at,Proof.YES,Proof.YES,p);}
    public static void main(String[] args) {
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            Key k=key("one",t),foreign=key("two",t);
            ProjectionStreamEvidence e=new ProjectionStreamEvidence(k,Namespace.CARPLAY,100,500,50);
            Visibility a=v(k,1,200,true,false);
            Stream x=s(k,Namespace.CARPLAY,1,220,P);
            Reading first=e.describe(a,x,230);
            check(first.status==Status.STREAM_CANDIDATE&&first.reported==P,"distinct codec/canvas, opaque offset "+t);
            check(first.actualGeometry()==Proof.UNKNOWN&&first.safeArea()==Proof.UNKNOWN&&first.touchMap()==Proof.UNKNOWN
                &&first.nativeResizeCapability()==Proof.UNKNOWN&&!first.vehicleTestAllowed(),"no physical proof "+t);
            check(e.describe(v(k,1,200,true,true),x,230).status==Status.CONFLICT,"contradictory visibility "+t);
            check(e.describe(v(k,1,200,false,true),x,230).status==Status.NOT_CARPLAY_VISIBLE,"Android Auto not CarPlay "+t);
            check(e.describe(v(k,1,200,false,false),x,230).status==Status.NOT_CARPLAY_VISIBLE,"both invisible "+t);
            check(e.describe(new Visibility(k,1,200,Proof.YES,Proof.UNKNOWN,true,Proof.YES,false),x,230).status==Status.UNKNOWN,"unverified validity "+t);
            check(e.describe(new Visibility(k,1,200,Proof.UNKNOWN,Proof.YES,true,Proof.YES,false),x,230).status==Status.UNKNOWN,"unverified source "+t);
            check(e.describe(v(k,1,200,null,false),x,230).status==Status.UNKNOWN,"null flag not false "+t);
            check(e.describe(v(foreign,1,200,true,false),x,230).status==Status.UNKNOWN,"old session visibility "+t);
            check(e.describe(v(k,1,99,true,false),x,230).status==Status.UNKNOWN,"pre-session visibility "+t);
            check(e.describe(a,x,199).status==Status.UNKNOWN,"future observations "+t);
            check(e.describe(a,x,701).status==Status.UNKNOWN,"stale visibility "+t);
            check(e.describe(a,null,230).reported==null,"missing stream never reuses prior value "+t);
            check(e.describe(a,s(foreign,Namespace.CARPLAY,1,220,P),230).reported==null,"old session stream "+t);
            check(e.describe(a,s(k,Namespace.CARPLAY2,1,220,P),230).reported==null,"unmapped carplay2 cannot be merged "+t);
            check(e.describe(a,s(k,Namespace.CARPLAY,1,251,P),260).reported==null,"skew "+t);
            check(e.describe(a,new Stream(k,Namespace.CARPLAY,1,220,Proof.YES,Proof.UNKNOWN,P),230).reported==null,"unmapped native validFlag "+t);
            check(e.describe(a,s(k,Namespace.CARPLAY,1,220,new Parameters(0,600,900,500,0,0)),230).reported==null,"invalid dimensions "+t);
            check(e.describe(a,s(k,Namespace.CARPLAY,1,220,new Parameters(1000,600,900,500,Integer.MIN_VALUE,0)),230).reported==null,"offset envelope "+t);
            Reading later=e.describe(v(k,2,300,true,false),s(k,Namespace.CARPLAY,2,320,Q),330);
            check(e.compare(first,later,330)==Comparison.CHANGED_REPORTED_PARAMETERS,"later report changed only "+t);
            Reading unchanged=e.describe(v(k,2,300,true,false),s(k,Namespace.CARPLAY,2,320,P),330);
            check(e.compare(first,unchanged,330)==Comparison.UNCHANGED_REPORTED_PARAMETERS,"unchanged report "+t);
            check(e.compare(first,later,821)==Comparison.UNVERIFIED,"stale later report "+t);
            check(e.compare(later,first,330)==Comparison.UNVERIFIED,"reverse order "+t);
            check(e.compare(first,first,230)==Comparison.UNVERIFIED,"duplicate report "+t);
            Reading reused=e.describe(v(k,2,300,true,false),s(k,Namespace.CARPLAY,1,320,Q),330);
            check(e.compare(first,reused,330)==Comparison.UNVERIFIED,"reused stream sequence "+t);
            Reading overlap=e.describe(v(k,2,210,true,false),s(k,Namespace.CARPLAY,2,230,Q),240);
            check(e.compare(first,overlap,240)==Comparison.UNVERIFIED,"overlapping windows "+t);
            ProjectionStreamEvidence other=new ProjectionStreamEvidence(k,Namespace.CARPLAY,100,500,50);
            check(other.compare(first,later,330)==Comparison.UNVERIFIED,"different collector "+t);
            check(!later.vehicleTestAllowed()&&later.nativeResizeCapability()==Proof.UNKNOWN,"change cannot authorize "+t);
        }
        System.out.println(count+" projection stream evidence groups passed (fixtures only)");
    }
}
