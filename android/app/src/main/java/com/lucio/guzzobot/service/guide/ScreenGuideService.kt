package com.lucio.guzzobot.service.guide

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.lucio.guzzobot.GuzzoBotApp
import com.lucio.guzzobot.MainActivity
import com.lucio.guzzobot.R
import com.lucio.guzzobot.data.council.Seat
import com.lucio.guzzobot.data.guide.GuideReply
import com.lucio.guzzobot.data.guide.GuideSeats
import com.lucio.guzzobot.data.guide.GuideTurn
import com.lucio.guzzobot.data.guide.ScreenGuide
import com.lucio.guzzobot.data.media.DeviceListener
import com.lucio.guzzobot.data.media.DeviceSpeaker
import com.lucio.guzzobot.data.model.AppSettings
import com.lucio.guzzobot.data.usage.Money
import com.lucio.guzzobot.data.usage.UsageKind
import com.lucio.guzzobot.data.usage.UsageTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La guida sullo schermo: una bolla sopra le altre app che ascolta, guarda
 * lo schermo quando le si fa una domanda, risponde a voce e indica col dito.
 *
 * Gira come servizio in primo piano di tipo mediaProjection (lo schermo) e
 * microphone (la voce mentre si usa un'altra app). Guarda e basta: non
 * tocca, non scrive, non preme niente al posto dell'utente.
 */
class ScreenGuideService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var capture: ScreenCapture? = null
    private var overlay: GuideOverlay? = null
    private lateinit var listener: DeviceListener
    private lateinit var speaker: DeviceSpeaker
    private lateinit var guide: ScreenGuide

    private var turn: Job? = null
    private var followUp: Job? = null
    private val history = ArrayList<GuideTurn>()
    private var last: GuideReply? = null
    private var spent = 0.0
    private var settings = AppSettings()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as GuzzoBotApp).container
        guide = ScreenGuide(container.chatApi, container.json)
        listener = DeviceListener(this)
        speaker = DeviceSpeaker(this)
        scope.launch {
            listener.partial.collect { text ->
                if (text.isNotBlank()) overlay?.update { it.copy(caption = text) }
            }
        }
        scope.launch { listener.heard.collect { ask(it) } }
        scope.launch {
            listener.failed.collect { message ->
                overlay?.update { it.copy(status = GuideStatus.IDLE, caption = message) }
            }
        }
        scope.launch {
            speaker.finished.collect {
                overlay?.update { if (it.status == GuideStatus.SPEAKING) it.copy(status = GuideStatus.IDLE) else it }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent)
            ACTION_TALK -> tap()
            ACTION_STOP -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(intent: Intent) {
        if (projection != null) return
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
        if (data == null || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        // Prima la notifica e il tipo di servizio, poi la proiezione: su
        // Android 14 l'ordine contrario fa cadere l'app.
        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                if (micGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    0
                }
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(getString(R.string.guide_running)), type)
        }.onFailure {
            stopSelf()
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val granted = runCatching { manager.getMediaProjection(code, data) }.getOrNull()
        if (granted == null) {
            stopSelf()
            return
        }
        projection = granted
        granted.registerCallback(
            object : MediaProjection.Callback() {
                // L'utente ha fermato la condivisione dal sistema: si chiude tutto.
                override fun onStop() = stopSelf()
            },
            null,
        )
        val (w, h, dpi) = screenSize()
        capture = ScreenCapture(granted).also { it.start(w, h, dpi) }
        overlay = GuideOverlay(
            context = this,
            onTap = ::tap,
            onLongPress = ::stopSelf,
            onOutsideTouch = ::touchedElsewhere,
        ).also {
            it.show()
            it.update { ui -> ui.copy(caption = getString(R.string.guide_hint_tap), screenWidth = w, screenHeight = h) }
        }
        running.value = true
        scope.launch { settings = (application as GuzzoBotApp).container.settingsStore.settings.first() }
    }

    /** La bolla: parla, smette di parlare, interrompe; dipende da cosa sta facendo. */
    private fun tap() {
        val ui = overlay?.ui?.value ?: return
        followUp?.cancel()
        when (ui.status) {
            GuideStatus.LISTENING -> {
                listener.stop()
                overlay?.update { it.copy(status = GuideStatus.IDLE, caption = "") }
            }
            GuideStatus.THINKING -> {
                turn?.cancel()
                overlay?.update { it.copy(status = GuideStatus.IDLE, caption = getString(R.string.guide_cancelled)) }
            }
            GuideStatus.SPEAKING -> {
                speaker.stop()
                listen()
            }
            GuideStatus.IDLE -> listen()
        }
    }

    private fun listen() {
        speaker.stop()
        // Senza riconoscimento vocale (o senza microfono) si scrive.
        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!listener.isAvailable || !micGranted) {
            overlay?.update { it.copy(status = GuideStatus.IDLE, caption = "", marks = emptyList()) }
            overlay?.askText(getString(R.string.guide_type_hint)) { ask(it, typed = true) }
            return
        }
        overlay?.update { it.copy(status = GuideStatus.LISTENING, caption = getString(R.string.guide_listening), marks = emptyList()) }
        listener.start(settings.voiceLanguage.takeIf { it.isNotBlank() })
    }

    /**
     * L'utente ha toccato fuori dalla bolla: con ogni probabilità ha seguito
     * l'indicazione. I segni vecchi non valgono più; se la guida era a metà di
     * un compito, aspetta che lo schermo si assesti e propone il passo dopo.
     */
    private fun touchedElsewhere() {
        val ui = overlay?.ui?.value ?: return
        if (ui.marks.isEmpty()) return
        overlay?.update { it.copy(marks = emptyList()) }
        val previous = last ?: return
        if (previous.done || !settings.guideAutoNext || ui.status != GuideStatus.IDLE && ui.status != GuideStatus.SPEAKING) return
        followUp?.cancel()
        followUp = scope.launch {
            delay(SETTLE_MS)
            speaker.stop()
            ask(getString(R.string.guide_next_step), automatic = true)
        }
    }

    private fun ask(question: String, automatic: Boolean = false, typed: Boolean = false) {
        turn?.cancel()
        turn = scope.launch {
            val shown = overlay ?: return@launch
            settings = (application as GuzzoBotApp).container.settingsStore.settings.first()
            val seat = seat(settings)
            if (seat == null) {
                say(getString(R.string.guide_no_model))
                return@launch
            }
            shown.update {
                it.copy(
                    status = GuideStatus.THINKING,
                    caption = if (automatic) getString(R.string.guide_looking) else "«$question»",
                    marks = emptyList(),
                )
            }
            // Via la bolla e i segni, un attimo, e poi la foto.
            shown.hide()
            // Dopo una domanda scritta la tastiera sta ancora scendendo: la si aspetta.
            delay(if (typed) KEYBOARD_DELAY_MS else CAPTURE_DELAY_MS)
            val frame = withContext(Dispatchers.Default) { capture?.frame() }
            shown.reveal()
            if (frame == null) {
                say(getString(R.string.guide_no_frame))
                return@launch
            }
            if (ScreenCapture.looksBlank(frame)) {
                frame.recycle()
                say(getString(R.string.guide_protected))
                return@launch
            }
            val image = withContext(Dispatchers.Default) { ScreenCapture.dataUrl(frame).also { frame.recycle() } }
            val tag = UsageTag(conversationId = null, kind = UsageKind.GUIDE) { charge ->
                charge.costUsd?.let { spent += it }
            }
            val reply = runCatching {
                withContext(tag) { guide.ask(seat, question, image, history) }
            }.getOrElse { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                say(getString(R.string.guide_failed, (error.message ?: error.javaClass.simpleName).take(160)))
                return@launch
            }
            last = reply
            history += GuideTurn(question, reply.say)
            if (history.size > 12) history.removeAt(0)
            val (w, h, _) = screenSize()
            shown.update {
                it.copy(
                    status = GuideStatus.SPEAKING,
                    caption = reply.say,
                    marks = reply.marks,
                    screenWidth = w,
                    screenHeight = h,
                )
            }
            speak(reply.say)
            updateNotification()
        }
    }

    private fun say(text: String) {
        overlay?.update { it.copy(status = GuideStatus.SPEAKING, caption = text, marks = emptyList()) }
        speak(text)
    }

    private fun speak(text: String) {
        speaker.speak(
            text = text,
            language = settings.voiceLanguage.takeIf { it.isNotBlank() },
            voice = settings.deviceVoice.takeIf { it.isNotBlank() },
            rate = settings.voiceRate,
            pitch = settings.voicePitch,
        )
        // Se la sintesi non parte (motore assente) la bolla non deve restare «in onda».
        scope.launch {
            delay(1500)
            if (!speaker.speaking.value) {
                overlay?.update { if (it.status == GuideStatus.SPEAKING) it.copy(status = GuideStatus.IDLE) else it }
            }
        }
    }

    private fun seat(current: AppSettings): Seat? {
        val secrets = (application as GuzzoBotApp).container.secretStore
        val ready = { p: com.lucio.guzzobot.data.model.Provider -> secrets.hasKey(p.id) || !p.requiresKey }
        val ref = GuideSeats.pick(current, ready) ?: return null
        val provider = current.providers.firstOrNull { it.id == ref.providerId } ?: return null
        return Seat("guida", provider.id, provider.name, ref.model, provider.baseUrl, secrets.apiKey(provider.id))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val (w, h, dpi) = screenSize()
        capture?.resize(w, h, dpi)
        overlay?.update { it.copy(marks = emptyList(), screenWidth = w, screenHeight = h) }
    }

    /** La misura vera del display, barre comprese: è quella che si cattura. */
    private fun screenSize(): Triple<Int, Int, Int> {
        val windows = getSystemService(WINDOW_SERVICE) as WindowManager
        val dpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windows.maximumWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), dpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windows.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, dpi)
        }
    }

    private fun updateNotification() {
        val text = if (spent > 0) getString(R.string.guide_running_cost, Money.format(spent)) else getString(R.string.guide_running)
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager?.getNotificationChannel(CHANNEL) == null) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.guide_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val talk = PendingIntent.getService(this, 1, Intent(this, ScreenGuideService::class.java).setAction(ACTION_TALK), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, ScreenGuideService::class.java).setAction(ACTION_STOP), flags)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_spark)
            .setContentTitle(getString(R.string.guide_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.guide_talk), talk)
            .addAction(0, getString(R.string.guide_stop), stop)
            .build()
    }

    override fun onDestroy() {
        running.value = false
        turn?.cancel()
        followUp?.cancel()
        runCatching { listener.stop() }
        runCatching { speaker.shutdown() }
        overlay?.remove()
        overlay = null
        capture?.stop()
        capture = null
        runCatching { projection?.stop() }
        projection = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.lucio.guzzobot.guide.START"
        const val ACTION_TALK = "com.lucio.guzzobot.guide.TALK"
        const val ACTION_STOP = "com.lucio.guzzobot.guide.STOP"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CHANNEL = "guida"
        private const val NOTIFICATION_ID = 4711
        private const val CAPTURE_DELAY_MS = 220L
        private const val KEYBOARD_DELAY_MS = 600L
        private const val SETTLE_MS = 1800L

        private val running = MutableStateFlow(false)

        /** Se la guida è accesa: la schermata dell'app lo mostra. */
        val isRunning: StateFlow<Boolean> = running

        /** Dopo il consenso alla cattura: ogni consenso vale una volta sola. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenGuideService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenGuideService::class.java).setAction(ACTION_STOP))
        }
    }
}
