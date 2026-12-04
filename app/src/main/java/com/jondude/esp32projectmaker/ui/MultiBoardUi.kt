package com.jondude.esp32projectmaker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jondude.esp32projectmaker.data.ALL_BOARDS
import com.jondude.esp32projectmaker.data.boardAppearance
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.model.BoardLink
import com.jondude.esp32projectmaker.model.LINK_KINDS
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.effectiveBenches
import com.jondude.esp32projectmaker.runtime.RunLock
import java.util.UUID

/** Board-tab strip above the bench: tap a board to edit it. Only shown for 2+ boards; disabled while running. */
@Composable
fun BoardSwitcher(vm: AppViewModel) {
    val full by vm.fullProject.collectAsState()
    val active by vm.activeBenchId.collectAsState()
    val runState by vm.runState.collectAsState()
    val benches = full.effectiveBenches()
    if (benches.size < 2) return
    val enabled = RunLock.canEdit(runState)
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (b in benches) {
                    val isSelected = b.benchId == active
                    val boardDef = remember(b.boardId) { boardById(b.boardId) }
                    val pcbColor = remember(b.boardId) { Color(boardAppearance(boardDef).fill) }
                    val tabBg by animateColorAsState(
                        targetValue = when {
                            isSelected && enabled -> colors.primary.copy(alpha = 0.14f)
                            isSelected -> Color(0xFFF7E3B8)
                            else -> colors.surfaceVariant.copy(alpha = 0.72f)
                        },
                        animationSpec = tween(160),
                        label = "boardTabBg"
                    )
                    val tabBorder by animateColorAsState(
                        targetValue = when {
                            isSelected && enabled -> colors.primary
                            isSelected -> Color(0xFFC89B4B)
                            else -> colors.outline
                        },
                        animationSpec = tween(160),
                        label = "boardTabBorder"
                    )
                    val labelColor by animateColorAsState(
                        targetValue = when {
                            !enabled && isSelected -> Color(0xFF7A4500)
                            !enabled -> colors.onSurfaceVariant
                            isSelected -> colors.primary
                            else -> colors.onSurface
                        },
                        animationSpec = tween(160),
                        label = "boardTabText"
                    )
                    val tabShape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .alpha(if (enabled || isSelected) 1f else 0.55f)
                            .clip(tabShape)
                            .background(tabBg, tabShape)
                            .border(if (isSelected) 1.5.dp else 1.dp, tabBorder, tabShape)
                            .clickable(enabled = enabled) { vm.selectBench(b.benchId) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        // Board PCB colour cue swatch with metallic rim so dark and light PCBs both read cleanly
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .background(pcbColor, RoundedCornerShape(3.dp))
                                .border(1.dp, Color(0x886B6257), RoundedCornerShape(3.dp))
                        )
                        Text(
                            text = b.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = labelColor
                        )
                        Box(
                            modifier = Modifier
                                .background(
                                    if (isSelected) colors.surface.copy(alpha = 0.75f)
                                    else colors.surface.copy(alpha = 0.55f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "${b.parts.size}p",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (!enabled) {
                Row(
                    modifier = Modifier
                        .background(Color(0xFFF7E3B8), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFFD6A85C), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(Modifier.size(6.dp).background(Color(0xFF9C5700), CircleShape))
                    Text(
                        "Locked",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF8A4B00)
                    )
                }
            }
        }
        HorizontalDivider(color = colors.outline.copy(alpha = 0.7f))
    }
}

@Composable
private fun Picker(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { open = true }) {
            Text("$label: ${options.firstOrNull { it.first == selected }?.second ?: selected}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((id, text) in options) {
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(id) })
            }
        }
    }
}

/** "Boards" section of the Projects panel: list, add, rename, remove. */
@Composable
fun BoardsSection(vm: AppViewModel) {
    val full by vm.fullProject.collectAsState()
    val benches = full.effectiveBenches()
    var renaming by remember { mutableStateOf<String?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var addBoard by remember { mutableStateOf(ALL_BOARDS.first().id) }
    var addName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme

    HorizontalDivider(color = colors.outline)
    Spacer(Modifier.height(10.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .border(1.dp, colors.outline.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Boards", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Box(
                modifier = Modifier
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.outline, RoundedCornerShape(8.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    "${benches.size} ${if (benches.size == 1) "board" else "boards"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary
                )
            }
        }
        Text(
            "A project can hold several boards, each with its own bench and code.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
        for (b in benches) {
            val boardDef = remember(b.boardId) { boardById(b.boardId) }
            val pcbColor = remember(b.boardId) { Color(boardAppearance(boardDef).fill) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.outline.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(pcbColor, RoundedCornerShape(3.dp))
                            .border(1.dp, Color(0x886B6257), RoundedCornerShape(3.dp))
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            b.name,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        Text(
                            "${boardDef.name} · ${b.parts.size} parts · ${b.wires.size} wires",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { renaming = b.benchId; renameDraft = b.name }) { Text("Rename", fontSize = 11.sp) }
                    TextButton(onClick = {
                        message = if (vm.removeBench(b.benchId)) null
                        else if (benches.size <= 1) "A project needs at least one board."
                        else "Stop the running program first."
                    }) { Text("Remove", fontSize = 11.sp) }
                }
                if (renaming == b.benchId) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = renameDraft,
                            onValueChange = { renameDraft = it },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.renameBench(b.benchId, renameDraft); renaming = null }) { Text("Save") }
                    }
                }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.error) }
        if (adding) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.outline, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Picker("Board", ALL_BOARDS.map { it.id to it.name }, addBoard) { addBoard = it }
                OutlinedTextField(
                    value = addName, onValueChange = { addName = it }, singleLine = true,
                    label = { Text("Name (optional)") }, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.addBench(addBoard, addName); adding = false; addName = "" }) { Text("Add") }
                    TextButton(onClick = { adding = false }) { Text("Cancel") }
                }
            }
        } else {
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("Add board") }
        }
    }
    Spacer(Modifier.height(12.dp))
}

private fun parsePin(text: String): PinRef? {
    val t = text.trim()
    if (t.isEmpty()) return null
    val i = t.indexOf('.')
    return if (i <= 0 || i == t.lastIndex) PinRef(BOARD_INSTANCE_FALLBACK, t) else PinRef(t.substring(0, i), t.substring(i + 1))
}

private const val BOARD_INSTANCE_FALLBACK = "board"

/** "Links between boards" section of the Projects panel (2+ boards). */
@Composable
fun LinksSection(vm: AppViewModel) {
    val full by vm.fullProject.collectAsState()
    val benches = full.effectiveBenches()
    if (benches.size < 2) return
    val benchOptions = benches.map { it.benchId to it.name }
    var adding by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(LINK_KINDS.first()) }
    var from by remember { mutableStateOf(benches[0].benchId) }
    var to by remember { mutableStateOf(benches[1].benchId) }
    var fromPin by remember { mutableStateOf("") }
    var toPin by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme

    fun nameOf(id: String) = benches.firstOrNull { it.benchId == id }?.name ?: id

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .border(1.dp, colors.outline.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Links between boards", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            if (full.links.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .background(colors.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, colors.outline, RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        "${full.links.size} ${if (full.links.size == 1) "link" else "links"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondary
                    )
                }
            }
        }
        Text(
            "Documents how the boards talk to each other. Links are checked in Checks but not simulated.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
        for (l in full.links) {
            val isWireless = l.kind.equals("WIRELESS", ignoreCase = true)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.outline.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                if (isWireless) colors.primary.copy(alpha = 0.14f) else colors.secondary.copy(alpha = 0.15f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            l.kind,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isWireless) colors.primary else colors.secondary
                        )
                    }
                    Text(
                        l.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { vm.removeLink(l.id) }) { Text("Remove", fontSize = 11.sp) }
                }
                Text(
                    "${nameOf(l.fromBenchId)}${l.fromPin?.let { " ($it)" } ?: ""} → ${nameOf(l.toBenchId)}${l.toPin?.let { " ($it)" } ?: ""}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface
                )
                if (l.note.isNotBlank()) {
                    Text(
                        l.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
        if (adding) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.outline, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Picker("Kind", LINK_KINDS.map { it to it }, kind) { kind = it }
                Picker("From", benchOptions, from) { from = it }
                OutlinedTextField(
                    value = fromPin, onValueChange = { fromPin = it }, singleLine = true,
                    label = { Text("From pin (instance.pin, blank = the board)") }, modifier = Modifier.fillMaxWidth()
                )
                Picker("To", benchOptions, to) { to = it }
                OutlinedTextField(
                    value = toPin, onValueChange = { toPin = it }, singleLine = true,
                    label = { Text("To pin (instance.pin, blank = the board)") }, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("Name") }, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("Note") }, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        vm.addLink(
                            BoardLink(
                                id = UUID.randomUUID().toString(),
                                name = name.ifBlank { "$kind link" },
                                kind = kind,
                                fromBenchId = from, fromPin = parsePin(fromPin),
                                toBenchId = to, toPin = parsePin(toPin),
                                note = note
                            )
                        )
                        adding = false; name = ""; note = ""; fromPin = ""; toPin = ""
                    }) { Text("Add link") }
                    TextButton(onClick = { adding = false }) { Text("Cancel") }
                }
            }
        } else {
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("Add link") }
        }
    }
    Spacer(Modifier.height(12.dp))
}
