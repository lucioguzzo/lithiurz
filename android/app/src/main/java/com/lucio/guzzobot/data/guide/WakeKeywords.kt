package com.lucio.guzzobot.data.guide

/**
 * La parola «Nexus» per il riconoscitore che ascolta sempre (sherpa-onnx).
 *
 * Il modello è piccolo (3,3 milioni di parametri) e allenato sull'inglese:
 * riconosce sequenze di pezzi di parola, non parole italiane. «Nexus» detto
 * all'italiana lo sente in modi diversi («NECKS US», «NEXT US»…), quindi si
 * elencano le varianti, tutte con la stessa etichetta. Le sequenze sono già
 * divise nei pezzi del vocabolario del modello (bpe.model): sul telefono non
 * c'è il programma che le divide.
 */
object WakeKeywords {

    const val LABEL = "NEXUS"

    val variants = listOf(
        "▁NE X US",
        "▁NE CK S ▁US",
        "▁NEXT ▁US",
        "▁NE K S US",
        "▁NE X IS",
    )

    /** Quanto deve essere sicuro per svegliarsi: più basso, più sensibile (e più falsi allarmi). */
    fun threshold(sensitivity: String): Float = when (sensitivity) {
        "low" -> 0.30f
        "high" -> 0.12f
        else -> 0.20f
    }

    /** Le parole da cercare, nel formato che sherpa-onnx accetta in createStream. */
    fun keywords(sensitivity: String): String {
        val t = threshold(sensitivity)
        return variants.joinToString("/") { "$it :$BOOST #$t @$LABEL" }
    }

    private const val BOOST = 2.0f
}
