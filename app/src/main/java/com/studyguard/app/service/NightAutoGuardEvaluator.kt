package com.studyguard.app.service

import java.util.Calendar

/**
 * 【边做边学 · Stage 5 知识点 2：晚间防忘自动守护时间窗判定】
 *
 * 真实场景：妈妈晚上把解锁后的手机借给弟弟改作业，但偶尔忘了先点「交给弟弟改作业」。
 * 只要处于设定的晚间时段（默认 19:00 ~ 22:30），一旦检测到前台打开了「豆包」，自动进入作业专注模式！
 *
 * 贴心细节：妈妈刚按指纹手动退出后的 15 分钟内处于 `cooldownUntilEpochMs` 保护期，
 * 避免妈妈自己刚收回手机时屏幕上还停着豆包又被立刻重复上锁！
 */
object NightAutoGuardEvaluator {

    /**
     * 判断某个分钟数（0..1439，例如 19:30 = 19*60+30 = 1170）是否落在指定时间段内
     * 支持同日区间（如 19:00 ~ 22:30）以及跨零点区间（如 21:00 ~ 次日 01:00）
     */
    fun isMinuteInNightWindow(
        currentMinuteOfDay: Int,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int
    ): Boolean {
        val cur = currentMinuteOfDay.coerceIn(0, 1439)
        val start = startMinuteOfDay.coerceIn(0, 1439)
        val end = endMinuteOfDay.coerceIn(0, 1439)

        return if (start <= end) {
            cur in start..end
        } else {
            // 跨零点时段：例如 22:00 (1320) ~ 01:00 (60)
            cur >= start || cur <= end
        }
    }

    fun shouldAutoTriggerForDoubao(
        autoNightGuardEnabled: Boolean,
        foregroundPackage: String?,
        doubaoPackage: String,
        currentMinuteOfDay: Int,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        nowEpochMs: Long,
        postUnlockCooldownUntilMs: Long
    ): Boolean {
        if (!autoNightGuardEnabled) return false
        if (foregroundPackage != doubaoPackage) return false
        if (nowEpochMs < postUnlockCooldownUntilMs) return false
        return isMinuteInNightWindow(currentMinuteOfDay, startMinuteOfDay, endMinuteOfDay)
    }

    fun currentMinuteOfDay(nowEpochMs: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = nowEpochMs }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val safe = minuteOfDay.coerceIn(0, 1439)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }
}
