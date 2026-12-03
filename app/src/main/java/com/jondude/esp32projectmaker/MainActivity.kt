package com.jondude.esp32projectmaker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.ui.AgentPanel
import com.jondude.esp32projectmaker.ui.AppViewModel
import com.jondude.esp32projectmaker.ui.BoardPickerPanel
import com.jondude.esp32projectmaker.ui.CodePanel
import com.jondude.esp32projectmaker.ui.PartsBinPanel
import com.jondude.esp32projectmaker.ui.ProjectMenuPanel
import com.jondude.esp32projectmaker.ui.ValidationPanel
import com.jondude.esp32projectmaker.ui.Workbench

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                val sizeClass = calculateWindowSizeClass(this)
                AppRoot(sizeClass)
            }
        }
    }
}

private enum class Sheet { PROJECTS, BOARDS, PARTS, CHECKS, CODE, AGENT }
private enum class SideTab { CHECKS, CODE, AGENT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(sizeClass: WindowSizeClass) {
    val vm: AppViewModel = viewModel()
    val project by vm.project.collectAsState()
    val findings by vm.findings.collectAsState()
    val errorCount = findings.count { it.severity == Severity.ERROR }
    val warnCount = findings.count { it.severity == Severity.WARNING }

    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var sideTab by remember { mutableStateOf(SideTab.CHECKS) }
    var showNew by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }

    val expanded = sizeClass.widthSizeClass == WindowWidthSizeClass.Expanded

    Column(modifier = Modifier.fillMaxSize()) {
        // Header: project name (tap for the project menu).
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    project.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text("ESP32 Project Maker — Phase 1 bench", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { sheet = Sheet.PROJECTS }) { Text("Projects") }
            if (!expanded) {
                TextButton(onClick = { sheet = Sheet.BOARDS }) { Text("Board") }
            }
        }

        if (expanded) {
            // Tablet: bin + boards left, bench centre, checks/code/agent right.
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(modifier = Modifier.width(300.dp).fillMaxHeight()) {
                    BoardPickerPanel(vm)
                }
                Column(modifier = Modifier.width(300.dp).fillMaxHeight()) {
                    PartsBinPanel(vm)
                }
                Workbench(vm, modifier = Modifier.weight(1f).fillMaxHeight())
                Column(modifier = Modifier.width(340.dp).fillMaxHeight()) {
                    TabRow(selectedTabIndex = sideTab.ordinal) {
                        Tab(
                            selected = sideTab == SideTab.CHECKS,
                            onClick = { sideTab = SideTab.CHECKS },
                            text = {
                                Row {
                                    Text("Checks")
                                    if (errorCount + warnCount > 0) {
                                        Badge(modifier = Modifier.padding(start = 4.dp)) {
                                            Text("${errorCount + warnCount}")
                                        }
                                    }
                                }
                            }
                        )
                        Tab(selected = sideTab == SideTab.CODE, onClick = { sideTab = SideTab.CODE }, text = { Text("Code") })
                        Tab(selected = sideTab == SideTab.AGENT, onClick = { sideTab = SideTab.AGENT }, text = { Text("Guide") })
                    }
                    when (sideTab) {
                        SideTab.CHECKS -> ValidationPanel(vm)
                        SideTab.CODE -> CodePanel()
                        SideTab.AGENT -> AgentPanel()
                    }
                }
            }
        } else {
            // Phone: bench fills the screen; everything else is a bottom sheet.
            Workbench(vm, modifier = Modifier.weight(1f).fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                TextButton(onClick = { sheet = Sheet.PARTS }, modifier = Modifier.weight(1f)) { Text("Parts") }
                TextButton(onClick = { sheet = Sheet.CHECKS }, modifier = Modifier.weight(1f)) {
                    Row {
                        Text("Checks")
                        if (errorCount + warnCount > 0) {
                            Badge(modifier = Modifier.padding(start = 4.dp)) { Text("${errorCount + warnCount}") }
                        }
                    }
                }
                TextButton(onClick = { sheet = Sheet.CODE }, modifier = Modifier.weight(1f)) { Text("Code") }
                TextButton(onClick = { sheet = Sheet.AGENT }, modifier = Modifier.weight(1f)) { Text("Guide") }
            }
        }
    }

    if (sheet != null) {
        ModalBottomSheet(onDismissRequest = { sheet = null }) {
            when (sheet) {
                Sheet.PROJECTS -> ProjectMenuPanel(
                    vm,
                    onNewProject = { showNew = true },
                    onRename = { showRename = true }
                )
                Sheet.BOARDS -> BoardPickerPanel(vm)
                Sheet.PARTS -> PartsBinPanel(vm)
                Sheet.CHECKS -> ValidationPanel(vm)
                Sheet.CODE -> CodePanel()
                Sheet.AGENT -> AgentPanel()
                null -> Unit
            }
        }
    }

    if (showNew) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("New project") },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Project name") }, singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.newProject(name, project.boardId)
                    showNew = false
                    sheet = null
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancel") } }
        )
    }

    if (showRename) {
        var name by remember { mutableStateOf(project.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename project") },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Project name") }, singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameProject(name)
                    showRename = false
                    sheet = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } }
        )
    }
}
