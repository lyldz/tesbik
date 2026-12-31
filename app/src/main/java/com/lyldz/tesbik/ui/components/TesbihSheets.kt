package com.lyldz.tesbik.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.data.BeadMaterial
import com.lyldz.tesbik.data.HapticsLevel
import com.lyldz.tesbik.data.SeriesMode
import com.lyldz.tesbik.data.ZikirItem
import com.lyldz.tesbik.data.parseCustomSeriesTarget
import com.lyldz.tesbik.data.seriesModeLabel
import com.lyldz.tesbik.domain.wearSummary
import com.lyldz.tesbik.ui.theme.TesbihBeadSwatch
import com.lyldz.tesbik.ui.theme.TesbihMaterialOrder
import com.lyldz.tesbik.ui.theme.TesbihTheme
import com.lyldz.tesbik.ui.theme.rememberReducedMotion
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Shared sheet chrome
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TesbihSheetContainer(
    onDismissRequest: () -> Unit,
    content: @Composable (closeSheet: () -> Unit) -> Unit,
) {
    val palette = TesbihTheme.palette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val closeSheet: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) onDismissRequest()
        }
    }

    ModalBottomSheet(
        // Route scrim/back dismissal through the same hide-then-dismiss path
        // so the volume-key/keep-screen-on gate opens only after the close
        // animation actually finishes.
        onDismissRequest = closeSheet,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.textPrimary,
        tonalElevation = 0.dp,
        scrimColor = palette.scrim.copy(alpha = 0.72f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(44.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.outlineStrong),
            )
        },
    ) {
        content(closeSheet)
    }
}

@Composable
private fun SheetHeader(
    title: String,
    onClose: () -> Unit,
) {
    val palette = TesbihTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = TextStyle(
                fontSize = 24.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            ),
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        SheetIconButton(
            glyph = TesbihGlyph.Close,
            description = "Kapat",
            onClick = onClose,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    val palette = TesbihTheme.palette
    Text(
        text = text,
        style = TextStyle(
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textSecondary,
        ),
    )
}

@Composable
private fun rememberPressScale(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean,
): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "sheetPressScale",
    )
    return scale
}

@Composable
private fun rememberSettingsHapticFeedback(): (SettingsHapticCue?) -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) {
        { cue ->
            when (cue) {
                SettingsHapticCue.TOGGLE_ON -> haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                SettingsHapticCue.TOGGLE_OFF -> haptic.performHapticFeedback(HapticFeedbackType.ToggleOff)
                SettingsHapticCue.SEGMENT_TICK -> haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                null -> Unit
            }
        }
    }
}

@Composable
private fun PrimaryActionButton(
    text: String,
    glyph: TesbihGlyph?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = TesbihTheme.palette
    val reducedMotion = rememberReducedMotion()
    val source = remember { MutableInteractionSource() }
    val scale = rememberPressScale(source, reducedMotion)
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(palette.accent)
            .clickable(
                interactionSource = source,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            TesbihGlyphIcon(
                glyph = glyph,
                tint = palette.onAccent,
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.2.dp,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = TextStyle(
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = palette.onAccent,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun SecondaryTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = TesbihTheme.palette
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary,
            ),
        )
    }
}

@Composable
private fun SheetIconButton(
    glyph: TesbihGlyph,
    description: String,
    onClick: () -> Unit,
    tint: Color? = null,
) {
    val palette = TesbihTheme.palette
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(palette.surfaceRaised)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        TesbihGlyphIcon(
            glyph = glyph,
            tint = tint ?: palette.textPrimary,
            modifier = Modifier.size(19.dp),
            strokeWidth = 2.1.dp,
        )
    }
}

// ---------------------------------------------------------------------------
// Zikir picker sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TesbihZikirSheet(
    zikirs: List<ZikirItem>,
    activeZikir: ZikirItem,
    onSelectZikir: (ZikirItem) -> Unit,
    onAddCustomZikir: (name: String, arabic: String, target: Int?) -> Unit,
    onDeleteCustomZikir: (ZikirItem) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val palette = TesbihTheme.palette
    var adding by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var arabic by rememberSaveable { mutableStateOf("") }
    var targetText by rememberSaveable { mutableStateOf("") }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    var scrollToNew by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(adding, zikirs.size, scrollToNew) {
        if (!adding && scrollToNew && zikirs.isNotEmpty()) {
            listState.scrollToItem(zikirs.lastIndex)
            scrollToNew = false
        }
    }

    TesbihSheetContainer(onDismissRequest = onDismissRequest) { closeSheet ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            if (!adding) {
                SheetHeader(title = "Zikri Seç", onClose = closeSheet)
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items = zikirs, key = { it.id }) { zikir ->
                        ZikirRow(
                            zikir = zikir,
                            selected = zikir.id == activeZikir.id,
                            onSelect = {
                                onSelectZikir(zikir)
                                closeSheet()
                            },
                            onDelete = if (zikir.isCustom) {
                                { onDeleteCustomZikir(zikir) }
                            } else {
                                null
                            },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                PrimaryActionButton(
                    text = "Yeni Zikir Ekle",
                    glyph = TesbihGlyph.Plus,
                    onClick = {
                        adding = true
                        errorText = null
                    },
                )
            } else {
                SheetHeader(
                    title = "Yeni Zikir Ekle",
                    onClose = {
                        adding = false
                        errorText = null
                    },
                )
                Spacer(Modifier.height(12.dp))

                val nameInvalid = errorText != null && name.isBlank()
                TesbihTextField(
                    value = name,
                    onValueChange = { input ->
                        name = input.take(40)
                        errorText = null
                    },
                    label = "Zikir Adı",
                    placeholder = "Örn. Sübhanallah",
                    isError = nameInvalid,
                    imeAction = ImeAction.Next,
                )
                Spacer(Modifier.height(12.dp))
                TesbihTextField(
                    value = arabic,
                    onValueChange = { input -> arabic = input.take(80) },
                    label = "Arapça Yazılışı (isteğe bağlı)",
                    placeholder = "Örn. سُبْحَانَ اللَّهِ",
                    imeAction = ImeAction.Next,
                )
                Spacer(Modifier.height(12.dp))
                val targetInvalid = errorText != null && targetText.isNotBlank()
                TesbihTextField(
                    value = targetText,
                    onValueChange = { input ->
                        targetText = input.filter { it.isDigit() }.take(4)
                        errorText = null
                    },
                    label = "Hedef Sayı (isteğe bağlı)",
                    placeholder = "Boş = Serbest",
                    isError = targetInvalid,
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Boş bırakılırsa Serbest mod uygulanır.",
                    style = TextStyle(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                    ),
                )
                val error = errorText
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error,
                        style = TextStyle(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.danger,
                        ),
                    )
                }
                Spacer(Modifier.height(14.dp))
                PrimaryActionButton(
                    text = "Zikri Ekle",
                    glyph = TesbihGlyph.Check,
                    onClick = {
                        val trimmedName = name.trim()
                        val rawTarget = targetText.trim()
                        val parsedTarget = if (rawTarget.isEmpty()) null else rawTarget.toIntOrNull()
                        when {
                            trimmedName.isEmpty() -> {
                                errorText = "Zikir adı boş olamaz."
                            }

                            rawTarget.isNotEmpty() && (parsedTarget == null || parsedTarget !in 1..9999) -> {
                                errorText = "Hedef sayı 1 ile 9999 arasında olmalı."
                            }

                            else -> {
                                onAddCustomZikir(trimmedName, arabic.trim(), parsedTarget)
                                name = ""
                                arabic = ""
                                targetText = ""
                                errorText = null
                                adding = false
                                scrollToNew = true
                            }
                        }
                    },
                )
                Spacer(Modifier.height(4.dp))
                SecondaryTextButton(
                    text = "Vazgeç",
                    onClick = {
                        adding = false
                        errorText = null
                    },
                )
            }
        }
    }
}

@Composable
private fun ZikirRow(
    zikir: ZikirItem,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val palette = TesbihTheme.palette
    val shape = RoundedCornerShape(14.dp)
    val meta = buildString {
        if (zikir.isCustom) {
            append("Özel · ")
        }
        val target = zikir.defaultTarget
        if (target != null) append("Hedef $target") else append("Serbest")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .clip(shape)
            .background(if (selected) palette.surfaceRaised else palette.surface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) palette.accent else palette.outlineStrong,
                shape = shape,
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .padding(start = 16.dp, end = if (onDelete != null) 2.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
        ) {
            Text(
                text = zikir.name,
                style = TextStyle(
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = meta,
                style = TextStyle(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                ),
                maxLines = 1,
            )
        }
        if (selected) {
            Spacer(Modifier.width(6.dp))
            TesbihGlyphIcon(
                glyph = TesbihGlyph.Check,
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.2.dp,
            )
        }
        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onDelete)
                    .semantics { contentDescription = "${zikir.name} zikrini sil" },
                contentAlignment = Alignment.Center,
            ) {
                TesbihGlyphIcon(
                    glyph = TesbihGlyph.Trash,
                    tint = palette.danger,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Settings sheet
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TesbihSettingsSheet(
    material: BeadMaterial,
    beadCut: BeadCut,
    seriesMode: SeriesMode,
    customSeriesTarget: Int?,
    leftHandMode: Boolean,
    showArabic: Boolean,
    tapToAdvanceEnabled: Boolean,
    wearEnabled: Boolean,
    wearLifetime: Long,
    wearSeed: Long,
    soundEnabled: Boolean,
    hapticsLevel: HapticsLevel,
    dailyTotal: Int,
    volumeKeyAdvanceEnabled: Boolean,
    keepScreenOnEnabled: Boolean,
    oledBlackEnabled: Boolean,
    resetProtectionEnabled: Boolean,
    onSelectMaterial: (BeadMaterial) -> Unit,
    onSelectBeadCut: (BeadCut) -> Unit,
    onSelectSeriesMode: (SeriesMode) -> Unit,
    onSetCustomSeriesTarget: (Int) -> Unit,
    onSetLeftHandMode: (Boolean) -> Unit,
    onSetShowArabic: (Boolean) -> Unit,
    onSetTapToAdvance: (Boolean) -> Unit,
    onSetWearEnabled: (Boolean) -> Unit,
    onSetSoundEnabled: (Boolean) -> Unit,
    onSetHapticsLevel: (HapticsLevel) -> Unit,
    onSetVolumeKeyAdvance: (Boolean) -> Unit,
    onSetKeepScreenOn: (Boolean) -> Unit,
    onSetOledBlack: (Boolean) -> Unit,
    onSetResetProtection: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val palette = TesbihTheme.palette
    var showCustomTargetDialog by rememberSaveable { mutableStateOf(false) }
    val seriesOptions = remember {
        listOf(
            SeriesMode.M33,
            SeriesMode.M99,
            SeriesMode.M100,
            SeriesMode.SERBEST,
            SeriesMode.TESBIHAT,
            SeriesMode.OZEL
        )
    }
    val scrollState = rememberScrollState()
    val isScrolled = remember { derivedStateOf { scrollState.value > 0 } }
    val reducedMotion = rememberReducedMotion()
    val performHaptic = rememberSettingsHapticFeedback()
    val headerDividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled.value) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else 180,
            easing = FastOutSlowInEasing,
        ),
        label = "settingsHeaderDivider",
    )

    TesbihSheetContainer(onDismissRequest = onDismissRequest) { closeSheet ->
        Column(modifier = Modifier.fillMaxWidth()) {
            // Fixed header: stays below the drag handle while only the content scrolls.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 8.dp),
            ) {
                SheetHeader(title = "Ayarlar", onClose = closeSheet)
            }
            HorizontalDivider(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = headerDividerAlpha },
                thickness = 1.dp,
                color = if (palette.oledBlack) palette.outlineStrong else palette.outline,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp)
                    .padding(top = 8.dp, bottom = 22.dp),
            ) {
                SectionLabel("Malzeme")
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (option in TesbihMaterialOrder) {
                        MaterialOptionRow(
                            material = option,
                            selected = option == material,
                            onClick = {
                                if (option != material) {
                                    performHaptic(SettingsHapticsPolicy.selectionCue(hapticsLevel))
                                }
                                onSelectMaterial(option)
                            },
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                SectionLabel("Tane Kesimi")
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (option in BeadCut.values()) {
                        BeadCutOptionRow(
                            beadCut = option,
                            material = material,
                            selected = option == beadCut,
                            onClick = {
                                if (option != beadCut) {
                                    performHaptic(SettingsHapticsPolicy.selectionCue(hapticsLevel))
                                }
                                onSelectBeadCut(option)
                            },
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                SectionLabel("Seri Modu")
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (rowIndex in 0 until 2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (columnIndex in 0 until 3) {
                                val mode = seriesOptions[rowIndex * 3 + columnIndex]
                                SeriesSegment(
                                    label = seriesModeLabel(mode, customSeriesTarget),
                                    selected = mode == seriesMode,
                                    onClick = {
                                        if (mode != seriesMode || mode == SeriesMode.OZEL) {
                                            performHaptic(SettingsHapticsPolicy.selectionCue(hapticsLevel))
                                        }
                                        if (mode == SeriesMode.OZEL) {
                                            showCustomTargetDialog = true
                                        } else {
                                            onSelectSeriesMode(mode)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Sübhanallah · Elhamdülillah · Allahu Ekber",
                    style = TextStyle(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                    ),
                )

                Spacer(Modifier.height(16.dp))
                SettingsGroupLabel("Ses ve Dokunsal Geri Bildirim")
                Spacer(Modifier.height(8.dp))
                SettingsGroupCard {
                    ToggleSettingRow(
                        label = "Tane Sesi",
                        description = "Tane çarpışma ve durak sesleri.",
                        glyph = if (soundEnabled) TesbihGlyph.SoundOn else TesbihGlyph.SoundOff,
                        checked = soundEnabled,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetSoundEnabled(!soundEnabled) },
                    )
                    SettingRowDivider()
                    HapticsLevelRow(
                        level = hapticsLevel,
                        leadingGlyph = if (hapticsLevel.isEnabled) {
                            TesbihGlyph.Vibration
                        } else {
                            TesbihGlyph.VibrationOff
                        },
                        onSelect = onSetHapticsLevel,
                    )
                }

                Spacer(Modifier.height(16.dp))
                SettingsGroupLabel("Çekim ve Kullanım")
                Spacer(Modifier.height(8.dp))
                SettingsGroupCard {
                    ToggleSettingRow(
                        label = "Tek Dokunuşla Çekme",
                        description = "Tesbih alanına dokunarak bir tane ilerletir.",
                        glyph = TesbihGlyph.Tap,
                        checked = tapToAdvanceEnabled,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetTapToAdvance(!tapToAdvanceEnabled) },
                    )
                    SettingRowDivider()
                    ToggleSettingRow(
                        label = "Ses Tuşlarıyla Çekme",
                        description = "Ses açma veya kısma tuşuyla bir tane ilerletir.",
                        glyph = TesbihGlyph.VolumeKeys,
                        checked = volumeKeyAdvanceEnabled,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetVolumeKeyAdvance(!volumeKeyAdvanceEnabled) },
                    )
                    SettingRowDivider()
                    ToggleSettingRow(
                        label = "Sol El Modu",
                        description = "Kontrol paneli ve tesbih şeridi yer değiştirir.",
                        glyph = TesbihGlyph.LeftHand,
                        checked = leftHandMode,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetLeftHandMode(!leftHandMode) },
                    )
                }

                Spacer(Modifier.height(16.dp))
                SettingsGroupLabel("Görünüm")
                Spacer(Modifier.height(8.dp))
                SettingsGroupCard {
                    ToggleSettingRow(
                        label = "Tam Siyah Tema (OLED)",
                        description = "Arka plan ve yüzeyleri saf siyah yapar; tane renkleri korunur.",
                        glyph = TesbihGlyph.Contrast,
                        checked = oledBlackEnabled,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetOledBlack(!oledBlackEnabled) },
                    )
                    SettingRowDivider()
                    ToggleSettingRow(
                        label = "Arapça Metni Göster",
                        description = "Zikir adının üstünde Arapça hat görünür.",
                        glyph = TesbihGlyph.ArabicText,
                        checked = showArabic,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetShowArabic(!showArabic) },
                    )
                    SettingRowDivider()
                    ToggleSettingRow(
                        label = "Görsel Aşınma",
                        description = "Saydıkça boncuk yüzeyi malzemeye göre eskir; sayaçlar korunur.",
                        glyph = TesbihGlyph.Wear,
                        checked = wearEnabled,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetWearEnabled(!wearEnabled) },
                    )
                    WearPatinaStatusRow(
                        material = material,
                        wearLifetime = wearLifetime,
                        wearSeed = wearSeed,
                        wearEnabled = wearEnabled,
                    )
                }

                Spacer(Modifier.height(16.dp))
                SettingsGroupLabel("Koruma ve Ekran")
                Spacer(Modifier.height(8.dp))
                SettingsGroupCard {
                    ToggleSettingRow(
                        label = "Sıfırlama Koruması",
                        description = "Sıfırlamak için düğmeye 1 saniye basılı tutmak gerekir; ardından onay istenir.",
                        glyph = TesbihGlyph.Shield,
                        checked = resetProtectionEnabled,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetResetProtection(!resetProtectionEnabled) },
                    )
                    SettingRowDivider()
                    ToggleSettingRow(
                        label = "Ekranı Açık Tut",
                        description = "Ana ekranda uygulama açıkken ekranın kapanmasını engeller.",
                        glyph = TesbihGlyph.KeepScreenOn,
                        checked = keepScreenOnEnabled,
                        hapticsLevel = hapticsLevel,
                        onToggle = { onSetKeepScreenOn(!keepScreenOnEnabled) },
                    )
                }

                Spacer(Modifier.height(16.dp))
                SettingsGroupLabel("Özet")
                Spacer(Modifier.height(8.dp))
                DailyTotalSummary(
                    dailyTotal = dailyTotal,
                    selectedMaterialTotal = wearLifetime,
                )
            }
        }
    }

    if (showCustomTargetDialog) {
        CustomSeriesTargetDialog(
            initialTarget = customSeriesTarget,
            onConfirm = { value ->
                showCustomTargetDialog = false
                onSetCustomSeriesTarget(value)
            },
            onDismiss = { showCustomTargetDialog = false },
        )
    }
}

// ---------------------------------------------------------------------------
// Reset confirmation dialog
// ---------------------------------------------------------------------------

@Composable
fun ResetConfirmDialog(
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val palette = TesbihTheme.palette
    val shape = RoundedCornerShape(20.dp)
    Dialog(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.surface)
                .border(1.dp, palette.outlineStrong, shape)
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Text(
                text = "Sayacı sıfırla?",
                style = TextStyle(
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                ),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Aktif sayı ve tur ilerlemesi sıfırlanır; günlük toplam ve aşınma sayaçları korunur.",
                style = TextStyle(
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                ),
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.accent)
                    .clickable(role = Role.Button, onClick = onConfirm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Sıfırla",
                    style = TextStyle(
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.onAccent,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onDismissRequest),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Vazgeç",
                    style = TextStyle(
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CustomSeriesTargetDialog(
    initialTarget: Int?,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = TesbihTheme.palette
    var targetInput by rememberSaveable(initialTarget) {
        mutableStateOf(initialTarget?.toString() ?: "")
    }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    val quickTargets = remember { listOf(129, 313, 500, 1000) }
    val shape = RoundedCornerShape(20.dp)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.surface)
                .border(1.dp, palette.outlineStrong, shape)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Text(
                text = "Özel Hedef",
                style = TextStyle(
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                ),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "1 ile 10000 arasında bir hedef sayısı gir.",
                style = TextStyle(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                ),
            )
            Spacer(Modifier.height(12.dp))
            TesbihTextField(
                value = targetInput,
                onValueChange = { input ->
                    targetInput = input.filter { it.isDigit() }.take(5)
                    errorText = null
                },
                label = "Hedef Sayı",
                placeholder = "Örn. 313",
                isError = errorText != null,
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (preset in quickTargets) {
                    val selected = targetInput.toIntOrNull() == preset
                    val chipShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(chipShape)
                            .background(if (selected) palette.accent else palette.surfaceRaised)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) palette.accent else palette.outlineStrong,
                                shape = chipShape,
                            )
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = {
                                    targetInput = preset.toString()
                                    errorText = null
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = preset.toString(),
                            style = TextStyle(
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) palette.onAccent else palette.textPrimary,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            val error = errorText
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error,
                    style = TextStyle(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.danger,
                    ),
                )
            }
            Spacer(Modifier.height(14.dp))
            PrimaryActionButton(
                text = "Onayla",
                glyph = TesbihGlyph.Check,
                onClick = {
                    val value = parseCustomSeriesTarget(targetInput)
                    if (value == null) {
                        errorText = if (targetInput.isBlank()) {
                            "Hedef sayı boş olamaz."
                        } else {
                            "Hedef sayı 1 ile 10000 arasında olmalı."
                        }
                    } else {
                        onConfirm(value)
                    }
                },
            )
            Spacer(Modifier.height(4.dp))
            SecondaryTextButton(
                text = "Vazgeç",
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun BeadCutOptionRow(
    beadCut: BeadCut,
    material: BeadMaterial,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = TesbihTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(if (selected) palette.surfaceRaised else palette.surface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) palette.accent else palette.outlineStrong,
                shape = shape,
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TesbihBeadSwatch(
            material = material,
            beadCut = beadCut,
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = beadCut.displayName,
                style = TextStyle(
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = beadCut.description,
                style = TextStyle(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = palette.textSecondary,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            TesbihGlyphIcon(
                glyph = TesbihGlyph.Check,
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.2.dp,
            )
        }
    }
}

@Composable
private fun MaterialOptionRow(
    material: BeadMaterial,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = TesbihTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(if (selected) palette.surfaceRaised else palette.surface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) palette.accent else palette.outlineStrong,
                shape = shape,
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TesbihBeadSwatch(material = material, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = material.displayName,
            style = TextStyle(
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            ),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (selected) {
            Spacer(Modifier.width(8.dp))
            TesbihGlyphIcon(
                glyph = TesbihGlyph.Check,
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.2.dp,
            )
        }
    }
}

@Composable
private fun SeriesSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = TesbihTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(shape)
            .background(if (selected) palette.accent else palette.surface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) palette.accent else palette.outlineStrong,
                shape = shape,
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextStyle(
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) palette.onAccent else palette.textPrimary,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsGroupLabel(text: String) {
    val palette = TesbihTheme.palette
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(
            fontWeight = FontWeight.SemiBold,
            color = palette.textSecondary,
        ),
    )
}

@Composable
private fun SettingsGroupCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = TesbihTheme.palette
    val shape = RoundedCornerShape(16.dp)
    val borderColor = if (palette.oledBlack) palette.outlineStrong else palette.outline
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surfaceRaised)
            .border(1.dp, borderColor, shape),
        content = content,
    )
}

@Composable
private fun SettingRowDivider() {
    val palette = TesbihTheme.palette
    HorizontalDivider(
        modifier = Modifier.padding(start = 50.dp, end = 14.dp),
        thickness = 1.dp,
        color = palette.outline,
    )
}

@Composable
private fun SettingLeadingIcon(glyph: TesbihGlyph) {
    val palette = TesbihTheme.palette
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        TesbihGlyphIcon(
            glyph = glyph,
            tint = palette.textSecondary,
            modifier = Modifier.size(22.dp),
            strokeWidth = 1.8.dp,
        )
    }
}

@Composable
private fun ToggleSettingRow(
    label: String,
    description: String,
    glyph: TesbihGlyph,
    checked: Boolean,
    hapticsLevel: HapticsLevel,
    onToggle: () -> Unit,
) {
    val palette = TesbihTheme.palette
    val performHaptic = rememberSettingsHapticFeedback()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = {
                    performHaptic(
                        SettingsHapticsPolicy.toggleCue(
                            currentLevel = hapticsLevel,
                            checkedAfterToggle = !checked,
                        )
                    )
                    onToggle()
                },
            )
            .padding(vertical = 8.dp, horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingLeadingIcon(glyph = glyph)
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp),
        ) {
            Text(
                text = label,
                style = TextStyle(
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = description,
                style = TextStyle(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                ),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                checkedBorderColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.surface,
                uncheckedBorderColor = palette.outlineStrong,
            ),
        )
    }
}

@Composable
private fun WearPatinaStatusRow(
    material: BeadMaterial,
    wearLifetime: Long,
    wearSeed: Long,
    wearEnabled: Boolean,
) {
    val palette = TesbihTheme.palette
    val reducedMotion = rememberReducedMotion()
    val summary = remember(wearLifetime, wearSeed) {
        wearSummary(lifetimeTotal = wearLifetime, materialSeed = wearSeed)
    }
    // Disabled wear keeps the row visible but dimmed; graphicsLayer keeps the
    // fade on the GPU without triggering relayout.
    val contentAlpha by animateFloatAsState(
        targetValue = if (wearEnabled) 1f else 0.45f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else 180,
            easing = FastOutSlowInEasing,
        ),
        label = "wearPatinaAlpha",
    )
    val progress by animateFloatAsState(
        targetValue = summary.progress,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else 180,
            easing = FastOutSlowInEasing,
        ),
        label = "wearPatinaProgress",
    )
    val statusLabel = if (summary.hasWear) {
        "${summary.levelLabel} · ${summary.percentLabel}"
    } else {
        "Henüz aşınma yok"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = contentAlpha }
            .padding(start = 50.dp, end = 14.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = material.displayName,
                style = TextStyle(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                ),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = statusLabel,
                style = TextStyle(
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        // Track uses palette.outline so it stays visible on the pure-black OLED
        // surface; the fill scales on the GPU to avoid per-count relayout.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.outline),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .graphicsLayer {
                        scaleX = progress.coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .background(palette.accent, RoundedCornerShape(2.dp)),
            )
        }
        if (!wearEnabled) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Sayaçlar korunur",
                style = TextStyle(
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                ),
            )
        }
    }
}

@Composable
private fun HapticsLevelRow(
    level: HapticsLevel,
    leadingGlyph: TesbihGlyph,
    onSelect: (HapticsLevel) -> Unit,
) {
    val palette = TesbihTheme.palette
    val performHaptic = rememberSettingsHapticFeedback()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp, horizontal = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            SettingLeadingIcon(glyph = leadingGlyph)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Titreşim",
                    style = TextStyle(
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Her tanede kısa tık; dönümlerde belirgin çift vuruş.",
                    style = TextStyle(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in HapticsLevel.values()) {
                val selected = option == level
                val shape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(shape)
                        .background(if (selected) palette.accent else palette.surface)
                        .border(
                            width = 1.dp,
                            color = if (selected) palette.accent else palette.outlineStrong,
                            shape = shape,
                        )
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = {
                                performHaptic(
                                    SettingsHapticsPolicy.hapticsLevelSelectionCue(
                                        current = level,
                                        target = option,
                                    )
                                )
                                onSelect(option)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = option.displayName,
                        style = TextStyle(
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) palette.onAccent else palette.textPrimary,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyTotalSummary(
    dailyTotal: Int,
    selectedMaterialTotal: Long,
) {
    val palette = TesbihTheme.palette
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surfaceRaised)
            .border(1.dp, palette.outlineStrong, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bugünkü Toplam",
                    style = TextStyle(
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Sıfırlama günlük toplamı etkilemez.",
                    style = TextStyle(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                    ),
                )
            }
            Spacer(Modifier.width(12.dp))
            Row {
                Text(
                    text = dailyTotal.toString(),
                    style = TextStyle(
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent,
                        fontFeatureSettings = "tnum",
                    ),
                    modifier = Modifier.alignByBaseline(),
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "bugün",
                    style = TextStyle(
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                    ),
                    modifier = Modifier.alignByBaseline(),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(
            thickness = 1.dp,
            color = palette.outline,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Seçili malzeme toplamı: $selectedMaterialTotal",
            style = TextStyle(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------------------
// Custom high-contrast input
// ---------------------------------------------------------------------------

@Composable
private fun TesbihTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
) {
    val palette = TesbihTheme.palette
    val focusManager = LocalFocusManager.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val borderColor = when {
        isError -> palette.danger
        focused -> palette.accent
        else -> palette.outlineStrong
    }
    val borderWidth = if (focused || isError) 1.5.dp else 1.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = TextStyle(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isError) palette.danger else palette.textSecondary,
            ),
        )
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            textStyle = TextStyle(
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
            ),
            singleLine = true,
            cursorBrush = SolidColor(palette.accent),
            interactionSource = interaction,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = KeyboardActions(
                onDone = { focusManager.clearFocus() },
                onGo = { focusManager.clearFocus() },
                onSearch = { focusManager.clearFocus() },
                onSend = { focusManager.clearFocus() },
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
            ),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(shape)
                        .background(palette.surfaceRaised)
                        .border(borderWidth, borderColor, shape)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = TextStyle(
                                fontSize = 17.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Normal,
                                color = palette.textSecondary,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
    }
}
