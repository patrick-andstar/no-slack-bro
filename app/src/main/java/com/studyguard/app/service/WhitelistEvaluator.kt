package com.studyguard.app.service

/**
 * 【边做边学 · Stage 2 知识点 2：将核心判断逻辑抽离为纯 Kotlin 类】
 * 把“哪个包该放行、哪个包该拦截”写成不依赖 Android Context 的纯函数，有两个巨大好处：
 * 1. 逻辑一目了然，不会和系统回调搅在一起；
 * 2. 可以直接在 Mac 上跑毫秒级单元测试，确保绝不会误拦输入法、电话或妈妈的指纹验证框！
 */
object WhitelistEvaluator {

    // 永远允许的系统底层与应急通信包名（防止误拦来电、系统音量条、桌面、权限框与本应用自身）
    val SYSTEM_ESSENTIAL_PACKAGES = setOf(
        "com.studyguard.app",                       // 我们自己的「作业守卫」必须永远放行！
        "android",                                  // 安卓系统核心框架弹窗
        "com.miui.rom",
        "com.android.systemui",                     // 状态栏、音量条、系统指纹验证浮层
        "com.miui.home",                            // 红米系统桌面（允许回桌面点作业守卫解锁，点其他图标会瞬间被拦）
        "com.android.incallui",                     // 通话中界面（妈妈有急电打进来绝不能拦！）
        "com.android.server.telecom",               // 电信通话服务
        "com.android.phone",                        // 电话服务
        "com.google.android.permissioncontroller",  // 系统权限授权框
        "com.android.permissioncontroller",
        "com.lbe.security.miui",                    // MIUI 权限管理弹窗
        "com.miui.securitycore",                    // MIUI 系统生物识别/安全验证组件
        "com.fingerprints.serviceext",              // 指纹硬件扩展服务
        // 真机查出的红米内置输入法兜底（运行时还会动态合并 InputMethodManager 里的所有启用输入法）
        "com.iflytek.inputmethod.miui",
        "com.sohu.inputmethod.sogou.xiaomi",
        "com.miui.securityinputmethod"
    )

    // 当妈妈点击「指纹/锁屏密码退出」时，部分机型会拉起 com.android.settings 里的锁屏密码确认页
    // 识别这些系统级密码确认类名，放行妈妈输锁屏密码，同时依然拦住弟弟平时乱进系统设置！
    private val SYSTEM_CREDENTIAL_CLASS_KEYWORDS = listOf(
        "ConfirmLockPattern",
        "ConfirmLockPassword",
        "ConfirmDeviceCredential",
        "BiometricPrompt",
        "Fingerprint"
    )

    /**
     * 判断某个前台窗口在「弟弟作业专注模式」下是否允许展示
     *
     * @param packageName 当前窗口所属应用的包名
     * @param className 当前窗口的类名（可选，用于放行系统锁屏密码验证框）
     * @param userWhitelist 用户配置的学习白名单包名集合（默认含豆包 com.larus.nova）
     * @param enabledImePackages 当前系统已启用的所有输入法包名集合
     */
    fun isPackageAllowedInStudyMode(
        packageName: String?,
        className: String? = null,
        userWhitelist: Set<String>,
        enabledImePackages: Set<String> = emptySet()
    ): Boolean {
        if (packageName.isNullOrBlank()) return true

        // 1. 本应用与核心系统基础组件直接放行
        if (packageName in SYSTEM_ESSENTIAL_PACKAGES) return true

        // 2. 动态识别的输入法（打字弹键盘）直接放行
        if (packageName in enabledImePackages) return true

        // 3. 用户显式允许的学习白名单（如豆包 com.larus.nova）放行
        if (packageName in userWhitelist) return true

        // 4. 特殊放行：如果是在验证手机锁屏密码/指纹（如 ConfirmLockPassword），允许妈妈完成解锁
        if (packageName == "com.android.settings" && !className.isNullOrBlank()) {
            if (SYSTEM_CREDENTIAL_CLASS_KEYWORDS.any { className.contains(it, ignoreCase = true) }) {
                return true
            }
        }

        // 其余一切娱乐、社交、短视频、浏览器、系统设置等全部拦截！
        return false
    }
}
