package com.lucio.guzzobot.data.council

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Il JSON dentro la risposta di un modello.
 *
 * Gli si chiede «solo JSON» e spesso arriva lo stesso fra tre apici, o con
 * una frase davanti. Si prende il primo oggetto completo che si trova: se
 * non ce n'è uno valido, null, e chi chiama ripiega sul testo.
 */
object JsonBlock {
    fun extract(text: String, json: Json): JsonObject? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return runCatching {
                            json.parseToJsonElement(text.substring(start, index + 1)).jsonObject
                        }.getOrNull()
                    }
                }
            }
        }
        return null
    }
}
