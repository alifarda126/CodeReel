package com.codereel.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.*
import com.codereel.app.ui.theme.LocalHypePalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptFeedScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    var onlyMine by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var showShareSheet by remember { mutableStateOf(false) }

    val filtered = remember(state.communityPrompts, search) {
        val q = search.trim().lowercase()
        state.communityPrompts.filter { item ->
            q.isEmpty() ||
                item.optString("title").lowercase().contains(q) ||
                item.optString("prompt_text").lowercase().contains(q) ||
                item.optString("category").lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Reference Screen 2 Top Bar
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
                Text("Ide Video", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
                GlassCircleIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Bagikan Prompt",
                    onClick = { showShareSheet = true }
                )
            }
        }

        // Reference Screen 2 Segmented Glass Tabs
        item {
            GlassSegmentedTabs(
                items = listOf(
                    "Semua Ide" to Icons.Rounded.AutoAwesome,
                    "Punyaku" to Icons.Rounded.Person,
                    "Tulis Baru" to Icons.Rounded.Edit
                ),
                selectedIndex = if (onlyMine) 1 else 0,
                onSelect = { idx ->
                    when (idx) {
                        0 -> { onlyMine = false; vm.loadPrompts(false) }
                        1 -> { onlyMine = true; vm.loadPrompts(true) }
                        else -> showShareSheet = true
                    }
                }
            )
        }

        // Frosted Search Pill
        item {
            GlassSearchPill(
                value = search,
                onValueChange = { search = it },
                placeholder = "Cari prompt, gaya, atau kategori..."
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Koleksi prompt", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
                Text("${filtered.size} ide", fontSize = 12.5.sp, color = p.onAtmosphereMuted)
            }
        }

        items(filtered, key = { it.optString("id") }) { item ->
            val id = item.optString("id")
            val title = item.optString("title")
            val promptText = item.optString("prompt_text")
            val isMine = item.optBoolean("is_mine", false)

            FrostedGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Lightbulb, contentDescription = null, tint = p.accentWarm, modifier = Modifier.size(18.dp))
                            }
                            Surface(color = p.statusPillBg, shape = RoundedCornerShape(999.dp)) {
                                Text(
                                    item.optString("category", "Umum"),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                        Surface(color = Color.White.copy(alpha = 0.85f), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                "${item.optString("format", "9:16")} • ${item.optString("style", "Kinetik")}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.pineDeep
                            )
                        }
                    }

                    Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = p.pineInk)
                    if (item.optString("description").isNotBlank()) {
                        Text(item.optString("description"), fontSize = 13.sp, color = p.pineMuted)
                    }

                    Surface(color = Color.White.copy(alpha = 0.65f), shape = RoundedCornerShape(16.dp)) {
                        Text(promptText, modifier = Modifier.padding(12.dp), fontSize = 12.5.sp, color = p.pineInk)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("oleh ${item.optString("author_name", "Kreator")}", fontSize = 11.5.sp, color = p.pineMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (isMine) {
                                TextButton(onClick = { vm.deletePrompt(id) }) {
                                    Text("Hapus", color = p.bahaya, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                TextButton(onClick = { vm.reportPrompt(id) }) {
                                    Text("Lapor", color = p.pineMuted, fontSize = 12.5.sp)
                                }
                            }
                            Button(
                                onClick = {
                                    vm.createProject(title, item.optString("format", "9:16"), 30, 15, true, promptText)
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = p.pineDeep, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Pakai", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showShareSheet) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var prompt by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Promo produk") }
        var format by remember { mutableStateOf("9:16") }
        var style by remember { mutableStateOf("Teks kinetik") }
        var agreed by remember { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = { showShareSheet = false },
            containerColor = p.permukaan,
            contentColor = p.pineInk,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Bagikan prompt", style = MaterialTheme.typography.headlineMedium, color = p.pineInk)
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul ide") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Apa hasilnya, untuk apa") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("Isi prompt lengkap") }, shape = RoundedCornerShape(16.dp), minLines = 3, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Promo produk", "JJ ikut ketukan", "Opener & motion graphic", "Film pendek dari kode").forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c }, shape = RoundedCornerShape(999.dp), label = { Text(c) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("9:16", "16:9", "1:1").forEach { f ->
                        FilterChip(selected = format == f, onClick = { format = f }, shape = RoundedCornerShape(999.dp), label = { Text(f) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = agreed, onCheckedChange = { agreed = it })
                    Text("Saya menyimpan prompt ini ke server pribadi CodeReel.", fontSize = 12.5.sp, color = p.pineMuted)
                }
                HypePrimaryButton(
                    text = "Simpan Prompt",
                    enabled = agreed && title.isNotBlank() && prompt.isNotBlank(),
                    large = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        showShareSheet = false
                        vm.sharePrompt(title, desc, prompt, category, format, style)
                    }
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
