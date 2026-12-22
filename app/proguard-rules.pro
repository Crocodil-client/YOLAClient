# Keep this file for YOLA-specific rules as native or reflective integrations are added.
# AndroidX and Jetpack Compose publish their own consumer rules.

# SweetLoader resolves these JNI classes and native method names by their exact binary names.
-keep class org.chimeramc.client.preloader.PreloaderInput { *; }
-keep class org.chimeramc.client.preloader.PreloaderMenu { *; }
-keep class org.chimeramc.client.core.mods.ModManager { *; }
-keep class com.yola.client.runtime.YolaNativeRuntime { *; }
