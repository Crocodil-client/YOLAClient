# Native Runtime Upstream Audit

## Pinned reference reviewed

Repository: https://github.com/ChimeraAnt-DEV/CaramelClient  
Reviewed commit: `baa3b30cef848cc20c713d314e7491ee4e9ea0c6`  
Architecture notes: https://github.com/ChimeraAnt-DEV/CaramelClient/blob/baa3b30cef848cc20c713d314e7491ee4e9ea0c6/docs/ARCHITECTURE.md

CaramelClient documents a host Activity for Bedrock, a native SweetLoader shared library, a JNI bridge, and an in-game Dear ImGui menu drawn from the game's GL present boundary. Its README and native runtime documentation state that SweetLoader is mapped into the Minecraft process and uses build-specific signature resolution. This is the right architectural family for a YOLA client, but it is not a drop-in library for the current small YOLA launcher.

## Direct submodule license check

The reviewed CaramelClient `.gitmodules` lists these direct native submodules:

| Dependency | Repository | License file checked |
|---|---|---|
| SweetLoader | https://github.com/ChimeraAnt-DEV/SweetLoader | Apache-2.0 |
| RustyLoader | https://github.com/Lynxifyy/RustyLoader | Apache-2.0 |
| libHttpClient | https://github.com/microsoft/libHttpClient | MIT (`LICENSE.md`) |

CaramelClient's own repository also contains an Apache-2.0 `LICENSE`.

This is only a direct-license check. It is **not** a complete dependency audit: SweetLoader and the Gradle/CMake build pull additional dependencies and vendored components. Before copying or distributing any upstream native code, YOLA must also preserve its `NOTICE` and attribution files, inspect every pinned CMake dependency, review the Android Gradle dependency licenses, and mark modified files as required by their licenses.

## Bedrock 1.26.40 build-rule evidence

The reviewed CaramelClient signature-rule snapshot has these explicit 1.26.40 ranges:

- `1.26.40.00–1.26.40.19`
- `1.26.40.20`
- `1.26.40.26`
- `1.26.40.27`
- `1.26.40.30–1.26.40.99`

Source: https://github.com/ChimeraAnt-DEV/CaramelClient/blob/baa3b30cef848cc20c713d314e7491ee4e9ea0c6/resources/sweetloader/sweetloader_signature_rules_source.json

These ranges prove that the upstream snapshot contains rule entries for those package build labels. They do not prove that YOLA has implemented the loader, that every feature is available on every listed build, or that a particular Samsung device has passed a test. A build with no matching rule must remain fail-closed; YOLA must not broaden ranges or guess offsets.

## Integration decision

Do not copy a few hook files into the current YOLA app and call it a client. The upstream launcher host, native preloader, native menu JNI, lifecycle, asset/library extraction, and input forwarding are coupled.

Recommended next integration sequence:
1. Finish APK authenticity/signature policy and exact ELF/build identification in YOLA's importer.
2. Port the complete minimum host path (game Activity, private extraction, native library loading and lifecycle) with a pinned upstream dependency set.
3. Prove clean Bedrock boot and relaunch on a physical arm64 device.
4. Bring up the Dear ImGui menu through the native present hook and test touch/back input.
5. Enable individual HUD modules only when their live game data adapters are validated for the exact binary build.

## Current YOLA status

YOLA 0.7.0's import stage stores a user-provided APK in app-private storage, checks the package ID, compares the APK signing lineage with an installed Minecraft package when available, resolves the Bedrock build, extracts ARM64 native libraries, validates their ELF headers, stores per-library fingerprints and derives a dependency-first package-library order from ELF dynamic metadata. It does not yet pin an external Microsoft signing certificate, check the target device's system-library namespace, or launch the imported APK. The regular launch action still starts an already-installed Minecraft app externally. No in-game ClickGUI, HUD, native game host, Bedrock 1.26.40 support or Samsung device validation is claimed.
