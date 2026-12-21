# YOLA Client — Android native module

Target: Minecraft Bedrock Android 1.26.40.x, ARM64, LeviLauncher and its public Preloader Android API.

This is a native LeviLauncher mod package (.levipack), not a Bedrock behavior pack (.mcpack) and not an Android overlay.

## Architecture
- Rust owns module state, validation, configuration parsing and fixed-buffer HUD command generation.
- A small C++ adapter registers modules with the Preloader C++ API and translates the C ABI draw commands.
- No C++ object, string or vector crosses the FFI boundary.
- Release Rust build uses LTO, one codegen unit and abort-on-panic. These settings do not prove a measured FPS gain.

First modules: YOLA Client master switch, configurable Watermark, Crosshair (size/gap/color), and ArrayList. FPS, player/world state, inventory, ping and coordinates are deliberately not claimed because no verified source for them is connected yet.

## Build and test
The CI workflow runs Rust unit tests, cross-compiles the Rust static library for aarch64-linux-android, builds the C++ adapter with the Android NDK and packages the .so into a .levipack.

A successful CI run proves compilation/package creation only. Runtime compatibility still requires a device test with Minecraft 1.26.40.x and LeviLauncher.

Official Rust Android target docs:
- https://doc.rust-lang.org/rustc/platform-support/android.html
- https://rust-lang.github.io/rustup/cross-compilation.html
