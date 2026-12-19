package moi3.performance.carplaycontract;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import static java.nio.file.StandardOpenOption.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static moi3.performance.carplaycontract.SessionContract.*;

/**
 * Offline recovery marker. Use only a dedicated test directory; this format
 * is not a native receipt, authentication scheme or firmware path.
 */
public final class RecoveryJournal implements AutoCloseable {
    private static final String MAGIC="CPRECOVERY-2";
    private static final int LIMIT=2048;
    public enum Mode { CLEAN, START_PENDING, BOUND, STOP_PENDING }
    public static final class Record {
        public final Mode mode;
        public final boolean locked;
        public final String epoch,client,session;
        public final Transport transport;
        public final long sequence,expectedRevision,floor;
        private Record(Mode mode,boolean locked,String epoch,String client,long sequence,long expectedRevision,String session,Transport transport,long floor) {
            this.mode=Objects.requireNonNull(mode);this.locked=locked;
            this.epoch=epoch;this.client=client;this.sequence=sequence;this.expectedRevision=expectedRevision;this.session=session;this.transport=Objects.requireNonNull(transport);this.floor=floor;
            if((mode==Mode.CLEAN||mode==Mode.START_PENDING)!=(transport==Transport.UNKNOWN))throw new IllegalArgumentException("invalid marker transport");
            if(floor<0||expectedRevision<0)throw new IllegalArgumentException("negative revision");
            if(mode==Mode.CLEAN){
                if(!"-".equals(epoch)||!"-".equals(client)||!"-".equals(session)||sequence!=0||expectedRevision!=0||floor!=0)
                    throw new IllegalArgumentException("invalid clean marker");
            }else{
                token(epoch);
                if(mode==Mode.BOUND){
                    token(session);
                    if(!"-".equals(client)||sequence!=0||expectedRevision!=0)throw new IllegalArgumentException("invalid owned marker");
                }else{
                    token(client);
                    if(sequence<=0||floor<expectedRevision)throw new IllegalArgumentException("invalid pending marker");
                    if(mode==Mode.START_PENDING){if(!"-".equals(session))throw new IllegalArgumentException("unexpected binding");}
                    else token(session);
                }
            }
        }
        private static void token(String s){
            if(s==null||s.equals("-")||!s.matches("[A-Za-z0-9._-]{1,128}"))
                throw new IllegalArgumentException("unsupported opaque token");
        }
        public static Record clean(){return new Record(Mode.CLEAN,false,"-","-",0,0,"-",Transport.UNKNOWN,0);}
        public boolean dirty(){return mode!=Mode.CLEAN||locked;}
        public static Record start(Request r){
            if(r.action!=Action.START||r.binding!=null)throw new IllegalArgumentException("not start");
            return new Record(Mode.START_PENDING,false,r.expectedIncarnation,r.id.client,r.id.sequence,r.expectedRevision,"-",Transport.UNKNOWN,r.expectedRevision);
        }
        public static Record bound(Binding b,long rev){return new Record(Mode.BOUND,false,b.incarnation,"-",0,0,b.session,b.transport,rev);}
        public static Record stop(Request r){
            if(r.action!=Action.STOP||r.binding==null||!r.expectedIncarnation.equals(r.binding.incarnation))
                throw new IllegalArgumentException("not bound stop");
            return new Record(Mode.STOP_PENDING,false,r.expectedIncarnation,r.id.client,r.id.sequence,r.expectedRevision,r.binding.session,r.binding.transport,r.expectedRevision);
        }
        public boolean bindingMatches(Binding b){return b!=null&&epoch.equals(b.incarnation)&&session.equals(b.session)&&transport==b.transport;}
        public boolean ackMatches(Snapshot s){
            if(mode!=Mode.START_PENDING&&mode!=Mode.STOP_PENDING)return false;
            Disposition d=s.disposition;
            return d!=null&&epoch.equals(s.incarnation)&&client.equals(d.id.client)&&sequence==d.id.sequence
                &&d.action==(mode==Mode.START_PENDING?Action.START:Action.STOP)&&d.revision>expectedRevision&&d.revision<=s.revision;
        }
        public Record at(long rev){
            if(mode==Mode.CLEAN||rev<floor)throw new IllegalArgumentException("invalid floor update");
            return rev==floor?this:new Record(mode,locked,epoch,client,sequence,expectedRevision,session,transport,rev);
        }
        public Record lock(){return locked?this:new Record(mode,true,epoch,client,sequence,expectedRevision,session,transport,floor);}
        private String payload(){
            return MAGIC+"\n"+mode.name()+"\n"+(locked?"1":"0")+"\n"+epoch+"\n"+client+"\n"+sequence+"\n"
                +expectedRevision+"\n"+session+"\n"+transport.name()+"\n"+floor+"\n";
        }
        @Override public boolean equals(Object other){return other instanceof Record&&payload().equals(((Record)other).payload());}
        @Override public int hashCode(){return payload().hashCode();}
    }
    /** Storage boundary used for deterministic write-failure tests. */
    public interface Store {
        Record load() throws IOException;
        void save(Record expected,Record replacement) throws IOException;
    }
    private final Path directory,file;
    private final FileChannel lockChannel;
    private final FileLock lock;
    private boolean closed;
    private RecoveryJournal(Path directory) throws IOException {
        this.directory=directory.toAbsolutePath().normalize();
        if(!Files.isDirectory(this.directory,NOFOLLOW_LINKS)||Files.isSymbolicLink(this.directory))
            throw new IOException("invalid dedicated journal directory");
        file=this.directory.resolve("recovery.marker");
        Path lockFile=this.directory.resolve("recovery.lock");
        FileChannel channel=FileChannel.open(lockFile,CREATE,WRITE,NOFOLLOW_LINKS);
        FileLock acquired=null;
        try{
            if(!Files.isRegularFile(lockFile,NOFOLLOW_LINKS))throw new IOException("invalid lock file");
            acquired=channel.tryLock();
            if(acquired==null)throw new IOException("journal already owned");
        }catch(IOException|RuntimeException failure){
            channel.close();throw new IOException("cannot acquire journal ownership",failure);
        }
        lockChannel=channel;lock=acquired;
    }
    /** No implicit initialization; missing/corrupt markers are failures. */
    public static RecoveryJournal open(Path directory)throws IOException{
        RecoveryJournal journal=new RecoveryJournal(directory);
        try{journal.load();return journal;}catch(IOException|RuntimeException failure){journal.close();throw failure;}
    }
    /** Explicit clean bootstrap only for a newly allocated synthetic fixture. */
    public static RecoveryJournal createFixture(Path directory)throws IOException{
        RecoveryJournal journal=new RecoveryJournal(directory);
        try{
            if(Files.exists(journal.file,NOFOLLOW_LINKS))throw new IOException("marker already exists");
            journal.replace(Record.clean());
            return journal;
        }catch(IOException|RuntimeException failure){journal.close();throw failure;}
    }
    public Store store(){return new Store(){
        public Record load()throws IOException{return RecoveryJournal.this.load();}
        public void save(Record expected,Record replacement)throws IOException{RecoveryJournal.this.save(expected,replacement);}
    };}
    private void checkOpen()throws IOException{if(closed||!lock.isValid())throw new IOException("journal not owned");}
    public synchronized Record load()throws IOException{
        checkOpen();
        if(!Files.isRegularFile(file,NOFOLLOW_LINKS)||Files.isSymbolicLink(file))throw new IOException("marker missing or unsupported");
        ByteBuffer data=ByteBuffer.allocate(LIMIT+1);
        try(FileChannel channel=FileChannel.open(file,READ,NOFOLLOW_LINKS)){
            if(channel.size()>LIMIT)throw new IOException("marker too large");
            while(data.hasRemaining()&&channel.read(data)>0){}
        }
        if(data.position()>LIMIT)throw new IOException("marker too large");
        data.flip();byte[] raw=new byte[data.remaining()];data.get(raw);
        return decode(raw);
    }
    public synchronized void save(Record expected,Record replacement)throws IOException{
        checkOpen();
        if(!load().equals(expected))throw new IOException("marker changed outside owner");
        replace(Objects.requireNonNull(replacement));
    }
    private void replace(Record value)throws IOException{
        byte[] encoded=encode(value);
        Path temp=Files.createTempFile(directory,".recovery-", ".tmp");
        try{
            try(FileChannel out=FileChannel.open(temp,WRITE,TRUNCATE_EXISTING,NOFOLLOW_LINKS)){
                ByteBuffer buffer=ByteBuffer.wrap(encoded);
                while(buffer.hasRemaining())out.write(buffer);
                out.force(true);
            }
            // No fallback to a non-atomic move. Failure is fail closed.
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            try(FileChannel parent=FileChannel.open(directory,READ)){parent.force(true);}
        }finally{Files.deleteIfExists(temp);}
    }
    private static byte[] encode(Record value){
        String text=value.payload();
        return (text+digest(text)+"\n").getBytes(StandardCharsets.US_ASCII);
    }
    private static String digest(String text){
        try{
            byte[] sum=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.US_ASCII));
            StringBuilder hex=new StringBuilder();for(byte b:sum)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            return hex.toString();
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static Record decode(byte[] raw)throws IOException{
        try{
            for(byte b:raw)if(b<0||b!=10&&(b<32||b>126))throw new IllegalArgumentException("invalid bytes");
            String[] lines=new String(raw,StandardCharsets.US_ASCII).split("\n",-1);
            if(lines.length!=12||!MAGIC.equals(lines[0])||!lines[11].isEmpty()||!lines[10].matches("[0-9a-f]{64}")
                ||!"0".equals(lines[2])&&!"1".equals(lines[2]))throw new IllegalArgumentException("invalid marker layout");
            Record record=new Record(Mode.valueOf(lines[1]),"1".equals(lines[2]),lines[3],lines[4],
                Long.parseLong(lines[5]),Long.parseLong(lines[6]),lines[7],Transport.valueOf(lines[8]),Long.parseLong(lines[9]));
            // Canonical serialization rules also reject alternate number encodings.
            if(!java.util.Arrays.equals(raw,encode(record)))throw new IllegalArgumentException("marker integrity");
            return record;
        }catch(RuntimeException failure){throw new IOException("invalid recovery marker",failure);}
    }
    @Override public synchronized void close()throws IOException{
        if(!closed){closed=true;try{lock.release();}finally{lockChannel.close();}}
    }
}
