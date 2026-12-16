package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McuEnvironmentCatalogTest {
    @Test
    fun ch32v003ResolvesSharedAndTargetSpecificResources() {
        val resolved = requireNotNull(McuEnvironmentCatalog.resolve(McuTargetProfiles.CH32V003F4P6))
        assertEquals("RISC-V", resolved.target.elfMachine)
        assertEquals("rv32ec_zicsr", resolved.target.march)
        assertEquals("ilp32e", resolved.target.mabi)
        assertEquals(listOf("c", "clang_rt.builtins"), resolved.target.runtimeLibraries)
        assertTrue(resolved.resources.any { it.id == "clang-resource-headers" })
        assertTrue(resolved.resources.any { it.id == "wch-ch32v003-sdk" })
        assertTrue(resolved.resources.any { it.id == "wch-ch32v003-linker" })
        assertEquals("WCH_LINK_E_CH32V003", resolved.target.programmerBackendId)
    }

    @Test
    fun ch32v004HasItsOwnResourcesButRemainsBuildAndFlashGated() {
        val resolved = requireNotNull(McuEnvironmentCatalog.resolve("CH32V004F6P1"))
        assertEquals("CH32V004F6P1", resolved.target.targetId)
        assertEquals("RV32ECXW", resolved.target.architecture)
        assertEquals(listOf("vendor/USER"), resolved.target.additionalIncludeDirectories)
        assertEquals("rv32ec_zicsr", resolved.target.march)
        assertEquals("ilp32e", resolved.target.mabi)
        assertEquals(listOf("CH32V004"), resolved.target.compilerDefines)
        assertEquals(32L * 1024L, resolved.target.flashBytes)
        assertEquals(6L * 1024L, resolved.target.ramBytes)
        assertTrue(resolved.resources.any { it.id == "wch-ch32v004-sdk" })
        val sdk = resolved.resources.first { it.id == "wch-ch32v004-sdk" }
        assertEquals("263f4a014583d8b2a2d6a0bd661ba012747cbd134c18fec4c3b6ad05f1076217", sdk.archiveSha256)
        assertTrue(sdk.downloadUrl!!.startsWith("https://"))
        assertTrue(resolved.resources.any { it.id == "wch-ch32v004-linker" })
        assertEquals(16, resolved.target.peripheralSources.size)
        assertTrue(!McuEnvironmentCatalog.isBuildEnabled("CH32V004F6P1"))
        assertEquals(null, resolved.target.programmerBackendId)
        assertTrue(!McuEnvironmentCatalog.isProgrammingEnabled("CH32V004F6P1"))
    }

    @Test
    fun unknownTargetsNeverResolveToAnotherTargetsResources() {
        assertEquals(null, McuEnvironmentCatalog.resolve("CH32V203C8T6"))
        assertTrue(!McuEnvironmentCatalog.isBuildEnabled("CH32V203C8T6"))
        assertTrue(!McuEnvironmentCatalog.isProgrammingEnabled("CH32V203C8T6"))
    }
}
