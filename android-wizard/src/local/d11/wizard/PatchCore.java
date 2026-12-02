package local.d11.wizard;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Pure Java counterpart of the verified offline patcher. No Android/device I/O. */
public final class PatchCore {
 public static final int SIZE=0x70000,START=0x6000,END=0x35b0c,LENGTH=END-START,MAX_ZIP=2*1024*1024;
 public static final int[][] RECORDS={{0x8030,0x8036},{0x8113,0x8119}};
 public static final byte[] MARKER=hex("1014f1c101041404443131463230323600000000");
 private final Map<String,Object> profile;private final String profileSha;
 public static final class Snapshot {
  public final byte[] raw,archive;public final String binding;
  Snapshot(byte[] r,byte[] a,String b){raw=r;archive=a;binding=b;}
 }
 public static final class Prepared {
  public final Snapshot source;public final byte[] original,nativeImage,recordA,recordB;public final String planHash,profileId;
  Prepared(Snapshot s,byte[] p,String id,String profileHash){source=s;original=Arrays.copyOfRange(s.raw,START,END);nativeImage=p;recordA=Arrays.copyOfRange(s.raw,0x8030,0x8036);recordB=Arrays.copyOfRange(s.raw,0x8113,0x8119);profileId=id;
   planHash=sha((sha(s.archive)+":"+sha(original)+":"+sha(p)+":"+profileHash).getBytes(StandardCharsets.UTF_8));}
 }
 public PatchCore(byte[] recipe,String expectedSha)throws IOException{
  check(sha(recipe).equals(expectedSha),"The built-in patch recipe failed its integrity check");profile=StrictJson.object(StrictJson.read(recipe));profileSha=expectedSha;
  check("d11_patch_profile_v1".equals(profile.get("schema")),"Unsupported profile");
  check(n("snapshot_bytes")==SIZE&&n("application_start")==START&&n("application_end_exclusive")==END&&n("block_bytes")==4096,"Unexpected patch bounds");
  List<Object> ranges=StrictJson.list(profile.get("preserved_record_ranges"));check(ranges.size()==2,"Unexpected record scope");
  for(int i=0;i<2;i++){List<Object> r=StrictJson.list(ranges.get(i));check(r.size()==2&&StrictJson.number(r.get(0))==RECORDS[i][0]&&StrictJson.number(r.get(1))==RECORDS[i][1],"Unexpected unit record range");}
  int previous=START,total=0;
  for(Object v:StrictJson.list(profile.get("patches"))){Map<String,Object> p=StrictJson.object(v);int at=StrictJson.number(p.get("raw_offset"));byte[] data=hex(StrictJson.string(p.get("replacement_hex")));
   check(data.length>0&&at>=previous&&at<=END-data.length,"Overlapping or out-of-range patch");for(int[] r:RECORDS)check(at+data.length<=r[0]||at>=r[1],"Patch would change unit records");previous=at+data.length;total+=data.length;
   check(StrictJson.string(p.get("before_sha256")).matches("[0-9a-f]{64}"),"Invalid preimage hash");}
  check(total==2361&&n("changed_bytes")==2361,"Unexpected patch size");
 }
 private int n(String key)throws IOException{return StrictJson.number(profile.get(key));}
 private String text(String key)throws IOException{return StrictJson.string(profile.get(key));}
 public static byte[] bounded(InputStream in,int limit)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(n>limit-out.size())throw new IOException("File exceeds the size limit");out.write(b,0,n);}return out.toByteArray();}
 public Snapshot snapshot(byte[] archive)throws IOException{
  check(archive.length<=MAX_ZIP,"Backup is too large");zipDirectory(archive);Map<String,byte[]> files=new LinkedHashMap<>();
  try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(archive))){ZipEntry e;while((e=zip.getNextEntry())!=null){String name=e.getName();check(!files.containsKey(name)&&(name.equals("manifest.json")||name.equals("flash-range.bin")),"Backup has duplicate or unexpected files");
    check(!e.isDirectory(),"Backup contains a directory");files.put(name,bounded(zip,name.equals("manifest.json")?65536:SIZE));zip.closeEntry();check(files.size()<=2,"Unexpected backup contents");}}
  catch(ZipException e){throw new IOException("The backup ZIP is damaged",e);}
  check(files.size()==2,"Use a complete D11 backup ZIP");byte[] raw=files.get("flash-range.bin");check(raw.length==SIZE,"Backup data is incomplete");
  Map<String,Object> m=StrictJson.object(StrictJson.read(files.get("manifest.json")));check("d11_readback_snapshot_v1".equals(m.get("format")),"Unsupported backup format");
  String[] integer={"scope_start","scope_end_exclusive","verified_start","verified_end_exclusive","verified_bytes","unverified_prefix_bytes","unverified_suffix_bytes"};int[] expected={0,SIZE,0,SIZE,SIZE,0,0};
  for(int i=0;i<integer.length;i++)check(StrictJson.number(m.get(integer[i]))==expected[i],"Backup does not cover every required byte");
  for(String k:new String[]{"metadata_gate_known","low_metadata_readable","range_finished","entire_stock_file_range_read"})check(Boolean.TRUE.equals(m.get(k)),"Backup is not complete: "+k);
  check(sha(raw).equals(m.get("data_file_sha256"))&&sha(raw).equals(m.get("verified_range_sha256")),"Backup file hash does not match its saved data");
  String binding=StrictJson.string(m.get("device_binding_sha256"));check(binding.matches("[0-9a-f]{64}"),"Backup has no device binding");return new Snapshot(raw,archive.clone(),binding);
 }
 public String inspect(Snapshot source)throws IOException{
  byte[] raw=source.raw;check(raw.length==SIZE,"Incomplete snapshot");check(Arrays.equals(Arrays.copyOf(raw,5),hex(text("normal_boot_header_hex"))),"Normal boot metadata differs");
  check(sha(Arrays.copyOfRange(raw,n("boot_code_start"),n("boot_code_end_exclusive"))).equals(text("boot_code_sha256")),"This controller has a different loader");
  for(int i=0;i<0x30000;i++)check(raw[0x40000+i]==raw[i],"The readback layout differs from the supported profile");
  byte[] a=Arrays.copyOfRange(raw,0x8030,0x8036),b=Arrays.copyOfRange(raw,0x8113,0x8119);check(Arrays.equals(a,b)&&!all(a,0)&&!all(a,255),"Unit records are different or placeholders");
  check(((raw[0x847b]&255)|((raw[0x847c]&255)<<8)|((raw[0x847d]&255)<<16))==LENGTH,"Application length differs");
  String fingerprint=normalized(raw),kind;
  if(fingerprint.equals(text("normalized_stock_application_sha256")))kind="stock";
  else if(fingerprint.equals(text("normalized_native_application_sha256")))kind="native";
  else throw new IOException("This firmware does not match the supported profile. Nothing has been changed.");
  validateLayout(raw);return kind;
 }
 public Prepared prepare(Snapshot source)throws IOException{
  Snapshot verified=snapshot(source.archive);check(Arrays.equals(verified.raw,source.raw)&&verified.binding.equals(source.binding),"Backup object changed");
  check(inspect(verified).equals("stock"),"Full controls are already installed. Use an original backup for restoration.");byte[] out=verified.raw.clone();
  for(Object v:StrictJson.list(profile.get("patches"))){Map<String,Object> p=StrictJson.object(v);int at=StrictJson.number(p.get("raw_offset"));byte[] data=hex(StrictJson.string(p.get("replacement_hex")));
   check(sha(Arrays.copyOfRange(verified.raw,at,at+data.length)).equals(p.get("before_sha256")),"Patch source bytes differ");System.arraycopy(data,0,out,at,data.length);}
  check(normalized(out).equals(text("normalized_native_application_sha256")),"Prepared firmware failed its final fingerprint check");int changed=0;
  for(int i=0;i<SIZE;i++)if(out[i]!=verified.raw[i]){check(i>=START&&i<END,"Change outside the application");changed++;}
  check(changed==2361,"Unexpected edit count");for(int[] r:RECORDS)check(Arrays.equals(Arrays.copyOfRange(out,r[0],r[1]),Arrays.copyOfRange(verified.raw,r[0],r[1])),"Unit data changed");
  validateLayout(out);return new Prepared(verified,Arrays.copyOfRange(out,START,END),text("id"),profileSha);
 }
 private static boolean all(byte[] b,int v){for(byte x:b)if((x&255)!=v)return false;return true;}
 private static int u16(byte[] b,int at)throws IOException{check(at>=0&&at<=b.length-2,"Truncated ZIP");return (b[at]&255)|((b[at+1]&255)<<8);}
 private static void zipDirectory(byte[] data)throws IOException{
  // Inspector exports are small, standard two-entry ZIPs, without ZIP64/comments.
  // Validate the central directory too: ZipInputStream alone accepts a truncated ZIP.
  int end=data.length-22;check(end>=0&&u32(data,end)==0x06054b50L,"Backup ZIP is incomplete");
  check(u16(data,end+4)==0&&u16(data,end+6)==0&&u16(data,end+8)==2&&u16(data,end+10)==2&&u16(data,end+20)==0,"Unsupported ZIP directory");
  long size=u32(data,end+12),start=u32(data,end+16);check(start>=0&&size>=0&&start+size==end,"Invalid ZIP directory bounds");int at=(int)start;Set<String> names=new HashSet<>();
  for(int i=0;i<2;i++){
   check(u32(data,at)==0x02014b50L&&at<=end-46,"Invalid ZIP entry");int flags=u16(data,at+8),method=u16(data,at+10),len=u16(data,at+28),extra=u16(data,at+30),comment=u16(data,at+32);
   check((flags&1)==0&&(method==0||method==8),"Encrypted or unsupported ZIP entry");check(at+46L+len+extra+comment<=end,"Truncated ZIP entry");
   String name=new String(data,at+46,len,StandardCharsets.UTF_8);check(names.add(name)&&(name.equals("manifest.json")||name.equals("flash-range.bin")),"Unexpected ZIP file");
   long local=u32(data,at+42),uncompressed=u32(data,at+24);check(local>=0&&local<start&&local<=data.length-30,"Invalid local ZIP pointer");int p=(int)local;
   check(u32(data,p)==0x04034b50L&&u16(data,p+6)==flags&&u16(data,p+8)==method,"ZIP headers disagree");int localLen=u16(data,p+26),localExtra=u16(data,p+28);
   check(p+30L+localLen+localExtra<=start&&new String(data,p+30,localLen,StandardCharsets.UTF_8).equals(name),"ZIP filenames disagree");
   check(p+30L+localLen+localExtra+u32(data,at+20)<=start,"ZIP compressed data exceeds entry bounds");
   check(name.equals("manifest.json")?uncompressed<=65536:uncompressed==SIZE,"Unexpected backup member size");at+=46+len+extra+comment;
  }
  check(at==end,"Extra ZIP directory data");
 }
 private static String normalized(byte[] raw){byte[] b=Arrays.copyOfRange(raw,START,END);for(int[] r:RECORDS)Arrays.fill(b,r[0]-START,r[1]-START,(byte)0);return sha(b);}
 public static byte[] analysis(byte[] raw){byte[] out=new byte[raw.length];for(int i=0;i<raw.length-4;i+=4)for(int j=0;j<4;j++)out[i+j]=raw[i+4-j];System.arraycopy(raw,raw.length-3,out,out.length-4,3);out[out.length-1]=(byte)255;return out;}
 private static long u32(byte[] a,int at)throws IOException{check(at>=0&&at<=a.length-4,"Layout pointer outside data");return (a[at]&255L)|((a[at+1]&255L)<<8)|((a[at+2]&255L)<<16)|((a[at+3]&255L)<<24);}
 private static void eq(byte[] a,int at,String expected)throws IOException{byte[] b=hex(expected);check(at>=0&&at<=a.length-b.length,"Anchor outside data");for(int i=0;i<b.length;i++)check(a[at+i]==b[i],"Independent layout anchor differs");}
 private static void validateLayout(byte[] raw)throws IOException{
  byte[] a=analysis(raw);int base=0x8fbc;check(u32(a,base)==0x100177c0L&&u32(a,base+4)==0xc1,"Vector table differs");check(u32(a,base+0xe0)==0x1001,"Reset anchor differs");eq(a,base+0x1000,"00f002f8");
  int table=(int)u32(a,base+0x103c)+0x103c,end=(int)u32(a,base+0x1040)+0x103c;check(table==0x2bb40&&end-table==32,"Scatter pointers differ");
  long[] values={0x2bb60,0x10010010L,0x1924,0x251fa,0x2c6d0,0x10011934L,0x4474,0x1044};for(int i=0;i<8;i++)check(u32(a,base+table+i*4)==values[i],"Scatter contents differ");
  eq(a,base+0x251fa,"70b58d18");eq(a,base+0x1044,"00230024");eq(a,base+0x26fe2,"2a074253502d443131");
  eq(raw,0x1f4a,"aa555a3b");byte[] boot=new byte[0x3b5c];for(int i=0;i<boot.length;i+=4)for(int j=0;j<4;j++)boot[i+j]=raw[0x1f4e+i+3-j];
  long[] vectors={0x1001b640L,0x12d1,0x12e9,0x12e9};for(int i=0;i<4;i++)check(u32(boot,i*4)==vectors[i],"Loader vectors differ");eq(boot,0xc0,"0348854603f044fc");eq(boot,0x12d0,"064800680078012801d0");
  check(u32(boot,0x12f0)==0xc1&&u32(boot,0x12f4)==0x271&&u32(boot,0xcc)==0x271&&u32(boot,0xd0)==0x1001b640L,"Loader reset literals differ");
  eq(boot,0x3950,"064c0125064e");check(u32(boot,0x396c)==0x3a4c&&u32(boot,0x3970)==0x3a6c,"Loader scatter pointers differ");
  long[] scatter={0x3a6c,0x10010000L,0x1fc,0x3974,0x3b58,0x100101fcL,0x24e4,0x39f4};for(int i=0;i<8;i++)check(u32(boot,0x3a4c+i*4)==scatter[i],"Loader scatter differs");eq(boot,0x3974,"70b58c18");eq(boot,0x39f4,"002001e0");
 }
 public static void check(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
 public static String sha(byte[] data){try{byte[] digest=MessageDigest.getInstance("SHA-256").digest(data);StringBuilder s=new StringBuilder();for(byte b:digest)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
 public static byte[] hex(String s){if(s==null||s.length()%2!=0||!s.matches("[0-9a-fA-F]*"))throw new IllegalArgumentException("Invalid hex data");byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}
}
