# YOLA Client

Android visual companion for Minecraft Bedrock. Application ID: `com.yola.client`.

## Build
GitHub Actions builds a debug APK on pushes to `main` and manual dispatch. The workflow uploads an artifact named `YOLA-Client-1.0.0`.

## Implemented
- Kotlin + Jetpack Compose dark interface
- User-enabled Android overlay using a foreground service and persistent notification
- Draggable floating Y button with a compact ClickGUI
- Overlay modules: Crosshair (plus, dot, x, circle), Watermark, ArrayList, Clock and Battery percentage
- HUD scale and margin controls
- Five accent themes: purple, blue, red, green and amber
- Custom watermark label and crosshair size
- Local save/load configuration
- Russian and English interface labels

## Important limitations
YOLA draws independent Android overlay widgets. It does not read Minecraft's screen, game memory, world state, player position, health, FPS, ping, inventory, or other game data. ArrayList reports enabled YOLA visual widgets only. Clock and battery are Android device information, not Minecraft statistics.

The app does not modify Minecraft files and does not use root, Accessibility services, NDK, or code injection. Android may restrict overlays or foreground services on some devices and OS versions. Compatibility with a specific Minecraft release and real-device behavior have not yet been verified.

## Download
Open the latest successful **Android APK** workflow run, then download the `YOLA-Client-1.0.0` artifact from its Artifacts section. It is a ZIP containing the debug APK.
