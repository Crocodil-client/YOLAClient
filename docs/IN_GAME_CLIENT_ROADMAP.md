# YOLA Android Launcher and In-Game Client Roadmap

## Product requirement

YOLA must be a **standalone Android launcher application**, not a mod that has to be imported into LeviLauncher and not an Android overlay. The user opens YOLA Launcher, sees the Minecraft installation, and starts Minecraft from YOLA.

YOLA has not declared a supported Bedrock build. Atlas's public site listed 26.62 as its current supported version on December 23, 2026; this is a competitor compatibility claim, not evidence of YOLA support. Select a YOLA target only after the installed package build and a permitted integration path are verified on a physical device.

## Current implementation after the launcher reset

The `main` application is Kotlin + Jetpack Compose and has its own Android application ID: `com.yola.client`.

The launcher currently:

- checks for the standard Minecraft Android package `com.mojang.minecraftpe`;
- reads the installed package `versionName` and `longVersionCode`, and clearly labels YOLA in-game compatibility as unverified;
- launches the game with Android's public `PackageManager.getLaunchIntentForPackage()` API;
- opens the Google Play listing if the game is not detected;
- does not request `SYSTEM_ALERT_WINDOW`;
- does not register or start an overlay foreground service;
- does not require a `.mcpack` or `.levipack`.

The Android manifest declares only the Minecraft package in `<queries>`, which is the narrow package-visibility declaration required for checking that app on Android 11 and later. Android documents package visibility and this declaration here:

- https://developer.android.com/training/package-visibility/declaring
- https://developer.android.com/reference/android/content/pm/PackageManager#getLaunchIntentForPackage(java.lang.String)

## What this launcher does not do

This launcher build does not inject native code into Minecraft, patch its files, read its process memory, render a HUD inside the game, or provide an in-game ClickGUI. The current launcher APK only starts the official installed Minecraft application.

Android's application sandbox assigns apps distinct UIDs and isolates their resources and processes. A normal separately installed launcher cannot simply put its own `.so` library into Minecraft's private process. See:

- https://source.android.com/docs/security/app-sandbox

Consequently, a library compiled for LeviLauncher/Preloader is not a standalone launcher. The LeviLauncher-specific native package is not part of this branch's APK build. The earlier behavior-pack prototype is also not part of this launcher and has been removed from this branch.

## Feasibility gate for an in-game client

Before implementing ClickGUI, HUD, or game modules, identify a lawful, documented integration surface that works with the exact target Minecraft Android build and can be tested on a physical device. The selected approach must establish:

1. who owns the Minecraft process and rendering surface;
2. how YOLA's UI obtains input and displays in-game;
3. how the integration is installed and updated without requiring a different third-party launcher;
4. which Minecraft versions and Android ABIs are supported;
5. reproducible runtime evidence on the target device.

Do not label a resource pack, behavior pack, external overlay, or LeviLauncher mod as the native YOLA client. Do not claim access to FPS, ping, coordinates, inventory, world state, or player data until the relevant source is demonstrated.

## Acceptance criteria

### Standalone launcher milestone

- [x] A separate YOLA Android application is the entry point.
- [x] The launcher detects the standard Minecraft Bedrock package.
- [x] The launcher starts Minecraft through Android's public launch-intent API.
- [x] The launcher does not require overlay permission or a third-party launcher.
- [x] The launcher APK build is automated with GitHub Actions.
- [ ] Verify installation detection and game launch on the target Samsung device.
- [ ] Record the installed Minecraft package name, `versionName`, `longVersionCode`, Android release and ABI on each test device.

### In-game client milestone

- [ ] Select and document a supported integration surface.
- [ ] Prove in-game rendering and input handling on one explicitly selected and documented Bedrock build.
- [ ] Add one minimal in-game module and verify its runtime behavior.
- [ ] Only then expand the module manager and HUD.

A successful Gradle build proves APK compilation, not game launch or in-game integration. The real-device checks remain mandatory.


## Performance and integration foundation (v0.3.0)

### Launcher optimization
- Removed unused extended Material Icons and lifecycle-runtime dependencies from the launcher module.
- Added an R8/minified, resource-shrunk release build while retaining the debug build for diagnostics.
- CI now builds both debug and unsigned release APKs. The unsigned release APK is not install-ready for normal distribution until it is signed with the project's release key.
- These changes optimize the launcher package/build; they do not change Minecraft rendering, simulation, memory use, or FPS.

### Bedrock integration boundary
The supported Creator Script API exposes world/player scripting and UI forms such as ActionFormData; it is not a documented API for injecting a persistent third-party native HUD or ClickGUI into the Minecraft Android renderer. An Add-On UI is not equivalent to a native client.

YOLA will not claim native in-game integration until a documented, version-compatible integration point is identified and proven on a physical Android device. Do not use process injection, memory patching, binary modification, or protection bypass as a substitute.

### Next verification gates
1. Build debug and release variants in CI and compare APK sizes.
2. Install the debug build on the target Samsung device; verify package detection and Minecraft launch.
3. Record the exact Minecraft package version/build and Android version/ABI from the test device.
4. Evaluate official Add-On/Script API capabilities separately from the native-client requirement.
5. Only implement an in-game feature after its rendering and input path is documented and tested.


## Broad Samsung support target

YOLA must not be hard-coded for one Galaxy model. The launcher minimum OS target is Android 9 (API 28). Runtime checks are advisory only; they must not claim that a device is compatible solely because its manufacturer is Samsung. Compatibility must be validated against the exact Minecraft release, Android version, GPU/OpenGL ES driver, available RAM, and physical-device launch tests. Maintain a test matrix across representative Galaxy A, M, F, and S series devices where hardware is available; do not claim every model has passed until it has been tested.


## Clarified product requirement: companion launcher with in-game client goal

YOLA follows the companion-launcher model: Minecraft Bedrock is installed separately, and the user opens YOLA to configure profiles and start the installed game. Atlas publicly describes the same user-facing flow: Minecraft from Google Play is required, the user launches Minecraft through Atlas, then opens its in-game mod menu. Atlas's public materials do not explain the internal Android integration mechanism, so YOLA must not assume or claim that mechanism.

### Required product architecture
- A standalone YOLA Android launcher that detects the installed `com.mojang.minecraftpe` package and starts it through Android's public launch-intent API.
- No imported APK is required for normal game launch. Optional APK import is limited to read-only diagnostics and must not modify the installed game.
- YOLA-owned module profiles and settings must persist in the launcher.
- The long-term goal remains a real in-game menu/HUD and useful modules backed by live game data. Those features are not implemented until a compatible integration surface is found and verified.
- Keep the agreed constraints: no Android system overlay, no injection into the separately installed Minecraft process, no on-disk APK modification, no LeviLauncher dependency, and no required manual `.mcpack`/ `.levipack` import.

### Current code gap
YOLA currently launches the installed Minecraft application through Android's public PackageManager launch intent. It reads installed package version metadata and can report when the user returns to YOLA. It does not receive callbacks from Minecraft, know whether a world was entered, read player/world state, or render inside the game's surface. The module workspace remains a YOLA-side preview and profile editor, not an in-game client.

### Platform feasibility
Android's public launch-intent API starts another installed application; it does not grant the launcher access to that application's process, rendering surface, memory, or live game objects. The public Atlas site documents its user-facing launcher flow and advertised in-game features, but not enough implementation detail to reproduce its internal mechanism. A repository associated with Atlas is not sufficient evidence of how its released Android application connects to Minecraft.

Before implementing an in-game feature, identify a documented integration path that meets the constraints above and prove it with the exact installed Minecraft build on a physical Android device. If no such path is available, report the limitation rather than silently adding an overlay, process injection, APK patching, or fabricated game data.

References:
- Atlas Client public product description and usage: https://atlasclient.net/
- Atlas Client Google Play listing: https://play.google.com/store/apps/details?id=net.atlasclient.atlaspe
- Android package visibility: https://developer.android.com/training/package-visibility/declaring
- Android PackageManager launch intent: https://developer.android.com/reference/android/content/pm/PackageManager#getLaunchIntentForPackage(java.lang.String)
- Android application sandbox: https://source.android.com/docs/security/app-sandbox

### Acceptance criteria

#### Companion launcher milestone
- [x] A separate YOLA Android application is the entry point.
- [x] The launcher detects the standard Minecraft Bedrock package.
- [x] The launcher starts Minecraft through Android's public launch-intent API.
- [x] The launcher does not require overlay permission or a third-party launcher.
- [x] The launcher APK build is automated with GitHub Actions.
- [ ] Verify installation detection and game launch on physical Android devices.
- [ ] Verify installed Minecraft package version/build and Android ABI on each test device.

#### In-game client milestone
- [ ] Identify a compatible integration surface that respects the constraints above.
- [ ] Prove in-game rendering and input handling on a specific Minecraft build.
- [ ] Add one minimal in-game module backed by live game data and verify it on a device.
- [ ] Only then expand the in-game module menu and HUD.

A successful Gradle build proves APK compilation, not game launch or in-game integration. Physical-device checks remain mandatory.

## Atlas Android research (checked 2026-12-23)

The current Atlas Google Play listing says Minecraft from Google Play is required and describes Atlas as a launcher with in-game features. The official Atlas website describes launching Minecraft through Atlas and currently lists Bedrock 26.62. The official Atlas GitHub organization exposes a Dobby fork described as a multi-platform hook framework, plus translations and an old website repository. The existence of that fork alone does not prove that the released Android app uses Dobby or reveal its runtime integration method.

The Latite website, from the same developer ecosystem, describes its Windows client as a DLL client and explicitly says DLL injection is not a mobile strategy; it only says Atlas uses an alternative strategy without documenting it. Therefore, the Android implementation path remains unverified from public source material. YOLA must not copy or assume an undocumented hook/loader design, and must not call its companion launch flow an in-game integration.

Sources:
- https://play.google.com/store/apps/details?id=net.atlasclient.atlaspe
- https://atlasclient.net/downloads
- https://github.com/AtlasClientMC
- https://latite.net/ (FAQ, question 13)

## YOLA workspace prototype

The 0.8.0 work adds an **app-side configuration workspace**, not the in-game integration milestone:

- ClickGUI-style module manager backed by the existing Rust module catalog and profile validator.
- Category filtering and text search for the current catalog.
- Persistent module enable states.
- A draggable HUD layout canvas with per-widget normalized positions saved in YOLA preferences.
- A saved crosshair-size setting and a layout reset action.

The canvas labels unavailable game values explicitly (for example, FPS has no game data and coordinates/CPS/armor are marked as demo data). It does not render on the Minecraft surface and does not read the live world/player state. The workspace is useful for UI and profile development, but it does not close the platform integration feasibility gate above.
