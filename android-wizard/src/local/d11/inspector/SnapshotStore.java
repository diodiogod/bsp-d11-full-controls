package local.d11.inspector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Private local snapshot storage with a checked, atomic progress journal. */
public final class SnapshotStore implements FlashSnapshot.Sink {
    private final File folder,data,journal;
    private String token="";
    public SnapshotStore(File folder) throws IOException {
        this.folder=folder;data=new File(folder,"flash-range.bin");journal=new File(folder,"progress.bin");
        if(!folder.exists() && !folder.mkdirs())throw new IOException("Cannot create snapshot folder");
    }
    public boolean exists(){return journal.isFile();}
    public String deviceToken(){return token;}
    public static String token(String address){return hex(digest(address.getBytes(StandardCharsets.UTF_8)));}
    private static byte[] digest(byte[] b){try{return MessageDigest.getInstance("SHA-256").digest(b);}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    private static String hex(byte[] b){return ReadOnlyProtocol.hex(b).toLowerCase(Locale.ROOT);}
    public FlashSnapshot open(String expectedToken) throws IOException {
        if(exists())return load(expectedToken);
        if(data.exists())throw new IOException("Snapshot data exists without a valid journal; preserved for inspection");
        token=expectedToken;
        if(token==null || token.length()!=64)throw new IOException("Invalid device binding");
        try(RandomAccessFile out=new RandomAccessFile(data,"rw")){out.setLength(FlashSnapshot.END);out.getFD().sync();}
        FlashSnapshot engine=new FlashSnapshot(this);save(engine);return engine;
    }
    public FlashSnapshot load(String expectedToken) throws IOException {
        byte[] wrapper;
        try(InputStream in=new FileInputStream(journal)){wrapper=FirmwareCheck.readBounded(in,2048);}
        DataInputStream outer=new DataInputStream(new ByteArrayInputStream(wrapper));int length=outer.readInt();
        if(length<1 || length>1024 || wrapper.length!=4+length+32)throw new IOException("Invalid snapshot journal size");
        byte[] body=new byte[length],sha=new byte[32];outer.readFully(body);outer.readFully(sha);
        if(!MessageDigest.isEqual(sha,digest(body)))throw new IOException("Snapshot journal checksum failed");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(body));
        if(!in.readUTF().equals("D11STORE1"))throw new IOException("Unsupported snapshot store");
        String savedToken=in.readUTF();if(savedToken.length()!=64)throw new IOException("Invalid saved device binding");
        if(expectedToken!=null && !savedToken.equals(expectedToken))throw new IOException("Saved snapshot belongs to a different pairing; use the same D11 mode");
        int n=in.readInt();if(n<1 || n>128)throw new IOException("Invalid engine checkpoint length");
        byte[] state=new byte[n],prefixSha=new byte[32];in.readFully(state);in.readFully(prefixSha);
        if(in.read()!=-1)throw new IOException("Trailing snapshot journal data");
        FlashSnapshot engine=FlashSnapshot.restore(state,this);
        if(!data.isFile() || data.length()!=FlashSnapshot.END)throw new IOException("Snapshot data size changed");
        if(!MessageDigest.isEqual(prefixSha,hashRange(engine.start(),engine.cursor())))throw new IOException("Saved snapshot bytes failed SHA-256 validation");
        token=savedToken;return engine;
    }
    @Override public void write(int address,byte[] bytes) throws IOException {
        if(address<0 || bytes.length<1 || bytes.length>FlashSnapshot.BLOCK || address+bytes.length>FlashSnapshot.END)throw new IOException("Invalid snapshot write range");
        try(RandomAccessFile out=new RandomAccessFile(data,"rw")){out.seek(address);out.write(bytes);out.getFD().sync();}
    }
    public void save(FlashSnapshot engine) throws IOException {
        if(token.length()!=64)throw new IOException("Missing snapshot device binding");
        byte[] state=engine.checkpoint();ByteArrayOutputStream payload=new ByteArrayOutputStream();
        DataOutputStream p=new DataOutputStream(payload);p.writeUTF("D11STORE1");p.writeUTF(token);
        p.writeInt(state.length);p.write(state);p.write(hashRange(engine.start(),engine.cursor()));p.flush();
        byte[] body=payload.toByteArray();File temp=new File(folder,"progress.tmp");
        try(FileOutputStream stream=new FileOutputStream(temp);DataOutputStream out=new DataOutputStream(stream)){
            out.writeInt(body.length);out.write(body);out.write(digest(body));out.flush();stream.getFD().sync();
        }
        // Same-directory atomic replacement. If unsupported, stop safely and
        // retain the previous journal rather than silently accepting a weak save.
        Files.move(temp.toPath(),journal.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    private byte[] hashRange(int start,int end) throws IOException {
        if(start<0 || start>end || end>FlashSnapshot.END)throw new IOException("Invalid digest range");
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try(RandomAccessFile in=new RandomAccessFile(data,"r")){
                in.seek(start);byte[] b=new byte[8192];int remaining=end-start;
                while(remaining>0){int n=in.read(b,0,Math.min(b.length,remaining));if(n<1)throw new EOFException();hash.update(b,0,n);remaining-=n;}
            }
            return hash.digest();
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    public String verifiedSha256(FlashSnapshot engine) throws IOException{return hex(hashRange(engine.start(),engine.cursor()));}
    public String fileSha256() throws IOException{return hex(hashRange(0,FlashSnapshot.END));}
    public void export(OutputStream destination,String manifest) throws IOException {
        // Revalidate local bytes immediately before creating the archive.
        load(null);
        try(ZipOutputStream zip=new ZipOutputStream(destination)){
            zip.putNextEntry(new ZipEntry("manifest.json"));zip.write(manifest.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            zip.putNextEntry(new ZipEntry("flash-range.bin"));
            try(InputStream in=new FileInputStream(data)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)zip.write(b,0,n);}
            zip.closeEntry();
        }
    }
}
