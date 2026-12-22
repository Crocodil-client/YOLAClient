# Android Bedrock host: verified boundary

## Current state (YOLA 0.8.5)

YOLA imports and verifies a user-provided single APK, extracts the ARM64 `.so` files into private storage, validates each ELF header and hash, and performs read-only inspection of the APK's DEX and manifest metadata.

The preflight reports:
- DEX class-superclass chains for declared Activity classes, read from the DEX `string_ids`, `type_ids` and `class_defs` tables;
- whether a declared Activity statically inherits from Android `GameActivity`, `NativeActivity`, or ordinary `Activity`;
- DEX parse diagnostics. The bounded scanner supports standard DEX 035–040; experimental DEX 041 container files are reported as unsupported.
- APK SHA-256 and package ID;
- DEX entries such as `classes.dex` / `classes2.dex`;
- the Application class, if declared;
- the Activity classes declared in the archive manifest;
- the `android.app.lib_name` metadata value from Activity-level declarations (preferred) or the Application metadata fallback;
- whether the imported signing identity matched the Minecraft package installed on the same device.

It does **not** create a DEX class loader, define imported classes, instantiate an imported Activity, execute DEX code, load native libraries, or start Minecraft. The hierarchy check is static structural evidence only; a `GameActivity` superclass does not establish that a host can safely reuse the game Activity or native startup lifecycle.

## Static DEX analysis limits

The hierarchy reader supports DEX versions 035–040 and applies size limits of 64 MiB per DEX, 128 MiB total and 128 DEX entries. It reads only the header, string IDs, type IDs and class definitions. It does not verify bytecode instructions, annotations, class initializers, or JNI contracts. DEX 041 uses a container format and is deliberately reported as unsupported rather than misparsed. See the [AOSP DEX format specification](https://source.android.com/docs/core/runtime/dex-format).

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
