package com.lyldz.tesbik

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyldz.tesbik.data.TesbihUiState
import com.lyldz.tesbik.domain.BeadWearModel
import com.lyldz.tesbik.physics.PhysicsEvent
import com.lyldz.tesbik.ui.canvas.BEAD_DIAMETER_SCREEN_FRACTION
import com.lyldz.tesbik.ui.canvas.BEAD_STEP_TRAVEL_RATIO
import com.lyldz.tesbik.ui.canvas.TesbihBeadCanvas
import com.lyldz.tesbik.ui.canvas.tesbihGestures
import com.lyldz.tesbik.ui.components.LeftControlPane
import com.lyldz.tesbik.ui.components.TesbihSettingsSheet
import com.lyldz.tesbik.ui.components.TesbihZikirSheet
import com.lyldz.tesbik.ui.theme.TesbihPalette
import com.lyldz.tesbik.ui.theme.TesbihTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Dark system bars with light icons over the full-bleed material backdrop.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        setContent {
            val viewModel: TesbihViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val keepScreenOn by viewModel.keepScreenOnActive.collectAsStateWithLifecycle()

            // Keep-screen-on flag follows the ViewModel's 2-minute idle window.
            LaunchedEffect(keepScreenOn) {
                if (keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
            DisposableEffect(Unit) {
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }

            // Periodic idle check (10 s is plenty for a 2 min window).
            LaunchedEffect(viewModel) {
                while (isActive) {
                    delay(10_000L)
                    viewModel.checkIdleTimeout()
                }
            }

            TesbihTheme(material = uiState.material) {
                val palette = TesbihTheme.palette
                if (!uiState.isLoaded) {
                    // Calm material backdrop while preferences load; no spinner flash.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.background),
                    )
                } else {
                    TesbihHome(
                        state = uiState,
                        viewModel = viewModel,
                        palette = palette,
                    )
                }
            }
        }
    }
}

@Composable
private fun TesbihHome(
    state: TesbihUiState,
    viewModel: TesbihViewModel,
    palette: TesbihPalette,
) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val screenWidthPx = remember(configuration.screenWidthDp, density) {
        with(density) { configuration.screenWidthDp.dp.toPx() }
    }
    val beadDiameterPx = screenWidthPx * BEAD_DIAMETER_SCREEN_FRACTION
    // Finger travel for one bead step across the gap (gap + bead diameter).
    val gapPx = beadDiameterPx * BEAD_STEP_TRAVEL_RATIO

    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showZikirSheet by rememberSaveable { mutableStateOf(false) }

    val touch: () -> Unit = remember(viewModel) { { viewModel.onUserInteraction() } }
    val onEvents: (List<PhysicsEvent>) -> Unit = remember(viewModel) { viewModel::onPhysicsEvents }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        palette.backgroundTop,
                        palette.background,
                        palette.backgroundBottom,
                    ),
                ),
            ),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            val controlPane: @Composable (Modifier) -> Unit = { modifier ->
                LeftControlPane(
                    state = state,
                    onOpenSettings = {
                        touch()
                        showSettingsSheet = true
                    },
                    onOpenZikirPicker = {
                        touch()
                        showZikirSheet = true
                    },
                    onToggleSound = {
                        touch()
                        viewModel.toggleSound()
                    },
                    onToggleHaptics = {
                        touch()
                        viewModel.toggleHaptics()
                    },
                    onResetCounter = {
                        touch()
                        viewModel.resetActiveCounter()
                    },
                    onUserInteraction = touch,
                    modifier = modifier,
                )
            }
            val strandPane: @Composable (Modifier) -> Unit = { modifier ->
                val activeLifetime = state.wearCounters.lifetimeTotal(state.material)
                TesbihStrandPane(
                    viewModel = viewModel,
                    palette = palette,
                    beadDiameterPx = beadDiameterPx,
                    gapPx = gapPx,
                    tapToAdvanceEnabled = state.tapToAdvanceEnabled,
                    wearEnabled = state.wearEnabled,
                    wearStage = BeadWearModel.stageFor(activeLifetime),
                    wearSeed = state.wearCounters.seed(state.material),
                    wearAlgorithmVersion = state.wearAlgorithmVersion,
                    seriesModeOrdinal = state.seriesMode.ordinal,
                    onPhysicsEvents = onEvents,
                    onInteraction = touch,
                    modifier = modifier,
                )
            }

            if (state.leftHandMode) {
                // Left-hand mode: strand on the left (42%), controls on the right (58%).
                strandPane(Modifier.weight(0.42f).fillMaxHeight())
                controlPane(Modifier.weight(0.58f).fillMaxHeight())
            } else {
                controlPane(Modifier.weight(0.58f).fillMaxHeight())
                strandPane(Modifier.weight(0.42f).fillMaxHeight())
            }
        }

        if (showZikirSheet) {
            TesbihZikirSheet(
                zikirs = state.zikirs,
                activeZikir = state.activeZikir,
                onSelectZikir = { zikir ->
                    touch()
                    viewModel.selectZikir(zikir)
                },
                onAddCustomZikir = { name, arabic, target ->
                    touch()
                    viewModel.addCustomZikir(name, arabic, target)
                },
                onDeleteCustomZikir = { zikir ->
                    touch()
                    viewModel.deleteCustomZikir(zikir.id)
                },
                onDismissRequest = { showZikirSheet = false },
            )
        }

        if (showSettingsSheet) {
            TesbihSettingsSheet(
                material = state.material,
                seriesMode = state.seriesMode,
                leftHandMode = state.leftHandMode,
                showArabic = state.showArabic,
                tapToAdvanceEnabled = state.tapToAdvanceEnabled,
                wearEnabled = state.wearEnabled,
                dailyTotal = state.dailyTotal,
                onSelectMaterial = { material ->
                    touch()
                    viewModel.setMaterial(material)
                },
                onSelectSeriesMode = { mode ->
                    touch()
                    viewModel.setSeriesMode(mode)
                },
                onSetLeftHandMode = { enabled ->
                    touch()
                    viewModel.setLeftHandMode(enabled)
                },
                onSetShowArabic = { enabled ->
                    touch()
                    viewModel.setShowArabic(enabled)
                },
                onSetTapToAdvance = { enabled ->
                    touch()
                    viewModel.setTapToAdvanceEnabled(enabled)
                },
                onSetWearEnabled = { enabled ->
                    touch()
                    viewModel.setWearEnabled(enabled)
                },
                onDismissRequest = { showSettingsSheet = false },
            )
        }
    }
}

@Composable
private fun TesbihStrandPane(
    viewModel: TesbihViewModel,
    palette: TesbihPalette,
    beadDiameterPx: Float,
    gapPx: Float,
    tapToAdvanceEnabled: Boolean,
    wearEnabled: Boolean,
    wearStage: Int,
    wearSeed: Long,
    wearAlgorithmVersion: Int,
    seriesModeOrdinal: Int,
    onPhysicsEvents: (List<PhysicsEvent>) -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.tesbihGestures(
            physicsEngine = viewModel.physicsEngine,
            gapPx = gapPx,
            tapToAdvanceEnabled = tapToAdvanceEnabled,
            onUserInteraction = onInteraction,
            onBeadLaunched = viewModel::onBeadLaunched,
        ),
    ) {
        TesbihBeadCanvas(
            physicsEngine = viewModel.physicsEngine,
            palette = palette,
            beadDiameterPx = beadDiameterPx,
            onPhysicsEvents = onPhysicsEvents,
            wearEnabled = wearEnabled,
            wearStage = wearStage,
            wearSeed = wearSeed,
            wearAlgorithmVersion = wearAlgorithmVersion,
            seriesModeOrdinal = seriesModeOrdinal,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
