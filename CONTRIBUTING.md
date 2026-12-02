# Contributing

Use [Issues](https://github.com/diodiogod/bsp-d11-full-controls/issues/new/choose) for bugs, questions and compatibility reports. Pull requests are welcome. Start with the [build and test instructions](docs/BUILDING.md).

## Useful reports

Describe the exact controller model and known firmware version, phone model, Android/API version, Bluetooth mode and tested application/version. Say whether the controller is stock or already modified. Do not open hardware simply to fill in an unknown revision.

For input results, distinguish:

- Ordinary controls and each extra button separately.
- Actual Android key labels versus physical button labels.
- Gradual trigger values versus simple on/off presses.
- A listed vibrator versus physical vibration and a successful stop.
- Native physical input versus a temporary virtual controller or active bridge.
- Input tester success versus completed emulator bindings and gameplay.

Do not attach raw firmware, complete snapshots, private APKs, Bluetooth addresses, unit records or signing keys to public reports. A short redacted result is sufficient for initial compatibility discussion.

## Changes and validation

Keep container offsets, CPU addresses, raw storage and SRAM separate. Validate layout independently before emulation, initialize startup RAM, and verify inverse-transformed raw coverage for every firmware edit.

Bind candidate tests to the exact image under review. Keep virtual Android acceptance, offline machine-code tests and physical results distinct. Never describe successful transfer, a disconnect or a reset as proof of boot or recovery.

A contribution must not add automatic flashing, retries, fallback resets or relaxed write eligibility to work around a timeout. Normal keep-awake commands must not enter a loader/transfer flow.

Source changes need a clean build and relevant offline checks before release. Hardware trials require an exact-unit plan; an issue report does not itself authorize a firmware write.
