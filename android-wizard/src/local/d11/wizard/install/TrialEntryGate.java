package local.d11.wizard.install;
import java.util.*;
/** One original link: completion + exact ACK, then one admitted loader-status query. */
public final class TrialEntryGate {
    private boolean begun,written,ack,issued,confirmed,stopped;private long deadline;
    public void begin(long now){if(begun||stopped)throw new IllegalStateException("Entry already used");begun=true;deadline=now+5000;}
    private boolean live(long now){if(!begun||stopped||confirmed)return false;if(now>=deadline){stopped=true;return false;}return true;}
    public void written(int status,long now){if(!live(now))return;if(status!=0){stopped=true;return;}written=true;}
    public boolean acknowledge(byte[] p,long now){if(!live(now)||issued)return false;if(!Arrays.equals(p,new byte[]{(byte)0xab,0,0x13})){stopped=true;return false;}ack=true;return true;}
    public boolean queryDue(long now){return live(now)&&written&&ack&&!issued;}
    public boolean admitStatus(byte[] p,long now){if(!queryDue(now)||!Arrays.equals(p,new byte[]{(byte)0xba,0x12}))return false;issued=true;deadline=now+4000;return true;}
    public boolean confirm(byte[] p,long now){if(!live(now)||!issued)return false;if(!Arrays.equals(p,new byte[]{(byte)0xab,0,0x12,1})){stopped=true;return false;}confirmed=true;return true;}
    public boolean confirmed(){return confirmed&&!stopped;}
    public void stop(){stopped=true;}
}
