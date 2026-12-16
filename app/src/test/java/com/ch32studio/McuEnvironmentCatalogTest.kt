package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McuEnvironmentCatalogTest {
    @Test
    fun ch32v003ResolvesSharedAndTargetSpecificResources() {
        val resolved = McuEnvironmentCatalog.resolve(McuTargetProfiles.CH32V003F4P6)
        assertNotNull(resolved)
        assertEquals("rv32ec_zicsr", resolved!!.target.march)
        assertEquals("ilp32e", resolved.target.mabi)
        assertTrue(resolved.resources.any { it.id == "clang-resource-headers" })
        assertTrue(resolved.resources.any { it.id == "wch-ch32v003-sdk" })
        assertTrue(resolved.resources.any { it.id == "wch-ch32v003-linker" })
    }

    @Test
    fun unknownTargetsNeverResolveToAnotherTargetsResources() {
        assertEquals(null, McuEnvironmentCatalog.resolve("CH32V004F6P1"))
        assertTrue(!McuEnvironmentCatalog.isBuildEnabled("CH32V004F6P1"))
        assertTrue(!McuEnvironmentCatalog.isProgrammingEnabled("CH32V004F6P1"))
    }
}
