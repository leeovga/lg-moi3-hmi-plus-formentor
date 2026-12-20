package moi3.fullscreen.fixture;

import java.util.Objects;

/**
 * Pure, offline policy. No native calls, listeners, vehicle I/O, or UI integration.
 * The caller must implement conditional effects and independently prove readback.
 * All time units are synthetic monotonic milliseconds; no native API is inferred.
 */
public final class FullscreenController {
    public enum Proof { YES, NO, UNKNOWN }
    public enum Proximity { NEAR, FAR, UNKNOWN }
    public enum Transport { WIRED, WIRELESS, UNKNOWN }
    public enum Layout { NATIVE, EXPANDED, UNKNOWN }
    public enum Owner { FACTORY, EXPERIMENT, FOREIGN, UNKNOWN }
    public enum State { UNVERIFIED, NATIVE, EXPANSION_PENDING, EXPANDED, RETURN_DEFERRED, RESTORE_PENDING, LOCKED }
    public enum Reason { INITIAL, NORMAL, WAIT_AWAY, EXPANSION_REQUEST, EXPANSION_VERIFIED, RETURN_NEEDED,
        TOUCH_BUSY, RESTORE_REQUEST, RESTORE_VERIFIED, ADMISSION_BLOCKED, REJECTED, TIMEOUT, IDENTITY,
        INCONSISTENT, READBACK, CLOCK }
    public enum Kind { EXPAND, RESTORE }
    public enum Effect { APPLIED, NO_EFFECT, UNKNOWN }

    private static <T> T nn(T t) { return Objects.requireNonNull(t); }
    private static boolean yes(Proof p) { return p == Proof.YES; }
    private static String token(String v) {
        if (v == null || !v.matches("[A-Za-z0-9._-]{1,120}"))
            throw new IllegalArgumentException("invalid fixture identity");
        return v;
    }
    private static boolean within(long now, long then, long budget) {
        return now >= 0 && then >= 0 && now >= then && now - then <= budget;
    }

    /** Session identity and the precise reference profile; all tokens here are opaque fixture labels. */
    public static final class Key {
        public final String boot, session, display, inventory, firmware, hmi, platform;
        public final Transport transport;
        public Key(String boot,String session,String display,String inventory,String firmware,String hmi,String platform,Transport transport) {
            this.boot=token(boot);this.session=token(session);this.display=token(display);this.inventory=token(inventory);
            this.firmware=nn(firmware);this.hmi=nn(hmi);this.platform=nn(platform);this.transport=nn(transport);
        }
        public boolean supported() {
            return firmware.equals("1989") && hmi.equals("H42.325.153") && platform.equals("MQB37_SE_HIGH_EU")
                && transport!=Transport.UNKNOWN;
        }
        @Override public boolean equals(Object o) {
            if (!(o instanceof Key)) return false;
            Key k=(Key)o;
            return boot.equals(k.boot)&&session.equals(k.session)&&display.equals(k.display)&&inventory.equals(k.inventory)
                &&firmware.equals(k.firmware)&&hmi.equals(k.hmi)&&platform.equals(k.platform)&&transport==k.transport;
        }
        @Override public int hashCode(){return Objects.hash(boot,session,display,inventory,firmware,hmi,platform,transport);}
    }

    /**
     * Assertions are independent, not derived from an acknowledgement:
     * geometry and safeArea assert actual rendering; touchMap actual input mapping;
     * essentialControls includes native climate/defogging and warning access.
     * priorityClear excludes native priority views (parking/camera, warning, etc.).
     * No inference of physical distance or hand position from proximity.
     */
    public static final class Observation {
        public final Key key;
        public final long version,capturedAt,sensorAt;
        public final Layout layout;
        public final Owner owner;
        public final String ownerToken;
        public final Proximity proximity;
        public final Proof identity,ownership,fresh,sensorHealthy,enabled,capable,connected,foreground,
            stationary,priorityClear,interactionIdle,manualReturn,geometry,safeArea,touchMap,essentialControls,audio;
        public Observation(Key key,long version,long capturedAt,long sensorAt,Layout layout,Owner owner,String ownerToken,
                           Proximity proximity,Proof identity,Proof ownership,Proof fresh,Proof sensorHealthy,Proof enabled,
                           Proof capable,Proof connected,Proof foreground,Proof stationary,Proof priorityClear,
                           Proof interactionIdle,Proof manualReturn,Proof geometry,Proof safeArea,Proof touchMap,
                           Proof essentialControls,Proof audio) {
            this.key=nn(key);
            if(version<=0||capturedAt<0||sensorAt<0)throw new IllegalArgumentException("invalid observation version/time");
            this.version=version;this.capturedAt=capturedAt;this.sensorAt=sensorAt;this.layout=nn(layout);this.owner=nn(owner);
            this.ownerToken=ownerToken==null?null:token(ownerToken);this.proximity=nn(proximity);
            this.identity=nn(identity);this.ownership=nn(ownership);this.fresh=nn(fresh);this.sensorHealthy=nn(sensorHealthy);
            this.enabled=nn(enabled);this.capable=nn(capable);this.connected=nn(connected);this.foreground=nn(foreground);
            this.stationary=nn(stationary);this.priorityClear=nn(priorityClear);this.interactionIdle=nn(interactionIdle);
            this.manualReturn=nn(manualReturn);this.geometry=nn(geometry);this.safeArea=nn(safeArea);this.touchMap=nn(touchMap);
            this.essentialControls=nn(essentialControls);this.audio=nn(audio);
        }
        public boolean same(Observation o) {
            return o!=null&&key.equals(o.key)&&version==o.version&&capturedAt==o.capturedAt&&sensorAt==o.sensorAt
                &&layout==o.layout&&owner==o.owner&&Objects.equals(ownerToken,o.ownerToken)&&proximity==o.proximity
                &&identity==o.identity&&ownership==o.ownership&&fresh==o.fresh&&sensorHealthy==o.sensorHealthy
                &&enabled==o.enabled&&capable==o.capable&&connected==o.connected&&foreground==o.foreground
                &&stationary==o.stationary&&priorityClear==o.priorityClear&&interactionIdle==o.interactionIdle
                &&manualReturn==o.manualReturn&&geometry==o.geometry&&safeArea==o.safeArea&&touchMap==o.touchMap
                &&essentialControls==o.essentialControls&&audio==o.audio;
        }
        boolean authority(Key expected,long now,long maxAge) {
            return key.equals(expected)&&key.supported()&&yes(identity)&&yes(ownership)&&yes(fresh)
                &&within(now,capturedAt,maxAge)&&ownerToken!=null;
        }
        boolean sensor(long now,long maxAge) {
            return yes(sensorHealthy)&&proximity!=Proximity.UNKNOWN&&sensorAt<=capturedAt&&within(now,sensorAt,maxAge);
        }
        boolean rendition() {
            return yes(geometry)&&yes(safeArea)&&yes(touchMap)&&yes(essentialControls)&&yes(audio);
        }
        boolean usable(long now,long maxAge) {
            return yes(enabled)&&yes(capable)&&yes(connected)&&yes(foreground)&&yes(stationary)
                &&yes(priorityClear)&&yes(manualReturn)&&rendition()&&sensor(now,maxAge);
        }
    }

    /** Caller must serialize authorization and effects with the exact native owner; fixture only. */
    public static final class Order {
        public final Key key;
        public final long serial,expectedVersion;
        public final Kind kind;
        public final String expectedOwner;
        public final Layout from,to;
        private Order(Key k,long serial,Observation o,Kind kind){
            key=k;this.serial=serial;expectedVersion=o.version;this.kind=kind;expectedOwner=o.ownerToken;
            from=o.layout;to=kind==Kind.EXPAND?Layout.EXPANDED:Layout.NATIVE;
        }
        public boolean same(Order o){return o!=null&&key.equals(o.key)&&serial==o.serial&&expectedVersion==o.expectedVersion
            &&kind==o.kind&&expectedOwner.equals(o.expectedOwner)&&from==o.from&&to==o.to;}
    }
    public static final class Reply {
        public final Order order;
        public final Effect effect;
        public final String resultingOwner;
        public Reply(Order order,Effect effect,String owner){
            this.order=nn(order);this.effect=nn(effect);resultingOwner=owner==null?null:token(owner);
        }
    }
    public static final class Readback {
        public final Order order;
        public final Observation observation;
        public final Proof independent,afterEffect;
        public Readback(Order order,Observation observation,Proof independent,Proof afterEffect){
            this.order=nn(order);this.observation=nn(observation);this.independent=nn(independent);this.afterEffect=nn(afterEffect);
        }
    }

    private final Key key;
    private final long delay,observationAge,sensorAge,commandBudget,deferBudget;
    private State state=State.UNVERIFIED;
    private Reason reason=Reason.INITIAL;
    private long clock=-1,awaySince=-1,lastFarAt=-1,pendingSince=-1,deferredSince=-1,serial;
    private Observation last;
    private Order pending;
    private String factoryOwner,leaseOwner;
    private boolean returnNeeded,returnFault,blockedForSession;
    public FullscreenController(Key key,long delay,long observationAge,long sensorAge,long commandBudget,long deferBudget){
        this.key=nn(key);
        if(delay<=0||observationAge<=0||sensorAge<=0||commandBudget<=0||deferBudget<=0
            ||delay>60000||observationAge>60000||sensorAge>60000||commandBudget>60000||deferBudget>60000)
            throw new IllegalArgumentException("bounded positive fixture timing required");
        this.delay=delay;this.observationAge=observationAge;this.sensorAge=sensorAge;
        this.commandBudget=commandBudget;this.deferBudget=deferBudget;
    }
    public synchronized State state(){return state;}
    public synchronized Reason reason(){return reason;}
    public synchronized Order pending(){return pending;}
    private void state(State next,Reason why){state=next;reason=why;}
    private void resetDwell(){awaySince=-1;lastFarAt=-1;}
    private void lock(Reason why){resetDwell();state(State.LOCKED,why);}
    private boolean time(long now){
        if(now<0||now<clock){lock(Reason.CLOCK);return false;}
        clock=now;return true;
    }
    private boolean expired(long since,long budget,long now){return since>=0&&now-since>=budget;}
    private boolean nativeLayout(Observation o,long now){
        return o.authority(key,now,observationAge)&&o.owner==Owner.FACTORY&&o.layout==Layout.NATIVE
            &&o.rendition()&&(factoryOwner==null||factoryOwner.equals(o.ownerToken));
    }
    private boolean ownedExpansion(Observation o,long now){
        return o.authority(key,now,observationAge)&&o.owner==Owner.EXPERIMENT&&o.layout==Layout.EXPANDED
            &&leaseOwner!=null&&leaseOwner.equals(o.ownerToken);
    }
    private boolean canExpand(Observation o,long now){
        return !blockedForSession&&nativeLayout(o,now)&&o.usable(now,sensorAge)&&o.proximity==Proximity.FAR&&yes(o.interactionIdle);
    }
    /** Never issue an effect on an observation inconsistent with prior evidence. */
    private boolean accept(Observation o){
        if(o==null||!key.equals(o.key)) {
            if(pending!=null||leaseOwner!=null)lock(Reason.IDENTITY);
            else {resetDwell();state(State.UNVERIFIED,Reason.IDENTITY);}
            return false;
        }
        if(last!=null&&(o.version<last.version||o.capturedAt<last.capturedAt
            ||o.sensorAt<last.sensorAt||o.version==last.version&&!o.same(last))){
            lock(Reason.INCONSISTENT);return false;
        }
        last=o;return true;
    }
    private Order issue(Observation o,Kind kind,long now){
        if(serial==Long.MAX_VALUE){lock(Reason.INCONSISTENT);return null;}
        pending=new Order(key,++serial,o,kind);pendingSince=now;resetDwell();
        state(kind==Kind.EXPAND?State.EXPANSION_PENDING:State.RESTORE_PENDING,
              kind==Kind.EXPAND?Reason.EXPANSION_REQUEST:Reason.RESTORE_REQUEST);
        return pending;
    }
    private Order restoreIfSafe(Observation o,long now) {
        if(!ownedExpansion(o,now)){lock(Reason.IDENTITY);return null;}
        if(expired(deferredSince,deferBudget,now)){lock(Reason.TIMEOUT);return null;}
        // No layout mutation while a touch is captured, a native priority surface
        // is active/unknown, or the OEM safe transition mechanism is unavailable.
        // The separate, verified native return path is mandatory before expansion.
        if(!yes(o.interactionIdle)||!yes(o.priorityClear)||!yes(o.capable)||!yes(o.stationary)||!yes(o.manualReturn)){
            if(deferredSince<0)deferredSince=now;
            state(State.RETURN_DEFERRED,Reason.TOUCH_BUSY);return null;
        }
        deferredSince=-1;
        return issue(o,Kind.RESTORE,now);
    }
    /** Policy-only manual exit; actual independent native exit is not implemented. */
    public synchronized void requestNativeReturn(){
        blockedForSession=true;resetDwell();
        if(pending!=null||leaseOwner!=null)returnNeeded=true;
    }
    private boolean pendingOwner(Observation o,long now){
        if(!o.authority(key,now,observationAge))return false;
        if(o.owner==Owner.FACTORY&&o.layout==Layout.NATIVE)return factoryOwner.equals(o.ownerToken);
        if(o.owner!=Owner.EXPERIMENT||o.layout!=Layout.EXPANDED)return false;
        return pending.kind==Kind.EXPAND?!factoryOwner.equals(o.ownerToken):leaseOwner.equals(o.ownerToken);
    }
    private void evaluateReturn(Observation o,long now){
        if(!o.usable(now,sensorAge)){returnNeeded=true;returnFault=true;}
        if(o.proximity!=Proximity.FAR)returnNeeded=true;
    }
    /** Each call returns at most one new intent; there is never a native side effect here. */
    public synchronized Order update(Observation o,long now){
        if(state==State.LOCKED||!time(now)||!accept(o))return null;
        if(pending!=null){
            if(expired(pendingSince,commandBudget,now)){lock(Reason.TIMEOUT);return null;}
            if(!pendingOwner(o,now)){
                lock(Reason.IDENTITY);return null;
            }
            if(pending.kind==Kind.EXPAND){evaluateReturn(o,now);if(!yes(o.interactionIdle))returnNeeded=true;}
            return null;
        }
        if(leaseOwner!=null){
            if(!ownedExpansion(o,now)){lock(Reason.IDENTITY);return null;}
            evaluateReturn(o,now);
            if(returnNeeded)return restoreIfSafe(o,now);
            state(State.EXPANDED,Reason.EXPANSION_VERIFIED);return null;
        }
        if(!nativeLayout(o,now)){
            resetDwell();state(State.UNVERIFIED,Reason.ADMISSION_BLOCKED);return null;
        }
        if(factoryOwner==null)factoryOwner=o.ownerToken;
        if(!canExpand(o,now)){
            resetDwell();state(State.NATIVE,blockedForSession?Reason.REJECTED:Reason.ADMISSION_BLOCKED);return null;
        }
        // An uninterrupted FAR window is required. A gap beyond the configured
        // age budget cannot establish continuity even if the latest sample is FAR.
        if(lastFarAt<0||o.sensorAt-lastFarAt>sensorAge)awaySince=o.sensorAt;
        lastFarAt=o.sensorAt;
        if(!expired(awaySince,delay,o.sensorAt)){state(State.NATIVE,Reason.WAIT_AWAY);return null;}
        returnNeeded=false;returnFault=false;
        return issue(o,Kind.EXPAND,now);
    }
    /**
     * Arrival of an independently read-back result. Explicit NO_EFFECT is not
     * an automatic retry. Old session/serial replies cannot authorize anything.
     * Readback is also subjected to observation monotonicity and freshness.
     */
    public synchronized void complete(Reply reply,Readback readback,long now) {
        if(state==State.LOCKED||!time(now)||pending==null)return;
        if(reply!=null&&(!key.equals(reply.order.key)||reply.order.serial<pending.serial))return;
        if(expired(pendingSince,commandBudget,now)){lock(Reason.TIMEOUT);return;}
        Order expected=pending;
        if(reply==null||readback==null||!expected.same(reply.order)||!expected.same(readback.order)
            ||reply.effect==Effect.UNKNOWN||!yes(readback.independent)||!yes(readback.afterEffect)){
            lock(Reason.READBACK);return;
        }
        Observation o=readback.observation;
        if(o.version<=expected.expectedVersion||!accept(o)||!o.authority(key,now,observationAge)){
            lock(Reason.READBACK);return;
        }
        if(reply.effect==Effect.NO_EFFECT){
            if(reply.resultingOwner!=null||expected.kind!=Kind.EXPAND||!nativeLayout(o,now)
                ||!expected.expectedOwner.equals(o.ownerToken)){
                lock(Reason.READBACK);return;
            }
            pending=null;pendingSince=-1;blockedForSession=true;returnNeeded=false;
            state(State.NATIVE,Reason.REJECTED);return;
        }
        if(reply.resultingOwner==null||!reply.resultingOwner.equals(o.ownerToken)){
            lock(Reason.READBACK);return;
        }
        if(expected.kind==Kind.EXPAND){
            if(o.owner!=Owner.EXPERIMENT||o.layout!=Layout.EXPANDED||reply.resultingOwner.equals(factoryOwner)){
                lock(Reason.READBACK);return;
            }
            leaseOwner=o.ownerToken;pending=null;pendingSince=-1;
            evaluateReturn(o,now);if(!yes(o.interactionIdle))returnNeeded=true;
            state(returnNeeded?State.RETURN_DEFERRED:State.EXPANDED,returnNeeded?Reason.RETURN_NEEDED:Reason.EXPANSION_VERIFIED);
            if(returnNeeded)deferredSince=now;
            // Deliberately do not dispatch a second intent in completion.
        }else{
            if(!nativeLayout(o,now)||!factoryOwner.equals(o.ownerToken)){
                lock(Reason.READBACK);return;
            }
            leaseOwner=null;pending=null;pendingSince=-1;resetDwell();deferredSince=-1;returnNeeded=false;
            blockedForSession|=returnFault;returnFault=false;
            // A successful explicit restoration returns to native. Do not retain
            // pre-restoration dwell time; future expansion needs a new Far window.
            state(State.NATIVE,Reason.RESTORE_VERIFIED);
        }
    }
}
