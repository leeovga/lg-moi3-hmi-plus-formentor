package moi3.performance.carplaycontract;

import java.util.Objects;
import static moi3.performance.carplaycontract.ReceiverContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/** Offline evidence vocabulary, NOT a native sensor, API, or cockpit layout assertion. */
public final class GuidanceProtection {
    private GuidanceProtection(){}
    public enum Stage { BASELINE, ACTIVE, RESTORED }
    public enum Navigation { ACTIVE_ROUTE, NO_ROUTE, UNKNOWN }
    public static final class Evidence {
        public final Stage stage;
        public final Environment environment;
        public final Lease lease;
        public final long version,restoreSerial;
        public final Navigation navigation;
        public final Proof fresh,independent,providerIntact,instrumentsIntact,warningsIntact,unobscured,
            arrow,distance,currentManeuver,noStaleGuidance;
        public Evidence(Stage stage,Environment environment,Lease lease,long version,long restoreSerial,
                        Navigation navigation,Proof fresh,Proof independent,Proof providerIntact,
                        Proof instrumentsIntact,Proof warningsIntact,Proof unobscured,Proof arrow,Proof distance,
                        Proof currentManeuver,Proof noStaleGuidance){
            this.stage=Objects.requireNonNull(stage);this.environment=Objects.requireNonNull(environment);this.lease=lease;
            this.version=version;this.restoreSerial=restoreSerial;this.navigation=Objects.requireNonNull(navigation);
            this.fresh=Objects.requireNonNull(fresh);this.independent=Objects.requireNonNull(independent);
            this.providerIntact=Objects.requireNonNull(providerIntact);this.instrumentsIntact=Objects.requireNonNull(instrumentsIntact);
            this.warningsIntact=Objects.requireNonNull(warningsIntact);this.unobscured=Objects.requireNonNull(unobscured);
            this.arrow=Objects.requireNonNull(arrow);this.distance=Objects.requireNonNull(distance);
            this.currentManeuver=Objects.requireNonNull(currentManeuver);this.noStaleGuidance=Objects.requireNonNull(noStaleGuidance);
        }
        public boolean valid(Stage expected,Environment e,Lease l,long v,long serial){
            if(stage!=expected||e==null||!environment.equals(e)||!e.supported()||!Objects.equals(lease,l)
                ||version<=0||version!=v||restoreSerial!=serial
                ||(stage==Stage.BASELINE?lease!=null:lease==null||!environment.equals(lease.key.environment))
                ||(stage==Stage.RESTORED?serial<=0:serial!=0)
                ||fresh!=YES||independent!=YES||providerIntact!=YES||instrumentsIntact!=YES||warningsIntact!=YES
                ||unobscured!=YES||noStaleGuidance!=YES)return false;
            if(navigation==Navigation.ACTIVE_ROUTE)return arrow==YES&&distance==YES&&currentManeuver==YES;
            if(navigation==Navigation.NO_ROUTE)return arrow==NO&&distance==NO;
            return false;
        }
        public boolean sameContext(Evidence o){
            return o!=null&&stage==o.stage&&environment.equals(o.environment)&&Objects.equals(lease,o.lease)
                &&restoreSerial==o.restoreSerial&&navigation==o.navigation&&fresh==o.fresh&&independent==o.independent
                &&providerIntact==o.providerIntact&&instrumentsIntact==o.instrumentsIntact&&warningsIntact==o.warningsIntact
                &&unobscured==o.unobscured&&arrow==o.arrow&&distance==o.distance&&currentManeuver==o.currentManeuver
                &&noStaleGuidance==o.noStaleGuidance;
        }
        @Override public boolean equals(Object o){return o instanceof Evidence&&version==((Evidence)o).version&&sameContext((Evidence)o);}
        @Override public int hashCode(){return Objects.hash(stage,environment,lease,version,restoreSerial,navigation,fresh,
            independent,providerIntact,instrumentsIntact,warningsIntact,unobscured,arrow,distance,currentManeuver,noStaleGuidance);}
    }
    static boolean sameContext(Evidence a,Evidence b){return a==null?b==null:a.sameContext(b);}
    static boolean baseline(Preflight p){return p.guidance!=null&&p.guidance.valid(Stage.BASELINE,p.environment,null,p.version,0);}
    static boolean active(Observation o){return o.guidance!=null&&o.guidance.valid(Stage.ACTIVE,o.environment,o.lease,o.version,0);}
    static boolean restored(Readback r){return r.guidance!=null&&r.guidance.valid(Stage.RESTORED,r.environment,r.restore.lease,r.version,r.restore.serial);}
}
