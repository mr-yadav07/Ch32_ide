package com.ch32studio

import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_EDITOR_SOURCE_BYTES = 2 * 1024 * 1024

private fun readTextLimited(input: InputStream, maxBytes: Int = MAX_EDITOR_SOURCE_BYTES): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= maxBytes) { "Selected source exceeds the 2 MiB editor limit." }
        output.write(buffer, 0, count)
    }
    return String(output.toByteArray(), Charsets.UTF_8)
}

private fun extractBuildErrors(output: String): String {
    val errorPattern = Regex(
        """(?i)(\berror\s*:|\bfatal error\s*:|\bundefined reference\b|\bundefined symbol\b|\bbuild failed\b|\blink failed\b|\berror generated\b|\berrors generated\b|\bno such file or directory\b|\bpermission denied\b|\bmultiple definition\b|\bregion .+ overflowed\b|\blink command failed\b)"""
    )
    val matching = output.lineSequence()
        .map { it.trimEnd() }
        .filter { it.isNotBlank() && errorPattern.containsMatchIn(it) }
        .distinct()
        .toList()
    if (matching.isEmpty()) return ""
    return buildString {
        append("CH32 STUDIO BUILD ERRORS (")
        append(matching.size)
        append(")\n")
        append(matching.joinToString("\n"))
    }
}

private data class BuildArtifact(val name: String, val sizeBytes: Long)

private data class ImportedProjectState(
    val name: String,
    val projects: List<String>,
    val entries: List<ProjectEntry>,
    val mainSource: Result<String>
)

private data class StartupSnapshot(
    val toolchainStatus: String,
    val devices: List<UsbProbeRepository.DeviceInfo>,
    val offline: List<LibraryPackage>,
    val online: List<LibraryPackage>,
    val installed: List<LibraryPackage>
)

private enum class StudioTab { DASHBOARD, EDITOR, HARDWARE, MORE, LIBRARIES, TOOLS, SETTINGS }
private enum class StudioThemeMode { SYSTEM, LIGHT, DARK }

// Visual navigation order follows the bottom bar, then the secondary More pages.
// This keeps enter/exit slide directions correct even when enum declaration order differs.
private fun studioTabOrder(tab: StudioTab): Int = when (tab) {
    StudioTab.DASHBOARD -> 0
    StudioTab.HARDWARE -> 1
    StudioTab.EDITOR -> 2
    StudioTab.MORE -> 3
    StudioTab.LIBRARIES -> 4
    StudioTab.TOOLS -> 5
    StudioTab.SETTINGS -> 6
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CH32StudioApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CH32StudioApp() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val store = remember { ProjectWorkspace(context) }
    val libraryManager = remember { LibraryManager(context) }
    val usb = remember { UsbProbeRepository(context) }
    val toolchain = remember { ToolchainRunner(context) }
    val programmer = remember { WchLinkEProgrammer(usb) }
    val serialTransport = remember { WchLinkSerialTransport(usb) }
    val themePreferences = remember { context.getSharedPreferences("ch32_studio_ui", android.content.Context.MODE_PRIVATE) }
    var themeMode by remember { mutableStateOf(runCatching { StudioThemeMode.valueOf(themePreferences.getString("theme_mode", "SYSTEM") ?: "SYSTEM") }.getOrDefault(StudioThemeMode.SYSTEM)) }
    var themeMenuExpanded by remember { mutableStateOf(false) }

    DisposableEffect(toolchain) {
        onDispose {
            // Do not leave a native compiler process running after the activity
            // that owns this workspace is destroyed or recreated.
            toolchain.cancelBuild()
        }
    }

    var serialSession by remember { mutableStateOf<WchLinkSerialTransport.Session?>(null) }
    var serialDeviceId by remember { mutableStateOf<Int?>(null) }
    var serialConnecting by remember { mutableStateOf(false) }
    var serialStatus by remember { mutableStateOf("Disconnected") }
    var serialBaudRate by remember { mutableStateOf(115200) }
    var serialLineEnding by remember { mutableStateOf("CRLF") }
    var serialCommand by remember { mutableStateOf("") }
    var serialLog by remember { mutableStateOf("") }

    var tab by remember { mutableStateOf(StudioTab.DASHBOARD) }
    val initialProject = remember { runCatching { store.ensureDefaultProject() } }
    var projectName by rememberSaveable { mutableStateOf(initialProject.getOrDefault("CH32V003_Project")) }
    var activeFilePath by rememberSaveable { mutableStateOf("main.c") }
    var selectedEntryPath by rememberSaveable { mutableStateOf("main.c") }
    var projectNames by remember { mutableStateOf(runCatching { store.listProjects() }.getOrDefault(emptyList())) }
    val initialActiveSource = remember(projectName, activeFilePath) {
        if (initialProject.isSuccess) runCatching { store.readFile(projectName, activeFilePath) }
        else Result.failure(initialProject.exceptionOrNull() ?: IllegalStateException("Project workspace is unavailable."))
    }
    val selectedTargetId = runCatching { store.targetId(projectName) }.getOrDefault(McuTargetProfiles.DEFAULT_ID)
    var sourceLoadValid by remember { mutableStateOf(initialActiveSource.isSuccess) }
    var projectMenu by remember { mutableStateOf(false) }
    var newProjectDialog by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var newProjectTarget by remember { mutableStateOf(McuTargetProfiles.DEFAULT_ID) }
    var newProjectTargetMenuExpanded by remember { mutableStateOf(false) }
    var buildSettingsDialog by remember { mutableStateOf(false) }
    var buildSettingsPinsText by remember { mutableStateOf("") }
    var buildSettingsArchivesText by remember { mutableStateOf("") }
    var buildSettingsFlagsText by remember { mutableStateOf("") }
    var saveStatus by remember {
        mutableStateOf(
            if (initialActiveSource.isSuccess) "Saved"
            else initialActiveSource.exceptionOrNull()?.let { "Source unavailable: ${it.message}" }
                ?: "Source unavailable; autosave disabled"
        )
    }
    val autosaveLock = remember { Any() }

    fun persistEditorFile(project: String, path: String, contents: String): Boolean =
        synchronized(autosaveLock) { store.writeFile(project, path, contents) }
    var projectEntries by remember {
        mutableStateOf(runCatching { store.listEntries(projectName) }.getOrDefault(emptyList()))
    }
    var source by remember { mutableStateOf(initialActiveSource.getOrDefault("")) }
    var createFileDialog by remember { mutableStateOf(false) }
    var createFolderDialog by remember { mutableStateOf(false) }
    var renameFileDialog by remember { mutableStateOf(false) }
    var deleteFileDialog by remember { mutableStateOf(false) }
    var newEntryPath by remember { mutableStateOf("") }
    var offlineCatalog by remember { mutableStateOf(emptyList<LibraryPackage>()) }
    var onlineCatalog by remember { mutableStateOf(emptyList<LibraryPackage>()) }
    var installedLibraries by remember { mutableStateOf(emptyList<LibraryPackage>()) }
    var libraryBusy by remember { mutableStateOf(false) }
    var startupLoading by remember { mutableStateOf(true) }
    var libraryStatus by remember { mutableStateOf("Offline packages are ready. Refresh the online catalogue to discover more.") }
    var output by remember {
        mutableStateOf(
            initialProject.exceptionOrNull()?.let { "Project initialization failed: ${it.message}" }
                ?: "CH32 Studio ready. Create or open a project to start."
        )
    }
    var outputStatus by remember { mutableStateOf(if (initialProject.isSuccess) "READY" else "ERROR") }
    // Keep unexpected failures in fire-and-forget UI jobs from terminating the app.
    // Individual workflows still own their user-facing recovery and busy-state cleanup.
    val scope = rememberCoroutineScope {
        kotlinx.coroutines.CoroutineExceptionHandler { _, error ->
            android.util.Log.e("CH32 Studio", "Unhandled background operation failure", error)
            output = (output + "\n\nBackground operation failed: ${error.message ?: error.javaClass.simpleName}").takeLast(500000)
            outputStatus = "ERROR"
        }
    }
    var devices by remember { mutableStateOf(emptyList<UsbProbeRepository.DeviceInfo>()) }
    var toolchainStatus by remember { mutableStateOf("Checking Android compiler and CH32 SDK…") }
    var probeRunning by remember { mutableStateOf(false) }
    var identifyingTarget by remember { mutableStateOf(false) }
    var identifiedTarget by remember { mutableStateOf<WchLinkEProgrammer.TargetIdentity?>(null) }
    var identifiedDevice by remember { mutableStateOf<android.hardware.usb.UsbDevice?>(null) }
    var flashConfirmation by remember { mutableStateOf(false) }
    var debugSnapshot by remember { mutableStateOf<WchLinkEProgrammer.DebugSnapshot?>(null) }
    var debugStatus by remember { mutableStateOf("Debugger disconnected") }
    var debugBusy by remember { mutableStateOf(false) }
    var debugMemoryAddress by remember { mutableStateOf("0x08000000") }
    var flashing by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(false) }
    var firmwareReady by remember { mutableStateOf(false) }
    var lastBuiltProject by remember { mutableStateOf<String?>(null) }
    var buildArtifacts by remember { mutableStateOf(emptyList<BuildArtifact>()) }
    val buildErrorOutput = remember(output) { extractBuildErrors(output) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val latestProjectName by rememberUpdatedState(projectName)
    val latestActiveFilePath by rememberUpdatedState(activeFilePath)
    val latestSource by rememberUpdatedState(source)
    val latestSourceLoadValid by rememberUpdatedState(sourceLoadValid)
    val latestBuilding by rememberUpdatedState(building)
    val latestFlashing by rememberUpdatedState(flashing)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP &&
                latestSourceLoadValid && !latestBuilding && !latestFlashing
            ) {
                val project = latestProjectName
                val path = latestActiveFilePath
                val contents = latestSource
                lifecycleOwner.lifecycleScope.launch {
                    withContext(NonCancellable + Dispatchers.IO) {
                        runCatching { persistEditorFile(project, path, contents) }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Toolchain checks hash the compiler/SDK bundle; avoid filesystem and USB
    // scans in composition so startup does not block the Android UI thread.
    LaunchedEffect(Unit) {
        try {
            val startup = withContext(Dispatchers.IO) {
                StartupSnapshot(
                    toolchainStatus = runCatching { toolchain.checkInstalled().output }
                        .getOrElse { "Compiler check failed: ${it.message}" },
                    devices = runCatching { usb.devices() }.getOrDefault(emptyList()),
                    offline = runCatching { libraryManager.offlineCatalog() }.getOrDefault(emptyList()),
                    online = runCatching { libraryManager.cachedOnlineCatalog() }.getOrDefault(emptyList()),
                    installed = runCatching { libraryManager.installedLibraries() }.getOrDefault(emptyList())
                )
            }
            toolchainStatus = startup.toolchainStatus
            devices = startup.devices
            offlineCatalog = startup.offline
            onlineCatalog = startup.online
            installedLibraries = startup.installed
            if (startup.toolchainStatus.startsWith("Compiler check failed:")) {
                output = (output + "\n\n" + startup.toolchainStatus).takeLast(500000)
                outputStatus = "ERROR"
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            toolchainStatus = "Startup check failed: ${error.message}"
            output = (output + "\n\n" + toolchainStatus).takeLast(500000)
            outputStatus = "ERROR"
        } finally {
            startupLoading = false
        }
    }

    // Hashing a project tree or installed libraries can be expensive on phones.
    // Do firmware freshness verification off the main thread and only publish
    // its result if the same project is still selected and no build/flash took over.
    LaunchedEffect(projectName) {
        val snapshot = projectName
        val checked = withContext(Dispatchers.IO) {
            runCatching {
                val config = store.buildConfiguration(snapshot)
                val target = store.targetId(snapshot)
                val roots = libraryManager.installedRootsForTarget(target, config.libraryVersions)
                toolchain.verifyBuiltFirmware(
                    snapshot, store.projectDirectory(snapshot), roots, target, config
                ).success
            }.getOrDefault(false)
        }
        val artifacts = if (checked) withContext(Dispatchers.IO) {
            val folder = File(context.filesDir, "build/$snapshot")
            listOf("firmware.elf", "firmware.hex", "firmware.bin", "firmware.map")
                .mapNotNull { name -> File(folder, name).takeIf { it.isFile && it.length() > 0L }
                    ?.let { BuildArtifact(name, it.length()) } }
        } else emptyList()
        if (projectName == snapshot && !building && !flashing && lastBuiltProject != snapshot) {
            firmwareReady = checked
            lastBuiltProject = snapshot.takeIf { checked }
            buildArtifacts = artifacts
        }
    }

    // Persist editor changes automatically after a short idle window. Writes are
    // serialized so an older cancelled debounce cannot overwrite newer edits.
    LaunchedEffect(projectName, activeFilePath, source, sourceLoadValid, building, flashing, saving) {
        if (!sourceLoadValid || building || flashing || saving) return@LaunchedEffect
        val saveProject = projectName
        val savePath = activeFilePath
        val saveContents = source
        delay(650)
        if (projectName != saveProject || activeFilePath != savePath || source != saveContents || building || flashing || saving) {
            return@LaunchedEffect
        }
        val saved = withContext(Dispatchers.IO) {
            runCatching { persistEditorFile(saveProject, savePath, saveContents) }.getOrDefault(false)
        }
        val refreshedEntries = if (saved) withContext(Dispatchers.IO) {
            runCatching { store.listEntries(saveProject) }.getOrDefault(projectEntries)
        } else null
        if (projectName == saveProject && activeFilePath == savePath && source == saveContents) {
            saveStatus = if (saved) "Auto-saved" else "Save failed"
            if (refreshedEntries != null) projectEntries = refreshedEntries
        }
    }

    LaunchedEffect(serialSession) {
        val activeSession = serialSession ?: return@LaunchedEffect
        try {
            while (isActive && serialSession === activeSession) {
                val chunk = try {
                    withContext(Dispatchers.IO) { activeSession.readAvailable() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    serialStatus = "Disconnected: ${error.message ?: "USB read failed"}"
                    if (serialSession === activeSession) {
                        serialSession = null
                        serialDeviceId = null
                    }
                    return@LaunchedEffect
                }
                if (chunk.isNotEmpty()) {
                    val received = String(chunk, Charsets.UTF_8)
                    serialLog = (serialLog + received).takeLast(40000)
                }
                delay(8)
            }
        } finally {
            // USB control transfers and releaseInterface must never block the
            // Compose/UI thread. NonCancellable guarantees cleanup on disposal.
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                runCatching { activeSession.close() }
            }
        }
    }

    DisposableEffect(serialDeviceId) {
        val observedDeviceId = serialDeviceId
        val detachObserver = observedDeviceId?.let { deviceId ->
            usb.registerDetachListener(deviceId) {
                val detachedSession = serialSession
                serialSession = null
                serialDeviceId = null
                serialStatus = "USB device disconnected."
                serialLog = (serialLog + "\n[USB device disconnected]\n").takeLast(40000)
                if (identifiedDevice?.deviceId == deviceId) {
                    identifiedDevice = null
                    identifiedTarget = null
                }
                scope.launch {
                    detachedSession?.let { session ->
                        withContext(Dispatchers.IO) { runCatching { session.close() } }
                    }
                    devices = withContext(Dispatchers.IO) { usb.devices() }
                }
            }
        }
        onDispose { detachObserver?.close() }
    }

    fun report(message: String, status: String = "INFO") {
        output = (if (output.isBlank()) message else output + "\n\n" + message).takeLast(500000)
        outputStatus = status
    }

    fun startFlashWorkflow(device: android.hardware.usb.UsbDevice) {
        val projectSnapshot = projectName
        flashing = true
        flashConfirmation = false
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val targetId = store.targetId(projectSnapshot)
                    val identified = programmer.identify(device, targetId)
                    if (!identified.success || identified.target == null) {
                        return@withContext identified to null
                    }
                    val config = store.buildConfiguration(projectSnapshot)
                    val verification = toolchain.verifyBuiltFirmware(
                        projectSnapshot, store.projectDirectory(projectSnapshot),
                        libraryManager.installedRootsForTarget(targetId, config.libraryVersions),
                        targetId, config
                    )
                    if (!verification.success) {
                        return@withContext WchLinkEProgrammer.Outcome(false, verification.output) to identified.target
                    }
                    val bin = File(context.filesDir, "build/$projectSnapshot/firmware.bin")
                    val profile = requireNotNull(McuTargetProfiles.find(targetId))
                    require(profile.programmerSupported) { "No validated programmer profile is available for ${profile.displayName}." }
                    require(bin.isFile && bin.length() in 1..profile.flashBytes) {
                        "Verified firmware BIN is missing or exceeds the ${profile.flashBytes}-byte Flash limit."
                    }
                    programmer.flash(device, identified.target, bin.readBytes()) to identified.target
                }
                if (projectName == projectSnapshot && result.second != null) {
                    identifiedTarget = result.second
                    identifiedDevice = device
                }
                report(result.first.message, if (result.first.success) "PASS" else "ERROR")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                report("Automatic flash failed: ${error.message}", "ERROR")
            } finally {
                flashing = false
            }
        }
    }

    fun runDebuggerAction(device: android.hardware.usb.UsbDevice, action: String) {
        if (debugBusy || flashing || building) return
        debugBusy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    when (action) {
                        "halt", "connect", "refresh" -> programmer.debugInspect(device)
                        "resume" -> programmer.debugResume(device)
                        "step" -> programmer.debugStep(device)
                        "memory" -> {
                            val parsed = debugMemoryAddress.trim().removePrefix("0x").removePrefix("0X").toLong(16)
                            programmer.debugReadMemory(device, parsed)
                        }
                        else -> WchLinkEProgrammer.DebugOutcome(false, "Unknown debugger action.")
                    }
                }
                debugStatus = result.message
                if (result.success) debugSnapshot = result.snapshot
                report(result.message, if (result.success) "PASS" else "ERROR")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                debugStatus = "Debugger error: ${error.message}"
                report(debugStatus, "ERROR")
            } finally {
                debugBusy = false
            }
        }
    }



    DisposableEffect(programmer) {
        onDispose { programmer.disconnectDebugger() }
    }

    DisposableEffect(usb) {
        val observer = usb.registerUsbChangeListener { changedDevice, attached ->
            scope.launch {
                devices = withContext(Dispatchers.IO) { usb.devices() }
                if (!attached) {
                    withContext(Dispatchers.IO) { programmer.disconnectDebugger() }
                    debugSnapshot = null
                    debugStatus = "USB device disconnected"
                    if (changedDevice?.deviceId == identifiedDevice?.deviceId) {
                        identifiedDevice = null
                        identifiedTarget = null
                    }
                }
                if (attached && changedDevice?.vendorId == 0x1a86 && changedDevice.productId == 0x8010) {
                    debugStatus = "WCH-LinkE detected • ready for USB access"
                }
            }
        }
        onDispose { observer.close() }
    }



    // Build settings are isolated per project and included in the firmware manifest.
    fun openBuildSettings() {
        val config = runCatching { store.buildConfiguration(projectName) }.getOrDefault(ProjectBuildConfig())
        buildSettingsPinsText = config.libraryVersions.toSortedMap().entries.joinToString("\n") { "${it.key}=${it.value}" }
        buildSettingsArchivesText = config.staticArchives.joinToString("\n")
        buildSettingsFlagsText = config.linkerFlags.joinToString("\n")
        buildSettingsDialog = true
    }

    fun saveBuildSettings() {
        val projectSnapshot = projectName
        val config = try {
            val pinLines = buildSettingsPinsText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val pinPairs = pinLines.map { line ->
                val parts = line.split("=", limit = 2)
                require(parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                    "Library pins must use one id=version entry per line."
                }
                parts[0].trim() to parts[1].trim()
            }
            require(pinPairs.map { it.first }.distinct().size == pinPairs.size) { "A library ID is pinned more than once." }
            ProjectBuildConfig(
                libraryVersions = pinPairs.toMap(),
                staticArchives = buildSettingsArchivesText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList(),
                linkerFlags = buildSettingsFlagsText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            )
        } catch (error: Exception) {
            report("Build settings not saved: ${error.message}", "ERROR")
            return
        }
        val target = runCatching { store.targetId(projectSnapshot) }.getOrElse {
            report("Build settings not saved: ${it.message}", "ERROR")
            return
        }
        saving = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    libraryManager.installedRootsForTarget(target, config.libraryVersions)
                    store.setBuildConfiguration(projectSnapshot, config)
                }
                require(saved) { "Could not save project build settings." }
                if (projectName == projectSnapshot) {
                    firmwareReady = false
                    lastBuiltProject = null
                    buildArtifacts = emptyList()
                    buildSettingsDialog = false
                    report("Saved build settings for $projectSnapshot. Rebuild before flashing.", "PASS")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                report("Build settings not saved: ${error.message}", "ERROR")
            } finally {
                saving = false
            }
        }
    }


    fun appendBuildOutput(chunk: String) {
        if (chunk.isNotEmpty()) output = (output + chunk).takeLast(500000)
    }

    val importSourceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { readTextLimited(it) }
                            ?: error("Could not read the selected source file.")
                    }
                }
                imported.onSuccess { text ->
                    val importProject = projectName
                    val importPath = activeFilePath
                    source = text
                    sourceLoadValid = true
                    saveStatus = "Unsaved"
                    firmwareReady = false
                    lastBuiltProject = null
                    saving = true
                    val saved = try {
                        withContext(Dispatchers.IO) {
                            runCatching { persistEditorFile(importProject, importPath, text) }.getOrDefault(false)
                        }
                    } finally {
                        saving = false
                    }
                    if (projectName == importProject) {
                        saveStatus = if (saved) "Saved" else "Imported source not saved; retry Save"
                        projectEntries = withContext(Dispatchers.IO) {
                            runCatching { store.listEntries(importProject) }.getOrDefault(projectEntries)
                        }
                    }
                    report(
                        if (saved) "Imported source into project '$importProject/$importPath'."
                        else "Source is loaded in the editor but could not be saved. Use Save or Export to preserve it.",
                        if (saved) "PASS" else "ERROR"
                    )
                }.onFailure { error ->
                    report("Import failed: ${error.message}", "ERROR")
                }
            }
        }
    }

    val exportSourceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-c")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use {
                            it.write(source)
                        } ?: error("Could not open the destination file.")
                    }
                }
                result.onSuccess { report("Exported $activeFilePath successfully.", "PASS") }
                    .onFailure { report("Export failed: ${it.message}", "ERROR") }
            }
        }
    }

    val importProjectLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !saving && !building && !flashing) {
            val currentProject = projectName
            val currentPath = activeFilePath
            val currentSource = source
            val currentSourceValid = sourceLoadValid
            saving = true
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        val saved = !currentSourceValid || runCatching {
                            persistEditorFile(currentProject, currentPath, currentSource)
                        }.getOrDefault(false)
                        if (!saved) false to null else {
                            val imported = runCatching {
                                val input = context.contentResolver.openInputStream(uri)
                                    ?: error("Could not open the selected project ZIP.")
                                val name = input.use { store.importProject(it) }
                                    ?: error("Project ZIP failed validation or could not be committed.")
                                ImportedProjectState(
                                    name = name,
                                    projects = store.listProjects(),
                                    entries = store.listEntries(name),
                                    mainSource = store.readMainSource(name)
                                )
                            }.getOrNull()
                            true to imported
                        }
                    }
                    if (!result.first) {
                        report("Could not save the current file. Project import cancelled to protect your edits.", "ERROR")
                    } else {
                        val imported = result.second
                        if (imported == null) {
                            report("Project ZIP import failed. Check that it is a valid CH32 Studio project archive containing main.c.", "ERROR")
                        } else {
                            val importedName = imported.name
                            projectNames = imported.projects
                            projectName = importedName
                            activeFilePath = "main.c"
                            selectedEntryPath = "main.c"
                            projectEntries = imported.entries
                            val loadedSource = imported.mainSource
                            source = loadedSource.getOrDefault("")
                            sourceLoadValid = loadedSource.isSuccess
                            saveStatus = if (sourceLoadValid) "Saved" else "Imported project source is unavailable; autosave disabled"
                            firmwareReady = false
                            lastBuiltProject = null
                            report("Imported project '$importedName'.", "PASS")
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    report("Project ZIP import failed: ${error.message}", "ERROR")
                } finally {
                    saving = false
                }
            }
        }
    }

    val exportProjectLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null && !saving && !building && !flashing) {
            val exportingProject = projectName
            val exportingPath = activeFilePath
            val exportingSource = source
            val exportingSourceValid = sourceLoadValid
            saving = true
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        val saved = !exportingSourceValid || runCatching {
                            persistEditorFile(exportingProject, exportingPath, exportingSource)
                        }.getOrDefault(false)
                        if (!saved) false to null else {
                            val exported = runCatching {
                                val output = context.contentResolver.openOutputStream(uri)
                                    ?: error("Could not open the project ZIP destination.")
                                output.use { store.exportProject(exportingProject, it) }
                            }
                            true to exported
                        }
                    }
                    if (!result.first) {
                        report("Could not save $exportingProject/$exportingPath. Project export cancelled.", "ERROR")
                    } else {
                        requireNotNull(result.second).onSuccess {
                            report("Exported project '$exportingProject' as a ZIP archive.", "PASS")
                        }.onFailure {
                            report("Project ZIP export failed: ${it.message}", "ERROR")
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    report("Project ZIP export failed: ${error.message}", "ERROR")
                } finally {
                    saving = false
                }
            }
        }
    }

    val importLibraryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            libraryBusy = true
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val input = context.contentResolver.openInputStream(uri)
                                ?: error("Could not open the selected library ZIP.")
                            input.use { libraryManager.importZip(it) }
                        }.getOrElse { LibraryActionResult(false, "Offline import failed: ${it.message}") }
                    }
                    installedLibraries = withContext(Dispatchers.IO) { libraryManager.installedLibraries() }
                    libraryStatus = result.message
                    report(result.message, if (result.success) "PASS" else "ERROR")
                    if (result.success) {
                        firmwareReady = false
                        lastBuiltProject = null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    libraryStatus = "Offline import failed: ${error.message}"
                    report(libraryStatus, "ERROR")
                } finally {
                    libraryBusy = false
                }
            }
        }
    }

    val exportLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use {
                            it.write(output)
                        } ?: error("Could not open the destination file.")
                    }
                }
                result.onSuccess { report("Build log exported.", "PASS") }
                    .onFailure { report("Log export failed: ${it.message}", "ERROR") }
            }
        }
    }

    val exportHexLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val builtProject = lastBuiltProject
        if (uri != null && builtProject != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val input = File(context.filesDir, "build/$builtProject/firmware.hex")
                        require(input.isFile) { "HEX file is no longer available." }
                        context.contentResolver.openOutputStream(uri, "w")?.use { outputStream ->
                            input.inputStream().use { it.copyTo(outputStream) }
                        } ?: error("Could not open the destination file.")
                    }
                }
                result.onSuccess { report("Intel HEX exported.", "PASS") }
                    .onFailure { report("HEX export failed: ${it.message}", "ERROR") }
            }
        }
    }

    val exportBinLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val builtProject = lastBuiltProject
        if (uri != null && builtProject != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val input = File(context.filesDir, "build/$builtProject/firmware.bin")
                        require(input.isFile) { "BIN file is no longer available." }
                        context.contentResolver.openOutputStream(uri, "wt")?.use { outputStream ->
                            input.inputStream().use { it.copyTo(outputStream) }
                        } ?: error("Could not open the destination file.")
                    }
                }
                result.onSuccess { report("Raw BIN exported.", "PASS") }
                    .onFailure { report("BIN export failed: ${it.message}", "ERROR") }
            }
        }
    }

    val darkTheme = when (themeMode) {
        StudioThemeMode.SYSTEM -> isSystemInDarkTheme()
        StudioThemeMode.LIGHT -> false
        StudioThemeMode.DARK -> true
    }
    val studioColorScheme = if (darkTheme) darkColorScheme(
        primary = Color(0xFF55D6BE), secondary = Color(0xFF9AB5FF),
        background = Color(0xFF0A1117), surface = Color(0xFF121D25),
        surfaceVariant = Color(0xFF1C2B35), primaryContainer = Color(0xFF16463F),
        onBackground = Color(0xFFE7F1F5), onSurface = Color(0xFFE7F1F5)
    ) else lightColorScheme(
        primary = Color(0xFF007B6B), secondary = Color(0xFF465C99),
        background = Color(0xFFF2F6F7), surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFE6EEF0), primaryContainer = Color(0xFFD6F5EE),
        onBackground = Color(0xFF14252B), onSurface = Color(0xFF14252B)
    )
    val primaryTabs = remember { listOf(StudioTab.DASHBOARD, StudioTab.HARDWARE, StudioTab.EDITOR, StudioTab.MORE) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { primaryTabs.size })

    // Keep button navigation and swipe navigation on the same pager state.
    // HorizontalPager tracks the finger continuously, including partial-page drags.
    LaunchedEffect(tab) {
        val destination = when (tab) {
            StudioTab.LIBRARIES, StudioTab.TOOLS, StudioTab.SETTINGS -> primaryTabs.lastIndex
            else -> primaryTabs.indexOf(tab).coerceAtLeast(0)
        }
        if (pagerState.currentPage != destination) {
            pagerState.animateScrollToPage(
                page = destination,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f)
            )
        }
    }

    // Keep system Back predictable across the nested More destinations.
    // The pager remains the single source of truth for primary-page movement.
    BackHandler(enabled = tab != StudioTab.DASHBOARD) {
        tab = when (tab) {
            StudioTab.LIBRARIES, StudioTab.TOOLS, StudioTab.SETTINGS -> StudioTab.MORE
            StudioTab.MORE, StudioTab.EDITOR, StudioTab.HARDWARE -> StudioTab.DASHBOARD
            StudioTab.DASHBOARD -> StudioTab.DASHBOARD
        }
    }
    LaunchedEffect(pagerState.settledPage) {
        val settledTab = primaryTabs[pagerState.settledPage]
        val showingSecondaryMorePage = pagerState.settledPage == primaryTabs.lastIndex &&
            tab in listOf(StudioTab.LIBRARIES, StudioTab.TOOLS, StudioTab.SETTINGS)
        if (!showingSecondaryMorePage && tab != settledTab) tab = settledTab
    }

    var moreExpanded by rememberSaveable { mutableStateOf(false) }
    val pageTitle = when (tab) {
        StudioTab.DASHBOARD -> "Workspace"
        StudioTab.EDITOR -> "Code editor"
        StudioTab.HARDWARE -> "Hardware"
        StudioTab.MORE -> "More"
        StudioTab.LIBRARIES -> "Libraries"
        StudioTab.TOOLS -> "Tools & diagnostics"
        StudioTab.SETTINGS -> "Settings"
    }
    val latestOutputLine = output.lineSequence().map { it.trim() }
        .lastOrNull { it.isNotEmpty() }?.take(180) ?: "No build output yet."

    MaterialTheme(colorScheme = studioColorScheme) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {

                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("CH32 / STUDIO", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                            Text(pageTitle, style = MaterialTheme.typography.titleLarge)
                        }
                        Surface(
                            color = if (devices.isEmpty()) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(9.dp)
                        ) {
                            Text(if (devices.isEmpty()) "USB 0" else "USB " + devices.size,
                                Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.labelSmall)
                        }
                        Box {
                            IconButton(onClick = { themeMenuExpanded = true }) {
                                Icon(Icons.Default.Palette, contentDescription = "Appearance")
                            }
                            DropdownMenu(expanded = themeMenuExpanded, onDismissRequest = { themeMenuExpanded = false }) {
                                DropdownMenuItem(text = { Text("Follow system") },
                                    leadingIcon = { Icon(Icons.Default.BrightnessAuto, null) },
                                    onClick = { themeMode = StudioThemeMode.SYSTEM; themePreferences.edit().putString("theme_mode", "SYSTEM").apply(); themeMenuExpanded = false })
                                DropdownMenuItem(text = { Text("Light theme") },
                                    leadingIcon = { Icon(Icons.Default.LightMode, null) },
                                    onClick = { themeMode = StudioThemeMode.LIGHT; themePreferences.edit().putString("theme_mode", "LIGHT").apply(); themeMenuExpanded = false })
                                DropdownMenuItem(text = { Text("Dark theme") },
                                    leadingIcon = { Icon(Icons.Default.DarkMode, null) },
                                    onClick = { themeMode = StudioThemeMode.DARK; themePreferences.edit().putString("theme_mode", "DARK").apply(); themeMenuExpanded = false })
                            }
                        }
                    }
                }
                val padding = PaddingValues(0.dp)
                HorizontalPager(
                    state = pagerState,
                    key = { page -> primaryTabs[page] },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    userScrollEnabled = !building && !flashing,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pagerState,
                        snapAnimationSpec = spring(dampingRatio = 0.88f, stiffness = 420f)
                    )
                ) { page ->
                    val activeTab = if (page == primaryTabs.lastIndex &&
                        tab in listOf(StudioTab.LIBRARIES, StudioTab.TOOLS, StudioTab.SETTINGS)
                    ) tab else primaryTabs[page]
                    when (activeTab) {
                StudioTab.DASHBOARD -> DashboardScreen(
                    modifier = Modifier.padding(padding),
                    projectName = projectName,
                    targetId = selectedTargetId,
                    projectCount = projectNames.size,
                    connectedDevices = devices.size,
                    installedLibraries = installedLibraries.size,
                    toolchainStatus = toolchainStatus,
                    startupLoading = startupLoading,
                    outputStatus = outputStatus,
                    building = building,
                    firmwareReady = firmwareReady,
                    onOpenEditor = { tab = StudioTab.EDITOR },
                    onNewProject = { newProjectDialog = true },
                    onOpenHardware = { tab = StudioTab.HARDWARE },
                    onOpenLibraries = { tab = StudioTab.LIBRARIES },
                    onOpenTools = { tab = StudioTab.TOOLS }
                )
                StudioTab.EDITOR -> EditorScreen(
                    modifier = Modifier.padding(padding),
                    projectName = projectName,
                    targetId = selectedTargetId,
                    targetOptions = McuTargetProfiles.all,
                    onTargetChange = { targetId ->
                        val changed = store.setTarget(projectName, targetId)
                        if (changed) {
                            firmwareReady = false
                            lastBuiltProject = null
                            buildArtifacts = emptyList()
                            identifiedTarget = null
                            identifiedDevice = null
                            report("Project MCU changed to $targetId. Preparing its compiler/SDK resources...", "INFO")
                            val targetProjectSnapshot = projectName
                            scope.launch {
                                val prepared = withContext(Dispatchers.IO) {
                                    val install = toolchain.prepareTargetEnvironment(targetId)
                                    if (install.success && !McuTargetProfiles.isBuildSupported(targetId)) {
                                        toolchain.probeTargetEnvironment(targetId)
                                    } else install
                                }
                                if (projectName == targetProjectSnapshot) {
                                    val buildPending = !McuTargetProfiles.isBuildSupported(targetId)
                                    report(
                                        if (prepared.success && buildPending) "MCU resources installed and compile/link probe passed for $targetId. Production build/flash remain gated pending target validation."
                                        else if (prepared.success) "MCU environment ready: $targetId. Rebuild firmware before flashing."
                                        else "MCU environment preparation/probe failed: ${prepared.output}",
                                        if (prepared.success) "PASS" else "ERROR"
                                    )
                                }
                            }
                        } else {
                            report("MCU profile is unavailable or could not be saved.", "ERROR")
                        }
                    },
                    projectNames = projectNames,
                    projectMenuExpanded = projectMenu,
                    onProjectMenuChange = { projectMenu = it },
                    activeFilePath = activeFilePath,
                    selectedEntryPath = selectedEntryPath,
                    projectEntries = projectEntries,
                    onSelectEntry = { entry ->
                        if (entry.isDirectory) {
                            selectedEntryPath = entry.path
                        } else if (!saving && !building && !flashing) {
                            val currentProject = projectName
                            val currentPath = activeFilePath
                            val currentSource = source
                            val currentSourceValid = sourceLoadValid
                            saving = true
                            scope.launch {
                                try {
                                    val opened = withContext(Dispatchers.IO) {
                                        val saved = !currentSourceValid ||
                                            runCatching { persistEditorFile(currentProject, currentPath, currentSource) }.getOrDefault(false)
                                        if (!saved) null else store.readFile(currentProject, entry.path)
                                    }
                                    if (opened == null) {
                                        report("Could not save the current file before switching.", "ERROR")
                                    } else if (projectName == currentProject) {
                                        selectedEntryPath = entry.path
                                        activeFilePath = entry.path
                                        source = opened
                                        sourceLoadValid = true
                                        saveStatus = "Saved"
                                        report("Opened ${entry.path}.", "INFO")
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    report("Could not open ${entry.path}: ${error.message}", "ERROR")
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                    onNewFile = { newEntryPath = "new_file.c"; createFileDialog = true },
                    onNewFolder = { newEntryPath = "include"; createFolderDialog = true },
                    onRenameFile = { newEntryPath = selectedEntryPath; renameFileDialog = true },
                    onDeleteFile = { deleteFileDialog = true },
                    source = source,
                    sourceLoadValid = sourceLoadValid,
                    onSourceChange = {
                        source = it
                        saveStatus = "Unsaved"
                        firmwareReady = false
                        lastBuiltProject = null
                    },
                    saveStatus = saveStatus,
                    libraryBusy = libraryBusy || startupLoading,
                    output = output,
                    outputStatus = outputStatus,
                    errorOutput = buildErrorOutput,
                    buildArtifacts = buildArtifacts,
                    saving = saving,
                    building = building,
                    flashConfirmation = flashConfirmation,
                    firmwareReady = firmwareReady,
                    targetIdentified = McuTargetProfiles.find(selectedTargetId)?.programmerSupported == true && identifiedTarget != null,
                    flashing = flashing,
                    onSelectProject = { name ->
                        if (!saving && !building && !flashing && name != projectName) {
                            val currentProject = projectName
                            val currentPath = activeFilePath
                            val currentSource = source
                            val currentSourceValid = sourceLoadValid
                            saving = true
                            scope.launch {
                                try {
                                    val opened = withContext(Dispatchers.IO) {
                                        val saved = !currentSourceValid ||
                                            runCatching { persistEditorFile(currentProject, currentPath, currentSource) }.getOrDefault(false)
                                        if (!saved) null else store.listEntries(name) to store.readMainSource(name)
                                    }
                                    if (opened == null) {
                                        report("Could not save $currentProject/$currentPath. Project switch cancelled to protect your edits.", "ERROR")
                                    } else {
                                        projectName = name
                                        activeFilePath = "main.c"
                                        selectedEntryPath = "main.c"
                                        projectEntries = opened.first
                                        val loadedSource = opened.second
                                        source = loadedSource.getOrDefault("")
                                        sourceLoadValid = loadedSource.isSuccess
                                        saveStatus = if (sourceLoadValid) "Saved" else "Source unavailable; autosave disabled"
                                        firmwareReady = false
                                        lastBuiltProject = null
                                        projectMenu = false
                                        buildArtifacts = emptyList()
                                        report("Opened project '$name'.", "INFO")
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    report("Could not open project '$name': ${error.message}", "ERROR")
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                    onImportProject = {
                        if (!saving && !building && !flashing) {
                            val exportingProject = projectName
                            val exportingPath = activeFilePath
                            val exportingSource = source
                            val sourceValid = sourceLoadValid
                            saving = true
                            scope.launch {
                                val saved = try {
                                    withContext(Dispatchers.IO) {
                                        !sourceValid || runCatching {
                                            persistEditorFile(exportingProject, exportingPath, exportingSource)
                                        }.getOrDefault(false)
                                    }
                                } finally {
                                    saving = false
                                }
                                if (saved && projectName == exportingProject) {
                                    importProjectLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                                } else if (!saved) {
                                    report("Could not save the current file. Project import cancelled to protect your edits.", "ERROR")
                                }
                            }
                        }
                    },
                    onExportProject = {
                        if (!saving && !building && !flashing) {
                            val exportingProject = projectName
                            val exportingPath = activeFilePath
                            val exportingSource = source
                            val sourceValid = sourceLoadValid
                            saving = true
                            scope.launch {
                                val saved = try {
                                    withContext(Dispatchers.IO) {
                                        !sourceValid || runCatching {
                                            persistEditorFile(exportingProject, exportingPath, exportingSource)
                                        }.getOrDefault(false)
                                    }
                                } finally {
                                    saving = false
                                }
                                if (saved && projectName == exportingProject) {
                                    exportProjectLauncher.launch("$exportingProject.zip")
                                } else if (!saved) {
                                    report("Could not save $exportingProject/$exportingPath. Project export cancelled.", "ERROR")
                                }
                            }
                        }
                    },
                    onBuildSettings = { openBuildSettings() },
                    onCancelBuild = { toolchain.cancelBuild() },
                    onNewProject = {
                        newProjectName = "CH32_Project"
                        newProjectTarget = selectedTargetId.takeIf { McuTargetProfiles.isRegistered(it) }
                            ?: McuTargetProfiles.DEFAULT_ID
                        newProjectDialog = true
                    },
                    onImport = {
                        if (!saving && !building && !flashing) {
                            val importProject = projectName
                            val importPath = activeFilePath
                            val importContents = source
                            val sourceValid = sourceLoadValid
                            saving = true
                            scope.launch {
                                val saved = try {
                                    withContext(Dispatchers.IO) {
                                        !sourceValid || runCatching {
                                            persistEditorFile(importProject, importPath, importContents)
                                        }.getOrDefault(false)
                                    }
                                } finally {
                                    saving = false
                                }
                                if (saved && projectName == importProject && activeFilePath == importPath) {
                                    importSourceLauncher.launch(arrayOf("text/*", "application/octet-stream"))
                                } else if (!saved) {
                                    report("Could not save the current file before importing another source.", "ERROR")
                                }
                            }
                        }
                    },
                    onSave = {
                        saving = true
                        scope.launch {
                            val saveProject = projectName
                            val savePath = activeFilePath
                            val saveContents = source
                            try {
                                val saved = withContext(Dispatchers.IO) {
                                    runCatching { persistEditorFile(saveProject, savePath, saveContents) }
                                        .getOrDefault(false)
                                }
                                if (projectName == saveProject) {
                                    projectEntries = withContext(Dispatchers.IO) {
                                        runCatching { store.listEntries(saveProject) }.getOrDefault(projectEntries)
                                    }
                                    saveStatus = if (saved) "Saved" else "Save failed"
                                }
                                report(
                                    if (saved) "Saved $saveProject/$savePath."
                                    else "Could not save project source. Your editor contents remain available for retry/export.",
                                    if (saved) "PASS" else "ERROR"
                                )
                            } finally {
                                saving = false
                            }
                        }
                    },
                    onExport = { exportSourceLauncher.launch(activeFilePath.substringAfterLast('/')) },
                    onCopySource = { clipboard.setText(AnnotatedString(source)); report("Source copied to clipboard.", "PASS") },
                    onExportHex = { exportHexLauncher.launch("firmware.hex") },
                    onExportBin = { exportBinLauncher.launch("firmware.bin") },
                    onBuild = {
                        if (!sourceLoadValid) {
                            report("The active source file could not be loaded. Open a readable source file before building.", "ERROR")
                        } else if (libraryBusy) {
                            report("Wait for the library operation to finish before building.", "ERROR")
                        } else if (probeRunning) {
                            report("Wait for the native toolchain check to finish before building.", "ERROR")
                        } else {
                            val buildProject = projectName
                            val buildFile = activeFilePath
                            val buildSource = source
                            toolchain.prepareBuild()
                            building = true
                            firmwareReady = false
                            lastBuiltProject = null
                            buildArtifacts = emptyList()
                            output = "[CH32 Studio] Saving project and preparing build for $buildProject\n"
                            outputStatus = "PREPARING"

                            scope.launch {
                                val chunks = Channel<String>(Channel.UNLIMITED)
                                val outputCollector = launch {
                                    for (chunk in chunks) appendBuildOutput(chunk)
                                }
                                try {
                                    val saved = withContext(Dispatchers.IO) {
                                        persistEditorFile(buildProject, buildFile, buildSource)
                                    }
                                    if (!saved) {
                                        saveStatus = "Save failed"
                                        error("Could not save $buildProject/$buildFile before build. No compiler process was started.")
                                    }

                                    val buildSetup = withContext(Dispatchers.IO) {
                                        val workspace = store.projectDirectory(buildProject)
                                        val targetId = store.targetId(buildProject)
                                        val config = store.buildConfiguration(buildProject)
                                        val libraries = libraryManager.installedRootsForTarget(targetId, config.libraryVersions)
                                        Triple(workspace, targetId, config to libraries)
                                    }
                                    val buildWorkspace = buildSetup.first
                                    val buildTarget = buildSetup.second
                                    val buildConfig = buildSetup.third.first
                                    val buildLibraries = buildSetup.third.second

                                    saveStatus = "Saved"
                                    outputStatus = "BUILDING"
                                    chunks.trySend("[CH32 Studio] Build started for $buildProject\n")

                                    val result = withContext(Dispatchers.IO) {
                                        toolchain.buildProject(
                                            buildProject,
                                            buildWorkspace,
                                            buildLibraries,
                                            targetId = buildTarget,
                                            onOutput = { chunk -> chunks.trySend(chunk) },
                                            buildConfig = buildConfig
                                        )
                                    }
                                    val verified = if (result.success) {
                                        withContext(Dispatchers.IO) {
                                            toolchain.verifyBuiltFirmware(
                                                buildProject,
                                                buildWorkspace,
                                                buildLibraries,
                                                buildTarget,
                                                buildConfig
                                            )
                                        }
                                    } else null
                                    firmwareReady = result.success && verified?.success == true
                                    lastBuiltProject = if (firmwareReady) buildProject else null
                                    if (result.success && verified?.success != true) {
                                        chunks.trySend("\nFIRMWARE VERIFICATION FAILED\n${verified?.output ?: "Build verification failed."}\n")
                                    }
                                    val firstDiagnostic = result.output.lineSequence().firstOrNull().orEmpty()
                                    if (!result.success && firstDiagnostic.isNotBlank() && !output.contains(firstDiagnostic)) {
                                        chunks.trySend("\n$firstDiagnostic\n")
                                    }
                                    if (firmwareReady) {
                                        val artifactDirectory = File(context.filesDir, "build/$buildProject")
                                        buildArtifacts = withContext(Dispatchers.IO) {
                                            listOf("firmware.elf", "firmware.hex", "firmware.bin", "firmware.map")
                                                .mapNotNull { name ->
                                                    File(artifactDirectory, name).takeIf { it.isFile && it.length() > 0L }
                                                        ?.let { BuildArtifact(name, it.length()) }
                                                }
                                        }
                                    }
                                    chunks.trySend(
                                        if (firmwareReady) "\nBUILD AND FIRMWARE INTEGRITY CHECK PASSED.\n"
                                        else "\nBUILD FAILED. Fix the reported errors and build again.\n"
                                    )
                                    val cancelled = !firmwareReady && result.output.contains("BUILD CANCELLED")
                                    outputStatus = when { firmwareReady -> "PASS"; cancelled -> "CANCELLED"; else -> "ERROR" }
                                    toolchainStatus = withContext(Dispatchers.IO) { toolchain.checkInstalled().output }
                                } catch (cancelled: CancellationException) {
                                    outputStatus = "CANCELLED"
                                    firmwareReady = false
                                    lastBuiltProject = null
                                    buildArtifacts = emptyList()
                                    chunks.trySend("\nBUILD CANCELLED.\n")
                                    throw cancelled
                                } catch (error: Exception) {
                                    chunks.trySend("\nBUILD ERROR: ${error.javaClass.simpleName}: ${error.message}\n")
                                    outputStatus = if (error.message?.contains("cancel", true) == true) "CANCELLED" else "ERROR"
                                    firmwareReady = false
                                    lastBuiltProject = null
                                    buildArtifacts = emptyList()
                                    report("Build could not start or complete: ${error.message}", "ERROR")
                                } finally {
                                    chunks.close()
                                    outputCollector.join()
                                    building = false
                                }
                            }
                        }
                    },
                    onFlash = {
                        if (McuTargetProfiles.find(selectedTargetId)?.programmerSupported != true) {
                            report("Flashing is not validated for this MCU. Build and export firmware only.", "ERROR")
                        } else if (!firmwareReady || lastBuiltProject != projectName) {
                            report("Build the current project before flashing.", "ERROR")
                        } else {
                            scanning = true
                            scope.launch {
                                try {
                                    val freshDevices = withContext(Dispatchers.IO) { usb.devices() }
                                    devices = freshDevices
                                    val candidates = freshDevices.filter {
                                        it.device.vendorId == 0x1a86 && it.device.productId == 0x8010
                                    }
                                    when {
                                        candidates.isEmpty() -> report("WCH-LinkE not detected. Connect it through USB OTG and try Flash again.", "ERROR")
                                        candidates.size > 1 -> report("Multiple WCH-LinkE probes detected. Disconnect extras before one-tap flashing.", "ERROR")
                                        !candidates[0].hasPermission -> usb.requestPermission(candidates[0].device) { granted ->
                                            if (granted) startFlashWorkflow(candidates[0].device)
                                            else report("Android USB permission was denied.", "ERROR")
                                        }
                                        else -> startFlashWorkflow(candidates[0].device)
                                    }
                                } catch (error: Exception) {
                                    report("USB detection failed: ${error.message}", "ERROR")
                                } finally {
                                    scanning = false
                                }
                            }
                        }
                    },
                    onCopyAllOutput = { clipboard.setText(AnnotatedString(output)) },
                    onCopyErrors = {
                        if (buildErrorOutput.isNotBlank()) {
                            clipboard.setText(AnnotatedString(buildErrorOutput))
                        }
                    },
                    onClearOutput = { output = ""; outputStatus = "CLEARED" },
                    onExportOutput = { exportLogLauncher.launch("ch32-studio-output.txt") },
                    probeRunning = probeRunning,
                    devices = devices,
                    scanning = scanning,
                    identifyingTarget = identifyingTarget,
                    targetIdentity = identifiedTarget,
                    onScan = {
                        scanning = true
                        scope.launch {
                            try {
                                devices = withContext(Dispatchers.IO) { usb.devices() }
                                report("USB scan complete: " + devices.size + " device(s) found.", "INFO")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                report("USB scan failed: " + error.message, "ERROR")
                            } finally {
                                scanning = false
                            }
                        }
                    },
                    onRequestPermission = { device ->
                        identifiedTarget = null
                        identifiedDevice = null
                        usb.requestPermission(device) { granted ->
                            scope.launch { devices = withContext(Dispatchers.IO) { usb.devices() } }
                            report(
                                if (granted) "Android USB permission granted. Identify the target to verify WCH-LinkE communication."
                                else "Android USB permission denied or unavailable.",
                                if (granted) "PASS" else "ERROR"
                            )
                        }
                    },
                    onIdentifyTarget = { device ->
                        identifyingTarget = true
                        identifiedTarget = null
                        identifiedDevice = null
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) { programmer.identify(device, store.targetId(projectName)) }
                                if (result.success && result.target != null) {
                                    identifiedTarget = result.target
                                    identifiedDevice = device
                                    report(result.message, "PASS")
                                } else {
                                    report(result.message, "ERROR")
                                }
                                devices = withContext(Dispatchers.IO) { usb.devices() }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                report("Target identification failed: " + error.message, "ERROR")
                            } finally {
                                identifyingTarget = false
                            }
                        }
                    }
                )
                StudioTab.HARDWARE -> HardwareScreen(
                    modifier = Modifier.padding(padding),
                    devices = devices,
                    scanning = scanning,
                    serialCapableDeviceIds = devices.filter { serialTransport.supports(it.device) }
                        .map { it.device.deviceId }.toSet(),
                    serialDeviceId = serialDeviceId,
                    serialConnecting = serialConnecting,
                    serialConnected = serialSession != null,
                    serialStatus = serialStatus,
                    serialBaudRate = serialBaudRate,
                    serialLineEnding = serialLineEnding,
                    serialCommand = serialCommand,
                    serialLog = serialLog,
                    serialPortDescription = serialSession?.portDescription.orEmpty(),
                    onSerialConnect = { device ->
                        serialConnecting = true
                        serialStatus = "Opening CDC-ACM serial port…"
                        scope.launch {
                            try {
                                val previousSession = serialSession
                                serialSession = null
                                serialDeviceId = null
                                if (previousSession != null) {
                                    withContext(Dispatchers.IO) { runCatching { previousSession.close() } }
                                }
                                val opened = withContext(Dispatchers.IO) {
                                    runCatching { serialTransport.open(device, serialBaudRate) }
                                }
                                opened.onSuccess { session ->
                                    serialSession = session
                                    serialDeviceId = device.deviceId
                                    serialStatus = "Connected • $serialBaudRate baud • 8-N-1"
                                    serialLog = (serialLog + "\n[Connected: ${session.portDescription}]\n").takeLast(40000)
                                    report("Serial monitor connected to ${device.productName ?: device.deviceName}.", "PASS")
                                }.onFailure { error ->
                                    serialStatus = "Serial connection failed: ${error.message}"
                                    report(serialStatus, "ERROR")
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                serialStatus = "Serial connection failed: ${error.message}"
                                report(serialStatus, "ERROR")
                            } finally {
                                serialConnecting = false
                            }
                        }
                    },
                    onSerialDisconnect = {
                        val active = serialSession
                        serialSession = null
                        serialDeviceId = null
                        serialStatus = "Disconnected"
                        if (active != null) {
                            scope.launch { withContext(Dispatchers.IO) { runCatching { active.close() } } }
                        }
                    },
                    onSerialBaudChange = { baud ->
                        serialBaudRate = baud
                        val active = serialSession
                        if (active != null) {
                            scope.launch {
                                val changed = withContext(Dispatchers.IO) {
                                    runCatching { active.setBaudRate(baud) }
                                }
                                changed.onSuccess {
                                    serialStatus = "Connected • $baud baud • 8-N-1"
                                    serialLog = (serialLog + "\n[Baud rate changed to $baud]\n").takeLast(40000)
                                }.onFailure { error ->
                                    serialStatus = "Baud change failed: ${error.message}"
                                }
                            }
                        }
                    },
                    onSerialLineEndingChange = { serialLineEnding = it },
                    onSerialCommandChange = { serialCommand = it },
                    onSerialSend = { command ->
                        val active = serialSession
                        if (active == null) {
                            serialStatus = "Connect a CDC serial port before sending commands."
                        } else {
                            val ending = when (serialLineEnding) {
                                "CRLF" -> "\r\n"
                                "CR" -> "\r"
                                "LF" -> "\n"
                                else -> ""
                            }
                            val payload = (command + ending).toByteArray(Charsets.UTF_8)
                            serialLog = (serialLog + "\n> $command\n").takeLast(40000)
                            serialCommand = ""
                            scope.launch {
                                val sent = withContext(Dispatchers.IO) {
                                    runCatching { active.write(payload) }
                                }
                                sent.onSuccess {
                                    serialStatus = "Connected • TX ${payload.size} bytes"
                                }.onFailure { error ->
                                    serialStatus = "Serial write failed: ${error.message}"
                                }
                            }
                        }
                    },
                    onSerialClear = { serialLog = "" },
                    onSerialCopy = { clipboard.setText(AnnotatedString(serialLog)) },
                    onScan = {
                        identifiedTarget = null
                        identifiedDevice = null
                        scanning = true
                        scope.launch {
                            try {
                                devices = withContext(Dispatchers.IO) { usb.devices() }
                                report("USB scan complete: ${devices.size} device(s) found.", "INFO")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                report("USB scan failed: ${error.message}", "ERROR")
                            } finally {
                                scanning = false
                            }
                        }
                    },
                    onRequestPermission = { device ->
                        identifiedTarget = null
                        identifiedDevice = null
                        usb.requestPermission(device) { granted ->
                            scope.launch {
                                devices = withContext(Dispatchers.IO) { usb.devices() }
                            }
                            report(
                                if (granted) "Android USB permission granted. Identify the target to verify WCH-LinkE communication."
                                else "Android USB permission denied or unavailable.",
                                if (granted) "PASS" else "ERROR"
                            )
                        }
                    },
                    identifyingTarget = identifyingTarget,
                    targetIdentity = identifiedTarget,
                    debugSnapshot = debugSnapshot,
                    debugStatus = debugStatus,
                    debugBusy = debugBusy,
                    debugMemoryAddress = debugMemoryAddress,
                    onDebugMemoryAddressChange = { debugMemoryAddress = it },
                    onDebugAction = { action ->
                        val candidate = identifiedDevice?.takeIf { it.vendorId == 0x1a86 && it.productId == 0x8010 }
                            ?: devices.firstOrNull { it.device.vendorId == 0x1a86 && it.device.productId == 0x8010 }?.device
                        if (candidate == null) debugStatus = "Connect WCH-LinkE first."
                        else if (!usb.hasPermission(candidate)) usb.requestPermission(candidate) { granted ->
                            if (granted) runDebuggerAction(candidate, action)
                            else debugStatus = "Android USB permission denied."
                        } else runDebuggerAction(candidate, action)
                    },
                    onIdentifyTarget = { device ->
                        identifyingTarget = true
                        identifiedTarget = null
                        identifiedDevice = null
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) { programmer.identify(device, store.targetId(projectName)) }
                                if (result.success && result.target != null) {
                                    identifiedTarget = result.target
                                    identifiedDevice = device
                                    report(result.message, "PASS")
                                } else {
                                    report(result.message, "ERROR")
                                }
                                devices = withContext(Dispatchers.IO) { usb.devices() }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                report("Target identification failed: ${error.message}", "ERROR")
                            } finally {
                                identifyingTarget = false
                            }
                        }
                    }
                )
                StudioTab.LIBRARIES -> LibraryManagerScreen(
                    offlineCatalog = offlineCatalog,
                    onlineCatalog = onlineCatalog,
                    installed = installedLibraries,
                    busy = libraryBusy || startupLoading || building || flashing,
                    status = libraryStatus,
                    onRefresh = {
                        libraryBusy = true
                        scope.launch {
                            try {
                                val refreshed = withContext(Dispatchers.IO) { libraryManager.refreshOnlineCatalog() }
                                onlineCatalog = refreshed.first
                                libraryStatus = refreshed.second.message
                                report(refreshed.second.message, if (refreshed.second.success) "PASS" else "INFO")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                libraryStatus = "Online catalogue refresh failed: ${error.message}"
                                report(libraryStatus, "ERROR")
                            } finally {
                                libraryBusy = false
                            }
                        }
                    },
                    onImportOffline = {
                        importLibraryLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                    onInstallOffline = { id ->
                        libraryBusy = true
                        scope.launch {
                            try {
                                val (result, installed) = withContext(Dispatchers.IO) {
                                    libraryManager.installOffline(id) to libraryManager.installedLibraries()
                                }
                                installedLibraries = installed
                                libraryStatus = result.message
                                report(result.message, if (result.success) "PASS" else "ERROR")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                libraryStatus = "Offline install failed: ${error.message}"
                                report(libraryStatus, "ERROR")
                            } finally {
                                libraryBusy = false
                            }
                        }
                    },
                    onInstallOnline = { id ->
                        libraryBusy = true
                        scope.launch {
                            try {
                                val (result, installed) = withContext(Dispatchers.IO) {
                                    libraryManager.installOnline(id) to libraryManager.installedLibraries()
                                }
                                installedLibraries = installed
                                libraryStatus = result.message
                                report(result.message, if (result.success) "PASS" else "ERROR")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                libraryStatus = "Online install failed: ${error.message}"
                                report(libraryStatus, "ERROR")
                            } finally {
                                libraryBusy = false
                            }
                        }
                    },
                    onUninstall = { id ->
                        if (!libraryBusy && !building && !flashing) {
                            libraryBusy = true
                            scope.launch {
                                try {
                                    val outcome = withContext(Dispatchers.IO) {
                                        val pinnedProjects = store.projectsPinningLibrary(id)
                                        if (pinnedProjects.isNotEmpty()) {
                                            Triple(pinnedProjects, null, libraryManager.installedLibraries())
                                        } else {
                                            Triple(emptyList(), libraryManager.uninstall(id), libraryManager.installedLibraries())
                                        }
                                    }
                                    installedLibraries = outcome.third
                                    if (outcome.first.isNotEmpty()) {
                                        val message = "Cannot uninstall $id: pinned by ${outcome.first.joinToString()}."
                                        libraryStatus = message
                                        report(message, "ERROR")
                                    } else {
                                        val result = requireNotNull(outcome.second)
                                        libraryStatus = result.message
                                        if (result.success) {
                                            firmwareReady = false
                                            lastBuiltProject = null
                                        }
                                        report(result.message, if (result.success) "PASS" else "ERROR")
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    libraryStatus = "Uninstall failed: ${error.message}"
                                    report(libraryStatus, "ERROR")
                                } finally {
                                    libraryBusy = false
                                }
                            }
                        }
                    }
                )
                StudioTab.MORE -> MoreScreen(
                    modifier = Modifier.padding(padding),
                    projectName = projectName,
                    targetId = selectedTargetId,
                    projectCount = projectNames.size,
                    deviceCount = devices.size,
                    installedLibraryCount = installedLibraries.size,
                    toolchainStatus = toolchainStatus,
                    buildStatus = outputStatus,
                    themeMode = themeMode,
                    busy = building || flashing || saving || libraryBusy || startupLoading,
                    onNewProject = { newProjectDialog = true },
                    onEditor = { tab = StudioTab.EDITOR },
                    onLibraries = { tab = StudioTab.LIBRARIES },
                    onTools = { tab = StudioTab.TOOLS },
                    onHardware = { tab = StudioTab.HARDWARE },
                    onSettings = { tab = StudioTab.SETTINGS },
                    onThemeChange = { mode ->
                        themeMode = mode
                        themePreferences.edit().putString("theme_mode", mode.name).apply()
                    }
                )
                StudioTab.SETTINGS -> StudioSettingsScreen(
                    modifier = Modifier.padding(padding),
                    themeMode = themeMode,
                    onThemeChange = { mode ->
                        themeMode = mode
                        themePreferences.edit().putString("theme_mode", mode.name).apply()
                    }
                )
                StudioTab.TOOLS -> ToolsScreen(
                    modifier = Modifier.padding(padding),
                    status = toolchainStatus,
                    testOutput = output,
                    testStatus = outputStatus,
                    running = probeRunning || building || flashing || startupLoading,
                    onCheck = {
                        if (!probeRunning && !building && !flashing && !startupLoading) {
                            probeRunning = true
                            scope.launch {
                                try {
                                    toolchainStatus = withContext(Dispatchers.IO) { toolchain.checkInstalled().output }
                                } finally {
                                    probeRunning = false
                                }
                            }
                        }
                    },
                    onRun = {
                        if (!probeRunning && !building && !flashing && !startupLoading) {
                            probeRunning = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) { toolchain.runHostProbe() }
                                    report(result.output, if (result.success) "PASS" else "ERROR")
                                    toolchainStatus = withContext(Dispatchers.IO) { toolchain.checkInstalled().output }
                                } finally {
                                    probeRunning = false
                                }
                            }
                        }
                    }
                )
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (building) "Building firmware…" else if (flashing) "Programming target…" else "READY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                    Text(if (serialSession != null) "Serial connected" else "CH32 Studio",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == StudioTab.DASHBOARD,
                        onClick = { tab = StudioTab.DASHBOARD },
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text("Home") }
                    )
                    NavigationBarItem(
                        selected = tab == StudioTab.HARDWARE,
                        onClick = { tab = StudioTab.HARDWARE },
                        icon = { Icon(Icons.Default.DeveloperBoard, contentDescription = null) },
                        label = { Text("Hardware") }
                    )
                    NavigationBarItem(
                        selected = tab == StudioTab.EDITOR,
                        onClick = { tab = StudioTab.EDITOR },
                        icon = { Icon(Icons.Default.Code, contentDescription = null) },
                        label = { Text("Editor") }
                    )
                    NavigationBarItem(
                        selected = tab == StudioTab.MORE || tab == StudioTab.LIBRARIES || tab == StudioTab.TOOLS,
                        onClick = { tab = StudioTab.MORE },
                        icon = { Icon(Icons.Default.MoreVert, contentDescription = null) },
                        label = { Text("More") }
                    )
                }

            }
        }

        if (buildSettingsDialog) {
            AlertDialog(
                onDismissRequest = { buildSettingsDialog = false },
                title = { Text("Project build settings") },
                text = {
                    Column(
                        modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Library version pins", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(
                            value = buildSettingsPinsText,
                            onValueChange = { buildSettingsPinsText = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            label = { Text("library-id=version (one per line)") },
                            supportingText = { Text("Only already-installed versions may be pinned. Leave blank to use the newest installed version.") }
                        )
                        Text("Project static archives", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(
                            value = buildSettingsArchivesText,
                            onValueChange = { buildSettingsArchivesText = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            label = { Text("Relative .a paths (one per line)") },
                            supportingText = { Text("Archives must be inside the project folder. Import them as part of the project ZIP.") }
                        )
                        Text("Custom LLD flags", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(
                            value = buildSettingsFlagsText,
                            onValueChange = { buildSettingsFlagsText = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            label = { Text("One flag per line") },
                            supportingText = { Text("Allowed: -Wl,--wrap=symbol and -Wl,--undefined=symbol. Other flags are rejected for safety.") }
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { saveBuildSettings() }) { Text("Save settings") } },
                dismissButton = { TextButton(onClick = { buildSettingsDialog = false }) { Text("Cancel") } }
            )
        }

        if (createFileDialog) {
            AlertDialog(
                onDismissRequest = { if (!saving) createFileDialog = false },
                title = { Text("Create project file") },
                text = {
                    OutlinedTextField(
                        value = newEntryPath,
                        onValueChange = { newEntryPath = it },
                        singleLine = true,
                        label = { Text("Relative path") },
                        supportingText = { Text("Example: src/led.c or include/board.h") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (!saving && !building && !flashing) {
                            val projectSnapshot = projectName
                            val currentPath = activeFilePath
                            val currentSource = source
                            val currentSourceValid = sourceLoadValid
                            val path = newEntryPath.trim()
                            val template = when (path.substringAfterLast('.', "").lowercase()) {
                                "c" -> "#include <ch32v00x.h>\n\n"
                                "h" -> "#ifndef PROJECT_HEADER_H\n#define PROJECT_HEADER_H\n\n#endif\n"
                                else -> ""
                            }
                            saving = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        val saved = !currentSourceValid || runCatching {
                                            persistEditorFile(projectSnapshot, currentPath, currentSource)
                                        }.getOrDefault(false)
                                        if (!saved) false to null else {
                                            val ok = runCatching { store.createFile(projectSnapshot, path, template) }.getOrDefault(false)
                                            true to if (ok) store.listEntries(projectSnapshot) to store.readFile(projectSnapshot, path) else null
                                        }
                                    }
                                    val created = result.second
                                    if (!result.first) {
                                        report("Could not save the current file. New file creation cancelled to protect your edits.", "ERROR")
                                    } else if (created == null) {
                                        report("Could not create file. Check the path and parent folder.", "ERROR")
                                    } else if (projectName == projectSnapshot) {
                                        projectEntries = created.first
                                        activeFilePath = path
                                        selectedEntryPath = path
                                        source = created.second
                                        sourceLoadValid = true
                                        saveStatus = "Saved"
                                        firmwareReady = false
                                        lastBuiltProject = null
                                        report("Created $path.", "PASS")
                                        createFileDialog = false
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    report("Could not create $path: ${error.message}", "ERROR")
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }) { Text("Create") }
                },
                dismissButton = { TextButton(enabled = !saving, onClick = { createFileDialog = false }) { Text("Cancel") } }
            )
        }
        if (createFolderDialog) {
            AlertDialog(
                onDismissRequest = { if (!saving) createFolderDialog = false },
                title = { Text("Create project folder") },
                text = {
                    OutlinedTextField(value = newEntryPath, onValueChange = { newEntryPath = it },
                        singleLine = true, label = { Text("Relative folder path") })
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (!saving && !building && !flashing) {
                            val projectSnapshot = projectName
                            val path = newEntryPath.trim()
                            saving = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        val created = runCatching { store.createFolder(projectSnapshot, path) }.getOrDefault(false)
                                        created to runCatching { store.listEntries(projectSnapshot) }.getOrDefault(emptyList())
                                    }
                                    if (projectName == projectSnapshot) projectEntries = result.second
                                    if (result.first) {
                                        firmwareReady = false
                                        lastBuiltProject = null
                                        buildArtifacts = emptyList()
                                        report("Created folder $path.", "PASS")
                                        createFolderDialog = false
                                    } else report("Could not create folder. Check the path and parent folder.", "ERROR")
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    report("Could not create folder: ${error.message}", "ERROR")
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }) { Text("Create") }
                },
                dismissButton = { TextButton(enabled = !saving, onClick = { createFolderDialog = false }) { Text("Cancel") } }
            )
        }
        if (renameFileDialog) {
            AlertDialog(
                onDismissRequest = { if (!saving) renameFileDialog = false },
                title = { Text("Rename project file") },
                text = {
                    OutlinedTextField(value = newEntryPath, onValueChange = { newEntryPath = it },
                        singleLine = true, label = { Text("New relative path") })
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (!saving && !building && !flashing) {
                            val projectSnapshot = projectName
                            val oldPath = selectedEntryPath
                            val newPath = newEntryPath.trim()
                            val oldActivePath = activeFilePath
                            val wasDirectory = projectEntries.firstOrNull { it.path == oldPath }?.isDirectory == true
                            saving = true
                            scope.launch {
                                try {
                                    val renamed = withContext(Dispatchers.IO) {
                                        val ok = runCatching { store.renameEntry(projectSnapshot, oldPath, newPath) }.getOrDefault(false)
                                        if (!ok) null else {
                                            val newActivePath = when {
                                                wasDirectory && oldActivePath.startsWith("$oldPath/") ->
                                                    newPath + oldActivePath.removePrefix(oldPath)
                                                !wasDirectory && oldActivePath == oldPath -> newPath
                                                else -> oldActivePath
                                            }
                                            Triple(store.listEntries(projectSnapshot), newActivePath,
                                                if (newActivePath != oldActivePath) runCatching {
                                                    store.readFile(projectSnapshot, newActivePath)
                                                }.getOrNull() else null)
                                        }
                                    }
                                    if (renamed == null) {
                                        report("Could not rename entry. main.c is protected and destination must not exist.", "ERROR")
                                    } else if (projectName == projectSnapshot) {
                                        projectEntries = renamed.first
                                        activeFilePath = renamed.second
                                        selectedEntryPath = newPath
                                        if (renamed.third != null) {
                                            source = renamed.third!!
                                            sourceLoadValid = true
                                        }
                                        firmwareReady = false
                                        lastBuiltProject = null
                                        report("Renamed project entry to $newPath.", "PASS")
                                        renameFileDialog = false
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    report("Could not rename entry: ${error.message}", "ERROR")
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }) { Text("Rename") }
                },
                dismissButton = { TextButton(enabled = !saving, onClick = { renameFileDialog = false }) { Text("Cancel") } }
            )
        }
        if (deleteFileDialog) {
            AlertDialog(
                onDismissRequest = { if (!saving) deleteFileDialog = false },
                title = { Text("Delete project entry?") },
                text = { Text("Delete $selectedEntryPath from this project? This cannot be undone.") },
                confirmButton = {
                    TextButton(onClick = {
                        if (!saving && !building && !flashing) {
                            val projectSnapshot = projectName
                            val pathToDelete = selectedEntryPath
                            val activePathSnapshot = activeFilePath
                            val sourceSnapshot = source
                            val sourceValidSnapshot = sourceLoadValid
                            val removedActiveFile = activePathSnapshot == pathToDelete ||
                                activePathSnapshot.startsWith("$pathToDelete/")
                            saving = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        val saved = !sourceValidSnapshot ||
                                            runCatching { persistEditorFile(projectSnapshot, activePathSnapshot, sourceSnapshot) }.getOrDefault(false)
                                        if (!saved) null else {
                                            val deleted = runCatching { store.deleteEntry(projectSnapshot, pathToDelete) }.getOrDefault(false)
                                            if (!deleted) false to null else {
                                                val loaded = if (removedActiveFile) store.readMainSource(projectSnapshot) else null
                                                true to (store.listEntries(projectSnapshot) to loaded)
                                            }
                                        }
                                    }
                                    if (result == null) {
                                        report("Could not save the active file. Delete cancelled to protect your edits.", "ERROR")
                                    } else if (!result.first) {
                                        report("Could not delete this entry. main.c is protected.", "ERROR")
                                    } else if (projectName == projectSnapshot) {
                                        if (removedActiveFile) {
                                            activeFilePath = "main.c"
                                            val loadedSource = requireNotNull(result.second).second
                                            source = loadedSource?.getOrDefault("") ?: ""
                                            sourceLoadValid = loadedSource?.isSuccess == true
                                            saveStatus = if (sourceLoadValid) "Saved" else "Source unavailable; autosave disabled"
                                        }
                                        selectedEntryPath = "main.c"
                                        projectEntries = requireNotNull(result.second).first
                                        firmwareReady = false
                                        lastBuiltProject = null
                                        buildArtifacts = emptyList()
                                        report("Deleted project entry.", "PASS")
                                        deleteFileDialog = false
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    report("Could not delete project entry: ${error.message}", "ERROR")
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(enabled = !saving, onClick = { deleteFileDialog = false }) { Text("Cancel") } }
            )
        }
        if (newProjectDialog) {
            AlertDialog(
                onDismissRequest = { if (!saving) newProjectDialog = false },
                title = { Text("Create project") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = newProjectName,
                            onValueChange = { newProjectName = it },
                            singleLine = true,
                            label = { Text("Project name") },
                            supportingText = { Text("Letters, numbers, underscore and hyphen") }
                        )
                        Text("MCU target", style = MaterialTheme.typography.labelMedium)
                        Box {
                            OutlinedButton(onClick = { newProjectTargetMenuExpanded = true }) {
                                Text(newProjectTarget)
                                Text("  ▾")
                            }
                            DropdownMenu(
                                expanded = newProjectTargetMenuExpanded,
                                onDismissRequest = { newProjectTargetMenuExpanded = false }
                            ) {
                                McuTargetProfiles.all.forEach { target ->
                                    DropdownMenuItem(
                                        text = { Text("${target.displayName} • ${target.architecture}/${target.abi}" + if (target.buildSupported) "" else " • Build pending") },
                                        onClick = {
                                            newProjectTarget = target.id
                                            newProjectTargetMenuExpanded = false
                                            scope.launch {
                                                val prepared = withContext(Dispatchers.IO) {
                                                    val install = toolchain.prepareTargetEnvironment(target.id)
                                                    if (install.success && !target.buildSupported) {
                                                        toolchain.probeTargetEnvironment(target.id)
                                                    } else install
                                                }
                                                report(
                                                    if (prepared.success && !target.buildSupported) "MCU resources installed and compile/link probe passed for ${target.id}; production build/flash remain gated."
                                                    else if (prepared.success) "MCU resources ready for ${target.id}."
                                                    else "MCU resource preparation/probe failed for ${target.id}: ${prepared.output}",
                                                    if (prepared.success) "PASS" else "ERROR"
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        Text(
                            "Registered MCUs can be selected. Build-pending targets install their SDK resources but remain blocked from compilation and flashing until validated.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !saving && !building && !flashing,
                        onClick = {
                            if (!saving && !building && !flashing) {
                                val currentProject = projectName
                                val currentPath = activeFilePath
                                val currentSource = source
                                val currentSourceValid = sourceLoadValid
                                val projectNameInput = newProjectName
                                val targetInput = newProjectTarget
                                saving = true
                                scope.launch {
                                    try {
                                        val currentSaved = withContext(Dispatchers.IO) {
                                            !currentSourceValid || runCatching {
                                                persistEditorFile(currentProject, currentPath, currentSource)
                                            }.getOrDefault(false)
                                        }
                                        if (!currentSaved) {
                                            report("Could not save $currentProject/$currentPath. New project creation cancelled to protect your edits.", "ERROR")
                                        } else {
                                            val createdState = withContext(Dispatchers.IO) {
                                                val created = store.createProject(projectNameInput, targetInput)
                                                if (created == null) null else Triple(
                                                    created,
                                                    store.listProjects(),
                                                    store.listEntries(created) to store.readMainSource(created)
                                                )
                                            }
                                            if (createdState == null) {
                                                report("Project name is invalid, already exists, or storage is unavailable.", "ERROR")
                                            } else {
                                                val created = createdState.first
                                                projectNames = createdState.second
                                                projectName = created
                                                activeFilePath = "main.c"
                                                selectedEntryPath = "main.c"
                                                projectEntries = createdState.third.first
                                                val loadedSource = createdState.third.second
                                                source = loadedSource.getOrDefault("")
                                                sourceLoadValid = loadedSource.isSuccess
                                                saveStatus = if (sourceLoadValid) "Saved" else "New project source could not be loaded"
                                                firmwareReady = false
                                                lastBuiltProject = null
                                                report("Created project '$created'.", "PASS")
                                                newProjectDialog = false
                                            }
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        report("Could not create project: ${error.message}", "ERROR")
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        }
                    ) { Text(if (saving) "Creating…" else "Create") }
                },
                dismissButton = {
                    TextButton(enabled = !saving, onClick = { newProjectDialog = false }) { Text("Cancel") }
                }
            )
        }
    }

@Composable
private fun DashboardScreen(
    modifier: Modifier, projectName: String, targetId: String, projectCount: Int,
    connectedDevices: Int, installedLibraries: Int, toolchainStatus: String, startupLoading: Boolean,
    outputStatus: String, building: Boolean, firmwareReady: Boolean, onOpenEditor: () -> Unit,
    onNewProject: () -> Unit, onOpenHardware: () -> Unit, onOpenLibraries: () -> Unit, onOpenTools: () -> Unit
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("CH32 STUDIO", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("Development hub", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text("Your embedded workspace, devices and toolchain.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(Modifier.fillMaxWidth(), color = Color(0xFF13242C), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("CURRENT PROJECT", style = MaterialTheme.typography.labelSmall, color = Color(0xFF63D7C2))
                Text(projectName, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Text(targetId, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB8CBD3))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenEditor, modifier = Modifier.weight(1f)) { Text("Open editor") }
                    OutlinedButton(onClick = onNewProject) { Text("New project") }
                }
            }
        }
        Text("SYSTEM OVERVIEW", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DashboardStatCard(Modifier.weight(1f), "USB DEVICES", connectedDevices.toString(),
                if (connectedDevices == 0) "No device connected" else "Detected")
            DashboardStatCard(Modifier.weight(1f), "LIBRARIES", installedLibraries.toString(), "Installed")
        }
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Compiler & SDK", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(if (startupLoading) "CHECKING" else if (toolchainStatus.contains("failed", true) || toolchainStatus.contains("error", true)) "ERROR" else "READY",
                        color = if (!startupLoading && (toolchainStatus.contains("failed", true) || toolchainStatus.contains("error", true))) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelSmall)
                }
                Text(toolchainStatus.lineSequence().firstOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Firmware", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(when { building -> "BUILDING"; firmwareReady -> "VERIFIED"; else -> outputStatus },
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Text("QUICK ACCESS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        DashboardActionButton(Modifier.fillMaxWidth(), "Hardware & serial", "USB discovery, programmer and UART", onOpenHardware)
        DashboardActionButton(Modifier.fillMaxWidth(), "Libraries", "Offline and online MCU packages", onOpenLibraries)
        DashboardActionButton(Modifier.fillMaxWidth(), "Tools & diagnostics", "Compiler validation and environment tests", onOpenTools)
        Text("$projectCount projects available", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun DashboardStatCard(
    modifier: Modifier,
    label: String,
    value: String,
    detail: String
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(detail, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DashboardActionButton(
    modifier: Modifier,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 76.dp),
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EditorScreen(
    modifier: Modifier, projectName: String, targetId: String, targetOptions: List<McuTargetProfile>,
    onTargetChange: (String) -> Unit, projectNames: List<String>, projectMenuExpanded: Boolean,
    onProjectMenuChange: (Boolean) -> Unit, activeFilePath: String, selectedEntryPath: String,
    projectEntries: List<ProjectEntry>, onSelectEntry: (ProjectEntry) -> Unit,
    onNewFile: () -> Unit, onNewFolder: () -> Unit, onRenameFile: () -> Unit, onDeleteFile: () -> Unit,
    onImportProject: () -> Unit, onExportProject: () -> Unit, onBuildSettings: () -> Unit,
    onCancelBuild: () -> Unit, source: String, sourceLoadValid: Boolean, onSourceChange: (String) -> Unit,
    output: String, outputStatus: String, errorOutput: String, buildArtifacts: List<BuildArtifact>,
    saving: Boolean, saveStatus: String, libraryBusy: Boolean, building: Boolean,
    flashConfirmation: Boolean, firmwareReady: Boolean, targetIdentified: Boolean, flashing: Boolean,
    devices: List<UsbProbeRepository.DeviceInfo>, scanning: Boolean, identifyingTarget: Boolean,
    targetIdentity: WchLinkEProgrammer.TargetIdentity?, onScan: () -> Unit,
    onRequestPermission: (android.hardware.usb.UsbDevice) -> Unit,
    onIdentifyTarget: (android.hardware.usb.UsbDevice) -> Unit, onSelectProject: (String) -> Unit,
    onNewProject: () -> Unit, onImport: () -> Unit, onSave: () -> Unit, onExport: () -> Unit,
    onCopySource: () -> Unit, onExportHex: () -> Unit, onExportBin: () -> Unit, onBuild: () -> Unit,
    onFlash: () -> Unit, onCopyAllOutput: () -> Unit, onCopyErrors: () -> Unit,
    onClearOutput: () -> Unit, onExportOutput: () -> Unit, probeRunning: Boolean = false
) {
    val outScroll = rememberScrollState()
    val codeY = rememberScrollState()
    val codeX = rememberScrollState()
    val unlocked = !building && !flashing && !saving && !flashConfirmation && !probeRunning
    var mcuMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var filesOpen by rememberSaveable { mutableStateOf(false) }
    val lineCount = maxOf(1, source.count { it == '\n' } + 1)
    LaunchedEffect(output) { outScroll.scrollTo(outScroll.maxValue) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("PROJECT WORKSPACE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(projectName, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                    }
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text(targetId, Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box {
                        OutlinedButton(onClick = { mcuMenu = true }, enabled = unlocked) { Text("MCU ▾") }
                        DropdownMenu(mcuMenu, { mcuMenu = false }) {
                            targetOptions.forEach { target -> DropdownMenuItem(
                                text = { Text(target.displayName + " • " + target.architecture) },
                                onClick = { mcuMenu = false; if (target.id != targetId) onTargetChange(target.id) }, enabled = unlocked) }
                        }
                    }
                    OutlinedButton(onClick = onNewProject, enabled = unlocked) { Text("New") }
                    OutlinedButton(onClick = onSave, enabled = unlocked && sourceLoadValid) { Text(if (saving) "Saving…" else "Save") }
                    Box {
                        OutlinedButton(onClick = { onProjectMenuChange(true) }, enabled = unlocked) { Text("Project ▾") }
                        DropdownMenu(projectMenuExpanded, { onProjectMenuChange(false) }) {
                            projectNames.forEach { name -> DropdownMenuItem(text = { Text(name) }, onClick = { onSelectProject(name) }, enabled = unlocked) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (building) OutlinedButton(onClick = onCancelBuild, enabled = !flashing) { Text("Stop") }
                    else Button(onClick = onBuild, enabled = unlocked && !libraryBusy && sourceLoadValid) { Text("Build") }
                    Button(onClick = onFlash,
                        enabled = firmwareReady && McuTargetProfiles.find(targetId)?.programmerSupported == true && unlocked) { Text("Flash") }
                    OutlinedButton(onClick = onExport, enabled = unlocked && sourceLoadValid) { Text("Export") }
                    OutlinedButton(onClick = onImportProject, enabled = unlocked) { Text("Import") }
                    OutlinedButton(onClick = onCopySource, enabled = sourceLoadValid && !flashing) { Text("Copy") }
                    Box {
                        IconButton(onClick = { moreMenu = true }, enabled = unlocked) { Icon(Icons.Default.MoreVert, "More actions") }
                        DropdownMenu(moreMenu, { moreMenu = false }) {
                            DropdownMenuItem(text = { Text("Open source") }, onClick = { moreMenu = false; onImport() })
                            DropdownMenuItem(text = { Text("Export project ZIP") }, onClick = { moreMenu = false; onExportProject() })
                            DropdownMenuItem(text = { Text("Build settings") }, onClick = { moreMenu = false; onBuildSettings() })
                            DropdownMenuItem(text = { Text("Export HEX") }, onClick = { moreMenu = false; onExportHex() }, enabled = firmwareReady)
                            DropdownMenuItem(text = { Text("Export BIN") }, onClick = { moreMenu = false; onExportBin() }, enabled = firmwareReady)
                            DropdownMenuItem(text = { Text("Export output log") }, onClick = { moreMenu = false; onExportOutput() }, enabled = output.isNotEmpty())
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(activeFilePath, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(lineCount.toString() + " lines • " + source.length + " chars • " + saveStatus,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (sourceLoadValid) "SOURCE READY" else "SOURCE ERROR", style = MaterialTheme.typography.labelSmall,
                color = if (sourceLoadValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
        Surface(Modifier.fillMaxWidth().height(320.dp), color = Color(0xFF101820),
            shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Color(0xFF293845))) {
            Row(Modifier.fillMaxSize().verticalScroll(codeY), verticalAlignment = Alignment.Top) {
                Text((1..lineCount).joinToString("\n"), Modifier.padding(start = 10.dp, end = 8.dp, top = 12.dp),
                    fontFamily = FontFamily.Monospace, color = Color(0xFF78909C),
                    style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                VerticalDivider(color = Color(0xFF293845))
                BasicTextField(source, onSourceChange, enabled = sourceLoadValid && !building && !flashing && !libraryBusy,
                    modifier = Modifier.widthIn(min = 720.dp).horizontalScroll(codeX).padding(12.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = Color(0xFFE3EDF2)),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFF55D6BE)),
                    decorationBox = { inner -> Box {
                        if (source.isEmpty()) Text("/* Start writing firmware */", color = Color(0xFF78909C), fontFamily = FontFamily.Monospace)
                        inner()
                    } })
            }
        }
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("BUILD OUTPUT", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.weight(1f))
                    Text(outputStatus, style = MaterialTheme.typography.labelSmall)
                    if (building || flashing) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp) }
                }
                Surface(Modifier.fillMaxWidth().height(150.dp), color = Color(0xFF101820), shape = RoundedCornerShape(9.dp)) {
                    SelectionContainer {
                        Text(output.ifBlank { "Build, flash and diagnostic output appears here." },
                            Modifier.fillMaxSize().verticalScroll(outScroll).padding(10.dp),
                            fontFamily = FontFamily.Monospace, color = Color(0xFFD7E3EA), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = onClearOutput, enabled = output.isNotEmpty() && !building && !flashing) { Text("Clear all") }
                    TextButton(onClick = onCopyAllOutput, enabled = output.isNotEmpty()) { Text("Copy") }
                    TextButton(onClick = onCopyErrors, enabled = errorOutput.isNotBlank()) { Text("Copy error") }
                    TextButton(onClick = onExportOutput, enabled = output.isNotEmpty()) { Text("Export log") }
                }
            }
        }
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Project explorer", style = MaterialTheme.typography.titleMedium)
                        Text(projectEntries.size.toString() + " entries • " + buildArtifacts.size + " artifacts",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { filesOpen = !filesOpen }) { Text(if (filesOpen) "Hide" else "Open") }
                }
                if (filesOpen) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = onNewFile, enabled = unlocked) { Text("New file") }
                        TextButton(onClick = onNewFolder, enabled = unlocked) { Text("New folder") }
                        TextButton(onClick = onRenameFile, enabled = unlocked && selectedEntryPath != "main.c") { Text("Rename") }
                        TextButton(onClick = onDeleteFile, enabled = unlocked && selectedEntryPath != "main.c") { Text("Delete") }
                    }
                    projectEntries.forEach { entry -> Row(Modifier.fillMaxWidth().padding(start = (entry.depth * 12).dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (entry.isDirectory) "▸" else "·", color = MaterialTheme.colorScheme.primary)
                        Text(entry.name, Modifier.weight(1f).padding(start = 7.dp), maxLines = 1, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { onSelectEntry(entry) }, enabled = unlocked) { Text("Open") }
                    } }
                }
            }
        }
        Text(when {
            !McuTargetProfiles.isBuildSupported(targetId) -> "Compiler backend is not installed for " + targetId + "."
            McuTargetProfiles.find(targetId)?.programmerSupported != true && firmwareReady -> "Firmware verified • flashing is not enabled for " + targetId + "."
            !firmwareReady -> "Build the current source to prepare verified firmware."
            !targetIdentified -> "Firmware verified • Flash will auto-detect and verify WCH-LinkE."
            else -> "Ready • firmware and target identity verified."
        }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HardwareScreen(
    modifier: Modifier, devices: List<UsbProbeRepository.DeviceInfo>, scanning: Boolean,
    identifyingTarget: Boolean, targetIdentity: WchLinkEProgrammer.TargetIdentity?,
    debugSnapshot: WchLinkEProgrammer.DebugSnapshot?, debugStatus: String, debugBusy: Boolean,
    debugMemoryAddress: String, onDebugMemoryAddressChange: (String) -> Unit, onDebugAction: (String) -> Unit,
    serialCapableDeviceIds: Set<Int>, serialDeviceId: Int?, serialConnecting: Boolean,
    serialConnected: Boolean, serialStatus: String, serialBaudRate: Int, serialLineEnding: String,
    serialCommand: String, serialLog: String, serialPortDescription: String,
    onScan: () -> Unit, onRequestPermission: (android.hardware.usb.UsbDevice) -> Unit,
    onIdentifyTarget: (android.hardware.usb.UsbDevice) -> Unit, onSerialConnect: (android.hardware.usb.UsbDevice) -> Unit,
    onSerialDisconnect: () -> Unit, onSerialBaudChange: (Int) -> Unit, onSerialLineEndingChange: (String) -> Unit,
    onSerialCommandChange: (String) -> Unit, onSerialSend: (String) -> Unit,
    onSerialClear: () -> Unit, onSerialCopy: () -> Unit
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Hardware center", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        Text("USB auto-detection, one-tap flashing, PD1 debugging and UART monitoring.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("USB CONNECTION", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(if (devices.isEmpty()) "No programmer detected" else devices.size.toString() + " device(s) detected",
                            style = MaterialTheme.typography.titleMedium)
                    }
                    Button(onClick = onScan, enabled = !scanning) { Text(if (scanning) "Scanning…" else "Scan") }
                }
                if (devices.isEmpty()) {
                    Text("Connect WCH-LinkE using a USB OTG adapter, grant access and identify the target.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                devices.forEach { item ->
                    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.device.productName ?: "USB device", style = MaterialTheme.typography.titleSmall)
                            Text(item.displayName, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                            Text(item.interfaceDetails, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (item.hasPermission) "Access granted" else "Permission needed", Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelSmall)
                                if (item.device.vendorId == 0x1a86 && item.device.productId == 0x8010) {
                                    if (!item.hasPermission) Button(onClick = { onRequestPermission(item.device) }) { Text("Allow") }
                                    else OutlinedButton(onClick = { onIdentifyTarget(item.device) }, enabled = !identifyingTarget) {
                                        Text(if (identifyingTarget) "Identifying…" else "Identify")
                                    }
                                } else Text("Unsupported device", style = MaterialTheme.typography.labelSmall)
                            }
                            if (targetIdentity?.deviceId == item.device.deviceId) {
                                Text("Verified: " + targetIdentity.partName + " • Chip ID 0x" +
                                    targetIdentity.chipId.toString(16).padStart(8, '0'),
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                            if (item.device.deviceId in serialCapableDeviceIds) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("CDC serial interface", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                    if (serialDeviceId == item.device.deviceId && serialConnected) {
                                        OutlinedButton(onClick = onSerialDisconnect) { Text("Disconnect") }
                                    } else Button(onClick = { onSerialConnect(item.device) },
                                        enabled = item.hasPermission && !serialConnecting) { Text(if (serialConnecting) "Opening…" else "Connect serial") }
                                }
                            }
                        }
                    }
                }
            }
        }
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("PROGRAMMER STATUS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(targetIdentity?.partName ?: "Target not identified", style = MaterialTheme.typography.titleMedium)
                Text(if (targetIdentity == null) "Connect WCH-LinkE and identify the connected MCU." else
                    "Chip ID: 0x" + targetIdentity.chipId.toString(16).padStart(8, '0'),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Programmer and CDC serial are independent interfaces. Flashing remains gated to validated target profiles.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SerialMonitorCard(connected = serialConnected, connecting = serialConnecting, status = serialStatus,
            portDescription = serialPortDescription, baudRate = serialBaudRate, lineEnding = serialLineEnding,
            command = serialCommand, log = serialLog, onBaudChange = onSerialBaudChange,
            onLineEndingChange = onSerialLineEndingChange, onCommandChange = onSerialCommandChange,
            onSend = onSerialSend, onClear = onSerialClear, onCopy = onSerialCopy)
        Pd1DebuggerCard(
            snapshot = debugSnapshot, status = debugStatus, busy = debugBusy,
            memoryAddress = debugMemoryAddress, onMemoryAddressChange = onDebugMemoryAddressChange,
            onAction = onDebugAction
        )
    }
}

@Composable
private fun Pd1DebuggerCard(
    snapshot: WchLinkEProgrammer.DebugSnapshot?, status: String, busy: Boolean,
    memoryAddress: String, onMemoryAddressChange: (String) -> Unit, onAction: (String) -> Unit
) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("PD1 / SWIO DEBUGGER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text("CH32V003 • Single-wire debug", style = MaterialTheme.typography.titleMedium)
                }
                Surface(color = if (snapshot != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)) {
                    Text(if (snapshot == null) "OFFLINE" else if (snapshot.halted) "HALTED" else "RUNNING",
                        Modifier.padding(horizontal = 9.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { onAction("connect") }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(if (busy && snapshot == null) "Connecting…" else "Connect / Halt")
                }
                OutlinedButton(onClick = { onAction("refresh") }, enabled = !busy && snapshot != null) { Text("Refresh") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { onAction("step") }, enabled = !busy && snapshot?.halted == true, modifier = Modifier.weight(1f)) { Text("Step") }
                OutlinedButton(onClick = { onAction("resume") }, enabled = !busy && snapshot?.halted == true, modifier = Modifier.weight(1f)) { Text("Resume") }
                OutlinedButton(onClick = { onAction("halt") }, enabled = !busy && snapshot?.halted == false, modifier = Modifier.weight(1f)) { Text("Halt") }
            }
            if (snapshot != null) {
                Text("PC / DPC  0x${snapshot.pc.toString(16).padStart(8, '0')}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                Text("DCSR       0x${snapshot.dcsr.toString(16).padStart(8, '0')}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text("CPU REGISTERS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                snapshot.registers.forEach { reg ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(reg.name, Modifier.weight(1f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        Text("0x${reg.value.toString(16).padStart(8, '0')}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    }
                }
                HorizontalDivider()
                Text("CONTROL / STATUS REGISTERS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                snapshot.csrs.forEach { reg ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(reg.name, Modifier.weight(1f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        Text("0x${reg.value.toString(16).padStart(8, '0')}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    }
                }
                HorizontalDivider()
                Text("MEMORY INSPECTOR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedTextField(value = memoryAddress, onValueChange = onMemoryAddressChange,
                        modifier = Modifier.weight(1f), singleLine = true, label = { Text("Address (hex)") })
                    Button(onClick = { onAction("memory") }, enabled = !busy && snapshot.halted) { Text("Read") }
                }
                if (snapshot.memoryAddress != null && snapshot.memoryValue != null) {
                    Text("0x${snapshot.memoryAddress.toString(16).padStart(8, '0')} = 0x${snapshot.memoryValue.toString(16).padStart(8, '0')}",
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Text("USB to WCH-LinkE, then PD1/SWIO single-wire to the MCU. UART TX/RX are not required for debugging.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun HardwareMetric(
    modifier: Modifier,
    label: String,
    value: String
) {
    Card(modifier) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun SerialMonitorCard(
    connected: Boolean, connecting: Boolean, status: String, portDescription: String,
    baudRate: Int, lineEnding: String, command: String, log: String,
    onBaudChange: (Int) -> Unit, onLineEndingChange: (String) -> Unit,
    onCommandChange: (String) -> Unit, onSend: (String) -> Unit,
    onClear: () -> Unit, onCopy: () -> Unit
) {
    val scroll = rememberScrollState()
    var baudMenu by remember { mutableStateOf(false) }
    var endingMenu by remember { mutableStateOf(false) }
    LaunchedEffect(log) { if (log.isNotEmpty()) scroll.animateScrollTo(scroll.maxValue) }
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SERIAL CONSOLE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text("Live UART monitor", style = MaterialTheme.typography.titleMedium)
                }
                Surface(color = if (connected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)) {
                    Text(if (connected) "CONNECTED" else if (connecting) "CONNECTING" else "OFFLINE",
                        Modifier.padding(horizontal = 9.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (portDescription.isNotBlank()) Text(portDescription, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(Modifier.fillMaxWidth().height(210.dp), color = Color(0xFF101820), shape = RoundedCornerShape(10.dp)) {
                if (log.isEmpty()) Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.CenterStart) {
                    Text(if (connected) "Waiting for serial data…" else "Connect a CDC serial interface to begin.",
                        color = Color(0xFF78909C), style = MaterialTheme.typography.bodySmall)
                } else SelectionContainer {
                    Text(log, Modifier.fillMaxSize().verticalScroll(scroll).padding(11.dp),
                        fontFamily = FontFamily.Monospace, color = Color(0xFFD7E3EA), style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                TextButton(onClick = onCopy, enabled = log.isNotEmpty()) { Text("Copy output") }
                TextButton(onClick = onClear, enabled = log.isNotEmpty()) { Text("Clear output") }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("BAUD", style = MaterialTheme.typography.labelSmall)
                Box {
                    OutlinedButton(onClick = { baudMenu = true }) { Text(baudRate.toString()) }
                    DropdownMenu(baudMenu, { baudMenu = false }) {
                        WchLinkSerialTransport.SUPPORTED_BAUD_RATES.forEach { rate ->
                            DropdownMenuItem(text = { Text(rate.toString()) }, onClick = { baudMenu = false; onBaudChange(rate) })
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("ENDING", style = MaterialTheme.typography.labelSmall)
                Box {
                    OutlinedButton(onClick = { endingMenu = true }) { Text(lineEnding) }
                    DropdownMenu(endingMenu, { endingMenu = false }) {
                        listOf("CRLF", "LF", "CR", "None").forEach { item ->
                            DropdownMenuItem(text = { Text(item) }, onClick = { endingMenu = false; onLineEndingChange(item) })
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = command, onValueChange = onCommandChange, modifier = Modifier.weight(1f),
                    enabled = connected, singleLine = true, label = { Text("Command") })
                Button(onClick = { onSend(command) }, enabled = connected && command.isNotEmpty()) { Text("Send") }
            }
        }
    }
}
@Composable
private fun MoreScreen(
    modifier: Modifier,
    projectName: String,
    targetId: String,
    projectCount: Int,
    deviceCount: Int,
    installedLibraryCount: Int,
    toolchainStatus: String,
    buildStatus: String,
    themeMode: StudioThemeMode,
    busy: Boolean,
    onNewProject: () -> Unit,
    onEditor: () -> Unit,
    onLibraries: () -> Unit,
    onTools: () -> Unit,
    onHardware: () -> Unit,
    onSettings: () -> Unit,
    onThemeChange: (StudioThemeMode) -> Unit
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Developer controls", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                Text("Workspace actions and device configuration", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        Surface(
            Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("ACTIVE WORKSPACE", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
                Text(projectName, style = MaterialTheme.typography.titleLarge)
                Text("Target: $targetId", style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onNewProject, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("New project")
                    }
                    Button(onClick = onEditor, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("Open editor")
                    }
                }
            }
        }
        Text("DEVELOPMENT", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MoreActionCard("Hardware", "$deviceCount USB device(s)", onHardware, Modifier.weight(1f))
            MoreActionCard("Libraries", "$installedLibraryCount installed", onLibraries, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MoreActionCard("Diagnostics", "Compiler & SDK checks", onTools, Modifier.weight(1f))
            MoreActionCard("Settings", "App preferences", onSettings, Modifier.weight(1f))
        }
        Surface(
            Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SYSTEM STATUS", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                MoreStatusRow("Projects", projectCount.toString())
                MoreStatusRow("USB devices", deviceCount.toString())
                MoreStatusRow("Build", buildStatus)
                HorizontalDivider()
                Text("Compiler environment", style = MaterialTheme.typography.titleSmall)
                SelectionContainer {
                    Text(toolchainStatus, style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = onTools, modifier = Modifier.fillMaxWidth()) {
                    Text("Open diagnostics")
                }
            }
        }
        Surface(
            Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("APPEARANCE", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text("Interface theme", style = MaterialTheme.typography.titleSmall)
                listOf(
                    StudioThemeMode.SYSTEM to "System",
                    StudioThemeMode.LIGHT to "Light",
                    StudioThemeMode.DARK to "Dark"
                ).forEach { (mode, label) ->
                    Row(Modifier.fillMaxWidth().clickable { onThemeChange(mode) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        RadioButton(selected = themeMode == mode, onClick = { onThemeChange(mode) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreActionCard(title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Open", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun MoreStatusRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun StudioSettingsScreen(modifier: Modifier, themeMode: StudioThemeMode, onThemeChange: (StudioThemeMode) -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Text("Choose the interface theme.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listOf(StudioThemeMode.SYSTEM to "Follow system", StudioThemeMode.LIGHT to "Light", StudioThemeMode.DARK to "Dark").forEach { pair ->
            val selected = themeMode == pair.first
            Surface(Modifier.fillMaxWidth(), color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(pair.second, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    RadioButton(selected = selected, onClick = { onThemeChange(pair.first) })
                }
            }
        }
        HorizontalDivider()
        Text("CH32 Studio", style = MaterialTheme.typography.titleMedium)
        Text("Compiler, project data, USB programmer and installed libraries are managed locally on this device.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun ToolsScreen(modifier: Modifier, status: String, testOutput: String, testStatus: String, running: Boolean, onCheck: () -> Unit, onRun: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Diagnostics", style = MaterialTheme.typography.headlineMedium)
        Text("Validate the native compiler and SDK environment.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(Modifier.fillMaxWidth(), color = Color(0xFF101820), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("TOOLCHAIN STATUS", Modifier.weight(1f), color = Color(0xFF63D7C2), style = MaterialTheme.typography.labelSmall)
                    Text(if (running) "RUNNING" else if (status.contains("failed", true) || status.contains("error", true)) "ERROR" else "READY",
                        color = Color(0xFFB8CBD3), style = MaterialTheme.typography.labelSmall)
                }
                SelectionContainer { Text(status, fontFamily = FontFamily.Monospace, color = Color(0xFFD7E3EA),
                    style = MaterialTheme.typography.bodySmall) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCheck, enabled = !running, modifier = Modifier.weight(1f)) { Text("Check package") }
            Button(onClick = onRun, enabled = !running, modifier = Modifier.weight(1f)) { Text(if (running) "Running…" else "Run test") }
        }
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("LATEST TEST RESULT", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Surface(color = if (testStatus == "PASS") MaterialTheme.colorScheme.primaryContainer
                        else if (testStatus == "ERROR") MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(7.dp)) {
                        Text(testStatus, Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
                Surface(Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 280.dp),
                    color = Color(0xFF101820), shape = RoundedCornerShape(10.dp)) {
                    SelectionContainer {
                        Text(testOutput.ifBlank { "No test has been run yet. Run test to see its full output here." },
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(11.dp),
                            fontFamily = FontFamily.Monospace, color = Color(0xFFD7E3EA),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Build pipeline", style = MaterialTheme.typography.titleMedium)
                Text("The Android ARM64 compiler, RV32EC/ILP32E target ABI and offline CH32 SDK are checked locally. Firmware output includes ELF, Intel HEX and BIN. Flashing uses the separate WCH-LinkE integration.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
@Composable
private fun EmptyState(title: String, body: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
