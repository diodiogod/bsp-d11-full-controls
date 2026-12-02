package local.d11.wizard;
import java.util.*;

/** Uses observed byte throughput, not the contents of a vendor reference image. */
public final class AdaptiveEta {
 private final ArrayDeque<long[]> samples=new ArrayDeque<>();private long lastNow=-1,lastBytes=-1;
 public synchronized long remaining(long now,int verified,int total){
  if(now<0||verified<0||total<verified)throw new IllegalArgumentException("Invalid progress");if(verified==total)return 0;
  if(now<lastNow||verified<lastBytes)samples.clear();lastNow=now;lastBytes=verified;samples.add(new long[]{now,verified});
  while(samples.size()>2&&now-samples.peekFirst()[0]>180000)samples.removeFirst();
  long[] first=samples.peekFirst();long elapsed=now-first[0],advanced=verified-first[1];
  if(elapsed<30000||advanced<64)return -1;
  return (long)Math.ceil((total-verified)*elapsed/(double)advanced);
 }
 public static double percentage(int done,int total){return total<=0?0:Math.max(0,Math.min(100,100.0*done/total));}
 public static String duration(long ms){long minutes=Math.max(1,(ms+59999)/60000);return minutes>=60?String.format(Locale.ROOT,"%dh %02dm",minutes/60,minutes%60):minutes+" min";}
}
