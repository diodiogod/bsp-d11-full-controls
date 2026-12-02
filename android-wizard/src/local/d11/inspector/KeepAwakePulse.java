package local.d11.inspector;

import java.util.Arrays;
import java.util.UUID;

/** A brief RAM-only diagnostic on/off pair resets the stock inactivity timer. */
public final class KeepAwakePulse {
    public static final long INTERVAL_MS=30000;
    private long due;
    private boolean offNext;
    private int cycles;
    public static byte[] enable(){return new byte[]{0x10,0x04,0x07,1};}
    public static byte[] disable(){return new byte[]{0x10,0x04,0x07,0};}
    public byte[] next(long now){return offNext?disable():now>=due?enable():null;}
    public void completed(byte[] command,long now){
        byte[] expected=next(now);
        if(expected==null || !Arrays.equals(command,expected))throw new IllegalStateException("Out-of-sequence keep-awake pulse");
        if(offNext){offNext=false;due=now+INTERVAL_MS;cycles++;}else offNext=true;
    }
    public int cycles(){return cycles;}
    public static boolean allowed(UUID service,UUID characteristic,byte[] p,boolean maker,boolean identity){
        return maker && identity && ReadOnlyProtocol.privateUuid(true,1).equals(service)
            && ReadOnlyProtocol.privateUuid(true,2).equals(characteristic)
            && (Arrays.equals(p,enable()) || Arrays.equals(p,disable()));
    }
}
