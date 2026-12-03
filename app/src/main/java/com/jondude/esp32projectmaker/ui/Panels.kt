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
import androidx.compose.material3.Text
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
                Text(board.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(board.chip, fontSize = 11.sp, color = Color(0xFF6A1B9A))
                Text(board.description, fontSize = 11.sp, color = Color.DarkGray)
                Text("${board.pins.size} pins", fontSize = 10.sp, color = Color.Gray)
            }
        }
    }
}

@Composable
fun PartsBinPanel(vm: AppViewModel) {
    val wireColor by vm.wireColor.collectAsState()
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
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(part.name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(part.description, fontSize = 10.sp, color = Color.DarkGray, maxLines = 2)
                    }
                    Text("+ Add", fontSize = 12.sp, color = Color(0xFF1565C0), modifier = Modifier.padding(start = 8.dp))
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
fun CodePanel() {
    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Text("Code", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Two real runtimes are planned, and both drive this exact bench:",
            fontSize = 13.sp
        )
        Spacer(Modifier.height(10.dp))
        Text("MicroPython — Phase 2", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "A real MicroPython interpreter embedded in the app, with a virtual machine module bound to the pins and parts on this bench. Your Python will actually run — this button does nothing yet, on purpose.",
            fontSize = 12.sp, color = Color.DarkGray
        )
        Spacer(Modifier.height(6.dp))
        Button(onClick = {}, enabled = false) { Text("Run MicroPython (Phase 2)") }
        Spacer(Modifier.height(14.dp))
        Text("Arduino C++ — Phase 3", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Sketches will compile and run on the home stack (BenchCore on Athena) against a simulated Arduino core, with pin states and Serial streamed back here. No phone can emulate an ESP32 chip, so the heavy lifting lives at home.",
            fontSize = 12.sp, color = Color.DarkGray
        )
        Spacer(Modifier.height(6.dp))
        Button(onClick = {}, enabled = false) { Text("Compile & run Arduino (Phase 3)") }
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
    Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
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
        Text(
            "Projects autosave to this device as you work.",
            fontSize = 11.sp, color = Color.Gray
        )
    }
}
