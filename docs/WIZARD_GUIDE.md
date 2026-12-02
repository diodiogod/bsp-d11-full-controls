# D11 setup, one screen at a time

## Before you begin

Charge your phone and controller. Keep any backups you already have. The wizard is a separate app from the earlier private inspector/trial apps; you can import a complete backup ZIP rather than read the controller again.

You do not need to open the controller, root the phone or connect a USB cable for this workflow. The supported starting firmware is the recognized BSP-D11 3.13 profile. The wizard refuses unmatched firmware.

The new wizard's phone workflow still needs its first runtime walkthrough. The underlying native controller features already work in the original tested setup.

## First screen: what do you want?

Choose **Set up the no-flash helper** for extra M1/M2 inputs without changing controller software. This needs Shizuku and the helper while playing.

Choose **Set up native full controls** for all four extra controls, gradual triggers and vibration. This path includes backup, checks and a deliberate firmware installation decision. Shizuku is not needed for it.

If full controls are already installed, use the direct test option. It does not reflash the controller.

## Connect your controller

Close other controller tools. Hold HOME until the controller turns off, about eight seconds. Hold **A + HOME** for about two seconds to start red mode.

Tap **Open Bluetooth settings**, pair **BSP-D11**, and return. Tap **Find my paired D11** and select the right controller. The app uses that selection throughout setup.

## No-flash path: set up the helper

The wizard links to official Shizuku downloads and instructions. It provides buttons to open phone information, Developer options and Shizuku.

Find Build number in phone settings; on Samsung it is usually under About phone → Software information. Tap it seven times, then find Developer options and Wireless debugging. Follow Shizuku's pairing notification and Start action. Return to the wizard to allow access.

Start the helper in red mode and press/release M1 and M2. Both check marks must appear before finishing. Keep the helper notification and Shizuku running while playing. You can stop the helper from the app or its notification.

The official [Shizuku setup guide](https://shizuku.rikka.app/guide/setup/) covers phone-specific help. This setup grants a fixed helper access to create the temporary gamepad; there is no general command-entry screen.

## Native path: make a backup

Tap **Make / resume my backup**. This reads controller data; it does not install anything.

The read can take hours. The progress screen and notification show how much is verified. The estimate uses observed progress and changes as the data changes. You can switch apps or lock the phone while it runs.

Use **Pause backup** when needed. Verified progress is saved. If Bluetooth disconnects, turn the controller back on in red mode and resume. Keep app data when upgrading so its checkpoint is retained.

If you already have a complete inspector ZIP, choose **I already have a complete D11 backup ZIP**. Select the original export without repacking it. Partial, damaged or mismatched backups are rejected and do not replace a saved original.

When reading finishes, the wizard checks the backup and prepares your controller's patch. It never copies another owner's records into your firmware.

## Check before changing anything

Tap **Save a copy of my original backup** and choose a location you can find later. The app writes and checks the exported copy.

Keep the selected controller in red mode, then tap **Run checks on my controller**. The app checks identity, unit records, normal boot metadata, boot-code blocks and the original/prepared application blocks. A mismatch stops the installation path.

If full controls are already installed, the app recognizes them and directs you toward testing instead of another write.

## Make the install decision

Read the benefits, repurposed buttons and risk explanation. Check the two acknowledgments only if they apply. The final dialog separately asks whether to start the real firmware write.

You can choose **Keep my controller as it is**. Preparing a patch or saving a backup never accepts the installation for you.

The project is provided as is, without warranty. To the extent permitted by law, its authors and contributors are not liable for failed flashes, hardware damage, controllers that stop working or data loss. The complete MIT license is included with the project and app.

During installation, keep Bluetooth on and leave controller buttons, HOME and Reset alone. Wait for the final result after100%. Transfer progress alone does not establish successful boot.

If the controller powers off after transfer and reconnect fails, wait for the operation to stop, press HOME once, and use **Check installation — no firmware write**. Save the result rather than repeating Install.

## Test in blue mode

Stop other bridges/labs. Turn off with HOME, then hold **RB + HOME** for about two seconds for blue/cyan mode. Pair it and return. An old Xbox-mode pairing may need removing and pairing again; keep the red-mode BSP-D11 bond.

Use **Find my blue-mode gamepad**. Press and release M1, M2, T and +. Move both sticks fully around. Slowly squeeze and release L2/R2 so intermediate values are observed.

Run the short vibration test. Confirm vibration only if the physical controller actually buzzed. The app targets the selected input device, not the phone vibrator. The Finish button becomes available when the listed checks are complete.

Then select the physical gamepad in your emulator and bind each extra input. Native gameplay does not require the wizard or Shizuku to keep running.

## Restore and help

The original-backup screen offers restoration. It requires your own verified backup, a recognized responsive controller and another explicit confirmation. It is not a failed-boot recovery mechanism.

Help explains the basic terms and can copy a redacted report. That report does not attach your backup or prepared firmware. Keep those private files for your own controller.
