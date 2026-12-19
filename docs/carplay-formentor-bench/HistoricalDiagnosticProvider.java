package moi3.performance.carplaycontract;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import static moi3.performance.carplaycontract.ReceiverContract.*;

/**
 * Offline normalized diagnostic timeline from explicitly supplied copies.
 * This is not a native poller. Capture epoch/tick/sequence are caller fixture
 * metadata, not trusted boot, process, or session identity. No hint enters a
 * V2 admission, lease, presentation, or restoration receipt.
 */
final class HistoricalDiagnosticProvider implements Backend {
    enum ReviewState { EMPTY, RECORDED, DUPLICATE, REVIEW_STOP }
    static final class Hint {
        private static final Set<String> STATUS=new HashSet<>(Arrays.asList(
            "idle","checking","starting","ready","live","restoring","error","rebootRequired","unavailable","MISSING","INVALID"));
        private static final Set<String> GUARD=new HashSet<>(Arrays.asList("waiting_stream","live","live_idle","OTHER","MISSING","INVALID"));
        private static final Set<String> ROUTE=new HashSet<>(Arrays.asList("0","1","MISSING","INVALID"));
        final String status,guard,route,classification;
        private Hint(String s,String g,String r,String c){status=s;guard=g;route=r;classification=c;}
        private static boolean live(String value){return "live".equals(value)||"live_idle".equals(value);}
        static String classify(String s,String g,String r){
            if("INVALID".equals(s)||"INVALID".equals(g)||"INVALID".equals(r)||Arrays.asList("error","rebootRequired","restoring").contains(s))
                return "REVIEW_STOP";
            if("MISSING".equals(s))return "NO_STATUS";
            if("live".equals(s)){
                if(live(g)&&"1".equals(r))return "CORROBORATED_LABEL_ONLY";
                if("waiting_stream".equals(g)||"0".equals(r))return "CONFLICTING_LABELS";
                return "UNCONFIRMED_LIVE_LABEL";
            }
            if("ready".equals(s)&&"waiting_stream".equals(g)&&!"1".equals(r))return "CORROBORATED_LABEL_ONLY";
            if(Arrays.asList("idle","checking","ready","unavailable").contains(s)&&(live(g)||"1".equals(r)))return "CONFLICTING_LABELS";
            return "STATUS_LABEL_ONLY";
        }
        static Hint parse(String line){
            if(line==null||line.length()>160)throw new IllegalArgumentException("invalid review line");
            String[] split=line.split("\\|",-1);
            if(split.length!=5||!"HMI_HINT_V1".equals(split[0])||!STATUS.contains(split[1])||
                !GUARD.contains(split[2])||!ROUTE.contains(split[3])||
                ("INVALID".equals(split[2])!="INVALID".equals(split[3]))||
                !classify(split[1],split[2],split[3]).equals(split[4]))
                throw new IllegalArgumentException("unverified review line");
            return new Hint(split[1],split[2],split[3],split[4]);
        }
        boolean stop(){return "REVIEW_STOP".equals(classification)||"CONFLICTING_LABELS".equals(classification);}
    }
    private final Native1989Compatibility.BlockedBackend blocked=new Native1989Compatibility.BlockedBackend();
    private ReviewState state=ReviewState.EMPTY;
    private String epoch,lastLine;
    private long sequence,tick;
    private Hint lastHint;
    private ReviewState stop(){state=ReviewState.REVIEW_STOP;return state;}
    synchronized ReviewState accept(String reviewEpoch,long seq,long captureTick,String reviewLine){
        if(state==ReviewState.REVIEW_STOP)return state;
        if(reviewEpoch==null||!reviewEpoch.matches("[A-Za-z0-9._-]{1,96}")||seq<=0||captureTick<0)return stop();
        final Hint hint;
        try{hint=Hint.parse(reviewLine);}catch(IllegalArgumentException ex){return stop();}
        if(epoch!=null){
            if(!epoch.equals(reviewEpoch)||seq<sequence||captureTick<tick)return stop();
            if(seq==sequence){
                if(captureTick!=tick||!reviewLine.equals(lastLine))return stop();
                state=ReviewState.DUPLICATE;return state;
            }
            if(sequence==Long.MAX_VALUE||seq!=sequence+1)return stop();
        }else if(seq!=1)return stop();
        epoch=reviewEpoch;sequence=seq;tick=captureTick;lastLine=reviewLine;lastHint=hint;
        state=hint.stop()?ReviewState.REVIEW_STOP:ReviewState.RECORDED;
        return state;
    }
    synchronized ReviewState reviewState(){return state;}
    synchronized Hint lastHint(){return state==ReviewState.REVIEW_STOP?null:lastHint;}
    // No dispatch delegate. Diagnostic text can never influence the native
    // unavailable preflight, or create a recovery/observation proof.
    @Override public Preflight preflight(){return blocked.preflight();}
    @Override public Reply apply(Order order){return blocked.apply(order);}
    @Override public Observation observe(Lease expected){return blocked.observe(expected);}
    @Override public Readback readback(Order expected){return blocked.readback(expected);}
}
