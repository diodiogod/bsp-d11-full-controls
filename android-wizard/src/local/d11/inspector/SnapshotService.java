package local.d11.inspector;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;
import org.json.*;
import local.d11.wizard.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Owns snapshot BLE, timers, wake lock and storage independently of the UI. */
public final class SnapshotService extends Service {
    public static final String ACTION_START="local.d11.inspector.READ",ACTION_PAUSE="local.d11.inspector.PAUSE";
    public static final String ADDRESS="address",ACTION_INSPECT="local.d11.wizard.INSPECT";
    private static final int NOTIFICATION=41;
    private HandlerThread thread;
    private Handler work;
    private PowerManager.WakeLock wake;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writer,notifier,otaWriter,otaNotify;
    private final ArrayDeque<Op> queue=new ArrayDeque<>();
    private final KeepAwakePulse pulse=new KeepAwakePulse();
    private final JSONArray events=new JSONArray();
    private final JSONObject info=new JSONObject();
    private FlashSnapshot snapshot;
    private SnapshotStore store;
    private final AdaptiveEta estimate=new AdaptiveEta();
    private boolean inspectOnly;
    private double millisecondsPerQuery=30;
    private long previousReply;
    private Op inFlight;
    private boolean booted,stopping,finished,makerVerified,identityVerified,statusReceived,statusQueued,waiting,onMayBeActive,cleanupSent;
    private int identityWrites,statusWrites,reads;
    private long started,operationAt,replyAt,lastPublish,lastCheckpoint,lastWake;
    private String token="",reason="Snapshot reader active";
    private static final int READ=1,SUBSCRIBE=2,IDENTITY=3,STATUS=4,KEEP=5,CHECKSUM=6,CLEANUP=7;
    private static final class Op {
        final int type;final BluetoothGattCharacteristic c;final byte[] bytes;
        Op(int type,BluetoothGattCharacteristic c,byte[] bytes){this.type=type;this.c=c;this.bytes=bytes;}
    }
    private static void put(JSONObject object,String key,Object value){try{object.put(key,value);}catch(JSONException e){throw new IllegalStateException(e);}}
    private void log(String text){
        if(events.length()>=160)events.remove(0);events.put(SystemClock.elapsedRealtime()+" "+text);
    }
    @Override public void onCreate(){
        super.onCreate();thread=new HandlerThread("D11 snapshot worker");thread.start();work=new Handler(thread.getLooper());
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("snapshot","D11 backup",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null){stopSelf();return START_NOT_STICKY;}
        if(ACTION_PAUSE.equals(intent.getAction())){work.post(()->stop("Snapshot paused. Verified progress is saved."));return START_NOT_STICKY;}
        if(booted || (!ACTION_START.equals(intent.getAction())&&!ACTION_INSPECT.equals(intent.getAction())))return START_NOT_STICKY;
        if(!WizardJobs.acquire("backup",this)){stopSelf();return START_NOT_STICKY;}inspectOnly=ACTION_INSPECT.equals(intent.getAction());
        booted=true;
        try {
            startForeground(NOTIFICATION,notification("Verifying D11 identity…",0),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"D11Inspector:Snapshot");
            wake.setReferenceCounted(false);wake.acquire(10*60*1000L);lastWake=SystemClock.elapsedRealtime();
            SnapshotStatus.running=true;
            String address=intent.getStringExtra(ADDRESS);work.post(()->begin(address));
        }catch(RuntimeException e){SnapshotStatus.state="Cannot start background reader: "+e.getMessage();SnapshotStatus.running=false;WizardJobs.release(this);stopSelf();}
        return START_NOT_STICKY;
    }
    private Notification notification(String text,int verified){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,local.d11.wizard.MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent pause=PendingIntent.getService(this,1,new Intent(this,SnapshotService.class).setAction(ACTION_PAUSE),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,"snapshot").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("D11 backup in progress").setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setProgress(snapshot==null?FlashSnapshot.END:FlashSnapshot.END-snapshot.start(),verified,snapshot==null)
            .addAction(new Notification.Action.Builder(null,"Pause",pause).build()).build();
    }
    private void begin(String address){
        started=SystemClock.elapsedRealtime();lastPublish=lastCheckpoint=started;
        put(info,"app_version","0.4");put(info,"events",events);put(info,"foreground_service",true);put(info,"flashing_implemented",false);
        put(info,"physical_flash_capacity_verified",false);put(info,"recovery_after_failed_boot_verified",false);
        try {
            if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)throw new SecurityException("Nearby devices permission missing");
            BluetoothAdapter adapter=getSystemService(BluetoothManager.class).getAdapter();
            if(adapter==null || !adapter.isEnabled())throw new IOException("Turn Bluetooth on");
            BluetoothDevice target=null;
            for(BluetoothDevice d:adapter.getBondedDevices())if(d.getAddress().equals(address) && "BSP-D11".equalsIgnoreCase(d.getName())){target=d;break;}
            if(target==null)throw new IOException("Use the same paired BSP-D11 in red mode");
            token=SnapshotStore.token(address);put(info,"device_binding_sha256",token);
            PatchCore.check(token.equals(WizardFiles.token(this)),"Controller selection changed; stopped");WizardDevices.requireNoTemporary();
            log("Connecting; saved data will be loaded without resetting progress");publish(true);
            gatt=target.connectGatt(this,false,callback,BluetoothDevice.TRANSPORT_LE);
            if(gatt==null)throw new IOException("Bluetooth connection could not start");
            work.post(health);
        }catch(Exception e){stop("Cannot start snapshot: "+e.getMessage());}
    }
    private final BluetoothGattCallback callback=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt g,int result,int state){work.post(()->{
            if(g!=gatt || stopping)return;log("GATT status="+result+" state="+state);
            if(result==0 && state==BluetoothProfile.STATE_CONNECTED){if(!g.discoverServices())stop("Service discovery could not start");}
            else if(result!=0 || state==BluetoothProfile.STATE_DISCONNECTED)stop("Controller disconnected. Verified progress saved; resume when it is on.");
        });}
        @Override public void onServicesDiscovered(BluetoothGatt g,int result){work.post(()->services(g,result));}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int result){byte[] p=value==null?new byte[0]:value.clone();work.post(()->read(g,c,p,result));}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int result){if(Build.VERSION.SDK_INT<33){byte[] v=c.getValue(),p=v==null?new byte[0]:v.clone();work.post(()->read(g,c,p,result));}}
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int result){work.post(()->completed(g,d.getCharacteristic(),true,result));}
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int result){work.post(()->completed(g,c,false,result));}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){byte[] p=value.clone();work.post(()->received(g,c,p));}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){if(Build.VERSION.SDK_INT<33){byte[] v=c.getValue();if(v!=null){byte[] p=v.clone();work.post(()->received(g,c,p));}}}
    };
    private void services(BluetoothGatt g,int result){
        if(g!=gatt || stopping)return;
        BluetoothGattService privateService=g.getService(ReadOnlyProtocol.privateUuid(true,1)),deviceInfo=g.getService(ReadOnlyProtocol.INFO),ota=g.getService(ReadOnlyProtocol.OTA_SERVICE);
        if(result!=0 || privateService==null || deviceInfo==null || ota==null){stop("Expected red-mode D11 services missing. Use the saved red pairing.");return;}
        writer=privateService.getCharacteristic(ReadOnlyProtocol.privateUuid(true,2));notifier=privateService.getCharacteristic(ReadOnlyProtocol.privateUuid(true,3));
        otaWriter=ota.getCharacteristic(ReadOnlyProtocol.OTA_WRITE);otaNotify=ota.getCharacteristic(ReadOnlyProtocol.OTA_NOTIFY);
        BluetoothGattCharacteristic maker=deviceInfo.getCharacteristic(ReadOnlyProtocol.MAKER);
        if(writer==null || notifier==null || otaWriter==null || otaNotify==null || maker==null){stop("Required D11 endpoints missing");return;}
        queue.add(new Op(READ,maker,null));queue.add(new Op(SUBSCRIBE,notifier,null));queue.add(new Op(IDENTITY,writer,ReadOnlyProtocol.identityQuery()));pump();
    }
    private void read(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] p,int result){
        if(g!=gatt || stopping || inFlight==null || inFlight.type!=READ || inFlight.c!=c)return;
        String maker=new String(p,StandardCharsets.UTF_8).replace("\u0000","").trim();
        makerVerified=result==0 && maker.equals("ShanWan BM-769");put(info,"manufacturer",maker);
        if(!makerVerified){stop("Manufacturer differs from tested D11; stopped before queries");return;}
        inFlight=null;pump();
    }
    private void pump(){
        if(finished || gatt==null || inFlight!=null)return;
        if(stopping){cleanup();return;}
        Op next=queue.poll();
        if(next==null && snapshot!=null && !waiting){
            if(snapshot.complete()){stop(snapshot.lowGateOpen()?"Snapshot range finished. Export the saved ZIP.":"Readable range finished; low boot-header area remains excluded. Export the ZIP.");return;}
            byte[] keep=pulse.next(SystemClock.elapsedRealtime());
            next=keep!=null?new Op(KEEP,writer,keep):new Op(CHECKSUM,otaWriter,snapshot.nextQuery());
        }
        if(next==null)return;
        inFlight=next;operationAt=SystemClock.elapsedRealtime();
        boolean accepted=false;
        try {
            if(next.type==READ)accepted=gatt.readCharacteristic(next.c);
            else if(next.type==SUBSCRIBE){
                BluetoothGattDescriptor d=next.c.getDescriptor(ReadOnlyProtocol.CCCD);
                if(d!=null && gatt.setCharacteristicNotification(next.c,true)){
                    if(Build.VERSION.SDK_INT>=33)accepted=gatt.writeDescriptor(d,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)==BluetoothStatusCodes.SUCCESS;
                    else{d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);accepted=gatt.writeDescriptor(d);}
                }
            }else accepted=write(next);
        }catch(RuntimeException e){log("Bluetooth operation: "+e.getMessage());}
        if(!accepted){inFlight=null;stop("Bluetooth operation could not start. Verified progress preserved.");}
    }
    /** This is the only service characteristic-write site. All routes are gated. */
    private boolean write(Op op){
        UUID service=op.c.getService().getUuid(),characteristic=op.c.getUuid();boolean allowed=false;
        if(op.type==IDENTITY)allowed=identityWrites==0 && ReadOnlyProtocol.allowedWrite(service,characteristic,op.bytes,makerVerified,false);
        if(op.type==STATUS)allowed=statusWrites==0 && ReadOnlyProtocol.allowedWrite(service,characteristic,op.bytes,makerVerified,identityVerified);
        if(op.type==KEEP)allowed=snapshot!=null && statusReceived && Arrays.equals(op.bytes,pulse.next(SystemClock.elapsedRealtime())) && KeepAwakePulse.allowed(service,characteristic,op.bytes,makerVerified,identityVerified);
        if(op.type==CLEANUP)allowed=Arrays.equals(op.bytes,KeepAwakePulse.disable()) && KeepAwakePulse.allowed(service,characteristic,op.bytes,makerVerified,identityVerified);
        if(op.type==CHECKSUM)allowed=snapshot!=null && !waiting && statusReceived && Arrays.equals(op.bytes,snapshot.nextQuery())
            && FlashSnapshot.allowedQuery(service,characteristic,op.bytes,makerVerified,identityVerified,true,snapshot.lowGateOpen());
        if(!allowed){log("Blocked a write outside the snapshot policy");return false;}
        int properties=op.c.getProperties();int type=(properties&BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)!=0?BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE:BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        boolean ok;
        if(Build.VERSION.SDK_INT>=33)ok=gatt.writeCharacteristic(op.c,op.bytes,type)==BluetoothStatusCodes.SUCCESS;
        else{op.c.setWriteType(type);op.c.setValue(op.bytes);ok=gatt.writeCharacteristic(op.c);}
        if(ok){
            if(op.type==IDENTITY)identityWrites++;
            if(op.type==STATUS)statusWrites++;
            if(op.type==KEEP && Arrays.equals(op.bytes,KeepAwakePulse.enable()))onMayBeActive=true;
            if(op.type==CHECKSUM){waiting=true;replyAt=SystemClock.elapsedRealtime();reads++;}
        }
        return ok;
    }
    private void completed(BluetoothGatt g,BluetoothGattCharacteristic c,boolean descriptor,int result){
        if(g!=gatt || inFlight==null || inFlight.c!=c || descriptor!=(inFlight.type==SUBSCRIBE))return;
        Op op=inFlight;inFlight=null;
        if(result!=0){if(stopping)finish();else stop("Bluetooth completion failed: "+result);return;}
        if(op.type==KEEP){
            pulse.completed(op.bytes,SystemClock.elapsedRealtime());
            if(Arrays.equals(op.bytes,KeepAwakePulse.disable())){onMayBeActive=false;log("Keep-awake on/off pulse completed; cycles="+pulse.cycles());}
        }
        if(op.type==CLEANUP){onMayBeActive=false;finish();return;}
        pump();
    }
    private void received(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] p){
        if(g!=gatt || stopping)return;
        if(c==notifier && identityWrites==1 && !statusQueued && ReadOnlyProtocol.isIdentityReply(p)){
            identityVerified=ReadOnlyProtocol.supportedIdentity(p);put(info,"identity_packet",ReadOnlyProtocol.hex(p));
            if(!identityVerified){stop("D11 firmware identity differs from tested3.13; no read or keep-awake commands sent");return;}
            statusQueued=true;queue.add(new Op(SUBSCRIBE,otaNotify,null));queue.add(new Op(STATUS,otaWriter,ReadOnlyProtocol.statusQuery()));pump();
        }else if(c==otaNotify && statusWrites==1 && !statusReceived && ReadOnlyProtocol.isStatusReply(p)){
            put(info,"ota_status_reply",ReadOnlyProtocol.hex(p));
            if(p[1]!=0 || p[3]!=0){stop("Update status differs from the tested idle state");return;}
            statusReceived=true;
            SnapshotStatus.inspectedToken=token;SnapshotStatus.inspectedAt=SystemClock.elapsedRealtime();
            if(inspectOnly){stop("Controller found: D11 3.13 responds normally. No firmware was written.");return;}
            try {
                store=new SnapshotStore(WizardFiles.snapshotDir(this,token));snapshot=store.open(token);
                log("Loaded verified progress through 0x"+Integer.toHexString(snapshot.cursor()));snapshot.beginSession();
                reason="Reading snapshot in background; controller keep-awake active";
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);publish(true);pump();
            }catch(IOException e){stop("Saved snapshot was preserved; cannot resume: "+e.getMessage());}
        }else if(c==otaNotify && waiting && p.length>=3 && (p[0]&255)==0xab && p[2]==0x14){
            waiting=false;
            long now=SystemClock.elapsedRealtime();
            if(previousReply!=0){long interval=now-previousReply;if(interval>0 && interval<10000)millisecondsPerQuery=.98*millisecondsPerQuery+.02*interval;}
            previousReply=now;
            if(!BackupProbe.isReply(p)){stop("Unexpected checksum reply; verified progress saved");return;}
            try {
                int cursor=snapshot.cursor();boolean gate=snapshot.gateKnown();snapshot.accept(BackupProbe.replySum(p));
                if(cursor!=snapshot.cursor() || gate!=snapshot.gateKnown()){store.save(snapshot);lastCheckpoint=SystemClock.elapsedRealtime();}
                publish(false);pump();
            }catch(IOException|IllegalStateException e){stop("Snapshot paused: "+e.getMessage());}
        }
        // Private raw input notifications during the pulse are deliberately ignored.
    }
    private final Runnable health=new Runnable(){@Override public void run(){
        if(stopping || finished)return;long now=SystemClock.elapsedRealtime();
        if(snapshot==null && now-started>35000){stop("Controller setup timed out; saved snapshot preserved");return;}
        if(inFlight!=null && now-operationAt>7000 || waiting && now-replyAt>10000){stop("Bluetooth timed out; verified progress saved");return;}
        if(now-started>8*60*60*1000L){stop("Reader reached its session limit; resume from saved progress");return;}
        if(wake!=null && now-lastWake>5*60*1000L){wake.acquire(10*60*1000L);lastWake=now;}
        publish(false);pump();work.postDelayed(this,1000);
    }};
    private void publish(boolean force){
        long now=SystemClock.elapsedRealtime();if(!force && now-lastPublish<2000)return;lastPublish=now;
        int verified=snapshot==null?0:snapshot.verifiedBytes();
        int total=snapshot==null?FlashSnapshot.END:FlashSnapshot.END-snapshot.start();
        double percent=AdaptiveEta.percentage(verified,total);
        long remaining=-1;
        long eta=snapshot==null?-1:estimate.remaining(now,verified,total);
        String time=eta<0?"ETA calculating…":eta==0?"Backup finished":"ETA ~"+AdaptiveEta.duration(eta);
        String progress=String.format(Locale.ROOT,"%.1f%% • %.1f / %.1f KB • %s\nBackground reader • keep-awake pulses %d",percent,verified/1024.0,total/1024.0,time,pulse.cycles());
        put(info,"state",reason);put(info,"running",!finished && !stopping);put(info,"read_queries",reads);put(info,"keep_awake_pulses",pulse.cycles());
        put(info,"cpu_wake_lock_held",wake!=null && wake.isHeld());put(info,"session_elapsed_ms",Math.max(0,now-started));
        put(info,"progress_percent",percent);put(info,"estimated_remaining_ms",eta);put(info,"estimated_remaining_queries",remaining);
        put(info,"measured_ms_per_query",millisecondsPerQuery);put(info,"eta_basis","Observed verified-byte throughput over a rolling window; recalculates as data density changes");
        if(snapshot!=null){put(info,"verified_start",snapshot.start());put(info,"verified_end_exclusive",snapshot.cursor());put(info,"verified_bytes",verified);put(info,"low_metadata_readable",snapshot.lowGateOpen());put(info,"range_finished",snapshot.rangeComplete());}
        SnapshotStatus.publish(reason,progress,info.toString());
        if(!finished)try{getSystemService(NotificationManager.class).notify(NOTIFICATION,notification(progress,verified));}catch(SecurityException ignored){}
        if(now-lastCheckpoint>5000 || force)persistReport();
    }
    private void persistReport(){try(FileOutputStream out=openFileOutput("background-snapshot-report.json",MODE_PRIVATE)){out.write(info.toString().getBytes(StandardCharsets.UTF_8));}catch(IOException e){log("Diagnostic report save: "+e.getMessage());}}
    private void stop(String message){
        if(finished || stopping)return;stopping=true;reason=message;log(message);waiting=false;queue.clear();work.removeCallbacks(health);
        try{if(store!=null && snapshot!=null)store.save(snapshot);}catch(IOException e){log("Checkpoint save failed; previous atomic journal retained: "+e.getMessage());}
        publish(true);work.postDelayed(this::finish,1500);cleanup();
    }
    private void cleanup(){
        if(finished || inFlight!=null)return;
        if(onMayBeActive && !cleanupSent && gatt!=null && writer!=null && identityVerified){
            cleanupSent=true;inFlight=new Op(CLEANUP,writer,KeepAwakePulse.disable());
            try{if(write(inFlight))return;}catch(RuntimeException ignored){}inFlight=null;
        }
        finish();
    }
    private void finish(){
        if(finished)return;finished=true;stopping=true;
        work.removeCallbacks(health);queue.clear();inFlight=null;
        BluetoothGatt old=gatt;gatt=null;
        if(old!=null){try{old.disconnect();}catch(SecurityException ignored){}old.close();}
        if(wake!=null && wake.isHeld())wake.release();SnapshotStatus.running=false;WizardJobs.release(this);
        publish(true);persistReport();stopForeground(STOP_FOREGROUND_REMOVE);
        if(snapshot!=null && snapshot.rangeComplete()){
            PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,local.d11.wizard.MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification done=new Notification.Builder(this,"snapshot").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Your D11 backup is ready").setContentText("Return to the setup wizard to save a copy.").setContentIntent(open).setAutoCancel(true).build();
            try{getSystemService(NotificationManager.class).notify(NOTIFICATION,done);}catch(SecurityException ignored){}
        }
        stopSelf();thread.quitSafely();
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){if(work!=null && !finished)work.post(()->stop("Android closed the reader; verified progress preserved"));super.onDestroy();}
}
