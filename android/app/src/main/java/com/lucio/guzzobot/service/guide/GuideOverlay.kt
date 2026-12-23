package com.lucio.guzzobot.service.guide

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import com.lucio.guzzobot.R
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.lucio.guzzobot.data.guide.Mark
import com.lucio.guzzobot.data.guide.MarkShape
import com.lucio.guzzobot.ui.components.GBotMark
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** A che punto è NEXUS: si legge dal colore dell'anello attorno alla G. */
enum class GuideStatus { IDLE, LISTENING, THINKING, SPEAKING, ACTING }

data class GuideUi(
    val status: GuideStatus = GuideStatus.IDLE,
    /** Il testo del pop-up: la risposta, cosa sta succedendo, o cosa si è sentito. */
    val caption: String = "",
    /** La mossa che aspetta il sì dell'utente, già detta a parole. */
    val pending: String? = null,
    /** La mossa in attesa è delicata (soldi, messaggi, cancellazioni). */
    val sensitive: Boolean = false,
    /** I secondi che mancano a una mossa delicata in autonomia; null se si aspetta il sì. */
    val countdown: Int? = null,
    /** La riga piccola in fondo al pop-up: il passo, come fermarlo. */
    val note: String = "",
    /** Il microfono resta aperto anche mentre NEXUS lavora: l'ascolto continuo. */
    val ear: Boolean = false,
    /** Quello che sta sentendo adesso, prima che la frase finisca. */
    val hearing: String = "",
    val marks: List<Mark> = emptyList(),
    /** La misura dello schermo catturato, in pixel: i segni ci si riferiscono. */
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    /** Il passo del compito: si vede sulla G mentre NEXUS lavora in silenzio. */
    val step: Int = 0,
)

/**
 * Le finestre che NEXUS mette sopra le altre app: la G, che si tocca e si
 * trascina; il pop-up che si apre accanto alla G con le risposte scritte e i
 * pulsanti per confermare una mossa; un velo che non intercetta niente su cui
 * si disegnano i segni.
 *
 * Il velo è trasparente al tocco e ha opacità 0,8: da Android 12 una finestra
 * sopra le altre più opaca di così blocca i tocchi diretti all'app sotto, e
 * la guida deve indicare, non impedire.
 */
class GuideOverlay(
    private val context: Context,
    private val onTap: () -> Unit,
    private val onLongPress: () -> Unit,
    private val onOutsideTouch: () -> Unit,
    private val onConfirm: () -> Unit = {},
    private val onDecline: () -> Unit = {},
    private val onCloseCard: () -> Unit = {},
) {
    private val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val owner = OverlayOwner()

    private val _ui = MutableStateFlow(GuideUi())
    val ui: StateFlow<GuideUi> = _ui

    private var bubble: View? = null
    private var veil: View? = null
    private var input: View? = null
    private var card: View? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var cardParams: WindowManager.LayoutParams

    /** Da che parte si apre il pop-up rispetto alla G: serve all'animazione. */
    private val cardSide = androidx.compose.runtime.mutableStateOf(TransformOrigin(1f, 0f))

    fun update(change: (GuideUi) -> GuideUi) = _ui.update(change)

    fun show() {
        if (bubble != null) return
        owner.start()
        veil = host(touchable = false).also { view ->
            (view as FrameLayout).addView(compose { Veil(_ui) })
            windows.addView(view, veilParams())
        }
        bubbleParams = bubbleParams()
        bubble = host(touchable = true).also { view ->
            (view as FrameLayout).addView(compose { Bubble(_ui) })
            windows.addView(view, bubbleParams)
        }
        cardParams = cardParams()
        card = host(touchable = false).also { view ->
            (view as FrameLayout).addView(
                compose { NexusCard(_ui, cardSide.value, onConfirm, onDecline, onCloseCard) },
            )
            // Il pop-up cresce col testo: a ogni cambio di misura lo si rimette accanto alla G.
            view.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if (bottom - top != oldBottom - oldTop) view.post { placeCard() }
            }
            windows.addView(view, cardParams)
        }
        placeCard()
    }

    /**
     * Mette il pop-up accanto alla G: dal lato dove c'è più spazio, allineato
     * in alto se la G sta nella metà alta dello schermo, in basso altrimenti.
     */
    private fun placeCard() {
        val view = card ?: return
        val metrics = context.resources.displayMetrics
        val gap = (6 * metrics.density).roundToInt()
        val margin = (8 * metrics.density).roundToInt()
        val size = (BUBBLE_DP * metrics.density).roundToInt()
        val onRight = bubbleParams.x + size / 2 > metrics.widthPixels / 2
        val low = bubbleParams.y + size / 2 > metrics.heightPixels / 2
        val width = cardParams.width
        cardParams.x = if (onRight) {
            (bubbleParams.x - width - gap).coerceAtLeast(margin)
        } else {
            (bubbleParams.x + size + gap).coerceAtMost((metrics.widthPixels - width - margin).coerceAtLeast(margin))
        }
        val height = view.height
        cardParams.y = if (low) bubbleParams.y + size - height else bubbleParams.y
        cardParams.y = cardParams.y.coerceIn(margin, (metrics.heightPixels - height - margin).coerceAtLeast(margin))
        cardSide.value = TransformOrigin(if (onRight) 1f else 0f, if (low) 1f else 0f)
        runCatching { windows.updateViewLayout(view, cardParams) }
    }

    /**
     * Mentre NEXUS tocca al posto dell'utente, la G e il pop-up diventano
     * trasparenti e non toccabili: il tocco deve arrivare all'app sotto, e
     * Android 12+ blocca i tocchi che attraversano finestre opache.
     */
    fun passThrough(on: Boolean) {
        listOfNotNull(bubble to bubbleParams, card?.let { it to cardParams }).forEach { (view, params) ->
            if (view == null) return@forEach
            params.alpha = if (on) 0f else 1f
            params.flags = if (on) {
                params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            } else {
                params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            }
            runCatching { windows.updateViewLayout(view, params) }
        }
    }

    /** Prima di fotografare lo schermo la guida si toglie di mezzo, altrimenti fotografa sé stessa. */
    fun hide() {
        listOfNotNull(bubble, veil, card).forEach { it.visibility = View.INVISIBLE }
    }

    fun reveal() {
        listOfNotNull(bubble, veil, card).forEach { it.visibility = View.VISIBLE }
    }

    fun remove() {
        closeText()
        listOfNotNull(bubble, veil, card).forEach { runCatching { windows.removeViewImmediate(it) } }
        bubble = null
        veil = null
        card = null
        owner.stop()
    }

    /**
     * La domanda scritta, per i telefoni che non sanno ascoltare o per quando
     * parlare non si può. È l'unica finestra della guida che prende il
     * fuoco: serve la tastiera.
     */
    fun askText(hint: String, onSend: (String) -> Unit) {
        if (input != null) return
        val params = baseParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        ).apply {
            gravity = Gravity.BOTTOM
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        input = host(touchable = false).also { view ->
            (view as FrameLayout).addView(
                compose {
                    TextAsk(
                        hint = hint,
                        onSend = { text ->
                            closeText()
                            if (text.isNotBlank()) onSend(text.trim())
                        },
                        onClose = ::closeText,
                    )
                },
            )
            windows.addView(view, params)
        }
    }

    fun closeText() {
        input?.let { runCatching { windows.removeViewImmediate(it) } }
        input = null
    }

    private fun compose(content: @Composable () -> Unit): ComposeView =
        ComposeView(context).apply { setContent(content) }

    /**
     * Il contenitore di ogni finestra: porta con sé il ciclo di vita che
     * Compose si aspetta di trovare. Quello della bolla gestisce anche i
     * tocchi, in coordinate dello schermo: la finestra si sposta sotto il dito
     * mentre la si trascina, e le coordinate locali impazzirebbero.
     */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private fun host(touchable: Boolean): View = (if (touchable) BubbleHost() else FrameLayout(context)).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
    }

    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private inner class BubbleHost : FrameLayout(context) {
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var longFired = false
        private val longPress = Runnable {
            longFired = true
            onLongPress()
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                // Un tocco fuori dalla bolla: «ho toccato quello che mi hai indicato».
                MotionEvent.ACTION_OUTSIDE -> onOutsideTouch()
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = bubbleParams.x
                    startY = bubbleParams.y
                    dragging = false
                    longFired = false
                    postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && !longFired && dx * dx + dy * dy > slop * slop) {
                        dragging = true
                        removeCallbacks(longPress)
                    }
                    if (dragging) {
                        val metrics = context.resources.displayMetrics
                        bubbleParams.x = (startX + dx.roundToInt()).coerceIn(0, (metrics.widthPixels - width).coerceAtLeast(0))
                        bubbleParams.y = (startY + dy.roundToInt()).coerceIn(0, (metrics.heightPixels - height).coerceAtLeast(0))
                        runCatching { windows.updateViewLayout(this, bubbleParams) }
                        placeCard()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPress)
                    if (!dragging && !longFired) onTap()
                }
                MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
            }
            return true
        }
    }

    private fun baseParams(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun veilParams() = baseParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        alpha = MAX_PASS_THROUGH_ALPHA
    }

    private fun cardParams() = baseParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        val metrics = context.resources.displayMetrics
        width = minOf(
            (CARD_DP * metrics.density).roundToInt(),
            metrics.widthPixels - ((BUBBLE_DP + 24) * metrics.density).roundToInt(),
        )
    }

    private fun bubbleParams() = baseParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        val metrics = context.resources.displayMetrics
        x = (metrics.widthPixels - 76 * metrics.density).roundToInt()
        y = (metrics.heightPixels * 0.45f).roundToInt()
    }

    companion object {
        /** Il massimo che Android 12+ lascia passare ai tocchi diretti all'app sotto. */
        const val MAX_PASS_THROUGH_ALPHA = 0.8f
        private const val BUBBLE_DP = 68
        private const val CARD_DP = 320
        val LIME = Color(0xFFB6FF29)
        val MINT = Color(0xFF6EF094)
        val CYAN = Color(0xFF25E0FF)
        val INK = Color(0xF20E1512)
        val ALERT = Color(0xFFFF5A5F)
    }
}

/** Il ciclo di vita minimo che Compose vuole per disegnare fuori da un'activity. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        if (registry.currentState != Lifecycle.State.INITIALIZED) return
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        if (registry.currentState == Lifecycle.State.INITIALIZED || registry.currentState == Lifecycle.State.DESTROYED) return
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}

@Composable
private fun Bubble(state: StateFlow<GuideUi>) {
    val ui by state.collectAsState()
    val transition = rememberInfiniteTransition(label = "bolla")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse",
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "spin",
    )
    run {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(68.dp),
        ) {
            Canvas(modifier = Modifier.size(68.dp)) {
                val radius = size.minDimension / 2f
                drawCircle(GuideOverlay.INK, radius = radius - 6.dp.toPx())
                val ring = 3.dp.toPx()
                when (ui.status) {
                    GuideStatus.LISTENING -> {
                        drawCircle(
                            GuideOverlay.ALERT.copy(alpha = 0.55f * (1f - pulse)),
                            radius = radius - 6.dp.toPx() + 6.dp.toPx() * pulse,
                            style = Stroke(ring),
                        )
                        drawCircle(GuideOverlay.ALERT, radius = radius - 6.dp.toPx(), style = Stroke(ring))
                    }
                    GuideStatus.THINKING -> drawArc(
                        brush = Brush.sweepGradient(listOf(GuideOverlay.LIME, GuideOverlay.CYAN, GuideOverlay.LIME)),
                        startAngle = spin,
                        sweepAngle = 250f,
                        useCenter = false,
                        topLeft = Offset(6.dp.toPx(), 6.dp.toPx()),
                        size = Size(size.width - 12.dp.toPx(), size.height - 12.dp.toPx()),
                        style = Stroke(ring, cap = StrokeCap.Round),
                    )
                    GuideStatus.SPEAKING -> drawCircle(
                        GuideOverlay.CYAN.copy(alpha = 0.6f + 0.4f * (1f - pulse)),
                        radius = radius - 6.dp.toPx(),
                        style = Stroke(ring),
                    )
                    GuideStatus.ACTING -> {
                        drawCircle(
                            GuideOverlay.LIME.copy(alpha = 0.5f * (1f - pulse)),
                            radius = radius - 6.dp.toPx() + 6.dp.toPx() * pulse,
                            style = Stroke(ring),
                        )
                        drawCircle(GuideOverlay.LIME, radius = radius - 6.dp.toPx(), style = Stroke(ring))
                    }
                    GuideStatus.IDLE -> drawCircle(
                        Brush.linearGradient(listOf(GuideOverlay.LIME, GuideOverlay.MINT, GuideOverlay.CYAN)),
                        radius = radius - 6.dp.toPx(),
                        style = Stroke(ring),
                    )
                }
            }
            GBotMark(size = 40.dp, nodes = 0, antenna = false)
            // Il numero del passo: in silenzio è l'unico segno di dove è arrivato.
            if (ui.step > 0 && (ui.status == GuideStatus.THINKING || ui.status == GuideStatus.ACTING)) {
                Text(
                    text = ui.step.toString(),
                    color = GuideOverlay.INK,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 4.dp, end = 4.dp)
                        .background(GuideOverlay.LIME, CircleShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            // Il puntino rosso: NEXUS ti sta ascoltando anche mentre lavora.
            if (ui.ear && ui.status != GuideStatus.LISTENING) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 7.dp, end = 7.dp)
                        .size(11.dp)
                        .background(GuideOverlay.INK, CircleShape)
                        .padding(2.dp)
                        .background(GuideOverlay.ALERT.copy(alpha = 0.6f + 0.4f * (1f - pulse)), CircleShape),
                )
            }
        }
    }
}

/** Il pop-up accanto alla G: le risposte scritte, più veloci della voce. */
@Composable
internal fun NexusCard(
    state: StateFlow<GuideUi>,
    origin: TransformOrigin,
    onConfirm: () -> Unit,
    onDecline: () -> Unit,
    onClose: () -> Unit,
) {
    val ui by state.collectAsState()
    val visible = ui.caption.isNotBlank() || ui.pending != null || ui.hearing.isNotBlank()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)) + scaleIn(tween(180), initialScale = 0.6f, transformOrigin = origin),
        exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.6f, transformOrigin = origin),
    ) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GuideOverlay.INK, shape)
                .border(1.dp, Brush.linearGradient(listOf(GuideOverlay.LIME, GuideOverlay.CYAN)), shape)
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when (ui.status) {
                    GuideStatus.LISTENING -> GuideOverlay.ALERT
                    GuideStatus.THINKING, GuideStatus.SPEAKING -> GuideOverlay.CYAN
                    GuideStatus.ACTING, GuideStatus.IDLE -> GuideOverlay.LIME
                }
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(dot, CircleShape),
                )
                Text(
                    text = "NEXUS",
                    color = GuideOverlay.LIME,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(letterSpacing = 2.sp),
                    modifier = Modifier.padding(start = 7.dp),
                )
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clickable(onClick = onClose)
                        .padding(6.dp)
                        .size(16.dp),
                )
            }
            if (ui.caption.isNotBlank()) {
                Text(
                    text = ui.caption,
                    color = Color.White,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier
                        .padding(top = 2.dp, end = 8.dp)
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
            ui.pending?.let { move ->
                val seconds = ui.countdown
                Text(
                    text = when {
                        seconds != null -> "→ " + stringResource(R.string.nexus_in_seconds, move, seconds)
                        ui.sensitive -> stringResource(R.string.nexus_sensitive) + "\n→ " + move
                        else -> "→ $move"
                    },
                    color = if (ui.sensitive) GuideOverlay.ALERT else GuideOverlay.CYAN,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, end = 8.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Button(
                        onClick = onConfirm,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.sensitive) GuideOverlay.ALERT else GuideOverlay.LIME,
                            contentColor = Color(0xFF0E1512),
                        ),
                    ) {
                        Text(
                            stringResource(if (seconds != null) R.string.nexus_now else R.string.nexus_do_it),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    TextButton(onClick = onDecline) {
                        Text(
                            stringResource(if (seconds != null) R.string.nexus_cancel else R.string.nexus_ill_do),
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
                if (ui.ear && seconds == null) {
                    Text(
                        text = stringResource(R.string.nexus_say_yes),
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
            if (ui.hearing.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp, end = 8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(GuideOverlay.ALERT, CircleShape),
                    )
                    Text(
                        text = ui.hearing,
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 13.sp,
                        fontStyle = FontStyle.Italic,
                        maxLines = 2,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            if (ui.note.isNotBlank()) {
                Text(
                    text = ui.note,
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, end = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun TextAsk(hint: String, onSend: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(10.dp)
            .background(GuideOverlay.INK, RoundedCornerShape(18.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Outlined.Close, contentDescription = null, tint = Color.White)
        }
        TextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(hint, color = Color.White.copy(alpha = 0.6f)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend(text) }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = GuideOverlay.CYAN,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus),
        )
        IconButton(onClick = { onSend(text) }) {
            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = GuideOverlay.CYAN)
        }
    }
}

/** Il velo dei segni: cerchi che pulsano, riquadri, frecce ed etichette. */
@Composable
private fun Veil(state: StateFlow<GuideUi>) {
    val ui by state.collectAsState()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val transition = rememberInfiniteTransition(label = "segni")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse",
    )
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionOnScreen() },
    ) {
        if (ui.marks.isEmpty() || ui.screenWidth == 0) return@Box
        val w = ui.screenWidth.toFloat()
        val h = ui.screenHeight.toFloat()
        fun px(mark: Mark): Rect4 = Rect4(
            mark.left * w - origin.x,
            mark.top * h - origin.y,
            mark.right * w - origin.x,
            mark.bottom * h - origin.y,
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            ui.marks.forEach { mark -> drawMark(mark.shape, px(mark), pulse) }
        }
        ui.marks.filter { it.text.isNotBlank() }.forEach { mark ->
            val r = px(mark)
            val above = r.top > h * 0.12f
            val x = with(density) { (r.left.coerceIn(8f, w - 180.dp.toPx())).roundToInt() }
            val y = with(density) { if (above) (r.top - 34.dp.toPx()).roundToInt() else (r.bottom + 8.dp.toPx()).roundToInt() }
            Text(
                text = mark.text,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .offset { IntOffset(x, y) }
                    .background(GuideOverlay.INK, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

private data class Rect4(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val cx get() = (left + right) / 2f
    val cy get() = (top + bottom) / 2f
    val w get() = right - left
    val h get() = bottom - top
}

private fun DrawScope.drawMark(shape: MarkShape, r: Rect4, pulse: Float) {
    val stroke = 4.dp.toPx()
    val glow = Stroke(stroke * 3f)
    val gradient = Brush.linearGradient(
        listOf(GuideOverlay.LIME, GuideOverlay.CYAN),
        start = Offset(r.left, r.top),
        end = Offset(r.right, r.bottom),
    )
    when (shape) {
        MarkShape.CIRCLE -> {
            val radius = maxOf(r.w, r.h) / 2f * 1.18f + 6.dp.toPx()
            drawCircle(GuideOverlay.CYAN.copy(alpha = 0.18f), radius, Offset(r.cx, r.cy), style = glow)
            drawCircle(gradient, radius, Offset(r.cx, r.cy), style = Stroke(stroke))
            drawCircle(
                GuideOverlay.CYAN.copy(alpha = 0.7f * (1f - pulse)),
                radius + 14.dp.toPx() * pulse,
                Offset(r.cx, r.cy),
                style = Stroke(stroke * 0.6f),
            )
        }
        MarkShape.BOX -> {
            val pad = 6.dp.toPx()
            val topLeft = Offset(r.left - pad, r.top - pad)
            val size = Size(r.w + 2 * pad, r.h + 2 * pad)
            val corner = CornerRadius(12.dp.toPx())
            drawRoundRect(GuideOverlay.CYAN.copy(alpha = 0.18f), topLeft, size, corner, style = glow)
            drawRoundRect(gradient, topLeft, size, corner, style = Stroke(stroke))
        }
        MarkShape.ARROW -> {
            val target = Offset(r.cx, r.cy)
            // La freccia arriva dal lato dove c'è più spazio.
            val fromLeft = r.cx > this.size.width / 2f
            val fromAbove = r.cy > this.size.height / 2f
            val distance = 120.dp.toPx() + 10.dp.toPx() * pulse
            val start = Offset(
                target.x + if (fromLeft) -distance else distance,
                target.y + if (fromAbove) -distance else distance,
            )
            val angle = atan2(target.y - start.y, target.x - start.x)
            val inset = maxOf(r.w, r.h) / 2f + 4.dp.toPx()
            val tip = Offset(target.x - cos(angle) * inset, target.y - sin(angle) * inset)
            drawLine(GuideOverlay.CYAN.copy(alpha = 0.2f), start, tip, stroke * 3f, StrokeCap.Round)
            drawLine(gradient, start, tip, stroke, StrokeCap.Round)
            val head = 16.dp.toPx()
            val path = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(tip.x - cos(angle - 0.5f) * head, tip.y - sin(angle - 0.5f) * head)
                lineTo(tip.x - cos(angle + 0.5f) * head, tip.y - sin(angle + 0.5f) * head)
                close()
            }
            drawPath(path, GuideOverlay.CYAN)
            drawCircle(GuideOverlay.LIME, 5.dp.toPx(), target)
        }
        MarkShape.LABEL -> drawCircle(GuideOverlay.LIME, 6.dp.toPx(), Offset(r.cx, r.cy))
    }
}
