# Compatibility and recovery limits

## Tested setup

| Item | Evidence |
| --- | --- |
| Controller | One BSP-D11 unit |
| Starting identity | BSP-D11 firmware 3.13; manufacturer string ShanWan BM-769 |
| Hardware revision | Not independently verified; controller remained closed |
| Phone | Samsung Galaxy Z Fold7, SM-F966B |
| Android | API 36 |
| Native mode | RB + HOME, blue/cyan Bluetooth personality |
| Extra controls | Owner confirms all four work |
| Gradual triggers | Owner affirmed the combined L2/R2 analog-input test question |
| Rumble | Owner confirms physical vibration works |
| Bridge requirement | Owner affirmed the test question requiring the bridge stopped |
| DuckStation / RetroArch | Owner confirms native controller use works in both; versions and games/cores not supplied |

The starting firmware identity and manufacturer strings are compatibility observations, not proof of a PCB revision or authentic hardware identity. An identical model name, LED color or version string on a second controller does not establish that it accepts the same image.

## Connection modes

| Mode | Entry from power-off | Role in this project |
| --- | --- | --- |
| Red | A + HOME | Private stream, inspection/update channel and earlier bridge fallback |
| Blue/cyan | RB + HOME | Working native full-controls target |
| Orange/yellow | X + HOME | Existing Android HID mode; not the new native full-controls target |
| Pink/purple | B + HOME | Existing Wireless Controller/DS4-compatible mode; not the new full-controls target |

The original controller's blue and pink modes were reported to have rumble; orange did not expose it in the owner's tester. That observation does not establish a general Bluetooth limitation. The new native work uses the existing blue personality and its motor-command handling.

## Recovery evidence

The project obtained a full readback snapshot of the owner's unit, booted a minimal custom canary, and successfully restored the saved factory application from that healthy canary. The larger native image subsequently produced owner-confirmed working controls and rumble.

The following are distinct and must not be conflated:

- **Backup:** saved bytes exist for comparison or restoration.
- **Healthy restoration:** a responsive, recognized application can enter the reviewed loader and accept the saved image.
- **Failed-boot recovery:** a separate path can recover a device whose application no longer runs.

The first two were demonstrated in the earlier canary round trip. Independent failed-boot recovery has not been established. The new native-to-previous and native-to-factory packet plans passed offline loader replay; those specific physical round trips have not been reported.

The reset button is not a verified rollback mechanism. There is no demonstrated dual-bank safe image, automatic rollback or custom reset-to-stock safeguard. The snapshot's repeated upper range also must not be described as evidence of a second independent firmware bank.

## Scope of risk

Application/metadata writes, power loss during finalization, or a firmware bug can leave the controller unusable and prevent software restoration. A restore button in an Android app cannot guarantee recovery when the controller cannot run the service that receives it.

The earlier private trial APKs were bound to one unit and are not distributed. The public wizard instead prepares each owner's image from their complete validated snapshot, preserves their records, checks the connected unit and requires explicit confirmation before a firmware-changing operation. It does not accept arbitrary images or unknown profiles. Generalized wizard installation/restore and further controllers still need separate physical validation.

## Remaining observations

- Exact physical Android event labels and numerical trigger ranges were not supplied in the latest report.
- Physical rumble stop, individual motor behavior and long-session idle/reconnect behavior were not separately documented.
- Native use in both emulators is confirmed; exhaustive hotkeys and per-emulator rumble behavior were not separately documented.
- Other phone kernels/key layouts, firmware revisions, boards and BSP models remain unvalidated.

These are evidence boundaries, not reasons to rewrite the already working controller during ordinary mapping tests.
