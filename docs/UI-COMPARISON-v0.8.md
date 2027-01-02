# v0.8 UI 逐页对照桌面端记录（第一轮，2027-01-01）

> 设计来源：YanMusic 桌面端 2.0.1（`YanMusic/YanMusic-main`，`fe8c1fb`）。
> 桌面参考图：`YanMusic/YanMusic-main/screenshots/*.png`（`home` / `discover` / `search` /
> `personal_fm` / `profile` / `settings` / `artist` / `playlist` / `album` / `lyric` 等）。
> 移动端实机图：WSA（Android 13 / API 33，1920×1080 横屏，签名 release 包，已用真实账号登录），
> 存于 `docs/screenshots/v0.8-ui-*.png`。
>
> 本轮结论：**部分对齐，尚未整体通过**。已修 2 处明确偏差（首页问候、探索发现分段页签），
> 其余差异按“需改 / 可接受适配 / 功能缺口”分类列出，供下一轮继续收敛。

## 1. 本轮已修复

| 页面 | 桌面端 | 移动端修复前 | 修复后 |
|---|---|---|---|
| 为您推荐（头部问候） | `Hi, whoami 下午好` + `由此开启好心情~` | 只有 `下午好`，登录后不显示昵称 | 登录后显示 `Hi, 没摩拉勿扰 下午好`（`HomeScreen` 接收 `authState.session.nickname`，匿名保持时段问候） |
| 探索发现（顶部页签） | 整条圆角分段条，选中项白底主色字（`Explore.vue`） | 5 个独立胶囊 `YanChip`，滚动排列 | 新增 `YanSegmentedTabs`（整条圆角容器 + 等宽分段 + 选中白底/主色加粗），`ExploreTabRow` 改用该组件 |

验证：185 例单测通过，`lintVitalRelease`/`assembleRelease` 通过；WSA 覆盖安装后截图
`v0.8-ui-home.png`、`v0.8-ui-explore.png` 确认生效（登录态与播放队列保留）。

### 1.1 alpha.4 追加修复与对齐

- **账号卡片色差矩形**：阴影卡片半透明背景导致阴影透出，已统一改为不透明背景/不透明混合渐变（详见 `VERIFICATION-v0.8.0-alpha.4.md`）。
- **动效**：新增 `YanMotion`（页面 450ms ease-out + 6dp 淡入、换色 300ms、按压回弹、列表错峰入场、封面交叉淡入），应用于侧栏、页签、胶囊、按钮、歌曲行/卡、功能卡、设置行、VIP 权益行与封面。
- **个人中心**：已补统计行（Lv/关注/粉丝/访客）与“账号档案”卡（用户 ID/性别/乐龄/累计听歌/所在地区）。
- 仍未实现：搜索分类页签、登录后首页“推荐歌单”、独立设置页与侧栏齿轮入口、侧栏歌单区。

### 1.2 alpha.5 播放页对齐（新增）

以桌面 `LyricPage.vue`、`LyricScroller.vue`、`LyricPlayerControls.vue`、`PlayerBar.vue`、`ui/Slider.vue`、`ui/Badge.vue`、`AudioWaveIcon.vue`、`icons.ts`、`SpeedPopover/QualityPopover/EffectPopover.vue` 为参考，播放页（含歌词区、控制区、迷你播放条与歌曲列表图标）完成以下对齐，详见 `VERIFICATION-v0.8.0-alpha.5.md`：

- 歌词字号/行距/内边距按桌面比例放大（当前行 30sp、其他行 22sp），当前行居中、上下渐隐；逐字染色由“到点跳色”改为连续擦除（Color Wiping），点击行跳转。
- 倍速 / 音质 / 音效与均衡器弹层与桌面同结构（倍速滑杆 + 7 预设、音质 5 档彩色徽标 + 勾选、音效 11 预设 3 列网格 / 均衡器 10 段竖滑杆 + 8 预设 / 空间音效空态）。
- 进度条改为桌面 Slider 样式（3dp 轨道 + 主色已播段 + 10dp 白色滑块 + 10sp 等宽时间）；全部图标换用桌面 Tabler 线性图标与 `AudioWaveIcon`；功能按钮角标改为白底黑字胶囊并修复被裁剪导致“SQ 角标显示不全”的问题。
- 仍缺：空间音效 IR 文件、副歌词（翻译/音译）逐字染色、进度条高潮刻度、音量按钮、分享/桌面歌词按钮。

### 1.3 alpha.6 搜索 / 首页 / 设置 / 侧栏歌单对齐（新增）

以桌面 `Search.vue`、`searchHelpers.ts`、`Home.vue`、`Sidebar.vue`、`Settings.vue`、`MvDetail.vue` 与 `server/module/{search,top_playlist,top_ip,video_url,playlist_track_all,user_playlist}.js` 为参考，完成四项正式版前置功能，详见 `VERIFICATION-v0.8.0-alpha.6.md`：

- **搜索**：六分类页签（单曲/歌单/专辑/歌手/歌词/MV）改用 `YanSegmentedTabs`；上游切换为桌面同款 complexsearch（`/v3/search/song`、`/v1/search/{special,album,author,lyric,mv}`），每类独立分页、加载更多、总数与空/错/重试；结果卡片（歌单/专辑/歌手/MV 三列）与详情跳转（歌单详情、专辑详情、歌手详情、MV 播放页）；歌词结果展示歌词片段并可播放。截图：`v0.8-ui-search-song-alpha6.png`、`v0.8-ui-search-playlist-alpha6.png`、`v0.8-ui-search-lyric-alpha6.png`、`v0.8-ui-search-mv-alpha6.png`、`v0.8-ui-mv-alpha6.png`、`v0.8-ui-album-detail-alpha6.png`、`v0.8-ui-artist-alpha6.png`。
- **首页**：新增“推荐歌单”分类切换 `推荐(0)` / `Hi-Res(11292)` 与“编辑精选”卡片架（`/v1/daily_recommend` 按桌面规则过滤），点击进入歌单详情；保留原“免费可播 / 排行榜”。截图：`v0.8-ui-home-recommend-alpha6.png`、`v0.8-ui-home-hires-alpha6.png`、`v0.8-ui-playlist-edit-alpha6.png`。
- **设置**：侧栏顶部账号卡（头像 + 昵称 + `Lv.等级 · 查看我的` + 齿轮）→ `SettingsScreen`，按桌面设置语义分为外观与界面 / 页面歌词 / 播放体验 / 数据与安全 / 关于，复用既有主题、主题色、字体、歌词显示、自动领取 VIP、诊断导出等能力。截图：`v0.8-ui-settings-alpha6.png`、`v0.8-ui-settings-bottom-alpha6.png`、`v0.8-ui-settings-accent-alpha6.png`。
- **侧栏歌单**：`/v7/get_all_list` 列出 `自建歌单 / 收藏歌单`（收藏专辑仍归“我最喜爱”），支持刷新、错误重试、空态与点击进入歌单详情。截图：`v0.8-ui-sidebar-playlist-alpha6.png`。
- 仍缺：侧栏歌单的新建/删除/取消收藏/排序/导入；搜索历史与输入联想（桌面 `/search/suggest`、`settingStore.searchHistory`）；MV 页的收藏/清晰度切换与全屏控制；设置页未新增桌面独有项（圆角/玻璃/模糊 token、桌面歌词设置等）。

### 1.4 alpha.7 侧栏歌单写操作与搜索补全（新增）

以桌面 `Sidebar.vue`、`AddToPlaylistDialog.vue`、`SongList.vue`、`PlaylistDetail.vue`、`SearchDiscovery.vue`、`SearchHeader.vue`、`setting.ts` 与 `server/module/{playlist_add,playlist_del,playlist_tracks_add,playlist_tracks_del,search_hot,search_suggest}.js` 为参考，详见 `VERIFICATION-v0.8.0-alpha.7.md`：

- **侧栏歌单写操作**：新建歌单对话框（标题/说明/placeholder/隐私开关/取消/创建，空名称禁用）、删除歌单与取消收藏确认框（标题、`确定要${action}「${name}」吗？`、危险色确认按钮）、默认歌单不显示删除按钮（`canRemovePlaylist` 同款规则）；歌曲操作弹窗“添加到歌单”与选择面板（名称 + `N 首`、加载/错误/空态）；自建歌单内“从歌单删除”（`fileid`）；写操作后轮询刷新应对上游最终一致性延迟；文案对齐桌面（“登录同步云端歌单 / 暂无自建歌单 / 暂无收藏内容”“创建歌单成功 / 已删除歌单 / 已取消收藏 / 添加成功 / 已从歌单删除”等）。截图：`v0.8-ui-sidebar-write-alpha7.png`、`v0.8-ui-playlist-create-dialog-alpha7.png`、`v0.8-ui-track-dialog-add-alpha7.png`、`v0.8-ui-add-to-playlist-picker-alpha7.png`、`v0.8-ui-playlist-detail-owned-alpha7.png`、`v0.8-ui-track-remove-from-playlist-alpha7.png`、`v0.8-ui-playlist-delete-dialog-alpha7.png`、`v0.8-ui-playlist-after-remove-alpha7.png`、`v0.8-ui-sidebar-favorited-empty-alpha7.png`。
- **搜索补全**：历史搜索（DataStore 持久化、去重前置最多 20、chip 单条删除、垃圾桶清空）、“热门搜索”分类 tabs 与关键词 chips（`关键词 • reason`，`/api/v3/search/hot_tab` + 回退）、输入联想 300ms 防抖（`/v2/getSearchTip`，按分组下拉，过滤 MV 组，点击即搜）；清空输入框回到发现页。截图：`v0.8-ui-search-history-hot-alpha7.png`、`v0.8-ui-search-hot-tab-alpha7.png`、`v0.8-ui-search-suggest-alpha7.png`。
- 仍缺：取消收藏真机验证（当前账号无收藏歌单）、侧栏歌单排序/导入、搜索结果收藏按钮与批量操作、MV 页补全、设置页桌面独有项、播放页余项。

### 1.5 alpha.8 MV 页补全、侧栏歌单排序与界面显示（新增）

以桌面 `MvDetail.vue`、`utils/mappers/video.ts`、`server/module/{kmr_audio_mv,video_privilege,video_url}.js`、`Sidebar.vue`（`playlistSortOrder`）、`settings/components/InterfaceSettingsSection.vue`、`LyricPlayerControls.vue`、`PlayerBar.vue`、`ui/Badge.vue` 为参考，详见 `VERIFICATION-v0.8.0-alpha.8.md`：

- **MV 页**：新增 `MvProtocol` + `KugouClient.mvVersions`（`/kmr/v1/audio/mv`）与 `mvPrivilegeSources`（`/v1/get_video_privilege`）；`MvPlayerScreen` 重写：内容列 680dp 居中（对应桌面 `min(1120px, 100% - 32px)`）、16:9 视频 + 右下“全屏播放”按钮（全屏横屏 + 隐藏系统栏 + 左上“退出全屏”，退出恢复方向与系统栏）、信息卡（`推荐版本` 徽标、标题、`作者 / 作者 · 发布于 YYYY-MM-DD`、`上一版 / i / n / 下一版` 版本切换器（版本数 >1）、四格统计 `播放量/时长/收藏/下载`、话题/备注高亮标签 + 标签 chips、简介）、“视频片源”列表（label + 编码/`W×H`/`kbps`/`MB` 徽标 + 右侧“当前播放/切换”，空态“暂无更多片源”）、加载“正在加载 MV ... / 正在切换片源...”与错误“当前视频暂时无法播放 / 暂无可播放的视频”+“重试”；播放开始暂停音乐；片源按桌面规则收集合并（h265→h264→mkv × fhd→hd→qhd→sd→ld，按 hash 去重、分辨率/码率降序），并用搜索结果 `mv.hash` 额外查一次特权合并（补齐较低清晰度片源）。截图：`v0.8-ui-mv-detail-alpha8.png`、`v0.8-ui-mv-hero-alpha8.png`、`v0.8-ui-mv-version2-alpha8.png`、`v0.8-ui-mv-fullscreen-alpha8.png`、`v0.8-ui-mv-sources-alpha8.png`、`v0.8-ui-mv-switched-alpha8.png`。
- **侧栏歌单排序**：`PlaylistSortOrder`（默认顺序 / 时间正序 / 时间倒序 / 字母正序 / 字母倒序）；自建歌单默认收藏与我喜欢置顶，其余按 `createTime` 或中文 Collator（`PRIMARY`，大小写不敏感）排序；标题行新增 `arrows-sort` 排序图标（非默认主色高亮）与菜单（“排序方式”标题 + 五项，当前项主色加粗 + 勾选）；排序方式 DataStore 持久化。截图：`v0.8-ui-sidebar-sort-menu-alpha8.png`、`v0.8-ui-sidebar-sort-time-desc-alpha8.png`、`v0.8-ui-sidebar-sort-name-asc-alpha8.png`。
- **设置页“界面显示”**：新增分区（副标题“播放器按钮上的音质音效徽标与播放列表计数”）与两项开关（音质音效徽标、播放列表计数，默认开，文案与桌面一致），“自动领取 VIP（实验性）”改为同款开关行；播放页音质/音效/队列按钮角标随之显隐（队列 >99 显示 `99+`）。截图：`v0.8-ui-settings-interface-alpha8.png`、`v0.8-ui-settings-interface-off-alpha8.png`、`v0.8-ui-player-badges-on-alpha8.png`、`v0.8-ui-player-badges-off-alpha8.png`。
- **修复**：设置页被 MV / 歌手覆盖层遮挡。
- 仍缺：MV 收藏（未找到桌面写接口）、MV 全屏手势/倍速、设置页其余桌面独有项（播放替换队列、启动自动播放、淡入淡出、音量均衡、自动跳过错误、空间音效 IR、备份/导入/黑名单/清除数据、缓存/日志/开发者工具、播放器缓冲/采样率/无缝播放、桌面歌词设置）、侧栏歌单导入、播放页余项。

## 2. 逐页对照

图例：✅ 一致；🟡 可接受的移动端适配；❌ 需修/功能缺口（未通过）。

### 2.1 侧边栏 / 导航

| 项 | 桌面端 | 移动端（横屏） | 判定 |
|---|---|---|---|
| 品牌区 | 左上 `YanMusic` 图标 + 字标 + 版本副标题 | 一致（`YanMusic / 移动端 · 预览版`） | ✅ |
| 分组 | `发现音乐`：为您推荐 / 探索发现 / 搜索；`我的乐库`：我最喜爱 / 私人 FM / 我的云盘 / 播放历史 | 移动端侧栏为 为您推荐 / 探索发现 / 搜索 / 我的乐库（枢纽）/ 我的；`我最喜爱` 等 7 项在“我的乐库”页内列出 | 🟡 导航层级按触控重排，9 项功能均在 |
| 侧栏顶部账号卡 | 头像 + 昵称 + Lv.4 + 设置齿轮 | 头像 + 昵称 + `Lv.等级 · 查看我的` + 齿轮（→ 偏好设置）；未登录显示“未登录/点击登录” | ✅（alpha.6） |
| 侧栏歌单区 | `自建歌单 / 收藏歌单` 列表 + 刷新/新建/排序/导入，每行删除/取消收藏 | `自建歌单 / 收藏歌单` 切换 + 刷新 + 新建（仅登录且自建页签）+ 排序菜单（默认/时间正·倒/字母正·倒，非默认主色高亮，持久化）+ 每行删除/取消收藏（默认歌单不显示）+ 确认框 + 点击进歌单详情 + 空态/错误重试 + 文案对齐 | 🟡 新建/删除/取消收藏（取消收藏真机未走通）/浏览/刷新/打开/排序已对齐（alpha.7 / alpha.8）；导入待补 |
| 侧栏底部 | — | `YanMusic Mobile / 0.8.0-alpha.2 · 酷狗单音源` 信息卡 | 🟡 移动端新增，信息正确 |

### 2.2 为您推荐（桌面 `home.png`）

| 项 | 桌面端 | 移动端 | 判定 |
|---|---|---|---|
| 问候 | `Hi, 昵称 下午好` / `由此开启好心情~` | 已对齐 | ✅ |
| 顶部双卡 | `每日推荐`（日期徽标，渐变） / `排行榜`（TOP 徽标） | 同结构，棕色主题色来自跟随封面 | ✅ 结构一致（主色来源不同属设置语义） |
| 内容区 | `推荐歌单` 分类（推荐 / Hi-Res）4 列封面卡 + `编辑精选` | `推荐歌单` 分类切换（推荐 / Hi-Res）横向卡片架 + `编辑精选` 卡片架 + 保留 `免费可播` / 排行榜 | ✅ 结构与桌面一致（alpha.6；横向卡片架为触控适配，保留免费可播作为移动端增量） |
| 卡片形态 | 白卡圆角 + 封面 + 标题/作者 | 一致 | ✅ |

### 2.3 探索发现（桌面 `discover.png`）

| 项 | 桌面端 | 移动端 | 判定 |
|---|---|---|---|
| 页签 | 分段条 5 项 | 已对齐 | ✅ |
| 分类筛选 | 下拉 `场景 - 学习` | 横向胶囊 chips（推荐 + 场景标签） | 🟡 形态差异，功能等价 |
| 歌单网格 | 4 列封面卡 + 标题/作者 | 一致 | ✅ |

### 2.4 搜索（桌面 `search.png`）

| 项 | 桌面端 | 移动端 | 判定 |
|---|---|---|---|
| 搜索框 | 圆角输入框 + 右侧主色 `搜索` 按钮 + 清除按钮 | 一致 | ✅ |
| 结果分类页签 | `单曲 / 歌单 / 专辑 / 歌手 / 歌词 / MV` 分段条 | 同六项 `YanSegmentedTabs`，每类独立分页/懒加载/加载更多/总数/空错重试 | ✅（alpha.6） |
| 热门搜索 | `热门搜索` + 分类 tabs（`search-hot-tab`）+ 关键词 chips（`keyword • reason`） | 同结构：横向分类 tabs（选中主色 + 浅底）+ `FlowRow` chips；上游 `/api/v3/search/hot_tab`，不可用时回退 mobilecdn 热词/本地词条 | ✅（alpha.7） |
| 搜索历史 | `历史搜索` + 垃圾桶清空 + chip（时钟 + 词 + X） | 同结构，`SearchHistory` 去重前置最多 20 条，DataStore 持久化（重启/覆盖安装保留） | ✅（alpha.7） |
| 输入联想 | `SearchHeader` 下拉：分组标题 + 词 + 搜索图标/右箭头，加载“加载中...”，空“暂无建议” | 300ms 防抖 `/v2/getSearchTip`，分组下拉（过滤 MV 组），加载“正在获取建议…”/空“暂无建议”，点击即搜，清空输入回到发现页 | ✅（alpha.7；首组上游标签为空串与桌面一致） |
| 结果列表 | 单曲/歌词列表 + 歌单/专辑/歌手/MV 卡片；点击播放/进详情 | 单曲/歌词列表（歌词带片段，点击播放进播放页）+ 三列卡片（歌单→歌单详情、专辑→专辑详情、歌手→歌手详情、MV→MV 播放页）+ 播放全部/加载更多 | ✅（alpha.6；无收藏按钮与批量操作） |

### 2.5 我的 / 个人中心（桌面 `profile.png`）

| 项 | 桌面端 | 移动端 | 判定 |
|---|---|---|---|
| 标题 | `个人中心` | `我的` + 版本行 | 🟡 命名差异（底部页签也叫“我的”） |
| 账号卡 | 粉色渐变卡：大头像 + 昵称 + `畅听`/`概念` 徽标 + 等级/关注/粉丝/访客 | 玻璃卡：头像 + 昵称 + `畅听`/`概念` 徽标 + 等级/关注/粉丝/访客统计行 + 酷狗账号说明 + 正在听 + `切换账号`/`退出登录` | ✅（统计行 alpha.4 已补） |
| 账号档案卡 | 用户 ID / 性别 / 乐龄 / 累计听歌 / 所在地区 | 已实现“账号档案”卡 | ✅（alpha.4） |
| 每日权益 | 绿色 `领取畅听会员` + 橙色 `升级概念会员`，到期时间 | 同结构，已领取态显示对勾与到期文案 | ✅ |
| 我的乐库入口 | 侧栏直接列出 | 页内列表（已购音乐等） | 🟡 |

### 2.6 我的乐库及各子页

| 页面 | 桌面参考 | 移动端截图 | 结论 |
|---|---|---|---|
| 我的乐库枢纽 | 侧栏直接分组 | `v0.8-ui-library.png`：7 项入口，顺序与桌面一致，带计数/说明 | ✅（移动端适配） |
| 私人 FM | `personal_fm.png` | `v0.8-ui-fm.png`：红心/小众/速览 + 口味/风格/探索 + 大封面卡 + 喜欢/播放 + 推荐预览，真实上游 | ✅ 结构一致 |
| 一起听 | 无对应桌面截图（桌面为众乐房） | `v0.8-ui-together.png`：发现/我的房间、筛选、房间号加入、创建房间、房间列表 | ✅ 功能完整（写操作未验证） |
| 我的云盘 | 无对应桌面截图 | `v0.8-ui-cloud.png` | 未逐项比对（本轮未查看截图细节） |
| 已购音乐 | 无对应桌面截图 | `v0.8-ui-purchased.png` | 空态已验证（alpha.2） |
| 播放历史 | 无对应桌面截图 | `v0.8-ui-history.png` | 未逐项比对 |
| 听歌档案 | 无对应桌面截图 | `v0.8-ui-journal.png` | 未逐项比对 |
| 登录页 | `Login.vue` 设计 | `v0.8-token-me.png`、`v0.8-wechat-unconfigured.png`、`v0.8-wechat-not-installed.png` | 登录页四 Tab + 微信页签按桌面设计语言实现；本轮未重新截图对照 |

### 2.7 设置与外观

| 项 | 桌面端 | 移动端 | 判定 |
|---|---|---|---|
| 设置入口 | 侧栏账号卡齿轮 → 设置页（`settings.png`） | 侧栏账号卡齿轮 → `SettingsScreen`（外观与界面 / 页面歌词 / 播放体验 / 数据与安全 / 关于） | ✅（alpha.6） |
| 主题/主题色/字体/歌词外观 | 设置页集中管理 | 设置页集中入口，点击打开主题切换 / 主题色弹窗（跟随封面 / 预设 / 自定义 + 全局开关）/ 字体 / 歌词显示 | ✅（alpha.6 截图复核：`v0.8-ui-settings-accent-alpha6.png`） |
| 界面显示 | `InterfaceSettingsSection.vue`：音质音效徽标、桌面歌词状态、播放列表计数、搜索框默认推荐词、侧边栏折叠 | “界面显示”分区：音质音效徽标（默认开）、播放列表计数（默认开），文案与桌面一致，DataStore 持久化并联动播放页角标 | 🟡 已对齐两项（alpha.8：`v0.8-ui-settings-interface-alpha8.png`）；桌面歌词状态/搜索默认推荐词/侧边栏折叠待补 |
| 其余桌面分区 | 页面歌词（背景模糊/律动/过滤等）、播放体验（替换队列/自动播放/淡入淡出/音量均衡/自动跳过）、实验性（空间音效 IR 等）、数据（备份/导入/黑名单/清除数据/缓存/日志/开发者工具）、播放器（缓冲/采样率/无缝播放等） | 页面歌词（歌词显示）、播放体验（导入本地音乐、自动领取 VIP、通知栏状态）、数据与安全（诊断与导出） | ❌ 桌面独有项多数待补（alpha.8 仅完成“界面显示”两项） |

### 2.8 播放页（桌面 `lyric.png` / `LyricPage.vue` / `PlayerBar.vue`，alpha.5 复核）

| 项 | 桌面端 | 移动端（横屏，alpha.5） | 判定 |
|---|---|---|---|
| 顶栏 | 左关闭（`chevron-down`）+ 中间标题/歌手 + 右设置 | 左关闭（`chevron-down`）+ 标题/歌手 + 右 `dots-vertical`（操作弹窗）/ 收藏（`heart` / `heart-filled`） | 🟡 右侧入口按触控合并，图标同款 |
| 歌词排版 | `LyricScroller.vue`：当前行 1.5rem、其他 1.2rem，行距与内边距按 rem 比例，上下渐隐，当前行居中 | 当前行 30sp / 其他 22sp（紧凑 24/18sp），行内边距 15/11dp，上下渐隐，当前行居中 | ✅ |
| 逐字染色 | 当前行每字符按进度 `background-position-x` 连续擦除（Color Wiping），播放时钟由 `performance.now()` 外推 | 每字符按起止时间在已播色文本上 `clipRect` 连续擦除叠加，帧时钟 `withFrameNanos` 外推，倍速与暂停正确 | ✅（副歌词逐字未做） |
| 点击歌词跳转 | 是 | 是（`seekToMs`） | ✅ |
| 进度条 | `Slider.vue`：3px 轨道、主色已播段、10px 白色圆形滑块（描边 + 投影），两侧 10px 等宽时间 | 3dp 轨道、主色已播段、10dp 白色滑块（描边 + 投影、拖动放大）、10sp 等宽时间 | ✅（未做高潮刻度与悬停显现） |
| 播放控制 | 模式 / 上一首 / 圆形播放按钮（38px，`bg-white/15` + 描边）/ 下一首，Tabler 图标 | 同结构：模式 22dp、上下首 22dp、38dp 圆按钮（播放 16dp 偏移居中 / 暂停 20dp） | ✅ |
| 右侧功能按钮 | 倍速 `gauge` / 音质 `AudioWaveIcon` / 音效 `adjustments` / 队列 `list`，20px，默认 50% 白、激活纯白，白底黑字角标 | 同图标、同尺寸、同色阶与白底黑字角标（`SD/HQ/SQ/HR/DSD`、`FX/EQ`、倍速） | ✅（角标位置按触控间距收紧，不再被裁剪） |
| 倍速弹层 | 滑杆 0.1–5.0 + 7 预设 + 当前值重置 | 同结构 | ✅ |
| 音质弹层 | 5 档彩色徽标 + 勾选，不支持档位灰显 | 5 档 + 彩色徽标 + 勾选图标，未提供档位灰显 | ✅ |
| 音效与均衡器 | 三页签：11 预设 3 列 / 10 段竖滑杆 + 8 预设 + 重置 / 空间音效（IR） | 同结构；空间音效“暂无音效文件” | 🟡 空间音效未支持 IR |
| 曲目信息标签 | 音质/音效/解码引擎胶囊 | 同款胶囊（如“标准 · 192 kbps · 音效: 钢琴 · 试听片段” + “平台解码 · MediaPlayer”） | ✅ |
| 迷你播放条 | 3px 进度、主色已播段、Tabler 播放/暂停/下一首 | 已对齐（3dp、主色、`pause` 20dp / `play` 17dp 偏移 / `player-skip-forward` 24dp） | ✅ |
| 其他桌面按钮 | 音量、分享、桌面歌词、设置 | 未实现（移动端无对应场景） | 🟡 可接受适配 |

### 2.9 MV 详情与播放（桌面 `MvDetail.vue` / `mappers/video.ts`，alpha.8）

| 项 | 桌面端 | 移动端（横屏，alpha.8） | 判定 |
|---|---|---|---|
| 内容列宽 | `min(1120px, calc(100% - 32px))` 居中 | 680dp 居中（触控适配，WSA 横屏 1920×1080 下约 853px） | 🟡 宽度按触控收窄，居中一致 |
| 视频区 | 播放器 + 全屏控制 | 16:9 `VideoView` + 右下“全屏播放”圆形按钮；全屏横屏（`SENSOR_LANDSCAPE`）+ 隐藏系统栏 + 左上“退出全屏”，返回/退出恢复方向与系统栏 | ✅ |
| 信息卡 | 推荐版本徽标、标题、作者（` / ` 连接）+ `· 发布于 {publishText}`、版本切换器 `上一版 / i / n / 下一版`（仅多版本）、统计四格 `播放量/时长/收藏/下载`、话题/备注标签、标签 chips、简介 | 同结构同文案；`formatPlayCount`（亿/万）与 `formatDuration` 同桌面；发布日期统一 `YYYY-MM-DD` | ✅ |
| 视频片源 | “视频片源”分区，卡片 label + `codec / W×H / kbps / MB` 徽标 + 右侧“当前播放/切换”；空态“暂无更多片源” | 同结构同徽标同文案；片源按 h265→h264→mkv × fhd→hd→qhd→sd→ld 收集、按 hash 去重合并、分辨率/码率降序；搜索 hash 额外查特权合并 | ✅ |
| 加载/错误 | “正在加载 MV ...”、“正在切换片源...”、“当前视频暂时无法播放”、“暂无可播放的视频”、“视频解码失败，请切换其他片源” | 前四条已实现（含“重试”按钮）；无独立解码失败分支（`VideoView` 统一报错） | 🟡 解码失败文案未细分 |
| 播放联动 | 播放 MV 时暂停音乐 | 开始播放时 `manager.togglePlayback()` 暂停音乐 | ✅ |
| 收藏/写操作 | 桌面有 MV 收藏入口（`user_video_collect/love`） | 未实现（写接口未找到） | ❌ 待补 |

### 2.10 播放页角标开关（桌面 `LyricPlayerControls.vue` / `PlayerBar.vue`，alpha.8）

| 项 | 桌面端 | 移动端 | 判定 |
|---|---|---|---|
| 音质/音效徽标 | `showAudioQualityBadge` 控制 `QualityPopover/EffectPopover` 角标 | 同开关（设置页“音质音效徽标”），关闭后音质/音效按钮角标隐藏 | ✅（`v0.8-ui-player-badges-on-alpha8.png` / `v0.8-ui-player-badges-off-alpha8.png`） |
| 播放列表计数 | `showPlaylistCount` 控制队列角标，`>99` 显示 `99+`，白底黑字胶囊 | 同开关（“播放列表计数”），`>99` 显示 `99+`，同款白底黑字角标 | ✅ |

## 3. 下一轮优先项（按影响排序）

1. 设置页其余桌面独有项：播放体验（播放替换队列、启动自动播放、音量淡入淡出、音量均衡、自动跳过错误）、播放器（缓冲/采样率/无缝播放）、实验性（空间音效 IR 文件与设置）、数据（备份/导入/黑名单/清除数据/缓存/日志/开发者工具）、页面歌词（桌面歌词设置、背景模糊/律动/过滤可视化入口）。
2. 播放页余项：空间音效 IR、副歌词（翻译/音译）逐字染色、进度条高潮刻度、音量/分享/桌面歌词按钮。
3. 侧栏歌单余项：导入歌单；取消收藏在真实收藏歌单上的真机复验；MV 收藏（待确认桌面写接口）；搜索结果收藏按钮与批量操作。
4. 补全云盘/已购/历史/听歌档案与桌面同位置的逐项比对截图；实体机/竖屏验证（含 MV 竖屏全屏、侧栏排序竖屏布局）；微信授权与短信/密码真实上游。

## 4. 说明

- 本轮为第一轮对照，仅覆盖横屏（WSA 1920×1080）登录态；竖屏/实体机未覆盖。
- 所有移动端截图来自签名 release 包 `0.8.0-alpha.2` 源码加上本轮两处修复后的构建，使用真实账号登录；截图不含凭据。
