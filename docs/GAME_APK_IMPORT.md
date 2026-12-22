# YOLA Bedrock APK Import

## What is implemented

YOLA 0.9.4 adds a read-only runtime preflight. It enumerates DEX entries, declared Activities, the Application class and `android.app.lib_name` metadata, then statically reads DEX 035–040 class definitions to trace each declared Activity's superclass chain. It can identify standard `GameActivity`, `NativeActivity` and ordinary `Activity` ancestry. The scanner has bounded archive/DEX limits and reports unsupported DEX versions. It verifies the APK path and SHA-256 again, and it keeps execution disabled. This is an archive inventory, not an Android Activity host or an in-game client.

YOLA 0.7.0 adds a single-APK import flow for a user-provided Minecraft Bedrock package.

YOLA 0.7.1 adds a device preflight panel showing the Android API level, supported ABIs, system-reported OpenGL ES version, physical RAM and free private storage. Its RAM, graphics and storage thresholds are preliminary YOLA heuristics only; they are not official Minecraft compatibility requirements and do not certify a device.

YOLA 0.7.2 estimates the uncompressed size of ARM64 native libraries from the APK ZIP directory before extraction. It checks available private-storage space and keeps a 64 MiB reserve; extraction is still guarded by streaming size limits and cleanup if a write fails.

YOLA 0.7.3 also checks available private-storage space during the APK copy itself and stops before writing a chunk that would consume the 64 MiB reserve.

YOLA 0.7.4 repeats the free-space check before each extracted native-library write chunk. If other app or system activity consumes storage after the initial size estimate, extraction stops before consuming the 64 MiB reserve and the temporary staging directory is removed.

YOLA 0.7.5 validates the full 64-byte ELF64 header for every extracted ARM64 library. The format gate checks little-endian encoding, AArch64 machine ID, shared-object type (ET_DYN), ELF version, header size, and bounded program-header entry/count fields. This rejects malformed or wrong-type inputs earlier; it still does not guarantee Android linker compatibility or Minecraft runtime compatibility.

YOLA 0.7.6 cleans up older imported APKs and extracted native-library folders after the replacement import's preferences have been committed successfully. Cleanup accepts only importer-owned file-name patterns whose canonical parent is the expected app-private directory, and always preserves the newly active APK and library directory. Temporary APKs from interrupted earlier imports and incomplete staging directories are also removed. If metadata commit reports failure, cleanup is skipped.

YOLA 0.7.9 hardens restored native-library inventory manifests: it bounds manifest size, validates the declared library count, rejects invalid per-library and aggregate byte sizes, and avoids overflow while summing untrusted manifest values. Corrupt or inconsistent manifests are rejected rather than reused.

The importer:
- opens Android's Storage Access Framework document picker;
- copies the selected file into YOLA's app-private `files/game-apks` directory;
- extracts every direct `lib/arm64-v8a/*.so` entry into a separate app-private runtime staging folder;
- validates each extracted library as ELF64 little-endian AArch64, writes per-library SHA-256 values and publishes a manifest atomically only after the full extraction succeeds;
- limits the copied APK to 2 GiB;
- parses the Android package metadata and requires package ID `com.mojang.minecraftpe`;
- resolves the Bedrock build from a complete manifest version when available, otherwise decodes the documented Android versionCode convention (`97 + YY + 0 + MM + BB`) to `1.YY.MM.BB`;
- keeps incomplete/unknown build identity explicit instead of guessing a rule range;
- requires `lib/arm64-v8a/libminecraftpe.so` in the APK archive;
- validates the library's ELF magic, ELF64 class, little-endian encoding and AArch64 machine ID;
- calculates a separate SHA-256 digest and byte size for `libminecraftpe.so`;
- requests Android signing metadata for the imported APK;
- when Minecraft is installed, compares the imported signing certificate lineage to the installed package and records the result; a mismatch does not block static inspection, but the APK remains unverified;
- records the imported current signer fingerprint and whether it matched the installed package;
- calculates and stores SHA-256 digests for the APK and every extracted ARM64 library, together with version name, resolved Bedrock build, version code, library inventory, sizes and private file paths;
- parses each extracted ELF64 dynamic table, records `DT_SONAME`/`DT_NEEDED`, and builds a dependency-first order for the packaged libraries reachable from `libminecraftpe.so`;
- reads the ELF64 `.dynsym` export table using SysV `DT_HASH` or GNU `DT_GNU_HASH`, filters defined globally/weakly visible function symbols and lists native entrypoint candidates without calling them; malformed optional symbol metadata is reported separately and does not block an otherwise valid dependency inventory;
- separately inventories globally/weakly bound function/IFUNC names marked `SHN_UNDEF` in the root library's `.dynsym`, so externally resolved function requirements can be reviewed without loading the library;
- compares root-library imports with exports from other libraries in its packaged `DT_NEEDED` dependency closure and reports candidate provider files plus names not matched inside the APK; this is a static name match, not a linker-resolution guarantee;
- resolves the Activity-level `android.app.lib_name` value to `lib<name>.so` (default `libmain.so`) and reports whether the corresponding library exists among the checked extracted ARM64 files;
- selects a native Activity using DEX superclass evidence and Activity-specific metadata, and reports ambiguity rather than relying on PackageManager list order;
- applies the Activity's `android.app.func_name` or documented GameActivity/NativeActivity default and checks it against exports in that Activity's selected `.so`;
- parses DEX method/prototype tables and encoded class data to list methods flagged `ACC_NATIVE`, computes JNI short/long names (including overload signatures), and compares them against the root game's exported function names;
- reports exact native-method name matches and `JNI_OnLoad` / `ANativeActivity_onCreate` exports; no symbols are called, and no-match results do not rule out dynamic JNI registration or a method implemented in another shared library;
- lists dependencies not bundled in the APK separately; the current Android device's system-library availability is not guessed;
- restores the imported APK metadata when YOLA is reopened.

No broad storage permission is requested. The copy operation runs on a background executor so a large APK does not block the launcher UI.

## Activity native entrypoint check

The optional Activity metadata key `android.app.func_name` overrides the platform entry function. If absent, GameActivity uses `GameActivity_onCreate` and NativeActivity uses `ANativeActivity_onCreate`. YOLA first identifies a unique native Activity from DEX superclass evidence and component metadata. When there are multiple unresolved candidates, it marks the selection ambiguous rather than taking whichever Activity PackageManager returned first. The selected Activity's `android.app.lib_name` determines the library checked for the entrypoint name. This is a name-level static check only, not proof of runtime ABI compatibility.

## Activity native-library name check

The imported manifest's Activity-level `android.app.lib_name` is treated as the base name passed to `System.loadLibrary`. When metadata is absent, Android's documented default name is `main`. YOLA checks for the corresponding `lib<name>.so` in the extracted ARM64 inventory. This does not prove the library can be loaded or that its entrypoint is compatible with a YOLA-owned Activity.

## Static ELF comparison limits

The packaged symbol report does not parse ELF symbol version tables, model linker namespaces or symbol interposition, or inspect exports supplied by the Android system image. A name match is only a candidate provider; a name without a packaged match may be supplied by Android or be a weak import. No native library is loaded during this analysis.

## Current limits

This stage accepts a single APK only. Split APK sets, XAPK/APKS containers and OBB files are not handled.

If Minecraft is not installed, Android provides no local signing identity for comparison in this flow. If the imported APK has a different signer from the installed game, the signer check is also false. In both cases YOLA may store and inspect the APK statically, but its publisher identity is unverified and native code execution remains blocked. This check is not a Play licensing check.

The importer validates package metadata and the presence of the ARM64 game library. It does not independently establish a Minecraft license or verify a publisher certificate against an externally pinned Microsoft certificate. A local signing-lineage match only means the imported package shares the signing identity lineage of the Minecraft package installed on that device; a mismatch only changes the trust status and does not prevent static analysis. The importer/preflight does not install the APK, launch the imported game, instantiate its declared Activity, execute its DEX code, resolve the Android system-library set, or load any native module. `DexClassLoader` can load classes from an APK, but it does not register that archive's manifest components with Android. `GameActivity` is an Activity entry point declared by the host application's manifest; a YOLA-owned Activity and a separately verified game-native startup contract would still be required. The packaged-library plan is derived from static `DT_NEEDED` metadata and detects cycles/duplicate SONAMEs. It is not yet a proven load order for every Android version, because system-library availability, Android linker namespaces, and version-specific preloads still need device/runtime validation. Extracted `.so` files remain inert files in YOLA's private storage.

The existing "Launch Minecraft" action still opens an already-installed Minecraft app externally through Android. The imported APK is not yet connected to a hosted game Activity or native runtime. The launcher diagnostics now show the device Android API level, supported ABIs, system-reported OpenGL ES version, physical RAM and free private storage. RAM/OpenGL/storage warnings are explicitly YOLA preflight heuristics, not a claim of official Minecraft device certification.

## Next integration steps

1. Inspect the exact imported, signer-verified Bedrock APK and determine whether its native library exposes a documented Android GameActivity/NativeActivity entry contract. Static DEX presence and `DT_NEEDED` inventory are not sufficient evidence.
2. Implement only a YOLA-owned Activity declared in YOLA's own manifest, and only bind it to a game-native entry contract that can be verified from the imported build and tested on a physical device.
3. If the imported build requires unavailable private Android component APIs, undocumented entrypoints, process injection, inline hooks, memory patching, or binary patching, mark that build unsupported instead of bypassing the boundary.
4. Keep imported DEX and `.so` files inert until the host contract and signer identity have both been verified.

Do not mark an imported game as launchable until boot, world entry, pause/resume, clean exit and relaunch pass on a physical device.
