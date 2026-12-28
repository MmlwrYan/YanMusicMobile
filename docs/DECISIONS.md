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

## ADR-002：可选酷狗登录与权益取链（2026-12-29）

- 状态：已实施于 v0.4.0；付费权益、真实试听与真实 `20028` 验证成功路径未通过验收。
- 适用范围：Android 原生端 `android-native` 分支。

### 背景

v0.4.0 要让用户使用自己已有的酷狗账号权益，同时保持匿名可用、凭据不明文落盘，
并且不能把“登录”或“上游返回了完整 URL”当成绕过付费的入口。桌面端参考实现
KuGouMusicApi 1.6.2 使用 Node 服务保存 Cookie；Android 不能内嵌该服务，也不新增中转。

### 决定

1. **直连酷狗概念版（lite）协议。** 使用 `appid=3116`、`clientver=11440`、
   `srcappid=2919`；二维码 key 使用 `appid=1001` + `plat=4` 换取，随后用 `appid=3116`
   轮询并读取资料。参照实现位于桌面仓库的 KuGouMusicApi 1.6.2，不把其路由表整体搬入 APK。
2. **登录完全可选，只实现扫码。** 不显示手机号验证码半成品入口，不注入 Cookie WebView
   登录页；二维码由官方接口返回的 PNG 直接显示。登录是可撤销的附加能力，匿名首页、
   搜索、榜单、歌单与旧公开取链仍可用。
3. **设备注册是权益取链的前置条件。** 使用随机生成的 GUID/MID/DEV/MAC/WebGL 字段，
   调用 `risk/v2/r_register_dev` 获取 24 位 `dfid`；不采集硬件 IMEI/MAC。注册与取链
   共用同一设备标识；账号切换不会伪造硬件身份。
4. **凭据只存 Android Keystore 密文。** token 与设备标识由 AES-256-GCM 加密后写入
   SharedPreferences；不降级明文，`allowBackup=false`，不进入队列/收藏快照、日志或错误文案。
   退出、切号和登录失效清除会话与验证缓存，保留设备标识与音乐库。
5. **权益取链先请求真实可用档位，再做实际降级。** 只支持 128、320、FLAC；按曲目 hash
   选择对应档位，每次以 CDN 返回的码率/扩展名决定 UI 档位。`20018` 视为登录失效；
   `20028` 视为安全验证；`35104`/`31863` 视为会员或音质限制；`20006`/`20010` 等
   协议/参数失败不再伪装成权益不足。所有失败只留在酷狗音源内处理。
6. **试听只接受真实短片段。** 完整取链失败后才请求 `free_part=true`，且只有上游明确
   标记非完整音频或返回时长明显短于曲目时长时才展示“试听片段”。即使试听入口返回完整
   文件也不播放、不冒充试听；没有找到可复现的真实试听片段时，宁可保留权益错误。
7. **账号状态变化必须使旧权益结论失效。** 登录、退出、切号或失效后作废旧预解析与当前流，
   保留收藏和队列；切号当前实现为“先清理旧会话，再打开新二维码”，取消不恢复旧会话，
   避免旧账号凭据与新二维码同时存在。
8. **安全验证使用受限官方页，不使用任意 JS 桥。** `20028` 的 `ssa-code` 只用于构造
   酷狗官方 HTTPS 页面 URL；WebView 仅允许 `kugou.com` 子域作为顶层导航，禁用文件/内容访问、
   下载、混合内容和多窗口，不暴露 JavaScript 接口。用户取消、超时或页面失效回到错误态；
   用户明确选择后才重放一次，不自动循环。

### 未选择的方案与原因

- **内嵌 Node/KuGouMusicApi 或加自建中转**：会把桌面服务、Cookie 处理和依赖整体带入 APK，
  与本项目“Kotlin 直连酷狗、无第二外部服务”的约束冲突。
- **用 WebView 承载账号登录并注入 JS 桥**：可以在网页里拿到 Cookie，但会扩大攻击面，
  也违反路线图“验证容器没有任意 JS 桥”的要求；扫码原生轮询已经完成闭环。
- **把 token 放普通 SharedPreferences 或数据库**：实现简单但违反凭据保护门槛；Android
  Keystore 的设备绑定密钥更适合短会话。
- **统一伪装成“权益不足”**：会把登录失效、签名错误与真实付费限制混在一起，用户无法知道
  下一步是重登、等验证还是购买；v0.4.0 已拆成独立错误分类。
- **把试听入口返回的完整文件当试听播放**：会绕开付费，即使上游行为像一个 bug 也不利用；
  当前实现拒绝没有明确短音频证据的结果。

### 后果与未通过项

- 概念版协议与签名盐值来自第三方参考实现，上游变化会使登录或取链失效；Android 端只维护
  v0.x 用到的五条链路，不承诺协议兼容性。
- 当前验证账号没有会员或已购内容，因此“已登录且有权益”无法在真机确认；试听片段在抽样
  付费曲目上没有从上游返回；真实 `20028` 未触发，容器只完成了预览超时/取消/域外导航拦截
  和 URL 策略单测，真实验证成功后的重试仍待验证。
- 域名策略严格按路线图只允许酷狗官方 HTTPS 域名；如果官方验证页本身需要跳转到第三方
  验证码域名，当前容器会拦截并让用户回到错误态。后续若要放行，必须先修改本决策和
  安全门槛，不能为了“能用”悄悄放开。
- 验证容器没有 JS 桥，因此无法自动判断验证是否成功；用户通过显式“我已完成，重试一次”
  触发一次重放。这个交互需要在真实 `20028` 事件上继续验收。
- Debug 构建保留 `verification_preview` / `expire_session_preview` 两个验收入口，Release
  构建中 `BuildConfig.DEBUG` 为 false，不会展示验证预览或执行失效模拟。

对应验证见 [v0.4.0 验证记录](VERIFICATION-v0.4.0.md)。

## ADR-003：Room + DataStore 与旧快照迁移（2026-12-29）

- 状态：已实施并验证于 v0.5.0；已知限制见下。
- 适用范围：Android 原生端 `android-native` 分支。

### 背景

v0.1–v0.4 用单个 SharedPreferences 文件保存音乐库和播放状态，读写在主线程直接
`getString`/`apply`。v0.5.0 要把收藏、最近、队列、曲目元数据快照和播放状态改到 Room，
设置改到 DataStore，同时不能丢掉用户从 v0.3/v0.4 升级上来的队列、进度、收藏和主题。

### 决定

1. **Room 1 保存音乐库和播放状态。** 采用 `tracks`（曲目身份/展示快照）、`favorites`、
   `recent`、`queue`（有序引用）和单行 `playback_state` 五张表。收藏/最近/队列只存
   `trackId`/顺序，不重复存展示字段；队列保留重复曲目。`playback_state` 同时保存
   `currentIndex` 与 `currentTrackId`，队列顺序变化时优先按曲目身份恢复。
2. **DataStore 1 保存设置。** 主题和音质偏好进独立 DataStore 文件，Room 只存音乐库/播放
   状态。设置损坏不会连累曲目和队列。Room schema version、DataStore `schema_version` 和
   导出的 schema JSON 一起进入仓库，后续变更必须带迁移。
3. **SharedPreferences 只作为迁移来源和回退。** 首次 v0.5 启动读取旧键 `favorites_v1`、
   `recent_v1`、`queue_v1`、`playback_state` 等，逐表解析，成功后写 `migration_v5_done`。
   旧文件在迁移后永久保留，不删除；迁移失败时不写标记、本轮使用旧快照继续显示，下次启动重试。
   这样既不破坏用户可读数据，也避免“一次性迁移失败后永久空库”。
4. **逐表/逐条容错，不静默全清。** JSON 分区损坏只重建该分区；单条无效只跳过该条并
   warning。Room 读取失败时先只读打开 SQLite 逐表抢救可读行，隔离/重命名坏库后重建；
   整库物理打不开时只能重建所有 Room 表，但 DataStore 设置保留。为防底层
   SQLiteOpenHelper 自动删掉损坏库并静默重建，加载前用只读 `integrity_check` 主动识别。
5. **启动一次读取，写入异步顺序化。** `LibraryStore` 在构造时通过 IO 阻塞等待一次
   Room/DataStore 读取，使 `PlaybackManager` 构造后立即拥有完整、暂停的初始状态；之后的
   `saveLibrary/savePlayer/savePosition/saveTheme/saveQuality` 只投递到顺序 Channel，
   由 IO 协程串行执行。写入失败节流提示“本次改动可能未保存”，不崩溃。
6. **进度与最近播放的写入口令。** 最近播放在引擎实际进入 playing 后才记录；进度每
   5 秒（20 个 250ms tick）写一次，并在暂停、切歌、后台 `onStop`、服务移除/销毁时补写。
   不按 250ms 写数据库。
7. **本地 SAF 曲目使用 content URI。** v0.5.0 实测发现 `/proc/self/fd/N` 交给 MediaPlayer
   会以 EACCES 失败，因为 mediaserver 无法访问本进程描述符。改为把持久化 URI 传给
   `setDataSource(Context, Uri)`；`localAvailable` 只是运行时可验证字段，不写入 Room。
   重启和每次点击前用 `openFileDescriptor` 探测，文件缺失/授权失效时保留列表并显示徽标与原因。
8. **落盘范围保持不变。** Room、DataStore、旧 prefs 里都不存播放地址、Cookie、账号 token
   或原始响应；账号仍只在 Keystore 密文中。`allowBackup=false` 保持不变。

### 未选择的方案与原因

- **继续用 SharedPreferences JSON**：无法达到 Room/DataStore 的路线图门槛，也没有事务化
  的表级边界和正式的数据库版本；v0.5.0 不采用。
- **直接用 Room 的破坏性迁移/自动删除损坏库**：会把“升级后东西还在”这个核心目标变成
  静默丢失；已实测底层在整库损坏时会自动删文件，故加只读 `integrity_check` 前置检查。
- **每张表一个 SQLite 文件**：可以物理隔离损坏，但会带来多连接、多事务、跨文件恢复的
  复杂度；本阶段采用单库内逐表抢救，整库不可读时才全表重建并提示。
- **把 Track JSON 在每个分区重复存**：会把收藏/最近/队列一致性分散；统一 `tracks` 快照
  加引用表更容易做逐表解析、清理孤儿和迁移测试。
- **继续依赖 `/proc/self/fd` 或少解析路径**：真实 WAV 导入已证实 MediaPlayer 无权读该
  路径；content URI 是 Android MediaPlayer 支持公开数据源路径。
- **把所有设置都混进 Room**：主题/音质是小偏好，DataStore 读写接口更合适，也能在 Room
  损坏时保留用户设置。

### 后果与限制

- 启动需要一次同步等待本地 IO（数据量数百首以内），换来 `PlaybackManager` 的唯一真相和
  不闪空库；后续规模增大时应改成 async gate，而不是继续增加阻塞。
- 表级损坏的抢救逻辑保留其他可读表（单元测试和 WSA 删表实测）；整库无法读取时 Room 表
  无法挽回，只能重建并保留 DataStore 设置，启动对话框明确报告。
- 写入失败（含注入 `SQLiteFullException`）只在测试中验证用户提示和防崩溃；没有真实填满
  WSA 磁盘做压力测试。
- 真实 SAF 导入/重启播放/删除后不可用已验证；系统设置撤销已持久化 URI 授权未单独实测。
- v0.3.0/v0.4.0 公开包已升级；v0.1/v0.2 旧安装包未重跑，同格式旧快照由迁移单测覆盖。

对应验证见 [v0.5.0 验证记录](VERIFICATION-v0.5.0.md)。
