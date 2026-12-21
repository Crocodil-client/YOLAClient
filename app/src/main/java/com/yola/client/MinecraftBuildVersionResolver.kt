package com.yola.client

/**
 * Resolves Bedrock build labels without guessing from UUIDs or file names.
 *
 * Bedrock Android versionCode convention observed in CaramelClient:
 * 97 + YY + 0 + MM + BB -> 1.YY.MM.BB.
 */
internal object MinecraftBuildVersionResolver {
    private val dottedVersion = Regex("^(?:1\\.)?\\d{2}\\.\\d{1,3}(?:\\.\\d{1,3})?$")
    private val versionCodePattern = Regex("^97(\\d{2})0(\\d{2})(\\d{2})$")

    fun resolve(manifestVersion: String?, versionCode: Long): String? {
        val manifest = manifestVersion
            ?.trim()
            ?.substringBefore('-')
            ?.substringBefore('_')
        val normalizedManifest = manifest
            ?.takeIf { dottedVersion.matches(it) }
            ?.let { if (it.startsWith("1.")) it else "1.$it" }

        // A complete manifest label is authoritative. A short "1.26.40"
        // label is resolved more precisely from versionCode when possible.
        if (normalizedManifest != null && normalizedManifest.split('.').size >= 4) {
            return normalizedManifest
        }

        val match = versionCodePattern.matchEntire(versionCode.toString())
        if (match != null) {
            val year = match.groupValues[1]
            val month = match.groupValues[2]
            val build = match.groupValues[3]
            return "1.$year.$month.$build"
        }

        return normalizedManifest
    }
}
