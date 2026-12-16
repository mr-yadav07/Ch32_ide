package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McuTargetProfilesTest {
    @Test
    fun onlyValidatedTargetIsEnabled() {
        assertEquals(listOf(McuTargetProfiles.CH32V003F4P6), McuTargetProfiles.supported.map { it.id })
        assertTrue(McuTargetProfiles.isBuildSupported(McuTargetProfiles.CH32V003F4P6))
        assertFalse(McuTargetProfiles.isBuildSupported("CH32V004"))
        assertFalse(McuTargetProfiles.isBuildSupported("CH32V203C8T6"))
    }

    @Test
    fun targetLookupIsCaseInsensitiveAndUnknownTargetsFailClosed() {
        assertNotNull(McuTargetProfiles.find("ch32v003f4p6"))
        assertNull(McuTargetProfiles.find("CH32V004"))
        assertFalse(McuTargetProfiles.isBuildSupported("CH32V004"))
    }

    @Test
    fun knownButUnvalidatedMcuIsSelectableWithoutBeingBuildEnabled() {
        val profile = McuTargetProfiles.find("CH32V004F6P1")
        assertNotNull(profile)
        assertEquals(32L * 1024L, profile!!.flashBytes)
        assertEquals(6L * 1024L, profile.ramBytes)
        assertFalse(profile.buildSupported)
        assertFalse(profile.programmerSupported)
        assertTrue(McuTargetProfiles.isRegistered("CH32V004F6P1"))
        assertFalse(McuTargetProfiles.isBuildSupported("CH32V004F6P1"))
    }

    @Test
    fun ch32v003ProfileMatchesPackagedMemoryAndAbi() {
        val profile = McuTargetProfiles.find(McuTargetProfiles.DEFAULT_ID)
        assertNotNull(profile)
        assertEquals("RV32EC", profile!!.architecture)
        assertEquals("ILP32E", profile.abi)
        assertEquals("ch32v00x.h", profile.deviceHeader)
        assertEquals(16L * 1024L, profile.flashBytes)
        assertEquals(2L * 1024L, profile.ramBytes)
        assertEquals(0x08000000L, profile.flashBase)
        assertTrue(profile.programmerSupported)
    }
}
