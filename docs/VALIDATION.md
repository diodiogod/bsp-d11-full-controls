# Validation and evidence

This summary is current as of December 1, 2026. Private logs, firmware dumps, unit records and private trial APKs are excluded from the source repository.

## Physical controller result

The owner first reported that blue mode worked perfectly, then answered yes to a question covering all four extra controls, gradual L2/R2 input, rumble and a stopped bridge. The follow-up explicitly reiterated that rumble and all four buttons work. The owner subsequently confirmed native controller use in both DuckStation and RetroArch. Exact versions, games/cores and individual hotkey or per-emulator rumble tests were not supplied.

This establishes a user-confirmed functional milestone on the tested unit. It is not an agent-captured event trace or a fresh post-flash checksum report. The candidate and private APK were archived alongside their build records; the specific binary identity remains a contextual association with the immediately preceding trial.

## Android virtual-interface test

Before the native firmware trial, the Fold7 accepted a temporary Bluetooth-style virtual controller with the exact proposed descriptor and compatibility profile:

- One input device and 13 ordinary key down/up pairs.
- `BUTTON_C`, `BUTTON_Z`, `BUTTON_1` and `BUTTON_2` as distinct Android events.
- A plus all four extras held simultaneously.
- All four stick axes with multiple values and both ends of their range.
- Six distinct levels on each trigger.
- A nonzero kernel rumble command followed by a zero-motor command.

The virtual device did not connect to the physical controller or make it vibrate. That test proved host acceptance of the proposed interface; the later owner report supplied physical operation evidence.

Descriptor SHA-256: `11a1e2103c6a539e041c4b2a6a0558e576bd767f7361b4930227f7e55225d6f2`.

## Offline firmware checks

All six accepted firmware reports were bound to the same candidate hash in the private audit. A stale report from an earlier candidate is not accepted. The image/hash records remain private because the build contains unit-specific material.

| Check | Scope/result |
| --- | --- |
| Native input encoder | 4,129 comparisons against the input oracle |
| Native action gates | 1,224 mode/personality/flag combinations |
| Native idle activity | 26 cases, including active input and neutral jitter |
| Native dispatcher filtering | 320 stock-body comparisons; HOME retained, T/+ actions suppressed |
| Native control pipeline | 112 cases through stock scan/debounce, publication and modeled transport |
| Red report regression | 6,144 reports |
| Red dispatcher regression | 2,400 comparisons |
| Red pipeline regression | 112 cases |
| Startup | Both modeled reset branches reach application entry with matching initialized SRAM |
| SDP serving | Existing firmware provider serves the exact phone-tested description |
| Rumble | Existing parser/dispatcher processes nonzero and later stop outputs |

GPIO inputs, connection readiness and radio delivery were modeled where noted. These checks do not model every interrupt, hardware peripheral, configuration interaction or real-time scheduling condition.

## Private trial and loader checks

The private trial build passed 586,451 transfer checks, 5,795 identity/read-bound checks, 1,454 same-link entry-gate checks and 212 image-policy checks. These counts are assertions across test cases, not distinct physical flashing trials.

Exact Java packet plans for installation, return to previous full-controls firmware, and return to factory firmware were replayed through the saved native loader code. Each plan used 190-byte packet limits, 4,096-byte blocks, 48 readback checks and 1,147 commands. The replay checked payload equality, final boot header and preserved boot/settings ranges.

Offline replay is not physical power-loss testing or failed-boot recovery proof. The earlier healthy canary-to-factory restoration is the demonstrated physical restoration path.

## Still to validate

Exhaustive emulator hotkeys and per-emulator rumble details; physical rumble stop/motor details; long-session idle/reconnect behavior; additional controllers/phones; and independent recovery when the application cannot boot. Native use in DuckStation and RetroArch is already user-confirmed.

The machine-readable [validation summary](../evidence/validation-summary.json) keeps these evidence levels separate.

## Reusable patcher

The subsequent offline core passed26 tests from a clean source folder without research helpers or third-party Python packages. Its output for the owner's original snapshot exactly matches the archived native application that worked physically. It preserves32 synthetic unit-record variants, rejects160 unsupported application mutations, retains the original backup/restore bytes and rejects edited plans even if their local hashes are changed.

These tests exercise automatic per-unit preparation. They do not represent additional physical controllers. No new firmware write was performed for packaging.

## Guided Android app

The local wizard APK passed470 pure Java/core checks across212 input vectors, including34 accepted owner/synthetic snapshots and177 rejected inputs. Its generated owner payload matches the archived working native payload exactly. The input-test model requires independent button down/up observations, gradual trigger values, stick ranges and an explicitly requested/confirmed vibration test.

The copied transfer/entry cores passed580,713 transfer assertions and1,454 entry-gate checks. Snapshot reading/storage passed440,146 checks, and a frozen v0.3 checkpoint loaded and re-saved without changing progress or data. Native-loader replay accepted both exact wizard-generated install and original restore plans, each with48 block readbacks. Five additional fixed live boot-code read queries were replayed without flash changes.

APK checks cover its signing identity, permissions, profile, compiled sources and assets, and exclusion of owner records/full firmware assets. The owner has since tried the wizard interface and reported it as user-friendly. Detailed permission-flow, unattended backup/bridge and generalized wizard install/restore acceptance remain unconfirmed. Those limits do not retract the owner's earlier native-firmware/emulator success.

## Public source and release checks

The standalone source build fetches hash-pinned dependencies directly from Maven and does not import the research workspace. Its DEX bytecode, all APK assets and compiled icon resources match the signed v0.1.0 release. No controller operation was performed for source packaging.

The default public suites pass 11 Python tests (one firmware-dependent class explicitly skipped), 88 Java wizard checks, 580,713 synthetic transfer checks, 1,454 entry-gate checks and 933,970 synthetic snapshot checks. Supplying a private supported original snapshot enables all 26 Python tests and 470 Java wizard checks across 212 vectors. These are host assertions, not additional physical units. See [the release evidence](../evidence/release-0.1.0.json).
