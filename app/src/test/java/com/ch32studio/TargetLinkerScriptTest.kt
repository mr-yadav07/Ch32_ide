package com.ch32studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetLinkerScriptTest {
    @Test
    fun generatesMemoryAndDeviceSpecificScriptsForEveryTemplateBasedTarget() {
        val targets = McuEnvironmentCatalog.targets()
            // CH32V203 uses its pinned device linker script and RV32IMAC profile;
            // this template generator is only for the V003 and VM00X SDK families.
            .filter { it.buildEnabled && it.sdkRoot != "sdk/ch32v203" && it.targetId != McuTargetProfiles.CH32V003F4P6 }

        assertTrue(targets.isNotEmpty())
        for (target in targets) {
            val template = if (target.sdkRoot == "sdk/ch32v003") v003Template() else vm00xTemplate()
            val generated = generateTargetLinkerScript(template, target)

            assertTrue(target.targetId, generated.contains("LENGTH = ${target.flashBytes / 1024L}K"))
            assertTrue(target.targetId, generated.contains("LENGTH = ${target.ramBytes / 1024L}K"))
            assertTrue(target.targetId, generated.contains(target.targetId))
            if (target.sdkRoot == "sdk/ch32v003") {
                assertFalse(generated.contains("CH32V003F4P6"))
            } else {
                val deviceDefine = target.compilerDefines.single()
                assertTrue(generated.contains(deviceDefine))
                if (deviceDefine != "CH32V004") assertFalse(generated.contains("CH32V004"))
            }
        }
    }

    @Test
    fun rejectsTemplateWithUnexpectedMemoryGeometry() {
        val target = requireNotNull(McuEnvironmentCatalog.find("CH32V004F6P1"))
        try {
            generateTargetLinkerScript("FLASH LENGTH = 64K\nRAM LENGTH = 12K", target)
            throw AssertionError("Expected mismatched linker template to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected validation failure.
        }
    }

    private fun v003Template() = """
        FLASH (rx) : ORIGIN = 0x00000000, LENGTH = 16K
        RAM (xrw) : ORIGIN = 0x20000000, LENGTH = 2K
        ASSERT(_ebss <= ORIGIN(RAM) + LENGTH(RAM), "CH32V003F4P6 SRAM overflow")
    """.trimIndent()

    private fun vm00xTemplate() = """
        FLASH (rx) : ORIGIN = 0x00000000, LENGTH = 32K
        RAM (xrw) : ORIGIN = 0x20000000, LENGTH = 6K
        ASSERT(_ebss <= ORIGIN(RAM) + LENGTH(RAM), "CH32V004F6P1 CH32V004 RAM overflow")
    """.trimIndent()
}
