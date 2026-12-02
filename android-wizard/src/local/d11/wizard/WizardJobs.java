package local.d11.wizard;

/** Serialize controller use across all three services and local backup writes. */
public final class WizardJobs {
 private static Object owner;private static String kind="";
 public static final ConsentGate CONSENT=new ConsentGate();
 public static synchronized boolean acquire(String name,Object who){if(owner!=null&&owner!=who)return false;owner=who;kind=name;return true;}
 public static synchronized void release(Object who){if(owner==who){owner=null;kind="";}}
 public static synchronized boolean busy(){return owner!=null;}
 public static synchronized String kind(){return kind;}
 private WizardJobs(){}
}
