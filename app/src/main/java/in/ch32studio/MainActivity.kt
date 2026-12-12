package in.ch32studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CH32StudioApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CH32StudioApp() {
    var source by remember {
        mutableStateOf("#include <ch32v00x.h>\n\nint main(void) {\n    // CH32V003 firmware\n    while (1) {\n    }\n}\n")
    }
    var log by remember { mutableStateOf("Ready. Local compiler integration is pending.") }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(topBar = { TopAppBar(title = { Text("CH32 Studio") }) }) { padding ->
            Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { log = "Target: CH32V003F4P6" }, label = { Text("CH32V003F4P6") })
                    AssistChip(onClick = { log = "WCH-LinkE USB support is pending implementation." }, label = { Text("WCH-LinkE") })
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
                        log = "Build unavailable: local RISC-V toolchain is not integrated yet."
                    }) { Text("Build") }
                    OutlinedButton(onClick = {
                        log = "Flash unavailable: WCH-LinkE USB transport is not implemented yet."
                    }) { Text("Flash") }
                }
                Text("Build output", style = MaterialTheme.typography.titleSmall)
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 120.dp),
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
