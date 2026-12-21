# YOLA Native Client — Android / Bedrock 1.26.40

This folder contains the first native YOLA client module for LeviLauncher. It is not a Minecraft behavior pack and does not use Android's system-wide `TYPE_APPLICATION_OVERLAY`.

## What this first native build contains

- A native ARM64 C++ module loaded by LeviLauncher's Preloader SDK.
- A module registration in LeviLauncher's Mod Menu: **YOLA | Watermark**.
- A game HUD watermark drawn through the documented `pl::modmenu::submitDrawCommands` API.
- In-menu controls for watermark visibility, HUD scale, and accent color.
- No gameplay automation, memory editing, packet manipulation, or anti-cheat bypass features.

## Target

- Android ABI: `arm64-v8a`
- Minecraft version filter in the manifest: `1.26.*` (intended to include Bedrock 1.26.40)
- Preloader SDK: `0.2.3`
- Android NDK used in CI: `28.2.13676358`

The version filter is a manifest compatibility declaration, not proof that the mod has been runtime-tested on every 1.26.x build. Actual compatibility with Bedrock 1.26.40 must be checked on a device.

## Install / run

1. Install the official Minecraft app from Google Play and LeviLauncher.
2. Import the generated `.levipack` into LeviLauncher using its mod manager.
3. Enable **YOLA Client** for the Minecraft 1.26.40 installation.
4. Launch Minecraft from LeviLauncher.
5. Open the in-game Mod Menu and enable **YOLA | Watermark**.
6. Change the watermark toggle, scale, or accent color from the module settings.

LeviLauncher requires a licensed Play Store Minecraft installation and ARM64 Android. It manages and launches an imported Minecraft version inside the launcher. See the upstream requirements:
https://github.com/LiteLDev/LeviLauncher-Android

## Build locally

Requirements: Android SDK, Android NDK 28.2.13676358, CMake 3.22+, and Ninja.

```bash
cmake -S native/levi-mod -B native/levi-mod/build \
  -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-24 \
  -DCMAKE_BUILD_TYPE=Release
cmake --build native/levi-mod/build --parallel 2
```

The shared library is written to `native/levi-mod/build/out/arm64-v8a/libyola_client.so`.

GitHub Actions packages it as `YOLA-Client-Native-1.26.40.levipack`.

## Current limitation

This is the native integration proof of concept, not the finished YOLA launcher APK or the complete Atlas/Flarial feature set. The existing Kotlin app and Android overlay remain unchanged. The next milestone is to validate this module on the target phone and then decide whether to incorporate LeviLauncher as the branded YOLA game-launching base.
