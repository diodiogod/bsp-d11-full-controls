package local.d11.inspector;

import java.io.*;
import java.util.*;

/** Byte recovery through the already tested stock additive-checksum command. */
public final class FlashSnapshot {
    public static final int END=0x70000,BLOCK=256,LOW_GATE=0x1005;
    private static final int GATE_SUM=0,GATE_BYTE=1,BLOCK_SUM=2,BYTE=3,VERIFY=4,DONE=5;
    public interface Sink {void write(int address,byte[] data) throws IOException;}
    private final Sink sink;
    private int phase=GATE_SUM,gate,start,cursor,gateSum=-1,probeSum,filled,expected;
    private long queries;
    private final byte[] buffer=new byte[BLOCK];
    public FlashSnapshot(Sink sink){this.sink=sink;}
    public int start(){return start;}
    public int cursor(){return cursor;}
    public int verifiedBytes(){return gate==0?0:cursor-start;}
    public long queries(){return queries;}
    public boolean gateKnown(){return gate!=0;}
    public boolean lowGateOpen(){return gate==2;}
    public boolean complete(){return phase==DONE;}
    public boolean rangeComplete(){return gate!=0 && cursor==END;}
    public void beginSession(){phase=GATE_SUM;filled=0;}
    private int length(){return Math.min(BLOCK-(cursor%BLOCK),END-cursor);}
    public byte[] nextQuery(){
        if(phase==DONE)return null;
        if(phase==GATE_SUM)return query(0,5);
        if(phase==GATE_BYTE)return query(3,1);
        if(phase==BYTE)return query(cursor+filled,1);
        return query(cursor,length());
    }
    private static byte[] query(int address,int length){
        byte[] p=new byte[14];p[0]=(byte)0xba;p[1]=0x14;
        for(int i=0;i<4;i++){p[2+i]=(byte)(address>>>(8*i));p[6+i]=(byte)(length>>>(8*i));}
        return p;
    }
    public static boolean allowedQuery(UUID service,UUID characteristic,byte[] p,
            boolean maker,boolean identity,boolean idle,boolean lowGateOpen){
        if(!maker || !identity || !idle || !ReadOnlyProtocol.OTA_SERVICE.equals(service)
            || !ReadOnlyProtocol.OTA_WRITE.equals(characteristic) || p==null || p.length!=14
            || (p[0]&255)!=0xba || p[1]!=0x14)return false;
        long address=0,length=0;
        for(int i=0;i<4;i++){
            address|=(long)(p[2+i]&255)<<(8*i);length|=(long)(p[6+i]&255)<<(8*i);
            if(p[10+i]!=0)return false;
        }
        if(length<1 || length>BLOCK || address>=END || address+length>END)return false;
        if(address==0 && length==5 || address==3 && length==1)return true;
        return lowGateOpen || address>=LOW_GATE;
    }
    public void accept(long value) throws IOException {
        byte[] request=nextQuery();if(request==null)throw new IllegalStateException("Snapshot already complete");
        int n=phase==GATE_SUM?5:phase==GATE_BYTE || phase==BYTE?1:length();
        if(value<0 || value>255L*n)throw new IOException("Checksum exceeds the requested range's possible sum");
        queries++;
        if(phase==GATE_SUM){
            probeSum=(int)value;
            if(value==0)gateResult(1);
            else if(value>=165)phase=GATE_BYTE;
            else throw new IOException("Unexpected boot-header validity result");
        }else if(phase==GATE_BYTE){
            if(value!=165)throw new IOException("Boot-header gate could not be confirmed");
            gateResult(2);
        }else if(phase==BLOCK_SUM){
            expected=(int)value;filled=0;
            if(value==0 || value==255L*n){Arrays.fill(buffer,0,n,(byte)(value==0?0:255));filled=n;phase=VERIFY;}
            else phase=BYTE;
        }else if(phase==BYTE){
            buffer[filled++]=(byte)value;if(filled==length())phase=VERIFY;
        }else if(phase==VERIFY){
            int sum=0;for(int i=0;i<n;i++)sum+=buffer[i]&255;
            if(value!=expected || sum!=expected)throw new IOException("Read block changed or failed checksum verification; progress preserved");
            sink.write(cursor,Arrays.copyOf(buffer,n));cursor+=n;filled=0;phase=cursor==END?DONE:BLOCK_SUM;
        }
    }
    private void gateResult(int result) throws IOException {
        if(gate!=0 && (gate!=result || gateSum!=probeSum))throw new IOException("Boot-header state changed since the saved snapshot; resume stopped");
        if(gate==0){gate=result;gateSum=probeSum;start=result==2?0:LOW_GATE;cursor=start;}
        phase=cursor==END?DONE:BLOCK_SUM;
    }
    /** Only verified block progress is persisted. An interrupted block is repeated. */
    public byte[] checkpoint() throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
        out.writeUTF("D11SNAP1");out.writeInt(END);out.writeInt(gate);out.writeInt(start);out.writeInt(cursor);
        out.writeInt(gateSum);out.writeLong(queries);out.flush();return bytes.toByteArray();
    }
    public static FlashSnapshot restore(byte[] saved,Sink sink) throws IOException {
        if(saved==null || saved.length>128)throw new IOException("Invalid snapshot checkpoint");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(saved));
        if(!in.readUTF().equals("D11SNAP1") || in.readInt()!=END)throw new IOException("Unsupported snapshot checkpoint");
        FlashSnapshot s=new FlashSnapshot(sink);s.gate=in.readInt();s.start=in.readInt();s.cursor=in.readInt();
        s.gateSum=in.readInt();s.queries=in.readLong();
        if(in.read()!=-1 || s.gate<0 || s.gate>2 || s.queries<0 || s.queries>100000000L)throw new IOException("Corrupt snapshot checkpoint");
        if(s.gate==0){if(s.start!=0 || s.cursor!=0 || s.gateSum!=-1)throw new IOException("Invalid initial checkpoint");}
        else {
            if(s.start!=(s.gate==2?0:LOW_GATE) || s.cursor<s.start || s.cursor>END
                || s.cursor!=s.start && s.cursor%BLOCK!=0 || s.gateSum<0 || s.gateSum>1275
                || s.gate==1 && s.gateSum!=0 || s.gate==2 && s.gateSum<165)throw new IOException("Invalid verified range");
        }
        return s;
    }
}
