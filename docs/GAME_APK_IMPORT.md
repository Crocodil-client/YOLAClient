# YOLA Bedrock APK Import

## What is implemented

YOLA 0.8.2 pins and builds the Apache-2.0 SweetLoader native backend for `arm64-v8a`. YOLA-side JNI adapters expose its in-process activity, touch, menu, and deferred frame-hook lifecycle. The loader is not yet invoked by the launcher because the hosted Bedrock Activity is still missing; this build therefore does not claim an in-game menu or HUD.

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
- when Minecraft is installed, compares the imported signing certificate lineage to the installed package and rejects a mismatch;
- records the imported current signer fingerprint and whether it matched the installed package;
- calculates and stores SHA-256 digests for the APK and every extracted ARM64 library, together with version name, resolved Bedrock build, version code, library inventory, sizes and private file paths;
- parses each extracted ELF64 dynamic table, records `DT_SONAME`/`DT_NEEDED`, and builds a dependency-first order for the packaged libraries reachable from `libminecraftpe.so`;
- lists dependencies not bundled in the APK separately; the current Android device's system-library availability is not guessed;
- restores the imported APK metadata when YOLA is reopened.

No broad storage permission is requested. The copy operation runs on a background executor so a large APK does not block the launcher UI.

## Current limits

This stage accepts a single APK only. Split APK sets, XAPK/APKS containers and OBB files are not handled.

If Minecraft is not installed, Android provides no local trusted signing identity for comparison in this flow. The APK can be stored and inspected, but its publisher identity remains unverified. The native runtime must refuse to load an unverified imported package.

The importer validates package metadata and the presence of the ARM64 game library. It does not independently establish a Minecraft license or verify a publisher certificate against an externally pinned Microsoft certificate. A local signing-lineage match only proves that the imported package shares the signing identity of the Minecraft package installed on that device. The importer does not install the APK, launch the imported game, create a hosted GameActivity, resolve the Android system-library set, or load any native module into Minecraft. The packaged-library plan is derived from static `DT_NEEDED` metadata and detects cycles/duplicate SONAMEs. It is not yet a proven load order for every Android version, because system-library availability, Android linker namespaces, and version-specific preloads still need device/runtime validation. Extracted `.so` files remain inert files in YOLA's private storage.

The existing "Launch Minecraft" action still opens an already-installed Minecraft app externally through Android. The imported APK is not yet connected to a hosted game Activity or native runtime. The launcher diagnostics now show the device Android API level, supported ABIs, system-reported OpenGL ES version, physical RAM and free private storage. RAM/OpenGL/storage warnings are explicitly YOLA preflight heuristics, not a claim of official Minecraft device certification.

## Next integration steps

1. Add a signature-verification policy for the supported official Bedrock package.
2. Extract and validate the required game files into an isolated version directory.
3. Implement the hosted Bedrock Activity/class-loading boundary without redistributing Mojang-owned Java code; verify it against a user-owned APK and keep it in YOLA's process.
4. Load SweetLoader from that hosted Activity, arm its deferred present-boundary installation, and drive the frame pump/input bridge from the game lifecycle.
5. Add YOLA-owned, signed, build-specific hook rules only after their provenance and compatibility are verified; keep unsupported game-data modules disabled.
6. Connect YOLA's module catalogue and HUD settings to the in-game menu.

Do not mark an imported game as launchable until the host boot, world-entry, clean-exit and relaunch checks pass on a physical device.
