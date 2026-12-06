package com.example.simplealarm

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.simplealarm.ui.components.ActiveSequenceCard
import com.example.simplealarm.ui.components.AnimatedTimeReadout
import com.example.simplealarm.ui.components.BreathingStatusDot
import com.example.simplealarm.ui.components.IntervalSegmentedControl
import com.example.simplealarm.ui.components.PrimaryActionButton
import com.example.simplealarm.ui.components.SequencePulseTimeline
import com.example.simplealarm.ui.components.SystemReadinessStrip
import com.example.simplealarm.ui.components.TactileChipButton
import com.example.simplealarm.ui.components.VernierRepetitionRail
import com.example.simplealarm.ui.components.WheelTimePickerDialog
import com.example.simplealarm.ui.theme.LocalChronoPalette
import com.example.simplealarm.ui.theme.SimpleAlarmTheme
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AlarmStore.loadAll(this)
        setContent {
            SimpleAlarmTheme {
                AlarmSetupScreen()
            }
        }
    }
}

private data class ReadinessState(
    val hasNotifications: Boolean,
    val hasExactAlarm: Boolean,
    val hasFullScreenIntent: Boolean,
    val ignoringBatteryOpt: Boolean
)

private fun queryReadiness(context: Context): ReadinessState {
    val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    val exactGranted = AlarmScheduler.canScheduleExact(context)

    val fsiGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.canUseFullScreenIntent() ?: true
    } else {
        true
    }

    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val batteryOk = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    return ReadinessState(
        hasNotifications = notifGranted,
        hasExactAlarm = exactGranted,
        hasFullScreenIntent = fsiGranted,
        ignoringBatteryOpt = batteryOk
    )
}

@Composable
fun AlarmSetupScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LocalChronoPalette.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedHour by rememberSaveable { mutableIntStateOf(5) }
    var selectedMinute by rememberSaveable { mutableIntStateOf(0) }
    var repetitions by rememberSaveable { mutableIntStateOf(5) }
    var intervalMinutes by rememberSaveable { mutableIntStateOf(1) }
    var alarmLabel by rememberSaveable { mutableStateOf("") }
    var showTimePicker by remember { mutableStateOf(false) }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var readiness by remember { mutableStateOf(queryReadiness(context)) }
    val activeSequences by AlarmStore.sequences.collectAsState()
    val activeRing by AlarmRuntimeState.activeRing.collectAsState()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        readiness = queryReadiness(context)
    }

    // Refresh permissions and active alarms whenever returning from system settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                readiness = queryReadiness(context)
                AlarmStore.loadAll(context)
                nowMillis = System.currentTimeMillis()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Minute-aligned wall-clock ticker avoids 60x/min redundant recompositions while staying exact.
    LaunchedEffect(Unit) {
        while (true) {
            val current = System.currentTimeMillis()
            nowMillis = current
            AlarmStore.loadAll(context, pruneExpired = true)
            val delayToNextMinute = (60_000L - (current % 60_000L)).coerceIn(1_000L, 60_000L)
            delay(delayToNextMinute)
        }
    }

    val readinessIssues = remember(readiness) {
        buildList<Pair<String, () -> Unit>> {
            if (!readiness.hasNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add("Izin notifikasi belum aktif (wajib agar alarm muncul)" to {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                })
            }
            if (!readiness.hasExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add("Izin alarm presisi diperlukan agar tepat detik" to {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        )
                    }
                })
            }
            if (!readiness.hasFullScreenIntent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add("Izin layar penuh saat terkunci belum aktif" to {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        )
                    }
                })
            }
            if (!readiness.ignoringBatteryOpt) {
                add("Optimasi baterai aktif (disarankan tanpa batas agar tidak mati di OEM)" to {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        )
                    }
                })
            }
        }
    }

    val previewTriggerMillis = remember(selectedHour, selectedMinute, nowMillis / 60_000L) {
        AlarmCalculator.computeBaseTriggerMillis(selectedHour, selectedMinute, nowMillis)
    }
    val previewCountdown = AlarmCalculator.formatCountdown(previewTriggerMillis, nowMillis)
    val endPair = AlarmCalculator.computeEndHourMinute(
        selectedHour,
        selectedMinute,
        repetitions,
        intervalMinutes
    )
    val startFormatted = AlarmCalculator.formatTime(selectedHour, selectedMinute)
    val endFormatted = AlarmCalculator.formatTime(endPair.first, endPair.second)

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
        containerColor = palette.canvas,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = innerPadding.calculateTopPadding() + 16.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header bar
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "SIMPLE MULTI ALARM",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Alarm Sekuensial",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.inkPrimary
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.panel,
                        border = BorderStroke(1.dp, palette.hairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BreathingStatusDot(active = activeSequences.isNotEmpty())
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = if (activeSequences.isEmpty()) {
                                    "SIAGA"
                                } else {
                                    "${activeSequences.size} AKTIF"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkPrimary
                            )
                        }
                    }
                }
            }

            // Live ringing banner if an alarm is currently active in background
            item(key = "active_ring_banner") {
                val ringing = activeRing
                AnimatedVisibility(
                    visible = ringing != null,
                    enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    if (ringing != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(context, AlarmRingingActivity::class.java).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                                                putExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, ringing.sequenceId)
                                                putExtra(AlarmScheduler.EXTRA_ALARM_INDEX, ringing.index)
                                                putExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, ringing.totalCount)
                                                putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, ringing.label)
                                            }
                                        )
                                    }
                                },
                            shape = RoundedCornerShape(14.dp),
                            color = palette.accent,
                            contentColor = palette.onAccent
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "ALARM SEDANG BERBUNYI (${ringing.index}/${ringing.totalCount})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.onAccent,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (ringing.label.isNotBlank()) {
                                            "${ringing.label} - ketuk untuk membuka layar dering"
                                        } else {
                                            "Ketuk untuk membuka layar dering"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.onAccent.copy(alpha = 0.88f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "BUKA",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.onAccent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // System readiness strip (auto-hides when all checks pass)
            item(key = "readiness") {
                SystemReadinessStrip(issues = readinessIssues)
            }

            // Hero Time Instrument Panel
            item(key = "time_panel") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = palette.panel,
                    border = BorderStroke(1.dp, palette.hairline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "WAKTU PEMICU",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkMuted
                            )
                            Text(
                                text = "KETUK ANGKA UNTUK RODA",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.inkMuted
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { showTimePicker = true }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedTimeReadout(
                                hour = selectedHour,
                                minute = selectedMinute,
                                fontSize = 74.sp,
                                pulseColon = false
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Precision quick adjustments
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TactileChipButton(
                                label = "-15m",
                                onClick = {
                                    val shifted = AlarmCalculator.shiftTime(selectedHour, selectedMinute, -15)
                                    selectedHour = shifted.first
                                    selectedMinute = shifted.second
                                },
                                modifier = Modifier.weight(1f)
                            )
                            TactileChipButton(
                                label = "-1m",
                                onClick = {
                                    val shifted = AlarmCalculator.shiftTime(selectedHour, selectedMinute, -1)
                                    selectedHour = shifted.first
                                    selectedMinute = shifted.second
                                },
                                modifier = Modifier.weight(1f)
                            )
                            TactileChipButton(
                                label = "+1m",
                                onClick = {
                                    val shifted = AlarmCalculator.shiftTime(selectedHour, selectedMinute, 1)
                                    selectedHour = shifted.first
                                    selectedMinute = shifted.second
                                },
                                modifier = Modifier.weight(1f)
                            )
                            TactileChipButton(
                                label = "+15m",
                                onClick = {
                                    val shifted = AlarmCalculator.shiftTime(selectedHour, selectedMinute, 15)
                                    selectedHour = shifted.first
                                    selectedMinute = shifted.second
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Compact optional label field
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.recessed)
                                .padding(horizontal = 14.dp, vertical = 11.dp)
                        ) {
                            if (alarmLabel.isEmpty()) {
                                Text(
                                    text = "Label opsional (misal: Bangun Subuh)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = alarmLabel,
                                onValueChange = { input ->
                                    if (input.length <= AlarmLimits.MAX_LABEL_LENGTH) {
                                        alarmLabel = input.replace('\n', ' ')
                                    }
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = palette.inkPrimary
                                ),
                                cursorBrush = SolidColor(palette.accent),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Sequence Controls Panel (Repetitions Vernier + Interval + Live Pulse Timeline)
            item(key = "sequence_panel") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = palette.panel,
                    border = BorderStroke(1.dp, palette.hairline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "JUMLAH DERING",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.inkMuted
                                )
                                Text(
                                    text = "Geser atau ketuk skala",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkSecondary
                                )
                            }
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = String.format(Locale.US, "%02d", repetitions),
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.accent
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "KALI",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.inkSecondary,
                                    modifier = Modifier.padding(bottom = 5.dp)
                                )
                            }
                        }

                        VernierRepetitionRail(
                            value = repetitions,
                            minValue = AlarmLimits.MIN_REPETITIONS,
                            maxValue = AlarmLimits.MAX_REPETITIONS,
                            onValueChange = { repetitions = it }
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "JEDA ANTAR DERING",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkMuted
                            )
                            IntervalSegmentedControl(
                                presets = AlarmLimits.INTERVAL_PRESETS,
                                selectedMinutes = intervalMinutes,
                                onSelect = { intervalMinutes = it }
                            )
                        }

                        SequencePulseTimeline(
                            startHour = selectedHour,
                            startMinute = selectedMinute,
                            repetitions = repetitions,
                            intervalMinutes = intervalMinutes,
                            countdownLabel = previewCountdown
                        )
                    }
                }
            }

            // Primary Arm Action
            item(key = "arm_button") {
                PrimaryActionButton(
                    text = "AKTIFKAN RENTETAN ALARM",
                    subtitle = if (repetitions == 1) {
                        "1 alarm pukul $startFormatted ($previewCountdown)"
                    } else {
                        "$repetitions alarm: $startFormatted s.d $endFormatted (tiap $intervalMinutes mnt)"
                    },
                    onClick = {
                        if (!AlarmScheduler.canScheduleExact(context) &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                )
                            }
                            scope.launch {
                                snackbarHostState.showSnackbar("Izinkan alarm presisi terlebih dahulu.")
                            }
                            return@PrimaryActionButton
                        }

                        if (activeSequences.size >= AlarmLimits.MAX_ACTIVE_SEQUENCES) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "Maksimal ${AlarmLimits.MAX_ACTIVE_SEQUENCES} rentetan aktif tercapai. Batalkan salah satu dulu."
                                )
                            }
                            return@PrimaryActionButton
                        }

                        if (!readiness.hasNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }

                        val scheduled = AlarmScheduler.scheduleSequentialAlarms(
                            context = context,
                            hour = selectedHour,
                            minute = selectedMinute,
                            repetitions = repetitions,
                            intervalMinutes = intervalMinutes,
                            label = alarmLabel
                        )
                        nowMillis = System.currentTimeMillis()
                        alarmLabel = ""
                        scope.launch {
                            val summary = if (scheduled.repetitions == 1) {
                                "Alarm $startFormatted aktif."
                            } else {
                                "${scheduled.repetitions} alarm ($startFormatted - $endFormatted) aktif."
                            }
                            snackbarHostState.showSnackbar(summary)
                        }
                    }
                )
            }

            // Active Sequences Section Header
            item(key = "active_header") {
                AnimatedVisibility(
                    visible = activeSequences.isNotEmpty(),
                    enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "RENTETAN TERJADWAL",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.inkMuted
                        )
                        Text(
                            text = "${activeSequences.size} grup",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkSecondary
                        )
                    }
                }
            }

            // Active Sequences List
            items(
                items = activeSequences,
                key = { it.id }
            ) { sequence ->
                ActiveSequenceCard(
                    sequence = sequence,
                    nowMillis = nowMillis,
                    onCancel = {
                        AlarmScheduler.cancelSequence(context, sequence.id)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                "Rentetan ${AlarmCalculator.formatTime(sequence.startHour, sequence.startMinute)} dibatalkan."
                            )
                        }
                    },
                    modifier = Modifier.animateItem()
                )
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showTimePicker) {
        WheelTimePickerDialog(
            initialHour = selectedHour,
            initialMinute = selectedMinute,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                selectedHour = h
                selectedMinute = m
                showTimePicker = false
            }
        )
    }
}
