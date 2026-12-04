package com.studyguard.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.studyguard.app.data.GuardCoordinator
import com.studyguard.app.data.GuardMode
import com.studyguard.app.data.GuardPreferences
import com.studyguard.app.data.GuardStateSnapshot
import com.studyguard.app.data.StudySessionDatabase
import com.studyguard.app.security.AuthHelper
import com.studyguard.app.security.TotpHelper
import com.studyguard.app.security.TotpHelper.TotpGrantType
import com.studyguard.app.service.AccessibilityStatusHelper
import com.studyguard.app.service.DeviceProtectionHelper
import com.studyguard.app.service.NightAutoGuardEvaluator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun formatDurationHms(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}

@Composable
fun HomeScreen(
    activity: FragmentActivity,
    state: GuardStateSnapshot,
    guardPrefs: GuardPreferences,
    autoUnlockTrigger: Int = 0,
    tamperGraceTrigger: Int = 0
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val sessionDao = remember { StudySessionDatabase.getInstance(context).sessionDao() }
    val recentSessions by sessionDao.observeRecentSessions().collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedTabIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        guardPrefs.ensureTotpSecretInitialized()
    }

    var isAccessibilityEnabled by remember {
        mutableStateOf(AccessibilityStatusHelper.isAccessibilityServiceEnabled(context))
    }
    var isDeviceAdminActive by remember {
        mutableStateOf(DeviceProtectionHelper.isDeviceAdminActive(context))
    }
    var deviceOwnerStatus by remember {
        mutableStateOf(DeviceProtectionHelper.getDeviceOwnerStatus(context))
    }
    var isBatteryUnrestricted by remember {
        mutableStateOf(DeviceProtectionHelper.isIgnoringBatteryOptimizations(context))
    }

    DisposableEffect(lifecycleOwner, state.tamperGraceUntilEpochMs) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isAccessibilityEnabled = AccessibilityStatusHelper.isAccessibilityServiceEnabled(context)
                isDeviceAdminActive = DeviceProtectionHelper.isDeviceAdminActive(context)
                isBatteryUnrestricted = DeviceProtectionHelper.isIgnoringBatteryOptimizations(context)
                val inGrace = System.currentTimeMillis() < state.tamperGraceUntilEpochMs
                DeviceProtectionHelper.syncDeviceOwnerHardening(context, isInParentGrace = inGrace)
                deviceOwnerStatus = DeviceProtectionHelper.getDeviceOwnerStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showAdminPinDialog by remember { mutableStateOf(false) }
    var pinDialogHint by remember { mutableStateOf("") }
    var pinDialogForTamperGrace by remember { mutableStateOf(false) }
    var pendingPinProtectedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showWhitelistDialog by remember { mutableStateOf(false) }
    var showNightTimeDialog by remember { mutableStateOf(false) }
    var showDeviceOwnerGuideDialog by remember { mutableStateOf(false) }
    var showReleaseDeviceOwnerConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(autoUnlockTrigger) {
        if (autoUnlockTrigger > 0 && state.mode != GuardMode.IDLE) {
            selectedTabIndex = 0
            AuthHelper.authenticateWithSystemCredential(
                activity = activity,
                title = "收回手机 · 退出作业模式",
                subtitle = "请按妈妈的指纹或输入手机锁屏密码",
                onSuccess = {
                    scope.launch {
                        GuardCoordinator.stopStudySessionAndReport(context)
                        Toast.makeText(context, "验证通过！已恢复日常模式并生成战报", Toast.LENGTH_SHORT).show()
                    }
                },
                onFallbackToPin = { reason ->
                    pinDialogForTamperGrace = false
                    pendingPinProtectedAction = null
                    pinDialogHint = reason
                    showAdminPinDialog = true
                }
            )
        }
    }

    LaunchedEffect(tamperGraceTrigger) {
        if (tamperGraceTrigger > 0) {
            selectedTabIndex = 0
            AuthHelper.authenticateWithSystemCredential(
                activity = activity,
                title = "防篡改设置临时授权",
                subtitle = "验证通过后，2 分钟内允许修改本应用权限或卸载",
                onSuccess = {
                    scope.launch {
                        guardPrefs.grantTamperSettingsGrace(durationMinutes = 2)
                        DeviceProtectionHelper.syncDeviceOwnerHardening(context, isInParentGrace = true)
                        deviceOwnerStatus = DeviceProtectionHelper.getDeviceOwnerStatus(context)
                        Toast.makeText(context, "已授权！2 分钟内可前往系统设置修改权限或管理应用", Toast.LENGTH_LONG).show()
                    }
                },
                onFallbackToPin = { reason ->
                    pinDialogForTamperGrace = true
                    pendingPinProtectedAction = null
                    pinDialogHint = "$reason（仅支持固定管理员密码授权）"
                    showAdminPinDialog = true
                }
            )
        }
    }

    LaunchedEffect(state.mode, state.activeSessionId) {
        if (state.mode != GuardMode.IDLE && state.activeSessionId <= 0L) {
            GuardCoordinator.ensureActiveSessionIfNeeded(context)
        }
    }

    // 处于锁机态、或正在查看「远程与口令」动态码倒计时时，每秒跳动一次
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.mode, state.tempUnlockUntilEpochMs, state.tamperGraceUntilEpochMs, selectedTabIndex) {
        while (state.mode != GuardMode.IDLE ||
            state.tamperGraceUntilEpochMs > System.currentTimeMillis() ||
            selectedTabIndex == 2
        ) {
            nowMs = System.currentTimeMillis()
            if (state.mode == GuardMode.TEMP_UNLOCKED &&
                state.tempUnlockUntilEpochMs > 0L &&
                nowMs >= state.tempUnlockUntilEpochMs
            ) {
                guardPrefs.relockFromTempUnlock()
                Toast.makeText(context, "休息时间结束，已自动恢复作业专注模式", Toast.LENGTH_LONG).show()
            }
            delay(1000L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "🛡️ 作业守卫",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "妈妈安心借手机 · 弟弟专注改作业",
                    fontSize = 13.sp,
                    color = Color(0xFF667085)
                )
            }
            TextButton(onClick = { showChangePinDialog = true }) {
                Text(if (state.hasAdminPin) "改管理员密码" else "设置管理员密码", fontSize = 14.sp)
            }
        }

        TabRow(
            selectedTabIndex = selectedTabIndex,
            containerColor = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(12.dp))
        ) {
            Tab(
                selected = selectedTabIndex == 0,
                onClick = { selectedTabIndex = 0 },
                text = { Text("🛡️ 守护控制", fontWeight = FontWeight.SemiBold) }
            )
            Tab(
                selected = selectedTabIndex == 1,
                onClick = { selectedTabIndex = 1 },
                text = { Text("📊 作业记录", fontWeight = FontWeight.SemiBold) }
            )
            Tab(
                selected = selectedTabIndex == 2,
                onClick = { selectedTabIndex = 2 },
                text = { Text("🤖 远程与口令", fontWeight = FontWeight.SemiBold) }
            )
        }

        when (selectedTabIndex) {
            0 -> {
                RedmiProtectionChecklistCard(
                    isAccessibilityEnabled = isAccessibilityEnabled,
                    isDeviceAdminActive = isDeviceAdminActive,
                    deviceOwnerStatus = deviceOwnerStatus,
                    isBatteryUnrestricted = isBatteryUnrestricted,
                    tamperGraceRemainMs = (state.tamperGraceUntilEpochMs - nowMs).coerceAtLeast(0L),
                    onOpenAccessibility = { AccessibilityStatusHelper.openAccessibilitySettings(context) },
                    onActivateDeviceAdmin = { DeviceProtectionHelper.requestActivateDeviceAdmin(activity) },
                    onOpenDeviceOwnerGuide = { showDeviceOwnerGuideDialog = true },
                    onRequestTempGrace = {
                        val graceAct = {
                            scope.launch {
                                guardPrefs.grantTamperSettingsGrace(durationMinutes = 2)
                                DeviceProtectionHelper.syncDeviceOwnerHardening(context, isInParentGrace = true)
                                deviceOwnerStatus = DeviceProtectionHelper.getDeviceOwnerStatus(context)
                                Toast.makeText(context, "已放行系统设置 2 分钟，到点自动恢复锁死", Toast.LENGTH_LONG).show()
                            }
                            Unit
                        }
                        guardProtectedAction(
                            activity = activity,
                            state = state,
                            requireAuthEvenInIdle = true,
                            onAllowed = graceAct,
                            onNeedPin = {
                                pinDialogForTamperGrace = true
                                pendingPinProtectedAction = graceAct
                                pinDialogHint = "验证固定管理员密码后临时放行系统设置 2 分钟"
                                showAdminPinDialog = true
                            }
                        )
                    },
                    onRequestReleaseDeviceOwner = {
                        val releasePromptAct = {
                            showReleaseDeviceOwnerConfirmDialog = true
                        }
                        guardProtectedAction(
                            activity = activity,
                            state = state,
                            requireAuthEvenInIdle = true,
                            onAllowed = releasePromptAct,
                            onNeedPin = {
                                pinDialogForTamperGrace = true
                                pendingPinProtectedAction = releasePromptAct
                                pinDialogHint = "解除系统级防卸载保护需验证固定管理员密码"
                                showAdminPinDialog = true
                            }
                        )
                    },
                    onRequestIgnoreBattery = { DeviceProtectionHelper.requestIgnoreBatteryOptimizations(context) },
                    onOpenMiuiAutostart = { DeviceProtectionHelper.openMiuiAutostartSettings(context) }
                )

                StatusBannerCard(state = state, nowMs = nowMs)

                when (state.mode) {
                    GuardMode.IDLE -> {
                        Button(
                            onClick = {
                                if (!state.hasAdminPin) {
                                    showChangePinDialog = true
                                    return@Button
                                }
                                if (!isAccessibilityEnabled) {
                                    Toast.makeText(context, "请先在上方体检卡片开启「无障碍拦截服务」", Toast.LENGTH_LONG).show()
                                    AccessibilityStatusHelper.openAccessibilitySettings(context)
                                    return@Button
                                }
                                scope.launch {
                                    if (GuardCoordinator.startStudySession(context, "妈妈手动开启")) {
                                        launchDoubaoIfInstalled(context)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(66.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Text(
                                text = "📚 交给弟弟改作业（开启并打开豆包）",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                if (!state.hasAdminPin) {
                                    showChangePinDialog = true
                                    return@OutlinedButton
                                }
                                if (!isAccessibilityEnabled) {
                                    Toast.makeText(context, "提示：尚未开启无障碍服务，无法拦截其他应用", Toast.LENGTH_LONG).show()
                                }
                                scope.launch {
                                    if (GuardCoordinator.startStudySession(context, "手动开启测试")) {
                                        Toast.makeText(context, "已开启弟弟作业专注模式", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(text = "仅开启作业模式（留在当前页测试）", fontSize = 15.sp)
                        }
                    }

                    GuardMode.STUDY_LOCKED -> {
                        Button(
                            onClick = {
                                AuthHelper.authenticateWithSystemCredential(
                                    activity = activity,
                                    title = "收回手机 · 退出作业模式",
                                    subtitle = "请按妈妈的指纹或输入手机锁屏密码",
                                    onSuccess = {
                                        scope.launch {
                                            GuardCoordinator.stopStudySessionAndReport(context)
                                            Toast.makeText(context, "验证通过！已恢复日常模式并推送战报", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onFallbackToPin = { reason ->
                                        pinDialogForTamperGrace = false
                                        pendingPinProtectedAction = null
                                        pinDialogHint = reason
                                        showAdminPinDialog = true
                                    }
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(66.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00875A))
                        ) {
                            Text(
                                text = "👆 妈妈收回手机（指纹解锁并生成战报）",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { launchDoubaoIfInstalled(context) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("打开豆包", fontSize = 15.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    pinDialogForTamperGrace = false
                                    pendingPinProtectedAction = null
                                    pinDialogHint = "支持输入哥哥固定密码，或 6 位一次性动态放行码"
                                    showAdminPinDialog = true
                                },
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(52.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("🔑 哥哥密码 / 临时放行码", fontSize = 15.sp)
                            }
                        }
                    }

                    GuardMode.TEMP_UNLOCKED -> {
                        Button(
                            onClick = {
                                scope.launch {
                                    guardPrefs.relockFromTempUnlock()
                                    Toast.makeText(context, "已恢复作业专注模式", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("🔒 提前结束休息 · 立即恢复作业模式", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                AuthHelper.authenticateWithSystemCredential(
                                    activity = activity,
                                    title = "收回手机 · 退出守护",
                                    subtitle = "请按妈妈的指纹或输入手机锁屏密码",
                                    onSuccess = {
                                        scope.launch { GuardCoordinator.stopStudySessionAndReport(context) }
                                    },
                                    onFallbackToPin = { reason ->
                                        pinDialogForTamperGrace = false
                                        pendingPinProtectedAction = null
                                        pinDialogHint = reason
                                        showAdminPinDialog = true
                                    }
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("👆 妈妈收回手机（退出并生成战报）", fontSize = 15.sp)
                        }
                    }
                }

                ProtectionSwitchesCard(
                    state = state,
                    onOpenWhitelist = {
                        guardProtectedAction(
                            activity = activity,
                            state = state,
                            requireAuthEvenInIdle = false,
                            onAllowed = { showWhitelistDialog = true },
                            onNeedPin = {
                                pinDialogForTamperGrace = false
                                pendingPinProtectedAction = { showWhitelistDialog = true }
                                pinDialogHint = "验证管理员密码后修改白名单"
                                showAdminPinDialog = true
                            }
                        )
                    },
                    onToggleStrictDoubaoLock = { targetValue ->
                        val act = { scope.launch { guardPrefs.setStrictDoubaoChannelLock(targetValue) }; Unit }
                        guardProtectedAction(activity, state, requireAuthEvenInIdle = false, onAllowed = act, onNeedPin = {
                            pinDialogForTamperGrace = false
                            pendingPinProtectedAction = act
                            pinDialogHint = "验证管理员密码后修改设置"
                            showAdminPinDialog = true
                        })
                    },
                    onToggleTamper = { targetValue ->
                        val act = { scope.launch { guardPrefs.setSelfTamperProtection(targetValue) }; Unit }
                        guardProtectedAction(
                            activity = activity,
                            state = state,
                            requireAuthEvenInIdle = !targetValue,
                            onAllowed = act,
                            onNeedPin = {
                                pinDialogForTamperGrace = true
                                pendingPinProtectedAction = act
                                pinDialogHint = "关闭防篡改保护需验证管理员密码"
                                showAdminPinDialog = true
                            }
                        )
                    },
                    onToggleNightAuto = { targetValue ->
                        val act = { scope.launch { guardPrefs.setAutoNightGuard(targetValue) }; Unit }
                        guardProtectedAction(activity, state, requireAuthEvenInIdle = false, onAllowed = act, onNeedPin = {
                            pinDialogForTamperGrace = false
                            pendingPinProtectedAction = act
                            pinDialogHint = "验证管理员密码后修改设置"
                            showAdminPinDialog = true
                        })
                    },
                    onEditNightTimeWindow = {
                        guardProtectedAction(
                            activity = activity,
                            state = state,
                            requireAuthEvenInIdle = false,
                            onAllowed = { showNightTimeDialog = true },
                            onNeedPin = {
                                pinDialogForTamperGrace = false
                                pendingPinProtectedAction = { showNightTimeDialog = true }
                                pinDialogHint = "验证管理员密码后修改晚间时段"
                                showAdminPinDialog = true
                            }
                        )
                    }
                )
            }

            1 -> {
                HistoryTabContent(
                    sessions = recentSessions,
                    nowMs = nowMs,
                    onClearAllHistory = {
                        val clearAct = {
                            scope.launch {
                                sessionDao.clearAllEvents()
                                sessionDao.clearAllSessions()
                                Toast.makeText(context, "历史记录已清空", Toast.LENGTH_SHORT).show()
                            }
                            Unit
                        }
                        guardProtectedAction(
                            activity = activity,
                            state = state,
                            requireAuthEvenInIdle = true,
                            onAllowed = clearAct,
                            onNeedPin = {
                                pinDialogForTamperGrace = true
                                pendingPinProtectedAction = clearAct
                                pinDialogHint = "清空作业历史记录需验证固定管理员密码"
                                showAdminPinDialog = true
                            }
                        )
                    }
                )
            }

            2 -> {
                WebhookAndTotpTabContent(
                    savedWebhookUrl = state.webhookUrl,
                    totpSecret = state.totpSecret,
                    expectedAdminPinHash = state.adminPinHash,
                    nowMs = nowMs,
                    isLockedMode = state.mode != GuardMode.IDLE,
                    onSaveWebhookProtected = { newUrl ->
                        val saveAct = {
                            scope.launch {
                                guardPrefs.updateWebhookUrl(newUrl)
                                Toast.makeText(context, "Webhook 地址已保存！", Toast.LENGTH_SHORT).show()
                            }
                            Unit
                        }
                        guardProtectedAction(
                            activity = activity,
                            state = state,
                            requireAuthEvenInIdle = newUrl.isBlank() && state.webhookUrl.isNotBlank(),
                            onAllowed = saveAct,
                            onNeedPin = {
                                pinDialogForTamperGrace = true
                                pendingPinProtectedAction = saveAct
                                pinDialogHint = "修改或清空通知地址需验证管理员密码"
                                showAdminPinDialog = true
                            }
                        )
                    },
                    onRotateTotpSecret = {
                        scope.launch {
                            guardPrefs.resetTotpSecret()
                            Toast.makeText(context, "已生成全新离线种子密钥！请同步更新算号器", Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        }
    }

    if (showAdminPinDialog) {
        AdminPinActionDialog(
            hint = pinDialogHint,
            isCustomProtectedAction = pinDialogForTamperGrace || pendingPinProtectedAction != null,
            expectedPinHash = state.adminPinHash,
            totpSecret = state.totpSecret,
            lastUsedTotpTokenId = state.lastUsedTotpTokenId,
            onDismiss = {
                showAdminPinDialog = false
                pendingPinProtectedAction = null
            },
            onConfirmAdminPinPrimary = {
                scope.launch {
                    val customAct = pendingPinProtectedAction
                    if (customAct != null) {
                        customAct.invoke()
                        pendingPinProtectedAction = null
                    } else if (pinDialogForTamperGrace) {
                        guardPrefs.grantTamperSettingsGrace(durationMinutes = 2)
                        DeviceProtectionHelper.syncDeviceOwnerHardening(context, isInParentGrace = true)
                        deviceOwnerStatus = DeviceProtectionHelper.getDeviceOwnerStatus(context)
                        Toast.makeText(context, "管理员验证通过，2 分钟内允许修改系统设置", Toast.LENGTH_LONG).show()
                    } else {
                        GuardCoordinator.stopStudySessionAndReport(context)
                        Toast.makeText(context, "管理员验证通过，已回日常模式并推送战报", Toast.LENGTH_SHORT).show()
                    }
                    showAdminPinDialog = false
                }
            },
            onAdminTempUnlock = { minutes ->
                scope.launch {
                    guardPrefs.grantTempUnlock(minutes)
                    showAdminPinDialog = false
                    pendingPinProtectedAction = null
                    Toast.makeText(context, "已临时放行 $minutes 分钟，到点自动上锁", Toast.LENGTH_LONG).show()
                }
            },
            onDynamicTotpVerified = { verified ->
                scope.launch {
                    // 先立即销毁该一次性口令，防止二次复用！
                    guardPrefs.markTotpTokenConsumed(verified.consumedTokenId)
                    when (verified.grantType) {
                        TotpGrantType.UNLOCK_15M -> {
                            guardPrefs.grantTempUnlock(15)
                            Toast.makeText(context, "一次性口令生效！已临时放行 15 分钟", Toast.LENGTH_LONG).show()
                        }
                        TotpGrantType.UNLOCK_30M -> {
                            guardPrefs.grantTempUnlock(30)
                            Toast.makeText(context, "一次性口令生效！已临时放行 30 分钟", Toast.LENGTH_LONG).show()
                        }
                        TotpGrantType.EXIT_IDLE -> {
                            GuardCoordinator.stopStudySessionAndReport(context)
                            Toast.makeText(context, "一次性退出码生效！已退出守护并生成战报", Toast.LENGTH_LONG).show()
                        }
                    }
                    showAdminPinDialog = false
                    pendingPinProtectedAction = null
                }
            }
        )
    }

    if (showChangePinDialog) {
        val expectedPinHash = state.adminPinHash
        ChangeAdminPinDialog(
            expectedPinHash = expectedPinHash,
            onDismiss = { showChangePinDialog = false },
            onUpdatePin = { newPin ->
                scope.launch {
                    val saved = guardPrefs.updateAdminPin(expectedPinHash, newPin)
                    showChangePinDialog = false
                    val message = if (saved) "管理员密码已保存" else "密码已变更，请重新打开设置"
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showWhitelistDialog) {
        WhitelistPickerDialog(
            currentWhitelist = state.whitelistedPackages,
            onDismiss = { showWhitelistDialog = false },
            onSave = { updatedSet ->
                scope.launch {
                    guardPrefs.updateWhitelistedPackages(updatedSet)
                    showWhitelistDialog = false
                    Toast.makeText(context, "学习白名单已更新（共 ${updatedSet.size} 个应用）", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showNightTimeDialog) {
        NightWindowConfigDialog(
            currentStartMin = state.nightStartMinuteOfDay,
            currentEndMin = state.nightEndMinuteOfDay,
            onDismiss = { showNightTimeDialog = false },
            onSave = { newStart, newEnd ->
                scope.launch {
                    guardPrefs.updateNightWindow(newStart, newEnd)
                    showNightTimeDialog = false
                    Toast.makeText(context, "晚间自动守护时段已更新！", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showDeviceOwnerGuideDialog) {
        AlertDialog(
            onDismissRequest = { showDeviceOwnerGuideDialog = false },
            title = { Text("👑 激活系统级防卸载 & 防强停", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "激活 Device Owner（设备所有者）后，系统底层将锁死卸载按钮、禁用「强行停止 / 清除数据」并禁止安全模式绕过。",
                        fontSize = 13.sp,
                        color = Color(0xFF344054)
                    )
                    Text(
                        "操作步骤（只需连一次电脑）：\n" +
                            "1. 在手机「设置 → 账号与同步」临时退出小米/Google 等已登录账号（激活成功后可立刻重新登录）；\n" +
                            "2. 开启「USB 调试」与「USB 调试（安全设置）」，数据线连电脑；\n" +
                            "3. 电脑终端运行下方命令（或直接运行项目里的 tools/activate_device_owner.sh）：",
                        fontSize = 12.sp,
                        color = Color(0xFF475467),
                        lineHeight = 18.sp
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF2F4F7), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = DeviceProtectionHelper.DEVICE_OWNER_ADB_COMMAND,
                            fontSize = 11.sp,
                            color = Color(0xFF101828)
                        )
                    }
                    Text(
                        "提示：以后家长想卸载时，在本页点击「解除保护（准备卸载）」验证指纹或管理员密码即可一键解绑，绝不锁死手机。",
                        fontSize = 12.sp,
                        color = Color(0xFF027A48)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(
                            ClipData.newPlainText(
                                "DeviceOwnerADB",
                                DeviceProtectionHelper.DEVICE_OWNER_ADB_COMMAND
                            )
                        )
                        Toast.makeText(context, "ADB 激活命令已复制！", Toast.LENGTH_SHORT).show()
                        showDeviceOwnerGuideDialog = false
                    }
                ) {
                    Text("复制激活命令")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeviceOwnerGuideDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }

    if (showReleaseDeviceOwnerConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showReleaseDeviceOwnerConfirmDialog = false },
            title = { Text("⚠️ 确认解除系统级防卸载？", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "解除后将退出 Device Owner 设备所有者模式，恢复「卸载 / 强行停止 / 清除数据 / 安全模式」按钮。如果以后需要重新开启系统级锁死，需要再次连电脑执行 ADB 激活命令。",
                    fontSize = 13.sp,
                    color = Color(0xFF475467)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ok = DeviceProtectionHelper.releaseDeviceOwnerCompletely(context)
                        deviceOwnerStatus = DeviceProtectionHelper.getDeviceOwnerStatus(context)
                        isDeviceAdminActive = DeviceProtectionHelper.isDeviceAdminActive(context)
                        showReleaseDeviceOwnerConfirmDialog = false
                        Toast.makeText(
                            context,
                            if (ok) "已解除系统级保护，现在可以正常卸载本应用" else "解除失败，请重试",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD92D20))
                ) {
                    Text("确认解除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReleaseDeviceOwnerConfirmDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun RedmiProtectionChecklistCard(
    isAccessibilityEnabled: Boolean,
    isDeviceAdminActive: Boolean,
    deviceOwnerStatus: DeviceProtectionHelper.DeviceOwnerStatus,
    isBatteryUnrestricted: Boolean,
    tamperGraceRemainMs: Long,
    onOpenAccessibility: () -> Unit,
    onActivateDeviceAdmin: () -> Unit,
    onOpenDeviceOwnerGuide: () -> Unit,
    onRequestTempGrace: () -> Unit,
    onRequestReleaseDeviceOwner: () -> Unit,
    onRequestIgnoreBattery: () -> Unit,
    onOpenMiuiAutostart: () -> Unit
) {
    val allReady = isAccessibilityEnabled && (isDeviceAdminActive || deviceOwnerStatus.isDeviceOwner) && isBatteryUnrestricted

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (allReady) Color(0xFFECFDF3) else Color(0xFFFFF4ED)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = when {
                    deviceOwnerStatus.isDeviceOwner && allReady ->
                        "👑 系统级防卸载 + 防强停已全部锁死"
                    allReady ->
                        "🟢 基础防护三件套已就绪（建议升级系统级防卸载）"
                    else ->
                        "⚠️ 红米首次装机配置清单（点对应项一键开启）"
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (allReady) Color(0xFF027A48) else Color(0xFFB93815)
            )

            if (tamperGraceRemainMs > 0L) {
                Text(
                    text = "🔓 家长设置修改宽限期剩余 ${tamperGraceRemainMs / 1000L} 秒（到期后自动锁回）",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1E5EFF)
                )
            }

            ChecklistItemRow(
                title = "1. 无障碍拦截与豆包频道锁引擎",
                isDone = isAccessibilityEnabled,
                actionLabel = "去开启",
                onClick = onOpenAccessibility
            )
            ChecklistItemRow(
                title = "2. 设备管理员（基础防桌面卸载）",
                isDone = isDeviceAdminActive || deviceOwnerStatus.isDeviceOwner,
                actionLabel = "一键激活",
                onClick = onActivateDeviceAdmin
            )
            ChecklistItemRow(
                title = "3. 红米省电无限制（防后台杀进程）",
                isDone = isBatteryUnrestricted,
                actionLabel = "一键放行",
                onClick = onRequestIgnoreBattery
            )
            ChecklistItemRow(
                title = if (deviceOwnerStatus.isDeviceOwner) {
                    "4. 系统级防卸载 & 防强停（Device Owner 已激活）"
                } else {
                    "4. 系统级防卸载 & 防强停（最强权限 · 需 ADB 激活）"
                },
                isDone = deviceOwnerStatus.isDeviceOwner,
                actionLabel = "激活指南",
                onClick = onOpenDeviceOwnerGuide
            )

            if (deviceOwnerStatus.isDeviceOwner) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRequestTempGrace,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("🔓 放行设置 2 分钟", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onRequestReleaseDeviceOwner,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("解除保护（卸载）", fontSize = 12.sp, color = Color(0xFFD92D20))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "💡 建议顺手开启 MIUI「自启动」并在最近任务下拉加锁🔒",
                    fontSize = 12.sp,
                    color = Color(0xFF475467),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenMiuiAutostart) {
                    Text("MIUI自启动 →", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ChecklistItemRow(
    title: String,
    isDone: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isDone) "✅ $title" else "🔸 $title",
            fontSize = 13.sp,
            fontWeight = if (isDone) FontWeight.Medium else FontWeight.SemiBold,
            color = if (isDone) Color(0xFF027A48) else Color(0xFF7C2D12),
            modifier = Modifier.weight(1f)
        )
        if (!isDone) {
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE04F16)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(actionLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun StatusBannerCard(state: GuardStateSnapshot, nowMs: Long) {
    val (bgColor, badgeText, titleText, descText) = when (state.mode) {
        GuardMode.IDLE -> Quad(
            Color(0xFFE6F4EA),
            "🌿 日常免打扰模式",
            "妈妈正常使用中",
            "所有应用均可自由打开 · 晚间 ${NightAutoGuardEvaluator.formatMinuteOfDay(state.nightStartMinuteOfDay)}~${NightAutoGuardEvaluator.formatMinuteOfDay(state.nightEndMinuteOfDay)} 打开豆包将自动上锁"
        )
        GuardMode.STUDY_LOCKED -> {
            val elapsed = if (state.sessionStartEpochMs > 0L) nowMs - state.sessionStartEpochMs else 0L
            Quad(
                Color(0xFFE8F0FE),
                "🔒 弟弟作业专注模式",
                "已守护 ${formatDurationHms(elapsed)}",
                if (state.strictDoubaoChannelLock) {
                    "其他软件全屏秒拦 · 豆包内已锁死侧边栏/娱乐智能体/内置网页，只准改作业！"
                } else {
                    "仅放行「豆包」等 ${state.whitelistedPackages.size} 个应用 · 行为正记入「📊 作业记录」"
                }
            )
        }
        GuardMode.TEMP_UNLOCKED -> {
            val remain = (state.tempUnlockUntilEpochMs - nowMs).coerceAtLeast(0L)
            Quad(
                Color(0xFFFEF3C7),
                "⏳ 临时放行休息中",
                "剩余 ${formatDurationHms(remain)}",
                "倒计时归零后将自动重新锁回「弟弟作业专注模式」"
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = bgColor, shape = RoundedCornerShape(20.dp))
            .padding(22.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = badgeText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF1D2939)
            )
            Text(
                text = titleText,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF101828)
            )
            Text(
                text = descText,
                fontSize = 14.sp,
                color = Color(0xFF475467),
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
private fun ProtectionSwitchesCard(
    state: GuardStateSnapshot,
    onOpenWhitelist: () -> Unit,
    onToggleStrictDoubaoLock: (Boolean) -> Unit,
    onToggleTamper: (Boolean) -> Unit,
    onToggleNightAuto: (Boolean) -> Unit,
    onEditNightTimeWindow: () -> Unit
) {
    val startStr = NightAutoGuardEvaluator.formatMinuteOfDay(state.nightStartMinuteOfDay)
    val endStr = NightAutoGuardEvaluator.formatMinuteOfDay(state.nightEndMinuteOfDay)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "⚙️ 守护与豆包净网策略",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onOpenWhitelist) {
                    Text("管理白名单 (${state.whitelistedPackages.size})")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("🔒 锁死豆包其他频道（防豆包内摸鱼）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "禁止在豆包内拉开侧边频道栏、切换娱乐智能体或点开网页，一碰立即自动弹回作业对话页",
                        fontSize = 12.sp,
                        color = Color(0xFF667085)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = state.strictDoubaoChannelLock,
                    onCheckedChange = onToggleStrictDoubaoLock
                )
            }

            HorizontalDivider(color = Color(0xFFF2F4F7))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🌙 晚间打开豆包自动上锁", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        TextButton(onClick = onEditNightTimeWindow) {
                            Text("$startStr~$endStr 修改", fontSize = 12.sp)
                        }
                    }
                    Text(
                        "每晚该时段内打开豆包自动进入守护模式（妈妈就算忘了点按钮也不漏网）",
                        fontSize = 12.sp,
                        color = Color(0xFF667085)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = state.autoNightGuardEnabled,
                    onCheckedChange = onToggleNightAuto
                )
            }

            HorizontalDivider(color = Color(0xFFF2F4F7))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("🛡️ 自身防篡改常驻保护", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "即使在日常模式下，进入设置试图强行停止/卸载本程序也需先验指纹",
                        fontSize = 12.sp,
                        color = Color(0xFF667085)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = state.selfTamperProtection,
                    onCheckedChange = onToggleTamper
                )
            }
        }
    }
}

private fun guardProtectedAction(
    activity: FragmentActivity,
    state: GuardStateSnapshot,
    requireAuthEvenInIdle: Boolean,
    onAllowed: () -> Unit,
    onNeedPin: () -> Unit
) {
    if (state.mode == GuardMode.IDLE && !requireAuthEvenInIdle) {
        onAllowed()
    } else {
        AuthHelper.authenticateWithSystemCredential(
            activity = activity,
            title = "家长权限验证",
            subtitle = "请先验证妈妈指纹或手机锁屏密码",
            onSuccess = onAllowed,
            onFallbackToPin = { onNeedPin() }
        )
    }
}

private fun launchDoubaoIfInstalled(context: Context) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(GuardStateSnapshot.DOUBAO_PACKAGE)
    if (launchIntent != null) {
        context.startActivity(launchIntent)
        Toast.makeText(context, "已开启守护并打开豆包！", Toast.LENGTH_SHORT).show()
    } else {
        Toast.makeText(context, "已开启守护（未找到豆包应用）", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun AdminPinActionDialog(
    hint: String,
    isCustomProtectedAction: Boolean,
    expectedPinHash: String,
    totpSecret: String,
    lastUsedTotpTokenId: String,
    onDismiss: () -> Unit,
    onConfirmAdminPinPrimary: () -> Unit,
    onAdminTempUnlock: (Int) -> Unit,
    onDynamicTotpVerified: (TotpHelper.VerifySuccess) -> Unit
) {
    var inputCode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🔑 管理员密码 / 一次性放行码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hint.isNotBlank()) {
                    Text(text = hint, fontSize = 13.sp, color = Color(0xFF475467))
                }
                OutlinedTextField(
                    value = inputCode,
                    onValueChange = {
                        inputCode = it
                        errorMsg = ""
                    },
                    label = {
                        Text(
                            if (isCustomProtectedAction) "输入固定管理员密码"
                            else "输入管理员密码 或 6位动态口令"
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg.isNotBlank()) {
                    Text(text = errorMsg, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }

                if (!isCustomProtectedAction) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (AuthHelper.verifyPin(inputCode, expectedPinHash)) {
                                    onAdminTempUnlock(15)
                                } else {
                                    val dyn = TotpHelper.verifyDynamicCode(inputCode, totpSecret, lastUsedTotpTokenId)
                                    if (dyn != null) {
                                        onDynamicTotpVerified(dyn)
                                    } else {
                                        errorMsg = "密码或一次性动态码无效（已使用过的动态码不可复用）"
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("放行15分钟", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                if (AuthHelper.verifyPin(inputCode, expectedPinHash)) {
                                    onAdminTempUnlock(30)
                                } else {
                                    val dyn = TotpHelper.verifyDynamicCode(inputCode, totpSecret, lastUsedTotpTokenId)
                                    if (dyn != null) {
                                        onDynamicTotpVerified(dyn)
                                    } else {
                                        errorMsg = "密码或一次性动态码无效（已使用过的动态码不可复用）"
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("放行30分钟", fontSize = 13.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (AuthHelper.verifyPin(inputCode, expectedPinHash)) {
                        onConfirmAdminPinPrimary()
                    } else if (!isCustomProtectedAction) {
                        // 如果是弟弟输了你微信发给他的 6 位一次性动态码，直接按动态码自带的授权类型执行！
                        val dyn = TotpHelper.verifyDynamicCode(inputCode, totpSecret, lastUsedTotpTokenId)
                        if (dyn != null) {
                            onDynamicTotpVerified(dyn)
                        } else {
                            errorMsg = "密码或一次性动态码无效（动态码 5 分钟有效且仅限使用 1 次）"
                        }
                    } else {
                        errorMsg = "安全敏感设置仅允许使用固定管理员密码验证"
                    }
                }
            ) {
                Text(if (isCustomProtectedAction) "确认验证" else "验证执行 / 退出守护")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun NightWindowConfigDialog(
    currentStartMin: Int,
    currentEndMin: Int,
    onDismiss: () -> Unit,
    onSave: (Int, Int) -> Unit
) {
    var startHour by remember { mutableStateOf((currentStartMin / 60).toString()) }
    var startMinute by remember { mutableStateOf("%02d".format(currentStartMin % 60)) }
    var endHour by remember { mutableStateOf((currentEndMin / 60).toString()) }
    var endMinute by remember { mutableStateOf("%02d".format(currentEndMin % 60)) }
    var errorMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🌙 修改晚间自动守护时段") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("在此时间范围内打开「豆包」将自动开启作业守护（24 小时制）：", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = startHour,
                        onValueChange = { startHour = it; errorMsg = "" },
                        label = { Text("开始时(0-23)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = startMinute,
                        onValueChange = { startMinute = it; errorMsg = "" },
                        label = { Text("开始分(0-59)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = endHour,
                        onValueChange = { endHour = it; errorMsg = "" },
                        label = { Text("结束时(0-23)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endMinute,
                        onValueChange = { endMinute = it; errorMsg = "" },
                        label = { Text("结束分(0-59)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (errorMsg.isNotBlank()) {
                    Text(errorMsg, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val sh = startHour.trim().toIntOrNull()
                val sm = startMinute.trim().toIntOrNull()
                val eh = endHour.trim().toIntOrNull()
                val em = endMinute.trim().toIntOrNull()
                if (sh == null || sm == null || eh == null || em == null ||
                    sh !in 0..23 || eh !in 0..23 || sm !in 0..59 || em !in 0..59
                ) {
                    errorMsg = "请输入有效的小时(0-23)与分钟(0-59)"
                } else {
                    onSave(sh * 60 + sm, eh * 60 + em)
                }
            }) {
                Text("保存时段")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun ChangeAdminPinDialog(
    expectedPinHash: String,
    onDismiss: () -> Unit,
    onUpdatePin: (String) -> Unit
) {
    val hasPin = expectedPinHash.isNotEmpty()
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasPin) "修改管理员密码" else "设置管理员密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hasPin) {
                    OutlinedTextField(
                        value = oldPin,
                        onValueChange = { oldPin = it; errorMsg = "" },
                        label = { Text("原管理员密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text("家长可用此密码退出作业模式或修改受保护的设置。", fontSize = 13.sp)
                }
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it; errorMsg = "" },
                    label = { Text("新管理员密码（至少 4 位）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it; errorMsg = "" },
                    label = { Text("确认新管理员密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg.isNotBlank()) {
                    Text(text = errorMsg, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                when {
                    hasPin && !AuthHelper.verifyPin(oldPin, expectedPinHash) -> errorMsg = "原密码验证失败"
                    newPin.trim().length < 4 -> errorMsg = "新密码请至少输入 4 个字符"
                    newPin.trim() != confirmPin.trim() -> errorMsg = "两次输入的密码不一致"
                    else -> onUpdatePin(newPin.trim())
                }
            }) {
                Text("保存新密码")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

private data class InstalledAppItem(val label: String, val packageName: String)

@Composable
private fun WhitelistPickerDialog(
    currentWhitelist: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit
) {
    val context = LocalContext.current
    var selectedSet by remember { mutableStateOf(currentWhitelist + GuardStateSnapshot.DOUBAO_PACKAGE) }
    var appList by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }

    LaunchedEffect(Unit) {
        appList = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            pm.queryIntentActivities(mainIntent, 0)
                .mapNotNull { resolveInfo ->
                    val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == context.packageName) return@mapNotNull null
                    val label = resolveInfo.loadLabel(pm)?.toString()?.ifBlank { pkg } ?: pkg
                    InstalledAppItem(label = label, packageName = pkg)
                }
                .distinctBy { it.packageName }
                .sortedWith(
                    compareByDescending<InstalledAppItem> { it.packageName == GuardStateSnapshot.DOUBAO_PACKAGE }
                        .thenByDescending { it.packageName in currentWhitelist }
                        .thenBy { it.label }
                )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📋 允许弟弟使用的白名单应用") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "勾选的应用在作业模式下允许正常打开，未勾选的应用将被 0 延迟全屏秒拦（豆包默认必选）：",
                    fontSize = 13.sp,
                    color = Color(0xFF475467)
                )
                LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                    items(appList, key = { it.packageName }) { item ->
                        val isDoubao = item.packageName == GuardStateSnapshot.DOUBAO_PACKAGE
                        val checked = isDoubao || (item.packageName in selectedSet)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isDoubao) {
                                    selectedSet = if (checked) {
                                        selectedSet - item.packageName
                                    } else {
                                        selectedSet + item.packageName
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !isDoubao,
                                onCheckedChange = { wantCheck ->
                                    if (!isDoubao) {
                                        selectedSet = if (wantCheck) {
                                            selectedSet + item.packageName
                                        } else {
                                            selectedSet - item.packageName
                                        }
                                    }
                                }
                            )
                            Column(modifier = Modifier.padding(start = 6.dp)) {
                                Text(
                                    text = if (isDoubao) "${item.label}（核心必选）" else item.label,
                                    fontSize = 15.sp,
                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(text = item.packageName, fontSize = 11.sp, color = Color(0xFF98A2B3))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selectedSet) }) {
                Text("保存白名单")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
