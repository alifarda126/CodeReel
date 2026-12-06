package com.codereel.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.HypePrimaryButton
import com.codereel.app.ui.components.PineSwitch
import com.codereel.app.ui.theme.LocalHypePalette
import org.json.JSONArray

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantDrawer(
    state: AppUiState,
    vm: HypeFrameViewModel
) {
    val p = LocalHypePalette.current
    var subTab by remember { mutableIntStateOf(0) } // 0 = Obrolan AI, 1 = Terminal & PRoot MCP
    var chatInput by remember { mutableStateOf("") }
    var termInput by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = { vm.setAiDrawerOpen(false) },
        containerColor = p.permukaan,
        contentColor = p.pineInk,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                        Text("Asisten AI & MCP", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.pineInk)
                        Text(
                            "${state.settingsJson.optString("active_llm_provider", "gemini")} • ${state.settingsJson.optString("active_llm_model", "gemini-2.5-flash")}",
                            fontSize = 11.5.sp,
                            color = p.pineMuted
                        )
                    }
                }
                Row {
                    IconButton(onClick = { vm.clearChat() }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Bersihkan chat", tint = p.pineMuted)
                    }
                    IconButton(onClick = {
                        vm.setAiDrawerOpen(false)
                        vm.selectTab(MainTab.SETELAN)
                    }) {
                        Icon(Icons.Rounded.Key, contentDescription = "Kunci AI", tint = p.pineDeep)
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

                if (state.busyMessage != null) {
                    Text(state.busyMessage, fontSize = 12.sp, color = p.pineDeep, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 4.dp))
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
                        maxLines = 3
                    )
                    FilledIconButton(
                        onClick = {
                            val txt = chatInput
                            chatInput = ""
                            vm.sendAiMessage(txt)
                        },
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
                                    if (mcp.running) "Aktif di ${mcp.host}:${mcp.port} • Token siap untuk codereel-mcp"
                                    else "Mati • Aktifkan untuk menyambungkan Claude Code / Codex / Gemini CLI",
                                    fontSize = 11.5.sp,
                                    color = if (mcp.running) p.hijau else p.pineMuted
                                )
                            }
                            PineSwitch(checked = mcp.running, onCheckedChange = { vm.toggleLocalMcpServer(it) })
                        }
                        if (proot != null) {
                            Text(
                                "PRoot: ${if (proot.prootBinaryPresent) "Siap (${proot.abi})" else "Tidak ditemukan"} • Bridge: ${if (proot.mcpBridgeConfigured) "Terkonfigurasi" else "Belum"}",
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
    }
}
