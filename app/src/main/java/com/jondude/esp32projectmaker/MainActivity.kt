package com.jondude.esp32projectmaker

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import com.jondude.esp32projectmaker.domain.Severity
import com.jondude.esp32projectmaker.ui.AgentPanel
import com.jondude.esp32projectmaker.ui.AppViewModel
import com.jondude.esp32projectmaker.ui.BoardPickerPanel
import com.jondude.esp32projectmaker.ui.CodePanel
import com.jondude.esp32projectmaker.ui.EnvironmentPanel
import com.jondude.esp32projectmaker.ui.PartsBinPanel
import com.jondude.esp32projectmaker.ui.ProjectMenuPanel
import com.jondude.esp32projectmaker.ui.ValidationPanel
import com.jondude.esp32projectmaker.ui.Workbench

private val WarmLightColorScheme = lightColorScheme(
    primary = Color(0xFF00696D),
    onPrimary = Color.White,
    secondary = Color(0xFF8A6D3B),
    tertiary = Color(0xFF9C5700),
    background = Color(0xFFFAF6EF),
    surface = Color(0xFFFFFBF2),
    surfaceVariant = Color(0xFFEFE8D8),
    onBackground = Color(0xFF2B2620),
    onSurface = Color(0xFF2B2620),
    onSurfaceVariant = Color(0xFF6B6257),
    outline = Color(0xFFD8CFBB),
    error = Color(0xFFB3261E)
)

private val WarmTypography = Typography().let { base ->
    base.copy(
        titleMedium = base.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp),
        bodySmall = base.bodySmall.copy(fontSize = 12.5.sp),
        labelLarge = base.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium)
    )
}

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = WarmLightColorScheme,
                typography = WarmTypography
            ) {
                val sizeClass = calculateWindowSizeClass(this)
                AppRoot(sizeClass)
            }
        }
    }
}

private enum class Sheet { PROJECTS, BOARDS, PARTS, CHECKS, CODE, WORLD, AGENT }
private enum class SideTab { CHECKS, CODE, WORLD, AGENT }
private enum class LeftTab { PARTS, BOARDS }
private enum class MediumTab(val label: String) { PARTS("Parts"), BOARDS("Boards"), CHECKS("Checks"), CODE("Code"), WORLD("World"), GUIDE("Guide") }

@Composable
private fun RightPane(vm: AppViewModel, sideTab: SideTab, onTab: (SideTab) -> Unit, issueCount: Int) {
    TabRow(selectedTabIndex = sideTab.ordinal) {
        Tab(
            selected = sideTab == SideTab.CHECKS,
            onClick = { onTab(SideTab.CHECKS) },
            text = {
                Row {
                    Text("Checks")
                    if (issueCount > 0) Badge(modifier = Modifier.padding(start = 4.dp)) { Text("$issueCount") }
                }
            }
        )
        Tab(selected = sideTab == SideTab.CODE, onClick = { onTab(SideTab.CODE) }, text = { Text("Code") })
        Tab(selected = sideTab == SideTab.WORLD, onClick = { onTab(SideTab.WORLD) }, text = { Text("World") })
        Tab(selected = sideTab == SideTab.AGENT, onClick = { onTab(SideTab.AGENT) }, text = { Text("Guide") })
    }
    AnimatedContent(
        targetState = sideTab,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            (fadeIn(tween(150)) + slideInVertically(tween(150)) { it / 24 }) togetherWith fadeOut(tween(120))
        },
        label = "rightPaneTab"
    ) { tab ->
        when (tab) {
            SideTab.CHECKS -> ValidationPanel(vm)
            SideTab.CODE -> CodePanel(vm)
            SideTab.WORLD -> EnvironmentPanel(vm)
            SideTab.AGENT -> AgentPanel(vm)
        }
    }
}

/** "Version X.Y.Z available — Update / Dismiss" strip at the top of the app (also shows download progress and errors). */
@Composable
private fun UpdateBanner(vm: AppViewModel) {
    val state by vm.updateState.collectAsState()
    val (text, showUpdate) = when (val u = state) {
        is AppViewModel.UpdateState.Available -> "Version ${u.release.version} available" to true
        is AppViewModel.UpdateState.Downloading -> "Downloading version ${u.release.version}… ${(u.progress * 100).toInt()}%" to false
        is AppViewModel.UpdateState.Failed -> u.message to false
        else -> return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (showUpdate) "$text — Update" else text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (showUpdate) TextButton(onClick = { vm.startUpdate() }) { Text("Update") }
        if (state !is AppViewModel.UpdateState.Downloading) TextButton(onClick = { vm.dismissUpdate() }) { Text("Dismiss") }
    }
}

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
    var leftTab by remember { mutableStateOf(LeftTab.PARTS) }
    var mediumTab by remember { mutableStateOf(MediumTab.PARTS) }
    var showNew by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var packStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val context = LocalContext.current

    val importPackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = try {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        } catch (e: Throwable) {
            packStatus = false to "Could not read that file: ${e.message ?: e}"
            return@rememberLauncherForActivityResult
        }
        if (text == null) {
            packStatus = false to "Could not open the selected file."
            return@rememberLauncherForActivityResult
        }
        val err = vm.importBenchPack(text)
        packStatus = if (err == null) {
            true to "Imported '${vm.project.value.name}'."
        } else {
            false to err
        }
    }

    val expanded = sizeClass.widthSizeClass == WindowWidthSizeClass.Expanded
    val medium = sizeClass.widthSizeClass == WindowWidthSizeClass.Medium
    val tablet = expanded || medium

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Header: project name (tap for the project menu).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text(
                    "ESP32 Project Maker",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { sheet = Sheet.PROJECTS }) { Text("Projects") }
            if (!tablet) {
                TextButton(onClick = { sheet = Sheet.BOARDS }) { Text("Board") }
            }
        }

        UpdateBanner(vm)

        if (expanded) {
            // Tablet: the bench dominates. Left ~260dp = Boards/Parts switch; right ~320dp = Checks/Code/World/Guide pane.
            // Both are real panes in the row — nothing floats over the bench.
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(modifier = Modifier.width(260.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface)) {
                    TabRow(selectedTabIndex = leftTab.ordinal) {
                        Tab(selected = leftTab == LeftTab.PARTS, onClick = { leftTab = LeftTab.PARTS }, text = { Text("Parts") })
                        Tab(selected = leftTab == LeftTab.BOARDS, onClick = { leftTab = LeftTab.BOARDS }, text = { Text("Boards") })
                    }
                    AnimatedContent(
                        targetState = leftTab,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (fadeIn(tween(150)) + slideInVertically(tween(150)) { it / 24 }) togetherWith fadeOut(tween(120))
                        },
                        label = "leftPaneTab"
                    ) { tab ->
                        when (tab) {
                            LeftTab.PARTS -> PartsBinPanel(vm)
                            LeftTab.BOARDS -> BoardPickerPanel(vm)
                        }
                    }
                }
                Workbench(vm, modifier = Modifier.weight(1f).fillMaxHeight())
                Column(modifier = Modifier.width(320.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface)) {
                    RightPane(vm, sideTab, { sideTab = it }, errorCount + warnCount)
                }
            }
        } else if (medium) {
            // Mid-width tablet / split screen: bench + ONE inline pane with every tab (still no overlays).
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Workbench(vm, modifier = Modifier.weight(1f).fillMaxHeight())
                Column(modifier = Modifier.width(300.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface)) {
                    ScrollableTabRow(selectedTabIndex = mediumTab.ordinal, edgePadding = 0.dp) {
                        for (t in MediumTab.entries) {
                            Tab(selected = mediumTab == t, onClick = { mediumTab = t }, text = { Text(t.label) })
                        }
                    }
                    AnimatedContent(
                        targetState = mediumTab,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (fadeIn(tween(150)) + slideInVertically(tween(150)) { it / 24 }) togetherWith fadeOut(tween(120))
                        },
                        label = "mediumPaneTab"
                    ) { tab ->
                        when (tab) {
                            MediumTab.PARTS -> PartsBinPanel(vm)
                            MediumTab.BOARDS -> BoardPickerPanel(vm)
                            MediumTab.CHECKS -> ValidationPanel(vm)
                            MediumTab.CODE -> CodePanel(vm)
                            MediumTab.WORLD -> EnvironmentPanel(vm)
                            MediumTab.GUIDE -> AgentPanel(vm)
                        }
                    }
                }
            }
        } else {
            // Phone: bench fills the screen; everything else is a bottom sheet.
            Workbench(vm, modifier = Modifier.weight(1f).fillMaxWidth())
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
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
                TextButton(onClick = { sheet = Sheet.WORLD }, modifier = Modifier.weight(1f)) { Text("World") }
                TextButton(onClick = { sheet = Sheet.AGENT }, modifier = Modifier.weight(1f)) { Text("Guide") }
            }
        }
    }

    if (sheet != null) {
        ModalBottomSheet(
            onDismissRequest = { sheet = null; packStatus = null },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            when (sheet) {
                Sheet.PROJECTS -> ProjectMenuPanel(
                    vm,
                    onNewProject = { showNew = true },
                    onRename = { showRename = true },
                    onExportPack = {
                        val err = shareBenchPack(context, project.name, vm.exportBenchPack())
                        packStatus = if (err == null) {
                            true to "Exported '${project.name}' bench pack."
                        } else {
                            false to err
                        }
                    },
                    onImportPack = {
                        importPackLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                    packStatus = packStatus
                )
                Sheet.BOARDS -> BoardPickerPanel(vm)
                Sheet.PARTS -> PartsBinPanel(vm)
                Sheet.CHECKS -> ValidationPanel(vm)
                Sheet.CODE -> CodePanel(vm)
                Sheet.WORLD -> EnvironmentPanel(vm)
                Sheet.AGENT -> AgentPanel(vm)
                null -> Unit
            }
        }
    }

    if (showNew) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNew = false },
            containerColor = MaterialTheme.colorScheme.surface,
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
            containerColor = MaterialTheme.colorScheme.surface,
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

private fun shareBenchPack(context: Context, projectName: String, packJson: String): String? {
    return try {
        val dir = File(context.cacheDir, "packs").apply { mkdirs() }
        val safeName = projectName
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "bench-pack" }
        val file = File(dir, "$safeName.benchpack.json")
        file.writeText(packJson, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$projectName — ESP32 bench pack")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share bench pack"))
        null
    } catch (e: Throwable) {
        "Export failed: ${e.message ?: e}"
    }
}

/** Writes a flash package request JSON to cacheDir/packs and opens the share sheet; returns an error message or null. */
internal fun shareFlashPackage(context: Context, projectName: String, packageJson: String): String? {
    return try {
        val dir = File(context.cacheDir, "packs").apply { mkdirs() }
        val safeName = projectName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "flash-package" }
        val file = File(dir, "$safeName.flashpackage.json")
        file.writeText(packageJson, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$projectName — ESP32 flash package")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share flash package"))
        null
    } catch (e: Throwable) {
        "Export failed: ${e.message ?: e}"
    }
}
