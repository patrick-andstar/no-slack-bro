package com.studyguard.app.network

import com.studyguard.app.data.SessionWithEvents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 【边做边学 · Stage 4 知识点 2：免服务器 Webhook 机器人推送】
 *
 * 为什么不需要自己租云服务器也能实时收到弟弟手机的报警？
 * 飞书、钉钉、企业微信群聊都支持免费创建一个「自定义机器人」，它会给你一个专属 HTTPS 地址（Webhook URL）。
 * 只要手机直接向这个地址发一个 HTTP POST JSON 请求，消息就会毫秒级弹到你的手机 App 里！
 *
 * 这里我们做了智能多平台适配：粘贴链接即可自动识别是飞书、钉钉还是企业微信，拼装对应的 JSON 协议！
 */
object WebhookPayloadBuilder {

    enum class BotPlatform {
        FEISHU,
        DINGTALK,
        WECOM,
        GENERIC
    }

    fun detectPlatform(webhookUrl: String): BotPlatform {
        val lower = webhookUrl.trim().lowercase(Locale.ROOT)
        return when {
            lower.contains("feishu.cn") || lower.contains("larksuite.com") -> BotPlatform.FEISHU
            lower.contains("dingtalk.com") -> BotPlatform.DINGTALK
            lower.contains("weixin.qq.com") -> BotPlatform.WECOM
            else -> BotPlatform.GENERIC
        }
    }

    fun escapeJson(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * 根据平台生成标准 JSON 请求体（纯函数，无外部 JSON 库依赖，极速且方便单元测试）
     * 注：标题与正文中均自然包含「作业守卫」字样，如果你用的是钉钉“自定义关键词”安全设置，关键词填「作业守卫」即可！
     */
    fun buildJsonPayload(webhookUrl: String, title: String, markdownBody: String): String {
        val fullTitle = if (title.contains("作业守卫")) title else "🛡️ 作业守卫 · $title"
        return when (detectPlatform(webhookUrl)) {
            BotPlatform.FEISHU -> {
                val combined = "$fullTitle\n----------------\n$markdownBody"
                """{"msg_type":"text","content":{"text":"${escapeJson(combined)}"}}"""
            }
            BotPlatform.DINGTALK -> {
                val md = "### ${escapeJson(fullTitle)}\\n\\n${escapeJson(markdownBody)}"
                """{"msgtype":"markdown","markdown":{"title":"${escapeJson(fullTitle)}","text":"$md"}}"""
            }
            BotPlatform.WECOM -> {
                val md = "**${escapeJson(fullTitle)}**\n$markdownBody"
                """{"msgtype":"markdown","markdown":{"content":"${escapeJson(md)}"}}"""
            }
            BotPlatform.GENERIC -> {
                """{"title":"${escapeJson(fullTitle)}","text":"${escapeJson(markdownBody)}"}"""
            }
        }
    }

    /**
     * 将一次完整的作业会话格式化为直观易读的《今晚作业模式战报》
     */
    fun formatSessionSummaryReport(sessionWithEvents: SessionWithEvents): String {
        val s = sessionWithEvents.session
        val endMs = s.endEpochMs ?: System.currentTimeMillis()
        val totalMinutes = ((endMs - s.startEpochMs).coerceAtLeast(0L) / 60_000L)
        val totalSecondsRem = (((endMs - s.startEpochMs).coerceAtLeast(0L) / 1000L) % 60L)
        val doubaoMin = s.doubaoActiveSeconds / 60L
        val doubaoSec = s.doubaoActiveSeconds % 60L

        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.CHINA)
        val startStr = timeFmt.format(Date(s.startEpochMs))
        val endStr = timeFmt.format(Date(endMs))

        val sb = StringBuilder()
        sb.appendLine("📅 时段：$startStr ~ $endStr（${s.triggerSource}）")
        sb.appendLine("⏱️ 守护总时长：${totalMinutes}分${totalSecondsRem}秒")
        sb.appendLine("📚 豆包实际亮屏使用：${doubaoMin}分${doubaoSec}秒")
        sb.appendLine("🚫 试图打开其他软件被拦：${s.blockedCount} 次")
        sb.appendLine("👀 豆包内娱乐摸鱼提醒：${s.slackingCount} 次")

        val sortedEvents = sessionWithEvents.events.sortedBy { it.timestampEpochMs }
        if (sortedEvents.isEmpty()) {
            sb.appendLine("\n🌟 表现超棒！全程专注学习，无任何违规或摸鱼记录！")
        } else {
            sb.appendLine("\n📋 详细行为流水（前 12 条）：")
            sortedEvents.take(12).forEach { ev ->
                val t = timeFmt.format(Date(ev.timestampEpochMs))
                sb.appendLine("• [$t] ${ev.detail}")
            }
            if (sortedEvents.size > 12) {
                sb.appendLine("• ...等共 ${sortedEvents.size} 条记录（可在手机端查看全量明细）")
            }
        }
        return sb.toString().trimEnd()
    }
}

object WebhookNotifier {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    data class SendResult(val isSuccess: Boolean, val message: String)

    /**
     * 在 IO 协程线程池异步发送 Webhook POST 请求（绝不阻塞主线程 UI！）
     */
    suspend fun sendMarkdown(
        webhookUrl: String,
        title: String,
        body: String
    ): SendResult = withContext(Dispatchers.IO) {
        val trimmedUrl = webhookUrl.trim()
        if (trimmedUrl.isBlank()) {
            return@withContext SendResult(false, "未配置 Webhook 地址")
        }
        if (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
            return@withContext SendResult(false, "Webhook 地址需以 https:// 开头")
        }

        val jsonPayload = WebhookPayloadBuilder.buildJsonPayload(trimmedUrl, title, body)
        val request = try {
            Request.Builder()
                .url(trimmedUrl)
                .post(jsonPayload.toRequestBody(jsonMediaType))
                .build()
        } catch (e: Exception) {
            return@withContext SendResult(false, "URL 格式无效：${e.message}")
        }

        return@withContext try {
            httpClient.newCall(request).execute().use { response ->
                val respText = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    // 飞书/钉钉/企微有时 HTTP 200 但内部 errcode/code != 0（如关键词不匹配）
                    if (respText.contains("\"errcode\":0") ||
                        respText.contains("\"code\":0") ||
                        respText.contains("\"StatusCode\":0") ||
                        !respText.contains("errcode")
                    ) {
                        SendResult(true, "推送成功！")
                    } else {
                        SendResult(false, "机器人返回提示：$respText")
                    }
                } else {
                    SendResult(false, "HTTP ${response.code}: $respText")
                }
            }
        } catch (e: Exception) {
            SendResult(false, "网络发送失败：${e.localizedMessage ?: "请检查手机网络"}")
        }
    }
}
