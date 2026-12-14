package com.ch32studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun WorkspaceScreen(
    modifier: Modifier = Modifier,
    projectName: String,
    currentDirectory: String,
    entries: List<ProjectStore.Entry>,
    onNavigate: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    var dialogType by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var deleteEntry by remember { mutableStateOf<ProjectStore.Entry?>(null) }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(projectName, style = MaterialTheme.typography.titleLarge)
            Text(
                if (currentDirectory.isBlank()) "/" else "/" + currentDirectory,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                newName = ""
                dialogType = "file"
            }) {
                Icon(Icons.Default.InsertDriveFile, contentDescription = null)
                Text(" New file")
            }
            OutlinedButton(onClick = {
                newName = ""
                dialogType = "folder"
            }) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null)
                Text(" New folder")
            }
            if (currentDirectory.isNotBlank()) {
                TextButton(onClick = {
                    onNavigate(currentDirectory.substringBeforeLast('/', ""))
                }) {
                    Text("Up")
                }
            }
        }

        if (entries.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("This folder is empty", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Create a file or folder here. C and header files can be opened in the editor.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(entries, key = { it.path }) { entry ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                            ) {
                                Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (entry.isDirectory) "Folder" else formatFileSize(entry.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = {
                                if (entry.isDirectory) onNavigate(entry.path) else onOpenFile(entry.path)
                            }) {
                                Text(if (entry.isDirectory) "Open" else "Edit")
                            }
                            IconButton(onClick = { deleteEntry = entry }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete")
                            }
                        }
                    }
                }
            }
        }
    }

    if (dialogType.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { dialogType = "" },
            title = { Text(if (dialogType == "folder") "Create folder" else "Create file") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("Name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        if (dialogType == "folder") onCreateFolder(newName.trim())
                        else onCreateFile(newName.trim())
                    }
                    dialogType = ""
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { dialogType = "" }) { Text("Cancel") }
            }
        )
    }

    val pendingDelete = deleteEntry
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteEntry = null },
            title = { Text("Delete " + pendingDelete.name + "?") },
            text = { Text("This permanently deletes the selected file or folder from this project.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(pendingDelete.path)
                    deleteEntry = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteEntry = null }) { Text("Cancel") }
            }
        )
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 1024 -> bytes.toString() + " B"
    bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}
