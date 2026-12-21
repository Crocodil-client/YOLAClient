package com.yola.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElfLibraryLoadPlannerTest {
    @Test
    fun ordersPackagedDependenciesBeforeMinecraftLibrary() {
        val plan = ElfLibraryLoadPlanner.createPlan(
            "libminecraftpe.so",
            listOf(
                lib("libminecraftpe.so", listOf("libfmod.so", "libc++_shared.so", "libandroid.so")),
                lib("libfmod.so", listOf("libc++_shared.so", "liblog.so")),
                lib("libc++_shared.so", emptyList())
            )
        )

        assertEquals(
            listOf("libc++_shared.so", "libfmod.so", "libminecraftpe.so"),
            plan.orderedPackagedLibraries
        )
        assertEquals(listOf("libandroid.so", "liblog.so"), plan.nonPackagedDependencies)
    }

    @Test
    fun deduplicatesSharedDependencies() {
        val plan = ElfLibraryLoadPlanner.createPlan(
            "libminecraftpe.so",
            listOf(
                lib("libminecraftpe.so", listOf("libfmod.so", "libaudio.so")),
                lib("libfmod.so", listOf("libc++_shared.so")),
                lib("libaudio.so", listOf("libc++_shared.so")),
                lib("libc++_shared.so", emptyList())
            )
        )

        assertEquals(4, plan.orderedPackagedLibraries.size)
        assertEquals(1, plan.orderedPackagedLibraries.count { it == "libc++_shared.so" })
    }

    @Test
    fun detectsDependencyCyclesInsteadOfProducingAnUnsafeOrder() {
        val error = runCatching {
            ElfLibraryLoadPlanner.createPlan(
                "libminecraftpe.so",
                listOf(
                    lib("libminecraftpe.so", listOf("libfmod.so")),
                    lib("libfmod.so", listOf("libminecraftpe.so"))
                )
            )
        }.exceptionOrNull()

        assertNotNull(error)
        assertTrue(error!!.message.orEmpty().contains("Циклическая"))
    }

    @Test
    fun rejectsDuplicateSonames() {
        val error = runCatching {
            ElfLibraryLoadPlanner.createPlan(
                "libminecraftpe.so",
                listOf(
                    lib("libminecraftpe.so", emptyList()),
                    ElfLibraryDescription("libcopy.so", "libminecraftpe.so", emptyList())
                )
            )
        }.exceptionOrNull()

        assertNotNull(error)
    }

    private fun lib(name: String, needed: List<String>) =
        ElfLibraryDescription(name, name, needed)
}
