# v0.1.0 验证记录

- 日期：2026-12-27
- 构建：`v0.1.0`，`applicationId = com.yanmusic.mobile`，`versionCode = 1`
- 产物：`artifacts/YanMusicMobile-v0.1.0.apk`
- 大小：11,250,283 字节
- SHA-256：`928cfba9a735874ffdde2cd6779ce9e4fe58eb6b2f116286bb552a53e5dce78b`
- 签名：APK Signature Scheme v2；证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`
- `zipalign -c -P 16 4`：通过

## 运行环境

| 项 | 值 |
|---|---|
| 宿主 | Windows 11，WSA `2407.40000.4.0`（MagiskOnWSA 本地安装） |
| Android | Android 13 / API 33 |
| 设备 | WSA `windows_x86_64`，ADB 端口 `127.0.0.1:58526` |
| 宿主窗口 | 1602×939 / 1344×852（平板横屏档位） |
| 原始显示 | 1920×1080，density 200（`wm density reset` 后） |
| 调试窄屏预览 | `am start ... --ez phone_preview true`，仅 `BuildConfig.DEBUG` 生效，逻辑宽度固定 412dp |

## 关键验证结果

| 编号 | 场景 | 结果 | 证据 |
|---|---|---|---|
| V1 | 安装签名 release APK 并启动 | 通过 | `adb install` Success；`dumpsys package` 显示 `versionName=0.1.0`、`versionCode=1`；应用首页正常绘制 |
| V2 | 首页加载真实酷狗内容和封面 | 通过 | 首页出现 8 张匿名可播推荐卡、TOP500/内地榜/电音榜切换条；封面来自 `imge.kugou.com` 的真实图片，不再出现虚构曲目 |
| V3 | 点击推荐卡播放 | 通过 | 播放页显示封面、歌名、歌手、`HQ · 320 kbps`、`平台解码 · MediaPlayer`；5 秒后进度从 00:00 推进到 00:04 以上 |
| V4 | 连续播放 / 切歌 | 通过 | 点击下一首后曲目、封面、背景主题色和歌词切换；媒体按键 `KEYCODE_MEDIA_NEXT` 同样切歌 |
| V5 | 暂停 / 继续 | 通过 | 点击暂停后 MediaSession 为 `state=2`（PAUSED），位置 27547 保持 2 秒不变；继续后恢复 `state=3`（PLAYING）且位置继续增长 |
| V6 | 后台继续播放 | 通过 | `input keyevent 3` 退到桌面 6 秒后，MediaSession 仍为 PLAYING：位置从 7757 到 14095，`PlaybackService` 仍 `isForeground=true` |
| V7 | 媒体按键（MediaSession 回调） | 通过 | `input keyevent 85` 暂停/继续生效；`input keyevent 87` 切换到下一首并更新 MediaSession 元数据 |
| V8 | 前台服务与通知 | 通过 | `dumpsys notification --noredact`：`pkg=com.yanmusic.mobile`，标题=当前歌曲，subText=歌手，text=`正在播放 · HQ · 320 kbps`，actions=4，channel=`yanmusic_playback` |
| V9 | 歌词与主题色随封面变化 | 通过 | 播放《404Hz〈空山野马〉》时主题为暖杏色并显示“酷狗音乐 就是歌多”；切到钢琴曲后主题变为蓝灰色并显示“纯音乐，请欣赏” |
| V10 | 真实搜索 | 通过 | 搜索页点击热门词“纯音乐”，出现真实结果（如“晚风定义”“The Truth That You Leave”“Merry Christmas Mr.Lawrence”），封面、歌手、时长、HQ/SQ 徽标正常，当前曲目高亮 |
| V11 | 音乐库 / 我的页面 | 通过 | “最近播放”显示最近一首；“我的”显示版本、音质偏好、主题、主题色跟随封面、导入本地音乐与播放引擎状态 |
| V12 | 杀进程后恢复队列但不自动出声 | 通过 | `am force-stop` 后 MediaSession 数量 0；重新启动后首页出现上一首的迷你播放条与暂停态（不自动播放），卡片图标跟随修正为播放 |
| V13 | 调试窄屏 412dp 首页 / 播放页 | 通过 | 截图显示底部四标签坞、两列卡片、无侧栏；播放页为上方封面 + 标题 + 单行歌词 + 底部控制条，无裁切 |
| V14 | 16KB zipalign / 签名 | 通过 | `zipalign -c -P 16 4 artifacts/YanMusicMobile-v0.1.0.apk` 退出码 0；`apksigner verify --print-certs` 通过 |

### 真实播放状态样例

```text
YanMusic com.yanmusic.mobile/YanMusic (userId=0)
state=PlaybackState {state=3, position=10689, buffered position=0, speed=1.0, ...}
metadata: description=404Hz《空山野马 (纯音乐)》, 耳机分你一半, 听觉礼物
```

```text
YanPlayback: load start title=404Hz《空山野马 (纯音乐)》 quality=HIGH local=false
YanPlayback: resolved title=404Hz《空山野马 (纯音乐)》 label=HQ · 320 kbps
YanPlayback: engine ready platform=MediaPlayer
YanPlayback: playing title=404Hz《空山野马 (纯音乐)》 durationMs=222672
AudioFlinger: createTrack_l() ...
```

## 播放引擎排查记录

1. 第一次真机播放报“播放引擎初始化失败”：APK 中缺少 libmpv 的全部依赖；重新打包后报 `dlopen failed: library "libc++_shared.so" not found`；补齐 NDK 27 的 libc++ 后又报缺少 `from_chars_floating_point` 符号；改用与 libmpv 构建匹配的 NDK 30 `libc++_shared.so` 后依赖完整。
2. 依赖完整后：AAudio 输出下进程在加载音频约 0.2 秒后 `SIGSEGV`；AudioTrack 输出下 `FILE_LOADED` 后 3ms 即 `PLAYBACK_END eof` 并回到 `IDLE`；OpenSL ES 输出下日志出现 `Configuration error: unknown key` / `Leave AndroidConfiguration`，没有进度。
3. 将输出设为 `ao=null` 后解码正常、歌词能加载，证明音频源与解码链路无问题，阻断点在 WSA 对 native mpv 音频输出的兼容性。
4. 最终切换为系统 `MediaPlayer`（`PlatformAudioEngine`），原服务/会话/队列结构保持不变；签名 release APK 在 WSA 上真实播放并推进进度。

## 未覆盖 / 不能声称已验证

- 实体 Android 手机、平板、真实蓝牙耳机、有线耳机与真实来电/音频焦点抢占。
- 通知栏按钮的直接点击（MediaSession 媒体按键已测试；通知 action 使用同一组服务 Intent/PendingIntent，但未逐项手动点按）。
- `ACTION_AUDIO_BECOMING_NOISY` 的真实耳机拔出广播（代码已注册，缺少硬件触发）。
- 本地 SAF 文件选择、导入后的 `/proc/self/fd` 播放（打开系统文件选择器需要人工操作）。
- 正式版前的跨版本数据库/偏好迁移（当前为首次发布，无更早的新包可升级验证）。
- 酷狗登录/扫码/短信验证、VIP/试听权益的完整状态矩阵（v0.4.0 范围，本版未实现）。
- 所有 Android 版本的横屏平板与手机真机布局；手机竖屏只通过 412dp 窄屏调试预览验证。

## 复现命令（节选）

```powershell
adb connect 127.0.0.1:58526
adb install artifacts/YanMusicMobile-v0.1.0.apk
adb shell pm grant com.yanmusic.mobile android.permission.POST_NOTIFICATIONS
adb shell am start -n com.yanmusic.mobile/com.yanmusic.engine.app.MusicActivity
adb shell dumpsys media_session
adb shell dumpsys notification --noredact
adb shell input keyevent 85   # play/pause
adb shell input keyevent 87   # next
```

发布前构建与测试：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease
```

签名构建的环境变量名见 `README.md`；签名密钥未进入仓库，后续需要由维护者离线备份。
