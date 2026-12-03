package com.studyguard.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.studyguard.app.MainActivity
import com.studyguard.app.data.GuardStateSnapshot

/**
 * 统一管理两类无障碍系统覆盖层（均使用 TYPE_ACCESSIBILITY_OVERLAY，不受小米后台弹窗限制）：
 * 1. 全屏拦截遮罩（用于拦截违规娱乐 App，或拦截篡改/卸载本应用的系统设置页）
 * 2. 顶部轻度提醒悬浮条（用于弟弟在「豆包」内部逛娱乐频道/智能体时的温和警示，不打断正常操作，4.5 秒自动消失）
 */
class BlockOverlayManager(private val service: AccessibilityService) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = service.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager

    private var overlayRootView: View? = null
    private var currentOverlayIsTamper: Boolean? = null
    private var badgeTextView: TextView? = null
    private var messageTextView: TextView? = null

    private var topBannerView: View? = null
    private val dismissBannerRunnable = Runnable { dismissTopBanner() }

    /**
     * 场景 A：作业模式下拦截非白名单应用的全屏遮罩
     */
    fun showAppBlock(blockedAppName: String) {
        val title = "🚫 作业专注守护中"
        val detail = "已拦截打开「$blockedAppName」\n\n当前处于弟弟作业专注模式，仅允许使用「豆包」等白名单学习工具。"
        showFullScreenOverlay(title = title, detail = detail, isTamperMode = false)
    }

    /**
     * 场景 B：自身防篡改保护遮罩（防止有人进系统设置强行停止、取消设备管理员或关无障碍）
     */
    fun showTamperProtectionBlock() {
        val title = "🛡️ 防篡改保护已触发"
        val detail = "检测到正在尝试修改或卸载「作业守卫」系统权限。\n\n如需调整权限或卸载应用，请先验证家长指纹或管理员密码获取 2 分钟临时操作许可。"
        showFullScreenOverlay(title = title, detail = detail, isTamperMode = true)
    }

    /**
     * 顶部非阻塞悬浮警示条（4 秒后自动移除）
     */
    fun showSlackingWarningBanner(reason: String, subHint: String = "已自动退回豆包作业页并计入今晚报告") {
        mainHandler.post {
            mainHandler.removeCallbacks(dismissBannerRunnable)
            dismissTopBannerImmediate()

            val density = service.resources.displayMetrics.density
            fun dp(value: Int): Int = (value * density).toInt()

            val pillBg = GradientDrawable().apply {
                setColor(Color.parseColor("#F29A3412"))
                cornerRadius = dp(16).toFloat()
            }

            val container = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                background = pillBg
                setPadding(dp(18), dp(14), dp(18), dp(14))
            }

            val titleTv = TextView(service).apply {
                text = "🔒 $reason"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
            }

            val subTv = TextView(service).apply {
                text = subHint
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Color.parseColor("#FED7AA"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }

            container.addView(titleTv)
            container.addView(subTv)

            val wrapper = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(42), dp(16), dp(8))
                addView(container)
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                // FLAG_NOT_FOCUSABLE 保证顶部横幅完全不抢输入焦点，弟弟可立即点返回切回作业页
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            }

            try {
                windowManager.addView(wrapper, params)
                topBannerView = wrapper
                mainHandler.postDelayed(dismissBannerRunnable, 4500L)
            } catch (_: Exception) {
                topBannerView = null
            }
        }
    }

    private fun showFullScreenOverlay(title: String, detail: String, isTamperMode: Boolean) {
        mainHandler.post {
            if (overlayRootView != null && currentOverlayIsTamper == isTamperMode) {
                badgeTextView?.text = title
                messageTextView?.text = detail
                return@post
            }
            if (overlayRootView != null) {
                try {
                    windowManager.removeViewImmediate(overlayRootView)
                } catch (_: Exception) {
                }
                overlayRootView = null
            }

            val root = buildOverlayView(title, detail, isTamperMode)
            val layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
            }

            try {
                windowManager.addView(root, layoutParams)
                overlayRootView = root
                currentOverlayIsTamper = isTamperMode
            } catch (_: Exception) {
                overlayRootView = null
                currentOverlayIsTamper = null
            }
        }
    }

    fun dismiss() {
        mainHandler.post {
            val view = overlayRootView
            if (view != null) {
                try {
                    windowManager.removeViewImmediate(view)
                } catch (_: Exception) {
                } finally {
                    overlayRootView = null
                    badgeTextView = null
                    messageTextView = null
                }
            }
            dismissTopBannerImmediate()
        }
    }

    private fun dismissTopBanner() {
        mainHandler.post { dismissTopBannerImmediate() }
    }

    private fun dismissTopBannerImmediate() {
        val banner = topBannerView ?: return
        try {
            windowManager.removeViewImmediate(banner)
        } catch (_: Exception) {
        } finally {
            topBannerView = null
        }
    }

    private fun buildOverlayView(
        initialTitle: String,
        initialDetailText: String,
        isTamperMode: Boolean
    ): View {
        val density = service.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val backdrop = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#EB101828"))
            setPadding(dp(24), dp(24), dp(24), dp(24))
            isClickable = true
            isFocusable = true
        }

        val cardBackground = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(24).toFloat()
        }

        val card = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = cardBackground
            setPadding(dp(24), dp(28), dp(24), dp(24))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val badgeTv = TextView(service).apply {
            text = initialTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#D92D20"))
            gravity = Gravity.CENTER
        }
        badgeTextView = badgeTv

        val detailTv = TextView(service).apply {
            text = initialDetailText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Color.parseColor("#344054"))
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1.0f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
                bottomMargin = dp(24)
            }
        }
        messageTextView = detailTv

        card.addView(badgeTv)
        card.addView(detailTv)

        if (!isTamperMode) {
            val openDoubaoBtn = createStyledButton(
                text = "📚 一键打开豆包改作业",
                bgColorHex = "#1E5EFF",
                textColorHex = "#FFFFFF",
                dpFn = ::dp
            ) {
                dismiss()
                val launchIntent = service.packageManager
                    .getLaunchIntentForPackage(GuardStateSnapshot.DOUBAO_PACKAGE)
                    ?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                if (launchIntent != null) {
                    service.startActivity(launchIntent)
                }
            }
            card.addView(openDoubaoBtn)

            val parentUnlockBtn = createStyledButton(
                text = "👆 妈妈指纹解锁 / 输哥哥放行码",
                bgColorHex = "#00875A",
                textColorHex = "#FFFFFF",
                topMarginDp = 12,
                dpFn = ::dp
            ) {
                dismiss()
                val unlockIntent = Intent(service, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(MainActivity.EXTRA_AUTO_PROMPT_UNLOCK, true)
                }
                service.startActivity(unlockIntent)
            }
            card.addView(parentUnlockBtn)
        } else {
            // 防篡改模式专属按钮：家长验证后放行系统设置 2 分钟
            val grantTamperBtn = createStyledButton(
                text = "👆 家长指纹 / 密码验证（允许修改 2 分钟）",
                bgColorHex = "#00875A",
                textColorHex = "#FFFFFF",
                dpFn = ::dp
            ) {
                dismiss()
                val graceIntent = Intent(service, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(MainActivity.EXTRA_AUTO_PROMPT_TAMPER_GRACE, true)
                }
                service.startActivity(graceIntent)
            }
            card.addView(grantTamperBtn)
        }

        val backHomeBtn = createStyledButton(
            text = "关闭提示（返回桌面）",
            bgColorHex = "#F2F4F7",
            textColorHex = "#475467",
            topMarginDp = 12,
            dpFn = ::dp
        ) {
            dismiss()
        }
        card.addView(backHomeBtn)

        backdrop.addView(card)
        return backdrop
    }

    private fun createStyledButton(
        text: String,
        bgColorHex: String,
        textColorHex: String,
        topMarginDp: Int = 0,
        dpFn: (Int) -> Int,
        onClick: () -> Unit
    ): Button {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor(bgColorHex))
            cornerRadius = dpFn(14).toFloat()
        }
        return Button(service).apply {
            this.text = text
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(textColorHex))
            background = bg
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpFn(52)
            ).apply {
                topMargin = dpFn(topMarginDp)
            }
            setOnClickListener { onClick() }
        }
    }
}
