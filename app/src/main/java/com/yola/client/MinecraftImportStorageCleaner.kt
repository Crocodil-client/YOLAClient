package com.yola.client

import java.io.File

/**
 * Removes only superseded files created by MinecraftApkImporter.
 *
 * Cleanup is deliberately constrained to direct children of the two app-private directories.
 * The active APK and native-library directory are retained.
 */
internal object MinecraftImportStorageCleaner {
    private val importedApkName = Regex("^minecraft-[A-Za-z0-9._-]+-[a-fA-F0-9]{12}\\.apk$")
    private val temporaryApkName = Regex("^minecraft-import-[A-Za-z0-9_-]+\\.apk$")
    private val runtimeDirectoryName = Regex("^[a-fA-F0-9]{16}$")
    private val stagingDirectoryName = Regex("^\\.[a-fA-F0-9]{16}\\.staging$")

    fun cleanup(
        importDirectory: File,
        runtimeRoot: File,
        keepApk: File,
        keepNativeDirectory: File
    ): Int {
        return runCatching {
            val importRoot = importDirectory.canonicalFile
            val runtimeDirectory = runtimeRoot.canonicalFile
            val activeApk = keepApk.canonicalFile
            val activeNativeDirectory = keepNativeDirectory.canonicalFile

            if (activeApk.parentFile != importRoot ||
                activeNativeDirectory.parentFile != runtimeDirectory
            ) {
                return 0
            }

            var removed = 0
            importRoot.listFiles().orEmpty().forEach { candidate ->
                val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return@forEach
                if (canonical.parentFile != importRoot || canonical == activeApk || !candidate.isFile) {
                    return@forEach
                }
                if (importedApkName.matches(candidate.name) ||
                    temporaryApkName.matches(candidate.name)
                ) {
                    if (candidate.delete()) removed++
                }
            }

            runtimeDirectory.listFiles().orEmpty().forEach { candidate ->
                val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return@forEach
                if (canonical.parentFile != runtimeDirectory ||
                    canonical == activeNativeDirectory ||
                    !candidate.isDirectory
                ) {
                    return@forEach
                }
                if (runtimeDirectoryName.matches(candidate.name) ||
                    stagingDirectoryName.matches(candidate.name)
                ) {
                    if (candidate.deleteRecursively()) removed++
                }
            }
            removed
        }.getOrDefault(0)
    }
}
