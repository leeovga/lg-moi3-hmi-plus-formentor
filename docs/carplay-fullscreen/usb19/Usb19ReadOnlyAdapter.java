package moi3.fullscreen.fixture;

import static moi3.fullscreen.fixture.FullscreenController.*;
import java.util.Objects;

/**
 * Offline observation contract for the USB19 reference.
 * Inputs are synthetic; no supplier classes are loaded. The three identified
 * symbols are not native authorization. Configured dimensions are metadata,
 * not a measured surface, and generic Full Link is not proof of CarPlay.
 */
public final class Usb19ReadOnlyAdapter {
    public enum Link { CARPLAY, ANDROID_AUTO, OTHER, UNKNOWN }
    public enum SensorSource { CONFIRMED_SAMPLE, DEFAULT_VALUE, UNKNOWN }
    public enum CanvasSource { SKIN_PROPERTY, FALLBACK_DEFAULT, UNKNOWN }
    public static final class Sample {
        public final long sequence, capturedAt, sensorAt;
        public final Proof fullLink, carPlayIdentity, sensorHealthy;
        public final Link link;
        public final SensorSource sensorSource;
        public final Boolean rawProximity;
        public final CanvasSource canvasSource;
        public final Integer width, height;
        public Sample(long sequence,long capturedAt,long sensorAt,Proof fullLink,Link link,
                      Proof carPlayIdentity,SensorSource sensorSource,Proof sensorHealthy,Boolean rawProximity,
                      CanvasSource canvasSource,Integer width,Integer height){
            if(sequence<1||capturedAt<0)throw new IllegalArgumentException("bad observation identity");
            this.sequence=sequence;this.capturedAt=capturedAt;this.sensorAt=sensorAt;
            this.fullLink=Objects.requireNonNull(fullLink);this.link=Objects.requireNonNull(link);
            this.carPlayIdentity=Objects.requireNonNull(carPlayIdentity);
            this.sensorSource=Objects.requireNonNull(sensorSource);this.sensorHealthy=Objects.requireNonNull(sensorHealthy);
            this.rawProximity=rawProximity;this.canvasSource=Objects.requireNonNull(canvasSource);
            this.width=width;this.height=height;
        }
    }
    public static final class Reading {
        public final Proximity proximity;
        public final Proof sensorHealthy,carPlayActive;
        public final CanvasSource canvasSource;
        public final Integer configuredWidth,configuredHeight;
        private Reading(Proximity p,Proof health,Proof cp,CanvasSource source,Integer w,Integer h){
            proximity=p;sensorHealthy=health;carPlayActive=cp;canvasSource=source;configuredWidth=w;configuredHeight=h;
        }
        // Deliberately never derived from any input to this read-only adapter.
        public Proof nativeResizeCapability(){return Proof.UNKNOWN;}
        public Proof measuredGeometry(){return Proof.UNKNOWN;}
        public Proof independentNativeReturn(){return Proof.UNKNOWN;}
        public boolean vehicleTestAllowed(){return false;}
    }
    private final long observationAge,sensorAge;
    public Usb19ReadOnlyAdapter(long observationAge,long sensorAge){
        if(observationAge<=0||observationAge>60000||sensorAge<=0||sensorAge>60000)
            throw new IllegalArgumentException("invalid age budget");
        this.observationAge=observationAge;this.sensorAge=sensorAge;
    }
    private static boolean fresh(long now,long timestamp,long age){
        return timestamp>=0&&now>=timestamp&&now-timestamp<=age;
    }
    private static boolean dimension(Integer x){return x!=null&&x>0&&x<=16384;}
    public Reading describe(Sample s,long now){
        Objects.requireNonNull(s);
        boolean observed=fresh(now,s.capturedAt,observationAge);
        Proof cp=Proof.UNKNOWN;
        if(observed){
            if(s.fullLink==Proof.NO||s.carPlayIdentity==Proof.NO||s.link==Link.ANDROID_AUTO||s.link==Link.OTHER)cp=Proof.NO;
            else if(s.fullLink==Proof.YES&&s.link==Link.CARPLAY&&s.carPlayIdentity==Proof.YES)cp=Proof.YES;
        }
        boolean knownSensor=observed&&s.sensorSource==SensorSource.CONFIRMED_SAMPLE&&s.sensorHealthy==Proof.YES
            &&s.rawProximity!=null&&s.sensorAt<=s.capturedAt&&fresh(now,s.sensorAt,sensorAge);
        Proximity p=knownSensor?(s.rawProximity?Proximity.NEAR:Proximity.FAR):Proximity.UNKNOWN;
        boolean config=observed&&s.canvasSource!=CanvasSource.UNKNOWN&&dimension(s.width)&&dimension(s.height);
        return new Reading(p,knownSensor?Proof.YES:Proof.UNKNOWN,cp,config?s.canvasSource:CanvasSource.UNKNOWN,
                           config?s.width:null,config?s.height:null);
    }

    /**
     * Converts a local fixture observation into the previous policy's input.
     * Never asserts actual owner, foreground, geometry, controls or authorization.
     * Even a plausible and fresh sample cannot start a real layout operation.
     */
    public Observation policyInput(Key key,Sample s,long now){
        Reading r=describe(s,now);
        long observationTime=s.capturedAt;
        long sensorTime=Math.max(0,Math.min(s.sensorAt,observationTime));
        return new Observation(key,s.sequence,observationTime,sensorTime,Layout.UNKNOWN,Owner.UNKNOWN,null,
            r.proximity,Proof.UNKNOWN,Proof.UNKNOWN,fresh(now,observationTime,observationAge)?Proof.YES:Proof.UNKNOWN,
            r.sensorHealthy,Proof.NO,r.nativeResizeCapability(),r.carPlayActive,Proof.UNKNOWN,
            Proof.UNKNOWN,Proof.UNKNOWN,Proof.UNKNOWN,r.independentNativeReturn(),r.measuredGeometry(),
            Proof.UNKNOWN,Proof.UNKNOWN,Proof.UNKNOWN,Proof.UNKNOWN);
    }
}
