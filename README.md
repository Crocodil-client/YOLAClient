# YOLA Launcher

Standalone Android launcher for Minecraft Bedrock. Application ID: `com.yola.client`. The launcher minimum Android version is Android 9 (API 28). It also displays advisory checks for more than 1 GB of RAM, at least 1 GB of available internal storage, and OpenGL ES 3.1 or higher.

## What this build does

- Runs as its own Android application: **YOLA Launcher**.
- Checks for the standard Minecraft Bedrock Android package `com.mojang.minecraftpe`.
- Displays the installed package version when Android exposes it.
- Starts Minecraft through Android's public `PackageManager.getLaunchIntentForPackage()` API.
- Opens the Google Play listing when Minecraft is not installed.
- Does not request the overlay permission, run an overlay service, or display floating controls.
- Does not require importing a `.mcpack` or `.levipack`.

The launcher targets Minecraft Bedrock Android **1.26.40** as the first compatibility target. The version displayed by Android is informational; this build does not patch, downgrade, or enforce the Minecraft version.

## Important: launcher vs. in-game client

This APK is now a launcher shell, **not yet a native in-game client**. It starts the installed Minecraft app. It does not currently add an in-game ClickGUI, HUD, client modules, or access to Minecraft world/player data.

Android isolates applications in separate processes and UIDs. A normal launcher APK cannot load its own native library into the private process of the separately installed Minecraft app. The launcher therefore does not attempt injection, memory patching, or modification of Minecraft files.

A future in-game client requires a separately verified integration surface that is compatible with the exact Minecraft build and can be tested on a real device. A successful APK build alone is not evidence of in-game integration.

## Build

GitHub Actions builds a debug APK on pushes to `main` and `feature/standalone-launcher`, pull requests targeting `main`, and manual workflow dispatch. The artifact is named `YOLA-Launcher-Android-0.2.0`.

The artifact contains the debug APK. It is not a Minecraft add-on or a LeviLauncher mod.


## Samsung device compatibility

YOLA is not restricted to one Samsung model. The launcher is built with Android 9 (API 28) as its minimum OS level and performs advisory checks for device RAM and reported OpenGL ES capability. These checks are not a certification that Minecraft will run: actual compatibility depends on the device firmware, GPU driver, available memory, Minecraft's own requirements, and the exact game build. Devices that cannot install or run the official Minecraft version are outside the supported game-compatibility range.


## YOLA Client Lab (0.6.0)

Переключатели модулей управляют интерактивной тестовой сценой в самом YOLA:

- **Crosshair** — прицел с изменяемым размером и цветом.
- **CPS Counter** — подсчёт нажатий тестовой кнопки за скользящую секунду.
- **Keystrokes** — отображение нажатий WASD; экранные кнопки и физическая клавиатура.
- **Coordinates** — демонстрационные XYZ-координаты, изменяемые кнопками WASD и Y+/Y-.
- **Armor Status** — демонстрационный индикатор брони с ручной настройкой значения.
- **Performance Profile** — меняет плотность графики только в предпросмотре YOLA.
- **FPS HUD** — показывает частоту обновления экрана (Гц), не выдавая её за FPS игры.

Это рабочая лаборатория интерфейса, а не внутриигровой клиент. Она не получает позицию, броню, FPS или события ввода из Minecraft и не рисуется поверх Minecraft. Для этих возможностей потребуется подтверждённый игровой интеграционный интерфейс, совместимый с конкретной версией Bedrock.


## Build validation

The Android application version is 0.6.0 (versionCode 6). The CI workflow publishes separate debug and unsigned release APK artifacts for this version after the build and Rust test steps pass.
