package com.ch32studio

/**
 * Declarative resource graph for MCU environments.
 *
 * Common host tools are shared by every target. A selected target contributes
 * only its own SDK, startup/system sources, linker layout, ABI runtime and
 * optional programming/debug resources. Resource installation is deliberately
 * separate from target selection: a descriptor never claims a backend is usable
 * until every required package has been verified and its backend is enabled.
 */
enum class McuResourceKind {
    COMMON_TOOLCHAIN,
    CLANG_RESOURCE_HEADERS,
    ABI_RUNTIME,
    DEVICE_HEADERS,
    DEVICE_SDK,
    STARTUP,
    SYSTEM,
    PERIPHERAL_DRIVERS,
    LINKER_SCRIPT,
    FLASH_ALGORITHM,
    DEBUG_SUPPORT
}

data class McuResourcePackage(
    val id: String,
    val kind: McuResourceKind,
    /** Relative path below the app-private toolchain resource store. */
    val installPath: String,
    /** Relative path in the APK asset tree or downloaded package cache. */
    val sourcePath: String,
    /** SHA256SUMS file or signed package manifest used for integrity checks. */
    val integrityManifest: String,
    val requiredForBuild: Boolean = false,
    val requiredForProgramming: Boolean = false,
    val downloadUrl: String? = null,
    val archiveSha256: String? = null,
    val archivePrefix: String? = null,
    val downloadFallbackAllowed: Boolean = true
)

data class McuEnvironmentDescriptor(
    val targetId: String,
    val displayName: String,
    val compilerTarget: String,
    val architecture: String,
    val elfMachine: String,
    val march: String,
    val mabi: String,
    val compilerDefines: List<String>,
    val expectedElfFlags: String,
    val runtimeMultilib: String,
    val runtimeLibraries: List<String>,
    val sdkRoot: String,
    val includeDirectory: String,
    val deviceHeader: String,
    val startupSource: String,
    val systemSources: List<String>,
    val peripheralSources: List<String>,
    val linkerScript: String,
    val flashBase: Long,
    val flashBytes: Long,
    val ramBase: Long,
    val ramBytes: Long,
    val buildEnabled: Boolean,
    val programmingEnabled: Boolean,
    val programmerBackendId: String?,
    val resourcePackageIds: List<String>,
    /** Extra SDK include roots, relative to sdkRoot (e.g. system and USER headers). */
    val additionalIncludeDirectories: List<String> = emptyList(),
    val compilerExtraFlags: List<String> = emptyList()
)

data class ResolvedMcuEnvironment(
    val target: McuEnvironmentDescriptor,
    val resources: List<McuResourcePackage>
)

object McuEnvironmentCatalog {
    private val commonPackages = listOf(
        McuResourcePackage(
            id = "clang-runtime-manifest",
            kind = McuResourceKind.ABI_RUNTIME,
            installPath = "lib/clang-runtimes/multilib.yaml",
            sourcePath = "toolchain/lib/clang-runtimes/multilib.yaml",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        ),
        McuResourcePackage(
            id = "clang-resource-headers",
            kind = McuResourceKind.CLANG_RESOURCE_HEADERS,
            installPath = "lib/clang/23",
            sourcePath = "toolchain/lib/clang/23",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        )
    )

    private val packages = listOf(
        McuResourcePackage(
            id = "rv32ec-ilp32e-runtime",
            kind = McuResourceKind.ABI_RUNTIME,
            installPath = "lib/clang-runtimes/rv32ec/ilp32e",
            sourcePath = "toolchain/lib/clang-runtimes",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        ),
        McuResourcePackage(
            id = "wch-ch32v004-sdk",
            kind = McuResourceKind.DEVICE_SDK,
            installPath = "sdk/ch32v004/vendor",
            sourcePath = "sdk/ch32v004",
            integrityManifest = "pinned-archive-sha256",
            requiredForBuild = true,
            downloadUrl = "https://codeload.github.com/openwch/arduino_core_ch32/zip/refs/tags/1.0.5",
            archiveSha256 = "263f4a014583d8b2a2d6a0bd661ba012747cbd134c18fec4c3b6ad05f1076217",
            archivePrefix = "system/CH32VM00X/",
            // Bundled WCH sources include reviewed V2C startup/RCC and reset-HSI SystemInit overrides;
            // do not silently replace them with a different upstream archive revision.
            downloadFallbackAllowed = false
        ),
        McuResourcePackage(
            id = "wch-ch32v003-sdk",
            kind = McuResourceKind.DEVICE_SDK,
            installPath = "sdk/ch32v003",
            sourcePath = "toolchain/sdk/ch32v003",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        ),
        McuResourcePackage(
            id = "wch-ch32v003-startup",
            kind = McuResourceKind.STARTUP,
            installPath = "sdk/ch32v003/startup",
            sourcePath = "toolchain/sdk/ch32v003/startup",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        ),
        McuResourcePackage(
            id = "rv32imac-ilp32-newlib-runtime",
            kind = McuResourceKind.ABI_RUNTIME,
            installPath = "lib/clang-runtimes/rv32imac/ilp32",
            sourcePath = "toolchain/lib/clang-runtimes/rv32imac/ilp32",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        ),
        McuResourcePackage(
            id = "wch-ch32v203-sdk",
            kind = McuResourceKind.DEVICE_HEADERS,
            installPath = "sdk/ch32v203",
            sourcePath = "toolchain/sdk/ch32v203",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        ),
        McuResourcePackage(
            id = "wch-ch32v003-linker",
            kind = McuResourceKind.LINKER_SCRIPT,
            installPath = "sdk/ch32v003/linker",
            sourcePath = "toolchain/sdk/ch32v003/linker",
            integrityManifest = "toolchain/SHA256SUMS",
            requiredForBuild = true
        )
    )

    private val vm00xPeripheralSources = listOf(
        "vendor/SRC/Peripheral/src/ch32v00X_adc.c",
        "vendor/SRC/Peripheral/src/ch32v00X_dbgmcu.c",
        "vendor/SRC/Peripheral/src/ch32v00X_dma.c",
        "vendor/SRC/Peripheral/src/ch32v00X_exti.c",
        "vendor/SRC/Peripheral/src/ch32v00X_flash.c",
        "vendor/SRC/Peripheral/src/ch32v00X_gpio.c",
        "vendor/SRC/Peripheral/src/ch32v00X_i2c.c",
        "vendor/SRC/Peripheral/src/ch32v00X_iwdg.c",
        "vendor/SRC/Peripheral/src/ch32v00X_misc.c",
        "vendor/SRC/Peripheral/src/ch32v00X_opa.c",
        "vendor/SRC/Peripheral/src/ch32v00X_pwr.c",
        "vendor/SRC/Peripheral/src/ch32v00X_rcc.c",
        "vendor/SRC/Peripheral/src/ch32v00X_spi.c",
        "vendor/SRC/Peripheral/src/ch32v00X_tim.c",
        "vendor/SRC/Peripheral/src/ch32v00X_usart.c",
        "vendor/SRC/Peripheral/src/ch32v00X_wwdg.c"
    )

    private fun v003VariantTarget(targetId: String) = McuEnvironmentDescriptor(
        targetId = targetId,
        displayName = targetId,
        compilerTarget = "riscv32-unknown-elf",
        architecture = "RV32EC",
        elfMachine = "RISC-V",
        march = "rv32ec_zicsr",
        mabi = "ilp32e",
        compilerDefines = emptyList(),
        expectedElfFlags = "RVE",
        runtimeMultilib = "rv32ec/ilp32e",
        runtimeLibraries = listOf("c", "clang_rt.builtins"),
        sdkRoot = "sdk/ch32v003",
        includeDirectory = "include",
        deviceHeader = "ch32v00x.h",
        startupSource = "startup/startup_ch32v00x.S",
        systemSources = listOf("system/system_ch32v00x.c"),
        peripheralSources = listOf("peripheral/ch32v00x_rcc.c"),
        linkerScript = "linker/${targetId.lowercase()}.ld",
        flashBase = 0x08000000L,
        flashBytes = 16L * 1024L,
        ramBase = 0x20000000L,
        ramBytes = 2L * 1024L,
        buildEnabled = true,
        programmingEnabled = false,
        programmerBackendId = null,
        resourcePackageIds = listOf(
            "rv32ec-ilp32e-runtime",
            "wch-ch32v003-sdk",
            "wch-ch32v003-startup",
            "wch-ch32v003-linker"
        )
    )

    private fun vm00xTarget(
        targetId: String,
        flashKiB: Long,
        ramKiB: Long,
        deviceDefine: String
    ) = McuEnvironmentDescriptor(
        targetId = targetId,
        displayName = targetId,
        compilerTarget = "riscv32-unknown-elf",
        architecture = "RV32EMC",
        elfMachine = "RISC-V",
        // The bundled LLVM backend uses the portable RV32EC+Zicsr subset;
        // vendor XW/M-subset instructions are not emitted by this profile.
        march = "rv32ec_zicsr",
        mabi = "ilp32e",
        compilerDefines = listOf(deviceDefine),
        expectedElfFlags = "RVE",
        runtimeMultilib = "rv32ec/ilp32e",
        runtimeLibraries = listOf("c", "clang_rt.builtins"),
        sdkRoot = "sdk/ch32v004",
        includeDirectory = "vendor/SRC/Peripheral/inc",
        deviceHeader = "ch32v00X.h",
        startupSource = "vendor/SRC/Startup/startup_ch32v00X.S",
        systemSources = listOf("vendor/USER/system_ch32v00X.c"),
        peripheralSources = vm00xPeripheralSources,
        linkerScript = "linker/${targetId.lowercase()}.ld",
        flashBase = 0x08000000L,
        flashBytes = flashKiB * 1024L,
        ramBase = 0x20000000L,
        ramBytes = ramKiB * 1024L,
        buildEnabled = true,
        programmingEnabled = false,
        programmerBackendId = null,
        resourcePackageIds = listOf(
            "rv32ec-ilp32e-runtime",
            "wch-ch32v004-sdk"
        ),
        // ch32v00X.h includes system_ch32v00X.h; WCH keeps that header
        // alongside the SystemInit source in USER, not Peripheral/inc.
        additionalIncludeDirectories = listOf("vendor/USER")
    )

    private val targets = listOf(
        McuEnvironmentDescriptor(
            targetId = "CH32V003F4P6",
            displayName = "CH32V003F4P6",
            compilerTarget = "riscv32-unknown-elf",
            architecture = "RV32EC",
            elfMachine = "RISC-V",
            march = "rv32ec_zicsr",
            mabi = "ilp32e",
            compilerDefines = emptyList(),
            expectedElfFlags = "RVE",
            runtimeMultilib = "rv32ec/ilp32e",
            runtimeLibraries = listOf("c", "clang_rt.builtins"),
            sdkRoot = "sdk/ch32v003",
            includeDirectory = "include",
            deviceHeader = "ch32v00x.h",
            startupSource = "startup/startup_ch32v00x.S",
            systemSources = listOf("system/system_ch32v00x.c"),
            peripheralSources = listOf("peripheral/ch32v00x_rcc.c"),
            linkerScript = "linker/ch32v003f4p6.ld",
            flashBase = 0x08000000L,
            flashBytes = 16L * 1024L,
            ramBase = 0x20000000L,
            ramBytes = 2L * 1024L,
            buildEnabled = true,
            programmingEnabled = true,
            programmerBackendId = "WCH_LINK_E_CH32V003",
            resourcePackageIds = listOf(
                "rv32ec-ilp32e-runtime",
                "wch-ch32v003-sdk",
                "wch-ch32v003-startup",
                "wch-ch32v003-linker"
            )
        ),
        // Older CH32V203 family: QingKe V4B / RV32IMAC, distinct from CH32V003/VM00X.
        McuEnvironmentDescriptor(
            targetId = "CH32V203K8T6",
            displayName = "CH32V203K8T6 • LQFP32",
            compilerTarget = "riscv32-unknown-elf",
            architecture = "RV32IMAC",
            elfMachine = "RISC-V",
            march = "rv32imac_zicsr",
            mabi = "ilp32",
            compilerDefines = emptyList(),
            expectedElfFlags = "RVC",
            runtimeMultilib = "rv32imac/ilp32",
            runtimeLibraries = listOf("c", "m", "nosys", "gcc"),
            sdkRoot = "sdk/ch32v203",
            includeDirectory = "include",
            deviceHeader = "ch32v20x.h",
            startupSource = "startup/startup_ch32v20x_D6.S",
            systemSources = listOf("system/system_ch32v20x.c", "core/core_riscv.c", "debug/debug.c"),
            peripheralSources = listOf(
                "peripheral/ch32v20x_adc.c", "peripheral/ch32v20x_bkp.c",
                "peripheral/ch32v20x_can.c", "peripheral/ch32v20x_crc.c",
                "peripheral/ch32v20x_dbgmcu.c", "peripheral/ch32v20x_dma.c",
                "peripheral/ch32v20x_exti.c", "peripheral/ch32v20x_flash.c",
                "peripheral/ch32v20x_gpio.c", "peripheral/ch32v20x_i2c.c",
                "peripheral/ch32v20x_iwdg.c", "peripheral/ch32v20x_misc.c",
                "peripheral/ch32v20x_opa.c", "peripheral/ch32v20x_pwr.c",
                "peripheral/ch32v20x_rcc.c", "peripheral/ch32v20x_rtc.c",
                "peripheral/ch32v20x_spi.c", "peripheral/ch32v20x_tim.c",
                "peripheral/ch32v20x_usart.c", "peripheral/ch32v20x_wwdg.c"
            ),
            linkerScript = "linker/ch32v203k8t6.ld",
            flashBase = 0x08000000L,
            flashBytes = 64L * 1024L,
            ramBase = 0x20000000L,
            ramBytes = 20L * 1024L,
            buildEnabled = false,
            programmingEnabled = false,
            programmerBackendId = "WCH_LINK_E_CH32V20X",
            resourcePackageIds = listOf("rv32imac-ilp32-newlib-runtime", "wch-ch32v203-sdk"),
            additionalIncludeDirectories = listOf("core", "debug", "user"),
            compilerExtraFlags = listOf("-mcmodel=medany")
        ),
        // CH32V002 — 16 KiB Flash / 4 KiB SRAM
        v003VariantTarget("CH32V003A4M6"),
        v003VariantTarget("CH32V003F4U6"),
        v003VariantTarget("CH32V003J4M6"),
        vm00xTarget("CH32V002A4M6", 16, 4, "CH32V002"),
        vm00xTarget("CH32V002D4U6", 16, 4, "CH32V002"),
        vm00xTarget("CH32V002F4P6", 16, 4, "CH32V002"),
        vm00xTarget("CH32V002F4U6", 16, 4, "CH32V002"),
        vm00xTarget("CH32V002J4M6", 16, 4, "CH32V002"),
        // CH32V004 — 32 KiB Flash / 6 KiB SRAM
        vm00xTarget("CH32V004F6P1", 32, 6, "CH32V004"),
        vm00xTarget("CH32V004F6U1", 32, 6, "CH32V004"),
        // CH32V005 — 32 KiB Flash / 6 KiB SRAM
        vm00xTarget("CH32V005D6U6", 32, 6, "CH32V005"),
        vm00xTarget("CH32V005E6R6", 32, 6, "CH32V005"),
        vm00xTarget("CH32V005F6P6", 32, 6, "CH32V005"),
        vm00xTarget("CH32V005F6U6", 32, 6, "CH32V005"),
        // CH32V006 — F4 variants are 16 KiB / 4 KiB; the 8-series are 62 KiB / 8 KiB.
        vm00xTarget("CH32V006D8U7", 62, 8, "CH32V006"),
        vm00xTarget("CH32V006E8R6", 62, 8, "CH32V006"),
        vm00xTarget("CH32V006E8R7", 62, 8, "CH32V006"),
        vm00xTarget("CH32V006F4U6", 16, 4, "CH32V006"),
        vm00xTarget("CH32V006F8P7", 62, 8, "CH32V006"),
        vm00xTarget("CH32V006F8U6", 62, 8, "CH32V006"),
        vm00xTarget("CH32V006F8U7", 62, 8, "CH32V006"),
        vm00xTarget("CH32V006K8U6", 62, 8, "CH32V006"),
        vm00xTarget("CH32V006K8U7", 62, 8, "CH32V006"),
        // CH32V007 — 62 KiB Flash / 8 KiB SRAM
        vm00xTarget("CH32V007E8R6", 62, 8, "CH32V007_M007"),
        vm00xTarget("CH32V007E8R7", 62, 8, "CH32V007_M007"),
        vm00xTarget("CH32V007K8U6", 62, 8, "CH32V007_M007"),
        vm00xTarget("CH32V007K8U7", 62, 8, "CH32V007_M007"),
        // CH32M007 — 62 KiB Flash / 8 KiB SRAM
        vm00xTarget("CH32M007E8R6", 62, 8, "CH32V007_M007"),
        vm00xTarget("CH32M007E8U7", 62, 8, "CH32V007_M007"),
        vm00xTarget("CH32M007G8R6", 62, 8, "CH32V007_M007"),
        vm00xTarget("CH32M007K8U7", 62, 8, "CH32V007_M007")
    )

    private fun isAvailableInThisBuild(targetId: String): Boolean =
        !BuildConfig.CH32V003_ONLY || targetId.equals("CH32V003F4P6", ignoreCase = true)

    fun targets(): List<McuEnvironmentDescriptor> = targets.filter { isAvailableInThisBuild(it.targetId) }

    fun find(targetId: String): McuEnvironmentDescriptor? =
        targets.firstOrNull { it.targetId.equals(targetId, ignoreCase = true) && isAvailableInThisBuild(it.targetId) }

    fun resolve(targetId: String): ResolvedMcuEnvironment? {
        val target = find(targetId) ?: return null
        val byId = packages.associateBy { it.id }
        val targetPackages = target.resourcePackageIds.map { id ->
            byId[id] ?: error("MCU environment '$targetId' references unknown resource package '$id'.")
        }
        return ResolvedMcuEnvironment(target, commonPackages + targetPackages)
    }

    fun isBuildEnabled(targetId: String): Boolean = find(targetId)?.buildEnabled == true
    fun isProgrammingEnabled(targetId: String): Boolean = find(targetId)?.let {
        it.programmingEnabled && !it.programmerBackendId.isNullOrBlank()
    } == true
}
