package local.d11.wizard;
import android.content.Context;
import java.io.*;
import local.d11.inspector.SnapshotStore;

public final class WizardFiles {
 public static String address(Context c){return c.getSharedPreferences("wizard",0).getString("address","");}
 public static String token(Context c){String a=address(c);return a.isEmpty()?"":SnapshotStore.token(a);}
 public static File snapshotDir(Context c,String token)throws IOException{PatchCore.check(token.matches("[0-9a-f]{64}"),"Select a controller first");return new File(new File(c.getFilesDir(),"readback"),token);}
 public static File ownerDir(Context c)throws IOException{String t=token(c);PatchCore.check(t.matches("[0-9a-f]{64}"),"Select a controller first");File d=new File(new File(c.getFilesDir(),"owners"),t);if(!d.exists()&&!d.mkdirs())throw new IOException("Cannot create private backup folder");return d;}
 private WizardFiles(){}
}
