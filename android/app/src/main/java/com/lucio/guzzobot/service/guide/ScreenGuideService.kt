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
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.MediaStore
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
import com.lucio.guzzobot.data.guide.ActType
import com.lucio.guzzobot.data.guide.AppAliases
import com.lucio.guzzobot.data.guide.GuideAction
import com.lucio.guzzobot.data.guide.GuideReply
import com.lucio.guzzobot.data.guide.GuideSeats
import com.lucio.guzzobot.data.guide.GuideTurn
import com.lucio.guzzobot.data.guide.LoopWatch
import com.lucio.guzzobot.data.guide.Mark
import com.lucio.guzzobot.data.guide.NexusLog
import com.lucio.guzzobot.data.guide.NexusMode
import com.lucio.guzzobot.data.guide.NexusPace
import com.lucio.guzzobot.data.guide.Quick
import com.lucio.guzzobot.data.guide.QuickCommands
import com.lucio.guzzobot.data.guide.Route
import com.lucio.guzzobot.data.guide.RouteBook
import com.lucio.guzzobot.data.guide.ScreenElement
import com.lucio.guzzobot.data.guide.ScreenGuide
import com.lucio.guzzobot.data.guide.SystemApp
import com.lucio.guzzobot.data.guide.WakeWord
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
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * NEXUS, l'agente sullo schermo: una G sopra le altre app che ascolta,
 * guarda lo schermo quando lo si chiama, risponde per scritto in un pop-up e
 * indica col dito. Se l'utente lo permette (e ha attivato [NexusHands] in
 * Accessibilità) fa anche le mosse: una alla volta, guardando di nuovo lo
 * schermo dopo ognuna, chiedendo il sì prima di ogni mossa o solo per
 * quelle delicate, secondo la modalità scelta.
 *
 * Gira come servizio in primo piano di tipo mediaProjection (lo schermo) e
 * microphone (la voce mentre si usa un'altra app).
 */
class ScreenGuideService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var capture: ScreenCapture? = null
    private var overlay: GuideOverlay? = null
    private lateinit var listener: DeviceListener
    private lateinit var speaker: DeviceSpeaker
    private lateinit var guide: ScreenGuide
    private lateinit var music: MusicWatch

    /** C'è musica: il microfono non si riapre da solo per non interromperla. */
    private var musicHold = false

    /** Quando si è aperto il microfono l'ultima volta: la musica vista da lì in poi conta. */
    private var earOpenedAt = 0L

    private var turn: Job? = null
    private var followUp: Job? = null
    private val history = ArrayList<GuideTurn>()
    private var last: GuideReply? = null
    private var spent = 0.0
    private var settings = AppSettings()

    /** La mossa proposta che aspetta il «Fai tu». */
    private var pendingAction: GuideAction? = null

    /** Le mosse da fare di fila dopo quella in attesa, se l'utente dice sì. */
    private var pendingThen: List<GuideAction> = emptyList()

    /** Gli elementi dell'ultima foto: per ritrovarli dopo una mossa, in una catena. */
    private var lastElements: List<ScreenElement> = emptyList()

    /** Quello che l'utente ha chiesto: resta fermo mentre NEXUS fa i passi. */
    private var goal = ""
    private var step = 0
    private var acting = false
    private var quietUntil = 0L
    private var warnedHands = false

    /** I nodi degli elementi numerati dell'ultima foto: per scrivere nel campo giusto. */
    private var elementNodes: Map<Int, android.view.accessibility.AccessibilityNodeInfo> = emptyMap()

    /** L'impronta dell'ultima schermata letta. */
    private var screenPrint: Int? = null

    /** L'ultimo tocco di NEXUS: dove, e com'era lo schermo prima. */
    private var lastTap: Triple<Float, Float, Int>? = null

    /**
     * L'ascolto continuo: dopo il primo tocco della G il microfono resta aperto,
     * anche mentre NEXUS guarda e agisce, finché l'utente non lo spegne.
     */
    private var conversing = false
    private var earJob: Job? = null
    private var earFailures = 0
    private var lastVoiceAt = 0L
    private var lastAskAt = 0L

    /** Fino a quando la prima frase vale anche senza dire «Nexus»: dopo un tocco della G. */
    private var calledUntil = 0L

    /** Le app che open_app non ha trovato in questo compito: la seconda volta ci si ferma. */
    private val missedApps = mutableSetOf<String>()

    /** La voce del telefono sta parlando (o sta per farlo): il microfono aspetta. */
    private var mouthBusy = false

    /** La prima richiesta e le aggiunte dette dopo, che insieme fanno l'obiettivo. */
    private val goalParts = ArrayList<String>()

    /** Le mosse riuscite del compito di adesso: se finisce bene, diventano una strada ricordata. */
    private val routeSteps = ArrayList<GuideAction>()

    /** Il compito è cambiato strada facendo (aggiunte, errori): la sua strada non si ricorda. */
    private var routeTainted = false

    /**
     * Qualcosa non è andato come previsto (catena fermata, mossa fallita, schermo
     * chiesto): il turno dopo ha l'immagine e il modello ragiona per intero.
     */
    private var trouble = false

    /** Turni ancora da fare con immagine e ragionamento pieno, dopo un giro in tondo. */
    private var careful = 0

    /** Dopo l'ultima scrittura, il testo che c'è davvero nel campo se non è quello voluto. */
    private var typedOther: String? = null

    /** Le mosse del compito, per accorgersi quando gira in tondo. */
    private val loops = LoopWatch()

    /** Il turno di prima era senza immagine: due di fila alla cieca no. */
    private var lastBlind = false

    /** L'ultima mossa fatta: dopo un disegno il turno senza immagine non basta. */
    private var lastActType: ActType? = null

    /** Un comando veloce già eseguito dal testo parziale: la frase finale uguale si ignora. */
    private var partialFired: String? = null
    private var partialJob: Job? = null

    /** Quanti tocchi di fila, nello stesso punto, non hanno cambiato niente. */
    private var misses = 0
    private var missAt: Pair<Float, Float>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as GuzzoBotApp).container
        guide = ScreenGuide(container.chatApi, container.json)
        listener = DeviceListener(this)
        speaker = DeviceSpeaker(this)
        music = MusicWatch(this, ignore = { mouthBusy }, onStart = ::musicStarted).also { it.start() }
        scope.launch {
            listener.partial.collect { text ->
                quickFromPartial(text)
                if (conversing) {
                    // Mentre lavora la risposta resta nel pop-up: quello che sente va su una riga sua.
                    if (text.isNotBlank()) lastVoiceAt = SystemClock.uptimeMillis()
                    overlay?.update { it.copy(hearing = text) }
                } else if (text.isNotBlank()) {
                    overlay?.update { it.copy(caption = text) }
                }
            }
        }
        scope.launch {
            listener.heard.collect { text ->
                partialJob?.cancel()
                // Il comando era già partito dal testo parziale: la frase finale uguale non si rifà.
                val fired = partialFired
                partialFired = null
                if (fired != null && QuickCommands.normalize(text) == fired) {
                    reopenEar()
                    syncEar()
                    return@collect
                }
                if (conversing) {
                    lastVoiceAt = SystemClock.uptimeMillis()
                    earFailures = 0
                    overlay?.update { it.copy(hearing = "") }
                }
                heard(text)
                reopenEar()
                syncEar()
            }
        }
        scope.launch {
            listener.failed.collect { message ->
                if (!conversing) {
                    overlay?.update { it.copy(status = GuideStatus.IDLE, caption = message) }
                    syncEar()
                    return@collect
                }
                overlay?.update { it.copy(hearing = "") }
                val code = listener.lastError
                when {
                    // Silenzio o riconoscitore occupato: si riapre e basta.
                    DeviceListener.isTransient(code) -> {
                        earFailures = 0
                        reopenEar()
                    }
                    code == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || ++earFailures >= 3 -> {
                        NexusLog.add("microfono", message)
                        mute(message)
                    }
                    else -> reopenEar(EAR_RETRY_MS)
                }
            }
        }
        scope.launch {
            speaker.finished.collect {
                mouthBusy = false
                overlay?.update { if (it.status == GuideStatus.SPEAKING) it.copy(status = GuideStatus.IDLE) else it }
                reopenEar()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent)
            ACTION_TALK -> tap()
            ACTION_LISTEN -> listenIfIdle()
            ACTION_STOP -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(intent: Intent) {
        if (overlay != null) return
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        // Senza il consenso alla condivisione dello schermo si fotografa con le mani di NEXUS.
        if (data == null) {
            if (NexusHands.canShoot) startWithHands() else stopSelf()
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
        showOverlay(w, h)
    }

    /**
     * L'avvio senza condivisione dello schermo: le foto le scatta l'accessibilità.
     * È quello che permette di accendere NEXUS da un'icona o dalla tendina.
     */
    private fun startWithHands() {
        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val type = when {
            micGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            else -> 0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(getString(R.string.guide_running)), type)
        }.onFailure {
            stopSelf()
            return
        }
        val (w, h, _) = screenSize()
        showOverlay(w, h)
    }

    private fun showOverlay(w: Int, h: Int) {
        overlay = GuideOverlay(
            context = this,
            onTap = ::tap,
            onLongPress = ::stopSelf,
            onOutsideTouch = ::touchedElsewhere,
            onConfirm = ::confirm,
            onDecline = ::decline,
            onCloseCard = ::closeCard,
        ).also {
            it.show()
            it.update { ui -> ui.copy(caption = getString(R.string.guide_hint_tap), screenWidth = w, screenHeight = h) }
        }
        running.value = true
        refreshTile(this)
        scope.launch { settings = (application as GuzzoBotApp).container.settingsStore.settings.first() }
    }

    /** La G: parla, smette di parlare, ferma NEXUS; dipende da cosa sta facendo. */
    private fun tap() {
        val ui = overlay?.ui?.value ?: return
        followUp?.cancel()
        pendingAction = null
        when (ui.status) {
            // Ascoltava e basta: un tocco chiude il microfono.
            GuideStatus.LISTENING -> {
                if (conversing) {
                    mute(getString(R.string.nexus_ear_off))
                } else {
                    listener.stop()
                    overlay?.update { it.copy(status = GuideStatus.IDLE, caption = "", pending = null, countdown = null, note = "") }
                }
            }
            // Lavorava: si ferma il lavoro, ma il microfono resta aperto.
            GuideStatus.THINKING, GuideStatus.ACTING -> {
                turn?.cancel()
                step = 0
                NexusLog.add("utente", "fermato con la G")
                overlay?.update {
                    it.copy(
                        status = GuideStatus.IDLE,
                        caption = getString(R.string.nexus_stopped),
                        marks = emptyList(),
                        pending = null, countdown = null,
                        note = "",
                    )
                }
            }
            // Anche nell'attimo prima di una mossa automatica: un tocco la ferma.
            GuideStatus.SPEAKING, GuideStatus.IDLE -> {
                turn?.cancel()
                step = 0
                speaker.stop()
                listen()
            }
        }
    }

    /**
     * Chiamato a voce («Nexus», «Ok Google, apri NEXUS», il tasto dell'assistente):
     * come toccare la G, ma senza fermare un lavoro in corso.
     */
    private fun listenIfIdle() {
        val status = overlay?.ui?.value?.status ?: return
        if (status == GuideStatus.IDLE || status == GuideStatus.SPEAKING) {
            turn?.cancel()
            listen()
        }
    }

    /** Il microfono di NEXUS è in uso: chi ascolta «Nexus» in sottofondo lo lascia libero. */
    private fun syncEar() {
        val ui = overlay?.ui?.value
        earActive.value = ui != null && ((conversing && !musicHold) || ui.status == GuideStatus.LISTENING)
    }

    private fun listen() {
        speaker.stop()
        // Mentre si parla, il collegamento col provider si apre: la prima domanda lo trova pronto.
        seat(settings)?.let { (application as GuzzoBotApp).container.chatApi.warmUp(it.baseUrl, it.apiKey) }
        // Senza riconoscimento vocale (o senza microfono) si scrive.
        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!listener.isAvailable || !micGranted) {
            overlay?.update { it.copy(status = GuideStatus.IDLE, caption = "", marks = emptyList(), pending = null, countdown = null, note = "") }
            overlay?.askText(getString(R.string.guide_type_hint)) { heard(it, typed = true) }
            return
        }
        conversing = settings.nexusListen
        // Toccare la G vuol dire «voglio parlarti»: la musica si ferma per quella frase.
        musicHold = false
        calledUntil = SystemClock.uptimeMillis() + CALLED_MS
        earFailures = 0
        lastVoiceAt = SystemClock.uptimeMillis()
        earJob?.cancel()
        overlay?.update {
            it.copy(
                status = GuideStatus.LISTENING,
                caption = getString(if (conversing) R.string.nexus_listening_on else R.string.guide_listening),
                marks = emptyList(),
                pending = null, countdown = null,
                note = "",
                ear = conversing,
                hearing = "",
            )
        }
        openEar()
        syncEar()
    }

    private fun openEar() {
        // Si guarda prima di aprire: un attimo dopo il microfono avrà già messo in pausa il player.
        music.playing()
        earOpenedAt = SystemClock.uptimeMillis()
        listener.start(settings.voiceLanguage.takeIf { it.isNotBlank() }, quickEnd = true)
    }

    /**
     * La musica è partita (NEXUS ha appena premuto play, o l'utente) mentre il
     * microfono era aperto: lo si chiude subito, invece di lottare col player.
     */
    private fun musicStarted() {
        if (!conversing || musicHold || mouthBusy) return
        // Subito dopo un tocco della G l'utente sta parlando: la sua frase vale di più.
        if (SystemClock.uptimeMillis() < calledUntil && overlay?.ui?.value?.status == GuideStatus.LISTENING) return
        holdForMusic()
    }

    /** Il microfono resta chiuso finché la musica suona; poi si riapre da solo. */
    private fun holdForMusic() {
        musicHold = true
        earJob?.cancel()
        listener.stop()
        syncEar()
        NexusLog.add("microfono", "in pausa: c'è musica, non la interrompo")
        val hint = getString(R.string.nexus_music_hold)
        overlay?.update {
            it.copy(
                ear = false,
                hearing = "",
                status = if (it.status == GuideStatus.LISTENING) GuideStatus.IDLE else it.status,
                caption = it.caption.ifBlank { hint },
                note = hint,
            )
        }
        earJob = scope.launch {
            while (conversing && musicHold) {
                delay(MUSIC_POLL_MS)
                if (music.stopped()) {
                    musicHold = false
                    syncEar()
                    NexusLog.add("microfono", "la musica è finita: ascolto di nuovo")
                    overlay?.update { it.copy(ear = true, note = if (it.note == hint) "" else it.note) }
                    // La musica è finita adesso: si riapre senza riguardare quella di prima,
                    // che altrimenti rimetterebbe subito in pausa (e così all'infinito).
                    reopenEar(afterMusic = true)
                }
            }
        }
    }

    /**
     * Riapre il microfono dopo ogni frase, silenzio o risposta letta: così NEXUS
     * sente «stop», «sì» o un'aggiunta anche mentre guarda e agisce. Se per due
     * minuti non c'è niente da fare né da sentire, si mette in pausa.
     */
    private fun reopenEar(wait: Long = EAR_GAP_MS, afterMusic: Boolean = false) {
        earJob?.cancel()
        if (!conversing) return
        earJob = scope.launch {
            delay(wait)
            if (!conversing || overlay == null || mouthBusy || musicHold) return@launch
            // La musica suonava mentre il microfono era aperto (e magari è in pausa
            // proprio per colpa sua): riaprirlo la fermerebbe di nuovo.
            if (if (afterMusic) music.playing() else music.playedSince(earOpenedAt)) {
                holdForMusic()
                return@launch
            }
            val idle = turn?.isActive != true && pendingAction == null
            if (idle && SystemClock.uptimeMillis() - lastVoiceAt > EAR_IDLE_MS) {
                mute(getString(R.string.nexus_ear_paused))
                return@launch
            }
            openEar()
        }
    }

    /** Spegne l'ascolto continuo; la G lo riaccende. */
    private fun mute(message: String? = null) {
        conversing = false
        musicHold = false
        earActive.value = false
        earJob?.cancel()
        listener.stop()
        overlay?.update {
            it.copy(
                ear = false,
                hearing = "",
                status = if (it.status == GuideStatus.LISTENING) GuideStatus.IDLE else it.status,
                caption = message ?: it.caption,
            )
        }
    }

    /**
     * L'utente ha toccato fuori dalla bolla: con ogni probabilità ha seguito
     * l'indicazione. I segni vecchi non valgono più; se la guida era a metà di
     * un compito, aspetta che lo schermo si assesti e propone il passo dopo.
     */
    private fun touchedElsewhere() {
        // I tocchi di NEXUS stesso non contano.
        if (acting || SystemClock.uptimeMillis() < quietUntil) return
        val ui = overlay?.ui?.value ?: return
        if (ui.marks.isEmpty() && ui.pending == null) return
        // Se c'era una mossa in attesa, l'utente l'ha fatta da sé.
        pendingAction = null
        overlay?.update { it.copy(marks = emptyList(), pending = null, countdown = null, sensitive = false) }
        val previous = last ?: return
        if (previous.done || !settings.guideAutoNext || ui.status != GuideStatus.IDLE && ui.status != GuideStatus.SPEAKING) return
        followUp?.cancel()
        followUp = scope.launch {
            delay(SETTLE_MS)
            speaker.stop()
            val next = getString(R.string.guide_next_step)
            ask(if (goal.isNotBlank()) "$next ($goal)" else next, automatic = true)
        }
    }

    /**
     * Quello che l'utente ha detto o scritto. «Stop», «indietro», «home»,
     * «scorri giù» si fanno subito, senza modello: zero attese, zero costi.
     */
    private fun heard(text: String, typed: Boolean = false) {
        val hands = NexusHands.instance
        // Con il microfono sempre aperto si sente anche chi parla nella stanza: quando
        // NEXUS non sta lavorando, risponde solo se lo si chiama per nome o si è appena
        // toccata la G. «Stop» vale sempre.
        if (!typed && conversing && !listening() && QuickCommands.match(text) != Quick.STOP &&
            !(pendingAction != null && (QuickCommands.isYes(text) || QuickCommands.isNo(text))) &&
            !WakeWord.calls(text)
        ) {
            NexusLog.add("ignorato", "$text (non rivolto a NEXUS: non inizia con «Nexus»)")
            return
        }
        NexusLog.add(if (typed) "scritto" else "sentito", text)
        // Il sì (o il no) a voce per la mossa che aspetta, come i pulsanti del pop-up.
        if (pendingAction != null) {
            if (QuickCommands.isYes(text)) return confirm()
            if (QuickCommands.isNo(text)) return decline()
        }
        // «Nexus» e basta: lo si è chiamato, la richiesta arriva nella frase dopo.
        // Mandarlo al modello gli farebbe solo ripetere l'ultima risposta.
        if (WakeWord.only(text)) {
            calledUntil = SystemClock.uptimeMillis() + CALLED_MS
            NexusLog.add("chiamato", "aspetto la richiesta")
            if (turn?.isActive != true) {
                overlay?.update { it.copy(caption = getString(R.string.nexus_called), marks = emptyList(), note = "") }
            }
            return
        }
        // «Ho capito», «grazie»: a lavoro finito chiudono il discorso, non sono richieste.
        if (QuickCommands.isThanks(text) && turn?.isActive != true && pendingAction == null && !awaitingAnswer()) {
            calledUntil = 0L
            NexusLog.add("chiuso", "nessuna richiesta")
            overlay?.update { it.copy(status = GuideStatus.IDLE, caption = getString(R.string.nexus_welcome), marks = emptyList(), note = "") }
            return
        }
        when (val quick = QuickCommands.match(text)) {
            Quick.STOP -> {
                turn?.cancel()
                followUp?.cancel()
                pendingAction = null
                step = 0
                overlay?.update {
                    it.copy(
                        status = GuideStatus.IDLE,
                        caption = getString(R.string.nexus_stopped),
                        marks = emptyList(),
                        pending = null, countdown = null,
                        note = "",
                    )
                }
            }
            Quick.CLOSE -> stopSelf()
            Quick.MUTE -> mute(getString(R.string.nexus_ear_off))
            Quick.FASTER, Quick.SLOWER -> changePace(faster = quick == Quick.FASTER)
            Quick.HOME, Quick.BACK, Quick.SCROLL_DOWN, Quick.SCROLL_UP, Quick.APPS -> {
                // Senza le mani la richiesta va al modello, che spiega come fare.
                if (hands == null) return request(text, typed)
                val action = when (quick) {
                    Quick.HOME -> GuideAction(ActType.HOME)
                    Quick.BACK -> GuideAction(ActType.BACK)
                    Quick.SCROLL_UP -> GuideAction(ActType.SCROLL, direction = "up")
                    Quick.APPS -> GuideAction(ActType.APP_DRAWER)
                    else -> GuideAction(ActType.SCROLL, direction = "down")
                }
                turn?.cancel()
                followUp?.cancel()
                pendingAction = null
                turn = scope.launch {
                    if (typed) delay(KEYBOARD_DELAY_MS)
                    overlay?.update {
                        it.copy(status = GuideStatus.ACTING, caption = describe(action), marks = emptyList(), pending = null, countdown = null, note = "")
                    }
                    val failure = act(hands, action)
                    overlay?.update { it.copy(status = GuideStatus.IDLE, caption = failure ?: describe(action)) }
                }
            }
            null -> {
                // «Apri il telefono»: un'app per nome si apre subito, senza modello e anche
                // offline. A metà di un compito decide il modello, che sa cosa sta facendo.
                val app = QuickCommands.openTarget(text)
                if (app != null && turn?.isActive != true && pendingAction == null && !awaitingAnswer() && quickOpen(app)) return
                request(WakeWord.strip(text), typed)
            }
        }
    }

    /**
     * «Indietro», «stop», «più veloce»: un comando breve si esegue appena il
     * riconoscimento parziale lo ha scritto per intero ed è fermo da un attimo,
     * senza aspettare che Android decida che la frase è finita.
     */
    private fun quickFromPartial(text: String) {
        partialJob?.cancel()
        if (text.isBlank() || partialFired != null) return
        val quick = QuickCommands.match(text) ?: return
        if (quick != Quick.STOP && conversing && !listening()) return
        partialJob = scope.launch {
            delay(PARTIAL_STABLE_MS)
            partialFired = QuickCommands.normalize(text)
            NexusLog.add("voce", "comando dal parziale: $text")
            heard(text)
        }
    }

    private fun pace(): NexusPace = NexusPace.of(settings.nexusPace)

    /** «Più veloce», «rallenta»: il ritmo cambia subito, anche a compito in corso, e resta salvato. */
    private fun changePace(faster: Boolean) {
        val now = pace()
        val next = if (faster) now.faster() else now.slower()
        settings = settings.copy(nexusPace = next.key)
        scope.launch { (application as GuzzoBotApp).container.settingsStore.setNexusPace(next.key) }
        NexusLog.add("ritmo", next.key)
        val text = getString(
            when {
                next == now && faster -> R.string.nexus_pace_max
                next == now -> R.string.nexus_pace_min
                next == NexusPace.FAST -> R.string.nexus_pace_now_fast
                next == NexusPace.NORMAL -> R.string.nexus_pace_now_normal
                else -> R.string.nexus_pace_now_slow
            },
        )
        overlay?.update { it.copy(caption = text) }
    }

    private fun quickOpen(app: String): Boolean {
        if (!openApp(app, strict = true)) return false
        followUp?.cancel()
        step = 0
        val shown = getString(R.string.nexus_act_open, app.replaceFirstChar { it.uppercase() })
        NexusLog.add("mossa", "open_app $app (comando veloce)")
        NexusLog.add("esito", "fatto: open_app $app")
        overlay?.update { it.copy(status = GuideStatus.IDLE, caption = shown, marks = emptyList(), pending = null, countdown = null, note = "") }
        return true
    }

    /** NEXUS ha fatto una domanda (o ha lasciato il compito a metà) e aspetta la risposta. */
    private fun awaitingAnswer(): Boolean =
        last?.done == false && goal.isNotBlank() && SystemClock.uptimeMillis() - lastAskAt < ANSWER_MS

    /**
     * Una frase nuova dell'utente. Se NEXUS è a metà di un compito (sta
     * lavorando, aspetta un sì, o ha appena chiesto qualcosa) è un'aggiunta:
     * corregge o completa l'obiettivo, che non si perde. Altrimenti è un
     * compito nuovo.
     */
    /**
     * NEXUS aspetta di sentire qualcosa: lo si è appena chiamato toccando la G,
     * sta lavorando, aspetta un sì, o ha appena fatto una domanda.
     */
    private fun listening(): Boolean {
        val now = SystemClock.uptimeMillis()
        val asked = last?.let { !it.done && it.say.trim().endsWith("?") } == true && now - lastAskAt < ANSWER_MS
        return now < calledUntil || turn?.isActive == true || pendingAction != null || asked || awaitingAnswer()
    }

    private fun request(text: String, typed: Boolean) {
        val recent = SystemClock.uptimeMillis() - lastAskAt < CONTEXT_MS
        val midTask = goal.isNotBlank() && (
            turn?.isActive == true || pendingAction != null || (recent && last?.done == false)
            )
        if (!midTask) {
            if (tryRoute(text)) return
            return ask(text, typed = typed)
        }
        // Le domande e i «sì» hanno risposta in questo turno, ma non cambiano l'obiettivo.
        if (ScreenGuide.addsToGoal(text)) {
            goalParts += text.trim()
            // La prima richiesta resta sempre; delle aggiunte contano le ultime.
            while (goalParts.size > 1 + MAX_ADDITIONS) goalParts.removeAt(1)
            goal = ScreenGuide.goalOf(goalParts)
            NexusLog.add("obiettivo", goal)
        }
        ask(text, typed = typed, refine = true)
    }

    /** Compito finito bene, senza intoppi né cambi di rotta: la sua strada si ricorda. */
    private fun rememberRoute() {
        val steps = routeSteps.toList()
        routeSteps.clear()
        if (!settings.nexusRoutes || routeTainted || goalParts.size != 1 || steps.isEmpty()) return
        val saved = RouteBook.get(this).save(goalParts.first(), steps)
        NexusLog.add(
            "strada",
            if (saved) "ricordata: «${goalParts.first()}» (${steps.size} mosse)" else "non ricordata: ha mosse delicate o senza un nome da ritrovare",
        )
    }

    /** La stessa richiesta di una volta: si rifà la strada ricordata, se c'è. */
    private fun tryRoute(text: String): Boolean {
        if (!settings.nexusRoutes || NexusMode.of(settings.nexusMode) != NexusMode.AUTO) return false
        val hands = NexusHands.instance ?: return false
        val route = RouteBook.get(this).find(WakeWord.strip(text)) ?: return false
        replay(route, text, hands)
        return true
    }

    /**
     * Rifà le mosse di una strada ricordata, ritrovando ogni elemento per nome,
     * senza chiedere niente al modello. Alla fine (o al primo elemento che non
     * c'è più) il modello guarda lo schermo una volta e decide se è finita.
     */
    private fun replay(route: Route, question: String, hands: NexusHands) {
        turn?.cancel()
        followUp?.cancel()
        pendingAction = null
        lastAskAt = SystemClock.uptimeMillis()
        goal = question
        goalParts.clear()
        goalParts += question.trim()
        routeSteps.clear()
        routeTainted = false
        loops.clear()
        step = 0
        misses = 0
        missAt = null
        lastTap = null
        missedApps.clear()
        turn = scope.launch {
            settings = (application as GuzzoBotApp).container.settingsStore.settings.first()
            NexusLog.add("strada", "rifaccio la strada ricordata (${route.steps.size} mosse), senza modello")
            overlay?.update {
                it.copy(status = GuideStatus.ACTING, caption = getString(R.string.nexus_route_replay), marks = emptyList(), pending = null, countdown = null)
            }
            val done = ArrayList<GuideAction>()
            var missing: String? = null
            for (stepDef in route.steps) {
                val planned = RouteBook.actionOf(stepDef) ?: break
                val placed = if (planned.type == ActType.TAP || planned.type == ActType.LONG_PRESS) {
                    findByName(hands, planned)
                } else {
                    planned
                }
                if (placed == null) {
                    missing = planned.label
                    break
                }
                val begun = begin(placed) ?: return@launch
                NexusLog.add("esito", (begun.failure ?: "fatto: ${placed.summary()}") + " (strada ricordata, ${secs(begun.ms / 1000.0)} s)")
                if (begun.failure != null) {
                    routeTainted = true
                    break
                }
                routeSteps += placed
                done += placed
                lastActType = placed.type
                settle(placed)
            }
            if (done.isEmpty()) {
                NexusLog.add("strada", "non torna più (manca «${missing.orEmpty()}»): decide il modello")
                ask(question)
                return@launch
            }
            RouteBook.get(this@ScreenGuideService).used(route)
            // Il controllo finale di una strada ricordata guarda sempre lo schermo.
            trouble = true
            ask(ScreenGuide.continuation(done, goal, missing, remembered = true), automatic = true)
        }
    }

    /** «Fai tu»: la mossa in attesa si esegue, e poi si guarda di nuovo. */
    private fun confirm() {
        val action = pendingAction ?: return
        val then = pendingThen
        pendingAction = null
        pendingThen = emptyList()
        followUp?.cancel()
        overlay?.update { it.copy(pending = null, countdown = null, sensitive = false) }
        turn?.cancel()
        turn = scope.launch { perform(action, then) }
    }

    /** «Lo faccio io» (o «Annulla» durante il conto alla rovescia): i segni restano. */
    private fun decline() {
        turn?.cancel()
        pendingAction = null
        overlay?.update { it.copy(pending = null, countdown = null, sensitive = false, note = getString(R.string.nexus_your_turn)) }
    }

    private fun closeCard() {
        pendingAction = null
        overlay?.update { it.copy(caption = "", pending = null, countdown = null, sensitive = false, note = "") }
    }

    private fun ask(
        question: String,
        automatic: Boolean = false,
        typed: Boolean = false,
        refine: Boolean = false,
        forceImage: Boolean = false,
    ) {
        turn?.cancel()
        lastAskAt = SystemClock.uptimeMillis()
        if (!automatic) {
            if (!refine) {
                goal = question
                goalParts.clear()
                goalParts += question.trim()
                routeSteps.clear()
                routeTainted = false
                loops.clear()
                careful = 0
            } else {
                routeTainted = true
            }
            step = 0
            misses = 0
            missAt = null
            lastTap = null
            if (!refine) missedApps.clear()
        }
        pendingAction = null
        turn = scope.launch {
            val shown = overlay ?: return@launch
            settings = (application as GuzzoBotApp).container.settingsStore.settings.first()
            val mode = NexusMode.of(settings.nexusMode)
            // Senza le mani in Accessibilità NEXUS può solo indicare.
            val canAct = mode.acts && NexusHands.instance != null
            val effective = if (canAct) mode else NexusMode.GUIDE
            val seat = seat(settings)
            if (seat == null) {
                say(getString(R.string.guide_no_model))
                return@launch
            }
            // Mentre si fa la foto, il collegamento col provider si apre già.
            (application as GuzzoBotApp).container.chatApi.warmUp(seat.baseUrl, seat.apiKey)
            // Senza rete il modello non risponde: lo si dice subito, invece di aspettare
            // che la chiamata fallisca. I comandi veloci invece funzionano lo stesso.
            if (!online()) {
                NexusLog.add("errore", "nessuna connessione a internet")
                say(getString(R.string.nexus_offline))
                return@launch
            }
            // In silenzio il pop-up non si apre per dire «guardo»: gira l'anello della G.
            // Quello che c'è già (una risposta all'utente) resta finché non serve altro.
            val silent = pace().silent && effective.acts
            shown.update {
                it.copy(
                    status = GuideStatus.THINKING,
                    caption = when {
                        silent && automatic -> it.caption
                        silent -> ""
                        automatic -> getString(R.string.guide_looking)
                        else -> "«$question»"
                    },
                    marks = emptyList(),
                    pending = null, countdown = null,
                    sensitive = false,
                    note = if (step > 0) getString(R.string.nexus_step, step) else "",
                    step = step,
                )
            }
            // Via la bolla e i segni, un attimo, e poi la foto.
            val capture0 = SystemClock.uptimeMillis()
            shown.hide()
            // Dopo una domanda scritta la tastiera sta ancora scendendo: la si aspetta.
            delay(
                when {
                    typed -> KEYBOARD_DELAY_MS
                    pace() == NexusPace.FAST -> FAST_CAPTURE_MS
                    else -> CAPTURE_DELAY_MS
                },
            )
            val shot0 = SystemClock.uptimeMillis()
            val (sw, sh, _) = screenSize()
            // Gli elementi numerati e la foto, letti insieme nello stesso istante.
            val snapshotJob = async(Dispatchers.Default) {
                NexusHands.instance?.let { hands -> runCatching { hands.snapshot(sw, sh) }.getOrNull() }
            }
            val projected = capture
            val frameJob = async {
                if (projected != null) withContext(Dispatchers.Default) { projected.frame() } else NexusHands.instance?.screenshot()
            }
            val snapshot = snapshotJob.await()
            val frame = frameJob.await()
            val shotMs = SystemClock.uptimeMillis() - shot0
            val waitMs = shot0 - capture0
            shown.reveal()
            val elements = snapshot?.elements.orEmpty()
            elementNodes = snapshot?.nodes.orEmpty()
            lastElements = elements
            checkLastTap(ScreenElement.fingerprint(elements))
            // Dopo una mossa, se l'elenco degli elementi è ricco, il modello decide senza
            // immagine: si legge prima. Se gli serve vederla, la chiede e gliela si manda.
            // Mai due turni di fila alla cieca, mai su una schermata nuova (app aperta, home,
            // disegno) e mai dopo un intoppo: lì il modello deve vedere.
            val troubled = trouble || careful > 0
            trouble = false
            if (careful > 0) careful--
            val textTurn = settings.nexusTextTurns && automatic && !forceImage && effective.acts &&
                !troubled && !lastBlind && lastActType !in LOOK_AFTER && elements.size >= TEXT_MIN_ELEMENTS &&
                (frame == null || !ScreenCapture.looksBlank(frame))
            lastBlind = textTurn
            if (frame == null && !textTurn) {
                val hands = NexusHands.instance
                say(
                    getString(
                        when {
                            projected != null -> R.string.guide_no_frame
                            hands == null -> R.string.nexus_no_eyes
                            hands.lastShot == NexusHands.Shot.PROTECTED -> R.string.guide_protected
                            else -> R.string.guide_no_frame
                        },
                    ),
                )
                return@launch
            }
            // Quasi tutto nero. Senza elementi leggibili è un'app protetta (banca, password):
            // ci si ferma. Con gli elementi è un video con protezione anti-copia (Prime Video,
            // Netflix): il video manca dalla foto ma i comandi ci sono, e si va avanti.
            val dark = frame != null && !textTurn && ScreenCapture.looksBlank(frame)
            if (dark && elements.isEmpty()) {
                frame?.recycle()
                say(getString(R.string.guide_protected))
                return@launch
            }
            suspend fun encode(): String? = frame?.let {
                withContext(Dispatchers.Default) {
                    val numbered = ScreenCapture.annotate(it, elements)
                    ScreenCapture.dataUrl(numbered).also { numbered.recycle() }
                }
            }
            val encode0 = SystemClock.uptimeMillis()
            var image = if (textTurn) null else encode()
            val encodeMs = SystemClock.uptimeMillis() - encode0
            val tag = UsageTag(conversationId = null, kind = UsageKind.GUIDE) { charge ->
                charge.costUsd?.let { spent += it }
            }
            // Al ritmo veloce la mossa parte appena il modello l'ha scritta, prima che finisca
            // di rispondere; le mosse delicate (o non dichiarate innocue) aspettano la fine.
            val earlyAllowed = canAct && pace() == NexusPace.FAST &&
                (effective == NexusMode.AUTO || (effective == NexusMode.ASK && !automatic))
            var earlyAction: GuideAction? = null
            var earlyRun: kotlinx.coroutines.Deferred<Begun?>? = null
            // Arrivata la risposta intera, decide il percorso normale: una mossa anticipata
            // che arrivasse dopo partirebbe due volte.
            var replyIn = false
            val turnScope = this
            val onEarly: ((GuideAction) -> Unit)? = if (earlyAllowed) {
                { candidate ->
                    turnScope.launch(Dispatchers.Main.immediate) {
                        if (!replyIn && earlyAction == null && !repeatsMiss(candidate)) {
                            earlyAction = candidate
                            earlyRun = turnScope.async { begin(candidate) }
                        }
                    }
                }
            } else {
                null
            }
            val asked0 = SystemClock.uptimeMillis()
            val prompt = (if (refine) ScreenGuide.refinement(question, goal) else question) +
                if (dark) ScreenGuide.DARK_NOTE else ""
            // Il pensiero si spegne solo per le mosse di routine. Il primo turno di un compito
            // (dove si pianifica) e quello dopo un intoppo ragionano per intero.
            val quick = settings.nexusQuickThinking && automatic && !troubled
            var reply = runCatching {
                withContext(tag) {
                    guide.ask(seat, prompt, image, history, mode = effective, elements = elements, quick = quick, onEarly = onEarly)
                }
            }.getOrElse { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                // Fermato con la G mentre la rete era bloccata: l'errore della chiamata
                // annullata arriva dopo, e non va mostrato come se fosse nuovo.
                if (!isActive) return@launch
                NexusLog.add("errore", error.message ?: error.javaClass.simpleName)
                say(failure(error))
                return@launch
            }
            replyIn = true
            if (!isActive) return@launch
            // Senza immagine non bastava e non c'era la foto da mandare: se ne fa una.
            if (image == null && reply.needScreen && earlyRun == null && frame == null) {
                NexusLog.add("modello", "(senza immagine) chiede di vedere lo schermo")
                ask(question, automatic = true, typed = typed, refine = refine, forceImage = true)
                return@launch
            }
            // Senza immagine non bastava: la si manda adesso, sulla stessa foto.
            var askedAgain = false
            if (image == null && reply.needScreen && earlyRun == null && frame != null) {
                NexusLog.add("modello", "(senza immagine) chiede di vedere lo schermo")
                image = encode()
                askedAgain = true
                replyIn = false
                reply = runCatching {
                    withContext(tag) {
                        guide.ask(seat, prompt, image, history, mode = effective, elements = elements, quick = quick, onEarly = onEarly)
                    }
                }.getOrElse { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (!isActive) return@launch
                    NexusLog.add("errore", error.message ?: error.javaClass.simpleName)
                    say(failure(error))
                    return@launch
                }
                replyIn = true
                if (!isActive) return@launch
            }
            frame?.recycle()
            last = reply
            lastAskAt = SystemClock.uptimeMillis()
            val seconds = (SystemClock.uptimeMillis() - asked0) / 1000.0
            NexusLog.add(
                "modello",
                "(${effective.key}, ${pace().key}, ${elements.size} elementi${if (image == null) ", senza immagine" else ""}, " +
                    "${secs(seconds)} s) " + reply.raw.ifBlank { reply.say },
            )
            if (askedAgain) lastBlind = false
            NexusLog.add("tempi", timings(waitMs, shotMs, if (image == null) null else encodeMs, reply, askedAgain))
            NexusLog.add(
                "mossa",
                reply.action?.let { a ->
                    a.summary() + (a.element?.let { n -> " [elemento $n]" } ?: "") + (if (reply.sensitive) " (delicata)" else "") +
                        (if (reply.then.isNotEmpty()) ", poi " + reply.then.joinToString(", poi ") { it.summary() } else "")
                }
                    ?: if (reply.done) "nessuna: obiettivo raggiunto" else "nessuna: aspetta l'utente",
            )
            earlyAction?.let { a ->
                val note = reply.actionMs?.let { " a ${secs(it / 1000.0)} s" }.orEmpty()
                NexusLog.add("anticipo", "${a.summary()} partita$note, prima che il modello finisse di scrivere")
            }
            // Nella cronologia la risposta resta nello stesso JSON che si chiede al modello.
            history += GuideTurn(question, reply.copy(then = if (pace().chains) reply.then else emptyList()).memory())
            if (history.size > 12) history.removeAt(0)
            val (w, h, _) = screenSize()
            var caption = reply.say
            var warned = false
            if (mode.acts && !canAct && !warnedHands) {
                warnedHands = true
                warned = true
                caption += "\n\n" + getString(R.string.nexus_no_hands)
            }
            val action = reply.action ?: earlyAction
            // Due tocchi a vuoto nello stesso punto: al terzo ci si ferma invece di insistere.
            if (action != null && earlyRun == null && repeatsMiss(action)) {
                step = 0
                misses = 0
                missAt = null
                shown.update {
                    it.copy(
                        status = GuideStatus.IDLE,
                        caption = getString(R.string.nexus_tap_guard),
                        marks = reply.marks,
                        pending = null, countdown = null,
                        note = "",
                        screenWidth = w,
                        screenHeight = h,
                    )
                }
                return@launch
            }
            // In «Chiede conferma» la mossa che l'utente ha appena chiesto con parole sue si fa
            // subito: chiederle il sì sarebbe chiedere due volte. Il sì serve per le mosse
            // che NEXUS decide da solo dopo, e sempre per quelle delicate.
            val asked = !automatic && effective == NexusMode.ASK && !reply.sensitive
            val waits = earlyRun == null && action != null && !asked && (effective == NexusMode.ASK || reply.sensitive)
            // In silenzio il pop-up si apre solo se c'è qualcosa per l'utente: una domanda o
            // il risultato (nessuna mossa), un sì da dare, la risposta a quello che ha detto.
            val tell = !silent || action == null || waits || refine || warned || reply.sensitive
            shown.update {
                it.copy(
                    status = if (tell || action == null) GuideStatus.IDLE else GuideStatus.ACTING,
                    caption = if (tell) caption else it.caption,
                    marks = reply.marks,
                    pending = if (waits && action != null) describe(action) else null,
                    sensitive = action != null && reply.sensitive,
                    note = if (step > 0 && action == null) "" else it.note,
                    screenWidth = w,
                    screenHeight = h,
                )
            }
            if (tell) voice(reply.say)
            updateNotification()
            if (action == null) {
                if (reply.done) {
                    rememberRoute()
                    step = 0
                }
                return@launch
            }
            val chain = if (pace().chains) reply.then else emptyList()
            val started = earlyRun
            when {
                // La mossa è già partita mentre il modello finiva di scrivere: si continua da lì.
                started != null -> {
                    val begun = started.await() ?: return@launch
                    val ran = earlyAction ?: return@launch
                    finish(ran, begun, if (sameMove(ran, reply.action)) chain else emptyList())
                }
                asked || effective == NexusMode.AUTO && !reply.sensitive -> {
                    // Piano: un attimo per far vedere dove sta per toccare. Veloce: tocca e basta.
                    delay(
                        when (pace()) {
                            NexusPace.SLOW -> PREVIEW_MS
                            NexusPace.NORMAL -> NORMAL_PREVIEW_MS
                            NexusPace.FAST -> 0L
                        },
                    )
                    perform(action, chain)
                }
                effective == NexusMode.AUTO && settings.nexusCountdown -> countdown(action)
                else -> {
                    pendingAction = action
                    pendingThen = chain
                }
            }
        }
    }

    /**
     * In autonomia, una mossa delicata parte dopo tre secondi: c'è il tempo di
     * leggerla e di annullarla, o di farla partire subito.
     */
    private suspend fun countdown(action: GuideAction) {
        pendingAction = action
        pendingThen = emptyList()
        val move = describe(action)
        for (left in COUNTDOWN_S downTo 1) {
            overlay?.update { it.copy(pending = move, sensitive = true, countdown = left) }
            delay(1000)
        }
        pendingAction = null
        overlay?.update { it.copy(pending = null, sensitive = false, countdown = null) }
        perform(action)
    }

    /** Dopo un tocco, se lo schermo è identico a prima, il tocco non è servito. */
    private fun checkLastTap(print: Int?) {
        screenPrint = print
        val tap = lastTap ?: return
        lastTap = null
        if (print == null || print != tap.third) {
            misses = 0
            missAt = null
            return
        }
        val here = tap.first to tap.second
        misses = if (missAt?.let { near(it, here) } == true) misses + 1 else 1
        missAt = here
    }

    private fun repeatsMiss(action: GuideAction): Boolean {
        if (misses < 2 || (action.type != ActType.TAP && action.type != ActType.LONG_PRESS)) return false
        val target = action.target ?: return false
        return missAt?.let { near(it, target.centerX to target.centerY) } == true
    }

    private fun near(a: Pair<Float, Float>, b: Pair<Float, Float>): Boolean {
        val dx = a.first - b.first
        val dy = a.second - b.second
        return dx * dx + dy * dy < NEAR * NEAR
    }

    /** Una mossa eseguita: com'è andata e quanto ci ha messo. */
    private data class Begun(val failure: String?, val ms: Long)

    /**
     * Una mossa sola, poi una nuova foto dello schermo e la decisione dopo.
     * Si ferma da solo dopo [MAX_STEPS] mosse per richiesta.
     */
    private suspend fun perform(action: GuideAction, then: List<GuideAction> = emptyList()) {
        val begun = begin(action) ?: return
        finish(action, begun, then)
    }

    /** La mossa in sé, con le mani di NEXUS. Null se non si può fare (niente mani, troppi passi). */
    private suspend fun begin(action: GuideAction): Begun? {
        val hands = NexusHands.instance
        if (hands == null) {
            overlay?.update { it.copy(status = GuideStatus.IDLE, caption = getString(R.string.nexus_no_hands), pending = null, countdown = null) }
            return null
        }
        step++
        if (step > MAX_STEPS) {
            step = 0
            NexusLog.add("fermo", "raggiunte $MAX_STEPS mosse per questa richiesta")
            overlay?.update { it.copy(status = GuideStatus.IDLE, caption = getString(R.string.nexus_too_many, MAX_STEPS), note = "") }
            return null
        }
        overlay?.update {
            it.copy(status = GuideStatus.ACTING, note = describe(action) + " · " + getString(R.string.nexus_step, step), step = step)
        }
        // I tasti di una tastiera o di un tastierino cambiano poco lo schermo: lì il freno non serve.
        val target = action.target
        lastTap = if (target != null && screenPrint != null &&
            (action.type == ActType.TAP || action.type == ActType.LONG_PRESS) && action.label.trim().length > 1
        ) {
            Triple(target.centerX, target.centerY, screenPrint!!)
        } else {
            null
        }
        val started = SystemClock.uptimeMillis()
        val failure = act(hands, action)
        return Begun(failure, SystemClock.uptimeMillis() - started)
    }

    /** Dopo la mossa: le mosse in catena, l'attesa che lo schermo si fermi, e il turno dopo. */
    private suspend fun finish(action: GuideAction, begun: Begun, then: List<GuideAction>) {
        val hands = NexusHands.instance ?: return
        val failure = begun.failure
        lastActType = action.type
        NexusLog.add("esito", (failure ?: "fatto: ${action.summary()}") + " (${secs(begun.ms / 1000.0)} s)")
        if (failure != null) {
            routeTainted = true
            trouble = true
        } else {
            routeSteps += action
        }
        // L'app non si trova col nome: invece di fermarsi, il modello la cerca nel drawer.
        if (failure != null && action.type == ActType.OPEN_APP && goal.isNotBlank() && missedApps.add(action.app.lowercase())) {
            overlay?.update { it.copy(caption = failure, marks = emptyList()) }
            delay(ACT_SETTLE_MS)
            ask(ScreenGuide.missingApp(action.app, goal), automatic = true)
            return
        }
        if (failure != null) {
            step = 0
            overlay?.update { it.copy(status = GuideStatus.IDLE, caption = failure, marks = emptyList(), note = "") }
            return
        }
        overlay?.update { it.copy(marks = emptyList()) }
        // Le mosse già decise si fanno di fila: niente foto e niente modello in mezzo.
        val done = arrayListOf(action)
        var previous = action
        var missing: String? = null
        var wrongText: Pair<String, String>? = null
        fun checkTyped(move: GuideAction): Boolean {
            val other = typedOther ?: return false
            typedOther = null
            if (move.type != ActType.TYPE) return false
            wrongText = move.text to other
            trouble = true
            NexusLog.add("scrittura", "nel campo c'è «$other» invece di «${move.text.take(60)}»")
            return true
        }
        val stopNow = checkTyped(action)
        // Un «wait» in fondo alla catena non serve: dopo si aspetta comunque lo schermo fermo.
        val planned0 = when {
            stopNow -> emptyList()
            then.lastOrNull()?.type == ActType.WAIT -> then.dropLast(1)
            else -> then
        }
        for (planned in planned0) {
            if (step >= MAX_STEPS) break
            val waited = settle(previous)
            val next = relocate(planned)
            if (next == null) {
                trouble = true
                missing = planned.label.takeIf { it.isNotBlank() }
                NexusLog.add("catena", "fermata dopo ${secs(waited / 1000.0)} s: non trovo «${planned.label.ifBlank { planned.summary() }}»")
                break
            }
            step++
            overlay?.update {
                it.copy(status = GuideStatus.ACTING, note = describe(next) + " · " + getString(R.string.nexus_step, step), step = step)
            }
            val t0 = SystemClock.uptimeMillis()
            val missed = act(hands, next)
            NexusLog.add(
                "esito",
                (missed ?: "fatto: ${next.summary()}") + " (in catena, ${secs((SystemClock.uptimeMillis() - t0) / 1000.0)} s)",
            )
            // Non è andata: decide il modello, guardando lo schermo com'è adesso.
            if (missed != null) {
                routeTainted = true
                trouble = true
                break
            }
            lastActType = next.type
            routeSteps += next
            done += next
            previous = next
            if (checkTyped(next)) break
        }
        val waited = settle(previous)
        NexusLog.add("attesa", "schermo fermo in ${secs(waited / 1000.0)} s")
        // Gira in tondo: il turno dopo guarda lo schermo, ragiona per intero e sa di doverlo evitare.
        val loop = done.firstNotNullOfOrNull { loops.add(it) }
        if (loop != null) {
            trouble = true
            careful = CAREFUL_TURNS
            routeTainted = true
            NexusLog.add("giro", "ripete «$loop»: il prossimo turno ragiona e guarda lo schermo")
        }
        ask(
            ScreenGuide.continuation(done, goal, missing) +
                (wrongText?.let { (wanted, got) -> ScreenGuide.typedNote(wanted, got) } ?: "") +
                (loop?.let { ScreenGuide.loopNote(it) } ?: ""),
            automatic = true,
        )
    }

    /**
     * L'elemento di una mossa in catena era nella foto di prima: dopo la mossa
     * precedente può essersi spostato. Lo si ritrova per nome nello schermo di
     * adesso; se non c'è più la catena si ferma. Scrivere senza il campo vuol
     * dire scrivere in quello attivo, che di solito è proprio quello appena toccato.
     */
    private suspend fun relocate(action: GuideAction): GuideAction? {
        val hands = NexusHands.instance ?: return null
        val wanted = action.element?.let { id -> lastElements.firstOrNull { it.id == id } }
        val needsPlace = action.type == ActType.TAP || action.type == ActType.LONG_PRESS
        // Indicata solo per nome: un elemento che doveva comparire dopo le mosse di prima.
        if (wanted == null && needsPlace && action.target == null && action.label.isNotBlank()) {
            return findByName(hands, action)
        }
        if (wanted == null) return if (needsPlace) null else action
        val (w, h, _) = screenSize()
        val snap = withContext(Dispatchers.Default) { runCatching { hands.snapshot(w, h) }.getOrNull() } ?: return null
        val found = wanted.label.takeIf { it.isNotBlank() }?.let { label ->
            snap.elements
                .filter { it.label == label && it.role == wanted.role }
                .minByOrNull { (it.centerX - wanted.centerX).let { d -> d * d } + (it.centerY - wanted.centerY).let { d -> d * d } }
        }
        if (found == null) {
            return if (action.type == ActType.TYPE) action.copy(element = null, target = null) else null
        }
        elementNodes = snap.nodes
        lastElements = snap.elements
        return action.copy(element = found.id, target = found.asMark(text = action.label))
    }

    /** Cerca per nome l'elemento di una mossa pianificata; riprova una volta, se lo schermo sta ancora caricando. */
    private suspend fun findByName(hands: NexusHands, action: GuideAction): GuideAction? {
        val (w, h, _) = screenSize()
        repeat(FIND_TRIES) { attempt ->
            if (attempt > 0) delay(FIND_RETRY_MS)
            val snap = withContext(Dispatchers.Default) { runCatching { hands.snapshot(w, h) }.getOrNull() } ?: return@repeat
            val found = ScreenGuide.findByLabel(snap.elements, action.label) ?: return@repeat
            elementNodes = snap.nodes
            lastElements = snap.elements
            screenPrint = ScreenElement.fingerprint(snap.elements)
            return action.copy(element = found.id, target = found.asMark(text = action.label))
        }
        return null
    }

    /**
     * Aspetta che lo schermo smetta di cambiare dopo una mossa, invece di una
     * pausa fissa: di solito bastano pochi decimi di secondo. Al ritmo lento
     * resta la pausa lunga, per seguire con gli occhi.
     */
    private suspend fun settle(action: GuideAction): Long {
        if (action.type == ActType.WAIT) return 0
        val hands = NexusHands.instance
        val pace = pace()
        if (pace == NexusPace.SLOW || hands == null) {
            delay(ACT_SETTLE_MS)
            return ACT_SETTLE_MS
        }
        val big = action.type == ActType.OPEN_APP || action.type == ActType.APP_DRAWER ||
            action.type == ActType.HOME || action.type == ActType.BACK
        val least = when {
            big -> BIG_SETTLE_MIN_MS
            pace == NexusPace.FAST -> FAST_SETTLE_MIN_MS
            else -> NORMAL_SETTLE_MIN_MS
        }
        val most = if (big) BIG_SETTLE_MAX_MS else SETTLE_MAX_MS
        val started = SystemClock.uptimeMillis()
        delay(least)
        val (w, h, _) = screenSize()
        var previous: Int? = null
        var first = true
        while (SystemClock.uptimeMillis() - started < most) {
            val print = withContext(Dispatchers.Default) {
                runCatching { ScreenElement.fingerprint(hands.snapshot(w, h).elements) }.getOrNull()
            }
            if (!first && print == previous) return SystemClock.uptimeMillis() - started
            first = false
            previous = print
            delay(SETTLE_POLL_MS)
        }
        return SystemClock.uptimeMillis() - started
    }

    private fun secs(value: Double) = String.format(java.util.Locale.ROOT, "%.2f", value)

    /** La riga «tempi» del registro: dove è andato il tempo di questo turno. */
    private fun timings(waitMs: Long, shotMs: Long, encodeMs: Long?, reply: GuideReply, again: Boolean): String = buildString {
        append("foto ").append(secs((waitMs + shotMs) / 1000.0)).append(" s")
        append(" (attesa ").append(secs(waitMs / 1000.0)).append(" + scatto ").append(secs(shotMs / 1000.0)).append(')')
        append(" · ")
        if (encodeMs == null) append("senza immagine") else append("immagine ").append(secs(encodeMs / 1000.0)).append(" s")
        if (again) append(" (chiesta dopo)")
        val t = reply.timing
        if (t != null) {
            append(" · modello ").append(secs(t.totalMs / 1000.0)).append(" s")
            append(" (primo testo ").append(secs(t.firstMs / 1000.0)).append(" s")
            reply.actionMs?.let { append(", mossa partita a ").append(secs(it / 1000.0)).append(" s") }
            append(')')
            append(" · pensiero ").append(t.thinking)
            if (t.reasoningChars > 0) append(" (ha ragionato lo stesso: ").append(t.reasoningChars).append(" caratteri)")
        }
    }

    /** La mossa partita in anticipo è quella della risposta finita (stesso tipo e stesso bersaglio). */
    private fun sameMove(a: GuideAction, b: GuideAction?): Boolean =
        b != null && a.type == b.type && a.element == b.element && a.label == b.label && a.text == b.text &&
            a.app == b.app && a.direction == b.direction

    /** Esegue la mossa con le mani di NEXUS; null se è andata, altrimenti cosa dire. */
    private suspend fun act(hands: NexusHands, action: GuideAction): String? {
        val (w, h, _) = screenSize()
        fun x(mark: Mark) = mark.centerX * w
        fun y(mark: Mark) = mark.centerY * h
        acting = true
        overlay?.passThrough(true)
        try {
            delay(PASS_THROUGH_MS)
            return when (action.type) {
                ActType.TAP, ActType.LONG_PRESS -> {
                    val target = action.target ?: return getString(R.string.nexus_act_failed)
                    val node = action.element?.let { elementNodes[it] }
                    when {
                        hands.tap(x(target), y(target), long = action.type == ActType.LONG_PRESS) -> null
                        // Il gesto non è partito: si prova col clic dell'accessibilità.
                        action.type == ActType.TAP && node != null && hands.click(node) -> null
                        else -> getString(R.string.nexus_act_failed)
                    }
                }
                ActType.TYPE -> {
                    // Il campo indicato col numero si riempie direttamente, senza toccarlo.
                    val node = action.element?.let { elementNodes[it] }
                    var typed = node?.let { hands.typeInto(it, action.text, action.submit) }
                    if (typed?.written != true) {
                        action.target?.let {
                            hands.tap(x(it), y(it))
                            delay(FOCUS_MS)
                        }
                        typed = hands.type(action.text, action.submit)
                    }
                    // Il campo non contiene quello che si voleva: non è un errore che ferma
                    // tutto, ma la catena si interrompe e il modello lo sa, con il testo vero.
                    typedOther = typed.actual?.take(120)
                    if (typed.written) null else getString(R.string.nexus_no_field)
                }
                ActType.SCROLL -> {
                    val cx = action.target?.let(::x) ?: (w / 2f)
                    val cy = action.target?.let(::y) ?: (h / 2f)
                    val dy = h * SCROLL_SPAN / 2f
                    val dx = w * SCROLL_SPAN / 2f
                    val ok = when (action.direction) {
                        "up" -> hands.swipe(cx, cy - dy, cx, cy + dy)
                        "left" -> hands.swipe(cx - dx, cy, cx + dx, cy)
                        "right" -> hands.swipe(cx + dx, cy, cx - dx, cy)
                        else -> hands.swipe(cx, cy + dy, cx, cy - dy)
                    }
                    if (ok) null else getString(R.string.nexus_act_failed)
                }
                ActType.BACK -> if (hands.back()) null else getString(R.string.nexus_act_failed)
                ActType.HOME -> if (hands.home()) null else getString(R.string.nexus_act_failed)
                ActType.OPEN_APP -> if (openApp(action.app)) null else getString(R.string.nexus_no_app, action.app)
                // Il drawer si apre con il dito che sale dal fondo della home, sopra la barra di
                // navigazione e sotto i widget: a metà schermo si scorrerebbe un widget.
                ActType.APP_DRAWER -> {
                    hands.home()
                    delay(HOME_SETTLE_MS)
                    if (hands.swipe(w / 2f, h * DRAWER_FROM, w / 2f, h * DRAWER_TO)) null else getString(R.string.nexus_act_failed)
                }
                ActType.WAIT -> {
                    delay(WAIT_MS)
                    null
                }
                ActType.DRAW -> {
                    val strokes = action.strokes.map { stroke -> stroke.map { it.x * w to it.y * h } }
                    if (hands.draw(strokes)) null else getString(R.string.nexus_act_failed)
                }
            }
        } finally {
            overlay?.passThrough(false)
            acting = false
            quietUntil = SystemClock.uptimeMillis() + QUIET_MS
        }
    }

    /** Apre un'app per nome, come appare sul telefono: prima uguale, poi che lo contiene. */
    /**
     * Apre un'app per nome. [strict]: solo il nome esatto o un'app di sistema
     * («telefono», «fotocamera»), mai una somiglianza: serve ai comandi veloci,
     * dove «apri la quarta foto» non deve aprire Google Foto.
     */
    private fun openApp(name: String, strict: Boolean = false): Boolean {
        val wanted = name.trim().lowercase()
        if (wanted.isEmpty()) return false
        val manager = packageManager
        // A volte il modello scrive il pacchetto («com.niksoftware.snapseed») invece del nome.
        if ('.' in wanted && ' ' !in wanted) {
            manager.getLaunchIntentForPackage(wanted)?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { startActivity(intent) }.isSuccess) return true
            }
        }
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = manager.queryIntentActivities(query, 0).map { it to it.loadLabel(manager).toString().trim().lowercase() }
        val exact = apps.firstOrNull { it.second == wanted || QuickCommands.normalize(it.second) == QuickCommands.normalize(wanted) }
        // «Telefono» su molti telefoni si chiama «Chiamate» o «Contatti»: si apre
        // l'app che Android usa per quel compito, qualunque nome abbia.
        if (exact == null) AppAliases.of(wanted)?.let { app -> if (openSystem(app)) return true }
        if (strict && exact == null) return false
        val match = exact
            ?: apps.firstOrNull { it.second.startsWith(wanted) }
            ?: apps.firstOrNull { it.second.contains(wanted) }
            // «google earth» contiene sia «earth» sia «google»: vince il nome più lungo.
            ?: apps.filter { it.second.length >= 3 && wanted.contains(it.second) }.maxByOrNull { it.second.length }
            ?: return false
        val info = match.first.activityInfo
        val launch = manager.getLaunchIntentForPackage(info.packageName)
            ?: Intent(query).setClassName(info.packageName, info.name)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { startActivity(launch) }.isSuccess
    }

    private fun openSystem(app: SystemApp): Boolean {
        fun category(name: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, name)
        val intent = when (app) {
            SystemApp.PHONE -> Intent(Intent.ACTION_DIAL)
            SystemApp.MESSAGES -> category(Intent.CATEGORY_APP_MESSAGING)
            SystemApp.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            SystemApp.SETTINGS -> Intent(Settings.ACTION_SETTINGS)
            SystemApp.CONTACTS -> category(Intent.CATEGORY_APP_CONTACTS)
            SystemApp.GALLERY -> category(Intent.CATEGORY_APP_GALLERY)
            SystemApp.CALENDAR -> category(Intent.CATEGORY_APP_CALENDAR)
            SystemApp.BROWSER -> category(Intent.CATEGORY_APP_BROWSER)
            SystemApp.EMAIL -> category(Intent.CATEGORY_APP_EMAIL)
            SystemApp.CALCULATOR -> category(Intent.CATEGORY_APP_CALCULATOR)
            SystemApp.MAPS -> category(Intent.CATEGORY_APP_MAPS)
            SystemApp.MUSIC -> category(Intent.CATEGORY_APP_MUSIC)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { startActivity(intent) }.isSuccess
    }

    /** La mossa detta all'utente, per il pop-up e la riga del passo. */
    private fun describe(action: GuideAction): String = when (action.type) {
        ActType.TAP -> if (action.label.isNotBlank()) {
            getString(R.string.nexus_act_tap, action.label)
        } else {
            getString(R.string.nexus_act_tap_plain)
        }
        ActType.LONG_PRESS -> if (action.label.isNotBlank()) {
            getString(R.string.nexus_act_long, action.label)
        } else {
            getString(R.string.nexus_act_long_plain)
        }
        ActType.TYPE -> getString(R.string.nexus_act_type, action.text.take(60)) + if (action.submit) " ↵" else ""
        ActType.SCROLL -> getString(
            when (action.direction) {
                "up" -> R.string.nexus_act_scroll_up
                "left" -> R.string.nexus_act_scroll_left
                "right" -> R.string.nexus_act_scroll_right
                else -> R.string.nexus_act_scroll_down
            },
        )
        ActType.BACK -> getString(R.string.nexus_act_back)
        ActType.HOME -> getString(R.string.nexus_act_home)
        ActType.OPEN_APP -> getString(R.string.nexus_act_open, action.app)
        ActType.APP_DRAWER -> getString(R.string.nexus_act_drawer)
        ActType.WAIT -> getString(R.string.nexus_act_wait)
        ActType.DRAW -> getString(R.string.nexus_act_draw)
    }

    /** Il motivo di un errore detto come lo direbbe una persona, non come lo scrive Java. */
    private fun failure(error: Throwable): String = when {
        // Credito finito (402) o limite della chiave raggiunto: si dice a chi chiedere di ricaricare.
        error is com.lucio.guzzobot.data.remote.ApiException && creditGone(error) -> {
            NexusLog.add("credito", "finito (${error.code})")
            val from = settings.nexusInviteFrom.takeIf { it.isNotBlank() && it != "?" }
            when {
                from != null -> getString(R.string.nexus_credit_gift_over, from)
                settings.nexusInviteFrom == "?" -> getString(R.string.nexus_credit_gift_over_anon)
                else -> getString(R.string.nexus_credit_over)
            }
        }
        else -> plainFailure(error)
    }

    private fun creditGone(error: com.lucio.guzzobot.data.remote.ApiException): Boolean {
        val text = error.message.orEmpty().lowercase()
        return error.code == 402 ||
            (error.code == 403 && ("limit" in text || "credit" in text || "insufficient" in text))
    }

    private fun plainFailure(error: Throwable): String = when (error) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException ->
            getString(R.string.nexus_offline)
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> getString(R.string.nexus_timeout)
        else -> getString(R.string.guide_failed, (error.message ?: error.javaClass.simpleName).take(160))
    }

    private fun online(): Boolean {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = manager.getNetworkCapabilities(manager.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun say(text: String) {
        overlay?.update { it.copy(status = GuideStatus.IDLE, caption = text, marks = emptyList(), pending = null, countdown = null, note = "") }
        voice(text)
    }

    /** NEXUS risponde per scritto; la voce solo se l'utente l'ha chiesta. */
    private fun voice(text: String) {
        if (!settings.nexusSpeak) return
        // Il microfono si chiude mentre parla il telefono, o NEXUS sentirebbe se stesso.
        mouthBusy = true
        earJob?.cancel()
        if (conversing) listener.stop()
        overlay?.update { it.copy(status = GuideStatus.SPEAKING, hearing = "") }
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
                mouthBusy = false
                overlay?.update { if (it.status == GuideStatus.SPEAKING) it.copy(status = GuideStatus.IDLE) else it }
                reopenEar()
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
        earActive.value = false
        refreshTile(this)
        turn?.cancel()
        followUp?.cancel()
        conversing = false
        earJob?.cancel()
        runCatching { music.stop() }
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
        const val ACTION_LISTEN = "com.lucio.guzzobot.guide.LISTEN"
        const val ACTION_STOP = "com.lucio.guzzobot.guide.STOP"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CHANNEL = "guida"
        private const val NOTIFICATION_ID = 4711
        private const val CAPTURE_DELAY_MS = 220L
        private const val KEYBOARD_DELAY_MS = 600L
        private const val SETTLE_MS = 1800L
        private const val PREVIEW_MS = 700L
        private const val ACT_SETTLE_MS = 1200L
        private const val PASS_THROUGH_MS = 120L
        private const val FOCUS_MS = 450L
        private const val WAIT_MS = 1500L
        private const val QUIET_MS = 900L
        private const val SCROLL_SPAN = 0.45f
        private const val MAX_STEPS = 40
        private const val COUNTDOWN_S = 3
        private const val NEAR = 0.05f
        private const val EAR_GAP_MS = 250L
        private const val EAR_RETRY_MS = 1500L
        private const val EAR_IDLE_MS = 120_000L
        private const val CONTEXT_MS = 300_000L
        private const val MAX_ADDITIONS = 4
        private const val CALLED_MS = 20_000L
        private const val HOME_SETTLE_MS = 700L
        private const val DRAWER_FROM = 0.86f
        private const val DRAWER_TO = 0.30f
        private const val ANSWER_MS = 60_000L
        private const val MUSIC_POLL_MS = 1_500L
        private const val FAST_CAPTURE_MS = 120L

        /** Da quanti elementi in su, dopo una mossa, l'elenco basta senza immagine. */
        private const val TEXT_MIN_ELEMENTS = 12

        /** Dopo un giro in tondo, per quanti turni si guarda e si ragiona per intero. */
        private const val CAREFUL_TURNS = 3

        /** Dopo queste mosse lo schermo è nuovo: il turno dopo ha sempre l'immagine. */
        private val LOOK_AFTER = setOf(ActType.OPEN_APP, ActType.HOME, ActType.APP_DRAWER, ActType.DRAW, ActType.BACK)
        private const val FIND_TRIES = 2
        private const val FIND_RETRY_MS = 400L
        private const val PARTIAL_STABLE_MS = 350L
        private const val NORMAL_PREVIEW_MS = 200L
        private const val FAST_SETTLE_MIN_MS = 200L
        private const val NORMAL_SETTLE_MIN_MS = 350L
        private const val BIG_SETTLE_MIN_MS = 450L
        private const val SETTLE_MAX_MS = 1600L
        private const val BIG_SETTLE_MAX_MS = 2500L
        private const val SETTLE_POLL_MS = 150L

        private val running = MutableStateFlow(false)

        /** Se NEXUS è acceso: la sua scheda nell'app lo mostra. */
        val isRunning: StateFlow<Boolean> = running

        /** NEXUS sta usando il microfono (ascolto continuo o una frase). */
        val earActive = MutableStateFlow(false)

        /** Dopo il consenso alla cattura: ogni consenso vale una volta sola. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenGuideService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        /** L'avvio senza consenso alla condivisione: serve NEXUS attivo in Accessibilità (Android 11+). */
        fun startWithHands(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ScreenGuideService::class.java).setAction(ACTION_START),
            )
        }

        /** Come toccare la G: NEXUS si mette in ascolto. */
        fun talk(context: Context) {
            context.startService(Intent(context, ScreenGuideService::class.java).setAction(ACTION_TALK))
        }

        /** Chiamato a voce: si mette in ascolto se non sta già lavorando. */
        fun listen(context: Context) {
            context.startService(Intent(context, ScreenGuideService::class.java).setAction(ACTION_LISTEN))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenGuideService::class.java).setAction(ACTION_STOP))
        }

        /** Il riquadro nella tendina mostra se NEXUS è acceso. */
        fun refreshTile(context: Context) {
            runCatching {
                android.service.quicksettings.TileService.requestListeningState(
                    context,
                    android.content.ComponentName(context, NexusTileService::class.java),
                )
            }
        }
    }
}
