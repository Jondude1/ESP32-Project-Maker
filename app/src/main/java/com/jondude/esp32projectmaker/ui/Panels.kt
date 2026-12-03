package com.jondude.esp32projectmaker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import com.jondude.esp32projectmaker.benchcore.BenchCoreStatus
import com.jondude.esp32projectmaker.runtime.RunLock
import com.jondude.esp32projectmaker.runtime.RunState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jondude.esp32projectmaker.data.ALL_BOARDS
import com.jondude.esp32projectmaker.data.ALL_PARTS
import com.jondude.esp32projectmaker.data.WIRE_PALETTE
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.domain.Severity

@Composable
fun BoardPickerPanel(vm: AppViewModel) {
    val project by vm.project.collectAsState()
    LazyColumn(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        item {
            Text("Board", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(4.dp))
            Text(
                "Pin-accurate data: GPIO numbers, ADC/DAC/touch, input-only and strapping pins all follow the datasheets.",
                fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(4.dp)
            )
        }
        items(ALL_BOARDS) { board ->
            val isCurrent = board.id == project.boardId
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .background(
                        if (isCurrent) Color(0xFFD1C4E9) else Color(0xFFF5F5F5),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { vm.changeBoard(board.id) }
                    .padding(10.dp)
            ) {
                Row {
                    BoardThumbnail(board)
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(board.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(board.chip, fontSize = 11.sp, color = Color(0xFF6A1B9A))
                        Text(board.description, fontSize = 11.sp, color = Color.DarkGray, maxLines = 2)
                        Text("${board.pins.size} pins", fontSize = 10.sp, color = Color.Gray)
                    }
                }
            }
        }
    }
}

@Composable
fun PartsBinPanel(vm: AppViewModel) {
    val wireColor by vm.wireColor.collectAsState()
    val runState by vm.runState.collectAsState()
    val canEdit = RunLock.canEdit(runState)
    LazyColumn(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        item {
            Text("Parts bin", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(4.dp))
            Text("Wire colour for the next wire:", fontSize = 12.sp, modifier = Modifier.padding(4.dp))
            Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .background(if (wireColor == null) Color(0xFFB0BEC5) else Color(0xFFECEFF1), RoundedCornerShape(4.dp))
                        .clickable { vm.setWireColor(null) }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) { Text("Auto", fontSize = 11.sp) }
                for (hex in WIRE_PALETTE) {
                    Box(
                        modifier = Modifier
                            .background(hexColor(hex), RoundedCornerShape(4.dp))
                            .clickable { vm.setWireColor(hex) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(if (wireColor == hex) "✓" else " ", fontSize = 11.sp, color = Color.White) }
                }
            }
        }
        val byCategory = ALL_PARTS.groupBy { it.category }
        for ((category, parts) in byCategory) {
            item {
                Text(
                    category, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp)
                )
            }
            items(parts) { part ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .background(Color(0xFFF5F5F5), RoundedCornerShape(6.dp))
                        .clickable { vm.addPart(part.id) }
                        .padding(8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    PartThumbnail(part)
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(part.name, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(part.description, fontSize = 10.sp, color = Color.DarkGray, maxLines = 2)
                    }
                    Text(
                        "+ Add", fontSize = 12.sp,
                        color = if (canEdit) Color(0xFF1565C0) else Color.Gray,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ValidationPanel(vm: AppViewModel) {
    val findings by vm.findings.collectAsState()
    val errors = findings.count { it.severity == Severity.ERROR }
    val warnings = findings.count { it.severity == Severity.WARNING }
    Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        Text("Checks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(4.dp))
        Text(
            when {
                errors > 0 -> "$errors error(s), $warnings warning(s) — fix the errors before building this for real."
                warnings > 0 -> "No errors. $warnings warning(s) worth a look."
                findings.isEmpty() -> "All checks pass. This bench is wired the way it should be."
                else -> "No errors or warnings — just notes below."
            },
            fontSize = 12.sp, modifier = Modifier.padding(4.dp)
        )
        LazyColumn {
            items(findings) { f ->
                val (bg, label) = when (f.severity) {
                    Severity.ERROR -> Color(0xFFFFCDD2) to "ERROR"
                    Severity.WARNING -> Color(0xFFFFECB3) to "WARNING"
                    Severity.INFO -> Color(0xFFBBDEFB) to "NOTE"
                    Severity.HINT -> Color(0xFFC8E6C9) to "HINT"
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .background(bg, RoundedCornerShape(6.dp))
                        .padding(9.dp)
                ) {
                    Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(f.message, fontSize = 12.sp)
                    if (f.fix != null) {
                        Spacer(Modifier.height(3.dp))
                        Text("Fix: ${f.fix}", fontSize = 11.sp, color = Color(0xFF37474F))
                    }
                }
            }
        }
    }
}

@Composable
private fun BenchCoreStatusLine(status: BenchCoreStatus, detail: String?) {
    val (label, color) = when (status) {
        BenchCoreStatus.REACHABLE -> "BenchCore: reachable" to Color(0xFF2E7D32)
        BenchCoreStatus.NOT_CHECKED -> "BenchCore: not checked" to Color.Gray
        BenchCoreStatus.UNREACHABLE -> "BenchCore: unreachable" to Color(0xFF8D6E63)
    }
    val text = if (!detail.isNullOrBlank()) "$label ($detail)" else label
    Text(text, fontSize = 11.sp, color = color)
}

@Composable
fun CodePanel(vm: AppViewModel) {
    val project by vm.project.collectAsState()
    val runState by vm.runState.collectAsState()
    val mpState by vm.microPythonState.collectAsState()
    val arduinoState by vm.arduinoState.collectAsState()
    val console by vm.console.collectAsState()
    val benchCoreAddress by vm.benchCoreAddress.collectAsState()
    val benchCoreStatus by vm.benchCoreStatus.collectAsState()
    val benchCoreDetail by vm.benchCoreStatusDetail.collectAsState()
    val benchCoreLibraries by vm.benchCoreLibraries.collectAsState()

    val mpRunning = mpState == RunState.RUNNING
    val arduinoRunning = arduinoState == RunState.RUNNING
    val mono = FontFamily.Monospace

    // Ping GET /health (and /libraries when reachable) when Code panel opens and whenever the address changes.
    LaunchedEffect(benchCoreAddress) {
        vm.refreshBenchCoreStatus()
    }

    // Keep raw text for the multiline Libraries field so pressing Enter is smooth while editing.
    var librariesText by remember(project.id) { mutableStateOf(project.arduinoLibraries.joinToString("\n")) }
    LaunchedEffect(project.id, project.arduinoLibraries) {
        val parsed = librariesText.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (parsed != project.arduinoLibraries) {
            librariesText = project.arduinoLibraries.joinToString("\n")
        }
    }
    var serialInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp).verticalScroll(rememberScrollState())) {
        Text("Code", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("main.py", fontWeight = FontWeight.Bold, fontSize = 13.sp, fontFamily = mono)
        Text("MicroPython — the project's code is main.py; Run starts it like a boot.", fontSize = 11.sp, color = Color.DarkGray)
        Text("Runtime: ${vm.runtimeLabel}", fontSize = 12.sp, color = Color.DarkGray)
        Text(
            "Your Python really runs and drives this bench. Stop is cooperative; the machine module covers Pin, ADC, PWM, I2C, SPI, UART and Timer (no Pin.irq).",
            fontSize = 11.sp, color = Color.DarkGray
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = project.microPythonCode,
            onValueChange = { vm.updateCode(it) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 10,
            textStyle = TextStyle(fontFamily = mono, fontSize = 12.sp),
            label = { Text("main.py", fontFamily = mono, fontSize = 11.sp) },
            placeholder = { Text("# write MicroPython here, or load the demo example", fontFamily = mono, fontSize = 12.sp) }
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.loadDemoScript() }, enabled = !mpRunning) { Text("Load demo example") }
            Button(onClick = { vm.runCode() }, enabled = !mpRunning) { Text("Run") }
            Button(onClick = { vm.stopCode() }, enabled = mpRunning) { Text("Stop") }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Console / Serial monitor — shared by MicroPython print() and Arduino Serial runs.",
            fontSize = 11.sp, color = Color.DarkGray
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.clearConsole() }) { Text("Clear console") }
            Text(
                when (runState) {
                    RunState.IDLE -> "idle"
                    RunState.RUNNING -> if (arduinoRunning) "running (Arduino)" else "running (MicroPython)"
                    RunState.FINISHED -> "finished"
                    RunState.ERROR -> "stopped with an error"
                },
                fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        val scroll = rememberScrollState()
        LaunchedEffect(console.size) { scroll.scrollTo(scroll.maxValue) }
        Box(
            modifier = Modifier.fillMaxWidth().height(180.dp)
                .background(Color(0xFF101418), RoundedCornerShape(6.dp)).padding(8.dp)
        ) {
            Text(
                if (console.isEmpty()) "(console / Serial monitor - print(), Serial output and compiler messages appear here)" else console.joinToString("\n"),
                color = Color(0xFFB8E6B8), fontFamily = mono, fontSize = 11.sp,
                modifier = Modifier.verticalScroll(scroll)
            )
        }
        if (arduinoRunning) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = serialInput,
                    onValueChange = { serialInput = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = mono, fontSize = 12.sp),
                    label = { Text("Serial input", fontSize = 11.sp) },
                    placeholder = { Text("Send text to Serial…", fontFamily = mono, fontSize = 11.sp) }
                )
                Button(
                    onClick = {
                        if (serialInput.isNotEmpty()) {
                            vm.sendArduinoSerial(serialInput)
                            serialInput = ""
                        }
                    }
                ) { Text("Send") }
            }
        }
        Text(
            "No REPL yet — a live Python prompt after Stop is a named follow-on (the interpreter is torn down at the end of each run).",
            fontSize = 10.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(Modifier.height(14.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))

        Text("Arduino C++ (BenchCore)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Sketches compile and run on the home stack (BenchCore on Athena) against a simulated Arduino core, with pin states and Serial streamed live to this bench.",
            fontSize = 11.sp, color = Color.DarkGray
        )
        Spacer(Modifier.height(4.dp))
        BenchCoreStatusLine(benchCoreStatus, benchCoreDetail)
        Text(
            "Server: $benchCoreAddress (change in Projects)",
            fontSize = 10.sp, color = Color.Gray
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = project.arduinoCode,
            onValueChange = { vm.updateArduinoCode(it) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 10,
            textStyle = TextStyle(fontFamily = mono, fontSize = 12.sp),
            label = { Text("sketch.ino", fontFamily = mono, fontSize = 11.sp) },
            placeholder = { Text("// write Arduino C++ here, or load the Arduino demo", fontFamily = mono, fontSize = 12.sp) }
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = librariesText,
            onValueChange = { text ->
                librariesText = text
                vm.updateArduinoLibraries(text.split("\n"))
            },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            textStyle = TextStyle(fontFamily = mono, fontSize = 11.sp),
            label = { Text("Libraries (one per line)", fontSize = 11.sp) },
            placeholder = { Text("Adafruit GFX Library\nAdafruit SSD1306\nDHT sensor library", fontFamily = mono, fontSize = 11.sp) }
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.loadArduinoDemo() }) { Text("Load Arduino demo") }
            Button(onClick = { vm.stopArduino() }, enabled = arduinoRunning) { Text("Stop") }
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = { vm.runArduino() },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Compile & run on BenchCore") }
        Spacer(Modifier.height(10.dp))
        Text("Supported on BenchCore", fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text(
            "Library names must match this list — anything else fails loudly before compiling (nothing is stubbed).",
            fontSize = 10.sp, color = Color.Gray
        )
        Spacer(Modifier.height(4.dp))
        for (lib in benchCoreLibraries) {
            val tag = if (lib.type == "core") "core" else lib.version.ifBlank { "library" }
            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                Text("${lib.name} ($tag)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = mono)
                if (lib.note.isNotBlank()) {
                    Text(lib.note, fontSize = 10.sp, color = Color.DarkGray)
                }
            }
        }
    }
}

/** The simulated world: live-bound to the bus, so changes apply while code runs. */
@Composable
fun EnvironmentPanel(vm: AppViewModel) {
    val env by vm.environment.collectAsState()
    @Composable
    fun slider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
        Text(label, fontSize = 12.sp)
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
    Column(modifier = Modifier.fillMaxSize().padding(14.dp).verticalScroll(rememberScrollState())) {
        Text("World", style = MaterialTheme.typography.titleMedium)
        Text("Sensors read these values live, even while code runs.", fontSize = 12.sp, color = Color.DarkGray)
        Spacer(Modifier.height(8.dp))
        slider("Temperature: %.1f °C".format(env.temperatureC), env.temperatureC.toFloat(), 0f..50f) { v ->
            vm.setWorld("temperature", v.toDouble()) { it.copy(temperatureC = (Math.round(v * 10) / 10.0)) }
        }
        slider("Humidity: %.0f %%".format(env.humidityPct), env.humidityPct.toFloat(), 0f..100f) { v ->
            vm.setWorld("humidity", v.toDouble()) { it.copy(humidityPct = Math.round(v).toDouble()) }
        }
        slider("Distance (HC-SR04): %.0f cm".format(env.distanceCm), env.distanceCm.toFloat(), 2f..400f) { v ->
            vm.setWorld("distance", v.toDouble()) { it.copy(distanceCm = Math.round(v).toDouble()) }
        }
        slider("Light (LDR): ${env.lightPct} %", env.lightPct.toFloat(), 0f..100f) { v ->
            vm.setWorld("light", v.toDouble()) { it.copy(lightPct = Math.round(v)) }
        }
        slider("Potentiometer: ${env.potPct} %", env.potPct.toFloat(), 0f..100f) { v ->
            vm.setWorld("value", v.toDouble()) { it.copy(potPct = Math.round(v)) }
        }
        Row {
            Text("Motion (PIR)", modifier = Modifier.weight(1f).padding(top = 12.dp), fontSize = 12.sp)
            Switch(checked = env.motion, onCheckedChange = { m -> vm.setWorld("motion", if (m) 1.0 else 0.0) { it.copy(motion = m) } })
        }
        val controls = vm.partControls()
        if (controls.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Part controls on this bench", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(
                "Named controls the sliders above drive (the same names the guide will call): " +
                    controls.joinToString(", ") { "${it.instanceId}.${it.name}" },
                fontSize = 11.sp, color = Color.DarkGray
            )
        }
    }
}

@Composable
fun AgentPanel() {
    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Text("AI guide", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Phase 4: a Hermes-backed guide (your home stack) that sees this live project — board, parts, wires and check results — and helps you design, wire and debug. It will propose changes for you to apply with one tap; it never rewires silently.",
            fontSize = 12.sp, color = Color.DarkGray
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = {}, enabled = false) { Text("Ask the guide (Phase 4)") }
    }
}

@Composable
fun ProjectMenuPanel(
    vm: AppViewModel,
    onNewProject: () -> Unit,
    onRename: () -> Unit
) {
    val projects by vm.projects.collectAsState()
    val current by vm.project.collectAsState()
    val benchCoreAddress by vm.benchCoreAddress.collectAsState()
    val benchCoreStatus by vm.benchCoreStatus.collectAsState()
    val benchCoreDetail by vm.benchCoreStatusDetail.collectAsState()
    var addrDraft by remember(benchCoreAddress) { mutableStateOf(benchCoreAddress) }
    Column(modifier = Modifier.fillMaxSize().padding(10.dp).verticalScroll(rememberScrollState())) {
        Text("Projects", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(4.dp))
        Text(
            "Board on the bench: ${boardById(current.boardId).name}",
            fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(4.dp)
        )
        for (p in projects) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .background(
                        if (p.id == current.id) Color(0xFFD1C4E9) else Color(0xFFF5F5F5),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { vm.openProject(p.id) }
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(p.name, fontSize = 13.sp, fontWeight = if (p.id == current.id) FontWeight.Bold else FontWeight.Normal)
                if (p.id != current.id && projects.size > 1) {
                    Text(
                        "Delete", fontSize = 12.sp, color = Color(0xFFB71C1C),
                        modifier = Modifier.clickable { vm.deleteProject(p.id) }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(onClick = onNewProject, modifier = Modifier.fillMaxWidth()) { Text("New project") }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onRename, modifier = Modifier.fillMaxWidth()) { Text("Rename current project") }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))
        Text("BenchCore address", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "WebSocket endpoint for Arduino C++ builds (persisted on this device).",
            fontSize = 11.sp, color = Color.Gray
        )
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = addrDraft,
            onValueChange = { addrDraft = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
            label = { Text("BenchCore address", fontSize = 11.sp) }
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = { vm.updateBenchCoreAddress(addrDraft) }) { Text("Save & check") }
            BenchCoreStatusLine(benchCoreStatus, benchCoreDetail)
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))
        val update by vm.updateState.collectAsState()
        OutlinedButton(onClick = { vm.checkForUpdates(manual = true) }, modifier = Modifier.fillMaxWidth()) {
            Text("Check for updates (installed ${vm.installedVersion})")
        }
        when (val u = update) {
            is AppViewModel.UpdateState.Checking -> Text("Checking…", fontSize = 11.sp, color = Color.Gray)
            is AppViewModel.UpdateState.UpToDate -> Text("You're on the latest version.", fontSize = 11.sp, color = Color.Gray)
            is AppViewModel.UpdateState.Failed -> Text(u.message, fontSize = 11.sp, color = Color(0xFFB71C1C))
            is AppViewModel.UpdateState.Available -> Text("Version ${u.release.version} is available — use the banner at the top.", fontSize = 11.sp, color = Color.Gray)
            else -> Unit
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Projects autosave to this device as you work.",
            fontSize = 11.sp, color = Color.Gray
        )
    }
}
