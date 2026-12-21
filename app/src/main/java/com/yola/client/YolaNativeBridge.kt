package com.yola.client

/**
 * JNI bridge to YOLA's own Rust runtime.
 *
 * This library is loaded by the YOLA launcher process only. It is not loaded into Minecraft.
 */
object YolaNativeBridge {
    private const val LIBRARY_NAME = "yola_core"

    val isAvailable: Boolean = try {
        System.loadLibrary(LIBRARY_NAME)
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: SecurityException) {
        false
    }

    external fun nativeRuntimeStatus(): String
    external fun nativeValidateProfile(profileJson: String): String
    external fun nativeModuleCatalog(): String

    fun status(): String =
        if (isAvailable) nativeRuntimeStatus()
        else "YOLA Rust core недоступен для этой архитектуры"

    fun validateProfile(profileJson: String): String =
        if (isAvailable) nativeValidateProfile(profileJson)
        else "native_core_unavailable"

    fun moduleCatalog(): String =
        if (isAvailable) nativeModuleCatalog()
        else "native_core_unavailable"
}
