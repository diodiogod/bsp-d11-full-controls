import local.d11.wizard.*;
import local.d11.wizard.install.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class WizardCoreTest {
 private static int checks;private static void ok(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 private interface Checked{void run()throws Exception;}
 private static void bad(Checked call,String message)throws Exception{checks++;try{call.run();}catch(IOException|IllegalArgumentException expected){return;}throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  Path recipe=Paths.get(args[0]),vectors=Paths.get(args[2]);String sha=args[1];byte[] profile=Files.readAllBytes(recipe);PatchCore core=new PatchCore(profile,sha);
  Map<String,Object> cases=StrictJson.object(StrictJson.read(Files.readAllBytes(vectors.resolve("cases.json"))));
  int good=0,rejected=0;
  for(Object value:StrictJson.list(cases.get("cases"))){Map<String,Object> c=StrictJson.object(value);String name=StrictJson.string(c.get("name"));byte[] zip=Files.readAllBytes(vectors.resolve(name+".zip"));String expected=StrictJson.string(c.get("expected"));
   if(expected.equals("reject")){bad(()->{PatchCore.Snapshot s=core.snapshot(zip);core.prepare(s);},name);rejected++;continue;}
   PatchCore.Snapshot source=core.snapshot(zip);ok(core.inspect(source).equals(expected),"classification "+name);
   if(expected.equals("native")){bad(()->core.prepare(source),"already native");continue;}
   PatchCore.Prepared p=core.prepare(source);byte[] expectedNative=Files.readAllBytes(vectors.resolve(name+".native"));
   ok(Arrays.equals(p.nativeImage,expectedNative),"Python/Java exact payload "+name);ok(Arrays.equals(p.original,Arrays.copyOfRange(source.raw,PatchCore.START,PatchCore.END)),"original bytes "+name);
   ok(Arrays.equals(p.source.archive,zip),"original archive "+name);for(int[] r:PatchCore.RECORDS)ok(Arrays.equals(Arrays.copyOfRange(p.nativeImage,r[0]-PatchCore.START,r[1]-PatchCore.START),Arrays.copyOfRange(source.raw,r[0],r[1])),"record preservation "+name);good++;
   if(name.equals("owner")){Files.write(vectors.resolve("java-native.bin"),p.nativeImage);Files.write(vectors.resolve("java-original.bin"),p.original);ok(p.planHash.length()==64,"plan hash");}
  }
  bad(()->new PatchCore(profile,"0000000000000000000000000000000000000000000000000000000000000000"),"recipe integrity");
  for(String json:new String[]{"{\"a\":1,\"a\":2}","{\"a\":null,\"a\":2}","{\"x\":NaN}","{\"x\":Infinity}","{} {}"})bad(()->StrictJson.read(json.getBytes("UTF-8")),"strict JSON");
  String unit=repeat('1'),plan=repeat('2');ConsentGate gate=new ConsentGate();
  for(int op=1;op<=2;op++){
   String t=gate.issue(op,unit,plan,1000);ok(gate.consume(t,op,unit,plan,2000),"valid final confirmation");ok(!gate.consume(t,op,unit,plan,2000),"one use");
   t=gate.issue(op,unit,plan,1000);ok(!gate.consume(t,op,unit,repeat('3'),2000),"wrong plan");
   t=gate.issue(op,unit,plan,1000);ok(!gate.consume(t,op,repeat('3'),plan,2000),"wrong unit");
   t=gate.issue(op,unit,plan,1000);ok(!gate.consume(t,3-op,unit,plan,2000),"wrong operation");
   t=gate.issue(op,unit,plan,1000);ok(!gate.consume(t,op,unit,plan,121001),"expired confirmation");
   t=gate.issue(op,unit,plan,1000);ok(!gate.consume(t,op,unit,plan,999),"clock earlier than issue");
  }
  bad(()->gate.issue(0,unit,plan,1000),"inspection cannot grant flash");bad(()->gate.issue(1,repeat('z'),plan,1000),"invalid unit");
  for(int flags=0;flags<8;flags++){int expected=flags==1?1:flags==6?2:0;ok(InstallPolicy.classify((flags&1)!=0,(flags&2)!=0,(flags&4)!=0)==expected,"image/marker policy");}
  for(int op=0;op<4;op++)for(int state=0;state<3;state++)ok(InstallPolicy.mayWrite(op,state)==(op==1&&state==1||op==2&&state==2),"write eligibility");
  for(int b=0;b<5;b++){byte[] q=InstallPolicy.bootQuery(b);ok(q.length==14&&q[0]==(byte)0xba&&q[1]==0x14,"boot query envelope");ok(TrialTransfer.get32(q,2)==0x1000+b*4096,"boot query address");ok(TrialTransfer.get32(q,6)==Math.min(4096,0x5aaa-(0x1000+b*4096)),"boot query length");ok(TrialTransfer.get32(q,10)==0,"boot query reserved");}
  bad(()->InstallPolicy.bootQuery(-1),"negative boot query");bad(()->InstallPolicy.bootQuery(5),"outside boot query");
  ok(WizardRules.decision(true,true,false,1,unit,unit,unit,plan,plan),"install decision admitted");
  ok(!WizardRules.decision(true,false,false,1,unit,unit,unit,plan,plan),"backup export required");ok(!WizardRules.decision(true,true,true,1,unit,unit,unit,plan,plan),"busy decision blocked");
  ok(!WizardRules.decision(true,true,false,0,unit,unit,unit,plan,plan),"unknown live image blocked");ok(!WizardRules.decision(true,true,false,1,repeat('3'),unit,unit,plan,plan),"selected-unit mismatch blocked");
  ok(!WizardRules.decision(true,true,false,1,unit,unit,unit,plan,repeat('3')),"new plan needs checks");
  Object a=new Object(),b=new Object();ok(WizardJobs.acquire("backup",a),"acquire");ok(!WizardJobs.acquire("install",b),"overlapping services");WizardJobs.release(b);ok(WizardJobs.busy(),"wrong release");WizardJobs.release(a);ok(!WizardJobs.busy(),"release");
  AdaptiveEta eta=new AdaptiveEta();ok(eta.remaining(0,0,10000)<0,"ETA unknown at start");long first=eta.remaining(30000,1000,10000);ok(first==270000,"measured ETA");
  eta.remaining(180000,1100,10000);long dense=eta.remaining(200000,1200,10000);ok(dense>first,"ETA adapts to slow data");ok(eta.remaining(1,1200,10000)<0,"new timing window");ok(eta.remaining(40000,10000,10000)==0,"finished ETA");
  InputChecks bridge=new InputChecks(false);bridge.key(98,true);bridge.key(98,false);ok(!bridge.complete(),"bridge M2 missing");bridge.key(101,true);bridge.key(101,false);ok(bridge.complete(),"bridge extras");
  InputChecks nativeChecks=new InputChecks(true);for(int k:new int[]{98,101,188,189}){nativeChecks.key(k,true);nativeChecks.key(k,false);}ok(!nativeChecks.complete(),"keys alone insufficient");
  nativeChecks.motion(new float[]{-1,-1,-1,-1},0,0);nativeChecks.motion(new float[]{1,1,1,1},.25f,.25f);nativeChecks.motion(new float[]{0,0,0,0},.5f,.5f);nativeChecks.motion(new float[]{0,0,0,0},1,1);nativeChecks.motion(new float[]{0,0,0,0},0,0);
  ok(nativeChecks.trigger(0)&&nativeChecks.trigger(1)&&nativeChecks.sticks(),"analog observation");nativeChecks.rumbleConfirmed=true;ok(!nativeChecks.complete(),"no fake rumble pass");nativeChecks.rumbleTestRequested=true;ok(nativeChecks.complete(),"native complete");
  InputChecks invalid=new InputChecks(true);invalid.motion(new float[]{Float.NaN,Float.NaN,Float.NaN,Float.NaN},Float.NaN,Float.NaN);ok(!invalid.sticks()&&!invalid.trigger(0),"non-finite motion rejected");
  System.out.println("PASS: "+checks+" wizard core checks; "+good+" accepted owner/synthetic snapshots; "+rejected+" rejected inputs; exact Python/Java output, one-use consent, service exclusion, adaptive ETA and physical-test gates");
 }
 private static String repeat(char c){char[] a=new char[64];Arrays.fill(a,c);return new String(a);}
}
