package com.example.simplealarm

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.simplealarm.ui.components.AcousticPulseRings
import com.example.simplealarm.ui.components.AnimatedTimeReadout
import com.example.simplealarm.ui.components.HoldToConfirmBar
import com.example.simplealarm.ui.components.HoldToConfirmRing
import com.example.simplealarm.ui.theme.LocalChronoPalette
import com.example.simplealarm.ui.theme.SimpleAlarmTheme
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.delay

class AlarmRingingActivity : ComponentActivity() {

    private var fallbackRingState by mutableStateOf<ActiveRingState?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setupWakeLockscreen()
        fallbackRingState = extractRingState(intent)

        setContent {
            // Always dark obsidian on lockscreen to avoid harsh glare when waking up.
            SimpleAlarmTheme(forceDark = true) {
                val liveState by AlarmRuntimeState.activeRing.collectAsState()
                val displayed = liveState ?: fallbackRingState

                // Close automatically if dismissed from notification or auto-stop timeout.
                var hadLiveState by remember { mutableStateOf(liveState != null) }
                LaunchedEffect(liveState) {
                    if (liveState != null) {
                        hadLiveState = true
                    } else if (hadLiveState) {
                        finish()
                    }
                }

                // Prevent accidental back swipe from hiding an active ringing alarm.
                BackHandler(enabled = true) {}

                if (displayed != null) {
                    AlarmRingingScreen(
                        ringState = displayed,
                        onDismissCurrent = { dismissRing(displayed, cancelRemaining = false) },
                        onDismissAllRemaining = { dismissRing(displayed, cancelRemaining = true) }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        fallbackRingState = extractRingState(intent)
    }

    private fun extractRingState(source: Intent?): ActiveRingState {
        val sequenceId = source?.getIntExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, -1) ?: -1
        val index = (source?.getIntExtra(AlarmScheduler.EXTRA_ALARM_INDEX, 1) ?: 1).coerceAtLeast(1)
        val total = (source?.getIntExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, 1) ?: 1).coerceAtLeast(index)
        val label = source?.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL).orEmpty()
        return ActiveRingState(
            sequenceId = sequenceId,
            index = index,
            totalCount = total,
            label = label,
            startedAtMillis = System.currentTimeMillis()
        )
    }

    private fun setupWakeLockscreen() {
        // Keep screen awake and render directly over lockscreen without summoning PIN/Pattern prompt.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun dismissRing(state: ActiveRingState, cancelRemaining: Boolean) {
        AlarmScheduler.stopActiveRing(
            context = this,
            sequenceId = state.sequenceId,
            index = state.index,
            totalCount = state.totalCount,
            cancelRemaining = cancelRemaining
        )
        finish()
    }
}

@Composable
fun AlarmRingingScreen(
    ringState: ActiveRingState,
    onDismissCurrent: () -> Unit,
    onDismissAllRemaining: () -> Unit
) {
    val palette = LocalChronoPalette.current
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            val current = System.currentTimeMillis()
            nowMillis = current
            val delayMs = (1000L - (current % 1000L)).coerceAtLeast(200L)
            delay(delayMs)
        }
    }

    val calendar = remember(nowMillis) {
        Calendar.getInstance().apply { timeInMillis = nowMillis }
    }
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val minute = calendar.get(Calendar.MINUTE)
    val second = calendar.get(Calendar.SECOND)
    val remaining = (ringState.totalCount - ringState.index).coerceAtLeast(0)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = palette.canvas
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Subtle concentric chronometer waves behind the hold ring
            AcousticPulseRings(
                modifier = Modifier
                    .size(340.dp)
                    .align(Alignment.Center)
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top sequence status badge + segmented progress bar
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.accentSoft,
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f))
                    ) {
                        AnimatedContent(
                            targetState = ringState.index to ringState.totalCount,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "ringIndexBadge"
                        ) { (idx, total) ->
                            Text(
                                text = "DERING KE-$idx DARI $total",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Segmented progress rail for burst clarity
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (slot in 1..ringState.totalCount) {
                            val segColor = when {
                                slot < ringState.index -> palette.inkMuted.copy(alpha = 0.45f)
                                slot == ringState.index -> palette.accent
                                else -> palette.hairline
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(segColor)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    // Live ticking clock with seconds
                    AnimatedTimeReadout(
                        hour = hour,
                        minute = minute,
                        fontSize = 82.sp,
                        pulseColon = true
                    )

                    Text(
                        text = String.format(Locale.US, ":%02d", second),
                        fontSize = 20.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.inkSecondary
                    )

                    if (ringState.label.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = ringState.label,
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.inkPrimary,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = if (remaining > 0) {
                            "$remaining alarm lanjutan tetap aktif sesuai jadwal."
                        } else {
                            "Ini adalah dering terakhir dalam rentetan."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                // Center tactile hold-to-dismiss ring
                HoldToConfirmRing(
                    title = "MATIKAN",
                    subtitle = "Tahan 1,2 detik",
                    holdDurationMs = 1200,
                    onConfirmed = onDismissCurrent,
                    ringSize = 194.dp
                )

                // Bottom secondary escape hatch: cancel remaining burst only via deliberate 2s hold
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (remaining > 0) {
                        HoldToConfirmBar(
                            label = "TAHAN 2 DETIK: MATIKAN SEMUA SISA ($remaining)",
                            holdDurationMs = 2000,
                            onConfirmed = onDismissAllRemaining
                        )
                    } else {
                        Spacer(modifier = Modifier.height(50.dp))
                    }
                }
            }
        }
    }
}
