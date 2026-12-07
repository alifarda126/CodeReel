package com.codereel.app.bridge

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.browser.customtabs.CustomTabsIntent
import java.io.FileOutputStream
import java.util.UUID
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.codereel.app.BuildConfig
import com.codereel.app.platform.AndroidKeystoreSecretStore
import com.codereel.app.platform.GallerySaver
import com.codereel.app.platform.HardwareVideoEncoder
import com.codereel.app.platform.KeepAliveForegroundService
import com.codereel.app.platform.ProotEnvironmentStatus
import com.codereel.app.platform.ProotLinuxManager
import com.codereel.app.platform.RenderOutcome
import com.codereel.app.ui.theme.HypeThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.codereel_ffi.FfiEngineConfig
import uniffi.codereel_ffi.FfiException
import uniffi.codereel_ffi.FfiMcpStatus
import uniffi.codereel_ffi.FfiProjectSummary
import uniffi.codereel_ffi.HypeFrameEngine
import java.io.File

enum class MainTab(val id: String, val label: String) {
    BERANDA("beranda", "Beranda"),
    TEMPLATE("template", "Template"),
    IDE("ide", "Ide video"),
    SETELAN("setelan", "Setelan"),
    KLIP("klip", "Klip otomatis")
}

data class AppUiState(
    val initialized: Boolean = false,
    val activeTab: MainTab = MainTab.BERANDA,
    val tabHistory: List<MainTab> = emptyList(),
    val themeMode: HypeThemeMode = HypeThemeMode.NILA,
    val glassEnabled: Boolean = true,
    val editorOrientation: String = "portrait",
    val onboardingDone: Boolean = true,
    val settingsJson: JSONObject = JSONObject(),
    val projects: List<FfiProjectSummary> = emptyList(),
    val activeProjectJson: JSONObject? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val currentFrame: Int = 0,
    val isPlaying: Boolean = false,
    val selectedLayerId: String? = null,
    val templatesTotal: Int = 0,
    val templates: List<JSONObject> = emptyList(),
    val styleGuides: List<JSONObject> = emptyList(),
    val promptLessons: List<JSONObject> = emptyList(),
    val communityPrompts: List<JSONObject> = emptyList(),
    val clipSources: List<JSONObject> = emptyList(),
    val chatMessages: List<JSONObject> = emptyList(),
    val aiTools: List<JSONObject> = emptyList(),
    val skills: List<JSONObject> = emptyList(),
    val brandKit: JSONObject = JSONObject(),
    val budgetSummary: JSONObject = JSONObject(),
    val providersCatalog: JSONObject = JSONObject(),
    val routerProviders: List<JSONObject> = emptyList(),
    val routerTestResults: Map<String, List<JSONObject>> = emptyMap(),
    val lastGeneratedAudio: JSONObject? = null,
    val stockResults: List<JSONObject> = emptyList(),
    val accountProfile: JSONObject? = null,
    val cloudBackups: List<JSONObject> = emptyList(),
    val tiktokStatus: JSONObject = JSONObject(),
    val mcpStatus: FfiMcpStatus = FfiMcpStatus(false, "127.0.0.1", 0u, ""),
    val mcpAllowLan: Boolean = false,
    val deviceLanIp: String = "127.0.0.1",
    val prootStatus: ProotEnvironmentStatus? = null,
    val terminalOutput: List<String> = listOf(
        "CodeReel Terminal • PRoot Linux Mini & Local MCP Bridge",
        "Ketik perintah (mis. `uname -a`, `ls -la`, `env`) atau aktifkan Server MCP Lokal."
    ),
    val aiDrawerOpen: Boolean = false,
    val preferredAiAgent: String = "gemini",
    val aiDrawerView: String = "pilih",
    val agentInstalling: String? = null,
    val agentInstallLogs: List<String> = emptyList(),
    val agentInstallError: String? = null,
    val agentSessionRunning: Boolean = false,
    val agentActiveName: String? = null,
    val agentConsoleLines: List<String> = emptyList(),
    val agentLastAuthUrl: String? = null,
    val lastVideoMdBreakdown: JSONObject? = null,
    val pickedVideoUriForBedah: String? = null,
    val busyMessage: String? = null,
    val renderProgress: Float? = null,
    val lastRender: RenderOutcome? = null,
    val bannerMessage: String? = null,
    val errorMessage: String? = null
)

class HypeFrameViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private lateinit var engine: HypeFrameEngine
    private val encoder = HardwareVideoEncoder(application)
    val prootManager = ProotLinuxManager(application)
    private val prefs = application.getSharedPreferences("codereel_prefs", Context.MODE_PRIVATE)
    private var playbackJob: Job? = null
    private var agentSessionJob: Job? = null
    @Volatile
    private var lastOpenedAuthUrl: String = ""
    @Volatile
    private var lastOpenedAuthMs: Long = 0L

    init {
        val savedAgent = prefs.getString("preferred_ai_agent", "gemini") ?: "gemini"
        _state.update { it.copy(preferredAiAgent = savedAgent) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val dbFile = File(app.filesDir, "codereel.db")
                val cfg = FfiEngineConfig(
                    apiBaseUrl = BuildConfig.API_BASE_URL,
                    mockBackend = BuildConfig.MOCK_BACKEND,
                    authRedirectUri = BuildConfig.AUTH_REDIRECT_URI,
                    openrouterRedirectUri = BuildConfig.OPENROUTER_REDIRECT_URI,
                    communityUrl = BuildConfig.COMMUNITY_URL,
                    appHomepageUrl = BuildConfig.APP_HOMEPAGE_URL,
                    databasePath = dbFile.absolutePath,
                    filesDir = app.filesDir.absolutePath
                )
                engine = HypeFrameEngine(cfg, AndroidKeystoreSecretStore(app))

                // Load all 287 bundled templates from assets/template/indeks.json into Rust core
                val indexJson = runCatching {
                    app.assets.open("template/indeks.json").bufferedReader().use { it.readText() }
                }.getOrDefault("[]")
                val loadedCount = engine.loadTemplateIndexJson(indexJson).toInt()

                refreshAllInternal(loadedCount)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        initialized = true,
                        errorMessage = "Gagal memuat Rust Engine: ${err.message}"
                    )
                }
            }
        }
    }

    private fun refreshAllInternal(templatesTotalOverride: Int? = null) {
        val settings = JSONObject(engine.getSettingsJson())
        val theme = HypeThemeMode.fromId(settings.optString("theme", "nila"))
        val projects = engine.listProjects()
        val templates = parseJsonArray(engine.searchTemplatesJson("", null))
        val guides = parseJsonArray(engine.getStyleGuidesJson())
        val lessons = parseJsonArray(engine.getPromptLessonsJson())
        val prompts = runCatching { parseJsonArray(engine.fetchCommunityPromptsJson(false)) }.getOrDefault(emptyList())
        val clips = parseJsonArray(engine.listClipSourcesJson())
        val tools = parseJsonArray(engine.listAiToolsJson())
        val skills = parseJsonArray(engine.listSkillsJson())
        val brand = JSONObject(engine.getBrandKitJson())
        val budget = JSONObject(engine.getBudgetSummaryJson())
        val providers = JSONObject(engine.getProvidersCatalogJson())
        val routerProvs = runCatching { parseJsonArray(engine.listRouterProvidersJson()) }.getOrDefault(emptyList())
        val account = engine.getAccountProfileJson()?.let { runCatching { JSONObject(it) }.getOrNull() }
        val tiktok = runCatching { JSONObject(engine.tiktokStatusJson()) }.getOrDefault(JSONObject())
        val mcp = engine.getLocalMcpStatus()
        val proot = prootManager.inspectStatus()
        val chatPid = _state.value.activeProjectJson?.optString("id") ?: "home"
        val chat = parseJsonArray(engine.listChatMessagesJson(chatPid))

        _state.update { cur ->
            cur.copy(
                initialized = true,
                themeMode = theme,
                glassEnabled = settings.optBoolean("glass_enabled", true),
                editorOrientation = settings.optString("editor_orientation", "portrait"),
                onboardingDone = settings.optBoolean("onboarding_done", false),
                settingsJson = settings,
                projects = projects,
                templatesTotal = templatesTotalOverride ?: cur.templatesTotal.coerceAtLeast(templates.size),
                templates = templates,
                styleGuides = guides,
                promptLessons = lessons,
                communityPrompts = prompts,
                clipSources = clips,
                aiTools = tools,
                skills = skills,
                brandKit = brand,
                budgetSummary = budget,
                providersCatalog = providers,
                routerProviders = routerProvs,
                accountProfile = account,
                tiktokStatus = tiktok,
                mcpStatus = mcp,
                prootStatus = proot,
                chatMessages = chat
            )
        }
    }

    fun selectTab(tab: MainTab) {
        stopPlayback()
        _state.update { cur ->
            val newHistory = if (tab == cur.activeTab) {
                cur.tabHistory
            } else if (tab == MainTab.BERANDA) {
                emptyList()
            } else {
                (cur.tabHistory.filterNot { it == tab } + cur.activeTab).takeLast(8)
            }
            cur.copy(activeTab = tab, tabHistory = newHistory, activeProjectJson = null)
        }
    }

    /**
     * Navigates back to the previous tab in history, or back to Beranda.
     * Returns `true` if navigation was handled, or `false` if already at root Beranda.
     */
    fun navigateBackTab(): Boolean {
        val cur = _state.value
        if (cur.tabHistory.isNotEmpty()) {
            stopPlayback()
            val prev = cur.tabHistory.last()
            _state.update {
                it.copy(
                    activeTab = prev,
                    tabHistory = it.tabHistory.dropLast(1),
                    activeProjectJson = null
                )
            }
            return true
        }
        if (cur.activeTab != MainTab.BERANDA) {
            stopPlayback()
            _state.update { it.copy(activeTab = MainTab.BERANDA, activeProjectJson = null) }
            return true
        }
        return false
    }

    fun setAiDrawerOpen(open: Boolean, initialView: String? = null) {
        _state.update { cur ->
            val nextView = when {
                !open -> cur.aiDrawerView
                initialView != null -> initialView
                cur.agentInstalling != null -> cur.agentInstalling
                cur.agentSessionRunning && cur.agentActiveName != null -> cur.agentActiveName
                else -> "pilih"
            }
            cur.copy(aiDrawerOpen = open, aiDrawerView = nextView)
        }
        if (open) {
            viewModelScope.launch(Dispatchers.IO) {
                val pid = _state.value.activeProjectJson?.optString("id") ?: "home"
                val msgs = runCatching { parseJsonArray(engine.listChatMessagesJson(pid)) }.getOrDefault(emptyList())
                val proot = prootManager.inspectStatus()
                val mcp = runCatching { engine.getLocalMcpStatus() }.getOrDefault(_state.value.mcpStatus)
                _state.update { it.copy(chatMessages = msgs, prootStatus = proot, mcpStatus = mcp) }
            }
        }
    }

    fun selectAiAgent(agentId: String) {
        if (agentId != "pilih") {
            prefs.edit().putString("preferred_ai_agent", agentId).apply()
        }
        viewModelScope.launch(Dispatchers.IO) {
            val proot = prootManager.inspectStatus()
            _state.update { cur ->
                cur.copy(
                    aiDrawerView = agentId,
                    preferredAiAgent = if (agentId != "pilih") agentId else cur.preferredAiAgent,
                    prootStatus = proot,
                    agentInstallError = null
                )
            }
        }
    }

    fun installCliAgent(agentId: String) {
        if (_state.value.agentInstalling != null) return
        val label = when (agentId) {
            "claude" -> "Claude Code"
            "codex" -> "Codex"
            else -> "Gemini"
        }
        _state.update {
            it.copy(
                aiDrawerView = agentId,
                agentInstalling = agentId,
                agentInstallError = null,
                agentInstallLogs = listOf("Memulai pemasangan $label di Linux Mini...")
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            // Ensure local Rust MCP server is live so the newly installed CLI auto-connects to CodeReel's 80 tools!
            var mcp = runCatching { engine.getLocalMcpStatus() }.getOrDefault(_state.value.mcpStatus)
            if (!mcp.running) {
                mcp = runCatching { engine.startLocalMcpServerWithLan(_state.value.mcpAllowLan) }.getOrDefault(mcp)
            }
            KeepAliveForegroundService.start(
                app,
                "Memasang $label",
                "Mengunduh Linux Mini & CLI $label untuk CodeReel..."
            )
            val result = prootManager.installAgent(
                agentId = agentId,
                mcpPort = mcp.port.toInt(),
                mcpToken = mcp.token
            ) { logLine ->
                _state.update { cur ->
                    cur.copy(agentInstallLogs = (cur.agentInstallLogs + logLine).takeLast(80))
                }
            }
            val updatedProot = prootManager.inspectStatus()
            val updatedMcp = runCatching { engine.getLocalMcpStatus() }.getOrDefault(mcp)
            if (!updatedMcp.running) {
                KeepAliveForegroundService.stop(app)
            }
            result.onSuccess {
                prefs.edit().putString("preferred_ai_agent", agentId).apply()
                _state.update { cur ->
                    cur.copy(
                        agentInstalling = null,
                        preferredAiAgent = agentId,
                        prootStatus = updatedProot,
                        mcpStatus = updatedMcp,
                        agentInstallError = null,
                        bannerMessage = "$label berhasil dipasang! Ketuk 'Mulai & Login Akun' untuk masuk."
                    )
                }
            }.onFailure { err ->
                _state.update { cur ->
                    cur.copy(
                        agentInstalling = null,
                        prootStatus = updatedProot,
                        mcpStatus = updatedMcp,
                        agentInstallError = err.message ?: "Pemasangan $label gagal."
                    )
                }
            }
        }
    }

    fun launchCliAgent(
        agentId: String,
        initialPrompt: String? = null,
        loginMode: Boolean = false,
        onOpenBrowserUrl: (String) -> Unit
    ) {
        agentSessionJob?.cancel()
        val label = when (agentId) {
            "claude" -> "Claude Code"
            "codex" -> "Codex"
            else -> "Gemini"
        }
        val header = if (initialPrompt.isNullOrBlank()) {
            "Menjalankan $label (terhubung ke MCP CodeReel)... Jika diminta login akun, browser akan terbuka otomatis."
        } else {
            "$ $label: $initialPrompt"
        }
        _state.update {
            it.copy(
                agentSessionRunning = true,
                agentActiveName = agentId,
                agentLastAuthUrl = null,
                agentConsoleLines = (it.agentConsoleLines + header).takeLast(180)
            )
        }
        agentSessionJob = viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            var mcp = runCatching { engine.getLocalMcpStatus() }.getOrDefault(_state.value.mcpStatus)
            if (!mcp.running) {
                mcp = runCatching { engine.startLocalMcpServerWithLan(_state.value.mcpAllowLan) }.getOrDefault(mcp)
            }
            if (mcp.running) {
                prootManager.writeMcpBridgeFiles(mcp.port.toInt(), mcp.token)
            }
            KeepAliveForegroundService.start(
                app,
                "$label & CodeReel MCP Aktif",
                "Menjaga sesi login akun & sambungan 80 alat edit video tetap hidup."
            )
            _state.update { it.copy(mcpStatus = mcp, prootStatus = prootManager.inspectStatus()) }

            prootManager.startInteractiveAgent(
                agentId = agentId,
                initialPrompt = initialPrompt,
                loginMode = loginMode,
                onLine = { line ->
                    if (line.isNotBlank()) {
                        _state.update { cur ->
                            cur.copy(agentConsoleLines = (cur.agentConsoleLines + line).takeLast(220))
                        }
                    }
                },
                onOpenUrl = { url ->
                    val now = System.currentTimeMillis()
                    if (url != lastOpenedAuthUrl || now - lastOpenedAuthMs > 5000L) {
                        lastOpenedAuthUrl = url
                        lastOpenedAuthMs = now
                        _state.update { cur ->
                            cur.copy(
                                agentLastAuthUrl = url,
                                agentConsoleLines = (cur.agentConsoleLines + "[Login Browser] Membuka $url").takeLast(220)
                            )
                        }
                        viewModelScope.launch(Dispatchers.Main) {
                            onOpenBrowserUrl(url)
                        }
                    }
                },
                onExit = { code ->
                    val projects = runCatching { engine.listProjects() }.getOrDefault(_state.value.projects)
                    val activeId = _state.value.activeProjectJson?.optString("id")
                    val refreshed = activeId?.let { runCatching { JSONObject(engine.getProjectJson(it)) }.getOrNull() }
                    _state.update { cur ->
                        cur.copy(
                            agentSessionRunning = false,
                            projects = projects,
                            activeProjectJson = refreshed ?: cur.activeProjectJson,
                            agentConsoleLines = (cur.agentConsoleLines + "[Sesi $label selesai • kode $code]").takeLast(220)
                        )
                    }
                }
            )
        }
    }

    fun resetLinuxMini() {
        viewModelScope.launch(Dispatchers.IO) {
            prootManager.resetLinuxEnvironment()
            _state.update {
                it.copy(
                    prootStatus = prootManager.inspectStatus(),
                    agentInstalling = null,
                    agentInstallError = null,
                    agentInstallLogs = listOf("Linux Mini dibersihkan. Ketuk tombol Pasang untuk mengunduh ulang secara bersih."),
                    agentConsoleLines = emptyList(),
                    agentSessionRunning = false,
                    bannerMessage = "Linux Mini direset bersih."
                )
            }
        }
    }

    fun sendCliAgentInput(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _state.update { cur ->
            cur.copy(agentConsoleLines = (cur.agentConsoleLines + "> $clean").takeLast(220))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val sent = prootManager.sendAgentInput(clean)
            if (!sent) {
                _state.update { cur ->
                    cur.copy(agentConsoleLines = (cur.agentConsoleLines + "[Info] Sesi belum aktif. Ketuk 'Mulai & Login Akun' dulu.").takeLast(220))
                }
            }
        }
    }

    fun stopCliAgent() {
        agentSessionJob?.cancel()
        prootManager.stopInteractiveAgent()
        _state.update {
            it.copy(
                agentSessionRunning = false,
                agentConsoleLines = (it.agentConsoleLines + "[Sesi dihentikan oleh pengguna]").takeLast(220)
            )
        }
    }

    fun dismissBanner() = _state.update { it.copy(bannerMessage = null, errorMessage = null) }

    fun showInfoBanner(msg: String) = _state.update { it.copy(bannerMessage = msg) }

    fun completeOnboarding() {
        updateSetting { put("onboarding_done", true) }
    }

    fun updateSetting(mutator: JSONObject.() -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val cur = JSONObject(engine.getSettingsJson())
                cur.mutator()
                engine.saveSettingsJson(cur.toString())
                refreshAllInternal()
            }.onFailure { postError(it) }
        }
    }

    // ==================== PROJECTS & EDITOR ====================

    fun createProject(name: String, aspectRatio: String, fps: Int, durationSec: Int, hd: Boolean, openAiPrompt: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val jsonStr = engine.createProject(name, aspectRatio, fps.toUInt(), durationSec.toUInt(), hd)
                val proj = JSONObject(jsonStr)
                val projects = engine.listProjects()
                val chat = parseJsonArray(engine.listChatMessagesJson(proj.getString("id")))
                _state.update {
                    it.copy(
                        projects = projects,
                        activeProjectJson = proj,
                        currentFrame = 0,
                        selectedLayerId = null,
                        canUndo = false,
                        canRedo = false,
                        chatMessages = chat,
                        aiDrawerOpen = !openAiPrompt.isNullOrBlank(),
                        aiDrawerView = if (!openAiPrompt.isNullOrBlank()) "kunci" else it.aiDrawerView
                    )
                }
                if (!openAiPrompt.isNullOrBlank()) {
                    sendAiMessage(openAiPrompt)
                }
            }.onFailure { postError(it) }
        }
    }

    fun openProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val proj = JSONObject(engine.getProjectJson(projectId))
                val chat = parseJsonArray(engine.listChatMessagesJson(projectId))
                _state.update {
                    it.copy(
                        activeProjectJson = proj,
                        currentFrame = 0,
                        isPlaying = false,
                        selectedLayerId = null,
                        chatMessages = chat
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun closeEditor() {
        stopPlayback()
        viewModelScope.launch(Dispatchers.IO) {
            val projects = runCatching { engine.listProjects() }.getOrDefault(_state.value.projects)
            _state.update { it.copy(activeProjectJson = null, projects = projects, lastRender = null) }
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.duplicateProject(projectId)
                _state.update { it.copy(projects = engine.listProjects(), bannerMessage = "Proyek berhasil diduplikasi.") }
            }.onFailure { postError(it) }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.deleteProject(projectId)
                _state.update { it.copy(projects = engine.listProjects(), bannerMessage = "Proyek dihapus.") }
            }.onFailure { postError(it) }
        }
    }

    fun selectLayer(layerId: String?) = _state.update { it.copy(selectedLayerId = layerId) }

    fun seekFrame(frame: Int) {
        val maxF = (_state.value.activeProjectJson?.optInt("duration_frames", 300) ?: 300).coerceAtLeast(1)
        _state.update { it.copy(currentFrame = frame.coerceIn(0, maxF - 1)) }
    }

    fun togglePlayback() {
        if (_state.value.isPlaying) {
            stopPlayback()
            return
        }
        val proj = _state.value.activeProjectJson ?: return
        val fps = proj.optInt("fps", 30).coerceIn(15, 60)
        val total = proj.optInt("duration_frames", 300).coerceAtLeast(1)
        _state.update { it.copy(isPlaying = true) }
        playbackJob = viewModelScope.launch {
            val stepMs = (1000L / fps).coerceAtLeast(16L)
            while (true) {
                delay(stepMs)
                val next = (_state.value.currentFrame + 1) % total
                _state.update { it.copy(currentFrame = next) }
            }
        }
    }

    private fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        _state.update { it.copy(isPlaying = false) }
    }

    fun mutateTimeline(action: String, payload: JSONObject = JSONObject()) {
        val pid = _state.value.activeProjectJson?.optString("id") ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val res = JSONObject(engine.mutateProjectTimeline(pid, action, payload.toString()))
                val proj = res.getJSONObject("project")
                _state.update {
                    it.copy(
                        activeProjectJson = proj,
                        canUndo = res.optBoolean("can_undo", false),
                        canRedo = res.optBoolean("can_redo", false),
                        projects = engine.listProjects()
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun estimateRender(quality: String, onResult: (JSONObject) -> Unit) {
        val pid = _state.value.activeProjectJson?.optString("id") ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val est = JSONObject(engine.estimateRenderJson(pid, quality))
                withContext(Dispatchers.Main) { onResult(est) }
            }.onFailure { postError(it) }
        }
    }

    fun renderActiveProject(quality: String) {
        val proj = _state.value.activeProjectJson ?: return
        val pid = proj.getString("id")
        stopPlayback()
        viewModelScope.launch {
            _state.update { it.copy(renderProgress = 0.01f, errorMessage = null, lastRender = null) }
            runCatching {
                val outcome = encoder.renderProjectToMp4(proj.toString(), quality) { p ->
                    _state.update { it.copy(renderProgress = p) }
                }
                withContext(Dispatchers.IO) {
                    engine.recordRenderResult(
                        pid,
                        outcome.outputPath,
                        outcome.width.toUInt(),
                        outcome.height.toUInt(),
                        outcome.fps.toUInt(),
                        quality,
                        outcome.sizeBytes,
                        "completed",
                        null
                    )
                }
                _state.update {
                    it.copy(
                        renderProgress = null,
                        lastRender = outcome,
                        bannerMessage = "Video MP4 selesai dirender (${outcome.width}x${outcome.height}, ${outcome.sizeBytes / 1024} KB)."
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(renderProgress = null, errorMessage = "Render gagal: ${err.message}") }
            }
        }
    }

    fun saveLastRenderToGallery() {
        val outcome = _state.value.lastRender ?: return
        val name = _state.value.activeProjectJson?.optString("name", "CodeReel") ?: "CodeReel"
        viewModelScope.launch(Dispatchers.IO) {
            GallerySaver.saveVideoToGallery(getApplication(), outcome.outputPath, "${name.replace(" ", "_")}.mp4")
                .onSuccess { _state.update { it.copy(bannerMessage = "Tersimpan ke Galeri (Movies/CodeReel).") } }
                .onFailure { postError(it) }
        }
    }

    fun shareLastRender(activityContext: android.content.Context) {
        val outcome = _state.value.lastRender ?: return
        val name = _state.value.activeProjectJson?.optString("name", "CodeReel") ?: "CodeReel"
        GallerySaver.shareVideo(activityContext, outcome.outputPath, name)
    }

    // ==================== BEDAH VIDEO (VIDEO.md / rea-video) ====================

    fun setPickedVideoForBedah(uri: String?) {
        _state.update { it.copy(pickedVideoUriForBedah = uri) }
    }

    /**
     * Direct 1-tap `Bedah video` workflow (matching HypeFrame's `Tiru video`):
     * Reads real dimensions, rotation-corrected aspect ratio, and duration from the picked video,
     * copies it locally, generates an automatic `VIDEO.md` shot breakdown (`remake_style = "auto"`,
     * zero style picker!), builds the matching Editor timeline with the reference clip attached,
     * and opens the Editor ready for instant recreation.
     */
    fun imitatePickedVideoDirectly(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Membaca video referensi & menyusun bedah otomatis...") }
            runCatching {
                val app = getApplication<Application>()
                val displayName = resolveDisplayName(app, uri)
                    ?.substringBeforeLast('.')
                    ?.take(48)
                    ?.ifBlank { null }
                    ?: "Tiru Video"

                val refDir = File(app.filesDir, "bedah_refs").apply { mkdirs() }
                val outFile = File(refDir, "ref_${UUID.randomUUID().toString().take(8)}.mp4")
                app.contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(outFile).use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Tidak bisa membaca berkas video yang dipilih.")

                var rawW = 1080
                var rawH = 1920
                var rot = 0
                var durationMs = 15_000L
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(outFile.absolutePath)
                    rawW = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
                    rawH = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
                    rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 15_000L
                } finally {
                    runCatching { mmr.release() }
                }

                val realW = if (rot == 90 || rot == 270) rawH else rawW
                val realH = if (rot == 90 || rot == 270) rawW else rawH
                val ratio = if (realH > 0) realW.toFloat() / realH.toFloat() else 0.5625f
                val aspectRatio = when {
                    ratio < 0.72f -> "9:16"
                    ratio < 0.90f -> "4:5"
                    ratio <= 1.15f -> "1:1"
                    else -> "16:9"
                }
                val durationSec = ((durationMs + 500L) / 1000L).toInt().coerceIn(4, 180)
                val autoNotes = "Meniru video referensi asli secara otomatis (${realW}x${realH}, $aspectRatio, ${durationSec} detik). Pertahankan ritme, struktur adegan, transisi, dan gaya visual sesuai video sumber tanpa memilih style manual."

                val bdRaw = engine.analyzeVideoMdJson(
                    displayName,
                    outFile.absolutePath,
                    durationSec.toUInt(),
                    aspectRatio,
                    "auto",
                    autoNotes
                )
                val bdObj = JSONObject(bdRaw)
                val proj = JSONObject(engine.createProjectFromVideoMdJson(bdRaw))
                val pid = proj.getString("id")
                val totalFrames = proj.optInt("duration_frames", durationSec * 30).coerceAtLeast(30)

                // Attach the uploaded reference video directly onto the timeline for immediate visual reference
                val addMediaPayload = JSONObject().apply {
                    put("kind", "video")
                    put("name", "Video Referensi • $displayName")
                    put("path", outFile.absolutePath)
                    put("from_frame", 0)
                    put("duration_frames", totalFrames)
                    put("source", "bedah_video")
                }
                runCatching { engine.mutateProjectTimeline(pid, "add_media", addMediaPayload.toString()) }

                val refreshedProj = JSONObject(engine.getProjectJson(pid))
                val chat = parseJsonArray(engine.listChatMessagesJson(pid))
                val projects = engine.listProjects()
                val preferred = _state.value.preferredAiAgent

                _state.update {
                    it.copy(
                        busyMessage = null,
                        pickedVideoUriForBedah = null,
                        lastVideoMdBreakdown = bdObj,
                        projects = projects,
                        activeProjectJson = refreshedProj,
                        currentFrame = 0,
                        selectedLayerId = null,
                        chatMessages = chat,
                        aiDrawerOpen = true,
                        aiDrawerView = preferred,
                        bannerMessage = "Video dibedah otomatis (${realW}×${realH} • $aspectRatio • ${durationSec} dtk). Siap ditiru!"
                    )
                }

                // If built-in API Key / 9Router is active and configured, auto-send the imitation prompt!
                if (preferred == "kunci") {
                    val md = bdObj.optString("video_md_markdown")
                    if (md.isNotBlank()) {
                        sendAiMessage("Tiru video referensi '$displayName' (${realW}x${realH}, $aspectRatio, ${durationSec} detik) secara otomatis berdasarkan struktur VIDEO.md ini dan sesuaikan layer timeline agar semirip mungkin dengan video aslinya:\n\n$md")
                    }
                }
            }.onFailure { err ->
                _state.update { it.copy(busyMessage = null, pickedVideoUriForBedah = null) }
                postError(err)
            }
        }
    }

    /**
     * Builds a complete multi-section Presenter Teknologi (`pr-kinetik`) project matching
     * the interactive Presenter template sheet (optional photo/video + 4 toggleable sections
     * with per-section extra reading time).
     */
    fun createPresenterProject(
        title: String,
        mediaUri: Uri?,
        mediaIsVideo: Boolean,
        sections: List<JSONObject>,
        aspectRatio: String = "16:9"
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Menyusun proyek Presenter teknologi...") }
            runCatching {
                val app = getApplication<Application>()
                val enabled = sections.filter { it.optBoolean("enabled", true) }
                val totalSec = enabled.sumOf { it.optInt("duration_sec", 8) }.coerceAtLeast(8)
                val fps = 30
                val cleanTitle = title.trim().ifBlank { "Presenter teknologi" }

                val createdStr = engine.createProject(cleanTitle, aspectRatio, fps.toUInt(), totalSec.toUInt(), true)
                val pid = JSONObject(createdStr).getString("id")

                // Dark studio presenter backdrop matching pr-kinetik palette
                runCatching {
                    engine.mutateProjectTimeline(
                        pid,
                        "set_background",
                        JSONObject().put("color", "#050607").toString()
                    )
                }

                // Copy & attach presenter photo or video if chosen
                if (mediaUri != null) {
                    val dir = File(app.filesDir, "presenter_media").apply { mkdirs() }
                    val ext = if (mediaIsVideo) "mp4" else "jpg"
                    val dest = File(dir, "presenter_${UUID.randomUUID().toString().take(8)}.$ext")
                    app.contentResolver.openInputStream(mediaUri)?.use { inp ->
                        FileOutputStream(dest).use { out -> inp.copyTo(out) }
                    }
                    val mediaPayload = JSONObject().apply {
                        put("kind", if (mediaIsVideo) "video" else "image")
                        put("name", "Presenter")
                        put("path", dest.absolutePath)
                        put("from_frame", 0)
                        put("duration_frames", totalSec * fps)
                        put("source", "presenter")
                    }
                    runCatching { engine.mutateProjectTimeline(pid, "add_media", mediaPayload.toString()) }
                }

                // Place timed kinetic typography & accent bar layers with non-overlapping Y coordinates
                var cursorFrame = 0
                fun patchLastLayer(y: Double, x: Double = 0.5, w: Double = 0.84, h: Double = 0.16) {
                    val snap = runCatching { JSONObject(engine.getProjectJson(pid)) }.getOrNull() ?: return
                    val arr = snap.optJSONArray("layers") ?: return
                    if (arr.length() == 0) return
                    val lid = arr.getJSONObject(arr.length() - 1).optString("id")
                    if (lid.isBlank()) return
                    val patch = JSONObject().apply {
                        put("layer_id", lid)
                        put("x", x)
                        put("y", y)
                        put("width", w)
                        put("height", h)
                    }
                    runCatching { engine.mutateProjectTimeline(pid, "update_layer", patch.toString()) }
                }

                if (mediaUri != null) {
                    patchLastLayer(y = 0.50, x = 0.76, w = 0.36, h = 0.72)
                }

                val textX = if (mediaUri != null) 0.32 else 0.50
                val textW = if (mediaUri != null) 0.52 else 0.84

                enabled.forEachIndexed { idx, sec ->
                    val durFrames = (sec.optInt("duration_sec", 8).coerceAtLeast(3)) * fps
                    val heading = sec.optString("heading").ifBlank { sec.optString("label", "Bagian ${idx + 1}") }
                    val body = sec.optString("body")

                    val labelPayload = JSONObject().apply {
                        put("text", "PELAJARAN 0${idx + 1} • ${sec.optString("label", "").uppercase()}")
                        put("from_frame", cursorFrame)
                        put("duration_frames", durFrames)
                        put("color", "#7DB2FF")
                        put("font_size", 26.0)
                    }
                    runCatching { engine.mutateProjectTimeline(pid, "add_text", labelPayload.toString()) }
                    patchLastLayer(y = 0.22, x = textX, w = textW, h = 0.08)

                    val headingPayload = JSONObject().apply {
                        put("text", heading)
                        put("from_frame", cursorFrame + 4)
                        put("duration_frames", (durFrames - 4).coerceAtLeast(30))
                        put("color", "#E9ECEF")
                        put("font_size", 60.0)
                    }
                    runCatching { engine.mutateProjectTimeline(pid, "add_text", headingPayload.toString()) }
                    patchLastLayer(y = 0.40, x = textX, w = textW, h = 0.16)

                    if (body.isNotBlank()) {
                        val bodyPayload = JSONObject().apply {
                            put("text", body)
                            put("from_frame", cursorFrame + 12)
                            put("duration_frames", (durFrames - 12).coerceAtLeast(30))
                            put("color", "#CBD5E1")
                            put("font_size", 30.0)
                        }
                        runCatching { engine.mutateProjectTimeline(pid, "add_text", bodyPayload.toString()) }
                        patchLastLayer(y = 0.62, x = textX, w = textW, h = 0.22)
                    }

                    val accentPayload = JSONObject().apply {
                        put("shape", "rect")
                        put("color", if (idx % 2 == 0) "#F5B92E" else "#7DB2FF")
                        put("from_frame", cursorFrame)
                        put("duration_frames", durFrames)
                    }
                    runCatching { engine.mutateProjectTimeline(pid, "add_shape", accentPayload.toString()) }
                    patchLastLayer(y = 0.80, x = textX, w = textW * 0.6, h = 0.012)

                    cursorFrame += durFrames
                }

                val refreshedProj = JSONObject(engine.getProjectJson(pid))
                val chat = parseJsonArray(engine.listChatMessagesJson(pid))
                _state.update {
                    it.copy(
                        busyMessage = null,
                        projects = engine.listProjects(),
                        activeProjectJson = refreshedProj,
                        currentFrame = 0,
                        selectedLayerId = null,
                        chatMessages = chat,
                        bannerMessage = "Proyek Presenter ($totalSec dtk • ${enabled.size} bagian) siap di Editor!"
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyMessage = null) }
                postError(err)
            }
        }
    }

    /**
     * Real file importer for Home's `Impor file` button:
     * - Videos -> automatically delegates to direct `Bedah video` analysis
     * - Images / Audio -> copies locally and adds directly onto a new timeline project
     * - Markdown / TXT / JSON -> reads content into a new project + opens AI Assistant ready to animate
     */
    fun importPickedFile(uri: Uri) {
        val app = getApplication<Application>()
        val mime = app.contentResolver.getType(uri).orEmpty().lowercase()
        val displayName = resolveDisplayName(app, uri) ?: "Proyek Impor"
        if (mime.startsWith("video/") || displayName.endsWith(".mp4", true) || displayName.endsWith(".mov", true) || displayName.endsWith(".webm", true)) {
            imitatePickedVideoDirectly(uri)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Mengimpor $displayName...") }
            runCatching {
                val baseName = displayName.substringBeforeLast('.').take(40).ifBlank { "Proyek Impor" }
                val importDir = File(app.filesDir, "imports").apply { mkdirs() }
                val safeExt = displayName.substringAfterLast('.', "bin").take(8)
                val dest = File(importDir, "imp_${UUID.randomUUID().toString().take(8)}.$safeExt")
                app.contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(dest).use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Tidak bisa membaca berkas yang dipilih.")

                when {
                    mime.startsWith("image/") || safeExt.lowercase() in listOf("jpg", "jpeg", "png", "webp") -> {
                        val projStr = engine.createProject(baseName, "9:16", 30u, 15u, true)
                        val pid = JSONObject(projStr).getString("id")
                        engine.mutateProjectTimeline(
                            pid,
                            "add_media",
                            JSONObject().apply {
                                put("kind", "image")
                                put("name", baseName)
                                put("path", dest.absolutePath)
                                put("from_frame", 0)
                                put("duration_frames", 450)
                                put("source", "import")
                            }.toString()
                        )
                        val proj = JSONObject(engine.getProjectJson(pid))
                        _state.update {
                            it.copy(
                                busyMessage = null,
                                projects = engine.listProjects(),
                                activeProjectJson = proj,
                                currentFrame = 0,
                                bannerMessage = "Gambar '$displayName' berhasil diimpor ke Editor."
                            )
                        }
                    }
                    mime.startsWith("audio/") || safeExt.lowercase() in listOf("mp3", "wav", "m4a", "ogg") -> {
                        val projStr = engine.createProject(baseName, "9:16", 30u, 20u, true)
                        val pid = JSONObject(projStr).getString("id")
                        engine.mutateProjectTimeline(
                            pid,
                            "add_media",
                            JSONObject().apply {
                                put("kind", "audio")
                                put("name", baseName)
                                put("path", dest.absolutePath)
                                put("from_frame", 0)
                                put("duration_frames", 600)
                                put("source", "import")
                            }.toString()
                        )
                        val proj = JSONObject(engine.getProjectJson(pid))
                        _state.update {
                            it.copy(
                                busyMessage = null,
                                projects = engine.listProjects(),
                                activeProjectJson = proj,
                                currentFrame = 0,
                                bannerMessage = "Audio '$displayName' berhasil diimpor ke Timeline."
                            )
                        }
                    }
                    else -> {
                        val snippet = runCatching { dest.readText().take(2500) }.getOrDefault("")
                        val projStr = engine.createProject(baseName, "9:16", 30u, 15u, true)
                        val pid = JSONObject(projStr).getString("id")
                        if (snippet.isNotBlank()) {
                            engine.mutateProjectTimeline(
                                pid,
                                "add_text",
                                JSONObject().apply {
                                    put("text", snippet.lines().firstOrNull { it.isNotBlank() }?.take(60) ?: baseName)
                                    put("from_frame", 0)
                                    put("duration_frames", 180)
                                    put("color", "#FFFFFF")
                                    put("font_size", 48.0)
                                }.toString()
                            )
                        }
                        val proj = JSONObject(engine.getProjectJson(pid))
                        _state.update {
                            it.copy(
                                busyMessage = null,
                                projects = engine.listProjects(),
                                activeProjectJson = proj,
                                currentFrame = 0,
                                bannerMessage = "Berkas '$displayName' berhasil diimpor."
                            )
                        }
                    }
                }
            }.onFailure { err ->
                _state.update { it.copy(busyMessage = null) }
                postError(err)
            }
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    fun clearVideoMdBreakdown() {
        _state.update { it.copy(lastVideoMdBreakdown = null) }
    }

    fun analyzeVideoToVideoMd(
        title: String,
        sourceRef: String,
        durationSec: Int,
        aspectRatio: String,
        remakeStyle: String,
        notes: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val raw = engine.analyzeVideoMdJson(
                    title,
                    sourceRef,
                    durationSec.coerceIn(6, 120).toUInt(),
                    aspectRatio,
                    remakeStyle,
                    notes
                )
                val obj = JSONObject(raw)
                _state.update {
                    it.copy(
                        lastVideoMdBreakdown = obj,
                        bannerMessage = "VIDEO.md selesai dibedah (${obj.optJSONArray("shots")?.length() ?: 4} shot)."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun remakeFromLastVideoMd(alsoAskAi: Boolean = false) {
        val bd = _state.value.lastVideoMdBreakdown ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val proj = JSONObject(engine.createProjectFromVideoMdJson(bd.toString()))
                _state.update {
                    it.copy(
                        projects = engine.listProjects(),
                        activeProjectJson = proj,
                        currentFrame = 0,
                        pickedVideoUriForBedah = null,
                        aiDrawerOpen = alsoAskAi,
                        bannerMessage = "Proyek remake VIDEO.md dibuka di Editor."
                    )
                }
                if (alsoAskAi) {
                    val md = bd.optString("video_md_markdown")
                    sendAiMessage("Sempurnakan proyek remake ini berdasarkan breakdown VIDEO.md berikut dan pastikan pacing, gaya, serta Safe Area sesuai:\n\n$md")
                }
            }.onFailure { postError(it) }
        }
    }

    // ==================== TEMPLATES ====================

    fun searchTemplates(query: String, category: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val list = parseJsonArray(engine.searchTemplatesJson(query, category))
                _state.update { it.copy(templates = list) }
            }.onFailure { postError(it) }
        }
    }

    fun useTemplate(templateId: String, params: JSONObject, aspectRatio: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val proj = JSONObject(engine.instantiateTemplate(templateId, params.toString(), aspectRatio))
                _state.update {
                    it.copy(
                        projects = engine.listProjects(),
                        activeProjectJson = proj,
                        currentFrame = 0,
                        bannerMessage = "Template diterapkan ke proyek baru."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    // ==================== COMMUNITY PROMPTS ====================

    fun loadPrompts(onlyMine: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val list = parseJsonArray(engine.fetchCommunityPromptsJson(onlyMine))
                _state.update { it.copy(communityPrompts = list) }
            }.onFailure { postError(it) }
        }
    }

    fun sharePrompt(title: String, desc: String, prompt: String, category: String, format: String, style: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.shareCommunityPromptJson(title, desc, prompt, category, format, style)
                val list = parseJsonArray(engine.fetchCommunityPromptsJson(false))
                _state.update { it.copy(communityPrompts = list, bannerMessage = "Prompt berhasil dibagikan.") }
            }.onFailure { postError(it) }
        }
    }

    fun deletePrompt(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.deleteCommunityPrompt(id)
                _state.update {
                    it.copy(
                        communityPrompts = parseJsonArray(engine.fetchCommunityPromptsJson(false)),
                        bannerMessage = "Prompt dihapus."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun reportPrompt(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val msg = engine.reportCommunityPrompt(id)
                _state.update { it.copy(bannerMessage = msg) }
            }.onFailure { postError(it) }
        }
    }

    // ==================== AUTO CLIPPER ====================

    fun addClipSource(urlOrPath: String, title: String, transcript: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Menganalisis sumber klip & transkrip...") }
            runCatching {
                engine.addClipSource(urlOrPath, title, transcript)
                _state.update {
                    it.copy(
                        clipSources = parseJsonArray(engine.listClipSourcesJson()),
                        busyMessage = null,
                        bannerMessage = "Sumber klip ditambahkan & momen viral diusulkan."
                    )
                }
            }.onFailure {
                _state.update { s -> s.copy(busyMessage = null) }
                postError(it)
            }
        }
    }

    fun saveClipCaptionStyle(sourceId: String, styleJson: JSONObject) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.updateClipCaptionStyle(sourceId, styleJson.toString())
                _state.update {
                    it.copy(
                        clipSources = parseJsonArray(engine.listClipSourcesJson()),
                        bannerMessage = "Pengaturan subtitle & bingkai disimpan."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun generateClipsIntoProjects(sourceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val res = JSONObject(engine.createProjectsFromClipSource(sourceId))
                val ids = res.optJSONArray("created_project_ids")
                val projects = engine.listProjects()
                val firstId = if (ids != null && ids.length() > 0) ids.getString(0) else null
                val opened = firstId?.let { JSONObject(engine.getProjectJson(it)) }
                _state.update {
                    it.copy(
                        projects = projects,
                        activeProjectJson = opened,
                        bannerMessage = "${ids?.length() ?: 0} proyek klip 9:16 berhasil dibuat!"
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    // ==================== AI CHAT, STOCK, SKILLS, BRAND, KEYS ====================

    fun sendAiMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val pid = _state.value.activeProjectJson?.optString("id") ?: "home"
        val optimisticMsg = JSONObject().apply {
            put("id", "pending-${System.currentTimeMillis()}")
            put("project_id", pid)
            put("role", "user")
            put("content", clean)
            put("tool_calls_json", "[]")
            put("attachments_json", "[]")
            put("created_at", System.currentTimeMillis() / 1000L)
        }
        _state.update {
            it.copy(
                chatMessages = it.chatMessages + optimisticMsg,
                errorMessage = null,
                busyMessage = "Asisten AI sedang memproses..."
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.sendAiChat(pid, clean)
                val msgs = parseJsonArray(engine.listChatMessagesJson(pid))
                val budget = JSONObject(engine.getBudgetSummaryJson())
                val projects = engine.listProjects()
                val activeProj = if (pid != "home") runCatching { JSONObject(engine.getProjectJson(pid)) }.getOrNull() else null
                _state.update {
                    it.copy(
                        chatMessages = msgs,
                        budgetSummary = budget,
                        projects = projects,
                        activeProjectJson = activeProj ?: it.activeProjectJson,
                        busyMessage = null
                    )
                }
            }.onFailure { err ->
                val persistedMsgs = runCatching { parseJsonArray(engine.listChatMessagesJson(pid)) }.getOrNull()
                _state.update {
                    it.copy(
                        chatMessages = persistedMsgs ?: it.chatMessages,
                        busyMessage = null
                    )
                }
                postError(err)
            }
        }
    }

    fun approveAndRunTool(toolName: String, argsJson: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.runAiToolDirectly(toolName, argsJson, true)
                val pid = _state.value.activeProjectJson?.optString("id")
                val activeProj = pid?.let { runCatching { JSONObject(engine.getProjectJson(it)) }.getOrNull() }
                _state.update {
                    it.copy(
                        activeProjectJson = activeProj ?: it.activeProjectJson,
                        projects = engine.listProjects(),
                        bannerMessage = "Alat '$toolName' selesai dijalankan."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun clearChat() {
        val pid = _state.value.activeProjectJson?.optString("id") ?: "home"
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.clearChat(pid)
                _state.update { it.copy(chatMessages = emptyList()) }
            }.onFailure { postError(it) }
        }
    }

    fun searchStock(source: String, query: String, kind: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Mencari stok di $source...") }
            runCatching {
                val list = parseJsonArray(engine.searchStockMediaJson(source, query, kind))
                _state.update { it.copy(stockResults = list, busyMessage = null) }
            }.onFailure {
                _state.update { s -> s.copy(busyMessage = null) }
                postError(it)
            }
        }
    }

    fun saveProviderSecret(category: String, providerId: String, apiKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.saveProviderSecret(category, providerId, apiKey)
                _state.update {
                    it.copy(
                        providersCatalog = JSONObject(engine.getProvidersCatalogJson()),
                        bannerMessage = if (apiKey.isBlank()) "Kunci $providerId dihapus dari Keystore." else "Kunci $providerId disimpan aman di Android Keystore."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun setToolPermission(toolName: String, mode: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.setToolPermission(toolName, mode)
                _state.update { it.copy(aiTools = parseJsonArray(engine.listAiToolsJson())) }
            }.onFailure { postError(it) }
        }
    }

    fun saveSkill(id: String, name: String, desc: String, content: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.saveSkill(id, name, desc, content, enabled)
                _state.update { it.copy(skills = parseJsonArray(engine.listSkillsJson()), bannerMessage = "Skill disimpan.") }
            }.onFailure { postError(it) }
        }
    }

    fun toggleSkill(id: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.setSkillEnabled(id, enabled)
                _state.update { it.copy(skills = parseJsonArray(engine.listSkillsJson())) }
            }.onFailure { postError(it) }
        }
    }

    fun deleteSkill(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.deleteSkill(id)
                _state.update { it.copy(skills = parseJsonArray(engine.listSkillsJson()), bannerMessage = "Skill dihapus.") }
            }.onFailure { postError(it) }
        }
    }

    fun saveBrandKit(brandJson: JSONObject) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.saveBrandKitJson(brandJson.toString())
                _state.update { it.copy(brandKit = JSONObject(engine.getBrandKitJson()), bannerMessage = "Identitas merek disimpan.") }
            }.onFailure { postError(it) }
        }
    }

    // ==================== 9ROUTER CUSTOM PROVIDERS & MULTI-KEY ROTATION ====================

    fun upsertRouterProvider(
        id: String?,
        name: String,
        baseUrl: String,
        protocol: String,
        roundRobin: Boolean,
        stickyCount: Int,
        thinkingMode: String,
        onSavedId: (String) -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val res = JSONObject(
                    engine.upsertRouterProviderJson(
                        id,
                        name,
                        baseUrl,
                        protocol,
                        roundRobin,
                        stickyCount.coerceAtLeast(1).toUInt(),
                        thinkingMode
                    )
                )
                val list = parseJsonArray(engine.listRouterProvidersJson())
                _state.update {
                    it.copy(
                        routerProviders = list,
                        bannerMessage = "Provider '${res.optString("name")}' disimpan."
                    )
                }
                val savedId = res.optString("id")
                if (savedId.isNotBlank()) {
                    withContext(Dispatchers.Main) { onSavedId(savedId) }
                }
            }.onFailure { postError(it) }
        }
    }

    fun deleteRouterProvider(providerId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.deleteRouterProvider(providerId)
                val list = parseJsonArray(engine.listRouterProvidersJson())
                _state.update {
                    it.copy(
                        routerProviders = list,
                        bannerMessage = "Provider custom dihapus beserta semua kuncinya di Keystore."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun addRouterConnection(providerId: String, label: String, apiKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.addRouterConnectionJson(providerId, label, apiKey)
                val list = parseJsonArray(engine.listRouterProvidersJson())
                _state.update {
                    it.copy(
                        routerProviders = list,
                        bannerMessage = "API Key baru tersimpan terenkripsi di Android Keystore."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun toggleRouterConnection(providerId: String, connectionId: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.toggleRouterConnectionJson(providerId, connectionId, enabled)
                val list = parseJsonArray(engine.listRouterProvidersJson())
                _state.update { it.copy(routerProviders = list) }
            }.onFailure { postError(it) }
        }
    }

    fun deleteRouterConnection(providerId: String, connectionId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.deleteRouterConnectionJson(providerId, connectionId)
                val list = parseJsonArray(engine.listRouterProvidersJson())
                _state.update {
                    it.copy(
                        routerProviders = list,
                        bannerMessage = "Koneksi API Key dihapus dari Keystore."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun addRouterModel(providerId: String, modelId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.addRouterModelJson(providerId, modelId)
                val list = parseJsonArray(engine.listRouterProvidersJson())
                _state.update {
                    it.copy(
                        routerProviders = list,
                        bannerMessage = "Model '$modelId' ditambahkan."
                    )
                }
            }.onFailure { postError(it) }
        }
    }

    fun removeRouterModel(providerId: String, modelId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.removeRouterModelJson(providerId, modelId)
                val list = parseJsonArray(engine.listRouterProvidersJson())
                _state.update { it.copy(routerProviders = list) }
            }.onFailure { postError(it) }
        }
    }

    fun importRouterModels(providerId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Mengimpor daftar model dari /models...") }
            runCatching {
                val res = JSONObject(engine.importRouterModelsJson(providerId))
                val list = parseJsonArray(engine.listRouterProvidersJson())
                val count = res.optJSONArray("models")?.length() ?: 0
                _state.update {
                    it.copy(
                        busyMessage = null,
                        routerProviders = list,
                        bannerMessage = "Berhasil impor model ($count model tersedia)."
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyMessage = null) }
                postError(err)
            }
        }
    }

    fun testRouterConnections(providerId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Menguji semua koneksi API Key satu per satu...") }
            runCatching {
                val results = parseJsonArray(engine.testRouterConnectionsJson(providerId))
                val list = parseJsonArray(engine.listRouterProvidersJson())
                val okCount = results.count { it.optBoolean("ok", false) }
                _state.update {
                    it.copy(
                        busyMessage = null,
                        routerProviders = list,
                        routerTestResults = it.routerTestResults + (providerId to results),
                        bannerMessage = "Tes koneksi selesai: $okCount/${results.size} kunci aktif."
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyMessage = null) }
                postError(err)
            }
        }
    }

    fun activateRouterModel(providerId: String, modelId: String) {
        updateSetting {
            put("active_llm_provider", providerId)
            put("active_llm_model", modelId)
        }
        _state.update { it.copy(bannerMessage = "Model aktif: $providerId / $modelId") }
    }

    // ==================== AUDIO STUDIO (GOOGLE AI STUDIO TTS + GOOGLE FLOW/LYRIA MUSIC + ELEVENLABS) ====================

    fun clearLastGeneratedAudio() = _state.update { it.copy(lastGeneratedAudio = null) }

    fun generateVoiceover(
        provider: String,
        text: String,
        voice: String,
        style: String,
        model: String,
        addToActiveProject: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Membuat Voiceover via ${if (provider == "elevenlabs") "ElevenLabs" else "Google AI Studio TTS"}...") }
            runCatching {
                val res = JSONObject(
                    engine.generateVoiceoverJson(provider, text, voice, style, model, addToActiveProject)
                )
                val activePid = _state.value.activeProjectJson?.optString("id")
                val refreshedProj = if (addToActiveProject && !activePid.isNullOrBlank()) {
                    runCatching { JSONObject(engine.getProjectJson(activePid)) }.getOrNull()
                } else null
                val audio = res.optJSONObject("audio")
                val kb = (audio?.optInt("size_bytes", 0) ?: 0) / 1024
                _state.update {
                    it.copy(
                        busyMessage = null,
                        lastGeneratedAudio = res,
                        activeProjectJson = refreshedProj ?: it.activeProjectJson,
                        projects = engine.listProjects(),
                        bannerMessage = "VO selesai (${audio?.optString("model")}, ${kb} KB)${if (res.optString("added_layer_id").isNotBlank()) " & masuk ke Timeline!" else "."}"
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyMessage = null) }
                postError(err)
            }
        }
    }

    fun generateMusicBgm(
        provider: String,
        prompt: String,
        model: String,
        durationSec: Double = 6.0,
        addToActiveProject: Boolean
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val label = if (provider == "elevenlabs_sfx") "ElevenLabs SFX" else "Google Flow / Lyria Music"
            _state.update { it.copy(busyMessage = "Meracik audio via $label...") }
            runCatching {
                val res = JSONObject(
                    engine.generateMusicBgmJson(provider, prompt, model, durationSec, addToActiveProject)
                )
                val activePid = _state.value.activeProjectJson?.optString("id")
                val refreshedProj = if (addToActiveProject && !activePid.isNullOrBlank()) {
                    runCatching { JSONObject(engine.getProjectJson(activePid)) }.getOrNull()
                } else null
                val audio = res.optJSONObject("audio")
                val kb = (audio?.optInt("size_bytes", 0) ?: 0) / 1024
                _state.update {
                    it.copy(
                        busyMessage = null,
                        lastGeneratedAudio = res,
                        activeProjectJson = refreshedProj ?: it.activeProjectJson,
                        projects = engine.listProjects(),
                        bannerMessage = "$label selesai (${audio?.optString("model")}, ${kb} KB)${if (res.optString("added_layer_id").isNotBlank()) " & masuk ke Timeline!" else "."}"
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(busyMessage = null) }
                postError(err)
            }
        }
    }

    // ==================== AUTH, BACKUP, TIKTOK ====================

    fun startGoogleLogin(context: android.content.Context) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val res = JSONObject(engine.startGoogleLoginJson())
                val authUrl = res.getString("auth_url")
                if (res.optBoolean("is_mock", false)) {
                    val prof = JSONObject(engine.completeGoogleCallbackJson(authUrl))
                    val backups = parseJsonArray(engine.listCloudBackupsJson())
                    _state.update {
                        it.copy(
                            accountProfile = prof,
                            cloudBackups = backups,
                            bannerMessage = "Masuk sebagai ${prof.optString("name")}."
                        )
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(authUrl))
                    }
                }
            }.onFailure { postError(it) }
        }
    }

    fun startOpenRouterOAuth(context: android.content.Context) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val res = JSONObject(engine.startOpenrouterOauthJson())
                val url = res.getString("auth_url")
                withContext(Dispatchers.Main) {
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                }
            }.onFailure { postError(it) }
        }
    }

    fun handleDeepLink(intent: Intent?) {
        val uri = intent?.data ?: return
        val raw = uri.toString()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                when {
                    raw.startsWith("codereel://masuk") -> {
                        val prof = JSONObject(engine.completeGoogleCallbackJson(raw))
                        _state.update { it.copy(accountProfile = prof, bannerMessage = "Login Google berhasil.") }
                    }
                    raw.startsWith("codereel://oauth") -> {
                        engine.completeOpenrouterCallback(raw)
                        _state.update {
                            it.copy(
                                providersCatalog = JSONObject(engine.getProvidersCatalogJson()),
                                bannerMessage = "OpenRouter tersambung dan kunci tersimpan di Keystore."
                            )
                        }
                    }
                }
            }.onFailure { postError(it) }
        }
    }

    fun logoutAccount() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.logoutAccount()
                _state.update { it.copy(accountProfile = null, cloudBackups = emptyList(), bannerMessage = "Berhasil keluar.") }
            }.onFailure { postError(it) }
        }
    }

    fun refreshCloudBackups() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val list = parseJsonArray(engine.listCloudBackupsJson())
                _state.update { it.copy(cloudBackups = list) }
            }.onFailure { postError(it) }
        }
    }

    fun connectTikTok() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val msg = engine.tiktokConnect()
                val st = JSONObject(engine.tiktokStatusJson())
                _state.update { it.copy(tiktokStatus = st, bannerMessage = msg) }
            }.onFailure { postError(it) }
        }
    }

    fun disconnectTikTok() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.tiktokDisconnect()
                _state.update { it.copy(tiktokStatus = JSONObject(engine.tiktokStatusJson()), bannerMessage = "TikTok diputuskan.") }
            }.onFailure { postError(it) }
        }
    }

    fun publishToTikTok(caption: String, privacy: String, allowComments: Boolean, allowDuet: Boolean, allowStitch: Boolean) {
        val proj = _state.value.activeProjectJson ?: return
        val render = _state.value.lastRender ?: run {
            _state.update { it.copy(errorMessage = "Render video ke MP4 dulu sebelum mengirim ke TikTok.") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val req = JSONObject().apply {
                    put("project_id", proj.getString("id"))
                    put("video_path", render.outputPath)
                    put("caption", caption)
                    put("privacy_level", privacy)
                    put("allow_comments", allowComments)
                    put("allow_duet", allowDuet)
                    put("allow_stitch", allowStitch)
                    put("branded_content", false)
                }
                val res = JSONObject(engine.tiktokPublishJson(req.toString()))
                _state.update { it.copy(bannerMessage = res.optString("message", "Terkirim ke TikTok.")) }
            }.onFailure { postError(it) }
        }
    }

    // ==================== UNIVERSAL RUST MCP SERVER (HTTP + SSE + LAN) & TERMINAL ====================

    fun setMcpAllowLan(allow: Boolean) {
        val wasRunning = _state.value.mcpStatus.running
        _state.update { it.copy(mcpAllowLan = allow, deviceLanIp = detectLanIpv4()) }
        if (wasRunning) {
            toggleLocalMcpServer(enable = true, allowLan = allow)
        }
    }

    fun toggleLocalMcpServer(enable: Boolean, allowLan: Boolean = _state.value.mcpAllowLan) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val lanIp = detectLanIpv4()
                if (enable) {
                    val status = engine.startLocalMcpServerWithLan(allowLan)
                    val displayHost = if (allowLan) lanIp else "127.0.0.1"
                    val mcpUrl = "http://$displayHost:${status.port}/mcp"
                    prootManager.writeMcpBridgeFiles(status.port.toInt(), status.token)
                    KeepAliveForegroundService.start(
                        app,
                        "CodeReel MCP Aktif",
                        "$mcpUrl • 80 alat edit video siap dipakai."
                    )
                    _state.update {
                        it.copy(
                            mcpStatus = status,
                            mcpAllowLan = allowLan,
                            deviceLanIp = lanIp,
                            prootStatus = prootManager.inspectStatus(),
                            terminalOutput = it.terminalOutput + "[MCP] Universal HTTP/SSE/TCP aktif di $mcpUrl",
                            bannerMessage = "Server MCP aktif di $mcpUrl"
                        )
                    }
                } else {
                    engine.stopLocalMcpServer()
                    KeepAliveForegroundService.stop(app)
                    _state.update {
                        it.copy(
                            mcpStatus = engine.getLocalMcpStatus(),
                            deviceLanIp = lanIp,
                            terminalOutput = it.terminalOutput + "[MCP] Server dihentikan.",
                            bannerMessage = "Server MCP lokal dihentikan."
                        )
                    }
                }
            }.onFailure { postError(it) }
        }
    }

    private fun detectLanIpv4(): String {
        return runCatching {
            val ifaces = java.net.NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
            "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }

    fun runTerminalCommand(cmd: String) {
        val clean = cmd.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(terminalOutput = it.terminalOutput + "$ $clean") }
            val (code, out) = prootManager.runCommand(clean)
            val lines = out.lines().filter { it.isNotEmpty() }.ifEmpty { listOf("(selesai, kode $code)") }
            _state.update { it.copy(terminalOutput = (it.terminalOutput + lines).takeLast(200)) }
        }
    }

    private fun postError(err: Throwable) {
        val clean = when (err) {
            is FfiException.App -> err.detail.ifBlank { err.message ?: "Terjadi kesalahan." }
            else -> err.message ?: "Terjadi kesalahan tidak dikenal."
        }
        _state.update { it.copy(errorMessage = clean) }
    }

    private fun parseJsonArray(raw: String): List<JSONObject> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { runCatching { arr.getJSONObject(it) }.getOrNull() }
    }

    override fun onCleared() {
        stopPlayback()
        agentSessionJob?.cancel()
        prootManager.stopInteractiveAgent()
        runCatching { engine.stopLocalMcpServer() }
        super.onCleared()
    }
}
