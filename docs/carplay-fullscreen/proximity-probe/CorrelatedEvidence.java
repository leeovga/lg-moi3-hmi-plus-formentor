package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import java.util.Objects;

/**
 * Offline correlation only. These inputs are NORMALIZED observations, not the
 * supplier ABI. They cannot authorize a layout operation or a vehicle test.
 * One collector per verified session/clock domain would be needed at runtime.
 */
public final class CorrelatedEvidence {
    public enum Status { CLOCK_REJECTED, UNVERIFIED, BASELINE, COMPARED }
    public enum ProximityCandidate { NO_CORRELATED_EVENT, NEAR_CALLBACK, FAR_CALLBACK }
    public enum Change { UNVERIFIED, SAME_REPORTED_SCENE_AND_STREAM,
        SURROUNDING_SURFACES_ONLY, STREAM_ONLY, PROJECTION_RECT_ONLY,
        RECT_AND_STREAM, OTHER_SURFACES_AND_STREAM, SURFACE_IDENTITY_CHANGED }

    /** Must be supplied by an independently attributed callback producer, not
     * an operator mark, cached value, default Boolean, or absence of events.
     * Here all values are synthetic. At no point do we infer sensor health. */
    public static final class Callback {
        final Key key;
        final long seq, at;
        final Proof attribution;
        final Proximity value;
        public Callback(Key key,long seq,long at,Proof source,Proximity value) {
            this.key=key;this.seq=seq;this.at=at;attribution=source;this.value=value;
        }
    }

    /** An event is only contextual. Its proximity value cannot be fed directly
     * into FullscreenController as a trusted healthy level or a trigger. */
    public static final class Result {
        public final Status status;
        public final Change change;
        public final ProximityCandidate proximity;
        private Result(Status status,Change change,ProximityCandidate proximity){
            this.status=status;this.change=change;this.proximity=proximity;
        }
        public Proof sensorHealthy(){return Proof.UNKNOWN;}
        public Proof priorityClear(){return Proof.UNKNOWN;}
        public Proof touchMap(){return Proof.UNKNOWN;}
        public Proof nativeResizeCapability(){return Proof.UNKNOWN;}
        public Proof nativeReturn(){return Proof.UNKNOWN;}
        public boolean vehicleTestAllowed(){return false;}
    }

    private final Key session;
    private final long start,age,skew;
    private final ProjectionStreamEvidence stream;
    private final CompositionEvidence composition;
    private long clock=-1, lastVisibility, lastStream, lastScene, lastCallback, lastEnd=-1, lastCallbackAt=-1;
    private boolean clockFailed;
    private ProjectionStreamEvidence.Reading baselineStream;
    private CompositionEvidence.Reading baselineScene;
    public CorrelatedEvidence(Key session,ProjectionStreamEvidence.Namespace namespace,long start,long age,long skew){
        this.session=Objects.requireNonNull(session);
        this.start=start;this.age=age;this.skew=skew;
        stream=new ProjectionStreamEvidence(session,namespace,start,age,skew);
        composition=new CompositionEvidence(session,start,age);
    }
    private static boolean yes(Proof p){return p==Proof.YES;}
    private Result reject(Status status){
        baselineStream=null;baselineScene=null;
        return new Result(status,Change.UNVERIFIED,ProximityCandidate.NO_CORRELATED_EVENT);
    }
    private boolean fresh(long at,long now){return at>=start&&now>=at&&now-at<=age;}

    /** Call on one serialized diagnostic stream. Any discontinuity clears the
     * comparison baseline; accepted sequence high water marks are retained.
     * A common clock and mapping of projection instance to reported surface
     * are separate prerequisites, never inferred from matching times. */
    public synchronized Result observe(ProjectionStreamEvidence.Visibility v,
        ProjectionStreamEvidence.Stream s,CompositionEvidence.Snapshot c,Callback p,
        Proof sharedClock,Proof sameProjectionInstance,long now){
        if(clockFailed||now<0||now<clock){clockFailed=true;return reject(Status.CLOCK_REJECTED);}
        clock=now;
        if(!yes(sharedClock)||!yes(sameProjectionInstance)||v==null||s==null||c==null)
            return reject(Status.UNVERIFIED);
        ProjectionStreamEvidence.Reading sr=stream.describe(v,s,now);
        CompositionEvidence.Reading cr=composition.describe(c,now);
        if(sr.status!=ProjectionStreamEvidence.Status.STREAM_CANDIDATE
            ||cr.status!=CompositionEvidence.Status.PROJECTION_REPORTED)
            return reject(Status.UNVERIFIED);
        long first=Math.min(c.at,Math.min(v.at,s.at)), end=Math.max(c.at,Math.max(v.at,s.at));
        if(end-first>skew||first<=lastEnd||v.seq<=lastVisibility||s.seq<=lastStream||c.seq<=lastScene)
            return reject(Status.UNVERIFIED);
        ProximityCandidate pc=ProximityCandidate.NO_CORRELATED_EVENT;
        // Never reuse a callback or assume its old value is still current.
        if(p!=null&&session.equals(p.key)&&p.seq>lastCallback&&p.at>lastCallbackAt
            &&yes(p.attribution)&&fresh(p.at,now)&&Math.max(end,p.at)-Math.min(first,p.at)<=skew){
            lastCallback=p.seq;lastCallbackAt=p.at;
            if(p.value==Proximity.NEAR)pc=ProximityCandidate.NEAR_CALLBACK;
            else if(p.value==Proximity.FAR)pc=ProximityCandidate.FAR_CALLBACK;
        }
        Status status=Status.BASELINE;Change change=Change.UNVERIFIED;
        if(baselineStream!=null&&baselineScene!=null&&first-lastEnd<=age){
            change=classify(stream.compare(baselineStream,sr,now),composition.compare(baselineScene,cr,now));
            if(change!=Change.UNVERIFIED)status=Status.COMPARED;
        }
        lastVisibility=v.seq;lastStream=s.seq;lastScene=c.seq;lastEnd=end;
        baselineStream=sr;baselineScene=cr;
        return new Result(status,change,pc);
    }
    private static Change classify(ProjectionStreamEvidence.Comparison s,CompositionEvidence.Change c){
        if(c==CompositionEvidence.Change.UNVERIFIED||s==ProjectionStreamEvidence.Comparison.UNVERIFIED)
            return Change.UNVERIFIED;
        if(c==CompositionEvidence.Change.SURFACE_IDENTITY_CHANGED)return Change.SURFACE_IDENTITY_CHANGED;
        boolean changed=s==ProjectionStreamEvidence.Comparison.CHANGED_REPORTED_PARAMETERS;
        switch(c){
            case SAME_REPORTED_SCENE:return changed?Change.STREAM_ONLY:Change.SAME_REPORTED_SCENE_AND_STREAM;
            case OTHER_SURFACES_CHANGED_WITH_STABLE_PROJECTION_RECT:return changed?Change.OTHER_SURFACES_AND_STREAM:Change.SURROUNDING_SURFACES_ONLY;
            case PROJECTION_RECT_CHANGED:return changed?Change.RECT_AND_STREAM:Change.PROJECTION_RECT_ONLY;
            default:return Change.UNVERIFIED;
        }
    }
}
