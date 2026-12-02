# BSP-D11 Full Controls

<img src="android-wizard/artwork/d11-full-controls.svg" width="96" align="right" alt="D11 Full Controls gamepad icon">

**Use the extra buttons on your BSP-D11 as real game controls.**

This project helps Android users get more out of a controller they already own. Its native setup provides four extra buttons, gradual L2/R2 triggers and vibration. The original tested setup works in DuckStation and RetroArch.

[**Download the Android app (APK)**](https://github.com/diodiogod/bsp-d11-full-controls/releases/download/v0.1.0/D11-Full-Controls-Wizard-0.1.0.apk) · [Release notes](https://github.com/diodiogod/bsp-d11-full-controls/releases/latest) · [Report a problem](https://github.com/diodiogod/bsp-d11-full-controls/issues)

## Why I started this

I liked the BSP-D11 as a controller, but its extra buttons were frustrating. The rear buttons mostly repeated other buttons, and the Turbo and Programming buttons did not help me control my emulators the way I wanted.

I wanted those physical buttons to become additional inputs that I could assign myself, while keeping the sticks, gradual triggers and vibration.

The project first achieved separate rear-button inputs through a helper app. It then progressed to a firmware modification that lets Android recognize the full controller directly. The setup wizard brings those steps into one app, so other owners do not need to edit firmware, run terminal commands or use an AI agent.

## Choose your path

Both options start with the same **D11 Full Controls** setup APK.

| | No-flash helper | Native full controls |
| --- | --- | --- |
| Extra buttons | M1 and M2 | M1, M2, T and + |
| L2/R2 | On/off presses | Gradual pressure |
| Vibration through this path | Not forwarded | Supported |
| Helper running while playing | This app and Shizuku | None |
| Controller software changed | No | Yes, after your final confirmation |

**Firmware** means the small program inside the controller. **Native** means your phone sees the physical controller directly, so you can close the setup app while playing.

## Install the setup app

The app requires Android 12 or newer. Download `D11-Full-Controls-Wizard-0.1.0.apk` from [Releases](https://github.com/diodiogod/bsp-d11-full-controls/releases/latest). Checksums are provided with each release. The APK works without a computer; developers can also [build it from source](docs/BUILDING.md).

1. Open the APK on your phone from its download notification or Files app.
2. If Android blocks installation, use the prompt's **Settings** button and allow installation from that browser or Files app. Return and tap **Install**, then **Open**. Phone policies and menu wording can differ.
3. Pick a setup path. The wizard explains the permissions and each next step.

Allowing APK installation is separate from Developer options. **Developer options and Shizuku are needed only for the no-flash helper.**

## What the wizard does

For **native full controls**, it guides you through:

1. **Connect in red mode.** The app shows the button combination and opens Bluetooth settings.
2. **Make or import your backup.** Reading can take a few hours. It can run in the background, shows progress and an updating time estimate, and keeps verified progress when paused.
3. **Save a backup copy.** Choose where to keep it; the app checks the copy.
4. **Run checks.** Your firmware must match the supported profile. Your own controller records are preserved, and the connected controller is checked against your backup.
5. **Decide whether to install.** You can keep your current setup. A real write requires risk acknowledgments and a separate final confirmation.
6. **Verify and test.** The app checks the result, explains switching to blue mode, and walks through the extra buttons, sticks, triggers and a short vibration test.

For the **no-flash helper**, the wizard explains installing Shizuku, finding Build number, enabling Developer options, pairing through Wireless debugging and allowing this app. It then helps you test M1/M2. Shizuku normally needs starting again after a phone reboot.

Already have native full controls? Choose **“Full controls are already installed — test them.”** There is no need to install the firmware again just to try the wizard.

## Use it in your emulator

Native full controls use **blue/cyan mode: RB + HOME** from power-off. In DuckStation or RetroArch, choose the physical controller and press an extra button when assigning an action.

M1/M2 may be labeled **C/Z**, and T/+ may appear as **Button 1/Button 2**. Turbo and Programming actions become extra buttons in the custom mode.

## What is tested, and what to understand

The controller modification is owner-confirmed on one BSP-D11 starting from firmware 3.13, with a Galaxy Z Fold7 running Android API 36, including use in DuckStation and RetroArch. Matching firmware is checked automatically; other revisions are not accepted by guessing.

The wizard's interface has been tried on the tested phone and reported as user-friendly. Its standalone source build and offline checks pass. Unattended backup/bridge operation and the generalized wizard's integrated physical install/restore flow have not been separately confirmed; they are distinct from the earlier successful controller firmware trial. Compatibility is currently based on one physical controller and one phone.

A firmware write can leave a controller unusable if it fails or the new program cannot start. The backup supports restoration while a recognized controller still responds; it is not a guarantee of recovery from failed boot, and Reset is not a verified rollback button.

**Use at your own risk.** This project is provided “as is,” without warranty. To the extent permitted by law, its authors and contributors are not liable for failed flashes, controllers that stop working, hardware damage, data loss, or other losses resulting from its use.

Your backup and prepared firmware stay local unless you choose to export them. The app contains patch instructions, not someone else's firmware dump. It needs no account or firmware upload.

For help, see the [screen-by-screen guide](docs/WIZARD_GUIDE.md). Technical details live in [Architecture](docs/ARCHITECTURE.md), [Validation](docs/VALIDATION.md), [Compatibility](docs/COMPATIBILITY.md) and [building from source](docs/BUILDING.md).

## License

Original project code and documentation use the [MIT License](LICENSE): you may use, modify and redistribute them, including commercially, while retaining the copyright and license notice. [Third-party components](THIRD_PARTY_NOTICES.md) retain their own licenses; MIT does not relicense the controller manufacturer's firmware.

This is an independent personal project, unaffiliated with BSP/ShanWan or emulator maintainers.

## Help and contributions

[Open an issue](https://github.com/diodiogod/bsp-d11-full-controls/issues/new/choose) for bugs, setup help or compatibility results. Share your controller/phone versions and the app's redacted report. Keep firmware dumps, backups, Bluetooth addresses and signing keys private. See [Contributing](CONTRIBUTING.md).
