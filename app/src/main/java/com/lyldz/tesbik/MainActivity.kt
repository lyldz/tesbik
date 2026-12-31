package com.lyldz.tesbik

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.data.HapticsLevel
import com.lyldz.tesbik.data.TesbihUiState
import com.lyldz.tesbik.input.VolumeKeyAdvanceSession
import com.lyldz.tesbik.input.VolumeKeyGateState
import com.lyldz.tesbik.input.canCaptureVolumeKey
import com.lyldz.tesbik.input.isVolumeKeyCode
import com.lyldz.tesbik.input.resolveVolumeKeyDispatch
import com.lyldz.tesbik.physics.PhysicsEvent
import com.lyldz.tesbik.ui.canvas.BEAD_DIAMETER_SCREEN_FRACTION
import com.lyldz.tesbik.ui.canvas.BEAD_HEIGHT_SCREEN_FRACTION
import com.lyldz.tesbik.ui.canvas.BEAD_STEP_TRAVEL_RATIO
import com.lyldz.tesbik.ui.canvas.StrandHitTargets
import com.lyldz.tesbik.ui.canvas.TesbihBeadCanvas
import com.lyldz.tesbik.ui.canvas.tesbihGestures
import com.lyldz.tesbik.ui.components.LeftControlPane
import com.lyldz.tesbik.ui.components.ResetConfirmDialog
import com.lyldz.tesbik.ui.components.TesbihSettingsSheet
import com.lyldz.tesbik.ui.components.TesbihZikirSheet
import com.lyldz.tesbik.ui.shouldKeepScreenOn
import com.lyldz.tesbik.ui.theme.TesbihPalette
import com.lyldz.tesbik.ui.theme.TesbihTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

class MainActivity : ComponentActivity() {

    private val viewModel: TesbihViewModel by viewModels()
    private val volumeKeySession = VolumeKeyAdvanceSession()

    // Compose-observable host gate state read by the pure policies.
    private var lifecycleResumed by mutableStateOf(false)
    private var windowFocused by mutableStateOf(false)
    private var blockingUiVisible by mutableStateOf(false)

    /**
     * Single place that mutates FLAG_KEEP_SCREEN_ON. Every caller computes the
     * decision through [shouldKeepScreenOn] first.
     */
    private fun applyKeepScreenOn(keepOn: Boolean) {
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun refreshKeepScreenOnFlag() {
        val state = viewModel.uiState.value
        val keepOn = shouldKeepScreenOn(
            keepScreenOnEnabled = state.keepScreenOnEnabled,
            idleExpired = viewModel.idleExpired.value,
            lifecycleResumed = lifecycleResumed,
            windowFocused = windowFocused,
            mainScreenActive = state.isLoaded,
            blockingUiVisible = blockingUiVisible,
        )
        applyKeepScreenOn(keepOn)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) volumeKeySession.reset()
        windowFocused = hasFocus
        refreshKeepScreenOnFlag()
    }

    /**
     * Intercepts volume keys at the Activity dispatch level, before the window
     * or Compose can consume them and before the system changes media/ringer
     * volume or shows the volume bar. Only the first DOWN of a captured
     * sequence counts; the full gate is evaluated on that first DOWN, not on
     * RESUMED alone. Returning true consumes the key; false delegates to
     * super.dispatchKeyEvent so the normal system path runs.
     */
    private fun handleVolumeKey(event: KeyEvent): Boolean {
        if (!isVolumeKeyCode(event.keyCode)) return false
        val state = viewModel.uiState.value
        val captureAllowed = canCaptureVolumeKey(
            VolumeKeyGateState(
                enabled = state.volumeKeyAdvanceEnabled,
                lifecycleResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                windowFocused = hasWindowFocus(),
                mainScreenActive = state.isLoaded,
                blockingUiVisible = blockingUiVisible,
            )
        )
        val decision = resolveVolumeKeyDispatch(
            session = volumeKeySession,
            keyCode = event.keyCode,
            action = event.action,
            repeatCount = event.repeatCount,
            captureAllowed = captureAllowed,
        )
        if (decision.advance) viewModel.onVolumeKeyAdvance()
        return decision.consume
    }

    // We override the public Activity.dispatchKeyEvent, but androidx's
    // ComponentActivity marks its own override as library-restricted. Calling
    // super here still delegates to androidx's KeyEventDispatcher as intended.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (handleVolumeKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        applyKeepScreenOn(false)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Dark system bars with light icons over the full-bleed material backdrop.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val idleExpired by viewModel.idleExpired.collectAsStateWithLifecycle()

            // Recompute the single keep-screen-on decision whenever any input
            // changes (preference, idle window, lifecycle, focus, modal gate).
            LaunchedEffect(
                uiState.keepScreenOnEnabled,
                uiState.isLoaded,
                idleExpired,
                blockingUiVisible,
                lifecycleResumed,
                windowFocused,
            ) {
                refreshKeepScreenOnFlag()
            }
            DisposableEffect(Unit) {
                onDispose { applyKeepScreenOn(false) }
            }

            // Periodic idle check (10 s is plenty for a 2 min window).
            LaunchedEffect(viewModel) {
                while (isActive) {
                    delay(10_000L)
                    viewModel.checkIdleTimeout()
                }
            }

            // Ringer mode is read on foreground start and kept fresh while the
            // app is visible; leaving the foreground unregisters the receiver
            // so no broadcast registration leaks.
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, viewModel) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> viewModel.onAppForeground()
                        Lifecycle.Event.ON_RESUME -> {
                            lifecycleResumed = true
                            windowFocused = hasWindowFocus()
                            refreshKeepScreenOnFlag()
                        }
                        Lifecycle.Event.ON_PAUSE -> {
                            lifecycleResumed = false
                            volumeKeySession.reset()
                            refreshKeepScreenOnFlag()
                        }
                        Lifecycle.Event.ON_STOP -> {
                            lifecycleResumed = false
                            windowFocused = false
                            volumeKeySession.reset()
                            viewModel.onAppBackground()
                            refreshKeepScreenOnFlag()
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    viewModel.onAppBackground()
                    applyKeepScreenOn(false)
                }
            }

            TesbihTheme(
                material = uiState.material,
                oledBlack = uiState.oledBlackEnabled,
            ) {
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
                        onBlockingUiChanged = { visible ->
                            if (blockingUiVisible != visible) {
                                blockingUiVisible = visible
                                refreshKeepScreenOnFlag()
                            }
                        },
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
    onBlockingUiChanged: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val screenWidthPx = remember(configuration.screenWidthDp, density) {
        with(density) { configuration.screenWidthDp.dp.toPx() }
    }
    val screenHeightPx = remember(configuration.screenHeightDp, density) {
        with(density) { configuration.screenHeightDp.dp.toPx() }
    }
    // Large, substantial beads that keep ~6 full beads plus clipped edge beads
    // visible on both tall and classic phone aspect ratios.
    val beadDiameterPx = minOf(
        screenWidthPx * BEAD_DIAMETER_SCREEN_FRACTION,
        screenHeightPx * BEAD_HEIGHT_SCREEN_FRACTION,
    )
    // Finger travel for one bead step across the gap (gap + bead diameter).
    val gapPx = beadDiameterPx * BEAD_STEP_TRAVEL_RATIO

    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showZikirSheet by rememberSaveable { mutableStateOf(false) }
    var showResetConfirmDialog by rememberSaveable { mutableStateOf(false) }

    fun notifyBlockingUi() {
        onBlockingUiChanged(showSettingsSheet || showZikirSheet || showResetConfirmDialog)
    }

    fun setSettingsSheetVisible(visible: Boolean) {
        showSettingsSheet = visible
        notifyBlockingUi()
    }

    fun setZikirSheetVisible(visible: Boolean) {
        showZikirSheet = visible
        notifyBlockingUi()
    }

    fun setResetConfirmVisible(visible: Boolean) {
        showResetConfirmDialog = visible
        notifyBlockingUi()
    }

    SideEffect { notifyBlockingUi() }
    DisposableEffect(Unit) {
        onDispose { onBlockingUiChanged(false) }
    }

    val touch: () -> Unit = remember(viewModel) { { viewModel.onUserInteraction() } }
    val onEvents: (List<PhysicsEvent>) -> Unit = remember(viewModel) { viewModel::onPhysicsEvents }
    val haptic = LocalHapticFeedback.current
    val currentHapticsLevel by rememberUpdatedState(state.hapticsLevel)
    val performReset: () -> Unit = {
        touch()
        viewModel.resetActiveCounter()
        // Vibration only after the reset actually happened and only when
        // haptics are enabled through the #19 level gate.
        if (currentHapticsLevel != HapticsLevel.OFF) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val strandOnRight = !state.leftHandMode
                val oled = palette.oledBlack
                val litCenterX = w * (if (strandOnRight) 0.79f else 0.21f)
                val base = Brush.verticalGradient(
                    0.00f to lerp(palette.backgroundTop, Color.Black, 0.34f),
                    0.52f to lerp(palette.background, Color.Black, 0.30f),
                    1.00f to lerp(palette.backgroundBottom, Color.Black, 0.24f),
                    startY = 0f,
                    endY = h,
                )
                // Dramatic light pouring in from the strand side (right by
                // default, mirrored to the left in left-hand mode).
                val glow = palette.atmosphereGlow
                val warmLight = lerp(palette.beadLight, glow, 0.58f)
                val warmAccent = lerp(palette.accent, glow, 0.52f)
                val spotlight = Brush.radialGradient(
                    0.00f to glow.copy(alpha = if (oled) 0f else 0.26f),
                    0.20f to warmAccent.copy(alpha = if (oled) 0f else 0.16f),
                    0.46f to warmLight.copy(alpha = if (oled) 0f else 0.07f),
                    0.72f to palette.background.copy(alpha = if (oled) 0f else 0.015f),
                    1.00f to Color.Transparent,
                    center = Offset(litCenterX, h * 0.44f),
                    radius = maxOf(w, h) * 0.74f,
                )
                // Horizontal material light wash opening from the centre
                // towards the strand side.
                val lightWash = Brush.horizontalGradient(
                    *(if (strandOnRight) arrayOf(
                        0.00f to Color.Transparent,
                        0.46f to Color.Transparent,
                        0.64f to glow.copy(alpha = if (oled) 0f else 0.055f),
                        0.82f to glow.copy(alpha = if (oled) 0f else 0.15f),
                        1.00f to glow.copy(alpha = if (oled) 0f else 0.24f),
                    ) else arrayOf(
                        0.00f to glow.copy(alpha = if (oled) 0f else 0.24f),
                        0.18f to glow.copy(alpha = if (oled) 0f else 0.15f),
                        0.36f to glow.copy(alpha = if (oled) 0f else 0.055f),
                        0.54f to Color.Transparent,
                        1.00f to Color.Transparent,
                    )),
                    startX = 0f,
                    endX = w,
                )
                // Heavy, near-black gloomy scrim over the control side
                // (counts, zikir, buttons). Mirrors with left-hand mode.
                val shadow = palette.atmosphereShadow
                val darkScrim = Brush.horizontalGradient(
                    *(if (strandOnRight) arrayOf(
                        0.00f to shadow.copy(alpha = 0.94f),
                        0.36f to shadow.copy(alpha = 0.84f),
                        0.58f to shadow.copy(alpha = 0.60f),
                        0.70f to shadow.copy(alpha = 0.18f),
                        0.84f to Color.Transparent,
                        1.00f to Color.Transparent,
                    ) else arrayOf(
                        0.00f to Color.Transparent,
                        0.16f to Color.Transparent,
                        0.30f to shadow.copy(alpha = 0.18f),
                        0.42f to shadow.copy(alpha = 0.60f),
                        0.64f to shadow.copy(alpha = 0.84f),
                        1.00f to shadow.copy(alpha = 0.94f),
                    )),
                    startX = 0f,
                    endX = w,
                )
                val vignette = Brush.verticalGradient(
                    0.00f to Color.Black.copy(alpha = 0.52f),
                    0.14f to Color.Black.copy(alpha = 0.16f),
                    0.30f to Color.Transparent,
                    0.72f to Color.Transparent,
                    0.88f to Color.Black.copy(alpha = 0.18f),
                    1.00f to Color.Black.copy(alpha = 0.56f),
                    startY = 0f,
                    endY = h,
                )
                onDrawBehind {
                    drawRect(base)
                    drawRect(spotlight)
                    drawRect(lightWash)
                    drawRect(darkScrim)
                    drawRect(vignette)
                }
            },
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            val controlPane: @Composable (Modifier) -> Unit = { modifier ->
                LeftControlPane(
                    state = state,
                    onOpenSettings = {
                        touch()
                        setSettingsSheetVisible(true)
                    },
                    onOpenZikirPicker = {
                        touch()
                        setZikirSheetVisible(true)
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
                        performReset()
                    },
                    onRequestResetConfirmation = {
                        touch()
                        setResetConfirmVisible(true)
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
                    wearLifetime = activeLifetime,
                    wearSeed = state.wearCounters.seed(state.material),
                    wearAlgorithmVersion = state.wearAlgorithmVersion,
                    beadCut = state.beadCut,
                    onPhysicsEvents = onEvents,
                    onInteraction = touch,
                    lightFromRight = !state.leftHandMode,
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
                onDismissRequest = { setZikirSheetVisible(false) },
            )
        }

        if (showSettingsSheet) {
            TesbihSettingsSheet(
                material = state.material,
                beadCut = state.beadCut,
                seriesMode = state.seriesMode,
                customSeriesTarget = state.customSeriesTarget,
                leftHandMode = state.leftHandMode,
                showArabic = state.showArabic,
                tapToAdvanceEnabled = state.tapToAdvanceEnabled,
                wearEnabled = state.wearEnabled,
                wearLifetime = state.wearCounters.lifetimeTotal(state.material),
                wearSeed = state.wearCounters.seed(state.material),
                soundEnabled = state.soundEnabled,
                hapticsLevel = state.hapticsLevel,
                dailyTotal = state.dailyTotal,
                volumeKeyAdvanceEnabled = state.volumeKeyAdvanceEnabled,
                keepScreenOnEnabled = state.keepScreenOnEnabled,
                oledBlackEnabled = state.oledBlackEnabled,
                resetProtectionEnabled = state.resetProtectionEnabled,
                onSelectMaterial = { material ->
                    touch()
                    viewModel.setMaterial(material)
                },
                onSelectBeadCut = { cut ->
                    touch()
                    viewModel.setBeadCut(cut)
                },
                onSelectSeriesMode = { mode ->
                    touch()
                    viewModel.setSeriesMode(mode)
                },
                onSetCustomSeriesTarget = { value ->
                    touch()
                    viewModel.setCustomSeriesTarget(value)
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
                onSetSoundEnabled = { enabled ->
                    touch()
                    viewModel.setSoundEnabled(enabled)
                },
                onSetHapticsLevel = { level ->
                    touch()
                    viewModel.setHapticsLevel(level)
                },
                onSetVolumeKeyAdvance = { enabled ->
                    touch()
                    viewModel.setVolumeKeyAdvanceEnabled(enabled)
                },
                onSetKeepScreenOn = { enabled ->
                    touch()
                    viewModel.setKeepScreenOnEnabled(enabled)
                },
                onSetOledBlack = { enabled ->
                    touch()
                    viewModel.setOledBlackEnabled(enabled)
                },
                onSetResetProtection = { enabled ->
                    touch()
                    viewModel.setResetProtectionEnabled(enabled)
                },
                onDismissRequest = { setSettingsSheetVisible(false) },
            )
        }

        if (showResetConfirmDialog) {
            ResetConfirmDialog(
                onConfirm = {
                    setResetConfirmVisible(false)
                    performReset()
                },
                onDismissRequest = { setResetConfirmVisible(false) },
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
    wearLifetime: Long,
    wearSeed: Long,
    wearAlgorithmVersion: Int,
    beadCut: BeadCut,
    onPhysicsEvents: (List<PhysicsEvent>) -> Unit,
    onInteraction: () -> Unit,
    lightFromRight: Boolean,
    modifier: Modifier = Modifier,
) {
    val hitTargets = remember { StrandHitTargets() }
    Box(
        modifier = modifier.tesbihGestures(
            physicsEngine = viewModel.physicsEngine,
            gapPx = gapPx,
            beadDiameterPx = beadDiameterPx,
            tapToAdvanceEnabled = tapToAdvanceEnabled,
            onUserInteraction = onInteraction,
            onBeadLaunched = viewModel::onBeadLaunched,
            beadCut = beadCut,
            hitTargets = hitTargets,
        ),
    ) {
        TesbihBeadCanvas(
            physicsEngine = viewModel.physicsEngine,
            palette = palette,
            beadDiameterPx = beadDiameterPx,
            onPhysicsEvents = onPhysicsEvents,
            wearEnabled = wearEnabled,
            wearLifetime = wearLifetime,
            wearSeed = wearSeed,
            wearAlgorithmVersion = wearAlgorithmVersion,
            beadCut = beadCut,
            lightFromRight = lightFromRight,
            hitTargets = hitTargets,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
