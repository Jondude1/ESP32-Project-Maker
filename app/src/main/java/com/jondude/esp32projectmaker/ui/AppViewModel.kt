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
import com.jondude.esp32projectmaker.data.mergeBundledProjects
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
import com.jondude.esp32projectmaker.domain.validateProject
import com.jondude.esp32projectmaker.domain.resolvePins
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.model.BoardBench
import com.jondude.esp32projectmaker.model.BoardLink
import com.jondude.esp32projectmaker.model.MAIN_BENCH_ID
import com.jondude.esp32projectmaker.model.ModelAttachment
import com.jondude.esp32projectmaker.model.BOARD_INSTANCE
import com.jondude.esp32projectmaker.data.AssemblyJson
import com.jondude.esp32projectmaker.data.AssemblyJsonException
import com.jondude.esp32projectmaker.data.StlMesh
import com.jondude.esp32projectmaker.data.StlParseException
import com.jondude.esp32projectmaker.data.StlParser
import com.jondude.esp32projectmaker.model.activeBenchProject
import com.jondude.esp32projectmaker.model.benchProject
import com.jondude.esp32projectmaker.model.effectiveBenches
import com.jondude.esp32projectmaker.model.FlashRecord
import com.jondude.esp32projectmaker.flash.flashJson
import com.jondude.esp32projectmaker.model.toBench
import com.jondude.esp32projectmaker.model.withBench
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
    private var seededBundledIds: Set<String> = emptySet()
    private val benchCoreSettings = BenchCoreSettings(app.filesDir)
    private val hermesSettings = HermesSettings(app.filesDir)
    private val liveSessionSettings = LiveSessionSettings(app.filesDir)
    private val hermesClient = HermesClient()
    private val flashSettings = com.jondude.esp32projectmaker.flash.FlashSettings(app.filesDir)

    private val _projects = MutableStateFlow<List<Project>>(emptyList())
    val projects: StateFlow<List<Project>> = _projects.asStateFlow()

    /** The FULL project (all benches). Bench UI/bus/agent/teach use [activeProject] / [bench] instead. */
    private val _project = MutableStateFlow<Project>(MosaicoProject.create())
    val fullProject: StateFlow<Project> = _project.asStateFlow()

    private val _activeBenchId = MutableStateFlow(MAIN_BENCH_ID)
    val activeBenchId: StateFlow<String> = _activeBenchId.asStateFlow()

    /** The active bench as a flattened single-board project. */
    val activeProject: StateFlow<Project> =
        combine(_project, _activeBenchId) { p, id -> p.activeBenchProject(id) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, _project.value.activeBenchProject(MAIN_BENCH_ID))

    /** Same flattened view under the name the single-board UI already uses. */
    val project: StateFlow<Project> get() = activeProject

    private val bench: Project get() = _project.value.activeBenchProject(_activeBenchId.value)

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

    private val _bus = MutableStateFlow(HardwareBus(_project.value.activeBenchProject(MAIN_BENCH_ID)))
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

    /** Servo instanceId -> live angle (deg) on the active bench's bus; drives the Project view joints. */
    val servoAngles: StateFlow<Map<String, Double>> =
        _bus.flatMapLatest { it.servoAngles }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The active bench's bus environment (sensor values the code actually sees) for Project view overlays. */
    val busEnvironment: StateFlow<EnvironmentState> =
        _bus.flatMapLatest { it.environment }.stateIn(viewModelScope, SharingStarted.Eagerly, EnvironmentState())

    private val sharedConsole = MutableStateFlow<List<String>>(emptyList())

    // ------------------------------------------------------------ Project view model store (Phase 6D)
    private fun modelDir(projectId: String) = java.io.File(getApplication<Application>().filesDir, "models/$projectId")

    private val meshCache = HashMap<String, StlMesh>()

    /**
     * Imports an STL (+ optional joint-metadata JSON text) into filesDir/models/<projectId>/ and records the attachment.
     * Returns null on success or a plain error message. A metadata assembly replaces the project's assembly; the
     * metadata attachment whose fileName matches [fileName] supplies the transform / joint.
     */
    fun attachModel(fileName: String, stl: ByteArray, metadataJson: String? = null, partInstanceId: String? = null): String? {
        try { StlParser.parse(stl) } catch (e: StlParseException) { return e.message }
        val meta = try { metadataJson?.let { AssemblyJson.decode(it) } } catch (e: AssemblyJsonException) { return e.message }
        val full = _project.value
        val safe = fileName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "model.stl" }
        val dir = modelDir(full.id)
        try {
            dir.mkdirs()
            java.io.File(dir, safe).writeBytes(stl)
        } catch (e: Throwable) {
            return "Could not store the model: ${e.message ?: e}"
        }
        meshCache.remove("${full.id}/$safe")
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(stl).joinToString("") { "%02x".format(it) }
        val fromMeta = meta?.attachments?.firstOrNull { it.fileName == fileName || it.fileName == safe }
        val att = (fromMeta ?: ModelAttachment(
            benchId = _activeBenchId.value,
            partInstanceId = partInstanceId ?: BOARD_INSTANCE,
            fileName = safe
        )).copy(fileName = safe, sha256 = sha)
        val rest = full.modelAttachments.filterNot { it.benchId == att.benchId && it.fileName == att.fileName }
        commitFull(
            full.copy(
                assembly = meta?.assembly?.takeIf { it.joints.isNotEmpty() } ?: full.assembly,
                modelAttachments = rest + att
            ),
            rebuild = false
        )
        return null
    }

    /** Loads (and caches) an attached STL from the model store, or null if the file is missing/corrupt. */
    fun attachmentMesh(a: ModelAttachment): StlMesh? {
        val id = _project.value.id
        return meshCache.getOrPut("$id/${a.fileName}") {
            try { StlParser.parse(java.io.File(modelDir(id), a.fileName).readBytes()) } catch (e: Throwable) { return null }
        }
    }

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
        val loaded = store.load()
        if (loaded.projects.isEmpty()) {
            // Fresh install: Mosaico first, the old DevKitC bench stays as a loadable sample.
            val first = firstBootProjects()
            _projects.value = first
            _project.value = first.first()
            _activeBenchId.value = _project.value.effectiveBenches().first().benchId
            seededBundledIds = first.mapTo(HashSet()) { it.id }
            persist()
        } else {
            val (merged, marker) = mergeBundledProjects(loaded.projects, loaded.seededBundledIds)
            _projects.value = merged
            _project.value = merged.firstOrNull { it.id == loaded.lastProjectId } ?: merged.first()
            _activeBenchId.value = _project.value.effectiveBenches().first().benchId
            seededBundledIds = marker
            if (merged != loaded.projects || loaded.seededBundledIds == null) persist()
        }
        revalidate()
        rebuildBus()
        viewModelScope.launch {
            runState.collect { rs ->
                val engine = teachEngine ?: return@collect
                engine.onRunStateChanged(bench, rs, _activeEngine.value)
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
        val currentBoard = bench.boardId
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
        engine.next(bench, rs, _activeEngine.value)
        publishTeachSnapshot()
    }

    /** Executes the current teach step through [AgentTools], announcing every action in the transcript. */
    fun doTeachStepForMe() {
        if (_agentBusy.value) return
        val engine = teachEngine ?: return
        val step = engine.currentStep ?: return
        val calls = step.agentActions(bench)
        if (calls.isEmpty()) return
        for (call in calls) {
            val outcome = agentTools.execute(call.tool, call.args)
            _transcript.update { it + TranscriptEntry.AgentDid(outcome.announcement, outcome.ok) }
            _canUndoAgent.value = agentTools.canUndo
            if (call.tool == "run" && outcome.ok && step is LessonStep.Run) {
                val rs = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value)
                engine.recordRun(step.language, bench, rs, _activeEngine.value)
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
        engine.onProjectChanged(bench, rs, _activeEngine.value)
        publishTeachSnapshot()
    }

    private fun publishTeachSnapshot() {
        val engine = teachEngine ?: run {
            _teachState.value = null
            return
        }
        val rs = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value)
        val snap = engine.snapshot(bench, rs, _activeEngine.value)
        _teachState.value = snap

        val step = snap.currentStep
        if (step is LessonStep.Wire && step.id != lastTeachHighlightStepId) {
            lastTeachHighlightStepId = step.id
            val pins = step.targetPins(bench)
            if (pins.isNotEmpty()) setHighlight(BenchHighlight(pins = pins))
        } else if (step is LessonStep.HighlightPart && step.id != lastTeachHighlightStepId) {
            lastTeachHighlightStepId = step.id
            setHighlight(step.targetInstance(bench)?.let { BenchHighlight(partInstanceId = it) })
        } else if (step !is LessonStep.Wire && step !is LessonStep.HighlightPart && lastTeachHighlightStepId != null) {
            lastTeachHighlightStepId = null
            setHighlight(null)
        }
    }

    // ------------------------------------------------------------ internals
    private fun rebuildBus() {
        if (runner.state.value == RunState.RUNNING) { runner.stop() }
        if (arduinoRunner.state.value == RunState.RUNNING) { arduinoRunner.stop() }
        val b = HardwareBus(bench)
        b.environment.value = _environment.value
        b.refresh()
        _bus.value = b
        BenchBridge.bus = b
    }

    /** [new] is a flattened bench project (the active bench); it is written back into the full project. */
    private fun update(new: Project) {
        val old = bench
        val structureChanged = new.id != old.id || new.boardId != old.boardId || new.wires != old.wires ||
            new.parts != old.parts || new.boardX != old.boardX || new.boardY != old.boardY
        if (structureChanged) {
            _highlight.value = null
        }
        val full = _project.value
        val benchId = _activeBenchId.value
        val benchName = full.effectiveBenches().firstOrNull { it.benchId == benchId }?.name ?: new.name
        val merged = full.copy(name = new.name).withBench(new.toBench(benchId, benchName))
        _project.value = merged
        if (new.id != old.id || new.boardId != old.boardId || new.wires != old.wires ||
            new.parts.map { it.instanceId to it.partId } != old.parts.map { it.instanceId to it.partId }
        ) rebuildBus()
        _projects.value = _projects.value.map { if (it.id == merged.id) merged else it }
        revalidate()
        persist()
        syncTeachWithBench()
    }

    private fun revalidate() {
        _findings.value = Validator.validateProject(_project.value)
    }

    private fun persist() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(350)
            store.save(_projects.value, _project.value.id, seededBundledIds)
        }
    }

    /** Pins of the highlighted net (from the selected wire or selected pin). */
    fun highlightedNet(): Set<PinRef> {
        val p = bench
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
        _activeBenchId.value = target.effectiveBenches().first().benchId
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
        _activeBenchId.value = MAIN_BENCH_ID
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
            _activeBenchId.value = _project.value.effectiveBenches().first().benchId
            _highlight.value = null
            _teachBoardMismatch.value = null
            revalidate()
            rebuildBus()
            syncTeachWithBench()
        }
        persist()
    }

    // ------------------------------------------------------------ Flash to a real board (Phase 6 Slice E)
    private val _flashSettings = MutableStateFlow(flashSettings.load())
    val flashSettingsState: StateFlow<com.jondude.esp32projectmaker.flash.FlashSettingsData> = _flashSettings.asStateFlow()
    private val flashTransport = com.jondude.esp32projectmaker.flash.OkHttpFlashTransport()
    private val flashClient = com.jondude.esp32projectmaker.flash.FlashClient(flashTransport) { _flashSettings.value }
    private val compileClient = com.jondude.esp32projectmaker.flash.CompileClient(flashTransport) { _flashSettings.value }

    private val _flashHealth = MutableStateFlow("Not checked yet.")
    val flashHealthLine: StateFlow<String> = _flashHealth.asStateFlow()
    private val _flashDevices = MutableStateFlow<List<com.jondude.esp32projectmaker.flash.FlashDevice>>(emptyList())
    val flashDevices: StateFlow<List<com.jondude.esp32projectmaker.flash.FlashDevice>> = _flashDevices.asStateFlow()
    private val _flashStatus = MutableStateFlow("")
    val flashStatus: StateFlow<String> = _flashStatus.asStateFlow()
    private val _flashLog = MutableStateFlow("")
    val flashLog: StateFlow<String> = _flashLog.asStateFlow()
    private val _flashBusy = MutableStateFlow(false)
    val flashBusy: StateFlow<Boolean> = _flashBusy.asStateFlow()

    fun saveFlashSettings(baseUrl: String, token: String) {
        val next = _flashSettings.value.copy(baseUrl = baseUrl.trim(), token = token.trim())
        _flashSettings.value = next
        flashSettings.save(next)
        _flashSettings.value = flashSettings.load()
        refreshFlashHealth()
    }

    fun refreshFlashHealth() {
        viewModelScope.launch(Dispatchers.IO) {
            val h = flashClient.health()
            _flashHealth.value = if (h == null) {
                "Can't reach flashd on the Pi at ${_flashSettings.value.baseUrl} — is the Pi on and on this network?"
            } else {
                "flashd ${h.version} on the Pi — espflash ${if (h.espflash) "ready" else "NOT found"}, firmware: " +
                    (h.firmware.joinToString(", ").ifBlank { "none installed" })
            }
        }
    }

    private fun shimContents(): Map<String, String> {
        val assets = getApplication<Application>().assets
        return com.jondude.esp32projectmaker.data.SHIM_FILES.mapNotNull { f ->
            runCatching { f to assets.open("pyshims/$f").bufferedReader().use { it.readText() } }.getOrNull()
        }.toMap()
    }

    private fun activeBenchDef(): com.jondude.esp32projectmaker.model.BoardBench {
        val all = _project.value.effectiveBenches()
        return all.firstOrNull { it.benchId == _activeBenchId.value } ?: all.first()
    }

    private fun addFlashRecord(r: FlashRecord) {
        val full = _project.value
        val next = full.copy(flashRecords = full.flashRecords + r)
        _project.value = next
        _projects.value = _projects.value.map { if (it.id == next.id) next else it }
        persist()
    }

    /**
     * Builds the flash package for the ACTIVE bench and returns its request JSON (expectedMac ""), recording an
     * "exported" entry. An Arduino export is source-only (no binaries): flashd refuses it, which is honest.
     */
    fun exportFlashPackage(language: String): String {
        val full = _project.value
        val b = activeBenchDef()
        val pkg = if (language == com.jondude.esp32projectmaker.data.LANG_ARDUINO)
            com.jondude.esp32projectmaker.data.buildArduinoPackage(full, b, emptyList())
        else com.jondude.esp32projectmaker.data.buildMicroPythonPackage(full, b, shimContents())
        addFlashRecord(
            FlashRecord(b.benchId, "", pkg.manifest.packageHash, language, System.currentTimeMillis(), "exported")
        )
        return pkg.requestJson()
    }

    fun detectBoards() {
        if (_flashBusy.value) return
        _flashStatus.value = "Looking for boards on the Pi…"
        viewModelScope.launch(Dispatchers.IO) {
            val r = flashClient.detect()
            if (r.error != null) {
                _flashDevices.value = emptyList()
                _flashStatus.value = r.error
            } else {
                _flashDevices.value = r.value.orEmpty()
                _flashStatus.value = if (r.value.isNullOrEmpty()) "No boards found — plug a board into the Pi."
                else "Found ${r.value.size} board(s)."
            }
        }
    }

    fun flashToBoard(device: com.jondude.esp32projectmaker.flash.FlashDevice, language: String, flashFirmware: Boolean) {
        if (_flashBusy.value) return
        _flashBusy.value = true
        _flashLog.value = ""
        val full = _project.value
        val b = activeBenchDef()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pkg = if (language == com.jondude.esp32projectmaker.data.LANG_ARDUINO) {
                    _flashStatus.value = "Compiling on the home stack…"
                    val board = boardById(b.boardId)
                    val out = compileClient.compile(
                        b.boardId, com.jondude.esp32projectmaker.data.flashChipString(board.chip),
                        b.arduinoCode, b.arduinoLibraries
                    )
                    if (!out.ok) {
                        _flashStatus.value = "Compile failed" + (if (out.stage.isNotBlank()) " (${out.stage})" else "") + ": ${out.message}"
                        return@launch
                    }
                    com.jondude.esp32projectmaker.data.buildArduinoPackage(full, b, out.binaries)
                } else {
                    com.jondude.esp32projectmaker.data.buildMicroPythonPackage(full, b, shimContents())
                }
                fun record(result: String, boot: String = "") = addFlashRecord(
                    FlashRecord(b.benchId, device.mac, pkg.manifest.packageHash, language, System.currentTimeMillis(), result, boot)
                )
                _flashStatus.value = "Sending the package to the Pi…"
                val posted = flashClient.postJob(
                    pkg.requestJson(expectedMac = device.mac, flashFirmware = flashFirmware && language != com.jondude.esp32projectmaker.data.LANG_ARDUINO, port = device.port)
                )
                val jobId = posted.value
                if (jobId == null) {
                    _flashStatus.value = posted.error ?: "Couldn't start the flash job."
                    return@launch
                }
                _flashStatus.value = "Flashing…"
                val deadline = System.currentTimeMillis() + 5 * 60_000L
                var polls = 0
                while (System.currentTimeMillis() < deadline) {
                    delay(2000)
                    val r = flashClient.getJob(jobId)
                    val job = r.value
                    if (job == null) {
                        // Tolerate a few transient read failures before giving up.
                        if (++polls >= 5) { _flashStatus.value = r.error ?: "Lost contact with the Pi."; return@launch }
                        continue
                    }
                    polls = 0
                    _flashLog.value = job.log
                    when (job.status) {
                        "done" -> {
                            val boot = runCatching {
                                (flashJson.parseToJsonElement(job.resultJson.orEmpty()) as kotlinx.serialization.json.JsonObject)["bootLog"]
                                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                            }.getOrNull().orEmpty()
                            record("flashed", boot)
                            _flashStatus.value = "Flashed to ${device.mac}."
                            return@launch
                        }
                        "error" -> {
                            val msg = job.error ?: "the flash job failed"
                            record("error: ${msg.take(200)}")
                            _flashStatus.value = "Flash failed: $msg"
                            return@launch
                        }
                    }
                }
                _flashStatus.value = "Timed out waiting for the Pi (5 min). Check the log above and the Pi."
            } catch (e: Throwable) {
                _flashStatus.value = "Flash failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _flashBusy.value = false
            }
        }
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
        _activeBenchId.value = imported.effectiveBenches().first().benchId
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
        update(bench.copy(name = name))
        liveSessionClient.notifyProjectChanged(name)
    }

    fun changeBoard(boardId: String) {
        if (!canEdit()) return
        val newBoard = boardById(boardId)
        val validPinIds = newBoard.pins.map { it.id }.toSet()
        val kept = bench.wires.filter { w ->
            (w.from.instanceId != BOARD_INSTANCE || w.from.pinId in validPinIds) &&
                (w.to.instanceId != BOARD_INSTANCE || w.to.pinId in validPinIds)
        }
        clearSelection()
        update(bench.copy(boardId = boardId, wires = kept))
    }

    // ------------------------------------------------------------ multi-board
    fun selectBench(benchId: String) {
        if (!canEdit()) return
        if (benchId == _activeBenchId.value) return
        if (_project.value.effectiveBenches().none { it.benchId == benchId }) return
        _activeBenchId.value = benchId
        clearSelection()
        _highlight.value = null
        rebuildBus()
        syncTeachWithBench()
    }

    fun addBench(boardId: String, name: String) {
        if (!canEdit()) return
        val full = _project.value
        val existing = full.effectiveBenches()
        var n = existing.size + 1
        while (existing.any { it.benchId == "board-$n" }) n++
        val id = "board-$n"
        val displayName = name.ifBlank { boardById(boardId).name }
        val added = BoardBench(benchId = id, name = displayName, boardId = boardId)
        // Materialise first so the existing bench keeps its place, then append the new one.
        commitFull(full.copy(benches = existing + added), rebuild = false)
    }

    fun removeBench(benchId: String): Boolean {
        if (!canEdit()) return false
        val full = _project.value
        val all = full.effectiveBenches()
        if (all.size <= 1 || all.none { it.benchId == benchId }) return false
        val rest = all.filterNot { it.benchId == benchId }
        val newActive = if (_activeBenchId.value == benchId) rest.first().benchId else _activeBenchId.value
        val links = full.links.filterNot { it.fromBenchId == benchId || it.toBenchId == benchId }
        _activeBenchId.value = newActive
        val keep = rest.first { it.benchId == newActive }
        commitFull(full.copy(benches = rest, links = links).benchProject(keep))
        return true
    }

    fun renameBench(benchId: String, name: String) {
        if (name.isBlank()) return
        val full = _project.value
        val all = full.effectiveBenches()
        if (all.none { it.benchId == benchId }) return
        commitFull(full.copy(benches = all.map { if (it.benchId == benchId) it.copy(name = name) else it }), rebuild = false)
    }

    fun addLink(link: BoardLink) {
        commitFull(_project.value.copy(links = _project.value.links + link))
    }

    fun removeLink(linkId: String) {
        commitFull(_project.value.copy(links = _project.value.links.filterNot { it.id == linkId }))
    }

    /** Replaces the full project (bench list / links changed) and refreshes derived state. */
    private fun commitFull(next: Project, rebuild: Boolean = true) {
        _project.value = next
        _projects.value = _projects.value.map { if (it.id == next.id) next else it }
        _highlight.value = null
        clearSelection()
        revalidate()
        if (rebuild) rebuildBus()
        persist()
        syncTeachWithBench()
    }

    // ------------------------------------------------------------ bench edits & BenchController
    /** Run-state lock: bench edits are no-ops while either engine runs (see [RunLock]). */
    override fun canEdit(): Boolean =
        RunLock.canEdit(RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value))

    override fun currentProject(): Project = bench

    override fun snapshot(): BenchSnapshot = buildBenchSnapshot(
        project = bench,
        full = _project.value,
        activeBenchId = _activeBenchId.value,
        findings = _findings.value,
        console = sharedConsole.value,
        runState = RunLock.combinedState(runner.state.value, arduinoRunner.state.value, _activeEngine.value),
        activeEngine = _activeEngine.value
    )

    fun addPart(partId: String) {
        if (!canEdit()) return
        val def = partById(partId) ?: return
        instanceCounter++
        val n = bench.parts.size
        val placed = PlacedPart(
            instanceId = "${def.id}-${UUID.randomUUID().toString().take(6)}",
            partId = partId,
            x = 420f + (n % 4) * 30f,
            y = 420f + (n % 3) * 30f
        )
        update(bench.copy(parts = bench.parts + placed))
    }

    override fun placePart(partId: String, x: Float?, y: Float?): PlacedPart? {
        if (!canEdit()) return null
        val def = partById(partId) ?: return null
        val p = bench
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
        val p = bench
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
        val p = bench
        if (p.parts.none { it.instanceId == instanceId }) return false
        update(p.copy(parts = p.parts.map { if (it.instanceId == instanceId) it.copy(x = x, y = y) else it }))
        return true
    }

    /** Delta moves read the CURRENT position, so a drag gesture never applies a stale captured x/y. */
    fun movePartBy(instanceId: String, dx: Float, dy: Float) {
        val cur = bench.parts.firstOrNull { it.instanceId == instanceId } ?: return
        movePart(instanceId, cur.x + dx, cur.y + dy)
    }

    fun moveBoardBy(dx: Float, dy: Float) {
        val p = bench
        moveBoard(p.boardX + dx, p.boardY + dy)
    }

    fun moveBoard(x: Float, y: Float) {
        if (!canEdit()) return
        update(bench.copy(boardX = x, boardY = y))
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
        val p = bench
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
        val p = bench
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
        CodeLanguage.MICROPYTHON -> bench.microPythonCode
        CodeLanguage.ARDUINO -> bench.arduinoCode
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
        update(bench.copy(wires = bench.wires.filterNot { it.id == wid }))
        _selectedWireId.value = null
    }

    fun setWireColor(hex: String?) {
        _wireColor.value = hex
    }

    // ------------------------------------------------------------ code + simulation
    fun updateCode(code: String) {
        update(bench.copy(microPythonCode = code))
    }

    /** The example matching the open project: Mosaico's script for the Mosaico bench, the starter script otherwise. */
    fun loadDemoScript() = updateCode(
        if (bench.id == MosaicoProject.ID) MosaicoScript.MICROPYTHON else DemoScript.MICROPYTHON
    )

    fun runCode() {
        if (runner.state.value == RunState.RUNNING) return
        if (arduinoRunner.state.value == RunState.RUNNING) arduinoRunner.stop()
        _activeEngine.value = RunEngine.MICROPYTHON
        rebuildBus() // fresh bus from the current project: code sees the bench exactly as wired
        runner.start(bench.microPythonCode)
        teachEngine?.recordRun(CodeLanguage.MICROPYTHON, bench, runner.state.value, _activeEngine.value)
        publishTeachSnapshot()
    }

    fun stopCode() = runner.stop()

    fun updateArduinoCode(code: String) {
        update(bench.copy(arduinoCode = code))
    }

    fun updateArduinoLibraries(libraries: List<String>) {
        update(bench.copy(arduinoLibraries = libraries.map { it.trim() }.filter { it.isNotEmpty() }))
    }

    /** Loads the matching Arduino demo sketch + libraries for the open project. */
    fun loadArduinoDemo() {
        val isMosaico = bench.id == MosaicoProject.ID
        update(
            bench.copy(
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
        val p = bench
        arduinoRunner.start(_benchCoreAddress.value, p.arduinoCode, p.arduinoLibraries)
        teachEngine?.recordRun(CodeLanguage.ARDUINO, bench, arduinoRunner.state.value, _activeEngine.value)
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
