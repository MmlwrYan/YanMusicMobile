# v0.8.0-alpha.7 验证记录（2027-01-01）

> 范围：在 v0.8.0-alpha.6 基础上补齐**侧栏歌单写操作**（新建歌单、删除歌单/取消收藏、歌曲“添加到歌单”、歌单内“从歌单删除”）
> 与**搜索补全**（历史搜索持久化、热门搜索分类与词条、输入联想 300ms 防抖），并修复清空搜索框后仍停留在上一次结果的问题。
> **正式版前置任务尚未全部完成**，未完成/受阻项见第 4 节。
>
> GitHub Release：[v0.8.0-alpha.7](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.7)（Release ID `506600621`，prerelease；APK 资产 digest `sha256:70ff13582e1f1cc18d8eef27e4907a969136067d75d9a6397255546f196a4088`）

## 1. 本轮变更

### 1.1 侧栏歌单写操作

- 桌面参考：`Sidebar.vue`、`AddToPlaylistDialog.vue`、`SongList.vue`、`views/details/PlaylistDetail.vue`、
  `stores/playlist/{userActions,favoritesActions,helpers}.ts`、`server/module/{playlist_add,playlist_del,playlist_tracks_add,playlist_tracks_del}.js`、`server/util/{request,crypto}.js`。
- 协议层（`KugouClient` 新增 4 个方法，均走 `gateway.kugou.com` + Android 签名）：
  - `createPlaylist` → `POST /cloudlist.service/v5/add_list`（`{userid, token, total_ver:0, name, type:0, source:1, is_pri, list_create_userid, list_create_listid:0, list_create_gid:"", from_shupinmv:0}`，query 额外 `last_time/last_area=gztx/userid/token`），返回 `data.info.list_create_listid`。
  - `deletePlaylist` → `POST /v2/delete_list`（`x-router: cloudlist.service.kugou.com`）：请求体 `{listid, total_ver:0, type:1}` 经 AES-CBC-PKCS7 加密（`key=randomAesKey().take(6)`，`encryptKey=md5(key)[0:16]`，`iv=md5(key)[16:32]`）后的 Base64 字符串；`p = rsaEncrypt2({aes:key, uid, token}).uppercase()`；query `clienttime/key=signParamsKey(clienttime)/last_area=gztx/clientver/appid/last_time/p` + 默认参数 + `signature=signatureAndroid(params, body)`；响应按同一 key 解密为 JSON。
  - `addPlaylistSongs` → `POST /cloudlist.service/v6/add_song`（`{userid, token, listid, list_ver:0, type:0, slow_upload:1, scene:"false;null", data:[{number:1, name:"歌手 - 歌名", hash, size:0, sort:0, timelen:0, bitrate:0, album_id, mixsongid}]}`）。
  - `removePlaylistSongs` → `POST /v4/delete_songs`（`x-router: cloudlist.service.kugou.com`，`{listid, userid, data:[{fileid}], type:0, token, list_ver:0}`）。
- 数据模型：`Track` 新增 `playlistFileId`（`get_list_all_file` 条目的 `fileid`，是歌单内序号，**不是** `mixsongid`）；`PublicPlaylist` 新增 `ownedByMe`；`UserPlaylistEntry` 新增 `source/type` 与 `canRemove = !(source != 2 && type == 0 && isDefault)`。
- 状态层：`UserPlaylistManager` 新增 `createPlaylist / deletePlaylist / addSongToPlaylist / removeSongFromPlaylist`，统一经 `runMutation`（互斥、登录失效处理、失败提示）并发出 `messages: SharedFlow<String>`；成功后 `reload()` 以变更前列表为基准轮询刷新（上游 `get_all_list` 实测有约 1.5~2.5 秒最终一致性延迟，最多 5 次 × 700ms）；`CatalogViewModel.removePlaylistTrack` 在本地移除行并递减计数。
- UI 层：`PlaylistDialogs.kt`（`CreatePlaylistDialog` / `RemovePlaylistDialog` / `AddToPlaylistPicker`）；`YanSidebar` 新增“新建歌单”图标（仅登录且“自建歌单”页签）、每行删除/取消收藏图标、文案对齐桌面（“登录同步云端歌单 / 暂无自建歌单 / 暂无收藏内容”）；`TrackActionDialog` 登录态新增“添加到歌单”，`PlaylistDetailScreen` 对自建歌单新增“从歌单删除”；`MusicActivity` 收集 `userPlaylists.messages` 弹 Toast。
- 实测要点（Python 探测脚本 + 真实账号 UID 2152672181）：
  - `add_list` 成功返回完整 `data.info`（含 `list_create_listid`）；新建后 `get_all_list` 约 1.6~2.4 秒才出现，删除后约 1.6 秒消失 → 轮询刷新。
  - `delete_songs` 传 `mixsongid` 返回 `status=1` 但歌曲仍在；传 `get_list_all_file` 的 `fileid` 才真正删除 → `Track.playlistFileId` 优先，缺失才回退 `albumAudioId`。
  - `get_list_all_file` 条目字段：`fileid, mixsongid, audio_id, hash, name("歌手 - 歌名.mp3"), timelen, album_id`。

### 1.2 搜索补全

- 桌面参考：`SearchDiscovery.vue`、`SearchHeader.vue`、`views/search/searchHelpers.ts`、`stores/setting.ts`、`server/module/{search_hot,search_suggest}.js`。
- 协议层：`SearchProtocol` 新增 `HotSearchKeyword / HotSearchCategory / SuggestCategory` 与 `parseHotCategories / parseFallbackHot / parseSuggestCategories`（过滤 `LableName == "MV"` 分组，空分组跳过）；`KugouClient.searchHot`（`/api/v3/search/hot_tab?navid=1&plat=2`，`x-router: msearch.kugou.com`，失败回退 `mobilecdn /api/v3/search/hot`）、`KugouClient.searchSuggest`（`/v2/getSearchTip`，`x-router: searchtip.kugou.com`）。
- 历史搜索：`SearchHistory`（`normalize` trim、`add` 去重前置最多 20、`remove`、`encode/decode` JSON）；`SettingsStore` 新增 `search_history` 键与 `loadSearchHistory / saveSearchHistory`；`SearchManager` 启动异步加载，`submit` 记录历史、`removeHistory / clearHistory` 写回。
- 状态层：`SearchManager` 新增 `HotSearchState`（categories/selectedIndex/loading/loaded/error）、`SuggestState`（query/categories/loading/loaded）；`loadHot(force)`、`selectHotCategory(index)`、`suggest(keyword)`（300ms 防抖，过期响应按 `suggestions.query` 丢弃）、`clearSuggestions()`。
- UI 层（`SearchScreen.kt`）：空查询页改为 `SearchDiscovery`（“历史搜索”+ 清空垃圾桶 + `HistoryChip`（时钟 + 词 + X）、“热门搜索”+ 横向分类 tabs + `FlowRow` 关键词 chips（`关键词 • reason`）+ 说明卡）；输入中显示 `SearchSuggestionsPanel`（分组标题 + 搜索图标 + 词 + 右箭头；加载“正在获取建议…”/空“暂无建议”）；`SearchBar` 输入触发 `suggest`、X 清空并 `clearSuggestions`；修复清空后回到发现页（内容分支以输入框文本判空）。

## 2. 验证

### 2.1 构建与单测

- 新增 `PlaylistWriteProtocolTest` 12 例：`parseEntries` 默认歌单/归属/`canRemove`/`ownedByMe`、`parseSongs` 的 `playlistFileId` 与 `albumAudioId` 分离、`buildAddListBody`、`parseCreatedListId`、`buildAddSongsBody`、`buildDeleteSongsBody`、`buildDeleteListPayload`、`parseHotCategories`、`parseFallbackHot`、`parseSuggestCategories` 过滤 MV、`SearchHistory` 增删/20 条上限/编解码。
- 完整单测 **220 例通过、0 失败、0 跳过**；`:app:lintVitalRelease`、`:app:assembleRelease` 通过。

### 2.2 WSA 实机验收（Android 13 / API 33，1920×1080，density 200，真实账号登录）

| 项 | 操作 | 结果 |
|---|---|---|
| 新建歌单 | 侧栏“我的歌单”标题行 `+` → 输入 `YanTestA7` → 创建 | 对话框标题/说明/placeholder/隐私开关/取消/创建与桌面一致；空名称时“创建”禁用；创建后接口 `get_all_list` 出现 `listid=24 YanTestA7`，侧栏自动刷新出现 |
| 新建（重复） | 再建 `YanTestB`、`YanTestC` | 接口出现 `listid=26 / 27`，侧栏可见（列表较长需滚动）；`+` 图标仅在“自建歌单”页签显示 |
| 添加到歌单 | 首页“免费可播”《Theme of Mitsuha》→ 更多操作 → “添加到歌单” → 选择 `YanTestA7` | 弹窗出现“添加到歌单 保存到我的自建歌单”；选择面板列出歌单（名称 + `N 首`）；添加后侧栏 `YanTestA7` 计数 `0 首 → 1 首`，接口 `get_list_all_file(24)` 返回 1 首（`fileid=1, mixsongid=626059158`） |
| 歌单详情 | 点侧栏 `YanTestA7` | 详情显示 `1 首` 与《Theme of Mitsuha》 |
| 从歌单删除 | 歌单内歌曲更多操作 → “从歌单删除” | 弹窗含“从歌单删除 仅从当前歌单移除，不影响收藏”；确认后行消失、`歌单歌曲 0 首`、空态“这个歌单暂时没有可显示的歌曲。”；接口 `get_list_all_file(24)` 返回 0 首 |
| 删除歌单 | 侧栏 `YanTestA7` 垃圾桶 → 确认框“确定要删除「YanTestA7」吗？”→ 删除 | 详情自动关闭，侧栏移除该歌单；`YanTestB`、`YanTestC` 同样删除 |
| 账号清理 | 接口核对 `get_all_list` | 恢复为原 10 个歌单（默认收藏 2、我喜欢 58、VIP 0、oi 0、。22、写作业 16、1 6、2号 13、唯一 5、老歌 3），无残留测试歌单 |
| 收藏歌单页签 | 切“收藏歌单” | 显示“暂无收藏内容”，不显示新建图标（当前账号无收藏歌单） |
| Toast | 各写操作 | WSA 将 Toast 重定向为 Windows 通知，logcat 出现 `WsaToastUI: ShowToast for package: com.yanmusic.mobile`（截图不含 Toast） |
| 搜索·热门 | 搜索页空查询 | “热门搜索”+ 分类 tabs（热搜榜/飙升榜/DJ榜/外语热搜/抖音榜/国风热搜/情歌热搜/纯音乐热搜/综艺热搜）+ 关键词 chips；切“情歌热搜”词条随之变化 |
| 搜索·热词点击 | 点“天亮以前说再见” | 进入单曲结果（`“天亮以前说再见”的单曲结果`，已加载 30 条） |
| 搜索·联想 | 输入 `love` / `jay` | 约 300ms 后出现联想分组列表（`love story / love song / love me …`；`jay / jay chou / jay z …`）；点击 `love story` 直接搜索 |
| 搜索·历史 | 搜索后点 X 清空输入 | 回到发现页并显示“历史搜索”chip（`love story`）；再搜 `jay` 后历史为 `jay, love story`（最近在前）；点 X 单条删除 `jay` 仅剩 `love story`；点垃圾桶清空后“历史搜索”消失 |
| 搜索·历史持久化 | 搜索后 `am force-stop` 重启 | 历史 `天亮以前说再见` 仍在；`adb install -r` 覆盖安装后 `love story` 仍在 |
| 修复复验 | 搜索后点搜索框 X | 回到发现页（历史/热门），不再停留在上一次结果 |
| 稳定性 | 全程 logcat | `crash` 缓冲区为空；无 FATAL/AndroidRuntime 异常 |

### 2.3 产物

- `artifacts/YanMusicMobile-v0.8.0-alpha.7.apk`：12,992,018 字节；
  SHA-256 `70ff13582e1f1cc18d8eef27e4907a969136067d75d9a6397255546f196a4088`（`artifacts/YanMusicMobile-v0.8.0-alpha.7.apk.sha256`）。
- 版本 `0.8.0-alpha.7` / versionCode 14；签名证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`（不变）；
  `zipalign -c -P 16 4` 通过，`apksigner verify --print-certs` 通过。
- 截图（`docs/screenshots/`）：`v0.8-ui-sidebar-write-alpha7.png`、`v0.8-ui-playlist-create-dialog-alpha7.png`、`v0.8-ui-track-dialog-add-alpha7.png`、`v0.8-ui-add-to-playlist-picker-alpha7.png`、`v0.8-ui-playlist-detail-owned-alpha7.png`、`v0.8-ui-track-remove-from-playlist-alpha7.png`、`v0.8-ui-playlist-delete-dialog-alpha7.png`、`v0.8-ui-playlist-after-remove-alpha7.png`、`v0.8-ui-search-history-hot-alpha7.png`、`v0.8-ui-search-hot-tab-alpha7.png`、`v0.8-ui-search-suggest-alpha7.png`、`v0.8-ui-sidebar-favorited-empty-alpha7.png`。

## 3. 已知限制

- 取消收藏（收藏歌单）未在真机走通：当前账号无收藏歌单，用接口构造收藏返回 `error_code 30202`；该路径与删除自建歌单共用 `/v2/delete_list`，`canRemove` 判定与文案由单测覆盖。
- 侧栏歌单排序、导入未实现；列表较长时每次滑动幅度有限。
- 搜索联想首组上游 `LableName` 为空串，与桌面一致按空标题处理；搜索结果无收藏按钮与批量操作。
- MV 页使用系统 `VideoView`，无清晰度切换、收藏、全屏手势/横竖屏适配。
- 设置页仅收拢既有能力，未新增桌面独有设置项（圆角/玻璃/模糊 token、桌面歌词设置等）。
- 上一版 alpha.5 / alpha.6 的已知限制继续有效：空间音效 IR、副歌词逐字染色、进度条高潮刻度/音量/分享/桌面歌词按钮未做；`HomeScreen` 匿名态未单独验证。

## 4. 未完成（正式版前置 / 受阻）

- 微信授权与 openplat 真实登录：待 AppID/AppSecret、部署 `tools/wechat-relay/`、注入 `WECHAT_APP_ID`/`WECHAT_RELAY_URL` 并在实体手机验证。
- 短信/密码登录真实上游未验证；v0.7.0 退出门余项（>120s 长离线不自动出声、真实 Wi‑Fi/蜂窝切换、实机存储写满、后台/息屏/Activity 重建、完整连续 3 首自动跳过与队尾停止）未补齐。
- 实体机与竖屏（手机）验证未做；本轮全部截图为横屏 WSA。
- MV 页补全、设置页桌面独有项、播放页余项、云盘/已购/历史/听歌档案逐项比对见第 3 节与 [UI 对照记录](UI-COMPARISON-v0.8.md) §3。
