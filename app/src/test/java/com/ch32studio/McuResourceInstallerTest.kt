package com.ch32studio

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McuResourceInstallerTest {
    @Test
    fun bundledVm00xSdkInstallsOfflineAndDetectsModifiedFiles() {
        val root = Files.createTempDirectory("ch32-mcu-resource-test").toFile()
        try {
            val source = File(root, "sdk/ch32v004")
            File(source, "include").mkdirs()
            File(source, "startup").mkdirs()
            File(source, "system").mkdirs()
            File(source, "peripheral").mkdirs()
            File(source, "linker").mkdirs()
            File(source, "include/ch32v00X.h").writeText(
                "#if !defined(CH32V002) && !defined(CH32V005) && !defined(CH32V006)&& !defined(CH32V007_M007)\n"
            )
            File(source, "startup/startup_ch32v00X.S").writeText("_start:\\n")
            File(source, "system/system_ch32v00X.c").writeText("void SystemInit(void) {}\\n")
            File(source, "system/system_ch32v00X.h").writeText("void SystemInit(void);\\n")
            File(source, "peripheral/ch32v00X_rcc.c").writeText("void RCC_Init(void) {}\\n")

            val resource = vm00xResource()
            val cache = File(root, "cache")
            val installed = McuResourceInstaller.install(resource, root, cache)
            assertTrue(installed.message, installed.success)
            assertTrue(McuResourceInstaller.isInstalled(resource, root))

            val header = File(root, "sdk/ch32v004/vendor/SRC/Peripheral/inc/ch32v00X.h")
            assertTrue(header.readText().contains("!defined(CH32V004)"))
            File(root, "sdk/ch32v004/vendor/SRC/Peripheral/src/ch32v00X_rcc.c")
                .writeText("tampered")
            assertFalse(McuResourceInstaller.isInstalled(resource, root))

            val repaired = McuResourceInstaller.install(resource, root, cache)
            assertTrue(repaired.message, repaired.success)
            assertTrue(McuResourceInstaller.isInstalled(resource, root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun bundledLinkerTemplateIsInstalledIntoTargetSdkRoot() {
        val root = Files.createTempDirectory("ch32-linker-resource-test").toFile()
        try {
            val source = File(root, "bundled/ch32v004/linker")
            source.mkdirs()
            File(source, "ch32v004f6p1.ld").writeText("MEMORY {}")
            val resource = McuResourcePackage(
                id = "wch-ch32v004-linker",
                kind = McuResourceKind.LINKER_SCRIPT,
                installPath = "sdk/ch32v004/linker",
                sourcePath = "bundled/ch32v004/linker",
                integrityManifest = "toolchain/SHA256SUMS",
                requiredForBuild = true
            )
            val result = McuResourceInstaller.install(resource, root, File(root, "cache"))
            assertTrue(result.message, result.success)
            assertTrue(File(root, "sdk/ch32v004/linker/ch32v004f6p1.ld").isFile)
            assertTrue(McuResourceInstaller.isInstalled(resource, root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missingBundledSdkFailsClosedWhenOnlineFallbackIsDisabled() {
        val root = Files.createTempDirectory("ch32-mcu-resource-missing").toFile()
        try {
            val result = McuResourceInstaller.install(vm00xResource(), root, File(root, "cache"))
            assertFalse(result.success)
            assertTrue(result.message.contains("Required offline SDK resource is missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun vm00xResource() = McuResourcePackage(
        id = "wch-ch32v004-sdk",
        kind = McuResourceKind.DEVICE_SDK,
        installPath = "sdk/ch32v004/vendor",
        sourcePath = "sdk/ch32v004",
        integrityManifest = "toolchain/SHA256SUMS",
        requiredForBuild = true,
        downloadUrl = "https://example.invalid/ch32vm00x.zip",
        archiveSha256 = "263f4a014583d8b2a2d6a0bd661ba012747cbd134c18fec4c3b6ad05f1076217",
        archivePrefix = "system/CH32VM00X/",
        downloadFallbackAllowed = false
    )
}
