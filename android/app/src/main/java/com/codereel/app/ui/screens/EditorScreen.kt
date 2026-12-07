package com.codereel.app.ui.screens

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.ui.components.*
import com.codereel.app.ui.theme.LocalHypePalette
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    state: AppUiState,
    vm: HypeFrameViewModel
) {
    val p = LocalHypePalette.current
    val ctx = LocalContext.current
    val proj = state.activeProjectJson ?: return

    val projName = proj.optString("name", "Proyek")
    val width = proj.optInt("width", 1080)
    val height = proj.optInt("height", 1920)
    val fps = proj.optInt("fps", 30).coerceAtLeast(1)
    val totalFrames = proj.optInt("duration_frames", 300).coerceAtLeast(1)
    val bgHex = proj.optString("background", "#0C2221")
    val layersArr = proj.optJSONArray("layers") ?: JSONArray()
    val layers = remember(proj) { (0 until layersArr.length()).map { layersArr.getJSONObject(it) } }
    val selectedLayer = layers.firstOrNull { it.optString("id") == state.selectedLayerId }
    val motionLayer = layers.firstOrNull { it.optString("kind") == "motion" && it.optString("template_id").isNotBlank() }

    var showAddTextDialog by remember { mutableStateOf(false) }
    var showAddStockSheet by remember { mutableStateOf(false) }
    var showAudioStudioSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }
    var useHybridMotionPreview by remember(motionLayer) { mutableStateOf(motionLayer != null) }
    var magnetSnap by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Floating Frosted Editor Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GlassCircleIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Kembali",
                size = 40.dp,
                onClick = { vm.closeEditor() }
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(projName, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = p.onAtmosphere, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${width}×${height} • ${fps}fps • ${layers.size} lapisan", fontSize = 11.sp, color = p.onAtmosphereMuted)
            }
            GlassCircleIconButton(
                icon = Icons.AutoMirrored.Rounded.Undo,
                contentDescription = "Undo",
                size = 36.dp,
                iconTint = if (state.canUndo) p.onAtmosphere else p.onAtmosphereMuted.copy(alpha = 0.4f),
                onClick = { if (state.canUndo) vm.mutateTimeline("undo") }
            )
            GlassCircleIconButton(
                icon = Icons.AutoMirrored.Rounded.Redo,
                contentDescription = "Redo",
                size = 36.dp,
                iconTint = if (state.canRedo) p.onAtmosphere else p.onAtmosphereMuted.copy(alpha = 0.4f),
                onClick = { if (state.canRedo) vm.mutateTimeline("redo") }
            )
            GlassCircleIconButton(
                icon = Icons.Rounded.BookmarkBorder,
                contentDescription = "Penanda",
                size = 36.dp,
                onClick = { showNotesSheet = true }
            )
            Button(
                onClick = { showExportSheet = true },
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.pineDeep, contentColor = Color.White),
                modifier = Modifier.height(38.dp)
            ) {
                Text("Ekspor", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }

        // Live Stage Preview (Native Canvas + Optional Hybrid GSAP Template Runner)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val aspectRatio = (width.toFloat() / height.toFloat()).coerceIn(0.45f, 1.9f)
            val bgColor = runCatching { Color(android.graphics.Color.parseColor(bgHex)) }.getOrDefault(p.panggung)

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(24.dp))
                    .background(bgColor)
                    .border(1.5.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
            ) {
                if (useHybridMotionPreview && motionLayer != null) {
                    HypeTemplateRunnerWebView(
                        templateId = motionLayer.optString("template_id"),
                        titleText = motionLayer.optString("text", motionLayer.optString("name", projName)),
                        bgHex = bgHex,
                        accentHex = motionLayer.optString("fill_color", "#F39237").ifBlank { "#F39237" },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    StageNativePreview(
                        layers = layers,
                        currentFrame = state.currentFrame,
                        totalFrames = totalFrames,
                        selectedLayerId = state.selectedLayerId
                    )
                }

                if (motionLayer != null) {
                    Surface(
                        onClick = { useHybridMotionPreview = !useHybridMotionPreview },
                        color = p.pineDeep.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                    ) {
                        Text(
                            if (useHybridMotionPreview) "GSAP Runner" else "Native Canvas",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Frosted Transport + Scrubber Card
        FrostedGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledIconButton(
                            onClick = { vm.togglePlayback() },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = p.pineDeep, contentColor = Color.White),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Putar")
                        }
                        Text(
                            "${"%.2f".format(state.currentFrame.toFloat() / fps)}s / ${"%.2f".format(totalFrames.toFloat() / fps)}s",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.pineInk
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassCircleIconButton(
                            icon = Icons.Rounded.GridOn,
                            contentDescription = "Magnet",
                            size = 36.dp,
                            solidWhite = magnetSnap,
                            iconTint = if (magnetSnap) p.pineDeep else p.pineMuted,
                            onClick = { magnetSnap = !magnetSnap }
                        )
                        GlassCircleIconButton(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = "Asisten AI",
                            size = 36.dp,
                            solidWhite = true,
                            iconTint = p.accentWarm,
                            onClick = { vm.setAiDrawerOpen(true) }
                        )
                    }
                }

                Slider(
                    value = state.currentFrame.toFloat(),
                    onValueChange = { vm.seekFrame(it.toInt()) },
                    valueRange = 0f..(totalFrames - 1).coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = p.pineDeep,
                        activeTrackColor = p.pineDeep,
                        inactiveTrackColor = p.pineDeep.copy(alpha = 0.2f)
                    )
                )
            }
        }

        // Frosted Multi-Track Timeline Strip
        FrostedGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp),
            shape = RoundedCornerShape(24.dp),
            translucent = true
        ) {
            if (layers.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Timeline kosong — tambah Teks, Bentuk, atau Media di bawah", fontSize = 12.5.sp, color = p.onAtmosphereMuted)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(layers, key = { it.optString("id") }) { layer ->
                        val lid = layer.optString("id")
                        val isSel = lid == state.selectedLayerId
                        val kind = layer.optString("kind")
                        val from = layer.optInt("from_frame", 0)
                        val dur = layer.optInt("duration_frames", 1)
                        val trackColor = when (kind) {
                            "audio" -> p.hijau
                            "text" -> p.accentWarm
                            "motion" -> p.pineDeep
                            "shape" -> p.klip
                            else -> Color(0xFFEA733D)
                        }

                        Surface(
                            onClick = { vm.selectLayer(if (isSel) null else lid) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSel) Color.White else Color.White.copy(alpha = 0.78f),
                            border = BorderStroke(if (isSel) 2.dp else 1.dp, if (isSel) p.pineDeep else Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(Modifier.size(8.dp, 26.dp).clip(CircleShape).background(trackColor))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(layer.optString("name", kind), fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = p.pineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "$kind • f$from..f${from + dur} (${"%.1f".format(dur.toFloat() / fps)}s)",
                                        fontSize = 10.5.sp,
                                        color = p.pineMuted
                                    )
                                }
                                Text("z${layer.optInt("z_index", 1)}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.pineMuted)
                            }
                        }
                    }
                }
            }
        }

        // Floating Deep-Pine Bottom Editor Action Capsule
        Surface(
            color = p.navCapsuleBg,
            shape = RoundedCornerShape(30.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedLayer != null) {
                    val lid = selectedLayer.optString("id")
                    EditorToolChip("Belah", Icons.Rounded.ContentCut) {
                        vm.mutateTimeline("split_clip", JSONObject().apply {
                            put("layer_id", lid)
                            put("at_frame", state.currentFrame)
                        })
                    }
                    EditorToolChip("Duplikat", Icons.Rounded.ContentCopy) {
                        vm.mutateTimeline("duplicate_layer", JSONObject().apply { put("layer_id", lid) })
                    }
                    EditorToolChip("Geser ke sini", Icons.Rounded.Start) {
                        vm.mutateTimeline("move_layer", JSONObject().apply {
                            put("layer_id", lid)
                            put("from_frame", state.currentFrame)
                        })
                    }
                    EditorToolChip("1.5x", Icons.Rounded.Speed) {
                        vm.mutateTimeline("set_speed", JSONObject().apply {
                            put("layer_id", lid)
                            put("speed", 1.5)
                        })
                    }
                    EditorToolChip("Keyframe", Icons.Rounded.Diamond) {
                        vm.mutateTimeline("set_keyframe", JSONObject().apply {
                            put("layer_id", lid)
                            put("frame", state.currentFrame)
                            put("property", "opacity")
                            put("value", 1.0)
                        })
                    }
                    EditorToolChip("Hapus", Icons.Rounded.DeleteOutline, danger = true) {
                        vm.mutateTimeline("delete_layer", JSONObject().apply { put("layer_id", lid) })
                        vm.selectLayer(null)
                    }
                } else {
                    EditorToolChip("+ Teks", Icons.Rounded.TextFields) { showAddTextDialog = true }
                    EditorToolChip("+ Audio AI", Icons.Rounded.GraphicEq) { showAudioStudioSheet = true }
                    EditorToolChip("+ Bentuk", Icons.Rounded.Category) {
                        vm.mutateTimeline("add_shape", JSONObject().apply {
                            put("shape", "rect")
                            put("color", "#F39237")
                            put("from_frame", state.currentFrame)
                            put("duration_frames", fps * 3)
                        })
                    }
                    EditorToolChip("+ Stok Media", Icons.Rounded.Collections) { showAddStockSheet = true }
                    EditorToolChip("Latar", Icons.Rounded.Palette) {
                        val nextBg = when (bgHex.uppercase()) {
                            "#0C2221" -> "#000000"
                            "#000000" -> "#1A3C3A"
                            "#1A3C3A" -> "#14122B"
                            else -> "#0C2221"
                        }
                        vm.mutateTimeline("set_background", JSONObject().apply { put("color", nextBg) })
                    }
                    EditorToolChip("Rasio", Icons.Rounded.AspectRatio) {
                        val next = when (proj.optString("aspect_ratio", "9:16")) {
                            "9:16" -> "16:9"
                            "16:9" -> "1:1"
                            else -> "9:16"
                        }
                        vm.mutateTimeline("set_aspect_ratio", JSONObject().apply {
                            put("aspect_ratio", next)
                            put("hd", true)
                        })
                    }
                }
            }
        }
    }

    if (showAddTextDialog) {
        var txt by remember { mutableStateOf("") }
        var color by remember { mutableStateOf("#FFFFFF") }
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(26.dp),
            title = { Text("Tambah Lapisan Teks", color = p.pineInk, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = txt, onValueChange = { txt = it }, label = { Text("Teks") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("#FFFFFF", "#F39237", "#38BDF8", "#F43F5E", "#34D399").forEach { c ->
                            val swCol = runCatching { Color(android.graphics.Color.parseColor(c)) }.getOrDefault(Color.White)
                            val isSel = color == c
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(swCol)
                                    .border(if (isSel) 3.dp else 1.dp, if (isSel) p.pineDeep else p.garis, CircleShape)
                                    .clickable { color = c },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSel) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = if (c == "#FFFFFF") p.pineDeep else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                HypePrimaryButton("Tambah", enabled = txt.isNotBlank(), onClick = {
                    vm.mutateTimeline("add_text", JSONObject().apply {
                        put("text", txt.trim())
                        put("color", color)
                        put("from_frame", state.currentFrame)
                        put("duration_frames", fps * 4)
                    })
                    showAddTextDialog = false
                })
            },
            dismissButton = { TextButton(onClick = { showAddTextDialog = false }) { Text("Batal", color = p.pineMuted) } }
        )
    }

    if (showAddStockSheet) {
        var source by remember { mutableStateOf("openverse") }
        var q by remember { mutableStateOf("nature") }
        ModalBottomSheet(onDismissRequest = { showAddStockSheet = false }, containerColor = p.permukaan, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Pustaka Media Bebas Pakai", style = MaterialTheme.typography.titleLarge, color = p.pineInk)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("openverse", "nasa", "wikimedia", "archive", "pexels", "pixabay").forEach { s ->
                        FilterChip(selected = source == s, onClick = { source = s }, shape = RoundedCornerShape(999.dp), label = { Text(s.uppercase()) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("Cari foto/video") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f), singleLine = true)
                    HypePrimaryButton("Cari", onClick = { vm.searchStock(source, q, "image") })
                }
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.stockResults) { item ->
                        Surface(
                            onClick = {
                                vm.mutateTimeline("add_media", JSONObject().apply {
                                    put("kind", item.optString("kind", "image"))
                                    put("name", item.optString("title", "Stok"))
                                    put("path", item.optString("download_url"))
                                    put("source", item.optString("source"))
                                    put("credit", item.optString("credit"))
                                    put("from_frame", state.currentFrame)
                                    put("duration_frames", fps * 4)
                                })
                                showAddStockSheet = false
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(item.optString("title"), fontWeight = FontWeight.Bold, color = p.pineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${item.optString("credit")} • ${item.optString("license")}", fontSize = 11.5.sp, color = p.pineMuted)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showNotesSheet) {
        var noteText by remember { mutableStateOf("") }
        val notesArr = proj.optJSONArray("review_notes") ?: JSONArray()
        ModalBottomSheet(onDismissRequest = { showNotesSheet = false }, containerColor = p.permukaan, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Penanda & Catatan (Frame ${state.currentFrame})", style = MaterialTheme.typography.titleLarge, color = p.pineInk)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = noteText, onValueChange = { noteText = it }, label = { Text("Tulis catatan") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
                    HypePrimaryButton("Simpan", enabled = noteText.isNotBlank(), onClick = {
                        vm.mutateTimeline("add_review_note", JSONObject().apply {
                            put("frame", state.currentFrame)
                            put("text", noteText.trim())
                        })
                        noteText = ""
                    })
                }
                for (i in 0 until notesArr.length()) {
                    val n = notesArr.getJSONObject(i)
                    val resolved = n.optBoolean("resolved", false)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("f${n.optInt("frame")}: ${n.optString("text")}", color = if (resolved) p.pineMuted else p.pineInk, modifier = Modifier.weight(1f))
                        if (!resolved) {
                            TextButton(onClick = {
                                vm.mutateTimeline("resolve_review_note", JSONObject().apply { put("note_id", n.optString("id")) })
                            }) { Text("Selesai", color = p.hijau, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        var quality by remember { mutableStateOf("medium") }
        var estimate by remember { mutableStateOf<JSONObject?>(null) }
        var ttCaption by remember { mutableStateOf(proj.optString("caption", "#CodeReel")) }
        var ttAllowComments by remember { mutableStateOf(true) }
        var ttAllowDuet by remember { mutableStateOf(true) }
        var ttAllowStitch by remember { mutableStateOf(true) }
        val ttConnected = state.tiktokStatus.optBoolean("connected", false)

        LaunchedEffect(quality) { vm.estimateRender(quality) { estimate = it } }

        ModalBottomSheet(onDismissRequest = { showExportSheet = false }, containerColor = p.permukaan, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Ekspor Video (MediaCodec H.264)", style = MaterialTheme.typography.headlineMedium, color = p.pineInk)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("low" to "Hemat", "medium" to "Standar", "high" to "HD Penuh").forEach { (q, lbl) ->
                        FilterChip(selected = quality == q, onClick = { quality = q }, shape = RoundedCornerShape(999.dp), label = { Text(lbl) })
                    }
                }
                estimate?.let { est ->
                    val mb = est.optLong("estimated_size_bytes", 0) / (1024.0 * 1024.0)
                    Text(
                        "Estimasi: ${est.optInt("width")}×${est.optInt("height")} @ ${est.optInt("fps")}fps • ~${"%.2f".format(mb)} MB",
                        fontSize = 13.sp,
                        color = p.pineMuted
                    )
                }

                state.renderProgress?.let { prog ->
                    LinearProgressIndicator(
                        progress = { prog },
                        modifier = Modifier.fillMaxWidth().clip(CircleShape),
                        color = p.pineDeep
                    )
                    Text("Merender frame hardware... ${(prog * 100).toInt()}%", fontSize = 12.5.sp, color = p.pineDeep, fontWeight = FontWeight.SemiBold)
                }

                HypePrimaryButton(
                    text = if (state.renderProgress != null) "Sedang Merender..." else "Render MP4 Sekarang",
                    icon = Icons.Rounded.Movie,
                    enabled = state.renderProgress == null,
                    large = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { vm.renderActiveProject(quality) }
                )

                if (state.lastRender != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        HypeSecondaryButton("Simpan Galeri", icon = Icons.Rounded.Download, modifier = Modifier.weight(1f)) {
                            vm.saveLastRenderToGallery()
                        }
                        HypeSecondaryButton("Bagikan", icon = Icons.Rounded.Share, modifier = Modifier.weight(1f)) {
                            vm.shareLastRender(ctx)
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.6f))
                    Text("Publikasi Langsung ke TikTok", fontWeight = FontWeight.Bold, color = p.pineInk)
                    if (!ttConnected) {
                        HypeSecondaryButton("Hubungkan Akun TikTok", icon = Icons.Rounded.Link, modifier = Modifier.fillMaxWidth()) {
                            vm.connectTikTok()
                        }
                    } else {
                        Text("Tersambung: ${state.tiktokStatus.optString("creator_username", "@kreator")}", fontSize = 12.5.sp, color = p.hijau)
                        OutlinedTextField(value = ttCaption, onValueChange = { ttCaption = it }, label = { Text("Caption TikTok") }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = ttAllowComments, onClick = { ttAllowComments = !ttAllowComments }, shape = RoundedCornerShape(999.dp), label = { Text("Komentar") })
                            FilterChip(selected = ttAllowDuet, onClick = { ttAllowDuet = !ttAllowDuet }, shape = RoundedCornerShape(999.dp), label = { Text("Duet") })
                            FilterChip(selected = ttAllowStitch, onClick = { ttAllowStitch = !ttAllowStitch }, shape = RoundedCornerShape(999.dp), label = { Text("Stitch") })
                        }
                        HypePrimaryButton("Kirim ke TikTok", icon = Icons.AutoMirrored.Rounded.Send, modifier = Modifier.fillMaxWidth()) {
                            vm.publishToTikTok(ttCaption, "SELF_ONLY", ttAllowComments, ttAllowDuet, ttAllowStitch)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showAudioStudioSheet) {
        var audioTab by remember { mutableIntStateOf(0) }
        var voText by remember { mutableStateOf("") }
        var voVoice by remember { mutableStateOf("Kore") }
        var voStyle by remember { mutableStateOf("ekspresif, jelas, energik") }
        var bgmPrompt by remember { mutableStateOf("Modern cinematic upbeat electronic background music, 120 BPM, punchy bass, clean synth") }
        var lyriaModel by remember { mutableStateOf("lyria-3-clip-preview") }

        ModalBottomSheet(
            onDismissRequest = { showAudioStudioSheet = false },
            containerColor = p.permukaan,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Audio Studio AI → Timeline", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.pineInk)
                Text(
                    "Buat narasi VO (Google AI Studio / ElevenLabs) atau BGM (Google Flow / Lyria Music) dan langsung pasang ke trek audio proyek aktif.",
                    fontSize = 12.sp,
                    color = p.pineMuted
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple(0, "VO Google AI", Icons.Rounded.RecordVoiceOver),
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
                            label = { Text("Naskah Voiceover") },
                            placeholder = { Text("Tulis kalimat narasi video...") },
                            shape = RoundedCornerShape(16.dp),
                            minLines = 3,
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
                            label = { Text("Gaya Bicara (speech_metadata)") },
                            shape = RoundedCornerShape(16.dp),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        HypePrimaryButton(
                            text = "Generate VO & Pasang ke Timeline",
                            icon = Icons.Rounded.RecordVoiceOver,
                            enabled = voText.isNotBlank() && state.busyMessage == null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            vm.generateVoiceover("google_ai_studio", voText, voVoice, voStyle, "gemini-3.8-flash-tts", addToActiveProject = true)
                            showAudioStudioSheet = false
                        }
                    }
                    1 -> {
                        OutlinedTextField(
                            value = bgmPrompt,
                            onValueChange = { bgmPrompt = it },
                            label = { Text("Deskripsi Musik / BGM (Google Flow / Lyria)") },
                            shape = RoundedCornerShape(16.dp),
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("lyria-3-clip-preview" to "Lyria 3 Clip (30s)", "lyria-3.5" to "Lyria 3.5 Full").forEach { (mid, lbl) ->
                                FilterChip(selected = lyriaModel == mid, onClick = { lyriaModel = mid }, shape = RoundedCornerShape(999.dp), label = { Text(lbl, fontSize = 11.5.sp) })
                            }
                        }
                        HypePrimaryButton(
                            text = "Generate BGM & Pasang ke Timeline",
                            icon = Icons.Rounded.MusicNote,
                            enabled = bgmPrompt.isNotBlank() && state.busyMessage == null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            vm.generateMusicBgm("google_flow_music", bgmPrompt, lyriaModel, 30.0, addToActiveProject = true)
                            showAudioStudioSheet = false
                        }
                    }
                    else -> {
                        OutlinedTextField(
                            value = voText,
                            onValueChange = { voText = it },
                            label = { Text("Naskah VO / Deskripsi Efek Suara (SFX)") },
                            shape = RoundedCornerShape(16.dp),
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            HypePrimaryButton(
                                text = "VO → Timeline",
                                enabled = voText.isNotBlank() && state.busyMessage == null,
                                modifier = Modifier.weight(1f)
                            ) {
                                vm.generateVoiceover("elevenlabs", voText, "TX3LPaxmHKxFdv7VOQHJ", "", "eleven_multilingual_v2", addToActiveProject = true)
                                showAudioStudioSheet = false
                            }
                            HypeSecondaryButton(
                                text = "SFX → Timeline",
                                enabled = voText.isNotBlank() && state.busyMessage == null,
                                modifier = Modifier.weight(1f)
                            ) {
                                vm.generateMusicBgm("elevenlabs_sfx", voText, "", 4.0, addToActiveProject = true)
                                showAudioStudioSheet = false
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun StageNativePreview(
    layers: List<JSONObject>,
    currentFrame: Int,
    totalFrames: Int,
    selectedLayerId: String?
) {
    val p = LocalHypePalette.current
    Box(Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            layers.filter { it.optBoolean("visible", true) && it.optString("kind") == "shape" }.forEach { l ->
                val from = l.optInt("from_frame", 0)
                val dur = l.optInt("duration_frames", 1)
                if (currentFrame in from until (from + dur)) {
                    val tr = l.optJSONObject("transform")
                    val cx = (tr?.optDouble("x", 0.5) ?: 0.5).toFloat() * size.width
                    val cy = (tr?.optDouble("y", 0.5) ?: 0.5).toFloat() * size.height
                    val w = (tr?.optDouble("width", 0.4) ?: 0.4).toFloat() * size.width
                    val h = (tr?.optDouble("height", 0.12) ?: 0.12).toFloat() * size.height
                    val col = runCatching { Color(android.graphics.Color.parseColor(l.optString("fill_color", "#F39237"))) }.getOrDefault(p.accentWarm)
                    if (l.optString("shape_kind") == "progress_bar") {
                        val fillW = size.width * 0.9f * (currentFrame.toFloat() / totalFrames.coerceAtLeast(1))
                        drawRoundRect(col, topLeft = Offset(size.width * 0.05f, cy), size = Size(fillW, 10f), cornerRadius = CornerRadius(6f, 6f))
                    } else {
                        drawRoundRect(col, topLeft = Offset(cx - w / 2, cy - h / 2), size = Size(w, h), cornerRadius = CornerRadius(18f, 18f))
                    }
                }
            }
        }

        layers.filter { it.optBoolean("visible", true) && it.optString("kind") !in listOf("audio", "shape") }
            .sortedBy { it.optInt("z_index", 0) }
            .forEach { l ->
                val from = l.optInt("from_frame", 0)
                val dur = l.optInt("duration_frames", 1)
                if (currentFrame in from until (from + dur)) {
                    val isSel = l.optString("id") == selectedLayerId
                    val kind = l.optString("kind")
                    val tr = l.optJSONObject("transform")
                    val xFrac = (tr?.optDouble("x", 0.5) ?: 0.5).toFloat().coerceIn(0.08f, 0.92f)
                    val yFrac = (tr?.optDouble("y", 0.5) ?: 0.5).toFloat().coerceIn(0.08f, 0.92f)
                    val wFrac = (tr?.optDouble("width", 0.84) ?: 0.84).toFloat().coerceIn(0.18f, 0.96f)
                    val hFrac = (tr?.optDouble("height", 0.24) ?: 0.24).toFloat().coerceIn(0.10f, 0.96f)
                    val biasAlign = BiasAlignment((xFrac * 2f - 1f).coerceIn(-1f, 1f), (yFrac * 2f - 1f).coerceIn(-1f, 1f))

                    if (kind == "image" || kind == "video") {
                        val srcPath = l.optString("source_path")
                        val previewBmp by produceState<ImageBitmap?>(initialValue = null, key1 = srcPath, key2 = kind) {
                            if (srcPath.isNotBlank() && !srcPath.startsWith("http") && File(srcPath).isFile) {
                                value = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val bmp = if (kind == "video") {
                                            val mmr = MediaMetadataRetriever()
                                            try {
                                                mmr.setDataSource(srcPath)
                                                mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                            } finally {
                                                runCatching { mmr.release() }
                                            }
                                        } else {
                                            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                                            BitmapFactory.decodeFile(srcPath, opts)
                                        }
                                        bmp?.asImageBitmap()
                                    }.getOrNull()
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(biasAlign)
                                .fillMaxWidth(wFrac)
                                .fillMaxHeight(hFrac)
                                .clip(RoundedCornerShape(14.dp))
                                .border(
                                    width = if (isSel) 2.dp else 1.dp,
                                    color = if (isSel) p.accentWarm else Color.White.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .background(Color(0xFF102423)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (previewBmp != null) {
                                Image(
                                    bitmap = previewBmp!!,
                                    contentDescription = l.optString("name"),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    text = l.optString("name", kind.uppercase()),
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    } else {
                        val ts = l.optJSONObject("text_style")
                        val txtCol = runCatching { Color(android.graphics.Color.parseColor(ts?.optString("color", "#FFFFFF") ?: "#FFFFFF")) }.getOrDefault(Color.White)
                        val fontSizePx = (ts?.optDouble("font_size", 44.0) ?: 44.0).toFloat()
                        val displaySp = (fontSizePx * 0.34f).coerceIn(11f, 24f).sp
                        val bgHex = ts?.optString("background_color", "")
                        val bgCol = if (!bgHex.isNullOrBlank() && bgHex != "null") {
                            runCatching { Color(android.graphics.Color.parseColor(bgHex)) }.getOrNull()
                        } else null

                        Surface(
                            color = bgCol ?: Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (isSel) BorderStroke(2.dp, p.accentWarm) else null,
                            modifier = Modifier
                                .align(biasAlign)
                                .fillMaxWidth(wFrac)
                                .padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = l.optString("text", l.optString("name", "")),
                                color = txtCol,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = displaySp,
                                lineHeight = (displaySp.value * 1.25f).sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
    }
}

@Composable
private fun EditorToolChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val p = LocalHypePalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (danger) Color(0xFF4A1B1B) else Color.White,
        border = if (danger) BorderStroke(1.dp, p.bahaya.copy(alpha = 0.6f)) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = if (danger) Color(0xFFFFB4B4) else p.pineDeep, modifier = Modifier.size(16.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (danger) Color(0xFFFFB4B4) else p.pineDeep)
        }
    }
}
