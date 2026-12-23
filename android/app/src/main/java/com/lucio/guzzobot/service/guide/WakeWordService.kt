package com.lucio.guzzobot.service.guide

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.lucio.guzzobot.GuzzoBotApp
import com.lucio.guzzobot.R
import com.lucio.guzzobot.data.guide.NexusLog
import com.lucio.guzzobot.data.guide.WakeKeywords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ascolta la parola «Nexus» sempre, anche a schermo spento, e sveglia NEXUS.
 *
 * Il riconoscimento gira tutto sul telefono (sherpa-onnx, open source): niente
 * internet, nessun audio mandato fuori. A differenza del riconoscimento vocale
 * di Android non prende il controllo dell'audio, quindi la musica non si ferma.
 *
 * Quando è NEXUS stesso a usare il microfono (sta ascoltando una frase) il
 * microfono si lascia libero; si riprende appena NEXUS ha finito.
 *
 * È un servizio in primo piano di tipo microfono: Android lo lascia partire
 * solo con l'app in primo piano, quindi si accende dall'app (o dall'icona di
 * NEXUS), non da solo dopo un riavvio.
 */
class WakeWordService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null
    private var lastWakeAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            stopSelf()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        // Da dietro (dopo che il sistema ha chiuso l'app) Android non permette il microfono:
        // ci si ferma, e si riparte alla prossima apertura dell'app.
        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop?.isActive != true) loop = scope.launch(Dispatchers.Default) { listenLoop() }
        state.value = State.LISTENING
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private suspend fun listenLoop() {
        val settings = (application as GuzzoBotApp).container.settingsStore.settings.first()
        val spotter = try {
            KeywordSpotter(assets, config())
        } catch (e: Throwable) {
            // Senza le librerie per questo processore (o col modello rovinato) non si può.
            NexusLog.add("parola", "riconoscitore non disponibile: ${e.message ?: e.javaClass.simpleName}")
            state.value = State.UNSUPPORTED
            withContext(Dispatchers.Main) { stopSelf() }
            return
        }
        val stream = spotter.createStream(WakeKeywords.keywords(settings.nexusWakeSensitivity))
        val minBuffer = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val chunk = ShortArray(RATE / 10)
        val samples = FloatArray(chunk.size)
        var record: AudioRecord? = null
        NexusLog.add("parola", "ascolto «Nexus» acceso (sensibilità ${settings.nexusWakeSensitivity})")
        try {
            while (scope.isActive) {
                // NEXUS sta ascoltando una frase: il microfono è suo.
                if (ScreenGuideService.earActive.value) {
                    record?.let { it.stop(); it.release() }
                    record = null
                    state.value = State.PAUSED
                    delay(PAUSE_POLL_MS)
                    continue
                }
                if (record == null) {
                    record = AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        maxOf(minBuffer, chunk.size * 4),
                    ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                    if (record == null) {
                        delay(RETRY_MS)
                        continue
                    }
                    record.startRecording()
                    spotter.reset(stream)
                    state.value = State.LISTENING
                }
                val read = record.read(chunk, 0, chunk.size)
                if (read <= 0) {
                    delay(READ_FAIL_MS)
                    continue
                }
                for (i in 0 until read) samples[i] = chunk[i] / 32768f
                stream.acceptWaveform(if (read == samples.size) samples else samples.copyOf(read), RATE)
                while (spotter.isReady(stream)) {
                    spotter.decode(stream)
                    if (spotter.getResult(stream).keyword.isNotBlank()) {
                        spotter.reset(stream)
                        withContext(Dispatchers.Main) { woke() }
                    }
                }
            }
        } finally {
            record?.let { runCatching { it.stop() }; it.release() }
            stream.release()
            spotter.release()
        }
    }

    private fun config() = KeywordSpotterConfig(
        featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
        modelConfig = OnlineModelConfig(
            transducer = com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig(
                encoder = "$MODEL/encoder.int8.onnx",
                decoder = "$MODEL/decoder.int8.onnx",
                joiner = "$MODEL/joiner.int8.onnx",
            ),
            tokens = "$MODEL/tokens.txt",
            numThreads = 1,
            modelType = "zipformer2",
        ),
        maxActivePaths = 4,
        keywordsFile = "$MODEL/keywords.txt",
    )

    /** «Nexus»: NEXUS si mette in ascolto, acceso o no, anche dalla schermata di blocco. */
    private fun woke() {
        val now = SystemClock.uptimeMillis()
        if (now - lastWakeAt < DEBOUNCE_MS) return
        lastWakeAt = now
        NexusLog.add("parola", "sentito «Nexus»")
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        if (ScreenGuideService.isRunning.value && !locked && screenOn) {
            ScreenGuideService.listen(this)
            return
        }
        val launch = NexusLaunchActivity.intent(this, listen = true)
        // Con «Mostra sopra le altre app» Android lascia aprire la finestra anche da dietro.
        // Se non la apre (versioni più severe), c'è la notifica a schermo intero.
        runCatching { startActivity(launch) }
        scope.launch {
            delay(LAUNCH_CHECK_MS)
            if (NexusLaunchActivity.lastCreatedAt < now) wakeNotification(launch)
        }
    }

    private fun wakeNotification(launch: Intent) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager, WAKE_CHANNEL, R.string.nexus_wake_channel_alert, NotificationManager.IMPORTANCE_HIGH)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 7, launch, flags)
        val note = NotificationCompat.Builder(this, WAKE_CHANNEL)
            .setSmallIcon(R.drawable.ic_spark)
            .setContentTitle(getString(R.string.guide_title))
            .setContentText(getString(R.string.nexus_wake_tap))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setTimeoutAfter(WAKE_NOTE_MS)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .build()
        runCatching { manager.notify(WAKE_NOTIFICATION_ID, note) }
    }

    private fun ensureChannel(manager: NotificationManager, id: String, name: Int, importance: Int) {
        if (manager.getNotificationChannel(id) == null) {
            manager.createNotificationChannel(NotificationChannel(id, getString(name), importance))
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.let { ensureChannel(it, CHANNEL, R.string.nexus_wake_channel, NotificationManager.IMPORTANCE_MIN) }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val off = PendingIntent.getService(this, 8, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), flags)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_spark)
            .setContentTitle(getString(R.string.nexus_wake_running))
            .setContentText(getString(R.string.nexus_wake_running_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .addAction(0, getString(R.string.nexus_wake_off), off)
            .build()
    }

    override fun onDestroy() {
        loop?.cancel()
        scope.coroutineContext[Job]?.cancel()
        if (state.value != State.UNSUPPORTED) state.value = State.OFF
        super.onDestroy()
    }

    enum class State { OFF, LISTENING, PAUSED, UNSUPPORTED }

    companion object {
        private const val ACTION_STOP = "com.lucio.guzzobot.wake.STOP"
        private const val CHANNEL = "nexus_parola"
        private const val WAKE_CHANNEL = "nexus_sveglia"
        private const val NOTIFICATION_ID = 4712
        const val WAKE_NOTIFICATION_ID = 4713
        private const val MODEL = "kws"
        private const val RATE = 16_000
        private const val PAUSE_POLL_MS = 400L
        private const val RETRY_MS = 2_000L
        private const val READ_FAIL_MS = 200L
        private const val DEBOUNCE_MS = 3_000L
        private const val LAUNCH_CHECK_MS = 1_500L
        private const val WAKE_NOTE_MS = 20_000L

        private val state = MutableStateFlow(State.OFF)
        val status: StateFlow<State> = state

        /** Solo con l'app in primo piano: è un servizio col microfono. */
        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
