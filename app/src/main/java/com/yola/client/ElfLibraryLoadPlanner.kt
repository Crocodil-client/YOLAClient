package com.yola.client

internal data class ElfLibraryDescription(
    val fileName: String,
    val soname: String?,
    val neededLibraries: List<String>,
    val dynamicSymbolCount: Int? = null,
    val exportedFunctionSymbols: List<String> = emptyList(),
    val importedFunctionSymbols: List<String> = emptyList(),
    val dynamicSymbolParseDiagnostic: String? = null
)

internal data class ElfLibraryLoadPlan(
    /** Packaged libraries in dependency-first order; the root game library is last. */
    val orderedPackagedLibraries: List<String>,
    /** DT_NEEDED names not present among the APK's ARM64 libraries. */
    val nonPackagedDependencies: List<String>
)

/**
 * Builds a dependency-first inventory from ELF DT_NEEDED metadata.
 *
 * Non-packaged dependencies are intentionally left unresolved: determining which ones are
 * supplied by a particular Android system image is a separate device-side linker check.
 * This class never loads a library.
 */
internal object ElfLibraryLoadPlanner {
    fun createPlan(
        rootLibrary: String,
        libraries: Collection<ElfLibraryDescription>
    ): ElfLibraryLoadPlan {
        val byFileName = linkedMapOf<String, ElfLibraryDescription>()
        val bySoname = linkedMapOf<String, ElfLibraryDescription>()

        libraries.forEach { library ->
            require(library.fileName.endsWith(".so") && '/' !in library.fileName && '\\' !in library.fileName) {
                "Недопустимое имя ARM64 shared library: ${library.fileName}"
            }
            require(byFileName.put(library.fileName, library) == null) {
                "Повторяющееся имя ARM64 shared library: ${library.fileName}"
            }
            val soname = library.soname ?: library.fileName
            require(soname.endsWith(".so") && '/' !in soname && '\\' !in soname) {
                "Недопустимый ELF SONAME: $soname"
            }
            val previous = bySoname.put(soname, library)
            require(previous == null || previous.fileName == library.fileName) {
                "Несколько ARM64-библиотек объявляют один SONAME: $soname"
            }
        }

        val root = byFileName[rootLibrary] ?: bySoname[rootLibrary]
            ?: throw IllegalArgumentException("Корневая игровая библиотека не найдена: $rootLibrary")

        val visiting = linkedSetOf<String>()
        val visited = linkedSetOf<String>()
        val ordered = mutableListOf<String>()
        val external = linkedSetOf<String>()

        fun visit(library: ElfLibraryDescription) {
            if (library.fileName in visited) return
            if (!visiting.add(library.fileName)) {
                throw IllegalArgumentException(
                    "Циклическая DT_NEEDED зависимость: ${(visiting + library.fileName).joinToString(" -> ")}"
                )
            }

            library.neededLibraries.forEach { dependency ->
                val packaged = bySoname[dependency] ?: byFileName[dependency]
                if (packaged == null) {
                    external += dependency
                } else {
                    visit(packaged)
                }
            }

            visiting.remove(library.fileName)
            visited += library.fileName
            ordered += library.fileName
        }

        visit(root)
        return ElfLibraryLoadPlan(
            orderedPackagedLibraries = ordered,
            nonPackagedDependencies = external.toList()
        )
    }
}
