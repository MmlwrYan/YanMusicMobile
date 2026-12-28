# v0.3.0 验证记录

- 日期：2026-12-28
- 版本：`0.3.0`，`versionCode = 3`，`applicationId = com.yanmusic.mobile`
- 产物：`artifacts/YanMusicMobile-v0.3.0.apk`
- 大小：11,299,463 字节
- SHA-256：`a54300c9116af5949ccee3da22d76e510835688fb86ec67c43b69b5a8ea1ca61`
- 签名：APK Signature Scheme v2，签发证书与 v0.1.0 / v0.2.0 相同（SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`）；`zipalign -c -P 16 4` 通过
- 测试：`testDebugUnitTest` 4 个测试类共 21 例全部通过（无新增失败）
- 环境：WSA `2407.40000.4.0` / Android 13 / API 33 / x86_64；宿主窗口 1602×939，Android 显示 1920×1080 / density 200
- 构建：同源码签名 release 包用于通知权限全流程、音频焦点、息屏长播、Activity 重建、进程结束恢复和 v0.2.0 → v0.3.0 升级；调试包（versionCode 3）仅用于通过 `run-as` 投递通知动作 Intent（release 包不可 `run-as`）

## 1. Android 13 通知权限与拒绝后的说明

1. 清空签名 release 包数据、运行 `pm revoke com.yanmusic.mobile android.permission.POST_NOTIFICATIONS` 后首次打开应用。应用没有在启动时立刻弹系统权限框。
2. 从首页点击“播放全部”开始真实在线播放后，应用先显示自己的说明对话框：“开启通知栏控制”，内容写明允许通知可从通知栏和系统媒体控件暂停/继续/切歌，拒绝后播放仍继续但通知栏播放/停止按钮不可用，之后可在“我的”中前往系统设置开启。截图：`docs/screenshots/v0.3-notification-permission.png`。
3. 点击应用内“允许通知”后才出现系统权限对话框；在系统框选择“不允许”。权限保持 `granted=false`，MediaSession 仍为 `state=3`、进度继续推进，没有被权限拒绝打断。
4. 打开“我的”页时，设置卡片下方持续显示“通知栏控制未开启”，副标题写明通知栏播放/停止按钮不可用、播放仍会继续、点击可前往系统设置。应用内说明不会因为一次拒绝而伪装成已可用。
5. 点击“通知栏控制未开启”卡片可打开系统的 YanMusic 通知设置页，页面显示“所有 YanMusic 通知”开关为关闭。用开关开启后返回应用：卡片消失，包权限为 `granted=true`，通知记录出现（`pkg=com.yanmusic.mobile id=1001`、`actions=4`、`category=transport`、`vis=PUBLIC`），播放未被暂停，说明授权后同一前台服务能正常显示控制。

## 2. 通知、MediaSession 与动作语义

实际播放时系统状态（节选）：

```text
Media button session is com.yanmusic.mobile/YanMusic (userId=0)
state=PlaybackState {state=3, position=... , speed=1.0, ...}
NotificationRecord(... pkg=com.yanmusic.mobile ... id=1001 ... actions=4 ... category=transport ...)
```

在同一调试包上，使用 Android 的 `cmd media_session dispatch` 与通知动作对应的
`PlaybackService` 动作 Intent 做了如下记录。动作 Intent 是通知
`PendingIntent.getForegroundService(...)` 实际携带的同一个 action；开发包通过
`run-as com.yanmusic.mobile am start-foreground-service --user 0 ...` 投递，发布包不可
使用 `run-as`。

| 操作 | 结果 |
|---|---|
| MediaSession `dispatch pause` | MediaSession 从 `state=3` 变为 `state=2`；CPU 锁记录消失；音频焦点栈为空；通知仍在并显示已暂停 |
| 通知动作 `ACTION_PLAY` | 回到 `state=3`；重新出现本应用的音频焦点项；重新出现 `YanMusic:playback` CPU 锁 |
| 通知动作 `ACTION_NEXT` | 当前曲目从 `这世界那么多人 (钢琴曲)` 切换到 `夜的钢琴曲5 (钢琴曲)`，`YanPlayback` 记录 `using prefetched stream`，继续播放 |
| 通知动作 `ACTION_STOP` | `PlaybackService` 实例消失；通知记录数为 0；音频焦点栈为空；CPU 锁记录消失；MediaSession 不再存在 |

限制：WSA 2407 的窗口化环境没有可用的 Android 通知栏、锁屏界面和最近任务界面。
`cmd statusbar expand-notifications` 无法展开面板，`dumpsys window windows` 中也没有
StatusBar / NotificationShade / Keyguard 窗口。因此“通知栏/lock screen 实体控件被手指或
蓝牙耳机点击”的最终界面路径没有在本轮硬件上取得截图；本轮验证的是系统通知对象、
MediaSession、媒体按键会话和通知携带的动作全部指向同一服务、同一播放状态机。实体机
仍需完成该界面验收。

## 3. 音频焦点

测试使用仓库中的独立探针 [tools/audio-focus-probe](../tools/audio-focus-probe/README.md)
（包名 `com.yanmusic.focusprobe`，只申请/释放 `AudioManager` 焦点，不播放音频、不读写
YanMusic 数据）。它模拟另一媒体应用，不等同于真实来电或蓝牙硬件。调试包与签名 release
包都跑过这组场景；以下以 release 的复测记录为主，调试包的动作和通知界面流程见前两节。

### 3.1 临时抢占：恢复时自动继续

- 探针 `mode=transient, seconds=5` 日志：`request ... result=1`（GRANTED）；5 秒后 `abandoned`。
- 探针持有焦点时：焦点栈中 YanMusic 项为 `loss: LOSS_TRANSIENT`；MediaSession 为
  `state=2`（暂停）；`YanMusic:playback` 锁消失。
- 探针释放焦点后：MediaSession 回到 `state=3`（播放），`YanMusic:playback` 锁重新出现。
  说明“失焦时原本在播放”的曲目在焦点恢复后自动继续。

### 3.2 永久抢占：必须由用户再次播放

- 探针 `mode=gain` 持有焦点后，焦点栈中只剩探针，YanMusic 的焦点项消失；随后采样
  MediaSession 为 `state=2`，不持有 CPU 锁（调试包的另一轮在探针持有期间即观察到
  `state=2`）。
- `am force-stop com.yanmusic.focusprobe` 后等 2 秒：MediaSession 仍为 `state=2`，
  焦点栈为空；没有自动恢复播放。
- 再执行 `cmd media_session dispatch play`：MediaSession 回到 `state=3`，焦点栈重新出现
  YanMusic，CPU 锁重新出现。

### 3.3 可降低音量的抢占

- 探针 `mode=duck, seconds=4`：焦点栈中 YanMusic 为 `loss: LOSS_TRANSIENT_CAN_DUCK`，
  MediaSession 保持 `state=3`；释放后仍保持播放。
- 该路径调用 `PlatformAudioEngine.setVolume(0.25f)`，并在 GAIN 时恢复满音量；本轮
  没有测量实际声压级，只确认未暂停且走的是降低音量分支。

### 3.4 暂停/停止释放资源

- 用户或 MediaSession 暂停：CPU 锁消失、音频焦点栈为空、MediaSession `state=2`，
  但服务/通知保留以支持继续控制。
- 停止、清空队列或最终失败：服务退出、通知移除、MediaSession 释放、音频焦点放弃、
  CPU 锁释放（见第 2 节 `ACTION_STOP` 的记录）。

本轮无法在 WSA 上模拟真实来电、真实蓝牙断开或直接注入系统保护的
`ACTION_AUDIO_BECOMING_NOISY`（ADB shell 发送被 ActivityManager 拒绝：`not allowed to
send broadcast android.media.AUDIO_BECOMING_NOISY`）。代码在 PlaybackManager 初始化时
注册该广播，收到后调用 `pauseForSystem()`（暂停并释放焦点）；相应硬件场景未完成真机验收。

## 4. CPU 锁与 30 分钟息屏连续播放

- 使用签名 release 包，当前曲目队列已连续播放并在后台/息屏前保持 `state=3`。以
  `input keyevent 223`（`KEYCODE_SLEEP`）关闭 Android 显示；WSA 对
  `KEYCODE_POWER` 不一定执行休眠。`dumpsys power` 确认 `mWakefulness=Asleep`。
- WSA 宿主组件 `com.microsoft.windows.systemapp` 在宿主输入重定向时会持有
  `FULL_WAKE_LOCK 'LifetimeRedirectionHandler' ACQUIRE_CAUSES_WAKEUP`，曾把显示重新
  点亮；它不属于 YanMusic。验收期间最小化 WSA 宿主窗口后该锁释放，归零重测；播放器
  保持前台服务与只保 CPU 的 `PARTIAL_WAKE_LOCK 'YanMusic:playback'`。
- 归零重测：首次熄屏命令在 `2026-12-28T22:55:32` 执行，首个采样点
  `2026-12-28T22:55:35`，末个采样点 `2026-12-28T23:27:41`（设备时钟），采样跨度
  32 分 06 秒；每分钟一次，共 33 次。33 次全部为 `mWakefulness=Asleep`、MediaSession
  `state=3`、`YanMusic:playback` 锁持有、进程 PID 不变（4746）；没有一次暂停、
  缓冲失败或服务消失。
- 自动切歌 9 次，跨 8 首不同歌曲：

```text
22:56:52 夜的钢琴曲5
22:59:00 大鱼 (钢琴曲)
23:04:17 未闻花名 (remix: 茅野愛衣)
23:06:50 晚风定义 (听歌报告纯音乐)
23:10:58 纯音乐 (DJ版)
23:14:18 404Hz《空山野马 (纯音乐)》
23:18:01 予你无言的心跳 A Silent Heartbeat for You
23:21:57 这世界那么多人 (钢琴曲)
23:26:52 夜的钢琴曲5 (钢琴曲)
```

  这 9 次切歌的日志均有 `using prefetched stream`，紧接着 `playing ... durationMs=...`；
  相邻两次切歌没有跳到同一首，播放位置连续推进，没有出现双播或卡住。
- 23:27:41 末次采样时仍在 `state=3`，`PlaybackService` 为前台服务；随后用
  `KEYCODE_WAKEUP` 唤醒显示，播放继续。长播结束后还完成了 Activity 重建、音频焦点
  复测和进程结束恢复验收（见后续章节）。

## 5. 生命周期与进程被结束后的行为

- `PlaybackService` 启用了 `android:foregroundServiceType="mediaPlayback"` 与
  `android:stopWithTask="false"`；`onStartCommand` 返回 `START_NOT_STICKY`。
- 签名 release 包播放中把显示密度从 200 改为 220（未在 Activity 的 `configChanges`
  中声明，因此触发重建）。`logcat -b events` 显示同一进程内
  `wm_on_destroy_called` → `wm_on_create_called`（23:28:51.531 → 23:28:51.548），
  进程 PID 仍为 4746；重建前后 MediaSession 均为 `state=3`，前台服务仍在，
  `YanMusic:playback` 锁持续持有，`YanPlayback` 没有新的 `load start` 或引擎初始化日志。
  随后把密度重置回 200 也再次经历相同的重建，播放没有中断。
- 从播放页按返回后，WSA 主屏位于前台，Activity 进入 paused/stopped，但服务仍在运行、
  MediaSession 仍为 `state=3`、CPU 锁仍在；没有触发 `wm_on_destroy_called`，因此本轮
  只能证明“退到后台不重建引擎/不打断播放”，不能把 WSA 主屏返回等同于 Android
  `finish()`。WSA 的窗口化主屏也没有 Android 最近任务卡片，真正的从最近任务划卡需在
  实体设备上验收。
- 签名 release 包播放中执行 `am force-stop com.yanmusic.mobile`：进程消失，MediaSession
  数 0、`PlaybackService` 实例 0、音频焦点栈为空；重新打开后首页仍是当前曲目
  `404Hz《空山野马 (纯音乐)》`，迷你播放条显示播放按钮而非暂停按钮，
  `media_session` 与 `PlaybackService` 均不存在，没有自动出声，也没有新的播放日志。
  即“进程被结束时不会自动恢复出声”。
- 暂停态下的媒体会话仍保留；只有“停止”、清空队列或最终播放失败会移除通知和销毁服务。
  暂停时退出前台服务会影响 Android 12+ 后台恢复通知/锁屏/蓝牙媒体键，因此本轮保留了
  后台媒体会话并只释放音频焦点与 CPU 锁；完整取舍见 [ADR-001](DECISIONS.md)。

## 6. v0.2.0 → v0.3.0 覆盖升级

1. 在 WSA 安装签名 `v0.2.0`（versionCode 2），授予通知权限，打开首页并点击“播放全部”，
   确认播放 `404Hz《空山野马 (纯音乐)》`，MediaSession 为 `state=3`。
2. 不卸载，执行 `adb install -r app-release.apk` 安装签名 `v0.3.0`；`dumpsys package`
   显示 `versionCode=3`、`versionName=0.3.0`。
3. 重新启动后，首页仍显示恢复的当前曲目 `404Hz《空山野马 (纯音乐)》` 与收起队列的
   迷你播放器，按钮为播放态；`media_session` 会话数为 0，`PlaybackService` 实例数为 0，
   没有 CPU 锁。没有自动出声。截图：`docs/screenshots/v0.3-upgrade-restored.png`。

## 7. 构建、签名与自动测试

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --console=plain --no-daemon
```

- 测试结果：`KugouClientTest` 7 例、`AudioParamsTest` 9 例、
  `EventTypeContractTest` 2 例、`MpvEngineUninitializedTest` 3 例，共 21 例通过；
  `lintVitalRelease` 随 release 构建通过。
- APK 产物先由构建签名再由 `Copy-Item` 保存到 `artifacts/YanMusicMobile-v0.3.0.apk`；
  `apksigner verify --print-certs` 显示签名证书 SHA-256 与 v0.1.0 / v0.2.0 一致。
- `zipalign -c -P 16 4` 通过。没有新增 Maven 依赖，也没有新增原生库；APK 仍只有
  AndroidX 自带的 `libandroidx.graphics.path.so`。

## 8. 截图

- `docs/screenshots/v0.3-notification-permission.png`：首次播放时的通知权限说明。
- `docs/screenshots/v0.3-me-notification-card.png`：拒绝通知后“我的”页的持久说明。
- `docs/screenshots/v0.3-upgrade-restored.png`：v0.2.0 → v0.3.0 覆盖升级后恢复的暂停态。

## 9. 仍未覆盖

- 实体手机/平板、系统锁屏和通知栏的真实 UI 点击、Android 最近任务划卡，以及真正
  `finish()` Activity 后的回归（WSA 上已验证 Activity 销毁重建、退后台继续播放）。
- 真实来电、耳机/蓝牙断开和系统 `AUDIO_BECOMING_NOISY` 广播；本轮仅用另一个应用
  模拟音频焦点抢占，用受保护广播无法注入为边界记录。
- 本地 SAF 导入出声、弱网故障注入、长稳与 60 分钟以上 soak 仍留给后续版本。
- 账号登录、会员/试听权益和音质矩阵仍属于 v0.4.0；Room/DataStore 迁移仍属于 v0.5.0。
