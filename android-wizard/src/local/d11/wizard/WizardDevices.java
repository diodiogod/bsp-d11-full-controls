package local.d11.wizard;
import android.view.InputDevice;

/** Prevent an old helper/lab from being mistaken for the controller under test. */
public final class WizardDevices {
 public static boolean temporary(InputDevice d){return d!=null&&((d.getVendorId()==0x1234&&d.getProductId()>=0x0d11&&d.getProductId()<=0x0d14)||d.getName().startsWith("D11 Native Interface Lab "));}
 public static void requireNoTemporary(){for(int id:InputDevice.getDeviceIds())if(temporary(InputDevice.getDevice(id)))throw new IllegalStateException("Stop the other D11 bridge or input lab first, then return to setup.");}
 private WizardDevices(){}
}
