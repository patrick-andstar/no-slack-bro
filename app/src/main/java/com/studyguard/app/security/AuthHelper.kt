package com.studyguard.app.security

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.MessageDigest

/**
 * 【边做边学 · Stage 1 知识点 3：调用手机原生指纹/人脸 + 锁屏密码验证】
 *
 * 为什么这招对“妈妈借手机给弟弟”是绝杀？
 * 1. 手机里本来录的就是妈妈的指纹，且弟弟不知道手机锁屏密码；
 * 2. 我们调用系统级 `BiometricPrompt`，验证过程完全由安卓底层 TEE 安全芯片完成（我们的 App 甚至碰不到妈妈的指纹数据，绝对安全）；
 * 3. 妈妈完全不用背新密码——收回手机按一下平时解锁屏幕的指纹，1 秒退出作业模式！
 *
 * 【老款红米兼容性避坑指南】：
 * - Android 11 (API 30) 及以上（包括你手头这部 Android 12 / API 31 的红米 Note 9 Pro）：
 *   支持直接组合 `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`（指纹/人脸识别失败时，系统弹窗自带“使用锁屏密码/图案”按钮）。
 *   注意：一旦启用了 `DEVICE_CREDENTIAL`，绝对不能再调 `setNegativeButtonText()`，否则系统会直接抛异常崩溃！
 * - Android 8.0 ~ 10 (API 26 ~ 29)：
 *   若老机器限制组合标志，我们先尝试 `DEVICE_CREDENTIAL` 或降级引导使用哥哥管理员 PIN 码兜底。
 */
object AuthHelper {

    /**
     * 对哥哥的管理员 PIN 码做单向 SHA-256 哈希（带固定盐值），防止明文泄露
     */
    fun hashPin(rawPin: String): String {
        val salted = "StudyGuardSalt_v1::$rawPin"
        val bytes = MessageDigest.getInstance("SHA-256").digest(salted.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * 校验输入的管理员 PIN 是否与保存的哈希一致
     */
    fun verifyPin(inputPin: String, expectedHash: String): Boolean {
        if (inputPin.isBlank()) return false
        return hashPin(inputPin.trim()) == expectedHash
    }

    /**
     * 检查当前手机是否至少设置了系统锁屏密码/图案或录入了指纹
     */
    fun hasSystemCredential(context: Context): Boolean {
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return keyguardManager?.isDeviceSecure == true
    }

    /**
     * 调起妈妈的手机系统身份验证（指纹 / 人脸 / 锁屏密码）
     *
     * @param activity 必须传入 FragmentActivity（这是 AndroidX BiometricPrompt 的架构要求）
     * @param title 验证弹窗主标题
     * @param subtitle 验证弹窗说明文字
     * @param onSuccess 验证通过回调
     * @param onFallbackToPin 当手机未设置锁屏密码/硬件不支持，或用户主动取消时，提示改用哥哥 PIN 码的回调
     */
    fun authenticateWithSystemCredential(
        activity: FragmentActivity,
        title: String = "家长身份验证",
        subtitle: String = "请验证妈妈的指纹或输入手机锁屏密码",
        onSuccess: () -> Unit,
        onFallbackToPin: (reason: String) -> Unit
    ) {
        if (!hasSystemCredential(activity)) {
            onFallbackToPin("当前手机尚未设置系统锁屏密码或指纹，请使用哥哥管理员密码验证")
            return
        }

        val biometricManager = BiometricManager.from(activity)
        val executor = ContextCompat.getMainExecutor(activity)

        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    // 用户主动点返回取消时不弹烦人的错误，其他硬件异常可提示用管理员 PIN 兜底
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        onFallbackToPin("系统验证未完成（$errString），可改用管理员密码")
                    }
                }
            }
        )

        // 根据安卓系统 API 版本构建最稳妥的认证参数
        val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11+（含当前红米 Android 12）：BIOMETRIC_WEAK (0xFF) 已包含强/弱生物识别，配合 DEVICE_CREDENTIAL 支持指纹/人脸/锁屏密码二合一
            val authenticators = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
            if (biometricManager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS) {
                promptInfoBuilder.setAllowedAuthenticators(authenticators)
                prompt.authenticate(promptInfoBuilder.build())
                return
            }
        } else {
            // Android 8.0 ~ 10 老机型兼容分支：启用 setDeviceCredentialAllowed(true)
            @Suppress("DEPRECATION")
            promptInfoBuilder.setDeviceCredentialAllowed(true)
            prompt.authenticate(promptInfoBuilder.build())
            return
        }

        onFallbackToPin("无法调起系统生物识别，请使用哥哥管理员密码验证")
    }
}
