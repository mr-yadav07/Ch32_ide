#!/usr/bin/env python3
"""Static guardrails for the CH32 Studio multi-target build-only baseline.

Each build-enabled MCU must have a reviewed compiler/SDK/linker profile and
matrix compile/link validation. Programming remains separately gated by exact
device identity, protection handling and physical readback evidence.
"""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    file = ROOT / path
    if not file.is_file():
        raise AssertionError(f"Required source file is missing: {path}")
    return file.read_text(encoding="utf-8")

profiles = read("app/src/main/java/in/ch32studio/McuTargetProfiles.kt")
environments = read("app/src/main/java/in/ch32studio/McuEnvironmentCatalog.kt")
runner = read("app/src/main/java/in/ch32studio/ToolchainRunner.kt")
linker_generation = read("app/src/main/java/in/ch32studio/TargetLinkerScript.kt")
programmer = read("app/src/main/java/in/ch32studio/WchLinkEProgrammer.kt")
main = read("app/src/main/java/in/ch32studio/MainActivity.kt")
workspace = read("app/src/main/java/in/ch32studio/ProjectWorkspace.kt")
libraries = read("app/src/main/java/in/ch32studio/LibraryManager.kt")
usb_repo = read("app/src/main/java/in/ch32studio/UsbProbeRepository.kt")
serial = read("app/src/main/java/in/ch32studio/WchLinkSerialTransport.kt")

target_section = environments.split("private val targets = listOf(", 1)[1].split("fun targets()", 1)[0]
profile_blocks = re.findall(r"McuEnvironmentDescriptor\((.*?)\n\s{8}\)", target_section, re.S)
assert profile_blocks, "No MCU environment descriptors are declared."

def field(block: str, name: str):
    match = re.search(rf"\b{name}\s*=\s*([^,\n]+)", block)
    return match.group(1).strip() if match else None

buildable = [b for b in profile_blocks if field(b, "buildEnabled") == "true"]
flashable = [b for b in profile_blocks if field(b, "programmingEnabled") == "true"]
assert [field(b, "targetId") for b in buildable] == ['"CH32V003F4P6"', '"CH32V203K8T6"'], (
    "Only CH32V003F4P6 and the validated CH32V203K8T6 may use inline production build profiles."
)
build_only_targets = re.findall(r'v003VariantTarget\("(CH32V003[A-Z0-9]+)"\)', target_section)
build_only_targets += re.findall(r'vm00xTarget\("(CH32[A-Z0-9]+)"', target_section)
assert len(build_only_targets) == 31, "The 3 V003 variants and 28 VM00X targets must be registered as build-only."
assert len(buildable) + len(build_only_targets) == 33, "All 33 catalogued targets must have build paths."
assert [field(b, "targetId") for b in flashable] == ['"CH32V003F4P6"', '"CH32V203K8T6"'], (
    "Only the explicitly validated CH32V003F4P6 and CH32V203K8T6 WCH-LinkE profiles may expose flashing."
)
assert [field(b, "programmerBackendId") for b in flashable] == ['"WCH_LINK_E_CH32V003"', '"WCH_LINK_E_CH32V20X"'], (
    "The V003 programmer backend must be explicit and target-specific."
)
v003_variant_helper = environments.split("private fun v003VariantTarget(", 1)[1].split("private fun vm00xTarget", 1)[0]
assert "buildEnabled = true" in v003_variant_helper and "programmingEnabled = false" in v003_variant_helper
assert "programmerBackendId = null" in v003_variant_helper
for v003_variant in ("CH32V003A4M6", "CH32V003F4U6", "CH32V003J4M6"):
    assert f'v003VariantTarget("{v003_variant}")' in target_section, (
        f"Missing selectable CH32V003 part variant: {v003_variant}"
    )
vm00x_helper = environments.split("private fun vm00xTarget(", 1)[1].split("private val targets", 1)[0]
assert 'vm00xTarget("CH32V004F6P1", 32, 6, "CH32V004")' in target_section, (
    "CH32V004F6P1 must have a registered resource environment."
)
assert "buildEnabled = true" in vm00x_helper and "programmingEnabled = false" in vm00x_helper, (
    "VM00X profiles must be build-enabled after the full matrix probe, but remain programmer-disabled."
)
assert "programmerBackendId = null" in vm00x_helper, "VM00X profiles must not inherit the V003 flash backend."
assert 'compilerDefines = listOf(deviceDefine)' in vm00x_helper and (
    'vm00xTarget("CH32V004F6P1", 32, 6, "CH32V004")' in target_section
), "Each VM00X target must receive its explicit WCH device macro."
for vm00x_target in (
    "CH32V002A4M6", "CH32V002D4U6", "CH32V002F4P6", "CH32V002F4U6", "CH32V002J4M6",
    "CH32V004F6P1", "CH32V004F6U1",
    "CH32V005D6U6", "CH32V005E6R6", "CH32V005F6P6", "CH32V005F6U6",
    "CH32V006D8U7", "CH32V006E8R6", "CH32V006E8R7", "CH32V006F4U6",
    "CH32V006F8P7", "CH32V006F8U6", "CH32V006F8U7", "CH32V006K8U6", "CH32V006K8U7",
    "CH32V007E8R6", "CH32V007E8R7", "CH32V007K8U6", "CH32V007K8U7",
    "CH32M007E8R6", "CH32M007E8U7", "CH32M007G8R6", "CH32M007K8U7"
):
    assert f'vm00xTarget("{vm00x_target}"' in target_section, (
        f"Missing selectable VM00X environment: {vm00x_target}"
    )
for block in buildable:
    for required in ("architecture", "elfMachine", "march", "mabi", "compilerDefines", "deviceHeader", "flashBytes", "ramBytes", "flashBase", "sdkRoot", "startupSource", "linkerScript", "runtimeMultilib", "runtimeLibraries", "programmerBackendId"):
        assert field(block, required) is not None, f"Buildable profile missing {required}."

assert 'march = "rv32ec_zicsr"' in environments and 'mabi = "ilp32e"' in environments, (
    "The CH32V003 environment must retain the exact RV32EC/ILP32E flags."
)
assert "compilerBaseArgs(environment.target)" in runner and "environment.target.elfMachine" in runner, (
    "The selected MCU environment must supply the compiler target and ABI flags."
)
assert "target?.compilerDefines" in runner, "Target-specific WCH device-selection defines must reach Clang."
assert "ensureToolchainAssets(environment)" in runner and "fun prepareTargetEnvironment(targetId: String)" in runner, (
    "Selecting/building an MCU must prepare its declared resources."
)
assert '"format=5\\n"' in runner, "Build manifest v5 is required."
for digest_key in ("project_sha256", "libraries_sha256", "build_config_sha256",
                   "backend_recipe_sha256", "sdk_sha256", "runtime_sha256", "resource_sha256",
                   "compiler_sha256", "tools_sha256"):
    assert f'"{digest_key}=' in runner, f"Build manifest is missing {digest_key}."
    assert f'"{digest_key}" to' in runner, f"Build verification does not compare {digest_key}."
assert "firstBuildManifestMismatch(" in runner and "\n                fields," in runner, "Firmware freshness checks must use the tested manifest comparator."
assert 'atomicWrite(manifest, manifestContents)' in runner, "Build manifest must be written atomically."
assert '"studio_fingerprint=$currentStudioFingerprint\\n" +' in runner, "Manifest must bind the exact validated Studio fingerprint."
assert '"studio_fingerprint" to studioFingerprint()' in runner, "App updates must invalidate stale firmware."
assert "projectDigestAtStart = digestTree(listOf(projectRoot))" in runner
assert "libraryDigestAtStart = digestTree(safeLibraries)" in runner
assert "sdkDigestAtStart = digestTree(listOf(sdkRoot))" in runner
assert "resourceDigestAtStart = digestTree(listOf(resourceRoot))" in runner
assert "buildInputsChanged(inputFingerprintAtStart, currentInputFingerprint)" in runner
assert "BUILD INVALIDATED:" in runner, "Build inputs must not change while compilation is running."
assert "BUILD CANCELLED before manifest creation." in runner
assert "BUILD CANCELLED before build finalization." in runner
assert "prepareBuild()" in runner and "fun cancelBuild()" in runner, "Cancelable build lifecycle is missing."
assert "BUILD CANCELLED" in runner, "Build cancellation must be reported explicitly."
assert "projectDigestAtStart" in runner and "libraryDigestAtStart" in runner
assert "studioFingerprintAtStart = studioFingerprint()" in runner
assert "resource_sha256" in runner, "Clang resource headers must be part of firmware freshness verification."
assert "hasCompleteToolchainData" in runner, "Incomplete toolchain installs must be detected and recovered safely."
assert "hasRequiredMcuTargetResources(sdk, target)" in runner and "File(sdkRoot, it).isDirectory" in runner, "MCU SDK include roots must be validated as directories, not regular files."
assert "ch32v203IncludeRootsAreValidatedAsDirectoriesNotFiles" in read("app/src/test/java/com/ch32studio/McuResourceInstallerTest.kt"), "CH32V203 include-root validation must have a regression test."
assert "buildInputsChanged(inputFingerprintAtStart, currentInputFingerprint)" in runner
assert "class BuildCancellationToken" in read("app/src/main/java/in/ch32studio/BuildCancellationToken.kt")
assert "cancellation.requestCancellation()" in runner and "cancellation.reset()" in runner
assert "everyBuildInputMutationInvalidatesTheSnapshot" in read("app/src/test/java/com/ch32studio/BuildInputFingerprintTest.kt")
assert "cancellationStopsAnActiveBuildUntilTheNextBuildResetsTheToken" in read("app/src/test/java/com/ch32studio/BuildCancellationTokenTest.kt")
assert "generateTargetLinkerScript(template.readText(), environment.target)" in runner
assert "LENGTH = ${flashKiB}K" in linker_generation and "LENGTH = ${ramKiB}K" in linker_generation
assert "compilerDefines.singleOrNull()" in linker_generation
assert "generatesMemoryAndDeviceSpecificScriptsForEveryTemplateBasedTarget" in read("app/src/test/java/com/ch32studio/TargetLinkerScriptTest.kt")

assert "0x00300500L" in programmer and "fun isV003F4P6" in programmer, (
    "CH32V003F4P6 identity must retain its exact chip-ID mask."
)
assert "isCh32V203K8T6ChipId(chipId)" in programmer and "0xFFFFFF0FL" in programmer and "0x20320500L" in programmer, (
    "CH32V203K8T6 identity must match the documented 0x203205x0 silicon-ID pattern."
)
assert "acceptsOnlyTheDocumentedCh32V203K8T6SiliconIdPattern" in read("app/src/test/java/com/ch32studio/WchLinkEProgrammerTest.kt"), (
    "CH32V203K8T6 silicon-ID matching must reject other V203 part variants in a regression test."
)
v203 = next((b for b in profile_blocks if field(b, "targetId") == '"CH32V203K8T6"'), None)
assert v203 is not None and field(v203, "buildEnabled") == "true" and field(v203, "programmingEnabled") == "true", (
    "CH32V203K8T6 must have its validated RV32IMAC build and WCH-LinkE flash paths enabled."
)
assert field(v203, "programmerBackendId") == '"WCH_LINK_E_CH32V20X"', (
    "CH32V203K8T6 must declare its separate WCH-LinkE RVSWD backend."
)
v20x_loader = re.search(r'V20X_FLASH_LOADER_HEX\s*=\s*\n\s*"([0-9a-f]+)"', programmer)
assert v20x_loader is not None and len(v20x_loader.group(1)) == 892, (
    "The CH32V20X WCH-Link flash loader must remain the complete 446-byte payload."
)
assert "readProtect" in programmer, (
    "Programmer protection preflight is missing."
)
assert "writeProtect" in programmer, "Programmer write-protection preflight is missing."
assert "McuTargetProfiles.CH32V203K8T6 -> 64 * 1024" in programmer, (
    "CH32V203 flash size must be capped at its 64 KiB physical capacity."
)
assert "val isV20X = targetId == McuTargetProfiles.CH32V203K8T6" in programmer
assert "V20X_DATA_PACKET_SIZE = 256" in programmer and "V20X_WRITE_PACK_SIZE = 4096" in programmer
assert "verifiedBytes.contentEquals(firmware)" in programmer, "CH32V203 programming must verify the complete flash readback."
assert "fun isAvailableInThisBuild" in environments and "BuildConfig.CH32V003_ONLY" in environments, (
    "The dedicated V003 APK must continue filtering out the CH32V203 profile."
)
assert "programmerSupported != true" in main, "UI flash action must fail closed for unvalidated targets."
assert "profile.programmerSupported" in main, "Flash path must check the selected MCU programmer profile."
assert "permissionActionPrefix" in usb_repo and "device.deviceId" in usb_repo
assert "UsbManager.ACTION_USB_DEVICE_DETACHED" in usb_repo
assert serial.count("@Synchronized") >= 5, "CDC read/write/line coding/close must serialize USB transfers."
assert "registerDetachListener" in main, "CDC session must observe physical USB detach."
assert "saveStatus" in main and "LaunchedEffect(projectName, activeFilePath, source, sourceLoadValid" in main
assert "sourceLoadValid && !building && !flashing" in main
assert "readTextLimited(it)" in main, "Source document import must be memory bounded."
assert "LaunchedEffect(projectName)" in main and "withContext(Dispatchers.IO)" in main
assert "firmwareReady = runCatching" not in main, "Project hash verification must not run synchronously during composition."
assert "sourceLoadValid" in main and "readMainSource" in main
assert "initialProject = remember { runCatching { store.ensureDefaultProject() } }" in main
assert "getOrDefault(McuTargetProfiles.DEFAULT_ID)" in main, "Startup must tolerate a missing default project without crashing the editor composition."
assert "reset/run command failed" not in programmer.lower(), "Reset failure must not be reported as full flash success."

assert "ProjectBuildConfig" in workspace and "libraryVersions" in workspace
assert "fun readMainSource(project: String): Result<String>" in workspace
assert '?: error("Could not create the default project.' in workspace, "Default project creation must not return a nonexistent project name."
assert "staticArchives" in workspace and "linkerFlags" in workspace
assert "seenPaths.add(normalized)" in workspace, "Project ZIP duplicate paths must be rejected."
manifest = read("app/src/main/AndroidManifest.xml")
backup_rules = read("app/src/main/res/xml/backup_rules.xml")
data_extraction_rules = read("app/src/main/res/xml/data_extraction_rules.xml")
assert 'android:allowBackup="true"' in manifest
assert '@xml/backup_rules' in manifest and '@xml/data_extraction_rules' in manifest
for rules in (backup_rules, data_extraction_rules):
    assert 'path="toolchain/"' in rules and 'path="build/"' in rules
    assert 'path="projects/"' not in rules and 'path="libraries/"' not in rules

project_path_tests = read("app/src/test/java/com/ch32studio/ProjectArchivePathTest.kt")
assert "normalizeProjectArchiveEntryPath" in project_path_tests
assert "rejectsAbsoluteAndTraversalPaths" in project_path_tests
assert "permitsProjectMetadataFileButNotDirectory" in project_path_tests
bounded_archive = read("app/src/main/java/in/ch32studio/BoundedInputStream.kt")
assert "bytesRead >= maxBytes" in bounded_archive and "Input exceeds" in bounded_archive
assert "BoundedInputStream(input, MAX_PROJECT_IMPORT_ARCHIVE_BYTES)" in workspace
assert "BoundedInputStream(input, MAX_PACKAGE_ARCHIVE_BYTES)" in libraries
bounded_archive_tests = read("app/src/test/java/com/ch32studio/BoundedInputStreamTest.kt")
assert "rejectsFirstByteBeyondLimitForBulkReads" in bounded_archive_tests
assert "skipCannotBypassTheLimit" in bounded_archive_tests
assert "MAX_PROJECT_IMPORT_FILE_BYTES = 16 * 1024 * 1024" in workspace
assert "contents.toByteArray(Charsets.UTF_8).size.toLong() <= MAX_TEXT_FILE_BYTES" in workspace
assert "Project exceeds the 64 MiB portable archive limit" in workspace
assert "validateUserEntryPath(relativePath)" in workspace
assert "validateUserEntryPath(newRelativePath)" in workspace
assert '".ch32-tmp-${target.name}-' in workspace
assert "isInternalWorkspacePath(relative)" in workspace
assert 'segments.none { it.startsWith(".import-staging-")' in workspace
assert "Static archive paths must use forward slashes only" in workspace and runner
assert "projectsPinningLibrary" in workspace, "Project version pins must be discoverable before uninstall."
assert "installedLibraries().groupBy { it.id }" in libraries, "Only one package version should be resolved per library ID."
assert "pinnedVersions" in libraries, "Exact per-project library pins must be honoured."
assert "dependents.isEmpty()" in libraries, "Libraries with installed dependents must not be uninstalled."
assert "seenPaths.add(relativePath)" in libraries, "Duplicate library ZIP file/directory paths must be rejected."
assert "MAX_PACKAGE_ARCHIVE_ENTRIES = 1024" in libraries, "Library ZIP directory entries must be bounded."
assert "totalEntryCount <= MAX_PACKAGE_ARCHIVE_ENTRIES" in libraries, "Library ZIP total entry limit must be enforced."
assert "!normalized.contains('\\\\')" in libraries and "!normalized.contains('\\u0000')" in libraries, "Library ZIP paths must reject backslashes and NUL."
assert "SHA_PATTERN.matches(file.sha256)" in libraries, "Package SHA-256 verification must remain enabled."
assert "HttpsURLConnection" in libraries, "Online package downloads must remain HTTPS-only."
assert "MAX_REDIRECTS = 5" in libraries
assert 'current.protocol.equals("https", true)' in libraries
assert "instanceFollowRedirects = false" in libraries
assert 'it.isDirectory && !it.name.startsWith(".")' in libraries
assert "val restored = !hadPrevious || backup.renameTo(destination)" in libraries
assert "resolveLibraryInstallOrder" in libraries, "Transitive library dependency ordering must be explicit."
assert "resolveLibraryDownloadRedirect" in libraries and "userInfo == null" in libraries, "Library redirects must reject credentialed URLs."
assert "verifyLibraryFileDigest" in libraries, "Installed library content must be checked against SHA-256."
assert "firstBuildManifestMismatch" in read("app/src/test/java/com/ch32studio/BuildManifestFreshnessTest.kt")
assert "resolveLibraryInstallOrder" in read("app/src/test/java/com/ch32studio/LibraryDependencyResolutionTest.kt")
assert "resolveLibraryDownloadRedirect" in read("app/src/test/java/com/ch32studio/LibraryDownloadSecurityTest.kt")
assert "selectCompatibleLibraryVersion" in libraries, "Target-compatible library resolution must be explicit."
assert ".filter { supportsTarget(it, targetId) }" in libraries and ".maxWithOrNull" in libraries, (
    "Incompatible library versions must be filtered before selecting the highest version."
)
assert "ONLINE_INDEX_URL" in libraries and "audit/deep-completion/library-registry/index.json" in libraries, (
    "Online catalogue URL must point to the active registry."
)
archive_path_tests = read("app/src/test/java/com/ch32studio/LibraryArchivePathTest.kt")
assert "normalizeLibraryArchiveEntryPath" in archive_path_tests
assert "rejectsParentTraversal" in archive_path_tests and "rejectsNulPath" in archive_path_tests
library_screen = read("app/src/main/java/in/ch32studio/LibraryManagerScreen.kt")
assert "Installed version(s):" in library_screen
assert "Install offline v" in library_screen and "Install online v" in library_screen
assert "versions installed" in library_screen
assert "AssistChip(onClick = {})" not in library_screen

android_workflow = read(".github/workflows/android-build.yml")
assert "audit/deep-completion" in android_workflow, "Android build workflow must run for the audit branch."
android_pr = android_workflow.split("pull_request:", 1)[1].split("concurrency:", 1)[0]
assert "audit/deep-completion" in android_pr and "feature/universal-mcu-environments" in android_pr, (
    "Android build checks must run for the final stacked PR base and head branches."
)
assert ":app:assembleRelease" in android_workflow, "Android release variant must be compiled in CI."
assert "app-release-unsigned.apk" in android_workflow, "Release APK output must be checked explicitly."

toolchain_workflow = read(".github/workflows/android-toolchain-build.yml")
assert "pull_request:" in toolchain_workflow and "feature/global-libraries-mcu-ui" in toolchain_workflow, (
    "Compiler-enabled APK workflow must validate pull requests targeting the integration branch."
)
toolchain_pr = toolchain_workflow.split("pull_request:", 1)[1].split("workflow_dispatch:", 1)[0]
assert "audit/deep-completion" in toolchain_pr and "feature/universal-mcu-environments" in toolchain_pr, (
    "Compiler-enabled APK checks must run for the final stacked PR base and head branches."
)
assert "tools/test-ch32v004-target.sh" in toolchain_pr, "VM00X matrix script changes must trigger compiler validation."
assert "workflow_dispatch:" in toolchain_workflow, (
    "Compiler-enabled APK workflow must remain manually dispatchable."
)
assert "detect-toolchain-changes:" in toolchain_workflow
assert "Confirm compiler-affecting workflow trigger" in toolchain_workflow and 'echo "run=true"' in toolchain_workflow
assert "needs: detect-toolchain-changes" in toolchain_workflow
assert "cancel-in-progress: false" in toolchain_workflow
assert ":app:assembleRelease" in toolchain_workflow
assert "app-release-unsigned.apk" in toolchain_workflow

print("PASS: CH32 Studio safety and build-integrity source invariants.")
print("PASS: 32 validated CH32 targets remain build-enabled; CH32V203K8T6 is separately gated.")
print("NOTE: these are static guardrails, not a substitute for Kotlin tests or physical hardware validation.")
