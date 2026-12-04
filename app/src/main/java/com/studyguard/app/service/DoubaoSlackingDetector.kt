package com.studyguard.app.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 【Stage 5 深度升级：基于红米真机「豆包」真实控件树结构的频道硬核封堵器】
 */
object DoubaoSlackingDetector {

    val DEFAULT_SLACKING_KEYWORDS = setOf(
        "智能体广场",
        "发现智能体",
        "发现 AI 智能体",
        "角色扮演",
        "恋爱模拟",
        "修仙",
        "爽文",
        "免费小说",
        "在线观看",
        "刷一刷",
        "小剧场",
        "音乐生成",
        "视频生成",
        "图片生成",
        "王者荣耀",
        "和平精英",
        "蛋仔派对",
        "火影忍者",
        "原神"
    )

    // 允许停留在顶部标题 com.larus.nova:id/title 的合法学习助手名称
    private val ALLOWED_DOUBAO_CHAT_TITLES = setOf(
        "豆包",
        "拍题答疑",
        "拍照答疑",
        "作业批改",
        "口算批改",
        "作文批改",
        "英语学习",
        "豆包爱学"
    )

    private val ENTERTAINMENT_SELECTED_TABS = setOf(
        "发现",
        "智能体",
        "广场",
        "音乐",
        "AI 创作"
    )

    // 侧边栏抽屉、智能体广场或娱乐面板特有的入口文案
    private val STRICT_CHANNEL_ENTRANCE_TEXTS = setOf(
        "发现 AI 智能体",
        "发现智能体",
        "智能体广场",
        "创建智能体",
        "探索智能体",
        "搜索对话或智能体",
        "AI 音乐",
        "音乐生成",
        "视频生成"
    )

    data class UiNodeText(
        val text: String,
        val isSelected: Boolean = false,
        val viewId: String = "",
        val className: String = "",
        val visibleChildCount: Int = 0
    )

    /**
     * 【严格锁死豆包频道模式】检测：
     * 一旦返回非 null 原因字符串，无障碍服务立即执行 `GLOBAL_ACTION_BACK` 将弟弟强制弹回豆包主对话页！
     */
    fun detectStrictChannelViolation(
        nodes: List<UiNodeText>,
        customKeywords: Set<String> = DEFAULT_SLACKING_KEYWORDS
    ): String? {
        for (node in nodes) {
            // 1. 检测左侧边栏频道抽屉是否被拉开（DrawerLayout 正常仅 1 个可见主视图；拉开抽屉时可见子视图 >= 2）
            if (node.viewId.endsWith(":id/side_bar_layout") && node.visibleChildCount >= 2) {
                return "已禁止打开豆包侧边栏切换频道"
            }

            // 2. 检测顶部对话标题是否处于非「豆包/拍题答疑」的其他娱乐智能体
            if (node.viewId.endsWith(":id/title")) {
                val titleText = node.text.trim()
                if (titleText.isNotEmpty() && titleText !in ALLOWED_DOUBAO_CHAT_TITLES) {
                    return "已禁止使用娱乐智能体「$titleText」"
                }
            }

            // 3. 检测是否点开了豆包内置网页浏览器（防在豆包里发链接跳网页看小说/看视频）
            if (node.className.contains("WebView", ignoreCase = true)) {
                return "已禁止在豆包内浏览外部网页"
            }

            // 4. 检测智能体广场、创建智能体、音乐/视频生成等非作业页面特征
            val trimmed = node.text.trim()
            if (trimmed in STRICT_CHANNEL_ENTRANCE_TEXTS) {
                return "已禁止进入豆包「$trimmed」频道"
            }
        }

        return detectSlackingReason(nodes, customKeywords)
    }

    /**
     * 轻度摸鱼检测（仅提示与记录）
     */
    fun detectSlackingReason(
        nodes: List<UiNodeText>,
        customKeywords: Set<String> = DEFAULT_SLACKING_KEYWORDS
    ): String? {
        for (node in nodes) {
            val trimmed = node.text.trim()
            if (node.isSelected && trimmed in ENTERTAINMENT_SELECTED_TABS) {
                return "进入豆包「$trimmed」娱乐频道"
            }
        }

        for (node in nodes) {
            val content = node.text
            if (content.isBlank()) continue
            for (keyword in customKeywords) {
                if (keyword.isNotBlank() && content.contains(keyword, ignoreCase = true)) {
                    return "触发非作业内容「$keyword」"
                }
            }
        }
        return null
    }

    /**
     * 从真实安卓窗口根节点提取结构化节点快照（精确统计屏幕可见且有实际面积的子视图数量）
     */
    fun extractNodesFromWindow(root: AccessibilityNodeInfo?): List<UiNodeText> {
        if (root == null) return emptyList()
        val result = ArrayList<UiNodeText>(80)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)

        val tempRect = Rect()
        var visited = 0
        val maxNodes = 160

        while (queue.isNotEmpty() && visited < maxNodes) {
            val node = queue.removeFirst()
            visited++

            val viewId = try {
                node.viewIdResourceName.orEmpty()
            } catch (_: Exception) {
                ""
            }
            val clsName = node.className?.toString().orEmpty()
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val selected = node.isSelected
            val totalChildren = node.childCount

            var visibleChildren = 0
            for (i in 0 until totalChildren) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (child != null && child.isVisibleToUser) {
                    child.getBoundsInScreen(tempRect)
                    if (tempRect.width() > 40 && tempRect.height() > 40) {
                        visibleChildren++
                    }
                    queue.add(child)
                }
            }

            if (text.isNotEmpty() ||
                (desc.isNotEmpty() && selected) ||
                viewId.endsWith(":id/side_bar_layout") ||
                viewId.endsWith(":id/title") ||
                clsName.contains("WebView", ignoreCase = true)
            ) {
                result.add(
                    UiNodeText(
                        text = if (text.isNotEmpty()) text else desc,
                        isSelected = selected,
                        viewId = viewId,
                        className = clsName,
                        visibleChildCount = visibleChildren
                    )
                )
            }
        }
        return result
    }

    private val SETTINGS_AND_SECURITY_PACKAGES = setOf(
        "com.android.settings",
        "com.miui.securitycenter",
        "com.lbe.security.miui",
        "com.coloros.safecenter",
        "com.oplus.appdetail",
        "com.vivo.abe"
    )

    private val PACKAGE_INSTALLER_PACKAGES = setOf(
        "com.miui.packageinstaller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller"
    )

    private val LAUNCHER_PACKAGES = setOf(
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.android.launcher3",
        "com.huawei.android.launcher",
        "com.oppo.launcher",
        "com.bbk.launcher2",
        "com.sec.android.app.launcher"
    )

    fun isTamperWatchPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return packageName in SETTINGS_AND_SECURITY_PACKAGES ||
            packageName in PACKAGE_INSTALLER_PACKAGES ||
            packageName in LAUNCHER_PACKAGES ||
            packageName.contains("packageinstaller", ignoreCase = true)
    }

    fun isTamperingWithStudyGuardSettings(
        packageName: String?,
        className: String?,
        nodes: List<UiNodeText>
    ): Boolean {
        if (!isTamperWatchPackage(packageName)) {
            return false
        }

        if (!className.isNullOrBlank() &&
            (className.contains("ConfirmLock", ignoreCase = true) ||
                className.contains("Biometric", ignoreCase = true))
        ) {
            return false
        }

        val allTexts = nodes.map { it.text }.filter { it.isNotBlank() }
        val mentionsOurApp = allTexts.any {
            it.contains("作业守卫") || it.contains("com.studyguard.app")
        }
        if (!mentionsOurApp) return false

        val isDeactivatingAdmin = allTexts.any { it.contains("取消激活") || it.contains("解除激活") }
        val isActivatingAdmin = allTexts.any { it.contains("激活此设备管理员") || it == "激活" }
        if (isActivatingAdmin && !isDeactivatingAdmin) {
            return false
        }

        val sanitizedTexts = allTexts.map { it.replace("防卸载", "").replace("如需卸载", "") }

        // 1. 桌面长按卸载弹窗 / 卸载快捷菜单：严格限定为针对本应用的弹窗，避免误拦妈妈在桌面卸载其他 App
        if (packageName in LAUNCHER_PACKAGES) {
            val directSelfUninstallPrompt = sanitizedTexts.any { text ->
                (text.contains("作业守卫") || text.contains("com.studyguard.app")) &&
                    (text.contains("卸载") || text.contains("删除") || text.contains("停用") || text.contains("设备管理"))
            }
            val focusedUninstallDialog = allTexts.size <= 16 && sanitizedTexts.any { text ->
                text.contains("卸载") || text.contains("删除应用") || text.contains("彻底删除") || text.contains("取消激活")
            }
            return directSelfUninstallPrompt || focusedUninstallDialog
        }

        // 2. 系统包安装卸载器弹窗（桌面长按点卸载后弹出的系统确认框）：放行正常安装/更新，拦截一切卸载动作
        if (packageName in PACKAGE_INSTALLER_PACKAGES ||
            packageName?.contains("packageinstaller", ignoreCase = true) == true
        ) {
            val isInstallOnly = sanitizedTexts.any { it.contains("安装") || it.contains("更新") } &&
                sanitizedTexts.none { it.contains("卸载") || it.contains("删除") || it.contains("取消激活") }
            if (isInstallOnly) return false

            return sanitizedTexts.any { text ->
                text.contains("卸载") ||
                    text.contains("删除") ||
                    text.contains("停用") ||
                    text.contains("取消激活") ||
                    text.contains("解除激活")
            }
        }

        // 3. 系统设置 / 小米手机管家 / 权限管理
        val dangerActionWords = listOf(
            "强行停止",
            "结束运行",
            "停止服务",
            "关闭服务",
            "清除数据",
            "卸载",
            "停用",
            "取消激活",
            "解除激活"
        )
        val hasDangerButton = sanitizedTexts.any { text ->
            dangerActionWords.any { word -> text.contains(word) }
        }
        val isAccessibilityDetailPage = allTexts.any { it.contains("妈妈日常使用期间处于静默免打扰状态") }

        return hasDangerButton || isAccessibilityDetailPage
    }
}
