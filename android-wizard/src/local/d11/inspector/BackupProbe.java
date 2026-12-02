package local.d11.inspector;

import java.util.Arrays;
import java.util.UUID;

/** Nine fixed read-only checksum requests. No arbitrary address or length API. */
public final class BackupProbe {
    private BackupProbe() {}
    private static final int[] ADDRESSES={0x6000,0x6001,0x6002,0x6003,0x8fbd,0x8fbe,0x8fbf,0x8fc0,0x6000};
    private static final int[] LENGTHS={1,1,1,1,1,1,1,1,256};
    private static final long[] EXPECTED={0,0,3,170,16,1,119,192,17908};
    public static final int COUNT=9;
    private static void index(int n){if(n<0 || n>=COUNT)throw new IllegalArgumentException("Unknown fixed sample");}
    public static int address(int n){index(n);return ADDRESSES[n];}
    public static int length(int n){index(n);return LENGTHS[n];}
    public static long expectedSum(int n){index(n);return EXPECTED[n];}
    public static byte[] query(int n) {
        index(n);byte[] p=new byte[14];p[0]=(byte)0xba;p[1]=0x14;
        for(int i=0;i<4;i++){p[2+i]=(byte)(ADDRESSES[n]>>>(i*8));p[6+i]=(byte)(LENGTHS[n]>>>(i*8));}
        return p;
    }
    public static boolean allowedWrite(UUID service,UUID characteristic,byte[] p,boolean makerVerified,boolean identityVerified) {
        if(!makerVerified || !identityVerified || !ReadOnlyProtocol.OTA_SERVICE.equals(service)
            || !ReadOnlyProtocol.OTA_WRITE.equals(characteristic) || p==null) return false;
        for(int i=0;i<COUNT;i++)if(Arrays.equals(p,query(i)))return true;
        return false;
    }
    public static boolean isReply(byte[] p) {
        return p!=null && p.length==7 && (p[0]&255)==0xab && p[1]==0 && p[2]==0x14;
    }
    public static long replySum(byte[] p) {
        if(!isReply(p))throw new IllegalArgumentException("Not a successful checksum reply");
        long value=0;for(int i=0;i<4;i++)value|=(long)(p[3+i]&255)<<(i*8);return value;
    }
}
