package com.example.simplealarm.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.simplealarm.AlarmCalculator
import com.example.simplealarm.AlarmLimits
import com.example.simplealarm.AlarmSequence
import com.example.simplealarm.ui.theme.LocalChronoPalette
import com.example.simplealarm.ui.theme.LocalReducedMotion
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun BreathingStatusDot(
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val reducedMotion = LocalReducedMotion.current
    val dotColor by animateColorAsState(
        targetValue = if (active) palette.readyGreen else palette.inkMuted,
        animationSpec = tween(260),
        label = "statusDotColor"
    )

    val pulseAlphaState: State<Float>? = if (active && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "statusDotPulse")
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "statusPulseAlpha"
        )
    } else {
        null
    }

    Box(modifier = modifier.size(12.dp), contentAlignment = Alignment.Center) {
        if (active) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .graphicsLayer { alpha = pulseAlphaState?.value ?: 0.4f }
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.35f))
            )
        }
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
    }
}

@Composable
fun AnimatedTimeReadout(
    hour: Int,
    minute: Int,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 74.sp,
    color: Color = LocalChronoPalette.current.inkPrimary,
    colonColor: Color = LocalChronoPalette.current.accent,
    pulseColon: Boolean = false
) {
    val formatted = AlarmCalculator.formatTime(hour, minute)
    val reducedMotion = LocalReducedMotion.current

    val colonAlphaState: State<Float>? = if (pulseColon && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "colonTick")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "colonAlpha"
        )
    } else {
        null
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        SplitRollDigit(digit = formatted[0], fontSize = fontSize, color = color)
        SplitRollDigit(digit = formatted[1], fontSize = fontSize, color = color)
        Text(
            text = ":",
            fontSize = fontSize * 0.86f,
            fontWeight = FontWeight.Light,
            color = colonColor,
            modifier = Modifier
                .padding(horizontal = 3.dp)
                .offset(y = (-3).dp)
                .graphicsLayer { alpha = colonAlphaState?.value ?: 1f }
        )
        SplitRollDigit(digit = formatted[3], fontSize = fontSize, color = color)
        SplitRollDigit(digit = formatted[4], fontSize = fontSize, color = color)
    }
}

@Composable
fun SplitRollDigit(
    digit: Char,
    fontSize: TextUnit,
    color: Color
) {
    val reducedMotion = LocalReducedMotion.current
    AnimatedContent(
        targetState = digit,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(120)) togetherWith fadeOut(tween(120))
            } else {
                val upward = (targetState > initialState && !(initialState == '0' && targetState == '9')) ||
                    (initialState == '9' && targetState == '0')
                val enterOffset: (Int) -> Int = { height -> if (upward) height / 2 else -height / 2 }
                val exitOffset: (Int) -> Int = { height -> if (upward) -height / 2 else height / 2 }
                (slideInVertically(
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
                    initialOffsetY = enterOffset
                ) + fadeIn(tween(140))) togetherWith (slideOutVertically(
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 560f),
                    targetOffsetY = exitOffset
                ) + fadeOut(tween(110))) using SizeTransform(clip = false)
            }
        },
        label = "splitRollDigit"
    ) { targetDigit ->
        Text(
            text = targetDigit.toString(),
            fontSize = fontSize,
            fontWeight = FontWeight.Light,
            letterSpacing = (-2).sp,
            color = color,
            style = MaterialTheme.typography.displayLarge.copy(
                fontSize = fontSize,
                fontWeight = FontWeight.Light,
                fontFeatureSettings = "tnum"
            )
        )
    }
}

@Composable
fun TactileChipButton(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 620f),
        label = "chipScale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.recessed,
        animationSpec = tween(180),
        label = "chipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.hairline,
        animationSpec = tween(180),
        label = "chipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) palette.onAccent else palette.inkSecondary,
        animationSpec = tween(180),
        label = "chipText"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onClick()
                }
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
fun VernierRepetitionRail(
    value: Int,
    minValue: Int,
    maxValue: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val currentOnChange by rememberUpdatedState(onValueChange)

    var widthPx by remember { mutableIntStateOf(1) }
    var lastHapticValue by remember { mutableIntStateOf(value) }
    val totalSteps = (maxValue - minValue).coerceAtLeast(1)

    val animatedIndex by animateFloatAsState(
        targetValue = (value - minValue).toFloat(),
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "vernierPosition"
    )

    fun dispatchPosition(x: Float) {
        val horizontalPad = widthPx * 0.04f
        val usable = (widthPx - horizontalPad * 2f).coerceAtLeast(1f)
        val fraction = ((x - horizontalPad) / usable).coerceIn(0f, 1f)
        val next = (minValue + (fraction * totalSteps).roundToInt()).coerceIn(minValue, maxValue)
        if (next != lastHapticValue) {
            lastHapticValue = next
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            currentOnChange(next)
        }
    }

    LaunchedEffect(value) {
        lastHapticValue = value
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.recessed)
                .border(1.dp, palette.hairline, RoundedCornerShape(14.dp))
                .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                .pointerInput(minValue, maxValue) {
                    detectTapGestures { offset ->
                        dispatchPosition(offset.x)
                    }
                }
                .pointerInput(minValue, maxValue) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> dispatchPosition(offset.x) },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dispatchPosition(change.position.x)
                        }
                    )
                }
                .semantics {
                    contentDescription = "Jumlah dering $value dari $maxValue"
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padX = size.width * 0.04f
                val trackWidth = (size.width - padX * 2f).coerceAtLeast(1f)
                val baselineY = size.height * 0.76f
                val stepX = trackWidth / totalSteps.toFloat()

                // Base hairline rail
                drawLine(
                    color = palette.hairline,
                    start = Offset(padX, baselineY),
                    end = Offset(size.width - padX, baselineY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Active span fill
                val thumbX = padX + (animatedIndex * stepX)
                drawLine(
                    color = palette.accent,
                    start = Offset(padX, baselineY),
                    end = Offset(thumbX, baselineY),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Vernier ruler notches with proximity elevation
                for (i in 0..totalSteps) {
                    val x = padX + (i * stepX)
                    val dist = abs(i - animatedIndex)
                    val proximity = exp(-(dist * dist) / 2.2f)
                    val isMajor = (minValue + i) % 5 == 0 || i == 0 || i == totalSteps
                    val baseHeight = if (isMajor) 14.dp.toPx() else 8.dp.toPx()
                    val height = baseHeight + (14.dp.toPx() * proximity)
                    val notchColor = when {
                        dist < 0.45f -> palette.accent
                        i <= animatedIndex -> palette.inkPrimary.copy(alpha = 0.78f)
                        else -> palette.inkMuted.copy(alpha = 0.55f)
                    }
                    val strokeW = if (dist < 0.45f) 3.dp.toPx() else if (isMajor) 2.dp.toPx() else 1.5.dp.toPx()
                    drawLine(
                        color = notchColor,
                        start = Offset(x, baselineY - 4.dp.toPx()),
                        end = Offset(x, baselineY - 4.dp.toPx() - height),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }

                // Precision brass/vermilion dial marker
                drawCircle(
                    color = palette.panel,
                    radius = 7.dp.toPx(),
                    center = Offset(thumbX, baselineY)
                )
                drawCircle(
                    color = palette.accent,
                    radius = 5.dp.toPx(),
                    center = Offset(thumbX, baselineY)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf(minValue, 5, 10, maxValue).distinct().filter { it in minValue..maxValue }.forEach { mark ->
                Text(
                    text = String.format(Locale.US, "%02d", mark),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (value == mark) palette.accent else palette.inkMuted,
                    fontWeight = if (value == mark) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button
                        ) {
                            if (mark != value) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                currentOnChange(mark)
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
fun IntervalSegmentedControl(
    presets: List<Int>,
    selectedMinutes: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val selectedIndex = presets.indexOf(selectedMinutes).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.recessed)
            .border(1.dp, palette.hairline, RoundedCornerShape(12.dp))
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / presets.size.coerceAtLeast(1)
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 500f),
            label = "intervalPillOffset"
        )

        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(9.dp))
                .background(palette.panelElevated)
                .border(1.dp, palette.hairline, RoundedCornerShape(9.dp))
        )

        Row(modifier = Modifier.fillMaxSize()) {
            presets.forEach { preset ->
                val isSelected = preset == selectedMinutes
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) palette.inkPrimary else palette.inkMuted,
                    animationSpec = tween(160),
                    label = "intervalTextColor"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.RadioButton
                        ) {
                            if (!isSelected) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSelect(preset)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$preset mnt",
                        style = MaterialTheme.typography.labelMedium,
                        color = labelColor,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
fun SequencePulseTimeline(
    startHour: Int,
    startMinute: Int,
    repetitions: Int,
    intervalMinutes: Int,
    countdownLabel: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val reducedMotion = LocalReducedMotion.current
    val endPair = AlarmCalculator.computeEndHourMinute(startHour, startMinute, repetitions, intervalMinutes)
    val startStr = AlarmCalculator.formatTime(startHour, startMinute)
    val endStr = AlarmCalculator.formatTime(endPair.first, endPair.second)
    val totalSpanMinutes = (repetitions - 1) * intervalMinutes

    val animatedCount by animateFloatAsState(
        targetValue = repetitions.toFloat(),
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
        label = "timelineCount"
    )

    val sweepPhaseState: State<Float>? = if (!reducedMotion) {
        val transition = rememberInfiniteTransition(label = "timelineSweep")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sweepProgress"
        )
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.recessed)
            .border(1.dp, palette.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "POLA RENTETAN",
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted
            )
            Text(
                text = countdownLabel,
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
        ) {
            val maxSlots = AlarmLimits.MAX_REPETITIONS
            val gap = 4.dp.toPx()
            val barWidth = ((size.width - (gap * (maxSlots - 1))) / maxSlots).coerceAtLeast(3.dp.toPx())
            val sweepPhase = sweepPhaseState?.value ?: -1f
            val activePosition = if (sweepPhase >= 0f) sweepPhase * (repetitions - 1).coerceAtLeast(1) else -10f

            for (i in 0 until maxSlots) {
                val presence = (animatedCount - i).coerceIn(0f, 1f)
                val x = i * (barWidth + gap)
                val isFirst = i == 0
                val isLast = i == repetitions - 1
                val highlightBoost = if (presence > 0.5f && sweepPhase >= 0f) {
                    val d = abs(i - activePosition)
                    exp(-(d * d) / 1.8f) * 0.35f
                } else {
                    0f
                }

                val inactiveHeight = 6.dp.toPx()
                val activeHeight = when {
                    isFirst || isLast -> size.height * 0.92f
                    else -> size.height * (0.62f + highlightBoost)
                }
                val barHeight = inactiveHeight + (activeHeight - inactiveHeight) * presence
                val topY = size.height - barHeight

                val barColor = when {
                    presence < 0.05f -> palette.hairline.copy(alpha = 0.6f)
                    isFirst -> palette.accent
                    isLast -> palette.inkPrimary
                    else -> palette.accent.copy(alpha = (0.48f + highlightBoost).coerceIn(0.45f, 0.95f))
                }

                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, topY),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (repetitions == 1) {
                    "1 dering tepat pukul $startStr"
                } else {
                    "$startStr -> $endStr"
                },
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkPrimary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (repetitions == 1) {
                    "Tunggal"
                } else {
                    "$repetitions dering / $totalSpanMinutes mnt"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkSecondary
            )
        }
    }
}

@Composable
fun PrimaryActionButton(
    text: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
        label = "primaryBtnScale"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = RoundedCornerShape(16.dp),
        color = palette.accent,
        contentColor = palette.onAccent,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button
                ) {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onClick()
                }
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = palette.onAccent
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onAccent.copy(alpha = 0.84f)
                )
            }
        }
    }
}

@Composable
fun ActiveSequenceCard(
    sequence: AlarmSequence,
    nowMillis: Long,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val remaining = remember(sequence, nowMillis) {
        AlarmCalculator.remainingSlots(sequence, nowMillis)
    }
    val nextTrigger = remaining.firstOrNull()?.triggerAtMillis ?: AlarmCalculator.lastTriggerMillis(sequence)
    val startText = AlarmCalculator.formatTime(sequence.startHour, sequence.startMinute)
    val endPair = AlarmCalculator.computeEndHourMinute(
        sequence.startHour,
        sequence.startMinute,
        sequence.repetitions,
        sequence.intervalMinutes
    )
    val endText = AlarmCalculator.formatTime(endPair.first, endPair.second)
    val countdown = AlarmCalculator.formatCountdown(nextTrigger, nowMillis)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.82f, stiffness = 420f)),
        shape = RoundedCornerShape(16.dp),
        color = palette.panel,
        border = BorderStroke(1.dp, palette.hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BreathingStatusDot(active = remaining.isNotEmpty())
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (sequence.repetitions == 1) startText else "$startText - $endText",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum"
                        ),
                        color = palette.inkPrimary
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                val metaText = buildString {
                    append("${remaining.size}/${sequence.repetitions} dering tersisa")
                    if (sequence.repetitions > 1) {
                        append(" | tiap ${sequence.intervalMinutes} mnt")
                    }
                    if (sequence.label.isNotBlank()) {
                        append(" | ${sequence.label}")
                    }
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = countdown,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.recessed,
                border = BorderStroke(1.dp, palette.hairline)
            ) {
                Box(
                    modifier = Modifier
                        .clickable(role = Role.Button) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onCancel()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Batal",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun SystemReadinessStrip(
    issues: List<Pair<String, () -> Unit>>,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    AnimatedVisibility(
        visible = issues.isNotEmpty(),
        enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(),
        exit = shrinkVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.panel,
            border = BorderStroke(1.dp, palette.warnAmber.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.warnAmber)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "KESIAPAN SISTEM (${issues.size} PERLU IZIN)",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.warnAmber,
                        fontWeight = FontWeight.Bold
                    )
                }

                issues.forEach { (title, action) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.recessed)
                            .clickable(role = Role.Button, onClick = action)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.inkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "ATUR",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HoldToConfirmRing(
    title: String,
    subtitle: String,
    holdDurationMs: Int,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    ringSize: Dp = 184.dp,
    accentColor: Color = LocalChronoPalette.current.accent
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val latestOnConfirmed by rememberUpdatedState(onConfirmed)

    var isHolding by remember { mutableStateOf(false) }
    var earlyReleaseHint by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val progressPercent by remember {
        derivedStateOf { (progress.value * 100f).roundToInt() }
    }
    val bezelUnitVectors = remember {
        FloatArray(72).apply {
            for (i in 0 until 36) {
                val angleRad = (i * 10.0 - 90.0) * (PI / 180.0)
                this[i * 2] = cos(angleRad).toFloat()
                this[i * 2 + 1] = sin(angleRad).toFloat()
            }
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = if (isHolding) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 460f),
        label = "holdRingScale"
    )

    LaunchedEffect(earlyReleaseHint) {
        if (earlyReleaseHint) {
            delay(2500L)
            earlyReleaseHint = false
        }
    }

    LaunchedEffect(isHolding) {
        if (isHolding) {
            earlyReleaseHint = false
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            var midTickFired = false
            var highTickFired = false

            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = holdDurationMs,
                    easing = LinearEasing
                )
            ) {
                if (value >= 0.45f && !midTickFired) {
                    midTickFired = true
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                if (value >= 0.80f && !highTickFired) {
                    highTickFired = true
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }

            if (isHolding && progress.value >= 0.99f) {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                latestOnConfirmed()
            }
        } else {
            if (progress.value in 0.05f..0.98f) {
                earlyReleaseHint = true
            }
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f)
            )
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(ringSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .pointerInput(holdDurationMs) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        isHolding = true
                        waitForUpOrCancellation()
                        isHolding = false
                    }
                }
                .semantics {
                    contentDescription = "$title. $subtitle"
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerRadius = (size.minDimension / 2f) - 10.dp.toPx()
                val strokeWidth = 6.dp.toPx()

                // Recessed circular instrument well
                drawCircle(
                    color = palette.panel,
                    radius = outerRadius,
                    center = center
                )

                // Subtle 36-tick chronometer bezel markings (precomputed unit vectors)
                val currentProgress = progress.value
                val majorInner = outerRadius - 14.dp.toPx()
                val minorInner = outerRadius - 10.dp.toPx()
                val tickOuter = outerRadius - 5.dp.toPx()
                val majorStroke = 2.dp.toPx()
                val minorStroke = 1.dp.toPx()
                for (i in 0 until 36) {
                    val isMajor = i % 3 == 0
                    val tickInner = if (isMajor) majorInner else minorInner
                    val cosA = bezelUnitVectors[i * 2]
                    val sinA = bezelUnitVectors[i * 2 + 1]
                    val start = Offset(center.x + cosA * tickInner, center.y + sinA * tickInner)
                    val end = Offset(center.x + cosA * tickOuter, center.y + sinA * tickOuter)
                    val passed = (i / 36f) <= currentProgress
                    drawLine(
                        color = if (passed && currentProgress > 0.01f) accentColor else palette.hairline,
                        start = start,
                        end = end,
                        strokeWidth = if (isMajor) majorStroke else minorStroke,
                        cap = StrokeCap.Round
                    )
                }

                // Track ring
                drawCircle(
                    color = palette.hairline,
                    radius = outerRadius,
                    center = center,
                    style = Stroke(width = strokeWidth)
                )

                // Active progress arc
                if (currentProgress > 0.005f) {
                    val topLeft = Offset(center.x - outerRadius, center.y - outerRadius)
                    val arcSize = Size(outerRadius * 2f, outerRadius * 2f)
                    drawArc(
                        color = accentColor,
                        startAngle = -90f,
                        sweepAngle = 360f * currentProgress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 20.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.inkPrimary,
                    letterSpacing = 0.8.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isHolding) {
                        "$progressPercent%"
                    } else {
                        subtitle
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isHolding) accentColor else palette.inkSecondary
                )
            }
        }

        AnimatedVisibility(
            visible = earlyReleaseHint,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(250))
        ) {
            Text(
                text = "Tahan terus hingga lingkaran penuh",
                style = MaterialTheme.typography.labelSmall,
                color = palette.warnAmber,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
    }
}

@Composable
fun HoldToConfirmBar(
    label: String,
    holdDurationMs: Int,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val latestOnConfirmed by rememberUpdatedState(onConfirmed)

    var isHolding by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val progressPercent by remember {
        derivedStateOf { (progress.value * 100f).roundToInt() }
    }

    LaunchedEffect(isHolding) {
        if (isHolding) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = holdDurationMs, easing = LinearEasing)
            )
            if (isHolding && progress.value >= 0.99f) {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                latestOnConfirmed()
            }
        } else {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.panel)
            .border(1.dp, palette.hairline, RoundedCornerShape(14.dp))
            .pointerInput(holdDurationMs) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isHolding = true
                    waitForUpOrCancellation()
                    isHolding = false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (progress.value > 0.005f) {
                drawRect(
                    color = palette.accent.copy(alpha = 0.28f),
                    size = Size(size.width * progress.value, size.height)
                )
            }
        }
        Text(
            text = if (isHolding) "$label ($progressPercent%)" else label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isHolding) palette.inkPrimary else palette.inkSecondary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun AcousticPulseRings(
    modifier: Modifier = Modifier,
    ringColor: Color = LocalChronoPalette.current.accent
) {
    val reducedMotion = LocalReducedMotion.current
    val phaseState: State<Float>? = if (!reducedMotion) {
        val transition = rememberInfiniteTransition(label = "acousticPulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "acousticPhase"
        )
    } else {
        null
    }

    Canvas(modifier = modifier) {
        val phase = phaseState?.value ?: 0.35f
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = size.minDimension * 0.48f
        val minRadius = size.minDimension * 0.14f

        for (i in 0 until 3) {
            val p = (phase + i / 3f) % 1f
            val radius = minRadius + (maxRadius - minRadius) * p
            val alpha = ((1f - p) * (1f - p) * 0.45f).coerceIn(0f, 0.45f)
            drawCircle(
                color = ringColor.copy(alpha = alpha),
                radius = radius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}

@Composable
fun WheelTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    val palette = LocalChronoPalette.current
    var pickedHour by remember { mutableIntStateOf(AlarmCalculator.clampHour(initialHour)) }
    var pickedMinute by remember { mutableIntStateOf(AlarmCalculator.clampMinute(initialMinute)) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = palette.panel,
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "ATUR WAKTU PEMICU",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkMuted
                )

                Spacer(modifier = Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(192.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Selection lens band
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.recessed)
                            .border(1.dp, palette.hairline, RoundedCornerShape(12.dp))
                    )

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        NumberWheelColumn(
                            range = 0..23,
                            selected = pickedHour,
                            onSelectedChange = { pickedHour = it },
                            modifier = Modifier.width(92.dp)
                        )
                        Text(
                            text = ":",
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        NumberWheelColumn(
                            range = 0..59,
                            selected = pickedMinute,
                            onSelectedChange = { pickedMinute = it },
                            modifier = Modifier.width(92.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TactileChipButton(
                        label = "BATAL",
                        selected = false,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    TactileChipButton(
                        label = "TERAPKAN",
                        selected = true,
                        onClick = { onConfirm(pickedHour, pickedMinute) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun NumberWheelColumn(
    range: IntRange,
    selected: Int,
    onSelectedChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalChronoPalette.current
    val view = LocalView.current
    val items = remember(range) { range.toList() }
    val count = items.size
    val totalItems = remember(count) { AlarmCalculator.circularWheelTotalItems(count) }
    val itemHeight = 48.dp
    val initialVirtualIndex = remember(range) {
        val offset = (selected - range.first).coerceIn(0, items.lastIndex)
        AlarmCalculator.circularWheelInitialIndex(count, offset)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialVirtualIndex)
    val flingBehavior = rememberSnapFlingBehavior(
        lazyListState = listState,
        snapPosition = SnapPosition.Center
    )
    val scope = rememberCoroutineScope()
    val latestSelected by rememberUpdatedState(selected)
    val latestOnSelectedChange by rememberUpdatedState(onSelectedChange)

    val centeredIndex by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            val closest = layout.visibleItemsInfo.minByOrNull { info ->
                abs((info.offset + info.size / 2) - viewportCenter)
            }
            closest?.index ?: listState.firstVisibleItemIndex
        }
    }

    LaunchedEffect(centeredIndex) {
        val valueIndex = AlarmCalculator.circularWheelValueIndex(centeredIndex, count)
        val next = items.getOrNull(valueIndex) ?: return@LaunchedEffect
        if (next != latestSelected) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            latestOnSelectedChange(next)
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = 72.dp),
        modifier = modifier.height(192.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(totalItems) { idx ->
            val value = items[AlarmCalculator.circularWheelValueIndex(idx, count)]
            val distance = abs(idx - centeredIndex)
            val targetAlpha = when (distance) {
                0 -> 1f
                1 -> 0.45f
                else -> 0.18f
            }
            val targetScale = if (distance == 0) 1.08f else 0.88f
            val alpha by animateFloatAsState(
                targetValue = targetAlpha,
                animationSpec = tween(120),
                label = "wheelAlpha"
            )
            val scale by animateFloatAsState(
                targetValue = targetScale,
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
                label = "wheelScale"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        scope.launch { listState.animateScrollToItem(idx) }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = String.format(Locale.US, "%02d", value),
                    fontSize = 30.sp,
                    fontWeight = if (distance == 0) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (distance == 0) palette.inkPrimary else palette.inkSecondary,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum"
                    ),
                    modifier = Modifier.graphicsLayer {
                        this.alpha = alpha
                        this.scaleX = scale
                        this.scaleY = scale
                    }
                )
            }
        }
    }
}
