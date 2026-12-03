package com.studyguard.app

import com.studyguard.app.data.GuardEventEntity
import com.studyguard.app.data.SessionWithEvents
import com.studyguard.app.data.StudySessionEntity
import com.studyguard.app.network.WebhookPayloadBuilder
import com.studyguard.app.network.WebhookPayloadBuilder.BotPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stage 4 单元测试：验证飞书/钉钉/企业微信 Webhook 自动识别、JSON 转义安全与每晚战报汇总格式
 */
class StageFourWebhookAndReportTest {

    @Test
    fun detectPlatform_recognizesFeishuDingTalkAndWeCom() {
        assertEquals(
            BotPlatform.FEISHU,
            WebhookPayloadBuilder.detectPlatform("https://open.feishu.cn/open-apis/bot/v2/hook/abc")
        )
        assertEquals(
            BotPlatform.DINGTALK,
            WebhookPayloadBuilder.detectPlatform("https://oapi.dingtalk.com/robot/send?access_token=123")
        )
        assertEquals(
            BotPlatform.WECOM,
            WebhookPayloadBuilder.detectPlatform("https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=xyz")
        )
        assertEquals(
            BotPlatform.GENERIC,
            WebhookPayloadBuilder.detectPlatform("https://api.day.app/mykey/")
        )
    }

    @Test
    fun buildJsonPayload_escapesQuotesAndNewlinesProperly() {
        val feishuJson = WebhookPayloadBuilder.buildJsonPayload(
            webhookUrl = "https://open.feishu.cn/open-apis/bot/v2/hook/123",
            title = "拦截通知",
            markdownBody = "试图打开\"抖音\"\n已被拦截"
        )
        assertTrue(feishuJson.contains("\"msg_type\":\"text\""))
        assertTrue(feishuJson.contains("作业守卫"))
        assertTrue(feishuJson.contains("\\\"抖音\\\"\\n已被拦截"))
    }

    @Test
    fun formatSessionSummaryReport_includesDurationAndEvents() {
        val start = 1_700_000_000_000L
        val end = start + 30 * 60_000L // 30 分钟
        val session = StudySessionEntity(
            id = 1L,
            startEpochMs = start,
            endEpochMs = end,
            triggerSource = "妈妈手动开启",
            doubaoActiveSeconds = 25 * 60L + 15L,
            blockedCount = 2,
            slackingCount = 1
        )
        val events = listOf(
            GuardEventEntity(1L, 1L, start + 60_000L, "BLOCK_APP", "试图打开「抖音」已被全屏拦截"),
            GuardEventEntity(2L, 1L, start + 120_000L, "DOUBAO_SLACK", "豆包内摸鱼提醒：进入豆包「发现」娱乐频道")
        )

        val report = WebhookPayloadBuilder.formatSessionSummaryReport(SessionWithEvents(session, events))
        assertTrue(report.contains("30分0秒"))
        assertTrue(report.contains("25分15秒"))
        assertTrue(report.contains("试图打开「抖音」"))
        assertTrue(report.contains("进入豆包「发现」娱乐频道"))
    }
}
