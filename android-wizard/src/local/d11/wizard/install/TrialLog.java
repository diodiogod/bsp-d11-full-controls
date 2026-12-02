package local.d11.wizard.install;
import android.content.Context;
import android.os.SystemClock;

public final class TrialLog {
 public static volatile String state="No installation has been requested.",text="",unitToken="",verifiedPlanHash="";
 public static volatile boolean running,canStart,destructive;
 public static volatile int percent,currentImage;
 public static volatile long verifiedAt;
 private static Context context;
 public static synchronized void init(Context c){context=c.getApplicationContext();text=context.getSharedPreferences("install-log",0).getString("log","");}
 public static synchronized void note(String s){text+=SystemClock.elapsedRealtime()+" "+s+"\n";if(text.length()>30000)text=text.substring(text.length()-26000);if(context!=null)context.getSharedPreferences("install-log",0).edit().putString("log",text).apply();}
 public static void state(String s){state=s;note(s);}
 public static boolean persist(Context c){return c.getSharedPreferences("wizard",0).edit().putBoolean("last-write-stage",destructive).putInt("last-image",currentImage).putString("last-install-state",state).commit();}
}
