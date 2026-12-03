package com.studyguard.app

import com.studyguard.app.service.DoubaoSlackingDetector
import com.studyguard.app.service.DoubaoSlackingDetector.UiNodeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stage 3 单元测试：验证豆包内部摸鱼检测算法与系统设置防篡改识别逻辑
 */
class StageThreeSlackingAndTamperTest {

    @Test
    fun doubaoDetector_catchesSelectedDiscoverTab() {
        val nodes = listOf(
            UiNodeText("对话", isSelected = false),
            UiNodeText("发现", isSelected = true),
            UiNodeText("我的", isSelected = false)
        )
        val reason = DoubaoSlackingDetector.detectSlackingReason(nodes)
        assertEquals("进入豆包「发现」娱乐频道", reason)
    }

    @Test
    fun doubaoDetector_ignoresUnselectedDiscoverTabDuringNormalHomework() {
        // 正常在「对话」Tab 拍数学题，底部虽然也有未选中的“发现”按钮，绝不能误报！
        val nodes = listOf(
            UiNodeText("请帮我检查这道二元一次方程组的解法是否正确", isSelected = false),
            UiNodeText("对话", isSelected = true),
            UiNodeText("发现", isSelected = false)
        )
        val reason = DoubaoSlackingDetector.detectSlackingReason(nodes)
        assertNull(reason)
    }

    @Test
    fun doubaoDetector_catchesRoleplayAndEntertainmentKeywords() {
        val nodes = listOf(
            UiNodeText("对话", isSelected = true),
            UiNodeText("热门角色扮演 · 开启你的修仙逆袭之旅", isSelected = false)
        )
        val reason = DoubaoSlackingDetector.detectSlackingReason(nodes)
        assertNotNull(reason)
        assertTrue(reason!!.contains("角色扮演") || reason.contains("修仙"))
    }

    @Test
    fun tamperDetector_blocksForceStopAndDeactivateAdmin_butAllowsInitialActivationAndWifi() {
        // 1. 弟弟点进小米手机管家「作业守卫」应用信息页想强行停止 -> 必须拦截！
        val miuiAppDetailNodes = listOf(
            UiNodeText("应用信息"),
            UiNodeText("作业守卫"),
            UiNodeText("结束运行"),
            UiNodeText("卸载")
        )
        assertTrue(
            DoubaoSlackingDetector.isTamperingWithStudyGuardSettings(
                packageName = "com.miui.securitycenter",
                className = "com.miui.appmanager.ApplicationsDetailsActivity",
                nodes = miuiAppDetailNodes
            )
        )

        // 2. 弟弟点进设备管理器想“取消激活” -> 必须拦截！
        val deactivateAdminNodes = listOf(
            UiNodeText("作业守卫 · 防卸载保护"),
            UiNodeText("取消激活此设备管理员应用")
        )
        assertTrue(
            DoubaoSlackingDetector.isTamperingWithStudyGuardSettings(
                packageName = "com.android.settings",
                className = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
                nodes = deactivateAdminNodes
            )
        )

        // 3. 家长首次点击“激活此设备管理员应用” -> 绝不能拦！
        val activateAdminNodes = listOf(
            UiNodeText("作业守卫 · 防卸载保护"),
            UiNodeText("激活此设备管理员应用")
        )
        assertFalse(
            DoubaoSlackingDetector.isTamperingWithStudyGuardSettings(
                packageName = "com.android.settings",
                className = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
                nodes = activateAdminNodes
            )
        )

        // 4. 妈妈日常进系统设置连 Wi-Fi 或清理微信缓存 -> 完全放行！
        val normalWifiNodes = listOf(
            UiNodeText("WLAN"),
            UiNodeText("已连接家庭网络")
        )
        assertFalse(
            DoubaoSlackingDetector.isTamperingWithStudyGuardSettings(
                packageName = "com.android.settings",
                className = "com.android.settings.SubSettings",
                nodes = normalWifiNodes
            )
        )
    }
}
