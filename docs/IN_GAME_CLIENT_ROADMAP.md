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
