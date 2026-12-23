# YOLA Launcher

YOLA is a standalone Android launcher project for Minecraft Bedrock. Its longer-term goal is a native in-game client with a ClickGUI, HUD and game modules. **The current build is not yet an in-game client.**

## Current version

- App version: **0.9.8** (versionCode 35)
- Android application ID: `com.yola.client`
- Minimum Android version: Android 9 (API 28)
- Compile / target SDK: 35
- Languages: Kotlin for the Android app; Rust for the native profile-validation core
- Rust Android ABIs built by CI: `arm64-v8a`, `armeabi-v7a`

The launcher version shown in the UI is read from the generated Android `BuildConfig.VERSION_NAME`, so it stays in sync with the Gradle app version.

## Launcher flow

YOLA's primary flow follows the companion-launcher model: Minecraft Bedrock must already be installed as the Android package `com.mojang.minecraftpe`. YOLA reads the installed package's `versionName` and `longVersionCode`, then starts it through Android's public `PackageManager.getLaunchIntentForPackage` / activity launch flow. The UI explicitly marks in-game YOLA compatibility as unverified. Importing another APK is optional and is used only for read-only diagnostics; it is not needed to launch the installed game.

The launcher can confirm that Android accepted the launch request and that the user later returned to YOLA. It cannot infer world state, player data, or whether a game session entered a world. Module profiles are currently YOLA-side settings and do not alter Minecraft. The in-app HUD/ClickGUI remains a preview.

## Implemented

- Runs as a separate Android launcher application.
- Detects the installed Bedrock package `com.mojang.minecraftpe` and can start that installed app through Android's public launch-intent API.
- Imports one user-selected Minecraft APK into YOLA's private storage; the flow uses Android's document picker and does not ask for broad storage access.
- Checks the APK package ID and records its Android signing identity. A signer mismatch does not block read-only APK inspection; it marks the package unverified, and unverified packages remain ineligible for code execution. This is not a Minecraft licence check.
- Extracts `lib/arm64-v8a/*.so` entries, validates the full ELF64 little-endian AArch64 shared-library header (ET_DYN and bounded program-header fields), writes SHA-256 hashes and a manifest, and rechecks staged-library integrity on restore.
- Estimates extracted native-library size before writing and requires enough private storage for the libraries plus a 64 MiB reserve.
- Rechecks free private storage before each extraction chunk and removes incomplete staging data if the reserve cannot be preserved.
- Validates restored native-library manifests with bounded file size, exact inventory count, per-library and aggregate size limits, and overflow-safe byte accounting.
- Checks free private storage during APK copying and preserves the same 64 MiB reserve.
- Removes superseded imported APKs and extracted native-library directories only after the replacement metadata has been synchronously saved; cleanup is constrained to YOLA's private import/runtime folders.
- Excludes imported APKs and extracted runtime libraries from cloud backups and device-to-device backup transfers, while leaving profiles and ordinary app settings eligible for backup.
- Parses `DT_NEEDED` and `DT_SONAME` metadata and produces a dependency-first inventory for packaged libraries. Dependencies absent from the APK remain explicitly unresolved; YOLA does not guess that Android provides them.
- Reads defined exported ELF64 function symbols from `.dynsym` through SysV `DT_HASH` or GNU `DT_GNU_HASH`; highlights possible `JNI_OnLoad`, `ANativeActivity_onCreate` and `Java_*` entry symbols without executing or calling them.
- Separately lists externally bound ELF64 function imports (`STT_FUNC` / `STT_GNU_IFUNC` with `SHN_UNDEF`) from the root game library; these are symbol-level requirements only and are not claimed to be resolved by the Android device.
- Compares root-library function imports with exports from the packaged libraries in the game's transitive `DT_NEEDED` dependency order, reporting possible providers and names not exported by packaged dependencies without asserting that the Android linker will resolve them.
- Resolves `android.app.lib_name` using Android's documented `System.loadLibrary` basename convention (default `main`) and checks whether the corresponding `lib<name>.so` exists among the imported ARM64 libraries.
- Selects the native Activity from DEX superclass evidence and per-Activity metadata; when multiple candidates remain, reports ambiguity instead of choosing the first PackageManager entry. It uses that Activity's `android.app.lib_name` / `android.app.func_name` values and checks the corresponding entrypoint export.
- Reads DEX `method_ids`, `proto_ids` and `class_data_item` to identify `ACC_NATIVE` declarations, generate short/long JNI-mangled names, and compare those names with the root game library's exported symbols. Overloaded methods require the long signature form for a reported name match.
- Loads the Rust core in the YOLA process to validate and persist module profiles.
- Inspects imported APK DEX files, declared Android Activities, Application class and `android.app.lib_name` metadata without executing imported code or loading its native libraries.
- Performs bounded, read-only DEX 035–040 class-table analysis to trace declared Activity superclasses and distinguish GameActivity / NativeActivity / ordinary Activity ancestry; DEX 041 is reported unsupported rather than misparsed.
- Provides an in-app ClickGUI-style module manager with category filters, search, persistent toggles and Rust-side profile validation; these controls currently configure the YOLA lab, not Minecraft.
- Provides up to eight named module profiles. Profiles can be created from the active configuration, switched, deleted (the final profile is protected), exported as JSON to the clipboard, and imported after Rust-side schema and module validation.
- Synchronizes the HUD editor's crosshair-size setting with the in-app preview so the two YOLA screens show the same value.
- Provides a draggable HUD layout editor with per-widget position persistence; the canvas is a YOLA preview and is not rendered over Minecraft.
- Shows an in-app HUD / module preview scene that is separate from Minecraft.
- Displays advisory device diagnostics: Android API level, supported ABIs, system-reported OpenGL ES version, physical RAM and free private storage.
- Displays the installed Minecraft `versionName` and `longVersionCode`; explicitly warns that YOLA's in-game integration has not been validated for that build.

Profile import/export currently covers the module configuration JSON. HUD widget positions remain device-local layout preferences and are not yet bundled into exported profiles.

Details of the APK import pipeline and its limitations are in [docs/GAME_APK_IMPORT.md](docs/GAME_APK_IMPORT.md). The native game-runtime integration status and remaining host requirements are documented in [docs/ANDROID_GAME_RUNTIME.md](docs/ANDROID_GAME_RUNTIME.md).

## Not implemented yet

The following are **not** available in this build:

- Hosting or launching the imported APK as a game inside YOLA.
- A YOLA-owned Bedrock GameActivity/native glue host for the imported APK. DEX inventory alone does not register or launch an Activity declared by an uninstalled APK.
- Loading the imported native libraries into Minecraft.
- In-game ClickGUI, HUD rendering, player/world data access, or modules that affect the Minecraft game.
- Split APK sets, XAPK/APKS containers, OBB files, or installation of imported APKs.

The **Launch Minecraft** action starts the already-installed Minecraft app as a separate Android application. Importing an APK stores it, extracts and verifies its ARM64 libraries, and performs read-only DEX/manifest inventory. Imported DEX and native libraries are not executed or loaded. No in-game menu/HUD is active in this build.

Android isolates applications in separate processes and UIDs. YOLA does not inject into or modify the separately installed Minecraft app. YOLA also does not use inline hooks, executable signature-scan hooks, memory patching, or binary patching in an imported game process. The imported APK remains inert until a documented, build-compatible host contract is established.

## Compatibility and trust

YOLA currently has **no declared or device-verified supported Bedrock build**. The Atlas Client website listed Bedrock **26.62** as its current supported version on December 23, 2026; that is Atlas's compatibility claim, not a YOLA support claim ([Atlas](https://atlasclient.net/downloads)). Samsung device support is also unverified. No physical-device test results are currently claimed.

The RAM, OpenGL ES and storage thresholds shown by YOLA are preliminary YOLA preflight heuristics, not official Minecraft requirements or certification.

A signing-identity match against the locally installed Minecraft package is a local comparison only. It does not independently prove licensing or verify the APK against an externally pinned Microsoft certificate. When Minecraft is not installed, the publisher identity cannot be confirmed by that local comparison. An unverified APK must not be treated as trusted runtime input.

## Build and CI

GitHub Actions builds the Rust core for Android, runs Rust core and Android unit tests, builds debug and optimized unsigned release APKs, and verifies the package ID and version metadata. If all release-signing secrets are configured, CI additionally signs a separate release APK and verifies its APK signature. Without those secrets, CI publishes only the unsigned release APK.

The workflow pins Gradle 8.14.8 and uses the Gradle Actions cache, rather than relying on the runner's preinstalled Gradle version.

### Optional release signing

To enable CI signing, create and securely back up a project-owned Android upload/release keystore. Do not commit the keystore or passwords to the repository. Add all four GitHub Actions repository secrets under **Settings → Secrets and variables → Actions**:

- `YOLA_RELEASE_KEYSTORE_BASE64`: the keystore file encoded as one Base64 string (for example, `base64 -w 0 yola-release.jks` on GNU/Linux).
- `YOLA_RELEASE_KEY_ALIAS`: the alias stored in that keystore.
- `YOLA_RELEASE_STORE_PASSWORD`: the keystore password.
- `YOLA_RELEASE_KEY_PASSWORD`: the key password.

Configure all four secrets together or leave all four unset. A partial configuration intentionally fails CI. When configured, the workflow keeps the unsigned APK and also uploads `YOLA-Launcher-Android-<version>-release.apk`, then runs `apksigner verify` and prints the signing certificate details. The signing key is never generated by CI; the project owner must create, protect and back up it. Losing the key can prevent future in-place Android updates.

- [Repository](https://github.com/Crocodil-client/YOLAClient)
- [Android + Rust CI workflow](https://github.com/Crocodil-client/YOLAClient/actions/workflows/android.yml)
- [APK import implementation notes](docs/GAME_APK_IMPORT.md)

CI artifacts contain:
- `YOLA-Launcher-Android-<version>-debug.apk`
- `YOLA-Launcher-Android-<version>-release-unsigned.apk`
- `YOLA-Launcher-Android-<version>-release.apk` (only when signing secrets are configured)

Local test commands, from the repository root:

```sh
cd native/yola_core
cargo test

cd ../..
gradle :app:testDebugUnitTest
```

A successful build or unit-test run is not evidence that Bedrock starts inside YOLA or that the client works on a particular phone.
