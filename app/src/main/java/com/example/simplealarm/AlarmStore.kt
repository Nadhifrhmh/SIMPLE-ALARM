package com.example.simplealarm

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AlarmRuntimeState {
    private val _activeRing = MutableStateFlow<ActiveRingState?>(null)
    val activeRing: StateFlow<ActiveRingState?> = _activeRing.asStateFlow()

    fun setRinging(state: ActiveRingState) {
        _activeRing.value = state
    }

    fun clearRinging() {
        _activeRing.value = null
    }
}

object AlarmStore {

    private const val PREFS_NAME = "simple_alarm_store_v2"
    private const val KEY_SEQUENCES = "sequences_payload"
    private const val KEY_NEXT_ID = "next_sequence_id"
    private const val MAX_SEQUENCE_ID = 0x0FFFF0

    private val lock = Any()
    private val _sequences = MutableStateFlow<List<AlarmSequence>>(emptyList())
    val sequences: StateFlow<List<AlarmSequence>> = _sequences.asStateFlow()

    private fun prefs(context: Context): SharedPreferences {
        // Device-protected storage keeps active alarms readable during LOCKED_BOOT_COMPLETED.
        val deviceContext = context.applicationContext.createDeviceProtectedStorageContext()
        return deviceContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun loadAll(context: Context, pruneExpired: Boolean = true): List<AlarmSequence> {
        synchronized(lock) {
            val sp = prefs(context)
            val decoded = AlarmCodec.decodeAll(sp.getString(KEY_SEQUENCES, null))
            val now = System.currentTimeMillis()
            val cleaned = if (pruneExpired) {
                decoded.filter { AlarmCalculator.lastTriggerMillis(it) + AlarmLimits.AUTO_STOP_RING_MILLIS > now }
            } else {
                decoded
            }
            if (cleaned.size != decoded.size) {
                sp.edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(cleaned)).apply()
            }
            _sequences.value = cleaned
            return cleaned
        }
    }

    fun nextSequenceId(context: Context): Int {
        synchronized(lock) {
            val sp = prefs(context)
            val current = sp.getInt(KEY_NEXT_ID, 1)
            val next = if (current >= MAX_SEQUENCE_ID) 1 else current + 1
            sp.edit().putInt(KEY_NEXT_ID, next).apply()
            return current
        }
    }

    fun upsert(context: Context, sequence: AlarmSequence): List<AlarmSequence> {
        synchronized(lock) {
            val existing = loadAll(context, pruneExpired = true).filterNot { it.id == sequence.id }
            val updated = (existing + sequence).sortedBy { it.baseTriggerMillis }
            prefs(context).edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(updated)).apply()
            _sequences.value = updated
            return updated
        }
    }

    fun findById(context: Context, sequenceId: Int): AlarmSequence? {
        return loadAll(context, pruneExpired = false).firstOrNull { it.id == sequenceId }
    }

    fun remove(context: Context, sequenceId: Int): List<AlarmSequence> {
        synchronized(lock) {
            val existing = loadAll(context, pruneExpired = false)
            val updated = existing.filterNot { it.id == sequenceId }
            prefs(context).edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(updated)).apply()
            _sequences.value = updated
            return updated
        }
    }

    fun replaceAll(context: Context, sequences: List<AlarmSequence>) {
        synchronized(lock) {
            val sorted = sequences.sortedBy { it.baseTriggerMillis }
            prefs(context).edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(sorted)).apply()
            _sequences.value = sorted
        }
    }
}

object AlarmAudioStore {

    private const val PREFS_NAME = "simple_alarm_store_v2"
    private const val KEY_SOUND_SOURCE = "alarm_sound_source"
    private const val KEY_SOUND_URI = "alarm_sound_uri"
    private const val KEY_SOUND_LOCAL_PATH = "alarm_sound_local_path"
    private const val KEY_SOUND_DISPLAY_NAME = "alarm_sound_display_name"
    private const val KEY_MAX_VOLUME_BOOST = "alarm_max_volume_boost"
    private const val CUSTOM_AUDIO_FILENAME = "custom_alarm_audio.bin"
    private const val CUSTOM_AUDIO_TEMP_FILENAME = "custom_alarm_audio.tmp"
    private const val DEFAULT_DISPLAY_NAME = "Nada Alarm Default"

    private val lock = Any()
    private val _config = MutableStateFlow(AlarmSoundConfig())
    val config: StateFlow<AlarmSoundConfig> = _config.asStateFlow()

    private fun deviceContext(context: Context): Context {
        return context.applicationContext.createDeviceProtectedStorageContext()
    }

    private fun prefs(context: Context): SharedPreferences {
        return deviceContext(context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun load(context: Context): AlarmSoundConfig {
        synchronized(lock) {
            val sp = prefs(context)
            val sourceName = sp.getString(KEY_SOUND_SOURCE, AlarmSoundSource.SYSTEM_DEFAULT.name)
            val parsedSource = runCatching {
                AlarmSoundSource.valueOf(sourceName ?: AlarmSoundSource.SYSTEM_DEFAULT.name)
            }.getOrDefault(AlarmSoundSource.SYSTEM_DEFAULT)

            val uriString = sp.getString(KEY_SOUND_URI, "").orEmpty()
            val localPath = sp.getString(KEY_SOUND_LOCAL_PATH, "").orEmpty()
            val displayName = sp.getString(KEY_SOUND_DISPLAY_NAME, DEFAULT_DISPLAY_NAME)
                .orEmpty()
                .ifBlank { DEFAULT_DISPLAY_NAME }
            val maxBoost = sp.getBoolean(KEY_MAX_VOLUME_BOOST, true)

            val validLocalPath = if (localPath.isNotBlank() && File(localPath).isFile) localPath else ""
            val resolvedSource = when (parsedSource) {
                AlarmSoundSource.LOCAL_AUDIO -> {
                    if (validLocalPath.isNotBlank() || uriString.isNotBlank()) {
                        AlarmSoundSource.LOCAL_AUDIO
                    } else {
                        AlarmSoundSource.SYSTEM_DEFAULT
                    }
                }
                AlarmSoundSource.SYSTEM_RINGTONE -> {
                    if (uriString.isNotBlank()) AlarmSoundSource.SYSTEM_RINGTONE else AlarmSoundSource.SYSTEM_DEFAULT
                }
                AlarmSoundSource.SYSTEM_DEFAULT -> AlarmSoundSource.SYSTEM_DEFAULT
            }

            val cfg = AlarmSoundConfig(
                source = resolvedSource,
                uriString = if (resolvedSource == AlarmSoundSource.SYSTEM_DEFAULT) "" else uriString,
                localFilePath = if (resolvedSource == AlarmSoundSource.LOCAL_AUDIO) validLocalPath else "",
                displayName = if (resolvedSource == AlarmSoundSource.SYSTEM_DEFAULT) DEFAULT_DISPLAY_NAME else displayName,
                maxVolumeBoost = maxBoost
            )
            _config.value = cfg
            return cfg
        }
    }

    fun setMaxVolumeBoost(context: Context, enabled: Boolean): AlarmSoundConfig {
        synchronized(lock) {
            val current = load(context)
            val updated = current.copy(maxVolumeBoost = enabled)
            persistLocked(context, updated)
            return updated
        }
    }

    fun resetToSystemDefault(context: Context): AlarmSoundConfig {
        synchronized(lock) {
            val current = load(context)
            deleteCachedAudioLocked(context)
            val updated = AlarmSoundConfig(
                source = AlarmSoundSource.SYSTEM_DEFAULT,
                uriString = "",
                localFilePath = "",
                displayName = DEFAULT_DISPLAY_NAME,
                maxVolumeBoost = current.maxVolumeBoost
            )
            persistLocked(context, updated)
            return updated
        }
    }

    fun saveSystemRingtone(context: Context, uri: Uri?): AlarmSoundConfig {
        if (uri == null) {
            return resetToSystemDefault(context)
        }
        val title = runCatching {
            RingtoneManager.getRingtone(context.applicationContext, uri)?.getTitle(context.applicationContext)
        }.getOrNull().orEmpty().trim().ifBlank { "Nada Sistem" }

        synchronized(lock) {
            val current = load(context)
            deleteCachedAudioLocked(context)
            val updated = AlarmSoundConfig(
                source = AlarmSoundSource.SYSTEM_RINGTONE,
                uriString = uri.toString(),
                localFilePath = "",
                displayName = title.take(64),
                maxVolumeBoost = current.maxVolumeBoost
            )
            persistLocked(context, updated)
            return updated
        }
    }

    // Runs safely on a background thread; copies <=25 MB audio into Direct-Boot-safe storage so playback survives reboots and revoked SAF grants.
    fun importLocalAudio(context: Context, uri: Uri): Result<AlarmSoundConfig> {
        val appContext = context.applicationContext
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val displayName = queryDisplayName(appContext, uri)
            .ifBlank { "Musik Pilihan" }
            .take(64)

        val dpDir = deviceContext(appContext).filesDir
        val tempFile = File(dpDir, CUSTOM_AUDIO_TEMP_FILENAME)
        val targetFile = File(dpDir, CUSTOM_AUDIO_FILENAME)

        var copiedPath = ""
        val copyAttempt = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                var totalBytes = 0L
                var exceededCap = false
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > AlarmLimits.MAX_CUSTOM_AUDIO_COPY_BYTES) {
                            exceededCap = true
                            break
                        }
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
                if (exceededCap || totalBytes <= 0L) {
                    runCatching { tempFile.delete() }
                } else {
                    if (targetFile.exists()) {
                        runCatching { targetFile.delete() }
                    }
                    if (tempFile.renameTo(targetFile)) {
                        copiedPath = targetFile.absolutePath
                    } else {
                        runCatching { tempFile.delete() }
                    }
                }
            }
        }

        if (copyAttempt.isFailure && copiedPath.isBlank()) {
            runCatching { tempFile.delete() }
            // Verify URI is at least readable directly before accepting fallback.
            val directReadable = runCatching {
                appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (!directReadable) {
                return Result.failure(copyAttempt.exceptionOrNull() ?: IllegalStateException("File audio tidak dapat dibaca"))
            }
        }

        synchronized(lock) {
            val current = load(appContext)
            if (copiedPath.isBlank()) {
                deleteCachedAudioLocked(appContext)
            }
            val updated = AlarmSoundConfig(
                source = AlarmSoundSource.LOCAL_AUDIO,
                uriString = uri.toString(),
                localFilePath = copiedPath,
                displayName = displayName,
                maxVolumeBoost = current.maxVolumeBoost
            )
            persistLocked(appContext, updated)
            return Result.success(updated)
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        val fromCursor = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0 && cursor.moveToFirst()) cursor.getString(col) else null
            }
        }.getOrNull()
        if (!fromCursor.isNullOrBlank()) return fromCursor.trim()
        return uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
    }

    private fun deleteCachedAudioLocked(context: Context) {
        val dpDir = deviceContext(context).filesDir
        runCatching { File(dpDir, CUSTOM_AUDIO_FILENAME).delete() }
        runCatching { File(dpDir, CUSTOM_AUDIO_TEMP_FILENAME).delete() }
    }

    private fun persistLocked(context: Context, cfg: AlarmSoundConfig) {
        prefs(context).edit()
            .putString(KEY_SOUND_SOURCE, cfg.source.name)
            .putString(KEY_SOUND_URI, cfg.uriString)
            .putString(KEY_SOUND_LOCAL_PATH, cfg.localFilePath)
            .putString(KEY_SOUND_DISPLAY_NAME, cfg.displayName)
            .putBoolean(KEY_MAX_VOLUME_BOOST, cfg.maxVolumeBoost)
            .apply()
        _config.value = cfg
    }
}
