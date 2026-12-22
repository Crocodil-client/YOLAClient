package com.yola.client

internal data class NativeActivityCandidate(
    val activityName: String,
    val superclassKind: ActivitySuperclassReport.Kind?,
    val declaredFunctionName: String?,
    val declaredLibraryName: String?
)

internal data class AndroidNativeActivitySelection(
    val activity: NativeActivityCandidate?,
    val diagnostic: String?
)

/**
 * Chooses a native Activity only when the DEX hierarchy or component metadata
 * provides a unique candidate. PackageManager result ordering is not evidence.
 */
internal object AndroidNativeActivitySelector {
    fun select(candidates: List<NativeActivityCandidate>): AndroidNativeActivitySelection {
        val uniqueCandidates = candidates.distinctBy { it.activityName }
        val nativeCandidates = uniqueCandidates.filter { candidate ->
            candidate.superclassKind == ActivitySuperclassReport.Kind.GAME_ACTIVITY ||
                candidate.superclassKind == ActivitySuperclassReport.Kind.NATIVE_ACTIVITY
        }

        if (nativeCandidates.size == 1) {
            return AndroidNativeActivitySelection(nativeCandidates.single(), null)
        }

        if (nativeCandidates.size > 1) {
            val explicitFunctionCandidates = nativeCandidates.filter {
                !it.declaredFunctionName.isNullOrBlank()
            }
            if (explicitFunctionCandidates.size == 1) {
                return AndroidNativeActivitySelection(explicitFunctionCandidates.single(), null)
            }

            val explicitLibraryCandidates = nativeCandidates.filter {
                !it.declaredLibraryName.isNullOrBlank()
            }
            if (explicitFunctionCandidates.isEmpty() && explicitLibraryCandidates.size == 1) {
                return AndroidNativeActivitySelection(explicitLibraryCandidates.single(), null)
            }

            return AndroidNativeActivitySelection(
                activity = null,
                diagnostic = "найдено несколько native Activity; метаданных недостаточно для однозначного выбора"
            )
        }

        val explicitFunctionCandidates = uniqueCandidates.filter {
            !it.declaredFunctionName.isNullOrBlank()
        }
        if (explicitFunctionCandidates.size == 1) {
            return AndroidNativeActivitySelection(explicitFunctionCandidates.single(), null)
        }
        if (explicitFunctionCandidates.size > 1) {
            return AndroidNativeActivitySelection(
                activity = null,
                diagnostic = "несколько Activity задают android.app.func_name, но native superclass не подтверждён"
            )
        }

        val explicitLibraryCandidates = uniqueCandidates.filter {
            !it.declaredLibraryName.isNullOrBlank()
        }
        if (explicitLibraryCandidates.size == 1) {
            return AndroidNativeActivitySelection(explicitLibraryCandidates.single(), null)
        }
        if (explicitLibraryCandidates.size > 1) {
            return AndroidNativeActivitySelection(
                activity = null,
                diagnostic = "несколько Activity задают android.app.lib_name, но native Activity не удалось однозначно определить"
            )
        }

        return AndroidNativeActivitySelection(activity = null, diagnostic = null)
    }
}
