package com.yola.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElfPackagedSymbolResolverTest {
    @Test
    fun matchesRootImportsOnlyAgainstReachablePackagedLibraries() {
        val libraries = listOf(
            lib(
                fileName = "libc++_shared.so",
                exports = listOf("__cxa_guard_acquire", "__cxa_guard_release")
            ),
            lib(
                fileName = "libfmod.so",
                exports = listOf("FMOD_System_Create", "__cxa_guard_acquire")
            ),
            lib(
                fileName = "libminecraftpe.so",
                imports = listOf(
                    "__cxa_guard_acquire",
                    "FMOD_System_Create",
                    "__android_log_print",
                    "__cxa_guard_release"
                )
            ),
            // This library is in the APK but is not in the root library's DT_NEEDED closure.
            lib(
                fileName = "libunrelated.so",
                exports = listOf("__android_log_print")
            )
        )

        val report = ElfPackagedSymbolResolver.resolve(
            rootLibrary = "libminecraftpe.so",
            dependencyFirstLoadOrder = listOf(
                "libc++_shared.so",
                "libfmod.so",
                "libminecraftpe.so"
            ),
            libraries = libraries
        )

        assertEquals(
            listOf("__cxa_guard_acquire", "FMOD_System_Create", "__cxa_guard_release"),
            report.candidates.map { it.symbol }
        )
        assertEquals(
            listOf(
                listOf("libc++_shared.so", "libfmod.so"),
                listOf("libfmod.so"),
                listOf("libc++_shared.so")
            ),
            report.candidates.map { it.providerLibraries }
        )
        assertEquals(listOf("__android_log_print"), report.importsWithoutPackagedProvider)
    }

    @Test
    fun deduplicatesRepeatedImportAndExportNames() {
        val report = ElfPackagedSymbolResolver.resolve(
            rootLibrary = "libminecraftpe.so",
            dependencyFirstLoadOrder = listOf("libvendor.so", "libminecraftpe.so"),
            libraries = listOf(
                lib("libvendor.so", exports = listOf("vendor_call", "vendor_call")),
                lib(
                    "libminecraftpe.so",
                    imports = listOf("vendor_call", "vendor_call", "missing_call", "missing_call")
                )
            )
        )

        assertEquals(1, report.candidates.size)
        assertEquals("vendor_call", report.candidates.single().symbol)
        assertEquals(listOf("libvendor.so"), report.candidates.single().providerLibraries)
        assertEquals(listOf("missing_call"), report.importsWithoutPackagedProvider)
    }

    @Test
    fun reportsMultiplePossiblePackagedProvidersWithoutChoosingOne() {
        val report = ElfPackagedSymbolResolver.resolve(
            rootLibrary = "libminecraftpe.so",
            dependencyFirstLoadOrder = listOf(
                "libprovider_a.so",
                "libprovider_b.so",
                "libminecraftpe.so"
            ),
            libraries = listOf(
                lib("libprovider_a.so", exports = listOf("shared_api")),
                lib("libprovider_b.so", exports = listOf("shared_api")),
                lib("libminecraftpe.so", imports = listOf("shared_api"))
            )
        )

        assertEquals(
            listOf("libprovider_a.so", "libprovider_b.so"),
            report.candidates.single().providerLibraries
        )
    }

    @Test
    fun rejectsLoadOrderThatDoesNotPutRootLast() {
        val failure = runCatching {
            ElfPackagedSymbolResolver.resolve(
                rootLibrary = "libminecraftpe.so",
                dependencyFirstLoadOrder = listOf("libminecraftpe.so", "libvendor.so"),
                libraries = listOf(
                    lib("libvendor.so"),
                    lib("libminecraftpe.so")
                )
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    private fun lib(
        fileName: String,
        exports: List<String> = emptyList(),
        imports: List<String> = emptyList()
    ) = ElfLibraryDescription(
        fileName = fileName,
        soname = fileName,
        neededLibraries = emptyList(),
        exportedFunctionSymbols = exports,
        importedFunctionSymbols = imports
    )
}
