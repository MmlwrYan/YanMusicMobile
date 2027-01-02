# v0.8.0-alpha.8 验证记录（2027-01-02）

> 范围：在 v0.8.0-alpha.7 基础上补全 **MV 详情与播放页**（版本切换、清晰度/编码片源合并与切换、全屏横屏控制），
> **侧栏歌单排序**（对齐桌面 `playlistSortOrder`），设置页新增 **“界面显示”分区**（音质音效徽标、播放列表计数）并联动播放页角标，
> 修复设置页被 MV/歌手覆盖层遮挡。**正式版前置任务尚未全部完成**，未完成/受阻项见第 3、4 节。
>
> GitHub Release：[v0.8.0-alpha.8](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.8)（Release ID `507183946`，prerelease；APK 资产 digest `sha256:994cfa850e11f65ddaaabf0d083aee618981e83f7b4c9331e9cec92190a115a6`）

## 1. 本轮变更

### 1.1 MV 页补全

- 桌面参考：`src/renderer/views/details/MvDetail.vue`、`src/renderer/utils/mappers/video.ts`、`server/module/{kmr_audio_mv,video_privilege,video_url}.js`。
- 新增 `MvProtocol.kt`：
  - `MvSource(hash, label, codec, width, height, bitrate, size)`，`badges` 输出 `codec`、`W×H`、`Math.round(bitrate/1000) kbps`、`%.1f MB`（`Locale.US`）；`MvMeta` 含标题/封面/时长/播放量/发布日期/作者/标签/话题/备注/简介/收藏/下载/推荐标记/`albumAudioId`/`sources`，`artistLine = authors.joinToString(" / ")`，`editionTags = [topic, remark]` 去空去重。
  - `parseMvVersions(root)`：优先取 `data[i]` 为非空数组的版本组，否则兼容扁平 `data` 记录数组；`parsePrivilegeSources(root)` 只取 `data[0]`；`levelLabel` 5→1080P、4→720P、3→540P、2→432P、1→270P、其他“等级 N”。
  - `collectSources`：编码 h265→h264→mkv，每编码内 `fhd,hd,qhd,sd,ld` 取第一个有 hash 的，宽高/码率/大小取 `${quality}_width/height/bitrate/filesize`。
  - `mergeSources(vararg groups)`：hash 小写去重，后到覆盖非空字段，按 `width*height` 降序再 `bitrate` 降序。
  - `normalizePublishDate`：数字时间戳→`yyyy-MM-dd`，否则正则提取 `YYYY-M-D` 补零，缺失返回空（UI 显示“未知”）。
- 协议层：`SearchMv` 新增 `albumAudioId`（`MixSongID`）；`KugouClient.mvVersions`（`POST gateway.kugou.com/kmr/v1/audio/mv`，`x-router: openapi.kugou.com`、`KG-TID: 38`，body `{data:[{album_audio_id}], fields:"mkv,tags,h264,h265,authors"}`）、`KugouClient.mvPrivilegeSources`（`POST /v1/get_video_privilege`，`x-router: media.store.kugou.com`，body `{appid, area_code:1, behavior:"play", clientver, dfid, mid, resource:[{hash, id:0, name:""}], token, userid, vip:0}`）。
- `MvPlayerScreen` 重写：
  - 状态：`versions/meta/sources/currentHash/currentIndex/loadingMeta/metaError/url/urlLoading/urlError/loadedOnce/urlAttempt/fullscreen/resumePosition`；`LaunchedEffect(mv.hash)` 先以 `SearchMv` 构造初始 `meta`，再拉版本（非空则取首版 `meta/sources/currentHash`），随后用 `mv.hash` 查特权并 `mergeSources`；`LaunchedEffect(currentHash)` 查当前片源特权并合并；`LaunchedEffect(currentHash, urlAttempt)` 取播放地址。
  - 布局：`Box(fillMaxSize)` + `Column(widthIn(max=680.dp), verticalScroll)` 居中；顶栏返回 + “MV”；16:9 视频区（右下 34dp 圆形“全屏播放”按钮）；`MvHeroCard`（`推荐版本` 徽标、标题 20sp Bold、`Icons.Rounded.Movie` + 作者 + `· 发布于 YYYY-MM-DD`、`上一版 / i / n / 下一版`（版本数 >1）、四格 `播放量/时长/收藏/下载`、`editionTags` 高亮标签 + 标签 chips、简介）；“视频片源”`YanSectionTitle` + `MvSourceList`（选中项主色浅底 + 主色边框 + “当前播放”，其余“切换”；空态“暂无更多片源”）；底部说明文案。
  - 全屏：`DisposableEffect(fullscreen)` 进入时 `requestedOrientation = SCREEN_ORIENTATION_SENSOR_LANDSCAPE` + `WindowInsetsControllerCompat.hide(systemBars)`，退出/销毁恢复 `SCREEN_ORIENTATION_UNSPECIFIED` + `show`；全屏层为黑色 `Box` + `videoContent(fillMaxSize)` + 左上“退出全屏” + 标题。
  - 播放：`AndroidView(VideoView)` 在 `onPrepared` 中 `seekTo(resumePosition)`（>0 时）、`start()`、`controller.show(0)`，若音乐在播则 `manager.togglePlayback()` 暂停音乐；`setOnErrorListener` 设 `urlError = "当前视频暂时无法播放"`；切换版本/片源时先记录 `currentPosition` 以便恢复。
  - 加载/错误：空 hash → “暂无可播放的视频”；加载中文案 `if (loadedOnce) "正在切换片源..." else "正在加载 MV ..."`；错误态文案 + `YanPillButton("重试") { urlAttempt += 1 }`。

### 1.2 侧栏歌单排序

- 桌面参考：`Sidebar.vue`（`settingStore.playlistSortOrder`、`sortPlaylists`、`createdPlaylists`、`favoritedPlaylists`）。
- `UserPlaylistProtocol` 新增 `PlaylistSortOrder`（`DEFAULT("default","默认顺序")`、`TIME_ASC("time-asc","时间正序")`、`TIME_DESC("time-desc","时间倒序")`、`NAME_ASC("name-asc","字母正序")`、`NAME_DESC("name-desc","字母倒序")`，`fromKey` 容错回退 `DEFAULT`）、`sortCreated`（`isDefault` 置顶 + 其余排序）、`sortFavorited`（过滤默认后排序）、`sortEntries`、`compareNames`（`Collator.getInstance(Locale.SIMPLIFIED_CHINESE)`、`strength = Collator.PRIMARY`）。
- 持久化：`SettingsStore` 新增 `playlist_sort_order` 键（`savePlaylistSortOrder`）；`StoredState` / `LibraryStore` / `StateBackend` / `StateRepository` / `PlaybackManager`（`playlistSortOrder` StateFlow + `setPlaylistSortOrder`）透传。
- UI：`YanSidebar` 签名新增 `playlistSortOrder / onChangePlaylistSortOrder`，标题行“我的歌单”右侧新增 `TablerIcons.ArrowsSort` 排序按钮（24dp 圆形点击区，非默认时主色，`contentDescription="歌单排序"`），点击打开 `DropdownMenu`：“排序方式”标题 + 五项（当前项主色加粗 + `Check` 图标，时间与字母两组间 `HorizontalDivider`）；列表按 `playlistTab` 走 `sortCreated` / `sortFavorited`。

### 1.3 设置页“界面显示”与播放页角标联动

- 桌面参考：`settings/components/InterfaceSettingsSection.vue`、`stores/setting.ts`、`LyricPlayerControls.vue`、`PlayerBar.vue`、`ui/Badge.vue`。
- `SettingsStore`：`StoredSettings` 新增 `showAudioQualityBadge = true`、`showPlaylistCount = true`（键 `show_audio_quality_badge` / `show_playlist_count`，缺省 `true`），`saveInterfaceDisplay(showAudioQualityBadge, showPlaylistCount)`；`LibraryStore` / `StateRepository` / `PlaybackManager` 透传，`PlaybackManager` 新增 `setShowAudioQualityBadge` / `setShowPlaylistCount`。
- `SettingsScreen`：在“外观与界面”卡片后新增 `YanSectionTitle("界面显示", "播放器按钮上的音质音效徽标与播放列表计数")` 与 `SettingsCard`，内含 `SettingsSwitchRow(Icons.Rounded.Equalizer, "音质音效徽标", "在播放器音质按钮上显示当前实际音质或音效标识", …)`、分隔线、`SettingsSwitchRow(Icons.Rounded.FormatListNumbered, "播放列表计数", "在播放器播放列表图标上显示计数", …)`；新增私有 `SettingsSwitchRow`（整行可点切换 + 20dp 主色图标 + 标题/副标题 + `Switch` 自定义配色），并把“自动领取 VIP（实验性）”改为同款开关行。
- `PlayerScreen`（`PlayerControls`）：读取两开关，音质按钮 `badge = if (qualitySelectionDisabled || !showAudioQualityBadge) null else effectiveQuality.badge`，音效按钮 `badge = if (showAudioQualityBadge) effectBadge else null`，队列按钮 `badge = if (showPlaylistCount) { if (size > 99) "99+" else size.toString() } else null`。

### 1.4 修复

- `MusicApp.kt`：`openedMv?.let { if (!showPlayer && !showSettings) … }`、`if (artistState.artistId.isNotBlank() && !showPlayer && !showSettings) { ArtistScreen }`，设置页不再被 MV/歌手覆盖层压住。

### 1.5 上游实测

- `/v1/search/mv` 条目含 `MvID, MvHash, MvName, SingerName, Pic, Duration(秒), PublishDate, MixSongID, MvHashMark`；关键词 `jay`：晴天（`MixSongID=32100650`，12 个版本，首版 `is_recommend:1`）、青花瓷（`32218352`，2 版）、圣诞星（`581352708`，12 版）、稻香（`32042828`，12 版）；`love`：Lôve（`1002318476`，1 版，h264 有 hd/qhd/sd/ld 无 fhd，搜索结果 `MvHash=752C06E5…` 为 432P sd，KMR 默认片源 h264 hd `FFD07D0F…` 为 720P）。
- `/kmr/v1/audio/mv` 记录字段：`is_recommend, authors[{author_id, author_name}], hot, hit, thumb{size}, mkv{qhd_*,sd_*}, h264{fhd_*(空),hd_*,qhd_*,sd_*,ld_*}, h265{全空}, singer, hdpic, album_audio_id, tags[{tag_id, tag_name}], download_total, collection_total, video_id, mv_name, duration(毫秒), topic, publish_time, play_times, remark, desc`；**无顶层 hash**。
- `/v1/get_video_privilege`：`data[0] = {hash, level, info:{filesize, bitrate}, …}`（Lôve 432P：`level=2, filesize=17706095, bitrate=625168`）。
- 账号歌单 `create_time`：默认收藏 1703152812、我喜欢 1703152834、VIP 1715433164、oi 1730466615、。 1740058232、写作业 1744855135、1 1748671433、2号 1753532411、唯一 1762604565、老歌 1763609281。

## 2. 验证

### 2.1 构建与单测

- 新增 `MvProtocolTest` 8 例：版本记录映射与 h264 hd 720P 片源徽标（`[H.264, 1280×720, 2141 kbps, 57.8 MB]`）、h264 缺失回退 mkv、扁平 `data` 与空 payload、privilege 仅取 `data[0]` 与 level 2→432P、`levelLabel` 全档、`mergeSources` 去重/覆盖/排序、`normalizePublishDate`、`SearchMv.albumAudioId`。
- 新增 `PlaylistSortTest` 5 例：`default` 原样、`created` 置顶默认 + 时间正/倒序、名称排序 Collator 大小写不敏感与倒序、`favorited` 排除默认与空列表、`fromKey` 与 label 列表。
- 新增 `SettingsInterfaceDisplayTest` 2 例（Robolectric）：界面显示默认开且持久化、部分更新；`playlistSortOrder` 持久化与默认。
- 完整单测 **235 例通过、0 失败、0 跳过**；`:app:lintVitalRelease`、`:app:assembleRelease` 通过。

### 2.2 WSA 实机验收（Android 13 / API 33，1920×1080，density 200，真实账号登录）

| 项 | 操作 | 结果 |
|---|---|---|
| 搜索 MV | 搜索 `jay` → 页签 `MV` | 三列卡片（摇滚圣徒 / 晴天 / 青花瓷 / …），共 500 条已加载 30 条 |
| MV 详情播放 | 点“晴天” | 进入 MV 页：内容列 680dp 居中；16:9 视频实际播放（酷狗片头/画面），右下“全屏播放”圆形按钮；开始播放后音乐暂停 |
| MV 信息卡 | 向下滚动 | `推荐版本` 徽标、标题“晴天”、`周杰伦 · 发布于 2003-07-31`、`上一版 / 1 / 12 / 下一版`、四格 `播放量 5427.0万 / 时长 05:17 / 收藏 23.3万 / 下载 142.5万`、话题/备注与标签 chips、简介 |
| 视频片源 | 滚动到“视频片源” | `1080P`（`MP4 / 1920×1080 / 2054 kbps / 77.7 MB`）标“当前播放”，`432P`（`MP4 / 612 kbps / 23.2 MB`）标“切换”；副标题“点击切换清晰度/编码，播放地址实时获取” |
| 版本切换 | 点“下一版” | 计数器变为 `2 / 12`，信息卡与片源随版本更新，视频重新加载 |
| 全屏 | 点右下全屏按钮 | 横屏全屏、系统栏隐藏、左上“退出全屏”与标题；点退出后恢复横屏窗口与系统栏，MV 页保留 |
| 片源合并 | 搜索 `love` → MV 页签 → 点 Lôve | 列表 `720P`（`MP4 / 1280×720 / 2141 kbps / 57.8 MB`）当前播放 + `432P`（`MP4 / 612 kbps / 23.2 MB`）切换（搜索 hash 特权合并生效） |
| 片源切换 | 点 `432P` 的“切换” | 加载“正在切换片源...”，随后 `432P` 变“当前播放”、`720P` 变“切换”，视频重新加载 |
| 设置·界面显示 | 侧栏齿轮 → 设置页 | “界面显示”分区（副标题“播放器按钮上的音质音效徽标与播放列表计数”）两项开关默认开；关闭后重新打开保持关闭；`自动领取 VIP（实验性）` 为同款开关行 |
| 角标联动 | 关闭两项后进入播放页（Theme of Mitsuha） | 倍速/音质/音效/队列按钮均无角标；返回设置重新打开两项后播放页显示 `SQ` 音质角标与队列计数 `1` |
| 覆盖层修复 | 在 MV 页点侧栏齿轮 | 设置页正常显示（不再被 MV 覆盖层压住），返回后 MV 页仍在 |
| 侧栏排序菜单 | 点“我的歌单”标题行排序图标 | 菜单“排序方式 / 默认顺序 / 时间正序 / 时间倒序 / 字母正序 / 字母倒序”，当前项主色加粗 + 勾选；非默认时排序图标主色高亮 |
| 时间倒序 | 选“时间倒序”后滚动侧栏 | 顺序：默认收藏、我喜欢（置顶）、老歌、唯一、2号、1、写作业、。、oi、VIP（与 `create_time` 降序一致） |
| 排序持久化 | `am force-stop` 重启 | 排序图标仍为主色高亮，列表保持时间倒序（置顶项仍在前） |
| 字母正序 | 选“字母正序” | 置顶后顺序变为 `1`、`2号`、`老歌`…（按中文 Collator 升序） |
| 切回默认 | 选“默认顺序” | 排序图标恢复灰色，列表恢复接口原顺序 |
| 账号核对 | 接口 `get_all_list` | 仍为原 10 个歌单，无残留变更 |
| 稳定性 | 全程 logcat | `crash` 缓冲区为空；无 FATAL/AndroidRuntime 异常 |

### 2.3 产物

- `artifacts/YanMusicMobile-v0.8.0-alpha.8.apk`：13,024,782 字节；
  SHA-256 `994cfa850e11f65ddaaabf0d083aee618981e83f7b4c9331e9cec92190a115a6`（`artifacts/YanMusicMobile-v0.8.0-alpha.8.apk.sha256`）。
- 版本 `0.8.0-alpha.8` / versionCode 15；签名证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`（不变）；
  `zipalign -c -P 16 4` 通过，`apksigner verify --print-certs` 通过。
- 截图（`docs/screenshots/`）：`v0.8-ui-mv-detail-alpha8.png`、`v0.8-ui-mv-hero-alpha8.png`、`v0.8-ui-mv-version2-alpha8.png`、`v0.8-ui-mv-fullscreen-alpha8.png`、`v0.8-ui-mv-sources-alpha8.png`、`v0.8-ui-mv-switched-alpha8.png`、`v0.8-ui-settings-interface-alpha8.png`、`v0.8-ui-settings-interface-off-alpha8.png`、`v0.8-ui-player-badges-on-alpha8.png`、`v0.8-ui-player-badges-off-alpha8.png`、`v0.8-ui-sidebar-sort-menu-alpha8.png`、`v0.8-ui-sidebar-sort-time-desc-alpha8.png`、`v0.8-ui-sidebar-sort-name-asc-alpha8.png`。

## 3. 已知限制

- MV 收藏未做：桌面 `user_video_collect.js` / `user_video_love.js` 的写接口未找到可用参数，本轮不猜测接口；MV 页无倍速/手势调音量与亮度；全屏仅横屏。
- MV 解码失败无独立文案分支（`VideoView` 统一报“当前视频暂时无法播放”+“重试”）。
- 设置页桌面独有项仅完成“界面显示”两项；播放替换队列、启动自动播放、音量淡入淡出、音量均衡、自动跳过错误、空间音效 IR、备份/导入/黑名单/清除数据、缓存/日志/开发者工具、播放器缓冲/采样率/无缝播放、桌面歌词设置等未做。
- 侧栏歌单导入未实现；取消收藏仍未在真实收藏歌单上真机复验。
- WSA 上 `uiautomator dump` 在本轮后半段出现 `ERROR: could not get idle state`（首页持续动画），排序列表核对改用截图裁剪人工核对。
- 上一版已知限制继续有效：空间音效 IR、副歌词逐字染色、进度条高潮刻度/音量/分享/桌面歌词按钮未做；微信授权真机、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏验证未完成。

## 4. 未完成（正式版前置 / 受阻）

- 微信授权与 openplat 真实登录：待 AppID/AppSecret、部署 `tools/wechat-relay/`、注入 `WECHAT_APP_ID`/`WECHAT_RELAY_URL` 并在实体手机验证。
- 短信/密码登录真实上游未验证；v0.7.0 退出门余项（>120s 长离线不自动出声、真实 Wi‑Fi/蜂窝切换、实机存储写满、后台/息屏/Activity 重建、完整连续 3 首自动跳过与队尾停止）未补齐。
- 实体机与竖屏（手机）验证未做；本轮全部截图为横屏 WSA。
- 设置页其余桌面独有项、播放页余项、MV 收藏、侧栏歌单导入、搜索结果收藏与批量操作、云盘/已购/历史/听歌档案逐项比对见第 3 节与 [UI 对照记录](UI-COMPARISON-v0.8.md) §3。
