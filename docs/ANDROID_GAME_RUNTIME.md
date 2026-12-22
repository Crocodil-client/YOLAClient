# YOLA Android game runtime

## Milestone 0.8.2

YOLA pins the Apache-2.0 [SweetLoader](https://github.com/ChimeraAnt-DEV/SweetLoader) source as a Git submodule at commit `437925a58638736476393938dd1d2a1a788a9aa4`. CMake/NDK builds `libsweetloader.so` for `arm64-v8a`. The ordinary YOLA launcher remains buildable for `armeabi-v7a`, where the game backend is deliberately omitted.

YOLA includes a narrow Java/JNI compatibility surface and a `YolaNativeRuntime` coordinator. It routes touch, key, text, and mouse input to the native bridge and can translate the existing YOLA module catalogue to the native menu schema. Current YOLA demo entries are marked unavailable and disabled; they are not advertised as functioning Minecraft modules. It separates these stages:

1. Native backend packaged in the APK.
2. Native backend loaded into the current YOLA process.
3. YOLA-hosted game Activity attached.
4. Native menu requested.
5. Native menu actually live after a game frame has presented.

The runtime API is not called by the launcher or by the old HUD preview. The generic menu adapter is not yet connected to a running Bedrock Activity. A future hosted game Activity must explicitly call `loadBackend()`, `attachGameActivity()`, `onGameFrame()`, forward menu touch, and detach during shutdown. No successful in-game launch is claimed in 0.8.2.

## Rendering seam

SweetLoader's menu requests an in-process Dear ImGui menu and draws from its present boundary. The Android implementation resolves an already-loaded `libEGL.so` and hooks the exported `eglSwapBuffers`/damage-present boundary; the GLES context is current there. It reports the menu as unavailable when no suitable EGL present boundary is found (for example, a Vulkan-only path). The menu therefore does not create an Android overlay window.

The menu's present-boundary seam is distinct from game-specific Bedrock hooks. Pause-screen, HUD, player, world, and inventory data still require build-specific rules and runtime validation.

## Explicit boundaries

- No LeviLauncher, `.levipack`, manually imported Behavior Pack, Android system overlay, or modification of the installed Minecraft app.
- The native backend is intended to be loaded only in a YOLA-owned process that hosts the imported, user-owned Bedrock runtime.
- This milestone does not include the hosted `com.mojang.minecraftpe.MainActivity` class/runtime handoff. The importer still stores the APK and extracts libraries but does not load its DEX classes or launch it.
- No YOLA-owned, signed, build-specific Bedrock signature-rule set is bundled yet. Game-data hooks remain unavailable until rules are created, signed, reviewed, and validated for an exact game build.
- The native backend is only built for `arm64-v8a`. The 32-bit YOLA launcher remains available, but cannot host this native runtime.
- No physical Android-device test, Samsung-device test, first-world-entry test, clean-exit test, or relaunch test is claimed.

## Next integration milestones

1. Build a host Activity/class-loading boundary for the user's licensed APK without redistributing Mojang-owned Java code.
2. Resolve APK code/resources/system native dependencies in an isolated version directory and start the game in YOLA's process.
3. Connect the host Activity lifecycle, input callbacks, and frame pump to `YolaNativeRuntime`.
4. Create YOLA-owned signed signature rules for exact supported Bedrock builds; do not fetch or execute unsigned rules.
5. Connect YOLA's real module catalogue and HUD settings to the in-game menu.
6. Verify boot, world entry, pause/resume, rotation/input, clean exit, and relaunch on physical arm64 devices before claiming support.

## Third-party notices

The APK includes the SweetLoader Apache-2.0 license and NOTICE, plus license texts for the components listed by SweetLoader's NOTICE: Dear ImGui, GlossHook, nlohmann/json, Boost.PFR, magic_enum, fmt, and lunasvg. They are packaged under `assets/licenses/sweetloader/`.
