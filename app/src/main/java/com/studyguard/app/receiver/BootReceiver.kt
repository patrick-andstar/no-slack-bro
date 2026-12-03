package com.studyguard.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.studyguard.app.data.GuardMode
import com.studyguard.app.data.GuardPreferences
import com.studyguard.app.service.GuardForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 开机自启广播接收器：
 * 防止弟弟在作业模式下故意长按电源键重启手机来逃避管控！
 * 手机重启完成后自动读取 DataStore，如果重启前处于作业锁机态，立即恢复前台守护服务。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val state = GuardPreferences(context.applicationContext).stateFlow.first()
                if (state.mode != GuardMode.IDLE) {
                    GuardForegroundService.start(context.applicationContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
