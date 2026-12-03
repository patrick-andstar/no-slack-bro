package com.studyguard.app.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.studyguard.app.security.AuthHelper
import com.studyguard.app.security.TotpHelper
import com.studyguard.app.service.DoubaoSlackingDetector
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class GuardMode {
    IDLE,
    STUDY_LOCKED,
    TEMP_UNLOCKED;

    companion object {
        fun fromName(value: String?): GuardMode =
            entries.firstOrNull { it.name == value } ?: IDLE
    }
}

data class GuardStateSnapshot(
    val mode: GuardMode = GuardMode.IDLE,
    val activeSessionId: Long = 0L,
    val sessionStartEpochMs: Long = 0L,
    val tempUnlockUntilEpochMs: Long = 0L,
    val tamperGraceUntilEpochMs: Long = 0L,
    val postUnlockNightCooldownUntilMs: Long = 0L,   // 妈妈手动解锁后的 15 分钟免重复自动触发冷却期
    val adminPinHash: String = "",
    val totpSecret: String = "",                     // 哥哥离线动态口令种子密钥
    val lastUsedTotpTokenId: String = "",            // 防重放记录：已消费过的一次性动态口令 ID
    val webhookUrl: String = "",
    val selfTamperProtection: Boolean = true,
    val doubaoSlackingCheckEnabled: Boolean = true,
    val strictDoubaoChannelLock: Boolean = true,     // 【你的新建议】强力锁死豆包其他频道（默认开启！）
    val autoNightGuardEnabled: Boolean = true,
    val nightStartMinuteOfDay: Int = 19 * 60,        // 19:00
    val nightEndMinuteOfDay: Int = 22 * 60 + 30,     // 22:30
    val whitelistedPackages: Set<String> = DEFAULT_WHITELIST_PACKAGES,
    val slackingKeywords: Set<String> = DoubaoSlackingDetector.DEFAULT_SLACKING_KEYWORDS
) {
    val hasAdminPin: Boolean
        get() = adminPinHash.isNotEmpty()

    companion object {
        const val DOUBAO_PACKAGE = "com.larus.nova"

        val DEFAULT_WHITELIST_PACKAGES = setOf(
            DOUBAO_PACKAGE,
            "com.android.camera",
            "com.miui.calculator"
        )
    }
}

class GuardPreferences(private val context: Context) {

    private object Keys {
        val MODE = stringPreferencesKey("guard_mode")
        val ACTIVE_SESSION_ID = longPreferencesKey("active_session_id")
        val SESSION_START_MS = longPreferencesKey("session_start_ms")
        val TEMP_UNLOCK_UNTIL_MS = longPreferencesKey("temp_unlock_until_ms")
        val TAMPER_GRACE_UNTIL_MS = longPreferencesKey("tamper_grace_until_ms")
        val POST_UNLOCK_NIGHT_COOLDOWN_MS = longPreferencesKey("post_unlock_night_cooldown_ms")
        val ADMIN_PIN_HASH = stringPreferencesKey("admin_pin_hash_v2")
        val TOTP_SECRET = stringPreferencesKey("totp_secret")
        val LAST_USED_TOTP_ID = stringPreferencesKey("last_used_totp_id")
        val WEBHOOK_URL = stringPreferencesKey("webhook_url")
        val SELF_TAMPER_PROTECTION = booleanPreferencesKey("self_tamper_protection")
        val DOUBAO_SLACKING_CHECK = booleanPreferencesKey("doubao_slacking_check")
        val STRICT_DOUBAO_CHANNEL_LOCK = booleanPreferencesKey("strict_doubao_channel_lock")
        val AUTO_NIGHT_GUARD = booleanPreferencesKey("auto_night_guard_enabled")
        val NIGHT_START_MIN = longPreferencesKey("night_start_minute")
        val NIGHT_END_MIN = longPreferencesKey("night_end_minute")
        val WHITELIST_PKGS = stringSetPreferencesKey("whitelist_packages")
        val SLACKING_KEYWORDS = stringSetPreferencesKey("slacking_keywords")
    }

    private companion object {
        val Context.guardDataStore: DataStore<Preferences> by preferencesDataStore(
            name = "study_guard_prefs",
            produceMigrations = { context ->
                listOf(object : DataMigration<Preferences> {
                    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
                        currentData[Keys.ADMIN_PIN_HASH].isNullOrEmpty() &&
                            GuardMode.fromName(currentData[Keys.MODE]) != GuardMode.IDLE

                    override suspend fun migrate(currentData: Preferences): Preferences {
                        // 结束依赖旧默认密码的会话，让家长在更新后可以设置自己的密码。
                        StudySessionDatabase.getInstance(context).sessionDao()
                            .closeAllOpenSessions(System.currentTimeMillis())
                        return currentData.toMutablePreferences().apply {
                            this[Keys.MODE] = GuardMode.IDLE.name
                            remove(Keys.ACTIVE_SESSION_ID)
                            remove(Keys.SESSION_START_MS)
                            remove(Keys.TEMP_UNLOCK_UNTIL_MS)
                        }
                    }

                    override suspend fun cleanUp() = Unit
                })
            }
        )
    }

    val stateFlow: Flow<GuardStateSnapshot> = context.guardDataStore.data.map { prefs ->
        GuardStateSnapshot(
            mode = GuardMode.fromName(prefs[Keys.MODE]),
            activeSessionId = prefs[Keys.ACTIVE_SESSION_ID] ?: 0L,
            sessionStartEpochMs = prefs[Keys.SESSION_START_MS] ?: 0L,
            tempUnlockUntilEpochMs = prefs[Keys.TEMP_UNLOCK_UNTIL_MS] ?: 0L,
            tamperGraceUntilEpochMs = prefs[Keys.TAMPER_GRACE_UNTIL_MS] ?: 0L,
            postUnlockNightCooldownUntilMs = prefs[Keys.POST_UNLOCK_NIGHT_COOLDOWN_MS] ?: 0L,
            adminPinHash = prefs[Keys.ADMIN_PIN_HASH].orEmpty(),
            totpSecret = prefs[Keys.TOTP_SECRET] ?: "",
            lastUsedTotpTokenId = prefs[Keys.LAST_USED_TOTP_ID] ?: "",
            webhookUrl = prefs[Keys.WEBHOOK_URL] ?: "",
            selfTamperProtection = prefs[Keys.SELF_TAMPER_PROTECTION] ?: true,
            doubaoSlackingCheckEnabled = prefs[Keys.DOUBAO_SLACKING_CHECK] ?: true,
            strictDoubaoChannelLock = prefs[Keys.STRICT_DOUBAO_CHANNEL_LOCK] ?: true,
            autoNightGuardEnabled = prefs[Keys.AUTO_NIGHT_GUARD] ?: true,
            nightStartMinuteOfDay = (prefs[Keys.NIGHT_START_MIN] ?: (19L * 60L)).toInt(),
            nightEndMinuteOfDay = (prefs[Keys.NIGHT_END_MIN] ?: (22L * 60L + 30L)).toInt(),
            whitelistedPackages = prefs[Keys.WHITELIST_PKGS] ?: GuardStateSnapshot.DEFAULT_WHITELIST_PACKAGES,
            slackingKeywords = prefs[Keys.SLACKING_KEYWORDS] ?: DoubaoSlackingDetector.DEFAULT_SLACKING_KEYWORDS
        )
    }

    /** 首次运行自动生成并持久化一把专属的 12 位离线 TOTP 种子密钥 */
    suspend fun ensureTotpSecretInitialized(): String {
        val current = stateFlow.first().totpSecret
        if (current.isNotBlank()) return current
        val generated = TotpHelper.generateRandomSecret(12)
        context.guardDataStore.edit { prefs ->
            if (prefs[Keys.TOTP_SECRET].isNullOrBlank()) {
                prefs[Keys.TOTP_SECRET] = generated
            }
        }
        return stateFlow.first().totpSecret
    }

    suspend fun resetTotpSecret(customOrNewSecret: String = TotpHelper.generateRandomSecret(12)) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.TOTP_SECRET] = customOrNewSecret.trim().uppercase()
            prefs[Keys.LAST_USED_TOTP_ID] = ""
        }
    }

    suspend fun markTotpTokenConsumed(tokenId: String) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.LAST_USED_TOTP_ID] = tokenId
        }
    }

    suspend fun enterStudyMode(sessionId: Long, nowMs: Long = System.currentTimeMillis()) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.MODE] = GuardMode.STUDY_LOCKED.name
            prefs[Keys.ACTIVE_SESSION_ID] = sessionId
            prefs[Keys.SESSION_START_MS] = nowMs
            prefs[Keys.TEMP_UNLOCK_UNTIL_MS] = 0L
            prefs[Keys.POST_UNLOCK_NIGHT_COOLDOWN_MS] = 0L
        }
    }

    suspend fun exitToIdleMode(nowMs: Long = System.currentTimeMillis()) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.MODE] = GuardMode.IDLE.name
            prefs[Keys.ACTIVE_SESSION_ID] = 0L
            prefs[Keys.SESSION_START_MS] = 0L
            prefs[Keys.TEMP_UNLOCK_UNTIL_MS] = 0L
            // 妈妈收回手机解锁后，15 分钟内不重复触发“晚间开豆包自动上锁”，避免锁到妈妈自己
            prefs[Keys.POST_UNLOCK_NIGHT_COOLDOWN_MS] = nowMs + 15 * 60_000L
        }
    }

    suspend fun grantTempUnlock(durationMinutes: Int, nowMs: Long = System.currentTimeMillis()) {
        val untilMs = nowMs + durationMinutes * 60_000L
        context.guardDataStore.edit { prefs ->
            prefs[Keys.MODE] = GuardMode.TEMP_UNLOCKED.name
            prefs[Keys.TEMP_UNLOCK_UNTIL_MS] = untilMs
        }
    }

    suspend fun grantTamperSettingsGrace(durationMinutes: Int = 2, nowMs: Long = System.currentTimeMillis()) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.TAMPER_GRACE_UNTIL_MS] = nowMs + durationMinutes * 60_000L
        }
    }

    suspend fun relockFromTempUnlock() {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.MODE] = GuardMode.STUDY_LOCKED.name
            prefs[Keys.TEMP_UNLOCK_UNTIL_MS] = 0L
        }
    }

    suspend fun setSelfTamperProtection(enabled: Boolean) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.SELF_TAMPER_PROTECTION] = enabled
        }
    }

    suspend fun setDoubaoSlackingCheck(enabled: Boolean) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.DOUBAO_SLACKING_CHECK] = enabled
        }
    }

    suspend fun setStrictDoubaoChannelLock(enabled: Boolean) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.STRICT_DOUBAO_CHANNEL_LOCK] = enabled
        }
    }

    suspend fun setAutoNightGuard(enabled: Boolean) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.AUTO_NIGHT_GUARD] = enabled
        }
    }

    suspend fun updateNightWindow(startMinute: Int, endMinute: Int) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.NIGHT_START_MIN] = startMinute.coerceIn(0, 1439).toLong()
            prefs[Keys.NIGHT_END_MIN] = endMinute.coerceIn(0, 1439).toLong()
        }
    }

    suspend fun updateAdminPin(expectedHash: String, newRawPin: String): Boolean {
        val newHash = AuthHelper.hashPin(newRawPin)
        val saved = context.guardDataStore.edit { prefs ->
            if (prefs[Keys.ADMIN_PIN_HASH].orEmpty() == expectedHash) {
                prefs[Keys.ADMIN_PIN_HASH] = newHash
            }
        }
        return saved[Keys.ADMIN_PIN_HASH] == newHash
    }

    suspend fun updateWebhookUrl(url: String) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.WEBHOOK_URL] = url.trim()
        }
    }

    suspend fun updateWhitelistedPackages(packages: Set<String>) {
        context.guardDataStore.edit { prefs ->
            prefs[Keys.WHITELIST_PKGS] = packages + GuardStateSnapshot.DOUBAO_PACKAGE
        }
    }
}
