# YOLA In-Game Integration Feasibility

## Current product constraints

YOLA is a standalone Android companion launcher. The normal game path is the user's separately installed Minecraft Bedrock package `com.mojang.minecraftpe`, launched with Android's public PackageManager launch-intent API.

The implementation must preserve these constraints:

- no Android system overlay or `SYSTEM_ALERT_WINDOW`;
- no injection into the separately installed Minecraft process;
- no process-memory or binary patching;
- no modifying the imported or installed Minecraft APK on disk;
- no required behavior/resource pack or manual `.mcpack` / `.mcaddon` import;
- no LeviLauncher/Preloader dependency.

The YOLA ClickGUI/HUD workspace is currently an app-side preview and profile editor. It is not rendered in Minecraft and does not read live game/player/world state.

## What Atlas publicly confirms

Checked on December 23, 2026:

- The Atlas Google Play listing calls Atlas a launcher and says Minecraft from Google Play is required for full functionality. It advertises an in-game menu and modules such as minimap, FPS, CPS, movement and visual utilities.
- The Atlas website says users launch Minecraft through Atlas and then open its in-game mod menu. It lists Bedrock 26.62 as the current supported version.
- The public Atlas GitHub organization exposes a Dobby fork described as a multi-platform hook framework, plus translations and an old website repository. The presence of that fork does **not** prove it is used by the current Android app or reveal the shipped runtime architecture.
- The Latite website, in the same developer ecosystem, describes Latite as a Windows DLL client and says DLL injection is not a mobile strategy; it says Atlas uses a different mobile strategy but does not document that strategy.

Public sources:
- https://play.google.com/store/apps/details?id=net.atlasclient.atlaspe
- https://atlasclient.net/downloads
- https://github.com/AtlasClientMC
- https://latite.net/ (FAQ, question 13)

YOLA must not infer Atlas's internal implementation from its marketing description, the existence of a hook-framework fork, or third-party tutorials. I cannot confirm the exact Android mechanism used by Atlas from these public materials.

## Public Android and Minecraft integration surfaces

### Android companion application

Android assigns applications separate UIDs and isolates their processes. The public `PackageManager.getLaunchIntentForPackage()` API can start another installed app's launch Activity; it does not grant the launcher access to that app's rendering surface, heap, player state, or native libraries.

References:
- https://source.android.com/docs/security/app-sandbox
- https://developer.android.com/reference/android/content/pm/PackageManager#getLaunchIntentForPackage(java.lang.String)

### Minecraft Creator / Script APIs

Microsoft documents in-game forms and Data-Driven UI for scripted content. The documented DDUI flow requires a behavior pack with scripting enabled. These interfaces do not provide a persistent native renderer extension owned by an unrelated Android launcher, and using a pack would violate the current no-pack requirement.

References:
- https://learn.microsoft.com/en-us/minecraft/creator/documents/scripting/intro-to-ddui?view=minecraft-bedrock-stable
- https://learn.microsoft.com/en-us/minecraft/creator/scriptapi/minecraft/server-ui/actionformdata?view=minecraft-bedrock-stable

### Resource-pack JSON UI

Community documentation describes resource-pack edits to legacy JSON UI, including HUD elements, but that route requires a pack and is not a documented external launcher API. It is outside the current product constraints and is not the planned YOLA architecture.

Reference:
- https://wiki.bedrock.dev/json-ui/json-ui-intro

## Decision

No documented public integration surface has been identified that simultaneously provides:

1. a separately installed Minecraft game;
2. a persistent in-game ClickGUI/HUD owned by YOLA;
3. live player/world/render data;
4. no system overlay;
5. no process injection, memory patching or binary patching;
6. no APK modification and no required pack or third-party launcher.

Therefore, the real in-game client is **blocked by the currently verified public interfaces**. This is not solved by adding another Android Activity, sending an Intent, parsing the APK manifest, or loading DEX metadata. YOLA must not fake live game values or label its preview as an in-game client.

## Work that remains valid under the constraints

- Continue the standalone launcher, package/version diagnostics and profile/settings UX.
- Keep imported APK analysis read-only and optional; normal game launch does not require an imported APK.
- Record the installed `versionName` and `longVersionCode`, but do not treat them as a supported-build declaration.
- Reassess only when a documented game-side extension API, an official integration contract, or reproducible permission-compatible integration method becomes available.
- Do not start a native in-game renderer/runtime implementation until the selected method passes the acceptance criteria below.

## Acceptance criteria for a future integration

On an unmodified retail Android device and one explicitly selected Minecraft build, demonstrate:

1. the supported integration starts using only the allowed public/documented mechanism;
2. the UI is visibly rendered inside the Minecraft gameplay surface;
3. input reaches the UI without stealing ordinary gameplay input;
4. every displayed game value comes from a verified live source;
5. pause/resume, world entry/exit, process recreation and clean relaunch work;
6. no overlay, process injection, game-memory patch, APK modification or required pack is used.

A successful Gradle build or successful external game launch is not evidence that these requirements pass.
