package com.ch32studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf(0) }
    val offlineById = offlineCatalog.associateBy { it.id }
    val onlineById = onlineCatalog.associateBy { it.id }
    val installedById = installed.associateBy { it.id }
    val packages = (offlineCatalog + onlineCatalog + installed)
        .associateBy { it.id }
        .values
        .filter { pkg ->
            val matchesQuery = query.isBlank() ||
                pkg.name.contains(query, true) ||
                pkg.id.contains(query, true) ||
                pkg.description.contains(query, true) ||
                pkg.targets.any { it.contains(query, true) }
            val matchesTab = when (selectedTab) {
                1 -> installedById.containsKey(pkg.id)
                2 -> !installedById.containsKey(pkg.id)
                else -> true
            }
            matchesQuery && matchesTab
        }
        .sortedBy { it.name.lowercase() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Libraries", style = MaterialTheme.typography.headlineSmall)
                Text("One app-wide library store • shared across all projects",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AssistChip(onClick = {}, label = { Text("${installed.size} installed") })
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Library sources", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Install packages once into CH32 Studio. Any project can use them through #include when the package supports that project's MCU. The build automatically adds compatible headers and compiles packaged C sources.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onRefresh, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(if (busy) "Working…" else "Refresh online catalogue")
                    }
                    OutlinedButton(onClick = onImportOffline, enabled = !busy) {
                        Text("Import ZIP")
                    }
                }
                HorizontalDivider()
                Text(
                    if (busy) "Updating library store…" else status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Search libraries") },
            placeholder = { Text("Name, package ID or MCU target") }
        )

        TabRow(selectedTabIndex = selectedTab) {
            listOf("All", "Installed", "Available").forEachIndexed { index, label ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(label) }
                )
            }
        }

        if (packages.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    if (query.isBlank()) "No packages found. Refresh the online catalogue or import a library ZIP."
                    else "No libraries match this search.",
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        packages.forEach { pkg ->
            val isInstalled = installedById.containsKey(pkg.id)
            val hasOffline = offlineById.containsKey(pkg.id)
            val hasOnline = onlineById.containsKey(pkg.id)
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pkg.name, style = MaterialTheme.typography.titleMedium)
                            Text("${pkg.id}  •  v${pkg.version}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(if (isInstalled) "INSTALLED" else "AVAILABLE")
                            }
                        )
                    }
                    if (pkg.description.isNotBlank()) {
                        Text(pkg.description, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "MCU compatibility: ${pkg.targets.joinToString()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "License: ${pkg.license}  •  Files: ${pkg.files.size}  •  Dependencies: ${pkg.dependencies.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    if (isInstalled) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Installed globally • available to compatible projects",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            TextButton(onClick = { onUninstall(pkg.id) }, enabled = !busy) {
                                Text("Uninstall")
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (hasOffline) {
                                OutlinedButton(
                                    onClick = { onInstallOffline(pkg.id) },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Install offline") }
                            }
                            if (hasOnline) {
                                Button(
                                    onClick = { onInstallOnline(pkg.id) },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Install online") }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.width(1.dp))
        Text(
            "Installation is app-wide, not project-specific. A package for another MCU can remain installed; it is excluded from builds until the selected MCU matches its compatibility declaration.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
