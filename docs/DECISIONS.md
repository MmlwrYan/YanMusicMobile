# 移动端关键决策记录

本文件只记录会影响后续 v0.x 版本的结构性决定。产品功能与验证结果分别见
[v0.x 路线图](ROADMAP.md) 和各版本的验证记录。

## ADR-001：平台 MediaSession + MediaStyle 通知（2026-12-28）

- 状态：已接受并实施于 v0.3.0。
- 适用范围：Android 原生端 `android-native` 分支。

### 背景

v0.3.0 要把播放变成系统认可的前台媒体会话。路线图要求在 Media3 会话层和平台
`MediaSession` + 自绘 `MediaStyle` 通知之间只选一条，并记录理由；无论哪条路都
不能出现第二套队列、播放状态或播放地址生命周期。

移动端已有一个进程级 [PlaybackManager](../app/src/main/java/com/yanmusic/engine/app/PlaybackManager.kt)
作为唯一播放权威，在线播放引擎是
[PlatformAudioEngine](../app/src/main/java/com/yanmusic/engine/app/PlatformAudioEngine.kt)
（Android `MediaPlayer`）。Rust/JNI/libmpv 保留为不随 APK 发布的实验路径。

### 决定

1. **不引入 Media3。** 使用平台 `android.media.session.MediaSession` 和
   `Notification.MediaStyle`，由
   [PlaybackService](../app/src/main/java/com/yanmusic/engine/app/PlaybackService.kt)
   持有前台服务、通知、媒体会话和播放期间的 CPU 锁。
2. **播放、队列和引擎仍只有 PlaybackManager 一处。** 界面通过 Application 持有的
   同一个 `PlaybackManager` 收状态；通知动作和 MediaSession 回调只调用它的公开入口。
   没有新增控制器、第二套队列或 URI 缓存。这里的“持有会话”指服务持有系统会话对象，
   不是另建播放状态机。
3. **音频焦点归 PlaybackManager 管。** 界面、通知、MediaSession 和媒体键的所有
   开始/继续播放都要经过 `resumeForSystem()` 或 `loadCurrent()` 中的同一个焦点申请。
   这样暂停后音频焦点被释放，后台恢复时也不会出现“界面在响、会话不知道”的分裂状态。
   焦点申请使用 `USAGE_MEDIA` / `CONTENT_TYPE_MUSIC` 和 `AUDIOFOCUS_GAIN`。
   - `AUDIOFOCUS_LOSS_TRANSIENT`：仅当失去焦点时确实在播放当前已加载的曲目，才记录
     “焦点恢复后继续”；恢复前保持暂停，不替用户开始新的播放。
   - `AUDIOFOCUS_LOSS`：停止当前播放并释放焦点申请；焦点回来时不自动继续。
   - `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK`：把 MediaPlayer 音量降到 25%，播放保持；
     收到 `GAIN` 后恢复满音量。
   - 用户暂停、拔耳机/音频路由变化（`ACTION_AUDIO_BECOMING_NOISY`）、停止或最终
     播放失败都会放弃焦点。正常暂停时也释放 `AudioFocusRequest`。
4. **CPU 锁只在播放/缓冲时持有。** 服务在状态为 `isPlaying || isBuffering` 时申请
   命名为 `YanMusic:playback` 的 `PARTIAL_WAKE_LOCK`；暂停、停止、失败和服务销毁时
   释放。它只保 CPU，不替代 MediaPlayer 的音频会话，也不保持屏幕常亮。
5. **服务生命周期。** 播放或缓冲开始时启动 `mediaPlayback` 前台服务；通知与
   MediaSession 保留到“停止播放”或队列清空。服务销毁时移除通知、停用并释放会话、
   释放 CPU 锁。`START_NOT_STICKY` 表示进程/服务被系统结束后不自动出声；恢复出来的
   队列和位置由用户在界面里按播放。清单中的 `stopWithTask="false"` 表示从任务列表
   移除任务不主动结束正在播放的服务。

   与路线图原句“前台服务只在播放/缓冲期间存在”的**有意差异**：暂停时保留低优先级
   前台通知和 MediaSession，而不是立刻销毁服务。理由是 Android 12+ 限制应用在后台
   重新启动前台服务；如果暂停就退出前台，锁屏、通知栏和蓝牙媒体键将无法稳定把暂停的
   播放恢复起来。暂停期间音频焦点、CPU 锁和 MediaPlayer 的推进都已释放/停止，因此
   暂停不会继续耗电，也不会占着音频输出；只有“播放中”的服务才持有这些资源。
   这条差异在每次版本评审时都应按真机结果复查。
6. **通知动作使用明确动词。** 通知上的播放/暂停分别发送 `ACTION_PLAY` /
   `ACTION_PAUSE` 到 PlaybackService，不再用会根据点击瞬间状态反转的切换动作；
   “停止”发送 `ACTION_STOP`，上一首/下一首各自发送独立动作。MediaStyle 使用当前
   MediaSession 的 token，同一会话同时供通知、锁屏媒体控件和媒体按键使用。
7. **Android 13+ 通知权限按需解释。** 启动时不弹系统权限框；首次真正开始播放时
   先在应用内解释允许和拒绝的后果，再由用户触发系统权限请求。拒绝后播放继续，
   但通知栏的播放/停止按钮不可用；“我的”页保留持久说明和直达系统通知设置的入口。
   API 33 以下没有运行时权限，不需要该说明弹窗。

### 未选择的方案与原因

- **Media3 `MediaSessionService`**：能提供更完整的系统集成，但会引入一套会话/队列
  生命周期；当前项目已有平台 `MediaPlayer` 和进程内队列，适配层还要把两边状态、
  seek、错误和延迟焦点同步起来。本阶段采用平台会话已经能在 WSA 上验证播放、进度、
  媒体键和焦点行为，减少一层依赖和状态源更符合“唯一播放权威”的约束。
- **给 libmpv/Rust 加 Media3 适配器**：libmpv 在 WSA 的音频输出受限，v0.1.0 已改用
  `MediaPlayer`；为一个实验路径做会话适配不会改善发布包体验。若后续真实硬件证明
  libmpv 输出稳定，再单独评估适配，不在 v0.3.0 混入。
- **暂停即销毁服务，仅保留 PendingIntent 通知**：Android 12+ 的后台启动前台服务限制
  会削弱从通知、锁屏和蓝牙恢复的可靠性；暂停时保留会话并释放重资源是本阶段的折中。

### 后果

- 新增依赖为零；APK 仍是通用 ABI，不含 libmpv/Rust 原生库。
- 音频焦点和耳机拔出处理不再跟服务销毁挂钩；进程尚在时，界面、通知和
  MediaSession 对同一播放状态的引用保持一致。
- 暂停时系统通知栏仍会看到一个低优先级媒体通知，服务在“停止”、清空队列或最终失败
  时才消失。若后续引入 MediaButtonReceiver 并验证后台重建路径可靠，可以重新评估
  暂停时退出前台的方案。
- 真实手机/蓝牙/通话场景仍需实体硬件验收；WSA 不能替代听筒路由、蓝牙断开和
  来电抢占的真机记录。

对应验证见 [v0.3.0 验证记录](VERIFICATION-v0.3.0.md)。
