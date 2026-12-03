package com.jondude.esp32projectmaker.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jondude.esp32projectmaker.agent.AgentLoop
import com.jondude.esp32projectmaker.agent.AgentTools
import com.jondude.esp32projectmaker.agent.BenchController
import com.jondude.esp32projectmaker.agent.BenchHighlight
import com.jondude.esp32projectmaker.agent.BenchSnapshot
import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.agent.HermesClient
import com.jondude.esp32projectmaker.agent.HermesSettings
import com.jondude.esp32projectmaker.agent.HermesStatus
import com.jondude.esp32projectmaker.agent.TranscriptEntry
import com.jondude.esp32projectmaker.agent.buildBenchSnapshot
import com.jondude.esp32projectmaker.agent.nextSequentialInstanceId
import com.jondude.esp32projectmaker.live.LiveSessionClient
import com.jondude.esp32projectmaker.live.LiveSessionConfig
import com.jondude.esp32projectmaker.live.LiveSessionSettings
import com.jondude.esp32projectmaker.live.LiveSessionState
import com.jondude.esp32projectmaker.teach.Lesson
import com.jondude.esp32projectmaker.teach.LessonStep
import com.jondude.esp32projectmaker.teach.SenseTheRoom
import com.jondude.esp32projectmaker.teach.TeachEngine
import com.jondude.esp32projectmaker.teach.TeachState
import com.jondude.esp32projectmaker.benchcore.BenchCoreApi
import com.jondude.esp32projectmaker.benchcore.BenchCoreRunner
import com.jondude.esp32projectmaker.benchcore.BenchCoreSettings
import com.jondude.esp32projectmaker.benchcore.BenchCoreStatus
import com.jondude.esp32projectmaker.benchcore.DEFAULT_BENCHCORE_LIBRARIES
import com.jondude.esp32projectmaker.benchcore.LibraryEntry
import com.jondude.esp32projectmaker.data.ArduinoDemos
import com.jondude.esp32projectmaker.data.MosaicoProject
import com.jondude.esp32projectmaker.data.MosaicoScript
import com.jondude.esp32projectmaker.data.firstBootProjects
import com.jondude.esp32projectmaker.data.DemoScript
import com.jondude.esp32projectmaker.data.ProjectStore
import com.jondude.esp32projectmaker.data.boardById
import com.jondude.esp32projectmaker.data.decodeBenchPack
import com.jondude.esp32projectmaker.data.defaultWireColor
import com.jondude.esp32projectmaker.data.encodeBenchPack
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
import com.jondude.esp32projectmaker.BuildConfig
import com.jondude.esp32projectmaker.runtime.BenchBridge
import com.jondude.esp32projectmaker.update.ReleaseInfo
import com.jondude.esp32projectmaker.update.Updater
import kotlinx.coroutines.Dispatchers
import com.jondude.esp32projectmaker.runtime.EnvironmentState
import com.jondude.esp32projectmaker.runtime.HardwareBus
import com.jondude.esp32projectmaker.runtime.MicroPythonRunner
import com.jondude.esp32projectmaker.runtime.NativeRunner
import com.jondude.esp32projectmaker.runtime.RunEngine
import com.jondude.esp32projectmaker.runtime.RunLock
import com.jondude.esp32projectmaker.runtime.RunState
import com.jondude.esp32projectmaker.runtime.UnavailableRunner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app), BenchController {

    private val store = ProjectStore(app.filesDir)
    private val benchCoreSettings = BenchCoreSettings(app.filesDir)
    private val hermesSettings = HermesSettings(app.filesDir)
    private val liveSessionSettings = LiveSessionSettings(app.filesDir)
    private val hermesClient = HermesClient()

    private val _projects = MutableStateFlow<List<Project>>(emptyList())
    val projects: StateFlow<List<Project>> = _projects.asStateFlow()

    private val _project = MutableStateFlow<Project>(MosaicoProject.create())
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

    /** Visual highlight driven by the agent / guide tools; auto-clears when project structure changes. */
    private val _highlight = MutableStateFlow<BenchHighlight?>(null)
    val highlight: StateFlow<BenchHighlight?> = _highlight.asStateFlow()

    /** Typed agent tool surface backed by this ViewModel. */
    val agentTools: AgentTools = AgentTools(this)
    private val agentLoop: AgentLoop = AgentLoop(hermesClient, agentTools, this)

    // ------------------------------------------------------------ Hermes guide dock (Phase 4)
    private val _hermesStatus = MutableStateFlow(HermesStatus.NOT_CONFIGURED)
    val hermesStatus: StateFlow<HermesStatus> = _hermesStatus.asStateFlow()

    private val _hermesStatusDetail = MutableStateFlow<String?>(null)
    val hermesStatusDetail: StateFlow<String?> = _hermesStatusDetail.asStateFlow()

    private val _transcript = MutableStateFlow<List<TranscriptEntry>>(emptyList())
    val transcript: StateFlow<List<TranscriptEntry>> = _transcript.asStateFlow()

    private val _agentBusy = MutableStateFlow(false)
    val agentBusy: StateFlow<Boolean> = _agentBusy.asStateFlow()

    private val _canUndoAgent = MutableStateFlow(false)
    val canUndoAgent: StateFlow<Boolean> = _canUndoAgent.asStateFlow()

    private var hermesRefreshJob: Job? = null

    // ------------------------------------------------------------ Teach mode (Phase 4)
    private var teachEngine: TeachEngine? = null
    private var lastTeachHighlightStepId: String? = null

    private val _teachState = MutableStateFlow<TeachState?>(null)
    val teachState: StateFlow<TeachState?> = _teachState.asStateFlow()

    private val _teachBoardMismatch = MutableStateFlow<String?>(null)
    val teachBoardMismatch: StateFlow<String?> = _teachBoardMismatch.asStateFlow()

    // ------------------------------------------------------------ Live Helios session (Phase 4)
    private val _liveSession = MutableStateFlow(LiveSessionState())
    val liveSession: StateFlow<LiveSessionState> = _liveSession.asStateFlow()

    private val _liveSessionConfig = MutableStateFlow(liveSessionSettings.load())
    val liveSessionConfig: StateFlow<LiveSessionConfig> = _liveSessionConfig.asStateFlow()

    private val liveSessionClient = LiveSessionClient(
        tools = agentTools,
        controller = this,
        onState = { st -> _liveSession.value = st },
        onAnnouncement = { announcement, ok ->
            _transcript.update { it + TranscriptEntry.AgentDid(announcement, ok) }
            _canUndoAgent.value = agentTools.canUndo
        },
        runAction = { block ->
            viewModelScope.launch(Dispatchers.Main) { block() }
        }
    )

    private var saveJob: Job? = null
    private var instanceCounter = 0

    // ------------------------------------------------------------ runtime (Phase 2)
    /** The simulated world; copied onto every freshly built bus. */
    private val _environment = MutableStateFlow(EnvironmentState())
    val environment: StateFlow<EnvironmentState> = _environment.asStateFlow()

    private val _bus = MutableStateFlow(HardwareBus(_project.value))
    private val bus: HardwareBus get() = _bus.value

    /** Placed LED instanceId -> lit. */
    val ledLit: StateFlow<Map<String, Boolean>> =
        _bus.flatMapLatest { it.ledLit }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Placed ST7735 display instanceId -> 160x128 ARGB pixels. */
    val tftPixels: StateFlow<Map<String, IntArray>> =
        _bus.flatMapLatest { it.tftFrames }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Placed NeoPixel strip instanceId -> per-LED 0xRRGGBB written by the code. */
    val neoPixelColors: StateFlow<Map<String, List<Int>>> =
        _bus.flatMapLatest { it.neoPixelColors }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Placed SSD1306 instanceId -> 128x64 row-major pixels. */
    val oledPixels: StateFlow<Map<String, BooleanArray>> =
        _bus.flatMapLatest { it.oledFrames }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val sharedConsole = MutableStateFlow<List<String>>(emptyList())

    private val runner: MicroPythonRunner = try {
        System.loadLibrary("micropython_bench")
        NativeRunner(
            shims = {
                val assets = app.assets
                (assets.list("pyshims") ?: emptyArray()).filter { it.endsWith(".py") }.associate { f ->
                    f.removeSuffix(".py") to assets.open("pyshims/$f").bufferedReader().use { it.readText() }
                }
            },
            _console = sharedConsole
        )
    } catch (e: Throwable) {
        UnavailableRunner(e.message ?: e.toString(), _console = sharedConsole)
    }
    private val arduinoRunner = BenchCoreRunner(_console = sharedConsole)
    private val _activeEngine = MutableStateFlow(RunEngine.MICROPYTHON)
    val activeEngine: StateFlow<RunEngine> = _activeEngine.asStateFlow()

    val runtimeLabel: String = runner.engineLabel
    val microPythonState: StateFlow<RunState> = runner.state
    val arduinoState: StateFlow<RunState> = arduinoRunner.state

    /** Combined run state across MicroPython and Arduino — drives [RunLock] and bench lock UI. */
    val runState: StateFlow<RunState> = combine(
        runner.state,
        arduinoRunner.state,
        _activeEngine
    ) { mp, ard, eng -> RunLock.combinedState(mp, ard, eng) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RunState.IDLE)

    /** Shared console for MicroPython print() output and Arduino Serial monitor. */
    val console: StateFlow<List<String>> = sharedConsole.asStateFlow()

    // ------------------------------------------------------------ BenchCore (Phase 3)
    private val _benchCoreAddress = MutableStateFlow(benchCoreSettings.load())
    val benchCoreAddress: StateFlow<String> = _benchCoreAddress.asStateFlow()

    private val _benchCoreStatus = MutableStateFlow(BenchCoreStatus.NOT_CHECKED)
    val benchCoreStatus: StateFlow<BenchCoreStatus> = _benchCoreStatus.asStateFlow()

    private val _benchCoreStatusDetail = MutableStateFlow<String?>(null)
    val benchCoreStatusDetail: StateFlow<String?> = _benchCoreStatusDetail.asStateFlow()

    private val _benchCoreLibraries = MutableStateFlow<List<LibraryEntry>>(DEFAULT_BENCHCORE_LIBRARIES)
    val benchCoreLibraries: StateFlow<List<LibraryEntry>> = _benchCoreLibraries.asStateFlow()

    private var healthJob: Job? = null

    fun updateBenchCoreAddress(address: String) {
        val cleaned = address.trim()
        _benchCoreAddress.value = cleaned
        benchCoreSettings.save(cleaned)
        refreshBenchCoreStatus()
    }

    /** Quietly pings `GET /health` and (when reachable) refreshes `GET /libraries`. Never throws or blocks UI. */
    fun refreshBenchCoreStatus() {
        val addr = _benchCoreAddress.value
        healthJob?.cancel()
        healthJob = viewModelScope.launch(Dispatchers.IO) {
            val result = BenchCoreApi.checkHealth(addr)
            _benchCoreStatus.value = result.status
            _benchCoreStatusDetail.value = when (result.status) {
                BenchCoreStatus.REACHABLE -> result.health?.let { h ->
                    listOfNotNull(
                        h.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                        h.compiler.takeIf { it.isNotBlank() }
                    ).joinToString(" · ").ifBlank { null }
                }
                BenchCoreStatus.UNREACHABLE -> result.detail
                BenchCoreStatus.NOT_CHECKED -> null
            }
            if (result.status == BenchCoreStatus.REACHABLE) {
                val libs = BenchCoreApi.fetchLibraries(addr)
                if (libs != null) _benchCoreLibraries.value = libs
            }
        }
    }

    // ------------------------------------------------------------ in-app updater
    sealed interface UpdateState {
        data object Idle : UpdateState
        data object Checking : UpdateState
        data object UpToDate : UpdateState
        data class Available(val release: ReleaseInfo) : UpdateState
        data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState
        data class Failed(val message: String) : UpdateState
    }

    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _update.asStateFlow()
    val installedVersion: String = BuildConfig.VERSION_NAME

    /** Launch check is silent (failures ignored); the manual button reports "up to date" / errors. */
    fun checkForUpdates(manual: Boolean) {
        if (_update.value is UpdateState.Checking || _update.value is UpdateState.Downloading) return
        if (manual) _update.value = UpdateState.Checking
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val rel = Updater.check(installedVersion)
                _update.value = if (rel != null) UpdateState.Available(rel) else if (manual) UpdateState.UpToDate else UpdateState.Idle
            } catch (e: Throwable) {
                _update.value = if (manual) UpdateState.Failed("Update check failed: ${e.message ?: e}") else UpdateState.Idle
            }
        }
    }

    fun dismissUpdate() { _update.value = UpdateState.Idle }

    /** Downloads the APK and opens the Android installer; the user confirms the install there. */
    fun startUpdate() {
        val rel = (_update.value as? UpdateState.Available)?.release ?: return
        _update.value = UpdateState.Downloading(rel, 0f)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val apk = Updater.download(getApplication<Application>(), rel) { p -> _update.value = UpdateState.Downloading(rel, p) }
                val launched = Updater.install(getApplication<Application>(), apk)
                _update.value = if (launched) UpdateState.Idle
                else UpdateState.Failed("Allow installs from this app in the settings page that just opened, then check for updates again.")
            } catch (e: Throwable) {
                _update.value = UpdateState.Failed("Update failed: ${e.message ?: e}")
            }
        }
    }

    init {
        checkForUpdates(manual = false)
        val (saved, lastId) = store.load()
        if (saved.isEmpty()) {
            // Fresh install: Mosaico first, the old DevKitC bench stays as a loadable sample.
            val first = firstBootProjects()
            _projects.value = first
            _project.value = first.first()
            persist()
        } else {
            _projects.value = saved
            _project.value = saved.firstOrNull { it.id == lastId } ?: saved.first()
        }
        revalidate()
        rebuildBus()
        viewModelScope.launch {
            runState.collect { rs ->
                val engine = teachEngine ?: return@collect
                engine.onRunStateChanged(_project.value, rs, _activeEngine.value)
                publishTeachSnapshot()
            }
        }
    }

    // ------------------------------------------------------------ Hermes guide & Teach actions
    /** Saves Jon's one-time hub token in filesDir (never logged) and provisions/checks Hermes. */
    fun connectHermesWithHubToken(token: String) {
        hermesSettings.saveHubToken(token)
        refreshHermes()
    }

    /**
     * Provisions Hermes credentials from the hub if the key is blank and a hub token is saved,
     * then verifies reachability against `{hermesUrl}/models`. Called on Guide tab open & Reconnect.
     */
    fun refreshHermes() {
        hermesRefreshJob?.cancel()
        hermesRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val current = hermesSettings.load()
            if (!current.hasHubToken && !current.isProvisioned) {
                _hermesStatus.value = HermesStatus.NOT_CONFIGURED
                _hermesStatusDetail.value = "Enter your hub token to connect"
                return@launch
            }
            _hermesStatus.value = HermesStatus.CHECKING
            _hermesStatusDetail.value = null

            if (!current.isProvisioned && current.hasHubToken) {
                val prov = hermesClient.provision(hermesSettings)
                if (prov.status != HermesStatus.READY) {
                    _hermesStatus.value = prov.status
                    _hermesStatusDetail.value = prov.detail
                    return@launch
                }
            }

            val reach = hermesClient.checkReachable(hermesSettings)
            if (reach.status == HermesStatus.UNREACHABLE && reach.detail == "HTTP 401" && current.hasHubToken) {
                val reprov = hermesClient.provision(hermesSettings)
                if (reprov.status == HermesStatus.READY) {
                    val recheck = hermesClient.checkReachable(hermesSettings)
                    _hermesStatus.value = recheck.status
                    _hermesStatusDetail.value = recheck.detail
                    return@launch
                }
                _hermesStatus.value = reprov.status
                _hermesStatusDetail.value = reprov.detail
                return@launch
            }

            _hermesStatus.value = reach.status
            _hermesStatusDetail.value = reach.detail
        }
    }

    /** Sends a user message through [AgentLoop] if Hermes is READY; never invents offline answers. */
    fun sendAgentMessage(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || _agentBusy.value) return
        if (_hermesStatus.value != HermesStatus.READY) {
            val detail = _hermesStatusDetail.value?.let { " ($it)" }.orEmpty()
            val statusWord = when (_hermesStatus.value) {
                HermesStatus.NOT_CONFIGURED -> "not configured"
                HermesStatus.BAD_TOKEN -> "rejected hub token"
                HermesStatus.CHECKING -> "still checking connection"
                HermesStatus.UNREACHABLE -> "unreachable"
                HermesStatus.READY -> "ready"
            }
            _transcript.update {
                it + TranscriptEntry.Note("Cannot send — Hermes is $statusWord$detail.")
            }
            return
        }
        _agentBusy.value = true
        viewModelScope.launch {
            try {
                val config = hermesSettings.load()
                agentLoop.sendUserMessage(
                    userText = cleaned,
                    config = config,
                    supportedLibraries = _benchCoreLibraries.value
                ) { entry ->
                    _transcript.update { it + entry }
                    _canUndoAgent.value = agentTools.canUndo
                }
            } finally {
                _canUndoAgent.value = agentTools.canUndo
                _agentBusy.value = false
            }
        }
    }

    /** Undoes the last agent action through [AgentTools] and announces it in the Guide transcript. */
    fun undoLastAgentAction() {
        if (_agentBusy.value) return
        val outcome = agentTools.undo()
        _transcript.update { it + TranscriptEntry.AgentDid(outcome.announcement, outcome.ok) }
        _canUndoAgent.value = agentTools.canUndo
    }

    fun startLesson(lesson: Lesson = SenseTheRoom.lesson) {
        val currentBoard = _project.value.boardId
        if (currentBoard != lesson.requiredBoardId) {
            _teachBoardMismatch.value =
                "This lesson is built for ${boardById(lesson.requiredBoardId).name}, " +
                    "but the open project uses ${boardById(currentBoard).name}."
            return
        }
        _teachBoardMismatch.value = null
        lastTeachHighlightStepId = null
        teachEngine = TeachEngine(lesson)
        syncTeachWithBench()
    }

    fun startLessonOnFreshBoard(lesson: Lesson = SenseTheRoom.lesson) {
        newProject(lesson.title, lesson.requiredBoardId)
        startLesson(lesson)
    }

    fun nextTeachStep() {
        val engine = teachEngine ?: return
        val rs = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value)
        engine.next(_project.value, rs, _activeEngine.value)
        publishTeachSnapshot()
    }

    /** Executes the current teach step through [AgentTools], announcing every action in the transcript. */
    fun doTeachStepForMe() {
        if (_agentBusy.value) return
        val engine = teachEngine ?: return
        val step = engine.currentStep ?: return
        val calls = step.agentActions(_project.value)
        if (calls.isEmpty()) return
        for (call in calls) {
            val outcome = agentTools.execute(call.tool, call.args)
            _transcript.update { it + TranscriptEntry.AgentDid(outcome.announcement, outcome.ok) }
            _canUndoAgent.value = agentTools.canUndo
            if (call.tool == "run" && outcome.ok && step is LessonStep.Run) {
                val rs = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value)
                engine.recordRun(step.language, _project.value, rs, _activeEngine.value)
            }
        }
        syncTeachWithBench()
    }

    /** Exits teach mode without modifying the project beyond what has already been done. */
    fun exitLesson() {
        teachEngine = null
        lastTeachHighlightStepId = null
        _teachState.value = null
        _teachBoardMismatch.value = null
        setHighlight(null)
    }

    // ------------------------------------------------------------ Live Helios session controls
    fun saveLiveSessionSettings(address: String, token: String): LiveSessionConfig {
        val saved = liveSessionSettings.save(LiveSessionConfig(address = address, token = token))
        _liveSessionConfig.value = saved
        return saved
    }

    fun startLiveSession(address: String? = null, token: String? = null) {
        val cfg = if (address != null || token != null) {
            val cur = _liveSessionConfig.value
            saveLiveSessionSettings(address ?: cur.address, token ?: cur.token)
        } else {
            liveSessionSettings.load().also { _liveSessionConfig.value = it }
        }
        liveSessionClient.start(cfg.address, cfg.token)
    }

    fun stopLiveSession() {
        liveSessionClient.stop()
    }

    private fun syncTeachWithBench() {
        val engine = teachEngine ?: run {
            _teachState.value = null
            return
        }
        val rs = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value)
        engine.onProjectChanged(_project.value, rs, _activeEngine.value)
        publishTeachSnapshot()
    }

    private fun publishTeachSnapshot() {
        val engine = teachEngine ?: run {
            _teachState.value = null
            return
        }
        val rs = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value)
        val snap = engine.snapshot(_project.value, rs, _activeEngine.value)
        _teachState.value = snap

        val step = snap.currentStep
        if (step is LessonStep.Wire && step.id != lastTeachHighlightStepId) {
            lastTeachHighlightStepId = step.id
            val pins = step.targetPins(_project.value)
            if (pins.isNotEmpty()) setHighlight(BenchHighlight(pins = pins))
        } else if (step !is LessonStep.Wire && lastTeachHighlightStepId != null) {
            lastTeachHighlightStepId = null
            setHighlight(null)
        }
    }

    // ------------------------------------------------------------ internals
    private fun rebuildBus() {
        if (runner.state.value == RunState.RUNNING) { runner.stop() }
        if (arduinoRunner.state.value == RunState.RUNNING) { arduinoRunner.stop() }
        val b = HardwareBus(_project.value)
        b.environment.value = _environment.value
        b.refresh()
        _bus.value = b
        BenchBridge.bus = b
    }

    private fun update(new: Project) {
        val old = _project.value
        val structureChanged = new.id != old.id || new.boardId != old.boardId || new.wires != old.wires ||
            new.parts != old.parts || new.boardX != old.boardX || new.boardY != old.boardY
        if (structureChanged) {
            _highlight.value = null
        }
        _project.value = new
        if (new.id != old.id || new.boardId != old.boardId || new.wires != old.wires ||
            new.parts.map { it.instanceId to it.partId } != old.parts.map { it.instanceId to it.partId }
        ) rebuildBus()
        _projects.value = _projects.value.map { if (it.id == new.id) new else it }
        revalidate()
        persist()
        syncTeachWithBench()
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
        _highlight.value = null
        _teachBoardMismatch.value = null
        revalidate()
        rebuildBus()
        persist()
        syncTeachWithBench()
        liveSessionClient.notifyProjectChanged(target.name)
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
        _highlight.value = null
        _teachBoardMismatch.value = null
        revalidate()
        rebuildBus()
        persist()
        syncTeachWithBench()
        liveSessionClient.notifyProjectChanged(p.name)
    }

    fun deleteProject(id: String) {
        if (_projects.value.size <= 1) return
        _projects.value = _projects.value.filterNot { it.id == id }
        if (_project.value.id == id) {
            _project.value = _projects.value.first()
            _highlight.value = null
            _teachBoardMismatch.value = null
            revalidate()
            rebuildBus()
            syncTeachWithBench()
        }
        persist()
    }

    /** Serialises the currently open project as a shareable bench pack JSON string. */
    fun exportBenchPack(): String = encodeBenchPack(_project.value)

    /**
     * Imports a bench pack JSON string as a new project (assigning a fresh id if it collides with an existing one)
     * and opens it. Returns null on success, or a plain-language error message on failure.
     */
    fun importBenchPack(json: String): String? {
        val decoded = decodeBenchPack(json).getOrElse { err ->
            return err.message ?: "Could not import bench pack."
        }
        val existingIds = _projects.value.map { it.id }.toSet()
        val imported = if (decoded.id.isBlank() || decoded.id in existingIds) {
            decoded.copy(id = UUID.randomUUID().toString())
        } else {
            decoded
        }
        _projects.value = _projects.value + imported
        _project.value = imported
        clearSelection()
        _highlight.value = null
        _teachBoardMismatch.value = null
        revalidate()
        rebuildBus()
        persist()
        syncTeachWithBench()
        liveSessionClient.notifyProjectChanged(imported.name)
        return null
    }

    fun renameProject(name: String) {
        if (name.isBlank()) return
        update(_project.value.copy(name = name))
        liveSessionClient.notifyProjectChanged(name)
    }

    fun changeBoard(boardId: String) {
        if (!canEdit()) return
        val newBoard = boardById(boardId)
        val validPinIds = newBoard.pins.map { it.id }.toSet()
        val kept = _project.value.wires.filter { w ->
            (w.from.instanceId != BOARD_INSTANCE || w.from.pinId in validPinIds) &&
                (w.to.instanceId != BOARD_INSTANCE || w.to.pinId in validPinIds)
        }
        clearSelection()
        update(_project.value.copy(boardId = boardId, wires = kept))
    }

    // ------------------------------------------------------------ bench edits & BenchController
    /** Run-state lock: bench edits are no-ops while either engine runs (see [RunLock]). */
    override fun canEdit(): Boolean =
        RunLock.canEdit(RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value))

    override fun currentProject(): Project = _project.value

    override fun snapshot(): BenchSnapshot = buildBenchSnapshot(
        project = _project.value,
        findings = _findings.value,
        console = sharedConsole.value,
        runState = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value),
        activeEngine = _activeEngine.value
    )

    fun addPart(partId: String) {
        if (!canEdit()) return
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

    override fun placePart(partId: String, x: Float?, y: Float?): PlacedPart? {
        if (!canEdit()) return null
        val def = partById(partId) ?: return null
        val p = _project.value
        val n = p.parts.size
        val placed = PlacedPart(
            instanceId = nextSequentialInstanceId(p, def.id),
            partId = def.id,
            x = x ?: (420f + (n % 4) * 30f),
            y = y ?: (420f + (n % 3) * 30f)
        )
        update(p.copy(parts = p.parts + placed))
        return placed
    }

    override fun removePart(instanceId: String): Boolean {
        if (!canEdit()) return false
        val p = _project.value
        if (p.parts.none { it.instanceId == instanceId }) return false
        update(
            p.copy(
                parts = p.parts.filterNot { it.instanceId == instanceId },
                wires = p.wires.filterNot { it.from.instanceId == instanceId || it.to.instanceId == instanceId }
            )
        )
        clearSelection()
        return true
    }

    override fun movePart(instanceId: String, x: Float, y: Float): Boolean {
        if (!canEdit()) return false
        val p = _project.value
        if (p.parts.none { it.instanceId == instanceId }) return false
        update(p.copy(parts = p.parts.map { if (it.instanceId == instanceId) it.copy(x = x, y = y) else it }))
        return true
    }

    /** Delta moves read the CURRENT position, so a drag gesture never applies a stale captured x/y. */
    fun movePartBy(instanceId: String, dx: Float, dy: Float) {
        val cur = _project.value.parts.firstOrNull { it.instanceId == instanceId } ?: return
        movePart(instanceId, cur.x + dx, cur.y + dy)
    }

    fun moveBoardBy(dx: Float, dy: Float) {
        val p = _project.value
        moveBoard(p.boardX + dx, p.boardY + dy)
    }

    fun moveBoard(x: Float, y: Float) {
        if (!canEdit()) return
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
                addWire(current, ref, _wireColor.value)
                _selectedPin.value = null
            }
        }
    }

    override fun addWire(from: PinRef, to: PinRef): Wire? = addWire(from, to, color = null)

    /** Adds a wire between [a] and [b], using [color] if provided or automatic pin-role colour if null. */
    fun addWire(a: PinRef, b: PinRef, color: String?): Wire? {
        if (!canEdit()) return null
        if (a == b) return null
        val p = _project.value
        val exists = p.wires.any {
            (it.from == a && it.to == b) || (it.from == b && it.to == a)
        }
        if (exists) return null
        val board = boardById(p.boardId)
        val resolved = resolvePins(p, board)
        val pinInfoA = resolved[a] ?: return null
        if (resolved[b] == null) return null
        val wireColor = color ?: defaultWireColor((pinInfoA.role.name) to pinInfoA.volts)
        val wire = Wire(UUID.randomUUID().toString(), a, b, wireColor)
        update(p.copy(wires = p.wires + wire))
        return wire
    }

    override fun removeWire(wireId: String): Boolean {
        if (!canEdit()) return false
        val p = _project.value
        if (p.wires.none { it.id == wireId }) return false
        update(p.copy(wires = p.wires.filterNot { it.id == wireId }))
        if (_selectedWireId.value == wireId) _selectedWireId.value = null
        return true
    }

    override fun setCode(language: CodeLanguage, text: String) {
        if (!canEdit()) return
        when (language) {
            CodeLanguage.MICROPYTHON -> updateCode(text)
            CodeLanguage.ARDUINO -> updateArduinoCode(text)
        }
    }

    override fun code(language: CodeLanguage): String = when (language) {
        CodeLanguage.MICROPYTHON -> _project.value.microPythonCode
        CodeLanguage.ARDUINO -> _project.value.arduinoCode
    }

    override fun run(language: CodeLanguage): Boolean {
        if (!canEdit()) return false
        when (language) {
            CodeLanguage.MICROPYTHON -> runCode()
            CodeLanguage.ARDUINO -> runArduino()
        }
        return true
    }

    override fun stop() {
        runner.stop()
        arduinoRunner.stop()
    }

    override fun setHighlight(highlight: BenchHighlight?) {
        _highlight.value = highlight?.takeUnless { it.isEmpty }
    }

    override fun restoreProject(project: Project) {
        if (!canEdit()) return
        clearSelection()
        _highlight.value = null
        update(project)
    }

    fun tapWire(wireId: String) {
        _selectedWireId.value = if (_selectedWireId.value == wireId) null else wireId
        _selectedPin.value = null
    }

    fun deleteSelectedWire() {
        if (!canEdit()) return
        val wid = _selectedWireId.value ?: return
        update(_project.value.copy(wires = _project.value.wires.filterNot { it.id == wid }))
        _selectedWireId.value = null
    }

    fun setWireColor(hex: String?) {
        _wireColor.value = hex
    }

    // ------------------------------------------------------------ code + simulation
    fun updateCode(code: String) {
        update(_project.value.copy(microPythonCode = code))
    }

    /** The example matching the open project: Mosaico's script for the Mosaico bench, the starter script otherwise. */
    fun loadDemoScript() = updateCode(
        if (_project.value.id == MosaicoProject.ID) MosaicoScript.MICROPYTHON else DemoScript.MICROPYTHON
    )

    fun runCode() {
        if (runner.state.value == RunState.RUNNING) return
        if (arduinoRunner.state.value == RunState.RUNNING) arduinoRunner.stop()
        _activeEngine.value = RunEngine.MICROPYTHON
        rebuildBus() // fresh bus from the current project: code sees the bench exactly as wired
        runner.start(_project.value.microPythonCode)
        teachEngine?.recordRun(CodeLanguage.MICROPYTHON, _project.value, runner.state.value, _activeEngine.value)
        publishTeachSnapshot()
    }

    fun stopCode() = runner.stop()

    fun updateArduinoCode(code: String) {
        update(_project.value.copy(arduinoCode = code))
    }

    fun updateArduinoLibraries(libraries: List<String>) {
        update(_project.value.copy(arduinoLibraries = libraries.map { it.trim() }.filter { it.isNotEmpty() }))
    }

    /** Loads the matching Arduino demo sketch + libraries for the open project. */
    fun loadArduinoDemo() {
        val isMosaico = _project.value.id == MosaicoProject.ID
        update(
            _project.value.copy(
                arduinoCode = if (isMosaico) ArduinoDemos.MOSAICO else ArduinoDemos.DEMO,
                arduinoLibraries = if (isMosaico) ArduinoDemos.MOSAICO_LIBRARIES else ArduinoDemos.DEMO_LIBRARIES
            )
        )
    }

    fun runArduino() {
        if (runner.state.value == RunState.RUNNING) runner.stop()
        if (arduinoRunner.state.value == RunState.RUNNING) arduinoRunner.stop()
        _activeEngine.value = RunEngine.ARDUINO
        rebuildBus() // fresh bus from the current project: sketch sees the bench exactly as wired
        val p = _project.value
        arduinoRunner.start(_benchCoreAddress.value, p.arduinoCode, p.arduinoLibraries)
        teachEngine?.recordRun(CodeLanguage.ARDUINO, _project.value, arduinoRunner.state.value, _activeEngine.value)
        publishTeachSnapshot()
    }

    fun stopArduino() = arduinoRunner.stop()

    fun sendArduinoSerial(text: String) {
        if (text.isEmpty()) return
        val payload = if (text.endsWith("\n")) text else "$text\n"
        if (arduinoRunner.sendSerial(payload)) {
            sharedConsole.update { (it + "> ${text.trimEnd('\r', '\n')}").takeLast(500) }
        }
    }

    fun clearConsole() {
        sharedConsole.value = emptyList()
    }

    fun setEnvironment(transform: (EnvironmentState) -> EnvironmentState) {
        _environment.value = transform(_environment.value)
        bus.updateEnvironment { _environment.value }
    }

    /** The named part controls of the bench as built (what the World panel and, later, the agent tools can drive). */
    fun partControls() = bus.controls()

    /** Named-control entry point; the global environment stays the backing store, so it is re-read afterwards. */
    fun setControl(instanceId: String, name: String, value: Double) {
        bus.setControl(instanceId, name, value)
        _environment.value = bus.environment.value
    }

    /**
     * World-panel entry point: drives the first placed part that owns control [name] through [setControl];
     * with no such part placed it falls back to the global environment ([fallback]).
     */
    fun setWorld(name: String, value: Double, fallback: (EnvironmentState) -> EnvironmentState) {
        val c = bus.controls().firstOrNull { it.name == name }
        if (c != null) setControl(c.instanceId, c.name, value) else setEnvironment(fallback)
    }

    /** Tap on a pushbutton part: press, auto-release after ~400 ms. */
    fun pressButton(instanceId: String) {
        val b = bus
        b.setButtonPressed(instanceId, true)
        viewModelScope.launch {
            delay(400)
            b.setButtonPressed(instanceId, false)
        }
    }

    /** Tap on the touch display while a run is active: (x, y) in 160x128 display pixels. */
    fun touchDisplay(x: Int, y: Int) = bus.touch(x, y)

    override fun onCleared() {
        liveSessionClient.stop()
        runner.stop()
        arduinoRunner.stop()
        if (BenchBridge.bus === _bus.value) BenchBridge.bus = null
    }

    fun clearSelection() {
        _selectedPin.value = null
        _selectedWireId.value = null
    }
}
