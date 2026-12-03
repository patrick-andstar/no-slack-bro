package com.studyguard.app

import com.studyguard.app.data.GuardMode
import com.studyguard.app.security.AuthHelper
import com.studyguard.app.ui.formatDurationHms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stage 1 单元测试：验证密码哈希校验、状态枚举解析与倒计时格式化
 */
class StageOneAuthAndStateTest {

    @Test
    fun pinHash_isDeterministicAndSalted() {
        val hash1 = AuthHelper.hashPin("123456")
        val hash2 = AuthHelper.hashPin("123456")
        val otherHash = AuthHelper.hashPin("654321")

        assertEquals(64, hash1.length) // SHA-256 hex 固定 64 字符
        assertEquals(hash1, hash2)
        assertNotEquals(hash1, otherHash)
        assertTrue(AuthHelper.verifyPin("123456", hash1))
        assertTrue(AuthHelper.verifyPin(" 123456 ", hash1))
        assertFalse(AuthHelper.verifyPin("000000", hash1))
        assertFalse(AuthHelper.verifyPin("", hash1))
    }

    @Test
    fun guardMode_parsesSafelyWithFallback() {
        assertEquals(GuardMode.IDLE, GuardMode.fromName(null))
        assertEquals(GuardMode.IDLE, GuardMode.fromName("UNKNOWN"))
        assertEquals(GuardMode.STUDY_LOCKED, GuardMode.fromName("STUDY_LOCKED"))
        assertEquals(GuardMode.TEMP_UNLOCKED, GuardMode.fromName("TEMP_UNLOCKED"))
    }

    @Test
    fun formatDurationHms_formatsCorrectly() {
        assertEquals("00:00:00", formatDurationHms(-500L))
        assertEquals("00:00:09", formatDurationHms(9_400L))
        assertEquals("00:15:00", formatDurationHms(15 * 60_000L))
        assertEquals("01:02:03", formatDurationHms((3600 + 120 + 3) * 1000L))
    }
}
