package com.ch32studio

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

/**
 * Compatibility facade for the UI/project metadata. The environment catalog is
 * the source of truth; adding a target never requires duplicating its metadata
 * in a second hand-maintained list.
 */
object McuTargetProfiles {
    const val CH32V003F4P6 = "CH32V003F4P6"
    const val CH32V203K8T6 = "CH32V203K8T6"
    const val DEFAULT_ID = CH32V003F4P6

    val all: List<McuTargetProfile> by lazy {
        McuEnvironmentCatalog.targets().map { target ->
            McuTargetProfile(
                id = target.targetId,
                displayName = target.displayName,
                architecture = target.architecture,
                abi = target.mabi.uppercase(),
                deviceHeader = target.deviceHeader,
                flashBytes = target.flashBytes,
                ramBytes = target.ramBytes,
                flashBase = target.flashBase,
                buildSupported = target.buildEnabled,
                programmerSupported = target.programmingEnabled && !target.programmerBackendId.isNullOrBlank()
            )
        }
    }

    val supported: List<McuTargetProfile> by lazy { all.filter { it.buildSupported } }

    fun find(id: String): McuTargetProfile? =
        all.firstOrNull { it.id.equals(id, ignoreCase = true) }

    fun isRegistered(id: String): Boolean = find(id) != null
    fun isBuildSupported(id: String): Boolean = find(id)?.buildSupported == true
}
