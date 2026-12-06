package com.codereel.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.BuildConfig
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.*
import com.codereel.app.ui.theme.HypeThemeMode
import com.codereel.app.ui.theme.LocalHypePalette
import org.json.JSONArray
import org.json.JSONObject

private enum class SettingsSection(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val group: Int // 0 = Akun & AI, 1 = Preferensi & Studio
) {
    AKUN("Akun & Cadangan", "Masuk Google PKCE & cadangan cloud", Icons.Rounded.Person, 0),
    ASISTEN("Asisten AI & 9Router", "Provider fleksibel, multi-key rotasi & model", Icons.Rounded.AutoAwesome, 0),
    CLAUDE("Server MCP Universal", "Streamable HTTP/SSE + Wi-Fi LAN • 1-Tap Copy", Icons.Rounded.Hub, 0),
    CHATGPT("ChatGPT, Antigravity & CLI", "Konek praktis ke Claude Code, Cursor, Codex, n8n", Icons.AutoMirrored.Rounded.Chat, 0),
    MEDIA("Audio Studio & Media AI", "VO Google AI Studio, Flow/Lyria Music & ElevenLabs", Icons.Rounded.GraphicEq, 0),
    IZIN("Izin Alat AI", "Kontrol otomatis/konfirmasi untuk 76 alat", Icons.Rounded.Lock, 1),
    SKILL("Skill Prompt", "Panduan produksi bawaan & skill kustom", Icons.Rounded.Bolt, 1),
    MEREK("Identitas Merek", "Warna, tagline & panduan gaya AI", Icons.Rounded.Palette, 1),
    TAMPILAN("Tampilan & Tema", "4 tema Sage Glass & orientasi editor", Icons.Rounded.Contrast, 1),
    TENTANG("Tentang CodeReel", "Versi, backend pribadi & statistik", Icons.Rounded.Info, 1)
}

@Composable
fun SettingsScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    var activeSection by remember { mutableStateOf<SettingsSection?>(null) }

    BackHandler(enabled = activeSection != null) {
        activeSection = null
    }

    val displayName = state.accountProfile?.optString("name")?.takeIf { it.isNotBlank() } ?: "Kreator CodeReel"
    val displaySub = state.accountProfile?.optString("email")?.takeIf { it.isNotBlank() } ?: "Edisi Pribadi • com.codereel.app"

    if (activeSection == null) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Reference Screen 3 Top Bar: Back Circle + Centered "Profil" + Edit Circle
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassCircleIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Beranda",
                        onClick = { vm.selectTab(MainTab.BERANDA) }
                    )
                    Text("Profil", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
                    GlassCircleIconButton(
                        icon = Icons.Rounded.Edit,
                        contentDescription = "Ubah Tampilan",
                        onClick = { activeSection = SettingsSection.TAMPILAN }
                    )
                }
            }

            // Reference Screen 3 Frosted Profile Hero Card ("Jacob Donald" + 3 inner frosted stat boxes)
            item {
                FrostedGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(30.dp),
                    onClick = { activeSection = SettingsSection.AKUN }
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(p.pineDeep, p.biru)))
                                    .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    displayName.take(1).uppercase(),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(displayName, fontWeight = FontWeight.Bold, fontSize = 17.5.sp, color = p.pineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(displaySub, fontSize = 12.5.sp, color = p.pineMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // Exact 3-up inner frosted metric tiles (matching Age / Height / Weight)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ProfileMetricTile("Proyek", "${state.projects.size}", "video", Modifier.weight(1f))
                            ProfileMetricTile("Template", "${state.templatesTotal}", "siap", Modifier.weight(1f))
                            ProfileMetricTile("Alat AI", "${state.aiTools.size}", "MCP", Modifier.weight(1f))
                        }
                    }
                }
            }

            // Group 1 Header ("Pengaturan akun")
            item {
                Text(
                    "Pengaturan akun & AI",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.onAtmosphere,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // Inline Quick Switch Pill matching Reference Screen 3 "Sound" row!
            item {
                FrostedGlassPillRow {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Hub, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(19.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Server MCP Lokal", fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, color = p.pineInk)
                        Text(
                            if (state.mcpStatus.running) "Aktif di 127.0.0.1:${state.mcpStatus.port}" else "Ketuk untuk aktifkan jembatan AI",
                            fontSize = 11.5.sp,
                            color = p.pineMuted
                        )
                    }
                    PineSwitch(
                        checked = state.mcpStatus.running,
                        onCheckedChange = { vm.toggleLocalMcpServer(it) }
                    )
                }
            }

            items(SettingsSection.entries.filter { it.group == 0 }) { sec ->
                SettingsPillItem(sec = sec, onClick = { activeSection = sec })
            }

            // Group 2 Header ("Preferensi")
            item {
                Text(
                    "Preferensi & studio",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.onAtmosphere,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            items(SettingsSection.entries.filter { it.group == 1 }) { sec ->
                SettingsPillItem(sec = sec, onClick = { activeSection = sec })
            }
        }
    } else {
        val sec = activeSection!!
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassCircleIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Kembali ke Profil",
                    onClick = { activeSection = null }
                )
                Text(sec.title, fontSize = 17.5.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
                Box(Modifier.size(42.dp))
            }

            when (sec) {
                SettingsSection.AKUN -> AccountSubScreen(state, vm)
                SettingsSection.ASISTEN -> AiProvidersSubScreen(state, vm)
                SettingsSection.CLAUDE -> ClaudeMcpSubScreen(state, vm)
                SettingsSection.CHATGPT -> ChatGptSubScreen(state, vm)
                SettingsSection.MEDIA -> MediaAndStockSubScreen(state, vm)
                SettingsSection.IZIN -> ToolPermissionsSubScreen(state, vm)
                SettingsSection.SKILL -> SkillsSubScreen(state, vm)
                SettingsSection.MEREK -> BrandKitSubScreen(state, vm)
                SettingsSection.TAMPILAN -> AppearanceSubScreen(state, vm)
                SettingsSection.TENTANG -> AboutAppSubScreen(state)
            }
        }
    }
}

@Composable
private fun ProfileMetricTile(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    val p = LocalHypePalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.56f))
            .border(1.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(18.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, fontSize = 11.sp, color = p.pineMuted, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.pineInk)
            Text(unit, fontSize = 10.5.sp, color = p.pineMuted, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

@Composable
private fun SettingsPillItem(sec: SettingsSection, onClick: () -> Unit) {
    val p = LocalHypePalette.current
    FrostedGlassPillRow(onClick = onClick) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.72f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(sec.icon, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(sec.title, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, color = p.pineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sec.subtitle, fontSize = 11.5.sp, color = p.pineMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.pineInk.copy(alpha = 0.7f))
    }
}

@Composable
private fun AccountSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    val ctx = LocalContext.current
    val prof = state.accountProfile

    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 108.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            FrostedGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (prof == null) {
                        Text("Belum masuk akun", fontWeight = FontWeight.Bold, color = p.pineInk)
                        Text("Masuk dengan Google (OAuth 2.0 PKCE) ke server Zerops pribadimu untuk cadangan proyek dan sinkronisasi prompt.", fontSize = 13.sp, color = p.pineMuted)
                        HypePrimaryButton("Masuk dengan Google", icon = Icons.AutoMirrored.Rounded.Login, modifier = Modifier.fillMaxWidth()) {
                            vm.startGoogleLogin(ctx)
                        }
                    } else {
                        Text(prof.optString("name"), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.pineInk)
                        Text(prof.optString("email"), fontSize = 13.sp, color = p.pineMuted)
                        if (prof.optBoolean("is_mock_session", false)) {
                            Text("Mode Sesi Lokal/Mock (API_BASE_URL placeholder)", fontSize = 11.5.sp, color = p.accentWarm)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HypeSecondaryButton("Muat Cadangan", modifier = Modifier.weight(1f)) { vm.refreshCloudBackups() }
                            OutlinedButton(
                                onClick = { vm.logoutAccount() },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, p.bahaya.copy(alpha = 0.5f)),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Text("Keluar", color = p.bahaya, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        items(state.cloudBackups) { b ->
            FrostedGlassPillRow {
                Text(b.optString("name"), fontWeight = FontWeight.SemiBold, color = p.pineInk, modifier = Modifier.weight(1f))
                Text("${b.optLong("size_bytes") / 1024} KB", fontSize = 12.sp, color = p.pineMuted)
            }
        }
    }
}

@Composable
private fun AiProvidersSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    val ctx = LocalContext.current
    val llmArr = state.providersCatalog.optJSONArray("llm") ?: JSONArray()
    val activeProv = state.settingsJson.optString("active_llm_provider", "gemini")
    val activeModel = state.settingsJson.optString("active_llm_model", "gemini-2.5-flash")
    var modelInput by remember(state.settingsJson) { mutableStateOf(activeModel) }
    var customUrl by remember(state.settingsJson) { mutableStateOf(state.settingsJson.optString("custom_llm_base_url", "https://contoh.com/v1")) }
    var editingBuiltin by remember { mutableStateOf<Pair<String, String>?>(null) }

    // 9Router-style flexible custom provider state
    var selectedRouterId by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = selectedRouterId != null) {
        selectedRouterId = null
    }
    var editingRouterDialog by remember { mutableStateOf<JSONObject?>(null) }
    var showCreateRouterDialog by remember { mutableStateOf(false) }
    var prefillPreset by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var addKeyForProviderId by remember { mutableStateOf<String?>(null) }

    val selectedRouter = remember(selectedRouterId, state.routerProviders) {
        selectedRouterId?.let { sid -> state.routerProviders.firstOrNull { it.optString("id") == sid } }
    }

    if (selectedRouter != null) {
        val pid = selectedRouter.optString("id")
        val pname = selectedRouter.optString("name")
        val baseUrl = selectedRouter.optString("base_url")
        val protocolRaw = selectedRouter.optString("protocol", "OpenAiCompatible")
        val protocolShort = when {
            protocolRaw.contains("Anthropic", ignoreCase = true) -> "anthropic"
            protocolRaw.contains("Gemini", ignoreCase = true) -> "gemini"
            else -> "openai"
        }
        val protocolLabel = when (protocolShort) {
            "anthropic" -> "Anthropic Compatible Details"
            "gemini" -> "Google Gemini Compatible Details"
            else -> "OpenAI Compatible Details"
        }
        val endpointSuffix = when (protocolShort) {
            "anthropic" -> "/messages"
            "gemini" -> "/models/{model}:generateContent"
            else -> "/chat/completions"
        }
        val roundRobin = selectedRouter.optBoolean("round_robin", true)
        val stickyCount = selectedRouter.optInt("sticky_count", 1).coerceAtLeast(1)
        val thinkingMode = selectedRouter.optString("thinking_mode", "auto")
        val connsArr = selectedRouter.optJSONArray("connections") ?: JSONArray()
        val conns = (0 until connsArr.length()).map { connsArr.getJSONObject(it) }
        val modelsArr = selectedRouter.optJSONArray("models") ?: JSONArray()
        val models = (0 until modelsArr.length()).map { modelsArr.getString(it) }
        var manualModelId by remember(pid) { mutableStateOf("") }

        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Back to Providers + Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { selectedRouterId = null }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = p.onAtmosphere, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Kembali ke Daftar Provider", color = p.onAtmosphere, fontWeight = FontWeight.SemiBold)
                    }
                    Surface(shape = RoundedCornerShape(999.dp), color = p.pineDeep.copy(alpha = 0.85f)) {
                        Text(
                            "${conns.size} koneksi",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Card 1: Provider Endpoint Details (+ Add API Key / Edit / Delete)
            item {
                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(p.pineDeep),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Hub, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(pname, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.pineInk)
                                Text(protocolLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.pineDeep)
                            }
                        }
                        Text(
                            "$baseUrl$endpointSuffix",
                            fontSize = 11.5.sp,
                            color = p.pineMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            HypePrimaryButton(
                                text = "+ Add API Key",
                                icon = Icons.Rounded.Key,
                                modifier = Modifier.weight(1.3f)
                            ) { addKeyForProviderId = pid }
                            HypeSecondaryButton(
                                text = "Edit",
                                icon = Icons.Rounded.Edit,
                                modifier = Modifier.weight(0.85f)
                            ) { editingRouterDialog = selectedRouter }
                            OutlinedButton(
                                onClick = {
                                    vm.deleteRouterProvider(pid)
                                    selectedRouterId = null
                                },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, p.bahaya.copy(alpha = 0.55f)),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus", tint = p.bahaya, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // Card 2: Connections (Test One-by-One + Round Robin + Sticky + Multi-Key Rows)
            item {
                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Connections", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.pineInk)
                            OutlinedButton(
                                onClick = { vm.testRouterConnections(pid) },
                                enabled = conns.isNotEmpty() && state.busyMessage == null,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, p.pineDeep.copy(alpha = 0.45f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Test One-by-One", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = p.pineDeep)
                            }
                        }

                        // Round-Robin + Sticky Row (matching 9Router screenshot)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.55f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Round Robin", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = p.pineInk)
                                PineSwitch(
                                    checked = roundRobin,
                                    onCheckedChange = { rr ->
                                        vm.upsertRouterProvider(pid, pname, baseUrl, protocolShort, rr, stickyCount, thinkingMode)
                                    }
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Sticky:", fontSize = 12.sp, color = p.pineMuted)
                                listOf(1, 2, 3, 5).forEach { st ->
                                    FilterChip(
                                        selected = stickyCount == st,
                                        onClick = {
                                            vm.upsertRouterProvider(pid, pname, baseUrl, protocolShort, roundRobin, st, thinkingMode)
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        label = { Text("$st", fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        if (conns.isEmpty()) {
                            Text(
                                "Belum ada API Key. Ketuk '+ Add API Key' di atas — kamu bisa menambah banyak kunci untuk rotasi otomatis & failover saat 429.",
                                fontSize = 12.sp,
                                color = p.pineMuted
                            )
                        } else {
                            conns.forEachIndexed { idx, c ->
                                val cid = c.optString("id")
                                val clabel = c.optString("label", "Key #${idx + 1}")
                                val enabled = c.optBoolean("enabled", true)
                                val lastSt = c.optString("last_status", "siap")
                                val latency = if (c.isNull("last_latency_ms")) null else c.optLong("last_latency_ms", -1L).takeIf { it >= 0 }
                                val isOk = lastSt.startsWith("active", ignoreCase = true) || lastSt == "siap"

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White.copy(alpha = 0.72f))
                                        .border(1.dp, Color.White, RoundedCornerShape(18.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Key, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(18.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(clabel, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = p.pineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (isOk) p.hijau.copy(alpha = 0.16f) else p.bahaya.copy(alpha = 0.16f)
                                            ) {
                                                Text(
                                                    buildString {
                                                        append("● $lastSt")
                                                        if (latency != null) append(" (${latency}ms)")
                                                    },
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isOk) p.hijau else p.bahaya,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                            Text("API Key #${idx + 1}", fontSize = 10.5.sp, color = p.pineMuted)
                                        }
                                    }
                                    PineSwitch(
                                        checked = enabled,
                                        onCheckedChange = { vm.toggleRouterConnection(pid, cid, it) }
                                    )
                                    IconButton(onClick = { vm.deleteRouterConnection(pid, cid) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus Key", tint = p.bahaya, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Card 3: Available Models (Thinking Mode + Manual Model ID + Import from /models)
            item {
                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Available Models", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.pineInk)

                        // Thinking mode row
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Thinking:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.pineMuted)
                            listOf("auto" to "Auto", "off" to "Off", "low" to "Low", "medium" to "Medium", "high" to "High").forEach { (tm, lbl) ->
                                FilterChip(
                                    selected = thinkingMode.equals(tm, ignoreCase = true),
                                    onClick = {
                                        vm.upsertRouterProvider(pid, pname, baseUrl, protocolShort, roundRobin, stickyCount, tm)
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    label = { Text(lbl, fontSize = 11.sp) }
                                )
                            }
                        }

                        // Manual Model ID + Add + Import from /models
                        OutlinedTextField(
                            value = manualModelId,
                            onValueChange = { manualModelId = it },
                            label = { Text("Model ID (mis. deepseek-ai/DeepSeek-V4.1-Flash)") },
                            shape = RoundedCornerShape(16.dp),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            HypePrimaryButton(
                                text = "+ Add Model",
                                enabled = manualModelId.isNotBlank(),
                                modifier = Modifier.weight(1f)
                            ) {
                                vm.addRouterModel(pid, manualModelId.trim())
                                manualModelId = ""
                            }
                            HypeSecondaryButton(
                                text = "Import /models",
                                icon = Icons.Rounded.Download,
                                enabled = conns.isNotEmpty() && state.busyMessage == null,
                                modifier = Modifier.weight(1f)
                            ) {
                                vm.importRouterModels(pid)
                            }
                        }

                        if (models.isEmpty()) {
                            Text(
                                "Belum ada model. Tambah manual atau ketuk 'Import /models' untuk menarik otomatis dari server.",
                                fontSize = 12.sp,
                                color = p.pineMuted
                            )
                        } else {
                            models.forEach { m ->
                                val isCurrent = activeProv == pid && activeModel == m
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(if (isCurrent) p.pineDeep.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.72f))
                                        .border(
                                            width = if (isCurrent) 1.5.dp else 1.dp,
                                            color = if (isCurrent) p.pineDeep else Color.White,
                                            shape = RoundedCornerShape(18.dp)
                                        )
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.SmartToy, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(18.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(m, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = p.pineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("$pid/$m", fontSize = 10.5.sp, color = p.pineMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Surface(
                                        onClick = { vm.activateRouterModel(pid, m) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isCurrent) p.pineDeep else Color.White
                                    ) {
                                        Text(
                                            if (isCurrent) "Aktif ✓" else "Pakai",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isCurrent) Color.White else p.pineDeep,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                    IconButton(onClick = { vm.removeRouterModel(pid, m) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus Model", tint = p.bahaya, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        // ==================== HUB VIEW: CUSTOM 9ROUTER PROVIDERS + 8 BUILT-IN ====================
        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                FrostedGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Model Aktif & Anggaran", fontWeight = FontWeight.Bold, color = p.pineInk)
                            Surface(shape = RoundedCornerShape(999.dp), color = p.pineDeep) {
                                Text(
                                    activeProv,
                                    color = Color.White,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Text(
                            "Terpakai: $${"%.4f".format(state.budgetSummary.optDouble("total_usd", 0.0))} / $${"%.2f".format(state.budgetSummary.optDouble("monthly_limit_usd", 10.0))}",
                            color = p.pineDeep,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = modelInput,
                            onValueChange = { modelInput = it },
                            label = { Text("Model aktif") },
                            shape = RoundedCornerShape(16.dp),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (activeProv == "custom") {
                            OutlinedTextField(
                                value = customUrl,
                                onValueChange = { customUrl = it },
                                label = { Text("Base URL OpenAI-compatible") },
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            HypePrimaryButton("Simpan Model", modifier = Modifier.weight(1f)) {
                                vm.updateSetting {
                                    put("active_llm_model", modelInput.trim())
                                    put("custom_llm_base_url", customUrl.trim())
                                }
                            }
                            HypeSecondaryButton("+ Provider 9Router", icon = Icons.Rounded.Add, modifier = Modifier.weight(1.1f)) {
                                prefillPreset = null
                                showCreateRouterDialog = true
                            }
                        }
                    }
                }
            }

            // Quick 9Router Presets (1-tap prefill!)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Provider Custom (Gaya 9Router • Multi-Key & Import /models)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.onAtmosphere
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            Triple("River AI", "https://api.river.ai/v1", "openai"),
                            Triple("9Router Proxy", "http://127.0.0.1:20128/v1", "openai"),
                            Triple("Ollama Lokal", "http://127.0.0.1:11434/v1", "openai"),
                            Triple("Together AI", "https://api.together.xyz/v1", "openai"),
                            Triple("Cerebras", "https://api.cerebras.ai/v1", "openai"),
                            Triple("Gemini Custom Pool", "https://generativelanguage.googleapis.com/v1beta", "gemini")
                        ).forEach { preset ->
                            AssistChip(
                                onClick = {
                                    prefillPreset = preset
                                    showCreateRouterDialog = true
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = AssistChipDefaults.assistChipColors(containerColor = Color.White.copy(alpha = 0.72f)),
                                label = { Text("+ ${preset.first}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.pineDeep) }
                            )
                        }
                    }
                }
            }

            if (state.routerProviders.isEmpty()) {
                item {
                    FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Belum ada provider custom", fontWeight = FontWeight.Bold, color = p.pineInk)
                            Text(
                                "Tambahkan provider apa saja (River AI, 9Router, Ollama, proxy OpenAI/Anthropic/Gemini) dengan rotasi banyak API Key, Sticky, Test One-by-One, & Import /models.",
                                fontSize = 12.sp,
                                color = p.pineMuted
                            )
                        }
                    }
                }
            } else {
                items(state.routerProviders, key = { it.optString("id") }) { rp ->
                    val rpid = rp.optString("id")
                    val rname = rp.optString("name")
                    val rurl = rp.optString("base_url")
                    val connCount = rp.optJSONArray("connections")?.length() ?: 0
                    val modCount = rp.optJSONArray("models")?.length() ?: 0
                    val rr = rp.optBoolean("round_robin", true)
                    val selected = activeProv == rpid

                    FrostedGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (selected) Modifier.border(2.dp, p.pineDeep, RoundedCornerShape(22.dp)) else Modifier),
                        shape = RoundedCornerShape(22.dp),
                        onClick = { selectedRouterId = rpid }
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(p.pineDeep),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Hub, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(rname, fontWeight = FontWeight.Bold, color = p.pineInk)
                                Text(
                                    "$connCount kunci${if (rr) " • Round-Robin" else ""} • $modCount model",
                                    fontSize = 11.5.sp,
                                    color = if (connCount > 0) p.hijau else p.pineMuted
                                )
                                Text(rurl, fontSize = 10.5.sp, color = p.pineMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.pineDeep)
                        }
                    }
                }
            }

            item {
                Text(
                    "Penyedia Bawaan (8 LLM)",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.onAtmosphere,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            items((0 until llmArr.length()).map { llmArr.getJSONObject(it) }) { entry ->
                val prov = entry.getJSONObject("provider")
                val pid = prov.getString("id")
                val pname = prov.getString("name")
                val configured = entry.optBoolean("configured", false)
                val selected = activeProv == pid

                FrostedGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (selected) Modifier.border(2.dp, p.pineDeep, RoundedCornerShape(22.dp)) else Modifier),
                    shape = RoundedCornerShape(22.dp),
                    onClick = {
                        vm.updateSetting {
                            put("active_llm_provider", pid)
                            put("active_llm_model", prov.optString("default_model", "default"))
                        }
                    }
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(pname, fontWeight = FontWeight.Bold, color = p.pineInk)
                            Text(
                                if (configured) "Kunci tersimpan di Android Keystore" else "Belum ada kunci • ${prov.optString("default_model")}",
                                fontSize = 12.sp,
                                color = if (configured) p.hijau else p.pineMuted
                            )
                        }
                        if (prov.optBoolean("supports_oauth_pkce", false)) {
                            TextButton(onClick = { vm.startOpenRouterOAuth(ctx) }) {
                                Text("OAuth", color = p.biru, fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(onClick = { editingBuiltin = pid to pname }) {
                            Text(if (configured) "Ubah" else "Atur Kunci", color = p.pineDeep, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // Dialog: Create or Edit 9Router Custom Provider
    if (showCreateRouterDialog || editingRouterDialog != null) {
        val editObj = editingRouterDialog
        var name by remember(editObj, prefillPreset) { mutableStateOf(editObj?.optString("name") ?: prefillPreset?.first ?: "") }
        var url by remember(editObj, prefillPreset) { mutableStateOf(editObj?.optString("base_url") ?: prefillPreset?.second ?: "https://api.river.ai/v1") }
        var proto by remember(editObj, prefillPreset) {
            val raw = editObj?.optString("protocol") ?: prefillPreset?.third ?: "openai"
            mutableStateOf(
                when {
                    raw.contains("anthropic", ignoreCase = true) -> "anthropic"
                    raw.contains("gemini", ignoreCase = true) -> "gemini"
                    else -> "openai"
                }
            )
        }
        var rr by remember(editObj) { mutableStateOf(editObj?.optBoolean("round_robin", true) ?: true) }
        var sticky by remember(editObj) { mutableStateOf(editObj?.optInt("sticky_count", 1) ?: 1) }
        var thinking by remember(editObj) { mutableStateOf(editObj?.optString("thinking_mode", "auto") ?: "auto") }

        AlertDialog(
            onDismissRequest = {
                showCreateRouterDialog = false
                editingRouterDialog = null
            },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(26.dp),
            title = {
                Text(
                    if (editObj != null) "Ubah Provider Custom" else "Tambah Provider (Gaya 9Router)",
                    color = p.pineInk,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Provider (mis. River AI)") }, shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Base URL (tanpa /chat/completions)") }, shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Protokol API:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.pineMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("openai" to "OpenAI", "anthropic" to "Anthropic", "gemini" to "Gemini").forEach { (id, lbl) ->
                            FilterChip(selected = proto == id, onClick = { proto = id }, shape = RoundedCornerShape(999.dp), label = { Text(lbl, fontSize = 11.5.sp) })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Round-Robin Multi-Key", fontSize = 13.sp, color = p.pineInk)
                        PineSwitch(checked = rr, onCheckedChange = { rr = it })
                    }
                }
            },
            confirmButton = {
                HypePrimaryButton("Simpan", enabled = name.isNotBlank() && url.isNotBlank()) {
                    val existingId = editObj?.optString("id")?.takeIf { it.isNotBlank() }
                    vm.upsertRouterProvider(existingId, name.trim(), url.trim(), proto, rr, sticky, thinking) { savedId ->
                        selectedRouterId = savedId
                    }
                    showCreateRouterDialog = false
                    editingRouterDialog = null
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateRouterDialog = false; editingRouterDialog = null }) {
                    Text("Batal", color = p.pineMuted)
                }
            }
        )
    }

    // Dialog: Add New API Key Connection to Custom Router Provider
    addKeyForProviderId?.let { targetPid ->
        var label by remember { mutableStateOf("") }
        var keyVal by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addKeyForProviderId = null },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(26.dp),
            title = { Text("Tambah API Key (Keystore)", color = p.pineInk, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label (mis. Akun #1 / Cadangan)") }, shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = keyVal,
                        onValueChange = { keyVal = it },
                        label = { Text("API Key rahasia") },
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(16.dp),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                HypePrimaryButton("Simpan ke Keystore", enabled = keyVal.isNotBlank()) {
                    vm.addRouterConnection(targetPid, label.trim(), keyVal.trim())
                    addKeyForProviderId = null
                }
            },
            dismissButton = {
                TextButton(onClick = { addKeyForProviderId = null }) { Text("Batal", color = p.pineMuted) }
            }
        )
    }

    // Dialog: Built-in Provider Key
    editingBuiltin?.let { (pid, pname) ->
        var keyVal by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editingBuiltin = null },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(26.dp),
            title = { Text("Kunci API $pname", color = p.pineInk, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = keyVal,
                    onValueChange = { keyVal = it },
                    label = { Text("Masukkan kunci API (kosongkan untuk hapus)") },
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                HypePrimaryButton("Simpan ke Keystore") {
                    vm.saveProviderSecret("llm", pid, keyVal)
                    editingBuiltin = null
                }
            },
            dismissButton = { TextButton(onClick = { editingBuiltin = null }) { Text("Batal", color = p.pineMuted) } }
        )
    }
}

@Composable
private fun ClaudeMcpSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    val clipboard = LocalClipboardManager.current
    val mcp = state.mcpStatus
    val displayHost = if (state.mcpAllowLan && state.deviceLanIp != "127.0.0.1") state.deviceLanIp else "127.0.0.1"
    val port = if (mcp.port.toInt() > 0) mcp.port.toInt() else 8765
    val mcpUrl = "http://$displayHost:$port/mcp"
    val mcpUrlWithToken = "$mcpUrl?token=${mcp.token}"
    val sseUrlWithToken = "http://$displayHost:$port/sse?token=${mcp.token}"

    val universalJsonConfig = """
        {
          "mcpServers": {
            "codereel": {
              "url": "$mcpUrl",
              "headers": {
                "Authorization": "Bearer ${mcp.token}"
              }
            }
          }
        }
    """.trimIndent()

    val claudeCliCmd = """claude mcp add --transport http codereel "$mcpUrl" --header "Authorization: Bearer ${mcp.token}""""
    val adbCmd = "adb forward tcp:$port tcp:$port"

    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Server MCP Universal (HTTP + SSE)", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.pineInk)
                            Text("Konek praktis ke Antigravity, Claude, Cursor, Codex, n8n, & Termux", fontSize = 11.5.sp, color = p.pineMuted)
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (mcp.running) p.hijau.copy(alpha = 0.18f) else p.pineMuted.copy(alpha = 0.18f)
                        ) {
                            Text(
                                if (mcp.running) "● AKTIF" else "MATI",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (mcp.running) p.hijau else p.pineMuted,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Wi-Fi LAN Mode Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.65f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Mode Wi-Fi LAN (Tanpa Kabel USB)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.pineInk)
                            Text(
                                if (state.mcpAllowLan) "Bisa diakses laptop di Wi-Fi sama ($displayHost:$port)"
                                else "Hanya lokal HP (127.0.0.1:$port) / via ADB USB",
                                fontSize = 11.sp,
                                color = p.pineMuted
                            )
                        }
                        PineSwitch(
                            checked = state.mcpAllowLan,
                            onCheckedChange = { vm.setMcpAllowLan(it) }
                        )
                    }

                    HypePrimaryButton(
                        text = if (mcp.running) "Hentikan Server MCP (:$port)" else "Mulai Server MCP Universal (:$port)",
                        icon = if (mcp.running) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        modifier = Modifier.fillMaxWidth()
                    ) { vm.toggleLocalMcpServer(!mcp.running, state.mcpAllowLan) }
                }
            }
        }

        if (mcp.running) {
            item {
                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("1-Tap Salin Konfigurasi MCP", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = p.pineInk)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = p.pineDeep.copy(alpha = 0.08f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Endpoint HTTP: $mcpUrl", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = p.pineDeep)
                                Text("Endpoint SSE : http://$displayHost:$port/sse", fontSize = 11.sp, color = p.pineMuted)
                                Text("Health Check : http://$displayHost:$port/health", fontSize = 11.sp, color = p.pineMuted)
                                Text("Bearer Token : ${mcp.token.take(12)}••••••••", fontSize = 11.sp, color = p.pineMuted)
                            }
                        }

                        HypePrimaryButton(
                            text = "Salin URL MCP (+ Token) — ChatGPT / n8n",
                            icon = Icons.Rounded.ContentCopy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            clipboard.setText(AnnotatedString(mcpUrlWithToken))
                            vm.showInfoBanner("URL MCP (+ token) disalin! Tinggal paste ke client MCP mana saja.")
                        }

                        HypeSecondaryButton(
                            text = "Salin JSON (Antigravity / Cursor / Claude)",
                            icon = Icons.Rounded.Code,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            clipboard.setText(AnnotatedString(universalJsonConfig))
                            vm.showInfoBanner("Konfigurasi mcpServers JSON disalin ke clipboard.")
                        }

                        HypeSecondaryButton(
                            text = "Salin Perintah Claude Code CLI",
                            icon = Icons.Rounded.Terminal,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            clipboard.setText(AnnotatedString(claudeCliCmd))
                            vm.showInfoBanner("Perintah 'claude mcp add' disalin ke clipboard.")
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(sseUrlWithToken))
                                    vm.showInfoBanner("URL Legacy SSE disalin.")
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Salin SSE", fontSize = 12.sp, color = p.pineDeep, fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(adbCmd))
                                    vm.showInfoBanner("Perintah ADB USB disalin.")
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("ADB USB", fontSize = 12.sp, color = p.pineDeep, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatGptSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    val clipboard = LocalClipboardManager.current
    val mcp = state.mcpStatus
    val displayHost = if (state.mcpAllowLan && state.deviceLanIp != "127.0.0.1") state.deviceLanIp else "127.0.0.1"
    val port = if (mcp.port.toInt() > 0) mcp.port.toInt() else 8765
    val url = "http://$displayHost:$port/mcp?token=${mcp.token}"

    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ChatGPT, Antigravity, Cursor & Codex CLI", fontWeight = FontWeight.Bold, color = p.pineInk)
                Text(
                    "CodeReel sekarang menjalankan Server MCP Universal (Streamable HTTP + SSE) sehingga bisa langsung ditempel ke Antigravity, Cursor, Claude Code, Codex CLI, maupun n8n lewat Wi-Fi LAN yang sama.",
                    fontSize = 13.sp,
                    color = p.pineMuted
                )
                if (!mcp.running) {
                    HypePrimaryButton("Nyalakan Server MCP Wi-Fi LAN", icon = Icons.Rounded.Wifi, modifier = Modifier.fillMaxWidth()) {
                        vm.toggleLocalMcpServer(enable = true, allowLan = true)
                    }
                } else {
                    HypePrimaryButton("Salin URL MCP Siap Tempel", icon = Icons.Rounded.ContentCopy, modifier = Modifier.fillMaxWidth()) {
                        clipboard.setText(AnnotatedString(url))
                        vm.showInfoBanner("URL MCP disalin: http://$displayHost:$port/mcp?token=...")
                    }
                }
                HypeSecondaryButton("Buka Terminal & Obrolan AI", icon = Icons.Rounded.Terminal, modifier = Modifier.fillMaxWidth()) {
                    vm.setAiDrawerOpen(true)
                }
            }
        }
    }
}

@Composable
private fun MediaAndStockSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    val mediaArr = state.providersCatalog.optJSONArray("media") ?: JSONArray()
    val stockObj = state.providersCatalog.optJSONObject("stock") ?: JSONObject()
    val currentStt = state.settingsJson.optString("stt_engine", "groq_whisper")
    var editing by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    // Audio Studio Quick Generator state (VO Google AI Studio / BGM Google Flow Lyria / ElevenLabs)
    var audioTab by remember { mutableIntStateOf(0) } // 0 = VO Google AI Studio, 1 = BGM Google Flow/Lyria, 2 = ElevenLabs VO/SFX
    var voText by remember { mutableStateOf("Selamat datang di CodeReel, studio animasi dari kode menjadi video.") }
    var voVoice by remember { mutableStateOf("Kore") }
    var voStyle by remember { mutableStateOf("santai, hangat, ekspresif seperti kreator") }
    var bgmPrompt by remember { mutableStateOf("Upbeat lo-fi synthwave instrumental background music, 118 BPM, warm analog pads, crisp drums") }
    var lyriaModel by remember { mutableStateOf("lyria-3-clip-preview") }

    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 108.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Audio Studio Generator Card (Google AI Studio TTS + Google Flow/Lyria Music + ElevenLabs)
        item {
            FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = p.pineDeep)
                        Column {
                            Text("Audio Studio AI (VO & BGM)", fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = p.pineInk)
                            Text("Google AI Studio TTS • Google Flow/Lyria Music • ElevenLabs", fontSize = 11.sp, color = p.pineMuted)
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Triple(0, "VO Gemini", Icons.Rounded.RecordVoiceOver),
                            Triple(1, "BGM Lyria", Icons.Rounded.MusicNote),
                            Triple(2, "ElevenLabs", Icons.Rounded.GraphicEq)
                        ).forEach { (idx, lbl, ico) ->
                            FilterChip(
                                selected = audioTab == idx,
                                onClick = { audioTab = idx },
                                shape = RoundedCornerShape(999.dp),
                                leadingIcon = { Icon(ico, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                            )
                        }
                    }

                    when (audioTab) {
                        0 -> {
                            OutlinedTextField(
                                value = voText,
                                onValueChange = { voText = it },
                                label = { Text("Naskah Voiceover (Google AI Studio TTS)") },
                                shape = RoundedCornerShape(16.dp),
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Kore", "Puck", "Charon", "Fenrir", "Aoede", "Zephyr").forEach { v ->
                                    FilterChip(selected = voVoice == v, onClick = { voVoice = v }, shape = RoundedCornerShape(999.dp), label = { Text(v, fontSize = 11.5.sp) })
                                }
                            }
                            OutlinedTextField(
                                value = voStyle,
                                onValueChange = { voStyle = it },
                                label = { Text("Gaya / Ekspresi Bicara") },
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            HypePrimaryButton(
                                text = "Buat VO (Google AI Studio)",
                                icon = Icons.Rounded.RecordVoiceOver,
                                enabled = voText.isNotBlank() && state.busyMessage == null,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                vm.generateVoiceover("google_ai_studio", voText, voVoice, voStyle, "gemini-3.8-flash-tts", addToActiveProject = false)
                            }
                        }
                        1 -> {
                            OutlinedTextField(
                                value = bgmPrompt,
                                onValueChange = { bgmPrompt = it },
                                label = { Text("Prompt Musik / BGM (Google Flow / Lyria)") },
                                shape = RoundedCornerShape(16.dp),
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("lyria-3-clip-preview" to "Lyria 3 Clip (30s)", "lyria-3.5" to "Lyria 3.5 Full").forEach { (mid, lbl) ->
                                    FilterChip(selected = lyriaModel == mid, onClick = { lyriaModel = mid }, shape = RoundedCornerShape(999.dp), label = { Text(lbl, fontSize = 11.5.sp) })
                                }
                            }
                            HypePrimaryButton(
                                text = "Buat BGM (Google Flow / Lyria)",
                                icon = Icons.Rounded.MusicNote,
                                enabled = bgmPrompt.isNotBlank() && state.busyMessage == null,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                vm.generateMusicBgm("google_flow_music", bgmPrompt, lyriaModel, 30.0, addToActiveProject = false)
                            }
                        }
                        else -> {
                            OutlinedTextField(
                                value = voText,
                                onValueChange = { voText = it },
                                label = { Text("Naskah VO / Prompt SFX (ElevenLabs)") },
                                shape = RoundedCornerShape(16.dp),
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                HypePrimaryButton(
                                    text = "Buat VO",
                                    enabled = voText.isNotBlank() && state.busyMessage == null,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    vm.generateVoiceover("elevenlabs", voText, "TX3LPaxmHKxFdv7VOQHJ", "", "eleven_multilingual_v2", addToActiveProject = false)
                                }
                                HypeSecondaryButton(
                                    text = "Buat SFX",
                                    enabled = voText.isNotBlank() && state.busyMessage == null,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    vm.generateMusicBgm("elevenlabs_sfx", voText, "", 4.0, addToActiveProject = false)
                                }
                            }
                        }
                    }

                    state.lastGeneratedAudio?.optJSONObject("audio")?.let { aud ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = p.hijau.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "✓ Audio tersimpan (${aud.optString("model")} • ${aud.optInt("size_bytes") / 1024} KB)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = p.hijau
                                )
                                Text(aud.optString("file_path"), fontSize = 10.5.sp, color = p.pineMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Mesin Transkrip (STT)", fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("groq_whisper" to "Groq", "openai_whisper" to "OpenAI", "elevenlabs_scribe" to "ElevenLabs", "whisper_local" to "Lokal").forEach { (id, lbl) ->
                    FilterChip(
                        selected = currentStt == id,
                        onClick = { vm.updateSetting { put("stt_engine", id) } },
                        shape = RoundedCornerShape(999.dp),
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }
        }
        items((0 until mediaArr.length()).map { mediaArr.getJSONObject(it) }) { entry ->
            val m = entry.getJSONObject("provider")
            val id = m.getString("id")
            val name = m.getString("name")
            val ok = entry.optBoolean("configured", false)
            FrostedGlassPillRow {
                Column(Modifier.weight(1f)) {
                    Text(name, fontWeight = FontWeight.SemiBold, color = p.pineInk)
                    Text(
                        if (ok) "Kunci Keystore siap" else "Opsional (pakai kunci Gemini jika Google) • ${m.optJSONArray("capabilities")}",
                        fontSize = 11.5.sp,
                        color = if (ok) p.hijau else p.pineMuted
                    )
                }
                TextButton(onClick = { editing = Triple("media", id, name) }) { Text("Kunci", color = p.pineDeep, fontWeight = FontWeight.Bold) }
            }
        }
        item {
            Text("Media Stok (Pexels & Pixabay; NASA/Wikimedia/Openverse gratis tanpa kunci)", fontWeight = FontWeight.Medium, color = p.onAtmosphereMuted, fontSize = 12.5.sp)
        }
        items(listOf("pexels" to "Pexels", "pixabay" to "Pixabay")) { (id, name) ->
            val ok = stockObj.optBoolean(id, false)
            FrostedGlassPillRow {
                Column(Modifier.weight(1f)) {
                    Text(name, fontWeight = FontWeight.SemiBold, color = p.pineInk)
                    Text(if (ok) "Tersimpan di Keystore" else "Belum diisi", fontSize = 11.5.sp, color = if (ok) p.hijau else p.pineMuted)
                }
                TextButton(onClick = { editing = Triple("stock", id, name) }) { Text("Kunci", color = p.pineDeep, fontWeight = FontWeight.Bold) }
            }
        }
    }

    editing?.let { (cat, id, name) ->
        var key by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(26.dp),
            title = { Text("Kunci API $name", color = p.pineInk, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(value = key, onValueChange = { key = it }, visualTransformation = PasswordVisualTransformation(), label = { Text("API Key") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                HypePrimaryButton("Simpan") { vm.saveProviderSecret(cat, id, key); editing = null }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Batal", color = p.pineMuted) } }
        )
    }
}

@Composable
private fun ToolPermissionsSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    var q by remember { mutableStateOf("") }
    val filtered = state.aiTools.filter { q.isBlank() || it.optString("name").contains(q, ignoreCase = true) }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassSearchPill(value = q, onValueChange = { q = it }, placeholder = "Cari dari ${state.aiTools.size} alat AI...")
        LazyColumn(contentPadding = PaddingValues(bottom = 108.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.optString("name") }) { t ->
                val name = t.optString("name")
                val mode = t.optString("mode", "auto")
                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = p.pineInk)
                        Text(t.optString("description"), fontSize = 11.5.sp, color = p.pineMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("auto" to "Otomatis", "ask_first" to "Tanya dulu", "denied" to "Tolak").forEach { (m, lbl) ->
                                FilterChip(selected = mode == m, onClick = { vm.setToolPermission(name, m) }, shape = RoundedCornerShape(999.dp), label = { Text(lbl, fontSize = 11.sp) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillsSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    var showAdd by remember { mutableStateOf(false) }

    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 108.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            HypePrimaryButton("Tambah Skill Baru", icon = Icons.Rounded.Add, modifier = Modifier.fillMaxWidth()) { showAdd = true }
        }
        items(state.skills, key = { it.optString("id") }) { sk ->
            val id = sk.optString("id")
            val enabled = sk.optBoolean("enabled", true)
            val builtin = sk.optBoolean("is_builtin", false)
            FrostedGlassPillRow {
                Column(Modifier.weight(1f)) {
                    Text(sk.optString("name"), fontWeight = FontWeight.Bold, color = p.pineInk)
                    Text(sk.optString("description"), fontSize = 11.5.sp, color = p.pineMuted, maxLines = 2)
                }
                PineSwitch(checked = enabled, onCheckedChange = { vm.toggleSkill(id, it) })
                if (!builtin) {
                    IconButton(onClick = { vm.deleteSkill(id) }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus", tint = p.bahaya) }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(26.dp),
            title = { Text("Buat Skill AI Baru", color = p.pineInk, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama skill") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Ringkasan") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Isi panduan untuk AI") }, shape = RoundedCornerShape(16.dp), minLines = 4, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                HypePrimaryButton("Simpan", enabled = name.isNotBlank() && body.isNotBlank()) {
                    vm.saveSkill("", name, desc, body, true)
                    showAdd = false
                }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Batal", color = p.pineMuted) } }
        )
    }
}

@Composable
private fun BrandKitSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    val bk = state.brandKit
    var brandName by remember(bk) { mutableStateOf(bk.optString("brand_name", "")) }
    var tagline by remember(bk) { mutableStateOf(bk.optString("tagline", "")) }
    var voiceNotes by remember(bk) { mutableStateOf(bk.optString("voice_notes", "")) }

    Column(Modifier.padding(18.dp)) {
        FrostedGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = brandName, onValueChange = { brandName = it }, label = { Text("Nama merek / channel") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = tagline, onValueChange = { tagline = it }, label = { Text("Tagline") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = voiceNotes, onValueChange = { voiceNotes = it }, label = { Text("Panduan gaya bahasa & visual AI") }, shape = RoundedCornerShape(16.dp), minLines = 4, modifier = Modifier.fillMaxWidth())
                HypePrimaryButton("Simpan Identitas Merek", icon = Icons.Rounded.Save, modifier = Modifier.fillMaxWidth()) {
                    val updated = JSONObject(bk.toString()).apply {
                        put("brand_name", brandName.trim())
                        put("tagline", tagline.trim())
                        put("voice_notes", voiceNotes.trim())
                    }
                    vm.saveBrandKit(updated)
                }
            }
        }
    }
}

@Composable
private fun AppearanceSubScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    val swatches = mapOf(
        HypeThemeMode.LIGHT to Color(0xFFD5E2DF),
        HypeThemeMode.NILA to Color(0xFF3E5A56),
        HypeThemeMode.ARANG to Color(0xFF192927),
        HypeThemeMode.HITAM to Color(0xFF091010)
    )

    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 108.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Tema Warna CodeReel", fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
        }
        items(HypeThemeMode.entries) { mode ->
            val selected = state.themeMode == mode
            FrostedGlassPillRow(onClick = { vm.updateSetting { put("theme", mode.id) } }) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(swatches[mode]!!)
                        .border(2.dp, Color.White, CircleShape)
                )
                Text(mode.label, fontWeight = FontWeight.SemiBold, color = p.pineInk, modifier = Modifier.weight(1f))
                if (selected) Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = p.pineDeep)
            }
        }
        item {
            FrostedGlassPillRow {
                Text("Efek kaca (Glassmorphism)", color = p.pineInk, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                PineSwitch(checked = state.glassEnabled, onCheckedChange = { v -> vm.updateSetting { put("glass_enabled", v) } })
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.editorOrientation == "portrait",
                    onClick = { vm.updateSetting { put("editor_orientation", "portrait") } },
                    shape = RoundedCornerShape(999.dp),
                    label = { Text("Editor Tegak (Portrait)") }
                )
                FilterChip(
                    selected = state.editorOrientation == "landscape",
                    onClick = { vm.updateSetting { put("editor_orientation", "landscape") } },
                    shape = RoundedCornerShape(999.dp),
                    label = { Text("Editor Miring (Landscape)") }
                )
            }
        }
    }
}

@Composable
private fun AboutAppSubScreen(state: AppUiState) {
    val p = LocalHypePalette.current
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FrostedGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CodeReel — Edisi Pribadi", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.pineInk)
                Text("Semua fitur terbuka penuh tanpa langganan atau iklan.", fontSize = 13.sp, color = p.hijau, fontWeight = FontWeight.SemiBold)
                HorizontalDivider(color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))
                Text("Package: ${BuildConfig.APPLICATION_ID}", fontSize = 12.5.sp, color = p.pineMuted)
                Text("Versi: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})", fontSize = 12.5.sp, color = p.pineInk)
                Text("Backend URL: ${BuildConfig.API_BASE_URL}", fontSize = 12.5.sp, color = p.pineMuted)
                Text("Mode Mock/Offline: ${if (BuildConfig.MOCK_BACKEND) "Aktif" else "Nonaktif (Live)"}", fontSize = 12.5.sp, color = p.pineMuted)
                Text("Template dimuat: ${state.templatesTotal} • Alat AI/MCP: ${state.aiTools.size}", fontSize = 12.5.sp, color = p.pineMuted)
            }
        }
    }
}
