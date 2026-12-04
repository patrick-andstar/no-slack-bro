#!/usr/bin/env bash
set -euo pipefail

COMPONENT="com.studyguard.app/.receiver.GuardDeviceAdminReceiver"
APK_PATH="app/build/outputs/apk/debug/app-debug.apk"

echo "=== 作业守卫（StudyGuard）Device Owner 一键激活脚本 ==="

if ! command -v adb >/dev/null 2>&1; then
  echo "❌ 未检测到 adb 命令，请先安装 Android Platform Tools 并加入 PATH。"
  exit 1
fi

DEVICE_COUNT=$(adb devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')
if [ "$DEVICE_COUNT" -eq 0 ]; then
  echo "❌ 未检测到已授权的安卓设备。请确认："
  echo "   1. 数据线已连接电脑；"
  echo "   2. 手机已开启「USB 调试」和「USB 调试（安全设置）」；"
  echo "   3. 手机上已点击「允许 USB 调试」。"
  exit 1
fi

if [ -f "$APK_PATH" ]; then
  echo "📦 正在安装/更新最新版 APK..."
  adb install -r "$APK_PATH"
fi

echo "👑 正在激活 Device Owner：$COMPONENT"
if adb shell dpm set-device-owner "$COMPONENT"; then
  echo ""
  echo "✅ 激活成功！正在启动「作业守卫」自动施加系统级防卸载与防强停锁..."
  adb shell am start -n com.studyguard.app/.MainActivity >/dev/null 2>&1 || true
  echo "💡 现在可以重新登录之前临时退出的小米/Google 账号了。"
else
  echo ""
  echo "❌ 激活失败！常见原因及解决方法："
  echo "   1. 手机里仍有已登录账号（如小米账号、微信/Google 账号等）："
  echo "      请先到「设置 → 账号与同步」全部退出，激活成功后再重新登录。"
  echo "   2. 手机开启了「应用双开」或「手机分身」（多用户）："
  echo "      请先关闭应用双开/删除分身用户（可用 adb shell pm list users 检查）。"
  echo "   3. 小米/红米未开启「USB 调试（安全设置）」："
  echo "      请到「开发者选项」中打开「USB 调试（安全设置）」。"
  exit 1
fi
