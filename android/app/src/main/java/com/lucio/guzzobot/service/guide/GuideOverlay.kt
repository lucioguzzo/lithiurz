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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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

/** A che punto è la guida: si legge dal colore dell'anello attorno alla bolla. */
enum class GuideStatus { IDLE, LISTENING, THINKING, SPEAKING }

data class GuideUi(
    val status: GuideStatus = GuideStatus.IDLE,
    /** La riga accanto alla bolla: cosa sta succedendo, o cosa si è sentito. */
    val caption: String = "",
    val marks: List<Mark> = emptyList(),
    /** La misura dello schermo catturato, in pixel: i segni ci si riferiscono. */
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
)

/**
 * Le due finestre che la guida mette sopra le altre app: la bolla, che si
 * tocca e si trascina, e un velo che non intercetta niente su cui si
 * disegnano i segni.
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
) {
    private val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val owner = OverlayOwner()

    private val _ui = MutableStateFlow(GuideUi())
    val ui: StateFlow<GuideUi> = _ui

    private var bubble: View? = null
    private var veil: View? = null
    private var input: View? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams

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
    }

    /** Prima di fotografare lo schermo la guida si toglie di mezzo, altrimenti fotografa sé stessa. */
    fun hide() {
        bubble?.visibility = View.INVISIBLE
        veil?.visibility = View.INVISIBLE
    }

    fun reveal() {
        bubble?.visibility = View.VISIBLE
        veil?.visibility = View.VISIBLE
    }

    fun remove() {
        closeText()
        listOfNotNull(bubble, veil).forEach { runCatching { windows.removeViewImmediate(it) } }
        bubble = null
        veil = null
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
                    GuideStatus.IDLE -> drawCircle(
                        Brush.linearGradient(listOf(GuideOverlay.LIME, GuideOverlay.MINT, GuideOverlay.CYAN)),
                        radius = radius - 6.dp.toPx(),
                        style = Stroke(ring),
                    )
                }
            }
            GBotMark(size = 40.dp, nodes = 0, antenna = false)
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
        // La didascalia come un sottotitolo: in basso, o in alto se i segni sono in basso.
        if (ui.caption.isNotBlank()) {
            val low = ui.marks.any { it.centerY > 0.7f }
            Text(
                text = ui.caption,
                color = Color.White,
                fontSize = 15.sp,
                maxLines = 4,
                modifier = Modifier
                    .align(if (low) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 72.dp)
                    .widthIn(max = 420.dp)
                    .background(GuideOverlay.INK, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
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
