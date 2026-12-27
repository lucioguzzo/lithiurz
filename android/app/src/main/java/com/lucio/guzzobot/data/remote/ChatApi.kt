package com.lucio.guzzobot.data.remote

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import com.lucio.guzzobot.data.usage.Usage
import com.lucio.guzzobot.data.usage.UsageMeter
import com.lucio.guzzobot.data.usage.currentUsageTag
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface StreamEvent {
    data class Content(val text: String) : StreamEvent
    data class Reasoning(val text: String) : StreamEvent

    /** Il modello chiede di eseguire degli strumenti prima di rispondere. */
    data class ToolRequests(val calls: List<ToolCall>) : StreamEvent

    /** Il modello non sa usare strumenti: si è riprovato senza. */
    data object ToolsDropped : StreamEvent

    /** Il conto della chiamata, arrivato a risposta finita. */
    data class Usage(val charge: com.lucio.guzzobot.data.usage.Charge) : StreamEvent
}

/** Una chiamata a uno strumento, ricomposta dai frammenti dello streaming. */
data class ToolCall(
    val id: String,
    val name: String,
    val arguments: String,
    /** Da restituire tale e quale al provider: vedi ApiToolCall.extraContent. */
    val extra: JsonObject? = null,
)

class ApiException(message: String, val code: Int = 0) : IOException(message)

/** Client per endpoint compatibili con l'API OpenAI. */
class ChatApi(private val json: Json) {

    /** Dove finiscono i conti delle chiamate: il registro delle spese. */
    @Volatile
    var meter: UsageMeter? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun streamChat(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ApiMessage>,
        temperature: Float?,
        maxTokens: Int?,
        tools: kotlinx.serialization.json.JsonArray? = null,
    ): Flow<StreamEvent> = callbackFlow {
        val payload = ChatRequest(
            model = model,
            messages = messages,
            stream = true,
            temperature = temperature?.toDouble(),
            maxTokens = maxTokens?.takeIf { it > 0 },
            tools = tools,
            streamOptions = StreamOptions(),
        )
        var withUsage = true
        fun request(withTools: kotlinx.serialization.json.JsonArray?) = Request.Builder()
            .url(endpoint(baseUrl, "chat/completions"))
            .headers(headers(apiKey, accept = "text/event-stream"))
            .post(
                json.encodeToString(
                    payload.copy(tools = withTools, streamOptions = payload.streamOptions.takeIf { withUsage }),
                ).toRequestBody(JSON_MEDIA),
            )
            .build()

        val tag = currentUsageTag()
        val promptChars = textLength(messages)
        var call = client.newCall(request(tools))
        launch(Dispatchers.IO) {
            try {
                var attempts = 0
                var currentTools = tools
                while (true) {
                    val retry = call.execute().use { response ->
                        if (response.isSuccessful) {
                            val outcome = stream(response, this@callbackFlow)
                            val usage = outcome.usage
                                ?: Usage.estimate(promptChars, outcome.completionChars)
                            meter?.let { recorder ->
                                val charge = runCatching { recorder.record(baseUrl, model, usage, tag) }.getOrNull()
                                if (charge != null) send(StreamEvent.Usage(charge))
                            }
                            if (outcome.answered) return@use false
                            // Risposta vuota. Con gli strumenti succede (Gemini, quando la chiamata
                            // gli esce malformata): si riprova una volta senza. Altrimenti si dice
                            // perché, invece di lasciare la chat muta.
                            val filtered = ApiErrors.blockedReason(outcome.finishReason)
                            if (currentTools != null && !filtered && !ApiErrors.outOfTokens(outcome.finishReason)) {
                                send(StreamEvent.ToolsDropped)
                                currentTools = null
                                return@use true
                            }
                            throw ApiException(ApiErrors.emptyReply(model, outcome.finishReason, outcome.unreadable))
                        }
                        val body = response.body?.string()
                        when {
                            withUsage && ApiErrors.streamOptionsUnsupported(response.code, body) -> {
                                withUsage = false
                                true
                            }
                            // «Riprova fra poco» lo dice il provider: non è un
                            // guasto da mostrare, è una coda da aspettare.
                            ApiErrors.transient(response.code, body) && attempts < MAX_RETRIES -> {
                                attempts++
                                true
                            }
                            // Quasi tutti i modelli gratuiti più piccoli non
                            // sanno usare strumenti. Rispondere «errore»
                            // sarebbe assurdo: parlare lo sanno comunque.
                            currentTools != null && ApiErrors.toolsUnsupported(body) -> {
                                send(StreamEvent.ToolsDropped)
                                currentTools = null
                                true
                            }
                            ApiErrors.transient(response.code, body) ->
                                throw ApiException(ApiErrors.exhausted(response.code), response.code)
                            else ->
                                throw ApiException(errorMessage(response.code, body), response.code)
                        }
                    }
                    if (!retry) break
                    // L'attesa cresce a ogni tentativo, per non insistere
                    // addosso a un servizio già in affanno.
                    if (attempts > 0) kotlinx.coroutines.delay(1_200L * attempts * attempts)
                    call = client.newCall(request(currentTools))
                }
                close()
            } catch (e: Throwable) {
                // Una cancellazione dall'utente chiude la call: non è un errore.
                if (call.isCanceled()) close() else close(e)
            }
        }
        awaitClose { call.cancel() }
    }


    /**
     * Legge il flusso di eventi e consegna quello che arriva.
     *
     * Sta in una funzione a parte perché si usa due volte: al primo tentativo
     * e, quando il modello rifiuta gli strumenti, a quello senza.
     */
    private class Outcome(
        val usage: Usage?,
        val completionChars: Int,
        /** Testo o chiamate a strumenti: senza nessuno dei due la risposta è vuota. */
        val answered: Boolean = true,
        val finishReason: String? = null,
        /** Le prime righe che non si sono potute leggere, per spiegare una risposta vuota. */
        val unreadable: String = "",
    )

    private suspend fun stream(
        response: okhttp3.Response,
        scope: kotlinx.coroutines.channels.ProducerScope<StreamEvent>,
    ): Outcome {
                val source = response.body?.source() ?: throw ApiException("Risposta vuota")
                // I frammenti di una chiamata a strumento arrivano spezzati:
                // si ricompongono per indice prima di consegnarli.
                val pendingTools = linkedMapOf<Int, PartialToolCall>()
                var usage: Usage? = null
                var produced = 0
                var texted = false
                var finish: String? = null
                val unreadable = StringBuilder()
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val data = when {
                        line.startsWith("data:") -> line.removePrefix("data:").trim()
                        line.isBlank() -> continue
                        // Alcuni gateway rispondono in JSON semplice su errore.
                        line.startsWith("{") -> line
                        else -> {
                            if (unreadable.length < 400) unreadable.append(line.trim()).append(' ')
                            continue
                        }
                    }
                    if (data.isEmpty() || data == "[DONE]") continue
                    val chunk = runCatching { json.decodeFromString<ChatChunk>(data) }.getOrNull()
                    if (chunk == null) {
                        if (unreadable.length < 400) unreadable.append(data.take(200)).append(' ')
                        continue
                    }
                    chunk.choices.firstOrNull()?.finishReason?.let { finish = it }
                    chunk.error?.let { throw ApiException(it.message ?: "Errore del provider") }
                    // Il conto arriva in un frammento suo, di solito senza scelte.
                    chunk.usage?.let { usage = it.toUsage() }
                    val delta = chunk.choices.firstOrNull()?.delta ?: continue
                    // send() e non trySend(): se la UI è in ritardo i token
                    // aspettano invece di essere scartati.
                    (delta.reasoningContent ?: delta.reasoning)?.takeIf { it.isNotEmpty() }?.let {
                        scope.send(StreamEvent.Reasoning(it))
                    }
                    delta.content?.takeIf { it.isNotEmpty() }?.let {
                        produced += it.length
                        if (it.isNotBlank()) texted = true
                        scope.send(StreamEvent.Content(it))
                    }
                    (delta.reasoningContent ?: delta.reasoning)?.let { produced += it.length }
                    delta.toolCalls?.forEach { fragment ->
                        val slot = pendingTools.getOrPut(fragment.index ?: pendingTools.size) {
                            PartialToolCall()
                        }
                        fragment.id?.let { slot.id = it }
                        fragment.function?.name?.let { slot.name = it }
                        fragment.function?.arguments?.let {
                            produced += it.length
                            slot.arguments.append(it)
                        }
                        fragment.extraContent?.let { slot.extra = it }
                    }
                }
                val requested = pendingTools.values
                    .filter { it.name.isNotBlank() }
                    .map { StreamEventToolCall(it) }
                if (requested.isNotEmpty()) scope.send(StreamEvent.ToolRequests(requested))
                return Outcome(
                    usage,
                    produced,
                    answered = texted || requested.isNotEmpty(),
                    finishReason = finish,
                    unreadable = unreadable.toString().trim(),
                )
    }

    /** I caratteri di testo di una conversazione, immagini escluse: per stimare i token. */
    private fun textLength(messages: List<ApiMessage>): Int = messages.sumOf { message ->
        val content = when (val value = message.content) {
            is kotlinx.serialization.json.JsonPrimitive -> value.content.length
            is kotlinx.serialization.json.JsonArray -> value.sumOf { part ->
                ((part as? JsonObject)?.get("text") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.length ?: 0
            }
            else -> 0
        }
        content + message.toolCalls.orEmpty().sumOf { it.function?.arguments?.length ?: 0 } + 8
    }

    private fun ApiUsage.toUsage() = Usage(
        promptTokens = promptTokens,
        completionTokens = completionTokens,
        cachedTokens = cacheHitTokens ?: promptDetails?.cachedTokens ?: 0,
        reportedCostUsd = cost,
    )

    /** Chiamata singola senza streaming: la usiamo per far descrivere le immagini. */
    suspend fun complete(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ApiMessage>,
        maxTokens: Int? = null,
    ): String = withContext(Dispatchers.IO) {
        val payload = ChatRequest(
            model = model,
            messages = messages,
            stream = false,
            temperature = null,
            maxTokens = maxTokens,
        )
        val tag = currentUsageTag()
        val request = Request.Builder()
            .url(endpoint(baseUrl, "chat/completions"))
            .headers(headers(apiKey))
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA))
            .build()
        val (text, usage) = retrying {
            // Se chi ha chiesto si ferma (la G di NEXUS, lo stop in chat) la chiamata si
            // chiude subito: niente attesa a vuoto e niente risposta pagata e buttata.
            client.newCall(request).await().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw ApiException(errorMessage(response.code, body), response.code)
                }
                val parsed = json.decodeFromString<ChatChunk>(body)
                parsed.error?.let { throw ApiException(it.message ?: "Errore del provider") }
                val choice = parsed.choices.firstOrNull()
                val text = (choice?.message?.content ?: choice?.delta?.content).orEmpty().trim()
                text to parsed.usage?.toUsage()
            }
        }
        meter?.let { recorder ->
            runCatching {
                recorder.record(baseUrl, model, usage ?: Usage.estimate(textLength(messages), text.length), tag)
            }
        }
        text
    }

    /** POST multipart su /audio/transcriptions (Whisper e compatibili). */
    private val warmed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Apre in anticipo il collegamento col provider (DNS, TLS), mentre NEXUS fa
     * la foto: la chiamata vera lo trova pronto. Una richiesta leggera, senza
     * token, al più una volta ogni [WARM_MS]; l'esito non conta.
     */
    fun warmUp(baseUrl: String, apiKey: String) {
        val key = baseUrl.trim().lowercase()
        val now = System.currentTimeMillis()
        val last = warmed[key]
        if (last != null && now - last < WARM_MS) return
        warmed[key] = now
        runCatching {
            val request = Request.Builder().url(endpoint(baseUrl, "models")).headers(headers(apiKey)).get().build()
            client.newCall(request).enqueue(
                object : okhttp3.Callback {
                    override fun onFailure(call: Call, e: IOException) = Unit
                    override fun onResponse(call: Call, response: Response) = response.close()
                },
            )
        }
    }

    /** Una risposta di NEXUS e i suoi tempi, in millisecondi dall'invio. */
    data class Timed(
        val text: String,
        /** Quando è arrivato il primo pezzo di testo (o di ragionamento). */
        val firstMs: Long,
        val totalMs: Long,
        /** Il ragionamento chiesto, per il registro. */
        val thinking: String,
        /** Caratteri di ragionamento ricevuti: se tanti, il modello ha pensato lo stesso. */
        val reasoningChars: Int,
    )

    /**
     * Una risposta in streaming, per NEXUS: [onText] riceve il testo arrivato
     * finora a ogni pezzo, così la mossa può partire prima che la risposta
     * finisca. Con [quick] chiede al modello di pensare poco o niente (vedi
     * [QuickThinking]); se il provider non conosce il parametro, si riprova
     * senza e lo si ricorda.
     */
    suspend fun streamText(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ApiMessage>,
        maxTokens: Int?,
        quick: Boolean,
        onText: (String) -> Unit = {},
    ): Timed {
        val tag = currentUsageTag()
        val knobs = if (quick) QuickThinking.knobs(baseUrl, model) else listOf(ThinkingKnob("normale"))
        var index = if (quick) QuickThinking.start(baseUrl, model).coerceIn(0, knobs.lastIndex) else 0
        var withUsage = true
        var attempts = 0
        while (true) {
            val knob = knobs[index]
            val payload = ChatRequest(
                model = model,
                messages = messages,
                stream = true,
                maxTokens = maxTokens,
                streamOptions = StreamOptions().takeIf { withUsage },
                thinking = knob.thinking,
                reasoning = knob.reasoning,
                reasoningEffort = knob.effort,
            )
            val request = Request.Builder()
                .url(endpoint(baseUrl, "chat/completions"))
                .headers(headers(apiKey, accept = "text/event-stream"))
                .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA))
                .build()
            val started = System.nanoTime()
            val call = client.newCall(request)
            val result: TimedResult = kotlinx.coroutines.coroutineScope {
                // Fermato NEXUS, la chiamata si chiude subito, anche a metà lettura.
                val watcher = launch { try { kotlinx.coroutines.awaitCancellation() } finally { call.cancel() } }
                try {
                    withContext(Dispatchers.IO) {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                return@use TimedResult.Failed(response.code, response.body?.string().orEmpty())
                            }
                            readTimed(response, started, knob.label, onText)
                        }
                    }
                } finally {
                    watcher.cancel()
                }
            }
            if (result is TimedResult.Failed) {
                val code = result.code
                val body = result.body
                when {
                    withUsage && ApiErrors.streamOptionsUnsupported(code, body) -> withUsage = false
                    ApiErrors.transient(code, body) && attempts < MAX_RETRIES -> {
                        attempts++
                        kotlinx.coroutines.delay(1_200L * attempts * attempts)
                    }
                    ApiErrors.transient(code, body) -> throw ApiException(ApiErrors.exhausted(code), code)
                    // Il parametro del ragionamento non piace a questo modello: il prossimo modo.
                    QuickThinking.rejected(code) && !knob.isNone && index < knobs.lastIndex -> {
                        index++
                        QuickThinking.remember(baseUrl, model, index)
                    }
                    else -> throw ApiException(errorMessage(code, body), code)
                }
                continue
            }
            val (timed, usage) = result as TimedResult.Done
            if (quick) QuickThinking.remember(baseUrl, model, index)
            meter?.let { recorder ->
                runCatching {
                    recorder.record(
                        baseUrl,
                        model,
                        usage ?: Usage.estimate(textLength(messages), timed.text.length + timed.reasoningChars),
                        tag,
                    )
                }
            }
            return timed
        }
    }

    /** Legge lo streaming di [streamText]: il testo, i tempi e il conto. */
    private fun readTimed(
        response: okhttp3.Response,
        started: Long,
        thinking: String,
        onText: (String) -> Unit,
    ): TimedResult.Done {
        val source = response.body?.source() ?: throw ApiException("Risposta vuota")
        val text = StringBuilder()
        var reasoning = 0
        var first = -1L
        var usage: Usage? = null
        fun ms() = (System.nanoTime() - started) / 1_000_000
        while (!source.exhausted()) {
            val line = source.readUtf8Line() ?: break
            val data = when {
                line.startsWith("data:") -> line.removePrefix("data:").trim()
                line.startsWith("{") -> line
                else -> continue
            }
            if (data.isEmpty() || data == "[DONE]") continue
            val chunk = runCatching { json.decodeFromString<ChatChunk>(data) }.getOrNull() ?: continue
            chunk.error?.let { throw ApiException(it.message ?: "Errore del provider") }
            chunk.usage?.let { usage = it.toUsage() }
            val choice = chunk.choices.firstOrNull() ?: continue
            val delta = choice.delta
            val thought = delta?.reasoningContent ?: delta?.reasoning
            if (!thought.isNullOrEmpty()) {
                reasoning += thought.length
                if (first < 0) first = ms()
            }
            // Qualche provider manda la risposta intera in "message" anche in streaming.
            val piece = delta?.content ?: choice.message?.content
            if (!piece.isNullOrEmpty()) {
                if (first < 0) first = ms()
                text.append(piece)
                onText(text.toString())
            }
        }
        val total = ms()
        return TimedResult.Done(Timed(text.toString().trim(), if (first < 0) total else first, total, thinking, reasoning), usage)
    }

    private sealed interface TimedResult {
        data class Failed(val code: Int, val body: String) : TimedResult
        data class Done(val timed: Timed, val usage: Usage?) : TimedResult
    }

    suspend fun transcribe(
        baseUrl: String,
        apiKey: String,
        model: String,
        file: File,
        mime: String,
        language: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("response_format", "json")
            .apply { if (!language.isNullOrBlank()) addFormDataPart("language", language) }
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        val request = Request.Builder()
            .url(endpoint(baseUrl, "audio/transcriptions"))
            .header("Authorization", "Bearer $apiKey")
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(errorMessage(response.code, raw))
            runCatching { json.decodeFromString<TranscriptionResponse>(raw).text }
                .getOrDefault(raw)
                .trim()
        }
    }

    /** POST su /images/generations; restituisce i byte delle immagini prodotte. */
    suspend fun generateImage(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String,
        size: String?,
    ): List<ByteArray> = withContext(Dispatchers.IO) {
        val base = ImageRequest(
            model = model,
            prompt = prompt,
            size = size?.takeIf { it.isNotBlank() },
            responseFormat = "b64_json",
        )
        // gpt-image-1 e altri rifiutano response_format: al primo rifiuto
        // riproviamo senza, perché quei modelli restituiscono già base64.
        val images = try {
            retrying { requestImages(baseUrl, apiKey, base).getOrThrow() }
        } catch (error: ApiException) {
            if (error.message?.contains("response_format", true) == true) {
                retrying {
                    requestImages(baseUrl, apiKey, base.copy(responseFormat = null)).getOrThrow()
                }
            } else {
                throw error
            }
        }
        if (images.isEmpty()) throw ApiException("Il provider non ha restituito immagini")
        images.mapNotNull { image ->
            when {
                image.b64Json != null -> runCatching {
                    android.util.Base64.decode(image.b64Json, android.util.Base64.DEFAULT)
                }.getOrNull()

                image.url != null -> download(image.url)
                else -> null
            }
        }
    }

    /** POST su /audio/speech: testo in ingresso, mp3 in uscita. */
    suspend fun speech(
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        text: String,
    ): ByteArray = withContext(Dispatchers.IO) {
        val payload = SpeechRequest(model = model, input = text, voice = voice)
        val request = Request.Builder()
            .url(endpoint(baseUrl, "audio/speech"))
            .headers(headers(apiKey))
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw ApiException(errorMessage(response.code, response.body?.string()))
            }
            response.body?.bytes() ?: throw ApiException("Risposta audio vuota")
        }
    }

    /**
     * Pollinations: una GET il cui percorso è il prompt, e che risponde
     * direttamente con i byte dell'immagine. Niente chiave, niente JSON.
     */
    suspend fun generatePollinations(
        baseUrl: String,
        prompt: String,
        size: String?,
    ): List<ByteArray> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(Pollinations.url(prompt = prompt, size = size, baseUrl = baseUrl))
            .get()
            .build()
        retrying {
        client.newCall(request).execute().use { response ->
            // 402 qui non vuol dire «paga»: vuol dire «stai andando troppo in fretta».
            if (response.code == 402 || response.code == 429) {
                throw ApiException(Pollinations.waitMessage(response.header("Retry-After")))
            }
            if (!response.isSuccessful) {
                throw ApiException(errorMessage(response.code, response.body?.string()))
            }
            val bytes = response.body?.bytes()
            if (bytes == null || bytes.isEmpty()) {
                throw ApiException("Pollinations non ha restituito un'immagine")
            }
            listOf(bytes)
        }
        }
    }

    /**
     * Modifica un'immagine esistente con l'API nativa di Google.
     *
     * Due forme di richiesta, provate in quest'ordine: quella corrente e la
     * precedente. Convivono, e un endpoint che risponde «non esiste» non deve
     * far fallire la modifica.
     */
    suspend fun editImage(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String,
        images: List<GoogleImages.Picture>,
    ): List<ByteArray> = withContext(Dispatchers.IO) {
        val base = GoogleImages.nativeBase(baseUrl)
        val attempts = listOf(
            "$base/interactions" to
                GoogleImages.interactionsBody(model, prompt, images, "image/png"),
            "$base/models/$model:generateContent" to
                GoogleImages.generateContentBody(prompt, images),
        )
        var failure: Exception? = null
        attempts.forEach { (url, body) ->
            val outcome = runCatching { retrying { postForImages(url, apiKey, body) } }
            outcome.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
            outcome.exceptionOrNull()?.let { failure = it as? Exception ?: ApiException(it.message.orEmpty()) }
        }
        throw failure ?: ApiException("Il modello non ha restituito un'immagine")
    }

    private fun postForImages(
        url: String,
        apiKey: String,
        body: JsonObject,
    ): List<ByteArray> {
        val request = Request.Builder()
            .url(url)
            // L'API nativa vuole la chiave in questa intestazione, non in Bearer.
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(errorMessage(response.code, raw), response.code)
            }
            val parsed = runCatching { json.parseToJsonElement(raw) }.getOrNull()
                ?: throw ApiException("Risposta non interpretabile")
            return GoogleImages.extractImages(parsed).mapNotNull { encoded ->
                runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull()
            }
        }
    }


    /**
     * Riprova quando il provider dice che è questione di attesa.
     *
     * Vale per le immagini quanto per la chat: un 503 «high demand» non è un
     * errore da mostrare all'utente, è una coda. Dopo i tentativi previsti si
     * lascia passare l'errore, con un messaggio che dice cosa è successo
     * invece del JSON del provider.
     */
    /** [Call.execute] che si può annullare: annullando la coroutine si chiude anche la connessione. */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resume(response) { response.close() }
                }
            },
        )
    }

    private suspend fun <T> retrying(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (error: ApiException) {
                if (!ApiErrors.transient(error.code, error.message) || attempt >= MAX_RETRIES) {
                    if (ApiErrors.transient(error.code, error.message)) {
                        throw ApiException(ApiErrors.exhausted(error.code), error.code)
                    }
                    throw error
                }
                attempt++
                kotlinx.coroutines.delay(1_200L * attempt * attempt)
            }
        }
    }

    private fun requestImages(
        baseUrl: String,
        apiKey: String,
        payload: ImageRequest,
    ): Result<List<ImageData>> = runCatching {
        val request = Request.Builder()
            .url(endpoint(baseUrl, "images/generations"))
            .headers(headers(apiKey))
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(errorMessage(response.code, raw), response.code)
            }
            json.decodeFromString<ImageResponse>(raw).data
        }
    }

    private fun download(url: String): ByteArray? = runCatching {
        client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
            if (response.isSuccessful) response.body?.bytes() else null
        }
    }.getOrNull()

    suspend fun listModels(baseUrl: String, apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(endpoint(baseUrl, "models"))
            .headers(headers(apiKey))
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(errorMessage(response.code, body))
            json.decodeFromString<ModelsResponse>(body).data
                // Gemini restituisce "models/gemini-3.8-flash": il prefisso
                // non serve a chi legge e non va nel selettore.
                .map { it.id.removePrefix("models/") }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
    }

    private fun headers(apiKey: String, accept: String = "application/json") =
        okhttp3.Headers.Builder().apply {
            add("Content-Type", "application/json")
            add("Accept", accept)
            if (apiKey.isNotBlank()) add("Authorization", "Bearer $apiKey")
        }.build()

    private fun endpoint(baseUrl: String, path: String): String =
        baseUrl.trim().trimEnd('/') + "/" + path

    private fun errorMessage(code: Int, body: String?): String {
        val parsed = body?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { json.decodeFromString<ErrorEnvelope>(raw) }.getOrNull()
                // Google risponde con l'errore dentro un elenco: [{"error": {...}}].
                ?: runCatching { json.decodeFromString<List<ErrorEnvelope>>(raw.trim()).firstOrNull() }.getOrNull()
        }
        val detail = parsed?.error?.message ?: parsed?.message ?: parsed?.detail
            ?: body?.take(200)?.takeIf { it.isNotBlank() }
        val hint = when (code) {
            401, 403 -> "Chiave API non valida o mancante."
            402 -> "Credito esaurito sul provider."
            404 -> "Modello o endpoint inesistente: controlla base URL e nome del modello."
            429 -> "Troppe richieste: riprova tra poco."
            in 500..599 -> "Il provider ha restituito un errore temporaneo."
            else -> null
        }
        return listOfNotNull("HTTP $code", hint, detail).joinToString(" · ")
    }

    private class PartialToolCall(
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder(),
        var extra: JsonObject? = null,
    )

    private fun StreamEventToolCall(partial: PartialToolCall) = ToolCall(
        id = partial.id.ifBlank { "call_${partial.name}" },
        name = partial.name,
        arguments = partial.arguments.toString(),
        extra = partial.extra,
    )

    private companion object {
        /** Oltre questi non è più una coda: è un servizio che non c'è. */
        const val MAX_RETRIES = 2
        private const val WARM_MS = 45_000L

        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
