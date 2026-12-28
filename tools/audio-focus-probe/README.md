# Audio focus probe

仅用于验证 YanMusicMobile 的音频焦点行为，不随应用发布，也不参与根工程的 release 构建。
它只申请并持有一段 `AudioManager` 音频焦点，不播放音频、不读写 YanMusic 的数据。

## 构建与安装

在仓库根目录执行：

```powershell
.\gradlew.bat -p tools\audio-focus-probe :app:assembleDebug
adb install -r tools\audio-focus-probe\app\build\outputs\apk\debug\app-debug.apk
```

## 使用

先让 YanMusicMobile 播放一首可播歌曲，再启动探针：

```powershell
# 模拟临时抢占：持有一段时间后释放
adb shell am start -n com.yanmusic.focusprobe/.FocusProbeActivity --es mode transient --ei seconds 6

# 模拟导航/提示音的可降低音量抢占
adb shell am start -n com.yanmusic.focusprobe/.FocusProbeActivity --es mode duck --ei seconds 4

# 模拟长期抢占：手动 force-stop 前一直持有
adb shell am start -n com.yanmusic.focusprobe/.FocusProbeActivity --es mode gain
adb shell am force-stop com.yanmusic.focusprobe
```

探针会在 logcat 的 `YanFocusProbe` 标签里输出 `request ... result=1` 和 `abandoned`。
这里不是把焦点请求结果当成 YanMusic 的行为结论；应以
`dumpsys media_session`、`dumpsys audio` 的焦点栈和 `dumpsys power` 的
`YanMusic:playback` 锁为主，并结合播放状态和焦点恢复后的实际日志判断。
