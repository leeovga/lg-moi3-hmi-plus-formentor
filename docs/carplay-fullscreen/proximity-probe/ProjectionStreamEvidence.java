package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import java.util.Objects;

/**
 * Test-only normalization contract for possible ASL visibility and DSI stream
 * observations. No supplier code, callbacks, control or geometry mutation.
 * Attribution and validity are external fixture assertions, never derived from
 * a service name, default value, numeric validFlag/connectionMethod or time.
 */
public final class ProjectionStreamEvidence {
    public enum Namespace { CARPLAY, CARPLAY2 }
    public enum Status { UNKNOWN, NOT_CARPLAY_VISIBLE, CONFLICT, CARPLAY_VISIBILITY_CANDIDATE, STREAM_CANDIDATE }
    public enum Comparison { UNVERIFIED, UNCHANGED_REPORTED_PARAMETERS, CHANGED_REPORTED_PARAMETERS }

    public static final class Visibility {
        final Key key;
        final long seq, at;
        final Proof attribution, cpValid, aaValid;
        final Boolean cp, aa;
        public Visibility(Key k,long seq,long at,Proof source,Proof cpValid,Boolean cp,Proof aaValid,Boolean aa) {
            key=Objects.requireNonNull(k);this.seq=seq;this.at=at;attribution=source;
            this.cpValid=cpValid;this.cp=cp;this.aaValid=aaValid;this.aa=aa;
        }
    }

    /** Codec and canvas are kept separate; offsets have no inferred coordinate frame. */
    public static final class Parameters {
        public final int codecWidth,codecHeight,canvasWidth,canvasHeight,offsetX,offsetY;
        public Parameters(int cw,int ch,int w,int h,int x,int y) {
            codecWidth=cw;codecHeight=ch;canvasWidth=w;canvasHeight=h;offsetX=x;offsetY=y;
        }
        // Diagnostic envelope only, NOT a known firmware or display capability.
        boolean bounded() {
            return dim(codecWidth)&&dim(codecHeight)&&dim(canvasWidth)&&dim(canvasHeight)
                &&offsetX>=-32768&&offsetX<=32768&&offsetY>=-32768&&offsetY<=32768;
        }
        private static boolean dim(int x){return x>0&&x<=16384;}
        boolean same(Parameters p){
            return p!=null&&codecWidth==p.codecWidth&&codecHeight==p.codecHeight&&canvasWidth==p.canvasWidth
                &&canvasHeight==p.canvasHeight&&offsetX==p.offsetX&&offsetY==p.offsetY;
        }
    }

    public static final class Stream {
        final Key key;
        final Namespace namespace;
        final long seq,at;
        final Proof attribution,valid;
        final Parameters parameters;
        public Stream(Key k,Namespace ns,long seq,long at,Proof source,Proof valid,Parameters p) {
            key=Objects.requireNonNull(k);namespace=ns;this.seq=seq;this.at=at;
            attribution=source;this.valid=valid;parameters=p;
        }
    }

    public static final class Reading {
        public final Status status;
        public final Parameters reported;
        private final ProjectionStreamEvidence issuer;
        private final long visibilitySeq,visibilityAt,streamSeq,streamAt;
        private Reading(ProjectionStreamEvidence issuer,Status status,Visibility v,Stream s) {
            this.issuer=issuer;this.status=status;reported=s==null?null:s.parameters;
            visibilitySeq=v==null?0:v.seq;visibilityAt=v==null?-1:v.at;
            streamSeq=s==null?0:s.seq;streamAt=s==null?-1:s.at;
        }
        // No result, including a change, implies any of these assertions.
        public Proof nativeResizeCapability(){return Proof.UNKNOWN;}
        public Proof actualGeometry(){return Proof.UNKNOWN;}
        public Proof safeArea(){return Proof.UNKNOWN;}
        public Proof touchMap(){return Proof.UNKNOWN;}
        public boolean vehicleTestAllowed(){return false;}
    }

    private final Key session;
    private final Namespace namespace;
    private final long startedAt,maxAge,maxSkew;
    public ProjectionStreamEvidence(Key key,Namespace ns,long start,long age,long skew) {
        session=Objects.requireNonNull(key);namespace=Objects.requireNonNull(ns);
        if(!key.supported()||start<0||age<=0||age>60000||skew<0||skew>age)
            throw new IllegalArgumentException("fixture session/timing required");
        startedAt=start;maxAge=age;maxSkew=skew;
    }
    private boolean fresh(long now,long at) {
        return at>=startedAt&&now>=at&&now-at<=maxAge;
    }
    private static boolean yes(Proof value){return value==Proof.YES;}
    private Reading read(Status status,Visibility v,Stream s){return new Reading(this,status,v,s);}

    /** No retained last-known stream on missing, stale, conflicting or foreign evidence. */
    public Reading describe(Visibility v,Stream s,long now) {
        if(v==null||!session.equals(v.key)||v.seq<=0||!fresh(now,v.at)||!yes(v.attribution)
            ||!yes(v.cpValid)||!yes(v.aaValid)||v.cp==null||v.aa==null)
            return read(Status.UNKNOWN,null,null);
        if(v.cp&&v.aa)return read(Status.CONFLICT,v,null);
        if(!v.cp)return read(Status.NOT_CARPLAY_VISIBLE,v,null);
        if(s==null||!session.equals(s.key)||s.namespace!=namespace||s.seq<=0||!fresh(now,s.at)
            ||Math.abs(s.at-v.at)>maxSkew||!yes(s.attribution)||!yes(s.valid)
            ||s.parameters==null||!s.parameters.bounded())
            return read(Status.CARPLAY_VISIBILITY_CANDIDATE,v,null);
        return read(Status.STREAM_CANDIDATE,v,s);
    }

    /** Requires later fresh observations from the same collector and session.
     *  Never interprets a parameter change as an acknowledged layout operation.
     */
    public Comparison compare(Reading earlier,Reading later,long now) {
        if(earlier==null||later==null||earlier.issuer!=this||later.issuer!=this
            ||earlier.status!=Status.STREAM_CANDIDATE||later.status!=Status.STREAM_CANDIDATE
            ||later.visibilitySeq<=earlier.visibilitySeq||later.streamSeq<=earlier.streamSeq
            ||Math.min(later.visibilityAt,later.streamAt)<=Math.max(earlier.visibilityAt,earlier.streamAt)
            ||!fresh(now,later.visibilityAt)||!fresh(now,later.streamAt))
            return Comparison.UNVERIFIED;
        return earlier.reported.same(later.reported)?Comparison.UNCHANGED_REPORTED_PARAMETERS
            :Comparison.CHANGED_REPORTED_PARAMETERS;
    }
}
