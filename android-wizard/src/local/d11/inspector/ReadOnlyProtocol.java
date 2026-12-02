package local.d11.inspector;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/** Baseline identity/status allowlist. Fixed checksum reads are in BackupProbe. */
public final class ReadOnlyProtocol {
    private ReadOnlyProtocol() {}
    public static final UUID INFO=shortUuid(0x180a), MAKER=shortUuid(0x2a29);
    public static final UUID CCCD=shortUuid(0x2902);
    public static final UUID OTA_SERVICE=shortUuid(0xffff), OTA_NOTIFY=shortUuid(0xff11), OTA_WRITE=shortUuid(0xff22);
    public static UUID shortUuid(int n) {
        return UUID.fromString(String.format(Locale.ROOT,"0000%04x-0000-1000-8000-00805f9b34fb",n));
    }
    public static UUID privateUuid(boolean red,int part) {
        return UUID.fromString(String.format(Locale.ROOT,"%s000%d-1111-6666-8888-0123456789ab",red?"9499":"9599",part));
    }
    public static byte[] identityQuery() {return new byte[]{0x10,0x03,0x03};}
    public static byte[] statusQuery() {return new byte[]{(byte)0xba,0x12};}
    public static boolean supportedIdentity(byte[] p) {
        return p!=null && p.length==20 && (p[0]&255)==0x10 && (p[1]&255)==0x12 && p[2]==3
            && p[3]==6 && p[4]==0 && p[5]==75 && p[6]==0
            && p[7]=='D' && p[8]=='1' && p[9]=='1' && p[10]==0
            && p[11]=='3' && p[12]=='1' && p[13]=='3';
    }
    public static boolean isIdentityReply(byte[] p) {
        return p!=null && p.length>=3 && p[0]==0x10 && p[2]==3;
    }
    public static boolean isStatusReply(byte[] p) {
        return p!=null && p.length>=4 && (p[0]&255)==0xab && p[2]==0x12;
    }
    public static boolean allowedWrite(UUID service,UUID characteristic,byte[] p,
            boolean makerVerified,boolean identityVerified) {
        if(!makerVerified || service==null || characteristic==null || p==null) return false;
        boolean privateEndpoint=(service.equals(privateUuid(true,1)) && characteristic.equals(privateUuid(true,2)))
            || (service.equals(privateUuid(false,1)) && characteristic.equals(privateUuid(false,2)));
        if(privateEndpoint && Arrays.equals(p,identityQuery())) return true;
        return identityVerified && OTA_SERVICE.equals(service) && OTA_WRITE.equals(characteristic)
            && Arrays.equals(p,statusQuery());
    }
    public static String hex(byte[] p) {
        if(p==null) return "";
        char[] digits="0123456789ABCDEF".toCharArray(),out=new char[p.length*2];
        for(int i=0;i<p.length;i++){out[i*2]=digits[(p[i]&255)>>>4];out[i*2+1]=digits[p[i]&15];}
        return new String(out);
    }
}
