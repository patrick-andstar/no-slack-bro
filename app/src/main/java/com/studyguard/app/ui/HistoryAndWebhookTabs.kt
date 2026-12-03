package com.studyguard.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studyguard.app.data.SessionWithEvents
import com.studyguard.app.network.WebhookNotifier
import com.studyguard.app.network.WebhookPayloadBuilder
import com.studyguard.app.security.AuthHelper
import com.studyguard.app.security.TotpHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryTabContent(
    sessions: List<SessionWithEvents>,
    nowMs: Long,
    onClearAllHistory: () -> Unit
) {
    val dateTimeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }
    val timeOnlyFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.CHINA) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("📋 弟弟历次作业专注记录", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "仅记录开启作业模式期间的行为，日常模式 0 记录",
                    fontSize = 12.sp,
                    color = Color(0xFF667085)
                )
            }
            if (sessions.isNotEmpty()) {
                TextButton(onClick = onClearAllHistory) {
                    Text("清空记录", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }
        }

        if (sessions.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("📭 暂无作业模式记录", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "当开启「交给弟弟改作业」后，这里会实时展示他的豆包使用时长与拦截流水。",
                        fontSize = 13.sp,
                        color = Color(0xFF667085)
                    )
                }
            }
        } else {
            sessions.forEach { item ->
                val s = item.session
                val isOngoing = s.endEpochMs == null
                val endMs = s.endEpochMs ?: nowMs
                val durationMs = (endMs - s.startEpochMs).coerceAtLeast(0L)
                val totalMin = durationMs / 60_000L
                val doubaoMin = s.doubaoActiveSeconds / 60L
                val doubaoSec = s.doubaoActiveSeconds % 60L

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${dateTimeFmt.format(Date(s.startEpochMs))} · ${s.triggerSource}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF101828)
                            )
                            Text(
                                text = if (isOngoing) {
                                    "🟢 进行中 · ${formatDurationHms(durationMs)}"
                                } else {
                                    "已结束 (${totalMin}分钟)"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isOngoing) Color(0xFF027A48) else Color(0xFF667085)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFFF9FAFB), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("📚 豆包亮屏：${doubaoMin}分${doubaoSec}秒", fontSize = 12.sp)
                            Text(
                                text = "🚫 拦截：${s.blockedCount} 次",
                                fontSize = 12.sp,
                                color = if (s.blockedCount > 0) Color(0xFFD92D20) else Color(0xFF344054)
                            )
                            Text(
                                text = "🔒 频道拦截：${s.slackingCount} 次",
                                fontSize = 12.sp,
                                color = if (s.slackingCount > 0) Color(0xFFB54708) else Color(0xFF344054)
                            )
                        }

                        if (item.events.isNotEmpty()) {
                            HorizontalDivider(color = Color(0xFFF2F4F7))
                            val sortedEvents = item.events.sortedByDescending { it.timestampEpochMs }
                            sortedEvents.take(10).forEach { ev ->
                                Text(
                                    text = "• [${timeOnlyFmt.format(Date(ev.timestampEpochMs))}] ${ev.detail}",
                                    fontSize = 12.sp,
                                    color = Color(0xFF475467)
                                )
                            }
                            if (sortedEvents.size > 10) {
                                Text(
                                    text = "...共 ${sortedEvents.size} 条记录",
                                    fontSize = 11.sp,
                                    color = Color(0xFF98A2B3)
                                )
                            }
                        } else {
                            Text("🌟 本次会话暂无违规拦截与摸鱼行为", fontSize = 12.sp, color = Color(0xFF027A48))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tab 3：「远程与口令」包含离线口令密钥箱和 Webhook 配置。查看密钥需验证管理员密码。
 */
@Composable
fun WebhookAndTotpTabContent(
    savedWebhookUrl: String,
    totpSecret: String,
    expectedAdminPinHash: String,
    nowMs: Long,
    isLockedMode: Boolean,
    onSaveWebhookProtected: (String) -> Unit,
    onRotateTotpSecret: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isVaultUnlocked by remember { mutableStateOf(false) }
    var vaultPinInput by remember { mutableStateOf("") }
    var vaultPinError by remember { mutableStateOf("") }

    var editingUrl by remember(savedWebhookUrl) { mutableStateOf(savedWebhookUrl) }
    var statusMessage by remember { mutableStateOf("") }
    var isTesting by remember { mutableStateOf(false) }

    val detectedPlatform = when (WebhookPayloadBuilder.detectPlatform(editingUrl)) {
        WebhookPayloadBuilder.BotPlatform.FEISHU -> "飞书自定义机器人 ✅"
        WebhookPayloadBuilder.BotPlatform.DINGTALK -> "钉钉自定义机器人（安全关键词请填：作业守卫）✅"
        WebhookPayloadBuilder.BotPlatform.WECOM -> "企业微信群机器人 ✅"
        WebhookPayloadBuilder.BotPlatform.GENERIC -> if (editingUrl.isBlank()) "尚未填写" else "通用 JSON Webhook"
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // 卡片 1：哥哥专属离线 TOTP 一次性动态口令密钥箱
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("🔐 哥哥离线一次性口令箱（异地遥控利器）", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "把这里的「口令种子密钥」填进你电脑/自己手机上的离线算号器（tools/totp_keygen.html）：" +
                        "即使完全不联网，你也能随时算出 5 分钟内有效、用完即废的「15分钟放行码 / 30分钟放行码」，发给弟弟用也不怕泄露主密码！",
                    fontSize = 12.sp,
                    color = Color(0xFF475467),
                    lineHeight = 18.sp
                )

                if (!isVaultUnlocked) {
                    OutlinedTextField(
                        value = vaultPinInput,
                        onValueChange = {
                            vaultPinInput = it
                            vaultPinError = ""
                        },
                        label = { Text("输入哥哥管理员密码查看密钥") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (vaultPinError.isNotBlank()) {
                        Text(vaultPinError, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        onClick = {
                            if (AuthHelper.verifyPin(vaultPinInput, expectedAdminPinHash)) {
                                isVaultUnlocked = true
                                vaultPinInput = ""
                            } else {
                                vaultPinError = "管理员密码错误（防弟弟偷看密钥）"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("解锁查看我的种子密钥")
                    }
                } else {
                    val liveCodes = TotpHelper.getCurrentCodes(totpSecret, nowMs)
                    val secRemaining = TotpHelper.STEP_SECONDS - ((nowMs / 1000L) % TotpHelper.STEP_SECONDS)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF0F9FF), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "🔑 种子密钥：$totpSecret",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF1E5EFF)
                        )
                        Text(
                            text = "⏱️ 当前窗口剩余 ${secRemaining} 秒刷新：",
                            fontSize = 12.sp,
                            color = Color(0xFF475467)
                        )
                        Text("• 放行 15 分钟码：${liveCodes[TotpHelper.TotpGrantType.UNLOCK_15M]}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("• 放行 30 分钟码：${liveCodes[TotpHelper.TotpGrantType.UNLOCK_30M]}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("• 彻底退出守护码：${liveCodes[TotpHelper.TotpGrantType.EXIT_IDLE]}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("TOTP Secret", totpSecret))
                                Toast.makeText(context, "种子密钥已复制！请保存好并关闭展示", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("复制密钥", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = onRotateTotpSecret,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("重置新密钥", fontSize = 13.sp)
                        }
                        Button(
                            onClick = { isVaultUnlocked = false },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("隐藏上锁", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // 卡片 2：Webhook 机器人配置
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("🤖 免服务器机器人实时告警与战报", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "粘贴飞书、钉钉或企业微信群机器人的 Webhook 地址，违规偷玩与每晚战报将自动推到你手机：",
                    fontSize = 13.sp,
                    color = Color(0xFF475467),
                    lineHeight = 19.sp
                )

                OutlinedTextField(
                    value = editingUrl,
                    onValueChange = {
                        editingUrl = it
                        statusMessage = ""
                    },
                    label = { Text("飞书 / 钉钉 / 企业微信 Webhook URL") },
                    placeholder = { Text("https://open.feishu.cn/open-apis/bot/v2/hook/...") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )

                Text(
                    text = "🔍 自动识别渠道：$detectedPlatform",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )

                if (statusMessage.isNotBlank()) {
                    Text(
                        text = statusMessage,
                        fontSize = 13.sp,
                        color = if (statusMessage.startsWith("✅")) Color(0xFF027A48) else Color(0xFFD92D20)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveWebhookProtected(editingUrl.trim())
                            if (!isLockedMode) {
                                Toast.makeText(context, "Webhook 地址已保存", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("保存地址")
                    }

                    OutlinedButton(
                        enabled = !isTesting && editingUrl.isNotBlank(),
                        onClick = {
                            isTesting = true
                            statusMessage = "正在向你的机器人发送测试卡片..."
                            scope.launch {
                                val result = WebhookNotifier.sendMarkdown(
                                    webhookUrl = editingUrl.trim(),
                                    title = "连通性测试成功",
                                    body = "🎉 恭喜！红米手机上的「作业守卫」已成功连接你的手机通知！"
                                )
                                isTesting = false
                                statusMessage = if (result.isSuccess) {
                                    "✅ ${result.message} 快看一眼你的群消息！"
                                } else {
                                    "❌ ${result.message}"
                                }
                            }
                        },
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Text(if (isTesting) "发送中..." else "📨 发送测试消息")
                    }
                }
            }
        }
    }
}
