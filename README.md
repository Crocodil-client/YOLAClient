# YOLA Client

Android companion application for Minecraft Bedrock. Application ID: `com.yola.client`.

## Build
GitHub Actions builds a debug APK on every push to `main` and on manual dispatch. The workflow uploads an artifact named `YOLA-Client-1.0.0`.

## Current implementation
- Kotlin and Jetpack Compose dark-purple interface
- Basic floating overlay button, subject to Android's draw-over-other-apps permission
- HUD toggle controls in the app interface

## Important limitations
This is an initial scaffold, not the complete feature set. HUD toggles currently affect only the YOLA interface; they do not render over Minecraft gameplay or read game state. The app does not modify Minecraft files and does not use root, Accessibility services, NDK, or code injection. Compatibility with a particular Minecraft release has not been verified.
