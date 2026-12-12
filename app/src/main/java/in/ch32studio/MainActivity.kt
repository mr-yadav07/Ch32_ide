package com.ch32studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StudioTab(val label: String) {
    EDITOR("Editor"), HARDWARE("Hardware"), TOOLS("Tools")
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
    val usb = remember { UsbProbeRepository(context) }
    val toolchain = remember { ToolchainRunner(context) }
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableStateOf(StudioTab.EDITOR) }
    var source by remember {
        mutableStateOf(
            "#include <ch32v00x.h>\n\nint main(void) {\n    // CH32V003 firmware\n    while (1) {\n    }\n}\n"
        )
    }
    var output by remember { mutableStateOf("CH32 Studio is ready.\nSelect Run native test in Tools to verify the Android host environment.") }
    var outputStatus by remember { mutableStateOf("READY") }
    var devices by remember { mutableStateOf(usb.devices()) }
    var toolchainStatus by remember { mutableStateOf(toolchain.checkInstalled().output) }
    var probeRunning by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    fun appendOutput(message: String, status: String = "INFO") {
        output = message
        outputStatus = status
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFFC7A7FF),
        secondary = androidx.compose.ui.graphics.Color(0xFF9CCBFF),
        background = androidx.compose.ui.graphics.Color(0xFF111116),
        surface = androidx.compose.ui.graphics.Color(0xFF1B1B23),
        surfaceVariant = androidx.compose.ui.graphics.Color(0xFF292832)
    )) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("CH32 Studio", style = MaterialTheme.typography.titleLarge)
                            Text("CH32V003F4P6  •  WCH-LinkE", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    actions = {
                        AssistChip(
                            onClick = { selectedTab = StudioTab.HARDWARE },
                            label = { Text(if (devices.isEmpty()) "Probe not connected" else "${devices.size} USB device(s)") }
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == StudioTab.EDITOR,
                        onClick = { selectedTab = StudioTab.EDITOR },
                        icon = { Icon(Icons.Default.Code, contentDescription = null) },
                        label = { Text("Editor") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == StudioTab.HARDWARE,
                        onClick = { selectedTab = StudioTab.HARDWARE },
                        icon = { Icon(Icons.Default.DeveloperBoard, contentDescription = null) },
                        label = { Text("Hardware") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == StudioTab.TOOLS,
                        onClick = { selectedTab = StudioTab.TOOLS },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                        label = { Text("Tools") }
                    )
                }
            }
        ) { padding ->
            when (selectedTab) {
                StudioTab.EDITOR -> EditorScreen(
                    modifier = Modifier.padding(padding),
                    source = source,
                    onSourceChange = { source = it },
                    output = output,
                    outputStatus = outputStatus,
                    onCopyAll = { clipboard.setText(AnnotatedString(output)) },
                    onClearOutput = { output = ""; outputStatus = "CLEARED" },
                    onBuild = {
                        appendOutput(
                            "BUILD NOT AVAILABLE YET\n\nThe Android native execution test passed, but the RISC-V compiler and CH32V003 target package are not integrated yet.\n\nYour source is preserved in the editor.",
                            "PENDING"
                        )
                    },
                    onFlash = {
                        appendOutput(
                            "FLASH NOT AVAILABLE YET\n\nConnect WCH-LinkE through USB OTG. The USB transport, target identification and verified programming sequence are still under development.",
                            "PENDING"
                        )
                    }
                )
                StudioTab.HARDWARE -> HardwareScreen(
                    modifier = Modifier.padding(padding),
                    devices = devices,
                    scanning = scanning,
                    onScan = {
                        scanning = true
                        scope.launch {
                            devices = withContext(Dispatchers.IO) { usb.devices() }
                            appendOutput("USB scan complete: ${devices.size} device(s) found.", "INFO")
                            scanning = false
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
                            val result = withContext(Dispatchers.IO) { toolchain.runHostProbe() }
                            appendOutput(result.output, if (result.success) "PASS" else "ERROR")
                            toolchainStatus = toolchain.checkInstalled().output
                            probeRunning = false
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun EditorScreen(
    modifier: Modifier,
    source: String,
    onSourceChange: (String) -> Unit,
    output: String,
    outputStatus: String,
    onCopyAll: () -> Unit,
    onClearOutput: () -> Unit,
    onBuild: () -> Unit,
    onFlash: () -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Firmware source", style = MaterialTheme.typography.titleMedium)
                Text("main.c  •  C source", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AssistChip(onClick = {}, label = { Text("C") })
        }

        OutlinedTextField(
            value = source,
            onValueChange = onSourceChange,
            modifier = Modifier.weight(1.15f).fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            label = { Text("main.c") },
            placeholder = { Text("Write your CH32V003 firmware...") },
            supportingText = { Text("${source.lineSequence().count()} lines  •  ${source.length} characters") }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onBuild, modifier = Modifier.weight(1f)) { Text("Build") }
            OutlinedButton(onClick = onFlash, modifier = Modifier.weight(1f)) { Text("Flash") }
        }

        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Build output", style = MaterialTheme.typography.titleMedium)
                Text(outputStatus, style = MaterialTheme.typography.labelSmall,
                    color = when (outputStatus) {
                        "PASS" -> MaterialTheme.colorScheme.tertiary
                        "ERROR" -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    })
            }
            TextButton(onClick = onCopyAll, enabled = output.isNotEmpty()) { Text("Copy all") }
            TextButton(onClick = onClearOutput, enabled = output.isNotEmpty()) { Text("Clear") }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().weight(0.9f),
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
            "Tip: long-press output to select text and copy only the selected part. Use Copy all for the complete log.",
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
    onScan: () -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Programmer connection", style = MaterialTheme.typography.headlineSmall)
        Text("Connect WCH-LinkE to your phone using a USB-C OTG adapter, then scan.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onScan, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
            Text(if (scanning) "Scanning..." else "Scan USB devices")
        }
        if (devices.isEmpty()) {
            EmptyState(
                title = "No USB device detected",
                body = "Check the OTG adapter, cable and programmer power. Then scan again."
            )
        } else {
            devices.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.device.productName ?: "USB device", style = MaterialTheme.typography.titleMedium)
                        Text(item.displayName, style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace)
                        Text(if (item.hasPermission) "USB permission granted" else "Permission not requested",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Text("Detection only: programming protocol and target verification are not implemented yet.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Text("Checks the Android ARM64 executable bundled inside this APK.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Package status", style = MaterialTheme.typography.titleMedium)
                Text(status, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCheck, modifier = Modifier.weight(1f)) { Text("Check package") }
                    Button(onClick = onRun, enabled = !running, modifier = Modifier.weight(1f)) {
                        Text(if (running) "Running..." else "Run test")
                    }
                }
            }
        }
        EmptyState(
            title = "RISC-V compiler is not integrated",
            body = "The ARM64 execution test passed on this phone. Clang, LLD, CH32V003 startup files and firmware output are the next engineering milestones."
        )
    }
}

@Composable
private fun EmptyState(title: String, body: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
