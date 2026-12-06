package com.codereel.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.*
import com.codereel.app.ui.theme.LocalHypePalette
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateScreen(state: AppUiState, vm: HypeFrameViewModel) {
    val p = LocalHypePalette.current
    var query by remember { mutableStateOf("") }
    var selectedCatIdx by remember { mutableIntStateOf(0) }
    var selectedTemplate by remember { mutableStateOf<JSONObject?>(null) }
    var showLessons by remember { mutableStateOf(false) }

    val categories = listOf(
        Triple("semua", "Semua", Icons.Rounded.AutoAwesome),
        Triple("skill", "Skill Pack", Icons.Rounded.Bolt),
        Triple("motion", "Motion", Icons.Rounded.Animation),
        Triple("studio", "Studio", Icons.Rounded.MovieFilter),
        Triple("presenter", "Presenter", Icons.Rounded.RecordVoiceOver),
        Triple("promo", "Promo", Icons.Rounded.LocalFireDepartment),
        Triple("demo", "Demo", Icons.Rounded.PlayCircle),
        Triple("merek", "Merek", Icons.Rounded.WorkspacePremium)
    )

    val barData = listOf(
        "Skl" to 0.96f,
        "Mot" to 0.88f,
        "Stu" to 0.68f,
        "Pre" to 0.56f,
        "Pro" to 0.80f,
        "Dem" to 0.62f
    )
    val activeBarIdx = if (selectedCatIdx == 0) 0 else (selectedCatIdx - 1).coerceIn(0, barData.lastIndex)

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Reference Screen 2 Top Bar: Frosted Back Circle + Centered Title + Frosted Action Circle
        item(span = { GridItemSpan(2) }) {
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
                Text(
                    "Template",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.onAtmosphere
                )
                GlassCircleIconButton(
                    icon = Icons.Rounded.School,
                    contentDescription = "Belajar Prompt",
                    onClick = { showLessons = true }
                )
            }
        }

        // Reference Screen 2 Outer Frosted Showcase Container (Segmented Pills + Pill Bar Chart)
        item(span = { GridItemSpan(2) }) {
            FrostedGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(30.dp),
                translucent = true
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassSegmentedTabs(
                        items = categories.map { it.second to it.third },
                        selectedIndex = selectedCatIdx,
                        onSelect = { idx ->
                            selectedCatIdx = idx
                            val catId = categories[idx].first
                            vm.searchTemplates(query, if (catId == "semua") null else catId)
                        }
                    )

                    GlassBarChartCard(
                        headlineValue = "${state.templates.size}",
                        headlineUnit = "dari ${state.templatesTotal} template",
                        badgeLabel = categories[selectedCatIdx].second,
                        bars = barData,
                        activeIndex = activeBarIdx,
                        onSelectBar = { barIdx ->
                            val newCat = barIdx + 1
                            selectedCatIdx = newCat
                            vm.searchTemplates(query, categories[newCat].first)
                        }
                    )
                }
            }
        }

        // Frosted Search Pill
        item(span = { GridItemSpan(2) }) {
            GlassSearchPill(
                value = query,
                onValueChange = {
                    query = it
                    val catId = categories[selectedCatIdx].first
                    vm.searchTemplates(it, if (catId == "semua") null else catId)
                },
                placeholder = "Cari template (kinetik, presenter, promo)..."
            )
        }

        // Section Header (matching "Recent workout" / "See all")
        item(span = { GridItemSpan(2) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Koleksi siap remix", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
                Text("${state.templates.size} item", fontSize = 12.5.sp, color = p.onAtmosphereMuted)
            }
        }

        // Reference Screen 2 Frosted Bento Cards ("Heart rate", "Calories", "Durations")
        items(state.templates, key = { it.optString("id") }) { tpl ->
            val bgHex = tpl.optString("warna", "#1A3C3A").ifBlank { "#1A3C3A" }
            val accHex = tpl.optString("aksen", "#F39237").ifBlank { "#F39237" }
            val waveCol = runCatching { Color(android.graphics.Color.parseColor(bgHex)) }.getOrDefault(p.pineDeep)
            val accCol = runCatching { Color(android.graphics.Color.parseColor(accHex)) }.getOrDefault(p.accentWarm)
            val title = tpl.optString("nama").ifBlank { tpl.optString("judul", tpl.optString("id")) }
            val kind = tpl.optString("jenis", "motion")
            val secs = tpl.optDouble("detik", 6.0).toInt()

            FrostedGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                onClick = { selectedTemplate = tpl }
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                when (kind.lowercase()) {
                                    "promo" -> Icons.Rounded.LocalFireDepartment
                                    "presenter" -> Icons.Rounded.RecordVoiceOver
                                    "studio" -> Icons.Rounded.MovieFilter
                                    else -> Icons.Rounded.PlayArrow
                                },
                                contentDescription = null,
                                tint = accCol,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Surface(
                            color = p.statusPillBg,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                "${secs} dtk",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Smooth organic motion curve preview (echoing the Heart Rate wave in Reference Screen 2)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.verticalGradient(listOf(waveCol.copy(alpha = 0.22f), waveCol.copy(alpha = 0.06f))))
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val wave = Path().apply {
                                moveTo(0f, size.height * 0.78f)
                                cubicTo(
                                    size.width * 0.25f, size.height * 0.20f,
                                    size.width * 0.55f, size.height * 0.85f,
                                    size.width * 0.80f, size.height * 0.30f
                                )
                                lineTo(size.width, size.height * 0.48f)
                            }
                            drawPath(wave, color = p.pineDeep.copy(alpha = 0.72f), style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
                            drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(size.width * 0.52f, size.height * 0.54f))
                            drawCircle(accCol, radius = 3.dp.toPx(), center = Offset(size.width * 0.52f, size.height * 0.54f))
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = p.pineInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            kind.replaceFirstChar { it.uppercase() } + " • " + tpl.optString("ringkas", "Siap remix"),
                            fontSize = 11.5.sp,
                            color = p.pineMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    selectedTemplate?.let { tpl ->
        val id = tpl.optString("id")
        val defaultTitle = tpl.optString("nama").ifBlank { tpl.optString("judul", id) }
        val bgHex = tpl.optString("warna", "#0C2221").ifBlank { "#0C2221" }
        val defaultAcc = tpl.optString("aksen", "#F39237").ifBlank { "#F39237" }
        var customTitle by remember(id) { mutableStateOf(defaultTitle) }
        var customAccent by remember(id) { mutableStateOf(defaultAcc) }
        var aspect by remember(id) { mutableStateOf("9:16") }

        ModalBottomSheet(
            onDismissRequest = { selectedTemplate = null },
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Pratinjau & Remix Template", style = MaterialTheme.typography.titleLarge, color = p.pineInk)
                HypeTemplateRunnerWebView(
                    templateId = id,
                    titleText = customTitle,
                    bgHex = bgHex,
                    accentHex = customAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(20.dp))
                )
                Text(tpl.optString("ringkas", ""), fontSize = 13.sp, color = p.pineMuted)

                OutlinedTextField(
                    value = customTitle,
                    onValueChange = { customTitle = it },
                    label = { Text("Judul teks utama") },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Warna aksen", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.pineMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("#F39237", "#092726", "#2F8885", "#1F7A63", "#D64545").forEach { hex ->
                        FilterChip(
                            selected = customAccent.equals(hex, ignoreCase = true),
                            onClick = { customAccent = hex },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(hex, fontSize = 11.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("9:16", "16:9", "1:1", "4:5").forEach { r ->
                        FilterChip(selected = aspect == r, onClick = { aspect = r }, shape = RoundedCornerShape(999.dp), label = { Text(r) })
                    }
                }
                HypePrimaryButton(
                    text = "Pakai Template ke Editor",
                    icon = Icons.Rounded.AutoFixHigh,
                    large = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val params = JSONObject().apply {
                            put("judul", customTitle)
                            put("warna_utama", customAccent)
                        }
                        selectedTemplate = null
                        vm.useTemplate(id, params, aspect)
                    }
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showLessons) {
        AlertDialog(
            onDismissRequest = { showLessons = false },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(28.dp),
            title = { Text("Belajar Prompt Video", fontWeight = FontWeight.Bold, color = p.pineInk) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    state.promptLessons.forEach { lesson ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color.White.copy(alpha = 0.72f)
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(lesson.optString("number"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.accentWarm)
                                Text(lesson.optString("title"), fontWeight = FontWeight.Bold, color = p.pineInk)
                                Text(lesson.optString("summary"), fontSize = 12.5.sp, color = p.pineMuted)
                                TextButton(onClick = {
                                    showLessons = false
                                    vm.createProject(
                                        lesson.optString("title"),
                                        "9:16",
                                        30,
                                        15,
                                        true,
                                        lesson.optString("example_prompt")
                                    )
                                }) {
                                    Text("Coba contoh ini di Asisten AI ->", color = p.pineDeep, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                HypePrimaryButton("Tutup") { showLessons = false }
            }
        )
    }
}
