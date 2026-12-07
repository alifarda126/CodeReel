package com.codereel.app.ui.components

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.theme.CodeReelRadius
import com.codereel.app.ui.theme.LocalHypePalette

enum class TileTint { KUNING, BIRU, HIJAU, KORAL, ABU }

/**
 * Signature Frosted Sage-Pine atmospheric background mesh matching the visual reference.
 * Renders a layered deep pine base with soft diagonal silver-sage light blooms.
 */
@Composable
fun CodeReelAtmosphere(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val p = LocalHypePalette.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                // Base deep sage-pine diagonal gradient
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(p.meshTopLeft, p.meshCenter, p.meshBottom),
                        start = Offset(0f, 0f),
                        end = Offset(size.width * 0.45f, size.height)
                    )
                )
                // Soft silver-mist spotlight sweeping across upper-mid right (preserves crisp top-bar icon contrast)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            p.meshBloom.copy(alpha = 0.56f),
                            p.meshBloomSoft.copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.94f, size.height * 0.28f),
                        radius = size.width * 1.12f
                    )
                )
                // Secondary atmospheric bloom near lower-left / center-bottom behind floating cards
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            p.meshBloomSoft.copy(alpha = 0.36f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.18f, size.height * 0.78f),
                        radius = size.width * 0.95f
                    )
                )
            },
        content = content
    )
}

/**
 * Primary Frosted Glass Card (matches "Step to walk", "Upper body strength", "Heart rate", "5,400 steps").
 */
@Composable
fun FrostedGlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(CodeReelRadius.card),
    translucent: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalHypePalette.current
    val gradient = if (translucent) {
        Brush.linearGradient(listOf(p.glassPillStart, p.glassPillEnd))
    } else {
        Brush.linearGradient(
            colors = listOf(p.glassCardStart, p.glassCardEnd),
            start = Offset(0f, 0f),
            end = Offset(900f, 900f)
        )
    }
    val borderColor = if (translucent) p.glassPillBorder else p.glassCardBorder

    val baseMod = modifier
        .clip(shape)
        .background(gradient)
        .border(1.dp, borderColor, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Column(modifier = baseMod, content = content)
}

/**
 * Full-pill translucent glass row matching Reference Screen 3 ("Personal Information", "Remainder", "Sound").
 */
@Composable
fun FrostedGlassPillRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    val p = LocalHypePalette.current
    val shape = RoundedCornerShape(30.dp)
    val mod = modifier
        .fillMaxWidth()
        .heightIn(min = 58.dp)
        .clip(shape)
        .background(
            Brush.linearGradient(
                colors = listOf(p.glassCardStart.copy(alpha = 0.76f), p.glassPillEnd.copy(alpha = 0.56f))
            )
        )
        .border(1.dp, p.glassCardBorder, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 12.dp, vertical = 10.dp)

    Row(
        modifier = mod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

/**
 * Circular frosted icon button for top app bars and in-card floating controls.
 */
@Composable
fun GlassCircleIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    solidWhite: Boolean = false,
    badgeDot: Boolean = false,
    badgeColor: Color = Color(0xFFE9574E),
    iconTint: Color? = null
) {
    val p = LocalHypePalette.current
    val bg = if (solidWhite) Color.White else p.glassCircleBg
    val border = if (solidWhite) Color.White else p.glassCircleBorder
    val fg = iconTint ?: if (solidWhite) p.pineDeep else p.onAtmosphere

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = fg, modifier = Modifier.size(size * 0.48f))
        if (badgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(badgeColor)
                    .border(1.dp, Color.White, CircleShape)
            )
        }
    }
}

/**
 * Exact Reference Screen 1 Search Pill with embedded solid white search icon medallion.
 */
@Composable
fun GlassSearchPill(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val p = LocalHypePalette.current
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(p.glassCardStart.copy(alpha = 0.62f), p.glassPillEnd.copy(alpha = 0.45f))
                )
            )
            .border(1.dp, p.glassCardBorder, shape)
            .padding(start = 6.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Search, contentDescription = "Cari", tint = p.pineDeep, modifier = Modifier.size(20.dp))
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, color = p.pineMuted.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = p.pineInk, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(p.pineDeep),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Hapus", tint = p.pineMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * Exact Reference Screen 2 Segmented Tab Strip:
 * Active chip = Pure White pill with dark-pine icon & label;
 * Inactive chips = Translucent outlined glass pills with white icon & label.
 */
@Composable
fun GlassSegmentedTabs(
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalHypePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { idx, (label, icon) ->
            val selected = idx == selectedIndex
            val bg by animateColorAsState(if (selected) Color.White else p.glassCircleBg, label = "segBg")
            val fg = if (selected) p.pineDeep else p.onAtmosphere
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(bg)
                    .border(1.dp, if (selected) Color.White else p.glassCircleBorder, RoundedCornerShape(999.dp))
                    .clickable { onSelect(idx) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Text(label, fontSize = 12.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = fg)
            }
        }
    }
}

/**
 * Exact Reference Screen 1 Warm Circular Progress Ring Icon Badge.
 */
@Composable
fun RingStatBadge(
    progress: Float,
    icon: ImageVector,
    ringColor: Color = LocalHypePalette.current.accentWarm,
    size: Dp = 46.dp
) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 4.dp.toPx()
            val inset = strokeW / 2f
            drawArc(
                color = ringColor.copy(alpha = 0.22f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(this.size.width - strokeW, this.size.height - strokeW),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = (progress.coerceIn(0.08f, 1f) * 360f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(this.size.width - strokeW, this.size.height - strokeW),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
        }
        Box(
            modifier = Modifier
                .size(size * 0.66f)
                .clip(CircleShape)
                .background(ringColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.36f))
        }
    }
}

/**
 * Exact Reference Screen 2 Frosted Vertical Pill Bar Chart ("5,400 average steps" with Wed in Deep Pine).
 */
@Composable
fun GlassBarChartCard(
    headlineValue: String,
    headlineUnit: String,
    badgeLabel: String,
    bars: List<Pair<String, Float>>,
    activeIndex: Int,
    onSelectBar: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val p = LocalHypePalette.current
    FrostedGlassCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(headlineValue, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = p.pineInk)
                    Text(headlineUnit, fontSize = 12.sp, color = p.pineMuted, modifier = Modifier.padding(bottom = 3.dp))
                }
                Surface(
                    color = Color.White.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(badgeLabel, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = p.pineDeep)
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = p.pineDeep, modifier = Modifier.size(15.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                bars.forEachIndexed { idx, (label, ratio) ->
                    val isActive = idx == activeIndex
                    val clamped = ratio.coerceIn(0.28f, 1f)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(clamped)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isActive) {
                                    Brush.verticalGradient(listOf(p.pineDeep, p.pineSurface))
                                } else {
                                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.72f), Color(0xFFB7C6C2).copy(alpha = 0.65f)))
                                }
                            )
                            .border(
                                1.dp,
                                if (isActive) p.pineDeep else Color.White.copy(alpha = 0.75f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectBar(idx) }
                            .padding(bottom = 8.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Text(
                            label,
                            fontSize = 10.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = if (isActive) Color.White else p.pineMuted,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Exact Reference Screen 3 Deep-Pine Switch ("Sound" toggle).
 */
@Composable
fun PineSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val p = LocalHypePalette.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = p.pineDeep,
            checkedBorderColor = p.pineDeep,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = p.pineMuted.copy(alpha = 0.35f),
            uncheckedBorderColor = Color.White.copy(alpha = 0.6f)
        )
    )
}

@Composable
fun HypeDiamondMark(size: Dp = 14.dp, color: Color = LocalHypePalette.current.accentWarm) {
    Box(
        modifier = Modifier
            .size(size)
            .rotate(45f)
            .clip(RoundedCornerShape(3.dp))
            .background(color)
    )
}

@Composable
fun HypeTileIcon(
    icon: ImageVector,
    tint: TileTint,
    size: Dp = 42.dp
) {
    val p = LocalHypePalette.current
    val (bg, fg) = when (tint) {
        TileTint.KUNING -> Color.White to p.accentWarm
        TileTint.BIRU -> Color.White to p.pineDeep
        TileTint.HIJAU -> Color.White to p.hijau
        TileTint.KORAL -> Color.White to p.ubinKoralFg
        TileTint.ABU -> Color.White.copy(alpha = 0.75f) to p.pineDeep
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(size * 0.48f))
    }
}

@Composable
fun HypePrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    large: Boolean = false,
    onClick: () -> Unit
) {
    val p = LocalHypePalette.current
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = if (large) 54.dp else 48.dp),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = p.pineDeep,
            contentColor = Color.White,
            disabledContainerColor = p.pineMuted.copy(alpha = 0.35f),
            disabledContentColor = Color.White.copy(alpha = 0.65f)
        )
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (large) 15.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun HypeSecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val p = LocalHypePalette.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, p.glassCardBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.White.copy(alpha = 0.78f),
            contentColor = p.pineDeep
        )
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Signature Floating Deep-Pine Capsule Bottom Navigation Bar matching all 3 reference screens.
 * - Floating dark pine pill (`#092726`) suspended cleanly over the frosted canvas
 * - Active tab expands smoothly into a pure white capsule with icon + label
 * - Inactive tabs sit inside crisp pure white circular medallions
 */
@Composable
fun HypeBottomNavBar(
    activeTab: MainTab,
    onSelect: (MainTab) -> Unit,
    onOpenAiFab: () -> Unit,
    mcpActive: Boolean
) {
    val p = LocalHypePalette.current
    val navTabs = listOf(
        Triple(MainTab.BERANDA, "Beranda", Icons.Rounded.Home),
        Triple(MainTab.TEMPLATE, "Template", Icons.Rounded.Dashboard),
        Triple(MainTab.IDE, "Ide", Icons.Rounded.BarChart),
        Triple(MainTab.SETELAN, "Profil", Icons.Rounded.Person)
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .shadow(16.dp, RoundedCornerShape(36.dp), ambientColor = Color.Black.copy(alpha = 0.35f))
                .clip(RoundedCornerShape(36.dp))
                .background(p.navCapsuleBg)
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(36.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val circleSize = 50.dp
            val expandedWidth = (maxWidth - circleSize * 3 - 24.dp).coerceIn(114.dp, 152.dp)

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                navTabs.forEach { (tab, label, icon) ->
                    val selected = activeTab == tab || (activeTab == MainTab.KLIP && tab == MainTab.BERANDA)
                    val pillWidth by animateDpAsState(
                        targetValue = if (selected) expandedWidth else circleSize,
                        animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing),
                        label = "navPillWidth_${tab.id}"
                    )
                    // Only reveal label once the capsule has smoothly opened wide enough — zero text clipping!
                    val revealStart = circleSize + 42.dp
                    val revealSpan = (expandedWidth - revealStart).coerceAtLeast(1.dp)
                    val labelAlpha = ((pillWidth - revealStart) / revealSpan).coerceIn(0f, 1f)

                    Box(
                        modifier = Modifier
                            .width(pillWidth)
                            .height(circleSize)
                            .clip(RoundedCornerShape(25.dp))
                            .background(p.navButtonBg)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(tab) },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                icon,
                                contentDescription = label,
                                tint = p.navButtonFg,
                                modifier = Modifier.size(22.dp)
                            )
                            if (labelAlpha > 0.02f) {
                                Spacer(Modifier.width((6.dp * labelAlpha)))
                                Text(
                                    text = label,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = p.navButtonFg,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.graphicsLayer { alpha = labelAlpha }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Isolated Hybrid Multi-Style Template & Motion Runner.
 * Renders authentic procedural previews for all adapted skills:
 * Papercraft (`pc_`), Shotcraft (`sc_`), Bedah Video (`rea_`), Kurzgesagt (`kz_`),
 * Dan Koe (`dk_`), Growth Graph (`gr_`), Map Route (`mr_`), 3D Breakdown (`bd_`),
 * Storytime Toon (`st_`), Stick-Figure (`sf_`), Zack 3D (`zf_`), Low-Poly/Voxel (`lp_`/`mc_`),
 * Manim Math (`mn_`), Riso Print (`rs_`), plus bundled OpenMotion/GSAP templates.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HypeTemplateRunnerWebView(
    templateId: String,
    titleText: String,
    bgHex: String,
    accentHex: String,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    replaySeed: Int = 0,
    subtitleText: String = "",
    presenterImageDataUrl: String? = null
) {
    val ctx = LocalContext.current
    fun escapeJs(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    val safeTitle = escapeJs(titleText)
    val safeSubtitle = escapeJs(subtitleText)
    val safeMediaUrl = presenterImageDataUrl?.replace("'", "") ?: ""

    // 1) Authentic 12 Studio HyperFrames (`assets/template/studio/<id>/index.html`)
    val studioPreview = remember(templateId, replaySeed) {
        runCatching {
            val rawHtml = ctx.assets.open("template/studio/$templateId/index.html").bufferedReader().use { it.readText() }
            val driver = """
                <script>
                  (function(){
                    var playing = true, simTime = 0, lastTs = 0;
                    function fitStage(){
                      var vw = Math.max(window.innerWidth || 320, 1);
                      var vh = Math.max(window.innerHeight || 200, 1);
                      var comp = document.querySelector('[data-composition-id]');
                      var cw = Number(comp && comp.getAttribute('data-width')) || 1920;
                      var ch = Number(comp && comp.getAttribute('data-height')) || 1080;
                      var s = Math.min(vw / cw, vh / ch);
                      var ox = (vw - cw * s) / 2, oy = (vh - ch * s) / 2;
                      document.documentElement.style.background = '#090b10';
                      document.body.style.transformOrigin = '0 0';
                      document.body.style.transform = 'translate(' + ox + 'px,' + oy + 'px) scale(' + s + ')';
                    }
                    window.__setPlaying = function(v){ playing = !!v; };
                    window.__replay = function(){ simTime = 0; playing = true; };
                    function loop(now){
                      fitStage();
                      if (!lastTs) lastTs = now;
                      var dt = Math.min(0.1, (now - lastTs) / 1000);
                      lastTs = now;
                      if (playing) simTime += dt;
                      var tls = window.__timelines || {};
                      for (var k in tls) {
                        var tl = tls[k];
                        if (tl && typeof tl.duration === 'function' && typeof tl.seek === 'function') {
                          var d = Math.max(2, tl.duration());
                          tl.seek(simTime % d, false);
                        }
                      }
                      requestAnimationFrame(loop);
                    }
                    requestAnimationFrame(loop);
                  })();
                </script>
            """.trimIndent()
            val injected = if (rawHtml.contains("</body>", ignoreCase = true)) {
                rawHtml.replace("</body>", "$driver\n</body>", ignoreCase = true)
            } else {
                rawHtml + driver
            }
            "file:///android_asset/template/studio/$templateId/" to injected
        }.getOrNull()
    }

    // 2) Authentic 274 OpenMotion templates (`assets/template/t/<id>.json` + `umum.js` + `s/<adegan>.js`)
    val bundledPreview = remember(templateId, safeTitle, accentHex, replaySeed) {
        if (studioPreview != null) return@remember null
        runCatching {
            val tplRaw = ctx.assets.open("template/t/$templateId.json").bufferedReader().use { it.readText() }
            val tplObj = org.json.JSONObject(tplRaw)
            val cfgObj = tplObj.optJSONObject("config") ?: return@runCatching null
            val adegan = tplObj.optString("adegan")
            if (adegan.isBlank()) return@runCatching null
            val umumJs = ctx.assets.open("template/umum.js").bufferedReader().use { it.readText() }
            val sceneJs = ctx.assets.open("template/s/$adegan.js").bufferedReader().use { it.readText() }
            val rawHtml = """
            <!doctype html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
              *{box-sizing:border-box;margin:0;padding:0;}
              html,body{width:100vw;height:100vh;overflow:hidden;background:#000;}
              canvas{display:block;width:100vw;height:100vh;}
              #bar{position:fixed;left:0;right:0;bottom:0;height:4px;background:rgba(255,255,255,0.2);}
              #fill{height:100%;width:0%;background:#F39237;}
            </style>
            </head>
            <body>
              <canvas id="c"></canvas>
              <div id="bar"><div id="fill"></div></div>
              <script>
                const CONFIG = $cfgObj;
                $umumJs
                $sceneJs
                P.title = "$safeTitle" || CONFIG.demoTitle || "";
                if ("$accentHex" && "$accentHex".startsWith("#")) { P.accent = "$accentHex"; }
                const fillEl = document.getElementById('fill');
                fillEl.style.background = P.accent || '#F39237';
                let lastW = 0, lastH = 0, playing = true, simTime = 0, lastTs = 0;
                const dur = Math.max(3, Number(CONFIG.duration) || 10);
                const startOffset = (CONFIG.actionRange && CONFIG.actionRange.length > 0) ? Number(CONFIG.actionRange[0]) || 0 : 0;
                window.__setPlaying = function(v){ playing = !!v; };
                window.__replay = function(){ simTime = 0; playing = true; };
                function syncCanvas(){
                  const dpr = Math.min(window.devicePixelRatio || 1, 2);
                  const w = Math.max(2, Math.floor((canvas.clientWidth || window.innerWidth || 360) * dpr));
                  const h = Math.max(2, Math.floor((canvas.clientHeight || window.innerHeight || 220) * dpr));
                  if (w !== lastW || h !== lastH) { canvas.width = w; canvas.height = h; lastW = w; lastH = h; }
                }
                function tick(now){
                  syncCanvas();
                  if (!lastTs) lastTs = now;
                  const dt = Math.min(0.1, (now - lastTs) / 1000);
                  lastTs = now;
                  if (playing) simTime = (simTime + dt) % dur;
                  const t = (startOffset + simTime) % dur;
                  try { renderAt(t); } catch(e) {}
                  fillEl.style.width = ((simTime / dur) * 100).toFixed(1) + '%';
                  requestAnimationFrame(tick);
                }
                requestAnimationFrame(tick);
              </script>
            </body>
            </html>
            """.trimIndent()
            "file:///android_asset/" to rawHtml
        }.getOrNull()
    }

    val engineKey = when {
        templateId == "pr-kinetik" || templateId.startsWith("pr-") -> "presenter"
        templateId == "pc_origami_card" -> "papercraft_card"
        templateId.startsWith("pc_") -> "papercraft"
        templateId == "sc_bento_reveal" -> "shotcraft_bento"
        templateId == "sc_spotlight_hero" -> "shotcraft_spotlight"
        templateId.startsWith("sc_") -> "shotcraft"
        templateId.startsWith("rea_") -> "reavideo"
        templateId.startsWith("kz_") -> "kurzgesagt"
        templateId == "dk_minimal_steps" -> "dankoe_steps"
        templateId.startsWith("dk_") -> "dankoe"
        templateId.startsWith("gr_") -> "graph"
        templateId.startsWith("mr_") -> "maproute"
        templateId.startsWith("bd_") -> "breakdown"
        templateId.startsWith("st_") -> "storytime"
        templateId.startsWith("sf_") -> "stick"
        templateId.startsWith("zf_") -> "zack3d"
        templateId.startsWith("lp_") -> "lowpoly"
        templateId.startsWith("mc_") -> "voxel"
        templateId.startsWith("mn_") -> "manim"
        templateId.startsWith("rs_") -> "riso"
        else -> "kinetic"
    }

    val fallbackHtml = """
        <!doctype html>
        <html>
        <head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
          *{box-sizing:border-box;margin:0;padding:0;}
          html,body{width:100vw;height:100vh;overflow:hidden;background:${bgHex};font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;}
          canvas{display:block;width:100vw;height:100vh;}
          #bar{position:fixed;left:0;right:0;bottom:0;height:4px;background:rgba(0,0,0,0.18);}
          #fill{height:100%;width:0%;background:${accentHex};}
        </style>
        </head>
        <body>
          <canvas id="c"></canvas>
          <div id="bar"><div id="fill"></div></div>
          <script>
            const ENGINE = '${engineKey}';
            const TITLE = '${safeTitle}';
            const SUBTITLE = '${safeSubtitle}';
            const MEDIA_URL = '${safeMediaUrl}';
            const BG = '${bgHex}';
            const ACC = '${accentHex}';
            const TPL = '${templateId}';
            let presenterImg = null;
            if (MEDIA_URL) {
              presenterImg = new Image();
              presenterImg.src = MEDIA_URL;
            }
            const c = document.getElementById('c');
            const ctx = c.getContext('2d');
            const fillEl = document.getElementById('fill');
            let cssW = 360, cssH = 220, dpr = 1, playing = true, simTime = 0, lastTs = 0;
            const DUR = 6.0;
            window.__setPlaying = function(v){ playing = !!v; };
            window.__replay = function(){ simTime = 0; playing = true; };
            function syncSize(){
              dpr = Math.min(window.devicePixelRatio || 1, 2);
              const w = Math.max(100, c.clientWidth || window.innerWidth || 360);
              const h = Math.max(80, c.clientHeight || window.innerHeight || 220);
              const pw = Math.floor(w * dpr), ph = Math.floor(h * dpr);
              if (c.width !== pw || c.height !== ph) { c.width = pw; c.height = ph; }
              cssW = w; cssH = h;
              ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
            }
            function easeOut(x){ return 1 - Math.pow(1 - Math.max(0, Math.min(1, x)), 3); }
            function draw(now){
              syncSize();
              if (!lastTs) lastTs = now;
              const dt = Math.min(0.1, (now - lastTs) / 1000);
              lastTs = now;
              if (playing) simTime = (simTime + dt) % DUR;
              const t = simTime, w = cssW, h = cssH, cx = w/2, cy = h/2;
              fillEl.style.width = ((t / DUR) * 100).toFixed(1) + '%';
              ctx.clearRect(0,0,w,h);
              ctx.fillStyle = BG; ctx.fillRect(0,0,w,h);

              if (ENGINE === 'presenter') {
                // Dark futuristic tech presenter stage matching pr-kinetik (left kinetic typography + right framed presenter viewport)
                ctx.fillStyle = '#050607'; ctx.fillRect(0, 0, w, h);
                const g = ctx.createRadialGradient(w*0.28, h*0.52, 10, w*0.28, h*0.52, w*0.55);
                g.addColorStop(0, 'rgba(125,178,255,0.16)'); g.addColorStop(1, 'transparent');
                ctx.fillStyle = g; ctx.fillRect(0, 0, w, h);

                const intro = easeOut(Math.min(1, t / 0.75));
                // Top HUD bar
                ctx.fillStyle = 'rgba(233,236,239,0.52)'; ctx.font = '600 9px monospace'; ctx.textAlign = 'left';
                ctx.fillText('Belajar ' + (TITLE || 'prompt').toLowerCase().slice(0,16), 14, 18);
                const secInt = Math.floor(t);
                const tc = '00:00:0' + secInt + ':00';
                ctx.textAlign = 'right'; ctx.fillText(tc, w - 14, 18);

                // Left column: PELAJARAN 01 + huge keyword + wrapped explanation + hairline
                const leftX = 22;
                const leftW = w * 0.50;
                ctx.textAlign = 'left';
                ctx.fillStyle = '#7DB2FF'; ctx.font = '700 9px monospace';
                ctx.fillText('PELAJARAN 01', leftX, h * 0.27);
                ctx.fillStyle = '#F8FAFC'; ctx.font = '800 ' + Math.round(Math.min(28, h*0.145)) + 'px sans-serif';
                ctx.fillText((TITLE || 'Prompt').slice(0, 18), leftX, h * 0.44 + (1 - intro) * 10);

                const sub = SUBTITLE || 'Perintah singkat yang memberi tahu AI apa yang kamu mau';
                ctx.fillStyle = 'rgba(226,232,240,0.88)'; ctx.font = '500 10.5px sans-serif';
                const words = sub.split(/\s+/);
                let line = '', ly = h * 0.57;
                for (let i = 0; i < words.length; i++) {
                  const test = line ? (line + ' ' + words[i]) : words[i];
                  if (ctx.measureText(test).width > leftW && line) {
                    ctx.fillText(line, leftX, ly);
                    line = words[i];
                    ly += 14;
                    if (ly > h * 0.80) break;
                  } else { line = test; }
                }
                if (line && ly <= h * 0.84) ctx.fillText(line, leftX, ly);

                ctx.fillStyle = 'rgba(125,178,255,0.45)';
                ctx.fillRect(leftX, h * 0.80, leftW * 0.55 * intro, 1.8);

                // Right column: Framed presenter viewport (warm silhouette OR user's real picked photo/video frame)
                const fx = w * 0.60, fy = h * 0.14, fw = w * 0.34, fh = h * 0.74;
                ctx.save();
                ctx.beginPath(); ctx.roundRect(fx, fy, fw, fh, 6); ctx.clip();
                if (presenterImg && presenterImg.complete && presenterImg.naturalWidth > 0) {
                  const sc = Math.max(fw / presenterImg.naturalWidth, fh / presenterImg.naturalHeight);
                  const dw = presenterImg.naturalWidth * sc, dh = presenterImg.naturalHeight * sc;
                  ctx.drawImage(presenterImg, fx + (fw - dw) / 2, fy + (fh - dh) / 2, dw, dh);
                } else {
                  const sg = ctx.createLinearGradient(fx, fy, fx, fy + fh);
                  sg.addColorStop(0, '#B94A22'); sg.addColorStop(0.55, '#E77B38'); sg.addColorStop(1, '#3A1C16');
                  ctx.fillStyle = sg; ctx.fillRect(fx, fy, fw, fh);
                  // Horizon glow + silhouette figure
                  ctx.fillStyle = 'rgba(255,236,200,0.45)';
                  ctx.fillRect(fx, fy + fh * 0.44, fw, fh * 0.12);
                  const pcx = fx + fw * 0.5, pcy = fy + fh * 0.62;
                  ctx.fillStyle = '#141114';
                  ctx.beginPath(); ctx.arc(pcx, pcy - fh * 0.16, fw * 0.12, 0, Math.PI * 2); ctx.fill();
                  ctx.beginPath(); ctx.roundRect(pcx - fw * 0.14, pcy - fh * 0.06, fw * 0.28, fh * 0.34, 8); ctx.fill();
                }
                ctx.restore();
                // Corner reticle ticks around presenter box
                ctx.strokeStyle = 'rgba(233,236,239,0.65)'; ctx.lineWidth = 1.4;
                const b = 8;
                ctx.beginPath();
                ctx.moveTo(fx-3, fy+b); ctx.lineTo(fx-3, fy-3); ctx.lineTo(fx+b, fy-3);
                ctx.moveTo(fx+fw-b, fy-3); ctx.lineTo(fx+fw+3, fy-3); ctx.lineTo(fx+fw+3, fy+b);
                ctx.moveTo(fx-3, fy+fh-b); ctx.lineTo(fx-3, fy+fh+3); ctx.lineTo(fx+b, fy+fh+3);
                ctx.moveTo(fx+fw-b, fy+fh+3); ctx.lineTo(fx+fw+3, fy+fh+3); ctx.lineTo(fx+fw+3, fy+fh-b);
                ctx.stroke();
              } else if (ENGINE === 'papercraft') {
                // Layered matte cardstock pop-up folds with soft cast shadows & cut edges
                ctx.fillStyle = '#EAE0CE';
                for (let y=0; y<h; y+=14) { ctx.fillRect(0,y,w,1); }
                const fold = easeOut(Math.min(1, t/1.1));
                ctx.save();
                ctx.translate(cx, cy + 20);
                // Cast shadow
                ctx.fillStyle = 'rgba(42,30,18,0.18)';
                ctx.beginPath(); ctx.ellipse(0, 38, 92*fold, 16*fold, 0, 0, Math.PI*2); ctx.fill();
                // Back folded mountain cardstock
                ctx.fillStyle = '#2B6F6C';
                ctx.beginPath();
                ctx.moveTo(-84, 30); ctx.lineTo(-28, 30 - 78*fold); ctx.lineTo(36, 30); ctx.closePath(); ctx.fill();
                ctx.strokeStyle = 'rgba(255,255,255,0.65)'; ctx.lineWidth = 1.5; ctx.stroke();
                // Front hinged pop-up card
                const ch = 64 * fold;
                ctx.fillStyle = '#FFFDF7';
                ctx.strokeStyle = '#3B2F2F'; ctx.lineWidth = 1.4;
                ctx.fillRect(-72, 22 - ch, 144, ch); ctx.strokeRect(-72, 22 - ch, 144, ch);
                // Accent terracotta tab
                ctx.fillStyle = ACC;
                ctx.fillRect(-58, 22 - ch + 10, 44, 12);
                ctx.fillStyle = '#1E1B18'; ctx.font = '800 16px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.slice(0,22), 0, 22 - ch/2 + 12);
                ctx.restore();
              } else if (ENGINE === 'shotcraft') {
                // Ink Press / Bento / Spotlight kinetic cards synced to 120 BPM
                const beat = (t * 2) % 1;
                const g = ctx.createRadialGradient(cx, cy*0.6, 8, cx, cy, Math.max(w,h)*0.7);
                g.addColorStop(0, ACC + '33'); g.addColorStop(1, 'transparent');
                ctx.fillStyle = g; ctx.fillRect(0,0,w,h);
                const cards = 3;
                for (let i=0; i<cards; i++){
                  const p = easeOut((t - i*0.28)/0.65);
                  const cw = Math.min(220, w*0.74), ch = 36;
                  const y = cy - 52 + i*44 + (1-p)*26;
                  ctx.globalAlpha = p;
                  ctx.fillStyle = i===0 ? ACC : 'rgba(255,255,255,0.12)';
                  ctx.beginPath(); ctx.roundRect(cx - cw/2, y, cw, ch, 10); ctx.fill();
                  ctx.fillStyle = i===0 ? '#092726' : '#FFFFFF';
                  ctx.font = i===0 ? '800 14px sans-serif' : '600 12px sans-serif';
                  ctx.textAlign = 'center';
                  ctx.fillText(i===0 ? TITLE.slice(0,22) : (i===1 ? 'SHOTCRAFT • 120 BPM SYNC' : 'SPRING KINETIC MOTION'), cx, y + 23);
                }
                ctx.globalAlpha = 1;
                ctx.fillStyle = ACC; ctx.beginPath(); ctx.arc(w-20, 20, 4 + (1-beat)*3, 0, Math.PI*2); ctx.fill();
              } else if (ENGINE === 'kurzgesagt') {
                // Flat-vector glowing crescent planet + twinkling stars + pill tag
                for (let i=0;i<24;i++){
                  const sx = ((i*73)%100)/100*w, sy = ((i*41)%100)/100*h;
                  ctx.fillStyle = 'rgba(255,255,255,' + (0.25 + 0.6*Math.abs(Math.sin(t*2+i))) + ')';
                  ctx.beginPath(); ctx.arc(sx, sy, (i%3===0)?2.2:1.2, 0, Math.PI*2); ctx.fill();
                }
                const r = Math.min(w,h)*0.22;
                const glow = ctx.createRadialGradient(cx, cy-8, r*0.8, cx, cy-8, r*1.7);
                glow.addColorStop(0, ACC + '66'); glow.addColorStop(1, 'transparent');
                ctx.fillStyle = glow; ctx.beginPath(); ctx.arc(cx, cy-8, r*1.7, 0, Math.PI*2); ctx.fill();
                ctx.fillStyle = ACC; ctx.beginPath(); ctx.arc(cx, cy-8, r, 0, Math.PI*2); ctx.fill();
                ctx.fillStyle = 'rgba(12,10,36,0.45)'; ctx.beginPath(); ctx.arc(cx+r*0.28, cy-6, r*0.92, 0, Math.PI*2); ctx.fill();
                ctx.fillStyle = '#FACC15'; ctx.beginPath(); ctx.roundRect(cx-68, h-46, 136, 26, 999); ctx.fill();
                ctx.fillStyle = '#13103A'; ctx.font = '800 12px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.slice(0,18), cx, h-29);
              } else if (ENGINE === 'dankoe') {
                // Minimal B&W branching hairline tree + moving white dot + lowercase text
                ctx.strokeStyle = 'rgba(255,255,255,0.82)'; ctx.lineWidth = 1.4;
                const p = easeOut(t / 2.2);
                const sy = h - 36, midY = cy + 8;
                ctx.beginPath(); ctx.moveTo(cx, sy); ctx.lineTo(cx, sy - (sy - midY)*p); ctx.stroke();
                if (p > 0.5) {
                  const b = easeOut((p-0.5)*2);
                  ctx.beginPath(); ctx.moveTo(cx, midY); ctx.lineTo(cx - 52*b, midY - 46*b);
                  ctx.moveTo(cx, midY); ctx.lineTo(cx + 52*b, midY - 46*b); ctx.stroke();
                  ctx.fillStyle = '#FFFFFF';
                  ctx.beginPath(); ctx.arc(cx - 52*b, midY - 46*b, 3.5, 0, Math.PI*2);
                  ctx.arc(cx + 52*b, midY - 46*b, 3.5, 0, Math.PI*2); ctx.fill();
                }
                ctx.fillStyle = '#FFFFFF'; ctx.beginPath(); ctx.arc(cx, sy - (sy - midY)*p, 4.5, 0, Math.PI*2); ctx.fill();
                ctx.font = '400 14px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.toLowerCase().slice(0,26), cx, 32);
              } else if (ENGINE === 'graph') {
                // Smooth drawing line graph + live counting big stat
                const p = easeOut(Math.min(1, t / 2.4));
                const num = Math.floor(p * 100);
                ctx.fillStyle = ACC; ctx.font = '800 34px sans-serif'; ctx.textAlign = 'left';
                ctx.fillText(num + 'K', 22, 48);
                ctx.font = '600 11px sans-serif'; ctx.fillStyle = '#64748B';
                ctx.fillText(TITLE.slice(0,24), 22, 66);
                ctx.strokeStyle = ACC; ctx.lineWidth = 3.2; ctx.lineCap = 'round';
                ctx.beginPath();
                const steps = Math.max(2, Math.floor(p * 40));
                for (let i=0;i<=steps;i++){
                  const f = i/40;
                  const x = 22 + f*(w-44);
                  const y = (h-26) - Math.pow(f, 1.8)*(h-98) - Math.sin(f*8)*5;
                  if (i===0) ctx.moveTo(x,y); else ctx.lineTo(x,y);
                }
                ctx.stroke();
              } else if (ENGINE === 'maproute') {
                // White city map blocks + drawing colored route + red pin drop
                ctx.fillStyle = '#E2E8F0';
                for (let gx=16; gx<w-16; gx+=38) for (let gy=18; gy<h-18; gy+=30) { ctx.fillRect(gx, gy, 24, 18); }
                const p = easeOut(Math.min(1, t/2.0));
                ctx.strokeStyle = ACC; ctx.lineWidth = 4; ctx.lineCap = 'round';
                ctx.beginPath(); ctx.moveTo(30, h-28);
                ctx.lineTo(30 + (cx-30)*Math.min(1,p*2), h-28);
                if (p > 0.5) ctx.lineTo(cx + (w-42-cx)*((p-0.5)*2), h-28 - (h-68)*((p-0.5)*2));
                ctx.stroke();
                const pinY = 40 - Math.abs(Math.sin(t*4))*6;
                ctx.fillStyle = ACC; ctx.beginPath(); ctx.arc(w-42, pinY, 9, 0, Math.PI*2); ctx.fill();
                ctx.fillStyle = '#0F172A'; ctx.beginPath(); ctx.roundRect(14, 14, 130, 26, 8); ctx.fill();
                ctx.fillStyle = '#FFFFFF'; ctx.font = '700 11px sans-serif'; ctx.fillText('ETA 4 min • ' + TITLE.slice(0,10), 22, 31);
              } else if (ENGINE === 'breakdown') {
                // 3D Exploded device layers with leader lines
                const sep = easeOut(Math.min(1, t/1.5)) * 22;
                const names = ['GLASS', 'OLED', 'FRAME', 'CHIP'];
                for (let i=0;i<4;i++){
                  const ly = cy - 42 + i*(14 + sep*0.65);
                  ctx.fillStyle = i===0 ? 'rgba(56,189,248,0.28)' : (i===3 ? ACC : 'rgba(255,255,255,0.16)');
                  ctx.strokeStyle = ACC; ctx.lineWidth = 1.2;
                  ctx.beginPath(); ctx.moveTo(cx, ly-14); ctx.lineTo(cx+54, ly); ctx.lineTo(cx, ly+14); ctx.lineTo(cx-54, ly); ctx.closePath();
                  ctx.fill(); ctx.stroke();
                  ctx.fillStyle = '#E2E8F0'; ctx.font = '700 9px monospace'; ctx.textAlign = 'left';
                  ctx.fillText('— ' + names[i], cx + 58, ly + 3);
                }
              } else if (ENGINE === 'manim') {
                // Manim dark grid + animated sine wave + crisp formula
                ctx.strokeStyle = 'rgba(96,165,250,0.15)'; ctx.lineWidth = 1;
                for (let x=0;x<w;x+=24){ ctx.beginPath(); ctx.moveTo(x,0); ctx.lineTo(x,h); ctx.stroke(); }
                for (let y=0;y<h;y+=24){ ctx.beginPath(); ctx.moveTo(0,y); ctx.lineTo(w,y); ctx.stroke(); }
                ctx.strokeStyle = ACC; ctx.lineWidth = 2.6;
                ctx.beginPath();
                const lim = Math.min(1, t/2.2);
                for (let i=0;i<=60*lim;i++){
                  const x = 18 + (i/60)*(w-36);
                  const y = cy + Math.sin(i*0.22 + t*2)*26;
                  if (i===0) ctx.moveTo(x,y); else ctx.lineTo(x,y);
                }
                ctx.stroke();
                ctx.fillStyle = '#FACC15'; ctx.font = '700 14px monospace'; ctx.textAlign = 'center';
                ctx.fillText('f(t) = sin(ωt) • ' + TITLE.slice(0,14), cx, 32);
              } else if (ENGINE === 'storytime' || ENGINE === 'stick') {
                // Thick-outline cel-shaded cartoon head + blinking eyes + comic caption
                ctx.fillStyle = '#FFFFFF'; ctx.strokeStyle = '#0F172A'; ctx.lineWidth = 4;
                const bob = Math.sin(t*5)*3;
                ctx.beginPath(); ctx.arc(cx, cy - 10 + bob, 32, 0, Math.PI*2); ctx.fill(); ctx.stroke();
                if (ENGINE === 'storytime') {
                  // Yellow knit beanie accent
                  ctx.fillStyle = ACC;
                  ctx.beginPath(); ctx.arc(cx, cy - 22 + bob, 28, Math.PI, 0); ctx.closePath(); ctx.fill(); ctx.stroke();
                }
                const blink = (t % 3.2) > 3.05;
                ctx.fillStyle = '#0F172A';
                if (blink) { ctx.fillRect(cx-14, cy-10+bob, 8, 2); ctx.fillRect(cx+6, cy-10+bob, 8, 2); }
                else { ctx.beginPath(); ctx.arc(cx-10, cy-10+bob, 3.8, 0, Math.PI*2); ctx.arc(cx+10, cy-10+bob, 3.8, 0, Math.PI*2); ctx.fill(); }
                ctx.fillStyle = '#0F172A'; ctx.font = '900 15px sans-serif'; ctx.textAlign = 'center';
                ctx.strokeStyle = '#000'; ctx.lineWidth = 4; ctx.strokeText(TITLE.slice(0,22), cx, h-20);
                ctx.fillStyle = '#FFFFFF'; ctx.fillText(TITLE.slice(0,22), cx, h-20);
              } else if (ENGINE === 'voxel') {
                // Dropping voxel blocks with bounce
                const cols = ['#4ADE80','#22C55E','#A16207','#FACC15','#38BDF8'];
                for (let i=0;i<5;i++){
                  const p = easeOut((t - i*0.18)/0.55);
                  const bx = cx - 72 + i*30, by = cy + 12 - (1-p)*70;
                  ctx.fillStyle = cols[i]; ctx.fillRect(bx, by, 24, 24);
                  ctx.strokeStyle = '#000'; ctx.lineWidth = 2; ctx.strokeRect(bx, by, 24, 24);
                }
                ctx.fillStyle = ACC; ctx.font = '800 15px monospace'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.toUpperCase().slice(0,20), cx, h-22);
              } else if (ENGINE === 'reavideo') {
                // Shot-by-Shot VIDEO.md HUD overlay
                ctx.strokeStyle = ACC; ctx.lineWidth = 1.5; ctx.strokeRect(14, 14, w-28, h-28);
                ctx.fillStyle = ACC; ctx.font = '700 10px monospace'; ctx.textAlign = 'left';
                ctx.fillText('VIDEO.md • SHOT #0' + (1 + (Math.floor(t)%4)) + ' [CODE_MOTION]', 24, 34);
                ctx.fillStyle = '#FFFFFF'; ctx.font = '800 17px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.slice(0,22), cx, cy + 4);
                ctx.fillStyle = 'rgba(255,255,255,0.2)'; ctx.fillRect(24, h-32, w-48, 6);
                ctx.fillStyle = ACC; ctx.fillRect(24, h-32, (w-48)*(t/6.0), 6);
              } else if (ENGINE === 'zack3d') {
                // Blue 3D studio sky + slow-motion impact sphere + red force shockwave ripples
                const grd = ctx.createLinearGradient(0, 0, 0, h);
                grd.addColorStop(0, '#0284C7'); grd.addColorStop(1, '#1E3A8A');
                ctx.fillStyle = grd; ctx.fillRect(0, 0, w, h);
                const hit = (t % 2.4) / 2.4;
                for (let k=0; k<3; k++){
                  const r = ((hit + k*0.25) % 1) * 95;
                  ctx.strokeStyle = 'rgba(239,68,68,' + (1 - r/95) + ')';
                  ctx.lineWidth = 3.5;
                  ctx.beginPath(); ctx.arc(cx, cy, r, 0, Math.PI*2); ctx.stroke();
                }
                ctx.fillStyle = '#FFFFFF'; ctx.beginPath(); ctx.arc(cx, cy, 22, 0, Math.PI*2); ctx.fill();
                ctx.fillStyle = '#FACC15'; ctx.font = '900 16px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.toUpperCase().slice(0,22), cx, h - 22);
              } else if (ENGINE === 'riso') {
                // Risograph cream paper + halftone dots + dual-ink offset geometry
                ctx.fillStyle = '#F8F3E6'; ctx.fillRect(0, 0, w, h);
                ctx.fillStyle = 'rgba(15,23,42,0.08)';
                for (let gx=10; gx<w; gx+=14) for (let gy=10; gy<h; gy+=14) { ctx.beginPath(); ctx.arc(gx, gy, 1.3, 0, Math.PI*2); ctx.fill(); }
                const s = easeOut(Math.min(1, t/1.0));
                ctx.fillStyle = ACC + 'CC'; ctx.beginPath(); ctx.arc(cx - 28*s, cy - 6, 38*s, 0, Math.PI*2); ctx.fill();
                ctx.fillStyle = '#1D4ED8BB'; ctx.fillRect(cx - 8, cy - 34, 62*s, 56*s);
                ctx.fillStyle = '#0F172A'; ctx.font = '900 18px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.slice(0,22), cx, h - 22);
              } else if (ENGINE === 'papercraft_card') {
                const open = easeOut(Math.min(1, t/1.2));
                ctx.save(); ctx.translate(cx, cy);
                const pw = 66 * open;
                ctx.fillStyle = 'rgba(0,0,0,0.14)'; ctx.fillRect(-pw-36, 42, (pw+36)*2, 10);
                ctx.fillStyle = '#EDE4D3'; ctx.fillRect(-38 - pw, -48, pw, 92);
                ctx.fillStyle = '#FFFDF8'; ctx.fillRect(-38, -52, 76, 98);
                ctx.fillStyle = '#E5DAC6'; ctx.fillRect(38, -48, pw, 92);
                ctx.strokeStyle = '#3B2F2F'; ctx.lineWidth = 1.5; ctx.strokeRect(-38, -52, 76, 98);
                ctx.fillStyle = ACC; ctx.beginPath(); ctx.arc(0, -14, 16*open, 0, Math.PI*2); ctx.fill();
                ctx.fillStyle = '#1E1B18'; ctx.font = '800 13px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.slice(0,18), 0, 26);
                ctx.restore();
              } else if (ENGINE === 'shotcraft_bento') {
                const cells = [[-96,-52,90,48],[-2,-52,98,48],[-96,2,126,50],[36,2,60,50]];
                cells.forEach((b,i)=>{
                  const p = easeOut((t - i*0.2)/0.55);
                  ctx.save(); ctx.globalAlpha = p;
                  ctx.fillStyle = i===0 ? ACC : 'rgba(255,255,255,0.14)';
                  ctx.beginPath(); ctx.roundRect(cx+b[0], cy+b[1]+(1-p)*18, b[2], b[3], 10); ctx.fill();
                  ctx.fillStyle = i===0 ? '#092726' : '#FFF'; ctx.font = '700 11px sans-serif'; ctx.textAlign = 'center';
                  ctx.fillText(i===0 ? TITLE.slice(0,12) : ['120 BPM','SPRING','EXPORT'][i-1], cx+b[0]+b[2]/2, cy+b[1]+b[3]/2+4+(1-p)*18);
                  ctx.restore();
                });
              } else if (ENGINE === 'shotcraft_spotlight') {
                const sweep = Math.sin(t*1.6)*60;
                const g = ctx.createRadialGradient(cx+sweep, 10, 8, cx, cy, h*0.95);
                g.addColorStop(0, ACC + '66'); g.addColorStop(1, 'transparent');
                ctx.fillStyle = g; ctx.fillRect(0,0,w,h);
                const p = easeOut(Math.min(1, t/0.8));
                ctx.fillStyle = 'rgba(255,255,255,0.14)'; ctx.strokeStyle = ACC; ctx.lineWidth = 2;
                ctx.beginPath(); ctx.roundRect(cx-95, cy-40+(1-p)*20, 190, 80, 16); ctx.fill(); ctx.stroke();
                ctx.fillStyle = '#FFF'; ctx.font = '800 17px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TITLE.slice(0,20), cx, cy+6+(1-p)*20);
              } else if (ENGINE === 'dankoe_steps') {
                ctx.fillStyle = '#050507'; ctx.fillRect(0,0,w,h);
                const prog = Math.min(1, t/2.4);
                ctx.strokeStyle = '#FFF'; ctx.lineWidth = 1.5;
                for (let i=0;i<5;i++) ctx.strokeRect(cx - 90 + i*38, h - 38 - i*22, 34, 16);
                const step = Math.min(4, Math.floor(prog*5)), frac = (prog*5) - step;
                ctx.fillStyle = '#FFF'; ctx.beginPath(); ctx.arc(cx - 73 + (step + frac)*38, h - 44 - (step + frac)*22 - Math.sin(frac*Math.PI)*18, 5.5, 0, Math.PI*2); ctx.fill();
                ctx.font = '500 13px sans-serif'; ctx.textAlign = 'center'; ctx.fillText(TITLE.toLowerCase().slice(0,28), cx, 28);
              } else if (ENGINE === 'lowpoly') {
                ctx.fillStyle = '#1E293B'; ctx.fillRect(0,0,w,h);
                ctx.fillStyle = '#CBD5E1'; ctx.fillRect(0, h-54, w, 54);
                ctx.fillStyle = '#475569'; ctx.fillRect(cx-64, h-106, 128, 52);
                ctx.fillStyle = '#FACC15'; ctx.fillRect(cx-44, h-92, 26, 20); ctx.fillRect(cx+18, h-92, 26, 20);
                ctx.fillStyle = '#FFF';
                for (let i=0;i<24;i++) ctx.fillRect(((i*47 + t*24)%w), ((i*31 + t*38)%h), 3, 3);
                ctx.font = '800 14px monospace'; ctx.textAlign = 'center';
                ctx.strokeStyle = '#000'; ctx.lineWidth = 3; ctx.strokeText(TITLE.slice(0,24), cx, h-18);
                ctx.fillStyle = '#FACC15'; ctx.fillText(TITLE.slice(0,24), cx, h-18);
              } else {
                // Default kinetic procedural showcase
                const p = easeOut(Math.min(1, t/0.9));
                ctx.fillStyle = ACC; ctx.beginPath(); ctx.roundRect(cx-64, cy-46, 128, 22, 999); ctx.fill();
                ctx.fillStyle = '#092726'; ctx.font = '800 10px sans-serif'; ctx.textAlign = 'center';
                ctx.fillText(TPL.toUpperCase().slice(0,18), cx, cy-31);
                ctx.fillStyle = (BG.toUpperCase()==='#F8F3E6'||BG.toUpperCase()==='#FFFFFF') ? '#092726' : '#FFFFFF';
                ctx.font = '800 20px sans-serif';
                ctx.fillText(TITLE.slice(0,22), cx, cy + 8 + (1-p)*14);
                ctx.fillStyle = ACC; ctx.fillRect(cx - 50*p, cy + 22, 100*p, 4);
              }
              requestAnimationFrame(draw);
            }
            requestAnimationFrame(draw);
          </script>
        </body>
        </html>
    """.trimIndent()

    val (baseUrl, html) = studioPreview ?: bundledPreview ?: ("file:///android_asset/" to fallbackHtml)
    val parsedBgInt = remember(templateId, bgHex) {
        val hex = if (templateId == "pr-kinetik" || templateId.startsWith("pr-")) "#050607" else bgHex
        runCatching { android.graphics.Color.parseColor(hex) }.getOrDefault(0xFF091A19.toInt())
    }
    val renderKey = "${templateId}_${safeTitle}_${safeSubtitle}_${accentHex}_${safeMediaUrl.hashCode()}_${replaySeed}"
    AndroidView(
        modifier = modifier,
        factory = { wCtx ->
            WebView(wCtx).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                )
                // Software layer ensures Chromium HTML5 Canvas blits reliably inside Material 3 ModalBottomSheet Dialog windows
                setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                setBackgroundColor(parsedBgInt)
                webViewClient = android.webkit.WebViewClient()
                webChromeClient = android.webkit.WebChromeClient()
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                settings.allowFileAccessFromFileURLs = true
                settings.allowUniversalAccessFromFileURLs = true
                settings.domStorageEnabled = true
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                tag = renderKey
                loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
            }
        },
        update = { web ->
            web.setBackgroundColor(parsedBgInt)
            if (web.tag != renderKey) {
                web.tag = renderKey
                web.loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
            } else {
                web.evaluateJavascript("window.__setPlaying && window.__setPlaying($isPlaying);", null)
            }
        }
    )
}
