package com.lucio.guzzobot

import android.app.Activity
import android.os.Bundle
import com.lucio.guzzobot.data.mcp.OAuthInbox

/**
 * Riceve il ritorno dal browser dopo l'autorizzazione di un connettore, o
 * dopo l'accesso a OpenRouter.
 *
 * Non mostra niente e non resta: deposita l'indirizzo nella cassetta e si
 * chiude subito, lasciando riemergere la schermata da cui si era partiti.
 */
class OAuthRedirectActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent?.data
        // «Torna a GUZZOBOT» dalla pagina dell'accesso a OpenRouter: non porta
        // nessun codice (quello è già arrivato all'app), serve solo a rientrare.
        if (data != null && data.getQueryParameter("back") == null) OAuthInbox.deliver(data.toString())
        finish()
    }
}
