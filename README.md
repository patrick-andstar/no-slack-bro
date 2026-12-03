# 🛡️ 作业守卫（No-Slack-Bro / StudyGuard）

一款专为**“家长主力安卓手机（如红米 MIUI）晚间借给孩子用「豆包」改作业，防止孩子切出去玩游戏/刷短视频或在豆包内部频道摸鱼”**而打造的轻量级 Android 原生管控应用。

基于 **Kotlin + Jetpack Compose + AccessibilityService + Room + OkHttp** 编写。作业记录保存在本机，配置群机器人后可推送告警与作业报告。

---

## ✨ 核心特性

1. **🌿 妈妈日常零打扰 & 零隐私采集**
   - `IDLE` 待机时不会执行作业应用白名单，也不会写入作业记录。开启防篡改保护后，针对本应用的权限设置仍需家长授权。
   - 递给弟弟前点击首页按钮，可开启作业模式并打开豆包。下拉控制中心的「弟弟作业模式」磁贴也可开启守护。
   - 收回手机时可用系统指纹或锁屏密码（`BiometricPrompt`）退出，也可输入首次使用时设置的管理员密码。

2. **🚫 0 延迟全屏秒拦 + 防 MIUI 悬浮小窗绕过**
   - 采用安卓 8.0+ 无障碍专属系统覆盖层 `TYPE_ACCESSIBILITY_OVERLAY`，**绕开小米「后台弹出界面」限制且无需额外开悬浮窗权限**。
   - 配合 `flagRetrieveInteractiveWindows` 扫描多窗口，同时堵死 MIUI 悬浮小窗与分屏绕过；拦截瞬间执行 `GLOBAL_ACTION_HOME` 将违规 App 压入后台切断音视频播放。
   - 智能动态识别并放行手机已启用的所有输入法（搜狗/讯飞/安全键盘等）与系统来电界面。

3. **🔒 豆包内部频道硬核封堵（专治“在豆包里摸鱼”）**
   - 针对豆包（`com.larus.nova`）真实控件树结构定制：
     - **封堵侧边栏频道抽屉**（`side_bar_layout` 拉开瞬间自动返回关闭）；
     - **封堵第三方娱乐智能体**（对话标题非「豆包/拍题答疑」自动退回）；
     - **封堵内置网页浏览器**（拦截 `WebView` 防借豆包搜小说/看视频）；
     - 完整保留拍题答疑、相机拍照、创建新对话、打字/语音提问等刚需学习功能。

4. **🛡️ 标准级防卸载与自身防篡改保护**
   - 注册 `DeviceAdminReceiver` 禁止桌面长按直接卸载。
   - 拦截系统设置与小米手机管家（`com.miui.securitycenter`）中针对本应用的「强行停止 / 清除数据 / 卸载 / 取消设备管理员 / 关闭无障碍」页面；家长验证指纹或密码后可获得 **2 分钟临时修改宽限期**，绝不锁死自己。
   - 作业模式期间自动挂起低打扰 `ForegroundService` 保活，配合 `BOOT_COMPLETED` 开机广播防止重启逃避。

5. **📊 本地行为取证时间轴 + 免服务器机器人推送**
   - 使用 **Room (SQLite)** 仅在作业模式期间记录：总守护时长、豆包实际亮屏使用秒数、每次试图偷开其他软件与豆包摸鱼的精确时间戳。
   - 支持粘贴 **飞书 / 钉钉 / 企业微信** 群机器人 Webhook 地址（自动识别平台协议），实时推送违规告警（内置 60 秒防刷屏冷却），并在妈妈收回手机退出时自动发送 **《📊 今晚作业模式战报》**。

6. **🌙 晚间防忘自动守护 & 🔐 离线一次性动态口令（TOTP）**
   - 可配置晚间作业时段（默认 `19:00–22:30`）：若妈妈忘记点开启，只要打开豆包即自动进入守护（妈妈手动解锁后自带 15 分钟冷却防误锁）。
   - 内置基于 **HMAC-SHA1** 的 5 分钟离线一次性放行码（区分 `15 分钟放行` / `30 分钟放行` / `彻底退出`，用完即废防二次复用），配套离线网页算号器 [`tools/totp_keygen.html`](tools/totp_keygen.html)。

---

## 🏗️ 项目目录结构

```text
.
├── app/src/main/java/com/studyguard/app/
│   ├── MainActivity.kt                        # 主入口（继承 FragmentActivity 支持生物识别）
│   ├── data/
│   │   ├── GuardPreferences.kt                # Jetpack DataStore 状态机与配置持久化
│   │   ├── StudySessionDatabase.kt            # Room SQLite 会话表与违规事件明细表
│   │   └── GuardCoordinator.kt                # 统一协调中心（状态切换 + 自愈 + 落库 + 推送）
│   ├── security/
│   │   ├── AuthHelper.kt                      # 系统指纹/锁屏密码验证与加盐 SHA-256 密码校验
│   │   └── TotpHelper.kt                      # RFC 风格 HMAC-SHA1 离线一次性动态口令
│   ├── service/
│   │   ├── StudyGuardAccessibilityService.kt  # 核心无障碍守护引擎（白名单拦截 + 豆包频道锁）
│   │   ├── BlockOverlayManager.kt             # TYPE_ACCESSIBILITY_OVERLAY 全屏遮罩与顶部警示条
│   │   ├── WhitelistEvaluator.kt              # 纯函数白名单与输入法/来电/锁屏放行决策器
│   │   ├── DoubaoSlackingDetector.kt          # 豆包控件树频道封堵 & 设置页防篡改检测器
│   │   ├── NightAutoGuardEvaluator.kt         # 晚间防忘自动守护时间窗判定器
│   │   ├── GuardForegroundService.kt          # 作业模式前台通知保活服务
│   │   ├── StudyModeTileService.kt            # MIUI 下拉控制中心快捷磁贴
│   │   ├── AccessibilityStatusHelper.kt       # 无障碍服务开启状态自检
│   │   └── DeviceProtectionHelper.kt          # 设备管理员、省电无限制与 MIUI 自启动跳转
│   ├── receiver/
│   │   ├── GuardDeviceAdminReceiver.kt        # 设备管理员防常规卸载接收器
│   │   └── BootReceiver.kt                    # 重启自动恢复锁机广播接收器
│   ├── network/
│   │   └── WebhookNotifier.kt                 # 飞书/钉钉/企业微信 Webhook 自动适配推送
│   └── ui/
│       ├── HomeScreen.kt                      # 妈妈大字极简主界面、白名单与弹窗管理
│       ├── HistoryAndWebhookTabs.kt           # 作业记录时间轴 & 离线口令箱/机器人配置页
│       └── theme/Theme.kt                     # Material 3 护眼高对比度配色
├── app/src/test/java/com/studyguard/app/      # 核心纯逻辑 JUnit 单元测试集
└── tools/
    └── totp_keygen.html                       # 零依赖离线浏览器算号器（异地发一次性放行码）
```

---

## 🚀 编译与真机安装指南

### 环境要求
- JDK 17
- Android SDK Platform 34（最低支持 Android 8.0）

### 命令行构建与装机
```bash
# 1. 运行单元测试与 Android Lint
./gradlew testDebugUnitTest lintDebug

# 2. 编译 Debug APK
./gradlew assembleDebug

# 3. 通过 USB (ADB) 安装到已连接的安卓手机并启动
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.studyguard.app/.MainActivity
```

### 红米 / 小米（MIUI / HyperOS）首次装机配置
首次打开「作业守卫」后，点击首页右上角 **「设置管理员密码」**，设置并确认自己的密码。此前使用旧版默认密码的用户在升级后也需完成这一步。

按首页体检卡片开启以下权限：
1. **无障碍拦截与豆包频道锁引擎**：点击「去开启」→ `已下载的应用` → `作业守卫 · 专注守护引擎` → 开启开关；
2. **设备管理员防卸载**：点击「一键激活」确认激活（禁止桌面长按直接卸载）；
3. **省电策略与自启动**：点击「一键放行」允许忽略电池优化，并顺手打开 MIUI「自启动」与最近任务栏下拉加锁 🔒。

管理员密码可在首页右上角 **「改管理员密码」** 更新，密码哈希存储在本机。

---

## 🧪 自动化测试覆盖

- `StageOneAuthAndStateTest`：SHA-256 密码哈希校验、状态枚举解析、计时格式化
- `StageTwoWhitelistAndPinTest`：白名单决策器、输入法与来电放行、锁屏认证与系统设置隔离
- `StageThreeSlackingAndTamperTest`：豆包娱乐频道识别、系统设置/小米手机管家防篡改识别
- `StageFourWebhookAndReportTest`：飞书/钉钉/企微平台自动识别、JSON 安全转义与每晚战报汇总
- `StageFiveTotpNightAndDoubaoLockTest`：豆包侧边栏/娱乐智能体/WebView 硬核封堵、TOTP 作用域校验与防重放、晚间时间窗与冷却期

---

## ⚠️ 免责声明

本项目仅供家长/监护人在**自有家庭设备**上辅助未成年人专注学习、合理管理屏幕使用时间，请勿用于任何未经授权的监控用途。
