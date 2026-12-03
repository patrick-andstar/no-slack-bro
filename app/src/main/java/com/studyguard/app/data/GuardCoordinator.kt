package com.studyguard.app.data

import android.content.Context
import android.os.SystemClock
import com.studyguard.app.network.WebhookNotifier
import com.studyguard.app.network.WebhookPayloadBuilder
import com.studyguard.app.service.GuardForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 守护协调中心（Coordinator）：
 * 统一收口「状态切换 + Room 数据库会话自愈与记录 + Webhook 远程推送 + 防刷屏冷却」。
 */
object GuardCoordinator {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionMutex = Mutex()

    private val webhookCooldownMap = HashMap<String, Long>()
    private const val WEBHOOK_COOLDOWN_MS = 60_000L

    /**
     * 自愈保障：如果从旧版本升级（如 Stage 3 已处于 STUDY_LOCKED，但当时还没有 activeSessionId），
     * 自动补建对应的 Room 会话记录并回写 sessionId，确保任何时候绝不漏记一秒钟或一次拦截！
     */
    suspend fun ensureActiveSessionIfNeeded(context: Context): Long = sessionMutex.withLock {
        val appCtx = context.applicationContext
        val prefs = GuardPreferences(appCtx)
        val snap = prefs.stateFlow.first()
        if (snap.mode == GuardMode.IDLE) return@withLock 0L

        val dao = StudySessionDatabase.getInstance(appCtx).sessionDao()
        if (snap.activeSessionId > 0L) {
            val existing = dao.getSessionWithEventsById(snap.activeSessionId)
            if (existing != null) {
                return@withLock snap.activeSessionId
            }
        }

        val startMs = if (snap.sessionStartEpochMs > 0L) snap.sessionStartEpochMs else System.currentTimeMillis()
        val repairedId = dao.insertSession(
            StudySessionEntity(
                startEpochMs = startMs,
                triggerSource = "守护状态自动接续"
            )
        )
        prefs.enterStudyMode(sessionId = repairedId, nowMs = startMs)
        return@withLock repairedId
    }

    /**
     * 开启弟弟作业专注模式：新建一条 Room 会话记录 + 启动前台保活 + 发送开启 Webhook 通知
     */
    suspend fun startStudySession(context: Context, triggerSource: String): Boolean = sessionMutex.withLock {
        val appCtx = context.applicationContext
        val prefs = GuardPreferences(appCtx)
        val current = prefs.stateFlow.first()
        if (!current.hasAdminPin) return@withLock false

        if (current.mode == GuardMode.STUDY_LOCKED && current.activeSessionId > 0L) {
            val dao = StudySessionDatabase.getInstance(appCtx).sessionDao()
            if (dao.getSessionWithEventsById(current.activeSessionId) != null) {
                return@withLock true
            }
        }

        val nowMs = System.currentTimeMillis()
        val dao = StudySessionDatabase.getInstance(appCtx).sessionDao()
        dao.closeAllOpenSessions(nowMs)
        val sessionId = dao.insertSession(
            StudySessionEntity(
                startEpochMs = nowMs,
                triggerSource = triggerSource
            )
        )

        prefs.enterStudyMode(sessionId = sessionId, nowMs = nowMs)
        GuardForegroundService.start(appCtx)

        if (current.webhookUrl.isNotBlank()) {
            val timeStr = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(nowMs))
            ioScope.launch {
                WebhookNotifier.sendMarkdown(
                    webhookUrl = current.webhookUrl,
                    title = "已开启弟弟作业模式",
                    body = "🟢 触发方式：$triggerSource\n🕒 开启时间：$timeStr\n🔒 当前仅放行豆包等 ${current.whitelistedPackages.size} 个白名单应用"
                )
            }
        }
        true
    }

    /**
     * 妈妈收回手机（或哥哥验证退出）：结算本次 Room 会话 + 停止保活通知 + 汇总推送《今晚作业模式战报》
     */
    suspend fun stopStudySessionAndReport(context: Context) {
        val appCtx = context.applicationContext
        val prefs = GuardPreferences(appCtx)
        val current = prefs.stateFlow.first()
        val endingSessionId = if (current.activeSessionId > 0L) {
            current.activeSessionId
        } else {
            ensureActiveSessionIfNeeded(appCtx)
        }
        val nowMs = System.currentTimeMillis()

        prefs.exitToIdleMode()
        GuardForegroundService.stop(appCtx)

        if (endingSessionId > 0L) {
            ioScope.launch {
                val dao = StudySessionDatabase.getInstance(appCtx).sessionDao()
                dao.closeSession(endingSessionId, nowMs)
                if (current.webhookUrl.isNotBlank()) {
                    val sessionWithEvents = dao.getSessionWithEventsById(endingSessionId)
                    if (sessionWithEvents != null) {
                        val reportBody = WebhookPayloadBuilder.formatSessionSummaryReport(sessionWithEvents)
                        WebhookNotifier.sendMarkdown(
                            webhookUrl = current.webhookUrl,
                            title = "📊 今晚作业模式战报",
                            body = reportBody
                        )
                    }
                }
            }
        }
    }

    /**
     * 记录一次试图打开非白名单 App 的拦截行为，并按防刷屏策略实时推送给哥哥
     */
    fun recordBlockedApp(context: Context, snapshot: GuardStateSnapshot, appName: String) {
        val appCtx = context.applicationContext
        val nowMs = System.currentTimeMillis()

        ioScope.launch {
            val sessionId = if (snapshot.activeSessionId > 0L) {
                snapshot.activeSessionId
            } else {
                ensureActiveSessionIfNeeded(appCtx)
            }
            if (sessionId <= 0L) return@launch

            val dao = StudySessionDatabase.getInstance(appCtx).sessionDao()
            dao.incrementBlockedCount(sessionId)
            dao.insertEvent(
                GuardEventEntity(
                    sessionId = sessionId,
                    timestampEpochMs = nowMs,
                    eventType = "BLOCK_APP",
                    detail = "试图打开「$appName」已被全屏拦截"
                )
            )
            pushAlertWithCooldown(
                webhookUrl = snapshot.webhookUrl,
                cooldownKey = "block:$appName",
                title = "🚨 违规打开应用拦截",
                body = "弟弟刚刚试图打开 **「$appName」**，已被全屏秒拦并踢回桌面！"
            )
        }
    }

    /**
     * 记录一次豆包内部摸鱼行为，并实时推送给哥哥
     */
    fun recordDoubaoSlacking(context: Context, snapshot: GuardStateSnapshot, reason: String) {
        val appCtx = context.applicationContext
        val nowMs = System.currentTimeMillis()

        ioScope.launch {
            val sessionId = if (snapshot.activeSessionId > 0L) {
                snapshot.activeSessionId
            } else {
                ensureActiveSessionIfNeeded(appCtx)
            }
            if (sessionId <= 0L) return@launch

            val dao = StudySessionDatabase.getInstance(appCtx).sessionDao()
            dao.incrementSlackingCount(sessionId)
            dao.insertEvent(
                GuardEventEntity(
                    sessionId = sessionId,
                    timestampEpochMs = nowMs,
                    eventType = "DOUBAO_SLACK",
                    detail = "豆包内摸鱼提醒：$reason"
                )
            )
            pushAlertWithCooldown(
                webhookUrl = snapshot.webhookUrl,
                cooldownKey = "slack:$reason",
                title = "👀 豆包内摸鱼提醒",
                body = "检测到弟弟在豆包内：**$reason**，已弹出顶部专注提醒。"
            )
        }
    }

    /**
     * 记录防篡改拦截
     */
    fun recordTamperAttempt(context: Context, snapshot: GuardStateSnapshot) {
        val appCtx = context.applicationContext
        val nowMs = System.currentTimeMillis()
        ioScope.launch {
            val sessionId = if (snapshot.activeSessionId > 0L) {
                snapshot.activeSessionId
            } else if (snapshot.mode != GuardMode.IDLE) {
                ensureActiveSessionIfNeeded(appCtx)
            } else {
                0L
            }
            if (sessionId > 0L) {
                val dao = StudySessionDatabase.getInstance(appCtx).sessionDao()
                dao.incrementBlockedCount(sessionId)
                dao.insertEvent(
                    GuardEventEntity(
                        sessionId = sessionId,
                        timestampEpochMs = nowMs,
                        eventType = "TAMPER_BLOCK",
                        detail = "试图进入系统设置修改/卸载「作业守卫」已拦截"
                    )
                )
            }
            pushAlertWithCooldown(
                webhookUrl = snapshot.webhookUrl,
                cooldownKey = "tamper:settings",
                title = "⚠️ 防篡改安全告警",
                body = "检测到有人尝试进入系统设置**强行停止、关闭无障碍或卸载「作业守卫」**，已被防篡改护盾拦下！"
            )
        }
    }

    /**
     * 累加弟弟在豆包前台亮屏停留的有效秒数
     */
    fun addDoubaoActiveSeconds(context: Context, snapshot: GuardStateSnapshot, seconds: Long) {
        if (seconds <= 0L) return
        val appCtx = context.applicationContext
        ioScope.launch {
            val sessionId = if (snapshot.activeSessionId > 0L) {
                snapshot.activeSessionId
            } else {
                ensureActiveSessionIfNeeded(appCtx)
            }
            if (sessionId > 0L) {
                StudySessionDatabase.getInstance(appCtx).sessionDao()
                    .addDoubaoActiveSeconds(sessionId, seconds)
            }
        }
    }

    private suspend fun pushAlertWithCooldown(
        webhookUrl: String,
        cooldownKey: String,
        title: String,
        body: String
    ) {
        if (webhookUrl.isBlank()) return
        val nowElapsed = SystemClock.elapsedRealtime()
        val shouldSend = synchronized(webhookCooldownMap) {
            val prev = webhookCooldownMap[cooldownKey] ?: 0L
            if (prev == 0L || nowElapsed - prev >= WEBHOOK_COOLDOWN_MS) {
                webhookCooldownMap[cooldownKey] = nowElapsed
                true
            } else {
                false
            }
        }
        if (shouldSend) {
            val timeStr = SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())
            WebhookNotifier.sendMarkdown(
                webhookUrl = webhookUrl,
                title = title,
                body = "$body\n🕒 时间：$timeStr"
            )
        }
    }
}
