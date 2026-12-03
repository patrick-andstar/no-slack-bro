package com.studyguard.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.studyguard.app.MainActivity
import com.studyguard.app.R

/**
 * 【边做边学 · Stage 3 知识点 4：ForegroundService 前台常驻服务与 MIUI 防杀后台】
 *
 * 为什么国产安卓（尤其是红米 MIUI）喜欢杀后台进程？
 * 因为安卓把进程分了重要等级（oom_adj）：普通退到后台的 App 优先级最低，内存一紧就会被清理；
 * 但一旦通过 `startForeground()` 挂起一条状态栏常驻通知，系统就会把它标记为“用户正在感知的前台任务”！
 *
 * 贴心细节：
 * - 只有开启「弟弟作业模式」期间才启动这条常驻通知保活；
 * - 妈妈收回手机按指纹退出回日常模式时，立即自动关闭服务并撤掉通知，白天绝不占用妈妈的状态栏！
 */
class GuardForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "study_guard_active_channel"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, GuardForegroundService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // 忽略极端后台受限异常（无障碍服务本身依然由系统级进程保活）
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, GuardForegroundService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildGuardNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        // START_STICKY 告诉安卓系统：万一内存极端吃紧被意外回收，内存恢复后请立即自动复活我！
        return START_STICKY
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "作业专注模式状态栏守护",
                NotificationManager.IMPORTANCE_LOW // 低打扰级别：只显示图标与状态，不发出叮咚提示音
            ).apply {
                description = "在弟弟作业模式运行期间保持守护引擎活跃，点击可快捷解锁"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildGuardNotification(): Notification {
        val unlockIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_AUTO_PROMPT_UNLOCK, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            unlockIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("🔒 弟弟作业专注守护运行中")
            .setContentText("仅允许使用豆包等学习白名单 · 妈妈点此按指纹退出")
            .setOngoing(true) // 禁止弟弟手滑清除该通知
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
