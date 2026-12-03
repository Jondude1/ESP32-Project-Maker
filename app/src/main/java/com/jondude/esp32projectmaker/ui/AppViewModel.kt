package com.jondude.esp32projectmaker.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jondude.esp32projectmaker.data.DemoProject
import com.jondude.esp32projectmaker.data.ProjectStore
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.defaultWireColor
import com.jondude.esp32projectmaker.data.partById
import com.jondude.esp32projectmaker.domain.Finding
import com.jondude.esp32projectmaker.domain.Nets
import com.jondude.esp32projectmaker.domain.Validator
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.PinRef
import com.jondude.esp32projectmaker.model.PlacedPart
import com.jondude.esp32projectmaker.model.Project
import com.jondude.esp32projectmaker.model.Wire
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ProjectStore(app.filesDir)

    private val _projects = MutableStateFlow<List<Project>>(emptyList())
    val projects: StateFlow<List<Project>> = _projects.asStateFlow()

    private val _project = MutableStateFlow<Project>(DemoProject.create())
    val project: StateFlow<Project> = _project.asStateFlow()

    private val _findings = MutableStateFlow<List<Finding>>(emptyList())
    val findings: StateFlow<List<Finding>> = _findings.asStateFlow()

    private val _selectedPin = MutableStateFlow<PinRef?>(null)
    val selectedPin: StateFlow<PinRef?> = _selectedPin.asStateFlow()

    private val _selectedWireId = MutableStateFlow<String?>(null)
    val selectedWireId: StateFlow<String?> = _selectedWireId.asStateFlow()

    /** null = pick the colour automatically from the pin you start at. */
    private val _wireColor = MutableStateFlow<String?>(null)
    val wireColor: StateFlow<String?> = _wireColor.asStateFlow()

    private var saveJob: Job? = null
    private var instanceCounter = 0

    init {
        val (saved, lastId) = store.load()
        if (saved.isEmpty()) {
            val demo = DemoProject.create()
            _projects.value = listOf(demo)
            _project.value = demo
            persist()
        } else {
            _projects.value = saved
            _project.value = saved.firstOrNull { it.id == lastId } ?: saved.first()
        }
        revalidate()
    }

    // ------------------------------------------------------------ internals
    private fun update(new: Project) {
        _project.value = new
        _projects.value = _projects.value.map { if (it.id == new.id) new else it }
        revalidate()
        persist()
    }

    private fun revalidate() {
        _findings.value = Validator.validate(_project.value)
    }

    private fun persist() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(350)
            store.save(_projects.value, _project.value.id)
        }
    }

    /** Pins of the highlighted net (from the selected wire or selected pin). */
    fun highlightedNet(): Set<PinRef> {
        val p = _project.value
        val nets = Nets(p)
        _selectedWireId.value?.let { wid ->
            val w = p.wires.firstOrNull { it.id == wid } ?: return emptySet()
            return nets.netOf(w.from).orEmpty()
        }
        _selectedPin.value?.let { return nets.netOf(it).orEmpty() }
        return emptySet()
    }

    // ------------------------------------------------------------ projects
    fun openProject(id: String) {
        val target = _projects.value.firstOrNull { it.id == id } ?: return
        _project.value = target
        clearSelection()
        revalidate()
        persist()
    }

    fun newProject(name: String, boardId: String) {
        val p = Project(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Untitled project" },
            boardId = boardId
        )
        _projects.value = _projects.value + p
        _project.value = p
        clearSelection()
        revalidate()
        persist()
    }

    fun deleteProject(id: String) {
        if (_projects.value.size <= 1) return
        _projects.value = _projects.value.filterNot { it.id == id }
        if (_project.value.id == id) {
            _project.value = _projects.value.first()
            revalidate()
        }
        persist()
    }

    fun renameProject(name: String) {
        if (name.isBlank()) return
        update(_project.value.copy(name = name))
    }

    fun changeBoard(boardId: String) {
        val newBoard = boardById(boardId)
        val validPinIds = newBoard.pins.map { it.id }.toSet()
        val kept = _project.value.wires.filter { w ->
            (w.from.instanceId != BOARD_INSTANCE || w.from.pinId in validPinIds) &&
                (w.to.instanceId != BOARD_INSTANCE || w.to.pinId in validPinIds)
        }
        clearSelection()
        update(_project.value.copy(boardId = boardId, wires = kept))
    }

    // ------------------------------------------------------------ bench edits
    fun addPart(partId: String) {
        val def = partById(partId) ?: return
        instanceCounter++
        val n = _project.value.parts.size
        val placed = PlacedPart(
            instanceId = "${def.id}-${UUID.randomUUID().toString().take(6)}",
            partId = partId,
            x = 420f + (n % 4) * 30f,
            y = 420f + (n % 3) * 30f
        )
        update(_project.value.copy(parts = _project.value.parts + placed))
    }

    fun removePart(instanceId: String) {
        val p = _project.value
        update(
            p.copy(
                parts = p.parts.filterNot { it.instanceId == instanceId },
                wires = p.wires.filterNot { it.from.instanceId == instanceId || it.to.instanceId == instanceId }
            )
        )
        clearSelection()
    }

    fun movePart(instanceId: String, x: Float, y: Float) {
        val p = _project.value
        update(p.copy(parts = p.parts.map { if (it.instanceId == instanceId) it.copy(x = x, y = y) else it }))
    }

    fun moveBoard(x: Float, y: Float) {
        update(_project.value.copy(boardX = x, boardY = y))
    }

    // ------------------------------------------------------------ wiring
    fun tapPin(ref: PinRef) {
        val current = _selectedPin.value
        when {
            current == null -> {
                _selectedPin.value = ref
                _selectedWireId.value = null
            }
            current == ref -> _selectedPin.value = null
            else -> {
                addWire(current, ref)
                _selectedPin.value = null
            }
        }
    }

    private fun addWire(a: PinRef, b: PinRef) {
        val p = _project.value
        val exists = p.wires.any {
            (it.from == a && it.to == b) || (it.from == b && it.to == a)
        }
        if (exists) return
        val board = boardById(p.boardId)
        val pinInfo = resolvePins(p, board)[a]
        val color = _wireColor.value
            ?: defaultWireColor((pinInfo?.role?.name ?: "IO") to (pinInfo?.volts ?: 3.3))
        val wire = Wire(UUID.randomUUID().toString(), a, b, color)
        update(p.copy(wires = p.wires + wire))
    }

    fun tapWire(wireId: String) {
        _selectedWireId.value = if (_selectedWireId.value == wireId) null else wireId
        _selectedPin.value = null
    }

    fun deleteSelectedWire() {
        val wid = _selectedWireId.value ?: return
        update(_project.value.copy(wires = _project.value.wires.filterNot { it.id == wid }))
        _selectedWireId.value = null
    }

    fun setWireColor(hex: String?) {
        _wireColor.value = hex
    }

    fun clearSelection() {
        _selectedPin.value = null
        _selectedWireId.value = null
    }
}
