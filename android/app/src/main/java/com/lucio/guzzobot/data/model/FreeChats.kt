package com.lucio.guzzobot.data.model

/**
 * Le chat ufficiali gratuite, da aprire così come sono.
 *
 * GUZZOBOT non parla con loro al posto dell'utente: le apre nella loro pagina
 * (una scheda del browser dentro l'app), dove valgono le loro regole e il loro
 * account. Usarle da dietro, fingendosi il loro sito, vorrebbe dire aggirarne
 * le protezioni e i termini: si romperebbe a ogni loro aggiornamento e
 * metterebbe a rischio gli account. Così invece resta legittimo e stabile.
 */
data class FreeChat(
    val id: String,
    val name: String,
    /** Chi la fa: basta il nome, è la cosa che si riconosce. */
    val maker: String,
    val url: String,
)

object FreeChats {
    val all: List<FreeChat> = listOf(
        FreeChat("deepseek", "DeepSeek", "DeepSeek", "https://chat.deepseek.com"),
        FreeChat("qwen", "Qwen Chat", "Alibaba", "https://chat.qwen.ai"),
        FreeChat("kimi", "Kimi", "Moonshot AI", "https://www.kimi.com"),
        FreeChat("glm", "Z.ai (GLM)", "Zhipu", "https://chat.z.ai"),
        FreeChat("lechat", "Le Chat", "Mistral AI", "https://chat.mistral.ai"),
        FreeChat("chatgpt", "ChatGPT", "OpenAI", "https://chatgpt.com"),
        FreeChat("gemini", "Gemini", "Google", "https://gemini.google.com"),
        FreeChat("copilot", "Copilot", "Microsoft", "https://copilot.microsoft.com"),
    )
}
