package com.ch32studio

/**
 * Build backends are explicit. A target may only be selectable for builds after
 * its startup, headers, linker script, ABI and programmer profile are integrated.
 */
data class McuTargetProfile(
    val id: String,
    val displayName: String,
    val architecture: String,
    val abi: String,
    val deviceHeader: String,
    val flashBytes: Long,
    val ramBytes: Long,
    val flashBase: Long,
    val buildSupported: Boolean,
    val programmerSupported: Boolean
)

object McuTargetProfiles {
    const val CH32V003F4P6 = "CH32V003F4P6"
    const val DEFAULT_ID = CH32V003F4P6

    /** Add a profile here only after its complete compiler/SDK backend is packaged. */
    val supported = listOf(
        McuTargetProfile(
            id = CH32V003F4P6,
            displayName = "CH32V003F4P6",
            architecture = "RV32EC",
            abi = "ILP32E",
            deviceHeader = "ch32v00x.h",
            flashBytes = 16L * 1024L,
            ramBytes = 2L * 1024L,
            flashBase = 0x08000000L,
            buildSupported = true,
            programmerSupported = true
        )
    )

    fun find(id: String): McuTargetProfile? =
        supported.firstOrNull { it.id.equals(id, ignoreCase = true) }

    fun isBuildSupported(id: String): Boolean = find(id)?.buildSupported == true
}
