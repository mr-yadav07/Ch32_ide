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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    packages: List<LibraryManager.LibraryItem>,
    status: String,
    refreshing: Boolean,
    busyPackageId: String?,
    onRefreshOnline: () -> Unit,
    onInstallOffline: (String) -> Unit,
    onInstallOnline: (String) -> Unit,
    onUninstall: (String) -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Library Manager", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Install libraries from the offline bundle or the online registry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (refreshing) {
                CircularProgressIndicator()
            } else {
                OutlinedButton(onClick = onRefreshOnline) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                    Text(" Refresh")
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Registry status", style = MaterialTheme.typography.labelLarge)
                Text(status, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (packages.isEmpty()) {
            Text("No libraries are available yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(packages, key = { it.id }) { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.LibraryBooks, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                                    Text(item.id + " • v" + item.availableVersion,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (item.installed) {
                                    AssistChip(onClick = {}, label = {
                                        Text("Installed " + (item.installedVersion ?: ""))
                                    })
                                }
                            }
                            Text(item.description, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (item.offlineAvailable && !item.installed) {
                                    OutlinedButton(
                                        onClick = { onInstallOffline(item.id) },
                                        enabled = busyPackageId == null
                                    ) { Text(if (busyPackageId == item.id) "Installing…" else "Install offline") }
                                }
                                if (item.onlineAvailable && (!item.installed || item.installedVersion != item.availableVersion)) {
                                    Button(
                                        onClick = { onInstallOnline(item.id) },
                                        enabled = busyPackageId == null && !refreshing
                                    ) { Text(if (busyPackageId == item.id) "Installing…" else "Install online") }
                                }
                                if (item.installed) {
                                    TextButton(
                                        onClick = { onUninstall(item.id) },
                                        enabled = busyPackageId == null
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = null)
                                        Text(" Remove")
                                    }
                                }
                            }
                            if (item.installed) {
                                Text(
                                    "Installed packages are added to the C/C++ include and source search paths.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            "Online packages are accepted only from the pinned GitHub raw-content registry and are SHA-256 checked before installation.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
