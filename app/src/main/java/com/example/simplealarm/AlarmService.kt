package com.example.simplealarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class AlarmService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    @Volatile
    private var fallbackTrack: AudioTrack? = null
    private var fallbackThread: Thread? = null
    @Volatile
    private var fallbackRunning: Boolean = false
    private var audioGeneration: Int = 0
    private var audioStartedForGeneration: Boolean = false

    private var vibrator: Vibrator? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var currentSoundConfig: AlarmSoundConfig = AlarmSoundConfig()
    private var previousAlarmVolume: Int = -1
    private var forcedMaxAlarmVolume: Int = -1

    private sealed class AudioCandidate {
        data class LocalFile(val path: String) : AudioCandidate()
        data class ContentUri(val uri: Uri, val isMusic: Boolean = false) : AudioCandidate()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var crescendoStep: Int = 0
    private var isCleaningUp: Boolean = false

    private var activeSequenceId: Int = -1
    private var activeIndex: Int = 1
    private var activeTotal: Int = 1

    private val autoStopRunnable = Runnable {
        stopAlarmAndFinish(cancelRemaining = false)
    }

    private val prepareWatchdogRunnable = Runnable {
        if (!audioStartedForGeneration && !fallbackRunning) {
            releaseMediaPlayerOnly()
            startSynthesizedFallbackTone()
        }
    }

    private val crescendoRunnable = object : Runnable {
        override fun run() {
            val player = mediaPlayer ?: return
            crescendoStep += 1
            val progress = (crescendoStep.toFloat() / CRESCENDO_STEPS).coerceIn(0f, 1f)
            val fraction = (CRESCENDO_MIN_VOLUME + (1f - CRESCENDO_MIN_VOLUME) * progress)
                .coerceIn(CRESCENDO_MIN_VOLUME, 1f)
            runCatching { player.setVolume(fraction, fraction) }
            if (crescendoStep < CRESCENDO_STEPS) {
                mainHandler.postDelayed(this, CRESCENDO_STEP_MS)
            }
        }
    }

    companion object {
        const val ACTION_START_ALARM = "com.example.simplealarm.ACTION_START_ALARM"
        const val CHANNEL_ID = "channel_alarm_high_priority_v2"
        const val NOTIFICATION_ID = 2001

        private const val REQ_FULL_SCREEN = 3001
        private const val REQ_ACTION_STOP_CURRENT = 3002
        private const val REQ_ACTION_STOP_ALL = 3003
        private const val CRESCENDO_STEPS = 12
        private const val CRESCENDO_STEP_MS = 500L
        private const val CRESCENDO_MIN_VOLUME = 0.20f
        private const val PREPARE_WATCHDOG_MS = 2_500L
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        initVibrator()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_ALARM -> {
                val sequenceId = intent.getIntExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, -1)
                val index = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_INDEX, 1).coerceAtLeast(1)
                val total = intent.getIntExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, 1).coerceAtLeast(index)
                val label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL).orEmpty()

                activeSequenceId = sequenceId
                activeIndex = index
                activeTotal = total

                val ringState = ActiveRingState(
                    sequenceId = sequenceId,
                    index = index,
                    totalCount = total,
                    label = label,
                    startedAtMillis = System.currentTimeMillis()
                )
                AlarmRuntimeState.setRinging(ringState)

                startAlarmForeground(ringState)
                AlarmWakeLock.release()
                startAudioAndVibration()
                scheduleAutoStop()
            }

            else -> {
                // Guard: if restarted unexpectedly without action, stop cleanly.
                AlarmWakeLock.release()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startAlarmForeground(state: ActiveRingState) {
        val fullScreenIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, state.sequenceId)
            putExtra(AlarmScheduler.EXTRA_ALARM_INDEX, state.index)
            putExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, state.totalCount)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, state.label)
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            REQ_FULL_SCREEN,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Route notification actions via BroadcastReceiver to avoid Android 14 background service restrictions.
        val stopCurrentIntent = PendingIntent.getBroadcast(
            this,
            REQ_ACTION_STOP_CURRENT,
            Intent(this, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_DISMISS_CURRENT
                putExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, state.sequenceId)
                putExtra(AlarmScheduler.EXTRA_ALARM_INDEX, state.index)
                putExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, state.totalCount)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (state.label.isNotBlank()) {
            "${state.label} (${state.index}/${state.totalCount})"
        } else {
            "Alarm Berbunyi (${state.index} dari ${state.totalCount})"
        }

        val remaining = (state.totalCount - state.index).coerceAtLeast(0)
        val body = if (remaining > 0) {
            "$remaining dering lanjutan masih terjadwal. Ketuk untuk membuka."
        } else {
            "Ini dering terakhir dalam rentetan. Ketuk untuk mematikan."
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm_notif)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .addAction(0, "Matikan Dering", stopCurrentIntent)

        if (remaining > 0) {
            val stopAllIntent = PendingIntent.getBroadcast(
                this,
                REQ_ACTION_STOP_ALL,
                Intent(this, AlarmReceiver::class.java).apply {
                    action = AlarmReceiver.ACTION_DISMISS_ALL
                    putExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, state.sequenceId)
                    putExtra(AlarmScheduler.EXTRA_ALARM_INDEX, state.index)
                    putExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, state.totalCount)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Matikan Semua", stopAllIntent)
        }

        val notification: Notification = builder.build()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun startAudioAndVibration() {
        currentSoundConfig = AlarmAudioStore.load(applicationContext)
        requestAlarmAudioFocus()
        if (currentSoundConfig.maxVolumeBoost) {
            boostAlarmStreamToMax()
        }
        if (mediaPlayer == null && !fallbackRunning) {
            startAlarmToneAsync()
        }
        startAlarmVibration()
    }

    private fun buildAlarmAudioAttributes(isMusic: Boolean = false): AudioAttributes {
        val contentType = if (isMusic) {
            AudioAttributes.CONTENT_TYPE_MUSIC
        } else {
            AudioAttributes.CONTENT_TYPE_SONIFICATION
        }
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(contentType)
            .build()
    }

    private fun boostAlarmStreamToMax() {
        val manager = audioManager ?: return
        runCatching {
            val current = manager.getStreamVolume(AudioManager.STREAM_ALARM)
            val maxVol = manager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (maxVol > 0) {
                if (previousAlarmVolume < 0) {
                    previousAlarmVolume = current
                }
                if (current < maxVol) {
                    manager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
                }
                forcedMaxAlarmVolume = maxVol
            }
        }
    }

    private fun restoreAlarmStreamVolume() {
        val manager = audioManager ?: return
        val saved = previousAlarmVolume
        val forced = forcedMaxAlarmVolume
        previousAlarmVolume = -1
        forcedMaxAlarmVolume = -1
        if (saved >= 0 && forced > 0) {
            runCatching {
                val nowVol = manager.getStreamVolume(AudioManager.STREAM_ALARM)
                if (nowVol == forced && saved != forced) {
                    manager.setStreamVolume(AudioManager.STREAM_ALARM, saved, 0)
                }
            }
        }
    }

    private fun attachLoudnessBoost(audioSessionId: Int) {
        releaseLoudnessEnhancer()
        if (!currentSoundConfig.maxVolumeBoost || audioSessionId <= 0) return
        runCatching {
            val enhancer = LoudnessEnhancer(audioSessionId)
            enhancer.setTargetGain(AlarmLimits.MAX_LOUDNESS_GAIN_MB)
            enhancer.setEnabled(true)
            loudnessEnhancer = enhancer
        }
    }

    private fun releaseLoudnessEnhancer() {
        loudnessEnhancer?.let { enhancer ->
            runCatching { enhancer.setEnabled(false) }
            runCatching { enhancer.release() }
        }
        loudnessEnhancer = null
    }

    private fun requestAlarmAudioFocus() {
        val manager = audioManager ?: return
        if (audioFocusRequest != null) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(buildAlarmAudioAttributes())
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { }
            .build()
        runCatching {
            manager.requestAudioFocus(request)
            audioFocusRequest = request
        }
    }

    private fun abandonAlarmAudioFocus() {
        val manager = audioManager ?: return
        val req = audioFocusRequest ?: return
        audioFocusRequest = null
        runCatching { manager.abandonAudioFocusRequest(req) }
    }

    private fun buildAudioCandidates(config: AlarmSoundConfig): List<AudioCandidate> {
        val list = ArrayList<AudioCandidate>(5)
        val seenUris = HashSet<String>()

        if (config.source == AlarmSoundSource.LOCAL_AUDIO && config.localFilePath.isNotBlank()) {
            val file = File(config.localFilePath)
            if (file.isFile && file.canRead() && file.length() > 0L) {
                list.add(AudioCandidate.LocalFile(file.absolutePath))
            }
        }
        if (config.source != AlarmSoundSource.SYSTEM_DEFAULT && config.uriString.isNotBlank()) {
            runCatching { Uri.parse(config.uriString) }.getOrNull()?.let { parsed ->
                if (seenUris.add(parsed.toString())) {
                    list.add(
                        AudioCandidate.ContentUri(
                            uri = parsed,
                            isMusic = config.source == AlarmSoundSource.LOCAL_AUDIO
                        )
                    )
                }
            }
        }

        val systemDefaults = listOfNotNull(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        )
        for (uri in systemDefaults) {
            if (seenUris.add(uri.toString())) {
                list.add(AudioCandidate.ContentUri(uri = uri, isMusic = false))
            }
        }
        return list
    }

    private fun startAlarmToneAsync() {
        val candidates = buildAudioCandidates(currentSoundConfig)
        if (candidates.isEmpty()) {
            startSynthesizedFallbackTone()
            return
        }

        audioGeneration += 1
        audioStartedForGeneration = false
        val generation = audioGeneration
        mainHandler.removeCallbacks(prepareWatchdogRunnable)
        mainHandler.postDelayed(prepareWatchdogRunnable, PREPARE_WATCHDOG_MS)
        tryPrepareCandidate(candidates, 0, generation)
    }

    private fun tryPrepareCandidate(candidates: List<AudioCandidate>, index: Int, generation: Int) {
        if (generation != audioGeneration) return
        if (index >= candidates.size) {
            mainHandler.removeCallbacks(prepareWatchdogRunnable)
            startSynthesizedFallbackTone()
            return
        }

        val candidate = candidates[index]
        val player = MediaPlayer()
        mediaPlayer = player
        val instantMax = currentSoundConfig.maxVolumeBoost
        val isMusic = when (candidate) {
            is AudioCandidate.LocalFile -> true
            is AudioCandidate.ContentUri -> candidate.isMusic
        }

        val launched = runCatching {
            when (candidate) {
                is AudioCandidate.LocalFile -> player.setDataSource(candidate.path)
                is AudioCandidate.ContentUri -> player.setDataSource(applicationContext, candidate.uri)
            }
            player.setAudioAttributes(buildAlarmAudioAttributes(isMusic = isMusic))
            player.isLooping = true
            val initialVol = if (instantMax) 1.0f else CRESCENDO_MIN_VOLUME
            player.setVolume(initialVol, initialVol)
            player.setOnPreparedListener { mp ->
                if (generation != audioGeneration || mp !== mediaPlayer) {
                    runCatching { mp.release() }
                    return@setOnPreparedListener
                }
                mainHandler.removeCallbacks(prepareWatchdogRunnable)
                attachLoudnessBoost(mp.audioSessionId)
                val started = runCatching { mp.start() }.isSuccess
                if (started) {
                    audioStartedForGeneration = true
                    mainHandler.removeCallbacks(crescendoRunnable)
                    if (!instantMax) {
                        crescendoStep = 0
                        mainHandler.postDelayed(crescendoRunnable, CRESCENDO_STEP_MS)
                    }
                } else {
                    releaseMediaPlayerOnly()
                    tryPrepareCandidate(candidates, index + 1, generation)
                }
            }
            player.setOnErrorListener { mp, _, _ ->
                runCatching { mp.release() }
                if (mp === mediaPlayer) {
                    mediaPlayer = null
                    releaseLoudnessEnhancer()
                }
                if (generation == audioGeneration) {
                    tryPrepareCandidate(candidates, index + 1, generation)
                }
                true
            }
            player.prepareAsync()
        }.isSuccess

        if (!launched) {
            if (mediaPlayer === player) {
                mediaPlayer = null
            }
            runCatching { player.release() }
            tryPrepareCandidate(candidates, index + 1, generation)
        }
    }

    private fun releaseMediaPlayerOnly() {
        releaseLoudnessEnhancer()
        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
    }

    private fun startSynthesizedFallbackTone() {
        if (fallbackRunning) return
        fallbackRunning = true

        val thread = Thread {
            val sampleRate = 22050
            val beepSamples = (sampleRate * 0.22).toInt()
            val gapSamples = (sampleRate * 0.14).toInt()
            val longGapSamples = (sampleRate * 0.55).toInt()
            val cycleSamples = (beepSamples + gapSamples) * 3 + longGapSamples
            val buffer = ShortArray(cycleSamples)

            val freqHz = 880.0
            var offset = 0
            for (pulse in 0 until 3) {
                for (i in 0 until beepSamples) {
                    val env = when {
                        i < 300 -> i / 300.0
                        i > beepSamples - 300 -> (beepSamples - i) / 300.0
                        else -> 1.0
                    }
                    val angle = 2.0 * PI * freqHz * i / sampleRate
                    val sample = ((sin(angle) * 0.78 + sin(angle * 2.0) * 0.20) * env)
                        .coerceIn(-0.98, 0.98)
                    buffer[offset + i] = (sample * Short.MAX_VALUE).toInt().toShort()
                }
                offset += beepSamples + gapSamples
            }

            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(buildAlarmAudioAttributes())
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: return@Thread

            if (!fallbackRunning) {
                runCatching { track.release() }
                return@Thread
            }

            fallbackTrack = track
            val trackEnhancer = if (currentSoundConfig.maxVolumeBoost && track.audioSessionId > 0) {
                runCatching {
                    LoudnessEnhancer(track.audioSessionId).apply {
                        setTargetGain(AlarmLimits.MAX_LOUDNESS_GAIN_MB)
                        setEnabled(true)
                    }
                }.getOrNull()
            } else {
                null
            }
            runCatching { track.play() }
            while (fallbackRunning) {
                val written = runCatching {
                    track.write(buffer, 0, buffer.size)
                }.getOrDefault(-1)
                if (written < 0) break
            }
            trackEnhancer?.let { enhancer ->
                runCatching { enhancer.setEnabled(false) }
                runCatching { enhancer.release() }
            }
            runCatching {
                track.stop()
                track.release()
            }
            if (fallbackTrack === track) {
                fallbackTrack = null
            }
        }
        thread.name = "AlarmFallbackAudio"
        fallbackThread = thread
        thread.start()
    }

    private fun startAlarmVibration() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val pattern = longArrayOf(0, 650, 250, 650, 500)
        val effect = VibrationEffect.createWaveform(pattern, 0)

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(effect, buildAlarmAudioAttributes())
            }
        }
    }

    private fun scheduleAutoStop() {
        mainHandler.removeCallbacks(autoStopRunnable)
        mainHandler.postDelayed(autoStopRunnable, AlarmLimits.AUTO_STOP_RING_MILLIS)
    }

    private fun stopAlarmAndFinish(cancelRemaining: Boolean) {
        if (cancelRemaining && activeSequenceId > 0) {
            AlarmScheduler.cancelRemainingAfter(this, activeSequenceId, activeIndex)
        } else if (activeSequenceId > 0 && activeIndex >= activeTotal) {
            AlarmStore.remove(this, activeSequenceId)
        }

        releaseMediaAndHaptics()
        AlarmRuntimeState.clearRinging()
        AlarmWakeLock.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseMediaAndHaptics() {
        if (isCleaningUp) return
        isCleaningUp = true
        audioGeneration += 1
        audioStartedForGeneration = false
        mainHandler.removeCallbacks(autoStopRunnable)
        mainHandler.removeCallbacks(crescendoRunnable)
        mainHandler.removeCallbacks(prepareWatchdogRunnable)

        fallbackRunning = false
        fallbackTrack?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
        }
        fallbackThread?.interrupt()
        fallbackThread = null

        releaseMediaPlayerOnly()

        runCatching { vibrator?.cancel() }
        restoreAlarmStreamVolume()
        abandonAlarmAudioFocus()
        isCleaningUp = false
    }

    private fun initVibrator() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Alarm Sekuensial",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Dering alarm prioritas tinggi dengan tampilan layar penuh"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        releaseMediaAndHaptics()
        AlarmRuntimeState.clearRinging()
        AlarmWakeLock.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
