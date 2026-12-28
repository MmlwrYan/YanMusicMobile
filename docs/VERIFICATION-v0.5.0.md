# v0.5.0 验证记录（记住状态）

> 日期：2026-12-29  
> 分支：`android-native`  
> 测试包：`com.yanmusic.mobile`，`versionCode = 5`，`versionName = 0.5.0`  
> 环境：WSA Android 13 / API 33，x86_64；1600×900 应用视口（宿主窗口 1602×939）

## 结论

v0.5.0 的 Room/DataStore 持久化、v0.1–v0.4 旧快照逐表迁移、强杀/冷启动/Android 重启暂停恢复、
最近播放记录时机、进度节流、空队列、存储写满异常、数据库损坏隔离、真实 SAF 本地播放和
最近两个公开版本覆盖升级均已验证。v0.4.0 已记录的付费权益、真实试听、真实 `20028` 缺口
不在本轮补强，仍按下文“继承限制”处理。

| 门槛/场景 | 结果 | 证据 |
|---|---|---|
| Room + DataStore 成为默认存储 | 通过 | Room user_version=1、DataStore 文件、源码与单测 |
| v0.1–v0.4 快照迁移 | 通过 | v0.4 debug 真实旧数据；v0.3/v0.4 公开包覆盖升级 |
| 冷启动/强杀/Android 重启恢复且暂停 | 通过 | 多次 WSA 冷启动、`adb reboot`、无服务/会话/唤醒锁 |
| 收藏、最近、队列及顺序、当前曲目 | 通过 | 1/2/8、当前索引和重复顺序；UI + Room 读取 |
| 进度、模式、音质、主题 | 通过 | 9845ms、SHUFFLE、LOSSLESS、深色；重启后 00:11+随机 |
| 最近仅在真正开始播放后记录 | 通过代码与设备行为 | 初始化/失败点击不写；platform prepared 后写 |
| 进度节流与补写 | 通过 | 5 秒节流；暂停、切歌、onStop、服务移除补写 |
| 损坏时保留可读部分、只重建坏表、明确提示 | 通过（表级） | 删除 favorites 表；启动弹窗；其他表保留 |
| 整库损坏安全行为 | 通过 | 物理文件写成非 SQLite；隔离重建 + 启动提示；设置保留 |
| 存储写满安全行为 | 通过（故障注入） | `SQLiteFullException` 测试：提示、不崩溃、进程继续 |
| SAF 授权持久化 | 通过 | 真实 DocumentsUI 选 WAV；重启/重装后仍能播 |
| 本地文件删除/无效 URI | 通过 | 真实文件从 Download 删除；徽标 + 错误原因，列表保留 |
| 队列混有本地和酷狗曲目 | 通过 | 真实 WAV 加入已有在线队列后分别走 SAF 与在线取链 |
| 升级链覆盖最近两次公开包 | 通过 | v0.3.0→v0.5.0、v0.4.0→v0.5.0 |
| 迁移/读写测试 | 通过 | 新增 9 例存储相关单测；Room schema 导出 |
| v0.4 付费权益/试听/`20028` | 继承未通过 | 见 [v0.4.0 验证记录](VERIFICATION-v0.4.0.md) |

## 1. 构建、依赖与测试

- Room `2.6.1` + KSP `2.1.0-1.0.29`；DataStore Preferences `1.1.1`。
- `StateDatabase` version 1、`exportSchema=true`；生成并提交
  `app/schemas/com.yanmusic.engine.app.StateDatabase/1.json`。
- `DataStore` 文件：`files/datastore/yan_music_settings.preferences_pb`；键 `quality`、
  `dark_theme`、`schema_version`。
- 单元测试 **42 例**通过：
  - `KugouClientTest` 7
  - `KugouProtocolTest` 12
  - `StorageMigrationTest` 6
  - `StateRepositoryTest` 2（Robolectric，真实 Room + DataStore）
  - `LibraryStoreFailureTest` 1（注入 `SQLiteFullException`）
  - 既有引擎/参数测试 14
- `lintVitalRelease` 通过。
- 签名 release：
  - 大小 **11,886,392 字节**
  - SHA-256 `acf16cd43742b9caa5223bf8157df88019c48d18a7a5a0facc88d77721d23519`
  - APK Signature Scheme v2；证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`
  - `zipalign -c -P 16` 通过
  - APK 内四种 ABI 的原生库只有 `libandroidx.graphics.path.so` 与 DataStore 1.1.1 的 `libdatastore_shared_counter.so`；没有 libmpv/Rust。

产物：[YanMusicMobile-v0.5.0.apk](../artifacts/YanMusicMobile-v0.5.0.apk) ·
[SHA-256](../artifacts/YanMusicMobile-v0.5.0.apk.sha256)

## 2. 单元测试覆盖

### 2.1 旧快照迁移（`StorageMigrationTest`）

- v0.4 形状（带 albumId/albumAudioId）：收藏、最近、队列顺序与重复曲目全部保留。
- v0.3 形状（缺两个 album 字段）：按空字符串安全解码。
- favorites 分区不是 JSON：该表重建为空，recent/queue 与当前索引保留，warning 明确；
- 单个无效记录/非对象：跳过坏条目，保留同表其余条目并报告数量；
- 不存在的模式/音质和负进度：回到默认/0，空队列索引为 -1，强制下一首清空并提示；
- `localAvailable` 不进入持久化 JSON。

### 2.2 Room/DataStore 往返（`StateRepositoryTest`）

Robolectric test Application 不启动真实 Keystore AuthManager；写入完整旧快照后：

- `StateRepository.load()` 完成迁移：1 收藏、2 最近、2 队列、currentIndex=1、
  position=4321ms、SHUFFLE、STANDARD、dark=true、forcedNext=1；
- 随后保存新收藏/最近、重复队列 `[A,B,A]`、currentIndex=2、position=8888ms、
  SINGLE_LOOP、LOSSLESS、dark=false；
- 新建 `StateRepository` 再读取，以上字段全部相同，重复队列顺序保留。

第二个测试直接 `DROP TABLE favorites` 后调用 `load()`：

- favorites 为空；
- recent、queue、当前曲目、1234ms 进度和 SHUFFLE 保留；
- warning 为“本地数据库部分损坏：收藏 已重建，其余可读表已保留”。

### 2.3 写入失败（`LibraryStoreFailureTest`）

用假 `StateBackend` 在 `savePlayer` 抛出 `SQLiteFullException`，订阅 `LibraryStore.messages`：
收到“本地存储写入失败，本次改动可能未保存”，写入协程正常结束，后续不会崩溃/重试风暴。
这是写满/写入异常的故障注入验证，不是填满 WSA 磁盘。

## 3. v0.4 真实旧数据迁移

### 3.1 准备旧数据

在 WSA 安装 v0.4 debug（`versionCode=4`），通过真实 UI 建立：

- 播放全部免费歌单（队列 8 首）；
- 收藏当前曲目 1 首；
- 播放到第二首后暂停，位置约 9845ms；
- 模式切换两次到 SHUFFLE；
- 音质偏好切到 LOSSLESS；
- 主题切到深色；
- 强制下一首为 -1。

`run-as` 读取 `yan_music_library.xml` 核对：`queue_v1` 8 条、`favorites_v1` 1 条、
`recent_v1` 2 条、`current_index=4`、`position_ms=9845`、`play_mode=SHUFFLE`、
`quality=LOSSLESS`、`dark_theme=true`。

### 3.2 迁移结果

覆盖安装 v0.5 debug（`versionCode=5`）后启动，先冷启动/强杀再打开：

- 首页显示深色主题、当前曲目 `后来` 暂停、迷你播放器存在；
- `run-as` 拉取 `yan_music_state.db`（连同 `-wal` 一起用 SQLite 读取）：
  - `PRAGMA integrity_check` = `ok`，`user_version = 1`；
  - 表：`tracks`、`favorites`、`recent`、`queue`、`playback_state`（及 Room 系统表）；
  - `tracks=8`、`favorites=1`、`recent=2`、`queue=8`；
  - 收藏 = 404Hz《空山野马》；最近顺序 = 后来、404Hz《空山野马》；
  - 队列顺序 8 首完整保留；
  - playback：currentTrackId present、currentIndex=4、positionMs=9845、mode=SHUFFLE。
- DataStore 文件包含 `quality`、`dark_theme` 等键与 `LOSSLESS` 文本；UI 的“我的”页显示
  当前无损 + 深色。
- 旧 prefs 文件仍保留，仅新增 `migration_v5_done=true`。

截图：[迁移后的首页/暂停态](screenshots/v0.5-migrated-home.png) ·
[恢复的最近播放](screenshots/v0.5-recent-restored.png) ·
[恢复的 8 首队列](screenshots/v0.5-queue-restored.png)

### 3.3 空队列

在队列面板点“清空”，再强制停止并冷启动：

- 无迷你播放器、无当前曲目，应用正常进入首页；
- 收藏与最近仍保留；DataStore 主题/音质不被清空；
- 后续重新播放/导入正常（导入 WAV 的混合队列见第 4 节）。

## 4. 本地 SAF 文件与混合队列

### 4.1 真实 SAF 导入播放（修复与验收）

1. 准备 3 秒 440Hz WAV，`adb push` 到 `/sdcard/Download/yan-local-test.wav`。
2. 在 v0.5 debug 的“我的 → 导入本地音乐”打开系统 DocumentsUI，进入“下载”，点选文件。
3. 第一版仍用 `/proc/self/fd/N` 给 MediaPlayer：`openFileDescriptor` 成功，但引擎报
   `FileNotFoundException ... /proc/self/fd/80 ... EACCES`。这是 v0.5 发现的旧本地链路缺陷。
4. 改为 `MediaPlayer.setDataSource(Context, Uri)` 后重建、重启：
   - 曲目仍在队列/当前项；SAF `content://` URI 仍可读；
   - 点击播放，日志 `resolved label=本地文件`、`engine load accepted`、
     `playing ... durationMs=3000`；
   - `dumpsys media_session` 显示 `state=3`/position 递增。
5. 从 `/sdcard/Download` 删除 WAV，强制停止再冷启动：
   - 曲目仍保留在队列、收藏与当前项；
   - 启动探测标记 `localAvailable=false`；
   - 播放页显示“本地不可用：文件可能已删除，或 SAF 授权已失效，请重新导入”；
   - 点击播放仍给同一原因，不崩溃、不伪造成可播。

截图：[真实 SAF 文件播放中](screenshots/v0.5-local-playing.png) ·
[真实文件删除后的不可用提示](screenshots/v0.5-local-deleted.png)

### 4.2 坏本地条目在列表中的展示

用无效的本地 `content://` URI 注入 Room，重启后：

- 收藏列表保留该项并显示“不可用”“本地”徽标；
- 播放页显示“本地不可用”与错误原因；
- 从收藏取消/其他正常曲目不受影响。

截图：[收藏中的不可用本地条目](screenshots/v0.5-local-unavailable-list.png)

### 4.3 本地与酷狗混合队列

在已有 8 首在线队列的 v0.5 签名安装包中，再用真实 DocumentsUI 导入上述 WAV：

- 导入逻辑把本地曲目追加到已有在线队列；
- 重启并完成 v0.4→v0.5 升级后，队列确实从 8 首变成 9 首（8 首在线 + `yan-local-test`）；
- 本地模式走 SAF content URI（第 4.1 节），3 秒 WAV 播放后随机切到在线 `后来`，
  后者仍通过 `resolveTrack` 的酷狗权益取链正常播放（MediaPlayer 继续出声、进度推进）；
- 队列中保留本地条目；可播本地项的迷你播放条显示“本地文件”，在线条目显示实际码率标签；
- 删除 WAV 后重启：9 首队列仍在；点击本地项显示“本地不可用”和重新导入原因；
  再点在线 `后来`，在线取链与播放恢复（进度 00:02 推进），说明两条解析路径互不阻塞。

截图：[9 首混合队列（在线 + 本地）](screenshots/v0.5-mixed-queue.png)

## 5. 损坏与恢复

### 5.1 表级损坏（只重建坏表）

在 v0.5 debug 中用宿主机 SQLite 删除 `favorites` 表后写回（保留其他表和 WAL 清理后），启动：

- 启动对话框：“本地数据库部分损坏：收藏 已重建，其余可读表已保留”；
- 关闭对话框后：收藏数 0，最近 2 首仍在（后来、404Hz），当前本地/队列项仍在；
- 后续启动不再重复弹窗（新库已健康）；
- 同场景由 `StateRepositoryTest` 的 DROP TABLE 测试覆盖。

截图：[表级损坏恢复提示](screenshots/v0.5-recovery-dialog.png)

### 5.2 整库文件损坏

1. 先把 `yan_music_state.db` 写成 `not-a-sqlite-database`，保留 DataStore 与旧 prefs。
2. 初版 v0.5 没有前置检查，底层 `SQLiteOpenHelper` 自动删除坏库并静默重建，
   界面无提示——这是本轮实际发现并修复的问题。
3. 增加只读 `integrity_check` 前置检查后，重启会走本仓库恢复：
   - 旧库被隔离为 `.corrupt-<timestamp>`，新库创建；
   - 所有不可读的 Room 表被重建并启动提示（最后确定提示为“本地数据库无法读取，已隔离并重建；
     收藏、最近播放、队列和播放进度无法恢复；主题/音质设置仍保留”）；
   - DataStore 深色/音质仍保留，不崩溃。
4. 这是“整个文件不可读”的最坏情况；表级可读性恢复见 5.1。

### 5.3 无静默失败

- Room 读取失败、旧快照坏分区、DataStore 损坏、迁移失败都会产出 warning；
- `LibraryStore` 把这些 warning 放入初始状态，`PlaybackManager` 传给 UI，
  `MusicActivity` 用“本地数据恢复提示”对话框展示，直到用户确认；
- 旧 prefs 在迁移后仍保留，迁移失败时不写 `migration_v5_done`，本轮从旧快照启动并在下次重试。

## 6. 公开安装包升级链

### 6.1 v0.3.0 → v0.5.0

1. 卸载 debug，安装签名 `artifacts/YanMusicMobile-v0.3.0.apk`（versionCode 3）。
2. 通过 UI 播放全部免费歌单、收藏当前曲目、切到第二首后暂停、切到随机、偏好无损、
   切换到深色。
3. `adb install -r artifacts/YanMusicMobile-v0.5.0.apk` 覆盖安装。
4. 冷启动后验证：versionCode 5/name 0.5.0；深色主题、无损偏好；
   收藏 1、最近 2；队列 8 首且随机；当前曲目和进度（约 00:10）恢复并暂停。

截图：[v0.3 → v0.5 首页恢复](screenshots/v0.5-upgrade-v03.png)

### 6.2 v0.4.0 → v0.5.0

1. 卸载后安装签名 `artifacts/YanMusicMobile-v0.4.0.apk`（versionCode 4）。
2. 同样通过 UI 建立收藏/最近/队列/随机/无损/深色/暂停进度。
3. 覆盖安装 v0.5.0，验证：versionCode 5；
   收藏 1、最近 2、队列 8（随机）、当前曲目暂停、进度约 00:11；
   无损偏好、深色主题、头像卡片区域仍正常显示未登录（v0.4 测试没有登录账号）。

截图：[v0.4 → v0.5 首页恢复](screenshots/v0.5-upgrade-v04.png)

### 6.3 Android 重启

在 v0.5.0 签名包完成 v0.4 升级状态后执行 `adb reboot`：

- `sys.boot_completed=1`，ADB 约 17 秒重连；
- 打开应用后：深色主题、当前曲目 `晚风定义（听歌报告纯音乐）`、暂停态、进度约 00:11、
  SHUFFLE，队列仍为 8 首且顺序/当前项一致；
- 无 MediaSession、无 `PlaybackService`、无 `YanMusic:playback` 唤醒锁，未自动出声。

截图：[Android 重启后恢复](screenshots/v0.5-reboot-restored.png)

## 7. 继承限制与未验证项

| 项目 | 状态 | 说明 |
|---|---|---|
| 已登录且有付费权益 | **未验证** | v0.4 账号无会员/无已购；v0.5 未补付费账号 |
| 真实试听片段 | **未验证** | v0.4 抽样未获真实短片段；v0.5 不改变上游结论 |
| 真实 `20028` 成功验证 | **未验证** | v0.5 不改变验证容器逻辑 |
| 系统设置中撤销已持久化 URI 授权 | **未单独测试** | 文件删除和无效 URI 覆盖读取失败/错误提示；代码同用 `openFileDescriptor` |
| 真正把设备存储写满 | **未测试** | 用 `SQLiteFullException` 故障注入验证写入失败提示 |
| 整库完全不可读时的 Room 表 | **无法恢复** | 只保留 DataStore 设置，启动提示；表级损坏才可保留其余表 |
| DataStore 文件本身损坏 | **未单独注错** | 已配置替换文件损坏处理器并产生设置恢复 warning；未做设备级损坏注入 |
| v0.1.0/v0.2.0 → v0.5.0 安装器升级 | **未重跑** | 本轮按路线图覆盖最近两个公开包；旧 JSON 形状由迁移单测覆盖 |
| v0.5 登录后退出、队列中账号曲目重判 | **沿用 v0.4 清除路径** | v0.5 未改 auth/prefs；队列保存在 Room，退出后仍保留；真实 v0.5 登录回归未重做 |
| 实体硬件/蓝牙/来电/锁屏/通知实体点击 | **未验证** | 延续 v0.3 的 WSA 限制 |

## 8. 复现命令摘要

```powershell
# 单测（Robolectric 首次运行需联网下载 Android 运行时）
.\gradlew.bat :app:testDebugUnitTest --console=plain

# lint + 签名 release
.\gradlew.bat :app:lintVitalRelease :app:assembleRelease --console=plain

# 签名/对齐
apksigner.bat verify --verbose --print-certs app\build\outputs\apk\release\app-release.apk
zipalign.exe -c -P 16 -v 4 app\build\outputs\apk\release\app-release.apk

# 最近两个公开包覆盖升级
adb install -r artifacts\YanMusicMobile-v0.3.0.apk
adb install -r artifacts\YanMusicMobile-v0.5.0.apk
# 或从 v0.4.0 安装包重复

# Android 重启
adb reboot
adb wait-for-device
adb shell am start -n com.yanmusic.mobile/com.yanmusic.engine.app.MusicActivity
```

## 9. 复核注意事项

- Debug 包可通过 `run-as` 读取 `databases/yan_music_state.db*`；Room 使用 WAL，
  只拉主文件会看不到尚未 checkpoint 的表，必须连同 `-wal`/`-shm` 一起读取或先关闭进程。
- 签名 Release 包不可调试；升级验收通过 UI 和系统 dumpsys 验证，数据库内部结构通过 debug 包验证。
- 旧 SharedPreferences 是迁移源和回退，不要为了“干净”在迁移成功后删除，否则丢失
  迁移失败的恢复路径；`migration_v5_done` 只在 Room + DataStore 都写入成功后设置。
- v0.5.0 之后对 Room/DataStore 的结构更改必须提升 schema version 并提供迁移，禁止用
  destructive migration 或默认自动删库掩盖损坏；发现 Room 读取失败先检查 rescue/preflight 路径。
