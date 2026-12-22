package com.yola.client

/**
 * A name-level candidate only: this does not model ELF symbol versions, weak binding
 * semantics, linker namespaces, symbol interposition, or Android's runtime linker.
 */
internal data class ElfPackagedSymbolCandidate(
    val symbol: String,
    val providerLibraries: List<String>
)

internal data class ElfPackagedSymbolReport(
    val candidates: List<ElfPackagedSymbolCandidate>,
    /** Imports for which none of the reachable packaged libraries exports the same name. */
    val importsWithoutPackagedProvider: List<String>
)

/**
 * Compares the root library's undefined function names with exports from packaged libraries
 * in the root library's dependency-first DT_NEEDED closure.
 *
 * It deliberately reports candidates instead of claiming that the Android linker will
 * resolve a symbol. System libraries and symbol-version requirements are outside this scan.
 */
internal object ElfPackagedSymbolResolver {
    fun resolve(
        rootLibrary: String,
        dependencyFirstLoadOrder: List<String>,
        libraries: Collection<ElfLibraryDescription>
    ): ElfPackagedSymbolReport {
        require(rootLibrary.endsWith(".so") && '/' !in rootLibrary && '\\' !in rootLibrary) {
            "Недопустимое имя корневой ELF-библиотеки: $rootLibrary"
        }
        require(dependencyFirstLoadOrder.isNotEmpty()) {
            "Порядок ELF-зависимостей пуст."
        }
        require(dependencyFirstLoadOrder.lastOrNull() == rootLibrary) {
            "Корневая ELF-библиотека должна находиться последней в dependency-first порядке."
        }
        require(dependencyFirstLoadOrder.distinct().size == dependencyFirstLoadOrder.size) {
            "В порядке ELF-зависимостей есть повторяющиеся библиотеки."
        }

        val byFileName = linkedMapOf<String, ElfLibraryDescription>()
        libraries.forEach { library ->
            require(library.fileName.endsWith(".so") && '/' !in library.fileName && '\\' !in library.fileName) {
                "Недопустимое имя ARM64 shared library: ${library.fileName}"
            }
            require(byFileName.put(library.fileName, library) == null) {
                "Повторяющееся имя ARM64 shared library: ${library.fileName}"
            }
        }

        val orderedDescriptions = dependencyFirstLoadOrder.map { fileName ->
            byFileName[fileName]
                ?: throw IllegalArgumentException("ELF-библиотека из load order не найдена: $fileName")
        }
        val root = orderedDescriptions.last()
        val providersBySymbol = linkedMapOf<String, MutableList<String>>()

        orderedDescriptions.dropLast(1).forEach { provider ->
            provider.exportedFunctionSymbols.distinct().forEach { symbol ->
                providersBySymbol.getOrPut(symbol) { mutableListOf() } += provider.fileName
            }
        }

        val candidates = mutableListOf<ElfPackagedSymbolCandidate>()
        val withoutProvider = mutableListOf<String>()
        root.importedFunctionSymbols.distinct().forEach { symbol ->
            val providers = providersBySymbol[symbol].orEmpty()
            if (providers.isEmpty()) {
                withoutProvider += symbol
            } else {
                candidates += ElfPackagedSymbolCandidate(symbol, providers.toList())
            }
        }

        return ElfPackagedSymbolReport(
            candidates = candidates,
            importsWithoutPackagedProvider = withoutProvider
        )
    }
}
