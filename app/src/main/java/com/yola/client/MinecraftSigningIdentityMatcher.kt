package com.yola.client

/**
 * Checks whether an imported APK belongs to the same Android signing identity as the installed
 * Minecraft package. Single-signer key rotation is accepted only when signing histories intersect.
 * Multi-signer packages require the same complete current signer set.
 */
internal object MinecraftSigningIdentityMatcher {
    fun matches(
        installed: YolaSigningIdentity?,
        imported: YolaSigningIdentity?
    ): Boolean {
        if (installed == null || imported == null ||
            installed.currentSigners.isEmpty() || imported.currentSigners.isEmpty()
        ) {
            return false
        }

        if (installed.hasMultipleSigners || imported.hasMultipleSigners) {
            return installed.hasMultipleSigners &&
                imported.hasMultipleSigners &&
                installed.currentSigners == imported.currentSigners
        }

        return installed.certificateHistory.intersect(imported.certificateHistory).isNotEmpty()
    }
}
