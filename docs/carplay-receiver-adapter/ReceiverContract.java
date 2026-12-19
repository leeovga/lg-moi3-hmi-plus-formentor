package moi3.performance.carplaycontract;

import java.util.Objects;
import java.util.UUID;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/**
 * Abstract offline boundary, NOT an IPC schema or a native API declaration.
 * Positive assertions are supplied only by the synthetic fixture in this phase.
 * Native implementations must independently establish and correlate evidence,
 * serialize revalidation/effects under the existing owner's authority, and
 * report incomplete/ambiguous results instead of manufacturing proof.
 */
public final class ReceiverContract {
    private ReceiverContract(){}
    public static final String PLATFORM="MQB37_SE_HIGH_EU";
    public static final String PROFILE="MOI3-LG-SE-1989";
    public static final String TRAIN="MOI3_EU_SE_R9890L";
    public static final String HMI="H42.325.153";
    public static final String DISPLAY="navi-kombi-display";
    public static final String SURFACE_ID="33";
    public static final int WIDTH=1280, HEIGHT=480;
    public enum Scope { UNAVAILABLE, FIXTURE_ONLY }
    public enum Ownership { UNOWNED, OWN, FOREIGN, UNKNOWN }
    public enum Route { NATIVE, OWN_PROJECTION, OTHER, UNKNOWN }
    public enum Guard { STARTING, READY, RUNNING, STOPPED, FAILED, UNKNOWN }
    public enum Kind { START, RESTORE }
    public enum Effect { APPLIED, NO_EFFECT, UNKNOWN }
    public enum RecoveryState { PENDING, COMPLETE, FAILED }
    public enum Codec { H264, UNKNOWN }
    private static <T> T nn(T t){return Objects.requireNonNull(t);}
    private static String token(String value){
        if(value==null||!value.matches("[A-Za-z0-9._-]{1,128}"))throw new IllegalArgumentException("invalid opaque token");
        return value;
    }
    private static boolean version(long n){return n>0;}
    private static String uuid(String raw){
        try{String s=UUID.fromString(raw).toString();if(s.equals(raw))return s;}catch(RuntimeException invalid){}
        throw new IllegalArgumentException("noncanonical surface UUID");
    }
    public static final class Surface {
        public final String uuid,id,display;
        public final int width,height;
        public final Proof unique,detailVerified;
        public Surface(String uuid,String id,String display,int w,int h,Proof unique,Proof detailVerified){
            this.uuid=uuid(uuid);this.id=nn(id);this.display=nn(display);width=w;height=h;
            this.unique=nn(unique);this.detailVerified=nn(detailVerified);
        }
        public boolean supported(){return SURFACE_ID.equals(id)&&DISPLAY.equals(display)&&width==WIDTH&&height==HEIGHT
            &&unique==YES&&detailVerified==YES;}
        @Override public boolean equals(Object o){
            if(!(o instanceof Surface))return false;Surface s=(Surface)o;
            return uuid.equals(s.uuid)&&id.equals(s.id)&&display.equals(s.display)&&width==s.width&&height==s.height
                &&unique==s.unique&&detailVerified==s.detailVerified;
        }
        @Override public int hashCode(){return Objects.hash(uuid,id,display,width,height,unique,detailVerified);}
    }
    public static final class Environment {
        public final String boot,platform,profile,train,hmi,inventory;
        public final Surface surface;
        public final Transport transport;
        public Environment(String boot,String platform,String profile,String train,String hmi,String inventory,Surface surface,Transport transport){
            this.boot=token(boot);this.platform=nn(platform);this.profile=nn(profile);this.train=nn(train);this.hmi=nn(hmi);
            this.inventory=token(inventory);this.surface=nn(surface);this.transport=nn(transport);
        }
        public boolean supported(){return PLATFORM.equals(platform)&&PROFILE.equals(profile)&&TRAIN.equals(train)&&HMI.equals(hmi)
            &&surface.supported()&&transport!=Transport.UNKNOWN;}
        @Override public boolean equals(Object o){
            if(!(o instanceof Environment))return false;Environment e=(Environment)o;
            return boot.equals(e.boot)&&platform.equals(e.platform)&&profile.equals(e.profile)&&train.equals(e.train)
                &&hmi.equals(e.hmi)&&inventory.equals(e.inventory)&&surface.equals(e.surface)&&transport==e.transport;
        }
        @Override public int hashCode(){return Objects.hash(boot,platform,profile,train,hmi,inventory,surface,transport);}
    }
    /** Separate capabilities, not a package name/version alone. Scope cannot assert native availability. */
    public static final class Capabilities {
        public final Scope scope;
        public final Proof bootVerified,profileVerified,inventoryVerified,authorization,receiverLoaded,secondaryCapability,
            exclusiveOwner,independentReadback,presentationEvidence,wired,wireless;
        public Capabilities(Scope scope,Proof bootVerified,Proof profileVerified,Proof inventoryVerified,Proof authorization,
                            Proof receiverLoaded,Proof secondaryCapability,Proof exclusiveOwner,Proof independentReadback,
                            Proof presentationEvidence,Proof wired,Proof wireless){
            this.scope=nn(scope);this.bootVerified=nn(bootVerified);this.profileVerified=nn(profileVerified);
            this.inventoryVerified=nn(inventoryVerified);this.authorization=nn(authorization);this.receiverLoaded=nn(receiverLoaded);
            this.secondaryCapability=nn(secondaryCapability);this.exclusiveOwner=nn(exclusiveOwner);
            this.independentReadback=nn(independentReadback);this.presentationEvidence=nn(presentationEvidence);
            this.wired=nn(wired);this.wireless=nn(wireless);
        }
        boolean profile(Environment e){return scope==Scope.FIXTURE_ONLY&&bootVerified==YES&&profileVerified==YES&&e!=null&&e.supported();}
        boolean assets(Environment e){return profile(e)&&inventoryVerified==YES&&authorization==YES&&receiverLoaded==YES
            &&secondaryCapability==YES&&exclusiveOwner==YES&&independentReadback==YES&&presentationEvidence==YES
            &&(e.transport==Transport.WIRED?wired==YES:e.transport==Transport.WIRELESS&&wireless==YES);}
        @Override public boolean equals(Object o){
            if(!(o instanceof Capabilities))return false;Capabilities c=(Capabilities)o;
            return scope==c.scope&&bootVerified==c.bootVerified&&profileVerified==c.profileVerified&&inventoryVerified==c.inventoryVerified
                &&authorization==c.authorization&&receiverLoaded==c.receiverLoaded&&secondaryCapability==c.secondaryCapability
                &&exclusiveOwner==c.exclusiveOwner&&independentReadback==c.independentReadback&&presentationEvidence==c.presentationEvidence
                &&wired==c.wired&&wireless==c.wireless;
        }
        @Override public int hashCode(){return Objects.hash(scope,bootVerified,profileVerified,inventoryVerified,authorization,receiverLoaded,
            secondaryCapability,exclusiveOwner,independentReadback,presentationEvidence,wired,wireless);}
    }
    public static final class Preflight {
        public final long version;
        public final Environment environment;
        public final Capabilities capabilities;
        public final Proof fresh,transportVerified,ownershipVerified,parked,aaClear,receiptClear,gateAbsent;
        public final Route route;
        public final Ownership owner;
        public Preflight(long version,Environment e,Capabilities caps,Proof fresh,Proof transportVerified,Proof ownershipVerified,Proof parked,Proof aaClear,
                         Proof receiptClear,Proof gateAbsent,Route route,Ownership owner){
            if(!version(version))throw new IllegalArgumentException("invalid evidence version");
            this.version=version;environment=e;capabilities=nn(caps);this.fresh=nn(fresh);this.transportVerified=nn(transportVerified);this.ownershipVerified=nn(ownershipVerified);
            this.parked=nn(parked);this.aaClear=nn(aaClear);this.receiptClear=nn(receiptClear);this.gateAbsent=nn(gateAbsent);
            this.route=nn(route);this.owner=nn(owner);
        }
        public boolean sameContext(Preflight p){
            return p!=null&&Objects.equals(environment,p.environment)&&capabilities.equals(p.capabilities)&&fresh==p.fresh
                &&transportVerified==p.transportVerified&&ownershipVerified==p.ownershipVerified&&parked==p.parked&&aaClear==p.aaClear&&receiptClear==p.receiptClear
                &&gateAbsent==p.gateAbsent&&route==p.route&&owner==p.owner;
        }
        public boolean same(Preflight p){return p!=null&&version==p.version&&sameContext(p);}
        public boolean verifiedContext(){return fresh==YES&&capabilities.profile(environment)&&transportVerified==YES;}
        public boolean nativeClear(){return verifiedContext()&&ownershipVerified==YES&&route==Route.NATIVE&&owner==Ownership.UNOWNED&&receiptClear==YES&&gateAbsent==YES;}
        public boolean admissible(){return nativeClear()&&capabilities.assets(environment)&&parked==YES&&aaClear==YES;}
        public Admission admission(){
            if(fresh!=YES)return Admission.unknown();
            Proof profile=capabilities.profile(environment)?YES:UNKNOWN;
            Proof assets=capabilities.assets(environment)&&transportVerified==YES?YES:UNKNOWN;
            Proof nativeFree=verifiedContext()&&ownershipVerified==YES&&route==Route.NATIVE&&owner==Ownership.UNOWNED&&gateAbsent==YES?YES:UNKNOWN;
            return new Admission(profile,assets,parked,aaClear,nativeFree,receiptClear);
        }
    }
    /** Maps the V2 binding to the boot, exact profile, surface and inventory identity. */
    public static final class Key {
        public final Binding binding;
        public final Environment environment;
        public Key(Binding binding,Environment e){
            this.binding=nn(binding);environment=nn(e);
            if(!e.supported()||binding.transport!=e.transport)throw new IllegalArgumentException("unexpected binding environment");
        }
        @Override public boolean equals(Object o){return o instanceof Key&&binding.equals(((Key)o).binding)&&environment.equals(((Key)o).environment);}
        @Override public int hashCode(){return Objects.hash(binding,environment);}
    }
    /** Owner token supplied by backend, never inferred from route, PID or UI request. */
    public static final class Lease {
        public final Key key;
        public final String ownerToken;
        public Lease(Key key,String ownerToken){this.key=nn(key);this.ownerToken=token(ownerToken);}
        @Override public boolean equals(Object o){return o instanceof Lease&&key.equals(((Lease)o).key)&&ownerToken.equals(((Lease)o).ownerToken);}
        @Override public int hashCode(){return Objects.hash(key,ownerToken);}
    }
    public static final class Order {
        public final long serial,expectedVersion;
        public final Kind kind;
        public final Key key;
        public final Lease lease;
        public Order(long serial,Kind kind,Key key,Lease lease,long expectedVersion){
            if(!version(serial)||!version(expectedVersion))throw new IllegalArgumentException("invalid order identity");
            this.serial=serial;this.kind=nn(kind);this.key=nn(key);this.lease=lease;this.expectedVersion=expectedVersion;
            if((kind==Kind.START)!=(lease==null)||lease!=null&&!key.equals(lease.key))throw new IllegalArgumentException("foreign order lease");
        }
        public boolean same(Order o){return o!=null&&serial==o.serial&&kind==o.kind&&key.equals(o.key)
            &&Objects.equals(lease,o.lease)&&expectedVersion==o.expectedVersion;}
    }
    /** APPLIED is only backend delivery; independent readback is still required. */
    public static final class Reply {
        public final Order order;
        public final Effect effect;
        public final Lease lease;
        public Reply(Order order,Effect effect,Lease lease){this.order=nn(order);this.effect=nn(effect);this.lease=lease;}
        public boolean matches(Order expected){
            return expected.same(order)&&(effect==Effect.APPLIED?lease!=null&&expected.key.equals(lease.key)
                &&(expected.kind==Kind.START||expected.lease.equals(lease)):lease==null);
        }
    }
    public static final class Video {
        public final Lease lease;
        public final long generation,frameSequence;
        public final Codec codec;
        public final int width,height;
        public final Proof configured,idrSeen,presented,fresh;
        public Video(Lease lease,long generation,long frameSequence,Codec codec,int width,int height,
                     Proof configured,Proof idrSeen,Proof presented,Proof fresh){
            this.lease=nn(lease);this.generation=generation;this.frameSequence=frameSequence;
            this.codec=nn(codec);this.width=width;this.height=height;this.configured=nn(configured);
            this.idrSeen=nn(idrSeen);this.presented=nn(presented);this.fresh=nn(fresh);
        }
        public boolean valid(Lease expected,long gen){return expected.equals(lease)&&gen>0&&generation==gen&&frameSequence>0
            &&codec==Codec.H264&&width==WIDTH&&height==HEIGHT&&configured==YES&&idrSeen==YES&&presented==YES&&fresh==YES;}
        @Override public boolean equals(Object o){
            if(!(o instanceof Video))return false;Video v=(Video)o;
            return lease.equals(v.lease)&&generation==v.generation&&frameSequence==v.frameSequence&&codec==v.codec
                &&width==v.width&&height==v.height&&configured==v.configured&&idrSeen==v.idrSeen&&presented==v.presented&&fresh==v.fresh;
        }
        @Override public int hashCode(){return Objects.hash(lease,generation,frameSequence,codec,width,height,configured,idrSeen,presented,fresh);}
    }
    public static final class Observation {
        public final long version,activeGeneration;
        public final Environment environment;
        public final Lease lease;
        public final Proof fresh,identityVerified,ownershipVerified,linkConnected,gate,parked,aaClear,integrity;
        public final Ownership owner;
        public final Route route;
        public final Guard guard;
        public final Video video;
        public Observation(long version,Environment e,Lease lease,Proof fresh,Proof identityVerified,Proof ownershipVerified,
                           Proof linkConnected,Proof gate,Proof parked,Proof aaClear,Proof integrity,
                           Ownership owner,Route route,Guard guard,long generation,Video video){
            if(!version(version))throw new IllegalArgumentException("invalid evidence version");
            this.version=version;environment=e;this.lease=lease;this.fresh=nn(fresh);this.identityVerified=nn(identityVerified);
            this.ownershipVerified=nn(ownershipVerified);this.linkConnected=nn(linkConnected);this.gate=nn(gate);this.parked=nn(parked);
            this.aaClear=nn(aaClear);this.integrity=nn(integrity);this.owner=nn(owner);this.route=nn(route);this.guard=nn(guard);
            activeGeneration=generation;this.video=video;
        }
        public boolean owns(Lease expected){return fresh==YES&&identityVerified==YES&&ownershipVerified==YES&&owner==Ownership.OWN
            &&expected.equals(lease)&&expected.key.environment.equals(environment)&&environment.supported()
            &&(route==Route.NATIVE||route==Route.OWN_PROJECTION);}
        public boolean same(Observation o){
            return o!=null&&version==o.version&&Objects.equals(environment,o.environment)&&Objects.equals(lease,o.lease)
                &&fresh==o.fresh&&identityVerified==o.identityVerified&&ownershipVerified==o.ownershipVerified&&linkConnected==o.linkConnected
                &&gate==o.gate&&parked==o.parked&&aaClear==o.aaClear&&integrity==o.integrity&&owner==o.owner&&route==o.route
                &&guard==o.guard&&activeGeneration==o.activeGeneration&&Objects.equals(video,o.video);
        }
    }
    public static final class Readback {
        public final Order restore;
        public final long version;
        public final Environment environment;
        public final RecoveryState state;
        public final Proof fresh,identityVerified,afterRestore,guardStopped,receiverReleased,receiptClear,othersUnchanged,gateAbsent;
        public final Ownership owner;
        public final Route route;
        public Readback(Order restore,long version,Environment e,RecoveryState state,Proof fresh,Proof identityVerified,
                        Proof afterRestore,Proof guardStopped,Proof receiverReleased,Proof receiptClear,Proof othersUnchanged,
                        Proof gateAbsent,Ownership owner,Route route){
            this.restore=nn(restore);this.version=version;environment=e;this.state=nn(state);this.fresh=nn(fresh);
            this.identityVerified=nn(identityVerified);this.afterRestore=nn(afterRestore);this.guardStopped=nn(guardStopped);
            this.receiverReleased=nn(receiverReleased);this.receiptClear=nn(receiptClear);this.othersUnchanged=nn(othersUnchanged);
            this.gateAbsent=nn(gateAbsent);this.owner=nn(owner);this.route=nn(route);
        }
        public boolean correlated(Order expected){return expected.same(restore)&&version>expected.expectedVersion&&fresh==YES
            &&identityVerified==YES&&expected.key.environment.equals(environment)&&environment.supported()&&afterRestore==YES;}
        public boolean restored(Order expected){return correlated(expected)&&state==RecoveryState.COMPLETE&&guardStopped==YES
            &&receiverReleased==YES&&receiptClear==YES&&othersUnchanged==YES&&gateAbsent==YES&&owner==Ownership.UNOWNED&&route==Route.NATIVE;}
        public boolean same(Readback r){return r!=null&&restore.same(r.restore)&&version==r.version&&Objects.equals(environment,r.environment)
            &&state==r.state&&fresh==r.fresh&&identityVerified==r.identityVerified&&afterRestore==r.afterRestore
            &&guardStopped==r.guardStopped&&receiverReleased==r.receiverReleased&&receiptClear==r.receiptClear&&othersUnchanged==r.othersUnchanged
            &&gateAbsent==r.gateAbsent&&owner==r.owner&&route==r.route;}
    }
    /** Package-private offline extension point: no native implementation is supplied.
     * START/RESTORE must be conditional and at most once under the owner's lock.
     * readback must be independent, causally after RESTORE and same identity.
     */
    interface Backend {
        Preflight preflight();
        Reply apply(Order order);
        Observation observe(Lease expected);
        Readback readback(Order expected);
    }
}
