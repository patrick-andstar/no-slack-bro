package com.studyguard.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import com.studyguard.app.data.GuardCoordinator
import com.studyguard.app.data.GuardMode
import com.studyguard.app.data.GuardPreferences
import com.studyguard.app.data.GuardStateSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 【Stage 5 终极完全体】StudyGuardAccessibilityService：
 * 1. 妈妈日常模式：0 隐私采集；支持「晚间打开豆包防忘自动上锁」与「自身防篡改保护」；
 * 2. 弟弟作业模式：非白名单 App + MIUI 悬浮小窗 0 毫秒全屏遮罩秒拦；
 * 3. 豆包频道硬核封堵：350ms 极速检测左侧边栏抽屉、其他娱乐智能体、内置网页 WebView 与发现广场，
 *    一旦点开立即自动发返回键（或重置回官方豆包新对话）强制弹回作业对话页！
 */
class StudyGuardAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var guardPrefs: GuardPreferences
    private lateinit var overlayManager: BlockOverlayManager

    @Volatile
    private var currentSnapshot: GuardStateSnapshot = GuardStateSnapshot()

    @Volatile
    private var currentForegroundPkg: String = ""

    private var serviceConnectedElapsedMs: Long = 0L

    private var lastBlockedPackage: String = ""
    private var lastBlockedElapsedMs: Long = 0L

    private var lastDoubaoScanElapsedMs: Long = 0L
    private var lastDoubaoBackActionElapsedMs: Long = 0L
    private var lastSlackingReason: String = ""
    private var lastSlackingRecordElapsedMs: Long = 0L

    private var lastSyncedGraceState: Boolean? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceConnectedElapsedMs = SystemClock.elapsedRealtime()
        guardPrefs = GuardPreferences(applicationContext)
        overlayManager = BlockOverlayManager(this)

        serviceScope.launch {
            guardPrefs.ensureTotpSecretInitialized()
        }

        serviceScope.launch {
            guardPrefs.stateFlow.collectLatest { snapshot ->
                currentSnapshot = snapshot
                val isInGrace = System.currentTimeMillis() < snapshot.tamperGraceUntilEpochMs
                syncDeviceOwnerLockIfChanged(isInGrace)
                if (snapshot.mode == GuardMode.IDLE) {
                    overlayManager.dismiss()
                    GuardForegroundService.stop(applicationContext)
                } else {
                    GuardForegroundService.start(applicationContext)
                    if (snapshot.activeSessionId <= 0L) {
                        GuardCoordinator.ensureActiveSessionIfNeeded(applicationContext)
                    }
                }
            }
        }

        // 每 2 秒精准计量弟弟在「豆包」前台亮屏停留秒数，并在家长宽限期到期时自动恢复 Device Owner 系统锁
        serviceScope.launch {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            while (isActive) {
                delay(2000L)
                val snap = currentSnapshot
                val isInGrace = System.currentTimeMillis() < snap.tamperGraceUntilEpochMs
                syncDeviceOwnerLockIfChanged(isInGrace)

                if (snap.mode == GuardMode.STUDY_LOCKED && powerManager?.isInteractive == true) {
                    val activePkg = try {
                        rootInActiveWindow?.packageName?.toString()
                    } catch (_: Exception) {
                        null
                    } ?: currentForegroundPkg

                    if (activePkg == GuardStateSnapshot.DOUBAO_PACKAGE) {
                        GuardCoordinator.addDoubaoActiveSeconds(applicationContext, snap, 2L)
                    }
                }
            }
        }
    }

    private fun syncDeviceOwnerLockIfChanged(isInParentGrace: Boolean) {
        if (lastSyncedGraceState == isInParentGrace) return
        lastSyncedGraceState = isInParentGrace
        DeviceProtectionHelper.syncDeviceOwnerHardening(applicationContext, isInParentGrace)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val snapshot = currentSnapshot
        val nowWallMs = System.currentTimeMillis()
        val nowElapsedMs = SystemClock.elapsedRealtime()

        // 1. 临时放行倒计时到期自动恢复锁机
        if (snapshot.mode == GuardMode.TEMP_UNLOCKED &&
            snapshot.tempUnlockUntilEpochMs > 0L &&
            nowWallMs >= snapshot.tempUnlockUntilEpochMs
        ) {
            serviceScope.launch { guardPrefs.relockFromTempUnlock() }
            return
        }

        val eventPkg = event.packageName?.toString()
        val eventClass = event.className?.toString()

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !eventPkg.isNullOrBlank() &&
            eventPkg != "com.android.systemui" &&
            eventPkg !in getEnabledInputMethodPackages()
        ) {
            currentForegroundPkg = eventPkg
        }

        // 2. 自身防篡改与防卸载常驻保护（含系统设置、小米手机管家、系统卸载器与桌面长按卸载弹窗）
        val isPastStartupGrace = (nowElapsedMs - serviceConnectedElapsedMs) > 5000L
        val isInParentTamperGrace = nowWallMs < snapshot.tamperGraceUntilEpochMs
        if (snapshot.hasAdminPin && snapshot.selfTamperProtection &&
            isPastStartupGrace && !isInParentTamperGrace
        ) {
            if (DoubaoSlackingDetector.isTamperWatchPackage(eventPkg)) {
                val activeNodes = DoubaoSlackingDetector.extractNodesFromWindow(rootInActiveWindow)
                if (DoubaoSlackingDetector.isTamperingWithStudyGuardSettings(eventPkg, eventClass, activeNodes)) {
                    interceptTamperAttempt(snapshot)
                    return
                }
                val sourceRoot = try {
                    var cursor = event.source
                    while (cursor?.parent != null) {
                        cursor = cursor.parent
                    }
                    cursor
                } catch (_: Exception) {
                    null
                }
                if (sourceRoot != null && sourceRoot != rootInActiveWindow) {
                    val sourceNodes = DoubaoSlackingDetector.extractNodesFromWindow(sourceRoot)
                    if (DoubaoSlackingDetector.isTamperingWithStudyGuardSettings(eventPkg, eventClass, sourceNodes)) {
                        interceptTamperAttempt(snapshot)
                        return
                    }
                }
            }
        }

        // 3. 【Stage 5 新增】晚间打开豆包防忘自动上锁（当处于妈妈日常模式 IDLE，但在晚间作业时段打开了豆包时自动锁机！）
        if (snapshot.mode == GuardMode.IDLE) {
            if (snapshot.hasAdminPin && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                NightAutoGuardEvaluator.shouldAutoTriggerForDoubao(
                    autoNightGuardEnabled = snapshot.autoNightGuardEnabled,
                    foregroundPackage = eventPkg,
                    doubaoPackage = GuardStateSnapshot.DOUBAO_PACKAGE,
                    currentMinuteOfDay = NightAutoGuardEvaluator.currentMinuteOfDay(nowWallMs),
                    startMinuteOfDay = snapshot.nightStartMinuteOfDay,
                    endMinuteOfDay = snapshot.nightEndMinuteOfDay,
                    nowEpochMs = nowWallMs,
                    postUnlockCooldownUntilMs = snapshot.postUnlockNightCooldownUntilMs
                )
            ) {
                serviceScope.launch {
                    if (GuardCoordinator.startStudySession(applicationContext, "晚间打开豆包自动守护")) {
                        overlayManager.showSlackingWarningBanner(
                            reason = "检测到晚间使用豆包，已自动开启作业守护",
                            subHint = "如需退出，可返回作业守卫验证家长身份"
                        )
                    }
                }
            }
            return
        }

        // 临时放行休息期间放行所有普通应用
        if (snapshot.mode != GuardMode.STUDY_LOCKED) {
            return
        }

        val enabledImePkgs = getEnabledInputMethodPackages()

        // 4. 作业模式下：针对窗口切换/多窗口事件做严格白名单检查
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            if (!eventPkg.isNullOrBlank() &&
                !WhitelistEvaluator.isPackageAllowedInStudyMode(
                    packageName = eventPkg,
                    className = eventClass,
                    userWhitelist = snapshot.whitelistedPackages,
                    enabledImePackages = enabledImePkgs
                )
            ) {
                interceptBlockedPackage(eventPkg, snapshot)
                return
            }

            val interactiveWindows = try {
                windows
            } catch (_: Exception) {
                null
            }
            interactiveWindows?.forEach { windowInfo ->
                if (windowInfo.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    val winPkg = windowInfo.root?.packageName?.toString()
                    if (!winPkg.isNullOrBlank() &&
                        !WhitelistEvaluator.isPackageAllowedInStudyMode(
                            packageName = winPkg,
                            className = null,
                            userWhitelist = snapshot.whitelistedPackages,
                            enabledImePackages = enabledImePkgs
                        )
                    ) {
                        interceptBlockedPackage(winPkg, snapshot)
                        return
                    }
                }
            }
        }

        // 5. 【你的建议升级：豆包内部频道硬核封堵 / 摸鱼检测】
        if ((snapshot.strictDoubaoChannelLock || snapshot.doubaoSlackingCheckEnabled) &&
            eventPkg == GuardStateSnapshot.DOUBAO_PACKAGE
        ) {
            // 严格锁死频道模式下采用 350ms 敏捷扫描，做到刚拉开侧边栏/刚点开网页就瞬间弹回！
            val scanIntervalMs = if (snapshot.strictDoubaoChannelLock) 350L else 1800L
            if (nowElapsedMs - lastDoubaoScanElapsedMs >= scanIntervalMs) {
                lastDoubaoScanElapsedMs = nowElapsedMs
                val activeRoot = rootInActiveWindow
                if (activeRoot?.packageName?.toString() == GuardStateSnapshot.DOUBAO_PACKAGE) {
                    val nodes = DoubaoSlackingDetector.extractNodesFromWindow(activeRoot)

                    if (snapshot.strictDoubaoChannelLock) {
                        val violation = DoubaoSlackingDetector.detectStrictChannelViolation(
                            nodes = nodes,
                            customKeywords = snapshot.slackingKeywords
                        )
                        if (violation != null) {
                            enforceDoubaoStayInHomeworkChat(activeRoot, violation, snapshot, nowElapsedMs)
                        }
                    } else if (snapshot.doubaoSlackingCheckEnabled) {
                        val reason = DoubaoSlackingDetector.detectSlackingReason(
                            nodes = nodes,
                            customKeywords = snapshot.slackingKeywords
                        )
                        if (reason != null && !isDuplicateSlackingRecord(reason, nowElapsedMs)) {
                            overlayManager.showSlackingWarningBanner(
                                reason = reason,
                                subHint = "请专注改作业，本次浏览已自动计入今晚报告"
                            )
                            GuardCoordinator.recordDoubaoSlacking(applicationContext, snapshot, reason)
                        }
                    }
                }
            }
        }
    }

    /**
     * 硬核把弟弟弹回豆包官方作业对话页：
     * - 如果误在第三方娱乐智能体对话里（且屏幕上存在「创建新对话」按钮），优先尝试点击重置新对话，否则发送系统返回键关闭抽屉/网页/发现页！
     */
    private fun enforceDoubaoStayInHomeworkChat(
        activeRoot: AccessibilityNodeInfo,
        violationReason: String,
        snapshot: GuardStateSnapshot,
        nowElapsedMs: Long
    ) {
        if (nowElapsedMs - lastDoubaoBackActionElapsedMs >= 650L) {
            lastDoubaoBackActionElapsedMs = nowElapsedMs

            var handledByNewChatClick = false
            if (violationReason.contains("娱乐智能体")) {
                val newChatNodes = try {
                    activeRoot.findAccessibilityNodeInfosByViewId(
                        "com.larus.nova:id/larus_chat_top_left_create_new_cvs"
                    )
                } catch (_: Exception) {
                    null
                }
                val btn = newChatNodes?.firstOrNull { it.isClickable }
                if (btn != null) {
                    handledByNewChatClick = btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }

            if (!handledByNewChatClick) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            overlayManager.showSlackingWarningBanner(
                reason = violationReason,
                subHint = "已自动退回豆包作业对话，并记录至今日报告"
            )
        }

        if (!isDuplicateSlackingRecord(violationReason, nowElapsedMs)) {
            GuardCoordinator.recordDoubaoSlacking(applicationContext, snapshot, violationReason)
        }
    }

    private fun isDuplicateSlackingRecord(reason: String, nowElapsedMs: Long): Boolean {
        val duplicate = (reason == lastSlackingReason) && (nowElapsedMs - lastSlackingRecordElapsedMs < 15_000L)
        if (!duplicate) {
            lastSlackingReason = reason
            lastSlackingRecordElapsedMs = nowElapsedMs
        }
        return duplicate
    }

    private fun interceptBlockedPackage(packageName: String, snapshot: GuardStateSnapshot) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val isDuplicateBurst = (packageName == lastBlockedPackage) && (nowElapsed - lastBlockedElapsedMs < 1200L)
        lastBlockedPackage = packageName
        lastBlockedElapsedMs = nowElapsed

        val readableName = resolveAppLabel(packageName)
        overlayManager.showAppBlock(readableName)
        if (!isDuplicateBurst) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            GuardCoordinator.recordBlockedApp(applicationContext, snapshot, readableName)
        }
    }

    private fun interceptTamperAttempt(snapshot: GuardStateSnapshot) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val isDuplicateBurst = ("tamper" == lastBlockedPackage) && (nowElapsed - lastBlockedElapsedMs < 1200L)
        lastBlockedPackage = "tamper"
        lastBlockedElapsedMs = nowElapsed

        overlayManager.showTamperProtectionBlock()
        if (!isDuplicateBurst) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            GuardCoordinator.recordTamperAttempt(applicationContext, snapshot)
        }
    }

    private fun getEnabledInputMethodPackages(): Set<String> {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return emptySet()
        return try {
            imm.enabledInputMethodList.mapNotNull { it.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val pm = packageManager
            val appInfo = pm.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            pm.getApplicationLabel(appInfo).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    override fun onInterrupt() {
        overlayManager.dismiss()
    }

    override fun onDestroy() {
        overlayManager.dismiss()
        serviceScope.cancel()
        super.onDestroy()
    }
}
