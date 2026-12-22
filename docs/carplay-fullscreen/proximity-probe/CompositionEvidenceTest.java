package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import static moi3.fullscreen.fixture.CompositionEvidence.*;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CompositionEvidenceTest {
    private static int groups;
    private static void check(boolean pass,String name){if(!pass)throw new AssertionError(name);groups++;System.out.println("PASS "+name);}
    private static Key key(String s,Transport t){return new Key("boot",s,"central","fixture","1989","H42.325.153","MQB37_SE_HIGH_EU",t);}
    private static Surface surface(String id,Role role,int x,int y,int w,int h){return new Surface(id,role,new Rect(x,y,w,h));}
    private static final Surface CP=surface("projection",Role.CARPLAY,100,0,900,600);
    private static final Surface BAR=surface("menu",Role.OEM_CONTROL,0,0,100,600);
    private static final Surface CLIM=surface("climate",Role.OEM_CONTROL,200,100,600,300);
    private static final Surface EXPANDED=surface("projection",Role.CARPLAY,0,0,1000,600);
    private static Snapshot sample(Key k,long seq,long at,Surface... s){
        return new Snapshot(k,seq,at,Proof.YES,Proof.YES,Proof.YES,Proof.YES,1000,600,Arrays.asList(s));
    }
    private static boolean blocked(Reading r){return r.zOrder()==Proof.UNKNOWN&&r.priorityClear()==Proof.UNKNOWN
        &&r.actualGeometry()==Proof.UNKNOWN&&r.touchMap()==Proof.UNKNOWN&&r.nativeResizeCapability()==Proof.UNKNOWN
        &&r.independentNativeReturn()==Proof.UNKNOWN&&!r.vehicleTestAllowed();}
    public static void main(String[] args){
        for(Transport t:new Transport[]{Transport.WIRED,Transport.WIRELESS}){
            Key k=key("one",t);
            CompositionEvidence e=new CompositionEvidence(k,100,500);
            Reading before=e.describe(sample(k,1,200,CP,BAR),220);
            Reading climate=e.describe(sample(k,2,300,CP,BAR,CLIM),320);
            Reading closed=e.describe(sample(k,3,400,CP,BAR),420);
            check(before.status==Status.PROJECTION_REPORTED&&blocked(before),"initial reported scene cannot authorize "+t);
            check(e.compare(before,climate,320)==Change.OTHER_SURFACES_CHANGED_WITH_STABLE_PROJECTION_RECT,"FS05 synthetic coexistence, same rectangle "+t);
            check(blocked(climate),"additional surface not z-order or priority proof "+t);
            check(e.compare(climate,closed,420)==Change.OTHER_SURFACES_CHANGED_WITH_STABLE_PROJECTION_RECT,"native control removed candidate "+t);
            check(e.compare(before,closed,420)==Change.SAME_REPORTED_SCENE,"same reported scene not recovery proof "+t);
            Reading home=e.describe(sample(k,4,500,BAR),520);
            check(home.status==Status.NO_PROJECTION_REPORTED&&blocked(home),"absence in source is not disconnect "+t);
            check(e.compare(home,closed,520)==Change.UNVERIFIED,"no previous projection rectangle "+t);
            Reading expanded=e.describe(sample(k,5,600,EXPANDED),620);
            check(e.compare(closed,expanded,620)==Change.PROJECTION_RECT_CHANGED&&blocked(expanded),"changed rectangle not negotiated resize "+t);
            Reading reordered=e.describe(sample(k,2,300,BAR,CP),320);
            check(e.compare(before,reordered,320)==Change.SAME_REPORTED_SCENE,"list order not drawing order "+t);
            Reading replacement=e.describe(sample(k,2,300,surface("different",Role.CARPLAY,100,0,900,600),BAR),320);
            check(e.compare(before,replacement,320)==Change.SURFACE_IDENTITY_CHANGED,"different surface id blocks rectangle comparison "+t);
            check(e.describe(sample(k,2,300,CP,CP),320).status==Status.UNVERIFIED,"duplicate identity "+t);
            check(e.describe(sample(k,2,300,CP,surface("otherCP",Role.CARPLAY,0,0,900,500)),320).status==Status.AMBIGUOUS_PROJECTION,"ambiguous two projections "+t);
            check(e.describe(sample(key("other",t),2,300,CP),320).status==Status.UNVERIFIED,"foreign session "+t);
            check(e.describe(sample(k,2,99,CP),320).status==Status.UNVERIFIED,"pre-session source "+t);
            check(e.describe(sample(k,2,321,CP),320).status==Status.UNVERIFIED,"future source "+t);
            check(e.describe(sample(k,2,300,CP),801).status==Status.UNVERIFIED,"stale source "+t);
            check(e.describe(sample(k,0,300,CP),320).status==Status.UNVERIFIED,"missing sequence "+t);
            check(e.describe(sample(k,2,300,surface("id",Role.CARPLAY,Integer.MAX_VALUE,0,20,20)),320).status==Status.UNVERIFIED,"rectangle overflow or outside "+t);
            check(e.describe(sample(k,2,300,surface("id",Role.CARPLAY,-1,0,20,20)),320).status==Status.UNVERIFIED,"unmapped coordinates rejected "+t);
            check(e.describe(sample(k,2,300,surface("id",Role.CARPLAY,0,0,0,20)),320).status==Status.UNVERIFIED,"empty rectangle "+t);
            check(e.describe(sample(k,2,300,surface("not a token",Role.CARPLAY,0,0,20,20)),320).status==Status.UNVERIFIED,"raw identifier not accepted "+t);
            check(e.describe(sample(k,2,300,(Surface)null),320).status==Status.UNVERIFIED,"null surface "+t);
            List<Surface> many=new ArrayList<>(Collections.nCopies(65,CP));
            check(e.describe(new Snapshot(k,2,300,Proof.YES,Proof.YES,Proof.YES,Proof.YES,1000,600,many),320).status==Status.UNVERIFIED,"bounded list "+t);
            check(e.describe(new Snapshot(k,2,300,Proof.YES,Proof.YES,Proof.YES,Proof.YES,1000,600,null),320).status==Status.UNVERIFIED,"missing list is not empty "+t);
            check(e.describe(new Snapshot(k,2,300,Proof.YES,Proof.YES,Proof.YES,Proof.YES,1000,600,Collections.emptyList()),320).status==Status.NO_PROJECTION_REPORTED,"empty scoped list is not disconnect "+t);
            Proof[] unknowns={Proof.UNKNOWN,Proof.NO,null};
            for(Proof p:unknowns){
                check(e.describe(new Snapshot(k,2,300,p,Proof.YES,Proof.YES,Proof.YES,1000,600,Arrays.asList(CP)),320).status==Status.UNVERIFIED,"source attribution rejected "+p+" "+t);
                check(e.describe(new Snapshot(k,2,300,Proof.YES,p,Proof.YES,Proof.YES,1000,600,Arrays.asList(CP)),320).status==Status.UNVERIFIED,"incomplete source list rejected "+p+" "+t);
                check(e.describe(new Snapshot(k,2,300,Proof.YES,Proof.YES,p,Proof.YES,1000,600,Arrays.asList(CP)),320).status==Status.UNVERIFIED,"coordinate frame rejected "+p+" "+t);
                check(e.describe(new Snapshot(k,2,300,Proof.YES,Proof.YES,Proof.YES,p,1000,600,Arrays.asList(CP)),320).status==Status.UNVERIFIED,"role mapping rejected "+p+" "+t);
            }
            check(e.compare(before,e.describe(new Snapshot(k,2,300,Proof.YES,Proof.YES,Proof.YES,Proof.YES,1200,600,Arrays.asList(CP,BAR)),320),320)==Change.UNVERIFIED,"different display extent "+t);
            check(e.compare(before,climate,801)==Change.UNVERIFIED,"late comparison "+t);
            check(e.compare(climate,before,320)==Change.UNVERIFIED,"reverse order "+t);
            check(e.compare(before,before,220)==Change.UNVERIFIED,"same sample "+t);
            check(e.compare(before,e.describe(sample(k,2,200,CP),220),220)==Change.UNVERIFIED,"same timestamp "+t);
            CompositionEvidence other=new CompositionEvidence(k,100,500);
            check(other.compare(before,climate,320)==Change.UNVERIFIED,"different collector "+t);
            List<Surface> mutable=new ArrayList<>(Arrays.asList(CP,BAR));
            Snapshot stable=new Snapshot(k,2,300,Proof.YES,Proof.YES,Proof.YES,Proof.YES,1000,600,mutable);
            mutable.clear();
            check(e.compare(before,e.describe(stable,320),320)==Change.SAME_REPORTED_SCENE,"immutable snapshot "+t);
            check(e.describe(sample(k,2,300,surface("unknown",Role.UNKNOWN,0,0,20,20),CP),320).priorityClear()==Proof.UNKNOWN,"unknown area never clears priority "+t);
        }
        System.out.println(groups+" composition evidence groups passed (fixtures only)");
    }
}
