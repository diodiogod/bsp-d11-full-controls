package local.d11.wizard;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import local.d11.inspector.*;

/** Owner-local immutable original backup. Prepared bytes are recomputed on load. */
public final class OwnerStore {
 public static PatchCore core(Context c)throws IOException{try(InputStream in=c.getAssets().open("patch-profile.json")){return new PatchCore(PatchCore.bounded(in,131072),ProfileInfo.SHA256);}}
 public static boolean exists(Context c){try{return new File(WizardFiles.ownerDir(c),"backup.zip").isFile();}catch(IOException e){return false;}}
 public static synchronized PatchCore.Prepared load(Context c)throws IOException{
  File f=new File(WizardFiles.ownerDir(c),"backup.zip");byte[] data;try(InputStream in=new FileInputStream(f)){data=PatchCore.bounded(in,PatchCore.MAX_ZIP);}PatchCore p=core(c);PatchCore.Snapshot s=p.snapshot(data);
  PatchCore.check(s.binding.equals(WizardFiles.token(c)),"This backup belongs to a different red-mode pairing");return p.prepare(s);
 }
 public static synchronized PatchCore.Prepared save(Context c,byte[] archive)throws IOException{
  PatchCore p=core(c);PatchCore.Snapshot source=p.snapshot(archive);PatchCore.check(source.binding.equals(WizardFiles.token(c)),"Select the red-mode controller that belongs to this backup");PatchCore.Prepared result=p.prepare(source);
  File f=new File(WizardFiles.ownerDir(c),"backup.zip");
  if(f.isFile()){PatchCore.Prepared old=load(c);PatchCore.check(Arrays.equals(old.source.raw,source.raw),"An original backup is already saved for this controller. It has been preserved; a different backup cannot replace it automatically.");return old;}
  AtomicFile file=new AtomicFile(f);FileOutputStream out=null;try{out=file.startWrite();out.write(archive);file.finishWrite(out);}catch(IOException|RuntimeException e){if(out!=null)file.failWrite(out);throw e;}
  PatchCore.Prepared saved=load(c);PatchCore.check(saved.planHash.equals(result.planHash),"Saved backup did not verify");return saved;
 }
 public static byte[] completedSnapshot(Context c)throws IOException{
  SnapshotStore store=new SnapshotStore(WizardFiles.snapshotDir(c,WizardFiles.token(c)));FlashSnapshot s=store.load(WizardFiles.token(c));
  PatchCore.check(s.rangeComplete()&&s.start()==0&&s.lowGateOpen(),"Backup is not complete yet");
  Map<String,Object> m=new LinkedHashMap<>();m.put("format","d11_readback_snapshot_v1");m.put("scope_start",0);m.put("scope_end_exclusive",FlashSnapshot.END);m.put("verified_start",s.start());m.put("verified_end_exclusive",s.cursor());m.put("verified_bytes",s.verifiedBytes());
  m.put("unverified_prefix_bytes",0);m.put("unverified_suffix_bytes",0);m.put("metadata_gate_known",true);m.put("low_metadata_readable",true);m.put("range_finished",true);m.put("entire_stock_file_range_read",true);
  m.put("device_binding_sha256",store.deviceToken());m.put("verified_range_sha256",store.verifiedSha256(s));m.put("data_file_sha256",store.fileSha256());m.put("full_chip_backup",false);m.put("physical_flash_capacity_verified",false);m.put("recovery_after_failed_boot_verified",false);m.put("firmware_update_package",false);
  ByteArrayOutputStream archive=new ByteArrayOutputStream();store.export(archive,new String(StrictJson.bytes(m),java.nio.charset.StandardCharsets.UTF_8));return archive.toByteArray();
 }
 public static boolean exported(Context c,PatchCore.Prepared plan){return c.getSharedPreferences("wizard",0).getString("exported."+WizardFiles.token(c),"").equals(PatchCore.sha(plan.source.archive));}
 public static void markExported(Context c,PatchCore.Prepared plan){c.getSharedPreferences("wizard",0).edit().putString("exported."+WizardFiles.token(c),PatchCore.sha(plan.source.archive)).apply();}
 private OwnerStore(){}
}
