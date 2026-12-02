package local.d11.inspector;
import java.io.*;
import local.d11.wizard.PatchCore;

/** Compatibility entry point for the frozen snapshot store; no vendor asset. */
public final class FirmwareCheck {
 private FirmwareCheck(){}
 public static byte[] readBounded(InputStream in,int limit)throws IOException{return PatchCore.bounded(in,limit);}
}
