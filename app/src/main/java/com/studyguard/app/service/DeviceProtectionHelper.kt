package com.studyguard.app.service

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings
import com.studyguard.app.R
import com.studyguard.app.receiver.GuardDeviceAdminReceiver

/**
 * 红米 MIUI 保活与防卸载辅助工具集：
 * 1. Device Owner（设备所有者）系统内核级锁死：禁卸载、禁强行停止/清数据、禁安全模式绕过
 * 2. 普通设备管理员（防桌面常规长按卸载）
 * 3. 检查并一键申请「省电策略：无限制（忽略电池优化）」（防老红米 MIUI 锁屏/后台杀进程）
 * 4. 一键拉起小米手机管家的「自启动管理」专属设置页
 */
object DeviceProtectionHelper {

    const val DEVICE_OWNER_ADB_COMMAND =
        "adb shell dpm set-device-owner com.studyguard.app/.receiver.GuardDeviceAdminReceiver"

    data class DeviceOwnerStatus(
        val isDeviceOwner: Boolean = false,
        val isUninstallBlocked: Boolean = false,
        val isAppsControlBlocked: Boolean = false,
        val isSafeBootBlocked: Boolean = false
    ) {
        val isFullyHardened: Boolean
            get() = isDeviceOwner && isUninstallBlocked && isAppsControlBlocked && isSafeBootBlocked
    }

    private fun adminComponent(context: Context): ComponentName =
        ComponentName(context, GuardDeviceAdminReceiver::class.java)

    private fun devicePolicyManager(context: Context): DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    fun isDeviceOwner(context: Context): Boolean {
        val dpm = devicePolicyManager(context) ?: return false
        return runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
    }

    fun getDeviceOwnerStatus(context: Context): DeviceOwnerStatus {
        val dpm = devicePolicyManager(context) ?: return DeviceOwnerStatus()
        val isOwner = runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
        if (!isOwner) return DeviceOwnerStatus()

        val admin = adminComponent(context)
        val uninstallBlocked = runCatching {
            dpm.isUninstallBlocked(admin, context.packageName)
        }.getOrDefault(false)
        val restrictions = runCatching { dpm.getUserRestrictions(admin) }.getOrNull()
        val appsControlBlocked = restrictions?.getBoolean(UserManager.DISALLOW_APPS_CONTROL, false) == true
        val safeBootBlocked = restrictions?.getBoolean(UserManager.DISALLOW_SAFE_BOOT, false) == true

        return DeviceOwnerStatus(
            isDeviceOwner = true,
            isUninstallBlocked = uninstallBlocked,
            isAppsControlBlocked = appsControlBlocked,
            isSafeBootBlocked = safeBootBlocked
        )
    }

    /**
     * 施加 Device Owner 级系统锁：
     * - setUninstallBlocked(true)：彻底禁止卸载本应用（含桌面、设置、应用商店、常规 adb uninstall）
     * - DISALLOW_APPS_CONTROL：系统设置内「强行停止 / 清除数据 / 卸载」全部灰显不可点
     * - DISALLOW_SAFE_BOOT：禁止重启进安全模式绕过守护
     */
    fun applyDeviceOwnerHardening(context: Context): Boolean {
        val dpm = devicePolicyManager(context) ?: return false
        if (!runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)) {
            return false
        }
        val admin = adminComponent(context)
        return runCatching {
            dpm.setUninstallBlocked(admin, context.packageName, true)
            dpm.addUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
            true
        }.getOrDefault(false)
    }

    /**
     * 家长验密进入 2 分钟设置宽限期时，临时放开 DISALLOW_APPS_CONTROL 便于维护或管理其他应用；
     * 宽限期结束后由 syncDeviceOwnerHardening 自动重新锁回。
     */
    fun syncDeviceOwnerHardening(context: Context, isInParentGrace: Boolean) {
        val dpm = devicePolicyManager(context) ?: return
        if (!runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)) {
            return
        }
        val admin = adminComponent(context)
        runCatching {
            dpm.setUninstallBlocked(admin, context.packageName, true)
            dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
            if (isInParentGrace) {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            } else {
                dpm.addUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            }
        }
    }

    /**
     * 家长验密后彻底解除系统级保护并退出 Device Owner，之后即可正常卸载本应用。
     */
    @Suppress("DEPRECATION")
    fun releaseDeviceOwnerCompletely(context: Context): Boolean {
        val dpm = devicePolicyManager(context) ?: return false
        if (!runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)) {
            return false
        }
        val admin = adminComponent(context)
        return runCatching {
            dpm.setUninstallBlocked(admin, context.packageName, false)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
            dpm.clearDeviceOwnerApp(context.packageName)
            true
        }.getOrDefault(false)
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = devicePolicyManager(context) ?: return false
        return dpm.isAdminActive(adminComponent(context))
    }

    fun requestActivateDeviceAdmin(activity: Activity) {
        val adminComponent = ComponentName(activity, GuardDeviceAdminReceiver::class.java)
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                activity.getString(R.string.device_admin_description)
            )
        }
        activity.startActivity(intent)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }

    /**
     * 针对红米/小米 MIUI 专属跳转「自启动管理」页面；非小米机型自动回退到应用详情页
     */
    fun openMiuiAutostartSettings(context: Context) {
        val miuiIntents = listOf(
            Intent("miui.intent.action.OP_AUTO_START").apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            },
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            }
        )
        for (intent in miuiIntents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Exception) {
                // 尝试下一个候选入口
            }
        }
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallback)
    }
}
