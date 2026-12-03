package com.studyguard.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 专为长辈（妈妈）和护眼阅读定制的高对比度清爽配色
private val LightColors = lightColorScheme(
    primary = Color(0xFF1E5EFF),       // 守护蓝
    onPrimary = Color.White,
    secondary = Color(0xFF00875A),     // 安全绿（日常未开启监控时的安心色）
    onSecondary = Color.White,
    background = Color(0xFFF6F8FC),    // 柔和浅灰底色，不刺眼
    surface = Color.White,
    error = Color(0xFFD92D20)          // 告警红
)

@Composable
fun StudyGuardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content
    )
}
