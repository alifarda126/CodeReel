package com.codereel.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codereel.app.R
import com.codereel.app.bridge.AppUiState
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.*
import com.codereel.app.ui.theme.LocalHypePalette
import org.json.JSONObject
import uniffi.codereel_ffi.FfiProjectSummary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: AppUiState,
    vm: HypeFrameViewModel,
    onPickVideoToImitate: () -> Unit,
    onPickImportFile: () -> Unit
) {
    val p = LocalHypePalette.current
    var showNewProjectSheet by remember { mutableStateOf(false) }
    var showBedahVideoSheet by remember { mutableStateOf(false) }
    var homeSearch by remember { mutableStateOf("") }

    LaunchedEffect(state.pickedVideoUriForBedah) {
        if (state.pickedVideoUriForBedah != null) {
            showBedahVideoSheet = true
        }
    }

    val creatorName = state.accountProfile?.optString("name")
        ?.takeIf { it.isNotBlank() }
        ?.substringBefore(" ")
        ?: "Kreator"

    val filteredProjects = remember(state.projects, homeSearch) {
        val q = homeSearch.trim().lowercase()
        if (q.isEmpty()) state.projects
        else state.projects.filter { it.name.lowercase().contains(q) || it.aspectRatio.lowercase().contains(q) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Reference Screen 1 Top Bar: Brand Mark left + 2 Frosted Action Circles + Creator Avatar right
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_codereel),
                        contentDescription = "CodeReel Logo",
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(11.dp))
                    )
                    Text(
                        "CodeReel",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = p.onAtmosphere,
                        letterSpacing = (-0.2).sp
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassCircleIconButton(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = "Asisten AI & Terminal",
                        onClick = { vm.setAiDrawerOpen(true) }
                    )
                    GlassCircleIconButton(
                        icon = Icons.Rounded.Hub,
                        contentDescription = "Server MCP Lokal",
                        badgeDot = true,
                        badgeColor = if (state.mcpStatus.running) Color(0xFF34D399) else Color(0xFFF97316),
                        onClick = { vm.setAiDrawerOpen(true) }
                    )
                    // Profile Avatar Medallion
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(p.pineDeep, p.biru)))
                            .border(1.5.dp, Color.White.copy(alpha = 0.78f), CircleShape)
                            .clickable { vm.selectTab(MainTab.SETELAN) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            creatorName.take(1).uppercase(),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                }
            }
        }

        // Reference Screen 1 Editorial Greeting + Subtitle
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Light)) { append("Selamat datang, ") }
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$creatorName! ") }
                        withStyle(SpanStyle(fontWeight = FontWeight.Light)) { append("ini\n") }
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("studio motion kamu hari ini!") }
                    },
                    fontSize = 23.sp,
                    lineHeight = 30.sp,
                    color = p.onAtmosphere
                )
                Text(
                    "CodeReel Personal • ${state.templatesTotal} template & ${state.aiTools.size} alat AI siap pakai",
                    fontSize = 12.5.sp,
                    color = p.onAtmosphereMuted
                )
            }
        }

        // Reference Screen 1 Frosted Search Pill with embedded solid white search icon
        item {
            GlassSearchPill(
                value = homeSearch,
                onValueChange = { homeSearch = it },
                placeholder = "Cari proyek atau ketik ide video..."
            )
        }

        // Reference Screen 1 Section: "Ringkasan studio" + "Lihat semua" (horizontal frosted stat/action cards)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Aksi & statistik", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.onAtmosphere)
                    Text(
                        "Buat baru",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = p.onAtmosphereMuted,
                        modifier = Modifier.clickable { showNewProjectSheet = true }
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StudioStatGlassCard(
                        label = "Buat video",
                        value = "${state.projects.size}",
                        unit = "proyek",
                        statusTag = "Mulai",
                        ringProgress = 0.78f,
                        ringColor = p.accentWarm,
                        icon = Icons.Rounded.Add,
                        onClick = { showNewProjectSheet = true }
                    )
                    StudioStatGlassCard(
                        label = "Klip otomatis",
                        value = "${state.clipSources.size.coerceAtLeast(1)}",
                        unit = "AI viral",
                        statusTag = "9:16",
                        ringProgress = 0.66f,
                        ringColor = Color(0xFFF59E0B),
                        icon = Icons.Rounded.ContentCut,
                        onClick = { vm.selectTab(MainTab.KLIP) }
                    )
                    StudioStatGlassCard(
                        label = "Template",
                        value = "${state.templatesTotal}",
                        unit = "motion",
                        statusTag = "Siap",
                        ringProgress = 0.90f,
                        ringColor = p.biru,
                        icon = Icons.Rounded.Dashboard,
                        onClick = { vm.selectTab(MainTab.TEMPLATE) }
                    )
                    StudioStatGlassCard(
                        label = "Bedah video",
                        value = "VIDEO",
                        unit = ".md",
                        statusTag = "Remake",
                        ringProgress = 0.72f,
                        ringColor = Color(0xFFEA733D),
                        icon = Icons.Rounded.Science,
                        onClick = { showBedahVideoSheet = true }
                    )
                    StudioStatGlassCard(
                        label = "Impor file",
                        value = ".zip",
                        unit = "/ .md",
                        statusTag = "Lokal",
                        ringProgress = 0.50f,
                        ringColor = p.hijau,
                        icon = Icons.Rounded.UploadFile,
                        onClick = onPickImportFile
                    )
                }
            }
        }

        // Reference Screen 1 Section: "Proyek hari ini" + "Lihat semua" (Hero Frosted Feature Card)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (filteredProjects.isEmpty()) "Mulai berkarya" else "Proyek terbaru",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.onAtmosphere
                )
                Text(
                    "Tanya AI",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = p.onAtmosphereMuted,
                    modifier = Modifier.clickable { vm.setAiDrawerOpen(true) }
                )
            }
        }

        if (filteredProjects.isEmpty()) {
            item {
                HeroEmptyStudioCard(
                    templatesTotal = state.templatesTotal,
                    onCreate = { showNewProjectSheet = true },
                    onBrowseTemplates = { vm.selectTab(MainTab.TEMPLATE) }
                )
            }
        } else {
            // Featured top project rendered in the exact Reference "Upper body strength" Hero Frosted Card style
            val heroProj = filteredProjects.first()
            item(key = "hero_${heroProj.id}") {
                HeroProjectGlassCard(
                    proj = heroProj,
                    onOpen = { vm.openProject(heroProj.id) },
                    onDuplicate = { vm.duplicateProject(heroProj.id) },
                    onDelete = { vm.deleteProject(heroProj.id) }
                )
            }

            // Remaining projects in matching Frosted Glass Pill/Card rows
            items(filteredProjects.drop(1), key = { it.id }) { proj ->
                CompactProjectGlassCard(
                    proj = proj,
                    onOpen = { vm.openProject(proj.id) },
                    onDuplicate = { vm.duplicateProject(proj.id) },
                    onDelete = { vm.deleteProject(proj.id) }
                )
            }
        }
    }

    if (showNewProjectSheet) {
        NewProjectSheet(
            projectNumber = state.projects.size + 1,
            styleGuides = state.styleGuides,
            onDismiss = { showNewProjectSheet = false },
            onCreate = { name, aspect, fps, dur, hd, aiPrompt ->
                showNewProjectSheet = false
                vm.createProject(name, aspect, fps, dur, hd, aiPrompt)
            }
        )
    }

    if (showBedahVideoSheet) {
        BedahVideoSheet(
            state = state,
            onPickLocalVideo = onPickVideoToImitate,
            onAnalyze = { title, src, dur, aspect, style, notes ->
                vm.analyzeVideoToVideoMd(title, src, dur, aspect, style, notes)
            },
            onRemake = { alsoAi ->
                showBedahVideoSheet = false
                vm.remakeFromLastVideoMd(alsoAi)
            },
            onDismiss = {
                showBedahVideoSheet = false
                vm.setPickedVideoForBedah(null)
            }
        )
    }

    if (!state.onboardingDone) {
        OnboardingTourDialog(onFinish = { vm.completeOnboarding() })
    }
}

/**
 * Exact Reference Screen 1 Square-Rounded Frosted Stat Card ("Step to walk / 5,400 steps / Good + Orange Ring").
 */
@Composable
private fun StudioStatGlassCard(
    label: String,
    value: String,
    unit: String,
    statusTag: String,
    ringProgress: Float,
    ringColor: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val p = LocalHypePalette.current
    FrostedGlassCard(
        modifier = Modifier
            .width(146.dp)
            .height(144.dp),
        shape = RoundedCornerShape(26.dp),
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, fontSize = 12.sp, color = p.pineMuted, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = p.pineInk, maxLines = 1)
                    Text(unit, fontSize = 11.5.sp, color = p.pineMuted, modifier = Modifier.padding(bottom = 2.dp), maxLines = 1)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Surface(
                    color = p.statusPillBg,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        statusTag,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.statusPillFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                RingStatBadge(
                    progress = ringProgress,
                    icon = icon,
                    ringColor = ringColor,
                    size = 44.dp
                )
            }
        }
    }
}

/**
 * Exact Reference Screen 1 Bottom Hero Card ("Upper body strength" with white pill tags + right visual preview + solid white Play circle).
 */
@Composable
private fun HeroProjectGlassCard(
    proj: FfiProjectSummary,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val p = LocalHypePalette.current
    val bgSwatch = runCatching { Color(android.graphics.Color.parseColor(proj.background)) }.getOrDefault(p.pineDeep)
    val durSec = if (proj.fps > 0u) proj.durationFrames.toFloat() / proj.fps.toFloat() else 0f

    FrostedGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        onClick = onOpen
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1.15f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        proj.name,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 23.sp,
                        color = p.pineInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${proj.layerCount} lapisan • ${proj.width}×${proj.height}",
                        fontSize = 12.sp,
                        color = p.pineMuted
                    )
                }

                // White pill chips (matching "350 Cal" chips in reference)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Color.White, shape = RoundedCornerShape(999.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(13.dp))
                            Text(proj.aspectRatio, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.pineDeep)
                        }
                    }
                    Surface(color = Color.White, shape = RoundedCornerShape(999.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = p.accentWarm, modifier = Modifier.size(13.dp))
                            Text("${"%.1f".format(durSec)} dtk", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.pineDeep)
                        }
                    }
                }
            }

            // Right stylized motion canvas visual + floating solid white Play circle + quick actions
            Box(
                modifier = Modifier
                    .weight(0.85f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(bgSwatch, p.pineDeep)
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
            ) {
                // Stylized motion waveform curve inside thumbnail
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val path = Path().apply {
                        moveTo(0f, size.height * 0.72f)
                        cubicTo(
                            size.width * 0.25f, size.height * 0.32f,
                            size.width * 0.55f, size.height * 0.85f,
                            size.width, size.height * 0.35f
                        )
                    }
                    drawPath(path, color = Color(0xFF7DD3FC).copy(alpha = 0.45f), style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                    drawCircle(Color(0xFFFACC15), radius = 4.dp.toPx(), center = Offset(size.width * 0.48f, size.height * 0.58f))
                }

                // Top-right subtle copy/delete actions
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    GlassCircleIconButton(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = "Duplikasi",
                        size = 28.dp,
                        onClick = onDuplicate
                    )
                    GlassCircleIconButton(
                        icon = Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus",
                        size = 28.dp,
                        iconTint = Color(0xFFFFB4B4),
                        onClick = onDelete
                    )
                }

                // Exact Reference bottom-right solid white circular Play button
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = onOpen),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Buka Editor", tint = p.pineDeep, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun HeroEmptyStudioCard(
    templatesTotal: Int,
    onCreate: () -> Unit,
    onBrowseTemplates: () -> Unit
) {
    val p = LocalHypePalette.current
    FrostedGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        onClick = onCreate
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1.18f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Buat video\npertamamu",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 23.sp,
                        color = p.pineInk
                    )
                    Text(
                        "$templatesTotal template gerak & AI",
                        fontSize = 12.sp,
                        color = p.pineMuted
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = Color.White, shape = RoundedCornerShape(999.dp)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.MovieCreation, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(13.dp))
                            Text("9:16 HD", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.pineDeep)
                        }
                    }
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable(onClick = onBrowseTemplates)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = p.accentWarm, modifier = Modifier.size(13.dp))
                            Text("Template", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.pineDeep)
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(0.82f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF1F3C3A), p.pineDeep)))
                    .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_codereel),
                    contentDescription = null,
                    modifier = Modifier
                        .size(52.dp)
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(14.dp))
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = onCreate),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Buat Video", tint = p.pineDeep, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun CompactProjectGlassCard(
    proj: FfiProjectSummary,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val p = LocalHypePalette.current
    val bgSwatch = runCatching { Color(android.graphics.Color.parseColor(proj.background)) }.getOrDefault(p.pineDeep)
    val durSec = if (proj.fps > 0u) proj.durationFrames.toFloat() / proj.fps.toFloat() else 0f

    FrostedGlassPillRow(onClick = onOpen) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(bgSwatch)
                .border(1.5.dp, Color.White.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(proj.aspectRatio, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(proj.name, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, color = p.pineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${proj.width}×${proj.height} • ${"%.1f".format(durSec)} dtk • ${proj.layerCount} lapisan",
                fontSize = 11.5.sp,
                color = p.pineMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onDuplicate, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplikasi", tint = p.pineMuted, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus", tint = p.bahaya, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewProjectSheet(
    projectNumber: Int,
    styleGuides: List<JSONObject>,
    onDismiss: () -> Unit,
    onCreate: (String, String, Int, Int, Boolean, String?) -> Unit
) {
    val p = LocalHypePalette.current
    var prompt by remember { mutableStateOf("") }
    var aspect by remember { mutableStateOf("9:16") }
    var duration by remember { mutableStateOf(15) }
    var fps by remember { mutableStateOf(30) }
    var hd by remember { mutableStateOf(true) }
    var selectedGuide by remember { mutableStateOf<String?>(null) }

    val quickIdeas = listOf(
        "Promo jualan" to "Promo jualan: diskon akhir pekan untuk toko kue, warna ceria",
        "Ulang tahun" to "Ucapan ulang tahun untuk teman dengan konfeti dan nama besar di tengah",
        "Explainer" to "Video edukasi 30 detik dengan fakta menarik dan teks kinetik bersih",
        "JJ ketukan" to "Video jedag-jedug 15 detik mengikuti ketukan musik 128 BPM"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Buat video baru", style = MaterialTheme.typography.headlineMedium, color = p.pineInk)

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Judul atau ide video") },
                placeholder = { Text("Contoh: Promo kopi susu Rp12 ribu 15 detik") },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickIdeas.forEach { (chip, full) ->
                    AssistChip(
                        onClick = { prompt = full },
                        shape = RoundedCornerShape(999.dp),
                        label = { Text(chip, fontSize = 12.sp) }
                    )
                }
            }

            Text("Rasio layar", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.pineMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("9:16", "16:9", "1:1", "4:5").forEach { r ->
                    FilterChip(
                        selected = aspect == r,
                        onClick = { aspect = r },
                        shape = RoundedCornerShape(999.dp),
                        label = { Text(r, fontWeight = FontWeight.Bold) }
                    )
                }
            }

            Text("Durasi (detik) & FPS", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.pineMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf(15, 30, 60, 90).forEach { d ->
                    FilterChip(
                        selected = duration == d,
                        onClick = { duration = d },
                        shape = RoundedCornerShape(999.dp),
                        label = { Text("${d} dtk") }
                    )
                }
                FilterChip(selected = fps == 30, onClick = { fps = 30 }, shape = RoundedCornerShape(999.dp), label = { Text("30 fps") })
                FilterChip(selected = fps == 60, onClick = { fps = 60 }, shape = RoundedCornerShape(999.dp), label = { Text("60 fps") })
            }

            if (styleGuides.isNotEmpty()) {
                Text("Panduan gaya (opsional)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.pineMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    styleGuides.forEach { g ->
                        val id = g.optString("id")
                        FilterChip(
                            selected = selectedGuide == id,
                            onClick = { selectedGuide = if (selectedGuide == id) null else id },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(g.optString("name")) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Resolusi HD penuh (1080p)", color = p.pineInk, fontWeight = FontWeight.SemiBold)
                PineSwitch(checked = hd, onCheckedChange = { hd = it })
            }

            val resolvedTitle = prompt.trim().take(36).ifEmpty { "Video #$projectNumber" }
            val fullPrompt = buildString {
                if (prompt.isNotBlank()) append(prompt.trim())
                if (selectedGuide != null) append("\nGunakan panduan gaya: $selectedGuide")
            }.ifBlank { null }

            HypePrimaryButton(
                text = "Buat & Buka Editor",
                icon = Icons.Rounded.MovieCreation,
                large = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onCreate(resolvedTitle, aspect, fps, duration, hd, null) }
            )
            HypeSecondaryButton(
                text = "Buat + Susun Adegan dengan AI",
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onCreate(resolvedTitle, aspect, fps, duration, hd, fullPrompt ?: "Susun adegan pembuka yang menarik untuk proyek ini.") }
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun OnboardingTourDialog(onFinish: () -> Unit) {
    val p = LocalHypePalette.current
    var step by remember { mutableIntStateOf(0) }
    val steps = listOf(
        Triple("Selamat datang di CodeReel", "Studio video code-to-motion bertenaga Rust Core dengan timeline native, 287 template gerak, dan Asisten AI multi-penyedia.", Icons.Rounded.AutoAwesome),
        Triple("Klip Otomatis & 76 Alat AI", "Potong momen viral otomatis, buat subtitle kata per kata, dan kendalikan seluruh lapisan video lewat AI atau server MCP lokal.", Icons.Rounded.ContentCut),
        Triple("Privasi & Hardware Render", "Seluruh kunci API disimpan terenkripsi di Android Keystore, dan ekspor MP4 memanfaatkan encoder hardware MediaCodec.", Icons.Rounded.Security)
    )
    val (title, body, icon) = steps[step]

    AlertDialog(
        onDismissRequest = onFinish,
        containerColor = p.permukaan,
        titleContentColor = p.pineInk,
        textContentColor = p.pineMuted,
        shape = RoundedCornerShape(28.dp),
        icon = { HypeTileIcon(icon, TileTint.KUNING, size = 54.dp) },
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(body, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    steps.indices.forEach { i ->
                        Box(
                            Modifier
                                .height(6.dp)
                                .width(if (i == step) 26.dp else 8.dp)
                                .clip(CircleShape)
                                .background(if (i == step) p.pineDeep else p.pineMuted.copy(alpha = 0.3f))
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (step < steps.lastIndex) {
                TextButton(onClick = onFinish) { Text("Lewati", color = p.pineMuted) }
            }
        },
        confirmButton = {
            HypePrimaryButton(
                text = if (step == steps.lastIndex) "Mulai" else "Lanjut",
                onClick = { if (step == steps.lastIndex) onFinish() else step++ }
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BedahVideoSheet(
    state: AppUiState,
    onPickLocalVideo: () -> Unit,
    onAnalyze: (String, String, Int, String, String, String) -> Unit,
    onRemake: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalHypePalette.current
    var title by remember { mutableStateOf("") }
    var sourceRef by remember(state.pickedVideoUriForBedah) { mutableStateOf(state.pickedVideoUriForBedah ?: "") }
    var duration by remember { mutableIntStateOf(15) }
    var aspect by remember { mutableStateOf("9:16") }
    var remakeStyle by remember { mutableStateOf("shotcraft") }
    var notes by remember { mutableStateOf("") }
    var showRawMd by remember { mutableStateOf(false) }

    val styleOptions = listOf(
        "shotcraft" to "Shotcraft Promo",
        "papercraft" to "Papercraft Pop-Up",
        "kurzgesagt" to "Kurzgesagt Space",
        "dan_koe" to "Dan Koe B&W",
        "storytime" to "Storytime Toon ID",
        "manim" to "Manim Math",
        "breakdown" to "3D Teardown",
        "map" to "Map Route"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = p.permukaan,
        contentColor = p.pineInk,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HypeTileIcon(Icons.Rounded.Science, TileTint.KORAL, size = 42.dp)
                Column {
                    Text("Bedah Video (VIDEO.md)", style = MaterialTheme.typography.headlineMedium, color = p.pineInk)
                    Text("Reverse-engineer shot-by-shot ala rea-video & remake ke CodeReel", fontSize = 12.sp, color = p.pineMuted)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = sourceRef,
                    onValueChange = { sourceRef = it },
                    label = { Text("Tautan YouTube / TikTok atau video lokal") },
                    placeholder = { Text("https://youtu.be/... atau pilih berkas") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f)
                )
                FilledIconButton(
                    onClick = onPickLocalVideo,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = p.pineDeep, contentColor = Color.White),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.VideoFile, contentDescription = "Pilih Video")
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Judul remake (opsional)") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Catatan adegan / teks per shot (1 baris = 1 shot)") },
                placeholder = { Text("Contoh:\nHook: Kenapa aplikasi ini super cepat?\nDemo fitur 3 kartu\nKlimaks benchmark 10x") },
                minLines = 2,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Text("Gaya Remake Target", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.pineMuted)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                styleOptions.forEach { (id, lbl) ->
                    FilterChip(
                        selected = remakeStyle == id,
                        onClick = { remakeStyle = id },
                        shape = RoundedCornerShape(999.dp),
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("9:16", "16:9", "1:1").forEach { r ->
                    FilterChip(selected = aspect == r, onClick = { aspect = r }, shape = RoundedCornerShape(999.dp), label = { Text(r) })
                }
                listOf(12, 15, 30, 45).forEach { d ->
                    FilterChip(selected = duration == d, onClick = { duration = d }, shape = RoundedCornerShape(999.dp), label = { Text("${d} dtk") })
                }
            }

            HypePrimaryButton(
                text = "Bedah Shot-by-Shot (VIDEO.md)",
                icon = Icons.Rounded.AutoFixHigh,
                enabled = sourceRef.isNotBlank() || notes.isNotBlank() || title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onAnalyze(title, sourceRef, duration, aspect, remakeStyle, notes) }
            )

            state.lastVideoMdBreakdown?.let { bd ->
                val shots = bd.optJSONArray("shots")
                Surface(
                    color = Color.White.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Hasil Bedah VIDEO.md", fontWeight = FontWeight.Bold, color = p.pineInk)
                            TextButton(onClick = { showRawMd = !showRawMd }) {
                                Text(if (showRawMd) "Kartu Shot" else "Lihat VIDEO.md", color = p.pineDeep, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        Text("Komposisi: ${bd.optString("made_mix")}", fontSize = 11.5.sp, color = p.pineDeep, fontWeight = FontWeight.SemiBold)
                        Text(bd.optString("confidence_note"), fontSize = 11.sp, color = p.pineMuted)

                        if (showRawMd) {
                            Surface(color = Color(0xFF092726), shape = RoundedCornerShape(14.dp)) {
                                Text(
                                    bd.optString("video_md_markdown"),
                                    color = Color(0xFFE6F4F1),
                                    fontSize = 10.5.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        } else if (shots != null) {
                            for (i in 0 until shots.length()) {
                                val s = shots.getJSONObject(i)
                                Surface(color = p.permukaan2.copy(alpha = 0.55f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                "Shot #${s.optInt("index")} • ${"%.1f".format(s.optDouble("start_sec"))}s–${"%.1f".format(s.optDouble("end_sec"))}s",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                color = p.pineInk
                                            )
                                            Text(
                                                "${s.optString("production_class")} (${s.optInt("confidence_pct")}%)",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = p.accentWarm
                                            )
                                        }
                                        Text(s.optString("overlay_text"), fontSize = 12.sp, color = p.pineInk)
                                        Text("Kamera: ${s.optString("camera_motion")} • SFX: ${s.optString("sfx_cue")}", fontSize = 10.5.sp, color = p.pineMuted)
                                    }
                                }
                            }
                        }

                        HypePrimaryButton(
                            text = "Remake ke Editor Sekarang",
                            icon = Icons.Rounded.MovieCreation,
                            large = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onRemake(false) }
                        )
                        HypeSecondaryButton(
                            text = "Remake + Sempurnakan dengan AI",
                            icon = Icons.Rounded.AutoAwesome,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onRemake(true) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}
