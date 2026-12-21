# YOLA Client — Android native module

This directory is the first native Android implementation path for YOLA. It is separate from the existing Kotlin companion/overlay app.

## Target

- Minecraft Bedrock Android: **1.26.40.x**
- ABI: **arm64-v8a**
- Loader: LeviLauncher for Android
- Native API: the public `LiteLDev/preloader-android` lifecycle and Mod Menu APIs
- Package produced by CI: `.levipack` (a LeviLauncher native-mod package)

This is **not** a Bedrock `.mcpack` / behavior pack, and it is not an Android `TYPE_APPLICATION_OVERLAY` service. The package contains an Android native `.so` module loaded by LeviLauncher.

## First implementation slice

The native module registers the following entries in LeviLauncher's in-game Mod Menu:

- **YOLA Client** — master switch.
- **Watermark** — configurable label.
- **Crosshair** — center crosshair with size, gap and color settings.
- **ArrayList** — list of enabled YOLA HUD modules.

The HUD is submitted through the documented `pl::modmenu` draw-command API. The module does not read Minecraft process memory, patch game binaries, or implement undocumented game hooks.

This first slice intentionally does not claim FPS, coordinates, player state, inventory, ping, or world data. Those require a separately verified data source/API.

## Build

The GitHub Actions workflow `.github/workflows/native-client.yml` checks out the public Preloader Android source at the pinned revision used by the LeviLauncher Android source inspected during this implementation, then builds the module with the Android NDK for `arm64-v8a`.

A successful CI build only proves compilation and packaging. Runtime compatibility still has to be checked on a device with Minecraft 1.26.40.x and LeviLauncher.

## Install for testing

1. Install the licensed Minecraft Bedrock app from Google Play.
2. Install and open LeviLauncher for Android.
3. Select/import the Minecraft 1.26.40.x instance.
4. Open LeviLauncher **Mods** and import the generated `.levipack`.
5. Enable **YOLA Client** and its modules.
6. In-game, open the LeviLauncher Mod Menu and confirm the watermark, crosshair and ArrayList.

Keep the current YOLA Android APK and its overlay implementation unchanged while this native module is being tested.
