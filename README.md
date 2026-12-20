# YOLA Client

Android visual companion for Minecraft Bedrock. Application ID: `com.yola.client`.

## Build
GitHub Actions builds a debug APK on pushes to `main` and manual dispatch. The workflow uploads an artifact named `YOLA-Client-1.0.0`.

## Implemented UI and visual features
- Kotlin + Jetpack Compose dark purple interface with four sections: Home, HUD, Style and Settings
- Gradient hero panel, status indicator, compact cards, animated content-size transitions and quick presets
- Five accent themes: purple, blue, red, green and amber
- User-enabled Android overlay using a foreground service and persistent notification
- Draggable floating Y button and compact ClickGUI with visual/device module toggles
- Crosshair styles: plus, dot, x, circle, square and diamond; configurable size, color and glow
- Custom watermark text, HUD scale, screen margin, panel opacity and corner radius
- HUD edit mode: drag supported widgets and persist their positions
- HUD modules: Watermark, Crosshair, ArrayList, Clock, Date, Battery, Compass, Device Info and Stopwatch
- Three local configuration profile slots for saving/loading module and appearance settings
- Local preferences and Russian/English interface labels

## Device data and limitations
- Compass reads the Android device's rotation-vector sensor.
- Battery percentage and temperature are read from Android's battery status.
- Clock/date use Android device time.
- Device Info shows Android available RAM and the app data-volume storage statistics; these are not Minecraft performance metrics.
- Stopwatch measures time since the current overlay service instance started.
- ArrayList reports enabled YOLA widgets only.

YOLA draws independent Android overlay widgets. It does not read Minecraft's screen, game memory, world state, player position, health, FPS, ping, inventory, or other game data. It does not modify Minecraft files and does not use root, Accessibility services, NDK, or code injection.

Android may restrict overlays or foreground services on some devices and OS versions. Compatibility with a specific Minecraft release and real-device behavior have not yet been verified. HUD edit mode and touch behavior should be tested on the target Android device.

## Download
Open the latest successful **Android APK** workflow run, then download the `YOLA-Client-1.0.0` artifact from its Artifacts section. It is a ZIP containing the debug APK.
