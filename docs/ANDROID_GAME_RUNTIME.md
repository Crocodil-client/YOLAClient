# Android Bedrock host: verified boundary

## Current state (YOLA 0.9.8)

YOLA imports and verifies a user-provided single APK, extracts the ARM64 `.so` files into private storage, validates each ELF header and hash, and performs read-only inspection of the APK's DEX and manifest metadata.

The preflight reports:
- APK SHA-256 and package ID;
- DEX entries such as `classes.dex` / `classes2.dex`;
- the Application class and declared Activity classes, if present;
- Activity-level `android.app.lib_name` metadata, with Application metadata as a fallback;
- DEX class-superclass chains from `string_ids`, `type_ids` and `class_defs`, identifying declared `GameActivity`, `NativeActivity` or ordinary `Activity` ancestry where resolvable;
- `ACC_NATIVE` method declarations decoded from `class_data_item`, including owner class and parameter/return descriptors;
- short and overloaded long JNI symbol names derived from the DEX prototypes, compared against the root game's exported `.dynsym` functions;
- exact name matches, plus whether the root library exports `JNI_OnLoad` or `ANativeActivity_onCreate`;
- DEX parse diagnostics. The bounded scanner supports standard DEX 035–040; DEX 041 container files are intentionally unsupported;
- the ELF64 dynamic symbol count, externally visible function exports and undefined function imports from `.dynsym`, when SysV `DT_HASH` or GNU `DT_GNU_HASH` metadata is present;
- candidate exported names such as `JNI_OnLoad`, `ANativeActivity_onCreate` and `Java_*`, as static evidence only;
- separately lists global/weak `STT_FUNC` and `STT_GNU_IFUNC` entries with `SHN_UNDEF`, i.e. externally provided function names referenced by the root game library;
- resolves Activity `android.app.lib_name` to the expected `lib<name>.so` file (or the documented default `libmain.so`) and verifies whether that file is present in the checked extracted ARM64 inventory;
- selects a native Activity using the DEX superclass chain and its component-level metadata; when multiple candidates cannot be disambiguated it reports that state rather than taking the first PackageManager result;
- reads that selected component's `android.app.func_name` / `android.app.lib_name`, applies only the documented GameActivity/NativeActivity default entrypoint, and checks the selected library's export table;
- compares those root imports with defined exports from the packaged libraries reachable through the root library's `DT_NEEDED` closure, showing candidate providers and imports without a packaged name match;
- whether the imported signing identity matched the Minecraft package installed on the same device; a mismatch does not block static inspection, but the APK remains unverified.

It does **not** create a DEX class loader, define imported classes, instantiate an imported Activity, execute DEX code, load native libraries, call any ELF symbol, or start Minecraft. A method without a matching export in the root library is not necessarily unresolved: the game may use `RegisterNatives`, another packaged library, or a non-exported symbol. Malformed optional ELF symbol/hash metadata is shown as a diagnostic and does not block otherwise valid dependency inventory. The hierarchy check is static structural evidence only; a `GameActivity` superclass does not establish that a host can safely reuse the game Activity or native startup lifecycle.

## Atlas Android research (checked 2026-12-23)

Atlas publicly documents the user-facing model: the installed Google Play Minecraft app is required, Minecraft is launched through Atlas, and an in-game mod menu provides client features. Its official site listed Bedrock 26.62 as current on the date checked. The public Atlas GitHub organization exposes a Dobby fork described as a hook framework, but this is not proof that the Android release uses it. Latite's FAQ says its Windows DLL injection approach is not a mobile strategy and only states that Atlas uses a different mobile strategy; it does not document that strategy.

No public, supported Android extension API or detailed Atlas implementation contract was identified in these materials. The YOLA companion-launcher code therefore must not infer game integration from a successful external Activity launch. With the current restrictions (no system overlay, no injection into the separately installed Minecraft process, and no APK modification), a live in-game HUD/game-state bridge remains an unresolved feasibility gate.

Sources:
- https://play.google.com/store/apps/details?id=net.atlasclient.atlaspe
- https://atlasclient.net/downloads
- https://github.com/AtlasClientMC
- https://latite.net/ (FAQ, question 13)

## Companion-launcher flow

The normal launch path does not consume an imported APK. Minecraft must already be installed under `com.mojang.minecraftpe`; YOLA resolves the installed application's launch intent through the public Android PackageManager API and starts that application. The installed package's version name and version code are shown as package metadata, not as a certification that the build is supported.

When YOLA becomes active again after requesting a Minecraft launch, it can report that control returned to the launcher. This lifecycle event does not prove that a world was entered or provide game/player/world data. In-app module toggles remain local YOLA profile settings until a documented game integration exists.

## Activity native entrypoint metadata

YOLA reads `android.app.func_name` and `android.app.lib_name` per declared Activity. It prefers a uniquely detected GameActivity/NativeActivity component, uses component metadata to disambiguate multiple native Activities, and reports ambiguity if no unique choice exists. It does not treat PackageManager ordering as a signal. Android's GameActivity API documents `GameActivity_onCreate` as its default native entrypoint, while `NativeActivity` defaults to `ANativeActivity_onCreate`; `android.app.func_name` overrides those defaults. The selected name is compared with exports from that component's selected `.so`. This is static evidence only, not proof of ABI or lifecycle compatibility.

## Activity native-library metadata

Android's GameActivity guide documents `android.app.lib_name` as the library name used with `System.loadLibrary`; its example uses the base name `android-game`, and the documented default is `libmain.so`. YOLA checks the Activity/Application metadata and whether the expected `lib<name>.so` exists in the imported ARM64 library inventory. This confirms only the metadata-to-file-name relationship; it does not prove that the entrypoint ABI or native lifecycle is compatible.

## ELF symbol comparison limits

The root library's undefined global/weak function names are compared only with exported function names found in packaged libraries in its transitive `DT_NEEDED` closure. These are candidates, not confirmed symbol bindings. ELF symbol-version metadata, Android linker namespaces, interposition and system-library exports are not evaluated. An import not matched inside the APK may be an Android platform API or an optional weak symbol; it is not automatically a missing dependency.

## Static DEX analysis limits

The DEX reader supports versions 035–040 and applies size limits of 64 MiB per DEX, 128 MiB total and 128 DEX entries. It reads headers, string/type/prototype/method tables, class definitions and the encoded class-data records needed to identify native methods. It does not verify bytecode instructions, annotations, class initializers, or runtime JNI registration. DEX 041 uses a container format and is deliberately reported as unsupported rather than misparsed. See the [AOSP DEX format specification](https://source.android.com/docs/core/runtime/dex-format).

## Why DEX loading is not Activity hosting

These Android APIs solve different tasks:

- [PackageManager.getPackageArchiveInfo](https://developer.android.com/reference/android/content/pm/PackageManager#getPackageArchiveInfo(java.lang.String,int)) parses package metadata from an APK archive.
- [DexClassLoader](https://developer.android.com/reference/dalvik/system/DexClassLoader) loads classes from APK/JAR DEX files. It does not register the archive's manifest components with Android's package/component manager.
- [GameActivity](https://developer.android.com/games/agdk/game-activity) is an Android Activity entry point for a game. Android launches the Activity declared by the host application's manifest; GameActivity also expects the native app glue and game code to be built/linked to its documented contract. Android's setup guide places `android.app.lib_name` in the Activity manifest component, which is why YOLA inspects Activity metadata as well as application metadata.
- [Context.createPackageContext](https://developer.android.com/reference/android/content/Context#createPackageContext(java.lang.String,int)) creates a context for a package known to the system. It is not an API for registering an uninstalled APK as a package.

Consequently, `DexClassLoader` plus a parsed manifest does not turn an uninstalled APK's `com.mojang.minecraftpe.MainActivity` into an Activity Android can launch inside YOLA. A generic public Android API for dynamically registering an arbitrary external APK's Activity was not found. I cannot confirm that the inspected Bedrock APK exposes a native startup ABI that a YOLA-owned Activity could call.

## Safety and compatibility boundary

YOLA does not:
- install or alter the imported APK;
- inject code into the separately installed Minecraft process;
- use inline hooks, memory patching, binary patching, or executable signature-scan hooks;
- create a system overlay;
- execute imported DEX as part of preflight;
- load imported native libraries as part of preflight.

The separately installed Minecraft app remains launchable through Android's normal package launch intent. The imported APK remains an inert private copy while no documented host contract exists.

## Next research gate

For an exact, signer-verified Bedrock build, establish from the package itself and Android documentation whether its native code has a supported GameActivity/NativeActivity startup contract. Only then should a YOLA-owned Activity, native load order and lifecycle/input bridge be implemented. If there is no such documented contract, that build must remain unsupported rather than relying on hidden ActivityThread APIs or code hooks.

A successful APK compile is not proof of successful game startup. Device verification must include boot, world entry, pause/resume, rotation, input, clean exit and relaunch.
