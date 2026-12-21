# YOLA Rust Core

This crate builds the `libyola_core.so` JNI library loaded by the YOLA Android app process.

## Scope

- JNI status bridge.
- Bounded JSON profile validation.
- Stable module identifier validation.
- Release profile configured for LTO, one codegen unit, symbol stripping, and abort-on-panic.

## Important boundary

This shared library is loaded by **YOLA**, not by Minecraft. It does not hook, inject into, patch, or render inside the Minecraft process. A working native client requires a separately verified, supported integration surface for the exact Minecraft build. This crate is not evidence of in-game integration.

## Local host tests

```sh
cargo test --manifest-path native/yola_core/Cargo.toml
```

Android cross-compilation is performed by the GitHub Actions workflow with cargo-ndk.
