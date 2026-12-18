package com.roastspend.app.domain.roast

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import com.roastspend.app.data.local.UserPrefs
import java.time.LocalTime
import java.time.ZoneId

sealed interface VoicePlaybackOutcome {
    data class Played(val clipName: String) : VoicePlaybackOutcome
    data class FallbackRequired(val reason: String) : VoicePlaybackOutcome
}

interface RoastVoiceProvider {
    suspend fun playRoast(
        roast: RoastResult,
        prefs: UserPrefs,
        bypassCooldown: Boolean = false
    ): VoicePlaybackOutcome
}

class LocalMp3RoastVoiceProvider(
    private val context: Context,
    private val currentHourProvider: () -> Int = { LocalTime.now(ZoneId.systemDefault()).hour },
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val rawResIdResolver: ((String) -> Int)? = null,
    private val mediaStarter: ((Int) -> Boolean)? = null
) : RoastVoiceProvider {

    @Volatile
    private var lastPlayedAtMs: Long? = null

    override suspend fun playRoast(
        roast: RoastResult,
        prefs: UserPrefs,
        bypassCooldown: Boolean
    ): VoicePlaybackOutcome {
        if (!prefs.voiceEnabled) {
            return VoicePlaybackOutcome.FallbackRequired("VOICE_DISABLED")
        }

        val currentHour = currentHourProvider()
        if (isWithinQuietHours(currentHour, prefs.quietStartHour, prefs.quietEndHour)) {
            return VoicePlaybackOutcome.FallbackRequired("QUIET_HOURS")
        }

        if (isDeviceSilentOrDnd()) {
            return VoicePlaybackOutcome.FallbackRequired("SILENT_OR_DND")
        }

        val nowMs = nowMsProvider()
        val prevPlayed = lastPlayedAtMs
        if (!bypassCooldown && prevPlayed != null && (nowMs - prevPlayed) < COOLDOWN_MS) {
            return VoicePlaybackOutcome.FallbackRequired("COOLDOWN")
        }

        val resId = rawResIdResolver?.invoke(roast.audioClipName)
            ?: context.resources.getIdentifier(roast.audioClipName, "raw", context.packageName)

        if (resId == 0) {
            return VoicePlaybackOutcome.FallbackRequired("CLIP_MISSING")
        }

        val started = mediaStarter?.invoke(resId) ?: startMediaPlayer(resId)
        return if (started) {
            lastPlayedAtMs = nowMs
            VoicePlaybackOutcome.Played(roast.audioClipName)
        } else {
            VoicePlaybackOutcome.FallbackRequired("PLAYBACK_ERROR")
        }
    }

    private fun startMediaPlayer(resId: Int): Boolean {
        return runCatching {
            val player = MediaPlayer.create(context, resId) ?: return false
            player.setOnCompletionListener { mp ->
                runCatching { mp.release() }
            }
            player.setOnErrorListener { mp, _, _ ->
                runCatching { mp.release() }
                true
            }
            player.start()
            true
        }.getOrElse { err ->
            Log.w(TAG, "Audio roast playback failed; falling back to banner", err)
            false
        }
    }

    private fun isDeviceSilentOrDnd(): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null && audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            return true
        }
        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (notifManager != null && notifManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            return true
        }
        return false
    }

    companion object {
        private const val TAG = "RoastVoiceProvider"
        const val COOLDOWN_MS = 60_000L

        fun isWithinQuietHours(hour: Int, startHour: Int, endHour: Int): Boolean {
            if (startHour == endHour) return false
            return if (startHour < endHour) {
                hour in startHour until endHour
            } else {
                hour >= startHour || hour < endHour
            }
        }
    }
}
