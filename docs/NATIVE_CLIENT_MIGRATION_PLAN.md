# YOLA Native In-Game Client Migration Plan

## Product decision

The previous "standalone launcher only / no in-process host" restriction is relaxed. The target is now a real Bedrock Android client with an in-game menu and HUD, rather than an external preview.

## Concrete implementation base reviewed

CaramelClient is the strongest concrete base found in the reviewed repositories:

- Repository: https://github.com/ChimeraAnt-DEV/CaramelClient
- License file declares Apache License 2.0: https://github.com/ChimeraAnt-DEV/CaramelClient/blob/main/LICENSE
- Its README describes APK import, a hosted game process, a native SweetLoader module pipeline, and an ImGui menu rendered on the game's GL context.
- Its compatibility guide states Android 9+ / arm64-v8a and Bedrock 1.21.80 or newer: https://github.com/ChimeraAnt-DEV/CaramelClient/blob/main/docs/guide/compatibility.md

This is a candidate base, not proof that Bedrock 1.26.40 works. The upstream compatibility statement does not explicitly list 1.26.40, and no YOLA device test has been performed.

KafkaLauncher is useful as a small proof of concept for hosted-process startup, but its README explicitly limits its tested target to Bedrock 1.21.51.02 ARM64. It is not a suitable compatibility guarantee for YOLA 1.26.40:
https://github.com/EnderNebula/KafkaLauncher

## Proposed YOLA architecture

1. Keep YOLA branding, launcher home, profile management, and diagnostics.
2. Replace the current "launch installed Minecraft through PackageManager" path with an owned game-instance host based on a reviewed, license-compatible native launcher implementation.
3. Add a game-version import flow for a user-provided, legitimately licensed Bedrock APK. Do not bundle or redistribute Minecraft binaries.
4. Integrate the native mod/runtime layer into the hosted game process. Keep the module API behind a versioned adapter so game-specific offsets and hooks are not treated as stable APIs.
5. Render ClickGUI/HUD from the game's own graphics context. Do not label the existing Compose Client Lab as an in-game menu.
6. Keep Rust for portable profile validation, module metadata, configuration, and non-ABI-sensitive logic. Use the native language/toolchain required by the selected host and rendering/runtime dependencies; do not force Rust into C++ ABI/hook interfaces without a tested bridge.
7. Make every game-version-specific feature fail closed when its adapter is not validated. Never show fabricated FPS, coordinates, armor, entity, or world data.

## Required engineering stages

### Stage A — upstream and licensing audit

- Pin an exact upstream CaramelClient commit.
- Audit its full dependency and submodule licenses, notices, and redistribution obligations; the top-level Apache-2.0 file alone does not establish the license of every dependency.
- Compare Android manifest, package identity, Gradle/NDK versions, storage handling, APK import, process host, and native loader against YOLA.
- Preserve attribution and notices for all reused or modified files.

### Stage B — build and boot proof

- Build a separate YOLA integration branch for arm64-v8a.
- Import a user-supplied licensed game APK.
- Prove a clean game boot on a physical Android device before adding hooks or HUD.
- Capture logcat and native crash diagnostics; verify relaunch and world loading.

### Stage C — in-game rendering proof

- Add one minimal ImGui menu rendered on the game's own GL context.
- Verify touch input, pause/resume, orientation, surface recreation, and back navigation.
- Test with the exact Bedrock 1.26.40 build before declaring it supported.

### Stage D — real module adapters

Implement modules one at a time, each with a version/build gate and a live-data source:
- FPS from the actual game frame/present path;
- coordinates from the local player/game state;
- keystrokes from the actual input path;
- crosshair from the in-game render path;
- CPS from actual touch/input events;
- armor from the local player inventory/equipment state;
- performance controls only where the game/runtime exposes a safe, measurable setting.

## Acceptance gates

YOLA is not "Atlas/Flarial-like" until all of these pass on a physical Samsung device and the exact Minecraft build:

- game is launched by YOLA's host, not by the ordinary external package launch intent;
- ClickGUI is drawn inside the Minecraft gameplay surface;
- HUD values come from live game state and are not preview constants;
- touch and physical input work without blocking gameplay;
- the game can enter and leave a world and relaunch without a crash;
- unsupported versions disable native adapters instead of applying guessed offsets.

## Current status

Stage B0 is now implemented on the `feature/yola-game-apk-import` branch: YOLA 0.7.0 can import a user-provided single Bedrock APK into app-private storage, compare its signing identity with the installed Minecraft package when available, resolve its build label, validate the ARM64 ELF format, extract all `lib/arm64-v8a/*.so` files into a private staging directory, record per-file SHA-256 fingerprints, parse ELF `DT_NEEDED`/`DT_SONAME`, and derive a dependency-first order for APK-bundled libraries. Details and limitations are in [GAME_APK_IMPORT.md](GAME_APK_IMPORT.md).

This is still an import/staging step only. It does not independently pin Microsoft's publisher certificate, run the imported game, or provide a native game-process host. Extracted libraries remain inert files; the future host must verify every stored digest before loading. The normal launch button still starts an already-installed Minecraft app externally. No native host, game-process runtime, in-game GL renderer, Bedrock 1.26.40 support, or Samsung device compatibility is claimed. The existing YOLA 0.6.0 APK remains a launcher with an in-app preview. No native host, game-process runtime, in-game GL renderer, Bedrock 1.26.40 support, or Samsung device compatibility is claimed by this document.
