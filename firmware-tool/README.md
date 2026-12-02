# BSP-D11 offline patcher

Prepare native full-controls firmware automatically from **your own extracted firmware**. No AI agent, firmware editing, cloud account or network connection is needed for a supported input.

This command-line tool implements the reusable offline patch engine. The guided Android app includes backup and installation; this Python tool never connects to a controller or flashes anything.

## Supported profile

The built-in profile targets the same BSP-D11 3.13 application and loader layout as the working native-controls implementation. The physical result was confirmed on one BSP-D11 and a Galaxy Z Fold7 running Android API36, including native use in DuckStation and RetroArch.

The tool checks the application fingerprint, boot-loader code, independent layout anchors, normal boot metadata and the observed snapshot alias pattern. Only the two specifically reviewed six-byte unit records may differ inside the application. Other unknown application/code differences are rejected, even if the model/version name matches.

Each owner's two matching records are preserved. Settings outside the application remain in the exact original backup. No owner's firmware dump, pairing binding, records, signing keys or prebuilt application payload is included in this source folder.

## What the prepared firmware provides

- M1, M2, T and + as four extra Android inputs.
- Gradual L2/R2 input and native rumble.
- Blue/cyan native Bluetooth operation through RB + HOME, without a gameplay bridge.
- The previous red full-controls stream retained for the compatible bridge fallback.

Manufacturer turbo/macro/programming actions are repurposed in the custom modes. Support for other boards/phones is not established by this one-unit result.

## Use

Requires Python3.10 or newer. No third-party Python packages are needed. Open a terminal in this folder after extracting the source ZIP.

First obtain your own **complete inspector snapshot ZIP**, containing `manifest.json` and `flash-range.bin`. Partial exports, arbitrary bare dumps and vendor DAT downloads are not admitted as personal backups.

```text
python -m d11patch inspect "D11-readback-snapshot.zip"
python -m d11patch prepare "D11-readback-snapshot.zip" --output-dir "my-controller-plan"
python -m d11patch verify "my-controller-plan"
```

The output directory must not already exist. A failure never authorizes a force option or manual replacement of a mismatched byte.

The new private directory contains:

| File | Purpose |
| --- | --- |
| `backup.zip` | Your original input archive, unchanged |
| `original-normal.bin` | Your original195340-byte application for a matching restore workflow |
| `native-normal.bin` | Your patched195340-byte application |
| `plan.json` | Profile, source/output hashes, private device binding, edit scope and installation prerequisites |

These outputs contain **your private controller data**. Keep them private. The source distribution itself contains no owner's firmware.

`verify` reopens the original backup and recomputes the entire patch. Merely updating a hash in an edited plan cannot make a changed payload pass. A recognized already-native snapshot is reported as such; the tool does not patch it again or invent a factory backup from it.

## Installation boundary

The output binaries are raw application payloads, not complete chip images or vendor update containers. There is no `flash` command or device transport in this package. The existing private unit-specific updater is not a general installer for these plans.

A future installer must recheck the live controller against the backup and profile, verify the actual loader limits, use the established same-link transition and readbacks, and verify boot afterward. Passing an offline profile check does not independently identify a hardware revision.

Earlier healthy custom-canary-to-factory restoration worked physically. Recovery after an application cannot boot remains unverified; an original backup does not itself establish such a recovery path.

## Tests

The standalone suite checks snapshot/JSON/ZIP validation, recipe integrity and bounds, and admission checks with Python optimization enabled:

```text
python -m unittest discover -s tests -v
```

Integration tests require a compatible original snapshot supplied locally. No real firmware fixture is distributed. For PowerShell:

```powershell
$env:D11_TEST_STOCK = "D11-readback-snapshot.zip"
python -m unittest discover -s tests -v
```

If available, `D11_TEST_NATIVE` can point to an independently archived native application payload for exact reproduction comparison. Without those inputs the relevant tests are explicitly skipped, not reported as passed.

The development integration checks reproduce the known working owner's payload, exercise32 synthetic unit-record variants, reject160 unsupported application changes, preserve external settings and original backups, reject altered plans, and exercise the CLI. Synthetic variants test data preservation; they are not additional physical controllers.

## Adding support

Ordinary owners with a matching profile need no AI agent. An unsupported firmware version requires a reviewed new profile and appropriate validation by a maintainer; the program never asks an AI to invent a patch on the fly.

Original project code and documentation are licensed under the [MIT License](LICENSE). [Third-party and vendor material](THIRD_PARTY_NOTICES.md) retains its own licensing. Use at your own risk: to the extent permitted by law, the authors and contributors are not liable for failed flashes, hardware damage or data loss. The software is provided as is, without warranty.

The guided APK and matching source are available in the main repository. See the [main README](../README.md) and [build instructions](../docs/BUILDING.md).
