# YOLA In-Game Integration Feasibility (Minecraft Bedrock Android)

## Required product constraints

YOLA is required to remain a standalone Android launcher. The requested in-game client must not be:
- a LeviLauncher/Preloader mod;
- a floating Android overlay;
- a behavior/resource pack imported into Minecraft;
- an implementation that injects code into Minecraft, patches memory, alters the game binary, or bypasses Android/Minecraft protections.

## Verified public integration surfaces

### 1. Minecraft Script API UI

Microsoft documents `@minecraft/server-ui` forms (ActionFormData, MessageFormData, ModalFormData) and the newer Data-Driven UI (DDUI) framework. The DDUI introduction explicitly lists a behavior pack with scripting enabled as a prerequisite. These are in-game dialogs/forms, not a persistent third-party HUD/ClickGUI owned by a standalone launcher.

References:
- https://learn.microsoft.com/en-us/minecraft/creator/documents/scripting/intro-to-ddui?view=minecraft-bedrock-stable
- https://learn.microsoft.com/en-us/minecraft/creator/scriptapi/minecraft/server-ui/actionformdata?view=minecraft-bedrock-stable

### 2. Legacy JSON UI / resource-pack HUD edits

Community-maintained Bedrock documentation describes legacy JSON UI files such as hud_screen.json and the ability to extend/alter some HUD elements through resource packs. The same documentation warns that JSON UI is being deprecated in favor of Ore UI and that Ore UI is hardcoded rather than resource-pack editable. This route violates the no-pack requirement and is not a durable cross-version client architecture.

References:
- https://wiki.bedrock.dev/json-ui/json-ui-intro
- https://github.com/Bedrock-OSS/bedrock-wiki/blob/wiki/docs/json-ui/json-ui-intro.md

### 3. Standalone Android application

Android's application sandbox assigns each app a distinct UID and runs it in its own process. The public Android PackageManager launch API can start Minecraft's front-door activity; it does not provide a supported API for adding a native library, rendering layer, or input handler inside Minecraft's process.

References:
- https://source.android.com/docs/security/app-sandbox
- https://developer.android.com/reference/android/content/pm/PackageManager#getLaunchIntentForPackage(java.lang.String)

## Decision

No documented public integration surface was found that satisfies all of the requirements simultaneously: standalone YOLA APK + persistent in-game ClickGUI/HUD + no packs + no overlay + no process injection/modification.

Therefore the native in-game client is **blocked by the current public platform interfaces**, not merely unfinished coding. Do not add fake in-game screens to the launcher and label them native. Do not claim in-game support until a supported host/plugin interface becomes available or the product requirements change.

## What can be built without changing the constraints

- Continue improving standalone launcher compatibility, diagnostics, signing, and update flow.
- Add a YOLA configuration/profile manager in the launcher (settings take effect only where a supported Minecraft integration exists).
- Prototype an Add-On-based in-game UI only as a separately labelled, optional experiment if the user later explicitly relaxes the no-pack requirement. It must not be called the native YOLA client.
- Reassess the public Creator APIs for each targeted Minecraft version and retest on physical Samsung devices.

## Acceptance requirement for any future integration

A real proof must show, on an unmodified retail Samsung device and the exact target Minecraft version:
1. the YOLA-owned integration starts without LeviLauncher or an external overlay;
2. UI is visibly rendered inside the Minecraft gameplay surface;
3. touch input reaches the UI and is handled correctly;
4. no game binary, process memory, or protected data is patched or injected;
5. the implementation survives game relaunch and a clean app reinstall.


## Re-check for Bedrock 1.26.40 (2026-12-21)

The official 1.26.40 creator notes list `@minecraft/server` 2.9.0 and a beta `@minecraft/server-ui` 2.2.0. The documented `@minecraft/server-ui` surface is dialog-oriented (ActionFormData, MessageFormData, ModalFormData); the newer DDUI `CustomForm` adds buttons, toggles, dropdowns, sliders and observable values, but Microsoft's DDUI introduction explicitly requires a behavior pack with scripting enabled. These APIs do not document a standalone Android launcher API for a persistent native HUD drawn in the game's render surface.

Sources:
- https://learn.microsoft.com/en-us/minecraft/creator/documents/update1.26.40?view=minecraft-bedrock-stable
- https://learn.microsoft.com/en-us/minecraft/creator/documents/scripting/intro-to-ddui?view=minecraft-bedrock-stable
- https://learn.microsoft.com/en-us/minecraft/creator/scriptapi/minecraft/server-ui/minecraft-server-ui?view=minecraft-bedrock-stable
- https://learn.microsoft.com/en-us/minecraft/creator/scriptapi/minecraft/server-ui/customform?view=minecraft-bedrock-experimental

### Alternative native-host architectures reviewed

Two independent open-source examples demonstrate that a custom Android game host is technically possible, but neither is a documented Minecraft extension API:

- CaramelClient describes a launcher that imports the user's licensed Minecraft APK and loads native `.so` modules through its own SweetLoader runtime. Its README describes hook installation, patches, keyboard/gamepad callbacks, and an in-game ImGui menu. This is a different product architecture and does not prove YOLA compatibility with Bedrock 1.26.40. Source: https://github.com/ChimeraAnt-DEV/CaramelClient
- KafkaLauncher describes a proof-of-concept that hosts Minecraft in its own process and forwards native startup, but it uses inline hooks and explicitly limits its tested target to Minecraft 1.21.51.02 on ARM64. It is not evidence for 1.26.40 or broad Samsung support. Source: https://github.com/EnderNebula/KafkaLauncher

These projects show the engineering route used by some native clients, not a supported or version-independent interface. Their in-process hook/loader mechanisms fall outside the current YOLA constraints. Reusing them would also require an exact-game-build and ABI validation matrix; a successful Gradle build is not proof of game launch or rendering.

### Current decision

No implementation change is made to claim in-game rendering. Under the current constraints (no behavior/resource pack, no Android system overlay, no third-party launcher mod, no process injection or memory/binary patching), there is still no verified integration path for a persistent ClickGUI/HUD on Bedrock Android 1.26.40.

YOLA 0.6.0's Client Lab remains an in-app preview only. It can validate visual design and settings interactions, but it is not presented as a Minecraft integration. Do not change its module status to "in-game" until the acceptance checks above pass on an unmodified retail device with the exact Minecraft build.
