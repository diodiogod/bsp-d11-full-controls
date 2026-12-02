package local.d11.wizard.install;

import java.util.Arrays;

/** Compatibility and private unit-binding checks; these are not cryptographic authentication. */
public final class TrialIdentity {
    private TrialIdentity(){}
    public static boolean identity(byte[] p){return p!=null && p.length==20 && p[0]==0x10 && p[1]==0x12 && p[2]==3
        && p[3]==6 && p[4]==0 && p[5]==75 && p[6]==0 && p[7]=='D' && p[8]=='1' && p[9]=='1'
        && p[10]==0 && p[11]=='3' && p[12]=='1' && p[13]=='3';}

    public static byte[] headerQuery(int a){
        if(a!=0&&a!=1&&a!=2&&a!=3&&a!=4)throw new IllegalArgumentException("Fixed five-byte metadata inspection only");
        byte[] p=new byte[14];p[0]=(byte)0xba;p[1]=0x14;p[2]=(byte)a;p[6]=1;return p;
    }
    public static byte[] checksumQuery(int address,int length){
        if(address<0x6000 || length<1 || length>4096 || (long)address+length>0x35b0c)
            throw new IllegalArgumentException("Read outside normal area");
        byte[] p=new byte[14];p[0]=(byte)0xba;p[1]=0x14;TrialTransfer.put32(p,2,address);TrialTransfer.put32(p,6,length);return p;
    }
    public static long checksumReply(byte[] p){
        if(p==null || p.length!=7 || (p[0]&255)!=0xab || p[1]!=0 || p[2]!=0x14)
            throw new IllegalArgumentException("Invalid checksum reply");
        return TrialTransfer.get32(p,3);
    }
    public static long sum(byte[] data,int at,int n){long s=0;for(int i=at;i<at+n;i++)s+=data[i]&255;return s&0xffffffffL;}
}
