package com.ch32studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val usb = remember { UsbProbeRepository(context) }
    val toolchain = remember { ToolchainRunner(context) }
    val scope = rememberCoroutineScope()
    var source by remember {
        mutableStateOf(
            "#include <ch32v00x.h>\n\nint main(void) {\n    // CH32V003 firmware\n    while (1) {\n    }\n}\n"
        )
    }
    var log by remember { mutableStateOf("Ready. Scan USB or run the packaged native-tool test.") }
    var devices by remember { mutableStateOf(usb.devices()) }
    var toolchainStatus by remember { mutableStateOf(toolchain.checkInstalled().output) }
    var probeRunning by remember { mutableStateOf(false) }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(topBar = { TopAppBar(title = { Text("CH32 Studio") }) }) { padding ->
            Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { log = "Target selected: CH32V003F4P6" },
                        label = { Text("CH32V003F4P6") })
                    AssistChip(onClick = { log = "Programmer: WCH-LinkE (USB protocol pending)" },
                        label = { Text("WCH-LinkE") })
                }

                Text("Android native tool", style = MaterialTheme.typography.titleSmall)
                Text(toolchainStatus, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        toolchainStatus = toolchain.checkInstalled().output
                    }) { Text("Check package") }
                    Button(enabled = !probeRunning, onClick = {
                        probeRunning = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { toolchain.runHostProbe() }
                            log = result.output
                            toolchainStatus = toolchain.checkInstalled().output
                            probeRunning = false
                        }
                    }) { Text(if (probeRunning) "Testing..." else "Run native test") }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("USB devices", style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = {
                        devices = usb.devices()
                        log = "USB scan complete: ${devices.size} device(s) found."
                    }) { Text("Scan USB") }
                }
                if (devices.isEmpty()) {
                    Text("No USB device detected. Connect WCH-LinkE using a USB OTG adapter.",
                        style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(
                        modifier = Modifier.heightIn(max = 110.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        devices.forEach { item ->
                            Text(
                                item.displayName + if (item.hasPermission) " • permission granted" else " • permission required",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Text("main.c", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        log = "RISC-V compilation is not enabled yet. The next gate is the Android-native compiler package."
                    }) { Text("Build") }
                    OutlinedButton(onClick = {
                        log = "Flash is not enabled yet. WCH-LinkE protocol and physical hardware verification remain pending."
                    }) { Text("Flash") }
                }
                Text("Output", style = MaterialTheme.typography.titleSmall)
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp, max = 104.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(log, modifier = Modifier.padding(12.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
