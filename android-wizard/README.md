# Guided Android app

Start with the [main README](../README.md), [wizard guide](../docs/WIZARD_GUIDE.md) or [source build instructions](../docs/BUILDING.md).

The app package is `local.d11.wizard`, version 0.1.0. It provides a stock no-flash M1/M2 bridge through Shizuku, plus a native full-controls route with per-unit backup, local patching, verified backup export, live firmware checks, explicit installation/restore confirmation and a physical input/rumble test.

`src/` is the exact application Java source used for the signed release. `assets/patch-profile.json` contains the reviewed sparse patch recipe, not a complete firmware image. `res/` contains the adaptive and themed launcher icon. `artwork/` contains its original editable SVG and previews. Dependency license notices are retained under `assets/licenses/`.

Opening, installing or returning to the app never starts a firmware write. Existing snapshots are kept in private per-unit storage. Keep the same package/signing identity for upgrades; never uninstall or clear app data to bypass a failed check.

The release's original source, documentation and artwork use MIT. Third-party and vendor rights remain separate; see [Third-party notices](../THIRD_PARTY_NOTICES.md).
