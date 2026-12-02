import local.d11.inspector.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class SnapshotTest {
    private static int checks;
    private static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
    private static int integer(byte[] p,int offset){int v=0;for(int i=0;i<4;i++)v|=(p[offset+i]&255)<<(8*i);return v;}
    private static byte[] query(long address,long length){
        byte[] p=new byte[14];p[0]=(byte)0xba;p[1]=0x14;
        for(int i=0;i<4;i++){p[2+i]=(byte)(address>>>(8*i));p[6+i]=(byte)(length>>>(8*i));}return p;
    }
    private static boolean allowed(byte[] q,boolean gate){return FlashSnapshot.allowedQuery(ReadOnlyProtocol.OTA_SERVICE,ReadOnlyProtocol.OTA_WRITE,q,true,true,true,gate);}
    private static long value(byte[] source,byte[] q){
        int a=integer(q,2),n=integer(q,6);
        if(a<FlashSnapshot.LOW_GATE && (source[3]&255)!=165)return 0;
        long sum=0;for(int i=a;i<a+n;i++)sum+=source[i]&255;return sum;
    }
    private static void step(FlashSnapshot engine,byte[] source) throws IOException {
        byte[] q=engine.nextQuery();check(q!=null && allowed(q,engine.lowGateOpen()),"Engine requested an unapproved range");
        engine.accept(value(source,q));
    }
    private static void policy() {
        check(allowed(query(0,5),false) && allowed(query(3,1),false),"Gate probes blocked");
        check(!allowed(query(0,1),false) && !allowed(query(0x1004,1),false),"Unconfirmed low metadata reads allowed");
        check(allowed(query(0x1005,1),false) && allowed(query(0,256),true),"Reviewed range blocked");
        for(long a:new long[]{0,3,0x1004,0x1005,0x6000,0x6ffff,0x70000,0xffffffffL})
            for(long n:new long[]{0,1,5,256,257,0xffffffffL}) {
                byte[] q=query(a,n);boolean shape=a<FlashSnapshot.END && n>=1 && n<=256 && a+n<=FlashSnapshot.END;
                check(allowed(q,true)==shape,"Address/length bounds wrong");
                for(int op=0;op<256;op++){byte[] changed=q.clone();changed[1]=(byte)op;check(allowed(changed,true)==(shape && op==0x14),"Other OTA opcode accepted");}
            }
        byte[] q=query(0x6000,1);
        for(int i=10;i<14;i++){byte[] changed=q.clone();changed[i]=1;check(!allowed(changed,true),"Unused field accepted");}
        check(!FlashSnapshot.allowedQuery(ReadOnlyProtocol.OTA_SERVICE,ReadOnlyProtocol.OTA_WRITE,q,false,true,true,true),"Maker check bypass");
        check(!FlashSnapshot.allowedQuery(ReadOnlyProtocol.OTA_SERVICE,ReadOnlyProtocol.OTA_WRITE,q,true,false,true,true),"Identity check bypass");
        check(!FlashSnapshot.allowedQuery(ReadOnlyProtocol.OTA_SERVICE,ReadOnlyProtocol.OTA_WRITE,q,true,true,false,true),"Idle check bypass");
        check(!FlashSnapshot.allowedQuery(ReadOnlyProtocol.privateUuid(true,1),ReadOnlyProtocol.OTA_WRITE,q,true,true,true,true),"Endpoint check bypass");
    }
    private static void completeImage(byte[] source,boolean gateOpen) throws IOException {
        source=source.clone();source[3]=(byte)(gateOpen?165:255);
        byte[] recovered=new byte[FlashSnapshot.END];int[] commits={0};
        FlashSnapshot engine=new FlashSnapshot((address,data)->{System.arraycopy(data,0,recovered,address,data.length);commits[0]++;});
        int count=0;
        while(!engine.complete()){step(engine,source);if(++count>FlashSnapshot.END+2*(FlashSnapshot.END/256)+2)throw new AssertionError("Unbounded snapshot");}
        int start=gateOpen?0:FlashSnapshot.LOW_GATE;
        check(engine.rangeComplete() && engine.lowGateOpen()==gateOpen && engine.start()==start,"Gate/range state wrong");
        check(engine.cursor()==FlashSnapshot.END && engine.verifiedBytes()==FlashSnapshot.END-start,"Snapshot size wrong");
        check(Arrays.equals(Arrays.copyOfRange(recovered,start,recovered.length),Arrays.copyOfRange(source,start,source.length)),"Recovered data differs byte-for-byte");
        check(commits[0]>0 && engine.nextQuery()==null,"Snapshot did not finish");
        try{engine.accept(0);throw new AssertionError("Response accepted after completion");}catch(IllegalStateException expected){checks++;}
        System.out.println("SNAPSHOT_GATE_"+(gateOpen?"OPEN":"CLOSED")+" queries="+count+" verified_bytes="+engine.verifiedBytes());
    }
    private static void mismatch(byte[] original) throws IOException {
        byte[] source=original.clone();source[3]=(byte)165;int[] writes={0};
        FlashSnapshot engine=new FlashSnapshot((address,data)->writes[0]++);
        step(engine,source);step(engine,source); // Confirm metadata gate.
        step(engine,source); // First block checksum.
        check(integer(engine.nextQuery(),6)==1,"Expected nonuniform block");
        boolean injected=false;
        while(integer(engine.nextQuery(),6)==1){
            byte[] q=engine.nextQuery();long v=value(source,q);
            if(!injected){v=v==255?254:v+1;injected=true;}
            engine.accept(v);
        }
        try{engine.accept(value(source,engine.nextQuery()));throw new AssertionError("Damaged block committed");}
        catch(IOException expected){checks++;}
        check(writes[0]==0 && engine.cursor()==0,"Unverified bytes were committed");
        FlashSnapshot invalid=new FlashSnapshot((a,b)->{});
        try{invalid.accept(1);throw new AssertionError("Invalid gate checksum accepted");}catch(IOException expected){checks++;}
        FlashSnapshot oversized=new FlashSnapshot((a,b)->{});
        try{oversized.accept(1276);throw new AssertionError("Impossible checksum accepted");}catch(IOException expected){checks++;}
    }
    private static void persistence(byte[] original,Path parent) throws Exception {
        byte[] source=original.clone();
        // Nonuniform blocks make the pause occur inside a byte-reading block.
        for(int i=0;i<4096;i++)source[i]=(byte)(i*37+11);
        source[3]=(byte)165;
        Path dir=Files.createTempDirectory(parent,"snapshot-");
        String token=SnapshotStore.token("02:00:00:00:00:01");
        SnapshotStore store=new SnapshotStore(dir.toFile());FlashSnapshot engine=store.open(token);
        while(engine.cursor()<768){int old=engine.cursor();step(engine,source);if(old!=engine.cursor())store.save(engine);}
        for(int i=0;i<15;i++)step(engine,source);store.save(engine); // Pause inside an unfinished block.
        check(engine.cursor()==768,"Pause fixture did not stop inside a partial block");
        int committed=engine.cursor();String digest=store.verifiedSha256(engine);
        SnapshotStore resumedStore=new SnapshotStore(dir.toFile());FlashSnapshot resumed=resumedStore.open(token);
        check(resumed.cursor()==committed && resumedStore.verifiedSha256(resumed).equals(digest),"Saved progress lost");
        resumed.beginSession();
        while(resumed.cursor()<1024){int old=resumed.cursor();step(resumed,source);if(old!=resumed.cursor())resumedStore.save(resumed);}
        byte[] onDisk=Files.readAllBytes(dir.resolve("flash-range.bin"));
        check(Arrays.equals(Arrays.copyOf(onDisk,1024),Arrays.copyOf(source,1024)),"Pause/resume changed snapshot bytes");
        try{resumedStore.load(SnapshotStore.token("02:00:00:00:00:02"));throw new AssertionError("Cross-device resume allowed");}
        catch(IOException expected){checks++;}
        byte[] journal=Files.readAllBytes(dir.resolve("progress.bin"));byte[] broken=journal.clone();broken[12]^=1;
        Files.write(dir.resolve("progress.bin"),broken);
        try{new SnapshotStore(dir.toFile()).load(token);throw new AssertionError("Corrupt journal accepted");}catch(IOException expected){checks++;}
        Files.write(dir.resolve("progress.bin"),journal);
        try(RandomAccessFile out=new RandomAccessFile(dir.resolve("flash-range.bin").toFile(),"rw")){out.seek(10);out.write(onDisk[10]^1);}
        try{new SnapshotStore(dir.toFile()).load(token);throw new AssertionError("Corrupt saved data accepted");}catch(IOException expected){checks++;}
        try(RandomAccessFile out=new RandomAccessFile(dir.resolve("flash-range.bin").toFile(),"rw")){out.seek(10);out.write(onDisk[10]);}
        // Extra data written after the last committed cursor is explicitly unverified.
        resumedStore.write(2048,new byte[]{1,2,3});check(resumedStore.load(token).cursor()==1024,"Uncommitted suffix became verified");
        ByteArrayOutputStream archive=new ByteArrayOutputStream();resumedStore.export(archive,"{\"full_chip_backup\":false}");
        Set<String> entries=new HashSet<>();
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(archive.toByteArray()))){ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){entries.add(entry.getName());byte[] b=FirmwareCheck.readBounded(zip,FlashSnapshot.END+1024);
                if(entry.getName().equals("flash-range.bin"))check(b.length==FlashSnapshot.END && Arrays.equals(Arrays.copyOf(b,1024),Arrays.copyOf(source,1024)),"ZIP data differs");}}
        check(entries.equals(new HashSet<>(Arrays.asList("manifest.json","flash-range.bin"))),"Unexpected ZIP entries");
        FlashSnapshot changed=resumedStore.load(token);changed.beginSession();byte[] other=source.clone();other[0]^=1;
        step(changed,other);
        try{step(changed,other);throw new AssertionError("Changed boot header accepted for resume");}catch(IOException expected){checks++;}
    }
    public static void main(String[] args) throws Exception {
        byte[] source=new byte[FlashSnapshot.END];
        for(int i=0;i<source.length;i++)source[i]=(byte)(i*37+11);
        source[3]=(byte)165;
        Path parent=Paths.get(args[0]);Files.createDirectories(parent);
        policy();completeImage(source,true);completeImage(source,false);mismatch(source);persistence(source,parent);
        System.out.println("PASS: "+checks+" snapshot checks; complete byte-for-byte recovery with open/closed metadata gates, command bounds, interrupted resume, corrupt journal/data rejection, device binding, unverified suffix and ZIP export");
    }
}
