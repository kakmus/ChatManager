package com.example.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.ImportantChatStatus
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "reply_logs")
data class ReplyLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val senderName: String,
    val incomingMessage: String,
    val replyMessage: String = "",
    val providerName: String = "",
    val modelId: String = "",
    val status: String,
    val reason: String = "",
    val latencyMs: Long = 0,
    val isSimulated: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "important_chats",
    indices = [Index(value = ["senderKey"])]
)
data class ImportantChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val senderKey: String,
    val timestamp: Long = System.currentTimeMillis(),
    val senderName: String,
    val packageName: String,
    val appLabel: String,
    val category: String,
    val summary: String,
    val originalMessage: String,
    val botReply: String = "",
    val messageCount: Int = 1,
    val status: String = ImportantChatStatus.BARU.name,
    @ColumnInfo(defaultValue = "") val draftText: String = "",
    @ColumnInfo(defaultValue = "0") val draftIsAdminEdited: Boolean = false,
    @ColumnInfo(defaultValue = "") val draftMeta: String = "",
    @ColumnInfo(defaultValue = "") val draftProvider: String = "",
    @ColumnInfo(defaultValue = "") val draftModelId: String = "",
    @ColumnInfo(defaultValue = "0") val draftLatencyMs: Long = 0L,
    @ColumnInfo(defaultValue = "0") val draftUsedBackup: Boolean = false,
    @ColumnInfo(defaultValue = "0") val activeDraftLogId: Long = 0L
)

@Entity(
    tableName = "important_chat_messages",
    indices = [
        Index(value = ["senderKey"]),
        Index(value = ["timestamp"]),
        Index(value = ["senderKey", "dedupeKey"], unique = true)
    ]
)
data class ImportantChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val senderKey: String,
    val packageName: String,
    val senderName: String,
    val text: String,
    val origin: String,
    val isRead: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val dedupeKey: String,
    @ColumnInfo(defaultValue = "0") val isGroup: Boolean = false,
    @ColumnInfo(defaultValue = "") val memberSenderName: String = ""
)

@Entity(
    tableName = "draft_evaluation_logs",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["status"]),
        Index(value = ["chatId"])
    ]
)
data class DraftEvaluationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val chatId: Long = 0L,
    val senderKey: String = "",
    val senderName: String = "",
    val customerMessage: String,
    val originalDraft: String,
    val sentText: String = "",
    val status: String = com.example.model.DraftEvaluationStatus.BELUM_DINILAI.name,
    val modelName: String = "",
    val providerName: String = "",
    val source: String = com.example.model.DraftEvaluationSource.AUTO.name
)

@Dao
interface ReplyLogDao {
    @Query("SELECT * FROM reply_logs ORDER BY timestamp DESC")
    fun getAllLogs(): Flow<List<ReplyLogEntity>>

    @Query("SELECT * FROM reply_logs WHERE id = :id LIMIT 1")
    suspend fun getLogById(id: Long): ReplyLogEntity?

    @Query(
        """
        SELECT * FROM reply_logs
        WHERE senderName = :senderName
          AND packageName = :packageName
          AND status = 'SENT'
          AND isSimulated = 0
          AND timestamp >= :sinceTimestamp
        ORDER BY timestamp DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentSentLogsForSender(
        senderName: String,
        packageName: String,
        sinceTimestamp: Long,
        limit: Int = 5
    ): List<ReplyLogEntity>

    @Query(
        """
        SELECT * FROM reply_logs
        WHERE senderName = :senderName
          AND packageName = :packageName
          AND isSimulated = 0
        ORDER BY timestamp DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentLogsForSender(
        senderName: String,
        packageName: String,
        limit: Int = 6
    ): List<ReplyLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ReplyLogEntity): Long

    @Update
    suspend fun updateLog(log: ReplyLogEntity)

    @Query("DELETE FROM reply_logs WHERE id = :id")
    suspend fun deleteLogById(id: Long)

    @Query("DELETE FROM reply_logs")
    suspend fun clearAllLogs()
}

@Dao
interface ImportantChatDao {
    @Query("SELECT * FROM important_chats ORDER BY timestamp DESC")
    fun getAllImportantChats(): Flow<List<ImportantChatEntity>>

    @Query("SELECT COUNT(*) FROM important_chats WHERE status != 'SELESAI'")
    fun getUnresolvedCount(): Flow<Int>

    @Query("SELECT * FROM important_chats WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ImportantChatEntity?

    @Query(
        """
        SELECT * FROM important_chats
        WHERE senderKey = :senderKey
          AND status != 'SELESAI'
        ORDER BY timestamp DESC
        LIMIT 1
        """
    )
    suspend fun getLatestUnresolvedBySenderKey(senderKey: String): ImportantChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ImportantChatEntity): Long

    @Update
    suspend fun update(entity: ImportantChatEntity)

    @Query("UPDATE important_chats SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Query("UPDATE important_chats SET status = :status WHERE senderKey = :senderKey")
    suspend fun updateStatusBySenderKey(senderKey: String, status: String)

    @Query("SELECT EXISTS(SELECT 1 FROM important_chats WHERE senderKey = :senderKey LIMIT 1)")
    suspend fun existsBySenderKey(senderKey: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM important_chats WHERE senderKey = :senderKey AND status != 'SELESAI' LIMIT 1)")
    suspend fun hasUnresolvedBySenderKey(senderKey: String): Boolean

    @Query("DELETE FROM important_chats WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM important_chats WHERE senderKey = :senderKey")
    suspend fun deleteBySenderKey(senderKey: String)

    @Query(
        """
        UPDATE important_chats
        SET draftText = :draftText,
            draftMeta = :draftMeta,
            draftProvider = :draftProvider,
            draftModelId = :draftModelId,
            draftLatencyMs = :draftLatencyMs,
            draftUsedBackup = :draftUsedBackup,
            activeDraftLogId = :draftLogId,
            draftIsAdminEdited = 0
        WHERE id = :id AND draftIsAdminEdited = 0
        """
    )
    suspend fun saveAutoDraftIfNotEdited(
        id: Long,
        draftText: String,
        draftMeta: String,
        draftProvider: String,
        draftModelId: String,
        draftLatencyMs: Long,
        draftUsedBackup: Boolean,
        draftLogId: Long = 0L
    ): Int

    @Query(
        """
        UPDATE important_chats
        SET draftText = :draftText,
            draftMeta = :draftMeta,
            draftProvider = :draftProvider,
            draftModelId = :draftModelId,
            draftLatencyMs = :draftLatencyMs,
            draftUsedBackup = :draftUsedBackup,
            activeDraftLogId = :draftLogId,
            draftIsAdminEdited = 0
        WHERE id = :id
        """
    )
    suspend fun saveManualGeneratedDraft(
        id: Long,
        draftText: String,
        draftMeta: String,
        draftProvider: String,
        draftModelId: String,
        draftLatencyMs: Long,
        draftUsedBackup: Boolean,
        draftLogId: Long = 0L
    )

    @Query(
        """
        UPDATE important_chats
        SET draftText = :draftText,
            draftIsAdminEdited = :isAdminEdited
        WHERE id = :id
        """
    )
    suspend fun saveAdminDraft(id: Long, draftText: String, isAdminEdited: Boolean)

    @Query(
        """
        UPDATE important_chats
        SET draftText = '',
            draftMeta = '',
            draftProvider = '',
            draftModelId = '',
            draftLatencyMs = 0,
            draftUsedBackup = 0,
            activeDraftLogId = 0,
            draftIsAdminEdited = 0
        WHERE id = :id
        """
    )
    suspend fun clearDraft(id: Long)
}

@Dao
interface ImportantChatMessageDao {
    @Query("SELECT * FROM important_chat_messages ORDER BY timestamp ASC, id ASC")
    fun getAllMessages(): Flow<List<ImportantChatMessageEntity>>

    @Query(
        """
        SELECT * FROM important_chat_messages
        WHERE senderKey = :senderKey
        ORDER BY timestamp ASC, id ASC
        """
    )
    fun getMessagesForSender(senderKey: String): Flow<List<ImportantChatMessageEntity>>

    @Query("SELECT COUNT(*) FROM important_chat_messages WHERE senderKey = :senderKey")
    suspend fun countForSender(senderKey: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(message: ImportantChatMessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(messages: List<ImportantChatMessageEntity>): List<Long>

    @Query("UPDATE important_chat_messages SET isRead = 1 WHERE senderKey = :senderKey AND isRead = 0")
    suspend fun markReadForSender(senderKey: String)

    @Query("DELETE FROM important_chat_messages WHERE senderKey = :senderKey")
    suspend fun deleteForSender(senderKey: String)

    @Query("DELETE FROM important_chat_messages WHERE timestamp < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long): Int
}

@Dao
interface DraftEvaluationLogDao {
    @Query("SELECT * FROM draft_evaluation_logs ORDER BY timestamp DESC, id DESC")
    fun getAllLogs(): Flow<List<DraftEvaluationLogEntity>>

    @Query("SELECT * FROM draft_evaluation_logs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DraftEvaluationLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: DraftEvaluationLogEntity): Long

    @Query("UPDATE draft_evaluation_logs SET status = 'SALAH' WHERE id = :id")
    suspend fun markWrong(id: Long): Int

    @Query(
        """
        UPDATE draft_evaluation_logs
        SET status = 'DIBUAT_ULANG'
        WHERE id = :id
          AND status != 'SALAH'
          AND status != 'BENAR'
          AND status != 'PERBAIKAN'
        """
    )
    suspend fun markRegeneratedIfAllowed(id: Long): Int

    @Query(
        """
        UPDATE draft_evaluation_logs
        SET sentText = :sentText,
            status = CASE WHEN status = 'SALAH' THEN 'SALAH' ELSE :newStatus END
        WHERE id = :id
        """
    )
    suspend fun recordSent(id: Long, sentText: String, newStatus: String): Int

    @Query(
        """
        UPDATE draft_evaluation_logs
        SET sentText = :sentText
        WHERE id = :id
        """
    )
    suspend fun recordRedirectedTextOnly(id: Long, sentText: String): Int

    @Query("DELETE FROM draft_evaluation_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM draft_evaluation_logs")
    suspend fun clearAll()
}

@Database(
    entities = [
        ReplyLogEntity::class,
        ImportantChatEntity::class,
        ImportantChatMessageEntity::class,
        DraftEvaluationLogEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun replyLogDao(): ReplyLogDao
    abstract fun importantChatDao(): ImportantChatDao
    abstract fun importantChatMessageDao(): ImportantChatMessageDao
    abstract fun draftEvaluationLogDao(): DraftEvaluationLogDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `important_chats` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `senderKey` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appLabel` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `originalMessage` TEXT NOT NULL,
                        `botReply` TEXT NOT NULL,
                        `messageCount` INTEGER NOT NULL,
                        `status` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_important_chats_senderKey` ON `important_chats` (`senderKey`)"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `important_chat_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `senderKey` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `origin` TEXT NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `dedupeKey` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey` ON `important_chat_messages` (`senderKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_important_chat_messages_timestamp` ON `important_chat_messages` (`timestamp`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey_dedupeKey` ON `important_chat_messages` (`senderKey`, `dedupeKey`)"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `important_chat_messages` ADD COLUMN `isGroup` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `important_chat_messages` ADD COLUMN `memberSenderName` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `important_chats` ADD COLUMN `draftText` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `important_chats` ADD COLUMN `draftIsAdminEdited` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `important_chats` ADD COLUMN `draftMeta` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `important_chats` ADD COLUMN `draftProvider` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `important_chats` ADD COLUMN `draftModelId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `important_chats` ADD COLUMN `draftLatencyMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `important_chats` ADD COLUMN `draftUsedBackup` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `important_chats` ADD COLUMN `activeDraftLogId` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `draft_evaluation_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `chatId` INTEGER NOT NULL,
                        `senderKey` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `customerMessage` TEXT NOT NULL,
                        `originalDraft` TEXT NOT NULL,
                        `sentText` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `source` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_draft_evaluation_logs_timestamp` ON `draft_evaluation_logs` (`timestamp`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_draft_evaluation_logs_status` ON `draft_evaluation_logs` (`status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_draft_evaluation_logs_chatId` ON `draft_evaluation_logs` (`chatId`)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "balasai_logs.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { instance = it }
            }
        }
    }
}

class ReplyLogRepository(private val dao: ReplyLogDao) {
    val allLogs: Flow<List<ReplyLogEntity>> = dao.getAllLogs()

    suspend fun getById(id: Long): ReplyLogEntity? = dao.getLogById(id)

    suspend fun getRecentSentForSender(
        senderName: String,
        packageName: String,
        windowMs: Long = CONVERSATION_MEMORY_WINDOW_MS,
        limit: Int = CONVERSATION_MEMORY_LIMIT,
        nowMs: Long = System.currentTimeMillis()
    ): List<ReplyLogEntity> = dao.getRecentSentLogsForSender(
        senderName = senderName,
        packageName = packageName,
        sinceTimestamp = nowMs - windowMs,
        limit = limit
    )

    suspend fun getRecentForSender(
        senderName: String,
        packageName: String,
        limit: Int = 6
    ): List<ReplyLogEntity> = dao.getRecentLogsForSender(
        senderName = senderName,
        packageName = packageName,
        limit = limit
    )

    suspend fun insert(log: ReplyLogEntity): Long = dao.insertLog(log)

    suspend fun update(log: ReplyLogEntity) = dao.updateLog(log)

    suspend fun deleteById(id: Long) = dao.deleteLogById(id)

    suspend fun clearAll() = dao.clearAllLogs()

    companion object {
        const val CONVERSATION_MEMORY_WINDOW_MS = 30 * 60 * 1000L
        const val CONVERSATION_MEMORY_LIMIT = 5
    }
}
