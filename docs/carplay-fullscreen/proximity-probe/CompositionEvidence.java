package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Isolated comparison of candidate display-management observations.
 * No acquisition, input injection, layer changes or native runtime calls.
 * A reported list is not proof of ordering, pixel visibility or safety.
 */
public final class CompositionEvidence {
    public enum Role { CARPLAY, OEM_CONTROL, OTHER, UNKNOWN }
    public enum Status { UNVERIFIED, NO_PROJECTION_REPORTED, AMBIGUOUS_PROJECTION, PROJECTION_REPORTED }
    public enum Change { UNVERIFIED, SURFACE_IDENTITY_CHANGED, SAME_REPORTED_SCENE,
        OTHER_SURFACES_CHANGED_WITH_STABLE_PROJECTION_RECT, PROJECTION_RECT_CHANGED }
    private static final int MAX_SURFACES=64, MAX_DIMENSION=16384;

    public static final class Rect {
        public final int x,y,width,height;
        public Rect(int x,int y,int width,int height){this.x=x;this.y=y;this.width=width;this.height=height;}
        private boolean within(int w,int h){
            return x>=0&&y>=0&&width>0&&height>0&&(long)x+width<=w&&(long)y+height<=h;
        }
        @Override public boolean equals(Object obj){
            if(!(obj instanceof Rect))return false;
            Rect r=(Rect)obj;return x==r.x&&y==r.y&&width==r.width&&height==r.height;
        }
        @Override public int hashCode(){return Objects.hash(x,y,width,height);}
    }

    /** Local opaque observation label, not a supplier identifier to export. */
    public static final class Surface {
        final String label;final Role role;final Rect rect;
        public Surface(String label,Role role,Rect rect){this.label=label;this.role=role;this.rect=rect;}
        private boolean bounded(int w,int h){
            return label!=null&&label.matches("[A-Za-z0-9._-]{1,64}")&&role!=null&&rect!=null&&rect.within(w,h);
        }
        @Override public boolean equals(Object o){
            if(!(o instanceof Surface))return false;
            Surface s=(Surface)o;return Objects.equals(label,s.label)&&role==s.role&&Objects.equals(rect,s.rect);
        }
        @Override public int hashCode(){return Objects.hash(label,role,rect);}
    }

    public static final class Snapshot {
        final Key key;final long seq,at;
        final Proof attribution, completeWithinSource, sameCoordinates, roleMapping;
        final int width,height;
        final List<Surface> surfaces;
        public Snapshot(Key key,long seq,long at,Proof source,Proof complete,Proof coordinates,Proof mapping,
                        int width,int height,List<Surface> items) {
            this.key=key;this.seq=seq;this.at=at;attribution=source;completeWithinSource=complete;
            sameCoordinates=coordinates;roleMapping=mapping;this.width=width;this.height=height;
            // Bound before copying; a missing/oversized list is not an empty list.
            surfaces=items==null||items.size()>MAX_SURFACES?null:Collections.unmodifiableList(new ArrayList<>(items));
        }
    }

    public static final class Reading {
        public final Status status;
        private final CompositionEvidence issuer;
        private final long seq,at;
        private final int width,height;
        private final Surface projection;
        private final Map<String,Surface> scene;
        private Reading(CompositionEvidence issuer,Status status,Snapshot snap,Surface projection,Map<String,Surface> scene){
            this.issuer=issuer;this.status=status;this.projection=projection;this.scene=scene;
            seq=snap==null?0:snap.seq;at=snap==null?-1:snap.at;
            width=snap==null?0:snap.width;height=snap==null?0:snap.height;
        }
        // These remain unknown even if reported rectangles coincide or change.
        public Proof zOrder(){return Proof.UNKNOWN;}
        public Proof priorityClear(){return Proof.UNKNOWN;}
        public Proof actualGeometry(){return Proof.UNKNOWN;}
        public Proof touchMap(){return Proof.UNKNOWN;}
        public Proof nativeResizeCapability(){return Proof.UNKNOWN;}
        public Proof independentNativeReturn(){return Proof.UNKNOWN;}
        public boolean vehicleTestAllowed(){return false;}
    }

    private final Key session;private final long startedAt,maxAge;
    public CompositionEvidence(Key session,long start,long age){
        this.session=Objects.requireNonNull(session);
        if(!session.supported()||start<0||age<=0||age>60000)throw new IllegalArgumentException("fixture session/timing required");
        startedAt=start;maxAge=age;
    }
    private boolean fresh(long now,long at){return at>=startedAt&&now>=at&&now-at<=maxAge;}
    private static boolean yes(Proof p){return p==Proof.YES;}
    private static boolean dimension(int v){return v>0&&v<=MAX_DIMENSION;}
    private Reading unknown(){return new Reading(this,Status.UNVERIFIED,null,null,null);}

    /** Completeness is only of this scoped source, never the entire physical compositor. */
    public Reading describe(Snapshot s,long now){
        if(s==null||!session.equals(s.key)||s.seq<=0||!fresh(now,s.at)||!yes(s.attribution)
            ||!yes(s.completeWithinSource)||!yes(s.sameCoordinates)||!yes(s.roleMapping)
            ||!dimension(s.width)||!dimension(s.height)||s.surfaces==null||s.surfaces.size()>MAX_SURFACES)
            return unknown();
        Map<String,Surface> scene=new HashMap<>();
        Surface projection=null;int projections=0;
        for(Surface item:s.surfaces){
            if(item==null||!item.bounded(s.width,s.height)||scene.put(item.label,item)!=null)return unknown();
            if(item.role==Role.CARPLAY){projection=item;projections++;}
        }
        Status status=projections==0?Status.NO_PROJECTION_REPORTED:
            projections==1?Status.PROJECTION_REPORTED:Status.AMBIGUOUS_PROJECTION;
        return new Reading(this,status,s,projections==1?projection:null,Collections.unmodifiableMap(scene));
    }

    public Change compare(Reading a,Reading b,long now){
        if(a==null||b==null||a.issuer!=this||b.issuer!=this||a.status!=Status.PROJECTION_REPORTED
            ||b.status!=Status.PROJECTION_REPORTED||b.seq<=a.seq||b.at<=a.at||!fresh(now,b.at)
            ||a.width!=b.width||a.height!=b.height)return Change.UNVERIFIED;
        if(!a.projection.label.equals(b.projection.label))return Change.SURFACE_IDENTITY_CHANGED;
        if(!a.projection.rect.equals(b.projection.rect))return Change.PROJECTION_RECT_CHANGED;
        // List position, drawing order and occlusion are deliberately ignored.
        return a.scene.equals(b.scene)?Change.SAME_REPORTED_SCENE:
            Change.OTHER_SURFACES_CHANGED_WITH_STABLE_PROJECTION_RECT;
    }
}
