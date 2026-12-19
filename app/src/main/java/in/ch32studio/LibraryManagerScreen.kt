package com.ch32studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
        .distinct().sortedBy { id ->
            (onlineById[id] ?: offlineById[id] ?: installedById[id]?.firstOrNull())?.name?.lowercase() ?: id
        }
    val packages = packageIds.mapNotNull { id ->
        val pkg = onlineById[id] ?: offlineById[id] ?: installedById[id]?.firstOrNull() ?: return@mapNotNull null
        val versions = installedById[id].orEmpty().map { it.version }.toSet()
        val hasUpdate = offlineById[id]?.version?.let { it !in versions } == true ||
            onlineById[id]?.version?.let { it !in versions } == true
        val matches = query.isBlank() || pkg.name.contains(query, true) || pkg.id.contains(query, true) ||
            pkg.description.contains(query, true) || pkg.version.contains(query, true) ||
            pkg.targets.any { it.contains(query, true) } || versions.any { it.contains(query, true) }
        val tabMatches = when (selectedTab) { 1 -> versions.isNotEmpty(); 2 -> hasUpdate; else -> true }
        if (matches && tabMatches) pkg else null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text("LIBRARY MANAGER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text("Device packages", style = MaterialTheme.typography.headlineMedium)
        Text("Install shared libraries once, then use them in compatible projects.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (busy) "LIBRARY OPERATION" else "STORE STATUS", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(installed.size.toString() + " versions installed", style = MaterialTheme.typography.labelSmall)
                }
                Text(if (busy) "Updating package store…" else status, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRefresh, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 46.dp)) {
                        Text(if (busy) "Working…" else "Refresh catalogue")
                    }
                    OutlinedButton(onClick = onImportOffline, enabled = !busy, modifier = Modifier.heightIn(min = 46.dp)) {
                        Text("Import ZIP")
                    }
                }
            }
        }

        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Find a library") }, placeholder = { Text("Name, ID, version or MCU") })
        TabRow(selectedTabIndex = selectedTab) {
            listOf("All", "Installed", "Updates").forEachIndexed { index, label ->
                Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(label) })
            }
        }

        if (packages.isEmpty()) {
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp)) {
                Text(if (query.isBlank()) "No packages available. Refresh the catalogue or import a ZIP."
                    else "No package matches this search.", Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        packages.forEach { pkg ->
            val installedVersions = installedById[pkg.id].orEmpty().map { it.version }.distinct().sorted()
            val offlineVersion = offlineById[pkg.id]?.version
            val onlineVersion = onlineById[pkg.id]?.version
            val offlineInstalled = offlineVersion != null && offlineVersion in installedVersions
            val onlineInstalled = onlineVersion != null && onlineVersion in installedVersions
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pkg.name, style = MaterialTheme.typography.titleMedium)
                            Text(pkg.id, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Surface(color = if (installedVersions.isEmpty()) MaterialTheme.colorScheme.surfaceVariant
                            else MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(7.dp)) {
                            Text(if (installedVersions.isEmpty()) "AVAILABLE" else "INSTALLED",
                                Modifier.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text("Catalogue v" + pkg.version + if (installedVersions.isNotEmpty()) " • Installed version(s): " + installedVersions.joinToString() else "",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (pkg.description.isNotBlank()) Text(pkg.description, style = MaterialTheme.typography.bodySmall)
                    Text("Targets: " + pkg.targets.joinToString(), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("License: " + pkg.license + " • " + pkg.files.size + " files • " + pkg.dependencies.size + " dependencies",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()
                    if (installedVersions.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Installed for compatible projects", Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            TextButton(onClick = { onUninstall(pkg.id) }, enabled = !busy) { Text("Uninstall") }
                        }
                    }
                    val showOffline = offlineVersion != null && !offlineInstalled
                    val showOnline = onlineVersion != null && !onlineInstalled
                    if (showOffline || showOnline) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (showOffline) OutlinedButton(onClick = { onInstallOffline(pkg.id) }, enabled = !busy,
                                modifier = Modifier.weight(1f)) { Text("Install offline v" + offlineVersion) }
                            if (showOnline) Button(onClick = { onInstallOnline(pkg.id) }, enabled = !busy,
                                modifier = Modifier.weight(1f)) { Text("Install online v" + onlineVersion) }
                        }
                    } else if (installedVersions.isNotEmpty()) {
                        Text("All catalogue versions are installed.", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(1.dp))
        Text("Packages are installed globally. Project Build Settings can pin exact versions; incompatible packages are excluded from the selected MCU build.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}