package com.ch32studio

/**
 * Materialize the exact memory/device linker layout for a non-default target.
 * Templates are pinned SDK assets; only declared memory sizes and device names
 * are substituted. A malformed template fails closed before compilation.
 */
internal fun generateTargetLinkerScript(
    template: String,
    target: McuEnvironmentDescriptor
): String {
    require(target.flashBytes > 0L && target.ramBytes > 0L &&
        target.flashBytes % 1024L == 0L && target.ramBytes % 1024L == 0L) {
        "Invalid linker memory profile for ${target.targetId}."
    }
    val isV003Variant = target.sdkRoot == "sdk/ch32v003"
    val templateFlashKiB = if (isV003Variant) 16L else 32L
    val templateRamKiB = if (isV003Variant) 2L else 6L
    require(template.contains("LENGTH = ${templateFlashKiB}K") &&
        template.contains("LENGTH = ${templateRamKiB}K")) {
        "Pinned linker template does not match the expected memory layout for ${target.targetId}."
    }

    val flashKiB = target.flashBytes / 1024L
    val ramKiB = target.ramBytes / 1024L
    var script = template
        .replace("LENGTH = ${templateFlashKiB}K", "LENGTH = ${flashKiB}K")
        .replace("LENGTH = ${templateRamKiB}K", "LENGTH = ${ramKiB}K")

    if (isV003Variant) {
        script = script.replace("CH32V003F4P6", target.targetId)
    } else {
        val deviceDefine = target.compilerDefines.singleOrNull()
            ?: error("Missing exact WCH device define for ${target.targetId}.")
        script = script.replace("CH32V004F6P1", target.targetId)
            .replace("CH32V004", deviceDefine)
    }

    require(script.contains("LENGTH = ${flashKiB}K") &&
        script.contains("LENGTH = ${ramKiB}K")) {
        "Generated linker memory layout failed validation for ${target.targetId}."
    }
    return script
}
