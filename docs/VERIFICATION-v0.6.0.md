# v0.6.0 验证记录（歌词与播放页）

> 日期：2026-12-29  
> 分支：`android-native`  
> 测试包：`com.yanmusic.mobile`，`versionCode = 6`，`versionName = 0.6.0`  
> 环境：WSA `2407.40000.4.0`，Android 13 / API 33，x86_64；应用窗口约 1280×720dp（物理 1920×1080，200dpi）

## 结论

v0.6.0 的歌词获取与同步、KRC/LRC 解析、翻译、候选过滤、有界缓存、取消旧请求、播放页状态、
真实封面/音质标识和队列面板均已在 WSA 上实测。真实曲目覆盖有词、有翻译、翻译缺失、无匹配、
纯音乐、本地无词、请求失败/重试/离线缓存和播放中刷新失败；快速切歌未出现上一首歌词覆盖当前曲目。
100 首以上队列中的 95 条长标题记录来自 Debug Room 注入，验证方式在文中单独标明。

未通过/未完整覆盖的项目集中列在“限制”一节，不计作通过：

- 真实在线曲目本轮全部返回 KRC；没有自然触发“KRC 失败回退 LRC”。LRC/KRC 回退后的解析由
  单元测试覆盖，不把该链路算作真机已验证。
- 离线通过无效 Private DNS 在 WSA 上模拟 DNS 失败，不是物理断网。
- 封面只有内存缓存；实体手机/平板、真实拔网线和所有网络异常形态未覆盖。

## 1. 测试与构建结果

| 检查 | 结果 | 证据 |
|---|---|---|
| 单元测试 | 61 例通过 | Gradle `:app:testDebugUnitTest` |
| 新增解析/匹配 | `LyricsParserTest` 13 例 | KRC 合成样本完整解码、行级翻译、缺失/错位隐藏、长文本上限、LRC offset、纯音乐、错歌/翻唱/时长、简繁歌手、上游 score、缓存往返 |
| 新增缓存 | `LyricCacheTest` 6 例 | TTL、LRU、清理后 epoch 拒写、损坏文件、失败不缓存、键包含时长 |
| 既有测试 | 42 例保持通过 | `KugouClientTest` 7、`KugouProtocolTest` 12、`StorageMigrationTest` 6、`StateRepositoryTest` 2、`LibraryStoreFailureTest` 1、引擎/参数 14 |
| Release lint | 通过 | `:app:lintVitalRelease` |
| 签名/对齐 | 通过 | APK Signature Scheme v2；`zipalign -c -P 16 4` |
| 版本 | `versionCode 6` / `versionName 0.6.0` | `adb shell dumpsys package com.yanmusic.mobile` |
| 原生库 | 仅两种 AndroidX/DataStore 库 | 四 ABI 各含 `libandroidx.graphics.path.so`、`libdatastore_shared_counter.so`；无 libmpv/Rust |

单元测试分组：`LyricsParserTest` 13 + `LyricCacheTest` 6 + 既有 42 = 61。

## 2. 真实歌词与翻译

### 2.1 有词且有翻译

免费曲目《前前前世 (Movie ver.)》— RADWIMPS（匿名可播，实际取得标准 128 kbps）：

- 搜索请求带标题、曲目 hash `05518252d4482a18c82d2dc0bee031c6` 和时长 176000ms；
- 上游命中 RADWIMPS / 时长 176823ms 的 KRC；
- 解码得到 36 条行级歌词，其中 34 条带翻译；缓存键为 `055182...:176000`；
- 播放页实际显示日文原词与中文翻译，翻译在原文下方；有翻译时宽屏只展示 5 行，避免挤掉控制。

截图：[有翻译的播放页](screenshots/v0.6-lyrics-translation.png)

免费曲目《Shape of You》— Ed Sheeran（匿名可播，实际取得 HQ 320 kbps）：

- 首次选中了时长更接近但无翻译的候选；将排序改为“同歌手后先上游 score 再时长”后，
  重载选到 score 60、带翻译的 KRC，播放页显示英文原词与中文翻译；
- 这同时验证了“清理歌词缓存”后重新请求、重新建立缓存的行为。

外部探测时还确认了 `[language:...]`/`[ti:...]` 中可能出现多种 id、且 KRC 头部 hash 不总是
存在或不等于曲目 hash，因此本实现不把 KRC 头 hash 当唯一身份依据。

### 2.2 翻译缺失（有词但不显示翻译）

免费曲目《稻香 (2018 CCTV-15音乐频道精彩音乐汇现场)》— 周杰伦，KRC 有 49 条 timed line，
但没有 `[language:...]`：

- 播放页只显示行级原词，不出现空翻译占位；
- 长歌名和长歌手在该记录上换行显示，未遮住歌词或控制；
- 这验证了“有则显示、无则隐藏”。

截图：[无翻译的 KRC](screenshots/v0.6-no-translation.png)

### 2.3 无匹配歌词

免费曲目《后来 (DJ版)》— 刘若英，曲目时长 246 秒；歌词搜索唯一候选是
`后来 (DJ版)` / DJ / 287000ms，歌手不一致且时长差 41 秒超过容忍范围。播放页显示：

> 暂未找到匹配的歌词  
> 可以继续听歌，或重新加载歌词

同时实际播放成功（HQ 320 kbps），证明“无词/不匹配”不阻塞播放。
截图：[无匹配歌词但正常播放](screenshots/v0.6-empty.png)

另一个更早的实测是《后来 (DJ祁闻冥轩版)》— DJ阿轩、刘若英：歌词候选全部属于“祁闻冥轩”，
歌手校验拒绝了候选，显示同一无匹配状态；该次没有把错误歌词贴入。

### 2.4 纯音乐

《夜的钢琴曲5（钢琴曲）》— 石进，标题/专辑含“钢琴曲”标记：

- 不请求歌词，直接显示“纯音乐，请欣赏 / 这首歌没有歌词”；
- 实际播放成功（HQ 320 kbps），歌词区使用音乐符号占位，不出现错误原曲词。

截图：[纯音乐说明](screenshots/v0.6-instrumental.png)

另外，KRC 中只有“纯音乐，请欣赏”等占位行的响应也会被识别为纯音乐，由 `LyricsParserTest`
覆盖；本轮没有在线曲目因 KRC 自然失败回退到 LRC。

### 2.5 本地歌曲与混合队列

用真实 DocumentsUI 导入 3 秒和 20 秒 WAV（后者用于留出截图时间）到已有在线免费推荐的队列：

- 本地曲目显示“本地歌曲暂未匹配歌词 / 本地文件不请求在线歌词”；
- 混合队列同时保留在线条目和两条本地条目，当前项高亮、可移除、可跳转；
- 队列中原先的在线曲目和本地曲目都保持可解析，说明两条播放路径互不替换数据。

截图：[本地曲目](screenshots/v0.6-local.png)、[本地/在线混合队列](screenshots/v0.6-queue-mixed.png)

## 3. 同步、取消与切歌

| 场景 | 操作与观察 | 结果 |
|---|---|---|
| 暂停/继续 | 媒体键暂停在 67,292ms；画面高亮停在对应行；媒体键继续后 MediaSession `state=3`、速度 1.0，进度推进到 69,191ms，高亮随正文移动 | 通过 |
| 暂停中 seek | 通过进度条跳转到 01:07（67,292ms），暂停状态不变，活动行立即变为“何を言えばいい?”，翻译与原文一致 | 通过 |
| 切歌 | 从队列的《Shape of You》切到《前前前世 (Movie ver.)》，正文立即切换为日文/中文翻译，封面、标题、真实码率一起更新 | 通过 |
| 快速切歌 | 先在播放页菜单清理缓存，再用媒体键在约 0.3 秒内连续切到 Shape of You 又切回前前前世；日志依次为 01:53:48.571 前前前世、01:53:48.722 Shape of You、01:53:48.898 前前前世；最终截图只有前前前世的日文歌词和翻译 | 通过 |
| 旧请求晚到 | 旧请求带独立请求代次和曲目身份；`OkHttp Call.cancel()` 与代次校验双重防止写入；单测验证解析/缓存边界，真机快速切换观察最终歌词 | 通过（实现 + 真机行为） |
| 暂停不重复写状态 | `tick()` 在暂停时不复制同一快照；进度仍由暂停/seek/继续时的明确更新保持一致 | 通过（代码检查 + 状态观察） |

截图：[暂停中 seek 后的高亮](screenshots/v0.6-seek-lyrics.png)

## 4. 请求失败、重试与离线缓存

### 4.1 模拟方法

WSA 的网络走虚拟以太网。实测开启系统飞行模式、关闭 Wi-Fi 后 `eth0` 仍连通（能 ping 通外网），
因此不能靠飞行模式制造 App 断网。本轮改为临时：

```text
adb shell settings put global private_dns_mode hostname
adb shell settings put global private_dns_specifier no-such-host.invalid
```

验证 `ping lyrics.kugou.com` 返回 `unknown host` 来制造 DNS 失败；测试结束恢复
`private_dns_mode=off` 并删除 specifier。该方式验证的是 App 在 DNS/网络失败时的行为，
不是物理断网。

### 4.2 无缓存进入播放页

强制停止 App、清除歌词缓存目录、在无效 DNS 下启动并进入已恢复曲目：

1. 先显示“歌词加载中 / 不影响播放，可继续操作”，封面为渐变 + 音符占位，底部控制可用；
2. 请求失败后显示“歌词加载失败 / 不影响播放，可以稍后重试”和“重试歌词”按钮；
3. 恢复 DNS 后点击“重试歌词”，请求成功，翻译歌词出现并重新生成缓存文件；
4. 在播放页菜单触发“清理歌词缓存”也有相同效果（清空后重新加载当前曲目）。

截图：[加载中](screenshots/v0.6-offline-loading.png)、[请求失败](screenshots/v0.6-offline-failed.png)

### 4.3 离线但有歌词缓存

保留歌词缓存、强制停止进程、在无效 DNS 下启动，进入《前前前世》：

- 封面没有内存缓存，显示占位；
- 右侧直接从磁盘缓存显示行级日文歌词与中文翻译，位置 01:07 对应高亮行正确；
- 页面没有空白等待，底部控制与进度完整。

截图：[离线缓存命中与封面占位](screenshots/v0.6-offline-cached.png)

### 4.4 播放中歌词刷新失败

在免费在线曲目实际播放、MediaSession 为 `PLAYING` 时切断 DNS，打开播放页菜单选择
“重新加载歌词”：

- 日志记录 `lyrics request failed host=lyrics.kugou.com type=UnknownHostException` 和
  `lyrics failed title=前前前世 (Movie ver.) type=KugouException`；
- 旧歌词继续显示，播放没有停止；`dumpsys media_session` 仍是 `state=3`，
  位置从约 1:50 继续推进到约 1:59；
- 说明歌词失败不会进入音频错误处理，也不会清空已加载歌词。

### 4.5 缓存上限、期限与清理

- `LyricCacheTest` 用假时钟验证 5 秒 TTL：4999ms 命中、5001ms 过期并删除；`size()` 为 0。
- TTL 测试目录的最多 2 首配置下，写入 k1、k2 后访问 k1，再写 k3，淘汰 k2 而不是当前使用的 k1；
  `size()` 始终不超过 2。
- 清理后 `epoch` 递增，用旧 `epoch` 的迟到 `put` 返回 false，缓存保持为空；新 `epoch` 可以正常写入。
- 损坏 JSON 文件读取返回 null 并删除；`FAILED` 不缓存；空/纯音乐状态可缓存；键包含 hash 和 duration，
  不同版本不会互相命中。
- 真机通过播放页菜单清理后，歌曲旧缓存文件消失，重新加载后重新出现；清理前先校验了文件列表。

## 5. 队列与管理

| 行为 | 观察 | 截图 |
|---|---|---|
| “播放全部” | 搜索“前前前世”结果页加载 30 首；点击播放全部后队列面板 30 首，当前项为结果第一首；第一首实际是付费不可播，播放页如实报“当前账号暂时无法播放……”，但队列和歌词仍正常展示 | [v0.6-queue-playall.png](screenshots/v0.6-queue-playall.png) |
| “下一首播放” | 在“Shape of You”结果中把“前前前世 (Movie ver.)”设为下一首，队列从 30 变 32，当前 Shape of You 紧接“前前前世”，再后面是原先的下一首；实际点下一首后切到前前前世并加载其歌词 | [v0.6-queue-next.png](screenshots/v0.6-queue-next.png) |
| 跳到指定曲目 | 在混合队列中点击“后来”，队列仍为 10 首（没有重置），当前项转到“后来”，本地与在线条目都在 | [v0.6-queue-mixed.png](screenshots/v0.6-queue-mixed.png) |
| 移除 | 从 10 首混合队列移除一个非当前在线项，面板变为 9 首，当前高亮和本地条目保留 | 运行记录，无单独截图 |
| 清空 | 在队列面板选择清空后回到“我的”，显示“还没有在播放的歌”，迷你播放器和歌词区消失，无残留服务状态 | [v0.6-queue-empty.png](screenshots/v0.6-queue-empty.png) |
| 127 首长队列 | 30 条真实搜索结果 + 95 条长标题/长歌手合成记录（Debug Room 注入）+ 2 条真实本地 WAV = 127；启动后自动定位到注入的当前项第 111 首，长标题省略显示；滚动到末尾能看到两条本地项；点击末尾 local20 后队列仍 127 并正确切到本地 | [v0.6-queue-127.png](screenshots/v0.6-queue-127.png) |

127 首队列的合成记录仅用于验证长文本、LazyColumn 滚动、自动定位和跳转，不是上游真实曲目；
30 首真实结果“播放全部”和搜索队列另行实测。所有合成长标题/本地测试记录在安装发布包前已随
Debug 数据卸载清理。

## 6. 播放页布局

| 视口 | 方法 | 观察 | 截图 |
|---|---|---|---|
| 宽屏 / 平板式 | WSA 应用窗口约 1280×720dp | 1280dp 宽度走双栏；翻译歌词 5 行，封面、标题、操作菜单、音质徽标和进度条都在 | [v0.6-lyrics-translation.png](screenshots/v0.6-lyrics-translation.png) |
| 小屏 / 窄屏 | Debug `phone_preview` 把内容限制为 412dp 宽 | 单列可滚动正文；封面、2 行标题、2 行歌手、徽标、翻译歌词和控制条都在；当前行与翻译可见，控制条未被遮挡 | [v0.6-compact-phone.png](screenshots/v0.6-compact-phone.png) |
| 长标题/歌手 | 合成记录 49 字标题/43 字歌手；同时用真实《稻香》长标题验证 | 修复前两行标题行高不足、垂直重叠；补显式行高后两行清晰，第二行省略；歌手/专辑两行省略；控制未被挤掉 | [v0.6-long-title.png](screenshots/v0.6-long-title.png) |
| 小屏长标题 | 412dp 预览 + 同一长标题合成记录 | 标题 2 行、歌手/专辑 2 行、无匹配歌词提示、控制条可见，无重叠 | [v0.6-compact-long-title.png](screenshots/v0.6-compact-long-title.png) |
| 紧凑横屏 | 临时 `wm density 320`（由 200 改，测后 `wm density reset`）；不启用电话预览 | 单列布局下正文可纵向滚动；初屏显示封面/标题，向下滚动后显示当前歌词与翻译；顶部栏和底部进度/按钮始终固定，无遮挡 | [v0.6-compact-landscape.png](screenshots/v0.6-compact-landscape.png) |

## 7. 封面与音质标识

- 真实封面：免费在线曲目在正常网络下加载出真实专辑图；`CoverArt`/`ImmersiveBackdrop` 使用同一
  按字节计上限的 LRU。代码将原“120 个条目”改为 32 MiB 解码位图上限，输入响应限制 6 MiB、
  解码长边限制 1024px；不是只把条目数换了个名字。
- 失败占位：无效 DNS/无缓存时封面显示品牌焦外渐变 + 音符图标，页面不是空白；
  `CoverCache.load` 的异常/非 2xx/超限/解码失败都返回 null，UI 统一占位。
- 真实音质：外部播放免费曲目《前前前世 (Movie ver.)》时偏好已设为 LOSSLESS，但匿名上游只给
  标准 128kbps，播放页显示“标准 · 128 kbps”，并同时显示“平台解码 · MediaPlayer”和“匿名可播”；
  `Shape of You` 实际给出 HQ 320kbps 时显示“HQ · 320 kbps”。没有把“请求了 FLAC”显示成已获得。
- 截图：[升级后真实音质降级](screenshots/v0.6-quality-128kbps.png)

## 8. v0.5.0 → v0.6.0 行业升级验证

操作链：

1. 卸载所有 Debug 包，干净安装已发布的 `YanMusicMobile-v0.5.0.apk`（versionCode 5）；
2. 搜索“前前前世”播放免费《前前前世 (Movie ver.)》，收藏，暂停并 seek 到 73,896ms；
   在“我的”切到深色主题并选择 LOSSLESS；
3. 覆盖安装 `YanMusicMobile-v0.6.0.apk`（不卸载、不 `pm clear`），`adb shell dumpsys package`
   显示 versionCode 6 / versionName 0.6.0；
4. 启动后：
   - 深色主题仍在；迷你播放条显示当前曲目且为“未取链”（暂停恢复，不自动出声）；
   - 无 `state=PlaybackState`（无 MediaSession）、无 `PlaybackService` 活动服务；
   - 进入播放页显示 01:13（升级前保存的 73.9s）、红色收藏心形、新加载 KRC 日文+中文翻译；
   - 队列面板 30 首，当前高亮在《前前前世 (Movie ver.)》；
   - “我的”显示版本 0.6.0、音质偏好“当前：无损”、主题“深色”；之后实际点播放时，
     徽标按上游返回显示“标准 · 128 kbps”。

截图：[升级后播放页](screenshots/v0.6-upgrade-player.png)、[升级后队列](screenshots/v0.6-upgrade-queue.png)、[升级后设置](screenshots/v0.6-upgrade-settings.png)、[升级后首页](screenshots/v0.6-upgrade-home.png)

本轮只直接重跑 v0.5.0→v0.6.0；v0.3.0/v0.4.0→v0.5.0 链已在 v0.5.0 记录，v0.6.0 没有改
Room/DataStore schema，但没有再次直接安装 v0.3/v0.4→v0.6。

## 9. 继承限制与 v0.6 新限制

1. 本轮真实在线曲目全部返回 KRC，未自然触发 KRC→LRC 回退；普通 LRC 没有翻译是上游格式限制。
2. 候选匹配是保守启发式：歌手/标题规范化、简繁一字差异、时长容差和上游 score 能挡住样本中的
   错歌与翻唱，但可能漏掉极端改名/罗马音版本；标题或专辑带“纯音乐/伴奏/钢琴曲”标记的曲目
   会在联网前按纯音乐处理，可能误判某些合集。
3. 封面只有内存缓存，没有磁盘图片缓存；离线重启封面回退占位，歌词缓存可命中。
4. 离线使用无效 Private DNS 模拟 DNS 失败，不是物理断网；WSA 飞行模式不切断虚拟以太网。
5. 127 首队列包含 95 条 Debug Room 注入合成记录；实体手机/平板、真实外接设备和所有网络异常
   形态未覆盖。
6. v0.4 留下的付费权益、真实试听、真实 `20028` 成功路径，以及 v0.5 的 SAF 撤销授权/真实写满/
   整库损坏与 DataStore 损坏限制继续存在，未在本轮补齐。

## 10. 复现命令（摘录）

```powershell
$env:ANDROID_HOME='C:\Users\Admin\Android\Sdk'
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
$env:GRADLE_OPTS='-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT'

.\gradlew.bat :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease --offline --console=plain --no-daemon
adb -s 127.0.0.1:58526 install -r artifacts\YanMusicMobile-v0.6.0.apk
```

离线模拟与恢复（测后已恢复网络设置）：

```powershell
adb shell settings put global private_dns_mode hostname
adb shell settings put global private_dns_specifier no-such-host.invalid
# ... 验证 ...
adb shell settings put global private_dns_mode off
adb shell settings delete global private_dns_specifier
```

对真实 DNS/代理/日期敏感的环境，验证前后应核对 `settings get global http_proxy`、
`settings get global private_dns_mode` 与 `wm density`，避免把测试模拟状态留到设备上。
