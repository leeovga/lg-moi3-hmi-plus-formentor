package moi3.performance.carplaycontract;

import java.io.IOException;
import java.util.Objects;
import static moi3.performance.carplaycontract.SessionContract.*;
import static moi3.performance.carplaycontract.RecoveryJournal.*;
import moi3.performance.carplaycontract.RecoveryJournal.Record;
import static moi3.performance.carplaycontract.SessionContract.Proof.*;

/**
 * Single-worker offline gate before the existing manager port.
 * Journals intention before dispatch. Not a manager or native adapter.
 */
final class DurableSessionGate {
    private final Port backend;
    private final Store store;
    private Record record;
    private Snapshot last;
    private boolean restartedDirty,failed;
    DurableSessionGate(Port backend,Store store) {
        this.backend=Objects.requireNonNull(backend);
        this.store=Objects.requireNonNull(store);
        try{record=Objects.requireNonNull(store.load());restartedDirty=record.dirty();}
        catch(IOException|RuntimeException unavailable){failed=true;}
    }
    boolean recoveryRisk(){return failed||record==null||record.dirty();}
    boolean latched(){return failed||record==null||record.locked||restartedDirty;}
    private boolean write(Record next){
        if(failed)return false;
        try{
            if(!next.equals(record)){store.save(record,next);record=next;}
            else if(!store.load().equals(record))throw new IOException("marker changed");
            return true;
        }catch(IOException|RuntimeException failure){failed=true;return false;}
    }
    void failClosed(){latch();}
    private void latch(){
        if(record!=null&&!record.locked)write(record.lock());
        failed=true; // no more dispatch in this worker, even if persistence failed
    }
    private boolean nativeClear(Snapshot s){
        return (s.phase==Phase.IDLE||s.phase==Phase.ERROR)&&s.source==Source.NATIVE&&s.binding==null
            &&s.ownLease==NO&&s.admission.nativeUnowned==YES&&s.admission.receiptClear==YES;
    }
    private boolean recovered(Snapshot s){
        return nativeClear(s)&&s.recovered!=null&&record.bindingMatches(s.recovered.binding)
            &&s.recovered.revision>record.floor;
    }
    private boolean sameOwned(Snapshot s){
        return record.bindingMatches(s.binding)&&(active(s.phase)||s.phase==Phase.RESTORING);
    }
    private boolean ownCleared(){
        if(!write(Record.clean()))return false;
        restartedDirty=false;return true;
    }
    /** Only the worker calls read/submit; stale evidence never creates authority. */
    Snapshot observe(){
        if(failed||record==null||record.locked)return null;
        try{
            if(!record.equals(store.load())){failed=true;return null;}
        }catch(IOException|RuntimeException failure){failed=true;return null;}
        Snapshot s;
        try{s=backend.read();}catch(RuntimeException transport){return null;}
        if(s==null||s.fresh!=YES)return null;
        if(last!=null&&(!last.incarnation.equals(s.incarnation)||s.revision<last.revision
            ||s.revision==last.revision&&!last.same(s))){latch();return null;}
        if(record.mode!=Mode.CLEAN&&(!record.epoch.equals(s.incarnation)||s.revision<record.floor)){
            latch();return null;
        }
        last=s;
        if(s.phase==Phase.RECOVERY_REQUIRED){latch();return null;}
        switch(record.mode){
            case CLEAN:
                // No prior ownership marker: never adopt an unexplained active session.
                if(s.binding!=null||active(s.phase)||s.phase==Phase.RESTORING){latch();return null;}
                break;
            case START_PENDING:
                if(!record.ackMatches(s)){write(record.at(s.revision));return null;}
                if(s.disposition.outcome==Outcome.REJECTED){
                    if(!nativeClear(s)){write(record.at(s.revision));return null;}
                    if(!ownCleared())return null;
                }else{
                    // V2 ACK explicitly names the accepted binding. Later
                    // READY/LIVE or an already restored session can be
                    // reconciled only with that exact identity and transport.
                    Binding accepted=s.disposition.binding;
                    if(accepted==null){latch();return null;}
                    if(accepted.equals(s.binding)&&(active(s.phase)||s.phase==Phase.RESTORING)){
                        if(!write(Record.bound(accepted,s.revision)))return null;
                    }else if(nativeClear(s)&&s.recovered!=null&&accepted.equals(s.recovered.binding)
                        &&s.recovered.revision>s.disposition.revision&&s.recovered.revision>record.floor){
                        if(!ownCleared())return null;
                    }else {latch();return null;}
                }
                break;
            case BOUND:
                if(recovered(s)){if(!ownCleared())return null;}
                else if(sameOwned(s)){
                    if(s.disposition==null||!record.bindingMatches(s.disposition.binding)){latch();return null;}
                    if(!write(record.at(s.revision)))return null;
                }
                else {latch();return null;}
                break;
            case STOP_PENDING:
                if(!record.ackMatches(s)){
                    write(record.at(s.revision));
                    return null;
                }
                if(!record.bindingMatches(s.disposition.binding)){latch();return null;}
                if(recovered(s)&&s.recovered.revision>s.disposition.revision){if(!ownCleared())return null;}
                else if(s.disposition.outcome==Outcome.REJECTED&&sameOwned(s)&&active(s.phase)&&s.ownLease==YES){
                    // Explicit no-effect rejection still retains the lease.
                    if(!write(Record.bound(s.binding,s.revision)))return null;
                }else if(sameOwned(s)&&s.phase==Phase.RESTORING){
                    if(!write(record.at(s.revision)))return null;
                }else if(sameOwned(s)){write(record.at(s.revision));return null;}
                else {latch();return null;}
                break;
            default:throw new AssertionError(record.mode);
        }
        return restartedDirty?null:s;
    }
    /**
     * true means a single attempt at backend submission was made.
     * A false result or exception is not a manager disposition. Never resend.
     */
    boolean dispatch(Request request){
        if(latched())return false;
        Snapshot s=observe();
        if(s==null||!request.matches(s))return false;
        Record next;
        try{
            if(request.action==Action.START&&record.mode==Mode.CLEAN)next=Record.start(request);
            else if(request.action==Action.STOP&&record.mode==Mode.BOUND&&record.bindingMatches(request.binding))
                next=Record.stop(request);
            else return false;
        }catch(IllegalArgumentException unsupportedIdentity){return false;}
        if(!write(next))return false;
        try{backend.submit(request);}catch(RuntimeException unknownDelivery){/* marker stays dirty */}
        return true;
    }
}
