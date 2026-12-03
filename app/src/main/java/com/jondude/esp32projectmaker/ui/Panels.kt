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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.jondude.esp32projectmaker.agent.HermesStatus
import com.jondude.esp32projectmaker.agent.TranscriptEntry
import com.jondude.esp32projectmaker.benchcore.BenchCoreStatus
import com.jondude.esp32projectmaker.live.LiveSessionState
import com.jondude.esp32projectmaker.live.LiveSessionStatus
import com.jondude.esp32projectmaker.teach.LessonStep
import com.jondude.esp32projectmaker.teach.SenseTheRoom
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
private fun HermesStatusLine(status: HermesStatus, detail: String?) {
    val (label, color) = when (status) {
        HermesStatus.READY -> "Guide: ready" to Color(0xFF2E7D32)
        HermesStatus.NOT_CONFIGURED -> "Guide: not configured" to Color(0xFF546E7A)
        HermesStatus.BAD_TOKEN -> "Guide: bad token" to Color(0xFFB71C1C)
        HermesStatus.UNREACHABLE -> "Guide: unreachable" to Color(0xFF8D6E63)
        HermesStatus.CHECKING -> "Guide: checking…" to Color(0xFF1565C0)
    }
    val text = if (!detail.isNullOrBlank()) "$label — $detail" else label
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = color)
}

@Composable
fun AgentPanel(vm: AppViewModel) {
    val project by vm.project.collectAsState()
    val hermesStatus by vm.hermesStatus.collectAsState()
    val hermesDetail by vm.hermesStatusDetail.collectAsState()
    val transcript by vm.transcript.collectAsState()
    val agentBusy by vm.agentBusy.collectAsState()
    val canUndoAgent by vm.canUndoAgent.collectAsState()
    val teachState by vm.teachState.collectAsState()
    val teachMismatch by vm.teachBoardMismatch.collectAsState()
    val liveSession by vm.liveSession.collectAsState()
    val liveConfig by vm.liveSessionConfig.collectAsState()

    var tokenDraft by remember { mutableStateOf("") }
    var messageDraft by remember { mutableStateOf("") }
    var liveAddressDraft by remember(liveConfig.address) { mutableStateOf(liveConfig.address) }
    var liveTokenDraft by remember(liveConfig.token) { mutableStateOf(liveConfig.token) }

    LaunchedEffect(Unit) {
        vm.refreshHermes()
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState())) {
        // ------------------------------------------------------------ Section 1: Guide
        Text("AI Guide", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        HermesStatusLine(hermesStatus, hermesDetail)
        Spacer(Modifier.height(6.dp))

        if (hermesStatus == HermesStatus.NOT_CONFIGURED || hermesStatus == HermesStatus.BAD_TOKEN) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF3F6F9), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Text(
                    "Enter your Nexus hub token once — Hermes credentials are provisioned automatically.",
                    fontSize = 11.sp,
                    color = Color.DarkGray
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = tokenDraft,
                    onValueChange = { tokenDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Hub token", fontSize = 11.sp) }
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = {
                        val trimmed = tokenDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            vm.connectHermesWithHubToken(trimmed)
                            tokenDraft = ""
                        }
                    },
                    enabled = tokenDraft.isNotBlank() && !agentBusy
                ) { Text("Connect") }
            }
            Spacer(Modifier.height(8.dp))
        }

        val transcriptScroll = rememberScrollState()
        LaunchedEffect(transcript.size) {
            transcriptScroll.scrollTo(transcriptScroll.maxValue)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .background(Color(0xFFF7F8FA), RoundedCornerShape(8.dp))
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(transcriptScroll),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (transcript.isEmpty()) {
                    Text(
                        "Ask the guide about your bench — place parts, wire circuits, write code, or explain checks. Every action is shown live, announced here, and undoable.",
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                } else {
                    for (entry in transcript) {
                        when (entry) {
                            is TranscriptEntry.User -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFE3F2FD), RoundedCornerShape(6.dp))
                                    .padding(8.dp)
                            ) {
                                Text("You", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0D47A1))
                                Text(entry.text, fontSize = 12.sp)
                            }
                            is TranscriptEntry.AgentSaid -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFFFFFFF), RoundedCornerShape(6.dp))
                                    .padding(8.dp)
                            ) {
                                Text("Guide", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4A148C))
                                Text(entry.text, fontSize = 12.sp)
                            }
                            is TranscriptEntry.AgentDid -> Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (entry.ok) Color(0xFFE8F5E9) else Color(0xFFFFEBEE),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (entry.ok) "🔧 ✓ ${entry.announcement}" else "🔧 ✗ ${entry.announcement}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (entry.ok) Color(0xFF1B5E20) else Color(0xFFB71C1C)
                                )
                            }
                            is TranscriptEntry.Note -> Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFFFF8E1), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    entry.text,
                                    fontSize = 11.sp,
                                    fontStyle = FontStyle.Italic,
                                    color = Color(0xFF5D4037)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (agentBusy) {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Guide is thinking…", fontSize = 11.sp, color = Color.DarkGray)
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = messageDraft,
                onValueChange = { messageDraft = it },
                modifier = Modifier.weight(1f),
                maxLines = 3,
                textStyle = TextStyle(fontSize = 12.sp),
                placeholder = { Text("Ask the guide…", fontSize = 12.sp) }
            )
            Button(
                onClick = {
                    val toSend = messageDraft.trim()
                    if (toSend.isNotEmpty()) {
                        messageDraft = ""
                        vm.sendAgentMessage(toSend)
                    }
                },
                enabled = hermesStatus == HermesStatus.READY && !agentBusy && messageDraft.isNotBlank()
            ) { Text("Send") }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { vm.undoLastAgentAction() },
                enabled = canUndoAgent && !agentBusy,
                modifier = Modifier.weight(1f)
            ) { Text("Undo last agent action", fontSize = 11.sp) }
            OutlinedButton(
                onClick = { vm.refreshHermes() },
                enabled = !agentBusy
            ) { Text("Reconnect", fontSize = 11.sp) }
        }

        // ------------------------------------------------------------ Section 2: Teach
        Spacer(Modifier.height(14.dp))
        HorizontalDivider()
        Spacer(Modifier.height(10.dp))

        Text("Teach", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))

        val activeTeach = teachState
        if (activeTeach == null) {
            val lesson = SenseTheRoom.lesson
            val boardMatches = project.boardId == lesson.requiredBoardId
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF3E5F5), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Text(lesson.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(2.dp))
                Text(lesson.summary, fontSize = 11.sp, color = Color.DarkGray)
                Spacer(Modifier.height(8.dp))
                if (boardMatches) {
                    Button(onClick = { vm.startLesson(lesson) }) {
                        Text("Start lesson")
                    }
                } else {
                    Text(
                        teachMismatch
                            ?: "This lesson uses ${boardById(lesson.requiredBoardId).name}, but the open project uses ${boardById(project.boardId).name}.",
                        fontSize = 11.sp,
                        color = Color(0xFF5D4037)
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = { vm.startLessonOnFreshBoard(lesson) }) {
                        Text("Open fresh DevKitC project")
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF3E5F5), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(activeTeach.lesson.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(activeTeach.progressLabel, fontSize = 11.sp, color = Color(0xFF4A148C))
                }
                if (!activeTeach.lastExplainAfter.isNullOrBlank() && !activeTeach.finished) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "What that block just did: ${activeTeach.lastExplainAfter}",
                        fontSize = 11.sp,
                        color = Color(0xFF1B5E20),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFE8F5E9), RoundedCornerShape(6.dp))
                            .padding(6.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                val step = activeTeach.currentStep
                if (activeTeach.finished || step == null) {
                    Text("Lesson complete!", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color(0xFF1B5E20))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Your bench stays right as you built it. Keep experimenting with the World sliders or ask the Guide to extend it.",
                        fontSize = 11.sp,
                        color = Color.DarkGray
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.startLesson(activeTeach.lesson) }) { Text("Restart") }
                        OutlinedButton(onClick = { vm.exitLesson() }) { Text("Exit lesson") }
                    }
                } else {
                    Text(step.title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(step.instruction, fontSize = 12.sp, color = Color(0xFF263238))
                    if (step is LessonStep.SetCode && step.explainBefore.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            step.explainBefore,
                            fontSize = 11.sp,
                            color = Color(0xFF37474F),
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFFFFFFFF), RoundedCornerShape(6.dp))
                                .padding(6.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (activeTeach.canDoForMe) {
                            Button(
                                onClick = { vm.doTeachStepForMe() },
                                enabled = !agentBusy
                            ) { Text("Do it for me", fontSize = 11.sp) }
                        }
                        if (step is LessonStep.Say || activeTeach.canTapNext) {
                            val isLast = activeTeach.stepIndex + 1 >= activeTeach.totalSteps
                            Button(
                                onClick = { vm.nextTeachStep() },
                                enabled = activeTeach.canTapNext
                            ) { Text(if (isLast) "Finish" else "Next", fontSize = 11.sp) }
                        }
                        OutlinedButton(onClick = { vm.exitLesson() }) {
                            Text("Exit lesson", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // ------------------------------------------------------------ Section 3: Live session (Brief C)
        Spacer(Modifier.height(14.dp))
        HorizontalDivider()
        Spacer(Modifier.height(10.dp))

        LiveSessionSection(
            state = liveSession,
            addressDraft = liveAddressDraft,
            onAddressChange = { liveAddressDraft = it },
            tokenDraft = liveTokenDraft,
            onTokenChange = { liveTokenDraft = it },
            onStart = { vm.startLiveSession(liveAddressDraft, liveTokenDraft) },
            onStop = { vm.stopLiveSession() },
            onSave = { vm.saveLiveSessionSettings(liveAddressDraft, liveTokenDraft) }
        )
    }
}

@Composable
private fun LiveSessionSection(
    state: LiveSessionState,
    addressDraft: String,
    onAddressChange: (String) -> Unit,
    tokenDraft: String,
    onTokenChange: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSave: () -> Unit
) {
    val isActive = state.status == LiveSessionStatus.ON || state.status == LiveSessionStatus.CONNECTING
    val (badgeLabel, badgeBg, badgeFg) = when (state.status) {
        LiveSessionStatus.ON -> Triple("● ON", Color(0xFF2E7D32), Color.White)
        LiveSessionStatus.CONNECTING -> Triple("CONNECTING…", Color(0xFF1565C0), Color.White)
        LiveSessionStatus.ERROR -> Triple("ERROR", Color(0xFFB71C1C), Color.White)
        LiveSessionStatus.OFF -> Triple("OFF", Color(0xFFE0E0E0), Color(0xFF424242))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Live session", style = MaterialTheme.typography.titleMedium)
        Box(
            modifier = Modifier
                .background(badgeBg, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(badgeLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = badgeFg)
        }
    }
    Spacer(Modifier.height(4.dp))
    val statusLine = when (state.status) {
        LiveSessionStatus.ON -> state.detail ?: "Live Helios session is ON — Helios can view and edit this open project."
        LiveSessionStatus.CONNECTING -> state.detail ?: "Connecting to LiveRelay…"
        LiveSessionStatus.ERROR -> state.detail ?: "Connection error"
        LiveSessionStatus.OFF -> "Off — nothing connects until you start a session. Actions appear in the transcript above and are undoable."
    }
    Text(
        statusLine,
        fontSize = 11.sp,
        fontWeight = if (state.status == LiveSessionStatus.ON || state.status == LiveSessionStatus.ERROR) FontWeight.Medium else FontWeight.Normal,
        color = when (state.status) {
            LiveSessionStatus.ON -> Color(0xFF1B5E20)
            LiveSessionStatus.ERROR -> Color(0xFFB71C1C)
            LiveSessionStatus.CONNECTING -> Color(0xFF1565C0)
            LiveSessionStatus.OFF -> Color.Gray
        }
    )
    Spacer(Modifier.height(8.dp))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (state.status == LiveSessionStatus.ON) Color(0xFFE8F5E9) else Color(0xFFF3F6F9),
                RoundedCornerShape(8.dp)
            )
            .padding(10.dp)
    ) {
        OutlinedTextField(
            value = addressDraft,
            onValueChange = onAddressChange,
            enabled = !isActive,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
            label = { Text("Relay address", fontSize = 11.sp) }
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = tokenDraft,
            onValueChange = onTokenChange,
            enabled = !isActive,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = { Text("Relay token", fontSize = 11.sp) }
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isActive) {
                Button(
                    onClick = onStop,
                    modifier = Modifier.weight(1f)
                ) { Text("End session") }
            } else {
                Button(
                    onClick = onStart,
                    enabled = tokenDraft.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) { Text("Start session") }
                OutlinedButton(
                    onClick = onSave
                ) { Text("Save", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
fun ProjectMenuPanel(
    vm: AppViewModel,
    onNewProject: () -> Unit,
    onRename: () -> Unit,
    onExportPack: () -> Unit = {},
    onImportPack: () -> Unit = {},
    packStatus: Pair<Boolean, String>? = null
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
        Text("Bench packs", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Share this project (board, parts, wires and code) as a single JSON file, or import one as a new project.",
            fontSize = 11.sp, color = Color.Gray
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onExportPack, modifier = Modifier.weight(1f)) { Text("Export bench pack") }
            OutlinedButton(onClick = onImportPack, modifier = Modifier.weight(1f)) { Text("Import bench pack") }
        }
        if (packStatus != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                packStatus.second,
                fontSize = 11.sp,
                color = if (packStatus.first) Color(0xFF2E7D32) else Color(0xFFB71C1C)
            )
        }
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
