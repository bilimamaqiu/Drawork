package com.dra.app.harness

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.dra.app.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Reliable message notification sound engine for both foreground (in-app) and background alerts.
 *
 * - Provides 3 selectable sound styles (`chime` crisp two-tone bell, `soft` warm marimba, `system` OS default).
 * - Maps each style to its own versioned Android 8+ NotificationChannel ID because channel sound URIs
 *   are immutable once created on Android O+.
 * - Plays crisp in-app chimes when a reply arrives while viewing the app (or as a smart fallback if the ROM
 *   muted the notification channel), while strictly respecting phone Silent/Vibrate/DND modes unless
 *   explicitly previewed by the user.
 */
object MessageSoundEngine {
    const val STYLE_CHIME = "chime"
    const val STYLE_SOFT = "soft"
    const val STYLE_SYSTEM = "system"

    const val LEGACY_CH_ALERT = "dra_events_alert"
    const val CH_ALERT_CHIME = "dra_msg_alert_chime_v2"
    const val CH_ALERT_SOFT = "dra_msg_alert_soft_v2"
    const val CH_ALERT_SYSTEM = "dra_msg_alert_sys_v2"

    private const val MIN_PLAY_INTERVAL_MS = 450L

    private val playExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "dra-msg-sound").apply { isDaemon = true }
    }
    private val lastPlayAtMs = AtomicLong(0L)
    private val activePlayer = AtomicReference<MediaPlayer?>(null)
    private val activeRingtone = AtomicReference<android.media.Ringtone?>(null)

    fun normalizeStyle(raw: String?): String = when (raw?.trim()?.lowercase()) {
        STYLE_SOFT -> STYLE_SOFT
        STYLE_SYSTEM -> STYLE_SYSTEM
        else -> STYLE_CHIME
    }

    fun channelIdForStyle(style: String?): String = when (normalizeStyle(style)) {
        STYLE_SOFT -> CH_ALERT_SOFT
        STYLE_SYSTEM -> CH_ALERT_SYSTEM
        else -> CH_ALERT_CHIME
    }

    fun channelTitleForStyle(style: String?): String = when (normalizeStyle(style)) {
        STYLE_SOFT -> "Drawork 消息通知音（柔和叮咚）"
        STYLE_SYSTEM -> "Drawork 消息通知音（系统默认）"
        else -> "Drawork 消息通知音（清脆双音）"
    }

    fun allAlertStyles(): List<String> = listOf(STYLE_CHIME, STYLE_SOFT, STYLE_SYSTEM)

    fun resolveSoundUri(ctx: Context, style: String?): Uri {
        val pkg = ctx.packageName
        return when (normalizeStyle(style)) {
            STYLE_SOFT -> Uri.parse("android.resource://$pkg/${R.raw.dra_msg_soft}")
            STYLE_SYSTEM -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: Uri.parse("android.resource://$pkg/${R.raw.dra_msg_chime}")
            else -> Uri.parse("android.resource://$pkg/${R.raw.dra_msg_chime}")
        }
    }

    fun buildAudioAttributes(useMediaForPreview: Boolean = false): AudioAttributes = AudioAttributes.Builder()
        .setUsage(if (useMediaForPreview) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Pure helper determining whether in-app audio playback should run for a message event. */
    fun shouldPlayInAppAudio(
        soundEnabled: Boolean,
        notifPosted: Boolean,
        channelSoundReady: Boolean
    ): Boolean {
        if (!soundEnabled) return false
        if (!notifPosted) return true
        return !channelSoundReady
    }

    /** Returns true when OS notifications and the selected channel have sound active (not muted). */
    fun isChannelSoundReady(ctx: Context, style: String?): Boolean {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        DynamicIslandBridge.ensureChannels(ctx)
        val ch = nm.getNotificationChannel(channelIdForStyle(style)) ?: return false
        return ch.importance >= NotificationManager.IMPORTANCE_DEFAULT && ch.sound != null
    }

    /** Current Android STREAM_NOTIFICATION volume (0 means muted). */
    fun notificationStreamVolume(ctx: Context): Int {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 1
        return runCatching { am.getStreamVolume(AudioManager.STREAM_NOTIFICATION) }.getOrDefault(1)
    }

    fun isRingerSilent(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching { am.ringerMode == AudioManager.RINGER_MODE_SILENT }.getOrDefault(false)
    }

    fun isRingerVibrate(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching { am.ringerMode == AudioManager.RINGER_MODE_VIBRATE }.getOrDefault(false)
    }

    fun isDoNotDisturbActive(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return runCatching {
            val f = nm.currentInterruptionFilter
            f != NotificationManager.INTERRUPTION_FILTER_ALL && f != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }.getOrDefault(false)
    }

    /**
     * Plays the configured message chime immediately on a background audio thread.
     *
     * @param forcePreview true when the user taps "试听" or switches tone in Settings (plays even if
     *        notification stream is 0 by previewing on media stream and returning a helpful volume warning).
     * @return optional diagnostic hint string for UI toast when previewing under muted notification volume.
     */
    fun playChime(ctx: Context, style: String?, forcePreview: Boolean = false): String? {
        val appCtx = ctx.applicationContext
        val norm = normalizeStyle(style)
        val now = System.currentTimeMillis()
        if (!forcePreview) {
            val prev = lastPlayAtMs.get()
            if (now - prev < MIN_PLAY_INTERVAL_MS) return null
            if (!lastPlayAtMs.compareAndSet(prev, now)) return null
            if (isDoNotDisturbActive(appCtx)) return null
            if (isRingerSilent(appCtx)) return null
            if (isRingerVibrate(appCtx)) {
                vibrateShort(appCtx)
                return null
            }
        } else {
            lastPlayAtMs.set(now)
        }

        val notifVol = notificationStreamVolume(appCtx)
        val useMediaStream = forcePreview && notifVol <= 0
        val warningHint = when {
            forcePreview && isRingerSilent(appCtx) -> "当前手机处于静音模式，正常提醒时将保持静音"
            forcePreview && notifVol <= 0 -> "当前系统「通知音量」为 0，已用媒体音量试听；请调大通知音量以保证后台出声"
            else -> null
        }

        playExecutor.execute {
            if (norm == STYLE_SYSTEM && !useMediaStream) {
                val playedSystem = runCatching {
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return@runCatching false
                    val ringtone = RingtoneManager.getRingtone(appCtx, uri) ?: return@runCatching false
                    activeRingtone.getAndSet(ringtone)?.let { prev -> runCatching { prev.stop() } }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        ringtone.audioAttributes = buildAudioAttributes(useMediaForPreview = false)
                    }
                    ringtone.play()
                    true
                }.getOrDefault(false)
                if (playedSystem) return@execute
            }

            playResourceViaMediaPlayer(appCtx, norm, useMediaStream)
        }
        return warningHint
    }

    private fun playResourceViaMediaPlayer(appCtx: Context, normStyle: String, useMediaStream: Boolean) {
        val uri = resolveSoundUri(appCtx, normStyle)
        runCatching {
            activePlayer.getAndSet(null)?.let { old ->
                runCatching { if (old.isPlaying) old.stop() }
                runCatching { old.release() }
            }
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(buildAudioAttributes(useMediaForPreview = useMediaStream))
                mp.setDataSource(appCtx, uri)
                mp.setOnCompletionListener { player ->
                    activePlayer.compareAndSet(player, null)
                    runCatching { player.release() }
                }
                mp.setOnErrorListener { player, _, _ ->
                    activePlayer.compareAndSet(player, null)
                    runCatching { player.release() }
                    true
                }
                mp.prepare()
                activePlayer.set(mp)
                mp.start()
            } catch (t: Throwable) {
                activePlayer.compareAndSet(mp, null)
                runCatching { mp.release() }
                throw t
            }
        }
    }

    private fun vibrateShort(appCtx: Context) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(65L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(65L)
            }
        }
    }

    fun openChannelSoundSettings(ctx: Context, style: String?): Boolean {
        DynamicIslandBridge.ensureChannels(ctx)
        val chId = channelIdForStyle(style)
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, chId)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        for (it in intents) {
            if (runCatching { ctx.startActivity(it); true }.getOrDefault(false)) return true
        }
        return false
    }
}
