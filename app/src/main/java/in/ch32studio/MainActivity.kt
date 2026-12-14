package com.ch32studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StudioTab { EDITOR, FILES, LIBRARIES, HARDWARE, TOOLS }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CH32StudioApp() }
    }
}

/**
 * Local, offline-first project storage. Each first-release project contains main.c.
 * Project files remain in app-private storage; SAF is used for import and export.
 */
private class ProjectStore(context: android.content.Context) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }

    fun listProjects(): List<String> =
        root.listFiles()
            ?.filter { it.isDirectory && File(it, "main.c").isFile }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()

    fun ensureDefaultProject(): String {
        val existing = listProjects()
        if (existing.isNotEmpty()) return existing.first()
        return createProject("CH32V003_Project") ?: "CH32V003_Project"
    }

    fun createProject(rawName: String): String? {
        val safeName = rawName.trim()
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(40)
        if (safeName.isBlank()) return null
        val directory = File(root, safeName)
        if (directory.exists() || !directory.mkdirs()) return null
        val starter = """
            #include <ch32v00x.h>

            int main(void) {
                // CH32V003F4P6 firmware
                while (1) {
                }
            }
        """.trimIndent() + "\n"
        if (!writeAtomically(File(directory, "main.c"), starter)) {
            directory.deleteRecursively()
            return null
        }
        return safeName
    }

    fun loadSource(project: String): String {
        val file = projectFile(project)
        return if (file.isFile) file.readText() else ""
    }

    fun saveSource(project: String, source: String): Boolean =
        writeAtomically(projectFile(project), source)

    private fun projectFile(project: String): File {
        val safeName = project.trim()
        require(safeName.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { "Invalid project name." }
        val directory = File(root, safeName).canonicalFile
        require(directory.parentFile == root.canonicalFile) { "Project path is outside project storage." }
        return File(directory, "main.c")
    }

    private fun writeAtomically(target: File, value: String): Boolean {
        return try {
            val temporary = File(target.parentFile, target.name + ".tmp")
            java.io.FileOutputStream(temporary).use { stream ->
                stream.write(value.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temporary.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temporary.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CH32StudioApp() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val store = remember { ProjectStore(context) }
    val workspace = remember { WorkspaceRepository(context) }
    val libraryManager = remember { LibraryManager(context) }
    val usb = remember { UsbProbeRepository(context) }
    val toolchain = remember { ToolchainRunner(context) }
    val programmer = remember { WchLinkEProgrammer(usb) }
    val serialTransport = remember { WchLinkSerialTransport(usb) }
    val scope = rememberCoroutineScope()

    var serialSession by remember { mutableStateOf<WchLinkSerialTransport.Session?>(null) }
    var serialDeviceId by remember { mutableStateOf<Int?>(null) }
    var serialConnecting by remember { mutableStateOf(false) }
    var serialStatus by remember { mutableStateOf("Disconnected") }
    var serialBaudRate by remember { mutableStateOf(115200) }
    var serialLineEnding by remember { mutableStateOf("CRLF") }
    var serialCommand by remember { mutableStateOf("") }
    var serialLog by remember { mutableStateOf("") }

    var tab by remember { mutableStateOf(StudioTab.EDITOR) }
    var projectNames by remember { mutableStateOf(store.listProjects()) }
    var projectName by remember { mutableStateOf(store.ensureDefaultProject()) }
    var projectMenu by remember { mutableStateOf(false) }
    var newProjectDialog by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(store.loadSource(projectName)) }
    var editingFile by remember { mutableStateOf("main.c") }
    var libraryCatalog by remember { mutableStateOf(libraryManager.cachedCatalog()) }
    var installedLibraries by remember { mutableStateOf(libraryManager.installedLibraries()) }
    var libraryStatus by remember { mutableStateOf("Refresh the catalogue or import an offline .ch32lib package.") }
    var libraryBusy by remember { mutableStateOf(false) }
    var pendingImportDirectory by remember { mutableStateOf("") }
    var pendingExportPath by remember { mutableStateOf("") }
    var pendingLibraryExport by remember { mutableStateOf<Pair<String, String>?>(null) }
    var output by remember { mutableStateOf("CH32 Studio ready. Create or open a project to start.") }
    var outputStatus by remember { mutableStateOf("READY") }
    var devices by remember { mutableStateOf(usb.devices()) }
    var toolchainStatus by remember { mutableStateOf(toolchain.checkInstalled().output) }
    var probeRunning by remember { mutableStateOf(false) }
    var identifyingTarget by remember { mutableStateOf(false) }
    var identifiedTarget by remember { mutableStateOf<WchLinkEProgrammer.TargetIdentity?>(null) }
    var identifiedDevice by remember { mutableStateOf<android.hardware.usb.UsbDevice?>(null) }
    var flashConfirmation by remember { mutableStateOf(false) }
    var flashing by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(false) }
    var firmwareReady by remember { mutableStateOf(toolchain.verifyBuiltFirmware(projectName, source).success) }
    var lastBuiltProject by remember { mutableStateOf(projectName.takeIf { firmwareReady }) }

    LaunchedEffect(serialSession) {
        val activeSession = serialSession ?: return@LaunchedEffect
        while (isActive && serialSession === activeSession) {
            val chunk = try {
                withContext(Dispatchers.IO) { activeSession.readAvailable() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                serialStatus = "Disconnected: ${error.message ?: "USB read failed"}"
                runCatching { withContext(Dispatchers.IO) { activeSession.close() } }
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
    }

    DisposableEffect(serialSession) {
        val sessionToClose = serialSession
        onDispose {
            sessionToClose?.let { runCatching { it.close() } }
        }
    }

    fun report(message: String, status: String = "INFO") {
        output = (if (output.isBlank()) message else output + "\n\n" + message).takeLast(50000)
        outputStatus = status
    }

    val importSourceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error("Could not read the selected source file.")
                    }
                }
                imported.onSuccess { text ->
                    source = text
                    firmwareReady = false
                    lastBuiltProject = null
                    saving = true
                    val saved = withContext(Dispatchers.IO) { workspace.writeText(projectName, editingFile, text) }
                    saving = false
                    report(
                        if (saved) "Imported source into project '$projectName/$editingFile'."
                        else "Source imported into the editor, but could not be saved to project storage.",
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
                result.onSuccess { report("Source exported successfully.", "PASS") }
                    .onFailure { report("Export failed: ${it.message}", "ERROR") }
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

    val importWorkspaceFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                        ?.takeIf { it.isNotBlank() } ?: "imported.txt"
                    val input = context.contentResolver.openInputStream(uri) ?: error("Could not read selected file.")
                    workspace.importFile(projectName, pendingImportDirectory, name, input)
                }
            }
            result.onSuccess {
                firmwareReady = false
                lastBuiltProject = null
                projectNames = store.listProjects()
                report("Imported project file: $it", "PASS")
            }.onFailure { report("Project file import failed: ${it.message}", "ERROR") }
        }
    }

    val exportWorkspaceFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null && pendingExportPath.isNotBlank()) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val outputStream = context.contentResolver.openOutputStream(uri, "w")
                        ?: error("Could not open destination.")
                    workspace.exportFile(projectName, pendingExportPath, outputStream)
                }
            }
            result.onSuccess { report("Exported $pendingExportPath.", "PASS") }
                .onFailure { report("File export failed: ${it.message}", "ERROR") }
        }
    }

    val exportProjectArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val outputStream = context.contentResolver.openOutputStream(uri, "w")
                        ?: error("Could not open destination.")
                    workspace.exportProjectArchive(projectName, outputStream)
                }
            }
            result.onSuccess { report("Project '$projectName' exported as ZIP.", "PASS") }
                .onFailure { report("Project export failed: ${it.message}", "ERROR") }
        }
    }

    val importProjectArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = context.contentResolver.openInputStream(uri) ?: error("Could not read project archive.")
                    workspace.importProjectArchive(input)
                }
            }
            result.onSuccess { name ->
                projectNames = store.listProjects()
                projectName = name
                editingFile = "main.c"
                source = store.loadSource(name)
                firmwareReady = false
                lastBuiltProject = null
                report("Imported project '$name'.", "PASS")
            }.onFailure { report("Project import failed: ${it.message}", "ERROR") }
        }
    }

    val importOfflineLibraryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            libraryBusy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val input = context.contentResolver.openInputStream(uri)
                            ?: error("Could not read offline library package.")
                        libraryManager.importOffline(input)
                    }
                }
                result.onSuccess {
                    installedLibraries = libraryManager.installedLibraries()
                    libraryStatus = "Offline package installed: ${it.name} v${it.version}."
                    report(libraryStatus, "PASS")
                }.onFailure {
                    libraryStatus = "Offline install failed: ${it.message}"
                    report(libraryStatus, "ERROR")
                }
                libraryBusy = false
            }
        }
    }

    val exportOfflineLibraryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val selected = pendingLibraryExport
        if (uri != null && selected != null) {
            libraryBusy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val outputStream = context.contentResolver.openOutputStream(uri, "w")
                            ?: error("Could not open destination.")
                        libraryManager.exportOffline(selected.first, selected.second, outputStream)
                    }
                }
                result.onSuccess { report("Exported ${selected.first} v${selected.second} as offline package.", "PASS") }
                    .onFailure { report("Library export failed: ${it.message}", "ERROR") }
                libraryBusy = false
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

    LaunchedEffect(Unit) {
        libraryStatus = if (libraryCatalog.isEmpty()) "No cached catalogue. Tap Refresh while online."
            else "Loaded ${libraryCatalog.size} cached catalogue package(s)."
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFFC7A7FF),
            secondary = androidx.compose.ui.graphics.Color(0xFF9CCBFF),
            background = androidx.compose.ui.graphics.Color(0xFF111116),
            surface = androidx.compose.ui.graphics.Color(0xFF1B1B23),
            surfaceVariant = androidx.compose.ui.graphics.Color(0xFF292832)
        )
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("CH32 Studio", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "CH32V003F4P6  •  $projectName",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        AssistChip(
                            onClick = { tab = StudioTab.HARDWARE },
                            label = {
                                Text(if (devices.isEmpty()) "No probe" else "${devices.size} USB")
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == StudioTab.EDITOR,
                        onClick = { tab = StudioTab.EDITOR },
                        icon = { Icon(Icons.Default.Code, contentDescription = "Editor") },
                        label = { Text("Editor") }
                    )
                    NavigationBarItem(
                        selected = tab == StudioTab.FILES,
                        onClick = { tab = StudioTab.FILES },
                        icon = { Icon(Icons.Default.Folder, contentDescription = "Files") },
                        label = { Text("Files") }
                    )
                    NavigationBarItem(
                        selected = tab == StudioTab.LIBRARIES,
                        onClick = { tab = StudioTab.LIBRARIES },
                        icon = { Icon(Icons.Default.LibraryBooks, contentDescription = "Libraries") },
                        label = { Text("Libraries") }
                    )
                    NavigationBarItem(
                        selected = tab == StudioTab.HARDWARE,
                        onClick = { tab = StudioTab.HARDWARE },
                        icon = { Icon(Icons.Default.DeveloperBoard, contentDescription = "Hardware") },
                        label = { Text("Hardware") }
                    )
                    NavigationBarItem(
                        selected = tab == StudioTab.TOOLS,
                        onClick = { tab = StudioTab.TOOLS },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = "Tools") },
                        label = { Text("Tools") }
                    )
                }
            }
        ) { padding ->
            when (tab) {
                StudioTab.EDITOR -> EditorScreen(
                    modifier = Modifier.padding(padding),
                    projectName = projectName,
                    projectNames = projectNames,
                    projectMenuExpanded = projectMenu,
                    onProjectMenuChange = { projectMenu = it },
                    source = source,
                    editingFile = editingFile,
                    onSourceChange = { source = it; firmwareReady = false; lastBuiltProject = null },
                    output = output,
                    outputStatus = outputStatus,
                    saving = saving,
                    building = building,
                    firmwareReady = firmwareReady,
                    targetIdentified = identifiedTarget != null,
                    flashing = flashing,
                    onSelectProject = { name ->
                        projectName = name
                        editingFile = "main.c"
                        source = store.loadSource(name)
                        firmwareReady = toolchain.verifyBuiltFirmware(name, source).success
                        lastBuiltProject = name.takeIf { firmwareReady }
                        projectMenu = false
                        report("Opened project '$name'.", "INFO")
                    },
                    onNewProject = {
                        newProjectName = "CH32_Project"
                        newProjectDialog = true
                    },
                    onImport = { importSourceLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                    onSave = {
                        saving = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { workspace.writeText(projectName, editingFile, source) }
                            saving = false
                            if (saved) firmwareReady = false
                            report(
                                if (saved) "Saved $projectName/$editingFile."
                                else "Could not save project file.",
                                if (saved) "PASS" else "ERROR"
                            )
                        }
                    },
                    onExport = { exportSourceLauncher.launch(editingFile.substringAfterLast("/")) },
                    onCopySource = { clipboard.setText(AnnotatedString(source)); report("Source copied to clipboard.", "PASS") },
                    onExportHex = { exportHexLauncher.launch("firmware.hex") },
                    onExportBin = { exportBinLauncher.launch("firmware.bin") },
                    onBuild = {
                        if (editingFile != "main.c") {
                            report("Select main.c before building. Additional project .c files are compiled automatically.", "ERROR")
                        } else if (!workspace.writeText(projectName, "main.c", source)) {
                            report("Could not save main.c before build.", "ERROR")
                        } else {
                            building = true
                            firmwareReady = false
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        toolchain.buildProject(projectName, source)
                                    }
                                    val verified = if (result.success) {
                                        withContext(Dispatchers.IO) {
                                            toolchain.verifyBuiltFirmware(projectName, source)
                                        }
                                    } else null
                                    firmwareReady = result.success && verified?.success == true
                                    lastBuiltProject = if (firmwareReady) projectName else null
                                    report(
                                        if (result.success && verified?.success != true) {
                                            result.output + "\n" + (verified?.output ?: "Build verification failed.")
                                        } else result.output,
                                        if (firmwareReady) "PASS" else "ERROR"
                                    )
                                    toolchainStatus = toolchain.checkInstalled().output
                                } finally {
                                    building = false
                                }
                            }
                        }
                    },
                    onFlash = {
                        if (!firmwareReady || lastBuiltProject != projectName) {
                            report("Build the current project before flashing.", "ERROR")
                        } else if (identifiedTarget == null || identifiedDevice == null) {
                            report("Identify the CH32V003F4P6 target in Hardware before flashing.", "ERROR")
                        } else {
                            flashConfirmation = true
                        }
                    },
                    onCopyAllOutput = { clipboard.setText(AnnotatedString(output)) },
                    onClearOutput = { output = ""; outputStatus = "CLEARED" },
                    onExportOutput = { exportLogLauncher.launch("ch32-studio-output.txt") }
                )
                StudioTab.FILES -> ProjectFilesScreen(
                    modifier = Modifier.padding(padding),
                    projectName = projectName,
                    workspace = workspace,
                    onOpenFile = { path, text ->
                        editingFile = path
                        source = text
                        firmwareReady = false
                        lastBuiltProject = null
                        tab = StudioTab.EDITOR
                    },
                    onImportFile = { directory ->
                        pendingImportDirectory = directory
                        importWorkspaceFileLauncher.launch(arrayOf("*/*"))
                    },
                    onExportFile = { path ->
                        pendingExportPath = path
                        exportWorkspaceFileLauncher.launch(path.substringAfterLast("/"))
                    },
                    onExportProject = { exportProjectArchiveLauncher.launch("$projectName.zip") },
                    onImportProject = { importProjectArchiveLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    onChanged = {
                        projectNames = store.listProjects()
                        firmwareReady = false
                        lastBuiltProject = null
                    }
                )
                StudioTab.LIBRARIES -> LibraryManagerScreen(
                    modifier = Modifier.padding(padding),
                    catalog = libraryCatalog,
                    installed = installedLibraries,
                    status = libraryStatus,
                    busy = libraryBusy,
                    onRefresh = {
                        libraryBusy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { libraryManager.refreshCatalog() } }
                            result.onSuccess {
                                libraryCatalog = it
                                libraryStatus = "Catalogue loaded: ${it.size} package(s)."
                            }.onFailure {
                                libraryStatus = "Catalogue refresh failed: ${it.message}"
                            }
                            libraryBusy = false
                        }
                    },
                    onInstall = { id ->
                        libraryBusy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { libraryManager.installOnline(id) } }
                            result.onSuccess {
                                installedLibraries = libraryManager.installedLibraries()
                                libraryStatus = "Installed ${it.name} v${it.version}."
                                report(libraryStatus, "PASS")
                            }.onFailure {
                                libraryStatus = "Install failed: ${it.message}"
                                report(libraryStatus, "ERROR")
                            }
                            libraryBusy = false
                        }
                    },
                    onImportOffline = { importOfflineLibraryLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    onExportOffline = { id, version ->
                        pendingLibraryExport = id to version
                        exportOfflineLibraryLauncher.launch("$id-$version.ch32lib")
                    },
                    onAttach = { id ->
                        runCatching { libraryManager.attachToProject(id, workspace, projectName) }
                            .onSuccess {
                                firmwareReady = false
                                lastBuiltProject = null
                                report("Added library '$id' to project '$projectName'. Build to compile its C sources and use its headers.", "PASS")
                            }
                            .onFailure { report("Could not add library: ${it.message}", "ERROR") }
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
                            serialConnecting = false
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
                            devices = withContext(Dispatchers.IO) { usb.devices() }
                            report("USB scan complete: ${devices.size} device(s) found.", "INFO")
                            scanning = false
                        }
                    },
                    onRequestPermission = { device ->
                        identifiedTarget = null
                        identifiedDevice = null
                        usb.requestPermission(device) { granted ->
                            devices = usb.devices()
                            report(
                                if (granted) "Android USB permission granted. Identify the target to verify WCH-LinkE communication."
                                else "Android USB permission denied or unavailable.",
                                if (granted) "PASS" else "ERROR"
                            )
                        }
                    },
                    identifyingTarget = identifyingTarget,
                    targetIdentity = identifiedTarget,
                    onIdentifyTarget = { device ->
                        identifyingTarget = true
                        identifiedTarget = null
                        identifiedDevice = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                programmer.identify(device)
                            }
                            if (result.success && result.target != null) {
                                identifiedTarget = result.target
                                identifiedDevice = device
                                report(result.message, "PASS")
                            } else {
                                report(result.message, "ERROR")
                            }
                            devices = withContext(Dispatchers.IO) { usb.devices() }
                            identifyingTarget = false
                        }
                    }
                )
                StudioTab.TOOLS -> ToolsScreen(
                    modifier = Modifier.padding(padding),
                    status = toolchainStatus,
                    running = probeRunning,
                    onCheck = { toolchainStatus = toolchain.checkInstalled().output },
                    onRun = {
                        probeRunning = true
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) { toolchain.runHostProbe() }
                                report(result.output, if (result.success) "PASS" else "ERROR")
                                toolchainStatus = toolchain.checkInstalled().output
                            } finally {
                                probeRunning = false
                            }
                        }
                    }
                )
            }
        }

        if (flashConfirmation) {
            val targetSnapshot = identifiedTarget
            val deviceSnapshot = identifiedDevice
            AlertDialog(
                onDismissRequest = { if (!flashing) flashConfirmation = false },
                title = { Text("Confirm firmware flash") },
                text = {
                    Text(
                        "This will program the current BIN to CH32V003F4P6 at 0x08000000. " +
                            "Code Flash may be erased/rewritten. Keep the programmer, target and phone connected. " +
                            "The app will refuse mismatched or protected targets, then read back and compare the firmware.\n\n" +
                            "Target: ${targetSnapshot?.partName ?: "not identified"}\n" +
                            "Chip ID: 0x${targetSnapshot?.chipId?.toString(16)?.padStart(8, '0') ?: "unknown"}\n" +
                            "Project: $projectName"
                    )
                },
                confirmButton = {
                    Button(
                        enabled = !flashing && targetSnapshot != null && deviceSnapshot != null,
                        onClick = {
                            val device = deviceSnapshot
                            val target = targetSnapshot
                            val projectSnapshot = projectName
                            val sourceSnapshot = source
                            if (device != null && target != null) {
                                flashConfirmation = false
                                flashing = true
                                scope.launch {
                                    val outcome = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val verification = toolchain.verifyBuiltFirmware(projectSnapshot, sourceSnapshot)
                                            if (!verification.success) {
                                                WchLinkEProgrammer.Outcome(false, verification.output)
                                            } else {
                                                val bin = File(context.filesDir, "build/$projectSnapshot/firmware.bin")
                                                require(bin.isFile && bin.length() in 1..(16L * 1024L)) {
                                                    "Verified firmware BIN is missing or outside the 16 KB Flash limit."
                                                }
                                                programmer.flash(device, target, bin.readBytes())
                                            }
                                        }.getOrElse {
                                            WchLinkEProgrammer.Outcome(false, "Flash preparation failed: ${it.message}")
                                        }
                                    }
                                    report(outcome.message, if (outcome.success) "PASS" else "ERROR")
                                    flashing = false
                                }
                            }
                        }
                    ) { Text(if (flashing) "Flashing…" else "Flash and verify") }
                },
                dismissButton = {
                    TextButton(
                        enabled = !flashing,
                        onClick = { flashConfirmation = false }
                    ) { Text("Cancel") }
                }
            )
        }

        if (newProjectDialog) {
            AlertDialog(
                onDismissRequest = { newProjectDialog = false },
                title = { Text("Create project") },
                text = {
                    OutlinedTextField(
                        value = newProjectName,
                        onValueChange = { newProjectName = it },
                        singleLine = true,
                        label = { Text("Project name") },
                        supportingText = { Text("Letters, numbers, underscore and hyphen") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val created = store.createProject(newProjectName)
                        if (created == null) {
                            report("Project name is invalid or already exists.", "ERROR")
                        } else {
                            projectNames = store.listProjects()
                            projectName = created
                            editingFile = "main.c"
                            source = store.loadSource(created)
                            firmwareReady = false
                            lastBuiltProject = null
                            report("Created project '$created'.", "PASS")
                        }
                        newProjectDialog = false
                    }) { Text("Create") }
                },
                dismissButton = {
                    TextButton(onClick = { newProjectDialog = false }) { Text("Cancel") }
                }
            )
        }
    }
}

@Composable
private fun EditorScreen(
    modifier: Modifier,
    projectName: String,
    projectNames: List<String>,
    projectMenuExpanded: Boolean,
    onProjectMenuChange: (Boolean) -> Unit,
    source: String,
    editingFile: String,
    onSourceChange: (String) -> Unit,
    output: String,
    outputStatus: String,
    saving: Boolean,
    building: Boolean,
    firmwareReady: Boolean,
    targetIdentified: Boolean,
    flashing: Boolean,
    onSelectProject: (String) -> Unit,
    onNewProject: () -> Unit,
    onImport: () -> Unit,
    onSave: () -> Unit,
    onExport: () -> Unit,
    onCopySource: () -> Unit,
    onExportHex: () -> Unit,
    onExportBin: () -> Unit,
    onBuild: () -> Unit,
    onFlash: () -> Unit,
    onCopyAllOutput: () -> Unit,
    onClearOutput: () -> Unit,
    onExportOutput: () -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Project", style = MaterialTheme.typography.titleMedium)
                Text("Local workspace", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                OutlinedButton(onClick = { onProjectMenuChange(true) }) {
                    Text(projectName)
                    Text("  ▾")
                }
                DropdownMenu(
                    expanded = projectMenuExpanded,
                    onDismissRequest = { onProjectMenuChange(false) }
                ) {
                    projectNames.forEach { name ->
                        DropdownMenuItem(
                            text = { Text(name) },
                            onClick = { onSelectProject(name) }
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TextButton(onClick = onNewProject) { Text("New") }
            TextButton(onClick = onImport) { Text("Open file") }
            TextButton(onClick = onSave, enabled = !saving) { Text(if (saving) "Saving…" else "Save") }
            TextButton(onClick = onExport) { Text("Export C") }
            TextButton(onClick = onCopySource) { Text("Copy code") }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(editingFile, style = MaterialTheme.typography.titleMedium)
                Text("Source file  •  ${source.lineSequence().count()} lines  •  ${source.length} chars",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AssistChip(onClick = {}, label = { Text("CH32V003") })
        }

        OutlinedTextField(
            value = source,
            onValueChange = onSourceChange,
            enabled = !flashing,
            modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp, max = 440.dp),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            label = { Text(editingFile) },
            placeholder = { Text("Edit project source…") },
            supportingText = { Text("Source is saved locally inside the app workspace.") }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onBuild,
                enabled = editingFile == "main.c" && !building && !saving && !flashing,
                modifier = Modifier.weight(1f)
            ) { Text(if (building) "Building…" else "Build") }
            OutlinedButton(
                onClick = onFlash,
                enabled = firmwareReady && targetIdentified && !building && !saving && !flashing,
                modifier = Modifier.weight(1f)
            ) { Text(if (flashing) "Flashing…" else "Flash firmware") }
        }
        Text(
            when {
                !firmwareReady -> "Build current source to prepare verified firmware."
                !targetIdentified -> "Identify the WCH-LinkE target in Hardware to enable flashing."
                else -> "Ready: source and BIN integrity verified; CH32V003F4P6 target identified."
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (firmwareReady) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onExportHex, modifier = Modifier.weight(1f)) {
                    Text("Export HEX")
                }
                OutlinedButton(onClick = onExportBin, modifier = Modifier.weight(1f)) {
                    Text("Export BIN")
                }
            }
        }

        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Output console", style = MaterialTheme.typography.titleMedium)
                Text(outputStatus, style = MaterialTheme.typography.labelSmall,
                    color = when (outputStatus) {
                        "PASS" -> MaterialTheme.colorScheme.tertiary
                        "ERROR" -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    })
            }
            TextButton(onClick = onCopyAllOutput, enabled = output.isNotEmpty()) { Text("Copy all") }
            TextButton(onClick = onExportOutput, enabled = output.isNotEmpty()) { Text("Export") }
            TextButton(onClick = onClearOutput, enabled = output.isNotEmpty()) { Text("Clear") }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 230.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.large
        ) {
            if (output.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.CenterStart) {
                    Text("Output will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                SelectionContainer {
                    Text(
                        output,
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        Text(
            "Long-press to select and copy part of the output. Copy all copies the complete console.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HardwareScreen(
    modifier: Modifier,
    devices: List<UsbProbeRepository.DeviceInfo>,
    scanning: Boolean,
    identifyingTarget: Boolean,
    targetIdentity: WchLinkEProgrammer.TargetIdentity?,
    serialCapableDeviceIds: Set<Int>,
    serialDeviceId: Int?,
    serialConnecting: Boolean,
    serialConnected: Boolean,
    serialStatus: String,
    serialBaudRate: Int,
    serialLineEnding: String,
    serialCommand: String,
    serialLog: String,
    serialPortDescription: String,
    onScan: () -> Unit,
    onRequestPermission: (android.hardware.usb.UsbDevice) -> Unit,
    onIdentifyTarget: (android.hardware.usb.UsbDevice) -> Unit,
    onSerialConnect: (android.hardware.usb.UsbDevice) -> Unit,
    onSerialDisconnect: () -> Unit,
    onSerialBaudChange: (Int) -> Unit,
    onSerialLineEndingChange: (String) -> Unit,
    onSerialCommandChange: (String) -> Unit,
    onSerialSend: (String) -> Unit,
    onSerialClear: () -> Unit,
    onSerialCopy: () -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Hardware", style = MaterialTheme.typography.headlineSmall)

        // Keep every connection/target status display together at the top.
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Connection overview", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HardwareMetric(
                        modifier = Modifier.weight(1f),
                        label = "USB devices",
                        value = devices.size.toString()
                    )
                    HardwareMetric(
                        modifier = Modifier.weight(1f),
                        label = "Permission",
                        value = if (devices.any { it.hasPermission }) "Granted" else "Needed"
                    )
                    HardwareMetric(
                        modifier = Modifier.weight(1f),
                        label = "Target",
                        value = if (targetIdentity != null) "Identified" else "Unknown"
                    )
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("MCU", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        targetIdentity?.partName ?: "Not identified",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (targetIdentity != null) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (targetIdentity != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Chip ID", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "0x${targetIdentity.chipId.toString(16).padStart(8, '0')}",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Serial port", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        when {
                            serialConnected -> "Connected"
                            serialConnecting -> "Connecting…"
                            else -> "Disconnected"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (serialConnected) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    serialStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (serialStatus.contains("failed", true) || serialStatus.contains("error", true))
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text("USB devices", style = MaterialTheme.typography.titleMedium)
        Text(
            "Connect WCH-LinkE through USB-C OTG. The programmer interface and CDC serial interface are handled separately.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Button(onClick = onScan, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
            Text(if (scanning) "Scanning…" else "Scan USB devices")
        }

        if (devices.isEmpty()) {
            EmptyState(
                title = "No USB device detected",
                body = "Check the OTG adapter, cable and programmer power. Then scan again."
            )
        } else {
            devices.forEach { item ->
                val hasSerial = item.device.deviceId in serialCapableDeviceIds
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(item.device.productName ?: "USB device", style = MaterialTheme.typography.titleMedium)
                        SelectionContainer {
                            Text(item.displayName, style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace)
                        }
                        SelectionContainer {
                            Text(item.interfaceDetails, style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (item.hasPermission) "Permission granted" else "Permission required",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (item.hasPermission) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!item.hasPermission) {
                                Button(onClick = { onRequestPermission(item.device) }) {
                                    Text("Grant access")
                                }
                            } else if (item.device.vendorId == 0x1a86 && item.device.productId == 0x8010) {
                                OutlinedButton(
                                    onClick = { onIdentifyTarget(item.device) },
                                    enabled = !identifyingTarget
                                ) {
                                    Text(if (identifyingTarget) "Identifying…" else "Identify target")
                                }
                            }
                        }
                        if (hasSerial) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "CDC-ACM serial interface detected",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                if (serialDeviceId == item.device.deviceId && serialConnected) {
                                    OutlinedButton(onClick = onSerialDisconnect) { Text("Disconnect") }
                                } else {
                                    Button(
                                        onClick = { onSerialConnect(item.device) },
                                        enabled = item.hasPermission && !serialConnecting
                                    ) { Text(if (serialConnecting) "Opening…" else "Connect serial") }
                                }
                            }
                        }
                        if (targetIdentity?.deviceId == item.device.deviceId) {
                            Text(
                                "Verified target: ${targetIdentity.partName} • Chip ID 0x${targetIdentity.chipId.toString(16).padStart(8, '0')}",
                                color = MaterialTheme.colorScheme.tertiary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider()
        SerialMonitorCard(
            connected = serialConnected,
            connecting = serialConnecting,
            status = serialStatus,
            portDescription = serialPortDescription,
            baudRate = serialBaudRate,
            lineEnding = serialLineEnding,
            command = serialCommand,
            log = serialLog,
            onBaudChange = onSerialBaudChange,
            onLineEndingChange = onSerialLineEndingChange,
            onCommandChange = onSerialCommandChange,
            onSend = onSerialSend,
            onClear = onSerialClear,
            onCopy = onSerialCopy
        )

        EmptyState(
            title = "WCH-LinkE programmer",
            body = "The WCH-LinkE programming interface is independent from the CDC serial interface. Flashing is available for the currently supported target only; serial UART data requires the MCU's UART TX/RX pins to be wired to the probe's serial pins."
        )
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
    connected: Boolean,
    connecting: Boolean,
    status: String,
    portDescription: String,
    baudRate: Int,
    lineEnding: String,
    command: String,
    log: String,
    onBaudChange: (Int) -> Unit,
    onLineEndingChange: (String) -> Unit,
    onCommandChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onClear: () -> Unit,
    onCopy: () -> Unit
) {
    val scroll = rememberScrollState()
    var baudMenuExpanded by remember { mutableStateOf(false) }
    var endingMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(log) {
        if (log.isNotEmpty()) scroll.animateScrollTo(scroll.maxValue)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Serial monitor", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (connected) "USB CDC-ACM • 8 data bits • no parity • 1 stop bit"
                        else "USB CDC-ACM UART console",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AssistChip(
                    onClick = {},
                    label = { Text(if (connected) "LIVE" else if (connecting) "OPENING" else "OFFLINE") }
                )
            }

            if (portDescription.isNotBlank()) {
                Text(portDescription, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    OutlinedButton(onClick = { baudMenuExpanded = true }) {
                        Text("$baudRate baud")
                    }
                    DropdownMenu(
                        expanded = baudMenuExpanded,
                        onDismissRequest = { baudMenuExpanded = false }
                    ) {
                        WchLinkSerialTransport.SUPPORTED_BAUD_RATES.forEach { rate ->
                            DropdownMenuItem(
                                text = { Text("$rate baud") },
                                onClick = {
                                    baudMenuExpanded = false
                                    onBaudChange(rate)
                                }
                            )
                        }
                    }
                }
                Text("8-N-1", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCopy, enabled = log.isNotEmpty()) { Text("Copy") }
                TextButton(onClick = onClear, enabled = log.isNotEmpty()) { Text("Clear") }
            }

            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 280.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium
            ) {
                if (log.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            if (connected) "Waiting for serial data…" else "Connect a CDC-ACM device to start monitoring.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    SelectionContainer {
                        Text(
                            log,
                            modifier = Modifier.fillMaxWidth().verticalScroll(scroll).padding(12.dp),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            Text("Command console", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = command,
                    onValueChange = onCommandChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = connected,
                    label = { Text("Send command") },
                    placeholder = { Text("Enter UART text…") }
                )
                Button(
                    onClick = { onSend(command) },
                    enabled = connected && command.isNotEmpty()
                ) { Text("Send") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Line ending", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box {
                    OutlinedButton(onClick = { endingMenuExpanded = true }) {
                        Text(lineEnding)
                    }
                    DropdownMenu(
                        expanded = endingMenuExpanded,
                        onDismissRequest = { endingMenuExpanded = false }
                    ) {
                        listOf("CRLF", "LF", "CR", "None").forEach { ending ->
                            DropdownMenuItem(
                                text = { Text(ending) },
                                onClick = {
                                    endingMenuExpanded = false
                                    onLineEndingChange(ending)
                                }
                            )
                        }
                    }
                }
            }
            Text(
                status,
                style = MaterialTheme.typography.labelSmall,
                color = if (status.contains("failed", true) || status.contains("error", true))
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ToolsScreen(
    modifier: Modifier,
    status: String,
    running: Boolean,
    onCheck: () -> Unit,
    onRun: () -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Native toolchain", style = MaterialTheme.typography.headlineSmall)
        Text("Checks the Android ARM64 compiler, target ABI and offline CH32V003 SDK.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Package status", style = MaterialTheme.typography.titleMedium)
                SelectionContainer {
                    Text(status, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCheck, modifier = Modifier.weight(1f)) { Text("Check package") }
                    Button(onClick = onRun, enabled = !running, modifier = Modifier.weight(1f)) {
                        Text(if (running) "Running…" else "Run test")
                    }
                }
            }
        }
        EmptyState(
            title = "Offline build pipeline",
            body = "The app verifies its bundled compiler and RV32EC/ILP32E support, extracts checksum-verified SDK/runtime data, then builds ELF, Intel HEX and BIN locally. Flashing requires the separate WCH-LinkE integration."
        )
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
