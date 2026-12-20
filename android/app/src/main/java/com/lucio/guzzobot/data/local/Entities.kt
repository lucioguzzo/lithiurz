package com.lucio.guzzobot.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lucio.guzzobot.data.model.Attachment

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val providerId: String,
    val model: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** Le conversazioni fissate restano in cima al pannello. */
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
    /** Progetto a cui appartiene, se assegnata. */
    val projectId: Long? = null,
    /** Competenza applicata a questa conversazione, se scelta. */
    val skillId: String? = null,
)

/** Un raccoglitore di conversazioni. */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("conversationId")],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String,
    val content: String,
    val reasoning: String? = null,
    val model: String? = null,
    @ColumnInfo(defaultValue = "0") val isError: Boolean = false,
    /** Allegati del messaggio, serializzati in JSON da [AttachmentConverter]. */
    val attachments: List<Attachment> = emptyList(),
    /** Chiamate agli strumenti chieste dal modello, in JSON (messaggi assistant). */
    val toolCalls: String? = null,
    /** A quale chiamata risponde il messaggio (messaggi con ruolo "tool"). */
    val toolCallId: String? = null,
    /** Nome dello strumento, per mostrarlo nell'elenco delle attività. */
    val toolName: String? = null,
    val createdAt: Long,
    /** Quanto è costata la risposta in dollari; null se il prezzo non è noto. */
    val costUsd: Double? = null,
    /** I token della risposta, entrata più uscita: 0 se non contati. */
    @ColumnInfo(defaultValue = "0") val tokens: Long = 0,
    /** Il verdetto del Consiglio, in JSON, se la risposta viene da lì. */
    val council: String? = null,
    /** La verifica «Non fidarti di me», in JSON, se è stata fatta. */
    val verification: String? = null,
)

/** Un compito che GUZZOBOT esegue da solo a intervalli. */
@Entity(tableName = "tasks")
data class ScheduledTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val goal: String,
    /** Ogni quante ore ripeterlo: WorkManager non scende sotto i 15 minuti. */
    val everyHours: Int = 24,
    /** Senza nessuno che approvi, di norma il compito legge e riferisce soltanto. */
    val mayWrite: Boolean = false,
    val enabled: Boolean = true,
    val lastRunAt: Long? = null,
    val lastOutcome: String? = null,
)

/** Qualcosa che GUZZOBOT ha prodotto: un file, un'immagine, un audio, una pull request. */
@Entity(tableName = "artifacts")
data class ArtifactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long?,
    /** image, audio, file, pull_request. */
    val kind: String,
    val name: String,
    /**
     * Dove si trova: un percorso assoluto per i file dell'app, "ws:<percorso>"
     * per quelli dell'area di lavoro locale, un indirizzo https per GitHub.
     */
    val location: String,
    val detail: String? = null,
    val createdAt: Long,
)

/**
 * Una riga del registro delle spese: una chiamata a un modello.
 *
 * Sta fuori dai messaggi apposta: cancellare una conversazione non deve
 * cancellare quello che è costata, altrimenti il budget del mese mentirebbe.
 */
@Entity(tableName = "usage_log", indices = [Index("at")])
data class UsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val vendor: String,
    val model: String,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long = 0,
    val costUsd: Double?,
    val estimated: Boolean = false,
    val conversationId: Long? = null,
    val kind: String,
)

/** Quanto si è speso con un modello in un periodo. */
data class ModelSpend(
    val vendor: String,
    val model: String,
    val calls: Int,
    val tokens: Long,
    val costUsd: Double?,
    val unknown: Int,
)
