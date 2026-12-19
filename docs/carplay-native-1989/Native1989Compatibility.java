package moi3.performance.carplaycontract;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import static moi3.performance.carplaycontract.ReceiverContract.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.UNKNOWN;

/**
 * Read-only normalization of supplied diagnostic values. No IPC, process,
 * device, filesystem, native library or service access. Source labels and
 * capture times are fixture assertions; they are NOT authenticated evidence.
 */
public final class Native1989Compatibility {
    private Native1989Compatibility(){}
    public static final String NATIVE_NAME="navi-kombi-renderingsurface", PROJECTED_NAME="surfaceid://7005";
    enum Origin { FIRMWARE, COLLECTION, DETAIL, OWNERSHIP, TRANSPORT }
    public enum Status { INPUT_MISSING, INCOHERENT_CAPTURE, PROFILE_MISMATCH, SURFACE_MISMATCH,
        TRANSPORT_UNVERIFIED, OWNER_UNVERIFIED, OWNER_CONFLICT, REVIEW_REQUIRED }
    public enum RouteHint { UNKNOWN, NATIVE_CLEAR_CANDIDATE, OWN_PROJECTED_CANDIDATE }
    enum OwnerState { UNOWNED, CLAIMED, UNKNOWN }
    static final class Sample<T> {
        final Origin origin; final String boot,round; final long tick; final T value;
        Sample(Origin origin,String boot,String round,long tick,T value){
            this.origin=origin;this.boot=boot;this.round=round;this.tick=tick;this.value=value;
        }
    }
    static final class Firmware {
        final String platform,profile,train,hmi,inventory;
        Firmware(String platform,String profile,String train,String hmi,String inventory){
            this.platform=platform;this.profile=profile;this.train=train;this.hmi=hmi;this.inventory=inventory;
        }
    }
    static final class Owner {
        final OwnerState state; final String surfaceUuid,token;
        final Proof receiptClear,gateAbsent;
        Owner(OwnerState state,String surfaceUuid,String token,Proof receiptClear,Proof gateAbsent){
            this.state=state;this.surfaceUuid=surfaceUuid;this.token=token;
            this.receiptClear=receiptClear;this.gateAbsent=gateAbsent;
        }
    }
    static final class Link {
        final Transport mode; final Proof connected;
        Link(Transport mode,Proof connected){this.mode=mode;this.connected=connected;}
    }
    public static final class Report {
        public final Status status;
        public final RouteHint routeHint;
        public final boolean nativeEnabled=false;
        // Report never carries ReceiverContract.Proof, a trusted Environment,
        // lease, video, restoration receipt, or permission to dispatch.
        private Report(Status status,RouteHint hint){this.status=status;routeHint=hint;}
    }
    private static Report fail(Status s){return new Report(s,RouteHint.UNKNOWN);}
    private static boolean uuid(Object v){
        if(!(v instanceof String))return false;
        try{return UUID.fromString((String)v).toString().equals(v);}catch(IllegalArgumentException ex){return false;}
    }
    private static boolean hash(String v){return v!=null&&v.matches("[a-f0-9]{64}");}
    private static boolean token(String v){return v!=null&&v.matches("[A-Za-z0-9._-]{1,128}");}
    private static boolean coherent(long now,long age,long skew,Sample<?>... samples){
        if(now<0||age<=0||skew<0)return false;
        long min=now,max=0;
        Sample<?> first=samples[0];
        if(!uuid(first.boot)||!token(first.round))return false;
        Origin[] origins=Origin.values();
        for(int i=0;i<samples.length;i++){
            Sample<?> s=samples[i];
            if(s.origin!=origins[i]||!first.boot.equals(s.boot)||!first.round.equals(s.round)
                ||s.tick<0||s.tick>now||now-s.tick>age)return false;
            min=Math.min(min,s.tick);max=Math.max(max,s.tick);
        }
        return max-min<=skew;
    }
    private static Map<?,?> object(Object v){return v instanceof Map?(Map<?,?>)v:null;}
    private static boolean exactInt(Object v,int expected){return v instanceof Integer&&((Integer)v)==expected;}
    /** Consumes already-parsed maps from an offline caller. No permissive coercion.
     * Caller must provide stable snapshots, not concurrently changing maps.
     */
    static Report inspect(Sample<Firmware> fw,Sample<Map<String,?>> collection,Sample<Map<String,?>> detail,
                          Sample<Owner> owner,Sample<Link> transport,Lease expected,long now,long age,long skew){
        if(fw==null||collection==null||detail==null||owner==null||transport==null||
            fw.value==null||collection.value==null||detail.value==null||owner.value==null||transport.value==null)
            return fail(Status.INPUT_MISSING);
        if(!coherent(now,age,skew,fw,collection,detail,owner,transport))return fail(Status.INCOHERENT_CAPTURE);
        Firmware f=fw.value;
        if(!PLATFORM.equals(f.platform)||!PROFILE.equals(f.profile)||!TRAIN.equals(f.train)||!HMI.equals(f.hmi)||!hash(f.inventory))
            return fail(Status.PROFILE_MISMATCH);
        Map<String,?> c=collection.value,d=detail.value;
        if(!"ok".equals(c.get("status"))||!"ok".equals(d.get("status"))||!(c.get("data") instanceof List))
            return fail(Status.SURFACE_MISMATCH);
        List<?> rows=(List<?>)c.get("data");
        if(rows.isEmpty()||rows.size()>256)return fail(Status.SURFACE_MISMATCH);
        Map<?,?> candidate=null;
        for(Object item:rows){
            Map<?,?> r=object(item);
            if(r==null||!(r.get("internalIdentifier") instanceof String))return fail(Status.SURFACE_MISMATCH);
            if(SURFACE_ID.equals(r.get("internalIdentifier"))){
                if(candidate!=null)return fail(Status.SURFACE_MISMATCH);
                candidate=r;
            }
        }
        if(candidate==null||!uuid(candidate.get("id")))return fail(Status.SURFACE_MISMATCH);
        String id=(String)candidate.get("id");
        for(Object item:rows){
            Map<?,?> r=object(item);
            if(r==candidate)continue;
            Object other=r.get("id");
            if(other instanceof String&&id.equalsIgnoreCase((String)other)||NATIVE_NAME.equals(r.get("name"))||PROJECTED_NAME.equals(r.get("name")))
                return fail(Status.SURFACE_MISMATCH);
        }
        Map<?,?> row=object(d.get("data"));
        if(row==null||!id.equals(row.get("id"))||!SURFACE_ID.equals(row.get("internalIdentifier"))||
            !exactInt(row.get("width"),WIDTH)||!exactInt(row.get("height"),HEIGHT))return fail(Status.SURFACE_MISMATCH);
        Map<?,?> display=object(row.get("display"));
        Object name=row.get("name");
        if(display==null||!DISPLAY.equals(display.get("name"))||
            !(NATIVE_NAME.equals(name)||PROJECTED_NAME.equals(name))||
            candidate.containsKey("name")&&!name.equals(candidate.get("name")))return fail(Status.SURFACE_MISMATCH);
        Link t=transport.value;
        if(t.mode==null||t.mode==Transport.UNKNOWN||t.connected!=Proof.YES)return fail(Status.TRANSPORT_UNVERIFIED);
        Owner o=owner.value;
        if(!id.equals(o.surfaceUuid)||o.state==null||o.state==OwnerState.UNKNOWN)return fail(Status.OWNER_UNVERIFIED);
        if(expected==null){
            if(o.state==OwnerState.CLAIMED)return fail(Status.OWNER_CONFLICT);
            if(o.token!=null||o.receiptClear!=Proof.YES||o.gateAbsent!=Proof.YES||!NATIVE_NAME.equals(name))
                return fail(Status.OWNER_UNVERIFIED);
            return new Report(Status.REVIEW_REQUIRED,RouteHint.NATIVE_CLEAR_CANDIDATE);
        }
        Environment e=expected.key.environment;
        if(!e.supported()||!e.boot.equals(fw.boot)||!e.inventory.equals(f.inventory)||!e.surface.uuid.equals(id)||e.transport!=t.mode)
            return fail(Status.OWNER_CONFLICT);
        if(o.state!=OwnerState.CLAIMED||!expected.ownerToken.equals(o.token))
            return fail(Status.OWNER_CONFLICT);
        if(!PROJECTED_NAME.equals(name)||o.receiptClear!=Proof.NO||o.gateAbsent!=Proof.NO)
            return fail(Status.OWNER_UNVERIFIED);
        // Even positive diagnostic hints cannot assert LIVE; no independent
        // renderer, lock atomicity, provenance or causal restoration proof.
        return new Report(Status.REVIEW_REQUIRED,RouteHint.OWN_PROJECTED_CANDIDATE);
    }

    /**
     * Adapter extension point for the real firmware compatibility layer.
     * It intentionally has NO delegate, no commands and no production scope.
     * All reports, including perfectly matching synthetic inputs, remain blocked.
     */
    static final class BlockedBackend implements Backend {
        private final Capabilities unavailable=new Capabilities(Scope.UNAVAILABLE,
            UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN);
        public Preflight preflight(){return new Preflight(1,null,unavailable,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,
            Route.UNKNOWN,Ownership.UNKNOWN);}
        public Reply apply(Order order){throw new IllegalStateException("native 1989 compatibility not verified");}
        public Observation observe(Lease expected){throw new IllegalStateException("native observation unavailable");}
        public Readback readback(Order expected){throw new IllegalStateException("native recovery unavailable");}
    }
}
