package com.yola.client

internal data class AndroidNativeLibraryMetadataResolution(
    val expectedFileName: String?,
    val isPackaged: Boolean?,
    val diagnostic: String?
)

/**
 * Resolves android.app.lib_name using Android's documented library-name convention.
 * The metadata value is a System.loadLibrary-style basename, not a filename.
 */
internal object AndroidNativeLibraryMetadataResolver {
    private const val DEFAULT_LIBRARY_NAME = "main"
    private val safeBaseName = Regex("^[A-Za-z0-9_+.-]+$")

    fun resolve(
        declaredLibraryName: String?,
        packagedLibraryFileNames: Collection<String>
    ): AndroidNativeLibraryMetadataResolution {
        val baseName = declaredLibraryName?.takeIf { it.isNotBlank() }
            ?: DEFAULT_LIBRARY_NAME

        if (baseName != baseName.trim() ||
            !safeBaseName.matches(baseName) ||
            baseName == "." ||
            baseName == ".."
        ) {
            return AndroidNativeLibraryMetadataResolution(
                expectedFileName = null,
                isPackaged = null,
                diagnostic = "android.app.lib_name содержит недопустимое имя библиотеки."
            )
        }

        if (baseName.endsWith(".so")) {
            return AndroidNativeLibraryMetadataResolution(
                expectedFileName = null,
                isPackaged = null,
                diagnostic = "android.app.lib_name должен содержать базовое имя без суффикса .so."
            )
        }

        val expectedFileName = "lib$baseName.so"
        val packaged = expectedFileName in packagedLibraryFileNames
        return AndroidNativeLibraryMetadataResolution(
            expectedFileName = expectedFileName,
            isPackaged = packaged,
            diagnostic = if (packaged) {
                null
            } else {
                "Ожидаемая библиотека $expectedFileName отсутствует среди извлечённых ARM64 .so."
            }
        )
    }
}
