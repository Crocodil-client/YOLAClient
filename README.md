# YOLA Launcher

Standalone Android launcher for Minecraft Bedrock. Application ID: `com.yola.client`.

## What this build does

- Runs as its own Android application: **YOLA Launcher**.
- Checks for the standard Minecraft Bedrock Android package `com.mojang.minecraftpe`.
- Displays the installed package version when Android exposes it.
- Starts Minecraft through Android's public `PackageManager.getLaunchIntentForPackage()` API.
- Opens the Google Play listing when Minecraft is not installed.
- Does not request the overlay permission, run an overlay service, or display floating controls.
- Does not require importing a `.mcpack` or `.levipack`.

The launcher targets Minecraft Bedrock Android **1.26.40** as the first compatibility target. The version displayed by Android is informational; this build does not patch, downgrade, or enforce the Minecraft version.

## Important: launcher vs. in-game client

This APK is now a launcher shell, **not yet a native in-game client**. It starts the installed Minecraft app. It does not currently add an in-game ClickGUI, HUD, client modules, or access to Minecraft world/player data.

Android isolates applications in separate processes and UIDs. A normal launcher APK cannot load its own native library into the private process of the separately installed Minecraft app. The launcher therefore does not attempt injection, memory patching, or modification of Minecraft files.

A future in-game client requires a separately verified integration surface that is compatible with the exact Minecraft build and can be tested on a real device. A successful APK build alone is not evidence of in-game integration.

## Build

GitHub Actions builds a debug APK on pushes to `main` and `feature/standalone-launcher`, pull requests targeting `main`, and manual workflow dispatch. The artifact is named `YOLA-Launcher-Android-0.2.0`.

The artifact contains the debug APK. It is not a Minecraft add-on or a LeviLauncher mod.
