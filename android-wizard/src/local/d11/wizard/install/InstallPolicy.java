package local.d11.wizard.install;
public final class InstallPolicy {
 public static int classify(boolean original,boolean nativeImage,boolean marker){return original&&!nativeImage&&!marker?1:nativeImage&&!original&&marker?2:0;}
 public static boolean mayWrite(int operation,int current){return operation==1&&current==1||operation==2&&current==2;}
 public static byte[] bootQuery(int block){if(block<0||block>=5)throw new IllegalArgumentException("Only the five fixed boot-code checks are allowed");int at=0x1000+block*4096,n=Math.min(4096,0x5aaa-at);byte[] p=new byte[14];p[0]=(byte)0xba;p[1]=0x14;TrialTransfer.put32(p,2,at);TrialTransfer.put32(p,6,n);return p;}
 private InstallPolicy(){}
}
