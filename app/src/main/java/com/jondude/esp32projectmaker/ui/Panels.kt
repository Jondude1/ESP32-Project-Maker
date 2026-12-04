package com.jondude.esp32projectmaker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.jondude.esp32projectmaker.teach.LESSONS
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
import com.jondude.esp32projectmaker.data.boardAppearance
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.model.effectiveBenches
import com.jondude.esp32projectmaker.shareFlashPackage

private val EditorSurface = Color(0xFF2E2A26)
private val EditorText = Color(0xFFF5EFE4)
private val EditorPlaceholder = Color(0xFFB0A69B)
private val EditorBorder = Color(0xFF5A534B)
private val EditorLabelFocused = Color(0xFF00898E)
private val EditorLabelUnfocused = Color(0xFF8A8073)

@Composable
private fun editorFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = EditorSurface,
    unfocusedContainerColor = EditorSurface,
    focusedTextColor = EditorText,
    unfocusedTextColor = EditorText,
    cursorColor = EditorText,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = EditorBorder,
    focusedLabelColor = EditorLabelFocused,
    unfocusedLabelColor = EditorLabelUnfocused,
    focusedPlaceholderColor = EditorPlaceholder,
    unfocusedPlaceholderColor = EditorPlaceholder
)

@Composable
fun BoardPickerPanel(vm: AppViewModel) {
    val project by vm.project.collectAsState()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(8.dp)
    ) {
        item {
            Text(
                "Board",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(4.dp)
            )
            Text(
                "Pin-accurate data: GPIO numbers, ADC/DAC/touch, input-only and strapping pins all follow the datasheets.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(4.dp)
            )
        }
        items(ALL_BOARDS) { board ->
            val isCurrent = board.id == project.boardId
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { vm.changeBoard(board.id) }
                    .padding(10.dp)
            ) {
                Row {
                    BoardThumbnail(board)
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(
                            board.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            board.chip,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            board.description,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                        Text(
                            "${board.pins.size} pins",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(8.dp)
    ) {
        item {
            Text(
                "Parts bin",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(4.dp)
            )
            Text(
                "Wire colour for the next wire:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(4.dp)
            )
            Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .background(
                            if (wireColor == null) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(4.dp)
                        )
                        .clickable { vm.setWireColor(null) }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        "Auto",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                for (hex in WIRE_PALETTE) {
                    val checkTint = if (hex.equals("#FAFAFA", ignoreCase = true)) Color(0xFF2B2620) else Color.White
                    Box(
                        modifier = Modifier
                            .background(hexColor(hex), RoundedCornerShape(4.dp))
                            .clickable { vm.setWireColor(hex) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(if (wireColor == hex) "✓" else " ", fontSize = 11.sp, color = checkTint) }
                }
            }
        }
        val byCategory = ALL_PARTS.groupBy { it.category }
        for ((category, parts) in byCategory) {
            item {
                Text(
                    category,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp, start = 4.dp)
                )
            }
            items(parts) { part ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        .clickable { vm.addPart(part.id) }
                        .padding(8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    PartThumbnail(part)
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(
                            part.name,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            part.description,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                    Text(
                        "+ Add",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (canEdit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp)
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(8.dp)
    ) {
        Text(
            "Checks",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(4.dp)
        )
        Text(
            when {
                errors > 0 -> "$errors error(s), $warnings warning(s) — fix the errors before building this for real."
                warnings > 0 -> "No errors. $warnings warning(s) worth a look."
                findings.isEmpty() -> "All checks pass. This bench is wired the way it should be."
                else -> "No errors or warnings — just notes below."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(4.dp)
        )
        LazyColumn {
            items(findings) { f ->
                val (bg, label, labelColor) = when (f.severity) {
                    Severity.ERROR -> Triple(Color(0xFFFFCDD2), "ERROR", Color(0xFFB3261E))
                    Severity.WARNING -> Triple(Color(0xFFFFECB3), "WARNING", Color(0xFF8A5000))
                    Severity.INFO -> Triple(Color(0xFFBBDEFB), "NOTE", Color(0xFF1565C0))
                    Severity.HINT -> Triple(Color(0xFFC8E6C9), "HINT", Color(0xFF2E7D32))
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(bg, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = labelColor
                    )
                    Text(
                        f.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (f.fix != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Fix: ${f.fix}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
        BenchCoreStatus.NOT_CHECKED -> "BenchCore: not checked" to MaterialTheme.colorScheme.onSurfaceVariant
        BenchCoreStatus.UNREACHABLE -> "BenchCore: unreachable" to Color(0xFF8D6E63)
    }
    val text = if (!detail.isNullOrBlank()) "$label ($detail)" else label
    Text(text, style = MaterialTheme.typography.labelSmall, color = color)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            "Code",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        val fullProject by vm.fullProject.collectAsState()
        if (fullProject.effectiveBenches().size >= 2) {
            Text(
                "Multi-board project: code runs for the board you're viewing — one board at a time in this version.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "main.py",
            style = MaterialTheme.typography.titleSmall,
            fontFamily = mono,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "MicroPython — the project's code is main.py; Run starts it like a boot.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "Runtime: ${vm.runtimeLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "Your Python really runs and drives this bench. Stop is cooperative; the machine module covers Pin, ADC, PWM, I2C, SPI, UART and Timer (no Pin.irq).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = project.microPythonCode,
            onValueChange = { vm.updateCode(it) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 10,
            textStyle = TextStyle(fontFamily = mono, fontSize = 12.sp),
            colors = editorFieldColors(),
            label = { Text("main.py", fontFamily = mono, fontSize = 11.sp) },
            placeholder = { Text("# write MicroPython here, or load the demo example", fontFamily = mono, fontSize = 12.sp) }
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.loadDemoScript() }, enabled = !mpRunning) { Text("Load demo example") }
            Button(onClick = { vm.runCode() }, enabled = !mpRunning) { Text("Run") }
            Button(onClick = { vm.stopCode() }, enabled = mpRunning) { Text("Stop") }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Console / Serial monitor — shared by MicroPython print() and Arduino Serial runs.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                style = MaterialTheme.typography.bodySmall,
                color = when (runState) {
                    RunState.RUNNING -> Color(0xFF2E7D32)
                    RunState.ERROR -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 12.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        val scroll = rememberScrollState()
        LaunchedEffect(console.size) { scroll.scrollTo(scroll.maxValue) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .background(EditorSurface, RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Text(
                if (console.isEmpty()) "(console / Serial monitor - print(), Serial output and compiler messages appear here)" else console.joinToString("\n"),
                color = EditorText, fontFamily = mono, fontSize = 11.sp,
                modifier = Modifier.verticalScroll(scroll)
            )
        }
        if (arduinoRunning) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))

        Text(
            "Arduino C++ (BenchCore)",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "Sketches compile and run on the home stack (BenchCore on Athena) against a simulated Arduino core, with pin states and Serial streamed live to this bench.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        BenchCoreStatusLine(benchCoreStatus, benchCoreDetail)
        Text(
            "Server: $benchCoreAddress (change in Projects)",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = project.arduinoCode,
            onValueChange = { vm.updateArduinoCode(it) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 10,
            textStyle = TextStyle(fontFamily = mono, fontSize = 12.sp),
            colors = editorFieldColors(),
            label = { Text("sketch.ino", fontFamily = mono, fontSize = 11.sp) },
            placeholder = { Text("// write Arduino C++ here, or load the Arduino demo", fontFamily = mono, fontSize = 12.sp) }
        )
        Spacer(Modifier.height(8.dp))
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
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.loadArduinoDemo() }) { Text("Load Arduino demo") }
            Button(onClick = { vm.stopArduino() }, enabled = arduinoRunning) { Text("Stop") }
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = { vm.runArduino() },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Compile & run on BenchCore") }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        FlashSection(vm)
        Spacer(Modifier.height(12.dp))
        Text(
            "Supported on BenchCore",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "Library names must match this list — anything else fails loudly before compiling (nothing is stubbed).",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        for (lib in benchCoreLibraries) {
            val tag = if (lib.type == "core") "core" else lib.version.ifBlank { "library" }
            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                Text(
                    "${lib.name} ($tag)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = mono,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (lib.note.isNotBlank()) {
                    Text(lib.note, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    fun slider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text("World", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(
            "Sensors read these values live, even while code runs.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
            Text(
                "Motion (PIR)",
                modifier = Modifier.weight(1f).padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Switch(checked = env.motion, onCheckedChange = { m -> vm.setWorld("motion", if (m) 1.0 else 0.0) { it.copy(motion = m) } })
        }
        slider("Sound level (mic): ${env.soundLevelPct} %", env.soundLevelPct.toFloat(), 0f..100f) { v ->
            vm.setWorld("sound", v.toDouble()) { it.copy(soundLevelPct = Math.round(v)) }
        }
        val gestureNames = listOf("none", "up", "down", "left", "right", "near", "far")
        slider("Gesture (APDS-9960): ${env.gesture}", gestureNames.indexOf(env.gesture).coerceAtLeast(0).toFloat(), 0f..6f, steps = 5) { v ->
            vm.setWorld("gesture", v.toDouble()) { it.copy(gesture = gestureNames[Math.round(v).coerceIn(0, 6)]) }
        }
        Row {
            Text(
                "Presence (mmWave)",
                modifier = Modifier.weight(1f).padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Switch(checked = env.presence, onCheckedChange = { m -> vm.setWorld("presence", if (m) 1.0 else 0.0) { it.copy(presence = m) } })
        }
        val controls = vm.partControls()
        if (controls.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                "Part controls on this bench",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                "Named controls the sliders above drive (the same names the guide will call): " +
                    controls.joinToString(", ") { "${it.instanceId}.${it.name}" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HermesStatusLine(status: HermesStatus, detail: String?) {
    val (label, color) = when (status) {
        HermesStatus.READY -> "Guide: ready" to Color(0xFF2E7D32)
        HermesStatus.NOT_CONFIGURED -> "Guide: not configured" to MaterialTheme.colorScheme.onSurfaceVariant
        HermesStatus.BAD_TOKEN -> "Guide: bad token" to MaterialTheme.colorScheme.error
        HermesStatus.UNREACHABLE -> "Guide: unreachable" to Color(0xFF8D6E63)
        HermesStatus.CHECKING -> "Guide: checking…" to MaterialTheme.colorScheme.primary
    }
    val text = if (!detail.isNullOrBlank()) "$label — $detail" else label
    Text(text, style = MaterialTheme.typography.labelSmall, color = color)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // ------------------------------------------------------------ Section 1: Guide
        Text("AI Guide", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
        HermesStatusLine(hermesStatus, hermesDetail)
        Spacer(Modifier.height(8.dp))

        if (hermesStatus == HermesStatus.NOT_CONFIGURED || hermesStatus == HermesStatus.BAD_TOKEN) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                    .padding(12.dp)
            ) {
                Text(
                    "Enter your Nexus hub token once — Hermes credentials are provisioned automatically.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tokenDraft,
                    onValueChange = { tokenDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Hub token", fontSize = 11.sp) }
                )
                Spacer(Modifier.height(8.dp))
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
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(transcriptScroll),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (transcript.isEmpty()) {
                    Text(
                        "Ask the guide about your bench — place parts, wire circuits, write code, or explain checks. Every action is shown live, announced here, and undoable.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    for (entry in transcript) {
                        when (entry) {
                            is TranscriptEntry.User -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .padding(8.dp)
                            ) {
                                Text("You", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text(entry.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                            is TranscriptEntry.AgentSaid -> Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                                    .padding(8.dp)
                            ) {
                                Text("Guide", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                                Text(entry.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                            is TranscriptEntry.AgentDid -> Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (entry.ok) Color(0xFFE8F5E9) else Color(0xFFFFEBEE),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (entry.ok) "🔧 ✓ ${entry.announcement}" else "🔧 ✗ ${entry.announcement}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.ok) Color(0xFF1B5E20) else MaterialTheme.colorScheme.error
                                )
                            }
                            is TranscriptEntry.Note -> Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFFFF8E1), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    entry.text,
                                    style = MaterialTheme.typography.labelSmall,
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
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    "Guide is thinking…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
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
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))

        Text("Teach", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(8.dp))

        val activeTeach = teachState
        if (activeTeach == null) {
            for (lesson in LESSONS) {
                val boardMatches = project.boardId == lesson.requiredBoardId
                val isAdvancedTour = lesson.requiredProjectId != null
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isAdvancedTour) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(10.dp)
                        )
                        .border(
                            width = if (isAdvancedTour) 1.dp else 0.dp,
                            color = if (isAdvancedTour) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            lesson.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "${lesson.steps.size} steps",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (isAdvancedTour) {
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    "Advanced Build tour",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    boardById(lesson.requiredBoardId).name,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(lesson.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    if (boardMatches) {
                        Button(onClick = { vm.startLesson(lesson) }) {
                            Text("Start lesson")
                        }
                    } else {
                        Text(
                            teachMismatch
                                ?: "This lesson uses ${boardById(lesson.requiredBoardId).name}, but the open project uses ${boardById(project.boardId).name}.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(Modifier.height(8.dp))
                        if (lesson.requiredProjectId == null) {
                            Button(onClick = { vm.startLessonOnFreshBoard(lesson) }) {
                                Text("Open fresh DevKitC project")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(activeTeach.lesson.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(activeTeach.progressLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                // Subtle warm progress track
                val progressFrac = if (activeTeach.totalSteps > 0) {
                    if (activeTeach.finished) 1f else ((activeTeach.stepIndex + 1).toFloat() / activeTeach.totalSteps.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFrac)
                            .height(4.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                    )
                }
                if (!activeTeach.lastExplainAfter.isNullOrBlank() && !activeTeach.finished) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "What that block just did: ${activeTeach.lastExplainAfter}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF1B5E20),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFE8F5E9), RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                val step = activeTeach.currentStep
                if (activeTeach.finished || step == null) {
                    Text("Lesson complete!", style = MaterialTheme.typography.titleSmall, color = Color(0xFF1B5E20))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Your bench stays right as you built it. Keep experimenting with the World sliders or ask the Guide to extend it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.startLesson(activeTeach.lesson) }) { Text("Restart") }
                        OutlinedButton(onClick = { vm.exitLesson() }) { Text("Exit lesson") }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            step.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (step is LessonStep.HighlightPart) {
                            // Keeps the Phase 5 cyan highlight cue linking the card to the glowing part on the bench.
                            Row(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                                    .border(1.dp, Color(0xFF00ACC1), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(Modifier.size(7.dp).background(Color(0xFF00E5FF), CircleShape))
                                Text(
                                    "On bench",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(step.instruction, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    if (step is LessonStep.SetCode && step.explainBefore.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            step.explainBefore,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))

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
        LiveSessionStatus.ERROR -> Triple("ERROR", MaterialTheme.colorScheme.error, Color.White)
        LiveSessionStatus.OFF -> Triple("OFF", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Live session", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Box(
            modifier = Modifier
                .background(badgeBg, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(badgeLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = badgeFg)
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
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (state.status == LiveSessionStatus.ON || state.status == LiveSessionStatus.ERROR) FontWeight.Medium else FontWeight.Normal,
        color = when (state.status) {
            LiveSessionStatus.ON -> Color(0xFF1B5E20)
            LiveSessionStatus.ERROR -> MaterialTheme.colorScheme.error
            LiveSessionStatus.CONNECTING -> Color(0xFF1565C0)
            LiveSessionStatus.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    )
    Spacer(Modifier.height(8.dp))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (state.status == LiveSessionStatus.ON) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(10.dp)
            )
            .padding(12.dp)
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
        Spacer(Modifier.height(8.dp))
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            "Projects",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(4.dp)
        )
        Text(
            "Board on the bench: ${boardById(current.boardId).name}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(4.dp)
        )
        for (p in projects) {
            val isCurrent = p.id == current.id
            val benches = p.effectiveBenches()
            val isFlagship = p.assembly != null || benches.size >= 2
            val cardShape = RoundedCornerShape(10.dp)
            if (isFlagship) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(cardShape)
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.07f),
                            cardShape
                        )
                        .border(
                            width = if (isCurrent) 1.5.dp else 1.dp,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            shape = cardShape
                        )
                        .clickable { vm.openProject(p.id) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Miniature articulated arm glyph for flagship Advanced Build projects
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(9.dp))
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        FlagshipArmGlyph(
                            primary = MaterialTheme.colorScheme.primary,
                            accent = MaterialTheme.colorScheme.tertiary,
                            ink = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            p.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    "Advanced Build",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            if (benches.size >= 2) {
                                Box(
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        "${benches.size} boards",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        Text(
                            benches.joinToString(" · ") { it.name },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    if (!isCurrent && projects.size > 1) {
                        Text(
                            "Delete",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.clickable { vm.deleteProject(p.id) }
                        )
                    }
                }
            } else {
                val boardDef = remember(p.boardId) { boardById(p.boardId) }
                val pcbColor = remember(p.boardId) { Color(boardAppearance(boardDef).fill) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(8.dp)
                        )
                        .border(
                            width = if (isCurrent) 1.dp else 0.dp,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else Color.Transparent,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { vm.openProject(p.id) }
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(pcbColor, RoundedCornerShape(3.dp))
                            .border(1.dp, Color(0x886B6257), RoundedCornerShape(3.dp))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            p.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            boardDef.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!isCurrent && projects.size > 1) {
                        Text(
                            "Delete",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.clickable { vm.deleteProject(p.id) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = onNewProject, modifier = Modifier.fillMaxWidth()) { Text("New project") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onRename, modifier = Modifier.fillMaxWidth()) { Text("Rename current project") }
        Spacer(Modifier.height(12.dp))
        BoardsSection(vm)
        LinksSection(vm)
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(8.dp))
        Text("Bench packs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(
            "Share this project (board, parts, wires and code) as a single JSON file, or import one as a new project.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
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
                style = MaterialTheme.typography.labelSmall,
                color = if (packStatus.first) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(8.dp))
        Text("BenchCore address", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(
            "WebSocket endpoint for Arduino C++ builds (persisted on this device).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(8.dp))
        val update by vm.updateState.collectAsState()
        OutlinedButton(onClick = { vm.checkForUpdates(manual = true) }, modifier = Modifier.fillMaxWidth()) {
            Text("Check for updates (installed ${vm.installedVersion})")
        }
        when (val u = update) {
            is AppViewModel.UpdateState.Checking -> Text("Checking…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is AppViewModel.UpdateState.UpToDate -> Text("You're on the latest version.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is AppViewModel.UpdateState.Failed -> Text(u.message, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            is AppViewModel.UpdateState.Available -> Text("Version ${u.release.version} is available — use the banner at the top.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Unit
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Projects autosave to this device as you work.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FlagshipArmGlyph(primary: Color, accent: Color, ink: Color) {
    Canvas(modifier = Modifier.size(28.dp)) {
        val w = size.width
        val h = size.height
        // Ground base block
        drawLine(ink.copy(alpha = 0.7f), Offset(w * 0.16f, h * 0.86f), Offset(w * 0.62f, h * 0.86f), strokeWidth = 3.2f, cap = StrokeCap.Round)
        val base = Offset(w * 0.36f, h * 0.80f)
        val elbow = Offset(w * 0.28f, h * 0.42f)
        val wrist = Offset(w * 0.66f, h * 0.28f)
        val head = Offset(w * 0.82f, h * 0.36f)
        // Tapered arm segments
        drawLine(primary, base, elbow, strokeWidth = 4.2f, cap = StrokeCap.Round)
        drawLine(primary, elbow, wrist, strokeWidth = 3.4f, cap = StrokeCap.Round)
        drawLine(primary, wrist, head, strokeWidth = 2.6f, cap = StrokeCap.Round)
        // Joint pins
        for (p in listOf(base, elbow, wrist)) {
            drawCircle(Color.White, 2.3f, p)
            drawCircle(primary, 2.3f, p, style = Stroke(1.3f))
        }
        // Sensor head + eye dot
        drawCircle(ink, 4.2f, head)
        drawCircle(accent, 1.9f, head)
    }
}

@Composable
private fun FlashStepBadge(number: Int, completed: Boolean, active: Boolean) {
    val colors = MaterialTheme.colorScheme
    val bg = when {
        completed -> Color(0xFF2E7D32)
        active -> colors.primary
        else -> colors.surface
    }
    val fg = when {
        completed || active -> Color.White
        else -> colors.onSurfaceVariant
    }
    val borderColor = when {
        completed -> Color(0xFF2E7D32)
        active -> colors.primary
        else -> colors.outline
    }
    Box(
        modifier = Modifier
            .size(22.dp)
            .background(bg, CircleShape)
            .border(1.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (completed) "✓" else "$number",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = fg
        )
    }
}

/** "Flash to a real board": calm 4-step workbench flow — Pi connection, board nameplate, confirm + flash, result & history. */
@Composable
fun FlashSection(vm: AppViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val project by vm.project.collectAsState()
    val full by vm.fullProject.collectAsState()
    val settings by vm.flashSettingsState.collectAsState()
    val health by vm.flashHealthLine.collectAsState()
    val devices by vm.flashDevices.collectAsState()
    val status by vm.flashStatus.collectAsState()
    val log by vm.flashLog.collectAsState()
    val busy by vm.flashBusy.collectAsState()
    val engine by vm.activeEngine.collectAsState()
    val mono = FontFamily.Monospace
    val colors = MaterialTheme.colorScheme
    var urlDraft by remember(settings.baseUrl) { mutableStateOf(settings.baseUrl) }
    var tokenDraft by remember(settings.token) { mutableStateOf(settings.token) }
    var arduino by remember(engine) { mutableStateOf(engine == com.jondude.esp32projectmaker.runtime.RunEngine.ARDUINO) }
    var withFirmware by remember { mutableStateOf(false) }
    var selectedMac by remember { mutableStateOf<String?>(null) }
    var exportNote by remember { mutableStateOf<String?>(null) }
    val language = if (arduino) com.jondude.esp32projectmaker.data.LANG_ARDUINO else com.jondude.esp32projectmaker.data.LANG_MICROPYTHON
    val selected = devices.firstOrNull { it.mac == selectedMac }

    LaunchedEffect(Unit) { vm.refreshFlashHealth() }

    val piReady = health.startsWith("flashd", ignoreCase = true)
    val boardFound = devices.isNotEmpty()
    val boardReady = selected != null
    val hasResult = log.isNotBlank() || full.flashRecords.isNotEmpty()

    Spacer(Modifier.height(10.dp))
    Text("Flash to a real board", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
    Spacer(Modifier.height(2.dp))
    Text(
        "Sends this bench's code to a board plugged into the bench Pi. Flashing targets the board you're viewing.",
        style = MaterialTheme.typography.labelSmall,
        color = colors.onSurfaceVariant
    )
    Spacer(Modifier.height(10.dp))

    // Calm 4-step progress strip
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val steps = listOf(
            Triple(1, "Pi", piReady to !piReady),
            Triple(2, "Board", boardReady to (piReady && !boardReady)),
            Triple(3, "Flash", (hasResult && !busy) to (boardReady && !hasResult)),
            Triple(4, "Result", (hasResult && !busy) to busy)
        )
        for ((num, label, statePair) in steps) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                FlashStepBadge(number = num, completed = statePair.first, active = statePair.second)
                Text(
                    label,
                    fontSize = 11.sp,
                    fontWeight = if (statePair.second || statePair.first) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (statePair.second || statePair.first) colors.onSurface else colors.onSurfaceVariant
                )
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    // ------------------------------------------------------------ Step 1: Pi connection
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlashStepBadge(number = 1, completed = piReady, active = !piReady)
            Text("Pi connection", style = MaterialTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .background(if (piReady) Color(0xFF2E7D32) else Color(0xFF8D6E63), CircleShape)
                )
                Text(
                    if (piReady) "Connected" else "Waiting",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (piReady) Color(0xFF2E7D32) else colors.onSurfaceVariant
                )
            }
        }
        OutlinedTextField(
            value = urlDraft, onValueChange = { urlDraft = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(fontFamily = mono, fontSize = 12.sp),
            label = { Text("Pi address", fontSize = 11.sp) }
        )
        OutlinedTextField(
            value = tokenDraft, onValueChange = { tokenDraft = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            textStyle = TextStyle(fontFamily = mono, fontSize = 12.sp),
            label = { Text("Token", fontSize = 11.sp) }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.saveFlashSettings(urlDraft, tokenDraft) }) { Text("Save") }
            Text(
                health,
                style = MaterialTheme.typography.labelSmall,
                color = if (piReady) Color(0xFF2E7D32) else colors.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
    }

    Spacer(Modifier.height(10.dp))

    // ------------------------------------------------------------ Step 2: Board found (nameplates)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlashStepBadge(number = 2, completed = boardReady, active = piReady && !boardReady)
            Text("Board found", style = MaterialTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { vm.detectBoards() }, enabled = !busy) {
                Text("Detect boards", fontSize = 12.sp)
            }
        }
        if (devices.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.outline.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Text(
                    if (status.isBlank()) "No boards found — plug a board into the Pi and tap Detect boards." else status,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        } else {
            for (d in devices) {
                val isSelected = d.mac == selectedMac
                val plateShape = RoundedCornerShape(9.dp)
                // Industrial board identity nameplate: chip, MAC, port, flash size
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(plateShape)
                        .background(
                            if (isSelected) colors.primary.copy(alpha = 0.13f) else colors.surface,
                            plateShape
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) colors.primary else colors.outline,
                            shape = plateShape
                        )
                        .clickable { selectedMac = d.mac }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(if (isSelected) colors.primary else colors.outline, CircleShape)
                            )
                            Text(
                                d.chip.ifBlank { "ESP32 board" },
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (d.flashSize.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .background(colors.surfaceVariant, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        d.flashSize,
                                        fontFamily = mono,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .background(colors.primary, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("Selected", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.onPrimary)
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.55f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("MAC", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
                            Text(d.mac, fontFamily = mono, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                        }
                        Column {
                            Text("PORT", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
                            Text(d.port, fontFamily = mono, fontSize = 11.sp, color = colors.onSurface)
                        }
                    }
                }
            }
            if (status.isNotBlank()) {
                Text(status, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    // ------------------------------------------------------------ Step 3: Confirm + flash
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlashStepBadge(number = 3, completed = hasResult && !busy, active = boardReady && !busy)
            Text("Confirm & flash", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        }
        // Calm warm segmented language picker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface, RoundedCornerShape(9.dp))
                .border(1.dp, colors.outline, RoundedCornerShape(9.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (!arduino) colors.primary else Color.Transparent)
                    .clickable { arduino = false }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "MicroPython",
                    fontSize = 12.sp,
                    fontWeight = if (!arduino) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (!arduino) colors.onPrimary else colors.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (arduino) colors.primary else Color.Transparent)
                    .clickable { arduino = true }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Arduino",
                    fontSize = 12.sp,
                    fontWeight = if (arduino) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (arduino) colors.onPrimary else colors.onSurfaceVariant
                )
            }
        }
        if (!arduino) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(checked = withFirmware, onCheckedChange = { withFirmware = it })
                Text("Flash firmware too", style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
            }
        } else {
            Text(
                "Arduino sketches compile on the home stack first (BenchSensors is simulator-only and is refused there).",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
        if (selected != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Target: ${selected.chip} (${selected.mac})",
                        fontFamily = mono,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        "Bench: ${project.name} · ${if (arduino) "Arduino sketch" else if (withFirmware) "MicroPython + firmware" else "MicroPython files"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
        Button(
            onClick = { selected?.let { vm.flashToBoard(it, language, withFirmware) } },
            enabled = selected != null && !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 2.dp,
                    color = colors.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Flashing…")
            } else {
                Text(if (selected != null) "Flash to ${selected.mac}" else "Select a board above to flash")
            }
        }
        OutlinedButton(
            onClick = {
                val err = shareFlashPackage(context, project.name, vm.exportFlashPackage(language))
                exportNote = err ?: "Exported the flash package."
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Export flash package") }
        exportNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant) }
    }

    Spacer(Modifier.height(10.dp))

    // ------------------------------------------------------------ Step 4: Result (job log + tidy history)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlashStepBadge(number = 4, completed = hasResult && !busy, active = busy)
            Text("Result & history", style = MaterialTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
            if (busy) {
                Text("Running…", style = MaterialTheme.typography.labelSmall, color = colors.primary)
            }
        }
        if (log.isNotBlank()) {
            val scroll = rememberScrollState()
            LaunchedEffect(log.length) { scroll.scrollTo(scroll.maxValue) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(EditorSurface)
                    .border(1.dp, EditorBorder, RoundedCornerShape(10.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF24211D))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("JOB LOG", fontFamily = mono, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = EditorPlaceholder)
                    if (busy) {
                        Text("LIVE", fontFamily = mono, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF69F0AE))
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(155.dp)
                        .padding(8.dp)
                ) {
                    Text(
                        log,
                        color = EditorText,
                        fontFamily = mono,
                        fontSize = 11.sp,
                        modifier = Modifier.verticalScroll(scroll)
                    )
                }
            }
        } else {
            Text(
                "Job output from flashd will stream here once you start a flash.",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
        if (full.flashRecords.isNotEmpty()) {
            HorizontalDivider(color = colors.outline.copy(alpha = 0.7f))
            Text("Flash history", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US) }
            for (r in full.flashRecords.asReversed()) {
                val resLower = r.result.lowercase()
                val (pillBg, pillFg) = when {
                    resLower.contains("ok") || resLower.contains("pass") || resLower.contains("done") || resLower.contains("verif") ->
                        Color(0xFFE8F5E9) to Color(0xFF1B5E20)
                    resLower.contains("export") ->
                        colors.secondary.copy(alpha = 0.16f) to colors.secondary
                    else ->
                        Color(0xFFFFEBEE) to colors.error
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, colors.outline.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            fmt.format(java.util.Date(r.flashedAtEpochMs)),
                            fontFamily = mono,
                            fontSize = 10.5.sp,
                            color = colors.onSurfaceVariant
                        )
                        Box(
                            modifier = Modifier
                                .background(pillBg, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(r.result, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = pillFg)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${r.benchId} · ${r.boardMac.ifBlank { "no board" }}",
                            fontFamily = mono,
                            fontSize = 10.5.sp,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (r.packageHash.isNotBlank()) {
                            Text(
                                r.packageHash.take(8),
                                fontFamily = mono,
                                fontSize = 10.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
