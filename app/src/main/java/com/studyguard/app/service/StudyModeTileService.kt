package com.studyguard.app.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.studyguard.app.MainActivity
import com.studyguard.app.data.GuardCoordinator
import com.studyguard.app.data.GuardMode
import com.studyguard.app.data.GuardPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 红米下拉控制中心快捷开关（TileService）：
 * 妈妈甚至不用回桌面找图标，下拉状态栏点一下「弟弟作业模式」磁贴即可一键开启守护！
 * （注：关闭时为了防弟弟直接下拉关掉，点击会跳转到主界面验证妈妈指纹后才能退回日常模式！）
 */
class StudyModeTileService : TileService() {

    private var tileScope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        tileScope = scope
        scope.launch {
            val state = GuardPreferences(applicationContext).stateFlow.first()
            updateTileVisual(state.mode)
        }
    }

    override fun onStopListening() {
        tileScope?.cancel()
        tileScope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val scope = tileScope ?: CoroutineScope(Dispatchers.Main.immediate)
        scope.launch {
            val prefs = GuardPreferences(applicationContext)
            val current = prefs.stateFlow.first()
            if (current.mode == GuardMode.IDLE) {
                if (GuardCoordinator.startStudySession(applicationContext, "下拉快捷磁贴开启")) {
                    updateTileVisual(GuardMode.STUDY_LOCKED)
                } else {
                    Toast.makeText(this@StudyModeTileService, "请先在作业守卫设置管理员密码", Toast.LENGTH_SHORT).show()
                }
            } else {
                openUnlockPrompt()
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openUnlockPrompt() {
        val unlockIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_AUTO_PROMPT_UNLOCK, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                unlockIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            // Android 13 及以下只有接收 Intent 的版本。
            @Suppress("DEPRECATION")
            startActivityAndCollapse(unlockIntent)
        }
    }

    private fun updateTileVisual(mode: GuardMode) {
        val tile = qsTile ?: return
        tile.state = if (mode == GuardMode.IDLE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = if (mode == GuardMode.IDLE) "弟弟作业模式" else "作业守护中"
        tile.updateTile()
    }
}
