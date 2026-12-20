package com.lucio.guzzobot.data.guide

import com.lucio.guzzobot.data.model.AppSettings
import com.lucio.guzzobot.data.model.ModelCapabilities
import com.lucio.guzzobot.data.model.ModelRef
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
        if (active in all) return active
        return VisionRouting.pick(settings.providers.filter { !it.imageOnly }, settings.activeProviderId, ready)
    }
}
