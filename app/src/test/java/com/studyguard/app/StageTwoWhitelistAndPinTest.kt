package com.studyguard.app

import com.studyguard.app.data.GuardStateSnapshot
import com.studyguard.app.security.AuthHelper
import com.studyguard.app.service.WhitelistEvaluator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stage 2 单元测试：验证管理员密码设置与白名单拦截逻辑
 */
class StageTwoWhitelistAndPinTest {

    @Test
    fun adminPin_isUnsetUntilConfigured() {
        val fresh = GuardStateSnapshot()
        assertFalse(fresh.hasAdminPin)
        assertFalse(AuthHelper.verifyPin("Example2468", fresh.adminPinHash))

        val configured = fresh.copy(adminPinHash = AuthHelper.hashPin("Example2468"))
        assertTrue(configured.hasAdminPin)
        assertTrue(AuthHelper.verifyPin("Example2468", configured.adminPinHash))
        assertFalse(AuthHelper.verifyPin("example2468", configured.adminPinHash))
    }

    @Test
    fun whitelistEvaluator_allowsDoubaoAndEssentialSystemComponents() {
        val whitelist = GuardStateSnapshot.DEFAULT_WHITELIST_PACKAGES
        val customIme = setOf("com.baidu.input_mi")

        // 允许豆包、本应用自身、桌面、来电、动态输入法
        assertTrue(WhitelistEvaluator.isPackageAllowedInStudyMode("com.larus.nova", null, whitelist, customIme))
        assertTrue(WhitelistEvaluator.isPackageAllowedInStudyMode("com.studyguard.app", null, whitelist, customIme))
        assertTrue(WhitelistEvaluator.isPackageAllowedInStudyMode("com.miui.home", null, whitelist, customIme))
        assertTrue(WhitelistEvaluator.isPackageAllowedInStudyMode("com.android.incallui", null, whitelist, customIme))
        assertTrue(WhitelistEvaluator.isPackageAllowedInStudyMode("com.baidu.input_mi", null, whitelist, customIme))
        assertTrue(WhitelistEvaluator.isPackageAllowedInStudyMode("com.sohu.inputmethod.sogou.xiaomi", null, whitelist, customIme))
    }

    @Test
    fun whitelistEvaluator_allowsSystemLockscreenCredentialButBlocksNormalSettings() {
        val whitelist = GuardStateSnapshot.DEFAULT_WHITELIST_PACKAGES

        // 妈妈解锁退出时系统弹出的锁屏密码验证框放行
        assertTrue(
            WhitelistEvaluator.isPackageAllowedInStudyMode(
                packageName = "com.android.settings",
                className = "com.android.settings.password.ConfirmLockPassword\$InternalActivity",
                userWhitelist = whitelist
            )
        )

        // 弟弟直接点进系统设置主页或应用详情页 -> 坚决拦截！
        assertFalse(
            WhitelistEvaluator.isPackageAllowedInStudyMode(
                packageName = "com.android.settings",
                className = "com.android.settings.MiuiSettings",
                userWhitelist = whitelist
            )
        )
        assertFalse(
            WhitelistEvaluator.isPackageAllowedInStudyMode(
                packageName = "com.miui.securitycenter",
                className = "com.miui.appmanager.ApplicationsDetailsActivity",
                userWhitelist = whitelist
            )
        )
    }

    @Test
    fun whitelistEvaluator_blocksEntertainmentSocialAndBrowsers() {
        val whitelist = GuardStateSnapshot.DEFAULT_WHITELIST_PACKAGES

        assertFalse(WhitelistEvaluator.isPackageAllowedInStudyMode("com.tencent.mm", null, whitelist)) // 微信
        assertFalse(WhitelistEvaluator.isPackageAllowedInStudyMode("com.ss.android.ugc.aweme", null, whitelist)) // 抖音
        assertFalse(WhitelistEvaluator.isPackageAllowedInStudyMode("com.tencent.tmgp.sgame", null, whitelist)) // 王者荣耀
        assertFalse(WhitelistEvaluator.isPackageAllowedInStudyMode("com.android.browser", null, whitelist)) // 浏览器
    }
}
