package com.studyguard.app.security

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * 【边做边学 · Stage 5 知识点 1：手写离线 TOTP 时间动态口令（HMAC-SHA1）】
 *
 * 痛点场景：你不在家，弟弟改完作业微信求你：“哥，让我玩 15 分钟吧！”
 * 家长可发送一次性放行码，避免共享管理员密码。
 *
 * 解决方案：和银行动态令牌、Google Authenticator 完全相同的密码学原理：
 * - 手机和你手里共享同一串密钥（Secret Key）；
 * - 把当前 Unix 时间按 5 分钟（300 秒）切成一个个时间片：`timeSlice = epochSeconds / 300`；
 * - 用 `HMAC-SHA1(Secret + 动作用途, timeSlice)` 算出一个 6 位纯数字口令！
 *
 * 进阶巧思——「口令自带权限作用域」：
 * 我们用同一把密钥同时派生出 3 种用途不同的 6 位动态码：
 * 1. `UNLOCK_15M`：输入后**只能放行 15 分钟**，不能彻底关守护、不能改设置！
 * 2. `UNLOCK_30M`：输入后**只能放行 30 分钟**！
 * 3. `EXIT_IDLE`：输入后允许彻底退回日常模式！
 * 而且每个码一旦在红米手机上用过一次就会立即记入“已销毁”，哪怕还在 5 分钟内也无法二次复用！
 */
object TotpHelper {

    const val STEP_SECONDS = 300L // 5 分钟有效窗口，足够你在微信上发给弟弟输入

    enum class TotpGrantType(val scopeTag: String, val label: String) {
        UNLOCK_15M("15m", "临时放行 15 分钟"),
        UNLOCK_30M("30m", "临时放行 30 分钟"),
        EXIT_IDLE("exit", "彻底退出作业模式")
    }

    /**
     * 生成易抄写的 12 位大写字母+数字随机种子密钥（排除易混淆的 0/O/1/I）
     */
    fun generateRandomSecret(length: Int = 12): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString(length) {
            repeat(length) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }

    /**
     * 计算指定时间片与动作类型的 6 位动态数字码
     */
    fun generateCodeForSlice(
        secret: String,
        grantType: TotpGrantType,
        timeSlice: Long
    ): String {
        val normalizedSecret = secret.trim().uppercase()
        val keyBytes = "$normalizedSecret:${grantType.scopeTag}".toByteArray(Charsets.UTF_8)
        val msgBytes = ByteBuffer.allocate(8).putLong(timeSlice).array()

        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
        val hash = mac.doFinal(msgBytes)

        // RFC 4226 标准动态截断（Dynamic Truncation）：取最后一个字节低 4 位作为偏移量截取 31 位正整数
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)

        val otp = binary % 1_000_000
        return "%06d".format(otp)
    }

    /**
     * 获取当前时刻三类用途各自对应的 6 位实时口令（供哥哥在管理箱或网页算号器查看）
     */
    fun getCurrentCodes(
        secret: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Map<TotpGrantType, String> {
        val currentSlice = (nowEpochMs / 1000L) / STEP_SECONDS
        return TotpGrantType.entries.associateWith { type ->
            generateCodeForSlice(secret, type, currentSlice)
        }
    }

    /**
     * 校验弟弟输入的 6 位动态码：
     * - 支持前后 ±1 个时间片容差（防两台手机系统时间相差一两分钟）；
     * - 校验防重放（如果等于 lastUsedToken 则拒绝二次使用！）；
     * - 验证成功返回命中的授权类型与唯一消费凭证 tokenId。
     */
    data class VerifySuccess(val grantType: TotpGrantType, val consumedTokenId: String)

    fun verifyDynamicCode(
        inputCode: String,
        secret: String,
        lastUsedTokenId: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): VerifySuccess? {
        val trimmed = inputCode.trim()
        if (trimmed.length != 6 || !trimmed.all { it.isDigit() } || secret.isBlank()) {
            return null
        }

        val currentSlice = (nowEpochMs / 1000L) / STEP_SECONDS
        // 优先匹配当前时间片，其次匹配前后相邻时间片
        val candidateSlices = listOf(currentSlice, currentSlice - 1L, currentSlice + 1L)

        for (slice in candidateSlices) {
            for (type in TotpGrantType.entries) {
                val expected = generateCodeForSlice(secret, type, slice)
                if (trimmed == expected) {
                    val tokenId = "${type.scopeTag}:$slice:$trimmed"
                    if (tokenId == lastUsedTokenId) {
                        // 已经被用过一次，拒绝重放！
                        return null
                    }
                    // 额外防止极端碰撞
                    if (abs(slice - currentSlice) <= 1L) {
                        return VerifySuccess(grantType = type, consumedTokenId = tokenId)
                    }
                }
            }
        }
        return null
    }
}
