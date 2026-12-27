package com.lucio.guzzobot

import android.app.Application
import android.content.Context
import com.lucio.guzzobot.data.agent.AgentEngine
import com.lucio.guzzobot.data.crash.CrashGuard
import com.lucio.guzzobot.data.crash.CrashStore
import com.lucio.guzzobot.data.model.ModelRefresher
import com.lucio.guzzobot.work.ModelRefreshWorker
import com.lucio.guzzobot.data.files.AttachmentStore
import com.lucio.guzzobot.data.mcp.McpClient
import com.lucio.guzzobot.data.mcp.McpOAuth
import com.lucio.guzzobot.data.local.GuzzoBotDatabase
import com.lucio.guzzobot.data.media.AudioPlayer
import com.lucio.guzzobot.data.media.AudioRecorder
import com.lucio.guzzobot.data.media.DeviceListener
import com.lucio.guzzobot.data.media.DeviceSpeaker
import com.lucio.guzzobot.data.prefs.SecretStore
import com.lucio.guzzobot.data.prefs.SettingsStore
import com.lucio.guzzobot.data.remote.ChatApi
import com.lucio.guzzobot.data.repo.ChatRepository
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.serialization.json.Json

/** Dipendenze costruite a mano: l'app è piccola e non serve un framework DI. */
class AppContainer(
    private val app: Application,
    val secretStore: SecretStore = SecretStore(app),
) {
    val appContext: android.content.Context get() = app

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        isLenient = true
    }
    private val database = GuzzoBotDatabase.create(app)
    val repository = ChatRepository(database.chatDao())
    val taskDao = database.taskDao()
    val projectDao = database.projectDao()
    val artifactDao = database.artifactDao()
    val settingsStore = SettingsStore(app, json)
    val usageDao = database.usageDao()
    val priceBook = com.lucio.guzzobot.data.usage.PriceBook(java.io.File(app.filesDir, "prices"), json)
    val ledger = com.lucio.guzzobot.data.usage.UsageLedger(usageDao, priceBook)
    val chatApi = ChatApi(json).also { it.meter = ledger }
    val attachmentStore = AttachmentStore(app)
    val audioRecorder = AudioRecorder(app)
    val audioPlayer = AudioPlayer()
    val deviceSpeaker = DeviceSpeaker(app)
    val deviceListener = DeviceListener(app)
    val agentEngine = AgentEngine(repository, chatApi, json, artifactDao)
    val modelRefresher = ModelRefresher(chatApi, settingsStore, secretStore)
    val mcpClient = McpClient(json)
    val mcpOAuth = McpOAuth(json)
    val webAccess = com.lucio.guzzobot.data.web.WebAccess(json)
}

open class GuzzoBotApp : Application() {
    lateinit var container: AppContainer
        private set

    /** L'ultimo crash, se c'è stato: lo si offre da condividere al lancio dopo. */
    val crashes: CrashStore by lazy { CrashStore(java.io.File(filesDir, "crash/ultimo.txt")) }

    /**
     * Falso se l'avvio non è riuscito: l'app allora mostra solo il rapporto
     * del crash, invece di chiudersi a ogni tocco senza dire perché.
     */
    val ready: Boolean get() = ::container.isInitialized

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Per primo, prima ancora dei provider che Android avvia da sé: un
        // crash in quello che segue va annotato anche lui.
        CrashGuard.install(crashes)
    }

    override fun onCreate() {
        super.onCreate()
        com.lucio.guzzobot.data.guide.NexusLog.init(this)
        try {
            // Carica i font che PDFBox usa per estrarre il testo dai PDF.
            PDFBoxResourceLoader.init(this)
            container = createContainer()
        } catch (error: Exception) {
            // Rilanciarlo chiuderebbe l'app prima di poter mostrare il motivo,
            // e così a ogni apertura: meglio annotarlo e farlo vedere.
            CrashGuard.record(crashes, error, "avvio")
            return
        }
        scheduleWork()
        // Se Android ha spento le mani di NEXUS, si riaccendono appena l'app riparte.
        runCatching { com.lucio.guzzobot.service.guide.HandsKeeper.restore(this) }
    }

    /** Aperti perché i test possano avviare l'app senza Keystore né WorkManager. */
    protected open fun createContainer(): AppContainer = AppContainer(this)

    protected open fun scheduleWork() {
        // Gli elenchi dei modelli invecchiano: una volta a settimana si ricontrollano.
        ModelRefreshWorker.ensureScheduled(this)
    }
}
