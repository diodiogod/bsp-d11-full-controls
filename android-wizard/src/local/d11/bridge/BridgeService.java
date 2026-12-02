package local.d11.bridge;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.input.InputManager;
import android.os.*;
import android.view.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import rikka.shizuku.Shizuku;
import local.d11.wizard.*;

/** Keeps the BLE raw stream and temporary UHID controller alive across apps. */
public final class BridgeService extends Service {
    public static final String ACTION_STOP="local.d11.bridge.STOP";
    private static final UUID SERVICE=UUID.fromString("94990001-1111-6666-8888-0123456789ab"),
        WRITE=UUID.fromString("94990002-1111-6666-8888-0123456789ab"),
        NOTIFY=UUID.fromString("94990003-1111-6666-8888-0123456789ab"),
        INFO=UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb"),
        MAKER=UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb"),
        CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private HandlerThread thread;
    private Handler work;
    private final Handler main=new Handler(Looper.getMainLooper());
    private InputManager inputs;
    private Shizuku.UserServiceArgs userArgs;
    private IBinder shell;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writer,notifier;
    private final ArrayDeque<byte[]> writes=new ArrayDeque<>();
    private boolean booted,stopping,cleaned,virtualReady,armed,writeBusy,firstWrite;
    private int virtualId=-1;
    private long writeStarted,lastRaw,lastShellCheck;
    private byte[] previous=GamepadReport.neutral();
    private final Set<Integer> unknownCodes=new HashSet<>();

    @Override public void onCreate() {
        super.onCreate();
        thread=new HandlerThread("D11 bridge");thread.start();work=new Handler(thread.getLooper());
        inputs=getSystemService(InputManager.class);
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("d11","D11 controller",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id) {
        if(intent!=null && ACTION_STOP.equals(intent.getAction())) {work.post(()->finish("Stopped"));return START_NOT_STICKY;}
        if(!booted) {
            if(!WizardJobs.acquire("bridge",this)){stopSelf();return START_NOT_STICKY;}
            booted=true;
            Intent open=new Intent(this,local.d11.wizard.MainActivity.class);
            PendingIntent activity=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,BridgeService.class).setAction(ACTION_STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,"d11").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("D11 Extra Buttons").setContentText("Controller bridge active. Tap to view or stop.")
                .setOngoing(true).setContentIntent(activity).addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
            startForeground(1,n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            work.post(this::begin);
        }
        return START_NOT_STICKY;
    }
    private void begin() {
        BridgeLog.frames=BridgeLog.rear1=BridgeLog.rear2=BridgeLog.frameworkC=BridgeLog.frameworkZ=0;
        BridgeLog.running=false;BridgeLog.state("Starting virtual controller...");
        try {
            WizardDevices.requireNoTemporary();
            if(!Shizuku.pingBinder() || Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) throw new IllegalStateException("Start Shizuku and allow this app first");
            inputs.registerInputDeviceListener(inputListener,work);
            userArgs=new Shizuku.UserServiceArgs(new ComponentName(this,HidShellService.class))
                .daemon(false).tag("d11-wizard-hid").version(1).processNameSuffix("d11_hid");
            Shizuku.addBinderDeadListener(shizukuDead);
            Shizuku.bindUserService(userArgs,shellConnection);
            work.postDelayed(()->{if(!virtualReady&&!stopping)finish("Virtual controller setup timed out");},12000);
        } catch(Exception e){finish("Start failed: "+e.getMessage());}
    }
    private final Shizuku.OnBinderDeadListener shizukuDead=()->work.post(()->finish("Shizuku stopped"));
    private final ServiceConnection shellConnection=new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name,IBinder binder) {work.post(()->{
            if(stopping)return;
            shell=binder;
            try {
                transact(HidShellService.START,null);
                BridgeLog.note("Shizuku shell service connected; "+diagnostics());
                for(int id:inputs.getInputDeviceIds())checkVirtualDevice(id);
            }catch(Exception e){finish("Cannot create virtual gamepad: "+e.getMessage());}
        });}
        @Override public void onServiceDisconnected(ComponentName name) {work.post(()->{if(!stopping)finish("Virtual controller service disconnected");});}
    };
    private final InputManager.InputDeviceListener inputListener=new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id){checkVirtualDevice(id);}
        @Override public void onInputDeviceChanged(int id){checkVirtualDevice(id);}
        @Override public void onInputDeviceRemoved(int id){if(id==virtualId&&!stopping)finish("Virtual controller was removed");}
    };
    private void checkVirtualDevice(int id) {
        if(stopping||virtualReady||shell==null)return;
        InputDevice d=inputs.getInputDevice(id);
        if(d==null||!GamepadReport.NAME.equals(d.getName())||d.getVendorId()!=GamepadReport.VID||d.getProductId()!=GamepadReport.PID)return;
        boolean[] keys=d.hasKeys(KeyEvent.KEYCODE_BUTTON_C,KeyEvent.KEYCODE_BUTTON_Z);
        BridgeLog.note("Virtual input id="+id+" sources="+Integer.toHexString(d.getSources())+" C="+keys[0]+" Z="+keys[1]);
        if(!keys[0]||!keys[1]){finish("Android did not expose both extra C/Z buttons");return;}
        for(int axis:new int[]{MotionEvent.AXIS_X,MotionEvent.AXIS_Y,MotionEvent.AXIS_Z,MotionEvent.AXIS_RZ}) {
            if(d.getMotionRange(axis)==null){finish("Android did not expose both analog sticks");return;}
        }
        virtualId=id;virtualReady=true;
        try {sendReport(GamepadReport.neutral());connectController();}
        catch(Exception e){finish("Controller setup failed: "+e.getMessage());}
    }
    private void connectController() {
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)throw new SecurityException("Nearby devices permission missing");
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager.getAdapter();
        if(adapter==null||!adapter.isEnabled())throw new IllegalStateException("Turn Bluetooth on");
        BluetoothDevice target=null;
        for(BluetoothDevice d:adapter.getBondedDevices())if("BSP-D11".equalsIgnoreCase(d.getName())&&d.getAddress().equals(WizardFiles.address(this))){target=d;break;}
        if(target==null)throw new IllegalStateException("Pair BSP-D11 in red mode in Android settings first");
        BridgeLog.state("Connecting to the D11...");
        gatt=target.connectGatt(this,false,gattCallback,BluetoothDevice.TRANSPORT_LE);
        work.postDelayed(()->{if(!armed&&!stopping)finish("D11 connection setup timed out");},18000);
    }
    private final BluetoothGattCallback gattCallback=new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){work.post(()->{
            if(g!=gatt||stopping)return;
            BridgeLog.note("GATT status="+status+" state="+state);
            if(status==0&&state==BluetoothProfile.STATE_CONNECTED){if(!g.discoverServices())finish("Cannot discover D11 services");}
            else if(state==BluetoothProfile.STATE_DISCONNECTED||status!=0)finish("D11 disconnected (GATT "+status+")");
        });}
        @Override public void onServicesDiscovered(BluetoothGatt g,int status){work.post(()->{
            if(g!=gatt||stopping)return;
            BluetoothGattService s=g.getService(SERVICE),info=g.getService(INFO);
            if(status!=0||s==null||info==null){finish("Expected red-mode D11 services are missing");return;}
            writer=s.getCharacteristic(WRITE);notifier=s.getCharacteristic(NOTIFY);
            BluetoothGattCharacteristic maker=info.getCharacteristic(MAKER);
            if(writer==null||notifier==null||maker==null||!g.readCharacteristic(maker))finish("Cannot read D11 manufacturer");
        });}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] v,int status){byte[] p=v==null?new byte[0]:v.clone();work.post(()->manufacturer(g,c,p,status));}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status){if(Build.VERSION.SDK_INT<33){byte[] v=c.getValue(),p=v==null?new byte[0]:v.clone();work.post(()->manufacturer(g,c,p,status));}}
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){work.post(()->{
            if(g!=gatt||stopping)return;
            if(status!=0){finish("Cannot subscribe to D11 input: "+status);return;}
            enqueue(GamepadReport.identityQuery());
        });}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){byte[] p=value.clone();work.post(()->received(g,p));}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){if(Build.VERSION.SDK_INT<33){byte[] p=c.getValue().clone();work.post(()->received(g,p));}}
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){work.post(()->{
            if(g!=gatt||stopping)return;
            writeBusy=false;
            if(status!=0){finish("D11 diagnostic write failed: "+status);return;}
            drain();
        });}
    };
    private void manufacturer(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int result) {
        if(g!=gatt||stopping||!MAKER.equals(c.getUuid()))return;
        String maker=new String(value,StandardCharsets.UTF_8);BridgeLog.note("Manufacturer="+maker);
        if(result!=0||!"ShanWan BM-769".equals(maker)){finish("Unexpected controller manufacturer");return;}
        BluetoothGattDescriptor cccd=notifier.getDescriptor(CCCD);
        if(cccd==null||!g.setCharacteristicNotification(notifier,true)){finish("Cannot subscribe to D11 channel");return;}
        if(Build.VERSION.SDK_INT>=33){if(g.writeDescriptor(cccd,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)!=BluetoothStatusCodes.SUCCESS)finish("D11 notification subscription failed");}
        else {cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);if(!g.writeDescriptor(cccd))finish("D11 notification subscription failed");}
    }
    private void enqueue(byte[] p){writes.add(p);drain();}
    private void drain() {
        if(stopping||gatt==null||writer==null||writeBusy||writes.isEmpty())return;
        byte[] p=writes.remove();int result;
        if(Build.VERSION.SDK_INT>=33)result=gatt.writeCharacteristic(writer,p,BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        else{writer.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);writer.setValue(p);result=gatt.writeCharacteristic(writer)?0:-1;}
        if(result!=0){finish("D11 write request failed: "+result);return;}
        writeBusy=true;writeStarted=SystemClock.elapsedRealtime();
        if(armed&&!firstWrite){firstWrite=true;BridgeLog.note("Diagnostic refresh started");}
    }
    private void received(BluetoothGatt g,byte[] p) {
        if(g!=gatt||stopping)return;
        if(p.length>=3&&p[0]==0x10&&p[2]==3) {
            if(!GamepadReport.supported(p)){finish("Bridge supports D11 firmware 3.13 only");return;}
            if(!armed){armed=true;g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);BridgeLog.state("Connected. Press a controller button to begin.");work.post(pulse);}
            return;
        }
        if(!armed||!GamepadReport.isRaw(p))return;
        try {
            byte[] report=GamepadReport.fromRaw(p);
            lastRaw=SystemClock.elapsedRealtime();BridgeLog.frames++;
            if((report[6]&4)!=0)BridgeLog.rear1++;
            if((report[6]&32)!=0)BridgeLog.rear2++;
            if(!BridgeLog.running){BridgeLog.running=true;BridgeLog.state("Running");BridgeLog.detail="M1 = BUTTON_C; M2 = BUTTON_Z. Open your emulator to bind them.";}
            if(!Arrays.equals(previous,report)){sendReport(report);previous=report;}
        }catch(Exception e){finish("Input forwarding failed: "+e.getMessage());}
    }
    private final Runnable pulse=new Runnable(){@Override public void run(){
        if(stopping||!armed)return;
        long now=SystemClock.elapsedRealtime();
        try {
            if(writeBusy&&now-writeStarted>2000){finish("D11 write completion timed out");return;}
            if(!writeBusy&&writes.isEmpty())enqueue(GamepadReport.diagnostic(true));
            if(lastRaw!=0&&now-lastRaw>1000&&!Arrays.equals(previous,GamepadReport.neutral())) {
                sendReport(GamepadReport.neutral());previous=GamepadReport.neutral();BridgeLog.note("Input timeout: released all virtual controls");
            }
            if(now-lastShellCheck>3000){lastShellCheck=now;String d=diagnostics();if(d.contains("hidAlive=false")){finish("Android virtual controller process stopped: "+d);return;}}
            work.postDelayed(this,200);
        }catch(Exception e){finish("Bridge stopped: "+e.getMessage());}
    }};
    private void transact(int code,byte[] p)throws RemoteException {
        if(shell==null)throw new IllegalStateException("No virtual controller service");
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{data.writeInterfaceToken(HidShellService.TOKEN);if(p!=null)data.writeByteArray(p);if(!shell.transact(code,data,reply,0))throw new IllegalStateException("Unsupported virtual controller request");reply.readException();}
        finally{data.recycle();reply.recycle();}
    }
    private void sendReport(byte[] p)throws RemoteException {transact(HidShellService.REPORT,p);}
    private String diagnostics() {
        if(shell==null)return "Shell service unavailable";
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{data.writeInterfaceToken(HidShellService.TOKEN);shell.transact(HidShellService.DIAGNOSTICS,data,reply,0);reply.readException();return reply.readString();}
        catch(Exception e){return "Shell diagnostics failed: "+e;}
        finally{data.recycle();reply.recycle();}
    }
    private void finish(String message) {
        if(stopping)return;stopping=true;BridgeLog.running=false;BridgeLog.state(message);
        cleanup();main.post(()->{stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();});
    }
    private void cleanup() {
        if(cleaned)return;
        if(!stopping)BridgeLog.state("Stopped");
        cleaned=true;stopping=true;BridgeLog.running=false;
        work.removeCallbacksAndMessages(null);
        if(shell!=null){BridgeLog.note(diagnostics());try{sendReport(GamepadReport.neutral());transact(HidShellService.STOP,null);}catch(Exception e){BridgeLog.note("Virtual cleanup: "+e.getMessage());}shell=null;}
        if(gatt!=null){
            try{
                if(armed&&writer!=null){byte[] off=GamepadReport.diagnostic(false);if(Build.VERSION.SDK_INT>=33)gatt.writeCharacteristic(writer,off,BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);else{writer.setValue(off);gatt.writeCharacteristic(writer);}}
                gatt.disconnect();gatt.close();
            }catch(Exception e){BridgeLog.note("Bluetooth cleanup: "+e.getMessage());}
            gatt=null;
        }
        try{inputs.unregisterInputDeviceListener(inputListener);}catch(Exception ignored){}
        Shizuku.removeBinderDeadListener(shizukuDead);
        if(userArgs!=null)try{Shizuku.unbindUserService(userArgs,shellConnection,true);}catch(Exception e){BridgeLog.note("Shizuku cleanup: "+e.getMessage());}
        BridgeLog.note("Cleanup requested: virtual controls released, HID closed, diagnostic refresh stopped");WizardJobs.release(this);
    }
    @Override public void onTaskRemoved(Intent rootIntent){work.post(()->finish("Stopped when app was dismissed"));super.onTaskRemoved(rootIntent);}
    @Override public void onDestroy(){
        CountDownLatch done=new CountDownLatch(1);work.post(()->{cleanup();done.countDown();});
        try{done.await(1000,TimeUnit.MILLISECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        thread.quitSafely();super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
