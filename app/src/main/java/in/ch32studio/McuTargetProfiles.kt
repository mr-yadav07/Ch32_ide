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
    val buildSupported: Boolean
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
            buildSupported = true
        )
    )

    fun find(id: String): McuTargetProfile? =
        supported.firstOrNull { it.id.equals(id, ignoreCase = true) }

    fun isBuildSupported(id: String): Boolean = find(id)?.buildSupported == true
}
