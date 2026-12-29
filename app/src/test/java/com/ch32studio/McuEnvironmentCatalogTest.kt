package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McuEnvironmentCatalogTest {
    @Test
    fun ch32v203K8T6UsesDedicatedRv32imacEnvironmentAndSdk() {
        val resolved = requireNotNull(McuEnvironmentCatalog.resolve(McuTargetProfiles.CH32V203K8T6))
        assertEquals("RV32IMAC", resolved.target.architecture)
        assertEquals("rv32imac_zicsr", resolved.target.march)
        assertEquals("ilp32", resolved.target.mabi)
        assertEquals("ch32v20x.h", resolved.target.deviceHeader)
        assertEquals(64L * 1024L, resolved.target.flashBytes)
        assertEquals(20L * 1024L, resolved.target.ramBytes)
        assertEquals(0x08000000L, resolved.target.flashBase)
        assertEquals("startup/startup_ch32v20x_D6.S", resolved.target.startupSource)
        assertEquals("linker/ch32v203k8t6.ld", resolved.target.linkerScript)
        assertTrue(resolved.resources.any { it.id == "wch-ch32v203-sdk" })
        assertTrue(resolved.resources.any { it.id == "rv32imac-ilp32-newlib-runtime" })
        assertEquals(listOf("c", "m", "nosys", "gcc"), resolved.target.runtimeLibraries)
        assertEquals(listOf("-mcmodel=medany"), resolved.target.compilerExtraFlags)
        assertFalse(resolved.target.buildEnabled)
        assertFalse(resolved.target.programmingEnabled)
        assertEquals("WCH_LINK_E_CH32V20X", resolved.target.programmerBackendId)
    }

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
    fun ch32v004HasItsOwnResourcesAndIsBuildOnly() {
        val resolved = requireNotNull(McuEnvironmentCatalog.resolve("CH32V004F6P1"))
        assertEquals("CH32V004F6P1", resolved.target.targetId)
        assertEquals("RV32EMC", resolved.target.architecture)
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
        assertFalse(sdk.downloadFallbackAllowed)
        assertFalse(resolved.resources.any { it.id == "wch-ch32v004-linker" })
        assertEquals(16, resolved.target.peripheralSources.size)
        assertTrue(McuEnvironmentCatalog.isBuildEnabled("CH32V004F6P1"))
        assertEquals(null, resolved.target.programmerBackendId)
        assertTrue(!McuEnvironmentCatalog.isProgrammingEnabled("CH32V004F6P1"))
    }

    @Test
    fun remainingV003PartNumbersShareTheV003SdkAndAreBuildOnly() {
        listOf("CH32V003A4M6", "CH32V003F4U6", "CH32V003J4M6").forEach { id ->
            val target = requireNotNull(McuEnvironmentCatalog.resolve(id)).target
            assertEquals("RV32EC", target.architecture)
            assertEquals(16L * 1024L, target.flashBytes)
            assertEquals(2L * 1024L, target.ramBytes)
            assertEquals("sdk/ch32v003", target.sdkRoot)
            assertEquals("linker/${id.lowercase()}.ld", target.linkerScript)
            assertTrue(target.buildEnabled)
            assertTrue(!target.programmingEnabled)
            assertEquals(null, target.programmerBackendId)
        }
    }

    @Test
    fun vm00xFamilyUsesSharedSdkButUniqueDeviceAndMemoryProfiles() {
        val expected = mapOf(
            "CH32V002A4M6" to (16L * 1024L to 4L * 1024L),
            "CH32V002D4U6" to (16L * 1024L to 4L * 1024L),
            "CH32V002F4P6" to (16L * 1024L to 4L * 1024L),
            "CH32V002F4U6" to (16L * 1024L to 4L * 1024L),
            "CH32V002J4M6" to (16L * 1024L to 4L * 1024L),
            "CH32V004F6P1" to (32L * 1024L to 6L * 1024L),
            "CH32V004F6U1" to (32L * 1024L to 6L * 1024L),
            "CH32V005D6U6" to (32L * 1024L to 6L * 1024L),
            "CH32V005E6R6" to (32L * 1024L to 6L * 1024L),
            "CH32V005F6P6" to (32L * 1024L to 6L * 1024L),
            "CH32V005F6U6" to (32L * 1024L to 6L * 1024L),
            "CH32V006D8U7" to (62L * 1024L to 8L * 1024L),
            "CH32V006E8R6" to (62L * 1024L to 8L * 1024L),
            "CH32V006E8R7" to (62L * 1024L to 8L * 1024L),
            "CH32V006F4U6" to (16L * 1024L to 4L * 1024L),
            "CH32V006F8P7" to (62L * 1024L to 8L * 1024L),
            "CH32V006F8U6" to (62L * 1024L to 8L * 1024L),
            "CH32V006F8U7" to (62L * 1024L to 8L * 1024L),
            "CH32V006K8U6" to (62L * 1024L to 8L * 1024L),
            "CH32V006K8U7" to (62L * 1024L to 8L * 1024L),
            "CH32V007E8R6" to (62L * 1024L to 8L * 1024L),
            "CH32V007E8R7" to (62L * 1024L to 8L * 1024L),
            "CH32V007K8U6" to (62L * 1024L to 8L * 1024L),
            "CH32V007K8U7" to (62L * 1024L to 8L * 1024L),
            "CH32M007E8R6" to (62L * 1024L to 8L * 1024L),
            "CH32M007E8U7" to (62L * 1024L to 8L * 1024L),
            "CH32M007G8R6" to (62L * 1024L to 8L * 1024L),
            "CH32M007K8U7" to (62L * 1024L to 8L * 1024L)
        )
        expected.forEach { (id, memory) ->
            val target = requireNotNull(McuEnvironmentCatalog.resolve(id)).target
            assertEquals(memory.first, target.flashBytes)
            assertEquals(memory.second, target.ramBytes)
            assertEquals("RV32EMC", target.architecture)
            assertEquals("rv32ec_zicsr", target.march)
            assertEquals("ilp32e", target.mabi)
            assertTrue(target.resourcePackageIds.contains("wch-ch32v004-sdk"))
            assertFalse(target.resourcePackageIds.contains("wch-ch32v004-linker"))
            assertEquals("linker/${id.lowercase()}.ld", target.linkerScript)
            assertTrue(target.buildEnabled)
            assertTrue(!target.programmingEnabled)
            assertEquals(listOf("vendor/USER"), target.additionalIncludeDirectories)
        }
        assertEquals(listOf("CH32V004"), requireNotNull(McuEnvironmentCatalog.find("CH32V004F6P1")).compilerDefines)
        assertEquals(listOf("CH32V007_M007"), requireNotNull(McuEnvironmentCatalog.find("CH32M007G8R6")).compilerDefines)
        assertEquals(32, McuEnvironmentCatalog.targets().count { it.buildEnabled })
        assertEquals(1, McuEnvironmentCatalog.targets().count { it.programmingEnabled })
    }

    @Test
    fun unknownTargetsNeverResolveToAnotherTargetsResources() {
        assertEquals(null, McuEnvironmentCatalog.resolve("CH32V203C8T6"))
        assertTrue(!McuEnvironmentCatalog.isBuildEnabled("CH32V203C8T6"))
        assertTrue(!McuEnvironmentCatalog.isProgrammingEnabled("CH32V203C8T6"))
    }
}
