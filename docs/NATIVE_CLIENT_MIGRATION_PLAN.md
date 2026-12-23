# YOLA Native In-Game Client Migration Plan

> **Status: superseded / blocked.** This document no longer authorizes implementation of an in-process Minecraft host, native hooks, or game-binary modifications. Use [IN_GAME_CLIENT_ROADMAP.md](IN_GAME_CLIENT_ROADMAP.md) and [IN_GAME_INTEGRATION_FEASIBILITY.md](IN_GAME_INTEGRATION_FEASIBILITY.md) as the current product and technical decisions.

## Why the previous plan was withdrawn

An earlier proposal recommended replacing the normal installed-game launch with a YOLA-owned game host based on projects such as CaramelClient or KafkaLauncher. Those projects are useful research references, but their in-process loader/hook approaches do not satisfy the currently agreed YOLA constraints.

The current YOLA requirements prohibit:

- injecting into the separately installed Minecraft process;
- inline hooks, memory patching, or binary patching;
- modifying the imported or installed Minecraft APK on disk;
- a system overlay;
- required behavior/resource packs or a third-party launcher dependency.

The previous proposal to load imported native libraries into a YOLA-owned game host is therefore not an active implementation plan. Do not revive it by treating a successful DEX/ELF static inspection as permission or proof to execute the game.

## Current supported architecture

- YOLA is a standalone Android companion launcher.
- Minecraft Bedrock is installed separately under `com.mojang.minecraftpe`.
- YOLA reads the installed package's version metadata and starts it through Android's public launch-intent API.
- The imported APK flow is optional, private-storage, read-only diagnostics; extracted libraries remain inert.
- Module profiles are YOLA-side configuration. The ClickGUI/HUD workspace remains a preview and must not be represented as an in-game renderer.

## Research references, not implementation dependencies

- https://github.com/ChimeraAnt-DEV/CaramelClient
- https://github.com/EnderNebula/KafkaLauncher
- https://github.com/AtlasClientMC

These repositories do not establish a supported, version-independent Minecraft Android extension API. In particular, an upstream project's license or successful boot on another Bedrock build does not grant YOLA a compatible or permitted integration path.

## Reopen condition

Reopen this migration plan only after identifying a documented integration surface that meets every current product constraint and demonstrating it on a physical Android device. Record the exact Minecraft `versionName`, `longVersionCode`, Android release, ABI, rendering/input path and reproducible test evidence before implementing any in-game feature.
