package com.codereel.app.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.FrostedGlassCard
import com.codereel.app.ui.components.FrostedGlassPillRow
import com.codereel.app.ui.components.HypePrimaryButton
import com.codereel.app.ui.components.HypeSecondaryButton
import com.codereel.app.ui.components.PineSwitch
import com.codereel.app.ui.theme.LocalHypePalette
import org.json.JSONArray

private data class AgentDescriptor(
    val id: String,
    val name: String,
    val subtitle: String,
    val accountHint: String,
    val sizeLabel: String,
    val installCta: String,
    val loginCta: String,
    val icon: ImageVector,
    val badgeBg: Color,
    val iconTint: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantDrawer(
    state: AppUiState,
    vm: HypeFrameViewModel
) {
    val p = LocalHypePalette.current
    val ctx = LocalContext.current
    val currentView = state.aiDrawerView

    val openBrowserUrl: (String) -> Unit = { url ->
        runCatching {
            CustomTabsIntent.Builder().build().launchUrl(ctx, Uri.parse(url))
        }
    }

    val agents = remember(p) {
        listOf(
            AgentDescriptor(
                id = "gemini",
                name = "Gemini",
                subtitle = "Pakai Gemini dengan akun Google-mu",
                accountHint = "Login langsung pakai akun Google lewat browser — otomatis tersambung ke 80 alat edit video MCP CodeReel.",
                sizeLabel = "~130 MB",
                installCta = "Pasang Gemini • ~130 MB",
                loginCta = "Mulai & Login Akun Google",
                icon = Icons.Rounded.AutoAwesome,
                badgeBg = Color.White,
                iconTint = Color(0xFF2563EB)
            ),
            AgentDescriptor(
                id = "claude",
                name = "Claude Code",
                subtitle = "Pakai Claude Code dengan akun Anthropic-mu",
                accountHint = "Unduh biner resmi Claude Code (arm64) & login langsung pakai akun Claude/Anthropic — otomatis tersambung ke MCP CodeReel.",
                sizeLabel = "~390 MB",
                installCta = "Pasang Claude Code • ~390 MB",
                loginCta = "Mulai & Login Akun Claude",
                icon = Icons.Rounded.Flare,
                badgeBg = Color.White,
                iconTint = Color(0xFFD97757)
            ),
            AgentDescriptor(
                id = "codex",
                name = "Codex",
                subtitle = "Pakai Codex dengan akun ChatGPT-mu",
                accountHint = "Unduh biner resmi OpenAI Codex & login langsung pakai akun ChatGPT/OpenAI — otomatis tersambung ke MCP CodeReel.",
                sizeLabel = "~85 MB",
                installCta = "Pasang Codex • ~85 MB",
                loginCta = "Mulai & Login Akun ChatGPT",
                icon = Icons.Rounded.Terminal,
                badgeBg = Color.White,
                iconTint = Color(0xFF4F46E5)
            ),
            AgentDescriptor(
                id = "kunci",
                name = "Kunci AI lain",
                subtitle = "API Key, 9Router & Terminal MCP (${state.aiTools.size} alat)",
                accountHint = "Pakai API Key sendiri (Gemini, OpenAI, Claude, DeepSeek, Groq, 9Router multi-key) langsung di dalam CodeReel.",
                sizeLabel = "Siap",
                installCta = "",
                loginCta = "",
                icon = Icons.Rounded.Key,
                badgeBg = Color.White,
                iconTint = p.pineDeep
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = { vm.setAiDrawerOpen(false) },
        containerColor = p.permukaan,
        contentColor = p.pineInk,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        // Pressing system Back inside Gemini / Claude / Codex / Kunci returns to Pilih AI first
        BackHandler(enabled = currentView != "pilih") {
            vm.selectAiAgent("pilih")
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .imePadding()
        ) {
            when (currentView) {
                "pilih" -> AgentChooserView(
                    state = state,
                    vm = vm,
                    agents = agents
                )
                "gemini", "claude", "codex" -> {
                    val desc = agents.first { it.id == currentView }
                    CliAgentView(
                        desc = desc,
                        state = state,
                        vm = vm,
                        onOpenBrowserUrl = openBrowserUrl
                    )
                }
                else -> BuiltInKeyAssistantView(
                    state = state,
                    vm = vm
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.AgentChooserView(
    state: AppUiState,
    vm: HypeFrameViewModel,
    agents: List<AgentDescriptor>
) {
    val p = LocalHypePalette.current
    val proot = state.prootStatus

    // Header: CodeReel badge + "Pilih AI" + Close X
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(color = p.pineDeep, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = p.accentWarm, modifier = Modifier.size(20.dp))
                }
            }
            Column {
                Text("Pilih AI", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.pineInk)
                Text("Asisten untuk edit video & MCP", fontSize = 11.5.sp, color = p.pineMuted)
            }
        }
        IconButton(onClick = { vm.setAiDrawerOpen(false) }) {
            Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = p.pineMuted)
        }
    }

    LazyColumn(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 14.dp)
    ) {
        items(agents, key = { it.id }) { agent ->
            val isPreferred = state.preferredAiAgent == agent.id
            val isInstalled = when (agent.id) {
                "gemini" -> proot?.geminiInstalled == true
                "claude" -> proot?.claudeInstalled == true
                "codex" -> proot?.codexInstalled == true
                else -> true
            }
            val isInstallingThis = state.agentInstalling == agent.id

            FrostedGlassPillRow(
                onClick = { vm.selectAiAgent(agent.id) }
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(agent.badgeBg)
                        .border(1.dp, Color.White, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(agent.icon, contentDescription = null, tint = agent.iconTint, modifier = Modifier.size(22.dp))
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            agent.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = p.pineInk
                        )
                        if (isPreferred) {
                            Surface(
                                color = p.accentWarm,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    "Dipakai",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = p.pineDeep,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        } else if (isInstalled && agent.id != "kunci") {
                            Surface(
                                color = p.hijau.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    "Terpasang",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = p.hijau,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        when {
                            isInstallingThis -> "Sedang memasang..."
                            agent.id != "kunci" && isInstalled -> "Terpasang ✓ • Siap login & edit video"
                            else -> agent.subtitle
                        },
                        fontSize = 12.sp,
                        color = if (isInstallingThis) p.accentWarm else p.pineMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = p.pineMuted,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            FrostedGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Server MCP CodeReel (80 alat)", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = p.pineInk)
                        Text(
                            if (state.mcpStatus.running) "Aktif di 127.0.0.1:${state.mcpStatus.port}/mcp • Siap dipakai semua agent"
                            else "Otomatis menyala saat Gemini / Claude / Codex dijalankan",
                            fontSize = 11.5.sp,
                            color = if (state.mcpStatus.running) p.hijau else p.pineMuted
                        )
                    }
                    PineSwitch(
                        checked = state.mcpStatus.running,
                        onCheckedChange = { vm.toggleLocalMcpServer(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.CliAgentView(
    desc: AgentDescriptor,
    state: AppUiState,
    vm: HypeFrameViewModel,
    onOpenBrowserUrl: (String) -> Unit
) {
    val p = LocalHypePalette.current
    val proot = state.prootStatus
    val isInstalled = when (desc.id) {
        "gemini" -> proot?.geminiInstalled == true
        "claude" -> proot?.claudeInstalled == true
        "codex" -> proot?.codexInstalled == true
        else -> false
    }
    val isInstalling = state.agentInstalling == desc.id
    val isRunningThis = state.agentSessionRunning && state.agentActiveName == desc.id
    var promptInput by remember(desc.id) { mutableStateOf("") }
    val logState = rememberLazyListState()
    val consoleState = rememberLazyListState()

    LaunchedEffect(state.agentInstallLogs.size) {
        if (state.agentInstallLogs.isNotEmpty()) {
            logState.animateScrollToItem(state.agentInstallLogs.lastIndex)
        }
    }
    LaunchedEffect(state.agentConsoleLines.size) {
        if (state.agentConsoleLines.isNotEmpty()) {
            consoleState.animateScrollToItem(state.agentConsoleLines.lastIndex)
        }
    }

    // Header matching Screenshot #3 workflow: Back <- + Icon + Agent Name + "Ganti" pill + Close X
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            IconButton(
                onClick = { vm.selectAiAgent("pilih") },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali ke Pilih AI", tint = p.pineInk)
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(desc.badgeBg)
                    .border(1.dp, Color.White, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(desc.icon, contentDescription = null, tint = desc.iconTint, modifier = Modifier.size(20.dp))
            }
            Text(
                desc.name,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = p.pineInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(
                onClick = { vm.selectAiAgent("pilih") },
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                border = BorderStroke(1.dp, p.glassCardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White.copy(alpha = 0.72f),
                    contentColor = p.pineDeep
                ),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Ganti", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { vm.setAiDrawerOpen(false) }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = p.pineMuted)
            }
        }
    }

    if (!isInstalled) {
        // Install screen (exact Screenshot #3 workflow inside CodeReel Frosted Glass UI)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FrostedGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(desc.subtitle, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = p.pineInk)
                    Text(desc.accountHint, fontSize = 12.5.sp, color = p.pineMuted, lineHeight = 18.sp)
                    if (proot != null) {
                        Text(
                            "Perangkat: ${proot.abi} • Ruang kosong: ${proot.freeSpaceMb} MB • Linux Mini: ${if (proot.rootfsReady) "Siap ✓" else "Diunduh otomatis"}",
                            fontSize = 11.sp,
                            color = p.pineDeep,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            HypePrimaryButton(
                text = if (isInstalling) "Memasang ${desc.name}..." else desc.installCta,
                icon = if (isInstalling) Icons.Rounded.HourglassTop else Icons.Rounded.Download,
                enabled = state.agentInstalling == null,
                large = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.installCliAgent(desc.id) }
            )

            if (isInstalling || state.agentInstallLogs.isNotEmpty()) {
                Surface(
                    color = Color(0xFF071B1A),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, p.pineDeep),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isInstalling) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = p.accentWarm
                                )
                                Text(
                                    "Jangan tutup aplikasi saat pemasangan berjalan...",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = p.accentWarm
                                )
                            }
                        }
                        LazyColumn(
                            state = logState,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(state.agentInstallLogs) { line ->
                                Text(
                                    line,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = Color(0xFFE6F4F1)
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (state.agentInstallError != null) {
                Surface(
                    color = p.bahaya.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, p.bahaya.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = p.bahaya, modifier = Modifier.size(18.dp))
                        Text(state.agentInstallError, fontSize = 12.sp, color = p.pineInk)
                    }
                }
            }

            HypeSecondaryButton(
                text = "Pakai Kunci AI / 9Router tanpa unduh",
                icon = Icons.Rounded.Key,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                onClick = { vm.selectAiAgent("kunci") }
            )
            if (proot?.rootfsReady == true && state.agentInstalling == null) {
                TextButton(
                    onClick = { vm.resetLinuxMini() },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Reset & Pasang Ulang Linux Mini", fontSize = 11.5.sp, color = p.pineMuted)
                }
            }
        }
    } else {
        // Installed CLI Agent interactive view: Launch / Direct Account Login + Live Console + Chat Input
        FrostedGlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (isRunningThis) Color(0xFF10B981) else p.accentWarm)
                        )
                        Column {
                            Text(
                                if (isRunningThis) "${desc.name} aktif • MCP tersambung"
                                else "${desc.name} terpasang ✓",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                color = p.pineInk
                            )
                            Text(
                                "Otomatis membuka browser saat butuh login akun",
                                fontSize = 11.sp,
                                color = p.pineMuted
                            )
                        }
                    }
                    if (isRunningThis) {
                        OutlinedButton(
                            onClick = { vm.stopCliAgent() },
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, p.bahaya.copy(alpha = 0.5f)),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("Hentikan", color = p.bahaya, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (!isRunningThis) {
                    HypePrimaryButton(
                        text = desc.loginCta,
                        icon = Icons.AutoMirrored.Rounded.Login,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { vm.launchCliAgent(desc.id, null, loginMode = (desc.id == "gemini"), onOpenBrowserUrl = onOpenBrowserUrl) }
                    )
                }

                if (state.agentLastAuthUrl != null) {
                    HypeSecondaryButton(
                        text = "Buka Ulang Halaman Login Browser",
                        icon = Icons.Rounded.OpenInBrowser,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenBrowserUrl(state.agentLastAuthUrl) }
                    )
                }

                if (state.lastVideoMdBreakdown != null) {
                    val bdTitle = state.lastVideoMdBreakdown.optString("title", "Video Referensi")
                    HypeSecondaryButton(
                        text = "Kirim Bedah VIDEO.md \"$bdTitle\" ke ${desc.name}",
                        icon = Icons.Rounded.Science,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val md = state.lastVideoMdBreakdown.optString("video_md_markdown")
                            val prompt = "Gunakan MCP codereel untuk menyempurnakan proyek remake '$bdTitle' agar meniru video referensi berdasarkan VIDEO.md berikut:\n$md"
                            if (isRunningThis) {
                                vm.sendCliAgentInput(prompt)
                            } else {
                                vm.launchCliAgent(desc.id, prompt, onOpenBrowserUrl = onOpenBrowserUrl)
                            }
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Surface(
            color = Color(0xFF071B1A),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, p.pineDeep),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            LazyColumn(
                state = consoleState,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (state.agentConsoleLines.isEmpty()) {
                    item {
                        Text(
                            "${desc.name} siap dipakai! Ketuk '${desc.loginCta}' di atas atau ketik perintah edit video di bawah.",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = Color(0xFF94D2BD)
                        )
                    }
                }
                items(state.agentConsoleLines) { line ->
                    Text(
                        line,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = when {
                            line.startsWith(">") || line.startsWith("$") -> Color(0xFFFACC15)
                            line.startsWith("[Login Browser]") -> Color(0xFF38BDF8)
                            else -> Color(0xFFE6F4F1)
                        }
                    )
                }
            }
        }

        val sendAction = {
            val txt = promptInput.trim()
            if (txt.isNotEmpty()) {
                promptInput = ""
                if (isRunningThis) {
                    vm.sendCliAgentInput(txt)
                } else {
                    vm.launchCliAgent(desc.id, txt, onOpenBrowserUrl = onOpenBrowserUrl)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = promptInput,
                onValueChange = { promptInput = it },
                placeholder = {
                    Text(
                        if (isRunningThis && state.agentLastAuthUrl != null)
                            "Tempel kode/URL login atau ketik perintah..."
                        else
                            "Minta ${desc.name} edit video..."
                    )
                },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f),
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendAction() })
            )
            FilledIconButton(
                onClick = sendAction,
                enabled = promptInput.isNotBlank(),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = p.pineDeep, contentColor = Color.White),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Kirim")
            }
        }
    }
}

@Composable
private fun ColumnScope.BuiltInKeyAssistantView(
    state: AppUiState,
    vm: HypeFrameViewModel
) {
    val p = LocalHypePalette.current
    var subTab by remember { mutableIntStateOf(0) } // 0 = Obrolan AI, 1 = Terminal & PRoot MCP
    var chatInput by remember { mutableStateOf("") }
    var termInput by remember { mutableStateOf("") }
    val chatListState = rememberLazyListState()

    LaunchedEffect(state.chatMessages.size, state.busyMessage) {
        val lastIdx = state.chatMessages.lastIndex
        if (lastIdx >= 0) {
            chatListState.animateScrollToItem(lastIdx)
        }
    }

    // Header with Back <- + "Ganti" agent switcher + Clear + Key Settings
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            IconButton(
                onClick = { vm.selectAiAgent("pilih") },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Pilih AI", tint = p.pineInk)
            }
            Column {
                Text("Kunci AI & MCP", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.pineInk)
                Text(
                    "${state.settingsJson.optString("active_llm_provider", "gemini")} • ${state.settingsJson.optString("active_llm_model", "gemini-2.5-flash")}",
                    fontSize = 11.sp,
                    color = p.pineMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { vm.selectAiAgent("pilih") },
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                border = BorderStroke(1.dp, p.glassCardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White.copy(alpha = 0.72f),
                    contentColor = p.pineDeep
                ),
                modifier = Modifier.height(32.dp)
            ) {
                Text("Ganti", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { vm.clearChat() }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Bersihkan chat", tint = p.pineMuted, modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = {
                    vm.setAiDrawerOpen(false)
                    vm.selectTab(MainTab.SETELAN)
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(Icons.Rounded.Key, contentDescription = "Setelan Kunci AI", tint = p.pineDeep, modifier = Modifier.size(20.dp))
            }
        }
    }

    // Pill Tab Switcher
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = subTab == 0,
            onClick = { subTab = 0 },
            shape = RoundedCornerShape(999.dp),
            label = { Text("Obrolan AI (${state.aiTools.size} alat)") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(16.dp)) },
            modifier = Modifier.weight(1f)
        )
        FilterChip(
            selected = subTab == 1,
            onClick = { subTab = 1 },
            shape = RoundedCornerShape(999.dp),
            label = { Text("Terminal & MCP") },
            leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp)) },
            modifier = Modifier.weight(1f)
        )
    }

    if (subTab == 0) {
        LazyColumn(
            state = chatListState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            if (state.chatMessages.isEmpty()) {
                item {
                    Surface(
                        color = Color.White.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Siap membantu edit video!", fontWeight = FontWeight.Bold, color = p.pineInk)
                            Text(
                                "Contoh: \"Tambahkan judul 'CodeReel Studio' di frame 0, ubah latar ke dark pine, lalu cek kualitas proyek.\"",
                                fontSize = 12.5.sp,
                                color = p.pineMuted
                            )
                        }
                    }
                }
            }

            items(state.chatMessages, key = { it.optString("id") }) { msg ->
                val isUser = msg.optString("role") == "user"
                val toolCalls = runCatching { JSONArray(msg.optString("tool_calls_json", "[]")) }.getOrDefault(JSONArray())

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isUser) p.pineDeep else Color.White,
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) {
                        Text(
                            msg.optString("content"),
                            color = if (isUser) Color.White else p.pineInk,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                    for (i in 0 until toolCalls.length()) {
                        val tc = toolCalls.getJSONObject(i)
                        val toolName = tc.optString("tool_name")
                        val needsApproval = tc.optBoolean("requires_approval", false)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, if (needsApproval) p.accentWarm else p.garis),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Alat: $toolName", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = p.pineDeep)
                                if (needsApproval) {
                                    TextButton(
                                        onClick = {
                                            val args = tc.optJSONObject("result_json")?.optJSONObject("args")?.toString() ?: "{}"
                                            vm.approveAndRunTool(toolName, args)
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Setujui", color = p.hijau, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.errorMessage != null) {
            val errText = state.errorMessage
            val isKeyError = errText.contains("Kunci", ignoreCase = true) ||
                errText.contains("API", ignoreCase = true) ||
                errText.contains("autentikasi", ignoreCase = true)
            Surface(
                color = p.bahaya.copy(alpha = 0.12f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, p.bahaya.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = p.bahaya,
                                modifier = Modifier.size(18.dp).padding(top = 1.dp)
                            )
                            Text(
                                errText,
                                fontSize = 12.sp,
                                color = p.pineInk,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { vm.dismissBanner() },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = p.pineMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    if (isKeyError) {
                        TextButton(
                            onClick = {
                                vm.dismissBanner()
                                vm.setAiDrawerOpen(false)
                                vm.selectTab(MainTab.SETELAN)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Buka Setelan Kunci AI ->", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.bahaya)
                        }
                    }
                }
            }
        }

        if (state.busyMessage != null) {
            Row(
                modifier = Modifier.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = p.pineDeep
                )
                Text(state.busyMessage, fontSize = 12.sp, color = p.pineDeep, fontWeight = FontWeight.SemiBold)
            }
        }

        val triggerSend = {
            val txt = chatInput.trim()
            if (txt.isNotEmpty() && state.busyMessage == null) {
                chatInput = ""
                vm.sendAiMessage(txt)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = chatInput,
                onValueChange = { chatInput = it },
                placeholder = { Text("Minta AI edit video...") },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f),
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { triggerSend() })
            )
            FilledIconButton(
                onClick = triggerSend,
                enabled = chatInput.isNotBlank() && state.busyMessage == null,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = p.pineDeep, contentColor = Color.White),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Kirim")
            }
        }
    } else {
        val mcp = state.mcpStatus
        val proot = state.prootStatus

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.White.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Server MCP Rust Lokal (127.0.0.1)", fontWeight = FontWeight.Bold, color = p.pineInk, fontSize = 14.sp)
                        Text(
                            if (mcp.running) "Aktif di ${mcp.host}:${mcp.port}/mcp • Token siap dipakai"
                            else "Mati • Aktifkan untuk menyambungkan Claude Code / Codex / Gemini CLI",
                            fontSize = 11.5.sp,
                            color = if (mcp.running) p.hijau else p.pineMuted
                        )
                    }
                    PineSwitch(checked = mcp.running, onCheckedChange = { vm.toggleLocalMcpServer(it) })
                }
                if (proot != null) {
                    Text(
                        "PRoot: ${if (proot.prootBinaryPresent) "Siap (${proot.abi})" else "Tidak ditemukan"} • Linux Mini: ${if (proot.rootfsReady) "Siap ✓" else "Belum"} • Bridge: ${if (proot.mcpBridgeConfigured) "Terkonfigurasi" else "Belum"}",
                        fontSize = 11.5.sp,
                        color = p.pineMuted
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Surface(
            color = Color(0xFF071B1A),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, p.pineDeep),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                items(state.terminalOutput) { line ->
                    Text(
                        line,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = if (line.startsWith("$")) Color(0xFFFACC15) else Color(0xFFE6F4F1)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = termInput,
                onValueChange = { termInput = it },
                placeholder = { Text("Perintah shell (mis. ls -la, uname -a)") },
                shape = RoundedCornerShape(24.dp),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            HypePrimaryButton("Jalankan", enabled = termInput.isNotBlank()) {
                vm.runTerminalCommand(termInput)
                termInput = ""
            }
        }
    }
}
