package com.ch32studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    val installedById = installed.groupBy { it.id }

    val packageIds = (offlineCatalog.map { it.id } + onlineCatalog.map { it.id } + installed.map { it.id })
        .distinct()
        .sortedBy { id ->
            (onlineById[id] ?: offlineById[id] ?: installedById[id]?.firstOrNull())
                ?.name?.lowercase() ?: id
        }

    val packages = packageIds.mapNotNull { id ->
        val pkg = onlineById[id] ?: offlineById[id] ?: installedById[id]?.firstOrNull()
            ?: return@mapNotNull null
        val installedVersions = installedById[id].orEmpty().map { it.version }.toSet()
        val hasNewOffline = offlineById[id]?.version?.let { it !in installedVersions } == true
        val hasNewOnline = onlineById[id]?.version?.let { it !in installedVersions } == true
        val matchesQuery = query.isBlank() ||
            pkg.name.contains(query, true) ||
            pkg.id.contains(query, true) ||
            pkg.description.contains(query, true) ||
            pkg.version.contains(query, true) ||
            pkg.targets.any { it.contains(query, true) } ||
            installedVersions.any { it.contains(query, true) }
        val matchesTab = when (selectedTab) {
            1 -> installedVersions.isNotEmpty()
            2 -> hasNewOffline || hasNewOnline
            else -> true
        }
        if (matchesQuery && matchesTab) pkg else null
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Libraries", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "One app-wide library store • shared across all projects",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "${installed.size} versions installed",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary
            )
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Library sources", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Install packages once into CH32 Studio. Any project can use compatible packages through #include. The build compiles selected package C sources and links project-local static archives.",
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
            placeholder = { Text("Name, package ID, version or MCU target") }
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
            val installedVersions = installedById[pkg.id].orEmpty().map { it.version }.distinct().sorted()
            val hasOffline = offlineById[pkg.id] != null
            val hasOnline = onlineById[pkg.id] != null
            val offlineVersion = offlineById[pkg.id]?.version
            val onlineVersion = onlineById[pkg.id]?.version
            val offlineInstalled = offlineVersion != null && offlineVersion in installedVersions
            val onlineInstalled = onlineVersion != null && onlineVersion in installedVersions

            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pkg.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                pkg.id,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            if (installedVersions.isEmpty()) "AVAILABLE" else "INSTALLED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (installedVersions.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Text(
                        "Catalogue version: ${pkg.version}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (installedVersions.isNotEmpty()) {
                        Text(
                            "Installed version(s): ${installedVersions.joinToString()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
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

                    if (installedVersions.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Installed globally • available to compatible projects",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            TextButton(onClick = { onUninstall(pkg.id) }, enabled = !busy) {
                                Text("Uninstall all")
                            }
                        }
                    }

                    val showOfflineInstall = hasOffline && !offlineInstalled
                    val showOnlineInstall = hasOnline && !onlineInstalled
                    if (showOfflineInstall || showOnlineInstall) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (showOfflineInstall) {
                                OutlinedButton(
                                    onClick = { onInstallOffline(pkg.id) },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Install offline v${offlineVersion}") }
                            }
                            if (showOnlineInstall) {
                                Button(
                                    onClick = { onInstallOnline(pkg.id) },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Install online v${onlineVersion}") }
                            }
                        }
                    } else if (installedVersions.isNotEmpty() && (hasOffline || hasOnline)) {
                        Text(
                            "All listed catalogue versions are already installed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(1.dp))
        Text(
            "Installation is app-wide, not project-specific. Multiple versions can remain installed; project Build Settings pins the exact version to use. Versions incompatible with the selected MCU are excluded from that project's build.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
