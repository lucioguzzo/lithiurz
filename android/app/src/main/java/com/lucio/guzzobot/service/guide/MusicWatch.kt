package com.lucio.guzzobot.service.guide

import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Sa se sul telefono sta suonando musica (Suno, Spotify, YouTube…).
 *
 * Il riconoscimento vocale di Android, ogni volta che si apre, prende il
 * controllo dell'audio e il player si mette in pausa. Con l'ascolto continuo
 * la musica si fermerebbe e ripartirebbe di continuo, e il microfono
 * scambierebbe le parole della canzone per frasi dell'utente. Per questo,
 * finché c'è musica, NEXUS non riapre il microfono da solo.
 *
 * [ignore] esclude la voce di NEXUS stesso, che per Android è audio come un altro.
 */
class MusicWatch(
    context: Context,
    private val ignore: () -> Boolean,
    private val onStart: () -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)

    /** L'ultima volta che si è vista musica suonare. */
    var lastPlayingAt = 0L
        private set

    private var wasPlaying = false

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            val now = playing()
            if (now && !wasPlaying) onStart()
            wasPlaying = now
        }
    }

    private var mouthEndedAt = 0L
    private var mouthWas = false

    /**
     * Vero se la musica suona adesso. La voce di NEXUS non conta, nemmeno
     * nell'attimo dopo che ha finito di parlare (il suono si spegne un po'
     * dopo), e conta solo un player di musica, video o giochi: la voce di
     * NEXUS esce come assistente, i suoni di sistema come notifiche.
     */
    fun playing(): Boolean {
        val now = SystemClock.uptimeMillis()
        val mouth = ignore()
        if (mouthWas && !mouth) mouthEndedAt = now
        mouthWas = mouth
        if (mouth || now - mouthEndedAt < MOUTH_TAIL_MS) return false
        val active = audio?.isMusicActive == true && mediaPlayer()
        if (active) lastPlayingAt = now
        return active
    }

    private fun mediaPlayer(): Boolean {
        val configs = runCatching { audio?.activePlaybackConfigurations }.getOrNull() ?: return true
        if (configs.isEmpty()) return true
        return configs.any { it.audioAttributes.usage in MEDIA_USAGES }
    }

    /**
     * Vero se c'era musica da [since] in poi: anche se adesso tace, può
     * essere solo perché il microfono l'aveva messa in pausa.
     */
    fun playedSince(since: Long): Boolean = playing() || lastPlayingAt >= since - GRACE_MS

    /** Vero se la musica è finita davvero: tace da un po', non è una pausa fra due brani. */
    fun stopped(): Boolean = !playing() && SystemClock.uptimeMillis() - lastPlayingAt > QUIET_MS

    fun start() {
        runCatching { audio?.registerAudioPlaybackCallback(callback, Handler(Looper.getMainLooper())) }
        wasPlaying = playing()
    }

    fun stop() {
        runCatching { audio?.unregisterAudioPlaybackCallback(callback) }
    }

    private companion object {
        const val GRACE_MS = 3_000L
        const val QUIET_MS = 3_000L
        const val MOUTH_TAIL_MS = 1_500L
        val MEDIA_USAGES = setOf(
            android.media.AudioAttributes.USAGE_MEDIA,
            android.media.AudioAttributes.USAGE_GAME,
            android.media.AudioAttributes.USAGE_UNKNOWN,
        )
    }
}
