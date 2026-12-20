# In-Game Client Feasibility and Android Roadmap

## Goal

Move YOLA from a separate Android overlay to a Minecraft Bedrock Android client with an in-game menu and HUD. Android is the first target because the current YOLA application is an Android/Kotlin project. Windows support is out of scope for this first phase.

## Verified current state

- The app is a Kotlin/Jetpack Compose Android application.
- `AndroidManifest.xml` requests `SYSTEM_ALERT_WINDOW` and registers `OverlayService`.
- `OverlayService` creates views using `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY`.
- The README explicitly states that YOLA does not read Minecraft screen/game memory/world state or modify Minecraft files.
- Therefore, the existing overlay implementation is not an in-game Minecraft renderer and cannot become one by changing its visual styling alone.

## Findings from public references

1. Atlas describes itself as a mobile Bedrock launcher that launches Minecraft with its own modules and in-game menu. Its public website currently advertises support through Bedrock 26.62:
   - https://atlasclient.net/

2. Flarial's Google Play listing says its Android app includes the Windows client's modules, ClickGUI, themes, and keybinds, and was updated on 2026-12-19:
   - https://play.google.com/store/apps/details?id=xyz.flarial.client

3. The public Flarial `dll-gpl` repository describes a Windows 10/11 x64 standalone DLL and says the DLL requires an external injector. Its source is Windows/C++/DirectX-oriented and is not an Android implementation:
   - https://github.com/flarialmc/dll-gpl

4. Microsoft documents Bedrock JSON UI screen definitions and `_ui_defs.json` resource-pack registration:
   - https://learn.microsoft.com/en-us/minecraft/creator/reference/content/jsonuireference/examples/jsonuicomponents/ui_screen?view=minecraft-bedrock-stable
   - https://learn.microsoft.com/en-us/minecraft/creator/reference/content/jsonuireference/examples/jsonuicomponents/ui_defs?view=minecraft-bedrock-stable

5. Microsoft documents Script API forms and HUD/action-bar APIs. The multiplayer scripting guide also states that Bedrock scripts run server-side, which limits their suitability as a universal client-side mod menu for arbitrary servers:
   - https://learn.microsoft.com/en-us/minecraft/creator/scriptapi/minecraft/server-ui/customform?view=minecraft-bedrock-experimental
   - https://learn.microsoft.com/en-us/minecraft/creator/scriptapi/minecraft/server/screendisplay?view=minecraft-bedrock-stable
   - https://learn.microsoft.com/en-us/minecraft/creator/documents/scripting/multiplayer-scripts?view=minecraft-bedrock-stable

6. The community-maintained Bedrock Wiki warns that legacy JSON UI is being superseded by Ore UI and that Ore UI is not editable by resource packs:
   - https://wiki.bedrock.dev/json-ui/json-ui-intro.html
   This is community documentation, not a Microsoft compatibility guarantee; it must be re-checked against the exact target game build before relying on it.

## Architecture decision

Do not treat Android `TYPE_APPLICATION_OVERLAY`, a resource pack, or a behavior-pack Script API form as equivalent to a native client:

- Android overlay: separate operating-system window. This is the current YOLA implementation.
- Resource-pack JSON UI: game-rendered UI customization where the relevant legacy screen system remains available; it is version-sensitive.
- Behavior-pack Script API: supported world/server scripting and forms; not a drop-in replacement for a client-side module runtime.
- Native in-game client: the kind of integration demonstrated by Atlas/Flarial. The public sources reviewed here do not disclose enough of their Android implementation to reproduce it safely or claim compatibility.

## Proposed work phases

### Phase 0 — Freeze and document the current baseline

Keep the current overlay branch/build intact. Do not describe it as an in-game client.

### Phase 1 — Android feasibility spike

Before changing the app architecture:
- Define the exact Minecraft Bedrock Android build to support.
- Determine which integration surface can be used lawfully and reliably for that build.
- Verify launch flow, rendering ownership, touch input, app signing/package constraints, and update compatibility on a real Android device.
- Record a go/no-go result with reproducible evidence.

### Phase 2 — Separate UI and integration layers

Preserve reusable YOLA settings, profiles, theme definitions, module metadata, and Compose configuration UI. Keep the integration implementation behind a dedicated interface so that the current overlay backend is not coupled to a future in-game backend.

### Phase 3 — Rebuild modules against verified capabilities

Only implement a module once its data source and execution surface are proven. Device-only metrics must remain clearly distinct from Minecraft metrics. Do not claim FPS, player list, position, world state, or inventory access unless the chosen integration can actually read them.

### Phase 4 — Compatibility and release validation

Test on the exact Minecraft version and Android device, then add a version compatibility matrix. A successful Gradle build alone is not proof of in-game runtime compatibility.

## Current blockers / unknowns

- The exact Minecraft Bedrock version on the target phone is not known.
- The internal Android implementation of Atlas and Flarial is not disclosed by the public references reviewed.
- No verified native Android Minecraft integration module currently exists in this YOLA repository.
- Runtime behavior has not yet been tested on a target device.

## Immediate next milestone

Complete Phase 1 as a technical feasibility report for one exact Android Bedrock build before replacing `OverlayService` or removing the existing working overlay.
