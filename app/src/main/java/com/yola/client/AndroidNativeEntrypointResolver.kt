package com.yola.client

internal data class AndroidNativeEntrypointResolution(
    val functionName: String?,
    val source: String?
)

/**
 * Resolves the native Activity entrypoint selected by android.app.func_name.
 * Defaults follow the Android GameActivity and NativeActivity API contracts.
 */
internal object AndroidNativeEntrypointResolver {
    fun resolve(
        declaredFunctionName: String?,
        activitySuperclassKind: ActivitySuperclassReport.Kind?
    ): AndroidNativeEntrypointResolution {
        val explicit = declaredFunctionName
            ?.takeIf { it.isNotBlank() }
        if (explicit != null) {
            return AndroidNativeEntrypointResolution(
                functionName = explicit,
                source = "android.app.func_name"
            )
        }

        return when (activitySuperclassKind) {
            ActivitySuperclassReport.Kind.GAME_ACTIVITY ->
                AndroidNativeEntrypointResolution("GameActivity_onCreate", "GameActivity default")
            ActivitySuperclassReport.Kind.NATIVE_ACTIVITY ->
                AndroidNativeEntrypointResolution("ANativeActivity_onCreate", "NativeActivity default")
            else -> AndroidNativeEntrypointResolution(null, null)
        }
    }
}
