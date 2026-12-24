package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey val conversationId: String,
    val text: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "outbox_queue")
data class PendingOutboxEntity(
    @PrimaryKey val clientMessageId: String,
    val conversationId: String,
    val messageType: String,
    val text: String,
    val ciphertextJson: String? = null,
    val replyToMessageId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val retryCount: Int = 0,
)

@Entity(tableName = "cached_conversations")
data class CachedConversationEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String,
    val lastPreview: String,
    val lastActivityAt: String,
    val unreadCount: Int,
    val pinned: Boolean,
    val archived: Boolean,
    val muted: Boolean,
    val favorite: Boolean,
    val locked: Boolean,
    val encrypted: Boolean,
)

@Dao
interface LocalCacheDao {
    @Query("SELECT * FROM drafts WHERE conversationId = :conversationId")
    suspend fun getDraft(conversationId: String): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveDraft(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE conversationId = :conversationId")
    suspend fun clearDraft(conversationId: String)

    @Query("SELECT * FROM outbox_queue ORDER BY createdAt ASC")
    fun observeOutbox(): Flow<List<PendingOutboxEntity>>

    @Query("SELECT * FROM outbox_queue ORDER BY createdAt ASC")
    suspend fun getOutboxSnapshot(): List<PendingOutboxEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueOutbox(item: PendingOutboxEntity)

    @Query("DELETE FROM outbox_queue WHERE clientMessageId = :clientMessageId")
    suspend fun removeOutbox(clientMessageId: String)

    @Query("SELECT * FROM cached_conversations ORDER BY pinned DESC, lastActivityAt DESC")
    fun observeCachedConversations(): Flow<List<CachedConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(items: List<CachedConversationEntity>)

    @Query("DELETE FROM cached_conversations")
    suspend fun clearConversations()
}

@Database(
    entities = [DraftEntity::class, PendingOutboxEntity::class, CachedConversationEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun localCacheDao(): LocalCacheDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "digital_local_cache.db",
            ).build().also { instance = it }
        }
    }
}
