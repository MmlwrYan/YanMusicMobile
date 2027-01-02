# YanMusicMobile

YanMusic 的 Android 原生移动端。当前发布 **v0.8.0-alpha.8 预览版**（桌面功能与外观对齐）：在线内容只接酷狗单音源；在 v0.7.0 的错误分类/有限重试/离线恢复/脱敏诊断之上，补齐全部登录方式（酷狗扫码、手机验证码、账号密码、手动 token、**微信直接打开微信 App 授权**）、每日畅听/概念 VIP 权益、探索发现、搜索六分类页签（单曲/歌单/专辑/歌手/歌词/MV）与 MV 详情/播放（版本切换、清晰度/编码片源切换、全屏横屏）、搜索历史/热门分类/输入联想、登录后首页“推荐歌单（推荐/Hi-Res）+ 编辑精选”、我最喜爱分类、私人 FM、已购音乐、播放历史与统计、听歌档案、我的云盘（含 SAF 上传与取链）、一起听（众乐房）、独立设置页与侧栏账号卡/歌单区（新建/删除歌单、添加到歌单、从歌单删除、排序）、设置页“界面显示”（音质音效徽标、播放列表计数，联动播放页角标）、主题/主题色/字体/歌词外观/系统减少动画，播放页对齐桌面（Color Wiping 逐字歌词、倍速/音质/音效与均衡器、桌面同款进度条与 Tabler 图标），并换用 YanMusic 官方图标与“为您推荐 / 探索发现 / 搜索 / 我的乐库 / 我的”导航。安装包与 SHA-256 见 [GitHub Release v0.8.0-alpha.8](https://github.com/MmlwrYan/YanMusicMobile/releases/tag/v0.8.0-alpha.8)。**这是 alpha 预览，不代表 v0.8.0 门槛通过**：微信授权/登录需真实 AppID/AppSecret、中转部署与实体手机验证（发布包未含凭据），短信/密码登录真实上游、v0.7.0 退出门余项尚未完成，详见 [v0.8.0-alpha.8 验证记录](docs/VERIFICATION-v0.8.0-alpha.8.md)；v0.9 完成正式发布门槛。

> 版本规划与后续门槛见 [v0.x 路线图](docs/ROADMAP.md)（含 [§4.1 桌面端对齐门槛与排期](docs/ROADMAP.md#41-桌面端对齐门槛2026-12-29-增补2026-12-31-加入登录全局-ui正式版前置)）；最新 WSA 真实验证记录见 [v0.8.0-alpha.8 验证记录](docs/VERIFICATION-v0.8.0-alpha.8.md)（MV 页补全/侧栏歌单排序/界面显示）与 [v0.8.0-alpha.7 验证记录](docs/VERIFICATION-v0.8.0-alpha.7.md)（侧栏歌单写操作/搜索历史·热词·联想） [v0.8.0-alpha.6 验证记录](docs/VERIFICATION-v0.8.0-alpha.6.md)（搜索六页签/MV/推荐歌单与编辑精选/设置页/侧栏歌单）与 [v0.8.0-alpha.5 验证记录](docs/VERIFICATION-v0.8.0-alpha.5.md)（歌词 Color Wiping/播放控制/音效与均衡器）与 [v0.8.0-alpha.4 验证记录](docs/VERIFICATION-v0.8.0-alpha.4.md)（卡片观感/动效/账号档案）与 [v0.8.0-alpha.3 验证记录](docs/VERIFICATION-v0.8.0-alpha.3.md)（UI 对照第一轮）与 [v0.8.0-alpha.2 验证记录](docs/VERIFICATION-v0.8.0-alpha.2.md)（微信实现与真实账号验收）、[v0.8.0-alpha.1 验证记录](docs/VERIFICATION-v0.8.0-alpha.1.md)，v0.8 各功能取舍见 [ADR-006 起](docs/DECISIONS.md)（旧版验证：[v0.7.0](docs/VERIFICATION-v0.7.0.md)、[v0.6.0](docs/VERIFICATION-v0.6.0.md)、[v0.5.0](docs/VERIFICATION-v0.5.0.md)、[v0.4.0](docs/VERIFICATION-v0.4.0.md)、[v0.3.0](docs/VERIFICATION-v0.3.0.md)、[v0.2.0](docs/VERIFICATION-v0.2.0.md) 与 [v0.1.0](docs/VERIFICATION-v0.1.0.md)）。

![平板横屏首页（v0.8.0-alpha.1 release）](docs/screenshots/v0.8-home.png)

## v0.8.0-alpha.8 新增（预览）

- **MV 页补全**：新增 `MvProtocol`（版本记录解析、特权片源解析、h265→h264→mkv × fhd→hd→qhd→sd→ld 片源收集、按 hash 去重合并并按分辨率/码率排序、日期规范化）；`KugouClient.mvVersions`（`/kmr/v1/audio/mv`）与 `mvPrivilegeSources`（`/v1/get_video_privilege`），`SearchMv.albumAudioId` 取 `MixSongID`。`MvPlayerScreen` 重写：680dp 居中内容列、16:9 视频 + 全屏播放（横屏 + 隐藏系统栏 + 退出全屏恢复）、信息卡（推荐版本徽标、作者与发布日期、`上一版 / i / n / 下一版` 版本切换、播放量/时长/收藏/下载四格、话题/备注与标签、简介）、视频片源列表（编码/分辨率/码率/大小徽标、当前播放/切换）、加载/错误/重试文案，播放时暂停音乐。
- **侧栏歌单排序**：`PlaylistSortOrder`（默认顺序 / 时间正序 / 时间倒序 / 字母正序 / 字母倒序）；默认收藏与我喜欢置顶，其余按时间（`createTime`）或中文 Collator 名称排序；侧栏标题行排序图标弹出菜单，非默认时主色高亮，排序方式持久化。
- **设置页“界面显示”**：新增“音质音效徽标”“播放列表计数”两项开关（默认开），联动播放页音质/音效/队列按钮角标（计数 >99 显示 `99+`）；“自动领取 VIP”改为同款开关行。
- **修复**：设置页被 MV/歌手覆盖层遮挡。
- **验证与边界**：235 项单测（新增 `MvProtocolTest` 8 例、`PlaylistSortTest` 5 例、`SettingsInterfaceDisplayTest` 2 例）、`lintVitalRelease`、签名与 16KB 对齐通过；版本 `0.8.0-alpha.8`/15，产物 `artifacts/YanMusicMobile-v0.8.0-alpha.8.apk`（SHA-256 `994cfa85…15a6`）。WSA 覆盖安装走通晴天 MV（播放、信息卡、1/12→2/12 版本切换、全屏/退出）、Lôve MV（720P + 432P 片源合并与切换）、界面显示开关与播放页角标联动、侧栏排序五项/重启持久化/切回默认。**仍未完成**：设置页其余桌面独有项、播放页余项、MV 收藏、侧栏歌单导入、取消收藏真机复验、微信真机授权、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏。

![v0.8.0-alpha.8 晴天 MV 播放与信息卡](docs/screenshots/v0.8-ui-mv-detail-alpha8.png)

![v0.8.0-alpha.8 MV 信息卡与片源列表](docs/screenshots/v0.8-ui-mv-hero-alpha8.png)

![v0.8.0-alpha.8 MV 全屏横屏](docs/screenshots/v0.8-ui-mv-fullscreen-alpha8.png)

![v0.8.0-alpha.8 设置页界面显示](docs/screenshots/v0.8-ui-settings-interface-alpha8.png)

![v0.8.0-alpha.8 侧栏歌单排序菜单](docs/screenshots/v0.8-ui-sidebar-sort-menu-alpha8.png)

![v0.8.0-alpha.8 播放页角标（开）](docs/screenshots/v0.8-ui-player-badges-on-alpha8.png)

## v0.8.0-alpha.7 新增（预览）

- **侧栏歌单写操作**：新建歌单（`CreatePlaylistDialog`，标题/说明/隐私开关/取消/创建，空名称禁用）、删除歌单与取消收藏确认框（`RemovePlaylistDialog`，默认收藏/我喜欢不显示删除按钮）、歌曲“添加到歌单”（`AddToPlaylistPicker`，名称 + `N 首`）、自建歌单内“从歌单删除”（`fileid` 取 `Track.playlistFileId`）；上游分别走 `/cloudlist.service/v5/add_list`、`/v2/delete_list`（AES-CBC + RSA 加密请求）、`/cloudlist.service/v6/add_song`、`/v4/delete_songs`；写操作后轮询刷新应对上游约 1.5~2.5 秒最终一致性延迟，结果统一 Toast。
- **搜索补全**：历史搜索（去重前置最多 20 条、DataStore 持久化、chip 单条删除、垃圾桶清空）、“热门搜索”分类 tabs 与关键词 chips（`/api/v3/search/hot_tab`，回退 mobilecdn 热词/本地词条）、输入联想（`/v2/getSearchTip`，300ms 防抖、分组下拉、过滤 MV、点击即搜）；清空输入框回到发现页。
- **验证与边界**：220 项单测（新增 `PlaylistWriteProtocolTest` 12 例）、`lintVitalRelease`、签名与 16KB 对齐通过；版本 `0.8.0-alpha.7`/14，产物 `artifacts/YanMusicMobile-v0.8.0-alpha.7.apk`（SHA-256 `70ff1358…4088`）。WSA 覆盖安装走通新建歌单 → 添加到歌单 → 详情见歌 → 从歌单删除 → 删除歌单，并核对账号歌单恢复原 10 个；搜索历史/热词/联想与重启持久化通过。**仍未完成**：MV 页补全、设置页桌面独有项、播放页余项、侧栏歌单排序/导入、取消收藏真机复验、微信真机授权、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏。

![v0.8.0-alpha.7 新建歌单对话框](docs/screenshots/v0.8-ui-playlist-create-dialog-alpha7.png)

![v0.8.0-alpha.7 歌曲操作弹窗（添加到歌单）](docs/screenshots/v0.8-ui-track-dialog-add-alpha7.png)

![v0.8.0-alpha.7 搜索历史与热门搜索](docs/screenshots/v0.8-ui-search-history-hot-alpha7.png)

![v0.8.0-alpha.7 搜索输入联想](docs/screenshots/v0.8-ui-search-suggest-alpha7.png)

## v0.8.0-alpha.6 新增（预览）

- **搜索六分类页签**：单曲 / 歌单 / 专辑 / 歌手 / 歌词 / MV，每类独立分页、加载更多、总数与空/错/重试；上游切换为桌面同款 complexsearch（`/v3/search/song` 与 `/v1/search/{special,album,author,lyric,mv}`），新增 `SearchProtocol`、`SearchManager`、`SearchScreen`。歌词结果带片段并可点击播放；歌单→歌单详情，专辑→专辑详情，歌手→歌手详情，MV→MV 播放页。
- **MV 播放页**：`trackermv.kugou.com/v2/interface/index`（lite 盐 `key`）取链，系统 `VideoView` 播放，带加载/失败重试与信息区。
- **首页“推荐歌单 + 编辑精选”**：推荐歌单支持 `推荐(0)` / `Hi-Res(11292)` 分类切换（`/v2/special_recommend`）；编辑精选走 `/v1/daily_recommend`（按桌面规则过滤 `type==1` 且有 `global_collection_id/global_special_id`）；公开歌单歌曲改用桌面同款 `/pubsongs/v2/get_other_list_file_nofilt`（`collection_*` gid）。
- **独立设置页与侧栏账号卡**：侧栏顶部账号卡（头像/昵称/`Lv.等级 · 查看我的`/齿轮）→ `SettingsScreen`（外观与界面、页面歌词、播放体验、数据与安全、关于），复用现有主题/主题色/字体/歌词/自动领取 VIP/诊断等弹窗。
- **侧栏歌单区**：`/v7/get_all_list` 解析自建歌单 / 收藏歌单，支持刷新、错误重试与点击打开歌单详情；空态明确提示。
- **验证与边界**：208 项单测、`lintVitalRelease`、签名与 16KB 对齐通过；版本 `0.8.0-alpha.6`/13，产物 `artifacts/YanMusicMobile-v0.8.0-alpha.6.apk`（SHA-256 `15291fbb…3299`）。WSA 覆盖安装验收：六页签真实结果与加载更多、歌词结果播放、MV 出画面、专辑/歌手/歌单详情、推荐歌单 Hi-Res 切换与编辑精选、侧栏歌单与设置页。**仍未完成**：侧栏歌单新建/删除/取消收藏/排序/导入、微信真机授权、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏、副歌词逐字染色与空间音效 IR。

![v0.8.0-alpha.6 搜索·单曲](docs/screenshots/v0.8-ui-search-song-alpha6.png)

![v0.8.0-alpha.6 搜索·歌单](docs/screenshots/v0.8-ui-search-playlist-alpha6.png)

![v0.8.0-alpha.6 搜索·MV](docs/screenshots/v0.8-ui-search-mv-alpha6.png)

![v0.8.0-alpha.6 搜索·歌词（正在播放）](docs/screenshots/v0.8-ui-search-lyric-alpha6.png)

![v0.8.0-alpha.6 首页推荐歌单与编辑精选](docs/screenshots/v0.8-ui-home-recommend-alpha6.png)

![v0.8.0-alpha.6 偏好设置](docs/screenshots/v0.8-ui-settings-alpha6.png)

## v0.8.0-alpha.5 新增（预览）

- **歌词对齐桌面并改为连续染色（Color Wiping）**：当前行 30sp / 其他行 22sp、行距与内边距按桌面 `LyricScroller.vue` 比例；当前行居中、上下渐隐；逐字按字符起止时间从左向右连续擦除染色（不再到点跳色），每帧至多两次文本绘制；点击歌词行可跳转播放。
- **倍速 / 音质 / 音效与均衡器对齐桌面**：倍速 0.1–5.0（0.1 步进、0.5/0.75/1.0/1.25/1.5/2.0/3.0 预设，非默认时按钮显示倍速徽标）；音质 5 档（标准 SD / 高品质 HQ / 无损 SQ / Hi-Res HR / 臻品音质 DSD）优先按 `relate_goods` 取链并逐级回退，切换后重载并保持进度；音效 11 预设（原声/钢琴/人声/伴奏/重低音/古风/唢呐/DJ/蝰蛇母带/蝰蛇全景声/蝰蛇超清）走酷狗音效流，均衡器 10 段 + 8 预设（`DynamicsProcessing` pre-EQ，含 headroom 衰减），空间音效页签提示“暂无音效文件”；“我的”页移除“音质偏好”行。
- **进度条与图标搬用桌面同款**：进度条改为桌面 Slider 样式（3px 轨道、10dp 白色圆形滑块、主色已播段、10sp 等宽时间）；播放页、迷你播放条、歌曲行/卡片、操作弹窗全部换用桌面 Tabler 线性图标（gauge / AudioWave / adjustments / list / repeat / repeat-once / shuffle / skip-back / skip-forward / play / pause / heart / dots / chevron-down / check / x 等）；功能按钮角标改为桌面同款白底黑字胶囊并修复被圆形裁剪导致“SQ 角标显示不全”的问题。
- **修复均衡器挂载失败**：`DynamicsProcessing.Config.Builder` 的 `preEqInUse` 参数与频段数不匹配导致 WSA 运行时 `IllegalArgumentException: PreEqBandCount changed from 0 to 10`，已修正并在 `onPreparedListener` 重试挂载（日志 `DynamicsProcessing attached session=… bands=10`）。
- **验证与边界**：198 项单测、`lintVitalRelease`、签名与 16KB 对齐通过；版本 `0.8.0-alpha.5`/12，产物 `artifacts/YanMusicMobile-v0.8.0-alpha.5.apk`（SHA-256 `5c4c4328…b68b`）。WSA 覆盖安装验收：Color Wiping 逐字染色、倍速/音质/音效/均衡器弹层与切换重载、徽标显示、均衡器挂载。**仍未完成**：搜索分类页签、登录后首页“推荐歌单”、独立设置页与侧栏齿轮入口、侧栏歌单区、微信真机授权、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏、副歌词逐字染色与空间音效 IR。

![v0.8.0-alpha.5 播放页（Color Wiping 歌词 + 桌面同款进度条/图标/徽标）](docs/screenshots/v0.8-ui-player-alpha5.png)

![v0.8.0-alpha.5 播放倍速弹层](docs/screenshots/v0.8-ui-player-speed-alpha5.png)

![v0.8.0-alpha.5 音质选择弹层](docs/screenshots/v0.8-ui-player-quality-alpha5.png)

![v0.8.0-alpha.5 音效与均衡器弹层](docs/screenshots/v0.8-ui-player-eq-alpha5.png)

## v0.8.0-alpha.4 新增（预览）

- **卡片观感修复**：带阴影卡片改为不透明背景（普通卡片 `palette.card`，账号/歌单头图卡用不透明混合渐变 `yanTintedCardBrush`），消除阴影透过半透明背景形成的“色差矩形”。
- **动效对齐桌面**：新增 `YanMotion`（页面 450ms ease-out + 6dp 淡入、换色 300ms、按压回弹、列表错峰入场、封面交叉淡入），全部尊重系统“减少动画”。
- **个人中心**：账号卡片新增等级/关注/粉丝/访客统计行；新增“账号档案”卡（用户 ID / 性别 / 乐龄 / 累计听歌 / 所在地区）。
- **验证与边界**：188 项单测、`lintVitalRelease`、签名与 16KB 对齐通过；版本 `0.8.0-alpha.4`/11，产物 `artifacts/YanMusicMobile-v0.8.0-alpha.4.apk`（SHA-256 `1f8597cb…24ca`）。**仍未完成**：搜索分类页签、登录后首页“推荐歌单”、独立设置页与侧栏齿轮入口、侧栏歌单区、微信真机授权、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏。

![v0.8.0-alpha.4 我的页（统计行与账号档案）](docs/screenshots/v0.8-ui-profile-alpha4.png)

## v0.8.0-alpha.3 新增（预览）

- **UI 逐页对照桌面第一轮**：新增 [UI 对照记录](docs/UI-COMPARISON-v0.8.md) 与 11 张移动端实机截图；修复首页登录后问候为桌面同款 `Hi, 昵称 下午好`，探索发现顶部页签改为桌面同款分段条（新增 `YanSegmentedTabs`）。
- **验证与边界**：185 项单测、`lintVitalRelease`、签名与 16KB 对齐通过；版本 `0.8.0-alpha.3`/10，产物 `artifacts/YanMusicMobile-v0.8.0-alpha.3.apk`（SHA-256 `e6b8ec74…0be4`）。**仍未完成**：搜索分类页签、登录后首页“推荐歌单”、独立设置页与侧栏账号/齿轮入口、个人中心账号档案卡、侧栏歌单区、微信授权真机验证、短信/密码真实上游、v0.7.0 退出门余项、实体机/竖屏。

![v0.8.0-alpha.3 首页（登录问候与桌面同款布局）](docs/screenshots/v0.8-ui-home.png)

![v0.8.0-alpha.3 探索发现（桌面同款分段页签）](docs/screenshots/v0.8-ui-explore.png)

## v0.8.0-alpha.2 新增（预览）

- **微信登录（直接打开微信，不扫码）**：移动应用 OpenSDK `SendAuth` 拉起微信 App，`WXEntryActivity` 回调 code/state 后经最小中转 `POST /wechat/exchange` 换 `openid/access_token`，再按桌面 `login_openplat.js` 语义调酷狗 `/v6/login_by_openplat`。AppSecret 不进 APK；`WECHAT_APP_ID`/`WECHAT_RELAY_URL` 构建期注入，未配置或未安装微信时显示明确提示；登录页微信页签沿用桌面 `Login.vue` 设计语言（绿色 `#07C160`、白卡片、状态字、刷新入口、主按钮）。中转参考实现见 [tools/wechat-relay](tools/wechat-relay/README.md)。
- **真实账号验收与修复**：用真实账号完成 token 登录与资料/VIP/收藏/私人 FM/云盘/一起听/已购/登录态播放的 WSA 上游验证；修复 token/短信登录主机证书不匹配（改走 gateway + x-router，避免明文 HTTP）、账号卡片误用旧 `vip_type` 显示“未开通会员”（改以 VIP 详情 tvip/svip 为准并显示桌面同款“畅听/概念”徽标）、已购音乐请求体缺 `appid`/`clientver`。
- **验证与边界**：185 项单元测试、`lintVitalRelease`、签名与 16KB 对齐通过；版本 `0.8.0-alpha.2`/9，产物 `artifacts/YanMusicMobile-v0.8.0-alpha.2.apk`（SHA-256 `bae0507b…374d`）。**仍未完成**：微信授权/openplat 真实登录（待凭据、中转部署与实体手机）、短信/密码真实上游、UI 逐页对照桌面、实体机/竖屏、v0.7.0 退出门余项。

![真实账号登录后的“我的”页（畅听/概念徽标与每日权益）](docs/screenshots/v0.8-token-me.png)

![微信登录未配置提示](docs/screenshots/v0.8-wechat-unconfigured.png)

## v0.8.0-alpha.1 新增（预览）

- **登录与账号**：全屏登录页按桌面 `Login.vue` 重构，提供酷狗扫码、手机验证码、账号密码、手动 token 四个入口（微信入口未显示，依赖桌面服务端凭证，见 ADR-006）；验证码发送/登录、账号密码、手动 token 的协议层（AES/RSA/签名/响应解密）与 `AuthManager` 表单状态机落地；受限安全验证容器复用既有受控 WebView，取消清空待重放动作、完成后仅重放一次。
- **每日 VIP 权益**：“我的”页登录后显示畅听/概念两张权益卡（服务器时间 UTC+8、月度领取记录、概念身份、297002 视为已升级）；默认关闭、DataStore 持久化的 `autoReceiveVip` 开启后每用户每服务器日期最多自动尝试领取→升级一次，失败静默不阻塞播放。
- **探索发现**：歌单、排行榜、新碟上架、新歌速递、歌手五个页签，真实上游请求与加载/空/错误重试/分页；歌单分类 chips；新碟与已购共用专辑详情；歌手详情与关注/取消关注。
- **乐库与个人数据**：我最喜爱新增歌手/用户/专辑/视频四类账号页签（视频不播放）；私人 FM（红心/小众/速览、喜欢/不喜欢反馈、队列末尾续批）；已购音乐单曲/专辑页签、本地搜索、专辑详情与播放；播放历史 Room v1→v2 迁移、搜索、按本地日期分组、播放次数、单条移除、清空与统计页签；听歌档案独立库（7/14/30/90 天、时间轴、6 周表、时段/情绪分布、年度回顾、复制摘要、清空）。
- **我的云盘**：容量、列表分页、搜索、排序、删除二次确认；SAF 选音频后五步分片上传（流式 MD5、1 MiB 分片、秒传、进度/失败提示）；`cloud:` 曲目真实取链并接入播放队列。
- **一起听（众乐房）**：房间列表与分页、“发现房间/我的房间”范围（历史 + 详情校验）、已加载房间搜索与标签筛选、按房间号加入、创建房间、邀请链接（桌面同格式分享文案与二次编码）、成员/歌单/最近队列、本机播放房间歌曲与跟随远端/回传控制、房主控制、房间聊天与房主开关、点歌与待唱处理、心跳与生命周期。
- **外观与歌词**：三态主题（旧 `dark_theme` 迁移）、主题色来源 `cover/preset/custom` 与 10 预设/自定义 hex、全局与页面歌词字体（系统五族、15 个样式）、歌词显示（翻译开关、字号 70%–140%、字重 W100–W900、封面模糊、已播/未播字色、过滤正则）、音译、背景律动近似、KRC 逐字时间与逐字着色、系统“减少动画”读取。
- **品牌与导航**：YanMusic 官方图标重切自适应前景/单色/通知小图标与 `BrandMark`；底部页签与侧栏改为“为您推荐 / 探索发现 / 搜索 / 我的乐库 / 我的”，“我的乐库”为 7 项分区枢纽。
- **验证与边界**：176 项单元测试、`lintVitalRelease`、签名与 16KB 对齐通过；v0.7.0 → alpha.1 覆盖升级保留队列/收藏/主题/偏好并完成 Room 迁移；WSA 冒烟与连续播放采样见 [验证记录](docs/VERIFICATION-v0.8.0-alpha.1.md)。**未完成**：微信登录、真实账号上游全链路、UI 逐页对照桌面、实体机/竖屏、v0.7.0 退出门余项。

![v0.8 探索发现](docs/screenshots/v0.8-explore.png)

![v0.8 我的乐库枢纽](docs/screenshots/v0.8-library.png)

![v0.8 release 真实无损播放](docs/screenshots/v0.8-player.png)

## v0.7.0 新增

- **统一错误分类与下一步动作**：离线、超时、网络、DNS/TLS、上游协议/服务、需要验证、登录失效、权益不足、地区受限、地址过期、CDN 拒绝、解码、本地文件、存储、播放器和未知错误都有独立分类、用户文案和“下一步：…”提示；界面不直接抛 HTTP 状态、上游原文或异常堆栈，原始码只进脱敏诊断。见 [ADR-005](docs/DECISIONS.md)。
- **每曲有限重试与退避**：初始尝试之外每曲每轮最多再试 2 次（日志与界面显示“本曲已重试 n/2 次”），退避基准 1s/2s、±25% 抖动；只有稳定播放 3 秒后才重置预算，准备成功但立刻失败的流不会形成循环。准备超时 45s、进度停滞 25s 会进入明确超时终态。
- **可恢复终态与队列保护**：自动续播时连续失败最多跳过 3 首，不从队尾绕回；用户主动点播失败不静默切歌；手动“重试播放”重置本曲预算并用新地址，不改队列。地址过期/CDN 拒绝强制刷新当前曲目 lease，下一首旧地址作废；预取失败同曲每轮最多 3 次并退避，不再每秒刷请求。
- **掉线与恢复**：`NetworkMonitor` 监听默认网络；播放中掉线进入“等待网络恢复”并保留位置，恢复后 120 秒内自动重新取链从原位置继续，超过 120 秒保持暂停并明确提示，必须用户点击播放。掉线/暂停/本地曲目/终态不会因网络回调误出声或改变队列。
- **脱敏诊断与系统导出**：我的 → 诊断与导出显示引擎/音频输出、当前曲目身份、队列/版本、最近错误分类/重试次数和最多 120 条本机事件；导出经系统文件选择器保存，不自动上传、不接第三方统计/崩溃 SDK。URL 只留 scheme/host/path，`content://` 用占位符，token、cookie、dfid、mid、signature、accesskey、qrcode、userid、guid、authorization、password、secret 等键值脱敏；本地曲目不导出 URI。
- **Release 无调试入口**：Intent 故障注入与 debug-only 广播接收器仅存在于 Debug（release 清单已验证不含 `DebugFaultReceiver` / `DEBUG_FAULTS`），Release 的 `BuildConfig.DEBUG=false`，界面没有调试开关。
- **真实升级**：v0.6.0 → v0.7.0 覆盖安装通过（versionCode 6→7，同一签名），8 首队列、当前曲目、16.7 秒暂停进度、收藏、深色主题与无损偏好全部保留；启动不建 PlaybackService/MediaSession、不自动出声；升级后播放可用“无损 · 378 kbps”。
- **验证边界**：79 项单元测试、`lintVitalRelease`、签名/16KB 对齐通过。超时/权益/地区/登录/解码/缺字段/网关 403/CDN 中断/高延迟取消与脱敏导出已在 WSA 走通；**完整连续 3 首自动跳过、>120s 长离线、60 分钟/20 首长播、真实 Wi‑Fi/蜂窝切换、实机存储写满和 v0.7 后台/息屏/Activity 重建尚未完整验证**，详见 [v0.7.0 验证记录](docs/VERIFICATION-v0.7.0.md)，不计作退出门全部通过。

![v0.7 超时终态、下一步与重试播放](docs/screenshots/v0.7-timeout-terminal.png)

![v0.7 诊断与导出（release 升级后）](docs/screenshots/v0.7-diagnostics.png)

![v0.7 等待网络恢复](docs/screenshots/v0.7-offline-wait.png)

![v0.7 release 升级后真实无损播放](docs/screenshots/v0.7-release-lossless.png)

## v0.6.0 新增

- **KRC/LRC 行级歌词与翻译**：优先取酷狗 KRC，解码后只解析行级时间和文本（不追求逐字动画/桌面歌词/特效），并从 `[language:...]` 逐行合并翻译；普通 LRC 作为回退。翻译行数与歌词行数不一致、内容损坏或缺失时整段隐藏，避免错位贴词。支持的 LRC/KRC、多时间标签、offset 和纯音乐占位行均有纯函数实现与单测。
- **歌词身份与时长对齐**：搜索同时带标题、酷狗 hash 与时长；候选按规范化标题、已知歌手（含常见简繁/近似一字差异）、时长容差和上游 `score` 排序。错歌、同名翻唱、时长差异过大的版本会被拒绝并显示“暂未找到匹配的歌词”；明确的伴奏/钢琴曲/纯音乐元数据直接显示“纯音乐，请欣赏”，不拿原曲歌词硬贴。
- **有界、带期限的歌词缓存**：按 `hash:duration` 以曲目为键保存解析后的行与翻译，默认最多 **80 首 / 72 小时**，存于应用 `cacheDir/lyrics`；超出淘汰最久未用，过期删除，损坏/非本版本文件按未命中处理，`FAILED` 不缓存。播放页菜单提供“重新加载歌词”和“清理歌词缓存”，清理使用 epoch 防止旧请求把结果写回。
- **取消旧请求，防止串词**：歌词 HTTP 使用可取消的 OkHttp 异步请求；切歌、重试和 seek 都取消旧请求并递增代次，旧请求结果即使晚到也无法覆盖当前曲目。刷新已有歌词失败时保留当前歌词；首次加载失败显示明确失败态与“重试歌词”，不影响音频播放。
- **播放页状态清晰**：区分加载中、有词、翻译缺失（自动隐藏）、无匹配歌词、纯音乐、本地无歌词和请求失败；高亮行完全由播放位置驱动，暂停/继续/seek/切歌后按当前位置立即重算。长歌词/长翻译有行数上限和省略，不每帧请求网络；暂停时 tick 不再重复写相同状态。
- **真实封面与真实音质**：封面真实加载，内存缓存改为按解码位图字节数计上限 **32 MiB**（输入 ≤6 MiB、解码长边 ≤1024px），失败统一占位；播放页只显示实际拿到的流档位（例如设置偏好“无损”但匿名免费源只返回 128 kbps 时显示“标准 · 128 kbps”），不把请求档位当结果。
- **队列面板成形**：点击队列项改为保留队列的 `playAt` 跳转；打开时自动滚动到当前项；移除、清空、跳转均可用。`"播放全部"`的队列与搜索结果一致，`"下一首播放"`插入的曲目会出现在当前项之后并实际优先播放。127 首队列（含长歌名/长歌手、在线+本地）在播放页与面板中可滚动和跳转。
- **响应式布局修正**：长歌名/长歌手补齐显式行高，避免两行标题重叠；有翻译时减少可见歌词行数，防止挤掉控制区；412dp 窄屏、紧凑横屏和 1280×720dp 宽屏均验证控制条不被遮挡（紧凑布局正文可滚动，控制条固定）。
- **真实升级验收**：公开 v0.5.0 → v0.6.0 覆盖安装通过（versionCode 5→6，同一签名）。升级后保留 30 首队列、当前索引、暂停进度 73.9s、收藏、LOSSLESS 偏好和深色主题；启动不创建服务/MediaSession、不自动出声，随后播放页以新 KRC 能力加载出翻译歌词。

![v0.6 真实 KRC 歌词和中文翻译](docs/screenshots/v0.6-lyrics-translation.png)

![v0.6 127 首长队列自动定位长标题当前项](docs/screenshots/v0.6-queue-127.png)

![v0.6 离线有歌词缓存、封面缺失时仍可用](docs/screenshots/v0.6-offline-cached.png)

![v0.6 412dp 窄屏播放页不遮挡控制](docs/screenshots/v0.6-compact-phone.png)

## v0.5.0 新增

- **Room + DataStore 持久化**：曲目身份/展示快照、收藏、最近播放、队列顺序、当前曲目、暂停进度、播放模式、强制下一首和播放状态进入 Room；主题与音质偏好进入 DataStore。只存身份、展示和状态，不存播放地址、Cookie、账号 token 或原始响应。
- **v0.1–v0.4 数据无损迁移**：首次启动逐表读取旧 `yan_music_library` SharedPreferences，保留原顺序、重复队列项、当前索引、进度、模式、音质、主题与强制下一首；迁移成功才写标记，旧文件保留作回退。支持 v0.3 无 albumId 的旧曲目记录与 v0.4 新字段。
- **恢复与节流**：冷启动、强杀和 Android 重启后恢复为暂停态，用户不按播放不自动出声；最近播放在播放器真正开始播放后才记录；进度每 5 秒节流写一次，并在暂停、切歌、退后台、服务移除时补写完整状态。
- **损坏隔离与恢复提示**：旧快照损坏时按收藏/最近/队列逐表解析，只跳过损坏条目；Room 数据库文件损坏时先 `integrity_check`，再逐表抢救可读行，隔离旧库并重建；无法读取时启动弹窗明确提示，不静默清空；DataStore 设置损坏回退默认并提示。整库写满/写入异常只提示“本次改动可能未保存”，不崩溃。
- **真实 SAF 本地播放与不可用标记**：修复 MediaPlayer 无法读取 `/proc/self/fd/N` 的问题，改为把 `content://` URI 交给 `MediaPlayer.setDataSource(Context, Uri)`；持久化 SAF 授权后重启仍可播。文件被删除或授权失效时，曲目保留在收藏/队列并显示“不可用/本地不可用”，点击给出重新导入原因。
- **真实升级链**：v0.3.0→v0.5.0、v0.4.0→v0.5.0 两个公开安装包覆盖升级均保留收藏、最近、8 首队列、进度、随机模式、无损偏好与深色主题；Android 重启后队列恢复但无前台服务、MediaSession、唤醒锁或自动播放。

![v0.5 从 v0.4 升级后恢复当前曲目与主题（暂停）](docs/screenshots/v0.5-upgrade-v04.png)

![v0.5 真实 SAF 文件被删除后保留并显示不可用原因](docs/screenshots/v0.5-local-deleted.png)

![v0.5 数据库表损坏后的恢复提示](docs/screenshots/v0.5-recovery-dialog.png)

## v0.4.0 新增

- **可选酷狗扫码登录**：登录完全可选，匿名仍可浏览与播放。登录流程直接复用酷狗概念版（lite，appid 3116）的二维码接口，未引入二维码库或 Node 中转；界面区分加载、等待扫码、已扫码、成功、过期和错误状态。
- **设备注册与按权益取链**：首次取链前自动向酷狗注册设备，后续按当前账号会话走带签名的 `/v5/url`，请求真实支持的标准 128、HQ 320 和无损 FLAC。取链失败时只在真实可用档位内降级，界面显示 CDN 返回的实际档位，而不是“音质偏好”。
- **账号与权益如实呈现**：显示酷狗昵称、头像和会员状态；需要会员/购买的曲目显示清晰错误，不绕过权益，也不切换音源。登录失效（`20018`）会清除会话并在“我的”页保留提示。
- **凭据只存密文**：账号 token 与设备标识通过 Android Keystore 的 AES-GCM 密钥加密，SharedPreferences 里只有密文；`allowBackup=false`，日志不记录 token、Cookie 或签名地址。退出、切号、失效会清除账号会话，保留设备标识、收藏和本地队列。
- **受限安全验证容器**：遇到 `20028` 且上游给出 `ssa-code` 时，打开酷狗官方 HTTPS 验证页；只允许 `kugou.com` 及其子域名作为顶层导航，不注入 JavaScript 桥，禁止文件访问、下载和混合内容；用户可取消、超时自动停止，并最多重试一次。
- **新增真实环境证据**：匿名与登录后均验证了免费曲目 128/320/FLAC；真实扫码登录、进程重启恢复会话、退出清理、切号清会话、登录失效、无会员/VIP 拒绝、实际档位降级和受限验证容器的取消/超时/域外导航拦截均留有记录。**已登录且有付费权益、真实试听片段与真实 20028 成功验证仍未完成**，详见下方限制和验证文档。

![v0.4 登录后的账号卡片](docs/screenshots/v0.4-account-card.png)

![v0.4 登录后播放免费无损曲目](docs/screenshots/v0.4-flac.png)

![v0.4 无损偏好只能取到 128 时显示实际档位](docs/screenshots/v0.4-quality-fallback.png)

## v0.3.0 新增（仍然有效）

- **系统媒体会话**：平台 `MediaSession` + `MediaStyle` 通知，通知、锁屏媒体控件和媒体按键共用同一会话；曲目元数据、播放状态、进度和可执行动作实时更新。
- **统一音频焦点**：界面、通知、MediaSession 与媒体按键的所有播放/继续入口都先申请音频焦点；临时被抢占时暂停，仅在失去焦点时确认正在播放的情况下等焦点恢复后继续；永久失去焦点保持暂停，必须由用户再次播放；可降低音量抢占时压低音量而不暂停；暂停、停止和音频输出断开时释放焦点。
- **CPU 锁按播放状态管理**：只在播放或缓冲时持有部分唤醒锁，暂停、停止、失败和服务销毁时释放。
- **息屏连续播放**：签名 release 包在 WSA Android 13 上实测熄屏 32 分 06 秒、33 次每分钟采样全部为 `Asleep` 与 `PLAYING`；期间自动切歌 9 次、跨 8 首不同歌曲，全部命中预解析。
- **Android 13+ 通知权限按需解释**：不再启动即弹权限框；第一次真正播放时先解释允许和拒绝的后果，再由用户触发系统请求。拒绝后播放继续，但通知栏播放/停止按钮不可用；“我的”页保留通知未开启说明和系统设置入口。
- **服务生命周期**：声明 `stopWithTask="false"` 且 `START_NOT_STICKY`，从任务列表移除不主动停止播放，服务被系统结束后也不自动出声；暂停时保留媒体会话，但释放音频焦点与 CPU 锁；停止、清空队列或最终失败会销毁服务与通知。取舍见 [ADR-001](docs/DECISIONS.md)。
- **界面事实修正**：“我的 → 关于”中的播放内核文案从旧的 libmpv 改为实际使用的 Android MediaPlayer。

![v0.3 首次播放时的通知权限说明](docs/screenshots/v0.3-notification-permission.png)

![v0.3 我的页通知控制提示](docs/screenshots/v0.3-me-notification-card.png)

## v0.2.0 新增

- **真实公开歌单**：首页新增酷狗推荐歌单货架（真实封面、创建者、播放量），点开进入歌单详情，支持分页加载完整歌曲列表。
- **完整队列操作**：首页卡片、搜索与歌单列表的“更多”菜单支持“下一首播放”“加入播放队列”“收藏/取消收藏”；队列面板新增“清空”。下一首播放优先于随机模式，队列顺序可见。
- **随机播放历史**：随机模式下上一首优先回到实际听过的上一首，不再重新随机；移除曲目会重映射或清空历史。
- **下一首预解析**：当前曲目稳定播放 8 秒后，最多预解析一首下一首（列表循环的下一首或“下一首播放”指定的曲目），10 分钟过期，切歌/队列/音质/模式变化时作废；切歌优先使用预解析结果。
- **自动续播防重入**：按加载代次去重，加载后立刻结束的曲目走失败重试/跳过上限，不再无限循环。
- **真实升级验收**：签名 `v0.1.0 → v0.2.0` 覆盖安装通过，versionCode 1→2，队列/最近播放/当前曲目/主题在升级后保留并保持暂停态。

![v0.2 首页推荐歌单](docs/screenshots/v0.2-home-playlists.png)

![v0.2 歌单详情](docs/screenshots/v0.2-playlist-detail.png)

![v0.2 队列覆盖层](docs/screenshots/v0.2-queue.png)

## v0.1.0 已实现的基础

- **真实酷狗曲库**：歌曲搜索（含分页加载）、酷狗实时榜单（TOP500 / 内地榜 / 电音榜），以及从实时搜索里筛出的匿名可播推荐；主路径没有虚构歌曲。
- **真实在线播放**：逐首取链后流式播放，拿不到所选音质时按酷狗返回的实际档位降级；支持暂停 / 继续、拖动进度、上一首 / 下一首、列表循环 / 单曲循环 / 随机播放和自动续播。
- **后台与系统媒体控制**：前台媒体服务、MediaSession、通知栏播放控制、锁屏媒体信息、音频焦点与拔耳机暂停；实体/蓝牙媒体按键经 MediaSession 回调生效。
- **歌词**：取酷狗 LRC 歌词并按播放进度高亮，切歌和拖动进度后同步更新；无歌词或纯音乐不阻塞播放。
- **本地状态**：收藏、最近播放（最多 100 首）、播放队列、当前曲目与暂停位置、播放模式、音质偏好、深浅色主题都保存在本机；进程被杀后恢复为暂停态，不自动出声。
- **本地音频**：保留 SAF 多文件导入与 `/proc/self/fd` 播放通路。
- **YanMusic 风格界面**：
  - 主题色跟随当前封面提取，灰阶封面/未播放时回退到默认品牌蓝；浅色与深色主题共用桌面端色板。
  - 手机竖屏使用底部四标签坞；平板横屏（宽度 ≥ 840dp）使用左侧导航栏，中间档位使用导航轨。
  - 首页是“问候语 + 每日推荐/排行榜入口卡 + 卡片网格”；搜索、音乐库、我的均为同一套半透明圆角卡片与淡色氛围背景。
  - 全屏播放页使用模糊封面背景、主题色氛围、左侧封面/右侧歌词（横屏）或上下布局（竖屏）和底部玻璃控制条。
  - 路由切换、歌词翻页和底部播放条都有轻量动效；为避免低端设备/翻译层持续重绘，背景氛围光保持静态。

![平板横屏播放页](docs/screenshots/tablet-player.png)

手机竖屏播放页（调试窄屏预览，非实体手机截图）：

![手机竖屏播放页](docs/screenshots/phone-player.png)

## 尚未完成 / 已知限制

- **v0.8 预览未完成项（alpha 边界）**：微信登录已实现“直接打开微信 App 授权”与 openplat 协议，但仓库/发布包不含 AppID/AppSecret/中转地址，需用户提供凭据、部署中转（参考 `tools/wechat-relay/`）并在实体手机完成授权与登录验证；手机验证码与账号密码登录无真实凭据，未做真实上游验证；真实账号已通过 token 登录验收资料/VIP/收藏/私人 FM/云盘读取/一起听/已购空态/免费与 VIP 曲目播放，但云盘上传删除、创建房间、关注与收藏写入等写操作未用真实账号执行；包括登录页在内的 UI 未逐页与桌面端截图对照；v0.7.0 退出门余项（>120s 长离线、真实网络切换、实机存储写满、后台/息屏/重建、完整自动跳过链路）未补齐。
- 登录协议来自桌面端参考实现与实测，属于第三方未公开接口，上游变更可能导致登录或取链失效。
- **真实账号已验证畅听+概念会员有效与登录态播放，但未做全量矩阵**：用用户提供的真实账号确认“我的”页显示畅听/概念徽标、每日权益到期与今日已领取，免费曲无损 378 kbps 与 VIP 曲《晴天》无损播放成功；该账号已购单曲/专辑与云盘为空，不能据此宣称付费已购内容、上传/删除等写操作已验收。
- **真实试听片段未在设备上验收**。实现会在完整取链失败后请求上游试听入口，但只接受明确标记为非完整音频或时长确实短于曲目的结果；未明确标记的完整文件不会当试听播放。本轮抽样的付费曲目没有返回真实 30 秒片段，因此试听徽标和播放只做了单元测试，未做真机播放记录。
- **真实 `20028` 安全验证成功路径未触发**。验证容器在 Debug 预览中验证了打开、超时关闭并回到原界面、以及拦截非酷狗域名的行为；用预览 eventid 打开的官方页尝试跳到 `a.app.qq.com` 时被按域名策略拦截。没有可复现的真实 `20028` 事件，无法确认真实验证页完成后重试是否生效；这一步不能算已通过真机验收。
- Debug 构建保留两个仅用于验收的 Intent 入口（`verification_preview` / `expire_session_preview`），Release 构建会在运行时禁用；它们不会出现在普通界面或正式发布包的可触发路径中。
- 仅在 **WSA 2407（Android 13 / API 33，x86_64）** 真机环境中验证；没有在实体 Android 手机、平板、蓝牙耳机或真实来电场景上跑完硬件矩阵。手机竖屏布局通过调试专用的 412dp 窄屏预览验证，见“验证”一节。
- WSA 的窗口化环境没有可用的 Android 通知栏/锁屏界面与最近任务列表，因此通知按钮的直接点击、锁屏显示、从最近任务划卡尚未逐项验收；本轮通过系统通知记录、MediaSession 命令和通知动作 Intent 验证了同一会话与动作处理。
- 真实来电、有线耳机拔出、蓝牙断开尚未在硬件上验证；本轮使用独立焦点探针模拟临时抢占、永久抢占和可降低音量的抢占；`ACTION_AUDIO_BECOMING_NOISY` 受系统保护，无法从 ADB 注入。
- **本地 SAF 已做真实文件验收，但有未单独覆盖的系统分支**：用 3 秒 WAV 真实走通导入、重启后继续播放和删除后“本地不可用”；没有单独在系统设置里撤销 URI 授权（代码与文件缺失共用 `openFileDescriptor` 检查路径）。
- **存储写满使用故障注入单测，未填满 WSA 磁盘**：`SQLiteFullException` 通过单元测试确认只显示“本次改动可能未保存”且不崩溃；没有做真实设备写满硬盘的压力测试。
- **整库物理损坏会丢失不可读的 Room 表**：表级损坏（如单表丢失）会隔离并只重建该表，其余表已实测保留；整个文件无法读取时只能保留 DataStore 设置并重建 Room 表，并在启动时明确提示。
- **DataStore 文件损坏未做单独注错**：已配置替换损坏文件的处理器并产生恢复提示，但没有做与 Room 同等级的设备级损坏注入。
- 已用公开安装包实测 v0.3.0→v0.5.0 与 v0.4.0→v0.5.0 覆盖升级；v0.1.0/v0.2.0 旧包没有再次安装回归，但同一 v1 快照格式（含缺 albumId 的 v0.3 形状）由迁移单测覆盖。
- **真实在线曲目本轮都返回了 KRC**；KRC 失败回退 LRC 的代码路径与 LRC 解析由单测覆盖，没有遇到自然失败回退 LRC 的在线曲目。翻译来自 KRC 的 `[language:...]`，普通 LRC 本身不含行翻译。
- **歌词候选匹配是保守的启发式**：过长/未标注的版本后缀可能漏掉某些翻唱或改名版本；带“纯音乐/伴奏/钢琴曲”等标题或专辑标记的曲目会在联网前直接按纯音乐处理，可能把某些合集里的有词曲目误判为纯音乐。异常案例应以实际测试和重试为准。
- **封面缓存只在内存**，没有磁盘图片缓存；离线重启后封面回退统一占位，但歌词有磁盘缓存可继续显示。歌词缓存位于系统可清理的 `cacheDir`，不代表永久离线歌词库。
- **离线模拟不是物理断网**：WSA 的虚拟以太网在飞行模式/关闭 Wi-Fi 后仍能连通；本轮通过临时把 Private DNS 指向不存在主机来制造真实 DNS 失败，验证了歌词缺失/缓存命中/重试和失败时播放继续。不能据此宣称已覆盖所有断网形态。
- **100 首以上队列为 Debug Room 注入验收**：127 首由 30 条真实搜索结果 + 95 条长标题/长歌手合成记录 + 2 条真实本地 WAV 组成，用于验证长文本和滚动/跳转；30 条真实搜索结果的“播放全部”与搜索结果队列另行实测。发布前未把这些合成测试记录留在用户数据中。
- v0.6.0 覆盖升级只重跑最近的公开 v0.5.0→v0.6.0；v0.3.0/v0.4.0→v0.5.0 链已在 v0.5.0 验证，Room/DataStore schema 未在 v0.6.0 变更，但未再次直接安装 v0.3/v0.4→v0.6。
- 布局在 WSA 窗口（1280×720dp）、Debug 412dp 窄屏预览和临时 320dpi 紧凑视口上验证；没有实体手机/平板硬件。紧凑横屏下歌词需要滚动正文才能看到，控制条始终固定可见。
- 没有下载/离线音频缓存、插件、多音源、桌面端歌单同步、评论/MV、音效/EQ。

## 播放引擎调整（重要）

原路线图以 Rust/JNI/libmpv 作为唯一播放内核。v0.1.0 在 WSA 上真实测试时发现：

1. arm64 libmpv 在 ARM 翻译层能创建引擎，首次加载还会因缺少 `libc++_shared.so` 失败；补齐与 libmpv 构建匹配的 NDK 30 `libc++_shared.so` 后，`ao=aaudio` 会发生原生 `SIGSEGV`，`ao=audiotrack` 加载后立即 EOF，`ao=opensles` 报配置错误，只有 `ao=null` 能解码。
2. 同一 APK 改用 Android 系统 `MediaPlayer` 后，在 WSA 上真实出声、进度推进、MediaSession 为 `STATE_PLAYING`，后台与媒体按键均工作。

因此 **v0.1.0 的在线播放关键路径改用 Android 系统 `MediaPlayer`**（`PlatformAudioEngine`），后台服务、通知、MediaSession、队列和界面不变。`yan-engine-*` 与 libmpv 构建脚本仍保留为实验实现，但不进入发布 APK，也不再是正常播放的前置条件。该调整已记录在路线图与验证文档中；正式版前是否恢复 libmpv 需要基于真实手机硬件的 AudioTrack/AAudio 结果另行决定。

## 技术结构

| 层 | 实现 |
|---|---|
| UI | Kotlin + Jetpack Compose Material3；`MusicApp.kt`、`Screens.kt`、`PlayerScreen.kt`、`CoverArt.kt`；播放页包含歌词状态/翻译、重试菜单与队列面板 |
| 页面状态 | `CatalogViewModel` 负责首页榜单、免费可播筛选与搜索分页 |
| 播放权威 | `PlaybackManager`：队列、模式、`playAt`、取链、自动续播、失败重试、歌词加载状态/可取消请求/缓存、收藏/最近播放持久化、音频焦点与耳机拔出处理 |
| 播放引擎 | `PlatformAudioEngine`：Android `MediaPlayer`，`prepareAsync` + 进度轮询；在线流用 URL，本地曲目把持久化 `content://` URI 交给 `setDataSource(Context, Uri)` |
| 后台 | `PlaybackService`：前台服务、通知、MediaSession、播放期间的 CPU 锁；不持有第二套队列或播放状态 |
| 在线数据 | `KugouClient` + `KugouProtocol`：搜索、榜单、歌单、歌词、设备注册、扫码登录、资料查询与权益取链；直连酷狗，不内嵌 Node、不自建中转 |
| 歌词 | `Lyrics.kt`：KRC 解码（Base64/4 字节/循环 XOR/zlib）、行级时间与翻译对齐、LRC 解析、候选匹配；`LyricCache.kt`：按曲目 80 条/72h/损坏容错/epoch 清理 |
| 账号 | `AuthManager` + `AuthStore`：可选账号状态、二维码登录轮询、设备注册、登录失效清理；token/设备标识由 Android Keystore AES-GCM 加密保存 |
| 安全验证 | `KugouVerificationDialog` + `KugouVerificationPolicy`：仅酷狗官方 HTTPS 顶层导航的受限 WebView，无 JS 桥，支持取消、超时与单次重试 |
| 数据保存 | `LibraryStore` 门面 + `StateRepository`：Room 1 schema 保存曲目、收藏、最近、队列与播放状态；DataStore 1 保存主题/音质；后台按序异步写入，启动同步读取一次；不存播放地址或凭据 |
| 迁移/恢复 | `LegacySnapshotParser`：逐表读取 v1 SharedPreferences；`StateDatabaseSalvager`：只读逐表抢救损坏库；旧 prefs 保留作回退和下次重试 |
| 主题 | `Theme.kt`：桌面端色板 + 封面提取的主题色归一化；`CoverArt.kt` 负责按位图字节计上限的封面缓存、取色和沉浸背景 |
| 实验实现 | `yan-engine-core` / `yan-engine-jni` / `MpvEngine.kt`，不随 v0.6.0 APK 发布 |

### 网络与合规说明

- 搜索/榜单域名 `mobilecdn.kugou.com` 的 TLS 证书不匹配该主机名，音频 CDN 地址也可能返回 HTTP，所以 `network_security_config.xml` **仅对 `*.kugou.com` 放行明文流量**；其他域名保持禁止明文。
- 未登录时仍使用匿名公开取链链路；登录后按概念版协议向 `gateway.kugou.com/v5/url` 取链，并校验 Android 签名和权益结果。两类链路都不绕过付费检查；不可播时显示上游分类后的原因，不换源。
- 账号会话与设备标识只以 Android Keystore 密文保存在本机，不写日志、不进入歌单/队列等普通快照；`allowBackup=false`。退出登录、切号和登录失效都会清除账号会话。
- 这是第三方客户端，不是酷狗官方产品；曲库与内容可用性由上游决定。

## 构建

前置：JDK 17+、Android SDK `platforms;android-35`、`build-tools;35.0.0`、NDK `27.1.12297006`（Compose 的打包剥离步骤仍会使用 NDK）。Gradle 使用仓库 wrapper `8.11.1`。

```powershell
# local.properties（不进库）
# sdk.dir=C\:\\Users\\<you>\\Android\\Sdk
$env:ANDROID_HOME = 'C:\Users\<you>\Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_OPTS = '-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT'  # 本机证书校验环境所需时可加

.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

发布包使用本机环境变量注入签名（密钥与密码不入库，需要由维护者离线备份；本轮签名密钥由构建者在本机生成）：

```powershell
$env:YAN_RELEASE_STORE_FILE = 'C:\path\yanmusic-release.jks'
$env:YAN_RELEASE_STORE_PASSWORD = '...'
$env:YAN_RELEASE_KEY_ALIAS = 'yanmusic'
$env:YAN_RELEASE_KEY_PASSWORD = '...'
.\gradlew.bat :app:assembleRelease
```

`app-release.apk` 会用 APK Signature Scheme v2 签名，并由构建链校验 `zipalign -P 16 4`（16KB 页对齐）。

### 本次交付

- 产物：[artifacts/YanMusicMobile-v0.6.0.apk](artifacts/YanMusicMobile-v0.6.0.apk)（11,902,776 字节，通用 ABI，含 AndroidX 的 `libandroidx.graphics.path.so` 与 DataStore 1.1.1 的 `libdatastore_shared_counter.so`；不含 libmpv/Rust 原生库）
- 校验：[artifacts/YanMusicMobile-v0.6.0.apk.sha256](artifacts/YanMusicMobile-v0.6.0.apk.sha256) · `69c77f4f429d3abf0287f1b28a2e333e449ed5ae5b11e4e67b18c2fa5be5ea7d`
- `applicationId = com.yanmusic.mobile`，`versionCode = 6`，`versionName = 0.6.0`，第一次发布后不再更改标识。
- 旧的 `v0.0.1-alpha` 和 `.demo` 技术预发布不继承升级链，需卸载旧包后安装本版。

## 已验证环境与验证摘要

- WSA `2407.40000.4.0`，Android 13 / API 33，x86_64；宿主窗口 1602×939（应用窗口约 1280×720dp）。
- v0.1.0 已验证：首页/搜索/播放/暂停继续/切歌/进度推进/MediaSession/通知与前台服务/后台继续播放/媒体按键/杀进程后恢复队列并暂停；v0.2.0 验证公开歌单与详情、队列操作、预解析、随机历史与 v0.1→v0.2 升级；v0.3.0 验证通知权限全流程、音频焦点抢占与恢复、系统媒体会话控制、CPU 锁、Activity 重建、息屏 32 分钟长播与 v0.2→v0.3 升级。
- v0.4.0 验证真实二维码登录、设备注册、匿名/登录后免费 128/320/FLAC 取链、实际档位降级、VIP/付费拒绝、退出与登录失效清理、Keystore 密文落盘，以及 v0.3.0 → v0.4.0 覆盖升级；付费权益、真实试听片段与真实 `20028` 验证成功路径未验证，见验证文档。
- v0.5.0 验证 Room schema 1 与 DataStore 迁移、v0.3.0/v0.4.0 公开包覆盖升级、强杀/冷启动/Android 重启暂停恢复、空队列、单表损坏只重建该表、整库损坏提示、存储写满故障注入、真实 SAF 导入与重启播放、删除文件后不可用标记。详见 [v0.5.0 验证记录](docs/VERIFICATION-v0.5.0.md)。
- v0.6.0 验证真实 KRC 歌词与翻译（前前前世、Shape of You）、无翻译 KRC（稻香）、无匹配歌词、纯音乐、失败/重试/离线缓存、暂停/继续/seek/切歌与快速切歌不串词、队列移除/清空/跳转/自动定位、`下一首播放`与`播放全部`、127 首队列、混合本地/在线队列、412dp 窄屏与紧凑横屏/宽屏布局，以及 v0.5.0→v0.6.0 公开包覆盖升级。详见 [v0.6.0 验证记录](docs/VERIFICATION-v0.6.0.md)。
- 表格式、逐项证据和命令见 [docs/VERIFICATION-v0.6.0.md](docs/VERIFICATION-v0.6.0.md)、[v0.5.0](docs/VERIFICATION-v0.5.0.md)、[v0.4.0](docs/VERIFICATION-v0.4.0.md) 及 v0.3.0 / v0.2.0 / v0.1.0 旧记录。
- 单元测试 61 例通过：`LyricsParserTest` 13 例（KRC 解码/翻译对齐/缺失与错位/候选过滤/简繁与上游 score）、`LyricCacheTest` 6 例（TTL/淘汰/清理/损坏/失败不缓存/键）、`KugouClientTest` 7 例、`KugouProtocolTest` 12 例、`StorageMigrationTest` 6 例、`StateRepositoryTest` 2 例、`LibraryStoreFailureTest` 1 例、既有引擎/参数测试 14 例；`lintVitalRelease` 通过。

## 文档

- [v0.x 路线图](docs/ROADMAP.md)（含 v0.1.0–v0.6.0 实际实施状态与引擎/会话/登录/存储/歌词偏差说明）
- [移动端关键决策记录](docs/DECISIONS.md)
- [音频焦点测试探针](tools/audio-focus-probe/README.md)（仅本地验证，不随 APK 发布）
- [v0.6.0 验证记录](docs/VERIFICATION-v0.6.0.md)
- [v0.5.0 验证记录](docs/VERIFICATION-v0.5.0.md)
- [v0.4.0 验证记录](docs/VERIFICATION-v0.4.0.md)
- [v0.3.0 验证记录](docs/VERIFICATION-v0.3.0.md)
- [v0.2.0 验证记录](docs/VERIFICATION-v0.2.0.md)
- [v0.1.0 验证记录](docs/VERIFICATION-v0.1.0.md)
- [变更记录](CHANGELOG.md)

## 许可

**GPL-3.0-or-later**，与上游 YanMusic 保持一致。第三方接口参考桌面端的 KuGouMusicApi（MIT）；本仓库不内置该 Node 服务。
