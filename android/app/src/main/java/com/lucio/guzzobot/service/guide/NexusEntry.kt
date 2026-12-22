package com.lucio.guzzobot.service.guide

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.lucio.guzzobot.R

/**
 * Le strade per accendere NEXUS senza aprire GUZZOBOT: la scorciatoia
 * dell'icona dell'app, un'icona tutta sua sulla schermata Home e il riquadro
 * nella tendina delle impostazioni rapide.
 */
object NexusEntry {
    private const val SHORTCUT_ID = "nexus"

    private fun shortcut(context: Context): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, SHORTCUT_ID)
            .setShortLabel(context.getString(R.string.guide_title))
            .setLongLabel(context.getString(R.string.nexus_shortcut_long))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_nexus_shortcut))
            .setIntent(NexusLaunchActivity.intent(context))
            .build()

    /** Tenendo premuta l'icona di GUZZOBOT compare «NEXUS». */
    fun publish(context: Context) {
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut(context)) }
    }

    val canPin: (Context) -> Boolean = { ShortcutManagerCompat.isRequestPinShortcutSupported(it) }

    /** Chiede al launcher di mettere l'icona di NEXUS sulla schermata Home. */
    fun pin(context: Context): Boolean =
        runCatching { ShortcutManagerCompat.requestPinShortcut(context, shortcut(context), null) }.getOrDefault(false)

    /** Android 13+: il sistema propone di aggiungere il riquadro con un tocco. */
    val canAskTile: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun askTile(context: Context, onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return onResult(false)
        val bar = context.getSystemService(StatusBarManager::class.java) ?: return onResult(false)
        runCatching {
            bar.requestAddTileService(
                ComponentName(context, NexusTileService::class.java),
                context.getString(R.string.guide_title),
                Icon.createWithResource(context, R.drawable.ic_nexus_tile),
                context.mainExecutor,
            ) { result ->
                onResult(
                    result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                        result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED,
                )
            }
        }.onFailure { onResult(false) }
    }
}
