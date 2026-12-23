package com.lucio.guzzobot.data.guide

import com.lucio.guzzobot.data.model.AppSettings
import com.lucio.guzzobot.data.model.ModelCapabilities
import com.lucio.guzzobot.data.model.ModelRef
import com.lucio.guzzobot.data.model.ModelSpeed
import com.lucio.guzzobot.data.model.Provider
import com.lucio.guzzobot.data.model.VisionRouting

/** Quale modello guarda lo schermo: serve uno che veda le immagini. */
object GuideSeats {

    /** Tutti i modelli configurati che vedono le immagini, dai provider pronti. */
    fun candidates(settings: AppSettings, ready: (Provider) -> Boolean): List<ModelRef> =
        settings.providers
            .filter { !it.imageOnly && ready(it) }
            .flatMap { provider ->
                provider.models.filter { ModelCapabilities.seesImages(it) }.map { ModelRef(provider.id, it) }
            }

    /**
     * La scelta dell'utente se è ancora valida; altrimenti il modello della
     * chat se vede le immagini, altrimenti il primo che le vede, preferendo
     * lo stesso provider.
     */
    fun pick(settings: AppSettings, ready: (Provider) -> Boolean): ModelRef? {
        val all = candidates(settings, ready)
        settings.guideRef?.takeIf { it in all }?.let { return it }
        val active = ModelRef(settings.activeProviderId, settings.activeModel)
        // NEXUS aspetta il modello a ogni passo: senza una scelta dell'utente, uno
        // che ragiona a lungo si lascia alla chat e si prende uno svelto.
        if (active in all && ModelSpeed.of(active.model) != ModelSpeed.SLOW) return active
        val fast = all.sortedByDescending { it.providerId == settings.activeProviderId }
            .firstOrNull { ModelSpeed.of(it.model) == ModelSpeed.FAST }
        fast?.let { return it }
        if (active in all) return active
        return VisionRouting.pick(settings.providers.filter { !it.imageOnly }, settings.activeProviderId, ready)
    }
}
