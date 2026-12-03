package com.studyguard.app.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * 【边做边学 · Stage 3 知识点 3：DeviceAdminReceiver 防常规卸载】
 * 一旦在手机里激活了这个接收器，弟弟在红米桌面上长按「作业守卫」图标时，
 * 系统根本不给直接删（或者点击卸载会直接被系统拒绝），除非先去系统深处的设备管理器取消激活——
 * 而设备管理器取消激活页又被我们的无障碍防篡改逻辑死死看住！形成完美闭环！
 */
class GuardDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "警告：关闭保护前请先由家长验证指纹，否则将记录异常操作！"
    }
}
