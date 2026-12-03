package com.studyguard.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * 【边做边学 · Stage 4 知识点 1：Room ORM 本地 SQLite 数据库】
 *
 * 相比 DataStore（适合存几个开关配置），Room 底层是完整的 SQLite 关系型数据库：
 * - `@Entity` 对应数据库里的一张表（Table）；
 * - `@Dao`（Data Access Object）写 SQL 查询语句，甚至可以直接返回 `Flow<List<...>>`——
 *   一旦后台拦截了一条违规记录插入数据库，前台「作业记录」页面不用手动刷新就会自动跳出新记录！
 *
 * 【隐私铁律】：本数据库仅在「弟弟作业专注模式」开启期间写入会话与事件，妈妈日常使用期间 0 写入！
 */
@Entity(tableName = "study_sessions")
data class StudySessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val startEpochMs: Long,
    val endEpochMs: Long? = null,           // null 表示当前仍在作业模式中
    val triggerSource: String,              // 如："妈妈手动开启" / "快捷磁贴开启" / "晚间打开豆包自动守护"
    val doubaoActiveSeconds: Long = 0L,     // 弟弟实际在「豆包」前台亮屏停留秒数
    val blockedCount: Int = 0,              // 试图偷开其他非白名单 App 被拦次数
    val slackingCount: Int = 0              // 豆包内部逛发现/娱乐触发提醒次数
)

@Entity(
    tableName = "guard_events",
    indices = [Index(value = ["sessionId"])]
)
data class GuardEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long,
    val timestampEpochMs: Long,
    val eventType: String,                  // BLOCK_APP | DOUBAO_SLACK | TAMPER_BLOCK | TEMP_UNLOCK
    val detail: String                      // 如："拦截打开「抖音」"
)

/**
 * 一对多关联查询模型：把一次作业会话（父表）和它期间发生的所有拦截明细（子表）打包查出来
 */
data class SessionWithEvents(
    @Embedded val session: StudySessionEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "sessionId"
    )
    val events: List<GuardEventEntity>
)

@Dao
interface StudySessionDao {

    @Insert
    suspend fun insertSession(session: StudySessionEntity): Long

    @Insert
    suspend fun insertEvent(event: GuardEventEntity): Long

    @Query("UPDATE study_sessions SET endEpochMs = :endMs WHERE id = :sessionId AND endEpochMs IS NULL")
    suspend fun closeSession(sessionId: Long, endMs: Long)

    @Query("UPDATE study_sessions SET endEpochMs = :endMs WHERE endEpochMs IS NULL")
    suspend fun closeAllOpenSessions(endMs: Long)

    @Query("UPDATE study_sessions SET doubaoActiveSeconds = doubaoActiveSeconds + :deltaSec WHERE id = :sessionId")
    suspend fun addDoubaoActiveSeconds(sessionId: Long, deltaSec: Long)

    @Query("UPDATE study_sessions SET blockedCount = blockedCount + 1 WHERE id = :sessionId")
    suspend fun incrementBlockedCount(sessionId: Long)

    @Query("UPDATE study_sessions SET slackingCount = slackingCount + 1 WHERE id = :sessionId")
    suspend fun incrementSlackingCount(sessionId: Long)

    @Transaction
    @Query("SELECT * FROM study_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionWithEventsById(sessionId: Long): SessionWithEvents?

    @Transaction
    @Query("SELECT * FROM study_sessions ORDER BY startEpochMs DESC LIMIT 50")
    fun observeRecentSessions(): Flow<List<SessionWithEvents>>

    @Query("DELETE FROM guard_events")
    suspend fun clearAllEvents()

    @Query("DELETE FROM study_sessions")
    suspend fun clearAllSessions()
}

@Database(
    entities = [StudySessionEntity::class, GuardEventEntity::class],
    version = 1,
    exportSchema = false
)
abstract class StudySessionDatabase : RoomDatabase() {
    abstract fun sessionDao(): StudySessionDao

    companion object {
        @Volatile
        private var INSTANCE: StudySessionDatabase? = null

        fun getInstance(context: Context): StudySessionDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudySessionDatabase::class.java,
                    "study_guard_sessions.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
