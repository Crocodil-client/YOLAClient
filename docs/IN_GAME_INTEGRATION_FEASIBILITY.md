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
