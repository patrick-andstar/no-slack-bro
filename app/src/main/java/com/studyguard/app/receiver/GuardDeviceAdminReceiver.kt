package com.studyguard.app.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.studyguard.app.service.DeviceProtectionHelper

/**
 * 【DeviceAdminReceiver / Device Owner 接收器】
 * 1. 普通设备管理员模式：禁止桌面直接常规卸载；
 * 2. Device Owner（设备所有者）模式：激活瞬间自动在系统底层锁死卸载按钮、禁止强行停止/清除数据、禁止安全模式绕过。
 */
class GuardDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        DeviceProtectionHelper.applyDeviceOwnerHardening(context.applicationContext)
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        DeviceProtectionHelper.applyDeviceOwnerHardening(context.applicationContext)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "警告：关闭保护前请先由家长验证指纹，否则将记录异常操作！"
    }
}
