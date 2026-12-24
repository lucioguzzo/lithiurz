package com.lucio.guzzobot

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.lucio.guzzobot.service.guide.HandsKeeper
import com.lucio.guzzobot.service.guide.NexusHands
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HandsKeeperTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val me get() = ComponentName(context, NexusHands::class.java).flattenToString()
    private val other = "com.altra.app/.Servizio"

    private fun services() = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()

    @Test
    fun `mai attivato dall utente non si accende da solo`() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        assertFalse(HandsKeeper.restore(context))
        assertFalse(services().contains(me))
    }

    @Test
    fun `spento da Android si riaccende col permesso, senza toccare gli altri servizi`() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "$other:$me")
        assertTrue(HandsKeeper.restore(context))
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, other)
        assertTrue(HandsKeeper.restore(context))
        assertTrue(services().split(':').containsAll(listOf(other, me)))
    }

    @Test
    fun `senza permesso resta spento`() {
        shadowOf(context as Application).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        HandsKeeper.seen(context)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, other)
        assertFalse(HandsKeeper.restore(context))
    }
}
