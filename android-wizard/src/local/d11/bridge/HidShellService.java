package local.d11.bridge;

import android.os.*;
import java.io.*;
import java.lang.Process;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Shizuku UserService. Only a fixed gamepad descriptor and reports are accepted. */
public final class HidShellService extends Binder {
    public static final String TOKEN="local.d11.bridge.HidShell";
    public static final int START=1, REPORT=2, STOP=3, DIAGNOSTICS=4, DESTROY=16777115;
    private Process child;
    private BufferedWriter input;
    private final StringBuilder output=new StringBuilder();
    private int owner=-1;
    public HidShellService() {attachInterface(null,TOKEN);}
    private synchronized void open() throws IOException {
        closeChild();
        synchronized(output){output.setLength(0);}
        child=new ProcessBuilder("/system/bin/hid","-").redirectErrorStream(true).start();
        final Process current=child;
        Thread reader=new Thread(()-> {
            try(BufferedReader r=new BufferedReader(new InputStreamReader(current.getInputStream(),StandardCharsets.UTF_8))) {
                String line;while((line=r.readLine())!=null) synchronized(output) {
                    output.append(line).append('\n');if(output.length()>12000)output.delete(0,output.length()-8000);
                }
            }catch(IOException ignored){}
        },"d11-hid-output");reader.setDaemon(true);reader.start();
        input=new BufferedWriter(new OutputStreamWriter(child.getOutputStream(),StandardCharsets.UTF_8));
        input.write(GamepadReport.registerJson());input.newLine();input.flush();
    }
    private synchronized void report(byte[] p) throws IOException {
        if(child==null || !child.isAlive() || input==null) throw new IOException("Android hid process is not running");
        input.write(GamepadReport.reportJson(p));input.newLine();input.flush();
    }
    private synchronized void closeChild() {
        try {
            if(input!=null) {
                input.write(GamepadReport.reportJson(GamepadReport.neutral()));input.newLine();input.flush();input.close();
            }
        }catch(IOException ignored){}
        input=null;
        if(child!=null) {
            try{if(!child.waitFor(300,TimeUnit.MILLISECONDS))child.destroy();}catch(InterruptedException e){Thread.currentThread().interrupt();child.destroy();}
            child=null;
        }
    }
    @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags) throws RemoteException {
        if(code==INTERFACE_TRANSACTION){reply.writeString(TOKEN);return true;}
        if(code==DESTROY){closeChild();if(reply!=null)reply.writeNoException();new Handler(Looper.getMainLooper()).post(()->System.exit(0));return true;}
        data.enforceInterface(TOKEN);
        int caller=Binder.getCallingUid();
        synchronized(this){if(owner<0)owner=caller;if(owner!=caller)throw new SecurityException("Unexpected service caller");}
        try {
            switch(code) {
                case START:open();break;
                case REPORT:report(data.createByteArray());break;
                case STOP:closeChild();break;
                case DIAGNOSTICS:
                    reply.writeNoException();synchronized(output){reply.writeString("uid="+android.os.Process.myUid()+" hidAlive="+(child!=null&&child.isAlive())+"\n"+output);}return true;
                default:return super.onTransact(code,data,reply,flags);
            }
            reply.writeNoException();return true;
        }catch(Exception e){reply.writeException(new IllegalStateException(e.toString()));return true;}
    }
}
