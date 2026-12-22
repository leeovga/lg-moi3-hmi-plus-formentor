package moi3.fullscreen.diagnostic;

import de.vw.mib.datapool.GlobalAslDatapool;
import de.vw.mib.datapool.ModelDatapoolObserver;
import de.vw.mib.hmi.internal.CommonHmiServices;
import static generated.de.vw.mib.asl.internal.system.ASLSystemPropertyManager.APPROXIMATED;

/**
 * Source-level bridge using the exact typed API found in public HMI+ and USB19.
 * A verified, long-lived host has to supply the service on its HMI event thread.
 * Not a module entry point. No service lookup, reflection, auto-start, or writes.
 */
public final class Moi3ProximitySource implements GlobalProximityProbe.Source {
    private final GlobalAslDatapool pool;
    private final Thread owner=Thread.currentThread();
    private ModelDatapoolObserver observer;
    private GlobalProximityProbe.Listener bound;
    private boolean attempted,closed;
    public Moi3ProximitySource(CommonHmiServices common) {
        if(APPROXIMATED!=1647)throw new IllegalArgumentException("unexpected reference property");
        if(common==null)throw new IllegalArgumentException("missing service");
        pool=common.getGlobalAslDatapool();
        if(pool==null)throw new IllegalStateException("datapool unavailable");
    }
    private void ownerOnly(){if(Thread.currentThread()!=owner)throw new IllegalStateException("event thread required");}
    @Override public void subscribe(GlobalProximityProbe.Listener listener) {
        ownerOnly();
        if(listener==null||attempted||closed)throw new IllegalStateException("invalid subscription");
        attempted=true;bound=listener;observer=id->listener.changed(id);
        // Keep the exact observer even if registration raises after attaching.
        pool.registerObserver(APPROXIMATED,observer,false);
    }
    @Override public void unsubscribe(GlobalProximityProbe.Listener listener) {
        ownerOnly();
        if(!attempted||closed||listener!=bound)throw new IllegalStateException("invalid unsubscribe");
        closed=true;pool.unregisterObserver(APPROXIMATED,observer);
    }
    @Override public boolean read(boolean defaultValue) {
        ownerOnly();
        if(!attempted||closed)throw new IllegalStateException("inactive source");
        return pool.getBoolean(APPROXIMATED,defaultValue);
    }
}
