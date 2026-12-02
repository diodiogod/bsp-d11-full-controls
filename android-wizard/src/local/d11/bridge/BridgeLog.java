package local.d11.bridge;
import android.os.SystemClock;
public final class BridgeLog {
    private static final StringBuilder LOG=new StringBuilder();
    public static volatile String status="Stopped", detail="Start Shizuku, then start the bridge.";
    public static volatile boolean running;
    public static volatile int frames,rear1,rear2,frameworkC,frameworkZ;
    public static synchronized void note(String s) {
        LOG.append(SystemClock.elapsedRealtime()).append(' ').append(s).append('\n');
        if(LOG.length()>50000)LOG.delete(0,LOG.length()-40000);
    }
    public static synchronized String text() {return LOG.toString();}
    public static void state(String s) {status=s;note(s);}
}
