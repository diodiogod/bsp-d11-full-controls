package local.d11.wizard;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import local.d11.bridge.*;
import local.d11.inspector.*;
import local.d11.wizard.install.*;
import rikka.shizuku.Shizuku;

/** Human-facing wizard. Opening/resuming never starts a firmware operation. */
public final class MainActivity extends Activity {
 private static final int HOME=0,PAIR=1,SHIZUKU=2,BRIDGE=3,BACKUP=4,CHECK=5,REVIEW=6,INSTALL=7,TEST=8,DONE=9,HELP=10,RESTORE=11;
 private static final int PERMISSIONS=20,IMPORT=21,EXPORT=22;
 private final Handler ui=new Handler(Looper.getMainLooper());private final ExecutorService io=Executors.newSingleThreadExecutor();
 private LinearLayout body;private TextView status,progressText,inputText;private ProgressBar progress;private Button primary;
 private CheckBox risk,charged;private int page,route,permissionAction=-1,returnPage,inputId=-1;private boolean destroyed,filesBusy,collecting,completedBackupQueued;
 private String message="",selectedName="";private PatchCore.Prepared prepared;private InputChecks inputChecks;private VibratorManager rumble;
 private final Runnable stopRumble=()->cancelRumble();
 private final Shizuku.OnRequestPermissionResultListener shizukuPermission=(request,result)->ui.post(()->{if(request==40){message=result==PackageManager.PERMISSION_GRANTED?"Shizuku access is allowed. You can start the bridge.":"Shizuku access was not allowed. You can try again.";render();}});

 @Override public void onCreate(Bundle b){super.onCreate(b);TrialLog.init(this);Shizuku.addRequestPermissionResultListener(shizukuPermission);
  route=prefs().getInt("route",0);page=prefs().getInt("page",HOME);if(page==REVIEW||page==RESTORE)page=CHECK;
  if(page==INSTALL&&!TrialLog.running)message=prefs().getString("last-install-state","No operation is running. Use Check installation before deciding anything else.");
  if(SnapshotStatus.running)page=BACKUP;else if(TrialLog.running)page=INSTALL;else if(BridgeLog.running)page=BRIDGE;
  render();if(!WizardJobs.busy()&&OwnerStore.exists(this))loadSaved(false);
 }
 private SharedPreferences prefs(){return getSharedPreferences("wizard",0);}
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private void go(int next){cancelRumble();page=next;message="";prefs().edit().putInt("page",next).apply();render();}
 private void choose(int r){if(WizardJobs.busy()){tell("Finish or pause the current operation first.");return;}route=r;prefs().edit().putInt("route",r).apply();go(PAIR);}
 private String title(){switch(page){case PAIR:return "Connect your controller";case SHIZUKU:return "Set up the helper";case BRIDGE:return "Try your rear buttons";case BACKUP:return "Save your controller's original software";case CHECK:return "Check before changing anything";case REVIEW:return "Your choice: install full controls";case INSTALL:return "Installation progress";case TEST:return "Try your full controller";case DONE:return "You're ready to play";case HELP:return "Help and details";case RESTORE:return "Restore your original controller";default:return "Use the buttons you already have";}}
 private void render(){if(destroyed)return;
  body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(20),dp(16),dp(20),dp(24));body.setBackgroundColor(Color.rgb(247,248,251));
  TextView brand=text("D11 FULL CONTROLS",13);brand.setTextColor(Color.rgb(55,82,135));brand.setTypeface(null,Typeface.BOLD);
  text(title(),27).setTypeface(null,Typeface.BOLD);status=null;progressText=null;inputText=null;primary=null;risk=null;charged=null;progress=null;
  if(page!=HOME&&page!=HELP){int step=route==1?(page==PAIR?1:page==SHIZUKU?2:page==BRIDGE?3:4):(page==PAIR?1:page==BACKUP?2:page==CHECK?3:page==REVIEW||page==RESTORE?4:page==INSTALL?5:page==TEST?6:7);int total=route==1?4:7;
   text("STEP "+step+" OF "+total+" · "+(route==1?"NO-FLASH HELPER":"NATIVE FULL CONTROLS"),12);ProgressBar steps=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);steps.setMax(total);steps.setProgress(step);body.addView(steps);}
  switch(page){case HOME:home();break;case PAIR:pair();break;case SHIZUKU:shizuku();break;case BRIDGE:bridge();break;case BACKUP:backup();break;case CHECK:checks();break;case REVIEW:review(false);break;case RESTORE:review(true);break;case INSTALL:installation();break;case TEST:test();break;case DONE:done();break;case HELP:help();break;default:page=HOME;home();}
  if(!message.isEmpty())card(message);
  status=text("",15);status.setTextColor(Color.rgb(60,70,85));
  if(page!=HOME){button("Back",()->{if(WizardJobs.busy()&&!(page==BRIDGE&&BridgeLog.running)){tell("An operation is running. Pause a backup or wait for installation to finish.");return;}go(HOME);},false);}
  if(page!=HELP)button("Help / what does this mean?",()->{returnPage=page;go(HELP);},false);
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.addView(body);setContentView(scroll);
  body.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets x=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(x.left+dp(20),x.top+dp(16),x.right+dp(20),x.bottom+dp(24));return insets;});refreshNow();
 }
 private TextView text(String value,int size){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(Color.rgb(25,35,50));v.setPadding(0,dp(7),0,dp(7));body.addView(v);return v;}
 private void card(String value){TextView v=text(value,16);GradientDrawable bg=new GradientDrawable();bg.setColor(Color.WHITE);bg.setCornerRadius(dp(12));bg.setStroke(dp(1),Color.rgb(215,220,230));v.setBackground(bg);v.setPadding(dp(16),dp(14),dp(16),dp(14));LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)v.getLayoutParams();p.setMargins(0,dp(10),0,dp(12));v.setLayoutParams(p);}
 private Button button(String label,Runnable action,boolean main){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(16);b.setMinHeight(dp(52));b.setOnClickListener(v->action.run());body.addView(b,new LinearLayout.LayoutParams(-1,-2));if(main){b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(39,81,160)));b.setTextColor(Color.WHITE);}return b;}
 private CheckBox check(String label){CheckBox c=new CheckBox(this);c.setText(label);c.setTextSize(16);c.setPadding(0,dp(8),0,dp(8));body.addView(c);return c;}
 private void home(){card("The BSP-D11 has useful hardware buttons that its original software treats as shortcuts. This app helps you use them as extra game controls. Pick the path that suits you.");
  if(BridgeLog.running){card("Your no-flash helper is running.");button("Return to the running helper",()->{route=1;go(BRIDGE);},true);button("Stop the helper",()->startService(new Intent(this,BridgeService.class).setAction(BridgeService.ACTION_STOP)),false);}
  card("Use without flashing\nExtra M1 and M2 rear buttons. Your controller's software stays as it is. Uses Shizuku while you play. Triggers act as on/off buttons; this bridge does not send vibration.");button("Set up the no-flash helper",()->choose(1),true);
  card("Native full controls\nAll four extras: M1, M2, T and +. Gradual triggers and vibration. A one-time controller software change; no helper needed while playing.");button("Set up native full controls",()->choose(0),true);
  button("Full controls are already installed — test them",()->{if(WizardJobs.busy()){tell("Stop the current operation first.");return;}route=0;prefs().edit().putInt("route",0).apply();inputChecks=new InputChecks(true);inputId=-1;go(TEST);},false);
  text("Working native setup confirmed on BSP-D11 firmware3.13, Galaxy Z Fold7, DuckStation and RetroArch. Other firmware is checked before installation.",14);
 }
 private void pair(){card("1. Close other controller tools and bridges.\n2. Hold HOME until the D11 turns off (about eight seconds).\n3. Hold A + HOME for about two seconds. The light should be red.\n4. Pair BSP-D11 in Android Bluetooth settings, then return here.\n\nRed mode is used for setup. Full native controls use blue mode afterward.");
  button("Open Bluetooth settings",()->openSettings(Settings.ACTION_BLUETOOTH_SETTINGS),false);
  button("Find my paired D11",()->permissions(0),true);
  String address=WizardFiles.address(this);if(!address.isEmpty()){text("Selected: BSP-D11 · "+mask(address),16);button(route==1?"Continue to Shizuku":"Check my controller",()->permissions(1),true);}
 }
 private void shizuku(){card("Shizuku lets this app create a temporary Android gamepad. It is needed only for this no-flash path. No root is needed.\n\n1. Install Shizuku from its official site or Play Store.\n2. In phone Settings, find Build number (often About phone → Software information). Tap it seven times and enter your PIN.\n3. Find Developer options, then Wireless debugging. Use Wi-Fi.\n4. In Shizuku, choose Pairing. Enter Android's pairing code in Shizuku's notification.\n5. In Shizuku, tap Start. Return here and allow this app.");
  button("Get Shizuku — official downloads",()->openUrl("https://shizuku.rikka.app/download/"),false);
  button("Official Shizuku setup guide",()->openUrl("https://shizuku.rikka.app/guide/setup/"),false);
  button("Open phone information",()->openSettings(Settings.ACTION_DEVICE_INFO_SETTINGS),false);
  button("Open developer options",()->openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),false);
  button("Open Shizuku",()->{Intent i=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");if(i!=null)startActivity(i);else tell("Install Shizuku first using the official link above.");},false);
  primary=button("Check Shizuku and allow access",this::authorizeShizuku,true);
  button("Continue to the button test",()->{if(!Shizuku.pingBinder()||Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED){tell("Start Shizuku and allow access first.");return;}inputChecks=new InputChecks(false);inputId=-1;go(BRIDGE);},false);
  text("After restarting your phone, start Shizuku again before using this helper. Native full controls do not need it.",14);
 }
 private void bridge(){if(inputChecks==null)inputChecks=new InputChecks(false);card("Keep the controller in red mode. Start the helper, then press and release M1 and M2 separately. Both should appear below as their own buttons.\n\nYou can open your emulator while this helper's notification stays active.");
  primary=button("Start the helper",()->permissions(2),true);
  button("Stop the helper",()->{startService(new Intent(this,BridgeService.class).setAction(BridgeService.ACTION_STOP));},false);
  inputText=text("Waiting for the temporary gamepad…",17);
  button("Continue to playing",()->{if(inputChecks==null||!inputChecks.complete()){tell("Press and release both M1 and M2 here first.");return;}go(DONE);},false);
 }
 private void backup(){card("A backup is a copy of the small program inside your controller. It lets us prepare your own patch and keep your original software.\n\nReading it can take a few hours. You can use other apps or lock the phone while the notification stays active. Pause/resume keeps the verified progress. No firmware is changed during this step.");
  progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(1000);body.addView(progress);progressText=text("",17);
  primary=button("Make / resume my backup",()->permissions(3),true);
  button("Pause backup",()->{if(SnapshotStatus.running)startService(new Intent(this,SnapshotService.class).setAction(SnapshotService.ACTION_PAUSE));},false);
  button("I already have a complete D11 backup ZIP",()->{if(WizardJobs.busy()){tell("Pause the backup first.");return;}startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),IMPORT);},false);
  if(OwnerStore.exists(this))button("Use my saved original backup",()->loadSaved(true),false);
  button("Read finished — check my backup",this::finishBackup,false);
 }
 private void checks(){card(prepared==null?"Load or finish your original backup to prepare your controller's patch.":"✓ Backup is complete and its hashes match\n✓ Supported firmware and loader layout match\n✓ Your device records are preserved\n✓ Original and native images are prepared locally\n\nNext, save a copy outside this app and check that the connected controller matches it.");
  button("Save a copy of my original backup",this::exportBackup,true);
  primary=button("Run checks on my controller",()->permissions(4),true);
  button("Continue to the install decision",()->{if(!readyForDecision()){tell("Save the backup copy and run the controller checks first.");return;}if(TrialLog.currentImage==2){inputChecks=new InputChecks(true);go(TEST);}else go(REVIEW);},false);
  button("Full controls already installed — test blue mode",()->{inputChecks=new InputChecks(true);inputId=-1;go(TEST);},false);
  if(prepared!=null)button("Restore my original controller software",()->{if(!OwnerStore.exported(this,prepared)){tell("Save a backup copy first.");return;}go(RESTORE);},false);
 }
 private boolean readyForDecision(){return prepared!=null&&WizardRules.decision(true,OwnerStore.exported(this,prepared),WizardJobs.busy(),TrialLog.currentImage,WizardFiles.token(this),prepared.source.binding,TrialLog.unitToken,prepared.planHash,TrialLog.verifiedPlanHash);}
 private void review(boolean restore){card(restore?"This restores the original software saved from this exact controller. It removes the native full-controls modification. The controller must still respond in red mode.":"Your choice: keep your original software, or install full controls.\n\nInstalling adds M1/M2/T/+ as independent controls, gradual triggers and vibration in blue mode. Turbo and macro/programming actions are repurposed. Afterward, no bridge or Shizuku is needed while playing.");
  card("A firmware change rewrites the controller's internal program and update information. A failed update or boot can leave it unusable. We have verified restoration from a healthy custom image; recovery when the program cannot start is not established. The reset button is not a guaranteed rollback.");
  card("Use at your own risk. Provided as is, without warranty. To the extent permitted by law, the authors and contributors are not liable for failed flashes, hardware damage, controllers that stop working or data loss. Original project code is MIT licensed; third-party licenses are retained.");
  risk=check("I understand that this can permanently stop the controller from working.");charged=check("Both devices are charged, other controller tools are closed, and I will leave Bluetooth on.");
  risk.setOnCheckedChangeListener((b,v)->refreshNow());charged.setOnCheckedChangeListener((b,v)->refreshNow());
  primary=button(restore?"Review restoration":"Review installation",()->confirmWrite(restore?TrialService.RESTORE:TrialService.FULL),true);
  button("Keep my controller as it is",()->go(HOME),false);
 }
 private void confirmWrite(int operation){if(WizardJobs.busy()||prepared==null){tell("Finish the current operation and load your original backup first.");return;}if(!risk.isChecked()||!charged.isChecked()){tell("Read and check both statements before continuing.");return;}
  if(!OwnerStore.exported(this,prepared)){tell("Save a copy of your original backup first.");return;}
  if(operation==TrialService.FULL&&!readyForDecision()){tell("Run the controller checks first.");return;}
  final String planHash=prepared.planHash,unit=prepared.source.binding;
  new AlertDialog.Builder(this).setTitle(operation==TrialService.FULL?"Install full controls now?":"Restore your original software now?")
   .setMessage("This is the final step before a real firmware write. The app will recheck your controller, then rewrite its application and update information. Permanent failure is possible. Leave the buttons, HOME and Reset alone until the operation finishes.")
   .setNegativeButton("Cancel",null).setPositiveButton(operation==TrialService.FULL?"Install — I accept the risk":"Restore — I accept the risk",(d,w)->{
    if(WizardJobs.busy()||prepared==null||!prepared.planHash.equals(planHash)||!WizardFiles.token(this).equals(unit)){tell("The selected controller or backup changed. Run the checks again.");return;}
    String ticket=WizardJobs.CONSENT.issue(operation,unit,planHash,SystemClock.elapsedRealtime());
    Intent i=new Intent(this,TrialService.class).putExtra("operation",operation).putExtra("ticket",ticket);
    try{startForegroundService(i);go(INSTALL);}catch(RuntimeException e){WizardJobs.CONSENT.clear();tell("Cannot start: "+e.getMessage());}
   }).show();
 }
 private void installation(){card("Keep this screen open for the first installation. Do not press the controller's buttons, HOME or Reset. No repeated button press is needed to keep it awake during this transfer.\n\n100% means the data was checked, not that boot has been proved. Wait for the final result.");progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);body.addView(progress);progressText=text("",17);
  button("Check installation — no firmware write",()->permissions(4),true);
  button("Continue to the blue-mode test",()->{if(TrialLog.currentImage!=2){tell("First use Check installation and require the native image to match.");return;}inputChecks=new InputChecks(true);inputId=-1;go(TEST);},false);
  text("If the controller turns off after transfer, wait for the operation to stop. Then press HOME once and use Check installation. Do not repeat Install to investigate a connection failure.",15);
 }
 private void test(){card("1. Stop every bridge and close other controller tools.\n2. Hold HOME until the controller turns off (about eight seconds). Then hold RB + HOME for about two seconds for blue/cyan mode.\n3. Pair it in Bluetooth settings. If an old Xbox pairing keeps the old button layout, remove only that Xbox-mode entry and pair again. Keep your red BSP-D11 pairing.\n4. Return here and choose the physical controller.");
  button("Open Bluetooth settings",()->openSettings(Settings.ACTION_BLUETOOTH_SETTINGS),false);button("Find my blue-mode gamepad",this::selectInput,true);
  if(inputChecks==null)inputChecks=new InputChecks(true);inputText=text("Waiting for your physical gamepad…",17);
  card("Press and release M1, M2, T and + separately. Move each stick fully around. Slowly squeeze each trigger all the way, then release. Also try the ordinary buttons and combined presses.");
  button("Test vibration — short buzz",this::testRumble,false);button("Yes, the controller vibrated",()->{if(!inputChecks.rumbleTestRequested){tell("Run the short vibration test first.");return;}inputChecks.rumbleConfirmed=true;refreshNow();},false);button("Stop vibration",this::cancelRumble,false);
  primary=button("Finish setup",()->{if(!inputChecks.complete()){tell("Complete the checks shown above first. If a control is missing, keep the result and use Help.");return;}prefs().edit().putBoolean("native-tested."+WizardFiles.token(this),true).apply();go(DONE);},true);
 }
 private void done(){card(route==1?"Your rear buttons are ready. Keep this helper and Shizuku running while you play. In your emulator, bind M1 and M2 as their own inputs. After a phone reboot, start Shizuku and this helper again.":"Full controls are ready. Use RB + HOME for blue/cyan mode. You can close this app while playing.\n\nIn DuckStation or RetroArch, choose this physical controller and press each extra button when assigning an action. The apps may label them C, Z, Button1 and Button2. Enable vibration in the game/emulator where supported.");
  text("Keep your original backup somewhere you can find it. Native controls and vibration have been confirmed in the original tested setup, including both target emulators.",15);
  button("Back to choices",()->go(HOME),true);if(route==0&&OwnerStore.exists(this))button("Original backup / restore options",()->loadSaved(true),false);
 }
 private void help(){card("Firmware = the small program inside the controller.\nBackup = a saved copy of its original program.\nNative = Android sees the real controller directly.\nBridge = an app creates a temporary gamepad from the controller's private button stream.");
  card("APK installation\nOpen the supplied APK on your phone. If Android asks, use Settings to allow installation from the browser or Files app you opened it with, return, and tap Install. This permission is separate from Developer options. Phone security policies can differ. Do not disable Play Protect for this app.");
  button("Copy a redacted setup report",()->{String log="D11 Full Controls0.1.0\nAndroidAPI"+Build.VERSION.SDK_INT+" "+Build.MODEL+"\nPage="+page+" route="+route+"\n"+SnapshotStatus.state+"\n"+TrialLog.state+"\n"+TrialLog.text+"\n"+BridgeLog.status;
   log=log.replaceAll("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}","[address removed]").replaceAll("(?i)[0-9a-f]{64}","[hash removed]");getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("D11 setup report",log));tell("Redacted report copied. It does not include your backup files.");},false);
  button("Return to setup",()->go(returnPage),true);
 }
 private void permissions(int action){permissionAction=action;List<String> missing=new ArrayList<>();for(String p:new String[]{Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN})if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)missing.add(p);
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)missing.add(Manifest.permission.POST_NOTIFICATIONS);
  if(!missing.isEmpty()){requestPermissions(missing.toArray(new String[0]),PERMISSIONS);return;}permissionAction=-1;perform(action);
 }
 @Override public void onRequestPermissionsResult(int request,String[] p,int[] results){super.onRequestPermissionsResult(request,p,results);if(request==PERMISSIONS){int action=permissionAction;permissionAction=-1;boolean granted=true;for(int r:results)granted&=r==PackageManager.PERMISSION_GRANTED;if(granted&&action>=0)perform(action);else tell("Allow Nearby devices and notifications so setup can connect and show progress. You can change this in the app's Android settings.");}}
 private void perform(int action){if(WizardJobs.busy()){tell("Finish or pause the current operation first.");return;}BluetoothAdapter adapter=getSystemService(BluetoothManager.class).getAdapter();if(adapter==null||!adapter.isEnabled()){tell("Turn Bluetooth on first.");return;}
  if(action==0){List<BluetoothDevice> list=new ArrayList<>();for(BluetoothDevice d:adapter.getBondedDevices())if("BSP-D11".equalsIgnoreCase(d.getName()))list.add(d);
   if(list.isEmpty()){tell("No paired BSP-D11 found. Open Bluetooth settings and pair it in red mode.");return;}String[] labels=new String[list.size()];for(int i=0;i<list.size();i++)labels[i]="BSP-D11 · "+mask(list.get(i).getAddress());
   if(list.size()==1)select(list.get(0));else new AlertDialog.Builder(this).setTitle("Choose your red-mode D11").setItems(labels,(d,w)->select(list.get(w))).setNegativeButton("Cancel",null).show();return;}
  if(WizardFiles.address(this).isEmpty()){tell("Select your paired red-mode D11 first.");go(PAIR);return;}
  if(action==1){if(route==1)go(SHIZUKU);else {go(BACKUP);startForegroundService(new Intent(this,SnapshotService.class).setAction(SnapshotService.ACTION_INSPECT).putExtra(SnapshotService.ADDRESS,WizardFiles.address(this)));}}
  else if(action==2){if(!Shizuku.pingBinder()||Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED){tell("Start Shizuku and allow this app first.");return;}if(inputChecks==null)inputChecks=new InputChecks(false);startForegroundService(new Intent(this,BridgeService.class));}
  else if(action==3){completedBackupQueued=false;startForegroundService(new Intent(this,SnapshotService.class).setAction(SnapshotService.ACTION_START).putExtra(SnapshotService.ADDRESS,WizardFiles.address(this)));}
  else if(action==4){if(prepared==null){tell("Load your original backup first.");return;}startForegroundService(new Intent(this,TrialService.class).putExtra("operation",TrialService.INSPECT));}
 }
 private void select(BluetoothDevice d){prefs().edit().putString("address",d.getAddress()).apply();prepared=null;TrialLog.currentImage=0;TrialLog.unitToken="";inputId=-1;completedBackupQueued=false;message="Selected BSP-D11 · "+mask(d.getAddress());render();if(OwnerStore.exists(this))loadSaved(false);}
 private String mask(String a){return a!=null&&a.length()==17?a.substring(12):"selected controller";}
 private void authorizeShizuku(){if(!Shizuku.pingBinder()){tell("Open Shizuku and start it, then return here.");return;}if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED)Shizuku.requestPermission(40);else{message="Shizuku is running and access is allowed.";render();}}
 private void loadSaved(boolean advance){work("Checking your saved original backup…",()->OwnerStore.load(this),p->{prepared=p;if(advance)go(CHECK);else render();});}
 private interface Job<T>{T run()throws Exception;}private interface Result<T>{void done(T value);}
 private <T> void work(String label,Job<T> job,Result<T> result){if(filesBusy||!WizardJobs.acquire("files",this)){tell("Another operation is running. Try again after it finishes.");return;}filesBusy=true;message=label;render();
  io.execute(()->{T value=null;Exception failure=null;try{value=job.run();}catch(Exception e){failure=e;}final T v=value;final Exception error=failure;WizardJobs.release(this);ui.post(()->{filesBusy=false;if(destroyed)return;if(error!=null){message=error.getMessage()==null?"This step failed. Your saved data was preserved.":error.getMessage();render();}else{message="";result.done(v);}});});}
 private void finishBackup(){if(SnapshotStatus.running){tell("Wait for the reader to finish, or pause it before importing another backup.");return;}completedBackupQueued=true;
  work("Checking the complete backup and preparing your own patch…",()->OwnerStore.save(this,OwnerStore.completedSnapshot(this)),p->{prepared=p;go(CHECK);});}
 private void exportBackup(){if(prepared==null){tell("Finish or import the original backup first.");return;}if(WizardJobs.busy()){tell("Wait for the current operation to finish.");return;}
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"D11-original-backup.zip"),EXPORT);}
 @Override public void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();
  if(request==IMPORT)work("Checking the selected backup…",()->{byte[] bytes;try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Cannot open the backup");bytes=PatchCore.bounded(in,PatchCore.MAX_ZIP);}return OwnerStore.save(this,bytes);},p->{prepared=p;go(CHECK);});
  if(request==EXPORT&&prepared!=null){final PatchCore.Prepared plan=prepared;work("Saving and checking your backup copy…",()->{try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Cannot write the backup copy");out.write(plan.source.archive);}try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Cannot verify the saved copy");PatchCore.check(PatchCore.sha(PatchCore.bounded(in,PatchCore.MAX_ZIP)).equals(PatchCore.sha(plan.source.archive)),"Saved backup copy did not verify");}OwnerStore.markExported(this,plan);return plan;},p->{prepared=p;message="Backup copy saved and verified. Now run the controller checks.";render();});}
 }
 private void selectInput(){if(WizardJobs.busy()){tell("Stop every bridge and finish the current operation before testing native input.");return;}List<InputDevice> list=new ArrayList<>();for(int id:InputDevice.getDeviceIds()){InputDevice d=InputDevice.getDevice(id);if(nativeInput(d))list.add(d);}if(list.isEmpty()){tell("No matching native gamepad found. Pair the controller in blue/cyan mode, then return here.");return;}String[] names=new String[list.size()];for(int i=0;i<names.length;i++)names[i]=list.get(i).getName();if(list.size()==1)setInput(list.get(0));else new AlertDialog.Builder(this).setTitle("Choose your physical controller").setItems(names,(d,w)->setInput(list.get(w))).show();}
 private void setInput(InputDevice d){inputId=d.getId();selectedName=d.getName();inputChecks=new InputChecks(true);refreshNow();}
 private boolean nativeInput(InputDevice d){return d!=null&&!WizardDevices.temporary(d)&&d.getVendorId()==0x045e&&d.getProductId()==0x0b05&&(d.getSources()&InputDevice.SOURCE_GAMEPAD)==InputDevice.SOURCE_GAMEPAD;}
 private boolean observed(InputDevice d){if(d==null)return false;if(page==BRIDGE)return d.getVendorId()==GamepadReport.VID&&d.getProductId()==GamepadReport.PID&&d.getName().equals(GamepadReport.NAME);return page==TEST&&d.getId()==inputId&&nativeInput(d);}
 @Override public boolean dispatchKeyEvent(KeyEvent e){if(inputChecks!=null&&observed(e.getDevice())){if(e.getRepeatCount()==0&&(e.getAction()==KeyEvent.ACTION_DOWN||e.getAction()==KeyEvent.ACTION_UP)){inputChecks.key(e.getKeyCode(),e.getAction()==KeyEvent.ACTION_DOWN);refreshNow();}return true;}return super.dispatchKeyEvent(e);}
 @Override public boolean dispatchGenericMotionEvent(MotionEvent e){if(inputChecks!=null&&observed(e.getDevice())){inputChecks.motion(new float[]{e.getAxisValue(MotionEvent.AXIS_X),e.getAxisValue(MotionEvent.AXIS_Y),e.getAxisValue(MotionEvent.AXIS_Z),e.getAxisValue(MotionEvent.AXIS_RZ)},e.getAxisValue(MotionEvent.AXIS_LTRIGGER),e.getAxisValue(MotionEvent.AXIS_RTRIGGER));refreshNow();return true;}return super.dispatchGenericMotionEvent(e);}
 private void testRumble(){InputDevice d=InputDevice.getDevice(inputId);if(!nativeInput(d)){tell("Choose your physical blue-mode controller first.");return;}cancelRumble();VibratorManager vm=d.getVibratorManager();if(vm.getVibratorIds().length==0){tell("Android does not list vibration for this gamepad. Check blue mode and pairing.");return;}
  try{rumble=vm;vm.vibrate(CombinedVibration.createParallel(VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE)));inputChecks.rumbleTestRequested=true;ui.postDelayed(stopRumble,350);}catch(RuntimeException e){tell("Vibration test could not start: "+e.getMessage());cancelRumble();}}
 private void cancelRumble(){ui.removeCallbacks(stopRumble);if(rumble!=null){try{rumble.cancel();}catch(RuntimeException ignored){}rumble=null;}}
 private void openSettings(String action){try{startActivity(new Intent(action));}catch(RuntimeException e){tell("This settings page could not open. Find it in your phone's Settings app.");}}
 private void openUrl(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(RuntimeException e){tell("Open "+url+" in your browser.");}}
 private void tell(String value){if(destroyed)return;new AlertDialog.Builder(this).setMessage(value).setPositiveButton("OK",null).show();}
 private void refreshNow(){if(status==null)return;if(page==INSTALL&&TrialLog.running)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);String s="";
  if(page==SHIZUKU)s=Shizuku.pingBinder()?(Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED?"✓ Shizuku running · access allowed":"Shizuku running · allow this app next"):"Shizuku is not running yet";
  if(page==BRIDGE)s=BridgeLog.status;
  if(page==BACKUP){s=SnapshotStatus.state;if(progressText!=null)progressText.setText(SnapshotStatus.progress);if(progress!=null){try{progress.setProgress((int)(new org.json.JSONObject(SnapshotStatus.report).optDouble("progress_percent",0)*10));}catch(org.json.JSONException ignored){}}}
  if(page==CHECK||page==INSTALL)s=TrialLog.state;
  if(page==CHECK&&prepared!=null)s="Backup copy: "+(OwnerStore.exported(this,prepared)?"saved and verified":"save a copy first")+"\n"+s;
  if(page==INSTALL&&progress!=null){progress.setProgress(TrialLog.percent);progressText.setText(TrialLog.running?"Checked transfer: "+TrialLog.percent+"%":TrialLog.state);}
  if(inputText!=null&&inputChecks!=null)inputText.setText((page==TEST?(inputId>=0?"Selected: "+selectedName:"Choose the physical gamepad above"):"M1/M2 test")+"\n\n"+inputChecks.summary());
  status.setText(s);if(primary!=null){if(page==BACKUP)primary.setEnabled(!WizardJobs.busy());else if(page==BRIDGE)primary.setEnabled(!WizardJobs.busy());else if(page==CHECK)primary.setEnabled(!WizardJobs.busy()&&prepared!=null);else if(page==REVIEW||page==RESTORE)primary.setEnabled(!WizardJobs.busy()&&prepared!=null&&risk.isChecked()&&charged.isChecked());else if(page==TEST)primary.setEnabled(inputChecks!=null&&inputChecks.complete());primary.setAlpha(primary.isEnabled()?1f:.45f);}
 }
 private final Runnable tick=new Runnable(){public void run(){if(destroyed)return;refreshNow();if(page==BACKUP&&!completedBackupQueued&&!SnapshotStatus.running&&!WizardJobs.busy()){
  try{org.json.JSONObject info=new org.json.JSONObject(SnapshotStatus.report);if(info.optString("device_binding_sha256","").equals(WizardFiles.token(MainActivity.this))&&info.optBoolean("range_finished",false)&&info.optInt("verified_start",-1)==0&&info.optInt("verified_end_exclusive",0)==PatchCore.SIZE)finishBackup();}catch(org.json.JSONException ignored){}}
  ui.postDelayed(this,500);}};
 @Override protected void onResume(){super.onResume();ui.removeCallbacks(tick);ui.post(tick);}
 @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);if(SnapshotStatus.running)go(BACKUP);else if(TrialLog.running)go(INSTALL);else if(BridgeLog.running)go(BRIDGE);else render();}
 @Override protected void onPause(){cancelRumble();ui.removeCallbacks(tick);super.onPause();}
 @Override public void onBackPressed(){if(WizardJobs.busy()&&!BridgeLog.running){tell("Pause the backup or wait for installation to finish before changing the setup path.");return;}if(page==HELP)go(returnPage);else if(page!=HOME)go(HOME);else super.onBackPressed();}
 @Override protected void onDestroy(){destroyed=true;ui.removeCallbacksAndMessages(null);cancelRumble();Shizuku.removeRequestPermissionResultListener(shizukuPermission);io.shutdown();super.onDestroy();}
}
