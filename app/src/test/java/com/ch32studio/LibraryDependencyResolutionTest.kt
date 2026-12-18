package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryDependencyResolutionTest {
    @Test
    fun resolvesTransitiveDependenciesBeforeDependentsAndDeduplicatesSharedNodes() {
        val catalogue = listOf(
            pkg("core"),
            pkg("left", "core"),
            pkg("right", "core"),
            pkg("app", "left", "right")
        ).associateBy { it.id }

        val order = resolveLibraryInstallOrder("app", catalogue).map { it.id }

        assertEquals(listOf("core", "left", "right", "app"), order)
    }

    @Test
    fun rejectsMissingTransitiveDependency() {
        val catalogue = listOf(pkg("app", "missing")).associateBy { it.id }

        expectFailure("missing") {
            resolveLibraryInstallOrder("app", catalogue)
        }
    }

    @Test
    fun rejectsDirectAndIndirectDependencyCycles() {
        val directCycle = listOf(pkg("app", "app")).associateBy { it.id }
        expectFailure("Circular dependency") {
            resolveLibraryInstallOrder("app", directCycle)
        }

        val indirectCycle = listOf(
            pkg("app", "core"),
            pkg("core", "utils"),
            pkg("utils", "app")
        ).associateBy { it.id }
        expectFailure("Circular dependency") {
            resolveLibraryInstallOrder("app", indirectCycle)
        }
    }

    @Test
    fun rejectsUnknownRootPackage() {
        expectFailure("absent from the catalogue") {
            resolveLibraryInstallOrder("not-installed", emptyMap())
        }
    }

    private fun pkg(id: String, vararg dependencies: String) = LibraryPackage(
        id = id,
        name = id,
        version = "1.0.0",
        description = "",
        license = "MIT",
        targets = listOf("*"),
        dependencies = dependencies.toList(),
        files = emptyList()
    )

    private fun expectFailure(message: String, block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected dependency resolution to fail.")
        } catch (error: IllegalArgumentException) {
            assertEquals(true, error.message?.contains(message) == true)
        } catch (error: IllegalStateException) {
            assertEquals(true, error.message?.contains(message) == true)
        }
    }
}
