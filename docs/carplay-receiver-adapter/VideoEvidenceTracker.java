package moi3.performance.carplaycontract;

import java.util.Objects;
import static moi3.performance.carplaycontract.ReceiverContract.*;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/** Offline metadata boundary after parser validation, before manager projection.
 * A parser event is NOT a presentation event. A real backend still needs
 * a verified, current renderer readback correlated to the precise frame/lease.
 */
final class VideoEvidenceTracker {
    enum Event { CONFIG, FIRST_IDR, FRAME, SKIPPED_PRE_IDR, END, MALFORMED }
    private final Lease lease;
    private long generation,lastEvent,frame;
    private boolean configured,idr,invalid;
    VideoEvidenceTracker(Lease lease){this.lease=Objects.requireNonNull(lease);}
    boolean consume(Lease origin,long sequence,long gen,Event event){
        if(invalid)return false;
        if(!lease.equals(origin)||sequence<=lastEvent||gen<=0||event==null){
            invalid=true;return false;
        }
        lastEvent=sequence;
        if(event==Event.MALFORMED){invalid=true;return false;}
        if(event==Event.CONFIG){
            if(gen<=generation){invalid=true;return false;}
            generation=gen;configured=true;idr=false;frame=0;return true;
        }
        if(!configured||generation!=gen){invalid=true;return false;}
        if(event==Event.END){configured=false;idr=false;frame=0;return true;}
        if(event==Event.SKIPPED_PRE_IDR){
            if(idr){invalid=true;return false;}
            return true;
        }
        if(event==Event.FIRST_IDR){
            if(idr){invalid=true;return false;}
            idr=true;
        }else if(event!=Event.FRAME||!idr){invalid=true;return false;}
        frame=sequence;return true;
    }
    /** The caller must pass an independent renderer readback, not a save of
     * the parser output. Matching newest frame is deliberately conservative.
     * There is NO cached presentation or manufactured freshness.
     */
    Video evidence(Lease rendererLease,long rendererGeneration,long rendererFrame,Proof rendered,Proof fresh){
        if(invalid||!configured||!idr||frame<=0||!lease.equals(rendererLease)
            ||generation!=rendererGeneration||frame!=rendererFrame||rendered!=YES||fresh!=YES)return null;
        return new Video(lease,generation,frame,Codec.H264,WIDTH,HEIGHT,YES,YES,YES,YES);
    }
}
