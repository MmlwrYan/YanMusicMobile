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

## ADR-004：歌词解析、缓存、取消与播放页（2026-12-29）

- 状态：已实施并验证于 v0.6.0；已知限制见下。
- 适用范围：Android 原生端 `android-native` 分支的播放页和歌词链路。

### 背景

v0.5.0 的歌词只下载普通 LRC，按“标题包含 + 时长最近”选候选；请求是 fire-and-forget，
没有缓存、失败态和翻译。真实探测发现：`未闻花名`/`夜的钢琴曲5` 会返回同一首完全无关的
`The Seasons Op. 37b: June - Barcarole`；`晴天` 也出现 hjt 等同名翻唱候选；KRC 的
`[language:...]` 才带翻译且翻译行数必须与 timed line 对齐；同一首歌上游可能有多个
score 不同的 KRC 版本，较近的时长候选不一定带翻译。

### 决定

1. **KRC 优先，LRC 回退；只做行级同步。** KRC 解码严格按酷狗格式（Base64、4 字节头、
   16 字节循环 XOR、zlib），解析 `[start,duration]<...>` 的时间与行文本，剥离逐字标签；
   翻译从 `[language:...]` 的 JSON 读取。只有翻译行数等于 timed line 数才逐行合并；
   缺失/损坏/错位时隐藏翻译。普通 LRC 保留多时间标签、offset 和纯音乐占位行。v0.6 不
   实现逐字动画、桌面歌词或歌词特效。
2. **歌曲身份优先于“找到一个候选”。** 搜索同时带标题、hash、duration；匹配使用规范化
   标题（去括号版本说明、大小写/空白/标点）、歌手集合（多歌手交集，长名字允许一个字符
   的简繁/近似差异）、时长容差和上游 score。错歌/同名翻唱/时长超限不取第二名硬凑。
   明确标题或专辑带纯音乐/伴奏/钢琴曲等标记时按纯音乐处理；纯音乐占位行另做行级识别。
3. **歌词缓存与 Room 分离。** `LyricCache` 放在系统可清理的 `cacheDir/lyrics`，键为
   `hash:duration`（曲目身份 + 版本时长），默认 80 条/72h，保存 LOADED/EMPTY/
   INSTRUMENTAL 与翻译；失败不缓存，读取到损坏/过期文件即删除。采用文件 LRU 而不是
   Room 表，避免把可再取的较长文本混入状态数据库，也让用户能在播放页显式清理。
   清理时递增 epoch，旧请求的迟到写回会因 epoch 不符被拒绝。
4. **取消与代次是正确性的一部分。** 歌词 HTTP 用 OkHttp 的异步 `enqueue` 并在协程取消
   时 `call.cancel()`；`PlaybackManager` 维护自己的请求代次和曲目身份。切歌、重试、seek
   取消旧请求；seek 仅在歌词仍在加载/尚未开始时重启，已加载或空的终态不重复网络。
   任何结果写回前同时校验代次和当前曲目身份。刷新已有歌词失败保留旧歌词并提示，首次
   失败进入 FAILED 并给重试按钮；歌词与音频取链/播放器准备相互独立。
5. **高亮只由播放位置驱动。** `activeLyricIndex` 用二分查找计算，tick 仍以 250ms 更新
   进度但不逐帧请求/写网络；暂停时 tick 不再重复写同一状态，seek 立即用新位置重算。
   UI 只读 snapshot，不在 composable 里请求歌词。
6. **播放页状态明确，翻译不挤控制。** 加载、无匹配、纯音乐、失败、本地无歌词各有专属
   文案；有翻译时宽屏显示 5 行、窄屏显示 3 行，否则 9/5 行；长歌词/翻译和长歌名/长歌手
   都用显式行高、上限和省略，防止两行标题重叠或内容挤掉控制。
7. **封面按字节有界，失败用占位。** `CoverCache` 改为按位图 `allocationByteCount` 计
   32 MiB 上限，输入限制 6 MiB，解码长边限制 1024px；不把“请求了无损”当实际结果，
   播放页仍只显示 `StreamLease` 实际档位和比特率。封面缓存本轮只放内存，不落盘。
8. **队列跳转保留队列。** 新增 `playAt(index)` 取代队列面板调用 `playQueue`；
   保存当前队列、随机历史和仍与新当前项相邻的下一首标记。面板打开自动滚到当前项；
   100+ 行用 LazyColumn 重建/滚动，移除/清空走原有单一权威。

### 未选择的方案与原因

- **继续仅凭标题包含和时长最近选候选**：真实数据已经产生错歌；同名翻唱/错误时长会
  直接把别人的歌词贴到当前曲目。
- **翻译行数不一致时按宽松索引补齐**：看起来“有翻译总比没有好”，实际会把翻译贴错行；
  隐藏是更安全的失败方式。
- **歌词放进 Room 或单独长期媒体库**：歌词体积大于曲目快照、可变且由上游控制；系统
  缓存目录 + 用户可清理的 72h 缓存更符合“按曲目缓存一个有上限的期限”。
- **只做内存歌词缓存**：进程重启/离线进入播放页就无法复用；本轮文件缓存能跨重启，
  同时保持 80 条/72h 上限和可清理。
- **用阻塞 HTTP 或每行一个请求**：阻塞调用无法真正取消旧请求；每行请求会放大网络与
  错位风险。KRC 一次取全文、按位置本地计算。
- **把封面也落磁盘**：需要另一套上限/清理/防盗链/有效期策略；v0.6 只要求真实加载和
  有界缓存，内存字节上限 + 统一占位足够，离线封面缺口在限制中说明。

### 后果与限制

- 本轮在线的全部测试曲目都返回 KRC，真实“KRC 失败→LRC 回退”未自然触发；解析器单测
  覆盖两种格式和回退后的解析，不把该路径记作真机已验证。
- 歌手/纯音乐判断是启发式：异常改名、罗马音、翻唱可能漏匹配；带纯音乐字样的合集
  可能被提前按纯音乐处理。保留“暂未找到匹配的歌词”而不是硬贴，是优先正确的取舍。
- 歌词缓存位于 `cacheDir`，系统可回收；离线可复用缓存，但不等于长期离线歌词库。
  普通 LRC 没有翻译是上游格式限制。
- 封面没有磁盘缓存；离线重启后的封面占位不阻塞页面，但需联网重新进入才恢复真实图片。
- 离线模拟通过无效 Private DNS 造成 DNS 失败；WSA 虚拟以太网在飞行模式/关闭 Wi-Fi 后
  仍连通，未做物理断网。100 首以上队列验收含 Debug Room 注入的长标题合成曲，会在
  验证记录中明确区分真实搜索结果与合成测试记录。
- 紧凑横屏下正文需要滚动才能看到歌词；控制条始终固定可见。没有实体硬件验证。

对应验证见 [v0.6.0 验证记录](VERIFICATION-v0.6.0.md)。

## ADR-005：错误分类、有限重试、离线恢复与脱敏诊断（2026-12-31）

### 背景

v0.6 的失败路径把 `KugouException` 的原文、`MediaPlayer` 的 `what/extra` 和 HTTP 状态混在
同一条 `lastError` 里：界面既无法区分“断网”“权益不足”“地址过期”，也无法说明下一步；
每个失败只有一次固定重试，既没有退避/抖动，也不能表达“每曲每轮”的上限。预取失败后
`maybePrefetchNext()` 会在每个 tick 重新尝试，弱网下会变成每秒一次的后台请求。v0.6 的
启动/存储/歌词失败也没有可导出的脱敏现场，用户报问题时只能靠口述。

### 决定

1. **错误分类是播放器状态的一部分。** 新增 `PlaybackErrorKind`（离线、超时、网络、DNS/TLS、
   上游协议/服务、需要验证、登录失效、权益不足、地区受限、地址过期、CDN 拒绝、解码、
   本地文件、存储、播放器、未知）和 `PlaybackFailure`。`PlaybackErrorPolicy` 统一把
   Kotlin/Java 异常、酷狗业务失败码、HTTP 状态和 `MediaPlayer` 错误映射到分类、用户文案和
   下一步动作。界面只显示分类标题、受控文案和动作提示；原始上游码、HTTP 状态、异常类名
   只进入脱敏诊断事件。没有“不可恢复”的分类也允许用户手动重试，但自动重试只针对
   `retryable` 分类。
2. **每首歌每轮有界重试。** 初始尝试之外最多再试 2 次（`MAX_RETRIES_PER_TRACK = 2`），
   指数退避基准 1s、2s、4s、8s 封顶，±25% 抖动；重试任务可取消且带代次校验。只有进入
   稳定播放（位置超过 3s）才清空当前曲目的重试和连续失败预算；“准备成功但立刻失败”的流
   仍沿用预算，避免准备/失败循环。准备超时 45s，播放进度停滞 25s 进入超时失败，而不是
   永远转圈。
3. **自动跳过是有限且非循环的。** 自动重试耗尽后，只有自动续播路径且分类允许跳过时才
   跳到下一首，连续失败最多 3 首；不再从队列末尾绕回列表开头，持续失败会停在明确的
   终态并保留队列。用户主动点播/播放当前曲失败时 `skipOnFailure=false`，不会把用户
   选的歌静默切走。手动“重试播放”重置本曲预算、清空旧预取并强制重新取链，不改队列。
4. **预取也是请求。** 没有网络不预取；预取失败不打断当前播放，但同一目标曲目每轮最多
   尝试 3 次，退避 2s/4s/8s 封顶；之后交给真正切歌时的正式解析路径。队列/音质/网络
   变化仍会使旧预取作废。地址过期或 CDN 拒绝时强制新 lease 并清空旧预取，下一首不得
   复用上一首过期地址。
5. **网络变化进入可恢复离线态。** `NetworkMonitor` 监听默认网络，回调切回主线程。
   播放中掉线时停止引擎、记录位置、进入 `waitingForNetwork`（“等待网络恢复”，通知同步
   显示），恢复网络后仅当离线少于 120s 才自动从该位置重新取链并继续；达到阈值则保持
   暂停并提示“网络已恢复，离线时间较长，已保持暂停”，必须由用户点击播放。暂停/失去
   音频焦点时取消等待，退出等待状态；本地曲目和空闲/终态不因网络回调改变播放状态。
6. **诊断只在本机、用户手动导出。** `DiagnosticLog` 是有界内存环（最多 120 条），记录
   启动、错误分类、重试调度、跳过、网络变化、存储写失败、歌词/预取失败等脱敏事件，不
   自动上传、不接第三方统计/崩溃 SDK、不写敏感日志文件。`DiagnosticsSnapshot` 的
   JSON（`schemaVersion: 1`）包含版本/构建类型、Android API/厂商/型号、引擎、音频输出、
   当前状态、队列/索引/重试次数、当前曲目身份（本地曲目只显示 `local`，不含 content URI）
   和最近事件。导出走系统 `CreateDocument` 文件选择器，由用户决定保存位置和是否发出。
7. **脱敏在写入和导出两处兜底。** `DiagnosticsRedactor` 把 URL 降到 scheme/host/path
   （丢弃查询和片段），`content://` 一律替换为 `<local-content-uri>`，对 token、cookie、
   dfid、mid、signature、accesskey、qrcode、userid、guid、authorization、password、
   secret 等键值对（以及 Cookie 头）替换为 `<redacted>`，并清理控制字符、限制长度。
   事件中的曲名、错误文案、当前曲目标题/歌手/专辑、导出 JSON 都经过同一套清洗。
8. **验收钩子只在 debug。** `DebugFaults` 通过 Intent extras 在解析边界注入超时/HTTP 403/
   503/缺字段/CDN/地区/权益/登录/解码故障、延迟和一次 CDN 中断；`MusicActivity` 的定时
   网络切换也只读 debug extra。另在 `src/debug` 提供导出广播接收器，用于播放中注入和
   `seek_end`/网络模拟。Release 的 `BuildConfig.DEBUG` 为 false，release 清单不包含该
   接收器（已验证），没有界面入口；不得把调试钩子描述为用户功能。

### 未选择的方案与原因

- **无限重试或整队列循环跳过**：会把上游短暂故障放大成请求风暴，且用户可能永远无法
  回到队列末尾；用每曲 2 次重试 + 连续 3 首跳过上限和明确终态替代。
- **把 HTTP 状态/上游码直接作为主提示**：对用户不可操作且容易泄漏内部实现或地址；只
  在诊断事件里保留脱敏后的分类和码。
- **失败后不自动续播/一律自动跳过**：前者让网络抖动后的播放停在原地，后者会静默跳过
  用户主动选的歌；按加载入口（用户点播 vs 自动续播）区分，并保留手动重试。
- **把诊断持久化到数据库或自动上传**：扩大凭据/隐私泄漏面且需要新的生命周期与清理
  规则；v0.7 只留内存环和用户触发的 SAF 导出。
- **用第三方崩溃/统计 SDK**：与“仅本机、明确同意才发出”的边界冲突，且增加原生依赖。
- **等待网络时继续尝试请求/持有旧地址**：会消耗流量且可能拿到过期地址；等待期间停引擎、
  恢复后强制新 lease，超时/停滞后才重试。

### 后果与限制

- 诊断环在进程死亡后丢失；v0.7 没有持久化诊断文件，崩溃/ANR 现场只能靠导出前的内存
  事件和 Android 日志。
- `NetworkMonitor` 只看默认网络是否有 `INTERNET` 能力；网络有连通但没有互联网（例如
  需要登录的 Wi-Fi）或 DNS 被污染时，会被归类为网络/DNS 错误并走有界重试，而不是
  离线等待。无效 Private DNS 造成的失败是 `DNS_TLS`，不是 `OFFLINE`。
- 离线自动恢复阈值是固定 120s，不是系统节电/用户习惯模型；长离线不自动出声是安全
  默认，代价是恢复后需要再点一次播放。
- 完整自动跳过链、>120s 长离线、60 分钟/20 首长播、真实 Wi-Fi/蜂窝切换、实机存储写满
  和切后台/息屏/Activity 重建没有在 v0.7 的 WSA 会话中全部跑完；WSA 在无可见窗口时会
  停止媒体播放（参见 Microsoft/WSA#462）且宿主窗口失焦会触发音频焦点丢失，导致长测
  被外部打断。未完成项必须在 [v0.7.0 验证记录](VERIFICATION-v0.7.0.md) 中继续列为
  未通过，不能由单元测试替代真机结论。
- v0.7 只做错误/网络/诊断；桌面端 9 项侧边栏功能、畅听/概念 VIP 领取、主题/字体/动效
  对齐仍属于 v0.8/v0.9 的门槛（见路线图 §4.1），本 ADR 不改变该排期或降级要求。

## ADR-006：v0.8 全部登录方式与手动 token 登录（2026-12-31，实施中）

### 背景

YanMusic 桌面 2.0.1 的 `Login.vue` 实际暴露四种登录方式：酷狗扫码、手机验证码、账号密码
和微信扫码；`api/user.ts` 分别对应 `/login/qr/*`、`/captcha/sent`、`/login/cellphone`、
`/login`、`/login/wx/create`、`/login/wx/check`、`/login/openplat`。桌面服务端另有
`/login/token`（`/v5/login_by_token`）用于刷新登录，但桌面登录页没有手动输入 token 的
入口。v0.4 的 Android 端只实现了酷狗扫码。

### 决定

1. **登录走酷狗官方接口，不新增自有中转。** 手机验证码发送/登录、账号密码、手动 token
   三条链路在 Android 侧复刻桌面 `server/util` 的 Android 签名、AES-CBC-PKCS7 hex 加密、
   lite AES 固定 key/iv 的 t1/t2/p3 和 RSA `pk`，并保持与桌面 `useAxios(android)` 相同的
   参数、请求头和 JSON 请求体签名。登录请求体、token、密码、验证码、AES 随机 key 都不写日志。
2. **手动 token 必须是真实验证。** token 用户手动提供，同时需要 userid（桌面 `/login/token`
   的上游 `login_by_token` 需要这两个字段；实现前按真实响应核对）。请求真实上游后以响应中
   的新 token/userid 为准，不能凭本地输入直接判定成功；上游失败按受控错误返回。账号会话只经
   `AuthStore` 的 Android Keystore 密文保存，退出、切号、失效时清除；不得用 token 绕过会员/付费权益。
3. **统一 AuthManager 表单状态机。** 新增 `LoginMethod`、`LoginFormUiState` 和
   `sendSmsCode/loginBySms/loginByPassword/loginByToken`：验证码 60 秒倒计时、发送与登录
   分开的 loading、任务取消和代次、字段校验、错误/成功/安全验证事件、会话保存后刷新资料。
   UI 已按桌面 `Login.vue` 重构为全屏 `YanLoginScreen`：渐变背景、返回圆钮、首次使用提示、
   420dp 圆角卡片、底部“其他登录方式”圆形图标，内容覆盖扫码/验证码/账号密码/Token；
   旧二维码弹窗已移除。微信在决定前不显示为可用入口。手机验证码/账号密码/token 登录
   返回 `ssa-code` 时复用受限 `KugouVerificationDialog`；取消会清空待重放动作，用户
   完成后只重放一次原登录动作，再次要求同一验证则进入终态，不循环弹页或重放。
4. **微信登录：移动应用 OpenSDK 直接打开微信 + 最小中转（2027-01-01 更新）。** 用户确认采用
   “移动应用凭据 + 中转服务”，且要求**直接打开微信 App 授权而不是扫码**，凭据稍后提供、由用户
   在实体安卓手机验证。Android 端用 `wechat-sdk-android:6.8.44` 的 `SendAuth` 拉起微信
   （`WXEntryActivity` 回调 code/state），App 只把 code 发给中转服务 `POST /wechat/exchange`
   换 `openid/access_token`，再按桌面 `login_openplat.js` 的 lite 语义调酷狗
   `/v6/login_by_openplat`（AES-CBC-hex `params`、RSA `pk`、`t1/t2/t3`、`openid`、`partnerid=36`、
   `force_login=1`）。**AppSecret 只存在中转服务，不进入 APK/仓库**；AppID 与中转地址通过
   构建环境变量 `WECHAT_APP_ID`/`WECHAT_RELAY_URL` 注入，未配置时登录页明确显示“未配置微信登录”，
   不伪造入口。中转参考实现见 `tools/wechat-relay/`。用户提供凭据并部署中转前，微信授权/登录
   记为未验证，不计作 v0.8 门槛通过。
5. **测试分两层。** 纯协议层用桌面 CryptoJS/node-forge 的固定向量做单测（全是假手机号/
   假 token）；真实环境验证需要真实手机号验证码、账号密码、微信扫码和有效 token。没有
   凭据时不得用模拟响应冒充真实登录成功。二维码/验证码/密码/token 的取消、过期、限流、
   重复点击和网络失败都要在真机补状态/交互测试（UI 已接入，但本轮 WSA 窗口不可用）。

### 未选择的方案与原因

- **把桌面本地 Node 服务整体搬进 Android 或调用电脑上的服务**：增加体积、生命周期和
  局域网依赖，也无法保证手机独立可用。
- **只保留酷狗扫码，不实现其他方式**：不满足 v0.8 全部登录方式要求。
- **把用户 token 当普通字符串先存下再试**：会造成未经上游验证的“假登录”和凭据泄漏风险。
- **把微信 secret 硬编码进公共仓库**：第三方 OAuth 凭证不应由实现者擅自扩散；需要在
  用户知情后决定安全方案。

### 后果与限制

- 截至 2026-12-31，已落地手机验证码发送/登录、账号密码登录、手动 token 登录的协议加解密/
  签名/响应解析，以及 AuthManager 状态机；新增 `KugouLoginProtocolTest` 7 例，完整单测
  86 例通过。登录页 UI 已按桌面 `Login.vue` 实现（扫码/验证码/账号密码/Token，旧二维码
  弹窗已移除；微信未显示为可用入口），但尚未在 WSA 目视/交互验证；**微信扫码链路、
  真实账号登录验证尚未完成**；登录安全验证容器已代码接入（复用现有 WebView 容器，
  尚未 WSA 实测）。
- 本轮没有向真实手机号发送验证码，也没有提交任何真实 token/密码；真实验证需要后续
  用户提供可用方式或有效凭据。
- WSA 窗口本轮被外部最小化，v0.7 的长播/长离线等真机验证继续被阻塞；v0.8 的未发布书面
  实现不改变 v0.7 仍未通过退出门的状态。
- **2027-01-01 更新**：微信直接打开微信登录、中转参考实现与 openplat 协议已落地（185 例单测
  通过）；用真实账号鉴权头完成 token 登录、VIP/收藏/私人 FM/云盘/一起听/已购/登录态播放的
  WSA 上游验证（详见 [v0.8.0-alpha.2 验证记录](VERIFICATION-v0.8.0-alpha.2.md)）。同轮修复：
  `login.user.kugou.com` 证书不匹配两级子域导致 token/短信登录 TLS 失败（改走 gateway +
  x-router，避免明文 HTTP）；“我的”页账号卡片误用旧 `vip_type` 显示“未开通会员”（改以 VIP
  详情 `busi_vip` 的 tvip/svip 为准并显示桌面同款“畅听/概念”徽标）；已购音乐请求体缺
  `appid`（数值）/`clientver` 导致上游报错。**微信授权/中转/openplat 真实登录仍待凭据与实体
  手机验证**；短信/密码登录无真实凭据未验证。

## ADR-007：每日权益（畅听/概念 VIP）的服务器日期与独立领取（2026-12-31，实施中）

### 背景

桌面 YanMusic 2.0.1 的个人中心把权益拆成“领取畅听会员”和“升级概念会员”两块独立卡片。
领取日期来自 `/server/now` 指向的 `/v1/server_now` 并换算为北京时间日期；今日是否已领取
看 `/youth/month/vip/record` 的日期列表；概念会员身份来自 `/user/vip/detail`（概念版
`/v1/get_union_vip`，`busi_type=concept`）的 `busi_vip` 中 `product_type=svip` 且
`is_vip=1`。领取实际请求 `/youth/v1/recharge/receive_vip_listen_song`，升级实际请求
`/youth/v1/listen_song/upgrade_vip_reward`。

### 决定

1. **日期只信服务器。** 登录后通过 `POST /v1/server_now`（`x-router: usercenter.kugou.com`，
   `plat=3`）取服务器时间；秒/毫秒和常见字段名都兼容，最终用 UTC+8 转为 `YYYY-MM-DD`。
   `receive_day` 必须在点击领取时重新向服务器取当天日期，不能使用本地时区、UTC 日期或
   旧缓存。服务器时间获取失败时阻止领取/升级并给出可重试错误，不用本机日期猜。
2. **今日畅听与概念身份分开判断。** `todayClaimed` 只由月记录列表是否包含服务器今天决定；
   概念会员仍是 `busi_vip.svip` 的活跃记录。不能把“登录”“免费曲”或旧 `tvip` 当成今日
   已领取；没有活跃概念记录时不能把升级卡片显示为已完成。月记录按桌面代码只读取
   `data.list`（无 `status` 时也解析；明确非成功才报错），详情、领取、升级按 status 语义处理。
3. **两个动作，两个结果。** 领取调用 `/youth/v1/recharge/receive_vip_listen_song`，查询参数
   `source_id=90139`、`receive_day=<服务器日期>`，空请求体 Android 签名 POST；升级调用
   `/youth/v1/listen_song/upgrade_vip_reward`，参数 `kugouid=<userid>`、`ad_type=1`。
   `status=1` 或升级 `error_code=297002` 视为成功/已生效；297002 只对升级有效。升级只在
   `todayClaimed` 或已有概念权益时允许，不能单独买会员、绕过付费或伪造领取成功；动作后
   必须重新拉月记录/详情刷新真实状态，网络失败时不假称成功。
4. **并发与生命周期。** `AuthManager` 新增 `VipUiState` 和 `refreshVip/claimDailyVip/
   upgradeToConceptVip`：领取/升级互斥，同一时刻只有一个 VIP 请求；登录成功/刷新资料时
   异步拉权益，失败不遮挡已有头像资料；登出、切换账号、登录失效会取消 VIP 任务并清空状态。
   上游错误文案经过脱敏后展示，不记录 token、手机号或原始响应。
5. **自动领取按显式设置运行。** 桌面 `autoReceiveVip` 默认关闭；`SettingsStore` 持久化
   `auto_receive_vip`（旧 DataStore 缺键时为 false）。Me 页“实验性功能”下提供桌面同文案
   开关“自动领取 VIP / 每次启动自动领取每日 VIP”。AuthManager 启动读取设置；开启且已
   登录时（启动、登录成功/资料刷新、开启开关）执行自动尝试，每用户每个服务器日期最多
   一次：未领取则尝试领取、无概念权益则尝试升级，失败静默、不阻塞播放、不循环、不写
   假状态；之后重新拉真实月记录/详情。关闭后不再自动尝试；登出/登录失效保留该设置值。
   自动领取的开关及两卡均尚未在 WSA 目视或真实账号交互验证。
6. **UI 对照。** Me 页只需在已登录时显示“每日权益”两张独立卡：畅听卡使用绿色已领取态、
   概念卡使用橙色已升级态，禁止未先领取畅听时升级；卡片复用桌面 `Profile.vue` 的标题、
   图标、到期文案（NaN/空值不伪造）与 loading/错误/重试反馈。进入 Me 时刷新资料并触发权益。
7. **测试。** `VipProtocolTest` 6 例覆盖 UTC+8 日期边界（15:59:59Z/16:00:00Z）、服务器
   时间秒/毫秒/嵌套字段、月记录字符串/纪元/紧凑日期、`tvip/svip` 详情过滤、领取与 297002
   升级语义、到期文案阈值；`SettingsAutoReceiveVipTest` 1 例覆盖默认关闭与 DataStore
   往返；完整单测 93 例通过。

### 未选择的方案与原因

- **用手机本地日期或 UTC 日期决定 `receive_day`**：跨时区/午夜会领错天或被上游拒绝；桌面
  的 UTC 比较也不能照搬到移动端，统一使用服务器时间 + UTC+8。
- **把畅听/概念合并成一个按钮**：违背两个独立权益的要求，且无法表达“先领取后升级”的先后
  依赖；桌面也分两块卡片。
- **把 297002 当失败**：上游用它表达“概念会员今日已升级/已生效”，应刷新后显示已完成，
  不能报错重试。
- **用 token 登录就视为 VIP**：登录只是账号身份，不提供权益；必须用真实权益接口。
- **本地直接改 VIP 状态或自动循环领取**：可能造成假状态和请求风暴；只以服务器响应和重新
  拉取结果为准。

### 后果与限制

- 截至 2026-12-31 已落地每日权益的协议解析、状态机、Me 页两张权益卡（含 loading/错误/
  重试/到期文案）、`autoReceiveVip` 开关与每用户每天最多一次的自动尝试，以及 7 项单测
  （完整单测 93 例通过）；**权益卡、开关和自动领取均未在 WSA 目视或真实账号交互验证**，
  不能计作 v0.8 退出门通过。
- 本轮没有真实登录账号/WSA 窗口，未调用真实月记录、领取和升级接口；测试账号是否有领取
  资格、上游真实错误码（297002 以外）和字段形态仍未验证。真实测试需要有效登录会话，且
  不得购买会员或伪造成功。
- 服务器时间失败时按安全策略阻止领取（不同于桌面的本地时间兜底）；这是为避免时区边界
  误领而取的更严格行为，若上游稳定性需要调整应在验证记录中说明。

## ADR-008：桌面同源的三态主题与旧偏好迁移（2026-12-31，实施中）

### 背景

桌面 YanMusic `setting.ts` 的 `theme` 默认是 `system`（可切换 `light`/`dark`）；Android
之前只持久化一个 `dark_theme` 布尔值，新装默认浅色，也没有跟随系统。这与“theme 及其设置
一律保持和桌面端一致”的要求不符，且直接改成三态若处理不当会丢掉用户之前显式选择的
浅色/深色。

### 决定

1. 新增 `ThemeMode(SYSTEM/LIGHT/DARK)`，默认 `SYSTEM`，标签为“跟随系统/浅色/深色”，
   与桌面主题模式语义一致；`resolve(systemDark)` 只负责把模式解析为最终明暗。
2. `SettingsStore` 新增 `theme_mode` 键；读取顺序为：已有 `theme_mode` → 旧
   `dark_theme` 存在时映射为显式 DARK/LIGHT → 都没有时才 SYSTEM。旧 v0.1–v0.4 数据
   迁移和 `migrateLegacy` 同样写入显式模式；`saveTheme(Boolean)` 继续兼容旧调用但写入
   显式模式，不会把旧偏好悄悄改成跟随系统。
3. `PlaybackManager` 暴露 `themeMode` StateFlow，并在初始化时按当前系统配置解析出
   `darkTheme`；`setThemeMode/cycleThemeMode` 立刻持久化并更新解析值。Activity 创建/
   恢复时调用 `refreshSystemTheme()`，只有 SYSTEM 模式跟随系统明暗变化。
4. Me 页“主题”入口从二态开关改为三态循环（跟随系统 → 浅色 → 深色），图标/文案显示
   当前模式；切换后写入 DataStore，重启保留。
5. 测试：ThemeMode 解析与循环顺序单测、SettingsStore 三态和旧 saveTheme 显式模式往返
   （Robolectric）；已有迁移/主题测试保持通过。当前完整单测 95 例通过。

### 未选择的方案与原因

- **继续只保留 dark_theme 布尔值**：无法表达“跟随系统”，也不符合桌面默认。
- **直接把所有用户默认改成 SYSTEM**：会覆盖已有的显式浅色/深色选择；采用迁移规则保留。
- **每次界面组合时读系统并忽略持久化**：无法支持显式 light/dark，也无法在 Activity
  重建后恢复；由 PlaybackManager 持有并在系统变化时刷新。
- **只改外观但保留不匹配的旧文案**：Me 页明确显示“跟随系统/浅色/深色”，不把 toggle
  当作三态设置的假象。

### 后果与限制

- 本轮只完成 theme 的三态与旧偏好迁移；桌面外观还包括主题色来源（跟随封面/预设/自定义、
  全局主题色）、全局字体/歌词字体、歌词页背景模糊/律动/过滤/字号字重颜色、动效 token 与
  减少动画、圆角/层级 token 对照等，均尚未实现，仍是 v0.8/v0.9 的外观门槛。
- 三态主题没有在 WSA 上目视/交互验证（WSA 窗口仍被外部最小化）；只验证了代码编译、
  持久化/解析单测与已有迁移测试。系统主题变化依赖 Activity 重建/onResume 刷新，未做
  真实系统切换测试。
- 当前所有 UI 仍不是桌面端完整重构；登录页和权益卡已按桌面结构实现，其余页面/导航的
  全局 UI 对齐仍需在 v0.8 后续完成。

## ADR-009：已购音乐的只读协议、分页状态与页面边界（2026-12-31，实施中）

### 背景

桌面侧边栏“我的乐库 → 已购音乐”由 `Purchased.vue` 提供单曲/专辑两个页签、本地搜索、
加载更多与数量统计；请求经桌面服务端调用酷狗 `/openapi/copyright/v1/audio/get_goods`
与 `/openapi/v1/copyright/get_album_goods`（Android 签名、POST，需要 userid/token）。
移动端此前完全没有已购音乐功能。

### 决定

1. `PurchasedProtocol` 对照 `Purchased.vue` 的解析逻辑实现两个解析器：优先读 `data.goods`
   与 `data.total`，兼容根级 `goods/list`；歌曲从 `audio_info` 取最高优先 hash
   （hash_high → hash_flac → hash_320 → hash_128 → item.hash）、时长、专辑信息与
   `album_cover`（`{size}` → 400）；专辑取 `album_id`、`album_name`、`singer_name`、
   `cover`。缺 hash/歌名/专辑 ID 的条目跳过，不补假数据。
2. `KugouClient.purchasedSongs/purchasedAlbums` 复用 Android 签名 POST，与桌面模块字段
   对齐（page/pagesize/deleted/need_audio_info/area_code）。`status` 存在且非 1、或缺少
   `status` 但 `error_code != 0` 视为失败；20018 按登录失效处理。
3. `AuthManager` 新增 `purchased` 分页状态：单曲与专辑独立加载、互不阻塞；第一页成功后
   记录真实 total 与 hasMore；加载更多按 id 去重追加；失败保留已有条目与错误信息供重试；
   登出/失效/切换账号清空已购状态并取消任务。分页大小 30（与桌面 PAGE_SIZE 一致）。
4. `PurchasedScreen` 对照桌面结构：返回按钮、标题与单曲/专辑计数、单曲/专辑页签、各自
   的本地搜索、单曲列表（YanSongRow，支持播放全部、单项操作）、专辑封面网格、加载中/
   空态/错误重试/加载更多/刷新。歌曲列表点击即把当前筛选结果作为队列从该索引播放。
   未登录时显示“登录后查看已购音乐”与登录入口；登录后自动加载。
5. 入口暂放在 Me 页“我的乐库”分区的“已购音乐”行，由 MusicApp 的页面浮层承载，系统
   返回键先关闭该页面；后续导航按桌面 9 项重构时会迁移到侧边栏对应位置。

### 未选择的方案与原因

- **用本地收藏/最近播放冒充已购**：语义完全不同，会误导用户；不采用。
- **未登录也请求接口**：上游必须 userid/token，会出现假空列表；先提示登录。
- **专辑卡做成可点击打开详情**：专辑详情页/专辑歌曲接口尚未移植，做成点击会是无响应的
  死按钮；本版专辑卡只读展示，待专辑详情页面实现后再接入点击。

### 后果与限制

- 已购音乐页面与协议均未在 WSA 目视/交互验证，也未用真实已登录账号调用上游；已购记录
  是否存在、字段真实形态、分页与 20018 行为都待真实账号验证。
- 专辑详情/播放尚未实现；排序、批量操作等桌面能力未做。当前入口在 Me 页而非桌面侧边栏，
  导航重构尚未进行。
- `PurchasedProtocolTest` 3 例覆盖嵌套/根级 goods、hash 优先级、字段映射、封面尺寸替换、
  缺字段跳过与空响应；完整单测 98 例通过。

## ADR-010：移动端“我的乐库”枢纽与桌面分区导航（2026-12-31，实施中）

### 背景

桌面 `Sidebar.vue` 的导航分两组：发现音乐（为您推荐、探索发现）与我的乐库（我最喜爱、私人 FM、
我的云盘、已购音乐、一起听、播放历史、听歌档案）。移动端此前只有“推荐/搜索/音乐库/我的”四个
底部页签，且“音乐库”把收藏与最近播放混在一个双页签页面里，既没有桌面分区，也没有为后续页面
留出入口。

### 决定

1. 底部页签标签改为桌面命名：**为您推荐 / 搜索 / 我的乐库 / 我的**。搜索是移动端保留的全局
   入口；桌面侧边栏没有搜索项，但保留它是为触控场景服务。探索发现尚未实现，因此暂不增加对应
   页签。
2. “我的乐库”从收藏/最近双页签改为**分区枢纽页**：按桌面侧边栏“我的乐库”的顺序只展示已实现
   的入口——我最喜爱 → 已购音乐 → 播放历史。尚未实现的私人 FM、我的云盘、一起听、听歌档案不
   显示，待实现后再按桌面顺序加入，避免出现无响应入口或假入口。
3. 把原“音乐库”的双页签拆成两个独立页面：`FavoritesScreen`（我最喜爱 → 歌曲列表，支持播放
   全部与取消收藏）与 `HistoryScreen`（播放历史 → 本机最近播放列表）。两者与已购音乐共用
   返回标题栏；返回键/标题栏返回先回“我的乐库”枢纽，再按退出当前页签处理。
4. `MusicApp` 增加 `libraryPage` 状态（hub/favorites/history）；切换任意底部页签、返回或从其他
   入口打开页面时重置到 hub。已购音乐仍作为页面浮层，从枢纽或 Me 页进入，返回时关闭。
5. 宽屏布局（侧栏/导航栏）暂时仍是四个主导航项，不冒充桌面的 9 项侧边栏；移动端分区枢纽是
   当前可用的适配形式。

### 未选择的方案与原因

- **把未实现的分区先列入枢纽并显示“开发中”**：会形成死入口或占位 UI，不符合路线图。
- **在手机底部直接放 9 个页签**：触控宽度不足，也不符合桌面分区的信息层级。
- **保留旧“收藏/最近播放”双页签不改**：无法承载后续云盘/FM/一起听/档案，也不对应桌面导航名。
- **把已购音乐并入“我的乐库”页签内容**：会丢失独立返回与分页状态；仍用独立屏幕与返回入口。

### 后果与限制

- 我最喜爱目前只有歌曲分类（桌面还有歌手/专辑/视频）；播放历史目前只是本机最近播放列表，
  搜索/日期分组/回访次数/移除与清空等桌面能力尚未实现，需要后续 Room 迁移与页面化；本轮
  未改动 Room schema。
- “探索发现”页、私人 FM、我的云盘、一起听、听歌档案仍未实现；宽屏侧栏未扩展为桌面 9 项。
- 本导航重构未在 WSA 目视/交互验证；只完成了编译、已有 98 项单测与 Debug 构建。

## ADR-011：Room v2 播放历史元数据与历史页增强（2026-12-31，实施中）

### 背景

桌面 `History.vue` 的播放历史有搜索、按日期分组、播放次数、单条移除与确认清空（另有统计
页签）。此前移动端 recent 表只有 trackId 与 sortOrder，历史页只能显示“最近播放”列表，
无法表达最后播放时间与回访次数；也没有移除/清空入口。

### 决定

1. Room 数据库升到 **v2**（`StateDatabase.SCHEMA_VERSION = 2`）：`recent` 表增加
   `playedAtMs INTEGER NOT NULL DEFAULT 0` 与 `playCount INTEGER NOT NULL DEFAULT 1`，
   实体字段用 `@ColumnInfo(defaultValue=...)` 与迁移默认值一致；新增 `MIGRATION_1_2`
   用两条 ALTER TABLE 保留旧记录（旧记录的最后播放时间为 0、播放次数为 1），并导出 2.json。
2. `HistoryEntry(track, playedAtMs, playCount)` 进入 `LibrarySnapshot.history` 与
   `StoredState.history`；`StateDao.loadRecentHistory()` 连接 tracks 读回元数据。
   `StateBackend.saveHistory` 是带默认空实现的独立方法，测试假实现不需要改动；真实实现
   在一个事务里写入曲目、清空并重建 recent、清理孤儿曲目。旧迁移/失败回退路径把旧
   recent 合成为 playedAtMs=0、playCount=1 的历史条目；数据库抢救读取 v1 表时缺列按 0/1。
3. `PlaybackManager` 在曲目被记为已播放（`markPlayed`）时写入当前时间并把该曲目的
   `playCount` +1，最近 100 首上限不变；收藏切换时在 `saveLibrary` 之后补写 history 元数据，
   避免 saveLibrary 重建 recent 时丢失时间/次数；新增 `removeFromHistory(trackId)` 与
   `clearHistory()`，只影响历史，不影响队列、收藏与当前播放。
4. `HistoryScreen` 对照桌面歌曲页签：搜索框（标题/歌手/专辑，不区分大小写）、按设备本地
   日期分组（今天/昨天/M月D日/跨年日期；旧记录为“较早”）、每首显示“N 次”播放次数、单条
   移除按钮、带二次确认的“清空”按钮（确认清空/取消）；空历史、无搜索结果各有空态与返回
   入口。搜索/清空是纯本地行为。
5. 测试：`HistorySupportTest` 覆盖本地日期分组与旧记录“较早”；`StateRepositoryHistoryTest`
   覆盖历史元数据 Room 往返、saveLibrary+saveHistory 顺序，以及手工构造 v1 database 后
   通过 MIGRATION_1_2 打开、旧记录默认 0/1、再写入新元数据。当前完整单测 101 例通过。

### 未选择的方案与原因

- **在内存中保存时间/次数不落库**：重启会丢失，无法满足外观/行为设置类持久化与升级保留。
- **用当前播放时间回填旧记录**：会伪造历史日期；旧记录明确归入“较早”。
- **把新增列写成可空而不给默认值**：需要额外的读时判空，旧数据语义不清；使用 NOT NULL
  默认值与迁移一致。
- **清空历史同时清空队列/收藏**：桌面语义只清历史；不采用。

### 后果与限制

- 尚无桌面“统计”页签（最近 7 天回访、时段偏好、常听歌手、高频歌曲），也未实现桌面
  `/playhistory/upload` 的账号历史同步/合并；当前历史为主机本地数据。
- 未做真实 WSA 交互验证，也未验证 v0.7.0 → 本版本的真实覆盖升级（仅单测构造 v1 数据库
  验证迁移）；v1 迁移测试使用手工建表与 v1 identity hash，并不等同于完整设备升级。
- 101 例单测通过、Debug 构建成功；本轮未发布任何版本，v0.7.0 发布物不变。

## ADR-012：播放历史“统计”页签与桌面同口径聚合（2026-12-31，实施中）

### 背景

桌面 `History.vue` 除歌曲列表外还有“统计”页签：4 张统计卡片（累计播放、估算时长、活跃天数、
复听占比）、近 7 天回访柱状图、时段偏好、常听歌手、高频歌曲与最常回访专辑。移动端上一轮
只有歌曲页签（搜索/日期分组/次数/移除/清空），统计部分尚未实现。

### 决定

1. `HistoryStatsCalculator` 为纯函数（输入历史条目、参考时间、时区），口径逐项对照桌面
   `historyStats`：累计播放按播放次数求和（每次至少按 1 计）；估算时长为曲目时长×播放次数；
   活跃天数为有最后播放时间的条目按本地日期去重后的天数；复听占比为 `playCount>1` 的曲目
   占比；近 7 天按最后播放日期统计曲目数；时段按最后播放小时分到凌晨/上午/下午/夜晚；
   歌手按 `, ， 、 / & feat. ft.` 拆分并累计次数；高频歌曲按次数降序再按最后播放时间降序。
2. 与桌面的一处有意差异：迁移来的旧记录 `playedAtMs=0` 不参与近 7 天与时段归类（桌面会
   把时间 0 当作有效日期）；本机不把未知时间伪造成“凌晨/某天”，其余累计指标仍计入。
3. `HistoryScreen` 增加“歌曲 / 统计”页签。统计页签用 LazyColumn 承载：2 列统计卡片、
   7 天柱状图、时段进度条、常听歌手排行（次数/歌曲数/相对条）、高频歌曲（封面/次数/最后
   播放时间）、最常回访专辑高亮；空历史显示空态与“去首页听听”。点击统计中的歌曲暂不
   播放，与桌面统计页的非交互行一致。
4. 测试：`HistoryStatsTest` 2 例覆盖桌面口径（累计/时长/活跃天数/跨度/复听占比/7 天/时段/
   歌手拆分/专辑/高频排序/卡片文案）与空历史、时长格式化边界；完整单测 103 例通过。

### 未选择的方案与原因

- **在 UI 里即席计算且不可测**：口径容易与桌面漂移；抽成纯函数并固定时区测试。
- **把旧记录时间 0 当作 1970 年或本地时段**：会伪造统计；明确排除出日期/时段统计。
- **把统计页与“听歌档案”合并成一个新页面**：桌面已有独立 History 统计与 MusicJournal
  档案；先补齐 History 统计，档案页另做永久档案/时间轴/年度回顾，避免语义混淆。
- **新增播放时长记录**：桌面也按“时长×次数估算”；保持同口径，不额外发明精确收听时长。

### 后果与限制

- 尚未实现桌面“分享听歌统计”的图片分享功能；统计仍只基于本机历史，无账号同步。
- “听歌档案”（永久档案、时间轴、周汇总、年度回顾、摘要/清空、旧历史基线）仍未实现。
- 统计页未在 WSA 目视/交互验证；本轮只验证编译、103 项单测与 Debug 构建。

## ADR-013：已购专辑详情、专辑歌曲解析与播放（2026-12-31，实施中）

### 背景

上一轮已购音乐页面把专辑卡做成只读展示，因为桌面专辑详情（`AlbumDetail.vue` + `/album/songs`）
尚未移植；这导致已购专辑无法打开或播放。桌面专辑歌曲来自 Android 签名的
`/v1/album_audio/lite`（`x-router: openapi.kugou.com`、`kg-tid: 255`，字段放在
`base`/`audio_info`/`album_info` 中，由 `mapAlbumSong` 映射）。

### 决定

1. 新增 `AlbumSongsProtocol`：从响应的 `data.info/list/song_list/songlist/songs` 等位置提取
   条目，按桌面 `mapAlbumSong` 语义映射曲目——标题取 `base.audio_name`/扁平 `songname`，
   歌手取 `base.author_name`/`AuthorName`/`author_name`，hash 取 `audio_info.hash`/扁平静态
   hash，时长取毫秒 `audio_info.duration`/`timelength`，专辑/封面/albumId/albumAudioId 按
   桌面优先级取值。缺 hash 或标题跳过；封面 `{size}` 替换为 400。`hasMore` 沿用桌面
   `AlbumDetail` 的“本页达到 pageSize”判断，不猜总数。
2. `KugouClient.albumSongs(device, albumId, page, pageSize, session)` 复用 Android 签名 POST；
   20018 按登录失效处理，`status` 存在且非 1 抛错。
3. `AuthUiState.albumDetail` + `AuthManager.openAlbum/loadMoreAlbumSongs/closeAlbum`：第一页
   与后续页独立 loading；切换专辑/关闭/登录成功/登出/失效时取消旧任务并清空；加载更多按
   id 去重追加；失败保留已加载歌曲并给出重试；`closeAlbum` 返回已购专辑网格。
4. `PurchasedScreen` 的专辑卡改为可点击打开详情：`PurchasedAlbumDetail` 显示返回栏、专辑
   封面/名称/歌手/歌曲数、播放全部、歌曲列表（当前曲目高亮、单曲操作菜单、点击从该曲目
   播放）、加载/空/错误重试/加载更多/没有更多。复用了已购页面的封面与行组件。
5. 测试：`AlbumSongsProtocolTest` 2 例覆盖嵌套字段、扁平字段、跳过缺 hash、封面/hash 优先级、
   多位置列表提取、pageSize 判定 hasMore 与未知响应；完整单测 105 例通过。

### 未选择的方案与原因

- **继续让专辑卡不可点击**：已购专辑无法播放，功能不完整；现在有真实详情接口。
- **用已购歌曲列表按专辑名过滤代替专辑歌曲接口**：已购单曲可能不含专辑内未购买曲目，
  且桌面打开专辑显示的是专辑歌曲；不采用。
- **以 total 字段推断 hasMore**：桌面就是按本页是否满页判断；保持同口径，最后一页可能多做
  一次空请求，但不漏歌。

### 后果与限制

- 专辑详情是独立于 `MusicTab` 的状态，随已购音乐页面浮层关闭；未实现桌面专辑详情的收藏
  （加入“我的专辑”/播放列表）与艺人/发行信息完整展示。
- 未在 WSA 目视/交互验证，也未用真实已购账号发起 `/v1/album_audio/lite`；真实字段形态、
  专辑可播放性/权益限制（付费、下架、地区）需真实账号验证。
- 当前不发布版本；v0.7.0 发布物保持不变。

## ADR-014：探索发现五个页签的真实上游接入（2026-12-31，实施中）

### 背景

桌面 `Explore.vue` 有歌单、排行榜、新碟上架、新歌速递、歌手五个页签，并且在桌面侧边栏中
属于“发现音乐”分区。移动端此前只有“为您推荐/搜索/我的乐库/我的”，没有探索发现页面，
也没有对应上游接入。

### 决定

1. `ExploreProtocol` 集中实现解析，对照桌面 `extractList` 与 `mapTopSong`/`mapRankMeta`/
   `mapRankSong`/`mapAlbumMeta`/`mapArtistMeta`/`sheet_tags` 的字段：曲目兼容嵌套
   `base/audio_info/album_info/trans_param/relate_goods` 与扁平行，hash 优先
   `audio_info.hash`/`record.hash`（含 hash_128），`time_length` 非 0 按秒、否则 duration
   按毫秒；榜单列表取 rankid/rankname/imgurl/updatefrequency；专辑按 chn/eur/jpn/kor（数值
   1–4 别名）提取并映射；歌手按 data.info 分组（title/singer）映射；歌单分类从
   data.info 的 tag 分组读取 son；缺关键 ID（含 0）/名字/hash 的条目跳过。
2. `KugouClient` 新增 Android 签名调用：新歌 `/musicadservice/container/v1/newsong_publish`
   （rank_id 21608、userid、page、pagesize、tags=[]），排行榜 `/ocean/v6/rank/list`，
   榜单歌曲 `/openapi/kmr/v2/rank/audio`（`kg-tid: 369`），新碟
   `/musicadservice/v1/mobile_newalbum_sp`（apiver 20、token、page、pagesize、withpriv 1），
   歌手 `/ocean/v6/singer/list`（hotsize/musician/sextype/showtype/type），歌单分类
   `/opern/v1/home/get_tags`。统一处理 20018 与 status 非 1。
3. 新增应用级 `ExploreManager`（YanApplication 持有）：五个页签数据独立 job/代次与状态
   （新歌、榜单列表、当前榜单歌曲及分页、新碟分类、歌手分组、歌单标签、推荐歌单），失败
   保留已有条目并给重试。公开数据可匿名请求；登录时带会话，20018 时交给 AuthManager 失效。
   新歌/榜单/专辑/歌手/歌单分类在需要时通过 `auth.ensureDeviceRegistered()` 复用已注册设备。
4. 底部/宽屏导航新增“探索发现”（Explore 图标），`ExploreScreen` 提供五个页签：
   - 歌单：公开推荐歌单网格，点击打开真实歌单详情（复用首页 PlaylistDetailScreen）。
   - 排行榜：榜单名称横向选择、刷新、播放全部、歌曲列表（当前高亮、单曲操作菜单）、
     加载更多（每页 100，去重追加）。
   - 新碟上架：全部/华语/欧美/日本/韩国分类切换与封面网格（只读，不发假点击）。
   - 新歌速递：真实新歌列表、播放全部、单曲菜单。
   - 歌手：热门/字母分组与头像卡片（只读，不发假点击）。
   各页签都有加载/错误重试/空态；封面/歌曲继续走既有播放与队列。
5. 测试：`ExploreProtocolTest` 3 例覆盖嵌套/扁平行、hash/时长/封面、榜单/专辑分组/歌手
   分组/标签、缺失字段跳过；完整单测 108 例通过。

### 未选择的方案与原因

- **用假列表/静态示例填充探索页**：违背真实来源要求；全部数据来自当前上游，空时显示空态。
- **在 ExploreManager 里直接复制解码 token/设备**：复用 AuthManager 的设备注册与会话快照，
  20018 走统一失效；避免第二套凭据状态。
- **新碟与歌手卡做成可点击但无详情**：会形成死按钮；目前只读展示并在界面外记录缺口，
  待专辑/歌手详情页完成后再接点击。
- **歌单分类选择器**：桌面 `/top/playlist` 的 category 过滤需要另一条 special_recommend
  请求；本轮先显示公开推荐歌单，分类标签解析已准备但未接选择器。

### 后果与限制

- 歌单页签暂未实现分类筛选（只展示公开推荐歌单）；新碟/歌手无详情与播放/关注动作；歌手
  性别/类型/音乐人筛选与榜单定位当前播放等桌面功能未做；新歌/榜单/专辑字段只经过合成
  夹具单测，尚未用真实上游验证响应形态；所有页面未在 WSA 目视/交互验证。
- 歌曲解析器与已购专辑解析器分别维护（上游字段优先级不同），后续若发现真实字段差异需
  在验证记录中修正，不静默吞掉。
- 本轮不发布版本；v0.7.0 发布物保持不变。

## ADR-015：下个发布版本改用 YanMusic 官方应用图标（2026-12-31，规划；已由 ADR-017 实施）

### 背景

用户 2026-12-31 指示“在下个版本，把 YanMusic 的图标移入”。当前最新公开发布的版本是
v0.7.0，正在开发且尚未发布的是 v0.8.0，因此本要求纳入 **v0.8.0**。Android 当前启动图标
仍是通用 MusicNote 矢量：`mipmap-anydpi-v26/ic_launcher.xml` 与 `ic_launcher_round.xml`
都使用 `@drawable/ic_launcher_foreground`（108dp 矢量）配 `@color/ic_launcher_background`
（#0071E3），没有各密度位图 mipmap。

桌面 YanMusic 2.0.1（fe8c1fb076fdf635d1d094f03802b222a61b84e9）的官方图标资源：
`build/icons/icon.png`（1024 源图，59,107 字节）、`build/icons/references/icon.svg`
（1,102 字节）、`build/icons/references/icon_macos.svg`、`build/icons/icon.ico`、
`build/icons/icon.icns`、`public/favicon.svg`（1,102 字节，与 icon.svg 同源）。
SVG 内容为白底圆角方块、浅蓝装饰波纹、深色“Yan”与蓝色“MUSIC（#4A9EFF）”文字及底部
装饰横线。

### 决定

1. v0.8.0 的 Android 启动图标（方/圆/自适应）统一改用 YanMusic 桌面端官方图标；不再使用
   当前 MusicNote 作为应用标志。源文件以 `build/icons/icon.png` 与 `references/icon.svg`
   为准，`icon.ico`/`icon.icns` 仅作对照。只允许按 Android 密度/自适应图标安全区进行切图、
   缩放和必要的底图拆分，不自行重画、改字、换色或另行创作一套标志；若源图在圆形遮罩下
   被裁切，需保留完整文字/品牌主体并记录安全区缩放比例与对照截图。
2. 资源落地范围：各密度 `mipmap-*dpi` 的 `ic_launcher`/`ic_launcher_round`（或按现有最小
   结构选择 PNG + adaptive XML）、`mipmap-anydpi-v26` 自适应图标背景/前景、Android 13 的
   `<monochrome>` 单色主题图标（从同一源派生并在深色主题下核对）、启动画面与 `BrandMark`
   应用内品牌标记、通知小图标（按系统单色规范派生并核对可读性）。应用内品牌标记（当前为
   渐变 + MusicNote 的 Compose `BrandMark`）也需与官方图标一致，不能图标是官方而应用内仍
   是另一套标志。
3. 规划与验收：v0.8.0 范围与退出门以 §4.1 第 5 条和“应用图标与品牌”条目为准；在 WSA
   启动器、最近任务与通知中核对图标，并留档源文件版本、切图路径、各遮罩/主题图标截图。
4. 本轮只写入规划与 ADR，不替换资源；私人 FM 的实现工作另行继续，不因图标规划而宣称已完成。

### 未选择的方案与原因

- **立即在 v0.8.0 开发中直接替换**：用户要求在“下个版本”移入并写入规划，本轮只做规划与
  设计依据，实际替换在 v0.8.0 的功能/外观收口时完成；且当前 WSA 窗口不可用，无法完成
  启动器遮罩验收。
- **只替换桌面端或只替换应用内标志**：会造成图标体系不一致；官方图标必须覆盖启动器、
  主题图标和应用内品牌标记。
- **按 SVG 文字样式自行矢量重画**：容易偏离官方字形/配色；以官方 `icon.png`/`icon.svg`
  为唯一来源，Android 资源从这些文件派生并留档。
- **从互联网下载第三方“YanMusic 图标”**：来源不可信且可能版权不明；只使用本机桌面仓库
  中的官方资源，并记录其提交版本。

### 后果与限制

- v0.8.0 当前启动图标仍是旧 MusicNote 矢量，应用内 `BrandMark` 也未切换；该要求在退出门
  通过前必须完成，不能用说明文字冒充已验证。
- 自适应图标前景/背景拆分、圆形遮罩裁切和 monochrome 主题图标可能需要对官方源图做缩放
  派生，具体切图尚未生成；不得为此改动官方源文件本身。
- 本轮未在 WSA 目视验证（窗口仍被外部占用），切图完成后需补充启动器截图。

## ADR-016：私人 FM 的登录推荐、动态队列续接与不喜欢反馈（2026-12-31，实施中）

### 背景

桌面 `PersonalFm.vue` 属于“发现音乐”的“我的乐库”分区：未登录显示“登录后查看私人 FM”，
登录后由 `usePlaylistStore` 通过 `/personal/fm`（上游 `/v2/personal_recommend`）取真实推荐，
支持红心/小众/速览模式与口味/风格/探索歌池；页面有播放/暂停、不喜欢（发送 `action=garbage`
反馈并跳过）以及当前推荐唱片。桌面播放队列是动态的，队列末尾继续取下一批推荐；此前移动端
没有私人 FM 与对应队列能力。

### 决定

1. `KugouClient.personalFm` 复用 Android 签名 POST 调用 `/v2/personal_recommend`（
   `x-router: persnfm.service.kugou.com`），请求体对齐桌面 `personal_fm.js`：appid、
   clienttime（毫秒）、mid、action、recommend_source_locked、song_pool_id、callerid、m_type、
   platform=ios、area_code、remain_songcnt、clientver、is_overplay、mode、fakem、
   `key = KugouProtocol.signParamsKey(dateTime)`，以及会话的 userid/kguid/token/vip_type；
   可选 hash/songid/playtime。20018 按登录失效处理，status 非 1 抛错。使用当前 Android
   appid/clientver，桌面服务端的 appid 1005 只是上游对照，不复制其服务端配置。
2. `PersonalFmProtocol.parse` 复用 `ExploreProtocol` 的 mapTopSong 同字段解析
   （data.song_list/info/list 等）；`PersonalFmQueue.fresh` 过滤已在队列中的曲目并在本批内
   去重。
3. `PlaybackManager` 增加仅在 FM 会话生效的动态队列：`startFm(tracks, loader)` 先以推荐
   列表开始播放并记录 loader；`advance` 在 FM 的“下一首/自动结束”到达末尾时调用
   `fetchMoreFm`，把新曲目去重追加后继续；失败/空结果给消息并在自动结束时停在当前曲目
   （不无限重试）。FM 跳过 SINGLE_LOOP/SHUFFLE 的普通分支，强制顺序推进；`advanceAfterFailure`
   也优先取下一首或续批。普通 `playQueue`、停止、清空、切账号会结束 FM 会话并清空 loader；
   FM 会话不跨进程重启（重启后队列按普通队列恢复，不会自动续批）。
4. `PersonalFmController` 管理模式/歌池/预览/加载/错误/代次：切换模式或歌池重新取预览，
   若正在播放则用新推荐重新开始；`playOrPause` 与 `playFrom(track)` 进入/切换 FM 会话；
   `dislike` 在播放中发送 `action=garbage`（hash/playtime/当前模式与歌池）后跳到下一首，
   未播放时从预览移除；`fetchBatch` 带 anchor 的 hash/albumAudioId 请求下一批并对 20018 走
   AuthManager 失效。
5. 导航与 UI：`我的乐库`枢纽在我最喜爱之后加入“私人 FM”（仅实现后才显示）。`PersonalFmScreen`
   提供登录门槛；登录后显示模式/歌池选项、当前推荐圆形封面与标题/歌手、播放/暂停与心碎
   （不喜欢）按钮、加载/错误重试/空态，以及“接下来/推荐预览”列表（播放中列出队列后续曲目，
   未播放时点击某首从它开始）。竖屏将桌面的多唱片展示简化为单张当前推荐与列表。
6. 测试：`PersonalFmProtocolTest` 3 例覆盖 song_list/info 解析、缺 hash 跳过、批次去重与
   模式/歌池文案；完整单测 111 例通过。

### 未选择的方案与原因

- **把 FM 做成固定队列并在末尾循环**：与桌面动态推荐语义不符；使用会话内 loader 续接。
- **全局改 advance/mode 语义**：会影响普通播放列表；仅在 fmActive 时走 FM 分支，其他路径
  保持原逻辑。
- **不喜欢只隐藏不反馈**：桌面会向上游发送 garbage 反馈影响后续推荐；当前会发送真实反馈，
  失败静默但不伪造反馈成功。
- **未登录也请求接口**：上游需要 token；先显示桌面同义登录提示。

### 后果与限制

- 只在 WSA/真实登录账号验证通过后才能计作完成；本轮未调用真实 `/personal_recommend`，
  字段形态、appid/签名组合、反馈与分页行为均未实机验证。私人 FM 页面及此前所有新 UI 仍
  未做 WSA 交互验证。
- 桌面 FM 页面的“喜欢”动作在参考版本模板中未出现（只有不喜欢与播放/暂停）；本轮同样
  未添加单独的喜欢按钮。推荐理由 `recDesc`、相似度、歌曲信息 chips 与多唱片布局未移植。
  在队列末尾“不喜欢”走 `next()` 续批，当前曲目可能仍留在历史队列中（未从索引删除），与
  桌面 removeFromQueue 的细节不完全一致。
- FM 会话只在内存中，跨进程重启后按普通队列恢复；本轮不发布版本，v0.7.0 发布物不变。

## ADR-017：YanMusic 官方图标在 Android v0.8.0 的落地（2026-12-31，已实施，待真机验证）

### 背景

ADR-015 记录了用户“在下个版本把 YanMusic 的图标移入”的要求并完成规划。本轮在 v0.8.0
开发中实际替换资源。参考桌面端固定为 YanMusic 2.0.1
（fe8c1fb076fdf635d1d094f03802b222a61b84e9）；源图 `build/icons/icon.png`
（1024×1024 RGBA、SH-256 `236f0724abd9a4584c6c68fe6b6143a9caa8c023ba7510d42daef454c4fd628c`）
与 `references/icon.svg`、`public/favicon.svg` 同源。Android minSdk=26，因此启动器始终使用
自适应图标，不需要为 API<26 生成各密度 legacy 方形/圆形 mipmap。

### 决定与实施

1. **自适应图标**：`mipmap-anydpi-v26/ic_launcher.xml` 与 `ic_launcher_round.xml` 改为：
   背景 `@color/ic_launcher_background`（改为官方白底 #FFFFFF）、前景
   `@drawable/ic_launcher_foreground`，并加入 `<monochrome android:drawable="@drawable/ic_launcher_monochrome" />`。
   删除旧的 MusicNote 矢量 `drawable/ic_launcher_foreground.xml`。
2. **前景切图**：由官方 icon.png 派生 PNG，放入 drawable-mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi，
   画布分别为 108/162/216/324/432 px（108dp）；官方源图按画布的 384/432（约 88.9%）缩放并
   居中，使官方强内容（bbox 163..859 × 339..757，文字宽约 697/1024）落在约 65.4dp 内，
   不超过 Android 66dp 安全区；装饰性波纹可被圆形遮罩裁切，文字/底线保持完整。未改字、
   未换色、未重画，透明圆角与原比例保留。
3. **单色主题图标**：从同一官方源图派生透明底、白色单色层；alpha 由源图像素亮度相对白底
   的强度（min(RGB) 从 245 到 75 映射 0→1，并乘原 alpha）得到，保留文字/底线与部分抗锯齿，
   装饰波纹仅保留极低 alpha。按同样 108dp 各密度输出 `ic_launcher_monochrome.png`。
4. **通知小图标**：从官方“Yan”中通过连通域隔离出 “Y” 字形（源图 bbox
   344..459 × 339..474），按同样亮度方式生成白色 alpha 轮廓，放在 24dp 各密度
   `drawable-*/ic_stat_music.png`（内容高约画布 80%）；删除旧白色音符矢量
   `drawable/ic_stat_music.xml`。只取 "Y" 是因为 24dp 下完整 “Yan MUSIC” 会不可读；字形
   直接取自官方源图，未重画。`PlaybackService` 的 `R.drawable.ic_stat_music` 引用保持有效。
5. **应用内 BrandMark**：`MusicApp` 的 `BrandMark(size)` 从渐变+MusicNote 改为
   `painterResource(R.drawable.ic_brand_mark)` 的官方图标位图（drawable-nodpi/ic_brand_mark.png，
   256×256，由官方 icon.png 等比缩放），保留圆角与白底；启动器/应用内为同一标志。
6. **验证**：`:app:testDebugUnitTest` 完整 111 例通过，`:app:assembleDebug` 成功；
   使用 build-tools aapt2 检查 debug APK 资源表：`drawable/ic_launcher_foreground`、
   `drawable/ic_launcher_monochrome`、`drawable/ic_stat_music` 各有 mdpi–xxxhdpi 五档 PNG，
   `mipmap/ic_launcher`、`mipmap/ic_launcher_round` 指向 anydpi-v26 XML，
   `drawable/ic_brand_mark` 为 nodpi PNG。`artifacts/icon-preview.png` 记录前景、深色下
   单色、应用内品牌与通知 Y 的等比例预览。

### 未选择的方案与原因

- **自行矢量重画/改字重排**：会偏离官方图标；全部资源由官方 PNG 派生，字号/配色保持。
- **用满幅源图直接做前景**：圆形/圆角遮罩会裁掉 “MUSIC” 两端；改为 88.9% 安全区缩放，
  牺牲部分装饰波纹（非主体）换取文字完整。
- **把完整官方图标缩到 24dp 通知图标**：文字在通知栏不可读；改从同源隔离 “Y” 字形。
- **为 API<26 添加 legacy mipmap PNG**：minSdk=26，无实际使用路径；不增加冗余资源。
- **只换启动图标、保留 MusicNote 应用内标记**：会形成两套品牌标志；同步替换 BrandMark。

### 后果与限制

- WSA 仍被外部占用，尚未在启动器/最近任务/通知中实际目视验证圆形、方形、圆角遮罩以及
  Android 13 主题图标的显示；`artifacts/icon-preview.png` 只是源资源预览，不是设备截图。
- 启动画面没有单独的品牌页，Android 12+ 系统启动画面会使用启动图标；未另建 SplashScreen。
- 本轮未提升 versionCode/versionName，不发布 v0.8.0；v0.7.0 发布物保持不变。

## ADR-018：探索发现“新碟上架”接入专辑详情与播放（2026-12-31，实施中）

### 背景

ADR-014 的探索发现页把新碟上架做成只读封面网格（因为专辑详情尚未移植）。ADR-013 之后已有
`AlbumSongsProtocol`、`KugouClient.albumSongs` 与 `AuthManager.albumDetail` 的专辑歌曲
加载/分页/重试状态；本轮把探索发现的专辑卡接到同一详情能力，避免再维护第二套专辑歌曲链路。

### 决定

1. 将已购音乐使用的 `PurchasedAlbumDetail` 从 private 改为 internal，继续由
   `AuthUiState.albumDetail` 驱动；探索发现的 `ExploreAlbum` 打开时转换为 `PurchasedAlbum`
   （相同 id/name/artist/coverUrl）并调用 `AuthManager.openAlbum`。
2. `ExploreScreen` 接收 `authState` 与 `onOpenAlbum/onCloseAlbum/onLoadMoreAlbumSongs`；当
   `authState.albumDetail.album != null` 时优先渲染共享的专辑详情（返回、封面/歌手/歌曲数、
   播放全部、歌曲列表、单曲菜单、从该曲目播放、加载/空/错误重试/加载更多）。
3. 新碟封面卡改为可点击；探索发现的系统返回键在 `MusicApp` 中先关闭打开的专辑详情
   （`auth.closeAlbum()`），再回退到歌单详情/页签/我的乐库等既有层级。
4. 不新增上游协议；沿用 Android 签名 `/v1/album_audio/lite` 与既有解析测试。完整单测仍为
   111 例（无新增协议），Debug 构建成功。

### 未选择的方案与原因

- **为探索发现单独再写一份专辑详情状态**：重复代码与两套分页/失效语义；共享
  AuthManager.albumDetail 即可，已购页与探索页不会同时打开。
- **打开专辑时要求登录**：新碟曲目属于公开浏览；`albumSongs` 支持匿名设备请求，登录时带
  会话以获取账号权益；未登录不伪造不可见曲目。
- **歌手/发行信息完整页面**：需要额外详情接口与 UI，留给后续；本次只补新碟详情。

### 后果与限制

- 新碟专辑详情未在 WSA 目视/交互验证，也未用真实上游验证专辑 ID 对应的歌曲响应；专辑
  收藏/加入播放列表、完整发行信息仍未实现。
- 探索发现的歌手卡仍是只读（歌手详情/歌曲/关注未移植）；歌单分类筛选尚未实现。
- 不改版本号、不发布 v0.8.0；v0.7.0 发布物保持不变。

## ADR-019：“我最喜爱”账号分类（歌手/用户/专辑/视频）真实接入（2026-12-31，实施中）

### 背景

桌面 `Favorites.vue` 有五个页签：歌曲、歌手、用户、专辑、视频。移动端此前只有本机收藏
歌曲；歌手与用户来自 `/user/follow`，专辑来自桌面用户歌单中 `source === 2` 的条目，
视频来自 `/user/video/collect`（分页）。这些都是登录账号数据，需要与本地歌曲明确区分。

### 决定

1. **关注**：`KugouClient.userFollowed` 以 Android 签名 POST `/v4/follow_list`（网关，
   `x-router: relationuser.kugou.com`，`plat=1`），body 含 merge/need_iden_type/ext_params/
   userid/type/id_type 与 `p = rsaRawHex({clienttime,token}).uppercase()`（对应桌面
   `cryptoRSAEncrypt` 的原始 RSA + 零填充）。`FavoritesProtocol.parseFollow` 对照桌面：
   `singerid` 非空且 `iden_type == 1` 归歌手，否则归用户（id 取 singerid 或 userid），
   映射 nickname/pic/source_desc；缺 id/名称跳过。
2. **专辑**：`KugouClient.userFavoritePlaylists` 以 Android 签名 POST `/v7/get_all_list`
   （`x-router: cloudlist.service.kugou.com`，body userid/token/total_ver 979/type 2/page/
   pagesize，query plat=1/userid/token），解析 `data.info` 仅保留 `source === 2`；id 优先
   `list_create_listid`、其次 listid/specialid/id，名称/创建人/封面按桌面字段优先级。
   `FavoritesManager.loadAlbums` 逐页取到短页为止（与桌面 fetchUserPlaylists 的取法一致），
   另设 20 页保护上限，按 id 去重。token 只用于请求头/query/body，不写日志或 UI；诊断
   不记录请求 URL，脱敏机制继续生效。
3. **视频**：`KugouClient.userCollectedVideos` 签名 POST
   `/collectservice/v2/collect_list_mixvideo`（plat=1），映射 data.info 的 video_id/
   video_name/hdpic/mkv_sd_hash|mv_hash/provider（空时取 relate_songs[0].author_name）/
   album_audio_id；`hasMore` 按本页达到 pageSize 判定，加载更多按 id 去重。
4. **状态**：新增应用级 `FavoritesManager`（YanApplication 持有），保存关注歌手/用户、
   收藏专辑、收藏视频四类状态；每类独立加载/错误重试/分页/取消与代次；`onSession(userId)`
   在用户变化时取消任务并清空，避免显示上一个账号的数据；此切换数据仅存内存，不落盘。
   20018 时调用 `AuthManager.onAuthExpired()` 统一失效。
5. **UI**：`FavoritesScreen` 增加桌面同名的五个页签（歌曲/歌手/用户/专辑/视频），
   横向滚动 chip 显示已加载数量。歌曲仍是本机收藏（播放全部、取消收藏）；歌手/用户/视频
   卡片或列表如实展示真实账号数据，未登录显示登录提示；视频页明确标注“移动端暂不播放
   视频”，不做假播放。专辑卡可点击，复用 `PurchasedAlbumDetail` 与 `AuthManager.albumDetail`
   打开专辑歌曲并播放，返回键先关闭专辑详情。未加载的账号分类不显示 0，而只显示标签。
6. 测试：`FavoritesProtocolTest` 3 例覆盖关注分类、隐私字段跳过、source=2 过滤、专辑字段
   映射、视频关系歌曲回退、hash 小写与分页信号；完整单测 114 例通过、Debug 构建成功。

### 未选择的方案与原因

- **把本机收藏歌曲冒充账号收藏**：歌手/用户/专辑/视频都是账号数据，未登录不能展示假列表；
  未登录明确提示登录。
- **在 UI 里直接调用 client**：拆出 FavoritesManager 统一管理任务/代次/会话清理与失效。
- **歌手/用户/视频做成可点击但无详情/播放**：会形成死按钮；当前仅展示，专辑因已有详情
  能力而可点击。
- **将关注/收藏缓存到磁盘**：本轮不做离线账号缓存，避免登出后残留或跨账号泄露；每次
  登录会话内按需从上游获取。

### 后果与限制

- 以下桌面动作未实现：关注/取消关注、收藏/取消收藏专辑、视频实际播放/详情、歌手详情、
  专辑收藏与“我的专辑”写入；当前仅读取展示（除专辑可看歌曲）。
- 用户歌单取数最多 20 页；专辑仅取 source=2，其他歌单不展示。真实账号下字段形态、权限、
  分页与 RSA/签名组合尚未验证，本轮未调用真实接口；全部 UI 未在 WSA 交互验证。
- `/v7/get_all_list` 按桌面模块把 token 放在 request query；不允许请求日志或错误导出包含
  URL，诊断已脱敏。若后续上游支持其他鉴权方式应优先避免 query token。
- 本轮不发布版本，v0.7.0 发布物保持不变。

## ADR-020：听歌档案的纯聚合、独立 Room 事件仓与播放记录接入（2026-12-31，数据层完成，界面待做）

### 背景

桌面 `MusicJournal.vue` + `shared/musicJournal.ts` 提供本地听歌档案：逐次播放事件（上限
2000）、旧历史合成的一次性近似基线（每曲一条，时间取最后播放、次数按历史累计，显式标记
synthetic）、总播放/曲目/活跃天数/情绪标注率、最近 N 天时间轴、epoch 对齐的最近 N 个 7 天
块、6 个时段桶、年度回顾、手动情绪标注、复制摘要与清空。移动端此前没有该功能。

### 决定（本轮只做数据层与播放接入，界面下一轮）

1. **纯逻辑**：新增 `JournalStats.kt`（`JournalPlayEvent`/`JournalCalculator`），逐项移植
   桌面口径：normalize 去重按 id、时间倒序、上限 2000、显示标题/歌手缺省值；
   synthetic 事件按 `baselinePlayCount` 计权、真实事件每次 1；近 N 天时间轴含空日并标记
   hasSynthetic；周汇总为 epoch 对齐的 7 天块（`floor(dayIndex/7)`）；时段 6 桶（深夜
   0–5、清晨 5–8、上午 8–12、下午 12–17、傍晚 17–20、夜晚 20–24）；年度回顾按次数降序、
   名称码位序升序、年度按本地偏移过滤、busiestDay 次数优先日期更早；情绪只接受手动标注
   （去控制字符、trim、截断 24 字），不做自动推断；`buildShareText` 在无事件时明确
   “暂无记录”，有基线时声明近似口径。
2. **独立 Room**：新增 `JournalDatabase`（文件 `yan_music_journal.db`，版本 1，导出
   `app/schemas/com.yanmusic.engine.app.JournalDatabase/1.json`），包含 `journal_events`
   （id 主键、songKey/标题/歌手/专辑/时长/playedAtMs/来源/synthetic/baselinePlayCount/mood，
   playedAtMs 索引）与 `journal_meta`（id=1，baselineSynthesized）。与 `StateDatabase`
   v2 分开，避免将新的档案表绑进 v0.1–v0.8 升级链，也避免再改主库 schema。
3. **JournalStore**：启动同步读入内存（与 LibraryStore 的启动策略一致），写入用独立 IO
   scope 落 Room；`ensureBaseline(history)` 只合成为一次（旧时间 0 条目跳过；基线事件 id
   `baseline:<songKey>:<playedAt>`），清空事件时保留 `baselineSynthesized=true`，因此清空
   后旧历史不会重新填回；`recordPlay` 同 id 幂等、裁剪到 2000；`setMood` 单条更新；数据库
   无法打开/写入失败时不影响播放层，仅可能丢失持久化。
4. **播放接入**：`PlaybackManager` 在初始化时用 `StoredState.history` 调
   `ensureBaseline`；`markPlayed` 的真实播放时间同时用于 play_history 与 `recordPlay`，
   因此一次真实播放对应一条档案事件；公开 `journalEvents: StateFlow`、
   `setJournalMood/clearJournal` 供下一轮档案界面使用。历史/收藏/队列逻辑不变。
5. **测试**：`JournalCalculatorTest` 6 例覆盖合成基线计权、摘要与情绪、本地偏移时间轴/
   时段、7 天块周汇总、年度回顾排序与忙碌日、摘要文案/空数据、归一化/幂等/情绪清洗与
   裁剪；`JournalStoreTest`（Robolectric）覆盖基线→真实事件→情绪更新→重新打开持久化→
   清空后基线不回流（独立 Room 文件）。完整单测 121 例通过、Debug 构建成功。

### 未选择的方案与原因

- **把档案表加进 StateDatabase v3**：会扩大既有升级链风险；独立 DB 更安全，档案不参与
  收藏/队列恢复，也不需要与主库事务一致。
- **把历史总次数摊成多条不同时间的合成事件**：会伪造时间点；采用每曲一条 synthetic +
  baselinePlayCount 的桌面口径。
- **自动推断情绪**：项目没有音频情绪分析能力，桌面也只有手动标注；只接受用户标注。
- **用当前时间回填旧历史的 lastPlayed**：旧 Entry 有真实 playedAtMs/playCount，按原值
  合成；“时间为 0”的旧记录不建基线。

### 后果与限制

- **听歌档案界面尚未实现**：本轮没有 JournalScreen、导航入口、时间轴/周表/时段/年度回顾/
  情绪分布渲染、复制摘要/清空按钮、最近事件情绪标注 UI；下一步完成。
- 基线只在升级后首次启动（PlaybackManager 构造）合成一次；真实事件从本轮之后开始逐次
  记录。旧版本历史中 playedAtMs=0 的记录不会进入档案基线。
- 档案事件不跨设备同步、不上传（按需求是本机数据）；数据库损坏/打开失败时本轮只保证
  不崩溃，未实现类似主库的抢救/提示。
- 未在 WSA 真机验证；本轮不发布版本，v0.7.0 发布物保持不变。

## ADR-021：听歌档案界面与“我的乐库”入口（2026-12-31，实施中）

### 背景

ADR-020 完成了听歌档案的纯聚合、独立 Room 事件仓（真实事件+旧历史合成基线）以及播放层
接入，但应用内还没有档案页或入口。桌面 `MusicJournal.vue` 提供窗口选择、复制摘要/清空、
统计卡片、时间轴、周汇总、时段分布、情绪分布、年度回顾和可标注情绪的最近事件。

### 决定

1. 新增 `JournalScreen(manager, horizontalPadding, onBack)`：收集
   `PlaybackManager.journalEvents`（StateFlow），用 `JournalCalculator.buildView` 计算
   视图模型；本地时区偏移取 `TimeZone.getDefault().getOffset(now)/60000`、年度取当前本地
   年、周窗口固定 6 周（与桌面一致），日窗口可选 7/14/30/90（默认 14）。
2. 界面按桌面顺序实现：4 张统计卡片（总播放/曲目/活跃天数/情绪标注率）、synthetic 基线
   声明、最近 N 天时间轴（柱高按播放次数；含基线日期使用第二色；90 天横向滚动）、
   最近 6 周表格（区间/播放/曲目）、时段分布（6 桶进度条）、情绪分布（手动情绪+未标注
   chips）、当前年度回顾（最常听歌曲/歌手/专辑前 10、最忙的一天）、最近 50 条事件列表。
3. 事件列表每条显示标题、歌手、MM-dd HH:mm 时间，synthetic 事件显式标注“近似基线
   （N 次）”；情绪按钮为桌面六个预设（专注/放松/伤感/兴奋/怀旧/深夜），点击设置、
   再次点击清除，调用 `manager.setJournalMood`。不做自动情绪推断。
4. 复制摘要使用 `JournalCalculator.buildShareText`（明确基线口径/空数据），通过 Android
   ClipboardManager 复制并提示“摘要已复制/复制失败”；清空档案按桌面行为直接调用
   `manager.clearJournal()` 并提示“档案已清空”（基线标记保留，旧历史不会回填）。
5. 在“我的乐库”枢纽播放历史之后加入“听歌档案”入口（Insights 图标）；`MusicApp` 的
   `libraryPage = "journal"` 渲染该页，标题栏/系统返回键先回枢纽。与桌面相同，本机档案
   不依赖登录；未登录也可查看/标注。
6. 本轮没有新增协议与单元测试；沿用 ADR-020 的 6+1 项档案测试，完整单测 121 例通过、
   Debug 构建成功。

### 未选择的方案与原因

- **在界面里重新做聚合**：已由纯逻辑 `JournalCalculator` 承担，界面只渲染视图模型。
- **照搬桌面“导出图片”**：Android 没有对应截图/剪贴板图片通道，本轮未实现；只做复制
  文本摘要，避免虚假按钮。
- **加确认弹窗再清空**：桌面 `MusicJournal.vue` 的清空按钮是直接执行并给提示；保持同
  语义（历史页的清空确认是另一页面语义）。清空不可撤销的风险在 ADR 记录。
- **把年度回顾固定为 2026**：使用设备本地当前年份；跨年时年度窗口随当前年份变化。

### 后果与限制

- 尚未在 WSA 目视/交互验证；未用真实播放事件走过完整“播放→事件→时间轴/年度回顾→
  情绪标注→重启保留→复制/清空”的手工流程（只有 Robolectric 数据层测试）。
- “导出图片”未实现；复制摘要只写剪贴板，不弹系统分享面板。档案 DB 损坏时无用户提示/
  抢救（ADR-020 的已知限制未变）。
- 与桌面不同：当前 Android 年度回顾只显示当前年度，没有跨年选择器；周固定 6 周；表情
  标注只有预设按钮，无自定义情绪输入（桌面同样以预设按钮为主，但 shared 层支持任意
  清洗后的 24 字内文本，移动端未暴露自定义输入）。
- 本轮不发布版本，v0.7.0 发布物保持不变。

## ADR-022：主题色来源（封面/预设/自定义）与全局主题色开关（2026-12-31，实施中）

### 背景

桌面 `ThemeStore` 支持 `accentMode: 'cover' | 'preset' | 'custom'`、10 个预设主题色
（默认蓝/赤焰红/玫瑰粉/暮色紫/靛青/天蓝/薄荷/森绿/琥珀/落日橙）、自定义颜色与
`globalAccent`（true 影响整个 App，false 只影响播放相关区域），默认 cover + 全局 true。
Android 之前只有“从封面取色”、Me 页“主题色”行不可点击，没有任何设置/持久化，也与桌面
不一致。ADR-008 的三态主题之外，这是外观对齐的下一个缺口。

### 决定

1. `AppearanceSettings.kt`：`AccentMode(COVER/PRESET/CUSTOM)`、`AccentPreset` 与
   `AccentSettings`。预设 id/名称/色值与桌面 `utils/color.ts` 的 ACCENT_PRESETS 一致
   （默认 `#0071E3`）；`normalizeHex` 接受 `#RGB` 与 `#RRGGBB`（# 可省略）并输出大写
   `#RRGGBB`；`resolveAccent(mode,presetId,customColor,coverColor)` 计算实际颜色，非法
   自定义值回退默认蓝；`modeDescription` 生成“来源 · 全局/仅播放区”的可见摘要。
2. `SettingsStore` 新增 `accent_mode`（cover/preset/custom）、`accent_preset`、
   `accent_custom_color`、`global_accent`；缺键默认 cover/default/#0071E3/全局 true（不改
   老用户先前行为）。读取时校验预设 id 与颜色格式，非法值回退默认；`saveAccent` 持久化
   并写入 schema 版本。`StoredSettings`/`StoredState`/`StateBackend.saveAccent`（默认空
   实现保护测试假实现）/`LibraryStore.saveAccent`/`StateRepository.saveAccent` 与
   `loadRoom` 贯通这些字段；旧数据迁移/回退路径得到默认值。
3. `PlaybackManager` 暴露 `accentMode/accentPresetId/accentCustomColor/globalAccent`
   四个 StateFlow；`setAccentMode`、`selectAccentPreset`（自动切到 PRESET）、
   `setAccentCustomColor`（校验失败返回 false 且不修改）、`setGlobalAccent` 立即持久化。
4. `MusicApp` 解析当前主题色：跟随封面时使用既有 `extractAccentFromCover` 结果，无封面或
   提取失败用默认蓝；预设/自定义用 `AccentSettings`。**globalAccent=true** 时顶层
   `YanMusicTheme` 使用所选颜色；**false** 时顶层使用默认蓝，播放页 `PlayerScreen` 与
   迷你播放器各自再套一层使用所选颜色的 `YanMusicTheme`（`RegularShell` 增加参数）。
   因此关闭全局主题色是真实可见的行为差异，不是假开关。
5. Me 页“主题色”行改为可点击：显示 `modeDescription`（如“预设 · 默认蓝 · 全局”）与色块，
   打开 `AccentSettingsDialog`；弹窗内可切换跟随封面/预设/自定义、从预设网格选择颜色
   （选中态与勾选）、输入自定义十六进制并校验应用、切换“全局主题色”并显示桌面同义的
   作用域说明。关闭后返回 Me 页。
6. 测试：`AccentSettingsTest` 2 例（10 个预设名称与默认色、hex 归一化与非法值、三种
   来源解析与作用域文案）；`SettingsAccentTest`（Robolectric）1 例（默认 cover/default/
   #0071E3/全局 true，保存/重读，非法预设与颜色回退）。完整单测 124 例通过、Debug 构建成功。

### 未选择的方案与原因

- **继续固定跟随封面且不做设置**：Me 页主题色行是说明不是设置，不符合用户“外观设置与桌面
  同源”的要求；已替换为真实对话框与持久化。
- **globalAccent=false 时完全不做事**：会变成假开关；实际让播放页/迷你播放器保留所选
  颜色、其他主界面用默认蓝，与“仅影响播放相关区域”语义一致（范围见限制）。
- **把自定义颜色做成只能选预设**：桌面支持任意自选色；移动端以带校验的 #RGB/#RRGGBB
  文本输入实现，颜色选择器 UI 未移植。
- **在 SettingsStore 中不校验非法值**：会让自定义颜色/预设 id 持久化出不确定颜色；
  读取与写入都做校验与回退。

### 后果与限制

- 全局主题色的“仅播放区”在 Android 目前只作用于**播放页**和**迷你播放器**；通知、
  状态栏、歌词/队列等其余播放相关组件没有独立主题层（它们主要出现在播放页内，已随
  嵌套主题生效；播放页之外的其他页面统一使用默认蓝）。与桌面的完整作用域可能有差异。
- 自定义颜色使用文本输入而非桌面颜色选择器；没有做桌面 600ms 主题色过渡动画；主题色
  仍由 `YanTheme` 派生 secondary 等色，未做额外视觉 token 对照。
- 仍未实现全局字体/歌词字体、歌词颜色/模糊/律动/字号字重、动效 token、减少动画等外观项；
  这一轮也不改变图标、版本号或发布状态。
- 未在 WSA 目视/交互验证；只经过 124 项单测与 Debug 构建。v0.7.0 发布物保持不变。

## ADR-023：探索发现歌单分类（`/playlist/tags` + `/top/playlist` 上游）（2026-12-31，实施中）

### 背景

ADR-014 的探索发现歌单页签只显示通过 `m.kugou.com/plist/index` 取到的公开推荐歌单，没有
桌面 `Explore.vue` 的分类选择器（`sheet_tags` + `/top/playlist`）。桌面服务端
`top_playlist.js` 实际以 Android 签名 POST `/v2/special_recommend`（`x-router:
specialrec.service.kugou.com`），body 含 appid/mid/clientver/platform/clienttime/userid/
key=`signParamsKey(clienttime)`、嵌套 `special_recommend`（withtag/withsong/sort/ugc/
is_selected/withrecommend/area_code/categoryid）、req_multi 等字段，响应由 extractList +
mapPlaylistMeta 映射。

### 决定

1. `KugouClient.exploreCategoryPlaylists(device, session, categoryId, page=1, pageSize=30)`：
   使用 `postAndroidJson` 调用 `/v2/special_recommend`，header `x-router`，body 对齐桌面
   `top_playlist.js`（appid/clientver 用 Android 概念版常量 3116/11440，clienttime 秒字符串，
   key 用 `KugouProtocol.signParamsKey`，userid 取会话或 0，categoryid 为数字/0）；无需登录，
   有会话则携带以获取账号视角；20018/status 非 1 走统一失败。
2. `ExploreProtocol.parsePlaylists(root)`：从 extractList 候选中提取（常见
   `data.special_list`），映射 PublicPlaylist——specialId 优先 `global_collection_id`、
   `list_create_gid`，再回退 specialid/listid/id（桌面取轨时优先 listCreateGid；这是当前
   Android 歌单歌曲接口的兼容选择）；名称/封面（{size}→400）/创建者/简介/songCount/
   playCount 按桌面字段优先级；缺 id（含 0）或名称跳过；id 去重由调用方/manager 处理。
3. `ExploreManager` 增加 `playlistCategoryId`（默认 "0"）；`loadPlaylists` 改为通过设备注册
   与会话调用 `exploreCategoryPlaylists`；新增 `selectPlaylistCategory(id)`：切换时清空歌单
   列表并以 force 重新加载，代次/分类不匹配的旧结果丢弃；`loadPlaylistTags` 保持独立任务
   （ADR-014 已实现 `/opern/v1/home/get_tags`），失败显示重试。探索页进入歌单页签时同时
   加载初始歌单与分类标签。
4. `ExplorePlaylistsTab` 在顶部加入横向滚动分类 chips：`推荐`（id "0"）+ 上游标签名称；
   点击调用 selectPlaylistCategory；标签加载失败显示 YanInlineMessage 重试；歌单网格保持
   原有可打开真实歌单详情的逻辑，头部文案改为“当前分类共 N 个歌单”。
5. 测试：`ExploreProtocolTest` 增加 1 例（global_collection_id 优先、specialid 回退、
   封面/创建者/数量/播放量映射、缺名称跳过、空响应），共 4 例；完整单测 125 例通过、
   Debug 构建成功。

### 未选择的方案与原因

- **继续使用 m.kugou.com 公开歌单列表并伪造分类筛选**：分类并不能真实筛选上游；改为
  请求桌面同源的分类接口。
- **在 UI 中临时筛选已加载歌单**：只能按文本过滤，无法拿到新的分类歌单；不采用。
- **按桌面分组选择器做多层弹窗**：移动端先以横向 chips 承载真实标签；分组信息保留在
  模型中，完整分组选择器/搜索未移植。
- **直接使用 specialid 作为取轨 ID**：桌面取轨优先 listCreateGid；本实现优先
  global_collection_id 以贴近桌面轨道查询，但真实兼容性需实测确认。

### 后果与限制

- 真实上游下 `/v2/special_recommend` 的响应字段、分类 id、`global_collection_id` 与现有
  `mobilecdn special/song` 歌单歌曲接口的兼容性尚未验证；若不兼容，打开详情可能得不到
  歌曲，需要改用桌面 `/playlist/track/all` 等取轨接口。本轮未调用真实接口。
- 歌单列表只加载第 1 页 30 条（桌面 Explore 同样只请求第 1 页）；分类标签全部平铺为
  chips，未做桌面分组/搜索选择器；无加载更多。
- 本轮未在 WSA 交互验证；不改变版本号，v0.7.0 发布物保持不变。

## ADR-024：歌手详情、歌曲分页与真实关注/取消关注（2026-12-31，实施中）

### 背景

探索发现“歌手”页签与“我最喜爱→歌手/用户”此前只读展示，UI 上无法进入歌手详情或关注。
桌面 `ArtistDetail.vue` 使用 `/artist/detail`（`/kmr/v3/author`）、`/artist/audios`
（`/kmr/v1/audio_group/author`，sort 1 最热/2 最新，area_code all）、
`/artist/follow`、`/artist/unfollow`；关注成功后更新账号关注列表并给成功提示，失败不更新。
移动端目标先完成核心：资料/简介、最新/最热歌曲、分页播放、关注/取消关注；专辑/MV 页签
后续再做。

### 决定

1. `ArtistProtocol.parseDetail` 按桌面 `mapArtistDetailMeta`/`extractFirstObject` 找详情对象：
   id（AuthorId/author_id/singerid/singer_id/id）、名称、头像（sizable_avatar/Avatar/…）、
   简介（long_intro 数组逐段 content 用 `\n\n` 连接，否则 long_intro/intro/profile）、
   AudioCount/AlbumCount/VideoCount/FansNum 及 is_followed/is_follow/followed/follow 的
   1/true 语义；缺 id/名称返回 null。
   `parseSongs` 复用 `ExploreProtocol.extractList` 后按 `mapArtistSong` 字段映射
   （hash、audio_name、author_name、album_name/album_id、timelength 毫秒、mixsongid/
   album_audio_id、trans_param.union_cover、hash_320/hash_flac 等）；缺 hash 或标题跳过；
   hasMore 按本页达到 pageSize。
2. `KugouClient` 新增：
   - `artistDetail`：POST 网关 `/kmr/v3/author`（body author_id，x-router openapi.kugou.com、
     kg-tid 36）。
   - `artistSongs`：POST `https://openapi.kugou.com/kmr/v1/audio_group/author`（x-router
     openapi.kugou.com、kg-tid 220），body appid/clientver/mid/clienttime/key=
     signParamsKey(clienttime)/author_id/pagesize/page/sort（hot→1，否则 2）/area_code "all"。
   - `setArtistFollow`：follow/unfollow 均以 AES-CBC-PKCS7 hex 加密
     `{singerid, token}`（临时 16 位 key，AES key/iv 取 md5(key) 的前/后 16 字符），
     `p=rsaEncrypt2({clienttime, key})` 大写 hex（概念版公钥 PKCS1 v1.5），body
     plat=0/userid/singerid/source=7/p/params，query clienttime。成功判定按桌面
     isRequestSuccessful：status==1 或 code==200 或 error_code==0；20018 走登录失效。
3. 新增应用级 `ArtistManager`：打开歌手时资料与歌曲独立加载/代次，可切换最新/最热、
   加载更多（页大小 30，按 id 去重）、失败重试；关注/取消关注在未登录时提示先登录，
   请求中互斥，只有真实成功才更新 isFollowed 与粉丝数 ±1，失败保留原状态并显示错误；
   成功后通知 FavoritesManager 失效/重新加载关注列表（若此前已加载）；会话变化时界面
   重新拉详情以刷新关注状态；关闭/切换/失效时取消任务并清空。
4. `ArtistScreen`：以 MusicApp 级全屏路由呈现（不是 tab 内部页），这样探索发现与收藏页
   都能打开同一详情；`BackHandler` 在播放页之后优先关闭歌手详情，播放时隐藏详情、返回
   播放页后恢复详情。页面含圆形头像、名称、歌曲/专辑/MV/粉丝数、登录后关注/已关注按钮、
   关注处理中/成功/失败提示、歌手介绍、最新/最热 chips、歌曲列表（播放全部、单曲菜单、
   当前高亮、点击从该曲目播放、加载更多/没有更多）、加载/错误重试/空态。
5. 入口：探索发现歌手卡改为可点击（ExploreArtistsTab → onOpenArtist）；我最喜爱中已关注
   的“歌手”行可点击打开（“用户”行仍只读，无用户详情）。`MusicActivity`/`YanApplication`
   持有并传递 ArtistManager；登录状态变化通过 `authState.session?.userId` 触发 refreshDetail。
6. 测试：`ArtistProtocolTest` 2 例（详情字段/简介数组/计数/关注标记、歌曲字段与缺 hash
   跳过、hasMore 判定）；完整单测 127 例通过、Debug 构建成功。

### 未选择的方案与原因

- **把歌手详情仅做成 tab 内部页**：收藏页无法复用；用 MusicApp 级路由统一承载，并处理
  与播放器的返回层级。
- **关注失败先乐观更新 UI**：会显示假的“已关注”；仅在真实响应成功后更新，失败保留原状态。
- **关注只改本地列表不重新拉取**：收藏页会显示过期的歌手集合；成功后使 FavoritesManager
  失效并（若已加载）重新请求。
- **一次实现专辑/MV 页签与全部排序/定位**：本轮先保证核心资料/歌曲/关注可用；其余明确记为
  未完成，不做空按钮。

### 后果与限制

- 歌手详情的专辑/MV 页签、专辑/歌曲定位当前播放、分享、桌面全部排序/搜索未实现；用户
  详情也未实现（关注用户行仍只读）。
- 关注/取消关注的真实 AES/RSA 组合、`/kmr/v3/author` 与 `/kmr/v1/audio_group/author` 的
  真实响应字段尚未验证，本轮未调用真实接口；真实上游下若字段不同需修正并记录。
- 关注状态仅在打开时/会话变化时从详情接口读取；若用户在外部客户端改变关注，当前已打开
  的详情不会自动同步，需要重新打开/刷新。WSA 窗口仍被占用，未做真机交互验证。
- 不改变版本号，v0.7.0 发布物保持不变。

## ADR-025：我的云盘加密协议层（列表与删除）（2026-12-31，数据层完成，界面/上传/播放待做）

### 背景

桌面 `Cloud.vue` 读取云盘容量与歌曲（`/user/cloud` → 服务端 `user_cloud.js` 的加密
`/v1/get_list`），删除用 `/user/cloud/del` → `user_cloud_del.js` 的加密 `/v1/del_files`；
上传是多步协议（授权、分片、完成、关联），播放需单独的云盘 URL 接口（`/user/cloud/url`
→ `/bsstrackercdngz/v2/query_musicclound_url`）。桌面 `api/cloud.ts` 在删除时优先提交
kv_id，缺失时才回退 hash（但当前服务端模块只接受 kv_id/fileids，hash-only 会报错）。

### 决定（本轮只做协议层，界面/上传/播放下一轮）

1. `CloudProtocol` 解析解密后的列表：`data.list`（次选 info），映射
   - `{ list_count/count, max_size/capacity, availble_size/available }`（availble 拼写按
     桌面/上游现状保留）；
   - 歌曲字段对齐 `mapCloudSong`：songname/filename/name、singername/author_name/singer、
     albumname/album_name/album_info.album_name、cover/pic/album_info.sizable_cover/
     trans_param.union_cover、hash/audio_info.hash/hash_128、timelen 与 duration 的秒/毫秒
     语义（有 timelen 或 audio_info.duration_128 时按毫秒，否则 duration 按秒）、
     mixsongid/album_audio_id；文件名去音频扩展名并用 `splitArtistTitle` 归一化标题/歌手。
   - 保存 `fileId` 为 kv_id/kvId/fileid/file_id；曲目 id 用 `cloud:<hash>`（只有文件标识时
     `cloud:file:<fileId>`），便于后续播放器识别云盘来源。hash 与 fileId 都缺的条目跳过；
     有 fileId 无 hash 的条目保留（列表可见，后续播放如实失败）。
2. `KugouClient.cloudList(device, session, page, pageSize)` 与 `cloudDelete(device, session,
   targets)`：
   - 请求以临时 6 位小写 key 对 body JSON 做 AES-CBC-PKCS7，Base64 解码为二进制请求体；
     `p = rsaEncrypt2({ aes, uid, token }).uppercase()`（概念版公钥 PKCS1 v1.5）；
   - query 仅 clienttime/mid/key=signParamsKey(clienttime)/clientver/appid/p（对应桌面
     clearDefaultParams + notSignature），不附加普通 Android 签名参数；带既有协议 headers；
   - 响应二进制用同一 AES key 解密后再解析 JSON；解密失败回退按 UTF-8 文本尝试解析，
     仍不是 JSON 时报“云盘服务响应异常”；20018/status 非 1 走统一失败。
   - 列表 body `{page, pagesize, getkmr:1}`；删除 body `{data:[{kv_id, album_audio_id}]}`
     （kv_id 与 album_audio_id 尽量转数字，否则保留字符串）。
3. 删除**只接受带 kv_id/fileid 的条目**（targets 为空直接抛“缺少云盘文件标识”）；不采用
   桌面 api/cloud.ts 的 hash 回退，因为桌面服务端模块只读 kv_id/file_ids，hash-only 无法
   删除。后续界面必须对没有 fileId 的条目禁用删除并说明原因，不能伪装删除成功。
4. 测试 `CloudProtocolTest` 2 例：列表/容量/文件 ID、秒与毫秒时长、缺标识跳过、仅 fileId
   保留与 id 形态；AES-CBC 加密→Base64→二进制→同 key 解密往返，RSA 输出 256 位大写 hex。
   完整单测 129 例通过、Debug 构建成功。

### 未选择的方案与原因

- **用普通 Android 签名 JSON 请求云盘**：会偏离桌面 encrypted 流程，上游不接受；
  使用独立加密请求，不改动现有普通请求签名逻辑。
- **hash-only 删除回退**：当前服务端只接受 kv_id，回退会必然报错；明确要求 kv_id，
  并让后续 UI 提前禁用不可删除条目。
- **本轮同时做 SAF 上传/分片/秒传与云盘播放取链**：上传与播放各自涉及多步协议/播放层
  集成，超出本轮；先完成可独立验证的列表/删除协议与解析，避免半成品界面。

### 后果与限制

- **云盘界面尚未实现**：没有 CloudScreen、导航入口、容量条、歌曲列表/搜索/排序、删除确认、
  上传/播放按钮；`CloudManager`/状态也尚未创建。本轮代码只到协议与解析层。
- **上传未实现**（SAF 选择、分片、秒传、关联、失败状态）；**云盘播放取链未实现**
  （`query_musicclound_url` + PlaybackManager 对 `cloud:` 来源的识别）。
- 真实上游的响应字段/状态码、AES/RSA 组合、`kv_id` 是否存在、错误格式均未验证；本轮未
  调用真实云盘接口。`cloud:file:` 条目未来必须由播放层明确拒绝（无 hash）而不是伪造地址。
- 未在 WSA 真机验证；不改变版本号，v0.7.0 发布物保持不变。

## ADR-026：我的云盘状态与页面（容量/列表/搜索/排序/删除确认）（2026-12-31，实施中；上传/播放待做）

### 背景

ADR-025 只完成云盘列表/删除协议层。桌面 `Cloud.vue` 还需要登录门槛、容量条、歌曲列表、
本地搜索/排序、加载更多、删除二次确认与刷新；上传（SAF 分片/秒传）和播放（云盘 URL 取链）
是后续独立工作。本轮把可独立闭环的浏览/搜索/排序/删除接到 UI。

### 决定

1. 新增应用级 `CloudManager`（YanApplication 持有）：`CloudUiState` 保存 loading/
   loadingMore/loaded/error/songs/total/capacityBytes/availableBytes/page/hasMore/deleting/
   message；`onSession(userId)` 在用户变化时取消任务并清空；`load(force)` 取第 1 页 30 条
   （总量/容量/可用空间取真实响应）；`loadMore` 请求下一页并按 `track.id` 去重追加，
   `hasMore = 本页>=30 && 已有<total`；`delete(song)` 仅在带 `fileId` 时调用真实加密删除，
   成功后从本地列表移除并把 total-1，失败保留原条目并显示错误；未登录/缺少 fileId/
   正在加载或删除时不发请求并给出明确错误；20018 走 AuthManager 失效。
2. `CloudScreen(cloud, authState, horizontalPadding, onLogin, onBack)`：
   - 未登录：桌面同义“登录后查看云盘”与去登录按钮；
   - 容量卡：已用 = max(0, capacity-available)，显示 `formatBytes(已用/总量)`、进度条、
     可用空间、共 N 首；容量未返回时显示“容量信息暂不可用”，不伪造 0/0 为“已满/空”；
   - 顶部提示明确“当前支持查看容量、搜索、排序、加载与删除；移动端上传和云盘播放尚未接入”；
   - 本地搜索（标题/歌手/专辑，不区分大小写）、排序 chips（默认/歌名/歌手/专辑，按名称
     小写升序）、刷新按钮；
   - 列表行复用 YanSongRow（封面/标题/歌手/专辑/徽标）；点击**不播放**，而是给出明确提示：
     缺 hash 提示无法播放，否则提示云盘播放尚未接入；避免调用普通取链造成误解/错误；
     删除按钮只在条目有 fileId 时显示；点击后弹二次确认，确认调用 manager.delete，
     处理中显示“正在删除…”，成功/失败用真实状态提示；
   - 加载/空（当前账号云盘无歌曲，且说明上传未接入）/搜索无结果/错误刷新/加载更多/
     没有更多了；页面会显示“当前账号的云盘中没有歌曲”等空态。
3. `CloudFormat.formatBytes` 对照桌面 `Cloud.vue` formatBytes：B/KB/MB/GB/TB，位数
   0/1/2 规则（≥100 或 B 用 0 位、≥10 用 1 位、其余 2 位），用于容量卡。
4. “我的乐库”枢纽在私人 FM 之后加入“我的云盘”（桌面顺序：我最喜爱、私人 FM、我的云盘、
   已购音乐…），`MusicApp.libraryPage = "cloud"` 渲染，标题栏/系统返回回枢纽；
   YanApplication/MusicActivity/MusicApp 传递 CloudManager。
5. 测试：`CloudProtocolTest` 增加 formatBytes 1 例（0/999 B、1.00 KB、10.0 KB、100 KB、
   1.00 GB、1.00 TB）；完整单测 130 例通过、Debug 构建成功。

### 未选择的方案与原因

- **云盘行点击调用普通播放器取链**：云盘需要单独 URL 接口；普通取链可能返回错误或误导，
  本轮明确提示未接入，不伪造可播放。
- **缺少 kv_id 时调用 hash 删除/本地假装删除**：服务端只接受 kv_id，会失败；隐藏删除按钮
  并保留条目，成功后才从列表移除。
- **照搬桌面全部排序字段/自动后台取完所有页**：本轮先做本地默认/歌名/歌手/专辑排序与按需
  加载更多；桌面完整排序与后台解析所有页未移植。
- **删除后静默重新拉取容量**：删除成功后本地列表/total 更新，容量需点击“刷新”重新读取；
  避免额外请求失败覆盖已成功的删除提示。

### 后果与限制

- **上传尚未实现**（SAF 选择、分片上传、秒传、关联、进度/失败状态）；**云盘播放尚未实现**
  （云盘 URL 接口与 PlaybackManager 对 `cloud:` 的识别/取链），列表点击仅有未接入提示。
- 删除后容量不自动刷新（需刷新按钮）；搜索/排序是本地筛选/排序（非上游排序）；只加载
  30 条/页并按需加载更多，未做桌面“后台取完所有页”；删除仅限有 kv_id 的条目，缺文件标识
  的条目不可删除且无 UI 说明（无删除按钮），此限制需后续补展示。
- 加密请求/列表/删除尚未用真实账号和真实上游验证（本轮未调用真实云盘接口）；WSA 窗口
  仍被占用，未做真机交互验证；不改变版本号，v0.7.0 发布物保持不变。

## ADR-027：云盘歌曲 URL 取链与播放层识别（2026-12-31，实施中）

### 背景

ADR-025/026 完成了云盘列表、删除协议与页面，但点击云盘歌曲不会播放（页面只提示未接入）。
桌面 `Cloud.vue` 把云盘歌曲放入队列，PlayerResolver 对 `song.source === 'cloud'` 单独调用
`getCloudSongUrl(track.hash)` → `/user/cloud/url` → 服务端 `user_cloud_url.js` 的
`/bsstrackercdngz/v2/query_musicclound_url`（Android 签名 GET，query 含
ssa_flag/version/ssl/album_audio_id/pid/audio_id/kv_id/key=signCloudKey/bucket/name/
with_res_tag）。Android 需识别来自云盘的 Track 并在取链时走该接口，不伪装普通歌曲 URL。

### 决定

1. `KugouProtocol.signCloudKey(hash, pid=20026)`：`md5("musicclound" + hash.lowercase() +
   pid + "ebd1ac3134c880bda6a2194537843caa0162e2e7")`（MD5 小写 hex），对齐桌面
   `signCloudKey`。
2. `CloudProtocol.parseUrl(root)`：优先 `data.url`（字符串或数组首项），兼容
   `data.play_url/playUrl/url_list` 与根级 `url/url_list`；仅接受 http(s) 地址，否则返回
   null（调用方报不可播放）。对应桌面 getCloudSongUrl 的 `data.url` 检查并更宽容。
3. `KugouClient.cloudSongUrl(device, session, hash)`：`getAndroidJson` GET 网关
   `/bsstrackercdngz/v2/query_musicclound_url`，query 对齐桌面模块：
   hash（小写）、ssa_flag=is_fromtrack、version=20102、ssl=0、album_audio_id=0、pid=20026、
   audio_id=0、kv_id=2、key=signCloudKey(hash,20026)、bucket=musicclound、name=""、
   with_res_tag=0；需登录会话；20018 按登录失效，status 非 1 抛错，解析不到 URL 抛
   “云盘歌曲暂时没有可用的播放地址”。
4. `KugouClient.resolve` 在原有逻辑前识别 `track.id.startsWith("cloud:")`：
   - hash 为空 → 明确的“云盘歌曲缺少播放 hash，无法播放”；
   - 设备未注册 / 未登录 → 明确错误（不降级普通取链）；
   - 调用 cloudSongUrl，返回真实 URL 构造 StreamLease。`StreamLease.quality` 按 URL 路径
     扩展名推断（flac→LOSSLESS，其余 STANDARD），bitRate=0，contentType 按扩展名映射；
     不伪造音质/码率，界面流信息可能只是近似档位。
   PlaybackManager 的既有 `resolveTrack` 仍负责确保会话/设备注册与故障注入；预解析/重试
   也复用 `client.resolve`，因此云盘歌曲的常规播放、恢复、重试共用同一取链路径；普通歌曲
   行为不变。
5. `CloudScreen` 增加 `playerState/playback/onOpenPlayer`：歌曲行点击把当前筛选/排序后的
   列表映射为队列并从该索引 `playQueue`，随后打开播放页；当前曲目高亮使用播放状态；
   hash 为空的条目仍保留在列表但点击只提示不可播放；提示文案改为已支持云盘播放、仅上传
   尚未接入；删除/搜索/排序/容量逻辑不变。MusicApp 传递 playback/state/onOpenPlayer。
6. 测试：`CloudProtocolTest` 增加 2 例（URL 从 data 字符串/数组与根级读取、拒绝非 http、
   空响应；signCloudKey 对 hash 大小写不敏感且为 32 位小写 hex）；完整单测 132 例通过、
   Debug 构建成功。

### 未选择的方案与原因

- **把云盘 Track 当普通歌曲取链**：普通 rights/URL 接口不适用于云盘文件；会误报权益/
  不可用；改用云盘专用 URL 接口。
- **没有 URL 时使用占位或旧的 CDN 地址**：会伪造可播放；解析失败直接报错并保留重试。
- **不要求设备注册/登录**：云盘 URL 需账号鉴权；缺设备/会话明确报错，不匿名绕回。
- **用 URL 扩展名不改 StreamLease 模型**：Android StreamLease 需要 quality 枚举；按扩展名
  推断并在 ADR 记录可能不精确，避免大改模型。

### 后果与限制

- 真实云盘 URL 响应字段、signCloudKey 算法对应、真实 hash/kv_id 与上游可用性**尚未用真实
  账号验证**（本轮未调用真实云盘接口）；如果上游返回形态与 data.url 不同，parseUrl 的
  其他候选可能命中，也可能需要补充。
- 流信息显示的音质按 URL 扩展名近似（flac→无损，其余标准），不一定代表真实原文件档位；
  码率显示为 0。云盘 URL 可能有有效期，依赖既有播放失败/重试流程重新取链，未单独实现
  云盘 URL 到期预刷新。
- 上传尚未实现；无 hash 的云盘条目（cloud:file:）保留但不可播放；下载/离线缓存无。
- 未在 WSA 真机验证；不改变版本号，v0.7.0 发布物保持不变。

## ADR-028：全局字体与页面歌词字体设置（2026-12-31，实施中）

### 背景

桌面 `FontSettingsSection.vue` 提供“全局字体”（默认 `system-ui`，应用到软件内所有区域）
和“页面歌词字体”（默认 `follow`，跟随全局或单独指定），并可从系统字体列表筛选；另有
“桌面歌词字体”属于桌面窗口能力，不在 Android 范围内。Android 无法枚举 Windows 已安装
字体，Compose 只能使用系统保证/常用的字体族；路线图要求“Android 使用系统可用字体族与
用户可选项，缺失的桌面字体以明确映射或说明呈现，不偷偷替换”。此前 Android 无字体设置。

### 决定

1. 新增 `AppFont`：`system-ui`（系统默认）、`sans-serif`（无衬线）、`serif`（衬线）、
   `monospace`（等宽）、`cursive`（手写），映射到 Compose `FontFamily.Default/SansSerif/
   Serif/Monospace/Cursive`。`FOLLOW = "follow"` 表示歌词跟随全局。
   `normalizeGlobal` 非法值回退 `system-ui`；`normalizeLyric` 仅接受 `follow` 或已知系统族，
   非法回退 `follow`；`globalLabel`/`lyricLabel`（跟随全局时显示全局字体名）/
   `resolveLyricFont` 生成实际 FontFamily。**不提供也无法提供桌面端其他已安装字体名**。
2. `SettingsStore` 新增键 `global_font`、`lyric_font`，默认 `system-ui`/`follow`；读取与
   `saveFonts` 都做上述校验。`StoredSettings`/`StoredState`/`StateBackend.saveFonts`
   （默认空实现）/`LibraryStore.saveFonts`/`StateRepository.saveFonts`/`loadRoom` 贯通，
   旧数据得到桌面同默认值。
3. `PlaybackManager` 新增 `globalFont`/`lyricFont` StateFlow 与
   `setGlobalFont`/`setLyricFont`（立即校验/更新/持久化）。字体与主题色/主题设置相互独立。
4. `YanMusicTheme` 新增可选 `fontFamily`：传入时以当前 Material3 排版为基底，把 15 个
   text style（display/headline/title/body/label）全部复制为该 fontFamily；未传入时沿用
   外层 `MaterialTheme.typography`。这样播放页/迷你播放器的嵌套主题不会把全局字体重置。
   MusicApp 在顶层 `YanMusicTheme` 传入 `AppFont.fromKey(globalFont).family()`，其余页面
   文本（未显式指定 family 的 Text/TextField 等 Material 默认样式）随全局字体生效。
5. 歌词字体：PlayerScreen 收集 globalFont/lyricFont，按 `resolveLyricFont` 解析后传入
   WidePlayerBody/CompactPlayerBody → LyricPanel → LyricWindow；**歌词正文与翻译行**的
   `Text` 显式使用该 fontFamily（歌词的强调色、字号、字重逻辑保持原样）。
6. Me 页“播放与外观”卡片在主题色之后新增“字体”行（图标 TextFields），副标题显示
   “全局：… · 歌词：…”（歌词跟随全局时显示全局字体名）。点击打开 `FontSettingsDialog`：
   预览（全局/歌词各一行）、全局字体五个系统族选项、页面歌词字体“跟随全局（全局字体名）”
   + 五个系统族选项、说明“Android 仅提供系统可用字体族；桌面端其他已安装字体会明确标注
   为不可用，不会偷偷替换”。选择即时生效并持久化；完成关闭。
7. 测试：`FontSettingsTest` 1 例（映射、校验回退、标签、follow 解析）；`SettingsFontTest`
   （Robolectric）1 例（默认值、保存/重读、非法值回退）。完整单测 134 例通过、Debug 构建成功。

### 未选择的方案与原因

- **通过安全/文件 API 枚举 Android 系统所有字体并展示**：Android 公共 API 不提供通用的
  字体枚举/任意字体族名称加载；使用系统通用族，避免依赖私有接口和伪造“桌面字体”。
- **照抄桌面字体列表**：Windows 字体名在 Android 不可用；会退化成假选项或静默换字。
  因此只列出 Android 可用的字体族并明示限制。
- **只在设置里保存 fontFamily 字符串而不应用**：会变成假设置；实际改写 Material3 排版
  并传入歌词 Text。
- **嵌套 YanMusicTheme 重建默认 Typography**：会把播放页/迷你播放器字体重置；改为
  fontFamily 为空时继承外层排版。

### 后果与限制

- Android 仅提供 generic 字体族（Default/SansSerif/Serif/Monospace/Cursive）；具体字形
  由设备系统决定，不同厂商可能相同或不同；桌面端任意已安装字体不可选。歌词字体跟随/
  单独选择只影响 PlayerScreen 的歌词正文与翻译；**其他歌词展示（通知/锁屏/桌面歌词无）**
  未单独应用；全局字体覆盖使用 Material 默认排版的文本，不代表所有自绘/第三方文本。
- 桌面“桌面歌词字体”不适用（无桌面歌词窗口），未提供假选项；字体族可选项没有逐项设备
  可用性检测。
- 仍未实现歌词字号/字重/颜色/背景模糊/律动/过滤，动效 token/减少动画，完整外观 token
  对照；本轮无字体文件打包、无字号缩放。
- 未在 WSA 真机验证；不改变版本号，v0.7.0 发布物保持不变。

## ADR-029：歌词显示设置（翻译开关、字号/字重、封面模糊背景）（2026-12-31，实施中）

### 背景

桌面 `PageLyricSettingsSection.vue`/`lyric.ts` 提供页面歌词显示设置：翻译默认关闭
（`wantTranslation=false`、`wantRomanization=false`），字号默认 100%（`fontScale=1`，
范围 0.7–1.4），字重默认 W900（`fontWeightIndex=8`，0–8 对应 W100–W900），封面模糊背景
默认关闭（`lyricPageBackgroundBlur=false`，关闭时使用主题色背景）。Android 此前始终显示
翻译行、歌词样式固定、播放页总是加载并模糊封面作为背景，没有这些设置。

### 决定

1. 新增 `LyricDisplaySettings`：`normalizeScale` 非有限值→1.0、clamp 0.7–1.4 并按 0.1
   步进四舍五入；`normalizeWeightIndex` clamp 0–8；`weightValue`/`weightLabel`（W100–W900）、
   `scaleLabel`（如 100%）、`stepScale`/`stepWeight`、`fontWeight`（Compose FontWeight）。
2. `SettingsStore` 新增 `show_lyric_translation`（默认 false）、`lyric_font_scale`（1.0）、
   `lyric_font_weight`（8）、`lyric_page_background_blur`（false），读取时归一化；
   `saveLyricDisplay(showTranslation, fontScale, fontWeightIndex, backgroundBlur)` 一次保存。
   `StoredSettings`/`StoredState`/`StateBackend.saveLyricDisplay`（默认空实现）/
   `LibraryStore.saveLyricDisplay`/`StateRepository.saveLyricDisplay`/`loadRoom` 贯通，
   旧数据得到默认值。这与桌面默认值一致：翻译默认关闭，封面模糊默认关闭。
3. `PlaybackManager` 新增四个 StateFlow 与
   `setShowLyricTranslation`/`setLyricFontScale`/`setLyricFontWeightIndex`/
   `setLyricPageBackgroundBlur`（归一化后更新并持久化）。
4. `ImmersiveBackdrop` 新增 `coverBlur: Boolean = true`：关闭时不在 produceState 中预取/加载
   封面、不绘制模糊封面图，仅保留主题色渐变/光晕；播放页传入设置值。**关闭时不再加载
   封面图**，以减少不必要的请求与模糊绘制。
5. `PlayerScreen`：歌词正文与翻译的字号/行高按 `fontScale` 缩放，正文统一使用所选字重
   （活动行仍以完全不透明和位置强调，非活动行用 alpha）；翻译行仅在开关打开且存在翻译时
   显示；`hasTranslations` 也受开关控制，因此关闭时不再为翻译行预留可视行数。宽屏与紧凑
   布局共用同一套参数。
6. 新增 `LyricDisplayDialog`（“我的→播放与外观→歌词显示”）：实时预览、翻译开关、字号
   −/+（边界置灰，70%–140%）、字重 −/+（W100–W900）、封面模糊开关；说明文字明确列出
   未实现的桌面项，不提供假开关。Me 行副标题显示当前四项状态。

### 结果与限制

- 这四个设置均真实影响页面歌词渲染/背景并持久化；翻译默认由“总是显示”变为“默认关闭”，
  与桌面一致，属于有意的行为变更。
- **未实现**：歌词已播/未播颜色与自定义颜色、背景律动、歌词过滤、音译/音译显示、写真
  背景透明度、歌词自动收起/轮播/文字偏移、动效 token/减少动画、桌面歌词窗口（平台不适用）。
- 封面模糊使用 Compose `blur`，关闭时完全不加载封面；WSA/低端设备的模糊性能未验证。
- **未在 WSA 真机验证**（WSA 窗口仍被外部占用）；歌词在宽屏/紧凑布局下的字号/字重/关闭
  翻译后的排版未做目视检查；本轮只做单测与构建验证。不改变版本号，v0.7.0 发布物保持不变。

## ADR-030：我的云盘 SAF 上传（授权/分片/秒传/关联/进度）（2026-12-31，实施中）

### 背景

ADR-025/026/027 完成了云盘列表、容量、删除与播放，上传仍是缺口。桌面端
`CloudUploadDialog.vue` 通过 `/user/cloud/upload` 上传本地文件，服务端
`user_cloud_upload.js` 实现五步流程：获取授权 → 初始化分片（可能秒传）→ 上传分片
（1 MiB/片）→ 完成分片 → 加密 `/v1/add_files` 加入云盘；桌面还支持上传前曲库匹配、
多文件/文件夹批量、后台任务与取消。Android 路线图要求“上传用 Android SAF 选择真实
音频并由用户触发，显示上传状态/失败原因，不伪造已上传”。

### 决定

1. 新增纯协议 `CloudUploadProtocol`：构造并签名上传授权/初始化/分片/完成 query
   （`KugouProtocol.signatureAndroid` 先签名后放 `signature`；`bssVerifyCode =
   md5(appid+bucket+"8ae10344e9738dcb")`），`parseAuth`/`parseInit`（有 upload_id 且
   external_host 走分片；无 upload_id 但 x-bss-filename 视为秒传；缺失或不完整返回
   null，不伪造成功），`withProtocol`（无协议补 http，对齐桌面），`addFilesBody`
   （数值字段保持 number、hash 用真实 BSS 文件 hash、hash_std 为本地 MD5、list_ver=0），
   `md5Stream`（流式 MD5+字节数）、`readChunk`（循环补齐分片，短读视为文件被修改）。
   扩展名建议优先取文件名（只接受桌面支持的 aac/aif/aiff/ape/caf/dff/dsf/flac/m4a/
   mp3/oga/ogg/opus/wav/wave/wma/amr），无扩展名时才用 MIME 映射；不支持的格式明确拒绝。
2. `KugouClient.cloudUpload`（需登录会话与设备注册，lite appid 3116 / clientver 11440）：
   - 步骤1 GET `https://gateway.kugou.com/bsstrackercdngz/v1/upload/auth`；
   - 步骤2 POST `http://bssulbig.kugou.com/v2/multipart/initiate/music`（Authorization 头）；
   - 步骤3 分片 POST `${external_host}/v3/multipart/upload`（1 MiB、原始字节、Authorization）；
   - 步骤4 POST `${external_host}/v3/multipart/complete`；
   - 步骤5 复用既有 AES/RSA 加密请求 POST `/v1/add_files`。
   原始步骤请求对齐桌面 server 的 http()：Android 参考 UA、KG-RC/KG-Rec、每次随机 7 位
   hex 的 KG-THash；所有 query 按桌面字段与签名构造。返回 `CloudUploadResult`（fileHash/
   instant/totalParts/size）。20018 按登录失效；步骤失败抛出明确错误，不返回假成功；
   文件只按 1 MiB 分片读取，不整体进内存；分片前后 ensureActive，取消/退出时关闭流。
   **未实现桌面 server 的上传前曲库自动匹配**（auto_match）：hash_std 用本地 MD5、
   audio_id/album_audio_id=0，标题/歌手取文件元数据。
3. `CloudManager`：`CloudUiState` 新增 uploading/uploadName/uploadProgress/uploadError/
   uploadMessage。`upload(context, uri)` 在 IO 读取显示名、MIME、MediaMetadataRetriever
   标题/歌手/时长，流式计算 MD5 与真实字节数，再交给 `client.cloudUpload`；上传期间
   每阶段更新进度快照，成功后显示“上传成功/秒传”并强制刷新列表；失败显示真实错误并
   可重新选择；会话变化取消上传并清空；上传中阻止刷新/加载更多/删除（界面同时禁用
   刷新、删除按钮与加载更多）；无登录/未注册设备/空文件/不支持格式/读取失败均有明确错误。
4. 接入：MusicActivity 注册 `ActivityResultContracts.OpenDocument()`（audio/*）并把 Uri
   交给 CloudManager.upload；MusicApp/RegularShell 传递 onPickCloudUpload；CloudScreen
   新增上传卡片（选择音频、文件名、阶段、分片进度条与字节、错误/重试、成功提示），
   提示文案更新为已支持云盘播放与上传；空态提示可上传。注释与文案同步更新。
5. 新增 CloudUploadProtocolTest 6 例：扩展名/分片数、进度分数单调、各步骤字段与签名、
   授权/初始化/秒传解析及非法响应、add_files 数值字段、MD5 与分片短读。完整单测
   143 例通过、Debug 构建成功。

### 结果与限制

- **未实现**：上传前曲库自动匹配（audio_id/album_audio_id/hash_std 使用本地值，云盘条目
  的歌曲关联/显示可能不同于桌面）；多文件/文件夹批量上传、上传队列、应用内取消按钮、
  后台通知与断点续传/进程重启恢复；桌面 100 MiB 限制未在移动端强制（分片流式，无显式
  大小上限）；歌词/搜索等与上传无关能力不受影响。
- 上传使用 Android 端的 lite appid/clientver 与登录 token；授权/初始化/分片/完成/
  加密 add_files 的真实响应形态、秒传分支、云盘列表刷新结果**尚未用真实账号与真实上游
  验证**（本轮未调用真实上传接口，以免向用户云盘写入文件）。桌面 init/external_host
  可能返回 http 或 https；Android 网络安全配置仅对 kugou.com 子域放行明文，若 external_host
  为其他域名或必须 https，可能需调整（未验证）。
- 上传在应用作用域协程中运行：离开云盘页面仍继续，退出登录/切换账号取消；进程被杀或
  系统回收会中断，无持久化任务恢复。上传完成后强制刷新列表；若当时列表仍在加载可能
  需手动刷新。上传进度是客户端阶段估算，不代表服务器处理比例。
- **未在 WSA 真机验证**（WSA 窗口仍被外部占用）：SAF 选择器交互、大文件/长上传、失败
  重试、UI 进度与边界均未做真机/目视检查。不改变版本号，v0.7.0 发布物保持不变。

## ADR-031：页面歌词颜色（已播/未播）与歌词过滤（2026-12-31，实施中）

### 背景

ADR-029 已实现翻译开关、字号、字重与封面模糊背景，但歌词仍固定使用白色，且没有桌面端的
歌词过滤。桌面 `lyric.ts` 默认已播字色 `#31cfa1`、未播字色 `#ffffff`，支持预设、跟随封面
（`__cover__`）与自定义 hex；`testLyricFilter` 在启用时用正则（留空为默认表达式）过滤
制作人/版权声明等行，非法表达式不过滤任何行；当前行被过滤时回退到上一条可见行。本轮
把这两项接入 Android 播放页与设置。

### 决定

1. `LyricDisplaySettings` 新增 `DEFAULT_PLAYED_COLOR/DEFAULT_UNPLAYED_COLOR/COVER_COLOR`、
   12 个桌面同源预设色；`normalizeColor` 将空/非法值归一为默认（空字符串），
   `#RGB/#RRGGBB` 归一为小写 `#rrggbb`，保留 `__cover__`；`resolveColor` 按
   “封面/自定义/默认”生成 Compose Color；`colorLabel` 生成设置摘要。
2. 新增 `LyricFilter`：`DEFAULT_PATTERN` 逐字复制桌面默认正则；`effectivePattern` 留空
   使用默认；`compile` 用 Kotlin/Java `Regex`，编译失败返回 null；`shouldFilter` 对空文本
   或未启用返回 false、非法正则返回 false；`visibleIndices` 返回未过滤行索引（保持原顺序）；
   `resolveActiveLineIndex` 在实际行被过滤时回退到最后一条更早的可见行，没有则返回 -1，
   不把其他歌词冒充当前行；`sanitizePattern` 限制 2000 字符。
3. `SettingsStore` 新增键 `lyric_played_color`、`lyric_unplayed_color`（默认空）、
   `lyric_filter_enabled`（默认 false）、`lyric_filter_pattern`（默认空，读取/写入限制
   长度）；新增 `saveLyricColors`、`saveLyricFilter`。StoredSettings/StoredState/
   StateBackend（默认空实现）/LibraryStore/StateRepository/loadRoom 贯通。旧数据得到桌面
   同默认值（已播 #31cfa1、未播 #ffffff、过滤关闭、空 pattern 使用默认正则）。
4. `PlaybackManager` 新增 `lyricPlayedColor/lyricUnplayedColor/lyricFilterEnabled/
   lyricFilterPattern` StateFlow 与 `setLyricPlayedColor/setLyricUnplayedColor/
   setLyricFilterEnabled/setLyricFilterPattern`，归一化后持久化。
5. 播放页：`PlayerScreen` 新增 `coverAccent` 参数（由 MusicApp 当前封面提取的 accent 传入），
   解析已播/未播颜色并传入宽屏/紧凑布局 → LyricPanel → LyricWindow。LyricWindow 先按过滤
   得到可见行，再以过滤后的当前行计算窗口：高亮行用已播色，其余行用未播色叠加原有的距离
   alpha 层级；翻译行使用相同基色（当前行透明度 0.70，其余行随距离衰减），字号/字重保持
   ADR-029 规则。当前行被过滤时高亮回退到上一条可见行；全部被过滤时显示“现有歌词均被过滤
   表达式隐藏”而不是空白假状态。翻译行数占位判断只基于过滤后的可见行。
6. 设置弹窗：新增“歌词颜色”区（已播/未播当前值色块，打开字色选择器；支持 12 预设、
   跟随封面、hex 自定义、恢复默认与输入校验）与“歌词过滤”区（开关；启用后显示多行正则
   输入，实时显示生效/无效提示，支持恢复默认表达式）。预览使用解析后的已播/未播颜色。
   桌面颜色选择器的原生色盘由预设+hex 输入替代，未引入第三方取色库。
7. 测试：新增颜色归一化/解析、过滤正则与可见行回退 2 例，以及颜色/过滤持久化与清洗
   （含非法颜色回退、超长 pattern 截断）1 例；完整单测 146 例通过、Debug 构建成功。

### 结果与限制

- 颜色与过滤均为真实生效并持久化；不改变默认观感之外的既有字号/字重/模糊设置。
- **未实现**：逐字卡拉 OK 渐变（Android 仍按行高亮，无法用已播/未播色做逐字填充）；
  背景律动、音译/音译显示、写真透明度/自动轮播/自动收起、动效 token/减少动画；桌面歌词
  窗口（平台不适用）。过滤只作用于播放页面歌词窗口的主歌词文本，不影响通知/锁屏/迷你
  播放器（歌词仅在播放页显示）或其他页面；不提供桌面歌词过滤。
- 颜色支持预设、跟随封面、hex 与恢复默认；没有桌面端原生色盘的任意取色交互。跟随封面
  使用 `extractAccentFromCover` 的提取结果，可能与桌面端 `coverColor` 归一化后的颜色略有
  差异；设置弹窗的封面预览从当前曲目异步提取，无曲目时用默认蓝。
- 过滤表达式使用 Android/JVM 正则，桌面使用 JS RegExp；常见表达式一致，但个别语法差异
  未逐项验证。非法表达式按桌面语义不过滤任何行。逐字符输入即持久化 pattern（未做防抖）。
- **未在 WSA 真机验证**（WSA 窗口仍被外部占用）：颜色选择器/过滤输入交互、窄屏布局、
  全部被过滤时的显示与已播字色目视效果均未检查。不改变版本号，v0.7.0 发布物保持不变。

## ADR-032：页面歌词显示音译（KRC type 0）（2026-12-31，实施中）

### 背景

桌面 `lyric.ts` 已从 KRC `[language:...]` 解码翻译（type 1）与音译（type 0），默认
`wantTranslation=false`、`wantRomanization=false`；开启音译且存在音译行时，页面歌词在
翻译行上方显示音译行（同时开启两者时音译透明度 0.70、翻译 0.55，次要行活动字重为
`max(500, 主字重-200)`，非活动 400）。Android 此前只有 `translation` 字段，音译段会被忽略，
且旧解析函数在没有 type 1 时会把任意语言段当作翻译回退。本轮补齐音译显示。

### 决定

1. `LyricLine` 新增 `romanized: String = ""`（位于 translation 之后，旧位置构造不变）。
2. `LyricParser.parseKrc` 把 `[language:...]` 解码为 (翻译行, 音译行)：只接受 type 1 为翻译、
   type 0 为音译，分别要求行数与主歌词时间行数完全一致；某一语言段行数不一致只隐藏该段，
   不影响另一段；不再把未知类型/type 0 当作翻译回退。`LyricLine(start, text, translation,
   romanized)` 逐行合并；主歌词、翻译、音译全为空的行才跳过。`isInstrumentalLines` 的纯音乐
   判定也要求 translation 与 romanized 均为空。
3. `LyricCache` 序列化新增 `ro` 字段并校验长度；`FORMAT_VERSION` 由 1 升为 2，旧缓存（可能
   缺音译）作废并按需重新请求；解析器→缓存→读取的往返测试加入音译字段。
4. `SettingsStore` 新增 `show_lyric_romanization`（默认 false，与桌面一致）与
   `saveLyricRomanization(enabled)`；StoredSettings/StoredState/StateBackend 默认实现/
   LibraryStore/StateRepository/loadRoom 贯通；`PlaybackManager` 新增
   `showLyricRomanization` StateFlow 与 `setShowLyricRomanization`，真实持久化。
5. 播放页 `PlayerScreen` 收集开关并传到宽屏/紧凑布局 → LyricPanel → LyricWindow。可见行
   窗口在翻译或音译任一开启且可见行存在对应内容时缩为 5/3 行；每行按桌面顺序渲染：
   主歌词 → 音译（若开启且有）→ 翻译（若开启且有）。次要行使用主歌词已播/未播基色并叠加
   距离 alpha，音译透明度 0.70、仅翻译时 0.70、同时显示时翻译 0.55；活动次要行字重为
   `FontWeight(max(500, 所选字重-200))`，非活动为 400。字号/字重/颜色/过滤规则沿用
   ADR-029/031。
6. 设置弹窗：“显示翻译”后新增“显示音译”开关（默认关闭）；预览按音译→翻译顺序展示并反映
   两者透明度；顶部说明与底部未实现清单同步（去掉音译，仅保留背景律动、写真透明度等）。
7. 新增测试：KRC 同时解析 type 0/1 2 例（含音译单独存在、音译错位只隐藏音译不影响翻译），
   设置默认值与持久化 1 例；缓存往返测试加入音译。完整单测 149 例通过、Debug 构建成功。

### 结果与限制

- 音译与翻译独立解析、独立隐藏；音译默认关闭，需要用户开启；没有音译数据的歌曲/普通 LRC
  不显示音译，不伪造音译文本。
- **未实现**：逐字音译高亮（KRC/YRC 逐字动画；Android 仍按整行显示）、桌面歌词音译、
  背景律动、写真透明度/轮播/自动收起、动效 token/减少动画。
- 旧缓存版本升级会让已有歌词缓存失效一次（重新请求上游）；语言段解析改为严格 type 0/1，
  未知 type 的历史数据不再充当翻译，这是有意的纠偏，但若上游存在非标准段会少显示该段。
  当前 KRC 解析只取最后一个 `[language:...]` 行；一行内包含翻译与音译两个 section 的常见
  形态已验证，多个 language 行未做额外合并。
- 真实上游 KRC 音译段尚未用真实账号/歌曲核对（本轮只使用合成夹具）；**未在 WSA 真机验证**
  （窗口仍被外部占用），音译行排版、颜色/透明度、字号缩放与窄屏表现未目视检查。不改变
  版本号，v0.7.0 发布物保持不变。

## ADR-033：页面歌词背景律动（流体封面背景）（2026-12-31，实施中）

### 背景

桌面端 `lyricPageBackgroundRhythm` 默认关闭，只有 `lyricPageBackgroundBlur` 开启且封面可用
时生效；开关在模糊背景关闭时禁用。`LyricFluidBackground.vue` 把封面切成四象限，每块以
60s 旋转一周（彼此延迟 5s 形成 30° 相位差），容器以 150s 反向旋转、整体放大 1.2，再经
SVG `feTurbulence + feDisplacementMap`、`saturate(1.3) brightness(1.5)` 和背景模糊形成
“固定速度、不关联播放状态”的流动色块；模糊封面原图在律动开启时透明度变为 0。桌面提示
该功能会增加性能消耗。Android 此前 `ImmersiveBackdrop` 始终是静态模糊封面 + 主题色光晕。

### 决定

1. `SettingsStore` 新增 `lyric_page_background_rhythm`（默认 false，与桌面一致）与
   `saveLyricBackgroundRhythm`；StoredSettings/StoredState/StateBackend 默认实现/
   LibraryStore/StateRepository/loadRoom 贯通；`PlaybackManager` 新增
   `lyricPageBackgroundRhythm` StateFlow 与 setter，真实更新并持久化。
2. `ImmersiveBackdrop` 新增 `backgroundRhythm: Boolean = false`。只有
   `coverBlur && backgroundRhythm && 封面 ImageBitmap 已加载` 时，改用
   `FluidCoverBackdrop` 替换静态模糊封面；条件不满足时保持原有静态模糊封面或主题色渐变。
   深色竖向渐变与主题色径向光晕仍叠加在最上层。
3. 新增 `FluidCoverBackdrop`（Compose Canvas）：
   - 以 `max(宽,高) * 0.707` 为每块边长，四块分别在中心四周 ±0.35 边长处绘制封面的四个
     象限；单块 60s 线性旋转一周，起始相位相差 -30°（对应桌面 -5s 延迟）。
   - 容器以 150s 线性反向旋转并整体放大 1.2；使用 `rememberInfiniteTransition` +
     `LinearEasing`，与实际播放进度无关。仅在律动生效且封面加载后进入组合，关闭或离开
     播放页后动画随组合取消，不再持续重绘。
   - 使用 4x5 颜色矩阵做 saturate(1.3)/brightness(1.5)，Canvas 层 `blur(48.dp)`，先绘制
     深色底避免模糊透明边缘；每个封面象限用 `FilterQuality.Low` 绘制以降低开销。
4. 设置弹窗“封面模糊背景”后新增“背景律动”开关，开关在封面模糊关闭时禁用并置灰（对齐
   桌面 `:disabled`），副标题采用桌面提示，另在关闭模糊时显示需要先开启模糊背景的说明。
   顶部说明、辅助文案与未实现清单同步：写真透明度、自动轮播、自动收起等仍未实现。
5. 新增设置默认值与持久化测试 1 例；完整单测 150 例通过、Debug 构建成功。

### 结果与限制

- 律动开关真实影响播放页背景：同时开启封面模糊与背景律动且封面已加载时，显示缓慢流动
  的封面色块；否则不显示律动。默认关闭，不改变默认静态背景。
- **未实现/与桌面差异**：没有 SVG `feTurbulence` + `feDisplacementMap` 的噪声置换与液体
  扭曲，Android 用四象限旋转 + 模糊/颜色矩阵近似；没有桌面 `backdrop-filter: blur(64px)`
  和层叠黑色遮罩的精确参数（Android 为 48dp blur + 既有竖向渐变/光晕）。因此视觉效果
  并不逐像素等同桌面，需要真机/目视确认是否可接受。
- 动画是持续全屏重绘（四块低质量图像 + 模糊层），性能/掉帧/发热未在 WSA 或实体设备
  验证；未接入系统“减少动画/移除动画”开关，也不会在电池节省模式下自动降级。桌面提示
  “会增加性能消耗”，移动端不保证低端设备流畅。
- 仅在封面 ImageBitmap 加载完成后启动；加载失败/无封面时保持主题色背景。播放页/宽屏与
  紧凑布局共用同一背景实现；桌面写真模式的相应条件在 Android 无写真模式，不适用。
- **未在 WSA 真机验证**（WSA 窗口仍被外部占用）：律动开关交互、动态背景观感、性能与
  关闭后是否停止重绘均未目视/实测。不改变版本号，v0.7.0 发布物保持不变。

## ADR-034：一起听（众乐房）协议层（2026-12-31，实施中）

### 背景

一起听是 v0.8 唯一完全没有 Android 实现的侧边栏功能。桌面端 `models/listenTogether.ts`、
`api/listenTogether.ts`、`stores/listenTogether.ts`（约 2500 行）、`utils/listenTogether.ts` 与
服务端 `listen_together_{room,music}.js` 覆盖众乐房与自习室两类房间、列表/详情/成员、
创建/初始化/加入/状态/心跳/离开/解散、队列/点歌/聊天/发现与事件驱动同步。Android 没有
任何相关代码。本轮先落地**众乐房（roomType=0）协议层**，为下一轮状态机/页面提供真实接口
与解析，不显示死入口、不做占位页。

### 决定

1. 新增 `ListenTogetherProtocol.kt`：模型 `ListenTogetherAudioRef/Tag/MemberPreview/Member/
   Room/RoomPage/RemotePlayback/SyncResult`；请求构造与解析全部为纯逻辑（不联网），
   `KugouSession` token/userid 仅在 body 中，不在日志/错误中输出。
2. 请求构造对齐桌面服务端模块（Android 签名直连上游，不经过桌面本地服务）：
   - 列表 POST `/youth/v2/genting/recommend`（query page=page-1、pagesize、loop_pick=0、
     tags=""、room_biz=1009；body `{data:[]}`）；
   - 详情 GET `/youth/v1/genting/get_musicroom_info`（roomid、biz=1009）；
   - 成员 GET `/youth/v1/genting/get_musicroom_member`（roomid、page、pagesize、apiver=3）；
   - 创建 POST `/rmservice/v1/group/create`（biz=1009、introduction、pass_through_data
     含 room_privacy/cp_notice/room_bg_content(JSON 字符串，默认桌面背景图)/privacy=1 时
     global_collection_id；privacy≠1 时 body capacity）；
   - 初始化 POST `/youth/v1/genting/init_musicroom`（query roomid，body sendall=1、
     audios(take 50，hash/mixsongid/fid=0)、可选 progress_info）；
   - 加入/心跳/离开/解散/状态 POST 网关 `/rmservice/v1/group/{join,heartbeat,leave,
     dismiss,info}`（biz=1009、groupid；状态查询 query biz=1009、body groupid；status 使用
     `/rmservice/v1/user/get_status`、groupid 为空）；
   - 同步播放 POST `/youth/v1/genting/music_sync_player`（query roomid/frm=2，body `{}`）；
   - 播放地址 POST `/youth/v1/genting/music_reqcmd`（query page_id=147780134、ppage_id=
     356753938，body userid/token/roomid/audio{hash,mixsongid}）；
   - 切歌 POST `/youth/v1/genting/music_sw`（query roomid，body act_type=1/list_version/
     is_auto "0"/"1"/audio）；
   - 播放器操作 POST `/youth/v1/genting/music_player_opr`（query roomid，body action=1
     play_mode、action=2 progress 向下取整、action=3 pause "1"/"2"）。
   所有请求复用既有 `postAndroidJson/getAndroidJson`（Android 默认参数+签名+参考请求头），
   不在发往上游的 query 中额外携带本地路由 operation/timestamp。
3. 响应解析对照桌面映射：
   - 列表/详情：递归解包 data/list/info/room_info；合并 extra_room_info/room_info/
     base_info/source；房主取 user_info/owner_info；当前歌曲取 current_audio/audio/
     song_info 与 authors；成员预览来自 member_list/members/user_list/online_user_list，
     并把 cover_urls 的匿名头像作为“在线听众”预览（按用户 ID 与头像去重）；audios 合并
     current audio 并按 hash 去重；支持 closed（is_hide=1 或 room_status=0）并从列表过滤；
     roomType 可由调用方强制为 0；允许 memberCount/allowChat/notice 等回退。
   - 成员：合并 user_info/member_info 与顶层，userid 键兼容 userid/user_id/uid/id；
     study_time ≤、memberType 可由调用方强制或读取 member_type。
   - 远端播放：递归寻找含 hash/progress 的 player/data/progress_info/current_audio/audio/
     song/info 记录；合并 album_info/audio/audio_info/song_info/base；position 保留小数秒，
     >10000 视为毫秒并除以 1000；支持 pause 码、play_status/state/status 与 is_playing；
     timestamp 小于 1e10 视为秒并×1000，与本机时间差超过 60s 的视为不可信、使用本机时间。
   - `extractRoomId` 只接受直接 groupid/group_id/room_id/roomid 或嵌套对象字段，不把
     join_time 等数字当房间 ID；`isRoomLive` 递归检查 room_state；`extractPlaybackUrl` 只接受
     http(s) 的 url/play_url/playurl；`readNestedString` 用于 list_version。
   - 错误码：51002（登录）、20003（配置不完整）、20006（已有会话）、55004（创建上限）、
     55006/20005、20002 且文案含群组/房间（不存在/已解散），否则“一起听服务暂不可用（code）”；
     51002/20018 抛 `KugouAuthExpiredException`，让既有登录失效流程处理。
4. `KugouClient` 新增 `listenTogetherRooms/RoomDetail/Members/CreateRoom/InitializeRoom/
   JoinRoom/RoomState/Heartbeat/LeaveRoom/DismissRoom/Status/SyncPlayer/PlaybackUrl/
   SwitchSong/PlayerOperation`（共 15 个）：均要求登录会话并调用 `ensureDeviceRegistered`
   由调用方保证；房间状态接口业务成功后若 room_state 不为 1 报“房间不存在或已解散”；
   列表/详情/成员/同步/播放地址均返回解析模型/结果；无 URL 或错误响应不伪造成功。
5. 新增 `ListenTogetherProtocolTest` 8 例：query 字段、创建/加入/初始化/切歌/播放器操作 body、
   嵌套房间列表字段与关闭过滤、详情 extra_room_info/current_audio、成员合并、远端播放
   嵌套/小数秒/毫秒/暂停/时间戳、房间 ID/room_state/播放 URL/list_version/错误码。
   完整单测 158 例通过、Debug 构建成功。

### 结果与限制

- 目前只有**协议与解析层**，没有 `ListenTogetherManager`、页面、入口或播放器集成；我的乐库
  不显示一起听入口（避免死入口）。用户还无法在 App 内使用一起听。
- **未实现**：房间列表/详情/成员的 UI 与状态机；创建后初始化/入房、轮询同步、播放器/队列
  集成、房主与成员权限；房间歌单（music_fetch_list）、最近队列、点播队列、聊天/消息、
  频道搜索/发现、房间历史/我的房间、自习室（roomType=1）与学习房配置；成员管理、开关聊天、
  切歌/进度/播放模式上报、心跳定时、断线重连与后台/网络切换清理；播放地址使用的
  genting 授权歌曲（普通 128/320/FLAC 之外的房间专用源）尚未接入 `PlaybackManager`。
- **未用真实账号/上游验证**：本轮没有发起任何一起听接口请求，所有字段/路径来自桌面
  reference 版本与服务端模块并用合成夹具测试；真实响应层级、错误码、时间戳单位与字段
  变体可能仍需修正。未在 WSA 真机验证（窗口仍被外部占用）。不改变版本号，v0.7.0 保持。

## ADR-035：一起听（众乐房）状态机与界面（2026-12-31，实施中；本地音频同步未接入）

### 背景

ADR-034 只有协议/解析层，App 内没有入口。本轮把可实现且可验证的众乐房流程接到应用：
列表、创建（当前队列初始化）、按房间号加入、房间会话/成员/远端播放状态展示、刷新、
心跳、离开与结束；不显示假控制，不把房间状态展示说成本地同步播放。

### 决定

1. 新增应用级 `ListenTogetherManager`（YanApplication 持有）。`ListenTogetherUiState` 包含
   房间列表 loading/loaded/error/total/ended/notice/page/roomsHasMore、创建/加入/离开中、
   activeRoom、roomLoading、members/membersLoading、remotePlayback/listVersion、syncing、
   sessionError 与 message。`onSession(userId)` 在切换账号时取消所有任务、停止定时器并
   清空状态；YanApplication 的 `auth.onSessionChanged` 也调用它，离开页面后退出/切换账号
   仍会立即停止轮询。
2. 房间列表：`loadRooms` 加载第 1 页 20 条并按 `roomsTotal/roomsEnded` 维护 hasMore；
   `loadMoreRooms` 翻页并按 room id 去重追加。创建/加入/离开进行中禁用界面动作（状态机也
   拒绝并发）。
3. 创建：校验登录、名称、非空音频引用；用当前播放队列的在线歌曲（`audioRefsFromTracks`，
   最多 30 首）初始化。先以空 groupid 查询 `status`，若已有未结束会话则恢复该房间；否则
   create → initialize → 加载详情（失败时用 roomId/名称/本人临时构造并继续）→ 进入会话。
   私密房间由 UI 选择 2–20 人上限，公开房间不带 capacity。
4. 加入：列表点击或输入房间号。先查询 `status`：已有其他会话则恢复当前房间；已是目标房间
   则直接进入；否则按 ID 先取详情再 join。join 返回 20006 时再次查 status，若存在会话则
   恢复并进入，避免把竞态当成永久失败。进入会话后立即取详情、成员与 `sync_player`。
5. 会话刷新：`refreshSessionInternal` 首次/手动/每 3 次轮询取详情与成员并取同步状态；
   5s 轮询的其余 tick 只取 `sync_player`（对应桌面 FAST_POLL 5s、SLOW_POLL 15s 语义）；
   55s 心跳单独协程。成功清除 sessionError；网络/服务错误保留会话并显示可重试错误；
   20005/55006、消息含房间不存在/已解散/群组已解散时清理本地会话；51002/20018 走既有
   登录失效流程。后台/回前台由页面 Lifecycle ON_STOP/ON_START 调 `setScreenActive`：
   ON_STOP 只停止定时器不离开房间，ON_START 重新注册设备、启动定时器并刷新；离开页面组合
   也停止定时器但保留 activeRoom，再次进入恢复。
6. 离开/房主结束：`leaveRoom`/`dismissRoom` 调用协议后清理 activeRoom/成员/远端状态并
   显示消息；失败保留会话并显示错误（房间已解散则按清理处理）。`clearErrors` 重置错误。
7. 新增 `ListenTogetherScreen`：
   - 未登录显示“登录后一起听”与去登录；登录后显示房间列表、说明、输入房间号加入、创建入口、
     错误/重试/消息、房间卡片（名称、房主、人数、当前歌曲、公告、标签）与加载更多；
   - 创建弹窗：房间名（≤40 字）、公开/私密（私密可调 2–20 人）、当前队列可用歌曲数；
     队列为空显示无法创建；关闭时说明当前仅支持房间/成员/远端状态，不含本地同步；
   - 会话页：房间卡（名称、房主、人数、房间号、复制房间号、公告、房间歌曲、房主标记）、
     消息/错误、远端播放状态卡（播放/暂停、秒数进度、曲目标识、只读说明）、刷新/离开/
     结束按钮、成员列表（首字头像、昵称、学习中/围观中/成员）与未接入项说明。
   - 我的乐库按桌面分区顺序在“我的云盘”后加入“一起听”入口；YanApplication/
     MusicActivity/MusicApp/RegularShell 传递 ListenTogetherManager。LibraryHub 文档顺序更新。
8. 新增测试：`audioRefsFromTracks` 仅取在线且 hash 非空歌曲、保留 mixSongId/上限，及
   `isOwner` 判断；协议层 8 例保持。完整单测 159 例通过、Debug 构建成功。

### 结果与限制

- 当前可用流程：查看众乐房列表、按房间号或列表加入、用当前队列创建房间、查看房间/成员/
  远端播放快照、手动刷新、5s/15s 轮询、55s 心跳、复制房间号、离开/房主结束、会话恢复
  及离开页面/后台时停止轮询。**仍未接入本地播放器**：房间歌曲（genting 授权源）不播放、
  不切歌、不控制播放进度/模式/暂停，界面明确只读；直接点击加入不会开始出声。
- **未实现**：房间歌单/最近队列（music_fetch_list/music_recent_list）、点歌队列与
  点歌/移除、聊天消息与发送、频道搜索/发现、房间历史/我的房间、自习室（roomType=1）、
  成员管理/聊天开关、房主与成员权限细节、房间密码/邀请链接（仅房间号复制）、房间列表
  搜索/筛选、后台常驻会话（离开页面/ON_STOP 后停轮询，回前台恢复）、断网退避重试、
  播放器事件回传（play/pause/seek/mode/switch）与队列版本同步、房间专用源播放授权接入
  PlaybackManager。
- 房间列表/详情字段来自合成夹具与桌面映射；真实账号/上游未验证。创建房间会真实调用
  上游并可能被风控/频率/容量/隐私规则拒绝，错误按上游文案或错误码显示。无真实账号测试。
- **未在 WSA 真机验证**（窗口仍被外部占用）：页面布局、创建弹窗、复制房间号、成员列表、
  生命周期与轮询行为、错误/空态均未目视/交互检查；`LocalLifecycleOwner` 使用了 Compose
  的兼容 API（有弃用警告，行为正常）。不改变版本号，v0.7.0 保持。

## ADR-036：KRC 逐字时间与当前行卡拉 OK 逐字着色（2026-12-31，实施中）

### 背景

桌面 `LyricScroller.vue` 从 KRC 的 `<offset,duration,flags>text` 标签解析每个字符的时间并做
逐字已播/未播着色（活动行使用已播/未播颜色，未到达字符为未播色）。Android 此前 KRC 解析
只保留行级时间并直接剥离所有 `<...>` 标签，播放页只有整行高亮。本轮实现 KRC 逐字时间、
缓存与播放页的当前行逐字着色。

### 决定

1. 新增 `LyricChar(startMs, durationMs, text)`，`LyricLine` 新增 `characters: List<LyricChar>`
   （默认空列表，旧构造保持兼容）。
2. `LyricParser.parseKrc` 新增字符段解析：正则 `<(\d+),(\d+),(\d+)>([^<]*)`，`startMs = 行起始
   + 标签 offset`，duration 保留；文本按实体解码；单行字符累计最多 2000 字符；主行文本仍
   先移除标签/解码并 `trim().take(2000)`。**只有字符文本拼接结果与最终行文本完全一致时才
   保留 `characters`**，否则放弃逐字时间只显示行文本，避免把错位字符贴到别的歌词上。
   无标签/普通 LRC 的 `characters` 为空；纯音乐、空行、翻译/音译合并逻辑保持 ADR-032 语义。
3. `LyricCache` 格式升到 3：每行新增 `ch` 数组，元素 `{t:startMs, d:durationMs, x:text}`；
   读取限制每行最多 2000 个字符元素、文本长度不超过 2000，旧版本缓存作废重新请求。解析
   → 缓存 → 读取往返测试加入字符时间。
4. 播放页 `LyricWindow`：仅当前高亮行且 `characters` 拼接与行文本一致时，用 Compose
   `AnnotatedString` + 每个字符一个 `SpanStyle` 着色——`state.positionMs >= char.startMs`
   用已播色，否则用未播色（保留该行距离 alpha）；行内未到达字符因此显示为未播色，已到达
   （含正在持续的）显示为已播色。非活动行、无字符时间行、字符与文本不一致行继续按整行
   已播/未播色与距离 alpha 渲染；翻译/音译行、字号、字重、字体、颜色设置与过滤逻辑不变。
   当前行文本与状态位置每帧驱动重组，seek 后立即按新位置重新着色；播放页在后台/离开时
   不改变。
5. 更新 KRC 解析/翻译/音译/缓存测试（字符标签现在保留时间），新增 1 例逐字解析测试
   （每字起始/时长、实体解码、普通 LRC 无字符时间、标签前有普通文本时放弃逐字时间）；
   完整单测 160 例通过、Debug 构建成功。

### 结果与限制

- 当前行现在按每个字符的开始时刻切换已播/未播颜色（二元切换），**没有**字符内部的平滑
  渐变填充、逐字动画缓动或逐字翻译/音译时间（桌面 `romanizedCharacters`/
  `translatedCharacters` 未实现）；只有 KRC 才有字符时间，普通 LRC 仍整行着色。
- 忽略 KRC 标签第三段 flags 与行 duration；字符 `durationMs` 仅保存用于后续可能的动画，
  当前渲染不读取。字符文本超过 2000 或标签与行文本不一致时放弃逐字时间（安全回退），
  不尝试修复错位；标签前存在普通文本会触发该回退。
- 只对播放页当前高亮行做逐字着色；非活动行始终整行未播色；迷你播放器/通知/桌面歌词无
  逐字显示；缓存 v3 升级会让旧歌词缓存失效一次。KRC 逐字格式来自合成夹具与桌面解析约定，
  未用真实账号/歌曲核对。
- **未在 WSA 真机验证**（窗口仍被外部占用）：逐字颜色切换、字体/字号缩放、过滤/颜色组合、
  seek 与窄屏换行表现均未目视检查。不改变版本号，v0.7.0 保持。

## ADR-037：一起听房间歌单解析与查看（2026-12-31，实施中；本地音频同步仍未接入）

### 背景

ADR-034/035 有房间协议、状态机与只读远端播放状态，但没有房间歌单；桌面端通过
`music_fetch_list` / `music_sync_player` 的 `song_info`，由 `mapListenTogetherSong`/
`mapListenTogetherSongList` 合并嵌套字段为歌曲并生成房间源曲目。Android 本轮先实现房间
歌单解析、客户端接口、Manager 状态与界面展示，不实现播放器控制或自动同步。

### 决定

1. 新增 `ListenTogetherSong(track, roomHash, roomMixSongId)`，`ListenTogetherSyncResult`
   新增 `songs` 列表。`ListenTogetherProtocol.parseSongList/parseSong`：
   - 递归查找歌单数组（优先 songs/song_list/audios/audio_list/music_list/list/song_info/info，
     数组需含至少一个带 hash/file_hash/audio_hash/original_hash/genting_hash 的对象），
     递归深度上限 5；
   - 合并 album_info/audio/audio_info/song_info/base 与顶层字段（顶层优先）；
   - 标准 `hash` 小写（与 Android 其他曲目一致）；房间播放 hash 取
     `original_hash/genting_hash/originalHash` 并**保留原始大小写**，缺失时回退标准 hash；
     `mixSongId` 兼容 mixsongid/mixSongId/mix_song_id/album_audio_id/albumAudioId/
     original_album_audio_id/genting_album_audio_id/audio_id；
   - title 兼容 songname/song_name/title/ori_audio_name/audio_name/filename/name（缺失为
     “房间歌曲”，截断 200 字）；artist 优先 authors[].author_name/name，过滤“一起听”/
     “未知歌手”后回退“未知歌手”；读取 album_name/albumName/album/albumname；cover 兼容
     img/cover/cover_url/coverUrl/album_img/album_sizable_cover/sizable_cover/cover_pic/
     union_cover/pic，`{size}`→400 并 cleanCoverUrl；
   - 时长 duration/timelength/time_length：≤10000 视为秒×1000，>10000 视为毫秒；
   - 生成 `Track(id = "room:<roomId>:<mixSongId>:<roomHash>", hash = 标准hash,
     albumAudioId = mixSongId, albumId, coverUrl, title/artist/album/durationMs)`；
     无任何可用 hash 的条目跳过；歌单按 roomHash 小写去重。
2. `KugouClient.listenTogetherPlaylist`：POST `/youth/v1/genting/music_fetch_list`
   （query roomid；body pagesize 默认 50，可选 cursor audio{hash,mixsongid}），Android 签名、
   room gone/登录失效/错误码处理复用 `ensureListenTogetherSuccess`；返回
   `List<ListenTogetherSong>`。`listenTogetherSyncPlayer` 现在同时解析同步窗口中的歌曲
   放进 `SyncResult.songs`。
3. `ListenTogetherManager` 新增状态 `roomSongs/playlistLoading/playlistError`：
   - 进入房间清空歌单并设为加载中；每次同步成功后，若房间歌单为空先用同步窗口歌曲临时
     填充，再按“首次进入或 listVersion 变化（或 15s 摘要刷新且歌单仍为空）”拉取歌单第一页
     50 首；歌单加载失败不清空房间/成员/远端状态（房间已解散或登录失效仍清会话），只显示
     playlistError 并可手动刷新；刷新摘要错误时同步关闭 playlistLoading；清理会话重置歌单。
   - 歌单请求失败时不会伪造歌曲；再次刷新摘要会重试；列表版本变化会重新加载歌单。
4. `ListenTogetherScreen` 会话页新增“房间歌单”区：显示加载中/已加载数量（第一页最多
   50 首）/空态/错误（刷新按钮），每行只读展示标题、歌手与专辑，不提供播放按钮（本地
   音频同步尚未接入，避免假控制）；页首/页尾/创建弹窗说明同步更新为“歌单可查看，本地
   播放同步/聊天/点歌仍未接入”。修正“房间歌单”和“房间成员”区块使用相同 LazyColumn key
   的问题（分别使用 togetherPlaylistTitle / togetherMembersTitle）。
5. 新增测试 1 例：嵌套/扁平歌曲映射、标准 hash 小写与 roomHash 保留大小写、mixSongId、
   时长秒/毫秒、封面 `{size}`→400、room 曲目 id 编码、重复 roomHash 去重、无 hash 跳过、
   同步窗口 song_info 解析。完整单测 161 例通过、Debug 构建成功。

### 结果与限制

- 用户现在可在会话页查看房间歌单第一页（最多 50 首）的标题/歌手/专辑；仍**不能在本机播放
  房间歌曲、自动切歌或同步进度/暂停状态**。`room:` 仅作为曲目 id 编码保留，`KugouClient.resolve`
  尚未识别该前缀，`music_reqcmd` 授权播放地址、genting 私有源处理、PlaybackManager 队列/
  自动同步/控制回传均未接入。
- **未实现**：歌单分页/加载更多/最近队列、点歌/移除队列、聊天、发现/频道搜索、房间历史、
  自习室、成员管理；歌曲映射为简化版，不做桌面 `mapTopSong`/KMR 元数据补全、文件名
  “歌手 - 歌名”拆分、`canplay/genting` 字段判断与私有加密源检测；标题/歌手 200 字截断；
  时长仅按 >10000 判断秒/毫秒（边界值可能与桌面不同）；仅第一页且当前只在首次/版本变化/
  15s 空歌单重试时加载。
- 真实上游 `music_fetch_list` / 同步响应字段未用真实账号验证（仅合成夹具）；WSA 真机与
  页面/歌单长列表/加载更多视觉未验证。未在 WSA 验证（窗口仍被外部占用）；不改变版本号，
  v0.7.0 发布物保持不变。

## ADR-038：一起听房间歌曲取链与本机手动播放（2026-12-31，实施中；自动同步未接入）

### 背景

ADR-037 能解析和展示房间歌单，但不能播放。桌面端对房间歌曲使用单独的
`music_reqcmd`（`/youth/v1/genting/music_reqcmd`）授权播放地址接口，并以
`originalHash`（genting hash）作为房间播放 hash；普通 `/song_url` 不适用于 genting 授权源。
本轮把 `room:` 源接入 Android 取链并允许用户从房间歌单手动本机播放，不实现自动跟随或
控制回传。

### 决定

1. `ListenTogetherProtocol` 新增 `ListenTogetherRoomSource(roomId, mixSongId, roomHash)`、
   `roomSourceFromTrackId`（解析 `room:<roomId>:<mix>:<hash>`，roomId/hash 为空、非 room 前缀返回
   null）、`isPrivateKugouAudioUrl`（路径去掉 query/fragment 后判断 .kgs/.kgm/.kgma/.kgg/.vpr，
   大小写不敏感）。
2. `KugouClient.resolve` 在云盘/普通歌曲分支前识别 `room:` 曲目：
   - 要求设备已注册（`dfid`）、已登录会话，否则抛出明确的不可用错误；不回退普通取链、
     不匿名绕过权益；
   - 调用 `listenTogetherPlaybackUrl(device, session, roomId, ListenTogetherAudioRef(roomHash,
     mixSongId))`（即 `music_reqcmd`，query page_id/ppage_id、body userid/token/roomid/audio）；
   - 地址为空由协议方法报错；地址为 KGS/KGM/KGMA/KGG/VPR 私有加密源时抛“房间歌曲返回了私有
     加密音源，移动端暂不支持播放”，不把它交给 libmpv；
   - 真实地址按扩展名近似音质（flac→无损，其余标准）、bitRate=0、contentType 按扩展名，
     `isTrialHint=false`，形式与云盘源一致。
3. `ListenTogetherManager` 构造新增可选 `playback: PlaybackManager?`（YanApplication 传入
   应用级播放器）；新增 `playRoomSong(song)`：仅当播放器可用且歌曲在当前已加载房间歌单
   时，以整个 `roomSongs.map { track }` 作为本机队列、从该曲目索引调用
   `playback.playQueue`，并提示“已在本机播放房间歌曲（不参与房间同步）”；找不到返回，
   播放器缺失显示错误。**不改变房间远端状态、不调用 switch_song/player_operation**。
4. `ListenTogetherScreen` 房间歌单每行新增“本机播放”按钮（当前本机曲目显示“当前本机曲目”
   不再重复播放），并明确说明：只在本机从该曲目开头播放已加载歌单、不跟随房间进度、不回传
   播放/暂停/进度/切歌，房间播放状态卡仍为只读。页首/页尾/创建弹窗文案同步为“歌单可手动
   本机播放（不参与同步），自动同步/控制回传/聊天/点歌未接入”。
5. 新增测试 1 例：room 曲目 id 编码/解析往返、非法 id 返回 null、私有源扩展名拒绝与非私有
   扩展名通过。完整单测 162 例通过、Debug 构建成功。

### 结果与限制

- 现在从房间歌单点击“本机播放”可通过房间授权源在本机取出真实地址并交给 PlaybackManager
  播放（若上游返回可播放的 http(s) 音频 URL）。这仍是**手动试听**：从歌曲开头播放整份
  已加载歌单（第一页最多 50 首），不会按房间远端进度 seek、不会跟随远端暂停/播放/切歌、
  不会把本机操作回传房间；房间播放状态仍只读。自动“跟随房间播放”与房间控制未实现。
- 手动播放会占用本机播放器队列；之后用户切歌/暂停/seek 只影响本机，不会改变房间状态，
  可能与其他成员听到的内容不一致。没有房间模式下的 PlayerScreen 控制拦截或防回路逻辑。
- 取链使用房间歌单第一页 50 首；无自动队列续页；room 源不支持音质选择（按 URL 扩展名
  近似，无 320/FLAC 选择、bitRate=0）；私有源直接拒绝，不做 KGS/KGM 解密或回退；未用真实
  账号/上游验证 `music_reqcmd` 的响应与可播放性；没有 WSA/真机验证。
- 仍未实现：自动同步（远端→本机）、控制回传（本机→房间）、播放器事件防抖/grace、歌单
  分页/最近队列、点歌/聊天/发现/频道搜索/房间历史/自习室、成员管理；未改变桌面完整
  元数据補全与文件名拆分、canplay/genting 判断的简化差异。不改变版本号，v0.7.0 保持。

## ADR-039：一起听跟随房间播放（远端→本机自动同步）（2026-12-31，实施中；本机→房间未接入）

### 背景

ADR-038 能把房间歌曲在本机手动播放，但不跟随房间进度，无法作为一起听听众端使用。
桌面端会以房间远端快照定期同步本机播放器（切歌、暂停/播放、seek），并把本机操作回传房间。
本轮实现**远端→本机**的跟随播放，仍不实现本机→房间控制回传，避免假控制与复杂防回路。

### 决定

1. `PlaybackManager.playQueue` 新增可选参数 `startPositionMs: Long = 0L`（现有调用默认 0，
   行为不变）：状态 `positionMs` 初值使用该位置，并传给 `loadCurrent(startPositionMs,...)`，
   使远端播放中的房间歌曲能从估算进度起播。
2. `ListenTogetherProtocol.expectedRemotePositionMs(playback, nowMs)`：远端播放时在快照秒数
   基础上补 `nowMs - updatedAtMs`（不小于 0），暂停时不补；返回非负毫秒。用于与本地
   positionMs 比较/起播。
3. `ListenTogetherManager` 新增 `followRoomPlayback`（进入房间默认 true，账号切换清空重置）
   与 `setFollowRoomPlayback(enabled)`。每次同步/歌单加载成功后调用 `applyRemotePlayback`：
   - 仅当跟随开启、未在离开、播放器可用、远端快照存在、房间歌单非空且找到匹配歌曲
     （roomHash 忽略大小写 / 标准 hash / mixSongId）时行动；找不到（例如远端歌曲不在第一页
     50 首）则不切换并等待下次刷新。
   - 远端 `playing=true` 且本机当前不是该房间曲目：以 `roomSongs.map { track }` 为本机队列、
     从该索引调用 `playQueue(..., startPositionMs = expectedMs)`。
   - 远端 `playing=false` 且本机当前不是该曲目：若本机正在播放/缓冲则暂停本机，不切换曲目；
     待远端恢复播放时再切到正确曲目。
   - 本机已是该曲目：远端播放且本机暂停/未缓冲时 `togglePlayback()` 恢复；远端暂停且本机
     播放/缓冲时 `pauseForSystem()`；位置与估算值差超过 3s（`SYNC_DRIFT_TOLERANCE_MS=3000`）
     且非缓冲时 `seekToMs(expected)`；缓冲期间不 seek，等待下一轮。
   - 本方法只读房间快照并写本机播放器，不调用 switch_song/player_operation，不向房间回传。
4. `playRoomSong`（手动本机播放）会关闭跟随（`followRoomPlayback=false`），避免手动选择后
   被下一轮房间同步覆盖；消息更新为已关闭跟随。`setFollowRoomPlayback(true)` 会立即用当前
   远端快照尝试应用一次。
5. `ListenTogetherScreen` 会话页新增“跟随房间播放”开关与说明：开启后本机自动切歌/暂停/调整
   进度，本机控制不回传房间且可能被下一次同步覆盖；关闭后可手动本机播放。播放状态卡文案按
   跟随开关切换；页首/页尾/创建弹窗说明更新为“手动播放或跟随远端；本机控制回传未接入”。
6. 新增测试 1 例：播放中按 elapsed 递增、暂停不递增、快照时间在未来时 elapsed 不小于 0、
   负位置收敛为 0。全量单测 163 例通过（其中 JournalStoreTest 为既有无改动异步用例，首次
   全量偶发 setMood 时序失败、单跑及全量复跑均通过），Debug 构建成功。

### 结果与限制

- 开启跟随后，房间远端的播放/暂停/切歌/进度会应用到本机：远端播放时本机从远端估算位置
  起播，暂停时本机暂停，漂移 >3s 时 seek。仍**不支持本机→房间回传**：PlayerScreen 的
  播放/暂停/seek/切歌不会改变房间；跟随开启时本机控制可能在下一次 5s 同步被覆盖。
- 没有房间侧控制 UI（播放/暂停/下一首/播放模式/切歌按钮）与所有权/成员权限区分；用户只能
  通过其他端或（未实现的）房间控制来改变房间状态；本机手动“本机播放”会关闭跟随，适合
  单独试听，不参与一起听。
- 远端→本机同步依赖 5s 轮询：切换/暂停/seek 有最高约 5s 延迟；起播位置为估算值，未补偿
  网络延迟/播放器准备耗时；缓冲中不 seek；远端暂停且曲目不同时只暂停旧曲目不切换；远端
  歌曲不在第一页 50 首时不匹配；歌单失败时仅能用同步窗口歌曲兜底。无播放器事件回传/
  防抖/grace，也无房主控制宽限期。
- 真实上游 `music_reqcmd`/同步响应、房间源播放及音频同步仍**未用真实账号/设备验证**；
  房间授权源可能返回私有 KGS 等被拒绝。WSA 窗口仍被外部占用，未做真机/目视验证。
  未改变版本号，v0.7.0 发布物保持不变。

## ADR-040：一起听房主会话页控制（播放/暂停/切歌/±10秒）（2026-12-31，实施中）

### 背景

ADR-039 已把房间远端状态应用到本机，但 Android 端无法改变房间状态：会话页只有刷新与
离开/结束，房主在手机上无法播放/暂停、切歌或调整房间进度。桌面端通过
`player_operation`（action=1 播放模式、2 进度、3 暂停/播放）与 `switch_song` 控制房间。
本轮在会话页提供房主控制，并复用现有乐观远端状态 + 跟随逻辑应用到本机。

### 决定

1. `ListenTogetherProtocol.adjacentSongIndex(currentIndex, size, forward)`：歌单非空时循环
   取上一首/下一首；当前索引未知时下一首从 0、上一首从末尾；空歌单返回 -1。
2. `ListenTogetherManager` 新增 `controlling` 状态与 `controlJob`（在 `stopTimers` 中取消并
   复位 controlling，避免后台/停定时器后永久“正在提交”）。新增：
   - `toggleRoomPlayback()`：基于当前远端快照取反播放状态，调用
     `listenTogetherPlayerOperation(action=3, playing=target)`（协议转成 pause "1"/"2"）；
   - `roomNextSong()`/`roomPreviousSong()`：用 adjacentSongIndex 从已加载歌单取目标，
     调用 `listenTogetherSwitchSong(roomId, audio{roomHash,mixSongId}, listVersion=当前
     listVersion, isAuto=false)`；
   - `seekRoomBy(deltaSeconds)`：以 `expectedRemotePositionMs` 的当前估算位置加 delta
     （不低于 0），调用 `playerOperation(action=2, progressSeconds=target)`；
   - 统一 `launchRoomControl`：要求登录会话、activeRoom 与远端快照，单选互斥
     （controlling/leaving 时忽略）；发起前清 error/message，成功后**乐观更新**
     remotePlayback（播放/暂停更新 playing 与 elapsed 后的 positionSeconds；切歌把 hash/
     mixSongId 设为目标、位置 0、playing=true；seek 更新 positionSeconds 与时间戳），
     设置成功消息并调用 `applyRemotePlayback` 让跟随模式下的本机立即响应；失败保留旧状态、
     显示真实错误；51002/20018 按登录失效、房间不存在/解散清理会话。
3. `ListenTogetherScreen` 会话页新增“房间控制”卡片：
   - 仅当 `ListenTogetherProtocol.isOwner(room, userId)` 时显示“上一首 / 播放房间或暂停房间 /
     下一首”和“后退 10 秒 / 前进 10 秒”按钮；提交中显示“正在提交房间控制…”，离开中/无远端
     快照显示对应提示；
   - 非房主显示“只有房主可以控制房间播放；你可以跟随房间或手动本机播放歌单”；
   - 卡片底部明确“这里通过房间播放器操作/切歌接口发给房间；本机 PlayerScreen 的
     播放/暂停/seek/切歌仍不会回传房间”。页面首尾说明同步更新。
4. 新增测试 1 例：相邻索引循环、当前未知时下一首从 0/上一首从末尾、越界/空歌单处理。
   完整单测 164 例通过、Debug 构建成功。

### 结果与限制

- 房主现在可在会话页真实控制房间播放/暂停、切歌、±10 秒进度；其他跟随者的 Android 会
  在下一轮同步（或控制成功后的乐观更新仅作用于发起者本机）学习新状态。控制请求成功后会
  乐观更新本地远端快照，服务器若稍后才生效，下一次 5s 同步可能短暂回退再由后续同步纠正。
- **仍未实现**：本机 PlayerScreen 的播放/暂停/seek/切歌回传房间（防回路/grace 未做），
  用户必须回到“一起听”会话页才能控制房间；未提供房间侧播放模式循环、拖动进度条/自定义
  秒数、点歌、聊天；非房主仅通过服务端拒绝，没有额外的角色权限校验；切歌仅在已加载的第一页
  歌单（最多 50 首）中循环，未知歌曲时下一首从 0/上一首从末尾；没有操作序列号、重试或
  失败回滚（失败保持旧远端快照）；控制请求在后台/离开页面时会被取消，服务器是否已生效
  只能靠后续同步确认。
- 真实账号/上游 `music_player_opr`/`music_sw` 响应与房间权限未验证；WSA 真机/按钮布局/错误
  与乐观状态未目视验证。未改变版本号，v0.7.0 发布物保持不变。

## ADR-041：系统“减少动画”支持（prefers-reduced-motion 的 Android 对应）（2026-12-31，实施中）

### 背景

桌面端没有单独的“减少动画”设置项，而是响应 CSS/`matchMedia('(prefers-reduced-motion: reduce)')`
（加载骨架、忙碌覆盖、歌词滚动/桌面歌词、一起听页面等）。Android 没有等价的媒体查询；
系统“移除动画”通过 `Settings.Global.ANIMATOR_DURATION_SCALE`（以及
`TRANSITION_ANIMATION_SCALE`）为 0 体现。此前 Android 的界面动画、骨架闪烁与歌词雾状背景
持续动画不感知该偏好。本轮补齐主流动画的系统级减少动画处理，不新增应用内开关。

### 决定

1. 新增 `MotionSettings`：`isReduced(animatorDurationScale, transitionAnimationScale)` 仅在
   任一缩放为有限值且 ≤0.01 时返回 true（半速/1x 不视为减少动画，NaN/Infinity 不误判为
   减少）；`systemReduceMotion(context)` 读取两个 Settings.Global 浮点值（读取异常回退 1f）。
   提供 `LocalReduceMotion` 组合局部（默认 false），由 `MusicActivity` 依据
   `PlaybackManager.reducedMotion` 注入整个 MusicApp。
2. `PlaybackManager` 新增 `reducedMotion: StateFlow<Boolean>`：初始化读取系统设置；已有
   `refreshSystemTheme()`（Activity onResume 调用）同时重新读取并更新，主题与减少动画共用一个
   系统刷新入口。
3. 应用动画：
   - `MusicApp` 的播放页路由 `AnimatedContent` 淡入淡出、底部页签 `Crossfade`、迷你播放条
     `AnimatedVisibility` 的滑入/淡入/滑出/淡出在减少动画时使用 0ms tween（保留状态切换与
     布局，不做位移动画）；
   - `PlayerScreen` 队列浮层 `AnimatedVisibility` 的淡入淡出同样改为 0ms；
   - `ShimmerBox` 在减少动画时不创建 `rememberInfiniteTransition`，使用静态 alpha=0.5；
   - `ImmersiveBackdrop` 在减少动画时不启用歌词页封面的流体律动（仍显示静态模糊封面；
     即使背景律动设置开启也不持续重绘）；同一设置下仍可手动播放等。
4. 测试：新增 `MotionSettingsTest`（0/0、0/1、1/0、0.5、NaN、Infinity 判定）与
   `SystemReduceMotionTest`（Robolectric 写入 Settings.Global 验证 animator/transition 为 0
   时返回 true、0.5 半速为 false，并在 finally 恢复原值）。完整单测 166 例通过、Debug
   构建成功。

### 结果与限制

- 减少动画由 Android 系统设置控制（无应用内假开关）；系统设置为 0 后，主路由/页签/迷你
  播放条/队列浮层立即变为 0ms 过渡，骨架不再闪烁，歌词背景律动停止（回退静态模糊封面）。
  设置改变在 Activity onResume 调用 `refreshSystemTheme()` 时生效；应用运行中在系统设置里
  修改但未回到前台时不会即时刷新。
- **未覆盖**：Compose/Material 内部涟漪/内置过渡、系统窗口/Activity 过渡（由系统处理）、
  歌词逐字颜色切换（本身不是动画/渐变）、其他未被列出的自定义动效、系统“移除动画”的
  window_animation_scale 未读取；半速(0.5x)系统动画仍按正常时长/不缩短处理（保持与
  desktop 二值 reduced-motion 语义对齐）。没有逐动画 token/时长配置。
- 未在 WSA 或实体设备验证：Settings.Global 读取（Robolectric 合成值已验证纯读取逻辑）、
  UI 动画是否完全停止、骨架静态显示与歌词律动回退未做真机/目视检查。WSA 窗口仍被外部
  占用；不改变版本号，v0.7.0 发布物保持不变。

## ADR-042：本机播放控制回传一起听房间（2027-01-01，实施中）

### 背景

ADR-039/040 已实现远端 → 本机自动跟随与房主会话页控制，但本机播放页/通知/迷你播放条的
播放、暂停、拖动进度、上一首/下一首、队列点击切歌仍只影响本机；跟随开启时这些操作会
被下一次 5s 轮询的旧快照覆盖，也不改变房间状态。桌面端在房间内会把本机控制回传房间。

### 决定

1. `PlaybackManager` 新增用户入口 `userPlay/userPause/userTogglePlayback/userSeekToFraction/
   userNext/userPrevious/userPlayAt` 与 `onLocalUserAction` 监听；`LocalPlaybackAction(kind,
   trackId, positionMs)` 区分 PLAY/PAUSE/SEEK/SWITCH。上一首/下一首回到同一首（单曲队列、
   从头重播）按 SEEK 处理。内部同步、自动续播、失败重试、焦点恢复仍直接调用
   `togglePlayback/pauseForSystem/resumeForSystem/seekToMs/playQueue`，不会触发监听。
2. `PlayerScreen`、迷你播放条、`PlaybackService` 通知动作、`PersonalFmController` 改用
   user* 入口；`PlaybackManager` 原非 user 方法保持不变供内部与远端同步使用。
3. `ListenTogetherProtocol.localForwardFor(action, roomId, songs, listVersion)`：仅当曲目是
   `room:<roomId>:...` 且在当前已加载歌单中时返回映射：
   PLAY/PAUSE → `player_operation(action=3)`；SEEK → `player_operation(action=2)`；
   SWITCH → `switch_song(listVersion, isAuto=false)`；否则返回 null（不回传）。
4. `ListenTogetherManager` 在 init 订阅 `playback.onLocalUserAction`：仅在跟随开启、房间
   活跃、远端快照存在时回传；成功后乐观更新远端快照（播放/暂停、进度或切歌目标）并显示
   提示，同时开启 `LOCAL_GRACE_MS=6000` 保护窗口：窗口内 `applyRemotePlayback` 跳过，
   防止在途旧轮询覆盖刚发出的本机操作；失败时立即结束保护窗口并给出错误，以房间状态为准；
   登录失效/房间解散清理会话。房主会话页控制成功时清零保护窗口再应用。
5. 播放模式切换不回传（协议层未提供动作码）；关闭跟随或手动“本机播放”后不回传；
   播放非房间曲目（普通搜索/榜单队列）不转发。房间页文案更新为“跟随开启时本机对房间
   歌曲的播放/暂停/拖动进度/上一首/下一首/队列切歌回传房间，非房间曲目与关闭跟随后不回传”。

### 测试与结果

- 新增 `ListenTogetherProtocolTest.localForwardMapsUserControlsOnlyForCurrentRoomSongs`：
  PLAY/PAUSE/SEEK（含负数归零）/SWITCH 映射，以及其他房间、非房间曲目、null、空歌单、
  空 roomId 均返回 null。完整单测 167 例通过、Debug 构建成功。

### 结果与限制

- 跟随开启且正在播放房间曲目时，本机播放/暂停、拖动进度、上一首/下一首与队列点击切歌
  会发送给房间并更新本机看到的房间状态；6 秒内的在途旧快照不会回滚本机操作。
- **未完成/限制**：播放模式不回传；跟随关闭与手动本机播放不回传；从其他页面 playQueue
  切到非房间队列不回传（也不会关闭跟随，可能被下一次远端快照切回房间曲目）；远端 snapshots
  的 `positionSeconds` 只有秒级精度，乐观更新后的进度与服务器可能存在 <1s 偏差；多端并发
  控制、服务端拒绝/回退后的状态收敛、非房主回传的权限判定依赖服务端；真实账号/上游
  `player_operation`/`switch_song` 未验证；WSA 真机交互未验证（窗口仍被外部占用）。

## ADR-043：一起听房间聊天（2027-01-01，实施中）

### 背景

一起听已有房间/成员/歌单/远端同步/本机回传，但聊天仍未接入，房间页无消息区。桌面
`listen_together_chat.js` 使用网关 `/rmservice/v1/group/chat`（发送）与 `/rmservice/v1/group/msg_history`
（历史），前端 `mapListenTogetherMessageList`/`getSystemMessageText` 把 `msgtype=801` 视为聊天、
其余按系统事件文案映射（进出房、切歌、点歌、开关聊天等）。

### 决定

1. `ListenTogetherProtocol` 新增 `ListenTogetherMessage` 模型、`CHAT_SEND`/`CHAT_HISTORY` 常量、
   `MAX_CHAT_LENGTH=200`、`chatSendBody`（authFields + biz=1009 + groupid + message{msgtype:801,
   nickname, img, alert}）与 `chatHistoryBody`（maxid 默认 0，pagesize 1..100）。
2. `parseMessageList` 按桌面语义解析：兼容 `data.list` 等嵌套与扁平记录、`message/msg/content`
   字符串或对象；聊天正文优先 `alert`，系统消息先取 `alert/content/text` 再按桌面
   `getSystemMessageText` 映射 2001–2010/810/820/821/830/3001–3005/4001–4005/5100 与默认 flag 文案；
   缺正文跳过，时间戳秒级自动 ×1000，按时间升序，id 缺省为 `userId:sentAtMs:text`。
3. `KugouClient.listenTogetherChatSend`（空文本直接拒绝）与 `listenTogetherChatHistory`；均走
   Android 签名 POST 网关并复用一起听错误判定（51002/20018 视为登录失效）。
4. `ListenTogetherUiState` 新增 `messages/messagesLoading/messagesError/sendingMessage`；
   `ListenTogetherManager.sendMessage(text)` 校验房间 `allowChat`、发送中互斥、截断 200 字，
   成功后立即重拉历史；`refreshMessages()` 手动刷新；每次 `refreshSessionInternal` 同步后
   调用 `loadMessagesInternal` 合并去重（按 id）并按时间排序，最多保留 200 条；进房清空、
   离开/解散/切换账号清空；登录失效/房间解散沿用统一清理。
5. `ListenTogetherScreen` 会话页新增“房间聊天”卡片：最近 60 条消息（系统消息居中灰色、
   聊天显示昵称/时间/正文），输入框 200 字上限与占位、发送按钮（发送中禁用）、无消息/加载
   提示、错误文本；房主关闭聊天时显示提示且不提供输入。首页说明、创建弹窗与页尾说明更新为
   “聊天已接入、点歌尚未接入”。

### 测试与结果

- 新增 `ListenTogetherProtocolTest.chatBodiesTrimCapAndDefaultFields` 与
  `messageListParsesChatAndSystemEventsInTimeOrder`（覆盖发送/历史 body 截断与默认值、嵌套与
  扁平解析、系统消息映射、秒/毫秒时间戳、缺正文跳过、开关聊天 821 与空载荷）。完整单测
  169 例通过、Debug 构建成功。

### 结果与限制

- 跟随/聊天均随 5 秒轮询刷新；发送成功后立即重拉一次历史。聊天为纯文本，最多 200 字；
  不支持图片/表情/撤回/历史翻页（每次取最新 50 条，合并保留 200 条）。
- **尚未完成/未验证**：真实账号与上游 `/rmservice/v1/group/chat`、`msg_history` 响应字段与权限
  （如被封禁/关闭聊天时错误码）未验证；房主修改聊天开关（`update_chat`）未实现；点歌、
  最近队列、房间历史未实现；消息无本地缓存（离开房间即清空）；WSA/真机 UI 未验证
  （WSA 窗口仍被外部占用）。

---

## ADR-044：一起听点歌与房主待唱处理

**日期**：2027-01-01
**状态**：已实施（单测通过，未真机/真实账号验证）

### 背景

桌面端众乐房支持成员点歌（待唱队列），房主可把请求加入房间歌单或忽略。参考桌面
`listen_together_order.js` 与网关接口：成员调用 `/youth/v1/genting/order_song`（body 为
`mixsongid`+`hash`），待唱列表 `song_order_list`（`roomid`），移除 `remove_song`（附加
`order_userid`），房主加入歌单复用 `/youth/v1/genting/music_add`（申请人处理时 `action=4`
且 query 带 `order_userid` 与 `source=1`）。待唱列表每条为 `song_info` + `user_info`。

### 决定

1. `ListenTogetherProtocol` 新增 `ListenTogetherSongOrder(id, song, requesterId, requesterName,
   requesterAvatarUrl)`；请求构造 `orderSongBody`、`songOrdersQuery`、`removeSongBody`、
   `musicAddBody`（最多 50 条、跳过空 hash、`fid=0`、action 仅允许 4 或 1、可带
   `progress_info`）与 `musicAddQuery`（仅在有申请人时附加 `order_userid`/`source=1`）。
2. `parseSongOrders(payload, roomId)` 递归查找含 `song_info`/`user_info` 的数组（兼容直接传
   数组与嵌套 `data.list`），复用 `parseSong` 生成房间曲目 id；缺 `song_info` 或曲目无法解析
   的条目跳过；`requesterName` 缺省为“房间成员”；id 为 `requesterId:hash` 小写。
3. `KugouClient` 新增 `listenTogetherOrderSong`、`listenTogetherSongOrders`、
   `listenTogetherRemoveSongOrder`、`listenTogetherMusicAdd`；全部走 Android 签名网关与
   统一一起听错误判定（51002/20018 登录失效）。
4. `ListenTogetherManager` 新增 `songOrders/songOrdersLoading/songOrdersError/orderingHash/
   handlingOrderId`；`requestSong(track)` 按曲目 hash + albumAudioId 点歌，成功后刷新消息；
   `approveSongOrder(order)` 校验房主并用 `listenTogetherMusicAdd`（带申请人、当前歌单版本）
   加入歌单，成功后移除该条并刷新会话；`ignoreSongOrder(order)` 调用移除接口；
   `searchOrderCandidates(keyword)` 复用酷狗搜索取前 10 首；待唱列表仅在房主且会话摘要刷新时
   拉取；进房/离开/解散/切换账号清空。
5. `ListenTogetherScreen` 会话页新增“点歌与待唱”卡片：搜索框与结果列表（点歌按钮、请求中
   互斥提示）、房主可见的待唱列表（申请人、歌手、加入歌单/忽略按钮与处理中状态）、加载/
   空/错误文本；未登录或非房主相应隐藏/提示。

### 测试与结果

- 新增 `ListenTogetherProtocolTest.songOrderBodiesAndQueriesMatchRoomContract` 与
  `songOrdersParseIntoPendingRequestsWithRequester`（覆盖请求体字段、跳过空 hash、action 默认
  与 4、query 的 `source=1`、嵌套/数组解析、缺字段跳过、空/无效载荷）。完整单测 171 例通过、
  Debug 构建成功（`app-debug.apk` 19693586 字节）。

### 结果与限制

- 点歌候选来自酷狗搜索前 10 条，不区分会员/版权可用性；点歌成功后只刷新聊天与待唱列表，
  歌单在房主处理并 `refreshSession()` 后更新。
- **尚未完成/未验证**：真实账号与上游 `order_song`/`song_order_list`/`remove_song`/
  `music_add`（action=4）字段与权限未验证；非房主移除自己点歌、重复点歌去重、待唱列表分页/
  排序、最近队列、房间历史、发现/频道搜索、自习室、聊天开关 `update_chat` 未实现；WSA/真机
  UI 未验证（WSA 窗口仍被外部占用）。

---

## ADR-045：一起听房主聊天开关

**日期**：2027-01-01
**状态**：已实施（单测通过，未真机/真实账号验证）

### 背景

桌面端 `listen_together_room.js` 的 `update_chat` 调 `POST /rmservice/v1/group/update_info`，
body 为 `{groupid, biz:1009, switch:{chat: 1|2}}`（1 开、2 关）；`setChatEnabled` 仅允许房主
操作、同状态不重复请求、成功后乐观更新 `allowChat` 并追加一条 type=821 的本地系统消息。

### 决定

1. `ListenTogetherProtocol` 新增 `AUTH_UPDATE_CHAT`、`updateChatBody(session, roomId, allowChat)`
   （复用 `groupOperationBody` 的 auth/biz/groupid 并附 `switch.chat`）与 `chatSwitchMessage`
   （id `chat-switch:<roomId>:<1|2>:<nowMs>`，type=821，文案“已开启/已关闭聊天”）。
2. `KugouClient.listenTogetherUpdateChat` 走 Android 签名 POST 网关与统一错误判定。
3. `ListenTogetherUiState` 新增 `updatingChat`；`ListenTogetherManager.setChatEnabled(enabled)`
   校验房主与状态差异、互斥请求，成功后更新 `activeRoom.allowChat`、合并本地系统消息并提示，
   失败保留原状态并给出错误；进房/清理会话/离开时复位。
4. `ListenTogetherScreen` “房间聊天”卡片标题栏对房主显示“关闭聊天/开启聊天”按钮（处理中显示
   “处理中…”），其他成员看到的状态仍由房间信息同步决定。

### 测试与结果

- 新增 `ListenTogetherProtocolTest.updateChatBodyAndSwitchMessageFollowSwitchSemantics`。
  完整单测 172 例通过、Debug 构建成功（`app-debug.apk` 19697456 字节）。

### 结果与限制

- **尚未完成/未验证**：真实账号与上游 `update_info` 权限（非房主、禁言、未成年人限制）未验证；
  房间聊天开关变化依赖 5 秒轮询或 821 系统消息到达；最近队列、房间历史、发现/频道搜索、
  自习室未实现；WSA/真机 UI 未验证（WSA 窗口仍被外部占用）。

---

## ADR-046：一起听众端最近播放队列

**日期**：2027-01-01
**状态**：已实施（单测通过，未真机/真实账号验证）

### 背景

桌面端 listeners（非房主）在众乐房加载房间曲目时不走 `music_fetch_list`，而调用
`POST /youth/v1/genting/music_recent_list`（`roomid` 在 query，请求体为空串，签名基于空串），
响应结构与房间歌单相同（songs/list_version/quantity/远端播放快照），直接替换近期队列且不翻页；
房主仍取 `music_fetch_list` 第一页。

### 决定

1. `ListenTogetherProtocol` 新增 `MUSIC_RECENT_LIST` 常量。
2. `KugouClient.postAndroidJson` 增加可选 `emptyBody` 参数（默认 false，其它调用不变）；
   新增 `listenTogetherRecentPlaylist(device, session, roomId)`，以空请求体 POST 并复用
   `parseSongList` 与统一错误判定。
3. `ListenTogetherManager.loadRoomPlaylistInternal`：当前房间非房主时改走最近队列，房主仍走
   房间歌单第一页；其余状态、跟随应用与错误/解散处理不变。

### 测试与结果

- 复用既有歌单解析与房主判断测试；完整单测 172 例通过、Debug 构建成功
  （`app-debug.apk` 19698461 字节）。

### 结果与限制

- **尚未完成/未验证**：真实账号与上游 `music_recent_list` 的响应字段及空体签名未验证；房主端
  歌单仍只取前 50 首（未游标翻页）；房间历史、发现/频道搜索、自习室未实现；WSA/真机 UI 未验证
  （WSA 窗口仍被外部占用）。

---

## ADR-047：应用图标按自适应安全区重切（圆角/字号对齐桌面端）

**日期**：2027-01-01
**状态**：已实施（背景层部分由 ADR-048 修正为透明）

### 背景

用户反馈“图标显示有问题，不论是圆角、字体大小与 YanMusic 桌面端均不符”。核对桌面官方源图
`YanMusic/build/icons/icon.png`（1024×1024）：白色圆角方块本体 1024px、圆角半径约 182px
（17.8%），品牌内容（“Yan”/“MUSIC”/下划线/浅蓝装饰圈）包围盒 698×419px，占方块宽度
68.2%。而移动端旧的 `drawable-*/ic_launcher_foreground.png` 把整张桌面图标缩到 108dp 画布的
384/432px（88.9%）居中，仅留 24px 透明边；Android 自适应图标的可见区只是中央 72dp
（288/432px），且外层还叠加启动器遮罩。结果：可见区内品牌文字宽 262/288≈91%，比桌面端
68.2% 大三分之一，在方形/圆形遮罩下被裁切；旧的白色圆角方块边缘落在可见区外，圆角完全
依赖启动器遮罩而不是桌面端 17.8% 的圆角。`drawable-nodpi/ic_brand_mark.png`（256px）实测
内容宽 175/256≈68.4%，与桌面一致，未改。

### 决定

1. 重新从桌面官方 `icon.png` 生成各密度 `ic_launcher_foreground.png`：保持 108dp 透明画布，
   把整张桌面图标（白底圆角方块 + 品牌图文）放入中央 72dp 可见区（四周 18dp 安全区），
   即 mdpi 108/72、hdpi 162/108、xhdpi 216/144、xxhdpi 324/216、xxxhdpi 432/288，偏移各 18dp。
   自适应背景继续使用 `@color/ic_launcher_background`（#FFFFFF）全铺，白底与白色方块融合，
   不出现内层圆角边缘；外层圆角由启动器遮罩决定（Android 平台行为）。
2. 同步重生成各密度 `ic_launcher_monochrome.png`：由桌面源图“非白程度”推导 alpha 得到白色
   单色图形，同样缩放置于中央 72dp 可见区（修复旧版单色层同样超大的问题）。
3. 不修改桌面源图、不重画文字；桌面端 17.8% 圆角在图标本体中保留，应用内 `ic_brand_mark`
   与侧栏品牌标记继续使用同源切图。

### 测试与结果

- 资产核对（xxxhdpi 432）：前景 alpha 包围盒 72..359（288px = 72dp），内容 118,167..313,284，
  品牌内容宽 196px = 方块 68.1%（桌面 68.2%）；旧版为方块 384px、可见区内容宽 262/288≈91%。
- Java 遮罩合成预览：中央 72dp 可见区在圆形、42% 圆角方圆、方形遮罩下文字完整不裁切。
- 重新构建 Debug APK 成功并安装到 WSA，`MusicActivity` 正常启动；完整单测 172 例保持通过。

### 结果与限制

- 圆角：自适应图标的最终外轮廓由启动器遮罩决定，白色背景与桌面圆角方块融合后无法在
  任意遮罩下强制显示桌面端 17.8% 圆角；若需桌面端原始圆角，只能在不使用自适应图标时以
  位图呈现（会被系统加白底圈，故未采用）。
- **未验证**：真实手机/平板启动器上的最终图标截屏对照；WSA 桌面（homeapp）截屏为黑屏，
  无法目视 WSA 启动器图标；monochrome 主题图标实际着色效果未在 Android 13+ 设备验证。

---

## ADR-048：自适应图标背景改透明，透出桌面端 17.8% 圆角（修正 ADR-047）

**日期**：2027-01-01
**状态**：已实施（WSA 系统 SplashScreen 实测；真机启动器未验证）

### 背景

用户给出真实显示截图（66×65）与桌面端截图（56×63）对照。逐像素测量：

| 样本 | 图标方块 | MUSIC 宽 / 方块宽 | 顶行白边内缩 |
|---|---|---|---|
| 桌面 `build/icons/icon.png` | 1024×1024 | 698/1024 = 68.2% | 161px（半径≈182px = 17.8%） |
| 用户截图的桌面端 | 30×30px | 21/30 = 70.0% | 3px |
| 用户截图的移动端 | 30×30px | 28/30 = **93.3%** | **1px（近直角）** |
| 6971a48 新前景在 WSA 应用信息页（白底） | 48×48px | 34/48 = 70.8% | 2px（遮罩圆角仅≈8%） |

移动端截图的 93.3% 与近直角与旧前景吻合（旧前景在 72dp 可见区裁 384px 方块：文字 90.9%、
残角约 1%），说明用户看到的是**旧图标构建或启动器/系统图标缓存**（v0.7.0 release APK 构建于
图标重切之前）。同时 6971a48 的白色背景会让平台遮罩覆盖桌面自带圆角：WSA 遮罩圆角仅约 8%，
仍小于桌面 17.8%，不能只靠白底。

### 决定

1. `@color/ic_launcher_background` 由 `#FFFFFF` 改为 `#00000000`。平台遮罩只负责裁剪，不再
   补白；桌面图标自带的白色圆角方块（半径 17.8%）四角透明区透出桌面/壁纸底色，从而在任意
   圆角不大于 17.8% 的遮罩下显示与桌面端相同的圆角。
2. 重生成 5 个密度的 `ic_launcher_foreground.png` / `ic_launcher_monochrome.png`：画布/比例
   不变（108dp 画布、中央 72dp 可见区、偏移 18dp），透明像素 RGB 置白（`0x00FFFFFF`），
   避免非预乘缩放时透明黑混入。
3. 应用内 `ic_brand_mark.png`、桌面源图均不改。
4. 用最新资源重建 Debug 与签名 Release APK（v0.7.0 / versionCode 7，未改版本号），供覆盖安装
   刷新旧图标；已发布 release 产物需替换为新构建。

### 验证

- WSA 冷启动 SplashScreen（系统直接把 `AdaptiveIconDrawable` 画到窗口背景，未经过 Settings
  的图标栅格化）：图标 238×238px，顶行白边内缩 36px（按圆角 42.4px 理论首行内缩 35.9px），
  折算半径 17.8%；MUSIC 宽 165/238 = 69.3%（阈值含抗锯齿边，源图 68.1%）；视觉为白色圆角
  方块 + 68% 字宽，无暗边，与桌面端一致。
- WSA “应用信息”页与应用列表页：透明背景在该界面会露出四角**黑色细弧**（Settings 的图标管线
  把透明角垫成黑色）；同一图标在 SplashScreen 直接绘制无此现象。判定为部分系统界面栅格化
  图标时的表现，**真机启动器是否出现未验证**。
- 172 例单测通过；`lintVitalRelease`、`assembleDebug`、`assembleRelease` 成功。
  `app-debug.apk` 20,116,179 字节 sha256 `5d21849ddd8e30ef3d2e8e79b346591090ed819435f25b2e2eaa082f8cac6ba3`；
  `app-release.apk` 12,664,046 字节 sha256 `9d47c8abd2a90c5ee85a593153bcca8db090f2ca32ea47f06956db9c292c89f9`，
  apksigner 校验签名证书 `CN=YanMusic, O=MmlwrYan, C=CN`（SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`）。
  内嵌 xxxhdpi 前景与仓库源文件 sha256 前缀一致（`479f0f7439e7`，11449 字节）。

### 结果与限制

- 圆角不再依赖启动器遮罩形状，圆角 ≤17.8% 的遮罩下等于桌面端；圆形/大圆角遮罩仍会裁圆
  （平台行为）。
- **未验证**：真实手机/平板启动器覆盖安装新包后的图标截屏（含旧图标缓存刷新）；部分把图标
  栅格化到不透明黑底的系统界面可能显示四角暗弧（WSA Settings 已复现，SplashScreen 无）；
  monochrome 主题图标着色未在 Android 13+ 设备验证。

---

## ADR-049：一起听“发现房间 / 我的房间”、已加载筛选与邀请链接（对齐桌面）

**日期**：2027-01-01
**状态**：已实施（协议/状态机/界面 + 合成夹具单测；真实账号与 WSA 交互未验证）

### 背景

桌面 `views/listenTogether/index.vue` 的房间浏览区提供“发现房间 / 我的房间”范围切换、对已加载
房间的搜索与标签筛选（`filteredRooms`/`roomTags`，标签键 `${id}:${name}`，合并 `tags` 与
`musicStyles`），以及复制房间邀请链接（`shareRoom` → `createShareTarget('listen-together', …)`
→ `buildShareText`）。Android 端此前只有推荐列表分页与按房间号加入。

### 决定

1. **协议**：`MUSIC_HISTORY = "/youth/v1/genting/history"`（GET，仅 `last_id`）；`musicRoomListQuery`
   支持 `tagId`（写入 `tags`）；`musicRoomHistoryQuery(lastId)`。`ListenTogetherRoom` 新增
   `musicStyles`：优先解析 `music_style_list`，为空时把 `music_style` 按逗号拆 id，用桌面
   `STUDY_MUSIC_STYLE_NAMES`（5 杂食 / 10 轻音乐 / 29 治愈 / 32 安静 / 37 元气）与已解析标签名映射。
2. **筛选（客户端）**：`allTags` 合并 `tags + musicStyles` 并按 `${id}:${name}` 去重；
   `roomTagCounts` 统计出现次数并按次数降序、同次数按名称排序；`filterRooms` 标签精确匹配键，
   搜索忽略大小写匹配房间名、房主、频道、当前歌曲/歌手与标签名。与桌面一致，**不请求上游筛选**，
   仅对已加载数据生效；`tagId` 只保留在协议/客户端参数层，界面默认传空。
3. **我的房间**：`selectRoomScope(MINE)` 触发 `loadOwnedRooms`：读取房间历史、按房间 id 去重取前
   20 间，以 5 路并发拉取详情校验仍有效（已关闭或“房间不存在/已解散/20005/55006”剔除，其他错误
   保留历史条目待重试），仅保留 `isOwner(room, session.userId)` 的房间。`dismissOwnedRoom` 调用
   既有解散接口，成功后从 `ownedRooms` 与 `rooms` 移除并提示；若解散的是当前会话房间则复用
   `clearLocalSession`。切换范围不重置搜索词/标签（由界面状态持有），进入页面时清理分享提示。
4. **邀请链接**：`roomShareUrl` 复刻桌面 `buildShareUrl` + `buildShareWebUrl`：内层
   `yanmusic://listen-together/<id>?roomType=<n>&roomName=<name>`（query 值按 URLSearchParams 编码），
   外层 `https://mmlwryan.github.io/YanMusic/share/?target=<内层编码>`；`roomShareText` 与桌面
   `buildShareText` 同结构（`<分享者> 给你分享了一起听「<房间名>」，快去看看吧\n<url>`），分享者取
   会话昵称、空则 `YanMusic`。会话页“邀请链接”复制完整文案，列表行“分享”复制同一文案；移动端
   不解析打开该落地页，只负责复制分享。
5. **界面**：`ListenTogetherScreen` 房间列表新增范围 chips、筛选输入框与刷新按钮（原错误/空态
   按范围与筛选状态切换文案）、“全部标签 + 标签(计数)”横向 chips、分享提示；“我的房间”行提供
   “结束/进入”，“发现房间”行提供“分享/加入”。

### 验证

- 新增 4 项单测：`roomListQueryCarriesTagAndHistoryQueryUsesLastId`、
  `roomParsesMusicStyleListAndDelimitedFallback`、`roomTagsCountsAndFilteringFollowDesktopSemantics`、
  `roomShareUrlAndTextMatchDesktopShareFormat`（分享 URL 用 Node 按桌面 `URLSearchParams` 行为
  逐字符核对，确认 roomName 为二次编码）。完整单测 **176 例通过、0 失败**，`:app:assembleDebug`
  成功。
- **未验证**：真实账号调用 `history`/`tags`/详情校验与 `update_info` 的返回结构；WSA 上登录后的
  房间列表、我的房间、标签与分享交互（无可用账号凭据，且本轮 WSA 正在做长播验收，未安装新包）；
  分享落地页在浏览器中的实际打开效果。

## ADR-050：搜索六页签、MV 播放、首页推荐歌单/编辑精选、设置页与侧栏歌单（v0.8.0-alpha.6，2027-01-01）

**背景**：正式版前置还缺搜索分类页签、登录后首页“推荐歌单”、独立设置页与侧栏账号/齿轮入口、侧栏歌单区。桌面端分别由 `Search.vue` + `server/module/search.js`、`MvDetail.vue` + `video_url.js`、`Home.vue` + `top_playlist.js` / `top_ip.js`、`Sidebar.vue` + `Settings.vue`、`Sidebar.vue` + `user_playlist.js` 实现。

**决策**：

1. **搜索上游改用 complexsearch**：`gateway.kugou.com` + `x-router: complexsearch.kugou.com`，单曲 `/v3/search/song`，其余 `/v1/search/{special,album,author,lyric,mv}`（Android 签名，query 固定 `albumhide=0&iscorrection=1&nocollect=0&platform=AndroidFilter`）。mobilecdn 的 `/api/v3/search/{special,album,singer,mv}` 字段残缺（无头像/总数、字段名不同）且无 lyric 接口，只保留原单曲搜索作为兼容回退。每类独立分页状态由 `SearchManager` 持有（`SearchTabState<T>`：items/loading/loadingMore/loaded/page/hasMore/total/error），切词清空各页签并用代次取消旧请求；`SEARCH_PAGE_SIZE=30`。歌单条目优先用 `gid`（`collection_*`）作为 id，以便后续用桌面同款接口取歌曲。
2. **MV 取链**：`trackermv.kugou.com/v2/interface/index`（`backupdomain=1&cmd=123&ext=mp4&ismp3=0&hash=…&pid=1&type=1`），`key` 使用 lite 盐 `songKey(hash, mid, userid, appid)`（与加密歌曲 key 同算法）；响应按 `data` 中忽略大小写匹配 hash 的 key 取 `downurl`，否则 `backupdownurl[0]`。播放使用系统 `VideoView`（`AndroidView`），不引入 ExoPlayer/Media3 等新依赖；页面提供加载、失败重试、标题/歌手/日期/时长信息与返回键关闭。
3. **首页推荐歌单与编辑精选**：推荐歌单复用 `exploreCategoryPlaylists`（`/v2/special_recommend`，`withsong` 从 1 改为 0——实测 `withsong=1` 时 Hi-Res 分类 `11292` 返回空）；编辑精选走 `http://musicadservice.kugou.com/v1/daily_recommend`（`clientver=12349&area_code=1`，body `{tags:{}}`），按桌面 `Home.vue` 规则只保留 `type==1` 且 `extra.global_collection_id/global_special_id` 存在的条目。`HomeManager` 应用级持有分类、加载、错误与代次取消，首页两段横向卡片架为触控适配（桌面为 4 列网格），保留“免费可播/排行榜”作为移动端增量。
4. **公开歌单歌曲**：`global_collection_id`（`collection_*`）走 `/pubsongs/v2/get_other_list_file_nofilt`（`area_code=1&plat=1&type=1&mode=1&personal_switch=1&extend_fields=abtags,hot_cmt,popularization`，`begin_idx=(page-1)*pageSize`）；失败且返回空时回退 mobilecdn，纯数字 `specialid` 直接走 mobilecdn。`UserPlaylistProtocol.parseSongs` 兼容 `data.info / data.songs / data.list / data.lists` 与 `audio_info / albuminfo / singerinfo / privilege` 字段。
5. **设置页与侧栏**：`SettingsScreen` 为应用内全屏页（非系统 Settings），由 `MusicApp` 的 `showSettings` 控制并接入 `BackHandler`；侧栏账号卡显示头像/昵称/`Lv.等级 · 查看我的`/齿轮，未登录走登录页。设置项复用现有弹窗与状态（主题、主题色、字体、歌词显示、导入本地音乐、自动领取 VIP、通知状态、诊断导出），不复制状态。
6. **侧栏歌单**：`/v7/get_all_list`（`total_ver=979&type=2`）解析 `data.info`，跳过 `source==2`（收藏专辑归“我最喜爱”），按 `list_create_userid == 当前 userId` 区分自建/收藏；`UserPlaylistManager` 按 userId 加载、支持强制刷新与错误重试。`toPublicPlaylist()` 将 `listId` 传入 `PublicPlaylist.listId`，详情页据此走用户歌单取歌；本轮只做浏览/刷新/打开/空态，写操作留待下一轮。

**后果**：

- 搜索、首页、侧栏与桌面端使用同一套上游接口，字段语义一致，便于继续对齐。
- MV 播放依赖系统 `VideoView` 与上游返回的 mp4/mkv 直链，兼容性与全屏控制有限；如需清晰度切换/字幕/全屏手势，后续可评估 ExoPlayer。
- 设置页未新增桌面独有设置项；侧栏歌单暂无新建/删除/排序/导入。
- 新增 `SearchProtocolTest` 10 例（共 208 例单测通过）；WSA 真机验收见 `VERIFICATION-v0.8.0-alpha.6.md`。

## ADR-051：侧栏歌单写操作与搜索补全（v0.8.0-alpha.7，2027-01-01）

**背景**：alpha.6 的侧栏歌单区只支持浏览/刷新/打开，搜索页的热词为本地固定词条且无历史与联想。桌面端分别由 `Sidebar.vue` + `AddToPlaylistDialog.vue` + `SongList.vue` + `PlaylistDetail.vue` + `server/module/playlist_{add,del,tracks_add,tracks_del}.js`、`SearchDiscovery.vue` + `SearchHeader.vue` + `setting.ts` + `server/module/{search_hot,search_suggest}.js` 实现。

**决策**：

1. **歌单写操作协议**：新建走 `gateway.kugou.com/cloudlist.service/v5/add_list`（Android 签名，`type=0` 带 `last_time/last_area=gztx/userid/token`，`is_pri` 取用户开关）；删除/取消收藏走 `gateway.kugou.com/v2/delete_list`（`x-router: cloudlist.service.kugou.com`），请求体为 `{listid, total_ver:0, type:1}` 经 AES-CBC-PKCS7 加密后的 Base64 字符串，`p = rsaEncrypt2({aes:key, uid, token}).uppercase()`，`key=signParamsKey(clienttime)`，响应按同 key 解密；加歌走 `/cloudlist.service/v6/add_song`（`mixsongid` 取搜索结果的 `album_audio_id`，`name` 为“歌手 - 歌名”）；删歌走 `/v4/delete_songs`，`fileid` **必须**用 `get_list_all_file` 返回的歌单内序号（`Track.playlistFileId`），传 `mixsongid` 上游返回成功但歌曲不会删除（实测）。
2. **最终一致性轮询**：实测 `add_list`/`delete_list` 后 `get_all_list` 约 1.5~2.5 秒才反映变化，因此 `UserPlaylistManager` 在写操作成功后以“变更前列表”为基准轮询刷新（最多 5 次、间隔 700ms，列表变化即停），而非固定延迟后单次刷新；写操作互斥（同一时刻仅一个 mutation），结果经 `SharedFlow` 由 `MusicActivity` 统一弹 Toast，登录失效触发 `onAuthExpired()`。
3. **可删除判定**：沿用桌面 `canRemovePlaylist = !(source !== 2 && type === 0 && isDefault)`（`isDefault = is_def 1/2 || is_default === 1`），默认收藏/我喜欢不显示删除按钮；`PublicPlaylist.ownedByMe` 由 `list_create_userid == userId && source != 2` 得出，决定歌单详情是否提供“从歌单删除”。
4. **搜索历史**：纯函数 `SearchHistory`（trim、去重前置、最多 20 条、JSON 编解码容错）+ `SettingsStore` DataStore 键 `search_history`，与桌面 `setting.ts` 语义一致；不做账号同步。
5. **热词与联想回退链**：热词优先 `/api/v3/search/hot_tab`（`navid=1&plat=2`，`x-router: msearch.kugou.com`），失败/为空回退 `mobilecdn /api/v3/search/hot`（归为单一分类“热门搜索”），再为空回退本地默认词条；联想走 `/v2/getSearchTip`（`x-router: searchtip.kugou.com`），300ms 防抖并按输入词丢弃过期响应，过滤 `LableName == "MV"` 分组（与桌面 `extractSuggestionCategories` 一致；上游首组标签为空串，与桌面一样按空标题处理）。
6. **搜索页空态判定**：内容分支以输入框文本判空（而非已提交的 `ui.query`），清空输入即回到历史/热门发现页——验收时发现原实现清空后仍停留在上次结果，已修复。

**后果**：

- 侧栏歌单可完成新建、删除、加歌、删歌的完整闭环，与桌面共用同一上游与文案；取消收藏复用同一删除接口，但当前测试账号无收藏歌单（接口构造收藏返回 30202），真机只走通自建歌单路径。
- 上游最终一致性延迟由轮询掩盖，写操作到侧栏更新最多约 4 秒；若上游继续变慢需要调整重试次数/间隔。
- 新增 `PlaylistWriteProtocolTest` 12 例（共 220 例单测通过）；WSA 验收见 `VERIFICATION-v0.8.0-alpha.7.md`。

## ADR-052：MV 元数据/版本/片源合并、歌单排序与界面显示开关（v0.8.0-alpha.8，2027-01-02）

**背景**：alpha.6 的 MV 页只有单一路由 hash 的播放与简单信息；侧栏歌单无排序；设置页未新增桌面独有项且存在被 MV/歌手覆盖层遮挡的问题。桌面端分别由 `MvDetail.vue` + `utils/mappers/video.ts` + `server/module/{kmr_audio_mv,video_privilege,video_url}.js`、`Sidebar.vue`（`playlistSortOrder`）、`settings/components/InterfaceSettingsSection.vue` + `LyricPlayerControls.vue` + `PlayerBar.vue` + `ui/Badge.vue` 实现。

**决策**：

1. **MV 版本与片源**：版本列表走 `POST gateway.kugou.com/kmr/v1/audio/mv`（`x-router: openapi.kugou.com`、`KG-TID: 38`，body `{data:[{album_audio_id}], fields:"mkv,tags,h264,h265,authors"}`），`album_audio_id` 取搜索结果的 `MixSongID`（`SearchMv.albumAudioId`）；响应 `data[0]` 为版本记录数组（实测 KMR 记录**无顶层 hash 字段**，播放 hash 只能来自片源）。`MvProtocol.collectSources` 按桌面 `collectSourcesFromMvRecord` 顺序 h265→h264→mkv × `fhd,hd,qhd,sd,ld` 各取第一个有 hash 的片源，`label` 用 `QUALITY_META`（1080P/720P/540P/432P/270P），宽高/码率/大小取 `${quality}_width/height/bitrate/filesize`。特权片源走 `POST /v1/get_video_privilege`（`x-router: media.store.kugou.com`），只取 `data[0]`，`level` 5→1080P、4→720P、3→540P、2→432P、1→270P、其他“等级 N”，`codec=MP4`。
2. **片源合并与路由 hash 特权**：`mergeSources` 按 hash 小写去重、后到覆盖非空字段（`label` 空则保留旧值），按 `宽×高` 降序再码率降序。除版本片源外，进入页面时额外用搜索结果的 `mv.hash` 查一次特权并合并——实测 Lôve 的搜索结果 `MvHash` 是 432P sd，而 KMR 默认片源是 720P h264 hd，两者合并才能得到“720P 当前播放 + 432P 切换”的完整列表（与桌面 `fetchMvMeta` 行为一致）。
3. **MV 播放与全屏**：继续用系统 `VideoView`（不引入 ExoPlayer）；页面内容列限宽 `680dp` 居中（桌面为 `min(1120px, 100% - 32px)`，触控收窄）；全屏通过 `Activity.requestedOrientation = SCREEN_ORIENTATION_SENSOR_LANDSCAPE` + `WindowInsetsControllerCompat.hide(systemBars)` 实现，退出/销毁时恢复 `SCREEN_ORIENTATION_UNSPECIFIED` 与系统栏；开始播放时若音乐在播则 `manager.togglePlayback()` 暂停音乐；加载/错误文案对齐桌面（“正在加载 MV ... / 正在切换片源... / 当前视频暂时无法播放 / 暂无可播放的视频” + “重试”），`currentHash` 为空时直接报“暂无可播放的视频”而非无限转圈。
4. **歌单排序**：新增 `PlaylistSortOrder`（`default/time-asc/time-desc/name-asc/name-desc`，key 与桌面 `PlaylistSortOrder` 一致，`fromKey` 容错回退默认）；`sortCreated` 将默认收藏/我喜欢（`isDefault`）置顶后排序其余，`sortFavorited` 过滤默认后排序；时间按 `createTime`，名称用 `Collator.getInstance(Locale.SIMPLIFIED_CHINESE)` + `PRIMARY`（大小写不敏感，与桌面 `localeCompare(b, 'zh-Hans-CN', {sensitivity:'base'})` 语义一致）。排序方式存 `SettingsStore` 的 `playlist_sort_order`，经 `LibraryStore`/`StateRepository`/`PlaybackManager` 透传；侧栏标题行 `arrows-sort` 图标打开 `DropdownMenu`（“排序方式”+五项，当前项主色加粗 + 勾选，非默认时图标主色高亮）。
5. **界面显示开关**：`StoredSettings` 新增 `showAudioQualityBadge`/`showPlaylistCount`（默认 `true`，文案对齐桌面 `InterfaceSettingsSection.vue`），`SettingsScreen` 新增“界面显示”分区与 `SettingsSwitchRow`（整行可点 + 自定义配色 `Switch`，“自动领取 VIP（实验性）”改为同款）；`PlayerControls` 读取两开关：音质角标 `if (qualitySelectionDisabled || !showAudioQualityBadge) null else effectiveQuality.badge`、音效角标 `if (showAudioQualityBadge) effectBadge else null`、队列角标 `if (showPlaylistCount) (size > 99 ? "99+" : size.toString()) else null`。
6. **覆盖层互斥**：`MusicApp` 中 MV 播放页与歌手页的覆盖层条件增加 `&& !showSettings`，保证设置页始终在最上层，返回后 MV/歌手页仍在。

**后果**：

- MV 页具备与桌面一致的版本切换、片源列表与全屏控制；`VideoView` 仍无倍速/手势与独立解码失败文案，MV 收藏因未找到桌面写接口暂缺。
- 侧栏歌单排序与桌面同 key、同顺序语义，重启保留；导入仍未实现。
- 设置页“界面显示”两项与播放页角标联动，其余桌面独有项（播放替换队列、启动自动播放、淡入淡出、音量均衡、自动跳过错误、空间音效 IR、备份/导入/黑名单/清除数据、缓存/日志/开发者工具、播放器缓冲/采样率/无缝播放、桌面歌词设置）待后续轮次。
- 新增 `MvProtocolTest` 8 例、`PlaylistSortTest` 5 例、`SettingsInterfaceDisplayTest` 2 例（共 235 例单测通过）；WSA 验收见 `VERIFICATION-v0.8.0-alpha.8.md`。
