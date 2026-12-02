import local.d11.wizard.install.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;

public final class TrialTransferTest {
    private static int checks;
    private static void check(boolean p,String message){checks++;if(!p)throw new AssertionError(message);}
    private static long sum(byte[] p,int at,int n){long s=0;for(int i=at;i<at+n;i++)s+=p[i]&255;return s&0xffffffffL;}
    private static String hex(byte[] p){StringBuilder s=new StringBuilder();for(byte v:p)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
    private static void run(byte[] image,String hash,int capacity,int packet,BufferedWriter log)throws Exception{
        TrialTransfer s=new TrialTransfer(image,hash,capacity,packet);byte[] reconstructed=new byte[image.length];int pos=0,seq=0;
        while(s.phase()!=TrialTransfer.REBOOT_WAIT){
            byte[] p=s.next();check(p!=null && s.allowsIssued(p),"Issued command rejected");
            byte[] changed=p.clone();changed[0]^=1;check(!s.allowsIssued(changed),"Changed command accepted");
            byte[] reply=null;int opcode=p[1]&255;
            if(opcode==0x15){check(Arrays.equals(p,new byte[]{(byte)0xba,0x15,0}),"Not normal-only start");reply=new byte[]{(byte)0xab,0,0x15,0};}
            else if(opcode==0x16 || opcode==0x17){
                check(p.length<=packet && p.length==5+(p[4]&255),"Packet length mismatch");
                check(((p[2]&255)|((p[3]&255)<<8))==seq++,"Sequence mismatch");
                System.arraycopy(p,5,reconstructed,pos,p.length-5);pos+=p.length-5;
                if(opcode==0x17)reply=new byte[]{(byte)0xab,0,0x17};
            }else if(opcode==0x14){
                int start=(int)TrialTransfer.get32(p,2)-0x6000,n=(int)TrialTransfer.get32(p,6);
                check(p.length==14 && start>=0 && n>0 && start+n<=image.length,"Readback outside normal area");
                check(start+n==pos && TrialTransfer.get32(p,10)==0,"Uncorrelated verification query");
                reply=new byte[7];reply[0]=(byte)0xab;reply[2]=0x14;TrialTransfer.put32(reply,3,sum(image,start,n));
            }else if(opcode==0x18){
                check(p.length==11 && p[2]==0 && TrialTransfer.get32(p,3)==image.length,"Final command wrong");
                check(s.verifiedBytes()==image.length && TrialTransfer.get32(p,7)==sum(image,0,image.length),"Unverified finalization");
            }else throw new AssertionError("Unexpected outgoing command");
            if(log!=null){log.write(hex(p)+"\t"+(reply==null?"-":hex(reply)));log.newLine();}
            s.written();if(reply!=null)s.receive(reply);
            check(s.phase()!=TrialTransfer.FAILED,"Valid transfer failed");
        }
        check(pos==image.length && Arrays.equals(image,reconstructed),"Transferred data differs from image");
        check(s.next()==null,"Finalization replayed automatically");
        byte[] success=new byte[12];success[0]=(byte)0xab;success[2]=0x18;
        TrialTransfer.put32(success,4,image.length);TrialTransfer.put32(success,8,sum(image,0,image.length));s.receive(success);
        check(s.phase()==TrialTransfer.REBOOT_WAIT,"Valid final reply rejected");
        check(!s.allowsIssued(new byte[]{(byte)0xba,0x13,0}),"Unreviewed loader return accepted");
    }
    public static void main(String[] args)throws Exception{
        Path assets=Paths.get(args[0]);byte[] full=Files.readAllBytes(assets.resolve("full-normal.bin"));
        byte[] stock=Files.readAllBytes(assets.resolve("stock-normal.bin"));
        for(int capacity:new int[]{256,1024,4096})for(int packet:new int[]{20,64,244}){
            run(full,TrialImages.FULL_SHA,capacity,packet,null);run(stock,TrialImages.STOCK_SHA,capacity,packet,null);
        }
        try{byte[] corrupt=full.clone();corrupt[0]^=1;new TrialTransfer(corrupt,TrialImages.FULL_SHA,4096,244);throw new AssertionError("Changed asset accepted");}
        catch(IllegalArgumentException expected){checks++;}
        TrialTransfer bad=new TrialTransfer(full,TrialImages.FULL_SHA,4096,244);
        bad.next();bad.written();bad.receive(new byte[]{(byte)0xab,0,0x15,0});
        while(bad.phase()!=TrialTransfer.CHECK_WAIT){
            byte[] p=bad.next();bad.written();if((p[1]&255)==0x17)bad.receive(new byte[]{(byte)0xab,0,0x17});
        }
        byte[] wrong=new byte[7];wrong[0]=(byte)0xab;wrong[2]=0x14;bad.receive(wrong);
        check(bad.phase()==TrialTransfer.FAILED && bad.next()==null,"Readback mismatch did not prevent finalization");
        TrialTransfer error=new TrialTransfer(full,TrialImages.FULL_SHA,4096,244);
        error.next();error.receive(new byte[]{(byte)0xab,7,0x15,0});
        check(error.phase()==TrialTransfer.FAILED && error.next()==null,"Error reply did not stop update");
        try(BufferedWriter log=Files.newBufferedWriter(Paths.get(args[1]))){run(full,TrialImages.FULL_SHA,4096,190,log);}
        try(BufferedWriter log=Files.newBufferedWriter(Paths.get(args[2]))){run(stock,TrialImages.STOCK_SHA,4096,190,log);}
        System.out.println("PASS: "+checks+" transfer checks;18packet/buffer combinations, fixed image hashes, exact normal-area data, sequence, readback, rejection and no automatic finalization retry");
    }
}
