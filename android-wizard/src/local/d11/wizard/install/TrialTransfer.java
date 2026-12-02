package local.d11.wizard.install;

import java.security.MessageDigest;
import java.util.Arrays;

/** Fixed normal-area update state machine. No Bluetooth or shell access. */
public final class TrialTransfer {
    public static final int START=0,START_WAIT=1,DATA=2,DATA_WRITE=3,BLOCK_ACK=4,
        CHECK=5,CHECK_WAIT=6,FINAL=7,REBOOT_WAIT=8,FAILED=9;
    private final byte[] image;
    private final int blockSize,packetSize;
    private int phase=START,position,blockStart,sequence,verified;
    private byte[] issued;
    private String failure="";
    public TrialTransfer(byte[] payload,String pinnedSha,int capacity,int writeLimit){
        if(payload==null || payload.length!=195340 || !sha(payload).equals(pinnedSha))
            throw new IllegalArgumentException("Payload length or pinned hash mismatch");
        if(capacity<256 || capacity>65535 || writeLimit<20 || writeLimit>244)
            throw new IllegalArgumentException("Unreviewed loader transfer limits");
        image=payload.clone();blockSize=Math.min(4096,capacity);packetSize=writeLimit;
    }
    public static String sha(byte[] bytes){try{
        byte[] h=MessageDigest.getInstance("SHA-256").digest(bytes);StringBuilder s=new StringBuilder();
        for(byte v:h)s.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return s.toString();
    }catch(Exception e){throw new IllegalStateException(e);}}
    public int phase(){return phase;}
    public int verifiedBytes(){return verified;}
    public int totalBytes(){return image.length;}
    public String failure(){return failure;}
    public void fail(String reason){phase=FAILED;issued=null;failure=reason;}
    public static void put32(byte[] p,int at,long n){for(int i=0;i<4;i++)p[at+i]=(byte)(n>>>(8*i));}
    public static long get32(byte[] p,int at){long n=0;for(int i=0;i<4;i++)n|=(long)(p[at+i]&255)<<(8*i);return n;}
    private long sum(int start,int n){long result=0;for(int i=start;i<start+n;i++)result+=image[i]&255;return result&0xffffffffL;}
    private int blockLength(){return Math.min(blockSize,image.length-blockStart);}
    public boolean allowsIssued(byte[] p){return phase!=FAILED && p!=null && Arrays.equals(issued,p);}
    public byte[] next(){
        byte[] p;
        if(phase==START){p=new byte[]{(byte)0xba,0x15,0};phase=START_WAIT;}
        else if(phase==DATA){
            int count=Math.min(packetSize-5,blockStart+blockLength()-position);
            boolean last=position+count==blockStart+blockLength();
            p=new byte[count+5];p[0]=(byte)0xba;p[1]=(byte)(last?0x17:0x16);
            p[2]=(byte)sequence;p[3]=(byte)(sequence>>>8);p[4]=(byte)count;
            System.arraycopy(image,position,p,5,count);position+=count;sequence++;
            if(sequence>65535)throw new IllegalStateException("Sequence overflow");
            phase=last?BLOCK_ACK:DATA_WRITE;
        }else if(phase==CHECK){
            p=new byte[14];p[0]=(byte)0xba;p[1]=0x14;
            put32(p,2,0x6000+blockStart);put32(p,6,blockLength());phase=CHECK_WAIT;
        }else if(phase==FINAL){
            if(verified!=image.length)throw new IllegalStateException("Unverified finalization blocked");
            p=new byte[11];p[0]=(byte)0xba;p[1]=0x18;p[2]=0;
            put32(p,3,image.length);put32(p,7,sum(0,image.length));phase=REBOOT_WAIT;
        }else return null;
        issued=p.clone();return p;
    }
    public void written(){issued=null;if(phase==DATA_WRITE)phase=DATA;}
    public void receive(byte[] p){
        if(phase==FAILED || p==null || p.length<3 || (p[0]&255)!=0xab)return;
        int expected=phase==START_WAIT?0x15:phase==BLOCK_ACK?0x17:phase==CHECK_WAIT?0x14:phase==REBOOT_WAIT?0x18:-1;
        if((p[2]&255)!=expected)return;
        issued=null;
        if(p[1]!=0){fail("Loader returned error "+(p[1]&255)+" for command "+expected);return;}
        if(phase==START_WAIT){if(p.length!=4 || p[3]!=0){fail("Unexpected normal-start reply");return;}phase=DATA;}
        else if(phase==BLOCK_ACK){if(p.length!=3){fail("Malformed block acknowledgment");return;}phase=CHECK;}
        else if(phase==CHECK_WAIT){
            if(p.length!=7 || get32(p,3)!=sum(blockStart,blockLength())){fail("Readback mismatch; finalization blocked");return;}
            verified=position;blockStart=position;phase=position==image.length?FINAL:DATA;
        }else if(phase==REBOOT_WAIT){
            // A reply/disconnection is not success. Reconnect and prove the running image.
            if(p.length!=12 || p[3]!=0 || get32(p,4)!=image.length || get32(p,8)!=sum(0,image.length))
                fail("Malformed final reply");
        }
    }
}
