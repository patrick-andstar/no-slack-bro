package com.studyguard.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Stage 0 本地单元测试验证：无需启动安卓手机或模拟器，直接在 Mac JVM 上极速运行
 */
class StageZeroSanityTest {
    @Test
    fun toolchain_math_isCorrect() {
        assertEquals(4, 2 + 2)
    }
}
