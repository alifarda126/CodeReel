package com.codereel.app.bridge

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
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
    private var playbackJob: Job? = null

    init {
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

    fun setAiDrawerOpen(open: Boolean) {
        _state.update { it.copy(aiDrawerOpen = open) }
        if (open) {
            viewModelScope.launch(Dispatchers.IO) {
                val pid = _state.value.activeProjectJson?.optString("id") ?: "home"
                val msgs = runCatching { parseJsonArray(engine.listChatMessagesJson(pid)) }.getOrDefault(emptyList())
                _state.update { it.copy(chatMessages = msgs) }
            }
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
                        aiDrawerOpen = !openAiPrompt.isNullOrBlank()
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
        val pid = _state.value.activeProjectJson?.optString("id") ?: "home"
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "Asisten AI sedang memproses...") }
            runCatching {
                engine.sendAiChat(pid, text)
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
                _state.update { it.copy(busyMessage = null) }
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
        _state.update { it.copy(errorMessage = err.message ?: "Terjadi kesalahan tidak dikenal.") }
    }

    private fun parseJsonArray(raw: String): List<JSONObject> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { runCatching { arr.getJSONObject(it) }.getOrNull() }
    }

    override fun onCleared() {
        stopPlayback()
        runCatching { engine.stopLocalMcpServer() }
        super.onCleared()
    }
}
