package local.d11.wizard;
import java.util.UUID;

/** A final dialog grants one short-lived operation for one exact plan and unit. */
public final class ConsentGate {
 private String token="",unit="",plan="";private int operation;private long deadline;
 public synchronized String issue(int op,String u,String p,long now){if((op!=1&&op!=2)||u==null||!u.matches("[0-9a-f]{64}")||p==null||!p.matches("[0-9a-f]{64}")||now<0||now>Long.MAX_VALUE-120000)throw new IllegalArgumentException("Invalid final confirmation");token=UUID.randomUUID().toString();unit=u;plan=p;operation=op;deadline=now+120000;return token;}
 public synchronized boolean consume(String t,int op,String u,String p,long now){boolean ok=!token.isEmpty()&&token.equals(t)&&operation==op&&unit.equals(u)&&plan.equals(p)&&now>=deadline-120000&&now<=deadline;token="";return ok;}
 public synchronized void clear(){token="";}
}
