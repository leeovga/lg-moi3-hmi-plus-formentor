package moi3.performance.carplaycontract;

import java.util.Objects;
import static moi3.performance.carplaycontract.SessionContract.*;

/** UI-side, synchronous offline reference. Never invokes a receiver directly. */
public final class MenuSessionBridge {
    public static final class View {
        public final Phase phase;
        public final Source source;
        public final Reason reason;
        public final Admission admission;
        public final boolean preference, confirmPending, requestPending, canStart, canStop, canChangePreference;
        private View(Phase phase,Source source,Reason reason,Admission admission,boolean pref,
                     boolean confirm,boolean pending,boolean start,boolean stop,boolean change) {
            this.phase=phase;this.source=source;this.reason=reason;this.admission=admission;
            preference=pref;confirmPending=confirm;requestPending=pending;canStart=start;
            canStop=stop;canChangePreference=change;
        }
    }
    private final Port port;
    private final String client;
    private Snapshot last, confirmation;
    private Request pending;
    private boolean preference, fresh, poisoned;
    private long serial;
    public MenuSessionBridge(Port port,String clientIncarnation) {
        this.port=Objects.requireNonNull(port);
        this.client=new RequestId(clientIncarnation,1).client; // identity validation only
    }
    private boolean risky() {
        return pending!=null||last!=null&&(active(last.phase)||last.phase==Phase.RESTORING||last.phase==Phase.RECOVERY_REQUIRED);
    }
    private void invalidate(boolean identityConflict) {
        confirmation=null;fresh=false;if(identityConflict)poisoned=true;
    }
    public synchronized View refresh() {
        if(poisoned)return view();
        Snapshot s;
        try{s=port.read();}catch(RuntimeException failure){invalidate(false);return view();}
        if(s==null||s.fresh!=Proof.YES){invalidate(false);return view();}
        if(last!=null){
            if(!last.incarnation.equals(s.incarnation)||s.revision<last.revision
                ||s.revision==last.revision&&!last.same(s)){
                invalidate(true);return view();
            }
            // Manager recovery latch must not disappear inside an incarnation.
            if(last.phase==Phase.RECOVERY_REQUIRED&&s.phase!=Phase.RECOVERY_REQUIRED){
                invalidate(true);return view();
            }
            // Never infer restored ownership from a state label or a prior
            // receipt. Require a later, positively correlated readback.
            if(last.binding!=null&&s.binding==null&&(
                s.recovered==null||!last.binding.equals(s.recovered.binding)
                ||s.recovered.revision<=last.revision
                ||s.phase!=Phase.IDLE&&s.phase!=Phase.ERROR)){
                invalidate(true);return view();
            }
            // A live/active session may not silently change its binding.
            if(last.binding!=null&&s.binding!=null&&!last.binding.equals(s.binding)){
                invalidate(true);return view();
            }
        }
        if(confirmation!=null&&!confirmation.same(s))confirmation=null;
        if(pending!=null&&s.disposition!=null&&pending.id.equals(s.disposition.id)){
            if(s.disposition.action!=pending.action||s.disposition.revision<=pending.expectedRevision){
                invalidate(true);return view();
            }
            pending=null;
        }
        last=s;fresh=true;
        return view();
    }
    public synchronized View view() {
        if(!fresh||poisoned||pending!=null){
            boolean uncertain=risky();
            return new View(uncertain?Phase.RECOVERY_REQUIRED:Phase.UNAVAILABLE,Source.UNKNOWN,
                pending!=null?Reason.RESPONSE_UNKNOWN:poisoned?Reason.IDENTITY_CHANGED:Reason.PORT_UNAVAILABLE,
                Admission.unknown(),preference,false,pending!=null,false,false,!uncertain&&!poisoned);
        }
        boolean change=!active(last.phase)&&last.phase!=Phase.RESTORING&&last.phase!=Phase.RECOVERY_REQUIRED;
        return new View(last.phase,last.source,last.reason,last.admission,preference,confirmation!=null,false,
            preference&&last.startAllowed(),last.stopAllowed(),change);
    }
    public synchronized boolean setPreference(boolean next) {
        refresh();if(!view().canChangePreference)return false;
        if(preference!=next){preference=next;confirmation=null;}
        return true;
    }
    public synchronized boolean askStart() {
        refresh();if(!view().canStart)return false;confirmation=last;return true;
    }
    public synchronized void cancelStart(){confirmation=null;}
    public synchronized boolean confirmStart() {
        Snapshot approved=confirmation;confirmation=null;refresh();
        if(approved==null||!view().canStart||!approved.same(last))return false;
        return send(Action.START);
    }
    public synchronized boolean requestStop() {
        Snapshot displayed=last;
        if(!view().canStop)return false;
        refresh();
        if(!view().canStop||!displayed.same(last))return false;
        confirmation=null;return send(Action.STOP);
    }
    /** true only means the UI attempted exactly one submission, not acceptance. */
    private boolean send(Action action) {
        if(pending!=null||serial==Long.MAX_VALUE)return false;
        pending=new Request(new RequestId(client,++serial),action,last);
        try{port.submit(pending);}catch(RuntimeException failure){invalidate(false);}
        refresh();
        return true;
    }
}
