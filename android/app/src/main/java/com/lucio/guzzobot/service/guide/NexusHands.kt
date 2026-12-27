package com.lucio.guzzobot.service.guide

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.lucio.guzzobot.data.guide.ScreenElement
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Le mani di NEXUS: il servizio di accessibilità che tocca, scrive e scorre.
 *
 * Non ascolta gli eventi e non legge lo schermo per conto suo: resta fermo
 * finché NEXUS, avviato dall'utente, non gli chiede una mossa o l'elenco
 * degli elementi visibili, nell'istante in cui fotografa lo schermo.
 */
class NexusHands : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        HandsKeeper.seen(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    /** Com'è andata l'ultima foto dello schermo presa da qui. */
    enum class Shot { OK, PROTECTED, FAILED }

    @Volatile
    var lastShot: Shot = Shot.OK
        private set

    /**
     * La foto dello schermo presa dall'accessibilità (Android 11 e seguenti):
     * niente richiesta di condivisione dello schermo a ogni avvio, ed è ciò che
     * permette di avviare NEXUS da un'icona o dalla tendina senza aprire l'app.
     * Le schermate protette (banche, password) non si fotografano.
     */
    suspend fun screenshot(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            lastShot = Shot.FAILED
            return null
        }
        repeat(2) { attempt ->
            val (bitmap, error) = shootOnce()
            if (bitmap != null) {
                lastShot = Shot.OK
                return bitmap
            }
            when (error) {
                ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> {
                    lastShot = Shot.PROTECTED
                    return null
                }
                // Android concede una foto ogni terzo di secondo circa: si aspetta e si riprova.
                ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> if (attempt == 0) kotlinx.coroutines.delay(SHOT_GAP_MS)
                else -> {
                    lastShot = Shot.FAILED
                    return null
                }
            }
        }
        lastShot = Shot.FAILED
        return null
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private suspend fun shootOnce(): Pair<Bitmap?, Int> = suspendCancellableCoroutine { cont ->
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val buffer = result.hardwareBuffer
                        // La foto arriva in memoria grafica: la si copia per poterci disegnare sopra i numeri.
                        val bitmap = runCatching {
                            Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                        }.getOrNull()
                        buffer.close()
                        if (cont.isActive) cont.resume(bitmap to if (bitmap == null) -1 else 0)
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(null to errorCode)
                    }
                },
            )
        }.onFailure { if (cont.isActive) cont.resume(null to -1) }
    }

    /** Gli elementi visibili, numerati, e i nodi che li rappresentano. */
    class Snapshot(val elements: List<ScreenElement>, val nodes: Map<Int, AccessibilityNodeInfo>)

    /**
     * Legge la finestra in primo piano: pulsanti, campi, interruttori e testi
     * visibili, con il loro riquadro. I campi password non dicono il contenuto.
     */
    fun snapshot(width: Int, height: Int): Snapshot {
        val root = rootInActiveWindow ?: return Snapshot(emptyList(), emptyMap())
        if (width <= 0 || height <= 0) return Snapshot(emptyList(), emptyMap())
        val found = ArrayList<Pair<Candidate, AccessibilityNodeInfo>>()
        walk(root, 0, width, height, found)
        // Troppi elementi costano e confondono: prima si lasciano i testi semplici.
        val kept = if (found.size <= MAX_ELEMENTS) {
            found
        } else {
            val interactive = found.filter { it.first.interactive }
            if (interactive.size >= MAX_ELEMENTS) {
                interactive.take(MAX_ELEMENTS)
            } else {
                val room = MAX_ELEMENTS - interactive.size
                val texts = found.filter { !it.first.interactive }.take(room).toSet()
                found.filter { it.first.interactive || it in texts }
            }
        }
        val elements = ArrayList<ScreenElement>(kept.size)
        val nodes = HashMap<Int, AccessibilityNodeInfo>(kept.size)
        kept.forEachIndexed { index, (c, node) ->
            val id = index + 1
            elements += ScreenElement(
                id = id,
                role = c.role,
                label = c.label,
                left = c.bounds.left / width.toFloat(),
                top = c.bounds.top / height.toFloat(),
                right = c.bounds.right / width.toFloat(),
                bottom = c.bounds.bottom / height.toFloat(),
            )
            nodes[id] = node
        }
        return Snapshot(elements, nodes)
    }

    private data class Candidate(val role: String, val label: String, val bounds: Rect, val interactive: Boolean)

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int,
        width: Int,
        height: Int,
        out: MutableList<Pair<Candidate, AccessibilityNodeInfo>>,
    ) {
        if (!node.isVisibleToUser || depth > MAX_DEPTH || out.size > MAX_SCAN) return
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.intersect(0, 0, width, height)) return
        val interactive = node.isClickable || node.isLongClickable || node.isEditable || node.isCheckable
        val own = ownText(node)
        val small = bounds.width() < MIN_SIDE_PX || bounds.height() < MIN_SIDE_PX
        val huge = bounds.width() * bounds.height() > width * height * 0.85f
        if (!small && !huge && (interactive || (own.isNotEmpty() && node.childCount == 0))) {
            val label = own.ifEmpty { if (interactive) childText(node) else "" }
            val role = when {
                node.isEditable -> "campo"
                node.isCheckable -> if (node.isChecked) "interruttore acceso" else "interruttore spento"
                interactive -> "pulsante"
                else -> "testo"
            }
            // Un figlio con lo stesso riquadro del genitore già preso non aggiunge niente.
            if (out.none { it.first.bounds == bounds }) {
                out += Candidate(role, label, Rect(bounds), interactive) to node
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            walk(child, depth + 1, width, height, out)
        }
    }

    private fun ownText(node: AccessibilityNodeInfo): String {
        val raw = when {
            node.isPassword -> "••••"
            node.isEditable -> listOfNotNull(
                node.hintText?.toString()?.takeIf { it.isNotBlank() },
                node.text?.toString()?.takeIf { it.isNotBlank() && it != node.hintText?.toString() }?.let { "= $it" },
            ).joinToString(" ")
            else -> node.text?.toString()?.takeIf { it.isNotBlank() } ?: node.contentDescription?.toString().orEmpty()
        }
        return clean(raw)
    }

    /** Il nome di un pulsante senza testo proprio: i primi testi dentro. */
    private fun childText(node: AccessibilityNodeInfo, depth: Int = 0, found: MutableList<String> = ArrayList()): String {
        if (depth > 3 || found.size >= 2) return found.joinToString(" · ")
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (!child.isVisibleToUser) continue
            val text = clean(child.text?.toString() ?: child.contentDescription?.toString().orEmpty())
            if (text.isNotEmpty()) found += text else childText(child, depth + 1, found)
            if (found.size >= 2) break
        }
        return found.joinToString(" · ").take(MAX_LABEL)
    }

    private fun clean(text: String) = text.replace(Regex("""\s+"""), " ").trim().take(MAX_LABEL)

    /**
     * Com'è andata una scrittura: [written] se il campo ha preso il testo, e
     * [actual] quello che c'è davvero nel campo quando non coincide (alcune app
     * aggiungono caratteri, un'estensione, un numero).
     */
    data class Typed(val written: Boolean, val actual: String? = null) {
        val ok: Boolean get() = written && actual == null
    }

    /** Scrive direttamente in un campo indicato (dall'elenco), senza dover toccare prima. */
    fun typeInto(node: AccessibilityNodeInfo, text: String, submit: Boolean): Typed {
        if (!node.refresh() || !node.isEditable) return Typed(false)
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return fill(node, text, submit)
    }

    /**
     * Scrive e rilegge. Se nel campo non c'è esattamente il testo, ci riprova
     * svuotandolo prima, poi selezionando tutto e incollando; se ancora non
     * torna, dice cosa c'è nel campo, così il modello lo sa invece di credere
     * che sia andata.
     */
    private fun fill(field: AccessibilityNodeInfo, text: String, submit: Boolean): Typed {
        fun set(value: String) = field.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) },
        )
        fun current(): String? = if (field.refresh() && !field.isPassword) field.text?.toString() else null
        fun matches(): Boolean = current()?.let { it.trim() == text.trim() } ?: true
        if (!set(text)) return Typed(false)
        if (!matches()) {
            set("")
            set(text)
        }
        if (!matches()) paste(field, text)
        val actual = current()?.takeIf { it.trim() != text.trim() }
        if (actual == null && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return Typed(true, actual)
    }

    /** Ultimo tentativo: seleziona tutto il campo e incolla il testo dagli appunti. */
    private fun paste(field: AccessibilityNodeInfo, text: String) {
        val length = field.text?.length ?: 0
        val clipboard = getSystemService(android.content.ClipboardManager::class.java) ?: return
        runCatching { clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NEXUS", text)) }.onFailure { return }
        field.performAction(
            AccessibilityNodeInfo.ACTION_SET_SELECTION,
            Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, length)
            },
        )
        field.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    /** Un clic «da accessibilità»: serve se il tocco col dito non è riuscito a partire. */
    fun click(node: AccessibilityNodeInfo): Boolean {
        if (!node.refresh()) return false
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 4) {
            if (current.isClickable) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            current = current.parent
            hops++
        }
        return false
    }

    /** Un tocco (o una pressione lunga) nel punto dato, in pixel dello schermo. */
    suspend fun tap(x: Float, y: Float, long: Boolean = false): Boolean {
        val path = Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }
        return gesture(path, if (long) LONG_PRESS_MS else TAP_MS)
    }

    suspend fun swipe(fromX: Float, fromY: Float, toX: Float, toY: Float): Boolean {
        val path = Path().apply {
            moveTo(fromX.coerceAtLeast(0f), fromY.coerceAtLeast(0f))
            lineTo(toX.coerceAtLeast(0f), toY.coerceAtLeast(0f))
        }
        return gesture(path, SWIPE_MS)
    }

    /**
     * Trascina il dito lungo ogni tratto, uno dopo l'altro: disegnare su una
     * tela, spostare un oggetto o un cursore, firmare. La velocità dipende dalla
     * lunghezza, così le app di disegno vedono un tratto e non un salto.
     */
    suspend fun draw(strokes: List<List<Pair<Float, Float>>>): Boolean {
        var all = true
        for (stroke in strokes) {
            if (stroke.size < 2) continue
            val path = Path().apply {
                moveTo(stroke[0].first.coerceAtLeast(0f), stroke[0].second.coerceAtLeast(0f))
                stroke.drop(1).forEach { (x, y) -> lineTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }
            }
            val length = stroke.zipWithNext { a, b -> kotlin.math.hypot(b.first - a.first, b.second - a.second) }.sum()
            val duration = (length / DRAW_PX_PER_MS).toLong().coerceIn(DRAW_MIN_MS, DRAW_MAX_MS)
            if (!gesture(path, duration)) all = false
            delay(DRAW_GAP_MS)
        }
        return all
    }

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /**
     * Scrive nel campo che ha il fuoco (o nel primo campo modificabile che
     * trova) e, se richiesto, preme invio sulla tastiera.
     */
    fun type(text: String, submit: Boolean): Typed {
        val root = rootInActiveWindow ?: return Typed(false)
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: firstEditable(root)
            ?: return Typed(false)
        return fill(field, text, submit)
    }

    private fun firstEditable(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (node.isEditable && node.isVisibleToUser) return node
        if (depth > MAX_DEPTH) return null
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            firstEditable(child, depth + 1)?.let { return it }
        }
        return null
    }

    private suspend fun gesture(path: Path, duration: Long): Boolean = suspendCancellableCoroutine { done ->
        val stroke = GestureDescription.StrokeDescription(path, 0, duration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val sent = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (done.isActive) done.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (done.isActive) done.resume(false)
                }
            },
            null,
        )
        if (!sent && done.isActive) done.resume(false)
    }

    companion object {
        private const val TAP_MS = 60L
        private const val LONG_PRESS_MS = 750L
        private const val SWIPE_MS = 380L
        private const val DRAW_PX_PER_MS = 1.5f
        private const val DRAW_MIN_MS = 120L
        private const val DRAW_MAX_MS = 3_000L
        private const val DRAW_GAP_MS = 60L
        private const val MAX_DEPTH = 40
        private const val MAX_ELEMENTS = 60
        private const val MAX_SCAN = 400
        private const val MAX_LABEL = 40
        private const val MIN_SIDE_PX = 8
        private const val SHOT_GAP_MS = 400L

        /** Può fotografare lo schermo da sé: acceso, collegato e su Android 11 o seguenti. */
        val canShoot: Boolean
            get() = instance != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        /** Il servizio acceso e collegato, se l'utente l'ha attivato in Accessibilità. */
        @Volatile
        var instance: NexusHands? = null
            private set

        /** Se l'utente l'ha attivato nelle impostazioni (anche prima che il sistema lo colleghi). */
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val me = ComponentName(context, NexusHands::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
