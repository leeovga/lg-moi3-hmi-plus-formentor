package moi3.fullscreen.diagnostic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * One-shot, bounded, read-only observation. All lifecycle operations and native
 * reads are on the owner event thread. No layout, touch, receiver or vehicle
 * control operation. Context labels are operator observations, NOT source identity.
 */
public final class GlobalProximityProbe implements AutoCloseable {
    public enum State { IDLE, RUNNING, STOPPED, FAILED }
    public enum Context { UNKNOWN, HOME, CARPLAY_USB_REPORTED, CARPLAY_WIFI_REPORTED }
    public enum Value { UNKNOWN, NEAR, FAR }
    public enum Kind { START, CONTEXT_MARK, CALLBACK, STOP, FAILURE }
    public enum Reason { NONE, REQUESTED, TIME_LIMIT, EVENT_LIMIT, CLOCK, ATTACH, DETACH, CALLBACK_THREAD, WRONG_PROPERTY, READ, REENTRANT_CALLBACK }
    public interface Listener { void changed(int property); }
    public interface Source {
        void subscribe(Listener listener);
        void unsubscribe(Listener listener);
        boolean read(boolean defaultValue);
    }
    public static final class Event {
        public final long sequence, elapsedMillis;
        public final Kind kind;
        public final Context context;
        public final Value value;
        public final Reason reason;
        private Event(long sequence,long elapsedMillis,Kind kind,Context context,Value value,Reason reason) {
            this.sequence=sequence;this.elapsedMillis=elapsedMillis;this.kind=kind;
            this.context=context;this.value=value;this.reason=reason;
        }
    }
    private final Thread owner=Thread.currentThread();
    private final Source source;
    private final LongSupplier nanoClock;
    private final int property, maxEvents;
    private final long maxNanos;
    private final List<Event> events=new ArrayList<Event>();
    private final Listener listener=this::callback;
    private volatile boolean acceptsCallbacks;
    private volatile boolean wrongThread;
    private boolean attempted, detachAttempted, inCallback, reentrant;
    private State state=State.IDLE;
    private long start,last;
    private Context context=Context.UNKNOWN;
    private Reason endReason=Reason.NONE;
    private int ignoredWhileAttaching;

    public GlobalProximityProbe(Source source,int property,LongSupplier nanoClock,long durationMs,int maxEvents) {
        this.source=Objects.requireNonNull(source);this.nanoClock=Objects.requireNonNull(nanoClock);
        if(property<0||durationMs<1000||durationMs>120000||maxEvents<4||maxEvents>512)
            throw new IllegalArgumentException("probe bounds");
        this.property=property;this.maxNanos=durationMs*1000000L;this.maxEvents=maxEvents;
    }
    private void ownerOnly() {
        if(Thread.currentThread()!=owner)throw new IllegalStateException("event thread required");
    }
    public State state(){ownerOnly();return state;}
    public Reason endReason(){ownerOnly();return endReason;}
    public int ignoredWhileAttaching(){ownerOnly();return ignoredWhileAttaching;}
    public List<Event> events(){ownerOnly();return Collections.unmodifiableList(new ArrayList<Event>(events));}
    /** Redacted, bounded, in-memory trace. The host owns any later export. */
    public String traceTsv(){
        ownerOnly();
        StringBuilder out=new StringBuilder("seq\telapsed_ms\tkind\toperator_context\tvalue\treason\n");
        for(Event e:events)out.append(e.sequence).append('\t').append(e.elapsedMillis).append('\t')
            .append(e.kind).append('\t').append(e.context).append('\t').append(e.value)
            .append('\t').append(e.reason).append('\n');
        return out.toString();
    }
    public boolean vehicleTestAllowed(){return false;}
    private void record(Kind kind,Value value,Reason reason) {
        // Reserve a final row; terminal reasons remain visible even on saturation.
        if(events.size()<maxEvents)
            events.add(new Event(events.size()+1,last/1000000L,kind,context,value,reason));
    }
    public void start() {
        ownerOnly();
        if(state!=State.IDLE)throw new IllegalStateException("one-shot probe");
        try {start=nanoClock.getAsLong();}
        catch(RuntimeException|LinkageError failure){state=State.FAILED;endReason=Reason.CLOCK;record(Kind.FAILURE,Value.UNKNOWN,endReason);return;}
        state=State.RUNNING;record(Kind.START,Value.UNKNOWN,Reason.NONE);
        attempted=true;
        try {
            source.subscribe(listener);
            acceptsCallbacks=true;
        }catch(RuntimeException|LinkageError failure){finish(Reason.ATTACH,true);detach();}
    }
    private boolean check() {
        if(state!=State.RUNNING)return false;
        if(wrongThread){finish(Reason.CALLBACK_THREAD,true);return false;}
        long elapsed;
        try{elapsed=Math.subtractExact(nanoClock.getAsLong(),start);}
        catch(RuntimeException|LinkageError failure){finish(Reason.CLOCK,true);return false;}
        if(elapsed<last){finish(Reason.CLOCK,true);return false;}
        last=elapsed;
        if(last>=maxNanos){finish(Reason.TIME_LIMIT,false);return false;}
        if(events.size()>=maxEvents-1){finish(Reason.EVENT_LIMIT,false);return false;}
        return true;
    }
    public void tick(){ownerOnly();if(inCallback)return;check();detach();}
    public void mark(Context value) {
        ownerOnly();Objects.requireNonNull(value);
        if(inCallback)return;
        if(!check()){detach();return;}
        context=value;record(Kind.CONTEXT_MARK,Value.UNKNOWN,Reason.NONE);
    }
    private void callback(int changed) {
        // Never call a supplier API from an unexpected thread. Set a latch only
        // while this subscription is active; a stale callback cannot revive it.
        if(Thread.currentThread()!=owner) {
            if(acceptsCallbacks)wrongThread=true;
            return;
        }
        if(!acceptsCallbacks) {
            if(state==State.RUNNING&&!detachAttempted&&ignoredWhileAttaching<Integer.MAX_VALUE)ignoredWhileAttaching++;
            return;
        }
        if(inCallback){reentrant=true;return;}
        if(!check())return;
        if(changed!=property){finish(Reason.WRONG_PROPERTY,true);return;}
        Value value;
        inCallback=true;
        try {
            boolean a=source.read(false);
            boolean b=source.read(true);
            // Equal results are observation leads only, not hardware health
            // or atomic read proof. Conflicting defaults/races remain unknown.
            value=a==b?(a?Value.NEAR:Value.FAR):Value.UNKNOWN;
        }catch(RuntimeException|LinkageError failure){finish(Reason.READ,true);return;}
        finally {inCallback=false;}
        if(reentrant){finish(Reason.REENTRANT_CALLBACK,true);return;}
        if(check())record(Kind.CALLBACK,value,Reason.NONE);
    }
    private void finish(Reason reason,boolean failed) {
        if(state!=State.RUNNING)return;
        acceptsCallbacks=false;
        state=failed?State.FAILED:State.STOPPED;
        endReason=reason;
        record(state==State.FAILED?Kind.FAILURE:Kind.STOP,Value.UNKNOWN,endReason);
    }
    /** Detach only from owner lifecycle calls, NEVER from a supplier callback. */
    private void detach() {
        if(state==State.RUNNING||inCallback||!attempted||detachAttempted)return;
        detachAttempted=true;
        try {source.unsubscribe(listener);}
        catch(RuntimeException|LinkageError failure){
            state=State.FAILED;endReason=Reason.DETACH;
            if(!events.isEmpty())events.remove(events.size()-1);
            record(Kind.FAILURE,Value.UNKNOWN,endReason);
        }
    }
    @Override public void close(){
        ownerOnly();
        if(inCallback)return;
        if(state==State.RUNNING)finish(Reason.REQUESTED,false);
        else if(state==State.IDLE){state=State.STOPPED;endReason=Reason.REQUESTED;record(Kind.STOP,Value.UNKNOWN,endReason);}
        detach();
    }
}
