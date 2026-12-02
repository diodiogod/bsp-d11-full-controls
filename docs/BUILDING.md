# Build from source

Most users should install the signed APK from [Releases](https://github.com/diodiogod/bsp-d11-full-controls/releases/latest). Building is for contributors. It does not require a controller or firmware dump.

## Dependencies

- Python 3.10 or newer, standard library only.
- JDK 17 or newer, with `JAVA_HOME` set or `java` and `javac` on PATH.
- Android SDK Platform 35 and Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK.

With Android SDK command-line tools installed:

```text
sdkmanager "platforms;android-35" "build-tools;35.0.0"
python scripts/test.py
python scripts/build_apk.py
```

The first run downloads Gson 2.13.2, Shizuku 13.1.5 and AndroidX Annotation 1.3.0 from their upstream Maven repositories. `dependencies.lock.json` pins both downloaded artifacts and extracted classes jars by SHA-256. Nothing is downloaded from the research workspace. Subsequent runs verify and reuse the ignored `.cache` directory.

The default output is `build/D11-Full-Controls-Wizard-0.1.0-unsigned.apk`. It must be signed before installation. This small Java app uses Android's SDK command-line tools directly; it has no Gradle project or generated firmware source dependency.

Overrides are available for `--jdk`, `--sdk`, `--android-jar` and `--build-tools`. Run either script with `--help` for details.

## Signing your own build

Create your own keystore outside this repository. Pass its path with `--keystore` and its alias with `--alias`. Set `D11_STORE_PASSWORD` and `D11_KEY_PASSWORD` in your local environment. The build passes environment-variable names to Android's signer; it does not write passwords to a report.

```text
python scripts/build_apk.py --keystore /path/to/your-key.jks --alias your-alias
```

The maintainer's key is private and is not needed to build. A build signed with your own key cannot replace the official app with the same package name. Keep existing backups and app data before changing application identity; do not uninstall just to bypass a signature mismatch.

`build/build-report.json` records source/resource/asset/dependency hashes and the resulting APK checksum. A locally built signed APK can have a different complete-file checksum because of signing and ZIP metadata. The release evidence compares compiled application bytecode and every asset with the reviewed release APK.

## Tests and private inputs

The default test command uses synthetic transfer and snapshot bytes, plus malformed input and policy checks. Supported-firmware tests are explicitly skipped when the user's firmware is absent; they are not reported as passing.

For full Python/Java firmware parity tests, optionally supply your own complete supported original snapshot:

```text
python scripts/test.py --stock /path/to/your-original-snapshot.zip
```

You can also set `D11_TEST_NATIVE` to your own known-good native application payload for the optional independent-reference comparison. Test vectors and generated images stay under ignored `build/`. Never commit or upload them.

Historical firmware CPU emulation and the frozen snapshot-upgrade fixture were checked in the private development workspace. Their vendor/owner inputs are not included in this repository. Those historical results are documented separately from the public, reproducible host suites in [Validation](VALIDATION.md).
