# Architecture and tradeoffs

## Native input and rumble

```mermaid
flowchart LR
    C[Physical BSP-D11 controls] --> F[Patched application firmware]
    F --> B[Native Bluetooth HID]
    B --> A[Android physical gamepad]
    A --> G[Game or emulator]
    G --> R[Android rumble output]
    R --> B
    B --> M[Existing rumble parser and motor driver]
```

The application reads the existing physical controls and publishes a custom input report in the firmware's Xbox-compatible Bluetooth personality: internal mode 9, personality 4. The user enters this personality with RB + HOME and sees a blue/cyan light.

The input layout contains four stick axes, a hat/d-pad, ordinary buttons, two analog triggers and four additional controls. Native input report 1 has a 10-byte payload. The unchanged rumble format uses output report 3 with an 8-byte payload. Bluetooth framing and report identifiers are separate from these payload lengths.

The existing Bluetooth SDP service serves the modified HID descriptor. The descriptor is 227 bytes. The firmware input mapping is checked against the same codec that the Android virtual-interface test exercised.

## Android compatibility profile

The research build advertises compatibility VID `045e`, PID `0b05`. This selects a host-driver/key-layout combination that accepted both the input layout and rumble on the tested phone. These values are a compatibility mechanism; they do not identify the D11 as Microsoft hardware or establish that every Android device handles it the same way.

An earlier experiment added button fields under the original `045e:02e0` profile. The tested phone received the extra Linux scan codes but translated them to Android `KEYCODE_UNKNOWN`. The project therefore tested an alternative complete input description and compatibility profile on the phone before making the native firmware candidate.

This is why adding four fields to a report, by itself, was insufficient: firmware output, Bluetooth description, kernel parsing and Android key mapping all had to agree.

## Firmware changes

The implementation patches the existing vendor application, preserving the separate boot-loader area. It introduces a native encoder, scopes manufacturer-action bypasses to the custom mode, changes the relevant SDP records, and retains the original native rumble parser and motor driver.

The original application payload length remains 195,340 bytes. The reviewed candidate differs from the saved factory image at 2,361 raw storage bytes, but the updater rewrites the entire application payload and updates metadata. A small byte diff does not make the flash operation a small partial write.

Raw storage offsets, the transformed analysis view, CPU addresses and initialized SRAM are different coordinate systems. The private toolchain validates independent vectors, startup/scatter structures and ROM data anchors before emulation, then verifies inverse-transformed raw edit coverage before accepting a payload.

The red custom stream and its capability marker remain unchanged from the previous full-controls milestone. Tests cover that fallback, but its physical behavior after this latest native update was not separately reported.

## Feature tradeoffs

| Area | Result |
| --- | --- |
| M1/M2 | Independent extra gamepad controls in the custom mode |
| T/+ | Independent controls replace turbo/programming actions in the custom mode |
| Triggers | Gradual values are retained instead of digital-only presses |
| Rumble | Existing parser/driver retained; physical vibration confirmed by owner |
| Shizuku | Unnecessary for native blue-mode input; used by the earlier red bridge and virtual lab |
| Other firmware modes | Outside the new native gate; comprehensive physical regression testing pending |
| Existing pairings and bindings | Changed descriptor/profile can require fresh pairing and rebinding |
| Windows/XInput/console compatibility | Not established for this custom interface |

## Updater boundaries

The private trial requires a recognized unit/image, original boot header, fixed payload hashes, expected marker state, reviewed 4,096-byte block geometry, and an acknowledged loader handoff on the original Bluetooth connection. Every block is readback checked before finalization.

Normal-mode diagnostic keep-awake commands stop before loader entry. The updater does not automatically retry a write, reconnect to a different loader, choose an arbitrary firmware file or restore after failure. Post-write verification is separate from transfer progress: 100% transfer is not proof of boot.

The public wizard reuses those reviewed transfer and entry cores. Instead of embedding a private unit's payload or records, it prepares an image from each owner's validated snapshot, checks the live unit and image, verifies an exported backup, and requires a fresh operation/unit/plan-bound confirmation. Native installation and original restore are real capabilities in the release APK; generalized wizard physical acceptance remains distinct from the earlier private firmware trial.
