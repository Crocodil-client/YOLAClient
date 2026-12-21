# YOLA Android Launcher and In-Game Client Roadmap

## Product requirement

YOLA must be a **standalone Android launcher application**, not a mod that has to be imported into LeviLauncher and not an Android overlay. The user opens YOLA Launcher, sees the Minecraft installation, and starts Minecraft from YOLA.

The first reported target is Minecraft Bedrock Android 1.26.40. The exact device model and installed package build still need real-device verification.

## Current implementation after the launcher reset

The `main` application is Kotlin + Jetpack Compose and has its own Android application ID: `com.yola.client`.

The launcher currently:

- checks for the standard Minecraft Android package `com.mojang.minecraftpe`;
- reads the package version name when available;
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
- [ ] Verify the installed Minecraft package name and exact 1.26.40 build on that device.

### In-game client milestone

- [ ] Select and document a supported integration surface.
- [ ] Prove in-game rendering and input handling on Minecraft 1.26.40.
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


## Clarified product requirement: integrated YOLA launcher

The product is a standalone YOLA Android launcher that owns the Minecraft launch workflow and integrates YOLA client features into the gameplay session. It is not a companion app that merely starts the system-installed Minecraft package, not a LeviLauncher add-on, not an Android overlay, and not a manually imported `.mcpack`/`.mcaddon`.

### Required product architecture
- A YOLA-managed Minecraft instance/version flow using an authentic user-owned Minecraft installation.
- A client integration/runtime owned and packaged by YOLA.
- In-game rendering and touch-input integration proven on the exact supported Minecraft build.
- An in-game module menu and HUD backed by real runtime data; unavailable data must be reported, never fabricated.
- Version/ABI/device capability checks and fail-closed behavior when an integration is not validated.

### Current code gap
The existing YOLA 0.4.0 branch still uses Android `PackageManager.getLaunchIntentForPackage()` to start the separately installed Minecraft app. It does not own a Minecraft runtime and cannot attach a YOLA renderer or module runtime to that separate process. The current APK is therefore only a launcher shell and must not be described as an integrated client.

### Platform feasibility
Microsoft's public Bedrock Script API supports behavior-pack-based forms and DDUI, but that does not provide a native in-process renderer/input API for a standalone launcher. Independent third-party launcher projects demonstrate a different architecture: import a user-owned Minecraft APK, create an isolated instance, and load a native client runtime alongside the game. Those projects document native hooks/patches and per-build compatibility requirements; this is not a supported Mojang extension interface and must not be assumed to work for 1.26.40 or every Samsung device without exact-version testing.

References:
- https://learn.microsoft.com/en-us/minecraft/creator/documents/scripting/intro-to-ddui?view=minecraft-bedrock-stable
- https://github.com/ChimeraAnt-DEV/CaramelClient
- https://github.com/ChimeraAnt-DEV/CaramelClient/blob/main/docs/guide/compatibility.md

### Gate before implementing the native client core
Do not add mock HUD/ClickGUI screens or advertise integration before a legal and technically verified launch/runtime path exists for the exact game build. Keep launcher optimization work separate from actual in-game rendering and feature work. A CI APK build is not evidence of native integration.

## YOLA workspace prototype

The 0.8.0 work adds an **app-side configuration workspace**, not the in-game integration milestone:

- ClickGUI-style module manager backed by the existing Rust module catalog and profile validator.
- Category filtering and text search for the current catalog.
- Persistent module enable states.
- A draggable HUD layout canvas with per-widget normalized positions saved in YOLA preferences.
- A saved crosshair-size setting and a layout reset action.

The canvas labels unavailable game values explicitly (for example, FPS has no game data and coordinates/CPS/armor are marked as demo data). It does not render on the Minecraft surface and does not read the live world/player state. The workspace is useful for UI and profile development, but it does not close the platform integration feasibility gate above.
