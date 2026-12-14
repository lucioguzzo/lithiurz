package com.lucio.guzzobot.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Le chiavi API restano solo su questo dispositivo, in SharedPreferences cifrate
 * con una chiave custodita dal Keystore hardware di Android. Non lasciano il
 * telefono se non nella chiamata diretta al provider scelto.
 */
class SecretStore(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(open(context))

    private val revision = MutableStateFlow(0)

    /** Cambia ogni volta che una chiave viene salvata o rimossa. */
    val changes: StateFlow<Int> = revision

    fun apiKey(providerId: String): String = prefs.getString(key(providerId), "").orEmpty()

    fun hasKey(providerId: String): Boolean = apiKey(providerId).isNotBlank()

    fun setApiKey(providerId: String, value: String) {
        prefs.edit().apply {
            if (value.isBlank()) remove(key(providerId)) else putString(key(providerId), value.trim())
        }.apply()
        revision.value = revision.value + 1
    }

    private fun key(providerId: String) = "api_key_$providerId"

    companion object {
        private const val FILE = "guzzobot_secure_keys"

        /** Dove finiscono le chiavi finché il Keystore del telefono non funziona. */
        internal const val FALLBACK = "guzzobot_keys_fallback"

        private const val ATTEMPTS = 3

        /**
         * Il file cifrato, se il Keystore collabora. Non deve mai far cadere
         * l'app: su certi telefoni il Keystore fallisce mentre crea la chiave
         * («Memory allocation failed», codice -41), a volte di passaggio, a
         * volte di continuo.
         *
         * 1. Si riprova qualche volta: spesso è un errore momentaneo.
         * 2. Se il file esiste ma non si decifra più (dopo certi ripristini o
         *    aggiornamenti di sistema) lo si butta e si riparte senza chiavi.
         * 3. Se il Keystore proprio non va, le chiavi stanno in preferenze
         *    normali: private dell'app come tutto il resto dei suoi dati, ma
         *    non cifrate. Meglio di un'app che non si apre più. Appena il
         *    Keystore torna a funzionare passano nel file cifrato.
         */
        internal fun open(
            context: Context,
            encrypted: (Context) -> SharedPreferences = ::encrypted,
            pause: (Long) -> Unit = Thread::sleep,
        ): SharedPreferences {
            val plain = context.getSharedPreferences(FALLBACK, Context.MODE_PRIVATE)
            val secure = attempt(context, encrypted, pause)
                ?: run {
                    context.deleteSharedPreferences(FILE)
                    attempt(context, encrypted, pause)
                }
                ?: return plain
            val waiting = plain.all.filterValues { it is String }
            if (waiting.isNotEmpty()) {
                val moved = secure.edit().apply {
                    waiting.forEach { (key, value) -> putString(key, value as String) }
                }.commit()
                if (moved) plain.edit().clear().commit()
            }
            return secure
        }

        private fun attempt(
            context: Context,
            encrypted: (Context) -> SharedPreferences,
            pause: (Long) -> Unit,
        ): SharedPreferences? {
            repeat(ATTEMPTS) { index ->
                runCatching { return encrypted(context) }
                if (index < ATTEMPTS - 1) pause(150L * (index + 1))
            }
            return null
        }

        private fun encrypted(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}
