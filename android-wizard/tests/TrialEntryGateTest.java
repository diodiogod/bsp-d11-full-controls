import local.d11.wizard.install.TrialEntryGate;
import local.d11.wizard.install.TrialIdentity;
public final class TrialEntryGateTest {
    static int n;static void check(boolean b){n++;if(!b)throw new AssertionError("check "+n);}
    static byte[] ack={(byte)0xab,0,0x13},status={(byte)0xba,0x12},boot={(byte)0xab,0,0x12,1};
    public static void main(String[] args){
        TrialEntryGate blank=new TrialEntryGate();check(!blank.queryDue(0));check(!blank.admitStatus(status,0));check(!blank.confirm(boot,0));
        for(boolean ackFirst:new boolean[]{false,true}){
            TrialEntryGate g=new TrialEntryGate();g.begin(0);check(!g.confirm(boot,1));
            if(ackFirst){check(g.acknowledge(ack,10));check(!g.queryDue(11));g.written(0,12);}else{g.written(0,10);check(!g.queryDue(11));check(g.acknowledge(ack,12));}
            check(g.queryDue(13));for(int op=0;op<256;op++)if(op!=0x12)check(!g.admitStatus(new byte[]{(byte)0xba,(byte)op},14));
            check(g.admitStatus(status,15));check(!g.admitStatus(status,16));check(g.confirm(boot,17));check(g.confirmed());check(!g.confirm(boot,18));g.stop();check(!g.confirmed());
        }
        for(int len=0;len<10;len++){TrialEntryGate g=new TrialEntryGate();g.begin(0);g.written(0,1);byte[] p=new byte[len];if(len>=3){p[0]=(byte)0xab;p[2]=0x13;}boolean exact=len==3;check(g.acknowledge(p,2)==exact);check(g.queryDue(3)==exact);}
        for(int mode=0;mode<256;mode++){TrialEntryGate g=new TrialEntryGate();g.begin(0);g.written(0,1);g.acknowledge(ack,2);check(g.admitStatus(status,3));check(g.confirm(new byte[]{(byte)0xab,0,0x12,(byte)mode},4)==(mode==1));check(g.confirmed()==(mode==1));}
        TrialEntryGate expired=new TrialEntryGate();expired.begin(0);expired.written(0,1);expired.acknowledge(ack,2);check(!expired.admitStatus(status,5000));check(!expired.confirmed());
        TrialEntryGate statusExpired=new TrialEntryGate();statusExpired.begin(0);statusExpired.written(0,1);statusExpired.acknowledge(ack,2);check(statusExpired.admitStatus(status,3));check(!statusExpired.confirm(boot,4003));
        TrialEntryGate failed=new TrialEntryGate();failed.begin(0);failed.written(8,1);check(!failed.acknowledge(ack,2));check(!failed.queryDue(3));
        TrialEntryGate stopped=new TrialEntryGate();stopped.begin(0);stopped.stop();check(!stopped.acknowledge(ack,1));check(!stopped.admitStatus(status,2));
        for(int a=-20;a<100;a++){boolean threw=false;try{byte[] p=TrialIdentity.headerQuery(a);check(p.length==14&&p[2]==a&&p[6]==1);}catch(IllegalArgumentException e){threw=true;}check(threw==(a<0||a>4));}
        System.out.println("PASS "+n+" same-link full entry-gate checks; no transfer eligibility before exact loader status");
    }
}
