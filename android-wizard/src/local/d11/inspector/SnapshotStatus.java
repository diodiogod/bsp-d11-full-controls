package local.d11.inspector;

/** Immutable text snapshots cross from the service worker to the activity. */
public final class SnapshotStatus {
    private SnapshotStatus(){}
    public static volatile String inspectedToken=""; public static volatile long inspectedAt;
    public static volatile boolean running;
    public static volatile String state="No background snapshot running";
    public static volatile String progress="";
    public static volatile String report="{}";
    public static volatile long revision;
    public static void publish(String stateText,String progressText,String json){
        state=stateText;progress=progressText;report=json;revision++;
    }
}
