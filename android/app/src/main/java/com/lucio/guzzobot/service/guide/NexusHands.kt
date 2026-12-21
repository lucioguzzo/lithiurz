package com.lucio.guzzobot.service.guide

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Le mani di NEXUS: il servizio di accessibilità che tocca, scrive e scorre.
 *
 * Non ascolta gli eventi e non legge lo schermo per conto suo: resta fermo
 * finché NEXUS, avviato dall'utente, non gli chiede una mossa. Il contenuto
 * delle finestre lo guarda solo per trovare il campo in cui scrivere.
 */
class NexusHands : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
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

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /**
     * Scrive nel campo che ha il fuoco (o nel primo campo modificabile che
     * trova) e, se richiesto, preme invio sulla tastiera.
     */
    fun type(text: String, submit: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: firstEditable(root)
            ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val written = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (written && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return written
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
        private const val MAX_DEPTH = 40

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
