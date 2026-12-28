package com.lucio.guzzobot.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lucio.guzzobot.AppContainer
import com.lucio.guzzobot.data.files.AttachmentStore
import com.lucio.guzzobot.data.agent.AgentEngine
import com.lucio.guzzobot.data.agent.AgentLimits
import com.lucio.guzzobot.data.agent.AgentRun
import com.lucio.guzzobot.data.agent.ToolHub
import com.lucio.guzzobot.data.model.Today
import com.lucio.guzzobot.data.web.WebAccess
import com.lucio.guzzobot.data.web.WebRunner
import com.lucio.guzzobot.data.web.WebTools
import java.util.Locale
import com.lucio.guzzobot.data.mcp.McpOAuth
import com.lucio.guzzobot.data.mcp.McpUnauthorized
import com.lucio.guzzobot.data.mcp.OAuthConfig
import com.lucio.guzzobot.data.mcp.OAuthDiscovery
import com.lucio.guzzobot.data.mcp.Pkce
import com.lucio.guzzobot.data.auth.LoopbackCallback
import com.lucio.guzzobot.data.auth.OpenRouterLogin
import com.lucio.guzzobot.data.mcp.McpClient
import com.lucio.guzzobot.data.mcp.McpServer
import com.lucio.guzzobot.data.files.TextExtractor
import com.lucio.guzzobot.data.local.ConversationEntity
import com.lucio.guzzobot.data.local.MessageEntity
import com.lucio.guzzobot.data.local.ArtifactDao
import com.lucio.guzzobot.data.local.ArtifactEntity
import com.lucio.guzzobot.data.local.ProjectDao
import com.lucio.guzzobot.data.local.ProjectEntity
import com.lucio.guzzobot.data.local.ScheduledTaskEntity
import com.lucio.guzzobot.data.local.TaskDao
import com.lucio.guzzobot.data.media.AudioPlayer
import com.lucio.guzzobot.data.media.AudioRecorder
import com.lucio.guzzobot.data.media.DeviceListener
import com.lucio.guzzobot.data.media.EchoGuard
import com.lucio.guzzobot.data.media.VoiceStage
import com.lucio.guzzobot.data.media.SpeechText
import com.lucio.guzzobot.data.media.VoiceOption
import com.lucio.guzzobot.data.media.VoiceSetup
import com.lucio.guzzobot.data.media.DeviceSpeaker
import com.lucio.guzzobot.data.model.AppSettings
import com.lucio.guzzobot.data.model.Attachment
import com.lucio.guzzobot.data.model.AttachmentKind
import com.lucio.guzzobot.data.model.ModelCapabilities
import com.lucio.guzzobot.data.model.ModelRef
import com.lucio.guzzobot.data.model.ModelRefresher
import com.lucio.guzzobot.data.model.VisionRouting
import com.lucio.guzzobot.data.model.Provider
import com.lucio.guzzobot.data.mcp.McpAuth
import com.lucio.guzzobot.data.mcp.McpCatalog
import com.lucio.guzzobot.data.mcp.McpEntry
import com.lucio.guzzobot.data.skills.Skill
import com.lucio.guzzobot.data.skills.SkillCatalog
import com.lucio.guzzobot.data.skills.SkillTools
import com.lucio.guzzobot.data.skills.SkillComposer
import com.lucio.guzzobot.data.remote.GoogleImages
import com.lucio.guzzobot.data.agent.ImageMaker
import com.lucio.guzzobot.data.agent.ImageTools
import com.lucio.guzzobot.data.model.ImageApi
import com.lucio.guzzobot.data.model.Identity
import com.lucio.guzzobot.data.model.KeyDetector
import com.lucio.guzzobot.data.skills.AgentGift
import com.lucio.guzzobot.data.guide.GuideSeats
import com.lucio.guzzobot.data.model.ModelCatalog
import com.lucio.guzzobot.data.model.ProviderCatalog
import com.lucio.guzzobot.data.model.Providers
import com.lucio.guzzobot.data.model.Roles
import com.lucio.guzzobot.data.model.ThemeMode
import com.lucio.guzzobot.data.prefs.SecretStore
import com.lucio.guzzobot.data.prefs.SettingsStore
import com.lucio.guzzobot.data.remote.ApiMessage
import com.lucio.guzzobot.data.remote.ChatApi
import com.lucio.guzzobot.data.remote.Content
import com.lucio.guzzobot.data.remote.ApiToolCall
import com.lucio.guzzobot.data.remote.ApiToolFunction
import com.lucio.guzzobot.data.remote.StreamEvent
import com.lucio.guzzobot.data.remote.ToolCall
import com.lucio.guzzobot.data.model.WorkspaceConfig
import com.lucio.guzzobot.data.model.WorkspaceMode
import com.lucio.guzzobot.data.repo.ChatRepository
import com.lucio.guzzobot.data.workspace.ArtifactReader
import com.lucio.guzzobot.data.workspace.Workflow
import com.lucio.guzzobot.data.workspace.Workspace
import com.lucio.guzzobot.data.workspace.WorkspaceBundle
import com.lucio.guzzobot.data.workspace.WorkspaceEntry
import com.lucio.guzzobot.data.workspace.WorkspaceFactory
import com.lucio.guzzobot.data.workspace.WorkspaceTools
import com.lucio.guzzobot.data.council.CouncilConfig
import com.lucio.guzzobot.data.council.CouncilEngine
import com.lucio.guzzobot.data.council.CouncilProgress
import com.lucio.guzzobot.data.council.Seat
import com.lucio.guzzobot.data.council.Verifier
import com.lucio.guzzobot.data.local.ModelSpend
import com.lucio.guzzobot.data.local.UsageEntity
import com.lucio.guzzobot.data.usage.Charge
import com.lucio.guzzobot.data.usage.Price
import com.lucio.guzzobot.data.usage.PriceBook
import com.lucio.guzzobot.data.usage.UsageKind
import com.lucio.guzzobot.data.usage.UsageLedger
import com.lucio.guzzobot.data.usage.UsageTag
import com.lucio.guzzobot.service.WorkspaceService
import com.lucio.guzzobot.work.TaskScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

data class StreamingState(
    val conversationId: Long,
    val model: String,
    val content: String = "",
    val reasoning: String = "",
)

/** Lo stato della schermata Code: dove siamo e cosa stiamo guardando. */
data class CodeState(
    val label: String = "",
    val path: String = "",
    val entries: List<WorkspaceEntry> = emptyList(),
    val file: CodeFile? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val github: Boolean = false,
)

data class CodeFile(val path: String, val content: String)

/** Dove porta un artefatto quando lo si tocca. */
sealed interface ArtifactTarget {
    data class Web(val url: String) : ArtifactTarget
    data class Local(val uri: Uri, val mime: String) : ArtifactTarget
    data object Missing : ArtifactTarget
}

/** L'avanzamento dell'agente, mostrato sopra il composer. */
data class AgentProgress(
    val goal: String,
    val steps: Int,
    val maxSteps: Int,
    val minutes: Long,
    val note: String = "",
)

/** Una modifica che aspetta il sì dell'utente. */
data class ApprovalRequest(
    val title: String,
    val preview: String,
)

/** Quali modalità sono disponibili con la configurazione attuale. */
data class Abilities(
    val nativeVision: Boolean = false,
    val canDescribeImages: Boolean = false,
    val canTranscribe: Boolean = false,
    val canGenerateImages: Boolean = false,
    val canSpeakWithProvider: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val repository: ChatRepository,
    private val settingsStore: SettingsStore,
    private val secretStore: SecretStore,
    private val chatApi: ChatApi,
    private val attachments: AttachmentStore,
    private val recorder: AudioRecorder,
    val audioPlayer: AudioPlayer,
    private val deviceSpeaker: DeviceSpeaker,
    private val deviceListener: DeviceListener,
    private val context: Context,
    private val json: Json,
    private val agentEngine: AgentEngine,
    private val taskDao: TaskDao,
    private val projectDao: ProjectDao,
    private val modelRefresher: ModelRefresher,
    private val artifactDao: ArtifactDao,
    private val mcpClient: McpClient,
    private val mcpOAuth: McpOAuth,
    private val web: WebAccess = WebAccess(json),
    private val openRouterAuth: OpenRouterLogin = OpenRouterLogin(json),
    private val ledger: UsageLedger = UsageLedger(null, PriceBook(null, json)),
    private val councilEngine: CouncilEngine = CouncilEngine(chatApi, json),
    private val verifier: Verifier = Verifier(chatApi, json),
) : ViewModel() {

    val settings: StateFlow<AppSettings> =
        settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /**
     * Se mostrare il primo avvio: resta null finché le impostazioni non sono
     * state lette da disco, altrimenti a ogni lancio comparirebbe per un
     * istante anche a chi l'ha già fatto.
     */
    val onboardingNeeded: StateFlow<Boolean?> = settingsStore.settings
        .map { current ->
            // Chi aggiorna avendo già configurato una chiave non va portato a
            // configurarne un'altra: per lui il primo avvio è già passato.
            !current.onboardingDone &&
                current.providers.none { secretStore.apiKey(it.id).isNotBlank() }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val conversations: StateFlow<List<ConversationEntity>> =
        repository.conversations().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _conversationId = MutableStateFlow<Long?>(null)
    val conversationId: StateFlow<Long?> = _conversationId

    val messages: StateFlow<List<MessageEntity>> = _conversationId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.messages(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _streaming = MutableStateFlow<StreamingState?>(null)
    val streaming: StateFlow<StreamingState?> = _streaming

    private val _input = MutableStateFlow("")
    val input: StateFlow<String> = _input

    /** Allegati scelti e non ancora inviati. */
    private val _pending = MutableStateFlow<List<Attachment>>(emptyList())
    val pending: StateFlow<List<Attachment>> = _pending

    /** Descrizione del lavoro in corso fuori dallo streaming (trascrizione, vision, immagini). */
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording

    private val _agentProgress = MutableStateFlow<AgentProgress?>(null)
    val agentProgress: StateFlow<AgentProgress?> = _agentProgress

    /** L'interruttore "modalità agente" accanto al composer. */
    private val _agentMode = MutableStateFlow(false)
    val agentMode: StateFlow<Boolean> = _agentMode

    private val _approval = MutableStateFlow<ApprovalRequest?>(null)
    val approval: StateFlow<ApprovalRequest?> = _approval

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    /** Un indirizzo che la schermata deve aprire nel browser (autorizzazioni). */
    private val _openUrl = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val openUrl: SharedFlow<String> = _openUrl.asSharedFlow()

    val speaking: StateFlow<Boolean> = deviceSpeaker.speaking

    val ready: StateFlow<Boolean> = combine(settings, secretStore.changes) { current, _ ->
        current.activeProvider?.let { isReady(it) } ?: false
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val abilities: StateFlow<Abilities> = combine(settings, secretStore.changes) { current, _ ->
        Abilities(
            nativeVision = current.forceNativeVision || ModelCapabilities.seesImages(current.activeModel),
            canDescribeImages = usable(current, current.visionRef) ||
                VisionRouting.pick(current.providers, current.activeProviderId) { isReady(it) } != null,
            canTranscribe = usable(current, current.transcribeRef),
            canGenerateImages = usable(current, current.imageRef),
            canSpeakWithProvider = usable(current, current.speechRef),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Abilities())

    val artifacts: StateFlow<List<ArtifactEntity>> =
        artifactDao.observeArtifacts().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val projects: StateFlow<List<ProjectEntity>> =
        projectDao.observeProjects().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val tasks: StateFlow<List<ScheduledTaskEntity>> =
        taskDao.observeTasks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _code = MutableStateFlow(CodeState())
    val code: StateFlow<CodeState> = _code

    private var streamJob: Job? = null
    private var agentJob: Job? = null
    private var approvalGate: CompletableDeferred<Boolean>? = null

    /** "Consenti sempre" vale per la conversazione in corso, non per sempre. */
    private var sessionAutonomy = false

    // --- conversazioni -----------------------------------------------------

    fun newChat() {
        if (_streaming.value != null) stop()
        _conversationId.value = null
        _input.value = ""
        sessionAutonomy = false
        clearPending()
    }

    /**
      * Torna all'elenco senza toccare la bozza nel composer: serve al tasto
      * indietro, che non deve far perdere quello che si stava scrivendo.
      */
    fun closeConversation() {
        _conversationId.value = null
    }

    fun openConversation(id: Long) {
        if (_streaming.value != null && _streaming.value?.conversationId != id) stop()
        _conversationId.value = id
    }

    fun deleteConversation(id: Long) = viewModelScope.launch {
        if (_streaming.value?.conversationId == id) stop()
        repository.history(id).forEach { message ->
            message.attachments.forEach(attachments::delete)
        }
        repository.delete(id)
        if (_conversationId.value == id) _conversationId.value = null
    }

    fun togglePin(conversation: ConversationEntity) = viewModelScope.launch {
        repository.setPinned(conversation.id, !conversation.pinned)
    }

    fun assignProject(conversationId: Long, projectId: Long?) = viewModelScope.launch {
        repository.setProject(conversationId, projectId)
    }

    fun createProject(name: String, assign: Long? = null) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val id = projectDao.upsert(
            ProjectEntity(name = name.trim().take(60), createdAt = System.currentTimeMillis()),
        )
        assign?.let { repository.setProject(it, id) }
    }

    fun deleteProject(id: Long) = viewModelScope.launch {
        projectDao.detachConversations(id)
        projectDao.delete(id)
    }

    fun renameConversation(id: Long, title: String) = viewModelScope.launch {
        if (title.isNotBlank()) repository.rename(id, title)
    }

    fun deleteAllConversations() = viewModelScope.launch {
        stop()
        conversations.value.forEach { conversation ->
            repository.history(conversation.id).forEach { message ->
                message.attachments.forEach(attachments::delete)
            }
        }
        repository.deleteAll()
        _conversationId.value = null
    }

    // --- allegati ----------------------------------------------------------

    fun attach(uri: Uri, kind: AttachmentKind) = viewModelScope.launch {
        _busy.value = when (kind) {
            AttachmentKind.DOCUMENT -> "Leggo il documento…"
            AttachmentKind.AUDIO -> "Preparo l'audio…"
            AttachmentKind.VIDEO -> "Estraggo fotogrammi e audio dal video…"
            else -> "Preparo l'immagine…"
        }
        try {
            val attachment = attachments.importUri(uri, kind)
            if (kind == AttachmentKind.DOCUMENT &&
                !attachment.hasText &&
                attachment.pageImages.isEmpty()
            ) {
                attachments.delete(attachment)
                notice(
                    "Da \"${attachment.name}\" non riesco a estrarre testo. " +
                        "Formati supportati: PDF, DOCX, testo, CSV, codice.",
                )
                return@launch
            }
            _pending.update { it + attachment }
            val hasSpeech = kind == AttachmentKind.AUDIO ||
                (kind == AttachmentKind.VIDEO && attachment.audioPath != null)
            if (hasSpeech) transcribeAttachment(attachment)
        } catch (error: Throwable) {
            notice(error.message ?: "Non riesco ad allegare il file")
        } finally {
            _busy.value = null
        }
    }

    fun attachPhotoFile(file: File) = viewModelScope.launch {
        if (!file.exists() || file.length() == 0L) {
            file.delete()
            return@launch
        }
        val attachment = attachments.importFile(
            file = file,
            kind = AttachmentKind.IMAGE,
            name = file.name,
            mime = "image/jpeg",
        )
        _pending.update { it + attachment }
    }

    fun removeAttachment(attachment: Attachment) {
        _pending.update { list -> list.filterNot { it.id == attachment.id } }
        attachments.delete(attachment)
    }

    private fun clearPending() {
        _pending.value = emptyList()
    }

    fun cameraTarget(): Pair<File, Uri> = attachments.cameraTarget()

    // --- registrazione e trascrizione --------------------------------------

    fun startRecording() {
        runCatching { recorder.start(attachments.recordingTarget()) }
            .onSuccess { _recording.value = true }
            .onFailure { notice("Non riesco ad accedere al microfono") }
    }

    fun stopRecording() {
        if (!_recording.value) return
        val file = recorder.stop()
        _recording.value = false
        if (file == null) {
            notice("Registrazione troppo breve")
            return
        }
        viewModelScope.launch {
            val attachment = attachments.importFile(
                file = file,
                kind = AttachmentKind.AUDIO,
                name = "Nota vocale",
                mime = "audio/mp4",
            )
            _pending.update { it + attachment }
            transcribeAttachment(attachment)
        }
    }

    fun cancelRecording() {
        recorder.cancel()
        _recording.value = false
    }

    private suspend fun transcribeAttachment(attachment: Attachment) {
        val current = settings.value
        val ref = current.transcribeRef
        if (ref == null || !usable(current, ref)) {
            notice("Per trascrivere l'audio scegli un modello di trascrizione nelle impostazioni")
            return
        }
        val provider = current.providers.firstOrNull { it.id == ref.providerId } ?: return
        // Di un video si trascrive la traccia audio estratta, non il filmato.
        val source = File(attachment.audioPath ?: attachment.path)
        if (!source.exists()) return
        if (source.length() > MAX_TRANSCRIPTION_BYTES) {
            notice("L'audio è troppo lungo per la trascrizione: il limite è 24 MB")
            return
        }
        _busy.value = "Trascrivo l'audio con ${ref.model}…"
        try {
            val text = chatApi.transcribe(
                baseUrl = provider.baseUrl,
                apiKey = secretStore.apiKey(provider.id),
                model = ref.model,
                file = source,
                mime = if (attachment.audioPath != null) "audio/mp4" else attachment.mime,
            )
            if (text.isBlank()) {
                notice("La trascrizione è vuota")
                return
            }
            _pending.update { list ->
                list.map { item ->
                    if (item.id == attachment.id) {
                        item.copy(
                            text = text,
                            note = listOfNotNull(item.note, "trascritto con ${ref.model}")
                                .joinToString(" · "),
                        )
                    } else {
                        item
                    }
                }
            }
        } catch (error: Throwable) {
            notice(error.message ?: "Trascrizione non riuscita")
        } finally {
            _busy.value = null
        }
    }

    // --- invio -------------------------------------------------------------

    fun setInput(text: String) {
        _input.value = text
    }

    fun send() {
        val text = _input.value.trim()
        val files = _pending.value
        if ((text.isEmpty() && files.isEmpty()) || _streaming.value != null) return
        if (_agentMode.value && files.isEmpty()) {
            startAgent(text)
            return
        }
        if (_councilMode.value && _council.value == null) {
            if (files.isEmpty()) {
                startCouncil(text)
                return
            }
            notice("Il Consiglio lavora sul testo: con gli allegati rispondo come sempre")
        }
        val current = settings.value
        val provider = current.activeProvider
        if (provider == null) {
            notice("Nessun provider configurato")
            return
        }
        if (!isReady(provider)) {
            notice("Aggiungi la chiave API di ${provider.name} nelle impostazioni")
            return
        }
        viewModelScope.launch {
            if (overBudget()) return@launch
            val prepared = prepareAttachments(files, current) ?: return@launch
            _input.value = ""
            clearPending()
            val body = text.ifEmpty { defaultPrompt(prepared) }
            val id = _conversationId.value
                ?: repository.createConversation(provider.id, current.activeModel, titleFrom(body))
                    .also { _conversationId.value = it }
            val wasEmpty = repository.isEmpty(id)
            repository.addMessage(id, Roles.USER, body, attachments = prepared)
            if (wasEmpty) repository.rename(id, titleFrom(body))
            runStream(id, provider, current)
        }
    }

    /**
     * Fa in modo che ogni allegato arrivi al modello in una forma che può usare:
     * se il modello in chat non vede le immagini, le fa descrivere (o trascrivere,
     * per i PDF scansionati) dal modello vision configurato e tiene il testo.
     * Restituisce null se l'invio va annullato.
     */
    private suspend fun prepareAttachments(
        files: List<Attachment>,
        current: AppSettings,
    ): List<Attachment>? {
        if (files.isEmpty()) return files
        val native = current.forceNativeVision || ModelCapabilities.seesImages(current.activeModel)
        val needsReading = files.filter { file ->
            !file.hasVisionText && file.visualPaths.isNotEmpty()
        }
        if (native || needsReading.isEmpty()) return files

        // Il modello scelto a mano, oppure uno capace fra quelli configurati.
        val chosen = current.visionRef?.takeIf { usable(current, it) }
        val ref = chosen ?: VisionRouting.pick(
            providers = current.providers,
            preferProviderId = current.activeProviderId,
        ) { provider -> isReady(provider) }
        if (ref == null) {
            // Un video con l'audio già trascritto resta utile anche senza vision.
            if (needsReading.all { it.hasText }) return files
            notice(
                "${current.activeModel} non legge le immagini e non ne trovo uno che le " +
                    "veda fra i provider configurati: aggiungine uno nelle impostazioni.",
            )
            return null
        }
        if (chosen == null) {
            notice("${current.activeModel} non vede le immagini: le legge ${ref.model}")
        }
        val provider = current.providers.firstOrNull { it.id == ref.providerId } ?: return null
        val apiKey = secretStore.apiKey(provider.id)
        val updated = files.toMutableList()
        try {
            needsReading.forEach { file ->
                _busy.value = "Leggo ${file.name} con ${ref.model}…"
                val description = describe(provider, apiKey, ref.model, file)
                if (description.isNotBlank()) {
                    val index = updated.indexOfFirst { it.id == file.id }
                    if (index >= 0) {
                        updated[index] = updated[index].copy(
                            visionText = description,
                            note = listOfNotNull(updated[index].note, "letto da ${ref.model}")
                                .joinToString(" · "),
                        )
                    }
                }
            }
        } catch (error: Throwable) {
            notice(error.message ?: "Il modello vision non ha risposto")
            return null
        } finally {
            _busy.value = null
        }
        return updated
    }

    private suspend fun describe(
        provider: Provider,
        apiKey: String,
        model: String,
        attachment: Attachment,
    ): String {
        val images = attachment.visualPaths
        if (images.isEmpty()) return ""

        // Un video va letto in un colpo solo: i fotogrammi hanno senso in sequenza.
        if (attachment.isVideo) {
            val urls = images.mapNotNull { attachments.imageDataUrl(it) }
            if (urls.isEmpty()) return ""
            val note = attachment.note?.let { " ($it)" }.orEmpty()
            val prompt = "Questi sono ${urls.size} fotogrammi in ordine cronologico di un " +
                "video" + note + ". Descrivi cosa accade: soggetti, azioni, cambi di scena, " +
                "testo leggibile. Resta fattuale."
            return chatApi.complete(
                baseUrl = provider.baseUrl,
                apiKey = apiKey,
                model = model,
                messages = listOf(ApiMessage(Roles.USER, Content.parts(prompt, urls))),
            )
        }

        val isDocument = attachment.kind == AttachmentKind.DOCUMENT
        val instruction = if (isDocument) {
            "Trascrivi fedelmente tutto il testo di questa pagina, mantenendo la struttura. " +
                "Se ci sono tabelle, rendile in markdown."
        } else {
            "Descrivi questa immagine in modo dettagliato e fattuale: soggetti, testo " +
                "leggibile, numeri, contesto. Non aggiungere commenti tuoi."
        }
        val pieces = images.mapIndexedNotNull { index, path ->
            val dataUrl = attachments.imageDataUrl(path) ?: return@mapIndexedNotNull null
            val answer = chatApi.complete(
                baseUrl = provider.baseUrl,
                apiKey = apiKey,
                model = model,
                messages = listOf(
                    ApiMessage(Roles.USER, Content.parts(instruction, listOf(dataUrl))),
                ),
            )
            if (isDocument) "— pagina ${index + 1} —\n$answer" else answer
        }
        return pieces.joinToString("\n\n").trim()
    }

    private fun defaultPrompt(files: List<Attachment>): String = when {
        files.any { it.isVideo } -> "Cosa succede in questo video?"
        files.any { it.isAudio } -> "Ascolta e rispondi a questa nota vocale."
        files.any { it.kind == AttachmentKind.DOCUMENT } -> "Analizza questo documento."
        files.any { it.isImage } -> "Cosa vedi in questa immagine?"
        else -> "Analizza l'allegato."
    }

    fun stop() {
        streamJob?.cancel()
        streamJob = null
        verifyJob?.cancel()
        verifyJob = null
        agentJob?.cancel()
        agentJob = null
        approvalGate?.complete(false)
    }

    fun setAgentMode(value: Boolean) {
        _agentMode.value = value
        if (value) _councilMode.value = false
    }

    /**
     * Avvia una corsa dell'agente sull'obiettivo scritto nel composer: va avanti
     * da solo finché non conclude, si blocca o esaurisce il budget.
     */
    fun startAgent(goal: String) {
        if (goal.isBlank() || _agentProgress.value != null || _streaming.value != null) return
        val current = settings.value
        val provider = current.activeProvider
        if (provider == null || !isReady(provider)) {
            notice("Configura un provider con la sua chiave per usare l'agente")
            return
        }
        val tools = hub(current)
        if (!tools.hasTools) {
            notice("L'agente ha bisogno di un'area di lavoro o di un connettore")
            return
        }
        _input.value = ""
        agentJob = viewModelScope.launch {
            if (current.backgroundWork) {
                WorkspaceService.start(
                    context,
                    context.getString(com.lucio.guzzobot.R.string.service_working),
                )
            }
            val id = _conversationId.value
                ?: repository.createConversation(provider.id, current.activeModel, titleFrom(goal))
                    .also { _conversationId.value = it }
            val wasEmpty = repository.isEmpty(id)
            repository.addMessage(id, Roles.USER, goal)
            if (wasEmpty) repository.rename(id, titleFrom(goal))
            try {
                agentEngine.run(
                    conversationId = id,
                    goal = goal,
                    provider = provider,
                    apiKey = secretStore.apiKey(provider.id),
                    model = current.activeModel,
                    settings = current,
                    hub = tools,
                    limits = AgentLimits(
                        maxSteps = current.agentMaxSteps,
                        maxRounds = (current.agentMaxSteps * 2 / 3).coerceAtLeast(6),
                        maxMinutes = current.agentMaxMinutes,
                    ),
                    approve = { call ->
                        if (current.autonomousTools || sessionAutonomy) true else requestApproval(call)
                    },
                    onProgress = { run -> _agentProgress.value = snapshot(run) },
                    onChunk = { content, reasoning ->
                        _streaming.value = StreamingState(
                            conversationId = id,
                            model = current.activeModel,
                            content = content,
                            reasoning = reasoning,
                        )
                    },
                    onTool = { description -> _busy.value = "$description…" },
                )
            } finally {
                _streaming.value = null
                _busy.value = null
                _agentProgress.value = null
                agentJob = null
                WorkspaceService.stop(context)
            }
        }
    }

    private suspend fun saveArtifact(
        conversationId: Long?,
        draft: com.lucio.guzzobot.data.workspace.ArtifactDraft,
    ) {
        artifactDao.insert(
            ArtifactEntity(
                conversationId = conversationId,
                kind = draft.kind,
                name = draft.name,
                location = draft.location,
                detail = draft.detail,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    fun deleteArtifact(id: Long) = viewModelScope.launch { artifactDao.delete(id) }

    private fun snapshot(run: AgentRun) = AgentProgress(
        goal = run.goal,
        steps = run.steps,
        maxSteps = run.limits.maxSteps,
        minutes = run.elapsedMinutes,
    )

    fun regenerate() {
        val id = _conversationId.value ?: return
        if (_streaming.value != null) return
        val current = settings.value
        val provider = current.activeProvider ?: return
        if (!isReady(provider)) {
            notice("Aggiungi la chiave API di ${provider.name} nelle impostazioni")
            return
        }
        viewModelScope.launch {
            repository.deleteTrailingAssistant(id)
            runStream(id, provider, current)
        }
    }

    /** Riporta il messaggio nel composer e taglia la conversazione da quel punto. */
    fun editMessage(message: MessageEntity) {
        if (_streaming.value != null) stop()
        viewModelScope.launch {
            repository.deleteFrom(message.conversationId, message.id)
            _input.value = message.content
            _pending.value = message.attachments.filterNot {
                it.kind == AttachmentKind.GENERATED_IMAGE || it.kind == AttachmentKind.GENERATED_AUDIO
            }
        }
    }

    /**
     * Un turno: il modello risponde, oppure chiede degli strumenti. In quel caso
     * li eseguiamo — chiedendo conferma quando toccano i file — e gli
     * rimandiamo i risultati, finché non arriva una risposta vera.
     */
    private fun runStream(conversationId: Long, provider: Provider, current: AppSettings) {
        val model = current.activeModel
        val apiKey = secretStore.apiKey(provider.id)
        streamJob?.cancel()
        streamJob = viewModelScope.launch(UsageTag(conversationId, UsageKind.CHAT)) {
            if (current.backgroundWork) {
                WorkspaceService.start(context, context.getString(com.lucio.guzzobot.R.string.service_working))
            }
            var spent: Charge? = null
            var answered: Long? = null
            try {
                var round = 0
                while (round++ <= MAX_TOOL_ROUNDS) {
                    val history = buildHistory(conversationId, current)
                    _streaming.value = StreamingState(conversationId = conversationId, model = model)
                    val content = StringBuilder()
                    val reasoning = StringBuilder()
                    var requested: List<ToolCall> = emptyList()
                    try {
                        chatApi.streamChat(
                            baseUrl = provider.baseUrl,
                            apiKey = apiKey,
                            model = model,
                            messages = history,
                            temperature = current.temperature,
                            maxTokens = current.maxTokens,
                            tools = hub(current).definitions(agent = false),
                        ).collect { event ->
                            when (event) {
                                StreamEvent.ToolsDropped -> notice(
                                    "$model non sa usare gli strumenti: " +
                                        "rispondo senza",
                                )
                                is StreamEvent.Content -> {
                                    content.append(event.text)
                                    val snapshot = content.toString()
                                    _streaming.update { it?.copy(content = snapshot) }
                                    speakAsItArrives(event.text)
                                }
                                is StreamEvent.Reasoning -> {
                                    reasoning.append(event.text)
                                    val snapshot = reasoning.toString()
                                    _streaming.update { it?.copy(reasoning = snapshot) }
                                }
                                is StreamEvent.ToolRequests -> requested = event.calls
                                is StreamEvent.Usage -> spent = spent?.plus(event.charge) ?: event.charge
                            }
                        }
                    } catch (cancel: CancellationException) {
                        withContext(NonCancellable) {
                            persist(conversationId, content.toString(), reasoning.toString(), model, spent)
                        }
                        throw cancel
                    } catch (error: Throwable) {
                        persist(conversationId, content.toString(), reasoning.toString(), model, spent)
                        val creditOut = (error as? com.lucio.guzzobot.data.remote.ApiException)?.code == 402
                        repository.addMessage(
                            conversationId = conversationId,
                            role = Roles.ASSISTANT,
                            content = (error.message ?: "Errore sconosciuto") + if (creditOut) {
                                "\n\nSe sei a corto di crediti puoi continuare coi modelli gratuiti: " +
                                    "menu → Modelli gratuiti."
                            } else {
                                ""
                            },
                            model = model,
                            isError = true,
                        )
                        if (creditOut) _creditExhausted.tryEmit(Unit)
                        break
                    } finally {
                        _streaming.value = null
                    }

                    if (requested.isEmpty()) {
                        answered = persist(conversationId, content.toString(), reasoning.toString(), model, spent)
                        // L'ultimo pezzo di frase, quello senza punto finale.
                        speakAsItArrives("", flush = true)
                        break
                    }
                    if (round > MAX_TOOL_ROUNDS) {
                        repository.addMessage(
                            conversationId = conversationId,
                            role = Roles.ASSISTANT,
                            content = "Mi sono fermato dopo $MAX_TOOL_ROUNDS giri di strumenti.",
                            model = model,
                            isError = true,
                        )
                        break
                    }

                    repository.addMessage(
                        conversationId = conversationId,
                        role = Roles.ASSISTANT,
                        content = content.toString(),
                        reasoning = reasoning.toString(),
                        model = model,
                        toolCalls = encodeToolCalls(requested),
                    )
                    val tools = hub(current)
                    requested.forEach { call ->
                        val outcome = executeTool(call, current)
                        repository.addMessage(
                            conversationId = conversationId,
                            role = Roles.TOOL,
                            content = outcome.first,
                            isError = outcome.second,
                            toolCallId = call.id,
                            toolName = tools.describe(call),
                        )
                        if (!outcome.second) {
                            ArtifactReader.from(
                                toolName = call.name,
                                arguments = call.arguments,
                                result = outcome.first,
                                repoUrl = tools.github?.blobBaseUrl,
                            ).forEach { draft -> saveArtifact(conversationId, draft) }
                        }
                    }
                }
            } finally {
                _streaming.value = null
                _busy.value = null
                streamJob = null
                WorkspaceService.stop(context)
            }
            // «Non fidarti di me» in automatico, se l'utente l'ha chiesto.
            answered?.let { id ->
                if (current.autoVerify) repository.message(id)?.let { verify(it, automatic = true) }
            }
        }
    }

    /** Esegue uno strumento, passando dal permesso quando tocca i file. */
    private suspend fun executeTool(call: ToolCall, current: AppSettings): Pair<String, Boolean> {
        val tools = hub(current)
        if (!tools.hasTools) return "Nessuno strumento disponibile." to true
        if (tools.modifies(call) && !current.autonomousTools && !sessionAutonomy) {
            val allowed = requestApproval(call)
            if (!allowed) return "L'utente ha rifiutato l'operazione." to true
        }
        _busy.value = tools.describe(call) + "…"
        return try {
            tools.execute(call, null) to false
        } catch (error: Throwable) {
            (error.message ?: "Operazione non riuscita") to true
        } finally {
            _busy.value = null
        }
    }

    private suspend fun requestApproval(call: ToolCall): Boolean {
        val gate = CompletableDeferred<Boolean>()
        approvalGate = gate
        val tools = hub(settings.value)
        _approval.value = ApprovalRequest(
            title = tools.describe(call),
            preview = tools.preview(call),
        )
        return try {
            gate.await()
        } finally {
            _approval.value = null
            approvalGate = null
        }
    }

    fun resolveApproval(allow: Boolean, alwaysInThisChat: Boolean = false) {
        if (allow && alwaysInThisChat) sessionAutonomy = true
        approvalGate?.complete(allow)
    }

    private fun bundle(current: AppSettings): WorkspaceBundle? =
        WorkspaceFactory.create(context, current, secretStore, json)

    /** Area di lavoro e connettori insieme: è quello che il modello può chiamare. */
    private fun hub(current: AppSettings) = ToolHub(
        bundle = bundle(current),
        servers = current.mcpServers,
        mcpClient = mcpClient,
        secrets = secretStore,
        json = json,
        images = imageMaker(current),
        skills = current.skills,
        web = webRunner(current),
        skillLoader = SkillTools.Loader { id ->
            val skill = SkillCatalog.find(current.skills, id) ?: return@Loader null
            // Resta applicata alla conversazione, così vale anche dopo: il
            // modello non deve ricaricarla a ogni messaggio.
            _conversationId.value?.let { repository.setSkill(it, skill.id) }
            "Competenza «${skill.name}» attiva. Segui queste istruzioni:\n\n" +
                skill.instructions
        },
    )

    /** Il web, se l'utente non l'ha spento: con la chiave di ricerca che ha messo. */
    private fun webRunner(current: AppSettings): WebRunner? =
        if (!current.webAccess) null else web.runner(
            key = secretStore::apiKey,
            language = current.voiceLanguage.substringBefore('-').ifBlank { Locale.getDefault().language },
        )

    fun setWebAccess(value: Boolean) = viewModelScope.launch { settingsStore.setWebAccess(value) }

    fun webKey(secret: String): String = secretStore.apiKey(secret)

    fun setWebKey(secret: String, value: String) = secretStore.setApiKey(secret, value.trim())

    /** Prova il motore con una ricerca vera: dice subito se la chiave funziona. */
    suspend fun testWebSearch(): String {
        val runner = web.runner(
            key = secretStore::apiKey,
            language = settings.value.voiceLanguage.substringBefore('-').ifBlank { Locale.getDefault().language },
        )
        return runner.execute(
            ToolCall(id = "test", name = WebTools.SEARCH, arguments = "{\"query\":\"notizie di oggi\",\"news\":true}"),
        )
    }

    /** Lo strumento con cui il modello crea un'immagine da sé. */
    private fun imageMaker(current: AppSettings): ImageTools.Maker? = ImageMaker.create(
        settings = current,
        conversationId = _conversationId.value,
        chatApi = chatApi,
        secrets = secretStore,
        attachments = attachments,
        repository = repository,
        artifacts = artifactDao,
    )

    // --- connettori MCP ----------------------------------------------------

    fun saveConnector(server: McpServer) = viewModelScope.launch {
        val current = settings.value.mcpServers
        val updated = if (current.any { it.id == server.id }) {
            current.map { if (it.id == server.id) server else it }
        } else {
            current + server
        }
        settingsStore.saveMcpServers(updated)
    }

    fun deleteConnector(id: String) = viewModelScope.launch {
        settingsStore.saveMcpServers(settings.value.mcpServers.filterNot { it.id == id })
        secretStore.setApiKey(McpServer.secretKey(id), "")
    }

    fun setConnectorToken(id: String, token: String) =
        secretStore.setApiKey(McpServer.secretKey(id), token)

    fun connectorToken(id: String): String = secretStore.apiKey(McpServer.secretKey(id))

    /** Interroga il connettore e salva l'elenco dei suoi strumenti. */
    // Il tipo è esplicito perché la funzione richiama se stessa dopo un
    // rinnovo del token, e l'inferenza non saprebbe da dove cominciare.
    fun testConnector(server: McpServer): kotlinx.coroutines.Job = viewModelScope.launch {
        _busy.value = "Provo ${server.name}…"
        val token = secretStore.apiKey(McpServer.secretKey(server.id))
        val result = runCatching { mcpClient.listTools(server, token) }
        _busy.value = null
        result.onSuccess { tools ->
            saveConnector(
                server.copy(
                    tools = tools,
                    lastCheckedAt = System.currentTimeMillis(),
                    lastError = null,
                ),
            )
            notice(
                if (tools.isEmpty()) {
                    "${server.name} risponde ma non espone strumenti"
                } else {
                    "${server.name}: ${tools.size} strumenti disponibili"
                },
            )
        }.onFailure { error ->
            // Un 401 su un connettore OAuth di solito vuol dire solo che il
            // token è scaduto: si rinnova e si riprova, senza disturbare.
            if (error is McpUnauthorized && server.usesOAuth && renew(server)) {
                testConnector(server)
                return@launch
            }
            saveConnector(
                server.copy(
                    lastCheckedAt = System.currentTimeMillis(),
                    lastError = authError(error, server),
                ),
            )
            notice(authError(error, server))
        }
    }

    // --- autorizzazione dei connettori -------------------------------------

    /** Il connettore in attesa di tornare dal browser. */
    private var pendingAuth: PendingAuth? = null

    private data class PendingAuth(
        val serverId: String,
        val verifier: String,
        val state: String,
        val discovery: McpOAuth.Discovery,
        val clientId: String,
    )

    private fun authError(error: Throwable, server: McpServer): String = when {
        error is McpUnauthorized && server.usesOAuth ->
            "L'autorizzazione è scaduta: tocca «Autorizza» per rifarla"
        error is McpUnauthorized -> "Il connettore chiede di autorizzarsi"
        else -> error.message ?: "Non risponde"
    }

    /**
     * Comincia il giro di autorizzazione: scopre chi autorizza, ottiene
     * un'identità e manda l'utente nel browser. Il resto succede al ritorno.
     */
    fun authorizeConnector(server: McpServer) = viewModelScope.launch {
        _busy.value = "Preparo l'autorizzazione di ${server.name}…"
        val outcome = runCatching {
            // Si bussa senza token apposta: è il 401 a dire dove guardare.
            val challenge = runCatching { mcpClient.listTools(server, "") }
                .exceptionOrNull()
                .let { it as? McpUnauthorized }
                ?.wwwAuthenticate
            val discovery = mcpOAuth.discover(server.url, challenge)
            val clientId = server.oauth?.clientId
                ?: mcpOAuth.register(discovery.authServer, McpOAuth.REDIRECT_URI)
                    .let { (id, secret) ->
                        secret?.let {
                            secretStore.setApiKey(McpServer.clientSecretKey(server.id), it)
                        }
                        id
                    }
            val verifier = Pkce.verifier()
            val state = Pkce.state()
            pendingAuth = PendingAuth(server.id, verifier, state, discovery, clientId)
            OAuthDiscovery.authorizeUrl(
                server = discovery.authServer,
                clientId = clientId,
                redirectUri = McpOAuth.REDIRECT_URI,
                state = state,
                codeChallenge = Pkce.challenge(verifier),
                resource = discovery.resource,
                scopes = discovery.scopes,
            )
        }
        _busy.value = null
        outcome.onSuccess { url -> _openUrl.emit(url) }
            .onFailure { error -> notice(error.message ?: "Autorizzazione non riuscita") }
    }

    /** Il browser è tornato: si verifica lo stato e si scambia il codice. */
    fun completeAuthorization(uri: String) = viewModelScope.launch {
        val pending = pendingAuth ?: return@launch
        val callback = OAuthDiscovery.parseCallback(uri)
        val code = callback.codeFor(pending.state)
        if (code == null) {
            pendingAuth = null
            notice(callback.message ?: "Autorizzazione annullata")
            return@launch
        }
        val server = settings.value.mcpServers.firstOrNull { it.id == pending.serverId }
            ?: return@launch
        _busy.value = "Completo l'autorizzazione di ${server.name}…"
        val outcome = runCatching {
            mcpOAuth.exchange(
                authServer = pending.discovery.authServer,
                clientId = pending.clientId,
                clientSecret = secretStore.apiKey(McpServer.clientSecretKey(server.id))
                    .takeIf { it.isNotBlank() },
                code = code,
                verifier = pending.verifier,
                redirectUri = McpOAuth.REDIRECT_URI,
                resource = pending.discovery.resource,
            )
        }
        pendingAuth = null
        _busy.value = null
        outcome.onSuccess { tokens ->
            store(server, pending.discovery, pending.clientId, tokens)
            testConnector(
                server.copy(
                    oauth = config(pending.discovery, pending.clientId, tokens),
                    lastError = null,
                ),
            )
        }.onFailure { error ->
            notice(error.message ?: "Scambio del codice non riuscito")
        }
    }

    /** Rinnova il token in silenzio. Vero se ci è riuscito. */
    private suspend fun renew(server: McpServer): Boolean {
        val config = server.oauth ?: return false
        val refresh = secretStore.apiKey(McpServer.refreshKey(server.id)).takeIf { it.isNotBlank() }
            ?: return false
        return runCatching {
            val tokens = mcpOAuth.refresh(
                authServer = config.authServer(),
                clientId = config.clientId,
                clientSecret = secretStore.apiKey(McpServer.clientSecretKey(server.id))
                    .takeIf { it.isNotBlank() },
                refreshToken = refresh,
                resource = config.resource,
            )
            secretStore.setApiKey(McpServer.secretKey(server.id), tokens.accessToken)
            // I token di rinnovo vengono ruotati: si tiene il nuovo.
            tokens.refreshToken?.let {
                secretStore.setApiKey(McpServer.refreshKey(server.id), it)
            }
            settingsStore.saveMcpServers(
                settings.value.mcpServers.map { saved ->
                    if (saved.id == server.id) {
                        saved.copy(oauth = config.copy(expiresAt = expiry(tokens)))
                    } else {
                        saved
                    }
                },
            )
            true
        }.getOrDefault(false)
    }

    private suspend fun store(
        server: McpServer,
        discovery: McpOAuth.Discovery,
        clientId: String,
        tokens: OAuthDiscovery.Tokens,
    ) {
        secretStore.setApiKey(McpServer.secretKey(server.id), tokens.accessToken)
        tokens.refreshToken?.let { secretStore.setApiKey(McpServer.refreshKey(server.id), it) }
        saveConnector(server.copy(oauth = config(discovery, clientId, tokens))).join()
    }

    private fun config(
        discovery: McpOAuth.Discovery,
        clientId: String,
        tokens: OAuthDiscovery.Tokens,
    ) = OAuthConfig(
        authorizationEndpoint = discovery.authServer.authorizationEndpoint,
        tokenEndpoint = discovery.authServer.tokenEndpoint,
        registrationEndpoint = discovery.authServer.registrationEndpoint,
        clientId = clientId,
        resource = discovery.resource,
        scopes = discovery.scopes,
        expiresAt = expiry(tokens),
    )

    private fun expiry(tokens: OAuthDiscovery.Tokens): Long =
        tokens.expiresInSeconds?.let { System.currentTimeMillis() + it * 1000L } ?: 0L

    private fun workspace(current: AppSettings): Workspace? = bundle(current)?.workspace

    private fun encodeToolCalls(calls: List<ToolCall>): String = json.encodeToString(
        ListSerializer(ApiToolCall.serializer()),
        calls.map { call ->
            ApiToolCall(
                id = call.id,
                function = ApiToolFunction(name = call.name, arguments = call.arguments),
                // Senza questo, al giro dopo Gemini 3 rifiuta tutta la
                // conversazione: la firma va restituita identica.
                extraContent = call.extra,
            )
        },
    )

    private fun decodeToolCalls(raw: String): List<ApiToolCall> = runCatching {
        json.decodeFromString(ListSerializer(ApiToolCall.serializer()), raw)
    }.getOrDefault(emptyList())

    private suspend fun persist(
        conversationId: Long,
        content: String,
        reasoning: String,
        model: String,
        charge: Charge? = null,
    ): Long? {
        if (content.isBlank() && reasoning.isBlank()) return null
        return repository.addMessage(
            conversationId = conversationId,
            role = Roles.ASSISTANT,
            content = content,
            reasoning = reasoning,
            model = model,
            costUsd = charge?.costUsd,
            tokens = charge?.tokens ?: 0,
        )
    }

    /**
     * Traduce la conversazione salvata nel formato dell'API. Le immagini vanno
     * come parti `image_url` solo se il modello le vede; per non far esplodere la
     * richiesta ne teniamo al massimo [MAX_IMAGES], le più recenti.
     */
    private suspend fun buildHistory(conversationId: Long, current: AppSettings): List<ApiMessage> {
        val native = current.forceNativeVision || ModelCapabilities.seesImages(current.activeModel)
        val stored = repository.history(conversationId)
            .filterNot { it.isError && it.role != Roles.TOOL }
            .filter {
                it.content.isNotBlank() || it.attachments.isNotEmpty() || it.toolCalls != null
            }
            .takeLast(current.historyLimit.coerceAtLeast(2))

        var imageBudget = if (native) MAX_IMAGES else 0
        val reversed = stored.reversed().map { message ->
            val paths = if (message.role == Roles.USER) imagePaths(message) else emptyList()
            val used = paths.take(imageBudget)
            imageBudget -= used.size
            message to used
        }.reversed()

        val api = reversed.map { (message, paths) ->
            val blocks = mutableListOf<String>()
            if (message.content.isNotBlank()) blocks += message.content
            message.attachments.forEach { attachment ->
                val sentNatively = attachment.visualPaths.any { it in paths }
                if (attachment.hasText) {
                    blocks += "[${label(attachment)}: ${attachment.name}]\n${attachment.text}"
                }
                if (attachment.hasVisionText) {
                    blocks += "[${visionLabel(attachment)}: ${attachment.name}]\n" +
                        attachment.visionText
                }
                when {
                    attachment.kind == AttachmentKind.GENERATED_IMAGE ->
                        blocks += "[immagine generata: ${attachment.name}]"

                    attachment.isAudio && !attachment.hasText ->
                        blocks += "[audio allegato: ${attachment.name}, non trascritto]"

                    !sentNatively && !attachment.hasVisionText &&
                        attachment.visualPaths.isNotEmpty() ->
                        blocks += "[allegato visivo: ${attachment.name}, non descritto]"
                }
            }
            val text = blocks.joinToString("\n\n").ifBlank { "(allegato)" }
            val urls = paths.mapNotNull { attachments.imageDataUrl(it) }
            when {
                message.role == Roles.TOOL -> ApiMessage(
                    role = Roles.TOOL,
                    content = Content.text(message.content),
                    toolCallId = message.toolCallId,
                )

                message.toolCalls != null -> ApiMessage(
                    role = Roles.ASSISTANT,
                    content = message.content.takeIf { it.isNotBlank() }?.let(Content::text),
                    toolCalls = decodeToolCalls(message.toolCalls),
                )

                else -> ApiMessage(
                    role = message.role,
                    content = if (urls.isEmpty()) Content.text(text) else Content.parts(text, urls),
                )
            }
        }
        // Un messaggio "tool" senza la richiesta che lo ha generato fa fallire la
        // chiamata: se il taglio della cronologia l'ha lasciato orfano, via.
        val trimmed = api.dropWhile { it.role == Roles.TOOL }

        // La competenza applicata a questa conversazione, se c'è: si aggiunge
        // al prompt dell'utente invece di sostituirlo.
        val skill = SkillCatalog.find(
            current.skills,
            conversations.value.firstOrNull { it.id == conversationId }?.skillId,
        )
        val system = buildString {
            // Chi è, prima di come deve comportarsi: senza, alla domanda
            // «come ti chiami» il modello risponde con quello che ha letto.
            append(
                Identity.preamble(
                    model = current.activeModel,
                    providerName = current.activeProvider?.name.orEmpty(),
                ),
            )
            append("\n\n")
            append(Today.line())
            append("\n\n")
            append(SkillComposer.compose(current.systemPrompt, skill))
            // L'elenco delle competenze non va più nel prompt: quando gli
            // strumenti sono attivi il modello se le carica da sé, e ripeterlo
            // a ogni messaggio costerebbe senza servire. Resta per chi gli
            // strumenti non ce li ha.
            if (skill == null && !hub(current).hasTools) {
                SkillComposer.catalogue(current.skills)?.let { catalogue ->
                    if (isNotEmpty()) append("\n\n")
                    append(catalogue)
                }
            }
            webRunner(current)?.let { runner ->
                append("\n\n")
                append(WebTools.systemPrompt(runner.engineLabel, runner.fullWeb))
            }
            workspace(current)?.let { workspace ->
                if (isNotEmpty()) append("\n\n")
                append(
                    WorkspaceTools.systemPrompt(
                        label = workspace.label,
                        autonomous = current.autonomousTools || sessionAutonomy,
                    ),
                )
            }
        }
        return if (system.isEmpty()) {
            trimmed
        } else {
            listOf(ApiMessage(Roles.SYSTEM, Content.text(system))) + trimmed
        }
    }

    /** Un allegato diventa l'immagine di partenza, in base64. */
    private fun pictureOf(attachment: Attachment): GoogleImages.Picture? {
        val file = java.io.File(attachment.path)
        if (!file.exists()) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        return GoogleImages.Picture(
            base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP),
            mimeType = attachment.mime.takeIf { it.startsWith("image/") } ?: "image/jpeg",
        )
    }

    private fun imagePaths(message: MessageEntity): List<String> =
        message.attachments
            .filterNot { it.hasVisionText }
            .flatMap { it.visualPaths }

    private fun label(attachment: Attachment): String = when (attachment.kind) {
        AttachmentKind.DOCUMENT -> "documento"
        AttachmentKind.AUDIO -> "trascrizione audio"
        AttachmentKind.VIDEO -> "trascrizione dell'audio del video"
        AttachmentKind.IMAGE -> "immagine"
        AttachmentKind.GENERATED_IMAGE -> "immagine generata"
        AttachmentKind.GENERATED_AUDIO -> "audio generato"
    }

    private fun visionLabel(attachment: Attachment): String = when (attachment.kind) {
        AttachmentKind.VIDEO -> "descrizione del video"
        AttachmentKind.DOCUMENT -> "testo letto dalle pagine"
        else -> "descrizione immagine"
    }

    // --- generazione -------------------------------------------------------

    /**
     * Crea un'immagine dal testo nel composer — o, se è allegata una foto, la
     * modifica secondo quel testo. È lo stesso gesto: cambia solo se c'è
     * qualcosa da cui partire.
     */
    fun generateImage() {
        val prompt = _input.value.trim()
        val sources = _pending.value.filter { it.isImage }
        if (prompt.isEmpty()) {
            notice(
                if (sources.isEmpty()) {
                    "Scrivi che immagine vuoi, poi premi di nuovo"
                } else {
                    "Scrivi come vuoi modificarla, poi premi di nuovo"
                },
            )
            return
        }
        val current = settings.value
        val ref = current.imageRef
        if (ref == null || !usable(current, ref)) {
            notice("Scegli un modello per le immagini nelle impostazioni")
            return
        }
        val provider = current.providers.firstOrNull { it.id == ref.providerId } ?: return
        viewModelScope.launch {
            _busy.value = "Genero l'immagine con ${ref.model}…"
            try {
                val id = _conversationId.value
                    ?: repository.createConversation(
                        current.activeProviderId,
                        current.activeModel,
                        titleFrom(prompt),
                    ).also { _conversationId.value = it }
                // Modificare un'immagine non ha ripieghi: solo l'API nativa
                // di Google lo sa fare, e Pollinations non c'entra.
                val produced = if (sources.isEmpty()) {
                    ImageMaker.produce(current, chatApi, secretStore, prompt)
                } else {
                    if (provider.imageApi == ImageApi.POLLINATIONS) {
                        throw IllegalStateException(
                            "Pollinations crea immagini ma non le modifica: " +
                                "per modificarle serve un modello Gemini",
                        )
                    }
                    ImageMaker.Produced(
                        bytes = chatApi.editImage(
                            baseUrl = provider.baseUrl,
                            apiKey = secretStore.apiKey(provider.id),
                            model = ref.model,
                            prompt = prompt,
                            images = sources.mapNotNull(::pictureOf),
                        ),
                        model = ref.model,
                        fallback = false,
                    )
                }
                if (produced.fallback) {
                    notice("${ref.model} non era disponibile: ho usato ${produced.model}")
                }
                val bytes = produced.bytes
                _input.value = ""
                _pending.value = emptyList()
                repository.addMessage(id, Roles.USER, prompt, attachments = sources)
                val saved = bytes.map { attachments.saveGeneratedImage(it, prompt) }
                saved.forEach { image ->
                    saveArtifact(
                        conversationId = id,
                        draft = com.lucio.guzzobot.data.workspace.ArtifactDraft(
                            kind = ArtifactReader.IMAGE,
                            name = prompt.take(60),
                            location = image.path,
                            detail = produced.model,
                        ),
                    )
                }
                repository.addMessage(
                    conversationId = id,
                    role = Roles.ASSISTANT,
                    content = "",
                    model = produced.model,
                    attachments = saved,
                )
            } catch (error: Throwable) {
                notice(error.message ?: "Generazione non riuscita")
            } finally {
                _busy.value = null
            }
        }
    }

    // --- conversazione parlata ---------------------------------------------

    /** Quello che è arrivato ma non è ancora una frase finita. */
    private val speechBuffer = StringBuilder()

    /** Vero mentre si sta parlando a voce, non scrivendo. */
    private val _voiceMode = MutableStateFlow(false)
    val voiceMode: StateFlow<Boolean> = _voiceMode

    /** A che punto è la conversazione: lo mostra la schermata dedicata. */
    private val _stage = MutableStateFlow(VoiceStage.OFF)
    val stage: StateFlow<VoiceStage> = _stage

    val listening: StateFlow<Boolean> = deviceListener.listening
    val heardSoFar: StateFlow<String> = deviceListener.partial

    /**
     * Legge la risposta mentre arriva, una frase alla volta.
     *
     * Aspettare la fine renderebbe la conversazione a scatti: si parla solo
     * quando una frase è davvero conclusa, perché una troncata a metà suona
     * sbagliata.
     */
    private fun speakAsItArrives(chunk: String, flush: Boolean = false) {
        val current = settings.value
        if (!current.autoSpeak && !_voiceMode.value) return
        if (!deviceSpeaker.isAvailable) return
        speechBuffer.append(chunk)
        val (ready, rest) = SpeechText.take(SpeechText.clean(speechBuffer.toString()), flush)
        if (ready.isEmpty()) return
        speechBuffer.setLength(0)
        speechBuffer.append(rest)
        ready.forEach { sentence ->
            deviceSpeaker.speak(
                text = sentence,
                language = current.voiceLanguage,
                voice = current.deviceVoice,
                rate = current.voiceRate,
                pitch = current.voicePitch,
                queue = true,
            )
        }
    }

    /**
     * Entra o esce dalla conversazione parlata.
     *
     * Dentro, il giro è: ascolta, manda, legge la risposta, torna ad
     * ascoltare. Si esce toccando, e si esce anche da soli se il
     * riconoscimento non capisce due volte di fila — meglio fermarsi che
     * restare in ascolto di nessuno.
     */
    fun toggleVoiceMode() {
        if (_voiceMode.value) {
            _voiceMode.value = false
            _stage.value = VoiceStage.OFF
            deviceListener.stop()
            deviceSpeaker.stop()
            speechBuffer.setLength(0)
            return
        }
        if (!deviceListener.isAvailable) {
            notice("Questo telefono non ha il riconoscimento vocale")
            return
        }
        if (!deviceSpeaker.isAvailable) {
            notice("Il motore di sintesi vocale non è pronto")
            return
        }
        _voiceMode.value = true
        listen()
    }

    /**
     * Si mette in ascolto.
     *
     * Con [overSpeech] il microfono resta aperto *mentre* la voce legge: è
     * così che si può interrompere parlandoci sopra, senza aspettare la fine.
     */
    fun listen(overSpeech: Boolean = false) {
        if (!_voiceMode.value) return
        listeningOverSpeech = overSpeech
        if (!overSpeech) {
            deviceSpeaker.stop()
            _stage.value = VoiceStage.LISTENING
        }
        deviceListener.start(settings.value.voiceLanguage)
    }

    /**
     * Quello che la voce stava leggendo quando è stata interrotta: serve a
     * togliere l'eco dalla frase dell'utente che arriva subito dopo.
     */
    private var cutFrom = ""

    /** Se l'ascolto in corso è cominciato mentre la voce leggeva: solo allora può contenere eco. */
    private var listeningOverSpeech = false

    /** L'utente ha parlato sopra la voce: si tace e si ascolta lui. */
    private fun bargeIn() {
        cutFrom = deviceSpeaker.saying.value
        deviceSpeaker.stop()
        speechBuffer.setLength(0)
        _stage.value = VoiceStage.LISTENING
    }

    private fun observeVoice() {
        viewModelScope.launch {
            deviceListener.heard.collect { heard ->
                if (!_voiceMode.value) return@collect
                // Quello che il microfono sente mentre la voce legge può
                // essere la voce stessa: in quel caso non è un turno.
                if (deviceSpeaker.speaking.value &&
                    !EchoGuard.shouldInterrupt(heard, deviceSpeaker.saying.value)
                ) {
                    listen(overSpeech = true)
                    return@collect
                }
                // L'eco va tolta solo se il microfono era aperto mentre la voce
                // leggeva; dopo, una domanda che ripete una parola della
                // risposta («Parigi quanti abitanti ha?») va lasciata intera.
                val said = when {
                    deviceSpeaker.speaking.value -> deviceSpeaker.saying.value
                    listeningOverSpeech -> cutFrom.ifEmpty { deviceSpeaker.lastSaid }
                    else -> ""
                }
                cutFrom = ""
                val text = EchoGuard.withoutEcho(heard, said)
                if (text.isBlank()) {
                    // Era tutta eco: niente da mandare, si torna ad ascoltare.
                    listen()
                    return@collect
                }
                deviceSpeaker.stop()
                speechBuffer.setLength(0)
                _stage.value = VoiceStage.THINKING
                setInput(text)
                send()
            }
        }
        viewModelScope.launch {
            // Mentre la voce legge si decide sul parziale, perché aspettare la
            // frase intera vorrebbe dire parlarsi addosso. Ma solo sulle
            // parole: il semplice inizio di una voce non vuol dire niente, la
            // prima che il microfono sente è quella dell'altoparlante — ed è
            // così che, prima, la voce si zittiva da sola dopo un istante.
            //
            // drop(1): è uno StateFlow, consegnerebbe subito il valore attuale
            // mentre il ViewModel si sta ancora costruendo.
            deviceListener.partial.drop(1).collect { partial ->
                if (!_voiceMode.value || !settings.value.bargeIn) return@collect
                if (!deviceSpeaker.speaking.value) return@collect
                if (EchoGuard.shouldCutIn(partial, deviceSpeaker.saying.value)) bargeIn()
            }
        }
        viewModelScope.launch {
            deviceListener.failed.collect { reason ->
                if (!_voiceMode.value) return@collect
                // Un silenzio mentre la voce legge non è un problema: si
                // riapre il microfono e si continua ad ascoltare.
                if (deviceSpeaker.speaking.value) {
                    listen(overSpeech = true)
                    return@collect
                }
                // L'ascolto era cominciato sopra la voce, che nel frattempo ha
                // finito: ha sentito eco o niente, non l'utente che non si fa
                // capire. Tocca a lui adesso, quindi si riascolta e basta.
                if (listeningOverSpeech) {
                    listen()
                    return@collect
                }
                notice(reason)
                _voiceMode.value = false
                _stage.value = VoiceStage.OFF
            }
        }
        viewModelScope.launch {
            // Finito di parlare, tocca di nuovo all'utente.
            deviceSpeaker.finished.collect {
                if (_voiceMode.value && _streaming.value == null) listen()
            }
        }
        viewModelScope.launch {
            // Appena comincia a leggere, il microfono si riapre: è questo che
            // rende possibile interromperla.
            //
            // drop(1) salta il valore iniziale: di questo flusso interessa il
            // passaggio a «sta parlando», non lo stato in cui si trova alla
            // partenza — che per di più verrebbe consegnato subito, mentre il
            // ViewModel si sta ancora costruendo.
            deviceSpeaker.speaking.drop(1).collect { speaking ->
                if (!_voiceMode.value) return@collect
                if (speaking) {
                    _stage.value = VoiceStage.SPEAKING
                    if (settings.value.bargeIn && !deviceListener.listening.value) {
                        listen(overSpeech = true)
                    }
                }
            }
        }
    }

    fun setBargeIn(value: Boolean) = viewModelScope.launch { settingsStore.setBargeIn(value) }

    /** Zittisce la voce con un tocco, senza uscire dalla conversazione. */
    fun hush() {
        deviceSpeaker.stop()
        speechBuffer.setLength(0)
        if (_voiceMode.value) listen()
    }

    fun setAutoSpeak(value: Boolean) = viewModelScope.launch {
        settingsStore.setAutoSpeak(value)
        if (!value) deviceSpeaker.stop()
    }

    fun setVoiceLanguage(value: String) = viewModelScope.launch {
        settingsStore.setVoiceLanguage(value)
    }

    fun setDeviceVoice(value: String) = viewModelScope.launch { settingsStore.setDeviceVoice(value) }

    fun setVoiceShape(rate: Float, pitch: Float) = viewModelScope.launch {
        settingsStore.setVoiceShape(rate, pitch)
    }

    /** Quando il motore di sintesi è pronto: prima, l'elenco voci è vuoto. */
    val speakerReady: StateFlow<Boolean> = deviceSpeaker.readyState

    /** Le voci installate sul telefono per la lingua scelta. */
    fun deviceVoices(): List<VoiceOption> = deviceSpeaker.voices(settings.value.voiceLanguage)

    /** Fa sentire una voce prima di sceglierla. */
    fun tryVoice(voiceId: String) {
        val current = settings.value
        deviceSpeaker.speak(
            text = "Ciao, sono GUZZOBOT. Posso leggere le risposte con questa voce.",
            language = current.voiceLanguage,
            voice = voiceId,
            rate = current.voiceRate,
            pitch = current.voicePitch,
        )
    }

    fun deviceLanguages(): List<String> = deviceSpeaker.languages()

    /** Il motore di sintesi in uso, e se è quello con le voci neurali. */
    fun speechEngine(): String? = deviceSpeaker.engineName()

    fun hasGoogleVoices(): Boolean = deviceSpeaker.usesGoogleEngine()

    /**
     * Porta l'utente dove si scaricano voci migliori, provando le strade in
     * ordine. Se il telefono non ne conosce nessuna, lo dice.
     */
    fun openVoiceSetup(steps: List<VoiceSetup.Step>) {
        if (!VoiceSetup.launch(context, steps)) {
            notice("Questo telefono non apre le impostazioni di sintesi vocale")
        }
    }

    /** Una frase di prova, per sentire com'è prima di tenersela. */
    fun previewVoice() {
        val current = settings.value
        deviceSpeaker.speak(
            text = "Ciao, sono GUZZOBOT. Posso leggere le risposte con questa voce.",
            language = current.voiceLanguage,
            voice = current.deviceVoice,
            rate = current.voiceRate,
            pitch = current.voicePitch,
        )
    }

    /** Legge una risposta ad alta voce: col modello di voce se c'è, altrimenti col telefono. */
    fun speak(message: MessageEntity) {
        if (message.content.isBlank()) return
        val current = settings.value
        val ref = current.speechRef
        val provider = ref?.let { reference ->
            current.providers.firstOrNull { it.id == reference.providerId }
        }
        if (ref == null || provider == null || !usable(current, ref)) {
            if (!deviceSpeaker.isAvailable) {
                notice("Nessuna voce disponibile sul telefono: configura un modello di voce")
                return
            }
            deviceSpeaker.speak(message.content)
            return
        }
        viewModelScope.launch {
            _busy.value = "Genero l'audio con ${ref.model}…"
            try {
                val bytes = chatApi.speech(
                    baseUrl = provider.baseUrl,
                    apiKey = secretStore.apiKey(provider.id),
                    model = ref.model,
                    voice = current.speechVoice,
                    text = message.content,
                )
                val saved = attachments.saveGeneratedAudio(bytes, "Lettura della risposta")
                saveArtifact(
                    conversationId = _conversationId.value,
                    draft = com.lucio.guzzobot.data.workspace.ArtifactDraft(
                        kind = ArtifactReader.AUDIO,
                        name = "Lettura della risposta",
                        location = saved.path,
                        detail = ref.model,
                    ),
                )
                audioPlayer.toggle(saved.path)
            } catch (error: Throwable) {
                notice(error.message ?: "Sintesi vocale non riuscita")
            } finally {
                _busy.value = null
            }
        }
    }

    fun stopSpeaking() {
        deviceSpeaker.stop()
        audioPlayer.stop()
    }

    fun togglePlayback(attachment: Attachment) = audioPlayer.toggle(attachment.path)

    fun shareUri(attachment: Attachment): Uri = attachments.shareUri(attachment)

    // --- modelli e impostazioni -------------------------------------------

    fun selectModel(providerId: String, model: String) = viewModelScope.launch {
        settingsStore.setActiveModel(providerId, model)
        _conversationId.value?.let { id ->
            if (repository.isEmpty(id)) repository.setModel(id, providerId, model)
        }
    }

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settingsStore.setTheme(mode) }

    fun setSystemPrompt(prompt: String) = viewModelScope.launch { settingsStore.setSystemPrompt(prompt) }

    fun setTemperature(value: Float) = viewModelScope.launch { settingsStore.setTemperature(value) }

    fun setMaxTokens(value: Int) = viewModelScope.launch { settingsStore.setMaxTokens(value) }

    fun setHistoryLimit(value: Int) = viewModelScope.launch { settingsStore.setHistoryLimit(value) }

    fun setShowReasoning(value: Boolean) = viewModelScope.launch { settingsStore.setShowReasoning(value) }

    fun setVisionRef(ref: ModelRef?) = viewModelScope.launch { settingsStore.setVisionRef(ref) }

    fun setTranscribeRef(ref: ModelRef?) = viewModelScope.launch { settingsStore.setTranscribeRef(ref) }

    fun setImageRef(ref: ModelRef?) = viewModelScope.launch { settingsStore.setImageRef(ref) }

    fun setSpeechRef(ref: ModelRef?) = viewModelScope.launch { settingsStore.setSpeechRef(ref) }

    fun setSpeechVoice(voice: String) = viewModelScope.launch { settingsStore.setSpeechVoice(voice) }

    fun setImageSize(size: String) = viewModelScope.launch { settingsStore.setImageSize(size) }

    fun setForceNativeVision(value: Boolean) = viewModelScope.launch {
        settingsStore.setForceNativeVision(value)
    }

    fun setWorkspace(config: WorkspaceConfig) = viewModelScope.launch {
        settingsStore.setWorkspace(config)
    }

    fun setImageFallback(value: Boolean) =
        viewModelScope.launch { settingsStore.setImageFallback(value) }

    fun setAutonomousTools(value: Boolean) = viewModelScope.launch {
        settingsStore.setAutonomousTools(value)
    }

    fun setBackgroundWork(value: Boolean) = viewModelScope.launch {
        settingsStore.setBackgroundWork(value)
    }

    fun setAgentBudget(steps: Int, minutes: Int) = viewModelScope.launch {
        settingsStore.setAgentBudget(steps, minutes)
    }

    // --- Code: sfogliare l'area di lavoro ---------------------------------

    fun browse(path: String = "") {
        val current = settings.value
        val active = bundle(current)
        if (active == null) {
            _code.value = CodeState(error = "Nessuna area di lavoro configurata")
            return
        }
        viewModelScope.launch {
            _code.value = _code.value.copy(
                loading = true,
                error = null,
                file = null,
                label = active.workspace.label,
                github = active.github != null,
            )
            val result = runCatching { active.workspace.list(path) }
            _code.value = result.fold(
                onSuccess = { entries ->
                    _code.value.copy(path = path, entries = entries, loading = false)
                },
                onFailure = { error ->
                    _code.value.copy(loading = false, error = error.message)
                },
            )
        }
    }

    fun openCodeFile(path: String) {
        val active = bundle(settings.value) ?: return
        viewModelScope.launch {
            _code.value = _code.value.copy(loading = true, error = null)
            val result = runCatching { active.workspace.read(path) }
            _code.value = result.fold(
                onSuccess = { text ->
                    _code.value.copy(file = CodeFile(path, text), loading = false)
                },
                onFailure = { error ->
                    _code.value.copy(loading = false, error = error.message)
                },
            )
        }
    }

    fun closeCodeFile() {
        _code.value = _code.value.copy(file = null)
    }

    /** Risale di una cartella; dalla radice non si va oltre. */
    fun codeUp() {
        val path = _code.value.path
        if (path.isEmpty()) return
        browse(path.substringBeforeLast('/', ""))
    }

    fun workflows(onResult: (List<Workflow>) -> Unit) = viewModelScope.launch {
        val actions = bundle(settings.value)?.actions ?: return@launch onResult(emptyList())
        runCatching { actions.workflows() }
            .onSuccess(onResult)
            .onFailure {
                notice(it.message ?: "Non riesco a leggere i workflow")
                onResult(emptyList())
            }
    }

    fun runWorkflow(workflow: Workflow) = viewModelScope.launch {
        val active = bundle(settings.value) ?: return@launch
        val actions = active.actions ?: return@launch
        val branch = active.github?.branch ?: return@launch
        _busy.value = "Avvio ${workflow.name}…"
        runCatching { actions.dispatch(workflow.path.substringAfterLast('/'), branch) }
            .onSuccess { notice("${workflow.name} avviato su $branch") }
            .onFailure { notice(it.message ?: "Avvio non riuscito") }
        _busy.value = null
    }

    fun ciStatus() = viewModelScope.launch {
        val active = bundle(settings.value) ?: return@launch
        val actions = active.actions ?: return@launch
        val branch = active.github?.branch ?: return@launch
        _busy.value = "Controllo la CI…"
        runCatching { actions.awaitRun(branch, afterId = 0, waitSeconds = 0) }
            .onSuccess { run ->
                notice(
                    run?.let { "${it.name}: ${it.conclusion ?: it.status}" }
                        ?: "Nessuna corsa su $branch",
                )
            }
            .onFailure { notice(it.message ?: "Non riesco a leggere la CI") }
        _busy.value = null
    }

    /** Dalla schermata Code: manda l'agente a lavorare su un file preciso. */
    fun askAgentAbout(path: String, request: String) {
        val goal = buildString {
            append(request.trim())
            if (path.isNotBlank()) append("\n\nFile di partenza: $path")
        }
        startAgent(goal)
    }

    // --- privacy -----------------------------------------------------------

    /** Gli indirizzi che l'app contatta davvero, con la ragione. */
    fun endpoints(): List<Pair<String, String>> {
        val current = settings.value
        val list = mutableListOf<Pair<String, String>>()
        current.activeProvider?.let { list += it.baseUrl to "modello in chat (${it.name})" }
        listOfNotNull(
            current.visionRef?.let { it to "lettura delle immagini" },
            current.transcribeRef?.let { it to "trascrizione audio" },
            current.imageRef?.let { it to "generazione immagini" },
            current.speechRef?.let { it to "sintesi vocale" },
        ).forEach { (ref, reason) ->
            current.providers.firstOrNull { it.id == ref.providerId }?.let { provider ->
                list += provider.baseUrl to "$reason (${ref.model})"
            }
        }
        when (current.workspace.mode) {
            com.lucio.guzzobot.data.model.WorkspaceMode.GITHUB ->
                list += "https://api.github.com" to "area di lavoro ${current.workspace.label}"
            com.lucio.guzzobot.data.model.WorkspaceMode.LOCAL ->
                list += current.workspace.label to "cartella sul telefono, non esce da qui"
            com.lucio.guzzobot.data.model.WorkspaceMode.NONE -> Unit
        }
        current.mcpServers.filter { it.enabled }.forEach { server ->
            list += server.url to "connettore ${server.name}"
        }
        return list.distinctBy { it.first }
    }

    /** Quanto spazio occupano gli allegati salvati. */
    fun attachmentsBytes(): Long = runCatching {
        java.io.File(context.filesDir, "attachments").walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }.getOrDefault(0L)

    /** Dimentica tutte le chiavi: provider, GitHub e connettori. */
    fun forgetAllKeys() {
        val current = settings.value
        current.providers.forEach { secretStore.setApiKey(it.id, "") }
        secretStore.setApiKey(WorkspaceConfig.GITHUB_SECRET, "")
        current.mcpServers.forEach { secretStore.setApiKey(McpServer.secretKey(it.id), "") }
        notice("Chiavi cancellate dal dispositivo")
    }

    /** Restituisce il permesso sulla cartella e dimentica l'area di lavoro. */
    fun revokeWorkspaceFolder() = viewModelScope.launch {
        val current = settings.value.workspace
        current.localTreeUri?.let { uri ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        settingsStore.setWorkspace(
            current.copy(
                mode = com.lucio.guzzobot.data.model.WorkspaceMode.NONE,
                localTreeUri = null,
                localLabel = null,
            ),
        )
        notice("Permesso sulla cartella restituito")
    }

    // --- artefatti ---------------------------------------------------------

    fun openArtifact(artifact: ArtifactEntity, onResult: (ArtifactTarget) -> Unit) =
        viewModelScope.launch {
            val target = when {
                artifact.location.startsWith("http") -> ArtifactTarget.Web(artifact.location)

                artifact.location.startsWith("ws:") -> {
                    val relative = artifact.location.removePrefix("ws:")
                    val uri = attachments.workspaceFileUri(
                        settings.value.workspace.localTreeUri,
                        relative,
                    )
                    if (uri == null) ArtifactTarget.Missing else ArtifactTarget.Local(uri, "*/*")
                }

                else -> {
                    val file = File(artifact.location)
                    if (!file.exists()) {
                        ArtifactTarget.Missing
                    } else {
                        ArtifactTarget.Local(
                            attachments.uriForFile(file),
                            if (artifact.kind == ArtifactReader.AUDIO) "audio/*" else "image/*",
                        )
                    }
                }
            }
            onResult(target)
        }

    // --- compiti pianificati ----------------------------------------------

    fun saveTask(task: ScheduledTaskEntity) = viewModelScope.launch {
        val id = taskDao.upsert(task)
        val stored = taskDao.task(if (task.id == 0L) id else task.id) ?: return@launch
        TaskScheduler.sync(context, stored)
    }

    fun deleteTask(id: Long) = viewModelScope.launch {
        TaskScheduler.cancel(context, id)
        taskDao.delete(id)
    }

    fun runTaskNow(id: Long) {
        TaskScheduler.runNow(context, id)
        notice("Compito avviato: riceverai una notifica alla fine")
    }

    fun apiKey(providerId: String): String = secretStore.apiKey(providerId)

    fun setApiKey(providerId: String, key: String) = secretStore.setApiKey(providerId, key)

    fun saveProvider(provider: Provider) = viewModelScope.launch {
        val existing = settings.value.providers
        val updated = if (existing.any { it.id == provider.id }) {
            existing.map { if (it.id == provider.id) provider else it }
        } else {
            existing + provider
        }
        settingsStore.saveProviders(updated)
        // Se era un predefinito cancellato e lo si rimette, non è più cancellato.
        if (provider.id in settings.value.removedProviders) {
            settingsStore.setProviderRemoved(provider.id, false)
        }
    }

    fun deleteProvider(providerId: String) = viewModelScope.launch {
        val remaining = settings.value.providers.filterNot { it.id == providerId }
        if (remaining.isEmpty()) {
            notice("Serve almeno un provider")
            return@launch
        }
        settingsStore.saveProviders(remaining)
        if (settings.value.providers.firstOrNull { it.id == providerId }?.builtIn == true) {
            settingsStore.setProviderRemoved(providerId, true)
        }
        secretStore.setApiKey(providerId, "")
        if (settings.value.activeProviderId == providerId) {
            val fallback = remaining.first()
            settingsStore.setActiveModel(fallback.id, fallback.models.firstOrNull().orEmpty())
        }
    }

    /**
     * Riallinea gli elenchi con quello che i provider servono oggi: i nomi dei
     * modelli cambiano, e un nome morto in mano non serve a nessuno.
     */
    // --- modelli gratuiti --------------------------------------------------

    /** I provider con un piano gratuito, quelli pronti all'uso per primi. */
    fun freeProviders(): List<Provider> = ProviderCatalog.free(settings.value.providers)
        .sortedByDescending { apiKey(it.id).isNotBlank() }

    /** Vero se il modello in chat è coperto da un piano gratuito. */
    fun isFreeModel(providerId: String, model: String): Boolean =
        ProviderCatalog.isFree(settings.value.providers, providerId, model)

    /**
     * Nessuna chiave da nessuna parte: l'app non può ancora parlare con
     * niente. Ollama non conta: c'è di serie su ogni installazione, e
     * contarlo come «configurato» nasconderebbe l'avviso a tutti.
     */
    fun hasNoKeys(): Boolean =
        settings.value.providers.none { apiKey(it.id).isNotBlank() }

    fun acceptFreeDisclaimer() = viewModelScope.launch { settingsStore.acceptFreeDisclaimer() }

    fun completeOnboarding() = viewModelScope.launch { settingsStore.completeOnboarding() }

    // --- competenze ---------------------------------------------------------

    /** La competenza applicata alla conversazione aperta. */
    val activeSkill: StateFlow<Skill?> = combine(settings, conversationId, conversations) { s, id, list ->
        SkillCatalog.find(s.skills, list.firstOrNull { it.id == id }?.skillId)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Applica (o toglie, con null) una competenza alla conversazione aperta. */
    fun applySkill(skillId: String?) = viewModelScope.launch {
        val current = settings.value
        val skill = SkillCatalog.find(current.skills, skillId)
        val id = _conversationId.value ?: repository.createConversation(
            current.activeProviderId,
            current.activeModel,
            skill?.name ?: "Nuova chat",
        ).also { _conversationId.value = it }
        repository.setSkill(id, skillId)
    }

    fun saveSkill(skill: Skill) = viewModelScope.launch {
        val existing = settings.value.skills
        val updated = if (existing.any { it.id == skill.id }) {
            existing.map { if (it.id == skill.id) skill else it }
        } else {
            existing + skill
        }
        settingsStore.saveSkills(updated)
        if (skill.id in settings.value.removedSkills) {
            settingsStore.setSkillRemoved(skill.id, false)
        }
    }

    fun deleteSkill(skillId: String) = viewModelScope.launch {
        val skill = settings.value.skills.firstOrNull { it.id == skillId } ?: return@launch
        settingsStore.saveSkills(settings.value.skills.filterNot { it.id == skillId })
        if (skill.builtIn) settingsStore.setSkillRemoved(skillId, true)
    }

    fun newSkillId(): String = SkillCatalog.newId(settings.value.skills)

    // --- agenti da regalare --------------------------------------------------

    private val _gift = MutableStateFlow<Skill?>(null)

    /** Un agente ricevuto che aspetta di essere letto e accettato. */
    val gift: StateFlow<Skill?> = _gift

    /**
     * Prende un agente da un link, un QR o un messaggio. Non lo salva: lo
     * mostra, perché sono istruzioni scritte da altri e vanno lette prima.
     */
    fun receiveGift(text: String?): Boolean {
        val skill = AgentGift.read(text) { SkillCatalog.newId(settings.value.skills) } ?: return false
        _gift.value = skill
        return true
    }

    fun acceptGift(apply: Boolean) = viewModelScope.launch {
        val skill = _gift.value ?: return@launch
        _gift.value = null
        // Stesso nome di una che c'è già: si distingue invece di sovrascrivere.
        val taken = settings.value.skills.map { it.name }.toSet()
        val name = if (skill.name in taken) "${skill.name} (regalo)" else skill.name
        saveSkill(skill.copy(name = name)).join()
        if (apply) applySkill(skill.id).join()
        notice("Agente aggiunto: $name")
    }

    fun dismissGift() {
        _gift.value = null
    }

    /**
     * Un provider appena configurato porta spesso capacità che restano spente
     * perché nessuno è andato a sceglierle nelle impostazioni: generare
     * immagini, trascrivere. Se il ruolo è vuoto e il provider sa farlo, si
     * riempie — senza mai sovrascrivere una scelta già fatta.
     */
    /** Il generatore di immagini che non chiede né chiave né fatturazione. */
    private fun keylessImageRef(current: AppSettings): ModelRef? =
        current.providers.firstOrNull { it.imageApi == ImageApi.POLLINATIONS }
            ?.let { spare -> spare.models.firstOrNull()?.let { ModelRef(spare.id, it) } }

    private suspend fun fillEmptyRoles(providerId: String) {
        val current = settings.value
        val provider = current.providers.firstOrNull { it.id == providerId } ?: return
        if (current.imageRef == null) {
            val chosen = when {
                // Di un provider di sole immagini vale qualunque suo modello.
                provider.imageOnly -> provider.models.firstOrNull()
                    ?.let { ModelRef(providerId, it) }

                // I modelli immagine di Google si pagano tutti: sceglierne uno
                // da soli vorrebbe dire preparare un errore a chi ha solo il
                // piano gratuito. Si ripiega su quello che gratuito lo è
                // davvero, che l'utente potrà sempre cambiare.
                provider.imagesNeedPayment -> keylessImageRef(current)

                else -> ModelCatalog.imageModels(provider.models).firstOrNull()
                    ?.let { ModelRef(providerId, it) }
                    ?: keylessImageRef(current)
            }
            chosen?.let { settingsStore.setImageRef(it) }
        }
        if (current.transcribeRef == null) {
            ModelCatalog.transcribeModels(provider.models).firstOrNull()?.let { model ->
                settingsStore.setTranscribeRef(ModelRef(providerId, model))
            }
        }
    }

    // --- catalogo dei connettori -------------------------------------------

    /**
     * Aggiunge un connettore del catalogo e, se ha un token o non ne serve,
     * lo prova subito: così si vede se funziona adesso, non al primo uso.
     */
    fun addFromCatalog(entry: McpEntry, token: String) = viewModelScope.launch {
        val server = McpCatalog.toServer(entry)
        if (token.isNotBlank()) {
            secretStore.setApiKey(McpServer.secretKey(server.id), token.trim())
        }
        saveConnector(server).join()
        if (entry.auth == McpAuth.NONE || token.isNotBlank()) testConnector(server)
    }

    /**
     * Una voce OAuth del catalogo: si registra il connettore e si parte subito
     * col browser, perché qui non c'è niente da incollare.
     */
    fun connectWithOAuth(entry: McpEntry) = viewModelScope.launch {
        val server = McpCatalog.toServer(entry)
        saveConnector(server).join()
        authorizeConnector(server)
    }

    /** Il token GitHub già configurato per l'area di lavoro, se c'è. */
    fun workspaceGitHubToken(): String = secretStore.apiKey(WorkspaceConfig.GITHUB_SECRET)


    /** Una chiave trovata negli appunti, se calza questo provider. */
    fun keyFromClipboard(providerId: String, clipboard: String?): String? {
        val provider = settings.value.providers.firstOrNull { it.id == providerId }
            ?: return null
        return KeyDetector.forProvider(clipboard, provider)
    }

    /**
     * Una chiave qualunque, incollata o negli appunti: quale provider può
     * essere, e la chiave ripulita. Più provider quando le forme si somigliano
     * (OpenAI e DeepSeek cominciano entrambi con `sk-`): sceglie l'utente.
     */
    fun detectKey(text: String?): Pair<String, List<Provider>>? {
        val providers = settings.value.providers.filter { !it.imageOnly }
        val matches = KeyDetector.candidates(text, providers)
        val first = matches.firstOrNull() ?: return null
        val key = KeyDetector.forProvider(text, first) ?: return null
        return key to matches
    }

    /**
     * Prova la chiave prima di salvarla, chiedendo al provider l'elenco dei
     * suoi modelli: se risponde, la chiave è buona; se no, si riporta il
     * motivo vero invece di un generico "errore".
     */
    suspend fun verifyKey(providerId: String, key: String): Result<Int> {
        val provider = settings.value.providers.firstOrNull { it.id == providerId }
            ?: return Result.failure(IllegalStateException("Provider sconosciuto"))
        return runCatching { chatApi.listModels(provider.baseUrl, key.trim()).size }
    }

    /**
     * Salva la chiave di un provider gratuito, sceglie subito un suo modello
     * gratuito e si fa dire da /models quali esistono davvero: i nomi scritti
     * nell'app sono soltanto un punto di partenza.
     */
    // --- accesso con OpenRouter --------------------------------------------

    /** A che punto è «Accedi con OpenRouter». */
    sealed interface OpenRouterLoginState {
        data object Idle : OpenRouterLoginState
        data object Waiting : OpenRouterLoginState
        data object Connected : OpenRouterLoginState
        data class Failed(val message: String) : OpenRouterLoginState
    }

    private val _openRouterLogin = MutableStateFlow<OpenRouterLoginState>(OpenRouterLoginState.Idle)
    val openRouterLogin: StateFlow<OpenRouterLoginState> = _openRouterLogin
    private var openRouterJob: Job? = null

    /**
     * Un tocco: si apre la pagina di OpenRouter, l'utente entra e conferma, e la
     * chiave torna da sola su un indirizzo locale del telefono. Niente da copiare.
     */
    fun loginOpenRouter() {
        openRouterJob?.cancel()
        openRouterJob = viewModelScope.launch {
            _openRouterLogin.value = OpenRouterLoginState.Waiting
            // Mentre l'utente è nel browser l'app va in secondo piano, e Android
            // la congelerebbe: il servizio in primo piano la tiene sveglia
            // abbastanza da ricevere il ritorno.
            WorkspaceService.start(context, context.getString(com.lucio.guzzobot.R.string.openrouter_waiting))
            val outcome = runCatching {
                LoopbackCallback.open().use { callback ->
                    val verifier = Pkce.verifier()
                    val state = Pkce.state()
                    _openUrl.emit(openRouterAuth.authorizeUrl(callback.url, Pkce.challenge(verifier), state))
                    val page = LoopbackCallback.page(
                        title = context.getString(com.lucio.guzzobot.R.string.openrouter_page_title),
                        message = context.getString(com.lucio.guzzobot.R.string.openrouter_page_body),
                        button = context.getString(com.lucio.guzzobot.R.string.openrouter_page_back),
                    )
                    val params = callback.await(LOGIN_TIMEOUT, page)
                    val code = params["code"]?.takeIf { params["state"] == state && it.isNotBlank() }
                        ?: throw java.io.IOException(
                            context.getString(com.lucio.guzzobot.R.string.openrouter_cancelled),
                        )
                    openRouterAuth.exchange(code, verifier)
                }
            }
            if (streamJob?.isActive != true && agentJob?.isActive != true) WorkspaceService.stop(context)
            outcome.onSuccess { key ->
                connectOpenRouter(key)
                _openRouterLogin.value = OpenRouterLoginState.Connected
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException && error !is TimeoutCancellationException) {
                    _openRouterLogin.value = OpenRouterLoginState.Idle
                    throw error
                }
                val message = if (error is TimeoutCancellationException) {
                    context.getString(com.lucio.guzzobot.R.string.openrouter_timeout)
                } else {
                    error.message ?: context.getString(com.lucio.guzzobot.R.string.openrouter_failed)
                }
                _openRouterLogin.value = OpenRouterLoginState.Failed(message)
                notice(message)
            }
        }
    }

    /** L'utente ha cambiato idea mentre il browser era aperto. */
    fun cancelOpenRouterLogin() {
        openRouterJob?.cancel()
        openRouterJob = null
        _openRouterLogin.value = OpenRouterLoginState.Idle
        if (streamJob?.isActive != true && agentJob?.isActive != true) WorkspaceService.stop(context)
    }

    /** Vero se c'è già una chiave OpenRouter. */
    fun hasOpenRouterKey(): Boolean = secretStore.apiKey(OPENROUTER).isNotBlank()

    /**
     * Salva la chiave e parte da un modello a consumo economico che sa usare
     * gli strumenti. Il router gratuito resta nell'elenco, come riserva: se i
     * crediti finiscono, il 402 lo propone da sé.
     */
    private suspend fun connectOpenRouter(key: String) {
        secretStore.setApiKey(OPENROUTER, key.trim())
        // Una chiave propria: non c'è più nessuno a cui chiedere di ricaricare (l'invito lo rimette subito dopo).
        settingsStore.setNexusInviteFrom("")
        val current = settings.value.providers
        val catalogued = Providers.defaults.first { it.id == OPENROUTER }
        val provider = current.firstOrNull { it.id == OPENROUTER }
        val merged = (provider ?: catalogued).let { it.copy(models = (catalogued.models + it.models).distinct()) }
        settingsStore.saveProviders(
            if (provider == null) current + merged else current.map { if (it.id == OPENROUTER) merged else it },
        )
        if (OPENROUTER in settings.value.removedProviders) settingsStore.setProviderRemoved(OPENROUTER, false)
        settingsStore.setActiveModel(OPENROUTER, Providers.OPENROUTER_DEFAULT)
        fillEmptyRoles(OPENROUTER)
        notice(context.getString(com.lucio.guzzobot.R.string.openrouter_connected))
    }

    fun activateFreeProvider(providerId: String, key: String) = viewModelScope.launch {
        val provider = settings.value.providers.firstOrNull { it.id == providerId }
            ?: return@launch
        if (key.isNotBlank()) secretStore.setApiKey(providerId, key.trim())
        // Un provider di sole immagini non può reggere la chat: impostarlo come
        // modello attivo lascerebbe l'utente con una conversazione muta.
        if (!provider.imageOnly) {
            // Non il primo della lista: quello con cui ha senso cominciare.
            val catalogued = Providers.defaults.firstOrNull { it.id == providerId }?.models.orEmpty()
            val free = provider.models.filter { provider.freeTier?.covers(it) != false }
            val model = ModelCatalog.preferredChat(free.ifEmpty { provider.models }, catalogued)
            if (model != null) settingsStore.setActiveModel(providerId, model)
        }
        settingsStore.acceptFreeDisclaimer()
        if (secretStore.apiKey(providerId).isNotBlank()) refreshModels(providerId)
        fillEmptyRoles(providerId)
        notice("${provider.name}: pronto")
    }

    fun refreshModels(providerId: String? = null) = viewModelScope.launch {
        _busy.value = "Aggiorno l'elenco dei modelli…"
        val report = runCatching { modelRefresher.refresh(settings.value, providerId) }.getOrNull()
        _busy.value = null
        when {
            report == null -> notice("Aggiornamento dei modelli non riuscito")
            report.activeModelChanged != null -> notice(
                "${report.activeModelChanged!!.first} non c'è più: passo a " +
                    report.activeModelChanged!!.second,
            )
            report.updated.isNotEmpty() -> notice("Modelli aggiornati: ${report.updated.joinToString()}")
            report.failed.isNotEmpty() -> notice("Non ho potuto aggiornare: ${report.failed.joinToString()}")
            else -> notice("Gli elenchi erano già aggiornati")
        }
    }

    /** Chiede al provider l'elenco dei modelli; [onResult] riceve una lista vuota se fallisce. */
    fun fetchModels(provider: Provider, onResult: (List<String>) -> Unit = {}) = viewModelScope.launch {
        runCatching { chatApi.listModels(provider.baseUrl, secretStore.apiKey(provider.id)) }
            .onSuccess { models ->
                if (models.isEmpty()) {
                    notice("Il provider non ha restituito modelli")
                } else {
                    saveProvider(provider.copy(models = models))
                    notice("${models.size} modelli caricati")
                }
                onResult(models)
            }
            .onFailure {
                notice(it.message ?: "Impossibile leggere l'elenco dei modelli")
                onResult(emptyList())
            }
    }

    fun conversationAsText(conversationId: Long, onReady: (String) -> Unit) = viewModelScope.launch {
        val conversation = repository.conversation(conversationId)
        val body = repository.history(conversationId).joinToString("\n\n") { message ->
            val who = if (message.role == Roles.USER) "Io" else "Assistente"
            val files = message.attachments
                .joinToString("") { "\n[allegato: ${it.name}]" }
            "$who:\n${message.content}$files"
        }
        onReady(listOfNotNull(conversation?.title, body).joinToString("\n\n"))
    }

    fun supportsDocument(mime: String, name: String): Boolean = TextExtractor.isSupported(mime, name)

    private fun usable(current: AppSettings, ref: ModelRef?): Boolean {
        val provider = current.providers.firstOrNull { it.id == ref?.providerId } ?: return false
        return ref?.model?.isNotBlank() == true && isReady(provider)
    }

    private fun isReady(provider: Provider): Boolean =
        secretStore.hasKey(provider.id) || !provider.requiresKey

    // --- costi e budget ----------------------------------------------------

    val spendToday: StateFlow<Double> =
        ledger.spentToday().stateIn(viewModelScope, SharingStarted.Eagerly, 0.0)

    val spendMonth: StateFlow<Double> =
        ledger.spentThisMonth().stateIn(viewModelScope, SharingStarted.Eagerly, 0.0)

    /** Quanto è costata finora la conversazione aperta. */
    val conversationSpend: StateFlow<Double> = _conversationId
        .flatMapLatest { id -> if (id == null) flowOf(0.0) else ledger.conversation(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0.0)

    val spendByModel: StateFlow<List<ModelSpend>> =
        ledger.byModelThisMonth().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val recentCharges: StateFlow<List<UsageEntity>> =
        ledger.recent(15).stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val priceOverrides: StateFlow<Map<String, Price>> = ledger.prices.overrides

    /** Il credito del provider è finito: la schermata propone i modelli gratuiti. */
    private val _creditExhausted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val creditExhausted: SharedFlow<Unit> = _creditExhausted.asSharedFlow()

    data class BudgetAlert(val spent: Double, val budget: Double)

    private val _budgetAlert = MutableStateFlow<BudgetAlert?>(null)
    val budgetAlert: StateFlow<BudgetAlert?> = _budgetAlert

    /** «Continua lo stesso» vale fino alla chiusura dell'app, non per sempre. */
    private var budgetWaived = false
    private var pendingAfterBudget: (() -> Unit)? = null

    fun setMonthlyBudget(value: Float) = viewModelScope.launch { settingsStore.setMonthlyBudget(value) }

    /** Il prezzo scritto a mano per un modello; null lo toglie. Prezzi per milione di token. */
    fun setPrice(vendor: String, model: String, inputPerMillion: Double?, outputPerMillion: Double?) {
        val price = if (inputPerMillion == null || outputPerMillion == null) {
            null
        } else {
            Price.perMillion(inputPerMillion, outputPerMillion)
        }
        ledger.prices.setOverride(vendor, model, price)
    }

    fun refreshPrices() = viewModelScope.launch {
        runCatching { ledger.prices.refresh() }
            .onSuccess { notice("Listino aggiornato: $it modelli") }
            .onFailure { notice("Listino non aggiornato: ${it.message}") }
    }

    /** Il prezzo di un modello come lo conosce l'app: per la scheda dei costi. */
    fun quote(providerId: String, model: String): com.lucio.guzzobot.data.usage.Quote? {
        val provider = settings.value.providers.firstOrNull { it.id == providerId } ?: return null
        return ledger.prices.quote(provider.baseUrl, model)
    }

    /** Quanto costerebbe una risposta tipica (1.500 token in entrata, 600 in uscita). */
    fun typicalCost(ref: ModelRef): Double? {
        val provider = settings.value.providers.firstOrNull { it.id == ref.providerId } ?: return null
        return ledger.prices.estimate(provider.baseUrl, ref.model, 1_500, 600)
    }

    fun vendorOf(providerId: String): String =
        settings.value.providers.firstOrNull { it.id == providerId }
            ?.let { PriceBook.vendorOf(it.baseUrl) } ?: providerId

    private suspend fun overBudget(then: (() -> Unit)? = null): Boolean {
        val budget = settings.value.monthlyBudget
        if (budget <= 0f || budgetWaived) return false
        val spent = ledger.monthTotal()
        if (spent < budget) return false
        pendingAfterBudget = then
        _budgetAlert.value = BudgetAlert(spent, budget.toDouble())
        return true
    }

    fun resolveBudget(proceed: Boolean) {
        _budgetAlert.value = null
        val next = pendingAfterBudget
        pendingAfterBudget = null
        if (proceed) {
            budgetWaived = true
            if (next != null) next() else send()
        }
    }

    /** Somma gli addebiti di un'operazione fatta di più chiamate in parallelo. */
    private class ChargeSum {
        private var total: Charge? = null

        @Synchronized
        fun add(charge: Charge) {
            total = total?.plus(charge) ?: charge
        }

        @Synchronized
        fun get(): Charge? = total
    }

    // --- il Consiglio ------------------------------------------------------

    private val _councilMode = MutableStateFlow(false)
    val councilMode: StateFlow<Boolean> = _councilMode

    private val _council = MutableStateFlow<CouncilProgress?>(null)
    val council: StateFlow<CouncilProgress?> = _council

    fun setCouncilMode(value: Boolean) {
        _councilMode.value = value
        if (value) _agentMode.value = false
    }

    fun saveCouncil(config: CouncilConfig) = viewModelScope.launch { settingsStore.setCouncil(config) }

    /** I modelli che si possono mettere al tavolo: quelli dei provider pronti. */
    fun councilCandidates(): List<ModelRef> = settings.value.providers
        .filter { !it.imageOnly && isReady(it) }
        .flatMap { provider -> ModelCatalog.chatModels(provider.models).map { ModelRef(provider.id, it) } }

    /** I consiglieri proposti quando l'utente non ne ha scelti. */
    fun suggestedCouncil(): List<ModelRef> {
        val current = settings.value
        return CouncilEngine.suggest(current.providers, ::isReady, current.activeProviderId, current.activeModel)
    }

    /** I consiglieri che siederanno davvero: quelli scelti e ancora usabili, o i proposti. */
    fun effectiveCouncil(current: AppSettings = settings.value): List<ModelRef> =
        current.council.members.filter { usable(current, it) }.ifEmpty { suggestedCouncil() }
            .take(CouncilEngine.MAX_MEMBERS)

    fun providerName(providerId: String): String =
        settings.value.providers.firstOrNull { it.id == providerId }?.name ?: providerId

    private fun seat(current: AppSettings, ref: ModelRef, label: String): Seat? {
        val provider = current.providers.firstOrNull { it.id == ref.providerId } ?: return null
        if (!isReady(provider)) return null
        return Seat(
            label = label,
            providerId = provider.id,
            providerName = provider.name,
            model = ref.model,
            baseUrl = provider.baseUrl,
            apiKey = secretStore.apiKey(provider.id),
        )
    }

    private fun startCouncil(question: String) {
        val current = settings.value
        val members = effectiveCouncil(current).mapIndexedNotNull { index, ref ->
            seat(current, ref, CouncilEngine.LABELS[index])
        }
        if (members.size < 2) {
            notice(
                "Il Consiglio ha bisogno di almeno due modelli: aggiungi la chiave di un altro " +
                    "provider o scegli i consiglieri",
            )
            return
        }
        val judgeRef = current.council.judge?.takeIf { usable(current, it) }
            ?: ModelRef(current.activeProviderId, current.activeModel)
        val judge = seat(current, judgeRef, "giudice") ?: members.first()
        viewModelScope.launch {
            if (overBudget { startCouncil(question) }) return@launch
            _input.value = ""
            val provider = current.activeProvider ?: return@launch
            val id = _conversationId.value
                ?: repository.createConversation(provider.id, current.activeModel, titleFrom(question))
                    .also { _conversationId.value = it }
            val wasEmpty = repository.isEmpty(id)
            repository.addMessage(id, Roles.USER, question)
            if (wasEmpty) repository.rename(id, titleFrom(question))
            val history = plainHistory(id, current)
            val sum = ChargeSum()
            streamJob?.cancel()
            streamJob = viewModelScope.launch(UsageTag(id, UsageKind.COUNCIL, sum::add)) {
                if (current.backgroundWork) {
                    WorkspaceService.start(context, context.getString(com.lucio.guzzobot.R.string.service_working))
                }
                var answered: Long? = null
                try {
                    val record = councilEngine.run(
                        conversationId = id,
                        question = question,
                        history = history,
                        systemPrompt = systemPromptFor(current),
                        members = members,
                        judge = judge,
                        crossReview = current.council.crossReview,
                        onProgress = { _council.value = it },
                    )
                    val charge = sum.get()
                    val stored = record.copy(costUsd = charge?.costUsd, tokens = charge?.tokens ?: 0)
                    answered = repository.addMessage(
                        conversationId = id,
                        role = Roles.ASSISTANT,
                        content = record.verdict?.answer?.takeIf { it.isNotBlank() } ?: record.raw.orEmpty()
                            .ifBlank { "Il giudice non ha dato un verdetto." },
                        model = "Consiglio",
                        costUsd = charge?.costUsd,
                        tokens = charge?.tokens ?: 0,
                        council = json.encodeToString(com.lucio.guzzobot.data.council.CouncilRecord.serializer(), stored),
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Throwable) {
                    repository.addMessage(
                        conversationId = id,
                        role = Roles.ASSISTANT,
                        content = "Il Consiglio non è riuscito a concludere: ${error.message ?: "errore sconosciuto"}",
                        model = "Consiglio",
                        isError = true,
                    )
                } finally {
                    _council.value = null
                    streamJob = null
                    WorkspaceService.stop(context)
                }
                answered?.let { messageId ->
                    if (current.autoVerify) repository.message(messageId)?.let { verify(it, automatic = true) }
                }
            }
        }
    }

    /** Il prompt di sistema con la competenza della conversazione, se ce n'è una. */
    private fun systemPromptFor(current: AppSettings): String =
        Today.line() + "\n\n" + SkillComposer.compose(current.systemPrompt, activeSkill.value)

    /** La conversazione in solo testo, senza strumenti né la domanda appena fatta. */
    private suspend fun plainHistory(conversationId: Long, current: AppSettings): List<ApiMessage> =
        repository.history(conversationId)
            .filter { (it.role == Roles.USER || it.role == Roles.ASSISTANT) && !it.isError && it.toolCalls == null }
            .filter { it.content.isNotBlank() }
            .dropLast(1)
            .takeLast(minOf(current.historyLimit, 8))
            .map { ApiMessage(role = it.role, content = Content.text(it.content.take(6_000))) }

    // --- «Non fidarti di me» ----------------------------------------------

    data class VerifyState(val messageId: Long, val step: String)

    private val _verifying = MutableStateFlow<VerifyState?>(null)
    val verifying: StateFlow<VerifyState?> = _verifying

    private var verifyJob: Job? = null

    fun setAutoVerify(value: Boolean) = viewModelScope.launch { settingsStore.setAutoVerify(value) }

    fun setVerifierRef(ref: ModelRef?) = viewModelScope.launch { settingsStore.setVerifierRef(ref) }

    // --- NEXUS, l'agente sullo schermo -----------------------------------------

    /** I modelli configurati che vedono le immagini: quelli che possono guardare lo schermo. */
    fun guideCandidates(): List<ModelRef> = GuideSeats.candidates(settings.value, ::isReady)

    /** Quello che guarderà davvero, scelto o dedotto. */
    fun guideModel(): ModelRef? = GuideSeats.pick(settings.value, ::isReady)

    fun providerLabel(providerId: String): String =
        settings.value.providers.firstOrNull { it.id == providerId }?.name ?: providerId

    fun setGuideRef(ref: ModelRef?) = viewModelScope.launch { settingsStore.setGuideRef(ref) }

    fun setGuideAutoNext(value: Boolean) = viewModelScope.launch { settingsStore.setGuideAutoNext(value) }

    fun setNexusMode(value: String) = viewModelScope.launch { settingsStore.setNexusMode(value) }
    fun setNexusPace(value: String) = viewModelScope.launch { settingsStore.setNexusPace(value) }
    fun setNexusWake(value: Boolean) = viewModelScope.launch { settingsStore.setNexusWake(value) }
    fun setNexusQuickThinking(value: Boolean) = viewModelScope.launch { settingsStore.setNexusQuickThinking(value) }
    fun setNexusTextTurns(value: Boolean) = viewModelScope.launch { settingsStore.setNexusTextTurns(value) }
    fun setNexusRoutes(value: Boolean) = viewModelScope.launch { settingsStore.setNexusRoutes(value) }

    /** Un invito accettato: la chiave regalata diventa quella di OpenRouter, e si ricorda chi l'ha data. */
    fun acceptInvite(invite: com.lucio.guzzobot.data.guide.NexusInvite.Invite) = viewModelScope.launch {
        connectOpenRouter(invite.key)
        settingsStore.setNexusInviteFrom(invite.from.ifBlank { "?" })
        _openRouterLogin.value = OpenRouterLoginState.Connected
    }

    fun setNexusInviterName(value: String) = viewModelScope.launch { settingsStore.setNexusInviterName(value.trim()) }

    /** La chiave da regalare negli inviti: tenuta a parte, nel deposito cifrato delle chiavi. */
    fun inviteKey(): String = secretStore.apiKey(INVITE_KEY)

    fun setInviteKey(key: String) = secretStore.setApiKey(INVITE_KEY, key.trim())
    fun setNexusWakeSensitivity(value: String) = viewModelScope.launch { settingsStore.setNexusWakeSensitivity(value) }

    fun setNexusSpeak(value: Boolean) = viewModelScope.launch { settingsStore.setNexusSpeak(value) }
    fun setNexusListen(value: Boolean) = viewModelScope.launch { settingsStore.setNexusListen(value) }

    fun setNexusCountdown(value: Boolean) = viewModelScope.launch { settingsStore.setNexusCountdown(value) }

    /** Un passo tipico: uno screenshot (circa 1500 token), l'elenco degli elementi, la storia breve e una risposta corta. */
    fun guideCost(ref: ModelRef): Double? {
        val provider = settings.value.providers.firstOrNull { it.id == ref.providerId } ?: return null
        return ledger.prices.estimate(provider.baseUrl, ref.model, 3_000, 180)
    }

    /** Chi controlla: quello scelto, o un modello diverso da chi ha risposto. */
    private fun verifierSeat(current: AppSettings, answeredBy: String?): Seat? {
        current.verifierRef?.takeIf { usable(current, it) }?.let { return seat(current, it, "verificatore") }
        val active = ModelRef(current.activeProviderId, current.activeModel)
        val pool = listOf(active) + suggestedCouncil()
        val other = pool.firstOrNull { it.model != answeredBy && usable(current, it) }
        return (other ?: active.takeIf { usable(current, it) })?.let { seat(current, it, "verificatore") }
    }

    fun verify(message: MessageEntity, automatic: Boolean = false) {
        if (_verifying.value != null || message.content.isBlank() || message.isError) return
        val current = settings.value
        val runner = webRunner(current)
        if (runner == null) {
            if (!automatic) notice("Per verificare serve l'accesso al web: attivalo in Impostazioni → Web")
            return
        }
        val seat = verifierSeat(current, message.model)
        if (seat == null) {
            notice("Nessun modello pronto per la verifica")
            return
        }
        val sum = ChargeSum()
        verifyJob = viewModelScope.launch(UsageTag(message.conversationId, UsageKind.VERIFY, sum::add)) {
            if (overBudget { verify(message) }) return@launch
            _verifying.value = VerifyState(message.id, "Preparo la verifica…")
            try {
                val question = repository.history(message.conversationId)
                    .lastOrNull { it.role == Roles.USER && it.id < message.id }?.content
                val result = verifier.verify(message.content, question, seat, runner) { step ->
                    _verifying.value = VerifyState(message.id, step)
                }
                repository.setVerification(
                    message.id,
                    json.encodeToString(
                        com.lucio.guzzobot.data.council.Verification.serializer(),
                        result.copy(costUsd = sum.get()?.costUsd),
                    ),
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                notice("Verifica non riuscita: ${error.message ?: "errore sconosciuto"}")
            } finally {
                _verifying.value = null
                verifyJob = null
            }
        }
    }

    fun clearVerification(message: MessageEntity) = viewModelScope.launch {
        repository.setVerification(message.id, null)
    }

    private fun notice(message: String) {
        _notices.tryEmit(message)
    }

    private fun titleFrom(text: String): String {
        val single = text.replace(Regex("\\s+"), " ").trim()
        return if (single.length <= 48) single else single.take(48).trimEnd() + "…"
    }

    override fun onCleared() {
        super.onCleared()
        audioPlayer.stop()
        deviceSpeaker.stop()
    }

    /**
     * Gli ascoltatori della conversazione parlata vivono quanto il ViewModel.
     *
     * Questo blocco sta in fondo di proposito, e va lasciato qui: le
     * inizializzazioni di una classe Kotlin corrono nell'ordine in cui sono
     * scritte, e uno di questi flussi è uno StateFlow — consegna il valore
     * corrente *subito*, su questo stesso thread. Messo in cima, il suo
     * raccoglitore leggerebbe proprietà non ancora costruite, e l'app
     * morirebbe all'avvio.
     */
    init {
        observeVoice()
        // I prezzi invecchiano: una volta al giorno si riprende il listino.
        viewModelScope.launch { ledger.prices.refreshIfStale() }
    }

    companion object {
        private const val OPENROUTER = "openrouter"

        /** Dove si tiene la chiave da regalare negli inviti a NEXUS: non è un provider. */
        private const val INVITE_KEY = "nexus_invite"

        /** Quanto aspettare che l'utente finisca l'accesso a OpenRouter nel browser. */
        private const val LOGIN_TIMEOUT = 10 * 60 * 1000L

        /** Oltre questo numero di giri di strumenti ci fermiamo da soli. */
        private const val MAX_TOOL_ROUNDS = 8

        /** Quante immagini al massimo tenere nel contesto inviato. */
        private const val MAX_IMAGES = 8

        /** I servizi di trascrizione rifiutano file più grandi di così. */
        private const val MAX_TRANSCRIPTION_BYTES = 24_000_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer {
                ChatViewModel(
                    repository = container.repository,
                    settingsStore = container.settingsStore,
                    secretStore = container.secretStore,
                    chatApi = container.chatApi,
                    attachments = container.attachmentStore,
                    recorder = container.audioRecorder,
                    audioPlayer = container.audioPlayer,
                    deviceSpeaker = container.deviceSpeaker,
                    deviceListener = container.deviceListener,
                    context = container.appContext,
                    json = container.json,
                    agentEngine = container.agentEngine,
                    taskDao = container.taskDao,
                    projectDao = container.projectDao,
                    modelRefresher = container.modelRefresher,
                    artifactDao = container.artifactDao,
                    mcpClient = container.mcpClient,
                    mcpOAuth = container.mcpOAuth,
                    web = container.webAccess,
                    ledger = container.ledger,
                )
            }
        }
    }
}
