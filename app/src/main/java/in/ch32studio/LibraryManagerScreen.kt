package com.ch32studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun LibraryManagerScreen(
    offlineCatalog: List<LibraryPackage>,
    onlineCatalog: List<LibraryPackage>,
    installed: List<LibraryPackage>,
    busy: Boolean,
    status: String,
    onRefresh: () -> Unit,
    onImportOffline: () -> Unit,
    onInstallOffline: (String) -> Unit,
    onInstallOnline: (String) -> Unit,
    onUninstall: (String) -> Unit
) {
    val offlineById = offlineCatalog.associateBy { it.id }
    val onlineById = onlineCatalog.associateBy { it.id }
    val installedById = installed.associateBy { it.id }
    val packages = (offlineCatalog + onlineCatalog + installed)
        .associateBy { it.id }.values.sortedBy { it.name.lowercase() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Library Manager", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Install libraries into the shared offline store. The build system adds compatible installed headers and C sources automatically.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Package sources", style = MaterialTheme.typography.titleMedium)
                Text("Offline packages ship inside the APK. Online packages come from the HTTPS catalogue and are checked against SHA-256 before installation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (busy) "Working…" else status, Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall)
                    Button(onClick = onRefresh, enabled = !busy) { Text("Refresh online") }
                }
                OutlinedButton(onClick = onImportOffline, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Import offline library ZIP")
                }
            }
        }
        Text("Available packages", style = MaterialTheme.typography.titleMedium)
        if (packages.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Text("No packages loaded. Refresh the online catalogue or check the bundled offline index.",
                    Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        packages.forEach { pkg ->
            val isInstalled = installedById.containsKey(pkg.id)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(pkg.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(if (isInstalled) "INSTALLED" else "AVAILABLE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isInstalled) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${pkg.id} • v${pkg.version} • ${pkg.license}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (pkg.description.isNotBlank()) Text(pkg.description, style = MaterialTheme.typography.bodySmall)
                    Text("Targets: ${pkg.targets.joinToString()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()
                    if (isInstalled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onUninstall(pkg.id) }, enabled = !busy) {
                                Text("Uninstall")
                            }
                            Spacer(Modifier.weight(1f))
                            Text("Shared library store", style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.align(Alignment.CenterVertically),
                                color = MaterialTheme.colorScheme.tertiary)
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (offlineById.containsKey(pkg.id)) {
                                OutlinedButton(onClick = { onInstallOffline(pkg.id) }, enabled = !busy) {
                                    Text("Install offline")
                                }
                            }
                            if (onlineById.containsKey(pkg.id)) {
                                Button(onClick = { onInstallOnline(pkg.id) }, enabled = !busy) {
                                    Text("Install online")
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(
            "Installed packages are stored under the app-private library directory. Projects use compatible installed packages during the next build.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
