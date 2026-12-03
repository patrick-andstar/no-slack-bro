package com.studyguard.app

import com.studyguard.app.security.TotpHelper
import com.studyguard.app.security.TotpHelper.TotpGrantType
import com.studyguard.app.service.DoubaoSlackingDetector
import com.studyguard.app.service.DoubaoSlackingDetector.UiNodeText
import com.studyguard.app.service.NightAutoGuardEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收尾综合单元测试：验证豆包严格频道锁、离线 TOTP 动态口令（含防重放）与晚间防忘自动守护时间窗
 */
class StageFiveTotpNightAndDoubaoLockTest {

    @Test
    fun strictDoubaoLock_blocksDrawerOtherBotAndWebView_butAllowsHomeworkChat() {
        // 1. 正常在豆包主对话改作业（侧边栏仅 1 个可见主视图，标题为「豆包」）-> 放行！
        val normalHomeworkNodes = listOf(
            UiNodeText("", viewId = "com.larus.nova:id/side_bar_layout", visibleChildCount = 1),
            UiNodeText("豆包", viewId = "com.larus.nova:id/title"),
            UiNodeText("帮我检查这道数学应用题的解题步骤")
        )
        assertNull(DoubaoSlackingDetector.detectStrictChannelViolation(normalHomeworkNodes))

        // 2. 弟弟拉开左侧边栏频道列表（DrawerLayout 可见子视图变为 2）-> 立即拦截弹回！
        val drawerOpenNodes = listOf(
            UiNodeText("", viewId = "com.larus.nova:id/side_bar_layout", visibleChildCount = 2),
            UiNodeText("豆包", viewId = "com.larus.nova:id/title")
        )
        val drawerReason = DoubaoSlackingDetector.detectStrictChannelViolation(drawerOpenNodes)
        assertNotNull(drawerReason)
        assertTrue(drawerReason!!.contains("侧边栏"))

        // 3. 弟弟切进了第三方娱乐智能体（顶部标题不再是「豆包」）-> 立即拦截弹回！
        val otherBotNodes = listOf(
            UiNodeText("", viewId = "com.larus.nova:id/side_bar_layout", visibleChildCount = 1),
            UiNodeText("修仙文字冒险", viewId = "com.larus.nova:id/title")
        )
        val botReason = DoubaoSlackingDetector.detectStrictChannelViolation(otherBotNodes)
        assertNotNull(botReason)
        assertTrue(botReason!!.contains("娱乐智能体"))

        // 4. 弟弟点开豆包内置 WebView 看网页小说 -> 立即拦截弹回！
        val webViewNodes = listOf(
            UiNodeText("", className = "android.webkit.WebView")
        )
        val webReason = DoubaoSlackingDetector.detectStrictChannelViolation(webViewNodes)
        assertNotNull(webReason)
        assertTrue(webReason!!.contains("网页"))
    }

    @Test
    fun totp_verifiesScopedGrantsAndPreventsReplay() {
        val secret = "ABCDEFGH2345"
        val nowMs = 1_750_000_000_000L
        val codes = TotpHelper.getCurrentCodes(secret, nowMs)

        val code15m = codes[TotpGrantType.UNLOCK_15M]!!
        val code30m = codes[TotpGrantType.UNLOCK_30M]!!
        val codeExit = codes[TotpGrantType.EXIT_IDLE]!!

        assertEquals(6, code15m.length)

        // 首次校验 15 分钟码通过
        val verified15 = TotpHelper.verifyDynamicCode(code15m, secret, "", nowMs)
        assertNotNull(verified15)
        assertEquals(TotpGrantType.UNLOCK_15M, verified15!!.grantType)

        // 防重放：同一码已消费后再次输入必须被拒绝！
        val replayAttempt = TotpHelper.verifyDynamicCode(code15m, secret, verified15.consumedTokenId, nowMs)
        assertNull(replayAttempt)

        // 其他作用域口令正常识别
        assertEquals(TotpGrantType.UNLOCK_30M, TotpHelper.verifyDynamicCode(code30m, secret, "", nowMs)?.grantType)
        assertEquals(TotpGrantType.EXIT_IDLE, TotpHelper.verifyDynamicCode(codeExit, secret, "", nowMs)?.grantType)
    }

    @Test
    fun nightAutoGuard_respectsTimeWindowAndMomPostUnlockCooldown() {
        val nowMs = 1_750_000_000_000L
        // 晚间 20:00 (1200) 在 19:00 (1140) ~ 22:30 (1350) 内，打开豆包自动触发
        assertTrue(
            NightAutoGuardEvaluator.shouldAutoTriggerForDoubao(
                autoNightGuardEnabled = true,
                foregroundPackage = "com.larus.nova",
                doubaoPackage = "com.larus.nova",
                currentMinuteOfDay = 20 * 60,
                startMinuteOfDay = 19 * 60,
                endMinuteOfDay = 22 * 60 + 30,
                nowEpochMs = nowMs,
                postUnlockCooldownUntilMs = 0L
            )
        )

        // 妈妈刚按指纹退出后的 15 分钟冷却期内，不重复锁到妈妈自己
        assertFalse(
            NightAutoGuardEvaluator.shouldAutoTriggerForDoubao(
                autoNightGuardEnabled = true,
                foregroundPackage = "com.larus.nova",
                doubaoPackage = "com.larus.nova",
                currentMinuteOfDay = 20 * 60,
                startMinuteOfDay = 19 * 60,
                endMinuteOfDay = 22 * 60 + 30,
                nowEpochMs = nowMs,
                postUnlockCooldownUntilMs = nowMs + 10 * 60_000L
            )
        )

        // 跨零点时段测试：22:00 ~ 次日 01:00，凌晨 00:30 命中
        assertTrue(NightAutoGuardEvaluator.isMinuteInNightWindow(30, 22 * 60, 60))
        assertFalse(NightAutoGuardEvaluator.isMinuteInNightWindow(14 * 60, 22 * 60, 60))
    }
}
