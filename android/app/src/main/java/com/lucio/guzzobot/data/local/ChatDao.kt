package com.lucio.guzzobot.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun conversation(id: Long): ConversationEntity?

    @Insert
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Query("UPDATE conversations SET title = :title WHERE id = :id")
    suspend fun renameConversation(id: Long, title: String)

    @Query("UPDATE conversations SET updatedAt = :at WHERE id = :id")
    suspend fun touchConversation(id: Long, at: Long)

    @Query("UPDATE conversations SET providerId = :providerId, model = :model WHERE id = :id")
    suspend fun setConversationModel(id: Long, providerId: String, model: String)

    @Query("UPDATE conversations SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE conversations SET skillId = :skillId WHERE id = :id")
    suspend fun setSkill(id: Long, skillId: String?)

    @Query("UPDATE conversations SET projectId = :projectId WHERE id = :id")
    suspend fun setProject(id: Long, projectId: Long?)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("DELETE FROM conversations")
    suspend fun deleteAllConversations()

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY id ASC")
    fun observeMessages(id: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY id ASC")
    suspend fun messages(id: Long): List<MessageEntity>

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessage(id: Long)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND id >= :fromId")
    suspend fun deleteMessagesFrom(conversationId: Long, fromId: Long)

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :id")
    suspend fun messageCount(id: Long): Int

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun message(id: Long): MessageEntity?

    @Query("UPDATE messages SET verification = :value WHERE id = :id")
    suspend fun setVerification(id: Long, value: String?)
}

@Dao
interface ProjectDao {

    @Query("SELECT * FROM projects ORDER BY name COLLATE NOCASE")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity): Long

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE conversations SET projectId = NULL WHERE projectId = :id")
    suspend fun detachConversations(id: Long)
}

@Dao
interface TaskDao {

    @Query("SELECT * FROM tasks ORDER BY id DESC")
    fun observeTasks(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun task(id: Long): ScheduledTaskEntity?

    @Query("SELECT * FROM tasks WHERE enabled = 1")
    suspend fun enabledTasks(): List<ScheduledTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: ScheduledTaskEntity): Long

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE tasks SET lastRunAt = :at, lastOutcome = :outcome WHERE id = :id")
    suspend fun recordRun(id: Long, at: Long, outcome: String)
}

@Dao
interface ArtifactDao {

    @Query("SELECT * FROM artifacts ORDER BY createdAt DESC LIMIT 400")
    fun observeArtifacts(): Flow<List<ArtifactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(artifact: ArtifactEntity): Long

    @Query("DELETE FROM artifacts WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM artifacts")
    suspend fun deleteAll()
}

@Dao
interface UsageDao {

    @Insert
    suspend fun insert(row: UsageEntity): Long

    @Query("SELECT COALESCE(SUM(costUsd), 0) FROM usage_log WHERE at >= :from")
    fun observeSpentSince(from: Long): Flow<Double>

    @Query("SELECT COALESCE(SUM(costUsd), 0) FROM usage_log WHERE at >= :from")
    suspend fun spentSince(from: Long): Double

    @Query("SELECT COALESCE(SUM(costUsd), 0) FROM usage_log WHERE conversationId = :id")
    fun observeConversationSpend(id: Long): Flow<Double>

    @Query(
        "SELECT vendor, model, COUNT(*) AS calls, SUM(promptTokens + completionTokens) AS tokens, " +
            "SUM(costUsd) AS costUsd, SUM(CASE WHEN costUsd IS NULL THEN 1 ELSE 0 END) AS unknown " +
            "FROM usage_log WHERE at >= :from GROUP BY vendor, model ORDER BY COALESCE(SUM(costUsd), 0) DESC",
    )
    fun observeByModel(from: Long): Flow<List<ModelSpend>>

    @Query("SELECT * FROM usage_log ORDER BY at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<UsageEntity>>

    @Query("DELETE FROM usage_log")
    suspend fun clear()
}
