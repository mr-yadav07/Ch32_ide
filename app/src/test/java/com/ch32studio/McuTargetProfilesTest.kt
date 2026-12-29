package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McuTargetProfilesTest {
    @Test
    fun registeredTargetsExposeOnlyValidatedBuildAndProgramProfiles() {
        assertEquals(33, McuTargetProfiles.supported.size)
        assertEquals(33, McuTargetProfiles.all.size)
        assertEquals(2, McuTargetProfiles.all.count { it.programmerSupported })
        assertTrue(McuTargetProfiles.isBuildSupported(McuTargetProfiles.CH32V003F4P6))
        assertTrue(McuTargetProfiles.isBuildSupported("CH32V004F6P1"))
        assertFalse(McuTargetProfiles.isBuildSupported("CH32V004"))
        assertFalse(McuTargetProfiles.isBuildSupported("CH32V203C8T6"))
        assertTrue(McuTargetProfiles.isRegistered(McuTargetProfiles.CH32V203K8T6))
        assertTrue(McuTargetProfiles.isBuildSupported(McuTargetProfiles.CH32V203K8T6))
    }

    @Test
    fun targetLookupIsCaseInsensitiveAndUnknownTargetsFailClosed() {
        assertNotNull(McuTargetProfiles.find("ch32v003f4p6"))
        assertNull(McuTargetProfiles.find("CH32V004"))
        assertFalse(McuTargetProfiles.isBuildSupported("CH32V004"))
    }

    @Test
    fun knownVm00xMcuIsBuildEnabledButNotProgrammable() {
        val profile = requireNotNull(McuTargetProfiles.find("CH32V004F6P1"))
        assertEquals(32L * 1024L, profile.flashBytes)
        assertEquals(6L * 1024L, profile.ramBytes)
        assertTrue(profile.buildSupported)
        assertFalse(profile.programmerSupported)
        assertTrue(McuTargetProfiles.isRegistered("CH32V004F6P1"))
        assertTrue(McuTargetProfiles.isBuildSupported("CH32V004F6P1"))
    }

    @Test
    fun ch32v203K8T6ProfileIsSelectableWithCorrectMemoryAbiAndBuildProgrammingEnabled() {
        val profile = requireNotNull(McuTargetProfiles.find(McuTargetProfiles.CH32V203K8T6))
        assertEquals("RV32IMAC", profile.architecture)
        assertEquals("ILP32", profile.abi)
        assertEquals("ch32v20x.h", profile.deviceHeader)
        assertEquals(64L * 1024L, profile.flashBytes)
        assertEquals(20L * 1024L, profile.ramBytes)
        assertEquals(0x08000000L, profile.flashBase)
        assertTrue(profile.buildSupported)
        assertTrue(profile.programmerSupported)
        assertTrue(McuEnvironmentCatalog.isBuildEnabled(McuTargetProfiles.CH32V203K8T6))
        assertTrue(McuEnvironmentCatalog.isProgrammingEnabled(McuTargetProfiles.CH32V203K8T6))
        val environment = requireNotNull(McuEnvironmentCatalog.resolve(McuTargetProfiles.CH32V203K8T6))
        assertEquals("rv32imac_zicsr", environment.target.march)
        assertEquals("ilp32", environment.target.mabi)
        assertTrue(environment.resources.any { it.id == "wch-ch32v203-sdk" })
        assertTrue(environment.resources.any { it.id == "rv32imac-ilp32-newlib-runtime" })
    }

    @Test
    fun ch32v003ProfileMatchesPackagedMemoryAndAbi() {
        val profile = requireNotNull(McuTargetProfiles.find(McuTargetProfiles.DEFAULT_ID))
        assertEquals("RV32EC", profile.architecture)
        assertEquals("ILP32E", profile.abi)
        assertEquals("ch32v00x.h", profile.deviceHeader)
        assertEquals(16L * 1024L, profile.flashBytes)
        assertEquals(2L * 1024L, profile.ramBytes)
        assertEquals(0x08000000L, profile.flashBase)
        assertTrue(profile.programmerSupported)
    }
}
