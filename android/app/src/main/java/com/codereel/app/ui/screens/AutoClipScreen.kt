package com.codereel.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.*
import com.codereel.app.ui.theme.LocalHypePalette
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun AutoClipScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    var urlInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var transcriptInput by remember { mutableStateOf("") }
    var selectedSourceId by remember { mutableStateOf<String?>(null) }
    var transcriptSearch by remember { mutableStateOf("") }

    val activeSource = remember(state.clipSources, selectedSourceId) {
        state.clipSources.firstOrNull { it.optString("id") == selectedSourceId }
            ?: state.clipSources.firstOrNull()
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
                    contentDescription = "Kembali",
                    onClick = { vm.selectTab(MainTab.BERANDA) }
                )
                Text("Klip Otomatis", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
                GlassCircleIconButton(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = "AI Studio",
                    onClick = { vm.setAiDrawerOpen(true) }
                )
            }
        }

        // Tambah Sumber Frosted Card
        item {
            FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HypeTileIcon(Icons.Rounded.ContentCut, TileTint.KUNING, size = 40.dp)
                        Column {
                            Text("Tambah sumber video", fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = p.pineInk)
                            Text("YouTube / video -> momen viral -> klip 9:16", fontSize = 12.sp, color = p.pineMuted)
                        }
                    }
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Tempel link YouTube atau path lokal") },
                        placeholder = { Text("https://youtu.be/...") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Judul klip (opsional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = transcriptInput,
                        onValueChange = { transcriptInput = it },
                        label = { Text("Transkrip / catatan (opsional, 1 kalimat per baris)") },
                        minLines = 2,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    HypePrimaryButton(
                        text = "Analisis & Cari Momen Viral",
                        icon = Icons.Rounded.AutoFixHigh,
                        enabled = urlInput.isNotBlank() || transcriptInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            vm.addClipSource(urlInput.ifBlank { "local://sample-video.mp4" }, titleInput, transcriptInput)
                            urlInput = ""
                            titleInput = ""
                            transcriptInput = ""
                        }
                    )
                }
            }
        }

        if (activeSource != null) {
            val sid = activeSource.optString("id")
            val styleObj = runCatching { JSONObject(activeSource.optString("caption_style_json", "{}")) }.getOrDefault(JSONObject())
            val segments = runCatching { JSONArray(activeSource.optString("transcript_json", "[]")) }.getOrDefault(JSONArray())
            val proposals = runCatching { JSONArray(activeSource.optString("proposals_json", "[]")) }.getOrDefault(JSONArray())

            if (proposals.length() > 0) {
                item {
                    val bars = (0 until proposals.length()).map { i ->
                        val sc = proposals.getJSONObject(i).optInt("viral_score", 70)
                        "K${i + 1}" to (sc / 100f)
                    }
                    val bestIdx = bars.indices.maxByOrNull { bars[it].second } ?: 0
                    val topScore = proposals.getJSONObject(bestIdx).optInt("viral_score", 85)
                    GlassBarChartCard(
                        headlineValue = "$topScore/100",
                        headlineUnit = "skor viral tertinggi",
                        badgeLabel = "${proposals.length()} klip",
                        bars = bars,
                        activeIndex = bestIdx
                    )
                }
            }

            item {
                var wordByWord by remember(sid) { mutableStateOf(styleObj.optBoolean("word_by_word", true)) }
                var hideFillers by remember(sid) { mutableStateOf(styleObj.optBoolean("hide_fillers", true)) }
                var showPunct by remember(sid) { mutableStateOf(styleObj.optBoolean("show_punctuation", false)) }
                var hlKeywords by remember(sid) { mutableStateOf(styleObj.optBoolean("highlight_keywords", true)) }
                var hookTitle by remember(sid) { mutableStateOf(styleObj.optString("hook_title", "")) }
                var credit by remember(sid) { mutableStateOf(styleObj.optString("source_credit", "")) }

                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Sumber aktif: ${activeSource.optString("title")}", fontWeight = FontWeight.Bold, color = p.pineInk)
                        ToggleRow("Subtitle kata per kata", wordByWord) { wordByWord = it }
                        ToggleRow("Sembunyikan kata pengisi (eh, um, anu)", hideFillers) { hideFillers = it }
                        ToggleRow("Tampilkan tanda baca", showPunct) { showPunct = it }
                        ToggleRow("Warnai kata kunci", hlKeywords) { hlKeywords = it }

                        OutlinedTextField(
                            value = hookTitle,
                            onValueChange = { hookTitle = it },
                            label = { Text("Judul hook di awal") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = credit,
                            onValueChange = { credit = it },
                            label = { Text("Kredit sumber (mis. @namaakun)") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        HypeSecondaryButton(
                            text = "Simpan Gaya Subtitle",
                            icon = Icons.Rounded.Save,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val updated = JSONObject(styleObj.toString()).apply {
                                    put("word_by_word", wordByWord)
                                    put("hide_fillers", hideFillers)
                                    put("show_punctuation", showPunct)
                                    put("highlight_keywords", hlKeywords)
                                    put("hook_title", hookTitle)
                                    put("source_credit", credit)
                                }
                                vm.saveClipCaptionStyle(sid, updated)
                            }
                        )
                    }
                }
            }

            // Transcript Search & Preview
            item {
                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Transkrip (${segments.length()} segmen)", fontWeight = FontWeight.Bold, color = p.pineInk)
                        GlassSearchPill(
                            value = transcriptSearch,
                            onValueChange = { transcriptSearch = it },
                            placeholder = "Cari kata di transkrip..."
                        )
                        for (i in 0 until segments.length()) {
                            val seg = segments.getJSONObject(i)
                            val txt = seg.optString("text")
                            if (transcriptSearch.isBlank() || txt.contains(transcriptSearch, ignoreCase = true)) {
                                Text(
                                    "[${seg.optDouble("start_sec").toInt()}s] $txt",
                                    fontSize = 13.sp,
                                    color = p.pineMuted
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text("Momen Viral Diusulkan (${proposals.length()})", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
            }

            items((0 until proposals.length()).map { proposals.getJSONObject(it) }) { prop ->
                FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(prop.optString("title"), fontWeight = FontWeight.Bold, color = p.pineInk, modifier = Modifier.weight(1f))
                            Surface(color = p.statusPillBg, shape = RoundedCornerShape(999.dp)) {
                                Text(
                                    "Skor ${prop.optInt("viral_score")}/100",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                        Text(
                            "${prop.optDouble("start_sec").toInt()}s – ${prop.optDouble("end_sec").toInt()}s • ${prop.optString("reason")}",
                            fontSize = 12.5.sp,
                            color = p.pineMuted
                        )
                    }
                }
            }

            item {
                HypePrimaryButton(
                    text = "Buat Proyek Klip 9:16 ke Editor",
                    icon = Icons.Rounded.MovieCreation,
                    large = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { vm.generateClipsIntoProjects(sid) }
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalHypePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.5.sp, color = p.pineInk, modifier = Modifier.weight(1f))
        PineSwitch(checked = checked, onCheckedChange = onChange)
    }
}
