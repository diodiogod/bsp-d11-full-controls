package local.d11.wizard.install;
import local.d11.wizard.*;

import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.os.*;
import android.view.InputDevice;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Unit-bound, fixed-image trial. No automatic update on launch/restart. */
public final class TrialService extends Service {
    public static final int INSPECT=0,FULL=1,RESTORE=2;
    public static final String STOP="local.d11.wizard.STOP_INSTALL";
    private static final UUID OTA=uuid(0xffff),OW=uuid(0xff22),ON=uuid(0xff11),INFO=uuid(0x180a),MAKER=uuid(0x2a29),CCCD=uuid(0x2902);
    private static final UUID PRIVATE=UUID.fromString("94990001-1111-6666-8888-0123456789ab"),
        PW=UUID.fromString("94990002-1111-6666-8888-0123456789ab"),PN=UUID.fromString("94990003-1111-6666-8888-0123456789ab");
    private enum Step {CONNECT,MTU,SERVICES,MAKER,SUBSCRIBE,IDENTITY,STATUS,READ,MARKER,HANDSHAKE10,HANDSHAKE11,HANDSHAKE12,ENTER,ENTRY_STATUS,PREPULSE_ON,PREPULSE_OFF,SCAN,TRANSFER,REBOOT,DONE}
    private HandlerThread thread;private Handler work;private final Handler main=new Handler(Looper.getMainLooper());
    private BluetoothAdapter adapter;private BluetoothGatt gatt;private BluetoothGattCharacteristic writer,notifier,privateWriter,privateNotify;
    private BluetoothLeScanner scanner;private PowerManager.WakeLock wake;
    private final ArrayDeque<Write> queue=new ArrayDeque<>();private final ArrayList<BluetoothGattCharacteristic> subscriptions=new ArrayList<>();
    private int operation,subIndex,mtu=23,capacity=4096,loaderLimit=20,unitIndex,blockIndex;
    private boolean started,finished,busy,bootLink,postVerify,destructive,stockMatch,fullMatch,markerSeen,scanDecision;
    private int metadataIndex,bootIndex;
    private static final int[] META_ADDRESS={3,0,1,2,4},META_EXPECTED={0xa5,0,0x60,3,0xa5};
    private Step step=Step.CONNECT;private long deadline,writeDeadline;private String normalAddress;
    private byte[] stock,full,currentRead;private TrialTransfer transfer;private PatchCore.Prepared unitPlan;private String selection="",ticket="";private boolean preflightAdmitted;
    private final TrialEntryGate entryGate=new TrialEntryGate();
    private final LinkedHashMap<String,BluetoothDevice> bootMatches=new LinkedHashMap<>();
    private static UUID uuid(int n){return UUID.fromString(String.format(Locale.ROOT,"0000%04x-0000-1000-8000-00805f9b34fb",n));}
    @Override public void onCreate(){super.onCreate();TrialLog.init(this);
        thread=new HandlerThread("D11 private trial");thread.start();work=new Handler(thread.getLooper());
        adapter=getSystemService(BluetoothManager.class).getAdapter();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("trial","D11 setup installation",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null && STOP.equals(intent.getAction())){post(()->finish("Stopped by user. If updating had started, firmware may be incomplete."));return START_NOT_STICKY;}
        if(!started){started=true;operation=intent==null?INSPECT:intent.getIntExtra("operation",INSPECT);
            if(operation<INSPECT||operation>RESTORE){stopSelf();return START_NOT_STICKY;}
            if(!WizardJobs.acquire("install",this)){stopSelf();return START_NOT_STICKY;}
            selection=WizardFiles.address(this);ticket=intent==null?"":intent.getStringExtra("ticket");
            PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,local.d11.wizard.MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            startForeground(41,new Notification.Builder(this,"trial").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("D11 firmware installation").setContentText("Tap to view status. Keep Bluetooth on.")
                .setOngoing(true).setContentIntent(open).build(),android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            post(this::begin);
        }
        return START_NOT_STICKY;
    }
    private void begin(){try{
        TrialLog.running=true;TrialLog.percent=0;TrialLog.canStart=false;TrialLog.destructive=false;TrialLog.currentImage=0;TrialLog.note("D11 guided setup - owner-specific verified images; explicit final action required");
        unitPlan=OwnerStore.load(this);stock=unitPlan.original;full=unitPlan.nativeImage;
        if(!selection.equals(WizardFiles.address(this)))throw new IllegalStateException("Controller selection changed");
        if(operation!=INSPECT&&(!OwnerStore.exported(this,unitPlan)||!WizardJobs.CONSENT.consume(ticket,operation,unitPlan.source.binding,unitPlan.planHash,SystemClock.elapsedRealtime())))throw new IllegalStateException("A saved backup copy and fresh final confirmation are required");
        if(stock.length!=195340 || full.length!=195340)throw new IllegalStateException("Prepared image size mismatch");
        if(adapter==null||!adapter.isEnabled())throw new IllegalStateException("Turn Bluetooth on first");
        for(int id:InputDevice.getDeviceIds()){InputDevice d=InputDevice.getDevice(id);if(d!=null&&d.getVendorId()==0x1234&&(d.getProductId()==0xd11||d.getProductId()==0xd12||d.getProductId()==0xd13))throw new IllegalStateException("Stop the bridge and Input Lab before this trial");}
        if(operation!=INSPECT){BatteryManager b=getSystemService(BatteryManager.class);int level=b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);if(level<30)throw new IllegalStateException("Phone battery must be at least30%");}
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"d11:private-trial");wake.acquire(30*60*1000L);
        TrialLog.state(operation==INSPECT?"Read-only inspection starting. No firmware update requested.":"User-requested trial starting. Checking the exact unit before any flash change.");
        post(pulse);connectNormal();
    }catch(Exception e){finish("Start stopped: "+e.getMessage());}}
    private void setStep(Step s,long ms){step=s;deadline=SystemClock.elapsedRealtime()+ms;}
    private void post(Runnable r){work.post(()->guard(r));}
    private void later(Runnable r,long ms){work.postDelayed(()->guard(r),ms);}
    private void guard(Runnable r){try{r.run();}catch(Exception e){finish("Operation stopped after exception: "+e.getMessage());}}
    private void connectNormal(){
        BluetoothDevice target=null;
        for(BluetoothDevice d:adapter.getBondedDevices())if("BSP-D11".equalsIgnoreCase(d.getName())&&d.getAddress().equals(selection)){
            if(target!=null){finish("More than one red-mode D11 is paired. No update started.");return;}target=d;
        }
        if(target==null){if(operation==RESTORE&&!postVerify){scanBoot();return;}finish("Pair this D11 in red mode first.");return;}
        normalAddress=target.getAddress();open(target,false);
    }
    private void open(BluetoothDevice device,boolean boot){
        closeLink();bootLink=boot;mtu=23;setStep(Step.CONNECT,14000);
        TrialLog.state(boot?"Connecting to the unit-bound loader advertisement…":"Connecting to paired D11…");
        gatt=device.connectGatt(this,false,callback,BluetoothDevice.TRANSPORT_LE);
    }
    private final BluetoothGattCallback callback=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){post(()->{
            if(g!=gatt||finished)return;
            if(status==0&&state==BluetoothProfile.STATE_CONNECTED){setStep(Step.MTU,4000);if(!g.requestMtu(247))discover(g);}
            else if(state==BluetoothProfile.STATE_DISCONNECTED||status!=0){
                if(step==Step.ENTER||step==Step.ENTRY_STATUS){finish("Original link ended during entry; no scan, retry or firmware transfer.");}
                else if(step==Step.REBOOT || (step==Step.TRANSFER&&transfer!=null&&transfer.phase()==TrialTransfer.REBOOT_WAIT)){verifyReboot();}
                else if(operation==RESTORE&&!destructive&&!postVerify&&!bootLink){scanBoot();}
                else finish("Disconnected at "+step+" (GATT "+status+"). No automatic write retry.");
            }
        });}
        @Override public void onMtuChanged(BluetoothGatt g,int n,int status){post(()->{if(g!=gatt||finished||step!=Step.MTU)return;if(status==0&&n>=23)mtu=n;discover(g);});}
        @Override public void onServicesDiscovered(BluetoothGatt g,int status){post(()->services(g,status));}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int status){byte[] p=value==null?new byte[0]:value.clone();post(()->maker(g,c,p,status));}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status){if(Build.VERSION.SDK_INT<33){byte[] value=c.getValue(),p=value==null?new byte[0]:value.clone();post(()->maker(g,c,p,status));}}
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){post(()->{
            if(g!=gatt||finished||step!=Step.SUBSCRIBE||subIndex>=subscriptions.size()||d==null||d.getCharacteristic()!=subscriptions.get(subIndex)||!d.getUuid().equals(CCCD))return;
            if(status!=0){finish("Notification subscription failed: "+status);return;}subIndex++;subscribeNext();
        });}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){byte[] p=value==null?null:value.clone();post(()->received(g,c,p));}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){if(Build.VERSION.SDK_INT<33){byte[] value=c.getValue(),p=value==null?null:value.clone();post(()->received(g,c,p));}}
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){post(()->{
            if(g!=gatt||finished||!busy||activeWrite==null||c!=activeWrite.characteristic)return;
            Write done=activeWrite;activeWrite=null;busy=false;
            if(Arrays.equals(done.packet,new byte[]{(byte)0xba,0x13,1})){entryGate.written(status,SystemClock.elapsedRealtime());TrialLog.note("ENTRY_WRITE_COMPLETION status="+status);}
            if(status!=0){finish("Write completion error "+status+"; no retry.");return;}
            if(step==Step.ENTER)continueEntry();
            else if(step==Step.PREPULSE_ON&&done.characteristic==privateWriter&&Arrays.equals(done.packet,new byte[]{0x10,4,7,1})){setStep(Step.PREPULSE_OFF,4000);send(privateWriter,new byte[]{0x10,4,7,0},false);}
            else if(step==Step.PREPULSE_OFF&&done.characteristic==privateWriter&&Arrays.equals(done.packet,new byte[]{0x10,4,7,0})){TrialLog.note("Normal keep-awake pulse completed and disabled before entry");handshake10();}
            if(done.transfer && transfer!=null){transfer.written();if(transfer.phase()==TrialTransfer.REBOOT_WAIT){setStep(Step.REBOOT,1800);TrialLog.state("Finalization requested. Waiting to verify the running firmware; this is not success yet.");}}
            later(()->{if(!finished){drain();pump();}},20);
        });}
    };
    private void discover(BluetoothGatt g){if(g!=gatt||finished)return;setStep(Step.SERVICES,6000);if(!g.discoverServices())finish("Service discovery request failed");}
    private void services(BluetoothGatt g,int status){
        if(g!=gatt||finished||step!=Step.SERVICES)return;
        BluetoothGattService ota=g.getService(OTA),priv=g.getService(PRIVATE),info=g.getService(INFO);
        if(status!=0||ota==null){finish("Expected OTA service is missing. No fallback commands sent.");return;}
        writer=ota.getCharacteristic(OW);notifier=ota.getCharacteristic(ON);
        if(writer==null||notifier==null || (writer.getProperties()&BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)==0){finish("Unexpected OTA characteristics");return;}
        subscriptions.clear();subIndex=0;
        if(bootLink){subscriptions.add(notifier);setStep(Step.SUBSCRIBE,6000);subscribeNext();return;}
        if(priv==null||info==null){if(operation==RESTORE&&!postVerify){scanBoot();return;}finish("Expected red-mode identity channel is missing");return;}
        privateWriter=priv.getCharacteristic(PW);privateNotify=priv.getCharacteristic(PN);BluetoothGattCharacteristic maker=info.getCharacteristic(MAKER);
        if(privateWriter==null||privateNotify==null||maker==null){finish("Incomplete red-mode services");return;}
        setStep(Step.MAKER,4000);if(!g.readCharacteristic(maker))finish("Cannot read manufacturer");
    }
    private void maker(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] p,int status){
        if(g!=gatt||finished||step!=Step.MAKER||!MAKER.equals(c.getUuid()))return;
        if(status!=0||!"ShanWan BM-769".equals(new String(p,StandardCharsets.UTF_8))){finish("Manufacturer mismatch. No update started.");return;}
        subscriptions.add(privateNotify);subscriptions.add(notifier);setStep(Step.SUBSCRIBE,6000);subscribeNext();
    }
    private void subscribeNext(){
        if(finished)return;
        if(subIndex==subscriptions.size()){
            if(bootLink){handshake10();}
            else{setStep(Step.IDENTITY,4000);send(privateWriter,new byte[]{0x10,3,3},false);}return;
        }
        BluetoothGattCharacteristic c=subscriptions.get(subIndex);BluetoothGattDescriptor d=c.getDescriptor(CCCD);
        if(d==null||!gatt.setCharacteristicNotification(c,true)){finish("Cannot subscribe to reviewed channel");return;}
        deadline=SystemClock.elapsedRealtime()+4000;
        if(Build.VERSION.SDK_INT>=33){if(gatt.writeDescriptor(d,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)!=BluetoothStatusCodes.SUCCESS)finish("Subscription request failed");}
        else{d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);if(!gatt.writeDescriptor(d))finish("Subscription request failed");}
    }
    private void received(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] p){
        if(g!=gatt||finished||p==null)return;
        try{
            if(c==privateNotify){
                if(step==Step.IDENTITY&&p.length>=3&&p[0]==0x10&&p[2]==3){
                    if(!TrialIdentity.identity(p)){finish("D11 3.13 identity mismatch. No update started.");return;}
                    setStep(Step.STATUS,4000);send(writer,new byte[]{(byte)0xba,0x12},false);
                }else if(step==Step.MARKER&&Arrays.equals(p,PatchCore.MARKER)){markerSeen=true;finishNormalCheck();}
                return;
            }
            if(c!=notifier||p.length<3||(p[0]&255)!=0xab)return;
            int opcode=p[2]&255;
            if(step==Step.ENTER&&opcode==0x13){
                TrialLog.note("ENTRY_ACK "+hex(p));
                if(!entryGate.acknowledge(p,SystemClock.elapsedRealtime())){finish("Unexpected entry acknowledgment; no payload transfer");return;}continueEntry();
            }else if(step==Step.ENTRY_STATUS&&opcode==0x12){
                if(!entryGate.confirm(p,SystemClock.elapsedRealtime())){finish("Loader state not established on original link; no payload transfer");return;}
                bootLink=true;TrialLog.note("LOADER_STATE_CONFIRMED_ON_ORIGINAL_LINK "+hex(p));startTransfer();
            }else if(step==Step.STATUS&&opcode==0x12){
                if(p.length!=4||p[1]!=0||p[3]!=0){finish("Normal-mode OTA status mismatch; no update started");return;}
                metadataIndex=0;bootIndex=0;unitIndex=0;blockIndex=0;stockMatch=true;fullMatch=true;setStep(Step.READ,4000);nextRead();
            }else if(step==Step.READ&&opcode==0x14){consumeRead(p);}
            else if(step==Step.HANDSHAKE10&&opcode==0x10){
                if(p.length!=5||p[1]!=0||p[3]!=10){finish("Unexpected OTA initialization reply");return;}
                setStep(Step.HANDSHAKE11,4000);send(writer,new byte[]{(byte)0xba,0x11},false);
            }else if(step==Step.HANDSHAKE11&&opcode==0x11){
                if(p.length!=7||p[1]!=0){finish("Unexpected loader limits reply");return;}
                capacity=(p[3]&255)|((p[4]&255)<<8);loaderLimit=(p[5]&255)|((p[6]&255)<<8);
                TrialLog.note("TRANSFER_LIMITS buffer="+capacity+" packet="+loaderLimit+" mtu="+mtu);
                if(capacity!=4096||loaderLimit<20){finish("This physical trial requires the native-reviewed4096-byte erase/block geometry; no entry or payload on other limits");return;}
                setStep(Step.HANDSHAKE12,4000);send(writer,new byte[]{(byte)0xba,0x12},false);
            }else if(step==Step.HANDSHAKE12&&opcode==0x12){
                if(p.length<4||p[1]!=0||p[3]!=(bootLink?1:0)){finish("Active firmware area does not match this stage");return;}
                if(bootLink)startTransfer();else{
                    destructive=true;TrialLog.destructive=true;if(!TrialLog.persist(this))throw new IllegalStateException("Cannot save the update checkpoint; no entry requested");entryGate.begin(SystemClock.elapsedRealtime());setStep(Step.ENTER,5000);TrialLog.state("Requesting the stock loader ONCE. Keeping the same link; waiting for exact acknowledgment and status. This changes flash metadata.");
                    send(writer,new byte[]{(byte)0xba,0x13,1},false);
                }
            }else if(step==Step.TRANSFER&&transfer!=null){
                transfer.receive(p);deadline=SystemClock.elapsedRealtime()+4000;
                if(transfer.phase()==TrialTransfer.FAILED){finish(transfer.failure()+" No finalization retry.");return;}
                int percent=transfer.verifiedBytes()*100/transfer.totalBytes();
                if(percent!=TrialLog.percent){TrialLog.percent=percent;TrialLog.state("Readback-verified transfer "+percent+"%");}
                pump();
            }
        }catch(Exception e){finish("Protocol check stopped the operation: "+e.getMessage());}
    }
    private void nextRead(){
        if(metadataIndex<5){currentRead=TrialIdentity.headerQuery(META_ADDRESS[metadataIndex]);}
        else if(bootIndex<5){currentRead=InstallPolicy.bootQuery(bootIndex);}
        else if(unitIndex<12){int address=(unitIndex<6?0x8030:0x8113)+unitIndex%6;currentRead=TrialIdentity.checksumQuery(address,1);}
        else if(blockIndex<48){int start=blockIndex*4096,n=Math.min(4096,stock.length-start);currentRead=TrialIdentity.checksumQuery(0x6000+start,n);}
        else{markerSeen=false;setStep(Step.MARKER,1000);send(privateWriter,new byte[]{0x10,4,7,0x7f},false);return;}
        deadline=SystemClock.elapsedRealtime()+4000;send(writer,currentRead,false);
    }
    private void consumeRead(byte[] p){
        long value=TrialIdentity.checksumReply(p);
        if(metadataIndex<5){if(value!=META_EXPECTED[metadataIndex]){finish("Original normal boot header mismatch; no update started");return;}metadataIndex++;if(metadataIndex==5)TrialLog.note("BOOT_HEADER_MATCH=006003A5A5");nextRead();return;}
        if(bootIndex<5){int at=0x1000+bootIndex*4096,n=Math.min(4096,0x5aaa-at);if(value!=TrialIdentity.sum(unitPlan.source.raw,at,n)){finish("The live boot code does not match your verified backup. No update started.");return;}bootIndex++;nextRead();return;}
        if(unitIndex<12){byte[] record=unitIndex<6?unitPlan.recordA:unitPlan.recordB;
            if(value!=(record[unitIndex%6]&255)){finish("Private unit-record mismatch. No update started.");return;}unitIndex++;
        }else{int start=blockIndex*4096,n=Math.min(4096,stock.length-start);
            stockMatch&=value==TrialIdentity.sum(stock,start,n);fullMatch&=value==TrialIdentity.sum(full,start,n);blockIndex++;
        }
        nextRead();
    }
    private void finishNormalCheck(){
        if(step!=Step.MARKER||finished)return;
        int current=InstallPolicy.classify(stockMatch,fullMatch,markerSeen);
        TrialLog.currentImage=current;TrialLog.unitToken=unitPlan.source.binding;TrialLog.verifiedPlanHash=unitPlan.planHash;
        if(current!=0)TrialLog.verifiedAt=SystemClock.elapsedRealtime();
        TrialLog.note("Image check: original="+stockMatch+", native="+fullMatch+", capability="+markerSeen);
        if(postVerify){
            if(operation==FULL&&current==2)finish("Installation verified. Turn off normally, then use RB + HOME for blue mode and test your controls.");
            else if(operation==RESTORE&&current==1)finish("Your original controller firmware has been restored and verified.");
            else finish("The running firmware could not be verified. Do not install again. Save the report and run Check installation.");return;
        }
        if(operation==INSPECT){TrialLog.canStart=current==1;finish(current==2?"Full controls are already installed. No rewrite is needed.":current==1?"Your original firmware and controller match the backup. All pre-install checks passed.":"This controller image does not match your original or prepared firmware. Installation is blocked.");return;}
        if(operation==FULL&&current==2){finish("Full controls are already installed. Nothing was rewritten.");return;}
        if(operation==RESTORE&&current==1){finish("Your original firmware is already installed. Nothing was rewritten.");return;}
        if(!InstallPolicy.mayWrite(operation,current)){finish("Unrecognized firmware state. No update started.");return;}
        preflightAdmitted=true;setStep(Step.PREPULSE_ON,4000);send(privateWriter,new byte[]{0x10,4,7,1},false);
    }
    private static String hex(byte[] p){StringBuilder s=new StringBuilder();for(byte v:p)s.append(String.format(Locale.ROOT,"%02X",v&255));return s.toString();}
    private void continueEntry(){
        if(finished||step!=Step.ENTER||busy||!queue.isEmpty()||!entryGate.queryDue(SystemClock.elapsedRealtime()))return;
        setStep(Step.ENTRY_STATUS,4000);send(writer,new byte[]{(byte)0xba,0x12},false);
    }
    private void handshake10(){setStep(Step.HANDSHAKE10,4000);send(writer,new byte[]{(byte)0xba,0x10},false);}
    private void startTransfer(){
        if(operation==INSPECT||!preflightAdmitted||!entryGate.confirmed()||!bootLink){finish("Transfer requires a user-selected update and confirmed loader state on the original verified link");return;}
        byte[] image=operation==FULL?full:stock;String hash=operation==FULL?PatchCore.sha(full):PatchCore.sha(stock);
        transfer=new TrialTransfer(image,hash,capacity,Math.min(244,Math.min(mtu-3,loaderLimit)));
        destructive=true;setStep(Step.TRANSFER,4000);TrialLog.percent=0;
        TrialLog.state("Loader state confirmed on original link. Starting REAL195340-byte normal-area rewrite; every block is readback-checked. No normal diagnostic pulses during transfer.");pump();
    }
    private void pump(){
        if(finished||step!=Step.TRANSFER||transfer==null||busy||!queue.isEmpty())return;
        if(transfer.phase()==TrialTransfer.FAILED){finish(transfer.failure());return;}
        byte[] p=transfer.next();if(p!=null)send(writer,p,true);
    }
    private void scanBoot(){finish("No automatic loader retry or fallback update is supported. A verified normal connection is required before a new manually confirmed operation.");}
    private void verifyReboot(){
        if(finished||postVerify)return;postVerify=true;closeLink();
        TrialLog.state("Reconnecting to prove which firmware is running. Disconnect alone is not success.");
        later(()->{if(!finished)connectNormal();},1800);
        deadline=SystemClock.elapsedRealtime()+18000;step=Step.CONNECT;
    }
    private static final class Write {final BluetoothGattCharacteristic characteristic;final byte[] packet;final boolean transfer;
        Write(BluetoothGattCharacteristic c,byte[] p,boolean t){characteristic=c;packet=p.clone();transfer=t;}}
    private Write activeWrite;
    private void send(BluetoothGattCharacteristic c,byte[] p,boolean t){
        if(finished)return;if(c==null||!queue.isEmpty()){finish("Unexpected transport state; no command sent");return;}
        queue.add(new Write(c,p,t));drain();
    }
    private boolean permitted(Write w){
        byte[] p=w.packet;
        if(w.transfer)return operation!=INSPECT&&step==Step.TRANSFER&&w.characteristic==writer&&transfer!=null&&transfer.allowsIssued(p);
        if(w.characteristic==privateWriter){
            if(step==Step.PREPULSE_ON)return operation!=INSPECT&&Arrays.equals(p,new byte[]{0x10,4,7,1});
            if(step==Step.PREPULSE_OFF)return operation!=INSPECT&&Arrays.equals(p,new byte[]{0x10,4,7,0});
            return (step==Step.IDENTITY&&Arrays.equals(p,new byte[]{0x10,3,3})) || (step==Step.MARKER&&Arrays.equals(p,new byte[]{0x10,4,7,0x7f}));}
        if(w.characteristic!=writer)return false;
        if(step==Step.READ)return Arrays.equals(p,currentRead);
        if(step==Step.STATUS)return Arrays.equals(p,new byte[]{(byte)0xba,0x12});
        if(operation==INSPECT)return false;
        if(step==Step.ENTRY_STATUS)return entryGate.admitStatus(p,SystemClock.elapsedRealtime());
        if(step==Step.HANDSHAKE10)return Arrays.equals(p,new byte[]{(byte)0xba,0x10});
        if(step==Step.HANDSHAKE11)return Arrays.equals(p,new byte[]{(byte)0xba,0x11});
        if(step==Step.HANDSHAKE12)return Arrays.equals(p,new byte[]{(byte)0xba,0x12});
        return step==Step.ENTER&&Arrays.equals(p,new byte[]{(byte)0xba,0x13,1});
    }
    private void drain(){
        if(finished||busy||queue.isEmpty()||gatt==null)return;
        Write w=queue.remove();if(!permitted(w)){finish("Blocked command outside the current reviewed phase");return;}
        busy=true;activeWrite=w;writeDeadline=SystemClock.elapsedRealtime()+3000;
        if(step!=Step.ENTER)deadline=SystemClock.elapsedRealtime()+4000;
        int result;
        if(Build.VERSION.SDK_INT>=33)result=gatt.writeCharacteristic(w.characteristic,w.packet,BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        else{w.characteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);w.characteristic.setValue(w.packet);result=gatt.writeCharacteristic(w.characteristic)?0:-1;}
        if(result!=0)finish("Write request was not accepted: "+result+". No retry.");
    }
    private final Runnable pulse=new Runnable(){public void run(){
        if(finished)return;
        try{
            long now=SystemClock.elapsedRealtime();
            if(busy&&now>writeDeadline){finish("GATT write completion timed out; no retry.");return;}
            if(deadline!=0&&now>deadline){
                if(step==Step.MTU)discover(gatt);
                else if(step==Step.MARKER)finishNormalCheck();
                else if(step==Step.ENTER||step==Step.ENTRY_STATUS){finish("Entry acknowledgment/status expired on original link. No retry, reset or firmware transfer.");return;}
                else if(step==Step.REBOOT)verifyReboot();
                else if(step==Step.CONNECT&&operation==RESTORE&&!destructive&&!postVerify&&!bootLink)scanBoot();
                else{finish("Timed out at "+step+". No automatic writes or fallback reset commands.");return;}
            }
            later(this,100);
        }catch(Exception e){finish("Trial stopped: "+e.getMessage());}
    }};
    private void closeLink(){queue.clear();busy=false;activeWrite=null;
        BluetoothGatt old=gatt;gatt=null;writer=null;notifier=null;privateWriter=null;privateNotify=null;
        if(old!=null){try{old.disconnect();old.close();}catch(Exception ignored){}}
    }
    private void finish(String message){if(finished)return;finished=true;entryGate.stop();step=Step.DONE;TrialLog.running=false;
        TrialLog.state(message);TrialLog.note("Flash-changing stage reached="+destructive+". Device survival and recovery are not inferred from a disconnect.");
        cleanup();WizardJobs.release(this);TrialLog.persist(this);main.post(()->{stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();});
    }
    private void cleanup(){work.removeCallbacksAndMessages(null);closeLink();if(wake!=null&&wake.isHeld())wake.release();}
    @Override public void onDestroy(){if(work!=null)post(()->{if(!finished){finished=true;TrialLog.running=false;TrialLog.state("Service ended; no update is automatically resumed.");}cleanup();WizardJobs.release(this);});if(thread!=null)thread.quitSafely();super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
}
