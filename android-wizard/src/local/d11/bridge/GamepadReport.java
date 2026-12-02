package local.d11.bridge;

import java.util.Arrays;

/** Pure codec. HID button 3=C and 6=Z remain independent of the normal pad. */
public final class GamepadReport {
    public static final String NAME="D11 Extra Buttons";
    public static final int VID=0x1234, PID=0x0d11;
    public static final byte[] DESCRIPTOR=bytes(
        0x05,0x01,0x09,0x05,0xa1,0x01,0x85,0x01,
        // Four stick axes X/Y/Z/Rz; 8 bits each.
        0x09,0x30,0x09,0x31,0x09,0x32,0x09,0x35,
        0x15,0x00,0x26,0xff,0x00,0x75,0x08,0x95,0x04,0x81,0x02,
        // D-pad hat plus four padding bits; 8 is neutral/null.
        0x09,0x39,0x15,0x00,0x25,0x07,0x35,0x00,0x46,0x3b,0x01,
        0x65,0x14,0x75,0x04,0x95,0x01,0x81,0x42,
        0x65,0x00,0x75,0x04,0x95,0x01,0x81,0x03,
        // Fifteen buttons. Standard gamepad ordering reserves C/Z for M1/M2.
        0x05,0x09,0x19,0x01,0x29,0x0f,0x15,0x00,0x25,0x01,
        0x75,0x01,0x95,0x0f,0x81,0x02,0x95,0x01,0x81,0x03,
        // Keep the stock wire order: accelerator/right, then brake/left.
        0x05,0x02,0x09,0xc4,0x09,0xc5,0x15,0x00,0x26,0xff,0x00,
        0x35,0x00,0x46,0xff,0x00,0x75,0x08,0x95,0x02,0x81,0x02,0xc0);

    private GamepadReport() {}
    private static byte[] bytes(int... x) {byte[] b=new byte[x.length];for(int i=0;i<x.length;i++)b[i]=(byte)x[i];return b;}
    public static byte[] identityQuery() {return bytes(0x10,3,3);}
    public static byte[] diagnostic(boolean on) {return bytes(0x10,4,7,on?1:0);}
    public static boolean supported(byte[] p) {
        return p.length>=14 && p[0]==0x10 && p[2]==3 && p[3]==6 && p[4]==0 && p[5]==75 && p[6]==0 &&
            p[7]=='D' && p[8]=='1' && p[9]=='1' && p[10]==0 && p[11]=='3' && p[12]=='1' && p[13]=='3';
    }
    public static boolean isRaw(byte[] p) {return p.length==20 && (p[0]==0x11||p[0]==0x15) && p[1]==0x20 && p[2]==0x0f;}
    public static byte[] neutral() {return bytes(1,128,128,128,128,8,0,0,0,0);}
    public static byte[] fromRaw(byte[] p) {
        if(!isRaw(p)) throw new IllegalArgumentException("Unrecognized raw input packet");
        byte[] out=neutral();System.arraycopy(p,3,out,1,4);
        int buttons=0, dx=0,dy=0;
        for(int i=7;i<20;i++) {
            int k=p[i]&255;
            switch(k) {
                case 0xa6:case 0x6c:buttons|=1;break;          // A
                case 0xa4:case 0x6a:buttons|=2;break;          // B
                case 0x92:case 0x58:buttons|=4;break;          // M1 -> C
                case 0xa2:case 0x68:buttons|=8;break;          // X
                case 0xa0:case 0x66:buttons|=16;break;         // Y
                case 0x90:case 0x56:buttons|=32;break;         // M2 -> Z
                case 0x9e:case 0x64:buttons|=64;break;         // L1
                case 0x9a:case 0x60:buttons|=128;break;        // R1
                case 0x9c:case 0x62:buttons|=256;out[9]=(byte)255;break;
                case 0x98:case 0x5e:buttons|=512;out[8]=(byte)255;break;
                case 0x88:case 0x4e:buttons|=1024;break;      // Select
                case 0x8a:case 0x50:buttons|=2048;break;      // Start
                case 0x96:case 0x5c:buttons|=8192;break;      // L3
                case 0x94:case 0x5a:buttons|=16384;break;     // R3
                case 0xae:case 0x74:dy--;break;
                case 0xac:case 0x72:dy++;break;
                case 0xaa:case 0x70:dx--;break;
                case 0xa8:case 0x6e:dx++;break;
                default:break;
            }
        }
        dx=Integer.signum(dx);dy=Integer.signum(dy);
        int hat=8;
        if(dy<0)hat=dx<0?7:dx>0?1:0;
        else if(dy>0)hat=dx<0?5:dx>0?3:4;
        else if(dx!=0)hat=dx<0?6:2;
        out[5]=(byte)hat;out[6]=(byte)buttons;out[7]=(byte)(buttons>>>8);
        return out;
    }
    public static String array(byte[] p) {
        StringBuilder s=new StringBuilder("[");
        for(int i=0;i<p.length;i++){if(i>0)s.append(',');s.append(p[i]&255);}return s.append(']').toString();
    }
    public static String registerJson() {return "{\"id\":1,\"command\":\"register\",\"name\":\""+NAME+"\",\"vid\":"+VID+",\"pid\":"+PID+",\"bus\":\"usb\",\"descriptor\":"+array(DESCRIPTOR)+"}";}
    public static String reportJson(byte[] p) {
        if(p.length!=10 || p[0]!=1)throw new IllegalArgumentException("Invalid gamepad report");
        return "{\"id\":1,\"command\":\"report\",\"report\":"+array(p)+"}";
    }
}
