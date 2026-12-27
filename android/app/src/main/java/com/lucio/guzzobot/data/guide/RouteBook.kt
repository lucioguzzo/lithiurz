package com.lucio.guzzobot.data.guide

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.Normalizer

/** Un passo di una strada ricordata: abbastanza per ritrovare l'elemento per nome. */
@Serializable
data class RouteStep(
    val type: String,
    val label: String = "",
    val text: String = "",
    val app: String = "",
    val direction: String = "",
    val submit: Boolean = false,
)

@Serializable
data class Route(
    val key: String,
    val goal: String,
    val steps: List<RouteStep>,
    val uses: Int = 0,
    val savedAt: Long = 0,
)

/**
 * Le strade che NEXUS ricorda: quando un compito riesce, la sequenza delle
 * mosse si salva sotto la richiesta. La volta dopo, alla stessa richiesta, la
 * si rifà subito ritrovando ogni elemento per nome, e il modello si chiama una
 * volta sola alla fine, per controllare (o prima, se un elemento non c'è più).
 *
 * Non si ricordano strade con mosse delicate (inviare, pagare, eliminare…),
 * né con tocchi senza un nome da ritrovare o disegni.
 */
class RouteBook(private val file: File?, private val json: Json = Json { ignoreUnknownKeys = true }) {

    private val routes = ArrayList<Route>()

    init {
        file?.takeIf { it.exists() }?.let { f ->
            runCatching { routes += json.decodeFromString(ListSerializer(Route.serializer()), f.readText()) }
        }
    }

    val count: Int get() = synchronized(routes) { routes.size }

    fun find(goal: String): Route? {
        val key = key(goal)
        if (key.isEmpty()) return null
        return synchronized(routes) { routes.firstOrNull { it.key == key } }
    }

    /** Salva (o aggiorna) la strada di un compito riuscito; false se non si può rifare da sola. */
    fun save(goal: String, actions: List<GuideAction>, now: Long = System.currentTimeMillis()): Boolean {
        val key = key(goal)
        if (key.isEmpty() || actions.isEmpty() || actions.size > MAX_STEPS) return false
        val steps = actions.map { stepOf(it) ?: return false }
        synchronized(routes) {
            val old = routes.indexOfFirst { it.key == key }
            val uses = if (old >= 0) routes[old].uses else 0
            if (old >= 0) routes.removeAt(old)
            routes.add(0, Route(key, goal.trim(), steps, uses, now))
            while (routes.size > MAX_ROUTES) routes.removeAt(routes.lastIndex)
        }
        persist()
        return true
    }

    fun used(route: Route) {
        synchronized(routes) {
            val i = routes.indexOfFirst { it.key == route.key }
            if (i >= 0) routes[i] = routes[i].copy(uses = routes[i].uses + 1)
        }
        persist()
    }

    fun forget(goal: String) {
        val key = key(goal)
        synchronized(routes) { routes.removeAll { it.key == key } }
        persist()
    }

    fun clear() {
        synchronized(routes) { routes.clear() }
        persist()
    }

    private fun persist() {
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val copy = synchronized(routes) { routes.toList() }
            f.writeText(json.encodeToString(ListSerializer(Route.serializer()), copy))
        }
    }

    companion object {
        const val MAX_STEPS = 20
        private const val MAX_ROUTES = 60

        @Volatile
        private var shared: RouteBook? = null

        fun get(context: Context): RouteBook = shared ?: synchronized(this) {
            shared ?: RouteBook(File(context.filesDir, "nexus/routes.json")).also { shared = it }
        }

        private val fillers = listOf(
            "nexus", "per favore", "per piacere", "puoi", "potresti", "riesci a", "mi", "per me", "ti prego",
            "please", "can you", "could you",
        )

        /** La richiesta ridotta all'osso: minuscole, senza accenti, punteggiatura e cortesie. */
        fun key(goal: String): String {
            var t = Normalizer.normalize(goal.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("""\p{M}+"""), "")
                .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
                .trim()
            fillers.forEach { f -> t = t.replace(Regex("""(^| )${Regex.escape(f)}( |$)"""), " ").trim() }
            return t.replace(Regex("""\s+"""), " ")
        }

        fun stepOf(a: GuideAction): RouteStep? {
            if (a.type != ActType.TYPE && a.type != ActType.SCROLL && Sensitive.matches(a.label)) return null
            return when (a.type) {
                ActType.TAP, ActType.LONG_PRESS -> a.label.takeIf { it.trim().length >= 2 }
                    ?.let { RouteStep(a.type.name, label = it) }
                ActType.TYPE -> RouteStep(a.type.name, label = a.label, text = a.text, submit = a.submit)
                ActType.SCROLL -> RouteStep(a.type.name, direction = a.direction)
                ActType.OPEN_APP -> RouteStep(a.type.name, app = a.app)
                ActType.BACK, ActType.HOME, ActType.APP_DRAWER, ActType.WAIT -> RouteStep(a.type.name)
                ActType.DRAW -> null
            }
        }

        fun actionOf(step: RouteStep): GuideAction? {
            val type = runCatching { ActType.valueOf(step.type) }.getOrNull() ?: return null
            return GuideAction(type, text = step.text, direction = step.direction.ifBlank { "down" }, app = step.app, submit = step.submit, label = step.label)
        }
    }
}
