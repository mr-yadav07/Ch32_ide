package com.ch32studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ProjectFilesScreen(
    modifier: Modifier,
    projectName: String,
    workspace: WorkspaceRepository,
    onOpenFile: (String, String) -> Unit,
    onImportFile: (String) -> Unit,
    onExportFile: (String) -> Unit,
    onExportProject: () -> Unit,
    onImportProject: () -> Unit,
    onChanged: () -> Unit
) {
    var currentPath by remember(projectName) { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var createDialog by remember { mutableStateOf(false) }
    var createFolder by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    val entries = remember(projectName, currentPath, refresh) {
        runCatching { workspace.listEntries(projectName, currentPath) }.getOrElse {
            message = it.message ?: "Could not list project files."
            emptyList()
        }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Project files", style = MaterialTheme.typography.headlineSmall)
        Text(projectName + if (currentPath.isBlank()) " /" else " /$currentPath",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = {
                currentPath = currentPath.substringBeforeLast('/', "").let { if (it == currentPath) "" else it }
                refresh++
                message = ""
            }, enabled = currentPath.isNotBlank()) { Text("Up") }
            OutlinedButton(onClick = { createFolder = false; newName = ""; createDialog = true }) { Text("New file") }
            OutlinedButton(onClick = { createFolder = true; newName = ""; createDialog = true }) { Text("New folder") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { onImportFile(currentPath) }, modifier = Modifier.weight(1f)) { Text("Import file") }
            OutlinedButton(onClick = onExportProject, modifier = Modifier.weight(1f)) { Text("Export ZIP") }
        }
        OutlinedButton(onClick = onImportProject, modifier = Modifier.fillMaxWidth()) { Text("Import project ZIP") }
        if (message.isNotBlank()) {
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (entries.isEmpty()) Text("This folder is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        entries.forEach { entry ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.fillMaxWidth().clickable {
                        if (entry.isDirectory) {
                            currentPath = entry.relativePath
                            refresh++
                        } else {
                            runCatching { workspace.readText(projectName, entry.relativePath) }
                                .onSuccess { onOpenFile(entry.relativePath, it) }
                                .onFailure { message = it.message ?: "Could not open file." }
                        }
                    }) {
                        Text((if (entry.isDirectory) "Folder: " else "File: ") + entry.name,
                            style = MaterialTheme.typography.titleSmall)
                        Text(if (entry.isDirectory) "Open folder" else "\${entry.size} bytes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!entry.isDirectory) {
                            TextButton(onClick = {
                                runCatching { workspace.readText(projectName, entry.relativePath) }
                                    .onSuccess { onOpenFile(entry.relativePath, it) }
                                    .onFailure { message = it.message ?: "Could not open file." }
                            }) { Text("Open") }
                            TextButton(onClick = { onExportFile(entry.relativePath) }) { Text("Export") }
                        }
                        TextButton(onClick = { newName = entry.name; renameTarget = entry.relativePath }) { Text("Rename") }
                        TextButton(onClick = { deleteTarget = entry.relativePath }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        Text("Project files are stored in app-private storage. Android document pickers are used for import and export.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (createDialog) {
        AlertDialog(
            onDismissRequest = { createDialog = false },
            title = { Text(if (createFolder) "Create folder" else "Create file") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Name") }) },
            confirmButton = {
                TextButton(onClick = {
                    runCatching {
                        val path = listOf(currentPath, newName).filter { it.isNotBlank() }.joinToString("/")
                        if (createFolder) workspace.createFolder(projectName, path) else workspace.createFile(projectName, path)
                    }.onSuccess { refresh++; onChanged(); message = "" }
                        .onFailure { message = it.message ?: "Create failed." }
                    createDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { createDialog = false }) { Text("Cancel") } }
        )
    }
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }) },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { workspace.rename(projectName, target, newName) }
                        .onSuccess { refresh++; onChanged(); message = "" }
                        .onFailure { message = it.message ?: "Rename failed." }
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete item?") },
            text = { Text("This permanently deletes '$target' from the project.") },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { workspace.delete(projectName, target) }
                        .onSuccess { refresh++; onChanged(); message = "" }
                        .onFailure { message = it.message ?: "Delete failed." }
                    deleteTarget = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun LibraryManagerScreen(
    modifier: Modifier,
    catalog: List<LibraryManager.LibraryPackage>,
    installed: List<LibraryManager.InstalledLibrary>,
    status: String,
    busy: Boolean,
    onRefresh: () -> Unit,
    onInstall: (String) -> Unit,
    onImportOffline: () -> Unit,
    onExportOffline: (String, String) -> Unit,
    onAttach: (String) -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Library manager", style = MaterialTheme.typography.headlineSmall)
        Text("Install C/C++ libraries online or import checksum-verified .ch32lib packages for offline use.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRefresh, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Refresh catalogue") }
            OutlinedButton(onClick = onImportOffline, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Import offline") }
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Available libraries", style = MaterialTheme.typography.titleMedium)
        if (catalog.isEmpty()) Text("No catalogue packages loaded. Refresh while online or import an offline package.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        catalog.forEach { item ->
            val present = installed.any { it.id == item.id && it.version == item.version }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.name, style = MaterialTheme.typography.titleSmall)
                    Text("\${item.id} • v\${item.version}", style = MaterialTheme.typography.labelSmall)
                    Text(item.description, style = MaterialTheme.typography.bodySmall)
                    Text("\${item.files.size} source/header/documentation files",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { onInstall(item.id) }, enabled = !busy && !present) {
                        Text(if (present) "Installed" else "Install online")
                    }
                }
            }
        }
        Text("Installed libraries", style = MaterialTheme.typography.titleMedium)
        if (installed.isEmpty()) Text("No libraries installed yet.")
        installed.forEach { item ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.name, style = MaterialTheme.typography.titleSmall)
                    Text("\${item.id} • v\${item.version} • \${item.fileCount} files",
                        style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onAttach(item.id) }, enabled = !busy) { Text("Add to project") }
                        TextButton(onClick = { onExportOffline(item.id, item.version) }, enabled = !busy) {
                            Text("Export .ch32lib")
                        }
                    }
                }
            }
        }
        Text("Packages contain source, headers and documentation only. They are never executed. Every installed file is SHA-256 verified.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
