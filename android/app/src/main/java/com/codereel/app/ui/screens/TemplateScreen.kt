package com.codereel.app.ui.screens

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.*
import com.codereel.app.ui.theme.LocalHypePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val SampulThumbnailCache = LruCache<String, ImageBitmap>(100)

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

        // Frosted Bento Cards with Unique Visual Style Thumbnails per Template
        items(state.templates, key = { it.optString("id") }) { tpl ->
            val id = tpl.optString("id")
            val bgHex = tpl.optString("warna", "#1A3C3A").ifBlank { "#1A3C3A" }
            val accHex = tpl.optString("aksen", "").ifBlank {
                when {
                    id.startsWith("pc_") -> "#D95D39"
                    id.startsWith("kz_") -> "#38BDF8"
                    id.startsWith("dk_") -> "#FFFFFF"
                    id.startsWith("gr_") -> "#10B981"
                    id.startsWith("mr_") -> "#EF4444"
                    id.startsWith("st_") -> "#FACC15"
                    else -> "#F39237"
                }
            }
            val bgCol = runCatching { Color(android.graphics.Color.parseColor(bgHex)) }.getOrDefault(p.pineDeep)
            val accCol = runCatching { Color(android.graphics.Color.parseColor(accHex)) }.getOrDefault(p.accentWarm)
            val title = tpl.optString("nama").ifBlank { tpl.optString("judul", id) }
            val demoHeadline = tpl.optString("judul").ifBlank { title }
            val kind = tpl.optString("jenis", "motion")
            val secs = tpl.optDouble("detik", 6.0).toInt()
            val gayaArr = tpl.optJSONArray("gaya")
            val styles = (0 until (gayaArr?.length() ?: 0)).map { gayaArr!!.optString(it).lowercase() }

            FrostedGlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                onClick = { selectedTemplate = tpl }
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    // Unique Rich Visual Poster Preview for each of the 307 templates
                    TemplateVisualThumbnail(
                        templateId = id,
                        kind = kind,
                        styles = styles,
                        headline = demoHeadline,
                        bgCol = bgCol,
                        accCol = accCol,
                        secs = secs
                    )

                    Column(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = p.pineInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            kind.replaceFirstChar { it.uppercase() } + " • " + tpl.optString("ringkas", "Siap remix"),
                            fontSize = 11.sp,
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
        val defaultTitle = tpl.optString("judul").ifBlank { tpl.optString("nama", id) }
        val bgHex = tpl.optString("warna", "#0C2221").ifBlank { "#0C2221" }
        val defaultAcc = tpl.optString("aksen", "#F39237").ifBlank { "#F39237" }
        var customTitle by remember(id) { mutableStateOf(defaultTitle) }
        var customAccent by remember(id) { mutableStateOf(defaultAcc) }
        var aspect by remember(id) { mutableStateOf("9:16") }
        var isPreviewPlaying by remember(id) { mutableStateOf(true) }
        var replaySeed by remember(id) { mutableIntStateOf(0) }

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pratinjau Live & Remix", style = MaterialTheme.typography.titleLarge, color = p.pineInk)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(onClick = { isPreviewPlaying = !isPreviewPlaying }) {
                            Icon(
                                if (isPreviewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = p.pineDeep,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(if (isPreviewPlaying) "Jeda" else "Putar", color = p.pineDeep, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        TextButton(onClick = { isPreviewPlaying = true; replaySeed++ }) {
                            Icon(Icons.Rounded.Replay, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Ulangi", color = p.pineDeep, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .border(1.5.dp, Color.White.copy(alpha = 0.75f), RoundedCornerShape(22.dp))
                ) {
                    HypeTemplateRunnerWebView(
                        templateId = id,
                        titleText = customTitle,
                        bgHex = bgHex,
                        accentHex = customAccent,
                        isPlaying = isPreviewPlaying,
                        replaySeed = replaySeed,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color.Black.copy(alpha = 0.58f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Text(
                            "${if (isPreviewPlaying) "● LIVE" else "⏸ JEDA"} • ${tpl.optDouble("detik", 6.0).toInt()} dtk",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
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

/**
 * High-speed native Compose visual thumbnail renderer giving every single one of the 307 templates
 * a distinctive, style-faithful visual preview frame using its real palette, accent, category & headline.
 */
@Composable
private fun TemplateVisualThumbnail(
    templateId: String,
    kind: String,
    styles: List<String>,
    headline: String,
    bgCol: Color,
    accCol: Color,
    secs: Int
) {
    val ctx = LocalContext.current
    // Load authentic bundled .webp cover screenshot from `assets/template/sampul/<id>.webp` (all 287 bundled templates!)
    val realCover by produceState<ImageBitmap?>(initialValue = SampulThumbnailCache.get(templateId), key1 = templateId) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.assets.open("template/sampul/$templateId.webp").use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                }.getOrNull()
            }
            if (loaded != null) {
                SampulThumbnailCache.put(templateId, loaded)
                value = loaded
            }
        }
    }

    val isLightBg = (bgCol.red * 0.299f + bgCol.green * 0.587f + bgCol.blue * 0.114f) > 0.65f
    val fgCol = if (isLightBg) Color(0xFF0E1D1C) else Color.White
    val seed = kotlin.math.abs(templateId.hashCode())

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        bgCol,
                        if (isLightBg) bgCol.copy(alpha = 0.88f) else Color(
                            (bgCol.red * 0.72f).coerceIn(0f, 1f),
                            (bgCol.green * 0.72f).coerceIn(0f, 1f),
                            (bgCol.blue * 0.78f).coerceIn(0f, 1f),
                            1f
                        )
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
    ) {
        if (realCover != null) {
            Image(
                bitmap = realCover!!,
                contentDescription = headline,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f

            when {
                templateId.startsWith("pc_") -> {
                    // Papercraft pop-up layered folded cardstock with warm cast shadow
                    drawOval(Color.Black.copy(alpha = 0.16f), Offset(cx - w * 0.30f, h * 0.72f), androidx.compose.ui.geometry.Size(w * 0.60f, h * 0.16f))
                    drawRoundRect(Color(0xFFFAF6EE), Offset(cx - w * 0.28f, h * 0.22f), androidx.compose.ui.geometry.Size(w * 0.56f, h * 0.54f), androidx.compose.ui.geometry.CornerRadius(10f, 10f))
                    drawRoundRect(accCol, Offset(cx - w * 0.20f, h * 0.30f), androidx.compose.ui.geometry.Size(w * 0.40f, h * 0.14f), androidx.compose.ui.geometry.CornerRadius(6f, 6f))
                    drawLine(Color(0xFF2B2218).copy(alpha = 0.25f), Offset(cx, h * 0.22f), Offset(cx, h * 0.76f), strokeWidth = 1.6f)
                }
                templateId.startsWith("kz_") -> {
                    // Kurzgesagt glowing flat-vector planet with crescent shadow & stars
                    for (i in 0..8) {
                        drawCircle(Color.White.copy(alpha = 0.55f), 2f, Offset(((i * 37 + seed) % 90 + 5) / 100f * w, ((i * 29 + seed) % 80 + 10) / 100f * h))
                    }
                    drawCircle(accCol.copy(alpha = 0.26f), h * 0.36f, Offset(cx, cy))
                    drawCircle(accCol, h * 0.25f, Offset(cx, cy))
                    drawCircle(bgCol.copy(alpha = 0.55f), h * 0.23f, Offset(cx + h * 0.08f, cy - h * 0.03f))
                    drawOval(Color.White.copy(alpha = 0.55f), Offset(cx - h * 0.42f, cy - h * 0.07f), androidx.compose.ui.geometry.Size(h * 0.84f, h * 0.14f), style = Stroke(2.2f))
                }
                templateId.startsWith("dk_") -> {
                    // Dan Koe minimal monochrome hairline branching tree & glowing dot
                    drawLine(fgCol.copy(alpha = 0.8f), Offset(cx, h * 0.86f), Offset(cx, cy), strokeWidth = 2f)
                    drawLine(fgCol.copy(alpha = 0.7f), Offset(cx, cy), Offset(cx - w * 0.20f, h * 0.26f), strokeWidth = 1.6f)
                    drawLine(fgCol.copy(alpha = 0.7f), Offset(cx, cy), Offset(cx + w * 0.20f, h * 0.26f), strokeWidth = 1.6f)
                    drawCircle(fgCol.copy(alpha = 0.25f), 11f, Offset(cx, cy))
                    drawCircle(fgCol, 5f, Offset(cx, cy))
                    drawCircle(fgCol, 3.5f, Offset(cx - w * 0.20f, h * 0.26f))
                    drawCircle(fgCol, 3.5f, Offset(cx + w * 0.20f, h * 0.26f))
                }
                templateId.startsWith("gr_") -> {
                    // Growth chart exponential rising line + highlighted tip
                    val pth = Path().apply {
                        moveTo(w * 0.10f, h * 0.78f)
                        cubicTo(w * 0.38f, h * 0.74f, w * 0.62f, h * 0.52f, w * 0.86f, h * 0.22f)
                    }
                    drawPath(pth, accCol, style = Stroke(3.2f, cap = StrokeCap.Round))
                    drawCircle(accCol.copy(alpha = 0.28f), 11f, Offset(w * 0.86f, h * 0.22f))
                    drawCircle(accCol, 5f, Offset(w * 0.86f, h * 0.22f))
                }
                templateId.startsWith("mr_") -> {
                    // 3D Map route blocks + colored path + destination pin
                    for (gx in 0..4) for (gy in 0..2) {
                        drawRoundRect(fgCol.copy(alpha = 0.12f), Offset(w * (0.08f + gx * 0.18f), h * (0.14f + gy * 0.26f)), androidx.compose.ui.geometry.Size(w * 0.13f, h * 0.18f), androidx.compose.ui.geometry.CornerRadius(4f, 4f))
                    }
                    val route = Path().apply {
                        moveTo(w * 0.16f, h * 0.78f)
                        lineTo(w * 0.50f, h * 0.78f)
                        lineTo(w * 0.50f, h * 0.34f)
                        lineTo(w * 0.80f, h * 0.34f)
                    }
                    drawPath(route, accCol, style = Stroke(4f, cap = StrokeCap.Round))
                    drawCircle(accCol, 7f, Offset(w * 0.80f, h * 0.30f))
                }
                templateId.startsWith("bd_") -> {
                    // 3D Exploded device stack layers
                    for (i in 0..3) {
                        val ly = h * (0.24f + i * 0.16f)
                        val layerPath = Path().apply {
                            moveTo(cx, ly - 9f); lineTo(cx + w * 0.26f, ly)
                            lineTo(cx, ly + 9f); lineTo(cx - w * 0.26f, ly); close()
                        }
                        drawPath(layerPath, if (i == 0) accCol.copy(alpha = 0.45f) else fgCol.copy(alpha = 0.18f))
                        drawPath(layerPath, accCol, style = Stroke(1.4f))
                    }
                }
                templateId.startsWith("st_") || templateId.startsWith("sf_") -> {
                    // Cartoon Toon / Stick-Figure character silhouette
                    drawCircle(Color.White, h * 0.24f, Offset(cx, cy))
                    drawCircle(Color(0xFF0F172A), h * 0.24f, Offset(cx, cy), style = Stroke(3.2f))
                    if (templateId.startsWith("st_")) {
                        drawArc(accCol, 180f, 180f, true, Offset(cx - h * 0.24f, cy - h * 0.28f), androidx.compose.ui.geometry.Size(h * 0.48f, h * 0.30f))
                    }
                    drawCircle(Color(0xFF0F172A), 3.2f, Offset(cx - 8f, cy))
                    drawCircle(Color(0xFF0F172A), 3.2f, Offset(cx + 8f, cy))
                }
                templateId.startsWith("zf_") -> {
                    // Zack 3D slow-mo red force shockwaves
                    for (i in 1..3) {
                        drawCircle(Color(0xFFEF4444).copy(alpha = 0.9f - i * 0.22f), h * (0.14f + i * 0.11f), Offset(cx, cy), style = Stroke(2.6f))
                    }
                    drawCircle(Color.White, h * 0.11f, Offset(cx, cy))
                }
                templateId.startsWith("mc_") || templateId.startsWith("lp_") -> {
                    // Voxel / Low-Poly blocks
                    val vCols = listOf(Color(0xFF4ADE80), Color(0xFF22C55E), accCol, Color(0xFF38BDF8))
                    for (i in 0..3) {
                        val bx = w * (0.16f + i * 0.18f)
                        val by = h * (0.42f + (i % 2) * 0.12f)
                        drawRect(vCols[i], Offset(bx, by), androidx.compose.ui.geometry.Size(w * 0.14f, w * 0.14f))
                        drawRect(Color.Black.copy(alpha = 0.45f), Offset(bx, by), androidx.compose.ui.geometry.Size(w * 0.14f, w * 0.14f), style = Stroke(1.6f))
                    }
                }
                templateId.startsWith("mn_") -> {
                    // Manim coordinate grid + math curve
                    drawLine(fgCol.copy(alpha = 0.22f), Offset(w * 0.10f, cy), Offset(w * 0.90f, cy), strokeWidth = 1.4f)
                    drawLine(fgCol.copy(alpha = 0.22f), Offset(cx, h * 0.14f), Offset(cx, h * 0.86f), strokeWidth = 1.4f)
                    val sinPath = Path().apply {
                        for (i in 0..24) {
                            val f = i / 24f
                            val x = w * (0.10f + f * 0.80f)
                            val y = cy - kotlin.math.sin(f * Math.PI * 2.0).toFloat() * h * 0.26f
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                    }
                    drawPath(sinPath, accCol, style = Stroke(3f, cap = StrokeCap.Round))
                }
                templateId.startsWith("rs_") -> {
                    // Risograph dual-ink overlapping shapes
                    drawCircle(accCol.copy(alpha = 0.82f), h * 0.28f, Offset(cx - w * 0.10f, cy))
                    drawRect(Color(0xFF1D4ED8).copy(alpha = 0.65f), Offset(cx - w * 0.04f, cy - h * 0.24f), androidx.compose.ui.geometry.Size(w * 0.30f, h * 0.48f))
                }
                templateId.startsWith("rea_") -> {
                    // Bedah Video VIDEO.md multi-track breakdown bars
                    for (r in 0..2) {
                        val y = h * (0.24f + r * 0.22f)
                        drawRoundRect(fgCol.copy(alpha = 0.14f), Offset(w * 0.10f, y), androidx.compose.ui.geometry.Size(w * 0.80f, h * 0.13f), androidx.compose.ui.geometry.CornerRadius(6f, 6f))
                        drawRoundRect(if (r == 0) accCol else fgCol.copy(alpha = 0.55f), Offset(w * (0.12f + r * 0.14f), y), androidx.compose.ui.geometry.Size(w * (0.44f - r * 0.06f), h * 0.13f), androidx.compose.ui.geometry.CornerRadius(6f, 6f))
                    }
                }
                templateId.startsWith("sc_") || styles.contains("aplikasi") -> {
                    // Shotcraft / App Showcase Bento & Phone Mockup Cards
                    drawRoundRect(fgCol.copy(alpha = 0.12f), Offset(w * 0.08f, h * 0.16f), androidx.compose.ui.geometry.Size(w * 0.50f, h * 0.68f), androidx.compose.ui.geometry.CornerRadius(10f, 10f))
                    drawRoundRect(accCol.copy(alpha = 0.90f), Offset(w * 0.62f, h * 0.16f), androidx.compose.ui.geometry.Size(w * 0.30f, h * 0.31f), androidx.compose.ui.geometry.CornerRadius(8f, 8f))
                    drawRoundRect(fgCol.copy(alpha = 0.20f), Offset(w * 0.62f, h * 0.53f), androidx.compose.ui.geometry.Size(w * 0.30f, h * 0.31f), androidx.compose.ui.geometry.CornerRadius(8f, 8f))
                }
                styles.contains("3d") || kind == "studio" -> {
                    // 3D Stage / Glowing Orb / Perspective Grid
                    for (i in 1..3) {
                        drawRoundRect(
                            accCol.copy(alpha = 0.18f + i * 0.12f),
                            Offset(cx - w * (0.38f - i * 0.08f), cy - h * (0.36f - i * 0.08f)),
                            androidx.compose.ui.geometry.Size(w * (0.76f - i * 0.16f), h * (0.72f - i * 0.16f)),
                            androidx.compose.ui.geometry.CornerRadius(10f, 10f),
                            style = Stroke(1.6f)
                        )
                    }
                    drawCircle(accCol.copy(alpha = 0.30f), h * 0.26f, Offset(cx, cy))
                    drawCircle(accCol, h * 0.11f, Offset(cx, cy))
                }
                kind == "presenter" -> {
                    // Split Presenter Portrait + Kinetic Bullet Lines
                    drawCircle(accCol.copy(alpha = 0.30f), h * 0.26f, Offset(w * 0.28f, cy))
                    drawCircle(fgCol.copy(alpha = 0.85f), h * 0.12f, Offset(w * 0.28f, cy - h * 0.06f))
                    for (i in 0..2) {
                        drawRoundRect(if (i == 0) accCol else fgCol.copy(alpha = 0.45f), Offset(w * 0.54f, h * (0.28f + i * 0.18f)), androidx.compose.ui.geometry.Size(w * (0.34f - i * 0.05f), h * 0.09f), androidx.compose.ui.geometry.CornerRadius(4f, 4f))
                    }
                }
                else -> {
                    // Distinct geometric composition per template hash + real accent palette
                    when (seed % 3) {
                        0 -> {
                            drawCircle(accCol.copy(alpha = 0.26f), h * 0.42f, Offset(w * 0.82f, h * 0.22f))
                            drawRoundRect(accCol, Offset(w * 0.10f, h * 0.66f), androidx.compose.ui.geometry.Size(w * 0.36f, h * 0.08f), androidx.compose.ui.geometry.CornerRadius(4f, 4f))
                        }
                        1 -> {
                            for (i in 0..3) {
                                drawLine(accCol.copy(alpha = 0.35f + i * 0.15f), Offset(0f, h * (0.22f + i * 0.18f)), Offset(w, h * (0.14f + i * 0.20f)), strokeWidth = 2.2f)
                            }
                        }
                        else -> {
                            drawRoundRect(accCol.copy(alpha = 0.24f), Offset(w * 0.10f, h * 0.18f), androidx.compose.ui.geometry.Size(w * 0.80f, h * 0.64f), androidx.compose.ui.geometry.CornerRadius(12f, 12f), style = Stroke(2f))
                            drawCircle(accCol, 8f, Offset(w * 0.20f, h * 0.30f))
                        }
                    }
                }
            }
        }
        }

        // Crisp kinetic headline preview inside poster (only for custom Skill Pack cards without real .webp cover)
        if (realCover == null && !templateId.startsWith("kz_") && !templateId.startsWith("bd_") && !templateId.startsWith("st_") && !templateId.startsWith("sf_")) {
            Text(
                text = headline.take(18),
                color = fgCol.copy(alpha = 0.92f),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 8.dp, end = 44.dp, bottom = 7.dp)
            )
        }

        // Top-right duration badge
        Surface(
            color = Color.Black.copy(alpha = 0.56f),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
        ) {
            Text(
                "${secs} dtk",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }

        // Bottom-right Play Preview medallion
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "Pratinjau", tint = Color(0xFF092726), modifier = Modifier.size(16.dp))
        }
    }
}
