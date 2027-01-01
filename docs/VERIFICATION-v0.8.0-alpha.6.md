# v0.8.0-alpha.6 验证记录（2027-01-01）

> 范围：在 v0.8.0-alpha.5 基础上补齐正式版前置的四项桌面端功能——搜索六分类页签（单曲/歌单/专辑/歌手/歌词/MV）及 MV 播放页、
> 登录后首页“推荐歌单（推荐 / Hi-Res）+ 编辑精选”、独立设置页与侧栏账号卡/齿轮入口、侧栏歌单区（自建/收藏歌单）。
> **正式版前置任务尚未全部完成**，未完成/受阻项见第 4 节。
>
> GitHub Release：[v0.8.0-alpha.6](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.6)（Release ID `506512088`，prerelease；APK 资产 digest `sha256:15291fbb97739d359e4f7af3b9136ddf2baf09a838214683f6c48cb138383299`）

## 1. 本轮变更

### 1.1 搜索六分类页签

- 桌面参考：`Search.vue`、`views/search/searchHelpers.ts`、`components/SearchHeader.vue`、`server/module/search.js`。
  Tab `['单曲','歌单','专辑','歌手','歌词','MV']` 对应 `song/special/album/author/lyric/mv`，`SEARCH_PAGE_SIZE=30`，
  每类型独立分页（`page/hasMore/loading/loadingMore/loaded/total`），切换 Tab 懒加载。
- 上游：`gateway.kugou.com` + `x-router: complexsearch.kugou.com`（Android 签名），
  单曲 `/v3/search/song`，其余 `/v1/search/{special,album,author,lyric,mv}`；
  query 固定 `albumhide=0&iscorrection=1&keyword=…&nocollect=0&page=…&pagesize=…&platform=AndroidFilter`。
  实测 `lyric` 在 mobilecdn 全部 404、`/search/song?type=lyric` 忽略 type，因此必须走 complexsearch。
- 新增文件：
  - `SearchProtocol.kt`：`SearchAlbum / SearchArtist / LyricSearchItem / SearchMv / SearchPage<T>` 与
    `parsePlaylists / parseAlbums / parseArtists / parseLyrics / parseMvs / parseMvUrl`。
    歌单 id 优先 `gid`（`collection_*`）；专辑歌手优先 `singer`，否则 `singers[].name` 用“、”连接；歌词 `TimeLength` 秒→毫秒、`320Hash/SQHash` 映射高品/无损 hash、`Lyric` 作为片段；MV `Pic` 拼 `https://imge.kugou.com/mvhdpic/400/<Pic>`、`Duration` 秒→毫秒、`PublishDate` 取前 10 位。
  - `SearchManager.kt`（应用级，`YanApplication` 持有）：`SearchCategory` 六项、`SearchTabState<T>`（items/loading/loadingMore/loaded/page/hasMore/total/error）、`submit(keyword)` 清空各页签并查询当前页签、`select(category)` 懒加载、`loadMore()`、`retry()`；协程代次取消旧请求，`KugouAuthExpiredException` 触发 `auth.onAuthExpired()` 并提示重新登录。
  - `SearchScreen.kt`：搜索框 + 清除 + 主色“搜索”按钮；空查询时显示热门搜索（纯音乐/周杰伦/轻音乐/电音/经典老歌）与说明卡；有查询时显示 `YanSegmentedTabs` 六页签、结果标题（`“关键词”的X结果`）、`共 N 条 · 已加载 M 条`、`播放全部`（单曲/歌词）、网格/列表、`加载更多` / `没有更多了`、空态/错误重试；点击单曲/歌词结果 `manager.playQueue(...)` 并 `onOpenPlayer()`；歌单→`catalog.openPlaylist`；专辑→`auth.openAlbum(PurchasedAlbum)` 并在搜索页内渲染 `PurchasedAlbumDetail`；歌手→`artist.openArtist(id)`；MV→`onOpenMv(mv)` 打开 `MvPlayerScreen`。
- 修复：搜索专辑结果此前只写入 `auth.albumDetail`，但只有 `ExploreScreen`/`LibraryScreens`/`PurchasedScreen` 渲染详情，搜索页点击后无反应；已在 `SearchScreen` 顶部增加专辑详情分支并接线 `onCloseAlbum/onLoadMoreAlbumSongs`（`MusicApp` 传入）。

### 1.2 MV 详情与播放页

- 桌面参考：`MvDetail.vue`、`server/module/video_url.js`。
- 取链：`KugouClient.mvUrl(device, session, hash)` → `trackermv.kugou.com/v2/interface/index`，
  `backupdomain=1&cmd=123&ext=mp4&ismp3=0&hash=<hash>&pid=1&type=1&key=<songKey>`；
  不带 key 上游返回 `{"errcode":40003,"status":0,"error":"Empty key"}`；`key` 为 lite 盐
  `md5(hash.lowercase()+185672dd44712f60bb1736df5a377e82+3116+mid+userid||0)`（复用 `KugouProtocol.songKey`）。
  响应 `data` 中 key 忽略大小写匹配 hash，优先 `downurl`，否则 `backupdownurl[0]`。
- `MvPlayerScreen.kt`：全屏页，顶栏返回 + “MV”；`AndroidView(VideoView)` + `MediaController`，加载中/失败提示与“重试”；下方标题、歌手、日期/时长、清晰度标记与简介；`DisposableEffect` 停止并释放播放器；系统返回键关闭（`MusicApp` 的 `BackHandler` 优先处理 `openedMv`）。
- 实测“晴天”MV：`MediaPlayerNative: getMetadata`、截图见 `v0.8-ui-mv-alpha6.png`（视频画面与酷狗水印正常显示）。

### 1.3 首页“推荐歌单”与“编辑精选”

- 桌面参考：`Home.vue`、`server/module/top_playlist.js`、`server/module/top_ip.js`、`utils/mappers/playlist.ts`。
- `HomeProtocol.kt`：`parseTopIp(root)` 仅保留 `type == 1` 且 `extra.global_collection_id / extra.global_special_id` 存在的条目，字段兼容 `flexible_cover/pic/imgurl`、`specialname/name/title`、`playcount/play_count/count`，空作者回退“酷狗编辑精选”，按 id 去重。
- `HomeManager.kt`（应用级，`YanApplication` 持有）：`RecommendCategory` `推荐(0)` / `Hi-Res(11292)`；`loadPlaylists(force)` 走 `KugouClient.exploreCategoryPlaylists`（`/v2/special_recommend`，`withsong` 由 1 改为 0——实测 `withsong=1` 时 Hi-Res 分类返回空 `special_list`）；`loadFeatured(force)` 走新 `KugouClient.topIp`（`http://musicadservice.kugou.com/v1/daily_recommend`，`clientver=12349&area_code=1`，body `{tags:{}}`）；两者均有代次取消、加载/错误/重试。
- `HomeScreen`（`Screens.kt`）：保留问候/双卡/免费可播/排行榜，新增“推荐歌单”标题 + `推荐 / Hi-Res` `YanChip` 切换 + 横向卡片架 + 骨架/错误重试，以及“编辑精选”标题 + 横向卡片架；卡片复用 `YanPlaylistCard`（`songCount==0`/`playCount==0` 不再显示 0 徽标）；点击进入 `PlaylistDetailScreen`。

### 1.4 公开歌单歌曲（桌面同款接口）

- `KugouClient.publicPlaylistSongs`：`collection_*` 形式 id 走 `gateway.kugou.com/pubsongs/v2/get_other_list_file_nofilt`
  （`area_code=1&begin_idx=(page-1)*pageSize&plat=1&type=1&mode=1&personal_switch=1&extend_fields=abtags,hot_cmt,popularization&pagesize=…&global_collection_id=…`）；非 1 时先回退 mobilecdn，若仍为空抛 `KugouException("歌单歌曲暂时加载失败，请稍后再试", UPSTREAM_UNAVAILABLE)`；纯数字 id 或设备缺失直接走 mobilecdn。
- `CatalogViewModel` 打开歌单时：`specialId` 以 `collection_` 开头走 `publicPlaylistSongs`（传入 `ensureDeviceRegistered()` 与 `sessionSnapshot()`），否则保持原 `playlistSongs`。
- `UserPlaylistProtocol.parseSongs` 兼容 `data.songs`（桌面接口）与 `data.info`，支持 `audio_info/albuminfo/singerinfo/privilege`，`duration` 取 `timelen/duration`，总数为 `count/total`。

### 1.5 独立设置页与侧栏账号卡

- 桌面参考：`Sidebar.vue`、`Settings.vue`、`views/settings/constants.ts`。
- `SettingsScreen.kt`：全屏设置页（顶栏返回 + “偏好设置” + 版本），分区：
  - 外观与界面：主题（跟随系统 → 浅色 → 深色循环，持久化）、主题色（打开 `AccentSettingsDialog`：跟随封面/预设/自定义 + 全局主题色开关）、字体（全局与歌词字体弹窗）；
  - 页面歌词：歌词显示（翻译开关、字号、字重、封面模糊、已播/未播颜色、过滤）；
  - 播放体验：导入本地音乐、自动领取 VIP（实验性开关）、通知栏控制状态（未开启时跳系统设置）；
  - 数据与安全：诊断与导出；
  - 关于：第三方客户端与数据来源声明、本机播放内核与当前版本。
- `MusicApp`：新增 `showSettings` 状态与 `BackHandler` 分支，`SettingsScreen` 在 `!showPlayer` 时覆盖内容区；侧栏顶部 `SidebarAccountCard`（头像/昵称/`Lv.等级 · 查看我的`/齿轮按钮→设置页，未登录→登录页）；侧栏间距整体压缩（品牌 32dp、导航项 8dp 垂直内边距、卡片 6dp 内边距等）以在 1080p 下完整容纳账号卡、导航、歌单区与版本卡。

### 1.6 侧栏歌单区

- 桌面参考：`Sidebar.vue` 歌单区、`server/module/user_playlist.js`。
- `UserPlaylistProtocol.kt`：`parseEntries(root, currentUserId)` 解析 `/v7/get_all_list` 的 `data.info`（跳过 `source==2` 收藏专辑；`list_create_userid == userId` 为自建，否则收藏；默认收藏 `is_def=1`、我喜欢 `is_def=2`）；`UserPlaylistEntry.toPublicPlaylist()` 保留 `listId`。
- `UserPlaylistManager.kt`（应用级）：`UserPlaylistState(created, favorited, loading, error, loaded, userId)`，`load(userId, force)` 调 `KugouClient.userFavoritePlaylists`（`/v7/get_all_list`，`total_ver=979&type=2`），区分 `KugouAuthExpiredException` 与普通错误。
- `YanSidebar`（`MusicApp.kt`）：`我的歌单` 标题 + 刷新按钮；`自建歌单 / 收藏歌单` 切换；加载中/错误重试/空态（“还没有自建歌单”/“还没有收藏歌单”）/可滚动列表（封面 + 名称 + 首数）；点击条目切到首页并 `catalog.openPlaylist(entry.toPublicPlaylist())`。登录用户切换时 `LaunchedEffect(session.userId)` 重新加载。
- 实测账号 `/v7/get_all_list` 返回 10 个自建歌单（默认收藏 2 首、我喜欢 58 首、VIP/oi/。/写作业/1/2号/唯一/老歌等），无收藏歌单，与界面一致。

## 2. 验证

### 2.1 构建与单测

- 新增 `SearchProtocolTest` 10 例：歌单/专辑/歌手/歌词/MV 解析（含 `gid` 优先、字段兜底、秒→毫秒、封面拼接、日期截断）、MV 地址解析（`downurl`/`backupdownurl`/大小写）、公开歌单歌曲解析（`songs` 数组、`singerinfo`、`privilege` 免费提示）。
- 完整单测 **208 例通过、0 失败、0 跳过**；`:app:lintVitalRelease`、`:app:assembleRelease` 通过。

### 2.2 WSA 实机验收（Android 13 / API 33，1920×1080，density 200，真实账号登录）

| 项 | 操作 | 结果 |
|---|---|---|
| 搜索·单曲 | 搜索“周杰伦” | 30 条结果，带 HQ/SQ 徽标、专辑、时长；`播放全部` 可用 |
| 搜索·加载更多 | 单曲列表滚到底点“加载更多” | `已加载 30 条` → `已加载 60 条` |
| 搜索·歌单 | 切“歌单”页签 | `共 480 条 · 已加载 30 条`，三列卡片（150 首/195 首/220 首），点击进入歌单详情并加载 30 首 |
| 搜索·专辑 | 切“专辑”页签 → 点“魔杰座” | 详情页：封面、周杰伦、11 首歌曲、`共 11 首`、HQ/SQ 徽标 |
| 搜索·歌手 | 切“歌手”页签 → 点“周杰伦” | 歌手详情：1905 首歌曲 · 50 张专辑 · 2862 个 MV · 26159544 粉丝 |
| 搜索·歌词 | 切“歌词”页签 → 点“晴天” | 显示歌词片段；播放并进入播放页；日志 `load start title=晴天`、`resolved … label=无损 · 音效:蝰蛇超清`、`playing title=晴天 durationMs=269747` |
| 搜索·MV | 切“MV”页签 → 点“晴天” | 进入 MV 播放页，`MediaPlayerNative: getMetadata`，画面正常显示 |
| 首页·推荐歌单 | 滚到“推荐歌单”，默认“推荐” | 卡片架显示 5 张以上（播放数 197.8 万等） |
| 首页·Hi-Res | 点“Hi-Res” | 切换为 Hi-Res 歌单（`Hot！最全Hi-Res抖音热歌` 等），进入详情加载 30 首 |
| 首页·编辑精选 | 滚到“编辑精选” → 点首张 | 进入“2027新年许愿池｜祝所愿皆成真”，30 首 |
| 设置页 | 点侧栏齿轮 | 打开偏好设置；滚动到“数据与安全/关于”；点“主题色”打开弹窗（跟随封面/预设/自定义 + 全局主题色开关） |
| 侧栏歌单 | 自建歌单点“默认收藏” | 打开歌单详情（2 首，歌曲列表正常）；切“收藏歌单”显示“还没有收藏歌单” |
| 稳定性 | 全程 logcat | `crash` 缓冲区为空；无 FATAL/AndroidRuntime 异常。期间焦点落到 `homeapp` 占位页系按返回键退出 Activity 回桌面，非崩溃 |

### 2.3 产物

- `artifacts/YanMusicMobile-v0.8.0-alpha.6.apk`：12,942,866 字节；
  SHA-256 `15291fbb97739d359e4f7af3b9136ddf2baf09a838214683f6c48cb138383299`（`artifacts/YanMusicMobile-v0.8.0-alpha.6.apk.sha256`）。
- 版本 `0.8.0-alpha.6` / versionCode 13；签名证书 SHA-256 `c4f751fe1ae63b0e9e9feca92aa3dcd67e14b3a4a56467538a20e9ebbe461d3a`（不变）；
  `zipalign -c -P 16 4` 通过。
- 截图（`docs/screenshots/`）：`v0.8-ui-search-song-alpha6.png`、`v0.8-ui-search-playlist-alpha6.png`、`v0.8-ui-search-lyric-alpha6.png`、`v0.8-ui-search-mv-alpha6.png`、`v0.8-ui-mv-alpha6.png`、`v0.8-ui-album-detail-alpha6.png`、`v0.8-ui-artist-alpha6.png`、`v0.8-ui-home-recommend-alpha6.png`、`v0.8-ui-home-hires-alpha6.png`、`v0.8-ui-playlist-edit-alpha6.png`、`v0.8-ui-settings-alpha6.png`、`v0.8-ui-settings-bottom-alpha6.png`、`v0.8-ui-settings-accent-alpha6.png`、`v0.8-ui-sidebar-playlist-alpha6.png`。

## 3. 已知限制

- 侧栏歌单区只做浏览/刷新/打开/空态；新建歌单、删除歌单、取消收藏、排序、导入未实现。
- 搜索热词仍为本地固定词条（未接 `/search/hot`）；无搜索历史与输入联想（`/search/suggest`）；结果无收藏按钮与批量操作。
- MV 页使用系统 `VideoView`，无清晰度切换、收藏、全屏手势/横竖屏适配；直链为 mp4/mkv，部分源可能需要等待缓冲。
- 设置页仅收拢既有能力，未新增桌面独有设置项（圆角/玻璃/模糊 token、桌面歌词设置等）。
- `HomeScreen` 在匿名态同样请求推荐歌单/编辑精选（需要设备注册），若上游对匿名有限制会显示错误重试；本轮未单独验证匿名态。
- 上一版 alpha.5 的已知限制继续有效：空间音效 IR、副歌词逐字染色、进度条高潮刻度/音量/分享/桌面歌词按钮未做。

## 4. 未完成（正式版前置 / 受阻）

- 微信授权与 openplat 真实登录：待 AppID/AppSecret、部署 `tools/wechat-relay/`、注入 `WECHAT_APP_ID`/`WECHAT_RELAY_URL` 并在实体手机验证。
- 短信/密码登录真实上游未验证；v0.7.0 退出门余项（>120s 长离线不自动出声、真实 Wi‑Fi/蜂窝切换、实机存储写满、后台/息屏/Activity 重建、完整连续 3 首自动跳过与队尾停止）未补齐。
- 实体机与竖屏（手机）验证未做；本轮全部截图为横屏 WSA。
- 侧栏歌单写操作、搜索补全、MV 页补全、设置页桌面独有项、播放页余项见第 3 节与 [UI 对照记录](UI-COMPARISON-v0.8.md) §3。
