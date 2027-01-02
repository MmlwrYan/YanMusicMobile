# 变更记录

本项目从 `v0.1.0` 起按语义化版本记录。v0.x 是预发布阶段，minor 版本可以调整内部结构；patch 版本不破坏已保存的本机数据。

## [0.8.0-alpha.8] - 2027-01-02

v0.8 第八个预览版：补全 MV 详情与播放页（版本切换、清晰度/编码片源合并与切换、全屏横屏控制），侧栏歌单新增排序（对齐桌面 `playlistSortOrder`），设置页新增“界面显示”分区（音质音效徽标、播放列表计数）并与播放页角标联动，修复设置页被 MV/歌手覆盖层遮挡。

GitHub Release：[v0.8.0-alpha.8](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.8)（Release ID `507183946`，prerelease；APK 资产 digest `sha256:994cfa850e11f65ddaaabf0d083aee618981e83f7b4c9331e9cec92190a115a6`）

### 新增

- **MV 页补全（对齐桌面 `MvDetail.vue`、`mappers/video.ts`、`server/module/{kmr_audio_mv,video_privilege,video_url}.js`）**：
  - 新增 `MvProtocol.kt`：`MvMeta`（标题、封面、时长、播放量、发布日期、作者列表、标签、话题/备注、简介、收藏/下载数、推荐标记、`albumAudioId`、`sources`）、`MvSource`（`hash/label/codec/width/height/bitrate/size` 与 `badges`：编码、`W×H`、`kbps`、`MB`）；`parseMvVersions` 解析 `/kmr/v1/audio/mv` 的 `data[0]` 版本记录数组（兼容扁平 `data`）；`parsePrivilegeSources` 解析 `/v1/get_video_privilege`（`level` 5→1080P、4→720P、3→540P、2→432P、1→270P）；`collectSources` 按桌面顺序 h265→h264→mkv × fhd→hd→qhd→sd→ld 各取首个有 hash 的片源；`mergeSources` 按 hash 小写去重（后到覆盖非空字段）并按 `宽×高` 降序、码率降序；`normalizePublishDate` 统一 `YYYY-MM-DD`。
  - `KugouClient` 新增 `mvVersions`（`POST gateway.kugou.com/kmr/v1/audio/mv`，`x-router: openapi.kugou.com`、`KG-TID: 38`，body `{data:[{album_audio_id}], fields:"mkv,tags,h264,h265,authors"}`）与 `mvPrivilegeSources`（`POST /v1/get_video_privilege`，`x-router: media.store.kugou.com`）；`SearchMv` 新增 `albumAudioId`（取搜索结果 `MixSongID`）。
  - `MvPlayerScreen` 重写：内容列限宽 `680dp` 居中（对齐桌面 `min(1120px, 100% - 32px)`）；顶部返回 + “MV”；16:9 视频区右下角“全屏播放”圆形按钮，全屏时横屏（`SCREEN_ORIENTATION_SENSOR_LANDSCAPE`）+ 隐藏系统栏（`WindowInsetsControllerCompat`）+ 左上“退出全屏”，退出/返回恢复方向与系统栏；信息卡 `MvHeroCard`（`推荐版本` 徽标、标题、`作者 · 发布于 YYYY-MM-DD`、`上一版 / i / n / 下一版` 版本切换器（版本数 >1 时显示）、四格统计 `播放量/时长/收藏/下载`、话题/备注高亮标签 + 标签 chips、简介）；“视频片源”列表（当前项主色底 + 边框 + “当前播放”，其余“切换”；空态“暂无更多片源”）；加载文案“正在加载 MV ... / 正在切换片源...”，错误“当前视频暂时无法播放 / 暂无可播放的视频” + “重试”；开始播放暂停正在播放的音乐（`manager.togglePlayback()`）。
  - 片源合并策略对齐桌面：版本片源之外，再用搜索结果的 `mv.hash` 查一次 privilege 并 `mergeSources` 合并（Lôve 等 MV 的搜索结果 hash 常为较低清晰度，可补齐可选片源）。
- **侧栏歌单排序（对齐桌面 `Sidebar.vue` `playlistSortOrder`）**：
  - `UserPlaylistProtocol` 新增 `PlaylistSortOrder`（`default` 默认顺序 / `time-asc` 时间正序 / `time-desc` 时间倒序 / `name-asc` 字母正序 / `name-desc` 字母倒序，`fromKey` 容错回退默认）、`sortCreated`（默认歌单/我喜欢置顶，其余按所选方式排序）、`sortFavorited`（排除默认，其余排序）、`sortEntries`（时间按 `createTime`；名称用 `Collator.getInstance(Locale.SIMPLIFIED_CHINESE)`、`PRIMARY` 强度，大小写不敏感）。
  - 侧栏“我的歌单”标题行新增排序图标（`TablerIcons.ArrowsSort`，非默认顺序时主色高亮），点击弹出菜单：“排序方式 / 默认顺序 / 时间正序 / 时间倒序 / 字母正序 / 字母倒序”（当前项主色加粗 + 勾选，分隔线分组）。
  - 排序方式持久化：`SettingsStore` 新增 `playlist_sort_order` 键，`LibraryStore` / `StateRepository` / `PlaybackManager` 透传，重启后保留。
- **设置页“界面显示”分区与播放页角标联动（对齐桌面 `InterfaceSettingsSection.vue`、`setting.ts`、`LyricPlayerControls.vue`、`Badge.vue`）**：
  - 设置页“外观与界面”之后新增“界面显示”分区（副标题“播放器按钮上的音质音效徽标与播放列表计数”），两项开关：`音质音效徽标`（默认开，“在播放器音质按钮上显示当前实际音质或音效标识”）、`播放列表计数`（默认开，“在播放器播放列表图标上显示计数”）；新增 `SettingsSwitchRow` 组件（整行可点 + `Switch` 自定义配色），并把“自动领取 VIP（实验性）”改为同款开关行。
  - 播放页联动：关闭“音质音效徽标”后音质与音效按钮角标隐藏，关闭“播放列表计数”后队列按钮角标隐藏（>99 显示 `99+`）；两项均 DataStore 持久化（`show_audio_quality_badge` / `show_playlist_count`）。
- **公共**：`Screens.kt` 的 `formatPlayCount` 改为 `internal` 供 MV 信息卡复用（≥1e8 `X.X亿`、≥1e4 `X.X万`）。

### 修复

- 设置页被 MV / 歌手覆盖层遮挡：`MusicApp` 中 MV 播放页与歌手页的覆盖层条件增加 `&& !showSettings`，点击侧栏齿轮后设置页正常显示，返回后 MV 页仍在。

### 验证

- 单元测试 **235 例通过、0 失败**（新增 `MvProtocolTest` 8 例：版本解析与 h264 hd 720P 片源徽标、h264 缺失回退 mkv、扁平 data 与空 payload、privilege 仅取 `data[0]` 与 level 映射、levelLabel 全档、mergeSources 去重/覆盖/排序、normalizePublishDate、`SearchMv.albumAudioId`；`PlaylistSortTest` 5 例：default 原样、created 置顶与时间正/倒序、Collator 名称排序与倒序、favorited 排除默认与空列表、fromKey/label；`SettingsInterfaceDisplayTest` 2 例：界面显示默认开与持久化、排序方式持久化与默认值）；`:app:lintVitalRelease`、`:app:assembleRelease` 通过。
- WSA 实机（Android 13 / API 33，1920×1080，真实账号登录）走通：搜索 `jay` → MV 页签 → 晴天 MV 详情（视频实际播放并暂停音乐、信息卡“推荐版本 / 周杰伦 · 发布于 2003-07-31 / 1 / 12 上一版·下一版 / 播放量 5427.0万 / 时长 05:17 / 收藏 23.3万 / 下载 142.5万 / 标签” + 1080P 片源当前播放）→ 下一版切到 2 / 12 → 全屏横屏 + 系统栏隐藏 + 退出全屏恢复；搜索 `love` → Lôve MV（720P 当前播放 + 432P 切换，切换后 432P 当前播放、视频重新加载）；设置页“界面显示”两开关关闭后播放页无 SQ / 队列角标，重新打开后恢复显示；侧栏排序菜单五项、时间倒序顺序为 默认收藏、我喜欢（置顶）+ 老歌、唯一、2号、1、写作业、。、oi、VIP，`am force-stop` 重启后仍保持，字母正序切换生效，最后切回默认顺序并核对账号歌单仍为原 10 个。
- 产物：`artifacts/YanMusicMobile-v0.8.0-alpha.8.apk`（13,024,782 字节，SHA-256 `994cfa850e11f65ddaaabf0d083aee618981e83f7b4c9331e9cec92190a115a6`）；`zipalign -c -P 16 4` 通过，签名证书不变。
- 截图：`docs/screenshots/v0.8-ui-mv-detail-alpha8.png`、`v0.8-ui-mv-hero-alpha8.png`、`v0.8-ui-mv-version2-alpha8.png`、`v0.8-ui-mv-fullscreen-alpha8.png`、`v0.8-ui-mv-sources-alpha8.png`、`v0.8-ui-mv-switched-alpha8.png`、`v0.8-ui-settings-interface-alpha8.png`、`v0.8-ui-settings-interface-off-alpha8.png`、`v0.8-ui-player-badges-on-alpha8.png`、`v0.8-ui-player-badges-off-alpha8.png`、`v0.8-ui-sidebar-sort-menu-alpha8.png`、`v0.8-ui-sidebar-sort-time-desc-alpha8.png`、`v0.8-ui-sidebar-sort-name-asc-alpha8.png`。

### 已知限制

- MV 收藏（`user_video_collect/love` 写接口未找到）未做；MV 页无手势调音量/亮度与倍速；全屏仅横屏，竖屏全屏未适配。
- 设置页桌面独有项仅完成“界面显示”两项：播放替换队列、启动自动播放、音量淡入淡出、音量均衡、自动跳过错误、空间音效 IR、备份/导入/黑名单/清除数据、缓存/日志/开发者工具、播放器缓冲/采样率/无缝播放、桌面歌词设置等仍未做。
- 侧栏歌单导入未实现；取消收藏仍未在真实收藏歌单上真机复验。
- 正式版前置仍未全部完成：播放页余项（副歌词逐字染色、进度条高潮刻度、音量/分享/桌面歌词按钮）、搜索结果收藏与批量操作、微信授权真机验证、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏验证。

## [0.8.0-alpha.7] - 2027-01-01

v0.8 第七个预览版：补齐侧栏歌单写操作（新建歌单、删除歌单、歌曲“添加到歌单”、歌单内“从歌单删除”）与搜索补全（历史搜索本地持久化、热门搜索分类与词条、输入联想 300ms 防抖），并修复清空搜索框后仍停留在上一次结果的问题。

GitHub Release：[v0.8.0-alpha.7](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.7)（Release ID `506600621`，prerelease；APK 资产 digest `sha256:70ff13582e1f1cc18d8eef27e4907a969136067d75d9a6397255546f196a4088`）

### 新增

- **侧栏歌单写操作（对齐桌面 `Sidebar.vue`、`AddToPlaylistDialog.vue`、`SongList.vue` 与 `server/module/playlist_*.js`）**：
  - 新建歌单：`PlaylistDialogs.kt` 的 `CreatePlaylistDialog`（标题“新建歌单”、说明“输入歌单名称，可选设为隐私歌单。”、输入框 placeholder“请输入歌单名称”、开关“设为隐私歌单 / 仅自己可见”、按钮“取消 / 创建”；空名称禁用创建，提交中显示“创建中…”）；`KugouClient.createPlaylist` 走 `gateway.kugou.com/cloudlist.service/v5/add_list`（Android 签名，`type=0` 额外带 `last_time/last_area/userid/token`），成功解析 `data.info.list_create_listid`，提示“创建歌单成功”，失败“创建歌单失败，请稍后重试”。侧栏“我的歌单”标题行新增“新建歌单”图标（仅登录且位于“自建歌单”页签显示）。
  - 删除歌单 / 取消收藏：`RemovePlaylistDialog`（自建标题“删除歌单”、确认按钮“删除”；收藏标题“取消收藏”、确认按钮“取消收藏”；描述 `确定要${action}「${name}」吗？`；危险色确认按钮；提交中显示“处理中…”）；`KugouClient.deletePlaylist` 走 `gateway.kugou.com/v2/delete_list`（`x-router: cloudlist.service.kugou.com`；请求体为 `{listid, total_ver:0, type:1}` 经 AES-CBC-PKCS7 加密后的 Base64 字符串，`p` 为 `rsaEncrypt2({aes, uid, token})` 大写十六进制，`key=signParamsKey(clienttime)`，`signature=signatureAndroid(params, body)`；响应按同一 key 解密为 JSON）；成功提示“已删除歌单”/“已取消收藏”，失败“删除歌单失败，请稍后重试”/“取消收藏失败，请稍后重试”。默认歌单（默认收藏 `is_def=1` / 我喜欢 `is_def=2`）按桌面 `canRemovePlaylist` 不显示删除按钮；删除当前打开的歌单后自动关闭详情。
  - 添加到歌单：`TrackActionDialog` 在登录态新增“添加到歌单 保存到我的自建歌单”，进入 `AddToPlaylistPicker`（返回 + “添加到歌单” + `《歌名》`，加载中/错误重试/空态“暂无可用歌单”，每行封面 + 名称 + `N 首`）；`KugouClient.addPlaylistSongs` 走 `gateway.kugou.com/cloudlist.service/v6/add_song`（`data[]` 含 `name/hash/album_id/mixsongid`，`mixsongid` 取搜索结果的 `album_audio_id`），成功提示“添加成功”，失败“添加到歌单失败，请稍后重试”。
  - 从歌单删除：`PlaylistDetailScreen` 对自建歌单的歌曲在操作弹窗新增“从歌单删除 仅从当前歌单移除，不影响收藏”；`KugouClient.removePlaylistSongs` 走 `gateway.kugou.com/v4/delete_songs`（`x-router: cloudlist.service.kugou.com`，`data:[{fileid}]`）；`Track` 新增 `playlistFileId`（`get_list_all_file` 条目的 `fileid`，是歌单内序号而非 `mixsongid`），成功后本地立即移除该行并递减计数，提示“已从歌单删除”。
  - 写操作一致性：上游 `get_all_list` 对刚发生的写操作有约 1.5~2.5 秒最终一致性延迟，`UserPlaylistManager` 在写操作成功后以变更前的列表为基准轮询刷新（最多 5 次、间隔 700ms），保证新歌单/删除结果及时反映到侧栏；所有写操作结果经 `UserPlaylistManager.messages`（`SharedFlow`）由 `MusicActivity` 统一弹出 Toast；登录失效触发 `auth.onAuthExpired()` 并提示“登录状态异常，请重新登录后重试”，未登录提示“请先登录后再操作”。
  - 侧栏文案对齐桌面：未登录“登录同步云端歌单”，自建空态“暂无自建歌单”，收藏空态“暂无收藏内容”；列表行右侧新增删除/取消收藏图标按钮。
- **搜索补全（对齐桌面 `SearchDiscovery.vue`、`SearchHeader.vue`、`setting.ts`、`server/module/search_hot.js`、`search_suggest.js`）**：
  - 历史搜索：新增 `SearchHistory`（trim 后去重前置、最多 20 条）与 `SettingsStore` 的 DataStore 持久化（`search_history`），重启与覆盖安装后保留；“历史搜索”标题 + 右侧垃圾桶清空全部，每条 chip 带时钟图标与单条删除 X。
  - 热门搜索：`KugouClient.searchHot` 走 `gateway.kugou.com/api/v3/search/hot_tab`（`navid=1&plat=2`，`x-router: msearch.kugou.com`），解析 `data.list[].{name, keywords[].{keyword, reason}}` 为分类 tabs + 关键词 chips（`关键词 • reason`，reason 为空或与关键词相同时只显示关键词）；上游不可用时回退 `mobilecdn /api/v3/search/hot`，再回退本地默认词条。
  - 输入联想：`KugouClient.searchSuggest` 走 `gateway.kugou.com/v2/getSearchTip`（`x-router: searchtip.kugou.com`，`AlbumTipCount/CorrectTipCount/MVTipCount/MusicTipCount=10&radiotip=1`），解析 `data[].{LableName, RecordDatas[].HintInfo}` 并过滤 MV 分组；`SearchManager.suggest` 300ms 防抖、按输入词丢弃过期响应，下拉按分组展示（加载中“正在获取建议…”/空态“暂无建议”），点击联想词直接搜索。
  - 清空搜索框（X）后回到发现页（历史搜索 / 热门搜索），不再保留上一次搜索结果。

### 修复

- 清空搜索框后仍停留在上一次搜索结果：搜索页内容分支改为以输入框文本判空，清空即回到历史/热门发现页。

### 验证

- 单元测试 **220 例通过、0 失败**（新增 `PlaylistWriteProtocolTest` 12 例：歌单归属/`canRemove`/`ownedByMe`、`playlistFileId` 与 `albumAudioId` 分离、新建/加歌/删歌/删歌单请求体、创建结果解析、热词分类与回退解析、联想分组过滤 MV、搜索历史增删与 20 条上限及编解码）；`:app:lintVitalRelease`、`:app:assembleRelease` 通过。
- WSA 实机（Android 13 / API 33，1920×1080，真实账号登录）走通：新建歌单（对话框 → 创建 → 侧栏自动刷新出现）；歌曲“更多操作 → 添加到歌单 → YanTestA7”→ 侧栏计数 0→1 首、歌单详情见歌；歌单内“更多操作 → 从歌单删除”→ 行消失、计数归 0；侧栏垃圾桶 → 确认框 → 删除 → 详情自动关闭、列表刷新；接口核对账号歌单由 13 个恢复为原 10 个；搜索页热门搜索分类 tabs 切换（热搜榜 / 情歌热搜等）、热词点击即搜、输入 `love` / `jay` 约 300ms 后出现联想分组、点击联想词搜索、历史搜索 chips / 单条删除 / 清空全部、`am force-stop` 重启后历史保留。WSA 将 Toast 重定向为 Windows 通知（日志 `WsaToastUI: ShowToast for package: com.yanmusic.mobile`），因此截图不含 Toast。
- 产物：`artifacts/YanMusicMobile-v0.8.0-alpha.7.apk`（12,992,018 字节，SHA-256 `70ff13582e1f1cc18d8eef27e4907a969136067d75d9a6397255546f196a4088`）；`zipalign -c -P 16 4` 通过，签名证书不变。
- 截图：`docs/screenshots/v0.8-ui-sidebar-write-alpha7.png`、`v0.8-ui-playlist-create-dialog-alpha7.png`、`v0.8-ui-track-dialog-add-alpha7.png`、`v0.8-ui-add-to-playlist-picker-alpha7.png`、`v0.8-ui-playlist-detail-owned-alpha7.png`、`v0.8-ui-track-remove-from-playlist-alpha7.png`、`v0.8-ui-playlist-delete-dialog-alpha7.png`、`v0.8-ui-playlist-after-remove-alpha7.png`、`v0.8-ui-search-history-hot-alpha7.png`、`v0.8-ui-search-hot-tab-alpha7.png`、`v0.8-ui-search-suggest-alpha7.png`、`v0.8-ui-sidebar-favorited-empty-alpha7.png`。

### 已知限制

- 取消收藏（收藏歌单）未在真机走通：当前账号无收藏歌单，接口构造收藏返回 `30202`；该路径与删除自建歌单共用 `/v2/delete_list`，`canRemove` 与文案由单测覆盖。
- 侧栏歌单排序、导入未实现；搜索结果无收藏按钮与批量操作。
- 搜索联想首组上游 `LableName` 为空串，与桌面一致按空标题处理。
- 正式版前置仍未全部完成：MV 页补全（收藏/清晰度切换/全屏控制）、设置页桌面独有项、播放页余项（空间音效 IR、副歌词逐字染色、高潮刻度/音量/分享/桌面歌词）、微信授权真机验证、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏验证。

## [0.8.0-alpha.6] - 2027-01-01

v0.8 第六个预览版：补齐正式版前置的四项桌面端功能——搜索六分类页签（单曲/歌单/专辑/歌手/歌词/MV）及对应详情与 MV 播放页、登录后首页“推荐歌单（推荐 / Hi-Res）+ 编辑精选”、独立设置页与侧栏账号卡/齿轮入口、侧栏歌单区（自建/收藏歌单）。

GitHub Release：[v0.8.0-alpha.6](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.6)（Release ID `506512088`，prerelease；APK 资产 digest `sha256:15291fbb97739d359e4f7af3b9136ddf2baf09a838214683f6c48cb138383299`）

### 新增

- **搜索六分类页签（对齐桌面 `Search.vue` / `searchHelpers.ts`）**：搜索页改为 `YanSegmentedTabs` 六页签（单曲 / 歌单 / 专辑 / 歌手 / 歌词 / MV），每类独立分页状态（首查、切换懒加载、加载更多、总数与“没有更多了”、空态/错误/重试、代次取消），切词时各页签状态归零；`SEARCH_PAGE_SIZE=30`。
  - 上游改为桌面同款 complexsearch：`gateway.kugou.com` + `x-router: complexsearch.kugou.com`，`/v3/search/song` 与 `/v1/search/{special,album,author,lyric,mv}`（Android 签名），不再使用字段残缺的 mobilecdn 搜索。
  - 新增 `SearchProtocol` 解析五类结果（歌单优先取 `gid` 作为 `global_collection_id`；专辑取 `albumname/singers/publish_time/songcount`；歌手取 `AuthorId/AuthorName/Avatar/AudioCount/AlbumCount`；歌词取 `FileHash/SongName/TimeLength/Lyric` 片段与高品/无损 hash；MV 取 `MvHash/MvName/Pic/Duration/PublishDate`），并解析 MV 播放地址。
  - 结果页：单曲/歌词列表（歌词行显示歌词片段，点击即播并进入播放页）；歌单/专辑/歌手/MV 三列卡片（歌单→歌单详情，专辑→`PurchasedAlbumDetail`，歌手→`ArtistScreen`，MV→MV 播放页）；搜索页内也可直接展示专辑详情与歌单详情。
  - 新增 `SearchManager`（应用级，`YanApplication` 持有）与 `SearchScreen.kt`；`MusicActivity`/`MusicApp` 完成接线。
- **MV 详情与播放页（对齐桌面 `MvDetail.vue` / `/mv/url`）**：`KugouClient.mvUrl` 调用 `trackermv.kugou.com/v2/interface/index`（`backupdomain/cmd=123/ext=mp4/hash/pid/type`，`key` 为 lite 盐签名的 `songKey`），`MvPlayerScreen` 用系统 `VideoView` 播放（不新增解码依赖），带加载/失败重试、标题与日期/时长信息、返回键关闭。
- **登录后首页“推荐歌单”与“编辑精选”（对齐桌面 `Home.vue` / `top_playlist.js` / `top_ip.js`）**：
  - “推荐歌单”分类切换 `推荐(0)` / `Hi-Res(11292)`，走 `/v2/special_recommend`（`withsong=0` 修复 Hi-Res 分类返回空）；`HomeManager` 管理分类切换、加载、错误重试与代次取消。
  - “编辑精选”走 `musicadservice.kugou.com/v1/daily_recommend`（`clientver=12349&area_code=1`，body `{tags:{}}`），`HomeProtocol.parseTopIp` 按桌面规则只保留 `type==1` 且 `extra.global_collection_id/global_special_id` 存在的条目；横向卡片架展示，点击进入歌单详情。
  - 首页原有“免费可播/排行榜”内容保留，新增两段与桌面同位置的卡片架。
- **独立设置页与侧栏账号卡（对齐桌面 `Sidebar.vue` / `Settings.vue`）**：侧栏顶部新增账号卡（头像、昵称、`Lv.等级 · 查看我的`、右侧齿轮按钮→设置页；未登录显示“未登录/点击登录”）；`SettingsScreen` 分区收拢：外观与界面（主题、主题色、字体）、页面歌词（歌词显示）、播放体验（导入本地音乐、自动领取 VIP、通知栏状态）、数据与安全（诊断与导出）、关于（版本与第三方声明），复用现有各设置弹窗；返回键与侧栏布局同步压缩以容纳歌单区。
- **侧栏歌单区（对齐桌面 `Sidebar.vue` 歌单区）**：`/v7/get_all_list` 解析为自建歌单 / 收藏歌单（跳过 `source==2` 收藏专辑，按 `list_create_userid` 区分），`UserPlaylistManager` 应用级持有、支持刷新与错误重试；`UserPlaylistProtocol` 兼容 `/v4/get_list_all_file` 与桌面 `mapPlaylistSong` 字段（`singerinfo`、`albuminfo`、`audio_info`、`privilege` 免费提示）；点击歌单打开歌单详情；新增“自建歌单 / 收藏歌单”切换与空态。
- **公开歌单歌曲取桌面同款接口**：`KugouClient.publicPlaylistSongs` 走 `/pubsongs/v2/get_other_list_file_nofilt`（`global_collection_id=collection_*`，`extend_fields=abtags,hot_cmt,popularization`），解决推荐歌单/搜索歌单（`gid`）在 mobilecdn 取不到歌曲的问题；纯数字 `specialid` 继续走 mobilecdn。
- **歌单详情头图卡**：`songCount==0` 或 `playCount==0` 时不再显示“0 首 / 0 播放”徽标（special_recommend 上游本身返回 0）。

### 修复

- 搜索专辑结果点击后只写入 `albumDetail` 状态但搜索页未渲染详情（`ExploreScreen`/`LibraryScreens` 才有），已在 `SearchScreen` 补上 `PurchasedAlbumDetail` 全屏详情并接线关闭/重试/加载更多。
- 首页推荐歌单切换 Hi-Res（`categoryid=11292`）时带 `withsong=1` 会返回空列表，已改为 `withsong=0`。

### 验证

- 单元测试 208 例通过（新增 `SearchProtocolTest` 10 例：歌单/专辑/歌手/歌词/MV 解析、MV 地址解析、公开歌单歌曲解析等），0 失败；`lintVitalRelease`、`assembleRelease` 通过。
- WSA 覆盖安装 alpha.6（1920×1080 横屏，真实账号登录）：搜索“周杰伦”六个页签均加载真实结果（单曲 30 条、歌单 480 条、专辑 500 条、歌手 29 条、歌词 1000 条、MV 500 条），单曲“加载更多”30→60；歌词结果点击播放进入播放页（日志 `load start title=晴天`、`resolved … 无损 · 音效:蝰蛇超清`）；MV“晴天”进入播放页并出画面（`MediaPlayerNative getMetadata`）；专辑“魔杰座”进入详情（11 首，HQ/SQ 徽标）；歌手“周杰伦”进入详情（1905 首歌曲 · 50 张专辑 · 2862 个 MV）；首页推荐歌单默认与 Hi-Res 切换、编辑精选（点击进入“2027新年许愿池”歌单，30 首）、推荐歌单进入详情并加载 30 首；侧栏账号卡、自建歌单（默认收藏 2 首、我喜欢 58 首）点击进详情、收藏歌单空态、刷新；齿轮进入设置页并打开主题色弹窗。WSA 期间一次焦点落到 `homeapp` 占位页为按返回键退出 Activity 回到桌面，非崩溃（crash 缓冲区为空）。
- 产物：`artifacts/YanMusicMobile-v0.8.0-alpha.6.apk`（12,942,866 字节，SHA-256 `15291fbb97739d359e4f7af3b9136ddf2baf09a838214683f6c48cb138383299`）；签名证书不变，`zipalign -c -P 16 4` 通过。
- 截图：`docs/screenshots/v0.8-ui-search-song-alpha6.png`、`v0.8-ui-search-playlist-alpha6.png`、`v0.8-ui-search-lyric-alpha6.png`、`v0.8-ui-search-mv-alpha6.png`、`v0.8-ui-mv-alpha6.png`、`v0.8-ui-album-detail-alpha6.png`、`v0.8-ui-artist-alpha6.png`、`v0.8-ui-home-recommend-alpha6.png`、`v0.8-ui-home-hires-alpha6.png`、`v0.8-ui-playlist-edit-alpha6.png`、`v0.8-ui-settings-alpha6.png`、`v0.8-ui-settings-bottom-alpha6.png`、`v0.8-ui-settings-accent-alpha6.png`、`v0.8-ui-sidebar-playlist-alpha6.png`。

### 已知限制

- 侧栏歌单区暂只做浏览、刷新、打开与空态；新建歌单、删除歌单、取消收藏、排序与导入尚未实现。
- 正式版前置仍未全部完成：微信授权真机验证（待 AppID/AppSecret/中转部署/实体手机）、短信与密码真实上游、v0.7.0 退出门余项、实体机/竖屏验证；空间音效 IR、副歌词逐字染色、进度条高潮刻度/音量/分享/桌面歌词按钮仍缺。
- 设置页为入口收拢与现有能力复用，未新增桌面端独有的全部设置项（如圆角/玻璃/模糊 token、桌面歌词设置等）。

## [0.8.0-alpha.5] - 2027-01-01

v0.8 第五个预览版：播放页全面对齐桌面端——歌词改为连续逐字染色（Color Wiping）并按桌面比例放大字号与行距，补齐播放倍速 / 音质 / 音效与均衡器，进度条与全部图标搬用桌面同款（Tabler 线性图标 + 桌面 Slider 样式），修复 SQ 角标被裁剪显示不全与均衡器挂载失败。

GitHub Release：[v0.8.0-alpha.5](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.5)（Release ID `506348974`，prerelease；APK 资产 digest `sha256:5c4c4328b4455cbb72ce98eb812f4bf6e615d40e4ef0f820f368ca356540b68b`）

### 新增

- **歌词 Color Wiping（对齐桌面 `LyricScroller.vue` / `useYrcAnimation.ts`）**：当前行 `30sp`（平板 30sp / 紧凑 24sp 基准再乘行缩放）、其他行 `22sp`，副歌词 17/15sp，行内边距与行距按桌面比例放大；当前行居中（`LazyColumn` + 半屏 `contentPadding` + 平滑滚动）、上下边缘渐隐（`DstIn` 垂直渐变遮罩）。逐字染色不再到点跳色：每个字符按起止时间计算 `progress`，在已播色整行文本上用 `clipRect` 从左向右连续擦除叠加，每帧至多两次 `drawText`；帧时钟 `withFrameNanos` 外推位置（250ms 播放器 tick 作锚点，漂移超过 350ms 才重锚），倍速播放与暂停均正确。点击歌词行跳转到该行（`PlaybackManager.seekToMs`）。
- **播放倍速**：`0.1x–5.0x`（0.1 步进，保留两位小数以容纳 0.75x/1.25x），预设 `0.5/0.75/1.0/1.25/1.5/2.0/3.0`，当前值显示与一键重置；实际作用于 `MediaPlayer` `PlaybackParams.setSpeed/setPitch`；非默认倍速时按钮显示倍速徽标并高亮。
- **音质选择（移到播放页）**：5 档 `标准 SD / 高品质 HQ / 无损 SQ / Hi-Res HR / 臻品音质 DSD`，带桌面同款彩色徽标与勾选；优先按酷狗 `relate_goods` 选链并逐级回退，切换后重载当前曲并保持进度与播放态；按钮徽标显示实际生效档位（音效流降级时如实显示 SD）；“我的”页移除“音质偏好”行。
- **音效与均衡器**：11 个音效预设（原声 / 钢琴 / 人声 / 伴奏 / 重低音 / 古风 / 唢呐 / DJ / 蝰蛇母带 / 蝰蛇全景声 / 蝰蛇超清）通过酷狗音效请求取链（`magic_*` / 蝰蛇 / 人声伴奏 `acappella`），切换后重载保持进度；均衡器 10 段（60/170/310/600/1k/3k/6k/12k/14k/16k Hz，-12..12 dB，0.1 步进）竖滑杆 + 8 预设（默认/流行/摇滚/古典/爵士/电子/重金属/民谣）+ 重置，经 `DynamicsProcessing` pre-EQ 生效并带 headroom 衰减（60ms 防抖）；空间音效页签提示“暂无音效文件”。
- **桌面同款进度条与图标**：进度条改为桌面 `Slider.vue` 样式——3dp 半透明轨道、主色已播段、10dp 白色圆形滑块（描边 + 投影，拖动放大）、两侧 10sp 等宽时间；播放页、迷你播放条、歌曲行/卡片、操作弹窗、弹层勾选与关闭全部换用桌面 Tabler 线性图标（`gauge / adjustments / list / repeat / repeat-once / shuffle / skip-back / skip-forward / play / pause / heart / dots / chevron-down / check / x / trash …` 与 `AudioWaveIcon` 实心声波），播放按钮为 38dp 圆形浅底描边 + 按压缩放。
- **徽标与 SQ 角标修复**：功能按钮角标改为桌面 `.lyric-bar .badge` 同款白底黑字胶囊（9sp 粗体、高 15dp、最小宽 16dp），外层容器不再 `clip(CircleShape)`，修复 SQ 角标被圆形裁剪显示不全的问题；徽标文本支持 `SD/HQ/SQ/HR/DSD`、`FX/EQ`、倍速、队列数。

### 修复

- **均衡器挂载失败**：`DynamicsProcessing.Config.Builder` 原传 `preEqInUse = false` 且 `preEqBandCount = 10`，WSA 运行时抛 `IllegalArgumentException: PreEqBandCount changed from 0 to 10` 导致均衡器完全不生效；已改为 `preEqInUse = true`、其余处理块关闭，并在 `onPreparedListener` 中 `dynamics == null` 时重试挂载。WSA 日志确认 `DynamicsProcessing attached session=… bands=10`。
- 音效流返回试听片段时曲目信息标签如实显示“标准 · 192 kbps · 音效:钢琴 · 试听片段”。

### 验证

- 单元测试 198 例通过（新增 `AudioEffectsTest` 9 例：倍速归一化/显示/滑杆、均衡器预设与归一化、编码往返与回退、headroom、filter chain、音效请求值、`relate_goods` 解析与候选、回退序列、带 goods 候选顺序），0 失败；`lintVitalRelease`、`assembleRelease` 通过。
- WSA 覆盖安装 alpha.5：Color Wiping 逐字连续染色（截图中当前行左侧已播色与中间字符部分染色可见）；倍速 0.75x 预设生效并显示 `0.75x` 徽标；音质切换至高品质后日志 `quality=HIGH`、标签“高品质 · 320 kbps”且保持进度；音效钢琴日志 `effect=piano`、标签“标准 · 192 kbps · 音效:钢琴 · 试听片段”并显示 `FX` 徽标；均衡器“摇滚”预设滑杆曲线变化并显示 `EQ` 徽标，`DynamicsProcessing attached session=153 bands=10`；空间音效页签“暂无音效文件”；“我的”页已无“音质偏好”行。
- 产物：`artifacts/YanMusicMobile-v0.8.0-alpha.5.apk`（12,844,558 字节，SHA-256 `5c4c4328b4455cbb72ce98eb812f4bf6e615d40e4ef0f820f368ca356540b68b`）；签名证书不变，`zipalign -c -P 16 4` 通过。
- 截图：`docs/screenshots/v0.8-ui-player-alpha5.png`、`v0.8-ui-player-lyrics-alpha5.png`、`v0.8-ui-player-speed-alpha5.png`、`v0.8-ui-player-quality-alpha5.png`、`v0.8-ui-player-effect-alpha5.png`、`v0.8-ui-player-eq-alpha5.png`、`v0.8-ui-player-spatial-alpha5.png`、`v0.8-ui-home-miniplayer-alpha5.png`。

### 已知限制

- 正式版前置仍未全部完成：搜索分类页签（歌单/专辑/歌手/歌词/MV）、登录后首页“推荐歌单”、独立设置页与侧栏账号/齿轮入口、侧栏歌单区；微信授权真机验证（待 AppID/AppSecret/中转部署/实体手机）、短信与密码真实上游、v0.7.0 退出门余项、实体机/竖屏验证。
- 播放页尚未实现桌面端的空间音效（IR 文件）、副歌词（翻译/音译）逐字染色、进度条高潮刻度、音量按钮与分享/桌面歌词按钮；详见 [v0.8.0-alpha.5 验证记录](docs/VERIFICATION-v0.8.0-alpha.5.md)。

## [0.8.0-alpha.4] - 2027-01-01

v0.8 第四个预览版：修复账号卡片“色差矩形”观感问题，建立与桌面端对齐的动效体系并铺开到主要交互组件，个人中心补齐统计行与账号档案卡。

GitHub Release：[v0.8.0-alpha.4](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.4)（Release ID `506301987`，prerelease；APK 资产 digest `sha256:1f8597cb65328956dbab7653863938529f0fc1c4b03b61190f999421c94624ca`）

### 修复

- **账号卡片“矩形色差”**：带阴影的卡片原先使用半透明背景（`card.copy(alpha = 0.92~0.97)` 或带 alpha 的渐变），阴影从半透明背景透出，在卡片边缘形成一圈更深的色带，看起来像卡片里套了一个颜色不同的矩形。现统一改为不透明背景：普通卡片直接用 `palette.card`，账号卡与歌单头图卡改用不透明混合渐变 `yanTintedCardBrush`（主色/次色与卡片底色混合，保留桌面粉色氛围）。
- 同步修正同类半透明+阴影的组件：YanSongCard、YanFeatureCard、搜索框、侧栏/导航条、发现页歌单卡、我的乐库卡等。

### 新增

- **动效体系 `YanMotion`**（对齐桌面 `style.css`）：页面切换 450ms `ease-out` + 上移 6dp 淡入（`AnimatedContent` 取代 `Crossfade`）；主题/选中态换色 300ms（侧栏导航、分段页签、胶囊、歌曲行当前态）；按压回弹（按钮 0.92、卡片 0.97、列表行 0.985）；列表/卡片错峰入场 `yanEnter`（35ms 步进，最多 8 项）；封面加载交叉淡入 220ms。全部在系统“减少动画”开启时归零。
- **个人中心统计与账号档案**：`KugouProfile` 扩展解析 `/v3/get_my_info` 的 `p_grade/follows/fans/hvisitors/gender/rtime/duration/province/city/descri`；账号卡片新增 `Lv.等级 / 关注 / 粉丝 / 访客` 统计行；新增“账号档案”卡（用户 ID / 性别 / 乐龄 / 累计听歌 / 所在地区），格式与桌面 `Profile.vue` 一致。

### 验证

- 单元测试 188 例通过（新增 `ProfileArchiveFormatTest` 3 例），0 失败；`lintVitalRelease`、`assembleRelease` 通过。
- WSA 覆盖安装 alpha.4：版本 `0.8.0-alpha.4`/11；账号卡片不再出现色差矩形，统计行显示 `Lv.4 / 关注 3 / 粉丝 3 / 访客 21`，账号档案显示用户 ID `2152672181`（截图为 `docs/screenshots/v0.8-ui-profile-alpha4.png`；该次截图时 WSA 外网不可用，头像/封面为占位底色）。
- 产物：`artifacts/YanMusicMobile-v0.8.0-alpha.4.apk`（12,779,022 字节，SHA-256 `1f8597cb65328956dbab7653863938529f0fc1c4b03b61190f999421c94624ca`）；签名证书不变，`zipalign -c -P 16 4` 通过。

### 已知限制

- 正式版前置仍未全部完成：搜索分类页签（歌单/专辑/歌手/歌词/MV）、登录后首页“推荐歌单”、独立设置页与侧栏账号/齿轮入口、侧栏歌单区；微信授权真机验证（待 AppID/AppSecret/中转部署/实体手机）、短信与密码真实上游、v0.7.0 退出门余项、实体机/竖屏验证。详见 [v0.8.0-alpha.4 验证记录](docs/VERIFICATION-v0.8.0-alpha.4.md)。

## [0.8.0-alpha.3] - 2027-01-01

v0.8 第三个预览版：开始 **UI 逐页对照桌面端** 的第一轮，修复两处明确偏差并形成对照记录。**对照尚未整体通过**，剩余差异见对照记录。

GitHub Release：[v0.8.0-alpha.3](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.3)（Release ID `506269962`，prerelease；APK 资产 digest `sha256:e6b8ec749a7796403a080b29dc8208ebe66634c6b1a68bc48db5cccac0250be4`）

### 新增

- **UI 逐页对照记录**：`docs/UI-COMPARISON-v0.8.md`，以桌面端 `YanMusic-main/screenshots/*.png` 为参考，逐页记录横屏登录态下移动端与桌面端的一致点、可接受适配与待修/功能缺口，并附 11 张移动端实机截图（`docs/screenshots/v0.8-ui-*.png`）。
- 新增桌面同款分段页签组件 `YanSegmentedTabs`（整条圆角容器 + 等宽分段 + 选中项白底主色字）。

### 修复（UI 对齐）

- **首页问候**：登录后由仅显示时段问候改为桌面同款 `Hi, 昵称 下午好`（匿名保持时段问候），`HomeScreen` 接收 `authState.session.nickname`。
- **探索发现页签**：由 5 个独立胶囊改为桌面 `Explore.vue` 同款分段条。

### 验证

- 单元测试 185 例通过，0 失败；`lintVitalRelease`、`assembleRelease` 通过。
- WSA（Android 13/API 33）覆盖安装 alpha.3（保留登录态与队列）：版本显示 `0.8.0-alpha.3`，首页显示 `Hi, 没摩拉勿扰 下午好`，探索发现为分段条；我的、我的乐库、搜索、私人 FM、一起听、我的云盘、已购音乐、播放历史、听歌档案均正常渲染。
- 产物：`artifacts/YanMusicMobile-v0.8.0-alpha.3.apk`（12,762,642 字节，SHA-256 `e6b8ec749a7796403a080b29dc8208ebe66634c6b1a68bc48db5cccac0250be4`）；签名证书不变（SHA-256 `c4f751fe…1d3a`），`zipalign -c -P 16 4` 通过；版本 `0.8.0-alpha.3` / `versionCode = 10`。

### 已知限制

- UI 对照仅覆盖横屏登录态的主要页面；搜索分类页签（歌单/专辑/歌手/歌词/MV）、登录后首页“推荐歌单”、独立设置页与侧栏账号/齿轮入口、个人中心账号档案卡、侧栏歌单区仍待实现。
- 继承 alpha.2 未完成项：微信授权/openplat 真实登录（待 AppID/AppSecret、中转部署与实体手机）、短信/密码登录真实上游、v0.7.0 退出门余项、实体机/竖屏验证；详见 [v0.8.0-alpha.3 验证记录](docs/VERIFICATION-v0.8.0-alpha.3.md)。

## [0.8.0-alpha.2] - 2027-01-01

v0.8 第二个预览版：实现**微信登录直接打开微信 App 授权**（移动应用 OpenSDK + 最小中转 + 酷狗 openplat），并用真实账号完成 token 登录与主要账号上游链路的 WSA 验证，同时修复验证中发现的三处缺陷。**微信授权/登录本身仍需真实 AppID/AppSecret、已部署中转与实体手机验证**，不计作 v0.8 门槛通过；未完成项见下。

GitHub Release：[v0.8.0-alpha.2](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.2)（Release ID `506259076`，prerelease；APK 资产 digest `sha256:bae0507b013230b8484aa6f9fa19d01fc23c57aaad486dd0aa7121bed058374d`）

### 新增

- **微信登录（直接打开微信，不扫码）**：接入 `wechat-sdk-android:6.8.44`，通过 `SendAuth` 拉起微信 App 授权；`WXEntryActivity` 回调 code/state 后，经中转服务 `POST /wechat/exchange` 换 `openid/access_token`，再按桌面 `login_openplat.js` 的 lite 语义调酷狗 `/v6/login_by_openplat`（AES-CBC-hex `params`、RSA `pk`、`t1/t2/t3`、`openid`、`partnerid=36`、`force_login=1`）。AppSecret 不进入 APK，`WECHAT_APP_ID`/`WECHAT_RELAY_URL` 构建期注入；未配置或未安装微信时显示明确提示，不伪造授权。登录页微信页签按桌面 `Login.vue` 微信页签设计语言实现（绿色 `#07C160`、白卡片、状态字、刷新入口、主按钮），并加入“其他登录方式”图标。
- **中转参考实现**：`tools/wechat-relay/server.mjs`（零依赖 Node 18+，`POST /wechat/exchange`，不记录 code/secret/token）与说明文档。
- Manifest 注册 `com.yanmusic.mobile.wxapi.WXEntryActivity`（exported/singleTask/taskAffinity/translucent）并声明 Android 11+ `<queries><package android:name="com.tencent.mm"/></queries>`。

### 修复

- **token / 短信验证码登录 TLS 失败**：`login.user.kugou.com` 证书为 `*.kugou.com`，不匹配两级子域导致 `SSLPeerUnverifiedException`；改为走证书匹配的 `gateway.kugou.com` 并加 `x-router: login.user.kugou.com`，避免 token/手机号明文走 HTTP。
- **账号卡片误显示“未开通会员”**：原逻辑只看登录/资料响应里的旧 `vip_type`（概念版账号为 0），已有畅听/概念权益却显示未开通；改为与桌面 `Profile.vue` 一致，以 VIP 详情 `busi_vip` 的 `tvip`/`svip` active 为准，昵称旁显示绿色“畅听”/橙色“概念”徽标，副标题显示“畅听会员 · 概念会员”，同步中/失败有明确文案。
- **已购音乐上游报错**：请求体补齐桌面同款 `appid`（数值 3116）与 `clientver`（字符串 11440）；修正后真实账号正常返回空列表并显示“暂无已购单曲/专辑”。

### 验证

- 单元测试 **185 例通过，0 失败**（alpha.1 为 176 例；新增 openplat 固定向量 1 例与 `WeChatLoginProtocolTest` 8 例）。
- WSA（Android 13/API 33）release alpha.2：未配置微信构建显示“此安装包未配置微信登录”；占位配置构建点击按钮在无微信环境显示“未检测到微信客户端”；外部 VIEW intent 拉起 `WXEntryActivity` 无崩溃并立即结束；合并清单 scheme 与 `<queries>` 正确。
- 真实账号（用户提供的 token/userid，不记录凭据）：token 登录成功；账号卡片显示“畅听”“概念”徽标与“畅听会员 · 概念会员”，每日权益卡显示到期时间与“已领取今日畅听会员”；我最喜爱 1 首、私人 FM 真实推荐、云盘 `0 B / 60.0 GB`、一起听 12 个房间、已购单曲/专辑空态均来自真实上游；登录态免费曲《千与千寻》无损 378 kbps 播放、概念会员有效时 VIP 曲《晴天》无损播放成功。详见 [v0.8.0-alpha.2 验证记录](docs/VERIFICATION-v0.8.0-alpha.2.md)。
- 构建与产物：`artifacts/YanMusicMobile-v0.8.0-alpha.2.apk`（12,762,642 字节，SHA-256 `bae0507b013230b8484aa6f9fa19d01fc23c57aaad486dd0aa7121bed058374d`）；`lintVitalRelease`、`apksigner verify --print-certs`（证书 SHA-256 `c4f751fe…1d3a`，不变）、`zipalign -c -P 16 4` 通过；版本 `0.8.0-alpha.2` / `versionCode = 9`。

### 已知限制

- **微信授权/登录真实链路未验证**：仓库与发布包不含 AppID/AppSecret/中转地址；需用户提供移动应用 AppID/AppSecret、部署中转（可用 `tools/wechat-relay/`）并注入 `WECHAT_APP_ID`/`WECHAT_RELAY_URL` 重新构建，在已安装微信的实体安卓手机完成授权与登录验收。WSA 无微信客户端。
- 手机验证码发送/登录、账号密码登录无真实手机号/密码，未做真实上游验证；写操作（云盘上传/删除、创建房间、关注/收藏写入等）未用真实账号执行。
- 真实账号为畅听+概念会员、已购与云盘为空；不代表付费/已购曲目全场景通过。
- 继承 alpha.1 未完成项：UI 逐页对照桌面、v0.7.0 退出门余项（>120s 长离线、真实网络切换、实机存储写满、后台/息屏/重建、完整自动跳过链路）、实体机/竖屏验证。

## [0.8.0-alpha.1] - 2027-01-01

v0.8 首个预览版（桌面功能与外观对齐，alpha）。在 v0.7.0 的弱网与可诊断基础上，补齐登录方式、每日权益、探索发现、我最喜爱分类、私人 FM、已购音乐、播放历史、听歌档案、我的云盘（含 SAF 上传与播放）、一起听（众乐房）、主题/主题色/字体/歌词外观与系统减少动画，并换用 YanMusic 官方应用图标。**这是 alpha 预览，不是 v0.8.0 正式门槛通过**；未完成与未验证项见下。

GitHub Release：[v0.8.0-alpha.1](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.1)（Release ID `506203209`，prerelease；APK 资产 digest `sha256:803f84ee08301206766871fcba11b46fec0a05c7c0ae2219491898fba1de3829`）

### 新增

- **登录与账号**：全屏 `YanLoginScreen` 按桌面 `Login.vue` 重构（酷狗扫码 / 手机验证码 / 账号密码 / 手动 token 四个入口；微信入口未显示）；新增验证码发送/登录、账号密码、手动 token 的协议层（AES/RSA/签名/响应解密）与 `AuthManager` 表单状态机；接入受限安全验证容器（复用既有受控 WebView，取消清空待重放动作，完成验证后仅重放一次）。
- **每日 VIP 权益**：按桌面 `/server/now`、月度领取记录、概念权益详情、领取/升级接口实现协议解析与 `AuthManager` `VipUiState`（服务器时间 UTC+8 日期、`todayClaimed` 由月记录决定、概念身份由 `busi_vip.svip` 决定、297002 视为已升级）；“我的”页登录后显示畅听/概念两张权益卡与到期文案；新增默认关闭、DataStore 持久化的 `autoReceiveVip` 设置，开启后每用户每个服务器日期最多自动尝试领取→升级一次，失败静默不阻塞播放。
- **探索发现**：`ExploreProtocol`/`ExploreManager`/`ExploreScreen` 提供歌单、排行榜、新碟上架、新歌速递、歌手五个页签（真实上游请求、加载/空/错误重试/分页）；歌单分类 chips（`/v2/special_recommend`）；新碟与已购共用专辑详情（`/v1/album_audio/lite`）；歌手详情页与关注/取消关注（`/kmr/v3/author`、`/kmr/v1/audio_group/author`、follow/unfollow）。
- **我最喜爱分类**：`FavoritesProtocol`/`FavoritesManager` 在本地歌曲收藏外新增歌手/用户/专辑/视频四类账号页签（关注列表、收藏专辑、收藏视频）；视频明确不播放。
- **私人 FM**：`PersonalFmController`/`PersonalFmProtocol`/`PersonalFmScreen`（红心/小众/速览、口味/风格/探索、喜欢/不喜欢反馈、队列末尾动态续批）。
- **已购音乐**：`PurchasedProtocol` 与 `AuthManager.purchased` 分页状态；单曲/专辑页签、本地搜索、专辑详情与播放；入口在“我的乐库”。
- **播放历史**：Room 升到 v2（`recent` 表新增 `playedAtMs`/`playCount`，`MIGRATION_1_2` 保留旧记录）；历史页支持搜索、按本地日期分组、播放次数、单条移除、二次确认清空；“统计”页签（累计/估算时长/活跃天数/复听占比、近 7 天回访、时段偏好、常听歌手、高频歌曲、最常回访专辑）。
- **听歌档案**：独立 Room 库 `yan_music_journal.db` v1 与 `JournalCalculator`/`JournalStore`/`JournalScreen`（7/14/30/90 天窗口、总播放/曲目/活跃天数/情绪标注率、时间轴、6 周表、时段与情绪分布、年度回顾、最近事件、复制摘要、清空；旧历史合成基线）。
- **我的云盘**：`CloudProtocol`/`CloudManager`/`CloudScreen`（容量、列表分页、本地搜索、排序、删除二次确认）；`CloudUploadProtocol` + `KugouClient.cloudUpload` 实现 SAF 选择音频后的五步分片上传（流式 MD5、1 MiB 分片、秒传、进度/失败提示、`/v1/add_files` 关联）；`cloud:` 曲目经 `/bsstrackercdngz/v2/query_musicclound_url` 真实取链并接入播放队列。
- **一起听（众乐房）**：`ListenTogetherProtocol`/`ListenTogetherManager`/`ListenTogetherScreen` 覆盖房间列表与分页、“发现房间/我的房间”范围（历史 + 详情校验）、已加载房间搜索与标签筛选（内容标签 + 音乐风格）、按房间号加入、创建房间（当前队列初始化）、邀请链接（桌面同格式分享文案）、成员、房间歌单与最近播放队列、本机播放房间歌曲（`room:` 授权取链，拒绝私有加密源）、跟随远端播放/暂停/切歌/seek（3s 漂移阈值）、本机控制回传房间与 6s 保护窗口、房主会话页控制、房间聊天（发送/历史/系统事件/房主开关）、点歌与待唱处理（搜索、点歌、加入/忽略）、55s 心跳、离开/结束、生命周期启停。
- **外观与歌词**：
  - 三态主题（SYSTEM/LIGHT/DARK，旧 `dark_theme` 迁移为显式模式）。
  - 主题色来源 `cover/preset/custom`、10 预设 + `#RGB/#RRGGBB`、全局主题色开关与 `AccentSettingsDialog`。
  - 全局字体与页面歌词字体（`AppFont` 系统五族 + 跟随全局，`YanMusicTheme` 改写 15 个 Material3 样式，`FontSettingsDialog`）。
  - 歌词显示：翻译开关（默认关）、字号 70%–140%、字重 W100–W900（默认 W900）、封面模糊背景（默认关，关闭时不加载封面）、已播/未播字色（默认 `#31cfa1`/`#ffffff`、12 预设、跟随封面、hex）与歌词过滤（默认正则、非法表达式不过滤、当前行被过滤回退上一可见行）。
  - 音译显示（KRC type 0/1 分离解析，缓存格式 v2→v3）、背景律动（四象限流体近似）、KRC 逐字时间与当前行逐字着色、`LyricDisplayDialog` 统一设置弹窗。
  - 系统“减少动画”读取（`ANIMATOR_DURATION_SCALE`/`TRANSITION_ANIMATION_SCALE` ≤0.01），主界面切换、底部页签、迷你播放条、队列浮层、骨架与背景律动停用/缩短动画。
- **品牌图标**：采用 YanMusic 官方图标资源（桌面 2.0.1 `build/icons/icon.png`），重切 mdpi–xxxhdpi 自适应前景/单色/通知小图标与应用内 `BrandMark`；透明背景让桌面自带 17.8% 圆角透出；`artifacts/icon-preview.png`。
- **导航**：底部页签改为“为您推荐 / 探索发现 / 搜索 / 我的乐库 / 我的”；“我的乐库”改为分区枢纽（我最喜爱 → 私人 FM → 我的云盘 → 一起听 → 已购音乐 → 播放历史 → 听歌档案）；收藏、历史为独立返回页。

### 变更

- 版本提升为 `0.8.0-alpha.1`，`versionCode = 8`；`applicationId`、签名证书不变。
- 主库 Room v1→v2（保留旧记录迁移）；新增独立听歌档案库 v1；DataStore 新增主题模式/主题色/字体/歌词显示/歌词颜色/过滤/音译/律动/自动领取 VIP 等键，读取时校验回退。
- 歌词缓存格式 v3（新增音译 `ro` 与逐字时间 `ch`），旧缓存自动失效重取。
- `PlaybackManager` 新增 `userPlay/userPause/userTogglePlayback/userSeekToFraction/userNext/userPrevious/userPlayAt` 与 `onLocalUserAction`（仅用户主动操作触发，内部同步/自动续播/重试/焦点恢复不触发），供一起听回传使用。

### 验证

- 单元测试 **176 例通过，0 失败**（v0.7.0 基线 79 例，本轮新增 97 例，覆盖登录协议、VIP、已购、探索、收藏分类、私人 FM、历史迁移与统计、听歌档案、云盘协议与上传、歌手、主题/主题色/字体/歌词显示/颜色过滤/音译/逐字、减少动画、一起听协议/房间/成员/同步/歌单/聊天/点歌/控制/历史筛选/分享等）。
- WSA（2407.40000.4.0，Android 13/API 33，全屏 1920×1080 @200dpi ≈1536×864dp）release alpha.1 实测：v0.7.0→alpha.1 无卸载覆盖升级成功（versionCode 7→8，同签名），启动不建 PlaybackService/MediaSession、不自动出声；保留 8 首队列与顺序、当前曲目《千与千寻 (钢琴纯音乐)》暂停在 00:15、收藏、深色主题、无损偏好；Room v1→v2 迁移后历史 1 条以“较早”分组保留、听歌档案独立库新建；新导航（为您推荐/探索发现/搜索/我的乐库/我的）、官方图标与版本号显示正常；探索发现真实返回 35 个歌单；我的乐库 7 项枢纽、一起听未登录门槛页、播放历史、听歌档案正常渲染；点击“播放全部”真实取链并显示“无损 · 378 kbps”进入 PLAYING。另在 v0.7.0 debug 包（含本版功能代码）目视了宽屏首页、探索发现、私人 FM/云盘/已购门槛页、播放历史/统计、听歌档案、我的页各设置项摘要、播放页 KRC 歌词与已播字色、`phone_preview` 412dp 竖屏布局。
- 连续播放：WSA 上“免费可播 · 播放全部”（8 首匿名可播曲目）在 v0.7.0 debug 包上采样 65 分钟：61 个 PLAYING 采样、自动跨曲 20 次共 21 首次、PSS 128–136 MB，期间两次因 WSA 宿主窗口失焦触发 `abandonAudioFocus()` 暂停（13:04:57、13:44:05，外部原因），最长单段连续 36 分 26 秒；alpha.1 release 包采样 45 次、自动跨曲 7 首，受宿主窗口失焦/收起多次暂停，最长单段约 15 分 43 秒。**单段连续 60 分钟 / 20 首未在 alpha.1 release 上拿到**，详见 [v0.8.0-alpha.1 验证记录](docs/VERIFICATION-v0.8.0-alpha.1.md)。
- 构建与产物：`artifacts/YanMusicMobile-v0.8.0-alpha.1.apk`（12,680,442 字节，SHA-256 `803f84ee08301206766871fcba11b46fec0a05c7c0ae2219491898fba1de3829`）；`lintVitalRelease`、`apksigner verify --print-certs`（证书 SHA-256 `c4f751fe…1d3a`，与 v0.7.0 相同）、`zipalign -c -P 16 4`、release 清单无 debug 接收器均通过。

### 已知限制

- **微信扫码登录未实现入口**：依赖桌面服务端 WeChat Open Platform 凭证，方案待定（ADR-006），不以假入口占位。
- **真实账号上游未验证**：登录（验证码/密码/token/扫码）、VIP 领取与升级、已购音乐、云盘列表/上传/取链、一起听（房间/成员/同步/聊天/点歌/控制/历史）、关注与收藏写入均只通过合成夹具单测；测试账号无付费权益，未做真实账号全流程验收。
- **v0.7.0 退出门仍未全部通过**：>120s 长离线保持暂停、后台/息屏/Activity 重建复测、真实 Wi‑Fi/蜂窝切换、实机存储写满未完成；本版新增连续长播采样（见验证记录），但仍不等同于完整真机矩阵。
- **UI 逐页对照未完成**：包括登录页在内的全部新增/改造页面尚未逐页与桌面端截图对照；竖屏仅 `phone_preview` 调试预览，未在实体手机/平板验证；桌面设置页的写真透明度/自动轮播/自动收起（移动端无写真模式）与桌面歌词窗口（平台不适用）未实现。
- 歌词背景律动为四象限旋转 + 模糊近似（无 SVG turbulence 置换）；逐字歌词仅二元切换无字符内渐变；音译/翻译逐字未实现。
- 云盘上传前曲库自动匹配、多文件/批量/队列/断点续传未做；一起听仅支持众乐房（自习室桌面已下线）；一起听房间搜索/标签为已加载数据本地筛选。
- 继承 v0.4–v0.6 缺口：真实试听片段、真实 `20028` 成功验证、封面磁盘缓存、歌词启发式匹配等仍未补齐。

## [0.7.0] - 2026-12-31

弱网与可诊断版。把播放失败从“把异常原文显示出来”推进到“可分类、有限重试、可取消、可恢复、可脱敏导出”；计划 2026-12-30，实际交付 2026-12-31（晚 1 天）。

GitHub Release：[v0.7.0](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.7.0)（Release ID `505371047`，prerelease）

### 新增

- **统一错误模型**：`PlaybackErrors.kt` 新增 `PlaybackErrorKind`、`PlaybackFailure`、`PlaybackErrorPolicy`。把 Kotlin/Java 异常、酷狗业务码、HTTP 状态和 `MediaPlayer` `what/extra` 映射为分类、用户文案与下一步；原始码、HTTP 状态和异常类名只进脱敏诊断。UI 只显示受控标题/说明/动作，不再把 HTTP 码或异常原文直接丢给用户。
- **有限重试和退避**：每曲每轮初始后最多重试 2 次，退避基准 1s/2s/4s/8s 封顶，±25% 抖动；重试任务可取消并按播放代次校验。稳定播放 3 秒后才清空本曲重试/连续失败预算，防止“准备成功但立刻失败”循环。准备超时 45s，进度停滞 25s 进入超时失败。
- **自动跳过上限与不回绕**：自动续播路径连续失败最多跳过 3 首；`advanceAfterFailure` 不再从队尾绕回，持续失败停在终态并保留队列。用户主动点播/切歌失败时不静默跳过；手动“重试播放”重置本曲预算、使用新 lease、不改队列。
- **地址刷新与预取有界**：地址过期/CDN 拒绝强制刷新当前曲目的 lease 并清空旧预取，下一首不复用过期地址；无网络不预取；预取失败不打断当前曲，同曲每轮最多 3 次、2s/4s/8s 退避（封顶 30s），解决 v0.7 实现过程中发现的“预取失败每个 tick 重发”问题。
- **网络监听与离线恢复**：新增 `NetworkMonitor`、`ACCESS_NETWORK_STATE`。播放中掉线进入 `waitingForNetwork`（界面与通知“等待网络恢复”，记录位置、停引擎）；恢复后 <120s 自动重新取链从原位置继续，≥120s 保持暂停并提示需手动播放。暂停/失去音频焦点会取消等待；本地曲目、空闲/终态不因网络回调改变播放状态。
- **脱敏诊断**：新增 `DiagnosticLog`（最多 120 条内存环）、`DiagnosticEvent`、`DiagnosticsSnapshot`（JSON schemaVersion 1）和 `DiagnosticsRedactor`；启动、失败分类、重试调度、跳过、网络变化、存储写失败、歌词/预取失败等事件入环。“我的 → 诊断与导出”显示引擎/音频输出、当前曲目身份、队列/版本、最近错误分类/重试次数、最近事件；系统 `CreateDocument` 保存到用户选择位置，不自动上传、不接第三方统计或崩溃 SDK。
- **脱敏规则**：URL 只保留 scheme/host/path（丢弃查询和片段），`content://` 替换 `<local-content-uri>`，对 token、cookie、dfid、mid、signature、accesskey、qrcode、userid、guid、authorization、password、secret 等键值及 Cookie 头替换 `<redacted>`；清理控制字符、限制长度。事件/当前曲名/错误文案/导出 JSON 统一清洗，本地曲目只输出 `local`、不输出 URI。
- **调试故障注入**：`DebugFaults` 支持解析边界注入 timeout/http403/http503/missing/cdn/region/rights/auth/decode、延迟和一次 CDN 中断；`MusicActivity` 支持 debug-only 的定时网络切换；另在 `src/debug` 提供仅 Debug 的故障广播接收器（含 `network_down/network_up/seek_end/clear`），便于播放中验收。Release 不含该接收器（已扫描清单 0 命中），release `BuildConfig.DEBUG=false`，无界面入口。
- **播放页错误 UI 修复**：宽屏错误块出现时与进度条/控制区重叠、遮挡“重试播放”的问题已修复：状态出现时缩小封面，左侧信息列可滚动；错误提示包含分类标题、下一步和重试次数；迷你播放器/通知同步显示等待网络或错误分类。

### 变更

- 版本提升为 `0.7.0`，`versionCode = 7`；`applicationId`、签名证书不变；Room/DataStore schema 未变，无新增加密/账号数据字段。
- 新增 `PlaybackErrors.kt`、`Diagnostics.kt`、`DiagnosticsUi.kt`、`NetworkMonitor.kt`、`DebugFaults.kt`；`KugouClient` 的解析/歌词请求改用可取消的 OkHttp 异步路径，歌词失败同样进入错误分类；`CatalogViewModel` 错误文案不再显示异常原文。
- `PlayerSnapshot` 新增运行时网络/错误/重试字段，`LibraryStore.savePlayer` 不持久化这些运行时字段；新增 `ACCESS_NETWORK_STATE` 权限（仅用于网络监听，不读取/记录设备或网络标识）。

### 验证

- 单元测试 **79 例通过，0 失败**：新增 `PlaybackErrorsTest` 11 例（错误/业务码/HTTP/CDN/MediaPlayer 码、退避与抖动、离线阈值、预取冷却、策略常量）与 `DiagnosticsTest` 7 例（脱敏、120 条环、本地/在线身份、快照 JSON）；既有 61 例继续通过。`lintVitalRelease` 通过；`apksigner`/`zipalign -c -P 16 4` 通过。
- Release 包 11,952,022 字节，SHA-256 `e8eea4ab7d46696e865108d16ff05d4415f40a8b68c8f5e953ad9a84699d9230`，证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`；`aapt2 dump badging` 为 `versionCode=7`/`versionName=0.7.0`，ABI `arm64-v8a/armeabi-v7a/x86/x86_64`；release 清单无 `DebugFaultReceiver`/`DEBUG_FAULTS`。
- WSA 故障注入实测：`timeout:2` 两次失败后第 3 次成功（退避约 0.85s/1.64s）；持续超时共 3 次尝试后终态、界面显示 2/2 次重试；点击“重试播放”后新取链成功；`rights`/`missing`/`http403`/`region`/`auth`/`decode` 各只有 1 次尝试且分类/下一步正确；CDN 中断在 20:42:21.766 触发 `URL_EXPIRED`，约 1s 后新取链并恢复 `PLAYING`；3 秒高延迟下单次取消不产生迟到播放，再次播放成功。
- 网络：Debug 注入掉线 8s 后界面进入“等待网络恢复”，恢复日志 20:41:06.713 起新 load start/resolved/playing；约 4s 后宿主窗口失焦导致音频焦点丢失、暂停（见限制）。`NetworkMonitor` 回调与离线阈值策略单测通过。
- 诊断导出：Debug 导出 1632 字节、Release 升级后导出 1329 字节；Release JSON 为 `buildType=release`、队列 8/索引 0/position 16684/qualityPreference=无损，原始 JSON 扫描无 `https?://`、`content://`、token/cookie/dfid/mid/signature/accesskey/qrcode/userid/guid/authorization/password/secret。
- 升级：公开 v0.6.0 → v0.7.0 覆盖安装通过（versionCode 6→7）；保留 8 首队列、当前曲目、16.684s 暂停进度、收藏（取消收藏图标）、深色主题与无损偏好；启动后无 PlaybackService/MediaSession、不自动播放；进入播放页后 release 实际取到“无损 · 378 kbps”。
- 快速操作：连续 4 次下一首 + seek + 两次播放切换无崩溃/ANR，旧加载被代次取消，最终单一稳定播放曲目。

### 已知限制

- **完整退出门未全部通过**：连续 3 首自动跳过并在第 4 首/队尾停止的完整链路未在 WSA 跑完（正常自动续播和多曲失败重试已部分观察，但第 2 次失败后宿主失焦取消了重试）；跳过上限当前只有策略单测和代码路径，不是完整真机结论。
- 离线 ≥120s 恢复后保持暂停不自动出声未在 WSA 实测（仅阈值单测）；实际只测了 8s 离线自动恢复。
- 60 分钟/至少 20 首稳定网络连续播放未完成；v0.7 的切后台/息屏/Activity 重建未重跑。WSA 在无可见窗口时按设计停止媒体播放，且测试期间宿主窗口（用户其他前台应用）多次夺取音频焦点；这些属于测试环境限制，但未完成项仍不计作通过。
- 真实 Wi‑Fi/蜂窝切换、实机存储写满未测（WSA 无蜂窝；存储写满仍为 `SQLiteFullException` 单测）；v0.6 的无效 Private DNS 离线模拟未重跑；真实上游超时/403/缺字段等主要由注入覆盖。
- 只验证 WSA 1280×720dp 窗口；v0.7 未重跑 412dp 窄屏与紧凑横屏故障 UI；没有实体手机/平板。
- 诊断事件只在内存，进程退出丢失；未验证保存到 Download 之外的文档提供器；不持久化崩溃/ANR 日志、不自动上传。
- 继承 v0.4/v0.5/v0.6 缺口：测试账号无付费权益、真实试听、真实 20028 成功验证、真实断网形态、封面磁盘缓存、歌词启发式匹配等仍未补齐。
- 桌面端 9 项侧边栏功能、畅听/概念 VIP 领取、主题/字体/动效对齐属于 v0.8/v0.9 前置门槛（见路线图 §4.1），不在本版本范围。

## [0.6.0] - 2026-12-29

歌词与播放页版。把全屏播放页从“有歌词区域”补成可正常听歌的页面：KRC/LRC 行级歌词与翻译、按曲目缓存与取消、真实音质/封面状态、队列面板和长列表/小屏布局。

### 新增

- **KRC/LRC 解析**：`Lyrics.kt` 实现 KRC 解码（Base64 → 跳过 4 字节 → 16 字节循环 XOR → zlib inflate → UTF-8）、行级 `[start,duration]` 时间解析和逐字标签剥离；普通 LRC 保留多时间标签、厘秒/毫秒与 `[offset:]`。不实现逐字动画、桌面歌词或特效。
- **行级翻译**：KRC `[language:...]` 内的 JSON 翻译按 timed line 索引逐行合并；缺失、Base64/JSON 损坏或行数不匹配时隐藏翻译，绝不把错位翻译贴到其他行。修复了“无翻译”被当成有词结果或原曲歌词硬贴到伴奏上的风险。
- **歌词身份匹配**：搜索带标题、hash 和时长；`LyricMatcher` 规范化标题（忽略括号版本说明、大小写、空白和标点），已知歌手优先（支持多歌手交集、常见简繁一字差异），按上游 `score`、时长差和 KRC 类型排序。错歌/同名翻唱/时长容差超限的候选被拒绝；明确纯音乐/伴奏/钢琴曲元数据直接显示纯音乐说明；对英文/中文纯音乐占位行做识别。
- **歌词缓存**：`LyricCache` 按 `hash:duration` 缓存解析结果和翻译，默认最多 80 首、TTL 72 小时，存入 `cacheDir/lyrics`；超出按最近最少使用淘汰，损坏/版本不符/超大文件按未命中并清理，`FAILED` 不缓存。使用 epoch 保证“清理缓存”后旧请求不会把结果写回。
- **取消与串词保护**：歌词请求使用可取消的 OkHttp `enqueue`；切歌、重试、seek 取消旧请求并推进请求代次。旧请求的迟到结果无法覆盖当前曲目；播放器初始加载、切歌、移除当前项和清空队列会重置歌词状态。刷新已有歌词失败时保留当前歌词并提示，首次失败显示失败态与重试。
- **播放页状态与 UI**：区分加载中、有词、翻译缺失自动隐藏、无匹配歌词、纯音乐、本地无歌词、请求失败；“重试歌词”/“重新加载歌词”按钮与更多菜单的“重新加载歌词”“清理歌词缓存”。有翻译时减少可见行数；高亮行由位置驱动，暂停/继续/seek/切歌立即重算；暂停时 tick 不重复写状态。
- **真实封面与音质**：封面缓存从“120 个条目”改为按解码位图 `allocationByteCount` 计上限 32 MiB，输入上限 6 MiB、解码长边不超过 1024px；失败仍使用统一占位。播放页继续使用实际取链徽标；实测偏好 LOSSLESS 但免费匿名源返回 128 kbps 时显示“标准 · 128 kbps”，不伪造无损。
- **队列面板**：新增 `playAt(index)`，点击队列项保留原队列/随机历史/有效的下一首标记，不再重建队列；队列打开时自动滚动到当前项。移除、清空、跳转与“下一首播放”保持一致；“播放全部”使用完整搜索结果。
- **布局修正**：长歌名/长歌手补显式行高，修复宽屏两行标题重叠；紧凑/宽屏有翻译时控制歌词可见行数；长文本省略。验证 412dp 窄屏、紧凑横屏和 1280×720dp 宽屏均不遮挡控制。

### 变更

- 版本提升为 `0.6.0`，`versionCode = 6`，保持 `applicationId = com.yanmusic.mobile`、同一签名证书；Room/DataStore schema 未变。
- 未新增 Gradle 依赖；没有新增原生库，APK 仍仅含 AndroidX `libandroidx.graphics.path.so` 与 DataStore 的 `libdatastore_shared_counter.so`。
- 播放页更多菜单承接歌词刷新/缓存清理；歌词加载与音频取链解耦，歌词标签状态不写入 Room。

### 验证

- 单元测试 61 例通过：新增 `LyricsParserTest` 13 例（KRC 解码真实合成样本、行级翻译对齐、翻译缺失/行数错位、长文本上限、LRC offset、纯音乐判定、错歌/翻唱/时长过滤、简繁歌手、上游 score、缓存往返）与 `LyricCacheTest` 6 例（TTL、LRU、清理 epoch、损坏文件、失败不缓存、曲目键）；既有 42 例继续通过；`lintVitalRelease` 通过。
- 真实在线歌词：免费《前前前世 (Movie ver.)》《Shape of You》加载 KRC 日文/英文原词与中文翻译；《稻香》现场版加载 KRC 但无翻译时只显示原词；《后来 (DJ版)》因时长/身份不匹配显示“暂未找到匹配的歌词”；《夜的钢琴曲5（钢琴曲）》显示“纯音乐，请欣赏”；本地 WAV 显示本地无歌词。真实曲目均返回 KRC；LRC 回退由单测覆盖，未遇到在线 KRC 失败回退 LRC。
- 同步：暂停、继续、暂停中 seek 后进度与高亮一致；快速切歌（前前前世 → Shape of You → 前前前世，约 0.3 秒内）最终只显示最后一首的日文歌词，没有串到 Shape of You。`dumpsys media_session` 在暂停/恢复时状态与位置一致。
- 失败与缓存：通过 WSA 临时无效 Private DNS 制造真实 DNS 失败；无缓存时先显示“歌词加载中”（占位封面、控制可用），随后失败态与“重试歌词”；恢复 DNS 后重试成功并重建缓存。离线重启且歌词缓存命中时直接显示缓存歌词和翻译、封面缺省占位、无空白阻塞。播放中触发歌词刷新失败时旧歌词保留、音频继续（MediaSession 仍为 `PLAYING` 且位置推进）。
- 队列：队列点击跳转保留队列；`播放全部`后队列 30 首与搜索 30 条一致；`下一首播放`插入项出现在当前项之后，按下一首实际播放且歌词随之切换；移除、清空有效；127 首长队列（30 真实搜索 + 95 长标题/长歌手 Debug Room 合成 + 2 本地 WAV）自动滚动到当前项并可滚到末尾跳转本地曲目。
- 布局：412dp 窄屏预览、320dpi 紧凑横屏（临时设置后已恢复 200dpi）与 WSA 1280×720dp 宽屏均验证控制条可见、不被歌词遮挡；窄屏有翻译时当前行与翻译可见；横屏紧凑正文可滚动到歌词。
- 升级：公开 v0.5.0 → v0.6.0 覆盖安装通过（versionCode 5→6），保留 30 首队列、当前索引、73.9 秒暂停进度、收藏、LOSSLESS、深色主题；启动后无 MediaSession/PlaybackService、不自动播放；进入播放页后新 KRC 翻译与真实 128 kbps 徽标正常。
- 签名 release：11,902,776 字节，SHA-256 `69c77f4f429d3abf0287f1b28a2e333e449ed5ae5b11e4e67b18c2fa5be5ea7d`，v2 签名与 16KB zipalign 通过，证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`。

### 已知限制

- 本轮真实在线曲目都返回 KRC，未触发“KRC 失败回退 LRC”的实际链路；普通 LRC 无翻译属于上游格式限制。
- 歌手/标题匹配是启发式：已知歌手需至少一项相符（近似一字差异可接受），错歌时宁可显示无匹配；异常改名/罗马音/翻唱可能漏匹配。标题或专辑带“纯音乐/伴奏/钢琴曲”等标记的曲目会在联网前按纯音乐处理，可能误判某些合集。
- 封面只有内存缓存，无磁盘图片缓存；离线重启后封面为占位，歌词才可能命中磁盘缓存。缓存位于系统 `cacheDir`，不保证永久保留。
- 离线通过无效 Private DNS 在 WSA 上模拟 DNS 失败，不是拔网线或飞行模式物理断网；WSA 虚拟以太网在飞行模式下仍保持连通，因此不能宣称覆盖所有离线形态。
- 127 首队列包含 95 条合成长标题记录（Debug Room 注入），不是全部来自酷狗；30 条真实搜索“播放全部”另行验收。没有实体手机/平板硬件，布局来自 WSA、412dp 预览和临时密度设置。
- v0.6.0 只重跑了最近的 v0.5.0→v0.6.0 覆盖升级；v0.3.0/v0.4.0→v0.5.0 链已在 v0.5.0 验证，未再次直接测试到 v0.6。
- v0.4 的付费权益、真实试听、真实 `20028` 成功路径缺口及 v0.5 的存储/SAF 限制继续存在，未在本轮补齐。

## [0.5.0] - 2026-12-29

记住状态版。把 v0.1–v0.4 的小型 SharedPreferences 快照迁到 Room + DataStore，并补齐真实本地 SAF 播放、进度节流、损坏隔离和多个公开版本覆盖升级验收。

### 新增

- **Room 1 存储**：新增 `tracks`、`favorites`、`recent`、`queue`、`playback_state` 五张表和 `StateDatabase`（version 1，`exportSchema=true`，导出 `app/schemas/.../1.json`）。只存身份/展示快照、顺序和播放状态，绝不存播放地址或账号凭据。
- **DataStore 1 设置**：主题与音质偏好写入 `yan_music_settings.preferences_pb`；与音乐库分离，迁移和损坏恢复互不连带。
- **旧数据迁移**：`LegacySnapshotParser` 从 v0.1–v0.4 的 `yan_music_library` 逐表解析；缺 albumId 的 v0.3 记录和带 albumId 的 v0.4 记录都兼容。逐表问题只跳过该表或坏条目，保留其他可读部分并记录 warning；旧 prefs 不删除，迁移成功才写 `migration_v5_done`。
- **启动恢复为暂停**：首次启动、冷启动、强杀和 Android 重启都从 Room/DataStore 恢复队列顺序、当前曲目、暂停位置、播放模式、音质/主题和强制下一首，但保持暂停，不自动出声。
- **进度与最近播放**：每 5 秒节流写一次位置；暂停、切歌、退到后台、服务移除时补一次完整状态。最近播放仍只在播放器真正开始播放后记录，点击、取链失败、播放失败都不会新增。
- **损坏隔离和明确提示**：
  - Room 读取前先做只读 `integrity_check`，避免底层 SQLite 自动删库造成无声丢失；
  - 逐表损坏时用 `StateDatabaseSalvager` 抢救其他可读行，只重建损坏表；
  - 整库无法读取时隔离并重建，主题/音质设置保留，启动弹窗明确说明哪些表无法恢复；
  - 迁移失败时保留旧 prefs 作为回退并在下次启动重试；DataStore 损坏回退默认设置并提示；
  - SQLite 写入失败（含模拟磁盘写满）只提示“本次改动可能未保存”，不崩溃。
- **真实本地 SAF 播放**：修复 MediaPlayer 旧 `/proc/self/fd/N` 路径在 Android 13 上 `EACCES` 的问题，改用 `MediaPlayer.setDataSource(Context, Uri)` 读取持久化 `content://` URI。真实 WAV 导入后可播放，重启后仍可播；文件被删除时曲目保留，界面显示“本地不可用”或“不可用”徽标，并给出重新导入提示。
- **恢复提示 UI**：启动时的迁移/损坏/写满恢复提示改成一个可确认的 Material 对话框，不再只依赖瞬时 Toast。

### 变更

- 版本提升为 `0.5.0`，`versionCode = 5`，保持 `applicationId = com.yanmusic.mobile`、同一签名。
- `LibraryStore` 成为持久化门面：启动时阻塞等待一次 Room/DataStore 读取，之后的写入经顺序通道在 IO 线程执行并串行落库；写入失败节流提示。
- 新增依赖：Room 2.6.1（KSP 2.1.0-1.0.29）、DataStore Preferences 1.1.1；单元测试新增 Robolectric 4.14.1 与 `androidx.test:core` 1.6.1。APK 不包含 libmpv/Rust 原生库，但 DataStore 1.1.1 会带入 `libdatastore_shared_counter.so`（四种 ABI）。

### 验证

- 单元测试 42 例通过：新增 `StorageMigrationTest` 6 例、`StateRepositoryTest` 2 例、`LibraryStoreFailureTest` 1 例；覆盖旧快照全表与坏表/坏条目、v0.3 缺字段、Room/DataStore 往返、删除 favorites 表只重建该表、SQLiteFullException 写失败；`lintVitalRelease` 通过。
- v0.4 debug → v0.5 debug 真实旧数据迁移：Room 中 8 首队列、1 条收藏、2 条最近、当前索引 4、进度 9845ms、SHUFFLE；DataStore 为 LOSSLESS + 深色；冷启动/强杀后保持不变且暂停。
- 公开包升级链：v0.3.0→v0.5.0、v0.4.0→v0.5.0 均通过覆盖安装，收藏 1/最近 2/队列 8/进度/模式/无损/深色全部保留并停在暂停态。
- Android 重启：WSA `adb reboot` 后队列 8 首、当前曲目、进度、随机模式与深色主题恢复为暂停；无 MediaSession、无 PlaybackService、无 `YanMusic:playback` 唤醒锁，不自动播放。
- 空队列：清空队列并强杀重启不崩溃、不出现迷你播放器；收藏/最近仍在。
- 损坏：删除 favorites 表后启动只重建收藏并弹窗提示，最近/队列/当前本地曲目均保留；把整个 DB 文件写成非 SQLite 内容时先隔离再重建并弹窗提示，设置仍保留。
- 本地文件：真实系统文件选择器导入 3 秒 WAV，导入成功并播放，强制停止重启后仍可播；从 Download 删除文件后重启显示“本地不可用”与原因，列表保留。另用无效本地 URI 验证坏条目和收藏徽标。
- 签名 release：11,886,392 字节，SHA-256 `acf16cd43742b9caa5223bf8157df88019c48d18a7a5a0facc88d77721d23519`，v2 签名与 16KB zipalign 通过，证书 SHA-256 不变。

### 已知限制

- 真实系统级“撤销已持久化 URI 授权”没有单独测试；文件缺失与无效 URI 使用了同一条读取检查路径。
- 磁盘写满只有故障注入单测，没有把 WSA 磁盘填满做实机压力测试。
- 表级损坏能保留其他表；如果整个 Room 文件完全无法读取，不可读的 Room 表只能重建，DataStore 设置会保留，并通过对话框提示。
- v0.1.0/v0.2.0 安装包未再次覆盖到 v0.5.0 实测；同格式旧快照由迁移单测覆盖。v0.4.0 已记录的付费权益、真实试听、真实 `20028` 验证缺口仍未补齐。
- `LibraryStore` 启动读取会阻塞主线程等待一次本地 IO；数据规模是数百条曲目以内，后续大数据量需改成异步启动状态门。

## [0.4.0] - 2026-12-29

登录与权益版。在匿名播放保持可用的前提下，补上真实扫码登录、设备注册、按账号权益取链和受限安全验证容器。

### 新增

- **酷狗扫码登录**：使用概念版（lite，appid 3116）真实 `/v2/qrcode` 与 `/v2/get_userinfo_qrcode`；上游直接返回二维码 PNG，不引入 ZXing；界面区分加载、等待、已扫码、成功、过期和错误。登录可选，匿名路径保持完整。
- **设备注册与权益取链**：首次取链前注册 24 位 `dfid`；匿名与登录会话分别按真实档位请求标准 128、HQ 320、无损 FLAC。取链失败才降级；界面显示 CDN 返回的实际码率与格式，不再把音质偏好当作实际档位。
- **账号卡片与资料**：显示酷狗昵称、头像、会员/已登录状态和账号会员状态；支持重新加载资料、切换账号与退出登录。登录成功和失效通过 Toast 与卡片状态反馈。
- **Android Keystore 密文存储**：账号 token 与设备标识使用 AES-256-GCM 加密保存，SharedPreferences 仅保存密文，`allowBackup=false`；加密失败不降级明文。退出、切号、失效清除账号会话，保留设备标识、收藏和队列。
- **账号生命周期处理**：登录/切号/退出会作废旧预解析与当前流，保留队列当前曲目；失败可重新按新会话判断权益。`20018` 会清除会话并显示“登录已失效，请重新扫码登录”。
- **受限酷狗安全验证容器**：`20028` 且带 `ssa-code` 时打开酷狗官方 HTTPS 验证页；只允许 `kugou.com` 子域作为顶层导航，无 JavaScript 桥，禁止文件/内容访问、下载与混合内容；支持取消、超时关闭和用户明确触发的一次重试，不自动循环。
- **实际取链签名**：概念版 `/v5/url` 除 `key` 外还需要 Android 签名；签名覆盖包含 `key` 在内的全部查询参数。修正后免费曲目恢复真实取链。
- **试听标记路径**：完整取链失败后请求试听入口；只有上游明确标记非完整音频或时长明显短于曲目时才标记“试听片段”，不把上游返回的完整文件冒充试听。

### 修复与调整

- 修正播放页在没有任何音质/来源徽标时提前返回、导致 VIP/付费拒绝的错误文案不可见的问题；错误文案现在独立于徽标显示。
- 迷你播放器在未取得有效流时显示“未取链”，不再显示音质偏好冒充实际档位；试听流会追加“试听片段”。
- 音频错误分类新增 `errcode` 解析：`20018` 登录失效、`20028` 安全验证、`35104`/`31863` 权益与音质限制、`20006` 签名校验失败、`20010` 参数不完整等不再混成同一条“权益不足”文案。
- 版本提升为 `0.4.0`，`versionCode = 4`，保持 `applicationId = com.yanmusic.mobile` 与同一签名。
- Debug 构建增加两个仅验收用的 Intent 入口（`verification_preview` / `expire_session_preview`）；Release 构建运行时禁用，不影响普通用户路径。

### 验证

- 单元测试 33 例通过：`KugouClientTest` 7 例、`KugouProtocolTest` 12 例、既有引擎/参数测试 14 例；`lintVitalRelease` 通过。新增固定签名向量、song URL 最终签名、二维码参数与状态解析、设备生成规则、AES 向量、权益错误分类、试听判定、验证 URL 策略和 Track 新字段持久化断言。
- WSA Android 13 真实链路：应用二维码由参考实现的桌面登录态模拟“另一台设备扫码授权”，应用轮询状态 4、保存 Keystore 会话并加载昵称/头像；设备注册返回 24 位 `dfid`。不是用实体酷狗 App 摄像头扫描。
- 播放：匿名验证 128/320/FLAC；登录但无会员验证 128/320/FLAC 与无损受限曲目降级到实际 128；VIP/付费曲目在匿名与登录后均显示权益不足。
- 生命周期：账号会话在强制停止/重装 debug 后恢复；退出后 `session_v1` 删除、播放与前台服务停止、队列和当前曲目保留；切号先清除旧会话；用真实 `20018` 响应验证失效清理和持久错误提示。
- 本地扫描：debug 可读的 `yan_music_auth.xml` 仅有 `device_v1`/`session_v1` 密文，账号 token、签名参数与取链路径未出现在 prefs 或 logcat；退出后只剩设备密文。
- 安全验证容器：Debug 预览验证了超时、关闭、重试按钮禁用和域名拦截。用预览 eventid 打开的官方页尝试跳转 `a.app.qq.com` 时被拦截并显示提示；真实 `20028` 事件及验证成功后的重试未复现。
- 签名 release：11,348,615 字节，SHA-256 `489383ca57729ad5712ea79114b97319ffe9bf0c57c764a883d3edf65a8eb85d`，APK Signature Scheme v2 与 16KB zipalign 通过，证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`。
- v0.3.0 → v0.4.0 覆盖升级通过：versionCode 3→4，原有深色主题、当前曲目和队列恢复为暂停态；升级后的旧 Track（没有 albumId/albumAudioId）仍能在 v0.4 匿名取链播放。

### 已知限制

- 测试账号没有会员或已购内容（`vip_type=0`、已购歌曲/专辑为 0），**“已登录且有付费权益”未验证**；未领取会员、未购买歌曲。
- 抽样付费曲目没有从试听入口返回真实短片段；试听显示只有单元测试，未完成真机试听播放验收。
- 真实 `20028` 未触发；受限容器对真实验证成功/重试的有效性未验证，且官方预览页跳转到非酷狗域名时会被当前严格域名策略拦截。
- 登录协议依赖上游未公开接口，可能随酷狗更新失效；仅实现扫码登录，没有手机号验证码登录。
- WSA 的通知栏/锁屏实体交互、真实耳机/蓝牙/来电等硬件门槛仍沿用 v0.3 的已知限制。

## [0.3.0] - 2026-12-28

后台可控版。在 v0.1/v0.2 已有前台媒体服务与平台 `MediaSession` 的基础上，统一音频焦点、资源和通知权限的行为，使界面、通知、锁屏媒体会话和媒体键真正落到同一个播放状态上。

### 新增

- 界面、通知、MediaSession 与媒体键的所有播放/继续入口统一申请音频焦点。临时抢占会在“失焦时确实正在播放当前已加载曲目”的情况下于焦点恢复后自动继续；永久失焦必须由用户再次播放；`CAN_DUCK` 时降低音量而不暂停。
- 暂停、停止、音频输出断开（`ACTION_AUDIO_BECOMING_NOISY`）和最终失败会释放音频焦点；播放/缓冲期间持有 `PARTIAL_WAKE_LOCK`，暂停、停止、失败及服务销毁时释放。
- Android 13+ 通知权限按需解释：首次真正播放时先显示应用内说明，再由用户触发系统权限请求。拒绝后播放继续、通知栏控制不可用；“我的”页保留说明和系统通知设置入口。
- 通知动作拆为明确的 `ACTION_PLAY` / `ACTION_PAUSE`，加上上一首、下一首、停止；`ACTION_STOP`、清空队列和最终失败会销毁前台服务、移除通知并释放 MediaSession。
- 服务清单声明 `stopWithTask="false"`，`onStartCommand` 返回 `START_NOT_STICKY`；暂停保留媒体会话但释放重点资源；进程被系统结束后恢复为暂停态，不自动出声。
- “我的 → 关于”修正播放内核文案为实际使用的 Android MediaPlayer，不再显示 libmpv。

### 变更

- 版本提升为 `0.3.0`，`versionCode = 3`，保持 `applicationId = com.yanmusic.mobile` 和同一签名，支持从 v0.2.0 覆盖安装。
- 音频焦点与 becoming-noisy 广播的接收从 `PlaybackService` 移到进程级 `PlaybackManager`，避免界面与通知走两套焦点状态；服务只保留系统会话、通知和播放期间 CPU 锁。
- 暂停时保留低优先级的前台会话以便锁屏/通知/蓝牙恢复，但不再持有音频焦点或 CPU 锁；这是对路线图“前台服务只在播放/缓冲期间存在”一句的有意取舍，完整原因与替代方案见 `docs/DECISIONS.md`。

### 验证

- 单元测试 4 个测试类共 21 例全部通过；`lintVitalRelease` 通过。
- WSA / Android 13 验证：通知权限先解释再申请、系统弹窗拒绝后播放继续、拒绝后“我的”提示卡片可打开系统通知设置并在开启后消失；MediaSession 暂停/继续、通知动作暂停/播放/下一首/停止；独立焦点探针下的临时抢占自动恢复、永久抢占不自动恢复、可降低音量抢占保持播放；CPU 锁状态随播放/暂停变化。
- 签名 release 包播放中强制结束进程后重新打开：恢复到当前曲目和播放按钮，无会话/服务/焦点/CPU 锁残留，不自动出声；Activity 因显示密度变更销毁重建后，进程、MediaSession 与 CPU 锁保持，未重新取链或初始化引擎。
- 签名 release 包息屏连续播放验收：33 次每分钟采样全部为 `Asleep` 与 `state=3`（采样跨度 32 分 06 秒），期间自动切歌 9 次、跨 8 首不同歌曲，9 次均使用预解析流。
- v0.2.0 → v0.3.0 覆盖升级通过，版本码从 2 到 3，队列、当前曲目和暂停态保留，没有自动播放。
- 签名 APK：11,299,463 字节，SHA-256 `a54300c9116af5949ccee3da22d76e510835688fb86ec67c43b69b5a8ea1ca61`，v2 签名与 16KB zipalign 通过；未新增依赖或原生库。
- 详细逐项记录见 `docs/VERIFICATION-v0.3.0.md`。

### 已知限制

- WSA 的窗口化环境没有可用的 Android 通知栏/锁屏界面和最近任务列表；通知按钮真实点击、锁屏显示和最近任务划卡仍需实体设备验收。本轮通过系统通知记录、动作 Intent 与 MediaSession 命令验证同一会话和动作处理。
- 真实来电、实体有线/蓝牙耳机断开尚未测试；焦点抢占由独立测试探针模拟，`ACTION_AUDIO_BECOMING_NOISY` 无法从 ADB 注入。
- 登录、会员/试听权益、完整音质矩阵仍属于 v0.4.0；Room/DataStore 迁移仍属于 v0.5.0。

## [0.2.0] - 2026-12-28

连续播放与真实内容版。v0.1.0 的基础播放能力保持不变，重点补齐公开歌单、队列语义、预解析、随机历史与升级验证。

### 新增

- 首页“推荐歌单”货架：请求酷狗实时推荐歌单，显示真实封面、创建者与播放量；点击进入歌单详情，支持分页加载歌曲和“播放全部”。
- 歌曲“更多”菜单（首页卡片、搜索与歌单列表）：下一首播放、加入播放队列、收藏/取消收藏。
- “下一首播放”直接插入当前曲目之后并设为强制下一首，随机模式下也优先播放；“加入播放队列”追加到末尾；队列面板新增“清空”。
- 随机播放历史栈（最多 100 条）：随机下一首/自动续播/下一首播放时记录当前曲目，上一首优先回到历史；删除曲目时重映射或清空无效历史索引。
- 下一首预解析：当前曲目播放超过 8 秒后最多预解析一首下一首（列表循环的下一首或强制下一首），10 分钟过期；队列、音质、模式、曲目变化时作废；切歌时优先消费预解析结果；预解析失败静默降级到正常取链。
- 自动续播按加载 generation 防重入；加载后立即结束仍按失败重试/跳过名额处理，不无限循环。
- 修复进入歌单详情后点击一级标签“推荐”无法回到首页的问题；系统返回键现在优先后退歌单详情。

### 变更

- 版本提升为 `0.2.0`，`versionCode = 2`，保持 `applicationId = com.yanmusic.mobile` 与同一签名密钥，支持从 v0.1.0 直接覆盖安装。
- 歌曲操作对话框宽度收敛为最大 430dp，适配平板横屏与手机竖屏。
- 歌单详情、歌单歌曲和操作按钮沿用 YanMusic 风格的卡片/半透明配色。

### 验证

- 单元测试 21 例全部通过（含既有客户端/歌词/引擎测试）。
- WSA Android 13 真实环境验证：推荐歌单加载与详情、下一首播放插入顺序、追加队列 9→10、清空队列、预解析日志命中、随机下一首后上一首回到原曲、v0.1.0 → v0.2.0 覆盖升级保留状态且不自动出声。详细见 `docs/VERIFICATION-v0.2.0.md`。
- 签名 APK：11,283,055 字节，SHA-256 `b4c40994de300bdd450da7354f3e5f1d87338f810e1a0d35f58814f936cc78c`，v2 签名与 16KB zipalign 通过。

### 已知限制

- 仍未实现账号登录、会员/试听权益与完整音质矩阵（v0.4.0）。
- 实体手机/平板、蓝牙/耳机、真实来电、通知按钮直接点击仍缺硬件验收；本地导入出声、弱网故障注入与长稳测试也未完成。
- 预解析只在内存中保存，重启后不保留；强制下一首索引会随队列持久化。

## [0.1.0] - 2026-12-27

首个可在 WSA 中真实在线播放的预览版。对应路线图第一步和部分后续能力；未完成的 v0.2–v0.9 范围见 `docs/ROADMAP.md`。

### 新增

- 全新的移动端界面，按桌面端 YanMusic 的浅色/深色色板、半透明圆角卡片、柔和主题色氛围和固定底部播放条重做。
- 手机竖屏底部标签坞、平板横屏左侧导航栏、中间档位导航轨；首页/搜索/音乐库/我的全部使用真实数据。
- 主题色跟随当前封面提取，在未播放或灰阶封面时回退到默认品牌蓝；支持浅色/深色主题切换。
- 首页问候语、每日推荐/排行榜入口卡与卡片网格；搜索页包含真实搜索、热门词、结果分页与音质/免费徽标。
- 酷狗直连客户端：真实歌曲搜索、实时榜单、CDN 取链与 LRC 歌词；不内嵌 Node 服务。
- 单一 `PlaybackManager`：队列、暂停/继续、seek、上一首/下一首、三种播放模式、自动续播、失败重试与跳过上限。
- `PlaybackService`：前台媒体服务、MediaSession、通知栏、音频焦点、becoming-noisy 与媒体按键回调。
- 歌词窗口随进度高亮，切歌/拖动进度时淡入切换；全屏播放页横屏左封面右歌词、竖屏上下布局，模糊封面背景。
- 收藏、最近播放、队列、当前曲目/暂停位置、播放模式、音质偏好、主题持久化；进程被杀后恢复为暂停态。
- 本地 SAF 多文件导入保留。
- 品牌化自适应图标；发布构建使用 APK Signature Scheme v2 签名并通过 16KB zipalign 校验。
- 21 例单元测试：新增 7 例客户端签名、LRC 解析、歌名拆分、封面 URL 与持久化不含播放地址测试。

### 变更

- 应用标识固定为 `com.yanmusic.mobile`，版本 `0.1.0`，`versionCode = 1`；旧 `.demo` 包不继承升级链。
- 在线播放关键路径由实验性的 Rust/JNI/libmpv 切换为 Android 系统 `MediaPlayer`（`PlatformAudioEngine`）。原因：WSA 真机验证中 libmpv 补齐依赖后仍受 AAudio 崩溃 / AudioTrack 立即 EOF / OpenSL ES 配置错误阻断，而系统 MediaPlayer 可真实播放并推进进度。
- 发布 APK 不再打包 libmpv/Rust `.so`，改为通用 ABI；`yan-engine-*` 与原生构建工作流保留为实验路径。
- 仅对 `*.kugou.com` 放行明文流量：`mobilecdn.kugou.com` 证书主机名不匹配，且音频 CDN 上游返回 HTTP 签名地址。

### 修复

- 修复队列清空/移除最后一首后仍保留旧队列项的问题。
- 修复拖动进度条可能回退到 0 的问题；进度条回调改为读取稳定的状态对象。
- 修复自动续播在“加载后立即 EOF”时无限循环的问题：短时间内结束的曲目按失败计数并受重试/跳过上限约束。
- 修复恢复暂停态时歌曲卡片仍显示“暂停”图标的问题。

### 已知限制

- 未实现酷狗登录、会员权益、试听片段映射与完整音质矩阵；v0.4.0 继续。
- 真机硬件矩阵仅覆盖 WSA，未在实体手机/平板、蓝牙耳机、真实来电环境验收；手机竖屏通过调试专属 412dp 预览验证。
- 未完成通知栏按钮直接点击、真实拔耳机广播与系统来电抢占的硬件验收。
- 本地导入未在 WSA 完成出声验证。
- 尚未使用 Room/DataStore，也没有跨版本升级测试。
- 不含多音源、插件、下载/离线音频库、音效/EQ。
