package local.d11.wizard;
import java.util.*;

/** Framework-neutral observations; no injected controller presses. */
public final class InputChecks {
 private final boolean nativeMode;private final Set<Integer> down=new HashSet<>(),up=new HashSet<>();
 private final Set<Integer>[] triggers;private final float[] minimum={0,0,0,0},maximum={0,0,0,0},last={0,0};
 public boolean rumbleTestRequested,rumbleConfirmed;
 @SuppressWarnings("unchecked") public InputChecks(boolean full){nativeMode=full;triggers=new Set[]{new HashSet<Integer>(),new HashSet<Integer>()};}
 public void key(int code,boolean pressed){(pressed?down:up).add(code);}
 public void motion(float[] sticks,float left,float right){if(sticks.length!=4)throw new IllegalArgumentException("Four stick axes required");for(int i=0;i<4;i++)if(Float.isFinite(sticks[i])){minimum[i]=Math.min(minimum[i],sticks[i]);maximum[i]=Math.max(maximum[i],sticks[i]);}float[] t={left,right};for(int i=0;i<2;i++){if(Float.isFinite(t[i])){last[i]=t[i];triggers[i].add(Math.round(t[i]*255));}}}
 public boolean button(int code){return down.contains(code)&&up.contains(code);}
 public boolean trigger(int side){Set<Integer> s=triggers[side];return s.size()>=4&&Collections.min(s)<=8&&Collections.max(s)>=190&&last[side]<=.05f;}
 public boolean sticks(){for(int i=0;i<4;i++)if(minimum[i]>-.5f||maximum[i]<.5f)return false;return true;}
 public boolean complete(){return button(98)&&button(101)&&(!nativeMode||(button(188)&&button(189)&&trigger(0)&&trigger(1)&&sticks()&&rumbleTestRequested&&rumbleConfirmed));}
 private String mark(boolean v){return v?"✓":"○";}
 public String summary(){String s=mark(button(98))+" M1 pressed and released\n"+mark(button(101))+" M2 pressed and released";
  if(nativeMode)s+="\n"+mark(button(188))+" T pressed and released\n"+mark(button(189))+" + pressed and released\n"+mark(trigger(0))+" L2: gradual squeeze and release\n"+mark(trigger(1))+" R2: gradual squeeze and release\n"+mark(sticks())+" Both sticks moved in every direction\n"+mark(rumbleTestRequested&&rumbleConfirmed)+" Controller vibration confirmed";return s;}
}
