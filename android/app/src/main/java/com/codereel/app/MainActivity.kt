package com.codereel.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.codereel.app.bridge.HypeFrameViewModel
import com.codereel.app.bridge.MainTab
import com.codereel.app.ui.components.CodeReelAtmosphere
import com.codereel.app.ui.components.HypeBottomNavBar
import com.codereel.app.ui.screens.*
import com.codereel.app.ui.theme.HypeFrameTheme
import com.codereel.app.ui.theme.HypeThemeMode
import com.codereel.app.ui.theme.LocalHypePalette

class MainActivity : ComponentActivity() {
    private val vm: HypeFrameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm.handleDeepLink(intent)

        setContent {
            val state by vm.state.collectAsState()

            // Synchronize system status bar & navigation bar contrast with active theme
            LaunchedEffect(state.themeMode) {
                val isLight = state.themeMode == HypeThemeMode.LIGHT
                val style = if (!isLight) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, Color(0xFF092726).toArgb())
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            HypeFrameTheme(mode = state.themeMode) {
                val p = LocalHypePalette.current
                val snackbarHost = remember { SnackbarHostState() }
                var lastBackPressMs by remember { mutableLongStateOf(0L) }

                // Unified Android Back Gesture / Button Stack + Double-Back to Exit at Beranda
                BackHandler(enabled = true) {
                    when {
                        state.aiDrawerOpen -> vm.setAiDrawerOpen(false)
                        state.activeProjectJson != null -> vm.closeEditor()
                        vm.navigateBackTab() -> Unit
                        else -> {
                            val now = System.currentTimeMillis()
                            if (now - lastBackPressMs < 2000L) {
                                finish()
                            } else {
                                lastBackPressMs = now
                                Toast.makeText(
                                    this@MainActivity,
                                    "Tekan kembali sekali lagi untuk keluar",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }

                val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (uri != null) {
                        vm.setPickedVideoForBedah(uri.toString())
                    }
                }
                val fileImporter = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (uri != null) {
                        vm.createProject("Proyek Impor", "9:16", 30, 15, true, null)
                    }
                }

                LaunchedEffect(state.bannerMessage, state.errorMessage) {
                    val msg = state.errorMessage ?: state.bannerMessage
                    if (msg != null) {
                        snackbarHost.showSnackbar(msg, duration = SnackbarDuration.Short)
                        vm.dismissBanner()
                    }
                }

                CodeReelAtmosphere {
                    if (!state.initialized) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                                Text("Memuat CodeReel Studio...", color = p.onAtmosphere, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (state.activeProjectJson != null) {
                                EditorScreen(state = state, vm = vm)
                            } else {
                                Crossfade(
                                    targetState = state.activeTab,
                                    animationSpec = tween(140),
                                    label = "tabTransition"
                                ) { tab ->
                                    when (tab) {
                                        MainTab.BERANDA -> HomeScreen(
                                            state = state,
                                            vm = vm,
                                            onPickVideoToImitate = { videoPicker.launch("video/*") },
                                            onPickImportFile = { fileImporter.launch("*/*") }
                                        )
                                        MainTab.TEMPLATE -> TemplateScreen(state = state, vm = vm)
                                        MainTab.IDE -> PromptFeedScreen(state = state, vm = vm)
                                        MainTab.SETELAN -> SettingsScreen(state = state, vm = vm)
                                        MainTab.KLIP -> AutoClipScreen(state = state, vm = vm)
                                    }
                                }

                                // Floating Deep-Pine Capsule Bottom Bar (overlaying content smoothly)
                                Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                                    HypeBottomNavBar(
                                        activeTab = state.activeTab,
                                        onSelect = { vm.selectTab(it) },
                                        onOpenAiFab = { vm.setAiDrawerOpen(true) },
                                        mcpActive = state.mcpStatus.running
                                    )
                                }
                            }

                            SnackbarHost(
                                hostState = snackbarHost,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = if (state.activeProjectJson == null) 88.dp else 16.dp, start = 16.dp, end = 16.dp)
                            )

                            if (state.aiDrawerOpen) {
                                AiAssistantDrawer(state = state, vm = vm)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.handleDeepLink(intent)
    }
}
